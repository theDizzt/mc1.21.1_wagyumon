package com.wagyumon.mixin;

import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = BattleRegistry.class, remap = false)
public interface BattleRegistryAccessor {
    @Accessor("battleMap")
    static ConcurrentHashMap<UUID, PokemonBattle> wagyumon$battles() { throw new AssertionError(); }
}
