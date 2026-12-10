package com.wagyumon.client.mixin;

import com.wagyumon.client.editor.LightTheme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Light editor screens: selection lists get a pale panel, thin dividers and a pale-blue selected row. */
@Mixin(AbstractSelectionList.class)
abstract class LightEditorListMixin {
    @Inject(method = "renderListBackground", at = @At("HEAD"), cancellable = true)
    private void wagyumon$lightBackground(GuiGraphics g, CallbackInfo ci) {
        if (!LightTheme.active()) return;
        LightTheme.listBackground(g, (AbstractSelectionList<?>) (Object) this);
        ci.cancel();
    }

    @Inject(method = "renderListSeparators", at = @At("HEAD"), cancellable = true)
    private void wagyumon$lightSeparators(GuiGraphics g, CallbackInfo ci) {
        if (!LightTheme.active()) return;
        LightTheme.listSeparators(g, (AbstractSelectionList<?>) (Object) this);
        ci.cancel();
    }

    @Inject(method = "renderSelection", at = @At("HEAD"), cancellable = true)
    private void wagyumon$lightSelection(GuiGraphics g, int top, int width, int height, int outer, int inner, CallbackInfo ci) {
        if (!LightTheme.active()) return;
        LightTheme.listSelection(g, (AbstractSelectionList<?>) (Object) this, top, width, height);
        ci.cancel();
    }
}
