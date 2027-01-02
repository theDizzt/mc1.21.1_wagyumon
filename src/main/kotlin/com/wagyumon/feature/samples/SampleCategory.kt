package com.wagyumon.feature.samples

object SampleCategory {
    private val dex = Regex("[a-z]?[0-9]{1,4}")

    fun searchId(id: String): String {
        val number = id.removeSuffix("_ai")
        if (number == id || !dex.matches(number)) return id
        return if (number.first().isDigit()) "ai_a${number.padStart(3, '0')}" else "ai_$number"
    }

    fun key(id: String): String {
        val prefix = id.substringBefore('_')
        if ('_' !in id) return "normal"
        // Existing parties reference IDs such as 003_ai and 003_1 directly.
        if (dex.matches(prefix)) return if (id.substringAfter('_') == "ai") "ai" else "normal"
        return prefix
    }

    fun label(key: String) = when (key) {
        "" -> "전체"
        "normal" -> "일반"
        else -> key.uppercase()
    }
}
