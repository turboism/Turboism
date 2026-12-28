package dev.turboism.sdk.cubism.skinning;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupOptions;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferApplyResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class SkinningWeightTransferTest {

    @Test
    void interpolateModeComputesBarycentricWeightsAndReportsUnmatched() {
        final FakeScene scene = new FakeScene();
        // Unit square [0,1]x[0,1] split into two triangles: (0,1,2) and (0,2,3)
        final ArtMeshGeometry srcGeom = quad(0.0F, 0.0F, 1.0F, 1.0F);
        // Target has 3 vertices: center (0.5, 0.5), corner (0, 0), and outside (5, 5)
        final ArtMeshGeometry dstGeom =
                mesh(List.of(new Point2(0.5F, 0.5F), new Point2(0.0F, 0.0F), new Point2(5.0F, 5.0F)), List.of(0, 1, 2));
        scene.addMesh("SrcMesh", srcGeom, srcGeom);
        scene.addMesh("DstMesh", dstGeom, dstGeom);
        scene.addMesh("BoneA", srcGeom, srcGeom);
        scene.addMesh("BoneB", srcGeom, srcGeom);

        // On SrcMesh: v0=(0,0) has G1=1.0, v1=(1,0) has G1=0.0, v2=(1,1) has G1=0.0, v3=(0,1) has G1=1.0
        // So along x, G1 = 1 - x, G2 = x. At (0.5, 0.5), G1 = 0.5, G2 = 0.5.
        scene.addGlue(
                "GlueSrcA",
                "SrcMesh",
                "BoneA",
                List.of(
                        new GlueVertexBinding(0, 0, 1.0F, 0.0F),
                        new GlueVertexBinding(1, 1, 0.0F, 1.0F),
                        new GlueVertexBinding(2, 2, 0.0F, 1.0F),
                        new GlueVertexBinding(3, 3, 1.0F, 0.0F)));
        scene.addGlue(
                "GlueSrcB",
                "SrcMesh",
                "BoneB",
                List.of(
                        new GlueVertexBinding(0, 0, 0.0F, 1.0F),
                        new GlueVertexBinding(1, 1, 1.0F, 0.0F),
                        new GlueVertexBinding(2, 2, 1.0F, 0.0F),
                        new GlueVertexBinding(3, 3, 0.0F, 1.0F)));
        scene.addGlue("GlueDstA", "DstMesh", "BoneA", List.of());
        scene.addGlue("GlueDstB", "DstMesh", "BoneB", List.of());

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());
        final WeightTransferRequest request = new WeightTransferRequest(
                "SrcMesh",
                "DstMesh",
                TransferMode.INTERPOLATE,
                GeometrySpace.SOURCE,
                0.0F,
                Optional.empty(),
                Map.of("GlueSrcA", "GlueDstA", "GlueSrcB", "GlueDstB"),
                List.of(),
                List.of(),
                false,
                Optional.empty());

        final WeightTransferPreview preview = service.previewWeightTransfer(request);
        assertEquals(2, preview.matchedVertices());
        assertEquals(1, preview.unmatchedVertices());
        assertEquals(List.of(2), preview.unmatchedVertexIndices());
        assertFalse(preview.unmatchedVertexIndicesTruncated());
        assertEquals(List.of("GlueDstA", "GlueDstB"), preview.affectedGlueIds());
        assertEquals(0, scene.transactionCount());
        assertTrue(scene.glue("GlueDstA").vertexBindings().isEmpty());

        final WeightTransferApplyResult applied = service.applyWeightTransfer(request);
        assertTrue(applied.changed());
        assertEquals(1, scene.transactionCount());
        assertEquals(2, applied.matchedVertices());
        assertEquals(1, applied.unmatchedVertices());
        assertEquals(List.of(2), applied.unmatchedVertexIndices());

        final Map<Integer, Float> weightsA = bindingsByVertexA(scene.glue("GlueDstA"));
        final Map<Integer, Float> weightsB = bindingsByVertexA(scene.glue("GlueDstB"));
        assertEquals(0.5F, weightsA.get(0), 1e-4F);
        assertEquals(0.5F, weightsB.get(0), 1e-4F);
        assertEquals(1.0F, weightsA.get(1), 1e-4F);
        assertFalse(weightsA.containsKey(2));
        assertFalse(weightsB.containsKey(2));
    }

    @Test
    void unmatchedVertexIndicesAreBoundedAndFlaggedWhenExceeding256() {
        final FakeScene scene = new FakeScene();
        final ArtMeshGeometry srcGeom = quad(0.0F, 0.0F, 1.0F, 1.0F);
        final ArrayList<Point2> farPoints = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            farPoints.add(new Point2(100.0F + i, 100.0F));
        }
        final ArtMeshGeometry dstGeom = mesh(farPoints, List.of(0, 1, 2));
        scene.addMesh("SrcMesh", srcGeom, srcGeom);
        scene.addMesh("DstMesh", dstGeom, dstGeom);
        scene.addMesh("BoneA", srcGeom, srcGeom);
        scene.addGlue("GlueSrcA", "SrcMesh", "BoneA", List.of(new GlueVertexBinding(0, 0, 1.0F, 0.0F)));
        scene.addGlue("GlueDstA", "DstMesh", "BoneA", List.of());

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());
        final WeightTransferPreview preview = service.previewWeightTransfer(new WeightTransferRequest(
                "SrcMesh",
                "DstMesh",
                TransferMode.INTERPOLATE,
                GeometrySpace.SOURCE,
                0.0F,
                Optional.empty(),
                Map.of("GlueSrcA", "GlueDstA"),
                List.of(),
                List.of(),
                false,
                Optional.empty()));

        assertEquals(0, preview.matchedVertices());
        assertEquals(300, preview.unmatchedVertices());
        assertEquals(256, preview.unmatchedVertexIndices().size());
        assertTrue(preview.unmatchedVertexIndicesTruncated());
        assertEquals(0, preview.unmatchedVertexIndices().get(0));
        assertEquals(255, preview.unmatchedVertexIndices().get(255));
    }

    @Test
    void nearestModeRespectsToleranceAndDeterministicTieBreaking() {
        final FakeScene scene = new FakeScene();
        // Two source vertices at (0,0) and (2,0); midpoint (1,0) is equidistant -> index 0 wins
        final ArtMeshGeometry srcGeom =
                mesh(List.of(new Point2(0.0F, 0.0F), new Point2(2.0F, 0.0F), new Point2(1.0F, 5.0F)), List.of(0, 1, 2));
        final ArtMeshGeometry dstGeom = mesh(
                List.of(new Point2(1.0F, 0.0F), new Point2(2.1F, 0.0F), new Point2(10.0F, 10.0F)), List.of(0, 1, 2));
        scene.addMesh("SrcMesh", srcGeom, srcGeom);
        scene.addMesh("DstMesh", dstGeom, dstGeom);
        scene.addMesh("BoneA", srcGeom, srcGeom);
        scene.addGlue(
                "GlueSrcA",
                "SrcMesh",
                "BoneA",
                List.of(new GlueVertexBinding(0, 0, 0.8F, 0.2F), new GlueVertexBinding(1, 1, 0.25F, 0.75F)));
        scene.addGlue("GlueDstA", "DstMesh", "BoneA", List.of());

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());
        final WeightTransferApplyResult applied = service.applyWeightTransfer(new WeightTransferRequest(
                "SrcMesh",
                "DstMesh",
                TransferMode.NEAREST,
                GeometrySpace.SOURCE,
                1.2F,
                Optional.empty(),
                Map.of("GlueSrcA", "GlueDstA"),
                List.of(),
                List.of(),
                false,
                Optional.empty()));

        assertEquals(2, applied.matchedVertices());
        assertEquals(1, applied.unmatchedVertices());
        assertEquals(List.of(2), applied.unmatchedVertexIndices());
        final Map<Integer, Float> weights = bindingsByVertexA(scene.glue("GlueDstA"));
        assertEquals(0.8F, weights.get(0), 1e-4F);
        assertEquals(0.25F, weights.get(1), 1e-4F);
        assertFalse(weights.containsKey(2));
    }

    @Test
    void topologyModeTransfersOneToOneAndRejectsMismatchedTopology() {
        final FakeScene scene = new FakeScene();
        final ArtMeshGeometry srcGeom = quad(0.0F, 0.0F, 1.0F, 1.0F);
        final ArtMeshGeometry shiftedSameTopology = quad(50.0F, 50.0F, 60.0F, 60.0F);
        final ArtMeshGeometry diffTriangles = mesh(shiftedSameTopology.positions(), List.of(0, 1, 3, 1, 2, 3));
        scene.addMesh("SrcMesh", srcGeom, srcGeom);
        scene.addMesh("DstSame", shiftedSameTopology, shiftedSameTopology);
        scene.addMesh("DstDiff", diffTriangles, diffTriangles);
        scene.addMesh("BoneA", srcGeom, srcGeom);
        scene.addGlue(
                "GlueSrc",
                "SrcMesh",
                "BoneA",
                List.of(new GlueVertexBinding(0, 0, 0.9F, 0.1F), new GlueVertexBinding(3, 3, 0.4F, 0.6F)));
        scene.addGlue("GlueDstSame", "DstSame", "BoneA", List.of());
        scene.addGlue("GlueDstDiff", "DstDiff", "BoneA", List.of());

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());
        final WeightTransferApplyResult applied = service.applyWeightTransfer(new WeightTransferRequest(
                "SrcMesh",
                "DstSame",
                TransferMode.TOPOLOGY,
                GeometrySpace.SOURCE,
                0.0F,
                Optional.empty(),
                Map.of("GlueSrc", "GlueDstSame"),
                List.of(),
                List.of(),
                false,
                Optional.empty()));
        assertEquals(4, applied.matchedVertices());
        assertEquals(0, applied.unmatchedVertices());
        final Map<Integer, Float> weights = bindingsByVertexA(scene.glue("GlueDstSame"));
        assertEquals(0.9F, weights.get(0), 1e-4F);
        assertEquals(0.4F, weights.get(3), 1e-4F);

        assertThrows(
                IllegalArgumentException.class,
                () -> service.applyWeightTransfer(new WeightTransferRequest(
                        "SrcMesh",
                        "DstDiff",
                        TransferMode.TOPOLOGY,
                        GeometrySpace.SOURCE,
                        0.0F,
                        Optional.empty(),
                        Map.of("GlueSrc", "GlueDstDiff"),
                        List.of(),
                        List.of(),
                        false,
                        Optional.empty())));
        assertEquals(1, scene.transactionCount());
    }

    @Test
    void mirrorAxisProjectsSourceXAcrossAxisAndRespectsGeometrySpace() {
        final FakeScene scene = new FakeScene();
        // Source is on left [-2, -1] x [0, 1]; mirrored across x=0 it covers [1, 2] x [0, 1]
        final ArtMeshGeometry srcSource = quad(-2.0F, 0.0F, -1.0F, 1.0F);
        // In current keyform, source is shifted up by +10
        final ArtMeshGeometry srcKeyform = quad(-2.0F, 10.0F, -1.0F, 11.0F);
        final ArtMeshGeometry dstSource = quad(1.0F, 0.0F, 2.0F, 1.0F);
        final ArtMeshGeometry dstKeyform = quad(1.0F, 10.0F, 2.0F, 11.0F);
        scene.addMesh("LeftArm", srcSource, srcKeyform);
        scene.addMesh("RightArm", dstSource, dstKeyform);
        scene.addMesh("LeftBone", srcSource, srcKeyform);
        scene.addMesh("RightBone", dstSource, dstKeyform);

        // v0=(-2,0) w=0.2, v1=(-1,0) w=0.8, v2=(-1,1) w=0.8, v3=(-2,1) w=0.2
        // Mirrored across x=0: x=1 corresponds to src x=-1 (w=0.8), x=2 corresponds to src x=-2 (w=0.2)
        scene.addGlue(
                "GlueL",
                "LeftArm",
                "LeftBone",
                List.of(
                        new GlueVertexBinding(0, 0, 0.2F, 0.8F),
                        new GlueVertexBinding(1, 1, 0.8F, 0.2F),
                        new GlueVertexBinding(2, 2, 0.8F, 0.2F),
                        new GlueVertexBinding(3, 3, 0.2F, 0.8F)));
        scene.addGlue("GlueR", "RightArm", "RightBone", List.of());

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());
        final WeightTransferApplyResult applied = service.applyWeightTransfer(new WeightTransferRequest(
                "LeftArm",
                "RightArm",
                TransferMode.INTERPOLATE,
                GeometrySpace.SOURCE,
                0.0F,
                Optional.of(0.0F),
                Map.of("GlueL", "GlueR"),
                List.of(),
                List.of(),
                false,
                Optional.empty()));
        assertEquals(4, applied.matchedVertices());
        final Map<Integer, Float> weights = bindingsByVertexA(scene.glue("GlueR"));
        // dst v0=(1,0) -> src (-1,0) -> 0.8; dst v1=(2,0) -> src (-2,0) -> 0.2
        assertEquals(0.8F, weights.get(0), 1e-4F);
        assertEquals(0.2F, weights.get(1), 1e-4F);

        // Verify CURRENT_KEYFORM reads geometry() instead of authoringSnapshot().sourceGeometry()
        final ArtMeshGeometry dstOnlyAtOrigin = quad(1.0F, 0.0F, 2.0F, 1.0F);
        scene.addMesh("RightArmStatic", dstOnlyAtOrigin, dstOnlyAtOrigin);
        scene.addGlue("GlueRStatic", "RightArmStatic", "RightBone", List.of());
        final WeightTransferPreview keyformPreview = service.previewWeightTransfer(new WeightTransferRequest(
                "LeftArm",
                "RightArmStatic",
                TransferMode.INTERPOLATE,
                GeometrySpace.CURRENT_KEYFORM,
                0.0F,
                Optional.of(0.0F),
                Map.of("GlueL", "GlueRStatic"),
                List.of(),
                List.of(),
                false,
                Optional.empty()));
        assertEquals(0, keyformPreview.matchedVertices());
        assertEquals(4, keyformPreview.unmatchedVertices());
    }

    @Test
    void vertexSubsetPreservesUntouchedVerticesAndCreateMissingGluesCreatesPartnerGlue() {
        final FakeScene scene = new FakeScene();
        final ArtMeshGeometry geom = quad(0.0F, 0.0F, 1.0F, 1.0F);
        scene.addMesh("SrcMesh", geom, geom);
        scene.addMesh("DstMesh", geom, geom);
        scene.addMesh("BoneA", geom, geom);
        scene.addMesh("BoneB", geom, geom);

        scene.addGlue(
                "GlueSrcA",
                "SrcMesh",
                "BoneA",
                List.of(
                        new GlueVertexBinding(0, 0, 0.7F, 0.3F),
                        new GlueVertexBinding(1, 1, 0.7F, 0.3F),
                        new GlueVertexBinding(2, 2, 0.7F, 0.3F),
                        new GlueVertexBinding(3, 3, 0.7F, 0.3F)));
        scene.addGlue(
                "GlueSrcB",
                "SrcMesh",
                "BoneB",
                List.of(
                        new GlueVertexBinding(0, 0, 0.3F, 0.7F),
                        new GlueVertexBinding(1, 1, 0.3F, 0.7F),
                        new GlueVertexBinding(2, 2, 0.3F, 0.7F),
                        new GlueVertexBinding(3, 3, 0.3F, 0.7F)));
        // Target already has GlueDstA on vertex 3 with weight 0.15, but does NOT have a Glue to BoneB
        scene.addGlue("GlueDstA", "DstMesh", "BoneA", List.of(new GlueVertexBinding(3, 3, 0.15F, 0.85F)));

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());
        final WeightTransferRequest request = new WeightTransferRequest(
                "SrcMesh",
                "DstMesh",
                TransferMode.TOPOLOGY,
                GeometrySpace.SOURCE,
                0.0F,
                Optional.empty(),
                Map.of(),
                List.of(),
                List.of(0, 1),
                true,
                Optional.of(new WeightCleanupOptions(2, 0.05F, List.of(), EmptyVertexPolicy.KEEP_DOMINANT)));

        final WeightTransferPreview preview = service.previewWeightTransfer(request);
        assertEquals(1, preview.plannedNewGlueCount());

        final WeightTransferApplyResult applied = service.applyWeightTransfer(request);
        assertEquals(1, scene.transactionCount());
        assertEquals(1, applied.createdGlueIds().size());
        assertEquals(2, applied.affectedGlueIds().size());

        final Map<Integer, Float> weightsA = bindingsByVertexA(scene.glue("GlueDstA"));
        assertEquals(0.7F, weightsA.get(0), 1e-4F);
        assertEquals(0.7F, weightsA.get(1), 1e-4F);
        assertEquals(0.15F, weightsA.get(3), 1e-4F); // preserved untouched vertex!

        final Glue created = scene.glue(applied.createdGlueIds().get(0));
        final Map<Integer, Float> weightsB = bindingsByVertexA(created);
        assertEquals(0.3F, weightsB.get(0), 1e-4F);
        assertEquals(0.3F, weightsB.get(1), 1e-4F);
        assertFalse(weightsB.containsKey(3));
    }

    @Test
    void cleanupWeightsPrunesNormalizesHandlesFallbackAndRejectsEmptyUnderRejectPolicy() {
        final FakeScene scene = new FakeScene();
        final ArtMeshGeometry geom = quad(0.0F, 0.0F, 1.0F, 1.0F);
        scene.addMesh("Mesh", geom, geom);
        scene.addMesh("BoneA", geom, geom);
        scene.addMesh("BoneB", geom, geom);
        scene.addMesh("BoneC", geom, geom);

        // v0 has 3 influences: A=0.6, B=0.3, C=0.05 (cutoff 0.1 drops C; maxInfluences=2 keeps A,B normalized to 2/3,
        // 1/3)
        // v1 has 2 tiny influences: A=0.04, B=0.02 (both below cutoff 0.1 -> KEEP_DOMINANT keeps A=1.0, REJECT throws)
        scene.addGlue(
                "GlueA",
                "Mesh",
                "BoneA",
                List.of(new GlueVertexBinding(0, 0, 0.6F, 0.4F), new GlueVertexBinding(1, 1, 0.04F, 0.96F)));
        scene.addGlue(
                "GlueB",
                "Mesh",
                "BoneB",
                List.of(new GlueVertexBinding(0, 0, 0.3F, 0.7F), new GlueVertexBinding(1, 1, 0.02F, 0.98F)));
        scene.addGlue("GlueC", "Mesh", "BoneC", List.of(new GlueVertexBinding(0, 0, 0.05F, 0.95F)));

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());

        // REJECT policy throws before any transaction
        final EmptyVertexWeightsException rejected = assertThrows(
                EmptyVertexWeightsException.class,
                () -> service.cleanupWeights(new WeightCleanupRequest(
                        "Mesh", 2, 0.1F, List.of(), List.of(), EmptyVertexPolicy.REJECT, false)));
        assertEquals(1, rejected.vertexIndex());
        assertEquals(0, scene.transactionCount());

        // Dry run does not mutate or open transaction
        final WeightCleanupResult dryRun = service.cleanupWeights(
                new WeightCleanupRequest("Mesh", 2, 0.1F, List.of(), List.of(), EmptyVertexPolicy.KEEP_DOMINANT, true));
        assertTrue(dryRun.dryRun());
        assertTrue(dryRun.changed());
        assertEquals(2, dryRun.processedVertices());
        assertEquals(2, dryRun.modifiedVertices());
        assertEquals(2, dryRun.prunedBindingCount());
        assertEquals(1, dryRun.fallbackVertices());
        assertEquals(0, scene.transactionCount());

        // Real cleanup applies in a single transaction
        final WeightCleanupResult applied = service.cleanupWeights(new WeightCleanupRequest(
                "Mesh", 2, 0.1F, List.of(), List.of(), EmptyVertexPolicy.KEEP_DOMINANT, false));
        assertFalse(applied.dryRun());
        assertTrue(applied.changed());
        assertEquals(1, scene.transactionCount());
        assertEquals(1, applied.fallbackVertices());

        final Map<Integer, Float> weightsA = bindingsByVertexA(scene.glue("GlueA"));
        final Map<Integer, Float> weightsB = bindingsByVertexA(scene.glue("GlueB"));
        final Map<Integer, Float> weightsC = bindingsByVertexA(scene.glue("GlueC"));
        assertEquals(2.0F / 3.0F, weightsA.get(0), 1e-4F);
        assertEquals(1.0F / 3.0F, weightsB.get(0), 1e-4F);
        assertFalse(weightsC.containsKey(0));
        assertEquals(1.0F, weightsA.get(1), 1e-4F);
        assertFalse(weightsB.containsKey(1));
    }

    @Test
    void budgetExceededThrowsBeforeMutating() {
        final FakeScene scene = new FakeScene();
        final int overBudget = SkinningWeightTransferEngine.MAX_SOURCE_VERTICES + 1;
        final ArrayList<Point2> pts = new ArrayList<>(overBudget);
        for (int i = 0; i < overBudget; i++) {
            pts.add(new Point2(i, 0.0F));
        }
        final ArtMeshGeometry huge = mesh(pts, List.of(0, 1, 2));
        final ArtMeshGeometry small = quad(0.0F, 0.0F, 1.0F, 1.0F);
        scene.addMesh("Huge", huge, huge);
        scene.addMesh("Small", small, small);

        final SkinningWeightTransferService service =
                SkinningWeightTransferService.forModel(scene.model(), scene.transactions());
        assertThrows(
                BudgetExceededException.class,
                () -> service.previewWeightTransfer(new WeightTransferRequest(
                        "Huge",
                        "Small",
                        TransferMode.INTERPOLATE,
                        GeometrySpace.SOURCE,
                        0.0F,
                        Optional.empty(),
                        Map.of(),
                        List.of(),
                        List.of(),
                        false,
                        Optional.empty())));
        assertEquals(0, scene.transactionCount());
    }

    private static ArtMeshGeometry quad(final float x0, final float y0, final float x1, final float y1) {
        return mesh(
                List.of(new Point2(x0, y0), new Point2(x1, y0), new Point2(x1, y1), new Point2(x0, y1)),
                List.of(0, 1, 2, 0, 2, 3));
    }

    private static ArtMeshGeometry mesh(final List<Point2> positions, final List<Integer> triangles) {
        final ArrayList<Point2> uvs = new ArrayList<>(positions.size());
        for (int i = 0; i < positions.size(); i++) {
            uvs.add(new Point2(0.0F, 0.0F));
        }
        return new ArtMeshGeometry(positions, uvs, triangles);
    }

    private static Map<Integer, Float> bindingsByVertexA(final Glue glue) {
        final LinkedHashMap<Integer, Float> map = new LinkedHashMap<>();
        for (final GlueVertexBinding b : glue.vertexBindings()) {
            map.put(b.vertexIndexA(), b.weightA());
        }
        return map;
    }

    private static final class FakeScene {
        private final LinkedHashMap<String, FakeDrawable> drawables = new LinkedHashMap<>();
        private final LinkedHashMap<String, FakeGlue> glues = new LinkedHashMap<>();
        private final AtomicInteger txCount = new AtomicInteger();
        private final AtomicInteger createdSeq = new AtomicInteger(1);

        void addMesh(final String id, final ArtMeshGeometry sourceGeometry, final ArtMeshGeometry currentGeometry) {
            drawables.put(id, new FakeDrawable(id, sourceGeometry, currentGeometry));
        }

        void addGlue(
                final String id,
                final String meshA,
                final String meshB,
                final List<GlueVertexBinding> initialBindings) {
            glues.put(id, new FakeGlue(id, meshA, meshB, initialBindings));
        }

        FakeGlue glue(final String id) {
            return glues.get(id);
        }

        int transactionCount() {
            return txCount.get();
        }

        AuthoringTransactionService transactions() {
            return new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    final int seq = txCount.incrementAndGet();
                    final T value;
                    try {
                        value = work.run();
                    } catch (RuntimeException runtime) {
                        throw runtime;
                    } catch (Exception checked) {
                        throw new RuntimeException(checked);
                    }
                    final HistorySnapshot snap = new HistorySnapshot(
                            HistorySnapshot.Availability.AVAILABLE, 1L, seq, 0, List.of(), true, false);
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-" + seq, options.label(), snap, snap, Optional.of("entry-" + seq));
                    return AuthoringTransactionResult.committed(value, receipt);
                }
            };
        }

        CubismModel model() {
            final Drawables drawableRepo = new Drawables() {
                @Override
                public List<Drawable> all() {
                    return List.copyOf(drawables.values());
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    final FakeDrawable d = drawables.get(id.value());
                    if (d == null) {
                        throw new NoSuchElementException("Unknown ArtMesh: " + id.value());
                    }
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
                    if (g == null) {
                        throw new NoSuchElementException("Unknown Glue: " + id.value());
                    }
                    return g;
                }

                @Override
                public Glue create(
                        final String name,
                        final ArtMeshId drawableA,
                        final ArtMeshId drawableB,
                        final List<GlueVertexBinding> vertexBindings) {
                    final String id = "CreatedGlue_" + createdSeq.getAndIncrement();
                    final FakeGlue created = new FakeGlue(id, drawableA.value(), drawableB.value(), vertexBindings);
                    glues.put(id, created);
                    return created;
                }
            };
            return (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "drawables" -> drawableRepo;
                        case "glues" -> glueRepo;
                        case "toString" -> "FakeCubismModel";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }

    private static final class FakeDrawable implements Drawable {
        private final ArtMeshId id;
        private final ArtMeshGeometry sourceGeometry;
        private final ArtMeshGeometry currentGeometry;

        FakeDrawable(final String id, final ArtMeshGeometry sourceGeometry, final ArtMeshGeometry currentGeometry) {
            this.id = new ArtMeshId(id);
            this.sourceGeometry = sourceGeometry;
            this.currentGeometry = currentGeometry;
        }

        @Override
        public ArtMeshId id() {
            return id;
        }

        @Override
        public ArtMeshGeometry geometry() {
            return currentGeometry;
        }

        @Override
        public ArtMeshAuthoringSnapshot authoringSnapshot() {
            return new ArtMeshAuthoringSnapshot(
                    id, "guid-" + id.value(), sourceGeometry, List.of(), List.of(), List.of(), List.of());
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
