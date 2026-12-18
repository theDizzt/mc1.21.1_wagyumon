package com.wagyumon.feature.music

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class MusicPreloadTest {
    @Test fun priorityAndBundledFiles() {
        val files = linkedMapOf("region" to 20, "wild" to 10, "town" to 20, "other" to 10)
        assertEquals(listOf("region", "wild"), preloadPlan(files, 30, emptySet()).keys.toList())
        assertEquals(listOf("region", "wild", "town"), preloadPlan(files, 30, setOf("region")).keys.toList())
        assertEquals(files, preloadPlan(files, 0, files.keys))
    }

    @Test fun onlyVerifiedFilesCanSkipDownload(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) {
        val audio = "OggS-audio".toByteArray()
        val hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(audio))
        val pack = dir.resolve("pack.ogg")
        val cache = dir.resolve("cache.ogg")
        assertNull(AudioFiles.verified(hash, pack, cache))
        java.nio.file.Files.write(pack, audio)
        assertEquals(pack, AudioFiles.verified(hash, pack, cache))
        assertNull(AudioFiles.verified("0".repeat(64), pack, cache))
        java.nio.file.Files.writeString(pack, "OggS-broken")
        assertNull(AudioFiles.verified(hash, pack, cache))
        java.nio.file.Files.write(cache, audio)
        assertEquals(cache, AudioFiles.verified(hash, pack, cache))
    }

    @Test fun budgetAndRate() {
        MusicPreload().validate()
        assertEquals(52428, MusicPreload().playerBytesPerTick)
        assertEquals(419430, MusicPreload().globalBytesPerTick)
        assertThrows<IllegalArgumentException> { MusicPreload(cacheSizeMiB = 0).validate() }
        assertThrows<IllegalArgumentException> { MusicPreload(downloadSpeedKiB = -1).validate() }
    }
}
