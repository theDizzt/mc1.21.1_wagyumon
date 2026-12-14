package com.wagyumon.feature.station;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

public final class StationSignBlock extends BaseEntityBlock {
    public static final MapCodec<StationSignBlock> CODEC = simpleCodec(StationSignBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty VERTICAL =
            net.minecraft.world.level.block.state.properties.BooleanProperty.create("vertical");

    public StationSignBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.SOUTH).setValue(VERTICAL, false));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING, VERTICAL); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new StationSignEntity(pos, state); }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(VERTICAL, this == StationSigns.ENTRANCE && context.isSecondaryUseActive());
    }

    private static final net.minecraft.world.phys.shapes.VoxelShape NS = Block.box(0, 5, 7, 16, 10, 9);
    private static final net.minecraft.world.phys.shapes.VoxelShape EW = Block.box(7, 5, 0, 9, 10, 16);

    @Override protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,
            net.minecraft.world.level.BlockGetter level, BlockPos pos, net.minecraft.world.phys.shapes.CollisionContext context) {
        boolean ns = state.getValue(FACING).getAxis() == Direction.Axis.Z;
        if (this == StationSigns.ENTRANCE) {
            if (state.getValue(VERTICAL)) return ns ? Block.box(6, 0, 7, 10, 16, 9) : Block.box(7, 0, 6, 9, 16, 10);
            return ns ? Block.box(0, 7, 7, 16, 9, 9) : Block.box(7, 7, 0, 9, 9, 16);
        }
        return ns ? NS : EW;
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) { return state.rotate(mirror.getRotation(state.getValue(FACING))); }
}
