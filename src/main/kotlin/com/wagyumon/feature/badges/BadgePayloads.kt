package com.wagyumon.feature.badges

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import java.util.UUID

data class BadgeEntry(val id: String, val name: String, val description: String, val icon: String,
    val color: Int, val earnedAt: Long, val source: String)
data class BadgeView(val owner: UUID, val name: String, val totalEarned: Int, val entries: List<BadgeEntry>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<BadgeView>("badge_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, BadgeView> {
            override fun encode(b: RegistryFriendlyByteBuf, v: BadgeView) {
                b.writeUUID(v.owner); b.writeUtf(v.name, 64); b.writeVarInt(v.totalEarned); b.writeVarInt(v.entries.size)
                v.entries.forEach {
                    b.writeUtf(it.id, 48); b.writeUtf(it.name, 64); b.writeUtf(it.description, 256); b.writeUtf(it.icon, 128)
                    b.writeInt(it.color); b.writeLong(it.earnedAt); b.writeUtf(it.source, 128)
                }
            }
            override fun decode(b: RegistryFriendlyByteBuf): BadgeView {
                val owner = b.readUUID(); val name = b.readUtf(64); val total = b.readVarInt(); val size = b.readVarInt()
                require(total >= 0 && size in 0..512)
                return BadgeView(owner, name, total, List(size) {
                    BadgeEntry(b.readUtf(48), b.readUtf(64), b.readUtf(256), b.readUtf(128), b.readInt(), b.readLong(), b.readUtf(128))
                })
            }
        }
    }
}
data class BadgeViewRequest(val owner: UUID) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<BadgeViewRequest>("badge_view_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, BadgeViewRequest> {
            override fun encode(b: RegistryFriendlyByteBuf, v: BadgeViewRequest) { b.writeUUID(v.owner) }
            override fun decode(b: RegistryFriendlyByteBuf) = BadgeViewRequest(b.readUUID())
        }
    }
}
