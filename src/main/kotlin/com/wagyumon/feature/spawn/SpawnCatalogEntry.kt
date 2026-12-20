package com.wagyumon.feature.spawn

/** Keep the server slot when filtering a list that can contain several entries for one species. */
data class SpawnCatalogEntry(val index: Int, val id: String, val name: String, val level: String,
                             val area: String, val tier: String, val weight: String) {
    private val keywords = "$name $id".lowercase()
    fun matches(terms: List<String>, habitats: Map<String, String>, tiers: Map<String, String>) =
        terms.all { term ->
            when {
                term.startsWith("#") -> term == "#${index + 1}"
                term in tiers || term in tiers.values -> term == tier || term == tiers[tier]
                term in habitats || term in habitats.values -> term == area || term == habitats[area]
                else -> term in keywords
            }
        }
}
