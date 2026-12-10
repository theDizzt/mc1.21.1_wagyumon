package com.wagyumon.client.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.gui.drawProfilePokemon
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState
import com.cobblemon.mod.common.entity.PoseType
import com.cobblemon.mod.common.pokemon.RenderablePokemon
import com.mojang.blaze3d.platform.Lighting
import com.mojang.math.Axis
import com.wagyumon.Wagyumon
import com.wagyumon.feature.card.CardStyle
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.model.geom.ModelLayers
import net.minecraft.client.model.geom.ModelPart
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import org.joml.Quaternionf

/** 카드 배경 한 벌: 바탕, 줄무늬 4색, 아래 띠(선·그라데이션), 줄무늬 각도. */
class CardTheme(val base: Int, val stripes: IntArray, val line: Int, val bandTop: Int, val bandBottom: Int, val angle: Float)

/** 파트너 포켓몬 사진: 렌더 상태를 화면이 살아 있는 동안 유지한다. */
class CardPartner(val pokemon: RenderablePokemon) {
    val state = FloatingState().also { it.currentAspects = pokemon.aspects }
    var failed = false

    companion object {
        fun of(species: String, aspects: Collection<String>): CardPartner? {
            if (species.isEmpty()) return null
            val id = ResourceLocation.tryParse(species) ?: return null
            val s = PokemonSpecies.getByIdentifier(id) ?: return null
            return CardPartner(RenderablePokemon(s, aspects.toSet(), ItemStack.EMPTY))
        }
    }
}

/** 앞면에 필요한 값. */
class CardFront(
    val name: String,
    val jersey: Int,
    val design: Int,
    val pose: Int,
    val skin: PlayerSkin,
    val partner: CardPartner?,
    val signature: SignatureTexture?,
    val signatureHint: Boolean,
    /** [com.wagyumon.feature.card.CardRole] 번호 */
    val role: Int = 0,
)

/** 트레이너 카드 앞면 그리기 (카드 화면과 꾸미기 미리보기가 같이 쓴다). 좌표는 0..W, 0..H. */
object CardArt {
    const val W = 160
    const val H = 200
    /** 요약 화면(66px 틀)은 2.0 */
    private const val PARTNER_SCALE = 2.3f

    private fun c(v: Long) = v.toInt()

    val THEMES = listOf(
        CardTheme(c(0xFF3FB8D8), intArrayOf(c(0xFF66D3EA), c(0xFFF4FBFF), c(0xFF2F86CF), c(0xFFE9628E)), c(0xFF46D67E), c(0xFF7A3299), c(0xFF3B1758), -28f),
        CardTheme(c(0xFFF7905A), intArrayOf(c(0xFFFFB86B), c(0xFFFFF3D6), c(0xFFF0607A), c(0xFFFFD84D)), c(0xFFFFE066), c(0xFFB8325A), c(0xFF5E1735), -24f),
        CardTheme(c(0xFF4FB874), intArrayOf(c(0xFF7ED68F), c(0xFFF1FFE8), c(0xFF2F8F5A), c(0xFFC8E86B)), c(0xFFF2E35A), c(0xFF27674A), c(0xFF123526), -32f),
        CardTheme(c(0xFF27306B), intArrayOf(c(0xFF3A458F), c(0xFFB9C3FF), c(0xFF1A1F4D), c(0xFF8A5CD8)), c(0xFFFFD45C), c(0xFF4B2C86), c(0xFF140E33), -20f),
        CardTheme(c(0xFFF6A9C4), intArrayOf(c(0xFFFFC9DA), c(0xFFFFFFFF), c(0xFFF07FA8), c(0xFFFFE3EC)), c(0xFFFFFFFF), c(0xFFD9507F), c(0xFF8A2550), -30f),
        CardTheme(c(0xFFF5C93A), intArrayOf(c(0xFFFFDF5E), c(0xFF2A2A2A), c(0xFFF0B020), c(0xFFFFF5C2)), c(0xFF2A2A2A), c(0xFF3A3A3A), c(0xFF141414), -40f),
        CardTheme(c(0xFF9AA0A8), intArrayOf(c(0xFFB9BEC5), c(0xFFF2F3F5), c(0xFF7D838C), c(0xFFDADDE1)), c(0xFFFFFFFF), c(0xFF4A4E55), c(0xFF1E2024), -28f),
    )

