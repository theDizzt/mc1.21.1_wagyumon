package com.wagyumon.feature.trainer

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class TrainerPresetStoreTest {
    @TempDir lateinit var dir: Path
    private fun store() = TrainerPresetStore(dir.resolve("trainer_presets")) { trainer ->
        require(trainer["cooldownSeconds"].asInt >= 0) { "invalid cooldown" }
    }
    private fun trainer(cooldown: Int = 300, withId: Boolean = false) = JsonObject().apply {
        if (withId) addProperty("id", "route_01")
        addProperty("name", "관장"); addProperty("cooldownSeconds", cooldown)
    }
    private fun file(id: String = "gym") = dir.resolve("trainer_presets/$id.json")

    @Test fun `create overwrite and delete keep exact backups`() {
        val store = store()
        store.reload()
        val created = store.save("gym", "체육관 관장", trainer(), "")
        val original = Files.readString(file())
        val edited = store.save("gym", "체육관 관장", trainer(cooldown = 600), created.revision)
        assertEquals(original, Files.readString(file().resolveSibling("gym.json.bak")))
        val reopened = store()
        assertTrue(reopened.reload().isEmpty())
        assertEquals(600, reopened.list().single().trainer["cooldownSeconds"].asInt)
        assertEquals(edited.revision, reopened.list().single().revision)
        val beforeDelete = Files.readString(file())
        reopened.delete("gym", edited.revision)
        assertFalse(Files.exists(file()))
        assertEquals(beforeDelete, Files.readString(file().resolveSibling("gym.json.bak")))
    }

    @Test fun `trainer id is stripped so a preset never carries its source trainer ID`() {
        val entry = store().save("gym", "체육관 관장", trainer(withId = true), "")
        assertFalse(entry.trainer.has("id"))
        assertFalse(Files.readString(file()).contains("route_01"))
    }

    @Test fun `create only refuses an existing ID and stale revisions touch nothing`() {
        val store = store()
        val entry = store.save("gym", "체육관 관장", trainer(), "")
        assertThrows(IllegalArgumentException::class.java) { store.save("gym", "다른 이름", trainer(), "") }
        val external = Files.readString(file()).replace("300", "900")
        Files.writeString(file(), external)
        assertThrows(IllegalArgumentException::class.java) { store.save("gym", "체육관 관장", trainer(cooldown = 1), entry.revision) }
        assertThrows(IllegalArgumentException::class.java) { store.delete("gym", entry.revision) }
        assertEquals(external, Files.readString(file()))
        assertFalse(Files.exists(file().resolveSibling("gym.json.bak")))
    }

    @Test fun `broken files are skipped without hiding valid presets`() {
        val store = store()
        store.save("gym", "체육관 관장", trainer(), "")
        Files.writeString(file("broken"), "{ not json")
        Files.writeString(file("bad"), """{"schemaVersion":1,"id":"bad","name":"x","trainer":{"cooldownSeconds":-1}}""")
        val problems = store.reload()
        assertEquals(2, problems.size)
        assertEquals(listOf("gym"), store.list().map { it.id })
    }

    private fun bundled(id: String, cooldown: Int = 300) =
        """{"schemaVersion":1,"id":"$id","name":"기본 $id","trainer":{"cooldownSeconds":$cooldown}}""".toByteArray()

    @Test fun `defaults install once, respect deletions and never overwrite`() {
        val store = store()
        val (first, problems) = store.installDefaults(mapOf("type_a" to bundled("type_a"), "type_b" to bundled("type_b")))
        assertEquals(listOf("type_a", "type_b"), first)
        assertTrue(problems.isEmpty())
        // Admin edits one preset and deletes the other.
        val edited = store.save("type_a", "내 관장", trainer(cooldown = 999), store.list().first { it.id == "type_a" }.revision)
        store.delete("type_b", store.list().first { it.id == "type_b" }.revision)
        assertTrue(store.installDefaults(mapOf("type_a" to bundled("type_a"), "type_b" to bundled("type_b"))).first.isEmpty())
        assertFalse(Files.exists(file("type_b")))
        // Restore brings back only the missing one; the edited file is untouched.
        assertEquals(listOf("type_b"), store.installDefaults(mapOf("type_a" to bundled("type_a"), "type_b" to bundled("type_b")), restore = true).first)
        assertEquals(edited.revision, store.list().first { it.id == "type_a" }.revision)
    }

    @Test fun `invalid bundled presets are skipped and reported`() {
        val (installed, problems) = store().installDefaults(mapOf("type_bad" to bundled("type_bad", cooldown = -1), "type_ok" to bundled("type_ok")))
        assertEquals(listOf("type_ok"), installed)
        assertEquals(1, problems.size)
        assertFalse(Files.exists(file("type_bad")))
    }

    @Test fun `every bundled type preset matches the preset file format`() {
        val ids = listOf("type_route_trainer", "type_elite_trainer", "type_rival", "type_gym_trainer", "type_gym_leader",
            "type_team_grunt", "type_team_admin", "type_team_boss", "type_elite_four", "type_champion", "type_hidden_boss")
        val defaults = ids.associateWith { id ->
            checkNotNull(javaClass.getResourceAsStream("/data/wagyumon/defaults/trainer_presets/$id.json")) { id }.use { it.readAllBytes() }
        }
        // Schema/ID/name checks only; species and item validation needs a running Cobblemon server.
        val store = TrainerPresetStore(dir.resolve("bundled")) { trainer -> require(trainer.has("name") && trainer.has("party")) }
        val (installed, problems) = store.installDefaults(defaults)
        assertEquals(emptyList<String>(), problems)
        assertEquals(ids.sorted(), installed.sorted())
    }

    @Test fun centerNurseIsRepeatableAndHasAnIncludedSkin() {
        val id = "type_center_nurse"
        val file = "/data/wagyumon/defaults/trainer_presets/$id.json"
        val bytes = checkNotNull(javaClass.getResourceAsStream(file)).use { it.readAllBytes() }
        val store = TrainerPresetStore(dir.resolve("nurse")) { }
        assertEquals(listOf(id), store.installDefaults(mapOf(id to bytes)).first)
        val trainer = store.list().single().trainer
        assertTrue(trainer["talkOnly"].asBoolean)
        val event = trainer["events"].asJsonArray.single().asJsonObject
        assertEquals("interact", event["trigger"].asString)
        assertFalse(event["once"].asBoolean)
        assertEquals(listOf("message", "heal", "message"), event["actions"].asJsonArray.map { it.asJsonObject["type"].asString })
        val skin = trainer["skinFile"].asString
        val image = javax.imageio.ImageIO.read(checkNotNull(javaClass.getResource("/data/wagyumon/defaults/trainer_skins/$skin.png")))
        assertEquals(64, image.width)
        assertEquals(64, image.height)
        assertEquals(255, image.getRGB(21, 55) ushr 24)
    }

    @Test fun `invalid trainer content is rejected before writing`() {
        assertThrows(IllegalArgumentException::class.java) { store().save("gym", "체육관 관장", trainer(cooldown = -5), "") }
        assertFalse(Files.exists(file()))
    }
}
