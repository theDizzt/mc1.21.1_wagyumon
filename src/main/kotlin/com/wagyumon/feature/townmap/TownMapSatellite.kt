package com.wagyumon.feature.townmap

import com.wagyumon.Wagyumon
import com.wagyumon.feature.region.RegionDefinition
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.Tag
import net.minecraft.util.SimpleBitStorage
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.PalettedContainer
import java.util.concurrent.CompletableFuture
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.storage.LevelResource
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.imageio.ImageIO
import kotlin.math.*

/** Only the composited PNG leaves the server. A new coverage mask is built on every region reload. */
internal class TownMapSatellite(val map: TownMapConfig, regions: List<RegionDefinition>, server: MinecraftServer) {
    private val dx = map.maxX - map.minX
    private val dz = map.maxZ - map.minZ
    private val w = (1024 * dx / max(dx, dz)).roundToInt().coerceIn(1, 1024)
    private val h = (1024 * dz / max(dx, dz)).roundToInt().coerceIn(1, 1024)
    private val mask = TownMapArtwork.coverage(map, regions, w, h)
    private val surface = IntArray(mask.size)
    private val key = "1/${map.dimension}/${map.minX}/${map.minZ}/${map.maxX}/${map.maxZ}/$w/$h"
    private val cache = server.getWorldPath(LevelResource.ROOT).resolve(Wagyumon.MOD_ID).resolve("townmap-surface.bin")
    private var cursor = 0
    val sweepComplete get() = cursor == 0
    private var dirty = false
    private val pos = BlockPos.MutableBlockPos()
    private val xs = IntArray(w) { floor(map.minX + (it + 0.5) * dx / w).toInt() }
    private val zs = IntArray(h) { floor(map.minZ + (it + 0.5) * dz / h).toInt() }
    private val disk = SavedTerrain(xs, zs, mask)
    private var lastPublish = -100

    init {
        if (Files.isRegularFile(cache)) runCatching {
            DataInputStream(Files.newInputStream(cache).buffered()).use { input ->
                if (input.readUTF() == key) for (i in surface.indices) {
                    val pixel = input.readInt()
                    if (mask[i] != 0) surface[i] = pixel
                }
            }
        }.onFailure { surface.fill(0) }
    }

    fun stageCache(): java.nio.file.Path {
        Files.createDirectories(cache.parent)
        val temp = Files.createTempFile(cache.parent, "townmap-surface-", ".tmp")
        try {
            DataOutputStream(Files.newOutputStream(temp).buffered()).use { out ->
                out.writeUTF(key)
                surface.forEach { out.writeInt(it) }
            }
            return temp
        } catch (e: Exception) {
            Files.deleteIfExists(temp)
            throw e
        }
    }

    fun commitCache(temp: java.nio.file.Path) {
        Files.move(temp, cache, StandardCopyOption.REPLACE_EXISTING)
    }

    // Budget both the number of samples and elapsed server tick time. Never generate chunks.
    fun step(level: ServerLevel): Boolean {
        val start = System.nanoTime()
        val tick = level.server.tickCount
        if (disk.step(level, surface)) dirty = true
        if (dirty && (disk.justFinished || tick - lastPublish >= 100)) {
            lastPublish = tick
            dirty = false
            return true
        }
        val limit = min(mask.size, cursor + 8192)
        while (cursor < limit) {
            val i = cursor++
            if (mask[i] == 0) continue
            val x = xs[i % w]
            val z = zs[i / w]
            val chunk = level.chunkSource.getChunkNow(x shr 4, z shr 4)
            if (chunk != null) {
                val top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x and 15, z and 15)
                var pixel = 0
                for (y in top downTo max(level.minBuildHeight, top - 12)) {
                    pos.set(x, y, z)
                    val color = chunk.getBlockState(pos).getMapColor(level, pos)
                    if (color == MapColor.NONE) continue
                    val shade = if (color == MapColor.WATER) {
                        val floorY = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x and 15, z and 15)
                        1.0 - (y - floorY).coerceIn(0, 15) * 0.018
                    } else 0.88 + ((y - level.seaLevel).coerceIn(-20, 60) * 0.003)
                    pixel = surfaceColor(color, shade)
                    break
                }
                if (surface[i] != pixel) { surface[i] = pixel; dirty = true }
            }
            if (System.nanoTime() - start > 1_500_000L) break
        }
        if (cursor < mask.size) return false
        cursor = 0
        return false
    }

    fun render(): ByteArray = SatelliteArtwork.compose(w, h, mask, surface)

    val idle get() = disk.finished && !dirty
}

