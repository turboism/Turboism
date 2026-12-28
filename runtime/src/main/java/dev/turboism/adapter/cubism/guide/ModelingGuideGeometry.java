package dev.turboism.adapter.cubism.guide;

import dev.turboism.sdk.cubism.guide.GuideOrientation;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import java.util.List;

/** Pure geometry for free-angle native modeling guides. */
public final class ModelingGuideGeometry {

    private static final float CENTER_DIVISOR = 2.0f;
    private static final float ZERO_LENGTH_SQUARED = 1.0e-12f;

    private ModelingGuideGeometry() {}

    /**
     * Returns the native guide angle when no runtime override exists.
     *
     * @param orientation native guide orientation
     * @return the base direction in degrees
     */
    public static float defaultAngleDegrees(final GuideOrientation orientation) {
        return orientation.baseAngleDegrees();
    }

    /**
     * Builds the infinite document-space line for one guide.
     *
     * @param orientation native guide orientation
     * @param position native guide position in document coordinates
     * @param angleDegrees absolute direction angle in degrees
     * @param canvasWidth model canvas width in document units
     * @param canvasHeight model canvas height in document units
     * @return the rotated line
     */
    public static Line line(
            final GuideOrientation orientation,
            final float position,
            final float angleDegrees,
            final float canvasWidth,
            final float canvasHeight) {
        final float anchorX = orientation == GuideOrientation.HORIZONTAL ? canvasWidth / CENTER_DIVISOR : position;
        final float anchorY = orientation == GuideOrientation.VERTICAL ? canvasHeight / CENTER_DIVISOR : position;
        return new Line(new Point(anchorX, anchorY), direction(angleDegrees));
    }

    /**
     * Returns the unit direction vector of one absolute line angle.
     *
     * @param angleDegrees absolute line angle in degrees
     * @return the unit direction vector
     */
    public static Point direction(final float angleDegrees) {
        final double radians = Math.toRadians(ModelingGuide.normalizeAngleDegrees(angleDegrees));
        return new Point((float) Math.cos(radians), (float) Math.sin(radians));
    }

    /**
     * Covers every corner of the visible document rectangle with the line segment.
     *
     * @param line the infinite guide line
     * @param firstCorner one viewport corner in document coordinates
     * @param oppositeCorner the opposite viewport corner in document coordinates
     * @return the covering segment
     */
    public static Segment covering(final Line line, final Point firstCorner, final Point oppositeCorner) {
        final float radius = (float) Math.hypot(
                Math.max(
                        Math.abs(firstCorner.x() - line.anchor().x()),
                        Math.abs(oppositeCorner.x() - line.anchor().x())),
                Math.max(
                        Math.abs(firstCorner.y() - line.anchor().y()),
                        Math.abs(oppositeCorner.y() - line.anchor().y())));
        return new Segment(
                new Point(
                        line.anchor().x() - line.direction().x() * radius,
                        line.anchor().y() - line.direction().y() * radius),
                new Point(
                        line.anchor().x() + line.direction().x() * radius,
                        line.anchor().y() + line.direction().y() * radius));
    }

    /**
     * Projects a point onto the guide line along the line normal.
     *
     * @param line the infinite guide line
     * @param x the point X coordinate
     * @param y the point Y coordinate
     * @return the closest point on the line
     */
    public static Point project(final Line line, final float x, final float y) {
        final float distance = signedDistance(line, x, y);
        return new Point(
                x - distance * -line.direction().y(),
                y - distance * line.direction().x());
    }

    /**
     * Returns the perpendicular distance from a point to the guide line.
     *
     * @param line the infinite guide line
     * @param x the point X coordinate
     * @param y the point Y coordinate
     * @return the unsigned distance
     */
    public static float distance(final Line line, final float x, final float y) {
        return Math.abs(signedDistance(line, x, y));
    }

    /**
     * Projects a drag delta onto the guide direction closest to it.
     *
     * @param dx requested horizontal delta
     * @param dy requested vertical delta
     * @param directions unit guide directions
     * @return the constrained delta; the input delta when no direction exists
     */
    public static Point constrainDelta(final float dx, final float dy, final List<Point> directions) {
        if (directions == null || directions.isEmpty()) {
            return new Point(dx, dy);
        }
        Point best = null;
        float bestMagnitude = -1.0f;
        for (final Point direction : directions) {
            if (direction == null) {
                continue;
            }
            final float length = direction.x() * direction.x() + direction.y() * direction.y();
            if (length <= ZERO_LENGTH_SQUARED) {
                continue;
            }
            final float magnitude = Math.abs(dx * direction.x() + dy * direction.y()) / (float) Math.sqrt(length);
            if (magnitude > bestMagnitude) {
                best = direction;
                bestMagnitude = magnitude;
            }
        }
        if (best == null) {
            return new Point(dx, dy);
        }
        final float length = best.x() * best.x() + best.y() * best.y();
        final float scalar = (dx * best.x() + dy * best.y()) / length;
        return new Point(best.x() * scalar, best.y() * scalar);
    }

    private static float signedDistance(final Line line, final float x, final float y) {
        final float deltaX = x - line.anchor().x();
        final float deltaY = y - line.anchor().y();
        return deltaX * -line.direction().y() + deltaY * line.direction().x();
    }

    /**
     * A 2D document coordinate or direction.
     *
     * @param x the x-coordinate
     * @param y the y-coordinate
     */
    public record Point(float x, float y) {}

    /**
     * An infinite guide line in document coordinates.
     *
     * @param anchor the anchor
     * @param direction the direction
     */
    public record Line(Point anchor, Point direction) {}

    /**
     * A finite line segment covering the visible viewport.
     *
     * @param start the start
     * @param end the end
     */
    public record Segment(Point start, Point end) {}
}
