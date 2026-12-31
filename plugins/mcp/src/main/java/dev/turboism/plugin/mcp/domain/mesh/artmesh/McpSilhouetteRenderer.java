package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CropRect;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.BasicStroke;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Stateless PNG renderer producing tight-cropped ArtMesh silhouettes and optional full-body
 * locating thumbnails for multimodal semantic mesh planning.
 */
public final class McpSilhouetteRenderer {

    public static final int MIN_SILHOUETTE_DIM = 64;
    public static final int MAX_SILHOUETTE_DIM = 1024;
    public static final int DEFAULT_SILHOUETTE_DIM = 512;
    public static final int MIN_BODY_OVERVIEW_DIM = 128;
    public static final int MAX_BODY_OVERVIEW_DIM = 768;
    public static final int DEFAULT_BODY_OVERVIEW_DIM = 384;
    public static final int DEFAULT_SILHOUETTE_PADDING_PX = 12;
    public static final int MAX_SILHOUETTE_PADDING_PX = 128;

    private static final int BODY_OVERVIEW_PADDING_PX = 12;
    private static final int TRIANGLE_STRIDE = 3;
    private static final float WIREFRAME_STROKE_PX = 1.0F;
    private static final int VERTEX_DOT_DIAMETER = 3;
    private static final int VERTEX_DOT_RADIUS = 1;
    private static final java.awt.Color WIREFRAME_EDGE_COLOR = new java.awt.Color(0, 229, 255, 210);
    private static final java.awt.Color WIREFRAME_VERTEX_COLOR = new java.awt.Color(255, 235, 59, 255);
    private static final java.awt.Color TARGET_BOX_OUTLINE_COLOR = new java.awt.Color(229, 57, 53, 245);
    private static final java.awt.Color TARGET_BOX_HALO_COLOR = new java.awt.Color(255, 255, 255, 200);
    private static final float TARGET_BOX_STROKE_PX = 2.5F;
    private static final float TARGET_BOX_HALO_PX = 4.5F;
    private static final int TARGET_BOX_INFLATE_PX = 2;

    private McpSilhouetteRenderer() {}

    /** Encoded silhouette PNG metadata. */
    record RenderedPng(int width, int height, String pngBase64) {}

    /** Full-body locating thumbnail metadata with normalized target bounds in {@code [0, 1]^2}. */
    record BodyOverview(int width, int height, String pngBase64, Map<String, Object> targetBoundsNormalized) {}

