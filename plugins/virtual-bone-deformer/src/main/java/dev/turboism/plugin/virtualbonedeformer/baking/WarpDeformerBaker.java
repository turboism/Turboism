package dev.turboism.plugin.virtualbonedeformer.baking;

import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.plugin.virtualbonedeformer.solver.SkeletalPhysicsState;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Bakes a {@link VirtualBoneRig} onto one or more native Cubism {@link WarpDeformer} grids using
 * LBS or DQS skinning and automatic intermediate keyform sampling for large rotations.
 */
public final class WarpDeformerBaker {

    /**
     * One baked keyform sample containing the parameter value and resulting canvas-space WarpDeformer
     * control points.
     *
     * @param parameterId swept parameter ID
     * @param parameterValue sampled parameter value
     * @param controlPoints baked canvas-space control points
     */
    public record BakedKeyformSample(String parameterId, double parameterValue, List<Point2> controlPoints) {
        /**
         * Validates fields and makes defensive copy of control points.
         *
         * @param parameterId parameter ID
         * @param parameterValue sampled value
         * @param controlPoints control points
         */
        public BakedKeyformSample {
            if (parameterId == null || parameterId.isBlank()) {
                throw new IllegalArgumentException("parameterId must not be null or blank");
            }
            controlPoints = List.copyOf(Objects.requireNonNull(controlPoints, "controlPoints"));
        }
    }

    /**
     * Complete immutable bake plan for one {@link WarpBindingDefinition}.
     *
     * @param warpDeformerId target WarpDeformer ID
     * @param parameterId swept parameter ID
     * @param samples ordered keyform samples (including intermediate rotation-subdivision keys)
     */
    public record WarpBakePlan(String warpDeformerId, String parameterId, List<BakedKeyformSample> samples) {
        /**
         * Validates fields and copies samples.
         *
         * @param warpDeformerId target WarpDeformer ID
         * @param parameterId swept parameter ID
         * @param samples baked samples
         */
        public WarpBakePlan {
            if (warpDeformerId == null || warpDeformerId.isBlank()) {
                throw new IllegalArgumentException("warpDeformerId must not be null or blank");
            }
            if (parameterId == null || parameterId.isBlank()) {
                throw new IllegalArgumentException("parameterId must not be null or blank");
            }
            samples = List.copyOf(Objects.requireNonNull(samples, "samples"));
        }
    }

    private WarpDeformerBaker() {}

    /**
     * Builds a deterministic {@link WarpBakePlan} across {@code baseKeyValues}, inserting
     * intermediate keyforms whenever bone rotation exceeds {@code binding.maxRotationStepDeg()}.
     *
     * @param rig virtual bone rig
     * @param binding target WarpDeformer binding
     * @param restControlPoints rest-pose WarpDeformer control points in canvas space
     * @param parameterId Cubism parameter ID being baked
     * @param baseKeyValues base parameter keyform values (e.g. {@code [-30.0, 0.0, 30.0]})
     * @param fixedParameters other constant parameter values
     * @return immutable bake plan
     */
    public static WarpBakePlan planParameterSweepBake(
            final VirtualBoneRig rig,
            final WarpBindingDefinition binding,
            final List<Point2> restControlPoints,
            final String parameterId,
            final List<Double> baseKeyValues,
            final Map<String, Double> fixedParameters) {
        Objects.requireNonNull(rig, "rig");
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(restControlPoints, "restControlPoints");

        final RigPoseState restPose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final Map<Integer, ControlPointWeights> weights =
                WarpGridSkinningSolver.resolveWeights(restControlPoints, restPose, binding);
        final List<Double> sampleValues = KeyformSamplingPlanner.planSamples(
                rig, parameterId, baseKeyValues, fixedParameters, binding.maxRotationStepDeg());

        final List<BakedKeyformSample> samples = new ArrayList<>(sampleValues.size());
        for (final double value : sampleValues) {
            final Map<String, Double> params =
                    fixedParameters == null ? new LinkedHashMap<>() : new LinkedHashMap<>(fixedParameters);
            params.put(parameterId, value);
            final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, params);
            final List<Point2> deformed =
                    WarpGridSkinningSolver.deform(restControlPoints, pose, weights, binding.skinningMethod());
            samples.add(new BakedKeyformSample(parameterId, value, deformed));
        }
        return new WarpBakePlan(binding.warpDeformerId(), parameterId, samples);
    }

    /**
     * Bakes a single-pose evaluation (optionally including 4-DOF skeletal physics) directly onto a
     * live {@link WarpDeformer}'s active keyform in canvas space.
     *
     * @param rig virtual bone rig
     * @param binding target WarpDeformer binding
     * @param warpDeformer live Cubism WarpDeformer handle
     * @param restControlPoints rest-pose control points in canvas space
     * @param parameterValues current parameter values
     * @param physicsState optional physics state
     * @param deltaSeconds elapsed time step in seconds
     * @return deformed control points written to the WarpDeformer
     */
    public static List<Point2> applyPoseToWarpDeformer(
            final VirtualBoneRig rig,
            final WarpBindingDefinition binding,
            final WarpDeformer warpDeformer,
            final List<Point2> restControlPoints,
            final Map<String, Double> parameterValues,
            final SkeletalPhysicsState physicsState,
            final double deltaSeconds) {
        Objects.requireNonNull(warpDeformer, "warpDeformer");
        final RigPoseState pose = RigEvaluator.evaluate(rig, parameterValues, physicsState, deltaSeconds);
        final Map<Integer, ControlPointWeights> weights =
                WarpGridSkinningSolver.resolveWeights(restControlPoints, pose, binding);
        final List<Point2> deformed =
                WarpGridSkinningSolver.deform(restControlPoints, pose, weights, binding.skinningMethod());
        final WarpEvaluationSnapshot currentEval = warpDeformer.evaluationSnapshot();
        if (currentEval.defaultKeyformLocked() && currentEval.currentKeyformIsDefault()) {
            throw new IllegalStateException("Cannot write canvas keyform on WarpDeformer "
                    + warpDeformer.id().value()
                    + ": default keyform is locked");
        }
        warpDeformer.setCurrentKeyformCanvasPositions(currentEval, deformed);
        return deformed;
    }
}
