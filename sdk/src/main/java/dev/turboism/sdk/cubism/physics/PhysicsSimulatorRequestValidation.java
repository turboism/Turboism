package dev.turboism.sdk.cubism.physics;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Package-private validation helpers for {@link PhysicsSimulatorService} request records. */
final class PhysicsSimulatorRequestValidation {

    private PhysicsSimulatorRequestValidation() {}

    static void validateNormalizationRange(final float min, final float defaultValue, final float max) {
        if (!Float.isFinite(min) || !Float.isFinite(defaultValue) || !Float.isFinite(max)) {
            throw new IllegalArgumentException("Normalization bounds must be finite.");
        }
    }

    static void validateInputPresetEntry(final String parameterId, final String type, final float weight) {
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(type, "type");
        if (parameterId.isBlank() || type.isBlank() || !Float.isFinite(weight)) {
            throw new IllegalArgumentException("Invalid physics input preset entry.");
        }
    }

    static void validatePendulumVertex(
            final int index,
            final float x,
            final float y,
            final float mobility,
            final float delay,
            final float acceleration,
            final float length) {
        if (index < 0
                || !Float.isFinite(x)
                || !Float.isFinite(y)
                || !Float.isFinite(mobility)
                || !Float.isFinite(delay)
                || !Float.isFinite(acceleration)
                || !Float.isFinite(length)
                || length < 0.0F) {
            throw new IllegalArgumentException("Invalid pendulum preset vertex.");
        }
    }

    static void requireNonBlank(final String value, final String fieldName, final String message) {
        Objects.requireNonNull(value, fieldName);
        if (value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }

    static String validateApplyPreset(
            final String groupId,
            final String groupName,
            final String inputPresetName,
            final String pendulumPresetName) {
        requireNonBlank(groupId, "groupId", "groupId must not be blank.");
        if ((inputPresetName == null || inputPresetName.isBlank())
                && (pendulumPresetName == null || pendulumPresetName.isBlank())) {
            throw new IllegalArgumentException("At least one of inputPresetName or pendulumPresetName is required.");
        }
        return groupName == null || groupName.isBlank() ? groupId : groupName;
    }

    static void validateSimulationRequest(final int stepsPerSweep, final float excitationAmplitude) {
        if (stepsPerSweep <= 0 || !Float.isFinite(excitationAmplitude) || excitationAmplitude <= 0.0F) {
            throw new IllegalArgumentException("Invalid physics simulation request.");
        }
    }

    static void validateOutputAdjustment(
            final PhysicsSimulatorService.OutputAdjustmentAction action,
            final float targetPercent,
            final float maxScale) {
        Objects.requireNonNull(action, "action");
        if (!Float.isFinite(targetPercent) || targetPercent <= 0.0F || !Float.isFinite(maxScale) || maxScale <= 0.0F) {
            throw new IllegalArgumentException("targetPercent and maxScale must be positive finite numbers.");
        }
    }

    static void validateCursorTrackingBinding(
            final String parameterId, final PhysicsSimulatorService.CursorAxis axis, final float weight) {
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(axis, "axis");
        if (parameterId.isBlank() || !Float.isFinite(weight)) {
            throw new IllegalArgumentException("Invalid cursor tracking binding.");
        }
    }

    static void validateFiniteWeight(final Float weight) {
        if (weight != null && !Float.isFinite(weight)) {
            throw new IllegalArgumentException("Scene group item weight must be finite.");
        }
    }

    static PhysicsSimulatorService.TransientSimulationRequest stepHoldRequest(
            final List<String> groupIds, final int traceSampleInterval) {
        return new PhysicsSimulatorService.TransientSimulationRequest(
                groupIds,
                PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT,
                List.of(PhysicsSimulatorService.TransientSimulationRequest.SCENARIO_STEP_HOLD),
                PhysicsSimulatorService.TransientSimulationRequest.STEP_HOLD_WARMUP_FRAMES,
                PhysicsSimulatorService.TransientSimulationRequest.STEP_HOLD_EXCITATION_FRAMES,
                PhysicsSimulatorService.TransientSimulationRequest.STEP_HOLD_DECAY_FRAMES,
                1.0F,
                false,
                PhysicsSimulatorService.TransientSimulationRequest.DEFAULT_MAX_SATURATION_TIME_RATIO,
                PhysicsSimulatorService.TransientSimulationRequest.DEFAULT_MAX_RESIDUAL_AFTER_2S_PERCENT,
                true,
                traceSampleInterval,
                PhysicsSimulatorService.TransientSimulationRequest.DEFAULT_MAX_TOTAL_FRAMES);
    }

    static <T> List<T> copyOrEmpty(final List<T> items) {
        return items == null ? List.of() : List.copyOf(items);
    }

    static <K, V> Map<K, V> copyOrEmpty(final Map<K, V> map) {
        return map == null ? Map.of() : Map.copyOf(map);
    }

    static String nonNullOrEmpty(final String value) {
        return value == null ? "" : value;
    }

    static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("Physics simulator service is unavailable.");
    }

