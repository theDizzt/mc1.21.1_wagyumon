package com.wagyumon.feature.trainer

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TrainerPlacementRulesTest {
    @Test fun `auto id takes the first free number`() {
        assertEquals("npc_0001", TrainerPlacementRules.nextAutoId(emptyList()))
        assertEquals("npc_0002", TrainerPlacementRules.nextAutoId(listOf("npc_0001", "route_01")))
        assertEquals("npc_0002", TrainerPlacementRules.nextAutoId(listOf("npc_0001", "npc_0003")))
    }

    @Test fun `yaw faces the target`() {
        assertEquals(0f, TrainerPlacementRules.yawToward(0.0, 0.0, 0.0, 5.0), 1e-3f)    // south
        assertEquals(90f, TrainerPlacementRules.yawToward(0.0, 0.0, -5.0, 0.0), 1e-3f)  // west
        assertEquals(-90f, TrainerPlacementRules.yawToward(0.0, 0.0, 5.0, 0.0), 1e-3f)  // east
        assertEquals(180f, kotlin.math.abs(TrainerPlacementRules.yawToward(0.0, 0.0, 0.0, -5.0)), 1e-3f) // north
    }

    @Test fun `position needs three finite numbers`() {
        assertEquals(Triple(1.5, 64.0, -3.0), TrainerPlacementRules.parsePosition(" 1.5  64 -3 "))
        assertNull(TrainerPlacementRules.parsePosition("1 2"))
        assertNull(TrainerPlacementRules.parsePosition("1 2 x"))
        assertNull(TrainerPlacementRules.parsePosition("1 NaN 3"))
    }

    @Test fun `model ids get a default namespace and are checked`() {
        assertEquals("cobblemon:pikachu", TrainerAppearance(modelKind = "pokemon", model = "Pikachu").modelId())
        assertEquals("minecraft:villager", TrainerAppearance(modelKind = "mob", model = "villager").modelId())
        assertEquals("mymod:thing", TrainerAppearance(modelKind = "mob", model = "mymod:thing").modelId())
        assertEquals(setOf("shiny", "alolan"), TrainerAppearance(modelAspects = "shiny, Alolan,").aspects())
        TrainerAppearance.checkModel(TrainerAppearance(), "t")
        TrainerAppearance.checkModel(TrainerAppearance(modelKind = "pokemon", model = "pikachu", modelAspects = "shiny"), "t")
        assertThrows(IllegalArgumentException::class.java) { TrainerAppearance.checkModel(TrainerAppearance(modelKind = "pokemon"), "t") }
        assertThrows(IllegalArgumentException::class.java) { TrainerAppearance.checkModel(TrainerAppearance(modelKind = "mob", model = "player"), "t") }
        assertThrows(IllegalArgumentException::class.java) { TrainerAppearance.checkModel(TrainerAppearance(modelKind = "robot", model = "x"), "t") }
    }
}
