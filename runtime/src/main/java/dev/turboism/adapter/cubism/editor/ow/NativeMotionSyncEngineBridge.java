package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.AnalyzedFrame;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.EngineVersion;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessAnalysisRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessAnalysisResult;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessEngineInfo;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PcmAudioBuffer;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Array;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Supplier;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;

/**
 * Stateless, request-driven headless audio analysis bridge backed by Cubism's companion
 * {@code Live2DCubismMotionSync.jar} (CRI LipSync engine).
 *
 * <p>All host classes, constructors, methods, and enum fields are bound declaratively through
 * {@link HostTableHandleBinder} using {@code motionsync-native-engine}. The host companion JAR is
 * resolved exclusively from the live Cubism {@link ClassLoader} and is never bundled by Turboism.
 * Heavy WAV decoding and native CRI analysis execute off {@link EditorHostThread} without timers,
 * polling loops, or {@code OWViewer} window dependencies.</p>
 */
public final class NativeMotionSyncEngineBridge {

    static final String HOST_BINDING_TABLE = "motionsync-native-engine";

    /** Native CRI LipSync analysis frame rate in Hz (matches Cubism Editor). */
    static final double CRI_ANALYSIS_FPS = 100.0;

    /** Maximum WAV file size accepted for headless analysis (64 MiB). */
    static final long MAX_AUDIO_BYTES = 64L * 1024L * 1024L;

    /** Maximum raw 100 Hz CRI frames collected in a single analysis request (60 minutes). */
    static final int MAX_ANALYZED_FRAMES = 360_000;

    /** Minimum mapping entries required by {@code CubismMotionSyncEngineCRI#createProcessor}. */
    static final int MIN_CRI_MAPPING_ENTRIES = 6;

    private static final float MIN_CRI_SCALE = 0.1f;
    private static final float MAX_CRI_SCALE = 10.0f;
    private static final float DEFAULT_BLEND_RATIO = 0.5f;
    private static final int DEFAULT_SMOOTHING = 5;
    private static final String OP_RESOLVE_MODEL_SETTING = "Resolve active model MotionSync setting";

