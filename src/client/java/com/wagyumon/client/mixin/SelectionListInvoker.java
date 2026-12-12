package com.wagyumon.client.mixin;

import net.minecraft.client.gui.components.AbstractSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Row positions and hit-testing of selection lists (the summary's move swap list), for TM badges and clicks. */
@Mixin(AbstractSelectionList.class)
public interface SelectionListInvoker {
    @Invoker("getRowTop") int wagyumon$getRowTop(int index);
    @Invoker("getEntryAtPosition") AbstractSelectionList.Entry<?> wagyumon$getEntryAtPosition(double x, double y);
}
