package com.wagyumon.client.music;

import com.cobblemon.mod.common.client.CobblemonClient;
import com.cobblemon.mod.common.client.sound.BattleMusicController;
import com.cobblemon.mod.common.client.sound.instances.BattleMusicInstance;
import com.cobblemon.mod.common.util.SoundExtensionsKt;
import net.minecraft.client.Minecraft;

import java.util.UUID;

/** Replaces only Cobblemon's own music instance, undoing its category pause when taking over. */
public final class BattleMusicBridge {
    private static BattleMusicInstance replaced;
    private static UUID owner;

    private BattleMusicBridge() {}

    public static boolean isWildParticipant() {
        var battle = CobblemonClient.INSTANCE.getBattle();
        return battle != null && !battle.getSpectating() && battle.isPvW();
    }

    public static void update(Minecraft client, boolean ownBattleMusic) {
        var controller = BattleMusicController.INSTANCE;
        var nativeMusic = controller.getMusic();
        var battle = CobblemonClient.INSTANCE.getBattle();
        if (ownBattleMusic) {
            if (nativeMusic != replaced && client.getSoundManager().isActive(nativeMusic)) {
                replaced = nativeMusic;
                owner = battle == null ? null : battle.getBattleId();
                client.getSoundManager().stop(nativeMusic);
                // initializeMusic pauses MUSIC/RECORDS/AMBIENT; stopping alone leaves them paused.
                for (var category : controller.getFilteredCategories()) {
                    SoundExtensionsKt.resumeSounds(client.getSoundManager(), null, category);
                }
            }
        } else {
            // Failed/missing custom audio falls back to the same still-running battle's theme.
            if (replaced != null && battle != null && battle.getBattleId().equals(owner)
                    && replaced == nativeMusic && !nativeMusic.isFading() && !nativeMusic.isStopped()) {
                controller.initializeMusic(nativeMusic);
            }
            clear();
        }
    }

    public static void clear() { replaced = null; owner = null; }
}
