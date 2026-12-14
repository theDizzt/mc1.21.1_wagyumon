package com.wagyumon.compat.cobblemon;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import net.minecraft.server.level.ServerPlayer;

public final class SpawnPopulationAccess {
    private SpawnPopulationAccess() {}
    public static void requestSpawnAttempt(ServerPlayer player) {
        var spawner = PlayerExtensionsKt.getSpawner(player);
        if (spawner != null && spawner.getActive()) spawner.setTicksUntilNextSpawn(0f);
    }
    public static boolean wild(PokemonEntity entity) {
        return !entity.isRemoved() && entity.isAlive() && unowned(entity);
    }
    public static boolean unloadedWild(PokemonEntity entity) {
        return (entity.getRemovalReason() == null || !entity.getRemovalReason().shouldDestroy()) && unowned(entity);
    }
    private static boolean unowned(PokemonEntity entity) {
        return entity.getPokemon().isWild()
                && entity.getPokemon().getOwnerUUID() == null && entity.getOwner() == null
                && !entity.isBattleClone() && !entity.isUncatchable()
                && !entity.getTags().contains("wagyumon.tower_rental");
    }
    public static boolean removable(PokemonEntity entity) {
        return wild(entity) && entity.getBattleId() == null && !entity.isBusy()
                && !entity.isPassenger() && !entity.isVehicle();
    }
}
