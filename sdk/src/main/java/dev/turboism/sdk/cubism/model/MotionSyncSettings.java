package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileMode;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Typed read projection, replacement specification, and non-dialog baking contract for Cubism 5.0+
 * MotionSync settings ({@code CMotionSyncSettingSourceSet}).
 */
@CubismEditor(from = "5.0.00")
public interface MotionSyncSettings {

    /**
     * Returns every MotionSync setting configured on the active model in model order.
     *
     * @return ordered list of MotionSync settings
     */
    List<Setting> settings();

    /** MotionSync analysis engine type. */
    @CubismEditor(from = "5.0.00")
    enum SyncType {
        /** CRIWARE LipSync analysis engine. */
        CRI
    }

    /** MotionSync mapping use-case classification. */
    @CubismEditor(from = "5.0.00")
    enum UseCaseType {
        /** Mouth lip-sync use case. */
        MOUTH,
        /** General-purpose motion synchronization use case. */
        COMMON
    }

    /** Mapping mode connecting an audio feature to Cubism parameters. */
    @CubismEditor(from = "5.0.00")
    enum MappingType {
        /** Shape-based target value mapping. */
        SHAPE,
        /** Continuous influency weight/scale mapping. */
        INFLUENCY
    }

    /**
     * Post-processing parameters applied to analyzed MotionSync output.
     *
     * @param blendPercentage blend ratio percentage
     * @param smoothAmount smoothing window size ({@code >= 0})
     * @param sampleRate analysis sample rate in Hz (finite, {@code > 0})
     */
    @CubismEditor(from = "5.0.00")
    record PostProcessing(float blendPercentage, int smoothAmount, float sampleRate) {

        /**
         * Validates post-processing parameters.
         *
         * @param blendPercentage blend ratio percentage
         * @param smoothAmount smoothing window size ({@code >= 0})
         * @param sampleRate analysis sample rate in Hz (finite, {@code > 0})
         */
        public PostProcessing {
            if (!Float.isFinite(blendPercentage)) {
                throw new IllegalArgumentException("blendPercentage must be finite");
            }
            if (smoothAmount < 0) {
                throw new IllegalArgumentException("smoothAmount must be >= 0");
            }
            if (!Float.isFinite(sampleRate) || sampleRate <= 0.0f) {
                throw new IllegalArgumentException("sampleRate must be finite and > 0");
            }
        }
    }

    /**
     * Target Cubism parameter entry inside a MotionSync mapping.
     *
     * @param parameterId target model parameter identity
     * @param name display name stored in the MotionSync setting
     * @param min minimum parameter value
     * @param max maximum parameter value ({@code >= min})
     * @param damper damper factor
     * @param smooth smoothing amount ({@code >= 0})
     */
    @CubismEditor(from = "5.0.00")
    record CubismParameter(ParameterId parameterId, String name, float min, float max, float damper, int smooth) {

        /**
         * Validates a target Cubism parameter entry.
         *
         * @param parameterId target model parameter identity
         * @param name display name stored in the MotionSync setting
         * @param min minimum parameter value
         * @param max maximum parameter value ({@code >= min})
         * @param damper damper factor
         * @param smooth smoothing amount ({@code >= 0})
         */
        public CubismParameter {
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(name, "name");
            if (!Float.isFinite(min) || !Float.isFinite(max) || min > max) {
                throw new IllegalArgumentException("CubismParameter min/max must be finite with min <= max");
            }
            if (!Float.isFinite(damper)) {
                throw new IllegalArgumentException("CubismParameter damper must be finite");
            }
            if (smooth < 0) {
                throw new IllegalArgumentException("CubismParameter smooth must be >= 0");
            }
        }
    }

