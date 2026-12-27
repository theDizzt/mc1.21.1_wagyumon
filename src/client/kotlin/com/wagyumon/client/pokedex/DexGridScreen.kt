package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.types.ElementalType
import com.cobblemon.mod.common.api.types.ElementalTypes
import com.cobblemon.mod.common.entity.PoseType
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Renderable
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import org.joml.Quaternionf
import org.lwjgl.glfw.GLFW
import org.lwjgl.opengl.GL11

/**
 * 와규몬 도감 (단축키 Y). 왼쪽: 고른 포켓몬 이름 + 한 줄 5칸 그리드(휠 스크롤), 오른쪽: 첫 번째 타입 색 띠 위의 큰 모델.
 * 위쪽: 도감 전환(회화 본토·비경·전국), 이름·번호 검색, 등록 상태·타입 필터, 발견/포획 수.
 * 칸을 한 번 누르면 고르고, 고른 칸을 다시 누르거나 [자세히]·Enter 로 상세 화면.
 */
class DexGridScreen : Screen(Component.literal("도감")) {
    private var dexes = DexData.dexes()
    private var rows: List<DexRow> = emptyList()
    private var shown: List<DexRow> = emptyList()
    private val knowledge = HashMap<DexRow, PokedexEntryProgress>()

    private var gridX = 0
    private var gridY = 0
    private var cell = 40
    private var visibleRows = 1
    private var leftW = 0
    private var dragging = false
    /** 오른쪽 큰 모델 회전 (드래그) */
    private var yaw = -35f
    private var rotating = false

    private lateinit var search: EditBox
    private lateinit var statusButton: DexButton
    private lateinit var typeButton: DexButton
    /** 오른쪽 큰 모델의 폼 바꾸기 (만난 폼이 2개 이상일 때만 보임, 모델 위에 그린다) */
    private lateinit var formButton: DexButton
    private val formIndices = mutableMapOf<DexRow, Int>()
    private val encountered = mutableMapOf<DexRow, List<com.cobblemon.mod.common.api.pokedex.entry.PokedexForm>>()

    private var selected: DexRow? = null
    private var counts = ""
    private val forms = mutableMapOf<DexRow, com.cobblemon.mod.common.pokemon.FormData>()
    private val models = mutableMapOf<DexRow, DexModels.Prepared>()

    private fun model(row: DexRow) = models.getOrPut(row) {
        DexModels.Prepared(row.species, row.entry.displayAspects + formData(row).aspects)
    }
    private val accent: Int get() = selected?.let {
        if (progress(it) == PokedexEntryProgress.UNREGISTERED) null else DexData.color(formData(it).primaryType)
    } ?: selected?.let { accentOf(it) } ?: 0xFF5A6273.toInt()
    /** 띠 그라데이션 아래쪽 색 = 두 번째 타입 (단일 타입이면 accent) */
    private val accent2: Int get() = selected?.let {
        if (progress(it) == PokedexEntryProgress.UNREGISTERED) null else formData(it).let { f -> DexData.color2(f.primaryType, f.secondaryType) }
    } ?: accent

    // 다른 칸을 그릴 때 선택한 폼이 초기화되지 않도록 항목별로 관리한다.
    private fun formsOf(row: DexRow) = encountered.getOrPut(row) {
        row.visibleForms()
    }

    private fun currentForm(row: DexRow) = formsOf(row).getOrNull(formIndices[row] ?: 0)

    /** 고른 폼의 종 데이터 (타입·모양) */
    private fun formData(row: DexRow) = forms.getOrPut(row) {
        currentForm(row)?.let { f -> row.species.forms.firstOrNull { it.name.equals(f.displayForm, true) } } ?: row.species.standardForm
    }

    private fun progress(row: DexRow) = knowledge.getOrPut(row) { row.knowledge() }

    private fun accentOf(row: DexRow): Int =
        if (progress(row) == PokedexEntryProgress.UNREGISTERED) 0xFF8A909A.toInt() else DexData.color(formData(row).primaryType)

