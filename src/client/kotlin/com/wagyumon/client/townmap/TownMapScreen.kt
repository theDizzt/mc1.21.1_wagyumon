package com.wagyumon.client.townmap

import com.mojang.blaze3d.systems.RenderSystem
import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.editor.Option
import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.pokedex.DexData
import com.wagyumon.client.pokedex.DexDetailScreen
import com.wagyumon.client.pokedex.DexHabitatClient
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.client.pokedex.DexModels
import com.wagyumon.client.spawn.OutbreakClient
import com.wagyumon.feature.townmap.MapKind
import com.wagyumon.feature.townmap.MapPlace
import com.wagyumon.feature.townmap.TownFlyRequest
import com.wagyumon.feature.townmap.TownFlyResult
import com.wagyumon.feature.townmap.TownMapEditRequest
import com.wagyumon.feature.townmap.TownMapPayload
import com.wagyumon.feature.townmap.RailwayUpdate
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import net.minecraft.client.renderer.RenderType
import kotlin.math.roundToInt

private const val LABEL_SCALE = 0.8f
private val WILD_NUMBER = Regex("와일드\\s*존\\s*(\\d+)")
private val ANY_NUMBER = Regex("\\d+")

/**
 * 타운맵 (도감과 같은 밝은 디자인, docs/UI_DESIGN.md).
 * 지도 위에 제목·범례와 장소 목록·공중날기 패널을 겹쳐 표시한다.
 */
