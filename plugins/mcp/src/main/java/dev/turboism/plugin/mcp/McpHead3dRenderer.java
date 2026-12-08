package dev.turboism.plugin.mcp;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;

/**
 * Software-renders an aligned 3D anime head reference mesh with Lambert shading and anatomical
 * guide lines directly onto Live2D pose renders (overlay, side-by-side, or reference-only).
 */
final class McpHead3dRenderer {

    static final String MODE_OVERLAY = "overlay";
    static final String MODE_SIDE_BY_SIDE = "side_by_side";
    static final String MODE_REFERENCE_ONLY = "reference_only";
    static final Set<String> MODES = Set.of(MODE_OVERLAY, MODE_SIDE_BY_SIDE, MODE_REFERENCE_ONLY);

    private static final int OVERLAY_SHADE_ALPHA = 58;
    private static final int OPAQUE_ALPHA = 255;
    private static final Color SILHOUETTE_COLOR = new Color(0, 210, 235, 225);
    private static final Color MIDLINE_COLOR = new Color(245, 160, 20, 235);
    private static final Color EYELINE_COLOR = new Color(30, 145, 240, 225);
    private static final Color MOUTHLINE_COLOR = new Color(235, 65, 130, 225);
    private static final Color NECK_GUIDE_COLOR = new Color(35, 200, 110, 215);
    private static final Color REFERENCE_BG = new Color(244, 246, 250, 255);
    private static final Color DIVIDER_COLOR = new Color(180, 188, 200, 255);
    private static final double LIGHT_X = -0.35;
    private static final double LIGHT_Y = -0.45;
    private static final double LIGHT_Z = 0.82;

    /** Parsed head-reference rendering configuration for a pose grid scan. */
    record Config(
            McpHead3dProjector projector,
            String mode,
            String yawParam,
            double yawDegPerUnit,
            String pitchParam,
            double pitchDegPerUnit,
            String rollParam,
            double rollDegPerUnit,
            double canvasWidth,
            double canvasHeight) {}

    private record TriangleDraw(double meanZ, int[] xs, int[] ys, Color color) {}

    private McpHead3dRenderer() {}

    /** Parses a {@code headReference} block from {@code render.pose_grid} arguments. */
    static Config parseConfig(
            final Map<?, ?> raw,
            final String sessionId,
            final McpHead3dLibrary library,
            final double canvasWidth,
            final double canvasHeight) {
        final McpHead3dMesh mesh = library.resolve(sessionId, raw);
        final McpHead3dProjector.Landmarks landmarks = McpHead3dProjector.Landmarks.parse(raw.get("landmarks"));
        final String mode = raw.get("mode") instanceof String m ? m.trim().toLowerCase(Locale.ROOT) : MODE_OVERLAY;
        if (!MODES.contains(mode)) {
            throw new IllegalArgumentException("headReference.mode must be one of " + MODES + "; got " + mode);
        }
        final String yawParam = stringOrDefault(raw, "yawParam", "ParamAngleX");
        final String pitchParam = stringOrDefault(raw, "pitchParam", "ParamAngleY");
        final String rollParam = stringOrDefault(raw, "rollParam", "ParamAngleZ");
        final double yawDeg = doubleOrDefault(raw, "yawDeg", McpHead3dProjector.DEFAULT_YAW_DEG);
        final double pitchDeg = doubleOrDefault(raw, "pitchDeg", McpHead3dProjector.DEFAULT_PITCH_DEG);
        final double rollDeg = doubleOrDefault(raw, "rollDeg", McpHead3dProjector.DEFAULT_ROLL_DEG);
        final double yawMax = doubleOrDefault(raw, "yawParamRange", 30.0);
        final double pitchMax = doubleOrDefault(raw, "pitchParamRange", 30.0);
        final double rollMax = doubleOrDefault(raw, "rollParamRange", 30.0);
        if (yawMax <= 0.0 || pitchMax <= 0.0 || rollMax <= 0.0) {
            throw new IllegalArgumentException("headReference parameter ranges must be positive");
        }
        return new Config(
                new McpHead3dProjector(mesh, landmarks),
                mode,
                yawParam,
                yawDeg / yawMax,
                pitchParam,
                pitchDeg / pitchMax,
                rollParam,
                rollDeg / rollMax,
                canvasWidth,
                canvasHeight);
    }

