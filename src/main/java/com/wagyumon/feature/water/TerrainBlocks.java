package com.wagyumon.feature.water;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class TerrainBlocks {
    private TerrainBlocks() {}

    public static final Block MUD = new SoftMud(BlockBehaviour.Properties.of()
            .mapColor(MapColor.COLOR_BROWN).sound(SoundType.MUD).strength(0.5F)
            .speedFactor(0.45F).isSuffocating((s, l, p) -> false).isViewBlocking((s, l, p) -> false));
    public static final Block PUDDLE = new Puddle(BlockBehaviour.Properties.of()
            .mapColor(MapColor.WATER).sound(SoundType.MUD).instabreak().noCollission().noOcclusion());

    public static void register() {
        register("marsh_reed", MARSH_REED);
        net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents.modifyEntriesEvent(
                net.minecraft.world.item.CreativeModeTabs.NATURAL_BLOCKS).register(entries -> entries.accept(MARSH_REED));
        register("soft_mud", MUD);
        register("shallow_puddle", PUDDLE);
    }

    private static void register(String name, Block block) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("wagyumon", name);
        Registry.register(BuiltInRegistries.BLOCK, id, block);
        Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties()));
    }

    public static final Block MARSH_REED = new MarshReed(BlockBehaviour.Properties.of()
            .mapColor(MapColor.PLANT).sound(SoundType.WET_GRASS).instabreak().noCollission().noOcclusion()
            .pushReaction(net.minecraft.world.level.material.PushReaction.DESTROY));

    private static final class SoftMud extends Block {
        private static final MapCodec<SoftMud> CODEC = simpleCodec(SoftMud::new);
        private static final VoxelShape FLOOR = box(0, 0, 0, 16, 8, 16);

        SoftMud(Properties properties) { super(properties); }
        @Override protected MapCodec<SoftMud> codec() { return CODEC; }

        // Keep the full outline for targeting, but let feet sink to the midpoint.
        @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FLOOR;
        }
        @Override protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FLOOR;
        }
    }

    private static final class Puddle extends Block {
        private static final MapCodec<Puddle> CODEC = simpleCodec(Puddle::new);
        private static final VoxelShape SURFACE = box(0, 0, 0, 16, 2, 16);

        Puddle(Properties properties) { super(properties); }
        @Override protected MapCodec<Puddle> codec() { return CODEC; }

        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return SURFACE;
        }
        @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
        }
        @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
                                                   LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
            if (side == Direction.DOWN && !canSurvive(state, level, pos)) return Blocks.AIR.defaultBlockState();
            return super.updateShape(state, side, neighbor, level, pos, neighborPos);
        }
        @Override protected boolean skipRendering(BlockState state, BlockState adjacent, Direction side) {
            return adjacent.is(this) || super.skipRendering(state, adjacent, side);
        }
        @Override protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
            if (!level.isClientSide || entity.isSpectator() || !entity.onGround() || !entity.blockPosition().equals(pos)
                    || entity.getY() > pos.getY() + 0.125 || entity.tickCount % 4 != 0
                    || entity.getDeltaMovement().horizontalDistanceSqr() < 0.0001) return;
            for (int i = 0; i < 3; i++) {
                level.addParticle(ParticleTypes.SPLASH, entity.getRandomX(0.6), pos.getY() + 0.13,
                        entity.getRandomZ(0.6), 0, 0.05, 0);
            }
        }
    }
}
