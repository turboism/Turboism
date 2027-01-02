package dev.turboism.adapter.cubism.command.lipsync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class OfflineWavLipSyncSamplerTest {

    @TempDir
    Path tempDir;

    @Test
    void preSamplesStereoAndMonoPcmWavsDeterministicallyAndMatchesFastAndFallbackLookups() throws Exception {
        final Path stereoWav = writePcmWav(tempDir.resolve("stereo.wav"), 44100f, 2, 1.5, 360.0, true);
        final Path silenceWav = writePcmWav(tempDir.resolve("silence.wav"), 44100f, 1, 1.0, 0.0, false);

        final OfflineWavLipSyncSampler.PreSampledAudio stereo =
                OfflineWavLipSyncSampler.decodeAndPreSample(stereoWav.toFile(), 30.0, true);
        assertTrue(stereo.offlineSampled());
        assertTrue(stereo.levels60Hz().length >= 90);

        boolean hasActiveLevel = false;
        for (int frame = 0; frame <= 40; frame += 2) {
            final double fastPath = stereo.levelAt(frame, 0, 0, 30.0);
            final double tablePath = OfflineWavLipSyncSampler.level01(stereo.levels60Hz(), frame / 30.0);
            assertEquals(tablePath, fastPath, "Even-frame fast path must match 60 Hz table lookup bit-for-bit");
            assertTrue(fastPath >= 0.0 && fastPath <= 1.0);
            if (fastPath > 0.1) {
                hasActiveLevel = true;
            }
        }
        assertTrue(hasActiveLevel);

        // Non-zero trackStart or different FPS falls back to the 60 Hz table cleanly
        final double shifted = stereo.levelAt(10, 4, 2, 24.0);
        assertEquals(OfflineWavLipSyncSampler.level01(stereo.levels60Hz(), (10 - 2) / 24.0), shifted);

        // Silence produces 0.0 across all frames
        final OfflineWavLipSyncSampler.PreSampledAudio silence =
                OfflineWavLipSyncSampler.decodeAndPreSample(silenceWav.toFile(), 30.0, true);
        assertTrue(silence.offlineSampled());
        for (int frame = 0; frame <= 30; frame += 2) {
            assertEquals(0.0, silence.levelAt(frame, 0, 0, 30.0));
        }
    }

    @Test
    void missingFileThrowsFileNotFoundAndStubHeaderFallsBackToHost() throws Exception {
        assertThrows(
                FileNotFoundException.class,
                () -> OfflineWavLipSyncSampler.decodeAndPreSample(
                        tempDir.resolve("missing.wav").toFile(), 30.0, true));

        final Path stub = tempDir.resolve("stub.wav");
        Files.writeString(stub, "RIFF");
        final OfflineWavLipSyncSampler.PreSampledAudio fallback =
                OfflineWavLipSyncSampler.decodeAndPreSample(stub.toFile(), 30.0, true);
        assertFalse(fallback.offlineSampled());
    }

    private static Path writePcmWav(
            final Path path,
            final float sampleRate,
            final int channels,
            final double seconds,
            final double freqHz,
            final boolean modulate)
            throws Exception {
        final int totalFrames = (int) Math.round(sampleRate * seconds);
        final AudioFormat format = new AudioFormat(sampleRate, 16, channels, true, false);
        final byte[] pcm = new byte[totalFrames * channels * 2];
        for (int i = 0; i < totalFrames; i++) {
            final double t = i / (double) sampleRate;
            final double env = modulate ? (0.5 + 0.5 * Math.sin(2.0 * Math.PI * 2.5 * t)) : 1.0;
            final double val = freqHz == 0.0 ? 0.0 : env * 0.7 * Math.sin(2.0 * Math.PI * freqHz * t);
            final short sample = (short) Math.round(val * 32767.0);
            for (int c = 0; c < channels; c++) {
                final int idx = (i * channels + c) * 2;
                pcm[idx] = (byte) (sample & 0xFF);
                pcm[idx + 1] = (byte) ((sample >> 8) & 0xFF);
            }
        }
        try (AudioInputStream ais = new AudioInputStream(new ByteArrayInputStream(pcm), format, totalFrames)) {
            AudioSystem.write(ais, AudioFileFormat.Type.WAVE, path.toFile());
        }
        return path;
    }
}
