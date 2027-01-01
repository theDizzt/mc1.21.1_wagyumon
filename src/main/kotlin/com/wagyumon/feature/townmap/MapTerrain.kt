package com.wagyumon.feature.townmap

import net.minecraft.core.BlockPos
import net.minecraft.tags.FluidTags
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.MapColor

/** Signed elevation relative to sea level and a vanilla map colour. Zero means unsampled. */
object MapTerrain {
    fun sample(state: BlockState, level: BlockGetter, pos: BlockPos, sea: Int): Int {
        val color = if (state.block is SlabBlock && state.fluidState.`is`(FluidTags.WATER))
            MapColor.WATER else state.getMapColor(level, pos)
        return if (color == MapColor.NONE) 0 else ((pos.y - sea) shl 8) or color.id
    }

    /** RGB with a land/water flag for the satellite coastline compositor. */
    fun pixel(samples: IntArray, width: Int, i: Int): Int {
        val value = samples[i]
        if (value == 0) return 0
        val color = MapColor.byId(value and 63)
        val height = value shr 8
        fun rise(index: Int): Int {
            val neighbor = samples[index]
            return if (neighbor == 0) 0 else ((neighbor shr 8) - height).coerceIn(-3, 3)
        }
        val x = i % width
        val west = if (x > 0) rise(i - 1) else 0
        val east = if (x + 1 < width) rise(i + 1) else 0
        val north = if (i >= width) rise(i - width) else 0
        val south = if (i + width < samples.size) rise(i + width) else 0
        val slope = ((south - north) * 11 + (east - west) * 8).coerceIn(-40, 40)
        val relief = (-(north + south + east + west) * 6).coerceIn(-34, 24)
        val water = color == MapColor.WATER
        val shade = if (water) 210 + minOf(0, relief) / 2
            else (218 + (height / 2).coerceIn(-38, 23) + slope + relief).coerceIn(128, 274)
        fun channel(shift: Int) = (((color.col shr shift) and 255) * shade / 255).coerceAtMost(255)
        val flag = if (water) 0x02000000 else 0x01000000
        return flag or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
