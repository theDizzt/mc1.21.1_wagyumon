package com.wagyumon.feature.editor

import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.shop.ShopModule
import com.wagyumon.feature.spawn.RegionSpawnModule
import com.wagyumon.feature.trainer.TrainerModule
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer

data class DashboardPayload(
    val server: String, val spawn: String, val region: String, val npc: String, val economy: String
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = WagyumonNetwork.type<DashboardPayload>("admin_dashboard")
        private val codec = object : StreamCodec<RegistryFriendlyByteBuf, DashboardPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) =
                DashboardPayload(buf.readUtf(256), buf.readUtf(256), buf.readUtf(256), buf.readUtf(256), buf.readUtf(256))

            override fun encode(buf: RegistryFriendlyByteBuf, value: DashboardPayload) {
                with(value) { listOf(server, spawn, region, npc, economy).forEach { buf.writeUtf(it, 256) } }
            }
        }

        fun register() = WagyumonNetwork.s2c(TYPE, codec)

        fun open(player: ServerPlayer): Boolean {
            val server = player.serverLevel().server
            val ms = server.averageTickTimeNanos / 100000 / 10.0
            val current = RegionModule.current(player).firstOrNull()
            val location = current?.let { it.name.ifBlank { it.id } }?.take(64) ?: "미지정"
            val shops = ShopModule.ids().mapNotNull { ShopModule.shop(it) }
            return WagyumonNetwork.send(player, DashboardPayload(
                "접속 ${server.playerList.playerCount}명   ·   평균 틱 ${ms} ms",
                if (ModuleManager.isEnabled(RegionSpawnModule))
                    "관리 영역 ${RegionSpawnModule.managedRegionIds().size}곳  ·  대량발생 ${RegionSpawnModule.outbreakCount()}곳"
                else "모듈 꺼짐",
                if (ModuleManager.isEnabled(RegionModule))
                    "등록 ${RegionModule.allRegions().size}곳  ·  현재 $location" else "모듈 꺼짐",
                if (ModuleManager.isEnabled(TrainerModule))
                    "트레이너 ${TrainerModule.registeredCount()}종  ·  로드된 NPC ${TrainerModule.loadedCount()}명"
                else "모듈 꺼짐",
                if (ModuleManager.isEnabled(ShopModule))
                    "상점 ${shops.size}곳  ·  판매 ${shops.sumOf { it.buy.size }} / 매입 ${shops.sumOf { it.sell.size }}건"
                else "상점 모듈 꺼짐"
            ))
        }
    }
}