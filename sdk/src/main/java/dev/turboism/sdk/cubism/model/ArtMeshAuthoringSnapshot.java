package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Detached stored authoring values, not an evaluated shape or a writable target handle.
 * Collection order and shared form identities are preserved. A default value need not be a
 * declared key; consumers must not infer a default cell from the first key or a nearest key.
 * This snapshot does not classify morph keys or convert their stored positions to absolute ones.
 *
 * @param artMeshId the art mesh ID
 * @param sourceGuid the source guid
 * @param sourceGeometry the source geometry
 * @param axes the axes
 * @param cells the cells
 * @param forms the forms
 * @param morphKeys the morph keys
 */
@CubismEditor(from = "5.0.00")
public record ArtMeshAuthoringSnapshot(
        ArtMeshId artMeshId,
        String sourceGuid,
        ArtMeshGeometry sourceGeometry,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms,
        List<MorphKey> morphKeys) {
    /**
     * Creates a new {@code ArtMeshAuthoringSnapshot} instance.
     *
     * @param artMeshId the art mesh ID
     * @param sourceGuid the source guid
     * @param sourceGeometry the source geometry
     * @param axes the axes
     * @param cells the cells
     * @param forms the forms
     * @param morphKeys the morph keys
     */
    public ArtMeshAuthoringSnapshot {
        Objects.requireNonNull(artMeshId, "artMeshId");
        sourceGuid = AuthoringSnapshotValidation.requireIdentity(sourceGuid);
        Objects.requireNonNull(sourceGeometry, "sourceGeometry");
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
                form -> {
                    if (form.positions().size() != sourceGeometry.positions().size()) {
                        throw new IllegalArgumentException("stored form vertex count differs from source");
                    }
                },
                cells,
                Cell::formGuid,
                Cell::coordinates,
                Coordinate::parameterGuid,
                Coordinate::value,
                morphKeys,
                MorphKey::formGuid,
                AuthoringSnapshotValidation.Messages.STANDARD);
    }

    /**
     * An ordinary grid axis. Different GUIDs may legitimately have the same parameter ID.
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
         * Creates a new {@code Axis} instance.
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
                    parameterGuid, parameterId, minimum, defaultValue, maximum, keys);
        }
    }

    /**
     * A coordinate uses GUID identity, never an ambiguous parameter ID.
     *
     * @param parameterGuid the parameter guid
     * @param value the value
     */
    public record Coordinate(String parameterGuid, float value) {
        /**
         * Creates a new {@code Coordinate} instance.
         *
         * @param parameterGuid the parameter guid
         * @param value the value
         */
        public Coordinate {
            parameterGuid = AuthoringSnapshotValidation.requireIdentity(parameterGuid);
            AuthoringSnapshotValidation.requireFinite(value);
        }
    }

    /**
     * One actual grid row; multiple rows may reference the same form.
     *
     * @param formGuid the form guid
     * @param coordinates the coordinates
     */
    public record Cell(String formGuid, List<Coordinate> coordinates) {
        /**
         * Creates a new {@code Cell} instance.
         *
         * @param formGuid the form guid
         * @param coordinates the coordinates
         */
        public Cell {
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid);
            coordinates = List.copyOf(coordinates);
        }
    }

    /**
     * Native stored values, not the currently evaluated form. Opacity and colors are empty when
     * the implementation cannot observe them; empty never means opaque or neutral. Stored morph
     * values are preserved without clamping or interpreting them as absolute ordinary opacity.
     *
     * @param formGuid the form guid
     * @param positions the positions
     * @param drawOrder the draw order
     * @param opacity the opacity
     * @param multiplyColor the stored multiply color, if observed
     * @param screenColor the stored screen color, if observed
     */
    public record Form(
            String formGuid,
            List<Point2> positions,
            int drawOrder,
            Optional<Float> opacity,
            Optional<Color> multiplyColor,
            Optional<Color> screenColor) {
        /**
         * Compatibility constructor for implementations that do not observe stored opacity or colors.
         *
         * @param formGuid the form guid
         * @param positions the positions
         * @param drawOrder the draw order
         */
        public Form(String formGuid, List<Point2> positions, int drawOrder) {
            this(formGuid, positions, drawOrder, Optional.empty(), Optional.empty(), Optional.empty());
        }

        /**
         * Compatibility constructor for implementations that do not observe stored colors.
         *
         * @param formGuid the form guid
         * @param positions the positions
         * @param drawOrder the draw order
         * @param opacity the opacity
         */
        public Form(String formGuid, List<Point2> positions, int drawOrder, Optional<Float> opacity) {
            this(formGuid, positions, drawOrder, opacity, Optional.empty(), Optional.empty());
        }

        /**
         * Creates a new {@code Form} instance.
         *
         * @param formGuid the form guid
         * @param positions the positions
         * @param drawOrder the draw order
         * @param opacity the opacity
         * @param multiplyColor the stored multiply color, if observed
         * @param screenColor the stored screen color, if observed
         */
        public Form {
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid);
            positions = List.copyOf(positions);
            Objects.requireNonNull(opacity, "opacity").ifPresent(AuthoringSnapshotValidation::requireFinite);
            Objects.requireNonNull(multiplyColor, "multiplyColor");
            Objects.requireNonNull(screenColor, "screenColor");
        }
    }

    /**
     * Empty keyValue preserves a native null. Zero does not imply basic-key identity.
     *
     * @param parameterGuid the parameter guid
     * @param formGuid the form guid
     * @param keyValue the key value
     */
    public record MorphKey(String parameterGuid, String formGuid, Optional<Float> keyValue) {
        /**
         * Creates a new {@code MorphKey} instance.
         *
         * @param parameterGuid the parameter guid
         * @param formGuid the form guid
         * @param keyValue the key value
         */
        public MorphKey {
            parameterGuid = AuthoringSnapshotValidation.requireIdentity(parameterGuid);
            formGuid = AuthoringSnapshotValidation.requireIdentity(formGuid);
            Objects.requireNonNull(keyValue, "keyValue").ifPresent(AuthoringSnapshotValidation::requireFinite);
        }
    }
}
