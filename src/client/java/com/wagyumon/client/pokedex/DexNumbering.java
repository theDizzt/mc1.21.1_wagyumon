package com.wagyumon.client.pokedex;

import com.cobblemon.mod.common.api.pokedex.Dexes;
import com.cobblemon.mod.common.api.pokedex.def.PokedexDef;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI;
import com.cobblemon.mod.common.pokemon.Species;
import com.wagyumon.client.mixin.PokedexGUIAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 화면에 표시하는 포켓몬 번호.
 *
 * - 도감에서 전국 도감을 보고 있을 때만 전국도감 번호.
 * - 도감에서 회화지방 A/B 를 보고 있으면 그 도감 안의 순번.
 * - 그 밖의 모든 곳(요약 화면, 스타팅 선택 등)은 회화 도감 순번: 회화지방 A 에 있으면 A 순번,
 *   없고 B 에 있으면 B 순번. 어느 회화 도감에도 없으면 전국도감 번호.
 */
public final class DexNumbering {
    private static final ResourceLocation HOEHWA_A = ResourceLocation.fromNamespaceAndPath("wagyumon", "hoehwa_a");
    private static final ResourceLocation HOEHWA_B = ResourceLocation.fromNamespaceAndPath("wagyumon", "hoehwa_b");

    /** 도감 정의 객체 → (종 ID → 순번). 리로드/재접속으로 정의 객체가 바뀌면 새로 계산된다. */
    private static final Map<PokedexDef, Map<ResourceLocation, Integer>> cache = new IdentityHashMap<>();

    private DexNumbering() {}

    public static int number(Species species) {
        ResourceLocation id = species.getResourceIdentifier();
        if (Minecraft.getInstance().screen instanceof PokedexGUI gui) {
            ResourceLocation region = selectedRegion((PokedexGUIAccessor) (Object) gui);
            if (region != null && !region.getNamespace().equals("wagyumon")) return species.getNationalPokedexNumber();
            Integer inSelected = region == null ? null : numberIn(region, id);
            if (inSelected != null) return inSelected;
        }
        Integer a = numberIn(HOEHWA_A, id);
        if (a != null) return a;
        Integer b = numberIn(HOEHWA_B, id);
        return b != null ? b : species.getNationalPokedexNumber();
    }

    private static ResourceLocation selectedRegion(PokedexGUIAccessor gui) {
        List<ResourceLocation> regions = gui.wagyumon$getAvailableRegions();
        int index = gui.wagyumon$getSelectedRegionIndex();
        return index >= 0 && index < regions.size() ? regions.get(index) : null;
    }

    private static Integer numberIn(ResourceLocation dexId, ResourceLocation speciesId) {
        PokedexDef def = Dexes.INSTANCE.getDexEntryMap().get(dexId);
        if (def == null) return null;
        if (cache.size() > 16) cache.clear();
        return cache.computeIfAbsent(def, d -> {
            Map<ResourceLocation, Integer> map = new HashMap<>();
            List<PokedexEntry> entries = d.getEntries();
            for (int i = 0; i < entries.size(); i++) map.putIfAbsent(entries.get(i).getSpeciesId(), i + 1);
            return map;
        }).get(speciesId);
    }
}
