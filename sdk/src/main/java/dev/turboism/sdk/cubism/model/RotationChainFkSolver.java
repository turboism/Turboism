package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ChainValidationResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkNodeTarget;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.FkPoseRequest;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.SolvedNodePose;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.WriteTargetKind;
import dev.turboism.sdk.cubism.model.RotationChainPoseSolver.Frame2D;
import dev.turboism.sdk.cubism.model.RotationChainTopologyValidator.KeyformBinding;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Package-private parent-first forward-kinematics (FK) solver for {@link RotationChainPoseSolver}.
 */
final class RotationChainFkSolver {

    private RotationChainFkSolver() {}

    static PoseSolveResult executeFkWork(
            final CubismModel model,
            final List<RotationDeformer> chain,
            final Map<DeformerId, FkNodeTarget> targetsById,
            final FkPoseRequest request,
            final Map<DeformerId, Deformer> byId,
            final ChainValidationResult validation) {
        final List<SolvedNodePose> solvedNodes = new ArrayList<>(chain.size());
        final boolean isOrdinaryKeyform = request.writeTargetKind() == WriteTargetKind.ORDINARY_KEYFORM;
        final boolean isDryRun = request.executionMode() == ExecutionMode.DRY_RUN;
        final boolean useAnalyticalFrames = isOrdinaryKeyform || isDryRun;
        final Map<DeformerId, RotationDeformerForm> simulatedForms = new HashMap<>();

        // Pre-load stored authoring snapshots if writing to ordinary keyforms.
        final Map<DeformerId, KeyformBinding> keyformBindings = new LinkedHashMap<>();
        if (isOrdinaryKeyform) {
            for (final RotationDeformer node : chain) {
                final RotationAuthoringSnapshot snap = node.authoringSnapshot();
                final RotationAuthoringSnapshot.Cell cell = RotationChainTopologyValidator.findMatchingCell(
                                snap, request.keyformCoordinates())
                        .orElseThrow(() -> new IllegalStateException("Keyform cell disappeared before write"));
                final RotationDeformerForm form = RotationChainTopologyValidator.findFormByGuid(snap, cell.formGuid());
                keyformBindings.put(node.id(), new KeyformBinding(snap, cell, form));
                simulatedForms.put(node.id(), form);
            }
        }

        // Parent-first traversal: solve and apply (when not dry-run) each node before evaluating child world frames.
        Frame2D runningFrame = null;
        for (int i = 0; i < chain.size(); i++) {
            final RotationDeformer node = chain.get(i);
            final RotationDeformerForm currentForm = isOrdinaryKeyform
                    ? keyformBindings.get(node.id()).form()
                    : RotationChainTopologyValidator.readLocalForm(node);
            final float baseAngle = node.baseAngle();
            final Frame2D parentFrame = useAnalyticalFrames && i > 0
                    ? runningFrame
                    : RotationChainPoseSolver.computeParentWorldFrame(
                            node,
                            currentForm.originX(),
                            currentForm.originY(),
                            byId,
                            isOrdinaryKeyform && i > 0 ? simulatedForms : null);

            final FkNodeTarget target = targetsById.get(node.id());
            final float solvedAngle;
            if (target == null) {
                solvedAngle = currentForm.angle();
            } else {
                solvedAngle = switch (target.space()) {
                    case LOCAL -> target.angleDegrees();
                    case PARENT ->
                        RotationChainPoseSolver.nearestEquivalentAngle(
                                target.angleDegrees() - baseAngle, currentForm.angle());
                    case WORLD ->
                        solveWorldAngleToLocalFormAngle(target.angleDegrees(), baseAngle, currentForm, parentFrame);
                };
            }

            final RotationDeformerForm solvedForm = new RotationDeformerForm(
                    solvedAngle,
                    currentForm.originX(),
                    currentForm.originY(),
                    currentForm.scale(),
                    currentForm.reflectedX(),
                    currentForm.reflectedY());

            if (isOrdinaryKeyform) {
                simulatedForms.put(node.id(), solvedForm);
            }
            if (!isDryRun) {
                if (isOrdinaryKeyform) {
                    final KeyformBinding binding = keyformBindings.get(node.id());
                    node.setOrdinaryKeyformForms(
                            binding.snapshot(),
                            List.of(new RotationKeyformForm(
                                    binding.cell().coordinates(), binding.cell().formGuid(), solvedForm)));
                } else {
                    node.replaceForm(solvedForm);
                    model.update();
                }
            }

            final Frame2D nodeWorld = useAnalyticalFrames
                    ? RotationChainPoseSolver.composeChildFrame(parentFrame, baseAngle, solvedForm)
                    : RotationChainPoseSolver.computeNodeWorldFrame(node, byId, null);
            runningFrame = nodeWorld;

            solvedNodes.add(new SolvedNodePose(
                    node.id(),
                    currentForm.angle(),
                    solvedAngle,
                    currentForm.scale(),
                    solvedForm.scale(),
                    solvedForm,
                    new Point2((float) nodeWorld.ox(), (float) nodeWorld.oy()),
                    (float) nodeWorld.worldAngleDegrees()));
        }

        final boolean applied = request.executionMode() != ExecutionMode.DRY_RUN;
        return new PoseSolveResult(
                applied ? Status.APPLIED : Status.SOLVED_DRY_RUN,
                applied,
                validation,
                solvedNodes,
                Optional.empty(),
                0.0,
                false,
                false,
                false,
                false,
                Optional.empty(),
                applied ? "FK chain pose applied" : "FK chain pose solved in dry-run preview");
    }

    private static float solveWorldAngleToLocalFormAngle(
            final float targetWorldAngleDeg,
            final float baseAngle,
            final RotationDeformerForm currentForm,
            final Frame2D parentFrame) {
        final double targetRad = Math.toRadians(targetWorldAngleDeg);
        final double wx = Math.cos(targetRad);
        final double wy = Math.sin(targetRad);
        final double[] localDir = parentFrame.inverseVector(wx, wy);
        double thetaDeg = Math.toDegrees(Math.atan2(localDir[1], localDir[0]));
        if (currentForm.reflectedX()) {
            thetaDeg -= 180.0;
        }
        return RotationChainPoseSolver.nearestEquivalentAngle(thetaDeg - baseAngle, currentForm.angle());
    }
}
