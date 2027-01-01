package dev.turboism.plugin.mcp.domain.keyform;

import static dev.turboism.plugin.mcp.domain.keyform.McpKeyformWriteDomain.*;

import dev.turboism.plugin.mcp.domain.common.McpKeyformWritePlan;
import dev.turboism.plugin.mcp.domain.common.McpLandmarkRigPlan;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.transaction.*;
import java.util.*;

/** Explicit image-defined depth template; never infers anatomy, parent transforms or angle units. */
public final class McpWarpHeadVolumePlan {
    /** Constant or field for policy. */
    public static final String POLICY = "PROJECT_HEAD_VOLUME_FROM_DEFAULT";

    /** Component definition for component. */
    public enum Component {
        /** Constant or field for yaw. */
        YAW,
        /** Constant or field for pitch. */
        PITCH,
        /** Constant or field for roll. */
        ROLL
    }

    /** Axis definition for axis. */
    public record Axis(String parameterGuid, Component component, double degreesPerParameterUnit) {
        /**
         * Creates a new {@link Axis} instance.
         *
         * @param parameterGuid parameter guid
         * @param component component
         * @param degreesPerParameterUnit degrees per parameter unit
         */
        public Axis {
            if (Objects.requireNonNull(parameterGuid).isBlank()
                    || component == null
                    || !Double.isFinite(degreesPerParameterUnit)) throw new IllegalArgumentException();
        }
    }

    /** Profile definition for profile. */
    public record Profile(
            double centerX, double centerY, double radiusX, double radiusY, double depth, double cameraDistance) {
        /**
         * Creates a new {@link Profile} instance.
         *
         * @param centerX center x
         * @param centerY center y
         * @param radiusX radius x
         * @param radiusY radius y
         * @param depth depth
         * @param cameraDistance camera distance
         */
        public Profile {
            for (double v : new double[] {centerX, centerY, radiusX, radiusY, depth, cameraDistance})
                if (!Double.isFinite(v)) throw new IllegalArgumentException();
            if (radiusX <= 0
                    || radiusY <= 0
                    || depth < 0
                    || cameraDistance <= depth
                    || cameraDistance * .01 <= 0
                    || cameraDistance - depth < cameraDistance * .01) throw new IllegalArgumentException();
        }
    }

    /**
     * Handles edits.
     *
     * @param snapshot snapshot
     * @param input input
     * @param profile profile
     * @return result of edits
     */
    public static List<Map<String, Object>> edits(WarpAuthoringSnapshot snapshot, List<Axis> input, Profile profile) {
        var byGuid = new HashMap<String, Axis>();
        var components = EnumSet.noneOf(Component.class);
        for (var axis : input)
            if (byGuid.putIfAbsent(axis.parameterGuid(), axis) != null || !components.add(axis.component()))
                throw new IllegalArgumentException();
        // Reuse native grid identity/default/shared/form eligibility and point budgets. A zero
        // displacement field gives each target the stored default controls, without a host call.
        var zero = List.of(new McpLandmarkRigPlan.Anchor(0, 0, 0));
        var seed = McpWarpRigPlan.edits(
                snapshot,
                input.stream()
                        .map(a -> new McpLandmarkRigPlan.Axis(a.parameterGuid(), zero, zero))
                        .toList());
        var defaults = new HashMap<String, Float>();
        snapshot.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        String defaultGuid = snapshot.cells().stream()
                .filter(cell -> cell.coordinates().stream().allMatch(c -> c.value() == defaults.get(c.parameterGuid())))
                .findFirst()
                .orElseThrow()
                .formGuid();
        var reference = snapshot.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow()
                .controlPoints();
        var result = new ArrayList<Map<String, Object>>();
        for (var target : seed) {
            double yaw = 0, pitch = 0, roll = 0;
            // Validated head-volume target payload stores coordinates as List<Map<String, Object>>.
            @SuppressWarnings("unchecked")
            var coordinates = (List<Map<String, Object>>) target.get("coordinates");
            for (var c : coordinates) {
                String guid = (String) c.get("parameterGuid");
                var axis = byGuid.get(guid);
                double degrees =
                        (((Number) c.get("value")).doubleValue() - defaults.get(guid)) * axis.degreesPerParameterUnit();
                if (!Double.isFinite(degrees) || Math.abs(degrees) > (axis.component() == Component.ROLL ? 180 : 85))
                    throw new IllegalArgumentException();
                switch (axis.component()) {
                    case YAW -> yaw = degrees;
                    case PITCH -> pitch = degrees;
                    case ROLL -> roll = degrees;
                }
            }
            var points = new ArrayList<Map<String, Object>>();
            for (var point : reference) {
                double x = point.x(), y = point.y();
                Point2 projected = project(x, y, profile, yaw, pitch, roll);
                points.add(Map.of("x", projected.x(), "y", projected.y()));
            }
            result.add(Map.of(
                    "formGuid",
                    target.get("formGuid"),
                    "coordinates",
                    coordinates,
                    "controlPoints",
                    List.copyOf(points)));
        }
        McpKeyformWritePlan.prepare(snapshot, result);
        return List.copyOf(result);
    }

