package com.wagyumon.feature.signboard

import net.minecraft.nbt.CompoundTag
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SignBoardDataTest {
    @Test fun individualSizesFollowCodePointsAndSurviveSaving() {
        val row = SignLineStyle(size = 120).resizeRange(1..2, 175)
        assertEquals(listOf(100, 175, 175), row.charSizes)
        val shifted = row.retext("가🌸나", "앞가🌸나")
        assertEquals(listOf(100, 100, 175, 175), shifted.charSizes)
        assertEquals(row, shifted.retext("앞가🌸나", "가🌸나"))
        assertEquals(listOf(row), SignBoardData.decode(SignBoardData.encode(listOf(row))))
        assertEquals(SignLineStyle(size = 120), row.resizeRange(1..2, 100))
        assertTrue(SignBoardData.decode("""[{"size":120}]""").single().charSizes.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { row.resizeRange(0..0, 301).validate() }
    }

    @Test fun lineStylesKeepRowPositionsAndDoNotStoreWords() {
        val original = SignBoardLibrary.Spec(text = "\n꽃집")
        val rows = listOf(SignLineStyle(), SignLineStyle(size = 150, color = "#FFFF00", bold = true))
        val styled = original.copy(lineStyles = rows)
        val tag = SignBoardData.style(styled)
        assertFalse(tag.contains("Text"))
        assertEquals(styled, SignBoardData.read(styled.id, styled.text, tag))
        assertNotEquals(SignBoardData.visualKey(original, "auto"), SignBoardData.visualKey(styled, "auto"))
        assertThrows(IllegalArgumentException::class.java) { SignBoardData.decode("""[{"size":301}]""") }
        assertThrows(IllegalArgumentException::class.java) { SignBoardData.decode(SignBoardData.encode(List(33) { rows.last() })) }
    }

    @Test fun pickCopiesStyleAndIndependentWords() {
        val spec = SignBoardLibrary.Spec(text = "모란\n상점", color = "#123456", width = 3f, vertical = false)
        val source = CompoundTag().apply {
            put("Style", SignBoardData.style(spec))
            putString("Text", spec.text)
            putString("Orientation", "horizontal")
            putInt("BoardColor", 123)
        }
        val item = source.copy()
        SignBoardData.pick(item)
        assertEquals(spec.text, item.getString("Text"))
        assertEquals("horizontal", item.getString("Orientation"))
        assertEquals(123, item.getInt("BoardColor"))
        val copy = SignBoardData.read(spec.id, item.getString("Text"), item.getCompound("Style"))
        assertEquals(spec, copy)
        copy.text = "꽃집"
        assertEquals(spec.text, item.getString("Text"))
        assertEquals(spec, SignBoardData.read(spec.id, source.getString("Text"), source.getCompound("Style")))
        assertNotEquals(SignBoardData.visualKey(spec, "auto"), SignBoardData.visualKey(copy, "auto"))
        assertNotEquals(SignBoardData.visualKey(copy, "auto"), SignBoardData.visualKey(copy, "vertical"))
    }

    @Test fun legacyCatalogStyleBecomesIndependent() {
        val spec = SignBoardLibrary.Spec(image = "logo.png", board = false, emissive = false)
        val tag = CompoundTag().apply { put("Template", SignBoardData.template(spec)) }
        SignBoardData.pick(tag)
        assertFalse(tag.contains("Template"))
        assertFalse(tag.getCompound("Style").contains("Text"))
        val copy = SignBoardData.read(spec.id, tag.getString("Text"), tag.getCompound("Style"))
        assertEquals(spec, copy)
        spec.text = "변경된 공용 문구"
        assertNotEquals(spec.text, copy.text)
    }

    @Test fun blankLocalTextStaysBlank() {
        val tag = CompoundTag().apply {
            put("Style", SignBoardData.style(SignBoardLibrary.Spec()))
            putString("Text", "")
        }
        SignBoardData.pick(tag)
        assertTrue(tag.contains("Text"))
        assertEquals("", tag.getString("Text"))
    }
}
