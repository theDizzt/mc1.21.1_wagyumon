package com.wagyumon.client.tm;

import com.cobblemon.mod.common.client.gui.summary.Summary;
import com.cobblemon.mod.common.pokemon.Pokemon;

/** Summary.selectedPokemon is Kotlin-internal to Cobblemon: Kotlin callers in this module cannot see the getter. */
public final class SummaryAccess {
    private SummaryAccess() {}
    public static Pokemon pokemon(Summary summary) { return summary.getSelectedPokemon$common(); }
}
