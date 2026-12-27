package com.wagyumon.feature.tm

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

data class TmPartyEntry(val uuid: String, val name: String, val reason: String)
data class TmView(val mode: String = "sync", val machines: List<TmDefinition> = emptyList(), val revision: String = "",
    val selected: Int = 0, val message: String = "", val success: Boolean = true,
    val token: String = "", val party: List<TmPartyEntry> = emptyList(),
    val caseCounts: Map<Int, Int> = emptyMap(), val inventoryCounts: Map<Int, Int> = emptyMap(),
    val traits: Map<String, String> = if (mode == "sync") TmTraits.all() else TmTraits.forMachines(machines))
data class TmRequest(val action: String = "open", val number: Int = 0, val revision: String = "",
    val definition: TmDefinition? = null, val token: String = "", val pokemon: String = "", val amount: Int = 1,
    /** summary_learn: the move to replace (blank = add to a free slot or the bench). */
    val replace: String = "")

data class TmViewPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TmViewPayload>("tm_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TmViewPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TmViewPayload(buf.readUtf(750000))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TmViewPayload) { buf.writeUtf(value.json, 750000) }
        }
    }
}
data class TmRequestPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TmRequestPayload>("tm_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TmRequestPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TmRequestPayload(buf.readUtf(8192))
            override fun encode(buf: RegistryFriendlyByteBuf, value: TmRequestPayload) { buf.writeUtf(value.json, 8192) }
        }
    }
}
