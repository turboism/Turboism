package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Explicit facial deformer assignments and XY parameters for Stage 2 of Auto Generation of
 * Facial Motion (Generate Facial Motion).
 *
 * @param deformerAssignments non-empty mapping from facial motion slots to Warp Deformer IDs
 * @param xParameterId X-angle parameter (for example {@code ParamAngleX})
 * @param yParameterId Y-angle parameter (for example {@code ParamAngleY})
 * @param generateFourCorners whether to also generate the four diagonal corner keyforms
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceMotionRequest(
        Map<AutoFacePartSlot, DeformerId> deformerAssignments,
        ParameterId xParameterId,
        ParameterId yParameterId,
        boolean generateFourCorners) {

    /**
     * Validates non-empty deformer assignments, excludes eyeball-only slots, and checks distinct X/Y parameters.
     *
     * @param deformerAssignments the deformerAssignments value
     * @param xParameterId the xParameterId value
     * @param yParameterId the yParameterId value
     * @param generateFourCorners the generateFourCorners value
     */
    public AutoFaceMotionRequest {
        Objects.requireNonNull(deformerAssignments, "deformerAssignments");
        if (deformerAssignments.isEmpty()) {
            throw new IllegalArgumentException("deformerAssignments must not be empty");
        }
        Objects.requireNonNull(xParameterId, "xParameterId");
        Objects.requireNonNull(yParameterId, "yParameterId");
        if (xParameterId.equals(yParameterId)) {
            throw new IllegalArgumentException("xParameterId and yParameterId must be distinct");
        }
        final EnumMap<AutoFacePartSlot, DeformerId> copy = new EnumMap<>(AutoFacePartSlot.class);
        for (final Map.Entry<AutoFacePartSlot, DeformerId> entry : deformerAssignments.entrySet()) {
            final AutoFacePartSlot slot = Objects.requireNonNull(entry.getKey(), "slot");
            if (slot == AutoFacePartSlot.LEFT_EYE_BALL || slot == AutoFacePartSlot.RIGHT_EYE_BALL) {
                throw new IllegalArgumentException("Eyeball slot is only valid for deformer generation: " + slot);
            }
            copy.put(slot, Objects.requireNonNull(entry.getValue(), "deformerId"));
        }
        deformerAssignments = Collections.unmodifiableMap(copy);
    }
}
