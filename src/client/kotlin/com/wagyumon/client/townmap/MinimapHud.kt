package com.wagyumon.client.townmap

import com.cobblemon.mod.common.client.CobblemonClient
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.mojang.math.Axis
import com.wagyumon.Wagyumon
import com.wagyumon.client.pokedex.DexDraw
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
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.material.MapColor
import kotlin.math.*

internal object CompassArt {
    fun ticks(g: GuiGraphics, radius: Float) {
        val pose = g.pose()
        val out = g.bufferSource().getBuffer(RenderType.gui())
        pose.pushPose()
        repeat(32) { i ->
            val major = i % 4 == 0
            val color = if (major) 0xFFE0F4FF.toInt() else 0xAA87ADBF.toInt()
            val inner = -radius + if (major) 2.5f else 1f
            val w = if (major) .55f else .32f
            val matrix = pose.last().pose()
            out.addVertex(matrix, -w, -radius, 0f).setColor(color)
            out.addVertex(matrix, -w, inner, 0f).setColor(color)
            out.addVertex(matrix, w, inner, 0f).setColor(color)
            out.addVertex(matrix, w, -radius, 0f).setColor(color)
            pose.mulPose(Axis.ZP.rotationDegrees(11.25f))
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

/** A north-up terrain snapshot. Only the texture coordinates rotate with the player. */
internal object MinimapHud {
    private const val SIZE = 128
    private const val RANGE = 44
    private val id = Wagyumon.id("townmap/minimap")
    private var world: ClientLevel? = null
    private var texture: DynamicTexture? = null
    private var row = 0
    private var originX = 0
    private var originZ = 0
    private var nextX = 0
    private var nextZ = 0
    private var ready = false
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
        row = 0
    }

    private fun visible(mc: Minecraft) = !mc.options.hideGui && mc.screen == null &&
        CobblemonClient.battle == null && mc.player != null && mc.level != null

    private fun update(mc: Minecraft) {
        if (world !== mc.level) clear(mc)
        if (!visible(mc) || mc.isPaused) return
        val level = mc.level ?: return
        val player = mc.player ?: return
        world = level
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
                    var pixel = 0xFF49301C.toInt()
                    if (chunk != null) {
                        val top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx and 15, z and 15)
                        for (y in top downTo max(level.minBuildHeight, top - 6)) {
                            pos.set(wx, y, z)
                            val color = chunk.getBlockState(pos).getMapColor(level, pos)
                            if (color == MapColor.NONE) continue
                            val shade = if (color == MapColor.WATER) 210 else (222 + y - level.seaLevel).coerceIn(164, 255)
                            val rgb = color.col
                            val red = (rgb shr 16 and 255) * shade / 255
                            val green = (rgb shr 8 and 255) * shade / 255
                            val blue = (rgb and 255) * shade / 255
                            pixel = 0xFF000000.toInt() or (blue shl 16) or (green shl 8) or red
                            break
                        }
                    }
                    pixels.setPixelRGBA(i++, j, pixel)
                }
            }
        }
        row = end % SIZE
        if (row == 0) {
            map.upload()
            originX = nextX
            originZ = nextZ
            ready = true
        }
    }

    private fun draw(g: GuiGraphics, mc: Minecraft, partial: Float) {
        if (!ready || !visible(mc) || world !== mc.level) return
        val player = mc.player ?: return
        val p = player.getPosition(partial)
        val u = (p.x - originX).toFloat()
        val v = (p.z - originZ).toFloat()
        if (u !in RANGE.toFloat()..(SIZE - RANGE).toFloat() || v !in RANGE.toFloat()..(SIZE - RANGE).toFloat()) return
        val r = (minOf(g.guiHeight() / 7, g.guiWidth() / 9).coerceIn(24, 44) * .9f).roundToInt()
        val x = g.guiWidth() - r - 12
        val bottom = if (x - r - 8 < g.guiWidth() / 2 + 100) 58 else 12
        val y = g.guiHeight() - r - bottom
        val heading = (player.getViewYRot(partial) + 180f).mod(360f)
        val angle = Math.toRadians(-heading.toDouble())
        val c = cos(angle).toFloat()
        val s = sin(angle).toFloat()
        val ink = 0xFF142C42.toInt()
        DexDraw.disc(g, x, y + 1, r + 5, 0x66000000)
        DexDraw.disc(g, x, y, r + 4, ink)
        DexDraw.disc(g, x, y, r + 1, 0xFFA9DADF.toInt())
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
        CompassArt.ticks(g, r + 4f)
        CompassArt.needle(g, 7f, 5f, ink, ink, 5f)
        CompassArt.needle(g, 5.5f, 3.6f, -1, 0xFF75EDFA.toInt(), 3.5f)
        pose.popPose()
        val nx = x + (s * (r + 2)).roundToInt()
        val ny = y - (c * (r + 2)).roundToInt()
        DexDraw.disc(g, nx, ny, 6, ink)
        DexDraw.disc(g, nx, ny, 5, 0xFFD73845.toInt())
        pose.pushPose()
        pose.translate(nx + .5f, ny + .5f, 0f)
        pose.scale(.95f, .95f, 1f)
        pose.translate(-mc.font.width("N") * .5f, -4f, 0f)
        g.drawString(mc.font, "N", 0, 0, -1, false)
        pose.popPose()

        // Leave room for the north marker when looking straight north.
        val label = "${heading.roundToInt() % 360}°"
        val labelY = y - r - 16
        DexDraw.roundRect(g, x - 12, labelY - 5, 25, 10, ink, 5f)
        pose.pushPose()
        pose.translate(x + .5f, labelY.toFloat(), 0f)
        pose.scale(.75f, .75f, 1f)
        pose.translate(-mc.font.width(label) * .5f, -4f, 0f)
        g.drawString(mc.font, label, 0, 0, -1, false)
        pose.popPose()
    }
}
