package com.wagyumon

import com.wagyumon.compat.cobblemon.CaptureRecord
import com.wagyumon.feature.editor.*
import io.netty.buffer.Unpooled
import net.minecraft.core.RegistryAccess
import net.minecraft.network.RegistryFriendlyByteBuf
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class EditorExtraPayloadTest {
    private val target = UUID.randomUUID()
    private val id = UUID.randomUUID()
    private val spec = PokemonSpec("cobblemon:pikachu", "Normal", 20, List(6) { 31 }, List(6) { 0 },
        "jolly", "", "static", listOf("tackle", "", "", ""), false, "MALE", "별", "poke_ball", "", 50, "electric", "")

    @Test fun roundTripsOwnedFieldsAndOnlyChangedValues() {
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY)
        try {
            val capture = CaptureRecord(id, "2026-12-20", "모란교", "19:42")
            val detail = EditorDetailPayload(target, id, spec,
                SpecOptions(listOf("Normal"), emptyList(), emptyList(), emptyList(), emptyList()), "", true, capture,
                listOf(ExtraField("모드", "feature:alpha", "알파", "false", choices = listOf("false", "true")),
                    ExtraField("상태", "hp", "현재 HP", "12", "0~50")))
            EditorDetailPayload.CODEC.encode(buf, detail)
            assertEquals(detail, EditorDetailPayload.CODEC.decode(buf))
            for (edit in listOf(EditorApplyPayload(target, id, spec),
                EditorApplyPayload(target, id, spec, capture, mapOf("feature:alpha" to "true", "status" to "")))) {
                EditorApplyPayload.CODEC.encode(buf, edit)
                assertEquals(edit, EditorApplyPayload.CODEC.decode(buf))
            }
            assertFalse(buf.isReadable)
        } finally {
            buf.release()
        }
    }
}
