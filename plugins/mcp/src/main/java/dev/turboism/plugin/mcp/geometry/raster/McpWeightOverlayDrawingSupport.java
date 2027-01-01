package dev.turboism.plugin.mcp.geometry.raster;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Drawing helpers extracted from {@link McpWeightOverlayRenderer}. */
public final class McpWeightOverlayDrawingSupport {
    private McpWeightOverlayDrawingSupport() {}

    /**
     * Renders barycentric-interpolated single-target gradient or multi-source palette-blended
     * weight heatmaps directly onto {@code image} in the projected pixel coordinate space.
     */
    static void drawWeightHeatmap(
            final BufferedImage image,
            final List<McpMeshRasterizer.ProjectedInspectMesh> meshes,
            final McpWeightOverlayRenderer.PreparedWeights prepared,
            final boolean targetOnly,
            final Runnable cancellationCheck) {
        if (prepared.palette.isEmpty() || prepared.positiveVertexCount == 0) {
            return;
        }
        final double overlayOpacity = clamp01(prepared.config.opacity());
        if (overlayOpacity <= 0.0) {
            return;
        }

        final int width = image.getWidth();
        final int height = image.getHeight();
        final int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        final int pixelBudget = (int) Math.min(
                McpWeightOverlayRenderer.MAX_HEATMAP_SHADED_PIXELS,
                Math.max((long) width * (long) height * 4L, 65_536L));
        int shadedPixels = 0;

        final boolean singleGradient = McpWeightOverlayRenderer.MODE_SINGLE_GRADIENT.equals(prepared.mode);
        final double minThreshold = prepared.config.minWeight();

        // Pre-unpack palette RGB channels in [0, 1].
        final int paletteSize = prepared.palette.size();
        final double[] palR = new double[paletteSize];
        final double[] palG = new double[paletteSize];
        final double[] palB = new double[paletteSize];
        for (int i = 0; i < paletteSize; i++) {
            final McpWeightOverlayRenderer.PaletteEntry entry = prepared.palette.get(i);
            palR[i] = entry.r() / 255.0;
            palG[i] = entry.g() / 255.0;
            palB[i] = entry.b() / 255.0;
        }

        for (McpMeshRasterizer.ProjectedInspectMesh pm : meshes) {
            McpWeightOverlayRenderer.checkCancelled(cancellationCheck);
            if (shadedPixels >= pixelBudget) {
                break;
            }
            if (targetOnly && !pm.mesh().isTarget()) {
                continue;
            }
            final McpWeightOverlayRenderer.MeshVertexWeights mw =
                    prepared.weightsByMeshId.get(pm.mesh().renderMesh().id());
            if (mw == null) {
                continue;
            }
            final int[] indices = pm.mesh().renderMesh().indices();
            if (indices.length < 3) {
                continue;
            }
            final int vCount = pm.vertexCount();
            final double[] vWeight = new double[vCount];
            final double[] vPremulR = singleGradient ? null : new double[vCount];
            final double[] vPremulG = singleGradient ? null : new double[vCount];
            final double[] vPremulB = singleGradient ? null : new double[vCount];

            for (int v = 0; v < vCount; v++) {
                if ((v & 1023) == 0) {
                    McpWeightOverlayRenderer.checkCancelled(cancellationCheck);
                }
                final Map<Integer, Double> vw = mw.weightsAt(v);
                if (vw == null || vw.isEmpty()) {
                    continue;
                }
                if (singleGradient) {
                    vWeight[v] = clamp01(vw.getOrDefault(0, 0.0));
                } else {
                    double wSum = 0.0;
                    double rSum = 0.0;
                    double gSum = 0.0;
                    double bSum = 0.0;
                    for (Map.Entry<Integer, Double> e : vw.entrySet()) {
                        final int srcIdx = e.getKey();
                        final double w = e.getValue();
                        if (srcIdx >= 0 && srcIdx < paletteSize && w > 0.0 && w >= minThreshold) {
                            wSum += w;
                            rSum += w * palR[srcIdx];
                            gSum += w * palG[srcIdx];
                            bSum += w * palB[srcIdx];
                        }
                    }
                    vWeight[v] = wSum;
                    vPremulR[v] = rSum;
                    vPremulG[v] = gSum;
                    vPremulB[v] = bSum;
                }
            }

            final double[] sx = pm.sx();
            final double[] sy = pm.sy();
            int triCount = 0;
            for (int t = 0; t + 2 < indices.length && shadedPixels < pixelBudget; t += 3) {
                if ((triCount++ & 63) == 0) {
                    McpWeightOverlayRenderer.checkCancelled(cancellationCheck);
                }
                final int i0 = indices[t];
                final int i1 = indices[t + 1];
                final int i2 = indices[t + 2];
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vCount || i1 >= vCount || i2 >= vCount) {
                    continue;
                }
                final double wt0 = vWeight[i0];
                final double wt1 = vWeight[i1];
                final double wt2 = vWeight[i2];
                if ((!(wt0 > 0.0) && !(wt1 > 0.0) && !(wt2 > 0.0))
                        || (wt0 < minThreshold && wt1 < minThreshold && wt2 < minThreshold)) {
                    continue;
                }

                final double x0 = sx[i0];
                final double y0 = sy[i0];
                final double x1 = sx[i1];
                final double y1 = sy[i1];
                final double x2 = sx[i2];
                final double y2 = sy[i2];
                final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
                if (!Double.isFinite(area) || Math.abs(area) < McpWeightOverlayRenderer.MIN_AREA_EPSILON) {
                    continue;
                }
                final double triMinX = Math.min(x0, Math.min(x1, x2));
                final double triMaxX = Math.max(x0, Math.max(x1, x2));
                final double triMinY = Math.min(y0, Math.min(y1, y2));
                final double triMaxY = Math.max(y0, Math.max(y1, y2));
                if (triMaxX < 0 || triMinX > width - 1 || triMaxY < 0 || triMinY > height - 1) {
                    continue;
                }

                final int minPx = clampInt((int) Math.floor(triMinX), 0, width - 1);
                final int maxPx = clampInt((int) Math.ceil(triMaxX), 0, width - 1);
                final int minPy = clampInt((int) Math.floor(triMinY), 0, height - 1);
                final int maxPy = clampInt((int) Math.ceil(triMaxY), 0, height - 1);
                final double invArea = 1.0 / area;

                for (int py = minPy; py <= maxPy && shadedPixels < pixelBudget; py++) {
                    if ((py & 15) == 0) {
                        McpWeightOverlayRenderer.checkCancelled(cancellationCheck);
                    }
                    final double sampleY = py + 0.5;
                    final int rowOffset = py * width;
                    for (int px = minPx; px <= maxPx && shadedPixels < pixelBudget; px++) {
                        final double sampleX = px + 0.5;
                        final double b0 = edgeFunction(x1, y1, x2, y2, sampleX, sampleY) * invArea;
                        if (b0 < -McpWeightOverlayRenderer.MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double b1 = edgeFunction(x2, y2, x0, y0, sampleX, sampleY) * invArea;
                        if (b1 < -McpWeightOverlayRenderer.MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double b2 = 1.0 - b0 - b1;
                        if (b2 < -McpWeightOverlayRenderer.MIN_AREA_EPSILON) {
                            continue;
                        }

                        final double interpWeight = b0 * wt0 + b1 * wt1 + b2 * wt2;
                        if (!(interpWeight > 0.0) || interpWeight < minThreshold) {
                            continue;
                        }

                        final double srcR;
                        final double srcG;
                        final double srcB;
                        final double srcA;
                        if (singleGradient) {
                            final double clamped = clamp01(interpWeight);
                            final double[] rgb = singleGradientRgb(clamped);
                            srcR = rgb[0];
                            srcG = rgb[1];
                            srcB = rgb[2];
                            srcA = overlayOpacity * (0.35 + 0.65 * clamped);
                        } else {
                            final double invW = 1.0 / interpWeight;
                            srcR = clamp01((b0 * vPremulR[i0] + b1 * vPremulR[i1] + b2 * vPremulR[i2]) * invW);
                            srcG = clamp01((b0 * vPremulG[i0] + b1 * vPremulG[i1] + b2 * vPremulG[i2]) * invW);
                            srcB = clamp01((b0 * vPremulB[i0] + b1 * vPremulB[i1] + b2 * vPremulB[i2]) * invW);
                            srcA = overlayOpacity * clamp01(interpWeight);
                        }

                        final int idx = rowOffset + px;
                        pixels[idx] = blendSourceOver(pixels[idx], srcR, srcG, srcB, srcA);
                        shadedPixels++;
                    }
                }
            }
        }

        image.setRGB(0, 0, width, height, pixels, 0, width);
    }

    /**
     * Draws multi-sector per-vertex weight pie charts with dark circular outlines at exact
     * projected vertex pixel coordinates {@code (sx[i], sy[i])}.
     */
    static void drawWeightPies(
            final BufferedImage image,
            final List<McpMeshRasterizer.ProjectedInspectMesh> meshes,
            final McpWeightOverlayRenderer.PreparedWeights prepared,
            final boolean targetOnly,
            final Runnable cancellationCheck) {
        if (prepared.palette.isEmpty() || prepared.positiveVertexCount == 0) {
            prepared.renderedPieCount = 0;
            return;
        }

        final int width = image.getWidth();
        final int height = image.getHeight();
        final double radius = prepared.config.pieRadiusPx();
        final double minThreshold = prepared.config.minWeight();
        final boolean singleGradient = McpWeightOverlayRenderer.MODE_SINGLE_GRADIENT.equals(prepared.mode);

        // Collect all in-viewport candidate vertices deterministically before applying stride/budget.
        final List<PieCandidate> candidates = new ArrayList<>();
        for (McpMeshRasterizer.ProjectedInspectMesh pm : meshes) {
            McpWeightOverlayRenderer.checkCancelled(cancellationCheck);
            if (targetOnly && !pm.mesh().isTarget()) {
                continue;
            }
            final McpWeightOverlayRenderer.MeshVertexWeights mw =
                    prepared.weightsByMeshId.get(pm.mesh().renderMesh().id());
            if (mw == null) {
                continue;
            }
            final double[] sx = pm.sx();
            final double[] sy = pm.sy();
            for (int v = 0; v < pm.vertexCount(); v++) {
                if ((v & 1023) == 0) {
                    McpWeightOverlayRenderer.checkCancelled(cancellationCheck);
                }
                final double vx = sx[v];
                final double vy = sy[v];
                if (!Double.isFinite(vx)
                        || !Double.isFinite(vy)
                        || vx < -radius
                        || vx > width + radius
                        || vy < -radius
                        || vy > height + radius) {
                    continue;
                }
                final Map<Integer, Double> vw = mw.weightsAt(v);
                if (vw == null || vw.isEmpty()) {
                    continue;
                }
                final List<PieSlice> slices = collectSlices(vw, prepared.palette.size(), minThreshold, singleGradient);
                if (!slices.isEmpty()) {
                    candidates.add(new PieCandidate(vx, vy, slices));
                }
            }
        }

        if (candidates.isEmpty()) {
            prepared.renderedPieCount = 0;
            return;
        }

        final int requestedStride = Math.max(1, prepared.config.pieStride());
        final int maxPies = Math.min(McpWeightOverlayRenderer.MAX_PIE_VERTICES_LIMIT, prepared.config.maxPieVertices());
        if (maxPies <= 0) {
            prepared.renderedPieCount = 0;
            return;
        }
        final int effectiveStride =
                Math.max(requestedStride, (int) Math.ceil((double) candidates.size() / (double) maxPies));
        prepared.sampledPieStride = effectiveStride;

        final Color[] paletteColors = new Color[prepared.palette.size()];
        for (int i = 0; i < prepared.palette.size(); i++) {
            final McpWeightOverlayRenderer.PaletteEntry e = prepared.palette.get(i);
            paletteColors[i] = new Color(e.r(), e.g(), e.b(), 235);
        }

        int drawn = 0;
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            final double diameter = radius * 2.0;
            final BasicStroke outlineStroke = new BasicStroke(McpWeightOverlayRenderer.PIE_OUTLINE_STROKE);
            for (int idx = 0; idx < candidates.size() && drawn < maxPies; idx += effectiveStride) {
                if ((drawn & 63) == 0) {
                    McpWeightOverlayRenderer.checkCancelled(cancellationCheck);
                }
                final PieCandidate c = candidates.get(idx);
                final double x = c.vx - radius;
                final double y = c.vy - radius;
                double total = 0.0;
                for (PieSlice s : c.slices) {
                    total += s.weight;
                }
                if (total <= 0.0) {
                    continue;
                }
                if (c.slices.size() == 1) {
                    g.setColor(paletteColors[c.slices.get(0).sourceIndex]);
                    g.fill(new Ellipse2D.Double(x, y, diameter, diameter));
                } else {
                    double startAngle = 90.0;
                    for (int sIdx = 0; sIdx < c.slices.size(); sIdx++) {
                        final PieSlice slice = c.slices.get(sIdx);
                        final double sweep = (sIdx == c.slices.size() - 1)
                                ? (90.0 - 360.0 - startAngle)
                                : -(slice.weight / total) * 360.0;
                        g.setColor(paletteColors[slice.sourceIndex]);
                        g.fill(new Arc2D.Double(x, y, diameter, diameter, startAngle, sweep, Arc2D.PIE));
                        startAngle += sweep;
                    }
                }
                g.setStroke(outlineStroke);
                g.setColor(McpWeightOverlayRenderer.PIE_OUTLINE_COLOR);
                g.draw(new Ellipse2D.Double(x, y, diameter, diameter));
                drawn++;
            }
        } finally {
            g.dispose();
        }
        prepared.renderedPieCount = drawn;
    }

