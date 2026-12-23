package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Explicit facial part assignments for Stage 1 of Auto Generation of Facial Motion
 * (Generate Facial Deformer).
 *
 * @param partAssignments non-empty mapping from facial slots to model Part IDs
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceDeformerRequest(Map<AutoFacePartSlot, PartId> partAssignments) {

    /**
     * Validates that at least one part assignment is provided and defensively copies the map.
     *
     * @param partAssignments the partAssignments value
     */
    public AutoFaceDeformerRequest {
        Objects.requireNonNull(partAssignments, "partAssignments");
        if (partAssignments.isEmpty()) {
            throw new IllegalArgumentException("partAssignments must not be empty");
        }
        final EnumMap<AutoFacePartSlot, PartId> copy = new EnumMap<>(AutoFacePartSlot.class);
        for (final Map.Entry<AutoFacePartSlot, PartId> entry : partAssignments.entrySet()) {
            copy.put(
                    Objects.requireNonNull(entry.getKey(), "slot"), Objects.requireNonNull(entry.getValue(), "partId"));
        }
        partAssignments = Collections.unmodifiableMap(copy);
    }
}
