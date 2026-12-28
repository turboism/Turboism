package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stateless software rasterizer and image scaler for MCP visual inspection tools.
 *
 * <p>Operates strictly on copied pixel arrays and evaluated mesh geometry without touching
 * native host state, GPU contexts, or Undo history.</p>
 */
public final class McpMeshRasterizer {

    /** Cross-package constant or field for max dimension. */
    public static final int MAX_DIMENSION = 1024;
    /** Cross-package constant or field for max padding. */
    public static final int MAX_PADDING = 64;
    /** Cross-package constant or field for max png bytes. */
    public static final int MAX_PNG_BYTES = McpRenderGeometry.MAX_PNG_BYTES;

    static final double MIN_AREA_EPSILON = 1.0e-7;
    static final double MIN_EXTENT_EPSILON = 1.0e-5;
    static final double CHANNEL_SCALE = 255.0;
    static final int ALPHA_SHIFT = 24;
    static final int RED_SHIFT = 16;
    static final int GREEN_SHIFT = 8;
    static final int CHANNEL_MASK = 0xFF;
    static final int OPAQUE_ALPHA = 255;
    private static final float OVERLAY_STROKE_WIDTH = 1.5F;
    private static final int OVERLAY_FONT_SIZE = 11;
    private static final int OVERLAY_LABEL_PAD_X = 3;
    private static final int OVERLAY_LABEL_PAD_Y = 2;
    private static final int OVERLAY_BG_ALPHA = 185;
    private static final int OVERLAY_BORDER_ALPHA = 220;
    private static final int[] OVERLAY_PALETTE = {
        0xE53935, 0x1E88E5, 0x43A047, 0xFB8C00, 0x8E24AA, 0x00ACC1, 0xD81B60, 0xF4511E
    };
    private static final float WIREFRAME_TARGET_STROKE = 1.15F;
    private static final float WIREFRAME_CONTEXT_STROKE = 0.75F;
    private static final float DEFORMER_GRID_STROKE = 1.25F;
    private static final float DEFORMER_AXIS_STROKE = 2.0F;
    private static final double DEFORMER_PIVOT_RADIUS_PX = 5.0;
    private static final double DEFORMER_AXIS_BASE_PX = 24.0;
    private static final double DEFORMER_CONTROL_DOT_RADIUS_PX = 2.5;

    private McpMeshRasterizer() {}

