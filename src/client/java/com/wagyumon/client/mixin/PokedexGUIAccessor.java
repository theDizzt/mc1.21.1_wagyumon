package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** 도감 화면에서 현재 선택된 지역 도감을 읽기 위한 접근자. */
@Mixin(PokedexGUI.class)
public interface PokedexGUIAccessor {
    @Accessor(value = "availableRegions", remap = false)
    List<ResourceLocation> wagyumon$getAvailableRegions();

    @Accessor(value = "selectedRegionIndex", remap = false)
    int wagyumon$getSelectedRegionIndex();
}
