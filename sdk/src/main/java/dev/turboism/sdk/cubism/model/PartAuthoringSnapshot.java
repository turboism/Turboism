package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Detached stored authoring values for one Cubism 5.3+ offscreen Part, not an evaluated form or a
 * writable target handle. Collection order and shared form identities are preserved.
 *
 * @param partId stable Part identifier
 * @param sourceGuid native {@code CPartSource} GUID
 * @param useOffscreen whether the Part renders through an offscreen buffer
 * @param axes bound ordinary keyform-grid parameter axes
 * @param cells grid rows mapping parameter coordinates to stored form GUIDs
 * @param forms stored {@code CPartForm} snapshots in host order
 * @param morphKeys stored BlendShape morph target keys referencing forms
 */
@CubismEditor(from = "5.3.00")
public record PartAuthoringSnapshot(
        PartId partId,
        String sourceGuid,
        boolean useOffscreen,
        List<Axis> axes,
        List<Cell> cells,
        List<Form> forms,
        List<MorphKey> morphKeys) {

    /**
     * Validates and defensively copies the detached Part authoring snapshot.
     *
     * @param partId stable Part identifier
     * @param sourceGuid native {@code CPartSource} GUID
     * @param useOffscreen whether the Part renders through an offscreen buffer
     * @param axes bound ordinary keyform-grid parameter axes
     * @param cells grid rows mapping parameter coordinates to stored form GUIDs
     * @param forms stored {@code CPartForm} snapshots in host order
     * @param morphKeys stored BlendShape morph target keys referencing forms
     */
    public PartAuthoringSnapshot {
        Objects.requireNonNull(partId, "partId");
        sourceGuid = identity(sourceGuid);
        axes = List.copyOf(axes);
        cells = List.copyOf(cells);
        forms = List.copyOf(forms);
        morphKeys = List.copyOf(morphKeys);
        final var axisByGuid = new HashMap<String, Axis>();
        for (final Axis axis : axes) {
            if (axisByGuid.putIfAbsent(axis.parameterGuid(), axis) != null) {
                throw new IllegalArgumentException("duplicate axis GUID");
            }
        }
        final var formGuids = new HashSet<String>();
        for (final Form form : forms) {
            if (!formGuids.add(form.formGuid())) {
                throw new IllegalArgumentException("duplicate form GUID");
            }
        }
        for (final Cell cell : cells) {
            requireForm(formGuids, cell.formGuid());
            final var dimensions = new HashSet<String>();
            for (final Coordinate coordinate : cell.coordinates()) {
                final Axis axis = axisByGuid.get(coordinate.parameterGuid());
                if (axis == null || !dimensions.add(coordinate.parameterGuid())) {
                    throw new IllegalArgumentException("unknown or duplicate cell dimension");
                }
                if (!axis.keys().contains(coordinate.value())) {
                    throw new IllegalArgumentException("cell coordinate is not a declared key");
                }
            }
            if (dimensions.size() != axes.size()) {
                throw new IllegalArgumentException("incomplete cell coordinates");
            }
        }
        for (final MorphKey key : morphKeys) {
            requireForm(formGuids, key.formGuid());
        }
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
            parameterGuid = identity(parameterGuid);
            Objects.requireNonNull(parameterId, "parameterId");
            finite(minimum);
            finite(defaultValue);
            finite(maximum);
            if (minimum > maximum || defaultValue < minimum || defaultValue > maximum) {
                throw new IllegalArgumentException("invalid parameter range");
            }
            keys = List.copyOf(keys);
            keys.forEach(PartAuthoringSnapshot::finite);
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
            parameterGuid = identity(parameterGuid);
            finite(value);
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
            formGuid = identity(formGuid);
            coordinates = List.copyOf(coordinates);
        }
    }

    /**
     * Native stored Part form values ({@code CPartForm}), not the currently evaluated form.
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
         * Validates the stored Part form.
         *
         * @param formGuid native stored form GUID
         * @param opacity stored opacity
         * @param drawOrder optional observed stored draw order
         * @param multiplyColor optional observed stored multiply color
         * @param screenColor optional observed stored screen color
         */
        public Form {
            formGuid = identity(formGuid);
            finite(opacity);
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
            parameterGuid = identity(parameterGuid);
            formGuid = identity(formGuid);
            Objects.requireNonNull(keyValue, "keyValue").ifPresent(PartAuthoringSnapshot::finite);
        }
    }

    private static String identity(final String value) {
        if (Objects.requireNonNull(value, "identity").isBlank()) {
            throw new IllegalArgumentException("identity must not be blank");
        }
        return value;
    }

    private static void finite(final float value) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException("value must be finite");
        }
    }

    private static void requireForm(final HashSet<String> guids, final String guid) {
        if (!guids.contains(guid)) {
            throw new IllegalArgumentException("missing stored form: " + guid);
        }
    }
}
