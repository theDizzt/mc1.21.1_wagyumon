package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.runner.graal.GraalShowdownService;
import com.wagyumon.feature.weather.RegionWeatherModule;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GraalShowdownService.class, remap = false)
public abstract class RegionalBattleWeatherMixin {
    @Inject(method = "startBattle", at = @At("RETURN"))
    private void wagyumon$weather(PokemonBattle battle, String[] messages, CallbackInfo ci) {
        String weather = RegionWeatherModule.INSTANCE.takeWeather(battle);
        if (weather == null) return;
        try {
            var engine = (GraalShowdownService) (Object) this;
            engine.getContext().eval("js", """
                (id, weather) => {
                    const b = battleMap.get(id)?.battle;
                    if (!b || b.ended || b.field.weather) return;
                    const source = b.sides[0]?.active[0];
                    if (source && b.field.setWeather(weather, source)) {
                        b.field.weatherState.duration = 5;
                        b.sendUpdates();
                    }
                }
                """).execute(battle.getBattleId().toString(), weather);
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger("wagyumon").warn("Regional battle weather failed", ex);
        }
    }
}
