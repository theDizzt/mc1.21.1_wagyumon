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

    @Test fun `invalid trainer content is rejected before writing`() {
        assertThrows(IllegalArgumentException::class.java) { store().save("gym", "체육관 관장", trainer(cooldown = -5), "") }
        assertFalse(Files.exists(file()))
    }
}
