package dev.turboism.plugin.mcp.domain.keyform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpMeshEditDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.ArtMeshKeyformPositions;
import dev.turboism.sdk.cubism.model.ArtMeshMorphKeyform;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class McpRigPreservingTopologyEditTest {

    private static McpExecutionBridge directExecution() {
        return new McpExecutionBridge(new FakeDirectUiScheduler());
    }

    @Test
    @SuppressWarnings("unchecked")
    void editSnapshotPaginatesSectionsAndEnforcesOptimisticExpectedState() {
        final RiggedModelFixture fixture = new RiggedModelFixture();
        final McpToolCatalog catalog = fixture.catalog();

        // Paginate vertices (2 per page out of 9)
        final Map<String, Object> page1 = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.EDIT_SNAPSHOT,
                        Map.of("artMeshId", "ArtMeshEyelid", "section", "vertices", "offset", 0, "limit", 4))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, page1.get("ok"));
        assertEquals("vertices", page1.get("section"));
        assertEquals(4, ((List<?>) page1.get("items")).size());
        assertEquals(9, page1.get("totalCount"));
        assertEquals(4, page1.get("nextOffset"));
        final Map<String, Object> initialState = (Map<String, Object>) page1.get("state");

        // Paginate triangles
        final Map<String, Object> triPage = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.EDIT_SNAPSHOT,
                        Map.of("artMeshId", "ArtMeshEyelid", "section", "triangles", "offset", 0, "limit", 10))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, triPage.get("ok"));
        assertEquals(8, ((List<?>) triPage.get("items")).size());
        assertNull(triPage.get("nextOffset"));

        // Paginate outline
        final Map<String, Object> outlinePage = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.EDIT_SNAPSHOT,
                        Map.of("artMeshId", "ArtMeshEyelid", "section", "outline", "offset", 0, "limit", 10))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, outlinePage.get("ok"));
        assertEquals(8, ((List<?>) outlinePage.get("items")).size());

        // Commit one subdivide with valid expectedState
        final Map<String, Object> firstEdit = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "subdivide",
                                "edges",
                                List.of(Map.of("startPointId", 0, "endPointId", 1)),
                                "expectedState",
                                initialState))
                .get("structuredContent");
        assertEquals(Boolean.TRUE, firstEdit.get("ok"));
        assertNotEquals(initialState, firstEdit.get("state"));

        // Reusing stale initialState must fail closed with STALE_STATE
        final Map<String, Object> staleEdit = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "subdivide",
                                "edges",
                                List.of(Map.of("startPointId", 1, "endPointId", 2)),
                                "expectedState",
                                initialState))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, staleEdit.get("ok"));
        assertEquals("STALE_STATE", staleEdit.get("error"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void topologyEditMigratesMultiParamKeyformsMorphAndMultipleGluesInSingleUndoTransaction() {
        final RiggedModelFixture fixture = new RiggedModelFixture();
        final ArtMeshAuthoringSnapshot beforeSnap = fixture.mesh.authoringSnapshot();
        final List<GlueVertexBinding> beforeGlueA = fixture.glueA.vertexBindings();
        final List<GlueVertexBinding> beforeGlueB = fixture.glueB.vertexBindings();

        final McpToolCatalog catalog = fixture.catalog();

        // Knife cut horizontally across bottom row (y = 0.5)
        final Map<String, Object> res = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "knife",
                                "polyline",
                                List.of(Map.of("x", -0.5, "y", 0.5), Map.of("x", 2.5, "y", 0.5))))
                .get("structuredContent");

        assertEquals(Boolean.TRUE, res.get("ok"));
        assertEquals(Boolean.TRUE, res.get("applied"));
        assertEquals(Boolean.FALSE, res.get("dryRun"));
        assertEquals("COMMITTED", res.get("transactionOutcome"));
        assertEquals(3, res.get("ordinaryKeyformsUpdated")); // 3 non-default cells in 2x2 param grid
        assertEquals(1, res.get("morphKeyformsUpdated"));
        assertEquals(2, res.get("gluesUpdated"));
        assertEquals(1, fixture.transactions.undoStack.size(), "entire edit must produce exactly one Undo entry");
        assertEquals(1, fixture.transactions.batchCalls.get(), "writes must be grouped via batchStoredSourceWrites");

        final int newVertCount = fixture.mesh.sourceGeometry.positions().size();
        assertTrue(newVertCount > 9);
        // Every ordinary keyform and morph keyform now has newVertCount vertices
        for (final ArtMeshAuthoringSnapshot.Form form :
                fixture.mesh.authoringSnapshot().forms()) {
            assertEquals(newVertCount, form.positions().size());
        }
        // GlueA had bindings on vertices 0 and 3 (edge (0,3) was split by y=0.5 knife!) -> interpolated new seam
        // vertex!
        assertTrue(fixture.glueA.vertexBindings().size() >= 3, "GlueA seam edge split should interpolate new binding");

        // Single Undo restores source geometry, all ordinary keyforms, morph keyform, and both Glues!
        fixture.transactions.undo();
        assertEquals(beforeSnap, fixture.mesh.authoringSnapshot());
        assertEquals(beforeGlueA, fixture.glueA.vertexBindings());
        assertEquals(beforeGlueB, fixture.glueB.vertexBindings());
    }

    @Test
    @SuppressWarnings("unchecked")
    void dryRunUsesExecuteDryRunAndLeavesModelAndUndoStackUntouched() {
        final RiggedModelFixture fixture = new RiggedModelFixture();
        final ArtMeshAuthoringSnapshot beforeSnap = fixture.mesh.authoringSnapshot();
        final List<GlueVertexBinding> beforeGlueA = fixture.glueA.vertexBindings();
        final McpToolCatalog catalog = fixture.catalog();

        final Map<String, Object> preview = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "subdivide",
                                "edges",
                                List.of(Map.of("startPointId", 0, "endPointId", 3)),
                                "dryRun",
                                true))
                .get("structuredContent");

        assertEquals(Boolean.TRUE, preview.get("ok"));
        assertEquals(Boolean.TRUE, preview.get("dryRun"));
        assertEquals(Boolean.FALSE, preview.get("applied"));
        assertEquals("NO_CHANGE", preview.get("transactionOutcome"));
        assertEquals(10, preview.get("vertexCount"));
        assertEquals(
                Map.of("original", 9, "edgeLerp", 1, "barycentric", 0, "mergedCluster", 0),
                preview.get("provenanceSummary"));
        assertEquals(1, fixture.transactions.dryRunCalls.get());
        assertEquals(0, fixture.transactions.undoStack.size(), "dryRun must not pollute Undo stack");
        assertEquals(beforeSnap, fixture.mesh.authoringSnapshot(), "dryRun must restore model state");
        assertEquals(beforeGlueA, fixture.glueA.vertexBindings(), "dryRun must restore Glue state");
    }

    @Test
    @SuppressWarnings("unchecked")
    void failClosedOnLocksConvexityViolationAndStrictGlueSeamLoss() {
        final RiggedModelFixture fixture = new RiggedModelFixture();
        final McpToolCatalog catalog = fixture.catalog();

        // 1. meshLocked fail-closed
        fixture.mesh.meshLocked = true;
        final Map<String, Object> meshLockedRes = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "connect",
                                "startVertexId",
                                1,
                                "endVertexId",
                                3))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, meshLockedRes.get("ok"));
        assertEquals("MESH_LOCKED", meshLockedRes.get("error"));
        fixture.mesh.meshLocked = false;

        // 2. object locked fail-closed
        fixture.mesh.locked = true;
        final Map<String, Object> objLockedRes = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "connect",
                                "startVertexId",
                                1,
                                "endVertexId",
                                3))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, objLockedRes.get("ok"));
        assertEquals("OBJECT_LOCKED", objLockedRes.get("error"));
        fixture.mesh.locked = false;

        // 3. strict Glue seam loss on deleting bound vertex 4 (bound in glueB)
        final Map<String, Object> seamLossRes = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "delete_with_fill",
                                "vertices",
                                List.of(4),
                                "fillMode",
                                "retriangulate_hole",
                                "glueMigrationPolicy",
                                "strict_reject_on_seam_loss"))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, seamLossRes.get("ok"));
        assertEquals("GLUE_SEAM_LOSS", seamLossRes.get("error"));
        assertEquals(0, fixture.transactions.undoStack.size());

        // 4. Convexity violation in extreme keyform rejected in strict mode
        fixture.invertMorphForm();
        final Map<String, Object> convRes = (Map<String, Object>) catalog.call(
                        McpMeshEditDomain.TOPOLOGY_EDIT,
                        Map.of(
                                "artMeshId",
                                "ArtMeshEyelid",
                                "operation",
                                "local_retriangulate",
                                "triangles",
                                List.of(0, 1)))
                .get("structuredContent");
        assertEquals(Boolean.FALSE, convRes.get("ok"));
        assertEquals("CONVEXITY_VIOLATION", convRes.get("error"));
        final Map<String, Object> conv = (Map<String, Object>) convRes.get("convexity");
        assertEquals(Boolean.FALSE, conv.get("valid"));
        assertTrue(((Number) conv.get("violationCount")).intValue() > 0);
        assertEquals(0, fixture.transactions.undoStack.size());
    }

    // ---- Test fixture with transactional rollback & Undo support ----

    private static final class RiggedModelFixture {
        final FakeRiggedDrawable mesh = new FakeRiggedDrawable();
        final FakeGlue glueA = new FakeGlue(
                "GlueEdgeA",
                "ArtMeshEyelid",
                "ArtMeshCheek",
                List.of(new GlueVertexBinding(0, 0, 0.4f, 0.6f), new GlueVertexBinding(3, 1, 0.6f, 0.4f)));
        final FakeGlue glueB = new FakeGlue(
                "GlueCenterB", "ArtMeshBrow", "ArtMeshEyelid", List.of(new GlueVertexBinding(2, 4, 0.5f, 0.5f)));
        final FakeTransactionService transactions = new FakeTransactionService(this);
        long historyRevision = 1L;

        McpToolCatalog catalog() {
            return new McpMeshEditDomain(MeshEditService.unavailable(), transactions, directExecution(), this::context)
                    .tools();
        }

        McpStoredAuthoringDomain.Context context() {
            final Map<String, Object> binding = new LinkedHashMap<>();
            binding.put("documentId", "doc-1");
            binding.put("modelId", "model-1");
            binding.put("historyGeneration", 1L);
            binding.put("historyRevision", historyRevision);
            binding.put("historyDocumentBinding", "doc-bind");
            binding.put("historyManagerBinding", "mgr-bind");
            return new McpStoredAuthoringDomain.Context(new FakeModel(mesh, List.of(glueA, glueB)), binding);
        }

        StateSnapshot capture() {
            return new StateSnapshot(
                    mesh.sourceGeometry,
                    new LinkedHashMap<>(mesh.formPositions),
                    List.copyOf(glueA.bindings),
                    List.copyOf(glueB.bindings),
                    historyRevision);
        }

        void restore(final StateSnapshot snap) {
            mesh.sourceGeometry = snap.sourceGeometry;
            mesh.formPositions.clear();
            mesh.formPositions.putAll(snap.formPositions);
            glueA.bindings = new ArrayList<>(snap.glueABindings);
            glueB.bindings = new ArrayList<>(snap.glueBBindings);
            historyRevision = snap.historyRevision;
        }

        void invertMorphForm() {
            // Flip vertex 4 far below y=0 to invert triangles in morph form
            final List<Point2> flipped = new ArrayList<>(mesh.formPositions.get("form-morph-1"));
            flipped.set(4, new Point2(1f, -5f));
            mesh.formPositions.put("form-morph-1", flipped);
        }
    }

    private record StateSnapshot(
            ArtMeshGeometry sourceGeometry,
            Map<String, List<Point2>> formPositions,
            List<GlueVertexBinding> glueABindings,
            List<GlueVertexBinding> glueBBindings,
            long historyRevision) {}

    private static final class FakeTransactionService implements AuthoringTransactionService {
        private final RiggedModelFixture fixture;
        final Deque<StateSnapshot> undoStack = new ArrayDeque<>();
        final AtomicInteger dryRunCalls = new AtomicInteger();
        final AtomicInteger batchCalls = new AtomicInteger();

        FakeTransactionService(final RiggedModelFixture fixture) {
            this.fixture = fixture;
        }

        @Override
        public void batchStoredSourceWrites(final Runnable work) {
            batchCalls.incrementAndGet();
            work.run();
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            final StateSnapshot before = fixture.capture();
            try {
                fixture.historyRevision++;
                final T value = work.run();
                undoStack.push(before);
                final var receipt = new AuthoringTransactionReceipt(
                        "tx-" + fixture.historyRevision,
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.of("entry-" + fixture.historyRevision));
                return AuthoringTransactionResult.committed(value, receipt);
            } catch (Exception failure) {
                fixture.restore(before);
                final var receipt = new AuthoringTransactionReceipt(
                        "tx-rb",
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return AuthoringTransactionResult.rolledBack(receipt, "test.rolled_back");
            }
        }

        @Override
        public <T> AuthoringTransactionResult<T> executeDryRun(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            dryRunCalls.incrementAndGet();
            final StateSnapshot before = fixture.capture();
            try {
                final T value = work.run();
                fixture.restore(before);
                final var receipt = new AuthoringTransactionReceipt(
                        "tx-dry",
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return AuthoringTransactionResult.noChange(value, receipt);
            } catch (Exception failure) {
                fixture.restore(before);
                final var receipt = new AuthoringTransactionReceipt(
                        "tx-dry-rb",
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return AuthoringTransactionResult.rolledBack(receipt, "test.dry_run_failed");
            }
        }

        void undo() {
            if (!undoStack.isEmpty()) {
                fixture.restore(undoStack.pop());
            }
        }
    }

    private static final class FakeRiggedDrawable implements Drawable {
        boolean locked;
        boolean meshLocked;
        ArtMeshGeometry sourceGeometry = new ArtMeshGeometry(
                List.of(
                        new Point2(0f, 0f),
                        new Point2(1f, 0f),
                        new Point2(2f, 0f),
                        new Point2(0f, 1f),
                        new Point2(1f, 1f),
                        new Point2(2f, 1f),
                        new Point2(0f, 2f),
                        new Point2(1f, 2f),
                        new Point2(2f, 2f)),
                List.of(
                        new Point2(0f, 0f),
                        new Point2(0.5f, 0f),
                        new Point2(1f, 0f),
                        new Point2(0f, 0.5f),
                        new Point2(0.5f, 0.5f),
                        new Point2(1f, 0.5f),
                        new Point2(0f, 1f),
                        new Point2(0.5f, 1f),
                        new Point2(1f, 1f)),
                List.of(0, 1, 4, 0, 4, 3, 1, 2, 5, 1, 5, 4, 3, 4, 7, 3, 7, 6, 4, 5, 8, 4, 8, 7));

        final Map<String, List<Point2>> formPositions = new LinkedHashMap<>();

        FakeRiggedDrawable() {
            formPositions.put("form-0-0", sourceGeometry.positions());
            formPositions.put("form-1-0", shift(sourceGeometry.positions(), 0.2f, 0.0f));
            formPositions.put("form-0-1", shift(sourceGeometry.positions(), 0.0f, 0.2f));
            formPositions.put("form-1-1", shift(sourceGeometry.positions(), 0.2f, 0.2f));
            formPositions.put("form-morph-1", shift(sourceGeometry.positions(), 0.1f, 0.3f));
        }

        private static List<Point2> shift(final List<Point2> pts, final float dx, final float dy) {
            final List<Point2> out = new ArrayList<>(pts.size());
            for (final Point2 p : pts) {
                out.add(new Point2(p.x() + dx, p.y() + dy));
            }
            return List.copyOf(out);
        }

        @Override
        public ArtMeshId id() {
            return new ArtMeshId("ArtMeshEyelid");
        }

        @Override
        public byte constantFlag() {
            return 0;
        }

        @Override
        public byte dynamicFlag() {
            return 0;
        }

        @Override
        public BlendMode blendMode() {
            return BlendMode.NORMAL;
        }

        @Override
        public int textureIndex() {
            return 0;
        }

        @Override
        public int drawOrder() {
            return 500;
        }

        @Override
        public int renderOrder() {
            return 0;
        }

        @Override
        public float getOpacity() {
            return 1.0f;
        }

        @Override
        public boolean locked() {
            return locked;
        }

        @Override
        public boolean meshLocked() {
            return meshLocked;
        }

        @Override
        public ArtMeshGeometry geometry() {
            return sourceGeometry;
        }

        @Override
        public void replaceGeometry(final ArtMeshGeometry geometry) {
            this.sourceGeometry = geometry;
            // Host resizes stored forms to match new vertex count
            for (final String guid : List.copyOf(formPositions.keySet())) {
                formPositions.put(guid, geometry.positions());
            }
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            final var axisX = new ArtMeshAuthoringSnapshot.Axis(
                    "p-eye-x", new ParameterId("ParamEyeX"), 0f, 0f, 1f, List.of(0f, 1f));
            final var axisY = new ArtMeshAuthoringSnapshot.Axis(
                    "p-eye-y", new ParameterId("ParamEyeY"), 0f, 0f, 1f, List.of(0f, 1f));
            final var cells = List.of(
                    new ArtMeshAuthoringSnapshot.Cell(
                            "form-0-0",
                            List.of(
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-x", 0f),
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-y", 0f))),
                    new ArtMeshAuthoringSnapshot.Cell(
                            "form-1-0",
                            List.of(
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-x", 1f),
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-y", 0f))),
                    new ArtMeshAuthoringSnapshot.Cell(
                            "form-0-1",
                            List.of(
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-x", 0f),
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-y", 1f))),
                    new ArtMeshAuthoringSnapshot.Cell(
                            "form-1-1",
                            List.of(
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-x", 1f),
                                    new ArtMeshAuthoringSnapshot.Coordinate("p-eye-y", 1f))));
            final var forms = new ArrayList<ArtMeshAuthoringSnapshot.Form>();
            for (final Map.Entry<String, List<Point2>> e : formPositions.entrySet()) {
                forms.add(new ArtMeshAuthoringSnapshot.Form(e.getKey(), e.getValue(), 500));
            }
            return new ArtMeshAuthoringSnapshot(
                    id(),
                    "src-eyelid",
                    sourceGeometry,
                    List.of(axisX, axisY),
                    cells,
                    forms,
                    List.of(new ArtMeshAuthoringSnapshot.MorphKey("p-morph-smile", "form-morph-1", Optional.of(1.0f))));
        }

        @Override
        public void setOrdinaryKeyformPositions(
                final ArtMeshAuthoringSnapshot expected, final List<ArtMeshKeyformPositions> edits) {
            if (!expected.equals(authoringSnapshot())) {
                throw new IllegalStateException("CAS mismatch");
            }
            for (final ArtMeshKeyformPositions edit : edits) {
                if ("form-0-0".equals(edit.formGuid())) {
                    throw new UnsupportedOperationException("Cannot write default form");
                }
                formPositions.put(edit.formGuid(), List.copyOf(edit.positions()));
            }
        }

        @Override
        public ArtMeshMorphKeyform morphKeyform(final String parameterGuid, final float keyValue) {
            if (!"p-morph-smile".equals(parameterGuid) || Math.abs(keyValue - 1.0f) > 1e-5f) {
                throw new NoSuchElementException("Unknown morph key");
            }
            return new ArtMeshMorphKeyform() {
                @Override
                public String parameterGuid() {
                    return parameterGuid;
                }

                @Override
                public float keyValue() {
                    return keyValue;
                }

                @Override
                public ArtMeshAuthoringSnapshot.Form snapshot() {
                    return new ArtMeshAuthoringSnapshot.Form("form-morph-1", formPositions.get("form-morph-1"), 500);
                }

                @Override
                public ArtMeshAuthoringSnapshot.Form baseSnapshot() {
                    return new ArtMeshAuthoringSnapshot.Form("form-0-0", formPositions.get("form-0-0"), 500);
                }

                @Override
                public void setPositions(final List<Point2> positions) {
                    if (positions.size() != sourceGeometry.positions().size()) {
                        throw new IllegalArgumentException("Morph vertex count mismatch");
                    }
                    formPositions.put("form-morph-1", List.copyOf(positions));
                }
            };
        }

        private static final IntSequence EMPTY_INTS = new IntSequence() {
            @Override
            public int size() {
                return 0;
            }

            @Override
            public int get(final int index) {
                throw new IndexOutOfBoundsException(index);
            }
        };

        private static final FloatSequence EMPTY_FLOATS = new FloatSequence() {
            @Override
            public int size() {
                return 0;
            }

            @Override
            public float get(final int index) {
                throw new IndexOutOfBoundsException(index);
            }
        };

        @Override
        public IntSequence masks() {
            return EMPTY_INTS;
        }

        @Override
        public FloatSequence vertexPositions() {
            return EMPTY_FLOATS;
        }

        @Override
        public FloatSequence vertexUvs() {
            return EMPTY_FLOATS;
        }

        @Override
        public IntSequence indices() {
            return EMPTY_INTS;
        }

        @Override
        public Color multiplyColor() {
            return new Color(1f, 1f, 1f, 1f);
        }

        @Override
        public Color screenColor() {
            return new Color(0f, 0f, 0f, 0f);
        }

        @Override
        public int parentPartIndex() {
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return EMPTY_INTS;
        }
    }

    private static final class FakeGlue implements Glue {
        private final GlueId id;
        private final ArtMeshId drawableA;
        private final ArtMeshId drawableB;
        List<GlueVertexBinding> bindings;

        FakeGlue(
                final String id,
                final String drawableA,
                final String drawableB,
                final List<GlueVertexBinding> bindings) {
            this.id = new GlueId(id);
            this.drawableA = new ArtMeshId(drawableA);
            this.drawableB = new ArtMeshId(drawableB);
            this.bindings = new ArrayList<>(bindings);
        }

        @Override
        public GlueId id() {
            return id;
        }

        @Override
        public int drawableA() {
            return 0;
        }

        @Override
        public int drawableB() {
            return 1;
        }

        @Override
        public ArtMeshId drawableAId() {
            return drawableA;
        }

        @Override
        public ArtMeshId drawableBId() {
            return drawableB;
        }

        @Override
        public IntSequence parameters() {
            return FakeRiggedDrawable.EMPTY_INTS;
        }

        @Override
        public List<GlueVertexBinding> vertexBindings() {
            return List.copyOf(bindings);
        }

        @Override
        public void setVertexBindings(final List<GlueVertexBinding> next) {
            this.bindings = new ArrayList<>(next);
        }
    }

    private record FakeModel(Drawable mesh, List<Glue> glueList) implements CubismModel {
        @Override
        public ModelId id() {
            return new ModelId("model-1");
        }

        @Override
        public void update() {}

        @Override
        public Parameters parameters() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Deformers deformers() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Drawables drawables() {
            return new Drawables() {
                @Override
                public List<Drawable> all() {
                    return List.of(mesh);
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    if (mesh.id().equals(id)) {
                        return mesh;
                    }
                    throw new NoSuchElementException("Unknown drawable: " + id.value());
                }
            };
        }

        @Override
        public Glues glues() {
            return new Glues() {
                @Override
                public List<Glue> all() {
                    return glueList;
                }

                @Override
                public Glue find(final GlueId id) {
                    return glueList.stream()
                            .filter(g -> g.id().equals(id))
                            .findFirst()
                            .orElseThrow(() -> new NoSuchElementException("Unknown glue: " + id.value()));
                }
            };
        }
    }
}
