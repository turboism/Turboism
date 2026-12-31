package dev.turboism.plugin.mcp.geometry.pick;

/**
 * Pure 2D triangle hit-testing, closest-point projection, and rectangle-intersection math
 * collaborators for MCP mesh picking.
 */
public final class McpTrianglePickGeometry {

    private static final double MIN_AREA_EPSILON = 1.0e-7;

    private McpTrianglePickGeometry() {}

    /** Reusable scratch buffer for closest-point-on-triangle queries. */
    public static final class ClosestTriangleScratch {
        double x;
        double y;
        double w0;
        double w1;
        double w2;
        double distance;

        /** Creates a new reusable scratch buffer. */
        public ClosestTriangleScratch() {}

        /**
         * Returns the closest point X coordinate.
         *
         * @return the closest point X coordinate
         */
        public double x() {
            return x;
        }

        /**
         * Returns the closest point Y coordinate.
         *
         * @return the closest point Y coordinate
         */
        public double y() {
            return y;
        }

        /**
         * Returns the first barycentric weight.
         *
         * @return the first barycentric weight
         */
        public double w0() {
            return w0;
        }

        /**
         * Returns the second barycentric weight.
         *
         * @return the second barycentric weight
         */
        public double w1() {
            return w1;
        }

        /**
         * Returns the third barycentric weight.
         *
         * @return the third barycentric weight
         */
        public double w2() {
            return w2;
        }

        /**
         * Returns the Euclidean distance to the closest point.
         *
         * @return the distance
         */
        public double distance() {
            return distance;
        }
    }

    /** Reusable scratch buffer for triangle-vs-rectangle intersection hits. */
    public static final class RectTriHitScratch {
        double x;
        double y;
        double w0;
        double w1;
        double w2;

        /** Creates a new reusable scratch buffer. */
        public RectTriHitScratch() {}

        /**
         * Returns the sample point X coordinate.
         *
         * @return the sample point X coordinate
         */
        public double x() {
            return x;
        }

        /**
         * Returns the sample point Y coordinate.
         *
         * @return the sample point Y coordinate
         */
        public double y() {
            return y;
        }

        /**
         * Returns the first barycentric weight.
         *
         * @return the first barycentric weight
         */
        public double w0() {
            return w0;
        }

        /**
         * Returns the second barycentric weight.
         *
         * @return the second barycentric weight
         */
        public double w1() {
            return w1;
        }

        /**
         * Returns the third barycentric weight.
         *
         * @return the third barycentric weight
         */
        public double w2() {
            return w2;
        }
    }

    /**
     * Projects a query point onto the closest point along a triangle's edges if within the
     * requested distance bounds.
     *
     * @param px query point X
     * @param py query point Y
     * @param ax triangle vertex A X
     * @param ay triangle vertex A Y
     * @param bx triangle vertex B X
     * @param by triangle vertex B Y
     * @param cx triangle vertex C X
     * @param cy triangle vertex C Y
     * @param maxDist current best search distance limit
     * @param radiusModel configured pick radius in model units
     * @param out scratch buffer populated when a point within bounds is found
     * @return {@code true} if the closest point lies within both {@code radiusModel} and
     *     {@code maxDist}
     */
    public static boolean findClosestPointOnTriangleWithin(
            final double px,
            final double py,
            final double ax,
            final double ay,
            final double bx,
            final double by,
            final double cx,
            final double cy,
            final double maxDist,
            final double radiusModel,
            final ClosestTriangleScratch out) {
        final double abx = bx - ax;
        final double aby = by - ay;
        final double abLenSq = abx * abx + aby * aby;
        final double t0 = abLenSq <= MIN_AREA_EPSILON ? 0.0 : clamp01(((px - ax) * abx + (py - ay) * aby) / abLenSq);
        double bestX = ax + t0 * abx;
        double bestY = ay + t0 * aby;
        final double dx0 = px - bestX;
        final double dy0 = py - bestY;
        double bestDistSq = dx0 * dx0 + dy0 * dy0;
        double bestT = t0;
        int bestEdge = 0;

        final double bcx = cx - bx;
        final double bcy = cy - by;
        final double bcLenSq = bcx * bcx + bcy * bcy;
        final double t1 = bcLenSq <= MIN_AREA_EPSILON ? 0.0 : clamp01(((px - bx) * bcx + (py - by) * bcy) / bcLenSq);
        final double x1 = bx + t1 * bcx;
        final double y1 = by + t1 * bcy;
        final double dx1 = px - x1;
        final double dy1 = py - y1;
        final double distSq1 = dx1 * dx1 + dy1 * dy1;
        if (distSq1 < bestDistSq) {
            bestX = x1;
            bestY = y1;
            bestDistSq = distSq1;
            bestT = t1;
            bestEdge = 1;
        }

        final double cax = ax - cx;
        final double cay = ay - cy;
        final double caLenSq = cax * cax + cay * cay;
        final double t2 = caLenSq <= MIN_AREA_EPSILON ? 0.0 : clamp01(((px - cx) * cax + (py - cy) * cay) / caLenSq);
        final double x2 = cx + t2 * cax;
        final double y2 = cy + t2 * cay;
        final double dx2 = px - x2;
        final double dy2 = py - y2;
        final double distSq2 = dx2 * dx2 + dy2 * dy2;
        if (distSq2 < bestDistSq) {
            bestX = x2;
            bestY = y2;
            bestDistSq = distSq2;
            bestT = t2;
            bestEdge = 2;
        }

        final double maxDistSq = Math.nextUp(maxDist * maxDist);
        if (!(bestDistSq <= maxDistSq)) {
            return false;
        }
        final double dist = Math.sqrt(bestDistSq);
        if (!(dist <= radiusModel && dist <= maxDist)) {
            return false;
        }
        out.x = bestX;
        out.y = bestY;
        out.distance = dist;
        if (bestEdge == 0) {
            out.w0 = 1.0 - bestT;
            out.w1 = bestT;
            out.w2 = 0.0;
        } else if (bestEdge == 1) {
            out.w0 = 0.0;
            out.w1 = 1.0 - bestT;
            out.w2 = bestT;
        } else {
            out.w0 = bestT;
            out.w1 = 0.0;
            out.w2 = 1.0 - bestT;
        }
        return true;
    }

