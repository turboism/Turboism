package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Read-only physics settings document projection of the active model. */
@CubismEditor
public interface PhysicsSettings {

    /**
     * Returns the horizontal gravity component of the physics settings.
     *
     * @return the gravity x
     */
    float gravityX();

    /**
     * Returns the vertical gravity component of the physics settings.
     *
     * @return the gravity y
     */
    float gravityY();

    /**
     * Returns the horizontal wind component of the physics settings.
     *
     * @return the wind x
     */
    float windX();

    /**
     * Returns the vertical wind component of the physics settings.
     *
     * @return the wind y
     */
    float windY();

    /**
     * Returns the settings FPS, or {@code null} when the host does not pin one.
     *
     * @return the setting FPS
     */
    Integer settingFps();

    /**
     * Returns every physics settings source in stable model order.
     *
     * @return the sources
     */
    List<PhysicsSettingsSource> sources();

    /**
     * Input parameter driver that feeds position or angle force into a physics group.
     *
     * @param parameterId the parameter ID
     * @param type the type
     * @param weight the weight
     * @param reverse the reverse
     * @param angleScale the angle scale
     * @param translationScaleX the translation scale x
     * @param translationScaleY the translation scale y
     */
    record InputBinding(
            ParameterId parameterId,
            String type,
            float weight,
            boolean reverse,
            float angleScale,
            float translationScaleX,
            float translationScaleY) {

        /**
         * Validates finite numeric values and required identifiers.
         *
         * @param parameterId the parameter ID
         * @param type the type
         * @param weight the weight
         * @param reverse the reverse
         * @param angleScale the angle scale
         * @param translationScaleX the translation scale x
         * @param translationScaleY the translation scale y
         */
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

    /**
     * Output parameter target driven by a simulated pendulum vertex.
     *
     * @param parameterId the parameter ID
     * @param vertexIndex the vertex index
     * @param type the type
     * @param weight the weight
     * @param reverse the reverse
     * @param angleScale the angle scale
     * @param translationScaleX the translation scale x
     * @param translationScaleY the translation scale y
     */
    record OutputBinding(
            ParameterId parameterId,
            int vertexIndex,
            String type,
            float weight,
            boolean reverse,
            float angleScale,
            float translationScaleX,
            float translationScaleY) {

        /**
         * Validates finite numeric values, vertex index, and required identifiers.
         *
         * @param parameterId the parameter ID
         * @param vertexIndex the vertex index
         * @param type the type
         * @param weight the weight
         * @param reverse the reverse
         * @param angleScale the angle scale
         * @param translationScaleX the translation scale x
         * @param translationScaleY the translation scale y
         */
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

        /**
         * Returns the active output multiplier matching Cubism's Scale column for this output type.
         *
         * @return the effective scale
         */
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

    /**
     * Single node inside a chained physics pendulum.
     *
     * @param x the x
     * @param y the y
     * @param mobility the mobility
     * @param delay the delay
     * @param acceleration the acceleration
     * @param radius the radius
     */
    record PendulumVertex(float x, float y, float mobility, float delay, float acceleration, float radius) {

        /**
         * Validates finite coordinates and pendulum parameters.
         *
         * @param x the x
         * @param y the y
         * @param mobility the mobility
         * @param delay the delay
         * @param acceleration the acceleration
         * @param radius the radius
         */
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

        /**
         * Returns the pendulum segment length, which Cubism stores in {@link #radius()}.
         *
         * @return the length
         */
        public float length() {
            return radius;
        }
    }

    /**
     * Complete authored specification for one physics group.
     *
     * @param id the ID
     * @param name the name
     * @param enabled the enabled
     * @param normalizationPositionMin the normalization position min
     * @param normalizationPositionDefault the normalization position default
     * @param normalizationPositionMax the normalization position max
     * @param normalizationAngleMin the normalization angle min
     * @param normalizationAngleDefault the normalization angle default
     * @param normalizationAngleMax the normalization angle max
     * @param inputs the inputs
     * @param outputs the outputs
     * @param vertices the vertices
     */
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

        /**
         * Validates group identifiers, normalization bounds, and immutable lists.
         *
         * @param id the ID
         * @param name the name
         * @param enabled the enabled
         * @param normalizationPositionMin the normalization position min
         * @param normalizationPositionDefault the normalization position default
         * @param normalizationPositionMax the normalization position max
         * @param normalizationAngleMin the normalization angle min
         * @param normalizationAngleDefault the normalization angle default
         * @param normalizationAngleMax the normalization angle max
         * @param inputs the inputs
         * @param outputs the outputs
         * @param vertices the vertices
         */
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

    /**
     * Complete authored physics settings document for replacement on a model.
     *
     * @param gravityX the gravity x
     * @param gravityY the gravity y
     * @param windX the wind x
     * @param windY the wind y
     * @param settingFps the setting FPS
     * @param groups the groups
     */
    record DocumentSpec(
            float gravityX, float gravityY, float windX, float windY, Integer settingFps, List<GroupSpec> groups) {

        /**
         * Validates global force vectors, optional FPS, and immutable group list.
         *
         * @param gravityX the gravity x
         * @param gravityY the gravity y
         * @param windX the wind x
         * @param windY the wind y
         * @param settingFps the setting FPS
         * @param groups the groups
         */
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

    /** Curve fitting strategy for non-dialog physics-to-animation baking. */
    @CubismEditor(from = "5.0.00")
    enum CurveMode {
        /** Runs Cubism's native optimal curve reducer after baking every simulated frame. */
        OPTIMAL_CURVE,
        /** Keeps a keyframe on every simulated frame without curve reduction. */
        EVERY_FRAME
    }

    /**
     * Target animation document, scene, and Live2D model track for physics baking.
     *
     * @param animationName display name of the open {@link AnimationDocument}
     * @param sceneGuid host guid of the target {@link AnimationScene}
     * @param trackGuid host guid of the target Live2D model {@link AnimationTrack}
     */
    @CubismEditor(from = "5.0.00")
    record PhysicsBakeTarget(String animationName, String sceneGuid, String trackGuid) {

        /**
         * Validates a physics bake timeline target.
         *
         * @param animationName display name of the open {@link AnimationDocument}
         * @param sceneGuid host guid of the target {@link AnimationScene}
         * @param trackGuid host guid of the target Live2D model {@link AnimationTrack}
         */
        public PhysicsBakeTarget {
            if (animationName == null || animationName.isBlank()) {
                throw new IllegalArgumentException("animationName must be non-blank");
            }
            if (sceneGuid == null || sceneGuid.isBlank()) {
                throw new IllegalArgumentException("sceneGuid must be non-blank");
            }
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
        }
    }

    /**
     * Request for non-dialog programmatic physics-to-animation baking.
     *
     * @param target animation document, scene, and model track receiving baked curves
     * @param fromFrame optional inclusive start frame (defaults to track/keyframe start when empty)
     * @param toFrame optional inclusive end frame (defaults to track/keyframe end when empty)
     * @param physicsGroupIds optional physics group ID or name filter (empty selects all enabled groups)
     * @param outputParameterIds optional output parameter ID filter (empty selects all outputs of matched groups)
     * @param framesPerSecond optional physics calculation FPS (defaults to model physics setting FPS or scene FPS)
     * @param includeBreath whether {@code ParamBreath} may be included when bound as a physics output
     * @param curveMode curve fitting mode ({@link CurveMode#OPTIMAL_CURVE} or {@link CurveMode#EVERY_FRAME})
     * @param duplicateSceneBackup whether to duplicate the target scene ({@code _COPY}) before baking
     */
    @CubismEditor(from = "5.0.00")
    record PhysicsBakeRequest(
            PhysicsBakeTarget target,
            Optional<Integer> fromFrame,
            Optional<Integer> toFrame,
            Set<String> physicsGroupIds,
            Set<ParameterId> outputParameterIds,
            Optional<Double> framesPerSecond,
            boolean includeBreath,
            CurveMode curveMode,
            boolean duplicateSceneBackup) {

        /**
         * Validates and defensively copies a non-dialog physics baking request.
         *
         * @param target animation document, scene, and model track receiving baked curves
         * @param fromFrame optional inclusive start frame
         * @param toFrame optional inclusive end frame
         * @param physicsGroupIds optional physics group ID or name filter
         * @param outputParameterIds optional output parameter ID filter
         * @param framesPerSecond optional physics calculation FPS
         * @param includeBreath whether {@code ParamBreath} may be included when bound as a physics output
         * @param curveMode curve fitting mode
         * @param duplicateSceneBackup whether to duplicate the target scene before baking
         */
        public PhysicsBakeRequest {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(fromFrame, "fromFrame");
            Objects.requireNonNull(toFrame, "toFrame");
            if (fromFrame.isPresent() && toFrame.isPresent() && fromFrame.get() > toFrame.get()) {
                throw new IllegalArgumentException("fromFrame must be <= toFrame");
            }
            Objects.requireNonNull(physicsGroupIds, "physicsGroupIds");
            final Set<String> groupCopy = new LinkedHashSet<>(physicsGroupIds.size());
            for (final String groupId : physicsGroupIds) {
                if (groupId == null || groupId.isBlank()) {
                    throw new IllegalArgumentException("physicsGroupIds entries must be non-blank");
                }
                groupCopy.add(groupId);
            }
            physicsGroupIds = Collections.unmodifiableSet(groupCopy);

            Objects.requireNonNull(outputParameterIds, "outputParameterIds");
            final Set<ParameterId> outputCopy = new LinkedHashSet<>(outputParameterIds.size());
            for (final ParameterId paramId : outputParameterIds) {
                outputCopy.add(Objects.requireNonNull(paramId, "outputParameterIds entry"));
            }
            outputParameterIds = Collections.unmodifiableSet(outputCopy);

            Objects.requireNonNull(framesPerSecond, "framesPerSecond");
            framesPerSecond.ifPresent(fps -> {
                if (!Double.isFinite(fps) || fps <= 0.0) {
                    throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
                }
            });
            Objects.requireNonNull(curveMode, "curveMode");
        }
    }

    /**
     * Result summary of a non-dialog programmatic physics-to-animation bake.
     *
     * @param animationName display name of the baked animation document
     * @param sceneGuid host guid of the baked scene
     * @param trackGuid host guid of the baked Live2D model track
     * @param fromFrame inclusive start frame simulated and written
     * @param toFrame inclusive end frame simulated and written
     * @param framesPerSecond physics calculation FPS used during simulation
     * @param curveMode curve fitting mode applied
     * @param backupSceneGuid host guid of the duplicated backup scene when {@code duplicateSceneBackup} was true
     * @param totalKeyframesWritten total resulting keyframes across all baked output parameters
     * @param keyframeCountsByParameter ordered map from baked output {@link ParameterId} to resulting keyframe count
     */
    @CubismEditor(from = "5.0.00")
    record PhysicsBakeResult(
            String animationName,
            String sceneGuid,
            String trackGuid,
            int fromFrame,
            int toFrame,
            double framesPerSecond,
            CurveMode curveMode,
            Optional<String> backupSceneGuid,
            int totalKeyframesWritten,
            Map<ParameterId, Integer> keyframeCountsByParameter) {

        /**
         * Validates and defensively copies a physics baking result summary.
         *
         * @param animationName display name of the baked animation document
         * @param sceneGuid host guid of the baked scene
         * @param trackGuid host guid of the baked Live2D model track
         * @param fromFrame inclusive start frame simulated and written
         * @param toFrame inclusive end frame simulated and written
         * @param framesPerSecond physics calculation FPS used during simulation
         * @param curveMode curve fitting mode applied
         * @param backupSceneGuid optional backup scene guid
         * @param totalKeyframesWritten total resulting keyframes across all baked output parameters
         * @param keyframeCountsByParameter ordered map from parameter ID to resulting keyframe count
         */
        public PhysicsBakeResult {
            if (animationName == null || animationName.isBlank()) {
                throw new IllegalArgumentException("animationName must be non-blank");
            }
            if (sceneGuid == null || sceneGuid.isBlank()) {
                throw new IllegalArgumentException("sceneGuid must be non-blank");
            }
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            if (fromFrame > toFrame) {
                throw new IllegalArgumentException("fromFrame must be <= toFrame");
            }
            if (!Double.isFinite(framesPerSecond) || framesPerSecond <= 0.0) {
                throw new IllegalArgumentException("framesPerSecond must be finite and > 0");
            }
            Objects.requireNonNull(curveMode, "curveMode");
            Objects.requireNonNull(backupSceneGuid, "backupSceneGuid");
            if (totalKeyframesWritten < 0) {
                throw new IllegalArgumentException("totalKeyframesWritten must be >= 0");
            }
            Objects.requireNonNull(keyframeCountsByParameter, "keyframeCountsByParameter");
            final Map<ParameterId, Integer> copy = new LinkedHashMap<>(keyframeCountsByParameter.size());
            for (final Map.Entry<ParameterId, Integer> entry : keyframeCountsByParameter.entrySet()) {
                final ParameterId key = Objects.requireNonNull(entry.getKey(), "parameterId");
                final Integer count = Objects.requireNonNull(entry.getValue(), "keyframeCount");
                if (count < 0) {
                    throw new IllegalArgumentException("keyframeCount must be >= 0");
                }
                copy.put(key, count);
            }
            keyframeCountsByParameter = Collections.unmodifiableMap(copy);
        }
    }
}