    /**
     * Audio analysis channel entry inside a MotionSync mapping.
     *
     * @param audioId audio channel identifier (for example {@code MouthOpen})
     * @param name display name
     * @param min optional minimum bound
     * @param max optional maximum bound
     * @param scale channel scale factor
     * @param enabled whether this audio channel is active
     */
    @CubismEditor(from = "5.0.00")
    record AudioParameter(
            String audioId, String name, Optional<Float> min, Optional<Float> max, float scale, boolean enabled) {

        /**
         * Validates an audio channel entry.
         *
         * @param audioId audio channel identifier
         * @param name display name
         * @param min optional minimum bound
         * @param max optional maximum bound
         * @param scale channel scale factor
         * @param enabled whether this audio channel is active
         */
        public AudioParameter {
            if (audioId == null || audioId.isBlank()) {
                throw new IllegalArgumentException("audioId must be non-blank");
            }
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(min, "min");
            Objects.requireNonNull(max, "max");
            min.ifPresent(value -> {
                if (!Float.isFinite(value)) {
                    throw new IllegalArgumentException("AudioParameter min must be finite");
                }
            });
            max.ifPresent(value -> {
                if (!Float.isFinite(value)) {
                    throw new IllegalArgumentException("AudioParameter max must be finite");
                }
            });
            if (!Float.isFinite(scale)) {
                throw new IllegalArgumentException("AudioParameter scale must be finite");
            }
        }
    }

    /** Mapping detail for a single target parameter within a {@link MappingItem}. */
    @CubismEditor(from = "5.0.00")
    sealed interface MappingDetail permits ShapeDetail, InfluencyDetail {

        /**
         * Audio channel identifier associated with this detail.
         *
         * @return audio channel identifier
         */
        String audioId();
    }

    /**
     * Shape-mode mapping detail assigning a target value for a parameter.
     *
     * @param audioId audio channel identifier
     * @param target target value
     */
    @CubismEditor(from = "5.0.00")
    record ShapeDetail(String audioId, float target) implements MappingDetail {

        /**
         * Validates a shape-mode mapping detail.
         *
         * @param audioId audio channel identifier
         * @param target target value
         */
        public ShapeDetail {
            if (audioId == null || audioId.isBlank()) {
                throw new IllegalArgumentException("audioId must be non-blank");
            }
            if (!Float.isFinite(target)) {
                throw new IllegalArgumentException("ShapeDetail target must be finite");
            }
        }
    }

    /**
     * Influency-mode mapping detail scaling and optionally reversing an audio channel's influence.
     *
     * @param audioId audio channel identifier
     * @param influence influence weight
     * @param scale scaling factor
     * @param reverse whether to invert the influence direction
     */
    @CubismEditor(from = "5.0.00")
    record InfluencyDetail(String audioId, float influence, float scale, boolean reverse) implements MappingDetail {

        /**
         * Validates an influency-mode mapping detail.
         *
         * @param audioId audio channel identifier
         * @param influence influence weight
         * @param scale scaling factor
         * @param reverse whether to invert the influence direction
         */
        public InfluencyDetail {
            if (audioId == null || audioId.isBlank()) {
                throw new IllegalArgumentException("audioId must be non-blank");
            }
            if (!Float.isFinite(influence) || !Float.isFinite(scale)) {
                throw new IllegalArgumentException("InfluencyDetail influence and scale must be finite");
            }
        }
    }

    /**
     * Per-audio-channel mapping item connecting one audio channel to one or more Cubism parameters.
     *
     * @param audioId audio channel identifier
     * @param type mapping mode ({@link MappingType#SHAPE} or {@link MappingType#INFLUENCY})
     * @param details ordered map from target {@link ParameterId} to {@link MappingDetail}
     */
    @CubismEditor(from = "5.0.00")
    record MappingItem(String audioId, MappingType type, Map<ParameterId, MappingDetail> details) {

