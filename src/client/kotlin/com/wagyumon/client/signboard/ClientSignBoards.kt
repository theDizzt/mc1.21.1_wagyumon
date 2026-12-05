package com.wagyumon.client.signboard

import com.mojang.blaze3d.platform.NativeImage
import com.wagyumon.Wagyumon
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.signboard.*
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.HexFormat

object ClientSignBoards {
    data class Visual(val design: SignDesign, val texture: ResourceLocation, val mesh: SignBoardMesh)
    private var generation = 0
    private var offered = emptySet<String>()
    private val visuals = mutableMapOf<String, Visual>()
    @JvmStatic fun get(id: String): Visual? = visuals[id]
    fun register() {
        WagyumonClientNetwork.receive(SignCatalogPayload.TYPE) { payload, client ->
            generation = payload.generation; offered = payload.ids.toSet()
            visuals.keys.filter { it !in offered }.forEach { client.textureManager.release(visuals.remove(it)!!.texture) }
        }
        WagyumonClientNetwork.receive(SignDesignPayload.TYPE) { payload, client ->
            val d = payload.design
            if (payload.generation == generation && d.id in offered) {
                val header = ByteBuffer.wrap(d.png)
                require(d.png.size >= 33 && header.getLong(0) == -8552249625308161526L && header.getInt(8) == 13 && header.getInt(12) == 0x49484452)
                require(header.getInt(16) in 1..128 && header.getInt(20) in 1..128)
                val pixels = NativeImage.read(java.io.ByteArrayInputStream(d.png)) // read(byte[]) copies onto the 64KB LWJGL stack
                var texture: DynamicTexture? = null
                try {
                    val mesh = SignBoardMesh(pixels)
                    val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(d.id.toByteArray(Charsets.UTF_8)))
                    val id = Wagyumon.id("sign_boards/$hash")
                    texture = DynamicTexture(pixels)
                    client.textureManager.register(id, texture)
                    visuals[d.id] = Visual(d, id, mesh)
                } catch (e: Exception) {
                    if (texture == null) pixels.close() else texture.close()
                    throw e
                }
            }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, client ->
            visuals.values.forEach { client.textureManager.release(it.texture) }
            visuals.clear(); offered = emptySet(); generation = 0
        }
    }
}
