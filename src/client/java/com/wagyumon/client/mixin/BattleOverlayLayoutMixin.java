package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress;
import com.cobblemon.mod.common.client.battle.ClientBallDisplay;
import com.cobblemon.mod.common.client.gui.battle.BattleOverlay;
import com.cobblemon.mod.common.client.render.models.blockbench.PosableState;
import com.cobblemon.mod.common.pokemon.Gender;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobblemon.mod.common.pokemon.status.PersistentStatus;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wagyumon.client.battle.BattleHud;
import kotlin.Triple;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 배틀 HUD 타일: 위치를 옮기고, Cobblemon 타일 텍스처·글자 대신 {@link BattleHud} 디자인으로 그린다.
 * 초상화(3D 모델)와 몬스터볼 연출은 Cobblemon 이 그대로 그린다.
 * 대상 선택 화면 등 다른 곳에서 부르는 drawBattleTile 은 건드리지 않는다.
 */
@Mixin(BattleOverlay.class)
public abstract class BattleOverlayLayoutMixin {
    private static final String DRAW_BATTLE_TILE = "Lcom/cobblemon/mod/common/client/gui/battle/BattleOverlay;drawBattleTile";
    private static final String DRAW_SCALED_TEXT = "Lcom/cobblemon/mod/common/client/render/RenderHelperKt;drawScaledText$default";
    private static final String DRAW_SCALED_TEXT_RIGHT = "Lcom/cobblemon/mod/common/client/render/RenderHelperKt;drawScaledTextJustifiedRight$default";
    private static final String BLITK = "Lcom/cobblemon/mod/common/api/gui/GuiUtilsKt;blitk$default";

    /** drawTile 에서 부른 drawBattleTile 이 도는 동안 true: 원래 텍스처·글자를 건너뛴다. */
    @Unique private static boolean wagyumon$custom;

    @Inject(method = "render", at = @At("HEAD"))
    private void wagyumon$beginFrame(GuiGraphics graphics, DeltaTracker delta, CallbackInfo callback) {
        BattleHud.beginFrame();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void wagyumon$endFrame(GuiGraphics graphics, DeltaTracker delta, CallbackInfo callback) {
        BattleHud.endFrame();
    }

    @WrapOperation(method = "drawTile", remap = false, at = @At(value = "INVOKE", target = DRAW_BATTLE_TILE, remap = false))
    private void wagyumon$drawTile(BattleOverlay overlay, GuiGraphics graphics, float x, float y, float partialTicks,
            boolean reversed, Species species, int level, MutableComponent displayName, Gender gender,
            PersistentStatus status, PosableState state, Triple<Float, Float, Float> colour, float opacity,
            ClientBallDisplay ballState, int maxHealth, float health, boolean isSelected, boolean isHovered,
            boolean isCompact, MutableComponent actorDisplayName, boolean isFlatHealth, PokedexEntryProgress dexState,
            Operation<Void> original,
            @Local(argsOnly = true, ordinal = 0) boolean left, @Local(argsOnly = true, ordinal = 0) int rank,
            @Local(ordinal = 0) Pokemon truePokemon) {
        float tileY = left ? BattleHud.playerTileY(y, isCompact) : y;
        BattleHud.drawTileBack(graphics, x, tileY, isCompact, reversed, left, opacity);
        wagyumon$custom = true;
        try {
            original.call(overlay, graphics, x, tileY, partialTicks, reversed, species, level, displayName, gender, status,
                    state, colour, opacity, ballState, maxHealth, health, isSelected, isHovered, isCompact,
                    actorDisplayName, isFlatHealth, dexState);
        } finally {
            wagyumon$custom = false;
        }
        BattleHud.drawTileFront(graphics, x, tileY, isCompact, reversed, left, level, displayName, gender, status,
                maxHealth, health, isFlatHealth, dexState, left ? truePokemon : null, opacity,
                com.wagyumon.client.battle.BattleStatStages.of(left, rank));
    }

    @WrapOperation(method = "drawBattleTile", remap = false, at = @At(value = "INVOKE", target = BLITK, remap = false))
    private void wagyumon$skipBlit(PoseStack pose, ResourceLocation texture, Number x, Number y, Number height, Number width,
            Number u, Number v, Number textureWidth, Number textureHeight, Number blitOffset, Number red, Number green,
            Number blue, Number alpha, boolean blend, float scale, int mask, Object marker, Operation<Void> original) {
        if (wagyumon$custom) return;
        original.call(pose, texture, x, y, height, width, u, v, textureWidth, textureHeight, blitOffset, red, green, blue,
                alpha, blend, scale, mask, marker);
    }

    @WrapOperation(method = "drawBattleTile", remap = false, at = @At(value = "INVOKE", target = DRAW_SCALED_TEXT, remap = false))
    private void wagyumon$skipText(GuiGraphics graphics, ResourceLocation font, MutableComponent text, Number x, Number y,
            float scale, Number opacity, int maxWidth, int colour, boolean centered, boolean shadow,
            Integer mouseX, Integer mouseY, int mask, Object marker, Operation<Void> original) {
        if (wagyumon$custom) return;
        original.call(graphics, font, text, x, y, scale, opacity, maxWidth, colour, centered, shadow, mouseX, mouseY, mask, marker);
    }

    @WrapOperation(method = "drawBattleTile", remap = false, at = @At(value = "INVOKE", target = DRAW_SCALED_TEXT_RIGHT, remap = false))
    private void wagyumon$skipTextRight(GuiGraphics graphics, ResourceLocation font, MutableComponent text, Number x, Number y,
            float scale, Number opacity, int maxWidth, int colour, boolean shadow, int mask, Object marker,
            Operation<Void> original) {
        if (wagyumon$custom) return;
        original.call(graphics, font, text, x, y, scale, opacity, maxWidth, colour, shadow, mask, marker);
    }
}
