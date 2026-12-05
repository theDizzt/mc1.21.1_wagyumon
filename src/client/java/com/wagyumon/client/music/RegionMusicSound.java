package com.wagyumon.client.music;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.LoopingAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.io.IOException;
import javax.sound.sampled.AudioFormat;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Non-positional MUSIC-channel audio. Local OGG streams bypass resource packs entirely. */
public final class RegionMusicSound extends AbstractTickableSoundInstance {
    private final Path file;
    private final float targetVolume;
    private final int fadeTicks;
    private final double loopStartSeconds;
    private final double loopEndSeconds;
    private int age;
    private int fadeOutRemaining = -1;
    private int fadeOutLength;
    private float fadeOutVolume;
    private volatile boolean streamFailed;

    public RegionMusicSound(ResourceLocation event, Path file, float volume, int fadeTicks, boolean loop,
                            double loopStartSeconds, double loopEndSeconds) {
        super(SoundEvent.createVariableRangeEvent(event), SoundSource.MUSIC, RandomSource.create());
        this.file = file;
        this.targetVolume = volume;
        this.fadeTicks = fadeTicks;
        this.loopStartSeconds = loopStartSeconds;
        this.loopEndSeconds = loopEndSeconds;
        this.volume = fadeTicks == 0 ? volume : 0;
        this.pitch = 1;
        this.looping = loop;
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
    }

    @Override public boolean canStartSilent() { return true; }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        if (file == null) return super.resolve(manager);
        sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1,
                Sound.Type.FILE, true, false, 16);
        WeighedSoundEvents event = new WeighedSoundEvents(location, null);
        event.addSound(sound);
        return event;
    }

    @Override public CompletableFuture<AudioStream> getAudioStream(
            SoundBufferLibrary library, ResourceLocation path, boolean repeat) {
        if (file == null) return library.getStream(path, repeat);
        return CompletableFuture.<AudioStream>supplyAsync(() -> {
            try {
                var input = Files.newInputStream(file);
                try {
                    if (repeat && loopEndSeconds > 0) {
                        return new SectionLoopAudioStream(new JOrbisAudioStream(input), loopStartSeconds, loopEndSeconds);
                    }
                    return repeat ? new LoopingAudioStream(JOrbisAudioStream::new, input) : new JOrbisAudioStream(input);
                } catch (Exception error) {
                    input.close();
                    throw error;
                }
            } catch (Exception error) {
                throw new CompletionException(error);
            }
        }).thenApply(this::monitorFailures)
                .whenComplete((stream, error) -> { if (error != null) streamFailed = true; });
    }

    // Errors such as an end point beyond EOF happen during reads, after the future completed.
    private AudioStream monitorFailures(AudioStream delegate) {
        return new AudioStream() {
            @Override public AudioFormat getFormat() { return delegate.getFormat(); }
            @Override public ByteBuffer read(int bytes) throws IOException {
                try { return delegate.read(bytes); }
                catch (IOException | RuntimeException error) { streamFailed = true; throw error; }
            }
            @Override public void close() throws IOException { delegate.close(); }
        };
    }

    public boolean hasStreamFailed() { return streamFailed; }

    public void fadeOut(int ticks) {
        if (fadeOutRemaining >= 0) return;
        if (ticks <= 0) { stop(); return; }
        fadeOutLength = ticks;
        fadeOutRemaining = ticks;
        fadeOutVolume = volume;
    }

    @Override public void tick() {
        if (streamFailed) { stop(); return; }
        if (fadeOutRemaining >= 0) {
            volume = fadeOutVolume * (--fadeOutRemaining / (float) fadeOutLength);
            if (fadeOutRemaining <= 0) stop();
        } else {
            age++;
            volume = targetVolume * (fadeTicks == 0 ? 1 : Math.min(1, age / (float) fadeTicks));
        }
    }
}
