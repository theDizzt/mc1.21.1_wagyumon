package com.wagyumon.core.network

import com.wagyumon.Wagyumon
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

/**
 * 패킷(페이로드) 등록·전송 헬퍼. 서버/클라 공통 코드라 main 소스셋에 있다.
 *
 * 새 패킷 추가:
 * ```kotlin
 * data class RegionEnterPayload(val name: String) : CustomPacketPayload {
 *     override fun type() = TYPE
 *     companion object {
 *         val TYPE = WagyumonNetwork.type<RegionEnterPayload>("region_enter")
 *         val CODEC = ByteBufCodecs.STRING_UTF8.map(::RegionEnterPayload, RegionEnterPayload::name)
 *     }
 * }
 * WagyumonNetwork.s2c(RegionEnterPayload.TYPE, RegionEnterPayload.CODEC)   // 공통 초기화에서 등록
 * WagyumonNetwork.send(player, RegionEnterPayload("태초마을"))              // 서버에서 전송
 * // 클라: WagyumonClientNetwork.receive(RegionEnterPayload.TYPE) { payload, client -> ... }
 * ```
 *
 * 서버가 권한을 가진다: 클라→서버 패킷은 "요청" 으로만 취급하고, 서버 쪽 핸들러에서 반드시 검증한다.
 */
object WagyumonNetwork {
    /** 이 jar 의 모드 버전 (`<업데이트>.<yyMMdd>`). 개발 환경에서도 processResources 가 채운다. */
    val modVersion: String by lazy {
        FabricLoader.getInstance().getModContainer(Wagyumon.MOD_ID)
            .map { it.metadata.version.friendlyString }
            .orElse("unknown")
    }

    /** 업데이트 번호 (모드 버전의 앞자리). 서버와 클라가 이 값이 같아야 접속된다. 알 수 없으면 -1. */
    val updateNumber: Int by lazy { modVersion.substringBefore('.').toIntOrNull() ?: -1 }

    fun <T : CustomPacketPayload> type(path: String): CustomPacketPayload.Type<T> =
        CustomPacketPayload.Type(Wagyumon.id(path))

    /** 공통 초기화(main 진입점)에서 호출: 서버 → 클라 패킷 종류 등록. */
    fun <T : CustomPacketPayload> s2c(type: CustomPacketPayload.Type<T>, codec: StreamCodec<in RegistryFriendlyByteBuf, T>) {
        PayloadTypeRegistry.playS2C().register(type, codec)
    }

    /**
     * 공통 초기화(main 진입점)에서 호출: 클라 → 서버 패킷 종류와 서버 쪽 처리 등록.
     * 핸들러는 서버 스레드에서 실행되며, 예외가 나도 연결을 끊지 않고 로그만 남긴다.
     */
    fun <T : CustomPacketPayload> c2s(
        type: CustomPacketPayload.Type<T>,
        codec: StreamCodec<in RegistryFriendlyByteBuf, T>,
        handler: (payload: T, player: ServerPlayer) -> Unit,
    ) {
        PayloadTypeRegistry.playC2S().register(type, codec)
        ServerPlayNetworking.registerGlobalReceiver(type) { payload, context ->
            try {
                handler(payload, context.player())
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("패킷 처리 중 오류: {} (플레이어 {})", type.id(), context.player().gameProfile.name, e)
            }
        }
    }

    /** 플레이어에게 전송. 받을 수 없는 클라이언트(모드 미설치 등)에는 보내지 않고 false. */
    fun send(player: ServerPlayer, payload: CustomPacketPayload): Boolean {
        if (!ServerPlayNetworking.canSend(player, payload.type())) return false
        ServerPlayNetworking.send(player, payload)
        return true
    }

    fun broadcast(server: MinecraftServer, payload: CustomPacketPayload) {
        PlayerLookup.all(server).forEach { send(it, payload) }
    }
}
