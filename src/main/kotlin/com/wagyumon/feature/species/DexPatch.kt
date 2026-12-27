package com.wagyumon.feature.species

import com.google.gson.Gson
import com.wagyumon.core.network.WagyumonNetwork
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer

data class LearnChange(val move: String, val removed: List<String>, val added: List<String>)

/** Compare actual species data before and after applying local overrides. Never include pending edits. */
data class DexPatch(val species: String, val originalStats: List<Int>, val moves: List<LearnChange>) {
    companion object {
        private fun sources(data: SpeciesData): Map<String, Set<String>> {
            val index = linkedMapOf<String, MutableSet<String>>()
            fun add(move: String, source: String) {
                index.getOrPut(move) { linkedSetOf() }.add(source)
            }
            data.levelUp.sortedBy { it.level }.forEach { add(it.move, if (it.level == 0) "기본" else "Lv.${it.level}") }
            data.tm.forEach { add(it, "기술머신") }
            data.egg.forEach { add(it, "알 기술") }
            data.tutor.forEach { add(it, "가르침") }
            data.legacy.forEach { add(it, "과거 기술") }
            data.other.forEach { add(it.substringAfter(':'), if (it.startsWith("special:")) "특수" else "폼 변경") }
            return index
        }

        fun compare(id: String, original: SpeciesData, live: SpeciesData): DexPatch? {
            val stats = if (original.sameStats(live)) emptyList() else original.baseStats
            val before = sources(original)
            val after = sources(live)
            val changes = (before.keys + after.keys).mapNotNull { move ->
                val old = before[move].orEmpty()
                val new = after[move].orEmpty()
                if (old == new) null else LearnChange(move, (old - new).toList(), (new - old).toList())
            }
            return if (stats.isEmpty() && changes.isEmpty()) null else DexPatch(id, stats, changes)
        }
    }
}

data class DexPatchPayload(val first: Boolean, val last: Boolean, val part: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<DexPatchPayload>("dex_patches")
        private const val LIMIT = 60_000
        private val gson = Gson()
        private val codec = object : StreamCodec<RegistryFriendlyByteBuf, DexPatchPayload> {
            override fun encode(buf: RegistryFriendlyByteBuf, value: DexPatchPayload) {
                buf.writeBoolean(value.first)
                buf.writeBoolean(value.last)
                buf.writeUtf(value.part, LIMIT)
            }
            override fun decode(buf: RegistryFriendlyByteBuf) =
                DexPatchPayload(buf.readBoolean(), buf.readBoolean(), buf.readUtf(LIMIT))
        }

        fun parse(json: String) = gson.fromJson(json, Array<DexPatch>::class.java).associateBy { it.species }

        private var packets = emptyList<DexPatchPayload>()
        private fun refresh() {
            val parts = gson.toJson(SpeciesOverrides.dexPatches).chunked(LIMIT)
            packets = parts.mapIndexed { i, text -> DexPatchPayload(i == 0, i == parts.lastIndex, text) }
        }
        private fun send(player: ServerPlayer) {
            for (packet in packets) WagyumonNetwork.send(player, packet)
        }
        internal fun applyEdits(server: net.minecraft.server.MinecraftServer) {
            // Send actual data first. The comparison packet invalidates open dex views.
            for (update in SpeciesOverrides.reloadEdits()) WagyumonNetwork.broadcast(server, update)
            refresh()
            server.playerList.players.forEach(::send)
        }
        fun register() {
            WagyumonNetwork.s2c(TYPE, codec)
            WagyumonNetwork.s2c(SpeciesSavePayload.TYPE, SpeciesSavePayload.CODEC)
            ServerLifecycleEvents.SERVER_STARTED.register { refresh() }
            ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> send(handler.player) }
            ServerLifecycleEvents.END_DATA_PACK_RELOAD.register { server, _, success ->
                if (success) server.execute {
                    runCatching { applyEdits(server) }.onFailure {
                        com.wagyumon.Wagyumon.LOGGER.error("[종 편집] 리로드 후 도감 동기화 실패", it)
                    }
                }
            }
        }
    }
}