    /** Integer pixel rectangle in top-left-origin image coordinates. */
    public record PixelBounds(int x, int y, int width, int height) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            return Map.of("x", x, "y", y, "width", width, "height", height);
        }
    }

    /** Immutable evaluated mesh input required for read-only software rasterization. */
    public record RenderMesh(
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
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask) {
        /**
         * Creates a new {@code RenderMesh} instance.
         *
         * @param id the id
         * @param name the name
         * @param parentDeformerId the parent deformer id
         * @param drawOrder the draw order
         * @param stableOrder the stable order
         * @param opacity the opacity
         * @param visibleInHierarchy the visible in hierarchy
         * @param positions the positions
         * @param uvs the uvs
         * @param indices the indices
         * @param pixels the pixels
         * @param blendMode the blend mode
         * @param multiplyColor the multiply color
         * @param screenColor the screen color
         * @param maskIds the mask ids
         * @param invertedMask the inverted mask
         */
        public RenderMesh {
            maskIds = maskIds == null ? List.of() : List.copyOf(maskIds);
        }

        /**
         * Creates a new {@code RenderMesh} instance.
         *
         * @param id the id
         * @param name the name
         * @param parentDeformerId the parent deformer id
         * @param drawOrder the draw order
         * @param stableOrder the stable order
         * @param opacity the opacity
         * @param visibleInHierarchy the visible in hierarchy
         * @param positions the positions
         * @param uvs the uvs
         * @param indices the indices
         * @param pixels the pixels
         * @param blendMode the blend mode
         * @param multiplyColor the multiply color
         * @param screenColor the screen color
         */
        public RenderMesh(
                final String id,
                final String name,
                final String parentDeformerId,
                final int drawOrder,
                final int stableOrder,
                final float opacity,
                final boolean visibleInHierarchy,
                final float[] positions,
                final float[] uvs,
                final int[] indices,
                final TexturePixels pixels,
                final BlendMode blendMode,
                final Color multiplyColor,
                final Color screenColor) {
            this(
                    id,
                    name,
                    parentDeformerId,
                    drawOrder,
                    stableOrder,
                    opacity,
                    visibleInHierarchy,
                    positions,
                    uvs,
                    indices,
                    pixels,
                    blendMode,
                    multiplyColor,
                    screenColor,
                    List.of(),
                    false);
        }
    }

    /** Immutable evaluated ArtPath stroke input required for read-only software rasterization. */
    public record RenderArtPath(
            String id,
            String name,
            String parentDeformerId,
            int drawOrder,
            int stableOrder,
            float opacity,
            boolean visibleInHierarchy,
            boolean closed,
            String curveType,
            List<ArtPathPoint> points,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask) {
        /**
         * Creates a new {@code RenderArtPath} instance.
         *
         * @param id the id
         * @param name the name
         * @param parentDeformerId the parent deformer id
         * @param drawOrder the draw order
         * @param stableOrder the stable order
         * @param opacity the opacity
         * @param visibleInHierarchy the visible in hierarchy
         * @param closed the closed
         * @param curveType the curve type
         * @param points the points
         * @param blendMode the blend mode
         * @param multiplyColor the multiply color
         * @param screenColor the screen color
         * @param maskIds the mask ids
         * @param invertedMask the inverted mask
         */
        public RenderArtPath {
            points = points == null ? List.of() : List.copyOf(points);
            maskIds = maskIds == null ? List.of() : List.copyOf(maskIds);
        }
    }

    /** Single rendered mesh summary with its projected bounds inside the output image. */
    public record RenderedMeshInfo(
            String id,
            String name,
            String parentDeformerId,
            int drawOrder,
            float opacity,
            boolean visibleInHierarchy,
            PixelBounds pixelBounds,
            Integer overlayIndex) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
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
    public record CompositeResult(
            BufferedImage image, Map<String, Object> modelToPixelTransform, List<RenderedMeshInfo> meshes) {}

    /** Model-space rectangular region of interest. */
    public record ModelRoi(double minX, double minY, double maxX, double maxY) {
        double width() {
            return maxX - minX;
        }

        double height() {
            return maxY - minY;
        }

        ModelRoi padded(final double paddingModel) {
            if (paddingModel <= 0.0) {
                return this;
            }
            return new ModelRoi(minX - paddingModel, minY - paddingModel, maxX + paddingModel, maxY + paddingModel);
        }

        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("minX", minX);
            out.put("minY", minY);
            out.put("maxX", maxX);
            out.put("maxY", maxY);
            return Map.copyOf(out);
        }
    }

    /** Exact reversible affine view mapping between model coordinates and top-left pixel coordinates. */
    public record ViewTransform(
            double scale,
            double offsetX,
            double offsetY,
            double minModelX,
            double maxModelX,
            double minModelY,
            double maxModelY,
            ModelRoi visibleRoi,
            int imageWidth,
            int imageHeight) {
        double modelToPixelX(final double modelX) {
            return offsetX + (modelX - minModelX) * scale;
        }

        double modelToPixelY(final double modelY) {
            return offsetY + (modelY - minModelY) * scale;
        }

        /**
         * Handles pixel to model x.
         *
         * @param px the px
         * @return the result
         */
        public double pixelToModelX(final double px) {
            return minModelX + (px - offsetX) / scale;
        }

        /**
         * Handles pixel to model y.
         *
         * @param py the py
         * @return the result
         */
        public double pixelToModelY(final double py) {
            return minModelY + (py - offsetY) / scale;
        }

        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> transform = new LinkedHashMap<>();
            transform.put("scale", scale);
            transform.put("offsetX", offsetX);
            transform.put("offsetY", offsetY);
            transform.put("minModelX", minModelX);
            transform.put("maxModelX", maxModelX);
            transform.put("minModelY", minModelY);
            transform.put("maxModelY", maxModelY);
            transform.put("visibleRoi", visibleRoi.toMap());
            transform.put("imageWidth", imageWidth);
            transform.put("imageHeight", imageHeight);
            transform.put(
                    "formula",
                    "px = offsetX + (modelX - minModelX) * scale; py = offsetY + (modelY - minModelY) * scale");
            transform.put(
                    "inverseFormula",
                    "modelX = minModelX + (px - offsetX) / scale; modelY = minModelY + (py - offsetY) / scale");
            return Map.copyOf(transform);
        }
    }

    /** Toggleable diagnostic overlay configuration for full-model software inspection. */
    public record InspectOverlays(
            boolean wireframe,
            boolean strain,
            boolean deformers,
            boolean bounds,
            boolean isolate,
            boolean dimBackground,
            double backgroundDimOpacity,
            boolean targetOnly,
            boolean weightHeatmap,
            boolean weightPies,
            McpWeightOverlayRenderer.WeightOverlayConfig weights) {

        /**
         * Backward-compatible constructor without weight overlays.
         *
         * @param wireframe wireframe flag
         * @param strain strain heatmap flag
         * @param deformers deformer overlay flag
         * @param bounds bounds overlay flag
         * @param isolate target isolation flag
         * @param dimBackground background dim flag
         * @param backgroundDimOpacity background dim opacity
         * @param targetOnly target-only overlay flag
         */
        public InspectOverlays(
                final boolean wireframe,
                final boolean strain,
                final boolean deformers,
                final boolean bounds,
                final boolean isolate,
                final boolean dimBackground,
                final double backgroundDimOpacity,
                final boolean targetOnly) {
            this(
                    wireframe,
                    strain,
                    deformers,
                    bounds,
                    isolate,
                    dimBackground,
                    backgroundDimOpacity,
                    targetOnly,
                    false,
                    false,
                    null);
        }

        /**
         * Returns whether either weight heatmap or weight pie overlay is enabled.
         *
         * @return true when any weight overlay is active
         */
        public boolean hasWeightOverlays() {
            return weightHeatmap || weightPies;
        }

        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("wireframe", wireframe);
            out.put("strain", strain);
            out.put("deformers", deformers);
            out.put("bounds", bounds);
            out.put("isolate", isolate);
            out.put("dimBackground", dimBackground);
            out.put("backgroundDimOpacity", backgroundDimOpacity);
            out.put("targetOnly", targetOnly);
            out.put("weightHeatmap", weightHeatmap);
            out.put("weightPies", weightPies);
            if (hasWeightOverlays()) {
                final McpWeightOverlayRenderer.WeightOverlayConfig effective =
                        weights != null ? weights : McpWeightOverlayRenderer.WeightOverlayConfig.defaults();
                out.put("weights", effective.toMap());
            } else {
                out.put("weights", null);
            }
            return Collections.unmodifiableMap(out);
        }
    }

    /** Snapshot of a WarpDeformer or RotationDeformer for off-EDT diagnostic overlay rendering. */
    public record DeformerOverlayNode(
            String id,
            String name,
            String kind,
            String parentDeformerId,
            String chainRootId,
            int rows,
            int columns,
            float[] controlPoints,
            Double originX,
            Double originY,
            Double angle,
            Double scale,
            boolean isTarget) {}

    /** Evaluated ArtMesh input for full-model diagnostic inspection. */
    public record InspectMesh(RenderMesh renderMesh, String parentPartId, float[] restPositions, boolean isTarget) {}

    /** Aggregated deformation strain statistics across evaluated triangles. */
    public record StrainSummary(
            double maxStrain,
            double meanStrain,
            int evaluatedTriangleCount,
            int highStrainTriangleCount,
            int invertedTriangleCount) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("maxStrain", maxStrain);
            out.put("meanStrain", meanStrain);
            out.put("evaluatedTriangleCount", evaluatedTriangleCount);
            out.put("highStrainTriangleCount", highStrainTriangleCount);
            out.put("invertedTriangleCount", invertedTriangleCount);
            return Map.copyOf(out);
        }
    }

    /** Result of a viewport-framed software rasterization with its exact reversible view transform. */
    public record ViewportRenderResult(BufferedImage image, ViewTransform transform, int[] cleanPixels) {
        /**
         * Creates a viewport render result without retaining a separate clean pixel copy.
         *
         * @param image the rasterized image
         * @param transform the reversible model-to-pixel transform
         */
        public ViewportRenderResult(final BufferedImage image, final ViewTransform transform) {
            this(image, transform, null);
        }
    }

    /** Result of a full-model software diagnostic inspection render. */
    public record InspectResult(
            BufferedImage image,
            ViewTransform transform,
            List<RenderedMeshInfo> meshes,
            StrainSummary strainSummary,
            int renderedDeformerCount,
            McpPixelDiagnostics.Report pixelDiagnostics,
            McpWeightOverlayRenderer.WeightSummary weightSummary,
            int[] cleanPixels) {
        /**
         * Creates an inspection result without a weight summary or separate clean pixel buffer.
         *
         * @param image the rasterized image
         * @param transform the reversible model-to-pixel transform
         * @param meshes the rendered mesh metadata list
         * @param strainSummary optional strain summary
         * @param renderedDeformerCount number of rendered deformer overlays
         * @param pixelDiagnostics optional pixel diagnostics report
         */
        public InspectResult(
                final BufferedImage image,
                final ViewTransform transform,
                final List<RenderedMeshInfo> meshes,
                final StrainSummary strainSummary,
                final int renderedDeformerCount,
                final McpPixelDiagnostics.Report pixelDiagnostics) {
            this(image, transform, meshes, strainSummary, renderedDeformerCount, pixelDiagnostics, null, null);
        }

        InspectResult(
                final BufferedImage image,
                final ViewTransform transform,
                final List<RenderedMeshInfo> meshes,
                final StrainSummary strainSummary,
                final int renderedDeformerCount) {
            this(image, transform, meshes, strainSummary, renderedDeformerCount, null, null, null);
        }
    }

    /** Evaluated ArtMesh snapshot for CPU triangle hit-picking. */
    public record PickMesh(
            String id,
            String name,
            String parentDeformerId,
            String parentPartId,
            int drawOrder,
            int stableOrder,
            float opacity,
            boolean visibleInHierarchy,
            float[] positions,
            float[] uvs,
            int[] indices,
            TexturePixels pixels,
            List<String> maskIds,
            boolean invertedMask,
            double[] aabb) {
        /**
         * Creates a new {@code PickMesh} instance.
         *
         * @param id the id
         * @param name the name
         * @param parentDeformerId the parent deformer id
         * @param parentPartId the parent part id
         * @param drawOrder the draw order
         * @param stableOrder the stable order
         * @param opacity the opacity
         * @param visibleInHierarchy the visible in hierarchy
         * @param positions the positions
         * @param uvs the uvs
         * @param indices the indices
         * @param pixels the pixels
         * @param maskIds the mask ids
         * @param invertedMask the inverted mask
         * @param aabb the aabb
         */
        public PickMesh {
            maskIds = maskIds == null ? List.of() : List.copyOf(maskIds);
        }

        /**
         * Creates a new {@code PickMesh} instance.
         *
         * @param id the id
         * @param name the name
         * @param parentDeformerId the parent deformer id
         * @param parentPartId the parent part id
         * @param drawOrder the draw order
         * @param stableOrder the stable order
         * @param opacity the opacity
         * @param visibleInHierarchy the visible in hierarchy
         * @param positions the positions
         * @param uvs the uvs
         * @param indices the indices
         * @param pixels the pixels
         */
        public PickMesh(
                final String id,
                final String name,
                final String parentDeformerId,
                final String parentPartId,
                final int drawOrder,
                final int stableOrder,
                final float opacity,
                final boolean visibleInHierarchy,
                final float[] positions,
                final float[] uvs,
                final int[] indices,
                final TexturePixels pixels) {
            this(
                    id,
                    name,
                    parentDeformerId,
                    parentPartId,
                    drawOrder,
                    stableOrder,
                    opacity,
                    visibleInHierarchy,
                    positions,
                    uvs,
                    indices,
                    pixels,
                    List.of(),
                    false,
                    null);
        }

        /**
         * Creates a new {@code PickMesh} instance.
         *
         * @param id the id
         * @param name the name
         * @param parentDeformerId the parent deformer id
         * @param parentPartId the parent part id
         * @param drawOrder the draw order
         * @param stableOrder the stable order
         * @param opacity the opacity
         * @param visibleInHierarchy the visible in hierarchy
         * @param positions the positions
         * @param uvs the uvs
         * @param indices the indices
         * @param pixels the pixels
         * @param maskIds the mask ids
         * @param invertedMask the inverted mask
         */
        public PickMesh(
                final String id,
                final String name,
                final String parentDeformerId,
                final String parentPartId,
                final int drawOrder,
                final int stableOrder,
                final float opacity,
                final boolean visibleInHierarchy,
                final float[] positions,
                final float[] uvs,
                final int[] indices,
                final TexturePixels pixels,
                final List<String> maskIds,
                final boolean invertedMask) {
            this(
                    id,
                    name,
                    parentDeformerId,
                    parentPartId,
                    drawOrder,
                    stableOrder,
                    opacity,
                    visibleInHierarchy,
                    positions,
                    uvs,
                    indices,
                    pixels,
                    maskIds,
                    invertedMask,
                    null);
        }

        /**
         * Creates a new {@code PickMesh} instance.
         *
         * @param id the id
         * @param name the name
         * @param parentDeformerId the parent deformer id
         * @param parentPartId the parent part id
         * @param drawOrder the draw order
         * @param stableOrder the stable order
         * @param opacity the opacity
         * @param visibleInHierarchy the visible in hierarchy
         * @param positions the positions
         * @param uvs the uvs
         * @param indices the indices
         * @param pixels the pixels
         * @param aabb the aabb
         */
        public PickMesh(
                final String id,
                final String name,
                final String parentDeformerId,
                final String parentPartId,
                final int drawOrder,
                final int stableOrder,
                final float opacity,
                final boolean visibleInHierarchy,
                final float[] positions,
                final float[] uvs,
                final int[] indices,
                final TexturePixels pixels,
                final double[] aabb) {
            this(
                    id,
                    name,
                    parentDeformerId,
                    parentPartId,
                    drawOrder,
                    stableOrder,
                    opacity,
                    visibleInHierarchy,
                    positions,
                    uvs,
                    indices,
                    pixels,
                    List.of(),
                    false,
                    aabb);
        }
    }

    /** Deformer or Part hierarchy entry returned in hit-picking chains. */
    public record ChainNode(String id, String name, String kind) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", id);
            out.put("name", name);
            if (kind != null) {
                out.put("kind", kind);
            }
            return Map.copyOf(out);
        }
    }

    /** Query point in either pixel or model coordinates. */
    public record PickQueryPoint(double x, double y) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            return Map.of("x", x, "y", y);
        }
    }

    /** Single ArtMesh triangle intersection returned by CPU hit-picking. */
    public record PickHit(
            String artMeshId,
            String name,
            int drawOrder,
            int stableOrder,
            float opacity,
            boolean visibleInHierarchy,
            int triangleIndex,
            int v0,
            int v1,
            int v2,
            double w0,
            double w1,
            double w2,
            double hitModelX,
            double hitModelY,
            double distanceModel,
            Double distancePx,
            double u,
            double v,
            Double sampledAlpha,
            double effectiveAlpha,
            String parentDeformerId,
            List<ChainNode> deformerChain,
            String parentPartId,
            List<ChainNode> partChain) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("artMeshId", artMeshId);
            out.put("name", name);
            out.put("drawOrder", drawOrder);
            out.put("opacity", (double) opacity);
            out.put("visibleInHierarchy", visibleInHierarchy);
            out.put("triangleIndex", triangleIndex);
            out.put("vertexIndices", List.of(v0, v1, v2));
            out.put("barycentric", List.of(w0, w1, w2));
            out.put("hitModelPoint", Map.of("x", hitModelX, "y", hitModelY));
            out.put("distanceModel", distanceModel);
            out.put("distancePx", distancePx);
            out.put("uv", Map.of("u", u, "v", v));
            out.put("sampledAlpha", sampledAlpha);
            out.put("effectiveAlpha", effectiveAlpha);
            out.put("parentDeformerId", parentDeformerId);
            out.put(
                    "deformerChain",
                    deformerChain.stream().map(ChainNode::toMap).toList());
            out.put("parentPartId", parentPartId);
            out.put("partChain", partChain.stream().map(ChainNode::toMap).toList());
            return java.util.Collections.unmodifiableMap(out);
        }
    }

    /** All ordered hits resolved for one pick query point. */
    public record PickPointResult(PickQueryPoint queryPoint, PickQueryPoint modelPoint, List<PickHit> hits) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("queryPoint", queryPoint.toMap());
            out.put("modelPoint", modelPoint.toMap());
            out.put("hitCount", hits.size());
            out.put("hits", hits.stream().map(PickHit::toMap).toList());
            return Map.copyOf(out);
        }
    }

    /**
     * Composites evaluated ArtMeshes in draw-order into a fixed viewport of {@code fullWidth} x
     * {@code fullHeight} pixels, returning the cropped sub-region defined by {@code crop}.
     *
     * <p>Uses a caller-supplied model-space viewport rectangle so every pose in a multi-pose grid
     * or interpolation scan shares an identical model-to-pixel projection.</p>
     * @param meshes the meshes
     * @param fullWidth the full width
     * @param fullHeight the full height
     * @param crop the crop
     * @param minModelX the min model x
     * @param minModelY the min model y
     * @param modelWidth the model width
     * @param modelHeight the model height
     * @return the result
     */
    public static BufferedImage rasterizeToViewport(
            final List<RenderMesh> meshes,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop,
            final double minModelX,
            final double minModelY,
            final double modelWidth,
            final double modelHeight) {
        return rasterizeToViewport(
                meshes, List.of(), fullWidth, fullHeight, crop, minModelX, minModelY, modelWidth, modelHeight);
    }

    /**
     * Composites evaluated ArtMeshes and ArtPaths in unified draw-order into a fixed viewport of
     * {@code fullWidth} x {@code fullHeight} pixels, applying clipping masks and returning the
     * cropped sub-region defined by {@code crop}.
     * @param meshes the meshes
     * @param artPaths the art paths
     * @param fullWidth the full width
     * @param fullHeight the full height
     * @param crop the crop
     * @param minModelX the min model x
     * @param minModelY the min model y
     * @param modelWidth the model width
     * @param modelHeight the model height
     * @return the result
     */
    public static BufferedImage rasterizeToViewport(
            final List<RenderMesh> meshes,
            final List<RenderArtPath> artPaths,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop,
            final double minModelX,
            final double minModelY,
            final double modelWidth,
            final double modelHeight) {
        return rasterizeToViewportWithTransform(
                        meshes, artPaths, fullWidth, fullHeight, crop, minModelX, minModelY, modelWidth, modelHeight)
                .image();
    }

    /**
     * Composites evaluated ArtMeshes and ArtPaths into a fixed viewport and returns the rasterized
     * image, exact reversible {@link ViewTransform}, and clean pre-overlay ARGB pixel buffer.
     *
     * @param meshes evaluated ArtMesh primitives
     * @param artPaths evaluated ArtPath primitives
     * @param fullWidth full viewport width in pixels before cropping
     * @param fullHeight full viewport height in pixels before cropping
     * @param crop pixel crop region inside the full viewport
     * @param minModelX minimum model-space X of the framed bounds
     * @param minModelY minimum model-space Y of the framed bounds
     * @param modelWidth model-space width of the framed bounds
     * @param modelHeight model-space height of the framed bounds
     * @return rasterized image, reversible transform, and clean ARGB pixels
     */
    public static ViewportRenderResult rasterizeToViewportWithTransform(
            final List<RenderMesh> meshes,
            final List<RenderArtPath> artPaths,
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop,
            final double minModelX,
            final double minModelY,
            final double modelWidth,
            final double modelHeight) {
        return rasterizeToViewportWithTransform(
                meshes, artPaths, fullWidth, fullHeight, crop, minModelX, minModelY, modelWidth, modelHeight, false);
    }

    /**
     * Composites evaluated ArtMeshes and ArtPaths into a fixed viewport and returns the rasterized
     * image, exact reversible {@link ViewTransform}, and clean pre-overlay ARGB pixel buffer.
     *
     * @param meshes evaluated ArtMesh primitives
     * @param artPaths evaluated ArtPath primitives
     * @param fullWidth full viewport width in pixels before cropping
     * @param fullHeight full viewport height in pixels before cropping
     * @param crop pixel crop region inside the full viewport
     * @param minModelX minimum model-space X of the framed bounds
     * @param minModelY minimum model-space Y of the framed bounds
     * @param modelWidth model-space width of the framed bounds
     * @param modelHeight model-space height of the framed bounds
     * @param includeHidden whether meshes and ArtPaths with {@code visibleInHierarchy == false} should be rasterized
     * @return rasterized image, reversible transform, and clean ARGB pixels
     */
    public static ViewportRenderResult rasterizeToViewportWithTransform(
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

    record ProjectedInspectMesh(InspectMesh mesh, double[] sx, double[] sy, int vertexCount) {}

    /**
     * Handles uv pixel bounds.
     *
     * @param pixels pixels
     * @param uvs uvs
     * @return result of uv pixel bounds
     */
    public static PixelBounds uvPixelBounds(final TexturePixels pixels, final float[] uvs) {
        return McpMeshRasterizerViewport.uvPixelBounds(pixels, uvs);
    }

    /**
     * Handles rasterize art mesh texture.
     *
     * @param pixels pixels
     * @param uvs uvs
     * @param indices indices
     * @param maskToMesh mask to mesh
     * @param maxDimension max dimension
     * @param padding padding
     * @return result of rasterize art mesh texture
     */
    public static BufferedImage rasterizeArtMeshTexture(
            final TexturePixels pixels,
            final float[] uvs,
            final int[] indices,
            final boolean maskToMesh,
            final int maxDimension,
            final int padding) {
        return McpMeshRasterizerPrimitives.rasterizeArtMeshTexture(
                pixels, uvs, indices, maskToMesh, maxDimension, padding);
    }

    /**
     * Handles rasterize deformed meshes.
     *
     * @param meshes meshes
     * @param maxDimension max dimension
     * @param padding padding
     * @param showBounds show bounds
     * @return result of rasterize deformed meshes
     */
    public static CompositeResult rasterizeDeformedMeshes(
            final List<RenderMesh> meshes, final int maxDimension, final int padding, final boolean showBounds) {
        return McpMeshRasterizerPrimitives.rasterizeDeformedMeshes(meshes, maxDimension, padding, showBounds);
    }

    /**
     * Handles compute viewport transform.
     *
     * @param fullWidth full width
     * @param fullHeight full height
     * @param crop crop
     * @param minModelX min model x
     * @param minModelY min model y
     * @param modelWidth model width
     * @param modelHeight model height
     * @return result of compute viewport transform
     */
    public static ViewTransform computeViewportTransform(
            final int fullWidth,
            final int fullHeight,
            final McpRenderGeometry.Crop crop,
            final double minModelX,
            final double minModelY,
            final double modelWidth,
            final double modelHeight) {
        return McpMeshRasterizerViewport.computeViewportTransform(
                fullWidth, fullHeight, crop, minModelX, minModelY, modelWidth, modelHeight);
    }

    /**
     * Handles copy image argb.
     *
     * @param image image
     * @return result of copy image argb
     */
    public static int[] copyImageArgb(final BufferedImage image) {
        return McpMeshRasterizerViewport.copyImageArgb(image);
    }

    /**
     * Handles compute model bounds.
     *
     * @param meshes meshes
     * @param targetIds target ids
     * @return result of compute model bounds
     */
    public static ModelRoi computeModelBounds(final List<RenderMesh> meshes, final Set<String> targetIds) {
        return McpMeshRasterizerViewport.computeModelBounds(meshes, targetIds);
    }

    /**
     * Handles rasterize full model inspect.
     *
     * @param meshes meshes
     * @param deformers deformers
     * @param explicitRoi explicit roi
     * @param paddingModel padding model
     * @param explicitWidth explicit width
     * @param explicitHeight explicit height
     * @param maxDimension max dimension
     * @param paddingPx padding px
     * @param overlays overlays
     * @return result of rasterize full model inspect
     */
    public static InspectResult rasterizeFullModelInspect(
            final List<InspectMesh> meshes,
            final List<DeformerOverlayNode> deformers,
            final ModelRoi explicitRoi,
            final double paddingModel,
            final Integer explicitWidth,
            final Integer explicitHeight,
            final int maxDimension,
            final int paddingPx,
            final InspectOverlays overlays) {
        return McpMeshRasterizerInspectOverlay.rasterizeFullModelInspect(
                meshes,
                deformers,
                explicitRoi,
                paddingModel,
                explicitWidth,
                explicitHeight,
                maxDimension,
                paddingPx,
                overlays);
    }

    /**
     * Handles rasterize full model inspect.
     *
     * @param meshes meshes
     * @param artPaths art paths
     * @param extraMaskMeshes extra mask meshes
     * @param deformers deformers
     * @param explicitRoi explicit roi
     * @param paddingModel padding model
     * @param explicitWidth explicit width
     * @param explicitHeight explicit height
     * @param maxDimension max dimension
     * @param paddingPx padding px
     * @param overlays overlays
     * @return result of rasterize full model inspect
     */
    public static InspectResult rasterizeFullModelInspect(
            final List<InspectMesh> meshes,
            final List<RenderArtPath> artPaths,
            final Map<String, RenderMesh> extraMaskMeshes,
            final List<DeformerOverlayNode> deformers,
            final ModelRoi explicitRoi,
            final double paddingModel,
            final Integer explicitWidth,
            final Integer explicitHeight,
            final int maxDimension,
            final int paddingPx,
            final InspectOverlays overlays) {
        return McpMeshRasterizerInspectOverlay.rasterizeFullModelInspect(
                meshes,
                artPaths,
                extraMaskMeshes,
                deformers,
                explicitRoi,
                paddingModel,
                explicitWidth,
                explicitHeight,
                maxDimension,
                paddingPx,
                overlays);
    }

    /**
     * Handles rasterize full model inspect.
     *
     * @param meshes meshes
     * @param artPaths art paths
     * @param extraMaskMeshes extra mask meshes
     * @param deformers deformers
     * @param explicitRoi explicit roi
     * @param paddingModel padding model
     * @param explicitWidth explicit width
     * @param explicitHeight explicit height
     * @param maxDimension max dimension
     * @param paddingPx padding px
     * @param overlays overlays
     * @param pixelDiagnostics pixel diagnostics
     * @return result of rasterize full model inspect
     */
    public static InspectResult rasterizeFullModelInspect(
            final List<InspectMesh> meshes,
            final List<RenderArtPath> artPaths,
            final Map<String, RenderMesh> extraMaskMeshes,
            final List<DeformerOverlayNode> deformers,
            final ModelRoi explicitRoi,
            final double paddingModel,
            final Integer explicitWidth,
            final Integer explicitHeight,
            final int maxDimension,
            final int paddingPx,
            final InspectOverlays overlays,
            final McpPixelDiagnostics.Request pixelDiagnostics) {
        return McpMeshRasterizerInspectOverlay.rasterizeFullModelInspect(
                meshes,
                artPaths,
                extraMaskMeshes,
                deformers,
                explicitRoi,
                paddingModel,
                explicitWidth,
                explicitHeight,
                maxDimension,
                paddingPx,
                overlays,
                pixelDiagnostics);
    }

    /**
     * Handles rasterize full model inspect.
     *
     * @param meshes meshes
     * @param artPaths art paths
     * @param extraMaskMeshes extra mask meshes
     * @param deformers deformers
     * @param explicitRoi explicit roi
     * @param paddingModel padding model
     * @param explicitWidth explicit width
     * @param explicitHeight explicit height
     * @param maxDimension max dimension
     * @param paddingPx padding px
     * @param overlays overlays
     * @param pixelDiagnostics pixel diagnostics
     * @param weightSnapshot weight snapshot
     * @return result of rasterize full model inspect
     */
    public static InspectResult rasterizeFullModelInspect(
            final List<InspectMesh> meshes,
            final List<RenderArtPath> artPaths,
            final Map<String, RenderMesh> extraMaskMeshes,
            final List<DeformerOverlayNode> deformers,
            final ModelRoi explicitRoi,
            final double paddingModel,
            final Integer explicitWidth,
            final Integer explicitHeight,
            final int maxDimension,
            final int paddingPx,
            final InspectOverlays overlays,
            final McpPixelDiagnostics.Request pixelDiagnostics,
            final McpWeightOverlayRenderer.WeightSnapshot weightSnapshot) {
        return McpMeshRasterizerInspectOverlay.rasterizeFullModelInspect(
                meshes,
                artPaths,
                extraMaskMeshes,
                deformers,
                explicitRoi,
                paddingModel,
                explicitWidth,
                explicitHeight,
                maxDimension,
                paddingPx,
                overlays,
                pixelDiagnostics,
                weightSnapshot);
    }

    /**
     * Handles rasterize full model inspect.
     *
     * @param meshes meshes
     * @param artPaths art paths
     * @param extraMaskMeshes extra mask meshes
     * @param deformers deformers
     * @param explicitRoi explicit roi
     * @param paddingModel padding model
     * @param explicitWidth explicit width
     * @param explicitHeight explicit height
     * @param maxDimension max dimension
     * @param paddingPx padding px
     * @param overlays overlays
     * @param pixelDiagnostics pixel diagnostics
     * @param weightSnapshot weight snapshot
     * @param cancellationCheck cancellation check
     * @return result of rasterize full model inspect
     */
    public static InspectResult rasterizeFullModelInspect(
            final List<InspectMesh> meshes,
            final List<RenderArtPath> artPaths,
            final Map<String, RenderMesh> extraMaskMeshes,
            final List<DeformerOverlayNode> deformers,
            final ModelRoi explicitRoi,
            final double paddingModel,
            final Integer explicitWidth,
            final Integer explicitHeight,
            final int maxDimension,
            final int paddingPx,
            final InspectOverlays overlays,
            final McpPixelDiagnostics.Request pixelDiagnostics,
            final McpWeightOverlayRenderer.WeightSnapshot weightSnapshot,
            final Runnable cancellationCheck) {
        return McpMeshRasterizerInspectOverlay.rasterizeFullModelInspect(
                meshes,
                artPaths,
                extraMaskMeshes,
                deformers,
                explicitRoi,
                paddingModel,
                explicitWidth,
                explicitHeight,
                maxDimension,
                paddingPx,
                overlays,
                pixelDiagnostics,
                weightSnapshot,
                cancellationCheck);
    }

    /**
     * Handles rasterize inspect with transform.
     *
     * @param meshes meshes
     * @param artPaths art paths
     * @param extraMaskMeshes extra mask meshes
     * @param deformers deformers
     * @param transform transform
     * @param overlays overlays
     * @param pixelDiagnostics pixel diagnostics
     * @return result of rasterize inspect with transform
     */
    public static InspectResult rasterizeInspectWithTransform(
            final List<InspectMesh> meshes,
            final List<RenderArtPath> artPaths,
            final Map<String, RenderMesh> extraMaskMeshes,
            final List<DeformerOverlayNode> deformers,
            final ViewTransform transform,
            final InspectOverlays overlays,
            final McpPixelDiagnostics.Request pixelDiagnostics) {
        return McpMeshRasterizerInspectOverlay.rasterizeInspectWithTransform(
                meshes, artPaths, extraMaskMeshes, deformers, transform, overlays, pixelDiagnostics);
    }

    /**
     * Handles rasterize inspect with transform.
     *
     * @param meshes meshes
     * @param artPaths art paths
     * @param extraMaskMeshes extra mask meshes
     * @param deformers deformers
     * @param transform transform
     * @param overlays overlays
     * @param pixelDiagnostics pixel diagnostics
     * @param weightSnapshot weight snapshot
     * @param cancellationCheck cancellation check
     * @return result of rasterize inspect with transform
     */
    public static InspectResult rasterizeInspectWithTransform(
            final List<InspectMesh> meshes,
            final List<RenderArtPath> artPaths,
            final Map<String, RenderMesh> extraMaskMeshes,
            final List<DeformerOverlayNode> deformers,
            final ViewTransform transform,
            final InspectOverlays overlays,
            final McpPixelDiagnostics.Request pixelDiagnostics,
            final McpWeightOverlayRenderer.WeightSnapshot weightSnapshot,
            final Runnable cancellationCheck) {
        return McpMeshRasterizerInspectOverlay.rasterizeInspectWithTransform(
                meshes,
                artPaths,
                extraMaskMeshes,
                deformers,
                transform,
                overlays,
                pixelDiagnostics,
                weightSnapshot,
                cancellationCheck);
    }

    /**
     * Handles pick points.
     *
     * @param meshes meshes
     * @param deformerNodes deformer nodes
     * @param deformerParents deformer parents
     * @param partNodes part nodes
     * @param partParents part parents
     * @param queryPoints query points
     * @param transform transform
     * @param radiusModel radius model
     * @param includeTransparent include transparent
     * @param maxHitsPerPoint max hits per point
     * @return result of pick points
     */
    public static List<PickPointResult> pickPoints(
            final List<PickMesh> meshes,
            final Map<String, ChainNode> deformerNodes,
            final Map<String, String> deformerParents,
            final Map<String, ChainNode> partNodes,
            final Map<String, String> partParents,
            final List<PickQueryPoint> queryPoints,
            final ViewTransform transform,
            final double radiusModel,
            final boolean includeTransparent,
            final int maxHitsPerPoint) {
        return McpMeshRasterizerPicker.pickPoints(
                meshes,
                deformerNodes,
                deformerParents,
                partNodes,
                partParents,
                queryPoints,
                transform,
                radiusModel,
                includeTransparent,
                maxHitsPerPoint);
    }

    /**
     * Handles pick points.
     *
     * @param meshes meshes
     * @param extraMaskMeshes extra mask meshes
     * @param targetArtMeshIds target art mesh ids
     * @param deformerNodes deformer nodes
     * @param deformerParents deformer parents
     * @param partNodes part nodes
     * @param partParents part parents
     * @param queryPoints query points
     * @param transform transform
     * @param radiusModel radius model
     * @param includeTransparent include transparent
     * @param maxHitsPerPoint max hits per point
     * @return result of pick points
     */
    public static List<PickPointResult> pickPoints(
            final List<PickMesh> meshes,
            final Map<String, PickMesh> extraMaskMeshes,
            final Set<String> targetArtMeshIds,
            final Map<String, ChainNode> deformerNodes,
            final Map<String, String> deformerParents,
            final Map<String, ChainNode> partNodes,
            final Map<String, String> partParents,
            final List<PickQueryPoint> queryPoints,
            final ViewTransform transform,
            final double radiusModel,
            final boolean includeTransparent,
            final int maxHitsPerPoint) {
        return McpMeshRasterizerPicker.pickPoints(
                meshes,
                extraMaskMeshes,
                targetArtMeshIds,
                deformerNodes,
                deformerParents,
                partNodes,
                partParents,
                queryPoints,
                transform,
                radiusModel,
                includeTransparent,
                maxHitsPerPoint);
    }

    /**
     * Handles compute position aabb.
     *
     * @param positions positions
     * @return result of compute position aabb
     */
    public static double[] computePositionAabb(final float[] positions) {
        return McpMeshRasterizerViewport.computePositionAabb(positions);
    }

    /**
     * Handles scale raster.
     *
     * @param argb argb
     * @param srcWidth src width
     * @param srcHeight src height
     * @param maxDimension max dimension
     * @return result of scale raster
     */
    public static BufferedImage scaleRaster(
            final int[] argb, final int srcWidth, final int srcHeight, final int maxDimension) {
        return McpMeshRasterizerViewport.scaleRaster(argb, srcWidth, srcHeight, maxDimension);
    }

    /**
     * Handles draw rect overlays.
     *
     * @param image image
     * @param boxes boxes
     */
    public static void drawRectOverlays(final BufferedImage image, final List<PixelBounds> boxes) {
        McpMeshRasterizerInspectOverlay.drawRectOverlays(image, boxes);
    }

    /**
     * Handles encode png.
     *
     * @param image image
     * @param maxBytes max bytes
     * @return result of encode png
     * @throws IOException if PNG encoding fails
     */
    public static byte[] encodePng(final BufferedImage image, final int maxBytes) throws IOException {
        return McpMeshRasterizerViewport.encodePng(image, maxBytes);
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
        return McpMeshRasterizerPrimitives.rasterizeArtPathToRegion(
                targetBuffer,
                regionLeft,
                regionTop,
                regionWidth,
                regionHeight,
                path,
                scale,
                offsetX,
                offsetY,
                minModelX,
                minModelY,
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
        McpMeshRasterizerPrimitives.rasterizeTriangleToRegion(
                targetBuffer,
                regionLeft,
                regionTop,
                regionWidth,
                regionHeight,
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

    static int sampleBilinear(final TexturePixels pixels, final double tx, final double ty) {
        return McpMeshRasterizerPrimitives.sampleBilinear(pixels, tx, ty);
    }
}
