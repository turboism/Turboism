package dev.turboism.plugin.skinningweighttools.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.ArtMeshItem;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SkinningInputParser}, {@link SkinningErrorFormatter},
 * {@link SkinningCleanupPreset}, and {@link UnmatchedVertexOverlayBuilder}.
 */
final class SkinningInputParserAndErrorFormatterTest {

    @Test
    void parsesVertexIndicesAndRangesAndRejectsInvalidTokens() {
        assertEquals(List.of(), SkinningInputParser.parseVertexIndices(""));
        assertEquals(List.of(0, 1, 4, 5, 6, 9), SkinningInputParser.parseVertexIndices("0, 1, 4-6; 9 1"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseVertexIndices("5-2"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseVertexIndices("-1"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseVertexIndices("abc"));
    }

    @Test
    void parsesGlueMappingAndRejectsMalformedEntries() {
        assertEquals(Map.of(), SkinningInputParser.parseGlueMapping("   "));
        assertEquals(
                Map.of("GlueSrc1", "GlueDst1", "GlueSrc2", "GlueDst2"),
                SkinningInputParser.parseGlueMapping("GlueSrc1=GlueDst1\nGlueSrc2 -> GlueDst2"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseGlueMapping("MissingEquals"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseGlueMapping("=OnlyRight"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseGlueMapping("OnlyLeft="));
    }

    @Test
    void parsesNumericFieldsWithBoundsValidation() {
        assertEquals(Optional.empty(), SkinningInputParser.parseOptionalFiniteFloat(" "));
        assertEquals(Optional.of(-12.5F), SkinningInputParser.parseOptionalFiniteFloat("-12.5"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseOptionalFiniteFloat("NaN"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseNonNegativeFloat("-0.1", "tol"));
        assertEquals(0.05F, SkinningInputParser.parseNonNegativeFloat("0.05", "tol"));
        assertEquals(0.01F, SkinningInputParser.parseCutoff("0.01"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parseCutoff("1.2"));
        assertEquals(4, SkinningInputParser.parsePositiveInt("4", "maxInfluences"));
        assertThrows(IllegalArgumentException.class, () -> SkinningInputParser.parsePositiveInt("0", "maxInfluences"));
    }

    @Test
    void formatsBudgetExceededAndEmptyVertexWeightsExceptionsWithActionableDetails() {
        final String budgetMsg = SkinningErrorFormatter.format(
                new BudgetExceededException("source vertex count 120000 exceeds MAX_SOURCE_VERTICES (100000)"),
                key -> switch (key) {
                    case "error.budgetExceeded" -> "BUDGET:{0}";
                    default -> key;
                });
        assertTrue(budgetMsg.startsWith("BUDGET:"));
        assertTrue(budgetMsg.contains("120000"));

        final String emptyMsg = SkinningErrorFormatter.format(
                new EmptyVertexWeightsException(17, "Vertex 17 lost all weights"), key -> switch (key) {
                    case "error.emptyVertexWeights" -> "EMPTY:#{0}:{1}";
                    default -> key;
                });
        assertEquals("EMPTY:#17:Vertex 17 lost all weights", emptyMsg);
    }

    @Test
    void cleanupPresetsProduceValidRequests() {
        assertEquals(0.0F, SkinningCleanupPreset.NORMALIZE_ONLY.cutoff());
        assertEquals(0.01F, SkinningCleanupPreset.PRUNE_001.cutoff());
        assertEquals(4, SkinningCleanupPreset.LIMIT_4.maxInfluences());
        assertEquals(EmptyVertexPolicy.KEEP_DOMINANT, SkinningCleanupPreset.LIMIT_4.emptyVertexPolicy());
        final var req = SkinningCleanupPreset.LIMIT_4.toRequest("ArtMeshA", true);
        assertEquals("ArtMeshA", req.artMeshId());
        assertTrue(req.dryRun());
        assertEquals(4, req.maxInfluences());
    }

    @Test
    void buildsUnmatchedVertexOverlaySceneFromRequestedGeometrySpace() {
        final SkinningModelSnapshot snapshot = new SkinningModelSnapshot(
                "model-1",
                "Hero",
                List.of(new ArtMeshItem("MeshTarget", "Target", 3)),
                List.of(),
                Map.of("MeshTarget", List.of(new Point2(0, 0), new Point2(10, 20), new Point2(30, 40))),
                Map.of("MeshTarget", List.of(new Point2(1, 1), new Point2(11, 21), new Point2(31, 41))));
        final WeightTransferPreview preview = new WeightTransferPreview(
                "MeshSrc",
                "MeshTarget",
                TransferMode.NEAREST,
                GeometrySpace.CURRENT_KEYFORM,
                1,
                2,
                List.of(1, 2, 99),
                false,
                List.of("Glue1"),
                0,
                3,
                2);

        final CanvasOverlayScene scene = UnmatchedVertexOverlayBuilder.build(preview, snapshot);
        assertFalse(scene.isEmpty());
        assertEquals(1, scene.pointLayers().size());
        assertEquals(
                List.of(new Point2(11, 21), new Point2(31, 41)),
                scene.pointLayers().get(0).points());
    }
}
