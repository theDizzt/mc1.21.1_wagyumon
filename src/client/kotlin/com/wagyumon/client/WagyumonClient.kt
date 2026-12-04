package com.wagyumon.client

import com.wagyumon.Wagyumon
import com.wagyumon.client.font.WagyumonFonts
import net.fabricmc.api.ClientModInitializer

/**
 * 클라이언트 전용 진입점. 렌더러, 화면(GUI), HUD, 키바인드, S2C 패킷 수신 처리는 이 소스셋(src/client)에 둔다.
 *
 * - client 소스셋은 main 을 참조할 수 있지만, main 은 client 를 참조할 수 없다.
 * - 데디케이티드 서버에서는 이 클래스가 로드되지 않는다.
 */
object WagyumonClient : ClientModInitializer {
    override fun onInitializeClient() {
        WagyumonFonts.register()
        Wagyumon.LOGGER.info("Wagyumon 클라이언트 초기화 완료")
    }
}
