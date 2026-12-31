package com.wagyumon.feature.water;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

final class MarshReed extends DoublePlantBlock implements SimpleWaterloggedBlock {
    private static final MapCodec<MarshReed> CODEC = simpleCodec(MarshReed::new);

    MarshReed(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false));
    }

    @Override public MapCodec<MarshReed> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(WATERLOGGED);
    }

    @Override protected boolean mayPlaceOn(BlockState floor, BlockGetter world, BlockPos pos) {
        return super.mayPlaceOn(floor, world, pos) || floor.is(TerrainBlocks.MUD) || floor.is(Blocks.MUD)
                || floor.is(Blocks.CLAY) || floor.is(BlockTags.SAND) || floor.is(Blocks.GRAVEL);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = super.getStateForPlacement(context);
        if (state == null) return null;
        var level = context.getLevel();
        var pos = context.getClickedPos();
        for (BlockPos cell : new BlockPos[]{pos, pos.above()}) {
            FluidState fluid = level.getFluidState(cell);
            if (!fluid.isEmpty() && !fluid.is(Fluids.WATER)) return null;
        }
        // DoublePlantBlock.setPlacedBy copies the upper cell's water separately.
        return copyWaterloggedFrom(level, pos, state);
    }

    @Override protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, side, neighbor, level, pos, neighborPos);
    }
}
