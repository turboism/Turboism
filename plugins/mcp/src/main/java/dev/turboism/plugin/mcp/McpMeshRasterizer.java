package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Stateless software rasterizer and image scaler for MCP visual inspection tools.
 *
 * <p>Operates strictly on copied pixel arrays and evaluated mesh geometry without touching
 * native host state, GPU contexts, or Undo history.</p>
 */
final class McpMeshRasterizer {

    static final int MAX_DIMENSION = 1024;
    static final int MAX_PADDING = 64;
    static final int MAX_PNG_BYTES = McpRenderDomain.MAX_PNG_BYTES;

    private static final double MIN_AREA_EPSILON = 1.0e-7;
    private static final double MIN_EXTENT_EPSILON = 1.0e-5;
    private static final double CHANNEL_SCALE = 255.0;
    private static final int ALPHA_SHIFT = 24;
    private static final int RED_SHIFT = 16;
    private static final int GREEN_SHIFT = 8;
    private static final int CHANNEL_MASK = 0xFF;
    private static final int OPAQUE_ALPHA = 255;
    private static final float OVERLAY_STROKE_WIDTH = 1.5F;
    private static final int OVERLAY_FONT_SIZE = 11;
    private static final int OVERLAY_LABEL_PAD_X = 3;
    private static final int OVERLAY_LABEL_PAD_Y = 2;
    private static final int OVERLAY_BG_ALPHA = 185;
    private static final int OVERLAY_BORDER_ALPHA = 220;
    private static final int[] OVERLAY_PALETTE = {
        0xE53935, 0x1E88E5, 0x43A047, 0xFB8C00, 0x8E24AA, 0x00ACC1, 0xD81B60, 0xF4511E
    };

    private McpMeshRasterizer() {}

    /** Integer pixel rectangle in top-left-origin image coordinates. */
    record PixelBounds(int x, int y, int width, int height) {
        Map<String, Object> toMap() {
            return Map.of("x", x, "y", y, "width", width, "height", height);
        }
    }

    /** Immutable evaluated mesh input required for read-only software rasterization. */
    record RenderMesh(
            String id,
            String name,
            String parentDeformerId,
            int drawOrder,
            int stableOrder,
            float opacity,
            boolean visibleInHierarchy,
            float[] positions,
            float[] uvs,
            int[] indices,
            TexturePixels pixels,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor) {}

    /** Single rendered mesh summary with its projected bounds inside the output image. */
    record RenderedMeshInfo(
            String id,
            String name,
            String parentDeformerId,
            int drawOrder,
            float opacity,
            boolean visibleInHierarchy,
            PixelBounds pixelBounds,
            Integer overlayIndex) {
        Map<String, Object> toMap() {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", id);
            row.put("name", name);
            row.put("parentDeformerId", parentDeformerId);
            row.put("drawOrder", drawOrder);
            row.put("opacity", (double) opacity);
            row.put("visibleInHierarchy", visibleInHierarchy);
            row.put("pixelBounds", pixelBounds == null ? null : pixelBounds.toMap());
            if (overlayIndex != null) {
                row.put("overlayIndex", overlayIndex);
            }
            return row;
        }
    }

    /** Result of a software-rasterized ArtMesh or Deformer composite image. */
    record CompositeResult(
            BufferedImage image, Map<String, Object> modelToPixelTransform, List<RenderedMeshInfo> meshes) {}

