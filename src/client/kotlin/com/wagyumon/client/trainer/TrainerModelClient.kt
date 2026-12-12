package com.wagyumon.client.trainer

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState
import com.cobblemon.mod.common.client.render.models.blockbench.repository.RenderContext
import com.cobblemon.mod.common.client.render.models.blockbench.repository.VaryingModelRepository
import com.cobblemon.mod.common.entity.PoseType
import com.cobblemon.mod.common.entity.npc.NPCEntity
import com.cobblemon.mod.common.pokemon.Species
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.wagyumon.Wagyumon
import com.wagyumon.client.mixin.EntityRendererNameTagInvoker
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.trainer.TrainerModelPayload
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.WalkAnimationState

/**
 * [01] Draws trainer NPCs whose `appearance.modelKind` is pokemon / mob (TrainerModelPayload) with that model.
 * Pokémon: the Cobblemon model is posed directly (like the statue renderer), walking while the NPC moves.
 * Mobs: a client-only copy of the mob (never added to the world) follows the NPC's position, rotation and walk cycle.
 * The NPC's own name tag is drawn on top. A model that fails to draw falls back to the normal NPC body.
 */
object TrainerModelClient {
    private class Entry(val kind: String, val id: ResourceLocation, val aspects: Set<String>, val restPose: PoseType) {
        var broken = false
        val walk = WalkAnimationState()
        var lastX = Double.NaN
        var lastZ = Double.NaN
        // mob
        var disguise: Entity? = null
        // pokemon
        var species: Species? = null
        var state: FloatingState? = null
        var pose: PoseType? = null
    }
    /** Client entity ID → model. Server entity IDs are unique for the whole session (all dimensions). */
    private val entries = HashMap<Int, Entry>()
    private val renderContext = RenderContext().apply {
        put(RenderContext.RENDER_STATE, RenderContext.RenderState.WORLD)
        put(RenderContext.DO_QUIRKS, false)
    }

    fun register() {
        WagyumonClientNetwork.receive(TrainerModelPayload.TYPE) { payload, _ ->
            val id = ResourceLocation.tryParse(payload.model)
            if (payload.kind.isEmpty() || id == null) entries.remove(payload.entityId)
            else entries[payload.entityId] = Entry(payload.kind, id, payload.aspects.split(',').filter(String::isNotBlank).toSet(),
                runCatching { PoseType.valueOf(payload.pose.uppercase()) }.getOrDefault(PoseType.STAND))
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> entries.clear() }
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
    }

    /** Walk cycle from the NPC's own movement (its interpolated position), one step per client tick. */
    private fun tick(client: Minecraft) {
        val level = client.level ?: return
        if (client.isPaused || entries.isEmpty()) return
        for ((id, entry) in entries) {
            val npc = level.getEntity(id) ?: continue
            val moved = if (entry.lastX.isNaN()) 0.0 else Math.hypot(npc.x - entry.lastX, npc.z - entry.lastZ)
            entry.lastX = npc.x; entry.lastZ = npc.z
            val speed = minOf((moved * 4.0).toFloat(), 1f)
            entry.walk.update(speed, 0.4f)
            (entry.disguise as? LivingEntity)?.walkAnimation?.update(speed, 0.4f)
        }
    }

    /** Called instead of the NPC renderer (pose already at the entity). True when drawn here. */
    fun render(entity: Entity, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int): Boolean {
        if (entity !is NPCEntity) return false
        val entry = entries[entity.id] ?: return false
        if (entry.broken) return false
        pose.pushPose()
        try {
            when (entry.kind) {
                "pokemon" -> pokemon(entity, entry, partialTick, pose, buffers, light)
                "mob" -> mob(entity, entry, partialTick, pose, buffers, light)
                else -> return false
            }
        } catch (e: Exception) {
            entry.broken = true
            Wagyumon.LOGGER.warn("트레이너 NPC 모델을 그릴 수 없습니다 ({} {}). 기본 NPC 모델로 그립니다.", entry.kind, entry.id, e)
            return false
        } finally {
            pose.popPose()
        }
        nameTag(entity, partialTick, pose, buffers, light)
        return true
    }

