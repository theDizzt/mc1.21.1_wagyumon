package com.wagyumon.feature.furniture;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;

public final class CafeDrinks {
    public static final List<Block> ICED = new ArrayList<>();

    public static void register() {
        var drinks = new ArrayList<Item>();
        for (String cup : List.of("teacup", "mug", "takeaway")) {
            var flavors = cup.equals("teacup") ? List.of("green_tea", "black_tea")
                    : List.of("americano", "latte", "matcha_latte", "mocha");
            for (String flavor : flavors) {
                for (boolean iced : new boolean[]{false, true}) {
                    var id = ResourceLocation.fromNamespaceAndPath("wagyumon",
                            (iced ? "iced_" : "hot_") + flavor + "_" + cup);
                    int height = switch (cup) {
                        case "teacup" -> 5;
                        case "mug" -> 7;
                        default -> iced ? 13 : 9;
                    };
                    var block = Registry.register(BuiltInRegistries.BLOCK, id, new Cup(height, iced));
                    if (iced) ICED.add(block);
                    boolean milk = flavor.endsWith("latte") || flavor.equals("mocha");
                    var food = new FoodProperties.Builder().alwaysEdible().nutrition(milk ? 3 : 1)
                            .saturationModifier(.3f).build();
                    drinks.add(Registry.register(BuiltInRegistries.ITEM, id, new Drink(block, food)));
                }
            }
        }
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FOOD_AND_DRINKS)
                .register(entries -> drinks.forEach(item -> entries.accept(item)));
    }

    private static final class Drink extends BlockItem {
        Drink(Block block, FoodProperties food) {
            super(block, new Item.Properties().stacksTo(16).food(food));
        }
        @Override public UseAnim getUseAnimation(ItemStack stack) { return UseAnim.DRINK; }
        @Override public net.minecraft.sounds.SoundEvent getEatingSound() { return SoundEvents.GENERIC_DRINK; }
        // Do not fall back to consuming the drink when placement is obstructed.
        @Override public InteractionResult useOn(UseOnContext context) {
            return place(new BlockPlaceContext(context));
        }
    }

    private static final class Cup extends Block {
        private final VoxelShape shape;
        private final int height;
        private final boolean iced;
        Cup(int height, boolean iced) {
            super(Properties.of().strength(.2f).noOcclusion().noCollission().sound(SoundType.GLASS));
            this.height = height;
            this.iced = iced;
            double radius = height == 5 ? 5 : 3.5;
            shape = box(8-radius,0,8-radius,8+radius,height,8+radius);
        }
        @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
            return shape;
        }
        @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
            return Block.canSupportCenter(level, pos.below(), Direction.UP);
        }
        @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
                LevelAccessor level, BlockPos pos, BlockPos other) {
            return side == Direction.DOWN && !state.canSurvive(level,pos) ? Blocks.AIR.defaultBlockState() : state;
        }
        @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                Player player, BlockHitResult hit) {
            if (!player.getMainHandItem().isEmpty() || !player.mayBuild() || !level.mayInteract(player,pos))
                return InteractionResult.PASS;
            if (!level.isClientSide && level.removeBlock(pos, false))
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(this));
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        @Override public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
            if (!iced && random.nextInt(3) == 0)
                level.addParticle(ParticleTypes.POOF, pos.getX()+.45+random.nextDouble()*.1,
                        pos.getY()+height/16.0+.04, pos.getZ()+.5, 0, .015, 0);
        }
    }
}
