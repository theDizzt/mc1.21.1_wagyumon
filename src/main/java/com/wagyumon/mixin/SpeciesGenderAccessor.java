package com.wagyumon.mixin;

import com.cobblemon.mod.common.pokemon.Species;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Species.maleRatio has no public setter. Used by {@link com.wagyumon.feature.species.GenderlessGenders}. */
@Mixin(value = Species.class, remap = false)
public interface SpeciesGenderAccessor {
    @Accessor("maleRatio")
    void wagyumon$setMaleRatio(float ratio);
}
