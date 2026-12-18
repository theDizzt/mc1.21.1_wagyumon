package com.wagyumon.client.music

import com.wagyumon.feature.music.LoopTimeline
import net.minecraft.client.sounds.JOrbisAudioStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.*
import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.abs

/** One worker owns the temporary PCM file and the output device. UI commands invalidate queued playback. */
internal class WaveAudio : AutoCloseable {
    data class Wave(val frames: Long, val format: AudioFormat, val peaks: IntArray) {
        val rate = format.frameRate.toInt()
    }
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Wagyumon waveform").apply { isDaemon = true }
    }
    private var pcm: FileChannel? = null
    @Volatile private var closed = false
    @Volatile private var generation = 0
    @Volatile var wave: Wave? = null
        private set
    @Volatile var message = ""
    @Volatile var gain = 0f
    @Volatile var position = 0L
    @Volatile var playing = false
        private set

    fun decode(path: Path) = worker.execute {
        try {
            Files.newInputStream(path).use { input ->
                JOrbisAudioStream(input).use { stream ->
                    val format = stream.format
                    require(format.sampleSizeInBits == 16 && format.channels in 1..2 && format.frameRate > 0)
                    val file = Files.createTempFile("wagyumon-wave-", ".pcm")
                    val channel = try { FileChannel.open(file, READ, WRITE, DELETE_ON_CLOSE) }
                        catch (e: Exception) { Files.deleteIfExists(file); throw e }
                    pcm = channel
                    val peaks = ArrayList<Int>()
                    var frames = 0L
                    var peak = 0
                    while (!closed) {
                        val buffer = stream.read(65536)
                        if (!buffer.hasRemaining()) break
                        require(channel.position() + buffer.remaining() <= 256L * 1024 * 1024) { "디코딩 크기 256 MiB 초과" }
                        val samples = buffer.duplicate().order(if (format.isBigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
                        while (samples.remaining() >= format.frameSize) {
                            repeat(format.channels) { peak = maxOf(peak, abs(samples.short.toInt())) }
                            if (++frames % 64 == 0L) { peaks.add(peak); peak = 0 }
                        }
                        while (buffer.hasRemaining()) channel.write(buffer)
                        message = "파형 분석 중  ${frames / format.frameRate.toInt()}초"
                    }
                    if (closed) return@execute
                    require(frames > 0) { "빈 음원" }
                    if (frames % 64 != 0L) peaks.add(peak)
                    message = ""
                    wave = Wave(frames, format, peaks.toIntArray())
                }
            }
        } catch (e: Exception) { message = "음원 분석 실패 · ${e.message}" }
    }

    fun stop() { generation++; playing = false }

    fun play(timeline: LoopTimeline) {
        val data = wave ?: return
        val token = ++generation
        playing = true
        message = ""
        position = timeline.from
        worker.execute {
            if (generation != token) return@execute
            try {
                val file = checkNotNull(pcm)
                val format = data.format
                val size = format.frameSize
                val chunk = ByteBuffer.allocate(maxOf(1, data.rate / 100) * size)
                    .order(if (format.isBigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
                AudioSystem.getSourceDataLine(format).use { line ->
                    line.open(format, chunk.capacity() * 5)
                    line.start()
                    var sent = 0L
                    while (token == generation) {
                        chunk.clear()
                        while (chunk.hasRemaining()) {
                            val frame = timeline.frame(sent)
                            if (frame == timeline.end) break
                            val bytes = minOf(chunk.remaining().toLong(), (timeline.end - frame) * size).toInt()
                            chunk.limit(chunk.position() + bytes)
                            file.position(frame * size)
                            while (chunk.hasRemaining()) check(file.read(chunk) > 0)
                            chunk.limit(chunk.capacity())
                            sent += bytes / size
                        }
                        if (chunk.position() == 0) {
                            line.drain()
                            if (token == generation) position = timeline.end
                            break
                        }
                        val volume = gain.coerceIn(0f, 1f)
                        for (i in 0 until chunk.position() step 2)
                            chunk.putShort(i, (chunk.getShort(i) * volume).toInt().toShort())
                        if (generation != token) break
                        line.write(chunk.array(), 0, chunk.position())
                        if (token == generation) position = timeline.frame(line.longFramePosition)
                    }
                    line.stop()
                    line.flush()
                }
            } catch (e: Exception) {
                if (token == generation) message = "미리듣기 실패 · ${e.message}"
            } finally { if (token == generation) playing = false }
        }
    }

    override fun close() {
        closed = true
        stop()
        worker.execute { pcm?.close() }
        worker.shutdown()
    }
}