    /**
     * Handles project.
     *
     * @param x x
     * @param y y
     * @param p p
     * @param yaw yaw
     * @param pitch pitch
     * @param roll roll
     * @return result of project
     */
    public static Point2 project(double x, double y, Profile p, double yaw, double pitch, double roll) {
        if (yaw == 0 && pitch == 0 && roll == 0) return new Point2((float) x, (float) y);
        double u = (x - p.centerX()) / p.radiusX(), v = (y - p.centerY()) / p.radiusY();
        double z = p.depth() * Math.sqrt(Math.max(0, 1 - u * u - v * v));
        double d = p.cameraDistance();
        if (!Double.isFinite(z) || d - z < .01 * d) throw new IllegalArgumentException();
        double scale = (d - z) / d;
        double wx = (x - p.centerX()) * scale, wy = (y - p.centerY()) * scale;
        double cy = Math.cos(Math.toRadians(yaw)), sy = Math.sin(Math.toRadians(yaw));
        double cp = Math.cos(Math.toRadians(pitch)), sp = Math.sin(Math.toRadians(pitch));
        double cr = Math.cos(Math.toRadians(roll)), sr = Math.sin(Math.toRadians(roll));
        double xx = cy * wx + sy * z, zz = -sy * wx + cy * z;
        double yy = cp * wy - sp * zz;
        zz = sp * wy + cp * zz;
        double xr = cr * xx - sr * yy, yr = sr * xx + cr * yy;
        double distance = d - zz;
        if (!Double.isFinite(zz) || !Double.isFinite(distance) || distance < .01 * d)
            throw new IllegalArgumentException();
        // Divide first to avoid unnecessary overflow of d*x, then round once to native float.
        double perspective = d / distance;
        float px = (float) (p.centerX() + perspective * xr), py = (float) (p.centerY() + perspective * yr);
        if (!Float.isFinite(px) || !Float.isFinite(py)) throw new IllegalArgumentException();
        return new Point2(px, py);
    }

    /**
     * Reads evaluated canvas control points at rest pose and fits the 2x2 inverse Jacobian from
     * canvas deltas into stored deformer coordinates (handles WARP_NORMALIZED and rotated parents).
     */
    static CanvasToStoredMapping evaluateCanvasToStoredMapping(
            final CubismModel model, final WarpDeformer warp, final List<Point2> defaultPoints) {
        final Map<ParameterId, McpKeyformHead3dProjector.SavedParam> displaced = new LinkedHashMap<>();
        try {
            Parameters params = null;
            try {
                params = model.parameters();
            } catch (RuntimeException ignored) {
                // Allow minimal test fixtures without parameter collections.
            }
            if (params != null) {
                for (Parameter p : params.all()) {
                    final float current = p.getValue();
                    final float def = p.getDefaultValue();
                    if (Math.abs(current - def) > COORD_EPSILON) {
                        displaced.put(p.id(), new McpKeyformHead3dProjector.SavedParam(p, current));
                        p.setValue(def);
                    }
                }
            }
            if (!displaced.isEmpty()) {
                model.update();
            }
            final WarpEvaluationSnapshot eval = warp.evaluationSnapshot();
            final List<Point2> canvasRest = eval.canvasControlPoints();
            if (canvasRest.size() != defaultPoints.size()) {
                return CanvasToStoredMapping.identity(defaultPoints);
            }
            return CanvasToStoredMapping.fit(canvasRest, defaultPoints);
        } catch (RuntimeException unavailable) {
            return CanvasToStoredMapping.identity(defaultPoints);
        } finally {
            if (!displaced.isEmpty()) {
                for (McpKeyformHead3dProjector.SavedParam saved : displaced.values()) {
                    saved.parameter().setValue(saved.originalValue());
                }
                try {
                    model.update();
                } catch (RuntimeException ignored) {
                    // Best-effort restore update.
                }
            }
        }
    }

