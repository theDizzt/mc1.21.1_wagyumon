package com.wagyumon.feature.pokedex

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.Messages
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.species.HoehwaDex
import com.wagyumon.feature.species.HoehwaDexAudit
import com.wagyumon.feature.spawn.RegionSpawnModule
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.server.level.ServerPlayer

/**
 * 회화도감 (커스텀 도감). `/wm dex` 또는 단축키(기본 Y)로 연다.
 *
 * 목록은 회화도감 A/B 정의(HoehwaDex), 발견·포획은 Cobblemon 의 저장된 도감 기록, 등장 지역은 영역 스폰 설정에서 만든다.
 * 도감 기록은 읽기만 한다. 관리자는 `/wm dex <플레이어>` 로 다른 플레이어의 도감을, `/wm dex check` 로 설정 점검을 본다.
 */
object PokedexModule : WagyumonModule {
    override val id = "pokedex"

    override fun onInitialize() { WagyumonNetwork.s2c(PokedexPayload.TYPE, PokedexPayload.CODEC) }

    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("dex")
            .executes { ctx -> open(ctx.source, ctx.source.playerOrException) }
            .then(Commands.literal("check").requires(Permissions::isAdmin).executes { ctx ->
                val lines = HoehwaDexAudit.report()
                if (lines.isEmpty()) Messages.success(ctx.source, "회화도감 A/B 밖의 포켓몬을 쓰는 설정이 없습니다.")
                else {
                    Messages.error(ctx.source, "회화도감 A/B 밖의 포켓몬을 쓰는 설정 ${lines.size}건 (전체 목록은 서버 로그):")
                    lines.take(15).forEach { Messages.error(ctx.source, " - ${it.take(200)}") }
                    if (lines.size > 15) Messages.error(ctx.source, " ... 외 ${lines.size - 15}건")
                }
                lines.size
            })
            .then(Commands.argument("player", EntityArgument.player()).requires { it.hasPermission(2) }
                .executes { ctx -> open(ctx.source, EntityArgument.getPlayer(ctx, "player")) }))
    }

    private fun open(source: CommandSourceStack, target: ServerPlayer): Int {
        if (!ModuleManager.isEnabled(this)) { Messages.error(source, "pokedex 모듈이 비활성화되어 있습니다."); return 0 }
        val viewer = source.player ?: run { Messages.error(source, "도감은 게임 안에서만 열 수 있습니다."); return 0 }
        val entries = HoehwaDex.entries()
        if (entries.isEmpty()) { Messages.error(source, "회화도감 데이터를 불러오지 못했습니다. 관리자에게 알려 주세요."); return 0 }
        val payload = try { build(target, entries) } catch (e: Exception) {
            Wagyumon.LOGGER.warn("회화도감 조회 실패: {}", target.uuid, e)
            Messages.error(source, "도감 기록을 읽지 못했습니다. 잠시 후 다시 열어 주세요."); return 0
        }
        if (!WagyumonNetwork.send(viewer, payload)) {
            Messages.error(source, "클라이언트에 같은 버전의 Wagyumon을 설치해 주세요."); return 0
        }
        return 1
    }

    private fun build(target: ServerPlayer, entries: List<HoehwaDex.Entry>): PokedexPayload {
        val records = Cobblemon.playerDataManager.getPokedexData(target)
        val bySpecies = runCatching { RegionSpawnModule.speciesRegions() }
            .onFailure { Wagyumon.LOGGER.warn("도감 등장 지역 계산 실패", it) }.getOrDefault(emptyMap())
        val regionNames = ArrayList<String>()
        val regionIndex = HashMap<String, Int>()
        val rows = entries.take(PokedexPayload.MAX_ROWS).map { e ->
            val id = e.species.resourceIdentifier
            val progress = when (records.getKnowledgeForSpecies(id)) {
                PokedexEntryProgress.OWNED -> 2
                PokedexEntryProgress.SEEN -> 1
                else -> 0
            }
            // 미발견 종의 등장 지역은 보내지 않는다 (스포일러 방지).
            val regions = if (progress == 0) emptyList() else bySpecies[id].orEmpty().mapNotNull { name ->
                regionIndex[name] ?: if (regionNames.size < PokedexPayload.MAX_REGIONS) {
                    regionNames += name; (regionNames.size - 1).also { regionIndex[name] = it }
                } else null
            }
            PokedexRow(id.toString(), if (e.dex == "A") 0 else 1, e.number, progress, regions)
        }
        return PokedexPayload(target.gameProfile.name, regionNames, rows)
    }
}