    fun theme(design: Int) = THEMES[design.coerceIn(0, THEMES.size - 1)]

    private val models = HashMap<Boolean, PlayerModel<LivingEntity>>()
    private fun model(slim: Boolean) = models.getOrPut(slim) {
        PlayerModel(Minecraft.getInstance().entityModels.bakeLayer(if (slim) ModelLayers.PLAYER_SLIM else ModelLayers.PLAYER), slim)
    }

    private val profiles = HashMap<Pair<java.util.UUID, String>, com.mojang.authlib.GameProfile>()

    /** 접속 중이면 탭 목록의 스킨, 아니면 서버가 보낸 textures 값으로 받은 스킨, 그것도 없으면 기본 스킨. */
    fun skin(owner: java.util.UUID, textures: String): PlayerSkin {
        val mc = Minecraft.getInstance()
        mc.connection?.getPlayerInfo(owner)?.skin?.let { return it }
        if (textures.isEmpty()) return net.minecraft.client.resources.DefaultPlayerSkin.get(owner)
        val profile = profiles.getOrPut(owner to textures) {
            com.mojang.authlib.GameProfile(owner, "card").also {
                it.properties.put("textures", com.mojang.authlib.properties.Property("textures", textures))
            }
        }
        return mc.skinManager.getInsecureSkin(profile)
    }

    fun bold(text: String): Component =
        Component.literal(text).withStyle { it.withFont(com.wagyumon.client.font.WagyumonFonts.BOLD) }

    fun background(g: GuiGraphics, t: CardTheme) {
        val pose = g.pose()
        g.fill(0, 0, W, H, t.base)
        pose.pushPose()
        pose.translate(W / 2f, H / 2f, 0f)
        pose.mulPose(Axis.ZP.rotationDegrees(t.angle))
        var x = -260
        while (x < 260) {
            g.fill(x, -220, x + 11, 220, t.stripes[0])
            g.fill(x + 11, -220, x + 14, 220, t.stripes[1])
            g.fill(x + 14, -220, x + 24, 220, t.stripes[2])
            g.fill(x + 24, -220, x + 28, 220, t.stripes[3])
            x += 28
        }
        pose.popPose()
    }

    /** 앞면 전체. [ticks] 는 파트너 대기 동작용 시간. */
    fun front(g: GuiGraphics, font: Font, f: CardFront, ticks: Float) {
        val t = theme(f.design)
        val pose = g.pose()
        background(g, t)
        g.drawString(font, bold("WAGYUMON"), W - 6 - font.width(bold("WAGYUMON")), 6, -1, true)
        g.drawString(font, bold("TRAINER CARD"), 6, 6, -1, true)

        // 사진: 파트너가 있으면 플레이어는 왼쪽, 포켓몬은 오른쪽.
        val partner = f.partner?.takeUnless { it.failed }
        if (partner != null) {
            player(g, f.skin, f.pose, W * 0.36f, 168f, 64f)
            partner(g, partner, W * 0.72f, 56f, ticks)
        } else player(g, f.skin, f.pose, W / 2f, 184f, 80f)

        // 아래 띠: 선 + 그라데이션, 살짝 기울임.
        pose.pushPose()
        pose.translate(0f, H - 44f, 300f)
        pose.mulPose(Axis.ZP.rotationDegrees(-7f))
        g.fill(-30, -3, W + 40, 0, t.line)
        g.fillGradient(-30, 0, W + 40, 80, t.bandTop, t.bandBottom)
        pose.popPose()

        pose.pushPose()
        pose.translate(0f, 0f, 310f)
        if (f.signature != null) f.signature.draw(g, W - 104, H - 108, 96, 36)
        else if (f.signatureHint) g.drawString(font, "서명 없음", W - 56 - font.width("서명 없음") / 2, H - 92, 0xCCFFFFFF.toInt(), true)

        if (f.role != com.wagyumon.feature.card.CardRole.NONE) roleEmblem(g, font, f.role, 18, 31)

        val number = if (f.jersey >= 0) f.jersey.toString() else "--"
        pose.pushPose()
        pose.translate(7f, H - 31f, 0f)
        pose.scale(3f, 3f, 1f)
        g.drawString(font, bold(number), 0, 0, -1, true)
        pose.popPose()
        val name = font.plainSubstrByWidth(f.name, 68)
        g.drawString(font, bold(name), W - 7 - font.width(bold(name)), H - 14, -1, true)
        pose.popPose()
    }

