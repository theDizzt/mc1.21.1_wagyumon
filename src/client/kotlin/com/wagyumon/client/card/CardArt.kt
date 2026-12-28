package com.wagyumon.client.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.render.models.blockbench.repository.RenderContext
import com.cobblemon.mod.common.client.render.models.blockbench.repository.VaryingModelRepository
import com.mojang.blaze3d.systems.RenderSystem
import org.lwjgl.opengl.GL11
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.Items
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

/** 카드 배경 한 벌: 바탕, 줄무늬 4색, 아래 띠(선·그라데이션), 줄무늬 각도. */
class CardTheme(val base: Int, val stripes: IntArray, val line: Int, val bandTop: Int, val bandBottom: Int, val angle: Float)

/** 파트너 포켓몬 사진: 렌더 상태를 화면이 살아 있는 동안 유지한다. */
class CardPartner(val pokemon: RenderablePokemon) {
    val state = FloatingState().also { it.currentAspects = pokemon.aspects }
    var failed = false
    /** Measured model box for [CardArt.partner] fitHeight: (minX, maxX, top, bottom) in blocks at scale 1, or null. */
    internal var bounds: FloatArray? = null
    internal var boundsYaw = Float.NaN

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
    val frame: Int = 0,
    val signPos: Int = 0,
    val signColor: Int = 0,
    /** 드래그로 옮긴 서명 왼쪽 위 / 파트너 발 위치 (카드 좌표, [CardStyle.AUTO] = 프리셋·기본) */
    val signX: Int = CardStyle.AUTO,
    val signY: Int = CardStyle.AUTO,
    val partnerX: Int = CardStyle.AUTO,
    val partnerY: Int = CardStyle.AUTO,
    /** 파트너 크기 % */
    val partnerScale: Int = 100,
    /** 등번호·이름 뒤 아래 띠 */
    val band: Boolean = true,
)

/** 트레이너 카드 앞면 그리기 (카드 화면과 꾸미기 미리보기가 같이 쓴다). 좌표는 0..W, 0..H. */
object CardArt {
    const val W = 160
    const val H = 200
    /** 파트너와 함께 찍을 때 블록당 픽셀 (트레이너 키 1.8블록 ≈ 115px). */
    private const val PHOTO_SCALE = 64f

    private fun c(v: Long) = v.toInt()

    /** 패턴 디자인(0~6)의 색. */
    private val PATTERNS = listOf(
        CardTheme(c(0xFF3FB8D8), intArrayOf(c(0xFF66D3EA), c(0xFFF4FBFF), c(0xFF2F86CF), c(0xFFE9628E)), c(0xFF46D67E), c(0xFF7A3299), c(0xFF3B1758), -28f),
        CardTheme(c(0xFFF7905A), intArrayOf(c(0xFFFFB86B), c(0xFFFFF3D6), c(0xFFF0607A), c(0xFFFFD84D)), c(0xFFFFE066), c(0xFFB8325A), c(0xFF5E1735), -24f),
        CardTheme(c(0xFF4FB874), intArrayOf(c(0xFF7ED68F), c(0xFFF1FFE8), c(0xFF2F8F5A), c(0xFFC8E86B)), c(0xFFF2E35A), c(0xFF27674A), c(0xFF123526), -32f),
        CardTheme(c(0xFF27306B), intArrayOf(c(0xFF3A458F), c(0xFFB9C3FF), c(0xFF1A1F4D), c(0xFF8A5CD8)), c(0xFFFFD45C), c(0xFF4B2C86), c(0xFF140E33), -20f),
        CardTheme(c(0xFFF6A9C4), intArrayOf(c(0xFFFFC9DA), c(0xFFFFFFFF), c(0xFFF07FA8), c(0xFFFFE3EC)), c(0xFFFFFFFF), c(0xFFD9507F), c(0xFF8A2550), -30f),
        CardTheme(c(0xFFF5C93A), intArrayOf(c(0xFFFFDF5E), c(0xFF2A2A2A), c(0xFFF0B020), c(0xFFFFF5C2)), c(0xFF2A2A2A), c(0xFF3A3A3A), c(0xFF141414), -40f),
        CardTheme(c(0xFF9AA0A8), intArrayOf(c(0xFFB9BEC5), c(0xFFF2F3F5), c(0xFF7D838C), c(0xFFDADDE1)), c(0xFFFFFFFF), c(0xFF4A4E55), c(0xFF1E2024), -28f),
    )

