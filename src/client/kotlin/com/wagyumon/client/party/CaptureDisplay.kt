package com.wagyumon.client.party

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.compat.cobblemon.CaptureRecord
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import java.util.UUID

object CaptureDisplay {
    private var current: CaptureRecord? = null
    fun register() {
        WagyumonClientNetwork.receive(CaptureRecord.TYPE) { result, _ ->
            if (current?.id == result.id) current = result
        }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> current = null }
    }

    @JvmStatic fun get(id: UUID): CaptureRecord {
        current?.takeIf { it.id == id }?.let { return it }
        val request = CaptureRecord(id)
        current = request
        WagyumonClientNetwork.send(request)
        return request
    }
}
