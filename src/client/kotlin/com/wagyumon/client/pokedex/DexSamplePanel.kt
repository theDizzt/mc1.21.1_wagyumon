package com.wagyumon.client.pokedex

import com.wagyumon.client.editor.EditorOptions
import com.wagyumon.client.editor.LightTheme
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.samples.*
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence

internal class DexSamplePanel(private val targets: List<Target>) {
    data class Target(val species: String, val form: String, val name: String, val depth: Int, val parent: String?)
    private class Card(val sample: DexSample) {
        var open = false
        var details: DexSampleDetails? = null
        var preview: List<FormattedCharSequence>? = null
    }
    private class Section(val target: Target, val cards: List<Card>) {
        var header: List<FormattedCharSequence>? = null
    }

    private companion object { var nextSequence = 0 }
    private var sequence = 0
    private val ids = targets.map { it.species }.distinct().joinToString("\n")
    private val received = mutableListOf<DexSample>()
    private var sections = emptyList<Section>()
    private var status = "샘플을 불러오는 중…"
    private var deadline = 0L

    init { request() }

    fun invalidateDetails() {
        for (section in sections) for (card in section.cards) card.details = null
    }

    private fun request() {
        sequence = ++nextSequence
        deadline = System.nanoTime() + 10_000_000_000L
        if (!WagyumonClientNetwork.send(SampleRequest(sequence, "dex", received.size.toString(), json = ids))) {
            status = "서버에서 샘플을 불러올 수 없습니다."
            deadline = 0L
        }
    }

    fun receive(page: DexSamplePage) {
        if (page.sequence != sequence || deadline == 0L) return
        val rows = PokemonSamples.gson.fromJson(page.json, Array<DexSample>::class.java)
        received.addAll(rows)
        if (!page.last && rows.isNotEmpty() && received.size < PokemonSampleStore.MAX_SAMPLES) {
            request()
            return
        }
        deadline = 0L
        val grouped = received.groupBy { it.species to it.form.lowercase() }
        sections = targets.mapNotNull { target ->
            val entries = grouped[target.species to target.form] ?: return@mapNotNull null
            Section(target, entries.map(::Card))
        }
        status = "현재 폼과 진화체에 등록된 샘플이 없습니다."
    }

    fun draw(g: GuiGraphics, font: Font, x: Int, start: Int, width: Int, top: Int, bottom: Int, accent: Int,
             clicks: MutableList<Pair<IntArray, () -> Unit>>): Int {
        if (sections.isEmpty()) {
            if (deadline != 0L && System.nanoTime() > deadline) status = "응답이 늦습니다. 샘플 탭을 다시 눌러 주세요."
            val lines = font.split(Component.literal(status), width)
            lines.forEachIndexed { i, text -> g.drawString(font, text, x, start + i * 11, LightTheme.TEXT_DIM, false) }
            return lines.size * 11
        }
        var y = start
        for (section in sections) {
            val t = section.target
            val left = x + minOf(t.depth, 3) * 7
            val right = x + width
            val header = section.header ?: run {
                val title = if (t.parent == null) t.name else "${t.parent} → ${t.name}"
                font.split(DexDraw.bold("$title · ${section.cards.size}개"), right - left - 7).also { section.header = it }
            }
            if (y < bottom && y + header.size * 11 >= top) {
                g.fill(left, y, left + 2, y + header.size * 11, accent)
                header.forEachIndexed { i, text -> g.drawString(font, text, left + 6, y + 1 + i * 11, LightTheme.TEXT, false) }
            }
            y += header.size * 11 + 4
            for (card in section.cards) {
                if (y < bottom && y + 16 >= top) {
                    g.fill(left, y, right, y + 16, if (card.open) LightTheme.ACCENT_SOFT else LightTheme.PANEL)
                    g.drawString(font, if (card.open) "−" else "+", left + 4, y + 4, LightTheme.ACCENT_TEXT, false)
                    g.drawString(font, font.plainSubstrByWidth(card.sample.name, right - left - 18),
                        left + 14, y + 4, LightTheme.TEXT, false)
                    clicks += intArrayOf(left, y, right, y + 16) to { card.open = !card.open }
                }
                y += 18
                if (card.open) {
                    val details = card.details ?: DexSampleDetails(font, right - left, card.sample).also { card.details = it }
                    details.draw(g, left, y, top, bottom)
                    y += details.height + 6
                } else {
                    val preview = card.preview ?: run {
                        val sample = card.sample
                        val moves = sample.moves.filter { it.isNotBlank() }.joinToString(" · ") { EditorOptions.moveName(it) }
                        val summary = "Lv.${sample.level} · " + moves.ifEmpty { "등록된 기술 없음" }
                        font.split(Component.literal(summary), right - left - 6).also { card.preview = it }
                    }
                    if (y < bottom && y + preview.size * 11 >= top) {
                        preview.forEachIndexed { i, line ->
                            g.drawString(font, line, left + 3, y + i * 11, LightTheme.TEXT_DIM, false)
                        }
                    }
                    y += preview.size * 11 + 5
                }
            }
            y += 8
        }
        return y - start
    }
}
