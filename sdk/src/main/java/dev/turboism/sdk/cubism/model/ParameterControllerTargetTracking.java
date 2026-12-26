package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Tracked target reference, assessor mode, contact-clamping flags, optional cross-track GUID,
 * and blend weight ({@code 0} to {@code 100}) for a Parameter Controller.
 *
 * @param targetControllerGuid non-blank GUID of the tracked target controller marker
 * @param weight tracking blend weight in the inclusive range {@code 0.0f} to {@code 100.0f}
 * @param mode optional target-assessor mode; when {@code null} on write, inferred from owner and
 *     target controller kinds
 * @param enablePreStartContact whether pre-start contact clamping is enabled (used by {@code AIM}
 *     and {@code AREA_POSITION} assessors)
 * @param enablePostEndContact whether post-end contact clamping is enabled (used by {@code AIM}
 *     and {@code AREA_POSITION} assessors)
 * @param targetTrackGuid optional non-blank animation track GUID owning the target marker for
 *     cross-track tracking or disambiguation
 */
@CubismEditor(from = "5.2.00")
public record ParameterControllerTargetTracking(
        String targetControllerGuid,
        float weight,
        ParameterControllerAssessorMode mode,
        boolean enablePreStartContact,
        boolean enablePostEndContact,
        String targetTrackGuid) {

    /**
     * Backwards-compatible constructor specifying only target GUID and blend weight.
     *
     * @param targetControllerGuid non-blank GUID of the tracked target controller marker
     * @param weight tracking blend weight in the inclusive range {@code 0.0f} to {@code 100.0f}
     */
    public ParameterControllerTargetTracking(final String targetControllerGuid, final float weight) {
        this(targetControllerGuid, weight, null, false, false, null);
    }

    /**
     * Validates that targetControllerGuid is non-blank, weight is finite in [0, 100], and
     * targetTrackGuid is non-blank when provided.
     *
     * @param targetControllerGuid the targetControllerGuid value
     * @param weight the weight value
     * @param mode optional target-assessor mode
     * @param enablePreStartContact pre-start contact clamping flag
     * @param enablePostEndContact post-end contact clamping flag
     * @param targetTrackGuid optional cross-track GUID
     */
    public ParameterControllerTargetTracking {
        if (targetControllerGuid == null || targetControllerGuid.isBlank()) {
            throw new IllegalArgumentException("targetControllerGuid must be non-blank");
        }
        if (!Float.isFinite(weight) || weight < 0.0F || weight > 100.0F) {
            throw new IllegalArgumentException("weight must be finite and within [0, 100]");
        }
        if (targetTrackGuid != null && targetTrackGuid.isBlank()) {
            throw new IllegalArgumentException("targetTrackGuid must not be blank when provided");
        }
    }
}