    override fun init() {
        dexes = DexData.dexes()
        if (state.dex !in dexes.indices) state.dex = 0
        loadRows()

        leftW = (width * 0.56f).toInt()
        val top = 22
        // 도감 전환
        addRenderableWidget(DexButton(10, top, 16, 16, "◀", { accent }, accent2 = { accent2 }) { switchDex(-1) })
        addRenderableWidget(DexButton(112, top, 16, 16, "▶", { accent }, accent2 = { accent2 }) { switchDex(1) })
        search = EditBox(font, 134, top + 1, (leftW - 134 - 150).coerceIn(60, 140), 14, Component.literal("검색"))
        search.setHint(Component.literal("이름·번호 검색"))
        search.value = state.search
        search.setResponder { state.search = it; state.scroll = 0; applyFilter() }
        addRenderableWidget(search)
        val fx = search.x + search.width + 6
        statusButton = addRenderableWidget(DexButton(fx, top, 62, 16, STATUS[state.status], { accent }, accent2 = { accent2 }) {
            state.status = (state.status + 1) % STATUS.size; state.scroll = 0; statusButton.label = STATUS[state.status]; applyFilter()
        })
        typeButton = addRenderableWidget(DexButton(fx + 66, top, 66, 16, typeLabel(), { accent }, accent2 = { accent2 }) {
            state.type = (state.type + 1) % (TYPES.size + 1); state.scroll = 0; typeButton.label = typeLabel(); applyFilter()
        })

        gridX = 14
        gridY = 70
        cell = ((leftW - gridX - 16) / COLUMNS).coerceIn(26, 56)
        visibleRows = ((height - gridY - 10) / cell).coerceAtLeast(1)

        addRenderableWidget(DexButton(10, 4, 53, 15, "기술 도감", { accent }, filled = true) {
            minecraft?.setScreen(MoveDexScreen(this))
        })
        addRenderableWidget(DexButton(67, 4, 53, 15, "특성 도감", { accent }, filled = true) {
            minecraft?.setScreen(AbilityDexScreen(this))
        })
        // 오른쪽 위 구석: 나가기 (큰 도감 번호는 그 아래)
        addRenderableWidget(DexButton(width - 50, 6, 44, 14, "✕ 나가기", { accent }, accent2 = { accent2 }) { onClose() })
        // 폼 버튼: 타입 표기 바로 위 가운데. 입력만 등록하고 그리기는 모델 뒤에 직접 (모델이 가리지 않게)
        formButton = DexButton(leftW + (width - leftW) / 2 - 50, height - 70, 100, 14, "", { accent }, accent2 = { accent2 }) {
            val row = selected
            if (row != null) {
                formIndices[row] = ((formIndices[row] ?: 0) + 1) % formsOf(row).size.coerceAtLeast(1)
                forms.remove(row)
                models.remove(row)
                yaw = -35f
            }
        }
        addWidget(formButton)

        val bx = leftW + (width - leftW) / 2
        addRenderableWidget(DexButton(bx - 86, height - 30, 24, 20, "◀", { accent }, accent2 = { accent2 }) { move(-1) })
        addRenderableWidget(DexButton(bx - 56, height - 30, 112, 20, "자세히 보기", { accent }, filled = true, accent2 = { accent2 }) { openDetail() })
        addRenderableWidget(DexButton(bx + 62, height - 30, 24, 20, "▶", { accent }, accent2 = { accent2 }) { move(1) })
        applyFilter()
    }

    private fun typeLabel() = if (state.type == 0) "모든 타입" else TYPES[state.type - 1].let(DexData::typeName)

    private fun loadRows() {
        rows = dexes.getOrNull(state.dex)?.let(DexData::rows).orEmpty()
        knowledge.clear()
        encountered.clear()
        formIndices.clear()
        forms.clear()
        models.clear()
        val seen = rows.count { progress(it) != PokedexEntryProgress.UNREGISTERED }
        val caught = rows.count { progress(it) == PokedexEntryProgress.OWNED }
        counts = "발견 $seen · 포획 $caught / ${rows.size}"
    }

    private fun switchDex(dir: Int) {
        if (dexes.isEmpty()) return
        state.dex = Math.floorMod(state.dex + dir, dexes.size)
        state.scroll = 0
        loadRows()
        applyFilter()
    }

