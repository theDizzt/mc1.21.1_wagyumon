package com.wagyumon.core.module

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.compat.cobblemon.CobblemonListener
import net.minecraft.commands.CommandSourceStack
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

/**
 * 서버 기능 단위. 새 기능은 이 인터페이스를 구현하고 [ModuleManager] 에 등록한다.
 *
 * - Cobblemon 이벤트는 [CobblemonListener] 의 메서드를 override 해서 받는다.
 *   (이벤트 구독은 CobblemonHooks 가 한 번만 하고, 활성화된 모듈에만 전달하므로
 *    /wagyumon reload 로 모듈을 켜고 끌 수 있다.)
 * - 모듈 활성화 여부는 config.json 의 modules.<id> 로 제어된다.
 */
interface WagyumonModule : CobblemonListener {
    /** config 키 및 로그에 쓰이는 고유 id (snake_case) */
    val id: String

    val defaultEnabled: Boolean get() = true

    /** 모드 초기화 시 1회 (활성화 여부와 무관하게 호출) */
    fun onInitialize() {}

    fun onServerStarted(server: MinecraftServer) {}
    fun onServerStopping(server: MinecraftServer) {}
    fun onServerTick(server: MinecraftServer) {}

    fun onPlayerJoin(player: ServerPlayer) {}
    fun onPlayerLeave(player: ServerPlayer) {}

    /** /wagyumon reload 이후 */
    fun onReload() {}

    /** Called once when reload disables this module; release persistent client/server state. */
    fun onDisabled() {}

    /** /wagyumon 아래에 하위 명령을 붙인다. 비활성 모듈의 명령도 등록되므로 실행 시 [ModuleManager.isEnabled] 를 확인할 것. */
    fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {}
}
