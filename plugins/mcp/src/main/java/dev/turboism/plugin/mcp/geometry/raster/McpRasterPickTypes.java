package dev.turboism.plugin.mcp.geometry.raster;

import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Hit-testing and pick-query data types used by {@link McpMeshRasterizer}. */
public final class McpRasterPickTypes {

    private McpRasterPickTypes() {}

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

    /** Query rectangle in either pixel or model coordinates. */
    public record PickQueryRect(double minX, double minY, double maxX, double maxY) {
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

    /** Single ArtMesh rectangle intersection returned by CPU region hit-picking. */
    public record PickRectHit(
            String artMeshId,
            String name,
            int drawOrder,
            int stableOrder,
            float opacity,
            boolean visibleInHierarchy,
            PickQueryRect boundsModel,
            PickQueryRect intersectionBoundsModel,
            int intersectingTriangleCount,
            PickQueryPoint sampleModelPoint,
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
            out.put("boundsModel", boundsModel.toMap());
            out.put("intersectionBoundsModel", intersectionBoundsModel.toMap());
            out.put("intersectingTriangleCount", intersectingTriangleCount);
            out.put("sampleModelPoint", sampleModelPoint.toMap());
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

    /** All ordered hits resolved for one pick query rectangle. */
    public record PickRectResult(PickQueryRect queryRect, PickQueryRect modelRect, List<PickRectHit> hits) {
        /**
         * Handles to map.
         *
         * @return the result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("queryRect", queryRect.toMap());
            out.put("modelRect", modelRect.toMap());
            out.put("hitCount", hits.size());
            out.put("hits", hits.stream().map(PickRectHit::toMap).toList());
            return Map.copyOf(out);
        }
    }
}
