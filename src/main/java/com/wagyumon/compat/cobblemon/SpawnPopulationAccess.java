package com.wagyumon.compat.cobblemon;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import net.minecraft.server.level.ServerPlayer;
import com.cobblemon.mod.common.api.spawning.SpawnCause;
import com.cobblemon.mod.common.api.spawning.detail.SpawnAction;
import com.cobblemon.mod.common.api.spawning.spawner.SpawningZoneInput;
import java.util.function.ToIntFunction;

public final class SpawnPopulationAccess {
    private SpawnPopulationAccess() {}
    // Sample only cheap zone inputs. Resolve terrain for a single loaded area, as in PlayerSpawner.tick.
    public static SpawnAction<?> candidate(ServerPlayer player, ToIntFunction<SpawningZoneInput> density) {
        var spawner = PlayerExtensionsKt.getSpawner(player);
        if (spawner == null || !spawner.getActive()) return null;
        var cause = new SpawnCause(spawner, player);
        SpawningZoneInput best = null;
        int lowest = Integer.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            var zone = spawner.getZoneInput(cause);
            if (zone == null) continue;
            int score = density.applyAsInt(zone);
            if (score >= lowest) continue;
            best = zone;
            lowest = score;
            if (score == 0) break;
        }
        if (best == null) return null;
        var actions = spawner.calculateSpawnActionsForArea(best, 1);
        return actions.isEmpty() ? null : actions.getFirst();
    }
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
