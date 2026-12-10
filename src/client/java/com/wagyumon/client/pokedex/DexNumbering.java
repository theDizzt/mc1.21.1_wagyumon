package com.wagyumon.client.pokedex;

import com.cobblemon.mod.common.api.pokedex.Dexes;
import com.cobblemon.mod.common.api.pokedex.def.PokedexDef;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI;
import com.cobblemon.mod.common.pokemon.Species;
import com.wagyumon.client.mixin.PokedexGUIAccessor;
import com.wagyumon.feature.species.HoehwaDex;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 화면에 표시하는 포켓몬 번호.
 *
 * - 도감에서 전국 도감을 보고 있을 때만 전국도감 번호.
 * - 도감에서 회화 본토·비경 도감을 보고 있으면 그 도감 안의 순번.
 * - 그 밖의 모든 곳(요약 화면, 스타팅 선택 등)은 회화 도감 순번: 본토 도감에 있으면 본토 순번,
 *   없고 비경 도감에 있으면 비경 순번. 어느 회화 도감에도 없으면 전국도감 번호.
 * - 번호는 3자리로 채우고 앞에 도감 마크(⟁ 본토 / ❖ 비경)를 붙이며(도감 그리드 칸 번호 제외), 도감 화면에서는 부록 도감(B) 순번을 노란색으로 그린다.
 */
public final class DexNumbering {
    private static final ResourceLocation HOEHWA_A = ResourceLocation.fromNamespaceAndPath("wagyumon", "hoehwa_a");
    private static final ResourceLocation HOEHWA_B = ResourceLocation.fromNamespaceAndPath("wagyumon", "hoehwa_b");

    /** 도감 정의 객체 → (종 ID → 순번). 리로드/재접속으로 정의 객체가 바뀌면 새로 계산된다. */
    private static final Map<PokedexDef, Map<ResourceLocation, Integer>> cache = new IdentityHashMap<>();

    private DexNumbering() {}

    /** 표시 번호 자리수. 회화 도감은 400 칸이 넘지 않으므로 3자리. */
    public static final int DIGITS = 3;
    /** 부록 도감(회화지방 B) 번호 색. 본 도감과 전국 번호는 흰색. */
    public static final int APPENDIX_COLOR = 0xFFE14D;

    /** 화면에 보이는 번호, 그 번호가 부록 도감(B) 순번인지, 번호 앞 도감 마크(⟁ 본토 / ❖ 비경 / 전국 번호면 ""). */
    public record Shown(int number, boolean appendix, String mark) {}

    public static int number(Species species) {
        return shown(species).number();
    }

    public static Shown shown(Species species) {
        ResourceLocation id = species.getResourceIdentifier();
        if (Minecraft.getInstance().screen instanceof PokedexGUI gui) {
            ResourceLocation region = selectedRegion((PokedexGUIAccessor) (Object) gui);
            if (region != null && !region.getNamespace().equals("wagyumon")) return new Shown(species.getNationalPokedexNumber(), false, "");
            Integer inSelected = region == null ? null : numberIn(region, id);
            if (inSelected != null) return new Shown(inSelected, HOEHWA_B.equals(region), HoehwaDex.INSTANCE.mark(region));
        }
        Integer a = numberIn(HOEHWA_A, id);
        if (a != null) return new Shown(a, false, HoehwaDex.MARK_A);
        Integer b = numberIn(HOEHWA_B, id);
        return b != null ? new Shown(b, true, HoehwaDex.MARK_B) : new Shown(species.getNationalPokedexNumber(), false, "");
    }

    /** 3자리로 채운 번호 (999 를 넘으면 그대로). */
    public static String pad(int number) {
        String s = String.valueOf(number);
        return s.length() >= DIGITS ? s : "0".repeat(DIGITS - s.length()) + s;
    }

    /** 번호 앞에 붙일 도감 마크 (⟁ 본토 / ❖ 비경 / 전국 번호면 ""). */
    public static String mark(Species species) {
        return shown(species).mark();
    }

    /** 도감 화면용 번호 텍스트: 3자리, 부록 도감이면 노란색. [withMark] 면 앞에 도감 마크 (그리드 칸 번호는 마크 없음). */
    public static MutableComponent label(Species species, boolean withMark) {
        Shown shown = shown(species);
        return Component.literal((withMark ? shown.mark() : "") + pad(shown.number()))
                .withStyle(style -> style.withColor(shown.appendix() ? APPENDIX_COLOR : 0xFFFFFF));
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