    /** 패턴 외 디자인의 대표색 (바탕, 강조) — 띠·뒷면 머리띠·카드첩 색에 쓴다. CardStyle.DESIGN_LIST 7번부터 같은 순서. */
    private val SCENES = listOf(
        // 시설물
        0xFFE5484D to 0xFFFFFFFF, 0xFF3D7BD9 to 0xFFFFFFFF, 0xFF39404F to 0xFFFFC94A, 0xFF2A2350 to 0xFFFFD45C,
        0xFFDDE6EE to 0xFF3D8BE0, 0xFF3E9A4C to 0xFFFFFFFF,
        // 자연
        0xFF3E8F4E to 0xFFC8E86B, 0xFF2A8BD1 to 0xFFFFFFFF, 0xFF5BB4F0 to 0xFFFFFFFF, 0xFFF08A5D to 0xFFFFD36B,
        0xFFC9DDF0 to 0xFFFFFFFF, 0xFFE6B566 to 0xFFFFF0C2, 0xFF141A3D to 0xFFFFF0A8, 0xFF3B2D26 to 0xFF8FE3FF, 0xFFF7C6D6 to 0xFFFFFFFF,
        // 크로마키
        0xFF00B140 to 0xFFFFFFFF, 0xFF0047BB to 0xFFFFFFFF, 0xFFFF00FF to 0xFFFFFFFF,
        // 단색
        0xFFFFFFFF to 0xFF2F86CF, 0xFF141414 to 0xFFFFFFFF,
    ).map { (a, b) -> c(a) to c(b) }

    /** 타입 색 (CardStyle.TYPES 순서) */
    private val TYPE_COLORS = listOf(0xFFA8A77A, 0xFFEE8130, 0xFF6390F0, 0xFF7AC74C, 0xFFF7D02C, 0xFF96D9D6, 0xFFC22E28, 0xFFA33EA1,
        0xFFE2BF65, 0xFFA98FF3, 0xFFF95587, 0xFFA6B91A, 0xFFB6A136, 0xFF735797, 0xFF6F35FC, 0xFF705746, 0xFFB7B7CE, 0xFFD685AD).map(::c)

    private const val SCENE_START = 7
    private val TYPE_START get() = SCENE_START + SCENES.size

