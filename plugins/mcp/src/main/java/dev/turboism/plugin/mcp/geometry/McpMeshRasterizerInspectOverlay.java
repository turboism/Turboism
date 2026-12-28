package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpMeshRasterizer.*;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Full-model inspection rasterization and overlay rendering helpers for {@link McpMeshRasterizer}. */
final class McpMeshRasterizerInspectOverlay {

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
            McpWeightOverlayRenderer.drawWeightHeatmap(
                    out, projectedMeshes, preparedWeights, hasTargets && overlays.targetOnly(), cancellationCheck);
        }
        StrainSummary strainSummary = null;
        if (overlays.strain()) {
            strainSummary = drawStrainOverlay(out, projectedMeshes, hasTargets && overlays.targetOnly());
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
                cleanCanvas);
    }

    private record InspectDrawEntry(
            int drawOrder, int kindOrder, int stableOrder, InspectMesh inspectMesh, RenderArtPath artPath) {}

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
        final int lx = McpMeshRasterizerPrimitives.clampInt(box.x(), 0, Math.max(0, imageWidth - pillW));
        final int ly = McpMeshRasterizerPrimitives.clampInt(box.y(), 0, Math.max(0, imageHeight - pillH));
        g.setColor(bg);
        g.fillRect(lx, ly, pillW, pillH);
        g.setColor(java.awt.Color.WHITE);
        g.drawString(label, lx + OVERLAY_LABEL_PAD_X, ly + OVERLAY_LABEL_PAD_Y + textH - 1);
    }
}