    /**
     * Renders the isolated Level 1 cropped silhouette into a bounded high-definition PNG.
     *
     * @param context isolated cropped alpha context
     * @param existing current ArtMesh geometry used when {@code overlayCurrentMesh} is enabled
     * @param maxDimension upper bound on output width or height in pixels
     * @param overlayCurrentMesh whether to draw the existing mesh wireframe over the silhouette
     * @return encoded PNG dimensions and Base64 payload
     */
    static RenderedPng renderCroppedSilhouette(
            final CroppedAlphaContext context,
            final ArtMeshGeometry existing,
            final int maxDimension,
            final boolean overlayCurrentMesh) {
        final int cropW = context.width();
        final int cropH = context.height();
        final BufferedImage raw = new BufferedImage(cropW, cropH, BufferedImage.TYPE_INT_ARGB);
        raw.setRGB(0, 0, cropW, cropH, context.cropArgb(), 0, cropW);

        final int longest = Math.max(cropW, cropH);
        final double scale = longest > maxDimension ? (double) maxDimension / longest : 1.0;
        final int outW = Math.max(1, (int) Math.round(cropW * scale));
        final int outH = Math.max(1, (int) Math.round(cropH * scale));
        final BufferedImage output;
        if (outW == cropW && outH == cropH) {
            output = raw;
        } else {
            output = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g = output.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(raw, 0, 0, outW, outH, null);
            } finally {
                g.dispose();
                raw.flush();
            }
        }
        if (overlayCurrentMesh) {
            drawWireframeOverlay(output, context.frames(), existing, (double) outW / cropW, (double) outH / cropH);
        }
        return encode(output);
    }

    /**
     * Renders a full-body software composite of visible model drawables with a vivid red bounding
     * box around {@code target}.
     *
     * @param model active Cubism model
     * @param target highlighted target ArtMesh
     * @param maxDimension upper bound on thumbnail width or height in pixels
     * @return encoded overview thumbnail and normalized target location, or {@code null} when no
     *     drawable carries renderable geometry and pixels
     */
    static BodyOverview renderBodyOverview(final CubismModel model, final Drawable target, final int maxDimension) {
        return renderBodyOverview(model, Set.of(target.id().value()), maxDimension);
    }

    /**
     * Renders a full-body software composite of visible model drawables with vivid red bounding
     * boxes around every target ArtMesh in {@code targetIds}.
     *
     * @param model active Cubism model
     * @param targetIds highlighted target ArtMesh identifiers
     * @param maxDimension upper bound on thumbnail width or height in pixels
     * @return encoded overview thumbnail and normalized union bounds of highlighted targets, or
     *     {@code null} when no drawable carries renderable geometry and pixels
     */
    static BodyOverview renderBodyOverview(
            final CubismModel model, final Set<String> targetIds, final int maxDimension) {
        return renderBodyOverview(snapshotBodyOverviewMeshes(model, targetIds), targetIds, maxDimension);
    }

    /**
     * Captures copied {@link McpMeshRasterizer.RenderMesh} inputs for all visible model drawables
     * plus any explicitly targeted drawables so body-overview rasterization can run off the EDT.
     *
     * @param model active Cubism model (must be read on the EDT)
     * @param targetIds candidate target ArtMesh identifiers that must be included even when hidden
     * @return immutable list of copied render meshes
     */
    static List<McpMeshRasterizer.RenderMesh> snapshotBodyOverviewMeshes(
            final CubismModel model, final Set<String> targetIds) {
        return snapshotBodyOverviewMeshes(model, targetIds, new McpTexturePixelBatch(model));
    }

    static List<McpMeshRasterizer.RenderMesh> snapshotBodyOverviewMeshes(
            final CubismModel model, final Set<String> targetIds, final McpTexturePixelBatch textureBatch) {
        final List<Drawable> allDrawables = model.drawables().all();
        final List<McpMeshRasterizer.RenderMesh> meshes = new ArrayList<>(allDrawables.size());
        for (int index = 0; index < allDrawables.size(); index++) {
            final Drawable drawable = allDrawables.get(index);
            final boolean isTarget = targetIds.contains(drawable.id().value());
            final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
            final float opacity = Math.max(0.0F, Math.min(1.0F, safeCall(drawable::getOpacity, 1.0F)));
            if (!isTarget && (!visible || opacity <= 0.0F)) {
                continue;
            }
            final Optional<TexturePixels> pixels =
                    textureBatch.pixelsOf(drawable, () -> safeCall(drawable::texturePixels, Optional.empty()));
            if (pixels.isEmpty()) {
                continue;
            }
            final McpMeshRasterizer.RenderMesh mesh = toRenderMesh(drawable, index, pixels.get(), opacity, visible);
            if (mesh != null) {
                meshes.add(mesh);
            }
        }
        return List.copyOf(meshes);
    }

    /**
     * Renders a full-body software composite from pre-copied {@link McpMeshRasterizer.RenderMesh}
     * snapshots with vivid red bounding boxes around every target ArtMesh in {@code targetIds}.
     *
     * <p>Pure off-EDT compute: never touches {@link CubismModel} or {@link Drawable}.</p>
     *
     * @param snapshotMeshes pre-copied render meshes captured on the EDT
     * @param targetIds highlighted target ArtMesh identifiers
     * @param maxDimension upper bound on thumbnail width or height in pixels
     * @return encoded overview thumbnail and normalized union bounds of highlighted targets, or
     *     {@code null} when no mesh is renderable
     */
    static BodyOverview renderBodyOverview(
            final List<McpMeshRasterizer.RenderMesh> snapshotMeshes,
            final Set<String> targetIds,
            final int maxDimension) {
        final List<McpMeshRasterizer.RenderMesh> meshes = new ArrayList<>(snapshotMeshes.size());
        for (final McpMeshRasterizer.RenderMesh mesh : snapshotMeshes) {
            final boolean isTarget = targetIds.contains(mesh.id());
            if (!isTarget && (!mesh.visibleInHierarchy() || mesh.opacity() <= 0.0F)) {
                continue;
            }
            meshes.add(mesh);
        }
        if (meshes.isEmpty()) {
            return null;
        }
        meshes.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));

        final McpMeshRasterizer.CompositeResult composite =
                McpMeshRasterizer.rasterizeDeformedMeshes(meshes, maxDimension, BODY_OVERVIEW_PADDING_PX, false);
        final BufferedImage image = composite.image();
        final int outW = image.getWidth();
        final int outH = image.getHeight();
        int unionMinX = Integer.MAX_VALUE;
        int unionMinY = Integer.MAX_VALUE;
        int unionMaxX = Integer.MIN_VALUE;
        int unionMaxY = Integer.MIN_VALUE;
        for (final McpMeshRasterizer.RenderedMeshInfo info : composite.meshes()) {
            if (targetIds.contains(info.id()) && info.pixelBounds() != null) {
                final McpMeshRasterizer.PixelBounds box = info.pixelBounds();
                drawRedHighlightBox(image, box);
                unionMinX = Math.min(unionMinX, box.x());
                unionMinY = Math.min(unionMinY, box.y());
                unionMaxX = Math.max(unionMaxX, box.x() + box.width());
                unionMaxY = Math.max(unionMaxY, box.y() + box.height());
            }
        }
        Map<String, Object> normalizedBounds = null;
        if (unionMinX < unionMaxX && unionMinY < unionMaxY) {
            final Map<String, Object> boundsMap = new LinkedHashMap<>();
            boundsMap.put("minX", (double) unionMinX / outW);
            boundsMap.put("minY", (double) unionMinY / outH);
            boundsMap.put("maxX", (double) unionMaxX / outW);
            boundsMap.put("maxY", (double) unionMaxY / outH);
            normalizedBounds = Map.copyOf(boundsMap);
        }
        final RenderedPng encoded = encode(image);
        return new BodyOverview(encoded.width(), encoded.height(), encoded.pngBase64(), normalizedBounds);
    }

    private static void drawWireframeOverlay(
            final BufferedImage image,
            final CoordinateFrames frames,
            final ArtMeshGeometry existing,
            final double scaleX,
            final double scaleY) {
        final CropRect crop = frames.cropRect();
        final List<Point2> uvs = existing.uvs();
        final List<Integer> indices = existing.triangleIndices();
        final int count = uvs.size();
        final int[] px = new int[count];
        final int[] py = new int[count];
        for (int i = 0; i < count; i++) {
            final Point2 raster =
                    frames.uvToRasterPixel(uvs.get(i).x(), uvs.get(i).y());
            px[i] = (int) Math.round((raster.x() - crop.x()) * scaleX);
            py[i] = (int) Math.round((raster.y() - crop.y()) * scaleY);
        }
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(WIREFRAME_STROKE_PX));
            g.setColor(WIREFRAME_EDGE_COLOR);
            for (int i = 0; i + 2 < indices.size(); i += TRIANGLE_STRIDE) {
                final int a = indices.get(i);
                final int b = indices.get(i + 1);
                final int c = indices.get(i + 2);
                g.drawLine(px[a], py[a], px[b], py[b]);
                g.drawLine(px[b], py[b], px[c], py[c]);
                g.drawLine(px[c], py[c], px[a], py[a]);
            }
            g.setColor(WIREFRAME_VERTEX_COLOR);
            for (int i = 0; i < count; i++) {
                g.fillOval(
                        px[i] - VERTEX_DOT_RADIUS, py[i] - VERTEX_DOT_RADIUS, VERTEX_DOT_DIAMETER, VERTEX_DOT_DIAMETER);
            }
        } finally {
            g.dispose();
        }
    }

    private static void drawRedHighlightBox(final BufferedImage image, final McpMeshRasterizer.PixelBounds box) {
        final int x = Math.max(0, box.x() - TARGET_BOX_INFLATE_PX);
        final int y = Math.max(0, box.y() - TARGET_BOX_INFLATE_PX);
        final int w = Math.min(image.getWidth() - 1 - x, box.width() + TARGET_BOX_INFLATE_PX * 2);
        final int h = Math.min(image.getHeight() - 1 - y, box.height() + TARGET_BOX_INFLATE_PX * 2);
        if (w <= 0 || h <= 0) {
            return;
        }
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(TARGET_BOX_HALO_PX));
            g.setColor(TARGET_BOX_HALO_COLOR);
            g.drawRect(x, y, w, h);
            g.setStroke(new BasicStroke(TARGET_BOX_STROKE_PX));
            g.setColor(TARGET_BOX_OUTLINE_COLOR);
            g.drawRect(x, y, w, h);
        } finally {
            g.dispose();
        }
    }

    private static McpMeshRasterizer.RenderMesh toRenderMesh(
            final Drawable drawable,
            final int stableOrder,
            final TexturePixels pixels,
            final float opacity,
            final boolean visible) {
        float[] positions = safeFloatSequence(drawable::vertexPositions);
        float[] uvs = safeFloatSequence(drawable::vertexUvs);
        int[] indices = safeIntSequence(drawable::indices);
        if (positions.length < 6 || uvs.length < 6 || indices.length < TRIANGLE_STRIDE) {
            final ArtMeshGeometry geom = safeCall(drawable::geometry, null);
            if (geom == null
                    || geom.positions().size() < 3
                    || geom.triangleIndices().size() < TRIANGLE_STRIDE) {
                return null;
            }
            positions = flattenPoints(geom.positions());
            uvs = flattenPoints(geom.uvs());
            indices = toIntArray(geom.triangleIndices());
        }
        final String parentId = safeCall(drawable::parentDeformerId, Optional.empty())
                .map(Object::toString)
                .orElse(null);
        final int drawOrder = safeCall(drawable::drawOrder, 0);
        final BlendMode blendMode = safeCall(drawable::blendMode, BlendMode.NORMAL);
        final Color multiply = safeCall(drawable::multiplyColor, null);
        final Color screen = safeCall(drawable::screenColor, null);
        return new McpMeshRasterizer.RenderMesh(
                drawable.id().value(),
                safeCall(drawable::name, drawable.id().value()),
                parentId,
                drawOrder,
                stableOrder,
                opacity,
                visible,
                positions,
                uvs,
                indices,
                pixels,
                blendMode,
                multiply,
                screen);
    }

    private static RenderedPng encode(final BufferedImage image) {
        final int w = image.getWidth();
        final int h = image.getHeight();
        try {
            final byte[] png = McpMeshRasterizer.encodePng(image, McpArtMeshTextureInspector.MAX_PNG_BYTES);
            return new RenderedPng(w, h, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to encode silhouette PNG", failure);
        } finally {
            image.flush();
        }
    }

    private static float[] flattenPoints(final List<Point2> points) {
        final float[] out = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            out[i * 2] = points.get(i).x();
            out[i * 2 + 1] = points.get(i).y();
        }
        return out;
    }

    private static int[] toIntArray(final List<Integer> values) {
        final int[] out = new int[values.size()];
        for (int i = 0; i < values.size(); i++) {
            out[i] = values.get(i);
        }
        return out;
    }

    private static float[] safeFloatSequence(final Supplier<FloatSequence> reader) {
        try {
            final FloatSequence seq = reader.get();
            final float[] out = new float[seq.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = seq.get(i);
            }
            return out;
        } catch (RuntimeException ignored) {
            return new float[0];
        }
    }

    private static int[] safeIntSequence(final Supplier<IntSequence> reader) {
        try {
            final IntSequence seq = reader.get();
            final int[] out = new int[seq.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = seq.get(i);
            }
            return out;
        } catch (RuntimeException ignored) {
            return new int[0];
        }
    }

    private static <T> T safeCall(final Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value == null ? fallback : value;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}
