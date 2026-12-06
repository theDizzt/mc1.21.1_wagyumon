package com.wagyumon.feature.editor;

import com.wagyumon.feature.polesign.PoleSigns;
import com.wagyumon.feature.polesign.PoleSignBlock;
import com.wagyumon.feature.polesign.PoleSignBlockEntity;
import com.wagyumon.feature.signboard.SignBoardEntity;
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

/** Menus suggest commands rather than executing edits with hidden/default values. */
public final class EditorTools {
    private static final String[] IDS = {"map_editor", "trainer_editor", "pole_sign_editor", "sign_board_editor"};
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("wagyumon", path); }

    public static void register() {
        for (int i = 0; i < IDS.length; i++) Registry.register(BuiltInRegistries.ITEM, id(IDS[i]), new Tool(i));
        // Register before trainer dialogue so the editor consumes the interaction first.
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!(player.getItemInHand(hand).getItem() instanceof Tool tool)) return InteractionResult.PASS;
            if (player instanceof ServerPlayer admin && allowed(admin)) {
                String trainer = entity.getTags().stream().filter(tag -> tag.startsWith("wagyumon.trainer."))
                        .map(tag -> tag.substring("wagyumon.trainer.".length())).filter(value -> value.matches("[a-z0-9_-]{1,48}"))
                        .findFirst().orElse(null);
                if (tool.kind == 1 && trainer != null) trainerMenu(admin, trainer);
                else admin.sendSystemMessage(Component.literal("트레이너 편집 도구로 와규몬 트레이너를 우클릭하세요."));
            }
            return InteractionResult.SUCCESS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!(player.getItemInHand(hand).getItem() instanceof Tool tool)) return InteractionResult.PASS;
            if (player instanceof ServerPlayer admin && allowed(admin)) tool.block(admin, hit.getBlockPos());
            return InteractionResult.SUCCESS;
        });
    }

    public static void registerTab() {
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id("main"), FabricItemGroup.builder()
                .title(Component.translatable("itemGroup.wagyumon"))
                .icon(() -> new ItemStack(BuiltInRegistries.ITEM.get(id("map_editor"))))
                .displayItems((parameters, output) -> BuiltInRegistries.ITEM.forEach(item -> {
                    if (BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("wagyumon")) output.accept(item);
                })).build());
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
    private static void trainerMenu(ServerPlayer player, String id) {
        title(player, "트레이너 " + id + " (같은 ID의 NPC 전체에 적용)");
        String[] fields = {"name", "skinPlayer", "battleMusic", "winMessage", "loseMessage", "cooldownSeconds", "skill", "experience", "rewardOnce"};
        String[] labels = {"이름", "스킨 플레이어", "배틀 음악", "승리 대사", "패배 대사", "재도전 대기(초)", "배틀 난이도(0~5)", "보상 경험치", "첫 승리만 보상(true/false)"};
        for (int i = 0; i < fields.length; i++) option(player, labels[i], "/wm trainer edit " + fields[i] + " " + id + " ");
        option(player, "파티: 번호와 포켓몬 입력", "/wm trainer edit party " + id + " ");
        option(player, "대사: 번호와 문구 입력", "/wm trainer edit dialogue " + id + " ");
        option(player, "아이템 보상: 번호 set 아이템ID 수량 / 번호 remove", "/wm trainer edit reward " + id + " ");
        option(player, "이동 켜기/끄기: true 또는 false", "/wm trainer edit patrol " + id + " enabled ");
        option(player, "이동 속도: 0.1~2.0", "/wm trainer edit patrol " + id + " speed ");
        option(player, "순환 이동", "/wm trainer edit patrol " + id + " loop");
        option(player, "왕복 이동", "/wm trainer edit patrol " + id + " ping_pong");
        option(player, "경로: 번호 set 상대X 상대Y 상대Z 대기틱 / 번호 remove", "/wm trainer edit patrol " + id + " point ");
    }

    private static final class Tool extends Item {
        private final int kind;
        private Tool(int kind) { super(new Item.Properties().stacksTo(1)); this.kind = kind; }

        @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> lines, TooltipFlag flag) {
            lines.add(Component.translatable("item.wagyumon.editor.help").withStyle(ChatFormatting.GRAY));
            if (kind == 0) lines.add(Component.translatable("item.wagyumon.map_editor.help").withStyle(ChatFormatting.GRAY));
        }

        @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            if (player instanceof ServerPlayer admin && allowed(admin)) menu(admin);
            return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
        }
        private void menu(ServerPlayer player) {
            if (kind == 0) {
                title(player, "맵 영역: 블록 우클릭=지점1, 웅크려 우클릭=지점2");
                option(player, "영역 생성: ID와 이름 입력", "/wm region edit create ");
                option(player, "범위 교체: ID 입력", "/wm region edit bounds ");
                String[] fields = {"name", "description", "priority", "music", "titleColor"};
                String[] labels = {"이름", "설명", "우선순위", "음악", "진입 연출 색상"};
                for (int i = 0; i < fields.length; i++) option(player, labels[i] + ": ID와 값 입력", "/wm region edit " + fields[i] + " ");
                option(player, "영역 목록", "/wm region list");
                option(player, "스폰 설정: 영역ID set 번호 서식지 최소레벨 최대레벨 가중치 포켓몬", "/wm spawn edit ");
                option(player, "스폰 삭제: 영역ID remove 번호", "/wm spawn edit ");
                option(player, "스폰 번호 목록: 영역ID show", "/wm spawn edit ");
                option(player, "기본 스폰 대체: 영역ID replaceDefault true/false", "/wm spawn edit ");
                option(player, "영역 스폰 켜기/끄기: true/false", "/wm spawn edit enabled ");
                option(player, "현재 영역 스폰 확인", "/wm spawn here");
                option(player, "선택 해제", "/wm region edit clear");
            } else if (kind == 1) {
                title(player, "트레이너를 우클릭하면 해당 ID의 편집 메뉴가 열립니다");
                option(player, "새 트레이너: ID와 이름 입력", "/wm trainer edit create ");
                option(player, "트레이너 배치: ID 입력", "/wm trainer spawn ");
                option(player, "트레이너 목록", "/wm trainer list");
            } else {
                title(player, kind == 2 ? "폴사인 블록의 어느 부분이든 우클릭하세요" : "입체 간판 블록을 우클릭하세요");
                if (kind == 3) option(player, "디자인 목록", "/wm signboard list");
            }
        }
        private void block(ServerPlayer player, BlockPos pos) {
            var level = player.serverLevel();
            if (kind == 0) {
                RegionEditor.INSTANCE.select(player, pos, player.isShiftKeyDown());
                menu(player);
            } else if (kind == 2 && level.getBlockState(pos).is(PoleSigns.BLOCK)) {
                BlockPos base = pos.below(level.getBlockState(pos).getValue(PoleSignBlock.PART));
                if (!(level.getBlockEntity(base) instanceof PoleSignBlockEntity sign)) return;
                title(player, "폴사인 " + sign.number());
                String command = at(player, base, "polesign");
                option(player, "와일드존 번호", command + "number " + sign.number());
                option(player, "광고 간격(초)", command + "interval " + sign.intervalSeconds());
                option(player, "광고 리소스 목록 입력", command + "banners ");
                option(player, "config 폴더 광고 사용", command + "reset");
            } else if (kind == 3 && level.getBlockEntity(pos) instanceof SignBoardEntity sign) {
                title(player, "간판 디자인: " + sign.design());
                option(player, "디자인 목록", "/wm signboard list");
                option(player, "디자인 ID 입력", at(player, pos, "signboard"));
            } else menu(player);
        }
    }
    private EditorTools() {}
}
