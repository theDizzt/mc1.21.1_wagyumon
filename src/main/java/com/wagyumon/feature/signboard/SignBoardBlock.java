package com.wagyumon.feature.signboard;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.*;

/**
 * An invisible anchor for a configurable display drawn from its bottom centre, like a display entity. The block has
 * no model of its own (nothing sticks out under the sign); its outline is a thin plate along the sign's face.
 */
public final class SignBoardBlock extends BaseEntityBlock {
    public static final MapCodec<SignBoardBlock> CODEC = simpleCodec(SignBoardBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty WALL = BooleanProperty.create("wall");
    public SignBoardBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.SOUTH).setValue(WALL, false));
    }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING, WALL); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        if (face.getAxis().isHorizontal()) return defaultBlockState().setValue(FACING, face).setValue(WALL, true);
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new SignBoardEntity(pos, state); }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide || !stack.has(DataComponents.BLOCK_ENTITY_DATA)
                || !(level.getBlockEntity(pos) instanceof SignBoardEntity sign)) return;
        // Legacy picks may only carry a design ID if the catalog was still loading.
        if (sign.localSpec() == null) {
            var spec = SignBoardLibrary.INSTANCE.spec(sign.design());
            if (spec != null) {
                spec.setText("");
                sign.setLocal(spec, sign.orientation(), sign.board(), sign.boardColor());
            }
        }
        level.sendBlockUpdated(pos, state, state, 3);
    }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Direction facing = state.getValue(FACING);
        if (state.getValue(WALL)) return switch (facing) {
            case SOUTH -> Block.box(0, 0, 0, 16, 16, 3);
            case NORTH -> Block.box(0, 0, 13, 16, 16, 16);
            case EAST -> Block.box(0, 0, 0, 3, 16, 16);
            default -> Block.box(13, 0, 0, 16, 16, 16);
        };
        return facing.getAxis() == Direction.Axis.Z ? Block.box(0, 0, 6, 16, 16, 10) : Block.box(6, 0, 0, 10, 16, 16);
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) { return rotate(state, mirror.getRotation(state.getValue(FACING))); }
}
