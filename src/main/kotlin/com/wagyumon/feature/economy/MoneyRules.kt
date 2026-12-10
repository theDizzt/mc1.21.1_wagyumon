package com.wagyumon.feature.economy

/** 포켓달러 계산 규칙 (Minecraft 타입 없음, 단위 테스트 대상). */
object MoneyRules {
    /** 최대 보유액. 넘치는 지급분은 버린다. */
    const val MAX = 999_999_999L

    /** 1234567 → "1,234,567P" */
    fun format(amount: Long): String = "%,dP".format(amount)

    /** 지급 후 잔액 (최대치에서 멈춤). */
    fun added(balance: Long, amount: Long): Long {
        require(amount >= 0)
        return if (amount >= MAX - balance) MAX else balance + amount
    }

    /** 차감 후 잔액, 모자라면 null. */
    fun taken(balance: Long, amount: Long): Long? {
        require(amount >= 0)
        return if (amount > balance) null else balance - amount
    }

    /** "1,000" "1000P" "1000" → 1000. 잘못되면 null. */
    fun parse(text: String): Long? = text.trim().removeSuffix("P").removeSuffix("p").replace(",", "").trim()
        .takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 10 }?.toLongOrNull()?.takeIf { it in 0..MAX }
}
