package dev.turboism.plugin.skinningweighttools.domain;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds immutable {@link CanvasOverlayScene} geometry highlighting unmatched target ArtMesh
 * vertices from a {@link WeightTransferPreview}.
 */
public final class UnmatchedVertexOverlayBuilder {

    /** High-contrast amber-red fill for unmatched vertex markers. */
    private static final UiColor UNMATCHED_FILL = new UiColor(0.96F, 0.28F, 0.20F, 0.92F);
    /** Crisp light outline for contrast over dark or light art textures. */
    private static final UiColor UNMATCHED_BORDER = new UiColor(1.0F, 0.95F, 0.85F, 1.0F);
    /** Point marker diameter in screen pixels. */
    private static final int POINT_PIXEL_SIZE = 9;

    private UnmatchedVertexOverlayBuilder() {}

    /**
     * Builds an overlay scene plotting all in-range unmatched target vertices from {@code preview}.
     *
     * @param preview weight transfer preview containing bounded unmatched vertex indices
     * @param snapshot model snapshot providing target vertex coordinates
     * @return immutable overlay scene, or {@link CanvasOverlayScene#EMPTY} when no points can be plotted
     */
    public static CanvasOverlayScene build(final WeightTransferPreview preview, final SkinningModelSnapshot snapshot) {
        Objects.requireNonNull(preview, "preview");
        Objects.requireNonNull(snapshot, "snapshot");
        final List<Integer> unmatched = preview.unmatchedVertexIndices();
        if (unmatched.isEmpty()) {
            return CanvasOverlayScene.EMPTY;
        }
        final List<Point2> positions = snapshot.vertexPositions(preview.targetArtMeshId(), preview.geometrySpace());
        return build(preview, positions);
    }

    /**
     * Builds an overlay scene plotting all in-range unmatched target vertices from {@code preview}
     * using pre-resolved target vertex positions.
     *
     * @param preview weight transfer preview containing bounded unmatched vertex indices
     * @param targetPositions target ArtMesh vertex positions in {@code preview.geometrySpace()}
     * @return immutable overlay scene, or {@link CanvasOverlayScene#EMPTY} when no points can be plotted
     */
    public static CanvasOverlayScene build(final WeightTransferPreview preview, final List<Point2> targetPositions) {
        Objects.requireNonNull(preview, "preview");
        final List<Integer> unmatched = preview.unmatchedVertexIndices();
        if (unmatched.isEmpty() || targetPositions == null || targetPositions.isEmpty()) {
            return CanvasOverlayScene.EMPTY;
        }
        final List<Point2> points = new ArrayList<>(unmatched.size());
        for (final Integer idx : unmatched) {
            if (idx != null && idx >= 0 && idx < targetPositions.size()) {
                points.add(targetPositions.get(idx));
            }
        }
        if (points.isEmpty()) {
            return CanvasOverlayScene.EMPTY;
        }
        final CanvasOverlayScene.PointLayer layer =
                new CanvasOverlayScene.PointLayer(points, POINT_PIXEL_SIZE, UNMATCHED_FILL, UNMATCHED_BORDER);
        return new CanvasOverlayScene(List.of(), List.of(layer), List.of());
    }
}
