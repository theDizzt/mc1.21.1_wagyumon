package com.wagyumon.feature.spawn

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.SpawnPopulationAccess
import com.wagyumon.feature.region.RegionModule
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import java.util.UUID
import java.util.WeakHashMap

internal object WideSpawn {
    const val MIN_AREA = 4096.0
    fun perPlayer(area: Double) = if (area < MIN_AREA) 16 else 16 + (area / 1024).toInt().coerceAtMost(8)

    fun moved(dx: Double, dz: Double) = dx * dx + dz * dz >= 24.0 * 24.0
    fun sparse(total: Int, close: Int, cap: Int) = total < cap && close < minOf(8, cap)
    fun deficit(total: Int, close: Int, cap: Int, target: Int) =
        minOf(cap - total, target - total, 8 - close).coerceAtLeast(0)
    // Keep the extra capacity for open ground. Compare actual positions across chunk boundaries.
    fun crowded(distanceSquared: Sequence<Double>) = distanceSquared.filter { it < 64.0 }.take(3).count() == 3
}

internal fun wildLimit(areaCap: Int, players: Int, configured: Int, area: Double = 0.0): Int =
    minOf(areaCap, players * WideSpawn.perPlayer(area), if (configured < 0) 32 else configured.coerceAtMost(32))

internal object SpawnPopulation {
    private data class Limit(val region: String, val max: Int, val seconds: Int, val distribution: Distribution, val outbreak: Outbreak?, val boss: Boolean)
    private val loaded = PopulationIndex<PokemonEntity>()

    @JvmStatic fun oversized(entity: PokemonEntity) = loaded.markOversized(entity.uuid, entity)

    @JvmStatic fun sectionChanged(entity: PokemonEntity) {
        val chunk = entity.chunkPosition()
        loaded.move(entity.uuid, entity, chunk.x, chunk.z)
    }
    private val pending = WeakHashMap<SpawnablePosition, Limit>()
    private val accepted = WeakHashMap<PokemonEntity, String>()
    private val lastSpawn = mutableMapOf<String, Int>()
    private val emptySince = mutableMapOf<String, Int>()
    private val unloaded = mutableMapOf<UUID, Set<String>>()
    private val expiredUnloaded = mutableSetOf<UUID>()
    /** id → region, rebuilt only when the region list is replaced (reload). */
    @Volatile private var byId: Pair<List<com.wagyumon.feature.region.RegionDefinition>, Map<String, com.wagyumon.feature.region.RegionDefinition>> = emptyList<com.wagyumon.feature.region.RegionDefinition>() to emptyMap()
    private fun region(id: String): com.wagyumon.feature.region.RegionDefinition? {
        val all = RegionModule.allRegions()
        var cached = byId
        if (cached.first !== all) { cached = all to all.associateBy { it.id }; byId = cached }
        return cached.second[id]
    }
    private fun players(id: String): Int {
        val region = region(id) ?: return 0
        return Wagyumon.server?.playerList?.players?.count { p -> p.isAlive && !p.isSpectator &&
            region.contains(p.level().dimension().location().toString(), p.x, p.y, p.z, p.boundingBox) } ?: 0
    }
    private fun areaCap(id: String): Int = region(id)?.let {
        kotlin.math.ceil(it.footprintArea / 128.0).toInt().coerceIn(1, 32)
    } ?: 0
    private fun effectiveMax(id: String, configured: Int, occupants: Int = players(id)): Int =
        wildLimit(areaCap(id), occupants, configured, region(id)?.footprintArea ?: 0.0)

