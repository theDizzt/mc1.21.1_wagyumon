package com.wagyumon.feature.signboard

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SignPngTest {
    @Test fun bundledKoreanFontsLoadAndDisplaySignText() {
        for (file in listOf("gochang_pansori.ttf", "busan_dandi_myeongjo_b.ttf")) {
            val stream = requireNotNull(javaClass.getResourceAsStream("/data/wagyumon/sign_fonts/$file"))
            val font = stream.use { java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, it) }
            org.junit.jupiter.api.Assertions.assertEquals(-1, font.canDisplayUpTo("와규마트 123"), file)
        }
    }

    private fun png(w: Int, h: Int) = ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB), "png", it)
    }.toByteArray()

    @Test fun acceptsServerSignSizes() {
        validateSignPng(png(64, 256))
        validateSignPng(png(192, 64))
        validateSignPng(png(512, 512))
    }

    @Test fun rejectsOversizedAndTruncatedHeaders() {
        assertThrows<IllegalArgumentException> { validateSignPng(png(513, 1)) }
        assertThrows<IllegalArgumentException> { validateSignPng(png(1, 513)) }
        assertThrows<IllegalArgumentException> { validateSignPng(ByteArray(8)) }
    }
}
