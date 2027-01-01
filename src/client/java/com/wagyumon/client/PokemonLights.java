package com.wagyumon.client;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.LayerLightEventListener;

/** Temporary block light sources belonging only to the current client world. */
public final class PokemonLights {
    private static volatile LayerLightEventListener engine;
    private static Long2IntOpenHashMap active = new Long2IntOpenHashMap();
    private static Long2IntOpenHashMap next = new Long2IntOpenHashMap();
    private static int ticks;

    public static int emission(Object source, long pos) {
        // An integrated server also runs BlockLightEngine in this JVM.
        return source == engine ? active.get(pos) : 0;
    }

    private static void reset() {
        engine = null;
        active.clear();
        next.clear();
        ticks = 0;
    }

    public static void register() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        ClientTickEvents.END_WORLD_TICK.register(world -> {
            var light = world.getLightEngine().getLayerListener(LightLayer.BLOCK);
            if (light != engine) {
                reset();
                engine = light;
            }
            if (ticks++ % 3 != 0) return;
            next.clear();
            for (var entity : world.entitiesForRendering()) {
                if (!(entity instanceof PokemonEntity mon) || !mon.isAlive() || mon.isInvisible()
                        || mon.getOwnerUUID() == null || mon.getBeamMode() != 0) continue;
                var data = mon.getPokemon().getForm().getLightingData();
                if (data == null || data.getLightLevel() <= 0) continue;
                var mode = data.getLiquidGlowMode();
                if (mon.isInWater() ? !mode.getGlowsUnderwater() : !mode.getGlowsInLand()) continue;
                var pos = BlockPos.containing(mon.getX(), mon.getY() + mon.getBbHeight() * .5, mon.getZ());
                if (!world.hasChunkAt(pos) || world.getBlockState(pos).isSolidRender(world, pos)) continue;
                long key = pos.asLong();
                next.put(key, Math.max(next.get(key), Math.min(15, data.getLightLevel())));
            }

            // Publish all positions before checking the old ones so overlapping lights
            // and nearby permanent light sources survive movement and recall.
            var old = active;
            active = next;
            next = old;
            for (var entry : old.long2IntEntrySet()) {
                long key = entry.getLongKey();
                if (active.get(key) != entry.getIntValue()) light.checkBlock(BlockPos.of(key));
            }
            for (var entry : active.long2IntEntrySet()) {
                long key = entry.getLongKey();
                var pos = BlockPos.of(key);
                // A server light packet can overwrite a stationary companion's light.
                if (!old.containsKey(key) || light.getLightValue(pos) < entry.getIntValue()) light.checkBlock(pos);
            }
        });
    }
}
