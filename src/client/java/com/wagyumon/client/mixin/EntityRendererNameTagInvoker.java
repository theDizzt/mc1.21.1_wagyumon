package com.wagyumon.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** [01] Name tag of a trainer NPC drawn with another model (TrainerModelClient): same height rules as the NPC's own. */
@Mixin(EntityRenderer.class)
public interface EntityRendererNameTagInvoker {
    @Invoker("shouldShowName") boolean wagyumonShouldShowName(Entity entity);
    @Invoker("renderNameTag") void wagyumonRenderNameTag(Entity entity, Component name, PoseStack pose, MultiBufferSource buffers, int light, float partialTick);
}
