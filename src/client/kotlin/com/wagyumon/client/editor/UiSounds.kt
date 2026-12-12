package com.wagyumon.client.editor

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents

/**
 * Sound effects for Wagyumon screens: short chiptune blips made for Wagyumon (`assets/wagyumon/sounds/ui/ 의 ogg 파일`,
 * generated square waves), plus a vanilla page turn and chime. Played as UI sounds, so they follow the master volume.
 * - button click: every widget on a Wagyumon screen ([widgetClick], via WidgetClickSoundMixin) — "back" for
 *   close / cancel / exit buttons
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
                if (open) play(OPEN, 1f, 0.5f)
                else if (mc.screen == null || !mc.screen!!.javaClass.name.startsWith("com.wagyumon.client.")) play(CLOSE, 1f, 0.45f)
                wasOpen = open
            }
        }
    }

    /** Cursor moved to another entry (rate limited, so holding an arrow key does not rattle). */
    fun select() {
        val now = System.currentTimeMillis()
        if (now - lastSelect < 45) return
        lastSelect = now
        play(CURSOR, 1f, 0.45f)
    }

    /** Close / cancel / exit buttons by their label. */
    private val BACK_WORDS = listOf("닫기", "취소", "나가기", "뒤로", "✕", "✖", "×", "Cancel", "Close", "Back", "Done")

    /** A widget on a Wagyumon screen was pressed: play our click and return true (skip the vanilla click). */
    fun widgetClick(widget: AbstractWidget): Boolean {
        if (!ours(Minecraft.getInstance().screen)) return false
        val label = widget.message.string
        if (BACK_WORDS.any { label.contains(it) }) play(BACK, 1f, 0.5f) else play(CLICK, 1f, 0.5f)
        return true
    }

    /** Confirm click, for screens that draw their own buttons. */
    fun click() = play(CLICK, 1f, 0.5f)

    private val CLICK = sound("ui.click")
    private val CURSOR = sound("ui.cursor")
    private val BACK = sound("ui.back")
    private val OPEN = sound("ui.open")
    private val CLOSE = sound("ui.close")
    private val TAB = sound("ui.tab")
    // Client-only: the sound manager finds these through assets/wagyumon/sounds.json, no registry entry needed.
    private fun sound(path: String) = SoundEvent.createVariableRangeEvent(com.wagyumon.Wagyumon.id(path))

    /** Turned to another page / entry. */
    fun page() = play(SoundEvents.BOOK_PAGE_TURN, 1.1f, 0.8f)

    /** Switched a tab. */
    fun tab() = play(TAB, 1f, 0.45f)

    /** Something good (a new record, saved). */
    fun chime() = play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.4f, 0.6f)

    private fun play(sound: SoundEvent, pitch: Float, volume: Float) {
        Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(sound, pitch, volume))
    }
}
