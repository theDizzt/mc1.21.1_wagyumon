package com.wagyumon.compat.cobblemon;

import com.cobblemon.mod.common.api.npc.NPCClasses;
import com.cobblemon.mod.common.api.npc.configuration.NPCBattleConfiguration;
import com.cobblemon.mod.common.api.npc.configuration.interaction.NoneNPCInteractionConfiguration;
import com.cobblemon.mod.common.entity.npc.NPCEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.resources.ResourceLocation;

/** Explicit boxed setters distinguish Cobblemon's per-NPC overrides from vanilla Entity flags. */
public final class TrainerNpcAccess {
    public static void configure(NPCEntity npc, String npcClass, Component name, int skill) {
        ResourceLocation id = ResourceLocation.parse(npcClass);
        var definition = NPCClasses.getByIdentifier(id);
        if (definition == null) throw new IllegalArgumentException("Unknown NPC class: " + id);
        if (npc.getNpc() != definition) {
            npc.setNpc(definition);
            npc.initialize(1);
        }
        npc.setCustomName(name);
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
    /** [01] Name tag, model/hitbox scale and an explicit hitbox (width/height 0: the NPC class default). */
    public static void appearance(NPCEntity npc, boolean nameTag, float scale, float width, float height) {
        npc.setCustomNameVisible(nameTag);
        npc.setHideNameTag(!nameTag);
        // LivingEntityRenderer already applies NPCEntity.getScale(), which returns hitboxScale.
        // Cobblemon multiplies that by renderScale when drawing the player-shaped body.
        npc.setRenderScale(1.0F);
        npc.setHitbox(width > 0 && height > 0 ? EntityDimensions.scalable(width, height) : null);
        npc.setHitboxScale(scale); // refreshes dimensions after the hitbox change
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