        /**
         * Validates and defensively copies a per-audio-channel mapping item.
         *
         * @param audioId audio channel identifier
         * @param type mapping mode
         * @param details ordered map from target {@link ParameterId} to {@link MappingDetail}
         */
        public MappingItem {
            if (audioId == null || audioId.isBlank()) {
                throw new IllegalArgumentException("audioId must be non-blank");
            }
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(details, "details");
            final Map<ParameterId, MappingDetail> copy = new LinkedHashMap<>(details.size());
            for (final Map.Entry<ParameterId, MappingDetail> entry : details.entrySet()) {
                final ParameterId parameterId = Objects.requireNonNull(entry.getKey(), "detail parameterId");
                final MappingDetail detail = Objects.requireNonNull(entry.getValue(), "detail value");
                if (type == MappingType.SHAPE && !(detail instanceof ShapeDetail)) {
                    throw new IllegalArgumentException(
                            "SHAPE mapping item requires ShapeDetail for " + parameterId.value());
                }
                if (type == MappingType.INFLUENCY && !(detail instanceof InfluencyDetail)) {
                    throw new IllegalArgumentException(
                            "INFLUENCY mapping item requires InfluencyDetail for " + parameterId.value());
                }
                copy.put(parameterId, detail);
            }
            details = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Complete mapping configuration for one MotionSync setting.
     *
     * @param syncType analysis engine type
     * @param useCase mapping use-case classification
     * @param cubismParameters ordered target Cubism parameter entries
     * @param audioParameters ordered audio channel entries
     * @param mappingItems ordered map from audio ID to {@link MappingItem}
     */
    @CubismEditor(from = "5.0.00")
    record Mapping(
            SyncType syncType,
            UseCaseType useCase,
            List<CubismParameter> cubismParameters,
            List<AudioParameter> audioParameters,
            Map<String, MappingItem> mappingItems) {

        /**
         * Validates and defensively copies a mapping configuration.
         *
         * @param syncType analysis engine type
         * @param useCase mapping use-case classification
         * @param cubismParameters ordered target Cubism parameter entries
         * @param audioParameters ordered audio channel entries
         * @param mappingItems ordered map from audio ID to {@link MappingItem}
         */
        public Mapping {
            Objects.requireNonNull(syncType, "syncType");
            Objects.requireNonNull(useCase, "useCase");
            Objects.requireNonNull(cubismParameters, "cubismParameters");
            Objects.requireNonNull(audioParameters, "audioParameters");
            Objects.requireNonNull(mappingItems, "mappingItems");
            cubismParameters = List.copyOf(cubismParameters);
            audioParameters = List.copyOf(audioParameters);
            final Map<String, MappingItem> copy = new LinkedHashMap<>(mappingItems.size());
            for (final Map.Entry<String, MappingItem> entry : mappingItems.entrySet()) {
                final String key = entry.getKey();
                if (key == null || key.isBlank()) {
                    throw new IllegalArgumentException("mappingItems key must be non-blank");
                }
                copy.put(key, Objects.requireNonNull(entry.getValue(), "mappingItems value"));
            }
            mappingItems = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * One MotionSync setting ({@code CMotionSyncSettingSource}) attached to a model.
     *
     * @param id stable setting identifier
     * @param name display name
     * @param readyForAnalyze host readiness indicator for audio analysis (ignored on write)
     * @param postProcessing post-processing configuration
     * @param mapping audio-to-parameter mapping configuration
     */
    @CubismEditor(from = "5.0.00")
    record Setting(String id, String name, boolean readyForAnalyze, PostProcessing postProcessing, Mapping mapping) {

        /**
         * Validates one MotionSync setting.
         *
         * @param id stable setting identifier
         * @param name display name
         * @param readyForAnalyze host readiness indicator for audio analysis
         * @param postProcessing post-processing configuration
         * @param mapping audio-to-parameter mapping configuration
         */
        public Setting {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("MotionSync setting id must be non-blank");
            }
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(postProcessing, "postProcessing");
            Objects.requireNonNull(mapping, "mapping");
        }
    }

    /**
     * Immutable replacement specification for a model's entire MotionSync setting set.
     *
     * @param settings ordered settings with unique non-blank IDs
     */
    @CubismEditor(from = "5.0.00")
    record DocumentSpec(List<Setting> settings) {

        /**
         * Validates and defensively copies a replacement MotionSync setting set.
         *
         * @param settings ordered settings with unique non-blank IDs
         */
        public DocumentSpec {
            Objects.requireNonNull(settings, "settings");
            final Set<String> seenIds = new LinkedHashSet<>(settings.size());
            for (final Setting setting : settings) {
                Objects.requireNonNull(setting, "setting");
                if (!seenIds.add(setting.id())) {
                    throw new IllegalArgumentException("Duplicate MotionSync setting id: " + setting.id());
                }
            }
            settings = List.copyOf(settings);
        }
    }

    /**
     * Non-dialog MotionSync baking options mirroring {@code MotionSyncBakeSetting}.
     *
     * @param makingCurve whether curve fitting is requested
     * @param adjustTrackLength whether target animation track length may be extended to fit baked frames
     * @param audioLevelLimit minimum audio level threshold ({@code >= 0})
     * @param audioLevelEffectRatio effect ratio scaling audio level ({@code >= 0})
     */
    @CubismEditor(from = "5.0.00")
    record BakeOptions(
            boolean makingCurve, boolean adjustTrackLength, float audioLevelLimit, float audioLevelEffectRatio) {

        /**
         * Validates non-dialog MotionSync baking options.
         *
         * @param makingCurve whether curve fitting is requested
         * @param adjustTrackLength whether target animation track length may be extended
         * @param audioLevelLimit minimum audio level threshold ({@code >= 0})
         * @param audioLevelEffectRatio effect ratio scaling audio level ({@code >= 0})
         */
        public BakeOptions {
            if (!Float.isFinite(audioLevelLimit) || audioLevelLimit < 0.0f) {
                throw new IllegalArgumentException("audioLevelLimit must be finite and >= 0");
            }
            if (!Float.isFinite(audioLevelEffectRatio) || audioLevelEffectRatio < 0.0f) {
                throw new IllegalArgumentException("audioLevelEffectRatio must be finite and >= 0");
            }
        }

        /**
         * Returns default non-dialog MotionSync baking options.
         *
         * @return default baking options
         */
        public static BakeOptions defaults() {
            return new BakeOptions(true, false, 0.0f, 1.0f);
        }
    }

    /**
     * Optional animation timeline target into which baked MotionSync keyframes are written.
     *
     * @param animationName display name of the open {@link AnimationDocument}
     * @param sceneGuid host guid of the target {@link AnimationScene}
     * @param trackGuid host guid of the target Live2D model {@link AnimationTrack}
     */
    @CubismEditor(from = "5.0.00")
    record BakeTarget(String animationName, String sceneGuid, String trackGuid) {

        /**
         * Validates a timeline bake target.
         *
         * @param animationName display name of the open {@link AnimationDocument}
         * @param sceneGuid host guid of the target {@link AnimationScene}
         * @param trackGuid host guid of the target Live2D model {@link AnimationTrack}
         */
        public BakeTarget {
            if (animationName == null || animationName.isBlank()) {
                throw new IllegalArgumentException("animationName must be non-blank");
            }
            if (sceneGuid == null || sceneGuid.isBlank()) {
                throw new IllegalArgumentException("sceneGuid must be non-blank");
            }
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
        }
    }

    /**
     * Request for non-dialog programmatic MotionSync baking.
     *
     * @param settingId ID of the MotionSync setting on the active model to bake
     * @param audioFile path to the local audio file to analyze
     * @param framesPerSecond target timeline FPS (finite, {@code > 0})
     * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
     * @param options baking options
     * @param target optional animation track into which baked keyframes are written
     */
    @CubismEditor(from = "5.0.00")
    record BakeRequest(
            String settingId,
            Path audioFile,
            double framesPerSecond,
            int startFrame,
            BakeOptions options,
            Optional<BakeTarget> target) {

        /**
         * Validates a MotionSync baking request.
         *
         * @param settingId ID of the MotionSync setting on the active model to bake
         * @param audioFile path to the local audio file to analyze
         * @param framesPerSecond target timeline FPS (finite, {@code > 0})
         * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
         * @param options baking options
         * @param target optional animation track into which baked keyframes are written
         */
        public BakeRequest {
            if (settingId == null || settingId.isBlank()) {
                throw new IllegalArgumentException("settingId must be non-blank");
            }
            Objects.requireNonNull(audioFile, "audioFile");
            if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
            }
            if (startFrame < 0) {
                throw new IllegalArgumentException("startFrame must be >= 0");
            }
            Objects.requireNonNull(options, "options");
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Capability-safe request for non-dialog programmatic MotionSync baking using an opaque
     * {@link UserFileHandle} read grant instead of a raw filesystem {@link Path}.
     *
     * @param settingId ID of the MotionSync setting on the active model to bake
     * @param audioFile active {@link UserFileMode#READ} grant for the audio file to analyze
     * @param framesPerSecond target timeline FPS (finite, {@code > 0})
     * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
     * @param options baking options
     * @param target optional animation track into which baked keyframes are written
     */
    @CubismEditor(from = "5.0.00")
    record UserFileBakeRequest(
            String settingId,
            UserFileHandle audioFile,
            double framesPerSecond,
            int startFrame,
            BakeOptions options,
            Optional<BakeTarget> target) {

        /**
         * Validates a capability-safe MotionSync baking request.
         *
         * @param settingId ID of the MotionSync setting on the active model to bake
         * @param audioFile active {@link UserFileMode#READ} grant for the audio file to analyze
         * @param framesPerSecond target timeline FPS (finite, {@code > 0})
         * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
         * @param options baking options
         * @param target optional animation track into which baked keyframes are written
         */
        public UserFileBakeRequest {
            if (settingId == null || settingId.isBlank()) {
                throw new IllegalArgumentException("settingId must be non-blank");
            }
            Objects.requireNonNull(audioFile, "audioFile");
            if (audioFile.state() != UserFileHandleState.ACTIVE) {
                throw new IllegalArgumentException("audioFile grant must be active");
            }
            if (audioFile.mode() != UserFileMode.READ) {
                throw new IllegalArgumentException("audioFile grant mode must be READ");
            }
            if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
            }
            if (startFrame < 0) {
                throw new IllegalArgumentException("startFrame must be >= 0");
            }
            Objects.requireNonNull(options, "options");
            Objects.requireNonNull(target, "target");
        }
    }

    /**
     * Request for non-dialog programmatic MotionSync baking against a specific
     * {@link AnimationTrack}'s accessible MotionSync setting.
     *
     * @param audioFile path to the local audio file to analyze
     * @param framesPerSecond target timeline FPS (finite, {@code > 0})
     * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
     * @param options baking options
     * @param commitToTrack whether baked keyframes should be written to this track on the EDT
     */
    @CubismEditor(from = "5.0.00")
    record TrackBakeRequest(
            Path audioFile, double framesPerSecond, int startFrame, BakeOptions options, boolean commitToTrack) {

        /**
         * Validates a track-level MotionSync baking request.
         *
         * @param audioFile path to the local audio file to analyze
         * @param framesPerSecond target timeline FPS (finite, {@code > 0})
         * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
         * @param options baking options
         * @param commitToTrack whether baked keyframes should be written to this track on the EDT
         */
        public TrackBakeRequest {
            Objects.requireNonNull(audioFile, "audioFile");
            if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
            }
            if (startFrame < 0) {
                throw new IllegalArgumentException("startFrame must be >= 0");
            }
            Objects.requireNonNull(options, "options");
        }
    }

    /**
     * Capability-safe request for non-dialog programmatic MotionSync baking against a specific
     * {@link AnimationTrack}'s accessible MotionSync setting using an opaque {@link UserFileHandle}
     * read grant instead of a raw filesystem {@link Path}.
     *
     * @param audioFile active {@link UserFileMode#READ} grant for the audio file to analyze
     * @param framesPerSecond target timeline FPS (finite, {@code > 0})
     * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
     * @param options baking options
     * @param commitToTrack whether baked keyframes should be written to this track on the EDT
     */
    @CubismEditor(from = "5.0.00")
    record UserFileTrackBakeRequest(
            UserFileHandle audioFile,
            double framesPerSecond,
            int startFrame,
            BakeOptions options,
            boolean commitToTrack) {

        /**
         * Validates a capability-safe track-level MotionSync baking request.
         *
         * @param audioFile active {@link UserFileMode#READ} grant for the audio file to analyze
         * @param framesPerSecond target timeline FPS (finite, {@code > 0})
         * @param startFrame first timeline frame for baked keyframes ({@code >= 0})
         * @param options baking options
         * @param commitToTrack whether baked keyframes should be written to this track on the EDT
         */
        public UserFileTrackBakeRequest {
            Objects.requireNonNull(audioFile, "audioFile");
            if (audioFile.state() != UserFileHandleState.ACTIVE) {
                throw new IllegalArgumentException("audioFile grant must be active");
            }
            if (audioFile.mode() != UserFileMode.READ) {
                throw new IllegalArgumentException("audioFile grant mode must be READ");
            }
            if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
            }
            if (startFrame < 0) {
                throw new IllegalArgumentException("startFrame must be >= 0");
            }
            Objects.requireNonNull(options, "options");
        }
    }

    /**
     * One baked MotionSync parameter keyframe sample.
     *
     * @param frame timeline frame index
     * @param value evaluated parameter value
     */
    @CubismEditor(from = "5.0.00")
    record BakedKeyframe(int frame, float value) {

        /**
         * Validates a baked keyframe sample.
         *
         * @param frame timeline frame index
         * @param value evaluated parameter value
         */
        public BakedKeyframe {
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("BakedKeyframe value must be finite");
            }
        }
    }

