package com.wagyumon.core.command

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.StringArgumentType
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.Messages
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.ModuleManager
import com.wagyumon.feature.region.RegionModule
import com.wagyumon.feature.townmap.TownMapModule
import com.wagyumon.feature.editor.PokemonEditor
import com.wagyumon.feature.species.SpeciesEditor
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument

/**
 * /wagyumon (별칭 /wm)
 *  - info                          : 버전 정보
 *  - reload                        : 설정 다시 읽기            (OP)
 *  - modules                       : 모듈 목록/상태            (OP)
 *  - give <player> <properties>    : 포켓몬 지급               (OP)
 *  - party <player>                : 파티 조회                 (OP)
 *  - edit [player]                : 포켓몬 개체 편집 화면 (GUI) (OP)
 *  - species [species]             : 종 데이터 편집 화면 (GUI)   (OP, 그 종 전체에 적용)
 *  - heal <player>                 : 파티 회복                 (OP)
 *  - userdata [player]             : 유저 데이터 편집 화면 (GUI) (OP, 오프라인 유저 포함)
 *  - (모듈이 추가하는 하위 명령)
 */
object WagyumonCommands {
    fun register() {
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ -> registerAll(dispatcher) }
    }

    private fun registerAll(dispatcher: CommandDispatcher<CommandSourceStack>) {
        val root = Commands.literal("wagyumon")
            .then(Commands.literal("dashboard").requires(Permissions::isAdmin).executes { ctx ->
                if (com.wagyumon.feature.editor.DashboardPayload.open(ctx.source.playerOrException)) 1
                else {
                    Messages.error(ctx.source, "대시보드를 지원하는 클라이언트로 업데이트하세요.")
                    0
                }
            })
            .then(Commands.literal("bag").executes { com.wagyumon.Bag.open(it.source.playerOrException) })
            .then(Commands.literal("info").executes { ctx ->
                val version = { id: String ->
                    FabricLoader.getInstance().getModContainer(id).map { it.metadata.version.friendlyString }.orElse("?")
                }
                Messages.success(ctx.source, "Wagyumon ${version(Wagyumon.MOD_ID)} / Cobblemon ${version("cobblemon")}")
                1
            })
            .then(Commands.literal("reload").requires(Permissions::isAdmin).executes { ctx ->
                val previousRevision = RegionModule.revision
                Wagyumon.reload()
                if (ModuleManager.isEnabled(RegionModule) && ModuleManager.isEnabled(TownMapModule)) {
                    val status = TownMapModule.railwayReloadStatus(previousRevision)
                    if (status == null) {
                        Messages.error(ctx.source, "노선도 갱신 실패 · region.json과 서버 로그를 확인하세요.")
                        return@executes 0
                    }
                    Messages.success(ctx.source, status)
                }
                Messages.success(ctx.source, "설정을 다시 불러왔습니다. (포켓몬 성비 재적용 포함)")
                1
            })
            .then(Commands.literal("modules").requires(Permissions::isAdmin).executes { ctx ->
                ModuleManager.all.forEach {
                    val state = if (ModuleManager.isEnabled(it)) "§a활성" else "§c비활성"
                    Messages.success(ctx.source, "§f${it.id}: $state")
                }
                1
            })
            .then(Commands.literal("give").requires(Permissions::isAdmin)
                .then(Commands.argument("player", EntityArgument.player())
                    .then(Commands.argument("properties", StringArgumentType.greedyString()).executes { ctx ->
                        val player = EntityArgument.getPlayer(ctx, "player")
                        val props = StringArgumentType.getString(ctx, "properties")
                        val pokemon = try {
                            CobblemonBridge.createPokemon(props)
                        } catch (e: Exception) {
                            Messages.error(ctx.source, "포켓몬 생성 실패: ${e.message}")
                            return@executes 0
                        }
                        if (CobblemonBridge.givePokemon(player, pokemon)) {
                            Messages.success(ctx.source, "${com.wagyumon.feature.nickname.NicknameModule.label(player)} 에게 ${CobblemonBridge.displayName(pokemon)} (Lv.${pokemon.level}) 지급")
                            1
                        } else {
                            Messages.error(ctx.source, "파티와 PC 가 가득 찼습니다.")
                            0
                        }
                    })))
            .then(Commands.literal("party").requires(Permissions::isAdmin)
                .then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                    val player = EntityArgument.getPlayer(ctx, "player")
                    val party = CobblemonBridge.party(player)
                    Messages.success(ctx.source, "§e${com.wagyumon.feature.nickname.NicknameModule.label(player)}§f 의 파티 (${party.occupied()}/6)")
                    party.forEachIndexed { index, pokemon ->
                        val shiny = if (pokemon.shiny) " §d✦" else ""
                        val hp = "${pokemon.currentHealth}/${pokemon.maxHealth}"
                        Messages.success(ctx.source, "§7${index + 1}. §f${CobblemonBridge.displayName(pokemon)} Lv.${pokemon.level}$shiny §7HP $hp")
                    }
                    1
                }))
            .then(Commands.literal("edit").requires(Permissions::isAdmin)
                .executes { ctx -> openEditor(ctx.source, ctx.source.playerOrException) }
                .then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                    openEditor(ctx.source, EntityArgument.getPlayer(ctx, "player"))
                }))
            .then(Commands.literal("species").requires(Permissions::isAdmin)
                .executes { ctx -> openSpeciesEditor(ctx.source, "") }
                .then(Commands.argument("species", StringArgumentType.word())
                    .suggests { _, builder ->
                        com.wagyumon.feature.species.HoehwaDex.entries().map { it.species }
                            .forEach { if (it.name.lowercase().startsWith(builder.remainingLowerCase)) builder.suggest(it.name.lowercase()) }
                        builder.buildFuture()
                    }
                    .executes { ctx -> openSpeciesEditor(ctx.source, StringArgumentType.getString(ctx, "species")) }))
            .then(Commands.literal("heal").requires(Permissions::isAdmin)
                .then(Commands.argument("player", EntityArgument.player()).executes { ctx ->
                    val player = EntityArgument.getPlayer(ctx, "player")
                    CobblemonBridge.healParty(player)
                    Messages.success(ctx.source, "${com.wagyumon.feature.nickname.NicknameModule.label(player)} 의 파티를 회복했습니다.")
                    1
                }))

        ModuleManager.all.forEach { module ->
            try {
                module.registerCommands(root)
            } catch (e: Exception) {
                Wagyumon.LOGGER.error("모듈 {} 명령 등록 실패", module.id, e)
            }
        }

        com.wagyumon.feature.polesign.PoleSignCommands.register(root)
        com.wagyumon.feature.statue.StatueCommands.register(root)
        com.wagyumon.feature.tm.TechnicalMachines.registerCommands(root)
        com.wagyumon.feature.userdata.UserDataEditor.registerCommands(root)
        com.wagyumon.feature.moves.MoveEditor.registerCommands(root)
        com.wagyumon.feature.samples.PokemonSamples.registerCommands(root)
        com.wagyumon.feature.badges.Badges.registerCommands(root)
        com.wagyumon.feature.economy.Money.registerCommands(root)
        com.wagyumon.feature.economy.TrainerLevel.registerCommands(root)
        val node = dispatcher.register(root)
        dispatcher.register(Commands.literal("wm").redirect(node))
    }

    /** 편집 화면은 GUI 라 게임 안의 관리자만 열 수 있다 (콘솔 불가). */
    private fun openEditor(source: CommandSourceStack, target: net.minecraft.server.level.ServerPlayer): Int {
        val admin = source.player
        if (admin == null) {
            Messages.error(source, "편집기는 게임 안에서만 열 수 있습니다.")
            return 0
        }
        if (!PokemonEditor.open(admin, target)) {
            Messages.error(source, "편집 화면을 열 수 없습니다. 클라이언트에 Wagyumon 이 설치되어 있는지 확인하세요.")
            return 0
        }
        return 1
    }

    private fun openSpeciesEditor(source: CommandSourceStack, name: String): Int {
        val admin = source.player
        if (admin == null) {
            Messages.error(source, "편집기는 게임 안에서만 열 수 있습니다.")
            return 0
        }
        var focus = ""
        if (name.isNotEmpty()) {
            val species = PokemonSpecies.getByName(name.lowercase())?.takeIf { com.wagyumon.feature.species.HoehwaDex.allows(it.resourceIdentifier) }
            if (species == null) {
                Messages.error(source, "없는 포켓몬이거나 회화 본토·비경 도감에 없는 포켓몬입니다: $name")
                return 0
            }
            focus = species.resourceIdentifier.toString()
        }
        if (!SpeciesEditor.open(admin, focus)) {
            Messages.error(source, "편집 화면을 열 수 없습니다. 클라이언트에 Wagyumon 이 설치되어 있는지 확인하세요.")
            return 0
        }
        return 1
    }
}
