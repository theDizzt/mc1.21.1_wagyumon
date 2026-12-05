package com.wagyumon.client.font;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.util.profiling.InactiveProfiler;

import java.util.concurrent.CompletableFuture;

/**
 * Wagyumon TTF 의 oversample 을 GUI 배율에 맞춘다.
 *
 * 글꼴 JSON 의 oversample 은 "GUI 배율 4 기준" 값이다 (본문 4, 타이틀 10 = 4 × 2.5배 크기).
 * 실제로는 값 × 현재 배율 / 4 로 구워서, 1배 크기 글자의 텍셀 하나가 화면 픽셀 하나에 맞게 한다.
 * 텍셀과 픽셀 비가 1.5 처럼 어중간하면 선형 필터링이 표본을 건너뛰어 글자가 깨져 보인다.
 * 배율이 바뀌면(옵션, 창 크기 자동 배율) 글꼴만 다시 불러온다.
 */
public final class FontScale {
    private static volatile int loadedScale = -1;
    private static volatile boolean reloading;

    private FontScale() {}

    /** TrueTypeGlyphProviderDefinition.load 에서 쓰는 oversample. */
    public static float oversample(ResourceLocation file, float configured) {
        if (!"wagyumon".equals(file.getNamespace())) return configured;
        int scale = currentScale();
        loadedScale = scale;
        return Math.max(2f, Math.min(16f, configured * scale / 4f));
    }

    private static int currentScale() {
        Minecraft mc = Minecraft.getInstance();
        Window window = mc == null ? null : mc.getWindow();
        if (window == null) return 4;
        return Math.max(1, (int) Math.round(window.getGuiScale()));
    }

    /** Minecraft.resizeDisplay 끝에서 호출. */
    public static void onResize(Minecraft mc, FontManager fonts) {
        // 전체 리소스 리로드 중이면 그쪽이 새 배율로 굽는다.
        if (loadedScale < 0 || reloading || mc.getOverlay() != null) return;
        if (currentScale() == loadedScale) return;
        reloading = true;
        PreparableReloadListener.PreparationBarrier barrier = new PreparableReloadListener.PreparationBarrier() {
            @Override
            public <T> CompletableFuture<T> wait(T value) {
                return CompletableFuture.completedFuture(value);
            }
        };
        fonts.reload(barrier, mc.getResourceManager(), InactiveProfiler.INSTANCE, InactiveProfiler.INSTANCE,
                        Util.backgroundExecutor(), mc)
                .whenComplete((ignored, error) -> {
                    reloading = false;
                    if (error != null) org.slf4j.LoggerFactory.getLogger("wagyumon").warn("GUI 배율 변경 후 글꼴을 다시 불러오지 못했습니다", error);
                });
    }
}
