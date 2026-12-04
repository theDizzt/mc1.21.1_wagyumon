package com.wagyumon.core.command

import net.minecraft.commands.CommandSourceStack

/**
 * 권한 검사 일원화. 현재는 바닐라 OP 레벨을 사용한다.
 * 추후 LuckPerms(fabric-permissions-api) 를 도입하면 여기만 수정하면 된다.
 */
object Permissions {
    const val ADMIN_LEVEL = 2

    fun isAdmin(source: CommandSourceStack): Boolean = source.hasPermission(ADMIN_LEVEL)

    /** node 예: "wagyumon.command.give" */
    @Suppress("UNUSED_PARAMETER")
    fun check(source: CommandSourceStack, node: String, defaultLevel: Int = ADMIN_LEVEL): Boolean =
        source.hasPermission(defaultLevel)
}
