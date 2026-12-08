package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Stateless 2D geometric deformation transforms for Warp grids and ArtMesh vertex sets. */
final class McpGeometryTransforms {

    private static final double HALF = 0.5;
    private static final double ONE = 1.0;
    private static final double MIN_SPAN = 1e-6;
    private static final String UNITS_LOCAL = "local";
    private static final String UNITS_RELATIVE = "relative";
    private static final Set<String> ALLOWED_TRANSFORM_KEYS =
            Set.of("units", "translate", "scale", "rotateDeg", "shear", "taper", "bend", "pivotX", "pivotY");

    private McpGeometryTransforms() {}

    /** Applies translate, scale, rotate, shear, taper, and quadratic bend to a point list. */
    static List<Point2> apply(final List<Point2> basePoints, final Map<String, Object> spec) {
        if (basePoints.isEmpty()) {
            return List.of();
        }
        for (String key : spec.keySet()) {
            if (!ALLOWED_TRANSFORM_KEYS.contains(key)) {
                throw new IllegalArgumentException("Unknown transform field: " + key);
            }
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : basePoints) {
            if (p.x() < minX) minX = p.x();
            if (p.y() < minY) minY = p.y();
            if (p.x() > maxX) maxX = p.x();
            if (p.y() > maxY) maxY = p.y();
        }
        final double centerX = (minX + maxX) * HALF;
        final double centerY = (minY + maxY) * HALF;
        final double width = Math.max(MIN_SPAN, maxX - minX);
        final double height = Math.max(MIN_SPAN, maxY - minY);
        final double halfW = width * HALF;
        final double halfH = height * HALF;

        final boolean relative = parseRelativeUnits(spec);
        final double defaultPivotX = resolvePivot(spec, "pivotX", minX, width, centerX, relative);
        final double defaultPivotY = resolvePivot(spec, "pivotY", minY, height, centerY, relative);

        double dx = 0.0;
        double dy = 0.0;
        if (spec.get("translate") instanceof Map<?, ?> t) {
            dx = optionalDouble(t, "dx", 0.0) * (relative ? width : ONE);
            dy = optionalDouble(t, "dy", 0.0) * (relative ? height : ONE);
        }

        double sx = ONE;
        double sy = ONE;
        double scalePx = defaultPivotX;
        double scalePy = defaultPivotY;
        if (spec.get("scale") instanceof Map<?, ?> s) {
            sx = optionalDouble(s, "sx", ONE);
            sy = optionalDouble(s, "sy", ONE);
            scalePx = resolvePivot(s, "pivotX", minX, width, defaultPivotX, relative);
            scalePy = resolvePivot(s, "pivotY", minY, height, defaultPivotY, relative);
        }

        final double rotateRad = Math.toRadians(optionalDouble(spec, "rotateDeg", 0.0));
        final double cosR = Math.cos(rotateRad);
        final double sinR = Math.sin(rotateRad);

        double shearKx = 0.0;
        double shearKy = 0.0;
        double shearPx = defaultPivotX;
        double shearPy = defaultPivotY;
        if (spec.get("shear") instanceof Map<?, ?> sh) {
            shearKx = optionalDouble(sh, "kx", 0.0);
            shearKy = optionalDouble(sh, "ky", 0.0);
            shearPx = resolvePivot(sh, "pivotX", minX, width, defaultPivotX, relative);
            shearPy = resolvePivot(sh, "pivotY", minY, height, defaultPivotY, relative);
        }

        double taperTop = ONE;
        double taperBottom = ONE;
        double taperLeft = ONE;
        double taperRight = ONE;
        if (spec.get("taper") instanceof Map<?, ?> tp) {
            taperTop = optionalDouble(tp, "top", ONE);
            taperBottom = optionalDouble(tp, "bottom", ONE);
            taperLeft = optionalDouble(tp, "left", ONE);
            taperRight = optionalDouble(tp, "right", ONE);
        }

        double archY = 0.0;
        double bendX = 0.0;
        if (spec.get("bend") instanceof Map<?, ?> b) {
            archY = optionalDouble(b, "archY", 0.0) * (relative ? height : ONE);
            bendX = optionalDouble(b, "bendX", 0.0) * (relative ? width : ONE);
        }

        final List<Point2> out = new ArrayList<>(basePoints.size());
        for (Point2 p : basePoints) {
            double x = p.x();
            double y = p.y();

            // Normalized [-1, 1] coordinates within the base bounding box drive taper and bend.
            final double u = (x - centerX) / halfW;
            final double v = (y - centerY) / halfH;

            if (taperTop != ONE || taperBottom != ONE) {
                final double tV = (v + ONE) * HALF;
                final double factorX = taperBottom + (taperTop - taperBottom) * tV;
                x = centerX + (x - centerX) * factorX;
            }
            if (taperLeft != ONE || taperRight != ONE) {
                final double tU = (u + ONE) * HALF;
                final double factorY = taperLeft + (taperRight - taperLeft) * tU;
                y = centerY + (y - centerY) * factorY;
            }
            if (archY != 0.0) {
                y += archY * (ONE - u * u);
            }
            if (bendX != 0.0) {
                x += bendX * (ONE - v * v);
            }
            if (sx != ONE || sy != ONE) {
                x = scalePx + (x - scalePx) * sx;
                y = scalePy + (y - scalePy) * sy;
            }
            if (shearKx != 0.0 || shearKy != 0.0) {
                final double rx = x - shearPx;
                final double ry = y - shearPy;
                x = shearPx + rx + shearKx * ry;
                y = shearPy + ry + shearKy * rx;
            }
            if (rotateRad != 0.0) {
                final double rx = x - defaultPivotX;
                final double ry = y - defaultPivotY;
                x = defaultPivotX + rx * cosR - ry * sinR;
                y = defaultPivotY + rx * sinR + ry * cosR;
            }
            x += dx;
            y += dy;
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                throw new IllegalArgumentException("Transform produced non-finite coordinates");
            }
            out.add(new Point2((float) x, (float) y));
        }
        return List.copyOf(out);
    }

    /** Mirrors Warp grid points across {@code axisX} while reversing column order to keep positive winding. */
    static List<Point2> mirrorWarpX(final List<Point2> points, final int rows, final int columns, final double axisX) {
        final int colsPlus = columns + 1;
        final int rowsPlus = rows + 1;
        if (points.size() != rowsPlus * colsPlus) {
            throw new IllegalArgumentException("Warp grid size mismatch during horizontal mirror");
        }
        final List<Point2> out = new ArrayList<>(points.size());
        for (int r = 0; r < rowsPlus; r++) {
            for (int c = 0; c < colsPlus; c++) {
                final Point2 src = points.get(r * colsPlus + (colsPlus - 1 - c));
                out.add(new Point2((float) (2.0 * axisX - src.x()), src.y()));
            }
        }
        return List.copyOf(out);
    }

    /** Mirrors arbitrary mesh points horizontally across {@code axisX}. */
    static List<Point2> mirrorPointsX(final List<Point2> points, final double axisX) {
        final List<Point2> out = new ArrayList<>(points.size());
        for (Point2 p : points) {
            out.add(new Point2((float) (2.0 * axisX - p.x()), p.y()));
        }
        return List.copyOf(out);
    }

    /** Returns the horizontal midpoint of a point set's bounding box. */
    static double centerX(final List<Point2> points) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        for (Point2 p : points) {
            if (p.x() < minX) minX = p.x();
            if (p.x() > maxX) maxX = p.x();
        }
        return (minX + maxX) * HALF;
    }

    /** Returns the JSON schema object describing a {@code transform} specification. */
    static Map<String, Object> schema() {
        final Map<String, Object> num = Map.of("type", "number");
        return McpSchemas.object(
                McpSchemas.properties(
                        McpSchemas.entry("units", McpSchemas.enumSchema(List.of(UNITS_LOCAL, UNITS_RELATIVE))),
                        McpSchemas.entry(
                                "translate",
                                McpSchemas.object(
                                        McpSchemas.properties(McpSchemas.entry("dx", num), McpSchemas.entry("dy", num)),
                                        List.of())),
                        McpSchemas.entry(
                                "scale",
                                McpSchemas.object(
                                        McpSchemas.properties(
                                                McpSchemas.entry("sx", num),
                                                McpSchemas.entry("sy", num),
                                                McpSchemas.entry("pivotX", num),
                                                McpSchemas.entry("pivotY", num)),
                                        List.of())),
                        McpSchemas.entry("rotateDeg", num),
                        McpSchemas.entry(
                                "shear",
                                McpSchemas.object(
                                        McpSchemas.properties(
                                                McpSchemas.entry("kx", num),
                                                McpSchemas.entry("ky", num),
                                                McpSchemas.entry("pivotX", num),
                                                McpSchemas.entry("pivotY", num)),
                                        List.of())),
                        McpSchemas.entry(
                                "taper",
                                McpSchemas.object(
                                        McpSchemas.properties(
                                                McpSchemas.entry("top", num),
                                                McpSchemas.entry("bottom", num),
                                                McpSchemas.entry("left", num),
                                                McpSchemas.entry("right", num)),
                                        List.of())),
                        McpSchemas.entry(
                                "bend",
                                McpSchemas.object(
                                        McpSchemas.properties(
                                                McpSchemas.entry("archY", num), McpSchemas.entry("bendX", num)),
                                        List.of())),
                        McpSchemas.entry("pivotX", num),
                        McpSchemas.entry("pivotY", num)),
                List.of());
    }

    private static boolean parseRelativeUnits(final Map<String, Object> spec) {
        final Object raw = spec.get("units");
        if (raw == null) return false;
        if (UNITS_LOCAL.equals(raw)) return false;
        if (UNITS_RELATIVE.equals(raw)) return true;
        throw new IllegalArgumentException("transform.units must be 'local' or 'relative'");
    }

    private static double resolvePivot(
            final Map<?, ?> map,
            final String key,
            final double min,
            final double span,
            final double fallback,
            final boolean relative) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return fallback;
        }
        final double raw = optionalDouble(map, key, fallback);
        return relative ? min + raw * span : raw;
    }

    private static double optionalDouble(final Map<?, ?> map, final String key, final double fallback) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return fallback;
        }
        if (!(map.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return n.doubleValue();
    }
}
