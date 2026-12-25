package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.GlueVertexBinding;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterBinding;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import dev.turboism.sdk.cubism.model.ParameterInterpolation;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Detached read-only software pose evaluator for MCP multi-pose inspection tools.
 *
 * <p>Captures a single immutable model snapshot on the UI thread without mutating live Cubism
 * parameters, opening authoring transactions, or touching Undo history. All keyform interpolation
 * (LINEAR, ELLIPSE, SNS_CURVE, repeat wrapping), BlendShape additive morph evaluation, Part
 * hierarchy opacity/color/mask propagation, Deformer chains, Glue seam vertex blending, ArtPath
 * stroke evaluation, and Model Alias expansion execute off the UI thread on the detached snapshot.</p>
 */
final class McpSoftwarePoseEvaluator {

    static final String RENDERER_ID = "software.pose_evaluator";
    private static final double DEFAULT_CANVAS_SIZE = 1000.0;
    private static final int MAX_DEFORMER_DEPTH = 128;

    private McpSoftwarePoseEvaluator() {}

    /** Fixed model-space viewport bounds shared across every pose in a scan. */
    record ViewportBounds(double minX, double minY, double width, double height) {}

    /** Immutable parameter metadata captured on the UI thread. */
    record ParameterSpec(
            int ordinal,
            String id,
            String guid,
            float minimum,
            float maximum,
            float defaultValue,
            float baselineValue,
            boolean repeat,
            List<ParameterBinding> bindings,
            boolean bindingsKnown,
            float[] keyValues) {}