    /**
     * Maps a normalized scalar weight in {@code [0, 1]} to a smooth blue-cyan-green-yellow-red RGB
     * tuple in {@code [0, 1]}.
     *
     * @param weight scalar weight in {@code [0, 1]}
     * @return 3-element {@code {r, g, b}} array
     */
    static double[] singleGradientRgb(final double weight) {
        final double w = clamp01(weight);
        final double r;
        final double g;
        final double b;
        if (w < 0.25) {
            final double t = w / 0.25;
            r = 0.12 * (1.0 - t) + 0.05 * t;
            g = 0.35 * (1.0 - t) + 0.75 * t;
            b = 0.92 * (1.0 - t) + 0.92 * t;
        } else if (w < 0.5) {
            final double t = (w - 0.25) / 0.25;
            r = 0.05 * (1.0 - t) + 0.20 * t;
            g = 0.75 * (1.0 - t) + 0.85 * t;
            b = 0.92 * (1.0 - t) + 0.32 * t;
        } else if (w < 0.75) {
            final double t = (w - 0.5) / 0.25;
            r = 0.20 * (1.0 - t) + 0.98 * t;
            g = 0.85 * (1.0 - t) + 0.78 * t;
            b = 0.32 * (1.0 - t) + 0.08 * t;
        } else {
            final double t = (w - 0.75) / 0.25;
            r = 0.98 * (1.0 - t) + 0.92 * t;
            g = 0.78 * (1.0 - t) + 0.16 * t;
            b = 0.08 * (1.0 - t) + 0.14 * t;
        }
        return new double[] {r, g, b};
    }

