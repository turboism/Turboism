package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Detached stored Glue authoring state and exact parameter keyform grid coordinates,
 * never an evaluated form or a writable target handle. Shared form references remain visible;
 * writers must reject ambiguous targets.
 *
 * @param glueId stable Glue identifier
 * @param sourceGuid native {@code CGlueSource} GUID
 * @param drawableAGuid native source ArtMesh GUID
 * @param drawableBGuid native destination ArtMesh GUID
 * @param bindVertexUids interleaved bound vertex UID pairs ({@code [a0, b0, a1, b1, ...]})
 * @param weights interleaved per-vertex A/B weights matching {@code bindVertexUids}
 * @param axes bound ordinary keyform-grid parameter axes
 * @param cells grid rows mapping parameter coordinates to stored form GUIDs
 * @param forms stored {@code CGlueForm} snapshots in host order
 */
@CubismEditor(from = "5.0.00")
public record GlueAuthoringSnapshot(
        GlueId glueId,
        String sourceGuid,
        String drawableAGuid,
        String drawableBGuid,
        List<Long> bindVertexUids,
        List<Float> weights,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms) {

    /** Maximum number of stored Glue forms admitted in one detached snapshot. */
    public static final int MAX_FORMS = 4096;

    /**
     * Validates and defensively copies the detached Glue authoring snapshot.
     *
     * @param glueId stable Glue identifier
     * @param sourceGuid native {@code CGlueSource} GUID
     * @param drawableAGuid native source ArtMesh GUID
     * @param drawableBGuid native destination ArtMesh GUID
     * @param bindVertexUids interleaved bound vertex UID pairs
     * @param weights interleaved per-vertex A/B weights matching {@code bindVertexUids}
     * @param axes bound ordinary keyform-grid parameter axes
     * @param cells grid rows mapping parameter coordinates to stored form GUIDs
     * @param forms stored {@code CGlueForm} snapshots in host order
     */
    public GlueAuthoringSnapshot {
        Objects.requireNonNull(glueId, "glueId");
        sourceGuid = identity(sourceGuid);
        drawableAGuid = identity(drawableAGuid);
        drawableBGuid = identity(drawableBGuid);
        bindVertexUids = List.copyOf(Objects.requireNonNull(bindVertexUids, "bindVertexUids"));
        weights = List.copyOf(Objects.requireNonNull(weights, "weights"));
        if ((bindVertexUids.size() & 1) != 0 || weights.size() != bindVertexUids.size()) {
            throw new IllegalArgumentException("Glue vertex bindings and weights must have matching even lengths");
        }
        weights.forEach(GlueAuthoringSnapshot::finite);
        axes = List.copyOf(Objects.requireNonNull(axes, "axes"));
        cells = List.copyOf(Objects.requireNonNull(cells, "cells"));
        forms = List.copyOf(Objects.requireNonNull(forms, "forms"));
        if (forms.size() > MAX_FORMS) {
            throw new IllegalArgumentException("Glue stored form budget exceeded");
        }
        final var dimensions = new HashMap<String, Axis>();
        for (final Axis axis : axes) {
            if (dimensions.putIfAbsent(axis.parameterGuid(), axis) != null) {
                throw new IllegalArgumentException("duplicate Glue axis GUID");
            }
        }
        final var guids = new HashSet<String>();
        for (final Form form : forms) {
            if (!guids.add(form.formGuid())) {
                throw new IllegalArgumentException("duplicate Glue form");
            }
        }
        for (final Cell cell : cells) {
            if (!guids.contains(cell.formGuid())) {
                throw new IllegalArgumentException("missing Glue form");
            }
            final var seen = new HashSet<String>();
            for (final Coordinate coordinate : cell.coordinates()) {
                final Axis axis = dimensions.get(coordinate.parameterGuid());
                if (axis == null
                        || !seen.add(coordinate.parameterGuid())
                        || !axis.keys().contains(coordinate.value())) {
                    throw new IllegalArgumentException("invalid Glue cell coordinate");
                }
            }
            if (seen.size() != axes.size()) {
                throw new IllegalArgumentException("incomplete Glue cell");
            }
        }
    }

    /**
     * A declared ordinary parameter dimension; GUIDs distinguish duplicate parameter IDs.
     *
     * @param parameterGuid native parameter GUID
     * @param parameterId parameter display ID
     * @param minimum minimum parameter value
     * @param defaultValue default parameter value
     * @param maximum maximum parameter value
     * @param keys declared key values along this axis
     */
    public record Axis(
            String parameterGuid,
            ParameterId parameterId,
            float minimum,
            float defaultValue,
            float maximum,
            List<Float> keys) {
        /**
         * Validates detached GUID identity, parameter range, and finite declared keys.
         *
         * @param parameterGuid native parameter GUID
         * @param parameterId parameter display ID
         * @param minimum minimum parameter value
         * @param defaultValue default parameter value
         * @param maximum maximum parameter value
         * @param keys declared key values along this axis
         */
        public Axis {
            parameterGuid = identity(parameterGuid);
            Objects.requireNonNull(parameterId, "parameterId");
            finite(minimum);
            finite(defaultValue);
            finite(maximum);
            if (minimum > defaultValue || defaultValue > maximum) {
                throw new IllegalArgumentException("invalid Glue axis range");
            }
            keys = List.copyOf(Objects.requireNonNull(keys, "keys"));
            keys.forEach(GlueAuthoringSnapshot::finite);
        }
    }

    /**
     * One exact declared key, addressed by parameter GUID.
     *
     * @param parameterGuid native parameter GUID
     * @param value declared parameter key value
     */
    public record Coordinate(String parameterGuid, float value) {
        /**
         * Validates a parameter GUID and finite key value.
         *
         * @param parameterGuid native parameter GUID
         * @param value declared parameter key value
         */
        public Coordinate {
            parameterGuid = identity(parameterGuid);
            finite(value);
        }
    }

    /**
     * One actual grid row; several rows may reference one stored form.
     *
     * @param formGuid native stored form GUID
     * @param coordinates complete parameter coordinates for this row
     */
    public record Cell(String formGuid, List<Coordinate> coordinates) {
        /**
         * Copies one actual grid row without resolving shared form references.
         *
         * @param formGuid native stored form GUID
         * @param coordinates complete parameter coordinates for this row
         */
        public Cell {
            formGuid = identity(formGuid);
            coordinates = List.copyOf(Objects.requireNonNull(coordinates, "coordinates"));
        }
    }

    /**
     * Detached native stored Glue intensity, independent of live slider values.
     *
     * @param formGuid native stored form GUID
     * @param intensity stored intensity in model space {@code [0, 1]}
     */
    public record Form(String formGuid, float intensity) {
        /**
         * Validates the stored form identity and finite intensity.
         *
         * @param formGuid native stored form GUID
         * @param intensity stored intensity in model space {@code [0, 1]}
         */
        public Form {
            formGuid = identity(formGuid);
            finite(intensity);
        }
    }

    private static String identity(final String value) {
        if (Objects.requireNonNull(value, "identity").isBlank()) {
            throw new IllegalArgumentException("blank Glue identity");
        }
        return value;
    }

    private static void finite(final float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("nonfinite Glue value");
        }
    }
}
