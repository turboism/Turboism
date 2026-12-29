package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Pure, event-driven 2D Rotation Deformer chain validator and analytical IK/FK pose solver.
 *
 * <p>Implements 1-bone and 2-bone analytical 2D IK (with explicit or inferred bend direction,
 * softness damping, stretch/compress, reflection chirality, and degenerate guards) and parent-first
 * FK chain posing across {@link CoordinateSpace#WORLD}, {@link CoordinateSpace#PARENT}, and
 * {@link CoordinateSpace#LOCAL} coordinate spaces.</p>
 */
final class RotationChainPoseSolver implements RotationChainPoseService {

    private static final double EPSILON = 1.0E-6;
    private static final float JACOBIAN_STEP = 1.0f;
    private static final float KEY_COORD_EPSILON = 1.0E-4f;
    private static final int MAX_ANCESTOR_WALK = 256;

    private final CubismModel model;
    private final AuthoringTransactionService transactions;
    private final ModelHierarchyQueryService hierarchyQuery;

    RotationChainPoseSolver(
            final CubismModel model,
            final AuthoringTransactionService transactions,
            final ModelHierarchyQueryService hierarchyQuery) {
        this.model = Objects.requireNonNull(model, "model");
        this.transactions = Objects.requireNonNull(transactions, "transactions");
        this.hierarchyQuery = hierarchyQuery == null ? ModelHierarchyQueryService.unavailable() : hierarchyQuery;
    }

    @Override
    public ChainValidationResult validateChain(final List<DeformerId> chainDeformerIds) {
        Objects.requireNonNull(chainDeformerIds, "chainDeformerIds");
        final Map<DeformerId, Deformer> byId = resolveDeformersOnDemand(chainDeformerIds, Optional.empty());
        return validateChainInternal(chainDeformerIds, byId);
    }

    @Override
    public PoseSolveResult solveFk(final FkPoseRequest request) {
        Objects.requireNonNull(request, "request");
        final Map<DeformerId, Deformer> byId = resolveDeformersOnDemand(request.chainDeformerIds(), Optional.empty());
        final ChainValidationResult validation = validateChainInternal(request.chainDeformerIds(), byId);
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

        final List<RotationDeformer> chain = resolveRotationChain(validation.orderedChain(), byId);
        final List<ValidationIssue> keyformIssues =
                validateWritePreconditions(chain, request.writeTargetKind(), request.keyformCoordinates());
        if (!keyformIssues.isEmpty()) {
            return validationFailure(
                    new ChainValidationResult(false, List.of(), keyformIssues),
                    keyformIssues.get(0).detail());
        }

        return runInTransaction(
                request.executionMode(),
                request.transactionLabel(),
                validation,
                () -> executeFkWork(chain, targetsById, request, byId, validation));
    }

    @Override
    public PoseSolveResult solveIk(final IkPoseRequest request) {
        Objects.requireNonNull(request, "request");
        final Map<DeformerId, Deformer> byId =
                resolveDeformersOnDemand(request.chainDeformerIds(), request.effectorDeformerId());
        final ChainValidationResult validation = validateChainInternal(request.chainDeformerIds(), byId);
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

        final List<RotationDeformer> chain = resolveRotationChain(validation.orderedChain(), byId);
        final EffectorResolution effector = resolveEffector(chain, request, byId);
        if (effector.issue() != null) {
            return validationFailure(
                    new ChainValidationResult(false, List.of(), List.of(effector.issue())),
                    effector.issue().detail());
        }

        final List<ValidationIssue> keyformIssues =
                validateWritePreconditions(chain, request.writeTargetKind(), request.keyformCoordinates());
        if (!keyformIssues.isEmpty()) {
            return validationFailure(
                    new ChainValidationResult(false, List.of(), keyformIssues),
                    keyformIssues.get(0).detail());
        }

        return runInTransaction(
                request.executionMode(),
                request.transactionLabel(),
                validation,
                () -> executeIkWork(chain, effector.localOffset(), request, byId, validation));
    }

    // ---- Validation ---------------------------------------------------------

    private Map<DeformerId, Deformer> resolveDeformersOnDemand(
            final List<DeformerId> chainDeformerIds, final Optional<DeformerId> effectorDeformerId) {
        final Map<DeformerId, Deformer> byId = new LinkedHashMap<>();
        final Set<DeformerId> missing = new HashSet<>();
        final Deformers deformers = model.deformers();
        final List<DeformerId> seeds = new ArrayList<>(chainDeformerIds.size() + 1);
        for (final DeformerId id : chainDeformerIds) {
            if (id != null) {
                seeds.add(id);
            }
        }
        effectorDeformerId.ifPresent(seeds::add);

        Map<DeformerId, Deformer> fallbackAll = null;
        for (final DeformerId seedId : seeds) {
            Deformer current = byId.get(seedId);
            if (current == null && !missing.contains(seedId)) {
                final LookupOutcome outcome = lookupDeformer(deformers, seedId, fallbackAll);
                fallbackAll = outcome.fallbackAll();
                if (outcome.deformer() != null) {
                    current = outcome.deformer();
                    byId.put(seedId, current);
                } else {
                    missing.add(seedId);
                }
            }
            if (current == null) {
                continue;
            }
            final Set<DeformerId> walked = new HashSet<>();
            walked.add(current.id());
            int steps = 0;
            while (current != null && steps < MAX_ANCESTOR_WALK) {
                final Optional<DeformerId> parentOpt = readParentDeformerId(current);
                if (parentOpt.isEmpty()) {
                    break;
                }
                final DeformerId parentId = parentOpt.get();
                if (!walked.add(parentId)) {
                    break;
                }
                Deformer parent = byId.get(parentId);
                if (parent == null) {
                    if (missing.contains(parentId)) {
                        break;
                    }
                    final LookupOutcome outcome = lookupDeformer(deformers, parentId, fallbackAll);
                    fallbackAll = outcome.fallbackAll();
                    if (outcome.deformer() == null) {
                        missing.add(parentId);
                        break;
                    }
                    parent = outcome.deformer();
                    byId.put(parentId, parent);
                }
                current = parent;
                steps++;
            }
        }
        return byId;
    }

    private LookupOutcome lookupDeformer(
            final Deformers deformers, final DeformerId id, final Map<DeformerId, Deformer> existingFallback) {
        if (existingFallback != null) {
            return new LookupOutcome(existingFallback.get(id), existingFallback);
        }
        try {
            return new LookupOutcome(deformers.find(id), null);
        } catch (NoSuchElementException absent) {
            return new LookupOutcome(null, null);
        } catch (UnsupportedOperationException findUnsupported) {
            final Map<DeformerId, Deformer> allById = indexAllDeformers(deformers);
            return new LookupOutcome(allById.get(id), allById);
        }
    }

    private static Map<DeformerId, Deformer> indexAllDeformers(final Deformers deformers) {
        final List<Deformer> all = deformers.all();
        final Map<DeformerId, Deformer> byId = new LinkedHashMap<>(all.size());
        for (final Deformer deformer : all) {
            byId.put(deformer.id(), deformer);
        }
        return byId;
    }

    private ChainValidationResult validateChainInternal(
            final List<DeformerId> chainDeformerIds, final Map<DeformerId, Deformer> byId) {
        final List<ValidationIssue> issues = new ArrayList<>();
        if (chainDeformerIds.isEmpty()) {
            issues.add(new ValidationIssue(
                    IssueCode.EMPTY_CHAIN,
                    Optional.empty(),
                    Optional.empty(),
                    "Rotation deformer chain must contain at least one deformer"));
            return new ChainValidationResult(false, List.of(), issues);
        }

        final Set<DeformerId> seen = new HashSet<>();
        final List<Deformer> resolved = new ArrayList<>(chainDeformerIds.size());
        for (final DeformerId id : chainDeformerIds) {
            if (id == null) {
                issues.add(new ValidationIssue(
                        IssueCode.NODE_NOT_FOUND,
                        Optional.empty(),
                        Optional.empty(),
                        "Chain contains a null deformer ID"));
                continue;
            }
            if (!seen.add(id)) {
                issues.add(new ValidationIssue(
                        IssueCode.DUPLICATE_NODE,
                        Optional.of(id),
                        Optional.empty(),
                        "Duplicate deformer in rotation chain: " + id.value()));
                continue;
            }
            final Deformer deformer = byId.get(id);
            if (deformer == null) {
                issues.add(new ValidationIssue(
                        IssueCode.NODE_NOT_FOUND,
                        Optional.of(id),
                        Optional.empty(),
                        "Deformer not found in active model: " + id.value()));
                continue;
            }
            if (hierarchyQuery.isAvailable()) {
                try {
                    if (hierarchyQuery.findNode(new ModelObjectId(id.value())).isEmpty()) {
                        issues.add(new ValidationIssue(
                                IssueCode.NODE_NOT_FOUND,
                                Optional.of(id),
                                Optional.empty(),
                                "Deformer is missing from model hierarchy snapshot: " + id.value()));
                        continue;
                    }
                } catch (CubismServiceException ignored) {
                    // Fall back to direct model.deformers() topology when hierarchy query fails.
                }
            }
            if (!(deformer instanceof RotationDeformer)) {
                issues.add(new ValidationIssue(
                        IssueCode.NOT_ROTATION_DEFORMER,
                        Optional.of(id),
                        Optional.empty(),
                        "Deformer is not a RotationDeformer: " + id.value()));
                continue;
            }
            resolved.add(deformer);
        }

        if (!issues.isEmpty()) {
            return new ChainValidationResult(false, List.of(), issues);
        }

        // Check parent-child continuity along the chain.
        for (int i = 1; i < resolved.size(); i++) {
            final Deformer expectedParent = resolved.get(i - 1);
            final Deformer child = resolved.get(i);
            final Optional<DeformerId> actualParent = readParentDeformerId(child);
            if (actualParent.isEmpty() || !actualParent.get().equals(expectedParent.id())) {
                issues.add(new ValidationIssue(
                        IssueCode.BROKEN_PARENT_LINK,
                        Optional.of(child.id()),
                        Optional.of(expectedParent.id()),
                        "Deformer "
                                + child.id().value()
                                + " is not a direct child of "
                                + expectedParent.id().value()));
            }
        }

        // Check ancestor cycle freedom, missing parents, and lock state.
        for (final Deformer deformer : resolved) {
            checkAncestorsAndLocks(deformer, byId, issues);
        }

        if (!issues.isEmpty()) {
            return new ChainValidationResult(false, List.of(), issues);
        }
        return new ChainValidationResult(true, List.copyOf(chainDeformerIds), List.of());
    }

    private void checkAncestorsAndLocks(
            final Deformer start, final Map<DeformerId, Deformer> byId, final List<ValidationIssue> issues) {
        if (readLocked(start)) {
            issues.add(new ValidationIssue(
                    IssueCode.NODE_LOCKED,
                    Optional.of(start.id()),
                    Optional.empty(),
                    "Rotation deformer is locked: " + start.id().value()));
        } else if (readLockedInHierarchy(start)) {
            issues.add(new ValidationIssue(
                    IssueCode.ANCESTOR_LOCKED,
                    Optional.of(start.id()),
                    readParentDeformerId(start),
                    "Rotation deformer is locked via an ancestor: " + start.id().value()));
        }

        final Set<DeformerId> visited = new HashSet<>();
        visited.add(start.id());
        Deformer current = start;
        int steps = 0;
        while (current != null && steps < MAX_ANCESTOR_WALK) {
            final Optional<DeformerId> parentOpt = readParentDeformerId(current);
            if (parentOpt.isEmpty()) {
                return;
            }
            final DeformerId parentId = parentOpt.get();
            if (!visited.add(parentId)) {
                issues.add(new ValidationIssue(
                        IssueCode.PARENT_CYCLE,
                        Optional.of(start.id()),
                        Optional.of(parentId),
                        "Deformer parent chain contains a cycle involving " + parentId.value()));
                return;
            }
            final Deformer parent = byId.get(parentId);
            if (parent == null) {
                issues.add(new ValidationIssue(
                        IssueCode.MISSING_PARENT,
                        Optional.of(start.id()),
                        Optional.of(parentId),
                        "Deformer references missing parent deformer " + parentId.value()));
                return;
            }
            if (readLocked(parent)
                    && issues.stream()
                            .noneMatch(i -> i.code() == IssueCode.ANCESTOR_LOCKED
                                    && i.deformerId().equals(Optional.of(start.id())))) {
                issues.add(new ValidationIssue(
                        IssueCode.ANCESTOR_LOCKED,
                        Optional.of(start.id()),
                        Optional.of(parentId),
                        "Rotation deformer has locked ancestor " + parentId.value()));
            }
            current = parent;
            steps++;
        }
    }

    private List<ValidationIssue> validateWritePreconditions(
            final List<RotationDeformer> chain,
            final WriteTargetKind writeTargetKind,
            final List<ParameterCoordinate> keyformCoordinates) {
        final List<ValidationIssue> issues = new ArrayList<>();
        final boolean modelDefaultLocked = readModelDefaultKeyformLocked();

        for (final RotationDeformer node : chain) {
            if (writeTargetKind == WriteTargetKind.CURRENT_POSE) {
                final RotationEvaluationSnapshot eval = readEvaluationSnapshotOrNull(node);
                if (eval != null
                        && eval.currentKeyformIsDefault()
                        && (eval.defaultKeyformLocked() || modelDefaultLocked)) {
                    issues.add(new ValidationIssue(
                            IssueCode.DEFAULT_KEYFORM_LOCKED,
                            Optional.of(node.id()),
                            Optional.empty(),
                            "Default keyform is locked for deformer "
                                    + node.id().value()));
                }
            } else {
                final RotationAuthoringSnapshot snap = node.authoringSnapshot();
                final Optional<RotationAuthoringSnapshot.Cell> cellOpt = findMatchingCell(snap, keyformCoordinates);
                if (cellOpt.isEmpty()) {
                    issues.add(new ValidationIssue(
                            IssueCode.KEYFORM_NOT_FOUND,
                            Optional.of(node.id()),
                            Optional.empty(),
                            "No stored ordinary keyform cell matches requested coordinates for "
                                    + node.id().value()));
                } else if (modelDefaultLocked && isDefaultCell(snap, cellOpt.get())) {
                    issues.add(new ValidationIssue(
                            IssueCode.DEFAULT_KEYFORM_LOCKED,
                            Optional.of(node.id()),
                            Optional.empty(),
                            "Target ordinary keyform is the default keyform while defaultKeyformLocked is enabled: "
                                    + node.id().value()));
                }
            }
        }
        return issues;
    }

    // ---- FK Execution -------------------------------------------------------

    private PoseSolveResult executeFkWork(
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
                final RotationAuthoringSnapshot.Cell cell = findMatchingCell(snap, request.keyformCoordinates())
                        .orElseThrow(() -> new IllegalStateException("Keyform cell disappeared before write"));
                final RotationDeformerForm form = findFormByGuid(snap, cell.formGuid());
                keyformBindings.put(node.id(), new KeyformBinding(snap, cell, form));
                simulatedForms.put(node.id(), form);
            }
        }

        // Parent-first traversal: solve and apply (when not dry-run) each node before evaluating child world frames.
        Frame2D runningFrame = null;
        for (int i = 0; i < chain.size(); i++) {
            final RotationDeformer node = chain.get(i);
            final RotationDeformerForm currentForm =
                    isOrdinaryKeyform ? keyformBindings.get(node.id()).form() : readLocalForm(node);
            final float baseAngle = node.baseAngle();
            final Frame2D parentFrame = useAnalyticalFrames && i > 0
                    ? runningFrame
                    : computeParentWorldFrame(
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
                    case PARENT -> nearestEquivalentAngle(target.angleDegrees() - baseAngle, currentForm.angle());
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
                    ? composeChildFrame(parentFrame, baseAngle, solvedForm)
                    : computeNodeWorldFrame(node, byId, null);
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
        return nearestEquivalentAngle(thetaDeg - baseAngle, currentForm.angle());
    }

    // ---- IK Execution -------------------------------------------------------

    private PoseSolveResult executeIkWork(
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
                final RotationAuthoringSnapshot.Cell cell = findMatchingCell(snap, request.keyformCoordinates())
                        .orElseThrow(() -> new IllegalStateException("Keyform cell disappeared before write"));
                final RotationDeformerForm form = findFormByGuid(snap, cell.formGuid());
                keyformBindings.put(node.id(), new KeyformBinding(snap, cell, form));
                simulatedForms.put(node.id(), form);
                initialForms.add(form);
            } else {
                initialForms.add(readLocalForm(node));
            }
        }

        final RotationDeformer root = chain.get(0);
        final RotationDeformerForm rootForm = initialForms.get(0);
        final Frame2D rootParentFrame = computeParentWorldFrame(
                root, rootForm.originX(), rootForm.originY(), byId, isOrdinaryKeyform ? simulatedForms : null);
        final double[] targetInRootParent = transformCanvasToParentLocal(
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
                    ? composeChildFrame(runningFrame, node.baseAngle(), solvedForm)
                    : computeNodeWorldFrame(node, byId, null);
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
                : transformLocalToCanvasOrAnalytical(lastBone, effectorLocalOffset, byId, null);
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
        final float targetAngle = nearestEquivalentAngle(solvedThetaDeg - bone0.baseAngle(), form0.angle());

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
            final float foldedAngle1 = nearestEquivalentAngle(theta1FoldDeg - bone1.baseAngle(), form1.angle());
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

        final float targetAngle0 = nearestEquivalentAngle(theta0Deg - bone0.baseAngle(), form0.angle());
        final float targetAngle1 = nearestEquivalentAngle(theta1Deg - bone1.baseAngle(), form1.angle());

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

    // ---- Effector & Transform Helpers ---------------------------------------

    private EffectorResolution resolveEffector(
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
            final Optional<DeformerId> effParent = readParentDeformerId(eff);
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
                final RotationDeformerForm effForm = readLocalForm(effRotation);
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

    private Frame2D computeParentWorldFrame(
            final Deformer node,
            final float localOriginX,
            final float localOriginY,
            final Map<DeformerId, Deformer> byId,
            final Map<DeformerId, RotationDeformerForm> formOverrides) {
        final Optional<DeformerId> parentIdOpt = readParentDeformerId(node);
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

    private Frame2D computeNodeWorldFrame(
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
                : readLocalForm(rotation);
        final Frame2D parentFrame =
                computeParentWorldFrame(rotation, form.originX(), form.originY(), byId, formOverrides);
        return composeChildFrame(parentFrame, rotation.baseAngle(), form);
    }

    private double[] transformCanvasToParentLocal(
            final RotationDeformer root,
            final Point2 canvasPoint,
            final Map<DeformerId, Deformer> byId,
            final Map<DeformerId, RotationDeformerForm> formOverrides) {
        final Optional<DeformerId> parentIdOpt = readParentDeformerId(root);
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

    private Point2 transformLocalToCanvasOrAnalytical(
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

    private static Frame2D composeChildFrame(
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

    // ---- Transaction Wrapper ------------------------------------------------

    private PoseSolveResult runInTransaction(
            final ExecutionMode mode,
            final String label,
            final ChainValidationResult validation,
            final java.util.function.Supplier<PoseSolveResult> work) {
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

    // ---- Model Read Utilities -----------------------------------------------

    private static List<RotationDeformer> resolveRotationChain(
            final List<DeformerId> orderedIds, final Map<DeformerId, Deformer> byId) {
        final List<RotationDeformer> chain = new ArrayList<>(orderedIds.size());
        for (final DeformerId id : orderedIds) {
            chain.add((RotationDeformer) byId.get(id));
        }
        return chain;
    }

    private static RotationDeformerForm readLocalForm(final RotationDeformer node) {
        final RotationEvaluationSnapshot eval = readEvaluationSnapshotOrNull(node);
        if (eval != null) {
            return eval.interpolatedForm();
        }
        return node.form();
    }

    private static RotationEvaluationSnapshot readEvaluationSnapshotOrNull(final RotationDeformer node) {
        try {
            return node.evaluationSnapshot();
        } catch (UnsupportedOperationException unavailable) {
            return null;
        }
    }

    private static Optional<DeformerId> readParentDeformerId(final Deformer deformer) {
        try {
            return deformer.parentDeformerId();
        } catch (UnsupportedOperationException unavailable) {
            return Optional.empty();
        }
    }

    private static boolean readLocked(final Deformer deformer) {
        try {
            return deformer.locked();
        } catch (UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private static boolean readLockedInHierarchy(final Deformer deformer) {
        try {
            return deformer.lockedInHierarchy();
        } catch (UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private boolean readModelDefaultKeyformLocked() {
        try {
            return model.defaultKeyformLocked();
        } catch (UnsupportedOperationException unavailable) {
            return false;
        }
    }

    private static Optional<RotationAuthoringSnapshot.Cell> findMatchingCell(
            final RotationAuthoringSnapshot snap, final List<ParameterCoordinate> requested) {
        final Map<String, Float> requestedMap = new HashMap<>();
        for (final ParameterCoordinate coord : requested) {
            requestedMap.put(coord.parameterGuid(), coord.value());
        }
        for (final RotationAuthoringSnapshot.Cell cell : snap.cells()) {
            boolean matches = true;
            for (final RotationAuthoringSnapshot.Coordinate cellCoord : cell.coordinates()) {
                final Float targetValue = requestedMap.get(cellCoord.parameterGuid());
                if (targetValue == null || Math.abs(targetValue - cellCoord.value()) > KEY_COORD_EPSILON) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return Optional.of(cell);
            }
        }
        return Optional.empty();
    }

    private static boolean isDefaultCell(
            final RotationAuthoringSnapshot snap, final RotationAuthoringSnapshot.Cell cell) {
        final Map<String, Float> defaults = new HashMap<>();
        for (final RotationAuthoringSnapshot.Axis axis : snap.axes()) {
            defaults.put(axis.parameterGuid(), axis.defaultValue());
        }
        for (final RotationAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
            final Float defaultVal = defaults.get(coord.parameterGuid());
            if (defaultVal == null || Math.abs(defaultVal - coord.value()) > KEY_COORD_EPSILON) {
                return false;
            }
        }
        return true;
    }

    private static RotationDeformerForm findFormByGuid(final RotationAuthoringSnapshot snap, final String formGuid) {
        for (final RotationAuthoringSnapshot.Form form : snap.forms()) {
            if (form.formGuid().equals(formGuid)) {
                return form.value();
            }
        }
        throw new IllegalStateException("Stored RotationDeformerForm not found for guid: " + formGuid);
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

    private static float nearestEquivalentAngle(final double targetDeg, final float referenceDeg) {
        double delta = (targetDeg - referenceDeg) % 360.0;
        if (delta > 180.0) {
            delta -= 360.0;
        } else if (delta < -180.0) {
            delta += 360.0;
        }
        return (float) (referenceDeg + delta);
    }

    private static double clampUnit(final double value) {
        return Math.max(-1.0, Math.min(1.0, value));
    }

    // ---- Internal Value Types -----------------------------------------------

    private record LookupOutcome(Deformer deformer, Map<DeformerId, Deformer> fallbackAll) {}

    private record KeyformBinding(
            RotationAuthoringSnapshot snapshot, RotationAuthoringSnapshot.Cell cell, RotationDeformerForm form) {}

    private record EffectorResolution(Point2 localOffset, ValidationIssue issue) {}

    private record IkSolution(
            List<RotationDeformerForm> solvedForms,
            boolean clamped,
            boolean stretched,
            boolean compressed,
            boolean degenerate,
            Optional<Boolean> resolvedBendPositive) {}

    private record Frame2D(double ox, double oy, double ux, double uy, double vx, double vy) {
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
