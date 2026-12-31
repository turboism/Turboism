package dev.turboism.adapter.cubism.mesh;

import dev.turboism.internal.Requirements;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/** Pure component-space circle and round-cap capsule hit testing for selection brushes. */
final class BrushHitTest {
    private BrushHitTest() {}

    static List<Integer> indicesInCircle(
            final List<Point2> points, final float centerX, final float centerY, final float radius) {
        Objects.requireNonNull(points, "points");
        Requirements.finite(centerX, "centerX");
        Requirements.finite(centerY, "centerY");
        requireRadius(radius);
        final ArrayList<Integer> indices = new ArrayList<>();
        final float minX = centerX - radius;
        final float maxX = centerX + radius;
        final float minY = centerY - radius;
        final float maxY = centerY + radius;
        final float radiusSquared = radius * radius;
        for (int index = 0; index < points.size(); index++) {
            final Point2 point = Objects.requireNonNull(points.get(index), "points[" + index + "]");
            final float x = point.x();
            final float y = point.y();
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            final float dx = x - centerX;
            final float dy = y - centerY;
            if (dx * dx + dy * dy <= radiusSquared) indices.add(index);
        }
        return List.copyOf(indices);
    }

    static void collectIndicesInCircle(
            final List<Point2> points,
            final float centerX,
            final float centerY,
            final float radius,
            final BitSet target) {
        Objects.requireNonNull(points, "points");
        Objects.requireNonNull(target, "target");
        Requirements.finite(centerX, "centerX");
        Requirements.finite(centerY, "centerY");
        requireRadius(radius);
        final float minX = centerX - radius;
        final float maxX = centerX + radius;
        final float minY = centerY - radius;
        final float maxY = centerY + radius;
        final float radiusSquared = radius * radius;
        for (int index = 0; index < points.size(); index++) {
            final Point2 point = Objects.requireNonNull(points.get(index), "points[" + index + "]");
            final float x = point.x();
            final float y = point.y();
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            final float dx = x - centerX;
            final float dy = y - centerY;
            if (dx * dx + dy * dy <= radiusSquared) target.set(index);
        }
    }

    static void collectIndicesInCircle(
            final float[] flatPoints,
            final float centerX,
            final float centerY,
            final float radius,
            final BitSet target) {
        Objects.requireNonNull(target, "target");
        requireFlatPairs(flatPoints);
        Requirements.finite(centerX, "centerX");
        Requirements.finite(centerY, "centerY");
        requireRadius(radius);
        final float minX = centerX - radius;
        final float maxX = centerX + radius;
        final float minY = centerY - radius;
        final float maxY = centerY + radius;
        final float radiusSquared = radius * radius;
        for (int offset = 0, index = 0; offset < flatPoints.length; offset += 2, index++) {
            final float x = flatPoints[offset];
            final float y = flatPoints[offset + 1];
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            final float dx = x - centerX;
            final float dy = y - centerY;
            if (dx * dx + dy * dy <= radiusSquared) target.set(index);
        }
    }

    static void collectIndicesInCircle(
            final float[] flatPoints,
            final float centerX,
            final float centerY,
            final float radius,
            final IntConsumer consumer) {
        Objects.requireNonNull(consumer, "consumer");
        requireFlatPairs(flatPoints);
        Requirements.finite(centerX, "centerX");
        Requirements.finite(centerY, "centerY");
        requireRadius(radius);
        final float minX = centerX - radius;
        final float maxX = centerX + radius;
        final float minY = centerY - radius;
        final float maxY = centerY + radius;
        final float radiusSquared = radius * radius;
        for (int offset = 0, index = 0; offset < flatPoints.length; offset += 2, index++) {
            final float x = flatPoints[offset];
            final float y = flatPoints[offset + 1];
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            final float dx = x - centerX;
            final float dy = y - centerY;
            if (dx * dx + dy * dy <= radiusSquared) consumer.accept(index);
        }
    }

    static boolean contains(
            final float x, final float y, final float centerX, final float centerY, final float radius) {
        Requirements.finite(x, "x");
        Requirements.finite(y, "y");
        Requirements.finite(centerX, "centerX");
        Requirements.finite(centerY, "centerY");
        requireRadius(radius);
        final float dx = x - centerX;
        final float dy = y - centerY;
        return dx * dx + dy * dy <= radius * radius;
    }

    static List<Integer> indicesWithinStroke(
            final List<Point2> points,
            final float startX,
            final float startY,
            final float endX,
            final float endY,
            final float radius) {
        Objects.requireNonNull(points, "points");
        Requirements.finite(startX, "startX");
        Requirements.finite(startY, "startY");
        Requirements.finite(endX, "endX");
        Requirements.finite(endY, "endY");
        requireRadius(radius);
        final ArrayList<Integer> indices = new ArrayList<>();
        final float minX = Math.min(startX, endX) - radius;
        final float maxX = Math.max(startX, endX) + radius;
        final float minY = Math.min(startY, endY) - radius;
        final float maxY = Math.max(startY, endY) + radius;
        final float dx = endX - startX;
        final float dy = endY - startY;
        final float lengthSquared = dx * dx + dy * dy;
        final float radiusSquared = radius * radius;
        for (int index = 0; index < points.size(); index++) {
            final Point2 point = Objects.requireNonNull(points.get(index), "points[" + index + "]");
            final float x = point.x();
            final float y = point.y();
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            if (withinCapsule(x, y, startX, startY, dx, dy, lengthSquared, radiusSquared)) indices.add(index);
        }
        return List.copyOf(indices);
    }

