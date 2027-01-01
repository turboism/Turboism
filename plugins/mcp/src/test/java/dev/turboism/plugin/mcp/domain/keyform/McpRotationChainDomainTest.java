package dev.turboism.plugin.mcp.domain.keyform;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.domain.session.draft.McpDraftDomain;
import dev.turboism.plugin.mcp.domain.session.draft.McpDraftStore;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.*;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.jupiter.api.Test;

final class McpRotationChainDomainTest {

    @Test
    @SuppressWarnings("unchecked")
    void solvePreviewEvaluatesIkAndFkWithZeroUndoPollution() {
        final Fixture f = new Fixture();
        f.addRotation("upper", null, 10f, 0f, 0f, 1f, false, false, false);
        f.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false, false, false);
        f.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final Map<String, Object> ikPreview = f.invoke(
                McpRotationChainDomain.SOLVE_PREVIEW,
                Map.of(
                        "documentId", "doc-1",
                        "modelId", "model-1",
                        "mode", "ik",
                        "chainDeformerIds", List.of("upper", "lower"),
                        "targetCanvas", Map.of("x", 120.0, "y", 60.0),
                        "effectorDeformerId", "hand",
                        "bendPositive", true));

        assertEquals(true, ikPreview.get("ok"), ikPreview.toString());
        assertEquals(false, ikPreview.get("applied"));
        assertEquals("SOLVED_DRY_RUN", ikPreview.get("status"));
        assertTrue(((Number) ikPreview.get("effectorResidualPx")).doubleValue() <= 0.01);
        assertEquals(0, f.tx.dryRunCount);
        assertEquals(0, f.tx.undoStack.size());
        assertEquals(10f, f.nodes.get("upper").form.angle(), 1e-5f);
        assertEquals(20f, f.nodes.get("lower").form.angle(), 1e-5f);

        final Map<String, Object> fkPreview = f.invoke(
                McpRotationChainDomain.SOLVE_PREVIEW,
                Map.of(
                        "documentId", "doc-1",
                        "modelId", "model-1",
                        "mode", "fk",
                        "chainDeformerIds", List.of("upper", "lower"),
                        "targets",
                                List.of(
                                        Map.of("deformerId", "upper", "space", "WORLD", "angleDegrees", 45.0),
                                        Map.of("deformerId", "lower", "space", "LOCAL", "angleDegrees", -15.0))));

