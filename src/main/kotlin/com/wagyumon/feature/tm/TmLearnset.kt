package com.wagyumon.feature.tm

import com.cobblemon.mod.common.api.moves.MoveTemplate
import com.cobblemon.mod.common.api.pokemon.moves.Learnset

// Match by move, so renumbering a CD cannot grant another move its eligibility.
private val tutorMachines by lazy {
    val existing = TmCatalog.defaults.filter { it.number < 165 }.map { it.move }.toSet()
    TmCatalog.defaults.filter { it.number in 165..220 }.map { it.move }.toSet() - existing
}
private val naturalMachines = setOf("soak", "disable", "leechseed", "stickyweb")

fun Learnset.machineMoves(): Sequence<MoveTemplate> = sequence {
    yieldAll(tmMoves)
    yieldAll(tutorMoves.asSequence().filter { it.name in tutorMachines })
    yieldAll(eggMoves.asSequence().filter { it.name in naturalMachines })
    yieldAll(levelUpMoves.values.asSequence().flatten().filter { it.name in naturalMachines })
}.distinctBy { it.name }
