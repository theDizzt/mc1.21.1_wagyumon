package com.wagyumon.feature.samples

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.wagyumon.Wagyumon
import com.wagyumon.compat.cobblemon.CobblemonBridge
import com.wagyumon.core.Messages
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.network.WagyumonNetwork
import com.wagyumon.feature.editor.PokemonEditor
import com.wagyumon.feature.editor.PokemonSpec
import net.minecraft.commands.Commands
import net.minecraft.commands.CommandSourceStack
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer

data class SampleRequest(val sequence: Int, val action: String, val id: String = "", val revision: String = "", val json: String = "") : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SampleRequest>("sample_request")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SampleRequest> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SampleRequest(buf.readVarInt(), buf.readUtf(16), buf.readUtf(256), buf.readUtf(64), buf.readUtf(20000))
            override fun encode(buf: RegistryFriendlyByteBuf, value: SampleRequest) {
                require(value.json.toByteArray(Charsets.UTF_8).size <= 20000)
                buf.writeVarInt(value.sequence); buf.writeUtf(value.action, 16); buf.writeUtf(value.id, 256)
                buf.writeUtf(value.revision, 64); buf.writeUtf(value.json, 20000)
            }
        }
    }
}
data class SampleViewPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE
    companion object {
        val TYPE = WagyumonNetwork.type<SampleViewPayload>("sample_view")
        val CODEC = object : StreamCodec<RegistryFriendlyByteBuf, SampleViewPayload> {
            override fun decode(buf: RegistryFriendlyByteBuf) = SampleViewPayload(buf.readUtf(262144))
            override fun encode(buf: RegistryFriendlyByteBuf, value: SampleViewPayload) { buf.writeUtf(value.json, 262144) }
        }
    }
}
data class SampleSummary(val id: String, val name: String)
data class SampleView(val sequence: Int, val result: String, val message: String,
    val samples: List<SampleSummary> = emptyList(), val document: JsonObject? = null, val revision: String = "")

object PokemonSamples {
    val gson = GsonBuilder().disableHtmlEscaping().create()
    private val store by lazy { PokemonSampleStore(ConfigManager.configDir.resolve("pokemon_samples"), ::validate) }
    private val strings = setOf("species", "form", "nature", "mintedNature", "ability", "gender", "nickname", "ball", "heldItem", "teraType", "originalTrainer")
    private val numbers = setOf("level", "friendship")

    /** Reject null/coerced/missing fields before Gson can construct an invalid non-null Kotlin object. */
    private fun validate(json: JsonObject) {
        checkShape(json)
        val spec = gson.fromJson(json, PokemonSpec::class.java)
        PokemonEditor.createFromSpec(spec) // validate and materialize only a detached instance
    }

    /** Structure-only spec check (also used by the client before importing clipboard JSON). */
    fun checkShape(json: JsonObject) {
        require(json.keySet() == strings + numbers + setOf("ivs", "evs", "moves", "shiny")) { "포켓몬 스펙 필드가 누락되었거나 알 수 없는 필드가 있습니다." }
        strings.forEach { key ->
            val value = json[key]
            require(value.isJsonPrimitive && value.asJsonPrimitive.isString && value.asString.length <= 256 && value.asString.none { it.isISOControl() || it == '§' }) { "$key: 올바른 문자열이 필요합니다." }
        }
        fun integer(value: com.google.gson.JsonElement) = value.isJsonPrimitive && value.asJsonPrimitive.isNumber && value.toString().matches(Regex("[0-9]{1,6}"))
        numbers.forEach { require(integer(json[it])) { "$it: 정수를 입력하세요." } }
        for (key in listOf("ivs", "evs")) require(json[key].isJsonArray && json[key].asJsonArray.size() == 6 && json[key].asJsonArray.all(::integer)) { "$key: 정수 6개가 필요합니다." }
        require(json["moves"].isJsonArray && json["moves"].asJsonArray.size() == 4 && json["moves"].asJsonArray.all { it.isJsonPrimitive && it.asJsonPrimitive.isString && it.asString.length <= 256 }) { "기술은 문자열 4개가 필요합니다." }
        require(json["shiny"].isJsonPrimitive && json["shiny"].asJsonPrimitive.isBoolean) { "shiny는 true/false입니다." }
        require(json["originalTrainer"].asString.isEmpty()) { "샘플에는 어버이 정보를 저장하지 않습니다." }
    }

    data class SampleInfo(val id: String, val name: String, val spec: PokemonSpec)
    /** All samples with their specs. Re-reads the folder; on a broken file the last healthy list is kept. */
    fun infos(): List<SampleInfo> {
        runCatching { store.reload() }.onFailure { Wagyumon.LOGGER.warn("샘플 리로드 실패 (기존 목록 사용): {}", it.message) }
        return store.list().sortedBy { it.id }.map { SampleInfo(it.id, it.name, gson.fromJson(it.document.getAsJsonObject("spec"), PokemonSpec::class.java)) }
    }
    private fun summaries() = store.list().sortedBy { it.id }.map { SampleSummary(it.id, it.name) }
    fun readSpec(id: String): PokemonSpec = try {
        gson.fromJson(store.readCurrent(id).document.getAsJsonObject("spec"), PokemonSpec::class.java)
    } catch (e: Exception) {
        throw IllegalArgumentException("샘플 '$id'를 사용할 수 없습니다: ${e.message}", e)
    }
    private fun send(player: ServerPlayer, view: SampleView) = WagyumonNetwork.send(player, SampleViewPayload(gson.toJson(view)))
    private var indexedGeneration = -1L
    private var bySpecies = emptyMap<String, List<DexSample>>()

