package com.wagyumon.client.party

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.wagyumon.Wagyumon
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.network.chat.Component
import java.nio.file.Files
import java.io.IOException

object PartyHudScale {
    private val file = FabricLoader.getInstance().configDir.resolve("wagyumon/party_hud_scale.txt")
    private const val MIN = 50
    private const val MAX = 150
    private var percent = 100
    @JvmStatic fun factor() = percent / 100f

    fun register() {
        try {
            if (Files.exists(file)) percent = Files.readString(file).trim().toIntOrNull()?.takeIf { it in MIN..MAX } ?: 100
        } catch (e: IOException) {
            Wagyumon.LOGGER.warn("파티 HUD 크기 설정을 읽을 수 없습니다.", e)
        }
        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(ClientCommandManager.literal("wmpartyhud")
                .executes {
                    it.source.sendFeedback(Component.literal("파티 HUD 크기 ${percent}% · /wmpartyhud <50~150>"))
                    1
                }
                .then(ClientCommandManager.argument("percent", IntegerArgumentType.integer(MIN, MAX)).executes {
                    val next = IntegerArgumentType.getInteger(it, "percent")
                    try {
                        Files.createDirectories(file.parent)
                        Files.writeString(file, next.toString())
                    } catch (e: IOException) {
                        Wagyumon.LOGGER.warn("파티 HUD 크기 설정을 저장할 수 없습니다.", e)
                        it.source.sendError(Component.literal("파티 HUD 크기를 저장할 수 없습니다."))
                        return@executes 0
                    }
                    percent = next
                    it.source.sendFeedback(Component.literal("파티 HUD 크기를 ${next}%로 설정했습니다."))
                    1
                }))
        }
    }
}
