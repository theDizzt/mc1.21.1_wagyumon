package com.wagyumon.core.data

import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class PlayerDataStoreTest {
    @TempDir
    lateinit var dir: Path

    private val uuid = UUID.fromString("00000000-0000-0000-0000-000000000001")
    private val file get() = dir.resolve("$uuid.json")

    @BeforeEach
    fun attach() = PlayerDataStore.attach(dir)

    @AfterEach
    fun detach() = PlayerDataStore.detach()

    private fun reopen() {
        PlayerDataStore.detach()
        PlayerDataStore.attach(dir)
    }

    private fun edit(block: (PlayerData) -> Unit) {
        block(PlayerDataStore[uuid])
        PlayerDataStore.markDirty(uuid)
    }

    private fun savedVersion() = JsonParser.parseString(file.readText()).asJsonObject["dataVersion"].asInt

    @Test
    fun `저장 후 다시 읽으면 값이 유지된다`() {
        edit { it.increment(StatKeys.CAPTURES, 3) }
        reopen()
        assertEquals(3, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        assertEquals(PlayerData.CURRENT_VERSION, savedVersion())
    }

    @Test
    fun `두 번째 저장부터 이전 파일이 bak 으로 남는다`() {
        edit { it.increment(StatKeys.CAPTURES) }
        PlayerDataStore.saveAll()
        edit { it.increment(StatKeys.CAPTURES) }
        PlayerDataStore.saveAll()
        val backup = dir.resolve("$uuid.json.bak").readText()
        assertTrue(backup.contains("\"captures\": 1"), backup)
        assertTrue(file.readText().contains("\"captures\": 2"))
    }

    @Test
    fun `버전 필드가 없는 예전 파일을 읽고 현재 버전으로 저장한다`() {
        file.writeText("""{"lastKnownName":"Ash","stats":{"captures":7},"flags":{}}""")
        assertEquals(7, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        PlayerDataStore.markDirty(uuid)
        PlayerDataStore.saveAll()
        assertEquals(PlayerData.CURRENT_VERSION, savedVersion())
    }

    @Test
    fun `손상된 파일은 보존하고 bak 에서 복구한다`() {
        dir.resolve("$uuid.json.bak").writeText("""{"dataVersion":1,"stats":{"captures":5}}""")
        file.writeText("{ 깨진 json")

        assertEquals(5, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        val corrupt = dir.listDirectoryEntries().filter { it.name.contains(".corrupt-") }
        assertEquals(1, corrupt.size)
        assertEquals("{ 깨진 json", corrupt.single().readText())

        PlayerDataStore.saveAll() // 복구한 데이터는 바로 본 파일로 기록된다
        assertTrue(file.readText().contains("\"captures\": 5"))
    }

    @Test
    fun `손상되고 bak 도 없으면 원본을 보존한 채 빈 데이터로 시작한다`() {
        file.writeText("not json at all")
        edit { it.increment(StatKeys.CAPTURES) }
        PlayerDataStore.saveAll()

        assertEquals(1, PlayerDataStore[uuid].stat(StatKeys.CAPTURES))
        val corrupt = dir.listDirectoryEntries().single { it.name.contains(".corrupt-") }
        assertEquals("not json at all", corrupt.readText())
    }

    @Test
    fun `더 새로운 형식의 파일은 덮어쓰지 않는다`() {
        val future = """{"dataVersion":999,"stats":{"captures":9},"newField":true}"""
        file.writeText(future)
        edit { it.increment(StatKeys.CAPTURES) }
        PlayerDataStore.saveAll()
        assertEquals(future, file.readText())
    }

    @Test
    fun `null 값은 기본값으로 채운다`() {
        file.writeText("""{"dataVersion":1,"lastKnownName":null,"stats":null,"flags":{"a":null,"b":"x"}}""")
        val data = PlayerDataStore[uuid]
        assertEquals("", data.lastKnownName)
        assertEquals(0, data.stat(StatKeys.CAPTURES))
        assertEquals(mapOf("b" to "x"), data.flags)
        assertEquals(uuid, data.uuid)
    }

    @Test
    fun `서버 연결 전에는 조회할 수 없다`() {
        PlayerDataStore.detach()
        val error = runCatching { PlayerDataStore[uuid] }.exceptionOrNull()
        assertTrue(error is IllegalStateException, "$error")
        assertTrue(Files.notExists(file))
    }
}
