package com.wagyumon.client.mixin;

import com.cobblemon.mod.common.client.gui.summary.widgets.screens.stats.StatWidget;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.wagyumon.client.evpoints.EvPointsClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** 요약 화면 노력치 탭에 노력치 포인트 조작부를 얹는다. 자세한 내용은 {@link EvPointsClient}. */
@Mixin(StatWidget.class)
public abstract class StatWidgetEvPointsMixin {
    @Shadow(remap = false) @Final private List<String> statOptions;
    @Shadow(remap = false) public abstract int getStatTabIndex();
    @Shadow(remap = false) public abstract Pokemon getPokemon();

    @Unique
    private boolean wagyumon$evTab() {
        int index = getStatTabIndex();
        return index >= 0 && index < statOptions.size() && "evs".equals(statOptions.get(index));
    }

    @Inject(method = "renderWidget", at = @At("RETURN"))
    private void wagyumon$renderEvPoints(GuiGraphics graphics, int mouseX, int mouseY, float delta, CallbackInfo callback) {
        if (!wagyumon$evTab()) return;
        AbstractWidget widget = (AbstractWidget) (Object) this;
        EvPointsClient.INSTANCE.render(graphics, getPokemon(), widget.getX(), widget.getY(), mouseX, mouseY);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void wagyumon$clickEvPoints(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> callback) {
        if (!wagyumon$evTab()) return;
        AbstractWidget widget = (AbstractWidget) (Object) this;
        if (EvPointsClient.INSTANCE.click(getPokemon(), widget.getX(), widget.getY(), mouseX, mouseY, button)) callback.setReturnValue(true);
    }
}