        assertEquals(true, fkPreview.get("ok"), fkPreview.toString());
        assertEquals(false, fkPreview.get("applied"));
        assertEquals("SOLVED_DRY_RUN", fkPreview.get("status"));
        final List<Map<String, Object>> nodes = (List<Map<String, Object>>) fkPreview.get("nodes");
        assertEquals(2, nodes.size());
        assertEquals(45.0, ((Number) nodes.get(0).get("worldAngleDegrees")).doubleValue(), 0.01);
        assertEquals(0, f.tx.undoStack.size());
        assertEquals(
                McpOperationEffect.READ,
                f.catalog.registration(McpRotationChainDomain.SOLVE_PREVIEW).effect());
    }

    @Test
    void applyPoseCommitsAtomicallyAndRejectsStaleSnapshotCas() {
        final Fixture f = new Fixture();
        f.addRotation("upper", null, 10f, 0f, 0f, 1f, false, false, false);
        f.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false, false, false);
        f.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final List<String> snapshotIds = f.captureSnapshots("upper", "lower");

        // Stale snapshot (bump history revision) must fail closed with STALE_STATE
        f.historyRevision = 99L;
        final Map<String, Object> staleRes = f.invoke(
                McpRotationChainDomain.APPLY_POSE,
                Map.of(
                        "documentId", "doc-1",
                        "modelId", "model-1",
                        "mode", "ik",
                        "chainDeformerIds", List.of("upper", "lower"),
                        "targetCanvas", Map.of("x", 120.0, "y", 60.0),
                        "effectorDeformerId", "hand",
                        "snapshotIds", snapshotIds));
        assertEquals(false, staleRes.get("ok"));
        assertEquals("STALE_STATE", ((Map<?, ?>) staleRes.get("error")).get("code"));
        assertEquals(0, f.tx.undoStack.size());

        // Restore history revision -> CAS passes and pose applies in 1 Undo entry
        f.historyRevision = 1L;
        final Map<String, Object> applied = f.invoke(
                McpRotationChainDomain.APPLY_POSE,
                Map.of(
                        "documentId",
                        "doc-1",
                        "modelId",
                        "model-1",
                        "mode",
                        "ik",
                        "chainDeformerIds",
                        List.of("upper", "lower"),
                        "targetCanvas",
                        Map.of("x", 120.0, "y", 60.0),
                        "effectorDeformerId",
                        "hand",
                        "bendPositive",
                        true,
                        "snapshotIds",
                        snapshotIds));
        assertEquals(true, applied.get("ok"), applied.toString());
        assertEquals(true, applied.get("applied"));
        assertEquals("APPLIED", applied.get("status"));
        assertTrue(((Number) applied.get("effectorResidualPx")).doubleValue() <= 0.01);
        assertEquals(1, f.tx.undoStack.size());
        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                f.catalog.registration(McpRotationChainDomain.APPLY_POSE).effect());
    }

    @Test
    void applyPoseRejectsLockedAncestorAndParentCycleBeforeMutation() {
        final Fixture lockFix = new Fixture();
        lockFix.addRotation("root_locked", null, 0f, 0f, 0f, 1f, false, false, true);
        lockFix.addRotation("child", "root_locked", 0f, 50f, 0f, 1f, false, false, false);

        final Map<String, Object> lockedRes = lockFix.invoke(
                McpRotationChainDomain.APPLY_POSE,
                Map.of(
                        "documentId", "doc-1",
                        "modelId", "model-1",
                        "mode", "fk",
                        "chainDeformerIds", List.of("child"),
                        "targets", List.of(Map.of("deformerId", "child", "space", "LOCAL", "angleDegrees", 30.0))));
        assertEquals(false, lockedRes.get("ok"));
        assertEquals("ANCESTOR_LOCKED", ((Map<?, ?>) lockedRes.get("error")).get("code"));
        assertEquals(0, lockFix.tx.undoStack.size());

        final Fixture cycleFix = new Fixture();
        cycleFix.addRotation("a", "b", 0f, 0f, 0f, 1f, false, false, false);
        cycleFix.addRotation("b", "a", 0f, 50f, 0f, 1f, false, false, false);

        final Map<String, Object> cycleRes = cycleFix.invoke(
                McpRotationChainDomain.APPLY_POSE,
                Map.of(
                        "documentId", "doc-1",
                        "modelId", "model-1",
                        "mode", "fk",
                        "chainDeformerIds", List.of("a", "b"),
                        "targets", List.of(Map.of("deformerId", "a", "space", "LOCAL", "angleDegrees", 15.0))));
        assertEquals(false, cycleRes.get("ok"));
        assertEquals("PARENT_CYCLE", ((Map<?, ?>) cycleRes.get("error")).get("code"));
        assertEquals(0, cycleFix.tx.undoStack.size());
    }

    @Test
    void draftStagePreviewAndPublishExecutesApplyPoseWithZeroPreviewUndoAndSinglePublishUndo() {
        final Fixture f = new Fixture();
        f.addRotation("upper", null, 10f, 0f, 0f, 1f, false, false, false);
        f.addRotation("lower", "upper", 20f, 100f, 0f, 1f, false, false, false);
        f.addRotation("hand", "lower", 0f, 80f, 0f, 1f, false, false, false);

        final McpDraftStore draftStore = new McpDraftStore();
        final McpToolCatalog fullCatalog = McpTransactionDomain.attach(
                f.catalog,
                f.tx,
                f.execution,
                c -> c,
                toolSource ->
                        new McpDraftDomain(toolSource, f.tx, f.cubism, draftStore, f.snapshots).tools(f.execution));

        final Map<String, Object> step = Map.of(
                "id",
                "step_1",
                "tool",
                McpRotationChainDomain.APPLY_POSE,
                "arguments",
                Map.of(
                        "documentId", "doc-1",
                        "modelId", "model-1",
                        "mode", "ik",
                        "chainDeformerIds", List.of("upper", "lower"),
                        "targetCanvas", Map.of("x", 120.0, "y", 60.0),
                        "effectorDeformerId", "hand",
                        "bendPositive", true));

        // 0. Create draft
        final Map<String, Object> created =
                f.invoke(fullCatalog, McpDraftDomain.DRAFT_CREATE, Map.of("label", "IK pose draft"));
        assertEquals(true, created.get("ok"), created.toString());
        final String draftId = (String) created.get("draftId");

        // 1. Stage
        final Map<String, Object> staged =
                f.invoke(fullCatalog, McpDraftDomain.DRAFT_STAGE, Map.of("draftId", draftId, "steps", List.of(step)));
        assertEquals(true, staged.get("ok"), staged.toString());

        // 2. Preview -> runs in dry-run, zero Undo entries, model angles unchanged
        final Map<String, Object> previewed =
                f.invoke(fullCatalog, McpDraftDomain.DRAFT_PREVIEW, Map.of("draftId", draftId));
        assertEquals(true, previewed.get("ok"), previewed.toString());
        assertEquals(0, f.tx.undoStack.size());
        assertEquals(10f, f.nodes.get("upper").form.angle(), 1e-5f);
        assertEquals(20f, f.nodes.get("lower").form.angle(), 1e-5f);

        // 3. Publish -> commits atomically in 1 Undo entry and poses the chain
        final Map<String, Object> published = f.invoke(
                fullCatalog, McpDraftDomain.DRAFT_PUBLISH, Map.of("draftId", draftId, "label", "Publish IK pose"));
        assertEquals(true, published.get("ok"), published.toString());
        assertEquals(1, f.tx.undoStack.size());
        assertNotEquals(10f, f.nodes.get("upper").form.angle());
        assertNotEquals(20f, f.nodes.get("lower").form.angle());
    }

    // ---- Test Fixture -------------------------------------------------------

    private static final class Fixture {
        final Map<String, FakeRot> nodes = new LinkedHashMap<>();
        final McpAuthoringSnapshotStore snapshots = new McpAuthoringSnapshotStore();
        final McpExecutionBridge execution =
                new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        final FakeTx tx = new FakeTx(this);
        final CubismModel model = createModel();
        final CubismFacade cubism = createFacade();
        final McpRotationChainDomain domain = new McpRotationChainDomain(
                cubism, ModelHierarchyQueryService.unavailable(), snapshots, execution, this::authoringContext);
        final McpToolCatalog catalog = domain.tools();
        long historyRevision = 1L;

        void addRotation(
                final String id,
                final String parentId,
                final float angle,
                final float ox,
                final float oy,
                final float scale,
                final boolean rx,
                final boolean ry,
                final boolean locked) {
            nodes.put(
                    id,
                    new FakeRot(
                            this,
                            new DeformerId(id),
                            parentId == null ? null : new DeformerId(parentId),
                            new RotationDeformerForm(angle, ox, oy, scale, rx, ry),
                            locked));
        }

        List<String> captureSnapshots(final String... ids) {
            return McpRequestRegistry.inSession("sess-1", () -> {
                final List<String> list = new ArrayList<>();
                for (String id : ids) {
                    final FakeRot r = nodes.get(id);
                    final Map<String, Object> parentRow = new LinkedHashMap<>();
                    parentRow.put("kind", "parent_space");
                    parentRow.put("parentPartId", null);
                    parentRow.put("parentDeformerId", r.parentId == null ? null : r.parentId.value());
                    final McpAuthoringSnapshotStore.Entry entry = snapshots.put(
                            "sess-1",
                            authoringBinding(),
                            "rotation_deformer",
                            id,
                            "src-" + id,
                            r.snapshot(),
                            List.of(parentRow),
                            128);
                    list.add(entry.snapshotId());
                }
                return list;
            });
        }

        Map<String, Object> authoringBinding() {
            final Map<String, Object> b = new LinkedHashMap<>();
            b.put("documentId", "doc-1");
            b.put("modelId", "model-1");
            b.put("historyGeneration", 1L);
            b.put("historyRevision", historyRevision);
            b.put("historyPosition", 0);
            return b;
        }

        McpStoredAuthoringDomain.Context authoringContext() {
            return new McpStoredAuthoringDomain.Context(model, authoringBinding());
        }

        Map<String, Object> invoke(final String tool, final Map<String, Object> args) {
            return invoke(catalog, tool, args);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> invoke(final McpToolCatalog cat, final String tool, final Map<String, Object> args) {
            final Map<String, Object> raw = McpRequestRegistry.inSession(
                    "sess-1", () -> cat.registration(tool).invokeRaw(args));
            return (Map<String, Object>) raw.get("structuredContent");
        }

        Point2 localToCanvas(final FakeRot node, final Point2 p) {
            Point2 cur = p;
            FakeRot n = node;
            final Set<String> seen = new HashSet<>();
            while (n != null && seen.add(n.id.value())) {
                final double rad = Math.toRadians(n.form.angle());
                final double c = Math.cos(rad);
                final double s = Math.sin(rad);
                final double sx = n.form.reflectedX() ? -n.form.scale() : n.form.scale();
                final double sy = n.form.reflectedY() ? -n.form.scale() : n.form.scale();
                final double lx = cur.x() * sx;
                final double ly = cur.y() * sy;
                cur = new Point2(
                        (float) (n.form.originX() + c * lx - s * ly), (float) (n.form.originY() + s * lx + c * ly));
                n = n.parentId == null ? null : nodes.get(n.parentId.value());
            }
            return cur;
        }

        Point2 canvasToLocal(final FakeRot node, final Point2 canvas) {
            final Point2 o = localToCanvas(node, new Point2(0f, 0f));
            final Point2 x1 = localToCanvas(node, new Point2(1f, 0f));
            final Point2 y1 = localToCanvas(node, new Point2(0f, 1f));
            final double ux = x1.x() - o.x();
            final double uy = x1.y() - o.y();
            final double vx = y1.x() - o.x();
            final double vy = y1.y() - o.y();
            final double det = ux * vy - vx * uy;
            final double dx = canvas.x() - o.x();
            final double dy = canvas.y() - o.y();
            return new Point2((float) ((vy * dx - vx * dy) / det), (float) ((-uy * dx + ux * dy) / det));
        }

        private CubismModel createModel() {
            final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(),
                    new Class<?>[] {Deformers.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "all" -> nodes.values().stream().map(r -> r.proxy).toList();
                        case "find" -> {
                            final FakeRot found = nodes.get(((DeformerId) a[0]).value());
                            yield found == null ? null : found.proxy;
                        }
                        case "count" -> nodes.size();
                        default -> throw new UnsupportedOperationException("Deformers." + m.getName());
                    });
            final RotationDeformers rotations = (RotationDeformers) Proxy.newProxyInstance(
                    RotationDeformers.class.getClassLoader(),
                    new Class<?>[] {RotationDeformers.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "all" -> nodes.values().stream().map(r -> r.proxy).toList();
                        case "find" -> {
                            final FakeRot found = nodes.get(((DeformerId) a[0]).value());
                            yield found == null ? null : found.proxy;
                        }
                        default -> throw new UnsupportedOperationException("RotationDeformers." + m.getName());
                    });
            return (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "deformers" -> deformers;
                        case "rotationDeformers" -> rotations;
                        case "update" -> null;
                        default -> throw new UnsupportedOperationException("CubismModel." + m.getName());
                    });
        }

        private CubismFacade createFacade() {
            final CubismModelAccess access = new CubismModelAccess() {
                @Override
                public CubismModel active() {
                    return model;
                }
            };
            final CubismHistory history = (CubismHistory) Proxy.newProxyInstance(
                    CubismHistory.class.getClassLoader(),
                    new Class<?>[] {CubismHistory.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "snapshot" ->
                            new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE,
                                    1L,
                                    historyRevision,
                                    0,
                                    List.of(),
                                    !tx.undoStack.isEmpty(),
                                    false);
                        default -> throw new UnsupportedOperationException("CubismHistory." + m.getName());
                    });
            final ModelSnapshot modelSnap =
                    new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot docSnap =
                    new DocumentSnapshot("doc-1", "Doc", "MODEL", Optional.empty(), Optional.of(modelSnap));
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "isHostPresent" -> true;
                        case "hasActiveModel" -> true;
                        case "model" -> access;
                        case "authoringTransactions" -> tx;
                        case "history" -> history;
                        case "activeDocument" -> Optional.of(docSnap);
                        case "activeModel" -> Optional.of(modelSnap);
                        case "runtime" ->
                            new CubismRuntimeSnapshot(
                                    Optional.empty(),
                                    Optional.of(docSnap),
                                    Optional.of(modelSnap),
                                    new SelectionSnapshot(
                                            List.of(), Optional.empty(), Optional.empty(), Optional.empty()),
                                    List.of(),
                                    List.of(),
                                    List.of(),
                                    List.of());
                        case "rotationChainPose" -> RotationChainPoseService.forModel(model, tx);
                        default -> throw new UnsupportedOperationException("CubismFacade." + m.getName());
                    });
        }
    }

    private static final class FakeRot {
        final Fixture fixture;
        final DeformerId id;
        final DeformerId parentId;
        final boolean locked;
        RotationDeformerForm form;
        final RotationDeformer proxy;

        FakeRot(
                final Fixture fixture,
                final DeformerId id,
                final DeformerId parentId,
                final RotationDeformerForm form,
                final boolean locked) {
            this.fixture = fixture;
            this.id = id;
            this.parentId = parentId;
            this.form = form;
            this.locked = locked;
            this.proxy = (RotationDeformer) Proxy.newProxyInstance(
                    RotationDeformer.class.getClassLoader(),
                    new Class<?>[] {RotationDeformer.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "name" -> id.value();
                        case "parentDeformerId" -> Optional.ofNullable(parentId);
                        case "parentPartId" -> Optional.empty();
                        case "getParameterBindings" -> List.of();
                        case "locked", "isLocked" -> locked;
                        case "form", "getForm" -> this.form;
                        case "baseAngle", "getBaseAngle" -> 0f;
                        case "replaceForm" -> {
                            this.form = (RotationDeformerForm) a[0];
                            yield null;
                        }
                        case "authoringSnapshot" -> snapshot();
                        case "evaluationSnapshot" ->
                            new RotationEvaluationSnapshot(
                                    id,
                                    "src-" + id.value(),
                                    0f,
                                    this.form,
                                    this.form,
                                    Optional.empty(),
                                    true,
                                    false,
                                    false,
                                    false);
                        case "transformLocalToCanvas" -> fixture.localToCanvas(this, (Point2) a[0]);
                        case "transformCanvasToLocal" -> fixture.canvasToLocal(this, (Point2) a[0]);
                        case "equals" -> p == a[0];
                        case "hashCode" -> System.identityHashCode(p);
                        case "toString" -> "FakeRot[" + id.value() + "]";
                        default -> throw new UnsupportedOperationException("RotationDeformer." + m.getName());
                    });
        }

        RotationAuthoringSnapshot snapshot() {
            return new RotationAuthoringSnapshot(id, "src-" + id.value(), 0f, List.of(), List.of(), List.of());
        }
    }

    private static final class FakeTx implements AuthoringTransactionService {
        final Fixture fixture;
        final Deque<Map<String, RotationDeformerForm>> undoStack = new ArrayDeque<>();
        int dryRunCount;
        long seq;

        FakeTx(final Fixture fixture) {
            this.fixture = fixture;
        }

        private Map<String, RotationDeformerForm> capture() {
            final Map<String, RotationDeformerForm> map = new LinkedHashMap<>();
            fixture.nodes.forEach((k, v) -> map.put(k, v.form));
            return map;
        }

        private void restore(final Map<String, RotationDeformerForm> snap) {
            snap.forEach((k, v) -> fixture.nodes.get(k).form = v);
        }

        private HistorySnapshot hist(final long rev) {
            return new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE, 1L, rev, 0, List.of(), !undoStack.isEmpty(), false);
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            final Map<String, RotationDeformerForm> before = capture();
            final HistorySnapshot hBefore = hist(fixture.historyRevision);
            try {
                final T value = work.run();
                undoStack.push(before);
                fixture.historyRevision++;
                final long id = ++seq;
                return AuthoringTransactionResult.committed(
                        value,
                        new AuthoringTransactionReceipt(
                                "tx-" + id,
                                options.label(),
                                hBefore,
                                hist(fixture.historyRevision),
                                Optional.of("hist-" + id)));
            } catch (Exception e) {
                restore(before);
                return AuthoringTransactionResult.rolledBack(
                        new AuthoringTransactionReceipt(
                                "tx-rb-" + (++seq), options.label(), hBefore, hBefore, Optional.empty()),
                        "rolled-back");
            }
        }

        @Override
        public <T> AuthoringTransactionResult<T> executeDryRun(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            dryRunCount++;
            final Map<String, RotationDeformerForm> before = capture();
            final HistorySnapshot hBefore = hist(fixture.historyRevision);
            try {
                final T value = work.run();
                restore(before);
                return AuthoringTransactionResult.noChange(
                        value,
                        new AuthoringTransactionReceipt(
                                "dry-" + (++seq), options.label(), hBefore, hBefore, Optional.empty()));
            } catch (Exception e) {
                restore(before);
                return AuthoringTransactionResult.rolledBack(
                        new AuthoringTransactionReceipt(
                                "dry-rb-" + (++seq), options.label(), hBefore, hBefore, Optional.empty()),
                        "dry-run-error");
            }
        }
    }
}