    /**
     * Result of a non-dialog programmatic MotionSync baking run.
     *
     * @param settingId ID of the MotionSync setting that was baked
     * @param framesPerSecond timeline FPS used for baking
     * @param startFrame first timeline frame of the baked span
     * @param frameCount total number of analyzed timeline frames
     * @param keyframesWritten number of keyframes written to the target animation track ({@code 0} when no target was specified)
     * @param parameterKeyframes immutable map from parameter ID to ordered baked keyframes
     */
    @CubismEditor(from = "5.0.00")
    record BakeResult(
            String settingId,
            double framesPerSecond,
            int startFrame,
            int frameCount,
            int keyframesWritten,
            Map<ParameterId, List<BakedKeyframe>> parameterKeyframes) {

        /**
         * Validates and defensively copies a MotionSync baking result.
         *
         * @param settingId ID of the MotionSync setting that was baked
         * @param framesPerSecond timeline FPS used for baking
         * @param startFrame first timeline frame of the baked span
         * @param frameCount total number of analyzed timeline frames
         * @param keyframesWritten number of keyframes written to the target animation track
         * @param parameterKeyframes immutable map from parameter ID to ordered baked keyframes
         */
        public BakeResult {
            if (settingId == null || settingId.isBlank()) {
                throw new IllegalArgumentException("settingId must be non-blank");
            }
            if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
            }
            if (startFrame < 0 || frameCount < 0 || keyframesWritten < 0) {
                throw new IllegalArgumentException("startFrame, frameCount, and keyframesWritten must be >= 0");
            }
            Objects.requireNonNull(parameterKeyframes, "parameterKeyframes");
            final Map<ParameterId, List<BakedKeyframe>> copy = new LinkedHashMap<>(parameterKeyframes.size());
            for (final Map.Entry<ParameterId, List<BakedKeyframe>> entry : parameterKeyframes.entrySet()) {
                copy.put(
                        Objects.requireNonNull(entry.getKey(), "parameterId"),
                        List.copyOf(Objects.requireNonNull(entry.getValue(), "keyframes")));
            }
            parameterKeyframes = Collections.unmodifiableMap(copy);
        }
    }
}
