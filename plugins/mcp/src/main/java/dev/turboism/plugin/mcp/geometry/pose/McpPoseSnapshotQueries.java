package dev.turboism.plugin.mcp.geometry.pose;

import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.sdk.json.Json;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Query helpers extracted from {@link McpSoftwarePoseEvaluator.ModelPoseSnapshot}. */
public final class McpPoseSnapshotQueries {
    private McpPoseSnapshotQueries() {}

    static McpMeshRasterizer.ModelRoi viewportRoi(final McpSoftwarePoseEvaluator.ModelPoseSnapshot s) {
        return new McpMeshRasterizer.ModelRoi(
                s.viewport().minX(),
                s.viewport().minY(),
                s.viewport().minX() + s.viewport().width(),
                s.viewport().minY() + s.viewport().height());
    }

    /**
     * Returns baseline vertex positions keyed by drawable ID (used for deformation strain overlays).
     *
     * @return map of drawable ID to baseline positions
     */
    static Map<String, float[]> baselinePositionsByDrawableId(final McpSoftwarePoseEvaluator.ModelPoseSnapshot s) {
        final Map<String, float[]> map = new HashMap<>(s.drawables().size());
        for (McpSoftwarePoseEvaluator.DrawableNode node : s.drawables()) {
            if (node.baselinePositions() != null && node.baselinePositions().length > 0) {
                map.put(node.id(), node.baselinePositions());
            }
        }
        return map;
    }

    /**
     * Returns parent Part IDs keyed by drawable ID.
     *
     * @return map of drawable ID to parent Part ID
     */
    static Map<String, String> partIdByDrawableId(final McpSoftwarePoseEvaluator.ModelPoseSnapshot s) {
        final Map<String, String> map = new HashMap<>(s.drawables().size());
        for (McpSoftwarePoseEvaluator.DrawableNode node : s.drawables()) {
            if (node.parentPartId() != null) {
                map.put(node.id(), node.parentPartId());
            }
        }
        return map;
    }

    /**
     * Returns the IDs of all drawables captured in this snapshot.
     *
     * @return unmodifiable set of captured drawable IDs
     */
    static Set<String> drawableIds(final McpSoftwarePoseEvaluator.ModelPoseSnapshot s) {
        final Set<String> ids = new HashSet<>(Math.max(16, (int) (s.drawables().size() / 0.75F) + 1));
        for (McpSoftwarePoseEvaluator.DrawableNode node : s.drawables()) {
            ids.add(node.id());
        }
        return Collections.unmodifiableSet(ids);
    }

    /**
     * Resolves requested ArtMesh, Deformer, and Part target IDs against this snapshot,
     * validating that each referenced ID exists and expanding child deformers/parts when
     * requested.
     *
     * @param artMeshIds requested ArtMesh IDs
     * @param deformerIds requested Deformer IDs
     * @param partIds requested Part IDs
     * @param includeChildDeformers whether to include descendant deformers
     * @param includeChildParts whether to include descendant parts
     * @return resolved set of target ArtMesh IDs
     */
    static Set<String> resolveTargetArtMeshIds(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot s,
            final List<String> artMeshIds,
            final List<String> deformerIds,
            final List<String> partIds,
            final boolean includeChildDeformers,
            final boolean includeChildParts) {
        final Set<String> knownDrawables = new HashSet<>(s.drawables().size());
        for (McpSoftwarePoseEvaluator.DrawableNode node : s.drawables()) {
            knownDrawables.add(node.id());
        }
        final Set<String> resolvedTargets = new LinkedHashSet<>();
        for (String meshId : artMeshIds) {
            if (!knownDrawables.contains(meshId)) {
                throw new java.util.NoSuchElementException("ArtMesh not found: " + meshId);
            }
            resolvedTargets.add(meshId);
        }
        final Set<String> deformerScope = resolveTargetDeformerScope(s, deformerIds, includeChildDeformers);
        final Set<String> partScope = new LinkedHashSet<>();
        for (String partId : partIds) {
            if (!s.partsById().containsKey(partId)) {
                throw new java.util.NoSuchElementException("Part not found: " + partId);
            }
            partScope.add(partId);
            if (includeChildParts) {
                boolean added = true;
                while (added) {
                    added = false;
                    for (McpSoftwarePoseEvaluator.PartNode node : s.partsById().values()) {
                        if (node.parentPartId() != null
                                && partScope.contains(node.parentPartId())
                                && partScope.add(node.id())) {
                            added = true;
                        }
                    }
                }
            }
        }
        if (!deformerScope.isEmpty() || !partScope.isEmpty()) {
            for (McpSoftwarePoseEvaluator.DrawableNode node : s.drawables()) {
                if ((node.parentDeformerId() != null && deformerScope.contains(node.parentDeformerId()))
                        || (node.parentPartId() != null && partScope.contains(node.parentPartId()))) {
                    resolvedTargets.add(node.id());
                }
            }
        }
        return Collections.unmodifiableSet(resolvedTargets);
    }

    /**
     * Resolves target deformer IDs, optionally expanding descendant deformers in the hierarchy.
     *
     * @param deformerIds requested Deformer IDs
     * @param includeChildDeformers whether to include descendant deformers
     * @return resolved set of target Deformer IDs
     */
    static Set<String> resolveTargetDeformerScope(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot s,
            final List<String> deformerIds,
            final boolean includeChildDeformers) {
        if (deformerIds == null || deformerIds.isEmpty()) {
            return Set.of();
        }
        final Set<String> deformerScope = new LinkedHashSet<>();
        for (String deformerId : deformerIds) {
            if (!s.deformersById().containsKey(deformerId)) {
                throw new java.util.NoSuchElementException("Deformer not found: " + deformerId);
            }
            deformerScope.add(deformerId);
            if (includeChildDeformers) {
                boolean added = true;
                while (added) {
                    added = false;
                    for (McpSoftwarePoseEvaluator.DeformerNode node :
                            s.deformersById().values()) {
                        if (node.parentDeformerId() != null
                                && deformerScope.contains(node.parentDeformerId())
                                && deformerScope.add(node.id())) {
                            added = true;
                        }
                    }
                }
            }
        }
        return Collections.unmodifiableSet(deformerScope);
    }

    /**
     * Computes the pose-specific state binding (same document/history, updated poseHash).
     *
     * @param poseValues the pose values
     * @return the result
     */
    static Map<String, Object> stateForPose(
            final McpSoftwarePoseEvaluator.ModelPoseSnapshot s, final Map<String, Float> poseValues) {
        final List<Map<String, Object>> rows =
                new ArrayList<>(s.parametersById().size());
        for (McpSoftwarePoseEvaluator.ParameterSpec spec : s.parametersById().values()) {
            final float val = poseValues.getOrDefault(spec.id(), spec.baselineValue());
            rows.add(Map.of("ordinal", spec.ordinal(), "id", spec.id(), "value", val));
        }
        final byte[] encoded = Json.stringify(rows).getBytes(StandardCharsets.UTF_8);
        final Map<String, Object> copy = new LinkedHashMap<>(s.state());
        copy.put("poseHash", McpDigests.sha256Hex(encoded));
        return Collections.unmodifiableMap(copy);
    }
}
