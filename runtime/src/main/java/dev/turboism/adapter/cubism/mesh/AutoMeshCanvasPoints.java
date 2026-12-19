package dev.turboism.adapter.cubism.mesh;

import dev.turboism.automesh.AutoMeshWriteLayout;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Converts one plugin layout into the mesh-space geometry the Editor's own Auto Mesh writes.
 *
 * <p>The Editor's editable mesh shares the ArtMesh base position space, so the plugin supplies
 * positions and uvs in that same space. The write applies both arrays unchanged and derives the
 * triangle edges from the returned indices. Edges are undirected and appear once; native code adds
 * them with an "if not exists" call, so a pair shared by two triangles must not be offered twice.</p>
 */
final class AutoMeshCanvasPoints {

    /** Vertices one triangle names; every triangle block consumes this many indices. */
    private static final int TRIANGLE_VERTICES = 3;

    private static final String MESSAGE_NO_VERTICES = "the layout carries no vertices";

    private static final String MESSAGE_NO_TRIANGLES = "the layout carries no triangles";

    private static final String MESSAGE_POSITION_CHANGED =
            "The native writer changed the generated vertex order or positions.";

    private final float[] pointsXY;
    private final float[] textureUvs;
    private final int[] edgePairs;

    private AutoMeshCanvasPoints(final float[] pointsXY, final float[] textureUvs, final int[] edgePairs) {
        this.pointsXY = pointsXY;
        this.textureUvs = textureUvs;
        this.edgePairs = edgePairs;
    }

    /**
     * Converts one layout into base-space points and the unique triangle edges that reference them.
     *
     * @param layout the plugin layout
     * @return the mesh-space geometry
     * @throws IllegalArgumentException when the layout carries no vertices or triangles
     */
    static AutoMeshCanvasPoints of(final AutoMeshWriteLayout layout) {
        Objects.requireNonNull(layout, "layout");
        final List<Point2> positions = layout.geometry().positions();
        final List<Point2> uvs = layout.geometry().uvs();
        if (positions.isEmpty()) {
            throw new IllegalArgumentException(MESSAGE_NO_VERTICES);
        }
        final List<Integer> indices = layout.geometry().triangleIndices();
        if (indices.isEmpty()) {
            throw new IllegalArgumentException(MESSAGE_NO_TRIANGLES);
        }
        final float[] points = new float[positions.size() * 2];
        final float[] textureUvs = new float[points.length];
        for (int index = 0; index < positions.size(); index++) {
            final Point2 position = positions.get(index);
            final Point2 uv = uvs.get(index);
            points[index * 2] = position.x();
            points[index * 2 + 1] = position.y();
            textureUvs[index * 2] = uv.x();
            textureUvs[index * 2 + 1] = uv.y();
        }
        return new AutoMeshCanvasPoints(points, textureUvs, uniqueEdges(indices, positions.size()));
    }

    /** @return the canvas points as {@code x0, y0, x1, y1, ...} */
    float[] pointsXY() {
        return pointsXY.clone();
    }

    /** Returns the uv array when the native writer keeps the generated vertex order and positions. */
    float[] textureUvsFor(final float[] writtenPositions) {
        if (!Arrays.equals(pointsXY, writtenPositions)) {
            throw new IllegalStateException(MESSAGE_POSITION_CHANGED);
        }
        return textureUvs.clone();
    }

    /** @return the undirected triangle edges as {@code first0, second0, first1, second1, ...} */
    int[] edgePairs() {
        return edgePairs.clone();
    }

    /**
     * Returns every triangle edge once, ordered by the triangle list.
     *
     * <p>An edge whose endpoints coincide carries no triangle and would make the host refuse the
     * whole layout, so it is dropped here instead of failing the write.</p>
     */
    private static int[] uniqueEdges(final List<Integer> triangleIndices, final int vertexCount) {
        final List<int[]> edges = new ArrayList<>();
        for (int block = 0; block + TRIANGLE_VERTICES <= triangleIndices.size(); block += TRIANGLE_VERTICES) {
            for (int side = 0; side < TRIANGLE_VERTICES; side++) {
                final int first = triangleIndices.get(block + side);
                final int second = triangleIndices.get(block + (side + 1) % TRIANGLE_VERTICES);
                requireVertex(first, vertexCount);
                requireVertex(second, vertexCount);
                if (first == second || contains(edges, first, second)) {
                    continue;
                }
                edges.add(new int[] {first, second});
            }
        }
        final int[] pairs = new int[edges.size() * 2];
        for (int index = 0; index < edges.size(); index++) {
            pairs[index * 2] = edges.get(index)[0];
            pairs[index * 2 + 1] = edges.get(index)[1];
        }
        return pairs;
    }

    private static boolean contains(final List<int[]> edges, final int first, final int second) {
        for (final int[] edge : edges) {
            if ((edge[0] == first && edge[1] == second) || (edge[0] == second && edge[1] == first)) {
                return true;
            }
        }
        return false;
    }

    private static void requireVertex(final int index, final int vertexCount) {
        if (index < 0 || index >= vertexCount) {
            throw new IllegalArgumentException("the layout names a triangle vertex outside its point range");
        }
    }
}
