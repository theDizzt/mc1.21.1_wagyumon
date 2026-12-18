package com.wagyumon.feature.music

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat

object AudioFiles {
    /** A damaged bundle must not mask a valid replacement in the downloaded cache. */
    fun verified(hash: String, bundle: Path, cache: Path): Path? =
        listOf(bundle, cache).firstOrNull { path ->
            runCatching {
                Files.isRegularFile(path) && Files.size(path) in 4..MAX_AUDIO_BYTES.toLong() && digest(path) == hash
            }.getOrDefault(false)
        }

    private fun digest(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(64 * 1024)
            var size = input.read(buffer)
            while (size >= 0) { digest.update(buffer, 0, size); size = input.read(buffer) }
        }
        return HexFormat.of().formatHex(digest.digest())
    }
}
