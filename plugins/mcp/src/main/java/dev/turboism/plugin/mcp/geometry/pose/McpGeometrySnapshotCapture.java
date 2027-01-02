package dev.turboism.plugin.mcp.geometry.pose;

import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.captureAxisInterpolations;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.captureDeformerNode;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.captureGlueNode;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.openReadScope;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.pointsToFloats;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.resolveGlueEndpointId;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.safeCall;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.safeFloatArray;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.safeIntArray;
import static dev.turboism.plugin.mcp.geometry.pose.McpPoseSnapshotCapture.toIdStrings;
import static dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator.*;

import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Lightweight geometry-only snapshot capture for synchronous pre-commit safety evaluation without
 * reading textures, UVs, ArtPaths, Aliases, Parts, or live render contexts.
 */
public final class McpGeometrySnapshotCapture {

    private static final double DEFAULT_CANVAS_SIZE = 1000.0;
    private static final String TOTAL_MODEL_DRAWABLES_STATE_KEY = "totalModelDrawables";

    private record GlueTopology(String id, String drawableAId, String drawableBId) {}

    private record DependencyClosure(
            Set<String> requiredDeformerIds, Set<String> requiredDrawableIds, Set<String> requiredGlueIds) {}

    record CapturedPoseSubgraph(
            Map<String, PartNode> partsById,
            Map<String, DeformerNode> deformersById,
            List<DrawableNode> drawableNodes,
            List<GlueNode> glueNodes) {}

    private McpGeometrySnapshotCapture() {}

    static boolean isScopedCaptureEligible(final McpPreCommitGeometryGate.Scope scope) {
        return scope != null && !scope.fullScan() && scope.hasExplicitTargets();
    }

    static int totalModelDrawables(final ModelPoseSnapshot snapshot) {
        if (snapshot == null) {
            return 0;
        }
        final int captured = snapshot.drawables().size();
        final Object raw = snapshot.state() == null ? null : snapshot.state().get(TOTAL_MODEL_DRAWABLES_STATE_KEY);
        if (raw instanceof Number count) {
            return Math.max(captured, count.intValue());
        }
        return captured;
    }

    static ModelPoseSnapshot captureGeometrySnapshot(final CubismModel model) {
        return captureGeometrySnapshot(model, null);
    }

    static ModelPoseSnapshot captureGeometrySnapshot(
            final CubismModel model, final McpPreCommitGeometryGate.Scope scope) {
        if (model == null) {
            return emptyGeometrySnapshot();
        }
        try (CubismModel.ReadScope ignored = openReadScope(model)) {
            return captureGeometryScopedSnapshot(model, scope);
        }
    }

    private static ModelPoseSnapshot emptyGeometrySnapshot() {
        return new ModelPoseSnapshot(
                Map.of(TOTAL_MODEL_DRAWABLES_STATE_KEY, 0),
                List.of(),
                null,
                DEFAULT_CANVAS_SIZE,
                DEFAULT_CANVAS_SIZE,
                new ViewportBounds(0.0, 0.0, DEFAULT_CANVAS_SIZE, DEFAULT_CANVAS_SIZE),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of(),
                List.of());
    }

