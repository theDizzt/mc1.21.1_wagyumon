package com.wagyumon.feature.samples

import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.editor.PokemonSpec
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/** Public battle data only. No editor documents, IDs, revisions or trainer metadata. */
data class DexSample(
    val name: String, val species: String, val form: String, val level: Int,
    val nature: String, val mintedNature: String, val ability: String, val heldItem: String,
    val moves: List<String>, val ivs: List<Int>, val evs: List<Int>, val teraType: String
) {
    companion object {
        fun from(name: String, spec: PokemonSpec) = with(spec) {
            DexSample(name, species, form, level, nature, mintedNature, ability, heldItem, moves, ivs, evs, teraType)
        }
    }
}

data class DexSamplePage(val sequence: Int, val last: Boolean, val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<DexSamplePage>("dex_samples")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, DexSamplePage> {
            override fun decode(buf: RegistryFriendlyByteBuf) =
                DexSamplePage(buf.readVarInt(), buf.readBoolean(), buf.readUtf(262144))
            override fun encode(buf: RegistryFriendlyByteBuf, value: DexSamplePage) {
                buf.writeVarInt(value.sequence)
                buf.writeBoolean(value.last)
                buf.writeUtf(value.json, 262144)
            }
        }
    }
}

/** Select the current node and its descendants from the dex's depth-first evolution display. */
fun <T, K> sampleBranch(nodes: List<T>, current: T, key: (T) -> K, depth: (T) -> Int): List<T> {
    val start = nodes.indexOfFirst { key(it) == key(current) }
    if (start < 0) return listOf(current)
    val root = nodes[start]
    return (listOf(root) + nodes.drop(start + 1).takeWhile { depth(it) > depth(root) }).distinctBy(key)
}
