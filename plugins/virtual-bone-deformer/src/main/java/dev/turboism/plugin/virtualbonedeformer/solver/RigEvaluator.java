package dev.turboism.plugin.virtualbonedeformer.solver;

import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic full-pipeline evaluator for a {@link VirtualBoneRig}:
 * <ol>
 *   <li>Forward Kinematics (rest + pose + Cubism parameter mappings)</li>
 *   <li>1-Bone / 2-Bone IK constraints (sorted by {@code order})</li>
 *   <li>Transform constraints (sorted by {@code order})</li>
 *   <li>4-DOF Skeletal Physics constraints (sorted by {@code order}, optional)</li>
 * </ol>
 */
public final class RigEvaluator {

    private RigEvaluator() {}

    /**
     * Evaluates the rig purely kinematically (FK -> IK -> Transform) without advancing physics.
     *
     * @param rig virtual bone rig
     * @param parameterValues current Cubism parameter values
     * @return evaluated pose state
     */
    public static RigPoseState evaluateKinematic(final VirtualBoneRig rig, final Map<String, Double> parameterValues) {
        return evaluate(rig, parameterValues, null, 0.0);
    }

    /**
     * Evaluates the full rig including 4-DOF skeletal physics for an explicit elapsed step
     * {@code deltaSeconds}.
     *
     * @param rig virtual bone rig
     * @param parameterValues current Cubism parameter values
     * @param physicsState optional persistent physics state ({@code null} skips physics)
     * @param deltaSeconds elapsed simulation step in seconds
     * @return evaluated pose state
     */
    public static RigPoseState evaluate(
            final VirtualBoneRig rig,
            final Map<String, Double> parameterValues,
            final SkeletalPhysicsState physicsState,
            final double deltaSeconds) {
        Objects.requireNonNull(rig, "rig");
        final RigPoseState pose = ForwardKinematicsSolver.solve(rig, parameterValues);
        if (!rig.enabled()) {
            return pose;
        }

        final List<IkConstraintDefinition> orderedIk = rig.ikConstraints().stream()
                .sorted(Comparator.comparingInt(IkConstraintDefinition::order))
                .toList();
        for (final IkConstraintDefinition ik : orderedIk) {
            TwoBoneIkSolver.apply(ik, pose);
        }

        final List<TransformConstraintDefinition> orderedTransforms = rig.transformConstraints().stream()
                .sorted(Comparator.comparingInt(TransformConstraintDefinition::order))
                .toList();
        for (final TransformConstraintDefinition tc : orderedTransforms) {
            TransformConstraintSolver.apply(tc, pose);
        }

        if (physicsState != null && !rig.physicsConfigs().isEmpty()) {
            final List<SkeletalPhysicsConfig> orderedPhysics = rig.physicsConfigs().stream()
                    .sorted(Comparator.comparingInt(SkeletalPhysicsConfig::order))
                    .toList();
            for (final SkeletalPhysicsConfig cfg : orderedPhysics) {
                SkeletalPhysicsSolver.apply(cfg, physicsState, pose, deltaSeconds);
            }
        }
        return pose;
    }

    /**
     * Evaluates the full rig at an absolute timeline timestamp, automatically resetting 4-DOF
     * physics state whenever {@code timelineSeconds} moves backward.
     *
     * @param rig virtual bone rig
     * @param parameterValues current Cubism parameter values
     * @param physicsState persistent physics state
     * @param timelineSeconds absolute timeline time in seconds
     * @return evaluated pose state
     */
    public static RigPoseState evaluateAtTimeline(
            final VirtualBoneRig rig,
            final Map<String, Double> parameterValues,
            final SkeletalPhysicsState physicsState,
            final double timelineSeconds) {
        Objects.requireNonNull(physicsState, "physicsState");
        final double dt = physicsState.advanceTimeline(timelineSeconds);
        return evaluate(rig, parameterValues, physicsState, dt);
    }
}