    private static final int MAX_ANALYSIS_WORKERS =
            Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors()));
    private static final int MAX_QUEUED_ANALYSES = 64;
    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(60);
    private static final Executor SHARED_ANALYSIS_EXECUTOR = RuntimeThreads.boundedElasticLane(
            MAX_ANALYSIS_WORKERS,
            MAX_QUEUED_ANALYSES,
            WORKER_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(RuntimeThreads.THREAD_NAME_PREFIX + "-motionsync-headless"));

    private final Supplier<Backend> backendSupplier;
    private final Supplier<CubismModel> activeModelSupplier;
    private final Executor asyncExecutor;

    NativeMotionSyncEngineBridge(
            final Supplier<Backend> backendSupplier,
            final Supplier<CubismModel> activeModelSupplier,
            final Executor asyncExecutor) {
        this.backendSupplier = Objects.requireNonNull(backendSupplier, "backendSupplier");
        this.activeModelSupplier = Objects.requireNonNull(activeModelSupplier, "activeModelSupplier");
        this.asyncExecutor = Objects.requireNonNull(asyncExecutor, "asyncExecutor");
    }

    /**
     * Creates a live headless engine bridge bound to the configured host version and class loader.
     *
     * @param cubismVersion admitted Cubism Editor version, or {@code null} for loader-only binding
     * @param hostLoaderSupplier supplier providing the live host {@link ClassLoader}
     * @param activeModelSupplier supplier providing the currently active {@link CubismModel}
     * @return live headless engine bridge
     */
    static NativeMotionSyncEngineBridge forHost(
            final String cubismVersion,
            final Supplier<ClassLoader> hostLoaderSupplier,
            final Supplier<CubismModel> activeModelSupplier) {
        Objects.requireNonNull(hostLoaderSupplier, "hostLoaderSupplier");
        return new NativeMotionSyncEngineBridge(
                () -> ReflectiveBackend.tryBind(cubismVersion, hostLoaderSupplier.get()),
                activeModelSupplier,
                SHARED_ANALYSIS_EXECUTOR);
    }

    /**
     * Creates a bridge backed by a custom {@link Backend} and {@link Executor} for unit testing.
     */
    static NativeMotionSyncEngineBridge forTesting(
            final Supplier<Backend> backendSupplier,
            final Supplier<CubismModel> activeModelSupplier,
            final Executor asyncExecutor) {
        return new NativeMotionSyncEngineBridge(backendSupplier, activeModelSupplier, asyncExecutor);
    }

    /**
     * Queries availability and version metadata for the headless native MotionSync engine.
     *
     * @return immutable engine capability snapshot
     */
    HeadlessEngineInfo engineInfo() {
        final Backend backend = backendSupplier.get();
        if (backend == null) {
            return HeadlessEngineInfo.unavailable("Live2DCubismMotionSync.jar is not loaded on the host ClassLoader.");
        }
        try {
            return backend.inspectEngine();
        } catch (final RuntimeException ex) {
            return HeadlessEngineInfo.unavailable("Failed to inspect native MotionSync engine: " + safeMessage(ex));
        }
    }

    /**
     * Executes synchronous headless audio analysis.
     *
     * @param request validated headless analysis request (with any {@code UserFileHandle} already
     *     resolved to a {@code Path} by the facade)
     * @return immutable analyzed frame snapshot
     */
    HeadlessAnalysisResult analyze(final HeadlessAnalysisRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.audioHandle().isPresent()) {
            throw new UnsupportedOperationException(
                    "UserFileHandle headless analysis must be invoked through CubismFacade.motionSync().");
        }
        final ResolvedSetting resolvedSetting = resolveSetting(request);
        return executeAnalysis(request, resolvedSetting);
    }

    /**
     * Executes asynchronous headless audio analysis off the host UI/EDT thread.
     *
     * <p>If the request references an active model setting ({@code settingId} or default model
     * setting), the immutable setting snapshot is read on {@link EditorHostThread} before handing
     * off WAV decoding and native CRI analysis to the background daemon worker pool.</p>
     *
     * @param request validated headless analysis request
     * @return completion stage yielding the immutable analyzed frame snapshot
     */
    CompletionStage<HeadlessAnalysisResult> analyzeAsync(final HeadlessAnalysisRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.audioHandle().isPresent()) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException(
                    "UserFileHandle headless analysis must be invoked through CubismFacade.motionSync()."));
        }
        final CompletableFuture<HeadlessAnalysisResult> future = new CompletableFuture<>();
        asyncExecutor.execute(() -> {
            try {
                final ResolvedSetting resolvedSetting = resolveSetting(request);
                final HeadlessAnalysisResult result = executeAnalysis(request, resolvedSetting);
                future.complete(result);
            } catch (final Throwable ex) {
                FatalErrors.rethrowIfFatal(ex);
                future.completeExceptionally(ex);
            }
        });
        return future;
    }

    private HeadlessAnalysisResult executeAnalysis(
            final HeadlessAnalysisRequest request, final ResolvedSetting resolvedSetting) {
        final Backend backend = backendSupplier.get();
        if (backend == null) {
            return HeadlessAnalysisResult.unavailable(
                    "Live2DCubismMotionSync.jar is not loaded on the host ClassLoader.");
        }
        final HeadlessEngineInfo info = backend.inspectEngine();
        if (!info.available() || !info.engineLoaded()) {
            return HeadlessAnalysisResult.unavailable(
                    info.capabilityNote().isBlank()
                            ? "Native MotionSync CRI engine is not loaded in the host."
                            : info.capabilityNote());
        }

        final PcmAudioBuffer pcm = resolvePcmAudio(request);
        final ConvertedMapping converted = convertMapping(resolvedSetting.mapping());
        final float blendRatio = normalizeBlendRatio(resolvedSetting.postProcessing());
        final int smoothing = normalizeSmoothing(resolvedSetting.postProcessing());
        final float audioLevelEffectRatio = request.audioLevelEffectRatio();

        final List<float[]> rawFrames = new ArrayList<>();
        final int processorSampleRate;
        final int processorBitDepth;

        try (ProcessorHandle processor = backend.createProcessor(converted.entries(), pcm.sampleRate())) {
            processorSampleRate = processor.sampleRate();
            processorBitDepth = processor.bitDepth();
            final float[] samples = pcm.samples();
            int beginIndex = 0;
            while (beginIndex < samples.length) {
                if (rawFrames.size() >= MAX_ANALYZED_FRAMES) {
                    throw new IllegalArgumentException("Audio exceeds maximum supported headless analysis length of "
                            + MAX_ANALYZED_FRAMES
                            + " frames.");
                }
                final AnalysisChunk chunk =
                        processor.analyze(samples, beginIndex, blendRatio, smoothing, audioLevelEffectRatio);
                final int processed = chunk.processedSampleCount();
                if (processed <= 0) {
                    break;
                }
                final float[] values = chunk.values();
                if (values != null && values.length == converted.parameterIds().size()) {
                    rawFrames.add(values.clone());
                }
                beginIndex += processed;
            }
        } catch (final IOException ex) {
            throw new IllegalStateException("Failed to close native MotionSync processor: " + safeMessage(ex), ex);
        }

        final List<float[]> resampled = resampleFrames(rawFrames, request.framesPerSecond());
        final int totalFrameCount = resampled.size();
        final List<AnalyzedFrame> sliced = sliceFrames(
                resampled, converted.parameterIds(), request.startFrame(), request.endFrame(), request.frameStep());

        return new HeadlessAnalysisResult(
                true,
                info.engineVersion(),
                processorSampleRate,
                processorBitDepth,
                request.framesPerSecond(),
                totalFrameCount,
                request.startFrame(),
                request.frameStep(),
                converted.parameterIds(),
                sliced,
                "Analyzed " + totalFrameCount + " frames via headless native " + info.engineType() + " engine.");
    }

    private ResolvedSetting resolveSetting(final HeadlessAnalysisRequest request) {
        if (request.setting().isPresent()) {
            final MotionSyncSettings.Setting setting = request.setting().get();
            return new ResolvedSetting(setting.mapping(), setting.postProcessing());
        }
        if (request.mapping().isPresent()) {
            return new ResolvedSetting(
                    request.mapping().get(),
                    new MotionSyncSettings.PostProcessing(DEFAULT_BLEND_RATIO, DEFAULT_SMOOTHING, 44100.0f));
        }
        final Optional<String> settingId = request.settingId();
        return EditorHostThread.dispatch(OP_RESOLVE_MODEL_SETTING, () -> {
            final CubismModel model = activeModelSupplier.get();
            if (model == null) {
                throw new IllegalStateException("No active Cubism model is open to resolve MotionSync settings. "
                        + "Provide an explicit setting or mapping for standalone headless analysis.");
            }
            final List<MotionSyncSettings.Setting> settings =
                    model.motionSyncSettings().settings();
            if (settings.isEmpty()) {
                throw new IllegalStateException("Active Cubism model has no MotionSync settings configured.");
            }
            if (settingId.isPresent()) {
                final String targetId = settingId.get();
                for (final MotionSyncSettings.Setting candidate : settings) {
                    if (targetId.equals(candidate.id()) || targetId.equals(candidate.name())) {
                        return new ResolvedSetting(candidate.mapping(), candidate.postProcessing());
                    }
                }
                throw new IllegalArgumentException("MotionSync setting not found on active model: " + targetId);
            }
            final MotionSyncSettings.Setting first = settings.get(0);
            return new ResolvedSetting(first.mapping(), first.postProcessing());
        });
    }

    static PcmAudioBuffer resolvePcmAudio(final HeadlessAnalysisRequest request) {
        if (request.pcmAudio().isPresent()) {
            return request.pcmAudio().get();
        }
        final Path wavPath = request.audioFile()
                .orElseThrow(() -> new IllegalArgumentException("No audio source provided in headless request."));
        return decodeWavToMonoPcm(wavPath);
    }

    /**
     * Decodes a local WAV audio file into a normalized mono 32-bit float {@link PcmAudioBuffer}.
     *
     * <p>Supports signed/unsigned integer PCM (8/16/24/32-bit) and IEEE float (32-bit),
     * automatically downmixing multi-channel audio to mono by averaging channels per frame.</p>
     */
    static PcmAudioBuffer decodeWavToMonoPcm(final Path wavPath) {
        Objects.requireNonNull(wavPath, "wavPath");
        if (!Files.isRegularFile(wavPath) || !Files.isReadable(wavPath)) {
            throw new IllegalArgumentException("WAV audio file does not exist or is not readable: " + wavPath);
        }
        final long sizeBytes;
        try {
            sizeBytes = Files.size(wavPath);
        } catch (final IOException ex) {
            throw new IllegalArgumentException("Unable to inspect WAV audio file size: " + safeMessage(ex), ex);
        }
        if (sizeBytes <= 0L) {
            throw new IllegalArgumentException("WAV audio file is empty: " + wavPath);
        }
        if (sizeBytes > MAX_AUDIO_BYTES) {
            throw new IllegalArgumentException(
                    "WAV audio file exceeds maximum supported size of " + MAX_AUDIO_BYTES + " bytes.");
        }

        try (InputStream rawStream = new BufferedInputStream(Files.newInputStream(wavPath));
                AudioInputStream sourceStream = AudioSystem.getAudioInputStream(rawStream)) {
            final AudioFormat sourceFormat = sourceStream.getFormat();
            final int sampleRate = Math.round(sourceFormat.getSampleRate());
            if (sampleRate < PcmAudioBuffer.MIN_SAMPLE_RATE || sampleRate > PcmAudioBuffer.MAX_SAMPLE_RATE) {
                throw new IllegalArgumentException("WAV sample rate "
                        + sampleRate
                        + " Hz is outside CRI supported range ["
                        + PcmAudioBuffer.MIN_SAMPLE_RATE
                        + ", "
                        + PcmAudioBuffer.MAX_SAMPLE_RATE
                        + "].");
            }
            final int channels = sourceFormat.getChannels();
            if (channels <= 0) {
                throw new IllegalArgumentException("WAV audio has invalid channel count: " + channels);
            }

            final AudioFormat.Encoding encoding = sourceFormat.getEncoding();
            final int sampleSizeBits = sourceFormat.getSampleSizeInBits();
            final boolean bigEndian = sourceFormat.isBigEndian();

            if (Objects.equals(encoding, AudioFormat.Encoding.PCM_FLOAT) && sampleSizeBits == 32) {
                final byte[] pcmBytes = readBoundedBytes(sourceStream, MAX_AUDIO_BYTES);
                final float[] mono = decodeFloat32ToMono(pcmBytes, channels, bigEndian);
                return new PcmAudioBuffer(mono, sampleRate);
            }

            final AudioFormat targetFormat = new AudioFormat(
                    AudioFormat.Encoding.PCM_SIGNED,
                    sourceFormat.getSampleRate(),
                    16,
                    channels,
                    channels * 2,
                    sourceFormat.getSampleRate(),
                    false);
            try (AudioInputStream decodedStream = isSigned16LittleEndian(sourceFormat)
                    ? sourceStream
                    : AudioSystem.getAudioInputStream(targetFormat, sourceStream)) {
                final byte[] pcmBytes = readBoundedBytes(decodedStream, MAX_AUDIO_BYTES);
                final float[] mono = decodeSigned16LeToMono(pcmBytes, channels);
                return new PcmAudioBuffer(mono, sampleRate);
            }
        } catch (final UnsupportedAudioFileException ex) {
            throw new IllegalArgumentException("Unsupported WAV audio format: " + safeMessage(ex), ex);
        } catch (final IOException ex) {
            throw new IllegalStateException("Failed to read WAV audio file: " + safeMessage(ex), ex);
        }
    }

    private static boolean isSigned16LittleEndian(final AudioFormat format) {
        return Objects.equals(format.getEncoding(), AudioFormat.Encoding.PCM_SIGNED)
                && format.getSampleSizeInBits() == 16
                && !format.isBigEndian();
    }

    private static byte[] readBoundedBytes(final InputStream in, final long maxBytes) throws IOException {
        final byte[] buffer = new byte[8192];
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        long total = 0L;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IllegalArgumentException(
                        "Decoded PCM audio exceeds maximum supported size of " + maxBytes + " bytes.");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static float[] decodeSigned16LeToMono(final byte[] pcmBytes, final int channels) {
        final int frameBytes = channels * 2;
        final int frameCount = pcmBytes.length / frameBytes;
        if (frameCount <= 0) {
            throw new IllegalArgumentException("WAV audio contains zero PCM frames.");
        }
        final float[] mono = new float[frameCount];
        final ByteBuffer bb = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN);
        final float invScale = 1.0f / 32768.0f;
        for (int i = 0; i < frameCount; i++) {
            float sum = 0.0f;
            for (int ch = 0; ch < channels; ch++) {
                sum += bb.getShort() * invScale;
            }
            mono[i] = sum / channels;
        }
        return mono;
    }

    private static float[] decodeFloat32ToMono(final byte[] pcmBytes, final int channels, final boolean bigEndian) {
        final int frameBytes = channels * 4;
        final int frameCount = pcmBytes.length / frameBytes;
        if (frameCount <= 0) {
            throw new IllegalArgumentException("WAV audio contains zero PCM frames.");
        }
        final float[] mono = new float[frameCount];
        final ByteBuffer bb =
                ByteBuffer.wrap(pcmBytes).order(bigEndian ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frameCount; i++) {
            float sum = 0.0f;
            for (int ch = 0; ch < channels; ch++) {
                sum += bb.getFloat();
            }
            mono[i] = sum / channels;
        }
        return mono;
    }

    /**
     * Converts an SDK {@link MotionSyncSettings.Mapping} into CRI {@code CubismMotionSyncMappingInfo}
     * descriptors matching Cubism Editor's exact {@code SHAPE} mapping layout.
     */
    static ConvertedMapping convertMapping(final MotionSyncSettings.Mapping mapping) {
        Objects.requireNonNull(mapping, "mapping");
        if (mapping.cubismParameters().isEmpty()) {
            throw new IllegalArgumentException("MotionSync mapping must define at least one Cubism parameter.");
        }
        final List<String> parameterIds =
                new ArrayList<>(mapping.cubismParameters().size());
        for (final MotionSyncSettings.CubismParameter param : mapping.cubismParameters()) {
            parameterIds.add(param.parameterId().value());
        }
        final String[] modelParamIdArray = parameterIds.toArray(String[]::new);

        final Map<String, MotionSyncSettings.AudioParameter> audioParamById = new LinkedHashMap<>();
        for (final MotionSyncSettings.AudioParameter audioParam : mapping.audioParameters()) {
            audioParamById.put(audioParam.audioId(), audioParam);
        }

        final List<MappingEntry> entries =
                new ArrayList<>(mapping.mappingItems().size());
        for (final Map.Entry<String, MotionSyncSettings.MappingItem> entry :
                mapping.mappingItems().entrySet()) {
            final String audioId = entry.getKey();
            final MotionSyncSettings.MappingItem item = entry.getValue();
            if (item.type() != MotionSyncSettings.MappingType.SHAPE) {
                throw new IllegalArgumentException("Headless CRI MotionSync engine only supports SHAPE mappings (got "
                        + item.type()
                        + " for audio channel '"
                        + audioId
                        + "').");
            }
            final MotionSyncSettings.AudioParameter audioParam = audioParamById.get(audioId);
            if (audioParam == null) {
                continue;
            }
            final float[] values = new float[modelParamIdArray.length];
            for (int i = 0; i < mapping.cubismParameters().size(); i++) {
                final MotionSyncSettings.CubismParameter targetParam =
                        mapping.cubismParameters().get(i);
                final MotionSyncSettings.MappingDetail detail = item.details().get(targetParam.parameterId());
                if (detail instanceof MotionSyncSettings.ShapeDetail shapeDetail) {
                    values[i] = shapeDetail.target();
                } else {
                    values[i] = Float.NaN;
                }
            }
            final float scale = clamp(audioParam.scale(), MIN_CRI_SCALE, MAX_CRI_SCALE);
            entries.add(new MappingEntry(audioId, modelParamIdArray, values, scale, audioParam.enabled()));
        }

        if (entries.size() < MIN_CRI_MAPPING_ENTRIES) {
            throw new IllegalArgumentException("CRI MotionSync processor requires at least "
                    + MIN_CRI_MAPPING_ENTRIES
                    + " audio mapping entries (found "
                    + entries.size()
                    + ").");
        }
        return new ConvertedMapping(List.copyOf(parameterIds), List.copyOf(entries));
    }

    static float normalizeBlendRatio(final MotionSyncSettings.PostProcessing postProcessing) {
        if (postProcessing == null) {
            return DEFAULT_BLEND_RATIO;
        }
        final float raw = postProcessing.blendPercentage();
        if (!Float.isFinite(raw)) {
            return DEFAULT_BLEND_RATIO;
        }
        if (raw > 1.0f) {
            return clamp(raw / 100.0f, 0.0f, 1.0f);
        }
        return clamp(raw, 0.0f, 1.0f);
    }

    static int normalizeSmoothing(final MotionSyncSettings.PostProcessing postProcessing) {
        if (postProcessing == null) {
            return DEFAULT_SMOOTHING;
        }
        final int raw = postProcessing.smoothAmount();
        return Math.max(1, Math.min(100, raw));
    }

    /**
     * Resamples raw 100 Hz CRI frames to {@code targetFps} via linear interpolation, matching
     * Cubism Editor's own CRI resampling formula.
     */
    static List<float[]> resampleFrames(final List<float[]> rawFrames, final double targetFps) {
        if (rawFrames.isEmpty()) {
            return List.of();
        }
        final float step = (float) (CRI_ANALYSIS_FPS / targetFps);
        final int outputCount = (int) Math.floor(rawFrames.size() / step);
        if (outputCount <= 0) {
            return List.of(rawFrames.get(0).clone());
        }
        final int paramCount = rawFrames.get(0).length;
        final List<float[]> resampled = new ArrayList<>(outputCount);
        final int lastRawIndex = rawFrames.size() - 1;
        for (int i = 0; i < outputCount; i++) {
            final float position = step * i;
            final int lowIndex = Math.min((int) position, lastRawIndex);
            final int highIndex = Math.min(lowIndex + 1, lastRawIndex);
            final float frac = position - (int) position;
            final float[] low = rawFrames.get(lowIndex);
            final float[] high = rawFrames.get(highIndex);
            final float[] interpolated = new float[paramCount];
            for (int p = 0; p < paramCount; p++) {
                final float a = low[p];
                final float b = high[p];
                if (Float.isNaN(a) && Float.isNaN(b)) {
                    interpolated[p] = Float.NaN;
                } else if (Float.isNaN(a)) {
                    interpolated[p] = b;
                } else if (Float.isNaN(b)) {
                    interpolated[p] = a;
                } else {
                    interpolated[p] = a * (1.0f - frac) + b * frac;
                }
            }
            resampled.add(interpolated);
        }
        return resampled;
    }

    static List<AnalyzedFrame> sliceFrames(
            final List<float[]> resampledFrames,
            final List<String> parameterIds,
            final int startFrame,
            final Optional<Integer> endFrame,
            final int frameStep) {
        if (resampledFrames.isEmpty() || startFrame >= resampledFrames.size()) {
            return List.of();
        }
        final int lastIndex = Math.min(resampledFrames.size() - 1, endFrame.orElse(resampledFrames.size() - 1));
        final List<AnalyzedFrame> result = new ArrayList<>();
        for (int idx = startFrame; idx <= lastIndex; idx += frameStep) {
            final float[] values = resampledFrames.get(idx);
            final Map<String, Float> map = new LinkedHashMap<>(parameterIds.size());
            for (int p = 0; p < parameterIds.size() && p < values.length; p++) {
                if (Float.isFinite(values[p])) {
                    map.put(parameterIds.get(p), values[p]);
                }
            }
            result.add(new AnalyzedFrame(idx, map));
        }
        return List.copyOf(result);
    }

    private static float clamp(final float value, final float min, final float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String safeMessage(final Throwable ex) {
        final String msg = ex.getMessage();
        return msg == null || msg.isBlank() ? ex.getClass().getSimpleName() : msg;
    }

    // -------------------------------------------------------------------------
    // Internal abstractions for declarative MethodHandle binding & testing
    // -------------------------------------------------------------------------

    record ResolvedSetting(MotionSyncSettings.Mapping mapping, MotionSyncSettings.PostProcessing postProcessing) {}

    record MappingEntry(
            String audioParameterId,
            String[] modelParameterIds,
            float[] modelParameterValues,
            float scale,
            boolean enabled) {}

    record ConvertedMapping(List<String> parameterIds, List<MappingEntry> entries) {}

    record AnalysisChunk(float[] values, int processedSampleCount) {}

    interface ProcessorHandle extends AutoCloseable {
        AnalysisChunk analyze(
                float[] samples, int beginIndex, float blendRatio, int smoothing, float audioLevelEffectRatio);

        int sampleRate();

        int bitDepth();

        @Override
        void close() throws IOException;
    }

    interface Backend {
        HeadlessEngineInfo inspectEngine();

        ProcessorHandle createProcessor(List<MappingEntry> mappingEntries, int sampleRate);
    }

    /**
     * Declarative {@link HostTableHandleBinder}-backed implementation binding
     * {@code Live2DCubismMotionSync.jar} exclusively from the host {@link ClassLoader}.
     */
    static final class ReflectiveBackend implements Backend {

        private final Class<?> engineCriClass;
        private final Class<?> mappingInfoClass;
        private final MethodHandle motionSyncGetEngine;
        private final MethodHandle engineTypeCriField;
        private final MethodHandle engineTypeGetName;
        private final MethodHandle engineGetType;
        private final MethodHandle engineGetVersion;
        private final MethodHandle engineGetName;
        private final MethodHandle engineIsClosed;
        private final MethodHandle engineVersionGetMajor;
        private final MethodHandle engineVersionGetMinor;
        private final MethodHandle engineVersionGetPatch;
        private final MethodHandle engineVersionGetVersionNumber;
        private final MethodHandle engineCriCreateProcessor;
        private final MethodHandle mappingInfoNew;
        private final MethodHandle processorAnalyze;
        private final MethodHandle processorGetSampleRate;
        private final MethodHandle processorGetBitDepth;
        private final MethodHandle processorIsClosed;
        private final MethodHandle processorClose;
        private final MethodHandle analysisResultGetValues;
        private final MethodHandle analysisResultGetProcessedSampleCount;

        private ReflectiveBackend(final HostTableHandleBinder binder) throws HostHandles.HostMemberRefused {
            this.engineCriClass = binder.loadClass("engineCri");
            this.mappingInfoClass = binder.loadClass("mappingInfo");
            this.motionSyncGetEngine =
                    binder.staticCall("motionSyncGetEngine", MethodType.methodType(Object.class, Object.class));
            this.engineTypeCriField = binder.getter("engineTypeCriField", MethodType.methodType(Object.class));
            this.engineTypeGetName =
                    binder.virtual("engineTypeGetName", MethodType.methodType(String.class, Object.class));
            this.engineGetType = binder.virtual("engineGetType", MethodType.methodType(Object.class, Object.class));
            this.engineGetVersion =
                    binder.virtual("engineGetVersion", MethodType.methodType(Object.class, Object.class));
            this.engineGetName = binder.virtual("engineGetName", MethodType.methodType(String.class, Object.class));
            this.engineIsClosed = binder.virtual("engineIsClosed", MethodType.methodType(boolean.class, Object.class));
            this.engineVersionGetMajor =
                    binder.virtual("engineVersionGetMajor", MethodType.methodType(int.class, Object.class));
            this.engineVersionGetMinor =
                    binder.virtual("engineVersionGetMinor", MethodType.methodType(int.class, Object.class));
            this.engineVersionGetPatch =
                    binder.virtual("engineVersionGetPatch", MethodType.methodType(int.class, Object.class));
            this.engineVersionGetVersionNumber =
                    binder.virtual("engineVersionGetVersionNumber", MethodType.methodType(int.class, Object.class));
            this.engineCriCreateProcessor = binder.virtual(
                    "engineCriCreateProcessor",
                    MethodType.methodType(Object.class, Object.class, Object.class, int.class));
            this.mappingInfoNew = binder.construct(
                    "mappingInfoNew",
                    MethodType.methodType(
                            Object.class, String.class, String[].class, float[].class, float.class, boolean.class));
            this.processorAnalyze = binder.virtual(
                    "processorAnalyze",
                    MethodType.methodType(
                            Object.class, Object.class, float[].class, int.class, float.class, int.class, float.class));
            this.processorGetSampleRate =
                    binder.virtual("processorGetSampleRate", MethodType.methodType(int.class, Object.class));
            this.processorGetBitDepth =
                    binder.virtual("processorGetBitDepth", MethodType.methodType(int.class, Object.class));
            this.processorIsClosed =
                    binder.virtual("processorIsClosed", MethodType.methodType(boolean.class, Object.class));
            this.processorClose = binder.virtual("processorClose", MethodType.methodType(void.class, Object.class));
            this.analysisResultGetValues =
                    binder.virtual("analysisResultGetValues", MethodType.methodType(float[].class, Object.class));
            this.analysisResultGetProcessedSampleCount = binder.virtual(
                    "analysisResultGetProcessedSampleCount", MethodType.methodType(int.class, Object.class));
        }

        static ReflectiveBackend tryBind(final String cubismVersion, final ClassLoader loader) {
            if (loader == null) {
                return null;
            }
            try {
                final HostTableHandleBinder binder = cubismVersion != null && !cubismVersion.isBlank()
                        ? HostTableHandleBinder.forVersion(HOST_BINDING_TABLE, cubismVersion, loader)
                        : HostTableHandleBinder.forLoader(HOST_BINDING_TABLE, loader);
                return new ReflectiveBackend(binder);
            } catch (final HostHandles.HostMemberRefused | RuntimeException ex) {
                return null;
            }
        }

        @Override
        public HeadlessEngineInfo inspectEngine() {
            try {
                final Object criType = engineTypeCriField.invoke();
                final Object engine = motionSyncGetEngine.invoke(criType);
                if (engine == null) {
                    return new HeadlessEngineInfo(
                            false,
                            "",
                            readEngineTypeName(criType),
                            Optional.empty(),
                            false,
                            "Live2DCubismMotionSync.jar is loaded, but the host CRI MotionSync engine is not initialized.");
                }
                final boolean closed = (boolean) engineIsClosed.invoke(engine);
                final String name = (String) engineGetName.invoke(engine);
                final Object type = engineGetType.invoke(engine);
                final String typeName = readEngineTypeName(type != null ? type : criType);
                final Optional<EngineVersion> version = readVersion(engineGetVersion.invoke(engine));
                final boolean isCri = engineCriClass.isInstance(engine);
                if (closed || !isCri) {
                    return new HeadlessEngineInfo(
                            false,
                            name,
                            typeName,
                            version,
                            !closed,
                            closed
                                    ? "Host CRI MotionSync engine is closed."
                                    : "Host MotionSync engine is not a CRI engine instance.");
                }
                return new HeadlessEngineInfo(
                        true, name, typeName, version, true, "Headless native CRI MotionSync engine is ready.");
            } catch (final Throwable ex) {
                FatalErrors.rethrowIfFatal(ex);
                throw new IllegalStateException("Failed to inspect CRI MotionSync engine: " + safeMessage(ex), ex);
            }
        }

        @Override
        public ProcessorHandle createProcessor(final List<MappingEntry> mappingEntries, final int sampleRate) {
            try {
                final Object criType = engineTypeCriField.invoke();
                final Object engine = motionSyncGetEngine.invoke(criType);
                if (engine == null || !engineCriClass.isInstance(engine) || (boolean) engineIsClosed.invoke(engine)) {
                    throw new IllegalStateException("Host CRI MotionSync engine is unavailable or closed.");
                }
                final Object mappingArray = Array.newInstance(mappingInfoClass, mappingEntries.size());
                for (int i = 0; i < mappingEntries.size(); i++) {
                    final MappingEntry entry = mappingEntries.get(i);
                    final Object nativeEntry = mappingInfoNew.invoke(
                            entry.audioParameterId(),
                            entry.modelParameterIds(),
                            entry.modelParameterValues(),
                            entry.scale(),
                            entry.enabled());
                    Array.set(mappingArray, i, nativeEntry);
                }
                final Object processor = engineCriCreateProcessor.invoke(engine, mappingArray, sampleRate);
                if (processor == null) {
                    throw new IllegalStateException("Host CRI engine returned null processor.");
                }
                return new ReflectiveProcessorHandle(processor);
            } catch (final IllegalArgumentException | IllegalStateException ex) {
                throw ex;
            } catch (final Throwable ex) {
                FatalErrors.rethrowIfFatal(ex);
                throw new IllegalStateException("Failed to create CRI MotionSync processor: " + safeMessage(ex), ex);
            }
        }

        private String readEngineTypeName(final Object engineType) {
            if (engineType == null) {
                return "";
            }
            try {
                final String name = (String) engineTypeGetName.invoke(engineType);
                return name != null ? name : engineType.toString();
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                return engineType.toString();
            }
        }

        private Optional<EngineVersion> readVersion(final Object versionObj) {
            if (versionObj == null) {
                return Optional.empty();
            }
            try {
                final int major = (int) engineVersionGetMajor.invoke(versionObj);
                final int minor = (int) engineVersionGetMinor.invoke(versionObj);
                final int patch = (int) engineVersionGetPatch.invoke(versionObj);
                final int number = (int) engineVersionGetVersionNumber.invoke(versionObj);
                return Optional.of(new EngineVersion(major, minor, patch, number, versionObj.toString()));
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                return Optional.empty();
            }
        }

        private final class ReflectiveProcessorHandle implements ProcessorHandle {

            private final Object processor;

            private ReflectiveProcessorHandle(final Object processor) {
                this.processor = processor;
            }

            @Override
            public AnalysisChunk analyze(
                    final float[] samples,
                    final int beginIndex,
                    final float blendRatio,
                    final int smoothing,
                    final float audioLevelEffectRatio) {
                try {
                    final Object result = processorAnalyze.invoke(
                            processor, samples, beginIndex, blendRatio, smoothing, audioLevelEffectRatio);
                    if (result == null) {
                        return new AnalysisChunk(null, 0);
                    }
                    final float[] values = (float[]) analysisResultGetValues.invoke(result);
                    final int processed = (int) analysisResultGetProcessedSampleCount.invoke(result);
                    return new AnalysisChunk(values, processed);
                } catch (final Throwable ex) {
                    FatalErrors.rethrowIfFatal(ex);
                    throw new IllegalStateException("Native CRI audio analysis failed: " + safeMessage(ex), ex);
                }
            }

            @Override
            public int sampleRate() {
                try {
                    return (int) processorGetSampleRate.invoke(processor);
                } catch (final Throwable ex) {
                    FatalErrors.rethrowIfFatal(ex);
                    throw new IllegalStateException("Failed to read processor sample rate: " + safeMessage(ex), ex);
                }
            }

            @Override
            public int bitDepth() {
                try {
                    return (int) processorGetBitDepth.invoke(processor);
                } catch (final Throwable ex) {
                    FatalErrors.rethrowIfFatal(ex);
                    throw new IllegalStateException("Failed to read processor bit depth: " + safeMessage(ex), ex);
                }
            }

            @Override
            public void close() throws IOException {
                try {
                    if (!(boolean) processorIsClosed.invoke(processor)) {
                        processorClose.invoke(processor);
                    }
                } catch (final IOException ex) {
                    throw ex;
                } catch (final Throwable ex) {
                    FatalErrors.rethrowIfFatal(ex);
                    throw new IOException("Failed to close native CRI processor: " + safeMessage(ex), ex);
                }
            }
        }
    }
}
