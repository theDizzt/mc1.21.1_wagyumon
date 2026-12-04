package com.wagyumon.core.network

import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import java.util.function.Consumer
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.network.ConfigurationTask
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl

/** 서버와 클라가 서로의 Wagyumon 버전을 알려 주는 패킷 (양방향 공용). */
data class VersionPayload(val update: Int, val version: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<VersionPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<VersionPayload> = WagyumonNetwork.type("version")
        val CODEC: StreamCodec<FriendlyByteBuf, VersionPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, { it.update },
            ByteBufCodecs.stringUtf8(64), { it.version },
            ::VersionPayload,
        )

        fun local() = VersionPayload(WagyumonNetwork.updateNumber, WagyumonNetwork.modVersion)
    }
}

/**
 * 접속 확인 (설정 단계, 월드에 들어가기 전).
 *
 *  1. 서버가 클라이언트의 Wagyumon 채널을 확인한다. 없으면 모드 미설치 → 설정에 따라 접속 거부.
 *  2. 서버 → 클라: 서버 버전 전송.  클라 → 서버: 클라 버전 응답.
 *  3. 업데이트 번호가 다르면 두 버전을 알려 주며 접속 거부. 같으면 접속 계속.
 *
 * 접속 거부 메시지는 모드가 없는 클라이언트도 읽을 수 있도록 번역 키가 아닌 문자열로 보낸다.
 */
object VersionHandshake {
    private object Task : ConfigurationTask {
        val TYPE = ConfigurationTask.Type("${Wagyumon.MOD_ID}:version_check")

        override fun start(sender: Consumer<Packet<*>>) {
            sender.accept(ServerConfigurationNetworking.createS2CPacket(VersionPayload.local()))
        }

        override fun type() = TYPE
    }

    fun register() {
        PayloadTypeRegistry.configurationS2C().register(VersionPayload.TYPE, VersionPayload.CODEC)
        PayloadTypeRegistry.configurationC2S().register(VersionPayload.TYPE, VersionPayload.CODEC)

        ServerConfigurationConnectionEvents.CONFIGURE.register { handler, _ ->
            when {
                ServerConfigurationNetworking.canSend(handler, VersionPayload.TYPE) -> handler.addTask(Task)
                ConfigManager.config.network.requireClientMod -> reject(
                    handler, null,
                    "§c이 서버에 접속하려면 §6Wagyumon §c모드가 필요합니다.\n\n§f서버 버전: §eu${WagyumonNetwork.updateNumber} §7(${WagyumonNetwork.modVersion})",
                )
                else -> Wagyumon.LOGGER.info("Wagyumon 이 없는 클라이언트가 접속합니다: {}", handler.owner.name)
            }
        }

        ServerConfigurationNetworking.registerGlobalReceiver(VersionPayload.TYPE) { client, context ->
            val handler = context.networkHandler()
            val server = VersionPayload.local()
            if (client.update != server.update && ConfigManager.config.network.requireSameVersion) {
                val hint = if (client.update < server.update) "클라이언트의 Wagyumon 을 업데이트해 주세요." else "서버보다 새로운 버전입니다. 서버 업데이트를 기다려 주세요."
                reject(
                    handler, client,
                    "§cWagyumon 버전이 서버와 다릅니다.\n\n" +
                        "§f서버: §eu${server.update} §7(${server.version})\n" +
                        "§f클라이언트: §eu${client.update} §7(${client.version})\n\n§f$hint",
                )
            } else {
                if (client.version != server.version) {
                    Wagyumon.LOGGER.info("{} 의 Wagyumon 빌드가 다릅니다 (서버 {}, 클라 {})", handler.owner.name, server.version, client.version)
                }
                handler.completeTask(Task.TYPE)
            }
        }
    }

    private fun reject(handler: ServerConfigurationPacketListenerImpl, client: VersionPayload?, message: String) {
        Wagyumon.LOGGER.info(
            "접속 거부: {} (클라이언트 Wagyumon {}, 서버 {})",
            handler.owner.name, client?.version ?: "없음", WagyumonNetwork.modVersion,
        )
        handler.disconnect(Component.literal(message))
    }
}
