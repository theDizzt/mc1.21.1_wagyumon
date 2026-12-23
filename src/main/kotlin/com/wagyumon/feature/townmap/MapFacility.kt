package com.wagyumon.feature.townmap

data class MapFacility(val name: String, val x: Int? = null, val z: Int? = null) {
    companion object {
        private val suffix = Regex("""^(.+)@(-?\d+):(-?\d+)$""")
        fun parse(raw: String): MapFacility {
            val match = suffix.matchEntire(raw.trim()) ?: return MapFacility(raw.trim())
            val x = match.groupValues[2].toIntOrNull()
            val z = match.groupValues[3].toIntOrNull()
            if (x == null || z == null || x !in -30000000..30000000 || z !in -30000000..30000000)
                return MapFacility(raw.trim())
            return MapFacility(match.groupValues[1].trim(), x, z)
        }
    }
}
