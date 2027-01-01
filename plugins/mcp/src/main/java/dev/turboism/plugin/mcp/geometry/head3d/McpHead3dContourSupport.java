package dev.turboism.plugin.mcp.geometry.head3d;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/** Contour extraction and validation helpers for {@link McpHead3dProjector}. */
public final class McpHead3dContourSupport {
    private McpHead3dContourSupport() {}

    /** Extracts smooth left/right occluding silhouette edges and facial midline from a rotated 3D mesh. */
    static McpHead3dProjector.ContourProfile extractContour(
            final McpHead3dMesh mesh,
            final double yawDeg,
            final double pitchDeg,
            final double rollDeg,
            final double cam) {
        final float[] proj = mesh.projectVertices(yawDeg, pitchDeg, rollDeg, cam);
        final int n = mesh.vertexCount();
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            if (mesh.region(i) != McpHead3dMesh.REGION_HEAD) continue;
            final double y = proj[i * 3 + 1];
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        if (!Double.isFinite(minY) || maxY <= minY) {
            minY = mesh.crownY();
            maxY = mesh.chinY();
        }
        final double[] leftX = new double[McpHead3dProjector.CONTOUR_SLICES];
        final double[] rightX = new double[McpHead3dProjector.CONTOUR_SLICES];
        final double[] midX = new double[McpHead3dProjector.CONTOUR_SLICES];
        final double[] midBestZ = new double[McpHead3dProjector.CONTOUR_SLICES];
        Arrays.fill(leftX, Double.POSITIVE_INFINITY);
        Arrays.fill(rightX, Double.NEGATIVE_INFINITY);
        Arrays.fill(midX, Double.NaN);
        Arrays.fill(midBestZ, Double.NEGATIVE_INFINITY);

        final double spanY = Math.max(1e-5, maxY - minY);
        final int[] tris = mesh.triangles();
        for (int t = 0; t + 2 < tris.length; t += 3) {
            final int ia = tris[t];
            final int ib = tris[t + 1];
            final int ic = tris[t + 2];
            if (mesh.region(ia) != McpHead3dMesh.REGION_HEAD
                    || mesh.region(ib) != McpHead3dMesh.REGION_HEAD
                    || mesh.region(ic) != McpHead3dMesh.REGION_HEAD) {
                continue;
            }
            if (mesh.vz(ia) < McpHead3dProjector.FACE_MASK_MIN_Z
                    || mesh.vz(ib) < McpHead3dProjector.FACE_MASK_MIN_Z
                    || mesh.vz(ic) < McpHead3dProjector.FACE_MASK_MIN_Z) {
                continue;
            }
            sampleEdge(proj, ia, ib, minY, spanY, leftX, rightX);
            sampleEdge(proj, ib, ic, minY, spanY, leftX, rightX);
            sampleEdge(proj, ic, ia, minY, spanY, leftX, rightX);
        }

        final int[] midline = mesh.midlineIndices();
        if (midline.length >= 2) {
            for (int k = 0; k + 1 < midline.length; k++) {
                sampleMidlineSegment(proj, midline[k], midline[k + 1], minY, spanY, midX, midBestZ);
            }
        } else {
            for (int i = 0; i < n; i++) {
                if (mesh.region(i) != McpHead3dMesh.REGION_HEAD) continue;
                if (Math.abs(mesh.vx(i)) <= 0.12 && mesh.vz(i) > 0.0) {
                    final double y = proj[i * 3 + 1];
                    final int s = clampSlice(
                            (int) Math.round(((y - minY) / spanY) * (McpHead3dProjector.CONTOUR_SLICES - 1)));
                    final double z = proj[i * 3 + 2];
                    if (z > midBestZ[s]) {
                        midBestZ[s] = z;
                        midX[s] = proj[i * 3];
                    }
                }
            }
        }

        fillMissingSlices(leftX, -0.1);
        fillMissingSlices(rightX, 0.1);
        for (int s = 0; s < McpHead3dProjector.CONTOUR_SLICES; s++) {
            if (!Double.isFinite(midX[s])) {
                midX[s] = 0.5 * (leftX[s] + rightX[s]);
            }
            final double margin = Math.min(0.05, (rightX[s] - leftX[s]) * 0.15);
            midX[s] = Math.max(leftX[s] + margin, Math.min(rightX[s] - margin, midX[s]));
        }
        smooth3(leftX);
        smooth3(rightX);
        smooth3(midX);
        return new McpHead3dProjector.ContourProfile(minY, maxY, leftX, rightX, midX);
    }

    private static void sampleEdge(
            final float[] proj,
            final int ia,
            final int ib,
            final double minY,
            final double spanY,
            final double[] leftX,
            final double[] rightX) {
        final double ax = proj[ia * 3];
        final double ay = proj[ia * 3 + 1];
        final double bx = proj[ib * 3];
        final double by = proj[ib * 3 + 1];
        final int s0 = clampSlice(
                (int) Math.floor(((Math.min(ay, by) - minY) / spanY) * (McpHead3dProjector.CONTOUR_SLICES - 1)));
        final int s1 = clampSlice(
                (int) Math.ceil(((Math.max(ay, by) - minY) / spanY) * (McpHead3dProjector.CONTOUR_SLICES - 1)));
        final double dy = by - ay;
        for (int s = s0; s <= s1; s++) {
            final double sy = minY + ((double) s / (McpHead3dProjector.CONTOUR_SLICES - 1)) * spanY;
            final double t = Math.abs(dy) < 1e-6 ? 0.5 : Math.max(0.0, Math.min(1.0, (sy - ay) / dy));
            final double x = ax + (bx - ax) * t;
            if (x < leftX[s]) leftX[s] = x;
            if (x > rightX[s]) rightX[s] = x;
        }
    }

