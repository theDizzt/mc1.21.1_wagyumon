package com.wagyumon.client.townmap

import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.mojang.math.Axis
import com.wagyumon.Wagyumon
import com.wagyumon.client.clock.ClockHud
import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.feature.economy.LevelCurve
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.BlockPos
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.material.MapColor
import kotlin.math.*

internal object CompassArt {
    fun ticks(g: GuiGraphics, radius: Float, light: Boolean = false) {
        val pose = g.pose()
        val out = g.bufferSource().getBuffer(RenderType.gui())
        pose.pushPose()
        val count = if (light) 12 else 32
        val majorStep = if (light) 3 else 4
        repeat(count) { i ->
            val major = i % majorStep == 0
            val color = if (light) {
                if (major) LightTheme.ACCENT_TEXT else LightTheme.ACCENT
            } else if (major) 0xFFE0F4FF.toInt() else 0xAA87ADBF.toInt()
            val inner = -radius + if (!major) 1f else if (light) 1.7f else 2.5f
            val w = if (major) .55f else .32f
            val matrix = pose.last().pose()
            out.addVertex(matrix, -w, -radius, 0f).setColor(color)
            out.addVertex(matrix, -w, inner, 0f).setColor(color)
            out.addVertex(matrix, w, inner, 0f).setColor(color)
            out.addVertex(matrix, w, -radius, 0f).setColor(color)
            pose.mulPose(Axis.ZP.rotationDegrees(360f / count))
        }
        pose.popPose()
    }

    fun needle(g: GuiGraphics, length: Float, width: Float, light: Int, dark: Int, tail: Float = 0f) {
        val matrix = g.pose().last().pose()
        val out = g.bufferSource().getBuffer(RenderType.gui())
        fun vertex(x: Float, y: Float, color: Int) {
            out.addVertex(matrix, x, y, 0f).setColor(color)
        }
        vertex(0f, -length, light)
        vertex(-width, tail, light)
        vertex(0f, 0f, light)
        vertex(0f, -length, light)
        vertex(0f, -length, dark)
        vertex(0f, 0f, dark)
        vertex(width, tail, dark)
        vertex(0f, -length, dark)
    }
}

/** A north-up terrain snapshot with heading-relative terrain and entity markers. */
internal object MinimapHud {
    private const val SIZE = 128
    private const val RANGE = 44
    private const val UNKNOWN = Int.MIN_VALUE
    private val heights = IntArray(SIZE * SIZE)
    private val colors = arrayOfNulls<MapColor>(SIZE * SIZE)
    private val id = Wagyumon.id("townmap/minimap")
    private var world: ClientLevel? = null
    private var texture: DynamicTexture? = null
    private var row = 0
    private var originX = 0
    private var originZ = 0
    private var nextX = 0
    private var nextZ = 0
    private var ready = false
    private var nearby: List<Entity> = emptyList()
    private val pos = BlockPos.MutableBlockPos()
    private val circle = Array(97) { i ->
        val angle = -2.0 * PI * i / 96
        cos(angle).toFloat() to sin(angle).toFloat()
    }

    fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, mc -> clear(mc) }
        ClientTickEvents.END_CLIENT_TICK.register { mc -> update(mc) }
        HudRenderCallback.EVENT.register { g, timer -> draw(g, Minecraft.getInstance(), timer.getGameTimeDeltaPartialTick(false)) }
    }

    private fun clear(mc: Minecraft) {
        if (texture != null) mc.textureManager.release(id)
        texture = null
        world = null
        ready = false
        nearby = emptyList()
        row = 0
    }

    private fun visible(mc: Minecraft) = HudSettings.current.enabled && !mc.options.hideGui && mc.screen == null &&
        CobblemonClient.battle == null && mc.player != null && mc.level != null

    private fun update(mc: Minecraft) {
        if (world !== mc.level) clear(mc)
        if (!visible(mc) || mc.isPaused) return
        val level = mc.level ?: return
        val player = mc.player ?: return
        world = level
        if (player.tickCount % 4 == 0) {
            val box = player.boundingBox.inflate(RANGE + 2.0, 16.0, RANGE + 2.0)
            nearby = level.getEntities(player, box) { (HudSettings.current.players && it is Player) || (HudSettings.current.pokemon && it is PokemonEntity) }
                .sortedBy { it is Player }
        }
        val map = texture ?: DynamicTexture(SIZE, SIZE, true).also {
            mc.textureManager.register(id, it)
            texture = it
        }
        val pixels = map.pixels ?: return
        if (row == 0) {
            nextX = player.blockX - SIZE / 2
            nextZ = player.blockZ - SIZE / 2
        }
        // Keep the last complete frame on the GPU until all strips have been sampled.
        val end = row + 16
        for (j in row until end) {
            val z = nextZ + j
            var i = 0
            while (i < SIZE) {
                val x = nextX + i
                val chunk = level.chunkSource.getChunk(x shr 4, z shr 4, ChunkStatus.FULL, false)
                val stop = min(SIZE, i + 16 - (x and 15))
                while (i < stop) {
                    val wx = nextX + i
                    val index = j * SIZE + i
                    heights[index] = UNKNOWN
                    colors[index] = null
                    if (chunk != null) {
                        val top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx and 15, z and 15)
                        for (y in top downTo max(level.minBuildHeight, top - 6)) {
                            pos.set(wx, y, z)
                            val state = chunk.getBlockState(pos)
                            val color = if (state.block is SlabBlock && state.fluidState.`is`(FluidTags.WATER))
                                MapColor.WATER else state.getMapColor(level, pos)
                            if (color == MapColor.NONE) continue
                            heights[index] = y
                            colors[index] = color
                            break
                        }
                    }
                    i++
                }
            }
        }
        // Wait for the southern neighbor, including across the 16-row strip boundary.
        val stopRow = if (end == SIZE) SIZE else end - 1
        val sea = level.seaLevel
        for (z in max(0, row - 1) until stopRow) {
            for (x in 0 until SIZE) pixels.setPixelRGBA(x, z, terrainPixel(x, z, sea))
        }
        row = end % SIZE
        if (row == 0) {
            map.upload()
            originX = nextX
            originZ = nextZ
            ready = true
        }
    }

    private fun terrainPixel(x: Int, z: Int, sea: Int): Int {
        val i = z * SIZE + x
        val color = colors[i] ?: return 0xFF49301C.toInt()
        val height = heights[i]
        fun rise(index: Int): Int {
            val neighbor = heights[index]
            return if (neighbor == UNKNOWN) 0 else (neighbor - height).coerceIn(-3, 3)
        }
        val west = if (x > 0) rise(i - 1) else 0
        val east = if (x < SIZE - 1) rise(i + 1) else 0
        val north = if (z > 0) rise(i - SIZE) else 0
        val south = if (z < SIZE - 1) rise(i + SIZE) else 0
        // Northwest light in world space. Raised rims catch light, hollows retain shade.
        val slope = ((south - north) * 11 + (east - west) * 8).coerceIn(-40, 40)
        val relief = (-(north + south + east + west) * 6).coerceIn(-34, 24)
        val altitude = ((height - sea) / 2).coerceIn(-38, 23)
        val shade = if (color == MapColor.WATER) 210 + min(0, relief) / 2
            else (218 + altitude + slope + relief).coerceIn(128, 274)
        fun channel(shift: Int) = (((color.col shr shift) and 255) * shade / 255).coerceAtMost(255)
        return 0xFF000000.toInt() or (channel(0) shl 16) or (channel(8) shl 8) or channel(16)
    }

    private fun drawMarkers(g: GuiGraphics, player: Player, center: Vec3, partial: Float,
                            radius: Int, c: Float, s: Float) {
        val scale = radius.toFloat() / RANGE
        val pose = g.pose()
        for (entity in nearby) {
            if (entity === player || !entity.isAlive || entity.isSpectator || entity.isInvisibleTo(player)) continue
            val point = entity.getPosition(partial)
            if (abs(point.y - center.y) > 16) continue
            val dx = (point.x - center.x).toFloat() * scale
            val dz = (point.z - center.z).toFloat() * scale
            val otherPlayer = entity is Player
            val size = if (otherPlayer) 3 else 2
            val distance = sqrt(dx * dx + dz * dz)
            if (distance > radius) continue
            val edge = radius - size - .5f
            val factor = if (distance > edge) edge / distance else 1f
            // Inverse of the terrain UV transform. Icons stay upright as the map rotates.
            pose.pushPose()
            pose.translate((dx * c - dz * s) * factor - .5f, (dx * s + dz * c) * factor - .5f, 0f)
            DexDraw.disc(g, 0, 0, size, 0xFF1D3952.toInt())
            if (otherPlayer) {
                DexDraw.disc(g, 0, 0, 2, 0xFF3986EF.toInt())
                DexDraw.disc(g, 0, 0, 1, -1)
            } else {
                DexDraw.disc(g, 0, 0, 1, 0xFFFFB449.toInt())
            }
            pose.popPose()
        }
    }

    // Clockwise from the lower left. The bottom gap holds the trainer level.
    private val xpArc = Array(101) { i ->
        val angle = Math.toRadians(120.0 + 3.0 * i)
        cos(angle).toFloat() to sin(angle).toFloat()
    }

    private fun badgeNumber(value: Int, color: Int, prefix: String = "", suffix: String = ""): net.minecraft.network.chat.Component {
        val digits = value.toString()
        val label = DexDraw.bold(prefix).copy()
        if (digits.length < 3) {
            val muted = DexDraw.lighten(color, .46f) and 0xFFFFFF
            label.append(DexDraw.bold("0".repeat(3 - digits.length)).copy().withStyle { it.withColor(muted) })
        }
        return label.append(DexDraw.bold(digits + suffix))
    }

    private fun experience(g: GuiGraphics, mc: Minecraft, player: Player, r: Int) {
        val matrix = g.pose().last().pose()
        val out = g.bufferSource().getBuffer(RenderType.gui())
        val level = player.experienceLevel
        val progress = if (level >= LevelCurve.MAX_LEVEL) 1f else player.experienceProgress.coerceIn(0f, 1f)
        val track = 0xFF31583E.toInt()
        val green = 0xFF79EF57.toInt()
        fun arc(inner: Float, outer: Float, amount: Float, color: Int) {
            val end = amount * xpArc.lastIndex
            for (i in 0 until ceil(end).toInt()) {
                val (ax, ay) = xpArc[i]
                val (bx, by) = xpArc[i + 1]
                val t = minOf(1f, end - i)
                val dx = ax + (bx - ax) * t
                val dy = ay + (by - ay) * t
                out.addVertex(matrix, ax * outer, ay * outer, 0f).setColor(color)
                out.addVertex(matrix, ax * inner, ay * inner, 0f).setColor(color)
                out.addVertex(matrix, dx * inner, dy * inner, 0f).setColor(color)
                out.addVertex(matrix, dx * outer, dy * outer, 0f).setColor(color)
            }
            val radius = (inner + outer) / 2f
            // DexDraw.disc with radius 2 spans five GUI units.
            val scale = (outer - inner) / 5f
            fun cap(fraction: Float) {
                val angle = Math.toRadians(120.0 + 300.0 * fraction)
                val pose = g.pose()
                pose.pushPose()
                pose.translate(radius * cos(angle).toFloat(), radius * sin(angle).toFloat(), 0f)
                pose.scale(scale, scale, 1f)
                pose.translate(-.5f, -.5f, 0f)
                DexDraw.disc(g, 0, 0, 2, color)
                pose.popPose()
            }
            cap(0f)
            cap(amount)
        }
        arc(r + 3f, r + 6f, 1f, track)
        if (progress > 0f) arc(r + 3.5f, r + 5.5f, progress, green)
        val levelColor = 0xFF26723B.toInt()
        val label = badgeNumber(level, levelColor, prefix = "Lv.")
        val width = mc.font.width(label)
        val scale = minOf(.76f, (minOf(r, 27) - 5f) / width)
        val half = ceil(width * scale / 2).toInt() + 3
        val badgeTop = r + 1
        DexDraw.roundRect(g, -half, badgeTop, half * 2, 10, track, 5f)
        DexDraw.roundRect(g, 1 - half, badgeTop + 1, half * 2 - 2, 8, -1, 4f)
        DexDraw.scaled(g, mc.font, label, -width * scale / 2, badgeTop + 5f - 4f * scale, scale, levelColor)
    }

    private fun draw(g: GuiGraphics, mc: Minecraft, partial: Float) {
        if (!visible(mc)) return
        val player = mc.player ?: return
        val settings = HudSettings.current
        val scale = settings.scale / 100f
        val pose = g.pose()
        pose.pushPose()
        try {
            pose.translate(g.guiWidth() * (1f - scale), g.guiHeight() * (1f - scale), 0f)
            pose.scale(scale, scale, 1f)
            drawScaled(g, mc, player, partial, settings, scale)
        } finally {
            pose.popPose()
        }
    }

    private fun drawScaled(g: GuiGraphics, mc: Minecraft, player: Player, partial: Float, settings: HudSettings, scale: Float) {
        val r = (minOf(g.guiHeight() / 7, g.guiWidth() / 9).coerceIn(24, 44) * .9f).roundToInt()
        val x = g.guiWidth() - r - 16
        val clockRight = x - r + 2
        val clockWidth = minOf(30, r)
        val span = if (settings.clock) g.guiWidth() - clockRight + clockWidth else 2 * r + 23
        val bottom = if (span * scale > g.guiWidth() / 2 - 100) ceil(56f / scale).toInt() else 4
        val badgeBottom = g.guiHeight() - bottom
        // Small maps need extra clearance between the degree badge and the XP arc.
        val clearance = if (settings.heading && settings.xp) maxOf(0, 28 - r) else 0
        val y = badgeBottom - 10 - r - clearance
        if (settings.clock) ClockHud.draw(g, clockRight, badgeBottom, clockWidth)
        if (!ready || world !== mc.level) return
        val p = player.getPosition(partial)
        val u = (p.x - originX).toFloat()
        val v = (p.z - originZ).toFloat()
        if (u !in RANGE.toFloat()..(SIZE - RANGE).toFloat() || v !in RANGE.toFloat()..(SIZE - RANGE).toFloat()) return
        val heading = (player.getViewYRot(partial) + 180f).mod(360f)
        val angle = Math.toRadians(-heading.toDouble())
        val c = cos(angle).toFloat()
        val s = sin(angle).toFloat()
        val ink = 0xFF142C42.toInt()
        DexDraw.disc(g, x, y, r + if (settings.xp) 6 else 4, LightTheme.ACCENT_PALE)
        DexDraw.disc(g, x, y, r + 1, -1)
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x + .5f, y + .5f, 0f)
        g.flush()
        RenderSystem.setShader(GameRenderer::getPositionTexShader)
        RenderSystem.setShaderTexture(0, id)
        val mesh = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_TEX)
        val matrix = pose.last().pose()
        mesh.addVertex(matrix, 0f, 0f, 0f).setUv(u / SIZE, v / SIZE)
        for ((dx, dy) in circle) {
            mesh.addVertex(matrix, dx * r, dy * r, 0f)
                .setUv((u + RANGE * (dx * c + dy * s)) / SIZE, (v + RANGE * (dy * c - dx * s)) / SIZE)
        }
        BufferUploader.drawWithShader(mesh.buildOrThrow())
        CompassArt.ticks(g, r + 3f, light = true)
        if (settings.xp) experience(g, mc, player, r)
        drawMarkers(g, player, p, partial, r, c, s)
        CompassArt.needle(g, 6f, 4.5f, ink, ink, 4.5f)
        CompassArt.needle(g, 4.6f, 3.2f, -1, -1, 3f)
        // Keep the outer edge tangent to the map without rounding the center to GUI pixels.
        val markerRadius = 5
        val northRadius = r - markerRadius
        pose.translate(s * northRadius, -c * northRadius, 0f)
        pose.pushPose()
        pose.translate(-.5f, -.5f, 0f)
        DexDraw.disc(g, 0, 0, markerRadius, -1)
        DexDraw.disc(g, 0, 0, markerRadius - 1, 0xFFE34454.toInt())
        pose.popPose()
        pose.scale(.78f, .78f, 1f)
        pose.translate(-mc.font.width("N") * .5f, -4f, 0f)
        g.drawString(mc.font, "N", 0, 0, -1, false)
        pose.popPose()

        if (!settings.heading) return
        val label = badgeNumber(heading.roundToInt() % 360, LightTheme.ACCENT_TEXT, suffix = "°")
        val labelX = x + r + 3
        val labelY = badgeBottom - 5
        DexDraw.roundRect(g, labelX - 10, labelY - 5, 21, 10, LightTheme.ACCENT_BORDER, 5f)
        DexDraw.roundRect(g, labelX - 9, labelY - 4, 19, 8, -1, 4f)
        val size = minOf(.68f, 16f / mc.font.width(label))
        DexDraw.scaled(g, mc.font, label, labelX + .5f - mc.font.width(label) * size / 2,
            labelY - 4f * size, size, LightTheme.ACCENT_TEXT)
    }
}
