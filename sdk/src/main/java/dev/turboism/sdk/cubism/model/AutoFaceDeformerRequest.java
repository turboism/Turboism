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
        Map<AutoFacePartSlot, PartId> partAssignments, Map<AutoFacePartSlot, Divisions> divisionOverrides) {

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
            final EnumMap<AutoFacePartSlot, Divisions> overrideCopy = new EnumMap<>(AutoFacePartSlot.class);
            for (final Map.Entry<AutoFacePartSlot, Divisions> entry : divisionOverrides.entrySet()) {
                final AutoFacePartSlot slot = Objects.requireNonNull(entry.getKey(), "divisionOverrides.slot");
                final Divisions divisions =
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

    /**
     * Per-part Bezier and conversion division counts for Stage 1 of Auto Generation of Facial
     * Motion (Generate Facial Deformer).
     *
     * <p>Valid ranges match Cubism Editor's native {@code CSlidableInt} controls: Bezier divisions
     * ({@code bezierX}, {@code bezierY}) must be in {@code [2, 100]} and conversion divisions
     * ({@code conversionX}, {@code conversionY}) must be in {@code [1, 100]}.</p>
     *
     * @param bezierX horizontal Bezier division count ({@code 2..100})
     * @param bezierY vertical Bezier division count ({@code 2..100})
     * @param conversionX horizontal conversion division count ({@code 1..100})
     * @param conversionY vertical conversion division count ({@code 1..100})
     */
    @CubismEditor(from = "5.0.00")
    public record Divisions(int bezierX, int bezierY, int conversionX, int conversionY) {

        /** Minimum allowed Bezier division count. */
        public static final int MIN_BEZIER = 2;

        /** Maximum allowed Bezier division count. */
        public static final int MAX_BEZIER = 100;

        /** Minimum allowed conversion division count. */
        public static final int MIN_CONVERSION = 1;

        /** Maximum allowed conversion division count. */
        public static final int MAX_CONVERSION = 100;

        /**
         * Validates that Bezier and conversion division counts are within Cubism's supported
         * bounds.
         *
         * @param bezierX horizontal Bezier division count ({@code 2..100})
         * @param bezierY vertical Bezier division count ({@code 2..100})
         * @param conversionX horizontal conversion division count ({@code 1..100})
         * @param conversionY vertical conversion division count ({@code 1..100})
         */
        public Divisions {
            validateRange("bezierX", bezierX, MIN_BEZIER, MAX_BEZIER);
            validateRange("bezierY", bezierY, MIN_BEZIER, MAX_BEZIER);
            validateRange("conversionX", conversionX, MIN_CONVERSION, MAX_CONVERSION);
            validateRange("conversionY", conversionY, MIN_CONVERSION, MAX_CONVERSION);
        }

        private static void validateRange(final String field, final int value, final int min, final int max) {
            if (value < min || value > max) {
                throw new IllegalArgumentException(
                        field + " must be between " + min + " and " + max + ", got " + value);
            }
        }
    }
}
