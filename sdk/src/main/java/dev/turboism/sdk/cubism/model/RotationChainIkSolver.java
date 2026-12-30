package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ChainValidationResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ExecutionMode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IkPoseRequest;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.IssueCode;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.PoseSolveResult;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.SolvedNodePose;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.Status;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.ValidationIssue;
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
 * Package-private 1-bone and 2-bone analytical 2D inverse-kinematics (IK) solver for {@link RotationChainPoseSolver}.
 */
final class RotationChainIkSolver {

    private static final double EPSILON = 1.0E-6;

    private RotationChainIkSolver() {}

    record EffectorResolution(Point2 localOffset, ValidationIssue issue) {}

    private record IkSolution(
            List<RotationDeformerForm> solvedForms,
            boolean clamped,
            boolean stretched,
            boolean compressed,
            boolean degenerate,
            Optional<Boolean> resolvedBendPositive) {}

    static EffectorResolution resolveEffector(
            final List<RotationDeformer> chain, final IkPoseRequest request, final Map<DeformerId, Deformer> byId) {
        if (request.effectorLocalOffset().isPresent()) {
            return new EffectorResolution(request.effectorLocalOffset().get(), null);
        }
        final RotationDeformer lastBone = chain.get(chain.size() - 1);
        if (request.effectorDeformerId().isPresent()) {
            final DeformerId effId = request.effectorDeformerId().get();
            final Deformer eff = byId.get(effId);
            if (eff == null) {
                return new EffectorResolution(
                        null,
                        new ValidationIssue(
                                IssueCode.NODE_NOT_FOUND,
                                Optional.of(effId),
                                Optional.of(lastBone.id()),
                                "Effector deformer not found: " + effId.value()));
            }
            final Optional<DeformerId> effParent = RotationChainTopologyValidator.readParentDeformerId(eff);
            if (effParent.isEmpty() || !effParent.get().equals(lastBone.id())) {
                return new EffectorResolution(
                        null,
                        new ValidationIssue(
                                IssueCode.BROKEN_PARENT_LINK,
                                Optional.of(effId),
                                Optional.of(lastBone.id()),
                                "Effector deformer "
                                        + effId.value()
                                        + " must be a direct child of "
                                        + lastBone.id().value()));
            }
            if (eff instanceof RotationDeformer effRotation) {
                final RotationDeformerForm effForm = RotationChainTopologyValidator.readLocalForm(effRotation);
                return new EffectorResolution(new Point2(effForm.originX(), effForm.originY()), null);
            }
            // Non-rotation child effector (e.g. WarpDeformer): transform its local origin through canvas.
            final Point2 canvasOrigin = eff.transformLocalToCanvas(new Point2(0.0f, 0.0f));
            final Point2 localInLast = lastBone.transformCanvasToLocal(canvasOrigin);
            return new EffectorResolution(localInLast, null);
        }
        if (chain.size() == 1) {
            return new EffectorResolution(new Point2(1.0f, 0.0f), null);
        }
        return new EffectorResolution(
                null,
                new ValidationIssue(
                        IssueCode.MISSING_EFFECTOR,
                        Optional.of(lastBone.id()),
                        Optional.empty(),
                        "2-bone IK requires either effectorDeformerId or effectorLocalOffset"));
    }

