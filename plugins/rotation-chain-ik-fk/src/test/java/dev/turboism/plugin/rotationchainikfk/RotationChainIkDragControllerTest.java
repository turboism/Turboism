package dev.turboism.plugin.rotationchainikfk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.FakeRotation;
import dev.turboism.plugin.rotationchainikfk.RotationChainTestFixtures.RigHarness;
import dev.turboism.plugin.rotationchainikfk.chain.DiscoveredChainState;
import dev.turboism.plugin.rotationchainikfk.chain.RotationChainDiscovery;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.DragOutcome;
import dev.turboism.plugin.rotationchainikfk.overlay.IkCanvasDragController.OutcomeKind;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlayScene;
import dev.turboism.plugin.rotationchainikfk.overlay.IkOverlaySceneBuilder;
import dev.turboism.plugin.rotationchainikfk.storage.RotationChainPreferences;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ParameterCoordinate;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import java.util.List;
import org.junit.jupiter.api.Test;

final class RotationChainIkDragControllerTest {

    @Test
    void twoBoneDragUsesDryRunZeroUndoOnMoveAndSingleUndoOnRelease() {
        final RigHarness rig = new RigHarness();
        final FakeRotation upper = rig.addRotation("upper", null, 10f, 0f, 0f, 1f, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false);
        final FakeRotation hand = rig.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false);

        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(lower.id), WriteTargetKind.CURRENT_POSE);
        assertTrue(state.canDragIk());
        assertEquals(List.of(upper.id, lower.id), state.ikChainIds());

        final IkCanvasDragController controller = new IkCanvasDragController();
        final IkOverlayScene initialScene = IkOverlaySceneBuilder.build(rig.model, state);
        controller.updateScene(initialScene);
        assertTrue(initialScene.ikHandle().isPresent());

        final Point2 handlePos = initialScene.ikHandle().get().canvasPosition();
        final float origUpperAngle = upper.form.angle();
        final float origLowerAngle = lower.form.angle();

        final DragOutcome start = controller.onPointerPress(handlePos, state);
        assertEquals(OutcomeKind.DRAG_STARTED, start.kind());
        assertTrue(start.consumed());
        assertTrue(controller.isDragging());

        // Multiple pointer moves must execute DRY_RUN with ZERO Undo stack pollution.
        final RotationChainPreferences prefs = RotationChainPreferences.defaults();
        final DragOutcome move1 =
                controller.onPointerMove(new Point2(130f, 70f), rig.model, rig.poseService, state, prefs, List.of());
        final DragOutcome move2 =
                controller.onPointerMove(new Point2(120f, 60f), rig.model, rig.poseService, state, prefs, List.of());

        assertEquals(OutcomeKind.PREVIEWED, move1.kind());
        assertEquals(OutcomeKind.PREVIEWED, move2.kind());
        assertEquals(Status.SOLVED_DRY_RUN, move2.solveResult().orElseThrow().status());
        assertEquals(0, rig.tx.undoStack.size(), "DRY_RUN preview must not pollute Undo stack");
        assertEquals(0, rig.tx.dryRunCount.get(), "DRY_RUN preview must not invoke transactions.executeDryRun");
        assertEquals(0, rig.replaceFormCount.get(), "DRY_RUN preview must not mutate host deformers");
        assertEquals(0, rig.modelUpdateCount.get(), "DRY_RUN preview must not call model.update()");
        assertEquals(origUpperAngle, upper.form.angle(), 1e-4f, "DRY_RUN must leave upper angle untouched");
        assertEquals(origLowerAngle, lower.form.angle(), 1e-4f, "DRY_RUN must leave lower angle untouched");

        // Pointer release must commit in a SINGLE Undo transaction.
        final Point2 finalTarget = new Point2(120f, 60f);
        final DragOutcome release =
                controller.onPointerRelease(finalTarget, rig.model, rig.poseService, state, prefs, List.of());
        assertEquals(OutcomeKind.COMMITTED, release.kind());
        assertFalse(controller.isDragging());
        assertEquals(Status.APPLIED, release.solveResult().orElseThrow().status());
        assertTrue(release.solveResult().orElseThrow().effectorResidualPx() <= 0.05);
        assertEquals(1, rig.tx.undoStack.size(), "Pointer release must create exactly one Undo entry");
        final Point2 committedHand = rig.localToCanvas(hand, new Point2(0f, 0f));
        assertEquals(finalTarget.x(), committedHand.x(), 0.1f);
        assertEquals(finalTarget.y(), committedHand.y(), 0.1f);
    }

    @Test
    void cancelDragRestoresSceneLosslesslyWithZeroUndoEntries() {
        final RigHarness rig = new RigHarness();
        final FakeRotation bone = rig.addRotation("bone", null, 0f, 0f, 0f, 1f, false);
        rig.addRotation("tip", "bone", 0f, 100f, 0f, 1f, false);

        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(bone.id), WriteTargetKind.CURRENT_POSE);
        final IkCanvasDragController controller = new IkCanvasDragController();
        final IkOverlayScene resting = IkOverlaySceneBuilder.build(rig.model, state);
        controller.updateScene(resting);

        controller.onPointerPress(resting.ikHandle().orElseThrow().canvasPosition(), state);
        controller.onPointerMove(
                new Point2(0f, 100f),
                rig.model,
                rig.poseService,
                state,
                RotationChainPreferences.defaults(),
                List.of());

        final DragOutcome cancelled = controller.onCancelDrag(rig.model, state);
        assertEquals(OutcomeKind.CANCELLED, cancelled.kind());
        assertTrue(cancelled.consumed());
        assertFalse(controller.isDragging());
        assertEquals(0, rig.tx.undoStack.size());
        assertEquals(0, rig.tx.dryRunCount.get());
        assertEquals(0, rig.replaceFormCount.get());
        assertEquals(0, rig.modelUpdateCount.get());
        assertEquals(0f, bone.form.angle(), 1e-4f);
    }

    @Test
    void ordinaryKeyformDragCommitsDirectlyToStoredKeyformInSingleUndo() {
        final RigHarness rig = new RigHarness();
        rig.addParameter("ParamAngleX", 30.0f);
        final FakeRotation bone = rig.addRotation("bone", null, 0f, 0f, 0f, 1f, false);
        final FakeRotation tip = rig.addRotation("tip", "bone", 0f, 100f, 0f, 1f, false);
        bone.configureOrdinaryKeyform("ParamAngleX", 30.0f, "form_key_30", false);
        tip.configureOrdinaryKeyform("ParamAngleX", 30.0f, "form_tip_30", false);

        final RotationChainPreferences prefs =
                RotationChainPreferences.defaults().withWriteTargetKind(WriteTargetKind.ORDINARY_KEYFORM);
        final List<ParameterCoordinate> coords = RotationChainDiscovery.currentParameterCoordinates(rig.model);
        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(bone.id), WriteTargetKind.ORDINARY_KEYFORM);
        assertTrue(state.canDragIk());

        final IkCanvasDragController controller = new IkCanvasDragController();
        final IkOverlayScene scene = IkOverlaySceneBuilder.build(rig.model, state);
        controller.updateScene(scene);

        controller.onPointerPress(scene.ikHandle().orElseThrow().canvasPosition(), state);
        final DragOutcome commit =
                controller.onPointerRelease(new Point2(0f, 180f), rig.model, rig.poseService, state, prefs, coords);
        assertEquals(OutcomeKind.COMMITTED, commit.kind());
        assertEquals(Status.APPLIED, commit.solveResult().orElseThrow().status());
        assertEquals(1, rig.tx.undoStack.size());
        assertEquals(90.0f, bone.ordinaryFormsByGuid.get("form_key_30").angle(), 0.1f);
    }

    @Test
    void ikParametersBendStretchCompressSoftnessMixPropagateToSolver() {
        final RigHarness rig = new RigHarness();
        final FakeRotation bone = rig.addRotation("bone", null, 0f, 0f, 0f, 1f, false);
        rig.addRotation("tip", "bone", 0f, 100f, 0f, 1f, false);

        final DiscoveredChainState state = RotationChainDiscovery.discover(
                rig.model, rig.poseService, List.of(bone.id), WriteTargetKind.CURRENT_POSE);
        final IkCanvasDragController controller = new IkCanvasDragController();
        final IkOverlayScene scene = IkOverlaySceneBuilder.build(rig.model, state);
        controller.updateScene(scene);

        final RotationChainPreferences stretchAndMix = RotationChainPreferences.defaults()
                .withBendPositive(false)
                .withSoftness(5.0f)
                .withStretch(true)
                .withCompress(true)
                .withMix(0.5f);

        controller.onPointerPress(scene.ikHandle().orElseThrow().canvasPosition(), state);
        final DragOutcome outcome = controller.onPointerRelease(
                new Point2(0f, 220f), rig.model, rig.poseService, state, stretchAndMix, List.of());
        assertEquals(Status.APPLIED, outcome.solveResult().orElseThrow().status());
        assertTrue(outcome.solveResult().orElseThrow().stretched());
        // With mix=0.5 between 0 deg and 90 deg, solved angle is ~45 deg.
        assertEquals(45.0f, bone.form.angle(), 1.0f);
    }
}
