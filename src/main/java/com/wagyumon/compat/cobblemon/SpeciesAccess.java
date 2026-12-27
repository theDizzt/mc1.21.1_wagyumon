package com.wagyumon.compat.cobblemon;

import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.pokemon.SpeciesAdditions;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobblemon.mod.common.pokemon.FormData;
import com.cobblemon.mod.common.api.pokemon.moves.Learnset;
import com.cobblemon.mod.common.api.moves.MoveTemplate;
import java.util.ArrayList;
import java.util.List;

/**
 * Cobblemon 이 Kotlin internal 로 막아 둔 Species 설정자 호출용.
 * internal 멤버는 바이트코드에서는 public (이름 뒤에 $common) 이라 Java 에서는 부를 수 있다.
 */
public final class SpeciesAccess {
    private SpeciesAccess() {
    }

    public static void refreshShowdownSpecies() {
        var entries = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.INSTANCE.allShowdownSpecies$common();
        com.cobblemon.mod.common.Cobblemon.INSTANCE.getShowdownThread().queue(service -> {
            service.resetRegistryData("species");
            service.sendRegistryData(entries, "species");
            service.indicateSpeciesInitialized();
            return kotlin.Unit.INSTANCE;
        });
    }

    // During afterAdditions, FormData's inherited getters cannot yet resolve its species.
    public static void setFormStats(Species species, FormData form, List<? extends com.cobblemon.mod.common.api.pokemon.stats.Stat> keys, List<Integer> values) {
        var own = form.get_baseStats$common();
        var stats = new java.util.LinkedHashMap<>(own != null ? own : species.getBaseStats());
        for (int i = 0; i < keys.size(); i++) stats.put(keys.get(i), values.get(i));
        form.set_baseStats$common(stats);
    }

    // A form can inherit its parent's learnset. Never edit that shared instance in place.
    public static Learnset copyMoves(Learnset source) {
        Learnset copy = new Learnset();
        source.getLevelUpMoves().forEach((level, moves) ->
            copy.getLevelUpMoves().put(level, new ArrayList<>(moves)));
        copy.getTmMoves().addAll(source.getTmMoves());
        copy.getEggMoves().addAll(source.getEggMoves());
        copy.getTutorMoves().addAll(source.getTutorMoves());
        copy.getLegacyMoves().addAll(source.getLegacyMoves());
        copy.getSpecialMoves().addAll(source.getSpecialMoves());
        copy.getFormChangeMoves().addAll(source.getFormChangeMoves());
        copy.getEvolutionMoves().addAll(source.getEvolutionMoves());
        return copy;
    }

    public static void addRecallMove(Learnset moves, MoveTemplate move) {
        if (!moves.getLevelUpMovesUpTo(1).contains(move)) {
            moves.getLevelUpMoves().computeIfAbsent(1, level -> new ArrayList<>()).add(move);
        }
    }

    public static void setTypes(Species species, ElementalType primary, ElementalType secondary) {
        species.setPrimaryType$common(primary);
        species.setSecondaryType$common(secondary);
    }

    /**
     * species_additions 를 모두 적용한 직후 (종 초기화·Showdown 전송보다 먼저) [action] 을 실행한다.
     * Cobblemon 자신의 처리는 NORMAL 우선순위라 HIGHEST 로 구독하면 먼저 불린다.
     */
    public static void afterAdditions(Runnable action) {
        SpeciesAdditions.INSTANCE.getObservable().subscribe(Priority.HIGHEST, additions -> {
            action.run();
            return kotlin.Unit.INSTANCE;
        });
    }
}
