package dev.turboism.plugin.virtualbonedeformer.baking;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Plans intermediate keyform sample values along a Cubism parameter sweep so that no bone rotates
 * more than {@code maxRotationStepDeg} between adjacent baked WarpDeformer keyforms.
 *
 * <p>Because Cubism linearly interpolates WarpDeformer control points between keyforms, rotating
 * a bone by {@code deltaTheta} between two keyforms causes midpoint radius shrinkage of
 * {@code 1 - cos(deltaTheta / 2)}. Inserting intermediate keyforms keeps shrinkage bounded below
 * visually imperceptible thresholds (for example {@code <= 1.5%} at 20-degree steps).</p>
 */
public final class KeyformSamplingPlanner {

    private static final int MAX_SUBDIVISIONS_PER_SPAN = 36;

    private KeyformSamplingPlanner() {}

    /**
     * Computes sorted parameter sample values spanning {@code baseKeyValues}, subdividing any span
     * whose maximum bone world rotation delta exceeds {@code maxRotationStepDeg}.
     *
     * @param rig virtual bone rig
     * @param parameterId Cubism parameter ID being swept
     * @param baseKeyValues ascending base parameter key values (at least 2 values)
     * @param fixedParameters other fixed parameter values held constant during the sweep
     * @param maxRotationStepDeg maximum allowed world rotation delta per interval (degrees, positive)
     * @return ascending deduplicated parameter sample values including all base keys and inserted intermediates
     */
    public static List<Double> planSamples(
            final VirtualBoneRig rig,
            final String parameterId,
            final List<Double> baseKeyValues,
            final Map<String, Double> fixedParameters,
            final double maxRotationStepDeg) {
        Objects.requireNonNull(rig, "rig");
        if (parameterId == null || parameterId.isBlank()) {
            throw new IllegalArgumentException("parameterId must not be null or blank");
        }
        Objects.requireNonNull(baseKeyValues, "baseKeyValues");
        if (baseKeyValues.isEmpty()) {
            return List.of();
        }
        if (baseKeyValues.size() == 1) {
            return List.copyOf(baseKeyValues);
        }
        if (!Double.isFinite(maxRotationStepDeg) || maxRotationStepDeg <= 0.0) {
            throw new IllegalArgumentException("maxRotationStepDeg must be finite and positive");
        }

        final List<Double> sorted = baseKeyValues.stream().sorted().distinct().toList();
        final Map<String, Double> baseParams =
                fixedParameters == null ? Map.of() : new LinkedHashMap<>(fixedParameters);

        final List<Double> result = new ArrayList<>();
        result.add(sorted.get(0));

        RigPoseState prevPose = evaluateAt(rig, parameterId, sorted.get(0), baseParams);
        for (int i = 1; i < sorted.size(); i++) {
            final double startVal = sorted.get(i - 1);
            final double endVal = sorted.get(i);
            final RigPoseState nextPose = evaluateAt(rig, parameterId, endVal, baseParams);

            final double maxDeltaDeg = maxBoneRotationDeltaDeg(rig, prevPose, nextPose);
            final int segments =
                    Math.min(MAX_SUBDIVISIONS_PER_SPAN, Math.max(1, (int) Math.ceil(maxDeltaDeg / maxRotationStepDeg)));

            for (int s = 1; s <= segments; s++) {
                final double t = (double) s / segments;
                final double sample = (s == segments) ? endVal : startVal + (endVal - startVal) * t;
                result.add(sample);
            }
            prevPose = nextPose;
        }
        return List.copyOf(result);
    }

    /**
     * Computes the maximum absolute world-rotation delta (in degrees) across all bones between two
     * evaluated rig poses.
     *
     * @param rig virtual bone rig
     * @param a first pose
     * @param b second pose
     * @return maximum absolute bone rotation delta in degrees
     */
    public static double maxBoneRotationDeltaDeg(final VirtualBoneRig rig, final RigPoseState a, final RigPoseState b) {
        double maxDelta = 0.0;
        for (final BoneDefinition bone : rig.bones()) {
            final String id = bone.boneId();
            final double rotA = a.worldPose(id).worldRotationXDeg();
            final double rotB = b.worldPose(id).worldRotationXDeg();
            double diff = Math.abs(rotB - rotA);
            // Also compare local pose delta to catch >180 deg sweeps cleanly.
            final double localDiff =
                    Math.abs(b.localPose(id).rotationDeg() - a.localPose(id).rotationDeg());
            if (diff > 180.0 && localDiff < 180.0) {
                diff = 360.0 - diff;
            }
            maxDelta = Math.max(maxDelta, Math.max(diff, localDiff));
        }
        return maxDelta;
    }

    private static RigPoseState evaluateAt(
            final VirtualBoneRig rig,
            final String parameterId,
            final double paramValue,
            final Map<String, Double> baseParams) {
        final Map<String, Double> params = new LinkedHashMap<>(baseParams);
        params.put(parameterId, paramValue);
        return RigEvaluator.evaluateKinematic(rig, params);
    }
}
