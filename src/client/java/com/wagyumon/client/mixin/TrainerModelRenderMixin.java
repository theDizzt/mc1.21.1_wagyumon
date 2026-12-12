package com.wagyumon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wagyumon.client.trainer.TrainerModelClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * [01] Trainer NPCs with a Pokémon / mob model: replace only the body draw call. Shadow, fire and debug hitbox still
 * come from the NPC (its hitbox follows the model size). Vanilla target, remapped through the refmap (remap = true).
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class TrainerModelRenderMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void wagyumon$trainerModel(EntityRenderer<Entity> renderer, Entity entity, float yaw, float partialTick, PoseStack pose,
            MultiBufferSource buffers, int light, Operation<Void> original) {
        if (!TrainerModelClient.INSTANCE.render(entity, partialTick, pose, buffers, light)) {
            original.call(renderer, entity, yaw, partialTick, pose, buffers, light);
        }
    }
}
