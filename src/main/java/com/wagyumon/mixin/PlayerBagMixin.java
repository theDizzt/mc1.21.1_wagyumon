package com.wagyumon.mixin;

import com.wagyumon.Bag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public abstract class PlayerBagMixin implements Bag.Owner {
    @Unique private final SimpleContainer wagyumon$storage = new SimpleContainer(54);

    @Override public SimpleContainer wagyumonBag() { return wagyumon$storage; }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void wagyumon$saveBag(CompoundTag tag, CallbackInfo ci) {
        tag.put("wagyumon_bag", ContainerHelper.saveAllItems(new CompoundTag(), wagyumon$storage.getItems(),
                ((ServerPlayer) (Object) this).registryAccess()));
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void wagyumon$loadBag(CompoundTag tag, CallbackInfo ci) {
        wagyumon$storage.clearContent();
        ContainerHelper.loadAllItems(tag.getCompound("wagyumon_bag"), wagyumon$storage.getItems(),
                ((ServerPlayer) (Object) this).registryAccess());
    }

    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void wagyumon$copyBag(ServerPlayer previous, boolean alive, CallbackInfo ci) {
        var from = ((Bag.Owner) previous).wagyumonBag();
        Bag.copyItems(from, wagyumon$storage);
    }
}