    static void collectIndicesWithinStroke(
            final List<Point2> points,
            final float startX,
            final float startY,
            final float endX,
            final float endY,
            final float radius,
            final BitSet target) {
        Objects.requireNonNull(points, "points");
        Objects.requireNonNull(target, "target");
        Requirements.finite(startX, "startX");
        Requirements.finite(startY, "startY");
        Requirements.finite(endX, "endX");
        Requirements.finite(endY, "endY");
        requireRadius(radius);
        final float minX = Math.min(startX, endX) - radius;
        final float maxX = Math.max(startX, endX) + radius;
        final float minY = Math.min(startY, endY) - radius;
        final float maxY = Math.max(startY, endY) + radius;
        final float dx = endX - startX;
        final float dy = endY - startY;
        final float lengthSquared = dx * dx + dy * dy;
        final float radiusSquared = radius * radius;
        for (int index = 0; index < points.size(); index++) {
            final Point2 point = Objects.requireNonNull(points.get(index), "points[" + index + "]");
            final float x = point.x();
            final float y = point.y();
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            if (withinCapsule(x, y, startX, startY, dx, dy, lengthSquared, radiusSquared)) target.set(index);
        }
    }

    static void collectIndicesWithinStroke(
            final float[] flatPoints,
            final float startX,
            final float startY,
            final float endX,
            final float endY,
            final float radius,
            final BitSet target) {
        Objects.requireNonNull(target, "target");
        requireFlatPairs(flatPoints);
        Requirements.finite(startX, "startX");
        Requirements.finite(startY, "startY");
        Requirements.finite(endX, "endX");
        Requirements.finite(endY, "endY");
        requireRadius(radius);
        final float minX = Math.min(startX, endX) - radius;
        final float maxX = Math.max(startX, endX) + radius;
        final float minY = Math.min(startY, endY) - radius;
        final float maxY = Math.max(startY, endY) + radius;
        final float dx = endX - startX;
        final float dy = endY - startY;
        final float lengthSquared = dx * dx + dy * dy;
        final float radiusSquared = radius * radius;
        for (int offset = 0, index = 0; offset < flatPoints.length; offset += 2, index++) {
            final float x = flatPoints[offset];
            final float y = flatPoints[offset + 1];
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            if (withinCapsule(x, y, startX, startY, dx, dy, lengthSquared, radiusSquared)) target.set(index);
        }
    }

    static void collectIndicesWithinStroke(
            final float[] flatPoints,
            final float startX,
            final float startY,
            final float endX,
            final float endY,
            final float radius,
            final IntConsumer consumer) {
        Objects.requireNonNull(consumer, "consumer");
        requireFlatPairs(flatPoints);
        Requirements.finite(startX, "startX");
        Requirements.finite(startY, "startY");
        Requirements.finite(endX, "endX");
        Requirements.finite(endY, "endY");
        requireRadius(radius);
        final float minX = Math.min(startX, endX) - radius;
        final float maxX = Math.max(startX, endX) + radius;
        final float minY = Math.min(startY, endY) - radius;
        final float maxY = Math.max(startY, endY) + radius;
        final float dx = endX - startX;
        final float dy = endY - startY;
        final float lengthSquared = dx * dx + dy * dy;
        final float radiusSquared = radius * radius;
        for (int offset = 0, index = 0; offset < flatPoints.length; offset += 2, index++) {
            final float x = flatPoints[offset];
            final float y = flatPoints[offset + 1];
            Requirements.finite(x, "x");
            Requirements.finite(y, "y");
            if (x < minX || x > maxX || y < minY || y > maxY) continue;
            if (withinCapsule(x, y, startX, startY, dx, dy, lengthSquared, radiusSquared)) consumer.accept(index);
        }
    }

    static boolean withinStroke(
            final float x,
            final float y,
            final float startX,
            final float startY,
            final float endX,
            final float endY,
            final float radius) {
        Requirements.finite(x, "x");
        Requirements.finite(y, "y");
        Requirements.finite(startX, "startX");
        Requirements.finite(startY, "startY");
        Requirements.finite(endX, "endX");
        Requirements.finite(endY, "endY");
        requireRadius(radius);
        final float dx = endX - startX;
        final float dy = endY - startY;
        return withinCapsule(x, y, startX, startY, dx, dy, dx * dx + dy * dy, radius * radius);
    }

    private static boolean withinCapsule(
            final float x,
            final float y,
            final float startX,
            final float startY,
            final float dx,
            final float dy,
            final float lengthSquared,
            final float radiusSquared) {
        final float projection = lengthSquared == 0.0f ? 0.0f : ((x - startX) * dx + (y - startY) * dy) / lengthSquared;
        final float clamped = Math.max(0.0f, Math.min(1.0f, projection));
        final float nearX = startX + clamped * dx;
        final float nearY = startY + clamped * dy;
        final float px = x - nearX;
        final float py = y - nearY;
        return px * px + py * py <= radiusSquared;
    }

    private static void requireFlatPairs(final float[] flatPoints) {
        Objects.requireNonNull(flatPoints, "flatPoints");
        if ((flatPoints.length & 1) != 0) {
            throw new IllegalArgumentException("flatPoints must contain XY pairs: " + flatPoints.length);
        }
    }

    private static void requireRadius(final float radius) {
        Requirements.finite(radius, "radius");
        if (radius < 0.0f) throw new IllegalArgumentException("radius must be non-negative");
    }
}
