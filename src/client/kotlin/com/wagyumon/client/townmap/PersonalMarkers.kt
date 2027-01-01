package com.wagyumon.client.townmap

import com.google.gson.Gson
import com.wagyumon.Wagyumon
import com.wagyumon.client.pokedex.DexDraw
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.world.level.storage.LevelResource
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

internal object PersonalMarkers {
    private val gson = Gson()
    private var file: Path? = null
    private val entries = mutableListOf<TownNavigation.Target>()
    val all: List<TownNavigation.Target> get() = entries

    fun register() {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> entries.clear(); file = null }
        ClientPlayConnectionEvents.JOIN.register { _, _, mc -> load(mc) }
    }

    private fun load(mc: Minecraft) {
        entries.clear()
        val world = mc.singleplayerServer?.getWorldPath(LevelResource.ROOT)?.toAbsolutePath()?.normalize()
        val key = if (world != null) "world/$world" else "server/${mc.currentServer?.ip ?: return}"
        val id = UUID.nameUUIDFromBytes(key.toByteArray())
        val path = FabricLoader.getInstance().configDir.resolve("wagyumon/markers/$id.json")
        file = path
        if (Files.exists(path)) runCatching {
            val saved = gson.fromJson(Files.readString(path), Array<TownNavigation.Target>::class.java)
            entries.addAll(saved.filter { it.x.isFinite() && it.z.isFinite() && it.dimension.isNotBlank() }.take(128))
        }.onFailure { Wagyumon.LOGGER.warn("지도 마커 읽기 실패", it) }
    }

    fun toggle(marker: TownNavigation.Target): String {
        val removed = entries.remove(marker)
        if (!removed) {
            if (entries.size >= 128) return "마커는 최대 128개까지 표시할 수 있습니다."
            entries.add(marker)
        } else if (TownNavigation.target == marker) TownNavigation.target = null
        val saved = runCatching {
            val path = requireNotNull(file)
            Files.createDirectories(path.parent)
            Files.writeString(path, gson.toJson(entries))
        }.onFailure { Wagyumon.LOGGER.warn("지도 마커 저장 실패", it) }.isSuccess
        return when {
            !saved -> "마커 변경은 이번 접속에만 유지됩니다."
            removed -> "마커를 삭제했습니다."
            else -> "마커 추가 · 더블클릭으로 안내 · 우클릭으로 삭제"
        }
    }

    fun draw(g: GuiGraphics, x: Int, y: Int, small: Boolean) {
        val r = if (small) 3 else 5
        DexDraw.disc(g, x, y, r, -1)
        DexDraw.disc(g, x, y, r - 1, 0xFFD62288.toInt())
        DexDraw.disc(g, x, y, 1, -1)
    }
}
