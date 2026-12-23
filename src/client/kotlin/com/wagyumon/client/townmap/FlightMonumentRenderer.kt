package com.wagyumon.client.townmap

import com.mojang.math.Axis
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.townmap.FlightMarkers
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks

/** Render at the exact landing point without placing blocks or occupying the arrival hitbox. */
internal object FlightMonumentRenderer {
    private var markers: FlightMarkers? = null

    fun register() {
        WagyumonClientNetwork.receive(FlightMarkers.TYPE) { packet, _ -> markers = packet }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> markers = null }
        WorldRenderEvents.AFTER_ENTITIES.register(::render)
    }

    private fun render(context: WorldRenderContext) {
        val data = markers ?: return
        if (data.spots.isEmpty() || context.world().dimension().location().toString() != data.dimension) return
        val pose = context.matrixStack() ?: return
        val buffers = context.consumers() ?: return
        val camera = context.camera()
        val eye = camera.position
        val client = Minecraft.getInstance()
        val light = LightTexture.FULL_BRIGHT
        fun part(block: Block, x: Float, y: Float, z: Float, w: Float, h: Float, depth: Float) {
            pose.pushPose()
            pose.translate(x - w / 2, y - h / 2, z - depth / 2)
            pose.scale(w, h, depth)
            client.blockRenderer.renderSingleBlock(block.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY)
            pose.popPose()
        }
        for (spot in data.spots) {
            val distance = eye.distanceToSqr(spot.x, spot.y, spot.z)
            if (distance > 64 * 64) continue
            pose.pushPose()
            pose.translate(spot.x - eye.x, spot.y - eye.y, spot.z - eye.z)
            // Octagonal landing ring with four gold compass points.
            for (i in 0..7) {
                pose.pushPose()
                pose.mulPose(Axis.YP.rotationDegrees(i * 45f))
                part(Blocks.LAPIS_BLOCK, 0f, .022f, .73f, .64f, .04f, .15f)
                part(if (i % 2 == 0) Blocks.GOLD_BLOCK else Blocks.QUARTZ_BLOCK,
                    0f, .05f, .73f, if (i % 2 == 0) .20f else .47f, .025f, .09f)
                pose.popPose()
            }
            if (spot.floorOnly) {
                pose.popPose()
                continue
            }
            // Winged crystal above head height. Keep the wings facing the viewer.
            pose.translate(0f, 2.65f, 0f)
            pose.mulPose(Axis.YP.rotationDegrees(-camera.yRot))
            for (sign in -1..1 step 2) {
                val side = sign.toFloat()
                for (i in 0..2) {
                    part(Blocks.QUARTZ_BLOCK, side * (.36f + i * .14f), -.12f + i * .14f,
                        0f, .35f + i * .06f, .125f, .14f)
                    part(Blocks.GOLD_BLOCK, side * (.525f + i * .17f), -.12f + i * .14f,
                        0f, .06f, .125f, .15f)
                }
            }
            pose.pushPose()
            pose.mulPose(Axis.ZP.rotationDegrees(45f))
            part(Blocks.GOLD_BLOCK, 0f, 0f, 0f, .49f, .49f, .24f)
            part(Blocks.DIAMOND_BLOCK, 0f, 0f, 0f, .36f, .36f, .30f)
            pose.popPose()
            pose.popPose()

            if (distance > 32 * 32 || client.options.hideGui) continue
            pose.pushPose()
            pose.translate(spot.x - eye.x, spot.y + 3.25 - eye.y, spot.z - eye.z)
            pose.mulPose(camera.rotation())
            val scale = minOf(.028f, 4f / client.font.width(spot.name).coerceAtLeast(1))
            pose.scale(scale, -scale, scale)
            client.font.drawInBatch(spot.name, -client.font.width(spot.name) / 2f, 0f, -1, false,
                pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0xAA122B43.toInt(), light)
            pose.popPose()
        }
    }
}
