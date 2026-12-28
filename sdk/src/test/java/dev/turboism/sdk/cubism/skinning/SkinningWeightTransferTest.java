package dev.turboism.sdk.cubism.skinning;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.history.HistoryEntry;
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
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyRowPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyWeightRowException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class SkinningWeightTransferTest {

    @Test
    void interpolateComputesExactBarycentricWeightsAndReportsUnmatched() {
        final FakeHost host = new FakeHost();
        // Unit right triangle: v0=(0,0), v1=(10,0), v2=(0,10)
        final ArtMeshGeometry srcGeom =
                mesh(List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10)), List.of(0, 1, 2));
        // Target: t0=(2.5, 2.5) -> bary=(0.5, 0.25, 0.25); t1=(20, 20) -> outside (unmatched)
        final ArtMeshGeometry dstGeom = mesh(List.of(new Point2(2.5f, 2.5f), new Point2(20f, 20f)), List.of());
        host.addDrawable("SrcMesh", srcGeom, srcGeom);
        host.addDrawable("DstMesh", dstGeom, dstGeom);
        host.addDrawable("ProxyA", srcGeom, srcGeom);
        host.addGlue(
                "GlueSrc",
                "SrcMesh",
                "ProxyA",
                List.of(
                        new GlueVertexBinding(0, 0, 1.0f, 0.0f),
                        new GlueVertexBinding(1, 0, 0.2f, 0.8f),
                        new GlueVertexBinding(2, 0, 0.6f, 0.4f)));
        host.addGlue("GlueDst", "DstMesh", "ProxyA", List.of());

        final WeightTransferRequest req = new WeightTransferRequest(
                "SrcMesh",
                "DstMesh",
                TransferMode.INTERPOLATE,
                GeometrySpace.SOURCE,
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                List.of(),
                List.of(),
                Optional.empty());

        final WeightTransferPreview preview =
                host.facade().skinningWeightTransfer().previewWeightTransfer(req);
        assertEquals(2, preview.totalTargetVertices());
        assertEquals(1, preview.matchedVertices());
        assertEquals(1, preview.unmatchedVertices());
        assertEquals(List.of(1), preview.unmatchedVertexIndices());
        assertFalse(preview.unmatchedIndicesTruncated());
        assertEquals(0, host.transactionCount);
        assertTrue(host.glue("GlueDst").vertexBindings().isEmpty());

        final WeightTransferResult applied =
                host.facade().skinningWeightTransfer().applyWeightTransfer(req);
        assertTrue(applied.applied());
        assertEquals(1, host.transactionCount);
        assertEquals(List.of("GlueDst"), applied.updatedGlueIds());
        final List<GlueVertexBinding> bindings = host.glue("GlueDst").vertexBindings();
        assertEquals(1, bindings.size());
        // 0.5*1.0 + 0.25*0.2 + 0.25*0.6 = 0.5 + 0.05 + 0.15 = 0.70
        assertEquals(0, bindings.get(0).vertexIndexA());
        assertEquals(0.70f, bindings.get(0).weightA(), 1e-4f);
        assertEquals(0.30f, bindings.get(0).weightB(), 1e-4f);
    }

    @Test
    void nearestRespectsToleranceAndMarksFarVerticesUnmatched() {
        final FakeHost host = new FakeHost();
        final ArtMeshGeometry srcGeom = mesh(List.of(new Point2(0, 0), new Point2(10, 0)), List.of());
        final ArtMeshGeometry dstGeom =
                mesh(List.of(new Point2(1.0f, 0.0f), new Point2(5.0f, 0.0f), new Point2(9.5f, 0.0f)), List.of());
        host.addDrawable("Src", srcGeom, srcGeom);
        host.addDrawable("Dst", dstGeom, dstGeom);
        host.addDrawable("Proxy", srcGeom, srcGeom);
        host.addGlue(
                "G1",
                "Src",
                "Proxy",
                List.of(new GlueVertexBinding(0, 0, 0.9f, 0.1f), new GlueVertexBinding(1, 0, 0.3f, 0.7f)));
        host.addGlue("G2", "Dst", "Proxy", List.of());

        // Tolerance 1.5 -> t0 matches v0 (dist=1.0), t1 unmatched (dist=5.0), t2 matches v1 (dist=0.5)
        final WeightTransferRequest req = new WeightTransferRequest(
                "Src",
                "Dst",
                TransferMode.NEAREST,
                GeometrySpace.SOURCE,
                Optional.of(1.5f),
                Optional.empty(),
                Map.of("G1", "G2"),
                List.of(),
                List.of(),
                Optional.empty());

        final WeightTransferResult res = host.facade().skinningWeightTransfer().applyWeightTransfer(req);
        assertEquals(2, res.summary().matchedVertices());
        assertEquals(1, res.summary().unmatchedVertices());
        assertEquals(List.of(1), res.summary().unmatchedVertexIndices());
        final List<GlueVertexBinding> bindings = host.glue("G2").vertexBindings();
        assertEquals(2, bindings.size());
        assertEquals(0, bindings.get(0).vertexIndexA());
        assertEquals(0.9f, bindings.get(0).weightA(), 1e-5f);
        assertEquals(2, bindings.get(1).vertexIndexA());
        assertEquals(0.3f, bindings.get(1).weightA(), 1e-5f);

        // Missing or negative tolerance rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> new WeightTransferRequest(
                        "Src",
                        "Dst",
                        TransferMode.NEAREST,
                        GeometrySpace.SOURCE,
                        Optional.empty(),
                        Optional.empty(),
                        Map.of(),
                        List.of(),
                        List.of(),
                        Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new WeightTransferRequest(
                        "Src",
                        "Dst",
                        TransferMode.NEAREST,
                        GeometrySpace.SOURCE,
                        Optional.of(-0.1f),
                        Optional.empty(),
                        Map.of(),
                        List.of(),
                        List.of(),
                        Optional.empty()));
    }

    @Test
    void topologyTransfersDirectlyAndRejectsTopologyMismatch() {
        final FakeHost host = new FakeHost();
        final ArtMeshGeometry tri =
                mesh(List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10)), List.of(0, 1, 2));
        final ArtMeshGeometry sameTopoMoved =
                mesh(List.of(new Point2(50, 50), new Point2(60, 50), new Point2(50, 60)), List.of(0, 1, 2));
        final ArtMeshGeometry diffTopo =
                mesh(List.of(new Point2(0, 0), new Point2(10, 0), new Point2(0, 10)), List.of(0, 2, 1));
        host.addDrawable("Src", tri, tri);
        host.addDrawable("DstSame", sameTopoMoved, sameTopoMoved);
        host.addDrawable("DstDiff", diffTopo, diffTopo);
        host.addDrawable("Proxy", tri, tri);
        host.addGlue(
                "GSrc",
                "Src",
                "Proxy",
                List.of(
                        new GlueVertexBinding(0, 0, 0.8f, 0.2f),
                        new GlueVertexBinding(1, 0, 0.5f, 0.5f),
                        new GlueVertexBinding(2, 0, 0.2f, 0.8f)));
        host.addGlue("GDst", "DstSame", "Proxy", List.of());

        final WeightTransferResult ok = host.facade()
                .skinningWeightTransfer()
                .applyWeightTransfer(new WeightTransferRequest(
                        "Src",
                        "DstSame",
                        TransferMode.TOPOLOGY,
                        GeometrySpace.SOURCE,
                        Optional.empty(),
                        Optional.empty(),
                        Map.of("GSrc", "GDst"),
                        List.of(),
                        List.of(),
                        Optional.empty()));
        assertEquals(3, ok.summary().matchedVertices());
        assertEquals(0, ok.summary().unmatchedVertices());
        assertEquals(0.8f, host.glue("GDst").vertexBindings().get(0).weightA(), 1e-5f);
        assertEquals(0.5f, host.glue("GDst").vertexBindings().get(1).weightA(), 1e-5f);
        assertEquals(0.2f, host.glue("GDst").vertexBindings().get(2).weightA(), 1e-5f);

        // Mismatched triangle indices rejected
        assertThrows(
                IllegalArgumentException.class,
                () -> host.facade()
                        .skinningWeightTransfer()
                        .previewWeightTransfer(new WeightTransferRequest(
                                "Src",
                                "DstDiff",
                                TransferMode.TOPOLOGY,
                                GeometrySpace.SOURCE,
                                Optional.empty(),
                                Optional.empty(),
                                Map.of(),
                                List.of(),
                                List.of(),
                                Optional.empty())));
    }

    @Test
    void mirrorAxisProjectsSourceCoordinatesAndHandlesReversedSideOrientation() {
        final FakeHost host = new FakeHost();
        // Left sleeve triangle at x in [-10, 0]
        final ArtMeshGeometry leftMesh =
                mesh(List.of(new Point2(-10, 0), new Point2(0, 0), new Point2(-10, 10)), List.of(0, 1, 2));
        // Right sleeve target vertex at x=5, y=2.5 -> mirrors to x=-5, y=2.5 (bary: v0=0.25, v1=0.5, v2=0.25)
        final ArtMeshGeometry rightMesh = mesh(List.of(new Point2(5.0f, 2.5f)), List.of());
        host.addDrawable("LeftSleeve", leftMesh, leftMesh);
        host.addDrawable("RightSleeve", rightMesh, rightMesh);
        host.addDrawable("LeftProxy", leftMesh, leftMesh);
        host.addDrawable("RightProxy", rightMesh, rightMesh);
        host.addGlue(
                "LeftGlue",
                "LeftSleeve",
                "LeftProxy",
                List.of(
                        new GlueVertexBinding(0, 0, 1.0f, 0.0f),
                        new GlueVertexBinding(1, 0, 0.4f, 0.6f),
                        new GlueVertexBinding(2, 0, 0.2f, 0.8f)));
        // Note: RightSleeve is drawableB (reversed orientation)
        host.addGlue("RightGlue", "RightProxy", "RightSleeve", List.of());

        final WeightTransferResult res = host.facade()
                .skinningWeightTransfer()
                .applyWeightTransfer(new WeightTransferRequest(
                        "LeftSleeve",
                        "RightSleeve",
                        TransferMode.INTERPOLATE,
                        GeometrySpace.SOURCE,
                        Optional.empty(),
                        Optional.of(0.0f),
                        Map.of("LeftGlue", "RightGlue"),
                        List.of(),
                        List.of(),
                        Optional.empty()));
        assertEquals(1, res.summary().matchedVertices());
        final List<GlueVertexBinding> rightBindings = host.glue("RightGlue").vertexBindings();
        assertEquals(1, rightBindings.size());
        // 0.25*1.0 + 0.5*0.4 + 0.25*0.2 = 0.25 + 0.20 + 0.05 = 0.50 on drawableB
        assertEquals(0, rightBindings.get(0).vertexIndexB());
        assertEquals(0.50f, rightBindings.get(0).weightB(), 1e-4f);
    }

    @Test
    void geometrySpaceSwitchesBetweenSourceAndCurrentKeyform() {
        final FakeHost host = new FakeHost();
        final ArtMeshGeometry srcSource = mesh(List.of(new Point2(0, 0)), List.of());
        final ArtMeshGeometry srcKeyform = mesh(List.of(new Point2(100, 0)), List.of());
        final ArtMeshGeometry dst = mesh(List.of(new Point2(100, 0)), List.of());
        host.addDrawable("Src", srcSource, srcKeyform);
        host.addDrawable("Dst", dst, dst);
        host.addDrawable("Proxy", srcSource, srcSource);
        host.addGlue("GSrc", "Src", "Proxy", List.of(new GlueVertexBinding(0, 0, 0.75f, 0.25f)));
        host.addGlue("GDst", "Dst", "Proxy", List.of());

        final WeightTransferPreview inSource = host.facade()
                .skinningWeightTransfer()
                .previewWeightTransfer(new WeightTransferRequest(
                        "Src",
                        "Dst",
                        TransferMode.NEAREST,
                        GeometrySpace.SOURCE,
                        Optional.of(1.0f),
                        Optional.empty(),
                        Map.of("GSrc", "GDst"),
                        List.of(),
                        List.of(),
                        Optional.empty()));
        assertEquals(0, inSource.matchedVertices());
        assertEquals(1, inSource.unmatchedVertices());

        final WeightTransferPreview inKeyform = host.facade()
                .skinningWeightTransfer()
                .previewWeightTransfer(new WeightTransferRequest(
                        "Src",
                        "Dst",
                        TransferMode.NEAREST,
                        GeometrySpace.CURRENT_KEYFORM,
                        Optional.of(1.0f),
                        Optional.empty(),
                        Map.of("GSrc", "GDst"),
                        List.of(),
                        List.of(),
                        Optional.empty()));
        assertEquals(1, inKeyform.matchedVertices());
        assertEquals(0, inKeyform.unmatchedVertices());
    }

    @Test
    void cleanupPrunesByCutoffAndMaxInfluencesNormalizesAndHandlesEmptyRows() {
        final FakeHost host = new FakeHost();
        final ArtMeshGeometry geom =
                mesh(List.of(new Point2(0, 0), new Point2(1, 0), new Point2(2, 0)), List.of(0, 1, 2));
        host.addDrawable("Mesh", geom, geom);
        host.addDrawable("P1", geom, geom);
        host.addDrawable("P2", geom, geom);
        host.addDrawable("P3", geom, geom);
        // Vertex 0: G1=0.6, G2=0.3, G3=0.05 (below cutoff 0.1) -> keep top 2 -> G1=0.6667, G2=0.3333
        // Vertex 1: G1=0.04, G2=0.08 (all below cutoff 0.1) -> KEEP_DOMINANT keeps G2=1.0
        // Vertex 2: G1=0.5, G2=0.3, G3=0.2 -> maxInfluences=2 drops G3 -> G1=0.625, G2=0.375
        host.addGlue(
                "G1",
                "Mesh",
                "P1",
                List.of(
                        new GlueVertexBinding(0, 0, 0.6f, 0.4f),
                        new GlueVertexBinding(1, 0, 0.04f, 0.96f),
                        new GlueVertexBinding(2, 0, 0.5f, 0.5f)));
        host.addGlue(
                "G2",
                "Mesh",
                "P2",
                List.of(
                        new GlueVertexBinding(0, 0, 0.3f, 0.7f),
                        new GlueVertexBinding(1, 0, 0.08f, 0.92f),
                        new GlueVertexBinding(2, 0, 0.3f, 0.7f)));
        host.addGlue(
                "G3",
                "Mesh",
                "P3",
                List.of(new GlueVertexBinding(0, 0, 0.05f, 0.95f), new GlueVertexBinding(2, 0, 0.2f, 0.8f)));

        // REJECT policy fails cleanly without modifying any Glue
        final EmptyWeightRowException rejected = assertThrows(
                EmptyWeightRowException.class,
                () -> host.facade()
                        .skinningWeightTransfer()
                        .cleanupWeights(new WeightCleanupRequest(
                                "Mesh",
                                new WeightCleanupOptions(2, 0.1f, List.of(), List.of(), EmptyRowPolicy.REJECT),
                                false)));
        assertEquals(List.of(1), rejected.offendingVertexIndices());
        assertEquals(0, host.transactionCount);

        // Dry run does not modify model or increment transaction count
        final WeightCleanupResult dry = host.facade()
                .skinningWeightTransfer()
                .cleanupWeights(new WeightCleanupRequest(
                        "Mesh",
                        new WeightCleanupOptions(2, 0.1f, List.of(), List.of(), EmptyRowPolicy.KEEP_DOMINANT),
                        true));
        assertTrue(dry.dryRun());
        assertFalse(dry.applied());
        assertEquals(1, dry.fallbackVertices());
        assertEquals(0, host.transactionCount);

        // Real cleanup executes in 1 Undo group and supports Undo/Redo
        final WeightCleanupResult applied = host.facade()
                .skinningWeightTransfer()
                .cleanupWeights(new WeightCleanupRequest(
                        "Mesh",
                        new WeightCleanupOptions(2, 0.1f, List.of(), List.of(), EmptyRowPolicy.KEEP_DOMINANT),
                        false));
        assertTrue(applied.applied());
        assertEquals(1, host.transactionCount);
        assertEquals(1, applied.fallbackVertices());
        assertTrue(host.glue("G3").vertexBindings().isEmpty());

        // Verify normalized weights sum to 1.0 for every vertex
        final Map<Integer, Float> sumByVertex = new LinkedHashMap<>();
        for (String gid : List.of("G1", "G2", "G3")) {
            for (GlueVertexBinding b : host.glue(gid).vertexBindings()) {
                sumByVertex.merge(b.vertexIndexA(), b.weightA(), Float::sum);
            }
        }
        assertEquals(1.0f, sumByVertex.get(0), 1e-4f);
        assertEquals(1.0f, sumByVertex.get(1), 1e-4f);
        assertEquals(1.0f, sumByVertex.get(2), 1e-4f);

        // Single Undo restores all 3 Glues atomically
        host.undo();
        assertEquals(2, host.glue("G3").vertexBindings().size());
        assertEquals(0.6f, host.glue("G1").vertexBindings().get(0).weightA(), 1e-5f);

        // Single Redo reapplies cleanup atomically
        host.redo();
        assertTrue(host.glue("G3").vertexBindings().isEmpty());
    }

    @Test
    void budgetExceededAndUnmatchedSampleTruncationAreEnforced() {
        final FakeHost host = new FakeHost();
        final ArtMeshGeometry src = mesh(List.of(new Point2(0, 0)), List.of());
        final ArrayList<Point2> manyTargetPoints = new ArrayList<>();
        for (int i = 0; i < SkinningWeightTransferService.MAX_UNMATCHED_SAMPLE_INDICES + 40; i++) {
            manyTargetPoints.add(new Point2(1000.0f + i, 1000.0f));
        }
        final ArtMeshGeometry dst = mesh(manyTargetPoints, List.of());
        host.addDrawable("Src", src, src);
        host.addDrawable("Dst", dst, dst);
        host.addDrawable("Proxy", src, src);
        host.addGlue("G1", "Src", "Proxy", List.of(new GlueVertexBinding(0, 0, 1.0f, 0.0f)));

        final WeightTransferPreview preview = host.facade()
                .skinningWeightTransfer()
                .previewWeightTransfer(new WeightTransferRequest(
                        "Src",
                        "Dst",
                        TransferMode.NEAREST,
                        GeometrySpace.SOURCE,
                        Optional.of(1.0f),
                        Optional.empty(),
                        Map.of(),
                        List.of(),
                        List.of(),
                        Optional.empty()));
        assertEquals(manyTargetPoints.size(), preview.unmatchedVertices());
        assertEquals(
                SkinningWeightTransferService.MAX_UNMATCHED_SAMPLE_INDICES,
                preview.unmatchedVertexIndices().size());
        assertTrue(preview.unmatchedIndicesTruncated());

        // Over vertex budget throws BudgetExceededException
        final ArrayList<Point2> huge = new ArrayList<>(SkinningWeightTransferService.MAX_VERTICES_PER_MESH + 1);
        for (int i = 0; i <= SkinningWeightTransferService.MAX_VERTICES_PER_MESH; i++) {
            huge.add(new Point2(0, 0));
        }
        final ArtMeshGeometry hugeMesh = mesh(huge, List.of());
        assertThrows(
                BudgetExceededException.class,
                () -> SkinningWeightTransferEngine.computeTransfer(
                        "Src",
                        "Huge",
                        src,
                        hugeMesh,
                        TransferMode.NEAREST,
                        GeometrySpace.SOURCE,
                        Optional.of(1.0f),
                        Optional.empty(),
                        List.of(),
                        List.of(),
                        Optional.empty()));
    }

    private static ArtMeshGeometry mesh(final List<Point2> positions, final List<Integer> triangles) {
        final ArrayList<Point2> uvs = new ArrayList<>(positions.size());
        for (int i = 0; i < positions.size(); i++) {
            uvs.add(new Point2(0, 0));
        }
        return new ArtMeshGeometry(positions, uvs, triangles);
    }

    private static final class FakeHost {
        final Map<String, FakeDrawable> drawables = new LinkedHashMap<>();
        final Map<String, FakeGlue> glues = new LinkedHashMap<>();
        final Deque<Map<String, List<GlueVertexBinding>>> undoStack = new ArrayDeque<>();
        final Deque<Map<String, List<GlueVertexBinding>>> redoStack = new ArrayDeque<>();
        int transactionCount = 0;
        long historyRevision = 1;

        void addDrawable(final String id, final ArtMeshGeometry source, final ArtMeshGeometry current) {
            drawables.put(id, new FakeDrawable(id, source, current));
        }

        void addGlue(final String id, final String a, final String b, final List<GlueVertexBinding> bindings) {
            glues.put(id, new FakeGlue(id, a, b, bindings));
        }

        FakeGlue glue(final String id) {
            return glues.get(id);
        }

        void undo() {
            final Map<String, List<GlueVertexBinding>> prev = undoStack.pop();
            redoStack.push(snapshotGlues());
            restoreGlues(prev);
        }

        void redo() {
            final Map<String, List<GlueVertexBinding>> next = redoStack.pop();
            undoStack.push(snapshotGlues());
            restoreGlues(next);
        }

        private Map<String, List<GlueVertexBinding>> snapshotGlues() {
            final Map<String, List<GlueVertexBinding>> snap = new LinkedHashMap<>();
            for (FakeGlue g : glues.values()) {
                snap.put(g.id, List.copyOf(g.bindings));
            }
            return snap;
        }

        private void restoreGlues(final Map<String, List<GlueVertexBinding>> snap) {
            glues.keySet().retainAll(snap.keySet());
            for (Map.Entry<String, List<GlueVertexBinding>> e : snap.entrySet()) {
                glues.get(e.getKey()).bindings = new ArrayList<>(e.getValue());
            }
        }

        CubismFacade facade() {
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
                    return new ModelId("Model1");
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
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    final Map<String, List<GlueVertexBinding>> before = snapshotGlues();
                    final HistorySnapshot hBefore = new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE, 1L, historyRevision, 0, List.of(), false, false);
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
                        restoreGlues(before);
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
                    return Optional.empty();
                }

                @Override
                public Optional<ModelSnapshot> activeModel() {
                    return Optional.empty();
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
                public AuthoringTransactionService authoringTransactions() {
                    return txService;
                }
            };
        }
    }

    private static final class FakeDrawable implements Drawable {
        final String id;
        final ArtMeshGeometry source;
        final ArtMeshGeometry current;

        FakeDrawable(final String id, final ArtMeshGeometry source, final ArtMeshGeometry current) {
            this.id = id;
            this.source = source;
            this.current = current;
        }

        @Override
        public ArtMeshId id() {
            return new ArtMeshId(id);
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            return new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "src-guid-" + id, source, List.of(), List.of(), List.of(), List.of());
        }

        @Override
        public ArtMeshGeometry geometry() {
            return current;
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
}
