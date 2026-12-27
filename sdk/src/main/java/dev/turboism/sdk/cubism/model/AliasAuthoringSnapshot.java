package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Detached stored authoring values for one Cubism 5.3+ Model Alias ({@code CAliasSource}), not an
 * evaluated form or a writable target handle. Collection order and shared form identities are
 * preserved.
 *
 * @param aliasId stable Alias identifier
 * @param sourceGuid native {@code CAliasSource} GUID
 * @param referenceObjectGuid optional referenced model-object GUID
 * @param useOffscreen whether the Alias renders through an offscreen buffer
 * @param axes bound ordinary keyform-grid parameter axes
 * @param cells grid rows mapping parameter coordinates to stored form GUIDs
 * @param forms stored {@code CAliasForm} snapshots in host order
 * @param morphKeys stored BlendShape morph target keys referencing forms
 */
@CubismEditor(from = "5.3.00")
public record AliasAuthoringSnapshot(
        AliasId aliasId,
        String sourceGuid,
        Optional<String> referenceObjectGuid,
        boolean useOffscreen,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms,
        List<MorphKey> morphKeys) {

    /**
     * Validates and defensively copies the detached Alias authoring snapshot.
     *
     * @param aliasId stable Alias identifier
     * @param sourceGuid native {@code CAliasSource} GUID
     * @param referenceObjectGuid optional referenced model-object GUID
     * @param useOffscreen whether the Alias renders through an offscreen buffer
     * @param axes bound ordinary keyform-grid parameter axes
     * @param cells grid rows mapping parameter coordinates to stored form GUIDs
     * @param forms stored {@code CAliasForm} snapshots in host order
     * @param morphKeys stored BlendShape morph target keys referencing forms
     */
    public AliasAuthoringSnapshot {
        Objects.requireNonNull(aliasId, "aliasId");
        sourceGuid = AuthoringSnapshotValidation.requireIdentity(sourceGuid);
        referenceObjectGuid = AuthoringSnapshotValidation.normalizeOptional(referenceObjectGuid, "referenceObjectGuid");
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
     * Native stored Alias form values ({@code CAliasForm}), not the currently evaluated form.
     *
     * @param formGuid native stored form GUID
     * @param opacity stored opacity in {@code [0, 1]}
     * @param drawOrder optional observed stored draw order
     * @param multiplyColor optional observed stored multiply color
     * @param screenColor optional observed stored screen color
     */
    public record Form(
            String formGuid,
            float opacity,
            Optional<Integer> drawOrder,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {

        /**
         * Validates the stored Alias form.
         *
         * @param formGuid native stored form GUID
         * @param opacity stored opacity
         * @param drawOrder optional observed stored draw order
         * @param multiplyColor optional observed stored multiply color
         * @param screenColor optional observed stored screen color
         */
        public Form {
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid);
            AuthoringSnapshotValidation.requireFinite(opacity);
            Objects.requireNonNull(drawOrder, "drawOrder");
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
