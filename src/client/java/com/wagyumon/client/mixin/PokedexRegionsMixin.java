package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.api.pokedex.Dexes;
import com.cobblemon.mod.common.api.pokedex.def.PokedexDef;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI;
import com.cobblemon.mod.common.client.gui.pokedex.widgets.PokemonNameWidget;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Cobblemon 도감의 지역 전환(▲▼) 목록을 전국 도감 + Wagyumon 지역 도감(회화지방 A/B)으로 제한한다.
 *
 * - Cobblemon 기본 지역 도감(관동, 성도 …)은 전국 도감이 합쳐서 쓰므로 데이터는 그대로 두고 목록에서만 숨긴다.
 * - 아직 포켓몬이 하나도 없는 Wagyumon 도감은 화면 오류를 막기 위해 숨긴다.
 * - 남는 도감이 없으면 원래 목록을 유지한다.
 */
@Mixin(PokedexGUI.class)
public abstract class PokedexRegionsMixin {
    @Unique private static final ResourceLocation NATIONAL = ResourceLocation.fromNamespaceAndPath("cobblemon", "national");

    @Shadow(remap = false) private List<ResourceLocation> availableRegions;

    @Inject(method = "init", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/client/gui/pokedex/PokedexGUI;updatePokemonCounts()V",
            remap = false, ordinal = 0))
    private void wagyumon$filterRegions(CallbackInfo callback) {
        // 회화지방 A → 회화지방 B → 전국 도감. 처음 열면 첫 번째(회화지방 A)가 선택된다.
        List<ResourceLocation> filtered = new ArrayList<>(availableRegions.stream().filter(id -> {
            if (id.getNamespace().equals("wagyumon")) {
                PokedexDef def = Dexes.INSTANCE.getDexEntryMap().get(id);
                return def != null && !def.getEntries().isEmpty();
            }
            return id.equals(NATIONAL);
        }).toList());
        filtered.sort(Comparator.comparing((ResourceLocation id) -> id.equals(NATIONAL)));
        if (!filtered.isEmpty()) availableRegions = filtered;
    }

    @Shadow(remap = false) private PokedexEntry selectedEntry;
    @Shadow(remap = false) private PokemonNameWidget pokemonNameWidget;

    /** 지역을 바꾸면 선택된 포켓몬은 그대로일 수 있으므로, 헤더 번호(지역 순번/전국 번호)를 다시 계산한다. */
    @Inject(method = "updatePokedexRegion", at = @At("TAIL"), remap = false)
    private void wagyumon$refreshHeaderNumber(boolean up, CallbackInfo callback) {
        if (selectedEntry != null && pokemonNameWidget != null) pokemonNameWidget.update(selectedEntry);
    }
}
