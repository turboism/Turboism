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

        final Map<String, DeformerNode> deformersById = new LinkedHashMap<>();
        final List<Deformer> allDeformers = safeCall(() -> model.deformers().all(), List.of());
        for (Deformer deformer : allDeformers) {
            final String id = deformer.id().value();
            final String name = safeCall(deformer::name, id);
            final String parentId = safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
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
            deformersById.put(
                    id,
                    new DeformerNode(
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
                            interps));
        }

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

        final List<Glue> allGlues = safeCall(() -> model.glues().all(), List.of());
        final List<GlueNode> glueNodes = new ArrayList<>(allGlues.size());
        for (Glue glue : allGlues) {
            final String id = glue.id().value();
            String drawableAId = safeCall(() -> glue.drawableAId().value(), null);
            if (drawableAId == null) {
                final int idxA = safeCall(glue::drawableA, -1);
                if (idxA >= 0 && idxA < drawableNodes.size()) {
                    drawableAId = drawableNodes.get(idxA).id();
                }
            }
            String drawableBId = safeCall(() -> glue.drawableBId().value(), null);
            if (drawableBId == null) {
                final int idxB = safeCall(glue::drawableB, -1);
                if (idxB >= 0 && idxB < drawableNodes.size()) {
                    drawableBId = drawableNodes.get(idxB).id();
                }
            }
            if (drawableAId == null || drawableBId == null) {
                continue;
            }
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
            glueNodes.add(new GlueNode(id, drawableAId, drawableBId, intensity, bindings, glueSnap, interps));
        }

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
                Collections.unmodifiableMap(deformersById),
                List.copyOf(drawableNodes),
                List.of(),
                List.copyOf(glueNodes),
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
