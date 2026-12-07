package com.wagyumon.feature.statue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A pedestal (optional) under a Pokémon model; presets give the fish and dragon fountains their defaults. */
public final class StatueBlock extends BaseEntityBlock implements SimpleWaterloggedBlock {
    public enum Preset {
        STATUE, MAGIKARP, RAYQUAZA;
        static final Codec<Preset> CODEC = Codec.STRING.xmap(name -> Preset.valueOf(name.toUpperCase(Locale.ROOT)),
                preset -> preset.name().toLowerCase(Locale.ROOT));
    }
    public static final MapCodec<StatueBlock> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            StatueBlock.<StatueBlock>propertiesCodec(),
            Preset.CODEC.fieldOf("preset").forGetter((StatueBlock block) -> block.preset)
    ).apply(instance, StatueBlock::new));
    public static final BooleanProperty PEDESTAL = BooleanProperty.create("pedestal");
    private static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private static final VoxelShape WITH_PEDESTAL = Block.box(1, 0, 1, 15, 4, 15);
    private static final VoxelShape PLATE = Block.box(3, 0, 3, 13, 1, 13);
    private final Preset preset;

    public StatueBlock(Properties properties, Preset preset) {
        super(properties);
        this.preset = preset;
        registerDefaultState(stateDefinition.any().setValue(PEDESTAL, true).setValue(WATERLOGGED, false));
    }
    public Preset preset() { return preset; }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(PEDESTAL, WATERLOGGED); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    /** Height of the model's feet above the block's floor. */
    public static float modelBase(BlockState state) { return state.hasProperty(PEDESTAL) && state.getValue(PEDESTAL) ? 0.25F : 0F; }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(PEDESTAL) ? WITH_PEDESTAL : PLATE;
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(WATERLOGGED, context.getLevel().getFluidState(context.getClickedPos()).is(FluidTags.WATER));
    }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide || !(level.getBlockEntity(pos) instanceof StatueBlockEntity statue)) return;
        // Face the person who placed it, snapped to 15° so rows of statues line up.
        float yaw = placer == null ? 0F : Math.round((placer.getYRot() + 180F) / 15F) * 15F;
        statue.applyPreset(preset, Mth.wrapDegrees(yaw));
    }
    @Override protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }
    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new StatueBlockEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? createTickerHelper(type, Statues.ENTITY, StatueBlockEntity::clientTick) : null;
    }
}
