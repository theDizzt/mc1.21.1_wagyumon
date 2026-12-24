package com.wagyumon.feature.region

enum class RegionTitleTheme(val label: String, val accent: Int, val pixels: List<Int>, vararg val keys: String) {
    CENTER("포켓몬센터", 0xFF899A, listOf(4,4,31,4,4), "포켓몬센터", "pokemoncenter"),
    WILD("와일드존", 0xFFDC62, listOf(3,6,12,24,16), "wild", "와일드"),
    SNOW("설산", 0xAFE7FF, listOf(21,14,31,14,21), "설산", "눈길", "설원", "snow", "iceberg"),
    VOLCANO("화산", 0xFF9654, listOf(4,6,14,31,14), "화산", "용암", "volcan", "lava"),
    CAVE("동굴", 0xC5A0FF, listOf(4,10,17,10,4), "동굴", "광산", "cave"),
    COAST("해안", 0x52E5DF, listOf(14,17,17,17,14), "바다", "해안", "해변", "항구", "sea", "coast", "beach"),
    FOREST("숲", 0x89E896, listOf(3,15,30,28,16), "숲", "삼림", "forest", "woods"),
    TOWN("마을·도시", 0xC8D0DC, listOf(4,4,31,4,4));

    val id = name.lowercase()

    companion object {
        fun resolve(choice: String, name: String, center: Boolean): RegionTitleTheme {
            entries.find { it.id == choice }?.let { return it }
            if (center) return CENTER
            val key = name.lowercase().replace(" ", "")
            return entries.firstOrNull { theme -> theme.keys.any { it in key } } ?: TOWN
        }
    }
}
