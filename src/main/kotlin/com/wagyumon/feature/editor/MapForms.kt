package com.wagyumon.feature.editor

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionConfigFile
import com.wagyumon.feature.region.RegionBiomeFill
import com.wagyumon.feature.region.RegionEditor
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.region.RegionTitlePayload
import com.wagyumon.feature.spawn.RegionSpawnFormat
import com.wagyumon.feature.spawn.RegionSpawnModule
import com.wagyumon.feature.spawn.SpawnEditorGui
import com.wagyumon.feature.townmap.TownMapArtwork
import com.wagyumon.feature.townmap.TownMapModule
import net.minecraft.server.level.ServerPlayer
import java.util.Locale

/**
 * Region and town-map edit forms on the generic block-form screen (no block: kind `region` carries the region
 * id in `dimension`, kind `townmap` has none). Everything is written to region.json through [RegionEditor.write],
 * so other features' fields stay as they are.
 */
object MapForms {
    private class Invalid(message: String) : Exception(message)

    private val MAP_TYPES = listOf(
        listOf("", "자동 (이름으로 판단)"), listOf("town", "마을·도시"), listOf("harbor", "항구"), listOf("route", "도로·와일드 존"),
        listOf("gate", "도로 게이트 (장소 아님)"), listOf("sea", "수로·바다 (전체 물)"), listOf("island", "섬"),
        listOf("forest", "숲"), listOf("mountain", "산"), listOf("beach", "해변"), listOf("landmark", "기타"))
    private val WATER_HALF = listOf(
        listOf("", "없음"), listOf("north", "북쪽 절반 바다"), listOf("south", "남쪽 절반 바다"),
        listOf("west", "서쪽 절반 바다"), listOf("east", "동쪽 절반 바다"), listOf("around", "둘레 바다 (가운데 육지)"))
    private val HABITAT_NAMES = mapOf("land" to "땅", "water" to "물속", "surface" to "수면", "seafloor" to "해저",
        "lava" to "용암", "air" to "하늘")

    private fun admin(player: ServerPlayer) = !player.isSpectator && player.createCommandSourceStack().hasPermission(2)
    private fun n(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else "%.4f".format(Locale.ROOT, v).trimEnd('0').trimEnd('.')
    private fun send(player: ServerPlayer, form: BlockForm) = WagyumonNetwork.send(player, BlockFormPayload(BlockForms.gson.toJson(form)))
    private fun kept(form: BlockForm, values: Map<String, String>?) = if (values == null) form else form.copy(fields = form.fields.map { f ->
        if (f.type == "header") f else values[f.key]?.let { f.copy(value = it) } ?: f
    })

    // ---------- opening ----------

    /** Region form for [id] (blank: the region the admin stands in, else the first). False if the client cannot show it. */
    @JvmStatic @JvmOverloads fun openRegion(player: ServerPlayer, id: String = "", message: String = "", ok: Boolean = true, values: Map<String, String>? = null): Boolean {
        if (!admin(player)) return false
        val target = id.ifEmpty { RegionModule.current(player).firstOrNull()?.id.orEmpty() }
        return build(player) { regionForm(player, target, message, ok) }?.let { send(player, kept(it, values)) } ?: false
    }
    fun openTownMap(player: ServerPlayer, message: String = "", ok: Boolean = true, values: Map<String, String>? = null): Boolean {
        if (!admin(player)) return false
        return build(player) { townMapForm(message, ok) }?.let { send(player, kept(it, values)) } ?: false
    }
    /** region.json that cannot be read (broken by hand) is reported in chat instead of failing silently. */
    private fun build(player: ServerPlayer, make: () -> BlockForm): BlockForm? = try { make() } catch (e: Exception) {
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal("영역 설정(region.json)을 읽을 수 없습니다: ${e.message}")
            .withStyle(net.minecraft.ChatFormatting.RED))
        null
    }

