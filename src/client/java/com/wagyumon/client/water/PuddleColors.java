package com.wagyumon.client.water;

import com.wagyumon.feature.water.TerrainBlocks;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.client.renderer.RenderType;

public final class PuddleColors {
    private PuddleColors() {}

    public static void register() {
        BlockRenderLayerMap.INSTANCE.putBlock(TerrainBlocks.MARSH_REED, RenderType.cutout());
        BlockRenderLayerMap.INSTANCE.putBlock(TerrainBlocks.PUDDLE, RenderType.translucent());
        ColorProviderRegistry.BLOCK.register((state, world, pos, tint) ->
                world == null || pos == null ? 0x3F76E4 : BiomeColors.getAverageWaterColor(world, pos), TerrainBlocks.PUDDLE);
        ColorProviderRegistry.ITEM.register((stack, tint) -> 0xFF3F76E4, TerrainBlocks.PUDDLE.asItem());
    }
}
