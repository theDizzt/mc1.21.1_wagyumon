package com.wagyumon.feature.station

/** Declaration order is the display order on interchange signs and the town map. */
enum class StationLine(val prefix: String, val title: String, val english: String, val hex: String) {
    MORAN("O", "모란선", "Moran Line", "#FF9200"),
    AIRPORT("A", "공항선", "Airport Line", "#2E9721"),
    LOOP("G", "순환선", "Circle Line", "#FEBD1A"),
    BAEKDAN("B", "백단선", "Baekdan Line", "#00AEDD"),
    HOEHWA("H", "회화선", "Hoehwa Line", "#A374DB");

    val label get() = "${ordinal + 1} · $title ($prefix)"

    companion object {
        fun find(number: String, line: String): StationLine? {
            val prefix = number.trim().takeWhile { it.isLetter() }
            return entries.find { it.prefix.equals(prefix, true) }
                ?: entries.find { it.title == line.trim() || it.prefix.equals(line.trim(), true) }
        }
        fun order(number: String, line: String) = find(number, line)?.ordinal ?: entries.size
    }
}
