package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Explicit facial part assignments and optional per-part division overrides for Stage 1 of Auto
 * Generation of Facial Motion (Generate Facial Deformer).
 *
 * <p>Parts omitted from {@code divisionOverrides} retain Cubism Editor's native per-part default
 * conversion divisions and {@code 5x5} Bezier divisions.</p>
 *
 * @param partAssignments non-empty mapping from facial slots to model Part IDs
 * @param divisionOverrides optional per-part Bezier and conversion division overrides
 */
@CubismEditor(from = "5.0.00")
public record AutoFaceDeformerRequest(
        Map<AutoFacePartSlot, PartId> partAssignments,
        Map<AutoFacePartSlot, AutoFaceDeformerDivisions> divisionOverrides) {

    /**
     * Convenience constructor using Cubism's native per-part default divisions for all assigned
     * slots.
     *
     * @param partAssignments non-empty mapping from facial slots to model Part IDs
     */
    public AutoFaceDeformerRequest(final Map<AutoFacePartSlot, PartId> partAssignments) {
        this(partAssignments, Map.of());
    }

    /**
     * Validates that at least one part assignment is provided, verifies that any division
     * overrides target assigned slots, and defensively copies both maps.
     *
     * @param partAssignments the partAssignments value
     * @param divisionOverrides optional per-part division overrides (may be empty or {@code null})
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

        if (divisionOverrides == null || divisionOverrides.isEmpty()) {
            divisionOverrides = Map.of();
        } else {
            final EnumMap<AutoFacePartSlot, AutoFaceDeformerDivisions> overrideCopy =
                    new EnumMap<>(AutoFacePartSlot.class);
            for (final Map.Entry<AutoFacePartSlot, AutoFaceDeformerDivisions> entry : divisionOverrides.entrySet()) {
                final AutoFacePartSlot slot = Objects.requireNonNull(entry.getKey(), "divisionOverrides.slot");
                final AutoFaceDeformerDivisions divisions =
                        Objects.requireNonNull(entry.getValue(), "divisionOverrides." + slot.name());
                if (!copy.containsKey(slot)) {
                    throw new IllegalArgumentException(
                            "divisionOverrides contains slot not present in partAssignments: " + slot);
                }
                overrideCopy.put(slot, divisions);
            }
            divisionOverrides = Collections.unmodifiableMap(overrideCopy);
        }
    }
}