    private static List<PieSlice> collectSlices(
            final Map<Integer, Double> vw,
            final int paletteSize,
            final double minThreshold,
            final boolean singleGradient) {
        final List<PieSlice> slices = new ArrayList<>();
        if (singleGradient) {
            final Double w = vw.get(0);
            if (w != null && w > 0.0 && w >= minThreshold) {
                slices.add(new PieSlice(0, w));
            }
            return slices;
        }
        for (Map.Entry<Integer, Double> e : vw.entrySet()) {
            final int srcIdx = e.getKey();
            final double w = e.getValue();
            if (srcIdx >= 0 && srcIdx < paletteSize && w > 0.0 && w >= minThreshold) {
                slices.add(new PieSlice(srcIdx, w));
            }
        }
        return slices;
    }

    static int registerSource(
            final List<McpWeightOverlayRenderer.PaletteEntry> palette,
            final Map<String, Integer> sourceIndexByKey,
            final String sourceId,
            final String name,
            final String kind) {
        final String key = kind + ":" + sourceId;
        final Integer existing = sourceIndexByKey.get(key);
        if (existing != null) {
            return existing;
        }
        final int idx = palette.size();
        final int rgb = McpWeightOverlayRenderer.SOURCE_PALETTE[idx % McpWeightOverlayRenderer.SOURCE_PALETTE.length];
        palette.add(new McpWeightOverlayRenderer.PaletteEntry(
                sourceId, name, kind, (rgb >>> 16) & 0xFF, (rgb >>> 8) & 0xFF, rgb & 0xFF));
        sourceIndexByKey.put(key, idx);
        return idx;
    }

