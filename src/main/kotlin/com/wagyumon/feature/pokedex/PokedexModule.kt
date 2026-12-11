package com.wagyumon.feature.pokedex

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.feature.species.HoehwaDexAudit
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands

/**
 * 도감 관리 명령. 도감 화면은 Cobblemon 기본 도감 UI(도감 아이템, 단축키 Y)를 쓴다.
 * `/wm dex check`: 회화 본토·비경 도감 밖의 포켓몬을 쓰는 설정(트레이너·프리셋·샘플·스폰) 점검.
 */
object PokedexModule : WagyumonModule {
    override val id = "pokedex"

    /** 포켓몬 드롭 없앰 (모듈 설정과 관계없이 항상). */
    override fun onInitialize() { NoPokemonDrops.register() }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("dex").requires(Permissions::isAdmin)
            .then(Commands.literal("check").executes { ctx ->
                val lines = HoehwaDexAudit.report()
                if (lines.isEmpty()) Messages.success(ctx.source, "회화 본토·비경 도감 밖의 포켓몬을 쓰는 설정이 없습니다.")
                else {
                    Messages.error(ctx.source, "회화 본토·비경 도감 밖의 포켓몬을 쓰는 설정 ${lines.size}건 (전체 목록은 서버 로그):")
                    lines.take(15).forEach { Messages.error(ctx.source, " - ${it.take(200)}") }
                    if (lines.size > 15) Messages.error(ctx.source, " ... 외 ${lines.size - 15}건")
                }
                lines.size
            }))
    }
}