    fun sparseAround(id: String, max: Int, player: net.minecraft.server.level.ServerPlayer): Boolean {
        val cap = effectiveMax(id, max)
        if (cap == 0) return false
        val area = region(id) ?: return false
        var total = 0
        var close = 0
        for (entity in loaded.candidates(area)) {
            if (!matches(area, entity)) continue
            total++
            if (entity.distanceToSqr(player) <= 1600.0) close++
            if (!WideSpawn.sparse(total, close, cap)) return false
        }
        return true
    }
    private val reasons = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun prepare(position: SpawnablePosition, region: String?, max: Int = -1, seconds: Int = 0, distribution: Distribution = Distribution(), outbreak: Outbreak? = null, boss: Boolean = false) {
        pending.remove(position)
        if (region != null) pending[position] = Limit(region, max, seconds, distribution, outbreak, boss)
    }
    fun note(region: String, reason: String) { reasons[region] = reason }
    private fun members(id: String): List<PokemonEntity> {
        val region = region(id) ?: return emptyList()
        return loaded.candidates(region).filter { e -> matches(region, e) }
    }
    private fun matches(region: com.wagyumon.feature.region.RegionDefinition, e: PokemonEntity) =
        region.contains(region.dimension, e.x, e.y, e.z, e.boundingBox) && SpawnPopulationAccess.wild(e)

    fun count(id: String): Int {
        val region = region(id) ?: return 0
        return loaded.candidates(region).count { matches(region, it) }
    }
    fun nearPlayer(id: String, entity: PokemonEntity): Boolean {
        val area = region(id) ?: return false
        return Wagyumon.server?.playerList?.players?.any {
            it.isAlive && !it.isSpectator && it.level() === entity.level() && it.distanceToSqr(entity) <= 48.0 * 48.0 &&
                area.contains(it.level().dimension().location().toString(), it.x, it.y, it.z, it.boundingBox)
        } == true
    }
    fun refillMembers(id: String, max: Int, target: Int, player: net.minecraft.server.level.ServerPlayer): List<PokemonEntity>? {
        val cap = effectiveMax(id, max)
        if (cap <= 0 || target <= 0) return null
        val all = members(id)
        if (all.size >= minOf(cap, target)) return null
        return all.takeIf { WideSpawn.deficit(it.size, it.count { e -> e.distanceToSqr(player) <= 1600.0 }, cap, target) > 0 }
    }

    fun monitor(id: String, d: Distribution, max: Int, target: Int, player: net.minecraft.server.level.ServerPlayer) =
        com.google.gson.JsonObject().apply {
            val all = members(id)
            val (cx, cz) = d.cell(Distribution.Point(player.x, player.y, player.z, ""))
            val cells = IntArray(49)
            for (e in all) {
                if (kotlin.math.abs(e.y - player.y) >= 8 || e.level() !== player.level()) continue
                val (x, z) = d.cell(point(e))
                if (x in cx-3..cx+3 && z in cz-3..cz+3) cells[(z-cz+3)*7 + x-cx+3]++
            }
            add("cells", com.google.gson.JsonArray().also { array -> cells.forEach { array.add(it) } })
            addProperty("region", id)
            addProperty("monitor", true)
            addProperty("grid", "${d.gridSize}칸 · 중심 ($cx, $cz)")
            addProperty("total", "야생 ${all.size} / ${effectiveMax(id, max)} · 목표 ${if (target == 0) "꺼짐" else target.toString()}")
            addProperty("close", all.count { it.level() === player.level() && it.distanceToSqr(player) <= 1600.0 })
            addProperty("ms", (Wagyumon.server?.averageTickTimeNanos ?: 0L) / 100000 / 10.0)
            addProperty("last", when {
                target > 0 && (Wagyumon.server?.averageTickTimeNanos ?: 0L) >= 45_000_000L -> "서버 부하로 보충 대기"
                else -> reasons[id] ?: "관측 없음"
            })
            addProperty("stats", totals[id]?.entries?.sortedByDescending { it.value }?.joinToString("\n") { "${it.key}  ${it.value}" } ?: "기록 없음")
        }
    fun remaining(id: String, seconds: Int): Int {
        val tick = Wagyumon.server?.tickCount ?: return 0
        val elapsed = lastSpawn[id]?.let { tick - it } ?: return 0
        return ((seconds * 20 - elapsed).coerceAtLeast(0) + 19) / 20
    }
    fun status(id: String, max: Int, seconds: Int): String {
        val count = count(id)
        val left = remaining(id, seconds)
        val occupants = players(id)
        val cap = effectiveMax(id, max, occupants)
        val state = when {
            occupants == 0 -> "사람 없음 · 30초 후 정리"
            count >= cap -> "최대 개체 수 도달"
            left > 0 -> "생성 간격 대기 ${left}초"
            else -> "개체 수·간격 제한 없음"
        }
        val perPlayer = WideSpawn.perPlayer(region(id)?.footprintArea ?: 0.0)
        return "영역 인원 ${occupants}명 · 야생 $count / $cap (면적 한도 ${areaCap(id)}·인당 $perPlayer) · $state · 최근: ${reasons[id] ?: "관측 없음"}"
    }
    fun clear(id: String): Pair<Int, Int> {
        require(RegionModule.allRegions().any { it.id == id }) { "없는 영역입니다." }
        val members = members(id)
        val removable = members.filter(SpawnPopulationAccess::removable)
        removable.forEach { it.discard() }
        note(id, "관리자가 ${removable.size}마리 정리")
        return removable.size to (members.size - removable.size)
    }
    private val totals = mutableMapOf<String, MutableMap<String, Long>>()
    fun record(id: String, outcome: String) {
        val counts = totals.getOrPut(id) { mutableMapOf() }
        counts[outcome] = (counts[outcome] ?: 0L) + 1
        note(id, outcome)
    }

