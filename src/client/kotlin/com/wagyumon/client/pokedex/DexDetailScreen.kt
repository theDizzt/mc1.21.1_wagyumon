package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.drop.ItemDropEntry
import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokedex.entry.PokedexForm
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState
import com.cobblemon.mod.common.entity.PoseType
import com.cobblemon.mod.common.pokemon.FormData
import com.cobblemon.mod.common.pokemon.Gender
import com.cobblemon.mod.common.pokemon.Species
import com.cobblemon.mod.common.pokemon.abilities.HiddenAbility
import com.cobblemon.mod.common.pokemon.requirements.LevelRequirement
import com.wagyumon.client.editor.MoveVisuals
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import org.joml.Quaternionf
import org.lwjgl.glfw.GLFW

/**
 * 도감 상세. 왼쪽: 이름·번호, 탭(정보·능력치·기술·진화·특성·드롭), 오른쪽: 첫 번째 타입 색 원 위의 모델(끌어서 회전).
 * Cobblemon 도감 기능: 폼·성별·색이 다른 모습(본 것만), 포즈, 변형, 울음소리, 진화 단계 이동.
 * 발견만 한 포켓몬은 모습·타입·크기까지, 포획하면 전부 보인다. 아래 ◀ [뒤로] ▶ 로 넘기거나 그리드로 돌아간다.
 */
