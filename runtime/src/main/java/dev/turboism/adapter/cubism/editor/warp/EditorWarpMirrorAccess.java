package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceBridge;
import dev.turboism.adapter.cubism.warp.WarpMirrorPairing;
import dev.turboism.adapter.cubism.warp.WarpMirrorRuntimeService;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlocker;
import dev.turboism.sdk.cubism.mirror.WarpMirrorBlockerCode;
import dev.turboism.sdk.cubism.mirror.WarpMirrorDirection;
import dev.turboism.sdk.cubism.mirror.WarpMirrorOutcome;
import dev.turboism.sdk.cubism.mirror.WarpMirrorRequest;
import dev.turboism.sdk.cubism.mirror.WarpMirrorResult;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Editor-side port for whole-object Warp Deformer mirroring (BoundingBox overlay workflow).
 *
 * <p>One {@link #apply(WarpMirrorRequest)} call captures the live state, computes the
 * mirrored grid, prepares descendant compensation, and commits everything inside a single
 * {@link EditorAuthoringTransactionCoordinator} transaction so the parent write and every
 * child compensation share one native Undo entry. When {@code preserveDescendants} is set,
 * every descendant's evaluated canvas geometry is snapshotted, compensated through the
 * parent Warp instance's own canvas↔local transforms (the host's exact evaluation
 * inverse, quad or bezier), and re-verified after the write; any residual
 * above {@value #MAX_RESIDUAL} px fails the transaction and rolls back.</p>
 */
public final class EditorWarpMirrorAccess implements WarpMirrorRuntimeService.Port {

    /** Maximum tolerated canvas-space residual for preserved descendant geometry. */
    private static final double MAX_RESIDUAL = 0.01;
    /**
     * Bounded re-solve passes after a measured residual.
     * The host evaluation may include effects that a single inverse step cannot
     * model, so each pass adds the measured canvas error back to the target.
     */
    private static final int MAX_CORRECTION_PASSES = 2;
    /** Lower gain bound accepted from one measured correction step; below it we fall back to 1. */
    private static final double MIN_CORRECTION_GAIN = 0.25;
    /** Upper gain bound accepted from one measured correction step; above it we fall back to 1. */
    private static final double MAX_CORRECTION_GAIN = 1.5;
    /** Requested canvas move below this size cannot estimate a gain. */
    private static final double GAIN_ESTIMATE_EPSILON = 1.0E-6;
    /** Near-equality epsilon matching the legacy warp mirror already-synced check. */
    private static final float ALREADY_SYNCED_EPSILON = 0.0001f;
    /**
     * Rotation-direction probe used by the host evaluation for a Warp parent:
     * the evaluated angle is {@code stored.angle + angle((0,-0.1) → warped secant)},
     * sampled in the parent Warp's local (0..1) lattice units.
     */
    private static final float ROTATION_PROBE_DIR_X = 0f;

    private static final float ROTATION_PROBE_DIR_Y = -0.1f;
    private static final int POINT_OFFSET = 0;
    private static final int POINT_STRIDE = 2;
    private static final String ART_MESH = "ART_MESH";
    private static final String ROTATION = "ROTATION";
    private static final String WARP = "WARP";
    private static final String INTERPOLATED_FORM = "cubism.editor-model.parameter-controllable.interpolated-form";
    private static final String LOCAL_TO_CANVAS = "cubism.editor-model.deformer.transform-local-to-canvas";
    private static final String CANVAS_TO_LOCAL = "cubism.editor-model.deformer.transform-canvas-to-local";
    /** Native keyform edit notification; no host cache refreshes a written Form without it. */
    private static final String FORM_SET_UPDATED = "cubism.editor-model.form.set-updated";
    /** Native deformer source edit notification used by Warp and Rotation keyform writes. */
    private static final String DEFORMER_SOURCE_SET_UPDATED_FLAG =
            "cubism.editor-model.deformer-source.set-updated-flag";

    private static final String LABEL = "Turboism: Warp Mirror";
    private static final System.Logger LOGGER = System.getLogger(EditorWarpMirrorAccess.class.getName());

    private final VerifiedMemberResolver resolver;
    private final EditorNativeObjectLookup objects;
    private final Supplier<NativeBinding> current;
    private final EditorAuthoringTransactionCoordinator coordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> transactionBinding;
    private final Supplier<RuntimeEventBroker> eventBrokerSupplier;
    private volatile String lastResidualDetails = "";

    /**
     * Creates a new editor warp mirror access instance.
     *
     * @param resolver resolver
     * @param objects objects
     * @param current current
     * @param coordinator coordinator
     * @param transactionBinding transaction binding
     */
    public EditorWarpMirrorAccess(
            final VerifiedMemberResolver resolver,
            final EditorNativeObjectLookup objects,
            final Supplier<NativeBinding> current,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> transactionBinding) {
        this(resolver, objects, current, coordinator, transactionBinding, () -> null);
    }

    /**
     * Creates a new editor warp mirror access instance with a session event broker supplier for
     * post-commit {@link WarpDeformerGridEvent} publication.
     *
     * @param resolver resolver
     * @param objects objects
     * @param current current
     * @param coordinator coordinator
     * @param transactionBinding transaction binding
     * @param eventBrokerSupplier supplier of the active session event broker
     */
    public EditorWarpMirrorAccess(
            final VerifiedMemberResolver resolver,
            final EditorNativeObjectLookup objects,
            final Supplier<NativeBinding> current,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> transactionBinding,
            final Supplier<RuntimeEventBroker> eventBrokerSupplier) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.objects = Objects.requireNonNull(objects, "objects");
        this.current = Objects.requireNonNull(current, "current");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.transactionBinding = Objects.requireNonNull(transactionBinding, "transactionBinding");
        this.eventBrokerSupplier = Objects.requireNonNull(eventBrokerSupplier, "eventBrokerSupplier");
    }

    @Override
    public WarpMirrorResult apply(final WarpMirrorRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch("Cubism warp mirror", () -> applyOnEdt(request));
    }

    private WarpMirrorResult applyOnEdt(final WarpMirrorRequest request) {
        try {
            final NativeBinding binding = current.get();
            final Capture capture = capture(binding, request);
            final WarpMirrorPairing.Result pairing = mirrorProposal(capture, request.direction());
            if (pairing == null) {
                return blockedResult(
                        WarpMirrorBlockerCode.NO_PAIR,
                        "No source control point could be paired across the mirror axis.");
            }
            if (nearlyEqual(capture.rootOriginalPositions(), pairing.positions())) {
                return WarpMirrorResult.noChange();
            }
            final List<PreparedCompensation> compensations =
                    request.preserveDescendants() ? prepareCompensations(capture) : List.of();
            return commit(capture, pairing, compensations);
        } catch (BlockedException blocked) {
            return WarpMirrorResult.blocked(List.of(blocked.blocker()));
        }
    }

    /** Throws typed blockers for a degenerate proposal, or returns the pairing result. */
    private WarpMirrorPairing.Result mirrorProposal(final Capture capture, final WarpMirrorDirection direction) {
        final float[] positions = capture.rootOriginalPositions();
        final int pointColumns = capture.inputColumns() + 1;
        final int pointRows = capture.inputRows() + 1;
        if (pointColumns < 2 || pointRows < 2 || positions.length != pointColumns * pointRows * 2) {
            throw blocked(
                    WarpMirrorBlockerCode.DEGENERATE_GEOMETRY, "The Warp grid does not match its declared divisions.");
        }
        for (float value : positions) {
            if (!Float.isFinite(value)) {
                throw blocked(
                        WarpMirrorBlockerCode.DEGENERATE_GEOMETRY, "The Warp grid contains non-finite control points.");
            }
        }
        return WarpMirrorPairing.mirror(positions, pointColumns, pointRows, direction);
    }

    private Capture capture(final NativeBinding binding, final WarpMirrorRequest request) {
        final List<EditorNativeObjectSummary> all =
                objects.nativeObjects(binding.identity(), binding.source(), binding.model());
        final Map<String, EditorNativeObjectSummary> byId = indexById(all);
        final EditorNativeObjectSummary root = byId.get(request.target().value());
        if (root == null) {
            throw blocked(WarpMirrorBlockerCode.TARGET_MISSING, "The selected Warp no longer exists.");
        }
        if (!root.kind().equals("WARP")) {
            throw blocked(WarpMirrorBlockerCode.TARGET_MISSING, "The selected object is not a Warp deformer.");
        }
        if (root.locked()) {
            // Own flag only: the hierarchy-derived state also covers Solo display and locked ancestors.
            throw blocked(WarpMirrorBlockerCode.TARGET_LOCKED, "The selected Warp is locked.");
        }
        final Object rootForm = currentForm(root);
        requireStoredForm(root, rootForm);
        final boolean defaultLocked = defaultKeyformLocked(binding.source());
        requireSelectedDefaultUnlocked(root, rootForm, defaultLocked);

        final int rows = number(EditorDeformerEvaluationSupport.withWarpSites(
                resolver, sites -> sites.warpSourceRow().invoke(root.source())));
        final int columns = number(EditorDeformerEvaluationSupport.withWarpSites(
                resolver, sites -> sites.warpSourceCol().invoke(root.source())));
        final float[] rootPositions = positions(rootForm, "WARP");
        if (rootPositions.length != (columns + 1) * (rows + 1) * 2) {
            throw blocked(
                    WarpMirrorBlockerCode.DEGENERATE_GEOMETRY, "The Warp grid does not match its declared divisions.");
        }

        final List<EditorNativeObjectSummary> descendants = descendants(all, root.id());
        ancestors(byId, root);
        final ArrayList<EvaluatedState> evaluated = new ArrayList<>();
        final ArrayList<DirectCompensation> direct = new ArrayList<>();
        for (EditorNativeObjectSummary descendant : descendants) {
            if (request.preserveDescendants() && descendant.locked()) {
                throw blocked(
                        WarpMirrorBlockerCode.DESCENDANT_LOCKED, "A required descendant is locked: " + descendant.id());
            }
            final Object liveCalculated;
            final EvaluatedState snapshot;
            try {
                liveCalculated = calculatedForm(descendant.instance());
                snapshot = new EvaluatedState(descendant, evaluationState(descendant, liveCalculated));
            } catch (RuntimeException failure) {
                if (request.preserveDescendants()) {
                    throw failure;
                }
                LOGGER.log(
                        System.Logger.Level.WARNING,
                        "Warp mirror follow observation unavailable: id=" + descendant.id() + ", kind="
                                + descendant.kind() + ", cause=" + failure.getMessage());
                continue;
            }
            evaluated.add(snapshot);
            if (request.preserveDescendants() && Objects.equals(descendant.targetDeformerId(), root.id())) {
                final Object selected = currentForm(descendant);
                requireStoredForm(descendant, selected);
                requireSelectedDefaultUnlocked(descendant, selected, defaultLocked);
                direct.add(new DirectCompensation(
                        descendant,
                        selected,
                        FormState.read(resolver, descendant.kind(), selected),
                        snapshot.evaluation()));
            }
        }
        requireDistinctSelectedForms(rootForm, direct);
        return new Capture(
                binding,
                root,
                rootForm,
                rootPositions,
                rows,
                columns,
                List.copyOf(descendants),
                List.copyOf(evaluated),
                List.copyOf(direct),
                writable(root, direct));
    }

    /**
     * Captures compensation inputs under the original lattice.
     * The ArtMesh target must precede Glue so the host can apply Glue to the preserved vertices.
     */
    private List<PreparedCompensation> prepareCompensations(final Capture capture) {
        if (capture.directCompensations().isEmpty()) return List.of();
        final Object targetInstance = capture.root().instance();
        final ArrayList<PreparedCompensation> prepared = new ArrayList<>();
        for (DirectCompensation direct : capture.directCompensations()) {
            try {
                final String kind = direct.object().kind();
                final float[] evaluated = direct.oldEvaluation().values();
                if (kind.equals("ROTATION")) {
                    final float[] origin = {evaluated[0], evaluated[1]};
                    final float[] stored = direct.originalSelectedState().values();
                    final float[] baseline = {rotationProbeDelta(targetInstance, stored[1], stored[2])};
                    prepared.add(new PreparedCompensation(direct, origin, baseline));
                } else {
                    final Object interpolated = EditorDeformerEvaluationSupport.withWarpSites(
                            resolver,
                            sites -> sites.parameterControllableInterpolatedForm()
                                    .invoke(direct.object().instance()));
                    final float[] local = positions(interpolated, kind);
                    if (local.length != direct.originalSelectedState().values().length) {
                        throw blocked(
                                WarpMirrorBlockerCode.UNSOLVABLE_COMPENSATION,
                                direct.object().id(),
                                "The interpolated geometry does not match the stored keyform.");
                    }
                    final float[] canvas = kind.equals(ART_MESH) ? toCanvas(targetInstance, local) : evaluated;
                    prepared.add(new PreparedCompensation(direct, canvas, local));
                }
            } catch (BlockedException blocked) {
                throw blocked;
            } catch (RuntimeException failure) {
                logPreflightFailure(
                        "representation/id=" + direct.object().id() + "/kind="
                                + direct.object().kind(),
                        failure);
                final StringBuilder frames = new StringBuilder();
                final StackTraceElement[] trace = failure.getStackTrace();
                for (int index = 0; index < Math.min(trace.length, 4); index++) {
                    frames.append(index == 0 ? "" : " <- ").append(trace[index]);
                }
                throw blocked(
                        WarpMirrorBlockerCode.UNSOLVABLE_COMPENSATION,
                        direct.object().id(),
                        "Descendant " + direct.object().id() + " ("
                                + direct.object().kind()
                                + ") cannot exactly represent the preserved geometry: "
                                + failure.getClass().getName() + " at " + frames + ": "
                                + failure.getMessage());
            }
        }
        return List.copyOf(prepared);
    }

    private WarpMirrorResult commit(
            final Capture capture,
            final WarpMirrorPairing.Result pairing,
            final List<PreparedCompensation> compensations) {
        EditorHostThread.requireHostThread("Cubism warp mirror commit");
        final MutationState mutation = new MutationState();
        final EditorAuthoringTransactionCoordinator.Binding authoring;
        try {
            authoring = transactionBinding.get();
        } catch (RuntimeException unavailable) {
            throw blocked(WarpMirrorBlockerCode.UNAVAILABLE, "The Editor authoring binding is unavailable.");
        }
        if (!capture.binding().identity().equals(authoring.modelIdentity())
                || capture.binding().generation() != authoring.modelGeneration()) {
            throw blocked(WarpMirrorBlockerCode.STALE_TARGET, "The active Editor authoring binding changed.");
        }
        if (coordinator.ambientScopeActive()) {
            if (!CoordinatorAuthoringWriter.isAmbientEnvelopeJoinEnabled(resolver)) {
                throw new EditorAmbientTransactionRejection("WarpMirrorService.apply");
            }
            return executeWithGridLifecycle(
                    eventBrokerSupplier.get(),
                    capture.root().id(),
                    capture.inputRows(),
                    capture.inputColumns(),
                    capture.rootOriginalPositions(),
                    pairing.positions(),
                    effectivePositions -> {
                        coordinator.mutate(
                                authoring, contribution(capture, effectivePositions, compensations, mutation));
                        return WarpMirrorResult.applied(pairing.pairedCount(), mutation.compensatedCount);
                    });
        }
        return executeWithGridLifecycle(
                eventBrokerSupplier.get(),
                capture.root().id(),
                capture.inputRows(),
                capture.inputColumns(),
                capture.rootOriginalPositions(),
                pairing.positions(),
                effectivePositions -> {
                    final AuthoringTransactionResult<MutationState> transaction =
                            coordinator.execute(authoring, AuthoringTransactionOptions.of(LABEL), () -> {
                                coordinator.mutate(
                                        authoring, contribution(capture, effectivePositions, compensations, mutation));
                                return mutation;
                            });
                    return switch (transaction.outcome()) {
                        case COMMITTED -> WarpMirrorResult.applied(pairing.pairedCount(), mutation.compensatedCount);
                        case NO_CHANGE -> WarpMirrorResult.noChange();
                        case ROLLED_BACK ->
                            WarpMirrorResult.blocked(
                                    List.of(new WarpMirrorBlocker(mutation.failureCode, mutation.failureReason)));
                        case RECOVERY_FAILED ->
                            WarpMirrorResult.recoveryFailed(
                                    "Mirror transaction failed and rollback could not be verified: "
                                            + transaction.diagnosticId().orElse("unknown"));
                        case REJECTED_STALE, REJECTED_SCOPE, UNAVAILABLE ->
                            WarpMirrorResult.blocked(List.of(new WarpMirrorBlocker(
                                    WarpMirrorBlockerCode.STALE_TARGET,
                                    "The authoring transaction was rejected: "
                                            + transaction.diagnosticId().orElse("unknown"))));
                    };
                });
    }

    static WarpMirrorResult executeWithGridLifecycle(
            final RuntimeEventBroker broker,
            final String deformerId,
            final int rows,
            final int columns,
            final float[] oldPositions,
            final float[] proposedPositions,
            final java.util.function.Function<float[], WarpMirrorResult> writeAction) {
        final WarpGrid oldGrid = toWarpGrid(rows, columns, oldPositions);
        final WarpGrid requestedGrid = toWarpGrid(rows, columns, proposedPositions);
        final DeformerId id = new DeformerId(deformerId);
        final WarpDeformer beforeDeformer = new DetachedMirroredWarpDeformer(id, oldGrid);
        WarpGrid effectiveGrid = requestedGrid;
        if (broker != null) {
            try {
                final RuntimeEventBroker.TransformResult<WarpGrid> beforeResult =
                        broker.publishRuntimeCancellableTransform(
                                WarpDeformerGridEvent.Before.class,
                                requestedGrid,
                                candidate -> {
                                    final WarpDeformerGridEvent.Before.Callback callback =
                                            WarpDeformerGridEvent.Before.openCallback(
                                                    beforeDeformer, requestedGrid, candidate);
                                    return new RuntimeEventBroker.TransformCallback() {
                                        @Override
                                        public dev.turboism.sdk.event.EventBus.TurboismEvent event() {
                                            return callback.event();
                                        }

                                        @Override
                                        public void close() {
                                            callback.close();
                                        }
                                    };
                                },
                                event -> ((WarpDeformerGridEvent.Before) event).grid(),
                                Objects::nonNull);
                if (beforeResult.isCancelled()) {
                    return WarpMirrorResult.blocked(
                            List.of(
                                    new WarpMirrorBlocker(
                                            WarpMirrorBlockerCode.WRITE_FAILED,
                                            beforeResult
                                                    .cancellationReason()
                                                    .orElse(
                                                            "Warp mirror was cancelled by a WarpDeformerGridEvent.Before subscriber."))));
                }
                effectiveGrid = beforeResult.value();
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        final WarpGrid committedGrid = effectiveGrid;
        final float[] effectivePositions = toFloatPositions(committedGrid, proposedPositions);
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    boolean committed = false;
                    try {
                        final WarpMirrorResult result = writeAction.apply(effectivePositions);
                        if (result != null && result.outcome() == WarpMirrorOutcome.APPLIED) {
                            committed = true;
                            if (broker != null) {
                                try {
                                    final WarpDeformer afterDeformer =
                                            new DetachedMirroredWarpDeformer(id, committedGrid);
                                    broker.publishRuntime(
                                            new WarpDeformerGridEvent.On(afterDeformer, oldGrid, committedGrid));
                                } catch (RuntimeException | Error failure) {
                                    FatalErrors.rethrowIfFatal(failure);
                                }
                            }
                        }
                        return result;
                    } finally {
                        if (broker != null) {
                            try {
                                final WarpGrid finalGrid = committed ? committedGrid : oldGrid;
                                final WarpDeformer finalDeformer = new DetachedMirroredWarpDeformer(id, finalGrid);
                                broker.publishRuntime(new WarpDeformerGridEvent.After(finalDeformer, finalGrid));
                            } catch (RuntimeException | Error failure) {
                                FatalErrors.rethrowIfFatal(failure);
                            }
                        }
                    }
                },
                result -> result != null && result.outcome() == WarpMirrorOutcome.APPLIED);
    }

    private static float[] toFloatPositions(final WarpGrid grid, final float[] fallback) {
        final List<Point2> points = grid.controlPoints();
        if (points.size() * 2 != fallback.length) {
            return fallback;
        }
        final float[] out = new float[fallback.length];
        for (int i = 0; i < points.size(); i++) {
            final Point2 pt = points.get(i);
            out[i * 2] = pt.x();
            out[i * 2 + 1] = pt.y();
        }
        return out;
    }

    private static WarpGrid toWarpGrid(final int rows, final int columns, final float[] xyPositions) {
        final int pointCount = xyPositions.length / 2;
        final List<Point2> points = new ArrayList<>(pointCount);
        for (int i = 0; i < pointCount; i++) {
            points.add(new Point2(xyPositions[i * 2], xyPositions[i * 2 + 1]));
        }
        return new WarpGrid(rows, columns, false, points);
    }

    private static final class DetachedMirroredWarpDeformer implements WarpDeformer {
        private final DeformerId id;
        private final WarpGrid grid;

        private DetachedMirroredWarpDeformer(final DeformerId id, final WarpGrid grid) {
            this.id = Objects.requireNonNull(id, "id");
            this.grid = Objects.requireNonNull(grid, "grid");
        }

        @Override
        public DeformerId id() {
            return id;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        private static final IntSequence EMPTY_INT_SEQUENCE = new IntSequence() {
            @Override
            public int size() {
                return 0;
            }

            @Override
            public int get(final int index) {
                throw new IndexOutOfBoundsException(index);
            }
        };

        @Override
        public IntSequence parameters() {
            return EMPTY_INT_SEQUENCE;
        }

        @Override
        public WarpGrid grid() {
            return grid;
        }

        @Override
        public void replaceGrid(final WarpGrid grid) {
            throw new UnsupportedOperationException("Event Warp Deformer snapshots are read-only and host-detached.");
        }
    }

    private EditorUndoContribution contribution(
            final Capture before,
            final float[] proposed,
            final List<PreparedCompensation> compensations,
            final MutationState state) {
        return new EditorUndoContribution(
                "turboism.cubism.warp-mirror.write",
                before.binding().identity() + ":warp:" + before.root().id(),
                LABEL,
                (edit, label) -> admitUndo(edit, label, before.writableObjects()),
                () -> mutate(before, proposed, compensations, state),
                () -> state.applied,
                () -> restore(before),
                () -> restored(before),
                EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY));
    }

    private void mutate(
            final Capture before,
            final float[] proposed,
            final List<PreparedCompensation> compensations,
            final MutationState state) {
        try {
            writePositions(before.rootForm(), proposed);
            markFormUpdated(before.rootForm());
            markSourceUpdated(before.root().kind(), before.root().source());
            updateInstances(before.binding().source());
            for (PreparedCompensation compensation : compensations) {
                final DirectCompensation direct = compensation.direct();
                final FormState solved = solveCompensation(before, compensation);
                solved.write(resolver, direct.selectedForm());
                markFormUpdated(direct.selectedForm());
                markSourceUpdated(direct.object().kind(), direct.object().source());
                final FormState actual =
                        FormState.read(resolver, direct.object().kind(), direct.selectedForm());
                if (!solved.same(actual)) {
                    throw new IllegalStateException("live descendant Form readback mismatch: expected="
                            + solved.diagnostic() + ", actual=" + actual.diagnostic());
                }
            }
            if (!compensations.isEmpty()) {
                updateInstances(before.binding().source());
                final Map<String, float[]> corrections = new LinkedHashMap<>();
                state.maximumResidual = residual(before, corrections);
                List<PreparedCompensation> active = compensations;
                for (int pass = 0; pass < MAX_CORRECTION_PASSES && state.maximumResidual > MAX_RESIDUAL; pass++) {
                    final List<PreparedCompensation> corrected = applyCorrections(before, active, corrections);
                    if (corrected == null) {
                        break;
                    }
                    active = corrected;
                    updateInstances(before.binding().source());
                    corrections.clear();
                    state.maximumResidual = residual(before, corrections);
                }
                if (!Double.isFinite(state.maximumResidual) || state.maximumResidual > MAX_RESIDUAL) {
                    throw new UnsolvableCompensationException(
                            "Descendant compensation residual exceeds tolerance: residual="
                                    + state.maximumResidual
                                    + (lastResidualDetails.isEmpty() ? "" : " [" + lastResidualDetails + "]"));
                }
                state.compensatedCount = compensations.size();
            } else if (!before.evaluatedDescendants().isEmpty()) {
                observeDescendantFollow(before);
            }
            state.applied = samePositions(before.rootForm(), proposed);
            if (!state.applied) {
                throw new IllegalStateException("Warp Form readback did not match the proposal.");
            }
        } catch (UnsolvableCompensationException unsolvable) {
            state.failureCode = WarpMirrorBlockerCode.UNSOLVABLE_COMPENSATION;
            state.failureReason = unsolvable.getMessage();
            throw unsolvable;
        } catch (RuntimeException failure) {
            state.failureCode = WarpMirrorBlockerCode.WRITE_FAILED;
            state.failureReason = "A host write failed inside the mirror transaction: " + failure.getMessage();
            throw failure;
        }
    }

    /**
     * In-transaction half of descendant preservation. Runs after the parent grid write
     * and instance refresh, so {@code transformCanvasToLocal} on the parent already
     * reflects the mirrored lattice — the solve is the host evaluation's own inverse.
     * The candidate state is validated against a detached Form copy before the live
     * write, keeping a failed solve on the rollback path.
     */
    private FormState solveCompensation(final Capture before, final PreparedCompensation compensation) {
        final DirectCompensation direct = compensation.direct();
        final float[] local = inverseAndVerify(before.root().instance(), compensation.canvasTarget());
        final FormState state =
                switch (direct.object().kind()) {
                    case "ROTATION" ->
                        rotationCompensation(
                                direct,
                                compensation.baseline(),
                                local,
                                rotationProbeDelta(before.root().instance(), local[0], local[1]));
                    case ART_MESH, WARP ->
                        direct.originalSelectedState().withPositionDelta(compensation.baseline(), local);
                    default -> throw new IllegalStateException("Unsupported descendant evaluation representation");
                };
        final Object detached = detachedCopy(direct.selectedForm());
        if (detached == null || detached == direct.selectedForm()) {
            throw new IllegalStateException("descendant Form copy aliases live state");
        }
        state.write(resolver, detached);
        final FormState readback = FormState.read(resolver, direct.object().kind(), detached);
        if (!state.same(readback)) {
            throw new IllegalStateException("detached descendant Form readback mismatch: expected=" + state.diagnostic()
                    + ", actual=" + readback.diagnostic());
        }
        return state;
    }

    /**
     * Exact Rotation-descendant compensation matching the host evaluation model:
     * the evaluated frame is {@code (warped origin, stored.angle + probeDelta,
     * stored.scale, stored.reflects)} — scale and reflection pass through verbatim,
     * so preservation only needs the inverse-mapped origin plus an angle correction
     * equal to the change in the direction-probe delta between the old and new
     * parent lattice. {@code baseline[0]} holds the pre-write probe delta.
     */
    private static FormState rotationCompensation(
            final DirectCompensation direct,
            final float[] baseline,
            final float[] localOrigin,
            final float probeDeltaNew) {
        final FormState stored = direct.originalSelectedState();
        return new FormState(
                "ROTATION",
                new float[] {
                    stored.values()[0] + baseline[0] - probeDeltaNew, localOrigin[0], localOrigin[1], stored.values()[3]
                },
                stored.reflectX(),
                stored.reflectY());
    }

    /**
     * Replicates the host's rotation direction probe under a Warp parent: the signed
     * angle in degrees from the local probe direction (0,-0.1) to the warped image
     * of that direction at {@code (originX, originY)}, sampled through the live
     * evaluation transform. Degenerate zero-length images retry on the opposite
     * side and at shrinking probe scales, mirroring the native fallback loop.
     */
    private float rotationProbeDelta(final Object warpInstance, final float originX, final float originY) {
        float probeScale = 1.0f;
        for (int attempt = 0; attempt < 10; attempt++) {
            final float[] secant = probeSecant(warpInstance, originX, originY, probeScale, 1.0f);
            if (secant != null) {
                return probeAngleDegrees(secant);
            }
            final float[] negative = probeSecant(warpInstance, originX, originY, probeScale, -1.0f);
            if (negative != null) {
                return probeAngleDegrees(new float[] {-negative[0], -negative[1]});
            }
            probeScale *= 0.1f;
        }
        throw blocked(
                WarpMirrorBlockerCode.UNSOLVABLE_COMPENSATION,
                "The Rotation direction probe is degenerate under the parent Warp.");
    }

    private float[] probeSecant(
            final Object warpInstance,
            final float originX,
            final float originY,
            final float probeScale,
            final float side) {
        final float[] input = new float[] {
            originX,
            originY,
            originX + side * probeScale * ROTATION_PROBE_DIR_X,
            originY + side * probeScale * ROTATION_PROBE_DIR_Y
        };
        final float[] canvas = toCanvas(warpInstance, input);
        final float dx = canvas[2] - canvas[0];
        final float dy = canvas[3] - canvas[1];
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) {
            throw blocked(
                    WarpMirrorBlockerCode.UNSOLVABLE_COMPENSATION,
                    "The Rotation direction probe produced a non-finite direction.");
        }
        return (dx == 0f && dy == 0f) ? null : new float[] {dx, dy};
    }

    /** Signed angle in degrees from the probe direction to its warped image. */
    private static float probeAngleDegrees(final float[] secant) {
        final double cross = (double) ROTATION_PROBE_DIR_X * secant[1] - (double) ROTATION_PROBE_DIR_Y * secant[0];
        final double dot = (double) ROTATION_PROBE_DIR_X * secant[0] + (double) ROTATION_PROBE_DIR_Y * secant[1];
        return (float) Math.toDegrees(Math.atan2(cross, dot));
    }

    private void restore(final Capture before) {
        writePositions(before.rootForm(), before.rootOriginalPositions());
        markFormUpdated(before.rootForm());
        markSourceUpdated(before.root().kind(), before.root().source());
        for (DirectCompensation child : before.directCompensations()) {
            child.originalSelectedState().write(resolver, child.selectedForm());
            markFormUpdated(child.selectedForm());
            markSourceUpdated(child.object().kind(), child.object().source());
        }
        updateInstances(before.binding().source());
    }

    private boolean restored(final Capture before) {
        if (!samePositions(before.rootForm(), before.rootOriginalPositions())) return false;
        for (DirectCompensation child : before.directCompensations()) {
            if (!child.originalSelectedState().same(resolver, child.selectedForm())) return false;
        }
        return before.directCompensations().isEmpty() || residual(before) <= MAX_RESIDUAL;
    }

    private void admitUndo(final Object edit, final String label, final List<EditorNativeObjectSummary> writable) {
        EditorDeformerEvaluationSupport.runWithWarpSites(resolver, sites -> {
            final Set<Object> admitted = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            for (EditorNativeObjectSummary object : writable) {
                if (!admitted.add(object.source())) continue;
                final Object handler =
                        sites.parameterControllableSourceHandler().invoke(object.source());
                final Object undo = sites.parameterControllableHandlerCreateUndoForKeyformEdit()
                        .invoke(handler, label);
                final Object accepted = sites.undoAdd().invoke(edit, undo, Boolean.TRUE);
                if (!Boolean.TRUE.equals(accepted)) {
                    throw new IllegalStateException("Cubism rejected a Warp mirror Form Undo snapshot.");
                }
            }
        });
    }

    private Object currentForm(final EditorNativeObjectSummary object) {
        final Object form = EditorDeformerEvaluationSupport.withWarpSites(
                resolver,
                sites -> object.kind().equals("ART_MESH")
                        ? sites.artMeshCurrentKeyform().invoke(object.instance())
                        : sites.deformerCurrentKeyform().invoke(object.instance()));
        if (form == null) {
            throw blocked(
                    WarpMirrorBlockerCode.UNAVAILABLE, "The current keyform of " + object.id() + " is unavailable.");
        }
        return form;
    }

    /**
     * Fail-closed stored-keyform check: the form currently being edited must be one of the
     * object's own stored forms. An interpolated/temporary edit context is rejected rather
     * than written or auto-keyed.
     */
    private void requireStoredForm(final EditorNativeObjectSummary object, final Object form) {
        if (sourceForms(object).stream().noneMatch(stored -> stored == form)) {
            throw blocked(
                    WarpMirrorBlockerCode.NON_STORED_KEYFORM,
                    "The current form of " + object.id() + " is not a stored keyform "
                            + "(interpolated edit context).");
        }
    }

    private void requireSelectedDefaultUnlocked(
            final EditorNativeObjectSummary object, final Object selected, final boolean defaultLocked) {
        if (defaultLocked
                && selected
                        == EditorDeformerEvaluationSupport.withWarpSites(
                                resolver,
                                sites -> sites.parameterControllableSourceDefaultKeyForm()
                                        .invoke(object.source()))) {
            throw blocked(
                    WarpMirrorBlockerCode.TARGET_LOCKED,
                    "The current Form of " + object.id() + " aliases the locked default keyform.");
        }
    }

    private void requireDistinctSelectedForms(final Object rootForm, final List<DirectCompensation> direct) {
        final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        if (seen.put(rootForm, Boolean.TRUE) != null) {
            throw blocked(WarpMirrorBlockerCode.UNAVAILABLE, "Writable objects share the same selected native Form.");
        }
        for (DirectCompensation compensation : direct) {
            if (seen.put(compensation.selectedForm(), Boolean.TRUE) != null) {
                throw blocked(
                        WarpMirrorBlockerCode.UNAVAILABLE, "Writable objects share the same selected native Form.");
            }
        }
    }

    private boolean defaultKeyformLocked(final Object modelSource) {
        final Object value = EditorDeformerEvaluationSupport.withWarpSites(
                resolver, sites -> sites.modelSourceDefaultKeyformLocked().invoke(modelSource));
        if (!(value instanceof Boolean locked)) {
            throw new IllegalStateException("Editor default-keyform lock state is unavailable.");
        }
        return locked;
    }

    private List<?> sourceForms(final EditorNativeObjectSummary object) {
        return list(EditorDeformerEvaluationSupport.withWarpSites(resolver, sites -> switch (object.kind()) {
            case "ART_MESH" -> sites.artMeshSourceKeyforms().invoke(object.source());
            case "WARP" -> sites.warpSourceKeyforms().invoke(object.source());
            case "ROTATION" -> sites.rotationSourceKeyforms().invoke(object.source());
            default -> throw new IllegalStateException("Unsupported Editor object kind");
        }));
    }

    private Object calculatedForm(final Object instance) {
        final Object form = EditorDeformerEvaluationSupport.withWarpSites(
                resolver, sites -> sites.parameterControllableCalculatedForm().invoke(instance));
        if (form == null) throw new IllegalStateException("Calculated Form is unavailable.");
        return form;
    }

    private Evaluation evaluationState(final EditorNativeObjectSummary object, final Object calculated) {
        if (object.kind().equals("ROTATION")) {
            return new Evaluation(rotationReferenceCanvas(object.instance()));
        }
        return new Evaluation(positions(calculated, object.kind()));
    }

    private float[] rotationReferenceCanvas(final Object rotation) {
        final float[] local = new float[] {0f, 0f, 100f, 0f, 0f, 100f};
        final float[] canvas = new float[local.length];
        EditorDeformerEvaluationSupport.runWithWarpSites(
                resolver,
                sites ->
                        sites.deformerTransformLocalToCanvas().invoke(rotation, local, canvas, local.length / 2, 0, 2));
        return canvas;
    }

    /**
     * Rewrites every correctable direct descendant from the measured canvas error, then
     * re-solves against the current parent lattice. The next target is extrapolated through
     * the achieved/requested gain so a host evaluation that applies only part of the write
     * (glue snap, clamped vertex, partial-weight keyform) converges in one extra step.
     * The solve always derives from the original stored keyform, so passes never accumulate.
     *
     * @return the updated compensations, or {@code null} when nothing is correctable
     */
    private List<PreparedCompensation> applyCorrections(
            final Capture before,
            final List<PreparedCompensation> compensations,
            final Map<String, float[]> corrections) {
        final ArrayList<PreparedCompensation> updated = new ArrayList<>(compensations.size());
        boolean any = false;
        for (PreparedCompensation compensation : compensations) {
            final DirectCompensation direct = compensation.direct();
            final float[] delta = corrections.get(direct.object().id());
            final float[] requested = compensation.canvasTarget();
            if (direct.object().kind().equals(ROTATION) || delta == null || delta.length != requested.length) {
                updated.add(compensation);
                continue;
            }
            final float[] local = compensation.baseline();
            final float[] expected = direct.oldEvaluation().values();
            final float[] uncompensated = local.length == requested.length && expected.length == requested.length
                    ? toCanvas(before.root().instance(), local)
                    : null;
            final float[] target = requested.clone();
            for (int index = 0; index < target.length; index++) {
                if (uncompensated == null) {
                    target[index] = expected[index] + delta[index];
                    continue;
                }
                final double base = uncompensated[index];
                final double applied = (double) requested[index] - base;
                double gain = 1.0;
                if (Math.abs(applied) > GAIN_ESTIMATE_EPSILON) {
                    final double achieved = (double) expected[index] - delta[index] - base;
                    final double measured = achieved / applied;
                    if (measured >= MIN_CORRECTION_GAIN && measured <= MAX_CORRECTION_GAIN) {
                        gain = measured;
                    }
                }
                target[index] = (float) (base + ((double) expected[index] - base) / gain);
            }
            updated.add(new PreparedCompensation(direct, target, compensation.baseline()));
            any = true;
        }
        if (!any) {
            return null;
        }
        for (PreparedCompensation compensation : updated) {
            final DirectCompensation direct = compensation.direct();
            final FormState solved = solveCompensation(before, compensation);
            solved.write(resolver, direct.selectedForm());
            markFormUpdated(direct.selectedForm());
            markSourceUpdated(direct.object().kind(), direct.object().source());
            final FormState actual = FormState.read(resolver, direct.object().kind(), direct.selectedForm());
            if (!solved.same(actual)) {
                throw new IllegalStateException("live descendant Form readback mismatch: expected="
                        + solved.diagnostic() + ", actual=" + actual.diagnostic());
            }
        }
        return List.copyOf(updated);
    }

    private double residual(final Capture before) {
        return residual(before, null);
    }

    /**
     * Measures the canvas residual of every captured descendant.
     *
     * @param corrections optional receiver for the per-vertex canvas error, keyed by object id
     */
    private double residual(final Capture before, final Map<String, float[]> corrections) {
        updateInstances(before.binding().source());
        double maximum = 0.0;
        final StringBuilder details = new StringBuilder();
        for (EvaluatedState value : before.evaluatedDescendants()) {
            final float[] expected = value.evaluation().values();
            final float[] after = evaluationState(
                            value.object(), calculatedForm(value.object().instance()))
                    .values();
            if (expected.length != after.length) {
                LOGGER.log(
                        System.Logger.Level.ERROR,
                        "Warp mirror native readback length mismatch: id="
                                + value.object().id() + ", kind="
                                + value.object().kind());
                return Double.POSITIVE_INFINITY;
            }
            final float[] objectDelta = new float[expected.length];
            double objectResidual = 0.0;
            int worstIndex = -1;
            double worstDx = 0.0;
            double worstDy = 0.0;
            for (int index = 0; index < expected.length; index += 2) {
                final double dx = (double) expected[index] - after[index];
                final double dy = (double) expected[index + 1] - after[index + 1];
                objectDelta[index] = (float) dx;
                objectDelta[index + 1] = (float) dy;
                final double measured = Math.hypot(dx, dy);
                final double distance = Double.isFinite(measured) ? measured : Double.POSITIVE_INFINITY;
                if (distance > objectResidual) {
                    objectResidual = distance;
                    worstIndex = index / 2;
                    worstDx = dx;
                    worstDy = dy;
                }
            }
            if (corrections != null && objectResidual > MAX_RESIDUAL) {
                corrections.put(value.object().id(), objectDelta);
            }
            maximum = Math.max(maximum, objectResidual);
            if (objectResidual > MAX_RESIDUAL) {
                LOGGER.log(
                        System.Logger.Level.ERROR,
                        "Warp mirror native readback residual: id="
                                + value.object().id()
                                + ", kind=" + value.object().kind() + ", residual=" + objectResidual
                                + ", worstPoint=" + worstIndex
                                + ", dx=" + worstDx + ", dy=" + worstDy);
                if (details.length() < 400) {
                    if (details.length() > 0) details.append("; ");
                    details.append(value.object().kind())
                            .append(':')
                            .append(value.object().id())
                            .append('=')
                            .append(String.format(java.util.Locale.ROOT, "%.4f", objectResidual))
                            .append("@p")
                            .append(worstIndex)
                            .append(String.format(java.util.Locale.ROOT, "(dx=%.4f,dy=%.4f)", worstDx, worstDy));
                }
            }
        }
        lastResidualDetails = details.toString();
        return maximum;
    }

    /**
     * No-preservation observation: re-evaluates every captured descendant after the
     * parent mirror and logs how far its canvas geometry moved. Movement is expected
     * here — preservation is off — so the measurement is debug-only evidence for
     * the validation probe and never fails the transaction.
     */
    private void observeDescendantFollow(final Capture before) {
        updateInstances(before.binding().source());
        double maximum = 0.0;
        int compared = 0;
        for (EvaluatedState value : before.evaluatedDescendants()) {
            final float[] expected = value.evaluation().values();
            final float[] after;
            try {
                after = evaluationState(
                                value.object(), calculatedForm(value.object().instance()))
                        .values();
            } catch (RuntimeException failure) {
                LOGGER.log(
                        System.Logger.Level.WARNING,
                        "Warp mirror follow readback failed: id="
                                + value.object().id()
                                + ", kind=" + value.object().kind()
                                + ", cause=" + failure.getMessage());
                continue;
            }
            if (expected.length != after.length) {
                LOGGER.log(
                        System.Logger.Level.WARNING,
                        "Warp mirror follow readback length mismatch: id="
                                + value.object().id() + ", kind="
                                + value.object().kind());
                continue;
            }
            double objectDelta = 0.0;
            for (int index = 0; index < expected.length; index += 2) {
                objectDelta = Math.max(
                        objectDelta,
                        Math.hypot(
                                (double) after[index] - expected[index],
                                (double) after[index + 1] - expected[index + 1]));
            }
            compared++;
            maximum = Math.max(maximum, objectDelta);
            LOGGER.log(
                    System.Logger.Level.DEBUG,
                    "Warp mirror descendant follow: id=" + value.object().id()
                            + ", kind=" + value.object().kind()
                            + ", delta=" + objectDelta);
        }
        LOGGER.log(
                System.Logger.Level.DEBUG,
                "Warp mirror descendant follow summary: target=" + before.root().id() + ", compared=" + compared
                        + ", maxDelta=" + maximum);
    }

    /**
     * Inverse-maps canvas positions into the parent Warp's local lattice through the
     * Warp instance's own {@code transformCanvasToLocal} — the exact inverse of the
     * evaluation pipeline (the host internally selects the quad {@code CGridTransform}
     * or the bezier {@code jp.noids} grid transform). The result is verified by a
     * forward {@code transformLocalToCanvas} round trip through the same live
     * evaluation, so an unreliable inverse is rejected rather than written.
     */
    private float[] inverseAndVerify(final Object targetInstance, final float[] canvas) {
        final float[] input = canvas.clone();
        final float[] local = new float[input.length];
        EditorDeformerEvaluationSupport.runWithWarpSites(
                resolver,
                sites -> sites.deformerTransformCanvasToLocal()
                        .invoke(targetInstance, input, local, input.length / POINT_STRIDE, POINT_OFFSET, POINT_STRIDE));
        for (float coordinate : local) {
            if (!Float.isFinite(coordinate)) {
                throw blocked(
                        WarpMirrorBlockerCode.UNSOLVABLE_COMPENSATION,
                        "The native canvas-to-local transform produced a non-finite local point.");
            }
        }
        final float[] roundTrip = toCanvas(targetInstance, local);
        for (int index = POINT_OFFSET; index < input.length; index += POINT_STRIDE) {
            final double distance =
                    Math.hypot(roundTrip[index] - input[index], roundTrip[index + 1] - input[index + 1]);
            if (!Double.isFinite(distance) || distance > MAX_RESIDUAL) {
                throw blocked(
                        WarpMirrorBlockerCode.UNSOLVABLE_COMPENSATION,
                        "The certified native Warp inverse exceeds the preservation tolerance.");
            }
        }
        return local;
    }

    private float[] toCanvas(final Object targetInstance, final float[] local) {
        final float[] canvas = new float[local.length];
        EditorDeformerEvaluationSupport.runWithWarpSites(
                resolver,
                sites -> sites.deformerTransformLocalToCanvas()
                        .invoke(
                                targetInstance,
                                local.clone(),
                                canvas,
                                local.length / POINT_STRIDE,
                                POINT_OFFSET,
                                POINT_STRIDE));
        return canvas;
    }

    /**
     * Performs index by id on the active editor adapter.
     *
     * @param all all
     * @return index by id result
     */
    public static Map<String, EditorNativeObjectSummary> indexById(final List<EditorNativeObjectSummary> all) {
        final int capacity = Math.max(16, (int) (all.size() / 0.75f) + 1);
        final HashMap<String, EditorNativeObjectSummary> byId = new HashMap<>(capacity);
        for (EditorNativeObjectSummary object : all) {
            byId.putIfAbsent(object.id(), object);
        }
        return byId;
    }

    /**
     * Performs ancestors on the active editor adapter.
     *
     * @param all all
     * @param root root
     * @return ancestors result
     */
    public static List<EditorNativeObjectSummary> ancestors(
            final List<EditorNativeObjectSummary> all, final EditorNativeObjectSummary root) {
        return ancestors(indexById(all), root);
    }

    /**
     * Performs ancestors on the active editor adapter.
     *
     * @param byId by id
     * @param root root
     * @return ancestors result
     */
    public static List<EditorNativeObjectSummary> ancestors(
            final Map<String, EditorNativeObjectSummary> byId, final EditorNativeObjectSummary root) {
        final ArrayList<EditorNativeObjectSummary> result = new ArrayList<>();
        final HashSet<EditorNativeObjectSummary> visited = new HashSet<>();
        String targetId = root.targetDeformerId();
        while (targetId != null && !targetId.isBlank()) {
            final EditorNativeObjectSummary ancestor = byId.get(targetId);
            if (ancestor == null) {
                throw blocked(
                        WarpMirrorBlockerCode.UNAVAILABLE, "The Warp parent-deformer context could not be resolved.");
            }
            if (!ancestor.kind().equals("WARP") && !ancestor.kind().equals("ROTATION")) {
                throw blocked(
                        WarpMirrorBlockerCode.UNAVAILABLE,
                        "The Warp parent context contains an unsupported object kind.");
            }
            if (!visited.add(ancestor)) {
                throw blocked(WarpMirrorBlockerCode.UNAVAILABLE, "The Warp parent-deformer context is cyclic.");
            }
            result.add(ancestor);
            targetId = ancestor.targetDeformerId();
        }
        return List.copyOf(result);
    }

    /**
     * Performs descendants on the active editor adapter.
     *
     * @param all all
     * @param rootId root id
     * @return descendants result
     */
    public static List<EditorNativeObjectSummary> descendants(
            final List<EditorNativeObjectSummary> all, final String rootId) {
        Objects.requireNonNull(rootId, "rootId");
        final HashMap<String, List<EditorNativeObjectSummary>> childrenByParent = new HashMap<>();
        for (EditorNativeObjectSummary object : all) {
            final String parentId = object.targetDeformerId();
            if (parentId == null || object.id().equals(rootId)) {
                continue;
            }
            childrenByParent
                    .computeIfAbsent(parentId, ignored -> new ArrayList<>())
                    .add(object);
        }

        final ArrayList<EditorNativeObjectSummary> result = new ArrayList<>();
        final ArrayDeque<String> queue = new ArrayDeque<>();
        final HashSet<String> expandedParents = new HashSet<>();
        final HashSet<EditorNativeObjectSummary> seen = new HashSet<>();
        queue.add(rootId);
        expandedParents.add(rootId);
        while (!queue.isEmpty()) {
            final List<EditorNativeObjectSummary> children = childrenByParent.get(queue.removeFirst());
            if (children == null) {
                continue;
            }
            for (EditorNativeObjectSummary child : children) {
                if (seen.add(child)) {
                    result.add(child);
                }
                if (expandedParents.add(child.id())) {
                    queue.addLast(child.id());
                }
            }
        }
        return List.copyOf(result);
    }

    private static List<EditorNativeObjectSummary> writable(
            final EditorNativeObjectSummary root, final List<DirectCompensation> direct) {
        final ArrayList<EditorNativeObjectSummary> values = new ArrayList<>();
        values.add(root);
        direct.forEach(value -> values.add(value.object()));
        return List.copyOf(values);
    }

    private float[] positions(final Object form, final String kind) {
        return ((float[]) EditorDeformerEvaluationSupport.withWarpSites(
                        resolver,
                        sites -> kind.equals("ART_MESH")
                                ? sites.artMeshFormPositions().invoke(form)
                                : sites.warpFormPositions().invoke(form)))
                .clone();
    }

    private void writePositions(final Object form, final float[] positions) {
        EditorDeformerEvaluationSupport.runWithWarpSites(
                resolver, sites -> sites.warpFormSetPositions().invoke(form, positions.clone()));
    }

    /**
     * Publishes one keyform write to the host form edit version.
     * Native point editing calls this for every positions write; version-keyed
     * interpolation, glue, and affecter caches keep pre-write geometry without it.
     */
    private void markFormUpdated(final Object form) {
        EditorDeformerEvaluationSupport.runWithWarpSites(
                resolver, sites -> sites.formSetUpdated().invoke(form));
    }

    /**
     * Publishes one deformer keyform write to the deformer source update version.
     * ArtMesh sources do not carry this counter; their native edit path only marks
     * the form itself.
     */
    private void markSourceUpdated(final String kind, final Object source) {
        if (!kind.equals(ART_MESH)) {
            EditorDeformerEvaluationSupport.runWithWarpSites(
                    resolver, sites -> sites.deformerSourceSetUpdatedFlag().invoke(source));
        }
    }

    private boolean samePositions(final Object form, final float[] expected) {
        return sameBits(positions(form, "WARP"), expected);
    }

    /**
     * Requests a native model-instance refresh that cannot be coalesced away.
     * The mirror writes several keyforms inside one edit group; the duplicate-token
     * coalescer would otherwise drop every update after the first and hide the
     * descendant compensation from the residual check.
     */
    private void updateInstances(final Object source) {
        ModelInstanceCoalesceBridge.invalidateCurrentThread();
        EditorDeformerEvaluationSupport.runWithWarpSites(
                resolver, sites -> sites.modelSourceUpdateInstances().invoke(source));
    }

    private Object detachedCopy(final Object value) {
        return EditorDeformerEvaluationSupport.withWarpSites(
                resolver, sites -> sites.copyHelperCopy().invokeStatic(value, null, Integer.valueOf(1), null));
    }

    private static boolean nearlyEqual(final float[] left, final float[] right) {
        if (left.length != right.length) return false;
        for (int index = 0; index < left.length; index++) {
            if (Math.abs(left[index] - right[index]) > ALREADY_SYNCED_EPSILON) return false;
        }
        return true;
    }

    private static boolean sameBits(final float[] left, final float[] right) {
        if (left.length != right.length) return false;
        for (int index = 0; index < left.length; index++) {
            if (Float.floatToRawIntBits(left[index]) != Float.floatToRawIntBits(right[index])) {
                return false;
            }
        }
        return true;
    }

    private static int number(final Object value) {
        return ((Number) value).intValue();
    }

    private static List<?> list(final Object value) {
        if (value instanceof List<?> list) return list;
        if (value instanceof Iterable<?> iterable) {
            final ArrayList<Object> result = new ArrayList<>();
            iterable.forEach(result::add);
            return result;
        }
        throw new IllegalStateException("Expected Editor list value.");
    }

    private static void logPreflightFailure(final String step, final RuntimeException failure) {
        LOGGER.log(
                System.Logger.Level.ERROR,
                "Warp mirror preservation preflight failed at internal step " + step,
                failure);
    }

    private static WarpMirrorResult blockedResult(final WarpMirrorBlockerCode code, final String reason) {
        return WarpMirrorResult.blocked(List.of(new WarpMirrorBlocker(code, reason)));
    }

    private static BlockedException blocked(final WarpMirrorBlockerCode code, final String reason) {
        return new BlockedException(new WarpMirrorBlocker(code, reason));
    }

    private static BlockedException blocked(
            final WarpMirrorBlockerCode code, final String target, final String reason) {
        return new BlockedException(new WarpMirrorBlocker(code, target + ": " + reason));
    }

    /** Typed pre-write rejection mapped to {@link WarpMirrorResult#blocked}. */
    public static final class BlockedException extends RuntimeException {
        /** Blocker. */
        private final WarpMirrorBlocker blocker;

        BlockedException(final WarpMirrorBlocker blocker) {
            super(Objects.requireNonNull(blocker, "blocker").reason());
            this.blocker = blocker;
        }

        WarpMirrorBlocker blocker() {
            return blocker;
        }
    }

    /** Marks a post-write preservation failure so rollback maps to UNSOLVABLE_COMPENSATION. */
    private static final class UnsolvableCompensationException extends IllegalStateException {
        UnsolvableCompensationException(final String message) {
            super(message);
        }
    }

    /**
     * Native binding for a warp mirror operation on the active editor adapter.
     *
     * @param identity identity
     * @param generation generation
     * @param source source
     * @param model model
     */
    public record NativeBinding(String identity, long generation, Object source, Object model) {
        /**
         * Creates a new native binding instance.
         *
         * @param identity identity
         * @param generation generation
         * @param source source
         * @param model model
         */
        public NativeBinding {
            Objects.requireNonNull(identity, "identity");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(model, "model");
        }
    }

    private record Capture(
            NativeBinding binding,
            EditorNativeObjectSummary root,
            Object rootForm,
            float[] rootOriginalPositions,
            int inputRows,
            int inputColumns,
            List<EditorNativeObjectSummary> descendants,
            List<EvaluatedState> evaluatedDescendants,
            List<DirectCompensation> directCompensations,
            List<EditorNativeObjectSummary> writableObjects) {}

    private record DirectCompensation(
            EditorNativeObjectSummary object,
            Object selectedForm,
            FormState originalSelectedState,
            Evaluation oldEvaluation) {}

    private record PreparedCompensation(DirectCompensation direct, float[] canvasTarget, float[] baseline) {
        PreparedCompensation {
            canvasTarget = canvasTarget.clone();
            baseline = baseline.clone();
        }
    }

    private record EvaluatedState(EditorNativeObjectSummary object, Evaluation evaluation) {}

    private record Evaluation(float[] values) {
        Evaluation {
            values = values.clone();
        }
    }

    private static final class MutationState {
        boolean applied;
        int compensatedCount;
        double maximumResidual;
        WarpMirrorBlockerCode failureCode = WarpMirrorBlockerCode.WRITE_FAILED;
        String failureReason = "The mirror transaction was rolled back.";
    }

    /**
     * Writable state of one native Form: flat positions for ArtMesh/Warp, or the
     * similarity tuple (angle, origin, scale, reflections) for Rotation deformers.
     */
    private record FormState(String kind, float[] values, boolean reflectX, boolean reflectY) {
        FormState {
            values = values.clone();
        }

        static FormState read(final VerifiedMemberResolver resolver, final String kind, final Object form) {
            return EditorDeformerEvaluationSupport.withWarpSites(resolver, sites -> switch (kind) {
                case "ART_MESH" ->
                    new FormState(kind, ((float[]) sites.artMeshFormPositions().invoke(form)).clone(), false, false);
                case "WARP" ->
                    new FormState(kind, ((float[]) sites.warpFormPositions().invoke(form)).clone(), false, false);
                case "ROTATION" ->
                    new FormState(
                            kind,
                            new float[] {
                                ((Number) sites.rotationFormAngle().invoke(form)).floatValue(),
                                ((Number) sites.rotationFormOriginX().invoke(form)).floatValue(),
                                ((Number) sites.rotationFormOriginY().invoke(form)).floatValue(),
                                ((Number) sites.rotationFormScale().invoke(form)).floatValue()
                            },
                            Boolean.TRUE.equals(sites.rotationFormReflectX().invoke(form)),
                            Boolean.TRUE.equals(sites.rotationFormReflectY().invoke(form)));
                default -> throw new IllegalStateException("Unsupported Form kind: " + kind);
            });
        }

        /** Preserves offsets from the stored keyform that the host adds during interpolation. */
        FormState withPositionDelta(final float[] before, final float[] after) {
            final float[] compensated = new float[values.length];
            for (int index = 0; index < values.length; index++) {
                compensated[index] = (float) (values[index] + ((double) after[index] - before[index]));
                if (!Float.isFinite(compensated[index])) {
                    throw new UnsolvableCompensationException(
                            "Descendant compensation exceeds the keyform coordinate range.");
                }
            }
            return new FormState(kind, compensated, reflectX, reflectY);
        }

        void write(final VerifiedMemberResolver resolver, final Object form) {
            EditorDeformerEvaluationSupport.runWithWarpSites(resolver, sites -> {
                switch (kind) {
                    case "ART_MESH" -> sites.artMeshFormSetPositions().invoke(form, values.clone());
                    case "WARP" -> sites.warpFormSetPositions().invoke(form, values.clone());
                    case "ROTATION" -> {
                        sites.rotationFormSetAngle().invoke(form, values[0]);
                        sites.rotationFormSetOriginX().invoke(form, values[1]);
                        sites.rotationFormSetOriginY().invoke(form, values[2]);
                        sites.rotationFormSetScale().invoke(form, values[3]);
                        sites.rotationFormSetReflectX().invoke(form, reflectX);
                        sites.rotationFormSetReflectY().invoke(form, reflectY);
                    }
                    default -> throw new IllegalStateException("Unsupported Form kind: " + kind);
                }
            });
        }

        boolean same(final VerifiedMemberResolver resolver, final Object form) {
            return same(read(resolver, kind, form));
        }

        boolean same(final FormState other) {
            if (reflectX != other.reflectX || reflectY != other.reflectY || values.length != other.values.length) {
                return false;
            }
            if (!kind.equals("ROTATION")) {
                return sameBits(values, other.values);
            }
            // The host may normalize a written Rotation angle; ±360 wraps are
            // evaluation-equivalent, everything else must match bit-for-bit.
            double wrapped = (values[0] - other.values[0]) % 360.0;
            if (wrapped > 180.0) wrapped -= 360.0;
            if (wrapped < -180.0) wrapped += 360.0;
            if (Math.abs(wrapped) > 0.001) return false;
            for (int index = 1; index < values.length; index++) {
                if (Float.floatToRawIntBits(values[index]) != Float.floatToRawIntBits(other.values[index])) {
                    return false;
                }
            }
            return true;
        }

        String diagnostic() {
            return "kind=" + kind + ",values=" + java.util.Arrays.toString(values) + ",reflectX=" + reflectX
                    + ",reflectY=" + reflectY;
        }
    }
}
