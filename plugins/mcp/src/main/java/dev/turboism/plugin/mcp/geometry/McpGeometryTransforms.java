package dev.turboism.plugin.mcp.geometry;

import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Stateless 2D geometric deformation transforms for Warp grids and ArtMesh vertex sets. */
public final class McpGeometryTransforms {

    private static final double HALF = 0.5;
    private static final double ONE = 1.0;
    private static final double MIN_SPAN = 1e-6;
    private static final double MAX_PERSPECTIVE = 0.75;
    private static final double MIN_TAPER_SCALE = 0.05;
    private static final double MAX_TAPER_SCALE = 4.0;
    private static final double MIN_SCULPT_COORD = -0.5;
    private static final double MAX_SCULPT_COORD = 1.5;
    private static final double MAX_SCULPT_RADIUS = 4.0;
    private static final int MAX_SCULPT_BRUSHES = 32;
    private static final double MAX_WAVE_AMPLITUDE = 0.6;
    private static final double MAX_WAVE_FLARE = 0.4;
    private static final int MIN_WAVE_STAGE = 1;
    private static final int MAX_WAVE_STAGE = 3;
    private static final double WAVE_ARC_LIFT_RATIO = 0.16;
    private static final double WAVE_TIP_START = 0.35;
    private static final double WAVE_STAGE1_X_EXP = 1.6;
    private static final double WAVE_STAGE1_Y_EXP = 1.4;
    private static final double WAVE_STAGE2_PHASE_EXP = 1.15;
    private static final double SQUASH_X_COUPLING = 0.5;
    private static final String WAVE_AXIS_X = "x";
    private static final String WAVE_AXIS_Y = "y";
    private static final String WAVE_AXIS_SQUASH = "squash";
    private static final String WAVE_ANCHOR_TOP = "top";
    private static final String WAVE_ANCHOR_BOTTOM = "bottom";
    private static final String WAVE_ANCHOR_CENTER = "center";
    private static final String UNITS_LOCAL = "local";
    private static final String UNITS_RELATIVE = "relative";
    private static final Set<String> ALLOWED_TRANSFORM_KEYS = Set.of(
            "units",
            "perspective",
            "translate",
            "scale",
            "rotateDeg",
            "shear",
            "taper",
            "bend",
            "sculpt",
            "wave",
            "pivotX",
            "pivotY");

    private record SculptBrush(double u, double v, double radiusX, double radiusY, double dx, double dy) {}

    private record WaveSpec(String axis, String anchor, int stage, double amplitude, double flare) {}

    private McpGeometryTransforms() {}

