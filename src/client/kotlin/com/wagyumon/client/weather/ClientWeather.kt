package com.wagyumon.client.weather

import com.wagyumon.client.network.WagyumonClientNetwork
import com.wagyumon.feature.weather.RegionWeatherPayload
import com.wagyumon.feature.weather.WeatherType
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.Minecraft
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.util.Mth
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.levelgen.Heightmap
import org.joml.Vector3f
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * 서버가 보낸 영역 날씨를 화면에 그린다 (월드 날씨는 바꾸지 않음).
 *
 * 영역 날씨와 월드 날씨를 [blend] 로 섞는다: 0 = 월드 날씨, 1 = 영역 날씨. 약 2.5초에 걸쳐 바뀌고,
 * 날씨 종류가 바뀔 때는 이전 날씨가 먼저 사라진 뒤 새 날씨가 나타난다.
 * - 비/뇌우/눈: 비·천둥 세기([rainLevel], [thunderLevel])와 강수 종류([precipitation])를 바꾼다 (LevelWeatherMixin, LevelRendererWeatherMixin)
 * - 안개/모래바람: 시야 거리와 안개 색을 바꾼다 (FogRendererWeatherMixin), 모래바람은 모래 입자도 날린다.
 */
object ClientWeather {
    private const val STEP = 0.02f
    private val SAND = Vector3f(0.86f, 0.73f, 0.50f)

    private var target: WeatherType? = null
    private var shown: WeatherType? = null
    private var blend = 0f
    private var oBlend = 0f

    fun register() {
        BattleWeatherHud.register()
        WagyumonClientNetwork.receive(RegionWeatherPayload.TYPE) { payload, _ -> target = WeatherType.byId(payload.weather) }
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> target = null; shown = null; blend = 0f; oBlend = 0f }
    }

    private fun tick(client: Minecraft) {
        if (client.isPaused) return
        oBlend = blend
        if (target != shown) {
            blend = max(0f, blend - STEP)
            if (blend == 0f) shown = target
        } else if (shown != null) {
            blend = min(1f, blend + STEP)
        }
        if (blend > 0.05f) when (shown) {
            WeatherType.SANDSTORM -> sandParticles(client)
            WeatherType.HEAT -> volcanicParticles(client, false)
            WeatherType.ASH -> volcanicParticles(client, true)
            else -> Unit
        }
    }

    private fun amount(partialTick: Float) = if (shown == null) 0f else Mth.lerp(partialTick, oBlend, blend)

    @JvmStatic
    fun rainLevel(original: Float, partialTick: Float): Float {
        val b = amount(partialTick)
        if (b <= 0f) return original
        val wanted = if (shown?.raining == true) 1f else 0f
        return Mth.lerp(b, original, wanted)
    }

    @JvmStatic
    fun thunderLevel(original: Float, partialTick: Float): Float {
        val b = amount(partialTick)
        if (b <= 0f) return original
        val wanted = if (shown?.thundering == true) 1f else 0f
        return Mth.lerp(b, original, wanted)
    }

    /** 비가 안 오는 바이옴(사막 등)에서도 영역 비가 보이고, 따뜻한 곳에서도 영역 눈이 보이게 한다. */
    @JvmStatic
    fun precipitation(original: Biome.Precipitation): Biome.Precipitation {
        if (blend <= 0f) return original
        return when (shown) {
            WeatherType.RAIN, WeatherType.THUNDER -> Biome.Precipitation.RAIN
            WeatherType.SNOW -> Biome.Precipitation.SNOW
            else -> original
        }
    }

    /** 안개/모래바람 세기 0..1. */
    @JvmStatic
    fun fogStrength(partialTick: Float): Float = when (shown) {
        WeatherType.FOG, WeatherType.SANDSTORM, WeatherType.ASH -> amount(partialTick)
        WeatherType.HEAT -> amount(partialTick) * 0.55f
        else -> 0f
    }

    /** 시야 끝 거리 (블록). */
    @JvmStatic
    fun fogEnd(): Float = when (shown) {
        WeatherType.SANDSTORM -> 14f
        WeatherType.ASH -> 36f
        WeatherType.HEAT -> 58f
        else -> 22f
    }

    @JvmStatic
    fun fogColor(): FloatArray = when (shown) {
        WeatherType.SANDSTORM -> floatArrayOf(0.80f, 0.66f, 0.44f)
        WeatherType.HEAT -> floatArrayOf(1.0f, 0.47f, 0.18f)
        WeatherType.ASH -> floatArrayOf(0.42f, 0.39f, 0.40f)
        else -> floatArrayOf(0.74f, 0.76f, 0.80f)
    }

    private fun volcanicParticles(client: Minecraft, ash: Boolean) {
        val player = client.player ?: return
        val level = client.level ?: return
        val random = level.random
        repeat(((if (ash) 14 else 4) * blend).toInt()) {
            val x = player.x + (random.nextDouble() - 0.5) * 22
            val z = player.z + (random.nextDouble() - 0.5) * 22
            if (ash) {
                val y = player.eyeY + random.nextDouble() * 7 - 1
                if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, floor(x).toInt(), floor(z).toInt()) > y) return@repeat
                val flake = if (random.nextInt(4) == 0) ParticleTypes.WHITE_ASH else ParticleTypes.ASH
                level.addParticle(flake, x, y, z, 0.06, -0.045, 0.015)
            } else {
                val y = player.y + random.nextDouble() * 3 - 0.5
                val ember = if (random.nextInt(4) == 0) ParticleTypes.SMALL_FLAME else ParticleTypes.SMOKE
                level.addParticle(ember, x, y, z, 0.004, 0.045 + random.nextDouble() * 0.04, 0.0)
            }
        }
    }

    private fun sandParticles(client: Minecraft) {
        val player = client.player ?: return
        val level = client.level ?: return
        val random = level.random
        repeat((16 * blend).toInt()) {
            val x = player.x + (random.nextDouble() - 0.5) * 28
            val z = player.z + (random.nextDouble() - 0.5) * 28
            val y = player.eyeY + (random.nextDouble() - 0.4) * 8
            // Only out in the open: skip spots under a roof.
            if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, floor(x).toInt(), floor(z).toInt()) > y) return@repeat
            level.addParticle(DustParticleOptions(SAND, 1.4f + random.nextFloat()), x, y, z, 0.8, -0.02, 0.3)
        }
    }
}
