package com.wagyumon.client.statue

import com.mojang.blaze3d.platform.NativeImage
import com.wagyumon.Wagyumon
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation

/**
 * 석상 재질 텍스처를 포켓몬 텍스처 모양대로 잘라 만든다.
 *
 * 재질(돌·대리석 등) 텍스처를 그대로 씌우면 포켓몬 텍스처에서 투명한 곳(날개 막 사이, 평소 숨겨진 파츠 등)까지
 * 꽉 칠해져 커다란 판처럼 보인다. 그래서 포켓몬 텍스처의 알파를 그대로 쓰고, 색만 재질로 바꾼다.
 * 원래 텍스처의 밝기를 약하게 섞어 무늬·윤곽이 조각처럼 남게 한다.
 */
object StatueMaterials {
    private val cache = HashMap<Pair<ResourceLocation, ResourceLocation>, ResourceLocation?>()
    private var counter = 0

    /** 만들 수 없으면(텍스처를 못 읽음) null → 호출한 쪽은 원래 재질 텍스처를 쓴다. */
    fun masked(species: ResourceLocation, material: ResourceLocation): ResourceLocation? {
        // 실패(null)도 기억해 매 프레임 다시 읽지 않는다.
        val key = species to material
        if (key in cache) return cache[key]
        return build(species, material).also { cache[key] = it }
    }

    private fun build(species: ResourceLocation, material: ResourceLocation): ResourceLocation? {
        return try {
            val manager = Minecraft.getInstance().resourceManager
            val source = manager.getResource(species).orElse(null)?.open()?.use { NativeImage.read(NativeImage.Format.RGBA, it) } ?: return null
            val stone = manager.getResource(material).orElse(null)?.open()?.use { NativeImage.read(NativeImage.Format.RGBA, it) }
            if (stone == null) { source.close(); return null }
            val w = source.width; val h = source.height
            val out = NativeImage(w, h, true)
            // 재질은 블록 텍스처(16×16)를 포켓몬 텍스처 전체에 늘려 쓴다 (기존 UV 방식과 같은 모양).
            for (y in 0 until h) for (x in 0 until w) {
                val src = source.getPixelRGBA(x, y) // ABGR
                val alpha = src ushr 24 and 0xFF
                if (alpha < 26) { out.setPixelRGBA(x, y, 0); continue }
                val mat = stone.getPixelRGBA(x * stone.width / w, y * stone.height / h)
                val lum = ((src and 0xFF) * 0.299 + (src ushr 8 and 0xFF) * 0.587 + (src ushr 16 and 0xFF) * 0.114) / 255.0
                val shade = 0.78 + 0.32 * lum
                fun ch(shift: Int) = ((mat ushr shift and 0xFF) * shade).toInt().coerceIn(0, 255)
                out.setPixelRGBA(x, y, (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0))
            }
            source.close(); stone.close()
            val id = Wagyumon.id("statue_material/m${counter++}")
            Minecraft.getInstance().textureManager.register(id, DynamicTexture(out))
            id
        } catch (e: Exception) {
            Wagyumon.LOGGER.warn("석상 재질 텍스처를 만들 수 없습니다: {} + {}", species, material, e)
            null
        }
    }

    /** 리소스팩이 바뀌면 다시 만든다. */
    fun clear() {
        val textures = Minecraft.getInstance().textureManager
        cache.values.filterNotNull().forEach(textures::release)
        cache.clear()
    }
}