    private static ModelPoseSnapshot captureGeometryScopedSnapshot(
            final CubismModel model, final McpPreCommitGeometryGate.Scope scope) {
        final Map<String, ParameterSpec> paramsById = new LinkedHashMap<>();
        final Map<String, String> guidToId = new HashMap<>();
        captureParameters(model, paramsById, guidToId);

        final List<Deformer> allDeformers = safeCall(() -> model.deformers().all(), List.of());
        final List<Drawable> allDrawables = safeCall(() -> model.drawables().all(), List.of());
        final List<Glue> allGlues = safeCall(() -> model.glues().all(), List.of());
        final int totalModelDrawables = allDrawables.size();

        final List<String> drawableIdsByIndex = new ArrayList<>(totalModelDrawables);
        final Map<String, String> drawableParentById = new HashMap<>(Math.max(16, totalModelDrawables * 2));
        for (Drawable drawable : allDrawables) {
            final String id = drawable.id().value();
            drawableIdsByIndex.add(id);
            final String parentId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            drawableParentById.put(id, parentId);
        }

        final Map<String, String> deformerParentById = new HashMap<>(Math.max(16, allDeformers.size() * 2));
        for (Deformer deformer : allDeformers) {
            final String id = deformer.id().value();
            final String parentId = safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            deformerParentById.put(id, parentId);
        }

        final List<GlueTopology> glueTopologies = new ArrayList<>(allGlues.size());
        for (Glue glue : allGlues) {
            final String id = glue.id().value();
            final String drawableAId = resolveGlueEndpointId(glue, true, totalModelDrawables, drawableIdsByIndex::get);
            final String drawableBId = resolveGlueEndpointId(glue, false, totalModelDrawables, drawableIdsByIndex::get);
            glueTopologies.add(new GlueTopology(id, drawableAId, drawableBId));
        }

        final DependencyClosure closure = isScopedCaptureEligible(scope)
                ? computeDependencyClosure(scope, deformerParentById, drawableParentById, glueTopologies)
                : null;

        final Map<String, DeformerNode> deformersById = new LinkedHashMap<>();
        for (Deformer deformer : allDeformers) {
            final String id = deformer.id().value();
            if (closure != null && !closure.requiredDeformerIds().contains(id)) {
                continue;
            }
            deformersById.put(
                    id,
                    captureDeformerNode(
                            model,
                            deformer,
                            id,
                            deformerParentById.get(id),
                            false,
                            axes -> registerSyntheticWarpAxes(axes, paramsById, guidToId),
                            axes -> registerSyntheticRotationAxes(axes, paramsById, guidToId)));
        }

        final List<DrawableNode> drawableNodes = new ArrayList<>(
                closure == null
                        ? totalModelDrawables
                        : closure.requiredDrawableIds().size());
        for (int index = 0; index < totalModelDrawables; index++) {
            final String id = drawableIdsByIndex.get(index);
            if (closure != null && !closure.requiredDrawableIds().contains(id)) {
                continue;
            }
            drawableNodes.add(captureDrawableNode(
                    model, allDrawables.get(index), id, index, drawableParentById.get(id), paramsById, guidToId));
        }

        final List<GlueNode> glueNodes = new ArrayList<>(
                closure == null ? allGlues.size() : closure.requiredGlueIds().size());
        for (int i = 0; i < allGlues.size(); i++) {
            final GlueTopology topo = glueTopologies.get(i);
            if (topo.drawableAId() == null || topo.drawableBId() == null) {
                continue;
            }
            if (closure != null && !closure.requiredGlueIds().contains(topo.id())) {
                continue;
            }
            glueNodes.add(captureGlueNode(model, allGlues.get(i), topo.id(), topo.drawableAId(), topo.drawableBId()));
        }

        return new ModelPoseSnapshot(
                Map.of(TOTAL_MODEL_DRAWABLES_STATE_KEY, totalModelDrawables),
                List.of(),
                null,
                DEFAULT_CANVAS_SIZE,
                DEFAULT_CANVAS_SIZE,
                new ViewportBounds(0.0, 0.0, DEFAULT_CANVAS_SIZE, DEFAULT_CANVAS_SIZE),
                Collections.unmodifiableMap(paramsById),
                Collections.unmodifiableMap(guidToId),
                Map.of(),
                Collections.unmodifiableMap(deformersById),
                List.copyOf(drawableNodes),
                List.of(),
                List.copyOf(glueNodes),
                List.of(),
                Set.of(),
                List.of());
    }