    private fun regionForm(player: ServerPlayer, requested: String, message: String, ok: Boolean): BlockForm {
        val config = RegionConfigFile.read()
        val facilities = RegionEditor.facilities.map { preset ->
            config.regions.firstOrNull { it.id == preset.id }
                ?: config.regions.firstOrNull { it.id == preset.id.removePrefix("zone") } ?: preset
        }
        val choices = facilities + config.regions.filterNot { it in facilities }
        val region = choices.firstOrNull { it.id == requested } ?: config.regions.firstOrNull() ?: facilities.firstOrNull()
        val fields = mutableListOf<FormField>()
        val actions = mutableListOf<List<String>>()
        if (region != null) {
            val p = region.properties
            fun prop(key: String) = p.get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            val place = config.townMap.places.firstOrNull { it.region == region.id }
            val fly = region.fly
            fields += FormField("", "영역 고르기 · 전체 ${config.regions.size}개 (바꾸면 저장하지 않은 입력은 버려짐)", "header", "")
            fields += FormField("region", "편집할 영역", "choice", region.id,
                choices.map { listOf(it.id, "${it.name} · ${it.id}") }, refresh = true)
            if (region in facilities) {
                fields += FormField("", "등록 범위 ${region.shapes.size}곳 · 두 지점을 선택한 뒤 범위 추가", "header", "")
                actions += listOf("append", "범위 추가")
                if (region.shapes.isEmpty()) {
                    fields += FormField("", "첫 범위를 추가하면 시설이 등록됩니다.", "header", "")
                    return BlockForm("region", region.id, 0, 0, 0, "영역 편집 · ${region.name}", fields, actions, message, ok)
                }
            }
            fields += FormField("", "기본", "header", "")
            fields += FormField("name", "이름", "text", region.name, maxLength = 256)
            fields += FormField("description", "설명", "text", region.description, maxLength = 512)
            if (region.shapes.any { it.type == "cuboid" }) {
                fields += FormField("fillBiome", "직육면체 바이옴 (영구 변경)", "choice", prop("fillBiome"),
                    listOf(listOf("", "변경 중지 · 기존 지형 유지"), listOf("minecraft:swamp", "늪"),
                        listOf("wagyumon:amethyst_marsh", "자수정 습지 · 보라색 풀 / 노란 물")))
            }
            fields += FormField("mapFacilities", "타운맵 주요 시설 (쉼표로 구분)", "text", prop("mapFacilities"),
                hint = "예: 포켓몬센터@120:-350, 상점, 체육관", maxLength = 96)
            if (region.facilityTrack() != null) {
                fields += FormField("", "우선순위 · 시설 최우선 (고정)", "header", "")
            } else fields += FormField("priority", "우선순위 (겹치면 큰 쪽 적용)", "number", region.priority.toString())
            fields += FormField("titleTheme", "진입 연출 테마", "choice", prop("titleTheme").ifBlank { "auto" },
                listOf(listOf("auto", "자동")) + com.wagyumon.feature.region.RegionTitleTheme.entries.map { listOf(it.id, it.label) })
            fields += FormField("titleColor", "진입 연출 색 (마을 칸 색에도 쓰임)", "text", region.titleColor, hint = "#RRGGBB, 비우면 기본", maxLength = 7)
            fields += FormField("announce", "진입 연출 표시", "toggle", region.announce.toString())
            fields += FormField("music", "영역 음악", "choice", region.music,
                listOf(listOf("", if (region.facilityTrack() != null && !region.isCenter()) "시설 기본 음악" else "상위 영역 음악 따름")) +
                    config.tracks.map { listOf(it.id, if (it.id == "bgm_a23") "포켓몬센터 (낮·밤 자동)" else it.title.ifBlank { it.id }) })
            fields += FormField("", "타운맵 표시", "header", "")
            fields += FormField("mapType", "지도 종류", "choice", prop("mapType"), MAP_TYPES)
            fields += FormField("mapWaterHalf", "바다로 칠할 부분", "choice", prop("mapWaterHalf"), WATER_HALF)
            fields += FormField("mapLandSize", "둘레 바다일 때 가운데 육지 크기 (0.1~0.9)", "number", prop("mapLandSize"), hint = "비우면 0.4")
            fields += FormField("placeholder", "지도에서 숨김 (자리 표시용 영역)", "toggle", (prop("placeholder") == "true").toString())
            fields += FormField("markerName", "마커 이름", "text", place?.name.orEmpty(), hint = "비우면 영역 이름", maxLength = 80)
            fields += FormField("markerX", "마커 가로 위치 (0~1)", "number", place?.x?.let(::n).orEmpty(), hint = "비우면 자동 (영역 가운데)")
            fields += FormField("markerY", "마커 세로 위치 (0~1)", "number", place?.y?.let(::n).orEmpty(), hint = "타운맵 편집에서 끌어 옮길 수도 있음")
            fields += FormField("", "공중날기 도착점 (플레이어 발 위치, 영역 안)", "header", "")
            fields += FormField("flyEnabled", "공중날기 목적지", "toggle", (fly?.enabled == true).toString())
            fields += FormField("flyName", "공중날기 스팟 이름", "text", fly?.name.orEmpty(), hint = "비우면 지역 이름", maxLength = 40)
            fields += FormField("flyBadges", "필요한 배지 (쉼표 구분)", "text", fly?.requiredBadges.orEmpty().joinToString(", "), maxLength = 1600)
            fields += FormField("flyX", "X", "number", fly?.let { n(it.x) }.orEmpty())
            fields += FormField("flyY", "Y", "number", fly?.let { n(it.y) }.orEmpty())
            fields += FormField("flyZ", "Z", "number", fly?.let { n(it.z) }.orEmpty())
            fields += FormField("flyYaw", "바라볼 방향 (yaw)", "number", fly?.let { n(it.yaw.toDouble()) } ?: "0")
            fields += FormField("flyPitch", "위아래 시선 (pitch, -90~90)", "number", fly?.let { n(it.pitch.toDouble()) } ?: "0")
            fields += FormField("", "서식지 (야생 스폰) · ${habitatSummary(region.id)}", "header", "")
            actions += listOf("habitat", "서식지 편집")
            actions += listOf("flyHere", "도착점=내 위치")
            if (region !in facilities) actions += listOf("bounds", "범위 교체")
        } else fields += FormField("", "영역이 없습니다. 맵 편집 도구로 지점 1·2를 고른 뒤 아래에서 새 영역을 만드세요.", "header", "")
        fields += FormField("", "새 영역 (맵 편집 도구: 블록 우클릭 = 지점 1, 웅크려 우클릭 = 지점 2)", "header", "")
        fields += FormField("newId", "새 영역 ID (영문 소문자·숫자·_-./)", "text", "",
            hint = "시설은 위 목록에서 91·92·93 선택 후 범위 추가", maxLength = 64)
        fields += FormField("newName", "새 영역 이름", "text", "", maxLength = 256)
        actions += listOf("create", "새 영역")
        actions += listOf("townmap", "타운맵")
        return BlockForm("region", region?.id.orEmpty(), 0, 0, 0, "영역 편집" + (region?.let { " · ${it.name}" } ?: ""),
            fields, actions, message, ok)
    }