    private fun dexPage(player: ServerPlayer, request: SampleRequest) {
        val offset = request.id.toIntOrNull() ?: return
        if (offset !in 0..PokemonSampleStore.MAX_SAMPLES || request.sequence <= 0 || request.json.length > 20000) return
        val ids = request.json.lineSequence().take(100).distinct().toList()
        if (indexedGeneration != store.generation) {
            bySpecies = store.list().sortedBy { it.id }.map {
                DexSample.from(it.name, gson.fromJson(it.document["spec"], PokemonSpec::class.java))
            }.groupBy { it.species }
            indexedGeneration = store.generation
        }
        val rows = ids.flatMap { bySpecies[it].orEmpty() }.drop(offset).take(13)
        WagyumonNetwork.send(player, DexSamplePage(request.sequence, rows.size <= 12, gson.toJson(rows.take(12))))
    }

    fun register() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register {
            runCatching { store.reload() }.onFailure { Wagyumon.LOGGER.warn("도감 샘플 로드 실패: {}", it.message) }
        }
        WagyumonNetwork.s2c(DexSamplePage.TYPE, DexSamplePage.CODEC)
        WagyumonNetwork.s2c(SampleViewPayload.TYPE, SampleViewPayload.CODEC)
        WagyumonNetwork.c2s(SampleRequest.TYPE, SampleRequest.CODEC) { request, player ->
            if (request.action == "dex") dexPage(player, request)
            else if (player.createCommandSourceStack().hasPermission(2)) handle(player, request)
        }
    }
    fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("samples").requires { it.hasPermission(2) }
            .executes { open(it.source.playerOrException); 1 }
            .then(Commands.literal("reload").executes {
                try { store.reload(); Messages.success(it.source, "포켓몬 샘플 ${store.list().size}개를 읽었습니다."); 1 }
                catch (e: Exception) { Messages.error(it.source, "샘플 리로드 실패 (기존 목록 유지): ${e.message}"); 0 }
            }))
    }
    fun open(player: ServerPlayer) {
        if (!player.createCommandSourceStack().hasPermission(2)) return
        try {
            store.reload()
            if (!send(player, SampleView(0, "open", "샘플을 선택하거나 새로 만드세요.", summaries())))
                Messages.error(player.createCommandSourceStack(), "샘플 편집기를 사용하려면 클라이언트를 업데이트하세요.")
        } catch (e: Exception) { Messages.error(player.createCommandSourceStack(), "샘플 열기 실패 (기존 목록 유지): ${e.message}") }
    }
    private fun handle(player: ServerPlayer, r: SampleRequest) {
        try {
            require(r.sequence > 0 && r.json.toByteArray(Charsets.UTF_8).size <= 20000)
            var document: JsonObject? = null
            var revision = ""
            val message = when (r.action) {
                "list" -> { store.reload(); "서버 파일을 다시 읽었습니다." }
                "load" -> {
                    store.reload()
                    val entry = store.get(r.id); document = entry.document; revision = entry.revision
                    "불러왔습니다."
                }
                "new" -> {
                    val id = ResourceLocation.tryParse(r.id)
                    val species = requireNotNull(id?.let(PokemonSpecies::getByIdentifier)) { "없는 포켓몬 종입니다." }
                    require(com.wagyumon.feature.species.HoehwaDex.allows(species.resourceIdentifier)) { "회화 본토·비경 도감에 없는 포켓몬으로는 새 샘플을 만들 수 없습니다." }
                    val pokemon = CobblemonBridge.createPokemon("${species.resourceIdentifier} level=5")
                    require(pokemon.species.resourceIdentifier == id) { "포켓몬 종을 생성할 수 없습니다." }
                    val spec = PokemonEditor.specOf(pokemon).copy(ivs = List(6) { 31 }, evs = List(6) { 0 }, originalTrainer = "")
                    document = JsonObject().apply {
                        addProperty("schemaVersion", 1); addProperty("id", ""); addProperty("name", species.translatedName.string)
                        add("spec", gson.toJsonTree(spec))
                    }
                    "새 초안입니다. ID와 이름을 정한 뒤 저장하세요."
                }
                "save" -> {
                    val next = JsonParser.parseString(r.json).asJsonObject
                    require(next["id"].asString == r.id) { "샘플 ID가 다릅니다." }
                    val entry = store.save(next, r.revision); document = entry.document; revision = entry.revision
                    Wagyumon.LOGGER.info("[포켓몬 샘플] {} 저장: {}", player.gameProfile.name, r.id)
                    "샘플 파일에 저장했습니다." + com.wagyumon.feature.species.HoehwaDexAudit.warning(
                        listOfNotNull(com.wagyumon.feature.species.HoehwaDexAudit.speciesIssue(next["spec"].asJsonObject["species"].asString)))
                }
                "delete" -> {
                    val users = (com.wagyumon.feature.trainer.TrainerConfig.sampleUsers(r.id) +
                        com.wagyumon.feature.trainer.TrainerModule.sampleUsers(r.id)).distinct()
                    require(users.isEmpty()) { "트레이너에서 사용 중인 샘플입니다: ${users.take(8).joinToString()}. 파티 참조를 제거하고 트레이너를 저장/리로드하세요." }
                    store.delete(r.id, r.revision)
                    Wagyumon.LOGGER.info("[포켓몬 샘플] {} 삭제: {}", player.gameProfile.name, r.id)
                    "삭제했습니다. 이전 내용은 .json.bak에 보존됩니다."
                }
                else -> error("알 수 없는 샘플 작업입니다.")
            }
            send(player, SampleView(r.sequence, r.action, message, summaries(), document, revision))
        } catch (e: Exception) {
            send(player, SampleView(r.sequence, "error", (e.message ?: "샘플 처리 실패").take(500)))
        }
    }
}
