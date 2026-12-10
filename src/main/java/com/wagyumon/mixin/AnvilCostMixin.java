package com.wagyumon.mixin;

import com.wagyumon.feature.economy.VanillaExp;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Anvil: the level requirement is the trainer level; the price is cost × ANVIL_PRICE Pokédollars (levels are not consumed). */
@Mixin(AnvilMenu.class)
public abstract class AnvilCostMixin {
    @Inject(method = "mayPickup", at = @At("RETURN"), cancellable = true)
    private void wagyumon$checkMoney(Player player, boolean hasStack, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && !VanillaExp.canTakeAnvil(player, ((AnvilMenu) (Object) this).getCost())) cir.setReturnValue(false);
    }

    @Inject(method = "onTake", at = @At("HEAD"))
    private void wagyumon$charge(Player player, ItemStack stack, CallbackInfo ci) {
        VanillaExp.onAnvilTake(player, ((AnvilMenu) (Object) this).getCost());
    }
}