    private fun nameTag(npc: NPCEntity, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val renderer = Minecraft.getInstance().entityRenderDispatcher.getRenderer(npc) as? EntityRendererNameTagInvoker ?: return
        if (renderer.wagyumonShouldShowName(npc)) renderer.wagyumonRenderNameTag(npc, npc.displayName, pose, buffers, light, partialTick)
    }

    private fun pokemon(npc: NPCEntity, entry: Entry, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val species = entry.species ?: checkNotNull(PokemonSpecies.getByIdentifier(entry.id)) { "알 수 없는 포켓몬" }.also { entry.species = it }
        val state = entry.state ?: FloatingState().also { it.currentAspects = entry.aspects; entry.state = it }
        val model = VaryingModelRepository.getPoser(entry.id, state)
        model.context = renderContext
        renderContext.put(RenderContext.SPECIES, entry.id)
        renderContext.put(RenderContext.ASPECTS, entry.aspects)
        renderContext.put(RenderContext.POSABLE_STATE, state)
        val limbSwing = entry.walk.position(partialTick)
        val limbAmount = entry.walk.speed(partialTick)
        // [20] Walking while moving, otherwise the configured rest pose (sleep, hover…).
        val wanted = if (limbAmount > 0.05f) PoseType.WALK else entry.restPose
        if (state.currentModel !== model || entry.pose != wanted) {
            state.currentModel = model
            state.setPoseToFirstSuitable(wanted)
            entry.pose = wanted
        }
        state.updateAge(npc.tickCount)
        state.updatePartialTicks(partialTick)
        val body = Mth.rotLerp(partialTick, npc.yBodyRotO, npc.yBodyRot)
        val head = Mth.rotLerp(partialTick, npc.yHeadRotO, npc.yHeadRot)
        model.applyAnimations(null, state, limbSwing, limbAmount, npc.tickCount + partialTick,
            Mth.wrapDegrees(head - body), Mth.lerp(partialTick, npc.xRotO, npc.xRot))
        // Same transform as Cobblemon's entity renderer: body rotation, flip, species scale, -1.501 lift.
        pose.mulPose(Axis.YP.rotationDegrees(180f - body))
        pose.scale(-1f, -1f, 1f)
        val scale = species.getForm(entry.aspects).baseScale * npc.renderScale
        pose.scale(scale, scale, scale)
        pose.translate(0.0, -1.501, 0.0)
        val buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(VaryingModelRepository.getTexture(entry.id, state)))
        try {
            model.withLayerContext(buffers, state, VaryingModelRepository.getLayers(entry.id, state)) {
                model.render(renderContext, pose, buffer, light, OverlayTexture.NO_OVERLAY, -1)
            }
        } finally {
            model.setDefault()
        }
    }

    private fun mob(npc: NPCEntity, entry: Entry, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val level = npc.level()
        val disguise = entry.disguise?.takeIf { it.level() === level } ?: run {
            val type = checkNotNull(BuiltInRegistries.ENTITY_TYPE.getOptional(entry.id).orElse(null)) { "알 수 없는 몹" }
            checkNotNull(type.create(level)) { "몹을 만들 수 없음" }.also { entry.disguise = it }
        }
        follow(npc, disguise)
        val scale = npc.renderScale
        if (scale != 1f) pose.scale(scale, scale, scale)
        Minecraft.getInstance().entityRenderDispatcher.getRenderer(disguise)
            .render(disguise, Mth.rotLerp(partialTick, npc.yRotO, npc.yRot), partialTick, pose, buffers, light)
    }

    /** Copy position, rotations and age so the mob renderer animates like the NPC. */
    private fun follow(npc: NPCEntity, d: Entity) {
        d.setPos(npc.x, npc.y, npc.z)
        d.xo = npc.xo; d.yo = npc.yo; d.zo = npc.zo
        d.xOld = npc.xOld; d.yOld = npc.yOld; d.zOld = npc.zOld
        d.yRot = npc.yRot; d.yRotO = npc.yRotO
        d.xRot = npc.xRot; d.xRotO = npc.xRotO
        d.tickCount = npc.tickCount
        d.setOnGround(npc.onGround())
        if (d is LivingEntity) {
            d.yBodyRot = npc.yBodyRot; d.yBodyRotO = npc.yBodyRotO
            d.yHeadRot = npc.yHeadRot; d.yHeadRotO = npc.yHeadRotO
        }
    }
}
