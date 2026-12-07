package com.wagyumon.feature.badges

import com.google.gson.GsonBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files

data class BadgeDefinition(val id: String = "", val name: String = "", val description: String = "",
    val icon: String = "minecraft:gold_nugget", val color: String = "#EAC35E", val trainers: List<String> = emptyList())
data class BadgeConfig(val badges: List<BadgeDefinition> = emptyList())

object BadgeCatalog {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    val file get() = ConfigManager.configDir.resolve("badges.json")
    var entries: List<BadgeDefinition> = emptyList()
        private set
    fun clear() { entries = emptyList() }
    fun forTrainer(id: String) = entries.filter { id in it.trainers }
    fun name(id: String) = entries.firstOrNull { it.id == id }?.name ?: id
    fun reload(): Boolean = try {
        if (!Files.exists(file)) {
            Files.createDirectories(file.parent)
            val names = listOf("첫 번째", "두 번째", "세 번째", "네 번째", "다섯 번째", "여섯 번째", "일곱 번째", "여덟 번째")
            val colors = listOf("#A5A9B3", "#59B9F2", "#F1D75E", "#6FC47C", "#D887BD", "#F29D50", "#91DDE7", "#B292E6")
            val icons = listOf("flint", "prismarine_shard", "glowstone_dust", "oak_sapling", "amethyst_shard", "blaze_powder", "snowball", "ender_pearl")
            val defaults = BadgeConfig(names.mapIndexed { i, name -> BadgeDefinition("gym_0${i + 1}", "$name 배지",
                "지정된 트레이너를 이기면 획득합니다.", "minecraft:${icons[i]}", colors[i]) })
            Files.writeString(file, gson.toJson(defaults) + "\n", java.nio.file.StandardOpenOption.CREATE_NEW)
        }
        require(Files.size(file) <= 1_000_000) { "배지 설정은 최대 1MB입니다." }
        val config = gson.fromJson(Files.readString(file), BadgeConfig::class.java)
        require(config.badges.size <= 256 && config.badges.map { it.id }.distinct().size == config.badges.size) { "배지는 최대 256개이며 ID가 중복되면 안 됩니다." }
        fun validText(s: String, max: Int) = s.length <= max && s.none { it.isISOControl() || it == '§' }
        config.badges.forEach { b ->
            require(b.id.matches(Regex("[a-z0-9_-]{1,48}"))) { "잘못된 배지 ID: ${b.id}" }
            require(b.name.isNotBlank() && validText(b.name, 64) && validText(b.description, 256)) { "배지 이름/설명이 올바르지 않습니다: ${b.id}" }
            require(b.color.matches(Regex("#[a-fA-F0-9]{6}"))) { "배지 색상은 #RRGGBB입니다: ${b.id}" }
            val icon = ResourceLocation.tryParse(b.icon)
            require(b.icon.length <= 128 && icon != null && BuiltInRegistries.ITEM.containsKey(icon) &&
                BuiltInRegistries.ITEM.get(icon) != net.minecraft.world.item.Items.AIR) { "없는 배지 아이콘 아이템: ${b.icon}" }
            require(b.trainers.size <= 32 && b.trainers.distinct().size == b.trainers.size && b.trainers.all { it.matches(Regex("[a-z0-9_-]{1,48}")) }) { "배지 지급 트레이너 ID를 확인하세요: ${b.id}" }
        }
        entries = config.badges.toList()
        true
    } catch (e: Exception) {
        Wagyumon.LOGGER.error("배지 설정을 읽지 못했습니다. 기존 정상 설정을 유지합니다: {}", file, e)
        false
    }
}