    private fun habitatSummary(id: String): String = runCatching {
        val spawns = RegionSpawnModule.readJson().getAsJsonObject("regions")?.getAsJsonObject(id)?.getAsJsonArray("spawns")
        if (spawns == null || spawns.size() == 0) return "등록 없음"
        val counts = spawns.groupingBy { entry ->
            val e = entry.asJsonObject
            e["habitat"]?.asString ?: RegionSpawnFormat.HABITATS.entries.firstOrNull { it.value == e["spawnablePositionType"]?.asString }?.key ?: "land"
        }.eachCount()
        "${spawns.size()}종 (" + counts.entries.joinToString(" · ") { "${HABITAT_NAMES[it.key] ?: it.key} ${it.value}" } + ")"
    }.getOrDefault("읽기 실패")

    private fun townMapForm(message: String, ok: Boolean): BlockForm {
        val map = RegionConfigFile.read().townMap
        val background = TownMapModule.hasBackground()
        val fields = listOf(
            FormField("", if (TownMapModule.satelliteEnabled()) "위성 지도 사용 중 · 등록 영역 밖은 숲과 바다로 표시"
                else if (background) "배경 그림: townmap/map.png 사용 (이 범위에 맞춰 영역을 위에 그림)"
                else "배경 그림 없음: 영역 모양으로 자동으로 그림 (보이는 범위는 영역에 맞춰 자동으로 줄어듦)", "header", ""),
            FormField("title", "지도 제목", "text", map.title, maxLength = 80),
            FormField("dimension", "차원", "text", map.dimension, maxLength = 128),
            FormField("minX", "범위 최소 X", "number", n(map.minX)),
            FormField("maxX", "범위 최대 X", "number", n(map.maxX)),
            FormField("minZ", "범위 최소 Z", "number", n(map.minZ)),
            FormField("maxZ", "범위 최대 Z", "number", n(map.maxZ)),
            FormField("badges", "공중날기 공통 필요 배지 (쉼표 구분)", "text", map.requiredFlyBadges.joinToString(", "), maxLength = 1600),
            FormField("", "마커 ${map.places.size}개 직접 지정 · 나머지 영역은 가운데에 자동 표시. 마커는 미리보기에서 [편집]으로 끌어 옮김", "header", ""),
        )
        val actions = listOf(listOf("preview", "미리보기·마커 편집"), listOf("redraw", "다시 그리기"),
            listOf("fit", "범위를 영역에 맞춤"), listOf("export", "PNG 내보내기"), listOf("regions", "영역 편집"))
        return BlockForm("townmap", "", 0, 0, 0, "타운맵 설정", fields, actions, message, ok)
    }

