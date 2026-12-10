package com.wagyumon.mixin;

import com.wagyumon.feature.economy.TrainerLevel;
import com.wagyumon.feature.economy.VanillaExp;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla experience is fully blocked: the player's vanilla XP fields mirror the Wagyumon trainer level (TrainerLevel.apply),
 * so every vanilla add/set (orbs, /xp, anvil, enchanting) is ignored. Enchanting charges Pokédollars instead of levels.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerExpMixin {
    @Inject(method = "giveExperiencePoints", at = @At("HEAD"), cancellable = true)
    private void wagyumon$blockPoints(int amount, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "giveExperienceLevels", at = @At("HEAD"), cancellable = true)
    private void wagyumon$blockLevels(int levels, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "setExperiencePoints", at = @At("HEAD"), cancellable = true)
    private void wagyumon$blockSetPoints(int amount, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "setExperienceLevels", at = @At("HEAD"), cancellable = true)
    private void wagyumon$blockSetLevels(int level, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "onEnchantmentPerformed", at = @At("HEAD"))
    private void wagyumon$chargeEnchant(ItemStack stack, int levels, CallbackInfo ci) {
        VanillaExp.onEnchanted((ServerPlayer) (Object) this, levels);
    }

    /** Vanilla subtracted the levels (and rerolled the enchantment seed): put the trainer level back. */
    @Inject(method = "onEnchantmentPerformed", at = @At("TAIL"))
    private void wagyumon$restoreLevel(ItemStack stack, int levels, CallbackInfo ci) {
        TrainerLevel.apply((ServerPlayer) (Object) this);
    }
}
