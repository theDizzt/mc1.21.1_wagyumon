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
                s.execute("CREATE TABLE IF NOT EXISTS tower_profile (uuid TEXT PRIMARY KEY, best INTEGER NOT NULL DEFAULT 0, wins INTEGER NOT NULL DEFAULT 0, points INTEGER NOT NULL DEFAULT 0)")
                s.execute("CREATE TABLE IF NOT EXISTS tower_runs (id TEXT PRIMARY KEY, uuid TEXT NOT NULL, wins INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL, started_at INTEGER NOT NULL)")
                s.execute("CREATE UNIQUE INDEX IF NOT EXISTS tower_active_player ON tower_runs(uuid) WHERE status='active'")
                s.execute("CREATE TABLE IF NOT EXISTS tower_rewards (uuid TEXT NOT NULL, number INTEGER NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(uuid,number))")
                s.execute("CREATE TABLE IF NOT EXISTS money (uuid TEXT PRIMARY KEY, balance INTEGER NOT NULL CHECK(balance >= 0))")
                s.execute("CREATE TABLE IF NOT EXISTS money_log (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, delta INTEGER NOT NULL, balance INTEGER NOT NULL, reason TEXT NOT NULL, at INTEGER NOT NULL)")
                s.execute("CREATE INDEX IF NOT EXISTS money_log_player ON money_log(uuid, at)")
                s.execute("CREATE TABLE IF NOT EXISTS trainer_exp (uuid TEXT PRIMARY KEY, exp INTEGER NOT NULL CHECK(exp >= 0))")
                s.execute("CREATE TABLE IF NOT EXISTS card_signature (uuid TEXT PRIMARY KEY, data BLOB NOT NULL)")
                s.execute("CREATE TABLE IF NOT EXISTS friends (uuid TEXT NOT NULL, friend TEXT NOT NULL, since INTEGER NOT NULL, PRIMARY KEY(uuid,friend))")
                s.execute("PRAGMA user_version=1")
            }
            connection = opened
        } catch (e: Exception) { opened.close(); throw e }
    }
    fun close() { connection?.close(); connection = null }
    /** No transaction is open (so [transaction] may start one). */
    fun idle(): Boolean = db.autoCommit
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
    data class TowerProfile(val best: Int, val wins: Long, val points: Long)
    fun towerProfile(uuid: UUID): TowerProfile = db.prepareStatement("SELECT best,wins,points FROM tower_profile WHERE uuid=?").use {
        it.setString(1, uuid.toString()); it.executeQuery().use { r -> if (r.next()) TowerProfile(r.getInt(1), r.getLong(2), r.getLong(3)) else TowerProfile(0, 0, 0) }
    }
    fun interruptTowerRuns() { db.createStatement().use { it.executeUpdate("UPDATE tower_runs SET status='interrupted' WHERE status='active'") } }
    fun startTowerRun(uuid: UUID, run: UUID) {
        db.prepareStatement("INSERT INTO tower_runs(id,uuid,status,started_at) VALUES (?,?,'active',?)").use {
            it.setString(1, run.toString()); it.setString(2, uuid.toString()); it.setLong(3, System.currentTimeMillis()); it.executeUpdate()
        }
    }
    fun finishTowerRun(run: UUID, reason: String) {
        require(reason in setOf("lost", "quit", "interrupted", "complete"))
        db.prepareStatement("UPDATE tower_runs SET status=? WHERE id=? AND status='active'").use {
            it.setString(1, reason); it.setString(2, run.toString()); it.executeUpdate()
        }
    }
    /** Expected-round update, records and rewards commit together; replay cannot credit twice. */
    fun winTowerRound(uuid: UUID, run: UUID, round: Int, points: Int, rewards: Map<Int, Int>) = transaction {
        require(round in 1..10000 && points in 0..100000 && rewards.size <= 16 && rewards.all { (n, c) -> n in 1..9999 && c in 1..999 })
        val changed = db.prepareStatement("UPDATE tower_runs SET wins=? WHERE id=? AND uuid=? AND status='active' AND wins=?").use {
            it.setInt(1, round); it.setString(2, run.toString()); it.setString(3, uuid.toString()); it.setInt(4, round - 1); it.executeUpdate()
        }
        if (changed == 0) {
            val already = db.prepareStatement("SELECT wins FROM tower_runs WHERE id=? AND uuid=?").use {
                it.setString(1, run.toString()); it.setString(2, uuid.toString()); it.executeQuery().use { r -> r.next() && r.getInt(1) >= round }
            }
            check(already) { "타워 도전 기록과 결과가 일치하지 않습니다." }
        } else {
            db.prepareStatement("INSERT INTO tower_profile(uuid,best,wins,points) VALUES (?,?,1,?) ON CONFLICT(uuid) DO UPDATE SET best=MAX(best,excluded.best),wins=wins+1,points=points+excluded.points").use {
                it.setString(1, uuid.toString()); it.setInt(2, round); it.setInt(3, points); it.executeUpdate()
            }
            db.prepareStatement("INSERT INTO tower_rewards(uuid,number,count) VALUES (?,?,?) ON CONFLICT(uuid,number) DO UPDATE SET count=count+excluded.count").use { s ->
                rewards.forEach { (number, count) -> s.setString(1, uuid.toString()); s.setInt(2, number); s.setInt(3, count); s.addBatch() }
                s.executeBatch()
            }
        }
    }
    fun towerRewards(uuid: UUID): Map<Int, Long> = db.prepareStatement("SELECT number,count FROM tower_rewards WHERE uuid=? ORDER BY number").use {
        it.setString(1, uuid.toString()); it.executeQuery().use { r -> buildMap { while (r.next()) put(r.getInt(1), r.getLong(2)) } }
    }
    /** Both mail and the TM case live in this DB, so claiming is one atomic transaction. */
    fun claimTowerRewards(uuid: UUID, validNumbers: Set<Int>): Int = transaction {
        val counts = tmCaseCounts(uuid).toMutableMap()
        var moved = 0
        towerRewards(uuid).forEach { (number, amount) ->
            if (number in validNumbers && (number in counts || counts.size < 512)) {
                val take = minOf(amount, (9999 - (counts[number] ?: 0)).toLong()).toInt()
                if (take > 0) {
                    counts[number] = (counts[number] ?: 0) + take; moved += take
                    if (amount == take.toLong()) db.prepareStatement("DELETE FROM tower_rewards WHERE uuid=? AND number=?").use {
                        it.setString(1, uuid.toString()); it.setInt(2, number); it.executeUpdate()
                    } else db.prepareStatement("UPDATE tower_rewards SET count=count-? WHERE uuid=? AND number=?").use {
                        it.setInt(1, take); it.setString(2, uuid.toString()); it.setInt(3, number); it.executeUpdate()
                    }
                }
            }
        }
        if (moved > 0) saveTmCase(uuid, counts)
        moved
    }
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
    // ------------------------------------------------------------------ 포켓달러 (feature/economy/Money 만 호출)

    fun money(uuid: UUID): Long = db.prepareStatement("SELECT balance FROM money WHERE uuid=?").use { s ->
        s.setString(1, uuid.toString()); s.executeQuery().use { if (it.next()) it.getLong(1) else 0L }
    }
    /**
     * Sets the balance to [compute](current) in one transaction and logs the change. [compute] returns null to refuse
     * (nothing written). Returns (old, new) or null when refused.
     */
    fun changeMoney(uuid: UUID, reason: String, compute: (Long) -> Long?): Pair<Long, Long>? = transaction {
        val old = money(uuid)
        val new = compute(old) ?: return@transaction null
        require(new >= 0) { "잔액은 0 이상이어야 합니다." }
        if (new != old) {
            db.prepareStatement("INSERT INTO money(uuid,balance) VALUES (?,?) ON CONFLICT(uuid) DO UPDATE SET balance=excluded.balance").use {
                it.setString(1, uuid.toString()); it.setLong(2, new); it.executeUpdate()
            }
            db.prepareStatement("INSERT INTO money_log(uuid,delta,balance,reason,at) VALUES (?,?,?,?,?)").use {
                it.setString(1, uuid.toString()); it.setLong(2, new - old); it.setLong(3, new); it.setString(4, reason.take(128))
                it.setLong(5, System.currentTimeMillis()); it.executeUpdate()
            }
        }
        old to new
    }
    fun trainerExp(uuid: UUID): Long = db.prepareStatement("SELECT exp FROM trainer_exp WHERE uuid=?").use { s ->
        s.setString(1, uuid.toString()); s.executeQuery().use { if (it.next()) it.getLong(1) else 0L }
    }
    fun setTrainerExp(uuid: UUID, exp: Long) {
        require(exp >= 0)
        db.prepareStatement("INSERT INTO trainer_exp(uuid,exp) VALUES (?,?) ON CONFLICT(uuid) DO UPDATE SET exp=excluded.exp").use {
            it.setString(1, uuid.toString()); it.setLong(2, exp); it.executeUpdate()
        }
    }
    data class MoneyLog(val delta: Long, val balance: Long, val reason: String, val at: Long)
    /** 카드를 교환한 친구와 교환 시각, 오래된 순. */
    fun friends(uuid: UUID): List<Pair<UUID, Long>> = db.prepareStatement("SELECT friend,since FROM friends WHERE uuid=? ORDER BY since,friend").use { s ->
        s.setString(1, uuid.toString())
        s.executeQuery().use { r -> buildList { while (r.next()) runCatching { UUID.fromString(r.getString(1)) }.getOrNull()?.let { add(it to r.getLong(2)) } } }
    }
    fun friendSince(uuid: UUID, friend: UUID): Long? = db.prepareStatement("SELECT since FROM friends WHERE uuid=? AND friend=?").use { s ->
        s.setString(1, uuid.toString()); s.setString(2, friend.toString()); s.executeQuery().use { if (it.next()) it.getLong(1) else null }
    }
    /** 양쪽에 함께 기록한다. */
    fun addFriend(a: UUID, b: UUID, since: Long) = transaction {
        db.prepareStatement("INSERT OR IGNORE INTO friends(uuid,friend,since) VALUES (?,?,?)").use { s ->
            for ((x, y) in listOf(a to b, b to a)) { s.setString(1, x.toString()); s.setString(2, y.toString()); s.setLong(3, since); s.executeUpdate() }
        }
    }
    fun removeFriend(a: UUID, b: UUID): Boolean = transaction {
        db.prepareStatement("DELETE FROM friends WHERE (uuid=? AND friend=?) OR (uuid=? AND friend=?)").use { s ->
            s.setString(1, a.toString()); s.setString(2, b.toString()); s.setString(3, b.toString()); s.setString(4, a.toString()); s.executeUpdate() > 0
        }
    }

    /** 트레이너 카드 서명 비트맵. 없으면 null. */
    fun signature(uuid: UUID): ByteArray? = db.prepareStatement("SELECT data FROM card_signature WHERE uuid=?").use { s ->
        s.setString(1, uuid.toString()); s.executeQuery().use { if (it.next()) it.getBytes(1) else null }
    }
    /** null 이면 지운다. */
    fun saveSignature(uuid: UUID, data: ByteArray?) {
        if (data == null) db.prepareStatement("DELETE FROM card_signature WHERE uuid=?").use { it.setString(1, uuid.toString()); it.executeUpdate() }
        else db.prepareStatement("INSERT INTO card_signature(uuid,data) VALUES (?,?) ON CONFLICT(uuid) DO UPDATE SET data=excluded.data").use {
            it.setString(1, uuid.toString()); it.setBytes(2, data); it.executeUpdate()
        }
    }
    fun moneyLog(uuid: UUID, limit: Int): List<MoneyLog> = db.prepareStatement("SELECT delta,balance,reason,at FROM money_log WHERE uuid=? ORDER BY id DESC LIMIT ?").use { s ->
        s.setString(1, uuid.toString()); s.setInt(2, limit)
        s.executeQuery().use { rows -> buildList { while (rows.next()) add(MoneyLog(rows.getLong(1), rows.getLong(2), rows.getString(3), rows.getLong(4))) } }
    }

    fun migrated(key: String): Boolean = db.prepareStatement("SELECT 1 FROM metadata WHERE key=?").use {
        it.setString(1, key); it.executeQuery().use { rows -> rows.next() }
    }
    fun markMigrated(key: String) { db.prepareStatement("INSERT INTO metadata(key,value) VALUES (?, 'done')").use { it.setString(1, key); it.executeUpdate() } }
}
