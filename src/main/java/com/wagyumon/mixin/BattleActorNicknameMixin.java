package com.wagyumon.mixin;

import com.cobblemon.mod.common.battles.actor.PlayerBattleActor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Battle log / HUD names use the server nickname (name#tag) instead of the account name. nameOwned() delegates here. */
@Mixin(value = PlayerBattleActor.class, remap = false)
public abstract class BattleActorNicknameMixin {
    @Inject(method = "getName", at = @At("RETURN"), cancellable = true)
    private void wagyumon$nickname(CallbackInfoReturnable<MutableComponent> cir) {
        ServerPlayer player = ((PlayerBattleActor) (Object) this).getEntity();
        if (player == null) return;
        Component name = player.getCustomName();
        if (name != null && "wagyumon:nickname".equals(name.getStyle().getInsertion())) cir.setReturnValue(name.copy());
    }
}