    private fun disc(g: GuiGraphics, cx: Int, cy: Int, r: Int, color: Int) {
        for (dy in -r..r) {
            val h = kotlin.math.sqrt((r * r - dy * dy).toDouble() + r * 0.8).toInt()
            g.fill(cx - h, cy + dy, cx + h + 1, cy + dy + 1, color)
        }
    }

    /**
     * 개발자/기여자 심볼: 왼쪽 위 원형 엠블럼 + 칭호 글자.
     * 개발자 = 금색 테두리에 "</>", 기여자 = 민트색 테두리에 반짝이 별.
     */
    fun roleEmblem(g: GuiGraphics, font: Font, role: Int, cx: Int, cy: Int) {
        val developer = role == com.wagyumon.feature.card.CardRole.DEVELOPER
        val ring = if (developer) c(0xFFFFD54A) else c(0xFF7FE3C9)
        val inner = if (developer) c(0xFF2B2140) else c(0xFF1F3B4D)
        disc(g, cx + 1, cy + 2, 11, 0x55000000)
        disc(g, cx, cy, 11, ring)
        disc(g, cx, cy, 9, inner)
        disc(g, cx - 3, cy - 4, 2, 0x33FFFFFF)
        if (developer) {
            val glyph = Component.literal("</>")
            g.pose().pushPose()
            g.pose().translate(cx.toFloat(), cy - 3f, 0f)
            g.pose().scale(0.8f, 0.8f, 1f)
            g.drawString(font, glyph, -font.width(glyph) / 2, 0, ring, false)
            g.pose().popPose()
        } else {
            // 네 갈래 반짝이 별
            for (d in -7..7) {
                val w = (7 - kotlin.math.abs(d)) / 3
                g.fill(cx - w, cy + d, cx + w + 1, cy + d + 1, ring)
                g.fill(cx + d, cy - w, cx + d + 1, cy + w + 1, ring)
            }
            g.fill(cx, cy, cx + 1, cy + 1, -1)
        }
        val title = bold(if (developer) "DEVELOPER" else "CONTRIBUTOR")
        g.drawString(font, title, cx + 14, cy - 4, ring, true)
    }

    /** 플레이어 3D 모델. ([x],[feet]) = 발 위치, [scale] = 블록당 픽셀. */
    private fun player(g: GuiGraphics, skin: PlayerSkin, pose: Int, x: Float, feet: Float, scale: Float) {
        val m = model(skin.model() == PlayerSkin.Model.SLIM)
        val parts = listOf(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg, m.jacket, m.rightSleeve, m.leftSleeve, m.rightPants, m.leftPants)
        parts.forEach(ModelPart::resetPose)
        m.young = false
        m.crouching = false
        m.riding = false
        val yaw = applyPose(m, pose)
        m.hat.copyFrom(m.head); m.jacket.copyFrom(m.body)
        m.rightSleeve.copyFrom(m.rightArm); m.leftSleeve.copyFrom(m.leftArm)
        m.rightPants.copyFrom(m.rightLeg); m.leftPants.copyFrom(m.leftLeg)

        val stack = g.pose()
        stack.pushPose()
        stack.translate(x, feet, 150f)
        stack.scale(scale, scale, -scale)
        stack.mulPose(Axis.YP.rotationDegrees(yaw))
        stack.translate(0f, -1.501f, 0f)
        Lighting.setupForEntityInInventory()
        val buffer = g.bufferSource().getBuffer(RenderType.entityTranslucent(skin.texture()))
        m.renderToBuffer(stack, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY)
        g.flush()
        Lighting.setupFor3DItems()
        stack.popPose()
    }

