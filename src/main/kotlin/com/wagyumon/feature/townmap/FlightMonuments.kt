package com.wagyumon.feature.townmap

import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

data class FlightMonument(val x: Double, val y: Double, val z: Double, val name: String, val floorOnly: Boolean)
data class FlightMarkers(val dimension: String, val spots: List<FlightMonument>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<FlightMarkers>("flight_monuments_v2")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, FlightMarkers> {
            override fun encode(buf: RegistryFriendlyByteBuf, value: FlightMarkers) {
                buf.writeUtf(value.dimension)
                buf.writeVarInt(value.spots.size)
                for (spot in value.spots) {
                    buf.writeDouble(spot.x).writeDouble(spot.y).writeDouble(spot.z)
                    buf.writeUtf(spot.name, 256)
                    buf.writeBoolean(spot.floorOnly)
                }
            }
            override fun decode(buf: RegistryFriendlyByteBuf): FlightMarkers {
                val dimension = buf.readUtf()
                val count = buf.readVarInt()
                require(count in 0..256)
                return FlightMarkers(dimension, List(count) {
                    FlightMonument(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readUtf(256), buf.readBoolean())
                })
            }
        }
    }
}

internal object FlightMonuments {
    private val sent = mutableMapOf<UUID, FlightMarkers>()
    private var revision = -1L
    private var spots = emptyMap<String, List<FlightMonument>>()

    fun register() = WagyumonNetwork.s2c(FlightMarkers.TYPE, FlightMarkers.CODEC)
    fun leave(player: ServerPlayer) { sent.remove(player.uuid) }
    fun clear() {
        com.wagyumon.Wagyumon.server?.let { WagyumonNetwork.broadcast(it, FlightMarkers("", emptyList())) }
        sent.clear()
        spots = emptyMap()
        revision = -1L
    }

    fun tick(server: MinecraftServer) {
        if (server.tickCount % 20 != 0) return
        if (RegionModule.definitions().isEmpty()) {
            if (spots.isNotEmpty()) clear()
            return
        }
        if (revision != RegionModule.revision) {
            revision = RegionModule.revision
            spots = RegionModule.definitions().filter { it.fly?.enabled == true }.groupBy({ it.dimension }) { region ->
                val fly = requireNotNull(region.fly)
                FlightMonument(fly.x, fly.y, fly.z, fly.name.trim().ifBlank { region.name.ifBlank { region.id } }.take(256), floorOnly = true)
            }
        }
        for (player in server.playerList.players) {
            val dimension = player.level().dimension().location().toString()
            val nearby = spots[dimension].orEmpty().filter { player.distanceToSqr(it.x, it.y, it.z) <= 96.0 * 96.0 }
            val packet = FlightMarkers(dimension, nearby.take(256))
            if (sent[player.uuid] != packet && WagyumonNetwork.send(player, packet)) sent[player.uuid] = packet
        }
    }
}
