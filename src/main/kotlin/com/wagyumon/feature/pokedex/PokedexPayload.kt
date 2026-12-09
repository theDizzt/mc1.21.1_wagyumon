package com.wagyumon.feature.pokedex

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/**
 * 회화도감 한 줄. [dex] 0 = A, 1 = B. [progress] 0 = 미발견, 1 = 발견, 2 = 포획.
 * [regions] 는 [PokedexPayload.regions] 의 번호 (발견한 종만 채운다).
 */
data class PokedexRow(val species: String, val dex: Int, val number: Int, val progress: Int, val regions: List<Int>)

/** 서버 → 클라: 회화도감 화면 열기. 이름·타입·설명은 클라이언트가 동기화된 Cobblemon 데이터에서 찾는다. */
data class PokedexPayload(val owner: String, val regions: List<String>, val rows: List<PokedexRow>) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        const val MAX_ROWS = 2048
        const val MAX_REGIONS = 512
        const val MAX_ROW_REGIONS = 64
        val TYPE = WagyumonNetwork.type<PokedexPayload>("pokedex")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, PokedexPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf): PokedexPayload {
                val owner = buf.readUtf(64)
                val regionCount = buf.readVarInt()
                require(regionCount in 0..MAX_REGIONS)
                val regions = List(regionCount) { buf.readUtf(128) }
                val rowCount = buf.readVarInt()
                require(rowCount in 0..MAX_ROWS)
                val rows = List(rowCount) {
                    val species = buf.readUtf(128)
                    val dex = buf.readByte().toInt()
                    val number = buf.readVarInt()
                    val progress = buf.readByte().toInt()
                    val n = buf.readVarInt()
                    require(n in 0..MAX_ROW_REGIONS)
                    PokedexRow(species, dex, number, progress, List(n) { buf.readVarInt().also { i -> require(i in regions.indices) } })
                }
                return PokedexPayload(owner, regions, rows)
            }

            override fun encode(buf: RegistryFriendlyByteBuf, value: PokedexPayload) {
                require(value.regions.size <= MAX_REGIONS && value.rows.size <= MAX_ROWS)
                buf.writeUtf(value.owner, 64)
                buf.writeVarInt(value.regions.size)
                value.regions.forEach { buf.writeUtf(it, 128) }
                buf.writeVarInt(value.rows.size)
                value.rows.forEach { row ->
                    buf.writeUtf(row.species, 128)
                    buf.writeByte(row.dex)
                    buf.writeVarInt(row.number)
                    buf.writeByte(row.progress)
                    val regions = row.regions.take(MAX_ROW_REGIONS)
                    buf.writeVarInt(regions.size)
                    regions.forEach { buf.writeVarInt(it) }
                }
            }
        }
    }
}
