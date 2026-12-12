package com.wagyumon.client.editor

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents

/**
 * Sound effects for Wagyumon screens (vanilla sounds only, so no resource pack is needed). Played as UI sounds, so they
 * follow the master volume.
 * - open / close: when a Wagyumon screen is opened from the game, or the game is returned to (not between two
 *   Wagyumon screens, such as the dex grid and its detail page, or a picker over an editor)
 * - [select], [page], [tab]: called by screens for moving the cursor, turning a page, switching a tab
 * Dialogue screens are skipped: they have their own pace (typewriter text).
 */
object UiSounds {
    private var wasOpen = false
    private var lastSelect = 0L

    private fun ours(screen: Screen?) = screen != null && screen.javaClass.name.startsWith("com.wagyumon.client.") &&
        screen.javaClass.name.let { !it.endsWith("TrainerTalkScreen") && !it.endsWith("TrainerChoiceScreen") }

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            val open = ours(mc.screen)
            if (open != wasOpen) {
                // A dialogue screen in between (or none) counts as leaving: compare with what is shown now.
                if (open) play(SoundEvents.UI_TOAST_IN, 1.35f, 0.55f)
                else if (mc.screen == null || !mc.screen!!.javaClass.name.startsWith("com.wagyumon.client.")) play(SoundEvents.UI_TOAST_OUT, 1.35f, 0.45f)
                wasOpen = open
            }
        }
    }

    /** Cursor moved to another entry (rate limited, so holding an arrow key does not rattle). */
    fun select() {
        val now = System.currentTimeMillis()
        if (now - lastSelect < 45) return
        lastSelect = now
        play(SoundEvents.NOTE_BLOCK_HAT.value(), 1.9f, 0.22f)
    }

    /** Turned to another page / entry. */
    fun page() = play(SoundEvents.BOOK_PAGE_TURN, 1.1f, 0.8f)

    /** Switched a tab. */
    fun tab() = play(SoundEvents.NOTE_BLOCK_BIT.value(), 1.6f, 0.25f)

    /** Something good (a new record, saved). */
    fun chime() = play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.4f, 0.6f)

    private fun play(sound: SoundEvent, pitch: Float, volume: Float) {
        Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(sound, pitch, volume))
    }
}
