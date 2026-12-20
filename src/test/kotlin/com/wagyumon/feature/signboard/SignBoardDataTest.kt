package com.wagyumon.feature.signboard

import net.minecraft.nbt.CompoundTag
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SignBoardDataTest {
    @Test fun pickKeepsStyleButNotWords() {
        val spec = SignBoardLibrary.Spec(text = "모란\n상점", color = "#123456", width = 3f, vertical = false)
        val source = CompoundTag().apply {
            put("Style", SignBoardData.style(spec))
            putString("Text", spec.text)
            putString("Orientation", "horizontal")
            putInt("BoardColor", 123)
        }
        val item = source.copy()
        SignBoardData.pick(item)
        assertFalse(item.contains("Text"))
        assertEquals("horizontal", item.getString("Orientation"))
        assertEquals(123, item.getInt("BoardColor"))
        val copy = SignBoardData.read(spec.id, item.getString("Text"), item.getCompound("Style"))
        assertEquals(spec.copy(text = ""), copy)
        copy.text = "꽃집"
        assertEquals(spec, SignBoardData.read(spec.id, source.getString("Text"), source.getCompound("Style")))
        assertNotEquals(SignBoardData.visualKey(spec, "auto"), SignBoardData.visualKey(copy, "auto"))
        assertNotEquals(SignBoardData.visualKey(copy, "auto"), SignBoardData.visualKey(copy, "vertical"))
    }

    @Test fun legacyCatalogStyleBecomesIndependent() {
        val spec = SignBoardLibrary.Spec(image = "logo.png", board = false, emissive = false)
        val tag = CompoundTag().apply { put("Template", SignBoardData.style(spec)) }
        SignBoardData.pick(tag)
        assertFalse(tag.contains("Template"))
        assertEquals(spec.copy(text = ""), SignBoardData.read(spec.id, "", tag.getCompound("Style")))
    }
}
