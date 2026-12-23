package com.wagyumon.feature.townmap

import com.wagyumon.Wagyumon
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.editor.*
import com.wagyumon.feature.region.*
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.PushReaction
import net.minecraft.world.phys.BlockHitResult

object FlightSpotBlocks {
    fun register() {
        for (floor in listOf(false, true)) {
            val id = Wagyumon.id(if (floor) "flight_floor" else "flight_marker")
            val block = Registry.register(BuiltInRegistries.BLOCK, id, Pad(floor))
            Registry.register(BuiltInRegistries.ITEM, id, BlockItem(block, Item.Properties()))
        }
    }

    private fun id(pos: BlockPos) = "flight_pad_${pos.x}_${pos.y}_${pos.z}"
    private fun linked(pos: BlockPos) = RegionModule.allRegions().firstOrNull { it.id == id(pos) &&
        it.properties.get("flightPad")?.asBoolean == true }

    private class Pad(val floor: Boolean) : Block(BlockBehaviour.Properties.of().strength(-1f, 3600000f)
        .sound(SoundType.METAL).pushReaction(PushReaction.BLOCK).lightLevel { 8 }) {
        override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
            if (!player.hasPermissions(2) || player.isSpectator) return InteractionResult.PASS
            if (player is ServerPlayer) show(player, pos, floor)
            return InteractionResult.sidedSuccess(level.isClientSide)
        }

        override fun onRemove(state: BlockState, level: Level, pos: BlockPos, next: BlockState, moving: Boolean) {
            super.onRemove(state, level, pos, next, moving)
            if (level.isClientSide || next.block === this || linked(pos)?.dimension != level.dimension().location().toString()) return
            runCatching { remove(pos, "flight_pad") }.onFailure { Wagyumon.LOGGER.error("공중날기 블록 등록 해제 실패: {}", pos, it) }
        }
    }

    private fun show(player: ServerPlayer, pos: BlockPos, floor: Boolean, message: String = "", ok: Boolean = true) {
        val form = BlockForm("flightPad", player.level().dimension().location().toString(), pos.x, pos.y, pos.z,
            if (floor) "공중날기 · 바닥 표시" else "공중날기 · 조형물",
            listOf(FormField("name", "스팟 이름 · 저장 시 타운맵 등록", "text", linked(pos)?.name.orEmpty(), maxLength = 40)),
            message = message.ifEmpty { "이름을 비우고 저장하면 등록을 해제합니다." }, ok = ok)
        WagyumonNetwork.send(player, BlockFormPayload(BlockForms.gson.toJson(form)))
    }

    private fun remove(pos: BlockPos, actor: String) {
        if (linked(pos) == null) return
        RegionEditor.write(actor) { root ->
            root.getAsJsonArray("regions").removeAll { it.asJsonObject["id"].asString == id(pos) }
            root.getAsJsonObject("townMap")?.getAsJsonArray("places")?.removeAll { it.asJsonObject["region"].asString == id(pos) }
        }
    }

    fun submit(player: ServerPlayer, request: BlockFormSubmit) {
        val pos = BlockPos(request.x, request.y, request.z)
        val level = player.serverLevel()
        if (!player.hasPermissions(2) || player.isSpectator || request.dimension != level.dimension().location().toString() ||
            pos.distSqr(player.blockPosition()) > 100 || !level.isLoaded(pos)) return
        val pad = level.getBlockState(pos).block as? Pad ?: return
        try {
            require(request.dimension == RegionModule.townMapConfig().dimension) { "타운맵과 같은 차원에서 등록하세요." }
            val name = requireNotNull(request.values["name"]).trim()
            val existing = linked(pos)
            require(existing != null || RegionModule.allRegions().none { it.id == id(pos) }) { "같은 ID의 다른 영역이 있습니다." }
            if (name.isEmpty()) {
                remove(pos, player.gameProfile.name)
                show(player, pos, pad.floor, "등록을 해제했습니다.")
                return
            }
            require(name.length <= 40 && name.none { it.isISOControl() || it == '§' }) { "스팟 이름은 서식 없이 40자까지 입력하세요." }
            val x = pos.x + .5
            val y = pos.y + 1.0
            val z = pos.z + .5
            val shape = RegionShape(min = listOf(x - 1.5, y, z - 1.5), max = listOf(x + 1.5, y + 3, z + 1.5))
            val spot = RegionDefinition(id = id(pos), name = name, dimension = request.dimension, announce = false,
                shapes = listOf(shape), fly = FlyDestination(true, x, y, z, player.yRot, name = name, floorOnly = pad.floor),
                properties = com.google.gson.JsonObject().apply { addProperty("flightPad", true); addProperty("mapType", "landmark") })
            RegionEditor.write(player.gameProfile.name) { root ->
                val regions = root.getAsJsonArray("regions") ?: com.google.gson.JsonArray().also { root.add("regions", it) }
                val current = regions.firstOrNull { it.asJsonObject["id"].asString == spot.id }?.asJsonObject
                if (current == null) regions.add(BlockForms.gson.toJsonTree(spot))
                else {
                    require(existing != null)
                    current.addProperty("name", name)
                    current.add("fly", BlockForms.gson.toJsonTree(spot.fly!!.copy(requiredBadges = existing.fly?.requiredBadges.orEmpty())))
                }
            }
            val visible = TownMapModule.redraw() && TownMapModule.placeOf(spot.id) != null
            show(player, pos, pad.floor, if (visible) "타운맵 등록 완료 · $name" else "저장 완료 · 지도 장소 한도를 확인하세요.", visible)
        } catch (e: Exception) {
            show(player, pos, pad.floor, e.message ?: "스팟 저장 실패", false)
        }
    }
}