    /** Composites the aligned 3D anime head reference onto one rendered PNG pose frame. */
    static byte[] compositePosePng(
            final byte[] characterPng,
            final Config config,
            final int fullWidth,
            final int fullHeight,
            final McpRenderDomain.Crop crop,
            final Map<String, Float> poseValues) {
        final double yaw = poseValues.getOrDefault(config.yawParam(), 0.0F) * config.yawDegPerUnit();
        final double pitch = poseValues.getOrDefault(config.pitchParam(), 0.0F) * config.pitchDegPerUnit();
        final double roll = poseValues.getOrDefault(config.rollParam(), 0.0F) * config.rollDegPerUnit();

        try {
            final BufferedImage source = ImageIO.read(new ByteArrayInputStream(characterPng));
            if (source == null) {
                throw new IllegalStateException("Failed to decode rendered pose PNG");
            }
            final int cw = source.getWidth();
            final int ch = source.getHeight();
            final double scale = Math.min(fullWidth / config.canvasWidth(), fullHeight / config.canvasHeight());
            final double offsetX = (fullWidth - config.canvasWidth() * scale) * 0.5 - crop.x();
            final double offsetY = (fullHeight - config.canvasHeight() * scale) * 0.5 - crop.y();

            final BufferedImage output;
            if (MODE_SIDE_BY_SIDE.equals(config.mode())) {
                output = new BufferedImage(cw * 2, ch, BufferedImage.TYPE_INT_ARGB);
                final Graphics2D g = output.createGraphics();
                try {
                    g.drawImage(source, 0, 0, null);
                    g.setColor(REFERENCE_BG);
                    g.fillRect(cw, 0, cw, ch);
                    g.setClip(cw, 0, cw, ch);
                    drawHead3d(g, config.projector(), yaw, pitch, roll, scale, offsetX + cw, offsetY, OPAQUE_ALPHA);
                    g.setClip(null);
                    g.setColor(DIVIDER_COLOR);
                    g.drawLine(cw, 0, cw, ch);
                } finally {
                    g.dispose();
                }
            } else if (MODE_REFERENCE_ONLY.equals(config.mode())) {
                output = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
                final Graphics2D g = output.createGraphics();
                try {
                    g.setColor(REFERENCE_BG);
                    g.fillRect(0, 0, cw, ch);
                    drawHead3d(g, config.projector(), yaw, pitch, roll, scale, offsetX, offsetY, OPAQUE_ALPHA);
                } finally {
                    g.dispose();
                }
            } else {
                output = new BufferedImage(cw, ch, BufferedImage.TYPE_INT_ARGB);
                final Graphics2D g = output.createGraphics();
                try {
                    g.drawImage(source, 0, 0, null);
                    drawHead3d(g, config.projector(), yaw, pitch, roll, scale, offsetX, offsetY, OVERLAY_SHADE_ALPHA);
                } finally {
                    g.dispose();
                }
            }
            source.flush();
            final ByteArrayOutputStream baos = new ByteArrayOutputStream();
            try {
                if (!ImageIO.write(output, "png", baos)) {
                    throw new IOException("PNG encoder unavailable");
                }
            } finally {
                output.flush();
            }
            return baos.toByteArray();
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to composite 3D head reference overlay", failure);
        }
    }

