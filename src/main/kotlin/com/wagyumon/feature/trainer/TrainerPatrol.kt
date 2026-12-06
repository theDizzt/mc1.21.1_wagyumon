package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.TrainerNpcAccess
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil

/** Relative routes retain their original anchor in the NPC's vanilla-persisted scoreboard tags. */
object TrainerPatrol {
    private const val HOME = "wagyumon.trainer_home."
    private data class State(val dimension: String, val origin: Vec3,
        var index: Int = 0, var direction: Int = 1, var wait: Int = 0, var repath: Int = 0,
        var lastPosition: Vec3 = origin, var progressTicks: Int = 0, var stationaryTicks: Int = 0,
        var config: TrainerPatrolConfig? = null)
    private val states = mutableMapOf<UUID, State>()
    private var budgetTick = Int.MIN_VALUE
    private var pathsThisTick = 0

    fun configure(npc: NPCEntity, config: TrainerPatrolConfig) {
        stop(npc)
        val tag = npc.tags.firstOrNull { it.startsWith(HOME) }
        val state = if (tag == null) {
            val origin = npc.position()
            val dimension = npc.level().dimension().location().toString()
            check(npc.addTag("$HOME$dimension|${origin.x}|${origin.y}|${origin.z}")) { "NPC 위치 태그 저장 실패" }
            State(dimension, origin)
        } else {
            val values = tag.removePrefix(HOME).split('|')
            require(values.size == 4) { "잘못된 NPC 배치 위치 태그" }
            val origin = Vec3(values[1].toDouble(), values[2].toDouble(), values[3].toDouble())
            require(origin.x.isFinite() && origin.y.isFinite() && origin.z.isFinite())
            State(values[0], origin)
        }
        val previous = states[npc.uuid]
        states[npc.uuid] = if (previous != null && previous.config == config && previous.origin == state.origin && previous.dimension == state.dimension)
            previous else state.apply { this.config = config }
        TrainerNpcAccess.setPatrolling(npc, config.enabled)
    }
    fun forget(uuid: UUID) { states.remove(uuid) }
    fun clear() { states.clear(); budgetTick = Int.MIN_VALUE; pathsThisTick = 0 }
    fun stop(npc: NPCEntity) {
        TrainerNpcAccess.stopWalking(npc)
        states[npc.uuid]?.apply { repath = 0; progressTicks = 0; stationaryTicks = 0; lastPosition = npc.position() }
    }
    fun freeze(npc: NPCEntity) { stop(npc); TrainerNpcAccess.setPatrolling(npc, false) }

    /** Runs in the mob AI phase so vanilla travel/collisions consume the control inputs this tick. */
    fun tick(npc: NPCEntity, config: TrainerPatrolConfig, paused: Boolean) {
        if (states[npc.uuid]?.config != config) configure(npc, config)
        val state = states.getValue(npc.uuid)
        if (paused || state.dimension != npc.level().dimension().location().toString()) { stop(npc); return }
        if (state.wait > 0) { state.wait--; stop(npc); return }
        val point = config.points[state.index.coerceIn(0, config.points.lastIndex)]
        val target = state.origin.add(point.x, point.y, point.z)
        val dx = target.x - npc.x; val dz = target.z - npc.z
        if (dx*dx + dz*dz <= 0.85*0.85 && abs(target.y - npc.y) <= 0.75) {
            stop(npc)
            state.wait = point.waitTicks
            if (config.mode == "ping_pong" && config.points.size > 1) {
                if (state.index == config.points.lastIndex) state.direction = -1
                else if (state.index == 0) state.direction = 1
                state.index += state.direction
            } else state.index = (state.index + 1) % config.points.size
            return
        }
        // Include both our explicit range and vanilla's range for delayed path recomputation.
        val here = npc.blockPosition()
        val destination = BlockPos.containing(target)
        val followRange = npc.getAttributeValue(Attributes.FOLLOW_RANGE)
        if (!followRange.isFinite() || followRange !in 0.0..128.0) { stop(npc); return }
        val radius = maxOf(41, ceil(followRange).toInt() + 9)
        if (npc.level().isOutsideBuildHeight(destination) || !npc.level().worldBorder.isWithinBounds(destination) ||
            !npc.level().hasChunksAt(here.offset(-radius,0,-radius), here.offset(radius,0,radius)) ||
            !npc.level().hasChunkAt(destination)) { stop(npc); return }
        if (npc.navigation.isDone) { state.progressTicks = 0; state.stationaryTicks = 0 }
        else if (++state.progressTicks >= 20) {
            state.stationaryTicks = if (npc.position().distanceToSqr(state.lastPosition) < 0.04) state.stationaryTicks + 20 else 0
            state.lastPosition = npc.position(); state.progressTicks = 0
            if (state.stationaryTicks >= 100) {
                stop(npc); state.repath = 100
            }
        }
        if (state.repath > 0) state.repath--
        if (state.repath <= 0) {
            val tick = Wagyumon.server?.tickCount ?: return
            if (budgetTick != tick) { budgetTick = tick; pathsThisTick = 0 }
            if (pathsThisTick < 2) {
                pathsThisTick++
                TrainerNpcAccess.resumeWalking(npc)
                val path = npc.navigation.createPath(destination, 0, 32)
                if (path == null || !path.canReach()) {
                    stop(npc); state.repath = 100
                } else {
                    npc.navigation.moveTo(path, config.speed)
                    state.repath = 40 + (npc.uuid.hashCode() and 15)
                }
            }
        }
        npc.sensing.tick()
        npc.navigation.tick()
        if (!npc.navigation.isDone) TrainerNpcAccess.resumeWalking(npc)
        npc.moveControl.tick()
        npc.lookControl.tick()
        npc.jumpControl.tick()
    }
}