    /** Computes the clamped pixel bounding box of a mesh's UVs inside its texture raster. */
    static PixelBounds uvPixelBounds(final TexturePixels pixels, final float[] uvs) {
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
        final int x0 = clampInt((int) Math.floor(minX), 0, pixels.width() - 1);
        final int y0 = clampInt((int) Math.floor(minY), 0, pixels.height() - 1);
        final int x1 = clampInt((int) Math.ceil(maxX), x0 + 1, pixels.width());
        final int y1 = clampInt((int) Math.ceil(maxY), y0 + 1, pixels.height());
        return new PixelBounds(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0));
    }

    /**
     * Renders one ArtMesh's texture region into a bounded PNG-ready image.
     *
     * <p>When {@code maskToMesh} is true and triangles exist, pixels outside the mesh triangles
     * remain transparent so adjacent atlas tiles never pollute the preview.</p>
     */
    static BufferedImage rasterizeArtMeshTexture(
            final TexturePixels pixels,
            final float[] uvs,
            final int[] indices,
            final boolean maskToMesh,
            final int maxDimension,
            final int padding) {
        final PixelBounds bounds = uvPixelBounds(pixels, uvs);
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
     */
    static CompositeResult rasterizeDeformedMeshes(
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
                            mesh.screenColor());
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
            drawBoundsOverlay(out, renderedInfos);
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

    /**
     * Composites evaluated ArtMeshes in draw-order into a fixed viewport of {@code fullWidth} x
     * {@code fullHeight} pixels, returning the cropped sub-region defined by {@code crop}.
     *
     * <p>Uses a caller-supplied model-space viewport rectangle so every pose in a multi-pose grid
     * or interpolation scan shares an identical model-to-pixel projection.</p>
     */
    static BufferedImage rasterizeToViewport(
            final List<RenderMesh> meshes,
            final int fullWidth,
            final int fullHeight,
            final McpRenderDomain.Crop crop,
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
        final int[] canvas = new int[outWidth * outHeight];

        for (RenderMesh mesh : meshes) {
            if (!mesh.visibleInHierarchy() || mesh.pixels() == null || mesh.opacity() <= 0.0F) {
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
                        mesh.screenColor());
            }
        }

        final BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, outWidth, outHeight, canvas, 0, outWidth);
        return out;
    }

    /** Scales an ARGB raster to fit within {@code maxDimension} while preserving aspect ratio. */
    static BufferedImage scaleRaster(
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

    /** Draws numbered bounding boxes on top of an atlas or deformer preview image. */
    static void drawRectOverlays(final BufferedImage image, final List<PixelBounds> boxes) {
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

    /** Encodes a buffered image as PNG and enforces the MCP byte budget. */
    static byte[] encodePng(final BufferedImage image, final int maxBytes) throws IOException {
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

    private static void drawBoundsOverlay(final BufferedImage image, final List<RenderedMeshInfo> infos) {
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
        final int rgb = OVERLAY_PALETTE[(index - 1) % OVERLAY_PALETTE.length];
        final java.awt.Color border = new java.awt.Color(
                (rgb >> RED_SHIFT) & CHANNEL_MASK,
                (rgb >> GREEN_SHIFT) & CHANNEL_MASK,
                rgb & CHANNEL_MASK,
                OVERLAY_BORDER_ALPHA);
        final java.awt.Color bg = new java.awt.Color(
                (rgb >> RED_SHIFT) & CHANNEL_MASK,
                (rgb >> GREEN_SHIFT) & CHANNEL_MASK,
                rgb & CHANNEL_MASK,
                OVERLAY_BG_ALPHA);
        g.setColor(border);
        g.drawRect(box.x(), box.y(), Math.max(1, box.width() - 1), Math.max(1, box.height() - 1));
        final String label = "#" + index;
        final int textW = fm.stringWidth(label);
        final int textH = fm.getAscent();
        final int pillW = textW + OVERLAY_LABEL_PAD_X * 2;
        final int pillH = textH + OVERLAY_LABEL_PAD_Y * 2;
        final int lx = clampInt(box.x(), 0, Math.max(0, imageWidth - pillW));
        final int ly = clampInt(box.y(), 0, Math.max(0, imageHeight - pillH));
        g.setColor(bg);
        g.fillRect(lx, ly, pillW, pillH);
        g.setColor(java.awt.Color.WHITE);
        g.drawString(label, lx + OVERLAY_LABEL_PAD_X, ly + OVERLAY_LABEL_PAD_Y + textH - 1);
    }

    private static void rasterizeTriangle(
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
        final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
        if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
            return;
        }
        final int minPx = clampInt((int) Math.floor(Math.min(x0, Math.min(x1, x2))), 0, canvasWidth - 1);
        final int maxPx = clampInt((int) Math.ceil(Math.max(x0, Math.max(x1, x2))), 0, canvasWidth - 1);
        final int minPy = clampInt((int) Math.floor(Math.min(y0, Math.min(y1, y2))), 0, canvasHeight - 1);
        final int maxPy = clampInt((int) Math.ceil(Math.max(y0, Math.max(y1, y2))), 0, canvasHeight - 1);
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
            final int rowOffset = py * canvasWidth;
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
                canvas[rowOffset + px] = compositePixel(canvas[rowOffset + px], srcR, srcG, srcB, srcA, blendMode);
            }
        }
    }

    private static int sampleBilinear(final TexturePixels pixels, final double tx, final double ty) {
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

    private static double edgeFunction(
            final double ax, final double ay, final double bx, final double by, final double px, final double py) {
        return (px - ax) * (by - ay) - (py - ay) * (bx - ax);
    }

    private static double clamp01(final double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static int clampByte(final double value) {
        return clampInt((int) Math.round(value), 0, OPAQUE_ALPHA);
    }

    private static int clampInt(final int value, final int min, final int max) {
        return Math.max(min, Math.min(max, value));
    }
}
