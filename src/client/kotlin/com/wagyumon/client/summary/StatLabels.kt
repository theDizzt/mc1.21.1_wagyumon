package com.wagyumon.client.summary

/**
 * 요약 화면 능력치 그래프 라벨 배치 (StatWidgetLabelsMixin, EvPointsClient 공용).
 *
 * Cobblemon 은 라벨을 0.5배·그림자 없이 꼭짓점(vy) 바로 아래에 그리고, 값 줄을 5.5 아래에 둔다.
 * 여기서는 0.75배로 키우고 줄 간격을 넓히는 대신 묶음을 위로 올려 그래프·탭 막대와 겹치지 않게 한다.
 * 노력치 탭은 그 아래에 P 줄이 하나 더 붙으므로 맨 아래 능력치를 더 올린다.
 */
object StatLabels {
    const val SCALE = 0.75f
    /** 줄 간격 (글자 높이 9 × 0.75 + 여백). */
    const val ROW = 7.5
    /** Cobblemon 의 값 줄 간격. */
    const val COBBLEMON_ROW = 5.5
    const val WIDGET_WIDTH = 134

    /** 꼭짓점 기준 묶음 이동량. */
    fun shift(vy: Double, ev: Boolean): Double = when {
        vy >= 110 -> if (ev) -10.5 else -4.0
        else -> -2.5
    }

    /** 위젯 기준 row 번째 줄의 위쪽 y (0 라벨, 1 값, 2 노력치 P 줄). */
    fun rowY(vy: Double, ev: Boolean, row: Int): Double = vy + shift(vy, ev) + row * ROW

    /** 가운데 정렬 글자가 위젯 밖으로 넘치지 않게 고친 중심 x (위젯 기준). */
    fun clampCenter(cx: Double, width: Double): Double {
        val half = width / 2
        return if (1 + half > WIDGET_WIDTH - 1 - half) cx else cx.coerceIn(1 + half, WIDGET_WIDTH - 1 - half)
    }
}
