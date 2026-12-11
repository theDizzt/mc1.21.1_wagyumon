package com.wagyumon.client.compat;

import com.cobblemon.mod.common.CobblemonMovesetBuilders;
import com.cobblemon.mod.common.api.moves.MovesetBuilder;
import com.wagyumon.Wagyumon;
import net.minecraft.resources.ResourceLocation;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Loads a moveset builder missing on the client from {@code data/<ns>/moveset_builders/<path>.json} in the mod jars. */
public final class MovesetBuilderFallback {
    /** Ids already tried, so a missing file is looked up once, not every frame. */
    private static final Set<ResourceLocation> TRIED = new HashSet<>();

    private MovesetBuilderFallback() {}

    public static synchronized void fill(ResourceLocation id) {
        var registry = CobblemonMovesetBuilders.INSTANCE;
        if (registry.getMovesetBuilders().containsKey(id) || !TRIED.add(id)) return;
        String path = "/data/" + id.getNamespace() + "/moveset_builders/" + id.getPath() + ".json";
        try (InputStream in = CobblemonMovesetBuilders.class.getResourceAsStream(path)) {
            if (in == null) return;
            MovesetBuilder builder = registry.parse(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), id);
            builder.setId(id);
            registry.getMovesetBuilders().put(id, builder);
        } catch (Exception e) {
            Wagyumon.INSTANCE.getLOGGER().warn("Moveset builder {} could not be loaded on the client", id, e);
        }
    }
}
