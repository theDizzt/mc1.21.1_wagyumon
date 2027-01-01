package com.wagyumon.feature.furniture;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.shapes.*;

public final class GardenLights {
    private static BlockBehaviour.Properties properties(SoundType sound) {
        return BlockBehaviour.Properties.of().strength(1.5f).sound(sound).noOcclusion().lightLevel(s -> 15);
    }
    public static final Block SPOT = new SpotBlock();
    public static BlockEntityType<Spot> TYPE;

    private static class SpotBlock extends Block implements EntityBlock {
        SpotBlock() { super(GardenLights.properties(SoundType.METAL)); }
        private static final VoxelShape SHAPE = box(2,0,2,14,14,14);
        @Override protected VoxelShape getVisualShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return Shapes.empty(); }
        @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
        @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Spot(pos, state); }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("wagyumon", path); }
    private static void add(String name, Block block) {
        Registry.register(BuiltInRegistries.BLOCK, id(name), block);
        Registry.register(BuiltInRegistries.ITEM, id(name), new BlockItem(block, new Item.Properties()));
    }

    public static void register() {
        add("garden_stone_lantern", new DoublePlantBlock(GardenLights.properties(SoundType.STONE)
                .lightLevel(s -> s.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER ? 15 : 0)) {
            private final VoxelShape base = box(3.2,0,3.2,12.8,16,12.8);
            private final VoxelShape top = box(3.2,0,3.2,12.8,9.6,12.8);
            @Override protected boolean mayPlaceOn(BlockState s, BlockGetter l, BlockPos p) {
                return s.isFaceSturdy(l,p,Direction.UP);
            }
            @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
                return s.getValue(HALF) == DoubleBlockHalf.UPPER ? top : base;
            }
        });
        add("garden_lamp", new Block(GardenLights.properties(SoundType.METAL)) {
            private final VoxelShape shape = Shapes.or(box(6,0,6,10,10,10), box(5,10,5,11,16,11));
            @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return shape; }
        });
        add("spotlight", SPOT);
        TYPE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("spotlight"),
                FabricBlockEntityTypeBuilder.create(Spot::new, SPOT).build());
    }

    public static final class Spot extends BlockEntity {
        public record Settings(String motion, float yaw, float pitch, float sweep, float period, float range, float width, int color) {}
        private Settings settings = new Settings("fixed", 0, 45, 60, 6, 12, 8, 0xFFE6AE);
        public Spot(BlockPos pos, BlockState state) { super(TYPE, pos, state); }
        public Settings settings() { return settings; }
        public void configure(Settings value) {
            settings = value;
            setChanged();
            if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
        @Override protected void saveAdditional(CompoundTag t, HolderLookup.Provider r) {
            super.saveAdditional(t,r);
            t.putString("Motion", settings.motion);
            t.putFloat("Yaw", settings.yaw);
            t.putFloat("Pitch", settings.pitch);
            t.putFloat("Sweep", settings.sweep);
            t.putFloat("Period", settings.period);
            t.putFloat("Range", settings.range);
            t.putFloat("Width", settings.width);
            t.putInt("Color", settings.color);
        }
        private static float read(CompoundTag t, String key, float min, float max) {
            float v = t.getFloat(key);
            return Float.isFinite(v) ? Math.clamp(v,min,max) : min;
        }
        @Override protected void loadAdditional(CompoundTag t, HolderLookup.Provider r) {
            super.loadAdditional(t,r);
            if (t.contains("Motion")) settings = new Settings(t.getString("Motion"), read(t,"Yaw",-360,360),
                    read(t,"Pitch",-90,90), read(t,"Sweep",0,180), read(t,"Period",1,60),
                    read(t,"Range",1,32), read(t,"Width",1,25), t.getInt("Color") & 0xffffff);
        }
        @Override public CompoundTag getUpdateTag(HolderLookup.Provider r) { return saveWithoutMetadata(r); }
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    }
}
