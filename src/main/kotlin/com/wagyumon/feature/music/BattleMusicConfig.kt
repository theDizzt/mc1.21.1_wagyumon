package com.wagyumon.feature.music

/** Track ids reference the same shared catalog as regions. Empty ids preserve Cobblemon behavior. */
data class BattleMusicConfig(
    val wild: String = "",
    val victory: String = "",
    val victoryOnCapture: Boolean = false,
) {
    fun validate(trackIds: Set<String>) {
        require(wild.isEmpty() || wild in trackIds) { "Unknown wild battle music: $wild" }
        require(victory.isEmpty() || victory in trackIds) { "Unknown victory music: $victory" }
    }
}
