package com.wagyumon.client.townmap

import com.mojang.blaze3d.platform.NativeImage
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.townmap.*
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

object TownMapClient {
    private var info: TownMapPayload? = null
    private var data = byteArrayOf()
    private var offset = 0
    private var cachedHash = ""
    private var texture: ResourceLocation? = null
    private var error = false
    fun texture(payload: TownMapPayload) = texture.takeIf { cachedHash == payload.hash && payload.hash.isNotEmpty() }
    fun failed(payload: TownMapPayload) = info?.token == payload.token && error

    fun register() {
        TownNavigation.register()
        MinimapHud.register()
        FlightMonumentRenderer.register()
        WagyumonClientNetwork.receive(TownWeatherPayload.TYPE) { packet, client ->
            (client.screen as? TownMapScreen)?.weather?.receive(packet)
        }
        WagyumonClientNetwork.receive(TownFlyResult.TYPE) { result, client -> (client.screen as? TownMapScreen)?.flightResult(result) }
        WagyumonClientNetwork.receive(TownMapPayload.TYPE) { payload, client ->
            info = payload; offset = 0; error = false
            if (payload.hash != cachedHash) {
                texture?.let(client.textureManager::release); texture = null; cachedHash = ""
            }
            data = if (texture == null && payload.imageSize > 0) ByteArray(payload.imageSize) else byteArrayOf()
            if (client.player != null && client.level != null) {
                val dex = client.screen as? com.wagyumon.client.pokedex.DexDetailScreen
                client.setScreen(TownMapScreen(payload, dex?.takeIf { it.mapTarget != null }))
            }
        }
        WagyumonClientNetwork.receive(TownMapChunk.TYPE, ::receive)
        WagyumonClientNetwork.receive(RailwayUpdate.TYPE) { update, client ->
            (client.screen as? TownMapScreen)?.updateRailways(update)
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, client ->
            texture?.let(client.textureManager::release)
            texture = null; cachedHash = ""; info = null; data = byteArrayOf(); offset = 0; error = false
        }
    }
    private fun receive(chunk: TownMapChunk, client: Minecraft) {
        val current = info ?: return
        if (chunk.token != current.token || texture(current) != null || error) return
        if (chunk.offset != offset || chunk.bytes.size > data.size - offset) {
            error = true; data = byteArrayOf(); return
        }
        chunk.bytes.copyInto(data, offset); offset += chunk.bytes.size
        if (offset != data.size) return
        try {
            check(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)) == current.hash)
            val header = ByteBuffer.wrap(data)
            check(data.size >= 33 && header.getLong(0) == -8552249625308161526L && header.getInt(8) == 13 && header.getInt(12) == 0x49484452 &&
                header.getInt(16) == current.imageWidth && header.getInt(20) == current.imageHeight)
            val pixels = NativeImage.read(java.io.ByteArrayInputStream(data))
            var dynamic: DynamicTexture? = null
            try {
                check(pixels.width == current.imageWidth && pixels.height == current.imageHeight)
                dynamic = DynamicTexture(pixels)
                val id = Wagyumon.id("townmap/current")
                client.textureManager.register(id, dynamic)
                texture = id; cachedHash = current.hash
            } catch (e: Exception) { if (dynamic == null) pixels.close() else dynamic.close(); throw e }
        } catch (e: Exception) {
            error = true
            Wagyumon.LOGGER.warn("타운맵 이미지 표시 실패", e)
        } finally { data = byteArrayOf() }
    }
}