class DexDetailScreen(private val parent: DexGridScreen, private val list: List<DexRow>, private var index: Int) :
    Screen(Component.literal("도감")) {

    private var tab = 0
    private var scroll = 0
    private var contentH = 0
    private var yaw = -35f
    private var draggingModel = false
    private var formIndex = 0
    private var gender: Gender? = null
    private var shiny = false
    private var poseIndex = 0
    private var variationIndex = -1
    private var poses: List<PoseType> = listOf(PoseType.PROFILE)
    private var posesKnown = false
    private var modelState = FloatingState()
    private var pendingCry = true
    private val clickable = ArrayList<Pair<IntArray, () -> Unit>>()

    private val row get() = list[index]
    private val manager get() = CobblemonClient.clientPokedexData
    private var progress = PokedexEntryProgress.UNREGISTERED
    private var forms: List<PokedexForm> = emptyList()
    private var genders: List<Gender> = emptyList()
    private var shinySeen = false

    private val known get() = progress != PokedexEntryProgress.UNREGISTERED
    private val owned get() = progress == PokedexEntryProgress.OWNED
    private val form: PokedexForm? get() = forms.getOrNull(formIndex)
    private val formData: FormData get() = formOf(row.species, form)
    private val accent: Int get() = if (known) DexData.color(formData.primaryType) else 0xFF8A909A.toInt()
    /** 두 번째 타입 색 (배경 그라데이션: 위 = 타입 1, 아래 = 타입 2) */
    private val accent2: Int get() = if (known) DexData.color2(formData.primaryType, formData.secondaryType) else accent

    private fun formOf(species: Species, form: PokedexForm?): FormData =
        form?.let { f -> species.forms.firstOrNull { it.name.equals(f.displayForm, true) } } ?: species.standardForm

    init { load() }

    private fun load() {
        progress = row.knowledge()
        forms = runCatching { manager.getEncounteredForms(row.entry) }.getOrDefault(emptyList()).ifEmpty { row.entry.forms.take(1) }
        formIndex = 0
        variationIndex = -1
        refreshForm()
        scroll = 0
        pendingCry = known
    }

    private fun refreshForm() {
        val f = form
        genders = if (f == null) emptyList() else runCatching { manager.getSeenGenders(row.entry, f) }.getOrDefault(emptySet())
            .filter { it != Gender.GENDERLESS }.sortedBy { it.ordinal }
        gender = genders.firstOrNull()
        shinySeen = f != null && runCatching { "shiny" in manager.getSeenShinyStates(row.entry, f) }.getOrDefault(false)
        shiny = false
        poseIndex = 0
        poses = listOf(PoseType.PROFILE)
        posesKnown = false
        modelState = FloatingState()
    }

    private fun aspects(): Set<String> {
        val set = LinkedHashSet<String>()
        set += row.entry.displayAspects
        set += formData.aspects
        when (gender) { Gender.MALE -> set += "male"; Gender.FEMALE -> set += "female"; else -> {} }
        if (shiny) set += "shiny"
        row.entry.variations.getOrNull(variationIndex)?.let { set += it.aspects }
        return set
    }

    // ---------- 조작 ----------

    override fun init() {
        clickable.clear()
        val right = width - leftW()
        val cx = leftW() + right / 2
        // 아래: ◀ [뒤로] ▶ (그림의 START 자리)
        addRenderableWidget(DexButton(cx - 92, height - 34, 26, 24, "◀", { accent }) { step(-1) })
        addRenderableWidget(DexButton(cx - 60, height - 34, 120, 24, "뒤로", { accent }) { onClose() })
        addRenderableWidget(DexButton(cx + 66, height - 34, 26, 24, "▶", { accent }) { step(1) })
        if (!known) return
        // 오른쪽 위: 모델 조작 (작은 버튼, 너비는 가장 긴 글자에 맞춤)
        val buttons = mutableListOf<Pair<String, () -> Unit>>()
        fun add(label: String, onPress: () -> Unit) { buttons += label to onPress }
        add("♪ 울음소리") { pendingCry = true }
        if (forms.size > 1) add("폼: " + formLabel(form)) { formIndex = (formIndex + 1) % forms.size; refreshForm(); pendingCry = true }
        if (genders.size > 1) add(if (gender == Gender.FEMALE) "♀ 암컷" else "♂ 수컷") {
            gender = genders[(genders.indexOf(gender) + 1) % genders.size]
        }
        if (shinySeen) add(if (shiny) "✦ 이로치" else "✧ 기본색") { shiny = !shiny }
        if (poses.size > 1) add("포즈: " + POSE_NAMES.getOrElse(poses[poseIndex]) { poses[poseIndex].name.lowercase() }) {
            poseIndex = (poseIndex + 1) % poses.size
        }
        val variations = row.entry.variations
        if (variations.isNotEmpty()) add("변형: " + (variations.getOrNull(variationIndex)?.displayName?.let { Component.translatable(it).string } ?: "기본")) {
            variationIndex = if (variationIndex + 1 >= variations.size) -1 else variationIndex + 1
        }
        val bw = (buttons.maxOf { font.width(DexDraw.bold(it.first)) } + 10).coerceAtLeast(44)
        val bx = width - bw - 6
        var by = 6
        for ((label, onPress) in buttons) {
            addRenderableWidget(DexButton(bx, by, bw, 12, label, { accent }) { onPress(); rebuildWidgets() })
            by += 14
        }
    }

    private fun formLabel(f: PokedexForm?): String {
        val name = f?.displayForm ?: return "기본"
        if (name.equals("normal", true)) return "기본"
        val key = "cobblemon.ui.pokedex.info.form.${name.lowercase().replace(' ', '_')}"
        val t = Component.translatable(key).string
        return if (t == key) name else t
    }

    private fun step(dir: Int) {
        if (list.isEmpty()) return
        index = Math.floorMod(index + dir, list.size)
        load()
        rebuildWidgets()
    }

    private fun jumpTo(species: Species) {
        val i = list.indexOfFirst { it.species == species }
        if (i < 0 || i == index) return
        index = i
        load()
        rebuildWidgets()
    }

    override fun onClose() {
        parent.focus(row)
        minecraft?.setScreen(parent)
    }

    override fun isPauseScreen() = false

    private fun leftW() = (width * 0.58f).toInt()

    // ---------- 그리기 ----------

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(0, 0, width, height, -1)
        // 오른쪽 큰 몬스터볼 문양 (타입 색): 바깥 테 + 위쪽 반 채움, 아래쪽 반 흰색, 가운데 버튼(색 고리 + 흰 원)
        val r = (height * 0.92f).toInt()
        val cx = width + (height * 0.12f).toInt()
        val cy = height / 2 + 10
        DexDraw.discGradient(g, cx, cy, r, accent, accent2)
        // 아래쪽 흰 반원: 테 두께만큼 안쪽, 가운데 줄은 위쪽 색이 살짝 내려와 띠처럼 보이게
        val inner = (r * 0.86f).toInt()
        DexDraw.disc(g, cx, cy, inner, -1, clipTop = cy + (r * 0.04f).toInt())
        // 가운데 버튼
        DexDraw.discGradient(g, cx, cy, (r * 0.36f).toInt(), accent, accent2, cy - r, cy + r)
        DexDraw.disc(g, cx, cy, (r * 0.22f).toInt(), -1)
        // 왼쪽 아래 점무늬
        for (i in 0 until 4) for (j in 0 until 3) DexDraw.disc(g, leftW() + 18 + i * 14, height - 70 + j * 14, 4, 0xFFF1F2F4.toInt())
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        clickable.clear()
        val ticks = (minecraft?.player?.tickCount ?: 0) + partialTick
        val species = row.species
        val name = if (known) species.translatedName.string else "???"

        // 옅은 큰 이름 + 강조 막대 + 이름
        DexDraw.scaled(g, font, DexDraw.bold(name), -6f, 2f, 6f, 0x0E000000)
        // 이름 위: "#339 · 기본"
        val sub = "#" + DexData.pad(row.number) + if (known) " · " + formLabel(form) else ""
        g.drawString(font, DexDraw.bold(sub), 24, 12, if (row.appendix) 0xFFC9A100.toInt() else 0xFF9AA0A8.toInt(), false)
        val status = when (progress) { PokedexEntryProgress.OWNED -> "● 포획"; PokedexEntryProgress.SEEN -> "○ 발견"; else -> "미발견" }
        g.drawString(font, status, leftW() - 20 - font.width(status), 12, 0xFF9AA0A8.toInt(), false)
        g.fill(14, 24, 18, 48, accent)
        DexDraw.scaled(g, font, DexDraw.bold(name), 24f, 24f, 2.8f, 0xFF111111.toInt())

        renderTabs(g, mouseX, mouseY)
        renderContent(g, mouseX, mouseY, ticks)
        renderModel(g, ticks)
    }

    private fun tabX(i: Int): Int {
        val w = leftW() - 40
        return 18 + w * i / TABS.size
    }

    private fun renderTabs(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        TABS.forEachIndexed { i, label ->
            val x = tabX(i)
            val text = DexDraw.bold(label)
            val selected = i == tab
            val hover = mouseY in 64..78 && mouseX in x until x + font.width(text) + 4
            g.drawString(font, text, x, 66, if (selected) accent else if (hover) 0xFF6B7380.toInt() else 0xFFB4B8C0.toInt(), false)
            if (selected) DexDraw.pill(g, x - 3, 77, font.width(text) + 6, 3, accent)
        }
        g.fill(16, 82, leftW() - 16, 83, 0xFFEDEEF1.toInt())
    }

    private val contentTop = 90
    private fun contentBottom() = height - 8

    private fun renderContent(g: GuiGraphics, mouseX: Int, mouseY: Int, ticks: Float) {
        val x = 18
        val w = leftW() - 40
        g.enableScissor(0, contentTop - 2, leftW(), contentBottom())
        val y = contentTop - scroll
        contentH = when {
            !known -> note(g, x, y, "아직 발견하지 못한 포켓몬입니다.")
            !owned && tab != 0 && tab != 3 -> note(g, x, y, "포획하면 볼 수 있습니다.")
            else -> when (tab) {
                0 -> info(g, x, y, w)
                1 -> stats(g, x, y, w)
                2 -> moves(g, x, y, w)
                3 -> evolutions(g, x, y, w, mouseX, mouseY, ticks)
                4 -> abilities(g, x, y, w)
                else -> drops(g, x, y, w)
            }
        }
        g.disableScissor()
        val max = (contentH - (contentBottom() - contentTop)).coerceAtLeast(0)
        if (scroll > max) scroll = max
        if (max > 0) {
            val h = contentBottom() - contentTop
            val thumb = (h * h / contentH).coerceAtLeast(12)
            val ty = contentTop + (h - thumb) * scroll / max
            g.fill(leftW() - 12, contentTop, leftW() - 10, contentBottom(), 0xFFEDEEF1.toInt())
            g.fill(leftW() - 12, ty, leftW() - 10, ty + thumb, accent)
        }
    }

    private fun note(g: GuiGraphics, x: Int, y: Int, text: String): Int {
        g.drawString(font, text, x, y + 4, 0xFF9AA0A8.toInt(), false)
        return 20
    }

    private fun heading(g: GuiGraphics, x: Int, y: Int, text: String) =
        g.drawString(font, DexDraw.bold(text), x, y, 0xFF9AA0A8.toInt(), false)

    private fun divider(g: GuiGraphics, x: Int, y: Int, w: Int) = g.fill(x, y, x + w, y + 1, 0xFFEDEEF1.toInt())

    private fun wrap(g: GuiGraphics, text: Component, x: Int, y: Int, w: Int, color: Int = 0xFF30343B.toInt()): Int {
        val lines = font.split(text, w)
        lines.forEachIndexed { i, line -> g.drawString(font, line, x, y + i * 10, color, false) }
        return lines.size * 10
    }

    // --- 정보
    private fun info(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        var y = y0
        val data = formData
        val descW = (w * 0.56f).toInt()
        heading(g, x, y, "설명")
        val hx = x + descW + 12
        val wx = hx + (w - descW - 12) / 2
        heading(g, hx, y, "키")
        heading(g, wx, y, "몸무게")
        y += 13
        val descH = if (owned) {
            val keys = data.pokedex.ifEmpty { row.species.pokedex }
            val text = keys.joinToString(" ") { Component.translatable(it).string }.ifBlank { "설명이 없습니다." }
            wrap(g, Component.literal(text), x, y, descW)
        } else wrap(g, Component.literal("포획하면 설명을 볼 수 있습니다."), x, y, descW, 0xFF9AA0A8.toInt())
        g.drawString(font, "%.1f m".format(data.height / 10f), hx, y, 0xFF30343B.toInt(), false)
        g.drawString(font, "%.1f kg".format(data.weight / 10f), wx, y, 0xFF30343B.toInt(), false)
        y += maxOf(descH, 20) + 8
        divider(g, x, y, w); y += 9

        heading(g, x, y + 3, "타입")
        var cx = x + 34
        data.types.forEach { cx += DexDraw.typeChip(g, font, it, cx, y) + 8 }
        if (owned) {
            val ex = maxOf(cx + 12, x + w / 2)
            heading(g, ex, y + 3, "알 그룹")
            val groups = data.eggGroups.ifEmpty { row.species.eggGroups }.joinToString(", ") { DexData.eggGroup(it.name) }
            g.drawString(font, font.plainSubstrByWidth(groups.ifEmpty { "-" }, x + w - ex - 46), ex + 46, y + 3, 0xFF30343B.toInt(), false)
        }
        y += 20
        divider(g, x, y, w); y += 9

        heading(g, x, y, "타입 상성 (받는 피해)")
        y += 14
        val defenses = DexData.defenses(data.types.toList())
        val weak = defenses.filter { it.second > 1f }.sortedByDescending { it.second }
        val resist = defenses.filter { it.second in 0.01f..0.99f }.sortedBy { it.second }
        val immune = defenses.filter { it.second == 0f }
        for ((group, color) in listOf(weak to 0xFFE5484D.toInt(), resist to 0xFF2FA36B.toInt(), immune to 0xFF6B7380.toInt())) {
            if (group.isEmpty()) continue
            var px = x
            group.forEach { (type, m) ->
                val label = DexData.typeName(type) + " ×" + multiplier(m)
                val cw = font.width(DexDraw.bold(label)) + 12
                if (px + cw > x + w) { px = x; y += 15 }
                px += DexDraw.softChip(g, font, label, px, y, color) + 4
            }
            y += 16
        }
        divider(g, x, y, w); y += 9

        // 크기 비교 (Cobblemon 크기 위젯처럼 트레이너 1.8m 와 나란히)
        heading(g, x, y, "크기 비교")
        y += 14
        val trainer = 1.8f
        val mon = data.height / 10f
        val scale = 56f / maxOf(trainer, mon, 0.1f)
        val base = y + 58
        val th = (trainer * scale).toInt().coerceAtLeast(2)
        val mh = (mon * scale).toInt().coerceAtLeast(2)
        g.fill(x + 10, base - th, x + 22, base, 0xFF6B7380.toInt())
        DexDraw.disc(g, x + 16, base - th - 4, 4, 0xFF6B7380.toInt())
        g.fill(x + 40, base - mh, x + 40 + maxOf(10, mh / 2), base, accent)
        g.fill(x, base, x + 120, base + 1, 0xFFDCDEE2.toInt())
        g.drawString(font, "트레이너 1.8 m", x + 130, base - 22, 0xFF6B7380.toInt(), false)
        g.drawString(font, "${if (known) row.species.translatedName.string else "???"} %.1f m".format(mon), x + 130, base - 10, accent, false)
        y = base + 8
        return y - y0
    }

    private fun multiplier(m: Float) = when (m) { 0.25f -> "¼"; 0.5f -> "½"; 0f -> "0"; else -> m.toInt().toString() }

    // --- 능력치
    /** 종족값 막대 색 (파스텔): HP 빨강, 공격 주황, 방어 노랑, 특공 초록, 특방 파랑, 스피드 보라 */
    private val MAX_TOTAL = 780
    private val STAT_COLORS = intArrayOf(0xFFF4A1A1.toInt(), 0xFFF8C291.toInt(), 0xFFF6DE8A.toInt(),
        0xFFA8DCA0.toInt(), 0xFF9FC3EE.toInt(), 0xFFC6A8E8.toInt())

    private fun stats(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        var y = y0
        val data = formData
        val list = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
        val names = listOf("HP", "공격", "방어", "특공", "특방", "스피드")
        val barX = x + 46
        val barW = w - 46 - 34
        heading(g, x, y, "종족값"); y += 14
        list.forEachIndexed { i, stat ->
            val v = data.baseStats[stat] ?: 0
            g.drawString(font, names[i], x, y + 1, 0xFF6B7380.toInt(), false)
            DexDraw.pill(g, barX, y, barW, 9, 0xFFEDEEF1.toInt())
            val fill = (barW * (v.coerceIn(0, 255) / 255f)).toInt().coerceAtLeast(9)
            DexDraw.pill(g, barX, y, fill, 9, STAT_COLORS[i])
            val vt = DexDraw.bold(v.toString())
            g.drawString(font, vt, x + w - font.width(vt), y + 1, 0xFF30343B.toInt(), false)
            y += 14
        }
        // 합계: 맨 아래 무지개 막대 (최대 780 기준, 넘으면 꽉 참)
        val total = list.sumOf { data.baseStats[it] ?: 0 }
        y += 2
        g.drawString(font, DexDraw.bold("합계"), x, y + 1, 0xFF30343B.toInt(), false)
        DexDraw.pill(g, barX, y, barW, 9, 0xFFEDEEF1.toInt())
        val totalFill = (barW * (total.coerceIn(0, MAX_TOTAL) / MAX_TOTAL.toFloat())).toInt()
        for (px in 0 until totalFill) {
            // 막대 전체 길이 기준으로 빨강→보라 색이 펼쳐진다 (파스텔 톤)
            val hue = px / barW.toFloat() * 0.8f
            g.fill(barX + px, y, barX + px + 1, y + 9, java.awt.Color.HSBtoRGB(hue, 0.42f, 0.97f) or 0xFF000000.toInt())
        }
        val tt = DexDraw.bold(total.toString())
        g.drawString(font, tt, x + w - font.width(tt), y + 1, accent, false)
        y += 18
        divider(g, x, y, w); y += 9
        heading(g, x, y, "기타"); y += 14
        val ratio = data.maleRatio
        val gender = if (ratio < 0) "무성" else "♂ %.1f%% · ♀ %.1f%%".format(ratio * 100, (1 - ratio) * 100)
        val ev = list.mapIndexedNotNull { i, s -> data.evYield[s]?.takeIf { it > 0 }?.let { "${names[i]} +$it" } }.joinToString(", ").ifEmpty { "-" }
        val rows = listOf(
            "포획률" to data.catchRate.toString(),
            "성비" to gender,
            "기초 경험치" to data.baseExperienceYield.toString(),
            "기초 친밀도" to data.baseFriendship.toString(),
            "경험치 그룹" to (runCatching { data.experienceGroup.name }.getOrDefault("-")),
            "노력치" to ev,
        )
        rows.forEach { (k, v) ->
            g.drawString(font, k, x, y, 0xFF6B7380.toInt(), false)
            g.drawString(font, font.plainSubstrByWidth(v, w - 80), x + 80, y, 0xFF30343B.toInt(), false)
            y += 12
        }
        return y - y0 + 4
    }

    // --- 기술
    private fun moves(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        var y = y0
        val learnset = formData.moves
        fun section(title: String, moves: List<Pair<String, MoveTemplate>>) {
            if (moves.isEmpty()) return
            heading(g, x, y, "$title (${moves.size})"); y += 13
            moves.forEach { (prefix, move) ->
                if (y > contentTop - 14 && y < contentBottom() + 2) moveRow(g, x, y, w, prefix, move)
                y += 13
            }
            y += 6
        }
        section("레벨업", learnset.levelUpMoves.entries.sortedBy { it.key }.flatMap { (lv, ms) -> ms.map { (if (lv <= 0) "-" else "Lv.$lv") to it } })
        section("진화 시", learnset.evolutionMoves.map { "진화" to it })
        section("기술머신", learnset.tmMoves.sortedBy { it.displayName.string }.map { "" to it })
        section("알 기술", learnset.eggMoves.sortedBy { it.displayName.string }.map { "" to it })
        section("가르침", learnset.tutorMoves.sortedBy { it.displayName.string }.map { "" to it })
        if (y == y0) return note(g, x, y, "배우는 기술 정보가 없습니다.")
        return y - y0
    }

    private fun moveRow(g: GuiGraphics, x: Int, y: Int, w: Int, prefix: String, move: MoveTemplate) {
        var px = x
        if (prefix.isNotEmpty()) { g.drawString(font, prefix, px, y + 1, 0xFF9AA0A8.toInt(), false); px += 34 }
        MoveVisuals.typeIcon(g, move, px, y, small = true)
        px += MoveVisuals.SMALL_ICON + 4
        g.drawString(font, font.plainSubstrByWidth(move.displayName.string, 96), px, y + 1, 0xFF30343B.toInt(), false)
        val cat = MoveVisuals.categoryName(move)
        val cx = x + w - 150
        g.drawString(font, cat, cx, y + 1, DexDraw.darken(MoveVisuals.categoryColor(move), 0.25f), false)
        val nums = MoveVisuals.numbers(move)
        g.drawString(font, font.plainSubstrByWidth(nums, 124), x + w - minOf(124, font.width(nums)), y + 1, 0xFF6B7380.toInt(), false)
    }

    // --- 진화
    private fun evolutions(g: GuiGraphics, x: Int, y0: Int, w: Int, mouseX: Int, mouseY: Int, ticks: Float): Int {
        var root: Species = row.species
        var guard = 0
        while (guard++ < 10) root = root.preEvolution?.species ?: break
        val nodes = ArrayList<Triple<Int, Species, String>>()
        fun walk(species: Species, depth: Int, condition: String, seen: MutableSet<Species>) {
            if (!seen.add(species) || nodes.size > 40) return
            nodes += Triple(depth, species, condition)
            runCatching { species.evolutions }.getOrDefault(emptySet()).forEach { evo ->
                val target = evo.result.species?.let(::lookup) ?: return@forEach
                walk(target, depth + 1, condition(evo), seen)
            }
        }
        walk(root, 0, "", HashSet())
        if (nodes.size <= 1) return note(g, x, y0, "진화하지 않는 포켓몬입니다.")
        var y = y0
        nodes.forEach { (depth, species, condition) ->
            val px = x + depth * 22
            val k = runCatching { manager.getKnowledgeForSpecies(species.resourceIdentifier) }.getOrDefault(PokedexEntryProgress.UNREGISTERED)
            val visible = k != PokedexEntryProgress.UNREGISTERED
            val current = species == row.species
            val h = 30
            if (current) DexDraw.pill(g, px - 4, y, w - depth * 22 + 4, h, DexDraw.lighten(accent, 0.85f))
            if (depth > 0) {
                g.fill(px - 14, y + h / 2, px - 4, y + h / 2 + 1, 0xFFC9CCD2.toInt())
                g.fill(px - 14, y - 6, px - 13, y + h / 2, 0xFFC9CCD2.toInt())
            }
            if (visible) DexModels.portrait(g, species, emptySet(), px + 13f, y + 2f, 26f, k == PokedexEntryProgress.SEEN, ticks)
            else g.drawString(font, DexDraw.bold("?"), px + 10, y + 11, 0xFFB4B8C0.toInt(), false)
            val name = if (visible) species.translatedName.string else "???"
            g.drawString(font, DexDraw.bold(name), px + 32, y + 6, if (current) accent else 0xFF30343B.toInt(), false)
            if (condition.isNotEmpty()) g.drawString(font, condition, px + 32, y + 17, 0xFF9AA0A8.toInt(), false)
            if (!current && list.any { it.species == species }) {
                clickable += intArrayOf(px - 4, y, x + w, y + h) to { jumpTo(species) }
                if (mouseX in px - 4 until x + w && mouseY in y until y + h && mouseY >= contentTop) g.fill(px - 4, y, x + w, y + h, 0x10000000)
            }
            y += h + 4
        }
        return y - y0
    }

    private fun lookup(name: String): Species? =
        if (':' in name) ResourceLocation.tryParse(name)?.let(PokemonSpecies::getByIdentifier) else PokemonSpecies.getByName(name.lowercase())

    private fun condition(evo: com.cobblemon.mod.common.api.pokemon.evolution.Evolution): String {
        val parts = ArrayList<String>()
        val kind = evo.javaClass.simpleName
        when {
            "Trade" in kind -> parts += "통신 교환"
            "ItemInteraction" in kind -> parts += "아이템 사용"
            "Block" in kind -> parts += "블록 상호작용"
        }
        val requirements = runCatching { evo.requirements }.getOrDefault(emptySet())
        requirements.filterIsInstance<LevelRequirement>().firstOrNull()?.let { parts += "Lv.${it.minLevel}" }
        val others = requirements.count { it !is LevelRequirement }
        if (others > 0) parts += "조건 $others"
        return parts.joinToString(" · ").ifEmpty { "레벨업" }
    }

    // --- 특성
    private fun abilities(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        var y = y0
        formData.abilities.forEach { potential ->
            val template = potential.template
            val hidden = potential is HiddenAbility
            g.drawString(font, DexDraw.bold(Component.translatable(template.displayName).string), x, y, 0xFF30343B.toInt(), false)
            if (hidden) DexDraw.softChip(g, font, "숨겨진 특성", x + font.width(DexDraw.bold(Component.translatable(template.displayName).string)) + 6, y - 2, accent)
            y += 12
            y += wrap(g, Component.translatable(template.description), x, y, w, 0xFF6B7380.toInt()) + 8
        }
        if (y == y0) return note(g, x, y0, "특성 정보가 없습니다.")
        return y - y0
    }

    // --- 드롭
    private fun drops(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        var y = y0
        val entries = runCatching { formData.drops.entries }.getOrDefault(emptyList()).filterIsInstance<ItemDropEntry>()
        entries.forEach { e ->
            val item = BuiltInRegistries.ITEM.get(e.item)
            g.renderItem(ItemStack(item), x, y)
            g.drawString(font, item.description.string, x + 22, y + 4, 0xFF30343B.toInt(), false)
            val range = e.quantityRange?.let { if (it.first == it.last) "${it.first}개" else "${it.first}~${it.last}개" } ?: "${e.quantity}개"
            val text = "%s · %.0f%%".format(range, e.percentage)
            g.drawString(font, text, x + w - font.width(text), y + 4, 0xFF6B7380.toInt(), false)
            y += 20
        }
        if (entries.isEmpty()) return note(g, x, y0, "떨어뜨리는 아이템이 없습니다.")
        return y - y0
    }

    // --- 모델
    private fun renderModel(g: GuiGraphics, ticks: Float) {
        val right = width - leftW()
        val cx = leftW() + right / 2f
        val box = minOf(height * 0.6f, right * 0.78f)
        if (!known) {
            val q = DexDraw.bold("?")
            DexDraw.scaled(g, font, q, cx - font.width(q) * 4f, height * 0.36f, 8f, 0xCCFFFFFF.toInt())
            return
        }
        val pose = poses.getOrElse(poseIndex) { PoseType.PROFILE }
        DexModels.draw(g, row.species, aspects(), "detail", cx, height * 0.2f, box / 33f, 20f,
            Quaternionf().rotationXYZ(Math.toRadians(13.0).toFloat(), Math.toRadians(yaw.toDouble()).toFloat(), 0f),
            pose, false, ticks, modelState)
        if (!posesKnown) {
            posesKnown = true
            val found = modelState.currentModel?.poses?.values?.flatMap { it.poseTypes }?.toSet().orEmpty()
            val list = listOf(PoseType.PROFILE) + POSE_NAMES.keys.filter { it != PoseType.PROFILE && it in found }
            if (list.size > 1) { poses = list; rebuildWidgets() }
        }
        if (pendingCry && modelState.currentModel != null) {
            pendingCry = false
            runCatching { modelState.activeAnimations.clear(); modelState.addFirstAnimation(setOf("cry")) }
        }
    }

    // ---------- 입력 ----------

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (mouseY in 62.0..80.0) {
            TABS.indices.forEach { i ->
                val x = tabX(i)
                if (mouseX >= x - 3 && mouseX < x + font.width(DexDraw.bold(TABS[i])) + 4) { tab = i; scroll = 0; return true }
            }
        }
        if (mouseY >= contentTop && mouseY < contentBottom()) {
            clickable.firstOrNull { (r, _) -> mouseX >= r[0] && mouseX < r[2] && mouseY >= r[1] && mouseY < r[3] }?.let { it.second(); return true }
        }
        if (mouseX > leftW() && known) { draggingModel = true; return true }
        return false
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (draggingModel) { yaw += dragX.toFloat() * 1.5f; return true }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        draggingModel = false
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (mouseX < leftW()) { scroll = (scroll - (scrollY * 18).toInt()).coerceAtLeast(0); return true }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        when (keyCode) {
            GLFW.GLFW_KEY_LEFT -> { step(-1); return true }
            GLFW.GLFW_KEY_RIGHT -> { step(1); return true }
            GLFW.GLFW_KEY_TAB -> { tab = (tab + 1) % TABS.size; scroll = 0; return true }
            GLFW.GLFW_KEY_BACKSPACE -> { onClose(); return true }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    companion object {
        private val TABS = listOf("정보", "능력치", "기술", "진화", "특성", "드롭")
        private val POSE_NAMES = linkedMapOf(
            PoseType.PROFILE to "기본", PoseType.STAND to "서기", PoseType.WALK to "걷기", PoseType.SLEEP to "잠자기",
            PoseType.HOVER to "호버링", PoseType.FLY to "비행", PoseType.FLOAT to "떠 있기", PoseType.SWIM to "수영", PoseType.GLIDE to "활공",
        )
    }
}
