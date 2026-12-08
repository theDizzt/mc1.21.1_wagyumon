package com.wagyumon.feature.spawn

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.core.command.Permissions
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.region.RegionConfigFile
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.security.MessageDigest

data class SpawnEditRequest(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SpawnEditRequest>("spawn_edit_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpawnEditRequest> {
            override fun encode(b: RegistryFriendlyByteBuf, p: SpawnEditRequest) { b.writeUtf(p.json, 8192) }
            override fun decode(b: RegistryFriendlyByteBuf) = SpawnEditRequest(b.readUtf(8192))
        }
    }
}
data class SpawnEditView(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SpawnEditView>("spawn_edit_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SpawnEditView> {
            override fun encode(b: RegistryFriendlyByteBuf, p: SpawnEditView) { b.writeUtf(p.json, 32768) }
            override fun decode(b: RegistryFriendlyByteBuf) = SpawnEditView(b.readUtf(32768))
        }
    }
}

object SpawnEditorGui {
    private fun revision(root: JsonObject) = MessageDigest.getInstance("SHA-256")
        .digest(root.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun register() {
        WagyumonNetwork.s2c(SpawnEditView.TYPE, SpawnEditView.CODEC)
        WagyumonNetwork.c2s(SpawnEditRequest.TYPE, SpawnEditRequest.CODEC) { packet, player ->
            if (!Permissions.isAdmin(player.createCommandSourceStack())) return@c2s
            try {
                val p = JsonParser.parseString(packet.json).asJsonObject
                val region = p["region"].asString
                val slot = p["slot"].asInt
                require(region.length <= 64 && slot in 0..4096)
                val action = p["action"].asString
                if (action == "get") open(player, region, slot)
                else {
                    require(action in setOf("save", "delete", "replace", "enabled", "blockDefault", "airHeight"))
                    val result = RegionSpawnEditor.save(player.createCommandSourceStack()) { root ->
                        require(p["revision"].asString == revision(root)) { "다른 편집으로 파일이 변경되었습니다. 새로고침 후 다시 편집하세요." }
                        if (action == "enabled") root.addProperty("enabled", p["value"].asBoolean)
                        else if (action == "blockDefault") root.addProperty("blockDefaultSpawns", p["value"].asBoolean)
                        else {
                            val table = RegionSpawnEditor.table(root, region)
                            val entries = RegionSpawnEditor.entries(table)
                            when (action) {
                                "airHeight" -> {
                                    val min = p["min"].asInt; val max = p["max"].asInt
                                    require(min in 2..128 && max in min..128) { "공중 높이는 2~128, 최소 ≤ 최대여야 합니다." }
                                    table.addProperty("airMinHeight", min); table.addProperty("airMaxHeight", max)
                                }
                                "replace" -> table.addProperty("replaceDefault", p["value"].asBoolean)
                                "delete" -> { require(slot < entries.size()); entries.remove(slot) }
                                "save" -> {
                                    require(slot <= entries.size())
                                    val pokemon = p["pokemon"].asString.trim()
                                    val min = p["min"].asInt; val max = p["max"].asInt
                                    val weight = p["weight"].asDouble
                                    require(pokemon.isNotEmpty() && pokemon.length <= 2048)
                                    require(min in 1..100 && max in min..100)
                                    require(weight.isFinite() && weight in 0.000001..1000000.0)
                                    require(p["habitat"].asString in RegionSpawnFormat.HABITATS)
                                    require(p["bucket"].asString in listOf("common", "uncommon", "rare", "ultra-rare", "boss"))
                                    val entry = if (slot < entries.size()) entries[slot].asJsonObject else JsonObject()
                                    entry.addProperty("pokemon", pokemon)
                                    entry.addProperty("level", "$min-$max")
                                    entry.addProperty("weight", weight)
                                    entry.addProperty("bucket", p["bucket"].asString)
                                    // Preserve explicit position types when the habitat has not changed.
                                    if (habitat(entry) != p["habitat"].asString || !entry.has("spawnablePositionType")) {
                                        entry.remove("spawnablePositionType")
                                        entry.addProperty("habitat", p["habitat"].asString)
                                    }
                                    if (slot == entries.size()) entries.add(entry)
                                }
                            }
                        }
                    }
                    if (result == 1) open(player, region, slot, "저장하고 반영했습니다.")
                    else error("저장 실패. 채팅의 오류를 확인하세요. 입력은 유지됩니다.")
                }
            } catch (e: Exception) {
                WagyumonNetwork.send(player, SpawnEditView(JsonObject().apply {
                    addProperty("error", (e.message ?: "편집 실패").take(512))
                }.toString()))
            }
        }
    }
    private fun habitat(entry: JsonObject): String = entry["habitat"]?.asString
        ?: RegionSpawnFormat.HABITATS.entries.firstOrNull { it.value == entry["spawnablePositionType"]?.asString }?.key ?: "land"

    fun open(player: ServerPlayer, requested: String = "", requestedSlot: Int = 0, message: String = "") {
        require(Permissions.isAdmin(player.createCommandSourceStack()))
        val root = RegionSpawnModule.readJson()
        val regions = RegionConfigFile.read().regions
        val region = if (requested.isEmpty()) regions.firstOrNull()?.id ?: "" else requested
        require(region.isEmpty() || regions.any { it.id == region }) { "region.json에 없는 영역입니다." }
        val table = root.getAsJsonObject("regions")?.getAsJsonObject(region)
        val entries = table?.getAsJsonArray("spawns")
        val count = entries?.size() ?: 0
        val slot = requestedSlot.coerceIn(0, count)
        val entry = if (slot < count) entries!![slot].asJsonObject else JsonObject()
        val view = JsonObject().apply {
            val index = regions.indexOfFirst { it.id == region }.coerceAtLeast(0)
            addProperty("previous", regions.getOrNull(index - 1)?.id ?: region)
            addProperty("next", regions.getOrNull(index + 1)?.id ?: region)
            addProperty("region", region); addProperty("slot", slot); addProperty("count", count)
            addProperty("revision", revision(root)); addProperty("message", message)
            addProperty("enabled", root["enabled"]?.asBoolean ?: true)
            addProperty("blockDefault", root["blockDefaultSpawns"]?.asBoolean ?: true)
            addProperty("airMin", table?.get("airMinHeight")?.asInt ?: 4)
            addProperty("airMax", table?.get("airMaxHeight")?.asInt ?: 12)
            addProperty("replace", table?.get("replaceDefault")?.asBoolean ?: (table != null))
            addProperty("pokemon", entry["pokemon"]?.asString ?: "")
            addProperty("level", entry["level"]?.asString ?: "5-10")
            addProperty("weight", entry["weight"]?.asDouble ?: 10.0)
            addProperty("habitat", habitat(entry)); addProperty("bucket", entry["bucket"]?.asString ?: "common")
        }
        check(WagyumonNetwork.send(player, SpawnEditView(view.toString()))) { "스폰 편집 GUI를 지원하는 클라이언트가 필요합니다." }
    }
}
