package com.wagyumon.feature.townmap

import com.cobblemon.mod.common.battles.BattleRegistry
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.core.data.UserDatabase
import com.wagyumon.feature.badges.Badges
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import java.util.UUID

data class TownFlyRequest(val token: UUID, val region: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TownFlyRequest>("town_fly")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TownFlyRequest> {
            override fun decode(b: RegistryFriendlyByteBuf) = TownFlyRequest(b.readUUID(), b.readUtf(64))
            override fun encode(b: RegistryFriendlyByteBuf, v: TownFlyRequest) { b.writeUUID(v.token); b.writeUtf(v.region, 64) }
        }
    }
}
data class TownFlyResult(val token: UUID, val success: Boolean, val message: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<TownFlyResult>("town_fly_result")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, TownFlyResult> {
            override fun decode(b: RegistryFriendlyByteBuf) = TownFlyResult(b.readUUID(), b.readBoolean(), b.readUtf(512))
            override fun encode(b: RegistryFriendlyByteBuf, v: TownFlyResult) { b.writeUUID(v.token); b.writeBoolean(v.success); b.writeUtf(v.message, 512) }
        }
    }
}
object TownMapFlight {
    private data class Session(val token: UUID, val regions: Set<String>, val dimension: String, val revision: Long, val expires: Int, var last: Int = -20)
    private val sessions = mutableMapOf<UUID, Session>()
    fun register() {
        WagyumonNetwork.s2c(TownFlyResult.TYPE, TownFlyResult.CODEC)
        WagyumonNetwork.c2s(TownFlyRequest.TYPE, TownFlyRequest.CODEC) { request, player -> fly(player, request) }
    }
    fun clear() = sessions.clear()
    fun leave(player: ServerPlayer) { sessions.remove(player.uuid) }
    fun open(player: ServerPlayer, token: UUID, config: TownMapConfig): Set<String> {
        val ids = config.places.map { it.region }.toSet()
        val targets = RegionModule.definitions().filter { it.id in ids && it.dimension == config.dimension && it.fly?.enabled == true }.map { it.id }.toSet()
        sessions[player.uuid] = Session(token, targets, config.dimension, RegionModule.revision, player.server.tickCount + 1200)
        return targets
    }
    fun unavailable(player: ServerPlayer): String = when {
        !player.isAlive || player.isSpectator || player.isSleeping -> "현재 상태에서는 공중날기를 사용할 수 없습니다."
        player.isPassenger || player.isVehicle -> "탑승 상태를 해제한 뒤 이용하세요."
        BattleRegistry.getBattleByParticipatingPlayer(player) != null -> "배틀 중에는 공중날기를 사용할 수 없습니다."
        CobblemonBridge.party(player).none { p -> p.currentHealth > 0 &&
            (p.moveSet.getMoves().any { it.name == "fly" } || p.benchedMoves.any { it.moveTemplate.name == "fly" }) } -> "공중날기를 배운 기절하지 않은 파티 포켓몬이 필요합니다."
        else -> ""
    }
    internal fun activated(player: ServerPlayer, id: String) =
        PlayerDataStore[player].flags["townmap.checkpoint.$id"] == "true"

