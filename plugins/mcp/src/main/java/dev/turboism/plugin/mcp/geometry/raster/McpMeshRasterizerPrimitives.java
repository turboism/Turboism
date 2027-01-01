package dev.turboism.plugin.mcp.geometry.raster;

import static dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterPickTypes.*;

import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Low-level triangle and ArtPath software rasterization primitives for {@link McpMeshRasterizer}. */
public final class McpMeshRasterizerPrimitives {

    static final double MIN_AREA_EPSILON = 1.0e-7;
    private static final double CHANNEL_SCALE = 255.0;
    private static final int ALPHA_SHIFT = 24;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final int CHANNEL_MASK = 0xFF;
    private static final int OPAQUE_ALPHA = 255;

    private McpMeshRasterizerPrimitives() {}

    /**
     * Renders one ArtMesh's texture region into a bounded PNG-ready image.
     *
     * <p>When {@code maskToMesh} is true and triangles exist, pixels outside the mesh triangles
     * remain transparent so adjacent atlas tiles never pollute the preview.</p>
     * @param pixels the pixels
     * @param uvs the uvs
     * @param indices the indices
     * @param maskToMesh the mask to mesh
     * @param maxDimension the max dimension
     * @param padding the padding
     * @return the result
     */
    public static BufferedImage rasterizeArtMeshTexture(
            final TexturePixels pixels,
            final float[] uvs,
            final int[] indices,
            final boolean maskToMesh,
            final int maxDimension,
            final int padding) {
        final PixelBounds bounds = McpMeshRasterizerViewport.uvPixelBounds(pixels, uvs);
        final int contentWidth = bounds.width();
        final int contentHeight = bounds.height();
        final int innerBudget = Math.max(1, maxDimension - padding * 2);
        final double scale = Math.min(1.0, (double) innerBudget / Math.max(contentWidth, contentHeight));
        final int scaledWidth = Math.max(1, (int) Math.round(contentWidth * scale));
        final int scaledHeight = Math.max(1, (int) Math.round(contentHeight * scale));
        final int outWidth = Math.min(maxDimension, scaledWidth + padding * 2);
        final int outHeight = Math.min(maxDimension, scaledHeight + padding * 2);

        if (maskToMesh && uvs != null && uvs.length >= 6 && indices != null && indices.length >= 3) {
            final int[] canvas = new int[outWidth * outHeight];
            final double[] mapped = new double[2];
            final double[] vx = new double[uvs.length / 2];
            final double[] vy = new double[uvs.length / 2];
            final double scaleX = (double) scaledWidth / contentWidth;
            final double scaleY = (double) scaledHeight / contentHeight;
            for (int v = 0; v < vx.length; v++) {
                pixels.uvToPixel(uvs[v * 2], uvs[v * 2 + 1], mapped);
                vx[v] = padding + (mapped[0] - bounds.x()) * scaleX;
                vy[v] = padding + (mapped[1] - bounds.y()) * scaleY;
            }
            for (int t = 0; t + 2 < indices.length; t += 3) {
                final int i0 = indices[t];
                final int i1 = indices[t + 1];
                final int i2 = indices[t + 2];
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vx.length || i1 >= vx.length || i2 >= vx.length) {
                    continue;
                }
                rasterizeTriangle(
                        canvas,
                        outWidth,
                        outHeight,
                        vx[i0],
                        vy[i0],
                        uvs[i0 * 2],
                        uvs[i0 * 2 + 1],
                        vx[i1],
                        vy[i1],
                        uvs[i1 * 2],
                        uvs[i1 * 2 + 1],
                        vx[i2],
                        vy[i2],
                        uvs[i2 * 2],
                        uvs[i2 * 2 + 1],
                        pixels,
                        1.0F,
                        BlendMode.NORMAL,
                        null,
                        null);
            }
            final BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);
            out.setRGB(0, 0, outWidth, outHeight, canvas, 0, outWidth);
            return out;
        }

        final BufferedImage crop = new BufferedImage(contentWidth, contentHeight, BufferedImage.TYPE_INT_ARGB);
        crop.setRGB(
                0,
                0,
                contentWidth,
                contentHeight,
                pixels.argb(),
                bounds.y() * pixels.width() + bounds.x(),
                pixels.width());
        final BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(crop, padding, padding, scaledWidth, scaledHeight, null);
        } finally {
            g.dispose();
            crop.flush();
        }
        return out;
    }

    /**
     * Composites one or more evaluated ArtMeshes in draw-order into a tight model-space frame.
     *
     * <p>Maps Cubism Editor evaluated coordinates (Y-down) into top-left pixel coordinates (Y-down)
     * with uniform scale and returns both the rendered image and each mesh's pixel bounding box.</p>
     * @param meshes the meshes
     * @param maxDimension the max dimension
     * @param padding the padding
     * @param showBounds the show bounds
     * @return the result
     */
    public static CompositeResult rasterizeDeformedMeshes(
            final List<RenderMesh> meshes, final int maxDimension, final int padding, final boolean showBounds) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (RenderMesh mesh : meshes) {
            final float[] pos = mesh.positions();
            for (int i = 0; i + 1 < pos.length; i += 2) {
                final double x = pos[i];
                final double y = pos[i + 1];
                if (!Double.isFinite(x) || !Double.isFinite(y)) {
                    continue;
                }
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minY)) {
            throw new IllegalStateException("No finite evaluated vertex positions are available for rendering");
        }
        final double modelWidth = Math.max(MIN_EXTENT_EPSILON, maxX - minX);
        final double modelHeight = Math.max(MIN_EXTENT_EPSILON, maxY - minY);
        final int innerBudget = Math.max(1, maxDimension - padding * 2);
        final double scale = innerBudget / Math.max(modelWidth, modelHeight);
        final int contentWidth = Math.max(1, (int) Math.round(modelWidth * scale));
        final int contentHeight = Math.max(1, (int) Math.round(modelHeight * scale));
        final int outWidth = Math.min(maxDimension, contentWidth + padding * 2);
        final int outHeight = Math.min(maxDimension, contentHeight + padding * 2);
        final double offsetX = (outWidth - modelWidth * scale) * 0.5;
        final double offsetY = (outHeight - modelHeight * scale) * 0.5;

        final int[] canvas = new int[outWidth * outHeight];
        final Map<String, RenderMesh> meshesById = new HashMap<>(meshes.size());
        for (RenderMesh mesh : meshes) {
            meshesById.putIfAbsent(mesh.id(), mesh);
        }
        final McpClippingMaskBuffer maskBuffer =
                new McpClippingMaskBuffer(outWidth, outHeight, scale, offsetX, offsetY, minX, minY, meshesById);
        final List<RenderedMeshInfo> renderedInfos = new ArrayList<>(meshes.size());

        int overlayCounter = 0;
        for (RenderMesh mesh : meshes) {
            final float[] pos = mesh.positions();
            final float[] uvs = mesh.uvs();
            final int[] indices = mesh.indices();
            final int vertexCount = Math.min(pos.length, uvs.length) / 2;
            final double[] sx = new double[vertexCount];
            final double[] sy = new double[vertexCount];
            double meshMinX = Double.POSITIVE_INFINITY;
            double meshMinY = Double.POSITIVE_INFINITY;
            double meshMaxX = Double.NEGATIVE_INFINITY;
            double meshMaxY = Double.NEGATIVE_INFINITY;
            for (int v = 0; v < vertexCount; v++) {
                final double px = offsetX + (pos[v * 2] - minX) * scale;
                final double py = offsetY + (pos[v * 2 + 1] - minY) * scale;
                sx[v] = px;
                sy[v] = py;
                if (Double.isFinite(px) && Double.isFinite(py)) {
                    meshMinX = Math.min(meshMinX, px);
                    meshMinY = Math.min(meshMinY, py);
                    meshMaxX = Math.max(meshMaxX, px);
                    meshMaxY = Math.max(meshMaxY, py);
                }
            }
            if (mesh.pixels() != null && mesh.opacity() > 0.0F && indices.length >= 3) {
                final McpClippingMaskBuffer.MaskLayer maskLayer = maskBuffer.resolveMaskAlpha(mesh.maskIds());
                for (int t = 0; t + 2 < indices.length; t += 3) {
                    final int i0 = indices[t];
                    final int i1 = indices[t + 1];
                    final int i2 = indices[t + 2];
                    if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                        continue;
                    }
                    rasterizeTriangle(
                            canvas,
                            outWidth,
                            outHeight,
                            sx[i0],
                            sy[i0],
                            uvs[i0 * 2],
                            uvs[i0 * 2 + 1],
                            sx[i1],
                            sy[i1],
                            uvs[i1 * 2],
                            uvs[i1 * 2 + 1],
                            sx[i2],
                            sy[i2],
                            uvs[i2 * 2],
                            uvs[i2 * 2 + 1],
                            mesh.pixels(),
                            mesh.opacity(),
                            mesh.blendMode(),
                            mesh.multiplyColor(),
                            mesh.screenColor(),
                            maskLayer,
                            mesh.invertedMask());
                }
            }
            PixelBounds meshBounds = null;
            if (Double.isFinite(meshMinX) && Double.isFinite(meshMinY)) {
                final int bx0 = clampInt((int) Math.floor(meshMinX), 0, outWidth - 1);
                final int by0 = clampInt((int) Math.floor(meshMinY), 0, outHeight - 1);
                final int bx1 = clampInt((int) Math.ceil(meshMaxX), bx0 + 1, outWidth);
                final int by1 = clampInt((int) Math.ceil(meshMaxY), by0 + 1, outHeight);
                meshBounds = new PixelBounds(bx0, by0, Math.max(1, bx1 - bx0), Math.max(1, by1 - by0));
            }
            final Integer overlayIdx = showBounds && meshBounds != null ? ++overlayCounter : null;
            renderedInfos.add(new RenderedMeshInfo(
                    mesh.id(),
                    mesh.name(),
                    mesh.parentDeformerId(),
                    mesh.drawOrder(),
                    mesh.opacity(),
                    mesh.visibleInHierarchy(),
                    meshBounds,
                    overlayIdx));
        }

        final BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, outWidth, outHeight, canvas, 0, outWidth);
        if (showBounds) {
            McpMeshRasterizerInspectOverlay.drawBoundsOverlay(out, renderedInfos);
        }

        final Map<String, Object> transform = new LinkedHashMap<>();
        transform.put("scale", scale);
        transform.put("offsetX", offsetX);
        transform.put("offsetY", offsetY);
        transform.put("minModelX", minX);
        transform.put("maxModelX", maxX);
        transform.put("minModelY", minY);
        transform.put("maxModelY", maxY);
        transform.put(
                "formula", "px = offsetX + (modelX - minModelX) * scale; py = offsetY + (modelY - minModelY) * scale");
        return new CompositeResult(out, Map.copyOf(transform), List.copyOf(renderedInfos));
    }

    static void rasterizeArtPath(
            final int[] canvas,
            final int canvasWidth,
            final int canvasHeight,
            final RenderArtPath path,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY,
            final McpClippingMaskBuffer.MaskLayer maskLayer,
            final boolean invertedMask) {
        rasterizeArtPathToRegion(
                canvas,
                0,
                0,
                canvasWidth,
                canvasHeight,
                path,
                scale,
                offsetX,
                offsetY,
                minModelX,
                minModelY,
                maskLayer,
                invertedMask);
    }

    static double[] rasterizeArtPathToRegion(
            final int[] targetBuffer,
            final int regionLeft,
            final int regionTop,
            final int regionWidth,
            final int regionHeight,
            final RenderArtPath path,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY,
            final McpClippingMaskBuffer.MaskLayer maskLayer,
            final boolean invertedMask) {
        final List<ArtPathPoint> controlPoints = path.points();
        if (controlPoints.size() < 2 || regionWidth <= 0 || regionHeight <= 0) {
            return null;
        }
        final List<StrokeSample> samples = buildArtPathSamples(
                controlPoints, path.closed(), path.curveType(), scale, offsetX, offsetY, minModelX, minModelY);
        if (samples.size() < 2) {
            return null;
        }

        double minPxD = Double.POSITIVE_INFINITY;
        double minPyD = Double.POSITIVE_INFINITY;
        double maxPxD = Double.NEGATIVE_INFINITY;
        double maxPyD = Double.NEGATIVE_INFINITY;
        for (StrokeSample s : samples) {
            final double pad = s.radiusPx() + 1.0;
            minPxD = Math.min(minPxD, s.x() - pad);
            minPyD = Math.min(minPyD, s.y() - pad);
            maxPxD = Math.max(maxPxD, s.x() + pad);
            maxPyD = Math.max(maxPyD, s.y() + pad);
        }
        final int regionMaxX = regionLeft + regionWidth - 1;
        final int regionMaxY = regionTop + regionHeight - 1;
        if (!Double.isFinite(minPxD)
                || !Double.isFinite(minPyD)
                || maxPxD < regionLeft
                || minPxD > regionMaxX
                || maxPyD < regionTop
                || minPyD > regionMaxY) {
            return null;
        }
        final int bx0 = clampInt((int) Math.floor(minPxD), regionLeft, regionMaxX);
        final int by0 = clampInt((int) Math.floor(minPyD), regionTop, regionMaxY);
        final int bx1 = clampInt((int) Math.ceil(maxPxD), regionLeft, regionMaxX);
        final int by1 = clampInt((int) Math.ceil(maxPyD), regionTop, regionMaxY);
        if (bx1 < bx0 || by1 < by0) {
            return null;
        }
        final int bw = bx1 - bx0 + 1;
        final int bh = by1 - by0 + 1;
        final float[] covBuf = new float[bw * bh];
        final int[] rgbBuf = new int[bw * bh];

        for (int i = 0; i + 1 < samples.size(); i++) {
            final StrokeSample a = samples.get(i);
            final StrokeSample b = samples.get(i + 1);
            final double segPad = Math.max(a.radiusPx(), b.radiusPx()) + 1.0;
            final int sx0 = clampInt((int) Math.floor(Math.min(a.x(), b.x()) - segPad), bx0, bx1);
            final int sy0 = clampInt((int) Math.floor(Math.min(a.y(), b.y()) - segPad), by0, by1);
            final int sx1 = clampInt((int) Math.ceil(Math.max(a.x(), b.x()) + segPad), bx0, bx1);
            final int sy1 = clampInt((int) Math.ceil(Math.max(a.y(), b.y()) + segPad), by0, by1);
            final double dx = b.x() - a.x();
            final double dy = b.y() - a.y();
            final double lenSq = dx * dx + dy * dy;

            for (int py = sy0; py <= sy1; py++) {
                final double sampleY = py + 0.5;
                final int localRow = (py - by0) * bw;
                for (int px = sx0; px <= sx1; px++) {
                    final double sampleX = px + 0.5;
                    final double t = lenSq <= MIN_AREA_EPSILON
                            ? 0.0
                            : clamp01(((sampleX - a.x()) * dx + (sampleY - a.y()) * dy) / lenSq);
                    final double cx = a.x() + dx * t;
                    final double cy = a.y() + dy * t;
                    final double dist = Math.hypot(sampleX - cx, sampleY - cy);
                    final double radius = a.radiusPx() + (b.radiusPx() - a.radiusPx()) * t;
                    final double edgeCov = clamp01(radius + 0.5 - dist);
                    if (edgeCov <= 0.0) {
                        continue;
                    }
                    final float segAlpha = (float) (edgeCov * (a.alpha() + (b.alpha() - a.alpha()) * t));
                    final int localIdx = localRow + (px - bx0);
                    if (segAlpha > covBuf[localIdx]) {
                        covBuf[localIdx] = segAlpha;
                        final int cr = clampByte((a.r() + (b.r() - a.r()) * t) * CHANNEL_SCALE);
                        final int cg = clampByte((a.g() + (b.g() - a.g()) * t) * CHANNEL_SCALE);
                        final int cb = clampByte((a.b() + (b.b() - a.b()) * t) * CHANNEL_SCALE);
                        rgbBuf[localIdx] = (cr << RED_SHIFT) | (cg << GREEN_SHIFT) | cb;
                    }
                }
            }
        }

        final float mulR =
                path.multiplyColor() == null ? 1.0F : path.multiplyColor().red();
        final float mulG =
                path.multiplyColor() == null ? 1.0F : path.multiplyColor().green();
        final float mulB =
                path.multiplyColor() == null ? 1.0F : path.multiplyColor().blue();
        final float scrR =
                path.screenColor() == null ? 0.0F : path.screenColor().red();
        final float scrG =
                path.screenColor() == null ? 0.0F : path.screenColor().green();
        final float scrB =
                path.screenColor() == null ? 0.0F : path.screenColor().blue();
        final boolean hasColorMod =
                mulR != 1.0F || mulG != 1.0F || mulB != 1.0F || scrR != 0.0F || scrG != 0.0F || scrB != 0.0F;

        for (int py = by0; py <= by1; py++) {
            final int localRow = (py - by0) * bw;
            final int targetRow = (py - regionTop) * regionWidth;
            for (int px = bx0; px <= bx1; px++) {
                final int localIdx = localRow + (px - bx0);
                final float cov = covBuf[localIdx];
                if (cov <= 0.0F) {
                    continue;
                }
                double srcA = cov * path.opacity();
                if (maskLayer != null) {
                    final double maskCov = maskLayer.sampleAlpha(px, py) / CHANNEL_SCALE;
                    srcA *= invertedMask ? (1.0 - maskCov) : maskCov;
                }
                if (srcA <= 0.0) {
                    continue;
                }
                final int rgb = rgbBuf[localIdx];
                double srcR = ((rgb >>> RED_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                double srcG = ((rgb >>> GREEN_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                double srcB = (rgb & CHANNEL_MASK) / CHANNEL_SCALE;
                if (hasColorMod) {
                    srcR = clamp01(srcR * mulR + scrR - srcR * mulR * scrR);
                    srcG = clamp01(srcG * mulG + scrG - srcG * mulG * scrG);
                    srcB = clamp01(srcB * mulB + scrB - srcB * mulB * scrB);
                }
                final int targetIdx = targetRow + (px - regionLeft);
                targetBuffer[targetIdx] =
                        compositePixel(targetBuffer[targetIdx], srcR, srcG, srcB, srcA, path.blendMode());
            }
        }
        return new double[] {minPxD, minPyD, maxPxD, maxPyD};
    }

    private record StrokeSample(double x, double y, double radiusPx, double r, double g, double b, double alpha) {}

    private static List<StrokeSample> buildArtPathSamples(
            final List<ArtPathPoint> pts,
            final boolean closed,
            final String curveType,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY) {
        final int n = pts.size();
        final boolean linearOnly = n <= 2
                || (curveType != null
                        && curveType.toLowerCase(java.util.Locale.ROOT).contains("linear"));
        final int segCount = closed ? n : n - 1;
        final int stepsPerSeg = linearOnly ? 1 : 8;
        final List<StrokeSample> out = new ArrayList<>(segCount * stepsPerSeg + 1);

        for (int seg = 0; seg < segCount; seg++) {
            final ArtPathPoint p1 = pts.get(seg);
            final ArtPathPoint p2 = pts.get((seg + 1) % n);
            final boolean sharpSeg = linearOnly || (p1.corner() && p2.corner());
            final ArtPathPoint p0;
            final ArtPathPoint p3;
            if (sharpSeg) {
                p0 = p1;
                p3 = p2;
            } else {
                p0 = p1.corner() ? p1 : (seg == 0 ? (closed ? pts.get(n - 1) : p1) : pts.get(seg - 1));
                p3 = p2.corner() ? p2 : (seg + 2 < n ? pts.get(seg + 2) : (closed ? pts.get((seg + 2) % n) : p2));
            }
            final int subSteps = sharpSeg ? 1 : stepsPerSeg;
            for (int step = 0; step < subSteps; step++) {
                final double t = (double) step / subSteps;
                out.add(sampleArtPathSegment(
                        p0, p1, p2, p3, t, sharpSeg, scale, offsetX, offsetY, minModelX, minModelY));
            }
        }
        final ArtPathPoint last = closed ? pts.get(0) : pts.get(n - 1);
        out.add(toStrokeSample(last, scale, offsetX, offsetY, minModelX, minModelY));
        return out;
    }

    private static StrokeSample sampleArtPathSegment(
            final ArtPathPoint p0,
            final ArtPathPoint p1,
            final ArtPathPoint p2,
            final ArtPathPoint p3,
            final double t,
            final boolean linear,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY) {
        final double mx;
        final double my;
        if (linear) {
            mx = p1.position().x() + (p2.position().x() - p1.position().x()) * t;
            my = p1.position().y() + (p2.position().y() - p1.position().y()) * t;
        } else {
            final double t2 = t * t;
            final double t3 = t2 * t;
            mx = 0.5
                    * ((2.0 * p1.position().x())
                            + (-p0.position().x() + p2.position().x()) * t
                            + (2.0 * p0.position().x()
                                            - 5.0 * p1.position().x()
                                            + 4.0 * p2.position().x()
                                            - p3.position().x())
                                    * t2
                            + (-p0.position().x()
                                            + 3.0 * p1.position().x()
                                            - 3.0 * p2.position().x()
                                            + p3.position().x())
                                    * t3);
            my = 0.5
                    * ((2.0 * p1.position().y())
                            + (-p0.position().y() + p2.position().y()) * t
                            + (2.0 * p0.position().y()
                                            - 5.0 * p1.position().y()
                                            + 4.0 * p2.position().y()
                                            - p3.position().y())
                                    * t2
                            + (-p0.position().y()
                                            + 3.0 * p1.position().y()
                                            - 3.0 * p2.position().y()
                                            + p3.position().y())
                                    * t3);
        }
        final double width = p1.width() + (p2.width() - p1.width()) * t;
        final double opacity = clamp01(p1.opacity() + (p2.opacity() - p1.opacity()) * t);
        final double r =
                clamp01(p1.color().red() + (p2.color().red() - p1.color().red()) * t);
        final double g =
                clamp01(p1.color().green() + (p2.color().green() - p1.color().green()) * t);
        final double b =
                clamp01(p1.color().blue() + (p2.color().blue() - p1.color().blue()) * t);
        final double a =
                clamp01(p1.color().alpha() + (p2.color().alpha() - p1.color().alpha()) * t) * opacity;
        final double px = offsetX + (mx - minModelX) * scale;
        final double py = offsetY + (my - minModelY) * scale;
        final double radiusPx = Math.max(0.5, width * 0.5 * scale);
        return new StrokeSample(px, py, radiusPx, r, g, b, a);
    }

    private static StrokeSample toStrokeSample(
            final ArtPathPoint p,
            final double scale,
            final double offsetX,
            final double offsetY,
            final double minModelX,
            final double minModelY) {
        final double px = offsetX + (p.position().x() - minModelX) * scale;
        final double py = offsetY + (p.position().y() - minModelY) * scale;
        final double radiusPx = Math.max(0.5, p.width() * 0.5 * scale);
        return new StrokeSample(
                px,
                py,
                radiusPx,
                clamp01(p.color().red()),
                clamp01(p.color().green()),
                clamp01(p.color().blue()),
                clamp01(p.color().alpha()) * clamp01(p.opacity()));
    }

    static void rasterizeTriangle(
            final int[] canvas,
            final int canvasWidth,
            final int canvasHeight,
            final double x0,
            final double y0,
            final double u0,
            final double v0,
            final double x1,
            final double y1,
            final double u1,
            final double v1,
            final double x2,
            final double y2,
            final double u2,
            final double v2,
            final TexturePixels pixels,
            final float opacity,
            final BlendMode blendMode,
            final Color multiplyColor,
            final Color screenColor) {
        rasterizeTriangle(
                canvas,
                canvasWidth,
                canvasHeight,
                x0,
                y0,
                u0,
                v0,
                x1,
                y1,
                u1,
                v1,
                x2,
                y2,
                u2,
                v2,
                pixels,
                opacity,
                blendMode,
                multiplyColor,
                screenColor,
                null,
                false);
    }

    static void rasterizeTriangle(
            final int[] canvas,
            final int canvasWidth,
            final int canvasHeight,
            final double x0,
            final double y0,
            final double u0,
            final double v0,
            final double x1,
            final double y1,
            final double u1,
            final double v1,
            final double x2,
            final double y2,
            final double u2,
            final double v2,
            final TexturePixels pixels,
            final float opacity,
            final BlendMode blendMode,
            final Color multiplyColor,
            final Color screenColor,
            final McpClippingMaskBuffer.MaskLayer maskLayer,
            final boolean invertedMask) {
        rasterizeTriangleToRegion(
                canvas,
                0,
                0,
                canvasWidth,
                canvasHeight,
                x0,
                y0,
                u0,
                v0,
                x1,
                y1,
                u1,
                v1,
                x2,
                y2,
                u2,
                v2,
                pixels,
                opacity,
                blendMode,
                multiplyColor,
                screenColor,
                maskLayer,
                invertedMask);
    }

    static void rasterizeTriangleToRegion(
            final int[] targetBuffer,
            final int regionLeft,
            final int regionTop,
            final int regionWidth,
            final int regionHeight,
            final double x0,
            final double y0,
            final double u0,
            final double v0,
            final double x1,
            final double y1,
            final double u1,
            final double v1,
            final double x2,
            final double y2,
            final double u2,
            final double v2,
            final TexturePixels pixels,
            final float opacity,
            final BlendMode blendMode,
            final Color multiplyColor,
            final Color screenColor,
            final McpClippingMaskBuffer.MaskLayer maskLayer,
            final boolean invertedMask) {
        if (regionWidth <= 0 || regionHeight <= 0) {
            return;
        }
        final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
        if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
            return;
        }
        final double triMinX = Math.min(x0, Math.min(x1, x2));
        final double triMaxX = Math.max(x0, Math.max(x1, x2));
        final double triMinY = Math.min(y0, Math.min(y1, y2));
        final double triMaxY = Math.max(y0, Math.max(y1, y2));
        final int regionMaxX = regionLeft + regionWidth - 1;
        final int regionMaxY = regionTop + regionHeight - 1;
        if (triMaxX < regionLeft || triMinX > regionMaxX || triMaxY < regionTop || triMinY > regionMaxY) {
            return;
        }
        final int minPx = clampInt((int) Math.floor(triMinX), regionLeft, regionMaxX);
        final int maxPx = clampInt((int) Math.ceil(triMaxX), regionLeft, regionMaxX);
        final int minPy = clampInt((int) Math.floor(triMinY), regionTop, regionMaxY);
        final int maxPy = clampInt((int) Math.ceil(triMaxY), regionTop, regionMaxY);
        final double invArea = 1.0 / area;
        final double[] texCoord = new double[2];
        final float mulR = multiplyColor == null ? 1.0F : multiplyColor.red();
        final float mulG = multiplyColor == null ? 1.0F : multiplyColor.green();
        final float mulB = multiplyColor == null ? 1.0F : multiplyColor.blue();
        final float scrR = screenColor == null ? 0.0F : screenColor.red();
        final float scrG = screenColor == null ? 0.0F : screenColor.green();
        final float scrB = screenColor == null ? 0.0F : screenColor.blue();
        final boolean hasColorMod =
                mulR != 1.0F || mulG != 1.0F || mulB != 1.0F || scrR != 0.0F || scrG != 0.0F || scrB != 0.0F;

        for (int py = minPy; py <= maxPy; py++) {
            final double sampleY = py + 0.5;
            final int rowOffset = (py - regionTop) * regionWidth;
            for (int px = minPx; px <= maxPx; px++) {
                final double sampleX = px + 0.5;
                final double w0 = edgeFunction(x1, y1, x2, y2, sampleX, sampleY) * invArea;
                if (w0 < -MIN_AREA_EPSILON) {
                    continue;
                }
                final double w1 = edgeFunction(x2, y2, x0, y0, sampleX, sampleY) * invArea;
                if (w1 < -MIN_AREA_EPSILON) {
                    continue;
                }
                final double w2 = 1.0 - w0 - w1;
                if (w2 < -MIN_AREA_EPSILON) {
                    continue;
                }
                final double u = w0 * u0 + w1 * u1 + w2 * u2;
                final double v = w0 * v0 + w1 * v1 + w2 * v2;
                pixels.uvToPixel(u, v, texCoord);
                final int sampled = sampleBilinear(pixels, texCoord[0], texCoord[1]);
                final int srcAInt = (sampled >>> ALPHA_SHIFT) & CHANNEL_MASK;
                if (srcAInt == 0) {
                    continue;
                }
                double srcA = (srcAInt / CHANNEL_SCALE) * opacity;
                if (maskLayer != null) {
                    final double maskCov = maskLayer.sampleAlpha(px, py) / CHANNEL_SCALE;
                    srcA *= invertedMask ? (1.0 - maskCov) : maskCov;
                }
                if (srcA <= 0.0) {
                    continue;
                }
                double srcR = ((sampled >>> RED_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                double srcG = ((sampled >>> GREEN_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                double srcB = (sampled & CHANNEL_MASK) / CHANNEL_SCALE;
                if (hasColorMod) {
                    srcR = clamp01(srcR * mulR + scrR - srcR * mulR * scrR);
                    srcG = clamp01(srcG * mulG + scrG - srcG * mulG * scrG);
                    srcB = clamp01(srcB * mulB + scrB - srcB * mulB * scrB);
                }
                final int targetIdx = rowOffset + (px - regionLeft);
                targetBuffer[targetIdx] = compositePixel(targetBuffer[targetIdx], srcR, srcG, srcB, srcA, blendMode);
            }
        }
    }

    static int sampleBilinear(final TexturePixels pixels, final double tx, final double ty) {
        final int w = pixels.width();
        final int h = pixels.height();
        if (tx < -0.5 || ty < -0.5 || tx >= w + 0.5 || ty >= h + 0.5) {
            return 0;
        }
        final double cx = Math.max(0.0, Math.min(w - 1.0, tx - 0.5));
        final double cy = Math.max(0.0, Math.min(h - 1.0, ty - 0.5));
        final int x0 = (int) Math.floor(cx);
        final int y0 = (int) Math.floor(cy);
        final int x1 = Math.min(w - 1, x0 + 1);
        final int y1 = Math.min(h - 1, y0 + 1);
        final double fx = cx - x0;
        final double fy = cy - y0;
        final int[] argb = pixels.argb();
        final int p00 = argb[y0 * w + x0];
        final int p10 = argb[y0 * w + x1];
        final int p01 = argb[y1 * w + x0];
        final int p11 = argb[y1 * w + x1];

        final double w00 = (1.0 - fx) * (1.0 - fy);
        final double w10 = fx * (1.0 - fy);
        final double w01 = (1.0 - fx) * fy;
        final double w11 = fx * fy;

        final double a00 = ((p00 >>> ALPHA_SHIFT) & CHANNEL_MASK) * w00;
        final double a10 = ((p10 >>> ALPHA_SHIFT) & CHANNEL_MASK) * w10;
        final double a01 = ((p01 >>> ALPHA_SHIFT) & CHANNEL_MASK) * w01;
        final double a11 = ((p11 >>> ALPHA_SHIFT) & CHANNEL_MASK) * w11;
        final double aSum = a00 + a10 + a01 + a11;
        if (aSum <= MIN_EXTENT_EPSILON) {
            return 0;
        }
        // Weight RGB channels by premultiplied alpha to avoid dark fringing on transparent edges.
        final double r = (((p00 >>> RED_SHIFT) & CHANNEL_MASK) * a00
                        + ((p10 >>> RED_SHIFT) & CHANNEL_MASK) * a10
                        + ((p01 >>> RED_SHIFT) & CHANNEL_MASK) * a01
                        + ((p11 >>> RED_SHIFT) & CHANNEL_MASK) * a11)
                / aSum;
        final double g = (((p00 >>> GREEN_SHIFT) & CHANNEL_MASK) * a00
                        + ((p10 >>> GREEN_SHIFT) & CHANNEL_MASK) * a10
                        + ((p01 >>> GREEN_SHIFT) & CHANNEL_MASK) * a01
                        + ((p11 >>> GREEN_SHIFT) & CHANNEL_MASK) * a11)
                / aSum;
        final double b = ((p00 & CHANNEL_MASK) * a00
                        + (p10 & CHANNEL_MASK) * a10
                        + (p01 & CHANNEL_MASK) * a01
                        + (p11 & CHANNEL_MASK) * a11)
                / aSum;
        return (clampByte(aSum) << ALPHA_SHIFT)
                | (clampByte(r) << RED_SHIFT)
                | (clampByte(g) << GREEN_SHIFT)
                | clampByte(b);
    }

    private static int compositePixel(
            final int dstArgb,
            final double srcR,
            final double srcG,
            final double srcB,
            final double srcA,
            final BlendMode blendMode) {
        final double dstA = ((dstArgb >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
        if (dstA <= 0.0 && blendMode != BlendMode.MULTIPLICATIVE) {
            return (clampByte(srcA * CHANNEL_SCALE) << ALPHA_SHIFT)
                    | (clampByte(srcR * CHANNEL_SCALE) << RED_SHIFT)
                    | (clampByte(srcG * CHANNEL_SCALE) << GREEN_SHIFT)
                    | clampByte(srcB * CHANNEL_SCALE);
        }
        final double dstR = ((dstArgb >>> RED_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
        final double dstG = ((dstArgb >>> GREEN_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
        final double dstB = (dstArgb & CHANNEL_MASK) / CHANNEL_SCALE;

        final double outA;
        final double outPremulR;
        final double outPremulG;
        final double outPremulB;
        if (blendMode == BlendMode.ADDITIVE) {
            outA = Math.min(1.0, srcA + dstA * (1.0 - srcA));
            outPremulR = Math.min(1.0, srcR * srcA + dstR * dstA);
            outPremulG = Math.min(1.0, srcG * srcA + dstG * dstA);
            outPremulB = Math.min(1.0, srcB * srcA + dstB * dstA);
        } else if (blendMode == BlendMode.MULTIPLICATIVE) {
            outA = srcA + dstA * (1.0 - srcA);
            outPremulR = srcR * dstR * srcA * dstA + srcR * srcA * (1.0 - dstA) + dstR * dstA * (1.0 - srcA);
            outPremulG = srcG * dstG * srcA * dstA + srcG * srcA * (1.0 - dstA) + dstG * dstA * (1.0 - srcA);
            outPremulB = srcB * dstB * srcA * dstA + srcB * srcA * (1.0 - dstA) + dstB * dstA * (1.0 - srcA);
        } else {
            outA = srcA + dstA * (1.0 - srcA);
            outPremulR = srcR * srcA + dstR * dstA * (1.0 - srcA);
            outPremulG = srcG * srcA + dstG * dstA * (1.0 - srcA);
            outPremulB = srcB * srcA + dstB * dstA * (1.0 - srcA);
        }
        if (outA <= MIN_EXTENT_EPSILON) {
            return 0;
        }
        return (clampByte(outA * CHANNEL_SCALE) << ALPHA_SHIFT)
                | (clampByte((outPremulR / outA) * CHANNEL_SCALE) << RED_SHIFT)
                | (clampByte((outPremulG / outA) * CHANNEL_SCALE) << GREEN_SHIFT)
                | clampByte((outPremulB / outA) * CHANNEL_SCALE);
    }

    static double edgeFunction(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    static double clamp01(final double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    static int clampByte(final double value) {
        return clampInt((int) Math.round(value), 0, OPAQUE_ALPHA);
    }

    static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }
}
