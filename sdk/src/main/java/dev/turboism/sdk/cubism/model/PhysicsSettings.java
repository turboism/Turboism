package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/** Read-only physics settings document projection of the active model. */
@CubismEditor
public interface PhysicsSettings {

    /** Returns the horizontal gravity component of the physics settings. */
    float gravityX();

    /** Returns the vertical gravity component of the physics settings. */
    float gravityY();

    /** Returns the horizontal wind component of the physics settings. */
    float windX();

    /** Returns the vertical wind component of the physics settings. */
    float windY();

    /** Returns the settings FPS, or {@code null} when the host does not pin one. */
    Integer settingFps();

    /** Returns every physics settings source in stable model order. */
    List<PhysicsSettingsSource> sources();

    /** Input parameter driver that feeds position or angle force into a physics group. */
    record InputBinding(
            ParameterId parameterId,
            String type,
            float weight,
            boolean reverse,
            float angleScale,
            float translationScaleX,
            float translationScaleY) {

        /** Validates finite numeric values and required identifiers. */
        public InputBinding {
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(type, "type");
            if (type.isBlank()
                    || !Float.isFinite(weight)
                    || !Float.isFinite(angleScale)
                    || !Float.isFinite(translationScaleX)
                    || !Float.isFinite(translationScaleY)) {
                throw new IllegalArgumentException("Invalid physics input binding.");
            }
        }
    }

    /** Output parameter target driven by a simulated pendulum vertex. */
    record OutputBinding(
            ParameterId parameterId,
            int vertexIndex,
            String type,
            float weight,
            boolean reverse,
            float angleScale,
            float translationScaleX,
            float translationScaleY) {

        /** Validates finite numeric values, vertex index, and required identifiers. */
        public OutputBinding {
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(type, "type");
            if (vertexIndex < 0
                    || type.isBlank()
                    || !Float.isFinite(weight)
                    || !Float.isFinite(angleScale)
                    || !Float.isFinite(translationScaleX)
                    || !Float.isFinite(translationScaleY)) {
                throw new IllegalArgumentException("Invalid physics output binding.");
            }
        }

        /** Returns the active output multiplier matching Cubism's Scale column for this output type. */
        public float effectiveScale() {
            final String normalized = type.strip().toUpperCase(java.util.Locale.ROOT);
            if ("X".equals(normalized) || "SRC_TO_X".equals(normalized)) {
                return translationScaleX;
            }
            if ("Y".equals(normalized) || "SRC_TO_Y".equals(normalized)) {
                return translationScaleY;
            }
            return angleScale;
        }
    }

    /** Single node inside a chained physics pendulum. */
    record PendulumVertex(float x, float y, float mobility, float delay, float acceleration, float radius) {

        /** Validates finite coordinates and pendulum parameters. */
        public PendulumVertex {
            if (!Float.isFinite(x)
                    || !Float.isFinite(y)
                    || !Float.isFinite(mobility)
                    || !Float.isFinite(delay)
                    || !Float.isFinite(acceleration)
                    || !Float.isFinite(radius)
                    || radius < 0f) {
                throw new IllegalArgumentException("Invalid physics pendulum vertex.");
            }
        }

        /** Returns the pendulum segment length, which Cubism stores in {@link #radius()}. */
        public float length() {
            return radius;
        }
    }

    /** Complete authored specification for one physics group. */
    record GroupSpec(
            String id,
            String name,
            boolean enabled,
            float normalizationPositionMin,
            float normalizationPositionDefault,
            float normalizationPositionMax,
            float normalizationAngleMin,
            float normalizationAngleDefault,
            float normalizationAngleMax,
            List<InputBinding> inputs,
            List<OutputBinding> outputs,
            List<PendulumVertex> vertices) {

        /** Validates group identifiers, normalization bounds, and immutable lists. */
        public GroupSpec {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            inputs = List.copyOf(Objects.requireNonNull(inputs, "inputs"));
            outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
            vertices = List.copyOf(Objects.requireNonNull(vertices, "vertices"));
            if (id.isBlank()
                    || name.isBlank()
                    || !Float.isFinite(normalizationPositionMin)
                    || !Float.isFinite(normalizationPositionDefault)
                    || !Float.isFinite(normalizationPositionMax)
                    || !Float.isFinite(normalizationAngleMin)
                    || !Float.isFinite(normalizationAngleDefault)
                    || !Float.isFinite(normalizationAngleMax)) {
                throw new IllegalArgumentException("Invalid physics group specification.");
            }
        }
    }

    /** Complete authored physics settings document for replacement on a model. */
    record DocumentSpec(
            float gravityX, float gravityY, float windX, float windY, Integer settingFps, List<GroupSpec> groups) {

        /** Validates global force vectors, optional FPS, and immutable group list. */
        public DocumentSpec {
            groups = List.copyOf(Objects.requireNonNull(groups, "groups"));
            if (!Float.isFinite(gravityX)
                    || !Float.isFinite(gravityY)
                    || !Float.isFinite(windX)
                    || !Float.isFinite(windY)
                    || (settingFps != null && settingFps <= 0)) {
                throw new IllegalArgumentException("Invalid physics document specification.");
            }
        }
    }
}