    static PoseSolveResult executeIkWork(
            final CubismModel model,
            final List<RotationDeformer> chain,
            final Point2 effectorLocalOffset,
            final IkPoseRequest request,
            final Map<DeformerId, Deformer> byId,
            final ChainValidationResult validation) {
        final boolean isOrdinaryKeyform = request.writeTargetKind() == WriteTargetKind.ORDINARY_KEYFORM;
        final boolean isDryRun = request.executionMode() == ExecutionMode.DRY_RUN;
        final boolean useAnalyticalFrames = isOrdinaryKeyform || isDryRun;
        final Map<DeformerId, KeyformBinding> keyformBindings = new LinkedHashMap<>();
        final Map<DeformerId, RotationDeformerForm> simulatedForms = new HashMap<>();

        final List<RotationDeformerForm> initialForms = new ArrayList<>(chain.size());
        for (final RotationDeformer node : chain) {
            if (isOrdinaryKeyform) {
                final RotationAuthoringSnapshot snap = node.authoringSnapshot();
                final RotationAuthoringSnapshot.Cell cell = RotationChainTopologyValidator.findMatchingCell(
                                snap, request.keyformCoordinates())
                        .orElseThrow(() -> new IllegalStateException("Keyform cell disappeared before write"));
                final RotationDeformerForm form = RotationChainTopologyValidator.findFormByGuid(snap, cell.formGuid());
                keyformBindings.put(node.id(), new KeyformBinding(snap, cell, form));
                simulatedForms.put(node.id(), form);
                initialForms.add(form);
            } else {
                initialForms.add(RotationChainTopologyValidator.readLocalForm(node));
            }
        }

        final RotationDeformer root = chain.get(0);
        final RotationDeformerForm rootForm = initialForms.get(0);
        final Frame2D rootParentFrame = RotationChainPoseSolver.computeParentWorldFrame(
                root, rootForm.originX(), rootForm.originY(), byId, isOrdinaryKeyform ? simulatedForms : null);
        final double[] targetInRootParent = RotationChainPoseSolver.transformCanvasToParentLocal(
                root, request.targetCanvas(), byId, isOrdinaryKeyform ? simulatedForms : null);

        final IkSolution solution = chain.size() == 1
                ? solveIkOne(root, rootForm, effectorLocalOffset, targetInRootParent, request)
                : solveIkTwo(
                        root,
                        rootForm,
                        chain.get(1),
                        initialForms.get(1),
                        effectorLocalOffset,
                        targetInRootParent,
                        rootParentFrame.chirality(),
                        request);

        // Apply solved forms in parent-first order (skipped in DRY_RUN).
        if (!isDryRun) {
            for (int i = 0; i < chain.size(); i++) {
                final RotationDeformer node = chain.get(i);
                final RotationDeformerForm solvedForm = solution.solvedForms().get(i);
                if (isOrdinaryKeyform) {
                    simulatedForms.put(node.id(), solvedForm);
                    final KeyformBinding binding = keyformBindings.get(node.id());
                    node.setOrdinaryKeyformForms(
                            binding.snapshot(),
                            List.of(new RotationKeyformForm(
                                    binding.cell().coordinates(), binding.cell().formGuid(), solvedForm)));
                } else {
                    node.replaceForm(solvedForm);
                }
            }
            if (!isOrdinaryKeyform) {
                model.update();
            }
        }

        // Compute post-solve world pivots, angles, and effector canvas residual.
        final List<SolvedNodePose> solvedNodes = new ArrayList<>(chain.size());
        Frame2D runningFrame = rootParentFrame;
        for (int i = 0; i < chain.size(); i++) {
            final RotationDeformer node = chain.get(i);
            final RotationDeformerForm prevForm = initialForms.get(i);
            final RotationDeformerForm solvedForm = solution.solvedForms().get(i);
            final Frame2D nodeWorld = useAnalyticalFrames
                    ? RotationChainPoseSolver.composeChildFrame(runningFrame, node.baseAngle(), solvedForm)
                    : RotationChainPoseSolver.computeNodeWorldFrame(node, byId, null);
            runningFrame = nodeWorld;
            solvedNodes.add(new SolvedNodePose(
                    node.id(),
                    prevForm.angle(),
                    solvedForm.angle(),
                    prevForm.scale(),
                    solvedForm.scale(),
                    solvedForm,
                    new Point2((float) nodeWorld.ox(), (float) nodeWorld.oy()),
                    (float) nodeWorld.worldAngleDegrees()));
        }

        final RotationDeformer lastBone = chain.get(chain.size() - 1);
        final Point2 solvedEffectorCanvas = useAnalyticalFrames
                ? runningFrame.transformPoint(effectorLocalOffset.x(), effectorLocalOffset.y())
                : RotationChainPoseSolver.transformLocalToCanvasOrAnalytical(lastBone, effectorLocalOffset, byId, null);
        final double residualPx = Math.hypot(
                (double) solvedEffectorCanvas.x() - request.targetCanvas().x(),
                (double) solvedEffectorCanvas.y() - request.targetCanvas().y());

        final boolean applied = request.executionMode() != ExecutionMode.DRY_RUN;
        return new PoseSolveResult(
                applied ? Status.APPLIED : Status.SOLVED_DRY_RUN,
                applied,
                validation,
                solvedNodes,
                Optional.of(solvedEffectorCanvas),
                residualPx,
                solution.clamped(),
                solution.stretched(),
                solution.compressed(),
                solution.degenerate(),
                solution.resolvedBendPositive(),
                applied ? "IK chain pose applied" : "IK chain pose solved in dry-run preview");
    }

