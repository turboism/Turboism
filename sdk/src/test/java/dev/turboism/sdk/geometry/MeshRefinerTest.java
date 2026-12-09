package dev.turboism.sdk.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class MeshRefinerTest {

    @Test
    void refinesQuadPreservingOriginalVerticesAndInterpolatingPositions() {
        final List<Point2> uvs =
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f));
        final List<Point2> positions =
                List.of(new Point2(-10f, -10f), new Point2(10f, -10f), new Point2(10f, 10f), new Point2(-10f, 10f));
        final List<Integer> tris = List.of(0, 1, 2, 0, 2, 3);

        final MeshRefiner.Result result = MeshRefiner.refine(uvs, positions, tris, null, MeshRefiner.Options.defaults());

        assertEquals(4, result.originalVertexCount());
        assertTrue(result.addedPoints() > 0);
        assertEquals(result.addedPoints() * 2, result.addedTriangles());
        assertEquals(result.addedPoints(), result.newVertexWeights().size());
        assertEquals(uvs, result.uvs().subList(0, 4));
        assertEquals(positions, result.positions().subList(0, 4));
        for (int i = 0; i < result.addedPoints(); i++) {
            final Point2 expected = result.newVertexWeights().get(i).interpolate(positions);
            assertEquals(expected, result.positions().get(4 + i));
        }
    }

    @Test
    void restrictsRefinementToTargetTriangleSubset() {
        final List<Point2> uvs =
                List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(1f, 1f), new Point2(0f, 1f));
        final List<Integer> tris = List.of(0, 1, 2, 0, 2, 3);

        final MeshRefiner.Result result =
                MeshRefiner.refine(uvs, uvs, tris, Set.of(0), MeshRefiner.Options.defaults());

        assertEquals(1, result.addedPoints());
        assertEquals(2, result.addedTriangles());
    }
}
