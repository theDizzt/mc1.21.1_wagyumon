package com.wagyumon.client.mixin;

import com.wagyumon.client.battle.BattleStatStages;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Mega Showdown (optional) draws stat stage tags at the top of the screen for Cobblemon's own tile layout. Take its
 * values instead and let {@link com.wagyumon.client.battle.BattleHud} draw them compactly under our HP bar.
 * Not installed: @Pseudo + require = 0 make this a no-op. Name only, no descriptor (non-vanilla target).
 */
@Pseudo
@Mixin(targets = "com.github.yajatkaul.mega_showdown.client.battle.hud.StatChangeRenderer", remap = false)
public abstract class MsdStatChangeMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void wagyumon$capture(GuiGraphics graphics, @Coerce Object memory, boolean left, int rank, boolean compact,
            CallbackInfo callback) {
        BattleStatStages.capture(memory, left, rank);
        callback.cancel();
    }
}
