package com.wagyumon.client.pokedex

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.spawn.DexHabitats
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents

/** 서버가 보낸 도감 서식지 목록 (종 id 경로 → 스폰 항목). 접속을 끊으면 비운다. */
object DexHabitatClient {
    @Volatile var bySpecies: Map<String, List<DexHabitats.Entry>> = emptyMap()
        private set

    fun register() {
        WagyumonClientNetwork.receive(DexHabitats.Payload.TYPE) { payload, _ ->
            bySpecies = payload.entries.groupBy { it.species }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> bySpecies = emptyMap() }
    }

    fun of(speciesPath: String): List<DexHabitats.Entry> = bySpecies[speciesPath].orEmpty()
}
