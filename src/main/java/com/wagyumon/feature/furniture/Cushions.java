package com.wagyumon.feature.furniture;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class Cushions {
    private Cushions() {}

    public static final EntityType<Seat> SEAT = EntityType.Builder.<Seat>of(Seat::new, MobCategory.MISC)
            .sized(.1f, .1f).noSave().noSummon().clientTrackingRange(10).build("wagyumon:cushion_seat");

    public static void register() {
        Registry.register(BuiltInRegistries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath("wagyumon", "cushion_seat"), SEAT);
        for (DyeColor color : DyeColor.values()) {
            add(color.getName() + "_wool", color.getMapColor(), SoundType.WOOL);
        }
        for (String wood : new String[]{"oak", "spruce", "cherry"}) add(wood, MapColor.WOOD, SoundType.WOOD);
        for (String stone : new String[]{"stone", "polished_andesite", "polished_blackstone"})
            add(stone, MapColor.STONE, SoundType.STONE);
    }

    private static void add(String name, MapColor color, SoundType sound) {
        var id = ResourceLocation.fromNamespaceAndPath("wagyumon", name + "_cushion");
        var block = new Cushion(BlockBehaviour.Properties.of().mapColor(color).sound(sound)
                .strength(.2f).noOcclusion().pushReaction(PushReaction.DESTROY));
        Registry.register(BuiltInRegistries.BLOCK, id, block);
        Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties()));
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries -> entries.accept(block));
    }

    private static final class Cushion extends CarpetBlock {
        private static final MapCodec<Cushion> CODEC = simpleCodec(Cushion::new);
        Cushion(Properties properties) { super(properties); }
        @Override public MapCodec<Cushion> codec() { return CODEC; }

        @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                            Player player, BlockHitResult hit) {
            if (player.isSpectator() || player.isPassenger() || player.isShiftKeyDown()) return InteractionResult.PASS;
            if (level.isClientSide) return InteractionResult.SUCCESS;
            Vec3 center = Vec3.atBottomCenterOf(pos).add(0, 1.0 / 16, 0);
            if (!level.noCollision(player, player.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(center))
                    || !level.getEntitiesOfClass(Seat.class, new AABB(pos), Entity::isVehicle).isEmpty())
                return InteractionResult.FAIL;
            Seat seat = new Seat(SEAT, level);
            seat.setPos(center);
            if (!level.addFreshEntity(seat)) return InteractionResult.FAIL;
            if (!player.startRiding(seat)) {
                seat.discard();
                return InteractionResult.FAIL;
            }
            return InteractionResult.CONSUME;
        }
    }

    public static final class Seat extends Entity {
        private Seat(EntityType<Seat> type, Level level) {
            super(type, level);
            noPhysics = true;
            setNoGravity(true);
            setInvisible(true);
        }

        @Override public Vec3 getPassengerRidingPosition(Entity passenger) { return position(); }
        @Override public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
            return level().noCollision(passenger, passenger.getDimensions(net.minecraft.world.entity.Pose.STANDING)
                    .makeBoundingBox(position())) ? position() : super.getDismountLocationForPassenger(passenger);
        }
        @Override public void tick() {
            super.tick();
            if (!level().isClientSide && (!isVehicle() || !(level().getBlockState(blockPosition()).getBlock() instanceof Cushion))) {
                ejectPassengers();
                discard();
            }
        }
        @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
        @Override protected void readAdditionalSaveData(CompoundTag tag) {}
        @Override protected void addAdditionalSaveData(CompoundTag tag) {}
    }
}
