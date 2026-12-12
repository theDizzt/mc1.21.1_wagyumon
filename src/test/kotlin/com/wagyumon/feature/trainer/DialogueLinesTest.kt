package com.wagyumon.feature.trainer

import com.wagyumon.core.data.DialogueRecord
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DialogueLinesTest {
    @Test fun `plain lines and placeholders stay text`() {
        assertEquals(DialogueLine("안녕!"), DialogueLines.parse("안녕!"))
        assertEquals("{player}, 반가워", DialogueLines.parse("{player}, 반가워").text)
        assertNull(DialogueLines.problem("{player}, 반가워"))
    }

    @Test fun `header sets speaker and portrait`() {
        val line = DialogueLines.parse("{speaker=player, face=smile, side=right, anim=win} 좋아!")
        assertEquals("좋아!", line.text)
        assertEquals("player", line.speaker)
        assertEquals("smile", line.face)
        assertEquals("right", line.side)
        assertEquals("win", line.anim)
        assertEquals("npc", DialogueLines.parse("{speaker=nobody} x").speaker)
    }

    @Test fun `bad headers are reported`() {
        assertNull(DialogueLines.problem("{speaker=narrator} 조용한 밤이었다."))
        assertNotNull(DialogueLines.problem("{color=red} x"))
        assertNotNull(DialogueLines.problem("{side=up} x"))
        assertNotNull(DialogueLines.problem("{anim=dance} x"))
        assertNotNull(DialogueLines.problem("{face=Smile!} x"))
    }

    @Test fun `log refreshes repeats and drops the oldest`() {
        val log = mutableListOf<DialogueRecord>()
        DialogueLogRules.record(log, "a", "A", listOf("hi"), listOf("q1"), 1)
        DialogueLogRules.record(log, "b", "B", listOf("yo"), emptyList(), 2)
        DialogueLogRules.record(log, "a", "A", listOf("hi"), listOf("q2"), 3)
        assertEquals(listOf("b", "a"), log.map { it.trainer })
        assertEquals(2, log.last().count)
        assertEquals(3L, log.last().last)
        assertEquals(1L, log.last().first)
        assertEquals(listOf("q1", "q2"), log.last().quests)
        repeat(DialogueLogRules.MAX_RECORDS + 5) { DialogueLogRules.record(log, "n", "N", listOf("line $it"), emptyList(), 10L + it) }
        assertEquals(DialogueLogRules.MAX_RECORDS, log.size)
        assertEquals("line 5", log.first().lines.single())
    }
}
