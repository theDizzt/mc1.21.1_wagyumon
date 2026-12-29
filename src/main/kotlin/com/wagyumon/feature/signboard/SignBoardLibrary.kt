package com.wagyumon.feature.signboard

import com.google.gson.GsonBuilder
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.wagyumon.Wagyumon
import com.wagyumon.core.config.ConfigManager
import com.wagyumon.core.module.WagyumonModule
import com.wagyumon.core.network.WagyumonNetwork
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.coordinates.BlockPosArgument
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import javax.imageio.stream.FileImageInputStream
import kotlin.math.*

/** Font shaping/image rasterization happens off-thread; clients receive only small normalized PNGs. */
object SignBoardLibrary : WagyumonModule {
    override val id = "sign_boards"
    data class Spec(
        var id: String = "default", var text: String = "폐\n고\n물\n상", var font: String = "a로케트.ttf",
        var image: String = "", var width: Float = 1f, var height: Float = 4f, var depth: Float = 0.12f,
        var board: Boolean = true, var boardColor: String = "#101010", var color: String = "#FFF4DC",
        var emissive: Boolean = true, var vertical: Boolean = true, var keyColor: String = "",
        var lineStyles: List<SignLineStyle> = emptyList(),
    )
    data class Settings(var designs: List<Spec> = listOf(Spec()))
    private data class Loaded(val fingerprint: String, val designs: List<SignDesign>, val specs: List<Spec>)
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "wagyumon-sign-boards").apply { isDaemon = true } }
    private var loading: CompletableFuture<Loaded?>? = null
    private var fingerprint = ""
    private var forceReload = true
    private var generation = 0
    private var designs = emptyList<SignDesign>()
    /** Settings of each base design as last loaded or saved from the GUI (server thread). */
    private var specs = linkedMapOf<String, Spec>()
    private val pending = linkedMapOf<UUID, Int>()
    private val localImages = linkedMapOf<String, CompletableFuture<SignDesign>>()
    private val requests = mutableMapOf<UUID, Pair<Int, Int>>()

    fun renderLocal(spec: Spec, orientation: String): CompletableFuture<SignDesign> {
        val key = SignBoardData.visualKey(spec, orientation)
        localImages[key]?.takeUnless { it.isCompletedExceptionally }?.let { return it }
        if (localImages.size >= 96) {
            val oldest = localImages.entries.firstOrNull { it.value.isDone }?.key
                ?: return CompletableFuture.failedFuture(IllegalStateException("간판 처리 중입니다. 다시 시도하세요."))
            localImages.remove(oldest)
        }
        return CompletableFuture.supplyAsync({
            val variant = if (orientation == "auto") null else oriented(spec, orientation == "horizontal")
            rasterize(variant?.first ?: spec, key, variant?.second ?: false)
        }, worker).also { localImages[key] = it }
    }

    private fun sendLocal(request: SignViewRequest, player: ServerPlayer) {
        val level = player.serverLevel()
        val pos = request.pos
        if (!pos.closerToCenterThan(player.position(), 96.0) || !level.hasChunk(pos.x shr 4, pos.z shr 4)) return
        val entity = level.getBlockEntity(pos) as? SignBoardEntity ?: return
        val spec = entity.localSpec() ?: return
        val server = player.server
        val used = requests[player.uuid]?.takeIf { it.first == server.tickCount }?.second ?: 0
        if (used >= 4) return
        requests[player.uuid] = server.tickCount to used + 1
        val version = generation
        renderLocal(spec, entity.orientation()).thenAccept { design ->
            server.execute {
                if (version == generation && !player.hasDisconnected() && player.serverLevel() === level &&
                    !entity.isRemoved && entity.visualId() == design.id)
                    WagyumonNetwork.send(player, SignDesignPayload(version, design))
            }
        }
    }
    private val root get() = ConfigManager.configDir.resolve("signboards")
    private val fontDir get() = ConfigManager.configDir.resolve("fonts")
    private val legacyFonts get() = root.resolve("fonts")
    private val fontExtensions = setOf("ttf", "otf")
    /** Config file name → resource path in the jar. */
    private val bundledFonts = linkedMapOf("a로케트.ttf" to "/data/wagyumon/sign_fonts/rocket.ttf",
        // Same file as the client pole-number font: shipped once, under assets/ (also present in the jar on dedicated servers).
        "GFCRedSpirit-Black.ttf" to "/assets/wagyumon/font/gfc_red_spirit_black.ttf",
        "HakgyoansimEdgeTTF.ttf" to "/data/wagyumon/sign_fonts/edge.ttf", "kodia.ttf" to "/data/wagyumon/sign_fonts/kodia.ttf",
        "NeoDunggeunmoPro-Regular.ttf" to "/data/wagyumon/sign_fonts/neodunggeunmo.ttf", "SUITE-Variable.ttf" to "/data/wagyumon/sign_fonts/suite.ttf",
        // UI fonts already in the jar (assets/), offered for signs too: K League Dynamic, Wagyumon Sans (full Hangul).
        "GochangPansori.ttf" to "/data/wagyumon/sign_fonts/gochang_pansori.ttf",
        "부산단디명조B.ttf" to "/data/wagyumon/sign_fonts/busan_dandi_myeongjo_b.ttf",
        "KLeague-Dynamic.ttf" to "/assets/wagyumon/font/kleague_dynamic.ttf",
        "WagyumonSans-Bold.ttf" to "/assets/wagyumon/font/wagyumon_sans_bold.ttf",
        "WagyumonSans-Regular.ttf" to "/assets/wagyumon/font/wagyumon_sans_regular.ttf")

    override fun onInitialize() {
        SignBoards.register()
        WagyumonNetwork.s2c(SignCatalogPayload.TYPE, SignCatalogPayload.CODEC)
        WagyumonNetwork.s2c(SignDesignPayload.TYPE, SignDesignPayload.CODEC)
        WagyumonNetwork.c2s(SignViewRequest.TYPE, SignViewRequest.CODEC, ::sendLocal)
    }
    override fun onServerStarted(server: MinecraftServer) { forceReload = true }
    override fun onReload() { forceReload = true }
    override fun onPlayerJoin(player: ServerPlayer) { send(player) }
    override fun onPlayerLeave(player: ServerPlayer) { pending.remove(player.uuid); requests.remove(player.uuid) }
    override fun onServerStopping(server: MinecraftServer) { clear() }
    override fun onDisabled() {
        clear(); generation++
        Wagyumon.server?.let { WagyumonNetwork.broadcast(it, SignCatalogPayload(generation, emptyList())) }
    }
    private fun clear() {
        localImages.clear(); requests.clear()
        loading?.cancel(true); loading = null; designs = emptyList(); specs = linkedMapOf(); pending.clear(); fingerprint = ""; forceReload = true
    }
    private fun send(player: ServerPlayer) {
        if (WagyumonNetwork.send(player, SignCatalogPayload(generation, designs.map { it.id })) && designs.isNotEmpty()) pending[player.uuid] = 0
    }
    override fun onServerTick(server: MinecraftServer) {
        loading?.takeIf { it.isDone }?.let { future ->
            loading = null
            runCatching { future.join() }.onSuccess { loaded ->
                if (loaded != null) {
                    fingerprint = loaded.fingerprint; designs = loaded.designs; generation++; pending.clear()
                    localImages.clear()
                    specs = LinkedHashMap(loaded.specs.associateBy { it.id })
                    server.playerList.players.forEach(::send)
                    Wagyumon.LOGGER.info("입체 간판 디자인 {}개 로드", designs.size)
                }
            }.onFailure { Wagyumon.LOGGER.warn("입체 간판 설정 로드 실패, 이전 디자인 유지", it) }
        }
        if (loading == null && (forceReload || server.tickCount % 100 == 0)) {
            val previous = if (forceReload) "" else fingerprint
            forceReload = false
            loading = CompletableFuture.supplyAsync({ load(previous) }, worker)
        }
        for (uuid in pending.keys.take(2)) {
            val index = pending.remove(uuid) ?: continue
            val player = server.playerList.getPlayer(uuid) ?: continue
            val design = designs.getOrNull(index) ?: continue
            if (WagyumonNetwork.send(player, SignDesignPayload(generation, design)) && index + 1 < designs.size) pending[uuid] = index + 1
        }
    }
    private fun load(previous: String): Loaded? {
        Files.createDirectories(fontDir)
        val notice = fontDir.resolve("WAGYUMON-FONT-LICENSES.txt")
        if (!Files.exists(notice)) {
            javaClass.getResourceAsStream("/WAGYUMON-FONT-LICENSES.txt")?.use { Files.copy(it, notice) }
        }
        Files.createDirectories(root.resolve("images"))
        for ((name, resource) in bundledFonts) {
            val target = fontDir.resolve(name)
            val old = legacyFonts.resolve(name)
            if (!Files.exists(target) && Files.isRegularFile(old, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                Files.copy(old, target)
            }
            if (!Files.exists(target)) javaClass.getResourceAsStream(resource)?.use { Files.copy(it, target) }
        }
        val config = root.resolve("designs.json")
        if (!Files.exists(config)) Files.newBufferedWriter(config).use { gson.toJson(Settings(), it) }
        val paths = listOf(config) + fontFiles() +
            Files.list(root.resolve("images")).use { it.sorted().limit(256).toList() }
        val signature = paths.joinToString("|") { "$it:${Files.size(it)}:${Files.getLastModifiedTime(it).toMillis()}" }
        if (signature == previous) return null
        require(Files.size(config) <= 128 * 1024) { "designs.json 최대 128 KiB" }
        val settings = Files.newBufferedReader(config).use { gson.fromJson(it, Settings::class.java) } ?: Settings()
        require(settings.designs.size <= 32) { "최대 32개 디자인" }
        val specs = settings.designs.toMutableList()
        // Dropping an image in the folder is enough to create an independently selectable design.
        paths.filter { it.parent == root.resolve("images") && it.fileName.toString().substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg") }
            .forEach { path ->
                val name = path.fileName.toString()
                val imageId = name.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(64)
                if (imageId.isNotEmpty() && specs.none { it.id == imageId } && specs.size < 32) specs += Spec(id = imageId, image = name)
            }
        for (preset in FacilitySigns.designs) {
            if (specs.none { it.id == preset.id }) specs += preset.copy()
        }
        val result = specs.flatMap { spec ->
            val base = try { rasterize(spec) } catch (e: Exception) {
                Wagyumon.LOGGER.warn("간판 디자인 {} 제외: {}", spec.id, e.message); return@flatMap emptyList()
            }
            // Horizontal/vertical variants for blocks set to an orientation; skipped when identical to the base.
            listOf(base) + listOf(true, false).mapNotNull { horizontal ->
                val (variant, rotate) = oriented(spec, horizontal) ?: return@mapNotNull null
                try { rasterize(variant, SignBoardEntity.variantId(spec.id, if (horizontal) "horizontal" else "vertical"), rotate) }
                catch (e: Exception) { Wagyumon.LOGGER.warn("간판 디자인 {} {} 변형 제외: {}", spec.id, if (horizontal) "가로" else "세로", e.message); null }
            }
        }
        require(result.map { it.id }.distinct().size == result.size) { "간판 디자인 ID 중복" }
        return Loaded(signature, result, specs.map { it.copy() })
    }
    /** A copy of the settings of a base design, or null when it is unknown. */
    fun spec(id: String): Spec? = specs[id]?.copy()
    private fun files(folder: String, extensions: Set<String>): List<String> = runCatching {
        Files.list(root.resolve(folder)).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.fileName.toString().substringAfterLast('.').lowercase() in extensions }
                .map { it.fileName.toString() }.sorted().limit(256).toList()
        }
    }.getOrDefault(emptyList())
    private fun fontFiles(): List<Path> = listOf(fontDir, legacyFonts).flatMap { dir ->
        if (!Files.isDirectory(dir)) emptyList() else Files.list(dir).use { stream ->
            stream.filter { file ->
                file.fileName.toString().substringAfterLast('.', "").lowercase() in fontExtensions &&
                    Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)
            }.sorted().toList()
        }
    }.distinctBy { it.fileName }

    fun fonts() = fontFiles().map { it.fileName.toString() }.sorted()
    fun images() = (FacilitySigns.designs.map { it.image } + FacilitySigns.icons + files("images", setOf("png", "jpg", "jpeg"))).distinct()

    /**
     * Saves one design from the edit GUI. It is rendered first on the loader thread (the same checks as a
     * reload, so a design that would be dropped is refused), then appended under a new ID only.
     * The previous file is kept as designs.json.prev.
     * The future completes on the loader thread; callers hop back to the server thread themselves.
     */
    fun saveDesign(spec: Spec): CompletableFuture<Unit> = CompletableFuture.supplyAsync({
        rasterize(spec)
        val config = root.resolve("designs.json")
        val settings = if (Files.exists(config)) Files.newBufferedReader(config).use { gson.fromJson(it, Settings::class.java) } ?: Settings() else Settings()
        val list = settings.designs.toMutableList()
        val index = list.indexOfFirst { it.id == spec.id }
        require(index < 0) { "이미 있는 디자인 ID입니다: ${spec.id}" }
        require(list.size < 32) { "디자인은 최대 32개입니다." }
        list += spec
        if (Files.exists(config)) Files.copy(config, root.resolve("designs.json.prev"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        val temp = root.resolve("designs.json.tmp")
        Files.newBufferedWriter(temp).use { gson.toJson(Settings(list), it) }
        Files.move(temp, config, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        Unit
    }, worker)

    /** Server thread, after [saveDesign]: remember the new settings now and pick the file up on the next load. */
    fun saved(spec: Spec) { specs[spec.id] = spec.copy(); forceReload = true }

    /** Base design ids (orientation variants excluded). */
    fun designIds(): List<String> = designs.map { it.id }.filter { !it.contains('~') }

    private fun codePoints(text: String) = text.codePoints().count()
    /** True when the text reads top-to-bottom, one character per row. */
    private fun verticalLayout(s: Spec): Boolean {
        val lines = s.text.split('\n')
        return (s.vertical && !s.text.contains('\n') && codePoints(s.text) > 1) || (lines.size > 1 && lines.all { codePoints(it) <= 1 })
    }
    /**
     * The design re-shaped for a horizontal (wide) or vertical (tall) block. Text is laid out again in
     * that direction; images are turned 90° (counter-clockwise for wide, so top-to-bottom text reads left-to-right).
     * Returns null when the base design already has that orientation.
     */
    private fun oriented(s: Spec, horizontal: Boolean): Pair<Spec, Boolean>? {
        val long = max(s.width, s.height); val short = min(s.width, s.height)
        val w = if (horizontal) long else short; val h = if (horizontal) short else long
        if (s.image.isNotEmpty()) {
            val rotate = if (horizontal) s.width < s.height else s.width > s.height
            return if (rotate) s.copy(width = w, height = h) to true else null
        }
        // Joining explicit rows would discard the style associated with each line.
        if (s.lineStyles.isNotEmpty() && '\n' in s.text) return s.copy(width = w, height = h) to false
        val vertical = verticalLayout(s)
        if (horizontal && !vertical && s.width >= s.height) return null
        if (!horizontal && vertical && s.width <= s.height) return null
        val text = if (horizontal) {
            if (vertical) s.text.replace("\n", "") else s.text
        } else s.text.replace("\n", "")
        return s.copy(width = w, height = h, vertical = !horizontal, text = text) to false
    }

    private fun fontFile(name: String): Path {
        require(name.isNotBlank() && '/' !in name && '\\' !in name && ':' !in name &&
            name.substringAfterLast('.', "").lowercase() in fontExtensions) { "TTF/OTF 폰트 파일명을 확인하세요." }
        val dir = if (Files.isRegularFile(fontDir.resolve(name), java.nio.file.LinkOption.NOFOLLOW_LINKS)) fontDir else legacyFonts
        return safeFile(dir, name)
    }
    private fun safeFile(folder: Path, name: String): Path {
        val base = folder.toRealPath()
        val path = base.resolve(name).toRealPath()
        require(path.parent == base && Files.isRegularFile(path)) { "지정 폴더 안의 파일만 사용 가능" }
        return path
    }
    private fun color(value: String): Int {
        require(value.matches(Regex("#[a-fA-F0-9]{6}"))) { "색상은 #RRGGBB 형식" }
        return value.substring(1).toInt(16) or (0xFF shl 24)
    }
    private const val MAX_DENSITY = 64f
    /** Unmerged pixel edges of the silhouette; the client merges runs, so its mesh is smaller than this. */

    private fun styledText(g: java.awt.Graphics2D, s: Spec, width: Int, height: Int) {
        val vertical = s.vertical && '\n' !in s.text
        val lines = if (vertical) s.text.codePoints().toArray().map { String(Character.toChars(it)) } else s.text.split('\n')
        require(lines.size <= 32 && s.lineStyles.size <= 32) { "최대 32줄" }
        if (lines.isEmpty()) return
        val fonts = mutableMapOf<String, Font>()
        val styles = lines.indices.map { s.lineStyles.getOrNull(if (vertical) 0 else it) ?: SignLineStyle() }
        val shapes = lines.mapIndexed { i, line ->
            val style = styles[i]
            style.validate()
            val base = fonts.getOrPut(style.font.ifEmpty { s.font }) {
                val file = fontFile(style.font.ifEmpty { s.font })
                require(Files.size(file) <= 16 * 1024 * 1024) { "폰트 최대 16 MiB" }
                Files.newInputStream(file).use { Font.createFont(Font.TRUETYPE_FONT, it) }
            }
            val flags = (if (style.bold) Font.BOLD else 0) or (if (style.italic) Font.ITALIC else 0)
            val glyphs = base.deriveFont(flags, 100f).createGlyphVector(g.fontRenderContext, line)
            java.awt.geom.Path2D.Double(java.awt.geom.Path2D.WIND_NON_ZERO).apply {
                if (vertical || style.charSizes.isEmpty()) {
                    append(glyphs.outline, false)
                } else {
                    // Scale around the baseline and advance by the same ratio, including spaces.
                    var pen = 0.0
                    for (n in 0 until glyphs.numGlyphs) {
                        val pos = glyphs.getGlyphPosition(n)
                        val column = line.codePointCount(0, glyphs.getGlyphCharIndex(n))
                        val factor = style.charSize(column) / 100.0
                        val tx = java.awt.geom.AffineTransform.getTranslateInstance(pen, 0.0)
                        tx.scale(factor, factor)
                        tx.translate(-pos.x, 0.0)
                        append(tx.createTransformedShape(glyphs.getGlyphOutline(n)), false)
                        pen += (glyphs.getGlyphPosition(n + 1).x - pos.x) * factor
                    }
                }
                val b = bounds2D
                if (style.underline && !b.isEmpty) append(java.awt.geom.Rectangle2D.Double(b.x, b.maxY + 4, b.width, 5.0), false)
            }
        }
        val bounds = shapes.map { it.bounds2D }
        val innerW = (width - 2).coerceAtLeast(1).toDouble()
        val innerH = (height - 2).coerceAtLeast(1).toDouble()
        val cell = innerH / lines.size
        val em = max(105.0, bounds.maxOf { it.height } + 6.0)
        // Start at the whole sign's automatic size. Allow enlarged rows to use spare
        // space, cap each row at its own width, then fit the stack as a unit.
        val auto = min(cell / em, innerW / max(1.0, bounds.maxOf { it.width }))
        val scales = styles.indices.map { i ->
            val factor = if (vertical) styles[i].charSize(i) / 100.0 else 1.0
            min(auto * styles[i].size / 100.0 * factor, innerW / max(1.0, bounds[i].width))
        }
        val total = scales.sum() * em
        val fit = min(1.0, innerH / total)
        var y = (height - total * fit) / 2
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
        for (i in lines.indices) {
            val b = bounds[i]
            val scale = scales[i] * fit
            val gap = innerW - b.width * scale
            val x = (width - innerW) / 2 + when (styles[i].align) {
                "left" -> 0.0
                "right" -> gap
                else -> gap / 2
            }
            val transform = java.awt.geom.AffineTransform.getTranslateInstance(
                x - b.x * scale, y + ((em - b.height) / 2 - b.y) * scale)
            transform.scale(scale, scale)
            g.color = Color(color(styles[i].color.ifEmpty { s.color }), true)
            g.fill(transform.createTransformedShape(shapes[i]))
            y += em * scale
        }
    }

    private fun rasterize(s: Spec, id: String = s.id, rotate: Boolean = false): SignDesign {
        require(s.id.matches(Regex("[\\p{L}\\p{N}_-]{1,64}"))) { "ID는 문자/숫자/_/- 1~64자" }
        require(s.width in 0.25f..8f && s.height in 0.25f..8f && s.depth in 0.01f..0.5f) { "크기 0.25~8, 두께 0.01~0.5 블록" }
        // Pixels per block: up to 64, longest side up to 512 px (was 32 / 128, which made letters blocky).
        val density = min(MAX_DENSITY, MAX_SIGN_SIDE / max(s.width, s.height))
        val width = max(1, (s.width * density).roundToInt()); val height = max(1, (s.height * density).roundToInt())
        val raster = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        try {
            val g = raster.createGraphics()
            try {
                if (s.image in FacilitySigns.icons) {
                    FacilitySigns.icon(g, s.image, width, height, Color(color(s.color), true))
                } else if (FacilitySigns.designs.any { it.image == s.image }) {
                    if (rotate) {
                        g.translate(0.0, height.toDouble())
                        g.rotate(-PI / 2)
                        FacilitySigns.draw(g, s.image, height, width)
                    } else FacilitySigns.draw(g, s.image, width, height)
                } else if (s.image.isNotEmpty()) {
                    val file = safeFile(root.resolve("images"), s.image)
                    require(Files.size(file) <= 8 * 1024 * 1024) { "이미지 최대 8 MiB" }
                    FileImageInputStream(file.toFile()).use { input ->
                        val readers = ImageIO.getImageReaders(input); require(readers.hasNext()) { "지원하지 않는 이미지" }
                        val reader = readers.next()
                        try {
                            reader.input = input
                            require(reader.getWidth(0) in 1..4096 && reader.getHeight(0) in 1..4096 &&
                                reader.getWidth(0).toLong() * reader.getHeight(0) <= 4 * 1024 * 1024) { "이미지 최대 변 4096px, 4메가픽셀" }
                            val source = reader.read(0)
                            try {
                                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
                                if (rotate) {
                                    g.translate(0.0, height.toDouble()); g.rotate(-PI / 2)
                                    g.drawImage(source, 0, 0, height, width, null)
                                } else g.drawImage(source, 0, 0, width, height, null)
                            } finally { source.flush() }
                        } finally { reader.dispose() }
                    }
                } else if (s.lineStyles.isNotEmpty()) {
                    require(s.text.length <= 256) { "문구는 최대 256자" }
                    styledText(g, s, width, height)
                } else {
                    require(s.text.length <= 256) { "문구는 최대 256자" }
                    val file = fontFile(s.font)
                    require(Files.size(file) <= 16 * 1024 * 1024) { "폰트 최대 16 MiB" }
                    val base = Files.newInputStream(file).use { Font.createFont(Font.TRUETYPE_FONT, it) }
                    val lines = if (s.vertical && !s.text.contains('\n')) s.text.codePoints().toArray().map { String(Character.toChars(it)) } else s.text.split('\n')
                    require(lines.size <= 32) { "최대 32줄" }
                    val cell = height.toFloat() / lines.size
                    val initial = base.deriveFont(cell * 0.95f)
                    val bounds = lines.map { initial.createGlyphVector(g.fontRenderContext, it).visualBounds }
                    val scale = min(1.0, min((width - 2).coerceAtLeast(1) / max(1.0, bounds.maxOf { it.width }),
                        (cell - 2).coerceAtLeast(1f) / max(1.0, bounds.maxOf { it.height })))
                    g.font = initial.deriveFont((initial.size2D * scale).toFloat())
                    g.color = Color(color(s.color), true)
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF)
                    lines.forEachIndexed { index, line ->
                        val glyphs = g.font.createGlyphVector(g.fontRenderContext, line)
                        val box = glyphs.visualBounds
                        g.drawGlyphVector(glyphs, ((width - box.width) / 2 - box.x).toFloat(),
                            (index * cell + (cell - box.height) / 2 - box.y).toFloat())
                    }
                }
            } finally { g.dispose() }
            val key = if (s.keyColor.isEmpty()) null else color(s.keyColor) and 0xFFFFFF
            for (y in 0 until height) for (x in 0 until width) {
                val pixel = raster.getRGB(x, y)
                raster.setRGB(x, y, if ((pixel ushr 24) < 128 || (key != null && (pixel and 0xFFFFFF) == key)) 0 else pixel or (0xFF shl 24))
            }
            // Keep silhouette complexity bounded before sending it to clients.
            fun solid(x: Int, y: Int) = x in 0 until width && y in 0 until height && (raster.getRGB(x, y) ushr 24) >= 128
            var edges = 0
            for (y in 0 until height) for (x in 0 until width) if (solid(x, y)) {
                if (!solid(x-1,y)) edges++; if (!solid(x+1,y)) edges++
                if (!solid(x,y-1)) edges++; if (!solid(x,y+1)) edges++
            }
            require(edges <= MAX_SIGN_EDGES) { "이미지 윤곽이 너무 복잡합니다. 투명한 점을 줄이거나 단순한 그림을 사용하세요." }
            val png = ByteArrayOutputStream().use { output -> check(ImageIO.write(raster, "PNG", output)); output.toByteArray() }
            validateSignPng(png)
            return SignDesign(id, s.width, s.height, s.depth, s.board, color(s.boardColor), s.emissive, png)
        } finally { raster.flush() }
    }
    override fun registerCommands(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(Commands.literal("signboard").requires { it.hasPermission(2) }
            .then(Commands.literal("list").executes { ctx ->
                ctx.source.sendSuccess({ Component.literal("간판 디자인: " + designIds().joinToString()) }, false); 1
            })
            .then(Commands.argument("pos", BlockPosArgument.blockPos())
                .then(Commands.literal("orientation").then(Commands.argument("orientation", StringArgumentType.word())
                    .suggests { _, builder -> SharedSuggestionProvider.suggest(SignBoardEntity.ORIENTATIONS, builder) }
                    .executes { ctx ->
                        val value = StringArgumentType.getString(ctx, "orientation")
                        val entity = ctx.source.level.getBlockEntity(BlockPosArgument.getLoadedBlockPos(ctx, "pos")) as? SignBoardEntity
                        if (entity == null || value !in SignBoardEntity.ORIENTATIONS) {
                            ctx.source.sendFailure(Component.literal("간판 블록 위치와 방향(auto/horizontal/vertical)을 확인하세요.")); 0
                        } else { entity.setOrientation(value); ctx.source.sendSuccess({ Component.literal("간판 방향: $value") }, true); 1 }
                    }))
                .then(Commands.argument("design", StringArgumentType.string())
                    .suggests { _, builder -> SharedSuggestionProvider.suggest(designIds(), builder) }
                    .executes { ctx ->
                        val id = StringArgumentType.getString(ctx, "design")
                        val pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos")
                        val entity = ctx.source.level.getBlockEntity(pos) as? SignBoardEntity
                        if (entity == null || id !in designIds()) {
                            ctx.source.sendFailure(Component.literal("간판 블록 위치와 디자인 ID를 확인하세요. /wm signboard list")); 0
                        } else {
                            val local = entity.localSpec()
                            if (local == null) entity.setDesign(id)
                            else entity.setLocal(spec(id)!!.copy(text = local.text), entity.orientation(), entity.board(), entity.boardColor())
                            ctx.source.sendSuccess({ Component.literal("간판 디자인: $id") }, true); 1
                        }
                    })))
    }
}
