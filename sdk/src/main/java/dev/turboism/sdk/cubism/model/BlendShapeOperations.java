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
     * Returns structural blend-shape metadata (source GUID, base form GUID, bound nonzero key
     * metadata, and this parameter's weight limits) without decoding keyform vertex geometry.
     *
     * @return the lightweight blend-shape metadata
     */
    default Metadata metadata() {
        final Snapshot snap = snapshot();
        final List<KeyMetadata> keyMeta = snap.keys().stream()
                .map(k -> new KeyMetadata(k.parameterGuid(), k.value(), k.form().formGuid()))
                .toList();
        return new Metadata(snap.sourceGuid(), snap.base().formGuid(), keyMeta, snap.weightLimits());
    }

    /**
     * Returns this morph parameter's weight constraints without decoding keyform geometry or
     * scanning keyform lists.
     *
     * @return the weight limits
     */
    default List<WeightLimit> weightLimits() {
        return snapshot().weightLimits();
    }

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
     * Replaces one existing nonzero target's stored draw order in {@code 0..1000} in the active transaction.
     * Targets without draw order (such as deformers and glue) reject this operation with
     * {@link UnsupportedOperationException}.
     *
     * @param key the existing nonzero key value
     * @param drawOrder the draw order in {@code 0..1000}
     */
    default void writeDrawOrder(float key, int drawOrder) {
        throw new UnsupportedOperationException("Blend-shape draw-order editing is unavailable.");
    }

    /**
     * Returns stored form draw orders keyed by native form GUID when exposed by the host.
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
     * Replaces one existing nonzero Glue target's stored intensity in {@code [0, 1]} in the active transaction.
     * Non-Glue targets reject this operation with {@link UnsupportedOperationException}.
     *
     * @param key the existing nonzero key value
     * @param intensity the glue intensity in {@code [0, 1]}
     */
    @CubismEditor(from = "5.0.00")
    default void writeGlueIntensity(float key, float intensity) {
        throw new UnsupportedOperationException("Blend-shape glue intensity editing is unavailable.");
    }

    /**
     * Returns stored Glue form intensities keyed by native form GUID when exposed by the host.
     *
     * @return stored glue intensities keyed by native form GUID
     */
    @CubismEditor(from = "5.0.00")
    default Map<String, Float> formGlueIntensities() {
        return Map.of();
    }

    /**
     * Reads the stored edit base parameter map for one existing nonzero morph target key.
     *
     * @param key the existing nonzero key value
     * @return stored edit base parameter values keyed by parameter ID
     */
    @CubismEditor(from = "5.0.00")
    default Map<ParameterId, Float> editBaseParameters(float key) {
        throw new UnsupportedOperationException("Blend-shape edit base parameter reading is unavailable.");
    }

    /**
     * Captures the current model pose into the edit base parameter map for one existing nonzero morph target key
     * inside the active authoring transaction.
     *
     * @param key the existing nonzero key value
     */
    @CubismEditor(from = "5.0.00")
    default void captureEditBaseParameters(float key) {
        throw new UnsupportedOperationException("Blend-shape edit base parameter capture is unavailable.");
    }

    /**
     * Replaces the edit base parameter map for one existing nonzero morph target key with the given parameter
     * values inside the active authoring transaction.
     *
     * @param key the existing nonzero key value
     * @param values parameter values to store as the edit base pose
     */
    @CubismEditor(from = "5.0.00")
    default void writeEditBaseParameters(float key, Map<ParameterId, Float> values) {
        throw new UnsupportedOperationException("Blend-shape edit base parameter writing is unavailable.");
    }

    /**
     * Clears the edit base parameter map for one existing nonzero morph target key inside the active authoring
     * transaction.
     *
     * @param key the existing nonzero key value
     */
    @CubismEditor(from = "5.0.00")
    default void clearEditBaseParameters(float key) {
        throw new UnsupportedOperationException("Blend-shape edit base parameter clearing is unavailable.");
    }

    /**
     * Replaces this morph parameter's weight constraints while preserving other parameters' constraints.
     *
     * @param limits the limits
     */
    void setWeightLimits(List<WeightLimit> limits);

    /**
     * Reads the native extended interpolation settings for this BlendShape parameter and target;
     * implementations without verified support fail closed.
     *
     * @return the extended interpolation settings
     */
    @CubismEditor(from = "5.0.00")
    default ParameterInterpolation interpolation() {
        throw new UnsupportedOperationException("Native BlendShape extended interpolation is unavailable.");
    }

    /**
     * Reads native extended interpolation diagnostics for this BlendShape parameter and target;
     * implementations without verified support fail closed.
     *
     * @return the extended interpolation diagnostics
     */
    @CubismEditor(from = "5.0.00")
    default ParameterInterpolationDiagnostics interpolationDiagnostics() {
        throw new UnsupportedOperationException("Native BlendShape interpolation diagnostics are unavailable.");
    }

    /**
     * Writes native extended interpolation settings for this BlendShape parameter and target and
     * rebuilds the native extended interpolation cache inside the active authoring transaction.
     * Implementations without verified support fail closed.
     *
     * @param settings the extended interpolation settings
     */
    @CubismEditor(from = "5.0.00")
    default void setInterpolation(ParameterInterpolation settings) {
        throw new UnsupportedOperationException("Native BlendShape extended interpolation authoring is unavailable.");
    }

    /**
     * Removes native extended interpolation settings for this BlendShape parameter and target and
     * rebuilds the native extended interpolation cache inside the active authoring transaction.
     * Implementations without verified support fail closed.
     */
    @CubismEditor(from = "5.0.00")
    default void removeInterpolation() {
        throw new UnsupportedOperationException("Native BlendShape extended interpolation removal is unavailable.");
    }

    /**
     * Materializes generated BlendShape extended interpolation forms into ordinary stored morph
     * targets on this object and clears the BlendShape extended interpolation settings inside the
     * active authoring transaction. Implementations without verified support fail closed.
     */
    @CubismEditor(from = "5.0.00")
    default void bakeExtendedInterpolation() {
        throw new UnsupportedOperationException("Native BlendShape extended interpolation bake is unavailable.");
    }

    /**
     * A stored geometry payload uses point positions, rotation values, or full ArtPath control
     * points (with width, opacity, color, and corner attributes).
     *
     * @param positions vertex or control-point positions
     * @param rotation rotation deformer form values, or {@code null} for point-based geometries
     * @param artPathPoints full ArtPath control points, or empty for non-ArtPath or position-only payloads
     */
    record Geometry(List<Point2> positions, RotationDeformerForm rotation, List<ArtPathPoint> artPathPoints) {
        private static final String EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED =
                "Exactly one geometry family is required.";
        private static final Geometry ATTRIBUTE_ONLY = new Geometry(List.of(), null, List.of());

        /**
         * Creates a point-position or rotation geometry without ArtPath-specific point attributes.
         *
         * @param positions vertex or control-point positions
         * @param rotation rotation deformer form values, or {@code null}
         */
        public Geometry(final List<Point2> positions, final RotationDeformerForm rotation) {
            this(positions, rotation, List.of());
        }

        /**
         * Returns an attribute-only geometry sentinel for targets without vertex or rotation geometry
         * (such as Glue, Part, and Alias keyforms).
         *
         * @return an empty attribute-only geometry payload
         */
        @CubismEditor(from = "5.0.00")
        public static Geometry attributeOnly() {
            return ATTRIBUTE_ONLY;
        }

        /**
         * Returns {@code true} when this geometry carries no vertex, rotation, or ArtPath point payload.
         *
         * @return {@code true} for attribute-only targets
         */
        @CubismEditor(from = "5.0.00")
        public boolean isAttributeOnly() {
            return positions.isEmpty() && rotation == null && artPathPoints.isEmpty();
        }

        /**
         * Creates an ArtPath BlendShape geometry preserving full per-point attributes.
         *
         * @param artPathPoints non-empty ordered list of ArtPath control points
         * @return ArtPath geometry with synchronized {@code positions} and {@code artPathPoints}
         */
        @CubismEditor(from = "5.0.00")
        public static Geometry artPath(final List<ArtPathPoint> artPathPoints) {
            final List<ArtPathPoint> copy = List.copyOf(Objects.requireNonNull(artPathPoints, "artPathPoints"));
            if (copy.isEmpty()) {
                throw new IllegalArgumentException(EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED);
            }
            return new Geometry(copy.stream().map(ArtPathPoint::position).toList(), null, copy);
        }

        /**
         * Validates and defensively copies the stored geometry payload.
         *
         * @param positions vertex or control-point positions
         * @param rotation rotation deformer form values, or {@code null} for point-based or attribute-only geometries
         * @param artPathPoints full ArtPath control points, or empty
         */
        public Geometry {
            artPathPoints = List.copyOf(Objects.requireNonNull(artPathPoints, "artPathPoints"));
            if (!artPathPoints.isEmpty()) {
                if (rotation != null) {
                    throw new IllegalArgumentException(EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED);
                }
                final List<Point2> derived =
                        artPathPoints.stream().map(ArtPathPoint::position).toList();
                final List<Point2> supplied = List.copyOf(Objects.requireNonNull(positions, "positions"));
                if (!supplied.isEmpty() && !supplied.equals(derived)) {
                    throw new IllegalArgumentException("ArtPath positions must match artPathPoints positions.");
                }
                positions = derived;
            } else {
                positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
                if (!positions.isEmpty() && rotation != null) {
                    throw new IllegalArgumentException(EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED);
                }
            }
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

    /**
     * Lightweight nonzero morph target key metadata without decoded vertex geometry.
     *
     * @param parameterGuid the parameter guid
     * @param value the nonzero key value
     * @param formGuid the native form guid
     */
    record KeyMetadata(String parameterGuid, float value, String formGuid) {
        private static final String INVALID_MORPH_IDENTITY_OR_KEY = "Invalid morph identity or key.";
        private static final String BLANK_FORM_IDENTITY = "Blank form identity.";
        private static final float BASE_KEY = 0f;

        /**
         * Creates a new {@code KeyMetadata} instance.
         *
         * @param parameterGuid the parameter guid
         * @param value the nonzero key value
         * @param formGuid the native form guid
         */
        public KeyMetadata {
            Objects.requireNonNull(parameterGuid);
            Objects.requireNonNull(formGuid);
            if (parameterGuid.isBlank() || !Float.isFinite(value) || value == BASE_KEY)
                throw new IllegalArgumentException(INVALID_MORPH_IDENTITY_OR_KEY);
            if (formGuid.isBlank()) throw new IllegalArgumentException(BLANK_FORM_IDENTITY);
        }
    }

    /**
     * Detached structural blend-shape metadata without decoded keyform vertex geometry.
     *
     * @param sourceGuid the source guid
     * @param baseFormGuid the ordinary base form guid
     * @param keys the bound nonzero key metadata entries
     * @param weightLimits this parameter's weight constraints
     */
    record Metadata(String sourceGuid, String baseFormGuid, List<KeyMetadata> keys, List<WeightLimit> weightLimits) {
        private static final String BLANK_SOURCE_IDENTITY = "Blank source identity.";
        private static final String BLANK_FORM_IDENTITY = "Blank form identity.";

        /**
         * Creates a new {@code Metadata} instance.
         *
         * @param sourceGuid the source guid
         * @param baseFormGuid the ordinary base form guid
         * @param keys the bound nonzero key metadata entries
         * @param weightLimits this parameter's weight constraints
         */
        public Metadata {
            Objects.requireNonNull(sourceGuid);
            Objects.requireNonNull(baseFormGuid);
            keys = List.copyOf(keys);
            weightLimits = List.copyOf(weightLimits);
            if (sourceGuid.isBlank()) throw new IllegalArgumentException(BLANK_SOURCE_IDENTITY);
            if (baseFormGuid.isBlank()) throw new IllegalArgumentException(BLANK_FORM_IDENTITY);
        }
    }
}
