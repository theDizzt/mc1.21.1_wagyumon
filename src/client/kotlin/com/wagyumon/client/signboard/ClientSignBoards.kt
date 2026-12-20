package com.wagyumon.client.signboard

import com.mojang.blaze3d.platform.NativeImage
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.signboard.*
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import java.security.MessageDigest
import java.util.HexFormat

object ClientSignBoards {
    data class Visual(val design: SignDesign, val texture: ResourceLocation, val mesh: SignBoardMesh)
    private var generation = 0
    private var offered = emptySet<String>()
    private val visuals = mutableMapOf<String, Visual>()
    private val local = LinkedHashMap<String, Visual>(128, 0.75f, true)
    private val requested = mutableMapOf<String, Long>()
    private var lastTick = -1L
    private var sent = 0
    @JvmStatic fun localVisual(entity: SignBoardEntity): Visual? {
        val key = entity.visualId()
        local[key]?.let { return it }
        val tick = entity.level?.gameTime ?: return null
        if (tick != lastTick) { lastTick = tick; sent = 0 }
        if (sent >= 3 || (requested[key] ?: -1) > tick) return null
        requested.entries.removeIf { it.value <= tick }
        requested[key] = tick + 60
        sent++
        WagyumonClientNetwork.send(SignViewRequest(entity.blockPos))
        return null
    }
    @JvmStatic fun get(id: String): Visual? = visuals[id]
    fun register() {
        WagyumonClientNetwork.receive(SignCatalogPayload.TYPE) { payload, client ->
            generation = payload.generation; offered = payload.ids.toSet()
            local.values.forEach { client.textureManager.release(it.texture) }
            local.clear(); requested.clear()
            visuals.keys.filter { it !in offered }.forEach { client.textureManager.release(visuals.remove(it)!!.texture) }
        }
        WagyumonClientNetwork.receive(SignDesignPayload.TYPE) { payload, client ->
            val d = payload.design
            val personal = d.id.startsWith("@") && requested.remove(d.id) != null
            if (payload.generation == generation && (personal || d.id in offered)) {
                validateSignPng(d.png)
                val pixels = NativeImage.read(java.io.ByteArrayInputStream(d.png)) // read(byte[]) copies onto the 64KB LWJGL stack
                var texture: DynamicTexture? = null
                try {
                    val mesh = SignBoardMesh(pixels)
                    val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(d.id.toByteArray(Charsets.UTF_8)))
                    val id = Wagyumon.id("sign_boards/$hash")
                    texture = DynamicTexture(pixels)
                    client.textureManager.register(id, texture)
                    if (personal) {
                        local[d.id] = Visual(d, id, mesh)
                        if (local.size > 128) client.textureManager.release(local.remove(local.keys.first())!!.texture)
                    } else visuals[d.id] = Visual(d, id, mesh)
                } catch (e: Exception) {
                    if (texture == null) pixels.close() else texture.close()
                    throw e
                }
            }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, client ->
            visuals.values.forEach { client.textureManager.release(it.texture) }
            visuals.clear(); offered = emptySet(); generation = 0
            local.values.forEach { client.textureManager.release(it.texture) }
            local.clear(); requested.clear()
        }
    }
}
