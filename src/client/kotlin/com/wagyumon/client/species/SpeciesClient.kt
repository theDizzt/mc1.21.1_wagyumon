package com.wagyumon.client.species

import com.wagyumon.client.editor.OptionPickerScreen
import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.species.SpeciesDetailPayload
import com.wagyumon.feature.species.SpeciesOpenPayload
import com.wagyumon.feature.species.SpeciesOverrides
import com.wagyumon.feature.species.SpeciesSavePayload
import com.wagyumon.feature.species.DexPatch
import com.wagyumon.feature.species.DexPatchPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents

/** 종 편집기 패킷 수신. 편집 화면이 열려 있으면(선택 창을 띄운 중이어도) 그 화면만 갱신한다. */
object SpeciesClient {
    private var screen: SpeciesEditorScreen? = null
    var patches: Map<String, DexPatch> = emptyMap()
        private set

    fun register() {
        WagyumonClientNetwork.receive(SpeciesSavePayload.TYPE) { packet, _ ->
            SpeciesOverrides.syncClient(packet.species, packet.data)
        }
        val parts = StringBuilder()
        WagyumonClientNetwork.receive(DexPatchPayload.TYPE) { packet, _ ->
            if (packet.first) parts.clear()
            parts.append(packet.part)
            if (packet.last) {
                patches = DexPatchPayload.parse(parts.toString())
                parts.clear()
            }
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            parts.clear()
            patches = emptyMap()
        }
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