    /**
     * Tests whether a triangle intersects an axis-aligned rectangle, optionally populating a
     * representative sample point and clamped barycentric coordinates.
     *
     * @param x0 triangle vertex 0 X
     * @param y0 triangle vertex 0 Y
     * @param x1 triangle vertex 1 X
     * @param y1 triangle vertex 1 Y
     * @param x2 triangle vertex 2 X
     * @param y2 triangle vertex 2 Y
     * @param area signed double-area of the triangle
     * @param rMinX rectangle min X
     * @param rMinY rectangle min Y
     * @param rMaxX rectangle max X
     * @param rMaxY rectangle max Y
     * @param out optional scratch buffer; pass {@code null} for boolean-only fast path
     * @return {@code true} if the triangle intersects the rectangle
     */
    public static boolean intersectTriangleWithRect(
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double area,
            final double rMinX,
            final double rMinY,
            final double rMaxX,
            final double rMaxY,
            final RectTriHitScratch out) {
        if (out == null) {
            // Boolean-only fast path (used when Level-1 opacity pruning only needs
            // intersectingTriangles): test cheap vertex containment before edge functions.
            if ((x0 >= rMinX && x0 <= rMaxX && y0 >= rMinY && y0 <= rMaxY)
                    || (x1 >= rMinX && x1 <= rMaxX && y1 >= rMinY && y1 <= rMaxY)
                    || (x2 >= rMinX && x2 <= rMaxX && y2 >= rMinY && y2 <= rMaxY)) {
                return true;
            }
            final double invArea = 1.0 / area;
            final double cx = 0.5 * (rMinX + rMaxX);
            final double cy = 0.5 * (rMinY + rMaxY);
            if (pointInTriangle(cx, cy, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMinX, rMinY, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMaxX, rMinY, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMaxX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, null)
                    || pointInTriangle(rMinX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, null)) {
                return true;
            }
            return clipSegmentToRect(x0, y0, x1, y1, rMinX, rMinY, rMaxX, rMaxY, null)
                    || clipSegmentToRect(x1, y1, x2, y2, rMinX, rMinY, rMaxX, rMaxY, null)
                    || clipSegmentToRect(x2, y2, x0, y0, rMinX, rMinY, rMaxX, rMaxY, null);
        }
        final double invArea = 1.0 / area;

        // 1. Prefer the rectangle center if it lies inside the triangle.
        final double cx = 0.5 * (rMinX + rMaxX);
        final double cy = 0.5 * (rMinY + rMaxY);
        if (pointInTriangle(cx, cy, x0, y0, x1, y1, x2, y2, invArea, out)) {
            return true;
        }

        // 2. Check if any rectangle corner lies inside the triangle.
        if (pointInTriangle(rMinX, rMinY, x0, y0, x1, y1, x2, y2, invArea, out)
                || pointInTriangle(rMaxX, rMinY, x0, y0, x1, y1, x2, y2, invArea, out)
                || pointInTriangle(rMaxX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, out)
                || pointInTriangle(rMinX, rMaxY, x0, y0, x1, y1, x2, y2, invArea, out)) {
            return true;
        }

        // 3. Check if any triangle vertex lies inside the rectangle.
        if (x0 >= rMinX && x0 <= rMaxX && y0 >= rMinY && y0 <= rMaxY) {
            out.x = x0;
            out.y = y0;
            out.w0 = 1.0;
            out.w1 = 0.0;
            out.w2 = 0.0;
            return true;
        }
        if (x1 >= rMinX && x1 <= rMaxX && y1 >= rMinY && y1 <= rMaxY) {
            out.x = x1;
            out.y = y1;
            out.w0 = 0.0;
            out.w1 = 1.0;
            out.w2 = 0.0;
            return true;
        }
        if (x2 >= rMinX && x2 <= rMaxX && y2 >= rMinY && y2 <= rMaxY) {
            out.x = x2;
            out.y = y2;
            out.w0 = 0.0;
            out.w1 = 0.0;
            out.w2 = 1.0;
            return true;
        }

        // 4. Clip each triangle edge against the rectangle using Liang-Barsky.
        if (clipSegmentToRect(x0, y0, x1, y1, rMinX, rMinY, rMaxX, rMaxY, out)
                || clipSegmentToRect(x1, y1, x2, y2, rMinX, rMinY, rMaxX, rMaxY, out)
                || clipSegmentToRect(x2, y2, x0, y0, rMinX, rMinY, rMaxX, rMaxY, out)) {
            computeClampedBarycentric(out.x, out.y, x0, y0, x1, y1, x2, y2, invArea, out);
            return true;
        }
        return false;
    }

