package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.battle.widgets.BattleOptionTile;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wagyumon.client.battle.BattleTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 행동 버튼(싸운다/포켓몬/잡는다/도망간다): 회색 판 텍스처 대신 와규몬 판 + 원래 아이콘만. */
@Mixin(BattleOptionTile.class)
public abstract class BattleOptionTileMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/cobblemon/mod/common/api/gui/GuiUtilsKt;blitk$default"))
    private void wagyumon$tile(PoseStack pose, ResourceLocation texture, Number x, Number y, Number height, Number width,
            Number u, Number v, Number textureWidth, Number textureHeight, Number blitOffset, Number red, Number green,
            Number blue, Number alpha, boolean blend, float scale, int mask, Object marker, Operation<Void> original,
            @Local(argsOnly = true) GuiGraphics graphics) {
        float a = (mask & (1 << 14)) != 0 || alpha == null ? 1f : alpha.floatValue();
        boolean hover = v != null && (mask & (1 << 7)) == 0 && v.floatValue() > 0f;
        BattleTheme.Icon icon = BattleTheme.INSTANCE.icon(texture);
        int ix = x.intValue(), iy = y.intValue(), w = width.intValue(), h = height.intValue();
        BattleTheme.INSTANCE.panel(graphics, ix, iy, w, h, icon.getAccent(), a, hover, true);
        BattleTheme.INSTANCE.drawIcon(graphics, icon, ix + w - BattleTheme.ICON_SIZE - 4, iy + (h - BattleTheme.ICON_SIZE) / 2, a);
    }
}