    private fun applyFilter() {
        val query = state.search.trim().lowercase()
        val type = TYPES.getOrNull(state.type - 1)
        shown = rows.filter { row ->
            val p = progress(row)
            val statusOk = when (state.status) {
                1 -> p == PokedexEntryProgress.OWNED
                2 -> p == PokedexEntryProgress.SEEN
                3 -> p == PokedexEntryProgress.UNREGISTERED
                else -> true
            }
            val known = p != PokedexEntryProgress.UNREGISTERED
            val typeOk = type == null || (known && type in formData(row).types)
            val searchOk = query.isEmpty() || row.number.toString() == query.trimStart('0') || DexData.pad(row.number).contains(query) ||
                (known && row.species.translatedName.string.lowercase().contains(query))
            statusOk && typeOk && searchOk
        }
        selected = shown.firstOrNull { it.entry.id == state.selectedId } ?: shown.firstOrNull()
        clampScroll()
    }

    private fun totalRows() = (shown.size + COLUMNS - 1) / COLUMNS
    private fun clampScroll() { state.scroll = state.scroll.coerceIn(0, (totalRows() - visibleRows).coerceAtLeast(0)) }

    private fun move(dir: Int) {
        if (shown.isEmpty()) return
        val i = shown.indexOf(selected).coerceAtLeast(0)
        select(shown[Math.floorMod(i + dir, shown.size)])
    }

    private fun select(row: DexRow) {
        if (state.selectedId != row.entry.id) { yaw = -35f; com.wagyumon.client.editor.UiSounds.select() }
        state.selectedId = row.entry.id
        selected = row
        val r = shown.indexOf(row) / COLUMNS
        if (r < state.scroll) state.scroll = r
        if (r >= state.scroll + visibleRows) state.scroll = r - visibleRows + 1
    }

    private fun openDetail() {
        val row = selected ?: return
        com.wagyumon.client.editor.UiSounds.page()
        minecraft?.setScreen(DexDetailScreen(this, shown, shown.indexOf(row), currentForm(row)?.displayForm))
    }

    /** 상세 화면에서 넘긴 포켓몬을 그리드에서도 고른 상태로. */
    fun focus(row: DexRow) { if (row in shown) select(row) }

    override fun isPauseScreen() = false

