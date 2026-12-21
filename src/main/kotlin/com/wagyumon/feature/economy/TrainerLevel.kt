package com.wagyumon.feature.economy

import com.wagyumon.core.config.ConfigManager

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.LongArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.wagyumon.Wagyumon
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.data.UserDatabase
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.GameProfileArgument
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import java.util.UUID

/**
 * 트레이너(유저) 레벨·경험치 (`players.db` trainer_exp). 바닐라 경험치는 쓰지 않는다 (VanillaExp 가 차단).
 *
 * - 표시: 플레이어의 바닐라 경험치 값(레벨·막대·총량)을 트레이너 레벨로 덮어쓴다. 바닐라 클라이언트에서도 경험치 바에 보인다.
 *   인챈트 테이블·모루의 "필요 레벨" 판정도 이 값(트레이너 레벨)을 쓴다. 레벨은 소모되지 않고 포켓달러를 낸다.
 * - 획득: 배틀에서 내 포켓몬들이 얻은 경험치의 합 (야생·트레이너, PokemonBattleExpMixin),
 *   포획 시 쓰러뜨렸다면 얻었을 양 (ExpRules.capture), 트레이너 정의의 추가 경험치 (TrainerModule), 퀘스트 보상(예정).
 */
object TrainerLevel {
    fun exp(uuid: UUID): Long = UserDatabase.trainerExp(uuid)
    fun level(uuid: UUID): Int = LevelCurve.level(exp(uuid))