    private fun point(e: PokemonEntity) = Distribution.Point(e.x, e.y, e.z, e.pokemon.species.name)

    fun report(id: String, d: Distribution, mode: String, x: Double, y: Double, z: Double) = buildList {
        add("분포 ${if (d.enabled) "켜짐" else "꺼짐"} · 격자 ${d.gridSize} · 한도 ${d.maxPerGrid} · 거리 ${d.minDistance} / 동종 ${d.sameSpeciesDistance}")
        if (mode == "debug") {
            add("40블록 이내 ${members(id).count { it.distanceToSqr(x,y,z) <= 1600.0 }}마리 · 평균 ${(Wagyumon.server?.averageTickTimeNanos ?: 0L) / 100000 / 10.0} ms/tick")
            add("서버 시작 이후 · " + (totals[id]?.entries?.joinToString { "${it.key} ${it.value}회" } ?: "기록 없음"))
        }
        if (mode == "map") {
            val (cx, cz) = d.cell(Distribution.Point(x, y, z, ""))
            val counts = members(id).filter { kotlin.math.abs(it.y - y) < 8 }
                .groupingBy { d.cell(point(it)) }.eachCount()
            add("중앙 = 현재 격자 ($cx, $cz) · 북쪽 ↑ · 높이차 8 미만")
            for (row in cz-3..cz+3) add((cx-3..cx+3).joinToString("  ") { col ->
                val n = counts[col to row] ?: 0
                if (col == cx && row == cz) "[$n]" else " $n "
            })
        }
    }