    private static DependencyClosure computeDependencyClosure(
            final McpPreCommitGeometryGate.Scope scope,
            final Map<String, String> deformerParentById,
            final Map<String, String> drawableParentById,
            final List<GlueTopology> glueTopologies) {
        final Set<String> directArtMeshes = new LinkedHashSet<>(scope.artMeshIds());
        final Set<String> directDeformers = new LinkedHashSet<>(scope.deformerIds());
        final Set<String> directGlues = new LinkedHashSet<>(scope.glueIds());
        final Set<String> requiredGlues = new LinkedHashSet<>();

        // 1. Expand directly targeted Glues to their connected ArtMeshes.
        if (!directGlues.isEmpty()) {
            for (GlueTopology glue : glueTopologies) {
                if (directGlues.contains(glue.id())) {
                    requiredGlues.add(glue.id());
                    if (glue.drawableAId() != null) {
                        directArtMeshes.add(glue.drawableAId());
                    }
                    if (glue.drawableBId() != null) {
                        directArtMeshes.add(glue.drawableBId());
                    }
                }
            }
        }

        // 2. Expand directly targeted Deformers downwards to all descendant deformers.
        final Set<String> descendantDeformers = expandDescendantDeformers(directDeformers, deformerParentById);

        // 3. Seed required ArtMeshes from direct ArtMeshes and children of descendant deformers.
        final Set<String> requiredDrawables = new LinkedHashSet<>();
        for (String meshId : directArtMeshes) {
            if (drawableParentById.containsKey(meshId)) {
                requiredDrawables.add(meshId);
            }
        }
        if (!descendantDeformers.isEmpty()) {
            for (Map.Entry<String, String> entry : drawableParentById.entrySet()) {
                if (entry.getValue() != null && descendantDeformers.contains(entry.getValue())) {
                    requiredDrawables.add(entry.getKey());
                }
            }
        }

        // 4. Compute undirected transitive closure across Glues connecting required ArtMeshes.
        if (!requiredDrawables.isEmpty() && !glueTopologies.isEmpty()) {
            final Map<String, List<String>> adjacency = new HashMap<>();
            for (GlueTopology glue : glueTopologies) {
                final String a = glue.drawableAId();
                final String b = glue.drawableBId();
                if (a != null && b != null && drawableParentById.containsKey(a) && drawableParentById.containsKey(b)) {
                    adjacency.computeIfAbsent(a, k -> new ArrayList<>()).add(b);
                    adjacency.computeIfAbsent(b, k -> new ArrayList<>()).add(a);
                }
            }
            if (!adjacency.isEmpty()) {
                final ArrayDeque<String> queue = new ArrayDeque<>(requiredDrawables);
                while (!queue.isEmpty()) {
                    final String current = queue.poll();
                    final List<String> neighbors = adjacency.get(current);
                    if (neighbors == null) {
                        continue;
                    }
                    for (String neighbor : neighbors) {
                        if (requiredDrawables.add(neighbor)) {
                            queue.add(neighbor);
                        }
                    }
                }
                for (GlueTopology glue : glueTopologies) {
                    if (glue.drawableAId() != null
                            && glue.drawableBId() != null
                            && requiredDrawables.contains(glue.drawableAId())
                            && requiredDrawables.contains(glue.drawableBId())) {
                        requiredGlues.add(glue.id());
                    }
                }
            }
        }

        // 5. Walk parentDeformerId upwards from all required ArtMeshes to collect ancestor deformers.
        final Set<String> requiredDeformers = new LinkedHashSet<>(descendantDeformers);
        final Set<String> walkedDirectParents = new HashSet<>();
        for (String drawableId : requiredDrawables) {
            final String directParent = drawableParentById.get(drawableId);
            if (directParent != null && walkedDirectParents.add(directParent)) {
                collectAncestorDeformers(directParent, deformerParentById, requiredDeformers);
            }
        }

        return new DependencyClosure(requiredDeformers, requiredDrawables, requiredGlues);
    }

    private static Set<String> expandDescendantDeformers(
            final Set<String> roots, final Map<String, String> deformerParentById) {
        if (roots.isEmpty()) {
            return Set.of();
        }
        final Set<String> expanded = new LinkedHashSet<>();
        for (String root : roots) {
            if (deformerParentById.containsKey(root)) {
                expanded.add(root);
            }
        }
        boolean added = true;
        while (added) {
            added = false;
            for (Map.Entry<String, String> entry : deformerParentById.entrySet()) {
                if (entry.getValue() != null && expanded.contains(entry.getValue()) && expanded.add(entry.getKey())) {
                    added = true;
                }
            }
        }
        return expanded;
    }

