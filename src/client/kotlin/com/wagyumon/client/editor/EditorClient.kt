package com.wagyumon.client.editor

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.editor.EditorDetailPayload
import com.wagyumon.feature.editor.EditorOpenPayload

/**
 * 편집기 패킷 수신. 편집 화면이 이미 열려 있으면(선택 창을 띄운 중이어도) 그 화면의 데이터만 갱신한다.
 */
object EditorClient {
    private var screen: PokemonEditorScreen? = null

    fun register() {
        WagyumonClientNetwork.receive(com.wagyumon.feature.editor.DashboardPayload.TYPE) { data, client ->
            client.setScreen(DashboardScreen(data))
        }
        WagyumonClientNetwork.receive(EditorOpenPayload.TYPE) { payload, client ->
            val existing = screen
            val showing = client.screen
            val editorOpen = existing != null && existing.target == payload.target &&
                (showing === existing || (showing is OptionPickerScreen))
            if (editorOpen) {
                existing!!.updateList(payload)
            } else {
                val created = PokemonEditorScreen(payload)
                screen = created
                client.setScreen(created)
            }
        }
        WagyumonClientNetwork.receive(EditorDetailPayload.TYPE) { payload, _ ->
            screen?.takeIf { it.target == payload.target }?.onDetail(payload)
        }
    }
}
