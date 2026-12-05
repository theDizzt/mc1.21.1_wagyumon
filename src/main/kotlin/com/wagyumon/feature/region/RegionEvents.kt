package com.wagyumon.feature.region

import com.wagyumon.Wagyumon
import net.fabricmc.fabric.api.event.EventFactory
import net.minecraft.server.level.ServerPlayer

/** Fired on the server thread after membership changes, including join/leave and reload. */
object RegionEvents {
    fun interface Listener {
        fun changed(player: ServerPlayer, previous: List<RegionDefinition>, current: List<RegionDefinition>)
    }

    val CHANGE = EventFactory.createArrayBacked(Listener::class.java) { listeners ->
        Listener { player, previous, current ->
            for (listener in listeners) {
                try {
                    listener.changed(player, previous, current)
                } catch (e: Exception) {
                    Wagyumon.LOGGER.error("영역 이벤트 처리 실패", e)
                }
            }
        }
    }
}
