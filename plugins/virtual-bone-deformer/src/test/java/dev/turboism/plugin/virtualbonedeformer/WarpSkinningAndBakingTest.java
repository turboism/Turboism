package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.baking.DualQuaternion2D;
import dev.turboism.plugin.virtualbonedeformer.baking.KeyformSamplingPlanner;
import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompilationPlan;
import dev.turboism.plugin.virtualbonedeformer.baking.NativeRigCompiler;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpDeformerBaker;
import dev.turboism.plugin.virtualbonedeformer.baking.WarpGridSkinningSolver;
import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.BoneWeight;
import dev.turboism.plugin.virtualbonedeformer.model.ControlPointWeights;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneChannel;
import dev.turboism.plugin.virtualbonedeformer.model.ParameterBoneMapping;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.SkinningMethod;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WarpBindingDefinition;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class WarpSkinningAndBakingTest {

    @Test
    void dqsAvoidsCandyWrapperShrinkageComparedToLbsAtLargeBend() {
        final BoneDefinition upper = new BoneDefinition(
                "upper",
                "Upper",
                Optional.empty(),
                100.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition lower = new BoneDefinition(
                "lower",
                "Lower",
                Optional.of("upper"),
                100.0,
                new BoneTransform(100.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                new BoneTransform(0.0, 0.0, 160.0, 1.0, 1.0, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());

        final ControlPointWeights cpWeight =
                new ControlPointWeights(0, List.of(new BoneWeight("upper", 0.5), new BoneWeight("lower", 0.5)));
        final VirtualBoneRig rig = new VirtualBoneRig(
                "r",
                "m",
                "Elbow",
                Optional.empty(),
                List.of(upper, lower),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, Map.of());
        // Point off-axis near elbow joint at (100, 20).
        final List<Point2> restPoints = List.of(new Point2(100.0f, 20.0f));
        final Map<Integer, ControlPointWeights> weights = Map.of(0, cpWeight);

        final Point2 lbsPt = WarpGridSkinningSolver.deform(restPoints, pose, weights, SkinningMethod.LBS)
                .get(0);
        final Point2 dqsPt = WarpGridSkinningSolver.deform(restPoints, pose, weights, SkinningMethod.DQS)
                .get(0);

        final double lbsDistFromJoint = Math.hypot(lbsPt.x() - 100.0, lbsPt.y() - 0.0);
        final double dqsDistFromJoint = Math.hypot(dqsPt.x() - 100.0, dqsPt.y() - 0.0);
        // DQS preserves distance ~20 from elbow joint, while LBS collapses toward 0!
        assertTrue(dqsDistFromJoint > 19.0, "DQS should preserve volume/radius (~20), got " + dqsDistFromJoint);
        assertTrue(
                dqsDistFromJoint > lbsDistFromJoint + 10.0,
                "DQS should avoid LBS candy-wrapper collapse: dqs=" + dqsDistFromJoint + ", lbs=" + lbsDistFromJoint);
    }

    @Test
    void keyformSamplingPlannerInsertsIntermediateKeyformsForLargeRotations() {
        final BoneDefinition root = new BoneDefinition(
                "root",
                "Root",
                Optional.empty(),
                100.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final ParameterBoneMapping mapping = new ParameterBoneMapping(
                "ParamArmRotate", "root", ParameterBoneChannel.ROTATION, -1.0, 0.0, 1.0, -90.0, 0.0, 90.0);
        final WarpBindingDefinition binding = WarpBindingDefinition.defaults("D_WARP_ARM", "guid-warp-arm");
        final VirtualBoneRig rig = new VirtualBoneRig(
                "r",
                "m",
                "Arm",
                Optional.empty(),
                List.of(root),
                List.of(),
                List.of(),
                List.of(),
                List.of(binding),
                List.of(mapping),
                true);

        final List<Double> samples =
                KeyformSamplingPlanner.planSamples(rig, "ParamArmRotate", List.of(-1.0, 0.0, 1.0), Map.of(), 20.0);
        // Each 90 deg segment with 20 deg threshold needs >= 5 intervals -> > 3 total samples.
        assertTrue(samples.size() >= 11, "Expected intermediate keyforms inserted, got " + samples);
        assertEquals(-1.0, samples.get(0), 1e-6);
        assertEquals(1.0, samples.get(samples.size() - 1), 1e-6);

        final List<Point2> restGrid = List.of(
                new Point2(0.0f, -10.0f), new Point2(100.0f, -10.0f),
                new Point2(0.0f, 10.0f), new Point2(100.0f, 10.0f));
        final WarpDeformerBaker.WarpBakePlan plan = WarpDeformerBaker.planParameterSweepBake(
                rig, binding, restGrid, "ParamArmRotate", List.of(-1.0, 0.0, 1.0), Map.of());
        assertEquals(samples.size(), plan.samples().size());
        assertEquals("D_WARP_ARM", plan.warpDeformerId());
    }

    @Test
    void nativeRigCompilerProducesRotationDeformersSkinningAndPhysics() {
        final BoneDefinition root = new BoneDefinition(
                "b0",
                "HairRoot",
                Optional.empty(),
                60.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition mid = new BoneDefinition(
                "b1",
                "HairMid",
                Optional.of("b0"),
                60.0,
                new BoneTransform(60.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final SkeletalPhysicsConfig phys = SkeletalPhysicsConfig.defaults("p1", "HairPhysics", "b1");
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rigHair",
                "m",
                "HairRig",
                Optional.empty(),
                List.of(root, mid),
                List.of(),
                List.of(),
                List.of(phys),
                List.of(),
                List.of(),
                true);

        final NativeRigCompilationPlan plan = NativeRigCompiler.compile(rig, List.of("ArtMeshHair"));
        assertEquals(2, plan.rotationDeformers().size());
        assertEquals(
                "turboism_bone_deformer_b0", plan.rotationDeformers().get(0).deformerId());
        assertEquals(
                "turboism_bone_deformer_b1", plan.rotationDeformers().get(1).deformerId());
        assertTrue(plan.rotationDeformers().get(0).parentDeformerId().isEmpty());
        assertEquals(
                Optional.of(plan.rotationDeformers().get(0).deformerId()),
                plan.rotationDeformers().get(1).parentDeformerId());
        assertFalse(plan.skinningRequests().isEmpty());
        assertTrue(plan.physicsDocument().isPresent());
        assertFalse(plan.physicsDocument().get().groups().isEmpty());
    }

    @Test
    void dualQuaternionIdentityPreservesPointExactly() {
        final DualQuaternion2D dq = DualQuaternion2D.fromRigid(0.0, 15.0, -25.0);
        final Point2 pt = dq.transformPoint(10.0, 5.0);
        assertEquals(25.0f, pt.x(), 1e-4f);
        assertEquals(-20.0f, pt.y(), 1e-4f);
    }
}
