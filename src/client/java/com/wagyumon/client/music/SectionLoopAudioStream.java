package com.wagyumon.client.music;

import net.minecraft.client.sounds.AudioStream;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Plays [0,end) once, then repeats [start,end) on PCM frame boundaries in the same
 * OpenAL stream. Only the loop section is spooled; long intros are never retained.
 * Disk-backed PCM avoids repeated Vorbis decoding/seeking and large heap allocations.
 */
public final class SectionLoopAudioStream implements AudioStream {
    private static final long MAX_CACHE_BYTES = 256L * 1024 * 1024;
    private final AudioFormat format;
    private final int frameSize;
    private final long startByte;
    private final long endByte;
    private final Path cachePath;
    private final FileChannel cache;
    private AudioStream source;
    private ByteBuffer pending;
    private long sourcePosition;
    private long cachedBytes;
    private long replayPosition;
    private boolean replay;
    private boolean closed;

    /** Takes ownership of source, including when construction fails. */
    public SectionLoopAudioStream(AudioStream source, double startSeconds, double endSeconds) throws IOException {
        this.source = source;
        Path temporary = null;
        try {
            format = source.getFormat();
            frameSize = format.getFrameSize();
            if (frameSize <= 0 || !Float.isFinite(format.getFrameRate()) || format.getFrameRate() <= 0) {
                throw new IOException("Invalid PCM format for section loop");
            }
            startByte = frameOffset(startSeconds);
            endByte = frameOffset(endSeconds);
            if (endByte <= startByte || endByte - startByte > MAX_CACHE_BYTES) {
                throw new IOException("Loop section must contain at least one PCM frame and fit in 256 MiB");
            }
            temporary = Files.createTempFile("wagyumon-loop-", ".pcm");
            cache = FileChannel.open(temporary, StandardOpenOption.READ, StandardOpenOption.WRITE,
                    StandardOpenOption.DELETE_ON_CLOSE);
            cachePath = temporary;
        } catch (IOException | RuntimeException error) {
            try { source.close(); } catch (IOException closeError) { error.addSuppressed(closeError); }
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException closeError) { error.addSuppressed(closeError); }
            }
            throw error;
        }
    }

    private long frameOffset(double seconds) throws IOException {
        double frames = seconds * format.getFrameRate();
        if (!Double.isFinite(frames) || frames < 0 || frames >= Long.MAX_VALUE / frameSize) {
            throw new IOException("Loop timestamp is outside the supported PCM range");
        }
        try { return Math.multiplyExact(Math.round(frames), frameSize); }
        catch (ArithmeticException error) { throw new IOException("Loop timestamp overflow", error); }
    }

    @Override public AudioFormat getFormat() { return format; }

    @Override public ByteBuffer read(int requestedBytes) throws IOException {
        if (closed) throw new IOException("Section loop stream is closed");
        if (requestedBytes <= 0) return BufferUtils.createByteBuffer(0);
        int bytes = Math.max(frameSize, requestedBytes - requestedBytes % frameSize);
        ByteBuffer output = BufferUtils.createByteBuffer(bytes);
        while (output.hasRemaining()) {
            if (replay) {
                if (pending == null || !pending.hasRemaining()) {
                    if (pending != null && cachedBytes <= 64 * 1024) {
                        pending.rewind(); // Tiny loops never perform a disk read per frame.
                    } else {
                        int count = (int) Math.min(64 * 1024, cachedBytes - replayPosition);
                        pending = BufferUtils.createByteBuffer(count);
                        while (pending.hasRemaining()) {
                            int read = cache.read(pending, replayPosition);
                            if (read <= 0) throw new IOException("Could not read loop PCM cache");
                            replayPosition += read;
                        }
                        pending.flip();
                        if (replayPosition == cachedBytes) replayPosition = 0;
                    }
                }
                int count = Math.min(output.remaining(), pending.remaining());
                int limit = pending.limit();
                pending.limit(pending.position() + count);
                output.put(pending);
                pending.limit(limit);
                continue;
            }

            if (sourcePosition == endByte) {
                if (cachedBytes != endByte - startByte) throw new IOException("Incomplete loop PCM cache");
                AudioStream finishedSource = source;
                source = null;
                finishedSource.close();
                pending = null;
                replay = true;
                continue;
            }
            if (pending == null || !pending.hasRemaining()) {
                // Vorbis reads may return more than requested. Preserve the remainder.
                pending = source.read(Math.min(64 * 1024, bytes));
                if (pending == null || !pending.hasRemaining()) {
                    throw new IOException("loopEndSeconds exceeds the audio duration");
                }
                if (pending.remaining() % frameSize != 0) throw new IOException("Incomplete PCM frame");
            }
            int count = (int) Math.min(Math.min(output.remaining(), pending.remaining()), endByte - sourcePosition);
            int cacheFrom = (int) Math.max(0, Math.min(count, startByte - sourcePosition));
            if (cacheFrom < count) {
                ByteBuffer portion = pending.duplicate();
                portion.limit(pending.position() + count);
                portion.position(pending.position() + cacheFrom);
                while (portion.hasRemaining()) {
                    int written = cache.write(portion, cachedBytes);
                    if (written <= 0) throw new IOException("Could not write loop PCM cache");
                    cachedBytes += written;
                }
            }
            int limit = pending.limit();
            pending.limit(pending.position() + count);
            output.put(pending);
            pending.limit(limit);
            sourcePosition += count;
        }
        return output.flip();
    }

    @Override public void close() throws IOException {
        if (closed) return;
        closed = true;
        pending = null;
        try {
            if (source != null) source.close();
        } finally {
            source = null;
            try { cache.close(); }
            finally { Files.deleteIfExists(cachePath); }
        }
    }
}
