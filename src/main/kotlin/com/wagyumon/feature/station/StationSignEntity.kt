package com.wagyumon.feature.station

import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState

data class Station(val name: String, val number: String, val english: String, val hanja: String, val color: Int)

data class EntranceRoute(val number: String, val line: String, val english: String, val color: Int)

data class SignPlacement(val width: Float, val height: Float = 1f, val horizontal: Float = 0f,
                         val elevation: Float = 0f, val gap: Float = 0f)

class StationSignEntity(pos: BlockPos, state: BlockState) : BlockEntity(StationSigns.ENTITY, pos, state) {
    companion object {
        const val MAX_ROUTES = 5
        val defaults = listOf(
            Station("사상", "K000", "Sasang", "沙上", 0x808080),
            Station("부전", "K001", "Bujeon", "釜田", 0x808080),
            Station("남문구", "K002", "Nammungu", "南門口", 0x808080),
        )
    }

    private val initialStations = if (state.block === StationSigns.ENTRANCE)
        defaults.toMutableList().apply { this[1] = Station("지축", "319", "Jichuk", "紙杻", 0x188DBE) }
    else defaults
    var stations: List<Station> = initialStations
        private set
    var leftward = false
        private set
    val entrance get() = blockState.block === StationSigns.ENTRANCE
    private val defaultPlacement = SignPlacement(if (state.block === StationSigns.ENTRANCE) 5f else 3f)
    var placement = defaultPlacement
        private set
    var line = "1호선"
        private set
    var lineEnglish = "Line 1"
        private set
    var extraRoutes: List<EntranceRoute> = emptyList()
        private set

    private fun sortRoutes() {
        if (!entrance || extraRoutes.isEmpty()) return
        val current = stations[1]
        val first = EntranceRoute(current.number, line, lineEnglish, current.color)
        val routes = (listOf(first) + extraRoutes)
            .filterNot { it.number.isBlank() && it.line.isBlank() && it.english.isBlank() }
            .sortedBy { StationLine.order(it.number, it.line) }
        val primary = routes.firstOrNull() ?: return
        stations = stations.toMutableList().apply {
            this[1] = current.copy(number = primary.number, color = primary.color)
        }
        line = primary.line
        lineEnglish = primary.english
        extraRoutes = routes.drop(1)
    }

    fun update(values: List<Station>, left: Boolean, layout: SignPlacement, route: String = line, english: String = lineEnglish, extras: List<EntranceRoute> = extraRoutes) {
        placement = layout
        line = route
        lineEnglish = english
        extraRoutes = extras.take(MAX_ROUTES - 1)
        stations = values
        sortRoutes()
        leftward = left
        setChanged()
        level?.sendBlockUpdated(blockPos, blockState, blockState, 3)
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        tag.putBoolean("Entrance", entrance)
        tag.putBoolean("Leftward", leftward)
        tag.putFloat("Width", placement.width)
        tag.putFloat("Height", placement.height)
        tag.putFloat("Horizontal", placement.horizontal)
        tag.putFloat("Elevation", placement.elevation)
        tag.putFloat("WallGap", placement.gap)
        tag.putString("Line", line)
        tag.putString("LineEnglish", lineEnglish)
        extraRoutes.forEachIndexed { i, route ->
            tag.put("Route$i", CompoundTag().apply {
                putString("Number", route.number)
                putString("Line", route.line)
                putString("English", route.english)
                putInt("Color", route.color)
            })
        }
        stations.forEachIndexed { i, s ->
            tag.put("Station$i", CompoundTag().apply {
                putString("Name", s.name)
                putString("Number", s.number)
                putString("English", s.english)
                putString("Hanja", s.hanja)
                putInt("Color", s.color)
            })
        }
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        leftward = tag.getBoolean("Leftward")
        fun read(key: String, fallback: Float, range: ClosedFloatingPointRange<Float>) =
            if (tag.contains(key, 99)) tag.getFloat(key).takeIf { it in range } ?: fallback else fallback
        placement = SignPlacement(read("Width", defaultPlacement.width, 0.25f..16f), read("Height", 1f, 0.25f..16f),
            read("Horizontal", 0f, -4f..4f), read("Elevation", 0f, -4f..4f), read("WallGap", 0f, 0f..0.75f))
        if (tag.contains("Line")) line = tag.getString("Line").take(40)
        if (tag.contains("LineEnglish")) lineEnglish = tag.getString("LineEnglish").take(40)
        extraRoutes = (0 until MAX_ROUTES - 1).mapNotNull { i ->
            if (!tag.contains("Route$i", 10)) null else tag.getCompound("Route$i").run {
                EntranceRoute(getString("Number").take(10), getString("Line").take(40),
                    getString("English").take(40), getInt("Color") and 0xFFFFFF)
            }
        }
        stations = initialStations.mapIndexed { i, fallback ->
            if (!tag.contains("Station$i")) fallback else tag.getCompound("Station$i").run {
                Station(getString("Name").take(40), getString("Number").take(10),
                    getString("English").take(40), getString("Hanja").take(40), getInt("Color") and 0xFFFFFF)
            }
        }
        sortRoutes()
    }

    override fun getUpdateTag(registries: HolderLookup.Provider) = saveWithoutMetadata(registries)
    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)
}
