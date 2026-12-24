package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Detached ordinary Warp forms and their actual grid coordinates, never an evaluated form.
 * Shared form references remain visible; writers must reject ambiguous targets.
 *
 * @param deformerId the deformer ID
 * @param sourceGuid the source guid
 * @param rows the rows
 * @param columns the columns
 * @param quadTransform the quad transform
 * @param axes the axes
 * @param cells the cells
 * @param forms the forms
 */
@CubismEditor(from = "5.0.00")
public record WarpAuthoringSnapshot(
        DeformerId deformerId,
        String sourceGuid,
        int rows,
        int columns,
        boolean quadTransform,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms) {
    /** Constant for max control samples. */
    public static final long MAX_CONTROL_SAMPLES = 20_000_000;

    /**
     * Creates a new {@code WarpAuthoringSnapshot} instance.
     *
     * @param deformerId the deformer ID
     * @param sourceGuid the source guid
     * @param rows the rows
     * @param columns the columns
     * @param quadTransform the quad transform
     * @param axes the axes
     * @param cells the cells
     * @param forms the forms
     */
    public WarpAuthoringSnapshot {
        Objects.requireNonNull(deformerId, "deformerId");
        sourceGuid = identity(sourceGuid);
        if (rows < 1 || columns < 1) throw new IllegalArgumentException("positive Warp grid required");
        long count = ((long) rows + 1) * ((long) columns + 1);
        axes = List.copyOf(axes);
        cells = List.copyOf(cells);
        forms = List.copyOf(forms);
        if (count > MAX_CONTROL_SAMPLES || forms.size() > MAX_CONTROL_SAMPLES / count)
            throw new IllegalArgumentException("Warp stored control sample budget exceeded");
        var dimensions = new HashMap<String, Axis>();
        for (var axis : axes)
            if (dimensions.putIfAbsent(axis.parameterGuid(), axis) != null)
                throw new IllegalArgumentException("duplicate Warp axis GUID");
        var guids = new HashSet<String>();
        for (var form : forms) {
            if (!guids.add(form.formGuid()) || form.controlPoints().size() != count)
                throw new IllegalArgumentException("duplicate Warp form or wrong grid size");
        }
        for (var cell : cells) {
            if (!guids.contains(cell.formGuid())) throw new IllegalArgumentException("missing Warp form");
            var seen = new HashSet<String>();
            for (var coordinate : cell.coordinates()) {
                var axis = dimensions.get(coordinate.parameterGuid());
                if (axis == null
                        || !seen.add(coordinate.parameterGuid())
                        || !axis.keys().contains(coordinate.value()))
                    throw new IllegalArgumentException("invalid Warp cell coordinate");
            }
            if (seen.size() != axes.size()) throw new IllegalArgumentException("incomplete Warp cell");
        }
    }
    /**
     * A declared ordinary parameter dimension; GUIDs distinguish duplicate parameter IDs.
     *
     * @param parameterGuid the parameter guid
     * @param parameterId the parameter ID
     * @param minimum the minimum
     * @param defaultValue the default value
     * @param maximum the maximum
     * @param keys the keys
     */
    public record Axis(
            String parameterGuid,
            ParameterId parameterId,
            float minimum,
            float defaultValue,
            float maximum,
            List<Float> keys) {
        /**
         * Validates detached GUID identity, parameter range and finite declared keys.
         *
         * @param parameterGuid the parameter guid
         * @param parameterId the parameter ID
         * @param minimum the minimum
         * @param defaultValue the default value
         * @param maximum the maximum
         * @param keys the keys
         */
        public Axis {
            parameterGuid = identity(parameterGuid);
            Objects.requireNonNull(parameterId, "parameterId");
            finite(minimum);
            finite(defaultValue);
            finite(maximum);
            if (minimum > defaultValue || defaultValue > maximum)
                throw new IllegalArgumentException("invalid Warp axis range");
            keys = List.copyOf(keys);
            keys.forEach(WarpAuthoringSnapshot::finite);
        }
    }
    /**
     * One exact declared key, addressed by parameter GUID.
     *
     * @param parameterGuid the parameter guid
     * @param value the value
     */
    public record Coordinate(String parameterGuid, float value) {
        /**
         * Validates a parameter GUID and finite key value.
         *
         * @param parameterGuid the parameter guid
         * @param value the value
         */
        public Coordinate {
            parameterGuid = identity(parameterGuid);
            finite(value);
        }
    }
    /**
     * One actual grid row; several rows may reference one stored form.
     *
     * @param formGuid the form guid
     * @param coordinates the coordinates
     */
    public record Cell(String formGuid, List<Coordinate> coordinates) {
        /**
         * Copies one actual grid row without resolving shared form references.
         *
         * @param formGuid the form guid
         * @param coordinates the coordinates
         */
        public Cell {
            formGuid = identity(formGuid);
            coordinates = List.copyOf(coordinates);
        }
    }
    /**
     * Detached native stored control points, optional stored opacity, and optional stored colors,
     * independent of live slider values.
     *
     * @param formGuid the form guid
     * @param controlPoints the control points
     * @param opacity the opacity
     * @param multiplyColor the stored multiply color, if observed
     * @param screenColor the stored screen color, if observed
     */
    public record Form(
            String formGuid,
            List<Point2> controlPoints,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {
        /**
         * Compatibility constructor for implementations that do not observe stored opacity or colors.
         *
         * @param formGuid the form guid
         * @param controlPoints the control points
         */
        public Form(String formGuid, List<Point2> controlPoints) {
            this(formGuid, controlPoints, Optional.empty(), Optional.empty(), Optional.empty());
        }

        /**
         * Compatibility constructor for implementations that do not observe stored colors.
         *
         * @param formGuid the form guid
         * @param controlPoints the control points
         * @param opacity the opacity
         */
        public Form(String formGuid, List<Point2> controlPoints, Optional<Float> opacity) {
            this(formGuid, controlPoints, opacity, Optional.empty(), Optional.empty());
        }

        /**
         * Copies stored control points in native row-major order and validates optional opacity and colors.
         *
         * @param formGuid the form guid
         * @param controlPoints the control points
         * @param opacity the opacity
         * @param multiplyColor the stored multiply color, if observed
         * @param screenColor the stored screen color, if observed
         */
        public Form {
            formGuid = identity(formGuid);
            controlPoints = List.copyOf(controlPoints);
            Objects.requireNonNull(opacity, "opacity").ifPresent(WarpAuthoringSnapshot::finite);
            Objects.requireNonNull(multiplyColor, "multiplyColor");
            Objects.requireNonNull(screenColor, "screenColor");
        }
    }

    private static String identity(String value) {
        if (Objects.requireNonNull(value, "identity").isBlank())
            throw new IllegalArgumentException("blank Warp identity");
        return value;
    }

    private static void finite(float value) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("nonfinite Warp value");
    }
}
