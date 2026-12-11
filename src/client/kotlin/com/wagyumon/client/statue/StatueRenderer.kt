package com.wagyumon.client.statue

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState
import com.cobblemon.mod.common.client.render.models.blockbench.PosableModel
import com.cobblemon.mod.common.client.render.models.blockbench.repository.RenderContext
import com.cobblemon.mod.common.client.render.models.blockbench.repository.VaryingModelRepository
import com.cobblemon.mod.common.entity.PoseType
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.wagyumon.Wagyumon
import com.wagyumon.feature.statue.StatueBlock
import com.wagyumon.feature.statue.StatueBlockEntity
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import org.joml.Vector3f
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Draws the Cobblemon model the same way the entity renderer does (flip, species scale, -1.501 lift).
 *
 * Model origins don't match their visible bottom (idle animations lift Rayquaza's coil about a block),
 * so the posed model is measured: the lowest solid point (fin planes ignored) within the pedestal column is seated on the
 * pedestal, and the front tip of the mouth cubes becomes the fountain jet origin.
 * Verified offline against the real Magikarp/Rayquaza geometry and in-game screenshots.
 */
class StatueRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : BlockEntityRenderer<StatueBlockEntity> {
    /** Per-statue model state; rebuilt when species/aspects/pose change (compared field by field, no per-frame strings). */
    private class Cache(val species: String, val aspectsText: String, val pose: String, val id: ResourceLocation,
                        val form: com.cobblemon.mod.common.pokemon.Species, val state: FloatingState, val aspects: Set<String>) {
        val key get() = "$species|$aspectsText|$pose"
        var broken = false
        // Settings the ground/mouth measurement was made for.
        var measured = false
        var mScale = 0F; var mYaw = 0F; var mPitch = 0F; var mRoll = 0F; var mBase = 0F; var mGround = false
        /** Reach of the posed model from the block centre (blocks), for camera culling; 0 = not measured yet. */
        var radius = 0F
        var groundShift = 0F
        var mouth: Vector3f? = null
        var framesSinceMouth = 0
    }

    private val caches = WeakHashMap<StatueBlockEntity, Cache>()

    // 리소스 다시 읽기 때 렌더러가 새로 만들어지므로, 그때 재질 텍스처도 새 리소스로 다시 만든다.
    init { StatueMaterials.clear() }
    private val failed = HashSet<String>()
    private val renderContext = RenderContext().apply {
        put(RenderContext.RENDER_STATE, RenderContext.RenderState.WORLD)
        put(RenderContext.DO_QUIRKS, false)
    }

