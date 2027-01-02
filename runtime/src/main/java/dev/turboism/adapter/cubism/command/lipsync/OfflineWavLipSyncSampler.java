package dev.turboism.adapter.cubism.command.lipsync;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.Objects;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;

/**
 * Pure offline WAV decoder and lip-sync level pre-sampler for background worker execution.
 *
 * <p>Reproduces Cubism Editor's JavaSound {@code MovieSoundLevel} 60 Hz level analysis without
 * touching Swing/AWT, host dialogs, or audio hardware lines. Audio files are decoded into 16-bit
 * signed little-endian PCM and analyzed using the same 512-point real DFT window, {@code 0.1 s}
 * lookahead offset, {@code 0.75} spectral weight, and {@code 255}-step byte quantization as the
 * native host implementation.</p>
 */
final class OfflineWavLipSyncSampler {

    private static final int LEVEL_FPS = 60;
    private static final int FFT_WINDOW_SIZE = 512;
    private static final int SAMPLE_STRIDE_BYTES = 4;
    private static final float LOOKAHEAD_SECONDS = 0.1f;
    private static final float SPECTRUM_WEIGHT = 0.75f;
    private static final double PCM16_MAX = 32767.0;
    private static final int READ_BUFFER_BYTES = 10240;

    private OfflineWavLipSyncSampler() {}

    /**
     * Immutable pre-sampled lip-sync data for one audio file in a batch.
     *
     * @param soundFile source audio file
     * @param offlineSampled {@code true} when decoded offline in Stage 2; {@code false} when the
     *     file format requires host fallback in Stage 3
     * @param levels60Hz quantized 60 Hz level table matching {@code MovieSoundLevel.levels}, or
     *     {@code null} when {@code offlineSampled} is {@code false}
     * @param sampledFps scene FPS used to pre-sample {@code evenFrameLevels}
     * @param evenFrameLevels pre-sampled {@code level01} values for frames {@code 0, 2, 4, ...}
     */
    record PreSampledAudio(
            File soundFile, boolean offlineSampled, byte[] levels60Hz, double sampledFps, double[] evenFrameLevels) {

        static PreSampledAudio hostFallback(final File soundFile) {
            return new PreSampledAudio(Objects.requireNonNull(soundFile, "soundFile"), false, null, 0.0, null);
        }

        /**
         * Returns the exact {@code MovieSoundLevel.getLevel01} value for the given frame.
         *
         * <p>Uses a direct O(1) array lookup into {@code evenFrameLevels} when the Stage 3 track
         * bounds and FPS match the Stage 1 snapshot, and falls back to O(1) lookup into the
         * pre-computed 60 Hz {@code levels60Hz} table otherwise.</p>
         */
        double levelAt(final int frame, final int trackStart, final int soundStartFrame, final double actualFps) {
            if (!offlineSampled || levels60Hz == null) {
                throw new IllegalStateException("Audio entry was not pre-sampled offline: " + soundFile);
            }
            if (trackStart == 0
                    && soundStartFrame == 0
                    && Double.compare(actualFps, sampledFps) == 0
                    && frame >= 0
                    && (frame & 1) == 0) {
                final int evenIndex = frame >>> 1;
                if (evenFrameLevels != null && evenIndex < evenFrameLevels.length) {
                    return evenFrameLevels[evenIndex];
                }
            }
            final double sec = (frame - soundStartFrame) / actualFps;
            return level01(levels60Hz, sec);
        }
    }

