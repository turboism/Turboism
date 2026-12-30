package dev.turboism.plugin.rotationchainikfk;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationChainPoseService;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationDeformers;
import dev.turboism.sdk.cubism.model.RotationEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageError;
import dev.turboism.sdk.storage.StorageErrorCode;
import dev.turboism.sdk.storage.StorageMutationResult;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * In-memory test harness backing the real SDK {@link RotationChainPoseService#forModel} solver,
 * transaction Undo/dry-run tracking, virtual-bone transforms, plugin storage, and UI host
 * recording.
 */
final class RotationChainTestFixtures {

    private RotationChainTestFixtures() {}

    @FunctionalInterface
    interface PointTransform {
        Point2 apply(Point2 local);
    }

    static final class RigHarness {
        final String modelGuid;
        final Map<DeformerId, FakeNode> nodes = new LinkedHashMap<>();
        final Map<ParameterId, FakeParameter> parameters = new LinkedHashMap<>();
        final FakeTransactionService tx = new FakeTransactionService(this);
        final CubismModel model;
        final RotationChainPoseService poseService;
        final AtomicInteger deformersAllCalls = new AtomicInteger();
        final AtomicInteger deformerFindCalls = new AtomicInteger();
        final AtomicInteger rotationDeformerFindCalls = new AtomicInteger();
        final AtomicInteger rotationFindInsideReadScopeCalls = new AtomicInteger();
        final AtomicInteger parametersAllCalls = new AtomicInteger();
        final AtomicInteger openReadScopeCalls = new AtomicInteger();
        final AtomicInteger activeReadScopes = new AtomicInteger();
        final AtomicInteger modelUpdateCount = new AtomicInteger();
        final AtomicInteger replaceFormCount = new AtomicInteger();
        boolean modelDefaultKeyformLocked;

        RigHarness() {
            this("model-test-guid");
        }

        RigHarness(final String modelGuid) {
            this.modelGuid = modelGuid;
            this.model = createModelProxy();
            this.poseService = RotationChainPoseService.forModel(model, tx);
        }

        FakeParameter addParameter(final String id, final float value) {
            final FakeParameter p = new FakeParameter(new ParameterId(id), value);
            parameters.put(p.id, p);
            return p;
        }

        FakeRotation addRotation(
                final String id,
                final String parentId,
                final float angle,
                final float ox,
                final float oy,
                final float scale,
                final boolean locked) {
            final FakeRotation r = new FakeRotation(
                    this,
                    new DeformerId(id),
                    parentId == null ? null : new DeformerId(parentId),
                    new RotationDeformerForm(angle, ox, oy, scale, false, false),
                    locked);
            nodes.put(r.id, r);
            return r;
        }

        FakeWarp addWarp(final String id, final String parentId, final boolean locked, final PointTransform transform) {
            final FakeWarp w = new FakeWarp(
                    this, new DeformerId(id), parentId == null ? null : new DeformerId(parentId), locked, transform);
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
            for (int iter = 0; iter < 14; iter++) {
                final Point2 cur = localToCanvas(node, new Point2((float) lx, (float) ly));
                final double rx = canvas.x() - cur.x();
                final double ry = canvas.y() - cur.y();
                if (Math.hypot(rx, ry) < 1e-6) {
                    break;
                }
                final double h = 1e-3;
                final Point2 px = localToCanvas(node, new Point2((float) (lx + h), (float) ly));
                final Point2 py = localToCanvas(node, new Point2((float) lx, (float) (ly + h)));
                final double a = (px.x() - cur.x()) / h;
                final double b = (py.x() - cur.x()) / h;
                final double c = (px.y() - cur.y()) / h;
                final double d = (py.y() - cur.y()) / h;
                final double det = a * d - b * c;
                if (Math.abs(det) < 1e-12) {
                    break;
                }
                lx += (d * rx - b * ry) / det;
                ly += (-c * rx + a * ry) / det;
            }
            return new Point2((float) lx, (float) ly);
        }

        Map<DeformerId, RotationDeformerForm> snapshotForms() {
            final Map<DeformerId, RotationDeformerForm> snap = new LinkedHashMap<>();
            for (final FakeNode n : nodes.values()) {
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
                            deformersAllCalls.incrementAndGet();
                            yield nodes.values().stream().map(FakeNode::proxy).toList();
                        }
                        case "find" -> {
                            deformerFindCalls.incrementAndGet();
                            final FakeNode found = nodes.get(args[0]);
                            if (found == null) {
                                throw new NoSuchElementException("Deformer not found: " + args[0]);
                            }
                            yield found.proxy();
                        }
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
                            rotationDeformerFindCalls.incrementAndGet();
                            if (activeReadScopes.get() > 0) {
                                rotationFindInsideReadScopeCalls.incrementAndGet();
                            }
                            final FakeNode found = nodes.get(args[0]);
                            if (!(found instanceof FakeRotation r)) {
                                throw new NoSuchElementException("RotationDeformer not found: " + args[0]);
                            }
                            yield r.proxy();
                        }
                        default -> throw new UnsupportedOperationException("RotationDeformers." + method.getName());
                    });
            final Parameters params = (Parameters) Proxy.newProxyInstance(
                    Parameters.class.getClassLoader(),
                    new Class<?>[] {Parameters.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "all" -> {
                            parametersAllCalls.incrementAndGet();
                            yield parameters.values().stream().map(p -> p.proxy).toList();
                        }
                        case "find" -> {
                            final FakeParameter p = parameters.get(args[0]);
                            if (p == null) {
                                throw new NoSuchElementException("Parameter not found: " + args[0]);
                            }
                            yield p.proxy;
                        }
                        default -> throw new UnsupportedOperationException("Parameters." + method.getName());
                    });
            return (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new ModelId(modelGuid);
                        case "name" -> modelGuid;
                        case "deformers" -> deformers;
                        case "rotationDeformers" -> rotations;
                        case "parameters" -> params;
                        case "defaultKeyformLocked" -> modelDefaultKeyformLocked;
                        case "openReadScope" -> {
                            openReadScopeCalls.incrementAndGet();
                            activeReadScopes.incrementAndGet();
                            final java.util.concurrent.atomic.AtomicBoolean closed =
                                    new java.util.concurrent.atomic.AtomicBoolean();
                            yield (CubismModel.ReadScope) () -> {
                                if (closed.compareAndSet(false, true)) {
                                    activeReadScopes.decrementAndGet();
                                }
                            };
                        }
                        case "update" -> {
                            modelUpdateCount.incrementAndGet();
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException("CubismModel." + method.getName());
                    });
        }
    }

    static final class FakeParameter {
        final ParameterId id;
        float value;
        final Parameter proxy;

        FakeParameter(final ParameterId id, final float value) {
            this.id = id;
            this.value = value;
            this.proxy = (Parameter) Proxy.newProxyInstance(
                    Parameter.class.getClassLoader(),
                    new Class<?>[] {Parameter.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "guid" -> id.value();
                        case "getValue" -> this.value;
                        case "setValue" -> {
                            this.value = (Float) a[0];
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException("Parameter." + m.getName());
                    });
        }
    }

    abstract static class FakeNode {
        final RigHarness rig;
        final DeformerId id;
        DeformerId parentId;
        boolean locked;

        FakeNode(final RigHarness rig, final DeformerId id, final DeformerId parentId, final boolean locked) {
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
                final RigHarness rig,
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
                        case "parentDeformerId" -> Optional.ofNullable(this.parentId);
                        case "locked", "isLocked", "lockedInHierarchy" -> isEffectivelyLocked();
                        case "transformLocalToCanvas" -> rig.localToCanvas(this, (Point2) a[0]);
                        case "transformCanvasToLocal" -> rig.canvasToLocal(this, (Point2) a[0]);
                        case "equals" -> p == a[0];
                        case "hashCode" -> System.identityHashCode(p);
                        case "toString" -> "FakeWarp[" + id.value() + "]";
                        default -> throw new UnsupportedOperationException("WarpDeformer." + m.getName());
                    });
        }

        private boolean isEffectivelyLocked() {
            FakeNode cur = this;
            final Set<DeformerId> seen = new HashSet<>();
            while (cur != null && seen.add(cur.id)) {
                if (cur.locked) {
                    return true;
                }
                cur = cur.parentId == null ? null : rig.nodes.get(cur.parentId);
            }
            return false;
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
        boolean currentKeyformIsDefault;
        RotationAuthoringSnapshot ordinarySnapshot;
        final Map<String, RotationDeformerForm> ordinaryFormsByGuid = new LinkedHashMap<>();
        final RotationDeformer proxy;

        FakeRotation(
                final RigHarness rig,
                final DeformerId id,
                final DeformerId parentId,
                final RotationDeformerForm initialForm,
                final boolean locked) {
            super(rig, id, parentId, locked);
            this.form = initialForm;
            this.proxy = (RotationDeformer) Proxy.newProxyInstance(
                    RotationDeformer.class.getClassLoader(),
                    new Class<?>[] {RotationDeformer.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "name" -> id.value();
                        case "parentDeformerId" -> Optional.ofNullable(this.parentId);
                        case "locked", "isLocked" -> this.locked;
                        case "lockedInHierarchy" -> isEffectivelyLocked();
                        case "baseAngle" -> this.baseAngle;
                        case "form" -> this.form;
                        case "replaceForm" -> {
                            rig.replaceFormCount.incrementAndGet();
                            this.form = (RotationDeformerForm) a[0];
                            yield null;
                        }
                        case "transformLocalToCanvas" -> rig.localToCanvas(this, (Point2) a[0]);
                        case "transformCanvasToLocal" -> rig.canvasToLocal(this, (Point2) a[0]);
                        case "evaluationSnapshot" ->
                            new RotationEvaluationSnapshot(
                                    id,
                                    id.value(),
                                    this.baseAngle,
                                    this.form,
                                    this.form,
                                    Optional.empty(),
                                    this.currentKeyformIsDefault,
                                    this.defaultKeyformLocked,
                                    false,
                                    false);
                        case "authoringSnapshot" -> {
                            if (this.ordinarySnapshot == null) {
                                throw new UnsupportedOperationException("No ordinary snapshot configured");
                            }
                            yield this.ordinarySnapshot;
                        }
                        case "setOrdinaryKeyformForms" -> {
                            @SuppressWarnings("unchecked")
                            final List<dev.turboism.sdk.cubism.model.RotationKeyformForm> edits =
                                    (List<dev.turboism.sdk.cubism.model.RotationKeyformForm>) a[1];
                            for (final dev.turboism.sdk.cubism.model.RotationKeyformForm edit : edits) {
                                ordinaryFormsByGuid.put(edit.formGuid(), edit.value());
                                this.form = edit.value();
                            }
                            yield null;
                        }
                        case "equals" -> p == a[0];
                        case "hashCode" -> System.identityHashCode(p);
                        case "toString" -> "FakeRotation[" + id.value() + "]";
                        default -> throw new UnsupportedOperationException("RotationDeformer." + m.getName());
                    });
        }

        void configureOrdinaryKeyform(
                final String paramGuid, final float keyValue, final String formGuid, final boolean defaultKey) {
            final RotationAuthoringSnapshot.Axis axis = new RotationAuthoringSnapshot.Axis(
                    paramGuid, new ParameterId(paramGuid), -30.0f, 0.0f, 30.0f, List.of(-30.0f, 0.0f, 30.0f));
            final RotationAuthoringSnapshot.Cell cell = new RotationAuthoringSnapshot.Cell(
                    formGuid, List.of(new RotationAuthoringSnapshot.Coordinate(paramGuid, keyValue)));
            final RotationAuthoringSnapshot.Form storedForm =
                    new RotationAuthoringSnapshot.Form(formGuid, this.form, Optional.empty());
            this.ordinarySnapshot = new RotationAuthoringSnapshot(
                    id, id.value(), this.baseAngle, List.of(axis), List.of(cell), List.of(storedForm));
            this.ordinaryFormsByGuid.put(formGuid, this.form);
        }

        private boolean isEffectivelyLocked() {
            FakeNode cur = this;
            final Set<DeformerId> seen = new HashSet<>();
            while (cur != null && seen.add(cur.id)) {
                if (cur.locked) {
                    return true;
                }
                cur = cur.parentId == null ? null : rig.nodes.get(cur.parentId);
            }
            return false;
        }

        @Override
        Point2 applySelf(final Point2 local) {
            final double rad = Math.toRadians(baseAngle + form.angle());
            final double c = Math.cos(rad);
            final double s = Math.sin(rad);
            final double sx = local.x() * form.scale();
            final double sy = local.y() * form.scale();
            return new Point2((float) (form.origin().x() + c * sx - s * sy), (float)
                    (form.origin().y() + s * sx + c * sy));
        }

        @Override
        Deformer proxy() {
            return proxy;
        }
    }

    static final class FakeTransactionService implements AuthoringTransactionService {
        final RigHarness rig;
        final List<String> undoStack = new ArrayList<>();
        final AtomicInteger dryRunCount = new AtomicInteger();
        long seq;

        FakeTransactionService(final RigHarness rig) {
            this.rig = rig;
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
                undoStack.add(options.label());
                final long id = ++seq;
                return AuthoringTransactionResult.committed(
                        value,
                        new AuthoringTransactionReceipt(
                                "tx-" + id, options.label(), beforeHist, history(id), Optional.of("history-" + id)));
            } catch (final Exception failure) {
                rig.restoreForms(before);
                final String rawDiag = "rolled-back:" + failure.getClass().getSimpleName();
                final String diag = rawDiag.length() > 120 ? rawDiag.substring(0, 120) : rawDiag;
                return AuthoringTransactionResult.rolledBack(
                        new AuthoringTransactionReceipt(
                                "tx-rb-" + (++seq), options.label(), beforeHist, beforeHist, Optional.empty()),
                        diag);
            }
        }

        @Override
        public <T> AuthoringTransactionResult<T> executeDryRun(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            dryRunCount.incrementAndGet();
            final Map<DeformerId, RotationDeformerForm> before = rig.snapshotForms();
            final HistorySnapshot beforeHist = history(seq);
            try {
                final T value = work.run();
                rig.restoreForms(before);
                return AuthoringTransactionResult.noChange(
                        value,
                        new AuthoringTransactionReceipt(
                                "dry-" + (++seq), options.label(), beforeHist, beforeHist, Optional.empty()));
            } catch (final Exception failure) {
                rig.restoreForms(before);
                return AuthoringTransactionResult.rolledBack(
                        new AuthoringTransactionReceipt(
                                "dry-rb-" + (++seq), options.label(), beforeHist, beforeHist, Optional.empty()),
                        "dry-run-error:" + failure.getMessage());
            }
        }
    }

    static final class InMemoryPluginStorage implements PluginStorage {
        final Map<String, String> files = new ConcurrentHashMap<>();

        @Override
        public CompletableFuture<StorageReadResult<String>> readUtf8(final StoragePath path, final int maxBytes) {
            final String content = files.get(key(path));
            if (content == null) {
                return CompletableFuture.completedFuture(new StorageReadResult<>(
                        Optional.empty(),
                        Optional.of(new StorageError(StorageErrorCode.NOT_FOUND, "Not found: " + key(path), path)),
                        false));
            }
            return CompletableFuture.completedFuture(
                    new StorageReadResult<>(Optional.of(content), Optional.empty(), false));
        }

        @Override
        public CompletableFuture<StorageReadResult<byte[]>> readBytes(final StoragePath path, final int maxBytes) {
            return CompletableFuture.completedFuture(new StorageReadResult<>(
                    Optional.empty(),
                    Optional.of(new StorageError(StorageErrorCode.NOT_FOUND, "Not implemented", path)),
                    false));
        }

        @Override
        public CompletableFuture<StorageWriteResult> writeUtf8Atomic(final StoragePath path, final String content) {
            files.put(key(path), content);
            return CompletableFuture.completedFuture(new StorageWriteResult(true, Optional.empty()));
        }

        @Override
        public CompletableFuture<StorageWriteResult> writeBytesAtomic(final StoragePath path, final byte[] content) {
            return CompletableFuture.completedFuture(new StorageWriteResult(true, Optional.empty()));
        }

        @Override
        public CompletableFuture<dev.turboism.sdk.storage.StorageListResult> list(
                final StoragePath directory, final int maxEntries) {
            return CompletableFuture.completedFuture(
                    new dev.turboism.sdk.storage.StorageListResult(List.of(), Optional.empty(), false));
        }

        @Override
        public CompletableFuture<StorageMutationResult> copy(
                final StoragePath source, final StoragePath target, final boolean replaceExisting) {
            return CompletableFuture.completedFuture(new StorageMutationResult(true, Optional.empty()));
        }

        @Override
        public CompletableFuture<StorageMutationResult> moveAtomic(
                final StoragePath source, final StoragePath target, final boolean replaceExisting) {
            return CompletableFuture.completedFuture(new StorageMutationResult(true, Optional.empty()));
        }

        @Override
        public CompletableFuture<StorageMutationResult> delete(final StoragePath path, final boolean recursive) {
            final boolean removed = files.remove(key(path)) != null;
            return CompletableFuture.completedFuture(
                    removed
                            ? new StorageMutationResult(true, Optional.empty())
                            : new StorageMutationResult(
                                    false,
                                    Optional.of(new StorageError(StorageErrorCode.NOT_FOUND, "Not found", path))));
        }

        private static String key(final StoragePath path) {
            return path.root().name() + ":" + path.relativePath();
        }
    }

    static final class MutableSelectionQuery implements SelectionQueryService {
        List<DeformerId> selected = List.of();

        @Override
        public SelectionSummary currentSelection() {
            return SelectionSummary.empty();
        }

        @Override
        public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
            if (kind != HierarchyNode.Kind.DEFORMER) {
                return List.of();
            }
            return selected.stream().map(id -> new ModelObjectId(id.value())).toList();
        }
    }

    static final class PluginTestEnvironment {
        final RigHarness rig;
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final MutableSelectionQuery selectionQuery = new MutableSelectionQuery();
        final Map<String, ActionRegistry.Action> actions = new LinkedHashMap<>();
        final List<OverlayContribution> overlays = new ArrayList<>();
        final List<EmbeddedPanelContribution> panels = new ArrayList<>();
        final List<String> panelLifecycleEvents = new ArrayList<>();
        final Map<String, EmbeddedPanelContribution> activePanels = new LinkedHashMap<>();
        final Map<String, Object> activePanelTokens = new LinkedHashMap<>();
        final AtomicInteger panelAddCount = new AtomicInteger();
        final AtomicInteger panelUpdateCount = new AtomicInteger();
        final AtomicInteger panelCloseCount = new AtomicInteger();
        final List<StatusNotification> statuses = new ArrayList<>();
        final List<Registration> disposables = new ArrayList<>();
        final PluginContext context;
        boolean hasActiveModel = true;

        PluginTestEnvironment(final RigHarness rig) {
            this.rig = rig;
            this.context = createPluginContext();
        }

        void invokeAction(final String actionId, final UiActionEvent uiEvent) {
            final ActionRegistry.Action action = actions.get(actionId);
            if (action == null) {
                throw new AssertionError("Action not registered: " + actionId);
            }
            action.handler().accept(new ActionRegistry.ActionContext() {
                @Override
                public Optional<UiActionEvent> uiEvent() {
                    return Optional.ofNullable(uiEvent);
                }
            });
        }

        private PluginContext createPluginContext() {
            final CubismModelAccess modelAccess = new CubismModelAccess() {
                @Override
                public CubismModel active() {
                    if (!hasActiveModel) {
                        throw new IllegalStateException("No active model");
                    }
                    return rig.model;
                }
            };
            final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "model" -> modelAccess;
                        case "rotationChainPose" -> rig.poseService;
                        case "authoringTransactions" -> rig.tx;
                        default -> throw new UnsupportedOperationException("CubismFacade." + m.getName());
                    });
            final ActionRegistry actionRegistry = (id, action) -> {
                actions.put(id, action);
                return () -> actions.remove(id);
            };
            final UiHostCapabilityService uiHost = (UiHostCapabilityService) Proxy.newProxyInstance(
                    UiHostCapabilityService.class.getClassLoader(),
                    new Class<?>[] {UiHostCapabilityService.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "isAvailable" -> true;
                        case "contributeOverlay" -> {
                            final OverlayContribution c = (OverlayContribution) a[0];
                            overlays.add(c);
                            yield (Registration) () -> overlays.remove(c);
                        }
                        case "contributeEmbeddedPanel" -> {
                            final EmbeddedPanelContribution c = (EmbeddedPanelContribution) a[0];
                            panels.add(c);
                            panelLifecycleEvents.add("contribute:" + c.id());
                            if (activePanels.containsKey(c.id())) {
                                panelUpdateCount.incrementAndGet();
                            } else {
                                panelAddCount.incrementAndGet();
                            }
                            activePanels.put(c.id(), c);
                            final Object token = new Object();
                            activePanelTokens.put(c.id(), token);
                            yield (Registration) () -> {
                                panelLifecycleEvents.add("close:" + c.id());
                                if (activePanelTokens.remove(c.id(), token)) {
                                    activePanels.remove(c.id());
                                    panelCloseCount.incrementAndGet();
                                }
                            };
                        }
                        case "notifyStatus" -> {
                            final StatusNotification n = (StatusNotification) a[0];
                            statuses.add(n);
                            yield (Registration) () -> {};
                        }
                        default -> throw new UnsupportedOperationException("UiHostCapabilityService." + m.getName());
                    });
            final PluginServiceDirectory services = (PluginServiceDirectory) Proxy.newProxyInstance(
                    PluginServiceDirectory.class.getClassLoader(),
                    new Class<?>[] {PluginServiceDirectory.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "find" -> a[0] == UiHostCapabilityService.class ? Optional.of(uiHost) : Optional.empty();
                        case "require" -> {
                            if (a[0] == UiHostCapabilityService.class) {
                                yield uiHost;
                            }
                            throw new UnsupportedOperationException("Service unavailable: " + a[0]);
                        }
                        default -> throw new UnsupportedOperationException("PluginServiceDirectory." + m.getName());
                    });
            final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                    PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
            final DisposableScope scope = new DisposableScope();
            return (PluginContext) Proxy.newProxyInstance(
                    PluginContext.class.getClassLoader(),
                    new Class<?>[] {PluginContext.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "logger" -> logger;
                        case "localization" -> dev.turboism.sdk.i18n.PluginLocalization.unavailable();
                        case "storage" -> storage;
                        case "cubism" -> cubism;
                        case "selectionQuery" -> selectionQuery;
                        case "actions" -> actionRegistry;
                        case "services" -> services;
                        case "disposableScope" -> scope;
                        default -> throw new UnsupportedOperationException("PluginContext." + m.getName());
                    });
        }
    }
}
