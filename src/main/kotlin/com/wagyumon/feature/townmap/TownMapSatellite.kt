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

/** Only the composited PNG leaves the server. The scanner is retained across metadata-only reloads. */
internal class TownMapSatellite(val map: TownMapConfig, regions: List<RegionDefinition>, server: MinecraftServer) {
    private val dx = map.maxX - map.minX
    private val dz = map.maxZ - map.minZ
    private val w = (1024 * dx / max(dx, dz)).roundToInt().coerceIn(1, 1024)
    private val h = (1024 * dz / max(dx, dz)).roundToInt().coerceIn(1, 1024)
    private val mask = TownMapArtwork.coverage(map, regions, w, h)
    private val surface = IntArray(mask.size)
    private val key = "1/${map.dimension}/${map.minX}/${map.minZ}/${map.maxX}/${map.maxZ}/$w/$h"
    private val cache = server.getWorldPath(LevelResource.ROOT).resolve(Wagyumon.MOD_ID).resolve("townmap-surface.bin")
    val sweepComplete get() = sweep.complete
    private var dirty = false
    private val pos = BlockPos.MutableBlockPos()
    private val xs = IntArray(w) { floor(map.minX + (it + 0.5) * dx / w).toInt() }
    private val zs = IntArray(h) { floor(map.minZ + (it + 0.5) * dz / h).toInt() }
    private val sweep = SatelliteSweep(xs, zs, mask)
    private val disk = SavedTerrain(sweep)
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
        if (disk.step(level, surface, start)) dirty = true
        if (dirty && (disk.justFinished || tick - lastPublish >= 100)) {
            lastPublish = tick
            dirty = false
            return true
        }
        val source = level.chunkSource
        sweep.step(8192, { System.nanoTime() - start >= 1_500_000L },
            { cx, cz -> source.getChunkNow(cx, cz) }) { chunk, i, x, z ->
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
private class SavedTerrain(grid: SatelliteSweep) {
    private val xs = grid.xs
    private val zs = grid.zs
    private val mask = grid.mask
    private val columns = grid.columns
    private val rows = grid.rows
    private var index = 0
    private data class Read(val cx: Int, val cz: Int, val task: CompletableFuture<IntArray?>, var offset: Int = 0)
    private val pending = mutableListOf<Read>()
    val finished get() = index == rows.size * columns.size && pending.isEmpty()
    var justFinished = false
        private set
    private var reported = false

    fun step(level: ServerLevel, surface: IntArray, start: Long): Boolean {
        justFinished = false
        if (finished) return false
        var changed = false
        val source = level.chunkSource
        val iterator = pending.iterator()
        while (iterator.hasNext() && System.nanoTime() - start < 750_000L) {
            val read = iterator.next()
            if (!read.task.isDone) continue
            val data = runCatching { read.task.join() }.onFailure {
                if (!reported) Wagyumon.LOGGER.warn("위성 지도 청크 읽기 실패", it)
                reported = true
            }.getOrNull()
            // Loaded terrain takes priority, including when resuming a partially applied read.
            if (data == null || source.getChunkNow(read.cx, read.cz) != null) {
                iterator.remove()
                continue
            }
            while (read.offset < data.size) {
                val i = read.offset
                if (i % 512 == 0 && System.nanoTime() - start >= 750_000L) return changed
                read.offset += 2
                val pixel = data[i]
                if (surface[pixel] != data[i + 1]) {
                    surface[pixel] = data[i + 1]
                    changed = true
                }
            }
            iterator.remove()
        }
        val bottom = level.minBuildHeight
        val height = level.height
        val sea = level.seaLevel
        val end = min(index + 1024, rows.size * columns.size)
        while (index < end && pending.size < 32 && System.nanoTime() - start < 750_000L) {
            val xx = columns[index % columns.size]
            val zz = rows[index / columns.size]
            index++
            val cx = xs[xx.first()] shr 4
            val cz = zs[zz.first()] shr 4
            if (zz.none { z -> xx.any { x -> mask[z * xs.size + x] != 0 } }) continue
            if (source.getChunkNow(cx, cz) != null) continue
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
    private const val OCEAN = 0x407FBA

    private fun mix(a: Int, b: Int, ratio: Double): Int {
        val t = ratio.coerceIn(0.0, 1.0)
        fun channel(shift: Int): Int {
            val from = a ushr shift and 255
            val to = b ushr shift and 255
            return (from + (to - from) * t).roundToInt() shl shift
        }
        return channel(16) or channel(8) or channel(0)
    }

    // The cache holds ungraded block colours. Apply the palette once at composition time.
    internal fun terrainColor(sample: Int): Int {
        if (sample == 0) return 0xCBD3D9
        val r = sample ushr 16 and 255
        val g = sample ushr 8 and 255
        val b = sample and 255
        if ((sample ushr 24) == 2) {
            // Vanilla water's blue channel retains the depth shading from the sampler.
            return mix(0x326AA8, 0x559DBF, (b - 171) / 84.0)
        }
        val light = (r * 54 + g * 183 + b * 19) shr 8
        val toned = mix(sample, light * 0x010101, 0.14)
        val balanced = mix(toned, 0xC4D9EB, 0.07 + 0.09 * (1.0 - light / 255.0))
        return if (g > r && g > b) mix(balanced, 0x529967, 0.24) else balanced
    }

    private fun hash(x: Int, y: Int): Int {
        val seed = x * 73856093 xor (y * 19349663)
        val value = (seed xor (seed ushr 13)) * 1274126177
        return value xor (value ushr 16)
    }

    // Stagger the treetops and vary their size and light without changing them on each redraw.
    private fun forest(x: Int, y: Int): Int {
        var color = 0x396E54
        for (row in y / 6 - 1..y / 6 + 1) for (col in x / 6 - 1..x / 6 + 1) {
            val seed = hash(col, row)
            val dx = x - (col * 6 + 1 + (seed and 3))
            val dy = y - (row * 6 + 1 + (seed ushr 2 and 3))
            val radius = 3 + (seed ushr 4 and 1)
            if (dx * dx + dy * dy > radius * radius) continue
            val shade = when {
                dx + dy < -2 -> 0x73AB69
                dx + dy > 2 -> 0x407D58
                else -> 0x56915F
            }
            color = shade + (seed ushr 5 and 15) * 0x010101
        }
        return color
    }

    // Distances are in thirds of a pixel. Only propagate through unassigned space,
    // so an inland lake cannot create a strip of ocean across a land boundary.
    private fun distances(w: Int, mask: IntArray, nearest: IntArray, seed: (Int) -> Boolean): IntArray {
        val distance = IntArray(mask.size) { i -> if (mask[i] != 0 && seed(i)) 0 else 999 }
        fun relax(i: Int, from: Int, cost: Int) {
            val d = distance[from] + cost
            if (d < distance[i]) {
                distance[i] = d
                nearest[i] = nearest[from]
            }
        }
        for (dir in intArrayOf(1, -1)) {
            for (i in if (dir == 1) mask.indices else mask.indices.reversed()) {
                if (mask[i] != 0) continue
                val x = i % w
                val prev = i - dir * w
                if (x - dir in 0 until w) relax(i, i - dir, 3)
                if (prev in mask.indices) {
                    relax(i, prev, 3)
                    if (x > 0) relax(i, prev - 1, 4)
                    if (x + 1 < w) relax(i, prev + 1, 4)
                }
            }
        }
        return distance
    }

    internal fun compose(w: Int, h: Int, mask: IntArray, surface: IntArray): ByteArray {
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val pixels = (image.raster.dataBuffer as java.awt.image.DataBufferInt).data
        fun wet(i: Int) = mask[i] == 2 || (surface[i] ushr 24) == 2
        val nearLand = IntArray(mask.size) { it }
        val nearWater = IntArray(mask.size) { it }
        val land = distances(w, mask, nearLand) { !wet(it) }
        val water = distances(w, mask, nearWater) { wet(it) }
        for (i in pixels.indices) {
            if (mask[i] != 0) {
                // No invented trees or water inside a registered region, even during the initial scan.
                pixels[i] = terrainColor(surface[i])
                continue
            }
            val x = i % w
            val y = i / w
            val ripple = 4 * sin(x * .53 + y * .31) + 3 * cos(y * .73 - x * .24)
            val forestEdge = land[i] - (54 + 12 * sin(x * .08) + 9 * cos(y * .11) + 6 * sin((x + y) * .19)) + ripple
            // Continue the sea past the sampled edge, including narrow gaps between two regions.
            val inlet = if (water[i] < 999) 27.0 + land[i] - water[i] + ripple else -999.0
            val shore = max(forestEdge, inlet)
            val base = when {
                water[i] <= 4 -> OCEAN
                shore < 0 -> mix(forest(x, y), 0x90B876, (shore + 9) / 12)
                shore < 4 -> 0xE0D198
                shore < 7 -> 0xA6DFD7
                shore < 42 -> mix(0x69C1C2, OCEAN, (shore - 7) / 35)
                (x + y * 17) % 67 < 6 && y % 13 == 0 -> 0x5996C0
                else -> OCEAN
            }
            // Fade outward from the sampled edge. Never sample hidden terrain or blur a building.
            pixels[i] = when {
                water[i] <= 36 && (surface[nearWater[i]] ushr 24) == 2 ->
                    mix(terrainColor(surface[nearWater[i]]), base, (water[i] - 3) / 33.0)
                shore < 0 && land[i] < 24 && surface[nearLand[i]] != 0 ->
                    mix(base, terrainColor(surface[nearLand[i]]), (24 - land[i]) / 27.0 + ripple / 65)
                else -> base
            }
        }
        return ByteArrayOutputStream().use { out ->
            check(ImageIO.write(image, "png", out))
            out.toByteArray().also { require(it.size <= MAP_IMAGE_LIMIT) }
        }
    }

}