    // ---------- submitting ----------

    /** Called by [BlockForms] for kinds `region` / `townmap`. */
    fun submit(player: ServerPlayer, r: BlockFormSubmit) {
        if (!admin(player)) return
        try {
            if (r.kind == "region") region(player, r) else townMap(player, r)
        } catch (e: Exception) {
            val message = (e.message ?: "입력값을 확인하세요.").take(500)
            if (r.kind == "region") openRegion(player, r.dimension, message, false, r.values)
            else openTownMap(player, message, false, r.values)
        }
    }

    private fun region(player: ServerPlayer, r: BlockFormSubmit) {
        val v = r.values
        val id = r.dimension
        fun text(key: String) = v[key]?.trim() ?: throw Invalid("$key 값이 없습니다.")
        fun number(key: String, label: String, min: Double, max: Double): Double {
            val value = text(key).toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw Invalid("$label: 숫자를 입력하세요.")
            if (value < min || value > max) throw Invalid("$label: ${n(min)}~${n(max)} 사이로 입력하세요.")
            return value
        }
        fun optional(key: String, label: String, min: Double, max: Double) = if (text(key).isEmpty()) null else number(key, label, min, max)
        fun find(json: JsonObject, target: String): JsonObject =
            json.getAsJsonArray("regions")?.firstOrNull { it.asJsonObject.get("id")?.asString == target }?.asJsonObject
                ?: throw Invalid("영역이 없습니다: $target (다른 편집으로 지워졌을 수 있음)")
        fun badges(key: String): JsonArray {
            val list = text(key).split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (list.size > 32 || list.any { !it.matches(Regex("[a-z0-9_-]{1,48}")) }) throw Invalid("배지 ID는 영문 소문자·숫자·_- 1~48자, 최대 32개입니다.")
            return JsonArray().also { a -> list.forEach(a::add) }
        }
        when (r.action) {
            "" -> {
                val picked = v["region"].orEmpty()
                if (picked.isNotEmpty() && picked != id) { openRegion(player, picked, "영역을 바꿨습니다."); return }
                if (id.isEmpty()) throw Invalid("편집할 영역이 없습니다.")
                if ("name" !in v && RegionEditor.facilities.any { it.id == id }) {
                    throw Invalid("두 지점을 선택한 뒤 ‘범위 추가’를 눌러 주세요.")
                }
                val name = text("name")
                if (name.isEmpty()) throw Invalid("이름을 입력하세요.")
                val color = text("titleColor")
                if (RegionTitlePayload.parseColor(color) == null) throw Invalid("진입 연출 색은 #RRGGBB 형식입니다.")
                val priority = if (RegionModule.allRegions().firstOrNull { it.id == id }?.facilityTrack() != null) 1_000_000
                    else number("priority", "우선순위", -1_000_000.0, 1_000_000.0).toInt()
                val landSize = optional("mapLandSize", "가운데 육지 크기", 0.1, 0.9)
                val markerX = optional("markerX", "마커 가로 위치", 0.0, 1.0)
                val markerY = optional("markerY", "마커 세로 위치", 0.0, 1.0)
                if ((markerX == null) != (markerY == null)) throw Invalid("마커 위치는 가로·세로를 함께 입력하거나 둘 다 비우세요.")
                val markerName = text("markerName")
                val flyEnabled = text("flyEnabled") == "true"
                val flyCoords = listOf("flyX", "flyY", "flyZ").map { optional(it, it.removePrefix("fly"), -30_000_000.0, 30_000_000.0) }
                if (flyEnabled && flyCoords.any { it == null }) throw Invalid("공중날기를 켜려면 X·Y·Z를 입력하세요 ([도착점=내 위치] 사용 가능).")
                val yaw = number("flyYaw", "방향(yaw)", -360.0, 360.0)
                val pitch = number("flyPitch", "시선(pitch)", -90.0, 90.0)
                val flyBadges = badges("flyBadges")
                // Marker without a typed position: keep it where the map shows it now.
                val shown = if (markerX == null && markerName.isNotEmpty())
                    TownMapModule.placeOf(id)?.let { TownMapModule.toWritten(it.x, it.y) } else null
                RegionEditor.write(player.gameProfile.name) { json ->
                    val o = find(json, id)
                    o.addProperty("name", name); o.addProperty("description", text("description"))
                    o.addProperty("priority", priority); o.addProperty("titleColor", color)
                    o.addProperty("announce", text("announce") == "true"); o.addProperty("music", text("music"))
                    val p = o.getAsJsonObject("properties") ?: JsonObject().also { o.add("properties", it) }
                    fun setProp(key: String, value: String?) { if (value.isNullOrEmpty()) p.remove(key) else p.addProperty(key, value) }
                    v["fillBiome"]?.let { biome ->
                        if (biome.isNotEmpty() && biome !in RegionBiomeFill.presets) throw Invalid("바이옴을 확인하세요.")
                        setProp("fillBiome", biome)
                    }
                    v["mapFacilities"]?.let { raw ->
                        if (raw.length > 96 || raw.any { it.isISOControl() }) throw Invalid("주요 시설은 한 줄로 96자까지 입력하세요.")
                        val items = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                        val previous = p.get("mapFacilities")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().split(',').map { it.trim() }
                        if (items.any { '@' in it && it !in previous && com.wagyumon.feature.townmap.MapFacility.parse(it).x == null })
                            throw Invalid("시설 좌표를 이름@X:Z 형식으로 입력하세요. 예: 상점@120:-350")
                        setProp("mapFacilities", items.joinToString(","))
                    }
                    val theme = text("titleTheme")
                    if (theme.isNotBlank() && theme != "auto" && com.wagyumon.feature.region.RegionTitleTheme.entries.none { it.id == theme })
                        throw Invalid("진입 연출 테마를 확인하세요.")
                    setProp("titleTheme", theme.takeUnless { it == "auto" })
                    setProp("mapType", text("mapType").takeIf { t -> MAP_TYPES.any { it[0] == t } } ?: throw Invalid("지도 종류를 확인하세요."))
                    setProp("mapWaterHalf", text("mapWaterHalf").takeIf { t -> WATER_HALF.any { it[0] == t } } ?: throw Invalid("바다 부분을 확인하세요."))
                    if (landSize == null) p.remove("mapLandSize") else p.addProperty("mapLandSize", landSize)
                    if (text("placeholder") == "true") p.addProperty("placeholder", true) else p.remove("placeholder")
                    if (p.size() == 0) o.remove("properties")
                    // Fly destination: written when enabled or when coordinates were given.
                    if (flyCoords.all { it != null }) o.add("fly", JsonObject().apply {
                        addProperty("enabled", flyEnabled)
                        addProperty("floorOnly", true)
                        text("flyName").takeIf { it.isNotBlank() }?.let { addProperty("name", it) }
                        addProperty("x", flyCoords[0]); addProperty("y", flyCoords[1]); addProperty("z", flyCoords[2])
                        addProperty("yaw", yaw); addProperty("pitch", pitch)
                        if (flyBadges.size() > 0) add("requiredBadges", flyBadges)
                    }) else o.remove("fly")
                    // Town-map marker in townMap.places.
                    val map = json.getAsJsonObject("townMap") ?: JsonObject().also { json.add("townMap", it) }
                    val places = map.getAsJsonArray("places") ?: JsonArray().also { map.add("places", it) }
                    val index = places.indexOfFirst { it.asJsonObject.get("region")?.asString == id }
                    val position = (if (markerX != null) markerX to markerY!! else shown)
                    if (position == null) { if (index >= 0) places.remove(index) }
                    else {
                        val entry = JsonObject().apply {
                            addProperty("region", id); addProperty("name", markerName.ifEmpty { name })
                            addProperty("x", position.first); addProperty("y", position.second)
                        }
                        if (index >= 0) places.set(index, entry) else places.add(entry)
                    }
                }
                openRegion(player, id, "저장하고 반영했습니다. 이전 설정은 region.json.bak")
            }
            "habitat" -> {
                runCatching { SpawnEditorGui.open(player, id) }.onFailure { throw Invalid("서식지 편집을 열 수 없습니다: ${it.message}") }
            }
            "flyHere" -> {
                RegionEditor.write(player.gameProfile.name) { json ->
                    val o = find(json, id)
                    val old = o.getAsJsonObject("fly")
                    o.add("fly", JsonObject().apply {
                        addProperty("enabled", true)
                        addProperty("x", Math.round(player.x * 100) / 100.0); addProperty("y", Math.round(player.y * 100) / 100.0)
                        addProperty("z", Math.round(player.z * 100) / 100.0)
                        addProperty("yaw", Math.round(player.yRot * 10) / 10.0); addProperty("pitch", Math.round(player.xRot * 10) / 10.0)
                        addProperty("floorOnly", true)
                        (v["flyName"] ?: old?.get("name")?.asString).orEmpty().trim().takeIf { it.isNotEmpty() }?.let { addProperty("name", it) }
                        old?.get("requiredBadges")?.let { add("requiredBadges", it.deepCopy()) }
                    })
                }
                openRegion(player, id, "지금 서 있는 곳을 공중날기 도착점으로 저장했습니다.")
            }
            "append" -> {
                val (dimension, shape) = RegionEditor.selectedShape(player)
                var target = id
                RegionEditor.write(player.gameProfile.name) { json ->
                    target = RegionEditor.appendFacility(json, id, dimension, shape)
                }
                openRegion(player, target, "선택한 범위를 추가했습니다.")
            }
            "bounds" -> {
                val (dimension, shape) = try { RegionEditor.selectedShape(player) } catch (e: Exception) { throw Invalid(e.message ?: "지점을 고르세요.") }
                RegionEditor.write(player.gameProfile.name) { json ->
                    val o = find(json, id)
                    o.addProperty("dimension", dimension)
                    o.add("shapes", BlockForms.gson.toJsonTree(listOf(shape)))
                }
                openRegion(player, id, "선택한 범위로 바꿨습니다.")
            }
            "create" -> {
                val newId = text("newId"); val newName = text("newName")
                if (!newId.matches(Regex("[a-z0-9_./-]{1,64}"))) throw Invalid("새 영역 ID는 영문 소문자·숫자·_-./ 1~64자입니다.")
                if (newName.isEmpty()) throw Invalid("새 영역 이름을 입력하세요.")
                val (dimension, shape) = try { RegionEditor.selectedShape(player) } catch (e: Exception) { throw Invalid(e.message ?: "지점을 고르세요.") }
                RegionEditor.write(player.gameProfile.name) { json ->
                    val regions = json.getAsJsonArray("regions") ?: JsonArray().also { json.add("regions", it) }
                    if (regions.any { it.asJsonObject.get("id")?.asString == newId }) throw Invalid("이미 있는 영역 ID입니다: $newId")
                    regions.add(JsonObject().apply {
                        addProperty("id", newId); addProperty("name", newName); addProperty("dimension", dimension)
                        add("shapes", BlockForms.gson.toJsonTree(listOf(shape)))
                    })
                }
                openRegion(player, newId, "새 영역을 만들었습니다.")
            }
            "townmap" -> openTownMap(player)
            else -> throw Invalid("알 수 없는 작업입니다.")
        }
    }