    static int blendSourceOver(
            final int dstArgb, final double srcR, final double srcG, final double srcB, final double srcA) {
        final double dstA = ((dstArgb >>> 24) & 0xFF) / 255.0;
        if (dstA <= 0.0) {
            return (clampByte(srcA * 255.0) << 24)
                    | (clampByte(srcR * 255.0) << 16)
                    | (clampByte(srcG * 255.0) << 8)
                    | clampByte(srcB * 255.0);
        }
        final double dstR = ((dstArgb >>> 16) & 0xFF) / 255.0;
        final double dstG = ((dstArgb >>> 8) & 0xFF) / 255.0;
        final double dstB = (dstArgb & 0xFF) / 255.0;
        final double outA = srcA + dstA * (1.0 - srcA);
        if (outA <= 1.0e-5) {
            return 0;
        }
        final double outR = (srcR * srcA + dstR * dstA * (1.0 - srcA)) / outA;
        final double outG = (srcG * srcA + dstG * dstA * (1.0 - srcA)) / outA;
        final double outB = (srcB * srcA + dstB * dstA * (1.0 - srcA)) / outA;
        return (clampByte(outA * 255.0) << 24)
                | (clampByte(outR * 255.0) << 16)
                | (clampByte(outG * 255.0) << 8)
                | clampByte(outB * 255.0);
    }

    static double edgeFunction(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    static double clamp01(final double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    static int clampByte(final double value) {
        return clampInt((int) Math.round(value), 0, 255);
    }

    static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }

    private record PieSlice(int sourceIndex, double weight) {}

    private record PieCandidate(double vx, double vy, List<PieSlice> slices) {}
}