    /**
     * Analytical 1-bone 2D IK solver (parity with {@code zipzi-2d} {@code ik_one}).
     */
    private static IkSolution solveIkOne(
            final RotationDeformer bone0,
            final RotationDeformerForm form0,
            final Point2 effectorLocal,
            final double[] targetParent,
            final IkPoseRequest request) {
        final double dx = targetParent[0] - form0.originX();
        final double dy = targetParent[1] - form0.originY();
        final double dist = Math.hypot(dx, dy);

        final double sx0 = form0.reflectedX() ? -form0.scale() : form0.scale();
        final double sy0 = form0.reflectedY() ? -form0.scale() : form0.scale();
        final double ex = sx0 * effectorLocal.x();
        final double ey = sy0 * effectorLocal.y();
        final double localLen = Math.hypot(effectorLocal.x(), effectorLocal.y());
        final double reach = Math.hypot(ex, ey);

        if (localLen < EPSILON || dist < EPSILON) {
            return new IkSolution(List.of(form0), false, false, false, true, Optional.empty());
        }

        final double phi0 = Math.atan2(ey, ex);
        final double targetDir = Math.atan2(dy, dx);
        final double solvedThetaDeg = Math.toDegrees(targetDir - phi0);
        final float targetAngle =
                RotationChainPoseSolver.nearestEquivalentAngle(solvedThetaDeg - bone0.baseAngle(), form0.angle());

        float targetScale = form0.scale();
        boolean stretched = false;
        boolean compressed = false;
        boolean clamped = false;
        if (dist > reach + EPSILON) {
            if (request.stretch()) {
                targetScale = (float) (dist / localLen);
                stretched = true;
            } else {
                clamped = true;
            }
        } else if (dist < reach - EPSILON) {
            if (request.compress()) {
                targetScale = (float) Math.max(EPSILON, dist / localLen);
                compressed = true;
            } else {
                clamped = true;
            }
        }

        final float mix = request.mix();
        final float finalAngle = form0.angle() + (targetAngle - form0.angle()) * mix;
        final float finalScale = form0.scale() + (targetScale - form0.scale()) * mix;
        final RotationDeformerForm solved0 = new RotationDeformerForm(
                finalAngle,
                form0.originX(),
                form0.originY(),
                Math.max((float) EPSILON, finalScale),
                form0.reflectedX(),
                form0.reflectedY());

        return new IkSolution(List.of(solved0), clamped, stretched, compressed, false, Optional.empty());
    }