    private static void collectAncestorDeformers(
            final String directParentId,
            final Map<String, String> deformerParentById,
            final Set<String> requiredDeformers) {
        String parentId = directParentId;
        int depth = 0;
        Set<String> visitedInChain = null;
        while (parentId != null && depth < MAX_DEFORMER_DEPTH) {
            if (!deformerParentById.containsKey(parentId)) {
                break;
            }
            if (visitedInChain == null) {
                visitedInChain = new HashSet<>();
            }
            if (!visitedInChain.add(parentId)) {
                break;
            }
            requiredDeformers.add(parentId);
            parentId = deformerParentById.get(parentId);
            depth++;
        }
    }

    private static void captureParameters(
            final CubismModel model, final Map<String, ParameterSpec> paramsById, final Map<String, String> guidToId) {
        final List<Parameter> allParams = safeCall(() -> model.parameters().all(), List.of());
        for (int i = 0; i < allParams.size(); i++) {
            final Parameter param = allParams.get(i);
            final String id = param.id().value();
            final String guid = safeCall(param::guid, null);
            final float min = safeCall(param::getMinimumValue, -1.0F);
            final float max = safeCall(param::getMaximumValue, 1.0F);
            final float def = safeCall(param::getDefaultValue, 0.0F);
            final float val = safeCall(param::getValue, def);
            final float safeMin = Float.isFinite(min) ? min : -1.0F;
            final float safeMax = Float.isFinite(max) && max >= safeMin ? max : Math.max(safeMin, 1.0F);
            final float safeDef = Float.isFinite(def) ? def : 0.0F;
            final float safeVal = Float.isFinite(val) ? val : safeDef;
            final boolean repeat =
                    safeCall(param::repeat, Optional.<Boolean>empty()).orElse(false);
            final float[] keyValues = safeFloatArray(param::keyValues);
            final ParameterSpec spec = new ParameterSpec(
                    i, id, guid, safeMin, safeMax, safeDef, safeVal, repeat, List.of(), false, keyValues);
            paramsById.putIfAbsent(id, spec);
            if (guid != null && !guid.isBlank()) {
                guidToId.putIfAbsent(guid, id);
            }
        }
    }

    private static DrawableNode captureDrawableNode(
            final CubismModel model,
            final Drawable drawable,
            final String id,
            final int index,
            final String parentId,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final String guid = safeCall(drawable::guid, null);
        final String name = safeCall(drawable::name, id);
        final String parentPartId = safeCall(drawable::parentPartId, Optional.<PartId>empty())
                .map(PartId::value)
                .orElse(null);
        final ArtMeshAuthoringSnapshot artSnap = safeCall(drawable::authoringSnapshot, null);
        int[] indices = safeIntArray(drawable::indices);
        float[] baselinePos = safeFloatArray(drawable::vertexPositions);
        if (artSnap != null && artSnap.sourceGeometry() != null) {
            if (indices.length == 0
                    && !artSnap.sourceGeometry().triangleIndices().isEmpty()) {
                final List<Integer> srcIdx = artSnap.sourceGeometry().triangleIndices();
                indices = new int[srcIdx.size()];
                for (int k = 0; k < srcIdx.size(); k++) {
                    indices[k] = srcIdx.get(k);
                }
            }
            if (baselinePos.length == 0 && !artSnap.sourceGeometry().positions().isEmpty()) {
                baselinePos = pointsToFloats(artSnap.sourceGeometry().positions());
            }
        }
        Map<String, ParameterInterpolation> interps = Map.of();
        if (artSnap != null && !artSnap.axes().isEmpty()) {
            registerSyntheticMeshAxes(artSnap.axes(), paramsById, guidToId);
            interps = captureAxisInterpolations(
                    model,
                    ParameterBindingTarget.artMesh(drawable.id()),
                    artSnap.axes().stream()
                            .map(ArtMeshAuthoringSnapshot.Axis::parameterId)
                            .toList());
        }
        return new DrawableNode(
                id,
                guid,
                name,
                parentId,
                parentPartId,
                index,
                0,
                1.0F,
                true,
                BlendMode.NORMAL,
                null,
                null,
                List.of(),
                false,
                null,
                new float[0],
                indices,
                baselinePos,
                artSnap,
                interps);
    }

