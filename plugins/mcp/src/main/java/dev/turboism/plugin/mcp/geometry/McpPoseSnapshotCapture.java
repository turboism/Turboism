package dev.turboism.plugin.mcp.geometry;

import static dev.turboism.plugin.mcp.geometry.McpSoftwarePoseEvaluator.*;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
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
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/** Snapshot capture helpers for {@link McpSoftwarePoseEvaluator}. */
final class McpPoseSnapshotCapture {

    private static final double DEFAULT_CANVAS_SIZE = 1000.0;

    private McpPoseSnapshotCapture() {}

    /**
     * Captures one immutable model snapshot on the UI thread and verifies that document, model,
     * history, and parameter state did not change during capture.
     * @param cubism the cubism
     * @param render the render
     * @param expectedState the expected state
     * @return the result
     */
    public static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism, final McpRenderGeometry.RenderContextSource render, final Object expectedState) {
        return captureSnapshot(cubism, render, expectedState, null);
    }

    /**
     * Handles capture snapshot.
     *
     * @param cubism the cubism
     * @param render the render
     * @param expectedState the expected state
     * @param bindingParameterIds the binding parameter ids
     * @return the result
     */
    public static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism,
            final McpRenderGeometry.RenderContextSource render,
            final Object expectedState,
            final Set<String> bindingParameterIds) {
        return captureSnapshot(cubism, render, expectedState, bindingParameterIds, false);
    }

    /**
     * Captures one immutable model snapshot on the UI thread with optional inclusion of hidden
     * drawables and ArtPaths.
     *
     * @param cubism the cubism facade
     * @param render the render context source
     * @param expectedState optional expected state binding
     * @param bindingParameterIds optional parameter IDs whose bindings should be read
     * @param includeHidden whether hidden drawables and ArtPaths should retain geometry and textures
     * @return immutable model pose snapshot
     */
    public static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism,
            final McpRenderGeometry.RenderContextSource render,
            final Object expectedState,
            final Set<String> bindingParameterIds,
            final boolean includeHidden) {
        return captureSnapshot(cubism, render, expectedState, bindingParameterIds, includeHidden, null);
    }

    /**
     * Captures one immutable model snapshot on the UI thread with optional inclusion of hidden
     * drawables and optional pruning to the minimal dependency subgraph required for
     * {@code targetArtMeshIds}.
     *
     * @param cubism the cubism facade
     * @param render the render context source
     * @param expectedState optional expected state binding
     * @param bindingParameterIds optional parameter IDs whose bindings should be read
     * @param includeHidden whether hidden drawables and ArtPaths should retain geometry and textures
     * @param targetArtMeshIds optional non-empty set of target ArtMesh IDs to prune capture to
     * @return immutable model pose snapshot
     */
    public static ModelPoseSnapshot captureSnapshot(
            final CubismFacade cubism,
            final McpRenderGeometry.RenderContextSource render,
            final Object expectedState,
            final Set<String> bindingParameterIds,
            final boolean includeHidden,
            final Set<String> targetArtMeshIds) {
        final McpRenderGeometry.RenderContext before = render.context();
        if (expectedState != null) {
            McpRenderGeometry.requireExpected(expectedState, before.state());
        }
        final HistorySnapshot historyBefore = cubism.history().snapshot();
        requireHistoryBinding(historyBefore);

        final CubismModel model = before.model();
        try (CubismModel.ReadScope ignored = openReadScope(model)) {
            return captureScopedSnapshot(
                    cubism, render, before, historyBefore, model, bindingParameterIds, includeHidden, targetArtMeshIds);
        }
    }

    static CubismModel.ReadScope openReadScope(final CubismModel model) {
        try {
            final CubismModel.ReadScope scope = model.openReadScope();
            return scope != null ? scope : CubismModel.ReadScope.NOOP;
        } catch (UnsupportedOperationException unavailable) {
            return CubismModel.ReadScope.NOOP;
        }
    }

    private static ModelPoseSnapshot captureScopedSnapshot(
            final CubismFacade cubism,
            final McpRenderGeometry.RenderContextSource render,
            final McpRenderGeometry.RenderContext before,
            final HistorySnapshot historyBefore,
            final CubismModel model,
            final Set<String> bindingParameterIds,
            final boolean includeHidden,
            final Set<String> targetArtMeshIds) {
        final boolean filterTargets = targetArtMeshIds != null && !targetArtMeshIds.isEmpty();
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
            boolean bindingsKnown = false;
            if (bindingParameterIds == null || bindingParameterIds.contains(id)) {
                bindingsKnown = true;
                try {
                    bindings = List.copyOf(param.getParameterBindings());
                } catch (RuntimeException unavailable) {
                    bindingsKnown = false;
                }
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

        final Map<String, PartNode> partsById;
        final Map<String, DeformerNode> deformersById;
        final List<DrawableNode> drawableNodes;
        final List<ArtPathNode> artPathNodes;
        final List<GlueNode> glueNodes;
        final List<AliasNode> aliasNodes;

        if (filterTargets) {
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
            final Map<String, Integer> drawableIndexById =
                    new HashMap<>(Math.max(16, (int) (drawableCount / 0.75F) + 1));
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
            final Set<String> requiredDrawableIds =
                    new LinkedHashSet<>(targetArtMeshIds.size() + referencedMaskIds.size());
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
                    final String bId =
                            resolveGlueEndpointId(glue, false, drawableCount, idx -> drawableIdsByIndex[idx]);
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
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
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
            drawableNodes = prunedDrawables;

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
            partsById = prunedParts;

            // Collect ancestor Deformers of required Drawables and capture only those Deformers.
            if (directDeformerParents.isEmpty()) {
                deformersById = Map.of();
            } else {
                final List<Deformer> allDeformers =
                        safeCall(() -> model.deformers().all(), List.of());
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

            // Target-filtered pick snapshots omit ArtPaths and Aliases.
            artPathNodes = List.of();
            aliasNodes = List.of();
        } else {
            // Capture Parts (hierarchy opacity, visibility, colors, clipping masks, and Cubism 5.3+ keyframes).
            partsById = new LinkedHashMap<>();
            final List<Part> allParts = safeCall(() -> model.parts().all(), List.of());
            for (Part part : allParts) {
                final String id = part.id().value();
                final String name = safeCall(part::name, id);
                final String parentPartId = safeCall(part::parentId, Optional.<PartId>empty())
                        .map(PartId::value)
                        .orElse(null);
                final boolean visible = safeCall(part::visibleInHierarchy, safeCall(part::visible, true));
                final float opacity = McpPoseStageEvaluators.clamp01(safeCall(part::getOpacity, 1.0F));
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
            deformersById = captureDeformers(model, true, null, null);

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

            // Capture Drawables (deduplicating shared atlases; retain geometry/pixels for hidden mask-source
            // drawables).
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
            drawableNodes = new ArrayList<>(allDrawables.size());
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
                final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
                final boolean needed = includeHidden || visible || referencedMaskIds.contains(id);
                final int drawOrder = safeCall(drawable::drawOrder, 0);
                final float opacity = McpPoseStageEvaluators.clamp01(safeCall(drawable::getOpacity, 1.0F));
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

            // Capture ArtPaths.
            artPathNodes = new ArrayList<>(allArtPaths.size());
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
                final float opacity = McpPoseStageEvaluators.clamp01(safeCall(path::getOpacity, 1.0F));
                final boolean closed = safeCall(path::closed, false);
                final String curveType =
                        safeCall(path::curveType, Optional.<String>empty()).orElse(null);
                final boolean pathNeeded = includeHidden || visible;
                final List<ArtPathPoint> baselinePts =
                        pathNeeded ? safeCall(path::controlPoints, List.of()) : List.of();
                final BlendMode blendMode = safeCall(path::blendMode, BlendMode.NORMAL);
                final Color multiply = safeCall(path::multiplyColor, null);
                final Color screen = safeCall(path::screenColor, null);
                final List<String> masks = artPathMaskLists.get(index);
                final boolean invertedMask = safeCall(path::invertClippingMask, false);
                final ArtPathAuthoringSnapshot pathSnap = pathNeeded ? safeCall(path::authoringSnapshot, null) : null;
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
            glueNodes = captureGlues(model, drawableNodes);

            // Capture Model Aliases.
            aliasNodes = new ArrayList<>(allAliases.size());
            for (int index = 0; index < allAliases.size(); index++) {
                final Alias alias = allAliases.get(index);
                final String id = alias.id().value();
                final String name = safeCall(alias::name, id);
                final String parentPartId = safeCall(alias::parentPartId, Optional.<PartId>empty())
                        .map(PartId::value)
                        .orElse(null);
                final ModelObjectReference ref = safeCall(
                                alias::referenceObject, Optional.<ModelObjectReference>empty())
                        .orElse(null);
                final boolean circulated = safeCall(alias::circulated, false);
                final boolean visible = safeCall(alias::visibleInHierarchy, safeCall(alias::visible, true));
                final float opacity = McpPoseStageEvaluators.clamp01(safeCall(alias::getOpacity, 1.0F));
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
        final McpRenderGeometry.RenderContext after = render.context();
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
                deformersById,
                List.copyOf(drawableNodes),
                List.copyOf(artPathNodes),
                glueNodes,
                List.copyOf(aliasNodes),
                Collections.unmodifiableSet(referencedMaskIds),
                List.copyOf(diagnostics));
    }

    // ---- Helpers ----

    static Map<String, DeformerNode> captureDeformers(
            final CubismModel model,
            final boolean captureAppearance,
            final Consumer<List<WarpAuthoringSnapshot.Axis>> warpAxesConsumer,
            final Consumer<List<RotationAuthoringSnapshot.Axis>> rotationAxesConsumer) {
        final Map<String, DeformerNode> deformersById = new LinkedHashMap<>();
        final List<Deformer> allDeformers = safeCall(() -> model.deformers().all(), List.of());
        for (Deformer deformer : allDeformers) {
            final String id = deformer.id().value();
            final String parentId = safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                    .map(DeformerId::value)
                    .orElse(null);
            deformersById.put(
                    id,
                    captureDeformerNode(
                            model, deformer, id, parentId, captureAppearance, warpAxesConsumer, rotationAxesConsumer));
        }
        return Collections.unmodifiableMap(deformersById);
    }

    static DeformerNode captureDeformerNode(
            final CubismModel model,
            final Deformer deformer,
            final String id,
            final String parentId,
            final boolean captureAppearance,
            final Consumer<List<WarpAuthoringSnapshot.Axis>> warpAxesConsumer,
            final Consumer<List<RotationAuthoringSnapshot.Axis>> rotationAxesConsumer) {
        final String name = safeCall(deformer::name, id);
        final String parentPartId = safeCall(deformer::parentPartId, Optional.<PartId>empty())
                .map(PartId::value)
                .orElse(null);
        final boolean visible =
                captureAppearance ? safeCall(deformer::visibleInHierarchy, safeCall(deformer::visible, true)) : true;
        final float opacity =
                captureAppearance ? McpPoseStageEvaluators.clamp01(safeCall(deformer::getOpacity, 1.0F)) : 1.0F;
        final Color multiply = captureAppearance ? safeCall(deformer::multiplyColor, null) : null;
        final Color screen = captureAppearance ? safeCall(deformer::screenColor, null) : null;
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
                if (warpAxesConsumer != null) {
                    warpAxesConsumer.accept(warpSnap.axes());
                }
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
                if (rotationAxesConsumer != null) {
                    rotationAxesConsumer.accept(rotSnap.axes());
                }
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
                interps);
    }

    static List<GlueNode> captureGlues(final CubismModel model, final List<DrawableNode> drawableNodes) {
        final List<Glue> allGlues = safeCall(() -> model.glues().all(), List.of());
        final List<GlueNode> glueNodes = new ArrayList<>(allGlues.size());
        final int drawableCount = drawableNodes.size();
        for (Glue glue : allGlues) {
            final String drawableAId = resolveGlueEndpointId(
                    glue, true, drawableCount, idx -> drawableNodes.get(idx).id());
            final String drawableBId = resolveGlueEndpointId(
                    glue, false, drawableCount, idx -> drawableNodes.get(idx).id());
            if (drawableAId != null && drawableBId != null) {
                glueNodes.add(captureGlueNode(model, glue, glue.id().value(), drawableAId, drawableBId));
            }
        }
        return List.copyOf(glueNodes);
    }

    static String resolveGlueEndpointId(
            final Glue glue, final boolean firstEndpoint, final int drawableCount, final IntFunction<String> idAt) {
        final String endpointId = firstEndpoint
                ? safeCall(() -> glue.drawableAId().value(), null)
                : safeCall(() -> glue.drawableBId().value(), null);
        if (endpointId != null) {
            return endpointId;
        }
        final int idx = firstEndpoint ? safeCall(glue::drawableA, -1) : safeCall(glue::drawableB, -1);
        return (idx >= 0 && idx < drawableCount) ? idAt.apply(idx) : null;
    }

    static GlueNode captureGlueNode(
            final CubismModel model, final Glue glue, final String id, final String aId, final String bId) {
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
        return new GlueNode(id, aId, bId, intensity, bindings, glueSnap, interps);
    }

    static Map<String, ParameterInterpolation> captureAxisInterpolations(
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

    static float[] pointsToFloats(final List<Point2> points) {
        final float[] out = new float[points.size() * 2];
        for (int i = 0; i < points.size(); i++) {
            final Point2 p = points.get(i);
            out[i * 2] = p.x();
            out[i * 2 + 1] = p.y();
        }
        return out;
    }

    static <T> T safeCall(final Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value != null ? value : fallback;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }

    static float[] safeFloatArray(final Supplier<FloatSequence> supplier) {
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

    static int[] safeIntArray(final Supplier<IntSequence> supplier) {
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