    override fun render(statue: StatueBlockEntity, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        val level = statue.level ?: return
        val cached = caches[statue]
        val cache = if (cached != null && cached.species == statue.species() && cached.aspectsText == statue.aspects() && cached.pose == statue.pose()) cached
        else {
            val key = "${statue.species()}|${statue.aspects()}|${statue.pose()}"
            if (key in failed) return
            val id = ResourceLocation.tryParse(statue.species()) ?: return
            val species = PokemonSpecies.getByIdentifier(id) ?: return
            val aspects = statue.aspects().split(',').filter(String::isNotBlank).toSet()
            Cache(statue.species(), statue.aspects(), statue.pose(), id, species, FloatingState().also { it.currentAspects = aspects }, aspects)
                .also { caches[statue] = it }
        }
        if (cache.broken || !inView(statue, cache)) return
        val id = cache.id
        val species = cache.form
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

            val modelScale = species.getForm(cache.aspects).baseScale * statue.scale()
            val base = StatueBlock.modelBase(statue.blockState)
            if (!cache.measured || cache.mScale != statue.scale() || cache.mYaw != statue.yaw() || cache.mPitch != statue.pitch() ||
                cache.mRoll != statue.roll() || cache.mBase != base || cache.mGround != statue.autoGround()) {
                cache.measured = true
                cache.mScale = statue.scale(); cache.mYaw = statue.yaw(); cache.mPitch = statue.pitch()
                cache.mRoll = statue.roll(); cache.mBase = base; cache.mGround = statue.autoGround()
                measure(model, statue, base, modelScale, cache, ground = true)
            } else if (statue.animated() && ++cache.framesSinceMouth >= 5) {
                // The ground stays fixed (no bobbing statue); only the moving mouth is followed.
                measure(model, statue, base, modelScale, cache, ground = false)
            }
            publishMouth(statue, cache)

            transform(pose, statue, base + cache.groundShift, modelScale, withOffset = true)
            val material = MATERIALS[statue.material()]
            val speciesTexture = VaryingModelRepository.getTexture(id, state)
            // 재질은 포켓몬 텍스처의 투명 영역을 그대로 따른다 (투명 파츠가 판처럼 칠해지지 않게).
            val texture = material?.let { StatueMaterials.masked(speciesTexture, it) ?: it } ?: speciesTexture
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
            failed += cache.key
            cache.broken = true
            Wagyumon.LOGGER.warn("포켓몬 석상 모델을 그릴 수 없습니다: {}", cache.key, e)
        } finally {
            pose.popPose()
        }
    }

    /** Block-relative placement: offsets are statue-relative (x = right, y = up, z = forward). */
    private fun transform(pose: PoseStack, statue: StatueBlockEntity, y: Float, modelScale: Float, withOffset: Boolean) {
        val radians = statue.yaw() * Mth.DEG_TO_RAD
        val forwardX = -Mth.sin(radians); val forwardZ = Mth.cos(radians)
        val ox = if (withOffset) statue.offsetX() else 0F
        val oy = if (withOffset) statue.offsetY() else 0F
        val oz = if (withOffset) statue.offsetZ() else 0F
        pose.translate(0.5 + (-forwardZ * ox + forwardX * oz), (y + oy).toDouble(), 0.5 + (forwardX * ox + forwardZ * oz))
        pose.mulPose(Axis.YP.rotationDegrees(180F - statue.yaw()))
        pose.mulPose(Axis.XP.rotationDegrees(statue.pitch()))
        pose.mulPose(Axis.ZP.rotationDegrees(statue.roll()))
        pose.scale(-1F, -1F, 1F)
        pose.scale(modelScale, modelScale, modelScale)
        pose.translate(0.0, -1.501, 0.0)
    }

    /** Walks every posed cube once (on settings change) to find the contact height and mouth tip. */
    private fun measure(model: PosableModel, statue: StatueBlockEntity, base: Float, modelScale: Float, cache: Cache, ground: Boolean) {
        cache.framesSinceMouth = 0
        val root = model.rootPart as? ModelPart ?: run { cache.groundShift = 0F; cache.mouth = null; return }
        val stack = PoseStack()
        transform(stack, statue, base, modelScale, withOffset = false)
        // Cobblemon models face -Z in model space.
        val forward = stack.last().pose().transformDirection(Vector3f(0F, 0F, -1F)).normalize()
        val points = ArrayList<Vector3f>(1024)
        val solidPoints = ArrayList<Vector3f>(1024)
        val mouthPoints = ArrayList<Vector3f>()
        val headPoints = ArrayList<Vector3f>()
        root.visit(stack) { posed, path, _, cube ->
            val bone = path.lowercase()
            val target = when {
                MOUTH_KEYS.any { it in bone } -> mouthPoints
                "head" in bone -> headPoints
                else -> null
            }
            // Zero-thickness planes (fins, whiskers) are thin decorations; resting on one leaves the body floating.
            val solid = cube.maxX - cube.minX > 0.01F && cube.maxY - cube.minY > 0.01F && cube.maxZ - cube.minZ > 0.01F
            for (x in floatArrayOf(cube.minX, cube.maxX)) for (y in floatArrayOf(cube.minY, cube.maxY)) for (z in floatArrayOf(cube.minZ, cube.maxZ)) {
                val point = posed.pose().transformPosition(Vector3f(x / 16F, y / 16F, z / 16F))
                points += point
                if (solid) solidPoints += point
                target?.add(point)
            }
        }
        if (points.isEmpty()) return
        if (ground) {
            // Culling reach: farthest posed point from the block centre, plus the statue offset and some slack for animation.
            val reach = points.maxOf { p -> Vector3f(p).sub(0.5F, base, 0.5F).length() }
            cache.radius = reach + abs(statue.offsetX()) + abs(statue.offsetY()) + abs(statue.offsetZ()) + 1.5F
            // Lowest point inside a 1.5-block column over the pedestal (a dragon's coil, not its far tail tip).
            val column = solidPoints.ifEmpty { points }.filter { abs(it.x - 0.5F) <= 0.75F && abs(it.z - 0.5F) <= 0.75F }.ifEmpty { solidPoints.ifEmpty { points } }
            cache.groundShift = if (statue.autoGround()) base - column.minOf { it.y } else 0F
        }
        val tipSource = mouthPoints.ifEmpty { headPoints }
        cache.mouth = if (tipSource.isEmpty()) null else {
            val front = tipSource.maxOf { it.dot(forward) }
            val tip = tipSource.filter { it.dot(forward) > front - 0.15F }
            Vector3f(tip.sumOf { it.x.toDouble() }.toFloat(), tip.sumOf { it.y.toDouble() }.toFloat(), tip.sumOf { it.z.toDouble() }.toFloat())
                .div(tip.size.toFloat())
        }
    }

    /** Hands the measured mouth (with ground shift and statue offset applied) to the jet emitter. */
    private fun publishMouth(statue: StatueBlockEntity, cache: Cache) {
        val mouth = cache.mouth ?: run { statue.setMouth(Float.NaN, Float.NaN, Float.NaN); return }
        val radians = statue.yaw() * Mth.DEG_TO_RAD
        val forwardX = -Mth.sin(radians); val forwardZ = Mth.cos(radians)
        val ox = statue.offsetX(); val oz = statue.offsetZ()
        statue.setMouth(mouth.x + (-forwardZ * ox + forwardX * oz), mouth.y + cache.groundShift + statue.offsetY(),
            mouth.z + (forwardX * ox + forwardZ * oz))
    }

    /**
     * Large models (Rayquaza) stick far out of the block, so vanilla's block-box frustum test is off
     * ([shouldRenderOffScreen]); instead the measured model sphere is tested against a slightly widened view cone.
     */
    private fun inView(statue: StatueBlockEntity, cache: Cache): Boolean {
        val r = cache.radius
        if (r <= 0F) return true // not measured yet
        val pos = statue.blockPos
        return com.wagyumon.client.render.ViewCull.visible(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, r.toDouble())
    }

    // Large models (Rayquaza) stick far out of the block, so don't frustum-cull by the block box (see [inView]).
    override fun shouldRenderOffScreen(statue: StatueBlockEntity) = true
    override fun getViewDistance() = 64

    private companion object {
        val MOUTH_KEYS = listOf("muzzle", "jaw", "mouth", "lip", "beak")
        val MATERIALS: Map<String, ResourceLocation> = mapOf(
            "stone" to "stone", "marble" to "quartz_block_side", "gold" to "gold_block",
            "bronze" to "copper_block", "jade" to "oxidized_copper", "obsidian" to "obsidian",
        ).mapValues { ResourceLocation.withDefaultNamespace("textures/block/${it.value}.png") }
    }
}
