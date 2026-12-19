package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.interact.wheel.InteractWheelGUI;
import com.cobblemon.mod.common.client.gui.interact.wheel.InteractWheelGuiFactoryKt;
import com.cobblemon.mod.common.client.gui.interact.wheel.InteractWheelOption;
import com.cobblemon.mod.common.client.gui.interact.wheel.Orientation;
import com.cobblemon.mod.common.net.messages.client.PlayerInteractOptionsPacket;
import com.google.common.collect.Multimap;
import com.llamalad7.mixinextras.sugar.Local;
import com.wagyumon.client.network.WagyumonClientNetwork;
import com.wagyumon.feature.card.CardFriendActionPayload;
import java.util.UUID;
import kotlin.Unit;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = InteractWheelGuiFactoryKt.class, remap = false)
public abstract class PlayerCardWheelMixin {
    @Inject(method = "createPlayerInteractGui", at = @At(value = "NEW",
            target = "com/cobblemon/mod/common/client/gui/interact/wheel/InteractWheelGUI"))
    private static void wagyumon$cards(PlayerInteractOptionsPacket packet, CallbackInfoReturnable<InteractWheelGUI> cir,
            @Local Multimap<Orientation, InteractWheelOption> options) {
        if (!ClientPlayNetworking.canSend(CardFriendActionPayload.Companion.getTYPE())) return;
        UUID target = packet.getTargetId();
        options.put(Orientation.NORTHWEST, wagyumon$option(target, "profile", CardFriendActionPayload.VIEW));
        options.put(Orientation.WEST, wagyumon$option(target, "exchange", CardFriendActionPayload.REQUEST));
    }

    @Unique
    private static InteractWheelOption wagyumon$option(UUID target, String id, int action) {
        var icon = ResourceLocation.fromNamespaceAndPath("wagyumon", "textures/gui/interact/" + id + ".png");
        return new InteractWheelOption(icon, null, true, "gui.wagyumon.interact." + id,
                () -> new Vector3f(1f, 1f, 1f), () -> {
                    Minecraft client = Minecraft.getInstance();
                    client.setScreen(null);
                    if (!WagyumonClientNetwork.INSTANCE.send(new CardFriendActionPayload(action, target)) && client.player != null)
                        client.player.displayClientMessage(Component.literal("트레이너 카드 요청을 보낼 수 없습니다."), false);
                    return Unit.INSTANCE;
                });
    }
}
