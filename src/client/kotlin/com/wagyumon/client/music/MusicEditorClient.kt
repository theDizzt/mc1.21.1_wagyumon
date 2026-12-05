package com.wagyumon.client.music

import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.region.MusicEditorDataPayload

/** 음악 편집기 패킷 수신. 편집 화면이 열려 있으면(선택 창을 띄운 중이어도) 그 화면만 갱신한다. */
object MusicEditorClient {
    private var screen: MusicEditorScreen? = null

    fun register() {
        WagyumonClientNetwork.receive(MusicEditorDataPayload.TYPE) { payload, client ->
            val existing = screen
            val showing = client.screen
            if (existing != null && (showing === existing || showing is OptionPickerScreen)) {
                existing.onData(payload)
            } else {
                val created = MusicEditorScreen(payload)
                screen = created
                client.setScreen(created)
            }
        }
    }
}
