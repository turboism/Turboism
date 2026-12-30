package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpRasterInspectTypes.*;
import static dev.turboism.plugin.mcp.geometry.McpRasterPickTypes.*;

import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.image.BufferedImage;
import java.io.IOException;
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
        return McpMeshRasterizerViewport.rasterizeToViewportWithTransform(
                meshes,
                artPaths,
                fullWidth,
                fullHeight,
                crop,
                minModelX,
                minModelY,
                modelWidth,
                modelHeight,
                includeHidden);
    }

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
     * Resolves CPU triangle-vs-rectangle hit-picking with clipping-mask coverage modulation and
     * optional target ArtMesh filtering, returning ordered front-to-back ArtMesh hits.
     *
     * @param meshes evaluated ArtMesh snapshots
     * @param extraMaskMeshes hidden referenced mask meshes
     * @param targetArtMeshIds optional target ArtMesh ID filter
     * @param deformerNodes deformer metadata by ID
     * @param deformerParents deformer parent ID map
     * @param partNodes part metadata by ID
     * @param partParents part parent ID map
     * @param queryRects query rectangles in pixel or model space
     * @param transform optional pixel-to-model view transform
     * @param includeTransparent whether zero-alpha hits are included
     * @param maxHitsPerRect maximum hits returned per rectangle
     * @return ordered rectangle hit results
     */
    public static List<PickRectResult> pickRects(
            final List<PickMesh> meshes,
            final Map<String, PickMesh> extraMaskMeshes,
            final Set<String> targetArtMeshIds,
            final Map<String, ChainNode> deformerNodes,
            final Map<String, String> deformerParents,
            final Map<String, ChainNode> partNodes,
            final Map<String, String> partParents,
            final List<PickQueryRect> queryRects,
            final ViewTransform transform,
            final boolean includeTransparent,
            final int maxHitsPerRect) {
        return McpMeshRasterizerPicker.pickRects(
                meshes,
                extraMaskMeshes,
                targetArtMeshIds,
                deformerNodes,
                deformerParents,
                partNodes,
                partParents,
                queryRects,
                transform,
                includeTransparent,
                maxHitsPerRect);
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

    static int sampleBilinear(final TexturePixels pixels, final double tx, final double ty) {
        return McpMeshRasterizerPrimitives.sampleBilinear(pixels, tx, ty);
    }
}