    /**
     * Analytical 2-bone 2D IK solver (parity with {@code zipzi-2d} {@code ik_two}).
     */
    private static IkSolution solveIkTwo(
            final RotationDeformer bone0,
            final RotationDeformerForm form0,
            final RotationDeformer bone1,
            final RotationDeformerForm form1,
            final Point2 effectorLocal,
            final double[] targetParent,
            final double rootParentChirality,
            final IkPoseRequest request) {
        final double dx = targetParent[0] - form0.originX();
        final double dy = targetParent[1] - form0.originY();
        final double dist = Math.hypot(dx, dy);

        final double sx0 = form0.reflectedX() ? -form0.scale() : form0.scale();
        final double sy0 = form0.reflectedY() ? -form0.scale() : form0.scale();
        final double sx1 = form1.reflectedX() ? -form1.scale() : form1.scale();
        final double sy1 = form1.reflectedY() ? -form1.scale() : form1.scale();
        final double sigma0 = (sx0 * sy0) < 0.0 ? -1.0 : 1.0;

        // Bone 1 vector (from bone0 pivot to bone1 pivot) in bone0's parent space before bone0 rotation.
        final double b1x = sx0 * form1.originX();
        final double b1y = sy0 * form1.originY();
        final double l1 = Math.hypot(b1x, b1y);
        final double phi1 = Math.atan2(b1y, b1x);

        // Bone 2 vector (from bone1 pivot to effector) in bone0's parent space before rotations.
        final double e2x = sx0 * sx1 * effectorLocal.x();
        final double e2y = sy0 * sy1 * effectorLocal.y();
        final double l2 = Math.hypot(e2x, e2y);
        final double phi2 = Math.atan2(e2y, e2x);

        // Auto-infer bendPositive from current pose if not explicitly provided.
        final boolean bendPositive;
        if (request.bendPositive().isPresent()) {
            bendPositive = request.bendPositive().get();
        } else {
            final double curTheta0 = Math.toRadians(bone0.baseAngle() + form0.angle());
            final double curTheta1 = Math.toRadians(bone1.baseAngle() + form1.angle());
            final double curGamma1 = curTheta0 + phi1;
            final double curGamma2 = curTheta0 + sigma0 * curTheta1 + phi2;
            final double cross = Math.sin(curGamma2 - curGamma1) * rootParentChirality;
            bendPositive = cross >= -EPSILON;
        }

        // Degenerate zero-length bone or coincident root-target protection.
        if (l1 < EPSILON || l2 < EPSILON) {
            return new IkSolution(List.of(form0, form1), false, false, false, true, Optional.of(bendPositive));
        }
        if (dist < EPSILON) {
            final double deltaFold = Math.PI;
            final double theta1FoldDeg = Math.toDegrees(sigma0 * (deltaFold - (phi2 - phi1)));
            final float foldedAngle1 =
                    RotationChainPoseSolver.nearestEquivalentAngle(theta1FoldDeg - bone1.baseAngle(), form1.angle());
            final float blendedAngle1 = form1.angle() + (foldedAngle1 - form1.angle()) * request.mix();
            final RotationDeformerForm solved1 = new RotationDeformerForm(
                    blendedAngle1,
                    form1.originX(),
                    form1.originY(),
                    form1.scale(),
                    form1.reflectedX(),
                    form1.reflectedY());
            return new IkSolution(List.of(form0, solved1), false, false, false, true, Optional.of(bendPositive));
        }

        final double maxReach = l1 + l2;
        final double minReach = Math.abs(l1 - l2);
        final double effectiveBendDir = (bendPositive ? 1.0 : -1.0) * rootParentChirality;

        double solveDist = dist;
        boolean clamped = false;
        boolean stretched = false;
        boolean compressed = false;
        float targetScale0 = form0.scale();
        float targetScale1 = form1.scale();

        // Apply softness damping near full extension when not stretching past maxReach.
        if (request.softness() > 0.0f && !(request.stretch() && dist > maxReach)) {
            final double softStart = Math.max(0.0, maxReach - request.softness());
            if (solveDist > softStart) {
                final double excess = solveDist - softStart;
                solveDist = softStart + request.softness() * (1.0 - Math.exp(-excess / request.softness()));
            }
        }

        if (dist > maxReach + EPSILON && request.stretch()) {
            final double scaleFactor = dist / maxReach;
            // Scaling bone0 uniformly scales both L1 and child bone1's L2 by scaleFactor.
            targetScale0 = (float) (form0.scale() * scaleFactor);
            solveDist = maxReach;
            stretched = true;
        } else if (dist < minReach - EPSILON && request.compress() && minReach > EPSILON) {
            final double scaleFactor = Math.max(EPSILON, dist / minReach);
            // Scaling bone0 uniformly scales both L1 and child bone1's L2 by scaleFactor.
            targetScale0 = (float) (form0.scale() * scaleFactor);
            solveDist = minReach;
            compressed = true;
        } else if (solveDist > maxReach) {
            solveDist = maxReach;
            clamped = true;
        } else if (solveDist < minReach) {
            solveDist = minReach;
            clamped = true;
        }

        // Law of cosines for shoulder angle alpha and elbow bend angle delta.
        final double cosAlpha = clampUnit((solveDist * solveDist + l1 * l1 - l2 * l2) / (2.0 * solveDist * l1));
        final double cosDelta = clampUnit((solveDist * solveDist - l1 * l1 - l2 * l2) / (2.0 * l1 * l2));
        final double alpha = Math.acos(cosAlpha);
        final double delta = effectiveBendDir * Math.acos(cosDelta);

        final double targetRay = Math.atan2(dy, dx);
        final double gamma1 = targetRay - effectiveBendDir * alpha;
        final double theta0Deg = Math.toDegrees(gamma1 - phi1);
        final double theta1Deg = Math.toDegrees(sigma0 * (delta - (phi2 - phi1)));

        final float targetAngle0 =
                RotationChainPoseSolver.nearestEquivalentAngle(theta0Deg - bone0.baseAngle(), form0.angle());
        final float targetAngle1 =
                RotationChainPoseSolver.nearestEquivalentAngle(theta1Deg - bone1.baseAngle(), form1.angle());

        final float mix = request.mix();
        final float finalAngle0 = form0.angle() + (targetAngle0 - form0.angle()) * mix;
        final float finalAngle1 = form1.angle() + (targetAngle1 - form1.angle()) * mix;
        final float finalScale0 = Math.max((float) EPSILON, form0.scale() + (targetScale0 - form0.scale()) * mix);
        final float finalScale1 = Math.max((float) EPSILON, form1.scale() + (targetScale1 - form1.scale()) * mix);

        final RotationDeformerForm solved0 = new RotationDeformerForm(
                finalAngle0, form0.originX(), form0.originY(), finalScale0, form0.reflectedX(), form0.reflectedY());
        final RotationDeformerForm solved1 = new RotationDeformerForm(
                finalAngle1, form1.originX(), form1.originY(), finalScale1, form1.reflectedX(), form1.reflectedY());

        return new IkSolution(
                List.of(solved0, solved1), clamped, stretched, compressed, false, Optional.of(bendPositive));
    }

    private static double clampUnit(final double value) {
        return Math.max(-1.0, Math.min(1.0, value));
    }
}
