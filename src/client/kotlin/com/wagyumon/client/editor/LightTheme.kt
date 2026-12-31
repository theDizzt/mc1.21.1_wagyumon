package com.wagyumon.client.editor

import com.wagyumon.client.pokedex.DexButton
import com.wagyumon.client.pokedex.DexDraw
import com.wagyumon.client.townmap.HudSettings
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics

/**
 * 도감과 같은 밝은 편집기 디자인 (흰 바탕, 파스텔 파랑 강조, 모서리가 살짝 둥근 버튼).
 * 이 표시를 단 화면은 [EditorTheme] 의 어두운 모양 대신 이 모양을 쓴다 (글자 칸도 밝게).
 */
interface LightEditor : ThemedEditor

interface EditorViewport {
    val compactEditor: Boolean get() = true

    companion object {
        const val SCALE = 0.75f
        // Only while drawing the screen. HUD and world rendering keep their own coordinates.
        @JvmStatic var rendering: EditorViewport? = null
        @JvmStatic fun enabled(screen: Any?) = (screen as? EditorViewport)?.compactEditor == true
        @JvmStatic fun size(screen: Any?, pixels: Int) =
            if (enabled(screen)) kotlin.math.ceil(pixels / SCALE).toInt() else pixels
    }
}

interface WidgetEditor : LightEditor, EditorViewport

internal enum class UiAccent(val label: String, rgb: Int, dark: Int) {
    BLUE("파랑", 0x5E9FE3, 0x3A78C4),
    SKY("하늘", 0x43B5ED, 0x096D9E),
    CYAN("청록", 0x1BB9C6, 0x00737B),
    MINT("민트", 0x24B797, 0x00765E),
    GREEN("초록", 0x49AF65, 0x23763D),
    LIME("연두", 0x95BE39, 0x507305),
    YELLOW("노랑", 0xF1C438, 0x886200),
    ORANGE("주황", 0xF89535, 0xA54A00),
    CORAL("산호", 0xF47D65, 0xB3412B),
    RED("빨강", 0xE65660, 0xB5283B),
    PINK("분홍", 0xEE79AC, 0xAD326D),
    MAGENTA("자홍", 0xD05BC1, 0x9C268D),
    PURPLE("보라", 0xA77BE8, 0x753FB3),
    INDIGO("남색", 0x707CE1, 0x464CB6),
    BROWN("갈색", 0xB68B67, 0x815337),
    GRAY("회색", 0x8997A6, 0x485768);

    val main = rgb or 0xFF000000.toInt()
    val text = dark or 0xFF000000.toInt()
    val border = DexDraw.lighten(main, .56f)
    val soft = DexDraw.lighten(main, .78f)
    val pale = DexDraw.lighten(main, .89f)
}

object LightTheme {
    private val palette get() = HudSettings.current.palette
    val ACCENT get() = palette.main
    val ACCENT_SOFT get() = palette.soft
    val ACCENT_PALE get() = palette.pale
    val ACCENT_TEXT get() = palette.text
    val ACCENT_BORDER get() = palette.border
    const val TEXT = 0xFF30343B.toInt()
    const val TEXT_DIM = 0xFF6B7380.toInt()
    const val TEXT_FAINT = 0xFF9AA0A8.toInt()
    const val DIVIDER = 0xFFE3E6EA.toInt()
    const val PANEL = 0xFFF4F6F9.toInt()
    const val TRACK = 0xFFEDEEF1.toInt()
    const val GOOD = 0xFF2E9E5B.toInt()
    const val BAD = 0xFFD04545.toInt()
    /** 성격 보정 ↑ / ↓ */
    const val RAISED = 0xFFE0524A.toInt()
    const val LOWERED = 0xFF3F7FE0.toInt()
    /** 종족값 막대 (도감과 같은 파스텔): HP 빨강, 공격 주황, 방어 노랑, 특공 초록, 특방 파랑, 스피드 보라 */
    val STAT_COLORS = intArrayOf(0xFFF4A1A1.toInt(), 0xFFF8C291.toInt(), 0xFFF6DE8A.toInt(),
        0xFFA8DCA0.toInt(), 0xFF9FC3EE.toInt(), 0xFFC6A8E8.toInt())