    record CanvasToStoredMapping(List<Point2> canvasRest, double a, double b, double c, double d) {
        static CanvasToStoredMapping identity(final List<Point2> rest) {
            return new CanvasToStoredMapping(rest, 1.0, 0.0, 0.0, 1.0);
        }

        static CanvasToStoredMapping fit(final List<Point2> canvasRest, final List<Point2> storedRest) {
            final int n = canvasRest.size();
            double meanCx = 0.0, meanCy = 0.0, meanSx = 0.0, meanSy = 0.0;
            for (int i = 0; i < n; i++) {
                meanCx += canvasRest.get(i).x();
                meanCy += canvasRest.get(i).y();
                meanSx += storedRest.get(i).x();
                meanSy += storedRest.get(i).y();
            }
            meanCx /= n;
            meanCy /= n;
            meanSx /= n;
            meanSy /= n;

            double sxx = 0.0, sxy = 0.0, syy = 0.0;
            double sxCx = 0.0, sxCy = 0.0, syCx = 0.0, syCy = 0.0;
            for (int i = 0; i < n; i++) {
                final double dcx = canvasRest.get(i).x() - meanCx;
                final double dcy = canvasRest.get(i).y() - meanCy;
                final double dsx = storedRest.get(i).x() - meanSx;
                final double dsy = storedRest.get(i).y() - meanSy;
                sxx += dcx * dcx;
                sxy += dcx * dcy;
                syy += dcy * dcy;
                sxCx += dsx * dcx;
                sxCy += dsx * dcy;
                syCx += dsy * dcx;
                syCy += dsy * dcy;
            }
            final double det = sxx * syy - sxy * sxy;
            if (!Double.isFinite(det) || Math.abs(det) < AFFINE_DET_EPSILON) {
                return identity(canvasRest);
            }
            final double a = (syy * sxCx - sxy * sxCy) / det;
            final double b = (-sxy * sxCx + sxx * sxCy) / det;
            final double c = (syy * syCx - sxy * syCy) / det;
            final double d = (-sxy * syCx + sxx * syCy) / det;
            if (!Double.isFinite(a) || !Double.isFinite(b) || !Double.isFinite(c) || !Double.isFinite(d)) {
                return identity(canvasRest);
            }
            return new CanvasToStoredMapping(canvasRest, a, b, c, d);
        }

