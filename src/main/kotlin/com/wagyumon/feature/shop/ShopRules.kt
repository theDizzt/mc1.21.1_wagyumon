package com.wagyumon.feature.shop

import com.wagyumon.feature.economy.MoneyRules

/** 상점 거래 계산 (Minecraft 타입 없음, 단위 테스트 대상). 수량은 "묶음" 단위. */
object ShopRules {
    /** 한 번에 거래하는 최대 아이템 수 (인벤토리 36칸 × 64). */
    const val MAX_ITEMS = 64 * 36
    const val MAX_QUANTITY = 999

    /** 묶음 [quantity]개 값. 범위를 벗어나거나 최대 금액을 넘으면 null. */
    fun total(price: Long, quantity: Int): Long? {
        if (price <= 0 || quantity !in 1..MAX_QUANTITY) return null
        if (price > MoneyRules.MAX / quantity) return null
        return price * quantity
    }

    /** 묶음 [quantity]개의 아이템 수. 한 번에 거래할 수 있는 양을 넘으면 null. */
    fun items(count: Int, quantity: Int): Int? {
        if (count !in 1..64 || quantity !in 1..MAX_QUANTITY) return null
        val total = count * quantity
        return if (total <= MAX_ITEMS) total else null
    }

    /** 가진 아이템 [held]개로 팔 수 있는 최대 묶음 수. */
    fun sellable(held: Int, count: Int): Int = if (count <= 0) 0 else (held / count).coerceAtMost(MAX_QUANTITY)

    /** 잔액 [balance]로 살 수 있는 최대 묶음 수. */
    fun affordable(balance: Long, price: Long, count: Int): Int {
        if (price <= 0 || count <= 0) return 0
        return minOf(balance / price, MAX_QUANTITY.toLong(), (MAX_ITEMS / count).toLong()).toInt().coerceAtLeast(0)
    }

    fun visible(entry: ShopEntry, badges: Int) = badges >= entry.badges
}
