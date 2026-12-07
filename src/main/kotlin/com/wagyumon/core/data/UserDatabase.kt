package com.wagyumon.core.data

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

/** One world-local connection; callers run on the server thread. */
object UserDatabase {
    private var connection: Connection? = null
    private val db get() = checkNotNull(connection) { "유저 DB가 열리지 않았습니다." }
    fun open(path: Path) {
        check(connection == null)
        Files.createDirectories(path.parent)
        Class.forName("org.sqlite.JDBC")
        val opened = DriverManager.getConnection("jdbc:sqlite:${path.toAbsolutePath()}")
        try {
            opened.createStatement().use { s ->
                s.executeQuery("PRAGMA user_version").use { version ->
                    check(version.next() && version.getInt(1) <= 1) { "더 새로운 유저 DB 형식입니다." }
                }
                s.execute("PRAGMA busy_timeout=5000")
                s.execute("PRAGMA synchronous=FULL")
                s.execute("CREATE TABLE IF NOT EXISTS players (uuid TEXT PRIMARY KEY, payload TEXT NOT NULL)")
                s.execute("CREATE TABLE IF NOT EXISTS nicknames (uuid TEXT PRIMARY KEY, name TEXT NOT NULL CHECK(length(CAST(name AS BLOB)) <= 32), tag INTEGER NOT NULL CHECK(tag BETWEEN 1 AND 9999))")
                s.execute("CREATE UNIQUE INDEX IF NOT EXISTS nickname_identity ON nicknames(name, tag) WHERE name <> ''")
                s.execute("CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
                s.execute("CREATE TABLE IF NOT EXISTS tm_case (uuid TEXT NOT NULL, number INTEGER NOT NULL CHECK(number BETWEEN 1 AND 9999), count INTEGER NOT NULL CHECK(count BETWEEN 1 AND 9999), PRIMARY KEY(uuid,number))")
                s.execute("CREATE TABLE IF NOT EXISTS badges (uuid TEXT NOT NULL, badge TEXT NOT NULL, earned_at INTEGER NOT NULL, source TEXT NOT NULL, PRIMARY KEY(uuid,badge))")
                s.execute("PRAGMA user_version=1")
            }
            connection = opened
        } catch (e: Exception) { opened.close(); throw e }
    }
    fun close() { connection?.close(); connection = null }
    fun <T> transaction(block: () -> T): T {
        check(db.autoCommit)
        db.autoCommit = false
        try { val result = block(); db.commit(); return result }
        catch (e: Exception) { db.rollback(); throw e }
        finally { db.autoCommit = true }
    }
    fun player(uuid: UUID): String? = db.prepareStatement("SELECT payload FROM players WHERE uuid=?").use { s ->
        s.setString(1, uuid.toString()); s.executeQuery().use { if (it.next()) it.getString(1) else null }
    }
    fun savePlayer(uuid: UUID, payload: String) {
        db.prepareStatement("INSERT INTO players(uuid,payload) VALUES (?,?) ON CONFLICT(uuid) DO UPDATE SET payload=excluded.payload").use {
            it.setString(1, uuid.toString()); it.setString(2, payload); it.executeUpdate()
        }
    }
    fun tmCaseCounts(uuid: UUID): Map<Int, Int> = db.prepareStatement("SELECT number,count FROM tm_case WHERE uuid=? ORDER BY number").use { s ->
        s.setString(1, uuid.toString())
        s.executeQuery().use { rows -> buildMap { while (rows.next()) put(rows.getInt(1), rows.getInt(2)) } }
    }

    /** Call inside transaction together with the inventory/learning operation. */
    fun saveTmCase(uuid: UUID, counts: Map<Int, Int>) {
        check(!db.autoCommit)
        require(counts.size <= 512 && counts.all { (number, count) -> number in 1..9999 && count in 1..9999 })
        db.prepareStatement("DELETE FROM tm_case WHERE uuid=?").use { it.setString(1, uuid.toString()); it.executeUpdate() }
        db.prepareStatement("INSERT INTO tm_case(uuid,number,count) VALUES (?,?,?)").use { s ->
            counts.forEach { (number, count) ->
                s.setString(1, uuid.toString()); s.setInt(2, number); s.setInt(3, count); s.addBatch()
            }
            s.executeBatch()
        }
    }
    data class PlayerRow(val uuid: UUID, val name: String, val lastSeen: Long)
    data class BadgeRecord(val id: String, val earnedAt: Long, val source: String)
    fun badges(uuid: UUID): List<BadgeRecord> = db.prepareStatement("SELECT badge,earned_at,source FROM badges WHERE uuid=? ORDER BY earned_at,badge").use { s ->
        s.setString(1, uuid.toString())
        s.executeQuery().use { rows -> buildList {
            while (rows.next()) add(BadgeRecord(rows.getString(1), rows.getLong(2), rows.getString(3)))
        } }
    }
    /** Immediate SQL persistence, idempotent: repeat wins never replace the first acquisition. */
    fun grantBadge(uuid: UUID, id: String, earnedAt: Long, source: String): Boolean {
        require(id.matches(Regex("[a-z0-9_-]{1,48}")) && source.length <= 128 && earnedAt > 0)
        return db.prepareStatement("INSERT INTO badges(uuid,badge,earned_at,source) VALUES (?,?,?,?) ON CONFLICT(uuid,badge) DO NOTHING").use {
            it.setString(1, uuid.toString()); it.setString(2, id); it.setLong(3, earnedAt); it.setString(4, source)
            it.executeUpdate() == 1
        }
    }
    fun revokeBadge(uuid: UUID, id: String): Boolean = db.prepareStatement("DELETE FROM badges WHERE uuid=? AND badge=?").use {
        it.setString(1, uuid.toString()); it.setString(2, id); it.executeUpdate() == 1
    }
    /** 관리자 유저 목록용: 기록 전체를 풀지 않고 이름·최근 접속만 읽는다. */
    fun playerRows(): List<PlayerRow> = db.createStatement().use { s ->
        s.executeQuery("SELECT uuid, json_extract(payload, '$.lastKnownName'), json_extract(payload, '$.lastSeen') FROM players").use { r -> buildList {
            while (r.next()) {
                val uuid = runCatching { UUID.fromString(r.getString(1)) }.getOrNull() ?: continue
                add(PlayerRow(uuid, r.getString(2).orEmpty(), r.getLong(3)))
            }
        } }
    }
    fun names(): List<Triple<UUID, String, Int>> = db.createStatement().use { s ->
        s.executeQuery("SELECT uuid,name,tag FROM nicknames").use { r -> buildList {
            while (r.next()) add(Triple(UUID.fromString(r.getString(1)), r.getString(2), r.getInt(3)))
        } }
    }
    fun saveName(owner: UUID, name: String, tag: Int) {
        db.prepareStatement("INSERT INTO nicknames(uuid,name,tag) VALUES (?,?,?) ON CONFLICT(uuid) DO UPDATE SET name=excluded.name,tag=excluded.tag").use {
            it.setString(1, owner.toString()); it.setString(2, name); it.setInt(3, tag); it.executeUpdate()
        }
    }
    fun migrated(key: String): Boolean = db.prepareStatement("SELECT 1 FROM metadata WHERE key=?").use {
        it.setString(1, key); it.executeQuery().use { rows -> rows.next() }
    }
    fun markMigrated(key: String) { db.prepareStatement("INSERT INTO metadata(key,value) VALUES (?, 'done')").use { it.setString(1, key); it.executeUpdate() } }
}