    private fun townMap(player: ServerPlayer, r: BlockFormSubmit) {
        val v = r.values
        fun text(key: String) = v[key]?.trim() ?: throw Invalid("$key 값이 없습니다.")
        fun number(key: String, label: String): Double =
            text(key).toDoubleOrNull()?.takeIf { it.isFinite() && it in -30_000_000.0..30_000_000.0 } ?: throw Invalid("$label: 숫자를 입력하세요.")
        when (r.action) {
            "" -> {
                val title = text("title")
                if (title.isEmpty() || title.length > 80) throw Invalid("지도 제목은 1~80자입니다.")
                val dimension = text("dimension")
                if (net.minecraft.resources.ResourceLocation.tryParse(dimension) == null) throw Invalid("차원 ID를 확인하세요. 예: minecraft:overworld")
                val minX = number("minX", "최소 X"); val maxX = number("maxX", "최대 X")
                val minZ = number("minZ", "최소 Z"); val maxZ = number("maxZ", "최대 Z")
                if (minX >= maxX || minZ >= maxZ) throw Invalid("최소값이 최대값보다 작아야 합니다.")
                val badges = text("badges").split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                if (badges.size > 32 || badges.any { !it.matches(Regex("[a-z0-9_-]{1,48}")) }) throw Invalid("배지 ID를 확인하세요.")
                val old = RegionConfigFile.read().townMap
                RegionEditor.write(player.gameProfile.name) { json ->
                    val map = json.getAsJsonObject("townMap") ?: JsonObject().also { json.add("townMap", it) }
                    // Keep markers on the same world spot when the bounds change.
                    map.getAsJsonArray("places")?.forEach { e ->
                        val place = e.asJsonObject
                        val wx = old.minX + place["x"].asDouble * (old.maxX - old.minX)
                        val wz = old.minZ + place["y"].asDouble * (old.maxZ - old.minZ)
                        place.addProperty("x", ((wx - minX) / (maxX - minX)).coerceIn(0.0, 1.0))
                        place.addProperty("y", ((wz - minZ) / (maxZ - minZ)).coerceIn(0.0, 1.0))
                    }
                    map.addProperty("title", title); map.addProperty("dimension", dimension)
                    map.addProperty("minX", minX); map.addProperty("maxX", maxX)
                    map.addProperty("minZ", minZ); map.addProperty("maxZ", maxZ)
                    if (badges.isEmpty()) map.remove("requiredFlyBadges")
                    else map.add("requiredFlyBadges", JsonArray().also { a -> badges.forEach(a::add) })
                }
                TownMapModule.redraw()
                openTownMap(player, "저장하고 지도를 다시 그렸습니다. 마커는 같은 월드 위치를 유지합니다.")
            }
            "fit" -> {
                val config = RegionConfigFile.read()
                val fitted = TownMapArtwork.fit(config.townMap, RegionModule.allRegions())
                RegionEditor.write(player.gameProfile.name) { json ->
                    val map = json.getAsJsonObject("townMap") ?: JsonObject().also { json.add("townMap", it) }
                    map.addProperty("minX", fitted.minX); map.addProperty("maxX", fitted.maxX)
                    map.addProperty("minZ", fitted.minZ); map.addProperty("maxZ", fitted.maxZ)
                    map.getAsJsonArray("places")?.forEach { e ->
                        val place = e.asJsonObject
                        fitted.places.firstOrNull { it.region == place["region"]?.asString }?.let {
                            place.addProperty("x", it.x); place.addProperty("y", it.y)
                        }
                    }
                }
                TownMapModule.redraw()
                openTownMap(player, "범위를 영역에 맞췄습니다 (가로:세로 4:3, 둘레 여백 포함).")
            }
            "redraw" -> {
                if (!TownMapModule.redraw(forceImage = true)) throw Invalid("지도를 그리지 못했습니다. 서버 로그를 확인하세요.")
                openTownMap(player, "지도를 다시 그렸습니다.")
            }
            "export" -> {
                TownMapModule.redraw()
                val file = TownMapModule.exportImage()
                openTownMap(player, "${file.fileName} 로 저장했습니다 (config/wagyumon/townmap). 고쳐서 map.png 로 바꾸면 배경으로 쓰입니다.")
            }
            "preview" -> { if (TownMapModule.open(player, force = true) == 0) throw Invalid("타운맵을 열 수 없습니다 (모듈이 꺼져 있거나 로드 실패).") }
            "regions" -> openRegion(player)
            else -> throw Invalid("알 수 없는 작업입니다.")
        }
    }