    /** Returns numeric 3D landmark alignment metrics for one pose frame. */
    static Map<String, Object> poseMetrics(final Config config, final Map<String, Float> poseValues) {
        final double yaw = poseValues.getOrDefault(config.yawParam(), 0.0F) * config.yawDegPerUnit();
        final double pitch = poseValues.getOrDefault(config.pitchParam(), 0.0F) * config.pitchDegPerUnit();
        final double roll = poseValues.getOrDefault(config.rollParam(), 0.0F) * config.rollDegPerUnit();
        final Map<String, Object> metrics =
                new LinkedHashMap<>(config.projector().poseMetrics(yaw, pitch, roll));
        metrics.put("mode", config.mode());
        metrics.put("source", config.projector().mesh().sourceLabel());
        return Map.copyOf(metrics);
    }

    private static void drawHead3d(
            final Graphics2D g,
            final McpHead3dProjector projector,
            final double yaw,
            final double pitch,
            final double roll,
            final double scale,
            final double offsetX,
            final double offsetY,
            final int shadeAlpha) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        final McpHead3dMesh mesh = projector.mesh();
        final double cam = projector.landmarks().cameraDistance();
        final float[] proj = mesh.projectVertices(yaw, pitch, roll, cam);
        final int[] tris = mesh.triangles();
        final List<TriangleDraw> drawList = new ArrayList<>(tris.length / 3);

        for (int t = 0; t + 2 < tris.length; t += 3) {
            final int ia = tris[t];
            final int ib = tris[t + 1];
            final int ic = tris[t + 2];
            final double ax = offsetX + projector.toCanvasX(proj[ia * 3]) * scale;
            final double ay = offsetY + projector.toCanvasY(proj[ia * 3 + 1]) * scale;
            final double az = proj[ia * 3 + 2];
            final double bx = offsetX + projector.toCanvasX(proj[ib * 3]) * scale;
            final double by = offsetY + projector.toCanvasY(proj[ib * 3 + 1]) * scale;
            final double bz = proj[ib * 3 + 2];
            final double cx = offsetX + projector.toCanvasX(proj[ic * 3]) * scale;
            final double cy = offsetY + projector.toCanvasY(proj[ic * 3 + 1]) * scale;
            final double cz = proj[ic * 3 + 2];

            final double ux = bx - ax, uy = by - ay;
            final double vx = cx - ax, vy = cy - ay;
            if (ux * vy - uy * vx <= 0.0) {
                continue;
            }
            // Compute 3D shading normal in canonical space for balanced Lambert shading.
            final double duX = proj[ib * 3] - proj[ia * 3];
            final double duY = proj[ib * 3 + 1] - proj[ia * 3 + 1];
            final double duZ = bz - az;
            final double dvX = proj[ic * 3] - proj[ia * 3];
            final double dvY = proj[ic * 3 + 1] - proj[ia * 3 + 1];
            final double dvZ = cz - az;
            final double nx = duY * dvZ - duZ * dvY;
            final double ny = duZ * dvX - duX * dvZ;
            final double nz = duX * dvY - duY * dvX;
            final double nlen = Math.sqrt(nx * nx + ny * ny + nz * nz) + 1e-9;
            final double diff = Math.max(0.0, (nx * LIGHT_X + ny * LIGHT_Y + nz * LIGHT_Z) / nlen);
            final int shade = (int) Math.round(125 + 120 * diff);
            final boolean isNeck = mesh.region(ia) == McpHead3dMesh.REGION_NECK;
            final Color color = isNeck
                    ? new Color((int) (shade * 0.88), (int) (shade * 0.94), (int) (shade * 0.90), shadeAlpha)
                    : new Color(shade, (int) (shade * 0.96), (int) (shade * 0.94), shadeAlpha);
            drawList.add(new TriangleDraw(
                    (az + bz + cz) / 3.0,
                    new int[] {(int) Math.round(ax), (int) Math.round(bx), (int) Math.round(cx)},
                    new int[] {(int) Math.round(ay), (int) Math.round(by), (int) Math.round(cy)},
                    color));
        }

