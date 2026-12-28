package dev.turboism.plugin.mcp.geometry;

import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityAnalyzer;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;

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
    private static final double STRAIN_LOG_SCALE = Math.log(2.0);
    private static final double HIGH_STRAIN_THRESHOLD = 0.5;
    private static final double MIN_REST_EDGE_EPSILON = 1.0e-5;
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
            McpWeightOverlayRenderer.WeightOverlayConfig weights,
            boolean texelDensity,
            McpTexelDensityProjection.ReferenceOption texelDensityReference) {

        /**
         * Backward-compatible constructor without weight or texel-density overlays.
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
                    null,
                    false,
                    McpTexelDensityProjection.ReferenceOption.DEFAULT);
        }

        /**
         * Backward-compatible constructor without texel-density overlay.
         *
         * @param wireframe wireframe flag
         * @param strain strain heatmap flag
         * @param deformers deformer overlay flag
         * @param bounds bounds overlay flag
         * @param isolate target isolation flag
         * @param dimBackground background dim flag
         * @param backgroundDimOpacity background dim opacity
         * @param targetOnly target-only overlay flag
         * @param weightHeatmap weight heatmap flag
         * @param weightPies weight pies flag
         * @param weights weight overlay configuration
         */
        public InspectOverlays(
                final boolean wireframe,
                final boolean strain,
                final boolean deformers,
                final boolean bounds,
                final boolean isolate,
                final boolean dimBackground,
                final double backgroundDimOpacity,
                final boolean targetOnly,
                final boolean weightHeatmap,
                final boolean weightPies,
                final McpWeightOverlayRenderer.WeightOverlayConfig weights) {
            this(
                    wireframe,
                    strain,
                    deformers,
                    bounds,
                    isolate,
                    dimBackground,
                    backgroundDimOpacity,
                    targetOnly,
                    weightHeatmap,
                    weightPies,
                    weights,
                    false,
                    McpTexelDensityProjection.ReferenceOption.DEFAULT);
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
            out.put("texelDensity", texelDensity);
            out.put("texelDensityReference", texelDensityReference == null ? null : texelDensityReference.wireValue());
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
            int[] cleanPixels,
            TexelDensitySummary texelDensitySummary) {
        /**
         * Backward-compatible constructor without texel density summary.
         *
         * @param image the rasterized image
         * @param transform the reversible model-to-pixel transform
         * @param meshes the rendered mesh metadata list
         * @param strainSummary optional strain summary
         * @param renderedDeformerCount number of rendered deformer overlays
         * @param pixelDiagnostics optional pixel diagnostics report
         * @param weightSummary optional weight summary
         * @param cleanPixels optional clean pre-overlay ARGB pixel buffer
         */
        public InspectResult(
                final BufferedImage image,
                final ViewTransform transform,
                final List<RenderedMeshInfo> meshes,
                final StrainSummary strainSummary,
                final int renderedDeformerCount,
                final McpPixelDiagnostics.Report pixelDiagnostics,
                final McpWeightOverlayRenderer.WeightSummary weightSummary,
                final int[] cleanPixels) {
            this(
                    image,
                    transform,
                    meshes,
                    strainSummary,
                    renderedDeformerCount,
                    pixelDiagnostics,
                    weightSummary,
                    cleanPixels,
                    null);
        }

        /**
         * Creates an inspection result without a weight summary, texel density summary, or separate clean pixel buffer.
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
            this(image, transform, meshes, strainSummary, renderedDeformerCount, pixelDiagnostics, null, null, null);
        }

        InspectResult(
                final BufferedImage image,
                final ViewTransform transform,
                final List<RenderedMeshInfo> meshes,
                final StrainSummary strainSummary,
                final int renderedDeformerCount) {
            this(image, transform, meshes, strainSummary, renderedDeformerCount, null, null, null, null);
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
     * Computes the exact reversible {@link ViewTransform} used by {@link #rasterizeToViewport}.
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
            } else if (entry.artPath() != null) {
                final RenderArtPath path = entry.artPath();
                if ((!includeHidden && !path.visibleInHierarchy())
                        || path.opacity() <= 0.0F
                        || path.points().size() < 2) {
                    continue;
                }
                final McpClippingMaskBuffer.MaskLayer maskLayer = maskBuffer.resolveMaskAlpha(path.maskIds());
                rasterizeArtPath(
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

    /**
     * Composites a full-model software diagnostic view framed by an explicit ROI or target meshes,
     * with toggleable wireframe, deformation strain, chain-colored deformer hierarchy, bounding-box,
     * and isolation/dimming overlays.
     * @param meshes the meshes
     * @param deformers the deformers
     * @param explicitRoi the explicit roi
     * @param paddingModel the padding model
     * @param explicitWidth the explicit width
     * @param explicitHeight the explicit height
     * @param maxDimension the max dimension
     * @param paddingPx the padding px
     * @param overlays the overlays
     * @return the result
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
        return rasterizeFullModelInspect(
                meshes,
                List.of(),
                Map.of(),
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
     * Composites a full-model software diagnostic view including ArtPaths and clipping masks,
     * framed by an explicit ROI or target meshes, with toggleable overlays.
     * @param meshes the meshes
     * @param artPaths the art paths
     * @param extraMaskMeshes the extra mask meshes
     * @param deformers the deformers
     * @param explicitRoi the explicit roi
     * @param paddingModel the padding model
     * @param explicitWidth the explicit width
     * @param explicitHeight the explicit height
     * @param maxDimension the max dimension
     * @param paddingPx the padding px
     * @param overlays the overlays
     * @return the result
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
        return rasterizeFullModelInspect(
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
                null);
    }

    /**
     * Composites a full-model software diagnostic view including ArtPaths, clipping masks, and
     * optional same-frame pixel attribution/ablation diagnostics computed before overlays.
     *
     * @param meshes evaluated ArtMesh inputs
     * @param artPaths evaluated ArtPath inputs
     * @param extraMaskMeshes additional clipping mask meshes keyed by ID
     * @param deformers deformer overlay nodes
     * @param explicitRoi optional explicit model-space ROI
     * @param paddingModel model-space padding around auto-framed bounds
     * @param explicitWidth optional explicit output image width in pixels
     * @param explicitHeight optional explicit output image height in pixels
     * @param maxDimension maximum output image dimension in pixels
     * @param paddingPx pixel padding around the framed view
     * @param overlays diagnostic overlay flags
     * @param pixelDiagnostics optional same-frame pixel diagnostics request
     * @return the rasterized inspection result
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
        return rasterizeFullModelInspect(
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
                null);
    }

    /**
     * Composites a full-model software diagnostic view including ArtPaths, clipping masks,
     * optional same-frame pixel diagnostics, and optional skinning/Glue weight overlays.
     *
     * @param meshes evaluated ArtMesh inputs
     * @param artPaths evaluated ArtPath inputs
     * @param extraMaskMeshes additional clipping mask meshes keyed by ID
     * @param deformers deformer overlay nodes
     * @param explicitRoi optional explicit model-space ROI
     * @param paddingModel model-space padding around auto-framed bounds
     * @param explicitWidth optional explicit output image width in pixels
     * @param explicitHeight optional explicit output image height in pixels
     * @param maxDimension maximum output image dimension in pixels
     * @param paddingPx pixel padding around the framed view
     * @param overlays diagnostic overlay flags
     * @param pixelDiagnostics optional same-frame pixel diagnostics request
     * @param weightSnapshot optional immutable EDT snapshot of Glue weight bindings
     * @return the rasterized inspection result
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
        return rasterizeFullModelInspect(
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
                null);
    }

    /**
     * Rasterizes full-model inspection output with optional weight overlay snapshot and periodic
     * cancellation callback.
     *
     * @param meshes meshes to render
     * @param artPaths art paths to render
     * @param extraMaskMeshes off-target mask meshes needed for clipping
     * @param deformers deformer overlay nodes
     * @param explicitRoi optional explicit model-space ROI
     * @param paddingModel model-space padding around auto-framed bounds
     * @param explicitWidth optional explicit output image width in pixels
     * @param explicitHeight optional explicit output image height in pixels
     * @param maxDimension maximum output image dimension in pixels
     * @param paddingPx pixel padding around the framed view
     * @param overlays diagnostic overlay flags
     * @param pixelDiagnostics optional same-frame pixel diagnostics request
     * @param weightSnapshot optional immutable EDT snapshot of Glue weight bindings
     * @param cancellationCheck optional periodic cancellation callback invoked during long loops
     * @return the rasterized inspection result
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
        final boolean hasTargets = meshes.stream().anyMatch(InspectMesh::isTarget)
                || deformers.stream().anyMatch(DeformerOverlayNode::isTarget);
        final ModelRoi baseRoi;
        if (explicitRoi != null) {
            baseRoi = explicitRoi;
        } else {
            ModelRoi computed = hasTargets ? computeMeshBounds(meshes, true) : null;
            if (computed == null && hasTargets) {
                computed = computeDeformerBounds(deformers, true);
            }
            if (computed == null) {
                computed = computeMeshBounds(meshes, false);
            }
            if (computed == null) {
                computed = computeArtPathBounds(artPaths);
            }
            if (computed == null) {
                computed = computeDeformerBounds(deformers, false);
            }
            if (computed == null) {
                throw new IllegalStateException("No finite evaluated vertex positions are available for rendering");
            }
            baseRoi = computed;
        }
        final ModelRoi framedRoi = baseRoi.padded(paddingModel);
        final ViewTransform transform =
                computeViewTransform(framedRoi, explicitWidth, explicitHeight, maxDimension, paddingPx);
        return rasterizeInspectWithTransform(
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
     * Composites a software diagnostic view using an explicit {@link ViewTransform}, returning both
     * the final image (with any requested overlays) and the clean pre-overlay ARGB pixel array.
     *
     * @param meshes evaluated ArtMesh inputs
     * @param artPaths evaluated ArtPath inputs
     * @param extraMaskMeshes additional clipping mask meshes keyed by ID
     * @param deformers deformer overlay nodes
     * @param transform exact model-to-pixel view transform
     * @param overlays diagnostic overlay flags
     * @param pixelDiagnostics optional same-frame pixel diagnostics request
     * @return the rasterized inspection result with pre-overlay {@code cleanPixels}
     */
    public static InspectResult rasterizeInspectWithTransform(
            final List<InspectMesh> meshes,
            final List<RenderArtPath> artPaths,
            final Map<String, RenderMesh> extraMaskMeshes,
            final List<DeformerOverlayNode> deformers,
            final ViewTransform transform,
            final InspectOverlays overlays,
            final McpPixelDiagnostics.Request pixelDiagnostics) {
        return rasterizeInspectWithTransform(
                meshes, artPaths, extraMaskMeshes, deformers, transform, overlays, pixelDiagnostics, null, null);
    }

    /**
     * Composites a software diagnostic view using an explicit {@link ViewTransform} with optional
     * Glue/skinning weight overlays and periodic cancellation checks, returning both the final
     * image (with any requested overlays) and the clean pre-overlay ARGB pixel array.
     *
     * @param meshes evaluated ArtMesh inputs
     * @param artPaths evaluated ArtPath inputs
     * @param extraMaskMeshes additional clipping mask meshes keyed by ID
     * @param deformers deformer overlay nodes
     * @param transform exact model-to-pixel view transform
     * @param overlays diagnostic overlay flags
     * @param pixelDiagnostics optional same-frame pixel diagnostics request
     * @param weightSnapshot optional immutable EDT snapshot of Glue weight bindings
     * @param cancellationCheck optional periodic cancellation callback invoked during long loops
     * @return the rasterized inspection result with pre-overlay {@code cleanPixels}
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
        final boolean hasTargets = meshes.stream().anyMatch(InspectMesh::isTarget)
                || deformers.stream().anyMatch(DeformerOverlayNode::isTarget);
        final int outWidth = transform.imageWidth();
        final int outHeight = transform.imageHeight();
        final int[] canvas = new int[outWidth * outHeight];
        final boolean rasterAlteredByOverlays = hasTargets && (overlays.isolate() || overlays.dimBackground());
        final int[] cleanCanvas = rasterAlteredByOverlays ? new int[outWidth * outHeight] : canvas;
        final List<RenderedMeshInfo> renderedInfos = new ArrayList<>(meshes.size());

        final Map<String, RenderMesh> maskMeshesById = new HashMap<>(meshes.size() + extraMaskMeshes.size());
        maskMeshesById.putAll(extraMaskMeshes);
        for (InspectMesh inspectMesh : meshes) {
            maskMeshesById.putIfAbsent(inspectMesh.renderMesh().id(), inspectMesh.renderMesh());
        }
        final McpClippingMaskBuffer maskBuffer = new McpClippingMaskBuffer(
                outWidth,
                outHeight,
                transform.scale(),
                transform.offsetX(),
                transform.offsetY(),
                transform.minModelX(),
                transform.minModelY(),
                maskMeshesById);

        final List<InspectDrawEntry> drawEntries = new ArrayList<>(meshes.size() + artPaths.size());
        for (InspectMesh inspectMesh : meshes) {
            final RenderMesh m = inspectMesh.renderMesh();
            drawEntries.add(new InspectDrawEntry(m.drawOrder(), 0, m.stableOrder(), inspectMesh, null));
        }
        for (RenderArtPath path : artPaths) {
            drawEntries.add(new InspectDrawEntry(path.drawOrder(), 1, path.stableOrder(), null, path));
        }
        drawEntries.sort(Comparator.comparingInt(InspectDrawEntry::drawOrder)
                .thenComparingInt(InspectDrawEntry::kindOrder)
                .thenComparingInt(InspectDrawEntry::stableOrder));

        final List<ProjectedInspectMesh> projectedMeshes = new ArrayList<>(meshes.size());
        final List<McpPixelDiagnostics.ActiveLayer> activeLayers =
                pixelDiagnostics != null ? new ArrayList<>(drawEntries.size()) : null;
        int overlayCounter = 0;
        for (InspectDrawEntry entry : drawEntries) {
            if (entry.artPath() != null) {
                final RenderArtPath path = entry.artPath();
                if (!path.visibleInHierarchy()
                        || path.opacity() <= 0.0F
                        || path.points().size() < 2) {
                    continue;
                }
                final McpClippingMaskBuffer.MaskLayer maskLayer = maskBuffer.resolveMaskAlpha(path.maskIds());
                if (rasterAlteredByOverlays) {
                    rasterizeArtPathToRegion(
                            cleanCanvas,
                            0,
                            0,
                            outWidth,
                            outHeight,
                            path,
                            transform.scale(),
                            transform.offsetX(),
                            transform.offsetY(),
                            transform.minModelX(),
                            transform.minModelY(),
                            maskLayer,
                            path.invertedMask());
                }
                if (overlays.isolate() && hasTargets) {
                    continue;
                }
                final RenderArtPath effectivePath = (overlays.dimBackground() && hasTargets)
                        ? new RenderArtPath(
                                path.id(),
                                path.name(),
                                path.parentDeformerId(),
                                path.drawOrder(),
                                path.stableOrder(),
                                (float) clamp01(path.opacity() * overlays.backgroundDimOpacity()),
                                path.visibleInHierarchy(),
                                path.closed(),
                                path.curveType(),
                                path.points(),
                                path.blendMode(),
                                path.multiplyColor(),
                                path.screenColor(),
                                path.maskIds(),
                                path.invertedMask())
                        : path;
                final double[] pathAabb = rasterizeArtPathToRegion(
                        canvas,
                        0,
                        0,
                        outWidth,
                        outHeight,
                        effectivePath,
                        transform.scale(),
                        transform.offsetX(),
                        transform.offsetY(),
                        transform.minModelX(),
                        transform.minModelY(),
                        maskLayer,
                        effectivePath.invertedMask());
                if (activeLayers != null && pathAabb != null) {
                    activeLayers.add(new McpPixelDiagnostics.ActiveLayer(
                            effectivePath.id(),
                            effectivePath.name(),
                            McpPixelDiagnostics.KIND_ART_PATH,
                            effectivePath.drawOrder(),
                            effectivePath.blendMode(),
                            effectivePath.maskIds(),
                            effectivePath.invertedMask(),
                            maskLayer,
                            pathAabb[0],
                            pathAabb[1],
                            pathAabb[2],
                            pathAabb[3],
                            null,
                            effectivePath.opacity(),
                            null,
                            null,
                            0,
                            effectivePath));
                }
                continue;
            }
            final InspectMesh inspectMesh = entry.inspectMesh();
            final RenderMesh mesh = inspectMesh.renderMesh();
            final boolean isBackground = hasTargets && !inspectMesh.isTarget();
            final boolean skipInDisplay = overlays.isolate() && isBackground;
            final float effectiveOpacity = (overlays.dimBackground() && isBackground)
                    ? (float) clamp01(mesh.opacity() * overlays.backgroundDimOpacity())
                    : mesh.opacity();
            final float[] pos = mesh.positions();
            final float[] uvs = mesh.uvs();
            final int[] indices = mesh.indices();
            final int vertexCount = pos.length / 2;
            final int uvVertexCount = uvs.length / 2;
            final double[] sx = new double[vertexCount];
            final double[] sy = new double[vertexCount];
            double meshMinX = Double.POSITIVE_INFINITY;
            double meshMinY = Double.POSITIVE_INFINITY;
            double meshMaxX = Double.NEGATIVE_INFINITY;
            double meshMaxY = Double.NEGATIVE_INFINITY;
            for (int v = 0; v < vertexCount; v++) {
                final double px = transform.modelToPixelX(pos[v * 2]);
                final double py = transform.modelToPixelY(pos[v * 2 + 1]);
                sx[v] = px;
                sy[v] = py;
                if (Double.isFinite(px) && Double.isFinite(py)) {
                    meshMinX = Math.min(meshMinX, px);
                    meshMinY = Math.min(meshMinY, py);
                    meshMaxX = Math.max(meshMaxX, px);
                    meshMaxY = Math.max(meshMaxY, py);
                }
            }
            final boolean intersectsView = Double.isFinite(meshMinX)
                    && Double.isFinite(meshMinY)
                    && meshMaxX >= 0.0
                    && meshMinX <= outWidth
                    && meshMaxY >= 0.0
                    && meshMinY <= outHeight;
            final boolean canRasterClean = rasterAlteredByOverlays
                    && intersectsView
                    && mesh.pixels() != null
                    && mesh.opacity() > 0.0F
                    && indices.length >= 3;
            final boolean canRasterDisplay = !skipInDisplay
                    && intersectsView
                    && mesh.pixels() != null
                    && effectiveOpacity > 0.0F
                    && indices.length >= 3;
            if (canRasterClean || canRasterDisplay) {
                final int texturedVerts = Math.min(vertexCount, uvVertexCount);
                final McpClippingMaskBuffer.MaskLayer maskLayer = maskBuffer.resolveMaskAlpha(mesh.maskIds());
                for (int t = 0; t + 2 < indices.length; t += 3) {
                    final int i0 = indices[t];
                    final int i1 = indices[t + 1];
                    final int i2 = indices[t + 2];
                    if (i0 < 0
                            || i1 < 0
                            || i2 < 0
                            || i0 >= texturedVerts
                            || i1 >= texturedVerts
                            || i2 >= texturedVerts) {
                        continue;
                    }
                    if (canRasterClean) {
                        rasterizeTriangle(
                                cleanCanvas,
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
                    if (canRasterDisplay) {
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
                                effectiveOpacity,
                                mesh.blendMode(),
                                mesh.multiplyColor(),
                                mesh.screenColor(),
                                maskLayer,
                                mesh.invertedMask());
                    }
                }
                if (canRasterDisplay && activeLayers != null) {
                    activeLayers.add(new McpPixelDiagnostics.ActiveLayer(
                            mesh.id(),
                            mesh.name(),
                            McpPixelDiagnostics.KIND_ART_MESH,
                            mesh.drawOrder(),
                            mesh.blendMode(),
                            mesh.maskIds(),
                            mesh.invertedMask(),
                            maskLayer,
                            meshMinX,
                            meshMinY,
                            meshMaxX,
                            meshMaxY,
                            mesh,
                            effectiveOpacity,
                            sx,
                            sy,
                            vertexCount,
                            null));
                }
            }
            if (skipInDisplay) {
                continue;
            }
            PixelBounds meshBounds = null;
            if (intersectsView) {
                final int bx0 = clampInt((int) Math.floor(meshMinX), 0, outWidth - 1);
                final int by0 = clampInt((int) Math.floor(meshMinY), 0, outHeight - 1);
                final int bx1 = clampInt((int) Math.ceil(meshMaxX), bx0 + 1, outWidth);
                final int by1 = clampInt((int) Math.ceil(meshMaxY), by0 + 1, outHeight);
                meshBounds = new PixelBounds(bx0, by0, Math.max(1, bx1 - bx0), Math.max(1, by1 - by0));
            }
            final Integer overlayIdx = overlays.bounds() && meshBounds != null ? ++overlayCounter : null;
            renderedInfos.add(new RenderedMeshInfo(
                    mesh.id(),
                    mesh.name(),
                    mesh.parentDeformerId(),
                    mesh.drawOrder(),
                    effectiveOpacity,
                    mesh.visibleInHierarchy(),
                    meshBounds,
                    overlayIdx));
            if (intersectsView) {
                projectedMeshes.add(new ProjectedInspectMesh(inspectMesh, sx, sy, vertexCount));
            }
        }

        final McpPixelDiagnostics.Report pixelDiagnosticsReport = pixelDiagnostics == null
                ? null
                : McpPixelDiagnostics.analyze(pixelDiagnostics, canvas, outWidth, outHeight, transform, activeLayers);

        final BufferedImage out = new BufferedImage(outWidth, outHeight, BufferedImage.TYPE_INT_ARGB);
        out.setRGB(0, 0, outWidth, outHeight, canvas, 0, outWidth);

        final McpWeightOverlayRenderer.PreparedWeights preparedWeights = overlays.hasWeightOverlays()
                ? McpWeightOverlayRenderer.prepare(
                        projectedMeshes,
                        weightSnapshot,
                        overlays.weights(),
                        hasTargets && overlays.targetOnly(),
                        cancellationCheck)
                : null;
        if (preparedWeights != null && overlays.weightHeatmap()) {
            McpWeightOverlayRenderer.drawWeightHeatmap(
                    out, projectedMeshes, preparedWeights, hasTargets && overlays.targetOnly(), cancellationCheck);
        }
        StrainSummary strainSummary = null;
        if (overlays.strain()) {
            strainSummary = drawStrainOverlay(out, projectedMeshes, hasTargets && overlays.targetOnly());
        }
        TexelDensitySummary texelDensitySummary = null;
        if (overlays.texelDensity()) {
            texelDensitySummary = drawTexelDensityOverlay(
                    out, projectedMeshes, hasTargets && overlays.targetOnly(), overlays.texelDensityReference());
        }
        if (overlays.wireframe()) {
            drawWireframeOverlay(out, projectedMeshes, hasTargets, overlays.targetOnly());
        }
        int renderedDeformerCount = 0;
        if (overlays.deformers() && !deformers.isEmpty()) {
            renderedDeformerCount = drawDeformerOverlay(out, deformers, transform, hasTargets && overlays.targetOnly());
        }
        if (preparedWeights != null && overlays.weightPies()) {
            McpWeightOverlayRenderer.drawWeightPies(
                    out, projectedMeshes, preparedWeights, hasTargets && overlays.targetOnly(), cancellationCheck);
        }
        if (overlays.bounds()) {
            drawBoundsOverlay(out, renderedInfos);
        }
        final McpWeightOverlayRenderer.WeightSummary weightSummary =
                preparedWeights == null ? null : preparedWeights.toSummary();
        return new InspectResult(
                out,
                transform,
                List.copyOf(renderedInfos),
                strainSummary,
                renderedDeformerCount,
                pixelDiagnosticsReport,
                weightSummary,
                cleanCanvas,
                texelDensitySummary);
    }

    /**
     * Resolves CPU triangle hit-picking for one or more query points against evaluated ArtMesh
     * geometry, returning ordered top-to-bottom ArtMesh hits with barycentric coordinates, sampled
     * alpha, and parent Deformer/Part chains.
     * @param meshes the meshes
     * @param deformerNodes the deformer nodes
     * @param deformerParents the deformer parents
     * @param partNodes the part nodes
     * @param partParents the part parents
     * @param queryPoints the query points
     * @param transform the transform
     * @param radiusModel the radius model
     * @param includeTransparent the include transparent
     * @param maxHitsPerPoint the max hits per point
     * @return the result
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
        return pickPoints(
                meshes,
                Map.of(),
                Set.of(),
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
     * Resolves CPU triangle hit-picking with clipping-mask coverage modulation and optional target
     * ArtMesh filtering.
     * @param meshes the meshes
     * @param extraMaskMeshes the extra mask meshes
     * @param targetArtMeshIds the target art mesh ids
     * @param deformerNodes the deformer nodes
     * @param deformerParents the deformer parents
     * @param partNodes the part nodes
     * @param partParents the part parents
     * @param queryPoints the query points
     * @param transform the transform
     * @param radiusModel the radius model
     * @param includeTransparent the include transparent
     * @param maxHitsPerPoint the max hits per point
     * @return the result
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
        final Map<String, PickMesh> maskMeshesById = new HashMap<>(meshes.size() + extraMaskMeshes.size());
        maskMeshesById.putAll(extraMaskMeshes);
        for (PickMesh mesh : meshes) {
            maskMeshesById.putIfAbsent(mesh.id(), mesh);
        }
        final boolean filterTargets = targetArtMeshIds != null && !targetArtMeshIds.isEmpty();
        final List<PickMesh> topToBottom = new ArrayList<>(meshes.size());
        for (PickMesh mesh : meshes) {
            if (!filterTargets || targetArtMeshIds.contains(mesh.id())) {
                topToBottom.add(mesh);
            }
        }
        topToBottom.sort(Comparator.comparingInt(PickMesh::drawOrder)
                .reversed()
                .thenComparing(Comparator.comparingInt(PickMesh::stableOrder).reversed()));

        final double[][] meshAabbs = new double[topToBottom.size()][];
        for (int i = 0; i < topToBottom.size(); i++) {
            final PickMesh mesh = topToBottom.get(i);
            final double[] precomputed = mesh.aabb();
            meshAabbs[i] = (precomputed != null && precomputed.length >= 4)
                    ? precomputed
                    : computePositionAabb(mesh.positions());
        }

        final Map<String, List<ChainNode>> deformerChainCache = new HashMap<>();
        final Map<String, List<ChainNode>> partChainCache = new HashMap<>();
        final List<PickPointResult> results = new ArrayList<>(queryPoints.size());
        final double[] texCoord = new double[2];
        final ClosestTriangleScratch closestScratch = new ClosestTriangleScratch();
        // Un-inverted mask coverage per mask group at the current query point; masks shared by
        // several meshes are then evaluated once per point instead of once per mesh. Cleared per
        // point because a different point means a different coverage.
        final Map<List<String>, Double> maskCoverageCache = new HashMap<>();

        for (PickQueryPoint query : queryPoints) {
            maskCoverageCache.clear();
            final double mx = transform != null ? transform.pixelToModelX(query.x()) : query.x();
            final double my = transform != null ? transform.pixelToModelY(query.y()) : query.y();
            final PickQueryPoint modelPoint = new PickQueryPoint(mx, my);
            final List<PickHit> hits = new ArrayList<>();
            int exactHitCount = 0;

            if (maxHitsPerPoint > 0) {
                for (int mIdx = 0; mIdx < topToBottom.size(); mIdx++) {
                    final double[] aabb = meshAabbs[mIdx];
                    if (aabb == null
                            || mx < aabb[0] - radiusModel
                            || mx > aabb[2] + radiusModel
                            || my < aabb[1] - radiusModel
                            || my > aabb[3] + radiusModel) {
                        continue;
                    }
                    final PickMesh mesh = topToBottom.get(mIdx);
                    final float[] pos = mesh.positions();
                    final float[] uvs = mesh.uvs();
                    final int[] indices = mesh.indices();
                    final int vertexCount = pos.length / 2;
                    final int uvCount = uvs.length / 2;
                    if (vertexCount < 3 || indices.length < 3) {
                        continue;
                    }

                    boolean hasBest = false;
                    int bestTriIndex = -1;
                    int bestI0 = 0;
                    int bestI1 = 0;
                    int bestI2 = 0;
                    double bestW0 = 0.0;
                    double bestW1 = 0.0;
                    double bestW2 = 0.0;
                    double bestHitX = 0.0;
                    double bestHitY = 0.0;
                    double bestDist = Double.POSITIVE_INFINITY;
                    double bestU = 0.0;
                    double bestV = 0.0;
                    boolean bestHasSampledAlpha = false;
                    double bestSampledAlpha = 0.0;
                    double bestEffectiveAlpha = Double.NEGATIVE_INFINITY;
                    double searchLimit = radiusModel;

                    for (int t = 0; t + 2 < indices.length; t += 3) {
                        final int i0 = indices[t];
                        final int i1 = indices[t + 1];
                        final int i2 = indices[t + 2];
                        if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vertexCount || i1 >= vertexCount || i2 >= vertexCount) {
                            continue;
                        }
                        final double x0 = pos[i0 * 2];
                        final double y0 = pos[i0 * 2 + 1];
                        final double x1 = pos[i1 * 2];
                        final double y1 = pos[i1 * 2 + 1];
                        final double x2 = pos[i2 * 2];
                        final double y2 = pos[i2 * 2 + 1];

                        final double triMinX = Math.min(x0, Math.min(x1, x2));
                        final double triMaxX = Math.max(x0, Math.max(x1, x2));
                        final double triMinY = Math.min(y0, Math.min(y1, y2));
                        final double triMaxY = Math.max(y0, Math.max(y1, y2));
                        final double marginX =
                                searchLimit + MIN_EXTENT_EPSILON + (triMaxX - triMinX) * (2.0 * MIN_AREA_EPSILON);
                        final double marginY =
                                searchLimit + MIN_EXTENT_EPSILON + (triMaxY - triMinY) * (2.0 * MIN_AREA_EPSILON);
                        if (mx < triMinX - marginX
                                || mx > triMaxX + marginX
                                || my < triMinY - marginY
                                || my > triMaxY + marginY) {
                            continue;
                        }

                        final double area = edgeFunction(x0, y0, x1, y1, x2, y2);
                        if (!Double.isFinite(area) || Math.abs(area) < MIN_AREA_EPSILON) {
                            continue;
                        }
                        final double invArea = 1.0 / area;
                        double w0 = edgeFunction(x1, y1, x2, y2, mx, my) * invArea;
                        double w1 = edgeFunction(x2, y2, x0, y0, mx, my) * invArea;
                        double w2 = 1.0 - w0 - w1;
                        final double dist;
                        final double hitX;
                        final double hitY;
                        if (w0 >= -MIN_AREA_EPSILON && w1 >= -MIN_AREA_EPSILON && w2 >= -MIN_AREA_EPSILON) {
                            w0 = clamp01(w0);
                            w1 = clamp01(w1);
                            w2 = clamp01(1.0 - w0 - w1);
                            dist = 0.0;
                            hitX = mx;
                            hitY = my;
                        } else if (radiusModel > 0.0) {
                            if (!findClosestPointOnTriangleWithin(
                                    mx, my, x0, y0, x1, y1, x2, y2, searchLimit, radiusModel, closestScratch)) {
                                continue;
                            }
                            dist = closestScratch.distance;
                            hitX = closestScratch.x;
                            hitY = closestScratch.y;
                            w0 = closestScratch.w0;
                            w1 = closestScratch.w1;
                            w2 = closestScratch.w2;
                        } else {
                            continue;
                        }

                        if (hasBest && dist > bestDist + MIN_EXTENT_EPSILON) {
                            continue;
                        }

                        final double u;
                        final double v;
                        if (i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                            u = w0 * uvs[i0 * 2] + w1 * uvs[i1 * 2] + w2 * uvs[i2 * 2];
                            v = w0 * uvs[i0 * 2 + 1] + w1 * uvs[i1 * 2 + 1] + w2 * uvs[i2 * 2 + 1];
                        } else {
                            u = 0.0;
                            v = 0.0;
                        }
                        final boolean hasSampledAlpha;
                        final double sampledAlphaValue;
                        double effectiveAlpha;
                        if (mesh.pixels() != null && i0 < uvCount && i1 < uvCount && i2 < uvCount) {
                            mesh.pixels().uvToPixel(u, v, texCoord);
                            final int sampled = sampleBilinear(mesh.pixels(), texCoord[0], texCoord[1]);
                            final double alpha = ((sampled >>> ALPHA_SHIFT) & CHANNEL_MASK) / CHANNEL_SCALE;
                            hasSampledAlpha = true;
                            sampledAlphaValue = alpha;
                            effectiveAlpha = alpha * mesh.opacity();
                        } else {
                            hasSampledAlpha = false;
                            sampledAlphaValue = 0.0;
                            effectiveAlpha = mesh.opacity();
                        }
                        if (!mesh.maskIds().isEmpty()) {
                            final double maskCoverage;
                            if (hitX == mx && hitY == my) {
                                // Exact hit at the query point: the coverage only depends on the
                                // mask group, so several meshes sharing masks reuse one result.
                                final List<String> maskIds = mesh.maskIds();
                                Double rawCoverage = maskCoverageCache.get(maskIds);
                                if (rawCoverage == null) {
                                    rawCoverage = McpClippingMaskBuffer.evaluateModelPointRawCoverage(
                                            mx, my, maskIds, maskMeshesById);
                                    maskCoverageCache.put(maskIds, rawCoverage);
                                }
                                maskCoverage = mesh.invertedMask()
                                        ? McpClippingMaskBuffer.invertCoverage(rawCoverage)
                                        : rawCoverage;
                            } else {
                                // Radius pick landed on another point: evaluate there, and never
                                // store it under the query point.
                                maskCoverage = McpClippingMaskBuffer.evaluateModelPointCoverage(
                                        hitX, hitY, mesh.maskIds(), mesh.invertedMask(), maskMeshesById);
                            }
                            effectiveAlpha *= maskCoverage;
                        }
                        if (!includeTransparent && effectiveAlpha <= MIN_EXTENT_EPSILON) {
                            continue;
                        }
                        if (!hasBest
                                || dist < bestDist - MIN_EXTENT_EPSILON
                                || (Math.abs(dist - bestDist) <= MIN_EXTENT_EPSILON
                                        && effectiveAlpha > bestEffectiveAlpha)) {
                            hasBest = true;
                            bestTriIndex = t / 3;
                            bestI0 = i0;
                            bestI1 = i1;
                            bestI2 = i2;
                            bestW0 = w0;
                            bestW1 = w1;
                            bestW2 = w2;
                            bestHitX = hitX;
                            bestHitY = hitY;
                            bestDist = dist;
                            bestU = u;
                            bestV = v;
                            bestHasSampledAlpha = hasSampledAlpha;
                            bestSampledAlpha = sampledAlphaValue;
                            bestEffectiveAlpha = effectiveAlpha;
                            searchLimit = Math.min(radiusModel, bestDist + MIN_EXTENT_EPSILON);
                            if (bestDist == 0.0
                                    && (mesh.pixels() == null
                                            || bestEffectiveAlpha >= mesh.opacity() - MIN_AREA_EPSILON)) {
                                break;
                            }
                        }
                    }
                    if (hasBest) {
                        final Double distPx = transform != null ? bestDist * transform.scale() : null;
                        final List<ChainNode> deformerChain = resolveChain(
                                mesh.parentDeformerId(), deformerNodes, deformerParents, deformerChainCache);
                        final List<ChainNode> partChain =
                                resolveChain(mesh.parentPartId(), partNodes, partParents, partChainCache);
                        hits.add(new PickHit(
                                mesh.id(),
                                mesh.name(),
                                mesh.drawOrder(),
                                mesh.stableOrder(),
                                mesh.opacity(),
                                mesh.visibleInHierarchy(),
                                bestTriIndex,
                                bestI0,
                                bestI1,
                                bestI2,
                                bestW0,
                                bestW1,
                                bestW2,
                                bestHitX,
                                bestHitY,
                                bestDist,
                                distPx,
                                bestU,
                                bestV,
                                bestHasSampledAlpha ? bestSampledAlpha : null,
                                bestEffectiveAlpha,
                                mesh.parentDeformerId(),
                                deformerChain,
                                mesh.parentPartId(),
                                partChain));
                        if (bestDist <= MIN_EXTENT_EPSILON) {
                            exactHitCount++;
                            if (exactHitCount >= maxHitsPerPoint) {
                                break;
                            }
                        }
                    }
                }
            }

            hits.sort((a, b) -> {
                final boolean aExact = a.distanceModel() <= MIN_EXTENT_EPSILON;
                final boolean bExact = b.distanceModel() <= MIN_EXTENT_EPSILON;
                if (aExact != bExact) {
                    return aExact ? -1 : 1;
                }
                if (!aExact) {
                    final int byDist = Double.compare(a.distanceModel(), b.distanceModel());
                    if (byDist != 0) {
                        return byDist;
                    }
                }
                final int byDraw = Integer.compare(b.drawOrder(), a.drawOrder());
                if (byDraw != 0) {
                    return byDraw;
                }
                return Integer.compare(b.stableOrder(), a.stableOrder());
            });
            final List<PickHit> bounded =
                    hits.size() > maxHitsPerPoint ? List.copyOf(hits.subList(0, maxHitsPerPoint)) : List.copyOf(hits);
            results.add(new PickPointResult(query, modelPoint, bounded));
        }
        return List.copyOf(results);
    }

    private record InspectDrawEntry(
            int drawOrder, int kindOrder, int stableOrder, InspectMesh inspectMesh, RenderArtPath artPath) {}

    record ProjectedInspectMesh(InspectMesh mesh, double[] sx, double[] sy, int vertexCount) {}

    private static final class ClosestTriangleScratch {
        double x;
        double y;
        double w0;
        double w1;
        double w2;
        double distance;
    }

    private static ViewTransform computeViewTransform(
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

    private static ModelRoi computeMeshBounds(final List<InspectMesh> meshes, final boolean targetsOnly) {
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

    private static ModelRoi computeArtPathBounds(final List<RenderArtPath> artPaths) {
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

    private static ModelRoi computeDeformerBounds(
            final List<DeformerOverlayNode> deformers, final boolean targetsOnly) {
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

    private static StrainSummary drawStrainOverlay(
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
                if (restPos == null || restPos.length != evalPos.length || indices.length < 3) {
                    continue;
                }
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
                    final double rx0 = restPos[i0 * 2];
                    final double ry0 = restPos[i0 * 2 + 1];
                    final double rx1 = restPos[i1 * 2];
                    final double ry1 = restPos[i1 * 2 + 1];
                    final double rx2 = restPos[i2 * 2];
                    final double ry2 = restPos[i2 * 2 + 1];
                    final double ex0 = evalPos[i0 * 2];
                    final double ey0 = evalPos[i0 * 2 + 1];
                    final double ex1 = evalPos[i1 * 2];
                    final double ey1 = evalPos[i1 * 2 + 1];
                    final double ex2 = evalPos[i2 * 2];
                    final double ey2 = evalPos[i2 * 2 + 1];

                    final double restArea = edgeFunction(rx0, ry0, rx1, ry1, rx2, ry2);
                    final double evalArea = edgeFunction(ex0, ey0, ex1, ey1, ex2, ey2);
                    if (!Double.isFinite(restArea) || !Double.isFinite(evalArea)) {
                        continue;
                    }
                    final boolean inverted = Math.abs(restArea) > MIN_AREA_EPSILON
                            && ((restArea > 0.0 && evalArea < -MIN_AREA_EPSILON)
                                    || (restArea < 0.0 && evalArea > MIN_AREA_EPSILON));
                    final double strain;
                    if (inverted) {
                        strain = 1.0;
                        invertedCount++;
                    } else {
                        final double s01 = edgeLogStretch(rx0, ry0, rx1, ry1, ex0, ey0, ex1, ey1);
                        final double s12 = edgeLogStretch(rx1, ry1, rx2, ry2, ex1, ey1, ex2, ey2);
                        final double s20 = edgeLogStretch(rx2, ry2, rx0, ry0, ex2, ey2, ex0, ey0);
                        strain = clamp01(Math.max(s01, Math.max(s12, s20)) / STRAIN_LOG_SCALE);
                    }
                    evaluatedCount++;
                    strainSum += strain;
                    if (strain > maxStrain) {
                        maxStrain = strain;
                    }
                    if (strain >= HIGH_STRAIN_THRESHOLD) {
                        highStrainCount++;
                    }
                    final Path2D.Double tri = new Path2D.Double();
                    tri.moveTo(pm.sx()[i0], pm.sy()[i0]);
                    tri.lineTo(pm.sx()[i1], pm.sy()[i1]);
                    tri.lineTo(pm.sx()[i2], pm.sy()[i2]);
                    tri.closePath();
                    g.setColor(strainHeatmapColor(strain, inverted));
                    g.fill(tri);
                }
            }
        } finally {
            g.dispose();
        }
        final double meanStrain = evaluatedCount > 0 ? strainSum / evaluatedCount : 0.0;
        return new StrainSummary(maxStrain, meanStrain, evaluatedCount, highStrainCount, invertedCount);
    }

    private static final int TEXEL_DENSITY_OVERLAY_ALPHA = 140;

    private static TexelDensitySummary drawTexelDensityOverlay(
            final BufferedImage image,
            final List<ProjectedInspectMesh> meshes,
            final boolean targetOnly,
            final McpTexelDensityProjection.ReferenceOption referenceOption) {
        final McpTexelDensityProjection.ReferenceOption effectiveRef =
                referenceOption == null ? McpTexelDensityProjection.ReferenceOption.DEFAULT : referenceOption;
        final List<TexelDensityAnalyzer.MeshSample> samples = new ArrayList<>(meshes.size());
        for (final ProjectedInspectMesh pm : meshes) {
            if (targetOnly && !pm.mesh().isTarget()) {
                continue;
            }
            final RenderMesh rm = pm.mesh().renderMesh();
            final TexturePixels pixels = rm.pixels();
            if (pixels == null || pixels.width() <= 0 || pixels.height() <= 0) {
                continue;
            }
            samples.add(new TexelDensityAnalyzer.MeshSample(
                    rm.id(),
                    rm.name(),
                    "",
                    pixels.width(),
                    pixels.height(),
                    1.0,
                    rm.positions(),
                    rm.uvs(),
                    rm.indices()));
        }
        final TexelDensitySummary summary = TexelDensityAnalyzer.summarize(
                samples,
                effectiveRef.customReference(),
                effectiveRef.useMedian(),
                TexelDensityAnalyzer.DEFAULT_MAX_OUTLIERS);
        if (summary.evaluatedCount() == 0) {
            return summary;
        }
        final Map<String, ArtMeshTexelDensity> byId =
                new HashMap<>(summary.entries().size());
        for (final ArtMeshTexelDensity entry : summary.entries()) {
            byId.put(entry.artMeshId(), entry);
        }
        final Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (final ProjectedInspectMesh pm : meshes) {
                if (targetOnly && !pm.mesh().isTarget()) {
                    continue;
                }
                final RenderMesh rm = pm.mesh().renderMesh();
                final ArtMeshTexelDensity density = byId.get(rm.id());
                if (density == null) {
                    continue;
                }
                final int[] indices = rm.indices();
                if (indices == null || indices.length < 3) {
                    continue;
                }
                final int rgb = TexelDensityAnalyzer.heatToRgb(density.heat());
                g.setColor(new java.awt.Color(
                        (rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, TEXEL_DENSITY_OVERLAY_ALPHA));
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
                    final Path2D.Double tri = new Path2D.Double();
                    tri.moveTo(pm.sx()[i0], pm.sy()[i0]);
                    tri.lineTo(pm.sx()[i1], pm.sy()[i1]);
                    tri.lineTo(pm.sx()[i2], pm.sy()[i2]);
                    tri.closePath();
                    g.fill(tri);
                }
            }
        } finally {
            g.dispose();
        }
        return summary;
    }

    private static double edgeLogStretch(
            final double rx0,
            final double ry0,
            final double rx1,
            final double ry1,
            final double ex0,
            final double ey0,
            final double ex1,
            final double ey1) {
        final double restLen = Math.hypot(rx1 - rx0, ry1 - ry0);
        if (restLen < MIN_REST_EDGE_EPSILON) {
            return 0.0;
        }
        final double evalLen = Math.hypot(ex1 - ex0, ey1 - ey0);
        final double ratio = Math.max(1.0e-4, evalLen / restLen);
        return Math.abs(Math.log(ratio));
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
        final int alpha = clampInt((int) Math.round(55 + strain * 115), 40, 175);
        return new java.awt.Color(clampByte(r), clampByte(g), clampByte(b), alpha);
    }

    private static void drawWireframeOverlay(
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

    private static int drawDeformerOverlay(
            final BufferedImage image,
            final List<DeformerOverlayNode> deformers,
            final ViewTransform transform,
            final boolean targetOnly) {
        final Map<String, Integer> chainColors = new HashMap<>();
        final Map<String, double[]> anchorById = new HashMap<>();
        for (DeformerOverlayNode node : deformers) {
            chainColors.computeIfAbsent(
                    node.chainRootId() == null ? node.id() : node.chainRootId(),
                    ignored -> OVERLAY_PALETTE[chainColors.size() % OVERLAY_PALETTE.length]);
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
                        node.chainRootId() == null ? node.id() : node.chainRootId(), OVERLAY_PALETTE[0]);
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

    private static List<ChainNode> resolveChain(
            final String startId,
            final Map<String, ChainNode> nodes,
            final Map<String, String> parents,
            final Map<String, List<ChainNode>> cache) {
        if (startId == null) {
            return List.of();
        }
        final List<ChainNode> cached = cache.get(startId);
        if (cached != null) {
            return cached;
        }
        final List<ChainNode> chain = new ArrayList<>();
        final java.util.Set<String> visited = new java.util.HashSet<>();
        String current = startId;
        while (current != null && visited.add(current)) {
            final ChainNode node = nodes.get(current);
            if (node != null) {
                chain.add(node);
            } else {
                chain.add(new ChainNode(current, current, null));
            }
            current = parents.get(current);
        }
        final List<ChainNode> immutable = List.copyOf(chain);
        cache.put(startId, immutable);
        return immutable;
    }

    private static boolean findClosestPointOnTriangleWithin(
            final double px,
            final double py,
            final double ax,
            final double ay,
            final double bx,
            final double by,
            final double cx,
            final double cy,
            final double maxDist,
            final double radiusModel,
            final ClosestTriangleScratch out) {
        final double abx = bx - ax;
        final double aby = by - ay;
        final double abLenSq = abx * abx + aby * aby;
        final double t0 = abLenSq <= MIN_AREA_EPSILON ? 0.0 : clamp01(((px - ax) * abx + (py - ay) * aby) / abLenSq);
        double bestX = ax + t0 * abx;
        double bestY = ay + t0 * aby;
        final double dx0 = px - bestX;
        final double dy0 = py - bestY;
        double bestDistSq = dx0 * dx0 + dy0 * dy0;
        double bestT = t0;
        int bestEdge = 0;

        final double bcx = cx - bx;
        final double bcy = cy - by;
        final double bcLenSq = bcx * bcx + bcy * bcy;
        final double t1 = bcLenSq <= MIN_AREA_EPSILON ? 0.0 : clamp01(((px - bx) * bcx + (py - by) * bcy) / bcLenSq);
        final double x1 = bx + t1 * bcx;
        final double y1 = by + t1 * bcy;
        final double dx1 = px - x1;
        final double dy1 = py - y1;
        final double distSq1 = dx1 * dx1 + dy1 * dy1;
        if (distSq1 < bestDistSq) {
            bestX = x1;
            bestY = y1;
            bestDistSq = distSq1;
            bestT = t1;
            bestEdge = 1;
        }

        final double cax = ax - cx;
        final double cay = ay - cy;
        final double caLenSq = cax * cax + cay * cay;
        final double t2 = caLenSq <= MIN_AREA_EPSILON ? 0.0 : clamp01(((px - cx) * cax + (py - cy) * cay) / caLenSq);
        final double x2 = cx + t2 * cax;
        final double y2 = cy + t2 * cay;
        final double dx2 = px - x2;
        final double dy2 = py - y2;
        final double distSq2 = dx2 * dx2 + dy2 * dy2;
        if (distSq2 < bestDistSq) {
            bestX = x2;
            bestY = y2;
            bestDistSq = distSq2;
            bestT = t2;
            bestEdge = 2;
        }

        final double maxDistSq = Math.nextUp(maxDist * maxDist);
        if (!(bestDistSq <= maxDistSq)) {
            return false;
        }
        final double dist = Math.sqrt(bestDistSq);
        if (!(dist <= radiusModel && dist <= maxDist)) {
            return false;
        }
        out.x = bestX;
        out.y = bestY;
        out.distance = dist;
        if (bestEdge == 0) {
            out.w0 = 1.0 - bestT;
            out.w1 = bestT;
            out.w2 = 0.0;
        } else if (bestEdge == 1) {
            out.w0 = 0.0;
            out.w1 = 1.0 - bestT;
            out.w2 = bestT;
        } else {
            out.w0 = bestT;
            out.w1 = 0.0;
            out.w2 = 1.0 - bestT;
        }
        return true;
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

    private static void rasterizeArtPath(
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