    /** Markers dragged on the town map (shown 0~1 positions), saved into townMap.places. */
    fun saveMapEdits(player: ServerPlayer, moves: List<Triple<String, Double, Double>>, terrain: Map<String, String>): String {
        require(admin(player)) { "관리자만 편집할 수 있습니다." }
        require(moves.size <= 256 && terrain.size <= 256 && (moves.isNotEmpty() || terrain.isNotEmpty()))
        val written = moves.map { (id, x, y) ->
            require(id.matches(Regex("[a-z0-9_./-]{1,64}")) && x in 0.0..1.0 && y in 0.0..1.0) { "마커 위치가 올바르지 않습니다." }
            Triple(id, TownMapModule.toWritten(x, y), TownMapModule.placeOf(id)?.name.orEmpty())
        }
        RegionEditor.write(player.gameProfile.name) { json ->
            terrain.forEach { (id, kind) ->
                require(TownMapModule.placeOf(id) != null && com.wagyumon.feature.townmap.MapKind.of(kind) != null)
                val region = json.getAsJsonArray("regions").first { it.asJsonObject.get("id").asString == id }.asJsonObject
                val props = region.getAsJsonObject("properties") ?: JsonObject().also { region.add("properties", it) }
                props.addProperty("mapType", kind)
            }
            if (written.isEmpty()) return@write
            val map = json.getAsJsonObject("townMap") ?: JsonObject().also { json.add("townMap", it) }
            val places = map.getAsJsonArray("places") ?: JsonArray().also { map.add("places", it) }
            for ((id, position, shownName) in written) {
                val existing = places.firstOrNull { it.asJsonObject.get("region")?.asString == id }?.asJsonObject
                val entry = existing ?: JsonObject().also {
                    // An automatic marker becomes a written one with the name it showed.
                    it.addProperty("region", id); it.addProperty("name", shownName)
                    places.add(it)
                }
                entry.addProperty("x", position.first); entry.addProperty("y", position.second)
            }
        }
        return "마커 ${written.size}개, 지형 ${terrain.size}개를 저장했습니다."
    }
}
