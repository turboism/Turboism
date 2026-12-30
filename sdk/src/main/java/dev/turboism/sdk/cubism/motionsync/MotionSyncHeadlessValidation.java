package dev.turboism.sdk.cubism.motionsync;

import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.HeadlessAnalysisRequest;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService.PcmAudioBuffer;
import dev.turboism.sdk.ui.UserFileHandle;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Package-private validation and factory helpers for headless MotionSync SDK value records.
 */
final class MotionSyncHeadlessValidation {

    private MotionSyncHeadlessValidation() {}

    static void validatePresetEntry(final String id, final String name) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Preset id must be non-blank.");
        }
        Objects.requireNonNull(name, "name");
    }

    static void validateCreatePresetRequest(final String id, final String name) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Preset id must be non-blank.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Preset name must be non-blank.");
        }
    }

    static void requireNonNegative(final int value, final String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must be >= 0.");
        }
    }

    static void validateOwAudioControlRequest(
            final MotionSyncService.OwAudioControlAction action, final Boolean repeat, final String selectedSettingId) {
        if (selectedSettingId != null && selectedSettingId.isBlank()) {
            throw new IllegalArgumentException("selectedSettingId must not be blank when provided.");
        }
        if (action == null && repeat == null && selectedSettingId == null) {
            throw new IllegalArgumentException(
                    "At least one of action, repeat, or selectedSettingId must be provided.");
        }
    }

    static MotionSyncService.OwAudioPreviewState closedPreviewState(
            final boolean available, final boolean analyzedResultSupported, final String capabilityNote) {
        return new MotionSyncService.OwAudioPreviewState(
                available,
                false,
                false,
                "",
                false,
                false,
                0L,
                "",
                analyzedResultSupported,
                capabilityNote,
                Optional.empty());
    }

    static String normalizeEngineDisplayString(
            final int major, final int minor, final int patch, final int versionNumber, final String displayString) {
        if (major < 0 || minor < 0 || patch < 0 || versionNumber < 0) {
            throw new IllegalArgumentException("EngineVersion components must be >= 0.");
        }
        return (displayString == null || displayString.isBlank()) ? major + "." + minor + "." + patch : displayString;
    }

    static float[] validateAndCopyPcm(final float[] samples, final int sampleRate) {
        if (samples == null || samples.length == 0) {
            throw new IllegalArgumentException("PCM samples must be non-empty.");
        }
        if (sampleRate < PcmAudioBuffer.MIN_SAMPLE_RATE || sampleRate > PcmAudioBuffer.MAX_SAMPLE_RATE) {
            throw new IllegalArgumentException("sampleRate must be within ["
                    + PcmAudioBuffer.MIN_SAMPLE_RATE
                    + ", "
                    + PcmAudioBuffer.MAX_SAMPLE_RATE
                    + "].");
        }
        return samples.clone();
    }

    static void validateHeadlessRequest(
            final Optional<Path> audioFile,
            final Optional<UserFileHandle> audioHandle,
            final Optional<PcmAudioBuffer> pcmAudio,
            final Optional<String> settingId,
            final Optional<MotionSyncSettings.Setting> setting,
            final Optional<MotionSyncSettings.Mapping> mapping,
            final double framesPerSecond,
            final int startFrame,
            final Optional<Integer> endFrame,
            final int frameStep,
            final float audioLevelEffectRatio) {
        final int audioSources =
                (audioFile.isPresent() ? 1 : 0) + (audioHandle.isPresent() ? 1 : 0) + (pcmAudio.isPresent() ? 1 : 0);
        if (audioSources != 1) {
            throw new IllegalArgumentException("Exactly one of audioFile, audioHandle, or pcmAudio must be provided.");
        }
        final int settingSources =
                (settingId.isPresent() ? 1 : 0) + (setting.isPresent() ? 1 : 0) + (mapping.isPresent() ? 1 : 0);
        if (settingSources > 1) {
            throw new IllegalArgumentException("At most one of settingId, setting, or mapping may be provided.");
        }
        if (settingId.isPresent() && settingId.get().isBlank()) {
            throw new IllegalArgumentException("settingId must not be blank when provided.");
        }
        if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0 || framesPerSecond > 1000.0) {
            throw new IllegalArgumentException("framesPerSecond must be finite and within (0, 1000].");
        }
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame must be >= 0.");
        }
        if (endFrame.isPresent() && endFrame.get() < startFrame) {
            throw new IllegalArgumentException("endFrame must be >= startFrame.");
        }
        if (frameStep < 1) {
            throw new IllegalArgumentException("frameStep must be >= 1.");
        }
        if (!Float.isFinite(audioLevelEffectRatio) || audioLevelEffectRatio < 0.0f || audioLevelEffectRatio > 1.0f) {
            throw new IllegalArgumentException("audioLevelEffectRatio must be finite and within [0.0, 1.0].");
        }
    }

    static HeadlessAnalysisRequest forWavPath(
            final Path audioFile, final String settingId, final double framesPerSecond) {
        Objects.requireNonNull(audioFile, "audioFile");
        return new HeadlessAnalysisRequest(
                Optional.of(audioFile),
                Optional.empty(),
                Optional.empty(),
                Optional.ofNullable(settingId),
                Optional.empty(),
                Optional.empty(),
                framesPerSecond,
                0,
                Optional.empty(),
                1,
                HeadlessAnalysisRequest.DEFAULT_AUDIO_LEVEL_EFFECT_RATIO);
    }

    static HeadlessAnalysisRequest forUserFile(
            final UserFileHandle audioHandle, final String settingId, final double framesPerSecond) {
        Objects.requireNonNull(audioHandle, "audioHandle");
        return new HeadlessAnalysisRequest(
                Optional.empty(),
                Optional.of(audioHandle),
                Optional.empty(),
                Optional.ofNullable(settingId),
                Optional.empty(),
                Optional.empty(),
                framesPerSecond,
                0,
                Optional.empty(),
                1,
                HeadlessAnalysisRequest.DEFAULT_AUDIO_LEVEL_EFFECT_RATIO);
    }

    static HeadlessAnalysisRequest forPcmAudio(
            final PcmAudioBuffer pcmAudio, final MotionSyncSettings.Mapping mapping, final double framesPerSecond) {
        Objects.requireNonNull(pcmAudio, "pcmAudio");
        Objects.requireNonNull(mapping, "mapping");
        return new HeadlessAnalysisRequest(
                Optional.empty(),
                Optional.empty(),
                Optional.of(pcmAudio),
                Optional.empty(),
                Optional.empty(),
                Optional.of(mapping),
                framesPerSecond,
                0,
                Optional.empty(),
                1,
                HeadlessAnalysisRequest.DEFAULT_AUDIO_LEVEL_EFFECT_RATIO);
    }

    static Map<String, Float> copyAnalyzedFrameValues(final int frameIndex, final Map<String, Float> parameterValues) {
        if (frameIndex < 0) {
            throw new IllegalArgumentException("frameIndex must be >= 0.");
        }
        final Map<String, Float> copy = new LinkedHashMap<>();
        if (parameterValues != null) {
            for (final Map.Entry<String, Float> entry : parameterValues.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && Float.isFinite(entry.getValue())) {
                    copy.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    static void validateHeadlessResult(
            final int sampleRate,
            final int bitDepth,
            final double framesPerSecond,
            final int totalFrameCount,
            final int startFrame,
            final int frameStep) {
        if (sampleRate < 0) {
            throw new IllegalArgumentException("sampleRate must be >= 0.");
        }
        if (bitDepth < 0) {
            throw new IllegalArgumentException("bitDepth must be >= 0.");
        }
        if (!Double.isFinite(framesPerSecond) || framesPerSecond < 0.0) {
            throw new IllegalArgumentException("framesPerSecond must be finite and >= 0.");
        }
        if (totalFrameCount < 0) {
            throw new IllegalArgumentException("totalFrameCount must be >= 0.");
        }
        if (startFrame < 0) {
            throw new IllegalArgumentException("startFrame must be >= 0.");
        }
        if (frameStep < 1) {
            throw new IllegalArgumentException("frameStep must be >= 1.");
        }
    }
}
