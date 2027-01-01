package dev.turboism.plugin.mcp.geometry.raster;

import static dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes.*;
import static dev.turboism.plugin.mcp.geometry.raster.McpRasterPickTypes.*;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Full-model inspection rasterization and overlay rendering helpers for {@link McpMeshRasterizer}. */
public final class McpMeshRasterizerInspectOverlay {

    static final float OVERLAY_STROKE_WIDTH = 1.5F;
    static final int OVERLAY_FONT_SIZE = 11;
    static final int OVERLAY_LABEL_PAD_X = 3;
    static final int OVERLAY_LABEL_PAD_Y = 2;
    static final int OVERLAY_BG_ALPHA = 185;
    static final int OVERLAY_BORDER_ALPHA = 220;
    static final int[] OVERLAY_PALETTE = {0xE53935, 0x1E88E5, 0x43A047, 0xFB8C00, 0x8E24AA, 0x00ACC1, 0xD81B60, 0xF4511E
    };
    static final float WIREFRAME_TARGET_STROKE = 1.15F;
    static final float WIREFRAME_CONTEXT_STROKE = 0.75F;
    static final float DEFORMER_GRID_STROKE = 1.25F;
    static final float DEFORMER_AXIS_STROKE = 2.0F;
    static final double DEFORMER_PIVOT_RADIUS_PX = 5.0;
    static final double DEFORMER_AXIS_BASE_PX = 24.0;
    static final double DEFORMER_CONTROL_DOT_RADIUS_PX = 2.5;

    private McpMeshRasterizerInspectOverlay() {}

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
            ModelRoi computed = hasTargets ? McpMeshRasterizerViewport.computeMeshBounds(meshes, true) : null;
            if (computed == null && hasTargets) {
                computed = McpMeshRasterizerViewport.computeDeformerBounds(deformers, true);
            }
            if (computed == null) {
                computed = McpMeshRasterizerViewport.computeMeshBounds(meshes, false);
            }
            if (computed == null) {
                computed = McpMeshRasterizerViewport.computeArtPathBounds(artPaths);
            }
            if (computed == null) {
                computed = McpMeshRasterizerViewport.computeDeformerBounds(deformers, false);
            }
            if (computed == null) {
                throw new IllegalStateException("No finite evaluated vertex positions are available for rendering");
            }
            baseRoi = computed;
        }
        final ModelRoi framedRoi = baseRoi.padded(paddingModel);
        final ViewTransform transform = McpMeshRasterizerViewport.computeViewTransform(
                framedRoi, explicitWidth, explicitHeight, maxDimension, paddingPx);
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

        final List<McpMeshRasterizerOverlayDrawing.InspectDrawEntry> drawEntries =
                new ArrayList<>(meshes.size() + artPaths.size());
        for (InspectMesh inspectMesh : meshes) {
            final RenderMesh m = inspectMesh.renderMesh();
            drawEntries.add(new McpMeshRasterizerOverlayDrawing.InspectDrawEntry(
                    m.drawOrder(), 0, m.stableOrder(), inspectMesh, null));
        }
        for (RenderArtPath path : artPaths) {
            drawEntries.add(new McpMeshRasterizerOverlayDrawing.InspectDrawEntry(
                    path.drawOrder(), 1, path.stableOrder(), null, path));
        }
        drawEntries.sort(Comparator.comparingInt(McpMeshRasterizerOverlayDrawing.InspectDrawEntry::drawOrder)
                .thenComparingInt(McpMeshRasterizerOverlayDrawing.InspectDrawEntry::kindOrder)
                .thenComparingInt(McpMeshRasterizerOverlayDrawing.InspectDrawEntry::stableOrder));

        final List<ProjectedInspectMesh> projectedMeshes = new ArrayList<>(meshes.size());
        final List<McpPixelDiagnostics.ActiveLayer> activeLayers =
                pixelDiagnostics != null ? new ArrayList<>(drawEntries.size()) : null;
        int overlayCounter = 0;
        for (McpMeshRasterizerOverlayDrawing.InspectDrawEntry entry : drawEntries) {
            if (entry.artPath() != null) {
                final RenderArtPath path = entry.artPath();
                if (!path.visibleInHierarchy()
                        || path.opacity() <= 0.0F
                        || path.points().size() < 2) {
                    continue;
                }
                final McpClippingMaskBuffer.MaskLayer maskLayer = maskBuffer.resolveMaskAlpha(path.maskIds());
                if (rasterAlteredByOverlays) {
                    McpMeshRasterizerPrimitives.rasterizeArtPathToRegion(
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
                                (float) McpMeshRasterizerPrimitives.clamp01(
                                        path.opacity() * overlays.backgroundDimOpacity()),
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
                final double[] pathAabb = McpMeshRasterizerPrimitives.rasterizeArtPathToRegion(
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
                    ? (float) McpMeshRasterizerPrimitives.clamp01(mesh.opacity() * overlays.backgroundDimOpacity())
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
                        McpMeshRasterizerPrimitives.rasterizeTriangle(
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
                final int bx0 = McpMeshRasterizerPrimitives.clampInt((int) Math.floor(meshMinX), 0, outWidth - 1);
                final int by0 = McpMeshRasterizerPrimitives.clampInt((int) Math.floor(meshMinY), 0, outHeight - 1);
                final int bx1 = McpMeshRasterizerPrimitives.clampInt((int) Math.ceil(meshMaxX), bx0 + 1, outWidth);
                final int by1 = McpMeshRasterizerPrimitives.clampInt((int) Math.ceil(meshMaxY), by0 + 1, outHeight);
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
            McpWeightOverlayDrawingSupport.drawWeightHeatmap(
                    out, projectedMeshes, preparedWeights, hasTargets && overlays.targetOnly(), cancellationCheck);
        }
        StrainSummary strainSummary = null;
        if (overlays.strain()) {
            strainSummary = McpMeshRasterizerOverlayDrawing.drawStrainOverlay(
                    out, projectedMeshes, hasTargets && overlays.targetOnly());
        }
        if (overlays.wireframe()) {
            McpMeshRasterizerOverlayDrawing.drawWireframeOverlay(
                    out, projectedMeshes, hasTargets, overlays.targetOnly());
        }
        int renderedDeformerCount = 0;
        if (overlays.deformers() && !deformers.isEmpty()) {
            renderedDeformerCount = McpMeshRasterizerOverlayDrawing.drawDeformerOverlay(
                    out, deformers, transform, hasTargets && overlays.targetOnly());
        }
        if (preparedWeights != null && overlays.weightPies()) {
            McpWeightOverlayDrawingSupport.drawWeightPies(
                    out, projectedMeshes, preparedWeights, hasTargets && overlays.targetOnly(), cancellationCheck);
        }
        if (overlays.bounds()) {
            McpMeshRasterizerOverlayDrawing.drawBoundsOverlay(out, renderedInfos);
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
                cleanCanvas);
    }

    static void drawBoundsOverlay(final BufferedImage image, final List<RenderedMeshInfo> infos) {
        McpMeshRasterizerOverlayDrawing.drawBoundsOverlay(image, infos);
    }

    /**
     * Draws rectangular diagnostic overlays onto a rendered inspection image.
     *
     * @param image target buffered image
     * @param boxes pixel bounding boxes to draw
     */
    public static void drawRectOverlays(final BufferedImage image, final List<PixelBounds> boxes) {
        McpMeshRasterizerOverlayDrawing.drawRectOverlays(image, boxes);
    }
}
