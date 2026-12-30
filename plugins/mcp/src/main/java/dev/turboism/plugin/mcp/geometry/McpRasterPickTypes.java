package dev.turboism.plugin.mcp.geometry;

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

    /**
     * Returns deformer chain nodes keyed by deformer ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of deformer ID to chain node
     */
    public static Map<String, ChainNode> deformerChainNodes(final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, ChainNode> nodes =
                new java.util.HashMap<>(snapshot.deformersById().size());
        for (McpSoftwarePoseEvaluator.DeformerNode node :
                snapshot.deformersById().values()) {
            final String kind = node.warpSnapshot() != null
                    ? "warp_deformer"
                    : (node.rotationSnapshot() != null || node.staticRotationForm() != null)
                            ? "rotation_deformer"
                            : "deformer";
            nodes.put(node.id(), new ChainNode(node.id(), node.name(), kind));
        }
        return Map.copyOf(nodes);
    }

    /**
     * Returns deformer parent IDs keyed by deformer ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of deformer ID to parent deformer ID
     */
    public static Map<String, String> deformerParentIds(final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, String> parents =
                new java.util.HashMap<>(snapshot.deformersById().size());
        for (McpSoftwarePoseEvaluator.DeformerNode node :
                snapshot.deformersById().values()) {
            if (node.parentDeformerId() != null) {
                parents.put(node.id(), node.parentDeformerId());
            }
        }
        return Map.copyOf(parents);
    }

    /**
     * Returns part chain nodes keyed by part ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of part ID to chain node
     */
    public static Map<String, ChainNode> partChainNodes(final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, ChainNode> nodes =
                new java.util.HashMap<>(snapshot.partsById().size());
        for (McpSoftwarePoseEvaluator.PartNode node : snapshot.partsById().values()) {
            nodes.put(node.id(), new ChainNode(node.id(), node.name(), null));
        }
        return Map.copyOf(nodes);
    }

    /**
     * Returns part parent IDs keyed by part ID for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @return map of part ID to parent part ID
     */
    public static Map<String, String> partParentIds(final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot) {
        final Map<String, String> parents =
                new java.util.HashMap<>(snapshot.partsById().size());
        for (McpSoftwarePoseEvaluator.PartNode node : snapshot.partsById().values()) {
            if (node.parentPartId() != null) {
                parents.put(node.id(), node.parentPartId());
            }
        }
        return Map.copyOf(parents);
    }

    /**
     * Resolves mixed ArtMesh, Deformer, Part, and Alias target IDs for off-UI-thread hit-picking.
     *
     * @param snapshot pose snapshot
     * @param targetIds requested target IDs (empty or {@code null} means unfiltered)
     * @return resolved set of target ArtMesh IDs, or {@code null} when unfiltered
     */
    public static java.util.Set<String> resolvePickTargetArtMeshIds(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot snapshot, final List<String> targetIds) {
        if (targetIds == null || targetIds.isEmpty()) {
            return null;
        }
        final java.util.Set<String> knownDrawables =
                new java.util.HashSet<>(snapshot.drawables().size());
        for (McpSoftwarePoseEvaluator.DrawableNode node : snapshot.drawables()) {
            knownDrawables.add(node.id());
        }
        final Map<String, dev.turboism.sdk.cubism.model.ModelObjectReference> rawAliasById =
                new java.util.HashMap<>(snapshot.aliases().size());
        for (McpSoftwarePoseEvaluator.AliasNode alias : snapshot.aliases()) {
            if (alias.referenceObject() != null) {
                rawAliasById.put(alias.id(), alias.referenceObject());
            }
        }
        final List<String> artMeshIds = new java.util.ArrayList<>();
        final List<String> deformerIds = new java.util.ArrayList<>();
        final List<String> partIds = new java.util.ArrayList<>();
        for (String rawId : targetIds) {
            dev.turboism.sdk.cubism.model.ModelObjectReference ref = rawAliasById.get(rawId);
            if (ref != null) {
                final java.util.Set<String> visited = new java.util.LinkedHashSet<>();
                visited.add(rawId);
                while (ref != null && ref.kind() == dev.turboism.sdk.cubism.model.ModelObjectKind.ALIAS) {
                    if (!visited.add(ref.id())) {
                        ref = null;
                        break;
                    }
                    ref = rawAliasById.get(ref.id());
                }
            }
            if (ref != null) {
                switch (ref.kind()) {
                    case ART_MESH -> artMeshIds.add(ref.id());
                    case WARP_DEFORMER, ROTATION_DEFORMER -> deformerIds.add(ref.id());
                    case PART -> partIds.add(ref.id());
                    default -> {
                        // Non-mesh alias target ignored.
                    }
                }
            } else if (knownDrawables.contains(rawId)) {
                artMeshIds.add(rawId);
            } else if (snapshot.deformersById().containsKey(rawId)) {
                deformerIds.add(rawId);
            } else if (snapshot.partsById().containsKey(rawId)) {
                partIds.add(rawId);
            } else {
                throw new java.util.NoSuchElementException("Target ID not found: " + rawId);
            }
        }
        return snapshot.resolveTargetArtMeshIds(artMeshIds, deformerIds, partIds, true, true);
    }
}