    /** 포즈별 팔·머리 각도. 돌려주는 값은 몸 전체를 돌릴 각도(도). */
    private fun applyPose(m: PlayerModel<LivingEntity>, pose: Int): Float {
        val pi = Math.PI.toFloat()
        when (pose) {
            1 -> { // 손 흔들기
                m.rightArm.zRot = 2.5f; m.rightArm.xRot = -0.2f
                m.leftArm.zRot = -0.12f
                m.head.zRot = -0.08f
                return 18f
            }
            2 -> { // 만세
                m.rightArm.zRot = 2.7f; m.leftArm.zRot = -2.7f
                m.head.xRot = -0.15f
                return 0f
            }
            3 -> { // 볼 던지기
                m.rightArm.xRot = -2.4f; m.rightArm.zRot = 0.3f
                m.leftArm.xRot = 0.6f; m.leftArm.zRot = -0.2f
                m.rightLeg.xRot = 0.35f; m.leftLeg.xRot = -0.35f
                return 32f
            }
            4 -> { // 가리키기
                m.rightArm.xRot = -pi / 2; m.rightArm.yRot = -0.35f
                m.leftArm.zRot = -0.1f
                m.head.yRot = -0.3f
                return 28f
            }
            5 -> { // 허리에 손
                m.rightArm.zRot = 0.75f; m.rightArm.xRot = -0.25f
                m.leftArm.zRot = -0.75f; m.leftArm.xRot = -0.25f
                return 12f
            }
            6 -> { // 갸웃
                m.head.zRot = 0.3f
                m.rightArm.zRot = 0.08f; m.leftArm.zRot = -0.08f
                return -20f
            }
            else -> { // 기본
                m.rightArm.zRot = 0.1f; m.leftArm.zRot = -0.1f
                return 20f
            }
        }
    }

    /** 파트너 포켓몬. Cobblemon 요약 화면과 같은 방식: ([x],[y]) = 틀 위쪽 가운데(틀 위 10px), 틀 크기 약 33×[PARTNER_SCALE]. */
    private fun partner(g: GuiGraphics, p: CardPartner, x: Float, y: Float, ticks: Float) {
        val stack = g.pose()
        stack.pushPose()
        try {
            stack.translate(x, y, 150f)
            stack.scale(PARTNER_SCALE, PARTNER_SCALE, PARTNER_SCALE)
            p.state.updateAge(ticks.toInt())
            p.state.updatePartialTicks(ticks - ticks.toInt())
            drawProfilePokemon(
                renderablePokemon = p.pokemon,
                matrixStack = stack,
                rotation = Quaternionf().rotationXYZ(Math.toRadians(13.0).toFloat(), Math.toRadians(-35.0).toFloat(), 0f),
                poseType = PoseType.PROFILE,
                state = p.state,
                partialTicks = ticks - ticks.toInt(),
            )
            g.flush()
        } catch (e: Exception) {
            p.failed = true
            Wagyumon.LOGGER.warn("트레이너 카드 파트너 포켓몬을 그릴 수 없습니다: {}", p.pokemon.species.resourceIdentifier, e)
        } finally {
            stack.popPose()
        }
    }

    fun designName(i: Int) = CardStyle.DESIGNS.getOrElse(i) { CardStyle.DESIGNS[0] }
    fun poseName(i: Int) = CardStyle.POSES.getOrElse(i) { CardStyle.POSES[0] }
}
