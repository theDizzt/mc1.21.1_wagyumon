package com.wagyumon.feature.water;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Saves nothing: exists so the client can tick the effect, and caches the emit height between scans. */
public final class WaterEffectBlockEntity extends BlockEntity {
    double originY = Double.NaN;
    static final long NEVER = Long.MIN_VALUE;
    long originCheckedAt = NEVER;
    public WaterEffectBlockEntity(BlockPos pos, BlockState state) { super(WaterEffects.ENTITY, pos, state); }
}