    private static boolean pointInTriangle(
            final double px,
            final double py,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double invArea,
            final RectTriHitScratch out) {
        final double w0 = edgeFunction(x1, y1, x2, y2, px, py) * invArea;
        final double w1 = edgeFunction(x2, y2, x0, y0, px, py) * invArea;
        final double w2 = 1.0 - w0 - w1;
        if (w0 >= -MIN_AREA_EPSILON && w1 >= -MIN_AREA_EPSILON && w2 >= -MIN_AREA_EPSILON) {
            if (out != null) {
                out.x = px;
                out.y = py;
                out.w0 = clamp01(w0);
                out.w1 = clamp01(w1);
                out.w2 = clamp01(1.0 - out.w0 - out.w1);
            }
            return true;
        }
        return false;
    }

    private static void computeClampedBarycentric(
            final double px,
            final double py,
            final double x0,
            final double y0,
            final double x1,
            final double y1,
            final double x2,
            final double y2,
            final double invArea,
            final RectTriHitScratch out) {
        final double w0 = clamp01(edgeFunction(x1, y1, x2, y2, px, py) * invArea);
        final double w1 = clamp01(edgeFunction(x2, y2, x0, y0, px, py) * invArea);
        final double w2 = clamp01(1.0 - w0 - w1);
        final double sum = w0 + w1 + w2;
        if (sum > MIN_AREA_EPSILON) {
            out.w0 = w0 / sum;
            out.w1 = w1 / sum;
            out.w2 = w2 / sum;
        } else {
            out.w0 = 1.0;
            out.w1 = 0.0;
            out.w2 = 0.0;
        }
    }

    private static boolean clipSegmentToRect(
            final double ax,
            final double ay,
            final double bx,
            final double by,
            final double rMinX,
            final double rMinY,
            final double rMaxX,
            final double rMaxY,
            final RectTriHitScratch out) {
        final double dx = bx - ax;
        final double dy = by - ay;
        double t0 = 0.0;
        double t1 = 1.0;

        if (Math.abs(dx) < 1.0e-12) {
            if (ax - rMinX < 0.0 || rMaxX - ax < 0.0) {
                return false;
            }
        } else {
            final double tLeft = (ax - rMinX) / (-dx);
            final double tRight = (rMaxX - ax) / dx;
            if (dx > 0.0) {
                if (tLeft > t0) {
                    t0 = tLeft;
                }
                if (tRight < t1) {
                    t1 = tRight;
                }
            } else {
                if (tRight > t0) {
                    t0 = tRight;
                }
                if (tLeft < t1) {
                    t1 = tLeft;
                }
            }
            if (t0 > t1) {
                return false;
            }
        }

        if (Math.abs(dy) < 1.0e-12) {
            if (ay - rMinY < 0.0 || rMaxY - ay < 0.0) {
                return false;
            }
        } else {
            final double tBottom = (ay - rMinY) / (-dy);
            final double tTop = (rMaxY - ay) / dy;
            if (dy > 0.0) {
                if (tBottom > t0) {
                    t0 = tBottom;
                }
                if (tTop < t1) {
                    t1 = tTop;
                }
            } else {
                if (tTop > t0) {
                    t0 = tTop;
                }
                if (tBottom < t1) {
                    t1 = tBottom;
                }
            }
            if (t0 > t1) {
                return false;
            }
        }

        if (out != null) {
            final double mid = 0.5 * (t0 + t1);
            out.x = ax + mid * dx;
            out.y = ay + mid * dy;
        }
        return true;
    }

    private static double edgeFunction(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    private static double clamp01(final double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
