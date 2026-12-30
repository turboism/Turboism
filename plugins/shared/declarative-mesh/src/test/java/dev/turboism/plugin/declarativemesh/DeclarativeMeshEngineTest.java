package dev.turboism.plugin.declarativemesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.declarativemesh.DeclarativeMeshEngine.SolveResult;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.ConcentricRadialSpec;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe.TopologyPrimitive;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.List;
import org.junit.jupiter.api.Test;

final class DeclarativeMeshEngineTest {

    private static final int OPAQUE_WHITE = 0xFFFFFFFF;

    @Test
    void recipePopulatesDefaultActivePrimitiveSpecAndRejectsInvalidBounds() {
        final DeclarativeMeshRecipe recipe = new DeclarativeMeshRecipe(
                DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                TopologyPrimitive.CONCENTRIC_RADIAL,
                DeclarativeMeshRecipe.DEFAULT_OUTER_MARGIN_PX,
                DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD,
                DeclarativeMeshRecipe.DEFAULT_MAX_VERTICES,
                null,
                null,
                null,
                null);

        assertNotNull(recipe.concentricRadial());
        assertEquals(TopologyPrimitive.CONCENTRIC_RADIAL, TopologyPrimitive.fromWireName("concentric_radial"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DeclarativeMeshRecipe(
                        99, TopologyPrimitive.CONCENTRIC_RADIAL, 2.0, 16, 2048, null, null, null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new DeclarativeMeshRecipe(
                        DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                        TopologyPrimitive.CONCENTRIC_RADIAL,
                        -1.0,
                        16,
                        2048,
                        null,
                        null,
                        null,
                        null));
    }

    @Test
    void solveProducesWritableManifoldMeshForCircularSilhouette() {
        final int size = 128;
        final double center = 64.0;
        final double radius = 40.0;
        final int[] argb = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                final double dx = (x + 0.5) - center;
                final double dy = (y + 0.5) - center;
                if (Math.hypot(dx, dy) <= radius) {
                    argb[y * size + x] = OPAQUE_WHITE;
                }
            }
        }
        final TexturePixels texture = fullTexture(size, size, argb);
        final ArtMeshGeometry existing = fullQuadGeometry(size, size);
        final DeclarativeMeshRecipe recipe = new DeclarativeMeshRecipe(
                DeclarativeMeshRecipe.SCHEMA_VERSION_V1,
                TopologyPrimitive.CONCENTRIC_RADIAL,
                2.0,
                16,
                1024,
                ConcentricRadialSpec.defaults(),
                null,
                null,
                null);

        final SolveResult result = DeclarativeMeshEngine.solve(existing, texture, recipe);

        assertTrue(result.isWritable(), "Expected clean manifold mesh: " + result.quality());
        assertTrue(result.geometry().positions().size() >= 3);
        assertTrue(result.geometry().triangleIndices().size() >= 3);
        assertTrue(result.quality().opaqueCoverageRatio() >= 0.99);
    }

    @Test
    void solveAutoSelectsRecipeAndProducesWritableMesh() {
        final int width = 160;
        final int height = 64;
        final int[] argb = new int[width * height];
        for (int y = 20; y < 44; y++) {
            for (int x = 16; x < 144; x++) {
                argb[y * width + x] = OPAQUE_WHITE;
            }
        }
        final TexturePixels texture = fullTexture(width, height, argb);
        final ArtMeshGeometry existing = fullQuadGeometry(width, height);

        final SolveResult result = DeclarativeMeshEngine.solveAuto(existing, texture, 2.0, 16);

        assertTrue(result.isWritable(), "Expected clean manifold mesh: " + result.quality());
        assertEquals(2.0, result.recipe().outerMarginPx());
        assertEquals(16, result.recipe().alphaThreshold());
    }

    private static TexturePixels fullTexture(final int w, final int h, final int[] argb) {
        return new TexturePixels(w, h, argb, new double[] {w, 0.0, 0.0, 0.0, h, 0.0});
    }

    private static ArtMeshGeometry fullQuadGeometry(final int w, final int h) {
        final List<Point2> pos = List.of(new Point2(0, 0), new Point2(w, 0), new Point2(w, h), new Point2(0, h));
        final List<Point2> uvs = List.of(new Point2(0, 0), new Point2(1, 0), new Point2(1, 1), new Point2(0, 1));
        return new ArtMeshGeometry(pos, uvs, List.of(0, 1, 2, 0, 2, 3));
    }
}
