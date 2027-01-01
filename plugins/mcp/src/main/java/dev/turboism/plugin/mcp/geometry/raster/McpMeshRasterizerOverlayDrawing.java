package dev.turboism.plugin.mcp.geometry.raster;

import static dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizerInspectOverlay.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterPickTypes.*;

import dev.turboism.plugin.mcp.geometry.quality.McpEvaluatedMeshQuality;
import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Overlay drawing helpers extracted from {@link McpMeshRasterizerInspectOverlay}. */
public final class McpMeshRasterizerOverlayDrawing {
    private McpMeshRasterizerOverlayDrawing() {}

    record InspectDrawEntry(
            int drawOrder, int kindOrder, int stableOrder, InspectMesh inspectMesh, RenderArtPath artPath) {}

    static StrainSummary drawStrainOverlay(
            final BufferedImage image, final List<ProjectedInspectMesh> meshes, final boolean targetOnly) {
        double maxStrain = 0.0;
        double strainSum = 0.0;
        int evaluatedCount = 0;
        int highStrainCount = 0;
        int invertedCount = 0;
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (ProjectedInspectMesh pm : meshes) {
                if (targetOnly && !pm.mesh().isTarget()) {
                    continue;
                }
                final float[] evalPos = pm.mesh().renderMesh().positions();
                final float[] restPos = pm.mesh().restPositions();
                final int[] indices = pm.mesh().renderMesh().indices();
                final McpEvaluatedMeshQuality.MeshQualityReport report = McpEvaluatedMeshQuality.evaluateMesh(
                        pm.mesh().renderMesh().id(),
                        pm.mesh().renderMesh().name(),
                        evalPos,
                        restPos,
                        indices,
                        McpEvaluatedMeshQuality.Thresholds.defaults(),
                        0,
                        (triIndex, i0, i1, i2, inverted, degenerate, strain, stretch, minAngle, aspect) -> {
                            final Path2D.Double tri = new Path2D.Double();
                            tri.moveTo(pm.sx()[i0], pm.sy()[i0]);
                            tri.lineTo(pm.sx()[i1], pm.sy()[i1]);
                            tri.lineTo(pm.sx()[i2], pm.sy()[i2]);
                            tri.closePath();
                            g.setColor(strainHeatmapColor(strain, inverted));
                            g.fill(tri);
                        });
                evaluatedCount += report.evaluatedTriangleCount();
                strainSum += report.strainSum();
                if (report.maxStrain() > maxStrain) {
                    maxStrain = report.maxStrain();
                }
                highStrainCount += report.highStrainTriangles();
                invertedCount += report.flippedTriangles();
            }
        } finally {
            g.dispose();
        }
        final double meanStrain = evaluatedCount > 0 ? strainSum / evaluatedCount : 0.0;
        return new StrainSummary(maxStrain, meanStrain, evaluatedCount, highStrainCount, invertedCount);
    }

    private static java.awt.Color strainHeatmapColor(final double strain, final boolean inverted) {
        if (inverted) {
            return new java.awt.Color(235, 20, 140, 165);
        }
        // Smooth ramp: 0.0 -> cool blue (low alpha), 0.35 -> green, 0.7 -> yellow/orange, 1.0 -> red.
        final int r;
        final int g;
        final int b;
        if (strain < 0.35) {
            final double t = strain / 0.35;
            r = (int) Math.round(30 * (1.0 - t) + 46 * t);
            g = (int) Math.round(136 * (1.0 - t) + 204 * t);
            b = (int) Math.round(229 * (1.0 - t) + 113 * t);
        } else if (strain < 0.7) {
            final double t = (strain - 0.35) / 0.35;
            r = (int) Math.round(46 * (1.0 - t) + 255 * t);
            g = (int) Math.round(204 * (1.0 - t) + 193 * t);
            b = (int) Math.round(113 * (1.0 - t) + 7 * t);
        } else {
            final double t = (strain - 0.7) / 0.3;
            r = (int) Math.round(255 * (1.0 - t) + 229 * t);
            g = (int) Math.round(193 * (1.0 - t) + 35 * t);
            b = (int) Math.round(7 * (1.0 - t) + 35 * t);
        }
        final int alpha = McpMeshRasterizerPrimitives.clampInt((int) Math.round(55 + strain * 115), 40, 175);
        return new java.awt.Color(
                McpMeshRasterizerPrimitives.clampByte(r),
                McpMeshRasterizerPrimitives.clampByte(g),
                McpMeshRasterizerPrimitives.clampByte(b),
                alpha);
    }

    static void drawWireframeOverlay(
            final BufferedImage image,
            final List<ProjectedInspectMesh> meshes,
            final boolean hasTargets,
            final boolean targetOnly) {
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (ProjectedInspectMesh pm : meshes) {
                if (hasTargets && targetOnly && !pm.mesh().isTarget()) {
                    continue;
                }
                final int[] indices = pm.mesh().renderMesh().indices();
                if (indices.length < 3) {
                    continue;
                }
                final boolean emphasized = !hasTargets || pm.mesh().isTarget();
                g.setStroke(new BasicStroke(emphasized ? WIREFRAME_TARGET_STROKE : WIREFRAME_CONTEXT_STROKE));
                g.setColor(emphasized ? new java.awt.Color(0, 229, 255, 200) : new java.awt.Color(240, 244, 248, 95));
                for (int t = 0; t + 2 < indices.length; t += 3) {
                    final int i0 = indices[t];
                    final int i1 = indices[t + 1];
                    final int i2 = indices[t + 2];
                    if (i0 < 0
                            || i1 < 0
                            || i2 < 0
                            || i0 >= pm.vertexCount()
                            || i1 >= pm.vertexCount()
                            || i2 >= pm.vertexCount()) {
                        continue;
                    }
                    g.draw(new Line2D.Double(pm.sx()[i0], pm.sy()[i0], pm.sx()[i1], pm.sy()[i1]));
                    g.draw(new Line2D.Double(pm.sx()[i1], pm.sy()[i1], pm.sx()[i2], pm.sy()[i2]));
                    g.draw(new Line2D.Double(pm.sx()[i2], pm.sy()[i2], pm.sx()[i0], pm.sy()[i0]));
                }
            }
        } finally {
            g.dispose();
        }
    }

    static int drawDeformerOverlay(
            final BufferedImage image,
            final List<DeformerOverlayNode> deformers,
            final ViewTransform transform,
            final boolean targetOnly) {
        final Map<String, Integer> chainColors = new HashMap<>();
        final Map<String, double[]> anchorById = new HashMap<>();
        for (DeformerOverlayNode node : deformers) {
            chainColors.computeIfAbsent(
                    node.chainRootId() == null ? node.id() : node.chainRootId(),
                    ignored -> McpMeshRasterizerInspectOverlay.OVERLAY_PALETTE[
                            chainColors.size() % McpMeshRasterizerInspectOverlay.OVERLAY_PALETTE.length]);
            final double[] anchor = deformerAnchorPx(node, transform);
            if (anchor != null) {
                anchorById.put(node.id(), anchor);
            }
        }

        int rendered = 0;
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (DeformerOverlayNode node : deformers) {
                if (targetOnly && !node.isTarget()) {
                    continue;
                }
                final int rgb = chainColors.getOrDefault(
                        node.chainRootId() == null ? node.id() : node.chainRootId(),
                        McpMeshRasterizerInspectOverlay.OVERLAY_PALETTE[0]);
                final int r = (rgb >> RED_SHIFT) & CHANNEL_MASK;
                final int gr = (rgb >> GREEN_SHIFT) & CHANNEL_MASK;
                final int b = rgb & CHANNEL_MASK;

                if ("warp_deformer".equals(node.kind())
                        && node.controlPoints() != null
                        && node.rows() >= 1
                        && node.columns() >= 1) {
                    final int colsPlus = node.columns() + 1;
                    final int rowsPlus = node.rows() + 1;
                    final float[] pts = node.controlPoints();
                    if (pts.length >= rowsPlus * colsPlus * 2) {
                        g.setStroke(new BasicStroke(DEFORMER_GRID_STROKE));
                        g.setColor(new java.awt.Color(r, gr, b, 200));
                        for (int row = 0; row < rowsPlus; row++) {
                            for (int col = 0; col < colsPlus; col++) {
                                final int idx = (row * colsPlus + col) * 2;
                                final double x = transform.modelToPixelX(pts[idx]);
                                final double y = transform.modelToPixelY(pts[idx + 1]);
                                if (col + 1 < colsPlus) {
                                    final int right = (row * colsPlus + (col + 1)) * 2;
                                    g.draw(new Line2D.Double(
                                            x,
                                            y,
                                            transform.modelToPixelX(pts[right]),
                                            transform.modelToPixelY(pts[right + 1])));
                                }
                                if (row + 1 < rowsPlus) {
                                    final int down = ((row + 1) * colsPlus + col) * 2;
                                    g.draw(new Line2D.Double(
                                            x,
                                            y,
                                            transform.modelToPixelX(pts[down]),
                                            transform.modelToPixelY(pts[down + 1])));
                                }
                            }
                        }
                        g.setColor(new java.awt.Color(r, gr, b, 235));
                        for (int i = 0; i + 1 < rowsPlus * colsPlus * 2; i += 2) {
                            final double x = transform.modelToPixelX(pts[i]);
                            final double y = transform.modelToPixelY(pts[i + 1]);
                            g.fill(new Ellipse2D.Double(
                                    x - DEFORMER_CONTROL_DOT_RADIUS_PX,
                                    y - DEFORMER_CONTROL_DOT_RADIUS_PX,
                                    DEFORMER_CONTROL_DOT_RADIUS_PX * 2.0,
                                    DEFORMER_CONTROL_DOT_RADIUS_PX * 2.0));
                        }
                        rendered++;
                    }
                } else if ("rotation_deformer".equals(node.kind())
                        && node.originX() != null
                        && node.originY() != null) {
                    final double px = transform.modelToPixelX(node.originX());
                    final double py = transform.modelToPixelY(node.originY());
                    if (node.parentDeformerId() != null) {
                        final double[] parentAnchor = anchorById.get(node.parentDeformerId());
                        if (parentAnchor != null) {
                            g.setStroke(new BasicStroke(
                                    1.2F,
                                    BasicStroke.CAP_ROUND,
                                    BasicStroke.JOIN_ROUND,
                                    1.0F,
                                    new float[] {4.0F, 3.0F},
                                    0.0F));
                            g.setColor(new java.awt.Color(r, gr, b, 175));
                            g.draw(new Line2D.Double(parentAnchor[0], parentAnchor[1], px, py));
                        }
                    }
                    final double angleRad = Math.toRadians(node.angle() == null ? 0.0 : node.angle());
                    final double axisLen = DEFORMER_AXIS_BASE_PX
                            * Math.max(0.4, Math.min(2.0, node.scale() == null ? 1.0 : node.scale()));
                    final double ax = px + Math.sin(angleRad) * axisLen;
                    final double ay = py - Math.cos(angleRad) * axisLen;
                    g.setStroke(new BasicStroke(DEFORMER_AXIS_STROKE));
                    g.setColor(new java.awt.Color(r, gr, b, 235));
                    g.draw(new Line2D.Double(px, py, ax, ay));
                    g.fill(new Ellipse2D.Double(
                            px - DEFORMER_PIVOT_RADIUS_PX,
                            py - DEFORMER_PIVOT_RADIUS_PX,
                            DEFORMER_PIVOT_RADIUS_PX * 2.0,
                            DEFORMER_PIVOT_RADIUS_PX * 2.0));
                    g.setColor(java.awt.Color.WHITE);
                    g.setStroke(new BasicStroke(1.0F));
                    g.draw(new Ellipse2D.Double(
                            px - DEFORMER_PIVOT_RADIUS_PX,
                            py - DEFORMER_PIVOT_RADIUS_PX,
                            DEFORMER_PIVOT_RADIUS_PX * 2.0,
                            DEFORMER_PIVOT_RADIUS_PX * 2.0));
                    rendered++;
                }
            }
        } finally {
            g.dispose();
        }
        return rendered;
    }

    private static double[] deformerAnchorPx(final DeformerOverlayNode node, final ViewTransform transform) {
        if ("rotation_deformer".equals(node.kind()) && node.originX() != null && node.originY() != null) {
            return new double[] {transform.modelToPixelX(node.originX()), transform.modelToPixelY(node.originY())};
        }
        if ("warp_deformer".equals(node.kind()) && node.controlPoints() != null && node.controlPoints().length >= 2) {
            double sumX = 0.0;
            double sumY = 0.0;
            int count = 0;
            for (int i = 0; i + 1 < node.controlPoints().length; i += 2) {
                sumX += node.controlPoints()[i];
                sumY += node.controlPoints()[i + 1];
                count++;
            }
            if (count > 0) {
                return new double[] {transform.modelToPixelX(sumX / count), transform.modelToPixelY(sumY / count)};
            }
        }
        return null;
    }

    /**
     * Draws numbered bounding boxes on top of an atlas or deformer preview image.
     *
     * @param image the image
     * @param boxes the boxes
     */
    public static void drawRectOverlays(final BufferedImage image, final List<PixelBounds> boxes) {
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(OVERLAY_STROKE_WIDTH));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, OVERLAY_FONT_SIZE));
            final FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < boxes.size(); i++) {
                final PixelBounds box = boxes.get(i);
                if (box == null) {
                    continue;
                }
                paintOverlayBox(g, fm, box, i + 1, image.getWidth(), image.getHeight());
            }
        } finally {
            g.dispose();
        }
    }

    static void drawBoundsOverlay(final BufferedImage image, final List<RenderedMeshInfo> infos) {
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(OVERLAY_STROKE_WIDTH));
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, OVERLAY_FONT_SIZE));
            final FontMetrics fm = g.getFontMetrics();
            for (RenderedMeshInfo info : infos) {
                if (info.pixelBounds() != null && info.overlayIndex() != null) {
                    paintOverlayBox(
                            g, fm, info.pixelBounds(), info.overlayIndex(), image.getWidth(), image.getHeight());
                }
            }
        } finally {
            g.dispose();
        }
    }

    private static void paintOverlayBox(
            final Graphics2D g,
            final FontMetrics fm,
            final PixelBounds box,
            final int index,
            final int imageWidth,
            final int imageHeight) {
        final int rgb = McpMeshRasterizerInspectOverlay.OVERLAY_PALETTE[
                (index - 1) % McpMeshRasterizerInspectOverlay.OVERLAY_PALETTE.length];
        final int r = (rgb >> RED_SHIFT) & CHANNEL_MASK;
        final int gr = (rgb >> GREEN_SHIFT) & CHANNEL_MASK;
        final int b = rgb & CHANNEL_MASK;
        g.setColor(new java.awt.Color(r, gr, b, McpMeshRasterizerInspectOverlay.OVERLAY_BORDER_ALPHA));
        g.drawRect(box.x(), box.y(), Math.max(1, box.width() - 1), Math.max(1, box.height() - 1));
        final String label = "#" + index;
        final int textW = fm.stringWidth(label);
        final int textH = fm.getAscent();
        final int pillW = textW + McpMeshRasterizerInspectOverlay.OVERLAY_LABEL_PAD_X * 2;
        final int pillH = textH + McpMeshRasterizerInspectOverlay.OVERLAY_LABEL_PAD_Y * 2;
        final int lx = McpMeshRasterizerPrimitives.clampInt(box.x(), 0, Math.max(0, imageWidth - pillW));
        final int ly = McpMeshRasterizerPrimitives.clampInt(box.y(), 0, Math.max(0, imageHeight - pillH));
        g.setColor(new java.awt.Color(r, gr, b, McpMeshRasterizerInspectOverlay.OVERLAY_BG_ALPHA));
        g.fillRect(lx, ly, pillW, pillH);
        g.setColor(java.awt.Color.WHITE);
        g.drawString(
                label,
                lx + McpMeshRasterizerInspectOverlay.OVERLAY_LABEL_PAD_X,
                ly + McpMeshRasterizerInspectOverlay.OVERLAY_LABEL_PAD_Y + textH - 1);
    }
}
