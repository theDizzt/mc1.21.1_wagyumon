package com.wagyumon.mixin;

import com.wagyumon.feature.economy.VanillaExp;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Enchanting table: the level requirement is the trainer level; the price is Pokédollars (charged in ServerPlayerExpMixin). */
@Mixin(EnchantmentMenu.class)
public abstract class EnchantmentCostMixin {
    @Shadow @Final public int[] costs;

    @Inject(method = "clickMenuButton", at = @At("HEAD"), cancellable = true)
    private void wagyumon$checkMoney(Player player, int id, CallbackInfoReturnable<Boolean> cir) {
        int cost = id >= 0 && id < costs.length ? costs[id] : 0;
        if (!VanillaExp.canEnchant(player, id, cost)) cir.setReturnValue(false);
    }
}
