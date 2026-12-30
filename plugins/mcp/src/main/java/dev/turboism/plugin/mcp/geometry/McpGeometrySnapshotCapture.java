package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.captureAxisInterpolations;
import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.openReadScope;
import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.pointsToFloats;
import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.safeCall;
import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.safeFloatArray;
import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.safeIntArray;
import static dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator.*;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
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
final class McpGeometrySnapshotCapture {

    private static final double DEFAULT_CANVAS_SIZE = 1000.0;
    private static final String TOTAL_MODEL_DRAWABLES_STATE_KEY = "totalModelDrawables";

    private record GlueTopology(String id, String drawableAId, String drawableBId) {}

    private record DependencyClosure(
            Set<String> requiredDeformerIds, Set<String> requiredDrawableIds, Set<String> requiredGlueIds) {}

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
            final String drawableAId = resolveGlueEndpointId(glue, true, drawableIdsByIndex);
            final String drawableBId = resolveGlueEndpointId(glue, false, drawableIdsByIndex);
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
                    id, captureDeformerNode(model, deformer, id, deformerParentById.get(id), paramsById, guidToId));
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
            glueNodes.add(captureGlueNode(model, allGlues.get(i), topo));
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

    private static String resolveGlueEndpointId(
            final Glue glue, final boolean firstEndpoint, final List<String> drawableIdsByIndex) {
        final String endpointId = firstEndpoint
                ? safeCall(() -> glue.drawableAId().value(), null)
                : safeCall(() -> glue.drawableBId().value(), null);
        if (endpointId != null) {
            return endpointId;
        }
        final int idx = firstEndpoint ? safeCall(glue::drawableA, -1) : safeCall(glue::drawableB, -1);
        if (idx >= 0 && idx < drawableIdsByIndex.size()) {
            return drawableIdsByIndex.get(idx);
        }
        return null;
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

    private static DeformerNode captureDeformerNode(
            final CubismModel model,
            final Deformer deformer,
            final String id,
            final String parentId,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final String name = safeCall(deformer::name, id);
        final String parentPartId = safeCall(deformer::parentPartId, Optional.<PartId>empty())
                .map(PartId::value)
                .orElse(null);
        WarpAuthoringSnapshot warpSnap = null;
        WarpMorphSnapshot warpMorphSnap = null;
        RotationAuthoringSnapshot rotSnap = null;
        RotationMorphSnapshot rotMorphSnap = null;
        float staticBaseAngle = 0.0F;
        RotationDeformerForm staticRotForm = null;
        Map<String, ParameterInterpolation> interps = Map.of();
        if (deformer instanceof WarpDeformer warp) {
            warpSnap = safeCall(warp::authoringSnapshot, null);
            warpMorphSnap = safeCall(warp::morphSnapshot, null);
            if (warpSnap != null && !warpSnap.axes().isEmpty()) {
                registerSyntheticWarpAxes(warpSnap.axes(), paramsById, guidToId);
                interps = captureAxisInterpolations(
                        model,
                        ParameterBindingTarget.warpDeformer(deformer.id()),
                        warpSnap.axes().stream()
                                .map(WarpAuthoringSnapshot.Axis::parameterId)
                                .toList());
            }
        } else if (deformer instanceof RotationDeformer rot) {
            rotSnap = safeCall(rot::authoringSnapshot, null);
            rotMorphSnap = safeCall(rot::morphSnapshot, null);
            staticBaseAngle = safeCall(rot::baseAngle, 0.0F);
            staticRotForm = safeCall(rot::form, null);
            if (rotSnap != null && !rotSnap.axes().isEmpty()) {
                registerSyntheticRotationAxes(rotSnap.axes(), paramsById, guidToId);
                interps = captureAxisInterpolations(
                        model,
                        ParameterBindingTarget.rotationDeformer(deformer.id()),
                        rotSnap.axes().stream()
                                .map(RotationAuthoringSnapshot.Axis::parameterId)
                                .toList());
            }
        }
        return new DeformerNode(
                id,
                name,
                parentId,
                parentPartId,
                true,
                1.0F,
                null,
                null,
                warpSnap,
                warpMorphSnap,
                rotSnap,
                rotMorphSnap,
                staticBaseAngle,
                staticRotForm,
                interps);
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

    private static GlueNode captureGlueNode(final CubismModel model, final Glue glue, final GlueTopology topo) {
        final float intensity = McpPoseStageEvaluators.clamp01(safeCall(glue::intensity, 1.0F));
        final List<GlueVertexBinding> bindings = safeCall(glue::vertexBindings, List.of());
        final GlueAuthoringSnapshot glueSnap = safeCall(glue::authoringSnapshot, null);
        final Map<String, ParameterInterpolation> interps =
                (glueSnap == null || glueSnap.axes().isEmpty())
                        ? Map.of()
                        : captureAxisInterpolations(
                                model,
                                ParameterBindingTarget.glue(glue.id()),
                                glueSnap.axes().stream()
                                        .map(GlueAuthoringSnapshot.Axis::parameterId)
                                        .toList());
        return new GlueNode(topo.id(), topo.drawableAId(), topo.drawableBId(), intensity, bindings, glueSnap, interps);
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
}
