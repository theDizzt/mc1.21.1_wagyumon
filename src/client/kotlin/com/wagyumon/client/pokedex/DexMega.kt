package com.wagyumon.client.pokedex

import com.cobblemon.mod.common.pokemon.Species
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import java.nio.file.Files

/** Mega Showdown and its add-ons each register stones under their own namespace. */
internal object DexMega {
    data class Route(val aspect: String, val condition: String) {
        val suffix get() = aspect.removePrefix("mega").replace('_', ' ').uppercase()
    }
    private data class Stone(val id: ResourceLocation, val aspect: String,
                             val required: List<Set<String>>, val blocked: List<Set<String>>)

    private val stones by lazy {
        val result = mutableMapOf<String, MutableList<Stone>>()
        for (mod in FabricLoader.getInstance().allMods) {
            val namespace = mod.metadata.id
            val folder = mod.findPath("data/$namespace/mega_showdown/mega").orElse(null) ?: continue
            runCatching { readStones(folder, namespace, result) }
                .onFailure { Wagyumon.LOGGER.warn("메가스톤 목록 읽기 실패: {}", namespace, it) }
        }
        result
    }

    private fun readStones(folder: java.nio.file.Path, namespace: String, result: MutableMap<String, MutableList<Stone>>) {
        Files.newDirectoryStream(folder, "*.json").use { files ->
            for (file in files) runCatching {
                val json = JsonParser.parseString(Files.readString(file)).asJsonObject
                val apply = json.getAsJsonObject("aspect_conditions").getAsJsonObject("apply")
                val aspect = apply.getAsJsonArray("aspects").map { it.asString }
                    .first { it.startsWith("mega_evolution=") }.substringAfter('=')
                fun groups(key: String) = apply.getAsJsonObject("aspect")?.getAsJsonArray(key)
                    ?.map { group -> group.asJsonArray.map { it.asString }.toSet() }.orEmpty()
                val id = ResourceLocation.fromNamespaceAndPath(namespace, file.fileName.toString().removeSuffix(".json"))
                val stone = Stone(id, aspect, groups("required_aspects"), groups("blacklist_aspects"))
                for (name in json.getAsJsonArray("pokemons")) {
                    result.getOrPut(name.asString.lowercase()) { mutableListOf() }.add(stone)
                }
            }.onFailure { Wagyumon.LOGGER.warn("메가진화 정보 읽기 실패: {}", file, it) }
        }
    }

    fun routes(species: Species, aspects: Set<String>): List<Route> {
        if (aspects.any { it == "mega" || it.startsWith("mega_") || it == "gmax" }) return emptyList()
        val name = species.resourceIdentifier.path
        if (name == "rayquaza" && species.forms.any { "mega" in it.aspects })
            return listOf(Route("mega", "메가진화 · 키스톤 장착 · 화룡점정 습득"))
        return stones[name].orEmpty().sortedBy { it.aspect }.mapNotNull { stone ->
            if (stone.blocked.any { aspects.containsAll(it) } ||
                (stone.required.isNotEmpty() && stone.required.none { aspects.containsAll(it) })) return@mapNotNull null
            val item = BuiltInRegistries.ITEM.getOptional(stone.id).orElse(null) ?: return@mapNotNull null
            Route(stone.aspect, "메가진화 · 키스톤 장착 · ${item.defaultInstance.hoverName.string} 지니기")
        }
    }
}
