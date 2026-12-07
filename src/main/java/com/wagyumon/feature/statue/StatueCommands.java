package com.wagyumon.feature.statue;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.util.Locale;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** `/wm statue <pos> ...` — the right-click edit menu suggests these with current values filled in. */
public final class StatueCommands {
    private static final SimpleCommandExceptionType NOT_STATUE = error("해당 위치에 포켓몬 석상이 없습니다.");
    private static final SimpleCommandExceptionType UNKNOWN_SPECIES = error("알 수 없는 포켓몬입니다. 예: pikachu 또는 cobblemon:pikachu");
    private static final SimpleCommandExceptionType INVALID_ASPECTS = error("특성(aspects)은 영문 소문자/숫자/_/-/= 를 쉼표로 구분해 입력하세요. 비우려면 none");
    private static final SimpleCommandExceptionType INVALID_POSE = error("자세: " + String.join(", ", StatueBlockEntity.POSES));
    private static final SimpleCommandExceptionType INVALID_MATERIAL = error("재질: " + String.join(", ", StatueBlockEntity.MATERIALS));
    private static SimpleCommandExceptionType error(String message) { return new SimpleCommandExceptionType(Component.literal(message)); }

    public static void register(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("statue").requires(source -> source.hasPermission(2))
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                    .then(Commands.literal("species").then(Commands.argument("species", StringArgumentType.greedyString())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(PokemonSpecies.getSpecies().stream()
                                .map(species -> species.getResourceIdentifier().getPath()), builder))
                        .executes(ctx -> {
                            String raw = StringArgumentType.getString(ctx, "species").trim().toLowerCase(Locale.ROOT);
                            ResourceLocation id = ResourceLocation.tryParse(raw.contains(":") ? raw : "cobblemon:" + raw);
                            if (id == null || PokemonSpecies.getByIdentifier(id) == null) throw UNKNOWN_SPECIES.create();
                            find(ctx).setSpecies(id.toString());
                            return success(ctx, "석상 포켓몬: " + id);
                        })))
                    .then(Commands.literal("aspects").then(Commands.argument("aspects", StringArgumentType.greedyString()).executes(ctx -> {
                        String raw = StringArgumentType.getString(ctx, "aspects").trim().toLowerCase(Locale.ROOT).replace(" ", "");
                        String value = raw.equals("none") ? "" : raw;
                        if (!StatueBlockEntity.validAspects(value)) throw INVALID_ASPECTS.create();
                        find(ctx).setAspects(value);
                        return success(ctx, value.isEmpty() ? "특성 초기화" : "특성: " + value);
                    })))
                    .then(Commands.literal("pose").then(Commands.argument("pose", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(StatueBlockEntity.POSES, builder))
                        .executes(ctx -> {
                            String pose = StringArgumentType.getString(ctx, "pose").toLowerCase(Locale.ROOT);
                            if (!StatueBlockEntity.POSES.contains(pose)) throw INVALID_POSE.create();
                            find(ctx).setPose(pose);
                            return success(ctx, "자세: " + pose);
                        })))
                    .then(Commands.literal("material").then(Commands.argument("material", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(StatueBlockEntity.MATERIALS, builder))
                        .executes(ctx -> {
                            String material = StringArgumentType.getString(ctx, "material").toLowerCase(Locale.ROOT);
                            if (!StatueBlockEntity.MATERIALS.contains(material)) throw INVALID_MATERIAL.create();
                            find(ctx).setMaterial(material);
                            return success(ctx, "재질: " + material);
                        })))
                    .then(Commands.literal("scale").then(Commands.argument("scale", FloatArgumentType.floatArg(0.05F, 16F)).executes(ctx -> {
                        float scale = FloatArgumentType.getFloat(ctx, "scale");
                        find(ctx).setScale(scale);
                        return success(ctx, "크기: " + scale);
                    })))
                    .then(Commands.literal("rotation").then(angle("yaw").then(angle("pitch").then(angle("roll").executes(ctx -> {
                        float yaw = FloatArgumentType.getFloat(ctx, "yaw"), pitch = FloatArgumentType.getFloat(ctx, "pitch"),
                                roll = FloatArgumentType.getFloat(ctx, "roll");
                        find(ctx).setRotation(yaw, pitch, roll);
                        return success(ctx, "회전: 방향 " + yaw + " / 앞뒤 기울기 " + pitch + " / 좌우 기울기 " + roll);
                    })))))
                    .then(Commands.literal("face").executes(ctx -> {
                        StatueBlockEntity statue = find(ctx);
                        BlockPos pos = statue.getBlockPos();
                        Vec3 at = ctx.getSource().getPosition();
                        float yaw = (float) (Mth.atan2(at.z - (pos.getZ() + 0.5), at.x - (pos.getX() + 0.5)) * Mth.RAD_TO_DEG) - 90F;
                        yaw = Math.round(yaw / 15F) * 15F;
                        statue.setRotation(yaw, statue.pitch(), statue.roll());
                        return success(ctx, "나를 바라보도록 회전: " + Mth.wrapDegrees(yaw));
                    }))
                    .then(Commands.literal("offset").then(coordinate("x", 8).then(coordinate("y", 8).then(coordinate("z", 8).executes(ctx -> {
                        find(ctx).setOffset(FloatArgumentType.getFloat(ctx, "x"), FloatArgumentType.getFloat(ctx, "y"), FloatArgumentType.getFloat(ctx, "z"));
                        return success(ctx, "위치 보정을 바꿨습니다. (x=오른쪽, y=위, z=앞)");
                    })))))
                    .then(Commands.literal("animated").then(Commands.argument("value", BoolArgumentType.bool()).executes(ctx -> {
                        boolean value = BoolArgumentType.getBool(ctx, "value");
                        find(ctx).setAnimated(value);
                        return success(ctx, value ? "움직이는 석상" : "멈춘 석상");
                    })))
                    .then(Commands.literal("pedestal").then(Commands.argument("value", BoolArgumentType.bool()).executes(ctx -> {
                        StatueBlockEntity statue = find(ctx);
                        boolean value = BoolArgumentType.getBool(ctx, "value");
                        var level = ctx.getSource().getLevel();
                        level.setBlock(statue.getBlockPos(), statue.getBlockState().setValue(StatueBlock.PEDESTAL, value), 3);
                        return success(ctx, value ? "받침대 표시" : "받침대 숨김");
                    })))
                    .then(Commands.literal("ground").then(Commands.argument("value", BoolArgumentType.bool()).executes(ctx -> {
                        boolean value = BoolArgumentType.getBool(ctx, "value");
                        find(ctx).setAutoGround(value);
                        return success(ctx, value ? "받침대에 자동으로 맞춤" : "자동 맞춤 끔 (모델 원점 기준)");
                    })))
                    .then(Commands.literal("jet").then(Commands.argument("value", BoolArgumentType.bool()).executes(ctx -> {
                        boolean value = BoolArgumentType.getBool(ctx, "value");
                        find(ctx).setJet(value);
                        return success(ctx, value ? "물줄기 켜기" : "물줄기 끄기");
                    })))
                    .then(Commands.literal("jetorigin").then(coordinate("x", 16).then(coordinate("y", 16).then(coordinate("z", 16).executes(ctx -> {
                        find(ctx).setJetOrigin(FloatArgumentType.getFloat(ctx, "x"), FloatArgumentType.getFloat(ctx, "y"), FloatArgumentType.getFloat(ctx, "z"));
                        return success(ctx, "물줄기 시작점 보정을 바꿨습니다. 입 위치 기준 (x=오른쪽, y=위, z=앞)");
                    })))))
                    .then(Commands.literal("jetaim").then(Commands.argument("pitch", FloatArgumentType.floatArg(-90F, 90F))
                        .then(Commands.argument("power", FloatArgumentType.floatArg(0F, 1.5F)).executes(ctx -> {
                            find(ctx).setJetAim(FloatArgumentType.getFloat(ctx, "pitch"), FloatArgumentType.getFloat(ctx, "power"));
                            return success(ctx, "물줄기 각도/세기를 바꿨습니다.");
                        }))))));
    }
    private static RequiredArgumentBuilder<CommandSourceStack, Float> angle(String name) {
        return Commands.argument(name, FloatArgumentType.floatArg(-360F, 360F));
    }
    private static RequiredArgumentBuilder<CommandSourceStack, Float> coordinate(String name, float limit) {
        return Commands.argument(name, FloatArgumentType.floatArg(-limit, limit));
    }
    private static StatueBlockEntity find(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        BlockPos pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos");
        if (!(ctx.getSource().getLevel().getBlockEntity(pos) instanceof StatueBlockEntity statue)) throw NOT_STATUE.create();
        return statue;
    }
    private static int success(CommandContext<CommandSourceStack> ctx, String message) {
        ctx.getSource().sendSuccess(() -> Component.literal(message), true);
        return 1;
    }
    private StatueCommands() {}
}
