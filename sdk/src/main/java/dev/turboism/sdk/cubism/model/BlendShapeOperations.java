package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Native blend authoring for one parameter and object. The zero key represents the immutable ordinary base. */
@CubismEditor
public interface BlendShapeOperations {
    /**
     * Returns stored forms and weight limits without evaluating slider values.
     *
     * @return the snapshot
     */
    Snapshot snapshot();

    /**
     * Creates absent nonzero keys. The implicit zero key must occur exactly once in the request.
     *
     * @param keys the keys
     */
    void bind(List<Float> keys);

    /**
     * Removes one existing nonzero key, deleting its orphaned morph keyform and clearing weight limits if last.
     *
     * @param key the nonzero key value to remove
     */
    default void deleteKey(float key) {
        throw new UnsupportedOperationException("Blend-shape key deletion is unavailable.");
    }

    /** Removes all nonzero keys for this parameter, deleting orphaned morph keyforms and clearing its weight limits. */
    default void unbind() {
        throw new UnsupportedOperationException("Blend-shape unbinding is unavailable.");
    }

    /**
     * Moves one existing nonzero key to a new nonzero key value within range without colliding with other keys.
     *
     * @param fromKey the existing nonzero key value to move
     * @param toKey the target nonzero key value within the parameter range
     */
    default void moveKey(float fromKey, float toKey) {
        throw new UnsupportedOperationException("Blend-shape key movement is unavailable.");
    }

    /**
     * Replaces one existing nonzero target with absolute stored geometry in the active transaction.
     *
     * @param key the key
     * @param geometry the geometry
     */
    void write(float key, Geometry geometry);

    /**
     * Replaces one existing nonzero target's stored opacity in {@code [0, 1]} in the active transaction.
     *
     * @param key the key
     * @param opacity the opacity
     */
    default void writeOpacity(float key, float opacity) {
        throw new UnsupportedOperationException("Blend-shape opacity editing is unavailable.");
    }

    /**
     * Returns stored form opacities keyed by native form GUID when exposed by the host.
     *
     * @return the form opacities
     */
    default Map<String, Float> formOpacities() {
        return Map.of();
    }

    /**
     * Replaces one existing nonzero ArtMesh target's stored draw order in {@code 0..1000} in the active transaction.
     * Deformer targets reject this operation with {@link UnsupportedOperationException}.
     *
     * @param key the existing nonzero key value
     * @param drawOrder the draw order in {@code 0..1000}
     */
    default void writeDrawOrder(float key, int drawOrder) {
        throw new UnsupportedOperationException("Blend-shape draw-order editing is unavailable.");
    }

    /**
     * Returns stored ArtMesh form draw orders keyed by native form GUID when exposed by the host.
     *
     * @return stored draw orders keyed by native form GUID
     */
    default Map<String, Integer> formDrawOrders() {
        return Map.of();
    }

    /**
     * Replaces one existing nonzero target's stored multiply color in the active transaction.
     *
     * @param key the existing nonzero key value
     * @param color the multiply color to store
     */
    default void writeMultiplyColor(float key, Color color) {
        throw new UnsupportedOperationException("Blend-shape multiply color editing is unavailable.");
    }

    /**
     * Returns stored form multiply colors keyed by native form GUID when exposed by the host.
     *
     * @return stored multiply colors keyed by native form GUID
     */
    default Map<String, Color> formMultiplyColors() {
        return Map.of();
    }

    /**
     * Replaces one existing nonzero target's stored screen color in the active transaction.
     *
     * @param key the existing nonzero key value
     * @param color the screen color to store
     */
    default void writeScreenColor(float key, Color color) {
        throw new UnsupportedOperationException("Blend-shape screen color editing is unavailable.");
    }

    /**
     * Returns stored form screen colors keyed by native form GUID when exposed by the host.
     *
     * @return stored screen colors keyed by native form GUID
     */
    default Map<String, Color> formScreenColors() {
        return Map.of();
    }

