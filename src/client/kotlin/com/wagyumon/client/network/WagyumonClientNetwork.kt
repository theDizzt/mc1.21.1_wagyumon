package com.wagyumon.client.network

import com.wagyumon.Wagyumon
import com.wagyumon.core.network.VersionPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/**
 * 클라이언트 쪽 패킷 처리. 패킷 종류 등록은 공통 코드(WagyumonNetwork.s2c/c2s)에서 하고,
 * 여기서는 서버 → 클라 패킷을 받는 처리만 등록한다.
 */
object WagyumonClientNetwork {
    fun register() {
        // 접속 확인: 서버 버전을 받으면 내 버전으로 응답한다. 판정은 서버가 한다.
        ClientConfigurationNetworking.registerGlobalReceiver(VersionPayload.TYPE) { server, context ->
            val local = VersionPayload.local()
            if (server.update != local.update) {
                Wagyumon.LOGGER.warn("서버 Wagyumon 버전이 다릅니다 (서버 {}, 클라 {})", server.version, local.version)
            }
            context.responseSender().sendPacket(local)
        }
    }

    /** 서버 → 클라 패킷 처리 등록. 핸들러는 렌더 스레드에서 실행되며, 예외가 나도 연결을 끊지 않는다. */
    fun <T : CustomPacketPayload> receive(type: CustomPacketPayload.Type<T>, handler: (payload: T, client: Minecraft) -> Unit) {
        ClientPlayNetworking.registerGlobalReceiver(type) { payload, context ->
            try {
                handler(payload, context.client())
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("패킷 처리 중 오류: {}", type.id(), e)
            }
        }
    }

    /** 서버로 전송. 서버에 Wagyumon 이 없으면 보내지 않고 false. */
    fun send(payload: CustomPacketPayload): Boolean {
        if (!ClientPlayNetworking.canSend(payload.type())) return false
        ClientPlayNetworking.send(payload)
        return true
    }
}