    val statNames = listOf("HP", "공격", "방어", "특공", "특방", "스피드")
    private val statLetters = listOf("H", "A", "B", "C", "D", "S")

    fun statColor(label: String): Int? {
        val name = label.substringAfterLast(" · ").trim()
        val index = statNames.indexOf(name).takeIf { it >= 0 } ?: statLetters.indexOf(name)
        return STAT_COLORS.getOrNull(index)
    }

    fun optionColor(type: String?, label: String): Int = statColor(label) ?: when (type) {
        "number", "signOffset" -> 0xFFD8EBFF.toInt()
        "toggle" -> 0xFFCBF3E7.toInt()
        "choice", "species" -> 0xFFE7DEFF.toInt()
        else -> 0xFFFFE6D8.toInt()
    }

    fun statLabel(g: GuiGraphics, name: String, x: Int, y: Int) {
        val color = statColor(name) ?: return
        DexDraw.roundRect(g, x - 2, y - 1, Minecraft.getInstance().font.width(name) + 4, 10, color, 3f)
    }

    private const val FIELD_EDGE = 0xFFD3D7DD.toInt()

    @JvmStatic fun active(): Boolean = Minecraft.getInstance().screen is LightEditor

    val compact get() = EditorViewport.enabled(Minecraft.getInstance().screen)

    fun tile(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, start: Int = -1, end: Int = start) {
        val radius = minOf(7, h / 2, w / 4)
        if (start == end || radius < 1) {
            DexDraw.roundRect(g, x, y, w, h, start, 7f)
            return
        }
        // Keep the cost of a gradient independent of the width of the card.
        DexDraw.roundRect(g, x, y, radius * 2, h, start, radius.toFloat())
        DexDraw.roundRect(g, x + w - radius * 2, y, radius * 2, h, end, radius.toFloat())
        val pose = g.pose()
        pose.pushPose()
        pose.translate((x + radius).toFloat(), (y + h).toFloat(), 0f)
        pose.mulPose(com.mojang.math.Axis.ZN.rotationDegrees(90f))
        g.fillGradient(0, 0, h, w - radius * 2, start, end)
        pose.popPose()
    }
    fun banner(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int) =
        tile(g, x, y, w, h, ACCENT_PALE, 0xFFFFE9DF.toInt())

    fun closeButton(right: Int, top: Int, onPress: () -> Unit) =
        DexButton(right - 16, top, 16, 16, "✕", { DANGER }, onPress = onPress).apply {
            setTooltip(net.minecraft.client.gui.components.Tooltip.create(net.minecraft.network.chat.Component.literal("닫기")))
        }

    /** 도감 스타일 버튼 ([filled] = 고른 것·주요 동작). */
    fun button(x: Int, y: Int, w: Int, h: Int, label: String, filled: Boolean = false, onPress: () -> Unit) =
        DexButton(x, y, w, h, label, { ACCENT }, filled, onPress = onPress)

    /** 흰 바탕 + 위쪽 파스텔 띠 + 오른쪽 아래 옅은 몬스터볼 문양. */
    fun screen(g: GuiGraphics, width: Int, height: Int) {
        if (compact) {
            g.fillGradient(0, 0, width, height, 0xFFF7F9FC.toInt(), 0xFFEDF1F7.toInt())
            return
        }
        g.fill(0, 0, width, height, -1)
        val r = (height * 0.55f).toInt()
        val cx = width - r / 3
        val cy = height - r / 4
        DexDraw.disc(g, cx, cy, r, ACCENT_PALE)
        DexDraw.disc(g, cx, cy, (r * 0.86f).toInt(), -1, clipTop = cy + (r * 0.04f).toInt())
        DexDraw.disc(g, cx, cy, (r * 0.36f).toInt(), ACCENT_PALE)
        DexDraw.disc(g, cx, cy, (r * 0.22f).toInt(), -1)
        g.fill(0, 0, width, 3, ACCENT_SOFT)
    }

