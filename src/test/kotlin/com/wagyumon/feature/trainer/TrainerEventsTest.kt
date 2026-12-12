package com.wagyumon.feature.trainer

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TrainerEventsTest {
    private class Facts(
        val badgeSet: Set<String> = emptySet(),
        val wins: Map<String, Long> = emptyMap(),
        val flags: Map<String, String> = emptyMap(),
        val inventory: Map<String, Int> = emptyMap(),
        val balance: Long = 0,
        val trainerLevel: Int = 1,
    ) : NpcFacts {
        override fun money() = balance
        override fun level() = trainerLevel
        override fun badges() = badgeSet
        override fun trainerWins(id: String) = wins[id] ?: 0L
        override fun flag(key: String) = flags[key]
        override fun items(id: String) = inventory[id] ?: 0
    }

    @Test fun `badge and badge count`() {
        val f = Facts(badgeSet = setOf("gym_01", "gym_02"))
        assertTrue(TrainerEvents.test(NpcCondition("badge", "gym_01"), f))
        assertFalse(TrainerEvents.test(NpcCondition("badge", "gym_03"), f))
        assertTrue(TrainerEvents.test(NpcCondition("badge", "gym_03", negate = true), f))
        assertTrue(TrainerEvents.test(NpcCondition("badge_count", count = 2), f))
        assertFalse(TrainerEvents.test(NpcCondition("badge_count", count = 3), f))
    }

    @Test fun `trainer wins and items`() {
        val f = Facts(wins = mapOf("rival" to 2L), inventory = mapOf("minecraft:apple" to 3))
        assertTrue(TrainerEvents.test(NpcCondition("trainer", "rival", count = 2), f))
        assertFalse(TrainerEvents.test(NpcCondition("trainer", "rival", count = 3), f))
        assertTrue(TrainerEvents.test(NpcCondition("trainer", "rival", count = 0), f)) // 0 is treated as 1 win
        assertFalse(TrainerEvents.test(NpcCondition("trainer", "boss"), f))
        assertTrue(TrainerEvents.test(NpcCondition("item", "minecraft:apple", count = 3), f))
        assertFalse(TrainerEvents.test(NpcCondition("item", "minecraft:apple", count = 4), f))
    }

    @Test fun `flag set, value and false`() {
        val f = Facts(flags = mapOf("story" to "2", "off" to "false"))
        assertTrue(TrainerEvents.test(NpcCondition("flag", "story"), f))
        assertTrue(TrainerEvents.test(NpcCondition("flag", "story", value = "2"), f))
        assertFalse(TrainerEvents.test(NpcCondition("flag", "story", value = "3"), f))
        assertFalse(TrainerEvents.test(NpcCondition("flag", "off"), f))
        assertFalse(TrainerEvents.test(NpcCondition("flag", "missing"), f))
        assertTrue(TrainerEvents.test(NpcCondition("flag", "missing", negate = true), f))
    }

    @Test fun `unmet lists failing conditions`() {
        val conditions = listOf(NpcCondition("badge", "gym_01"), NpcCondition("flag", "story"))
        assertEquals(listOf(conditions[1]), TrainerEvents.unmet(conditions, Facts(badgeSet = setOf("gym_01"))))
        assertTrue(TrainerEvents.unmet(emptyList(), Facts()).isEmpty())
    }

    @Test fun `flag actions set, default true and clear`() {
        val flags = mutableMapOf<String, String>()
        TrainerEvents.applyFlag(flags, NpcAction("flag", "story", "2"))
        assertEquals("2", flags["custom.story"])
        TrainerEvents.applyFlag(flags, NpcAction("flag", "met"))
        assertEquals("true", flags["custom.met"])
        TrainerEvents.applyFlag(flags, NpcAction("flag", "story", "-"))
        assertNull(flags["custom.story"])
    }

    @Test fun `validation rejects bad entries`() {
        val items = { id: String -> id == "minecraft:apple" }
        TrainerEvents.validateEvents("t", listOf(NpcEvent("win", true, mutableListOf(NpcCondition("item", "minecraft:apple")),
            mutableListOf(NpcAction("message", value = "안녕"), NpcAction("heal")))), items)
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("nope")), items) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("flag", "Bad Key")), items) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("item", "minecraft:stone")), items) }
        assertThrows(IllegalArgumentException::class.java) {
            TrainerEvents.validateEvents("t", listOf(NpcEvent("talk")), items)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TrainerEvents.validateEvents("t", listOf(NpcEvent(actions = mutableListOf(NpcAction("message")))), items)
        }
    }

    @Test fun `first matching variant wins`() {
        val gym = TrainerVariant(mutableListOf(NpcCondition("badge_count", count = 3)), winMessage = "강하군요")
        val any = TrainerVariant(winMessage = "기본 분기")
        assertSame(gym, TrainerEvents.variant(listOf(gym, any), Facts(badgeSet = setOf("a", "b", "c"))))
        assertSame(any, TrainerEvents.variant(listOf(gym, any), Facts(badgeSet = setOf("a"))))
        assertNull(TrainerEvents.variant(listOf(gym), Facts()))
    }

    @Test fun `variant validation`() {
        val items = { id: String -> id == "minecraft:apple" }
        TrainerEvents.validateVariants("t", listOf(TrainerVariant(rewards = mutableListOf(TrainerReward("minecraft:apple", 2)))), items)
        assertThrows(IllegalArgumentException::class.java) {
            TrainerEvents.validateVariants("t", listOf(TrainerVariant(rewards = mutableListOf(TrainerReward("minecraft:stone", 1)))), items)
        }
        assertThrows(IllegalArgumentException::class.java) {
            TrainerEvents.validateVariants("t", listOf(TrainerVariant(rewardCommands = mutableListOf(" "))), items)
        }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateVariants("t", List(9) { TrainerVariant() }, items) }
    }

    @Test fun `money condition and action validation`() {
        assertTrue(TrainerEvents.test(NpcCondition("money", count = 500), Facts(balance = 500)))
        assertFalse(TrainerEvents.test(NpcCondition("money", count = 501), Facts(balance = 500)))
        TrainerEvents.validateConditions("t", listOf(NpcCondition("money", count = 50_000)), { false })
        val ok = { _: String -> true }
        TrainerEvents.validateEvents("t", listOf(NpcEvent(actions = mutableListOf(NpcAction("money", count = -300)))), ok)
        assertThrows(IllegalArgumentException::class.java) {
            TrainerEvents.validateEvents("t", listOf(NpcEvent(actions = mutableListOf(NpcAction("money", count = 0)))), ok)
        }
    }

    @Test fun `level condition`() {
        assertTrue(TrainerEvents.test(NpcCondition("level", count = 10), Facts(trainerLevel = 10)))
        assertFalse(TrainerEvents.test(NpcCondition("level", count = 11), Facts(trainerLevel = 10)))
        assertTrue(TrainerEvents.test(NpcCondition("level", count = 11, negate = true), Facts(trainerLevel = 10)))
        assertEquals("트레이너 레벨 10 이상", TrainerEvents.describe(NpcCondition("level", count = 10)))
        TrainerEvents.validateConditions("t", listOf(NpcCondition("level", count = 100)), { false })
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("level", count = 0)), { false }) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("level", count = 101)), { false }) }
    }

    @Test fun `quest condition`() {
        val f = object : NpcFacts {
            override fun badges() = emptySet<String>()
            override fun trainerWins(id: String) = 0L
            override fun flag(key: String): String? = null
            override fun items(id: String) = 0
            override fun quest(id: String, state: String) = id == "intro" && state == "done"
        }
        assertTrue(TrainerEvents.test(NpcCondition("quest", "intro"), f)) // empty value = done
        assertFalse(TrainerEvents.test(NpcCondition("quest", "intro", "active"), f))
        assertTrue(TrainerEvents.test(NpcCondition("quest", "intro", "active", negate = true), f))
        TrainerEvents.validateConditions("t", listOf(NpcCondition("quest", "intro", "ready")), { false })
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("quest", "intro", "bogus")), { false }) }
        TrainerEvents.validateEvents("t", listOf(NpcEvent(actions = mutableListOf(NpcAction("quest_start", "intro")))), { true })
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", listOf(NpcEvent(actions = mutableListOf(NpcAction("quest_complete", "")))), { true }) }
    }

    @Test fun `pokemon and story conditions`() {
        val f = object : NpcFacts {
            override fun badges() = emptySet<String>()
            override fun trainerWins(id: String) = 0L
            override fun flag(key: String): String? = null
            override fun items(id: String) = 0
            override fun pokemon(properties: String, partyOnly: Boolean) = if (properties == "pikachu") (if (partyOnly) 1 else 3) else 0
            override fun story() = 4
        }
        assertTrue(TrainerEvents.test(NpcCondition("pokemon", "", "pikachu", 3), f))
        assertFalse(TrainerEvents.test(NpcCondition("pokemon", "party", "pikachu", 2), f))
        assertTrue(TrainerEvents.test(NpcCondition("pokemon", "party", "pikachu", 0), f)) // count 0 still needs one
        assertFalse(TrainerEvents.test(NpcCondition("pokemon", "", "eevee"), f))
        assertTrue(TrainerEvents.test(NpcCondition("story", count = 4), f))
        assertFalse(TrainerEvents.test(NpcCondition("story", count = 5), f))
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("pokemon", "pc", "pikachu")), { false }) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateConditions("t", listOf(NpcCondition("story", count = 10001)), { false }) }
    }

    @Test fun `new actions and triggers`() {
        fun event(vararg actions: NpcAction, trigger: String = "interact") = listOf(NpcEvent(trigger, actions = actions.toMutableList()))
        TrainerEvents.validateEvents("t", event(NpcAction("teach_move", "thunderbolt", count = 0), NpcAction("trade", "pikachu", "raichu level=20"),
            NpcAction("pokemon", value = "eevee level=5"), NpcAction("story", count = 3), NpcAction("hall_of_fame")), { true })
        for (trigger in listOf("detect", "battle_start", "dialogue_end")) TrainerEvents.validateEvents("t", event(NpcAction("heal"), trigger = trigger), { true })
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", event(NpcAction("teach_move", "Thunder Bolt")), { true }) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", event(NpcAction("teach_move", "tackle", "some")), { true }) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", event(NpcAction("teach_move", "tackle")), { true }, moveExists = { false }) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", event(NpcAction("pokemon")), { true }) }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", event(NpcAction("trade", "pikachu")), { true }) }
        assertThrows(IllegalArgumentException::class.java) { // the server-side Pokémon check rejects it
            TrainerEvents.validateEvents("t", event(NpcAction("pokemon", value = "notamon")), { true }, pokemonCheck = { _, _ -> throw IllegalArgumentException("x") })
        }
        assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", event(NpcAction("heal"), trigger = "draw"), { true }) }
    }

    @Test fun `choice action and choice trigger`() {
        fun choice(id: String = "answer", question: String = "같이 갈래?", options: List<String>) =
            NpcAction("choice", id, question, options = options.toMutableList())
        val ask = NpcEvent(actions = mutableListOf(choice(options = listOf("응", "아니"))))
        val yes = NpcEvent("choice", conditions = mutableListOf(NpcCondition("flag", "answer", "1")), actions = mutableListOf(NpcAction("message", value = "좋아!")))
        TrainerEvents.validateEvents("t", listOf(ask, yes), { true })
        // 2~4 options, each 1~48 characters; a key and a question are required.
        for (bad in listOf(choice(options = listOf("응")), choice(options = listOf("1", "2", "3", "4", "5")), choice(options = listOf("응", " ")),
                choice(options = listOf("응", "x".repeat(49))), choice(id = "Bad Key", options = listOf("응", "아니")), choice(question = "", options = listOf("응", "아니")))) {
            assertThrows(IllegalArgumentException::class.java) { TrainerEvents.validateEvents("t", listOf(NpcEvent(actions = mutableListOf(bad))), { true }) }
        }
        // A "choice" event must say which answer it handles.
        assertThrows(IllegalArgumentException::class.java) {
            TrainerEvents.validateEvents("t", listOf(NpcEvent("choice", actions = mutableListOf(NpcAction("heal")))), { true })
        }
        assertTrue(TrainerEvents.answersChoice(yes, "answer"))
        assertFalse(TrainerEvents.answersChoice(yes, "other"))
        assertFalse(TrainerEvents.answersChoice(ask, "answer"))
        assertEquals("1", TrainerEvents.choiceValue(0))
        assertEquals("4", TrainerEvents.choiceValue(3))
    }
}
