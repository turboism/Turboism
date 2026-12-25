package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Tracked target reference and blend weight ({@code 0} to {@code 100}) for a Parameter Controller.
 *
 * <p>{@code mode}, {@code targetTrackGuid} and {@code contactClamp} are optional: {@code null}
 * keeps the existing host state on update and falls back to the host default on read.</p>
 *
 * @param targetControllerGuid non-blank GUID of the tracked target controller marker
 * @param weight tracking blend weight in the inclusive range {@code 0.0f} to {@code 100.0f}
 * @param mode tracked-target mode, or {@code null} to keep the current mode
 * @param targetTrackGuid non-blank GUID of the animation track that owns the target controller, or
 *     {@code null} when the target lives on the tracked model's own track
 * @param contactClamp contact clamps for {@link ParameterControllerTrackingMode#AIM} and
 *     {@link ParameterControllerTrackingMode#AREA_POSITION}, or {@code null} to keep the current
 *     clamps (both enabled by default)
 */
@CubismEditor(from = "5.2.00")
public record ParameterControllerTargetTracking(
        String targetControllerGuid,
        float weight,
        ParameterControllerTrackingMode mode,
        String targetTrackGuid,
        ParameterControllerContactClamp contactClamp) {

    /**
     * Backwards-compatible constructor without mode, track, or clamp information.
     *
     * @param targetControllerGuid non-blank GUID of the tracked target controller marker
     * @param weight tracking blend weight in the inclusive range {@code 0.0f} to {@code 100.0f}
     */
    public ParameterControllerTargetTracking(final String targetControllerGuid, final float weight) {
        this(targetControllerGuid, weight, null, null, null);
    }

    /**
     * Backwards-compatible constructor without an explicit target track.
     *
     * @param targetControllerGuid non-blank GUID of the tracked target controller marker
     * @param weight tracking blend weight in the inclusive range {@code 0.0f} to {@code 100.0f}
     * @param mode tracked-target mode, or {@code null} to keep the current mode
     * @param contactClamp contact clamps, or {@code null} to keep the current clamps
     */
    public ParameterControllerTargetTracking(
            final String targetControllerGuid,
            final float weight,
            final ParameterControllerTrackingMode mode,
            final ParameterControllerContactClamp contactClamp) {
        this(targetControllerGuid, weight, mode, null, contactClamp);
    }

    /**
     * Validates that targetControllerGuid is non-blank, weight is finite in [0, 100], and clamps
     * are only requested for a clamp-capable mode.
     *
     * @param targetControllerGuid the targetControllerGuid value
     * @param weight the weight value
     * @param mode the mode value
     * @param targetTrackGuid the targetTrackGuid value
     * @param contactClamp the contactClamp value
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
        if (contactClamp != null && mode != null && !mode.contactClampSupported()) {
            throw new IllegalArgumentException("contactClamp is only supported for AIM and AREA_POSITION tracking");
        }
    }

    /**
     * Returns the clamp state to apply, defaulting to {@link ParameterControllerContactClamp#DEFAULT}.
     *
     * @return the effective contact clamp
     */
    public ParameterControllerContactClamp contactClampOrDefault() {
        return contactClamp == null ? ParameterControllerContactClamp.DEFAULT : contactClamp;
    }
}
