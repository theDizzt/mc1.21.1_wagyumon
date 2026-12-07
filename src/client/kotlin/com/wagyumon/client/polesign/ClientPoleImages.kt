package com.wagyumon.client.polesign

import com.mojang.blaze3d.platform.NativeImage
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.polesign.*
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

/** RAM-only per-connection cache; no server-provided paths are written to disk. */
object ClientPoleImages {
    private var generation = 0
    private var images = emptyList<PoleImageInfo>()
    private val textures = mutableMapOf<String, ResourceLocation>()
    private var receiving = ""
    private var data = byteArrayOf()
    private var offset = 0

    fun register() {
        WagyumonClientNetwork.receive(PoleImageListPayload.TYPE) { payload, client ->
            generation = payload.generation
            images = payload.images
            val keep = images.map { it.hash }.toSet()
            textures.keys.filter { it !in keep }.forEach { hash -> client.textureManager.release(textures.remove(hash)!!) }
            resetTransfer()
        }
        WagyumonClientNetwork.receive(PoleImageChunkPayload.TYPE, ::receive)
        ClientPlayConnectionEvents.DISCONNECT.register { _, client ->
            textures.values.forEach(client.textureManager::release)
            textures.clear(); images = emptyList(); generation = 0; resetTransfer()
        }
    }
    private fun resetTransfer() { receiving = ""; data = byteArrayOf(); offset = 0 }

    private fun receive(payload: PoleImageChunkPayload, client: Minecraft) {
        if (payload.generation != generation || payload.hash in textures) return
        val info = images.firstOrNull { it.hash == payload.hash } ?: return
        if (payload.offset == 0) {
            receiving = payload.hash
            data = ByteArray(info.size)
            offset = 0
        }
        if (receiving != payload.hash || payload.offset != offset || payload.bytes.size > data.size - offset) {
            resetTransfer()
            return
        }
        payload.bytes.copyInto(data, offset)
        offset += payload.bytes.size
        if (offset != data.size) return
        try {
            check(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)) == info.hash)
            // Validate PNG dimensions before native decoding allocates image memory.
            val header = ByteBuffer.wrap(data)
            check(data.size >= 33 && header.getLong(0) == -8552249625308161526L && header.getInt(8) == 13 &&
                header.getInt(12) == 0x49484452 && header.getInt(16) == info.width && header.getInt(20) == info.height)
            val pixels = NativeImage.read(java.io.ByteArrayInputStream(data)) // read(byte[]) copies onto the 64KB LWJGL stack
            var texture: DynamicTexture? = null
            try {
                check(pixels.width == info.width && pixels.height == info.height)
                texture = DynamicTexture(pixels)
                val id = Wagyumon.id("pole_images/${info.hash}")
                client.textureManager.register(id, texture)
                textures[info.hash] = id
            } catch (e: Exception) {
                if (texture == null) pixels.close() else texture.close()
                throw e
            }
        } catch (e: Exception) {
            Wagyumon.LOGGER.warn("폴사인 광고 이미지를 표시하지 못했습니다: {}", e.message)
        } finally { resetTransfer() }
    }

    @JvmStatic fun texture(sign: PoleSignBlockEntity, time: Long): ResourceLocation =
        textureAt(sign, time / (sign.intervalSeconds() * 20L))

    /** The ad of rotation slot [slot] (game time / interval), so the renderer can blend two neighbouring slots. */
    @JvmStatic fun textureAt(sign: PoleSignBlockEntity, slot: Long): ResourceLocation {
        if (sign.usesFolderImages() && images.isNotEmpty()) {
            val index = Math.floorMod(slot, images.size.toLong()).toInt()
            textures[images[index].hash]?.let { return it }
        }
        return sign.bannerAt(slot)
    }
}
