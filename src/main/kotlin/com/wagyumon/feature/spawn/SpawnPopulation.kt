package com.wagyumon.feature.spawn

import com.cobblemon.mod.common.api.Priority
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

internal object SpawnPopulation {
    private data class Limit(val region: String, val max: Int, val seconds: Int)
    private val loaded = mutableMapOf<UUID, PokemonEntity>()
    private val pending = WeakHashMap<SpawnablePosition, Limit>()
    private val accepted = WeakHashMap<PokemonEntity, String>()
    private val lastSpawn = mutableMapOf<String, Int>()
    private val reasons = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun prepare(position: SpawnablePosition, region: String?, max: Int = -1, seconds: Int = 0) {
        pending.remove(position)
        if (region != null) pending[position] = Limit(region, max, seconds)
    }
    fun note(region: String, reason: String) { reasons[region] = reason }
    private fun members(id: String): List<PokemonEntity> {
        val region = RegionModule.allRegions().firstOrNull { it.id == id } ?: return emptyList()
        return loaded.values.filter { e -> SpawnPopulationAccess.wild(e) &&
            region.contains(e.level().dimension().location().toString(), e.x, e.y, e.z, e.boundingBox) }
    }
    fun count(id: String) = members(id).size
    fun remaining(id: String, seconds: Int): Int {
        val tick = Wagyumon.server?.tickCount ?: return 0
        val elapsed = lastSpawn[id]?.let { tick - it } ?: return 0
        return ((seconds * 20 - elapsed).coerceAtLeast(0) + 19) / 20
    }
    fun status(id: String, max: Int, seconds: Int): String {
        val count = count(id)
        val left = remaining(id, seconds)
        val state = when {
            max >= 0 && count >= max -> "최대 개체 수 도달"
            left > 0 -> "생성 간격 대기 ${left}초"
            else -> "개체 수·간격 제한 없음"
        }
        return "로드된 야생 $count / ${if (max < 0) "무제한" else max} · $state · 최근: ${reasons[id] ?: "관측 없음"}"
    }
    fun clear(id: String): Pair<Int, Int> {
        require(RegionModule.allRegions().any { it.id == id }) { "없는 영역입니다." }
        val members = members(id)
        val removable = members.filter(SpawnPopulationAccess::removable)
        removable.forEach { it.discard() }
        note(id, "관리자가 ${removable.size}마리 정리")
        return removable.size to (members.size - removable.size)
    }
    fun register() {
        ServerLifecycleEvents.SERVER_STOPPED.register { loaded.clear(); pending.clear(); accepted.clear(); lastSpawn.clear(); reasons.clear() }
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity is PokemonEntity) {
                loaded[entity.uuid] = entity
                accepted.remove(entity)?.let { id ->
                    lastSpawn[id] = Wagyumon.server?.tickCount ?: 0
                    note(id, "생성 성공")
                }
            }
        }
        ServerEntityEvents.ENTITY_UNLOAD.register { entity, _ -> if (entity is PokemonEntity) loaded.remove(entity.uuid, entity) }
        CobblemonEvents.ENTITY_SPAWN.subscribe(Priority.LOWEST) { event ->
            val limit = pending.remove(event.spawnablePosition) ?: return@subscribe
            if (event.isCanceled) { note(limit.region, "공중 공간/비행 조건 또는 다른 생성 제한"); return@subscribe }
            val entity = event.entity as? PokemonEntity ?: return@subscribe
            val reason = when {
                limit.max >= 0 && count(limit.region) >= limit.max -> "최대 개체 수 도달"
                remaining(limit.region, limit.seconds) > 0 -> "생성 간격 대기"
                else -> null
            }
            if (reason != null) { note(limit.region, reason); event.cancel() }
            else accepted[entity] = limit.region
        }
    }
}