    /** 왼쪽 목록 판 + 오른쪽 내용 (몬스터볼 문양은 오른쪽에). */
    fun split(g: GuiGraphics, width: Int, height: Int, splitX: Int) {
        screen(g, width, height)
        if (compact) {
            tile(g, 2, 2, splitX - 4, height - 4)
            return
        }
        g.fill(0, 3, splitX - 1, height, PANEL)
        g.fill(splitX - 1, 3, splitX, height, DIVIDER)
    }

    /** 제목 앞 짧은 강조 막대. */
    fun accentMark(g: GuiGraphics, x: Int, y: Int, h: Int) = g.fill(x, y, x + 2, y + h, ACCENT)

    /** 글자 칸: 흰 바탕 + 옅은 테두리 (입력 중이면 강조색). */
    @JvmStatic fun field(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, focused: Boolean, label: String = "") {
        if (compact) {
            val stat = statColor(label)
            DexDraw.roundRect(g, x, y, w, h, if (focused) ACCENT else stat ?: DIVIDER, 5f)
            DexDraw.roundRect(g, x + 1, y + 1, w - 2, h - 2, if (stat != null) DexDraw.mix(stat, -1, 0.65f) else if (focused) ACCENT_PALE else -1, 4f)
            return
        }
        g.fill(x, y, x + w, y + h, -1)
        g.renderOutline(x, y, w, h, if (focused) ACCENT else FIELD_EDGE)
    }

    // ------------------------------------------------------------ 바닐라 버튼 (밝은 화면의 Button.builder 버튼)

    private const val DANGER = 0xFFE0675C.toInt()
    private val DANGER_LABELS = setOf("닫기", "취소")

    /** 글자 앞 색 코드(§e 등). 편집기들은 고른 탭·항목을 §e 로 표시한다. */
    private fun colorCode(label: String): Char? {
        val i = label.indexOf('§')
        return if (i >= 0 && i + 1 < label.length) label[i + 1].lowercaseChar() else null
    }

    private fun isFilled(label: String) = colorCode(label) == 'e'

    private fun buttonAccent(label: String) = if (net.minecraft.ChatFormatting.stripFormatting(label)?.trim() in DANGER_LABELS) DANGER else ACCENT

    /** 도감 버튼 모양: 테두리 + 안쪽 바탕 (고른 것은 채움). */
    @JvmStatic fun vanillaButton(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, active: Boolean, hovered: Boolean, label: String) {
        val accent = buttonAccent(label)
        val filled = active && isFilled(label)
        val border = when {
            !active -> 0xFFD3D7DD.toInt()
            filled -> DexDraw.mix(accent, 0xFF000000.toInt(), 0.18f)
            else -> accent
        }
        val bg = when {
            !active -> 0xFFF1F2F4.toInt()
            filled -> if (hovered) DexDraw.mix(accent, -1, 0.15f) else accent
            else -> if (hovered) DexDraw.mix(accent, -1, 0.80f) else -1
        }
        val r = if (compact) 6f else DexButton.BUTTON_RADIUS
        DexDraw.roundRect(g, x, y, w, h, if (compact && active && !hovered && !filled) DIVIDER else border, r)
        DexDraw.roundRect(g, x + 1, y + 1, w - 2, h - 2, bg, r - 1f)
    }

    /** 버튼 글자: 색 코드를 지우고 흰 바탕에서 읽히는 색으로 (길면 … 로 자름). */
    @JvmStatic fun vanillaLabel(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, active: Boolean, label: String) {
        val font = Minecraft.getInstance().font
        val plain = net.minecraft.ChatFormatting.stripFormatting(label) ?: label
        val color = when {
            !active -> TEXT_FAINT
            isFilled(label) -> -1
            colorCode(label) == 'c' -> BAD
            colorCode(label) == 'a' -> GOOD
            colorCode(label) == '7' || colorCode(label) == '8' -> TEXT_DIM
            buttonAccent(label) == DANGER -> DANGER
            else -> ACCENT_TEXT
        }
        var shown = plain
        if (font.width(shown) > w - 6) {
            while (shown.isNotEmpty() && font.width("$shown…") > w - 6) shown = shown.dropLast(1)
            shown += "…"
        }
        g.drawString(font, shown, x + (w - font.width(shown)) / 2, y + (h - 8) / 2, color, false)
    }

