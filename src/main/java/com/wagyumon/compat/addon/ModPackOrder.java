package com.wagyumon.compat.addon;

import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.packs.repository.Pack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 미구현 포켓몬 보충용 애드온(Complete Cobblemon Collection)의 팩 순서 보정.
 *
 * <p>Fabric 은 모드 팩을 모드 ID 알파벳 순으로 쌓고 뒤에 올수록 우선한다. 그대로 두면 'modccc' 가
 * 'mega_showdown' 보다 위에 올라가, CCC 가 함께 담고 있는 전설·폼 포켓몬 모델/데이터 약 450개가
 * Mega Showdown 것을 덮어써 메가진화·폼 모델이 깨질 수 있다.
 *
 * <p>그래서 CCC 팩을 'fabric' 자리표시 팩 바로 위, 즉 모드 팩 중 맨 아래로 내린다. 이렇게 하면 같은 경로의
 * 파일은 Cobblemon·Mega Showdown 등 다른 모드 것이 이기고, CCC 는 아무도 제공하지 않는 포켓몬
 * (빠모 계열, 지라치, 세레비 등)만 채운다. 이름이 겹치지 않는 CCC 전용 파일(zzz_ccc_* species_additions,
 * 회화 도감 밖 야생 스폰)은 순서로 막을 수 없으므로 wagyumon 의 pack.mcmeta filter 가 숨긴다.
 *
 * <p>같은 이유로, Cobblemon·Mega Showdown 과 같은 경로의 파일을 통째로 바꿔치기하는 사이드 모드도 내린다.
 * 겹치는 경로에서는 사이드 모드 쪽 데이터를 버리고, 사이드 모드에만 있는 파일은 그대로 쓴다.
 * <ul>
 *   <li>Cobblemon Alphas('mr_cobblemon_alphas'): Cobblemon 스폰 파일 336개를 알파 전용으로 바꿔 일반 야생 스폰을
 *       지우고, Mega Showdown 의 species_additions 61개(implemented, hitbox, riding 등)를 알파 폼 정의로 덮는다.</li>
 *   <li>ZA Mega('zamega'): Cobblemon 의 cosmetic_item 배정(27종)을 루카리오 1종으로 덮고, 플라엣테 스폰을 바꾼다.
 *       루카리오 배정은 wagyumon 의 별도 배정 파일로 살려 둔다.</li>
 * </ul>
 */
public final class ModPackOrder {
    private static final Logger LOGGER = LoggerFactory.getLogger("wagyumon/packs");

    /** 맨 아래로 내릴 팩 (= 모드 ID), 뒤에 있을수록 더 아래. 두 CCC 판은 서로 같이 설치되지 않는다. */
    private static final List<String> FILLER_PACKS = List.of("modccc", "modcccwlegends", "mr_cobblemon_alphas", "zamega");
    /** Fabric 모드 팩 묶음의 기준이 되는 자리표시 팩 ID (ModResourcePackCreator.FABRIC). */
    private static final String FABRIC_PLACEHOLDER = "fabric";

    private static volatile boolean applied;
    private static final Set<String> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private ModPackOrder() {}

    public static void apply(List<Pack> enabled) {
        int anchor = indexOf(enabled, FABRIC_PLACEHOLDER);
        if (anchor < 0) return;
        for (String id : FILLER_PACKS) {
            int index = indexOf(enabled, id);
            if (index < 0) continue;
            Pack pack = enabled.remove(index);
            if (index < anchor) anchor--;
            enabled.add(anchor + 1, pack);
            if (LOGGED.add(id)) LOGGER.info("애드온 팩 '{}' 을(를) 모드 팩 중 가장 낮은 우선순위로 옮겼습니다", id);
            applied = true;
        }
    }

    /** 서버/클라이언트 시작 후 호출. 대상 모드가 깔려 있는데 순서 보정이 한 번도 안 됐으면 경고한다. */
    public static void warnIfNotApplied() {
        if (applied) return;
        for (String id : FILLER_PACKS) {
            if (FabricLoader.getInstance().isModLoaded(id)) {
                LOGGER.warn("'{}' 이(가) 설치되어 있지만 팩 순서를 바꾸지 못했습니다 (Fabric API 변경?). "
                        + "Cobblemon·Mega Showdown 데이터가 애드온 것으로 덮어써졌을 수 있습니다.", id);
                return;
            }
        }
    }

    private static int indexOf(List<Pack> packs, String id) {
        for (int i = 0; i < packs.size(); i++) {
            if (packs.get(i).getId().equals(id)) return i;
        }
        return -1;
    }
}