private fun surfaceColor(color: MapColor, scale: Double): Int {
        val rgb = color.col
        fun channel(bits: Int) = (((rgb ushr bits and 255) * scale).toInt().coerceIn(0, 255) shl bits)
        return channel(16) or channel(8) or channel(0) or (if (color == MapColor.WATER) 0x2000000 else 0x1000000)
}

/** Read saved chunk NBT without adding chunk tickets, generating terrain or ticking entities. */
private class SavedTerrain(val xs: IntArray, val zs: IntArray, val mask: IntArray) {
    private val columns = xs.indices.groupBy { xs[it] shr 4 }.values.toList()
    private val rows = zs.indices.groupBy { zs[it] shr 4 }.values.toList()
    private var index = 0
    private data class Read(val cx: Int, val cz: Int, val task: CompletableFuture<IntArray?>)
    private val pending = mutableListOf<Read>()
    val finished get() = index == rows.size * columns.size && pending.isEmpty()
    var justFinished = false
        private set
    private var reported = false

    fun step(level: ServerLevel, surface: IntArray): Boolean {
        justFinished = false
        if (finished) return false
        var changed = false
        val source = level.chunkSource
        val iterator = pending.iterator()
        while (iterator.hasNext()) {
            val read = iterator.next()
            if (!read.task.isDone) continue
            iterator.remove()
            val data = runCatching { read.task.join() }.onFailure {
                if (!reported) Wagyumon.LOGGER.warn("위성 지도 청크 읽기 실패", it)
                reported = true
            }.getOrNull() ?: continue
            // A player may have loaded this chunk while its disk read was pending.
            if (source.getChunkNow(read.cx, read.cz) != null) continue
            for (i in data.indices step 2) {
                val pixel = data[i]
                if (surface[pixel] != data[i + 1]) {
                    surface[pixel] = data[i + 1]
                    changed = true
                }
            }
        }
        val bottom = level.minBuildHeight
        val height = level.height
        val sea = level.seaLevel
        val end = min(index + 1024, rows.size * columns.size)
        while (index < end && pending.size < 32) {
            val xx = columns[index % columns.size]
            val zz = rows[index / columns.size]
            index++
            val cx = xs[xx.first()] shr 4
            val cz = zs[zz.first()] shr 4
            if (source.getChunkNow(cx, cz) != null) continue
            if (zz.none { z -> xx.any { x -> mask[z * xs.size + x] != 0 } }) continue
            val task = source.chunkMap.read(ChunkPos(cx, cz)).thenApplyAsync<IntArray?> { saved ->
                if (saved.isEmpty) null else decode(saved.get(), xx, zz, bottom, height, sea)
            }
            pending.add(Read(cx, cz, task))
        }
        justFinished = finished
        return changed
    }

    private val codec = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC,
        PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState())

    private fun decode(tag: CompoundTag, xx: List<Int>, zz: List<Int>, bottom: Int, height: Int, sea: Int): IntArray? {
        val heights = tag.getCompound("Heightmaps")
        val bits = Int.SIZE_BITS - height.countLeadingZeroBits()
        fun heightsFor(name: String): SimpleBitStorage? {
            val raw = heights.getLongArray(name)
            return if (raw.isEmpty()) null else SimpleBitStorage(bits, 256, raw)
        }
        val top = heightsFor("WORLD_SURFACE") ?: return null
        val floorY = heightsFor("OCEAN_FLOOR")
        val sections = tag.getList("sections", Tag.TAG_COMPOUND.toInt())
        val tags = (0 until sections.size).map { sections.getCompound(it) }.associateBy { it.getByte("Y").toInt() }
        val decoded = mutableMapOf<Int, PalettedContainer<BlockState>>()
        val output = IntArray(xx.size * zz.size * 2)
        var size = 0
        val pos = BlockPos.MutableBlockPos()
        for (row in zz) for (col in xx) {
            val pixel = row * xs.size + col
            if (mask[pixel] == 0) continue
            val x = xs[col] and 15
            val z = zs[row] and 15
            val at = z * 16 + x
            val y0 = bottom + top.get(at) - 1
            for (y in y0 downTo max(bottom, y0 - 12)) {
                val section = y shr 4
                val nbt = tags[section] ?: continue
                val blocks = decoded.getOrPut(section) {
                    codec.parse(NbtOps.INSTANCE, nbt.getCompound("block_states")).getOrThrow()
                }
                pos.set(xs[col], y, zs[row])
                val color = blocks.get(x, y and 15, z).getMapColor(EmptyBlockGetter.INSTANCE, pos)
                if (color == MapColor.NONE) continue
                val shade = if (color == MapColor.WATER) {
                    val depth = if (floorY == null) 0 else y - (bottom + floorY.get(at) - 1)
                    1.0 - depth.coerceIn(0, 15) * 0.018
                } else 0.88 + (y - sea).coerceIn(-20, 60) * 0.003
                output[size++] = pixel
                output[size++] = surfaceColor(color, shade)
                break
            }
        }
        return output.copyOf(size)
    }
}

