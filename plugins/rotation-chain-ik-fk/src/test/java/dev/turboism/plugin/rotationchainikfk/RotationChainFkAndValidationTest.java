package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.FakeRotation;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.RigHarness;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.chain.RotationChainDiscovery;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.CoordinateSpace;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkNodeTarget;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkPoseRequest;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IssueCode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import java.util.List;
import org.junit.jupiter.api.Test;

final class RotationChainFkAndValidationTest {

    @Test
    void multiSegmentFkChainSupportsWorldParentAndLocalSpaces() {
        final RigHarness rig = new RigHarness();
        final FakeRotation root = rig.addRotation("seg_0", null, 15f, 0f, 0f, 1f, false);
        final FakeRotation mid = rig.addRotation("seg_1", "seg_0", 10f, 60f, 0f, 1f, false);
        final FakeRotation tip = rig.addRotation("seg_2", "seg_1", 5f, 50f, 0f, 1f, false);
        final FakeRotation leaf = rig.addRotation("seg_3", "seg_2", 0f, 40f, 0f, 1f, false);

        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(mid.id), WriteTargetKind.CURRENT_POSE);
        assertEquals(DiscoveredChainState.Mode.ACTIVE_CHAIN, state.mode());
        assertEquals(4, state.fkNodes().size(), "Should discover full 4-segment parent-first FK chain");
        assertTrue(state.canPoseFk());

        final List<dev.turboism.sdk.cubism.id.DeformerId> chainIds = List.of(root.id, mid.id, tip.id, leaf.id);

        // WORLD space: set seg_0=30, seg_1=60, seg_2=90, seg_3=90 -> local angles 30, 30, 30, 0.
        final PoseSolveResult worldResult = rig.poseService.solveFk(new FkPoseRequest(
                chainIds,
                List.of(
                        new FkNodeTarget(root.id, CoordinateSpace.WORLD, 30f),
                        new FkNodeTarget(mid.id, CoordinateSpace.WORLD, 60f),
                        new FkNodeTarget(tip.id, CoordinateSpace.WORLD, 90f),
                        new FkNodeTarget(leaf.id, CoordinateSpace.WORLD, 90f)),
                ExecutionMode.COMMIT,
                WriteTargetKind.CURRENT_POSE,
                List.of(),
                "FK WORLD"));
        assertEquals(Status.APPLIED, worldResult.status(), worldResult.detail());
        assertEquals(30f, root.form.angle(), 0.05f);
        assertEquals(30f, mid.form.angle(), 0.05f);
        assertEquals(30f, tip.form.angle(), 0.05f);
        assertEquals(0f, leaf.form.angle(), 0.05f);

        // PARENT space with baseAngle offset.
        mid.baseAngle = 10f;
        final PoseSolveResult parentResult = rig.poseService.solveFk(new FkPoseRequest(
                chainIds,
                List.of(new FkNodeTarget(mid.id, CoordinateSpace.PARENT, 25f)),
                ExecutionMode.COMMIT,
                WriteTargetKind.CURRENT_POSE,
                List.of(),
                "FK PARENT"));
        assertEquals(Status.APPLIED, parentResult.status(), parentResult.detail());
        assertEquals(15f, mid.form.angle(), 0.05f);

        // LOCAL space sets form angle directly.
        final PoseSolveResult localResult = rig.poseService.solveFk(new FkPoseRequest(
                chainIds,
                List.of(new FkNodeTarget(tip.id, CoordinateSpace.LOCAL, -22.5f)),
                ExecutionMode.COMMIT,
                WriteTargetKind.CURRENT_POSE,
                List.of(),
                "FK LOCAL"));
        assertEquals(Status.APPLIED, localResult.status(), localResult.detail());
        assertEquals(-22.5f, tip.form.angle(), 0.05f);
    }

    @Test
    void lockedNodeAndLockedAncestorFailClosedWithStructuredDiagnostics() {
        final RigHarness rig = new RigHarness();
        final FakeRotation root = rig.addRotation("root", null, 0f, 0f, 0f, 1f, true);
        final FakeRotation child = rig.addRotation("child", "root", 0f, 80f, 0f, 1f, false);

        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(child.id), WriteTargetKind.CURRENT_POSE);
        assertFalse(state.canDragIk());
        assertFalse(state.canPoseFk());
        assertTrue(state.allIssues().stream()
                .anyMatch(i -> i.code() == IssueCode.NODE_LOCKED || i.code() == IssueCode.ANCESTOR_LOCKED));
        assertEquals(0, rig.tx.undoStack.size());
    }

    @Test
    void parentCycleFailsClosedWithParentCycleIssue() {
        final RigHarness rig = new RigHarness();
        final FakeRotation a = rig.addRotation("cycle_a", "cycle_b", 0f, 0f, 0f, 1f, false);
        final FakeRotation b = rig.addRotation("cycle_b", "cycle_a", 0f, 50f, 0f, 1f, false);

        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(a.id), WriteTargetKind.CURRENT_POSE);
        assertFalse(state.canDragIk());
        assertFalse(state.canPoseFk());
        assertTrue(
                state.allIssues().stream().anyMatch(i -> i.code() == IssueCode.PARENT_CYCLE),
                "Expected PARENT_CYCLE issue, got: " + state.allIssues());
        assertTrue(b.id != null);
    }

    @Test
    void defaultKeyformLockedBlocksDragAndReportsDiagnostic() {
        final RigHarness rig = new RigHarness();
        rig.modelDefaultKeyformLocked = true;
        final FakeRotation bone = rig.addRotation("bone", null, 0f, 0f, 0f, 1f, false);
        bone.currentKeyformIsDefault = true;
        bone.defaultKeyformLocked = true;

        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(bone.id), WriteTargetKind.CURRENT_POSE);
        assertFalse(state.canDragIk());
        assertTrue(state.allIssues().stream().anyMatch(i -> i.code() == IssueCode.DEFAULT_KEYFORM_LOCKED));
    }
}
