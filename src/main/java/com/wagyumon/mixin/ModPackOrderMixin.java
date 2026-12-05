package com.wagyumon.mixin;

import com.wagyumon.compat.addon.ModPackOrder;
import java.util.List;
import java.util.Map;
import net.minecraft.server.packs.repository.Pack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric 이 모드 리소스/데이터 팩 순서를 정한 직후에 끼어들어 보충용 애드온 팩을 맨 아래로 내린다.
 * 자세한 이유는 {@link ModPackOrder}.
 *
 * <p>대상이 Fabric API 내부 클래스라 버전이 바뀌면 메서드가 없어질 수 있다. 그때 게임이 죽지 않도록
 * require = 0 으로 두고, 적용 여부는 {@link ModPackOrder#warnIfNotApplied()} 가 로그로 알린다.
 */
@Mixin(targets = "net.fabricmc.fabric.impl.resource.loader.ModResourcePackUtil", remap = false)
public abstract class ModPackOrderMixin {
    @Inject(method = "refreshAutoEnabledPacks", at = @At("RETURN"), require = 0)
    private static void wagyumon$lowerFillerPacks(List<Pack> enabledProfiles, Map<String, Pack> allProfiles, CallbackInfo ci) {
        ModPackOrder.apply(enabledProfiles);
    }
}
