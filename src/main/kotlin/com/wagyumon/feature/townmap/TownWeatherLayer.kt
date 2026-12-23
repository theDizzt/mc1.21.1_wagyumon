package com.wagyumon.feature.townmap

import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.weather.RegionWeatherModule
import com.wagyumon.feature.weather.WeatherType
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.MinecraftServer
import java.util.UUID

data class TownWeatherRequest(val token: UUID, val revision: Int) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TownWeatherRequest>("town_weather_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TownWeatherRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = TownWeatherRequest(buf.readUUID(), buf.readInt())
            override fun encode(buf: RegistryFriendlyByteBuf, value: TownWeatherRequest) {
                buf.writeUUID(value.token)
                buf.writeInt(value.revision)
            }
        }
    }
}

data class TownWeatherPayload(val token: UUID, val revision: Int, val world: WeatherType,
                              val places: Map<String, WeatherType>, val mask: ByteArray) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val W = 256
        const val H = 192
        val TYPE = WagyumonNetwork.type<TownWeatherPayload>("town_weather")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TownWeatherPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): TownWeatherPayload {
                val token = buf.readUUID()
                val revision = buf.readInt()
                val world = buf.readEnum(WeatherType::class.java)
                val count = buf.readVarInt()
                require(count in 0..256)
                val places = buildMap {
                    repeat(count) { put(buf.readUtf(128), buf.readEnum(WeatherType::class.java)) }
                }
                val size = W * H
                val mask = buf.readByteArray(size)
                require(mask.size == size)
                return TownWeatherPayload(token, revision, world, places, mask)
            }

            override fun encode(buf: RegistryFriendlyByteBuf, value: TownWeatherPayload) {
                buf.writeUUID(value.token)
                buf.writeInt(value.revision)
                buf.writeEnum(value.world)
                buf.writeVarInt(value.places.size)
                value.places.forEach { (id, weather) ->
                    buf.writeUtf(id, 128)
                    buf.writeEnum(weather)
                }
                buf.writeByteArray(value.mask)
            }
        }
    }
}

/** The client requests changes only while the overlay is visible. No world chunks are read. */
internal object TownWeatherLayer {
    const val W = TownWeatherPayload.W
    const val H = TownWeatherPayload.H
    private class Session(val token: UUID, val map: TownMapConfig, var last: Int? = null)
    private val sessions = mutableMapOf<UUID, Session>()
    private var revision = 0
    private var cachedMap: TownMapConfig? = null
    private var cachedRules = emptyMap<String, WeatherType>()
    private var cachedRevision = -1L
    private var cached: TownWeatherPayload? = null

    fun open(player: UUID, token: UUID, map: TownMapConfig) { sessions[player] = Session(token, map) }
    fun leave(player: UUID) { sessions.remove(player) }
    fun invalidate() { cached = null; cachedMap = null }
    fun clear() { sessions.clear(); invalidate() }

    fun register() {
        WagyumonNetwork.s2c(TownWeatherPayload.TYPE, TownWeatherPayload.CODEC)
        WagyumonNetwork.c2s(TownWeatherRequest.TYPE, TownWeatherRequest.CODEC) { request, player ->
            val session = sessions[player.uuid] ?: return@c2s
            val now = player.server.tickCount
            if (session.token != request.token || session.last?.let { now - it < 10 } == true) return@c2s
            session.last = now
            val state = snapshot(player.server, session) ?: return@c2s
            if (request.revision != state.revision) WagyumonNetwork.send(player, state.copy(token = session.token))
        }
    }

    private fun snapshot(server: MinecraftServer, session: Session): TownWeatherPayload? {
        val map = session.map
        val level = server.allLevels.firstOrNull { it.dimension().location().toString() == map.dimension } ?: return null
        val world = when {
            level.isThundering -> WeatherType.THUNDER
            level.isRaining -> WeatherType.RAIN
            else -> WeatherType.CLEAR
        }
        val rules = RegionWeatherModule.mapWeather()
        cached?.let {
            if (cachedMap === map && cachedRevision == RegionModule.revision &&
                cachedRules == rules && it.world == world) return it
        }
        val ids = map.places.mapTo(hashSetOf()) { it.region }
        val active = rules.filterKeys { it in ids }
        val mask = TownMapArtwork.weatherMask(map, RegionModule.definitions(), active.mapValues { it.value.ordinal + 1 })
        cachedMap = map
        cachedRevision = RegionModule.revision
        cachedRules = rules
        return TownWeatherPayload(session.token, ++revision, world, active, mask).also { cached = it }
    }
}
