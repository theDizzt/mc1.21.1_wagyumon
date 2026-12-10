package com.wagyumon.feature.economy

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/** 서버 → 클라: 내 포켓달러 잔액 (접속할 때와 바뀔 때). 인벤토리 표시용. */
data class MoneySyncPayload(val balance: Long) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<MoneySyncPayload>("money_sync")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, MoneySyncPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = MoneySyncPayload(buf.readVarLong().coerceIn(0, MoneyRules.MAX))
            override fun encode(buf: RegistryFriendlyByteBuf, value: MoneySyncPayload) { buf.writeVarLong(value.balance) }
        }
    }
}
