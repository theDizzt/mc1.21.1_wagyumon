package com.wagyumon.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla experience is blocked: no orbs are spawned, and any orb created directly (fishing, breeding, old worlds) disappears. */
@Mixin(ExperienceOrb.class)
public abstract class ExperienceOrbMixin {
    @Inject(method = "award", at = @At("HEAD"), cancellable = true)
    private static void wagyumon$noOrbs(ServerLevel level, Vec3 pos, int amount, CallbackInfo ci) { ci.cancel(); }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void wagyumon$removeOrb(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide) {
            self.discard();
            ci.cancel();
        }
    }
}
