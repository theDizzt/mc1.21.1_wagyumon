package com.wagyumon.feature.gatedisplay;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/** One 1×1 LED panel on the FACING side. Neighbouring panels join into one display (see GateDisplayLayout). */
public final class GateDisplayBlock extends BaseEntityBlock {
    public static final MapCodec<GateDisplayBlock> CODEC = simpleCodec(GateDisplayBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public GateDisplayBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.SOUTH));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(FACING); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new GateDisplayEntity(pos, state); }

    /**
     * The screen faces the player. Clicking the side, top or bottom of an existing panel continues that panel's
     * direction, so a row can be extended without walking in front of it. Corners are placed by facing the new wall.
     */
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getHorizontalDirection().getOpposite();
        Direction clicked = context.getClickedFace();
        BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(clicked.getOpposite()));
        if (against.is(this)) {
            Direction other = against.getValue(FACING);
            if (clicked != other && clicked != other.getOpposite()) facing = other;
        }
        return defaultBlockState().setValue(FACING, facing);
    }

    /** A new panel takes over the text of the display it joins, so the whole display stays one message. */
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof GateDisplayEntity self)) return;
        GateDisplayLayout layout = GateDisplayLayout.of(level, pos);
        for (BlockPos other : layout.owners()) {
            if (!other.equals(pos) && level.getBlockEntity(other) instanceof GateDisplayEntity source) {
                self.copyFrom(source);
                return;
            }
        }
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) { return state.rotate(mirror.getRotation(state.getValue(FACING))); }
}
