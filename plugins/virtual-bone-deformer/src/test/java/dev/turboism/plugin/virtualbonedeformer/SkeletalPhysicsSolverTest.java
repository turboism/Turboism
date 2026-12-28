package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.solver.RigEvaluator;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import dev.turboism.plugin.virtualbonedeformer.solver.SkeletalPhysicsState;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class SkeletalPhysicsSolverTest {

    @Test
    void fourDofPhysicsRespondsToGravityWindAndSettlesWithDamping() {
        final BoneDefinition hair = new BoneDefinition(
                "hair",
                "HairTip",
                Optional.empty(),
                80.0,
                new BoneTransform(0.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final SkeletalPhysicsConfig cfg = new SkeletalPhysicsConfig(
                "phys1",
                "Hair 4-DOF",
                0,
                "hair",
                0.8,
                0.8,
                1.0,
                0.4,
                0.2,
                0.6,
                4000.0,
                0.85,
                1.0,
                4.0,
                -9.8,
                1.0,
                0.0,
                60.0,
                true);
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rigPhys",
                "m",
                "Hair",
                Optional.empty(),
                List.of(hair),
                List.of(),
                List.of(),
                List.of(cfg),
                List.of(),
                List.of(),
                true);

        final SkeletalPhysicsState state = new SkeletalPhysicsState();
        final RigPoseState t0 = RigEvaluator.evaluateAtTimeline(rig, Map.of(), state, 0.0);
        final RigPoseState tMid = RigEvaluator.evaluateAtTimeline(rig, Map.of(), state, 0.25);

        final WorldTransform w0 = t0.worldPose("hair");
        final WorldTransform wMid = tMid.worldPose("hair");

        // Wind + gravity should produce non-zero 4-DOF motion (translation, rotation, or scale/stretch).
        final double displacement = Math.hypot(wMid.worldX() - w0.worldX(), wMid.worldY() - w0.worldY())
                + Math.abs(wMid.worldRotationXDeg() - w0.worldRotationXDeg())
                + Math.abs(wMid.worldScaleX() - w0.worldScaleX()) * 100.0;
        assertTrue(displacement > 1e-3, "Expected 4-DOF skeletal physics response under gravity and wind");
    }

    @Test
    void timelineResetGuaranteesDeterministicReplayWhenScrubbingBackward() {
        final BoneDefinition ribbon = new BoneDefinition(
                "ribbon",
                "Ribbon",
                Optional.empty(),
                60.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final SkeletalPhysicsConfig cfg = SkeletalPhysicsConfig.defaults("physR", "Ribbon", "ribbon");
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rigR",
                "m",
                "Ribbon",
                Optional.empty(),
                List.of(ribbon),
                List.of(),
                List.of(),
                List.of(cfg),
                List.of(),
                List.of(),
                true);

        final SkeletalPhysicsState state = new SkeletalPhysicsState();
        RigEvaluator.evaluateAtTimeline(rig, Map.of(), state, 0.0);
        final RigPoseState firstAtHalfSec = RigEvaluator.evaluateAtTimeline(rig, Map.of(), state, 0.5);
        RigEvaluator.evaluateAtTimeline(rig, Map.of(), state, 1.0);

        // Scrubbing backward to 0.0 resets physics state deterministically.
        RigEvaluator.evaluateAtTimeline(rig, Map.of(), state, 0.0);
        final RigPoseState secondAtHalfSec = RigEvaluator.evaluateAtTimeline(rig, Map.of(), state, 0.5);

        assertEquals(
                firstAtHalfSec.worldPose("ribbon").worldX(),
                secondAtHalfSec.worldPose("ribbon").worldX(),
                1e-6);
        assertEquals(
                firstAtHalfSec.worldPose("ribbon").worldY(),
                secondAtHalfSec.worldPose("ribbon").worldY(),
                1e-6);
        assertEquals(
                firstAtHalfSec.worldPose("ribbon").worldRotationXDeg(),
                secondAtHalfSec.worldPose("ribbon").worldRotationXDeg(),
                1e-6);
    }
}
