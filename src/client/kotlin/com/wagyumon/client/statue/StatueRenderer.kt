package com.wagyumon.client.statue

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState
import com.cobblemon.mod.common.client.render.models.blockbench.repository.RenderContext
import com.cobblemon.mod.common.client.render.models.blockbench.repository.VaryingModelRepository
import com.cobblemon.mod.common.entity.PoseType
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.wagyumon.Wagyumon
import com.wagyumon.feature.statue.StatueBlock
import com.wagyumon.feature.statue.StatueBlockEntity
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import java.util.WeakHashMap

/**
 * Draws the Cobblemon model the same way the entity renderer does (flip, species scale, -1.501 lift),
 * with a static or animated pose. Non-natural materials swap the skin for a block texture.
 */
class StatueRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : BlockEntityRenderer<StatueBlockEntity> {
    private class Cache(val key: String, val state: FloatingState, val aspects: Set<String>)

    private val caches = WeakHashMap<StatueBlockEntity, Cache>()
    private val failed = HashSet<String>()
    private val renderContext = RenderContext().apply {
        put(RenderContext.RENDER_STATE, RenderContext.RenderState.WORLD)
        put(RenderContext.DO_QUIRKS, false)
    }

    override fun render(statue: StatueBlockEntity, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        val level = statue.level ?: return
        val id = ResourceLocation.tryParse(statue.species()) ?: return
        val species = PokemonSpecies.getByIdentifier(id) ?: return
        val key = "${statue.species()}|${statue.aspects()}|${statue.pose()}"
        if (key in failed) return
        val cache = caches[statue]?.takeIf { it.key == key } ?: run {
            val aspects = statue.aspects().split(',').filter(String::isNotBlank).toSet()
            Cache(key, FloatingState().also { it.currentAspects = aspects }, aspects).also { caches[statue] = it }
        }
        val state = cache.state
        pose.pushPose()
        try {
            val model = VaryingModelRepository.getPoser(id, state)
            model.context = renderContext
            renderContext.put(RenderContext.SPECIES, id)
            renderContext.put(RenderContext.ASPECTS, cache.aspects)
            renderContext.put(RenderContext.POSABLE_STATE, state)
            if (state.currentModel !== model) {
                state.currentModel = model
                state.setPoseToFirstSuitable(PoseType.valueOf(statue.pose().uppercase()))
            }
            // A still statue keeps age 0, freezing the idle pose; animated ones follow the world clock.
            if (statue.animated()) {
                state.updateAge(level.gameTime.toInt())
                state.updatePartialTicks(partialTick)
            }
            val ageInTicks = if (statue.animated()) level.gameTime + partialTick else 0F
            model.applyAnimations(null, state, 0F, 0F, ageInTicks, 0F, 0F)

            pose.translate(0.5 + statue.offsetX(), (StatueBlock.modelBase(statue.blockState) + statue.offsetY()).toDouble(), 0.5 + statue.offsetZ())
            pose.mulPose(Axis.YP.rotationDegrees(180F - statue.yaw()))
            pose.mulPose(Axis.XP.rotationDegrees(statue.pitch()))
            pose.mulPose(Axis.ZP.rotationDegrees(statue.roll()))
            pose.scale(-1F, -1F, 1F)
            val scale = species.getForm(cache.aspects).baseScale * statue.scale()
            pose.scale(scale, scale, scale)
            pose.translate(0.0, -1.501, 0.0)

            val material = MATERIALS[statue.material()]
            val texture = material ?: VaryingModelRepository.getTexture(id, state)
            val buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(texture))
            if (material == null) {
                // Natural skin keeps the model's extra layers (emissive eyes, shiny overlays, etc).
                model.withLayerContext(buffers, state, VaryingModelRepository.getLayers(id, state)) {
                    model.render(renderContext, pose, buffer, light, OverlayTexture.NO_OVERLAY, -1)
                }
            } else {
                model.render(renderContext, pose, buffer, light, OverlayTexture.NO_OVERLAY, -1)
            }
            model.setDefault()
        } catch (e: Exception) {
            // Missing/broken model: skip this combination instead of spamming every frame.
            failed += key
            Wagyumon.LOGGER.warn("포켓몬 석상 모델을 그릴 수 없습니다: {}", key, e)
        } finally {
            pose.popPose()
        }
    }

    // Large models (Rayquaza) stick far out of the block, so don't frustum-cull by the block box.
    override fun shouldRenderOffScreen(statue: StatueBlockEntity) = true
    override fun getViewDistance() = 96

    private companion object {
        val MATERIALS: Map<String, ResourceLocation> = mapOf(
            "stone" to "stone", "marble" to "quartz_block_side", "gold" to "gold_block",
            "bronze" to "copper_block", "jade" to "oxidized_copper", "obsidian" to "obsidian",
        ).mapValues { ResourceLocation.withDefaultNamespace("textures/block/${it.value}.png") }
    }
}