    private static void sampleMidlineSegment(
            final float[] proj,
            final int ia,
            final int ib,
            final double minY,
            final double spanY,
            final double[] midX,
            final double[] midBestZ) {
        final double ax = proj[ia * 3];
        final double ay = proj[ia * 3 + 1];
        final double az = proj[ia * 3 + 2];
        final double bx = proj[ib * 3];
        final double by = proj[ib * 3 + 1];
        final double bz = proj[ib * 3 + 2];
        final int s0 = clampSlice(
                (int) Math.floor(((Math.min(ay, by) - minY) / spanY) * (McpHead3dProjector.CONTOUR_SLICES - 1)));
        final int s1 = clampSlice(
                (int) Math.ceil(((Math.max(ay, by) - minY) / spanY) * (McpHead3dProjector.CONTOUR_SLICES - 1)));
        final double dy = by - ay;
        for (int s = s0; s <= s1; s++) {
            final double sy = minY + ((double) s / (McpHead3dProjector.CONTOUR_SLICES - 1)) * spanY;
            final double t = Math.abs(dy) < 1e-6 ? 0.5 : Math.max(0.0, Math.min(1.0, (sy - ay) / dy));
            final double z = az + (bz - az) * t;
            if (z > midBestZ[s]) {
                midBestZ[s] = z;
                midX[s] = ax + (bx - ax) * t;
            }
        }
    }

    private static void fillMissingSlices(final double[] arr, final double fallback) {
        int first = -1;
        for (int i = 0; i < arr.length; i++) {
            if (Double.isFinite(arr[i])) {
                first = i;
                break;
            }
        }
        if (first < 0) {
            Arrays.fill(arr, fallback);
            return;
        }
        for (int i = 0; i < first; i++) arr[i] = arr[first];
        int last = first;
        for (int i = first + 1; i < arr.length; i++) {
            if (Double.isFinite(arr[i])) {
                if (i > last + 1) {
                    for (int k = last + 1; k < i; k++) {
                        final double t = (double) (k - last) / (i - last);
                        arr[k] = arr[last] * (1.0 - t) + arr[i] * t;
                    }
                }
                last = i;
            }
        }
        for (int i = last + 1; i < arr.length; i++) arr[i] = arr[last];
    }

    static void smooth3(final double[] arr) {
        final double[] copy = Arrays.copyOf(arr, arr.length);
        for (int i = 1; i + 1 < arr.length; i++) {
            arr[i] = 0.25 * copy[i - 1] + 0.5 * copy[i] + 0.25 * copy[i + 1];
        }
    }

    private static int clampSlice(final int s) {
        return Math.max(0, Math.min(McpHead3dProjector.CONTOUR_SLICES - 1, s));
    }

    static double gauss(final double x, final double mu, final double sigma) {
        final double d = (x - mu) / sigma;
        return Math.exp(-0.5 * d * d);
    }

    static void validatePose(final double yawDeg, final double pitchDeg, final double rollDeg, final double strength) {
        if (!Double.isFinite(yawDeg)
                || !Double.isFinite(pitchDeg)
                || !Double.isFinite(rollDeg)
                || Math.abs(yawDeg) > McpHead3dProjector.MAX_ANGLE_DEG
                || Math.abs(pitchDeg) > McpHead3dProjector.MAX_ANGLE_DEG
                || Math.abs(rollDeg) > McpHead3dProjector.MAX_ANGLE_DEG) {
            throw new IllegalArgumentException("3D head pose angles must be within [-"
                    + McpHead3dProjector.MAX_ANGLE_DEG + ", " + McpHead3dProjector.MAX_ANGLE_DEG + "]");
        }
        if (!Double.isFinite(strength) || strength < 0.0 || strength > 2.0) {
            throw new IllegalArgumentException("strength must be in [0, 2]");
        }
    }

    /**
     * Handles validate layer.
     *
     * @param rawLayer the raw layer
     * @return the result
     */
    public static String validateLayer(final String rawLayer) {
        if (rawLayer == null || rawLayer.isBlank()) {
            throw new IllegalArgumentException(
                    "project_head_3d requires anatomical layer (" + McpHead3dProjector.LAYERS + ")");
        }
        final String key = rawLayer.trim().toLowerCase(Locale.ROOT);
        if (!McpHead3dProjector.LAYERS.contains(key)) {
            throw new IllegalArgumentException(
                    "Unknown 3D head layer: " + rawLayer + " (allowed: " + McpHead3dProjector.LAYERS + ")");
        }
        return key;
    }

    static double requiredFinite(final Map<?, ?> map, final String key) {
        if (!(map.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new IllegalArgumentException("landmarks." + key + " must be a finite number");
        }
        return n.doubleValue();
    }

    static double optionalFinite(final Map<?, ?> map, final String key, final double fallback) {
        if (!map.containsKey(key) || map.get(key) == null) return fallback;
        if (!(map.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new IllegalArgumentException("landmarks." + key + " must be a finite number");
        }
        return n.doubleValue();
    }

    static double round2(final double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    static double round3(final double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
