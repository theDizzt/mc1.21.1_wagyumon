package com.wagyumon.feature.spawn

import com.google.gson.JsonObject
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/** Wall-clock schedule. A restart must never restart a one-shot event. */
data class Outbreak(
    val pokemon: String, val start: Long, val minutes: Int, val repeatMinutes: Int,
    val chance: Int, val shinyDenominator: Int, val perfectChance: Int
) {
    val species = pokemon.trim().substringBefore(' ').substringAfter(':').lowercase()

    init {
        require(species.matches(Regex("[a-z0-9_.-]{1,100}")) && pokemon.length <= 2048) { "대량발생 대상 ID를 확인하세요." }
        require(start in 0L..253402300799L && minutes in 1..1440) { "지속 시간은 1~1440분입니다." }
        require(repeatMinutes == 0 || repeatMinutes in (minutes + 1)..10080) { "반복 주기는 지속 시간보다 긴 10080분 이내 또는 0입니다." }
        require(chance in 1..100 && shinyDenominator in 0..1000000 && perfectChance in 0..100) {
            "대상 추첨 1~100%, 이로치 분모 0~1000000, 개체값 보너스 0~100%를 입력하세요."
        }
    }

    fun endAt(now: Long): Long? {
        if (now < start) return null
        val age = now - start
        val elapsed = if (repeatMinutes == 0) age else age % (repeatMinutes * 60L)
        return (now - elapsed + minutes * 60L).takeIf { it > now }
    }

    fun status(now: Long): String {
        val end = endAt(now)
        if (end != null) return "진행 중 · ${(end - now + 59) / 60}분 남음"
        if (now < start) return "${(start - now + 59) / 60}분 후 시작"
        if (repeatMinutes == 0) return "종료됨"
        val wait = repeatMinutes * 60L - (now - start) % (repeatMinutes * 60L)
        return "${(wait + 59) / 60}분 후 반복"
    }

    fun json() = JsonObject().apply {
        addProperty("pokemon", pokemon)
        addProperty("start", start)
        addProperty("minutes", minutes)
        addProperty("repeatMinutes", repeatMinutes)
        addProperty("chance", chance)
        addProperty("shinyDenominator", shinyDenominator)
        addProperty("perfectChance", perfectChance)
    }

    companion object {
        fun now() = System.currentTimeMillis() / 1000L
        fun read(o: JsonObject) = Outbreak(o["pokemon"].asString, o["start"].asString.toLong(),
            o["minutes"].asString.toInt(), o["repeatMinutes"]?.asString?.toInt() ?: 0,
            o["chance"]?.asString?.toInt() ?: 60, o["shinyDenominator"]?.asString?.toInt() ?: 0,
            o["perfectChance"]?.asString?.toInt() ?: 0)
    }
}

data class OutbreakInfo(val region: String, val species: String, val end: Long, val chance: Int)

data class OutbreakPayload(val time: Long, val active: List<OutbreakInfo>) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<OutbreakPayload>("outbreaks")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, OutbreakPayload> {
            override fun encode(b: RegistryFriendlyByteBuf, value: OutbreakPayload) {
                b.writeLong(value.time)
                b.writeVarInt(value.active.size)
                for (item in value.active) {
                    b.writeUtf(item.region, 64)
                    b.writeUtf(item.species, 100)
                    b.writeLong(item.end)
                    b.writeVarInt(item.chance)
                }
            }
            override fun decode(b: RegistryFriendlyByteBuf): OutbreakPayload {
                val time = b.readLong()
                val size = b.readVarInt()
                require(size in 0..256)
                return OutbreakPayload(time, List(size) {
                    OutbreakInfo(b.readUtf(64), b.readUtf(100), b.readLong(), b.readVarInt())
                })
            }
        }
    }
}
