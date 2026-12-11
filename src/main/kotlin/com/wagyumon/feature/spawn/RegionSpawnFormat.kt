package com.wagyumon.feature.spawn

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.wagyumon.feature.weather.WeatherType

/**
 * region_spawns.json 형식. Cobblemon 런타임 없이 검사·변환할 수 있는 부분만 모았다 (테스트 대상).
 *
 * 각 스폰 항목은 Cobblemon 의 spawn_pool_world 항목과 같은 형식이고, 다음만 더 받는다.
 * - `habitat`: land(육상) / water(수중) / surface(수면) / seafloor(해저) / lava(용암 바닥) / air(공중).
 *   air도 grounded 후보로 조건을 평가하지만, AirSpawns가 월드 삽입 전에 공중 위치를 검사·지정한다.
 * - `weather`: 이 날씨일 때만 스폰 (예: ["sandstorm"]). 영역 날씨(region_weather.json) 기준이고,
 *   영역 날씨가 없는 곳에서는 월드 날씨(맑음/비/뇌우)로 판정한다.
 * - 생략 시 기본값: type=pokemon, bucket=common, id=wagyumon-<영역>-<번호>.
 */
object RegionSpawnFormat {
    const val SCHEMA_VERSION = 1

    val HABITATS = mapOf(
        "land" to "grounded",
        "water" to "submerged",
        "surface" to "surface",
        "seafloor" to "seafloor",
        "lava" to "lavafloor",
        "air" to "grounded",
    )
    private val POSITION_TYPES = HABITATS.values.toSet()
    private val REGION_ID = Regex("[a-z0-9_./-]{1,64}")
    private const val MAX_SPAWNS = 4096

    /** [weather] 가 비어 있으면 날씨와 무관. */
    data class Entry(val json: JsonObject, val weather: Set<WeatherType>, val air: Boolean = false)
    data class Table(val regionId: String, val replaceDefault: Boolean, val spawns: List<Entry>, val airMinHeight: Int = 4, val airMaxHeight: Int = 12, val bucketChances: Map<String, Double>? = null, val maxWild: Int = 32, val spawnIntervalSeconds: Int = 0)
    val BUCKETS = listOf("common", "uncommon", "rare", "ultra-rare", "boss")
    fun bucketChances(value: com.google.gson.JsonElement?): Map<String, Double>? {
        if (value == null) return null
        require(value.isJsonObject) { "bucketChances는 객체여야 합니다." }
        require(value.asJsonObject.keySet() == BUCKETS.toSet()) { "희귀도 5개 등급의 확률을 모두 입력하세요." }
        val chances = BUCKETS.associateWith { key ->
            val number = value.asJsonObject[key]
            require(number.isJsonPrimitive && number.asJsonPrimitive.isNumber) { "$key 확률은 숫자여야 합니다." }
            number.asDouble.also { require(it.isFinite() && it in 0.0..100.0) { "$key 확률은 0~100입니다." } }
        }
        require(kotlin.math.abs(chances.values.sum() - 100.0) < 0.000001) { "등급 확률의 합계는 100%여야 합니다." }
        return chances
    }
    data class Parsed(val enabled: Boolean, val tables: List<Table>, val blockDefaultSpawns: Boolean = true)

    /** 파일 전체를 검사한다. 잘못된 곳이 있으면 위치를 담은 [IllegalArgumentException]. */
    fun parse(root: JsonObject): Parsed {
        val schema = root.get("schemaVersion")?.asInt ?: SCHEMA_VERSION
        require(schema == SCHEMA_VERSION) { "지원하지 않는 schemaVersion: $schema" }
        val enabled = root.get("enabled")?.asBoolean ?: false
        val block = root.get("blockDefaultSpawns")?.let {
            require(it.isJsonPrimitive && it.asJsonPrimitive.isBoolean) { "blockDefaultSpawns 는 true/false여야 합니다" }
            it.asBoolean
        } ?: true
        val regions = root.get("regions") ?: return Parsed(enabled, emptyList(), block)
        require(regions.isJsonObject) { "regions 는 { \"영역id\": {...} } 객체여야 합니다" }
        var total = 0
        val tables = regions.asJsonObject.entrySet().map { (regionId, value) ->
            require(REGION_ID.matches(regionId)) { "잘못된 영역 id: $regionId" }
            require(value.isJsonObject) { "$regionId: 객체여야 합니다" }
            val table = value.asJsonObject
            val airMin = table.get("airMinHeight")?.let { height(it.asString) } ?: 4
            val airMax = table.get("airMaxHeight")?.let { height(it.asString) } ?: 12
            require(airMin <= airMax) { "$regionId: 공중 최소 높이는 최대 높이 이하여야 합니다" }
            val spawns = table.get("spawns") ?: JsonArray()
            require(spawns.isJsonArray) { "$regionId.spawns 는 배열이어야 합니다" }
            val converted = spawns.asJsonArray.mapIndexed { index, element ->
                require(element.isJsonObject) { "$regionId.spawns[$index]: 객체여야 합니다" }
                val entry = element.asJsonObject
                Entry(toCobblemon(regionId, index, entry), weatherOf("$regionId.spawns[$index]", entry), entry.get("habitat")?.asString?.lowercase() == "air")
            }
            total += converted.size
            val chances = bucketChances(table.get("bucketChances"))
            if (chances != null) require(converted.all { it.json["bucket"].asString in BUCKETS }) { "$regionId: 확률 편집은 기본 5개 희귀도만 지원합니다." }
            val maxWild = table.get("maxWild")?.asString?.toIntOrNull() ?: if (table.has("maxWild")) error("maxWild는 정수여야 합니다") else 32
            val interval = table.get("spawnIntervalSeconds")?.asString?.toIntOrNull() ?: if (table.has("spawnIntervalSeconds")) error("spawnIntervalSeconds는 정수여야 합니다") else 0
            require(maxWild in -1..10000 && interval in 0..86400) { "$regionId: 최대 개체 수 -1~10000, 간격 0~86400초" }
            Table(regionId, table.get("replaceDefault")?.asBoolean ?: true, converted, airMin, airMax, chances, maxWild, interval)
        }
        require(total <= MAX_SPAWNS) { "스폰 항목이 너무 많습니다 ($total > $MAX_SPAWNS)" }
        require(tables.flatMap { t -> t.spawns.map { it.json.get("id").asString } }.let { it.size == it.toSet().size }) {
            "같은 스폰 id 가 여러 번 쓰였습니다"
        }
        return Parsed(enabled, tables, block)
    }

