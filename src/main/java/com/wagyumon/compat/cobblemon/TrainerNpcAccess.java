package com.wagyumon.compat.cobblemon;

import com.cobblemon.mod.common.api.npc.NPCClasses;
import com.cobblemon.mod.common.api.npc.configuration.NPCBattleConfiguration;
import com.cobblemon.mod.common.api.npc.configuration.interaction.NoneNPCInteractionConfiguration;
import com.cobblemon.mod.common.entity.npc.NPCEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Explicit boxed setters distinguish Cobblemon's per-NPC overrides from vanilla Entity flags. */
public final class TrainerNpcAccess {
    public static void configure(NPCEntity npc, String npcClass, String name, int skill) {
        ResourceLocation id = ResourceLocation.parse(npcClass);
        var definition = NPCClasses.getByIdentifier(id);
        if (definition == null) throw new IllegalArgumentException("Unknown NPC class: " + id);
        if (npc.getNpc() != definition) {
            npc.setNpc(definition);
            npc.initialize(1);
        }
        npc.setCustomName(Component.literal(name));
        npc.setCustomNameVisible(true);
        npc.setHideNameTag(false);
        npc.setSkill(Integer.valueOf(skill));
        npc.setMovable(Boolean.FALSE);
        npc.setInvulnerable(Boolean.TRUE);
        npc.setInvulnerable(true);
        npc.setLeashable(Boolean.FALSE);
        npc.setAllowProjectileHits(Boolean.FALSE);
        npc.setNoAi(true);
        npc.setPersistenceRequired();
        npc.setInteraction(new NoneNPCInteractionConfiguration());
        var battle = new NPCBattleConfiguration();
        // Only Wagyumon's validated dialogue request may start a battle, not a thrown Pokémon.
        battle.setCanChallenge(false);
        battle.setSimultaneousBattles(false);
        battle.setHealAfterwards(false);
        npc.setBattle(battle);
    }
    public static void setPatrolling(NPCEntity npc, boolean enabled) {
        npc.setMovable(Boolean.valueOf(enabled));
        npc.setNoAi(!enabled);
    }

    public static void stopWalking(NPCEntity npc) {
        npc.setMovable(Boolean.FALSE);
        npc.getNavigation().stop();
        npc.getMoveControl().setWantedPosition(npc.getX(), npc.getY(), npc.getZ(), 0);
        npc.getMoveControl().tick();
        npc.getJumpControl().tick();
        npc.setJumping(false);
        npc.setSpeed(0);
        npc.xxa = 0;
        npc.zza = 0;
        npc.setDeltaMovement(0, npc.getDeltaMovement().y, 0);
    }
    public static void resumeWalking(NPCEntity npc) { npc.setMovable(Boolean.TRUE); }
    private TrainerNpcAccess() {}
}
