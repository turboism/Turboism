package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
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
        sourceGuid = AuthoringSnapshotValidation.requireIdentity(sourceGuid, AuthoringSnapshotValidation.Messages.WARP);
        if (rows < 1 || columns < 1) throw new IllegalArgumentException("positive Warp grid required");
        long count = ((long) rows + 1) * ((long) columns + 1);
        axes = List.copyOf(axes);
        cells = List.copyOf(cells);
        forms = List.copyOf(forms);
        if (count > MAX_CONTROL_SAMPLES || forms.size() > MAX_CONTROL_SAMPLES / count)
            throw new IllegalArgumentException("Warp stored control sample budget exceeded");
        AuthoringSnapshotValidation.validateGrid(
                axes,
                Axis::parameterGuid,
                Axis::keys,
                forms,
                Form::formGuid,
                form -> {
                    if (form.controlPoints().size() != count) {
                        throw new IllegalArgumentException(
                                AuthoringSnapshotValidation.Messages.WARP.duplicateFormGuid());
                    }
                },
                cells,
                Cell::formGuid,
                Cell::coordinates,
                Coordinate::parameterGuid,
                Coordinate::value,
                AuthoringSnapshotValidation.Messages.WARP);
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
            keys = AuthoringSnapshotValidation.validateAxis(
                    parameterGuid,
                    parameterId,
                    minimum,
                    defaultValue,
                    maximum,
                    keys,
                    AuthoringSnapshotValidation.Messages.WARP);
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
            parameterGuid = AuthoringSnapshotValidation.requireIdentity(
                    parameterGuid, AuthoringSnapshotValidation.Messages.WARP);
            AuthoringSnapshotValidation.requireFinite(value, AuthoringSnapshotValidation.Messages.WARP);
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
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid, AuthoringSnapshotValidation.Messages.WARP);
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
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid, AuthoringSnapshotValidation.Messages.WARP);
            controlPoints = List.copyOf(controlPoints);
            Objects.requireNonNull(opacity, "opacity")
                    .ifPresent(v ->
                            AuthoringSnapshotValidation.requireFinite(v, AuthoringSnapshotValidation.Messages.WARP));
            Objects.requireNonNull(multiplyColor, "multiplyColor");
            Objects.requireNonNull(screenColor, "screenColor");
        }
    }
}