    /**
     * Decodes {@code soundFile} off-EDT and pre-samples even-frame lip-sync levels at {@code fps}.
     *
     * <p>Throws {@link IOException} when the file does not exist or cannot be read. Returns
     * {@link PreSampledAudio#hostFallback(File)} only when {@link AudioSystem} reports an
     * unsupported audio format or truncated non-WAV stub.</p>
     *
     * @param soundFile audio file to decode
     * @param fps snapshotted scene frames per second
     * @param bakeLipSync whether lip-sync level pre-sampling is required
     * @return pre-sampled audio result for Stage 3 commit
     * @throws IOException if the file does not exist or cannot be read
     */
    static PreSampledAudio decodeAndPreSample(final File soundFile, final double fps, final boolean bakeLipSync)
            throws IOException {
        Objects.requireNonNull(soundFile, "soundFile");
        if (!soundFile.isFile() || !soundFile.canRead()) {
            throw new FileNotFoundException("Audio file does not exist or is unreadable: " + soundFile);
        }
        if (!bakeLipSync) {
            return PreSampledAudio.hostFallback(soundFile);
        }
        final DecodedPcm pcm;
        try {
            pcm = decodeToPcm16Le(soundFile);
        } catch (UnsupportedAudioFileException | EOFException unsupported) {
            return PreSampledAudio.hostFallback(soundFile);
        }
        final byte[] levels60Hz = computeLevels60Hz(pcm);
        final double effectiveFps = Double.isFinite(fps) && fps > 0.0 ? fps : 30.0;
        final int expectedDurationFrames = Math.max(0, (int) (pcm.durationSeconds() * effectiveFps));
        final int evenCount = (expectedDurationFrames / 2) + 1;
        final double[] evenFrameLevels = new double[evenCount];
        for (int idx = 0; idx < evenCount; idx++) {
            final int frame = idx * 2;
            evenFrameLevels[idx] = level01(levels60Hz, frame / effectiveFps);
        }
        return new PreSampledAudio(soundFile, true, levels60Hz, effectiveFps, evenFrameLevels);
    }

    static double level01(final byte[] levels60Hz, final double sec) {
        final int idx = (int) (LEVEL_FPS * sec);
        if (idx < 0 || idx >= levels60Hz.length) {
            return 0.0;
        }
        return (levels60Hz[idx] & 0xFF) / 255.0;
    }

    static byte[] computeLevels60Hz(final DecodedPcm pcm) {
        final double durationSec = pcm.durationSeconds();
        final int numLevels = Math.max(0, (int) (LEVEL_FPS * durationSec));
        final byte[] levels = new byte[numLevels];
        final double[] window = new double[FFT_WINDOW_SIZE];
        final RealFft512 fft = new RealFft512();
        final float frameRate = pcm.frameRate;
        final int frameSize = pcm.frameSize;
        final byte[] bytes = pcm.pcmBytes;
        final int byteSpan = FFT_WINDOW_SIZE * SAMPLE_STRIDE_BYTES;

        for (int i = 0; i < numLevels; i++) {
            final double sec = i / (double) LEVEL_FPS;
            final double level = computeInstantaneousLevel(bytes, frameRate, frameSize, sec, byteSpan, fft, window);
            levels[i] = (byte) (int) (level * 255.0);
        }
        return levels;
    }

    private static double computeInstantaneousLevel(
            final byte[] pcmBytes,
            final float frameRate,
            final int frameSize,
            final double sec,
            final int byteSpan,
            final RealFft512 fft,
            final double[] window) {
        final int offset = (int) (frameRate * (sec + LOOKAHEAD_SECONDS)) * frameSize;
        final int totalLen = pcmBytes.length;
        final int start = Math.max(0, offset);
        final int end = Math.min(offset + byteSpan, totalLen);
        double sumAbs = 0.0;
        int sampleCount = 0;
        for (int pos = start; pos + 1 < end && sampleCount < window.length; pos += SAMPLE_STRIDE_BYTES) {
            final int lo = pcmBytes[pos] & 0xFF;
            final int hi = pcmBytes[pos + 1] & 0xFF;
            final double sample = ((short) ((hi << 8) | lo)) / PCM16_MAX;
            window[sampleCount++] = sample;
            sumAbs += sample > 0.0 ? sample : -sample;
        }
        fft.forward(window);
        double spectrumLevel = 0.0;
        final double invHalfLen = 1.0 / (window.length / 2);
        for (int i = 0; i < window.length; i++) {
            double v = window[i];
            if (v < 0.0) {
                v = -v;
            }
            spectrumLevel += v * invHalfLen;
        }
        spectrumLevel *= SPECTRUM_WEIGHT;
        if (spectrumLevel < 0.0) {
            spectrumLevel = 0.0;
        } else if (spectrumLevel > 1.0) {
            spectrumLevel = 1.0;
        }
        if (sampleCount > 0) {
            final double absAvg = sumAbs / sampleCount;
            return (spectrumLevel + 5.0 * absAvg) * 0.5;
        }
        return 0.0;
    }

