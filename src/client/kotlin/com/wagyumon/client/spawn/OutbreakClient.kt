package com.wagyumon.client.spawn

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.spawn.OutbreakInfo
import com.wagyumon.feature.spawn.OutbreakPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.Util

object OutbreakClient {
    private var events = emptyMap<String, OutbreakInfo>()
    private var received = 0L
    private var serverTime = 0L
    private fun now() = serverTime + (Util.getMillis() - received) / 1000L

    fun register() {
        WagyumonClientNetwork.receive(OutbreakPayload.TYPE) { packet, _ ->
            received = Util.getMillis()
            serverTime = packet.time
            events = packet.active.associateBy { it.region }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> events = emptyMap() }
    }

    fun active(region: String) = events[region]?.takeIf { it.end > now() }

    fun description(info: OutbreakInfo): String {
        val name = PokemonSpecies.getByName(info.species)?.translatedName?.string ?: info.species
        val seconds = (info.end - now()).coerceAtLeast(0)
        return "$name · ${seconds / 60}분 ${seconds % 60}초"
    }
}
