package com.wagyumon.feature.turnstile

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.CreativeModeTabs
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.properties.WoodType
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult

object Turnstiles {
    fun register() {
        val id = ResourceLocation.fromNamespaceAndPath("wagyumon", "turnstile")
        val block = object : FenceGateBlock(WoodType.OAK, BlockBehaviour.Properties.of().strength(3.5f).sound(SoundType.METAL).noOcclusion()) {
            override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
                return InteractionResult.sidedSuccess(level.isClientSide)
            }
        }
        Registry.register(BuiltInRegistries.BLOCK, id, block)
        // Older saves can contain a manually toggled gate whose OPEN and POWERED flags disagree.
        fun manuallyToggled(state: BlockState) = state.block === block &&
            state.getValue(FenceGateBlock.OPEN) != state.getValue(FenceGateBlock.POWERED)
        ServerChunkEvents.CHUNK_LOAD.register { level, chunk ->
            chunk.sections.forEachIndexed { index, section ->
                if (!section.maybeHas(::manuallyToggled)) return@forEachIndexed
                val baseY = chunk.minBuildHeight + index * 16
                for (y in 0..15) for (z in 0..15) for (x in 0..15) {
                    val state = section.getBlockState(x, y, z)
                    if (manuallyToggled(state)) {
                        val pos = BlockPos(chunk.pos.minBlockX + x, baseY + y, chunk.pos.minBlockZ + z)
                        val powered = level.hasNeighborSignal(pos)
                        level.setBlockAndUpdate(pos, state.setValue(FenceGateBlock.OPEN, powered).setValue(FenceGateBlock.POWERED, powered))
                    }
                }
            }
        }
        val item = Registry.register(BuiltInRegistries.ITEM, id, BlockItem(block, Item.Properties()))
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.REDSTONE_BLOCKS).register { it.accept(item) }
    }
}
