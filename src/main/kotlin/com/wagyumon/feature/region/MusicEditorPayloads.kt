package com.wagyumon.feature.region

import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.music.BattleMusicConfig
import com.wagyumon.feature.music.MusicTrack
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/*
 * 음악 편집기 패킷 (관리자 전용).
 *  서버 → 클라  MusicEditorDataPayload    : 곡 목록 / 배틀 음악 / 지역별 음악 / 음원 파일 목록 + 처리 결과
 *  클라 → 서버  MusicEditorSavePayload    : 전체 저장 (music.json + region.json 의 music 칸) 후 다시 불러오기
 *  클라 → 서버  MusicEditorPreviewPayload : 저장된 곡 ID, 빈 문자열은 정지, :파일명은 파형용 OGG 요청
 */

/** 지역 하나의 음악 배정. name 은 화면 표시용. */
data class RegionMusic(val id: String, val name: String, val music: String)

private fun RegistryFriendlyByteBuf.writeTrack(t: MusicTrack) {
    writeUtf(t.id, 64); writeUtf(t.title, 256); writeUtf(t.gameTitle, 256)
    writeUtf(t.sound, 256); writeUtf(t.introSound, 256)
    writeUtf(t.file, 256); writeUtf(t.introFile, 256)
    writeFloat(t.volume); writeVarInt(t.fadeTicks); writeBoolean(t.loop)
    writeDouble(t.loopStartSeconds); writeDouble(t.loopEndSeconds)
}

private fun RegistryFriendlyByteBuf.readTrack() = MusicTrack(
    id = readUtf(64), title = readUtf(256), gameTitle = readUtf(256),
    sound = readUtf(256), introSound = readUtf(256),
    file = readUtf(256), introFile = readUtf(256),
    volume = readFloat(), fadeTicks = readVarInt(), loop = readBoolean(),
    loopStartSeconds = readDouble(), loopEndSeconds = readDouble(),
)

private fun RegistryFriendlyByteBuf.writeBattle(b: BattleMusicConfig) {
    writeUtf(b.wild, 64); writeUtf(b.victory, 64); writeBoolean(b.victoryOnCapture)
    writeUtf(b.trainer, 64)
}

private fun RegistryFriendlyByteBuf.readBattle() = BattleMusicConfig(readUtf(64), readUtf(64), readBoolean(), readUtf(64))

private fun <T> RegistryFriendlyByteBuf.readList(max: Int, read: RegistryFriendlyByteBuf.() -> T): List<T> =
    List(readVarInt().also { require(it in 0..max) { "list too long" } }) { read() }

private fun <T> RegistryFriendlyByteBuf.writeList(list: List<T>, write: RegistryFriendlyByteBuf.(T) -> Unit) {
    writeVarInt(list.size)
    list.forEach { write(it) }
}

data class MusicEditorDataPayload(
    val tracks: List<MusicTrack>,
    val battle: BattleMusicConfig,
    val regions: List<RegionMusic>,
    /** config/wagyumon/music 의 쓸 수 있는 OGG 파일 이름. */
    val files: List<String>,
    /** 이름 규칙(영문·숫자·_-)에 맞지 않아 쓸 수 없는 파일 이름. */
    val badFiles: List<String>,
    val enabled: Boolean,
    val message: String,
    val success: Boolean,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MusicEditorDataPayload> = WagyumonNetwork.type("music_editor_data_v2")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, MusicEditorDataPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = MusicEditorDataPayload(
                buf.readList(1024) { readTrack() },
                buf.readBattle(),
                buf.readList(4096) { RegionMusic(readUtf(64), readUtf(256), readUtf(64)) },
                buf.readList(4096) { readUtf(256) },
                buf.readList(4096) { readUtf(256) },
                buf.readBoolean(),
                buf.readUtf(2048),
                buf.readBoolean(),
            )

            override fun encode(buf: RegistryFriendlyByteBuf, value: MusicEditorDataPayload) {
                buf.writeList(value.tracks) { writeTrack(it) }
                buf.writeBattle(value.battle)
                buf.writeList(value.regions) { writeUtf(it.id, 64); writeUtf(it.name, 256); writeUtf(it.music, 64) }
                buf.writeList(value.files) { writeUtf(it, 256) }
                buf.writeList(value.badFiles) { writeUtf(it, 256) }
                buf.writeBoolean(value.enabled)
                buf.writeUtf(value.message, 2048)
                buf.writeBoolean(value.success)
            }
        }
    }
}

/** @param regionMusic 지역 id → 곡 id (빈 문자열 = 상위 영역 음악) */
data class MusicEditorSavePayload(
    val tracks: List<MusicTrack>,
    val battle: BattleMusicConfig,
    val regionMusic: Map<String, String>,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MusicEditorSavePayload> = WagyumonNetwork.type("music_editor_save_v2")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, MusicEditorSavePayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = MusicEditorSavePayload(
                buf.readList(1024) { readTrack() },
                buf.readBattle(),
                buf.readList(4096) { readUtf(64) to readUtf(64) }.toMap(),
            )

            override fun encode(buf: RegistryFriendlyByteBuf, value: MusicEditorSavePayload) {
                buf.writeList(value.tracks) { writeTrack(it) }
                buf.writeBattle(value.battle)
                buf.writeList(value.regionMusic.entries.toList()) { writeUtf(it.key, 64); writeUtf(it.value, 64) }
            }
        }
    }
}

data class MusicEditorPreviewPayload(val track: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MusicEditorPreviewPayload> = WagyumonNetwork.type("music_editor_preview")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, MusicEditorPreviewPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = MusicEditorPreviewPayload(buf.readUtf(101))
            override fun encode(buf: RegistryFriendlyByteBuf, value: MusicEditorPreviewPayload) {
                buf.writeUtf(value.track, 101)
            }
        }
    }
}
