package dev.turboism.plugin.mcp.geometry.raster;

import static dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterPickTypes.*;

import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;

/** Viewport transform, ROI bounds, scaling, and PNG encoding helpers for {@link McpMeshRasterizer}. */
public final class McpMeshRasterizerViewport {

    private McpMeshRasterizerViewport() {}

    /**
     * Computes the clamped pixel bounding box of a mesh's UVs inside its texture raster.
     *
     * @param pixels the pixels
     * @param uvs the uvs
     * @return the result
     */
    public static PixelBounds uvPixelBounds(final TexturePixels pixels, final float[] uvs) {
        if (uvs == null || uvs.length < 2) {
            return new PixelBounds(0, 0, pixels.width(), pixels.height());
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        final double[] mapped = new double[2];
        for (int i = 0; i + 1 < uvs.length; i += 2) {
            final double u = uvs[i];
            final double v = uvs[i + 1];
            if (!Double.isFinite(u) || !Double.isFinite(v)) {
                continue;
            }
            pixels.uvToPixel(u, v, mapped);
            if (!Double.isFinite(mapped[0]) || !Double.isFinite(mapped[1])) {
                continue;
            }
            minX = Math.min(minX, mapped[0]);
            minY = Math.min(minY, mapped[1]);
            maxX = Math.max(maxX, mapped[0]);
            maxY = Math.max(maxY, mapped[1]);
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minY)) {
            return new PixelBounds(0, 0, pixels.width(), pixels.height());
        }
        final int x0 = McpMeshRasterizerPrimitives.clampInt((int) Math.floor(minX), 0, pixels.width() - 1);
        final int y0 = McpMeshRasterizerPrimitives.clampInt((int) Math.floor(minY), 0, pixels.height() - 1);
        final int x1 = McpMeshRasterizerPrimitives.clampInt((int) Math.ceil(maxX), x0 + 1, pixels.width());
        final int y1 = McpMeshRasterizerPrimitives.clampInt((int) Math.ceil(maxY), y0 + 1, pixels.height());
        return new PixelBounds(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0));
    }

    /**
     * Computes the exact reversible {@link ViewTransform} used by {@code McpMeshRasterizer#rasterizeToViewport}.
     *
     * @param fullWidth full viewport width in pixels before cropping
     * @param fullHeight full viewport height in pixels before cropping
     * @param crop pixel crop region inside the full viewport
     * @param minModelX minimum model-space X of the framed bounds
     * @param minModelY minimum model-space Y of the framed bounds
     * @param modelWidth model-space width of the framed bounds
     * @param modelHeight model-space height of the framed bounds
     * @return the reversible model-to-pixel transform covering the cropped output image
     */
    public static ViewTransform computeViewportTransform(
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop,
            final double minModelX,
            final double minModelY,
            final double modelWidth,
            final double modelHeight) {
        final double safeModelWidth = Math.max(MIN_EXTENT_EPSILON, modelWidth);
        final double safeModelHeight = Math.max(MIN_EXTENT_EPSILON, modelHeight);
        final double scale = Math.min(fullWidth / safeModelWidth, fullHeight / safeModelHeight);
        final double offsetX = (fullWidth - safeModelWidth * scale) * 0.5 - crop.x();
        final double offsetY = (fullHeight - safeModelHeight * scale) * 0.5 - crop.y();
        final int outWidth = crop.width();
        final int outHeight = crop.height();
        final double visMinX = minModelX - offsetX / scale;
        final double visMaxX = minModelX + (outWidth - offsetX) / scale;
        final double visMinY = minModelY - offsetY / scale;
        final double visMaxY = minModelY + (outHeight - offsetY) / scale;
        return new ViewTransform(
                scale,
                offsetX,
                offsetY,
                minModelX,
                minModelX + safeModelWidth,
                minModelY,
                minModelY + safeModelHeight,
                new ModelRoi(visMinX, visMinY, visMaxX, visMaxY),
                outWidth,
                outHeight);
    }

    /**
     * Copies ARGB pixels from a {@link BufferedImage} into a dense {@code int[]} array.
     *
     * @param image source image
     * @return dense ARGB pixel array of length {@code width * height}
     */
    public static int[] copyImageArgb(final BufferedImage image) {
        final int width = image.getWidth();
        final int height = image.getHeight();
        final int[] pixels = new int[width * height];
        image.getRGB(0, 0, width, height, pixels, 0, width);
        return pixels;
    }

    /**
     * Computes a tight model-space bounding box across evaluated meshes, optionally restricted to
     * {@code targetIds}.
     *
     * @param meshes evaluated meshes
     * @param targetIds optional set of target mesh IDs (null or empty includes all visible meshes)
     * @return the computed model-space ROI, or {@code null} if no finite vertices match
     */
    public static ModelRoi computeModelBounds(final List<RenderMesh> meshes, final Set<String> targetIds) {
        final boolean filterTargets = targetIds != null && !targetIds.isEmpty();
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (RenderMesh mesh : meshes) {
            if (filterTargets && !targetIds.contains(mesh.id())) {
                continue;
            }
            if (!filterTargets && (!mesh.visibleInHierarchy() || mesh.opacity() <= 0.0F)) {
                continue;
            }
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
        return Double.isFinite(minX) && Double.isFinite(minY) ? new ModelRoi(minX, minY, maxX, maxY) : null;
    }

    static ViewTransform computeViewTransform(
            final ModelRoi roi,
            final Integer explicitWidth,
            final Integer explicitHeight,
            final int maxDimension,
            final int paddingPx) {
        final double modelWidth = Math.max(MIN_EXTENT_EPSILON, roi.width());
        final double modelHeight = Math.max(MIN_EXTENT_EPSILON, roi.height());
        final int outWidth;
        final int outHeight;
        final double scale;
        if (explicitWidth != null && explicitHeight != null) {
            outWidth = explicitWidth;
            outHeight = explicitHeight;
            final int innerW = Math.max(1, outWidth - paddingPx * 2);
            final int innerH = Math.max(1, outHeight - paddingPx * 2);
            scale = Math.min(innerW / modelWidth, innerH / modelHeight);
        } else {
            final int innerBudget = Math.max(1, maxDimension - paddingPx * 2);
            scale = innerBudget / Math.max(modelWidth, modelHeight);
            final int contentWidth = Math.max(1, (int) Math.round(modelWidth * scale));
            final int contentHeight = Math.max(1, (int) Math.round(modelHeight * scale));
            outWidth = Math.min(maxDimension, contentWidth + paddingPx * 2);
            outHeight = Math.min(maxDimension, contentHeight + paddingPx * 2);
        }
        final double offsetX = (outWidth - modelWidth * scale) * 0.5;
        final double offsetY = (outHeight - modelHeight * scale) * 0.5;
        final double visMinX = roi.minX() - offsetX / scale;
        final double visMaxX = roi.minX() + (outWidth - offsetX) / scale;
        final double visMinY = roi.minY() - offsetY / scale;
        final double visMaxY = roi.minY() + (outHeight - offsetY) / scale;
        return new ViewTransform(
                scale,
                offsetX,
                offsetY,
                roi.minX(),
                roi.maxX(),
                roi.minY(),
                roi.maxY(),
                new ModelRoi(visMinX, visMinY, visMaxX, visMaxY),
                outWidth,
                outHeight);
    }

    static ModelRoi computeMeshBounds(final List<InspectMesh> meshes, final boolean targetsOnly) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (InspectMesh inspectMesh : meshes) {
            if (targetsOnly && !inspectMesh.isTarget()) {
                continue;
            }
            final float[] pos = inspectMesh.renderMesh().positions();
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
        return Double.isFinite(minX) && Double.isFinite(minY) ? new ModelRoi(minX, minY, maxX, maxY) : null;
    }

    static ModelRoi computeArtPathBounds(final List<RenderArtPath> artPaths) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (RenderArtPath path : artPaths) {
            if (!path.visibleInHierarchy() || path.opacity() <= 0.0F) {
                continue;
            }
            for (ArtPathPoint pt : path.points()) {
                final double x = pt.position().x();
                final double y = pt.position().y();
                if (!Double.isFinite(x) || !Double.isFinite(y)) {
                    continue;
                }
                final double halfW = pt.width() * 0.5;
                minX = Math.min(minX, x - halfW);
                maxX = Math.max(maxX, x + halfW);
                minY = Math.min(minY, y - halfW);
                maxY = Math.max(maxY, y + halfW);
            }
        }
        return Double.isFinite(minX) && Double.isFinite(minY) ? new ModelRoi(minX, minY, maxX, maxY) : null;
    }

    static ModelRoi computeDeformerBounds(final List<DeformerOverlayNode> deformers, final boolean targetsOnly) {
        double minX = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (DeformerOverlayNode node : deformers) {
            if (targetsOnly && !node.isTarget()) {
                continue;
            }
            if (node.controlPoints() != null) {
                for (int i = 0; i + 1 < node.controlPoints().length; i += 2) {
                    final double x = node.controlPoints()[i];
                    final double y = node.controlPoints()[i + 1];
                    if (Double.isFinite(x) && Double.isFinite(y)) {
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            if (node.originX() != null && node.originY() != null) {
                minX = Math.min(minX, node.originX());
                maxX = Math.max(maxX, node.originX());
                minY = Math.min(minY, node.originY());
                maxY = Math.max(maxY, node.originY());
            }
        }
        return Double.isFinite(minX) && Double.isFinite(minY) ? new ModelRoi(minX, minY, maxX, maxY) : null;
    }

    /**
     * Handles compute position aabb.
     *
     * @param positions the positions
     * @return the result
     */
    public static double[] computePositionAabb(final float[] positions) {
        if (positions == null || positions.length < 2) {
            return null;
        }
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i + 1 < positions.length; i += 2) {
            final double x = positions[i];
            final double y = positions[i + 1];
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                continue;
            }
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
        }
        return Double.isFinite(minX) ? new double[] {minX, minY, maxX, maxY} : null;
    }

    /**
     * Scales an ARGB raster to fit within {@code maxDimension} while preserving aspect ratio.
     *
     * @param argb the argb
     * @param srcWidth the src width
     * @param srcHeight the src height
     * @param maxDimension the max dimension
     * @return the result
     */
    public static BufferedImage scaleRaster(
            final int[] argb, final int srcWidth, final int srcHeight, final int maxDimension) {
        final double scale = Math.min(1.0, (double) maxDimension / Math.max(srcWidth, srcHeight));
        final int outWidth = Math.max(1, (int) Math.round(srcWidth * scale));
        final int outHeight = Math.max(1, (int) Math.round(srcHeight * scale));
        final BufferedImage src = new BufferedImage(srcWidth, srcHeight, BufferedImage.TYPE_INT_ARGB);
        src.setRGB(0, 0, srcWidth, srcHeight, argb, 0, srcWidth);
        if (outWidth == srcWidth && outHeight == srcHeight) {
            return src;
        }
        final BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, outWidth, outHeight, null);
        } finally {
            g.dispose();
            src.flush();
        }
        return out;
    }

    /**
     * Encodes a buffered image as PNG and enforces the MCP byte budget.
     *
     * @param image the image
     * @param maxBytes the max bytes
     * @return the result
     * @throws IOException if PNG encoding fails or exceeds the byte budget
     */
    public static byte[] encodePng(final BufferedImage image, final int maxBytes) throws IOException {
        final ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, "png", encoded)) {
                throw new IOException("PNG encoder unavailable");
            }
        } finally {
            image.flush();
        }
        final byte[] png = encoded.toByteArray();
        if (png.length > maxBytes) {
            throw new IllegalStateException("PNG byte budget exceeded; request smaller maxDimension");
        }
        return png;
    }

    static ViewportRenderResult rasterizeToViewportWithTransform(
            final List<RenderMesh> meshes,
            final List<RenderArtPath> artPaths,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop,
            final double minModelX,
            final double minModelY,
            final double modelWidth,
            final double modelHeight,
            final boolean includeHidden) {
        final ViewTransform transform =
                computeViewportTransform(fullWidth, fullHeight, crop, minModelX, minModelY, modelWidth, modelHeight);
        final double scale = transform.scale();
        final double offsetX = transform.offsetX();
        final double offsetY = transform.offsetY();
        final int outWidth = transform.imageWidth();
        final int outHeight = transform.imageHeight();
        final int[] canvas = new int[outWidth * outHeight];

        final Map<String, RenderMesh> meshesById = new HashMap<>(meshes.size());
        for (RenderMesh mesh : meshes) {
            meshesById.putIfAbsent(mesh.id(), mesh);
        }
        final McpClippingMaskBuffer maskBuffer = new McpClippingMaskBuffer(
                outWidth, outHeight, scale, offsetX, offsetY, minModelX, minModelY, meshesById);

        final List<DrawEntry> entries = new ArrayList<>(meshes.size() + artPaths.size());
        for (RenderMesh mesh : meshes) {
            entries.add(new DrawEntry(mesh.drawOrder(), 0, mesh.stableOrder(), mesh, null));
        }
        for (RenderArtPath path : artPaths) {
            entries.add(new DrawEntry(path.drawOrder(), 1, path.stableOrder(), null, path));
        }
        entries.sort(Comparator.comparingInt(DrawEntry::drawOrder)
                .thenComparingInt(DrawEntry::kindOrder)
                .thenComparingInt(DrawEntry::stableOrder));

        for (DrawEntry entry : entries) {
            if (entry.mesh() != null) {
                final RenderMesh mesh = entry.mesh();
                if ((!includeHidden && !mesh.visibleInHierarchy()) || mesh.pixels() == null || mesh.opacity() <= 0.0F) {
                    continue;
                }
                final float[] pos = mesh.positions();
                final float[] uvs = mesh.uvs();
                final int[] indices = mesh.indices();
                final int vertexCount = Math.min(pos.length, uvs.length) / 2;
                if (vertexCount < 3 || indices.length < 3) {
                    continue;
                }
                final double[] sx = new double[vertexCount];
                final double[] sy = new double[vertexCount];
                for (int v = 0; v < vertexCount; v++) {
                    sx[v] = offsetX + (pos[v * 2] - minModelX) * scale;
                    sy[v] = offsetY + (pos[v * 2 + 1] - minModelY) * scale;
                }
                final McpClippingMaskBuffer.MaskLayer maskLayer = maskBuffer.resolveMaskAlpha(mesh.maskIds());
                for (int t = 0; t + 2 < indices.length; t += 3) {
                    final int i0 = indices[t];
                    final int i1 = indices[t + 1];
                    final int i2 = indices[t + 2];
                    if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                        continue;
                    }
                    McpMeshRasterizerPrimitives.rasterizeTriangle(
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
            } else if (entry.artPath() != null) {
                final RenderArtPath path = entry.artPath();
                if ((!includeHidden && !path.visibleInHierarchy())
                        || path.opacity() <= 0.0F
                        || path.points().size() < 2) {
                    continue;
                }
                final McpClippingMaskBuffer.MaskLayer maskLayer = maskBuffer.resolveMaskAlpha(path.maskIds());
                McpMeshRasterizerPrimitives.rasterizeArtPath(
                        canvas,
                        outWidth,
                        outHeight,
                        path,
                        scale,
                        offsetX,
                        offsetY,
                        minModelX,
                        minModelY,
                        maskLayer,
                        path.invertedMask());
            }
        }

        final BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, outWidth, outHeight, canvas, 0, outWidth);
        return new ViewportRenderResult(out, transform, canvas);
    }

    private record DrawEntry(int drawOrder, int kindOrder, int stableOrder, RenderMesh mesh, RenderArtPath artPath) {}
}