    /**
     * Replaces this morph parameter's weight constraints while preserving other parameters' constraints.
     *
     * @param limits the limits
     */
    void setWeightLimits(List<WeightLimit> limits);

    /**
     * A stored geometry payload uses points or rotation values, never both.
     *
     * @param positions the positions
     * @param rotation the rotation
     */
    record Geometry(List<Point2> positions, RotationDeformerForm rotation) {
        private static final String EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED =
                "Exactly one geometry family is required.";

        /**
         * Creates a new {@code Geometry} instance.
         *
         * @param positions the positions
         * @param rotation the rotation
         */
        public Geometry {
            positions = List.copyOf(positions);
            if (positions.isEmpty() == (rotation == null))
                throw new IllegalArgumentException(EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED);
        }
    }

    /**
     * One absolute stored form and its native identity.
     *
     * @param formGuid the form guid
     * @param geometry the geometry
     */
    record Form(String formGuid, Geometry geometry) {
        private static final String BLANK_FORM_IDENTITY = "Blank form identity.";

        /**
         * Creates a new {@code Form} instance.
         *
         * @param formGuid the form guid
         * @param geometry the geometry
         */
        public Form {
            Objects.requireNonNull(formGuid);
            Objects.requireNonNull(geometry);
            if (formGuid.isBlank()) throw new IllegalArgumentException(BLANK_FORM_IDENTITY);
        }
    }

    /**
     * One nonzero native morph target.
     *
     * @param parameterGuid the parameter guid
     * @param value the value
     * @param form the form
     */
    record Key(String parameterGuid, float value, Form form) {
        private static final String INVALID_MORPH_IDENTITY_OR_KEY = "Invalid morph identity or key.";
        private static final float BASE_KEY = 0f;

        /**
         * Creates a new {@code Key} instance.
         *
         * @param parameterGuid the parameter guid
         * @param value the value
         * @param form the form
         */
        public Key {
            Objects.requireNonNull(parameterGuid);
            Objects.requireNonNull(form);
            if (parameterGuid.isBlank() || !Float.isFinite(value) || value == BASE_KEY)
                throw new IllegalArgumentException(INVALID_MORPH_IDENTITY_OR_KEY);
        }
    }

    /**
     * A constraint parameter key limits this morph parameter's blend weight.
     *
     * @param parameterId the parameter ID
     * @param key the key
     * @param weight the weight
     */
    record WeightLimit(ParameterId parameterId, float key, float weight) {
        private static final String INVALID_BLEND_WEIGHT_CONSTRAINT = "Invalid blend weight constraint.";
        private static final float MIN_WEIGHT = 0f, MAX_WEIGHT = 1f;

        /**
         * Creates a new {@code WeightLimit} instance.
         *
         * @param parameterId the parameter ID
         * @param key the key
         * @param weight the weight
         */
        public WeightLimit {
            Objects.requireNonNull(parameterId);
            if (!Float.isFinite(key) || !Float.isFinite(weight) || weight < MIN_WEIGHT || weight > MAX_WEIGHT)
                throw new IllegalArgumentException(INVALID_BLEND_WEIGHT_CONSTRAINT);
        }
    }

    /**
     * Detached source identity, base geometry, all morph keys, and this parameter's weight constraints.
     *
     * @param sourceGuid the source guid
     * @param base the base
     * @param keys the keys
     * @param weightLimits the weight limits
     */
    record Snapshot(String sourceGuid, Form base, List<Key> keys, List<WeightLimit> weightLimits) {
        private static final String BLANK_SOURCE_IDENTITY = "Blank source identity.";

        /**
         * Creates a new {@code Snapshot} instance.
         *
         * @param sourceGuid the source guid
         * @param base the base
         * @param keys the keys
         * @param weightLimits the weight limits
         */
        public Snapshot {
            Objects.requireNonNull(sourceGuid);
            Objects.requireNonNull(base);
            keys = List.copyOf(keys);
            weightLimits = List.copyOf(weightLimits);
            if (sourceGuid.isBlank()) throw new IllegalArgumentException(BLANK_SOURCE_IDENTITY);
        }
    }
}
