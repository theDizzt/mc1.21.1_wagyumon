package com.wagyumon.feature.spawn

import com.wagyumon.feature.spawn.DexHabitats.Entry

/** 한 번에 받은 목록의 순서를 보존한다. 지도에서 첫 서식지로 이동할 때도 이 순서를 쓴다. */
class DexHabitatIndex(entries: List<Entry>) {
    private val regions = entries.groupBy { it.species }.mapValues { (_, rows) -> rows.groupBy { it.regionId } }
    val byRegion = entries.groupBy { it.regionId }.mapValues { (_, rows) -> rows.distinct() }
    val speciesByRegion = byRegion.mapValues { (_, rows) -> rows.mapTo(linkedSetOf()) { it.species } }
    val bossRegions = entries.asSequence().filter { it.bucket.substringBefore(':') == "boss" }
        .map { it.regionId }.toSet()

    fun regionsFor(species: String): Map<String, List<Entry>> = regions[species].orEmpty()
}
