package com.wagyumon.client.pokedex

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.spawn.DexHabitatIndex
import com.wagyumon.feature.spawn.DexHabitats
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents

object DexHabitatClient {
    @Volatile var index = DexHabitatIndex(emptyList())
        private set

    fun register() {
        WagyumonClientNetwork.receive(DexHabitats.Payload.TYPE) { payload, _ ->
            index = DexHabitatIndex(payload.entries)
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            index = DexHabitatIndex(emptyList())
        }
    }
}
