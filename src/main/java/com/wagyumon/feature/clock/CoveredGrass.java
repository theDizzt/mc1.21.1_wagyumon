package com.wagyumon.feature.clock;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;

public final class CoveredGrass {
    private static final Map<ServerLevel, LinkedHashSet<ChunkPos>> pending = new WeakHashMap<>();

    public static boolean enabled(ServerLevel level) {
        return level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) == 0;
    }

    public static void schedule(ServerLevel level, BlockPos pos) {
        level.scheduleTick(pos.immutable(), Blocks.GRASS_BLOCK, 20);
    }

    // Catch already covered grass without scanning the entire world on startup.
    public static void register() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            // Spawn chunks can load before ClockModule sets randomTickSpeed at server start.
            pending.computeIfAbsent(level, ignored -> new LinkedHashSet<>()).add(chunk.getPos());
        });
        ServerTickEvents.END_WORLD_TICK.register(level -> {
            var queue = pending.get(level);
            if (queue == null || queue.isEmpty()) return;
            if (!enabled(level)) {
                queue.clear();
                return;
            }
            for (int i = 0; i < 4 && !queue.isEmpty(); i++) {
                var pos = queue.removeFirst();
                var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
                if (chunk != null) scan(level, chunk);
            }
        });
    }

    private static void scan(ServerLevel level, LevelChunk chunk) {
        var cursor = new BlockPos.MutableBlockPos();
        var sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            var section = sections[i];
            if (!section.maybeHas(s -> s.is(Blocks.GRASS_BLOCK))) continue;
            int bottom = chunk.getMinBuildHeight() + i * 16;
            for (int j = 0; j < 4096; j++) {
                int x = j & 15, y = j >> 8, z = (j >> 4) & 15;
                if (!section.getBlockState(x,y,z).is(Blocks.GRASS_BLOCK)) continue;
                cursor.set(chunk.getPos().getMinBlockX()+x, bottom+y+1, chunk.getPos().getMinBlockZ()+z);
                var above = chunk.getBlockState(cursor);
                if (!above.isAir() && !above.is(Blocks.BARRIER) && (above.canOcclude() || !above.getFluidState().isEmpty()))
                    schedule(level, cursor.below());
            }
        }
    }
}