    /** "5" → 5..5, "3-7" → 3..7 (형식은 호출 전에 검사). */
    fun levelRange(value: String): Pair<Int, Int> {
        val parts = value.split('-').map { it.toInt() }
        return parts.first() to parts.last()
    }

    private fun height(value: String): Int = value.toIntOrNull()?.also {
        require(it in 2..128) { "공중 높이는 2~128 정수여야 합니다" }
    } ?: throw IllegalArgumentException("공중 높이는 정수여야 합니다")

    private fun weatherOf(where: String, entry: JsonObject): Set<WeatherType> {
        val value = entry.get("weather") ?: return emptySet()
        val ids = if (value.isJsonArray) value.asJsonArray.map { it.asString } else listOf(value.asString)
        require(ids.isNotEmpty()) { "$where.weather: 비어 있습니다" }
        return ids.map { WeatherType.byId(it) ?: throw IllegalArgumentException("$where.weather: 알 수 없는 날씨 '$it' (${WeatherType.IDS})") }.toSet()
    }

    /** 한 항목을 Cobblemon 스폰 항목 JSON 으로 바꾼다. 원본은 건드리지 않는다. */
    fun toCobblemon(regionId: String, index: Int, entry: JsonObject): JsonObject {
        val where = "$regionId.spawns[$index]"
        val out = entry.deepCopy()
        out.remove("weather")
        val pokemon = out.get("pokemon")
        require(pokemon != null && pokemon.isJsonPrimitive && pokemon.asString.isNotBlank()) { "$where: pokemon 이 비어 있습니다" }

        val habitat = out.remove("habitat")?.asString?.lowercase()
        val explicitType = out.get("spawnablePositionType")?.asString
        require(habitat == null || explicitType == null) { "$where: habitat 과 spawnablePositionType 중 하나만 쓰세요" }
        if (habitat != null) {
            val type = HABITATS[habitat] ?: throw IllegalArgumentException(
                "$where: 알 수 없는 habitat '$habitat' (${HABITATS.keys.joinToString()})")
            out.addProperty("spawnablePositionType", type)
            if (habitat == "air") {
                val condition = out.get("condition")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject().also { out.add("condition", it) }
                if (!condition.has("canSeeSky")) condition.addProperty("canSeeSky", true)
            }
        } else if (explicitType == null) {
            out.addProperty("spawnablePositionType", "grounded")
        } else {
            require(explicitType in POSITION_TYPES) { "$where: 알 수 없는 spawnablePositionType '$explicitType'" }
        }

        if (!out.has("type")) out.addProperty("type", "pokemon")
        require(out.get("type").asString == "pokemon") { "$where: type 은 pokemon 만 됩니다" }
        if (!out.has("bucket")) out.addProperty("bucket", "common")
        if (!out.has("id")) out.addProperty("id", "wagyumon-$regionId-${index + 1}")
        val weight = out.get("weight")?.asFloat
        require(weight != null && weight.isFinite() && weight > 0f) { "$where: weight 는 0보다 큰 숫자여야 합니다" }
        out.get("level")?.let { level ->
            require(Regex("\\d{1,3}(-\\d{1,3})?").matches(level.asString)) { "$where: level 은 \"5\" 또는 \"3-7\" 형식이어야 합니다" }
            val (min, max) = levelRange(level.asString)
            require(min in 1..100 && max in 1..100) { "$where: level 은 1~100 사이여야 합니다 (${level.asString})" }
            require(min <= max) { "$where: level 최소값이 최대값보다 큽니다 (${level.asString})" }
        }
        return out
    }
}
