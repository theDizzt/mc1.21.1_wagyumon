package com.wagyumon.client.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Panel position of container screens (the recipe book moves it), for drawing next to the inventory. */
@Mixin(AbstractContainerScreen.class)
public interface ContainerScreenAccessor {
    @Accessor("leftPos") int wagyumon$getLeftPos();
    @Accessor("topPos") int wagyumon$getTopPos();
    @Accessor("imageWidth") int wagyumon$getImageWidth();
    @Accessor("imageHeight") int wagyumon$getImageHeight();
}
