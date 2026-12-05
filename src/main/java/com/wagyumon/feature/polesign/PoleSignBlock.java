package com.wagyumon.feature.polesign;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.*;

/** One item places all five cells; part 0 is the pedestal and owns the saved settings. */
public final class PoleSignBlock extends BaseEntityBlock {
    public static final MapCodec<PoleSignBlock> CODEC = simpleCodec(PoleSignBlock::new);
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 4);
    private static final VoxelShape PEDESTAL = Block.box(5, 0, 5, 11, 16, 11);

    public PoleSignBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PART, 0));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART);
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(PART) == 0 ? PEDESTAL : Shapes.block();
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == 0 ? new PoleSignBlockEntity(pos, state) : null;
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos base = context.getClickedPos();
        Level level = context.getLevel();
        if (base.getY() + 4 >= level.getMaxBuildHeight() || !canSurvive(defaultBlockState(), level, base)) return null;
        for (int part = 1; part < 5; part++) {
            // Only empty cells above the clicked cell: never overwrite fluids or existing blocks.
            if (!level.getBlockState(base.above(part)).isAir()) return null;
        }
        return defaultBlockState();
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide) return;
        for (int part = 1; part < 5; part++) {
            level.setBlock(pos.above(part), defaultBlockState().setValue(PART, part), Block.UPDATE_CLIENTS);
        }
        for (int part = 0; part < 5; part++) level.updateNeighborsAt(pos.above(part), this);
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        int part = state.getValue(PART);
        BlockState below = level.getBlockState(pos.below());
        return part == 0 ? below.isFaceSturdy(level, pos.below(), Direction.UP)
                : below.is(this) && below.getValue(PART) == part - 1;
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
            LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        int part = state.getValue(PART);
        if (direction == Direction.DOWN && !canSurvive(state, level, pos)) return Blocks.AIR.defaultBlockState();
        if (direction == Direction.UP && part < 4
                && (!neighbor.is(this) || neighbor.getValue(PART) != part + 1)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && player.isCreative() && state.getValue(PART) != 0) {
            BlockPos base = pos.below(state.getValue(PART));
            if (level.getBlockState(base).is(this)) level.setBlock(base, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
