package com.wagyumon.core.data

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class PlayerDataStoreTest {
    @TempDir lateinit var dir: Path
    private val uuid = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val players get() = Files.createDirectories(dir.resolve("players"))
    private val file get() = players.resolve("$uuid.json")
    private fun attach() = PlayerDataStore.attach(players)
    @AfterEach fun detach() = PlayerDataStore.detach()
    private fun reopen() { detach(); attach() }
    private fun edit(block: (PlayerData) -> Unit) { block(PlayerDataStore[uuid]); PlayerDataStore.markDirty(uuid) }

    @Test fun `DB 저장 후 다시 읽으면 값이 유지된다`() {
        attach()
        edit { it.increment(StatKeys.CAPTURES, 3) }
        reopen()
        assertEquals(3L, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        assertEquals(PlayerData.CURRENT_VERSION, JsonParser.parseString(UserDatabase.player(uuid)).asJsonObject["dataVersion"].asInt)
        assertTrue(Files.exists(dir.resolve("players.db")))
        assertFalse(Files.exists(file))
    }

    @Test fun `기존 JSON은 원본 보존 후 한번만 이전한다`() {
        val original = """{"stats":{"captures":7},"flags":{}}"""
        file.writeText(original)
        attach()
        assertEquals(7L, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        edit { it.increment(StatKeys.CAPTURES) }
        reopen()
        assertEquals(8L, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        assertEquals(original, file.readText())
    }

    @Test fun `손상된 JSON은 변경하지 않고 백업을 이전한다`() {
        file.writeText("not json")
        players.resolve("$uuid.json.bak").writeText("""{"stats":{"captures":5}}""")
        attach()
        assertEquals(5L, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        assertEquals("not json", file.readText())
    }

    @Test fun `본 파일 없이 백업만 있어도 이전한다`() {
        players.resolve("$uuid.json.bak").writeText("""{"stats":{"captures":6}}""")
        attach()
        assertEquals(6L, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
    }

    @Test fun `복구 불가 데이터는 이전을 중단하고 수정 후 재시도할 수 있다`() {
        file.writeText("not json")
        assertThrows(Exception::class.java) { attach() }
        assertEquals("not json", file.readText())
        file.writeText("""{"stats":{"captures":4}}""")
        attach()
        assertEquals(4L, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
    }

    @Test fun `미래 버전 데이터는 DB에서도 원문을 유지한다`() {
        val future = """{"dataVersion":999,"stats":{"captures":9},"newField":true}"""
        file.writeText(future)
        attach()
        edit { it.increment(StatKeys.CAPTURES) }
        PlayerDataStore.saveAll()
        assertEquals(future, UserDatabase.player(uuid))
        assertEquals(future, file.readText())
    }

    @Test fun `null 값은 기본값으로 채운다`() {
        file.writeText("""{"dataVersion":1,"lastKnownName":null,"stats":null,"flags":{"a":null,"b":"x"}}""")
        attach()
        val data = PlayerDataStore[uuid]
        assertEquals("", data.lastKnownName)
        assertEquals(0L, data.stat(StatKeys.CAPTURES))
        assertEquals(mapOf("b" to "x"), data.flags)
    }

    @Test fun `DB 제약은 중복 태그를 거부하고 다른 이름은 허용한다`() {
        attach()
        val other = UUID.fromString("00000000-0000-0000-0000-000000000002")
        UserDatabase.saveName(uuid, "Dizzt", 3942)
        assertThrows(java.sql.SQLException::class.java) { UserDatabase.saveName(other, "Dizzt", 3942) }
        UserDatabase.saveName(other, "와규몬", 3942)
        assertEquals(2, UserDatabase.names().size)
        assertThrows(java.sql.SQLException::class.java) { UserDatabase.saveName(other, "가".repeat(11), 3942) }
    }

    @Test fun `실패한 트랜잭션은 전체를 되돌린다`() {
        attach()
        assertThrows(IllegalStateException::class.java) {
            UserDatabase.transaction { UserDatabase.savePlayer(uuid, "{}"); error("rollback") }
        }
        assertNull(UserDatabase.player(uuid))
    }

    @Test fun `관리자 편집 - 즉시 저장하고 캐시에서 내리며 목록에 이름이 보인다`() {
        attach()
        assertFalse(PlayerDataStore.exists(uuid))
        edit { it.lastKnownName = "Ash"; it.lastSeen = 1234L; it.stats["captures"] = 9L }
        assertTrue(PlayerDataStore.flush(uuid, evict = true))
        assertTrue(PlayerDataStore.exists(uuid))
        assertEquals(listOf(UserDatabase.PlayerRow(uuid, "Ash", 1234L)), UserDatabase.playerRows())
        assertEquals(9L, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
    }

    @Test fun `서버 연결 전에는 조회할 수 없다`() {
        assertThrows(IllegalStateException::class.java) { PlayerDataStore[uuid] }
    }
}