        List<Point2> applyCanvasTargets(final List<Point2> storedRest, final List<Point2> canvasTargets) {
            final int n = storedRest.size();
            final List<Point2> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                final double dcx = canvasTargets.get(i).x() - canvasRest.get(i).x();
                final double dcy = canvasTargets.get(i).y() - canvasRest.get(i).y();
                final float sx = (float) (storedRest.get(i).x() + a * dcx + b * dcy);
                final float sy = (float) (storedRest.get(i).y() + c * dcx + d * dcy);
                out.add(new Point2(sx, sy));
            }
            return List.copyOf(out);
        }
    }

    /** Projects all non-default Warp keyforms using a 3D ellipsoidal volume model in one batch write. */
    static void executeProjectHeadVolume(
            final CubismModel model, final String objectKind, final String objectId, final Map<String, Object> op) {
        if (!"warp_deformer".equals(objectKind)) {
            throw new IllegalArgumentException("project_head_volume requires objectKind=warp_deformer");
        }
        final Deformer deformer = model.deformers().find(new DeformerId(objectId));
        if (!(deformer instanceof WarpDeformer warp)) {
            throw new IllegalArgumentException("Deformer is not a WarpDeformer: " + objectId);
        }
        final WarpAuthoringSnapshot snap = warp.authoringSnapshot();
        if (!(op.get("axes") instanceof List<?> rawAxes) || rawAxes.isEmpty()) {
            throw new IllegalArgumentException("project_head_volume requires non-empty axes");
        }
        final List<McpWarpHeadVolumePlan.Axis> axes = new ArrayList<>(rawAxes.size());
        for (Object item : rawAxes) {
            if (!(item instanceof Map<?, ?> m)) throw new IllegalArgumentException("Axis must be an object");
            final String guid = resolveWarpAxisGuid(snap, m.get("parameterGuid"), m.get("parameterId"));
            final McpWarpHeadVolumePlan.Component comp =
                    McpWarpHeadVolumePlan.Component.valueOf(identity(m.get("component"), 16));
            final double degPerUnit = finiteFloat(m.get("degreesPerUnit"));
            axes.add(new McpWarpHeadVolumePlan.Axis(guid, comp, degPerUnit));
        }
        final McpWarpHeadVolumePlan.Profile profile = resolveVolumeProfile(snap, op.get("profile"));
        final double anchorBottom = resolveAnchorBottom(op.get("profile"));
        final Map<String, McpWarpHeadVolumePlan.Axis> axisByGuid = new LinkedHashMap<>();
        for (McpWarpHeadVolumePlan.Axis axis : axes) {
            if (axisByGuid.putIfAbsent(axis.parameterGuid(), axis) != null) {
                throw new IllegalArgumentException("Duplicate axis in project_head_volume: " + axis.parameterGuid());
            }
        }
        final Map<String, Float> defaults = new LinkedHashMap<>();
        snap.axes().forEach(a -> defaults.put(a.parameterGuid(), a.defaultValue()));
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : defaultPoints) {
            if (p.y() < minY) minY = p.y();
            if (p.y() > maxY) maxY = p.y();
        }
        final double spanY = Math.max(MIN_RADIUS, maxY - minY);
        final Map<String, WarpKeyformPositions> editsByGuid = new LinkedHashMap<>();
        for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
            if (cell.formGuid().equals(defaultGuid)) continue;
            double yaw = 0.0;
            double pitch = 0.0;
            double roll = 0.0;
            boolean nonDefaultUnlisted = false;
            for (WarpAuthoringSnapshot.Coordinate coord : cell.coordinates()) {
                final McpWarpHeadVolumePlan.Axis mapped = axisByGuid.get(coord.parameterGuid());
                final float defVal = defaults.getOrDefault(coord.parameterGuid(), 0.0F);
                if (mapped == null) {
                    if (Math.abs(coord.value() - defVal) > COORD_EPSILON) {
                        nonDefaultUnlisted = true;
                        break;
                    }
                    continue;
                }
                final double degrees = (coord.value() - defVal) * mapped.degreesPerParameterUnit();
                final double maxDeg = mapped.component() == McpWarpHeadVolumePlan.Component.ROLL ? 180.0 : 85.0;
                if (!Double.isFinite(degrees) || Math.abs(degrees) > maxDeg) {
                    throw new IllegalArgumentException("Projected angle out of bounds: " + degrees);
                }
                switch (mapped.component()) {
                    case YAW -> yaw = degrees;
                    case PITCH -> pitch = degrees;
                    case ROLL -> roll = degrees;
                }
            }
            if (nonDefaultUnlisted || (yaw == 0.0 && pitch == 0.0 && roll == 0.0)) continue;
            final List<Point2> projected = new ArrayList<>(defaultPoints.size());
            for (Point2 p : defaultPoints) {
                final Point2 raw = McpWarpHeadVolumePlan.project(p.x(), p.y(), profile, yaw, pitch, roll);
                if (anchorBottom > 0.0) {
                    final double v01 = Math.max(0.0, Math.min(1.0, (p.y() - minY) / spanY));
                    final double weight = 1.0 - anchorBottom * v01 * v01;
                    projected.add(new Point2((float) (p.x() + (raw.x() - p.x()) * weight), (float)
                            (p.y() + (raw.y() - p.y()) * weight)));
                } else {
                    projected.add(raw);
                }
            }
            editsByGuid.put(
                    cell.formGuid(),
                    new WarpKeyformPositions(cell.coordinates(), cell.formGuid(), List.copyOf(projected)));
        }
        if (!editsByGuid.isEmpty()) {
            warp.setOrdinaryKeyformPositions(snap, List.copyOf(editsByGuid.values()));
        }
    }

    static McpWarpHeadVolumePlan.Profile resolveVolumeProfile(
            final WarpAuthoringSnapshot snap, final Object rawProfile) {
        final String defaultGuid = defaultWarpFormGuid(snap);
        final List<Point2> defaultPoints = snap.forms().stream()
                .filter(f -> f.formGuid().equals(defaultGuid))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Default Warp form not found"))
                .controlPoints();
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (Point2 p : defaultPoints) {
            if (p.x() < minX) minX = p.x();
            if (p.y() < minY) minY = p.y();
            if (p.x() > maxX) maxX = p.x();
            if (p.y() > maxY) maxY = p.y();
        }
        final double defCx = (minX + maxX) * HALF;
        final double defCy = (minY + maxY) * HALF;
        final double halfW = Math.max(MIN_RADIUS, (maxX - minX) * HALF);
        final double halfH = Math.max(MIN_RADIUS, (maxY - minY) * HALF);
        // Expand auto-fit radii beyond grid edges so outer columns avoid the r=1 vertical slope cliff.
        final double defRx = halfW * DEFAULT_VOLUME_RADIUS_MARGIN;
        final double defRy = halfH * DEFAULT_VOLUME_RADIUS_MARGIN;
        final double defDepth = halfW * DEFAULT_VOLUME_DEPTH_RATIO;
        final double defCam = Math.max(defRx, defRy) * DEFAULT_CAMERA_DISTANCE_RATIO;

        if (!(rawProfile instanceof Map<?, ?> m)) {
            return new McpWarpHeadVolumePlan.Profile(defCx, defCy, defRx, defRy, defDepth, defCam);
        }
        final double cx = McpToolArgParsers.optionalDouble(m, "centerX", defCx);
        final double cy = McpToolArgParsers.optionalDouble(m, "centerY", defCy);
        final double rx = McpToolArgParsers.optionalDouble(m, "radiusX", defRx);
        final double ry = McpToolArgParsers.optionalDouble(m, "radiusY", defRy);
        final double depth = McpToolArgParsers.optionalDouble(
                m, "depth", (rx / DEFAULT_VOLUME_RADIUS_MARGIN) * DEFAULT_VOLUME_DEPTH_RATIO);
        final double cam =
                McpToolArgParsers.optionalDouble(m, "cameraDistance", Math.max(rx, ry) * DEFAULT_CAMERA_DISTANCE_RATIO);
        return new McpWarpHeadVolumePlan.Profile(cx, cy, rx, ry, depth, cam);
    }

    static double resolveAnchorBottom(final Object rawProfile) {
        if (!(rawProfile instanceof Map<?, ?> m)) {
            return MIN_ANCHOR_BOTTOM;
        }
        final double val = McpToolArgParsers.optionalDouble(m, "anchorBottom", MIN_ANCHOR_BOTTOM);
        if (val < MIN_ANCHOR_BOTTOM || val > MAX_ANCHOR_BOTTOM) {
            throw new IllegalArgumentException(
                    "profile.anchorBottom must be in [" + MIN_ANCHOR_BOTTOM + ", " + MAX_ANCHOR_BOTTOM + "]");
        }
        return val;
    }
}
