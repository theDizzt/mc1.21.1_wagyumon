package com.wagyumon.client.editor

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.util.Mth
import java.util.WeakHashMap

/**
 * Opening animation for every Wagyumon screen (dex, quest log, editors, shop…): the first time a screen instance is
 * drawn it grows from 92% with a slight rise (ease-out-back), and the dialogue window slides up from below.
 * Returning to a screen that was already shown (closing a picker, a confirm dialog) does not animate again, and
 * rebuilding widgets keeps the same instance. Vanilla and other mods' screens are untouched.
 */
object ScreenOpenAnimation {
    private const val POP_MS = 190.0
    private const val SLIDE_MS = 220.0
    /** Screen → time it was first drawn (identity keys; dropped with the screen). */
    private val opened = WeakHashMap<Screen, Long>()

    private fun eligible(screen: Screen) = screen.javaClass.name.startsWith("com.wagyumon.client.")

    fun render(screen: Screen, g: GuiGraphics, draw: Runnable) {
        if (!eligible(screen)) { draw.run(); return }
        val now = System.currentTimeMillis()
        val start = opened.getOrPut(screen) { now }
        val slide = screen is com.wagyumon.client.trainer.TrainerTalkScreen
        val t = ((now - start) / if (slide) SLIDE_MS else POP_MS).coerceIn(0.0, 1.0).toFloat()
        if (t >= 1f) { draw.run(); return }
        val pose = g.pose()
        pose.pushPose()
        try {
            if (slide) {
                // Dialogue box: rises from below the screen edge.
                val e = easeOutCubic(t)
                pose.translate(0f, (1f - e) * 40f, 0f)
            } else {
                val e = easeOutBack(t)
                val scale = Mth.lerp(e, 0.92f, 1f)
                val cx = screen.width / 2f
                val cy = screen.height / 2f
                pose.translate(cx, cy + (1f - easeOutCubic(t)) * 6f, 0f)
                pose.scale(scale, scale, 1f)
                pose.translate(-cx, -cy, 0f)
            }
            draw.run()
        } finally {
            pose.popPose()
        }
    }

    private fun easeOutCubic(t: Float): Float { val u = 1f - t; return 1f - u * u * u }
    /** Slight overshoot (≈2%) so the panel "pops" open. */
    private fun easeOutBack(t: Float): Float {
        val c1 = 1.2f; val c3 = c1 + 1f
        val u = t - 1f
        return 1f + c3 * u * u * u + c1 * u * u
    }
}
