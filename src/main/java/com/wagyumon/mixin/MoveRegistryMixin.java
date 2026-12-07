package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.moves.Moves;
import com.cobblemon.mod.common.battles.runner.ShowdownService;
import com.google.gson.JsonArray;
import com.wagyumon.feature.moves.MoveOverrides;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Apply after datapack scripts, before Cobblemon builds and synchronizes MoveTemplates. */
@Mixin(value = Moves.class, remap = false)
public abstract class MoveRegistryMixin {
    @Redirect(method = "reload", at = @At(value = "INVOKE", target = "Lcom/cobblemon/mod/common/battles/runner/ShowdownService;getRegistryData(Ljava/lang/String;)Lcom/google/gson/JsonArray;"))
    private JsonArray wagyumon$moveSpecs(ShowdownService service, String type) {
        return MoveOverrides.reloadMoves(service, type);
    }
}