    /** Immutable Part node captured on the UI thread. */
    record PartNode(
            String id,
            String name,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertClippingMask,
            PartAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable deformer node captured on the UI thread. */
    record DeformerNode(
            String id,
            String parentDeformerId,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            WarpAuthoringSnapshot warpSnapshot,
            WarpMorphSnapshot warpMorphSnapshot,
            RotationAuthoringSnapshot rotationSnapshot,
            RotationMorphSnapshot rotationMorphSnapshot,
            float staticBaseAngle,
            RotationDeformerForm staticRotationForm,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable drawable node captured on the UI thread. */
    record DrawableNode(
            String id,
            String name,
            String parentDeformerId,
            String parentPartId,
            int stableOrder,
            int drawOrder,
            float opacity,
            boolean visibleInHierarchy,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask,
            TexturePixels pixels,
            float[] uvs,
            int[] indices,
            float[] baselinePositions,
            ArtMeshAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable ArtPath node captured on the UI thread. */
    record ArtPathNode(
            String id,
            String name,
            String parentDeformerId,
            String parentPartId,
            int stableOrder,
            int drawOrder,
            float opacity,
            boolean visibleInHierarchy,
            boolean closed,
            String curveType,
            List<ArtPathPoint> baselinePoints,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask,
            ArtPathAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable Glue seam node captured on the UI thread. */
    record GlueNode(
            String id,
            String drawableAId,
            String drawableBId,
            float baselineIntensity,
            List<GlueVertexBinding> vertexBindings,
            GlueAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Immutable Model Alias node captured on the UI thread. */
    record AliasNode(
            String id,
            String name,
            String parentPartId,
            int stableOrder,
            ModelObjectReference referenceObject,
            boolean circulated,
            boolean visibleInHierarchy,
            float opacity,
            int drawOrder,
            BlendMode blendMode,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask,
            AliasAuthoringSnapshot authoringSnapshot,
            Map<String, ParameterInterpolation> axisInterpolations) {}

    /** Evaluated scene ready for unified draw-order software rasterization. */
    record EvaluatedScene(List<McpMeshRasterizer.RenderMesh> meshes, List<McpMeshRasterizer.RenderArtPath> artPaths) {}

    /** Complete immutable model snapshot used for off-UI-thread pose evaluation. */
    record ModelPoseSnapshot(
            Map<String, Object> state,
            List<Map<String, Object>> initialParameters,
            HistorySnapshot history,
            double canvasWidth,
            double canvasHeight,
            ViewportBounds viewport,
            Map<String, ParameterSpec> parametersById,
            Map<String, String> parameterGuidToId,
            Map<String, PartNode> partsById,
            Map<String, DeformerNode> deformersById,
            List<DrawableNode> drawables,
            List<ArtPathNode> artPaths,
            List<GlueNode> glues,
            List<AliasNode> aliases,
            Set<String> referencedMaskIds,
            List<String> diagnostics) {

        /** Computes the pose-specific state binding (same document/history, updated poseHash). */
        Map<String, Object> stateForPose(final Map<String, Float> poseValues) {
            final List<Map<String, Object>> rows = new ArrayList<>(parametersById.size());
            for (ParameterSpec spec : parametersById.values()) {
                final float val = poseValues.getOrDefault(spec.id(), spec.baselineValue());
                rows.add(Map.of("ordinal", spec.ordinal(), "id", spec.id(), "value", val));
            }
            final byte[] encoded = Json.stringify(rows).getBytes(StandardCharsets.UTF_8);
            final Map<String, Object> copy = new LinkedHashMap<>(state);
            copy.put("poseHash", McpDigests.sha256Hex(encoded));
            return Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Captures one immutable model snapshot on the UI thread and verifies that document, model,
     * history, and parameter state did not change during capture.
     */
    static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism, final McpRenderDomain render, final Object expectedState) {
        final McpRenderDomain.Context before = render.context();
        if (expectedState != null) {
            McpRenderDomain.requireExpected(expectedState, before.state());
        }
        final HistorySnapshot historyBefore = cubism.history().snapshot();
        requireHistoryBinding(historyBefore);

        final CubismModel model = before.model();
        final List<Parameter> allParams = model.parameters().all();
        final Map<String, ParameterSpec> paramsById = new LinkedHashMap<>();
        final Map<String, String> guidToId = new HashMap<>();
        for (int i = 0; i < allParams.size(); i++) {
            final Parameter param = allParams.get(i);
            final String id = param.id().value();
            final String guid = safeCall(param::guid, null);
            final float min = param.getMinimumValue();
            final float max = param.getMaximumValue();
            final float def = safeCall(param::getDefaultValue, 0.0F);
            final float val = param.getValue();
            if (!Float.isFinite(min) || !Float.isFinite(max) || !Float.isFinite(val) || min > max) {
                throw new UnsupportedOperationException("Invalid parameter range or value for " + id);
            }
            final boolean repeat =
                    safeCall(param::repeat, Optional.<Boolean>empty()).orElse(false);
            List<ParameterBinding> bindings = List.of();
            boolean bindingsKnown = true;
            try {
                bindings = List.copyOf(param.getParameterBindings());
            } catch (RuntimeException unavailable) {
                bindingsKnown = false;
            }
            final float[] keyValues = safeFloatArray(param::keyValues);
            final ParameterSpec spec = new ParameterSpec(
                    i,
                    id,
                    guid,
                    min,
                    max,
                    Float.isFinite(def) ? def : 0.0F,
                    val,
                    repeat,
                    bindings,
                    bindingsKnown,
                    keyValues);
            if (paramsById.putIfAbsent(id, spec) != null) {
                throw new UnsupportedOperationException("Ambiguous parameter IDs: " + id);
            }
            if (guid != null && !guid.isBlank()) {
                guidToId.putIfAbsent(guid, id);
            }
        }

        final Set<String> diagnostics = new LinkedHashSet<>();
        final Set<String> referencedMaskIds = new LinkedHashSet<>();

        // Capture Parts (hierarchy opacity, visibility, colors, clipping masks, and Cubism 5.3+ keyframes).
        final Map<String, PartNode> partsById = new LinkedHashMap<>();
        final List<Part> allParts = safeCall(() -> model.parts().all(), List.of());
        for (Part part : allParts) {
            final String id = part.id().value();
            final String name = safeCall(part::name, id);
            final String parentPartId = safeCall(part::parentId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            final boolean visible = safeCall(part::visibleInHierarchy, safeCall(part::visible, true));
            final float opacity = clamp01(safeCall(part::getOpacity, 1.0F));
            final Color multiply = safeCall(part::multiplyColor, null);
            final Color screen = safeCall(part::screenColor, null);
            final List<String> maskIds = toIdStrings(safeCall(part::maskIds, List.of()));
            referencedMaskIds.addAll(maskIds);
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
            partsById.put(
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

        // Capture Deformers (including Warp/Rotation BlendShape snapshots and extended interpolation).
        final Map<String, DeformerNode> deformersById = new LinkedHashMap<>();
        final List<Deformer> allDeformers = safeCall(() -> model.deformers().all(), List.of());
        for (Deformer deformer : allDeformers) {
            final String id = deformer.id().value();
            final String parentId = safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            final String parentPartId = safeCall(deformer::parentPartId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            final boolean visible = safeCall(deformer::visibleInHierarchy, safeCall(deformer::visible, true));
            final float opacity = clamp01(safeCall(deformer::getOpacity, 1.0F));
            final Color multiply = safeCall(deformer::multiplyColor, null);
            final Color screen = safeCall(deformer::screenColor, null);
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
                            parentId,
                            parentPartId,
                            visible,
                            opacity,
                            multiply,
                            screen,
                            warpSnap,
                            warpMorphSnap,
                            rotSnap,
                            rotMorphSnap,
                            staticBaseAngle,
                            staticRotForm,
                            interps));
        }

        // Pre-scan ArtPaths and Aliases to collect all referenced clipping-mask IDs before capturing Drawables.
        final List<ArtPath> allArtPaths = safeCall(() -> model.artPaths().all(), List.of());
        final List<List<String>> artPathMaskLists = new ArrayList<>(allArtPaths.size());
        for (ArtPath path : allArtPaths) {
            final List<String> masks = toIdStrings(safeCall(path::clippingMaskIds, List.of()));
            artPathMaskLists.add(masks);
            referencedMaskIds.addAll(masks);
        }

        final List<Alias> allAliases = safeCall(() -> model.aliases().all(), List.of());
        final List<List<String>> aliasMaskLists = new ArrayList<>(allAliases.size());
        for (Alias alias : allAliases) {
            final List<String> masks = toIdStrings(safeCall(alias::maskIds, List.of()));
            aliasMaskLists.add(masks);
            referencedMaskIds.addAll(masks);
        }

        final List<Drawable> allDrawables = model.drawables().all();
        final List<List<String>> drawableMaskLists = new ArrayList<>(allDrawables.size());
        for (Drawable drawable : allDrawables) {
            final List<String> masks = toIdStrings(safeCall(drawable::maskIds, List.of()));
            drawableMaskLists.add(masks);
            referencedMaskIds.addAll(masks);
        }

        // Capture Drawables (deduplicating shared atlases; retain geometry/pixels for hidden mask-source drawables).
        final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
        final List<DrawableNode> drawableNodes = new ArrayList<>(allDrawables.size());
        for (int index = 0; index < allDrawables.size(); index++) {
            final Drawable drawable = allDrawables.get(index);
            final String id = drawable.id().value();
            final String name = safeCall(drawable::name, id);
            final String parentId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            final String parentPartId = safeCall(drawable::parentPartId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
            final boolean needed = visible || referencedMaskIds.contains(id);
            final int drawOrder = safeCall(drawable::drawOrder, 0);
            final float opacity = clamp01(safeCall(drawable::getOpacity, 1.0F));
            final BlendMode blendMode = safeCall(drawable::blendMode, BlendMode.NORMAL);
            final Color multiply = safeCall(drawable::multiplyColor, null);
            final Color screen = safeCall(drawable::screenColor, null);
            final List<String> masks = drawableMaskLists.get(index);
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
            drawableNodes.add(new DrawableNode(
                    id,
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

        // Capture ArtPaths.
        final List<ArtPathNode> artPathNodes = new ArrayList<>(allArtPaths.size());
        for (int index = 0; index < allArtPaths.size(); index++) {
            final ArtPath path = allArtPaths.get(index);
            final String id = path.id().value();
            final String name = safeCall(path::name, id);
            final String parentDefId = safeCall(path::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            final String parentPartId = safeCall(path::parentPartId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            final boolean visible = safeCall(path::visibleInHierarchy, safeCall(path::visible, true));
            final int drawOrder = safeCall(path::drawOrder, 0);
            final float opacity = clamp01(safeCall(path::getOpacity, 1.0F));
            final boolean closed = safeCall(path::closed, false);
            final String curveType =
                    safeCall(path::curveType, Optional.<String>empty()).orElse(null);
            final List<ArtPathPoint> baselinePts = visible ? safeCall(path::controlPoints, List.of()) : List.of();
            final BlendMode blendMode = safeCall(path::blendMode, BlendMode.NORMAL);
            final Color multiply = safeCall(path::multiplyColor, null);
            final Color screen = safeCall(path::screenColor, null);
            final List<String> masks = artPathMaskLists.get(index);
            final boolean invertedMask = safeCall(path::invertClippingMask, false);
            final ArtPathAuthoringSnapshot pathSnap = visible ? safeCall(path::authoringSnapshot, null) : null;
            final Map<String, ParameterInterpolation> interps =
                    (pathSnap == null || pathSnap.axes().isEmpty())
                            ? Map.of()
                            : captureAxisInterpolations(
                                    model,
                                    ParameterBindingTarget.artPath(path.id()),
                                    pathSnap.axes().stream()
                                            .map(ArtPathAuthoringSnapshot.Axis::parameterId)
                                            .toList());
            artPathNodes.add(new ArtPathNode(
                    id,
                    name,
                    parentDefId,
                    parentPartId,
                    index,
                    drawOrder,
                    opacity,
                    visible,
                    closed,
                    curveType,
                    baselinePts,
                    blendMode,
                    multiply,
                    screen,
                    masks,
                    invertedMask,
                    pathSnap,
                    interps));
        }

        // Capture Glues.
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
            final float intensity = clamp01(safeCall(glue::intensity, 1.0F));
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

        // Capture Model Aliases.
        final List<AliasNode> aliasNodes = new ArrayList<>(allAliases.size());
        for (int index = 0; index < allAliases.size(); index++) {
            final Alias alias = allAliases.get(index);
            final String id = alias.id().value();
            final String name = safeCall(alias::name, id);
            final String parentPartId = safeCall(alias::parentPartId, Optional.<PartId>empty())
                    .map(PartId::value)
                    .orElse(null);
            final ModelObjectReference ref = safeCall(alias::referenceObject, Optional.<ModelObjectReference>empty())
                    .orElse(null);
            final boolean circulated = safeCall(alias::circulated, false);
            final boolean visible = safeCall(alias::visibleInHierarchy, safeCall(alias::visible, true));
            final float opacity = clamp01(safeCall(alias::getOpacity, 1.0F));
            final int drawOrder = safeCall(alias::drawOrder, 0);
            final BlendMode blendMode = safeCall(alias::blendMode, BlendMode.NORMAL);
            final Color multiply = safeCall(alias::multiplyColor, null);
            final Color screen = safeCall(alias::screenColor, null);
            final List<String> masks = aliasMaskLists.get(index);
            final boolean invertedMask = safeCall(alias::invertClippingMask, false);
            final AliasAuthoringSnapshot aliasSnap = safeCall(alias::authoringSnapshot, null);
            final Map<String, ParameterInterpolation> interps =
                    (aliasSnap == null || aliasSnap.axes().isEmpty())
                            ? Map.of()
                            : captureAxisInterpolations(
                                    model,
                                    ParameterBindingTarget.alias(alias.id()),
                                    aliasSnap.axes().stream()
                                            .map(AliasAuthoringSnapshot.Axis::parameterId)
                                            .toList());
            aliasNodes.add(new AliasNode(
                    id,
                    name,
                    parentPartId,
                    index,
                    ref,
                    circulated,
                    visible,
                    opacity,
                    drawOrder,
                    blendMode,
                    multiply,
                    screen,
                    masks,
                    invertedMask,
                    aliasSnap,
                    interps));
        }

        // Capture canvas metrics (optional).
        double canvasW = -1.0;
        double canvasH = -1.0;
        try {
            final Canvas canvas = model.canvas();
            if (canvas != null && canvas.widthPixels() > 0 && canvas.heightPixels() > 0) {
                canvasW = canvas.widthPixels();
                canvasH = canvas.heightPixels();
            }
        } catch (RuntimeException ignored) {
            // Canvas metrics unavailable; derive viewport from mesh bounds below.
        }

        // Verify model identity and history state after snapshot capture.
        final McpRenderDomain.Context after = render.context();
        final HistorySnapshot historyAfter = cubism.history().snapshot();
        requireHistoryBinding(historyAfter);
        if (!before.state().equals(after.state())
                || historyBefore.generation() != historyAfter.generation()
                || historyBefore.revision() != historyAfter.revision()
                || !historyBefore.documentBindingId().equals(historyAfter.documentBindingId())
                || !historyBefore.managerBindingId().equals(historyAfter.managerBindingId())) {
            throw new McpDomainSupport.Stale(
                    "Document, history, or parameter state changed during detached snapshot capture");
        }

        final double effectiveCanvasW = canvasW > 0 ? canvasW : DEFAULT_CANVAS_SIZE;
        final double effectiveCanvasH = canvasH > 0 ? canvasH : DEFAULT_CANVAS_SIZE;
        final ViewportBounds viewport = canvasW > 0 && canvasH > 0
                ? new ViewportBounds(0.0, 0.0, canvasW, canvasH)
                : computeFallbackViewport(
                        partsById,
                        deformersById,
                        drawableNodes,
                        artPathNodes,
                        glueNodes,
                        aliasNodes,
                        referencedMaskIds,
                        paramsById,
                        guidToId);

        return new ModelPoseSnapshot(
                after.state(),
                after.parameters(),
                historyAfter,
                effectiveCanvasW,
                effectiveCanvasH,
                viewport,
                Collections.unmodifiableMap(paramsById),
                Collections.unmodifiableMap(guidToId),
                Collections.unmodifiableMap(partsById),
                Collections.unmodifiableMap(deformersById),
                List.copyOf(drawableNodes),
                List.copyOf(artPathNodes),
                List.copyOf(glueNodes),
                List.copyOf(aliasNodes),
                Collections.unmodifiableSet(referencedMaskIds),
                List.copyOf(diagnostics));
    }

    /**
     * Evaluates all visible drawables, ArtPaths, Parts, Deformers, Glues, and Aliases at
     * {@code poseValues} off the UI thread and returns draw-order-sorted render primitives.
     */
    static EvaluatedScene evaluateScene(final ModelPoseSnapshot snapshot, final Map<String, Float> poseValues) {
        final Map<String, Float> resolvedParams =
                new HashMap<>(snapshot.parametersById().size());
        for (ParameterSpec spec : snapshot.parametersById().values()) {
            resolvedParams.put(spec.id(), poseValues.getOrDefault(spec.id(), spec.baselineValue()));
        }

        // 1. Evaluate Parts (ordinary keyframes + BlendShapes).
        final Map<String, EvaluatedPart> evaluatedParts =
                new HashMap<>(snapshot.partsById().size());
        for (PartNode part : snapshot.partsById().values()) {
            evaluatedParts.put(part.id(), evaluatePart(part, snapshot, resolvedParams));
        }

        // 2. Evaluate Deformers (ordinary keyframes + BlendShapes).
        final Map<String, EvaluatedDeformer> evaluatedDeformers =
                new HashMap<>(snapshot.deformersById().size());
        for (DeformerNode node : snapshot.deformersById().values()) {
            evaluatedDeformers.put(node.id(), evaluateDeformer(node, snapshot, resolvedParams));
        }

        // 3. Evaluate Drawables to model-space positions.
        final List<EvaluatedDrawableStage> drawableStages =
                new ArrayList<>(snapshot.drawables().size());
        final Map<String, float[]> modelPositionsByDrawableId =
                new HashMap<>(snapshot.drawables().size());
        for (DrawableNode drawable : snapshot.drawables()) {
            final boolean isMaskSource = snapshot.referencedMaskIds().contains(drawable.id());
            if (!drawable.visibleInHierarchy() && !isMaskSource) {
                continue;
            }
            final EvaluatedDrawable eval = evaluateDrawable(drawable, snapshot, resolvedParams);
            final float[] transformed =
                    applyDeformerChain(eval.positions(), drawable.parentDeformerId(), evaluatedDeformers);
            modelPositionsByDrawableId.put(drawable.id(), transformed);
            drawableStages.add(new EvaluatedDrawableStage(drawable, eval, transformed));
        }

        // 4. Apply Glue seam vertex blending in model space.
        if (!snapshot.glues().isEmpty()) {
            applyGlues(snapshot.glues(), modelPositionsByDrawableId, snapshot, resolvedParams);
        }

        // 5. Finalize RenderMeshes with combined Deformer + Part hierarchy visuals and masks.
        final List<McpMeshRasterizer.RenderMesh> meshes = new ArrayList<>(drawableStages.size());
        final Map<String, McpMeshRasterizer.RenderMesh> meshById = new HashMap<>(drawableStages.size());
        final Map<String, DrawableNode> drawableNodeById = new HashMap<>(drawableStages.size());
        for (EvaluatedDrawableStage stage : drawableStages) {
            final DrawableNode drawable = stage.node();
            final EvaluatedDrawable eval = stage.eval();
            final HierarchyVisual visual = combineFullHierarchyVisual(
                    drawable.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    drawable.maskIds(),
                    drawable.invertedMask(),
                    drawable.parentDeformerId(),
                    drawable.parentPartId(),
                    evaluatedDeformers,
                    evaluatedParts);
            final McpMeshRasterizer.RenderMesh rm = new McpMeshRasterizer.RenderMesh(
                    drawable.id(),
                    drawable.name(),
                    drawable.parentDeformerId(),
                    eval.drawOrder(),
                    drawable.stableOrder(),
                    visual.opacity(),
                    visual.visible(),
                    stage.modelPositions(),
                    drawable.uvs(),
                    drawable.indices(),
                    drawable.pixels(),
                    drawable.blendMode(),
                    visual.multiplyColor(),
                    visual.screenColor(),
                    visual.maskIds(),
                    visual.invertedMask());
            meshes.add(rm);
            meshById.put(rm.id(), rm);
            drawableNodeById.put(drawable.id(), drawable);
        }

        // 6. Evaluate ArtPaths.
        final List<McpMeshRasterizer.RenderArtPath> artPaths =
                new ArrayList<>(snapshot.artPaths().size());
        final Map<String, McpMeshRasterizer.RenderArtPath> artPathById =
                new HashMap<>(snapshot.artPaths().size());
        final Map<String, ArtPathNode> artPathNodeById =
                new HashMap<>(snapshot.artPaths().size());
        for (ArtPathNode path : snapshot.artPaths()) {
            if (!path.visibleInHierarchy()) {
                continue;
            }
            final EvaluatedArtPath eval = evaluateArtPath(path, snapshot, resolvedParams);
            final List<ArtPathPoint> transformedPts =
                    transformArtPathPoints(eval.points(), path.parentDeformerId(), evaluatedDeformers);
            final HierarchyVisual visual = combineFullHierarchyVisual(
                    path.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    path.maskIds(),
                    path.invertedMask(),
                    path.parentDeformerId(),
                    path.parentPartId(),
                    evaluatedDeformers,
                    evaluatedParts);
            final McpMeshRasterizer.RenderArtPath rap = new McpMeshRasterizer.RenderArtPath(
                    path.id(),
                    path.name(),
                    path.parentDeformerId(),
                    eval.drawOrder(),
                    path.stableOrder(),
                    visual.opacity(),
                    visual.visible(),
                    path.closed(),
                    path.curveType(),
                    transformedPts,
                    path.blendMode(),
                    visual.multiplyColor(),
                    visual.screenColor(),
                    visual.maskIds(),
                    visual.invertedMask());
            artPaths.add(rap);
            artPathById.put(rap.id(), rap);
            artPathNodeById.put(path.id(), path);
        }

        // 7. Evaluate Model Aliases.
        if (!snapshot.aliases().isEmpty()) {
            evaluateAliases(
                    snapshot,
                    resolvedParams,
                    evaluatedParts,
                    meshes,
                    artPaths,
                    meshById,
                    artPathById,
                    drawableNodeById,
                    artPathNodeById);
        }

        meshes.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));
        artPaths.sort(Comparator.comparingInt(McpMeshRasterizer.RenderArtPath::drawOrder)
                .thenComparingInt(McpMeshRasterizer.RenderArtPath::stableOrder));
        return new EvaluatedScene(List.copyOf(meshes), List.copyOf(artPaths));
    }

    /**
     * Evaluates all visible drawables at {@code poseValues} off the UI thread and returns
     * draw-order-sorted {@link McpMeshRasterizer.RenderMesh} instances ready for rasterization.
     */
    static List<McpMeshRasterizer.RenderMesh> evaluatePose(
            final ModelPoseSnapshot snapshot, final Map<String, Float> poseValues) {
        return evaluateScene(snapshot, poseValues).meshes();
    }

    /** Evaluates and software-rasterizes one pose into the requested viewport and crop. */
    static BufferedImage renderPose(
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> poseValues,
            final int fullWidth,
            final int fullHeight,
            final McpRenderDomain.Crop crop) {
        final EvaluatedScene scene = evaluateScene(snapshot, poseValues);
        final ViewportBounds vp = snapshot.viewport();
        return McpMeshRasterizer.rasterizeToViewport(
                scene.meshes(),
                scene.artPaths(),
                fullWidth,
                fullHeight,
                crop,
                vp.minX(),
                vp.minY(),
                vp.width(),
                vp.height());
    }

    // ---- Part evaluation ----

    private record EvaluatedPart(
            String id,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertClippingMask) {}

    private static EvaluatedPart evaluatePart(
            final PartNode node, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        final PartAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedPart(
                    node.id(),
                    node.parentPartId(),
                    node.visibleInHierarchy(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor(),
                    node.maskIds(),
                    node.invertClippingMask());
        }

        final Map<String, PartAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (PartAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }

        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            final PartAuthoringSnapshot.Form f = snap.forms().get(0);
            opacity = f.opacity();
            multiply = f.multiplyColor().orElse(multiply);
            screen = f.screenColor().orElse(screen);
        } else {
            final List<McpSoftwareInterpolation.AxisSpec> axisSpecs =
                    new ArrayList<>(snap.axes().size());
            for (PartAuthoringSnapshot.Axis axis : snap.axes()) {
                axisSpecs.add(new McpSoftwareInterpolation.AxisSpec(
                        axis.parameterGuid(),
                        axis.parameterId().value(),
                        axis.minimum(),
                        axis.defaultValue(),
                        axis.maximum(),
                        axis.keys(),
                        node.axisInterpolations().get(axis.parameterId().value())));
            }
            final Map<List<Float>, String> cellToForm =
                    new HashMap<>(snap.cells().size());
            for (PartAuthoringSnapshot.Cell cell : snap.cells()) {
                final Map<String, Float> byGuid =
                        new HashMap<>(cell.coordinates().size());
                for (PartAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                    byGuid.put(c.parameterGuid(), McpSoftwareInterpolation.normalizeZero(c.value()));
                }
                final List<Float> tuple = new ArrayList<>(axisSpecs.size());
                for (McpSoftwareInterpolation.AxisSpec axis : axisSpecs) {
                    tuple.add(byGuid.get(axis.guid()));
                }
                cellToForm.put(tuple, cell.formGuid());
            }
            final List<McpSoftwareInterpolation.WeightedForm<PartAuthoringSnapshot.Form>> weighted =
                    McpSoftwareInterpolation.interpolateGridWeights(
                            axisSpecs,
                            cellToForm,
                            formByGuid,
                            snapshot.parametersById(),
                            snapshot.parameterGuidToId(),
                            params);
            if (!weighted.isEmpty()) {
                double accOp = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final PartAuthoringSnapshot.Form f = wf.form();
                    accOp += w * f.opacity();
                    if (f.multiplyColor().isPresent()) {
                        final Color c = f.multiplyColor().get();
                        mulR += w * c.red();
                        mulG += w * c.green();
                        mulB += w * c.blue();
                        mulW += w;
                    }
                    if (f.screenColor().isPresent()) {
                        final Color c = f.screenColor().get();
                        scrR += w * c.red();
                        scrG += w * c.green();
                        scrB += w * c.blue();
                        scrW += w;
                    }
                }
                opacity = accOp;
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        // Apply Part BlendShape morph keys.
        if (!snap.morphKeys().isEmpty()) {
            final List<McpSoftwareInterpolation.MorphEntry<PartAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (PartAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final PartAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            final double[] mulDelta = new double[3];
            final double[] scrDelta = new double[3];
            for (var c : contribs) {
                final double baseOp = c.baseForm() != null ? c.baseForm().opacity() : 0.0;
                opacity += c.weight() * (c.form().opacity() - baseOp);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().multiplyColor(),
                        c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                        c.weight(),
                        mulDelta);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().screenColor(),
                        c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                        c.weight(),
                        scrDelta);
            }
            multiply = applyColorDelta(multiply, mulDelta, 1.0F);
            screen = applyColorDelta(screen, scrDelta, 0.0F);
        }

        return new EvaluatedPart(
                node.id(),
                node.parentPartId(),
                node.visibleInHierarchy(),
                clamp01((float) opacity),
                multiply,
                screen,
                node.maskIds(),
                node.invertClippingMask());
    }

    // ---- Drawable evaluation ----

    private record EvaluatedDrawable(
            float[] positions, int drawOrder, float opacity, Color multiplyColor, Color screenColor) {}

    private record EvaluatedDrawableStage(DrawableNode node, EvaluatedDrawable eval, float[] modelPositions) {}

    private static EvaluatedDrawable evaluateDrawable(
            final DrawableNode node, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        final ArtMeshAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedDrawable(
                    node.baselinePositions().clone(),
                    node.drawOrder(),
                    node.opacity(),
                    node.multiplyColor(),
                    node.screenColor());
        }

        final Map<String, ArtMeshAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (ArtMeshAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }

        float[] positions;
        int drawOrder = node.drawOrder();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            final ArtMeshAuthoringSnapshot.Form form = snap.forms().get(0);
            positions = pointsToFloats(form.positions());
            drawOrder = form.drawOrder();
            opacity = form.opacity().map(McpSoftwarePoseEvaluator::clamp01).orElse(node.opacity());
            multiply = form.multiplyColor().orElse(multiply);
            screen = form.screenColor().orElse(screen);
        } else {
            final List<McpSoftwareInterpolation.AxisSpec> axisSpecs =
                    new ArrayList<>(snap.axes().size());
            for (ArtMeshAuthoringSnapshot.Axis axis : snap.axes()) {
                axisSpecs.add(new McpSoftwareInterpolation.AxisSpec(
                        axis.parameterGuid(),
                        axis.parameterId().value(),
                        axis.minimum(),
                        axis.defaultValue(),
                        axis.maximum(),
                        axis.keys(),
                        node.axisInterpolations().get(axis.parameterId().value())));
            }
            final Map<List<Float>, String> cellToForm =
                    new HashMap<>(snap.cells().size());
            for (ArtMeshAuthoringSnapshot.Cell cell : snap.cells()) {
                final Map<String, Float> byGuid =
                        new HashMap<>(cell.coordinates().size());
                for (ArtMeshAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                    byGuid.put(c.parameterGuid(), McpSoftwareInterpolation.normalizeZero(c.value()));
                }
                final List<Float> tuple = new ArrayList<>(axisSpecs.size());
                for (McpSoftwareInterpolation.AxisSpec axis : axisSpecs) {
                    tuple.add(byGuid.get(axis.guid()));
                }
                cellToForm.put(tuple, cell.formGuid());
            }

            final float[] evaluatedPts = McpSoftwareInterpolation.interpolatePointGrid(
                    axisSpecs,
                    cellToForm,
                    formByGuid,
                    ArtMeshAuthoringSnapshot.Form::positions,
                    snapshot.parametersById(),
                    snapshot.parameterGuidToId(),
                    params);
            final List<McpSoftwareInterpolation.WeightedForm<ArtMeshAuthoringSnapshot.Form>> weighted =
                    McpSoftwareInterpolation.interpolateGridWeights(
                            axisSpecs,
                            cellToForm,
                            formByGuid,
                            snapshot.parametersById(),
                            snapshot.parameterGuidToId(),
                            params);
            if (evaluatedPts == null || weighted.isEmpty()) {
                positions = node.baselinePositions().clone();
            } else {
                positions = evaluatedPts;
                double accDrawOrder = 0.0;
                double accOpacity = 0.0, opacityWeight = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final ArtMeshAuthoringSnapshot.Form f = wf.form();
                    accDrawOrder += w * f.drawOrder();
                    if (f.opacity().isPresent()) {
                        accOpacity += w * f.opacity().get();
                        opacityWeight += w;
                    }
                    if (f.multiplyColor().isPresent()) {
                        final Color c = f.multiplyColor().get();
                        mulR += w * c.red();
                        mulG += w * c.green();
                        mulB += w * c.blue();
                        mulW += w;
                    }
                    if (f.screenColor().isPresent()) {
                        final Color c = f.screenColor().get();
                        scrR += w * c.red();
                        scrG += w * c.green();
                        scrB += w * c.blue();
                        scrW += w;
                    }
                }
                drawOrder = (int) Math.round(accDrawOrder);
                if (Math.abs(opacityWeight) > 1.0e-9) {
                    opacity = accOpacity / opacityWeight;
                }
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        // Apply ArtMesh BlendShape morph keys additively.
        if (!snap.morphKeys().isEmpty()) {
            final List<McpSoftwareInterpolation.MorphEntry<ArtMeshAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (ArtMeshAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final ArtMeshAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            final double[] mulDelta = new double[3];
            final double[] scrDelta = new double[3];
            for (var c : contribs) {
                final double w = c.weight();
                final List<Point2> formPts = c.form().positions();
                final List<Point2> basePts = c.baseForm() != null ? c.baseForm().positions() : null;
                final int vCount = Math.min(positions.length / 2, formPts.size());
                for (int v = 0; v < vCount; v++) {
                    final Point2 fp = formPts.get(v);
                    final float bx = (basePts != null && v < basePts.size())
                            ? basePts.get(v).x()
                            : 0.0F;
                    final float by = (basePts != null && v < basePts.size())
                            ? basePts.get(v).y()
                            : 0.0F;
                    positions[v * 2] += (float) (w * (fp.x() - bx));
                    positions[v * 2 + 1] += (float) (w * (fp.y() - by));
                }
                if (c.form().opacity().isPresent()) {
                    final double baseOp = c.baseForm() != null
                            ? c.baseForm().opacity().map(Float::doubleValue).orElse(0.0)
                            : 0.0;
                    opacity += w * (c.form().opacity().get() - baseOp);
                }
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().multiplyColor(),
                        c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                        w,
                        mulDelta);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().screenColor(),
                        c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                        w,
                        scrDelta);
            }
            multiply = applyColorDelta(multiply, mulDelta, 1.0F);
            screen = applyColorDelta(screen, scrDelta, 0.0F);
        }

        return new EvaluatedDrawable(positions, drawOrder, clamp01((float) opacity), multiply, screen);
    }

    // ---- Deformer evaluation ----

    private record EvaluatedDeformer(
            String id,
            String parentDeformerId,
            String parentPartId,
            boolean visibleInHierarchy,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            int warpRows,
            int warpColumns,
            float[] warpControlPoints,
            RotationDeformerForm rotationForm) {}

    private static EvaluatedDeformer evaluateDeformer(
            final DeformerNode node, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        if (node.warpSnapshot() != null || node.warpMorphSnapshot() != null) {
            return evaluateWarpDeformer(node, node.warpSnapshot(), node.warpMorphSnapshot(), snapshot, params);
        }
        if (node.rotationSnapshot() != null || node.rotationMorphSnapshot() != null) {
            return evaluateRotationDeformer(
                    node, node.rotationSnapshot(), node.rotationMorphSnapshot(), snapshot, params);
        }
        return new EvaluatedDeformer(
                node.id(),
                node.parentDeformerId(),
                node.parentPartId(),
                node.visibleInHierarchy(),
                node.opacity(),
                node.multiplyColor(),
                node.screenColor(),
                0,
                0,
                null,
                node.staticRotationForm());
    }

    private static EvaluatedDeformer evaluateWarpDeformer(
            final DeformerNode node,
            final WarpAuthoringSnapshot snap,
            final WarpMorphSnapshot morphSnap,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        int rows = snap != null ? snap.rows() : 0;
        int cols = snap != null ? snap.columns() : 0;
        float[] controlPoints = null;
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap != null && !snap.forms().isEmpty()) {
            if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
                final WarpAuthoringSnapshot.Form f = snap.forms().get(0);
                controlPoints = pointsToFloats(f.controlPoints());
                opacity = f.opacity().map(McpSoftwarePoseEvaluator::clamp01).orElse(node.opacity());
                multiply = f.multiplyColor().orElse(multiply);
                screen = f.screenColor().orElse(screen);
            } else {
                final List<McpSoftwareInterpolation.AxisSpec> axisSpecs =
                        new ArrayList<>(snap.axes().size());
                for (WarpAuthoringSnapshot.Axis axis : snap.axes()) {
                    axisSpecs.add(new McpSoftwareInterpolation.AxisSpec(
                            axis.parameterGuid(),
                            axis.parameterId().value(),
                            axis.minimum(),
                            axis.defaultValue(),
                            axis.maximum(),
                            axis.keys(),
                            node.axisInterpolations().get(axis.parameterId().value())));
                }
                final Map<List<Float>, String> cellToForm =
                        new HashMap<>(snap.cells().size());
                for (WarpAuthoringSnapshot.Cell cell : snap.cells()) {
                    final Map<String, Float> byGuid =
                            new HashMap<>(cell.coordinates().size());
                    for (WarpAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                        byGuid.put(c.parameterGuid(), McpSoftwareInterpolation.normalizeZero(c.value()));
                    }
                    final List<Float> tuple = new ArrayList<>(axisSpecs.size());
                    for (McpSoftwareInterpolation.AxisSpec axis : axisSpecs) {
                        tuple.add(byGuid.get(axis.guid()));
                    }
                    cellToForm.put(tuple, cell.formGuid());
                }
                final Map<String, WarpAuthoringSnapshot.Form> formByGuid =
                        new HashMap<>(snap.forms().size());
                for (WarpAuthoringSnapshot.Form f : snap.forms()) {
                    formByGuid.put(f.formGuid(), f);
                }
                final float[] evaluatedPts = McpSoftwareInterpolation.interpolatePointGrid(
                        axisSpecs,
                        cellToForm,
                        formByGuid,
                        WarpAuthoringSnapshot.Form::controlPoints,
                        snapshot.parametersById(),
                        snapshot.parameterGuidToId(),
                        params);
                final List<McpSoftwareInterpolation.WeightedForm<WarpAuthoringSnapshot.Form>> weighted =
                        McpSoftwareInterpolation.interpolateGridWeights(
                                axisSpecs,
                                cellToForm,
                                formByGuid,
                                snapshot.parametersById(),
                                snapshot.parameterGuidToId(),
                                params);
                if (evaluatedPts == null || weighted.isEmpty()) {
                    controlPoints = pointsToFloats(snap.forms().get(0).controlPoints());
                } else {
                    controlPoints = evaluatedPts;
                    double accOpacity = 0.0, opacityWeight = 0.0;
                    double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                    double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                    for (var wf : weighted) {
                        final double w = wf.weight();
                        final WarpAuthoringSnapshot.Form f = wf.form();
                        if (f.opacity().isPresent()) {
                            accOpacity += w * f.opacity().get();
                            opacityWeight += w;
                        }
                        if (f.multiplyColor().isPresent()) {
                            final Color c = f.multiplyColor().get();
                            mulR += w * c.red();
                            mulG += w * c.green();
                            mulB += w * c.blue();
                            mulW += w;
                        }
                        if (f.screenColor().isPresent()) {
                            final Color c = f.screenColor().get();
                            scrR += w * c.red();
                            scrG += w * c.green();
                            scrB += w * c.blue();
                            scrW += w;
                        }
                    }
                    if (Math.abs(opacityWeight) > 1.0e-9) {
                        opacity = accOpacity / opacityWeight;
                    }
                    if (Math.abs(mulW) > 1.0e-9) {
                        multiply = new Color(
                                clamp01((float) (mulR / mulW)),
                                clamp01((float) (mulG / mulW)),
                                clamp01((float) (mulB / mulW)),
                                1.0F);
                    }
                    if (Math.abs(scrW) > 1.0e-9) {
                        screen = new Color(
                                clamp01((float) (scrR / scrW)),
                                clamp01((float) (scrG / scrW)),
                                clamp01((float) (scrB / scrW)),
                                1.0F);
                    }
                }
            }
        }

        // Apply WarpDeformer BlendShape morph keys additively.
        if (morphSnap != null && !morphSnap.keys().isEmpty()) {
            if (controlPoints == null) {
                controlPoints = pointsToFloats(morphSnap.base().controlPoints());
                opacity = morphSnap.base().opacity();
            }
            if ((rows <= 0 || cols <= 0) && controlPoints != null && controlPoints.length >= 8) {
                final int pointCount = controlPoints.length / 2;
                final int side = (int) Math.round(Math.sqrt(pointCount));
                if (side >= 2 && side * side == pointCount) {
                    rows = side - 1;
                    cols = side - 1;
                }
            }
            final List<McpSoftwareInterpolation.MorphEntry<WarpMorphSnapshot.Form>> entries =
                    new ArrayList<>(morphSnap.keys().size());
            for (WarpMorphSnapshot.Key k : morphSnap.keys()) {
                entries.add(new McpSoftwareInterpolation.MorphEntry<>(
                        k.parameterGuid(), Optional.of(k.keyValue()), k.form()));
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, morphSnap.base(), snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            for (var c : contribs) {
                final double w = c.weight();
                final List<Point2> formPts = c.form().controlPoints();
                final List<Point2> basePts = c.baseForm().controlPoints();
                final int count = Math.min(controlPoints.length / 2, Math.min(formPts.size(), basePts.size()));
                for (int i = 0; i < count; i++) {
                    controlPoints[i * 2] +=
                            (float) (w * (formPts.get(i).x() - basePts.get(i).x()));
                    controlPoints[i * 2 + 1] +=
                            (float) (w * (formPts.get(i).y() - basePts.get(i).y()));
                }
                opacity += w * (c.form().opacity() - c.baseForm().opacity());
            }
        }

        return new EvaluatedDeformer(
                node.id(),
                node.parentDeformerId(),
                node.parentPartId(),
                node.visibleInHierarchy(),
                clamp01((float) opacity),
                multiply,
                screen,
                rows,
                cols,
                controlPoints,
                null);
    }

    private static EvaluatedDeformer evaluateRotationDeformer(
            final DeformerNode node,
            final RotationAuthoringSnapshot snap,
            final RotationMorphSnapshot morphSnap,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        RotationDeformerForm baseForm = node.staticRotationForm();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap != null && !snap.forms().isEmpty()) {
            if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
                final RotationAuthoringSnapshot.Form f = snap.forms().get(0);
                baseForm = f.value();
                opacity = f.opacity().map(McpSoftwarePoseEvaluator::clamp01).orElse(node.opacity());
                multiply = f.multiplyColor().orElse(multiply);
                screen = f.screenColor().orElse(screen);
            } else {
                final List<McpSoftwareInterpolation.AxisSpec> axisSpecs =
                        new ArrayList<>(snap.axes().size());
                for (RotationAuthoringSnapshot.Axis axis : snap.axes()) {
                    axisSpecs.add(new McpSoftwareInterpolation.AxisSpec(
                            axis.parameterGuid(),
                            axis.parameterId().value(),
                            axis.minimum(),
                            axis.defaultValue(),
                            axis.maximum(),
                            axis.keys(),
                            node.axisInterpolations().get(axis.parameterId().value())));
                }
                final Map<List<Float>, String> cellToForm =
                        new HashMap<>(snap.cells().size());
                for (RotationAuthoringSnapshot.Cell cell : snap.cells()) {
                    final Map<String, Float> byGuid =
                            new HashMap<>(cell.coordinates().size());
                    for (RotationAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                        byGuid.put(c.parameterGuid(), McpSoftwareInterpolation.normalizeZero(c.value()));
                    }
                    final List<Float> tuple = new ArrayList<>(axisSpecs.size());
                    for (McpSoftwareInterpolation.AxisSpec axis : axisSpecs) {
                        tuple.add(byGuid.get(axis.guid()));
                    }
                    cellToForm.put(tuple, cell.formGuid());
                }
                final Map<String, RotationAuthoringSnapshot.Form> formByGuid =
                        new HashMap<>(snap.forms().size());
                for (RotationAuthoringSnapshot.Form f : snap.forms()) {
                    formByGuid.put(f.formGuid(), f);
                }
                final List<McpSoftwareInterpolation.WeightedForm<RotationAuthoringSnapshot.Form>> weighted =
                        McpSoftwareInterpolation.interpolateGridWeights(
                                axisSpecs,
                                cellToForm,
                                formByGuid,
                                snapshot.parametersById(),
                                snapshot.parameterGuidToId(),
                                params);
                if (weighted.isEmpty()) {
                    baseForm = snap.forms().get(0).value();
                } else {
                    double angle = 0.0, originX = 0.0, originY = 0.0, scale = 0.0;
                    double accOpacity = 0.0, opacityWeight = 0.0;
                    double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                    double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                    double dominantWeight = -1.0;
                    boolean reflectedX = false, reflectedY = false;
                    for (var wf : weighted) {
                        final double w = wf.weight();
                        final RotationAuthoringSnapshot.Form f = wf.form();
                        final RotationDeformerForm val = f.value();
                        angle += w * val.angle();
                        originX += w * val.originX();
                        originY += w * val.originY();
                        scale += w * val.scale();
                        if (w > dominantWeight) {
                            dominantWeight = w;
                            reflectedX = val.reflectedX();
                            reflectedY = val.reflectedY();
                        }
                        if (f.opacity().isPresent()) {
                            accOpacity += w * f.opacity().get();
                            opacityWeight += w;
                        }
                        if (f.multiplyColor().isPresent()) {
                            final Color c = f.multiplyColor().get();
                            mulR += w * c.red();
                            mulG += w * c.green();
                            mulB += w * c.blue();
                            mulW += w;
                        }
                        if (f.screenColor().isPresent()) {
                            final Color c = f.screenColor().get();
                            scrR += w * c.red();
                            scrG += w * c.green();
                            scrB += w * c.blue();
                            scrW += w;
                        }
                    }
                    baseForm = new RotationDeformerForm(
                            (float) angle,
                            (float) originX,
                            (float) originY,
                            (float) Math.max(1.0e-5, scale),
                            reflectedX,
                            reflectedY);
                    if (Math.abs(opacityWeight) > 1.0e-9) {
                        opacity = accOpacity / opacityWeight;
                    }
                    if (Math.abs(mulW) > 1.0e-9) {
                        multiply = new Color(
                                clamp01((float) (mulR / mulW)),
                                clamp01((float) (mulG / mulW)),
                                clamp01((float) (mulB / mulW)),
                                1.0F);
                    }
                    if (Math.abs(scrW) > 1.0e-9) {
                        screen = new Color(
                                clamp01((float) (scrR / scrW)),
                                clamp01((float) (scrG / scrW)),
                                clamp01((float) (scrB / scrW)),
                                1.0F);
                    }
                }
            }
        }

        // Apply RotationDeformer BlendShape morph keys additively.
        if (morphSnap != null && !morphSnap.keys().isEmpty()) {
            if (baseForm == null) {
                baseForm = morphSnap.base().form();
                opacity = morphSnap.base().opacity();
            }
            double angle = baseForm.angle();
            double originX = baseForm.originX();
            double originY = baseForm.originY();
            double scale = baseForm.scale();
            final List<McpSoftwareInterpolation.MorphEntry<RotationMorphSnapshot.Form>> entries =
                    new ArrayList<>(morphSnap.keys().size());
            for (RotationMorphSnapshot.Key k : morphSnap.keys()) {
                entries.add(new McpSoftwareInterpolation.MorphEntry<>(
                        k.parameterGuid(), Optional.of(k.keyValue()), k.form()));
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, morphSnap.base(), snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            for (var c : contribs) {
                final double w = c.weight();
                final RotationDeformerForm ff = c.form().form();
                final RotationDeformerForm bf = c.baseForm().form();
                angle += w * (ff.angle() - bf.angle());
                originX += w * (ff.originX() - bf.originX());
                originY += w * (ff.originY() - bf.originY());
                scale += w * (ff.scale() - bf.scale());
                opacity += w * (c.form().opacity() - c.baseForm().opacity());
            }
            baseForm = new RotationDeformerForm(
                    (float) angle,
                    (float) originX,
                    (float) originY,
                    (float) Math.max(1.0e-5, scale),
                    baseForm.reflectedX(),
                    baseForm.reflectedY());
        }

        return new EvaluatedDeformer(
                node.id(),
                node.parentDeformerId(),
                node.parentPartId(),
                node.visibleInHierarchy(),
                clamp01((float) opacity),
                multiply,
                screen,
                0,
                0,
                null,
                baseForm);
    }

    // ---- Glue seam vertex blending ----

    private static void applyGlues(
            final List<GlueNode> glues,
            final Map<String, float[]> modelPositionsByDrawableId,
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params) {
        for (GlueNode glue : glues) {
            if (glue.vertexBindings().isEmpty()) {
                continue;
            }
            final float[] posA = modelPositionsByDrawableId.get(glue.drawableAId());
            final float[] posB = modelPositionsByDrawableId.get(glue.drawableBId());
            if (posA == null || posB == null) {
                continue;
            }
            final float intensity = evaluateGlueIntensity(glue, snapshot, params);
            if (intensity <= 0.0F) {
                continue;
            }
            final int countA = posA.length / 2;
            final int countB = posB.length / 2;
            for (GlueVertexBinding b : glue.vertexBindings()) {
                final int ia = b.vertexIndexA();
                final int ib = b.vertexIndexB();
                if (ia < 0 || ib < 0 || ia >= countA || ib >= countB) {
                    continue;
                }
                final double ax = posA[ia * 2];
                final double ay = posA[ia * 2 + 1];
                final double bx = posB[ib * 2];
                final double by = posB[ib * 2 + 1];
                final double wSum = (double) b.weightA() + (double) b.weightB();
                final double wa = wSum > 1.0e-6 ? b.weightA() / wSum : 0.5;
                final double wb = wSum > 1.0e-6 ? b.weightB() / wSum : 0.5;
                final double targetX = wa * ax + wb * bx;
                final double targetY = wa * ay + wb * by;
                posA[ia * 2] = (float) (ax + intensity * (targetX - ax));
                posA[ia * 2 + 1] = (float) (ay + intensity * (targetY - ay));
                posB[ib * 2] = (float) (bx + intensity * (targetX - bx));
                posB[ib * 2 + 1] = (float) (by + intensity * (targetY - by));
            }
        }
    }

    private static float evaluateGlueIntensity(
            final GlueNode glue, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        final GlueAuthoringSnapshot snap = glue.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return glue.baselineIntensity();
        }
        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            return clamp01(snap.forms().get(0).intensity());
        }
        final List<McpSoftwareInterpolation.AxisSpec> axisSpecs =
                new ArrayList<>(snap.axes().size());
        for (GlueAuthoringSnapshot.Axis axis : snap.axes()) {
            axisSpecs.add(new McpSoftwareInterpolation.AxisSpec(
                    axis.parameterGuid(),
                    axis.parameterId().value(),
                    axis.minimum(),
                    axis.defaultValue(),
                    axis.maximum(),
                    axis.keys(),
                    glue.axisInterpolations().get(axis.parameterId().value())));
        }
        final Map<List<Float>, String> cellToForm = new HashMap<>(snap.cells().size());
        for (GlueAuthoringSnapshot.Cell cell : snap.cells()) {
            final Map<String, Float> byGuid = new HashMap<>(cell.coordinates().size());
            for (GlueAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                byGuid.put(c.parameterGuid(), McpSoftwareInterpolation.normalizeZero(c.value()));
            }
            final List<Float> tuple = new ArrayList<>(axisSpecs.size());
            for (McpSoftwareInterpolation.AxisSpec axis : axisSpecs) {
                tuple.add(byGuid.get(axis.guid()));
            }
            cellToForm.put(tuple, cell.formGuid());
        }
        final Map<String, GlueAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (GlueAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        final var weighted = McpSoftwareInterpolation.interpolateGridWeights(
                axisSpecs, cellToForm, formByGuid, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
        if (weighted.isEmpty()) {
            return glue.baselineIntensity();
        }
        double acc = 0.0;
        for (var wf : weighted) {
            acc += wf.weight() * wf.form().intensity();
        }
        return clamp01((float) acc);
    }

    // ---- ArtPath evaluation ----

    private record EvaluatedArtPath(
            List<ArtPathPoint> points, int drawOrder, float opacity, Color multiplyColor, Color screenColor) {}

    private static EvaluatedArtPath evaluateArtPath(
            final ArtPathNode node, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        final ArtPathAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedArtPath(
                    node.baselinePoints(), node.drawOrder(), node.opacity(), node.multiplyColor(), node.screenColor());
        }
        final Map<String, ArtPathAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (ArtPathAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }

        List<ArtPathPoint> basePoints;
        int drawOrder = node.drawOrder();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            final ArtPathAuthoringSnapshot.Form f = snap.forms().get(0);
            basePoints = f.controlPoints();
            drawOrder = f.drawOrder();
            opacity = f.opacity().map(McpSoftwarePoseEvaluator::clamp01).orElse(node.opacity());
            multiply = f.multiplyColor().orElse(multiply);
            screen = f.screenColor().orElse(screen);
        } else {
            final List<McpSoftwareInterpolation.AxisSpec> axisSpecs =
                    new ArrayList<>(snap.axes().size());
            for (ArtPathAuthoringSnapshot.Axis axis : snap.axes()) {
                axisSpecs.add(new McpSoftwareInterpolation.AxisSpec(
                        axis.parameterGuid(),
                        axis.parameterId().value(),
                        axis.minimum(),
                        axis.defaultValue(),
                        axis.maximum(),
                        axis.keys(),
                        node.axisInterpolations().get(axis.parameterId().value())));
            }
            final Map<List<Float>, String> cellToForm =
                    new HashMap<>(snap.cells().size());
            for (ArtPathAuthoringSnapshot.Cell cell : snap.cells()) {
                final Map<String, Float> byGuid =
                        new HashMap<>(cell.coordinates().size());
                for (ArtPathAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                    byGuid.put(c.parameterGuid(), McpSoftwareInterpolation.normalizeZero(c.value()));
                }
                final List<Float> tuple = new ArrayList<>(axisSpecs.size());
                for (McpSoftwareInterpolation.AxisSpec axis : axisSpecs) {
                    tuple.add(byGuid.get(axis.guid()));
                }
                cellToForm.put(tuple, cell.formGuid());
            }
            final float[] evaluatedCoords = McpSoftwareInterpolation.interpolatePointGrid(
                    axisSpecs,
                    cellToForm,
                    formByGuid,
                    f -> f.controlPoints().stream().map(ArtPathPoint::position).toList(),
                    snapshot.parametersById(),
                    snapshot.parameterGuidToId(),
                    params);
            final var weighted = McpSoftwareInterpolation.interpolateGridWeights(
                    axisSpecs, cellToForm, formByGuid, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            if (evaluatedCoords == null || weighted.isEmpty()) {
                basePoints = node.baselinePoints();
            } else {
                final ArtPathAuthoringSnapshot.Form templateForm =
                        weighted.get(0).form();
                final int ptCount = templateForm.controlPoints().size();
                final double[] widths = new double[ptCount];
                final double[] ptOpacities = new double[ptCount];
                final double[] ptR = new double[ptCount];
                final double[] ptG = new double[ptCount];
                final double[] ptB = new double[ptCount];
                final double[] ptA = new double[ptCount];
                double accDrawOrder = 0.0;
                double accOpacity = 0.0, opacityWeight = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final ArtPathAuthoringSnapshot.Form f = wf.form();
                    accDrawOrder += w * f.drawOrder();
                    final int n = Math.min(ptCount, f.controlPoints().size());
                    for (int i = 0; i < n; i++) {
                        final ArtPathPoint p = f.controlPoints().get(i);
                        widths[i] += w * p.width();
                        ptOpacities[i] += w * p.opacity();
                        ptR[i] += w * p.color().red();
                        ptG[i] += w * p.color().green();
                        ptB[i] += w * p.color().blue();
                        ptA[i] += w * p.color().alpha();
                    }
                    if (f.opacity().isPresent()) {
                        accOpacity += w * f.opacity().get();
                        opacityWeight += w;
                    }
                    if (f.multiplyColor().isPresent()) {
                        final Color c = f.multiplyColor().get();
                        mulR += w * c.red();
                        mulG += w * c.green();
                        mulB += w * c.blue();
                        mulW += w;
                    }
                    if (f.screenColor().isPresent()) {
                        final Color c = f.screenColor().get();
                        scrR += w * c.red();
                        scrG += w * c.green();
                        scrB += w * c.blue();
                        scrW += w;
                    }
                }
                final List<ArtPathPoint> pts = new ArrayList<>(ptCount);
                for (int i = 0; i < ptCount; i++) {
                    final ArtPathPoint tpl = templateForm.controlPoints().get(i);
                    pts.add(new ArtPathPoint(
                            tpl.pointId(),
                            new Point2(evaluatedCoords[i * 2], evaluatedCoords[i * 2 + 1]),
                            Math.max(0.0F, (float) widths[i]),
                            clamp01((float) ptOpacities[i]),
                            new Color(
                                    clamp01((float) ptR[i]),
                                    clamp01((float) ptG[i]),
                                    clamp01((float) ptB[i]),
                                    clamp01((float) ptA[i])),
                            tpl.corner()));
                }
                basePoints = pts;
                drawOrder = (int) Math.round(accDrawOrder);
                if (Math.abs(opacityWeight) > 1.0e-9) {
                    opacity = accOpacity / opacityWeight;
                }
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        // Apply ArtPath BlendShape morph keys.
        if (!snap.morphKeys().isEmpty() && !basePoints.isEmpty()) {
            final List<McpSoftwareInterpolation.MorphEntry<ArtPathAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (ArtPathAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final ArtPathAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            if (!contribs.isEmpty()) {
                final int n = basePoints.size();
                final double[] xs = new double[n];
                final double[] ys = new double[n];
                final double[] ws = new double[n];
                final double[] ops = new double[n];
                for (int i = 0; i < n; i++) {
                    final ArtPathPoint p = basePoints.get(i);
                    xs[i] = p.position().x();
                    ys[i] = p.position().y();
                    ws[i] = p.width();
                    ops[i] = p.opacity();
                }
                final double[] mulDelta = new double[3];
                final double[] scrDelta = new double[3];
                for (var c : contribs) {
                    final double w = c.weight();
                    final List<ArtPathPoint> fp = c.form().controlPoints();
                    final List<ArtPathPoint> bp =
                            c.baseForm() != null ? c.baseForm().controlPoints() : null;
                    final int count = Math.min(n, fp.size());
                    for (int i = 0; i < count; i++) {
                        final ArtPathPoint fpt = fp.get(i);
                        final ArtPathPoint bpt = (bp != null && i < bp.size()) ? bp.get(i) : null;
                        xs[i] += w
                                * (fpt.position().x()
                                        - (bpt != null ? bpt.position().x() : 0.0));
                        ys[i] += w
                                * (fpt.position().y()
                                        - (bpt != null ? bpt.position().y() : 0.0));
                        ws[i] += w * (fpt.width() - (bpt != null ? bpt.width() : 0.0));
                        ops[i] += w * (fpt.opacity() - (bpt != null ? bpt.opacity() : 0.0));
                    }
                    if (c.form().opacity().isPresent()) {
                        final double baseOp = c.baseForm() != null
                                ? c.baseForm().opacity().map(Float::doubleValue).orElse(0.0)
                                : 0.0;
                        opacity += w * (c.form().opacity().get() - baseOp);
                    }
                    McpSoftwareInterpolation.accumulateColorDelta(
                            c.form().multiplyColor(),
                            c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                            w,
                            mulDelta);
                    McpSoftwareInterpolation.accumulateColorDelta(
                            c.form().screenColor(),
                            c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                            w,
                            scrDelta);
                }
                final List<ArtPathPoint> morphed = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    final ArtPathPoint orig = basePoints.get(i);
                    morphed.add(new ArtPathPoint(
                            orig.pointId(),
                            new Point2((float) xs[i], (float) ys[i]),
                            Math.max(0.0F, (float) ws[i]),
                            clamp01((float) ops[i]),
                            orig.color(),
                            orig.corner()));
                }
                basePoints = morphed;
                multiply = applyColorDelta(multiply, mulDelta, 1.0F);
                screen = applyColorDelta(screen, scrDelta, 0.0F);
            }
        }

        return new EvaluatedArtPath(basePoints, drawOrder, clamp01((float) opacity), multiply, screen);
    }

    private static List<ArtPathPoint> transformArtPathPoints(
            final List<ArtPathPoint> points,
            final String parentDeformerId,
            final Map<String, EvaluatedDeformer> deformers) {
        if (parentDeformerId == null || points.isEmpty()) {
            return points;
        }
        final float[] raw = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            raw[i * 2] = points.get(i).position().x();
            raw[i * 2 + 1] = points.get(i).position().y();
        }
        final float[] transformed = applyDeformerChain(raw, parentDeformerId, deformers);
        final List<ArtPathPoint> out = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            final ArtPathPoint p = points.get(i);
            out.add(new ArtPathPoint(
                    p.pointId(),
                    new Point2(transformed[i * 2], transformed[i * 2 + 1]),
                    p.width(),
                    p.opacity(),
                    p.color(),
                    p.corner()));
        }
        return out;
    }

    // ---- Model Alias evaluation ----

    private static void evaluateAliases(
            final ModelPoseSnapshot snapshot,
            final Map<String, Float> params,
            final Map<String, EvaluatedPart> evaluatedParts,
            final List<McpMeshRasterizer.RenderMesh> meshes,
            final List<McpMeshRasterizer.RenderArtPath> artPaths,
            final Map<String, McpMeshRasterizer.RenderMesh> meshById,
            final Map<String, McpMeshRasterizer.RenderArtPath> artPathById,
            final Map<String, DrawableNode> drawableNodeById,
            final Map<String, ArtPathNode> artPathNodeById) {
        final Map<String, AliasNode> aliasById =
                new HashMap<>(snapshot.aliases().size());
        for (AliasNode a : snapshot.aliases()) {
            aliasById.put(a.id(), a);
        }

        for (AliasNode alias : snapshot.aliases()) {
            if (alias.circulated() || alias.referenceObject() == null || !alias.visibleInHierarchy()) {
                continue;
            }
            // Follow alias-to-alias chains safely without cycles.
            ModelObjectReference resolved = alias.referenceObject();
            final Set<String> visitedAliases = new HashSet<>();
            visitedAliases.add(alias.id());
            while (resolved != null && resolved.kind() == ModelObjectKind.ALIAS) {
                if (!visitedAliases.add(resolved.id())) {
                    resolved = null;
                    break;
                }
                final AliasNode next = aliasById.get(resolved.id());
                if (next == null || next.circulated()) {
                    resolved = null;
                    break;
                }
                resolved = next.referenceObject();
            }
            if (resolved == null) {
                continue;
            }

            final EvaluatedAlias eval = evaluateAliasVisual(alias, snapshot, params);
            final HierarchyVisual aliasVisual = combinePartHierarchyVisual(
                    alias.visibleInHierarchy(),
                    eval.opacity(),
                    eval.multiplyColor(),
                    eval.screenColor(),
                    alias.maskIds(),
                    alias.invertedMask(),
                    alias.parentPartId(),
                    evaluatedParts);
            if (!aliasVisual.visible() || aliasVisual.opacity() <= 0.0F) {
                continue;
            }

            if (resolved.kind() == ModelObjectKind.ART_MESH) {
                final McpMeshRasterizer.RenderMesh target = meshById.get(resolved.id());
                if (target != null) {
                    meshes.add(cloneAliasedMesh(alias, eval.drawOrder(), aliasVisual, target));
                }
            } else if (resolved.kind() == ModelObjectKind.ART_PATH) {
                final McpMeshRasterizer.RenderArtPath target = artPathById.get(resolved.id());
                if (target != null) {
                    artPaths.add(cloneAliasedArtPath(alias, eval.drawOrder(), aliasVisual, target));
                }
            } else if (resolved.kind() == ModelObjectKind.PART) {
                final String targetPartId = resolved.id();
                for (Map.Entry<String, DrawableNode> entry : drawableNodeById.entrySet()) {
                    if (isUnderPart(entry.getValue().parentPartId(), targetPartId, snapshot.partsById())) {
                        final McpMeshRasterizer.RenderMesh target = meshById.get(entry.getKey());
                        if (target != null) {
                            meshes.add(cloneAliasedMesh(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
                for (Map.Entry<String, ArtPathNode> entry : artPathNodeById.entrySet()) {
                    if (isUnderPart(entry.getValue().parentPartId(), targetPartId, snapshot.partsById())) {
                        final McpMeshRasterizer.RenderArtPath target = artPathById.get(entry.getKey());
                        if (target != null) {
                            artPaths.add(cloneAliasedArtPath(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
            } else if (resolved.kind() == ModelObjectKind.WARP_DEFORMER
                    || resolved.kind() == ModelObjectKind.ROTATION_DEFORMER) {
                final String targetDefId = resolved.id();
                for (Map.Entry<String, DrawableNode> entry : drawableNodeById.entrySet()) {
                    if (isUnderDeformer(entry.getValue().parentDeformerId(), targetDefId, snapshot.deformersById())) {
                        final McpMeshRasterizer.RenderMesh target = meshById.get(entry.getKey());
                        if (target != null) {
                            meshes.add(cloneAliasedMesh(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
                for (Map.Entry<String, ArtPathNode> entry : artPathNodeById.entrySet()) {
                    if (isUnderDeformer(entry.getValue().parentDeformerId(), targetDefId, snapshot.deformersById())) {
                        final McpMeshRasterizer.RenderArtPath target = artPathById.get(entry.getKey());
                        if (target != null) {
                            artPaths.add(cloneAliasedArtPath(alias, eval.drawOrder(), aliasVisual, target));
                        }
                    }
                }
            }
        }
    }

    private record EvaluatedAlias(int drawOrder, float opacity, Color multiplyColor, Color screenColor) {}

    private static EvaluatedAlias evaluateAliasVisual(
            final AliasNode node, final ModelPoseSnapshot snapshot, final Map<String, Float> params) {
        final AliasAuthoringSnapshot snap = node.authoringSnapshot();
        if (snap == null || snap.forms().isEmpty()) {
            return new EvaluatedAlias(node.drawOrder(), node.opacity(), node.multiplyColor(), node.screenColor());
        }
        final Map<String, AliasAuthoringSnapshot.Form> formByGuid =
                new HashMap<>(snap.forms().size());
        for (AliasAuthoringSnapshot.Form f : snap.forms()) {
            formByGuid.put(f.formGuid(), f);
        }
        int drawOrder = node.drawOrder();
        double opacity = node.opacity();
        Color multiply = node.multiplyColor();
        Color screen = node.screenColor();

        if (snap.axes().isEmpty() || snap.cells().isEmpty()) {
            final AliasAuthoringSnapshot.Form f = snap.forms().get(0);
            opacity = f.opacity();
            drawOrder = f.drawOrder().orElse(drawOrder);
            multiply = f.multiplyColor().orElse(multiply);
            screen = f.screenColor().orElse(screen);
        } else {
            final List<McpSoftwareInterpolation.AxisSpec> axisSpecs =
                    new ArrayList<>(snap.axes().size());
            for (AliasAuthoringSnapshot.Axis axis : snap.axes()) {
                axisSpecs.add(new McpSoftwareInterpolation.AxisSpec(
                        axis.parameterGuid(),
                        axis.parameterId().value(),
                        axis.minimum(),
                        axis.defaultValue(),
                        axis.maximum(),
                        axis.keys(),
                        node.axisInterpolations().get(axis.parameterId().value())));
            }
            final Map<List<Float>, String> cellToForm =
                    new HashMap<>(snap.cells().size());
            for (AliasAuthoringSnapshot.Cell cell : snap.cells()) {
                final Map<String, Float> byGuid =
                        new HashMap<>(cell.coordinates().size());
                for (AliasAuthoringSnapshot.Coordinate c : cell.coordinates()) {
                    byGuid.put(c.parameterGuid(), McpSoftwareInterpolation.normalizeZero(c.value()));
                }
                final List<Float> tuple = new ArrayList<>(axisSpecs.size());
                for (McpSoftwareInterpolation.AxisSpec axis : axisSpecs) {
                    tuple.add(byGuid.get(axis.guid()));
                }
                cellToForm.put(tuple, cell.formGuid());
            }
            final var weighted = McpSoftwareInterpolation.interpolateGridWeights(
                    axisSpecs, cellToForm, formByGuid, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            if (!weighted.isEmpty()) {
                double accOp = 0.0;
                double accDraw = 0.0, drawW = 0.0;
                double mulR = 0.0, mulG = 0.0, mulB = 0.0, mulW = 0.0;
                double scrR = 0.0, scrG = 0.0, scrB = 0.0, scrW = 0.0;
                for (var wf : weighted) {
                    final double w = wf.weight();
                    final AliasAuthoringSnapshot.Form f = wf.form();
                    accOp += w * f.opacity();
                    if (f.drawOrder().isPresent()) {
                        accDraw += w * f.drawOrder().get();
                        drawW += w;
                    }
                    if (f.multiplyColor().isPresent()) {
                        final Color c = f.multiplyColor().get();
                        mulR += w * c.red();
                        mulG += w * c.green();
                        mulB += w * c.blue();
                        mulW += w;
                    }
                    if (f.screenColor().isPresent()) {
                        final Color c = f.screenColor().get();
                        scrR += w * c.red();
                        scrG += w * c.green();
                        scrB += w * c.blue();
                        scrW += w;
                    }
                }
                opacity = accOp;
                if (Math.abs(drawW) > 1.0e-9) {
                    drawOrder = (int) Math.round(accDraw / drawW);
                }
                if (Math.abs(mulW) > 1.0e-9) {
                    multiply = new Color(
                            clamp01((float) (mulR / mulW)),
                            clamp01((float) (mulG / mulW)),
                            clamp01((float) (mulB / mulW)),
                            1.0F);
                }
                if (Math.abs(scrW) > 1.0e-9) {
                    screen = new Color(
                            clamp01((float) (scrR / scrW)),
                            clamp01((float) (scrG / scrW)),
                            clamp01((float) (scrB / scrW)),
                            1.0F);
                }
            }
        }

        if (!snap.morphKeys().isEmpty()) {
            final List<McpSoftwareInterpolation.MorphEntry<AliasAuthoringSnapshot.Form>> entries =
                    new ArrayList<>(snap.morphKeys().size());
            for (AliasAuthoringSnapshot.MorphKey mk : snap.morphKeys()) {
                final AliasAuthoringSnapshot.Form f = formByGuid.get(mk.formGuid());
                if (f != null) {
                    entries.add(new McpSoftwareInterpolation.MorphEntry<>(mk.parameterGuid(), mk.keyValue(), f));
                }
            }
            final var contribs = McpSoftwareInterpolation.evaluateMorphContributions(
                    entries, null, snapshot.parametersById(), snapshot.parameterGuidToId(), params);
            final double[] mulDelta = new double[3];
            final double[] scrDelta = new double[3];
            for (var c : contribs) {
                final double baseOp = c.baseForm() != null ? c.baseForm().opacity() : 0.0;
                opacity += c.weight() * (c.form().opacity() - baseOp);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().multiplyColor(),
                        c.baseForm() != null ? c.baseForm().multiplyColor() : Optional.empty(),
                        c.weight(),
                        mulDelta);
                McpSoftwareInterpolation.accumulateColorDelta(
                        c.form().screenColor(),
                        c.baseForm() != null ? c.baseForm().screenColor() : Optional.empty(),
                        c.weight(),
                        scrDelta);
            }
            multiply = applyColorDelta(multiply, mulDelta, 1.0F);
            screen = applyColorDelta(screen, scrDelta, 0.0F);
        }
        return new EvaluatedAlias(drawOrder, clamp01((float) opacity), multiply, screen);
    }

    private static McpMeshRasterizer.RenderMesh cloneAliasedMesh(
            final AliasNode alias,
            final int aliasDrawOrder,
            final HierarchyVisual aliasVisual,
            final McpMeshRasterizer.RenderMesh target) {
        final List<String> combinedMasks = mergeMaskIds(target.maskIds(), aliasVisual.maskIds());
        final boolean inverted = !aliasVisual.maskIds().isEmpty() ? aliasVisual.invertedMask() : target.invertedMask();
        return new McpMeshRasterizer.RenderMesh(
                alias.id() + "::" + target.id(),
                alias.name(),
                target.parentDeformerId(),
                aliasDrawOrder,
                100_000 + alias.stableOrder() * 1000 + target.stableOrder(),
                clamp01(target.opacity() * aliasVisual.opacity()),
                target.visibleInHierarchy() && aliasVisual.visible(),
                target.positions(),
                target.uvs(),
                target.indices(),
                target.pixels(),
                alias.blendMode() != null ? alias.blendMode() : target.blendMode(),
                combineMultiply(target.multiplyColor(), aliasVisual.multiplyColor()),
                combineScreen(target.screenColor(), aliasVisual.screenColor()),
                combinedMasks,
                inverted);
    }

    private static McpMeshRasterizer.RenderArtPath cloneAliasedArtPath(
            final AliasNode alias,
            final int aliasDrawOrder,
            final HierarchyVisual aliasVisual,
            final McpMeshRasterizer.RenderArtPath target) {
        final List<String> combinedMasks = mergeMaskIds(target.maskIds(), aliasVisual.maskIds());
        final boolean inverted = !aliasVisual.maskIds().isEmpty() ? aliasVisual.invertedMask() : target.invertedMask();
        return new McpMeshRasterizer.RenderArtPath(
                alias.id() + "::" + target.id(),
                alias.name(),
                target.parentDeformerId(),
                aliasDrawOrder,
                100_000 + alias.stableOrder() * 1000 + target.stableOrder(),
                clamp01(target.opacity() * aliasVisual.opacity()),
                target.visibleInHierarchy() && aliasVisual.visible(),
                target.closed(),
                target.curveType(),
                target.points(),
                alias.blendMode() != null ? alias.blendMode() : target.blendMode(),
                combineMultiply(target.multiplyColor(), aliasVisual.multiplyColor()),
                combineScreen(target.screenColor(), aliasVisual.screenColor()),
                combinedMasks,
                inverted);
    }

    private static boolean isUnderPart(
            final String startPartId, final String ancestorPartId, final Map<String, PartNode> partsById) {
        String current = startPartId;
        int depth = 0;
        while (current != null && depth < MAX_DEFORMER_DEPTH) {
            if (current.equals(ancestorPartId)) {
                return true;
            }
            final PartNode p = partsById.get(current);
            current = p != null ? p.parentPartId() : null;
            depth++;
        }
        return false;
    }

    private static boolean isUnderDeformer(
            final String startDefId, final String ancestorDefId, final Map<String, DeformerNode> deformersById) {
        String current = startDefId;
        int depth = 0;
        while (current != null && depth < MAX_DEFORMER_DEPTH) {
            if (current.equals(ancestorDefId)) {
                return true;
            }
            final DeformerNode d = deformersById.get(current);
            current = d != null ? d.parentDeformerId() : null;
            depth++;
        }
        return false;
    }

    // ---- Deformer hierarchy transforms ----

    private static float[] applyDeformerChain(
            final float[] localPositions, final String directParentId, final Map<String, EvaluatedDeformer> deformers) {
        float[] current = localPositions;
        String parentId = directParentId;
        int depth = 0;
        while (parentId != null && depth < MAX_DEFORMER_DEPTH) {
            final EvaluatedDeformer deformer = deformers.get(parentId);
            if (deformer == null) {
                break;
            }
            if (deformer.warpControlPoints() != null && deformer.warpRows() > 0 && deformer.warpColumns() > 0) {
                current = applyWarpTransform(
                        current, deformer.warpRows(), deformer.warpColumns(), deformer.warpControlPoints());
            } else if (deformer.rotationForm() != null) {
                current = applyRotationTransform(current, deformer.rotationForm());
            }
            parentId = deformer.parentDeformerId();
            depth++;
        }
        return current;
    }

    /**
     * Applies a WarpDeformer's bilinear grid transform from local normalized {@code [0,1]x[0,1]}
     * coordinates to its parent's coordinate space, extrapolating smoothly from boundary cells.
     */
    static float[] applyWarpTransform(
            final float[] positions, final int rows, final int columns, final float[] controlPoints) {
        final int stride = columns + 1;
        final float[] out = new float[positions.length];
        for (int i = 0; i + 1 < positions.length; i += 2) {
            final double u = positions[i] * (double) columns;
            final double v = positions[i + 1] * (double) rows;
            final int col = Math.max(0, Math.min(columns - 1, (int) Math.floor(u)));
            final int row = Math.max(0, Math.min(rows - 1, (int) Math.floor(v)));
            final double fu = u - col;
            final double fv = v - row;

            final int idx00 = (row * stride + col) * 2;
            final int idx10 = (row * stride + col + 1) * 2;
            final int idx01 = ((row + 1) * stride + col) * 2;
            final int idx11 = ((row + 1) * stride + col + 1) * 2;

            final double w00 = (1.0 - fu) * (1.0 - fv);
            final double w10 = fu * (1.0 - fv);
            final double w01 = (1.0 - fu) * fv;
            final double w11 = fu * fv;

            out[i] = (float) (w00 * controlPoints[idx00]
                    + w10 * controlPoints[idx10]
                    + w01 * controlPoints[idx01]
                    + w11 * controlPoints[idx11]);
            out[i + 1] = (float) (w00 * controlPoints[idx00 + 1]
                    + w10 * controlPoints[idx10 + 1]
                    + w01 * controlPoints[idx01 + 1]
                    + w11 * controlPoints[idx11 + 1]);
        }
        return out;
    }

    /**
     * Applies a RotationDeformer's reflection, uniform scale, 2D rotation, and pivot translation
     * from local space to its parent's coordinate space.
     */
    static float[] applyRotationTransform(final float[] positions, final RotationDeformerForm form) {
        final double rad = Math.toRadians(form.angle());
        final double cos = Math.cos(rad);
        final double sin = Math.sin(rad);
        final double scaleX = form.reflectedX() ? -form.scale() : form.scale();
        final double scaleY = form.reflectedY() ? -form.scale() : form.scale();
        final double ox = form.originX();
        final double oy = form.originY();

        final float[] out = new float[positions.length];
        for (int i = 0; i + 1 < positions.length; i += 2) {
            final double sx = positions[i] * scaleX;
            final double sy = positions[i + 1] * scaleY;
            out[i] = (float) (sx * cos - sy * sin + ox);
            out[i + 1] = (float) (sx * sin + sy * cos + oy);
        }
        return out;
    }

    // ---- Hierarchy visual & mask propagation (Deformer + Part) ----

    private record HierarchyVisual(
            boolean visible,
            float opacity,
            Color multiplyColor,
            Color screenColor,
            List<String> maskIds,
            boolean invertedMask) {}

    private static HierarchyVisual combineFullHierarchyVisual(
            final boolean baseVisible,
            final float baseOpacity,
            final Color baseMultiply,
            final Color baseScreen,
            final List<String> baseMaskIds,
            final boolean baseInvertedMask,
            final String directDeformerId,
            final String directPartId,
            final Map<String, EvaluatedDeformer> deformers,
            final Map<String, EvaluatedPart> parts) {
        boolean visible = baseVisible;
        float opacity = baseOpacity;
        Color multiply = baseMultiply;
        Color screen = baseScreen;
        String defId = directDeformerId;
        int depth = 0;
        while (defId != null && depth < MAX_DEFORMER_DEPTH) {
            final EvaluatedDeformer deformer = deformers.get(defId);
            if (deformer == null) {
                break;
            }
            visible = visible && deformer.visibleInHierarchy();
            opacity = clamp01(opacity * deformer.opacity());
            multiply = combineMultiply(multiply, deformer.multiplyColor());
            screen = combineScreen(screen, deformer.screenColor());
            defId = deformer.parentDeformerId();
            depth++;
        }
        return combinePartHierarchyVisual(
                visible, opacity, multiply, screen, baseMaskIds, baseInvertedMask, directPartId, parts);
    }

    private static HierarchyVisual combinePartHierarchyVisual(
            final boolean baseVisible,
            final float baseOpacity,
            final Color baseMultiply,
            final Color baseScreen,
            final List<String> baseMaskIds,
            final boolean baseInvertedMask,
            final String directPartId,
            final Map<String, EvaluatedPart> parts) {
        boolean visible = baseVisible;
        float opacity = baseOpacity;
        Color multiply = baseMultiply;
        Color screen = baseScreen;
        final LinkedHashSet<String> masks = new LinkedHashSet<>(baseMaskIds);
        boolean inverted = baseInvertedMask;
        String partId = directPartId;
        int depth = 0;
        while (partId != null && depth < MAX_DEFORMER_DEPTH) {
            final EvaluatedPart part = parts.get(partId);
            if (part == null) {
                break;
            }
            visible = visible && part.visibleInHierarchy();
            opacity = clamp01(opacity * part.opacity());
            multiply = combineMultiply(multiply, part.multiplyColor());
            screen = combineScreen(screen, part.screenColor());
            if (!part.maskIds().isEmpty()) {
                if (masks.isEmpty()) {
                    inverted = part.invertClippingMask();
                }
                masks.addAll(part.maskIds());
            }
            partId = part.parentPartId();
            depth++;
        }
        return new HierarchyVisual(visible, opacity, multiply, screen, List.copyOf(masks), inverted);
    }

    private static List<String> mergeMaskIds(final List<String> first, final List<String> second) {
        if (first.isEmpty()) {
            return second;
        }
        if (second.isEmpty()) {
            return first;
        }
        final LinkedHashSet<String> merged = new LinkedHashSet<>(first);
        merged.addAll(second);
        return List.copyOf(merged);
    }

    private static Color applyColorDelta(final Color base, final double[] rgbDelta, final float defaultChannel) {
        if (Math.abs(rgbDelta[0]) <= 1.0e-9 && Math.abs(rgbDelta[1]) <= 1.0e-9 && Math.abs(rgbDelta[2]) <= 1.0e-9) {
            return base;
        }
        final float br = base != null ? base.red() : defaultChannel;
        final float bg = base != null ? base.green() : defaultChannel;
        final float bb = base != null ? base.blue() : defaultChannel;
        return new Color(
                clamp01((float) (br + rgbDelta[0])),
                clamp01((float) (bg + rgbDelta[1])),
                clamp01((float) (bb + rgbDelta[2])),
                1.0F);
    }

    private static Color combineMultiply(final Color a, final Color b) {
        if (a == null) return b;
        if (b == null) return a;
        return new Color(
                clamp01(a.red() * b.red()), clamp01(a.green() * b.green()), clamp01(a.blue() * b.blue()), 1.0F);
    }

    private static Color combineScreen(final Color a, final Color b) {
        if (a == null) return b;
        if (b == null) return a;
        return new Color(
                clamp01(1.0F - (1.0F - a.red()) * (1.0F - b.red())),
                clamp01(1.0F - (1.0F - a.green()) * (1.0F - b.green())),
                clamp01(1.0F - (1.0F - a.blue()) * (1.0F - b.blue())),
                1.0F);
    }

    // ---- Helpers ----

    private static Map<String, ParameterInterpolation> captureAxisInterpolations(
            final CubismModel model, final ParameterBindingTarget target, final List<ParameterId> axisParamIds) {
        if (axisParamIds == null || axisParamIds.isEmpty()) {
            return Map.of();
        }
        Map<String, ParameterInterpolation> out = null;
        for (ParameterId paramId : axisParamIds) {
            final ParameterInterpolation interp =
                    safeCall(() -> model.parameterBindings(paramId).interpolation(target), null);
            if (interp != null) {
                if (out == null) {
                    out = new HashMap<>(axisParamIds.size());
                }
                out.put(paramId.value(), interp);
            }
        }
        return out == null ? Map.of() : Collections.unmodifiableMap(out);
    }

    private static List<String> toIdStrings(final List<ArtMeshId> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        final List<String> out = new ArrayList<>(ids.size());
        for (ArtMeshId id : ids) {
            if (id != null && !id.value().isBlank()) {
                out.add(id.value());
            }
        }
        return List.copyOf(out);
    }

    private static ViewportBounds computeFallbackViewport(
            final Map<String, PartNode> partsById,
            final Map<String, DeformerNode> deformersById,
            final List<DrawableNode> drawables,
            final List<ArtPathNode> artPaths,
            final List<GlueNode> glues,
            final List<AliasNode> aliases,
            final Set<String> referencedMaskIds,
            final Map<String, ParameterSpec> paramsById,
            final Map<String, String> guidToId) {
        final Map<String, Float> baselineParams = new HashMap<>(paramsById.size());
        for (ParameterSpec spec : paramsById.values()) {
            baselineParams.put(spec.id(), spec.baselineValue());
        }
        final ModelPoseSnapshot temp = new ModelPoseSnapshot(
                Map.of(),
                List.of(),
                null,
                DEFAULT_CANVAS_SIZE,
                DEFAULT_CANVAS_SIZE,
                new ViewportBounds(0.0, 0.0, DEFAULT_CANVAS_SIZE, DEFAULT_CANVAS_SIZE),
                paramsById,
                guidToId,
                partsById,
                deformersById,
                drawables,
                artPaths,
                glues,
                aliases,
                referencedMaskIds,
                List.of());
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        final EvaluatedScene scene = evaluateScene(temp, baselineParams);
        for (McpMeshRasterizer.RenderMesh mesh : scene.meshes()) {
            final float[] pos = mesh.positions();
            for (int i = 0; i + 1 < pos.length; i += 2) {
                final double x = pos[i];
                final double y = pos[i + 1];
                if (Double.isFinite(x) && Double.isFinite(y)) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        for (McpMeshRasterizer.RenderArtPath path : scene.artPaths()) {
            for (ArtPathPoint pt : path.points()) {
                final double x = pt.position().x();
                final double y = pt.position().y();
                if (Double.isFinite(x) && Double.isFinite(y)) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }
        if (!Double.isFinite(minX) || !Double.isFinite(minY)) {
            return new ViewportBounds(0.0, 0.0, DEFAULT_CANVAS_SIZE, DEFAULT_CANVAS_SIZE);
        }
        final double spanW = Math.max(1.0, maxX - minX);
        final double spanH = Math.max(1.0, maxY - minY);
        return new ViewportBounds(minX, minY, spanW, spanH);
    }

    private static void requireHistoryBinding(final HistorySnapshot value) {
        if (value.availability() != HistorySnapshot.Availability.AVAILABLE
                || value.documentBindingId().isBlank()
                || value.managerBindingId().isBlank()) {
            throw new UnsupportedOperationException("No exact history binding");
        }
    }

    private static float[] pointsToFloats(final List<Point2> points) {
        final float[] out = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            final Point2 p = points.get(i);
            out[i * 2] = p.x();
            out[i * 2 + 1] = p.y();
        }
        return out;
    }

    private static float clamp01(final float value) {
        if (!Float.isFinite(value)) return 0.0F;
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static <T> T safeCall(final Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value != null ? value : fallback;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }

    private static float[] safeFloatArray(final Supplier<FloatSequence> supplier) {
        try {
            final FloatSequence seq = supplier.get();
            final float[] out = new float[seq.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = seq.get(i);
            }
            return out;
        } catch (RuntimeException unavailable) {
            return new float[0];
        }
    }

    private static int[] safeIntArray(final Supplier<IntSequence> supplier) {
        try {
            final IntSequence seq = supplier.get();
            final int[] out = new int[seq.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = seq.get(i);
            }
            return out;
        } catch (RuntimeException unavailable) {
            return new int[0];
        }
    }
}
