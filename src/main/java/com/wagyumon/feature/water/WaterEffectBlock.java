package com.wagyumon.feature.water;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Decorative water effects. The client ticks every loaded block once per game tick so a jet is a
 * steady stream (vanilla animateTick only samples random nearby blocks a few times per second).
 */
public final class WaterEffectBlock extends BaseEntityBlock implements SimpleWaterloggedBlock {
    public enum Kind {
        MIST, VERTICAL, ARC, MULTI, MUSICAL;
        static final Codec<Kind> CODEC = Codec.STRING.xmap(name -> Kind.valueOf(name.toUpperCase(java.util.Locale.ROOT)),
                kind -> kind.name().toLowerCase(java.util.Locale.ROOT));
    }
    public static final MapCodec<WaterEffectBlock> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            WaterEffectBlock.<WaterEffectBlock>propertiesCodec(),
            Kind.CODEC.fieldOf("kind").forGetter((WaterEffectBlock block) -> block.kind)
    ).apply(instance, WaterEffectBlock::new));
    private static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape NOZZLE = Shapes.or(Block.box(2, 0, 2, 14, 3, 14), Block.box(6, 3, 6, 10, 7, 10));
    private static final VoxelShape BASIN = Shapes.or(Block.box(1, 0, 1, 15, 3, 15), Block.box(5, 3, 5, 11, 6, 11));
    private static final VoxelShape GRATE = Block.box(1, 0, 1, 15, 2, 15);
    private final Kind kind;

    public WaterEffectBlock(Properties properties, Kind kind) {
        super(properties);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(WATERLOGGED, false).setValue(FACING, Direction.NORTH));
    }
    public Kind kind() { return kind; }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(WATERLOGGED, FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        // An arc jet sprays away from the player who placed it.
        return defaultBlockState().setValue(WATERLOGGED, context.getLevel().getFluidState(context.getClickedPos()).is(FluidTags.WATER))
                .setValue(FACING, context.getHorizontalDirection());
    }
    @Override protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }
    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) { return state.setValue(FACING, rotation.rotate(state.getValue(FACING))); }
    @Override protected BlockState mirror(BlockState state, Mirror mirror) { return rotate(state, mirror.getRotation(state.getValue(FACING))); }

    /** The mist emitter behaves like a barrier: no model, and only targetable while holding its item. */
    @Override protected RenderShape getRenderShape(BlockState state) { return kind == Kind.MIST ? RenderShape.INVISIBLE : RenderShape.MODEL; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (kind == Kind.MIST) return context.isHoldingItem(asItem()) ? GRATE : Shapes.empty();
        return kind == Kind.MUSICAL || kind == Kind.MULTI ? BASIN : NOZZLE;
    }
    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return kind == Kind.MIST ? Shapes.empty() : getShape(state, level, pos, context);
    }
    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) { return kind == Kind.MIST; }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new WaterEffectBlockEntity(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? createTickerHelper(type, WaterEffects.ENTITY, (l, pos, s, entity) -> emit(l, pos, s, entity)) : null;
    }

    /**
     * Nozzles placed before the block entity existed (u57-59) load without one, so nothing ticks them.
     * Level.getBlockEntity creates a missing one on the owning thread; animateTick reaches every
     * nearby block within a few seconds, which revives old fountains without re-placing them.
     */
    @Override public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        level.getBlockEntity(pos);
    }
    /** Also persist the missing block entity on the server, so the fix survives chunk reloads. */
    @Override protected boolean isRandomlyTicking(BlockState state) { return true; }
    @Override protected void randomTick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getChunkAt(pos).getBlockEntity(pos, net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.CHECK) == null) {
            level.getBlockEntity(pos);
            level.getChunkAt(pos).setUnsaved(true);
        }
    }

    private void emit(Level level, BlockPos pos, BlockState state, WaterEffectBlockEntity entity) {
        if (!FountainEmitter.nearViewer(pos)) return;
        long time = level.getGameTime();
        // The water-column scan is re-run once a second instead of every tick.
        // Note: never subtract from the "not scanned yet" marker; time - Long.MIN_VALUE overflows to a
        // negative number, which left originY at NaN forever and silenced every nozzle.
        if (entity.originCheckedAt == WaterEffectBlockEntity.NEVER || time < entity.originCheckedAt || time - entity.originCheckedAt >= 20) {
            entity.originCheckedAt = time;
            entity.originY = FountainEmitter.originY(level, pos, state.getValue(WATERLOGGED), pos.getY() + switch (kind) {
                case MIST -> 0.2;
                case MULTI, MUSICAL -> 0.4;
                default -> 0.47;
            });
        }
        double y = entity.originY;
        if (Double.isNaN(y)) return;
        RandomSource random = level.getRandom();
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5;
        // Edited in the block form: shape, motion, height, angle, ... from the saved settings.
        if (entity.configured()) {
            FountainPattern.emit(level, random, entity, cx, y, cz, state.getValue(FACING).toYRot());
            return;
        }
        int water = JetParticleOptions.WATER;
        switch (kind) {
            case MIST -> {
                if (random.nextInt(3) != 0) return;
                for (int i = 0; i < 2; i++) {
                    level.addParticle(WaterEffects.MIST, cx + (random.nextDouble() - 0.5) * 1.5, y, cz + (random.nextDouble() - 0.5) * 1.5,
                            (random.nextDouble() - 0.5) * 0.07, 0.025 + random.nextDouble() * 0.025, (random.nextDouble() - 0.5) * 0.07);
                }
            }
            // About four blocks high.
            case VERTICAL -> FountainEmitter.aimed(level, random, cx, y, cz, 0, 90, 0.53, 2, water, 0.21F);
            // A single parabola landing ~5.6 blocks in front, peaking ~3.4 blocks up so people can walk underneath.
            case ARC -> FountainEmitter.aimed(level, random, cx, y, cz, state.getValue(FACING).toYRot(), 66.8F, 0.549, 2, water, 0.2F);
            case MULTI -> {
                FountainEmitter.aimed(level, random, cx, y, cz, 0, 90, 0.46, 2, water, 0.2F);
                // Half of the eight branches each tick: alternating keeps every branch continuous at half the particles.
                for (int branch = (int) (time & 1); branch < 8; branch += 2) {
                    FountainEmitter.aimed(level, random, cx, y, cz, branch * 45F, 70, 0.355, 1, water, 0.17F); // lands ~2.2 blocks out
                }
            }
            case MUSICAL -> musical(level, random, cx, y, cz);
        }
    }

    /**
     * Seven jets (centre + ring) choreographed from the world clock, so every musical fountain dances
     * in sync without network traffic. The routine changes every eight seconds.
     */
    private static void musical(Level level, RandomSource random, double cx, double y, double cz) {
        long time = level.getGameTime();
        int pattern = (int) ((time / 160) % 4);
        for (int jet = 0; jet < 7; jet++) {
            boolean centre = jet == 0;
            double angle = (jet - 1) * Math.PI / 3;
            double x = centre ? cx : cx + Math.cos(angle) * 1.1;
            double z = centre ? cz : cz + Math.sin(angle) * 1.1;
            float amplitude = switch (pattern) {
                case 0 -> 0.5F + 0.5F * Mth.sin(time * 0.15F - jet * 0.9F);                          // rolling wave
                case 1 -> (time % 20) < 8 ? 1F : 0.25F;                                               // beat pulse
                case 2 -> centre ? 0.6F : ((jet % 2 == 0) == ((time / 20) % 2 == 0) ? 1F : 0.2F);    // alternate
                default -> centre ? 0.5F + 0.5F * Mth.cos(time * 0.12F) : 0.5F + 0.5F * Mth.sin(time * 0.12F); // centre-out
            };
            if (amplitude < 0.15F) continue;
            float hue = ((time * 0.004F) + jet / 7F) % 1F;
            int color = Mth.hsvToRgb(hue, 0.45F, 1F);
            double speed = 0.25 + 0.45 * amplitude + (centre ? 0.08 : 0);
            FountainEmitter.aimed(level, random, x, y, z, 0, 90, speed, 1, color, centre ? 0.21F : 0.18F);
        }
    }
}
