package com.wagyumon.feature.signboard

import net.minecraft.nbt.CompoundTag
import java.util.UUID

/** Out-of-range or missing rows inherit the sign defaults. No text is stored in a style. */
data class SignLineStyle(
    val size: Int = 100, val font: String = "", val color: String = "",
    val align: String = "center", val bold: Boolean = false, val italic: Boolean = false,
    val underline: Boolean = false,
    val charSizes: List<Int> = emptyList(),
) {
    fun charSize(index: Int) = charSizes.getOrNull(index) ?: 100

    fun resizeRange(range: IntRange, percent: Int): SignLineStyle {
        val sizes = List(maxOf(charSizes.size, range.last + 1)) { if (it in range) percent else charSize(it) }
        return copy(charSizes = sizes.dropLastWhile { it == 100 })
    }

    // Keep unchanged text on both sides of an insertion/deletion attached to its sizes.
    fun retext(before: String, after: String): SignLineStyle {
        if (charSizes.isEmpty() || before == after) return this
        val a = before.codePoints().toArray()
        val b = after.codePoints().toArray()
        val common = minOf(a.size, b.size)
        var start = 0
        while (start < common && a[start] == b[start]) start++
        var tail = 0
        while (tail < common - start && a[a.lastIndex - tail] == b[b.lastIndex - tail]) tail++
        return copy(charSizes = List(b.size) {
            when {
                it >= b.size - tail -> charSize(it + a.size - b.size)
                it < a.size - tail -> charSize(it)
                else -> 100
            }
        }.dropLastWhile { it == 100 })
    }

    fun validate() {
        require(charSizes.size <= 256 && charSizes.all { it in 25..300 }) { "글자별 크기는 25~300%입니다." }
        require(size in 25..300) { "글자 크기는 25~300%입니다." }
        require(align in listOf("left", "center", "right")) { "줄 정렬을 확인하세요." }
        require(color.isEmpty() || color.matches(Regex("#[a-fA-F0-9]{6}"))) { "색상은 #RRGGBB 형식입니다." }
        require(font.length <= 256) { "폰트 이름이 너무 깁니다." }
    }
}

/** Each placed sign owns its text separately from its style and the shared catalog. */
object SignBoardData {
    fun style(s: SignBoardLibrary.Spec) = CompoundTag().apply {
        putString("Font", s.font)
        putString("Image", s.image)
        putString("Color", s.color)
        putString("KeyColor", s.keyColor)
        putString("BoardColor", s.boardColor)
        putBoolean("Board", s.board)
        putBoolean("Vertical", s.vertical)
        putBoolean("Emissive", s.emissive)
        putFloat("Width", s.width)
        putFloat("Height", s.height)
        putFloat("Depth", s.depth)
        if (s.lineStyles.isNotEmpty()) putString("LineStyles", encode(s.lineStyles))
    }

    private val gson = com.google.gson.Gson()
    fun encode(lines: List<SignLineStyle>) = gson.toJson(lines.dropLastWhile { it == SignLineStyle() })
    fun decode(raw: String): List<SignLineStyle> {
        if (raw.isBlank()) return emptyList()
        val rows = gson.fromJson(raw, Array<SignLineStyle>::class.java).toList()
        require(rows.size <= 32) { "서식은 최대 32줄입니다." }
        rows.forEach { it.validate() }
        return rows.dropLastWhile { it == SignLineStyle() }
    }

    fun read(id: String, text: String, style: CompoundTag) = SignBoardLibrary.Spec(
        id = id, text = text.take(256), font = style.getString("Font").take(256),
        image = style.getString("Image").take(256), color = style.getString("Color").take(7),
        keyColor = style.getString("KeyColor").take(7), boardColor = style.getString("BoardColor").take(7),
        board = style.getBoolean("Board"), vertical = style.getBoolean("Vertical"),
        emissive = style.getBoolean("Emissive"), width = style.getFloat("Width"),
        height = style.getFloat("Height"), depth = style.getFloat("Depth"),
        lineStyles = runCatching { decode(style.getString("LineStyles")) }.getOrDefault(emptyList()))

    fun template(s: SignBoardLibrary.Spec) = style(s).apply { putString("Text", s.text) }

    @JvmStatic fun pick(tag: CompoundTag) {
        if (!tag.contains("Style") && tag.contains("Template")) {
            val style = tag.getCompound("Template").copy()
            if (!tag.contains("Text")) tag.putString("Text", style.getString("Text"))
            style.remove("Text")
            tag.put("Style", style)
        }
        tag.remove("Template")
    }

    fun visualKey(s: SignBoardLibrary.Spec, orientation: String): String =
        "@" + UUID.nameUUIDFromBytes(("$orientation\n${style(s)}\n${s.text}").toByteArray())
}
