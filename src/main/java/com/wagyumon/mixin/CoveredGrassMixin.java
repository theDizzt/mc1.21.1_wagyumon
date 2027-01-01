package com.wagyumon.mixin;

import com.wagyumon.feature.clock.CoveredGrass;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpreadingSnowyDirtBlock.class)
public abstract class CoveredGrassMixin extends SnowyDirtBlock {
    protected CoveredGrassMixin(Properties properties) { super(properties); }

    @Inject(method = "canBeGrass", at = @At("HEAD"), cancellable = true)
    private static void wagyumon$keepGrassUnderBarrier(BlockState state, LevelReader level, BlockPos pos,
                                                       CallbackInfoReturnable<Boolean> result) {
        if (state.is(Blocks.GRASS_BLOCK) && level.getBlockState(pos.above()).is(Blocks.BARRIER)) {
            result.setReturnValue(true);
        }
    }

    @Shadow private static boolean canBeGrass(BlockState state, LevelReader level, BlockPos pos) {
        throw new AssertionError();
    }

    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
            LevelAccessor level, BlockPos pos, BlockPos other) {
        if (side == Direction.UP && level instanceof ServerLevel server && state.is(Blocks.GRASS_BLOCK)
                && !neighbor.isAir() && CoveredGrass.enabled(server) && !canBeGrass(state, server, pos)) {
            CoveredGrass.schedule(server, pos);
        }
        return super.updateShape(state, side, neighbor, level, pos, other);
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (level instanceof ServerLevel server && state.is(Blocks.GRASS_BLOCK)
                && CoveredGrass.enabled(server) && !canBeGrass(state, server, pos)) {
            CoveredGrass.schedule(server, pos);
        }
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        super.tick(state, level, pos, random);
        // Only decay. Calling randomTick here would also restart grass spreading.
        if (state.is(Blocks.GRASS_BLOCK) && CoveredGrass.enabled(level) && !canBeGrass(state, level, pos)) {
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
        }
    }
}
