package com.wagyumon.feature.tower

import com.cobblemon.mod.common.api.npc.NPCClasses
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.google.gson.GsonBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.feature.tm.TmCatalog
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files
import java.nio.file.StandardOpenOption

data class TowerTmReward(val number: Int = 1, val count: Int = 1)
data class TowerReward(val wins: Int = 3, val points: Int = 5, val machines: List<TowerTmReward> = emptyList())
data class TowerConfig(val enabled: Boolean = true, val region: String = "", val partySize: Int = 3,
    val level: Int = 50, val maxWins: Int = 100, val skill: Int = 2, val skillStep: Int = 5,
    val npcClass: String = "cobblemon:standard", val roundTimeoutSeconds: Int = 1800,
    val pool: List<String> = listOf("pikachu", "charizard", "blastoise", "venusaur", "gyarados", "gengar", "snorlax", "dragonite", "arcanine", "lapras", "machamp", "alakazam"),
    val rewards: List<TowerReward> = listOf(TowerReward(3, 5, listOf(TowerTmReward(1))), TowerReward(7, 15, listOf(TowerTmReward(14))), TowerReward(10, 30, listOf(TowerTmReward(39)))))

object TowerSettings {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    var current: TowerConfig? = null
        private set
    fun clear() { current = null }
    fun reload(): Boolean = try {
        val file = ConfigManager.configDir.resolve("battle_tower.json")
        if (!Files.exists(file)) { Files.createDirectories(file.parent); Files.writeString(file, gson.toJson(TowerConfig()) + "\n", StandardOpenOption.CREATE_NEW) }
        require(Files.size(file) <= 1_000_000) { "타워 설정은 최대 1MB입니다." }
        val c = gson.fromJson(Files.readString(file), TowerConfig::class.java)
        require(c.partySize in 1..6 && c.level in 1..100 && c.maxWins in 1..10000)
        require(c.skill in 0..5 && c.skillStep in 1..1000 && c.roundTimeoutSeconds in 60..7200)
        require(c.region.isEmpty() || c.region.matches(Regex("[a-z0-9_./-]{1,64}")))
        require(NPCClasses.getByIdentifier(ResourceLocation.parse(c.npcClass)) != null) { "없는 NPC 클래스입니다." }
        require(c.pool.size in c.partySize..256 && c.pool.distinct().size == c.pool.size) { "랜덤 풀은 파티 크기 이상, 최대 256개이며 중복 문구가 없어야 합니다." }
        c.pool.forEach { text ->
            require(text.length <= 2048)
            val props = PokemonProperties.parse(text)
            require(props.species?.let { PokemonSpecies.getByName(it) } != null) { "없는 포켓몬: $text" }
            val pokemon = PokemonProperties.parse("$text level=${c.level}").create()
            pokemon.level = c.level
            require(pokemon.moveSet.getMoves().isNotEmpty()) { "사용할 기술이 없는 포켓몬: $text" }
        }
        require(c.rewards.size <= 64 && c.rewards.map { it.wins }.distinct().size == c.rewards.size)
        c.rewards.forEach { r ->
            require(r.wins in 1..c.maxWins && r.points in 0..100000 && r.machines.size <= 16)
            require(r.machines.map { it.number }.distinct().size == r.machines.size)
            require(r.machines.all { it.count in 1..999 && TmCatalog.entries.any { tm -> tm.number == it.number } }) { "등록되지 않은 기술머신 보상 또는 잘못된 수량입니다." }
        }
        current = c; true
    } catch (e: Exception) { Wagyumon.LOGGER.error("배틀 타워 설정 오류. 기존 정상 설정 유지", e); false }
}
