package com.wagyumon.feature.trainer

import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.TrainerNpcAccess
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Trainer movement: fixed routes, wandering around the placement point, approaching a spotted player and
 * returning home. Relative routes retain their original anchor in the NPC's vanilla-persisted scoreboard tags.
 */
object TrainerPatrol {
    private const val HOME = "wagyumon.trainer_home."
    private data class State(val dimension: String, val origin: Vec3, val yaw: Float? = null,
        var index: Int = 0, var direction: Int = 1, var wait: Int = 0, var repath: Int = 0,
        var lastPosition: Vec3 = origin, var progressTicks: Int = 0, var stationaryTicks: Int = 0,
        var config: TrainerPatrolConfig? = null, var wanderTarget: Vec3? = null, var lastTarget: Vec3? = null,
        var routine: TrainerScheduleEntry? = null)
    private val states = mutableMapOf<UUID, State>()
    private var budgetTick = Int.MIN_VALUE
    private var pathsThisTick = 0

    /** [ai]: whether this NPC runs the movement AI at all (route, wander or engage). */
    fun configure(npc: NPCEntity, config: TrainerPatrolConfig, ai: Boolean = config.enabled) {
        stop(npc)
        val tag = npc.tags.firstOrNull { it.startsWith(HOME) }
        val state = if (tag == null) {
            val origin = npc.position()
            val dimension = npc.level().dimension().location().toString()
            check(npc.addTag("$HOME$dimension|${origin.x}|${origin.y}|${origin.z}")) { "NPC 위치 태그 저장 실패" }
            State(dimension, origin)
        } else {
            // dimension|x|y|z[|yaw] — yaw (home facing) was added later and is optional.
            val values = tag.removePrefix(HOME).split('|')
            require(values.size in 4..5) { "잘못된 NPC 배치 위치 태그" }
            val origin = Vec3(values[1].toDouble(), values[2].toDouble(), values[3].toDouble())
            require(origin.x.isFinite() && origin.y.isFinite() && origin.z.isFinite())
            State(values[0], origin, values.getOrNull(4)?.toFloatOrNull()?.takeIf { it.isFinite() })
        }
        val previous = states[npc.uuid]
        states[npc.uuid] = if (previous != null && previous.config == config && previous.origin == state.origin &&
            previous.dimension == state.dimension && previous.yaw == state.yaw)
            previous else state.apply { this.config = config }
        TrainerNpcAccess.setPatrolling(npc, ai)
    }
    fun forget(uuid: UUID) { states.remove(uuid) }

    /** Only a schedule transition invalidates the old destination. A conversation keeps the route index. */
    fun routine(npc: NPCEntity, config: TrainerPatrolConfig, entry: TrainerScheduleEntry?) {
        val state = state(npc, config, true) ?: return
        if (state.routine == entry) return
        stop(npc)
        state.routine = entry
        state.wait = 0
        state.wanderTarget = null
    }

    /**
     * [01] New placement point (and facing) for an NPC: routes are relative to it, stand-still NPCs return to it and
     * turn back to [yaw] when nobody is in sight. Takes effect at the next configure (TrainerModule.apply).
     */
    fun setHome(npc: NPCEntity, origin: Vec3, yaw: Float) {
        npc.tags.filter { it.startsWith(HOME) }.forEach { npc.removeTag(it) }
        val dimension = npc.level().dimension().location().toString()
        check(npc.addTag("$HOME$dimension|${origin.x}|${origin.y}|${origin.z}|$yaw")) { "NPC 위치 태그 저장 실패" }
        states.remove(npc.uuid)
    }
    /** (placement point, facing or null) from the NPC's tag, without needing a configured state. */
    fun home(npc: NPCEntity): Pair<Vec3, Float?>? {
        val values = npc.tags.firstOrNull { it.startsWith(HOME) }?.removePrefix(HOME)?.split('|') ?: return null
        if (values.size !in 4..5) return null
        val origin = Vec3(values[1].toDoubleOrNull() ?: return null, values[2].toDoubleOrNull() ?: return null, values[3].toDoubleOrNull() ?: return null)
        return origin to values.getOrNull(4)?.toFloatOrNull()
    }
    /** Turn body and head to [yaw] at once (placement commands). */
    fun face(npc: NPCEntity, yaw: Float) {
        npc.yRot = yaw; npc.yHeadRot = yaw; npc.yBodyRot = yaw; npc.yRotO = yaw; npc.yHeadRotO = yaw; npc.yBodyRotO = yaw
    }
    fun clear() { states.clear(); budgetTick = Int.MIN_VALUE; pathsThisTick = 0 }
    fun stop(npc: NPCEntity) {
        TrainerNpcAccess.stopWalking(npc)
        states[npc.uuid]?.apply { repath = 0; progressTicks = 0; stationaryTicks = 0; lastPosition = npc.position(); lastTarget = null }
    }
    fun freeze(npc: NPCEntity) { stop(npc); TrainerNpcAccess.setPatrolling(npc, false) }
    fun origin(npc: NPCEntity): Vec3? = states[npc.uuid]?.origin

    private fun state(npc: NPCEntity, config: TrainerPatrolConfig, ai: Boolean): State? {
        if (states[npc.uuid]?.config != config) configure(npc, config, ai)
        val state = states.getValue(npc.uuid)
        return state.takeIf { it.dimension == npc.level().dimension().location().toString() }
    }

