package com.wagyumon.mixin;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.runner.graal.GraalShowdownService;
import com.wagyumon.feature.weather.RegionWeatherModule;
import com.wagyumon.feature.weather.BattleWeatherSync;
import java.util.UUID;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GraalShowdownService.class, remap = false)
public abstract class RegionalBattleWeatherMixin {
    @Inject(method = "startBattle", at = @At("RETURN"))
    private void wagyumon$weather(PokemonBattle battle, String[] messages, CallbackInfo ci) {
        String weather = RegionWeatherModule.INSTANCE.takeWeather(battle);
        if (weather == null) {
            wagyumon$publishWeather(battle.getBattleId());
            return;
        }
        try {
            var engine = (GraalShowdownService) (Object) this;
            engine.getContext().eval("js", """
                (id, weather) => {
                    const b = battleMap.get(id)?.battle;
                    if (!b || b.ended || b.field.weather) return;
                    const volcanic = weather === "wagyuheat" || weather === "wagyuash";
                    if (volcanic) {
                        // Cache only stateless definitions. Showdown owns the per-battle field,
                        // suppression (Air Lock / Cloud Nine), replacements and damage events.
                        const conditions = b.dex.conditions;
                        const Condition = conditions.get("sandstorm").constructor;
                        const common = {
                            effectType: "Weather",
                            onFieldStart() { this.add("-weather", this.field.weather); },
                            onFieldEnd() { this.add("-weather", "none"); }
                        };
                        if (!conditions.conditionCache.get("wagyuheat")?.exists) {
                            conditions.conditionCache.set("wagyuheat", new Condition({
                                ...common, name: "wagyuheat",
                                onBasePower(power, attacker, defender, move) {
                                    if (this.field.isWeather("wagyuheat") &&
                                        (move.type === "Water" || move.type === "Ice")) {
                                        return this.chainModify(0.5);
                                    }
                                }
                            }));
                        }
                        if (!conditions.conditionCache.get("wagyuash")?.exists) {
                            conditions.conditionCache.set("wagyuash", new Condition({
                                ...common, name: "wagyuash",
                                onFieldResidualOrder: 1,
                                onFieldResidual() {
                                    if (!this.field.isWeather("wagyuash")) return;
                                    this.add("-weather", "wagyuash", "[upkeep]");
                                    this.eachEvent("Weather");
                                },
                                onWeather(target) {
                                    this.damage(target.baseMaxhp / 16);
                                }
                            }));
                        }
                    }
                    function applyWeather(battle) {
                        const source = battle.sides[0]?.active[0];
                        if (battle.ended || battle.field.weather || !source) return;
                        if (battle.field.setWeather(weather, source) && !volcanic) {
                            battle.field.weatherState.duration = 5;
                        }
                    }
                    if (volcanic && !b.sides[0]?.active[0]) {
                        // Team preview delays the leads. Wait for entry abilities before setting the field.
                        const next = b.nextTurn;
                        b.nextTurn = function(...args) {
                            this.nextTurn = next;
                            applyWeather(this);
                            return next.apply(this, args);
                        };
                    } else {
                        applyWeather(b);
                        b.sendUpdates();
                    }
                }
                """).execute(battle.getBattleId().toString(), weather);
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger("wagyumon").warn("Regional battle weather failed", ex);
        }
        wagyumon$publishWeather(battle.getBattleId());
    }

    @Inject(method = "send", at = @At("RETURN"))
    private void wagyumon$afterAction(UUID id, String[] messages, CallbackInfo ci) {
        wagyumon$publishWeather(id);
    }

    @Inject(method = "endBattle", at = @At("HEAD"))
    private void wagyumon$endWeather(PokemonBattle battle, CallbackInfo ci) {
        BattleWeatherSync.end(battle.getBattleId());
    }

    @Unique
    private void wagyumon$publishWeather(UUID id) {
        try {
            var engine = (GraalShowdownService) (Object) this;
            var result = engine.getContext().eval("js", """
                id => {
                    const b = battleMap.get(id)?.battle;
                    if (!b || b.ended || !b.field.weather) return "";
                    return (b.field.suppressingWeather() ? "!" : "") + b.field.weather;
                }
                """).execute(id.toString()).asString();
            boolean suppressed = result.startsWith("!");
            BattleWeatherSync.update(id, suppressed ? result.substring(1) : result, suppressed);
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger("wagyumon").warn("Battle weather HUD sync failed", ex);
        }
    }
}
