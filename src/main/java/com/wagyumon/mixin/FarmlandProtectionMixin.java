package com.wagyumon.mixin;

import com.wagyumon.feature.clock.ClockModule;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FarmBlock.class)
public abstract class FarmlandProtectionMixin extends Block {
    protected FarmlandProtectionMixin(BlockBehaviour.Properties properties) { super(properties); }
    @Inject(method = "fallOn", at = @At("HEAD"), cancellable = true)
    private void wagyumon$keepFarmland(Level level, BlockState state, BlockPos pos, Entity entity, float distance, CallbackInfo ci) {
        if (!level.isClientSide && ClockModule.protectsPlants()) {
            // Preserve ordinary fall damage while skipping farmland-to-dirt conversion.
            super.fallOn(level, state, pos, entity, distance);
            ci.cancel();
        }
    }
}
