package com.wagyumon.feature.polesign;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.util.ArrayList;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

public final class PoleSignCommands {
    private static final SimpleCommandExceptionType NOT_SIGN = error("해당 위치에 폴사인이 없습니다.");
    private static final SimpleCommandExceptionType INVALID_NUMBER = error("와일드존 번호는 1~3자리 숫자여야 합니다. 예: 01");
    private static final SimpleCommandExceptionType INVALID_BANNERS = error("광고는 textures/로 시작하는 PNG 리소스 ID를 쉼표로 구분해 1~32개 입력하세요.");
    private static final SimpleCommandExceptionType INVALID_TRANSITION = error("전환 효과는 fade, slide, flip, none 중 하나입니다.");
    private static SimpleCommandExceptionType error(String message) { return new SimpleCommandExceptionType(Component.literal(message)); }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("polesign").requires(source -> source.hasPermission(2))
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                    .then(Commands.literal("number").then(Commands.argument("number", StringArgumentType.word()).executes(ctx -> {
                        String number = StringArgumentType.getString(ctx, "number");
                        if (!number.matches("[0-9]{1,3}")) throw INVALID_NUMBER.create();
                        find(ctx).setNumber(number);
                        return success(ctx, "와일드존 번호: " + number);
                    })))
                    .then(Commands.literal("interval").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 86400)).executes(ctx -> {
                        int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                        find(ctx).setInterval(seconds);
                        return success(ctx, "광고 교체 간격: " + seconds + "초");
                    })))
                    .then(Commands.literal("transition").then(Commands.argument("effect", StringArgumentType.word())
                        .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(PoleSignBlockEntity.TRANSITIONS, builder))
                        .executes(ctx -> {
                            String effect = StringArgumentType.getString(ctx, "effect");
                            if (!PoleSignBlockEntity.TRANSITIONS.contains(effect)) throw INVALID_TRANSITION.create();
                            find(ctx).setTransition(effect);
                            return success(ctx, "광고 전환 효과: " + effect);
                        })))
                    .then(Commands.literal("banners").then(Commands.argument("textures", StringArgumentType.greedyString()).executes(ctx -> {
                        String[] entries = StringArgumentType.getString(ctx, "textures").split(",", -1);
                        if (entries.length > PoleSignBlockEntity.MAX_BANNERS) throw INVALID_BANNERS.create();
                        var textures = new ArrayList<ResourceLocation>();
                        for (String entry : entries) {
                            ResourceLocation id = ResourceLocation.tryParse(entry.trim());
                            if (id == null || !PoleSignBlockEntity.validTexture(id)) throw INVALID_BANNERS.create();
                            textures.add(id);
                        }
                        find(ctx).setBanners(textures);
                        return success(ctx, "광고 이미지 " + textures.size() + "개를 지정했습니다.");
                    })))
                    .then(Commands.literal("reset").executes(ctx -> {
                        find(ctx).resetBanners();
                        return success(ctx, "config 폴더 광고로 되돌렸습니다. 폴더가 비어 있으면 기본 광고를 표시합니다.");
                    }))));
    }
    private static PoleSignBlockEntity find(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        var level = ctx.getSource().getLevel();
        BlockState state = level.getBlockState(pos);
        if (!state.is(PoleSigns.BLOCK)) throw NOT_SIGN.create();
        BlockPos base = pos.below(state.getValue(PoleSignBlock.PART));
        if (!(level.getBlockEntity(base) instanceof PoleSignBlockEntity sign)) throw NOT_SIGN.create();
        return sign;
    }
    private static int success(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendSuccess(() -> Component.literal(message), true);
        return 1;
    }
    private PoleSignCommands() {}
}
