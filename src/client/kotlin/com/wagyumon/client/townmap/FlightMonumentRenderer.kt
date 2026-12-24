package com.wagyumon.client.townmap

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.townmap.FlightGeometry
import com.wagyumon.feature.townmap.FlightMarkers
import com.wagyumon.feature.townmap.FlightMonument
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.phys.AABB

/** Render at the exact landing point without placing blocks or occupying the arrival hitbox. */
internal object FlightMonumentRenderer {
    private class Marker(val spot: FlightMonument) {
        val body = AABB(spot.x - 1, spot.y, spot.z - 1, spot.x + 1, spot.y + (if (spot.floorOnly) .07 else 3.05), spot.z + 1)
        // The four-block nameplate rotates on both axes, independently of the crest.
        val label = AABB(spot.x - 2.1, spot.y + 1.15, spot.z - 2.1, spot.x + 2.1, spot.y + 5.35, spot.z + 2.1)
    }

    private var dimension = ""
    private var markers = emptyList<Marker>()
    private val labels = ArrayList<FlightMonument>()
    private val textures = FlightGeometry.Material.entries.map { ResourceLocation.withDefaultNamespace("block/" + it.texture) }
    private val sprites = arrayOfNulls<TextureAtlasSprite>(textures.size)

    fun register() {
        WagyumonClientNetwork.receive(FlightMarkers.TYPE) { packet, _ ->
            dimension = packet.dimension
            markers = packet.spots.map(::Marker)
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            dimension = ""; markers = emptyList(); labels.clear(); sprites.fill(null)
        }
        WorldRenderEvents.AFTER_ENTITIES.register(::render)
    }

    private fun draw(mesh: List<FlightGeometry.Face>, pose: PoseStack.Pose, out: VertexConsumer) {
        for (i in mesh.indices) {
            val face = mesh[i]
            val sprite = sprites[face.material.ordinal]!!
            val n = face.normal
            for (j in 0..3) {
                val v = face.corners[j]
                out.addVertex(pose, v.x(), v.y(), v.z()).setColor(-1)
                    .setUv(if (j < 2) sprite.u0 else sprite.u1, if (j == 0 || j == 3) sprite.v0 else sprite.v1)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(pose, n.x(), n.y(), n.z())
            }
        }
    }

    private fun render(context: WorldRenderContext) {
        if (markers.isEmpty() || context.world().dimension().location().toString() != dimension) return
        val pose = context.matrixStack() ?: return
        val buffers = context.consumers() ?: return
        val frustum = context.frustum() ?: return
        val camera = context.camera()
        val eye = camera.position
        val client = Minecraft.getInstance()
        var out: VertexConsumer? = null
        labels.clear()
        for (marker in markers) {
            val spot = marker.spot
            val distance = eye.distanceToSqr(spot.x, spot.y, spot.z)
            if (distance > FlightGeometry.RANGE * FlightGeometry.RANGE) continue
            val detailed = distance <= FlightGeometry.DETAIL * FlightGeometry.DETAIL
            if (detailed && !spot.floorOnly && !client.options.hideGui && frustum.isVisible(marker.label)) labels.add(spot)
            if (!frustum.isVisible(marker.body)) continue
            if (out == null) {
                // Resolve once per visible frame so resource-pack swaps cannot leave stale UVs.
                val atlas = client.getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                for (i in textures.indices) sprites[i] = atlas.apply(textures[i])
                out = buffers.getBuffer(RenderType.entitySolid(InventoryMenu.BLOCK_ATLAS))
            }
            pose.pushPose()
            pose.translate(spot.x - eye.x, spot.y - eye.y, spot.z - eye.z)
            draw(FlightGeometry.floor(detailed), pose.last(), out)
            if (!spot.floorOnly) {
                pose.translate(0f, 2.65f, 0f)
                pose.mulPose(Axis.YP.rotationDegrees(-camera.yRot))
                draw(FlightGeometry.crest(detailed), pose.last(), out)
            }
            pose.popPose()
        }

        // Font rendering switches buffer types. Finish all solid geometry before drawing labels.
        for (spot in labels) {
            pose.pushPose()
            pose.translate(spot.x - eye.x, spot.y + 3.25 - eye.y, spot.z - eye.z)
            pose.mulPose(camera.rotation())
            val width = client.font.width(spot.name)
            val scale = minOf(.028f, 4f / width.coerceAtLeast(1))
            pose.scale(scale, -scale, scale)
            client.font.drawInBatch(spot.name, -width / 2f, 0f, -1, false,
                pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0xAA122B43.toInt(), LightTexture.FULL_BRIGHT)
            pose.popPose()
        }
    }
}
