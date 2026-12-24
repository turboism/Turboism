package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Outcome of strict vertex-edge topological 1:1 bijection verification between two objects.
 *
 * @param compatible whether both objects satisfy strict 1:1 point-line topology isomorphism
 * @param summary concise user-facing verification summary
 * @param details detailed diagnostic message when verification fails
 * @param leftVertexCount vertex or control-point count of object A
 * @param rightVertexCount vertex or control-point count of object B
 * @param leftEdgeCount unique undirected edge count of object A
 * @param rightEdgeCount unique undirected edge count of object B
 * @param leftTriangleCount triangle count of object A (0 for deformers)
 * @param rightTriangleCount triangle count of object B (0 for deformers)
 * @param unmatchedVertexCount number of vertices that lacked a bijective reflected partner
 * @param unmatchedEdgeCount number of undirected edges that failed edge bijection
 * @param vertexMapAtoB proven 1:1 mapping {@code indexA -> indexB} when compatible, empty otherwise
 */
@CubismEditor
public record TopologyCheckResult(
        boolean compatible,
        String summary,
        String details,
        int leftVertexCount,
        int rightVertexCount,
        int leftEdgeCount,
        int rightEdgeCount,
        int leftTriangleCount,
        int rightTriangleCount,
        int unmatchedVertexCount,
        int unmatchedEdgeCount,
        List<Integer> vertexMapAtoB) {
    /**
     * Validates non-null text and defensively copies the vertex mapping list.
     *
     * @param compatible the compatible
     * @param summary the summary
     * @param details the details
     * @param leftVertexCount the left vertex count
     * @param rightVertexCount the right vertex count
     * @param leftEdgeCount the left edge count
     * @param rightEdgeCount the right edge count
     * @param leftTriangleCount the left triangle count
     * @param rightTriangleCount the right triangle count
     * @param unmatchedVertexCount the unmatched vertex count
     * @param unmatchedEdgeCount the unmatched edge count
     * @param vertexMapAtoB the vertex map ato b
     */
    public TopologyCheckResult {
        summary = summary == null ? "" : summary;
        details = details == null ? "" : details;
        vertexMapAtoB = List.copyOf(Objects.requireNonNull(vertexMapAtoB, "vertexMapAtoB"));
    }

    /**
     * Creates an incompatible diagnostic outcome with empty vertex mapping.
     *
     * @param summary the summary
     * @param details the details
     * @param leftVertexCount the left vertex count
     * @param rightVertexCount the right vertex count
     * @param leftEdgeCount the left edge count
     * @param rightEdgeCount the right edge count
     * @param leftTriangleCount the left triangle count
     * @param rightTriangleCount the right triangle count
     * @param unmatchedVertexCount the unmatched vertex count
     * @param unmatchedEdgeCount the unmatched edge count
     * @return the incompatible
     */
    public static TopologyCheckResult incompatible(
            final String summary,
            final String details,
            final int leftVertexCount,
            final int rightVertexCount,
            final int leftEdgeCount,
            final int rightEdgeCount,
            final int leftTriangleCount,
            final int rightTriangleCount,
            final int unmatchedVertexCount,
            final int unmatchedEdgeCount) {
        return new TopologyCheckResult(
                false,
                summary,
                details,
                leftVertexCount,
                rightVertexCount,
                leftEdgeCount,
                rightEdgeCount,
                leftTriangleCount,
                rightTriangleCount,
                unmatchedVertexCount,
                unmatchedEdgeCount,
                List.of());
    }
}
