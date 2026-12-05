package com.wagyumon.client.species

import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.species.SpeciesDetailPayload
import com.wagyumon.feature.species.SpeciesOpenPayload

/** 종 편집기 패킷 수신. 편집 화면이 열려 있으면(선택 창을 띄운 중이어도) 그 화면만 갱신한다. */
object SpeciesClient {
    private var screen: SpeciesEditorScreen? = null

    fun register() {
        WagyumonClientNetwork.receive(SpeciesOpenPayload.TYPE) { payload, client ->
            val existing = screen
            val showing = client.screen
            if (existing != null && (showing === existing || showing is OptionPickerScreen)) {
                existing.updateStatus(payload)
            } else {
                val created = SpeciesEditorScreen(payload)
                screen = created
                client.setScreen(created)
            }
        }
        WagyumonClientNetwork.receive(SpeciesDetailPayload.TYPE) { payload, _ ->
            screen?.onDetail(payload)
        }
    }
}