    fun register() {
        ServerLifecycleEvents.SERVER_STOPPED.register { totals.clear(); loaded.clear(); pending.clear(); accepted.clear(); lastSpawn.clear(); reasons.clear(); emptySince.clear(); unloaded.clear(); expiredUnloaded.clear() }
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register { server ->
            if (server.tickCount % 20 == 0) for (uuid in expiredUnloaded.toList()) {
                val entity = loaded[uuid] ?: continue
                if (!SpawnPopulationAccess.wild(entity)) expiredUnloaded.remove(uuid)
                else if (SpawnPopulationAccess.removable(entity)) { expiredUnloaded.remove(uuid); entity.discard() }
            }
            // Empty-region cleanup works in whole seconds: checking every tick only repeated the same player scan.
            if (server.tickCount % 20 != 0) return@register
            val ids = RegionSpawnModule.managedRegionIds()
            emptySince.keys.retainAll(ids)
            for (id in ids) {
                if (players(id) > 0) { emptySince.remove(id); continue }
                val since = emptySince.getOrPut(id) { server.tickCount }
                if (server.tickCount - since < 600) continue
                val removable = members(id).filter { SpawnPopulationAccess.removable(it) &&
                    !RegionSpawnModule.protectFromAging(it) }
                removable.forEach { it.discard() }
                unloaded.forEach { (uuid, regions) -> if (id in regions) expiredUnloaded.add(uuid) }
                if (removable.isNotEmpty()) note(id, "30초 무인으로 ${removable.size}마리 자동 정리")
            }
        }
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity is PokemonEntity) {
                unloaded.remove(entity.uuid)
                if (entity.uuid in expiredUnloaded && SpawnPopulationAccess.removable(entity)) {
                    expiredUnloaded.remove(entity.uuid); entity.discard(); return@register
                }
                val chunk = entity.chunkPosition()
                loaded.load(entity.uuid, entity, entity.level().dimension().location().toString(), chunk.x, chunk.z)
                val box = entity.boundingBox
                if (entity.x - box.minX > 16 || box.maxX - entity.x > 16 ||
                    entity.z - box.minZ > 16 || box.maxZ - entity.z > 16) oversized(entity)
                accepted.remove(entity)?.let { id ->
                    lastSpawn[id] = Wagyumon.server?.tickCount ?: 0
                    record(id, "생성 성공")
                }
            }
        }
        ServerEntityEvents.ENTITY_UNLOAD.register { entity, _ -> if (entity is PokemonEntity) {
            loaded.unload(entity.uuid, entity)
            if (SpawnPopulationAccess.unloadedWild(entity)) {
                val regions = RegionSpawnModule.managedRegionsAt(entity)
                if (regions.isNotEmpty()) unloaded[entity.uuid] = regions
            }
        } }
        CobblemonEvents.ENTITY_SPAWN.subscribe(Priority.LOWEST) { event ->
            val limit = pending.remove(event.spawnablePosition)
            if (limit == null) {
                if (!event.isCanceled) (event.entity as? PokemonEntity)?.let { WildBoss.prepare(it, false, false) }
                return@subscribe
            }
            if (event.isCanceled) { record(limit.region, "공중 공간/비행 조건 또는 다른 생성 제한"); return@subscribe }
            val entity = event.entity as? PokemonEntity ?: return@subscribe
            val nearby = members(limit.region)
            val reason = when {
                nearby.size >= effectiveMax(limit.region, limit.max) -> "면적·인원 또는 설정 한도 도달"
                remaining(limit.region, limit.seconds) > 0 -> "생성 간격 대기"
                limit.distribution.enabled -> limit.distribution.rejection(point(entity),
                    nearby.map(::point), kotlin.random.Random.nextInt(100))
                nearby.size >= 16 && (region(limit.region)?.footprintArea ?: 0.0) >= WideSpawn.MIN_AREA &&
                    WideSpawn.crowded(nearby.asSequence().map { it.distanceToSqr(entity) }) -> "넓은 영역 근거리 밀집"
                else -> null
            }
            if (reason != null) { record(limit.region, reason); event.cancel() }
            else {
                accepted[entity] = limit.region
                WildBoss.prepare(entity, true, limit.boss)
                val eventRule = limit.outbreak ?: return@subscribe
                val mon = entity.pokemon
                if (eventRule.endAt(Outbreak.now()) == null || mon.species.resourceIdentifier.path != eventRule.species) return@subscribe
                if (eventRule.shinyDenominator > 0 && kotlin.random.Random.nextInt(eventRule.shinyDenominator) == 0) mon.shiny = true
                if (eventRule.perfectChance > 0 && kotlin.random.Random.nextInt(100) < eventRule.perfectChance) {
                    val stats = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
                    stats.filter { mon.ivs[it] != 31 }.randomOrNull()?.let { mon.setIV(it, 31) }
                }
            }
        }
    }
}