    static String validateTransientRequest(
            final String rawMode,
            final int warmupFrames,
            final int excitationFrames,
            final int decayFrames,
            final float excitationAmplitude,
            final float maxSaturationTimeRatio,
            final float maxResidualAfter2sPercent,
            final int traceSampleInterval,
            final int maxTotalFrames) {
        final String mode = rawMode == null || rawMode.isBlank()
                ? PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT
                : rawMode;
        if (!PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT.equals(mode)
                && !PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE.equals(mode)) {
            throw new IllegalArgumentException("mode must be '"
                    + PhysicsSimulatorService.TransientSimulationRequest.MODE_TRANSIENT
                    + "' or '"
                    + PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE
                    + "'.");
        }
        if (warmupFrames < 0 || excitationFrames <= 0 || decayFrames <= 0) {
            throw new IllegalArgumentException(
                    "warmupFrames must be >= 0 and excitationFrames/decayFrames must be > 0.");
        }
        if (!Float.isFinite(excitationAmplitude) || excitationAmplitude <= 0.0F) {
            throw new IllegalArgumentException("excitationAmplitude must be a positive finite number.");
        }
        if (!Float.isFinite(maxSaturationTimeRatio)
                || maxSaturationTimeRatio <= 0.0F
                || maxSaturationTimeRatio > 1.0F) {
            throw new IllegalArgumentException("maxSaturationTimeRatio must be in (0, 1].");
        }
        if (!Float.isFinite(maxResidualAfter2sPercent) || maxResidualAfter2sPercent <= 0.0F) {
            throw new IllegalArgumentException("maxResidualAfter2sPercent must be a positive finite number.");
        }
        if (traceSampleInterval <= 0) {
            throw new IllegalArgumentException("traceSampleInterval must be positive.");
        }
        if (maxTotalFrames <= 0
                || maxTotalFrames > PhysicsSimulatorService.TransientSimulationRequest.HARD_MAX_TOTAL_FRAMES) {
            throw new IllegalArgumentException("maxTotalFrames must be in 1.."
                    + PhysicsSimulatorService.TransientSimulationRequest.HARD_MAX_TOTAL_FRAMES
                    + ".");
        }
        return mode;
    }

    static void validateReleaseResponseMetric(
            final String scenario, final String groupId, final String inputParameterId, final int rampFrames) {
        Objects.requireNonNull(scenario, "scenario");
        Objects.requireNonNull(groupId, "groupId");
        Objects.requireNonNull(inputParameterId, "inputParameterId");
        if (rampFrames <= 0) {
            throw new IllegalArgumentException("rampFrames must be positive.");
        }
    }

    static PhysicsSimulatorService.SimulatorWindowState closedWindowState(final boolean available) {
        return new PhysicsSimulatorService.SimulatorWindowState(
                available,
                false,
                PhysicsSimulatorService.SimulatorTab.PHYSICS,
                "",
                true,
                false,
                false,
                false,
                false,
                false,
                false,
                true,
                null,
                1.0F,
                PhysicsSimulatorService.PreviewMode.MODE_A,
                false,
                false,
                false,
                PhysicsSimulatorService.FadeType.NONE,
                1000,
                0,
                "",
                "");
    }
}
