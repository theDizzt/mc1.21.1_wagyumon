package com.wagyumon.feature.signboard

import net.minecraft.nbt.CompoundTag
import java.util.UUID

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
    }

    fun read(id: String, text: String, style: CompoundTag) = SignBoardLibrary.Spec(
        id = id, text = text.take(256), font = style.getString("Font").take(256),
        image = style.getString("Image").take(256), color = style.getString("Color").take(7),
        keyColor = style.getString("KeyColor").take(7), boardColor = style.getString("BoardColor").take(7),
        board = style.getBoolean("Board"), vertical = style.getBoolean("Vertical"),
        emissive = style.getBoolean("Emissive"), width = style.getFloat("Width"),
        height = style.getFloat("Height"), depth = style.getFloat("Depth"))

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
