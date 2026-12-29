package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.RotationChainPoseService.*;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.jupiter.api.Test;

final class RotationChainPoseSolverTest {

    private static final double EPS_PX = 0.01;
    private static final double EPS_DEG = 0.01;

    // ---- 1-Bone IK ----------------------------------------------------------

    @Test
    void oneBoneIkReachesTargetWithSubPixelResidualAndPreservesOtherFields() {
        final RigFixture rig = new RigFixture();
        final FakeRotation bone0 = rig.addRotation("rot_0", null, 0f, 100f, 50f, 1.0f, false, false, false);
        final FakeRotation tip = rig.addRotation("rot_tip", "rot_0", 0f, 80f, 0f, 1.0f, false, false, false);

        final Point2 target = new Point2(
                100f + 80f * (float) Math.cos(Math.toRadians(60)), 50f + 80f * (float) Math.sin(Math.toRadians(60)));
        final PoseSolveResult result = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(bone0.id),
                        target,
                        Optional.of(tip.id),
                        Optional.empty(),
                        Optional.empty(),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "1-bone IK"));

        assertEquals(Status.APPLIED, result.status(), result.detail());
        assertTrue(result.applied());
        assertTrue(result.effectorResidualPx() <= EPS_PX, "residual=" + result.effectorResidualPx());
        assertEquals(60.0, bone0.form.angle(), EPS_DEG);
        assertEquals(100f, bone0.form.origin().x(), 1e-5f);
        assertEquals(50f, bone0.form.origin().y(), 1e-5f);
        assertEquals(1.0f, bone0.form.scale(), 1e-5f);
        assertFalse(bone0.form.reflectedX());
        assertFalse(bone0.form.reflectedY());
        assertEquals(1, rig.tx.undoStack.size());
    }

    @Test
    void oneBoneIkWithStretchScalesBoneToReachTarget() {
        final RigFixture rig = new RigFixture();
        final FakeRotation bone0 = rig.addRotation("rot_0", null, 0f, 0f, 0f, 1.0f, false, false, false);
        final FakeRotation tip = rig.addRotation("rot_tip", "rot_0", 0f, 100f, 0f, 1.0f, false, false, false);

        final Point2 target = new Point2(0f, 150f);
        final PoseSolveResult result = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(bone0.id),
                        target,
                        Optional.of(tip.id),
                        Optional.empty(),
                        Optional.empty(),
                        0.0f,
                        true,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "1-bone stretch"));

        assertEquals(Status.APPLIED, result.status(), result.detail());
        assertTrue(result.stretched());
        assertTrue(result.effectorResidualPx() <= EPS_PX, "residual=" + result.effectorResidualPx());
        assertEquals(90.0, bone0.form.angle(), EPS_DEG);
        assertEquals(1.5, bone0.form.scale(), 1e-4);
    }

    // ---- 2-Bone IK ----------------------------------------------------------

    @Test
    void twoBoneIkSupportsExplicitPositiveAndNegativeBendDirections() {
        final RigFixture rigPos = new RigFixture();
        final FakeRotation u1 = rigPos.addRotation("upper", null, 10f, 0f, 0f, 1f, false, false, false);
        final FakeRotation l1 = rigPos.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false, false, false);
        final FakeRotation e1 = rigPos.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final Point2 target = new Point2(120f, 60f);
        final PoseSolveResult posResult = rigPos.service()
                .solveIk(new IkPoseRequest(
                        List.of(u1.id, l1.id),
                        target,
                        Optional.of(e1.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "2-bone pos"));

        assertEquals(Status.APPLIED, posResult.status(), posResult.detail());
        assertEquals(Optional.of(true), posResult.resolvedBendPositive());
        assertTrue(posResult.effectorResidualPx() <= EPS_PX, "pos residual=" + posResult.effectorResidualPx());
        final Point2 elbowPos = rigPos.localToCanvas(l1, new Point2(0f, 0f));

        final RigFixture rigNeg = new RigFixture();
        final FakeRotation u2 = rigNeg.addRotation("upper", null, 10f, 0f, 0f, 1f, false, false, false);
        final FakeRotation l2 = rigNeg.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false, false, false);
        final FakeRotation e2 = rigNeg.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult negResult = rigNeg.service()
                .solveIk(new IkPoseRequest(
                        List.of(u2.id, l2.id),
                        target,
                        Optional.of(e2.id),
                        Optional.empty(),
                        Optional.of(false),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "2-bone neg"));

        assertEquals(Status.APPLIED, negResult.status(), negResult.detail());
        assertEquals(Optional.of(false), negResult.resolvedBendPositive());
        assertTrue(negResult.effectorResidualPx() <= EPS_PX, "neg residual=" + negResult.effectorResidualPx());
        final Point2 elbowNeg = rigNeg.localToCanvas(l2, new Point2(0f, 0f));

        final double crossPos = target.x() * elbowPos.y() - target.y() * elbowPos.x();
        final double crossNeg = target.x() * elbowNeg.y() - target.y() * elbowNeg.x();
        assertTrue(crossPos * crossNeg < 0, "Expected opposite elbow sides: " + elbowPos + " vs " + elbowNeg);
    }

    @Test
    void twoBoneIkAutoInfersBendDirectionWithoutFlipping() {
        final RigFixture rig = new RigFixture();
        final FakeRotation upper = rig.addRotation("upper", null, 30f, 0f, 0f, 1f, false, false, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", -45f, 100f, 0f, 1f, false, false, false);
        final FakeRotation hand = rig.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult result = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        new Point2(130f, 20f),
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.empty(),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "2-bone auto"));

        assertEquals(Status.APPLIED, result.status(), result.detail());
        assertEquals(Optional.of(false), result.resolvedBendPositive());
        assertTrue(result.effectorResidualPx() <= EPS_PX, "residual=" + result.effectorResidualPx());
    }

    @Test
    void twoBoneIkSupportsSoftnessStretchCompressMixAndClamping() {
        // Stretch beyond L1+L2 = 180 -> target at (240, 0)
        final RigFixture stretchRig = new RigFixture();
        final FakeRotation su = stretchRig.addRotation("u", null, 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation sl = stretchRig.addRotation("l", "u", 10f, 100f, 0f, 1f, false, false, false);
        final FakeRotation sh = stretchRig.addRotation("h", "l", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult stretchRes = stretchRig
                .service()
                .solveIk(new IkPoseRequest(
                        List.of(su.id, sl.id),
                        new Point2(240f, 0f),
                        Optional.of(sh.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        true,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "stretch"));
        assertEquals(Status.APPLIED, stretchRes.status(), stretchRes.detail());
        assertTrue(stretchRes.stretched());
        assertTrue(stretchRes.effectorResidualPx() <= EPS_PX, "stretch residual=" + stretchRes.effectorResidualPx());
        assertEquals(240.0 / 180.0, su.form.scale(), 1e-3);
        assertEquals(1.0, sl.form.scale(), 1e-4);

        // Compress inside |L1-L2| = 20 -> target at (10, 0)
        final RigFixture compressRig = new RigFixture();
        final FakeRotation cu = compressRig.addRotation("u", null, 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation cl = compressRig.addRotation("l", "u", 10f, 100f, 0f, 1f, false, false, false);
        final FakeRotation ch = compressRig.addRotation("h", "l", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult compressRes = compressRig
                .service()
                .solveIk(new IkPoseRequest(
                        List.of(cu.id, cl.id),
                        new Point2(10f, 0f),
                        Optional.of(ch.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        true,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "compress"));
        assertEquals(Status.APPLIED, compressRes.status(), compressRes.detail());
        assertTrue(compressRes.compressed());
        assertTrue(compressRes.effectorResidualPx() <= EPS_PX, "compress residual=" + compressRes.effectorResidualPx());

        // Clamped (unreachable without stretch)
        final RigFixture clampRig = new RigFixture();
        final FakeRotation ku = clampRig.addRotation("u", null, 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation kl = clampRig.addRotation("l", "u", 30f, 100f, 0f, 1f, false, false, false);
        final FakeRotation kh = clampRig.addRotation("h", "l", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult clampRes = clampRig.service()
                .solveIk(new IkPoseRequest(
                        List.of(ku.id, kl.id),
                        new Point2(300f, 0f),
                        Optional.of(kh.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "clamp"));
        assertEquals(Status.APPLIED, clampRes.status());
        assertTrue(clampRes.clamped());
        assertEquals(180.0, clampRes.solvedEffectorCanvas().orElseThrow().x(), EPS_PX);
        assertEquals(0.0, clampRes.solvedEffectorCanvas().orElseThrow().y(), EPS_PX);

        // Softness damping keeps effector slightly shy of full reach
        final RigFixture softRig = new RigFixture();
        final FakeRotation fu = softRig.addRotation("u", null, 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation fl = softRig.addRotation("l", "u", 20f, 100f, 0f, 1f, false, false, false);
        final FakeRotation fh = softRig.addRotation("h", "l", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult softRes = softRig.service()
                .solveIk(new IkPoseRequest(
                        List.of(fu.id, fl.id),
                        new Point2(179f, 0f),
                        Optional.of(fh.id),
                        Optional.empty(),
                        Optional.of(true),
                        20.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "soft"));
        assertEquals(Status.APPLIED, softRes.status());
        assertTrue(softRes.solvedEffectorCanvas().orElseThrow().x() < 179.0);

        // Mix = 0.0 preserves initial angles
        final RigFixture mixRig = new RigFixture();
        final FakeRotation mu = mixRig.addRotation("u", null, 15f, 0f, 0f, 1f, false, false, false);
        final FakeRotation ml = mixRig.addRotation("l", "u", 25f, 100f, 0f, 1f, false, false, false);
        final FakeRotation mh = mixRig.addRotation("h", "l", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult mixRes = mixRig.service()
                .solveIk(new IkPoseRequest(
                        List.of(mu.id, ml.id),
                        new Point2(120f, 60f),
                        Optional.of(mh.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        0.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "mix"));
        assertEquals(Status.APPLIED, mixRes.status());
        assertEquals(15.0, mu.form.angle(), EPS_DEG);
        assertEquals(25.0, ml.form.angle(), EPS_DEG);
    }

    @Test
    void twoBoneIkHandlesReflectedXAndNonlinearOuterWarpParent() {
        final RigFixture rig = new RigFixture();
        rig.addWarp(
                "outer_warp",
                null,
                false,
                p -> new Point2(p.x() * 1.2f + 0.0004f * p.y() * p.y(), p.y() * 0.9f + 0.0003f * p.x() * p.x()));
        final FakeRotation upper = rig.addRotation("upper", "outer_warp", 10f, 20f, 10f, 1f, true, false, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", 25f, 90f, 0f, 1f, false, false, false);
        final FakeRotation hand = rig.addRotation("hand", "lower", 0f, 70f, 0f, 1f, false, false, false);

        final Point2 shoulderCanvas = rig.localToCanvas(upper, new Point2(0f, 0f));
        final Point2 target = new Point2(shoulderCanvas.x() - 95f, shoulderCanvas.y() + 65f);

        final PoseSolveResult result = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        target,
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "warp+reflected"));

        assertEquals(Status.APPLIED, result.status(), result.detail());
        assertTrue(
                result.effectorResidualPx() <= EPS_PX,
                "nonlinear warp+reflection residual=" + result.effectorResidualPx());
    }

    @Test
    void twoBoneIkHandlesDegenerateZeroLengthBoneGracefully() {
        final RigFixture rig = new RigFixture();
        final FakeRotation upper = rig.addRotation("upper", null, 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation hand = rig.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final PoseSolveResult result = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        new Point2(50f, 50f),
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.DRY_RUN,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "degenerate"));

        assertEquals(Status.SOLVED_DRY_RUN, result.status());
        assertTrue(result.degenerate());
        assertFalse(Double.isNaN(result.effectorResidualPx()));
    }

    // ---- Parent-First FK ----------------------------------------------------

    @Test
    void fkChainSolvesFourNodeHairChainAcrossWorldParentAndLocalSpaces() {
        final RigFixture rig = new RigFixture();
        rig.addWarp("head_warp", null, false, p -> new Point2(p.x() * 1.1f + 10f, p.y() * 0.95f - 5f));
        final FakeRotation h0 = rig.addRotation("hair_0", "head_warp", 5f, 0f, 0f, 1f, false, false, false);
        final FakeRotation h1 = rig.addRotation("hair_1", "hair_0", 10f, 50f, 0f, 1f, true, false, false);
        final FakeRotation h2 = rig.addRotation("hair_2", "hair_1", -5f, 40f, 0f, 1f, false, false, false);
        final FakeRotation h3 = rig.addRotation("hair_3", "hair_2", 0f, 30f, 0f, 1f, false, false, false);

        final PoseSolveResult result = rig.service()
                .solveFk(new FkPoseRequest(
                        List.of(h0.id, h1.id, h2.id, h3.id),
                        List.of(
                                new FkNodeTarget(h0.id, CoordinateSpace.WORLD, 35.0f),
                                new FkNodeTarget(h1.id, CoordinateSpace.WORLD, -20.0f),
                                new FkNodeTarget(h2.id, CoordinateSpace.PARENT, 15.0f),
                                new FkNodeTarget(h3.id, CoordinateSpace.LOCAL, 10.0f)),
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "4-node hair FK"));

        assertEquals(Status.APPLIED, result.status(), result.detail());
        assertTrue(result.applied());
        assertEquals(4, result.nodes().size());
        assertEquals(35.0, normalizeAngle(result.nodes().get(0).worldAngleDegrees()), EPS_DEG);
        assertEquals(-20.0, normalizeAngle(result.nodes().get(1).worldAngleDegrees()), EPS_DEG);
        assertEquals(15.0, normalizeAngle(h2.form.angle()), EPS_DEG);
        assertEquals(10.0, normalizeAngle(h3.form.angle()), EPS_DEG);
    }

    // ---- Validation & Safety ------------------------------------------------

    @Test
    void validationRejectsInvalidTopologiesCyclesLocksAndDefaultKeyformLock() {
        final RigFixture rig = new RigFixture();
        final FakeWarp warp = rig.addWarp("w0", null, false, p -> p);
        final FakeRotation r0 = rig.addRotation("r0", null, 0f, 0f, 0f, 1f, false, false, false);
        rig.addRotation("r1", "r0", 0f, 50f, 0f, 1f, false, false, false);
        final FakeRotation detached = rig.addRotation("r_detached", null, 0f, 50f, 0f, 1f, false, false, false);

        assertIssue(rig.service().validateChain(List.of()), IssueCode.EMPTY_CHAIN);
        assertIssue(rig.service().validateChain(List.of(r0.id, r0.id)), IssueCode.DUPLICATE_NODE);
        assertIssue(rig.service().validateChain(List.of(new DeformerId("missing"))), IssueCode.NODE_NOT_FOUND);
        assertIssue(rig.service().validateChain(List.of(warp.id)), IssueCode.NOT_ROTATION_DEFORMER);
        assertIssue(rig.service().validateChain(List.of(r0.id, detached.id)), IssueCode.BROKEN_PARENT_LINK);

        final RigFixture cycleRig = new RigFixture();
        final FakeRotation c0 = cycleRig.addRotation("c0", "c1", 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation c1 = cycleRig.addRotation("c1", "c0", 0f, 50f, 0f, 1f, false, false, false);
        assertIssue(cycleRig.service().validateChain(List.of(c0.id, c1.id)), IssueCode.PARENT_CYCLE);

        final RigFixture lockRig = new RigFixture();
        final FakeWarp lockedRoot = lockRig.addWarp("locked_root", null, true, p -> p);
        final FakeRotation child =
                lockRig.addRotation("child", lockedRoot.id.value(), 0f, 0f, 0f, 1f, false, false, false);
        final FakeRotation lockedChild =
                lockRig.addRotation("locked_child", "child", 0f, 50f, 0f, 1f, false, false, true);
        final ChainValidationResult lockVal = lockRig.service().validateChain(List.of(child.id, lockedChild.id));
        assertFalse(lockVal.valid());
        assertTrue(lockVal.issues().stream().anyMatch(i -> i.code() == IssueCode.ANCESTOR_LOCKED));
        assertTrue(lockVal.issues().stream().anyMatch(i -> i.code() == IssueCode.NODE_LOCKED));

        final RigFixture defLockRig = new RigFixture();
        final FakeRotation dl = defLockRig.addRotation("dl", null, 0f, 0f, 0f, 1f, false, false, false);
        dl.defaultKeyformLocked = true;
        final PoseSolveResult dlRes = defLockRig
                .service()
                .solveFk(new FkPoseRequest(
                        List.of(dl.id),
                        List.of(new FkNodeTarget(dl.id, CoordinateSpace.LOCAL, 25.0f)),
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "default-locked"));
        assertEquals(Status.VALIDATION_FAILED, dlRes.status());
        assertTrue(dlRes.validation().issues().stream().anyMatch(i -> i.code() == IssueCode.DEFAULT_KEYFORM_LOCKED));
    }

    // ---- Dry-Run Zero-Undo & Single-Undo Commit & Ordinary Keyform ----------

    @Test
    void dryRunLeavesHistoryAndModelUntouchedWhileCommitProducesSingleUndoRestoringAllNodes() {
        final RigFixture rig = new RigFixture();
        final FakeRotation upper = rig.addRotation("upper", null, 12f, 0f, 0f, 1f, false, false, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", 22f, 100f, 0f, 1f, false, false, false);
        final FakeRotation hand = rig.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final Point2 target = new Point2(110f, 70f);
        final PoseSolveResult dry = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        target,
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.DRY_RUN,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "dry-run"));

        assertEquals(Status.SOLVED_DRY_RUN, dry.status());
        assertFalse(dry.applied());
        assertTrue(dry.effectorResidualPx() <= EPS_PX);
        assertEquals(0, rig.tx.dryRunCount);
        assertEquals(0, rig.tx.undoStack.size());
        assertEquals(0, rig.replaceFormCount);
        assertEquals(0, rig.setOrdinaryKeyformCount);
        assertEquals(0, rig.modelUpdateCount);
        assertEquals(0, rig.deformersAllCount);
        assertEquals(12f, upper.form.angle(), 1e-6f);
        assertEquals(22f, lower.form.angle(), 1e-6f);

        final PoseSolveResult commit = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        target,
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.COMMIT,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "commit"));

        assertEquals(Status.APPLIED, commit.status());
        assertTrue(commit.applied());
        assertEquals(1, rig.tx.undoStack.size());
        assertNotEquals(12f, upper.form.angle());
        assertNotEquals(22f, lower.form.angle());

        rig.tx.undoLast();
        assertEquals(0, rig.tx.undoStack.size());
        assertEquals(12f, upper.form.angle(), 1e-6f);
        assertEquals(22f, lower.form.angle(), 1e-6f);
    }

    @Test
    void ordinaryKeyformWriteUpdatesMatchingCellAndPreservesOtherCells() {
        final RigFixture rig = new RigFixture();
        final FakeRotation bone = rig.addRotation("bone", null, 0f, 0f, 0f, 1f, false, false, false);
        bone.installOrdinaryKeyforms("param-guid-1", "ParamArm", List.of(-1f, 0f, 1f));

        final PoseSolveResult result = rig.service()
                .solveFk(new FkPoseRequest(
                        List.of(bone.id),
                        List.of(new FkNodeTarget(bone.id, CoordinateSpace.LOCAL, 42.5f)),
                        ExecutionMode.COMMIT,
                        WriteTargetKind.ORDINARY_KEYFORM,
                        List.of(new ParameterCoordinate("param-guid-1", 1.0f)),
                        "ordinary-keyform"));

        assertEquals(Status.APPLIED, result.status(), result.detail());
        assertTrue(result.applied());
        assertEquals(0f, bone.ordinarySnapshot.forms().get(0).value().angle(), 1e-5f);
        assertEquals(0f, bone.ordinarySnapshot.forms().get(1).value().angle(), 1e-5f);
        assertEquals(42.5f, bone.ordinarySnapshot.forms().get(2).value().angle(), 1e-3f);
    }

    @Test
    void dryRunIkAndFkSkipHostMutationsUpdatesAndTransactionsAcrossWriteTargets() {
        final RigFixture rig = new RigFixture();
        final FakeRotation upper = rig.addRotation("upper", null, 15f, 10f, -5f, 1.0f, false, false, false);
        final FakeRotation lower = rig.addRotation("lower", "upper", 25f, 90f, 0f, 1.0f, false, false, false);
        final FakeRotation hand = rig.addRotation("hand", "lower", 0f, 70f, 0f, 1.0f, false, false, false);
        upper.installOrdinaryKeyforms("param-guid-1", "ParamArm", List.of(-1f, 0f, 1f));
        lower.installOrdinaryKeyforms("param-guid-1", "ParamArm", List.of(-1f, 0f, 1f));
        final List<ParameterCoordinate> coords = List.of(new ParameterCoordinate("param-guid-1", 1.0f));

        // IK DRY_RUN in CURRENT_POSE
        final PoseSolveResult ikCurrent = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        new Point2(120f, 55f),
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.DRY_RUN,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "ik-dry-current"));
        assertEquals(Status.SOLVED_DRY_RUN, ikCurrent.status(), ikCurrent.detail());
        assertFalse(ikCurrent.applied());
        assertTrue(ikCurrent.effectorResidualPx() <= EPS_PX);

        // IK DRY_RUN in ORDINARY_KEYFORM
        final PoseSolveResult ikOrdinary = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        new Point2(120f, 55f),
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.DRY_RUN,
                        WriteTargetKind.ORDINARY_KEYFORM,
                        coords,
                        "ik-dry-ordinary"));
        assertEquals(Status.SOLVED_DRY_RUN, ikOrdinary.status(), ikOrdinary.detail());
        assertFalse(ikOrdinary.applied());
        assertTrue(ikOrdinary.effectorResidualPx() <= EPS_PX);

        // FK DRY_RUN in CURRENT_POSE
        final PoseSolveResult fkCurrent = rig.service()
                .solveFk(new FkPoseRequest(
                        List.of(upper.id, lower.id),
                        List.of(
                                new FkNodeTarget(upper.id, CoordinateSpace.WORLD, 40f),
                                new FkNodeTarget(lower.id, CoordinateSpace.WORLD, 75f)),
                        ExecutionMode.DRY_RUN,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "fk-dry-current"));
        assertEquals(Status.SOLVED_DRY_RUN, fkCurrent.status(), fkCurrent.detail());
        assertFalse(fkCurrent.applied());
        assertEquals(40.0, normalizeAngle(fkCurrent.nodes().get(0).worldAngleDegrees()), EPS_DEG);
        assertEquals(75.0, normalizeAngle(fkCurrent.nodes().get(1).worldAngleDegrees()), EPS_DEG);

        // FK DRY_RUN in ORDINARY_KEYFORM
        final PoseSolveResult fkOrdinary = rig.service()
                .solveFk(new FkPoseRequest(
                        List.of(upper.id, lower.id),
                        List.of(
                                new FkNodeTarget(upper.id, CoordinateSpace.WORLD, 40f),
                                new FkNodeTarget(lower.id, CoordinateSpace.WORLD, 75f)),
                        ExecutionMode.DRY_RUN,
                        WriteTargetKind.ORDINARY_KEYFORM,
                        coords,
                        "fk-dry-ordinary"));
        assertEquals(Status.SOLVED_DRY_RUN, fkOrdinary.status(), fkOrdinary.detail());
        assertFalse(fkOrdinary.applied());
        assertEquals(40.0, normalizeAngle(fkOrdinary.nodes().get(0).worldAngleDegrees()), EPS_DEG);
        assertEquals(75.0, normalizeAngle(fkOrdinary.nodes().get(1).worldAngleDegrees()), EPS_DEG);

        // Zero host writes, zero updates, zero transaction dry-runs, zero full-model enumerations.
        assertEquals(0, rig.tx.dryRunCount);
        assertEquals(0, rig.tx.undoStack.size());
        assertEquals(0, rig.replaceFormCount);
        assertEquals(0, rig.setOrdinaryKeyformCount);
        assertEquals(0, rig.modelUpdateCount);
        assertEquals(0, rig.deformersAllCount);
        assertEquals(15f, upper.form.angle(), 1e-6f);
        assertEquals(25f, lower.form.angle(), 1e-6f);
        assertEquals(15f, upper.ordinarySnapshot.forms().get(2).value().angle(), 1e-6f);
        assertEquals(25f, lower.ordinarySnapshot.forms().get(2).value().angle(), 1e-6f);

        // Read-only preconditions still fail closed in DRY_RUN.
        upper.defaultKeyformLocked = true;
        final PoseSolveResult lockedDry = rig.service()
                .solveIk(new IkPoseRequest(
                        List.of(upper.id, lower.id),
                        new Point2(120f, 55f),
                        Optional.of(hand.id),
                        Optional.empty(),
                        Optional.of(true),
                        0.0f,
                        false,
                        false,
                        1.0f,
                        ExecutionMode.DRY_RUN,
                        WriteTargetKind.CURRENT_POSE,
                        List.of(),
                        "ik-dry-locked"));
        assertEquals(Status.VALIDATION_FAILED, lockedDry.status());
        assertTrue(
                lockedDry.validation().issues().stream().anyMatch(i -> i.code() == IssueCode.DEFAULT_KEYFORM_LOCKED));
        assertEquals(0, rig.tx.dryRunCount);
        assertEquals(0, rig.deformersAllCount);
    }

    @Test
    void dryRunMatchesCommitHostReadbackAcrossScaleReflectionBaseAngleAndMultiLevelAncestors() {
        final double tol = 1e-3;

        // 1-bone chain with multi-level rotated/scaled/reflected ancestors and non-zero baseAngle.
        final boolean[][] reflectionCombos = {
            {false, false},
            {true, false},
            {false, true},
            {true, true}
        };
        for (final boolean[] refl : reflectionCombos) {
            final RigFixture rig = new RigFixture();
            final FakeRotation grand = rig.addRotation("grand", null, 22f, 35f, -15f, 1.25f, false, false, false);
            grand.baseAngle = 8f;
            final FakeRotation parent = rig.addRotation("parent", "grand", -18f, 40f, 12f, 0.85f, true, false, false);
            parent.baseAngle = -12f;
            final FakeRotation bone0 =
                    rig.addRotation("bone0", "parent", 15f, 20f, -8f, 1.15f, refl[0], refl[1], false);
            bone0.baseAngle = 14f;
            final FakeRotation tip = rig.addRotation("tip", "bone0", 0f, 75f, 10f, 1.0f, false, false, false);

            final Point2 shoulderCanvas = rig.localToCanvas(bone0, new Point2(0f, 0f));
            final Point2 target = new Point2(shoulderCanvas.x() + 50f, shoulderCanvas.y() - 45f);

            final PoseSolveResult dry = rig.service()
                    .solveIk(new IkPoseRequest(
                            List.of(bone0.id),
                            target,
                            Optional.of(tip.id),
                            Optional.empty(),
                            Optional.empty(),
                            0.0f,
                            true,
                            false,
                            1.0f,
                            ExecutionMode.DRY_RUN,
                            WriteTargetKind.CURRENT_POSE,
                            List.of(),
                            "1-bone-dry"));
            final PoseSolveResult commit = rig.service()
                    .solveIk(new IkPoseRequest(
                            List.of(bone0.id),
                            target,
                            Optional.of(tip.id),
                            Optional.empty(),
                            Optional.empty(),
                            0.0f,
                            true,
                            false,
                            1.0f,
                            ExecutionMode.COMMIT,
                            WriteTargetKind.CURRENT_POSE,
                            List.of(),
                            "1-bone-commit"));

            assertPoseParity(dry, commit, tol);
        }

        // 2-bone chain with multi-level rotated/scaled/reflected ancestors, baseAngles, and reflections.
        for (final boolean[] refl : reflectionCombos) {
            final RigFixture rig = new RigFixture();
            final FakeRotation rootAnc = rig.addRotation("anc0", null, -25f, 50f, 30f, 1.1f, false, true, false);
            rootAnc.baseAngle = 5f;
            final FakeRotation midAnc = rig.addRotation("anc1", "anc0", 33f, -20f, 18f, 0.9f, true, false, false);
            midAnc.baseAngle = 11f;
            final FakeRotation upper = rig.addRotation("upper", "anc1", 12f, 15f, 5f, 1.2f, refl[0], refl[1], false);
            upper.baseAngle = -7f;
            final FakeRotation lower =
                    rig.addRotation("lower", "upper", 20f, 85f, -6f, 0.95f, !refl[0], refl[1], false);
            lower.baseAngle = 9f;
            final FakeRotation hand = rig.addRotation("hand", "lower", 0f, 65f, 8f, 1.0f, false, false, false);

            final Point2 shoulderCanvas = rig.localToCanvas(upper, new Point2(0f, 0f));
            final Point2 target = new Point2(shoulderCanvas.x() + 75f, shoulderCanvas.y() + 55f);

            final PoseSolveResult dry = rig.service()
                    .solveIk(new IkPoseRequest(
                            List.of(upper.id, lower.id),
                            target,
                            Optional.of(hand.id),
                            Optional.empty(),
                            Optional.of(true),
                            0.0f,
                            false,
                            false,
                            1.0f,
                            ExecutionMode.DRY_RUN,
                            WriteTargetKind.CURRENT_POSE,
                            List.of(),
                            "2-bone-dry"));
            final PoseSolveResult commit = rig.service()
                    .solveIk(new IkPoseRequest(
                            List.of(upper.id, lower.id),
                            target,
                            Optional.of(hand.id),
                            Optional.empty(),
                            Optional.of(true),
                            0.0f,
                            false,
                            false,
                            1.0f,
                            ExecutionMode.COMMIT,
                            WriteTargetKind.CURRENT_POSE,
                            List.of(),
                            "2-bone-commit"));

            assertPoseParity(dry, commit, tol);
        }
    }

    @Test
    void dryRunOnLargeModelWithFiveHundredPlusDeformersNeverEnumeratesAllDeformers() {
        final RigFixture rig = new RigFixture();
        for (int i = 0; i < 520; i++) {
            rig.addRotation("bg_def_" + i, null, i % 45, i * 2.0f, -i * 1.5f, 1.0f, false, false, false);
        }
        final FakeRotation parent = rig.addRotation("torso", null, 5f, 10f, 20f, 1.0f, false, false, false);
        final FakeRotation upper =
                rig.addRotation("arm_upper", parent.id.value(), 15f, 0f, 0f, 1.0f, false, false, false);
        final FakeRotation lower =
                rig.addRotation("arm_lower", upper.id.value(), 25f, 100f, 0f, 1.0f, false, false, false);
        final FakeRotation hand = rig.addRotation("arm_hand", lower.id.value(), 0f, 80f, 0f, 1.0f, false, false, false);

        final RotationChainPoseService service = rig.service();
        for (int frame = 0; frame < 120; frame++) {
            final double angle = Math.toRadians(frame * 3.0);
            final Point2 target =
                    new Point2((float) (110.0 + 40.0 * Math.cos(angle)), (float) (50.0 + 40.0 * Math.sin(angle)));
            final PoseSolveResult res = service.solveIk(new IkPoseRequest(
                    List.of(upper.id, lower.id),
                    target,
                    Optional.of(hand.id),
                    Optional.empty(),
                    Optional.of(true),
                    0.0f,
                    false,
                    false,
                    1.0f,
                    ExecutionMode.DRY_RUN,
                    WriteTargetKind.CURRENT_POSE,
                    List.of(),
                    "drag-frame-" + frame));
            assertEquals(Status.SOLVED_DRY_RUN, res.status(), res.detail());
            assertFalse(res.applied());
            assertTrue(res.effectorResidualPx() <= EPS_PX, "frame=" + frame + " residual=" + res.effectorResidualPx());
        }

        assertEquals(0, rig.deformersAllCount, "DRY_RUN must never enumerate model.deformers().all()");
        assertEquals(0, rig.modelUpdateCount, "DRY_RUN must never call model.update()");
        assertEquals(0, rig.replaceFormCount, "DRY_RUN must never call replaceForm()");
        assertEquals(0, rig.tx.dryRunCount, "DRY_RUN must never call transactions.executeDryRun()");
        assertEquals(0, rig.tx.undoStack.size());
    }

    private static void assertPoseParity(
            final PoseSolveResult dry, final PoseSolveResult commit, final double tolerance) {
        assertEquals(Status.SOLVED_DRY_RUN, dry.status(), dry.detail());
        assertEquals(Status.APPLIED, commit.status(), commit.detail());
        assertEquals(commit.nodes().size(), dry.nodes().size());
        for (int i = 0; i < commit.nodes().size(); i++) {
            final SolvedNodePose d = dry.nodes().get(i);
            final SolvedNodePose c = commit.nodes().get(i);
            assertEquals(c.deformerId(), d.deformerId());
            assertEquals(c.solvedAngleDegrees(), d.solvedAngleDegrees(), tolerance, "angle node " + i);
            assertEquals(c.solvedScale(), d.solvedScale(), tolerance, "scale node " + i);
            assertEquals(c.worldPivot().x(), d.worldPivot().x(), tolerance, "pivot.x node " + i);
            assertEquals(c.worldPivot().y(), d.worldPivot().y(), tolerance, "pivot.y node " + i);
            final double angleDiff = Math.abs(normalizeAngle(c.worldAngleDegrees() - d.worldAngleDegrees()));
            assertTrue(angleDiff <= tolerance, "worldAngle diff=" + angleDiff + " for node " + i);
        }
        final Point2 dryEff = dry.solvedEffectorCanvas().orElseThrow();
        final Point2 commitEff = commit.solvedEffectorCanvas().orElseThrow();
        assertEquals(commitEff.x(), dryEff.x(), tolerance, "effector.x");
        assertEquals(commitEff.y(), dryEff.y(), tolerance, "effector.y");
        assertEquals(commit.effectorResidualPx(), dry.effectorResidualPx(), tolerance, "residual");
    }

    // ---- Helpers & In-Memory Rig Fixture ------------------------------------

    private static void assertIssue(final ChainValidationResult validation, final IssueCode expected) {
        assertFalse(validation.valid(), "Expected invalid validation with " + expected);
        assertTrue(
                validation.issues().stream().anyMatch(i -> i.code() == expected),
                "Expected issue " + expected + " in " + validation.issues());
    }

    private static double normalizeAngle(final double deg) {
        double a = deg % 360.0;
        if (a <= -180.0) a += 360.0;
        if (a > 180.0) a -= 360.0;
        return a;
    }

    @FunctionalInterface
    interface PointTransform {
        Point2 apply(Point2 local);
    }

    static final class RigFixture {
        final Map<DeformerId, FakeNode> nodes = new LinkedHashMap<>();
        final FakeTxService tx = new FakeTxService(this);
        final CubismModel model;
        int deformersAllCount;
        int modelUpdateCount;
        int replaceFormCount;
        int setOrdinaryKeyformCount;

        RigFixture() {
            this.model = createModelProxy();
        }

        RotationChainPoseService service() {
            return RotationChainPoseService.forModel(model, tx);
        }

        FakeRotation addRotation(
                final String id,
                final String parentId,
                final float angle,
                final float ox,
                final float oy,
                final float scale,
                final boolean rx,
                final boolean ry,
                final boolean locked) {
            final FakeRotation r = new FakeRotation(
                    this,
                    new DeformerId(id),
                    parentId == null ? null : new DeformerId(parentId),
                    new RotationDeformerForm(angle, ox, oy, scale, rx, ry),
                    locked);
            nodes.put(r.id, r);
            return r;
        }

        FakeWarp addWarp(final String id, final String parentId, final boolean locked, final PointTransform warp) {
            final FakeWarp w = new FakeWarp(
                    this, new DeformerId(id), parentId == null ? null : new DeformerId(parentId), locked, warp);
            nodes.put(w.id, w);
            return w;
        }

        Point2 localToCanvas(final FakeNode node, final Point2 p) {
            Point2 cur = p;
            FakeNode curNode = node;
            final Set<DeformerId> seen = new HashSet<>();
            while (curNode != null && seen.add(curNode.id)) {
                cur = curNode.applySelf(cur);
                curNode = curNode.parentId == null ? null : nodes.get(curNode.parentId);
            }
            return cur;
        }

        Point2 canvasToLocal(final FakeNode node, final Point2 canvas) {
            double lx = canvas.x();
            double ly = canvas.y();
            for (int iter = 0; iter < 12; iter++) {
                final Point2 cur = localToCanvas(node, new Point2((float) lx, (float) ly));
                final double rx = canvas.x() - cur.x();
                final double ry = canvas.y() - cur.y();
                if (Math.hypot(rx, ry) < 1e-6) break;
                final double h = 1e-3;
                final Point2 px = localToCanvas(node, new Point2((float) (lx + h), (float) ly));
                final Point2 py = localToCanvas(node, new Point2((float) lx, (float) (ly + h)));
                final double a = (px.x() - cur.x()) / h;
                final double b = (py.x() - cur.x()) / h;
                final double c = (px.y() - cur.y()) / h;
                final double d = (py.y() - cur.y()) / h;
                final double det = a * d - b * c;
                if (Math.abs(det) < 1e-12) break;
                lx += (d * rx - b * ry) / det;
                ly += (-c * rx + a * ry) / det;
            }
            return new Point2((float) lx, (float) ly);
        }

        Map<DeformerId, RotationDeformerForm> snapshotForms() {
            final Map<DeformerId, RotationDeformerForm> snap = new LinkedHashMap<>();
            for (FakeNode n : nodes.values()) {
                if (n instanceof FakeRotation r) {
                    snap.put(r.id, r.form);
                }
            }
            return snap;
        }

        void restoreForms(final Map<DeformerId, RotationDeformerForm> snap) {
            snap.forEach((id, form) -> {
                if (nodes.get(id) instanceof FakeRotation r) {
                    r.form = form;
                }
            });
        }

        private CubismModel createModelProxy() {
            final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(),
                    new Class<?>[] {Deformers.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "all" -> {
                            deformersAllCount++;
                            yield nodes.values().stream().map(FakeNode::proxy).toList();
                        }
                        case "find" -> {
                            final FakeNode found = nodes.get(args[0]);
                            if (found == null) {
                                throw new NoSuchElementException("Deformer not found: " + args[0]);
                            }
                            yield found.proxy();
                        }
                        case "count" -> nodes.size();
                        default -> throw new UnsupportedOperationException("Deformers." + method.getName());
                    });
            final RotationDeformers rotations = (RotationDeformers) Proxy.newProxyInstance(
                    RotationDeformers.class.getClassLoader(),
                    new Class<?>[] {RotationDeformers.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "all" ->
                            nodes.values().stream()
                                    .filter(FakeRotation.class::isInstance)
                                    .map(FakeNode::proxy)
                                    .toList();
                        case "find" -> {
                            final FakeNode found = nodes.get(args[0]);
                            if (!(found instanceof FakeRotation)) {
                                throw new NoSuchElementException("RotationDeformer not found: " + args[0]);
                            }
                            yield found.proxy();
                        }
                        default -> throw new UnsupportedOperationException("RotationDeformers." + method.getName());
                    });
            return (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "deformers" -> deformers;
                        case "rotationDeformers" -> rotations;
                        case "update" -> {
                            modelUpdateCount++;
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException("CubismModel." + method.getName());
                    });
        }
    }

    abstract static class FakeNode {
        final RigFixture rig;
        final DeformerId id;
        final DeformerId parentId;
        final boolean locked;

        FakeNode(final RigFixture rig, final DeformerId id, final DeformerId parentId, final boolean locked) {
            this.rig = rig;
            this.id = id;
            this.parentId = parentId;
            this.locked = locked;
        }

        abstract Point2 applySelf(Point2 local);

        abstract Deformer proxy();
    }

    static final class FakeWarp extends FakeNode {
        final PointTransform transform;
        final WarpDeformer proxy;

        FakeWarp(
                final RigFixture rig,
                final DeformerId id,
                final DeformerId parentId,
                final boolean locked,
                final PointTransform transform) {
            super(rig, id, parentId, locked);
            this.transform = transform;
            this.proxy = (WarpDeformer) Proxy.newProxyInstance(
                    WarpDeformer.class.getClassLoader(),
                    new Class<?>[] {WarpDeformer.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "name" -> id.value();
                        case "parentDeformerId" -> Optional.ofNullable(parentId);
                        case "locked", "isLocked" -> locked;
                        case "transformLocalToCanvas" -> rig.localToCanvas(this, (Point2) a[0]);
                        case "transformCanvasToLocal" -> rig.canvasToLocal(this, (Point2) a[0]);
                        case "equals" -> p == a[0];
                        case "hashCode" -> System.identityHashCode(p);
                        case "toString" -> "FakeWarp[" + id.value() + "]";
                        default -> throw new UnsupportedOperationException("WarpDeformer." + m.getName());
                    });
        }

        @Override
        Point2 applySelf(final Point2 local) {
            return transform.apply(local);
        }

        @Override
        Deformer proxy() {
            return proxy;
        }
    }

    static final class FakeRotation extends FakeNode {
        RotationDeformerForm form;
        float baseAngle;
        boolean defaultKeyformLocked;
        RotationAuthoringSnapshot ordinarySnapshot;
        final RotationDeformer proxy;

        FakeRotation(
                final RigFixture rig,
                final DeformerId id,
                final DeformerId parentId,
                final RotationDeformerForm form,
                final boolean locked) {
            super(rig, id, parentId, locked);
            this.form = form;
            this.proxy = (RotationDeformer) Proxy.newProxyInstance(
                    RotationDeformer.class.getClassLoader(),
                    new Class<?>[] {RotationDeformer.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "name" -> id.value();
                        case "parentDeformerId" -> Optional.ofNullable(parentId);
                        case "locked", "isLocked" -> locked;
                        case "defaultKeyformLocked", "isDefaultKeyformLocked" -> defaultKeyformLocked;
                        case "form", "getForm" -> this.form;
                        case "baseAngle", "getBaseAngle" -> this.baseAngle;
                        case "replaceForm" -> {
                            rig.replaceFormCount++;
                            this.form = (RotationDeformerForm) a[0];
                            yield null;
                        }
                        case "authoringSnapshot", "getAuthoringSnapshot" -> {
                            if (ordinarySnapshot == null) {
                                yield new RotationAuthoringSnapshot(
                                        id, "src-" + id.value(), 0f, List.of(), List.of(), List.of());
                            }
                            yield ordinarySnapshot;
                        }
                        case "evaluationSnapshot" ->
                            new RotationEvaluationSnapshot(
                                    id,
                                    "src-" + id.value(),
                                    0f,
                                    this.form,
                                    this.form,
                                    Optional.empty(),
                                    true,
                                    true,
                                    defaultKeyformLocked,
                                    false);
                        case "setOrdinaryKeyformForms" -> {
                            rig.setOrdinaryKeyformCount++;
                            final RotationAuthoringSnapshot expected = (RotationAuthoringSnapshot) a[0];
                            if (!Objects.equals(expected, ordinarySnapshot)) {
                                throw new IllegalStateException("CAS mismatch");
                            }
                            @SuppressWarnings("unchecked")
                            final List<RotationKeyformForm> edits = (List<RotationKeyformForm>) a[1];
                            final Map<String, RotationDeformerForm> byGuid = new LinkedHashMap<>();
                            for (RotationKeyformForm edit : edits) {
                                byGuid.put(edit.formGuid(), edit.value());
                            }
                            final List<RotationAuthoringSnapshot.Form> updated = new ArrayList<>();
                            for (RotationAuthoringSnapshot.Form f : ordinarySnapshot.forms()) {
                                final RotationDeformerForm replacement = byGuid.get(f.formGuid());
                                updated.add(
                                        replacement != null
                                                ? new RotationAuthoringSnapshot.Form(
                                                        f.formGuid(), replacement, f.opacity())
                                                : f);
                            }
                            ordinarySnapshot = new RotationAuthoringSnapshot(
                                    ordinarySnapshot.deformerId(),
                                    ordinarySnapshot.sourceGuid(),
                                    ordinarySnapshot.baseAngle(),
                                    ordinarySnapshot.axes(),
                                    ordinarySnapshot.cells(),
                                    List.copyOf(updated));
                            yield null;
                        }
                        case "transformLocalToCanvas" -> rig.localToCanvas(this, (Point2) a[0]);
                        case "transformCanvasToLocal" -> rig.canvasToLocal(this, (Point2) a[0]);
                        case "equals" -> p == a[0];
                        case "hashCode" -> System.identityHashCode(p);
                        case "toString" -> "FakeRotation[" + id.value() + "]";
                        default -> throw new UnsupportedOperationException("RotationDeformer." + m.getName());
                    });
        }

        void installOrdinaryKeyforms(final String paramGuid, final String paramId, final List<Float> values) {
            final RotationAuthoringSnapshot.Axis axis =
                    new RotationAuthoringSnapshot.Axis(paramGuid, new ParameterId(paramId), -1f, 0f, 1f, values);
            final List<RotationAuthoringSnapshot.Cell> cells = new ArrayList<>();
            final List<RotationAuthoringSnapshot.Form> forms = new ArrayList<>();
            for (int i = 0; i < values.size(); i++) {
                final String formId = "cell-" + i;
                cells.add(new RotationAuthoringSnapshot.Cell(
                        formId, List.of(new RotationAuthoringSnapshot.Coordinate(paramGuid, values.get(i)))));
                forms.add(new RotationAuthoringSnapshot.Form(formId, this.form, Optional.empty()));
            }
            this.ordinarySnapshot = new RotationAuthoringSnapshot(
                    id, "src-" + id.value(), 0f, List.of(axis), List.copyOf(cells), List.copyOf(forms));
        }

        @Override
        Point2 applySelf(final Point2 local) {
            final double rad = Math.toRadians(baseAngle + form.angle());
            final double cos = Math.cos(rad);
            final double sin = Math.sin(rad);
            final double sx = form.reflectedX() ? -form.scale() : form.scale();
            final double sy = form.reflectedY() ? -form.scale() : form.scale();
            final double lx = local.x() * sx;
            final double ly = local.y() * sy;
            final double x = form.origin().x() + cos * lx - sin * ly;
            final double y = form.origin().y() + sin * lx + cos * ly;
            return new Point2((float) x, (float) y);
        }

        @Override
        Deformer proxy() {
            return proxy;
        }
    }

    static final class FakeTxService implements AuthoringTransactionService {
        final RigFixture rig;
        final Deque<Map<DeformerId, RotationDeformerForm>> undoStack = new ArrayDeque<>();
        int dryRunCount;
        long seq;

        FakeTxService(final RigFixture rig) {
            this.rig = rig;
        }

        void undoLast() {
            final Map<DeformerId, RotationDeformerForm> prev = undoStack.pop();
            rig.restoreForms(prev);
        }

        private HistorySnapshot history(final long rev) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1L, rev, 0, List.of(), !undoStack.isEmpty(), false);
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            final Map<DeformerId, RotationDeformerForm> before = rig.snapshotForms();
            final HistorySnapshot beforeHist = history(seq);
            try {
                final T value = work.run();
                undoStack.push(before);
                final long id = ++seq;
                return AuthoringTransactionResult.committed(
                        value,
                        new AuthoringTransactionReceipt(
                                "tx-" + id, options.label(), beforeHist, history(id), Optional.of("history-" + id)));
            } catch (Exception e) {
                rig.restoreForms(before);
                return AuthoringTransactionResult.rolledBack(
                        new AuthoringTransactionReceipt(
                                "tx-rb-" + (++seq), options.label(), beforeHist, beforeHist, Optional.empty()),
                        "rolled-back:" + e.getClass().getSimpleName() + ":" + e.getMessage());
            }
        }

        @Override
        public <T> AuthoringTransactionResult<T> executeDryRun(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            dryRunCount++;
            final Map<DeformerId, RotationDeformerForm> before = rig.snapshotForms();
            final HistorySnapshot beforeHist = history(seq);
            try {
                final T value = work.run();
                rig.restoreForms(before);
                return AuthoringTransactionResult.noChange(
                        value,
                        new AuthoringTransactionReceipt(
                                "dry-" + (++seq), options.label(), beforeHist, beforeHist, Optional.empty()));
            } catch (Exception e) {
                rig.restoreForms(before);
                return AuthoringTransactionResult.rolledBack(
                        new AuthoringTransactionReceipt(
                                "dry-rb-" + (++seq), options.label(), beforeHist, beforeHist, Optional.empty()),
                        "dry-run-error:" + e.getClass().getSimpleName() + ":" + e.getMessage());
            }
        }
    }
}
