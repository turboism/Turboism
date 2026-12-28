package dev.turboism.plugin.virtualbonedeformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.virtualbonedeformer.model.BoneDefinition;
import dev.turboism.plugin.virtualbonedeformer.model.BoneInheritMode;
import dev.turboism.plugin.virtualbonedeformer.model.BoneTransform;
import dev.turboism.plugin.virtualbonedeformer.model.VirtualBoneRig;
import dev.turboism.plugin.virtualbonedeformer.model.WorldTransform;
import dev.turboism.plugin.virtualbonedeformer.solver.ForwardKinematicsSolver;
import dev.turboism.plugin.virtualbonedeformer.solver.RigPoseState;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class BoneHierarchyAndFkTest {

    private static final double EPS = 1e-4;

    @Test
    void topologicalOrderIsParentFirstEvenWhenInputReversed() {
        final BoneDefinition child = new BoneDefinition(
                "child",
                "Child",
                Optional.of("root"),
                50.0,
                new BoneTransform(100.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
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

        final VirtualBoneRig rig = new VirtualBoneRig(
                "rig1",
                "model1",
                "Arm",
                Optional.empty(),
                List.of(child, root),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        final List<BoneDefinition> ordered = rig.topologicalBones();
        assertEquals(
                List.of("root", "child"),
                ordered.stream().map(BoneDefinition::boneId).toList());
    }

    @Test
    void cycleInBoneHierarchyIsRejected() {
        final BoneDefinition a = new BoneDefinition(
                "a",
                "A",
                Optional.of("b"),
                40.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition b = new BoneDefinition(
                "b",
                "B",
                Optional.of("a"),
                40.0,
                BoneTransform.IDENTITY,
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());

        assertThrows(
                IllegalArgumentException.class,
                () -> new VirtualBoneRig(
                        "rigCycle",
                        "m",
                        "Cycle",
                        Optional.empty(),
                        List.of(a, b),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        true));
    }

    @Test
    void fkPropagatesParentRotationAndTranslationToChild() {
        final BoneDefinition root = new BoneDefinition(
                "root",
                "Root",
                Optional.empty(),
                100.0,
                new BoneTransform(10.0, 20.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                new BoneTransform(0.0, 0.0, 90.0, 1.0, 1.0, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition child = new BoneDefinition(
                "child",
                "Child",
                Optional.of("root"),
                50.0,
                new BoneTransform(100.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rigFk",
                "m",
                "FK",
                Optional.empty(),
                List.of(root, child),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        final RigPoseState state = ForwardKinematicsSolver.solve(rig, Map.of());
        final WorldTransform childWorld = state.worldPose("child");
        // Root at (10, 20) rotated +90 deg -> local +X (100, 0) maps to (10, 120).
        assertEquals(10.0, childWorld.worldX(), EPS);
        assertEquals(120.0, childWorld.worldY(), EPS);
        assertEquals(90.0, childWorld.worldRotationXDeg(), EPS);
    }

    @Test
    void spineInheritModesRespectOnlyTranslationAndNoScale() {
        final BoneDefinition root = new BoneDefinition(
                "root",
                "Root",
                Optional.empty(),
                100.0,
                BoneTransform.IDENTITY,
                new BoneTransform(0.0, 0.0, 45.0, 2.0, 2.0, 0.0, 0.0),
                BoneInheritMode.NORMAL,
                true,
                false,
                List.of());
        final BoneDefinition onlyTrans = new BoneDefinition(
                "onlyTrans",
                "OnlyTrans",
                Optional.of("root"),
                50.0,
                new BoneTransform(10.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.ONLY_TRANSLATION,
                true,
                false,
                List.of());
        final BoneDefinition noScale = new BoneDefinition(
                "noScale",
                "NoScale",
                Optional.of("root"),
                50.0,
                new BoneTransform(10.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0),
                BoneTransform.IDENTITY,
                BoneInheritMode.NO_SCALE,
                true,
                false,
                List.of());
        final VirtualBoneRig rig = new VirtualBoneRig(
                "rigInherit",
                "m",
                "Inherit",
                Optional.empty(),
                List.of(root, onlyTrans, noScale),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                true);

        final RigPoseState state = ForwardKinematicsSolver.solve(rig, Map.of());
        final WorldTransform otWorld = state.worldPose("onlyTrans");
        assertEquals(0.0, otWorld.worldRotationXDeg(), EPS);
        assertEquals(1.0, otWorld.worldScaleX(), EPS);
        assertTrue(otWorld.worldX() > 0.0 && otWorld.worldY() > 0.0);

        final WorldTransform nsWorld = state.worldPose("noScale");
        assertEquals(45.0, nsWorld.worldRotationXDeg(), EPS);
        assertEquals(1.0, nsWorld.worldScaleX(), EPS);
        assertEquals(1.0, nsWorld.worldScaleY(), EPS);
    }
}
