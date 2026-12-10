package com.wagyumon.feature.shop

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

/** 상점 화면 한 줄. [index]: 정의 목록에서의 위치 (거래 요청에 그대로 돌려보낸다). */
data class ShopLine(val index: Int, val item: String, val count: Int, val price: Long)
data class ShopView(val token: String, val shopId: String, val name: String, val balance: Long,
    val buy: List<ShopLine>, val sell: List<ShopLine>, val message: String = "")

/** 서버 → 클라: 상점 화면 열기/갱신 (JSON ShopView). */
data class ShopViewPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<ShopViewPayload>("shop_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, ShopViewPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = ShopViewPayload(buf.readUtf(262144))
            override fun encode(buf: RegistryFriendlyByteBuf, value: ShopViewPayload) { buf.writeUtf(value.json, 262144) }
        }
    }
}

/** 클라 → 서버: 거래 요청. [sell] false 면 구매. 서버가 세션·조건·잔액·소지품을 다시 확인한다. */
data class ShopTradePayload(val token: UUID, val sell: Boolean, val index: Int, val quantity: Int) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<ShopTradePayload>("shop_trade")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, ShopTradePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = ShopTradePayload(buf.readUUID(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt())
            override fun encode(buf: RegistryFriendlyByteBuf, value: ShopTradePayload) {
                buf.writeUUID(value.token); buf.writeBoolean(value.sell); buf.writeVarInt(value.index); buf.writeVarInt(value.quantity)
            }
        }
    }
}

data class ShopSummary(val id: String, val name: String)
data class ShopEditorView(val shops: List<ShopSummary>, val originalId: String, val draft: ShopDefinition,
    val message: String = "", val result: String = "open")

/** 서버 → 클라: 상점 편집기 (JSON ShopEditorView). */
data class ShopEditorViewPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<ShopEditorViewPayload>("shop_editor_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, ShopEditorViewPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = ShopEditorViewPayload(buf.readUtf(262144))
            override fun encode(buf: RegistryFriendlyByteBuf, value: ShopEditorViewPayload) { buf.writeUtf(value.json, 262144) }
        }
    }
}

/** 클라 → 서버: 편집기 요청. action = open(id, 빈칸: 새 상점) / save(originalId, json) / delete(id). OP 만 처리. */
data class ShopEditorRequest(val action: String, val id: String, val json: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        const val MAX_JSON = 28000
        val TYPE = WagyumonNetwork.type<ShopEditorRequest>("shop_editor_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, ShopEditorRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = ShopEditorRequest(buf.readUtf(16), buf.readUtf(48), buf.readUtf(MAX_JSON))
            override fun encode(buf: RegistryFriendlyByteBuf, value: ShopEditorRequest) {
                require(value.json.toByteArray(Charsets.UTF_8).size <= MAX_JSON) { "편집 내용이 전송 한도 28 KB를 넘었습니다." }
                buf.writeUtf(value.action, 16); buf.writeUtf(value.id, 48); buf.writeUtf(value.json, MAX_JSON)
            }
        }
    }
}