        drawList.sort(Comparator.comparingDouble(TriangleDraw::meanZ));
        // Disable edge AA during triangle fills so adjacent shared edges never show background seam bleed.
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        for (TriangleDraw tri : drawList) {
            g.setColor(tri.color());
            g.fillPolygon(new Polygon(tri.xs(), tri.ys(), 3));
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        // Draw crisp anatomical 3D reference guide curves (silhouette, midline, eyes, mouth, neck collar).
        final float strokeW = Math.max(1.2F, (float) (scale * 10.0));
        g.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

        final McpHead3dProjector.ContourProfile contour =
                McpHead3dProjector.extractContour(mesh, yaw, pitch, roll, cam);
        drawSilhouette(g, projector, contour, scale, offsetX, offsetY);
        drawPolyline(g, projector, proj, mesh.midlineIndices(), scale, offsetX, offsetY, MIDLINE_COLOR);
        drawPolyline(g, projector, proj, mesh.eyeLineIndices(), scale, offsetX, offsetY, EYELINE_COLOR);
        drawPolyline(g, projector, proj, mesh.mouthLineIndices(), scale, offsetX, offsetY, MOUTHLINE_COLOR);

        // Collar anchor line showing pinned neck base.
        final int collarY = (int) Math.round(offsetY + projector.landmarks().neckBaseY() * scale);
        final int collarHalfW = (int) Math.round(projector.landmarks().faceHalfWidth() * 0.45 * scale);
        final int collarCx = (int) Math.round(offsetX + projector.landmarks().centerX() * scale);
        g.setColor(NECK_GUIDE_COLOR);
        g.drawLine(collarCx - collarHalfW, collarY, collarCx + collarHalfW, collarY);
    }

    private static void drawSilhouette(
            final Graphics2D g,
            final McpHead3dProjector projector,
            final McpHead3dProjector.ContourProfile contour,
            final double scale,
            final double offsetX,
            final double offsetY) {
        final int n = contour.leftX.length;
        final int[] lx = new int[n];
        final int[] rx = new int[n];
        final int[] ys = new int[n];
        final double span = Math.max(1e-5, contour.maxY - contour.minY);
        for (int i = 0; i < n; i++) {
            final double my = contour.minY + ((double) i / (n - 1)) * span;
            ys[i] = (int) Math.round(offsetY + projector.toCanvasY(my) * scale);
            lx[i] = (int) Math.round(offsetX + projector.toCanvasX(contour.leftX[i]) * scale);
            rx[i] = (int) Math.round(offsetX + projector.toCanvasX(contour.rightX[i]) * scale);
        }
        g.setColor(SILHOUETTE_COLOR);
        g.drawPolyline(lx, ys, n);
        g.drawPolyline(rx, ys, n);
    }

    private static void drawPolyline(
            final Graphics2D g,
            final McpHead3dProjector projector,
            final float[] proj,
            final int[] indices,
            final double scale,
            final double offsetX,
            final double offsetY,
            final Color color) {
        if (indices.length < 2) return;
        final int[] xs = new int[indices.length];
        final int[] ys = new int[indices.length];
        for (int i = 0; i < indices.length; i++) {
            final int idx = indices[i];
            xs[i] = (int) Math.round(offsetX + projector.toCanvasX(proj[idx * 3]) * scale);
            ys[i] = (int) Math.round(offsetY + projector.toCanvasY(proj[idx * 3 + 1]) * scale);
        }
        g.setColor(color);
        g.drawPolyline(xs, ys, indices.length);
    }

    private static String stringOrDefault(final Map<?, ?> map, final String key, final String fallback) {
        return map.get(key) instanceof String s && !s.isBlank() ? s : fallback;
    }

    private static double doubleOrDefault(final Map<?, ?> map, final String key, final double fallback) {
        if (!map.containsKey(key) || map.get(key) == null) return fallback;
        if (!(map.get(key) instanceof Number n) || !Double.isFinite(n.doubleValue())) {
            throw new IllegalArgumentException("headReference." + key + " must be a finite number");
        }
        return n.doubleValue();
    }
}