    /**
     * Applies perspective, taper, bend, sculpt brushes, scale, shear, rotate, and translate.
     *
     * @param basePoints the base points
     * @param spec the spec
     * @return the result
     */
    public static List<Point2> apply(final List<Point2> basePoints, final Map<String, Object> spec) {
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

        double perspX = 0.0;
        double perspY = 0.0;
        if (spec.get("perspective") instanceof Map<?, ?> ps) {
            perspX = boundedDouble(ps, "x", 0.0, -MAX_PERSPECTIVE, MAX_PERSPECTIVE, "perspective.x");
            perspY = boundedDouble(ps, "y", 0.0, -MAX_PERSPECTIVE, MAX_PERSPECTIVE, "perspective.y");
        }

        double dx = 0.0;
        double dy = 0.0;
        if (spec.get("translate") instanceof Map<?, ?> t) {
            dx = aliasedDouble(t, "dx", "x", 0.0, "translate") * (relative ? width : ONE);
            dy = aliasedDouble(t, "dy", "y", 0.0, "translate") * (relative ? height : ONE);
        }

        double sx = ONE;
        double sy = ONE;
        double scalePx = defaultPivotX;
        double scalePy = defaultPivotY;
        if (spec.get("scale") instanceof Map<?, ?> s) {
            sx = aliasedDouble(s, "sx", "x", ONE, "scale");
            sy = aliasedDouble(s, "sy", "y", ONE, "scale");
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
            taperTop = parseTaperScale(tp, "top");
            taperBottom = parseTaperScale(tp, "bottom");
            taperLeft = parseTaperScale(tp, "left");
            taperRight = parseTaperScale(tp, "right");
        }

        double archY = 0.0;
        double bendX = 0.0;
        if (spec.get("bend") instanceof Map<?, ?> b) {
            archY = optionalDouble(b, "archY", 0.0) * (relative ? height : ONE);
            bendX = optionalDouble(b, "bendX", 0.0) * (relative ? width : ONE);
        }

        final List<SculptBrush> brushes = parseSculptBrushes(spec.get("sculpt"), width, height, relative);
        final WaveSpec wave = parseWaveSpec(spec.get("wave"));

        final List<Point2> out = new ArrayList<>(basePoints.size());
        for (Point2 p : basePoints) {
            double x = p.x();
            double y = p.y();

            // Base normalized [-1, 1] and [0, 1] coordinates prevent cross-axis feedback loops.
            final double u = (x - centerX) / halfW;
            final double v = (y - centerY) / halfH;
            final double u01 = (x - minX) / width;
            final double v01 = (y - minY) / height;

            if (perspX != 0.0) {
                x += (perspX * HALF * (ONE - u * u)) * halfW;
            }
            if (perspY != 0.0) {
                y += (perspY * HALF * (ONE - v * v)) * halfH;
            }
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
            for (SculptBrush brush : brushes) {
                final double du = (u01 - brush.u()) / brush.radiusX();
                final double dv = (v01 - brush.v()) / brush.radiusY();
                final double dist = Math.hypot(du, dv);
                if (dist < ONE) {
                    final double weight = HALF * (ONE + Math.cos(Math.PI * dist));
                    x += brush.dx() * weight;
                    y += brush.dy() * weight;
                }
            }
            if (wave != null) {
                final double[] waved = applyWave(x, y, u01, v01, minY, maxY, centerX, centerY, width, height, wave);
                x = waved[0];
                y = waved[1];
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

    /**
     * Mirrors Warp grid points across {@code axisX} while reversing column order to keep positive winding.
     *
     * @param points the points
     * @param rows the rows
     * @param columns the columns
     * @param axisX the axis x
     * @return the result
     */
    public static List<Point2> mirrorWarpX(
            final List<Point2> points, final int rows, final int columns, final double axisX) {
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

    /**
     * Mirrors arbitrary mesh points horizontally across {@code axisX}.
     *
     * @param points the points
     * @param axisX the axis x
     * @return the result
     */
    public static List<Point2> mirrorPointsX(final List<Point2> points, final double axisX) {
        final List<Point2> out = new ArrayList<>(points.size());
        for (Point2 p : points) {
            out.add(new Point2((float) (2.0 * axisX - p.x()), p.y()));
        }
        return List.copyOf(out);
    }

    /**
     * Returns the horizontal midpoint of a point set's bounding box.
     *
     * @param points the points
     * @return the result
     */
    public static double centerX(final List<Point2> points) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        for (Point2 p : points) {
            if (p.x() < minX) minX = p.x();
            if (p.x() > maxX) maxX = p.x();
        }
        return (minX + maxX) * HALF;
    }

    /**
     * Returns the JSON schema object describing a {@code transform} specification.
     *
     * @return the result
     */
    public static Map<String, Object> schema() {
        final Map<String, Object> num = Map.of("type", "number");
        final Map<String, Object> perspNum =
                Map.of("type", "number", "minimum", -MAX_PERSPECTIVE, "maximum", MAX_PERSPECTIVE);
        final Map<String, Object> taperNum =
                Map.of("type", "number", "minimum", MIN_TAPER_SCALE, "maximum", MAX_TAPER_SCALE);
        final Map<String, Object> sculptCoord =
                Map.of("type", "number", "minimum", MIN_SCULPT_COORD, "maximum", MAX_SCULPT_COORD);
        final Map<String, Object> sculptRadius =
                Map.of("type", "number", "exclusiveMinimum", 0, "maximum", MAX_SCULPT_RADIUS);

        final Map<String, Object> perspectiveObj = withDescription(
                McpSchemas.object(
                        McpSchemas.properties(McpSchemas.entry("x", perspNum), McpSchemas.entry("y", perspNum)),
                        List.of()),
                "Fold-free 2.5D perspective foreshortening in [-0.75, 0.75]. Positive x shifts midline +X and compresses +X far half while widening -X near half (use +0.25..+0.45 for AngleX=+30). Negative y shifts midline -Y (up in Y-down) and compresses top forehead while expanding lower jaw (use -0.20..-0.35 for AngleY=+30).");
        final Map<String, Object> taperObj = withDescription(
                McpSchemas.object(
                        McpSchemas.properties(
                                McpSchemas.entry("top", taperNum),
                                McpSchemas.entry("bottom", taperNum),
                                McpSchemas.entry("left", taperNum),
                                McpSchemas.entry("right", taperNum)),
                        List.of()),
                "Positive scale multipliers centered at 1.0 (never deltas around 0; 1.0 = unchanged, 0.85 = shrink 15%, 1.15 = expand 15%). top/bottom scale X width; left/right scale Y height.");
        final Map<String, Object> sculptItem = withDescription(
                McpSchemas.object(
                        McpSchemas.properties(
                                McpSchemas.entry("u", sculptCoord),
                                McpSchemas.entry("v", sculptCoord),
                                McpSchemas.entry("radius", sculptRadius),
                                McpSchemas.entry("radiusX", sculptRadius),
                                McpSchemas.entry("radiusY", sculptRadius),
                                McpSchemas.entry("dx", num),
                                McpSchemas.entry("dy", num)),
                        List.of("u", "v")),
                "Smooth raised-cosine local brush in normalized [0..1] bbox coordinates (u: 0=left..1=right; v: 0=top..1=bottom). Weight is 1 at (u,v) and 0 outside radius. Use for cheek S-curves, U/V chin shaping, pinned-bottom neck tracking (v=0, radiusY=0.95 keeps bottom row v=1 locked), and pinned-top back hair.");
        final Map<String, Object> sculptArray = new LinkedHashMap<>();
        sculptArray.put("type", "array");
        sculptArray.put("maxItems", MAX_SCULPT_BRUSHES);
        sculptArray.put("items", sculptItem);
        sculptArray.put(
                "description",
                "Up to 32 smooth local sculpt brushes (dx/dy scale by target bbox width/height when units='relative').");

        final Map<String, Object> unitsSchema =
                new LinkedHashMap<>(McpSchemas.enumSchema(List.of(UNITS_LOCAL, UNITS_RELATIVE)));
        unitsSchema.put(
                "description",
                "'relative' scales translate/bend/sculpt dx/dy by target bbox width/height and interprets pivotX/Y in [0..1]; 'local' uses raw stored coordinates.");

        final Map<String, Object> waveObj = withDescription(
                McpSchemas.object(
                        McpSchemas.properties(
                                McpSchemas.entry(
                                        "axis",
                                        McpSchemas.enumSchema(List.of(WAVE_AXIS_X, WAVE_AXIS_Y, WAVE_AXIS_SQUASH))),
                                McpSchemas.entry(
                                        "anchor",
                                        McpSchemas.enumSchema(
                                                List.of(WAVE_ANCHOR_TOP, WAVE_ANCHOR_BOTTOM, WAVE_ANCHOR_CENTER))),
                                McpSchemas.entry(
                                        "stage",
                                        Map.of(
                                                "type",
                                                "integer",
                                                "minimum",
                                                MIN_WAVE_STAGE,
                                                "maximum",
                                                MAX_WAVE_STAGE)),
                                McpSchemas.entry(
                                        "amplitude",
                                        Map.of(
                                                "type",
                                                "number",
                                                "minimum",
                                                -MAX_WAVE_AMPLITUDE,
                                                "maximum",
                                                MAX_WAVE_AMPLITUDE)),
                                McpSchemas.entry(
                                        "flare",
                                        Map.of(
                                                "type",
                                                "number",
                                                "minimum",
                                                -MAX_WAVE_FLARE,
                                                "maximum",
                                                MAX_WAVE_FLARE))),
                        List.of("amplitude")),
                "Multi-stage pendulum wave deformation for BlendShape physics targets (hair, ribbons, skirts, chest, jelly eyes). Scales by target bbox width/height automatically. axis='x' creates root-pinned sway (stage 1=primary swing, 2=S-wave lag, 3=tip whip); axis='y' creates vertical float/bounce with optional horizontal flare; axis='squash' creates volume-preserving squash-and-stretch.");

        return McpSchemas.object(
                McpSchemas.properties(
                        McpSchemas.entry("units", Map.copyOf(unitsSchema)),
                        McpSchemas.entry("perspective", perspectiveObj),
                        McpSchemas.entry(
                                "translate",
                                McpSchemas.object(
                                        McpSchemas.properties(
                                                McpSchemas.entry("dx", num),
                                                McpSchemas.entry("dy", num),
                                                McpSchemas.entry("x", num),
                                                McpSchemas.entry("y", num)),
                                        List.of())),
                        McpSchemas.entry(
                                "scale",
                                McpSchemas.object(
                                        McpSchemas.properties(
                                                McpSchemas.entry("sx", num),
                                                McpSchemas.entry("sy", num),
                                                McpSchemas.entry("x", num),
                                                McpSchemas.entry("y", num),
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
                        McpSchemas.entry("taper", taperObj),
                        McpSchemas.entry(
                                "bend",
                                McpSchemas.object(
                                        McpSchemas.properties(
                                                McpSchemas.entry("archY", num), McpSchemas.entry("bendX", num)),
                                        List.of())),
                        McpSchemas.entry("sculpt", Map.copyOf(sculptArray)),
                        McpSchemas.entry("wave", waveObj),
                        McpSchemas.entry("pivotX", num),
                        McpSchemas.entry("pivotY", num)),
                List.of());
    }

    private static Map<String, Object> withDescription(final Map<String, Object> base, final String description) {
        final Map<String, Object> copy = new LinkedHashMap<>(base);
        copy.put("description", description);
        return Map.copyOf(copy);
    }

    private static double parseTaperScale(final Map<?, ?> map, final String key) {
        final double val = optionalDouble(map, key, ONE);
        if (val < MIN_TAPER_SCALE || val > MAX_TAPER_SCALE) {
            throw new IllegalArgumentException(
                    "taper." + key + " is a positive scale multiplier centered at 1.0 (range [" + MIN_TAPER_SCALE + ", "
                            + MAX_TAPER_SCALE + "], e.g. 0.85 shrinks 15%); got " + val);
        }
        return val;
    }

    private static List<SculptBrush> parseSculptBrushes(
            final Object raw, final double width, final double height, final boolean relative) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("transform.sculpt must be an array");
        }
        if (list.size() > MAX_SCULPT_BRUSHES) {
            throw new IllegalArgumentException("transform.sculpt exceeds max brushes (" + MAX_SCULPT_BRUSHES + ")");
        }
        final List<SculptBrush> brushes = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            if (!(list.get(i) instanceof Map<?, ?> item)) {
                throw new IllegalArgumentException("transform.sculpt[" + i + "] must be an object");
            }
            final double u = boundedDouble(item, "u", Double.NaN, MIN_SCULPT_COORD, MAX_SCULPT_COORD, "sculpt.u");
            final double v = boundedDouble(item, "v", Double.NaN, MIN_SCULPT_COORD, MAX_SCULPT_COORD, "sculpt.v");
            final double sharedR = optionalDouble(item, "radius", Double.NaN);
            final double rx = optionalDouble(item, "radiusX", sharedR);
            final double ry = optionalDouble(item, "radiusY", sharedR);
            if (!Double.isFinite(rx) || rx <= 0.0 || rx > MAX_SCULPT_RADIUS) {
                throw new IllegalArgumentException(
                        "sculpt[" + i + "] requires positive radius or radiusX <= " + MAX_SCULPT_RADIUS);
            }
            if (!Double.isFinite(ry) || ry <= 0.0 || ry > MAX_SCULPT_RADIUS) {
                throw new IllegalArgumentException(
                        "sculpt[" + i + "] requires positive radius or radiusY <= " + MAX_SCULPT_RADIUS);
            }
            final double bdx = optionalDouble(item, "dx", 0.0) * (relative ? width : ONE);
            final double bdy = optionalDouble(item, "dy", 0.0) * (relative ? height : ONE);
            brushes.add(new SculptBrush(u, v, rx, ry, bdx, bdy));
        }
        return brushes;
    }

    private static WaveSpec parseWaveSpec(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("transform.wave must be an object");
        }
        final String axis = map.get("axis") instanceof String a ? a : WAVE_AXIS_X;
        if (!WAVE_AXIS_X.equals(axis) && !WAVE_AXIS_Y.equals(axis) && !WAVE_AXIS_SQUASH.equals(axis)) {
            throw new IllegalArgumentException("wave.axis must be 'x', 'y', or 'squash'");
        }
        final String anchor = map.get("anchor") instanceof String an ? an : WAVE_ANCHOR_TOP;
        if (!WAVE_ANCHOR_TOP.equals(anchor)
                && !WAVE_ANCHOR_BOTTOM.equals(anchor)
                && !WAVE_ANCHOR_CENTER.equals(anchor)) {
            throw new IllegalArgumentException("wave.anchor must be 'top', 'bottom', or 'center'");
        }
        int stage = MIN_WAVE_STAGE;
        if (map.containsKey("stage") && map.get("stage") != null) {
            if (!(map.get("stage") instanceof Number n)) {
                throw new IllegalArgumentException("wave.stage must be an integer in [1, 3]");
            }
            final double d = n.doubleValue();
            stage = n.intValue();
            if (d != stage || stage < MIN_WAVE_STAGE || stage > MAX_WAVE_STAGE) {
                throw new IllegalArgumentException("wave.stage must be 1, 2, or 3");
            }
        }
        final double amp =
                boundedDouble(map, "amplitude", Double.NaN, -MAX_WAVE_AMPLITUDE, MAX_WAVE_AMPLITUDE, "wave.amplitude");
        final double flare = boundedDouble(map, "flare", 0.0, -MAX_WAVE_FLARE, MAX_WAVE_FLARE, "wave.flare");
        return new WaveSpec(axis, anchor, stage, amp, flare);
    }

    private static double[] applyWave(
            final double x,
            final double y,
            final double u01,
            final double v01,
            final double minY,
            final double maxY,
            final double centerX,
            final double centerY,
            final double width,
            final double height,
            final WaveSpec wave) {
        final double t =
                switch (wave.anchor()) {
                    case WAVE_ANCHOR_BOTTOM -> Math.max(0.0, Math.min(ONE, ONE - v01));
                    case WAVE_ANCHOR_CENTER -> Math.max(0.0, Math.min(ONE, Math.abs(v01 - HALF) * 2.0));
                    default -> Math.max(0.0, Math.min(ONE, v01));
                };
        final double liftDir = WAVE_ANCHOR_BOTTOM.equals(wave.anchor()) ? ONE : -ONE;
        if (WAVE_AXIS_SQUASH.equals(wave.axis())) {
            final double pivotY =
                    switch (wave.anchor()) {
                        case WAVE_ANCHOR_TOP -> minY;
                        case WAVE_ANCHOR_BOTTOM -> maxY;
                        default -> centerY;
                    };
            final double sy = Math.max(HALF, ONE + wave.amplitude());
            final double sx = ONE / Math.max(HALF, ONE + SQUASH_X_COUPLING * wave.amplitude());
            return new double[] {centerX + (x - centerX) * sx, pivotY + (y - pivotY) * sy};
        }
        if (WAVE_AXIS_Y.equals(wave.axis())) {
            final double vy;
            final double vx;
            if (wave.stage() == 1) {
                vy = wave.amplitude() * height * Math.pow(t, WAVE_STAGE1_Y_EXP);
                vx = (u01 - HALF) * wave.flare() * width * t;
            } else if (wave.stage() == 2) {
                final double s = Math.sin(Math.PI * t);
                vy = wave.amplitude() * height * s * t;
                vx = (u01 - HALF) * wave.flare() * width * s;
            } else {
                final double tt = Math.max(0.0, (t - WAVE_TIP_START) / (ONE - WAVE_TIP_START));
                vy = wave.amplitude() * height * tt * tt;
                vx = (u01 - HALF) * wave.flare() * width * tt;
            }
            return new double[] {x + vx, y + vy};
        }
        // Horizontal pendulum wave with root pinning and subtle natural arc lift.
        final double wx;
        final double wy;
        if (wave.stage() == 1) {
            wx = wave.amplitude() * width * Math.pow(t, WAVE_STAGE1_X_EXP);
            wy = liftDir * WAVE_ARC_LIFT_RATIO * Math.abs(wave.amplitude()) * height * t * t;
        } else if (wave.stage() == 2) {
            wx = wave.amplitude() * width * Math.sin(Math.PI * Math.pow(t, WAVE_STAGE2_PHASE_EXP)) * t;
            wy = 0.0;
        } else {
            final double tt = Math.max(0.0, (t - WAVE_TIP_START) / (ONE - WAVE_TIP_START));
            wx = wave.amplitude() * width * tt * tt;
            wy = 0.0;
        }
        return new double[] {x + wx, y + wy};
    }

    private static double boundedDouble(
            final Map<?, ?> map,
            final String key,
            final double fallback,
            final double min,
            final double max,
            final String label) {
        final double val = optionalDouble(map, key, fallback);
        if (!Double.isFinite(val) || val < min || val > max) {
            throw new IllegalArgumentException(label + " must be in [" + min + ", " + max + "]; got " + val);
        }
        return val;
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

    private static double aliasedDouble(
            final Map<?, ?> map,
            final String canonicalKey,
            final String aliasKey,
            final double fallback,
            final String container) {
        final boolean hasCanonical = map.containsKey(canonicalKey) && map.get(canonicalKey) != null;
        final boolean hasAlias = map.containsKey(aliasKey) && map.get(aliasKey) != null;
        if (hasCanonical && hasAlias) {
            throw new IllegalArgumentException(
                    container + " must not specify both '" + canonicalKey + "' and '" + aliasKey + "'");
        }
        return optionalDouble(map, hasCanonical ? canonicalKey : aliasKey, fallback);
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
