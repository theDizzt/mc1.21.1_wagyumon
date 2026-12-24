package com.wagyumon.feature.battle

import java.util.UUID

class GaugeMotion {
    private var target: UUID? = null
    private var maximum = 0
    private var previous = 0f
    private var last = 0L
    private var damage = -10000L
    private var heal = -10000L
    private var critical = -10000L
    private var peak = 0f

    var trail = 0f
        private set
    var sweep = 1f
        private set
    var flash = 0f
        private set

    fun crit(id: UUID, now: Long) {
        if (target == id) critical = now
    }

    fun update(id: UUID?, max: Int, hp: Float, now: Long) {
        if (id == null || target != id || maximum != max || now - last > 1500) {
            target = id
            maximum = max
            damage = -10000
            heal = -10000
            critical = -10000
            peak = hp
        } else if (hp < previous) {
            peak = maxOf(trail, previous)
            damage = now
            heal = -10000
        } else if (hp > previous) {
            peak = hp
            damage = -10000
            heal = now
        }
        val decay = ((now - damage - 160) / 390f).coerceIn(0f, 1f)
        trail = hp + (peak - hp) * (1f - decay * decay)
        sweep = ((now - heal) / 420f).coerceIn(0f, 1f)
        flash = (1f - (now - critical) / 190f).coerceIn(0f, 1f)
        previous = hp
        last = now
    }
}
