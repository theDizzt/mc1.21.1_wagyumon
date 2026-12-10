package com.wagyumon.feature.economy

import com.google.gson.GsonBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.data.PlayerDataStore
import com.wagyumon.feature.trainer.TrainerReward
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import java.nio.file.Files

/** 트레이너 레벨 [level] 에 처음 도달하면 한 번 지급. */
data class LevelReward(
    var level: Int = 5,
    var money: Long = 0,
    var items: MutableList<TrainerReward> = mutableListOf(),
    /** 서버 권한 명령, {player} = 이름, {uuid}. */
    var commands: MutableList<String> = mutableListOf(),
    /** 지급할 때 보여 줄 문구 (빈칸: 기본 문구). */
    var message: String = "",
)

data class LevelRewardSettings(var rewards: MutableList<LevelReward> = mutableListOf())

/**
 * 레벨 도달 보상 (`config/wagyumon/level_rewards.json`). 플레이어마다 레벨별로 한 번만 지급하고
 * 플레이어 데이터 플래그 `level_reward.<레벨>` 에 기록한다 (관리자가 레벨을 내렸다 올려도 다시 주지 않음).
 * 레벨이 오를 때와 접속할 때(오프라인 중 관리자 설정 등) 받지 않은 보상을 확인한다.
 */
object LevelRewards {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val file get() = ConfigManager.configDir.resolve("level_rewards.json")
    private var rewards: List<LevelReward> = emptyList()
    private fun flag(level: Int) = "level_reward.$level"
    private fun itemExists(id: String) = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.containsKey(it) } == true

    fun register() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register { reload() }
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register { handler, _, server ->
            server.execute { runCatching { check(handler.player) }.onFailure { Wagyumon.LOGGER.error("[레벨 보상] 확인 실패", it) } }
        }
    }

    /** 파일을 검증해 다시 읽는다. 오류면 기존 목록 유지, 오류 메시지를 돌려준다 (성공: null). */
    fun reload(): String? = try {
        Files.createDirectories(file.parent)
        if (!Files.exists(file)) Files.newBufferedWriter(file).use { gson.toJson(LevelRewardSettings(), it) }
        require(Files.size(file) <= 256 * 1024) { "level_rewards.json 최대 256 KiB" }
        val settings = Files.newBufferedReader(file).use { gson.fromJson(it, LevelRewardSettings::class.java) } ?: LevelRewardSettings()
        val list = requireNotNull(settings.rewards) { "rewards 가 비었습니다." }
        validate(list, ::itemExists)
        rewards = list.sortedBy { it.level }
        Wagyumon.LOGGER.info("[레벨 보상] {}개 불러옴", rewards.size)
        null
    } catch (e: Exception) {
        Wagyumon.LOGGER.error("[레벨 보상] level_rewards.json 오류, 기존 설정 유지: {}", e.message)
        e.message ?: "알 수 없는 오류"
    }

    fun validate(list: List<LevelReward>, itemExists: (String) -> Boolean) {
        require(list.size <= LevelCurve.MAX_LEVEL) { "보상은 최대 ${LevelCurve.MAX_LEVEL}개" }
        require(list.map { it.level }.toSet().size == list.size) { "같은 레벨의 보상이 두 개 있습니다." }
        list.forEach { r ->
            val at = "Lv.${r.level} 보상"
            require(r.level in 2..LevelCurve.MAX_LEVEL) { "$at: 레벨은 2~${LevelCurve.MAX_LEVEL}" }
            require(r.money in 0..MoneyRules.MAX) { "$at: 포켓달러는 0~999,999,999" }
            val items = requireNotNull(r.items) { "$at: items 가 비었습니다." }
            require(items.size <= 16) { "$at: 아이템은 최대 16종" }
            items.forEach { require(itemExists(it.item) && it.count in 1..64) { "$at: 알 수 없는 아이템이거나 수량이 1~64가 아닙니다: ${it.item}" } }
            val commands = requireNotNull(r.commands) { "$at: commands 가 비었습니다." }
            require(commands.size <= 8 && commands.all { it.isNotBlank() && it.length <= 256 && it.none(Char::isISOControl) }) { "$at: 명령어는 최대 8개, 각 1~256자" }
            require((r.message ?: "").length <= 256) { "$at: 문구는 최대 256자" }
        }
    }

    fun count() = rewards.size

    /** 현재 레벨까지 받지 않은 보상을 낮은 레벨부터 지급한다. */
    fun check(player: ServerPlayer) {
        if (rewards.isEmpty()) return
        val level = TrainerLevel.level(player.uuid)
        val data = PlayerDataStore[player]
        rewards.filter { it.level <= level && data.flags[flag(it.level)] != "true" }.forEach { reward ->
            // Mark first so a failing item/command never repeats the money.
            PlayerDataStore.edit(player) { it.flags[flag(reward.level)] = "true" }
            grant(player, reward)
        }
    }

    private fun grant(player: ServerPlayer, r: LevelReward) {
        val parts = mutableListOf<String>()
        if (r.money > 0) {
            val given = Money.give(player.uuid, r.money, "level_reward:${r.level}", notify = false)
            if (given > 0) parts += MoneyRules.format(given)
        }
        r.items.forEach { reward ->
            val item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(reward.item))
            var left = reward.count
            while (left > 0) {
                val stack = ItemStack(item, minOf(left, item.defaultMaxStackSize))
                left -= stack.count
                player.inventory.add(stack)
                if (!stack.isEmpty) player.drop(stack, false)
            }
            parts += "${item.description.string} ${reward.count}개"
        }
        val source = player.server.createCommandSourceStack().withSuppressedOutput()
        r.commands.forEach { raw ->
            val command = raw.removePrefix("/").replace("{player}", player.gameProfile.name).replace("{uuid}", player.stringUUID)
            runCatching { player.server.commands.performPrefixedCommand(source, command) }
                .onFailure { Wagyumon.LOGGER.error("[레벨 보상] Lv.{} 명령 실패: {}", r.level, command, it) }
        }
        val text = r.message.ifEmpty { "트레이너 레벨 ${r.level} 달성 보상" }
        player.sendSystemMessage(Component.literal("§6[레벨 보상] §r$text${if (parts.isEmpty()) "" else ": " + parts.joinToString(", ")}"))
        Wagyumon.LOGGER.info("[레벨 보상] {} Lv.{} 지급", player.gameProfile.name, r.level)
    }
}
