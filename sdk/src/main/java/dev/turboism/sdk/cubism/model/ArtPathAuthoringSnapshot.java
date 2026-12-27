package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtPathId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Detached stored authoring values for one Cubism 5.0+ ArtPath, not an evaluated shape or a
 * writable target handle. Collection order and shared form identities are preserved. A default
 * value need not be a declared key; consumers must not infer a default cell from the first key
 * or a nearest key.
 *
 * @param artPathId stable ArtPath identifier
 * @param sourceGuid native {@code CArtPathSource} GUID
 * @param closed whether the ArtPath curve is closed
 * @param brushGuid optional assigned brush GUID
 * @param curveType optional curve algorithm name
 * @param axes bound ordinary keyform-grid parameter axes
 * @param cells grid rows mapping parameter coordinates to stored form GUIDs
 * @param forms stored {@code CArtPathForm} snapshots in host order
 * @param morphKeys stored BlendShape morph target keys referencing forms
 */
@CubismEditor(from = "5.0.00")
public record ArtPathAuthoringSnapshot(
        ArtPathId artPathId,
        String sourceGuid,
        boolean closed,
        Optional<String> brushGuid,
        Optional<String> curveType,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms,
        List<MorphKey> morphKeys) {

    /**
     * Validates and defensively copies the detached ArtPath authoring snapshot.
     *
     * @param artPathId stable ArtPath identifier
     * @param sourceGuid native {@code CArtPathSource} GUID
     * @param closed whether the ArtPath curve is closed
     * @param brushGuid optional assigned brush GUID
     * @param curveType optional curve algorithm name
     * @param axes bound ordinary keyform-grid parameter axes
     * @param cells grid rows mapping parameter coordinates to stored form GUIDs
     * @param forms stored {@code CArtPathForm} snapshots in host order
     * @param morphKeys stored BlendShape morph target keys referencing forms
     */
    public ArtPathAuthoringSnapshot {
        Objects.requireNonNull(artPathId, "artPathId");
        sourceGuid = AuthoringSnapshotValidation.requireIdentity(sourceGuid);
        brushGuid = AuthoringSnapshotValidation.normalizeOptional(brushGuid, "brushGuid");
        curveType = AuthoringSnapshotValidation.normalizeOptional(curveType, "curveType");
        axes = List.copyOf(axes);
        cells = List.copyOf(cells);
        forms = List.copyOf(forms);
        morphKeys = List.copyOf(morphKeys);
        AuthoringSnapshotValidation.validateGrid(
                axes,
                Axis::parameterGuid,
                Axis::keys,
                forms,
                Form::formGuid,
                cells,
                Cell::formGuid,
                Cell::coordinates,
                Coordinate::parameterGuid,
                Coordinate::value,
                morphKeys,
                MorphKey::formGuid);
    }

    /**
     * An ordinary grid axis. Different GUIDs may legitimately have the same parameter ID.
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
         * Validates and defensively copies the grid axis.
         *
         * @param parameterGuid native parameter GUID
         * @param parameterId parameter display ID
         * @param minimum minimum parameter value
         * @param defaultValue default parameter value
         * @param maximum maximum parameter value
         * @param keys declared key values along this axis
         */
        public Axis {
            keys = AuthoringSnapshotValidation.validateAxis(
                    parameterGuid, parameterId, minimum, defaultValue, maximum, keys);
        }
    }

    /**
     * A coordinate uses GUID identity, never an ambiguous parameter ID.
     *
     * @param parameterGuid native parameter GUID
     * @param value declared parameter key value
     */
    public record Coordinate(String parameterGuid, float value) {

        /**
         * Validates the grid coordinate.
         *
         * @param parameterGuid native parameter GUID
         * @param value declared parameter key value
         */
        public Coordinate {
            parameterGuid = AuthoringSnapshotValidation.requireIdentity(parameterGuid);
            AuthoringSnapshotValidation.requireFinite(value);
        }
    }

    /**
     * One actual grid row; multiple rows may reference the same form.
     *
     * @param formGuid native stored form GUID
     * @param coordinates complete parameter coordinates for this row
     */
    public record Cell(String formGuid, List<Coordinate> coordinates) {

        /**
         * Validates and defensively copies the grid cell.
         *
         * @param formGuid native stored form GUID
         * @param coordinates complete parameter coordinates for this row
         */
        public Cell {
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid);
            coordinates = List.copyOf(coordinates);
        }
    }

    /**
     * Native stored ArtPath form values, not the currently evaluated form. Opacity and colors are
     * empty when the implementation cannot observe them; empty never means opaque or neutral.
     *
     * @param formGuid native stored form GUID
     * @param controlPoints ordered control points with full width, opacity, color, and corner flags
     * @param drawOrder stored draw order
     * @param opacity optional observed stored opacity
     * @param multiplyColor optional observed stored multiply color
     * @param screenColor optional observed stored screen color
     */
    public record Form(
            String formGuid,
            List<ArtPathPoint> controlPoints,
            int drawOrder,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {

        /**
         * Compatibility constructor for implementations that do not observe stored opacity or colors.
         *
         * @param formGuid native stored form GUID
         * @param controlPoints ordered control points
         * @param drawOrder stored draw order
         */
        public Form(final String formGuid, final List<ArtPathPoint> controlPoints, final int drawOrder) {
            this(formGuid, controlPoints, drawOrder, Optional.empty(), Optional.empty(), Optional.empty());
        }

        /**
         * Compatibility constructor for implementations that do not observe stored colors.
         *
         * @param formGuid native stored form GUID
         * @param controlPoints ordered control points
         * @param drawOrder stored draw order
         * @param opacity optional observed stored opacity
         */
        public Form(
                final String formGuid,
                final List<ArtPathPoint> controlPoints,
                final int drawOrder,
                final Optional<Float> opacity) {
            this(formGuid, controlPoints, drawOrder, opacity, Optional.empty(), Optional.empty());
        }

        /**
         * Validates and defensively copies the stored form.
         *
         * @param formGuid native stored form GUID
         * @param controlPoints ordered control points
         * @param drawOrder stored draw order
         * @param opacity optional observed stored opacity
         * @param multiplyColor optional observed stored multiply color
         * @param screenColor optional observed stored screen color
         */
        public Form {
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid);
            controlPoints = List.copyOf(Objects.requireNonNull(controlPoints, "controlPoints"));
            Objects.requireNonNull(opacity, "opacity").ifPresent(AuthoringSnapshotValidation::requireFinite);
            Objects.requireNonNull(multiplyColor, "multiplyColor");
            Objects.requireNonNull(screenColor, "screenColor");
        }
    }

    /**
     * Empty keyValue preserves a native null. Zero does not imply basic-key identity.
     *
     * @param parameterGuid native morph parameter GUID
     * @param formGuid native stored form GUID
     * @param keyValue optional morph key value
     */
    public record MorphKey(String parameterGuid, String formGuid, Optional<Float> keyValue) {

        /**
         * Validates the morph key reference.
         *
         * @param parameterGuid native morph parameter GUID
         * @param formGuid native stored form GUID
         * @param keyValue optional morph key value
         */
        public MorphKey {
            parameterGuid = AuthoringSnapshotValidation.requireIdentity(parameterGuid);
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid);
            Objects.requireNonNull(keyValue, "keyValue").ifPresent(AuthoringSnapshotValidation::requireFinite);
        }
    }
}
