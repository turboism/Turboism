package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Tracked target reference and blend weight ({@code 0} to {@code 100}) for a Parameter Controller.
 *
 * @param targetControllerGuid non-blank GUID of the tracked target controller marker
 * @param weight tracking blend weight in the inclusive range {@code 0.0f} to {@code 100.0f}
 */
@CubismEditor(from = "5.2.00")
public record ParameterControllerTargetTracking(String targetControllerGuid, float weight) {

    /**
     * Validates that targetControllerGuid is non-blank and weight is finite in [0, 100].
     *
     * @param targetControllerGuid the targetControllerGuid value
     * @param weight the weight value
     */
    public ParameterControllerTargetTracking {
        if (targetControllerGuid == null || targetControllerGuid.isBlank()) {
            throw new IllegalArgumentException("targetControllerGuid must be non-blank");
        }
        if (!Float.isFinite(weight) || weight < 0.0F || weight > 100.0F) {
            throw new IllegalArgumentException("weight must be finite and within [0, 100]");
        }
    }
}
