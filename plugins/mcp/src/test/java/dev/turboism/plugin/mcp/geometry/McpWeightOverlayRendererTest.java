package dev.turboism.plugin.mcp.geometry;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpWeightOverlayRendererTest {

    @Test
    void rendersSingleTargetBarycentricGradientHeatmapAlignedWithModelToPixelTransform() {
        final McpMeshRasterizer.InspectMesh mesh = quadMesh("mesh_a", -1.0F, -1.0F, 1.0F, 1.0F, true);
        // Bottom-left (0) & bottom-right (1) have weight 0.1; top-right (2) & top-left (3) have weight 1.0.
        final List<GlueVertexBinding> bindings = List.of(
                new GlueVertexBinding(0, 0, 0.1F, 0.9F),
                new GlueVertexBinding(1, 1, 0.1F, 0.9F),
                new GlueVertexBinding(2, 2, 1.0F, 0.0F),
                new GlueVertexBinding(3, 3, 1.0F, 0.0F));
        final McpWeightOverlayRenderer.WeightSnapshot snapshot = new McpWeightOverlayRenderer.WeightSnapshot(
                "5.3.05",
                List.of(new McpWeightOverlayRenderer.GlueWeightRecord(
                        "glue_seam", "Seam Glue", 1.0F, "mesh_a", "mesh_b", null, null, null, null, bindings)));

        final McpWeightOverlayRenderer.WeightOverlayConfig weightCfg = new McpWeightOverlayRenderer.WeightOverlayConfig(
                McpWeightOverlayRenderer.MODE_SINGLE_GRADIENT,
                List.of("glue_seam"),
                List.of(),
                0.85,
                6.0,
                0.01,
                1,
                500,
                true);
        final McpMeshRasterizer.InspectOverlays overlays = new McpMeshRasterizer.InspectOverlays(
                false, false, false, false, false, false, 0.25, false, true, false, weightCfg);

        final McpMeshRasterizer.InspectResult result = McpMeshRasterizer.rasterizeFullModelInspect(
                List.of(mesh),
                List.of(),
                Map.of(),
                List.of(),
                new McpMeshRasterizer.ModelRoi(-1.0, -1.0, 1.0, 1.0),
                0.0,
                128,
                128,
                128,
                0,
                overlays,
                null,
                snapshot);

        final McpWeightOverlayRenderer.WeightSummary summary = result.weightSummary();
        assertNotNull(summary);
        assertEquals(McpWeightOverlayRenderer.MODE_SINGLE_GRADIENT, summary.mode());
        assertEquals(4, summary.evaluatedVertexCount());
        assertEquals(4, summary.positiveVertexCount());
        assertEquals(0, summary.multiSourceVertexCount());
        assertEquals(0.1, summary.minWeight(), 1e-5);
        assertEquals(1.0, summary.maxWeight(), 1e-5);
        assertEquals(List.of("glue_seam"), summary.matchedGlueIds());
        assertEquals(4, summary.seamBindingCount());
        assertEquals("5.3.05", summary.providerVersion());
        assertEquals(1, summary.palette().size());
        assertEquals("glue_seam", summary.palette().get(0).sourceId());
        assertEquals(
                McpWeightOverlayRenderer.KIND_GLUE, summary.palette().get(0).kind());

        final BufferedImage img = result.image();
        // Near y=-0.8 (low weight ~0.19, top of image since y-down): cool blue-cyan (B > R)
        final int lowWeightY = (int) Math.round(result.transform().modelToPixelY(-0.8));
        final int highWeightY = (int) Math.round(result.transform().modelToPixelY(0.8));
        final int midX = (int) Math.round(result.transform().modelToPixelX(0.0));
        final int lowArgb = img.getRGB(midX, lowWeightY);
        final int highArgb = img.getRGB(midX, highWeightY);
        final int lowR = (lowArgb >>> 16) & 0xFF;
        final int lowB = lowArgb & 0xFF;
        final int highR = (highArgb >>> 16) & 0xFF;
        final int highB = highArgb & 0xFF;
        assertTrue(lowB > lowR, "Low weight region must be cool blue/cyan, got R=" + lowR + " B=" + lowB);
        assertTrue(highR > highB, "High weight region must be warm red, got R=" + highR + " B=" + highB);
    }

    @Test
    void rendersMultiSourcePaletteHeatmapAndAlignedMultiSectorVertexPies() {
        final McpMeshRasterizer.InspectMesh meshA = quadMesh("mesh_a", -1.0F, -0.5F, 0.0F, 0.5F, true);
        final McpMeshRasterizer.InspectMesh meshB = quadMesh("mesh_b", 0.0F, -0.5F, 1.0F, 0.5F, true);
        final List<GlueVertexBinding> bindings =
                List.of(new GlueVertexBinding(1, 0, 0.5F, 0.5F), new GlueVertexBinding(2, 3, 0.25F, 0.75F));
        final McpWeightOverlayRenderer.WeightSnapshot snapshot = new McpWeightOverlayRenderer.WeightSnapshot(
                "5.3.05",
                List.of(new McpWeightOverlayRenderer.GlueWeightRecord(
                        "glue_chain",
                        "Chain Seam",
                        1.0F,
                        "mesh_a",
                        "mesh_b",
                        "rot_upper",
                        "Upper Bone",
                        "rot_lower",
                        "Lower Bone",
                        bindings)));

        final McpWeightOverlayRenderer.WeightOverlayConfig weightCfg = new McpWeightOverlayRenderer.WeightOverlayConfig(
                McpWeightOverlayRenderer.MODE_MULTI_PALETTE, List.of(), List.of(), 0.55, 8.0, 0.01, 1, 500, true);
        final McpMeshRasterizer.InspectOverlays overlays = new McpMeshRasterizer.InspectOverlays(
                true, false, false, false, false, false, 0.25, false, true, true, weightCfg);

        final McpMeshRasterizer.InspectResult result = McpMeshRasterizer.rasterizeFullModelInspect(
                List.of(meshA, meshB),
                List.of(),
                Map.of(),
                List.of(),
                new McpMeshRasterizer.ModelRoi(-1.2, -0.8, 1.2, 0.8),
                0.0,
                256,
                170,
                256,
                0,
                overlays,
                null,
                snapshot);

        final McpWeightOverlayRenderer.WeightSummary summary = result.weightSummary();
        assertNotNull(summary);
        assertEquals(McpWeightOverlayRenderer.MODE_MULTI_PALETTE, summary.mode());
        assertEquals(2, summary.palette().size());
        assertEquals("rot_upper", summary.palette().get(0).sourceId());
        assertEquals(
                McpWeightOverlayRenderer.KIND_ROTATION_DEFORMER,
                summary.palette().get(0).kind());
        assertEquals("rot_lower", summary.palette().get(1).sourceId());
        assertEquals(
                McpWeightOverlayRenderer.KIND_ROTATION_DEFORMER,
                summary.palette().get(1).kind());
        assertEquals(4, summary.positiveVertexCount());
        assertEquals(4, summary.multiSourceVertexCount());
        assertEquals(4, summary.renderedPieCount());
        assertEquals(1, summary.sampledPieStride());

        // Check that vertex (0.0, -0.5) has pie pixels matching palette[0] on right half and palette[1] on left half.
        final BufferedImage img = result.image();
        final double vx = result.transform().modelToPixelX(0.0);
        final double vy = result.transform().modelToPixelY(-0.5);
        final int rightSectorArgb = img.getRGB((int) Math.round(vx + 3.0), (int) Math.round(vy));
        final int leftSectorArgb = img.getRGB((int) Math.round(vx - 3.0), (int) Math.round(vy));
        final McpWeightOverlayRenderer.PaletteEntry p0 = summary.palette().get(0);
        final McpWeightOverlayRenderer.PaletteEntry p1 = summary.palette().get(1);
        assertColorClose(rightSectorArgb, p0.r(), p0.g(), p0.b(), 35);
        assertColorClose(leftSectorArgb, p1.r(), p1.g(), p1.b(), 35);
    }

    @Test
    void enforcesDeterministicPieBudgetCapAndMinWeightThreshold() {
        // Build a 10x10 grid mesh (100 vertices) where every vertex has positive weight.
        final int grid = 10;
        final float[] positions = new float[grid * grid * 2];
        final float[] uvs = new float[grid * grid * 2];
        final List<GlueVertexBinding> bindings = new ArrayList<>();
        for (int y = 0; y < grid; y++) {
            for (int x = 0; x < grid; x++) {
                final int idx = y * grid + x;
                positions[idx * 2] = -1.0F + 2.0F * x / (grid - 1);
                positions[idx * 2 + 1] = -1.0F + 2.0F * y / (grid - 1);
                uvs[idx * 2] = (float) x / (grid - 1);
                uvs[idx * 2 + 1] = (float) y / (grid - 1);
                final float w = idx < 20 ? 0.05F : 0.8F;
                bindings.add(new GlueVertexBinding(idx, idx, w, 1.0F - w));
            }
        }
        final int[] indices = new int[] {0, 1, grid};
        final McpMeshRasterizer.RenderMesh rm = new McpMeshRasterizer.RenderMesh(
                "dense_mesh",
                "Dense",
                null,
                100,
                0,
                1.0F,
                true,
                positions,
                uvs,
                indices,
                null,
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false);
        final McpMeshRasterizer.InspectMesh mesh = new McpMeshRasterizer.InspectMesh(rm, null, null, true);
        final McpWeightOverlayRenderer.WeightSnapshot snapshot = new McpWeightOverlayRenderer.WeightSnapshot(
                "5.3.05",
                List.of(new McpWeightOverlayRenderer.GlueWeightRecord(
                        "g_dense", "Dense", 1.0F, "dense_mesh", "other", null, null, null, null, bindings)));

        // Threshold 0.1 filters out the first 20 vertices (w=0.05), leaving 80 candidates; cap maxPieVertices=20.
        final McpWeightOverlayRenderer.WeightOverlayConfig cfg = new McpWeightOverlayRenderer.WeightOverlayConfig(
                McpWeightOverlayRenderer.MODE_SINGLE_GRADIENT,
                List.of("g_dense"),
                List.of(),
                0.65,
                4.0,
                0.1,
                1,
                20,
                true);
        final McpMeshRasterizer.InspectOverlays overlays = new McpMeshRasterizer.InspectOverlays(
                false, false, false, false, false, false, 0.25, false, false, true, cfg);

        final McpMeshRasterizer.InspectResult result = McpMeshRasterizer.rasterizeFullModelInspect(
                List.of(mesh),
                List.of(),
                Map.of(),
                List.of(),
                new McpMeshRasterizer.ModelRoi(-1.1, -1.1, 1.1, 1.1),
                0.0,
                128,
                128,
                128,
                0,
                overlays,
                null,
                snapshot);

        final McpWeightOverlayRenderer.WeightSummary summary = result.weightSummary();
        assertNotNull(summary);
        assertEquals(100, summary.evaluatedVertexCount());
        assertEquals(80, summary.positiveVertexCount());
        assertEquals(4, summary.sampledPieStride());
        assertEquals(20, summary.renderedPieCount());
        assertEquals(0.8, summary.minWeight(), 1e-5);
        assertEquals(0.8, summary.maxWeight(), 1e-5);
    }

    private static McpMeshRasterizer.InspectMesh quadMesh(
            final String id,
            final float minX,
            final float minY,
            final float maxX,
            final float maxY,
            final boolean target) {
        final float[] pos = {minX, minY, maxX, minY, maxX, maxY, minX, maxY};
        final float[] uvs = {0, 0, 1, 0, 1, 1, 0, 1};
        final int[] indices = {0, 1, 2, 0, 2, 3};
        final int[] argb = new int[4];
        java.util.Arrays.fill(argb, 0xFF404040);
        final TexturePixels pixels = new TexturePixels(2, 2, argb);
        final McpMeshRasterizer.RenderMesh rm = new McpMeshRasterizer.RenderMesh(
                id,
                id,
                null,
                100,
                0,
                1.0F,
                true,
                pos,
                uvs,
                indices,
                pixels,
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false);
        return new McpMeshRasterizer.InspectMesh(rm, null, pos, target);
    }

    private static void assertColorClose(
            final int argb, final int expR, final int expG, final int expB, final int tol) {
        final int r = (argb >>> 16) & 0xFF;
        final int g = (argb >>> 8) & 0xFF;
        final int b = argb & 0xFF;
        assertTrue(
                Math.abs(r - expR) <= tol && Math.abs(g - expG) <= tol && Math.abs(b - expB) <= tol,
                "Expected RGB near (" + expR + "," + expG + "," + expB + ") but got (" + r + "," + g + "," + b + ")");
    }
}
