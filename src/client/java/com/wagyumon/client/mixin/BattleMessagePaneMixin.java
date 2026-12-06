package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.widgets.BattleMessagePane;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wagyumon.client.battle.BattleHud;
import com.wagyumon.client.battle.BattleTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 배틀 로그: 내 포켓몬 타일 위(왼쪽)로 옮기고, 작게(글자 0.8배·줄 높이 8) 만들며,
 * 틀 텍스처 대신 반투명 판을 그린다. 펼치기 버튼은 판 오른쪽 아래 작은 화살표.
 */
@Mixin(BattleMessagePane.class)
public abstract class BattleMessagePaneMixin {
    private static final int TOGGLE = 5;

    @Shadow(remap = false) private static boolean expanded;

    private static int wagyumon$y() {
        return BattleHud.logY(BattleHud.logHeight(expanded));
    }

    @Inject(method = "getAppropriateX", remap = false, at = @At("HEAD"), cancellable = true)
    private void wagyumon$x(CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(BattleHud.logX());
    }

    @Inject(method = "getAppropriateY", remap = false, at = @At("HEAD"), cancellable = true)
    private void wagyumon$appropriateY(CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(wagyumon$y());
    }

    /** 줄 높이 10 → 8. */
    @ModifyArg(method = "<init>", index = 4, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/ObjectSelectionList;<init>(Lnet/minecraft/client/Minecraft;IIII)V"))
    private static int wagyumon$lineHeight(int itemHeight) {
        return BattleHud.LOG_LINE_HEIGHT;
    }

    /** 글 상자 크기 (원래 153 x 46/92). */
    @Inject(method = "correctSize", remap = false, at = @At("HEAD"), cancellable = true)
    private void wagyumon$correctSize(CallbackInfo callback) {
        AbstractWidget self = (AbstractWidget) (Object) this;
        self.setRectangle(BattleHud.LOG_BOX_WIDTH, BattleHud.logBoxHeight(expanded), BattleHud.logX(), wagyumon$y() + 6);
        callback.cancel();
    }

    @Inject(method = "getRowWidth", at = @At("RETURN"), cancellable = true)
    private void wagyumon$rowWidth(CallbackInfoReturnable<Integer> callback) {
        callback.setReturnValue(BattleHud.LOG_ROW_WIDTH);
    }

    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE", ordinal = 0, remap = false,
            target = "Lcom/cobblemon/mod/common/api/gui/GuiUtilsKt;blitk$default"))
    private void wagyumon$frame(PoseStack pose, ResourceLocation texture, Number x, Number y, Number height, Number width,
            Number u, Number v, Number textureWidth, Number textureHeight, Number blitOffset, Number red, Number green,
            Number blue, Number alpha, boolean blend, float scale, int mask, Object marker, Operation<Void> original,
            @Local(argsOnly = true) GuiGraphics graphics) {
        float a = (mask & (1 << 14)) != 0 || alpha == null ? 1f : alpha.floatValue();
        int px = BattleHud.logX(), py = wagyumon$y(), w = BattleHud.LOG_WIDTH, h = BattleHud.logHeight(expanded);
        BattleTheme.INSTANCE.panel(graphics, px, py, w, h, BattleTheme.LOG, a * 0.85f, false, true);
        // 펼치기 화살표 (▼ 접힘 / ▲ 펼침)
        int tx = px + w - 9, ty = py + h - 9;
        int c = BattleTheme.INSTANCE.argb(a * 0.8f, 0xFFFFFF);
        for (int r = 0; r < 3; r++) {
            int row = expanded ? 2 - r : r;
            graphics.fill(tx + r, ty + 1 + row, tx + TOGGLE - r, ty + 2 + row, c);
        }
    }

    /** 글 상자 클리핑 영역 (스크롤바 포함). */
    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;enableScissor(IIII)V"))
    private void wagyumon$scissor(GuiGraphics graphics, int x0, int y0, int x1, int y1, Operation<Void> original) {
        int px = BattleHud.logX(), py = wagyumon$y() + 6;
        original.call(graphics, px + 3, py, px + BattleHud.LOG_WIDTH - 3, py + BattleHud.logBoxHeight(expanded));
    }

    /** 펼치기 버튼을 새 위치에서 처리한다 (원래 위치는 판 밖이라 눌리지 않음). */
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void wagyumon$toggle(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> callback) {
        int px = BattleHud.logX(), py = wagyumon$y(), w = BattleHud.LOG_WIDTH, h = BattleHud.logHeight(expanded);
        int tx = px + w - 10, ty = py + h - 10;
        if (mouseX >= tx && mouseX < tx + TOGGLE + 2 && mouseY >= ty && mouseY < ty + TOGGLE + 2) {
            expanded = !expanded;
            callback.setReturnValue(true);
        }
    }
}
