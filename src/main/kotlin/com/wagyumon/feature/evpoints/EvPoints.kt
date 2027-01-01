package com.wagyumon.feature.evpoints

import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.pokemon.Pokemon
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.nbt.IntArrayTag
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * 노력치 포인트 (본가 + 포켓몬 챔피언스 방식).
 *
 * - 노력치는 원래대로 쌓인다 (쓰러뜨리기, 노력치 아이템). 능력치마다 최대 [MAX_EV], 합계 최대 [MAX_TOTAL].
 * - 능력치마다 "포인트" 저장소가 있다. 포인트는 실능을 올리지 않는다.
 *   - 회수(WITHDRAW): 그 능력치의 노력치 → 같은 능력치 포인트
 *   - 투자(INVEST): 해당 능력치 포인트부터 사용하고 부족하면 다른 능력치 포인트를 사용한다.
 *   - 전환(TRANSFER): 한 능력치 포인트 → 다른 능력치 포인트. 받는 쪽은 노력치 + 포인트가 [MAX_EV] 를 넘을 수 없다.
 * - 버튼 한 번에 [STEP] 씩, 4 의 배수 칸에 맞춘다 (6 에서 감소 → 4, 2 에서 감소 → 0, 508 에서 증가 → 510).
 *   Shift 를 누르면 가능한 만큼 전부 옮긴다.
 *
 * 포인트는 포켓몬의 persistentData 에 저장되어 교환·PC 이동에도 따라간다.
 * 클라이언트 화면은 요약 화면 노력치 탭 (client/evpoints/EvPointsClient).
 */
object EvPoints {
    val STATS = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)
    val NAMES = listOf("HP", "공격", "방어", "특수공격", "특수방어", "스피드")
    const val MAX_EV = 252
    const val MAX_TOTAL = 510
    const val STEP = 4
    private const val KEY = "wagyumon_ev_points"

    fun register() {
        WagyumonNetwork.s2c(EvPointStatePayload.TYPE, EvPointStatePayload.CODEC)
        WagyumonNetwork.c2s(EvPointRequestPayload.TYPE, EvPointRequestPayload.CODEC) { payload, player ->
            find(player, payload.pokemon)?.let { send(player, it, "") }
        }
        WagyumonNetwork.c2s(EvPointActionPayload.TYPE, EvPointActionPayload.CODEC) { payload, player -> handle(player, payload) }
    }

    fun points(pokemon: Pokemon): IntArray {
        val stored = pokemon.persistentData.getIntArray(KEY)
        return IntArray(STATS.size) { stored.getOrNull(it)?.coerceAtLeast(0) ?: 0 }
    }

    internal fun setPoints(pokemon: Pokemon, points: IntArray) {
        if (points.all { it == 0 }) pokemon.persistentData.remove(KEY)
        else pokemon.persistentData.put(KEY, IntArrayTag(points))
    }

    private fun evs(pokemon: Pokemon) = IntArray(STATS.size) { pokemon.evs.getOrDefault(STATS[it]) }

    private fun find(player: ServerPlayer, uuid: UUID): Pokemon? =
        CobblemonBridge.party(player)[uuid] ?: CobblemonBridge.pc(player)[uuid]

    internal fun send(player: ServerPlayer, pokemon: Pokemon, message: String) {
        WagyumonNetwork.send(player, EvPointStatePayload(pokemon.uuid, points(pokemon).toList(), message))
    }

    /** 다음 4 의 배수까지 (이미 배수면 4). */
    private fun stepUp(value: Int) = STEP - value % STEP

    /** 이전 4 의 배수까지 (이미 배수면 4). */
    private fun stepDown(value: Int) = if (value % STEP == 0) STEP else value % STEP

    private fun handle(player: ServerPlayer, payload: EvPointActionPayload) {
        val pokemon = find(player, payload.pokemon) ?: return
        val i = payload.stat
        if (i !in STATS.indices) return
        if (BattleRegistry.getBattleByParticipatingPlayer(player) != null) {
            send(player, pokemon, "배틀 중에는 노력치를 조정할 수 없습니다.")
            return
        }
        val ev = evs(pokemon)
        val pts = points(pokemon)
        val message: String
        when (payload.action) {
            EvPointAction.INVEST -> {
                val available = pts.sumOf { it.toLong() }.coerceAtMost(MAX_EV.toLong()).toInt()
                val room = minOf(available, MAX_EV - ev[i], MAX_TOTAL - ev.sum())
                val amount = if (payload.all) room else minOf(stepUp(ev[i]), room)
                message = when {
                    amount > 0 -> ""
                    available == 0 -> "사용할 포인트가 없습니다."
                    ev[i] >= MAX_EV -> "${NAMES[i]} 노력치가 최대($MAX_EV)입니다."
                    else -> "노력치 합계가 최대($MAX_TOTAL)입니다."
                }
                if (amount > 0) {
                    pokemon.setEV(STATS[i], ev[i] + amount)
                    val invested = (pokemon.evs.getOrDefault(STATS[i]) - ev[i]).coerceIn(0, amount)
                    if (invested == 0) return send(player, pokemon, "노력치가 적용되지 않아 포인트를 유지했습니다.")
                    val own = minOf(pts[i], invested)
                    pts[i] -= own
                    var remaining = invested - own
                    for (stat in pts.indices) {
                        if (remaining == 0) break
                        val used = minOf(pts[stat], remaining)
                        pts[stat] -= used
                        remaining -= used
                    }
                    setPoints(pokemon, pts)
                    pokemon.onChange()
                }
            }
            EvPointAction.WITHDRAW -> {
                val requested = if (payload.all) ev[i] else minOf(stepDown(ev[i]), ev[i])
                val amount = minOf(requested, Int.MAX_VALUE - pts[i])
                message = when {
                    amount > 0 -> ""
                    ev[i] == 0 -> "${NAMES[i]} 노력치가 없습니다."
                    else -> "포인트 저장 한도에 도달했습니다."
                }
                if (amount > 0) {
                    pokemon.setEV(STATS[i], ev[i] - amount)
                    val withdrawn = (ev[i] - pokemon.evs.getOrDefault(STATS[i])).coerceIn(0, amount)
                    if (withdrawn == 0) return send(player, pokemon, "노력치가 변경되지 않아 포인트를 회수하지 않았습니다.")
                    pts[i] += withdrawn
                    setPoints(pokemon, pts)
                    pokemon.onChange()
                }
            }
            EvPointAction.TRANSFER -> {
                val t = payload.target
                if (t !in STATS.indices || t == i) return
                val room = MAX_EV - ev[t] - pts[t]
                val amount = minOf(if (payload.all) pts[i] else minOf(STEP, pts[i]), room.coerceAtLeast(0))
                message = when {
                    amount > 0 -> ""
                    pts[i] <= 0 -> "${NAMES[i]} 포인트가 없습니다."
                    else -> "${NAMES[t]} 은(는) 노력치와 포인트를 합쳐 $MAX_EV 까지만 담을 수 있습니다."
                }
                if (amount > 0) {
                    pts[i] -= amount
                    pts[t] += amount
                    setPoints(pokemon, pts)
                    pokemon.onChange() // 포인트만 바뀌어도 저장되도록
                }
            }
        }
        Wagyumon.debug { "[노력치] ${player.gameProfile.name} ${pokemon.species.name} ${payload.action} ${NAMES[i]} -> ${points(pokemon).toList()}" }
        send(player, pokemon, message)
    }
}
