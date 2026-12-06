package com.wagyumon.mixin;

import com.cobblemon.mod.common.pokemon.FormData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** FormData._maleRatio: null means "use the species' ratio". */
@Mixin(value = FormData.class, remap = false)
public interface FormGenderAccessor {
    @Accessor("_maleRatio")
    Float wagyumon$getMaleRatio();

    @Accessor("_maleRatio")
    void wagyumon$setMaleRatio(Float ratio);
}
