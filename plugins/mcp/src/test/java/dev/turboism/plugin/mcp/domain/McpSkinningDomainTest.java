package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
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
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class McpSkinningDomainTest {
    @Test
    void schemasAndUnavailableServiceRemainDiscoverableWithoutHostClasses() {
        final McpToolCatalog tools = tools(SkinningService.unavailable());
        assertEquals(7, tools.definitions().size());
        assertTrue(tools.definitions().stream()
                .allMatch(d -> d.containsKey("inputSchema") && d.containsKey("outputSchema")));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpSkinningDomain.INSPECT, Map.of())).get("availability"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpSkinningDomain.APPLY,
                                Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("root", "tip"))))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(McpSkinningDomain.APPLY_FROM_DEFORM_PATH, Map.of("artMeshId", "mesh")))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpSkinningDomain.APPLY_MULTI,
                                Map.of(
                                        "artMeshIds",
                                        List.of("mesh1", "mesh2"),
                                        "rotationDeformerIds",
                                        List.of("root", "tip"))))
                        .get("code"));
    }

    @Test
    void inspectProjectsCandidatesAndCurveExtensionsAndApplyPreservesOrderedChain() {
        final SkinningService.RotationCurveExtension curveExt = new SkinningService.RotationCurveExtension(
                "root",
                List.of(
                        new SkinningService.CurveExtensionElement("root", 0.0f, true),
                        new SkinningService.CurveExtensionElement("tip", 1.0f, true)));
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                return new Inspection(
                        true, List.of("mesh"), List.of(List.of("root", "tip")), List.of("existing"), List.of(curveExt));
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                assertEquals("mesh", artMeshId);
                assertEquals(List.of("root", "tip"), chain);
                return List.of("created");
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> inspect = result(tools.call(McpSkinningDomain.INSPECT, Map.of()));
        assertEquals(List.of(List.of("root", "tip")), inspect.get("rotationChains"));
        assertEquals(List.of("existing"), inspect.get("glueIds"));
        final List<?> projectedExtensions = assertInstanceOf(List.class, inspect.get("rotationCurveExtensions"));
        assertEquals(1, projectedExtensions.size());
        final Map<?, ?> extMap = assertInstanceOf(Map.class, projectedExtensions.get(0));
        assertEquals("root", extMap.get("rootRotationDeformerId"));
        final List<?> elements = assertInstanceOf(List.class, extMap.get("elements"));
        assertEquals(2, elements.size());
        final Map<?, ?> apply = result(tools.call(
                McpSkinningDomain.APPLY, Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("root", "tip"))));
        assertEquals(true, apply.get("ok"));
        assertEquals(List.of("created"), apply.get("createdGlueIds"));
    }

    @Test
    void applyFromDeformPathForwardsAllParametersAndProjectsCurveExtension() {
        final java.util.concurrent.atomic.AtomicReference<SkinningService.DeformPathSkinningRequest> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        final SkinningService.RotationCurveExtension ext = new SkinningService.RotationCurveExtension(
                "RotA",
                List.of(
                        new SkinningService.CurveExtensionElement("RotA", 0.0f, true),
                        new SkinningService.CurveExtensionElement("RotB", 1.0f, true)));
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                throw new AssertionError();
            }

            @Override
            public DeformPathSkinningResult applyFromDeformPath(final DeformPathSkinningRequest request) {
                captured.set(request);
                return new DeformPathSkinningResult(
                        request.artMeshId(),
                        List.of("RotA", "RotB"),
                        List.of("Glue1", "Glue2"),
                        java.util.Optional.of(ext));
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> response = result(tools.call(
                McpSkinningDomain.APPLY_FROM_DEFORM_PATH,
                Map.of(
                        "artMeshId",
                        "Mesh1",
                        "curveId",
                        "Curve1",
                        "editLevel",
                        2,
                        "additionalArtMeshIds",
                        List.of("Mesh2"),
                        "weightAlgorithm",
                        "DISTANCE",
                        "power",
                        2.0)));
        assertEquals(true, response.get("ok"));
        assertEquals(List.of("Mesh1", "Mesh2"), response.get("artMeshIds"));
        assertEquals(List.of("RotA", "RotB"), response.get("createdRotationDeformerIds"));
        assertEquals(List.of("Glue1", "Glue2"), response.get("createdGlueIds"));
        final List<?> projectedExts = assertInstanceOf(List.class, response.get("rotationCurveExtensions"));
        assertEquals(1, projectedExts.size());
        final Map<?, ?> projectedExt = assertInstanceOf(Map.class, projectedExts.get(0));
        assertEquals("RotA", projectedExt.get("rootRotationDeformerId"));
        assertNotNull(captured.get());
        assertEquals("Mesh1", captured.get().artMeshId());
        assertEquals(java.util.Optional.of("Curve1"), captured.get().curveId());
        assertEquals(java.util.Optional.of(2), captured.get().editLevel());
        assertEquals(List.of("Mesh2"), captured.get().additionalArtMeshIds());
        assertEquals(
                SkinningService.WeightAlgorithm.DISTANCE,
                captured.get().options().weightAlgorithm());
        assertEquals(2.0f, captured.get().options().power());
    }

    @Test
    void applyMultiForwardsArtMeshesChainAndOptionsAndReturnsPerMeshGlues() {
        final java.util.concurrent.atomic.AtomicReference<SkinningService.MultiApplyRequest> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                throw new AssertionError();
            }

            @Override
            public MultiApplyResult applyMulti(final MultiApplyRequest request) {
                captured.set(request);
                return new MultiApplyResult(
                        Map.of("Mesh1", List.of("Glue1"), "Mesh2", List.of("Glue2")), List.of("Glue1", "Glue2"));
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> response = result(tools.call(
                McpSkinningDomain.APPLY_MULTI,
                Map.of(
                        "artMeshIds",
                        List.of("Mesh1", "Mesh2"),
                        "rotationDeformerIds",
                        List.of("root", "tip"),
                        "weightAlgorithm",
                        "SIMPLE_CURVE",
                        "power",
                        1.75)));
        assertEquals(true, response.get("ok"));
        assertEquals(List.of("Glue1", "Glue2"), response.get("createdGlueIds"));
        final Map<?, ?> byMesh = assertInstanceOf(Map.class, response.get("createdGlueIdsByArtMesh"));
        assertEquals(List.of("Glue1"), byMesh.get("Mesh1"));
        assertEquals(List.of("Glue2"), byMesh.get("Mesh2"));
        assertNotNull(captured.get());
        assertEquals(List.of("Mesh1", "Mesh2"), captured.get().artMeshIds());
        assertEquals(List.of("root", "tip"), captured.get().rotationDeformerIds());
        assertEquals(
                SkinningService.WeightAlgorithm.SIMPLE_CURVE,
                captured.get().options().weightAlgorithm());
        assertEquals(1.75f, captured.get().options().power());
    }

    @Test
    void applyForwardsSkinningOptionsWhenSpecified() {
        final java.util.concurrent.atomic.AtomicReference<SkinningService.ApplyRequest> captured =
                new java.util.concurrent.atomic.AtomicReference<>();
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> chain) {
                throw new AssertionError("Expected ApplyRequest overload");
            }

            @Override
            public List<String> apply(final ApplyRequest request) {
                captured.set(request);
                return List.of("glue-opt");
            }
        };
        final McpToolCatalog tools = tools(service);
        final Map<?, ?> apply = result(tools.call(
                McpSkinningDomain.APPLY,
                Map.of(
                        "artMeshId",
                        "mesh",
                        "rotationDeformerIds",
                        List.of("root", "tip"),
                        "weightAlgorithm",
                        "DISTANCE",
                        "power",
                        2.5)));
        assertEquals(true, apply.get("ok"));
        assertEquals(List.of("glue-opt"), apply.get("createdGlueIds"));
        assertNotNull(captured.get());
        assertEquals(
                SkinningService.WeightAlgorithm.DISTANCE,
                captured.get().options().weightAlgorithm());
        assertEquals(2.5f, captured.get().options().power());
    }

    @Test
    void invalidAndUnsupportedInputsNeverReachNativeProvider() {
        final SkinningService service = new SkinningService() {
            @Override
            public Inspection inspect() {
                throw new AssertionError();
            }

            @Override
            public List<String> apply(final String mesh, final List<String> chain) {
                throw new AssertionError();
            }
        };
        final McpToolCatalog tools = tools(service);
        assertEquals(
                "INVALID_ARGUMENT",
                result(tools.call(
                                McpSkinningDomain.APPLY,
                                Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("same", "same"))))
                        .get("code"));
        assertThrows(
                IllegalArgumentException.class,
                () -> tools.call(
                        McpSkinningDomain.APPLY, Map.of("artMeshId", "mesh", "rotationDeformerIds", List.of("root"))));
        assertThrows(
                IllegalArgumentException.class,
                () -> tools.call(
                        McpSkinningDomain.APPLY,
                        Map.of(
                                "artMeshId",
                                "mesh",
                                "rotationDeformerIds",
                                List.of("root", "tip"),
                                "autoGenerateMesh",
                                true)));
    }

    @Test
    void transferWeightsPreviewIsReadOnlyAndApplyUsesSingleUndoGroupWithStaleCheck() {
        final FakeWeightHost host = new FakeWeightHost();
        final ArtMeshGeometry srcGeom =
                mesh(List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10)), List.of(0, 1, 2));
        final ArtMeshGeometry dstGeom = mesh(List.of(new Point2(2.5f, 2.5f), new Point2(30f, 30f)), List.of());
        host.addDrawable("SrcMesh", srcGeom);
        host.addDrawable("DstMesh", dstGeom);
        host.addDrawable("Proxy1", srcGeom);
        host.addDrawable("Proxy2", srcGeom);
        host.addGlue(
                "SrcG1",
                "SrcMesh",
                "Proxy1",
                List.of(
                        new GlueVertexBinding(0, 0, 1.0f, 0.0f),
                        new GlueVertexBinding(1, 0, 0.2f, 0.8f),
                        new GlueVertexBinding(2, 0, 0.6f, 0.4f)));
        host.addGlue(
                "SrcG2",
                "SrcMesh",
                "Proxy2",
                List.of(
                        new GlueVertexBinding(0, 0, 0.0f, 1.0f),
                        new GlueVertexBinding(1, 0, 0.8f, 0.2f),
                        new GlueVertexBinding(2, 0, 0.4f, 0.6f)));
        host.addGlue("DstG1", "DstMesh", "Proxy1", List.of());
        host.addGlue("DstG2", "DstMesh", "Proxy2", List.of());

        final McpToolCatalog tools =
                new McpSkinningDomain(host.facade(), new McpExecutionBridge(new FakeDirectUiScheduler())).tools();

        // Preview is strictly read-only
        final Map<?, ?> preview = result(tools.call(
                McpSkinningDomain.TRANSFER_WEIGHTS_PREVIEW,
                Map.of(
                        "sourceArtMeshId", "SrcMesh",
                        "targetArtMeshId", "DstMesh",
                        "mode", "INTERPOLATE")));
        assertEquals(true, preview.get("ok"));
        assertEquals(1, preview.get("matchedVertices"));
        assertEquals(1, preview.get("unmatchedVertices"));
        assertEquals(List.of(1), preview.get("unmatchedVertexIndices"));
        assertEquals(0, host.transactionCount);
        assertEquals(1L, host.historyRevision);
        assertTrue(host.glue("DstG1").vertexBindings().isEmpty());
        assertTrue(host.glue("DstG2").vertexBindings().isEmpty());

        final Map<?, ?> stateToken = assertInstanceOf(Map.class, preview.get("state"));

        // Stale expectedState returns REJECTED_STALE with zero mutations
        final Map<?, ?> stale = result(tools.call(
                McpSkinningDomain.TRANSFER_WEIGHTS_APPLY,
                Map.of(
                        "sourceArtMeshId",
                        "SrcMesh",
                        "targetArtMeshId",
                        "DstMesh",
                        "mode",
                        "INTERPOLATE",
                        "expectedState",
                        Map.of(
                                "documentId",
                                "doc-1",
                                "modelId",
                                "model-1",
                                "historyGeneration",
                                1,
                                "historyRevision",
                                999))));
        assertEquals(false, stale.get("ok"));
        assertEquals("REJECTED_STALE", stale.get("code"));
        assertEquals("REJECTED_STALE", stale.get("outcome"));
        assertEquals(0, host.transactionCount);

        // Apply with fresh expectedState updates both Glues in ONE native Undo group
        final Map<?, ?> applied = result(tools.call(
                McpSkinningDomain.TRANSFER_WEIGHTS_APPLY,
                Map.of(
                        "sourceArtMeshId", "SrcMesh",
                        "targetArtMeshId", "DstMesh",
                        "mode", "INTERPOLATE",
                        "expectedState", stateToken)));
        assertEquals(true, applied.get("ok"));
        assertEquals("APPLIED", applied.get("outcome"));
        assertEquals(1, host.transactionCount);
        assertEquals(2L, host.historyRevision);
        assertEquals(1, host.glue("DstG1").vertexBindings().size());
        assertEquals(1, host.glue("DstG2").vertexBindings().size());

        // Single Undo restores both Glues; single Redo reapplies both
        host.undo();
        assertTrue(host.glue("DstG1").vertexBindings().isEmpty());
        assertTrue(host.glue("DstG2").vertexBindings().isEmpty());
        host.redo();
        assertEquals(1, host.glue("DstG1").vertexBindings().size());
        assertEquals(1, host.glue("DstG2").vertexBindings().size());
    }

    @Test
    void cleanupWeightsSupportsDryRunSingleUndoAndRejectsStaleOrEmptyRow() {
        final FakeWeightHost host = new FakeWeightHost();
        final ArtMeshGeometry geom = mesh(List.of(new Point2(0, 0), new Point2(1, 0)), List.of());
        host.addDrawable("Mesh", geom);
        host.addDrawable("P1", geom);
        host.addDrawable("P2", geom);
        host.addGlue(
                "G1",
                "Mesh",
                "P1",
                List.of(new GlueVertexBinding(0, 0, 0.8f, 0.2f), new GlueVertexBinding(1, 0, 0.05f, 0.95f)));
        host.addGlue(
                "G2",
                "Mesh",
                "P2",
                List.of(new GlueVertexBinding(0, 0, 0.05f, 0.95f), new GlueVertexBinding(1, 0, 0.02f, 0.98f)));

        final McpToolCatalog tools =
                new McpSkinningDomain(host.facade(), new McpExecutionBridge(new FakeDirectUiScheduler())).tools();

        // Dry run does not mutate model or history
        final Map<?, ?> dry = result(tools.call(
                McpSkinningDomain.CLEANUP_WEIGHTS,
                Map.of("artMeshId", "Mesh", "maxInfluences", 1, "cutoff", 0.1, "dryRun", true)));
        assertEquals(true, dry.get("ok"));
        assertEquals(true, dry.get("dryRun"));
        assertEquals(false, dry.get("applied"));
        assertEquals(1, dry.get("fallbackVertices"));
        assertEquals(0, host.transactionCount);

        // REJECT policy returns EMPTY_WEIGHT_ROW with offendingVertexIndices
        final Map<?, ?> rejectedEmpty = result(tools.call(
                McpSkinningDomain.CLEANUP_WEIGHTS,
                Map.of(
                        "artMeshId",
                        "Mesh",
                        "maxInfluences",
                        1,
                        "cutoff",
                        0.1,
                        "emptyRowPolicy",
                        "REJECT",
                        "dryRun",
                        true)));
        assertEquals(false, rejectedEmpty.get("ok"));
        assertEquals("EMPTY_WEIGHT_ROW", rejectedEmpty.get("code"));
        assertEquals(List.of(1), rejectedEmpty.get("offendingVertexIndices"));

        // Stale expectedState returns REJECTED_STALE
        final Map<?, ?> stale = result(tools.call(
                McpSkinningDomain.CLEANUP_WEIGHTS,
                Map.of(
                        "artMeshId",
                        "Mesh",
                        "maxInfluences",
                        1,
                        "cutoff",
                        0.1,
                        "expectedState",
                        Map.of(
                                "documentId",
                                "doc-1",
                                "modelId",
                                "model-1",
                                "historyGeneration",
                                1,
                                "historyRevision",
                                42))));
        assertEquals(false, stale.get("ok"));
        assertEquals("REJECTED_STALE", stale.get("code"));
        assertEquals(0, host.transactionCount);

        // Real cleanup executes in 1 Undo group
        final Map<?, ?> cleaned = result(tools.call(
                McpSkinningDomain.CLEANUP_WEIGHTS,
                Map.of(
                        "artMeshId",
                        "Mesh",
                        "maxInfluences",
                        1,
                        "cutoff",
                        0.1,
                        "expectedState",
                        Map.of(
                                "documentId",
                                "doc-1",
                                "modelId",
                                "model-1",
                                "historyGeneration",
                                1,
                                "historyRevision",
                                1))));
        assertEquals(true, cleaned.get("ok"));
        assertEquals(true, cleaned.get("applied"));
        assertEquals(1, host.transactionCount);
        assertTrue(host.glue("G2").vertexBindings().isEmpty());
    }

    private static ArtMeshGeometry mesh(final List<Point2> positions, final List<Integer> triangles) {
        final ArrayList<Point2> uvs = new ArrayList<>(positions.size());
        for (int i = 0; i < positions.size(); i++) {
            uvs.add(new Point2(0, 0));
        }
        return new ArtMeshGeometry(positions, uvs, triangles);
    }

    private static final class FakeWeightHost {
        final Map<String, FakeDrawable> drawables = new LinkedHashMap<>();
        final Map<String, FakeGlue> glues = new LinkedHashMap<>();
        final Deque<Map<String, List<GlueVertexBinding>>> undoStack = new ArrayDeque<>();
        final Deque<Map<String, List<GlueVertexBinding>>> redoStack = new ArrayDeque<>();
        int transactionCount = 0;
        long historyRevision = 1;

        void addDrawable(final String id, final ArtMeshGeometry geom) {
            drawables.put(id, new FakeDrawable(id, geom));
        }

        void addGlue(final String id, final String a, final String b, final List<GlueVertexBinding> bindings) {
            glues.put(id, new FakeGlue(id, a, b, bindings));
        }

        FakeGlue glue(final String id) {
            return glues.get(id);
        }

        void undo() {
            final Map<String, List<GlueVertexBinding>> prev = undoStack.pop();
            redoStack.push(snapshot());
            restore(prev);
            historyRevision++;
        }

        void redo() {
            final Map<String, List<GlueVertexBinding>> next = redoStack.pop();
            undoStack.push(snapshot());
            restore(next);
            historyRevision++;
        }

        private Map<String, List<GlueVertexBinding>> snapshot() {
            final Map<String, List<GlueVertexBinding>> snap = new LinkedHashMap<>();
            for (FakeGlue g : glues.values()) {
                snap.put(g.id, List.copyOf(g.bindings));
            }
            return snap;
        }

        private void restore(final Map<String, List<GlueVertexBinding>> snap) {
            glues.keySet().retainAll(snap.keySet());
            for (Map.Entry<String, List<GlueVertexBinding>> e : snap.entrySet()) {
                glues.get(e.getKey()).bindings = new ArrayList<>(e.getValue());
            }
        }

        CubismFacade facade() {
            final ModelSnapshot modelSnap =
                    new ModelSnapshot("model-1", "Model", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot docSnap = new DocumentSnapshot(
                    "doc-1",
                    "Doc",
                    "Doc.cmo3",
                    Optional.empty(),
                    Optional.of(modelSnap),
                    DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty());
            final Drawables drawableApi = new Drawables() {
                @Override
                public List<Drawable> all() {
                    return List.copyOf(drawables.values());
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    final FakeDrawable d = drawables.get(id.value());
                    if (d == null) throw new NoSuchElementException(id.value());
                    return d;
                }
            };
            final Glues gluesApi = new Glues() {
                @Override
                public List<Glue> all() {
                    return List.copyOf(glues.values());
                }

                @Override
                public Glue find(final GlueId id) {
                    final FakeGlue g = glues.get(id.value());
                    if (g == null) throw new NoSuchElementException(id.value());
                    return g;
                }

                @Override
                public Glue create(
                        final String name,
                        final ArtMeshId drawableA,
                        final ArtMeshId drawableB,
                        final List<GlueVertexBinding> vertexBindings) {
                    final FakeGlue created = new FakeGlue(name, drawableA.value(), drawableB.value(), vertexBindings);
                    glues.put(name, created);
                    return created;
                }
            };
            final CubismModel model = new CubismModel() {
                @Override
                public ModelId id() {
                    return new ModelId("model-1");
                }

                @Override
                public Parameters parameters() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Parts parts() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Drawables drawables() {
                    return drawableApi;
                }

                @Override
                public Deformers deformers() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public Glues glues() {
                    return gluesApi;
                }

                @Override
                public void update() {}
            };
            final CubismHistory historyApi = new CubismHistory() {
                @Override
                public HistorySnapshot snapshot() {
                    return new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE, 1L, historyRevision, 0, List.of(), false, false);
                }

                @Override
                public HistoryMoveResult moveTo(
                        final long expectedGeneration, final long expectedRevision, final int position) {
                    throw new UnsupportedOperationException();
                }
            };
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    final Map<String, List<GlueVertexBinding>> before = snapshot();
                    final HistorySnapshot hBefore = historyApi.snapshot();
                    try {
                        final T value = work.run();
                        undoStack.push(before);
                        redoStack.clear();
                        transactionCount++;
                        historyRevision++;
                        final List<HistoryEntry> entries = List.of(new HistoryEntry(0, options.label(), true));
                        final HistorySnapshot hAfter = new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE, 1L, historyRevision, 1, entries, true, false);
                        return AuthoringTransactionResult.committed(
                                value,
                                new AuthoringTransactionReceipt(
                                        "tx-" + transactionCount,
                                        options.label(),
                                        hBefore,
                                        hAfter,
                                        Optional.of("tx-" + transactionCount)));
                    } catch (Exception ex) {
                        restore(before);
                        return AuthoringTransactionResult.rolledBack(
                                new AuthoringTransactionReceipt(
                                        "tx-fail", options.label(), hBefore, hBefore, Optional.empty()),
                                "test.tx.failed");
                    }
                }
            };
            return new CubismFacade() {
                @Override
                public CubismRuntimeSnapshot runtime() {
                    return null;
                }

                @Override
                public Optional<ProjectSnapshot> activeProject() {
                    return Optional.empty();
                }

                @Override
                public Optional<DocumentSnapshot> activeDocument() {
                    return Optional.of(docSnap);
                }

                @Override
                public Optional<ModelSnapshot> activeModel() {
                    return Optional.of(modelSnap);
                }

                @Override
                public boolean isHostPresent() {
                    return true;
                }

                @Override
                public CubismModelAccess model() {
                    return () -> model;
                }

                @Override
                public CubismHistory history() {
                    return historyApi;
                }

                @Override
                public AuthoringTransactionService authoringTransactions() {
                    return txService;
                }
            };
        }
    }

    private static final class FakeDrawable implements Drawable {
        final String id;
        final ArtMeshGeometry geom;

        FakeDrawable(final String id, final ArtMeshGeometry geom) {
            this.id = id;
            this.geom = geom;
        }

        @Override
        public ArtMeshId id() {
            return new ArtMeshId(id);
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            return new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "src-guid-" + id, geom, List.of(), List.of(), List.of(), List.of());
        }

        @Override
        public ArtMeshGeometry geometry() {
            return geom;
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
            return 0;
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
        public IntSequence masks() {
            return emptyInts();
        }

        @Override
        public FloatSequence vertexPositions() {
            return emptyFloats();
        }

        @Override
        public FloatSequence vertexUvs() {
            return emptyFloats();
        }

        @Override
        public IntSequence indices() {
            return emptyInts();
        }

        @Override
        public Color multiplyColor() {
            return new Color(1, 1, 1, 1);
        }

        @Override
        public Color screenColor() {
            return new Color(0, 0, 0, 1);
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
            return emptyInts();
        }

        private static IntSequence emptyInts() {
            return new IntSequence() {
                @Override
                public int size() {
                    return 0;
                }

                @Override
                public int get(final int index) {
                    throw new IndexOutOfBoundsException(index);
                }
            };
        }

        private static FloatSequence emptyFloats() {
            return new FloatSequence() {
                @Override
                public int size() {
                    return 0;
                }

                @Override
                public float get(final int index) {
                    throw new IndexOutOfBoundsException(index);
                }
            };
        }
    }

    private static final class FakeGlue implements Glue {
        final String id;
        final String a;
        final String b;
        List<GlueVertexBinding> bindings;

        FakeGlue(final String id, final String a, final String b, final List<GlueVertexBinding> bindings) {
            this.id = id;
            this.a = a;
            this.b = b;
            this.bindings = new ArrayList<>(bindings);
        }

        @Override
        public GlueId id() {
            return new GlueId(id);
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
        public IntSequence parameters() {
            return new IntSequence() {
                @Override
                public int size() {
                    return 0;
                }

                @Override
                public int get(final int index) {
                    throw new IndexOutOfBoundsException(index);
                }
            };
        }

        @Override
        public ArtMeshId drawableAId() {
            return new ArtMeshId(a);
        }

        @Override
        public ArtMeshId drawableBId() {
            return new ArtMeshId(b);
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

    private static McpToolCatalog tools(final SkinningService service) {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("skinning")) return service;
                    throw new AssertionError(method.getName());
                });
        return new McpSkinningDomain(facade, new McpExecutionBridge(new FakeDirectUiScheduler())).tools();
    }

    private static Map<?, ?> result(final Map<String, Object> envelope) {
        return assertInstanceOf(Map.class, envelope.get("structuredContent"));
    }
}
