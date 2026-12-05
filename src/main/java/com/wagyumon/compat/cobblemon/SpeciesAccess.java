package com.wagyumon.compat.cobblemon;

import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.pokemon.SpeciesAdditions;
import com.cobblemon.mod.common.pokemon.Species;

/**
 * Cobblemon 이 Kotlin internal 로 막아 둔 Species 설정자 호출용.
 * internal 멤버는 바이트코드에서는 public (이름 뒤에 $common) 이라 Java 에서는 부를 수 있다.
 */
public final class SpeciesAccess {
    private SpeciesAccess() {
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