internal object SatelliteArtwork {
    // Distances are in thirds of a pixel. Only propagate through unassigned space,
    // so an inland lake cannot create a strip of ocean across a land boundary.
    private fun distances(w: Int, mask: IntArray, seed: (Int) -> Boolean): IntArray {
        val distance = IntArray(mask.size) { i -> if (mask[i] != 0 && seed(i)) 0 else 999 }
        for (dir in intArrayOf(1, -1)) {
            for (i in if (dir == 1) mask.indices else mask.indices.reversed()) {
                if (mask[i] != 0) continue
                val x = i % w
                val prev = i - dir * w
                var d = distance[i]
                if (x - dir in 0 until w) d = min(d, distance[i - dir] + 3)
                if (prev in mask.indices) {
                    d = min(d, distance[prev] + 3)
                    if (x > 0) d = min(d, distance[prev - 1] + 4)
                    if (x + 1 < w) d = min(d, distance[prev + 1] + 4)
                }
                distance[i] = d
            }
        }
        return distance
    }

    internal fun compose(w: Int, h: Int, mask: IntArray, surface: IntArray): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val pixels = (image.raster.dataBuffer as java.awt.image.DataBufferInt).data
        fun wet(i: Int) = mask[i] == 2 || (surface[i] ushr 24) == 2
        val land = distances(w, mask) { !wet(it) }
        val water = distances(w, mask) { wet(it) }
        for (i in pixels.indices) {
            if (mask[i] != 0) {
                // No invented trees or water inside a registered region, even during the initial scan.
                pixels[i] = if (surface[i] != 0) surface[i] and 0xFFFFFF else 0xCBD3D9
                continue
            }
            val x = i % w
            val y = i / w
            val forestEdge = land[i] - (54 + 12 * sin(x * .08) + 9 * cos(y * .11) + 6 * sin((x + y) * .19))
            // Continue the sea past the sampled edge, including narrow gaps between two regions.
            val inlet = if (water[i] < 999) 27.0 + land[i] - water[i] else -999.0
            val shore = max(forestEdge, inlet)
            pixels[i] = when {
                water[i] <= 4 -> 0x407FBA
                shore < 0 -> {
                    val u = (x + y / 6 * 3) % 6
                    val v = y % 6
                    val tree = ((x - u) * 31 + (y - v) * 73) and 15
                    when {
                        (u - 3) * (u - 3) + (v - 3) * (v - 3) > 9 -> 0x285C47
                        u + v < 5 -> 0x619859 + tree * 0x010100
                        v > 4 -> 0x306947
                        else -> 0x407D4C + tree * 0x010100
                    }
                }
                shore < 5 -> 0xA7C88D
                shore < 15 -> 0x65B5BD
                shore < 38 -> 0x509DC0
                (x + y * 17) % 67 < 6 && y % 13 == 0 -> 0x5996C0
                else -> 0x407FBA
            }
        }
        return ByteArrayOutputStream().use { out ->
            check(ImageIO.write(image, "png", out))
            out.toByteArray().also { require(it.size <= MAP_IMAGE_LIMIT) }
        }
    }

}
