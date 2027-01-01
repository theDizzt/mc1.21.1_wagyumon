package com.wagyumon.feature.editor;

import com.wagyumon.feature.polesign.PoleSigns;
import com.wagyumon.feature.polesign.PoleSignBlock;
import com.wagyumon.feature.polesign.PoleSignBlockEntity;
import com.wagyumon.feature.signboard.SignBoardEntity;
import com.wagyumon.feature.signboard.SignBoards;
import com.wagyumon.feature.statue.StatueBlock;
import com.wagyumon.feature.statue.StatueBlockEntity;
import com.wagyumon.feature.region.RegionEditor;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import java.util.List;
import net.minecraft.world.level.Level;

/**
 * Map, trainer and Pokémon editor tools. Editable blocks (pole signs, sign boards, statues, gate displays, fountain
 * nozzles) have no tool: an OP in creative mode right-clicks the block itself to open its edit form.
 */
public final class EditorTools {
    /** Tool kind = index. */
    private static final String[] IDS = {"map_editor", "trainer_editor", "pokemon_editor"};
    private static final int POKEMON = 2;
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("wagyumon", path); }

    public static void register() {
        BlockForms.INSTANCE.register();
        for (int i = 0; i < IDS.length; i++) Registry.register(BuiltInRegistries.ITEM, id(IDS[i]), new Tool(i));
        // Register before trainer dialogue so the editor consumes the interaction first.
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player.getItemInHand(hand).getItem() instanceof Tool tool)) return InteractionResult.PASS;
            if (player instanceof ServerPlayer admin && allowed(admin)) {
                String trainer = entity.getTags().stream().filter(tag -> tag.startsWith("wagyumon.trainer."))
                        .map(tag -> tag.substring("wagyumon.trainer.".length())).filter(value -> value.matches("[a-z0-9_-]{1,48}"))
                        .findFirst().orElse(null);
                if (tool.kind == POKEMON) pokemonTarget(admin, entity);
                else if (tool.kind == 1 && trainer != null) com.wagyumon.feature.trainer.TrainerPlacement.wandEntity(admin, entity);
                else admin.sendSystemMessage(Component.literal("트레이너 편집 도구로 와규몬 트레이너를 우클릭하세요."));
            }
            return InteractionResult.SUCCESS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player.getItemInHand(hand).getItem() instanceof Tool tool)) return InteractionResult.PASS;
            if (player instanceof ServerPlayer admin && allowed(admin)) {
                // Trainer tool: block = place screen, Shift+block = move the selected NPC there ([01] wand placement).
                if (tool.kind == 1) com.wagyumon.feature.trainer.TrainerPlacement.wandBlock(admin, hit);
                else tool.block(admin, hit.getBlockPos());
            }
            return InteractionResult.SUCCESS;
        });
        // OP (level 2) in creative mode: right-clicking an editable block opens its menu without a tool.
        // Sneaking keeps vanilla behaviour so blocks can still be placed against it. Both sides decide
        // identically (permission level is synced to the client), so the click is sent and handled once.
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (hand != InteractionHand.MAIN_HAND || !player.isCreative() || player.isShiftKeyDown() || !player.hasPermissions(2)) {
                return InteractionResult.PASS;
            }
            if (!editable(level.getBlockState(hit.getBlockPos()))) return InteractionResult.PASS;
            if (player instanceof ServerPlayer admin) openBlockMenu(admin, hit.getBlockPos());
            return InteractionResult.SUCCESS;
        });
    }

    /**
     * Old fixed-shape nozzles: still registered so placed ones keep working, but the one fountain_nozzle now does every
     * shape (creative right-click opens its settings), so they are no longer offered.
     */
    private static final java.util.Set<String> HIDDEN = java.util.Set.of("fountain_arc", "fountain_multi", "fountain_musical");

    public static void registerTab() {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id("main"), FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.wagyumon"))
                .icon(() -> new ItemStack(BuiltInRegistries.ITEM.get(id("map_editor"))))
                .displayItems((parameters, output) -> {
                    BuiltInRegistries.ITEM.forEach(item -> {
                        ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
                        if (key.getNamespace().equals("wagyumon") && !key.getPath().equals("technical_machine")
                                && !HIDDEN.contains(key.getPath())) output.accept(item);
                    });
                    com.wagyumon.feature.tm.TechnicalMachines.creativeStacks().forEach(output::accept);
                }).build());
    }

    private static boolean allowed(ServerPlayer player) {
        if (!player.isSpectator() && player.createCommandSourceStack().hasPermission(2)) return true;
        player.sendSystemMessage(Component.literal("관리자(OP 레벨 2 이상)만 편집 도구를 사용할 수 있습니다.").withStyle(ChatFormatting.RED));
        return false;
    }
    private static void title(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal("[와규몬 편집] " + text + " — 채팅을 열어 항목을 클릭하세요.").withStyle(ChatFormatting.GOLD));
    }
    private static void option(ServerPlayer player, String label, String command) {
        player.sendSystemMessage(Component.literal("[" + label + "]").withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("값을 입력하거나 수정한 뒤 Enter로 적용\n" + command)))));
    }
    private static String at(ServerPlayer player, BlockPos pos, String command) {
        return "/execute in " + player.level().dimension().location() + " run wm " + command + " "
                + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " ";
    }
    private static boolean editable(net.minecraft.world.level.block.state.BlockState state) {
        return state.is(PoleSigns.BLOCK) || state.is(SignBoards.BLOCK) || state.getBlock() instanceof StatueBlock
                || state.is(com.wagyumon.feature.gatedisplay.GateDisplays.BLOCK)
                || state.is(com.wagyumon.feature.station.StationSigns.BLOCK)
                || state.is(com.wagyumon.feature.station.StationSigns.ENTRANCE)
                || state.is(com.wagyumon.feature.furniture.GardenLights.SPOT)
                || (state.getBlock() instanceof com.wagyumon.feature.water.WaterEffectBlock nozzle
                    && nozzle.kind() != com.wagyumon.feature.water.WaterEffectBlock.Kind.MIST);
    }
    /**
     * Edit GUI for a pole sign, sign board or statue at pos; the chat-click menu remains only as a
     * fallback for clients that cannot show it. Returns false when nothing editable is there.
     */
    private static boolean openBlockMenu(ServerPlayer player, BlockPos pos) {
        if (BlockForms.open(player, pos)) return true;
        var level = player.serverLevel();
        if (level.getBlockState(pos).is(PoleSigns.BLOCK)) {
            BlockPos base = pos.below(level.getBlockState(pos).getValue(PoleSignBlock.PART));
            if (!(level.getBlockEntity(base) instanceof PoleSignBlockEntity sign)) return false;
            title(player, "폴사인 " + sign.number());
            String command = at(player, base, "polesign");
            option(player, "와일드존 번호", command + "number " + sign.number());
            option(player, "광고 간격(초)", command + "interval " + sign.intervalSeconds());
            option(player, "광고 리소스 목록 입력", command + "banners ");
            option(player, "config 폴더 광고 사용", command + "reset");
            return true;
        }
        if (level.getBlockEntity(pos) instanceof SignBoardEntity sign) {
            title(player, "간판 디자인: " + sign.design());
            option(player, "디자인 목록", "/wm signboard list");
            option(player, "디자인 ID 입력", at(player, pos, "signboard"));
            return true;
        }
        if (level.getBlockEntity(pos) instanceof StatueBlockEntity statue) {
            statueMenu(player, pos, statue);
            return true;
        }
        return false;
    }
    private static void statueMenu(ServerPlayer player, BlockPos pos, StatueBlockEntity s) {
        title(player, "포켓몬 석상: " + s.species());
        String c = at(player, pos, "statue");
        option(player, "포켓몬", c + "species " + s.species().replace("cobblemon:", ""));
        option(player, "특성(폼·이로치 등 aspects, 쉼표 구분, 비우기=none)", c + "aspects " + (s.aspects().isEmpty() ? "none" : s.aspects()));
        option(player, "자세 " + String.join("/", StatueBlockEntity.POSES), c + "pose " + s.pose());
        option(player, "재질 " + String.join("/", StatueBlockEntity.MATERIALS), c + "material " + s.material());
        option(player, "크기", c + "scale " + s.scale());
        option(player, "회전: 방향 앞뒤기울기 좌우기울기", c + "rotation " + s.yaw() + " " + s.pitch() + " " + s.roll());
        option(player, "나를 바라보게", c + "face");
        option(player, "위치 보정 오른쪽 위 앞", c + "offset " + s.offsetX() + " " + s.offsetY() + " " + s.offsetZ());
        option(player, "받침대에 자동 맞춤 " + (s.autoGround() ? "켜짐" : "꺼짐"), c + "ground " + !s.autoGround());
        option(player, "움직임 " + (s.animated() ? "켜짐" : "꺼짐"), c + "animated " + !s.animated());
        boolean pedestal = player.serverLevel().getBlockState(pos).getValue(StatueBlock.PEDESTAL);
        option(player, "받침대 " + (pedestal ? "보임" : "숨김"), c + "pedestal " + !pedestal);
        option(player, "물줄기 " + (s.jet() ? "켜짐" : "꺼짐"), c + "jet " + !s.jet());
        option(player, "물줄기 시작점 보정 (입 기준) 오른쪽 위 앞", c + "jetorigin " + s.jetX() + " " + s.jetY() + " " + s.jetZ());
        option(player, "물줄기 각도 세기", c + "jetaim " + s.jetPitch() + " " + s.jetPower());
    }
    /** Pokémon editor tool on an entity: a player opens that player's party/PC, an owned Pokémon opens its owner's. */
    private static void pokemonTarget(ServerPlayer admin, net.minecraft.world.entity.Entity entity) {
        ServerPlayer target = null;
        if (entity instanceof ServerPlayer player) target = player;
        else if (entity instanceof com.cobblemon.mod.common.entity.pokemon.PokemonEntity pokemon
                && pokemon.getOwner() instanceof ServerPlayer owner) target = owner;
        if (target == null) {
            admin.sendSystemMessage(Component.literal("플레이어나 플레이어의 포켓몬을 우클릭하세요. 허공 우클릭은 내 포켓몬을 엽니다.").withStyle(ChatFormatting.YELLOW));
            return;
        }
        openPokemonEditor(admin, target);
    }
    private static void openPokemonEditor(ServerPlayer admin, ServerPlayer target) {
        if (!com.wagyumon.feature.editor.PokemonEditor.INSTANCE.open(admin, target)) {
            admin.sendSystemMessage(Component.literal("편집 화면을 열 수 없습니다. 클라이언트에 Wagyumon 이 설치되어 있는지 확인하세요.").withStyle(ChatFormatting.RED));
        }
    }

    private static final class Tool extends Item {
        private final int kind;
        private Tool(int kind) { super(new Item.Properties().stacksTo(1)); this.kind = kind; }

        @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(Component.translatable(kind == 1 ? "item.wagyumon.trainer_editor.help"
                    : kind == POKEMON ? "item.wagyumon.pokemon_editor.help" : "item.wagyumon.editor.help").withStyle(ChatFormatting.GRAY));
            if (kind == 0) lines.add(Component.translatable("item.wagyumon.map_editor.help").withStyle(ChatFormatting.GRAY));
            if (kind == 1) for (String key : new String[]{"place", "select", "move"})
                lines.add(Component.translatable("item.wagyumon.trainer_editor.help." + key).withStyle(ChatFormatting.GRAY));
        }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            if (player instanceof ServerPlayer admin && allowed(admin)) menu(admin);
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
        }
        private void menu(ServerPlayer player) {
            if (kind == 0) {
                // Region edit form (name, town-map display, fly, habitat); the chat menu is only a fallback.
                if (MapForms.openRegion(player)) return;
                title(player, "맵 영역: 블록 우클릭=지점1, 웅크려 우클릭=지점2");
                option(player, "영역 생성: ID와 이름 입력", "/wm region edit create ");
                option(player, "범위 교체: ID 입력", "/wm region edit bounds ");
                String[] fields = {"name", "description", "priority", "music", "titleColor"};
                String[] labels = {"이름", "설명", "우선순위", "음악", "진입 연출 색상"};
                for (int i = 0; i < fields.length; i++) option(player, labels[i] + ": ID와 값 입력", "/wm region edit " + fields[i] + " ");
                option(player, "영역 목록", "/wm region list");
                option(player, "포켓몬 스폰 편집 GUI 열기", "/wm spawn edit");
                option(player, "스폰 설정: 영역ID set 번호 서식지 최소레벨 최대레벨 가중치 포켓몬", "/wm spawn edit ");
                option(player, "스폰 삭제: 영역ID remove 번호", "/wm spawn edit ");
                option(player, "스폰 번호 목록: 영역ID show", "/wm spawn edit ");
                option(player, "기본 스폰 대체: 영역ID replaceDefault true/false", "/wm spawn edit ");
                option(player, "영역 스폰 켜기/끄기: true/false", "/wm spawn edit enabled ");
                option(player, "현재 영역 스폰 확인", "/wm spawn here");
                option(player, "선택 해제", "/wm region edit clear");
            } else if (kind == 1) {
                com.wagyumon.feature.trainer.TrainerEditorUi.open(player, "");
            } else if (kind == POKEMON) {
                openPokemonEditor(player, player);
            }
        }
        private void block(ServerPlayer player, BlockPos pos) {
            if (kind == 0) RegionEditor.INSTANCE.select(player, pos, player.isShiftKeyDown()); //허공 우클릭 = 편집 화면
            else menu(player);
        }
    }
    private EditorTools() {}
}
