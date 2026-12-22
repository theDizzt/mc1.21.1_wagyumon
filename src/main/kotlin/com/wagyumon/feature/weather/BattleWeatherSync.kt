package com.wagyumon.feature.weather

import com.cobblemon.mod.common.battles.BattleRegistry
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.MinecraftServer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class BattleWeatherPayload(val battle: UUID, val weather: String, val suppressed: Boolean) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = WagyumonNetwork.type<BattleWeatherPayload>("battle_weather")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, BattleWeatherPayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf) =
                BattleWeatherPayload(buffer.readUUID(), buffer.readUtf(48), buffer.readBoolean())

            override fun encode(buffer: RegistryFriendlyByteBuf, value: BattleWeatherPayload) {
                buffer.writeUUID(value.battle)
                buffer.writeUtf(value.weather, 48)
                buffer.writeBoolean(value.suppressed)
            }
        }
    }
}

/** Graal runs on the battle thread. Only immutable samples cross into the server tick. */
object BattleWeatherSync {
    private val states = ConcurrentHashMap<UUID, BattleWeatherPayload>()
    private val sent = mutableMapOf<UUID, BattleWeatherPayload>()

    @JvmStatic fun update(id: UUID, weather: String, suppressed: Boolean) {
        if (weather.isEmpty() && id !in states.keys) return
        states[id] = BattleWeatherPayload(id, weather.take(48), suppressed)
    }

    @JvmStatic fun end(id: UUID) { states.remove(id) }

    fun flush(server: MinecraftServer) {
        if (server.tickCount % 5 != 0) return
        sent.entries.removeIf { it.value.battle !in states.keys || server.playerList.getPlayer(it.key) == null }
        states.forEach { (id, state) ->
            val battle = BattleRegistry.getBattle(id) ?: return@forEach
            val viewers = battle.players + battle.spectators.mapNotNull { server.playerList.getPlayer(it) }
            for (player in viewers) {
                if (sent[player.uuid] != state && WagyumonNetwork.send(player, state)) sent[player.uuid] = state
            }
        }
    }

    fun clear() {
        states.clear()
        sent.clear()
    }
}
