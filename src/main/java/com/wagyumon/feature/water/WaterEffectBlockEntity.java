package com.wagyumon.feature.water;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Holds no data: exists only so the client can tick the effect every game tick. */
public final class WaterEffectBlockEntity extends BlockEntity {
    public WaterEffectBlockEntity(BlockPos pos, BlockState state) { super(WaterEffects.ENTITY, pos, state); }
}
