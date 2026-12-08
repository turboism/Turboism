package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/** Native blend authoring for one parameter and object. The zero key represents the immutable ordinary base. */
@CubismEditor
public interface BlendShapeOperations {
    /** Returns stored forms and weight limits without evaluating slider values. */
    Snapshot snapshot();

    /** Creates absent nonzero keys. The implicit zero key must occur exactly once in the request. */
    void bind(List<Float> keys);

    /** Replaces one existing nonzero target with absolute stored geometry in the active transaction. */
    void write(float key, Geometry geometry);

    /** Replaces one existing nonzero target's stored opacity in {@code [0, 1]} in the active transaction. */
    default void writeOpacity(float key, float opacity) {
        throw new UnsupportedOperationException("Blend-shape opacity editing is unavailable.");
    }

    /** Returns stored form opacities keyed by native form GUID when exposed by the host. */
    default java.util.Map<String, Float> formOpacities() {
        return java.util.Map.of();
    }

    /** Replaces this morph parameter's weight constraints while preserving other parameters' constraints. */
    void setWeightLimits(List<WeightLimit> limits);

    /** A stored geometry payload uses points or rotation values, never both. */
    record Geometry(List<Point2> positions, RotationDeformerForm rotation) {
        private static final String EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED =
                "Exactly one geometry family is required.";

        public Geometry {
            positions = List.copyOf(positions);
            if (positions.isEmpty() == (rotation == null))
                throw new IllegalArgumentException(EXACTLY_ONE_GEOMETRY_FAMILY_IS_REQUIRED);
        }
    }

    /** One absolute stored form and its native identity. */
    record Form(String formGuid, Geometry geometry) {
        private static final String BLANK_FORM_IDENTITY = "Blank form identity.";

        public Form {
            Objects.requireNonNull(formGuid);
            Objects.requireNonNull(geometry);
            if (formGuid.isBlank()) throw new IllegalArgumentException(BLANK_FORM_IDENTITY);
        }
    }

    /** One nonzero native morph target. */
    record Key(String parameterGuid, float value, Form form) {
        private static final String INVALID_MORPH_IDENTITY_OR_KEY = "Invalid morph identity or key.";
        private static final float BASE_KEY = 0f;

        public Key {
            Objects.requireNonNull(parameterGuid);
            Objects.requireNonNull(form);
            if (parameterGuid.isBlank() || !Float.isFinite(value) || value == BASE_KEY)
                throw new IllegalArgumentException(INVALID_MORPH_IDENTITY_OR_KEY);
        }
    }

    /** A constraint parameter key limits this morph parameter's blend weight. */
    record WeightLimit(ParameterId parameterId, float key, float weight) {
        private static final String INVALID_BLEND_WEIGHT_CONSTRAINT = "Invalid blend weight constraint.";
        private static final float MIN_WEIGHT = 0f, MAX_WEIGHT = 1f;

        public WeightLimit {
            Objects.requireNonNull(parameterId);
            if (!Float.isFinite(key) || !Float.isFinite(weight) || weight < MIN_WEIGHT || weight > MAX_WEIGHT)
                throw new IllegalArgumentException(INVALID_BLEND_WEIGHT_CONSTRAINT);
        }
    }

    /** Detached source identity, base geometry, all morph keys, and this parameter's weight constraints. */
    record Snapshot(String sourceGuid, Form base, List<Key> keys, List<WeightLimit> weightLimits) {
        private static final String BLANK_SOURCE_IDENTITY = "Blank source identity.";

        public Snapshot {
            Objects.requireNonNull(sourceGuid);
            Objects.requireNonNull(base);
            keys = List.copyOf(keys);
            weightLimits = List.copyOf(weightLimits);
            if (sourceGuid.isBlank()) throw new IllegalArgumentException(BLANK_SOURCE_IDENTITY);
        }
    }
}
