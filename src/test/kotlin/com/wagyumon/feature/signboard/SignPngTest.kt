package com.wagyumon.feature.signboard

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class SignPngTest {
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
