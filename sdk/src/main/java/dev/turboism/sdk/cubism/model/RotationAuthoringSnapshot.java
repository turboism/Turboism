package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Detached ordinary Rotation forms and their exact parameter grid coordinates.
 *
 * @param deformerId the deformer ID
 * @param sourceGuid the source guid
 * @param baseAngle the base angle
 * @param axes the axes
 * @param cells the cells
 * @param forms the forms
 */
@CubismEditor(from = "5.0.00")
public record RotationAuthoringSnapshot(
        DeformerId deformerId,
        String sourceGuid,
        float baseAngle,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms) {
    /** Constant for max forms. */
    public static final int MAX_FORMS = 4096;

    /**
     * Creates a new {@code RotationAuthoringSnapshot} instance.
     *
     * @param deformerId the deformer ID
     * @param sourceGuid the source guid
     * @param baseAngle the base angle
     * @param axes the axes
     * @param cells the cells
     * @param forms the forms
     */
    public RotationAuthoringSnapshot {
        Objects.requireNonNull(deformerId, "deformerId");
        sourceGuid =
                AuthoringSnapshotValidation.requireIdentity(sourceGuid, AuthoringSnapshotValidation.Messages.ROTATION);
        AuthoringSnapshotValidation.requireFinite(baseAngle, AuthoringSnapshotValidation.Messages.ROTATION);
        axes = List.copyOf(axes);
        cells = List.copyOf(cells);
        forms = List.copyOf(forms);
        if (forms.size() > MAX_FORMS) {
            throw new IllegalArgumentException("Rotation stored control sample budget exceeded");
        }
        AuthoringSnapshotValidation.validateGrid(
                axes,
                Axis::parameterGuid,
                Axis::keys,
                forms,
                Form::formGuid,
                null,
                cells,
                Cell::formGuid,
                Cell::coordinates,
                Coordinate::parameterGuid,
                Coordinate::value,
                AuthoringSnapshotValidation.Messages.ROTATION);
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
                    AuthoringSnapshotValidation.Messages.ROTATION);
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
                    parameterGuid, AuthoringSnapshotValidation.Messages.ROTATION);
            AuthoringSnapshotValidation.requireFinite(value, AuthoringSnapshotValidation.Messages.ROTATION);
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
            formGuid = AuthoringSnapshotValidation.requireIdentity(
                    formGuid, AuthoringSnapshotValidation.Messages.ROTATION);
            coordinates = List.copyOf(coordinates);
        }
    }
    /**
     * Detached native stored rotation values, optional stored opacity, and optional stored colors,
     * independent of live slider values.
     *
     * @param formGuid the form guid
     * @param value the value
     * @param opacity the opacity
     * @param multiplyColor the stored multiply color, if observed
     * @param screenColor the stored screen color, if observed
     */
    public record Form(
            String formGuid,
            RotationDeformerForm value,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {
        /**
         * Compatibility constructor for implementations that do not observe stored opacity or colors.
         *
         * @param formGuid the form guid
         * @param value the value
         */
        public Form(String formGuid, RotationDeformerForm value) {
            this(formGuid, value, Optional.empty(), Optional.empty(), Optional.empty());
        }

        /**
         * Compatibility constructor for implementations that do not observe stored colors.
         *
         * @param formGuid the form guid
         * @param value the value
         * @param opacity the opacity
         */
        public Form(String formGuid, RotationDeformerForm value, Optional<Float> opacity) {
            this(formGuid, value, opacity, Optional.empty(), Optional.empty());
        }

        /**
         * Validates the stored form identity, rotation values, optional opacity, and optional colors.
         *
         * @param formGuid the form guid
         * @param value the value
         * @param opacity the opacity
         * @param multiplyColor the stored multiply color, if observed
         * @param screenColor the stored screen color, if observed
         */
        public Form {
            formGuid = AuthoringSnapshotValidation.requireIdentity(
                    formGuid, AuthoringSnapshotValidation.Messages.ROTATION);
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(opacity, "opacity")
                    .ifPresent(v -> AuthoringSnapshotValidation.requireFinite(
                            v, AuthoringSnapshotValidation.Messages.ROTATION));
            Objects.requireNonNull(multiplyColor, "multiplyColor");
            Objects.requireNonNull(screenColor, "screenColor");
        }
    }
}
