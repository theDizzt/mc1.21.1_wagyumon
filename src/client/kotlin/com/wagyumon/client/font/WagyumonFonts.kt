package com.wagyumon.client.font

import com.wagyumon.Wagyumon
import net.fabricmc.fabric.api.resource.ResourceManagerHelper
import net.fabricmc.fabric.api.resource.ResourcePackActivationType
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.PackType
import net.minecraft.server.packs.resources.ResourceManager

/**
 * Wagyumon 글꼴 (SUITE Variable 에서 잘라낸 Wagyumon Sans).
 * 없는 글자(악센트 라틴 문자 등)는 Pretendard Std(wagyumon_fallback_*.ttf) → 바닐라 → unifont 순서로 대체한다.
 *
 * - 기본 글꼴 교체는 내장 리소스팩 `resourcepacks/wagyumon_font` 가 맡는다. 기본으로 켜져 있고,
 *   리소스팩 화면에서 끄면 바닐라 글꼴로 돌아간다.
 * - 굵은 글씨는 [BOLD] 폰트(wght 900)로 그린다 → StyleBoldFontMixin.
 * - 매끈한 출력(선형 필터링, 픽셀 격자 정렬)은 FontTextureMixin / FontPixelSnapMixin.
 * - 두께를 바꾸려면 scripts/make_fonts.py 를 실행한다.
 */
object WagyumonFonts {
    /** 내장 리소스팩 id. 팩 경로는 resourcepacks/<path> */
    private val PACK_ID: ResourceLocation = Wagyumon.id("wagyumon_font")

    @JvmField
    val REGULAR: ResourceLocation = Wagyumon.id("regular")

    @JvmField
    val BOLD: ResourceLocation = Wagyumon.id("bold")

    /**
     * 크게 확대해 그리는 굵은 글씨용 (같은 글꼴·크기 9, oversample 12 로 래스터라이즈).
     * 글자 폭은 [BOLD] 와 같아서 배치는 그대로, 2배 이상 키워도 흐리지 않다.
     */
    @JvmField
    val BOLD_LARGE: ResourceLocation = Wagyumon.id("bold_large")

    /**
     * 숫자·영문 표시용 (K리그 베이직 Medium, Latin·숫자만 잘라 넣음): 트레이너 카드 등번호, 전투 체력 숫자,
     * 도감 번호, 폴사인 "WILD ZONE". 없는 글자는 Wagyumon Sans 굵게. oversample 12 라 크게 키워도 선명하다.
     */
    @JvmField
    val NUMBER: ResourceLocation = Wagyumon.id("number")

    /** 지역 진입 타이틀 글꼴 (K리그 다이나믹 ExtraBold). 폴사인 숫자(pole_number)도 같은 글꼴. */
    @JvmField
    val TITLE: ResourceLocation = Wagyumon.id("title")

    private val DEFAULT_FONT_DEFINITION: ResourceLocation =
        ResourceLocation.withDefaultNamespace("font/default.json")

    /**
     * 기본 글꼴 정의(minecraft:font/default.json)의 최상위가 Wagyumon 글꼴 팩일 때 true.
     * 팩을 끄거나 다른 리소스팩이 기본 글꼴을 덮어쓰면 false 가 되어 굵은 글씨 교체도 멈춘다.
     */
    @JvmField
    @Volatile
    var active: Boolean = false

    fun register() {
        val container = FabricLoader.getInstance().getModContainer(Wagyumon.MOD_ID).orElseThrow()
        val registered = ResourceManagerHelper.registerBuiltinResourcePack(
            PACK_ID, container, Component.literal("Wagyumon Font"), ResourcePackActivationType.DEFAULT_ENABLED,
        )
        if (!registered) Wagyumon.LOGGER.warn("Wagyumon 글꼴 리소스팩을 등록하지 못했습니다")

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
            object : SimpleSynchronousResourceReloadListener {
                override fun getFabricId(): ResourceLocation = Wagyumon.id("font_state")

                override fun onResourceManagerReload(manager: ResourceManager) {
                    val top = manager.getResourceStack(DEFAULT_FONT_DEFINITION).lastOrNull()
                    active = top?.sourcePackId() == PACK_ID.toString()
                    Wagyumon.debug { "기본 글꼴: ${top?.sourcePackId()} (Wagyumon 글꼴 사용: $active)" }
                }
            },
        )
    }
}
