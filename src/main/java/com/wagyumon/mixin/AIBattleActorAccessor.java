package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.model.actor.AIBattleActor;
import com.cobblemon.mod.common.api.battles.model.ai.BattleAI;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Replaces an NPC actor's battle AI before the battle starts ([03] per-trainer AI). */
@Mixin(value = AIBattleActor.class, remap = false)
public interface AIBattleActorAccessor {
    @Accessor("battleAI")
    BattleAI wagyumon$getBattleAI();

    @Mutable
    @Accessor("battleAI")
    void wagyumon$setBattleAI(BattleAI ai);
}
