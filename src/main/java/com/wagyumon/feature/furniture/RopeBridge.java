package com.wagyumon.feature.furniture;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class RopeBridge extends Block {
    private static final MapCodec<RopeBridge> CODEC = simpleCodec(RopeBridge::new);
    private static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    private static final BooleanProperty SAG = BooleanProperty.create("sag");
    // Negative side is west for a Z deck, north for an X deck.
    private static final BooleanProperty NEG = BooleanProperty.create("negative_rail");
    private static final BooleanProperty POS = BooleanProperty.create("positive_rail");

    public static void register() {
        var id = ResourceLocation.fromNamespaceAndPath("wagyumon", "rope_bridge");
        var bridge = new RopeBridge(Properties.of().mapColor(MapColor.WOOD).sound(SoundType.WOOD)
                .strength(1.5f, 3f).noOcclusion());
        Registry.register(BuiltInRegistries.BLOCK, id, bridge);
        Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(bridge, new Item.Properties()));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.BUILDING_BLOCKS).register(items -> items.accept(bridge));
    }

    private RopeBridge(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Z).setValue(SAG, false)
                .setValue(NEG, true).setValue(POS, true));
    }

    @Override protected MapCodec<RopeBridge> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, SAG, NEG, POS);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var support = level.getBlockState(pos.relative(context.getClickedFace().getOpposite()));
        var axis = support.is(this) && !context.isSecondaryUseActive()
                ? support.getValue(AXIS) : context.getHorizontalDirection().getAxis();
        var side = negativeSide(axis);
        return defaultBlockState().setValue(AXIS, axis)
                .setValue(NEG, !level.getBlockState(pos.relative(side)).is(this))
                .setValue(POS, !level.getBlockState(pos.relative(side.getOpposite())).is(this));
    }

    private static Direction negativeSide(Direction.Axis axis) {
        return axis == Direction.Axis.Z ? Direction.WEST : Direction.NORTH;
    }

    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
                                                LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        var negative = negativeSide(state.getValue(AXIS));
        if (side == negative) return state.setValue(NEG, !neighbor.is(this));
        if (side == negative.getOpposite()) return state.setValue(POS, !neighbor.is(this));
        return state;
    }

    private static BlockState orient(BlockState state, Direction newNegative) {
        var axis = newNegative.getClockWise().getAxis();
        var oriented = state.setValue(AXIS, axis);
        return newNegative == negativeSide(axis) ? oriented :
                oriented.setValue(NEG, state.getValue(POS)).setValue(POS, state.getValue(NEG));
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return orient(state, rotation.rotate(negativeSide(state.getValue(AXIS))));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return orient(state, mirror.mirror(negativeSide(state.getValue(AXIS))));
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        boolean x = state.getValue(AXIS) == Direction.Axis.X;
        var shape = box(0, 0, 0, 16, state.getValue(SAG) ? 3 : 4, 16);
        if (state.getValue(NEG)) shape = Shapes.or(shape, x ? box(0, 0, 0, 16, 16, 2) : box(0, 0, 0, 2, 16, 16));
        if (state.getValue(POS)) shape = Shapes.or(shape, x ? box(0, 0, 14, 16, 16, 16) : box(14, 0, 0, 16, 16, 16));
        return shape;
    }

    @Override public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (level.isClientSide || state.getValue(SAG) || !(entity instanceof LivingEntity)
                || entity.isSpectator() || entity.getY() > pos.getY() + 0.26
                || entity.getKnownMovement().horizontalDistanceSqr() < 0.0001) return;
        if (!level.setBlock(pos, state.setValue(SAG, true), UPDATE_CLIENTS)) return;
        level.playSound(null, pos, SoundEvents.BAMBOO_WOOD_HIT, SoundSource.BLOCKS,
                entity.isSprinting() ? 0.5f : 0.32f, 0.76f + level.random.nextFloat() * 0.16f);
        level.scheduleTick(pos, this, 6);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(SAG)) return;
        var restored = state.setValue(SAG, false);
        Block.pushEntitiesUp(state, restored, level, pos);
        level.setBlock(pos, restored, UPDATE_CLIENTS);
        level.playSound(null, pos, SoundEvents.CHAIN_STEP, SoundSource.BLOCKS, 0.16f, 0.8f + random.nextFloat() * 0.2f);
    }
}
