package com.wagyumon.feature.water;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Saves nothing: exists so the client can tick the effect, and caches the emit height between scans. */
public final class WaterEffectBlockEntity extends BlockEntity {
    double originY = Double.NaN;
    long originCheckedAt = Long.MIN_VALUE;
    public WaterEffectBlockEntity(BlockPos pos, BlockState state) { super(WaterEffects.ENTITY, pos, state); }
}
