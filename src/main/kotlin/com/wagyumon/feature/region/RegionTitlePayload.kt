package com.wagyumon.feature.region

import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/**
 * 영역 진입 연출 (서버 → 클라). 클라이언트가 HUD 에 직접 그린다.
 * 이 패킷을 받을 수 없는 클라이언트에는 서버가 바닐라 타이틀을 대신 보낸다.
 *
 * @param song 이미 조합된 `곡명 — 게임명` (없으면 빈 문자열)
 * @param accent 강조색 0xRRGGBB
 * @param chime 진입 효과음 재생 여부
 */
data class RegionTitlePayload(
    val name: String,
    val description: String,
    val song: String,
    val accent: Int,
    val chime: Boolean,
    val theme: RegionTitleTheme = RegionTitleTheme.TOWN,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        /** 기본 강조색: 은색 (지역별 titleColor 로 바꿀 수 있다) */
        const val DEFAULT_ACCENT = 0xC8D0DC

        val TYPE: CustomPacketPayload.Type<RegionTitlePayload> = WagyumonNetwork.type("region_title")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, RegionTitlePayload> {
            override fun decode(buffer: RegistryFriendlyByteBuf) = RegionTitlePayload(
                name = buffer.readUtf(256),
                description = buffer.readUtf(512),
                song = buffer.readUtf(520),
                accent = buffer.readInt() and 0xFFFFFF,
                chime = buffer.readBoolean(),
                theme = RegionTitleTheme.resolve(buffer.readUtf(16), "", false),
            )

            override fun encode(buffer: RegistryFriendlyByteBuf, value: RegionTitlePayload) {
                buffer.writeUtf(value.name, 256)
                buffer.writeUtf(value.description, 512)
                buffer.writeUtf(value.song, 520)
                buffer.writeInt(value.accent and 0xFFFFFF)
                buffer.writeBoolean(value.chime)
                buffer.writeUtf(value.theme.id, 16)
            }
        }

        /** `#RRGGBB` / `RRGGBB` → 색상값. 비어 있으면 기본 금색. 형식 오류는 null. */
        fun parseColor(text: String): Int? {
            if (text.isBlank()) return DEFAULT_ACCENT
            val hex = text.trim().removePrefix("#")
            return if (hex.matches(Regex("[0-9a-fA-F]{6}"))) hex.toInt(16) else null
        }
    }
}
