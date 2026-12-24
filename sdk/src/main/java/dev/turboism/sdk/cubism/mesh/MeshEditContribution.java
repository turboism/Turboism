package dev.turboism.sdk.cubism.mesh;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Extra deletions a plugin wants folded into a host edit.
 *
 * <p>This is a description, not executable write logic. The runtime validates it against the live
 * mesh and applies it itself, so plugin code cannot directly mutate host geometry. The participant
 * that produces this value still runs synchronously; see {@link MeshEditParticipant}.</p>
 *
 * @param points the points
 * @param edges the edges
 */
@CubismEditor
public record MeshEditContribution(List<MeshPointRef> points, List<MeshEdgeRef> edges) {

    private static final MeshEditContribution NONE = new MeshEditContribution(List.of(), List.of());

    /**
     * Creates a new {@code MeshEditContribution} instance.
     *
     * @param points the points
     * @param edges the edges
     */
    public MeshEditContribution {
        points = List.copyOf(Objects.requireNonNull(points, "points"));
        edges = List.copyOf(Objects.requireNonNull(edges, "edges"));
    }

    /**
     * Contribute nothing; the host edit proceeds exactly as it would unmodified.
     *
     * @return the none
     */
    public static MeshEditContribution none() {
        return NONE;
    }

    /**
     * Contribute deletion of the supplied mesh points only.
     *
     * @param points the points
     * @return the resulting {@code MeshEditContribution}
     */
    public static MeshEditContribution ofPoints(final List<MeshPointRef> points) {
        return new MeshEditContribution(points, List.of());
    }

    /**
     * Contribute deletion of the supplied mesh edges only.
     *
     * @param edges the edges
     * @return the resulting {@code MeshEditContribution}
     */
    public static MeshEditContribution ofEdges(final List<MeshEdgeRef> edges) {
        return new MeshEditContribution(List.of(), edges);
    }

    /**
     * Returns whether this contribution requests no point or edge deletions.
     *
     * @return {@code true} if is empty, otherwise {@code false}
     */
    public boolean isEmpty() {
        return points.isEmpty() && edges.isEmpty();
    }
}
