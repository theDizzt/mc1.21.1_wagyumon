package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.wagyumon.feature.tm.machineMoves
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
import com.cobblemon.mod.common.api.pokedex.entry.DexEntries
import com.wagyumon.client.editor.MoveVisuals
import com.wagyumon.client.editor.EditorOptions
import com.wagyumon.client.species.SpeciesClient
import com.wagyumon.feature.species.DexPatch
import com.wagyumon.feature.samples.DexSamplePage
import com.wagyumon.feature.samples.sampleBranch
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvent
import org.joml.Quaternionf
import org.lwjgl.glfw.GLFW

/**
 * 도감 상세. 왼쪽: 이름·번호, 탭(정보·능력치·기술·진화·특성·서식지), 오른쪽: 첫 번째 타입 색 원 위의 모델(끌어서 회전).
 * Cobblemon 도감 기능: 폼·성별·색이 다른 모습(본 것만), 포즈, 변형, 울음소리, 진화 단계 이동.
 * 발견만 한 포켓몬은 모습·타입·크기까지, 포획하면 전부 보인다. 아래 ◀ [뒤로] ▶ 로 넘기거나 그리드로 돌아간다.
 */
class DexDetailScreen(private val parent: DexGridScreen, private val list: List<DexRow>, private var index: Int,
    /** 처음 보여줄 폼 (그리드에서 고른 폼, displayForm) */
    private var initialForm: String? = null) :
    Screen(Component.literal("도감")) {

    internal var mapTarget: Pair<String, String>? = null
        private set
    private var tab = 0
    private var samples: DexSamplePanel? = null
    private var patchSource: Map<String, DexPatch>? = null
    private var patchSpecies: Species? = null
    private lateinit var patchForm: FormData
    private var oldStats = emptyList<Int>()
    private var moveChanges = emptyList<com.wagyumon.feature.species.LearnChange>()
    private var changeLines = emptyList<Pair<net.minecraft.util.FormattedCharSequence, Int>>()
    private val buff = 0xFF198257.toInt()
    private val nerf = 0xFFBF3948.toInt()
    private val revised = 0xFF336BB3.toInt()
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
    private var playingCry: SimpleSoundInstance? = null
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
    private val formData: FormData get() = formOf(PokemonSpecies.getByIdentifier(row.species.resourceIdentifier) ?: row.species, form)
    private val accent: Int get() = if (known) DexData.color(formData.primaryType) else 0xFF8A909A.toInt()
    /** 두 번째 타입 색 (배경 그라데이션: 위 = 타입 1, 아래 = 타입 2) */
    private val accent2: Int get() = if (known) DexData.color2(formData.primaryType, formData.secondaryType) else accent

    private fun formOf(species: Species, form: PokedexForm?): FormData =
        form?.let { f -> species.forms.firstOrNull { it.name.equals(f.displayForm, true) } } ?: species.standardForm

    init { load() }

    private fun load() {
        progress = row.knowledge()
        forms = row.visibleForms()
        formIndex = initialForm?.let { f -> forms.indexOfFirst { it.displayForm.equals(f, true) }.takeIf { it >= 0 } } ?: 0
        initialForm = null
        variationIndex = -1
        refreshForm()
        scroll = 0
        pendingCry = known
    }

    private data class DefenseGroup(val labels: List<String>, val color: Int)
    private var defenseGroups: List<DefenseGroup>? = null

    private fun buildDefenseGroups(data: FormData): List<DefenseGroup> {
        val defenses = DexData.defenses(data.types.toList())
        val weak = defenses.filter { it.second > 1f }.sortedByDescending { it.second }
        val resist = defenses.filter { it.second in 0.01f..0.99f }.sortedBy { it.second }
        val immune = defenses.filter { it.second == 0f }
        return listOf(weak to 0xFFE5484D.toInt(), resist to 0xFF2FA36B.toInt(), immune to 0xFF6B7380.toInt()).map { (group, color) ->
            DefenseGroup(group.map { (type, m) -> DexData.typeName(type) + " ×" + multiplier(m) }, color)
        }
    }

    private fun refreshForm() {
        patchSource = null
        samples = null
        scroll = 0
        evolutionRows = null
        moveSections = null
        defenseGroups = null
        stopCry()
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
        patchSource = null
        samples = null
        moveSections = null
        defenseGroups = null
        mapTarget = null
        clickable.clear()
        val right = width - leftW()
        val cx = leftW() + right / 2
        // 아래: ◀ [뒤로] ▶ (그림의 START 자리)
        addRenderableWidget(DexButton(cx - 92, height - 34, 26, 24, "◀", { accent }, accent2 = { accent2 }) { step(-1) })
        addRenderableWidget(DexButton(cx - 60, height - 34, 120, 24, "뒤로", { accent }, accent2 = { accent2 }) { onClose() })
        addRenderableWidget(DexButton(cx + 66, height - 34, 26, 24, "▶", { accent }, accent2 = { accent2 }) { step(1) })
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
            addRenderableWidget(DexButton(bx, by, bw, 12, label, { accent }, accent2 = { accent2 }) { onPress(); rebuildWidgets() })
            by += 14
        }
    }

    private fun formLabel(f: PokedexForm?) = DexData.formLabel(f)

    private fun step(dir: Int) {
        if (list.isEmpty()) return
        index = Math.floorMod(index + dir, list.size)
        com.wagyumon.client.editor.UiSounds.page()
        load()
        rebuildWidgets()
    }

    private fun jumpTo(species: Species, targetForm: String) {
        val i = list.indexOfFirst { candidate ->
            candidate.species == species && candidate.entry.forms.any { it.displayForm.equals(targetForm, true) }
        }
        if (i < 0) return
        initialForm = targetForm
        index = i
        com.wagyumon.client.editor.UiSounds.page()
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
        // /reload can replace registry objects while this screen still holds the original grid row.
        val live = PokemonSpecies.getByIdentifier(row.species.resourceIdentifier) ?: row.species
        if (patchSource !== SpeciesClient.patches || patchSpecies !== live) refreshPatch(live)
        clickable.clear()
        val ticks = (minecraft?.player?.tickCount ?: 0) + partialTick
        val species = row.species
        val name = if (known) species.translatedName.string else "???"

        // 옅은 큰 이름 + 강조 막대 + 이름
        DexDraw.scaled(g, font, DexDraw.bold(name), -6f, 2f, 6f, 0x0E000000)
        // 이름 위: "◭339 · 기본" (회화 도감은 도감 마크, 전국 도감은 #)
        val labelColor = if (row.appendix) 0xFFC9A100.toInt() else 0xFF9AA0A8.toInt()
        val sub = DexDraw.bold(row.mark.ifEmpty { "#" }).copy().append(DexDraw.number(DexData.pad(row.number)))
            .append(DexDraw.bold(if (known) " · " + formLabel(form) else ""))
        g.drawString(font, sub, 24, 12, labelColor, false)
        val status = when (progress) { PokedexEntryProgress.OWNED -> "● 포획"; PokedexEntryProgress.SEEN -> "○ 발견"; else -> "미발견" }
        g.drawString(font, status, leftW() - 20 - font.width(status), 12, 0xFF9AA0A8.toInt(), false)
        DexDraw.fillSplit(g, 14, 24, 18, 48, accent, accent2)
        DexDraw.scaled(g, font, DexDraw.bold(name), 24f, 24f, 2.8f, 0xFF111111.toInt())

        renderTabs(g, mouseX, mouseY)
        renderContent(g, mouseX, mouseY, ticks)
        renderModel(g, ticks)
    }

    private fun refreshPatch(species: Species) {
        samples?.invalidateDetails()
        val patches = SpeciesClient.patches
        patchSource = patches
        patchSpecies = species
        moveSections = null
        val patch = if (owned) patches[species.resourceIdentifier.toString()] else null
        val data = formOf(species, form)
        patchForm = data
        // Cobblemon returns the species object itself for inherited stats and learnsets.
        oldStats = patch?.originalStats?.takeIf { data.baseStats === species.baseStats }.orEmpty()
        moveChanges = patch?.moves?.takeIf { data.moves === species.moves }.orEmpty()
        changeLines = moveChanges.flatMap { change ->
            val name = EditorOptions.moveName(change.move)
            val from = change.removed.joinToString(", ")
            val to = change.added.joinToString(", ")
            val (text, color) = when {
                from.isEmpty() -> "+ 추가  $name · $to" to buff
                to.isEmpty() -> "− 삭제  $name · $from" to nerf
                else -> "변경  $name · $from → $to" to revised
            }
            font.split(Component.literal(text), (leftW() - 48).coerceAtLeast(1)).map { it to color }
        }
    }

    private fun tabX(i: Int): Int {
        return 14 + (leftW() - 28) * i / TABS.size
    }

    private fun renderTabs(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        TABS.forEachIndexed { i, label ->
            val x = tabX(i)
            val text = DexDraw.bold(label)
            val selected = i == tab
            val end = tabX(i + 1)
            val hover = mouseY in 64..78 && mouseX in x until end
            val tw = font.width(text).coerceAtLeast(1)
            val scale = minOf(1f, (end - x - 3f) / tw)
            DexDraw.scaled(g, font, text, (x + end - tw * scale) / 2, 66f + (1f - scale) * 4, scale,
                if (selected) accent else if (hover) 0xFF6B7380.toInt() else 0xFFB4B8C0.toInt())
            if (selected) DexDraw.hGradient(g, x + 1, 77, end - 1, 80, accent, accent2)
            if ((i == 1 && oldStats.isNotEmpty()) || (i == 2 && moveChanges.isNotEmpty())) {
                g.fill(end - 5, 61, end - 1, 65, revised)
            }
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
            !owned && tab in 1..4 && tab != 3 -> note(g, x, y, "포획하면 볼 수 있습니다.")
            else -> when (tab) {
                0 -> info(g, x, y, w)
                1 -> stats(g, x, y, w)
                2 -> moves(g, x, y, w)
                3 -> evolutions(g, x, y, w, mouseX, mouseY, ticks)
                4 -> abilities(g, x, y, w)
                5 -> habitats(g, x, y, w)
                else -> samplePanel().draw(g, font, x, y, w, contentTop, contentBottom(), accent, clickable)
            }
        }
        g.disableScissor()
        val max = (contentH - (contentBottom() - contentTop)).coerceAtLeast(0)
        if (scroll > max) scroll = max
        if (max > 0) {
            val h = contentBottom() - contentTop
            val thumb = (h * h / contentH).coerceAtLeast(12)
            val ty = contentTop + (h - thumb) * scroll / max
            // 오른쪽 몬스터볼 배경에 묻히지 않게: 흰 바탕 위, 글 영역 바로 옆에 조금 굵게
            val sx = leftW() - 19
            g.fill(sx - 3, contentTop - 2, sx + 7, contentBottom() + 2, -1)
            g.fill(sx, contentTop, sx + 4, contentBottom(), 0xFFD6D9DE.toInt())
            g.fillGradient(sx, ty, sx + 4, ty + thumb, DexDraw.darken(accent, 0.1f), DexDraw.darken(accent2, 0.1f))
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
        val groups = defenseGroups ?: buildDefenseGroups(data).also { defenseGroups = it }
        for ((group, color) in groups) {
            if (group.isEmpty()) continue
            var px = x
            group.forEach { label ->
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
        // 마인크래프트 플레이어와 포켓몬 모델을 같은 축척(블록당 픽셀)으로 실루엣처럼 나란히 세운다.
        val trainer = 1.8f
        val mon = data.height / 10f
        val boxH = 72
        val scale = (boxH - 6) / maxOf(trainer, mon, 0.1f)
        val base = y + boxH
        val labelX = x + w - 110
        val areaR = labelX - 10
        g.fill(x, base, areaR, base + 1, 0xFFDCDEE2.toInt())
        // 칸 밖으로 나가지 않게 (아주 넓은 포켓몬은 잘린다)
        g.enableScissor(x, maxOf(y - 2, contentTop - 2), areaR, minOf(base + 1, contentBottom()))
        val ticks = (minecraft?.player?.tickCount ?: 0).toFloat()
        val skin = minecraft?.player?.skin ?: net.minecraft.client.resources.DefaultPlayerSkin.get(java.util.UUID(0L, 0L))
        com.wagyumon.client.card.CardArt.player(g, skin, 0, x + 16f, base.toFloat(), scale, SILHOUETTE_TRAINER)
        if (known) {
            val partner = sizePartner()
            if (partner != null && !partner.failed) {
                g.flush()
                // Fitted to the dex height (the model's own size differs) and standing on the same line as the trainer.
                com.wagyumon.client.card.CardArt.partner(g, partner, x + 34f + (areaR - x - 34) / 2f, base.toFloat(), scale, ticks,
                    yaw = -90f, color = SILHOUETTE_MON, fitHeight = mon)
            }
        }
        g.disableScissor()
        g.drawString(font, "트레이너 1.8 m", labelX, base - 22, 0xFF6B7380.toInt(), false)
        g.drawString(font, "${if (known) row.species.translatedName.string else "???"} %.1f m".format(mon), labelX, base - 10, accent, false)
        y = base + 8
        return y - y0
    }

    /** 크기 비교용 모델 (보이는 폼·모양이 바뀌면 새로 만든다). */
    private var sizeModel: com.wagyumon.client.card.CardPartner? = null
    private fun sizePartner(): com.wagyumon.client.card.CardPartner? {
        val aspects = aspects() // 오른쪽 큰 모델과 같은 폼·성별·변형
        val species = row.species
        val current = sizeModel
        if (current != null && current.pokemon.species == species && current.pokemon.aspects == aspects) return current
        return com.wagyumon.client.card.CardPartner(com.cobblemon.mod.common.pokemon.RenderablePokemon(species, aspects,
            net.minecraft.world.item.ItemStack.EMPTY)).also { sizeModel = it }
    }

    private fun multiplier(m: Float) = when (m) { 0.25f -> "¼"; 0.5f -> "½"; 0f -> "0"; else -> m.toInt().toString() }

    // --- 능력치
    /** 종족값 막대 색 (파스텔): HP 빨강, 공격 주황, 방어 노랑, 특공 초록, 특방 파랑, 스피드 보라 */
    private val MAX_TOTAL = 780
    /** 크기 비교 실루엣 색 */
    // 모델 색에 곱해지는 색이라 검정이어야 무늬 없는 단색 실루엣이 된다.
    private val SILHOUETTE_TRAINER = 0xFF000000.toInt()
    private val SILHOUETTE_MON = 0xFF000000.toInt()
    private val STAT_ANIM_MS = 600

    private fun Float.roundToIntSafe() = kotlin.math.round(this).toInt()
    /** 기술 표 열 위치 (왼쪽 끝 기준 / 오른쪽 끝에서 뺀 값) */
    private val COL_PREFIX = 36
    private val COL_POWER = 62
    private val COL_ACCURACY = 30
    private val STAT_COLORS = intArrayOf(0xFFF4A1A1.toInt(), 0xFFF8C291.toInt(), 0xFFF6DE8A.toInt(),
        0xFFA8DCA0.toInt(), 0xFF9FC3EE.toInt(), 0xFFC6A8E8.toInt())

    /** 종족값 막대 애니메이션: 탭을 열거나 폼/포켓몬이 바뀌면 0 에서 차오른다. */
    private var statAnimStart = 0L
    private var statAnimLastDraw = 0L
    private var statAnimKey: Any? = null

    /** [delay] ms 뒤 시작해 [STAT_ANIM_MS] 동안 0→1 (부드럽게 감속). */
    private fun statProgress(now: Long, delay: Int): Float {
        val t = ((now - statAnimStart - delay) / STAT_ANIM_MS.toFloat()).coerceIn(0f, 1f)
        return 1f - (1f - t) * (1f - t) * (1f - t)
    }

    private fun stats(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        var y = y0
        val data = patchForm
        val now = net.minecraft.Util.getMillis()
        // 다른 탭에 있다가 돌아왔거나(그리기가 끊김) 보여주는 폼이 바뀌면 다시 재생
        if (statAnimKey !== data || now - statAnimLastDraw > 200) { statAnimStart = now; statAnimKey = data }
        statAnimLastDraw = now
        val list = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
        val names = listOf("HP", "공격", "방어", "특공", "특방", "스피드")
        val barX = x + 46
        val barW = (w - 46 - if (oldStats.isEmpty()) 34 else 59).coerceAtLeast(1)
        heading(g, x, y, if (oldStats.isEmpty()) "종족값" else "종족값 · 원본 → 적용"); y += 14
        fun value(old: Int?, live: Int, progress: Float, color: Int) {
            val changed = old != null && old != live
            val text = if (changed) "$old → $live" else (live * progress).roundToIntSafe().toString()
            val tint = if (!changed) color else if (live > requireNotNull(old)) buff else nerf
            val label = DexDraw.bold(text)
            g.drawString(font, label, x + w - font.width(label), y + 1, tint, false)
        }
        list.forEachIndexed { i, stat ->
            val v = data.baseStats[stat] ?: 0
            g.drawString(font, names[i], x, y + 1, 0xFF6B7380.toInt(), false)
            DexDraw.pill(g, barX, y, barW, 9, 0xFFEDEEF1.toInt())
            val k = statProgress(now, i * 60)
            val fill = (barW * (v.coerceIn(0, 255) / 255f) * k).toInt()
            DexDraw.pill(g, barX, y, fill, 9, STAT_COLORS[i])
            value(oldStats.getOrNull(i), v, k, 0xFF30343B.toInt())
            y += 14
        }
        // 합계: 맨 아래 무지개 막대 (최대 780 기준, 넘으면 꽉 참)
        val total = list.sumOf { data.baseStats[it] ?: 0 }
        y += 2
        g.drawString(font, DexDraw.bold("합계"), x, y + 1, 0xFF30343B.toInt(), false)
        DexDraw.pill(g, barX, y, barW, 9, 0xFFEDEEF1.toInt())
        val kt = statProgress(now, 6 * 60)
        val totalFill = (barW * (total.coerceIn(0, MAX_TOTAL) / MAX_TOTAL.toFloat()) * kt).toInt()
        for (px in 0 until totalFill) {
            // 막대 전체 길이 기준으로 빨강→보라 색이 펼쳐진다 (파스텔 톤)
            val hue = px / barW.toFloat() * 0.8f
            g.fill(barX + px, y, barX + px + 1, y + 9, java.awt.Color.HSBtoRGB(hue, 0.42f, 0.97f) or 0xFF000000.toInt())
        }
        value(oldStats.takeIf { it.isNotEmpty() }?.sum(), total, kt, accent)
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
    /** 기술 이름(id) → 기술머신 번호 (서버가 보낸 목록, 없으면 기본 목록). 같은 기술이 여러 장이면 가장 작은 번호. */
    private val tmNumbers: Map<String, List<Int>> by lazy {
        val list = com.wagyumon.feature.tm.TechnicalMachines.clientEntries
            ?: com.wagyumon.feature.tm.TmCatalog.entries.ifEmpty { com.wagyumon.feature.tm.TmCatalog.defaults }
        list.groupBy({ it.move.lowercase() }, { it.number })
    }

    private data class MoveSection(val title: String, val rows: List<Pair<String, MoveTemplate>>, val marks: IntArray)
    private var moveSections: List<MoveSection>? = null

    private fun buildMoveSections(): List<MoveSection> {
        val learnset = patchForm.moves
        val result = mutableListOf<MoveSection>()
        fun section(title: String, rows: List<Pair<String, MoveTemplate>>) {
            if (rows.isEmpty()) return
            val marks = IntArray(rows.size)
            if (moveChanges.isNotEmpty()) rows.forEachIndexed { i, (prefix, move) ->
                val source = if (title == "레벨업") prefix else title
                val change = moveChanges.firstOrNull { it.move == move.name && source in it.added }
                if (change != null) marks[i] = if (change.removed.isEmpty()) buff else revised
            }
            result += MoveSection("$title (${rows.size})", rows, marks)
        }
        section("레벨업", learnset.levelUpMoves.entries.sortedBy { it.key }.flatMap { (lv, ms) -> ms.map { (if (lv <= 0) "기본" else "Lv.$lv") to it } })
        section("진화 시", learnset.evolutionMoves.map { "진화" to it })
        section("기술머신", learnset.machineMoves().toList().flatMap { move ->
            val numbers = tmNumbers[move.name.lowercase()]
            when {
                numbers != null -> numbers.map { it to move }
                move in learnset.tmMoves -> listOf(null to move)
                else -> emptyList()
            }
        }
            .sortedWith(compareBy({ it.first ?: Int.MAX_VALUE }, { it.second.displayName.string }))
            .map { (n, m) -> (n?.let { "TM" + it.toString().padStart(3, '0') } ?: "TM —") to m })
        section("알 기술", learnset.eggMoves.sortedBy { it.displayName.string }.map { "" to it })
        section("가르침", learnset.tutorMoves.sortedBy { it.displayName.string }.map { "" to it })
        return result
    }

    private fun moves(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        val sections = moveSections ?: buildMoveSections().also { moveSections = it }
        var y = y0
        if (changeLines.isNotEmpty()) {
            heading(g, x, y, "기술 변경 · ${moveChanges.size}종")
            y += 14
            for ((line, color) in changeLines) {
                if (y + 11 > contentTop && y < contentBottom()) g.drawString(font, line, x + 4, y, color, false)
                y += 11
            }
            y += 7
        }
        if (sections.isEmpty()) return y - y0 + note(g, x, y, "배우는 기술 정보가 없습니다.")
        // 표 머리 (제목 + 위력·명중·PP + 밑줄). 흰 바탕을 깔아 고정됐을 때 아래 줄을 가린다.
        fun header(title: String, hy: Int) {
            g.fill(x - 2, hy - 3, x + w + 2, hy + 11, -1)
            heading(g, x, hy, title)
            val head = 0xFFB4B8C0.toInt()
            rightText(g, "위력", x + w - COL_POWER, hy, head)
            rightText(g, "명중", x + w - COL_ACCURACY, hy, head)
            rightText(g, "PP", x + w, hy, head)
            g.fill(x, hy + 10, x + w, hy + 11, 0xFFEDEEF1.toInt())
        }
        val top = contentTop + 2
        val bottom = contentBottom() + 2
        var stickyTitle: String? = null
        var stickyY = top
        for ((title, rows, marks) in sections) {
            val end = y + 12 + rows.size * 12
            if (end > contentTop - 2 && y < bottom + 3) {
                if (y + 12 > contentTop) header(title, y)
                if (y < top && end > top) {
                    stickyTitle = title
                    stickyY = minOf(top, end - 12)
                }
                val start = y + 12
                // 기존 표시 범위(contentTop - 14 < 행 위치 < bottom)를 행 번호로 변환한다.
                val first = ((contentTop - 14 - start + 12) / 12).coerceAtLeast(0)
                val limit = minOf(rows.size, (bottom - start + 11) / 12)
                for (i in first until limit) {
                    val rowY = start + i * 12
                    val (prefix, move) = rows[i]
                    if (i % 2 == 1) g.fill(x - 2, rowY - 1, x + w + 2, rowY + 11, 0xFFF6F7F9.toInt())
                    if (marks[i] != 0) g.fill(x - 5, rowY, x - 2, rowY + 9, marks[i])
                    moveRow(g, x, rowY, w, prefix, move)
                }
            }
            y = end + 8
        }
        stickyTitle?.let { header(it, stickyY) }
        return y - y0
    }

    private fun rightText(g: GuiGraphics, text: String, right: Int, y: Int, color: Int) =
        g.drawString(font, text, right - font.width(text), y, color, false)

    /** 한 줄: [레벨/TM 번호] [타입 아이콘 + 분류 마크 + 이름] | 위력 | 명중 | PP (숫자는 오른쪽 정렬) */
    private fun moveRow(g: GuiGraphics, x: Int, y: Int, w: Int, prefix: String, move: MoveTemplate) {
        if (prefix.isNotEmpty()) g.drawString(font, prefix, x, y + 1, 0xFF9AA0A8.toInt(), false)
        var px = x + COL_PREFIX
        MoveVisuals.typeIcon(g, move, px, y, small = true)
        px += MoveVisuals.SMALL_ICON + 2
        px += MoveVisuals.categoryIcon(g, move, px, y - 1, 11) + 4
        val nameW = x + w - COL_POWER - 30 - px
        g.drawString(font, font.plainSubstrByWidth(move.displayName.string, nameW), px, y + 1, 0xFF30343B.toInt(), false)
        val value = 0xFF30343B.toInt()
        val none = 0xFFB4B8C0.toInt()
        val power = move.power.toInt()
        val accuracy = move.accuracy.toInt()
        rightText(g, if (power > 0) power.toString() else "—", x + w - COL_POWER, y + 1, if (power > 0) value else none)
        rightText(g, if (accuracy > 0) accuracy.toString() else "—", x + w - COL_ACCURACY, y + 1, if (accuracy > 0) value else none)
        rightText(g, move.pp.toString(), x + w, y + 1, value)
    }

    // --- 진화
    private data class Stage(val id: ResourceLocation, val form: String)
    private data class EvolutionRow(val depth: Int, val stage: Stage, val species: Species,
                                    val aspects: Set<String>, val condition: String, val mega: String? = null)
    private var evolutionRows: List<EvolutionRow>? = null

    private fun buildEvolutionRows(): List<EvolutionRow> {
        val regional = listOf(com.wagyumon.feature.species.HoehwaDex.A, com.wagyumon.feature.species.HoehwaDex.B)
            .flatMap { com.cobblemon.mod.common.api.pokedex.Dexes.dexEntryMap[it]?.getEntries().orEmpty() }
        val allowed = regional.groupBy { it.speciesId }
        fun permitted(id: ResourceLocation, name: String): Boolean = row.mark.isEmpty() ||
            allowed[id]?.any { entry -> entry.forms.any { it.displayForm.equals(name, true) } } != false
        val edges = DexEntries.evolutionDisplays.filter {
            permitted(it.fromSpecies, it.fromForm) && permitted(it.toSpecies, it.toForm)
        }
        val current = Stage(row.species.resourceIdentifier, formData.name.lowercase())
        val parents = edges.groupBy { Stage(it.toSpecies, it.toForm.lowercase()) }
        val children = edges.groupBy { Stage(it.fromSpecies, it.fromForm.lowercase()) }
        val roots = linkedSetOf<Stage>()
        val ancestors = mutableSetOf<Stage>()
        fun trace(stage: Stage) {
            if (!ancestors.add(stage)) return
            val incoming = parents[stage].orEmpty()
            if (incoming.isEmpty()) roots.add(stage)
            incoming.forEach { trace(Stage(it.fromSpecies, it.fromForm.lowercase())) }
        }
        trace(current)
        val result = mutableListOf<EvolutionRow>()
        fun walk(stage: Stage, depth: Int, aspects: Set<String>, condition: String, path: Set<Stage>) {
            if (stage in path || depth > 10 || result.size >= 100) return
            val species = PokemonSpecies.getByIdentifier(stage.id) ?: return
            val source = species.forms.firstOrNull { it.name.equals(stage.form, true) } ?: species.standardForm
            val display = aspects + source.aspects
            result += EvolutionRow(depth, stage, species, display, condition)
            val branches = children[stage].orEmpty().groupBy { Stage(it.toSpecies, it.toForm.lowercase()) }.entries
            val sorted = if (stage.id.path == "eevee") branches.sortedBy { branch ->
                regional.indexOfFirst { it.speciesId == branch.key.id }.takeIf { it >= 0 } ?: Int.MAX_VALUE
            } else branches.toList()
            sorted.forEach { (target, routes) ->
                val alternatives = routes.map { route ->
                    route.requirements.mapNotNull { requirement ->
                        requirement.tooltip?.string?.trim()?.takeIf { it.isNotBlank() }
                    }.distinct().joinToString(" · ").ifBlank { "조건 정보 없음" }
                }.distinct().joinToString("\n또는 ")
                walk(target, depth + 1, routes.first().toAspects, alternatives, path + stage)
            }
            val directForms = branches.map { it.key.form.replace('-', '_') }
            for (mega in DexMega.routes(species, display)) {
                if (mega.aspect in directForms) continue
                result += EvolutionRow(depth + 1, Stage(stage.id, mega.aspect), species,
                    display + mega.aspect, mega.condition, mega.suffix)
            }
        }
        for (root in roots) walk(root, 0, children[root]?.firstOrNull()?.fromAspects.orEmpty(), "", emptySet())
        return result
    }

    private fun samplePanel(): DexSamplePanel {
        samples?.let { return it }
        val nodes = evolutionRows ?: buildEvolutionRows().also { evolutionRows = it }
        val current = EvolutionRow(0, Stage(row.species.resourceIdentifier, formData.name.lowercase()),
            row.species, formData.aspects.toSet(), "")
        val branch = sampleBranch(nodes, current, { it.stage }, { it.depth })
        val path = mutableMapOf<Int, String>()
        val targets = branch.map { node ->
            val depth = node.depth - branch.first().depth
            val suffix = when {
                node.mega != null -> " (메가${node.mega})"
                node.species.standardForm.name.equals(node.stage.form, true) -> ""
                else -> " (${node.stage.form})"
            }
            val name = node.species.translatedName.string + suffix
            path[depth] = name
            DexSamplePanel.Target(node.stage.id.toString(), node.stage.form, name, depth, path[depth - 1])
        }
        return DexSamplePanel(targets).also { samples = it }
    }

    internal fun receiveSamples(page: DexSamplePage) { samples?.receive(page) }

    private fun selectTab(next: Int) {
        if (tab != next) com.wagyumon.client.editor.UiSounds.tab()
        tab = next
        samples = null
        clickable.clear()
        scroll = 0
    }

    private fun evolutions(g: GuiGraphics, x: Int, y0: Int, w: Int, mouseX: Int, mouseY: Int, ticks: Float): Int {
        val nodes = evolutionRows ?: buildEvolutionRows().also { evolutionRows = it }
        if (nodes.size <= 1) return note(g, x, y0, "진화하지 않는 포켓몬입니다.")
        var y = y0
        nodes.forEach { (depth, stage, species, aspects, condition, mega) ->
            val px = x + minOf(depth * 18, (w - 90).coerceAtLeast(0))
            val k = runCatching { manager.getKnowledgeForSpecies(species.resourceIdentifier) }.getOrDefault(PokedexEntryProgress.UNREGISTERED)
            val visible = k != PokedexEntryProgress.UNREGISTERED
            val current = mega == null && species == row.species && stage.form == formData.name.lowercase()
            val lines = font.split(Component.literal(condition), (x + w - px - 34).coerceAtLeast(32))
            val h = maxOf(30, 21 + lines.size * 10)
            if (current) DexDraw.hGradient(g, px - 4, y, x + w, y + h, DexDraw.lighten(accent, 0.85f), DexDraw.lighten(accent2, 0.85f))
            if (depth > 0) {
                g.fill(px - 14, y + h / 2, px - 4, y + h / 2 + 1, 0xFFC9CCD2.toInt())
                g.fill(px - 14, y - 6, px - 13, y + h / 2, 0xFFC9CCD2.toInt())
            }
            if (visible) DexModels.portrait(g, species, aspects, px + 13f, y + 2f, 26f, k == PokedexEntryProgress.SEEN, ticks)
            else g.drawString(font, DexDraw.bold("?"), px + 10, y + 11, 0xFFB4B8C0.toInt(), false)
            val name = when {
                !visible -> "???"
                mega != null -> "메가" + species.translatedName.string + mega
                else -> species.translatedName.string + when (stage.form.substringBefore('-')) {
                    "hisui" -> " (히스이)"
                    "galar" -> " (가라르)"
                    "alola" -> " (알로라)"
                    "paldea" -> " (팔데아)"
                    else -> ""
                }
            }
            g.drawString(font, DexDraw.bold(name), px + 32, y + 6, if (current) accent else 0xFF30343B.toInt(), false)
            lines.forEachIndexed { i, line ->
                g.drawString(font, line, px + 32, y + 17 + i * 10, 0xFF525E70.toInt(), false)
            }
            if (mega == null && !current && list.any { it.species == species && it.entry.forms.any { f -> f.displayForm.equals(stage.form, true) } }) {
                clickable += intArrayOf(px - 4, y, x + w, y + h) to { jumpTo(species, stage.form) }
                if (mouseX in px - 4 until x + w && mouseY in y until y + h && mouseY >= contentTop) g.fill(px - 4, y, x + w, y + h, 0x10000000)
            }
            y += h + 4
        }
        return y - y0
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

    // --- 서식지 (서버의 영역별 야생 스폰 설정, region_spawns.json)
    private fun habitats(g: GuiGraphics, x: Int, y0: Int, w: Int): Int {
        val entries = DexHabitatClient.index.regionsFor(row.species.resourceIdentifier.path)
        if (entries.isEmpty()) return note(g, x, y0, "야생에서 만날 수 있는 곳이 없습니다.")
        var y = y0
        entries.forEach { (regionId, list) ->
            val end = y + 16 + list.size * 14 + 8
            if (end < contentTop || y > contentBottom() + 2) {
                y = end
                return@forEach
            }
            val region = list.first().region
            // 영역 제목: 강조 막대 + 굵은 이름 + 구분선
            g.fill(x, y + 1, x + 2, y + 10, accent)
            val title = DexDraw.bold(font.plainSubstrByWidth(region, (w - 65).coerceAtLeast(1)))
            g.drawString(font, title, x + 6, y + 2, 0xFF30343B.toInt(), false)
            g.fill(x + w - 49, y - 1, x + w, y + 12, 0xFFE6F2FF.toInt())
            g.drawString(font, "지도 보기", x + w - 44, y + 2, 0xFF245D99.toInt(), false)
            clickable += intArrayOf(x, y - 1, x + w, y + 13) to {
                mapTarget = row.species.resourceIdentifier.path to regionId
                minecraft?.connection?.sendCommand("wagyumon townmap")
            }
            y += 16
            list.forEachIndexed { i, e ->
                if (y + 14 < contentTop || y > contentBottom() + 2) {
                    y += 14
                    return@forEachIndexed
                }
                if (i % 2 == 1) g.fill(x, y - 2, x + w, y + 12, 0xFFF6F7F9.toInt())
                // 서식지 칩 (색 = 서식지), 레벨, 조건, 오른쪽 희귀도
                val (habitatName, habitatColor) = HABITAT[e.habitat] ?: (e.habitat to 0xFF8A9099.toInt())
                val chipW = DexDraw.softChip(g, font, habitatName, x, y - 1, habitatColor)
                var tx = x + chipW + 6
                val level = e.level.takeIf { it.isNotBlank() }?.let { "Lv." + it.replace("-", "~") } ?: ""
                if (level.isNotEmpty()) {
                    g.drawString(font, DexDraw.bold(level), tx, y + 1, 0xFF30343B.toInt(), false)
                    tx += font.width(DexDraw.bold(level)) + 8
                }
                // 서버가 "등급:확률%" 로 보낸다 (예전 서버는 등급만).
                val bucket = e.bucket.substringBefore(':')
                val percent = e.bucket.substringAfter(':', "").toDoubleOrNull()
                val (rarityLabel, rarityColor) = RARITY[bucket] ?: (bucket to 0xFF8A9099.toInt())
                val rarityName = if (percent == null) rarityLabel
                    else "$rarityLabel ${if (percent >= 10) "%.0f".format(percent) else "%.1f".format(percent)}%"
                val rarityW = font.width(DexDraw.bold(rarityName)) + 12
                val conditions = buildList {
                    if (e.form.isNotBlank()) add(e.form)
                    if (e.time.isNotBlank()) add(TIME[e.time] ?: e.time)
                    e.weather.split(',').filter { it.isNotBlank() }.forEach { id ->
                        add(com.wagyumon.feature.weather.WeatherType.byId(id)?.label ?: id)
                    }
                }.joinToString(" · ")
                if (conditions.isNotEmpty())
                    g.drawString(font, font.plainSubstrByWidth(conditions, (x + w - rarityW - 6 - tx).coerceAtLeast(0)), tx, y + 1, 0xFF6B7380.toInt(), false)
                DexDraw.softChip(g, font, rarityName, x + w - rarityW, y - 1, rarityColor)
                y += 14
            }
            y += 8
        }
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
        if (pendingCry) {
            pendingCry = false
            playCry()
        }
    }

    private fun playCry() {
        val manager = minecraft?.soundManager ?: return
        stopCry()
        val species = row.species.resourceIdentifier
        val base = "pokemon.${species.path}"
        val id = listOf("${base}_${formData.name.lowercase()}.cry", "$base.cry")
            .mapNotNull { ResourceLocation.tryParse("${species.namespace}:$it") }
            .firstOrNull { manager.getSoundEvent(it) != null } ?: return
        val sound = SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id), 1f)
        playingCry = sound
        manager.play(sound)
    }

    private fun stopCry() {
        playingCry?.let { minecraft?.soundManager?.stop(it) }
        playingCry = null
    }

    override fun removed() {
        stopCry()
        super.removed()
    }

    // ---------- 입력 ----------

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        if (mouseY in 62.0..80.0) {
            TABS.indices.forEach { i ->
                val x = tabX(i)
                if (mouseX >= x && mouseX < tabX(i + 1)) { selectTab(i); return true }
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
            GLFW.GLFW_KEY_TAB -> { selectTab((tab + 1) % TABS.size); return true }
            GLFW.GLFW_KEY_BACKSPACE -> { onClose(); return true }
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    companion object {
        private val TABS = listOf("정보", "능력치", "기술", "진화", "특성", "서식지", "샘플")
        /** 서식지 이름·칩 색 */
        internal val HABITAT = mapOf(
            "land" to ("땅" to 0xFF7FB069.toInt()), "water" to ("물속" to 0xFF4F8FD8.toInt()),
            "surface" to ("수면" to 0xFF5FB6D9.toInt()), "seafloor" to ("해저" to 0xFF3D6FA8.toInt()),
            "lava" to ("용암" to 0xFFE0673A.toInt()), "air" to ("하늘" to 0xFF8FB8EA.toInt()),
        )
        /** 희귀도 이름·칩 색 */
        internal val RARITY = mapOf(
            "common" to ("흔함" to 0xFF8A9099.toInt()), "uncommon" to ("가끔" to 0xFF4CAF7A.toInt()),
            "rare" to ("드묾" to 0xFF4F7FD8.toInt()), "ultra-rare" to ("매우 드묾" to 0xFF9B5FD6.toInt()),
            "boss" to ("보스" to 0xFFD9573B.toInt()),
        )
        /** Cobblemon timeRange 이름 */
        internal val TIME = mapOf(
            "day" to "낮", "night" to "밤", "morning" to "아침", "noon" to "한낮", "afternoon" to "오후",
            "evening" to "저녁", "dusk" to "해질녘", "dawn" to "새벽", "midnight" to "한밤", "twilight" to "황혼",
        )
        private val POSE_NAMES = linkedMapOf(
            PoseType.PROFILE to "기본", PoseType.STAND to "서기", PoseType.WALK to "걷기", PoseType.SLEEP to "잠자기",
            PoseType.HOVER to "호버링", PoseType.FLY to "비행", PoseType.FLOAT to "떠 있기", PoseType.SWIM to "수영", PoseType.GLIDE to "활공",
        )
    }
}