    private static void registerSyntheticMeshAxes(
            final List<ArtMeshAuthoringSnapshot.Axis> axes,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        for (ArtMeshAuthoringSnapshot.Axis axis : axes) {
            registerSyntheticAxis(
                    axis.parameterId().value(),
                    axis.parameterGuid(),
                    axis.defaultValue(),
                    axis.keys(),
                    paramsById,
                    guidToId);
        }
    }

    private static void registerSyntheticWarpAxes(
            final List<WarpAuthoringSnapshot.Axis> axes,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        for (WarpAuthoringSnapshot.Axis axis : axes) {
            registerSyntheticAxis(
                    axis.parameterId().value(),
                    axis.parameterGuid(),
                    axis.defaultValue(),
                    axis.keys(),
                    paramsById,
                    guidToId);
        }
    }

    private static void registerSyntheticRotationAxes(
            final List<RotationAuthoringSnapshot.Axis> axes,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        for (RotationAuthoringSnapshot.Axis axis : axes) {
            registerSyntheticAxis(
                    axis.parameterId().value(),
                    axis.parameterGuid(),
                    axis.defaultValue(),
                    axis.keys(),
                    paramsById,
                    guidToId);
        }
    }

    private static void registerSyntheticAxis(
            final String id,
            final String guid,
            final float defaultValue,
            final List<Float> keys,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        if (guid != null && !guid.isBlank()) {
            guidToId.putIfAbsent(guid, id);
        }
        if (paramsById.containsKey(id)) {
            return;
        }
        float min = defaultValue;
        float max = defaultValue;
        final float[] keyValues = new float[keys == null ? 0 : keys.size()];
        if (keys != null) {
            for (int i = 0; i < keys.size(); i++) {
                final float k = keys.get(i);
                keyValues[i] = k;
                if (Float.isFinite(k)) {
                    min = Math.min(min, k);
                    max = Math.max(max, k);
                }
            }
        }
        final float safeDef = Float.isFinite(defaultValue) ? defaultValue : 0.0F;
        final float safeMin = Float.isFinite(min) ? min : Math.min(safeDef, -1.0F);
        final float safeMax = Float.isFinite(max) && max >= safeMin ? max : Math.max(safeDef, 1.0F);
        paramsById.put(
                id,
                new ParameterSpec(
                        paramsById.size(),
                        id,
                        guid,
                        safeMin,
                        safeMax,
                        safeDef,
                        safeDef,
                        false,
                        List.of(),
                        false,
                        keyValues));
    }

