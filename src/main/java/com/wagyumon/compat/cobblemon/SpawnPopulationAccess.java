package com.wagyumon.compat.cobblemon;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;

public final class SpawnPopulationAccess {
    private SpawnPopulationAccess() {}
    public static boolean wild(PokemonEntity entity) {
        return !entity.isRemoved() && entity.isAlive() && entity.getPokemon().isWild()
                && entity.getPokemon().getOwnerUUID() == null && entity.getOwner() == null
                && !entity.isBattleClone() && !entity.isUncatchable()
                && !entity.getTags().contains("wagyumon.tower_rental");
    }
    public static boolean removable(PokemonEntity entity) {
        return wild(entity) && entity.getBattleId() == null && !entity.isBusy()
                && !entity.isPassenger() && !entity.isVehicle();
    }
}