    static DecodedPcm decodeToPcm16Le(final File soundFile) throws IOException, UnsupportedAudioFileException {
        try (AudioInputStream rawStream = AudioSystem.getAudioInputStream(soundFile)) {
            final AudioFormat baseFormat = rawStream.getFormat();
            final AudioFormat targetFormat = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    baseFormat.getSampleRate(),
                    16,
                    baseFormat.getChannels(),
                    baseFormat.getChannels() * 2,
                    baseFormat.getSampleRate(),
                    false);
            final int bytesPerSecond = (int) (targetFormat.getFrameRate() * targetFormat.getFrameSize());
            if (bytesPerSecond <= 0) {
                throw new UnsupportedAudioFileException("Invalid PCM audio format for " + soundFile);
            }
            try (AudioInputStream pcmStream = AudioSystem.getAudioInputStream(targetFormat, rawStream)) {
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                final byte[] buffer = new byte[READ_BUFFER_BYTES];
                int zeroReads = 0;
                int read;
                while ((read = pcmStream.read(buffer, 0, buffer.length)) != -1) {
                    if (read > 0) {
                        out.write(buffer, 0, read);
                        zeroReads = 0;
                    } else if (++zeroReads > 10000) {
                        throw new IOException("Audio stream stalled while decoding " + soundFile);
                    }
                }
                return new DecodedPcm(
                        out.toByteArray(), targetFormat.getFrameRate(), targetFormat.getFrameSize(), bytesPerSecond);
            }
        }
    }

    static final class DecodedPcm {
        final byte[] pcmBytes;
        final float frameRate;
        final int frameSize;
        final int bytesPerSecond;

        DecodedPcm(final byte[] pcmBytes, final float frameRate, final int frameSize, final int bytesPerSecond) {
            this.pcmBytes = pcmBytes;
            this.frameRate = frameRate;
            this.frameSize = frameSize;
            this.bytesPerSecond = bytesPerSecond;
        }

        double durationSeconds() {
            return bytesPerSecond > 0 ? pcmBytes.length / (double) bytesPerSecond : 0.0;
        }
    }

    /**
     * In-place 512-point real forward DFT matching Ooura's {@code rdft(512, 1, a)} output layout:
     * {@code a[0] = DC}, {@code a[1] = Nyquist}, {@code a[2k] = Re(X[k])}, {@code a[2k+1] = Im(X[k])}.
     */
    private static final class RealFft512 {
        private static final int N = FFT_WINDOW_SIZE;
        private static final int HALF = N / 2;

        private final double[] real = new double[N];
        private final double[] imag = new double[N];
        private final int[] bitReverse = new int[N];
        private final double[] cosTable = new double[HALF];
        private final double[] sinTable = new double[HALF];

        RealFft512() {
            final int bits = Integer.numberOfTrailingZeros(N);
            for (int i = 0; i < N; i++) {
                bitReverse[i] = Integer.reverse(i) >>> (32 - bits);
            }
            for (int k = 0; k < HALF; k++) {
                final double angle = (2.0 * Math.PI * k) / N;
                cosTable[k] = Math.cos(angle);
                sinTable[k] = Math.sin(angle);
            }
        }

        void forward(final double[] a) {
            for (int i = 0; i < N; i++) {
                final int j = bitReverse[i];
                real[j] = a[i];
                imag[j] = 0.0;
            }
            for (int size = 2; size <= N; size <<= 1) {
                final int halfSize = size >>> 1;
                final int step = N / size;
                for (int i = 0; i < N; i += size) {
                    int tableIdx = 0;
                    for (int j = i; j < i + halfSize; j++) {
                        final int k = j + halfSize;
                        final double cos = cosTable[tableIdx];
                        final double sin = sinTable[tableIdx];
                        final double tReal = real[k] * cos - imag[k] * sin;
                        final double tImag = real[k] * sin + imag[k] * cos;
                        real[k] = real[j] - tReal;
                        imag[k] = imag[j] - tImag;
                        real[j] += tReal;
                        imag[j] += tImag;
                        tableIdx += step;
                    }
                }
            }
            a[0] = real[0];
            a[1] = real[HALF];
            for (int k = 1; k < HALF; k++) {
                a[2 * k] = real[k];
                a[2 * k + 1] = imag[k];
            }
        }
    }
}
