package dev.turboism.plugin.mcp.geometry.raster;

import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.RenderMesh;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.RenderedMeshInfo;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer.ViewTransform;
import java.awt.image.BufferedImage;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Inspect overlay and result data types used by {@link McpMeshRasterizer}. */
public final class McpRasterInspectTypes {

    private McpRasterInspectTypes() {}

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
}