    fun badgeLocks(player: ServerPlayer, config: TownMapConfig): Map<String, String> {
        val owned = UserDatabase.badges(player.uuid).map { it.id }.toSet()
        val places = config.places.map { it.region }.toSet()
        return buildMap {
            RegionModule.definitions().filter { it.id in places && it.fly?.enabled == true }.forEach { region ->
                if (!activated(player, region.id)) {
                    put(region.id, TownMapPayload.STEP_REQUIRED)
                    return@forEach
                }
                val reason = Badges.missingMessage(owned, config.requiredFlyBadges + requireNotNull(region.fly).requiredBadges)
                    .ifEmpty { com.wagyumon.feature.quest.QuestModule.regionLock(player, region.id).orEmpty() }
                if (reason.isNotEmpty()) put(region.id, reason)
            }
        }
    }
    private fun fly(player: ServerPlayer, request: TownFlyRequest) {
        try {
            require(ModuleManager.isEnabled(TownMapModule) && ModuleManager.isEnabled(RegionModule)) { "타운맵 또는 영역 기능이 꺼져 있습니다." }
            val s = requireNotNull(sessions[player.uuid]) { "타운맵을 다시 여세요." }
            require(s.token == request.token && player.server.tickCount <= s.expires && s.revision == RegionModule.revision) { "지도 설정이 바뀌었거나 선택 시간이 지났습니다. 다시 여세요." }
            if (player.server.tickCount - s.last < 10) return
            s.last = player.server.tickCount
            require(request.region in s.regions) { "공중날기가 허용되지 않은 장소입니다." }
            require(activated(player, request.region)) { TownMapPayload.STEP_REQUIRED }
            val reason = unavailable(player); require(reason.isEmpty()) { reason }
            val region = requireNotNull(RegionModule.definitions().firstOrNull { it.id == request.region }) { "비활성 영역입니다." }
            val destination = requireNotNull(region.fly)
            val badgeReason = Badges.missingMessage(player, RegionModule.townMapConfig().requiredFlyBadges + destination.requiredBadges)
            require(badgeReason.isEmpty()) { badgeReason }
            com.wagyumon.feature.quest.QuestModule.regionLock(player, region.id)?.let { throw IllegalArgumentException(it) }
            require(destination.enabled && region.dimension == s.dimension && player.level().dimension().location().toString() == region.dimension) { "현재 차원에서는 이동할 수 없습니다." }
            val level = player.serverLevel()
            val pos = BlockPos.containing(destination.x, destination.y, destination.z)
            val box = player.boundingBox.move(destination.x - player.x, destination.y - player.y, destination.z - player.z)
            require(!level.isOutsideBuildHeight(pos) && !level.isOutsideBuildHeight(pos.above()) && level.worldBorder.isWithinBounds(box)) { "도착 위치가 월드 범위를 벗어났습니다." }
            if (region.isCenter() || region.properties.has("flightPad")) {
                for (at in RegionModule.regionsAt(region.dimension, destination.x, destination.y, destination.z)) {
                    com.wagyumon.feature.quest.QuestModule.regionLock(player, at.id)?.let { throw IllegalArgumentException(it) }
                }
            }
            require(region.acceptsLanding(destination.x, destination.y, destination.z, box)) { "도착 위치가 영역 밖입니다." }
            level.getChunk(pos.x shr 4, pos.z shr 4)
            require(level.noCollision(player, box) && level.getFluidState(pos).isEmpty && level.getFluidState(pos.above()).isEmpty &&
                level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) { "도착 위치에 안전하게 설 공간이 없습니다. 관리자에게 문의하세요." }
            val hazards = setOf(Blocks.LAVA, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.MAGMA_BLOCK, Blocks.CACTUS,
                Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.POWDER_SNOW, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE)
            require(BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1)).none { level.getBlockState(it).block in hazards }) { "도착 위치 주변에 위험한 블록이 있습니다." }
            val origin = RegionModule.regionsAt(region.dimension, player.x, player.y, player.z)
            check(player.teleportTo(level, destination.x, destination.y, destination.z, emptySet(), destination.yaw, destination.pitch)) { "이동하지 못했습니다." }
            RegionModule.afterFlight(player, origin)
            player.fallDistance = 0f; player.deltaMovement = Vec3.ZERO
            sessions.remove(player.uuid)
            WagyumonNetwork.send(player, TownFlyResult(request.token, true, "${destination.name.trim().ifBlank { region.name.ifBlank { region.id } }}(으)로 이동했습니다."))
        } catch (e: Exception) { WagyumonNetwork.send(player, TownFlyResult(request.token, false, (e.message ?: "공중날기 실패").take(512))) }
    }
}