    static CapturedPoseSubgraph captureTargetPoseSubgraph(
            final CubismModel model,
            final boolean includeHidden,
            final Set<String> targetArtMeshIds,
            final Set<String> referencedMaskIds) {
        final List<Part> allParts = safeCall(() -> model.parts().all(), List.of());
        final Map<String, String> partParentById = new HashMap<>(allParts.size());
        final Map<String, List<String>> partMasksById = new HashMap<>(allParts.size());
        for (Part part : allParts) {
            final String id = part.id().value();
            final String parentPartId = safeCall(part::parentId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            if (parentPartId != null) {
                partParentById.put(id, parentPartId);
            }
            final List<String> maskIds = toIdStrings(safeCall(part::maskIds, List.of()));
            if (!maskIds.isEmpty()) {
                partMasksById.put(id, maskIds);
            }
        }

        final List<Drawable> allDrawables = model.drawables().all();
        final int drawableCount = allDrawables.size();
        final String[] drawableIdsByIndex = new String[drawableCount];
        final Map<String, Integer> drawableIndexById = new HashMap<>(Math.max(16, (int) (drawableCount / 0.75F) + 1));
        for (int index = 0; index < drawableCount; index++) {
            final String id = allDrawables.get(index).id().value();
            drawableIdsByIndex[index] = id;
            drawableIndexById.put(id, index);
        }

        // Collect masks referenced by target ArtMeshes and their ancestor Parts.
        final Map<String, List<String>> targetMaskLists = new HashMap<>(targetArtMeshIds.size());
        for (String targetId : targetArtMeshIds) {
            final Integer idx = drawableIndexById.get(targetId);
            if (idx == null) {
                continue;
            }
            final Drawable drawable = allDrawables.get(idx);
            final List<String> ownMasks = toIdStrings(safeCall(drawable::maskIds, List.of()));
            targetMaskLists.put(targetId, ownMasks);
            referencedMaskIds.addAll(ownMasks);
            String partId = safeCall(drawable::parentPartId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            int depth = 0;
            Set<String> visitedParts = null;
            while (partId != null && depth < MAX_DEFORMER_DEPTH) {
                if (visitedParts == null) {
                    visitedParts = new HashSet<>();
                }
                if (!visitedParts.add(partId)) {
                    break;
                }
                final List<String> partMasks = partMasksById.get(partId);
                if (partMasks != null) {
                    referencedMaskIds.addAll(partMasks);
                }
                partId = partParentById.get(partId);
                depth++;
            }
        }

        // Seed required drawables with targets union referenced masks.
        final Set<String> requiredDrawableIds = new LinkedHashSet<>(targetArtMeshIds.size() + referencedMaskIds.size());
        for (String id : targetArtMeshIds) {
            if (drawableIndexById.containsKey(id)) {
                requiredDrawableIds.add(id);
            }
        }
        for (String id : referencedMaskIds) {
            if (drawableIndexById.containsKey(id)) {
                requiredDrawableIds.add(id);
            }
        }

        // Expand undirected transitive closure across non-empty Glue bindings over eligible drawables.
        final List<Glue> allGlues = safeCall(() -> model.glues().all(), List.of());
        final List<Glue> candidateGlues = new ArrayList<>();
        final List<String> candidateGlueAIds = new ArrayList<>();
        final List<String> candidateGlueBIds = new ArrayList<>();
        if (!allGlues.isEmpty() && !requiredDrawableIds.isEmpty()) {
            final Map<String, Boolean> eligibleCache = new HashMap<>();
            final Map<String, List<String>> adjacency = new HashMap<>();
            for (Glue glue : allGlues) {
                final List<GlueVertexBinding> bindings = safeCall(glue::vertexBindings, List.of());
                if (bindings.isEmpty()) {
                    continue;
                }
                final String aId = resolveGlueEndpointId(glue, true, drawableCount, idx -> drawableIdsByIndex[idx]);
                final String bId = resolveGlueEndpointId(glue, false, drawableCount, idx -> drawableIdsByIndex[idx]);
                if (aId == null || bId == null) {
                    continue;
                }
                final Integer aIdx = drawableIndexById.get(aId);
                final Integer bIdx = drawableIndexById.get(bId);
                if (aIdx == null || bIdx == null) {
                    continue;
                }
                final boolean aEligible = eligibleCache.computeIfAbsent(
                        aId,
                        k -> includeHidden
                                || referencedMaskIds.contains(k)
                                || safeCall(
                                        allDrawables.get(aIdx)::visibleInHierarchy,
                                        safeCall(allDrawables.get(aIdx)::visible, true)));
                final boolean bEligible = eligibleCache.computeIfAbsent(
                        bId,
                        k -> includeHidden
                                || referencedMaskIds.contains(k)
                                || safeCall(
                                        allDrawables.get(bIdx)::visibleInHierarchy,
                                        safeCall(allDrawables.get(bIdx)::visible, true)));
                if (!aEligible || !bEligible) {
                    continue;
                }
                candidateGlues.add(glue);
                candidateGlueAIds.add(aId);
                candidateGlueBIds.add(bId);
                adjacency.computeIfAbsent(aId, k -> new ArrayList<>()).add(bId);
                adjacency.computeIfAbsent(bId, k -> new ArrayList<>()).add(aId);
            }
            if (!adjacency.isEmpty()) {
                final ArrayDeque<String> queue = new ArrayDeque<>();
                for (String id : requiredDrawableIds) {
                    final Integer idx = drawableIndexById.get(id);
                    if (idx == null) {
                        continue;
                    }
                    final boolean eligible = eligibleCache.computeIfAbsent(
                            id,
                            k -> includeHidden
                                    || referencedMaskIds.contains(k)
                                    || safeCall(
                                            allDrawables.get(idx)::visibleInHierarchy,
                                            safeCall(allDrawables.get(idx)::visible, true)));
                    if (eligible) {
                        queue.add(id);
                    }
                }
                while (!queue.isEmpty()) {
                    final String current = queue.poll();
                    final List<String> neighbors = adjacency.get(current);
                    if (neighbors == null) {
                        continue;
                    }
                    for (String neighbor : neighbors) {
                        if (requiredDrawableIds.add(neighbor)) {
                            queue.add(neighbor);
                        }
                    }
                }
            }
        }

        // Capture only required Drawables (preserving original stableOrder index) and collect
        // their direct parent deformers and parent parts.
        final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model, allDrawables);
        final List<DrawableNode> prunedDrawables = new ArrayList<>(requiredDrawableIds.size());
        final Set<String> directDeformerParents = new HashSet<>();
        final Set<String> directPartParents = new HashSet<>();
        for (int index = 0; index < drawableCount; index++) {
            final String id = drawableIdsByIndex[index];
            if (!requiredDrawableIds.contains(id)) {
                continue;
            }
            final Drawable drawable = allDrawables.get(index);
            final String guid = safeCall(drawable::guid, null);
            final String name = safeCall(drawable::name, id);
            final String parentId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            final String parentPartId = safeCall(drawable::parentPartId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            if (parentId != null) {
                directDeformerParents.add(parentId);
            }
            if (parentPartId != null) {
                directPartParents.add(parentPartId);
            }
            final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
            final boolean needed = includeHidden || visible || referencedMaskIds.contains(id);
            final int drawOrder = safeCall(drawable::drawOrder, 0);
            final float opacity = McpPoseStageEvaluators.clamp01(safeCall(drawable::getOpacity, 1.0F));
            final BlendMode blendMode = safeCall(drawable::blendMode, BlendMode.NORMAL);
            final Color multiply = safeCall(drawable::multiplyColor, null);
            final Color screen = safeCall(drawable::screenColor, null);
            final List<String> masks = targetMaskLists.containsKey(id)
                    ? targetMaskLists.get(id)
                    : toIdStrings(safeCall(drawable::maskIds, List.of()));
            final boolean invertedMask = safeCall(drawable::invertedMask, false);
            final TexturePixels pixels = needed
                    ? textureBatch
                            .pixelsOf(drawable, () -> safeCall(drawable::texturePixels, Optional.empty()))
                            .orElse(null)
                    : null;
            final float[] uvs = needed ? safeFloatArray(drawable::vertexUvs) : new float[0];
            final int[] indices = needed ? safeIntArray(drawable::indices) : new int[0];
            final float[] baselinePos = needed ? safeFloatArray(drawable::vertexPositions) : new float[0];
            final ArtMeshAuthoringSnapshot artSnap = needed ? safeCall(drawable::authoringSnapshot, null) : null;
            final Map<String, ParameterInterpolation> interps =
                    (artSnap == null || artSnap.axes().isEmpty())
                            ? Map.of()
                            : captureAxisInterpolations(
                                    model,
                                    ParameterBindingTarget.artMesh(drawable.id()),
                                    artSnap.axes().stream()
                                            .map(ArtMeshAuthoringSnapshot.Axis::parameterId)
                                            .toList());
            prunedDrawables.add(new DrawableNode(
                    id,
                    guid,
                    name,
                    parentId,
                    parentPartId,
                    index,
                    drawOrder,
                    opacity,
                    visible,
                    blendMode,
                    multiply,
                    screen,
                    masks,
                    invertedMask,
                    pixels,
                    uvs,
                    indices,
                    baselinePos,
                    artSnap,
                    interps));
        }

        // Collect ancestor Parts of required Drawables and capture only those Parts.
        final Set<String> requiredPartIds = new HashSet<>();
        for (String directPartId : directPartParents) {
            String current = directPartId;
            int depth = 0;
            Set<String> visitedInChain = null;
            while (current != null && depth < MAX_DEFORMER_DEPTH) {
                if (visitedInChain == null) {
                    visitedInChain = new HashSet<>();
                }
                if (!visitedInChain.add(current)) {
                    break;
                }
                requiredPartIds.add(current);
                current = partParentById.get(current);
                depth++;
            }
        }
        final Map<String, PartNode> prunedParts = new LinkedHashMap<>();
        if (!requiredPartIds.isEmpty()) {
            for (Part part : allParts) {
                final String id = part.id().value();
                if (!requiredPartIds.contains(id)) {
                    continue;
                }
                final String name = safeCall(part::name, id);
                final String parentPartId = partParentById.get(id);
                final boolean visible = safeCall(part::visibleInHierarchy, safeCall(part::visible, true));
                final float opacity = McpPoseStageEvaluators.clamp01(safeCall(part::getOpacity, 1.0F));
                final Color multiply = safeCall(part::multiplyColor, null);
                final Color screen = safeCall(part::screenColor, null);
                final List<String> maskIds = partMasksById.getOrDefault(id, List.of());
                final boolean invertMask = safeCall(part::invertClippingMask, false);
                final PartAuthoringSnapshot partSnap = safeCall(part::authoringSnapshot, null);
                final Map<String, ParameterInterpolation> interps = partSnap == null
                        ? Map.of()
                        : captureAxisInterpolations(
                                model,
                                ParameterBindingTarget.part(part.id()),
                                partSnap.axes().stream()
                                        .map(PartAuthoringSnapshot.Axis::parameterId)
                                        .toList());
                prunedParts.put(
                        id,
                        new PartNode(
                                id,
                                name,
                                parentPartId,
                                visible,
                                opacity,
                                multiply,
                                screen,
                                maskIds,
                                invertMask,
                                partSnap,
                                interps));
            }
        }

        // Collect ancestor Deformers of required Drawables and capture only those Deformers.
        final Map<String, DeformerNode> deformersById;
        if (directDeformerParents.isEmpty()) {
            deformersById = Map.of();
        } else {
            final List<Deformer> allDeformers = safeCall(() -> model.deformers().all(), List.of());
            final Map<String, String> deformerParentById = new HashMap<>(allDeformers.size());
            for (Deformer deformer : allDeformers) {
                final String id = deformer.id().value();
                final String parentId = safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                        .map(DeformerId::value)
                        .orElse(null);
                if (parentId != null) {
                    deformerParentById.put(id, parentId);
                }
            }
            final Set<String> requiredDeformerIds = new HashSet<>();
            for (String directDefId : directDeformerParents) {
                String current = directDefId;
                int depth = 0;
                Set<String> visitedInChain = null;
                while (current != null && depth < MAX_DEFORMER_DEPTH) {
                    if (visitedInChain == null) {
                        visitedInChain = new HashSet<>();
                    }
                    if (!visitedInChain.add(current)) {
                        break;
                    }
                    requiredDeformerIds.add(current);
                    current = deformerParentById.get(current);
                    depth++;
                }
            }
            final Map<String, DeformerNode> prunedDeformers = new LinkedHashMap<>();
            for (Deformer deformer : allDeformers) {
                final String id = deformer.id().value();
                if (!requiredDeformerIds.contains(id)) {
                    continue;
                }
                prunedDeformers.put(
                        id, captureDeformerNode(model, deformer, id, deformerParentById.get(id), true, null, null));
            }
            deformersById = Collections.unmodifiableMap(prunedDeformers);
        }

        // Capture only Glues whose both endpoints are in requiredDrawableIds.
        final List<GlueNode> glueNodes;
        if (candidateGlues.isEmpty()) {
            glueNodes = List.of();
        } else {
            final List<GlueNode> prunedGlues = new ArrayList<>();
            for (int i = 0; i < candidateGlues.size(); i++) {
                final String aId = candidateGlueAIds.get(i);
                final String bId = candidateGlueBIds.get(i);
                if (requiredDrawableIds.contains(aId) && requiredDrawableIds.contains(bId)) {
                    final Glue glue = candidateGlues.get(i);
                    prunedGlues.add(captureGlueNode(model, glue, glue.id().value(), aId, bId));
                }
            }
            glueNodes = prunedGlues.isEmpty() ? List.of() : List.copyOf(prunedGlues);
        }

        return new CapturedPoseSubgraph(prunedParts, deformersById, prunedDrawables, glueNodes);
    }
}
