package com.wagyumon.feature.spawn

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionConfigFile
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.security.MessageDigest

data class SpawnEditRequest(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SpawnEditRequest>("spawn_edit_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpawnEditRequest> {
            override fun encode(b: RegistryFriendlyByteBuf, p: SpawnEditRequest) { b.writeUtf(p.json, 8192) }
            override fun decode(b: RegistryFriendlyByteBuf) = SpawnEditRequest(b.readUtf(8192))
        }
    }
}
data class SpawnEditView(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SpawnEditView>("spawn_edit_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpawnEditView> {
            override fun encode(b: RegistryFriendlyByteBuf, p: SpawnEditView) { b.writeUtf(p.json, 32768) }
            override fun decode(b: RegistryFriendlyByteBuf) = SpawnEditView(b.readUtf(32768))
        }
    }
}

object SpawnEditorGui {
    private data class ClearPermit(val region: String, val token: java.util.UUID, val expires: Int)
    private val clearPermits = mutableMapOf<java.util.UUID, ClearPermit>()
    private fun revision(root: JsonObject) = MessageDigest.getInstance("SHA-256")
        .digest(root.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun register() {
        val polls = mutableMapOf<java.util.UUID, Int>()
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> polls.remove(handler.player.uuid) }
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register { clearPermits.clear() }
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> clearPermits.remove(handler.player.uuid) }
        WagyumonNetwork.s2c(SpawnEditView.TYPE, SpawnEditView.CODEC)
        WagyumonNetwork.c2s(SpawnEditRequest.TYPE, SpawnEditRequest.CODEC) { packet, player ->
            if (!Permissions.isAdmin(player.createCommandSourceStack())) return@c2s
            try {
                val p = JsonParser.parseString(packet.json).asJsonObject
                val region = p["region"].asString
                val slot = p["slot"].asInt
                require(region.length <= 64 && slot in 0..4096)
                val action = p["action"].asString
                if (action == "monitor") {
                    val now = player.serverLevel().server.tickCount
                    if (polls[player.uuid]?.let { now - it < 15 } == true) return@c2s
                    polls[player.uuid] = now
                    val view = RegionSpawnModule.monitor(region, player)
                    WagyumonNetwork.send(player, SpawnEditView(view.toString()))
                    return@c2s
                }
                if (action == "get") open(player, region, slot, cached = p["catalogRevision"]?.asString)
                else if (action == "clearWild") {
                    val permit = clearPermits.remove(player.uuid)
                    require(permit != null && permit.region == region && permit.token.toString() == p["clearToken"].asString && player.server.tickCount <= permit.expires) { "정리 확인이 만료되었습니다. 새로고침하세요." }
                    val (removed, skipped) = SpawnPopulation.clear(region)
                    com.wagyumon.Wagyumon.LOGGER.info("[영역 야생 정리] {} 영역={} 삭제={} 보호={}", player.uuid, region, removed, skipped)
                    open(player, region, slot, "야생 ${removed}마리 정리, 사용 중 ${skipped}마리 보호")
                }
                else {
                    require(action in setOf("save", "delete", "replace", "enabled", "blockDefault", "airHeight", "odds", "conditions", "density", "outbreak", "stopOutbreak"))
                    val result = RegionSpawnEditor.save(player.createCommandSourceStack()) { root ->
                        require(p["revision"].asString == revision(root)) { "다른 편집으로 파일이 변경되었습니다. 새로고침 후 다시 편집하세요." }
                        if (action == "enabled") root.addProperty("enabled", p["value"].asBoolean)
                        else if (action == "blockDefault") root.addProperty("blockDefaultSpawns", p["value"].asBoolean)
                        else {
                            val table = RegionSpawnEditor.table(root, region)
                            val entries = RegionSpawnEditor.entries(table)
                            when (action) {
                                "stopOutbreak" -> table.remove("outbreak")
                                "outbreak" -> {
                                    require(slot < entries.size()) { "먼저 포켓몬을 저장하세요." }
                                    require(root["enabled"]?.asBoolean == true && table["maxWild"]?.asInt != 0) { "영역 스폰과 개체 수 설정을 확인하세요." }
                                    val delay = p["delay"].asString.toInt()
                                    require(delay in 0..10080) { "시작 대기는 0~10080분입니다." }
                                    val rule = p.getAsJsonObject("outbreak").deepCopy()
                                    rule.addProperty("pokemon", entries[slot].asJsonObject["pokemon"].asString)
                                    rule.addProperty("start", Outbreak.now() + delay * 60L)
                                    table.add("outbreak", Outbreak.read(rule).json())
                                }
                                "density" -> {
                                    val max = p["maxWild"].asString.toInt(); val seconds = p["interval"].asString.toInt()
                                    require(max in -1..32 && seconds in 0..86400) { "최대 개체 수 -1~32, 간격 0~86400초" }
                                    table.addProperty("maxWild", max); table.addProperty("spawnIntervalSeconds", seconds)
                                    p["targetWild"]?.let {
                                        val goal = it.asString.toInt()
                                        require(goal in 0..32) { "보충 목표 0~32마리" }
                                        table.addProperty("targetWild", goal)
                                    }
                                    p.get("distribution")?.asJsonObject?.let { incoming ->
                                        val target = table.get("distribution")?.asJsonObject ?: JsonObject()
                                        for (key in listOf("enabled", "gridSize", "maxPerGrid", "minDistance", "sameSpeciesDistance"))
                                            target.add(key, incoming.get(key) ?: error("분포 설정 누락"))
                                        table.add("distribution", target)
                                        Distribution.read(table)
                                    }
                                }
                                "odds" -> {
                                    if (p["value"].asBoolean) table.remove("bucketChances")
                                    else {
                                        RegionSpawnFormat.bucketChances(p["bucketChances"])
                                        require(p.has("bucketChances"))
                                        table.add("bucketChances", p["bucketChances"].deepCopy())
                                    }
                                }
                                "conditions" -> {
                                    require(slot < entries.size()) { "먼저 포켓몬 항목을 저장하세요." }
                                    val entry = entries[slot].asJsonObject
                                    if (p.has("time")) {
                                        val time = p["time"].asString
                                        require(time in listOf("", "day", "night"))
                                        val condition = entry.getAsJsonObject("condition") ?: JsonObject()
                                        if (time.isEmpty()) condition.remove("timeRange") else condition.addProperty("timeRange", time)
                                        if (condition.size() == 0) entry.remove("condition") else entry.add("condition", condition)
                                    }
                                    if (p.has("weather")) {
                                        val weather = p["weather"].asString.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                                        require(weather.size <= com.wagyumon.feature.weather.WeatherType.entries.size && weather.all { com.wagyumon.feature.weather.WeatherType.byId(it) != null }) { "날씨: ${com.wagyumon.feature.weather.WeatherType.IDS}" }
                                        if (weather.isEmpty()) entry.remove("weather")
                                        else entry.add("weather", com.google.gson.JsonArray().also { a -> weather.forEach(a::add) })
                                    }
                                }
                                "airHeight" -> {
                                    val min = p["min"].asInt; val max = p["max"].asInt
                                    require(min in 2..128 && max in min..128) { "공중 높이는 2~128, 최소 ≤ 최대여야 합니다." }
                                    table.addProperty("airMinHeight", min); table.addProperty("airMaxHeight", max)
                                }
                                "replace" -> table.addProperty("replaceDefault", p["value"].asBoolean)
                                "delete" -> { require(slot < entries.size()); entries.remove(slot) }
                                "save" -> {
                                    require(slot <= entries.size())
                                    val pokemon = p["pokemon"].asString.trim()
                                    val min = p["min"].asInt; val max = p["max"].asInt
                                    val weight = p["weight"].asDouble
                                    require(pokemon.isNotEmpty() && pokemon.length <= 2048)
                                    require(min in 1..100 && max in min..100)
                                    require(weight.isFinite() && weight in 0.000001..1000000.0)
                                    require(p["habitat"].asString in RegionSpawnFormat.HABITATS)
                                    require(p["bucket"].asString in listOf("common", "uncommon", "rare", "ultra-rare", "boss"))
                                    val entry = if (slot < entries.size()) entries[slot].asJsonObject else JsonObject()
                                    val autoBefore = RegionSpawnFormat.autoHabitat(entry["pokemon"]?.asString ?: "")
                                    // Keep following the region's stage levels when the shown automatic value was not changed.
                                    val levels = RegionSpawnFormat.stageLevels(table.get("levels"), region)
                                    val shown = setOfNotNull(RegionSpawnFormat.autoLevel(levels, entry["pokemon"]?.asString ?: ""),
                                        RegionSpawnFormat.autoLevel(levels, pokemon)).map { RegionSpawnFormat.levelRange(it) }
                                    val automatic = levels.isNotEmpty() && !entry.has("level") && (min to max) in shown
                                    entry.addProperty("pokemon", pokemon)
                                    if (automatic) entry.remove("level") else entry.addProperty("level", "$min-$max")
                                    entry.addProperty("weight", weight)
                                    entry.addProperty("bucket", p["bucket"].asString)
                                    // Automatic habitat (none written): keep it automatic when the shown value was not changed.
                                    val autoHabitat = !entry.has("habitat") && !entry.has("spawnablePositionType") &&
                                        p["habitat"].asString in setOf(autoBefore, RegionSpawnFormat.autoHabitat(pokemon))
                                    // Preserve explicit position types when the habitat has not changed.
                                    if (!autoHabitat && (habitat(entry) != p["habitat"].asString || !entry.has("spawnablePositionType"))) {
                                        entry.remove("spawnablePositionType")
                                        entry.addProperty("habitat", p["habitat"].asString)
                                    }
                                    if (slot == entries.size()) entries.add(entry)
                                }
                            }
                        }
                    }
                    if (result == 1) open(player, region, slot, "저장하고 반영했습니다.")
                    else error("저장 실패. 채팅의 오류를 확인하세요. 입력은 유지됩니다.")
                }
            } catch (e: Exception) {
                WagyumonNetwork.send(player, SpawnEditView(JsonObject().apply {
                    addProperty("error", (e.message ?: "편집 실패").take(512))
                }.toString()))
            }
        }
    }
    private fun habitat(entry: JsonObject): String = entry["habitat"]?.asString
        ?: RegionSpawnFormat.HABITATS.entries.firstOrNull { it.value == entry["spawnablePositionType"]?.asString }?.key
        ?: RegionSpawnFormat.autoHabitat(entry["pokemon"]?.asString ?: "")

    fun open(player: ServerPlayer, requested: String = "", requestedSlot: Int = 0, message: String = "", cached: String? = null) {
        require(Permissions.isAdmin(player.createCommandSourceStack()))
        val root = RegionSpawnModule.readJson()
        val regions = RegionConfigFile.read().regions
        val region = if (requested.isEmpty()) regions.firstOrNull()?.id ?: "" else requested
        require(region.isEmpty() || regions.any { it.id == region }) { "region.json에 없는 영역입니다." }
        val table = root.getAsJsonObject("regions")?.getAsJsonObject(region)
        val entries = table?.getAsJsonArray("spawns")
        val count = entries?.size() ?: 0
        val levels = runCatching { RegionSpawnFormat.stageLevels(table?.get("levels"), region) }.getOrDefault(emptyList())
        val slot = requestedSlot.coerceIn(0, count)
        val entry = if (slot < count) entries!![slot].asJsonObject else JsonObject()
        val permit = ClearPermit(region, java.util.UUID.randomUUID(), player.server.tickCount + 1200)
        clearPermits[player.uuid] = permit
        val view = JsonObject().apply {
            table?.getAsJsonObject("outbreak")?.let {
                val event = Outbreak.read(it)
                add("outbreak", event.json())
                addProperty("outbreakTime", Outbreak.now())
                addProperty("outbreakAvailable", entries?.any { row ->
                    row.asJsonObject["pokemon"].asString == event.pokemon
                } == true && root["enabled"]?.asBoolean == true && table["maxWild"]?.asInt != 0)
            }
            addProperty("clearToken", permit.token.toString())
            addProperty("maxWild", (table?.get("maxWild")?.asInt ?: 32).coerceAtMost(32))
            addProperty("interval", table?.get("spawnIntervalSeconds")?.asInt ?: 0)
            addProperty("targetWild", table?.get("targetWild")?.asInt ?: 0)
            addProperty("population", SpawnPopulation.count(region))
            add("distribution", com.google.gson.Gson().toJsonTree(Distribution.read(table ?: JsonObject())))
            addProperty("populationStatus", RegionSpawnModule.populationStatus(region))
            val index = regions.indexOfFirst { it.id == region }.coerceAtLeast(0)
            addProperty("previous", regions.getOrNull(index - 1)?.id ?: region)
            addProperty("next", regions.getOrNull(index + 1)?.id ?: region)
            addProperty("region", region); addProperty("slot", slot); addProperty("count", count)
            addProperty("revision", revision(root)); addProperty("message", message)
            addProperty("enabled", root["enabled"]?.asBoolean ?: true)
            addProperty("blockDefault", root["blockDefaultSpawns"]?.asBoolean ?: true)
            addProperty("airMin", table?.get("airMinHeight")?.asInt ?: 4)
            addProperty("airMax", table?.get("airMaxHeight")?.asInt ?: 12)
            add("bucketChances", table?.get("bucketChances")?.deepCopy() ?: JsonObject())
            addProperty("time", entry.getAsJsonObject("condition")?.get("timeRange")?.toString() ?: "미설정")
            val weather = entry["weather"]
            addProperty("weather", when {
                weather == null -> ""
                weather.isJsonArray -> weather.asJsonArray.joinToString(",") { it.asString }
                else -> weather.asString
            })
            addProperty("replace", table?.get("replaceDefault")?.asBoolean ?: (table != null))
            addProperty("pokemon", entry["pokemon"]?.asString ?: "")
            addProperty("level", entry["level"]?.asString ?: RegionSpawnFormat.autoLevel(levels, entry["pokemon"]?.asString ?: "") ?: "5-10")
            addProperty("weight", entry["weight"]?.asDouble ?: 10.0)
            addProperty("habitat", habitat(entry)); addProperty("bucket", entry["bucket"]?.asString ?: "common")
        }
        val current = view["revision"].asString
        view.addProperty("reuseCatalog", cached == current)
        check(WagyumonNetwork.send(player, SpawnEditView(view.toString()))) { "스폰 편집 GUI를 지원하는 클라이언트가 필요합니다." }
        if (cached == current) return
        // Keep each packet below the view codec limit, including escaped JSON characters.
        for (start in 0 until count step 32) {
            val rows = com.google.gson.JsonArray()
            for (i in start until minOf(count, start + 32)) {
                val item = entries!![i].asJsonObject
                val pokemon = item["pokemon"]?.asString.orEmpty()
                rows.add(com.google.gson.JsonArray().apply {
                    add(pokemon.trim().substringBefore(' ').take(80))
                    add((item["level"]?.asString ?: RegionSpawnFormat.autoLevel(levels, pokemon) ?: "5-10").take(12))
                    add(habitat(item).take(16))
                    add((item["bucket"]?.asString ?: "common").take(16))
                    add(item["weight"]?.asDouble ?: 10.0)
                })
            }
            WagyumonNetwork.send(player, SpawnEditView(JsonObject().apply {
                addProperty("region", region); addProperty("revision", current)
                addProperty("start", start); add("catalog", rows)
            }.toString()))
        }
    }
}