    /** Fixed route (이동 탭). Runs in the mob AI phase so vanilla travel/collisions consume the control inputs this tick. */
    fun tick(npc: NPCEntity, config: TrainerPatrolConfig, paused: Boolean) {
        val state = state(npc, config, true) ?: run { stop(npc); return }
        if (paused) { stop(npc); controls(npc); return }
        if (state.wait > 0) { state.wait--; stop(npc); controls(npc); return }
        val point = config.points[state.index.coerceIn(0, config.points.lastIndex)]
        val target = state.origin.add(point.x, point.y, point.z)
        if (arrived(npc, target)) {
            stop(npc)
            state.wait = point.waitTicks
            if (config.mode == "ping_pong" && config.points.size > 1) {
                if (state.index == config.points.lastIndex) state.direction = -1
                else if (state.index == 0) state.direction = 1
                state.index += state.direction
            } else state.index = (state.index + 1) % config.points.size
            controls(npc)
            return
        }
        walk(npc, state, target, config.speed)
    }

    /** Random strolls within [radius] blocks of the placement point, pausing 2~6 s between moves. */
    fun wander(npc: NPCEntity, config: TrainerPatrolConfig, behavior: TrainerBehavior, paused: Boolean, look: Entity?, offset: Vec3 = Vec3.ZERO) {
        val state = state(npc, config, true) ?: run { stop(npc); return }
        if (paused) { stop(npc); look(npc, look); controls(npc); return }
        if (state.wait > 0) { state.wait--; stop(npc); look(npc, look); controls(npc); return }
        val target = state.wanderTarget ?: pickWanderTarget(npc, state.origin.add(offset), behavior.wanderRadius)
        if (target == null) { state.wait = 40; stop(npc); controls(npc); return }
        state.wanderTarget = target
        if (arrived(npc, target)) {
            stop(npc); state.wanderTarget = null; state.repath = 0
            state.wait = 40 + npc.random.nextInt(81)
            controls(npc); return
        }
        walk(npc, state, target, config.speed * 0.7)
        if (state.repath >= 100) state.wanderTarget = null // unreachable: choose another spot after the back-off
    }

    /** Stand at the placement point (walking back if an approach moved the NPC), optionally watching [look]. */
    fun hold(npc: NPCEntity, config: TrainerPatrolConfig, paused: Boolean, look: Entity?): Boolean =
        holdAt(npc, config, paused, look, null, null)

    /**
     * Stand at the placement point + [offset] (a schedule spot; null = the placement point itself), facing [facing]
     * (null = the placement facing for the placement point, otherwise unchanged). True while standing there.
     */
    fun holdAt(npc: NPCEntity, config: TrainerPatrolConfig, paused: Boolean, look: Entity?, offset: Vec3?, facing: Float?): Boolean {
        val state = state(npc, config, true) ?: run { stop(npc); return false }
        val goal = offset?.let { state.origin.add(it) } ?: state.origin
        val away = npc.position().distanceToSqr(goal) > 1.0
        if (!paused && away) {
            walk(npc, state, goal, config.speed); return false
        }
        stop(npc); look(npc, look)
        // Nobody to look at: turn back toward the placement facing (10° per tick).
        if (look == null && !paused) (if (offset == null) facing ?: state.yaw else facing)?.let { yaw ->
            val next = net.minecraft.util.Mth.approachDegrees(npc.yHeadRot, yaw, 10f)
            npc.yRot = next; npc.yHeadRot = next; npc.yBodyRot = next
        }
        controls(npc)
        return !away
    }

    /** One AI tick of walking toward [target] (a spotted player). True once within talking distance. */
    fun approach(npc: NPCEntity, config: TrainerPatrolConfig, target: Entity): Boolean {
        val state = state(npc, config, true) ?: run { stop(npc); return false }
        if (npc.distanceToSqr(target) <= 2.5 * 2.5) { stop(npc); look(npc, target); controls(npc); return true }
        val goal = target.position()
        // Re-path when the player has moved a block or more since the last path.
        if (state.lastTarget?.let { it.distanceToSqr(goal) > 1.0 } == true) state.repath = 0
        walk(npc, state, goal, maxOf(config.speed, 0.9))
        state.lastTarget = goal
        npc.lookControl.setLookAt(target, 30f, 30f)
        return false
    }

    private fun arrived(npc: NPCEntity, target: Vec3): Boolean {
        val dx = target.x - npc.x; val dz = target.z - npc.z
        return dx*dx + dz*dz <= 0.85*0.85 && abs(target.y - npc.y) <= 0.75
    }

    private fun look(npc: NPCEntity, entity: Entity?) {
        if (entity != null) npc.lookControl.setLookAt(entity, 20f, 20f)
    }

    private fun controls(npc: NPCEntity) {
        npc.lookControl.tick()
    }

    /** A standable block (solid floor, two air blocks) within the radius and ±3 blocks of the placement height. */
    private fun pickWanderTarget(npc: NPCEntity, origin: Vec3, radius: Double): Vec3? {
        val level = npc.level()
        repeat(6) {
            val angle = npc.random.nextDouble() * Math.PI * 2
            val distance = 1.5 + npc.random.nextDouble() * (radius - 1.5).coerceAtLeast(0.0)
            val x = origin.x + Math.cos(angle) * distance
            val z = origin.z + Math.sin(angle) * distance
            for (dy in listOf(0, 1, -1, 2, -2, 3, -3)) {
                val pos = BlockPos.containing(x, origin.y + dy, z)
                if (!level.hasChunkAt(pos)) continue
                val below = pos.below()
                if (level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP) &&
                    level.getBlockState(pos).getCollisionShape(level, pos).isEmpty &&
                    level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty &&
                    level.getFluidState(pos).isEmpty) return Vec3(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
            }
        }
        return null
    }

    /** Shared path following with a global path budget, stuck detection and loaded-chunk checks. */
    private fun walk(npc: NPCEntity, state: State, target: Vec3, speed: Double) {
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
                    npc.navigation.moveTo(path, speed)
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
