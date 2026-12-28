package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.FakeRotation;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.PluginTestEnvironment;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.RigHarness;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.compat.VirtualBoneCompatPolicy;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.DragOutcome;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.OutcomeKind;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.ui.PanelView;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class VirtualBoneCompatibilityTest {

    @Test
    void selectingVirtualBoneDeformerYieldsCanvasOverlayPointerEventsAndShowsPanelNotice() {
        final RigHarness rig = new RigHarness();
        final String virtualBoneId = VirtualBoneCompatPolicy.BONE_DEFORMER_ID_PREFIX + "arm_01";
        rig.addWarp(virtualBoneId, null, false, p -> p);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        env.selectionQuery.selected = List.of(new DeformerId(virtualBoneId));
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));

        assertEquals(
                DiscoveredChainState.Mode.YIELDED_TO_VIRTUAL_BONE,
                plugin.currentChainState().mode());
        assertEquals(
                Optional.of(new DeformerId(virtualBoneId)),
                plugin.currentChainState().yieldedBoneDeformerId());

        final IkOverlayScene scene = plugin.currentOverlayScene();
        assertTrue(scene.suppressed(), "Canvas IK overlay must be suppressed for turboism_bone_deformer_*");
        assertFalse(scene.isVisible());

        // Pointer events must be yielded immediately without consuming.
        final DragOutcome press = plugin.handleCanvasPointerPress(new Point2(0f, 0f));
        assertEquals(OutcomeKind.YIELDED, press.kind());
        assertFalse(press.consumed());

        // Panel view must contain the explicit yield notice.
        final String rendered = flattenText(plugin.currentPanelView());
        assertTrue(
                rendered.contains("Yielded to Virtual Bone Deformer") && rendered.contains(virtualBoneId),
                "Expected yield banner in panel, got: " + rendered);
    }

    @Test
    void nativeRotationChainNestedUnderVirtualBoneSolvesAccuratelyInWorldSpace() {
        final RigHarness rig = new RigHarness();
        final String virtualBoneId = VirtualBoneCompatPolicy.BONE_DEFORMER_ID_PREFIX + "torso_01";
        // Outer virtual bone translates by (+200, +100) and rotates by +30 degrees.
        final double outerRad = Math.toRadians(30.0);
        final double c = Math.cos(outerRad);
        final double s = Math.sin(outerRad);
        rig.addWarp(
                virtualBoneId,
                null,
                false,
                p -> new Point2((float) (200.0 + c * p.x() - s * p.y()), (float) (100.0 + s * p.x() + c * p.y())));

        final FakeRotation upper = rig.addRotation("upper_arm", virtualBoneId, 10f, 0f, 0f, 1f, false);
        final FakeRotation lower = rig.addRotation("lower_arm", "upper_arm", 20f, 100f, 0f, 1f, false);
        final FakeRotation hand = rig.addRotation("hand", "lower_arm", 0f, 80f, 0f, 1f, false);

        final PluginTestEnvironment env = new PluginTestEnvironment(rig);
        final RotationChainIkFkPlugin plugin = new RotationChainIkFkPlugin();
        plugin.init(env.context);
        plugin.enable();

        env.selectionQuery.selected = List.of(lower.id);
        plugin.onSelectionChanged(new SelectionChangedEvent(SelectionSummary.empty(), SelectionSummary.empty()));

        final DiscoveredChainState state = plugin.currentChainState();
        assertEquals(DiscoveredChainState.Mode.ACTIVE_CHAIN, state.mode());
        assertTrue(state.canDragIk());
        assertEquals(Optional.of(new DeformerId(virtualBoneId)), state.virtualBoneAncestorId());
        assertEquals(List.of(upper.id, lower.id), state.ikChainIds());

        final IkOverlayScene scene = plugin.currentOverlayScene();
        assertFalse(scene.suppressed());
        assertTrue(scene.isVisible());
        assertEquals(Optional.of(new DeformerId(virtualBoneId)), scene.virtualBoneAncestorId());

        // Drag end-effector in canvas/world space to a reachable point relative to the transformed root (200, 100).
        final Point2 handleStart = scene.ikHandle().orElseThrow().canvasPosition();
        final Point2 targetWorld = new Point2(200f + 110f, 100f + 70f);
        assertEquals(
                OutcomeKind.DRAG_STARTED,
                plugin.handleCanvasPointerPress(handleStart).kind());
        final DragOutcome preview = plugin.handleCanvasPointerMove(targetWorld);
        assertEquals(OutcomeKind.PREVIEWED, preview.kind());
        assertEquals(0, rig.tx.undoStack.size());

        final DragOutcome commit = plugin.handleCanvasPointerRelease(targetWorld);
        assertEquals(OutcomeKind.COMMITTED, commit.kind());
        assertEquals(Status.APPLIED, commit.solveResult().orElseThrow().status());
        assertEquals(1, rig.tx.undoStack.size());
        assertTrue(
                commit.solveResult().orElseThrow().effectorResidualPx() <= 0.1,
                "Expected world-space sub-pixel residual under virtual bone ancestor, got: "
                        + commit.solveResult().orElseThrow().effectorResidualPx());

        final Point2 solvedHandCanvas = rig.localToCanvas(hand, new Point2(0f, 0f));
        assertEquals(targetWorld.x(), solvedHandCanvas.x(), 0.2f);
        assertEquals(targetWorld.y(), solvedHandCanvas.y(), 0.2f);

        final String rendered = flattenText(plugin.currentPanelView());
        assertTrue(
                rendered.contains("Nested under Virtual Bone Deformer") && rendered.contains(virtualBoneId),
                "Expected nested virtual bone badge in panel, got: " + rendered);
    }

    private static String flattenText(final PanelView view) {
        final StringBuilder sb = new StringBuilder();
        collectText(view, sb);
        return sb.toString();
    }

    private static void collectText(final PanelView view, final StringBuilder sb) {
        if (view instanceof PanelView.Text t) {
            sb.append(t.value()).append('\n');
        } else if (view instanceof PanelView.Column c) {
            c.children().forEach(child -> collectText(child, sb));
        } else if (view instanceof PanelView.Row r) {
            r.children().forEach(child -> collectText(child, sb));
        } else if (view instanceof PanelView.Scroll s) {
            collectText(s.child(), sb);
        } else if (view instanceof PanelView.CollapsibleSection cs) {
            sb.append(cs.title()).append('\n');
            cs.children().forEach(child -> collectText(child, sb));
        }
    }
}