    fun darken(color: Int, k: Float): Int {
        fun ch(s: Int) = (((color shr s) and 255) * (1 - k)).toInt().coerceIn(0, 255)
        return (color and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
    fun lighten(color: Int, k: Float): Int {
        fun ch(s: Int) = (((color shr s) and 255) + (255 - ((color shr s) and 255)) * k).toInt().coerceIn(0, 255)
        return (color and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun sceneTheme(base: Int, accent: Int) = CardTheme(base,
        intArrayOf(lighten(base, 0.2f), accent, darken(base, 0.25f), accent), accent, darken(base, 0.45f), darken(base, 0.75f), -28f)

    /** 디자인 번호의 색 묶음 (아래 띠, 뒷면 머리띠, 카드첩). */
    private val travelStart get() = TYPE_START + TYPE_COLORS.size
    private val travel = listOf(
        sceneTheme(c(0xFFA96522), c(0xFFFFDF74)), sceneTheme(c(0xFF225483), c(0xFFFFDB9B)),
        sceneTheme(c(0xFF246775), c(0xFF86FFDC)), sceneTheme(c(0xFF593B98), c(0xFFFFACDE))
    )

    fun theme(design: Int): CardTheme = when {
        design in PATTERNS.indices -> PATTERNS[design]
        design - SCENE_START in SCENES.indices -> SCENES[design - SCENE_START].let { (b, a) ->
            if (b == c(0xFFFFFFFF)) CardTheme(b, intArrayOf(b, a, c(0xFFE9EEF3), a), a, c(0xFF6B7380), c(0xFF353A44), -28f) else sceneTheme(b, a)
        }
        design - TYPE_START in TYPE_COLORS.indices -> sceneTheme(TYPE_COLORS[design - TYPE_START], c(0xFFFFFFFF))
        design - travelStart in travel.indices -> travel[design - travelStart]
        else -> PATTERNS[0]
    }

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

    fun jerseyLabel(number: Int): Component =
        Component.literal(if (number >= 0) number.toString() else "--")
            .withStyle { it.withFont(com.wagyumon.client.font.WagyumonFonts.NUMBER) }

    fun bold(text: String): Component =
        Component.literal(text).withStyle { it.withFont(com.wagyumon.client.font.WagyumonFonts.BOLD) }

    /** 디자인 번호의 배경 전체 (0..W, 0..H). */
    fun background(g: GuiGraphics, design: Int, ticks: Float = 0f) {
        when {
            design in PATTERNS.indices -> stripes(g, PATTERNS[design])
            design - SCENE_START in SCENES.indices -> CardScenes.draw(g, design - SCENE_START, ticks)
            design - TYPE_START in TYPE_COLORS.indices -> CardScenes.type(g, TYPE_COLORS[design - TYPE_START], design - TYPE_START)
            design - travelStart in travel.indices -> CardScenes.travel(g, design - travelStart, ticks)
            else -> stripes(g, PATTERNS[0])
        }
    }

    private fun stripes(g: GuiGraphics, t: CardTheme) {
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

    fun drawJersey(g: GuiGraphics, font: Font, label: Component, theme: CardTheme, scale: Float) {
        val pose = g.pose()
        pose.pushPose()
        pose.scale(scale, scale, 1f)
        fun layer(x: Float, y: Float, color: Int) {
            pose.pushPose()
            pose.translate(x, y, 0f)
            g.drawString(font, label, 0, 0, color, false)
            pose.popPose()
        }
        val edge = darken(theme.bandBottom, 0.58f)
        val stroke = maxOf(0.32f, 0.5f / scale)
        for (i in -1..1) {
            layer(i * stroke, -stroke, edge)
            layer(i * stroke, stroke, edge)
            layer(i * stroke + 0.18f, stroke + 0.46f, edge)
        }
        layer(-stroke, 0f, edge)
        layer(stroke, 0f, edge)
        layer(0.16f, 0.46f, lighten(theme.line, 0.18f))
        layer(0f, 0.2f, darken(theme.bandBottom, 0.25f))
        layer(0f, 0f, -1)
        pose.popPose()
    }

    /** 앞면 전체. [ticks] 는 배경·프레임 효과용 시간 (파트너는 움직이지 않는 사진으로 그린다). */
    fun front(g: GuiGraphics, font: Font, f: CardFront, ticks: Float) {
        val t = theme(f.design)
        val pose = g.pose()
        background(g, f.design, ticks)

        // 사진: 파트너는 트레이너 뒤쪽에 실제 크기(같은 블록당 픽셀)로 선다. 깊이를 비워 트레이너가 항상 앞에 그려지게 한다.
        val partner = f.partner?.takeUnless { it.failed }
        if (partner != null) {
            val (px, py) = partnerFeet(f)
            partner(g, partner, px, py, PHOTO_SCALE * f.partnerScale / 100f, 0f)
            g.flush()
            RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
            player(g, f.skin, f.pose, W * 0.38f, 172f, PHOTO_SCALE)
        } else player(g, f.skin, f.pose, W / 2f, 184f, 80f)

        // 아래 띠: 선 + 그라데이션, 살짝 기울임. (꾸미기에서 끌 수 있다)
        if (f.band) {
            pose.pushPose()
            pose.translate(0f, H - 44f, 300f)
            pose.mulPose(Axis.ZP.rotationDegrees(-7f))
            g.fill(-30, -3, W + 40, 0, t.line)
            g.fillGradient(-30, 0, W + 40, 80, t.bandTop, t.bandBottom)
            g.fill(-30, 1, W + 40, 2, 0x66FFFFFF)
            pose.translate(96f, 5f, 0f)
            pose.mulPose(Axis.ZP.rotationDegrees(26f))
            for (i in 0..2) {
                val x = i * 12
                g.fill(x, 0, x + 8, 64, 0x1FFFFFFF)
                g.fill(x, 0, x + 8, 2, t.line)
            }
            pose.popPose()
        }

        pose.pushPose()
        pose.translate(0f, 0f, 305f)
        CardFrames.draw(g, f.frame, t, ticks)
        pose.translate(0f, 0f, 5f)
        val (sx, sy) = signSpot(f)
        val ink = com.wagyumon.feature.card.CardStyle.SIGN_COLORS.getOrElse(f.signColor) { com.wagyumon.feature.card.CardStyle.SIGN_COLORS[0] }.second
        if (f.signature != null) f.signature.draw(g, sx, sy, 96, 36, ink, shadow = isLight(ink))
        else if (f.signatureHint) g.drawString(font, "서명 없음", sx + 48 - font.width("서명 없음") / 2, sy + 14, 0xCCFFFFFF.toInt(), true)

        pose.pushPose()
        pose.translate(PAD.toFloat(), H - PAD - 24f, 0f)
        val label = jerseyLabel(f.jersey)
        drawJersey(g, font, label, t, minOf(3f, 56f / font.width(label).coerceAtLeast(1)))
        pose.popPose()
        val name = bold(font.plainSubstrByWidth(f.name, 68))
        val nameWidth = font.width(name).coerceAtLeast(1)
        val nameScale = minOf(1f, 68f / nameWidth)
        pose.pushPose()
        pose.translate(W - PAD - nameWidth * nameScale, H - PAD - 8f, 0f)
        pose.scale(nameScale, nameScale, 1f)
        g.drawString(font, name, 0, 0, -1, true)
        pose.popPose()
        // 개발자/기여자: 이름 위 오른쪽 끝에 작은 아이콘
        if (f.role != com.wagyumon.feature.card.CardRole.NONE) {
            pose.pushPose()
            pose.translate(W - PAD - 6f, H - PAD - 16f, 0f)
            pose.scale(0.5f, 0.5f, 1f)
            roleEmblem(g, font, f.role, 0, 0)
            pose.popPose()
        }
        pose.popPose()
    }

    /** 번호·이름과 카드 가장자리(프레임 포함) 사이 여백 */
    private const val PAD = 14

    const val SIGN_W = 96
    const val SIGN_H = 36

    /** 서명 왼쪽 위 모서리: 직접 옮겼으면 그 자리, 아니면 프리셋. */
    fun signSpot(f: CardFront): Pair<Int, Int> =
        if (f.signX != CardStyle.AUTO) f.signX to f.signY else SIGN_SPOTS.getOrElse(f.signPos) { SIGN_SPOTS[0] }

    /** 파트너 발 위치 (기본: 트레이너 오른쪽 뒤). */
    fun partnerFeet(f: CardFront): Pair<Float, Float> =
        if (f.partnerX != CardStyle.AUTO) f.partnerX.toFloat() to f.partnerY.toFloat() else DEFAULT_PARTNER_X to DEFAULT_PARTNER_Y

    const val DEFAULT_PARTNER_X = W * 0.68f
    const val DEFAULT_PARTNER_Y = 160f

    /** 서명 자리 (왼쪽 위 모서리, 96×36) — CardStyle.SIGN_POSITIONS 순서. */
    private val SIGN_SPOTS = listOf(W - 104 to H - 108, W - 104 to 22, 8 to 46, 8 to H - 108, W / 2 - 48 to H / 2 - 30, W / 2 - 48 to 24)

    private fun isLight(rgb: Int) = ((rgb shr 16 and 255) * 299 + (rgb shr 8 and 255) * 587 + (rgb and 255) * 114) / 1000 > 160

    fun disc(g: GuiGraphics, cx: Int, cy: Int, r: Int, color: Int) {
        com.wagyumon.client.pokedex.DexDraw.disc(g, cx, cy, r, color)
    }

    /**
     * 개발자/기여자 심볼: 원형 엠블럼 (반지름 11, [title] 이면 오른쪽에 칭호 글자).
     * 개발자 = 금색 테두리에 "</>", 기여자 = 민트색 테두리에 반짝이 별.
     */
    fun roleEmblem(g: GuiGraphics, font: Font, role: Int, cx: Int, cy: Int, title: Boolean = false) {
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
        if (title) g.drawString(font, bold(if (developer) "DEVELOPER" else "CONTRIBUTOR"), cx + 14, cy - 4, ring, true)
    }

    /** 플레이어 3D 모델. ([x],[feet]) = 발 위치, [scale] = 블록당 픽셀. [color] ≠ -1 이면 그 색으로 물들인다(실루엣, 손 아이템 없음). */
    fun player(g: GuiGraphics, skin: PlayerSkin, pose: Int, x: Float, feet: Float, scale: Float, color: Int = -1) {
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
        m.renderToBuffer(stack, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, color)
        if (color == -1) held(pose).forEach { (arm, itemId) -> holdItem(g, m, arm, itemId) }
        g.flush()
        Lighting.setupFor3DItems()
        stack.popPose()
    }

    /** 포즈별로 손에 드는 아이템 (팔 → 아이템 ID). 없는 아이템이면 그리지 않는다. */
    private fun held(pose: Int): List<Pair<HumanoidArm, String>> = when (pose) {
        3, 7, 9 -> listOf(HumanoidArm.RIGHT to "cobblemon:poke_ball")
        8 -> listOf(HumanoidArm.LEFT to "cobblemon:pokedex_red")
        else -> emptyList()
    }

    private val items = HashMap<String, ItemStack>()

    /** 마인크래프트 ItemInHandLayer 와 같은 손 위치·방향으로 아이템을 그린다. 지금 pose 는 모델 기준 좌표. */
    private fun holdItem(g: GuiGraphics, m: PlayerModel<LivingEntity>, arm: HumanoidArm, itemId: String) {
        val item = items.getOrPut(itemId) {
            val id = ResourceLocation.tryParse(itemId)
            val found = id?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }
            if (found == null || found == Items.AIR) ItemStack.EMPTY else ItemStack(found)
        }
        if (item.isEmpty) return
        val stack = g.pose()
        val left = arm == HumanoidArm.LEFT
        stack.pushPose()
        m.translateToHand(arm, stack)
        stack.mulPose(Axis.XP.rotationDegrees(-90f))
        stack.mulPose(Axis.YP.rotationDegrees(180f))
        stack.translate((if (left) -1 else 1) / 16f, 0.125f, -0.625f)
        val mc = Minecraft.getInstance()
        mc.itemRenderer.renderStatic(null, item,
            if (left) ItemDisplayContext.THIRD_PERSON_LEFT_HAND else ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
            left, stack, g.bufferSource(), mc.level, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0)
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
            7 -> { // 볼 내밀기: 오른팔을 앞으로 뻗어 몬스터볼을 내민다
                m.rightArm.xRot = -1.35f; m.rightArm.yRot = -0.15f
                m.leftArm.zRot = -0.12f; m.leftArm.xRot = 0.1f
                m.head.xRot = 0.05f
                return 22f
            }
            8 -> { // 도감 보기: 왼손에 든 도감을 내려다본다
                m.leftArm.xRot = -1.0f; m.leftArm.yRot = 0.35f
                m.rightArm.xRot = -0.85f; m.rightArm.yRot = -0.45f
                m.head.xRot = 0.4f; m.head.yRot = 0.1f
                return 15f
            }
            9 -> { // 볼 들고 만세: 오른손의 몬스터볼을 높이 든다
                m.rightArm.xRot = -2.9f; m.rightArm.zRot = 0.15f
                m.leftArm.zRot = -0.25f
                m.head.xRot = -0.2f
                return 10f
            }
            else -> { // 기본
                m.rightArm.zRot = 0.1f; m.leftArm.zRot = -0.1f
                return 20f
            }
        }
    }

    private val pokemonContext = RenderContext().apply {
        put(RenderContext.RENDER_STATE, RenderContext.RenderState.WORLD)
        put(RenderContext.DO_QUIRKS, false)
    }

    /**
     * 파트너 포켓몬을 실제 크기로: 석상·엔티티 렌더러와 같은 방식(종 기본 크기, -1.501 올림)에
     * 플레이어와 같은 블록당 픽셀 [scale] 을 쓴다. ([x],[feet]) = 발 위치. 큰 포켓몬은 카드 밖으로 잘린다.
     */
    /** Posed model box with the same transform as [partner] at scale 1: (minX, maxX, top, bottom), or null without cubes. */
    private fun measure(model: com.cobblemon.mod.common.client.render.models.blockbench.PosableModel, yaw: Float, base: Float): FloatArray? {
        val root = model.rootPart as? net.minecraft.client.model.geom.ModelPart ?: return null
        val stack = com.mojang.blaze3d.vertex.PoseStack()
        stack.scale(1f, 1f, -1f)
        stack.mulPose(Axis.YP.rotationDegrees(yaw))
        stack.scale(base, base, base)
        stack.translate(0f, -1.501f, 0f)
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var top = Float.MAX_VALUE; var bottom = -Float.MAX_VALUE
        val point = org.joml.Vector3f()
        root.visit(stack) { posed, _, _, cube ->
            // Zero-thickness planes (whiskers, effects) are skipped so they do not stretch the box.
            if (cube.maxX - cube.minX <= 0.01f || cube.maxY - cube.minY <= 0.01f || cube.maxZ - cube.minZ <= 0.01f) return@visit
            for (cx in floatArrayOf(cube.minX, cube.maxX)) for (cy in floatArrayOf(cube.minY, cube.maxY)) for (cz in floatArrayOf(cube.minZ, cube.maxZ)) {
                posed.pose().transformPosition(cx / 16f, cy / 16f, cz / 16f, point)
                if (point.x < minX) minX = point.x; if (point.x > maxX) maxX = point.x
                if (point.y < top) top = point.y; if (point.y > bottom) bottom = point.y
            }
        }
        return if (top == Float.MAX_VALUE) null else floatArrayOf(minX, maxX, top, bottom)
    }

    /**
     * [fitHeight] > 0: the model is measured (once) and scaled so its posed height is [fitHeight] blocks, its lowest point
     * on [feet] and its middle on [x] (size comparison), instead of the model's own scale and foot origin.
     */
    fun partner(g: GuiGraphics, p: CardPartner, x: Float, feet: Float, scale: Float, ticks: Float, yaw: Float = -25f, color: Int = -1,
        fitHeight: Float = 0f) {
        val stack = g.pose()
        stack.pushPose()
        try {
            val id = p.pokemon.species.resourceIdentifier
            val state = p.state
            val model = VaryingModelRepository.getPoser(id, state)
            model.context = pokemonContext
            pokemonContext.put(RenderContext.SPECIES, id)
            pokemonContext.put(RenderContext.ASPECTS, p.pokemon.aspects)
            pokemonContext.put(RenderContext.POSABLE_STATE, state)
            if (state.currentModel !== model) {
                state.currentModel = model
                state.setPoseToFirstSuitable(PoseType.STAND)
            }
            state.updateAge(ticks.toInt())
            state.updatePartialTicks(ticks - ticks.toInt())
            model.applyAnimations(null, state, 0f, 0f, ticks, 0f, 0f)

            val base = p.pokemon.species.getForm(p.pokemon.aspects).baseScale
            var drawScale = scale
            var drawX = x
            var drawFeet = feet
            if (fitHeight > 0f) {
                val box = p.bounds?.takeIf { p.boundsYaw == yaw } ?: measure(model, yaw, base)?.also { p.bounds = it; p.boundsYaw = yaw }
                if (box != null) {
                    val height = box[3] - box[2]
                    if (height > 0.01f) drawScale = scale * fitHeight / height
                    // Screen y grows downward like the model's y: bottom (box[3]) lands on the line, middle on x.
                    drawFeet = feet - box[3] * drawScale
                    drawX = x - (box[0] + box[1]) / 2f * drawScale
                }
            }
            stack.translate(drawX, drawFeet, 100f)
            stack.scale(drawScale, drawScale, -drawScale)
            stack.mulPose(Axis.YP.rotationDegrees(yaw))
            stack.scale(base, base, base)
            stack.translate(0f, -1.501f, 0f)
            Lighting.setupForEntityInInventory()
            val buffers = g.bufferSource()
            val buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(VaryingModelRepository.getTexture(id, state)))
            model.withLayerContext(buffers, state, VaryingModelRepository.getLayers(id, state)) {
                model.render(pokemonContext, stack, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, color)
            }
            g.flush()
            Lighting.setupFor3DItems()
            model.setDefault()
        } catch (e: Exception) {
            p.failed = true
            Wagyumon.LOGGER.warn("트레이너 카드 파트너 포켓몬을 그릴 수 없습니다: {}", p.pokemon.species.resourceIdentifier, e)
        } finally {
            stack.popPose()
        }
    }

    fun designName(i: Int) = CardStyle.DESIGN_LIST.getOrElse(i) { CardStyle.DESIGN_LIST[0] }.let { "${it.first} · ${it.second}" }
    fun poseName(i: Int) = CardStyle.POSES.getOrElse(i) { CardStyle.POSES[0] }
}
