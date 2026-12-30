package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationChainIkSolver.EffectorResolution;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Pure, event-driven 2D Rotation Deformer chain validator and analytical IK/FK pose solver.
 *
 * <p>Implements 1-bone and 2-bone analytical 2D IK (with explicit or inferred bend direction,
 * softness damping, stretch/compress, reflection chirality, and degenerate guards) and parent-first
 * FK chain posing across {@link CoordinateSpace#WORLD}, {@link CoordinateSpace#PARENT}, and
 * {@link CoordinateSpace#LOCAL} coordinate spaces.</p>
 */
final class RotationChainPoseSolver implements RotationChainPoseService {

    private static final float JACOBIAN_STEP = 1.0f;

    private final CubismModel model;
    private final AuthoringTransactionService transactions;
    private final RotationChainTopologyValidator validator;

    RotationChainPoseSolver(
            final CubismModel model,
            final AuthoringTransactionService transactions,
            final ModelHierarchyQueryService hierarchyQuery) {
        this.model = Objects.requireNonNull(model, "model");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        final ModelHierarchyQueryService query =
                hierarchyQuery == null ? ModelHierarchyQueryService.unavailable() : hierarchyQuery;
        this.validator = new RotationChainTopologyValidator(this.model, query);
    }

    @Override
    public ChainValidationResult validateChain(final List<DeformerId> chainDeformerIds) {
        Objects.requireNonNull(chainDeformerIds, "chainDeformerIds");
        final Map<DeformerId, Deformer> byId = validator.resolveDeformersOnDemand(chainDeformerIds, Optional.empty());
        return validator.validateChain(chainDeformerIds, byId);
    }

    @Override
    public PoseSolveResult solveFk(final FkPoseRequest request) {
        Objects.requireNonNull(request, "request");
        final Map<DeformerId, Deformer> byId =
                validator.resolveDeformersOnDemand(request.chainDeformerIds(), Optional.empty());
        final ChainValidationResult validation = validator.validateChain(request.chainDeformerIds(), byId);
        if (!validation.valid()) {
            return validationFailure(validation, "Rotation chain validation failed before FK solve");
        }

        final Set<DeformerId> chainSet = new HashSet<>(validation.orderedChain());
        final Map<DeformerId, FkNodeTarget> targetsById = new LinkedHashMap<>();
        for (final FkNodeTarget target : request.targets()) {
            if (!chainSet.contains(target.deformerId())) {
                final var issue = new ValidationIssue(
                        IssueCode.NODE_NOT_FOUND,
                        Optional.of(target.deformerId()),
                        Optional.empty(),
                        "FK target deformer is not part of the supplied rotation chain: "
                                + target.deformerId().value());
                return validationFailure(new ChainValidationResult(false, List.of(), List.of(issue)), issue.detail());
            }
            if (targetsById.putIfAbsent(target.deformerId(), target) != null) {
                final var issue = new ValidationIssue(
                        IssueCode.DUPLICATE_NODE,
                        Optional.of(target.deformerId()),
                        Optional.empty(),
                        "Duplicate FK target specified for deformer: "
                                + target.deformerId().value());
                return validationFailure(new ChainValidationResult(false, List.of(), List.of(issue)), issue.detail());
            }
        }

        final List<RotationDeformer> chain =
                RotationChainTopologyValidator.resolveRotationChain(validation.orderedChain(), byId);
        final List<ValidationIssue> keyformIssues =
                validator.validateWritePreconditions(chain, request.writeTargetKind(), request.keyformCoordinates());
        if (!keyformIssues.isEmpty()) {
            return validationFailure(
                    new ChainValidationResult(false, List.of(), keyformIssues),
                    keyformIssues.get(0).detail());
        }

        return runInTransaction(
                request.executionMode(),
                request.transactionLabel(),
                validation,
                () -> RotationChainFkSolver.executeFkWork(model, chain, targetsById, request, byId, validation));
    }

    @Override
    public PoseSolveResult solveIk(final IkPoseRequest request) {
        Objects.requireNonNull(request, "request");
        final Map<DeformerId, Deformer> byId =
                validator.resolveDeformersOnDemand(request.chainDeformerIds(), request.effectorDeformerId());
        final ChainValidationResult validation = validator.validateChain(request.chainDeformerIds(), byId);
        if (!validation.valid()) {
            return validationFailure(validation, "Rotation chain validation failed before IK solve");
        }

        final int count = validation.orderedChain().size();
        if (count < 1 || count > 2) {
            final var issue = new ValidationIssue(
                    IssueCode.UNSUPPORTED_CHAIN_LENGTH,
                    Optional.empty(),
                    Optional.empty(),
                    "Analytical 2D IK supports 1-bone or 2-bone chains; got " + count);
            return validationFailure(new ChainValidationResult(false, List.of(), List.of(issue)), issue.detail());
        }

        final List<RotationDeformer> chain =
                RotationChainTopologyValidator.resolveRotationChain(validation.orderedChain(), byId);
        final EffectorResolution effector = RotationChainIkSolver.resolveEffector(chain, request, byId);
        if (effector.issue() != null) {
            return validationFailure(
                    new ChainValidationResult(false, List.of(), List.of(effector.issue())),
                    effector.issue().detail());
        }

        final List<ValidationIssue> keyformIssues =
                validator.validateWritePreconditions(chain, request.writeTargetKind(), request.keyformCoordinates());
        if (!keyformIssues.isEmpty()) {
            return validationFailure(
                    new ChainValidationResult(false, List.of(), keyformIssues),
                    keyformIssues.get(0).detail());
        }

        return runInTransaction(
                request.executionMode(),
                request.transactionLabel(),
                validation,
                () -> RotationChainIkSolver.executeIkWork(
                        model, chain, effector.localOffset(), request, byId, validation));
    }

    // ---- Shared 2D Frame Transform Helpers ----------------------------------

    static Frame2D computeParentWorldFrame(
            final Deformer node,
            final float localOriginX,
            final float localOriginY,
            final Map<DeformerId, Deformer> byId,
            final Map<DeformerId, RotationDeformerForm> formOverrides) {
        final Optional<DeformerId> parentIdOpt = RotationChainTopologyValidator.readParentDeformerId(node);
        if (parentIdOpt.isEmpty()) {
            return Frame2D.IDENTITY;
        }
        final Deformer parent = byId.get(parentIdOpt.get());
        if (parent == null) {
            return Frame2D.IDENTITY;
        }
        if (formOverrides == null) {
            try {
                final Point2 o = parent.transformLocalToCanvas(new Point2(localOriginX, localOriginY));
                final Point2 px = parent.transformLocalToCanvas(new Point2(localOriginX + JACOBIAN_STEP, localOriginY));
                final Point2 py = parent.transformLocalToCanvas(new Point2(localOriginX, localOriginY + JACOBIAN_STEP));
                final double ux = ((double) px.x() - o.x()) / JACOBIAN_STEP;
                final double uy = ((double) px.y() - o.y()) / JACOBIAN_STEP;
                final double vx = ((double) py.x() - o.x()) / JACOBIAN_STEP;
                final double vy = ((double) py.y() - o.y()) / JACOBIAN_STEP;
                // Re-anchor origin to parent(0,0) so composeChildFrame(originX, originY) matches exactly.
                final Point2 p0 = parent.transformLocalToCanvas(new Point2(0.0f, 0.0f));
                return new Frame2D(p0.x(), p0.y(), ux, uy, vx, vy);
            } catch (UnsupportedOperationException fallback) {
                // Fall back to analytical affine chain when native transforms are unavailable.
            }
        }
        return computeNodeWorldFrame(parent, byId, formOverrides);
    }

    static Frame2D computeNodeWorldFrame(
            final Deformer node,
            final Map<DeformerId, Deformer> byId,
            final Map<DeformerId, RotationDeformerForm> formOverrides) {
        if (formOverrides == null) {
            try {
                final Point2 o = node.transformLocalToCanvas(new Point2(0.0f, 0.0f));
                final Point2 px = node.transformLocalToCanvas(new Point2(JACOBIAN_STEP, 0.0f));
                final Point2 py = node.transformLocalToCanvas(new Point2(0.0f, JACOBIAN_STEP));
                return new Frame2D(
                        o.x(),
                        o.y(),
                        ((double) px.x() - o.x()) / JACOBIAN_STEP,
                        ((double) px.y() - o.y()) / JACOBIAN_STEP,
                        ((double) py.x() - o.x()) / JACOBIAN_STEP,
                        ((double) py.y() - o.y()) / JACOBIAN_STEP);
            } catch (UnsupportedOperationException fallback) {
                // Fall back to analytical affine chain if no WarpDeformer ancestor exists.
            }
        }
        if (!(node instanceof RotationDeformer rotation)) {
            throw new UnsupportedOperationException(
                    "Non-rotation ancestor " + node.id().value() + " requires native transformLocalToCanvas");
        }
        final RotationDeformerForm form = formOverrides != null && formOverrides.containsKey(rotation.id())
                ? formOverrides.get(rotation.id())
                : RotationChainTopologyValidator.readLocalForm(rotation);
        final Frame2D parentFrame =
                computeParentWorldFrame(rotation, form.originX(), form.originY(), byId, formOverrides);
        return composeChildFrame(parentFrame, rotation.baseAngle(), form);
    }

    static double[] transformCanvasToParentLocal(
            final RotationDeformer root,
            final Point2 canvasPoint,
            final Map<DeformerId, Deformer> byId,
            final Map<DeformerId, RotationDeformerForm> formOverrides) {
        final Optional<DeformerId> parentIdOpt = RotationChainTopologyValidator.readParentDeformerId(root);
        if (parentIdOpt.isEmpty()) {
            return new double[] {canvasPoint.x(), canvasPoint.y()};
        }
        final Deformer parent = byId.get(parentIdOpt.get());
        if (parent == null) {
            return new double[] {canvasPoint.x(), canvasPoint.y()};
        }
        if (formOverrides == null) {
            try {
                final Point2 local = parent.transformCanvasToLocal(canvasPoint);
                return new double[] {local.x(), local.y()};
            } catch (UnsupportedOperationException fallback) {
                // Fall back to analytical affine inverse.
            }
        }
        final Frame2D parentFrame = computeNodeWorldFrame(parent, byId, formOverrides);
        return parentFrame.inversePoint(canvasPoint.x(), canvasPoint.y());
    }

    static Point2 transformLocalToCanvasOrAnalytical(
            final RotationDeformer node,
            final Point2 localPoint,
            final Map<DeformerId, Deformer> byId,
            final Map<DeformerId, RotationDeformerForm> formOverrides) {
        if (formOverrides == null) {
            try {
                return node.transformLocalToCanvas(localPoint);
            } catch (UnsupportedOperationException fallback) {
                // Fall back to analytical affine chain.
            }
        }
        final Frame2D worldFrame = computeNodeWorldFrame(node, byId, formOverrides);
        return worldFrame.transformPoint(localPoint.x(), localPoint.y());
    }

    static Frame2D composeChildFrame(
            final Frame2D parent, final float baseAngle, final RotationDeformerForm childForm) {
        final double ox = parent.ox() + parent.ux() * childForm.originX() + parent.vx() * childForm.originY();
        final double oy = parent.oy() + parent.uy() * childForm.originX() + parent.vy() * childForm.originY();
        final double rad = Math.toRadians(baseAngle + childForm.angle());
        final double c = Math.cos(rad);
        final double s = Math.sin(rad);
        final double sx = childForm.reflectedX() ? -childForm.scale() : childForm.scale();
        final double sy = childForm.reflectedY() ? -childForm.scale() : childForm.scale();

        // Child local +X in parent space is (sx * c, sx * s); +Y is (-sy * s, sy * c).
        final double lxUx = sx * c;
        final double lxUy = sx * s;
        final double lyVx = -sy * s;
        final double lyVy = sy * c;

        final double ux = parent.ux() * lxUx + parent.vx() * lxUy;
        final double uy = parent.uy() * lxUx + parent.vy() * lxUy;
        final double vx = parent.ux() * lyVx + parent.vx() * lyVy;
        final double vy = parent.uy() * lyVx + parent.vy() * lyVy;
        return new Frame2D(ox, oy, ux, uy, vx, vy);
    }

    static float nearestEquivalentAngle(final double targetDeg, final float referenceDeg) {
        double delta = (targetDeg - referenceDeg) % 360.0;
        if (delta > 180.0) {
            delta -= 360.0;
        } else if (delta < -180.0) {
            delta += 360.0;
        }
        return (float) (referenceDeg + delta);
    }

    // ---- Transaction Wrapper ------------------------------------------------

    private PoseSolveResult runInTransaction(
            final ExecutionMode mode,
            final String label,
            final ChainValidationResult validation,
            final Supplier<PoseSolveResult> work) {
        if (mode == ExecutionMode.JOIN_TRANSACTION || mode == ExecutionMode.DRY_RUN) {
            return work.get();
        }
        final AuthoringTransactionOptions options = AuthoringTransactionOptions.of(label);
        final AuthoringTransactionResult<PoseSolveResult> txResult = transactions.execute(options, work::get);

        if (txResult.successful() && txResult.value().isPresent()) {
            return txResult.value().get();
        }
        if (txResult.outcome() == AuthoringTransactionOutcome.UNAVAILABLE) {
            return new PoseSolveResult(
                    Status.UNAVAILABLE,
                    false,
                    validation,
                    List.of(),
                    Optional.empty(),
                    0.0,
                    false,
                    false,
                    false,
                    false,
                    Optional.empty(),
                    "AuthoringTransactionService is unavailable: "
                            + txResult.diagnosticId().orElse("unavailable"));
        }
        return new PoseSolveResult(
                Status.TRANSACTION_FAILED,
                false,
                validation,
                List.of(),
                Optional.empty(),
                0.0,
                false,
                false,
                false,
                false,
                Optional.empty(),
                "Authoring transaction failed with outcome "
                        + txResult.outcome()
                        + txResult.diagnosticId().map(code -> " (" + code + ")").orElse(""));
    }

    private static PoseSolveResult validationFailure(final ChainValidationResult validation, final String detail) {
        return new PoseSolveResult(
                Status.VALIDATION_FAILED,
                false,
                validation,
                List.of(),
                Optional.empty(),
                0.0,
                false,
                false,
                false,
                false,
                Optional.empty(),
                detail);
    }

    record Frame2D(double ox, double oy, double ux, double uy, double vx, double vy) {
        static final Frame2D IDENTITY = new Frame2D(0.0, 0.0, 1.0, 0.0, 0.0, 1.0);

        double determinant() {
            return ux * vy - uy * vx;
        }

        double chirality() {
            return determinant() < 0.0 ? -1.0 : 1.0;
        }

        double worldAngleDegrees() {
            return Math.toDegrees(Math.atan2(uy, ux));
        }

        Point2 transformPoint(final double lx, final double ly) {
            return new Point2((float) (ox + ux * lx + vx * ly), (float) (oy + uy * lx + vy * ly));
        }

        double[] inversePoint(final double wx, final double wy) {
            return inverseVector(wx - ox, wy - oy);
        }

        double[] inverseVector(final double dx, final double dy) {
            final double det = determinant();
            if (Math.abs(det) < 1.0E-12) {
                throw new IllegalStateException("Singular 2D transform frame cannot be inverted");
            }
            final double lx = (vy * dx - vx * dy) / det;
            final double ly = (-uy * dx + ux * dy) / det;
            return new double[] {lx, ly};
        }
    }
}