    fun register() {
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> apply(handler.player) }
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register { _, player, _ -> apply(player) }
        // 배틀 경험치는 PokemonBattleExpMixin 이 모아 두고 다음 틱에 플레이어별로 한 번에 지급 (알림 한 번).
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register { flushBattleExp() }
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register { pendingBattleExp.clear() }
        CobblemonEvents.POKEMON_CAPTURED.subscribe(Priority.NORMAL) { event ->
            runCatching {
                val pokemon = event.pokemon
                give(event.player.uuid, captureExp(event.player, pokemon), "capture:${pokemon.species.resourceIdentifier.path}")
            }.onFailure { Wagyumon.LOGGER.error("[트레이너 레벨] 포획 경험치 지급 실패", it) }
        }
    }

    /** 이번 틱에 배틀이 끝나며 포켓몬들이 얻은 경험치 합 (플레이어별). */
    private val pendingBattleExp = LinkedHashMap<UUID, Long>()

    /** PlayerBattleActor.awardExperience 시작 (mixin): 포켓몬 한 마리가 배틀에서 얻는 경험치. */
    @JvmStatic fun onPokemonExp(actor: PlayerBattleActor, experience: Int) {
        try {
            if (experience <= 0) return
            // Cobblemon 은 PvP 경험치가 꺼져 있으면 지급하지 않는다: 같은 조건을 따른다.
            if (actor.battle.isPvP && !com.cobblemon.mod.common.Cobblemon.config.allowExperienceFromPvP) return
            pendingBattleExp.merge(actor.uuid, experience.toLong()) { a, b -> a + b }
        } catch (e: Exception) { Wagyumon.LOGGER.debug("[트레이너 레벨] 배틀 경험치 기록 실패", e) }
    }

    private fun pokemonRate() = com.cobblemon.mod.common.Cobblemon.config.experienceMultiplier.toDouble()

    private fun trainerRate(rate: Double) = ConfigManager.config.let {
        ExpRules.trainerRate(rate, it.trainerExperienceMultiplier, it.trainerExperienceFollowsPokemon)
    }

    private fun flushBattleExp() {
        if (pendingBattleExp.isEmpty()) return
        val batch = LinkedHashMap(pendingBattleExp); pendingBattleExp.clear()
        batch.forEach { (uuid, amount) ->
            runCatching {
                val rate = pokemonRate()
                val gain = ExpRules.battle(amount, rate, trainerRate(rate))
                if (gain > 0) give(uuid, gain, "battle")
            }
                .onFailure { Wagyumon.LOGGER.error("[트레이너 레벨] 배틀 경험치 지급 실패", it) }
        }
    }

    /**
     * 포획 경험치 = 쓰러뜨렸다면 내 포켓몬들이 얻었을 양.
     * 배틀 중 포획: 그 포켓몬과 마주친 내 포켓몬마다 계산해 합산. 배틀 밖 포획(또는 배틀을 찾지 못함): 파티 맨 앞의 기절하지 않은 포켓몬 기준.
     */
    private fun captureExp(player: ServerPlayer, pokemon: com.cobblemon.mod.common.pokemon.Pokemon): Long {
        val multiplier = trainerRate(pokemonRate())
        val base = pokemon.form.baseExperienceYield
        val actor = com.cobblemon.mod.common.battles.BattleRegistry.getBattleByParticipatingPlayer(player)
            ?.actors?.filterIsInstance<PlayerBattleActor>()?.firstOrNull { it.uuid == player.uuid }
        val receivers = actor?.pokemonList.orEmpty()
            .filter { bp -> bp.facedOpponents.any { it.originalPokemon.uuid == pokemon.uuid || it.effectedPokemon.uuid == pokemon.uuid } }
            .map { it.effectedPokemon.level }
            .ifEmpty {
                listOfNotNull(com.cobblemon.mod.common.Cobblemon.storage.getParty(player)
                    .firstOrNull { it.uuid != pokemon.uuid && !it.isFainted() }?.level)
            }
            .ifEmpty { listOf(pokemon.level) }
        return receivers.sumOf { ExpRules.capture(base, pokemon.level, it, multiplier) }.coerceAtMost(ExpRules.MAX_GAIN)
    }

    /** 플레이어의 바닐라 경험치 값을 트레이너 레벨로 맞추고 클라이언트에 보낸다. */
    @JvmStatic fun apply(player: ServerPlayer) {
        runCatching {
            val exp = exp(player.uuid)
            val level = LevelCurve.level(exp)
            val (now, need) = LevelCurve.progress(exp)
            player.experienceLevel = level
            player.experienceProgress = if (need == 0L) 0f else (now.toDouble() / need).toFloat().coerceIn(0f, 0.999f)
            player.totalExperience = exp.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            player.connection?.send(ClientboundSetExperiencePacket(player.experienceProgress, player.totalExperience, player.experienceLevel))
        }.onFailure { Wagyumon.LOGGER.warn("[트레이너 레벨] 경험치 표시 갱신 실패: {}", player.gameProfile.name, it) }
    }

    /** 경험치 지급 (최대치에서 멈춤). 실제로 늘어난 양을 돌려준다. [notify] 면 접속 중인 플레이어에게 알린다. */
    fun give(uuid: UUID, amount: Long, reason: String, notify: Boolean = true): Long {
        if (amount <= 0) return 0
        val old = exp(uuid)
        val new = if (amount >= LevelCurve.MAX_EXP - old) LevelCurve.MAX_EXP else old + amount
        if (new == old) return 0
        UserDatabase.setTrainerExp(uuid, new)
        Wagyumon.LOGGER.debug("[트레이너 레벨] {} +{} -> {} ({})", uuid, new - old, new, reason)
        val player = Wagyumon.server?.playerList?.getPlayer(uuid) ?: return new - old
        apply(player)
        if (notify) player.displayClientMessage(Component.literal("§b트레이너 경험치 +%,d".format(new - old)), true)
        announceLevel(player, LevelCurve.level(old), LevelCurve.level(new))
        if (LevelCurve.level(new) > LevelCurve.level(old)) runCatching { LevelRewards.check(player) }
            .onFailure { Wagyumon.LOGGER.error("[레벨 보상] 지급 실패: {}", player.gameProfile.name, it) }
        return new - old
    }

    /** 관리자 설정 (레벨이 내려갈 수도 있음). */
    fun set(uuid: UUID, exp: Long) {
        require(exp in 0..LevelCurve.MAX_EXP) { "경험치는 0~%,d".format(LevelCurve.MAX_EXP) }
        UserDatabase.setTrainerExp(uuid, exp)
        Wagyumon.server?.playerList?.getPlayer(uuid)?.let { apply(it); LevelRewards.check(it) }
    }

    private fun announceLevel(player: ServerPlayer, old: Int, new: Int) {
        if (new <= old) return
        player.sendSystemMessage(Component.literal("§a§l트레이너 레벨 업! §r§aLv.$old → Lv.$new"))
        player.serverLevel().playSound(null, player.x, player.y, player.z, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.75f, 1f)
    }

    /** "Lv.12 (340 / 469)" */
    fun describe(exp: Long): String {
        val level = LevelCurve.level(exp)
        val (now, need) = LevelCurve.progress(exp)
        return if (need == 0L) "Lv.$level (최대)" else "Lv.$level (%,d / %,d)".format(now, need)
    }

    // ------------------------------------------------------------------ 명령어

    private fun safely(source: CommandSourceStack, action: () -> Unit): Int = try { action(); 1 }
        catch (e: Exception) {
            if (e !is IllegalArgumentException && e !is com.mojang.brigadier.exceptions.CommandSyntaxException) Wagyumon.LOGGER.error("[트레이너 레벨] 명령 실패", e)
            source.sendFailure(Component.literal(e.message ?: "트레이너 레벨 처리에 실패했습니다.")); 0
        }
    private fun target(ctx: CommandContext<CommandSourceStack>): Pair<UUID, String> {
        val profiles = GameProfileArgument.getGameProfiles(ctx, "player")
        require(profiles.size == 1) { "플레이어 한 명을 지정하세요." }
        return profiles.first().let { it.id to it.name }
    }

    /**
     * /wm level                              내 레벨·경험치
     * /wm level get <플레이어>                 (OP, 오프라인 포함)
     * /wm level give <플레이어> <경험치>        (OP)
     * /wm level set <플레이어> level <레벨>     (OP) 그 레벨 시작 경험치로
     * /wm level set <플레이어> exp <경험치>     (OP)
     * /wm level rewards [reload]              (OP) 레벨 도달 보상 개수 / level_rewards.json 다시 읽기
     */
    fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        val player = { Commands.argument("player", GameProfileArgument.gameProfile()) }
        root.then(Commands.literal("level")
            .executes { ctx -> safely(ctx.source) {
                val self = ctx.source.playerOrException
                ctx.source.sendSuccess({ Component.literal("트레이너 레벨: ${describe(exp(self.uuid))}").withStyle(ChatFormatting.AQUA) }, false)
            } }
            .then(Commands.literal("rewards").requires(Permissions::isAdmin).executes { ctx ->
                ctx.source.sendSuccess({ Component.literal("레벨 보상 ${LevelRewards.count()}개 (config/wagyumon/level_rewards.json)") }, false); 1
            }.then(Commands.literal("reload").executes { ctx ->
                val problem = LevelRewards.reload()
                if (problem == null) { ctx.source.sendSuccess({ Component.literal("레벨 보상을 다시 읽었습니다. (${LevelRewards.count()}개)") }, true); 1 }
                else { ctx.source.sendFailure(Component.literal("level_rewards.json 오류, 기존 설정 유지: $problem")); 0 }
            }))
            .then(Commands.literal("get").requires(Permissions::isAdmin).then(player().executes { ctx -> safely(ctx.source) {
                val (uuid, name) = target(ctx)
                ctx.source.sendSuccess({ Component.literal("$name 의 트레이너 레벨: ${describe(exp(uuid))}") }, false)
            } }))
            .then(Commands.literal("give").requires(Permissions::isAdmin).then(player()
                .then(Commands.argument("amount", LongArgumentType.longArg(1, LevelCurve.MAX_EXP)).executes { ctx -> safely(ctx.source) {
                    val (uuid, name) = target(ctx)
                    val given = give(uuid, LongArgumentType.getLong(ctx, "amount"), "admin:${ctx.source.textName.take(64)}")
                    ctx.source.sendSuccess({ Component.literal("${name}에게 경험치 %,d 지급. 현재 ${describe(exp(uuid))}".format(given)) }, true)
                } })))
            .then(Commands.literal("set").requires(Permissions::isAdmin).then(player()
                .then(Commands.literal("level").then(Commands.argument("level", IntegerArgumentType.integer(1, LevelCurve.MAX_LEVEL)).executes { ctx -> safely(ctx.source) {
                    val (uuid, name) = target(ctx)
                    set(uuid, LevelCurve.total(IntegerArgumentType.getInteger(ctx, "level")))
                    ctx.source.sendSuccess({ Component.literal("$name 의 트레이너 레벨을 ${describe(exp(uuid))}(으)로 설정") }, true)
                } }))
                .then(Commands.literal("exp").then(Commands.argument("exp", LongArgumentType.longArg(0, LevelCurve.MAX_EXP)).executes { ctx -> safely(ctx.source) {
                    val (uuid, name) = target(ctx)
                    set(uuid, LongArgumentType.getLong(ctx, "exp"))
                    ctx.source.sendSuccess({ Component.literal("$name 의 트레이너 경험치를 ${describe(exp(uuid))}(으)로 설정") }, true)
                } }))))
        )
    }
}
