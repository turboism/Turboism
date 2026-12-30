package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.captureAxisInterpolations;
import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.captureDeformers;
import static dev.turboism.plugin.mcp.geometry.McpPoseSnapshotCapture.captureGlues;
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
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

    private McpGeometrySnapshotCapture() {}

    static ModelPoseSnapshot captureGeometrySnapshot(final CubismModel model) {
        if (model == null) {
            return emptyGeometrySnapshot();
        }
        try (CubismModel.ReadScope ignored = openReadScope(model)) {
            return captureGeometryScopedSnapshot(model);
        }
    }

    private static ModelPoseSnapshot emptyGeometrySnapshot() {
        return new ModelPoseSnapshot(
                Map.of(),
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

    private static ModelPoseSnapshot captureGeometryScopedSnapshot(final CubismModel model) {
        final Map<String, ParameterSpec> paramsById = new LinkedHashMap<>();
        final Map<String, String> guidToId = new HashMap<>();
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

        final Map<String, DeformerNode> deformersById = captureDeformers(
                model,
                false,
                axes -> registerSyntheticWarpAxes(axes, paramsById, guidToId),
                axes -> registerSyntheticRotationAxes(axes, paramsById, guidToId));

        final List<Drawable> allDrawables = safeCall(() -> model.drawables().all(), List.of());
        final List<DrawableNode> drawableNodes = new ArrayList<>(allDrawables.size());
        for (int index = 0; index < allDrawables.size(); index++) {
            final Drawable drawable = allDrawables.get(index);
            final String id = drawable.id().value();
            final String guid = safeCall(drawable::guid, null);
            final String name = safeCall(drawable::name, id);
            final String parentId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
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
                if (baselinePos.length == 0
                        && !artSnap.sourceGeometry().positions().isEmpty()) {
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
            drawableNodes.add(new DrawableNode(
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
                    interps));
        }

        final List<GlueNode> glueNodes = captureGlues(model, drawableNodes);

        return new ModelPoseSnapshot(
                Map.of(),
                List.of(),
                null,
                DEFAULT_CANVAS_SIZE,
                DEFAULT_CANVAS_SIZE,
                new ViewportBounds(0.0, 0.0, DEFAULT_CANVAS_SIZE, DEFAULT_CANVAS_SIZE),
                Collections.unmodifiableMap(paramsById),
                Collections.unmodifiableMap(guidToId),
                Map.of(),
                deformersById,
                List.copyOf(drawableNodes),
                List.of(),
                glueNodes,
                List.of(),
                Set.of(),
                List.of());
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
