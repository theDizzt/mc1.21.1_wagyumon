package com.wagyumon.feature.shop

import com.google.gson.GsonBuilder
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.economy.MoneyRules
import java.nio.file.Files

/**
 * 상점 항목. 구매 목록: [count]개 묶음을 [price]P 에 판다. 매입 목록: [count]개 묶음을 [price]P 에 사들인다.
 * [badges]: 배지를 이만큼 가져야 목록에 보인다 (0: 항상).
 */
data class ShopEntry(var item: String = "minecraft:bread", var count: Int = 1, var price: Long = 100, var badges: Int = 0)

data class ShopDefinition(
    var id: String = "",
    var name: String = "새 상점",
    /** 상점 NPC 의 Cobblemon NPC 클래스. */
    var npcClass: String = "cobblemon:standard",
    /** 상점이 파는 것 (플레이어가 산다). */
    var buy: MutableList<ShopEntry> = mutableListOf(),
    /** 상점이 사들이는 것 (플레이어가 판다). */
    var sell: MutableList<ShopEntry> = mutableListOf(),
)

data class ShopSettings(var shops: MutableList<ShopDefinition> = mutableListOf())

/** `config/wagyumon/shops.json`. 처음 실행하면 예시 상점(프렌들리숍)을 만든다. */
object ShopConfig {
    val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val file get() = ConfigManager.configDir.resolve("shops.json")
    private val ID = Regex("[a-z0-9_-]{1,48}")
    const val MAX_SHOPS = 64
    const val MAX_ENTRIES = 54

    fun defaults() = ShopSettings(mutableListOf(ShopDefinition("friendly_shop", "프렌들리숍",
        buy = mutableListOf(
            ShopEntry("cobblemon:poke_ball", 1, 200), ShopEntry("cobblemon:great_ball", 1, 600, 1), ShopEntry("cobblemon:ultra_ball", 1, 800, 3),
            ShopEntry("cobblemon:potion", 1, 200), ShopEntry("cobblemon:super_potion", 1, 700, 1), ShopEntry("cobblemon:hyper_potion", 1, 1500, 3),
            ShopEntry("cobblemon:max_potion", 1, 2500, 5), ShopEntry("cobblemon:full_restore", 1, 3000, 7), ShopEntry("cobblemon:revive", 1, 2000, 3),
            ShopEntry("cobblemon:antidote", 1, 200), ShopEntry("cobblemon:paralyze_heal", 1, 300), ShopEntry("cobblemon:awakening", 1, 250),
            ShopEntry("cobblemon:burn_heal", 1, 300), ShopEntry("cobblemon:ice_heal", 1, 100), ShopEntry("cobblemon:full_heal", 1, 400, 4),
        ),
        sell = mutableListOf(
            ShopEntry("cobblemon:poke_ball", 1, 100), ShopEntry("cobblemon:great_ball", 1, 300), ShopEntry("cobblemon:ultra_ball", 1, 400),
            ShopEntry("cobblemon:potion", 1, 100), ShopEntry("cobblemon:super_potion", 1, 350), ShopEntry("cobblemon:hyper_potion", 1, 750),
        ))))

    /** 파일 전체를 검증한 뒤 돌려준다 (실패하면 예외, 호출자가 기존 설정을 유지). */
    fun load(itemExists: (String) -> Boolean): Map<String, ShopDefinition> {
        Files.createDirectories(file.parent)
        if (!Files.exists(file)) save(defaults())
        require(Files.size(file) <= 1024 * 1024) { "shops.json 최대 1 MiB" }
        val settings = Files.newBufferedReader(file).use { gson.fromJson(it, ShopSettings::class.java) } ?: ShopSettings()
        validate(settings, itemExists)
        return settings.shops.associateBy { it.id }
    }

    fun save(settings: ShopSettings) {
        Files.createDirectories(file.parent)
        val tmp = file.resolveSibling("shops.json.tmp")
        Files.newBufferedWriter(tmp).use { gson.toJson(settings, it) }
        Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    fun read(): ShopSettings = if (!Files.exists(file)) defaults()
        else Files.newBufferedReader(file).use { gson.fromJson(it, ShopSettings::class.java) } ?: ShopSettings()

    fun validate(settings: ShopSettings, itemExists: (String) -> Boolean) {
        val shops = requireNotNull(settings.shops) { "shops 가 비었습니다." }
        require(shops.size <= MAX_SHOPS) { "상점은 최대 $MAX_SHOPS 개" }
        require(shops.map { it.id }.toSet().size == shops.size) { "상점 ID가 중복됩니다." }
        shops.forEach { validate(it, itemExists) }
    }

    fun validate(s: ShopDefinition, itemExists: (String) -> Boolean) {
        require(s.id.matches(ID)) { "상점 ID는 소문자·숫자·_·- 1~48자: ${s.id}" }
        require(s.name.isNotBlank() && s.name.length <= 32 && s.name.none { it.isISOControl() }) { "${s.id}: 이름은 1~32자" }
        require(s.npcClass.isNotBlank() && s.npcClass.length <= 128) { "${s.id}: NPC 클래스를 입력하세요." }
        for ((kind, list) in listOf("판매" to requireNotNull(s.buy) { "${s.id}: buy 가 비었습니다." },
                "매입" to requireNotNull(s.sell) { "${s.id}: sell 이 비었습니다." })) {
            require(list.size <= MAX_ENTRIES) { "${s.id}: $kind 목록은 최대 $MAX_ENTRIES 개" }
            list.forEachIndexed { i, e ->
                val at = "${s.id} $kind ${i + 1}"
                require(itemExists(e.item)) { "$at: 알 수 없는 아이템 ${e.item}" }
                require(e.count in 1..64) { "$at: 묶음 수량은 1~64" }
                require(e.price in 1..MoneyRules.MAX) { "$at: 가격은 1~999,999,999P" }
                require(e.badges in 0..99) { "$at: 필요 배지 수는 0~99" }
            }
        }
    }
}
