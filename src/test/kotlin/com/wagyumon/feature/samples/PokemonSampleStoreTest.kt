package com.wagyumon.feature.samples

import com.google.gson.JsonObject
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class PokemonSampleStoreTest {
    @TempDir lateinit var dir: Path
    private fun store() = PokemonSampleStore(dir.resolve("pokemon_samples")) { spec ->
        require(spec["level"].asInt in 1..100) { "invalid level" }
    }
    private fun sample(id: String = "pikachu", name: String = "피카츄 샘플", level: Int = 5) = JsonObject().apply {
        addProperty("schemaVersion", 1); addProperty("id", id); addProperty("name", name)
        add("spec", JsonObject().apply { addProperty("level", level) })
    }
    private fun file(id: String = "pikachu") = dir.resolve("pokemon_samples/$id.json")

    @Test fun `create edit restart and delete preserve exact backups`() {
        val store = store()
        store.reload()
        val created = store.save(sample(), "")
        val original = Files.readString(file())
        val edited = store.save(sample(level = 50), created.revision)
        assertEquals(original, Files.readString(file().resolveSibling("pikachu.json.bak")))
        val reopened = store()
        reopened.reload()
        assertEquals(50, reopened.get("pikachu").document.getAsJsonObject("spec")["level"].asInt)
        assertEquals(edited.revision, reopened.get("pikachu").revision)
        val beforeDelete = Files.readString(file())
        reopened.delete("pikachu", edited.revision)
        assertFalse(Files.exists(file()))
        assertEquals(beforeDelete, Files.readString(file().resolveSibling("pikachu.json.bak")))
        reopened.reload()
        assertTrue(reopened.list().isEmpty())
    }

    @Test fun `external edits reject stale save and delete without touching disk`() {
        val store = store()
        val entry = store.save(sample(), "")
        val external = sample(level = 80).toString()
        Files.writeString(file(), external)
        assertThrows(IllegalArgumentException::class.java) { store.save(sample(level = 20), entry.revision) }
        assertThrows(IllegalArgumentException::class.java) { store.delete("pikachu", entry.revision) }
        assertEquals(external, Files.readString(file()))
        assertFalse(Files.exists(file().resolveSibling("pikachu.json.bak")))
    }

    @Test fun `duplicate IDs cannot overwrite existing files`() {
        val store = store()
        store.save(sample(), "")
        val before = Files.readString(file())
        assertThrows(IllegalArgumentException::class.java) { store.save(sample(level = 90), "") }
        assertEquals(before, Files.readString(file()))
    }

    @Test fun `failed reload retains the whole last valid snapshot`() {
        val store = store()
        store.save(sample(), "")
        store.save(sample("eevee", level = 10), "")
        Files.writeString(file(), sample(level = 100).toString())
        Files.writeString(file("eevee"), "broken json")
        assertThrows(Exception::class.java) { store.reload() }
        assertEquals(5, store.get("pikachu").document.getAsJsonObject("spec")["level"].asInt)
        assertEquals(10, store.get("eevee").document.getAsJsonObject("spec")["level"].asInt)
        assertEquals("broken json", Files.readString(file("eevee")))
        Files.writeString(file("eevee"), sample("eevee", level = 25).toString())
        store.reload()
        assertEquals(100, store.get("pikachu").document.getAsJsonObject("spec")["level"].asInt)
    }

    @Test fun `invalid specs do not replace files or create backups`() {
        val store = store()
        val entry = store.save(sample(), "")
        val before = Files.readString(file())
        assertThrows(IllegalArgumentException::class.java) { store.save(sample(level = 101), entry.revision) }
        assertEquals(before, Files.readString(file()))
        assertFalse(Files.exists(file().resolveSibling("pikachu.json.bak")))
    }

    @Test fun `path traversal absolute paths and Windows reserved names are rejected`() {
        val store = store()
        for (id in listOf("../escape", "a/b", "a\\b", "C:\\escape", "CON", "con", "lpt1", "UPPER", "", "a".repeat(49))) {
            assertThrows(IllegalArgumentException::class.java, { store.save(sample(id), "") }, id)
        }
        assertFalse(Files.exists(dir.resolve("escape.json")))
    }

    @Test fun `filename must match ID and unsupported fields fail closed`() {
        val store = store()
        store.save(sample(), "")
        Files.writeString(file(), sample("different").toString())
        assertThrows(IllegalArgumentException::class.java) { store.reload() }
        val next = sample("new").apply { addProperty("schemaVersion", 2) }
        assertThrows(IllegalArgumentException::class.java) { store.save(next, "") }
        next.addProperty("schemaVersion", 1); next.addProperty("unknown", true)
        assertThrows(IllegalArgumentException::class.java) { store.save(next, "") }
    }

    @Test fun `snapshots and copies cannot mutate the stored sample`() {
        val store = store()
        val saved = store.save(sample(), "")
        saved.document.addProperty("name", "mutated")
        val copy = store.get("pikachu").document
        copy.addProperty("id", "pikachu_copy")
        copy.getAsJsonObject("spec").addProperty("level", 25)
        store.save(copy, "")
        store.list().first().document.addProperty("name", "mutated again")
        assertEquals("피카츄 샘플", store.get("pikachu").name)
        assertEquals(5, store.get("pikachu").document.getAsJsonObject("spec")["level"].asInt)
        assertEquals(25, store.get("pikachu_copy").document.getAsJsonObject("spec")["level"].asInt)
    }

    @Test fun `oversized external files and missing fields preserve last snapshot`() {
        val store = store()
        store.save(sample(), "")
        Files.writeString(file(), " ".repeat(PokemonSampleStore.MAX_BYTES + 1))
        assertThrows(IllegalArgumentException::class.java) { store.reload() }
        assertEquals(1, store.list().size)
        val invalid = sample("new").apply { remove("name") }
        assertThrows(IllegalArgumentException::class.java) { store.save(invalid, "") }
    }
}
