package dev.turboism.adapter.cubism.editor.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncEngineBridge.AnalysisChunk;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncEngineBridge.Backend;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncEngineBridge.ConvertedMapping;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncEngineBridge.MappingEntry;
import dev.turboism.adapter.cubism.editor.ow.NativeMotionSyncEngineBridge.ProcessorHandle;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.AudioParameter;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.CubismParameter;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.InfluencyDetail;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.Mapping;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.MappingDetail;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.MappingItem;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.MappingType;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.PostProcessing;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.Setting;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.ShapeDetail;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.SyncType;
import dev.turboism.sdk.cubism.model.MotionSyncSettings.UseCaseType;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.EngineVersion;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessAnalysisRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessAnalysisResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessEngineInfo;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PcmAudioBuffer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class NativeMotionSyncEngineBridgeTest {

    private static final List<String> SIX_AUDIO_IDS = List.of("A", "I", "U", "E", "O", "Silence");

    @Test
    void convertsShapeMappingToCriLayoutAndRejectsInvalidMappings() {
        final Mapping valid = createShapeMapping(SIX_AUDIO_IDS);
        final ConvertedMapping converted = NativeMotionSyncEngineBridge.convertMapping(valid);
        assertEquals(List.of("ParamMouthOpenY", "ParamMouthForm"), converted.parameterIds());
        assertEquals(6, converted.entries().size());
        final MappingEntry first = converted.entries().get(0);
        assertEquals("A", first.audioParameterId());
        assertEquals(0.8f, first.modelParameterValues()[0], 1e-6f);
        assertTrue(Float.isNaN(first.modelParameterValues()[1]));
        assertEquals(1.0f, first.scale(), 1e-6f);
        assertTrue(first.enabled());

        // Reject < 6 entries
        final Mapping tooFew = createShapeMapping(List.of("A", "I", "U"));
        assertThrows(IllegalArgumentException.class, () -> NativeMotionSyncEngineBridge.convertMapping(tooFew));

        // Reject INFLUENCY mapping
        final ParameterId mouthOpen = new ParameterId("ParamMouthOpenY");
        final Mapping influency = new Mapping(
                SyncType.CRI,
                UseCaseType.MOUTH,
                List.of(new CubismParameter(mouthOpen, "Mouth", 0f, 1f, 0f, 0)),
                List.of(new AudioParameter("A", "A", Optional.empty(), Optional.empty(), 1.0f, true)),
                Map.of(
                        "A",
                        new MappingItem(
                                "A",
                                MappingType.INFLUENCY,
                                Map.of(mouthOpen, new InfluencyDetail("A", 1.0f, 0.0f, false)))));
        assertThrows(IllegalArgumentException.class, () -> NativeMotionSyncEngineBridge.convertMapping(influency));
    }

    @Test
    void normalizesBlendPercentageAndSmoothingBounds() {
        assertEquals(
                0.5f, NativeMotionSyncEngineBridge.normalizeBlendRatio(new PostProcessing(50.0f, 5, 44100f)), 1e-6f);
        assertEquals(
                0.35f, NativeMotionSyncEngineBridge.normalizeBlendRatio(new PostProcessing(0.35f, 5, 44100f)), 1e-6f);
        assertEquals(
                1.0f, NativeMotionSyncEngineBridge.normalizeBlendRatio(new PostProcessing(150.0f, 5, 44100f)), 1e-6f);
        assertEquals(1, NativeMotionSyncEngineBridge.normalizeSmoothing(new PostProcessing(0.5f, 0, 44100f)));
        assertEquals(100, NativeMotionSyncEngineBridge.normalizeSmoothing(new PostProcessing(0.5f, 250, 44100f)));
    }

    @Test
    void decodesStereoWavToMonoPcmAndRejectsOutOfRangeSampleRate(@TempDir final Path tempDir) throws Exception {
        final Path stereoWav = tempDir.resolve("stereo.wav");
        writeStereo16BitWav(stereoWav, 44100, new short[] {16384, 0, -16384, 16384});
        final PcmAudioBuffer decoded = NativeMotionSyncEngineBridge.decodeWavToMonoPcm(stereoWav);
        assertEquals(44100, decoded.sampleRate());
        assertEquals(2, decoded.sampleCount());
        assertEquals(0.25f, decoded.samples()[0], 1e-4f);
        assertEquals(0.0f, decoded.samples()[1], 1e-4f);

        final Path badRateWav = tempDir.resolve("bad_rate.wav");
        writeStereo16BitWav(badRateWav, 8000, new short[] {0, 0});
        assertThrows(IllegalArgumentException.class, () -> NativeMotionSyncEngineBridge.decodeWavToMonoPcm(badRateWav));
    }

    @Test
    void analyzesFullAndSlicedFramesWithResamplingAndGuaranteedClose(@TempDir final Path tempDir) throws Exception {
        final Path wav = tempDir.resolve("voice.wav");
        // 44100 Hz, 10000 samples -> 100 raw CRI frames at 100 samples/chunk
        final short[] pcm = new short[20000];
        writeStereo16BitWav(wav, 44100, pcm);

        final AtomicBoolean closed = new AtomicBoolean(false);
        final AtomicInteger chunkCalls = new AtomicInteger(0);
        final EngineVersion version = new EngineVersion(1, 3, 2, 10302, "1.3.2");
        final Backend fakeBackend = new Backend() {
            @Override
            public HeadlessEngineInfo inspectEngine() {
                return new HeadlessEngineInfo(true, "CRI LipSync", "CRI", Optional.of(version), true, "Ready");
            }

            @Override
            public ProcessorHandle createProcessor(final List<MappingEntry> mappingEntries, final int sampleRate) {
                assertEquals(6, mappingEntries.size());
                assertEquals(44100, sampleRate);
                return new ProcessorHandle() {
                    @Override
                    public AnalysisChunk analyze(
                            final float[] samples,
                            final int beginIndex,
                            final float blendRatio,
                            final int smoothing,
                            final float audioLevelEffectRatio) {
                        final int call = chunkCalls.getAndIncrement();
                        final int step = Math.min(100, samples.length - beginIndex);
                        final float v = call / 100.0f;
                        return new AnalysisChunk(new float[] {v, 1.0f - v}, step);
                    }

                    @Override
                    public int sampleRate() {
                        return 44100;
                    }

                    @Override
                    public int bitDepth() {
                        return 32;
                    }

                    @Override
                    public void close() {
                        closed.set(true);
                    }
                };
            }
        };

        final NativeMotionSyncEngineBridge bridge =
                NativeMotionSyncEngineBridge.forTesting(() -> fakeBackend, () -> null, Runnable::run);
        final Setting setting = new Setting(
                "voice", "Voice", true, new PostProcessing(50.0f, 5, 44100.0f), createShapeMapping(SIX_AUDIO_IDS));

        // 100 raw 100 Hz frames -> 50 frames at 50 FPS; slice [2, 10] step 2 -> 5 frames (2, 4, 6, 8, 10)
        final HeadlessAnalysisRequest req = new HeadlessAnalysisRequest(
                Optional.of(wav),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(setting),
                Optional.empty(),
                50.0,
                2,
                Optional.of(10),
                2,
                0.25f);
        final HeadlessAnalysisResult result = bridge.analyze(req);
        assertTrue(result.available());
        assertTrue(closed.get(), "Processor must be closed via try-with-resources");
        assertEquals(Optional.of(version), result.engineVersion());
        assertEquals(44100, result.sampleRate());
        assertEquals(32, result.bitDepth());
        assertEquals(50, result.totalFrameCount());
        assertEquals(5, result.frames().size());
        assertEquals(2, result.frames().get(0).frameIndex());
        assertEquals(10, result.frames().get(4).frameIndex());
        assertEquals(0.04f, result.frames().get(0).parameterValues().get("ParamMouthOpenY"), 1e-4f);
    }

    @Test
    void closesProcessorWhenAnalyzeThrowsException() {
        final AtomicBoolean closed = new AtomicBoolean(false);
        final Backend failingBackend = new Backend() {
            @Override
            public HeadlessEngineInfo inspectEngine() {
                return new HeadlessEngineInfo(true, "CRI LipSync", "CRI", Optional.empty(), true, "Ready");
            }

            @Override
            public ProcessorHandle createProcessor(final List<MappingEntry> mappingEntries, final int sampleRate) {
                return new ProcessorHandle() {
                    @Override
                    public AnalysisChunk analyze(
                            final float[] samples,
                            final int beginIndex,
                            final float blendRatio,
                            final int smoothing,
                            final float audioLevelEffectRatio) {
                        throw new IllegalStateException("Simulated native CRI failure");
                    }

                    @Override
                    public int sampleRate() {
                        return sampleRate;
                    }

                    @Override
                    public int bitDepth() {
                        return 32;
                    }

                    @Override
                    public void close() {
                        closed.set(true);
                    }
                };
            }
        };

        final NativeMotionSyncEngineBridge bridge =
                NativeMotionSyncEngineBridge.forTesting(() -> failingBackend, () -> null, Runnable::run);
        final HeadlessAnalysisRequest req = HeadlessAnalysisRequest.forPcmAudio(
                new PcmAudioBuffer(new float[] {0.1f, 0.2f}, 44100), createShapeMapping(SIX_AUDIO_IDS), 30.0);
        assertThrows(IllegalStateException.class, () -> bridge.analyze(req));
        assertTrue(closed.get(), "Processor must be closed even when analyze() throws");
    }

    @Test
    void asyncAnalysisExecutesOnBackgroundWorkerAndFailsClosedWhenMissing() throws Exception {
        final AtomicReference<String> workerThreadName = new AtomicReference<>();
        final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
            final Thread t = new Thread(r, "test-headless-worker");
            t.setDaemon(true);
            return t;
        });
        try {
            final Backend fakeBackend = new Backend() {
                @Override
                public HeadlessEngineInfo inspectEngine() {
                    workerThreadName.set(Thread.currentThread().getName());
                    return new HeadlessEngineInfo(true, "CRI", "CRI", Optional.empty(), true, "Ready");
                }

                @Override
                public ProcessorHandle createProcessor(final List<MappingEntry> mappingEntries, final int sampleRate) {
                    return new ProcessorHandle() {
                        @Override
                        public AnalysisChunk analyze(
                                final float[] samples,
                                final int beginIndex,
                                final float blendRatio,
                                final int smoothing,
                                final float audioLevelEffectRatio) {
                            return new AnalysisChunk(new float[] {0.5f, 0.2f}, samples.length - beginIndex);
                        }

                        @Override
                        public int sampleRate() {
                            return sampleRate;
                        }

                        @Override
                        public int bitDepth() {
                            return 32;
                        }

                        @Override
                        public void close() {}
                    };
                }
            };

            final NativeMotionSyncEngineBridge bridge =
                    NativeMotionSyncEngineBridge.forTesting(() -> fakeBackend, () -> null, pool);
            final HeadlessAnalysisRequest req = HeadlessAnalysisRequest.forPcmAudio(
                    new PcmAudioBuffer(new float[] {0.1f, 0.2f}, 44100), createShapeMapping(SIX_AUDIO_IDS), 30.0);
            final HeadlessAnalysisResult result =
                    bridge.analyzeAsync(req).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertTrue(result.available());
            assertEquals("test-headless-worker", workerThreadName.get());
        } finally {
            pool.shutdownNow();
        }

        // Missing host JAR fails closed cleanly
        final NativeMotionSyncEngineBridge missingBridge =
                NativeMotionSyncEngineBridge.forHost("5.3.05", () -> new URLClassLoader(new URL[0], null), () -> null);
        final HeadlessEngineInfo info = missingBridge.engineInfo();
        assertFalse(info.available());
        assertFalse(info.engineLoaded());
        final HeadlessAnalysisRequest req = HeadlessAnalysisRequest.forPcmAudio(
                new PcmAudioBuffer(new float[] {0.1f}, 44100), createShapeMapping(SIX_AUDIO_IDS), 30.0);
        final HeadlessAnalysisResult res = missingBridge.analyze(req);
        assertFalse(res.available());
    }

    @Test
    void bindsRealLive2DCubismMotionSyncJarWhenRefRootAvailable() throws Exception {
        final String refRoot = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        if (refRoot == null || refRoot.isBlank()) {
            return;
        }
        final Path jar = Path.of(refRoot, "5.3.05", "Live2DCubismMotionSync.jar");
        if (!Files.isRegularFile(jar)) {
            return;
        }
        try (URLClassLoader loader =
                new URLClassLoader(new URL[] {jar.toUri().toURL()}, getClass().getClassLoader())) {
            final NativeMotionSyncEngineBridge.ReflectiveBackend backend =
                    NativeMotionSyncEngineBridge.ReflectiveBackend.tryBind("5.3.05", loader);
            assertNotNull(backend, "ReflectiveBackend must bind all 22 handles against Live2DCubismMotionSync.jar");
            final HeadlessEngineInfo info = backend.inspectEngine();
            // Native CRI shared library is not installed in headless test JVM, so engineLoaded is false
            assertFalse(info.available());
            assertEquals("Live2DCubismMotionSyncEngine_CRI", info.engineType());
        }
    }

    private static Mapping createShapeMapping(final List<String> audioIds) {
        final ParameterId mouthOpen = new ParameterId("ParamMouthOpenY");
        final ParameterId mouthForm = new ParameterId("ParamMouthForm");
        final List<CubismParameter> cubismParams = List.of(
                new CubismParameter(mouthOpen, "Mouth Open", 0.0f, 1.0f, 0.0f, 0),
                new CubismParameter(mouthForm, "Mouth Form", -1.0f, 1.0f, 0.0f, 0));
        final List<AudioParameter> audioParams = audioIds.stream()
                .map(id -> new AudioParameter(id, id, Optional.empty(), Optional.empty(), 1.0f, true))
                .toList();
        final Map<String, MappingItem> items = new LinkedHashMap<>();
        for (final String id : audioIds) {
            final Map<ParameterId, MappingDetail> details = new LinkedHashMap<>();
            details.put(mouthOpen, new ShapeDetail(id, 0.8f));
            items.put(id, new MappingItem(id, MappingType.SHAPE, details));
        }
        return new Mapping(SyncType.CRI, UseCaseType.MOUTH, cubismParams, audioParams, items);
    }

    private static void writeStereo16BitWav(final Path path, final int sampleRate, final short[] interleavedSamples)
            throws IOException {
        final byte[] bytes = new byte[interleavedSamples.length * 2];
        final ByteBuffer bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (final short s : interleavedSamples) {
            bb.putShort(s);
        }
        final AudioFormat format = new AudioFormat(sampleRate, 16, 2, true, false);
        try (AudioInputStream ais =
                new AudioInputStream(new ByteArrayInputStream(bytes), format, interleavedSamples.length / 2L)) {
            AudioSystem.write(ais, AudioFileFormat.Type.WAVE, path.toFile());
        }
    }
}
