package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class PlayerEffectParticlesMixin {
    @WrapOperation(method = "tickEffects", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void wagyumon$hidePlayerEffectParticles(Level level, ParticleOptions particle,
            double x, double y, double z, double vx, double vy, double vz, Operation<Void> original) {
        if (level.isClientSide && (Object) this instanceof Player) return;
        original.call(level, particle, x, y, z, vx, vy, vz);
    }
}
