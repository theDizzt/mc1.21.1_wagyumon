package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.abilities.AbilityPool;
import com.cobblemon.mod.common.api.pokemon.moves.Learnset;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.pokemon.FormData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = FormData.class, remap = false)
public interface FormDataAccessor {
    @Accessor("_primaryType") void wagyumonSetPrimary(ElementalType type);
    @Accessor("_secondaryType") void wagyumonSetSecondary(ElementalType type);
    @Accessor("_abilities") void wagyumonSetAbilities(AbilityPool pool);
    @Accessor("_moves") Learnset wagyumonGetMoves();
    @Accessor("_moves") void wagyumonSetMoves(Learnset moves);
}
