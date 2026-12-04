package com.wagyumon.core

import com.wagyumon.core.config.ConfigManager
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

/**
 * 서버 전용 모드이므로 클라이언트 번역 키 대신 리터럴 텍스트를 사용한다.
 * (클라이언트에 모드가 없어도 정상 표시됨)
 */
object Messages {
    fun prefixed(text: String): Component = Component.literal(ConfigManager.config.messagePrefix + text)

    fun format(template: String, vararg placeholders: Pair<String, Any?>): String =
        placeholders.fold(template) { acc, (key, value) -> acc.replace("{$key}", value.toString()) }

    fun send(player: ServerPlayer, text: String) = player.sendSystemMessage(prefixed(text))

    fun success(source: CommandSourceStack, text: String) = source.sendSuccess({ prefixed(text) }, false)

    fun error(source: CommandSourceStack, text: String) = source.sendFailure(prefixed("§c$text"))

    fun broadcast(server: MinecraftServer, text: String) =
        server.playerList.broadcastSystemMessage(prefixed(text), false)
}
