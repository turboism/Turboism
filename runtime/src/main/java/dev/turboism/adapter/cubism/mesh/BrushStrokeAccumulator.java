package dev.turboism.adapter.cubism.mesh;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/** In-memory stroke union with a radius snapshot captured at primary press. */
final class BrushStrokeAccumulator {
    private final BitSet hits = new BitSet();
    private int radiusPixels;
    private boolean active;

    boolean active() {
        return active;
    }

    int radiusPixels() {
        if (!active) throw new IllegalStateException("no active brush stroke");
        return radiusPixels;
    }

    void press(final int radiusPixels) {
        if (radiusPixels < 0) throw new IllegalArgumentException("radiusPixels must be non-negative");
        this.radiusPixels = radiusPixels;
        hits.clear();
        active = true;
    }

    void addHit(final int index) {
        if (index < 0) throw new IllegalArgumentException("hit index must be non-negative");
        if (!active) return;
        hits.set(index);
    }

    void addHits(final List<Integer> indices) {
        Objects.requireNonNull(indices, "indices");
        if (!active) return;
        for (Integer index : indices) {
            if (index == null || index < 0) throw new IllegalArgumentException("hit index must be non-negative");
            hits.set(index);
        }
    }

    void addHitsInCircle(final float[] flatPoints, final float centerX, final float centerY, final float radius) {
        if (!active) return;
        BrushHitTest.collectIndicesInCircle(flatPoints, centerX, centerY, radius, hits);
    }

    void addHitsInCircle(final List<Point2> points, final float centerX, final float centerY, final float radius) {
        if (!active) return;
        BrushHitTest.collectIndicesInCircle(points, centerX, centerY, radius, hits);
    }

    void addHitsWithinStroke(
            final float[] flatPoints,
            final float startX,
            final float startY,
            final float endX,
            final float endY,
            final float radius) {
        if (!active) return;
        BrushHitTest.collectIndicesWithinStroke(flatPoints, startX, startY, endX, endY, radius, hits);
    }

    void addHitsWithinStroke(
            final List<Point2> points,
            final float startX,
            final float startY,
            final float endX,
            final float endY,
            final float radius) {
        if (!active) return;
        BrushHitTest.collectIndicesWithinStroke(points, startX, startY, endX, endY, radius, hits);
    }

    List<Integer> release() {
        if (!active || hits.isEmpty()) {
            hits.clear();
            active = false;
            return List.of();
        }
        final ArrayList<Integer> result = new ArrayList<>(hits.cardinality());
        for (int index = hits.nextSetBit(0); index >= 0; index = hits.nextSetBit(index + 1)) {
            result.add(index);
            if (index == Integer.MAX_VALUE) break;
        }
        hits.clear();
        active = false;
        return List.copyOf(result);
    }

    void cancel() {
        hits.clear();
        active = false;
    }
}