    // ---------- 그리기 ----------

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(0, 0, width, height, 0xFFF4F5F7.toInt())
        // 왼쪽의 큰 옅은 원 (몬스터볼 무늬)
        val r = (height * 0.62f).toInt()
        DexDraw.disc(g, (leftW * 0.42f).toInt(), (height * 0.62f).toInt(), r, 0xFFEAEBEE.toInt())
        DexDraw.disc(g, (leftW * 0.42f).toInt(), (height * 0.62f).toInt(), (r * 0.62f).toInt(), 0xFFF4F5F7.toInt())
        band(g)
    }

    /** 오른쪽: 검은 테를 두른 기울어진 타입 색 띠. */
    private fun band(g: GuiGraphics) {
        val pose = g.pose()
        val cx = leftW + (width - leftW) * 0.55f
        pose.pushPose()
        pose.translate(cx, height / 2f, 0f)
        pose.mulPose(Axis.ZP.rotationDegrees(18f))
        val half = ((width - leftW) * 0.26f).toInt().coerceAtLeast(30)
        val tall = height
        g.fill(-half - 10, -tall, half + 10, tall, 0xFF111111.toInt())
        g.fill(-half - 4, -tall, half + 4, tall, -1)
        // 화면 위(타입 1) → 아래(타입 2) 그라데이션. 띠가 화면보다 길어 보이는 구간(±height/2)에 맞춘다.
        val vis = height / 2 + 20
        g.fill(-half, -tall, half, -vis, accent)
        DexDraw.fillSplit(g, -half, -vis, half, vis, accent, accent2)
        g.fill(-half, vis, half, tall, accent2)
        // 단일 타입일 때만 명암 그라데이션 (두 타입이면 색이 흐려지지 않게 덮지 않는다)
        if (accent == accent2) g.fillGradient(-half, -tall, half, tall, DexDraw.alpha(DexDraw.lighten(accent, 0.25f), 0x50), DexDraw.alpha(DexDraw.darken(accent, 0.2f), 0x50))
        // 띠 가운데에 타입 1 문양을 옅게 (모르는 포켓몬이면 없음)
        val sel = selected
        if (sel != null && progress(sel) != PokedexEntryProgress.UNREGISTERED) {
            pose.mulPose(Axis.ZP.rotationDegrees(-18f))
            val size = (half * 1.6f).toInt()
            com.wagyumon.client.TypeMarks.draw(g, formData(sel).primaryType.name, -size / 2, -size / 2, size, 0x38FFFFFF)
        }
        pose.popPose()
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        // super.render 대신 배경 → 내용 → 버튼 순서: 큰 모델이 버튼 위로 그려지지 않게 버튼은 모델 다음에 그린다.
        renderBackground(g, mouseX, mouseY, partialTick)
        val ticks = (minecraft?.player?.tickCount ?: 0) + partialTick
        val title = DexDraw.bold("POKÉDEX")
        g.drawString(font, title, (width - font.width(title)) / 2, 7, 0xFFB4B8C0.toInt(), false)

        // 도감 이름 + 발견/포획 수
        val dexName = dexes.getOrNull(state.dex)?.let(DexData::dexName) ?: "도감 없음"
        val nameText = DexDraw.bold(font.plainSubstrByWidth(dexName, 80))
        g.drawString(font, nameText, 69 - font.width(nameText) / 2, 26, 0xFF30343B.toInt(), false)
        g.drawString(font, counts, leftW - font.width(counts) - 4, 46, 0xFF7A808A.toInt(), false)

        // 고른 포켓몬 이름
        val sel = selected
        if (sel != null) {
            val known = progress(sel) != PokedexEntryProgress.UNREGISTERED
            val name = if (known) sel.species.translatedName.string else "???"
            // 위쪽 필터 줄(22~38)과 그리드(70) 사이에 두고, 오른쪽 발견/포획 수와 겹치지 않게 자른다.
            val maxW = ((leftW - font.width(counts) - 12 - gridX) / 2.2f).toInt()
            val label = font.plainSubstrByWidth(name.uppercase(), maxW)
            DexDraw.outlined(g, font, label, gridX.toFloat(), 46f, 2.2f, -1, 0xFF111111.toInt())
        }

        renderGrid(g, mouseX, mouseY, ticks)
        renderShowcase(g, ticks)
        // renderables 는 private: 화면에 단 위젯(children)을 직접 그린다. 폼 버튼은 아래에서 따로 그린다.
        children().forEach { if (it is Renderable && it !== formButton) it.render(g, mouseX, mouseY, partialTick) }
        // 폼 버튼 (만난 폼이 2개 이상일 때)
        val fsel = selected
        val multi = fsel != null && progress(fsel) != PokedexEntryProgress.UNREGISTERED && formsOf(fsel).size > 1
        formButton.visible = multi
        formButton.active = multi
        if (multi) {
            formButton.label = "◆ 폼: " + DexData.formLabel(currentForm(fsel)) + "  (${(formIndices[fsel] ?: 0) + 1}/${formsOf(fsel).size})"
            g.pose().pushPose()
            g.pose().translate(0f, 0f, 500f) // 큰 모델보다 앞
            formButton.render(g, mouseX, mouseY, partialTick)
            g.pose().popPose()
        }
        if (shown.isEmpty()) g.drawString(font, "조건에 맞는 포켓몬이 없습니다.", gridX, gridY + 10, 0xFF7A808A.toInt(), false)
    }

    private fun renderGrid(g: GuiGraphics, mouseX: Int, mouseY: Int, ticks: Float) {
        val bottom = gridY + visibleRows * cell
        g.enableScissor(gridX - 6, gridY - 6, gridX + COLUMNS * cell + 8, bottom + 4)
        var selectedPos: Pair<Int, Int>? = null
        for (r in 0 until visibleRows) for (c in 0 until COLUMNS) {
            val i = (state.scroll + r) * COLUMNS + c
            val row = shown.getOrNull(i) ?: continue
            val x = gridX + c * cell
            val y = gridY + r * cell
            val p = progress(row)
            when (p) {
                PokedexEntryProgress.UNREGISTERED -> {
                    g.fill(x, y, x + cell, y + cell, 0xFFDCDEE2.toInt())
                    g.fill(x + 1, y + 1, x + cell - 1, y + cell - 1, 0xFFE8E9EC.toInt())
                    val q = DexDraw.bold("?")
                    DexDraw.scaled(g, font, q, x + cell / 2f - font.width(q), y + cell / 2f - 8f, 2f, 0xFFB4B8C0.toInt())
                }
                else -> {
                    // 위 = 타입 1 색, 아래 = 타입 2 색 (단일 타입이면 같은 색의 명암)
                    val fd = formData(row)
                    val color = DexData.color(fd.primaryType)
                    val color2 = DexData.color2(fd.primaryType, fd.secondaryType)
                    val seenOnly = p == PokedexEntryProgress.SEEN
                    when {
                        seenOnly -> g.fillGradient(x, y, x + cell, y + cell, 0xFFC9CCD2.toInt(), 0xFFB4B8C0.toInt())
                        // 두 타입: 위·아래는 각 타입 색 그대로, 가운데에서만 섞는다
                        fd.secondaryType != null -> DexDraw.fillSplit(g, x, y, x + cell, y + cell, color, color2)
                        else -> g.fillGradient(x, y, x + cell, y + cell, DexDraw.lighten(color, 0.15f), DexDraw.darken(color, 0.12f))
                    }
                    // 칸 안 큰 원 무늬
                    DexDraw.disc(g, x + cell * 3 / 4, y + cell / 4, cell / 2, 0x18FFFFFF, y, y + cell)
                    // 큰 포켓몬도 칸(정사각형) 밖으로 나오지 않게 칸마다 잘라 그린다.
                    g.enableScissor(x, y, x + cell, y + cell)
                    val model = model(row)
                    DexModels.portrait(g, row.species, model.aspects, x + cell / 2f, y - cell * 0.04f, cell.toFloat(), seenOnly, ticks, model)
                    g.disableScissor()
                    if (p == PokedexEntryProgress.OWNED) g.fill(x + cell - 6, y + 3, x + cell - 3, y + 6, -1)
                }
            }
            // 번호는 모델 위에 (깊이 앞쪽), 그림자 대신 얇은 테두리
            g.pose().pushPose()
            g.pose().translate(0f, 0f, 400f)
            DexDraw.outlined(g, font, DexData.pad(row.number), x + 4f, y + cell - 11f, 1f,
                if (row.appendix) 0xFFFFE14D.toInt() else -1, 0xFF111111.toInt(), number = true)
            g.pose().popPose()
            if (row.entry.id == selected?.entry?.id) selectedPos = x to y
            if (mouseX in x until x + cell && mouseY in y until y + cell && mouseY < bottom) g.fill(x, y, x + cell, y + cell, 0x30FFFFFF)
        }
        // 고른 칸: 칸 안쪽에 깔끔한 흰 테 2px (검은 그림자·바깥 테 없음)
        selectedPos?.let { (x, y) ->
            val pose = g.pose()
            pose.pushPose()
            pose.translate(0f, 0f, 500f)
            g.renderOutline(x, y, cell, cell, -1)
            g.renderOutline(x + 1, y + 1, cell - 2, cell - 2, -1)
            pose.popPose()
        }
        g.disableScissor()
        // 스크롤 막대
        val total = totalRows()
        if (total > visibleRows) {
            val bx = gridX + COLUMNS * cell + 6
            val h = visibleRows * cell
            g.fill(bx, gridY, bx + 3, gridY + h, 0xFFDCDEE2.toInt())
            val thumb = (h * visibleRows / total).coerceAtLeast(10)
            val ty = gridY + (h - thumb) * state.scroll / (total - visibleRows)
            g.fillGradient(bx, ty, bx + 3, ty + thumb, accent, accent2)
        }
    }

    /** 오른쪽 띠 위의 큰 모델과 번호·타입. */
    private fun renderShowcase(g: GuiGraphics, ticks: Float) {
        val row = selected ?: return
        val p = progress(row)
        val cx = leftW + (width - leftW) / 2f
        val box = minOf(height * 0.56f, (width - leftW) * 0.75f)
        if (p == PokedexEntryProgress.UNREGISTERED) {
            val q = DexDraw.bold("?")
            DexDraw.scaled(g, font, q, cx - font.width(q) * 3f, height * 0.4f, 6f, 0xCCFFFFFF.toInt())
        } else {
            // 아래 타입 표기·버튼 줄 위까지만 그린다. 위쪽은 자르지 않는다 (번호·나가기 버튼은 모델 다음에 위로 그림).
            g.enableScissor(leftW, 0, width, showcaseBottom())
            val fd = formData(row)
            val model = model(row)
            DexModels.draw(g, row.species, model.aspects, "show:" + row.entry.id + "/" + fd.name, cx, height * 0.12f, box / 33f, 20f,
                Quaternionf().rotationXYZ(Math.toRadians(13.0).toFloat(), Math.toRadians(yaw.toDouble()).toFloat(), 0f), PoseType.PROFILE,
                p == PokedexEntryProgress.SEEN, ticks, prepared = model)
            g.disableScissor()
            // 모델은 깊이가 커서 뒤에 그리는 번호·버튼을 가린다: 깊이를 비워 이후 UI가 항상 위에 오게.
            g.flush()
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
        }
        val pose = g.pose()
        pose.pushPose()
        pose.translate(0f, 0f, 300f)
        // 도감 번호: 화면 오른쪽 위에 크게, 흰 글씨 + 검은 테두리
        val no = DexData.pad(row.number)
        val scale = 4f
        DexDraw.outlined(g, font, no, width - 12f - font.width(DexDraw.number(no)) * scale, 26f, scale, -1, 0xFF111111.toInt(),
            number = true)
        if (p != PokedexEntryProgress.UNREGISTERED) {
            val types = formData(row).types.toList()
            val widths = types.map { DexDraw.typeChipWidth(font, it) }
            var x = (cx - (widths.sum() + 8 * (types.size - 1)) / 2f).toInt()
            types.forEachIndexed { i, t -> DexDraw.typeChip(g, font, t, x, height - 50, onColor = true); x += widths[i] + 8 }
        }
        pose.popPose()
    }

    /** 큰 모델이 그려지는 아래 끝 (타입 표기 바로 위) */
    private fun showcaseBottom() = height - 54

    // ---------- 입력 ----------

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val c = ((mouseX - gridX) / cell).toInt()
        val r = ((mouseY - gridY) / cell).toInt()
        if (mouseX >= gridX && mouseY >= gridY && c in 0 until COLUMNS && r in 0 until visibleRows) {
            val row = shown.getOrNull((state.scroll + r) * COLUMNS + c) ?: return true
            if (row.entry.id == selected?.entry?.id) openDetail() else select(row)
            return true
        }
        // 스크롤 막대 끌기
        val bx = gridX + COLUMNS * cell + 6
        if (mouseX >= bx - 2 && mouseX <= bx + 5 && mouseY >= gridY && mouseY <= gridY + visibleRows * cell) { dragging = true; scrollTo(mouseY); return true }
        // 오른쪽 큰 모델 드래그 회전
        val sel = selected
        if (button == 0 && mouseX > leftW && mouseY < showcaseBottom() && sel != null && progress(sel) != PokedexEntryProgress.UNREGISTERED) {
            rotating = true; return true
        }
        return false
    }

    private fun scrollTo(mouseY: Double) {
        val total = totalRows()
        if (total <= visibleRows) return
        state.scroll = (((mouseY - gridY) / (visibleRows * cell)) * (total - visibleRows + 1)).toInt()
        clampScroll()
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        if (dragging) { scrollTo(mouseY); return true }
        if (rotating) { yaw += dragX.toFloat() * 1.5f; return true }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        dragging = false
        rotating = false
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY != 0.0) { state.scroll -= kotlin.math.sign(scrollY).toInt(); clampScroll(); return true }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (!search.isFocused) when (keyCode) {
            GLFW.GLFW_KEY_LEFT -> { move(-1); return true }
            GLFW.GLFW_KEY_RIGHT -> { move(1); return true }
            GLFW.GLFW_KEY_UP -> { move(-COLUMNS); return true }
            GLFW.GLFW_KEY_DOWN -> { move(COLUMNS); return true }
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> { openDetail(); return true }
            GLFW.GLFW_KEY_Y -> { onClose(); return true }
        }
        if (search.isFocused && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) { setFocused(null); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    /** 다시 열어도 도감·필터·위치를 기억한다 (게임을 끄기 전까지). */
    private class State {
        var dex = 0
        var status = 0
        var type = 0
        var search = ""
        var scroll = 0
        var selectedId: net.minecraft.resources.ResourceLocation? = null
    }

    companion object {
        const val COLUMNS = 5
        private val state = State()
        private val STATUS = listOf("전체", "포획", "발견만", "미발견")
        private val TYPES: List<ElementalType> by lazy {
            listOf("normal", "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground",
                "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy").mapNotNull(ElementalTypes::get)
        }

        fun open() {
            val mc = net.minecraft.client.Minecraft.getInstance()
            if (mc.player == null) return
            mc.setScreen(DexGridScreen())
        }
    }
}
