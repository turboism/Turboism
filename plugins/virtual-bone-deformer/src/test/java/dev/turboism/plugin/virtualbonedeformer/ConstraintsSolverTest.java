package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.IkConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.TransformConstraintDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class ConstraintsSolverTest {

    private static final double EPS = 1e-2;

    @Test
    void twoBoneIkReachesTargetAndRespectsBendDirection() {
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
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());

        final IkConstraintDefinition ikPositive = new IkConstraintDefinition(
                "ik1",
                "ArmIK",
                0,
                "upper",
                Optional.of("lower"),
                Optional.empty(),
                100.0,
                100.0,
                1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);
        final IkConstraintDefinition ikNegative = new IkConstraintDefinition(
                "ik1",
                "ArmIK",
                0,
                "upper",
                Optional.of("lower"),
                Optional.empty(),
                100.0,
                100.0,
                -1,
                1.0,
                0.0,
                false,
                false,
                false,
                true);

        final VirtualBoneRig rigPos = new VirtualBoneRig(
                "r",
                "m",
                "IK",
                Optional.empty(),
                List.of(upper, lower),
                List.of(ikPositive),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        final VirtualBoneRig rigNeg = new VirtualBoneRig(
                "r",
                "m",
                "IK",
                Optional.empty(),
                List.of(upper, lower),
                List.of(ikNegative),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        final RigPoseState posePos = RigEvaluator.evaluateKinematic(rigPos, Map.of());
        final WorldTransform lowerPos = posePos.worldPose("lower");
        final double tipPosX = lowerPos.applyX(100.0, 0.0);
        final double tipPosY = lowerPos.applyY(100.0, 0.0);
        assertEquals(100.0, tipPosX, EPS);
        assertEquals(100.0, tipPosY, EPS);

        final RigPoseState poseNeg = RigEvaluator.evaluateKinematic(rigNeg, Map.of());
        final WorldTransform lowerNeg = poseNeg.worldPose("lower");
        final double tipNegX = lowerNeg.applyX(100.0, 0.0);
        final double tipNegY = lowerNeg.applyY(100.0, 0.0);
        assertEquals(100.0, tipNegX, EPS);
        assertEquals(100.0, tipNegY, EPS);

        // Opposite bend directions produce distinct elbow positions on opposite sides of the target line.
        assertTrue(Math.hypot(lowerPos.worldX() - lowerNeg.worldX(), lowerPos.worldY() - lowerNeg.worldY()) > 10.0);
    }

    @Test
    void twoBoneIkSoftnessAndStretchWorkDeterministically() {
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
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());

        final IkConstraintDefinition ikStretch = new IkConstraintDefinition(
                "ikS",
                "StretchIK",
                0,
                "upper",
                Optional.of("lower"),
                Optional.empty(),
                260.0,
                0.0,
                1,
                1.0,
                0.0,
                false,
                true,
                false,
                true);
        final VirtualBoneRig rigStretch = new VirtualBoneRig(
                "r",
                "m",
                "Stretch",
                Optional.empty(),
                List.of(upper, lower),
                List.of(ikStretch),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        final RigPoseState stretched = RigEvaluator.evaluateKinematic(rigStretch, Map.of());
        final WorldTransform lowerWorld = stretched.worldPose("lower");
        assertTrue(lowerWorld.applyX(100.0, 0.0) > 250.0, "Stretched limb should reach beyond rest length 200");

        final IkConstraintDefinition ikSoft = new IkConstraintDefinition(
                "ikSoft",
                "SoftIK",
                0,
                "upper",
                Optional.of("lower"),
                Optional.empty(),
                195.0,
                0.0,
                1,
                1.0,
                20.0,
                false,
                false,
                false,
                true);
        final VirtualBoneRig rigSoft = new VirtualBoneRig(
                "r",
                "m",
                "Soft",
                Optional.empty(),
                List.of(upper, lower),
                List.of(ikSoft),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);
        final RigPoseState softPose = RigEvaluator.evaluateKinematic(rigSoft, Map.of());
        assertTrue(
                softPose.worldPose("lower").applyX(100.0, 0.0) < 195.0,
                "Softness damps extension smoothly before full reach");
    }

    @Test
    void transformConstraintCopiesTargetTransformWithMix() {
        final BoneDefinition target = new BoneDefinition(
                "target",
                "Target",
                Optional.empty(),
                50.0,
                BoneTransform.IDENTITY,
                new BoneTransform(40.0, 20.0, 60.0, 1.0, 1.0, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition follower = new BoneDefinition(
                "follower",
                "Follower",
                Optional.empty(),
                50.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final TransformConstraintDefinition tc = new TransformConstraintDefinition(
                "tc1",
                "Follow",
                0,
                "target",
                List.of("follower"),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.5,
                0.5,
                0.5,
                0.0,
                0.0,
                0.0,
                false,
                false,
                true);

        final VirtualBoneRig rig = new VirtualBoneRig(
                "r",
                "m",
                "TC",
                Optional.empty(),
                List.of(target, follower),
                List.of(),
                List.of(tc),
                List.of(),
                List.of(),
                List.of(),
                true);

        final RigPoseState pose = RigEvaluator.evaluateKinematic(rig, Map.of());
        final WorldTransform fw = pose.worldPose("follower");
        assertEquals(20.0, fw.worldX(), EPS);
        assertEquals(10.0, fw.worldY(), EPS);
        assertEquals(30.0, fw.worldRotationXDeg(), EPS);
    }
}
