package dev.turboism.plugin.mcp.domain.mesh;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.skinning.McpSkinningDomain;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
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
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpSkinningDomain.TRANSFER_WEIGHTS_PREVIEW,
                                Map.of("sourceArtMeshId", "src", "targetArtMeshId", "dst")))
                        .get("code"));
        assertEquals(
                "UNAVAILABLE",
                result(tools.call(
                                McpSkinningDomain.CLEANUP_WEIGHTS,
                                Map.of("artMeshId", "mesh", "maxInfluences", 2, "cutoff", 0.05, "dryRun", true)))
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
    void weightTransferPreviewIsReadOnlyAndApplyUsesSingleUndoGroupWithStaleProtection() {
        final StatefulTransferHarness harness = new StatefulTransferHarness();
        final McpToolCatalog tools = harness.tools();

        // Preview does zero writes and does not grow Undo history
        final Map<?, ?> preview = result(tools.call(
                McpSkinningDomain.TRANSFER_WEIGHTS_PREVIEW,
                Map.of(
                        "sourceArtMeshId",
                        "SrcMesh",
                        "targetArtMeshId",
                        "DstMesh",
                        "mode",
                        "INTERPOLATE",
                        "glueMapping",
                        Map.of("GlueSrcA", "GlueDstA", "GlueSrcB", "GlueDstB"))));
        assertEquals(true, preview.get("ok"));
        assertEquals("OK", preview.get("code"));
        assertEquals(2, preview.get("matchedVertices"));
        assertEquals(1, preview.get("unmatchedVertices"));
        assertEquals(List.of(2), preview.get("unmatchedVertexIndices"));
        assertEquals(false, preview.get("unmatchedVertexIndicesTruncated"));
        assertEquals(0, harness.historySize());
        assertTrue(harness.glueBindings("GlueDstA").isEmpty());
        final Map<?, ?> initialState = assertInstanceOf(Map.class, preview.get("state"));

        // Apply with stale expectedState is rejected with REJECTED_STALE and zero writes
        final Map<String, Object> staleState = new LinkedHashMap<>();
        staleState.put("documentId", initialState.get("documentId"));
        staleState.put("modelId", initialState.get("modelId"));
        staleState.put("historyGeneration", initialState.get("historyGeneration"));
        staleState.put("historyRevision", 999L);
        final Map<?, ?> staleRes = result(tools.call(
                McpSkinningDomain.TRANSFER_WEIGHTS_APPLY,
                Map.of(
                        "expectedState",
                        staleState,
                        "sourceArtMeshId",
                        "SrcMesh",
                        "targetArtMeshId",
                        "DstMesh",
                        "mode",
                        "INTERPOLATE",
                        "glueMapping",
                        Map.of("GlueSrcA", "GlueDstA", "GlueSrcB", "GlueDstB"))));
        assertEquals(false, staleRes.get("ok"));
        assertEquals("REJECTED_STALE", staleRes.get("code"));
        assertEquals("REJECTED_STALE", staleRes.get("outcome"));
        assertEquals(0, harness.historySize());

        // Apply with current expectedState commits both Glues in ONE Undo group
        final Map<?, ?> applied = result(tools.call(
                McpSkinningDomain.TRANSFER_WEIGHTS_APPLY,
                Map.of(
                        "expectedState",
                        initialState,
                        "sourceArtMeshId",
                        "SrcMesh",
                        "targetArtMeshId",
                        "DstMesh",
                        "mode",
                        "INTERPOLATE",
                        "glueMapping",
                        Map.of("GlueSrcA", "GlueDstA", "GlueSrcB", "GlueDstB"))));
        assertEquals(true, applied.get("ok"));
        assertEquals("APPLIED", applied.get("outcome"));
        assertEquals(1, harness.historySize());
        assertEquals(2, harness.glueBindings("GlueDstA").size());
        assertEquals(2, harness.glueBindings("GlueDstB").size());

        // Single Undo restores both Glues to empty; Redo restores both Glues
        harness.undo();
        assertTrue(harness.glueBindings("GlueDstA").isEmpty());
        assertTrue(harness.glueBindings("GlueDstB").isEmpty());
        harness.redo();
        assertEquals(2, harness.glueBindings("GlueDstA").size());
        assertEquals(2, harness.glueBindings("GlueDstB").size());
    }

    @Test
    void cleanupWeightsSupportsDryRunSingleUndoGroupAndRejectPolicy() {
        final StatefulTransferHarness harness = new StatefulTransferHarness();
        harness.setGlueBindings(
                "GlueDstA",
                List.of(new GlueVertexBinding(0, 0, 0.6F, 0.4F), new GlueVertexBinding(1, 1, 0.04F, 0.96F)));
        harness.setGlueBindings(
                "GlueDstB",
                List.of(new GlueVertexBinding(0, 0, 0.3F, 0.7F), new GlueVertexBinding(1, 1, 0.02F, 0.98F)));
        final McpToolCatalog tools = harness.tools();

        // Dry run requires no expectedState, mutates nothing, adds no Undo entry
        final Map<?, ?> dryRun = result(tools.call(
                McpSkinningDomain.CLEANUP_WEIGHTS,
                Map.of(
                        "artMeshId",
                        "DstMesh",
                        "maxInfluences",
                        2,
                        "cutoff",
                        0.1,
                        "emptyVertexPolicy",
                        "KEEP_DOMINANT",
                        "dryRun",
                        true)));
        assertEquals(true, dryRun.get("ok"));
        assertEquals("DRY_RUN", dryRun.get("outcome"));
        assertEquals(true, dryRun.get("changed"));
        assertEquals(1, dryRun.get("fallbackVertices"));
        assertEquals(0, harness.historySize());
        final Map<?, ?> state = assertInstanceOf(Map.class, dryRun.get("state"));

        // REJECT policy returns EMPTY_VERTEX_WEIGHTS with zero history changes
        final Map<?, ?> rejected = result(tools.call(
                McpSkinningDomain.CLEANUP_WEIGHTS,
                Map.of(
                        "expectedState",
                        state,
                        "artMeshId",
                        "DstMesh",
                        "maxInfluences",
                        2,
                        "cutoff",
                        0.1,
                        "emptyVertexPolicy",
                        "REJECT",
                        "dryRun",
                        false)));
        assertEquals(false, rejected.get("ok"));
        assertEquals("EMPTY_VERTEX_WEIGHTS", rejected.get("code"));
        assertEquals(0, harness.historySize());

        // Apply cleanup commits in a single Undo group and supports Undo/Redo
        final Map<?, ?> applied = result(tools.call(
                McpSkinningDomain.CLEANUP_WEIGHTS,
                Map.of(
                        "expectedState",
                        state,
                        "artMeshId",
                        "DstMesh",
                        "maxInfluences",
                        2,
                        "cutoff",
                        0.1,
                        "emptyVertexPolicy",
                        "KEEP_DOMINANT",
                        "dryRun",
                        false)));
        assertEquals(true, applied.get("ok"));
        assertEquals("APPLIED", applied.get("outcome"));
        assertEquals(1, harness.historySize());
        assertEquals(1, harness.glueBindings("GlueDstB").size());

        harness.undo();
        assertEquals(2, harness.glueBindings("GlueDstB").size());
        harness.redo();
        assertEquals(1, harness.glueBindings("GlueDstB").size());
    }

    private static McpToolCatalog tools(final SkinningService service) {
        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "skinning" -> service;
                    case "skinningWeightTransfer" -> SkinningWeightTransferService.unavailable();
                    case "model" -> CubismModelAccess.unavailable();
                    case "activeDocument" -> Optional.empty();
                    case "history" -> CubismHistory.unavailable();
                    case "authoringTransactions" -> AuthoringTransactionService.unavailable();
                    default -> throw new AssertionError(method.getName());
                });
        return new McpSkinningDomain(facade, new McpExecutionBridge(new FakeDirectUiScheduler())).tools();
    }

    private static Map<?, ?> result(final Map<String, Object> envelope) {
        return assertInstanceOf(Map.class, envelope.get("structuredContent"));
    }

    private static final class StatefulTransferHarness {
        private final LinkedHashMap<String, FakeDrawable> drawables = new LinkedHashMap<>();
        private final LinkedHashMap<String, FakeGlue> glues = new LinkedHashMap<>();
        private final Deque<Map<String, List<GlueVertexBinding>>> undoStack = new ArrayDeque<>();
        private final Deque<Map<String, List<GlueVertexBinding>>> redoStack = new ArrayDeque<>();
        private long revision = 1L;

        StatefulTransferHarness() {
            final ArtMeshGeometry srcGeom = quad(0.0F, 0.0F, 1.0F, 1.0F);
            final ArtMeshGeometry dstGeom = mesh(
                    List.of(new Point2(0.5F, 0.5F), new Point2(0.0F, 0.0F), new Point2(5.0F, 5.0F)), List.of(0, 1, 2));
            drawables.put("SrcMesh", new FakeDrawable("SrcMesh", srcGeom));
            drawables.put("DstMesh", new FakeDrawable("DstMesh", dstGeom));
            drawables.put("BoneA", new FakeDrawable("BoneA", srcGeom));
            drawables.put("BoneB", new FakeDrawable("BoneB", srcGeom));
            glues.put(
                    "GlueSrcA",
                    new FakeGlue(
                            "GlueSrcA",
                            "SrcMesh",
                            "BoneA",
                            List.of(
                                    new GlueVertexBinding(0, 0, 1.0F, 0.0F),
                                    new GlueVertexBinding(1, 1, 0.0F, 1.0F),
                                    new GlueVertexBinding(2, 2, 0.0F, 1.0F),
                                    new GlueVertexBinding(3, 3, 1.0F, 0.0F))));
            glues.put(
                    "GlueSrcB",
                    new FakeGlue(
                            "GlueSrcB",
                            "SrcMesh",
                            "BoneB",
                            List.of(
                                    new GlueVertexBinding(0, 0, 0.0F, 1.0F),
                                    new GlueVertexBinding(1, 1, 1.0F, 0.0F),
                                    new GlueVertexBinding(2, 2, 1.0F, 0.0F),
                                    new GlueVertexBinding(3, 3, 0.0F, 1.0F))));
            glues.put("GlueDstA", new FakeGlue("GlueDstA", "DstMesh", "BoneA", List.of()));
            glues.put("GlueDstB", new FakeGlue("GlueDstB", "DstMesh", "BoneB", List.of()));
        }

        void setGlueBindings(final String glueId, final List<GlueVertexBinding> bindings) {
            glues.get(glueId).setVertexBindings(bindings);
        }

        List<GlueVertexBinding> glueBindings(final String glueId) {
            return glues.get(glueId).vertexBindings();
        }

        int historySize() {
            return undoStack.size();
        }

        void undo() {
            final Map<String, List<GlueVertexBinding>> prev = undoStack.pop();
            redoStack.push(snapshotGlues());
            restoreGlues(prev);
            revision++;
        }

        void redo() {
            final Map<String, List<GlueVertexBinding>> next = redoStack.pop();
            undoStack.push(snapshotGlues());
            restoreGlues(next);
            revision++;
        }

        McpToolCatalog tools() {
            final CubismModel model = buildModel();
            final AuthoringTransactionService tx = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    final Map<String, List<GlueVertexBinding>> before = snapshotGlues();
                    final HistorySnapshot beforeSnap = new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE,
                            1L,
                            revision,
                            0,
                            List.of(),
                            !undoStack.isEmpty(),
                            !redoStack.isEmpty());
                    try {
                        final T value = work.run();
                        undoStack.push(before);
                        redoStack.clear();
                        revision++;
                        final HistorySnapshot afterSnap = new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE,
                                1L,
                                revision,
                                0,
                                List.of(),
                                !undoStack.isEmpty(),
                                !redoStack.isEmpty());
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-" + revision,
                                options.label(),
                                beforeSnap,
                                afterSnap,
                                Optional.of("entry-" + revision));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (RuntimeException failure) {
                        restoreGlues(before);
                        throw failure;
                    } catch (Exception checked) {
                        restoreGlues(before);
                        throw new RuntimeException(checked);
                    }
                }
            };
            final CubismHistory history = new CubismHistory() {
                @Override
                public dev.turboism.sdk.cubism.history.HistorySnapshot snapshot() {
                    return new dev.turboism.sdk.cubism.history.HistorySnapshot(
                            dev.turboism.sdk.cubism.history.HistorySnapshot.Availability.AVAILABLE,
                            1L,
                            revision,
                            0,
                            List.of(),
                            !undoStack.isEmpty(),
                            !redoStack.isEmpty());
                }

                @Override
                public HistoryMoveResult moveTo(
                        final long expectedGeneration, final long expectedRevision, final int position) {
                    throw new UnsupportedOperationException("moveTo");
                }
            };
            final dev.turboism.sdk.cubism.DocumentSnapshot doc = new dev.turboism.sdk.cubism.DocumentSnapshot(
                    "doc-1",
                    "model.cmo3",
                    "model.cmo3",
                    Optional.empty(),
                    Optional.of(new dev.turboism.sdk.cubism.ModelSnapshot(
                            "model-1", "Model", List.of(), List.of(), List.of(), List.of())),
                    dev.turboism.sdk.cubism.DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty());
            final CubismModelAccess modelAccess = new CubismModelAccess() {
                @Override
                public boolean isAvailable() {
                    return true;
                }

                @Override
                public CubismModel active() {
                    return model;
                }
            };
            final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, arguments) -> switch (method.getName()) {
                        case "skinning" -> SkinningService.unavailable();
                        case "skinningWeightTransfer" -> SkinningWeightTransferService.forModel(model, tx);
                        case "model" -> modelAccess;
                        case "activeDocument" -> Optional.of(doc);
                        case "history" -> history;
                        case "authoringTransactions" -> tx;
                        default -> throw new AssertionError(method.getName());
                    });
            return new McpSkinningDomain(facade, new McpExecutionBridge(new FakeDirectUiScheduler())).tools();
        }

        private Map<String, List<GlueVertexBinding>> snapshotGlues() {
            final LinkedHashMap<String, List<GlueVertexBinding>> snap = new LinkedHashMap<>();
            for (final Map.Entry<String, FakeGlue> e : glues.entrySet()) {
                snap.put(e.getKey(), List.copyOf(e.getValue().vertexBindings()));
            }
            return snap;
        }

        private void restoreGlues(final Map<String, List<GlueVertexBinding>> snap) {
            for (final Map.Entry<String, List<GlueVertexBinding>> e : snap.entrySet()) {
                glues.get(e.getKey()).setVertexBindings(e.getValue());
            }
        }

        private CubismModel buildModel() {
            final Drawables drawableRepo = new Drawables() {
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
            final Glues glueRepo = new Glues() {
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
            };
            return (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "drawables" -> drawableRepo;
                        case "glues" -> glueRepo;
                        case "openReadScope" -> CubismModel.ReadScope.NOOP;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        private static ArtMeshGeometry quad(final float x0, final float y0, final float x1, final float y1) {
            return mesh(
                    List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1)),
                    List.of(0, 1, 2, 0, 2, 3));
        }

        private static ArtMeshGeometry mesh(final List<Point2> positions, final List<Integer> triangles) {
            final ArrayList<Point2> uvs = new ArrayList<>(positions.size());
            for (int i = 0; i < positions.size(); i++) uvs.add(new Point2(0.0F, 0.0F));
            return new ArtMeshGeometry(positions, uvs, triangles);
        }
    }

    private static final class FakeDrawable implements Drawable {
        private final ArtMeshId id;
        private final ArtMeshGeometry geometry;

        FakeDrawable(final String id, final ArtMeshGeometry geometry) {
            this.id = new ArtMeshId(id);
            this.geometry = geometry;
        }

        @Override
        public ArtMeshId id() {
            return id;
        }

        @Override
        public ArtMeshGeometry geometry() {
            return geometry;
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            return new ArtMeshAuthoringSnapshot(
                    id, "guid-" + id.value(), geometry, List.of(), List.of(), List.of(), List.of());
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
            return 500;
        }

        @Override
        public float getOpacity() {
            return 1.0F;
        }

        @Override
        public IntSequence masks() {
            return EMPTY_INTS;
        }

        @Override
        public IntSequence parameters() {
            return EMPTY_INTS;
        }

        @Override
        public int parentDeformerIndex() {
            return -1;
        }

        @Override
        public int parentPartIndex() {
            return -1;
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
            return new Color(1.0F, 1.0F, 1.0F, 1.0F);
        }

        @Override
        public Color screenColor() {
            return new Color(0.0F, 0.0F, 0.0F, 1.0F);
        }
    }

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

    private static final class FakeGlue implements Glue {
        private final GlueId id;
        private final ArtMeshId drawableA;
        private final ArtMeshId drawableB;
        private List<GlueVertexBinding> bindings;

        FakeGlue(
                final String id,
                final String drawableA,
                final String drawableB,
                final List<GlueVertexBinding> bindings) {
            this.id = new GlueId(id);
            this.drawableA = new ArtMeshId(drawableA);
            this.drawableB = new ArtMeshId(drawableB);
            this.bindings = List.copyOf(bindings);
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
        public IntSequence parameters() {
            return EMPTY_INTS;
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
        public List<GlueVertexBinding> vertexBindings() {
            return bindings;
        }

        @Override
        public void setVertexBindings(final List<GlueVertexBinding> newBindings) {
            this.bindings = List.copyOf(newBindings);
        }
    }
}
