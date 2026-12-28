package dev.turboism.sdk.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class RigPreservingTransferEngineTest {

    // Simple quad: 4 vertices, 2 triangles (0,1,2) and (0,2,3)
    private static ArtMeshGeometry quadGeometry() {
        return new ArtMeshGeometry(
                List.of(new Point2(0f, 0f), new Point2(2f, 0f), new Point2(2f, 2f), new Point2(0f, 2f)),
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));
    }

    private static ArtMeshAuthoringSnapshot riggedSnapshot(
            final List<Point2> keyform1Positions, final List<Point2> morphPositions) {
        final ArtMeshGeometry source = quadGeometry();
        final var axis = new ArtMeshAuthoringSnapshot.Axis(
                "param-guid-eye", new ParameterId("ParamEyeOpen"), 0f, 0f, 1f, List.of(0f, 1f));
        final var defaultForm = new ArtMeshAuthoringSnapshot.Form("form-default", source.positions(), 500);
        final var key1Form = new ArtMeshAuthoringSnapshot.Form("form-key1", keyform1Positions, 500);
        final var morphForm = new ArtMeshAuthoringSnapshot.Form("form-morph", morphPositions, 500);
        return new ArtMeshAuthoringSnapshot(
                new ArtMeshId("ArtMeshEye"),
                "source-guid-eye",
                source,
                List.of(axis),
                List.of(
                        new ArtMeshAuthoringSnapshot.Cell(
                                "form-default", List.of(new ArtMeshAuthoringSnapshot.Coordinate("param-guid-eye", 0f))),
                        new ArtMeshAuthoringSnapshot.Cell(
                                "form-key1", List.of(new ArtMeshAuthoringSnapshot.Coordinate("param-guid-eye", 1f)))),
                List.of(defaultForm, key1Form, morphForm),
                List.of(new ArtMeshAuthoringSnapshot.MorphKey("param-guid-smile", "form-morph", Optional.of(1.0f))));
    }

    @Test
    void transfersOrdinaryKeyformsMorphKeyformsAndInterpolatesGlueSeamOnSubdivide() {
        final List<Point2> stretchedKeyform =
                List.of(new Point2(0f, 0f), new Point2(4f, 0f), new Point2(4f, 2f), new Point2(0f, 2f));
        final List<Point2> liftedMorph =
                List.of(new Point2(0f, 1f), new Point2(2f, 1f), new Point2(2f, 3f), new Point2(0f, 3f));
        final ArtMeshAuthoringSnapshot snapshot = riggedSnapshot(stretchedKeyform, liftedMorph);

        final LocalMeshTopologyKernel.Result topo = LocalMeshTopologyKernel.subdivide(
                snapshot.sourceGeometry().positions(),
                snapshot.sourceGeometry().uvs(),
                snapshot.sourceGeometry().triangleIndices(),
                List.of(new int[] {0, 1}),
                Set.of());

        final var glueInput = new RigPreservingTransferEngine.GlueInput(
                new GlueId("GlueCollar"),
                true,
                false,
                List.of(new GlueVertexBinding(0, 10, 0.2f, 0.8f), new GlueVertexBinding(1, 11, 0.8f, 0.2f)));

        final RigPreservingTransferEngine.TransferPlan plan = RigPreservingTransferEngine.plan(
                snapshot,
                topo,
                List.of(glueInput),
                RigPreservingTransferEngine.ValidationMode.STRICT,
                RigPreservingTransferEngine.GlueMigrationPolicy.REMAP_AND_INTERPOLATE);

        assertTrue(plan.admitted());
        assertTrue(plan.convexityReport().valid());
        assertEquals(4, plan.convexityReport().checkedShapes()); // rest + default + key1 + morph

        // Only non-default ordinary keyform is in ordinaryKeyformUpdates
        assertEquals(1, plan.ordinaryKeyformUpdates().size());
        final var ordUpdate = plan.ordinaryKeyformUpdates().get(0);
        assertEquals("form-key1", ordUpdate.formGuid());
        assertEquals(5, ordUpdate.positions().size());
        // Midpoint of (0,0) and (4,0) in stretchedKeyform is (2,0)
        assertEquals(new Point2(2f, 0f), ordUpdate.positions().get(4));

        // Morph keyform interpolated accurately
        assertEquals(1, plan.morphKeyformUpdates().size());
        final var morphUpdate = plan.morphKeyformUpdates().get(0);
        assertEquals("param-guid-smile", morphUpdate.parameterGuid());
        assertEquals(1.0f, morphUpdate.keyValue());
        // Midpoint of (0,1) and (2,1) in liftedMorph is (1,1)
        assertEquals(new Point2(1f, 1f), morphUpdate.positions().get(4));

        // Glue seam preserved both original bindings and interpolated the split midpoint vertex (index 4)
        assertEquals(1, plan.glueUpdates().size());
        final var glueTransfer = plan.glueUpdates().get(0);
        assertEquals(2, glueTransfer.remappedCount());
        assertEquals(1, glueTransfer.interpolatedCount());
        assertEquals(0, glueTransfer.droppedCount());
        assertEquals(3, glueTransfer.nextBindings().size());
        final GlueVertexBinding splitBinding = glueTransfer.nextBindings().get(2);
        assertEquals(4, splitBinding.vertexIndexA());
        assertEquals(0.5f, splitBinding.weightA(), 1e-5f);
        assertEquals(0.5f, splitBinding.weightB(), 1e-5f);
    }

    @Test
    void strictModeRejectsInvertedTriangleInNonDefaultKeyformWhileWarnModeAllows() {
        // Keyform 1 flips vertex 2 below vertex 1, inverting triangle (0,1,2)
        final List<Point2> invertedKeyform =
                List.of(new Point2(0f, 0f), new Point2(2f, 0f), new Point2(2f, -2f), new Point2(0f, 2f));
        final List<Point2> validMorph =
                List.of(new Point2(0f, 0f), new Point2(2f, 0f), new Point2(2f, 2f), new Point2(0f, 2f));
        final ArtMeshAuthoringSnapshot snapshot = riggedSnapshot(invertedKeyform, validMorph);

        final LocalMeshTopologyKernel.Result topo = LocalMeshTopologyKernel.subdivide(
                snapshot.sourceGeometry().positions(),
                snapshot.sourceGeometry().uvs(),
                snapshot.sourceGeometry().triangleIndices(),
                List.of(new int[] {0, 1}),
                Set.of());

        final var strictPlan = RigPreservingTransferEngine.plan(
                snapshot,
                topo,
                List.of(),
                RigPreservingTransferEngine.ValidationMode.STRICT,
                RigPreservingTransferEngine.GlueMigrationPolicy.REMAP_AND_INTERPOLATE);
        assertFalse(strictPlan.admitted());
        assertEquals("CONVEXITY_VIOLATION", strictPlan.blockingErrorCode());
        assertFalse(strictPlan.convexityReport().valid());
        assertTrue(strictPlan.convexityReport().violations().stream()
                .anyMatch(v -> "ordinary_keyform".equals(v.shapeKind())
                        && "form-key1".equals(v.formGuid())
                        && "INVERTED_TRIANGLE".equals(v.reason())));

        final var warnPlan = RigPreservingTransferEngine.plan(
                snapshot,
                topo,
                List.of(),
                RigPreservingTransferEngine.ValidationMode.WARN,
                RigPreservingTransferEngine.GlueMigrationPolicy.REMAP_AND_INTERPOLATE);
        assertTrue(warnPlan.admitted());
        assertFalse(warnPlan.warnings().isEmpty());
    }

    @Test
    void strictGluePolicyRejectsSeamVertexLossOnDelete() {
        // 5-vertex mesh (quad + center vertex 4)
        final ArtMeshGeometry star = new ArtMeshGeometry(
                List.of(
                        new Point2(0f, 0f),
                        new Point2(2f, 0f),
                        new Point2(2f, 2f),
                        new Point2(0f, 2f),
                        new Point2(1f, 1f)),
                List.of(
                        new Point2(0f, 0f),
                        new Point2(1f, 0f),
                        new Point2(1f, 1f),
                        new Point2(0f, 1f),
                        new Point2(0.5f, 0.5f)),
                List.of(0, 1, 4, 1, 2, 4, 2, 3, 4, 3, 0, 4));
        final var snapshot = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("ArtMeshStar"),
                "source-guid-star",
                star,
                List.of(),
                List.of(new ArtMeshAuthoringSnapshot.Cell("form-def", List.of())),
                List.of(new ArtMeshAuthoringSnapshot.Form("form-def", star.positions(), 500)),
                List.of());

        final LocalMeshTopologyKernel.Result topo = LocalMeshTopologyKernel.deleteWithFill(
                star.positions(),
                star.uvs(),
                star.triangleIndices(),
                Set.of(4),
                Set.of(),
                LocalMeshTopologyKernel.DeleteFillMode.RETRIANGULATE_HOLE);

        final var glueInput = new RigPreservingTransferEngine.GlueInput(
                new GlueId("GlueSeam"), true, false, List.of(new GlueVertexBinding(4, 0, 0.5f, 0.5f)));

        final var strictPlan = RigPreservingTransferEngine.plan(
                snapshot,
                topo,
                List.of(glueInput),
                RigPreservingTransferEngine.ValidationMode.STRICT,
                RigPreservingTransferEngine.GlueMigrationPolicy.STRICT_REJECT_ON_SEAM_LOSS);
        assertFalse(strictPlan.admitted());
        assertEquals("GLUE_SEAM_LOSS", strictPlan.blockingErrorCode());

        final var remapPlan = RigPreservingTransferEngine.plan(
                snapshot,
                topo,
                List.of(glueInput),
                RigPreservingTransferEngine.ValidationMode.STRICT,
                RigPreservingTransferEngine.GlueMigrationPolicy.REMAP_AND_INTERPOLATE);
        assertTrue(remapPlan.admitted());
        assertEquals(1, remapPlan.glueUpdates().get(0).droppedCount());
        assertTrue(remapPlan.glueUpdates().get(0).nextBindings().isEmpty());
    }

    @Test
    void rejectsSharedKeyformFailClosed() {
        final ArtMeshGeometry source = quadGeometry();
        final var axis = new ArtMeshAuthoringSnapshot.Axis(
                "param-guid-eye", new ParameterId("ParamEyeOpen"), 0f, 0f, 1f, List.of(0f, 1f));
        final var sharedForm = new ArtMeshAuthoringSnapshot.Form("form-shared", source.positions(), 500);
        final var snapshot = new ArtMeshAuthoringSnapshot(
                new ArtMeshId("ArtMeshShared"),
                "source-guid-shared",
                source,
                List.of(axis),
                List.of(
                        new ArtMeshAuthoringSnapshot.Cell(
                                "form-shared", List.of(new ArtMeshAuthoringSnapshot.Coordinate("param-guid-eye", 0f))),
                        new ArtMeshAuthoringSnapshot.Cell(
                                "form-shared", List.of(new ArtMeshAuthoringSnapshot.Coordinate("param-guid-eye", 1f)))),
                List.of(sharedForm),
                List.of());

        final LocalMeshTopologyKernel.Result topo = LocalMeshTopologyKernel.subdivide(
                source.positions(), source.uvs(), source.triangleIndices(), List.of(new int[] {0, 1}), Set.of());

        final var plan = RigPreservingTransferEngine.plan(
                snapshot,
                topo,
                List.of(),
                RigPreservingTransferEngine.ValidationMode.STRICT,
                RigPreservingTransferEngine.GlueMigrationPolicy.REMAP_AND_INTERPOLATE);
        assertFalse(plan.admitted());
        assertEquals("UNSUPPORTED_DOMAIN", plan.blockingErrorCode());
    }
}
