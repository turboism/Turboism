package dev.turboism.adapter.cubism.editor;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.GlueId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Detached stored Glue authoring state and exact parameter keyform grid coordinates. */
record GlueAuthoringSnapshot(
        GlueId glueId,
        String sourceGuid,
        String drawableAGuid,
        String drawableBGuid,
        List<Long> bindVertexUids,
        List<Float> weights,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms) {

    static final int MAX_FORMS = 4096;

    GlueAuthoringSnapshot {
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
        for (var axis : axes) {
            if (dimensions.putIfAbsent(axis.parameterGuid(), axis) != null) {
                throw new IllegalArgumentException("duplicate Glue axis GUID");
            }
        }
        final var guids = new HashSet<String>();
        for (var form : forms) {
            if (!guids.add(form.formGuid())) {
                throw new IllegalArgumentException("duplicate Glue form");
            }
        }
        for (var cell : cells) {
            if (!guids.contains(cell.formGuid())) {
                throw new IllegalArgumentException("missing Glue form");
            }
            final var seen = new HashSet<String>();
            for (var coordinate : cell.coordinates()) {
                final var axis = dimensions.get(coordinate.parameterGuid());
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

    record Axis(
            String parameterGuid,
            ParameterId parameterId,
            float minimum,
            float defaultValue,
            float maximum,
            List<Float> keys) {
        Axis {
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

    record Coordinate(String parameterGuid, float value) {
        Coordinate {
            parameterGuid = identity(parameterGuid);
            finite(value);
        }
    }

    record Cell(String formGuid, List<Coordinate> coordinates) {
        Cell {
            formGuid = identity(formGuid);
            coordinates = List.copyOf(Objects.requireNonNull(coordinates, "coordinates"));
        }
    }

    record Form(String formGuid, float intensity) {
        Form {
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
