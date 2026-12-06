package com.wagyumon.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class PlayerNicknameMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void wagyumon$nickname(CallbackInfoReturnable<Component> cir) {
        Player player = (Player) (Object) this;
        Component name = player.getCustomName();
        if (name != null && "wagyumon:nickname".equals(name.getStyle().getInsertion())) {
            cir.setReturnValue(PlayerTeam.formatNameForTeam(player.getTeam(), name)
                    .withStyle(cir.getReturnValue().getStyle()));
        }
    }
}