    // ------------------------------------------------------------ 글자 색 바꾸기 (LightEditorTextMixin)

    /**
     * 밝은 화면에서 옛 방식 색(알파 없는 0xFFFFFF, §e 등)으로 그린 글자를 흰 바탕에서 읽히게 바꾼다.
     * 회색·흰색은 밝을수록 진한 글자색, 노랑(고른 것 표시)은 강조 파랑, 다른 밝은 색은 같은 색조로 어둡게.
     * 이미 어두운 색은 그대로.
     */
    @JvmStatic fun ink(rgb: Int): Int {
        val r = (rgb shr 16) and 255; val gr = (rgb shr 8) and 255; val b = rgb and 255
        val lum = (0.299f * r + 0.587f * gr + 0.114f * b) / 255f
        if (lum < 0.55f) return rgb and 0xFFFFFF
        val max = maxOf(r, gr, b); val min = minOf(r, gr, b)
        if (r > 0xD8 && gr > 0xC8 && b < 0xA0 && gr >= r - 0x30) return ACCENT_TEXT and 0xFFFFFF // 노랑
        if (max == 0 || (max - min) / max.toFloat() < 0.2f)
            return DexDraw.mix(TEXT_FAINT, TEXT, ((lum - 0.55f) / 0.4f).coerceIn(0f, 1f)) and 0xFFFFFF
        val f = 0.42f / lum
        fun ch(c: Int) = (c * f).toInt().coerceIn(0, 255)
        return (ch(r) shl 16) or (ch(gr) shl 8) or ch(b)
    }

    /** 알파 없이 준 색(옛 방식)만 바꾼다. 0xFF 알파를 붙인 색은 일부러 고른 색이라 그대로 둔다 (채운 버튼의 흰 글자 등). */
    @JvmStatic fun inkBase(color: Int): Int = if ((color and 0xFC000000.toInt()) == 0) ink(color) else color

    @JvmStatic fun inkStyle(style: net.minecraft.network.chat.Style): net.minecraft.network.chat.Style {
        val c = style.color ?: return style
        val mapped = ink(c.value)
        return if (mapped == c.value) style else style.withColor(mapped)
    }

    // ------------------------------------------------------------ 목록 (LightEditorListMixin)

    private fun listSpan(list: net.minecraft.client.gui.components.AbstractSelectionList<*>) =
        (list.getRowLeft() - 4) to (list.getRowLeft() + list.getRowWidth() + 4)

    @JvmStatic fun listBackground(g: GuiGraphics, list: net.minecraft.client.gui.components.AbstractSelectionList<*>) {
        val (l, r) = listSpan(list)
        g.fill(l, list.getY(), r, list.getBottom(), 0xC8F4F6F9.toInt())
    }

    @JvmStatic fun listSeparators(g: GuiGraphics, list: net.minecraft.client.gui.components.AbstractSelectionList<*>) {
        val (l, r) = listSpan(list)
        g.fill(l, list.getY(), r, list.getY() + 1, DIVIDER)
        g.fill(l, list.getBottom() - 1, r, list.getBottom(), DIVIDER)
    }

    @JvmStatic fun listSelection(g: GuiGraphics, list: net.minecraft.client.gui.components.AbstractSelectionList<*>, top: Int, width: Int, height: Int) {
        val left = list.getX() + (list.getWidth() - width) / 2
        if (compact) {
            tile(g, left, top - 2, width, height + 4, ACCENT_SOFT, ACCENT_PALE)
            return
        }
        g.fill(left, top - 2, left + width, top + height + 2, ACCENT_SOFT)
        g.fill(left, top - 2, left + 2, top + height + 2, ACCENT)
    }

    /** 스크롤 막대 */
    fun scrollBar(g: GuiGraphics, x: Int, top: Int, bottom: Int, thumbY: Int, thumbH: Int) {
        g.fill(x, top, x + 3, bottom, TRACK)
        g.fill(x, thumbY, x + 3, thumbY + thumbH, ACCENT)
    }
}