class TownMapScreen(private val data: TownMapPayload, private val dex: DexDetailScreen? = null) :
    Screen(Component.literal(data.config.title)), com.wagyumon.client.editor.EditorViewport {
    private val accent = LightTheme.ACCENT
    private var left = 0; private var top = 0; private var mapWidth = 0; private var mapHeight = 0
    private var panelX = 0; private var listTop = 0; private var listBottom = 0; private var infoTop = 0
    private var ticks = 0; private var selected = -1
    private var scroll = 0
    private var thumbGrab = -1.0
    private var flying = false
    private var flightTicks = 0
    private var flightMessage = ""
    private var numberedRoutes: Set<Int> = emptySet()
    private var labels: List<MapLabel> = emptyList()
        set(value) {
            field = value.sortedBy { it.index == selected }
            numberedRoutes = value.filter { it.route }.mapTo(mutableSetOf()) { it.index }
        }
    /** 줌 배율과 지도에서 보이는 영역의 왼쪽 위 (픽셀). */
    private var zoom = 1f
    private var railways = TownRailways(data.config)
    private var hasRailways = data.config.railLines.isNotEmpty()

    internal fun updateRailways(update: RailwayUpdate) {
        railways = TownRailways(data.config.copy(railStations = update.stations, railLines = update.lines))
        hasRailways = update.lines.isNotEmpty()
        rebuildWidgets()
    }
    private var panX = 0f; private var panY = 0f
    private var dragging = false
    private var zoomButtons: List<DexButton> = emptyList()
    private var baseW = 0f
    private var baseH = 0f
    private val contentW get() = baseW * zoom
    private val contentH get() = baseH * zoom
    private var panels = true
    internal val weather = TownWeatherOverlay(data.token)
    private val showWeather get() = weather.enabled && !editing
    private var mapHover: Component? = null
    private val controlsRight get() = if (panels) panelX - 14 else width - 145
    private val titleWidth get() = minOf(182, panelX - 24)
    private val controlsTop get() = if (panels && controlsRight - 80 < titleWidth + 14) 54 else 12
    /** 관리자 편집: 마커를 끌어 옮긴 위치(아직 저장 전)까지 반영한 장소 목록. */
    private var places = data.config.places
    private val regionIndices = places.indices.associateBy { places[it].region }
    private val parentRegions = places.mapNotNull { it.parentRegion }.toSet()
    private var pins = emptyList<TownNavigation.Pin>()
    private var facilityMarkers: List<Marker>? = null
    private var drawOrder = emptyList<Int>()
    private var visibleFlightPins = emptyList<Int>()
    private var replacedMarkers = emptySet<Int>()
    private var habitatIndex = DexHabitatClient.index
    private var habitatPlaces = emptyList<MapPlace>()
    private val facilityNames = mutableMapOf<String, String>()

    private fun navigationMenu() {
        val destinations = buildList {
            addAll(PersonalMarkers.all.filter { it.dimension == data.config.dimension })
            for (i in places.indices.sortedBy { it != selected }) {
                val p = places[i]
                add(TownNavigation.point(data.config, nameOf(p), p.x, p.y))
                pins.filter { it.index == i }.forEach { add(it.target) }
            }
        }
        val options = buildList {
            if (TownNavigation.target != null) add(Option("stop", "안내 해제"))
            add(Option("icons", if (TownNavigation.showFacilities) "시설 아이콘 숨기기" else "시설 아이콘 표시"))
            if (hasRailways)
                add(Option("rail", if (TownNavigation.showRailways) "철도 노선 숨기기" else "철도 노선 표시"))
            destinations.forEachIndexed { i, dest -> add(Option(i.toString(), dest.label())) }
        }
        minecraft?.setScreen(OptionPickerScreen(this, Component.literal("길 안내 · 목적지 선택"), options, "") { id ->
            when (id) {
                "stop" -> TownNavigation.target = null
                "icons" -> TownNavigation.showFacilities = !TownNavigation.showFacilities
                "rail" -> TownNavigation.showRailways = !TownNavigation.showRailways
                else -> id.toIntOrNull()?.let { TownNavigation.target = destinations.getOrNull(it) }
            }
        })
    }
    private var species = dex?.mapTarget?.first.orEmpty()
    private var focusRegion = dex?.mapTarget?.second
    private var habitats = emptySet<String>()
    private val habitatColor = 0xFF00856C.toInt()
    private val speciesName get() = PokemonSpecies.getByName(species)?.translatedName?.string ?: species

    private fun habitatPicker() {
        val regions = places.mapTo(hashSetOf()) { it.region }
        val options = DexData.dexes().flatMap { DexData.rows(it) }.mapNotNull { row ->
            val id = row.species.resourceIdentifier.path
            if (habitatIndex.regionsFor(id).keys.none { it in regions } ||
                row.knowledge() == PokedexEntryProgress.UNREGISTERED) null
            else Option(id, row.species.translatedName.string)
        }.distinctBy { it.id }
        minecraft?.setScreen(OptionPickerScreen(this, Component.literal("서식지 · 발견한 포켓몬"),
            listOf(Option("-", "서식지 표시 해제")) + options, species) { id ->
            flightMessage = ""
            species = if (id == "-") "" else id
            focusRegion = DexHabitatClient.index.regionsFor(species).keys.firstOrNull { it in regions }
        })
    }

    private fun focus(place: MapPlace) {
        val pin = place.flightPin?.takeIf { !editing && !showWeather && place.region in data.flyTargets && species.isEmpty() }
        panX = ((pin?.x ?: place.x) * (contentW - 1) + left - viewCenter).toFloat()
        panY = ((pin?.y ?: place.y) * (contentH - 1) + top - height / 2.0).toFloat()
        clampPan()
    }
    private var editing = data.editing
    private val moved = linkedSetOf<String>()
    private var draggingMarker = -1
    private val admin get() = minecraft?.player?.let { it.hasPermissions(2) && !it.isSpectator } == true
    private data class Change(val index: Int, val before: MapPlace, val after: MapPlace)
    private val undo = ArrayDeque<Change>()
    private val redo = ArrayDeque<Change>()
    private var dragStart: MapPlace? = null
    private val listHeight get() = (listBottom - listTop).coerceAtLeast(ROW_H)
    private val maxScroll get() = (places.size * ROW_H - listHeight).coerceAtLeast(0)
    private val thumbHeight get() = (listHeight * listHeight / (listHeight + maxScroll)).coerceAtLeast(12)
    private val thumbTop get() = listTop + ((listHeight - thumbHeight) * scroll.toDouble() / maxScroll.coerceAtLeast(1)).roundToInt()

    private fun dragList(y: Double) {
        scroll = ((y - listTop - thumbGrab) * maxScroll / (listHeight - thumbHeight).coerceAtLeast(1))
            .roundToInt().coerceIn(0, maxScroll)
    }

    override fun init() {
        if (!admin) editing = false
        val margin = 14
        val panelW = (width * 0.3f).toInt().coerceIn(130, 190)
        panelX = width - margin - panelW
        // Preserve the world point at the centre across GUI scale changes and widget rebuilds.
        val cx = if (baseW > 0f) (panX + mapWidth / 2f) / contentW else 0.5f
        val cy = if (baseH > 0f) (panY + mapHeight / 2f) / contentH else 0.5f
        left = 5
        top = 5
        mapWidth = (width - 10).coerceAtLeast(1)
        mapHeight = (height - 10).coerceAtLeast(1)
        val aspect = if (data.imageSize > 0 && data.imageHeight > 0) data.imageWidth.toDouble() / data.imageHeight else 4.0 / 3
        baseW = maxOf(mapWidth.toDouble(), mapHeight * aspect).toFloat()
        baseH = maxOf(mapHeight.toDouble(), mapWidth / aspect).toFloat()
        panX = cx * contentW - mapWidth / 2f
        panY = cy * contentH - mapHeight / 2f
        clampPan()

        // 오른쪽 스크롤 목록과 고른 장소 정보
        infoTop = height - 96
        listTop = 66
        listBottom = infoTop - 6
        scroll = scroll.coerceIn(0, maxScroll)
        thumbGrab = -1.0
        habitatIndex = DexHabitatClient.index
        habitats = habitatIndex.regionsFor(species).keys
        focusRegion?.let { target ->
            focusRegion = null
            val index = places.indexOfFirst { it.region == target }
            if (index >= 0) {
                selected = index
                scroll = (index * ROW_H).coerceIn(0, maxScroll)
                focus(places[index])
                flightMessage = ""
            } else flightMessage = "이 서식지는 지도에 등록되지 않았습니다."
        }

        // 선택한 장소를 마지막에 그린다. 날씨 유무는 서버 갱신에 맞춰 별도로 확인한다.
        drawOrder = places.indices.sortedBy { it == selected }
        habitatPlaces = places.filter { it.region in habitats }
        pins = if (editing) emptyList() else TownNavigation.pins(data.config, places)
        labels = mapLabels()

        addRenderableWidget(com.wagyumon.client.editor.LightTheme.closeButton(width - margin, 9) { onClose() })
        addRenderableWidget(DexButton(width - margin - 78, 10, 58, 14, if (panels) "지도만" else "패널 보기", { accent }) {
            panels = !panels
            rebuildWidgets()
        })
        if (admin && panels) adminButtons(panelW)
        if (!editing) {
            addRenderableWidget(DexButton(9, compassY + 28, 48, 15, "날씨", { accent }, filled = showWeather) {
                val turningOn = !weather.enabled
                weather.toggle()
                if (turningOn && !weather.enabled) flightMessage = "날씨를 불러올 수 없습니다."
                rebuildWidgets()
            }).setTooltip(Tooltip.create(Component.literal("실시간 날씨 표시 / 숨기기")))
            if (hasRailways) {
                addRenderableWidget(DexButton(9, compassY + 46, 48, 15, "노선도", { accent },
                    filled = TownNavigation.showRailways) {
                    TownNavigation.showRailways = !TownNavigation.showRailways
                    rebuildWidgets()
                }).setTooltip(Tooltip.create(Component.literal("철도 노선과 역번호 표시 / 숨기기")))
            }
            val dest = TownNavigation.target
            addRenderableWidget(DexButton(9, guideY, 48, 15, if (dest == null) "길 안내" else "안내 중",
                { accent }, filled = dest != null) { navigationMenu() }).setTooltip(Tooltip.create(Component.literal(
                (dest?.label()?.plus("\n") ?: "") + "목적지 선택 · 시설 표시\n더블클릭 · 길 안내 시작\n우클릭 · 마커 추가 / 삭제 · 목적지 안내 해제")))
            if (dest != null) addRenderableWidget(DexButton(9, guideY + 18, 48, 15, "안내 해제",
                { 0xFFC64450.toInt() }) { clearGuide() })
        }
        // 줌: 지도 오른쪽 위 + / − (휠·드래그로도 조작)
        // (지도 위에 그려야 해서 addWidget 으로 등록하고 render 에서 지도 다음에 그린다)
        zoomButtons = listOf(
            DexButton(controlsRight - 36, controlsTop, 16, 14, "+", { accent }) { zoomAt(ZOOM_STEP, viewCenter, top + mapHeight / 2.0) }
                .also { it.active = zoom < MAX_ZOOM },
            DexButton(controlsRight - 16, controlsTop, 16, 14, "−", { accent }) { zoomAt(1 / ZOOM_STEP, viewCenter, top + mapHeight / 2.0) }
                .also { it.active = zoom > MIN_ZOOM },
        )
        zoomButtons.forEach { addWidget(it) }
        if (!panels) return

        val place = places.getOrNull(selected)
        if (editing) {
            addRenderableWidget(DexButton(14, height - 39, 86, 16, "지형 선택", { accent }, filled = true) {
                val index = selected
                val target = places.getOrNull(index) ?: return@DexButton
                val options = MapKind.entries.map { com.wagyumon.client.editor.Option(it.id, it.label) }
                minecraft?.setScreen(com.wagyumon.client.editor.OptionPickerScreen(this,
                    Component.literal("${nameOf(target)} · 지형 선택"), options, target.kind) { kind ->
                    val original = data.config.places[index]
                    moveTo(target.copy(kind = kind, color = if (kind == original.kind) original.color else ""))
                })
            }).active = place != null
            val w = (panelW - 9) / 4
            fun tool(i: Int, name: String, enabled: Boolean, hint: String, action: () -> Unit) {
                addRenderableWidget(DexButton(panelX + i * (w + 3), height - 30, w, 18, name, { accent }, onPress = action)).also {
                    it.active = enabled
                    it.setTooltip(Tooltip.create(Component.literal(hint)))
                }
            }
            tool(0, "취소", undo.isNotEmpty(), "한 단계 되돌리기 (Ctrl+Z)") { history(false) }
            tool(1, "다시", redo.isNotEmpty(), "다시 실행 (Ctrl+Y)") { history(true) }
            tool(2, "복원", place?.region in moved, "선택한 존의 지형과 위치를 편집 전으로 복원") {
                moveTo(data.config.places[selected])
            }
            return
        }
        val buttonX = panelX + if (admin) 50 else 0
        val caption = if (species.isEmpty()) "서식지 검색" else speciesName + " · " + habitatPlaces.size + "곳"
        addRenderableWidget(DexButton(buttonX, 30, width - margin - buttonX, 14,
            font.plainSubstrByWidth(caption, width - margin - buttonX - 10), { habitatColor }, filled = species.isNotEmpty()) {
            habitatPicker()
        }).also {
            it.active = !flying
            it.setTooltip(Tooltip.create(Component.literal("$caption · 발견한 포켓몬의 서식지 검색 / 해제")))
        }
        val reason = flyReason(place)
        val half = (panelW - 4) / 2
        addRenderableWidget(DexButton(panelX, height - 30, half, 18, "출현 목록", { habitatColor }) {
            val target = place ?: return@DexButton
            minecraft?.setScreen(HabitatListScreen(this, target, species) { id ->
                species = id
                focusRegion = target.region
            })
        }).also { it.active = place != null && !flying }
        addRenderableWidget(DexButton(panelX + half + 4, height - 30, panelW - half - 4, 18, if (flying) "이동 중…" else "공중날기", { accent }, filled = true) {
            val target = place ?: return@DexButton
            minecraft?.setScreen(ConfirmScreen({ yes ->
                minecraft?.setScreen(this)
                if (yes) {
                    if (WagyumonClientNetwork.send(TownFlyRequest(data.token, target.region))) {
                        flying = true; flightTicks = 0; flightMessage = "서버에서 이동 조건을 확인하고 있습니다."
                    } else flightMessage = "서버가 공중날기를 지원하지 않습니다."
                    rebuildWidgets()
                }
            }, Component.literal("공중날기"), Component.literal("${flightName(target)}(으)로 이동할까요?")))
        }).also {
            it.active = reason.isEmpty() && !flying
            it.setTooltip(Tooltip.create(Component.literal(reason.ifEmpty { "방문한 장소로 이동합니다." })))
        }
    }

    /** 관리자: [편집] 으로 마커 끌어 옮기기, 저장, 고른 장소의 영역 설정, 지도 설정. */
    private fun adminButtons(panelW: Int) {
        val y = 30
        if (!editing) {
            addRenderableWidget(DexButton(panelX, y, 46, 14, "편집", { accent }) { editing = true; rebuildWidgets() })
                .setTooltip(Tooltip.create(Component.literal("관리자: 마커를 끌어 옮기고 영역·지도 설정을 엽니다.")))
            return
        }
        val saveWidth = (panelW - 9) / 4
        val w = (panelW - 6) / 3
        addRenderableWidget(DexButton(panelX + (saveWidth + 3) * 3, height - 30, saveWidth, 18, "저장${if (moved.isEmpty()) "" else " ${moved.size}"}", { accent }, filled = moved.isNotEmpty()) {
            val moves = places.filterIndexed { i, p ->
                val old = data.config.places[i]
                p.x != old.x || p.y != old.y
            }.map { Triple(it.region, it.x, it.y) }
            val terrain = places.filterIndexed { i, p -> p.kind != data.config.places[i].kind }.associate { it.region to it.kind }
            WagyumonClientNetwork.send(TownMapEditRequest(if (terrain.isEmpty()) "move" else "paint", moves = moves, terrain = terrain))
        }).also {
            it.active = moved.isNotEmpty()
            it.setTooltip(Tooltip.create(Component.literal("지형과 마커 위치를 region.json에 저장하고 지도를 다시 엽니다.")))
        }
        addRenderableWidget(DexButton(panelX, y, w, 14, "영역", { accent }) {
            places.getOrNull(selected)?.let { WagyumonClientNetwork.send(TownMapEditRequest("region", it.region)) }
        }).also {
            it.active = selected in places.indices && moved.isEmpty()
            it.setTooltip(Tooltip.create(Component.literal("고른 장소의 영역 편집 (이름·지도 종류·바다·마커·공중날기·서식지)")))
        }
        addRenderableWidget(DexButton(panelX + w + 3, y, w, 14, "지도", { accent }) {
            WagyumonClientNetwork.send(TownMapEditRequest("settings"))
        }).also {
            it.active = moved.isEmpty()
            it.setTooltip(Tooltip.create(Component.literal("지도 제목·범위·다시 그리기·PNG 내보내기")))
        }
        addRenderableWidget(DexButton(panelX + (w + 3) * 2, y, w, 14, "끝", { accent }) {
            if (moved.isEmpty()) { editing = false; undo.clear(); redo.clear(); rebuildWidgets() }
            else discardMoves { editing = false; rebuildWidgets() }
        })
    }

    private fun discardMoves(then: () -> Unit) {
        minecraft?.setScreen(ConfirmScreen({ yes ->
            minecraft?.setScreen(this)
            if (yes) { places = data.config.places; moved.clear(); undo.clear(); redo.clear(); labels = mapLabels(); then() }
        }, Component.literal("타운맵 편집"), Component.literal("저장하지 않은 변경 ${moved.size}개를 버릴까요?")))
    }

    private fun flyReason(place: MapPlace?): String = when {
        place == null -> "이동할 장소를 고르세요."
        place.region !in data.flyTargets -> "공중날기 도착 지점이 없는 장소입니다."
        place.region in data.flyLocks -> data.flyLocks.getValue(place.region)
        else -> data.flyReason
    }

    private fun facilities(place: MapPlace) = facilityNames.getOrPut(place.facilities) {
        place.facilities.split(',').map { com.wagyumon.feature.townmap.MapFacility.parse(it).name }
            .filter { it.isNotEmpty() }.distinct().joinToString(" · ")
    }

    private fun flightName(place: MapPlace) = place.flightName.ifBlank { nameOf(place) }

    private fun guide(place: MapPlace): String = buildString {
        if (showWeather) append("\n현재 날씨 · " + weather.label(place.region))
        val count = habitatIndex.speciesByRegion[place.region]?.size ?: 0
        if (count > 0) append("\n출현 목록 · ${count}종")
        if (place.region in habitatIndex.bossRegions) append("\n우두머리 출현 지역")
        if (place.region in data.flyTargets) append("\n공중날기 · ${flightName(place)}\n" + flyReason(place).ifEmpty { "이용 가능" })
        if (place.facilities.isNotBlank()) append("\n주요 시설 · " + facilities(place))
    }

    private fun nameOf(place: MapPlace) = place.name.ifBlank { place.region }
    private fun visited(place: MapPlace) = place.region in data.visited

    override fun tick() {
        ticks++
        if (habitatIndex !== DexHabitatClient.index) rebuildWidgets()
        if (showWeather) weather.tick()
        if (flying && ++flightTicks > 200) { flying = false; flightMessage = "응답이 늦습니다. 지도를 다시 열어 확인하세요."; rebuildWidgets() }
    }

    fun flightResult(result: TownFlyResult) {
        if (result.token != data.token) return
        flying = false; flightMessage = result.message
        if (result.success) { minecraft?.player?.displayClientMessage(Component.literal(result.message), false); minecraft?.setScreen(null) }
        else rebuildWidgets()
    }

    override fun onClose() {
        if (flying) return
        if (moved.isNotEmpty()) discardMoves { minecraft?.setScreen(dex) } else minecraft?.setScreen(dex)
    }
    override fun removed() {
        weather.release()
        super.removed()
    }
    override fun isPauseScreen() = false

    // ---------- 그리기 ----------

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(0, 0, width, height, 0xFF142A42.toInt())
        g.renderOutline(2, 2, width - 4, height - 4, 0xFF74B7D2.toInt())
        val interactive = overMap(mouseX.toDouble(), mouseY.toDouble())
        mapHover = renderMap(g, if (interactive) mouseX else -999, if (interactive) mouseY else -999)
        fun glass(x: Int, y: Int, w: Int, h: Int) {
            DexDraw.roundRect(g, x, y + 2, w, h, 0x38132842, 6f)
            DexDraw.roundRect(g, x, y, w, h, 0xAEFFFFFF.toInt(), 6f)
            DexDraw.roundRect(g, x + 1, y + 1, w - 2, h - 2, 0x72F2F8FF, 5f)
        }
        if (panels) {
            glass(9, 8, titleWidth, 41)
            glass(panelX - 6, 7, width - panelX - 2, height - 15)
            glass(9, height - 43, panelX - 21, 35)
        }
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        var hover = mapHover
        compass(g)
        if (showWeather) {
            val summary = weather.world?.let { "월드 · ${it.label}" } ?: "확인 중…"
            val sw = font.width(summary) + 10
            DexDraw.roundRect(g, 60, compassY + 29, sw, 13, 0xDB142A42.toInt(), 4f)
            g.drawString(font, summary, 65, compassY + 32, -1, false)
        }
        if (overCompass(mouseX.toDouble(), mouseY.toDouble()) && compassGrab == null)
            hover = Component.literal("드래그·휠 · 지도 회전\n클릭 · 내 위치로 이동\n우클릭 · 북쪽을 위로")

        zoomButtons.forEach { it.render(g, mouseX, mouseY, partialTick) }
        val zoomText = "×%.1f".format(zoom)
        val zx = controlsRight - 48 - font.width(zoomText)
        DexDraw.roundRect(g, zx, controlsTop, font.width(zoomText) + 8, 14, 0xE6FFFFFF.toInt(), 3f)
        g.drawString(font, zoomText, zx + 4, controlsTop + 3, LightTheme.TEXT_DIM, false)
        if (!panels) {
            hover?.let { g.renderTooltip(font, font.split(it, minOf(300, width - 20)), mouseX, mouseY) }
            return
        }

        // 제목: 위에 "타운맵 · 방문 n/m", 강조 막대 + 큰 이름
        val visitedCount = places.count(::visited)
        val heading = if (editing) "타운맵 편집 · 변경 ${moved.size}개" else "타운맵 · 방문 $visitedCount/${places.size}"
        g.drawString(font, DexDraw.bold(heading), 24, 12, LightTheme.TEXT_DIM, false)
        g.fill(14, 24, 18, 44, accent)
        DexDraw.scaled(g, font, DexDraw.big(font.plainSubstrByWidth(title.string, ((titleWidth - 20) / 2.2f).toInt())), 24f, 25f, 2.2f, 0xFF122B43.toInt())
        if (editing) {
            val label = places.getOrNull(selected)?.let { kindOf(it).label } ?: "장소 선택"
            g.drawString(font, font.plainSubstrByWidth(label, panelX - 115), 105, height - 35, LightTheme.TEXT, false)
            g.drawString(font, font.plainSubstrByWidth("저장하면 존 경계에 맞춰 다시 그립니다.", panelX - 24),
                14, height - 18, LightTheme.TEXT_DIM, false)
        } else renderLegend(g)
        hover = renderList(g, mouseX, mouseY) ?: hover
        renderInfo(g)
        places.getOrNull(selected)?.let { place ->
            if (!editing && mouseX in panelX until width - 14 && mouseY in infoTop until height - 31)
                hover = Component.literal(nameOf(place) + guide(place))
        }

        hover?.let { g.renderTooltip(font, font.split(it, minOf(300, width - 20)), mouseX, mouseY) }
    }

    /** 지도 + 마커 + 이름표 + 내 위치. 마우스가 올라간 장소의 설명을 돌려준다. */
    private fun renderMap(g: GuiGraphics, mouseX: Int, mouseY: Int): Component? {
        var hover: Component? = null
        g.renderOutline(left - 1, top - 1, mapWidth + 2, mapHeight + 2, LightTheme.DIVIDER)
        g.fill(left, top, left + mapWidth, top + mapHeight, 0xFF407FBA.toInt())
        val texture = TownMapClient.texture(data)
        if (texture != null) {
            RenderSystem.enableBlend()
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
            g.enableScissor(left, top, left + mapWidth, top + mapHeight)
            val pose = g.pose()
            pose.pushPose()
            pose.translate(viewCenter.toFloat(), height / 2f, 0f)
            pose.mulPose(com.mojang.math.Axis.ZP.rotation(mapAngle.toFloat()))
            pose.translate(-viewCenter.toFloat(), -height / 2f, 0f)
            g.blit(texture, left - panX.roundToInt(), top - panY.roundToInt(), contentW.roundToInt(), contentH.roundToInt(),
                0f, 0f, data.imageWidth, data.imageHeight, data.imageWidth, data.imageHeight)
            if (showWeather) weather.tint(g, left - panX.roundToInt(), top - panY.roundToInt(), contentW.roundToInt(), contentH.roundToInt())
            pose.popPose()
            g.disableScissor()
        } else {
            for (x in left until left + mapWidth step 8) g.fill(x, top, x + 1, top + mapHeight, 0xFFC9DDF5.toInt())
            for (y in top until top + mapHeight step 8) g.fill(left, y, left + mapWidth, y + 1, 0xFFC9DDF5.toInt())
            val hint = when {
                TownMapClient.failed(data) -> "지도 이미지 오류"
                data.imageSize > 0 && ticks > 600 -> "전송이 늦습니다 · 다시 열어 주세요"
                data.imageSize > 0 -> "지도를 불러오는 중…"
                else -> "지역 안내 지도"
            }
            g.drawCenteredString(font, DexDraw.bold(hint), viewCenter.toInt(), height / 2, -1)
        }

        fun describe(place: MapPlace) = Component.literal("${nameOf(place)} · ${if (visited(place)) "방문함" else "미방문"}" + guide(place))
        g.enableScissor(left, top, left + mapWidth, top + mapHeight)
        val showRail = !editing && TownNavigation.showRailways
        if (showRail) railways.drawTracks(g, zoom, ::project)
        val goal = if (editing) null else TownNavigation.target?.let { project(it) }
        if (goal != null) playerPoint()?.let { (x, y) ->
            val dx = goal.first - x
            val dy = goal.second - y
            val steps = (kotlin.math.hypot(dx.toDouble(), dy.toDouble()) / 6).toInt().coerceIn(1, 512)
            for (i in 1 until steps) {
                val px = x + dx * i / steps
                val py = y + dy * i / steps
                DexDraw.disc(g, px, py, 2, 0xAA142A42.toInt())
                DexDraw.disc(g, px, py, 1, 0xFFFFD567.toInt())
            }
        }
        // 마커 위에 이름표, 고른 마커는 이웃보다 위에. 번호 있는 도로는 마커 대신 번호를 가운데에.
        drawOrder.forEach { index ->
            val place = places[index]
            if (index in numberedRoutes || index in replacedMarkers) return@forEach
            val x = markerX(place); val y = markerY(place)
            if (!onMap(x, y)) return@forEach
            marker(g, place, index == selected)
            if (mouseX in x - 5..x + 5 && mouseY in y - 5..y + 5) hover = describe(place)
        }
        labels.forEach { label ->
            val place = places[label.index]
            val fill = when {
                label.index == selected -> accent
                visited(place) -> -1
                else -> 0xFFD5DAE0.toInt()
            }
            if (label.route && WILD_NUMBER.containsMatchIn(place.name)) {
                wildBadge(g, label, visited(place), label.index == selected)
            } else if (label.route) {
                val chosen = label.index == selected
                val bg = if (chosen) accent else if (visited(place)) 0xFF31596B.toInt() else 0xFF697D88.toInt()
                DexDraw.roundRect(g, label.x, label.y, label.w, label.h, bg, 3f)
                DexDraw.scaled(g, font, DexDraw.bold(label.text), label.x + 2f, label.y + 1f, label.scale, -1)
            } else DexDraw.outlined(g, font, label.text, label.x + 1f, label.y + 1f, label.scale, fill, 0xFF1D2A36.toInt())
            if (hover == null && mouseX >= label.x && mouseX < label.x + label.w && mouseY >= label.y && mouseY < label.y + label.h)
                hover = describe(place)
        }
        if (!editing) places.forEach { place ->
            val info = OutbreakClient.active(place.region) ?: return@forEach
            val x = markerX(place)
            val y = markerY(place) - 15
            if (!onMap(x, y)) return@forEach
            DexDraw.disc(g, x, y, 9, 0xFFFF8242.toInt())
            DexDraw.disc(g, x, y, 8, -1)
            val species = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(info.species)
            if (species != null) DexModels.portrait(g, species, emptySet(), x.toFloat(), y - 8f, 16f, false, ticks.toFloat())
            if (mouseX in x - 9..x + 9 && mouseY in y - 9..y + 9)
                hover = Component.literal("대량발생 · ${nameOf(place)}\n${OutbreakClient.description(info)} 남음\n대상 우선 추첨 ${info.chance}%")
        }
        if (!editing) for (place in places) {
            if (place.region !in habitatIndex.bossRegions) continue
            val x = markerX(place) - 10
            val y = markerY(place) - 8
            if (!onMap(x, y)) continue
            DexDraw.disc(g, x, y, 5, 0xFF592C38.toInt())
            val gold = 0xFFFFD367.toInt()
            g.fill(x - 3, y, x + 4, y + 2, gold)
            for (dx in -3..3 step 3) g.fill(x + dx, y - 2, x + dx + 1, y, gold)
            if (mouseX in x - 5..x + 5 && mouseY in y - 5..y + 5)
                hover = Component.literal("${nameOf(place)} · 우두머리 출현 지역")
        }
        if (!editing && habitats.isNotEmpty()) {
            habitatPlaces.forEach { place ->
                val x = markerX(place); val y = markerY(place)
                if (!onMap(x, y)) return@forEach
                val r = if (ticks % 30 < 15) 11 else 12
                g.renderOutline(x - r, y - r, r * 2 + 1, r * 2 + 1, -1)
                g.renderOutline(x - r + 1, y - r + 1, r * 2 - 1, r * 2 - 1, habitatColor)
                if (mouseX in x - r..x + r && mouseY in y - r..y + r)
                    hover = Component.literal("${nameOf(place)} · $speciesName 서식지" + guide(place))
            }
        }
        if (!editing) {
            for (index in visibleFlightPins) {
                val place = places[index]
                val (x, y) = pinPoint(place)
                if (!onMap(x, y)) continue
                drawPin(g, x, y, data.checkpointActive(place.region), index == selected,
                    place.parentRegion?.let { colorOf(place) })
                if (hitPin(x, y, mouseX.toDouble(), mouseY.toDouble(), index == selected)) hover = describe(place)
            }
        }
        if (showWeather) for (index in weatherOrder()) {
            val place = places[index]
            val type = weather.local(place.region) ?: continue
            val x = markerX(place) + 10
            val y = markerY(place) - 9
            if (!onMap(x, y)) continue
            weather.badge(g, x, y, type, ticks)
            if (hitWeather(place, mouseX.toDouble(), mouseY.toDouble()))
                hover = Component.literal(nameOf(place) + " · " + type.label)
        }
        goal?.let { (x, y) ->
            for (side in listOf(-1, 1)) {
                g.fill(x + side * 9 - 1, y - 4, x + side * 9 + 2, y + 5, 0xFFFFD567.toInt())
                g.fill(x - 4, y + side * 9 - 1, x + 5, y + side * 9 + 2, 0xFFFFD567.toInt())
            }
        }
        for ((pin, x, y) in visiblePins()) {
            pin.icon.draw(g, x, y)
            if (mouseX in x - 6..x + 6 && mouseY in y - 6..y + 6)
                hover = Component.literal(pin.target.label() + "\n더블클릭 · 길 안내")
        }
        val station = if (showRail) railways.drawNumbers(g, zoom, mouseX, mouseY, ::project, zoom <= MIN_ZOOM) { x, y, w, h ->
            !overMap(x.toDouble(), y.toDouble()) || !overMap((x + w).toDouble(), (y + h).toDouble()) ||
                labels.any { x < it.x + it.w && x + w > it.x && y < it.y + it.h && y + h > it.y } ||
                visiblePins().any { it.x in x - 6..x + w + 6 && it.y in y - 6..y + h + 6 }
        } else null
        if (station != null && onMap(mouseX, mouseY)) {
            hover = Component.literal(station + (hover?.let { "\n" + it.string } ?: ""))
        }
        if (goal != null && kotlin.math.hypot((mouseX - goal.first).toDouble(), (mouseY - goal.second).toDouble()) <= 12)
            hover = Component.literal("목적지 · 우클릭으로 안내 해제")
        // 내 위치: 흰 테두리 + 강조색 원 (깜박임)
        playerPoint()?.let { (x, y) ->
            DexDraw.disc(g, x, y, 5, -1)
            DexDraw.disc(g, x, y, 4, if ((ticks / 10) % 2 == 0) 0xFFE0524A.toInt() else 0xFFF08A80.toInt())
            DexDraw.disc(g, x, y, 1, -1)
            if (mouseX in x - 5..x + 5 && mouseY in y - 5..y + 5) hover = Component.literal("내 위치")
        }
        if (!editing) for (mark in PersonalMarkers.all) {
            val (x, y) = project(mark) ?: continue
            PersonalMarkers.draw(g, x, y, false)
            if (mouseX in x - 6..x + 6 && mouseY in y - 6..y + 6)
                hover = Component.literal(mark.label() + "\n더블클릭 · 길 안내 / 우클릭 · 마커 삭제")
        }
        g.disableScissor()
        return hover
    }

    private fun weatherOrder() = drawOrder
    private fun hitWeather(place: MapPlace, mx: Double, my: Double): Boolean {
        val dx = mx - markerX(place) - 10
        val dy = my - markerY(place) + 9
        return dx * dx + dy * dy <= 49
    }
    private val pinRadius get() = if (zoom < 2f) 2 else 3

    // Recompute with map labels so rendering and hit testing use the same pins.
    private fun layoutFlightPins(): List<MapLabel> {
        val pins = mutableListOf<MapLabel>()
        val replaced = mutableSetOf<Int>()
        val r = pinRadius
        if (!editing && !showWeather) {
            val order = drawOrder.filter { places[it].region in data.flyTargets }
                .sortedWith(compareBy<Int>({ it != selected }, { !data.checkpointActive(places[it].region) }))
            for (index in order) {
                val place = places[index]
                val (x, y) = pinPoint(place)
                if (!onMap(x, y)) continue
                if (kotlin.math.abs(markerX(place) - x) <= r + 4 &&
                    kotlin.math.abs(markerY(place) - y) <= r + 4) replaced += index
                val radius = if (index == selected) r + 1 else r
                val size = radius * 2 + 1
                val box = MapLabel(index, "", x - radius, y - radius, size, size)
                if (pins.none { box.overlap(it) > 0 }) pins += box
            }
        }
        replacedMarkers = replaced
        visibleFlightPins = pins.asReversed().map { it.index }
        return pins
    }

    private fun pinPoint(place: MapPlace): Pair<Int, Int> {
        val pin = place.flightPin ?: return markerX(place) to markerY(place)
        return screenPoint(pin.x, pin.y)
    }

    private fun hitPin(x: Int, y: Int, mx: Double, my: Double, chosen: Boolean): Boolean {
        val r = pinRadius + if (chosen) 1 else 0
        return mx >= x - r && mx < x + r + 1 && my >= y - r && my < y + r + 1
    }

    private fun drawPin(g: GuiGraphics, x: Int, y: Int, ready: Boolean, chosen: Boolean, areaColor: Int? = null) {
        val r = pinRadius + if (chosen) 1 else 0
        val rim = if (chosen) 0xFFFFD45C.toInt() else if (ready) -1 else 0xFF34475C.toInt()
        val fill = areaColor ?: if (ready) 0xFF1764CF.toInt() else 0xFFB5C4D3.toInt()
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x + .5f, y + .5f, 0f)
        pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(45f))
        pose.scale(.25f, .25f, 1f)
        val half = r * 3 + 2
        DexDraw.roundRect(g, -half, -half, half * 2, half * 2, rim, 4f)
        val inner = half - 3
        DexDraw.roundRect(g, -inner, -inner, inner * 2, inner * 2, fill, 2f)
        pose.popPose()
    }

    private val compassY get() = if (panels) 76 else 33
    private val guideY get() = compassY + if (hasRailways) 64 else 46
    private fun clearGuide() {
        TownNavigation.target = null
        rebuildWidgets()
    }
    private var compassGrab: Double? = null
    private var turned = false
    private var mapAngle = 0.0
    private var cos = 1.0
    private var sin = 0.0
    private fun rotateMap(angle: Double) {
        mapAngle = angle % (2 * Math.PI)
        cos = kotlin.math.cos(mapAngle)
        sin = kotlin.math.sin(mapAngle)
        if (angle == 0.0) clampPan()
        labels = mapLabels()
    }

    private fun screenPoint(u: Double, v: Double): Pair<Int, Int> {
        val dx = left + u * (contentW - 1) - panX - viewCenter
        val dy = top + v * (contentH - 1) - panY - height / 2.0
        return (viewCenter + dx * cos - dy * sin).roundToInt() to
            (height / 2.0 + dx * sin + dy * cos).roundToInt()
    }

    // Undo the rotation around the visible map centre before zooming or picking a world point.
    private fun localPoint(mx: Double, my: Double): Pair<Double, Double> {
        val dx = mx - viewCenter
        val dy = my - height / 2.0
        return viewCenter - left + dx * cos + dy * sin to
            height / 2.0 - top - dx * sin + dy * cos
    }
    private fun overCompass(x: Double, y: Double) =
        (x - 33) * (x - 33) + (y - compassY) * (y - compassY) <= 23 * 23

    private fun compass(g: GuiGraphics) {
        val x = 33
        val y = compassY
        DexDraw.disc(g, x, y, 23, 0xFF11293F.toInt())
        DexDraw.disc(g, x, y, 22, 0xFFA9DADF.toInt())
        DexDraw.discGradient(g, x, y, 21, 0xFF25455E.toInt(), 0xFF10263C.toInt())
        val pose = g.pose()
        pose.pushPose()
        pose.translate(x + .5f, y + .5f, 0f)
        pose.mulPose(com.mojang.math.Axis.ZP.rotation(mapAngle.toFloat()))
        CompassArt.ticks(g, 21f)
        fun letter(s: String, dx: Int, dy: Int, color: Int = -1) {
            pose.pushPose()
            pose.translate(dx.toFloat(), dy.toFloat(), 0f)
            pose.mulPose(com.mojang.math.Axis.ZP.rotation(-mapAngle.toFloat()))
            pose.scale(.78f, .78f, 1f)
            pose.translate(-font.width(s) * .5f, -4f, 0f)
            g.drawString(font, s, 0, 0, color, false)
            pose.popPose()
        }
        letter("N", 0, -15, 0xFFFF887F.toInt())
        letter("E", 15, 0)
        letter("S", 0, 15)
        letter("W", -15, 0)
        pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees((minecraft?.player?.yRot ?: 0f) + 180f))
        CompassArt.needle(g, 10.5f, 3f, 0xFFFF7667.toInt(), 0xFFE03D43.toInt())
        pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(180f))
        CompassArt.needle(g, 10.5f, 3f, 0xFFC5E0EA.toInt(), 0xFF789EB9.toInt())
        pose.popPose()
        DexDraw.disc(g, x, y, 2, 0xFF13283C.toInt())
        DexDraw.disc(g, x, y, 1, -1)
    }

    private fun project(dest: TownNavigation.Target): Pair<Int, Int>? {
        val c = data.config
        if (dest.dimension != c.dimension) return null
        val u = (dest.x - c.minX) / (c.maxX - c.minX)
        val v = (dest.z - c.minZ) / (c.maxZ - c.minZ)
        if (u !in 0.0..1.0 || v !in 0.0..1.0) return null
        return screenPoint(u, v)
    }

    private data class Marker(val pin: TownNavigation.Pin, val x: Int, val y: Int)

    private fun visiblePins(): List<Marker> {
        if (editing || !TownNavigation.showFacilities) return emptyList()
        facilityMarkers?.let { return it }
        val markers = mutableListOf<Marker>()
        for (pin in pins) {
            if (TownNavigation.showRailways && railways.replaces(pin)) continue
            val (x, y) = project(pin.target) ?: continue
            if (!onMap(x, y)) continue
            val base = y + if (pin.approximate) 15 else 0
            for (offset in listOf(0, 14, -14, 28, -28)) {
                val px = x + offset
                if (!onMap(px, base) || markers.any { kotlin.math.abs(it.x - px) < 13 && kotlin.math.abs(it.y - base) < 13 }) continue
                markers.add(Marker(pin, px, base))
                break
            }
        }
        facilityMarkers = markers
        return markers
    }

    private fun playerPoint(): Pair<Int, Int>? {
        val player = minecraft?.player ?: return null
        val c = data.config
        if (player.level().dimension().location().toString() != c.dimension) return null
        val px = (player.x - c.minX) / (c.maxX - c.minX); val pz = (player.z - c.minZ) / (c.maxZ - c.minZ)
        if (px !in 0.0..1.0 || pz !in 0.0..1.0) return null
        return screenPoint(px, pz)
    }

    /** 지도 아래: 종류 범례(색 사각형 + 이름), 그 아래 내 위치 줄. */
    private fun renderLegend(g: GuiGraphics) {
        var x = 14
        val y = height - 36
        val limit = panelX - 12
        if (data.flyTargets.isNotEmpty()) {
            drawPin(g, x + 6, y + 4, true, false)
            g.drawString(font, "공중날기", x + 16, y, LightTheme.TEXT, false)
            x += font.width("공중날기") + 26
        }
        MapKind.entries.forEach { kind ->
            val w = 10 + font.width(kind.label) + 10
            if (x + w > limit) return@forEach
            g.fill(x, y + 1, x + 7, y + 8, kind.color or 0xFF000000.toInt())
            g.renderOutline(x, y + 1, 7, 7, 0x30000000)
            g.drawString(font, kind.label, x + 10, y, LightTheme.TEXT_DIM, false)
            x += w
        }
        val player = minecraft?.player
        val c = data.config
        val position = when {
            player == null -> ""
            player.level().dimension().location().toString() != c.dimension -> "● 내 위치: 다른 차원"
            playerPoint() == null -> "● 내 위치: 지도 밖 (X ${player.blockX} / Z ${player.blockZ})"
            else -> "● 내 위치: X ${player.blockX} / Z ${player.blockZ}"
        }
        g.drawString(font, font.plainSubstrByWidth(position, limit - 14), 14, height - 22, LightTheme.TEXT_DIM, false)
        if (position.isNotEmpty()) g.drawString(font, "●", 14, height - 22, 0xFFE0524A.toInt(), false)
    }

    /** 오른쪽 장소 목록: 줄마다 종류 색 점 + 이름 + 방문 칩. 고른 줄은 옅은 파랑 + 왼쪽 강조 막대. */
    private fun renderList(g: GuiGraphics, mouseX: Int, mouseY: Int): Component? {
        val right = width - 14 - if (maxScroll > 0) 8 else 0
        g.fill(panelX, 50, panelX + 2, 59, accent)
        g.drawString(font, DexDraw.bold("장소 목록"), panelX + 6, 51, LightTheme.TEXT, false)
        val count = "${places.size}곳"
        g.drawString(font, count, right - font.width(count), 51, LightTheme.TEXT_FAINT, false)
        g.fill(panelX, 62, right, 63, LightTheme.DIVIDER)
        if (places.isEmpty()) {
            g.drawString(font, "장소가 없습니다.", panelX + 4, listTop + 4, LightTheme.TEXT_FAINT, false)
            return null
        }
        var hover: Component? = null
        g.enableScissor(panelX, listTop, right, listBottom)
        val last = minOf(places.lastIndex, (scroll + listHeight - 1) / ROW_H)
        for (index in scroll / ROW_H..last) {
            val place = places[index]
            val y = listTop + index * ROW_H - scroll
            val over = mouseX in panelX until right && mouseY in listTop until listBottom && mouseY in y until y + ROW_H - 2
            when {
                index == selected -> {
                    g.fill(panelX, y, right, y + ROW_H - 2, LightTheme.ACCENT_SOFT)
                    g.fill(panelX, y, panelX + 2, y + ROW_H - 2, accent)
                }
                over -> g.fill(panelX, y, right, y + ROW_H - 2, 0xA6D4ECFF.toInt())
                index % 2 == 1 -> g.fill(panelX, y, right, y + ROW_H - 2, 0x50FFFFFF)
            }
            val kind = kindOf(place)
            val child = place.parentRegion != null
            val areaColor = colorOf(place)
            val nameX = panelX + if (child) 25 else 16
            if (child) {
                val continues = places.getOrNull(index + 1)?.parentRegion == place.parentRegion
                g.fill(panelX + 8, y - 2, panelX + 9, y + if (continues) ROW_H else 9, areaColor)
                g.fill(panelX + 9, y + 8, panelX + 15, y + 9, areaColor)
                g.fill(panelX + 15, y + 6, panelX + 20, y + 11, areaColor)
            } else {
                g.fill(panelX + 6, y + 5, panelX + 12, y + 11,
                    if (visited(place) || place.region in parentRegions) areaColor else 0xFFC4CAD1.toInt())
            }
            val outbreak = OutbreakClient.active(place.region)
            val habitat = !editing && place.region in habitats
            val localWeather = if (showWeather) weather.local(place.region) else null
            val chip = localWeather?.label ?: if (habitat) "서식지" else if (outbreak != null) "대량발생" else if (visited(place)) "방문" else "미방문"
            val chipW = font.width(DexDraw.bold(chip)) + 12
            val nameW = (right - chipW - 6 - nameX).coerceAtLeast(0)
            val name = DexDraw.bold(font.plainSubstrByWidth(nameOf(place), nameW))
            g.drawString(font, name, nameX, y + 4, if (visited(place)) LightTheme.TEXT else LightTheme.TEXT_FAINT, false)
            DexDraw.softChip(g, font, chip, right - chipW - 2, y + 2, if (habitat) habitatColor else if (outbreak != null) 0xFFDA6525.toInt() else if (visited(place)) accent else 0xFF9AA0A8.toInt())
            if (over) hover = Component.literal("${nameOf(place)} · ${kind.label}" + guide(place) +
                (outbreak?.let { "\n대량발생 · ${OutbreakClient.description(it)} 남음" } ?: ""))
        }
        g.disableScissor()
        if (maxScroll > 0) {
            g.fill(right + 3, listTop, right + 7, listBottom, LightTheme.DIVIDER)
            g.fill(right + 3, thumbTop, right + 7, thumbTop + thumbHeight, accent)
        }
        return hover
    }

    /** 고른 장소 정보 (공중날기 버튼 위). */
    private fun renderInfo(g: GuiGraphics) {
        val right = width - 14
        g.fill(panelX, infoTop, right, infoTop + 1, LightTheme.DIVIDER)
        val place = places.getOrNull(selected)
        if (place == null) {
            g.drawString(font, "목록이나 지도에서 장소를 고르세요.", panelX, infoTop + 8, LightTheme.TEXT_FAINT, false)
        } else {
            val kind = kindOf(place)
            g.fill(panelX, infoTop + 7, panelX + 2, infoTop + 17, colorOf(place))
            g.drawString(font, DexDraw.bold(font.plainSubstrByWidth(if (!editing && place.region in data.flyTargets) flightName(place) else nameOf(place), right - panelX - 6)), panelX + 6, infoTop + 8, LightTheme.TEXT, false)
            val event = OutbreakClient.active(place.region)
            val status = if (showWeather) "날씨 · " + weather.label(place.region)
                else event?.let { OutbreakClient.description(it) } ?: "${kind.label} · ${if (visited(place)) "방문함" else "미방문"}"
            g.drawString(font, font.plainSubstrByWidth(status, right - panelX - 6), panelX + 6, infoTop + 20,
                if (event == null) LightTheme.TEXT_DIM else 0xFFBD531D.toInt(), false)
        }
        if (editing) {
            val c = data.config
            if (place != null) {
                val x = c.minX + place.x * (c.maxX - c.minX)
                val z = c.minZ + place.y * (c.maxZ - c.minZ)
                g.drawString(font, "X ${x.roundToInt()}   Z ${z.roundToInt()}", panelX, infoTop + 33, LightTheme.ACCENT_TEXT, false)
            }
            g.drawString(font, "우클릭 배치 · 방향키 이동", panelX, infoTop + 45, LightTheme.TEXT_DIM, false)
            if (moved.isNotEmpty()) g.drawString(font, "저장 후 영역·지도 설정 가능", panelX, infoTop + 55, LightTheme.TEXT_FAINT, false)
            return
        }
        val showFacilities = place != null && place.facilities.isNotBlank()
        if (place != null && showFacilities) {
            val text = "시설 · " + facilities(place)
            val clipped = font.plainSubstrByWidth(text, right - panelX - 12)
            g.drawString(font, clipped + if (clipped.length < text.length) "…" else "",
                panelX, infoTop + 32, 0xFF11685F.toInt(), false)
        }
        // 공중날기 안내 / 결과
        val message = flightMessage.ifEmpty { flyReason(place).takeIf { place != null }.orEmpty() }
        if (message.isNotEmpty()) {
            font.split(Component.literal(message), right - panelX).take(2).forEachIndexed { i, line ->
                g.drawString(font, line, panelX, infoTop + (if (showFacilities) 44 else 34) + i * 10, if (flightMessage.isNotEmpty()) LightTheme.ACCENT_TEXT else LightTheme.TEXT_FAINT, false)
            }
        }
    }

    // ---------- 지도 마커·이름표 ----------

    private data class MapLabel(val index: Int, val text: String, val x: Int, val y: Int, val w: Int, val h: Int,
                                val scale: Float = LABEL_SCALE, val route: Boolean = false) {
        fun overlap(other: MapLabel): Int =
            (minOf(x + w, other.x + other.w) - maxOf(x, other.x)).coerceAtLeast(0) *
                (minOf(y + h, other.y + other.h) - maxOf(y, other.y)).coerceAtLeast(0)
    }

    private fun kindOf(place: MapPlace) = MapKind.of(place.kind) ?: MapKind.guess(place.name)
    /** 장소 색: 마을은 서버가 정한 분위기 색, 나머지는 종류 색. */
    private fun colorOf(place: MapPlace): Int {
        val area = place.parentRegion?.let { regionIndices[it] }?.let { places[it] } ?: place
        return (area.color.takeIf { it.length == 6 }?.toIntOrNull(16) ?: kindOf(area).color) or 0xFF000000.toInt()
    }
    private fun markerX(place: MapPlace) = screenPoint(place.x, place.y).first
    private fun markerY(place: MapPlace) = screenPoint(place.x, place.y).second
    private fun onMap(x: Int, y: Int) = x in left - 8..left + mapWidth + 8 && y in top - 8..top + mapHeight + 8

    /**
     * 도로·와일드 존·수로의 번호 ("와일드 존 3" → 3, "5번 도로" → 5, "2번 수로" → 2). 번호가 없으면 null.
     * 와일드 존은 지형으로 종류를 정하므로 바다가 많으면 바다로 분류된다: 이름이 "와일드 존 N"이면 종류와 관계없이 번호.
     */
    private fun routeNumber(place: MapPlace): String? {
        WILD_NUMBER.find(place.name)?.let { return it.groupValues[1].padStart(2, '0') }
        val kind = kindOf(place)
        if (kind != MapKind.ROUTE && kind != MapKind.SEA) return null
        return ANY_NUMBER.find(place.name)?.value
    }

    private fun wildBadge(g: GuiGraphics, label: MapLabel, known: Boolean, chosen: Boolean) {
        val blue = when {
            chosen -> 0xFF005DC4.toInt()
            known -> 0xFF007FF5.toInt()
            else -> 0xFF527CA8.toInt()
        }
        val matrix = g.pose().last().pose()
        val buffer = g.bufferSource().getBuffer(RenderType.gui())
        val center = label.x + label.w * .5f
        val shoulder = label.y + label.h * .8f
        fun shield(inset: Float, color: Int) {
            val l = label.x + inset
            val r = label.x + label.w - inset
            val t = label.y + inset
            val side = shoulder - inset * .62f
            val tip = label.y + label.h - inset * 1.12f
            fun point(x: Float, y: Float) {
                buffer.addVertex(matrix, x, y, 0f).setColor(color)
            }
            // Both halves share the center seam, keeping the diagonal edges smooth at any GUI scale.
            point(l, t); point(l, side); point(center, tip); point(center, t)
            point(center, t); point(center, tip); point(r, side); point(r, t)
        }
        shield(0f, blue)
        shield(label.w * .055f, if (chosen) 0xFFFFD569.toInt() else -1)
        shield(label.w * .125f, blue)
        val text = DexDraw.bold(label.text)
        val sx = label.x + (label.w - font.width(text) * label.scale) / 2f
        val sy = label.y + label.h * .445f - 4f * label.scale
        DexDraw.scaled(g, font, text, sx, sy, label.scale, -1)
    }

    /** 이 축척에서 이름을 보일 종류: 마을·섬은 조금만 확대해도, 나머지는 크게 확대했을 때. */
    private fun namesShown(kind: MapKind): Boolean = when (kind) {
        MapKind.TOWN, MapKind.ISLAND, MapKind.HARBOR -> zoom >= TOWN_NAME_ZOOM
        else -> zoom >= DETAIL_NAME_ZOOM
    }
    private val labelRank = listOf(MapKind.TOWN, MapKind.ISLAND, MapKind.HARBOR, MapKind.LANDMARK, MapKind.MOUNTAIN, MapKind.FOREST,
        MapKind.ROUTE, MapKind.BEACH, MapKind.SEA)

    /**
     * 지도 글자. 번호 있는 도로는 다른 마커와 겹치지 않으면 번호를 위치 정 가운데에 (마커 대신). 다른 장소 이름은 축척에 따라 자동으로:
     * 마을·섬은 [TOWN_NAME_ZOOM] 배 이상, 그 밖은 [DETAIL_NAME_ZOOM] 배 이상에서 마커 옆에 단다.
     * 다른 글자를 가리는 자리에는 달지 않고(목록·툴팁에서 볼 수 있음), 고른 장소는 항상 보인다.
     */
    private fun mapLabels(): List<MapLabel> {
        val labels = mutableListOf<MapLabel>()
        val h = (font.lineHeight * LABEL_SCALE).roundToInt() + 2
        // 1) 도로 번호 (가운데)
        facilityMarkers = null
        val facilities = visiblePins().map { MapLabel(it.pin.index, "", it.x - 7, it.y - 7, 15, 15) }
        val markers = facilities + layoutFlightPins() + places.mapIndexedNotNull { index, place ->
            if (index in replacedMarkers || routeNumber(place) != null) null
            else MapLabel(index, "", markerX(place) - 4, markerY(place) - 4, 9, 9)
        }
        val wildLabels = mutableListOf<MapLabel>()
        val routeScale = (0.60f + 0.10f * zoom).coerceAtMost(1f)
        places.forEachIndexed { index, place ->
            val number = routeNumber(place) ?: return@forEachIndexed
            val x = markerX(place); val y = markerY(place)
            if (!onMap(x, y)) return@forEachIndexed
            val wild = WILD_NUMBER.containsMatchIn(place.name)
            val badgeScale = if (wild) .8f else 1f
            val scale = if (wild) maxOf(.8f, routeScale) * badgeScale else routeScale
            val padding = if (wild) 7f * badgeScale else 4f
            val w = (font.width(DexDraw.bold(number)) * scale + padding).roundToInt()
            val rh = if (wild) w else (font.lineHeight * scale).roundToInt() + 2
            val route = MapLabel(index, number, (x - w / 2).coerceIn(left, maxOf(left, left + mapWidth - w)),
                (y - rh / 2).coerceIn(top, maxOf(top, top + mapHeight - rh)), w, rh, scale, route = true)
            if (wild) {
                wildLabels += route
                return@forEachIndexed
            }
            if (index == selected) labels.removeAll { route.overlap(it) > 0 }
            if (labels.none { route.overlap(it) > 0 } &&
                (index == selected || markers.none { route.overlap(it) > 0 })) labels += route
        }
        // 와일드존 번호는 숨기지 않고 주변의 가장 가까운 빈자리로 옮긴다.
        val offsets by lazy {
            (-2..2).flatMap { dy -> (-2..2).map { dx -> dx to dy } }
                .filterNot { (dx, dy) -> dx == 0 && dy == 0 }
                .sortedBy { (dx, dy) -> dx * dx + dy * dy }
        }
        for (badge in wildLabels) {
            val candidates = sequence {
                yield(badge)
                for ((dx, dy) in offsets) {
                    val x = badge.x + dx * (badge.w + 1)
                    val y = badge.y + dy * (badge.h + 1)
                    if (x >= left && x + badge.w <= left + mapWidth &&
                        y >= top && y + badge.h <= top + mapHeight) yield(badge.copy(x = x, y = y))
                }
            }
            fun score(candidate: MapLabel) = labels.sumOf { candidate.overlap(it) } * 4 +
                markers.sumOf { candidate.overlap(it) }
            labels += candidates.firstOrNull { score(it) == 0 } ?: candidates.minBy { score(it) }
        }
        // 2) 이름 (축척에 맞는 종류만, 우선순위 순)
        val order = places.indices.filter { routeNumber(places[it]) == null }
            .sortedWith(compareBy({ it != selected }, { labelRank.indexOf(kindOf(places[it])) }))
        order.forEach { index ->
            val place = places[index]
            if (index != selected && !namesShown(kindOf(place))) return@forEach
            val x = markerX(place); val y = markerY(place)
            if (!onMap(x, y)) return@forEach
            val label = nameOf(place)
            val w = (font.width(DexDraw.bold(label)) * LABEL_SCALE).roundToInt() + 3
            val candidates = listOf(
                x - w / 2 to y + 7, x - w / 2 to y - h - 6,
                x + 8 to y - h / 2, x - w - 7 to y - h / 2,
                x + 6 to y - h - 5, x - w - 5 to y - h - 5,
                x + 6 to y + 6, x - w - 5 to y + 6
            )
            val options = candidates.asSequence().map { (lx, ly) ->
                MapLabel(index, label, lx.coerceIn(left, (left + mapWidth - w).coerceAtLeast(left)),
                    ly.coerceIn(top, (top + mapHeight - h).coerceAtLeast(top)), w, h)
            }
            if (index == selected) {
                val best = options.minBy { candidate ->
                    labels.sumOf { candidate.overlap(it) } * 4 + markers.sumOf { candidate.overlap(it) }
                }
                labels.removeAll { best.overlap(it) > 0 && !WILD_NUMBER.containsMatchIn(places[it.index].name) }
                labels += best
            } else {
                // 일반 지명은 겹치면 표시하지 않으므로 첫 빈 자리에서 탐색을 끝낸다.
                options.firstOrNull { candidate ->
                    labels.none { candidate.overlap(it) > 0 } && markers.none { candidate.overlap(it) > 0 }
                }?.let { labels += it }
            }
        }
        return labels.sortedBy { it.route && WILD_NUMBER.containsMatchIn(places[it.index].name) }
    }

    // ---------- 줌·이동 ----------

    /** [factor] 배로 확대/축소, ([mx], [my]) 화면 점이 같은 자리에 머물게. */
    private fun zoomAt(factor: Float, mx: Double, my: Double) {
        val old = zoom
        val next = old * factor
        // Avoid two consecutive steps both displaying ×0.5 (0.512 and 0.5).
        zoom = when {
            next < MIN_ZOOM + .05f -> MIN_ZOOM
            old == MIN_ZOOM && factor > 1f -> 1f / (ZOOM_STEP * ZOOM_STEP)
            else -> next.coerceIn(MIN_ZOOM, MAX_ZOOM)
        }
        if (zoom == old) return
        val (cx, cy) = localPoint(mx, my)
        panX = ((panX + cx) * (zoom / old) - cx).toFloat()
        panY = ((panY + cy) * (zoom / old) - cy).toFloat()
        clampPan()
        rebuildWidgets()
    }

    private val viewCenter get() = if (panels) (panelX - 6) / 2.0 else width / 2.0

    private fun clampPan() {
        // With a rotated viewport, a corner can otherwise get trapped behind the list.
        if (kotlin.math.abs(sin) > .001 || cos < 0) {
            val cx = (viewCenter - left).toFloat()
            val cy = height / 2f - top
            panX = panX.coerceIn(-cx, contentW - cx)
            panY = panY.coerceIn(-cy, contentH - cy)
            return
        }
        // Allow the last marker to clear the panels even at the minimum zoom.
        val extra = if (panels) width - panelX + 10f else 0f
        val vertical = if (panels) 54f else 0f
        val visibleWidth = mapWidth - extra
        panX = if (contentW < visibleWidth) (contentW - visibleWidth) / 2f
            else panX.coerceIn(0f, contentW - visibleWidth)
        panY = if (contentH < mapHeight) (contentH - mapHeight) / 2f
            else panY.coerceIn(-vertical, contentH - mapHeight + vertical)
    }

    private fun overMap(mx: Double, my: Double): Boolean {
        val endY = guideY + if (TownNavigation.target == null) 15 else 33
        if (!editing && mx >= 9 && mx < 57 && my >= compassY + 28 && my < endY) return false
        if (overCompass(mx, my)) return false
        if (showWeather && mx >= 60 && mx < 70 + font.width(weather.world?.let { "월드 · ${it.label}" } ?: "확인 중…")
            && my >= compassY + 29 && my < compassY + 42) return false
        if (mx < left || mx >= left + mapWidth || my < top || my >= top + mapHeight) return false
        if (mx >= controlsRight - 80 && mx < controlsRight && my >= controlsTop && my < controlsTop + 14) return false
        if (!panels) return !(mx >= width - 134 && my < 25)
        if (mx >= panelX - 6) return false
        if (mx >= 9 && mx < 9 + titleWidth && my < 49) return false
        return !(mx >= 9 && mx < panelX - 12 && my >= height - 43)
    }

    /** 마커: 흰 테두리 원 + 종류 색 (미방문은 회색). 마을·섬은 크게, 고른 마커는 강조색 고리가 깜박인다. */
    private fun marker(g: GuiGraphics, place: MapPlace, selectedNow: Boolean) {
        val x = markerX(place); val y = markerY(place)
        val kind = kindOf(place)
        val big = kind == MapKind.TOWN || kind == MapKind.ISLAND
        val r = if (big || selectedNow) 4 else 3
        if (selectedNow) DexDraw.disc(g, x, y, r + 2, accent)
        DexDraw.disc(g, x, y, r, -1)
        DexDraw.disc(g, x, y, r - 1, if (visited(place)) colorOf(place) else 0xFFB4BAC2.toInt())
    }

    // ---------- 입력 ----------

    private var lastClick: TownNavigation.Target? = null
    private var lastClickTime = 0L
    private var clickX = 0.0
    private var clickY = 0.0

    private fun mapPoint(mx: Double, my: Double): TownNavigation.Target? {
        val (cx, cy) = localPoint(mx, my)
        val u = (cx + panX) / (contentW - 1).coerceAtLeast(1f)
        val v = (cy + panY) / (contentH - 1).coerceAtLeast(1f)
        if (u !in 0.0..1.0 || v !in 0.0..1.0) return null
        return TownNavigation.point(data.config, "지정 지점", u, v)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val previous = lastClick
        lastClick = null
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (overCompass(mouseX, mouseY)) {
            if (button == 1) rotateMap(0.0)
            if (button == 0) {
                compassGrab = kotlin.math.atan2(mouseY - compassY, mouseX - 33)
                turned = false
            }
            return true
        }
        if (editing && button == 1 && draggingMarker < 0 && selected in places.indices && overMap(mouseX, mouseY)) {
            moveTo(position(places[selected], mouseX, mouseY))
            return true
        }
        val personal = if (editing || !overMap(mouseX, mouseY)) null else PersonalMarkers.all.lastOrNull { mark ->
            val (x, y) = project(mark) ?: return@lastOrNull false
            kotlin.math.abs(mouseX - x) <= 6 && kotlin.math.abs(mouseY - y) <= 6
        }
        if (!editing && button == 1 && overMap(mouseX, mouseY)) {
            if (personal != null) {
                flightMessage = PersonalMarkers.toggle(personal)
                rebuildWidgets()
                return true
            }
            val goal = TownNavigation.target?.let(::project)
            if (goal != null && kotlin.math.hypot(mouseX - goal.first, mouseY - goal.second) <= 12) {
                clearGuide()
                return true
            }
            mapPoint(mouseX, mouseY)?.let {
                val x = kotlin.math.floor(it.x).toInt()
                val z = kotlin.math.floor(it.z).toInt()
                flightMessage = PersonalMarkers.toggle(it.copy(name = "내 마커 ($x, $z)"))
            }
            return true
        }
        if (button != 0) return false
        // 목록 줄
        if (panels && mouseX >= panelX && mouseX < width - 14 && mouseY >= listTop && mouseY < listBottom) {
            if (maxScroll > 0 && mouseX >= width - 22) {
                thumbGrab = if (mouseY >= thumbTop && mouseY < thumbTop + thumbHeight) mouseY - thumbTop else thumbHeight / 2.0
                dragList(mouseY)
                return true
            }
            val index = ((mouseY - listTop + scroll) / ROW_H).toInt()
            if (index in places.indices) {
                val place = places[index]
                focus(place)
                select(index)
                return true
            }
        }
        if (!overMap(mouseX, mouseY)) return false
        fun guideClick(dest: TownNavigation.Target, blank: Boolean = false): Boolean {
            if (editing) return false
            val now = net.minecraft.Util.getMillis()
            val same = previous == dest || (blank && previous?.name == "지정 지점")
            if (same && now - lastClickTime in 0L..350L && kotlin.math.hypot(mouseX - clickX, mouseY - clickY) <= 5.0) {
                TownNavigation.target = dest
                rebuildWidgets()
                return true
            }
            lastClick = dest
            lastClickTime = now
            clickX = mouseX
            clickY = mouseY
            return false
        }
        fun choose(index: Int) {
            val p = places[index]
            guideClick(TownNavigation.point(data.config, nameOf(p), p.x, p.y))
            select(index)
        }
        if (personal != null) {
            guideClick(personal)
            return true
        }
        if (!editing && TownNavigation.showRailways) railways.targetAt(mouseX, mouseY)?.let {
            guideClick(it)
            return true
        }
        visiblePins().lastOrNull { mouseX >= it.x - 6 && mouseX <= it.x + 6 &&
            mouseY >= it.y - 6 && mouseY <= it.y + 6 }?.let {
            guideClick(it.pin.target)
            select(it.pin.index)
            return true
        }
        if (showWeather) weatherOrder().lastOrNull { weather.local(places[it].region) != null && hitWeather(places[it], mouseX, mouseY) }?.let {
            choose(it)
            return true
        }
        if (!editing) visibleFlightPins.asReversed().forEach { index ->
            val (x, y) = pinPoint(places[index])
            if (hitPin(x, y, mouseX, mouseY, index == selected)) {
                val place = places[index]
                val pin = place.flightPin
                guideClick(TownNavigation.point(data.config, flightName(place), pin?.x ?: place.x, pin?.y ?: place.y))
                select(index)
                return true
            }
        }
        if (!editing) places.forEachIndexed { index, place ->
            if (OutbreakClient.active(place.region) != null &&
                kotlin.math.abs(mouseX - markerX(place)) <= 9 && kotlin.math.abs(mouseY - markerY(place) + 15) <= 9) {
                choose(index)
                return true
            }
        }
        // 지도 글자(도로 번호·이름), 그다음 마커. 빈 곳은 끌어서 지도를 옮긴다.
        labels.lastOrNull {
            mouseX >= it.x && mouseX < it.x + it.w && mouseY >= it.y && mouseY < it.y + it.h
        }?.let { choose(it.index); if (editing) draggingMarker = it.index; return true }
        places.forEachIndexed { index, place ->
            if (index in numberedRoutes || index in replacedMarkers) return@forEachIndexed
            val x = markerX(place); val y = markerY(place)
            if (mouseX >= x - 5 && mouseX <= x + 5 && mouseY >= y - 5 && mouseY <= y + 5) {
                choose(index); if (editing) draggingMarker = index; return true
            }
        }
        if (!editing) mapPoint(mouseX, mouseY)?.let { if (guideClick(it, blank = true)) return true }
        dragging = true
        return dragging
    }

    private fun select(index: Int) {
        selected = index; flightMessage = ""
        val start = index * ROW_H
        scroll = scroll.coerceIn(start + ROW_H - listHeight, start).coerceIn(0, maxScroll)
        rebuildWidgets()
    }

    private fun position(place: MapPlace, mx: Double, my: Double): MapPlace {
        val (cx, cy) = localPoint(mx, my)
        return place.copy(
            x = ((cx + panX) / (contentW - 1).coerceAtLeast(1f)).coerceIn(0.0, 1.0),
            y = ((cy + panY) / (contentH - 1).coerceAtLeast(1f)).coerceIn(0.0, 1.0))
    }

    private fun applyPosition(index: Int, target: MapPlace) {
        places = places.toMutableList().also { it[index] = target }
        if (target == data.config.places[index]) moved.remove(target.region) else moved.add(target.region)
        select(index)
    }

    private fun moveTo(target: MapPlace, before: MapPlace = places[selected]) {
        if (target == before) return
        if (undo.size >= 100) undo.removeFirst()
        undo.addLast(Change(selected, before, target))
        redo.clear()
        applyPosition(selected, target)
    }

    private fun history(forward: Boolean) {
        val change = (if (forward) redo else undo).removeLastOrNull() ?: return
        (if (forward) undo else redo).addLast(change)
        applyPosition(change.index, if (forward) change.after else change.before)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (editing && draggingMarker < 0) {
            if (hasControlDown() && (keyCode == GLFW.GLFW_KEY_Z || keyCode == GLFW.GLFW_KEY_Y)) {
                history(keyCode == GLFW.GLFW_KEY_Y || hasShiftDown())
                return true
            }
            val p = places.getOrNull(selected)
            if (p != null && keyCode in GLFW.GLFW_KEY_RIGHT..GLFW.GLFW_KEY_UP) {
                val c = data.config
                val step = if (hasShiftDown()) 10.0 else 1.0
                val dx = when (keyCode) { GLFW.GLFW_KEY_LEFT -> -step; GLFW.GLFW_KEY_RIGHT -> step; else -> 0.0 }
                val dz = when (keyCode) { GLFW.GLFW_KEY_UP -> -step; GLFW.GLFW_KEY_DOWN -> step; else -> 0.0 }
                moveTo(p.copy(x = (p.x + dx / (c.maxX - c.minX)).coerceIn(0.0, 1.0),
                    y = (p.y + dz / (c.maxZ - c.minZ)).coerceIn(0.0, 1.0)))
                return true
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (button == 0) compassGrab?.let { previous ->
            if (kotlin.math.hypot(mouseX - 33, mouseY - compassY) >= 4) {
                val angle = kotlin.math.atan2(mouseY - compassY, mouseX - 33)
                if (turned || kotlin.math.abs(angle - previous) > .04) {
                    turned = true
                    rotateMap(mapAngle + angle - previous)
                    compassGrab = angle
                }
            }
            return true
        }
        if (thumbGrab >= 0 && button == 0) { dragList(mouseY); return true }
        if (draggingMarker in places.indices && button == 0) {
            if (!overMap(mouseX, mouseY)) return true
            val place = places[draggingMarker]
            if (dragStart == null) dragStart = place
            places = places.toMutableList().also { it[draggingMarker] = position(place, mouseX, mouseY) }
            labels = mapLabels()
            return true
        }
        if (dragging && button == 0) {
            if (kotlin.math.hypot(mouseX - clickX, mouseY - clickY) > 3.0) lastClick = null
            panX -= (dragX * cos + dragY * sin).toFloat()
            panY -= (dragY * cos - dragX * sin).toFloat()
            clampPan()
            labels = mapLabels()
            return true
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (button == 0 && compassGrab != null) {
            compassGrab = null
            if (!turned) playerPoint()?.let { (x, y) ->
                val (cx, cy) = localPoint(x.toDouble(), y.toDouble())
                panX += (cx + left - viewCenter).toFloat()
                panY += (cy + top - height / 2.0).toFloat()
                clampPan()
                labels = mapLabels()
            }
            return true
        }
        if (thumbGrab >= 0 && button == 0) { thumbGrab = -1.0; return true }
        if (draggingMarker >= 0 && button == 0) {
            dragStart?.let { moveTo(places[draggingMarker], it) }
            dragStart = null
            draggingMarker = -1
            return true
        }
        if (dragging && button == 0) { dragging = false; return true }
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        if (overCompass(mouseX, mouseY) && verticalAmount != 0.0) {
            rotateMap(mapAngle + Math.toRadians(verticalAmount * 15))
            return true
        }
        if (overMap(mouseX, mouseY) && verticalAmount != 0.0) {
            zoomAt(if (verticalAmount > 0) ZOOM_STEP else 1 / ZOOM_STEP, mouseX, mouseY)
            return true
        }
        if (panels && mouseX >= panelX && mouseX < width - 14 && mouseY >= listTop && mouseY < listBottom && verticalAmount != 0.0) {
            scroll = (scroll - verticalAmount * ROW_H).roundToInt().coerceIn(0, maxScroll)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }

    private companion object {
        const val ROW_H = 18
        const val MIN_ZOOM = .5f
        const val MAX_ZOOM = 4f
        const val ZOOM_STEP = 1.25f
        /** 이 배율부터 마을·섬 이름 표시 */
        const val TOWN_NAME_ZOOM = 1.5f
        /** 이 배율부터 산·숲·해변·기타 이름 표시 */
        const val DETAIL_NAME_ZOOM = 2.4f
    }
}
