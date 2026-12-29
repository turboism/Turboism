package dev.turboism.sdk.cubism.physics;

/** Package-private validation helpers for {@link PhysicsSimulatorService} request records. */
final class PhysicsSimulatorRequestValidation {

    private PhysicsSimulatorRequestValidation() {}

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
