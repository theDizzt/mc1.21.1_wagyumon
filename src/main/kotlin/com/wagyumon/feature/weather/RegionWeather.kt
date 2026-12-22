package com.wagyumon.feature.weather

import com.google.gson.JsonObject
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/** 영역 날씨 종류. [raining]/[thundering] 은 Cobblemon 스폰 조건(isRaining/isThundering)에 쓰는 값. */
enum class WeatherType(val id: String, val label: String, val raining: Boolean, val thundering: Boolean) {
    CLEAR("clear", "맑음", false, false),
    RAIN("rain", "비", true, false),
    THUNDER("thunder", "뇌우", true, true),
    SNOW("snow", "눈", true, false),
    SANDSTORM("sandstorm", "모래바람", false, false),
    HEAT("heat", "열기", false, false),
    ASH("ash", "화산재", false, false),
    FOG("fog", "안개", false, false);

    fun battleWeather(): String? = when (this) {
        RAIN, THUNDER -> "raindance"
        SNOW -> "snow"
        SANDSTORM -> "sandstorm"
        HEAT -> "wagyuheat"
        ASH -> "wagyuash"
        CLEAR, FOG -> null
    }

    companion object {
        private val BY_ID = entries.associateBy { it.id }
        fun byId(id: String): WeatherType? = BY_ID[id]
        val IDS: String get() = entries.joinToString { it.id }
    }
}

/** 서버 → 클라: 지금 플레이어에게 보일 영역 날씨. 빈 문자열 = 영역 날씨 없음 (월드 날씨를 따름). */
data class RegionWeatherPayload(val weather: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<RegionWeatherPayload> = WagyumonNetwork.type("region_weather")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, RegionWeatherPayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf) = RegionWeatherPayload(buffer.readUtf(32))
            override fun encode(buffer: RegistryFriendlyByteBuf, value: RegionWeatherPayload) { buffer.writeUtf(value.weather, 32) }
        }
    }
}

/**
 * region_weather.json 형식 (Cobblemon/Minecraft 런타임 없이 검사, 테스트 대상).
 *
 * ```json
 * { "schemaVersion": 1, "enabled": true, "cycleMinutes": 20,
 *   "regions": {
 *     "zone36": { "fixed": "sandstorm" },
 *     "zone02": { "weights": { "clear": 60, "rain": 30, "thunder": 10 }, "cycleMinutes": 15 } } }
 * ```
 */
object RegionWeatherFormat {
    const val SCHEMA_VERSION = 1
    private val REGION_ID = Regex("[a-z0-9_./-]{1,64}")

    /** [fixed] 가 있으면 고정, 없으면 [weights] 비율로 [cycleMinutes] 마다 다시 뽑는다. */
    data class Rule(val regionId: String, val fixed: WeatherType?, val weights: Map<WeatherType, Double>, val cycleMinutes: Double)
    data class Parsed(val enabled: Boolean, val rules: List<Rule>)

    fun parse(root: JsonObject): Parsed {
        val schema = root.get("schemaVersion")?.asInt ?: SCHEMA_VERSION
        require(schema == SCHEMA_VERSION) { "지원하지 않는 schemaVersion: $schema" }
        val enabled = root.get("enabled")?.asBoolean ?: false
        val defaultCycle = root.get("cycleMinutes")?.asDouble ?: 20.0
        requireCycle(defaultCycle, "cycleMinutes")
        val regions = root.get("regions") ?: return Parsed(enabled, emptyList())
        require(regions.isJsonObject) { "regions 는 { \"영역id\": {...} } 객체여야 합니다" }
        val rules = regions.asJsonObject.entrySet().map { (regionId, value) ->
            require(REGION_ID.matches(regionId)) { "잘못된 영역 id: $regionId" }
            require(value.isJsonObject) { "$regionId: 객체여야 합니다" }
            val obj = value.asJsonObject
            val fixed = obj.get("fixed")?.asString?.let { weather(it, "$regionId.fixed") }
            val weightsJson = obj.get("weights")
            require((fixed == null) != (weightsJson == null)) { "$regionId: fixed 와 weights 중 하나만 쓰세요" }
            val weights = if (weightsJson == null) emptyMap() else {
                require(weightsJson.isJsonObject) { "$regionId.weights 는 { \"rain\": 30, ... } 객체여야 합니다" }
                weightsJson.asJsonObject.entrySet().associate { (id, w) ->
                    val weight = w.asDouble
                    require(weight.isFinite() && weight >= 0) { "$regionId.weights.$id: 0 이상의 숫자여야 합니다" }
                    weather(id, "$regionId.weights") to weight
                }.filterValues { it > 0 }.also { require(it.isNotEmpty()) { "$regionId.weights: 0보다 큰 비율이 하나 이상 있어야 합니다" } }
            }
            val cycle = obj.get("cycleMinutes")?.asDouble ?: defaultCycle
            requireCycle(cycle, "$regionId.cycleMinutes")
            Rule(regionId, fixed, weights, cycle)
        }
        return Parsed(enabled, rules)
    }

    /** 비율에 따라 하나를 고른다. [roll] 은 0 이상 1 미만. */
    fun pick(weights: Map<WeatherType, Double>, roll: Double): WeatherType {
        var left = roll * weights.values.sum()
        for ((type, weight) in weights) {
            left -= weight
            if (left < 0) return type
        }
        return weights.keys.last()
    }

    private fun weather(id: String, where: String) =
        WeatherType.byId(id) ?: throw IllegalArgumentException("$where: 알 수 없는 날씨 '$id' (${WeatherType.IDS})")

    private fun requireCycle(minutes: Double, where: String) =
        require(minutes.isFinite() && minutes >= 1 && minutes <= 1440) { "$where: 1~1440 분이어야 합니다" }
}
