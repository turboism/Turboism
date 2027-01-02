package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain.*;

import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.pose.McpPoseHierarchyVisuals;
import dev.turboism.plugin.mcp.geometry.pose.McpSoftwarePoseEvaluator;
import dev.turboism.plugin.mcp.geometry.quality.McpBoundsUtils;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizerPicker;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterPickTypes;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/** Internal handler for {@link McpVisualInspectDomain#PICK}. */
final class McpVisualInspectPickHandler {

    private final CubismFacade cubism;
    private final McpRenderDomain render;

    McpVisualInspectPickHandler(final CubismFacade cubism, final McpRenderDomain render) {
        this.cubism = cubism;
        this.render = render;
    }

    McpRegisteredTool.PrepareResult<PickRequest> preparePick(final Map<String, Object> arguments) {
        try {
            final Set<String> allowed = Set.of(
                    "points",
                    "rects",
                    "coordinateSpace",
                    "modelToPixelTransform",
                    "radiusPx",
                    "radiusModel",
                    "includeHidden",
                    "includeTransparent",
                    "maxHitsPerPoint",
                    "maxHitsPerRect",
                    "targetIds",
                    "parameters",
                    "expectedState");
            final boolean hasPoints = arguments.containsKey("points") && arguments.get("points") != null;
            final boolean hasRects = arguments.containsKey("rects") && arguments.get("rects") != null;
            if ((!hasPoints && !hasRects) || !allowed.containsAll(arguments.keySet())) {
                throw new IllegalArgumentException(
                        "pick requires at least one of points or rects and optional coordinateSpace, "
                                + "modelToPixelTransform, radiusPx, radiusModel, includeHidden, includeTransparent, "
                                + "maxHitsPerPoint, maxHitsPerRect, targetIds, parameters, expectedState");
            }
            final List<McpRasterPickTypes.PickQueryPoint> points =
                    hasPoints ? McpVisualInspectSupport.parsePickPoints(arguments.get("points")) : List.of();
            final List<McpRasterPickTypes.PickQueryRect> rects =
                    hasRects ? parsePickRects(arguments.get("rects")) : List.of();
            final boolean hasTransform =
                    arguments.containsKey("modelToPixelTransform") && arguments.get("modelToPixelTransform") != null;
            final McpMeshRasterizer.ViewTransform transform = hasTransform
                    ? McpVisualInspectSupport.parseTransform(arguments.get("modelToPixelTransform"))
                    : null;
            final String coordinateSpace;
            if (arguments.containsKey("coordinateSpace") && arguments.get("coordinateSpace") != null) {
                coordinateSpace = McpDomainSupport.text(arguments.get("coordinateSpace"), 16);
                if (!SPACE_PIXEL.equals(coordinateSpace) && !SPACE_MODEL.equals(coordinateSpace)) {
                    throw new IllegalArgumentException("coordinateSpace must be 'pixel' or 'model'");
                }
            } else {
                coordinateSpace = hasTransform ? SPACE_PIXEL : SPACE_MODEL;
            }
            if (SPACE_PIXEL.equals(coordinateSpace) && transform == null) {
                throw new IllegalArgumentException("modelToPixelTransform is required when coordinateSpace is 'pixel'");
            }
            final boolean hasRadiusPx = arguments.containsKey("radiusPx") && arguments.get("radiusPx") != null;
            final boolean hasRadiusModel = arguments.containsKey("radiusModel") && arguments.get("radiusModel") != null;
            if (hasRadiusPx && hasRadiusModel) {
                throw new IllegalArgumentException("Specify either radiusPx or radiusModel, not both");
            }
            final Double radiusPx;
            final double radiusModel;
            if (hasRadiusPx) {
                final double rPx = McpDomainSupport.number(arguments.get("radiusPx"));
                if (rPx < 0.0 || rPx > McpVisualInspectSchemas.MAX_PICK_RADIUS_PX) {
                    throw new IllegalArgumentException(
                            "radiusPx must be between 0 and " + McpVisualInspectSchemas.MAX_PICK_RADIUS_PX);
                }
                if (transform == null) {
                    throw new IllegalArgumentException("radiusPx requires modelToPixelTransform");
                }
                radiusPx = rPx;
                radiusModel = rPx / transform.scale();
            } else if (hasRadiusModel) {
                final double rModel = McpDomainSupport.number(arguments.get("radiusModel"));
                if (rModel < 0.0) {
                    throw new IllegalArgumentException("radiusModel must be non-negative");
                }
                radiusModel = rModel;
                radiusPx = transform != null ? rModel * transform.scale() : null;
            } else {
                radiusModel = 0.0;
                radiusPx = transform != null ? 0.0 : null;
            }
            final boolean includeHidden = McpToolArgParsers.optionalBoolean(arguments, "includeHidden", false);
            final boolean includeTransparent =
                    McpToolArgParsers.optionalBoolean(arguments, "includeTransparent", false);
            final int maxHitsPerPoint = McpToolArgParsers.optionalInt(
                    arguments,
                    "maxHitsPerPoint",
                    DEFAULT_MAX_HITS_PER_POINT,
                    1,
                    McpVisualInspectSchemas.MAX_HITS_PER_POINT);
            final int maxHitsPerRect = McpToolArgParsers.optionalInt(
                    arguments,
                    "maxHitsPerRect",
                    DEFAULT_MAX_HITS_PER_RECT,
                    1,
                    McpVisualInspectSchemas.MAX_HITS_PER_RECT);
            final List<String> targetIds = McpVisualInspectSupport.optionalIdList(
                    arguments, "targetIds", McpVisualInspectSchemas.MAX_TARGET_ART_MESHES);
            final Map<String, Float> poseParameters = parsePoseParameters(arguments.get("parameters"));
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new PickRequest(
                    points,
                    rects,
                    coordinateSpace,
                    SPACE_PIXEL.equals(coordinateSpace) ? transform : null,
                    radiusModel,
                    radiusPx,
                    includeHidden,
                    includeTransparent,
                    maxHitsPerPoint,
                    maxHitsPerRect,
                    targetIds,
                    poseParameters,
                    expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(McpVisualInspectSupport.failure(failure));
        }
    }

    PickSnapshot snapshotPick(final PickRequest request) {
        try {
            if (request.parameters() != null) {
                if (cubism == null) {
                    throw new IllegalStateException("CubismFacade is unavailable for detached pose picking");
                }
                Set<String> targetArtMeshIds = null;
                List<Drawable> allDrawables = null;
                Map<String, McpVisualInspectSupport.EffectivePartState> partStates = null;
                if (request.targetIds() != null && !request.targetIds().isEmpty()) {
                    final McpRenderGeometry.RenderContext before = render.context();
                    McpVisualInspectSupport.verifyExpectedStateValue(request.expectedState(), before.state());
                    final CubismModel model = before.model();
                    final Map<String, ModelObjectReference> aliasMap = McpVisualInspectSupport.resolveAliasMap(model);
                    allDrawables = model.drawables().all();
                    targetArtMeshIds = McpVisualInspectSupport.resolvePickTargetArtMeshes(
                            model, aliasMap, request.targetIds(), allDrawables);
                    if (targetArtMeshIds != null && !targetArtMeshIds.isEmpty()) {
                        partStates = McpVisualInspectSupport.computePartHierarchy(model);
                    }
                }
                final boolean filterTargets = targetArtMeshIds != null && !targetArtMeshIds.isEmpty();
                final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot =
                        McpSoftwarePoseEvaluator.captureSnapshot(
                                cubism,
                                render,
                                request.expectedState(),
                                null,
                                request.includeHidden(),
                                filterTargets ? targetArtMeshIds : null);
                int skippedEvaluatedMeshCount = 0;
                if (filterTargets && allDrawables != null) {
                    final Set<String> capturedDrawableIds = poseSnapshot.drawableIds();
                    for (Drawable drawable : allDrawables) {
                        final String id = drawable.id().value();
                        if (capturedDrawableIds.contains(id)) {
                            continue;
                        }
                        if (request.includeHidden()) {
                            skippedEvaluatedMeshCount++;
                            continue;
                        }
                        final String parentPartId = McpVisualInspectSupport.safeCall(
                                        drawable::parentPartId, Optional.<PartId>empty())
                                .map(PartId::value)
                                .orElse(null);
                        final McpVisualInspectSupport.EffectivePartState partState =
                                (parentPartId != null && partStates != null) ? partStates.get(parentPartId) : null;
                        final boolean drawableVisible = McpVisualInspectSupport.safeCall(
                                drawable::visibleInHierarchy,
                                McpVisualInspectSupport.safeCall(drawable::visible, true));
                        final boolean effectiveVisible =
                                drawableVisible && (partState == null || partState.visibleInHierarchy());
                        final float drawableOpacity = Math.max(
                                0.0F, Math.min(1.0F, McpVisualInspectSupport.safeCall(drawable::getOpacity, 1.0F)));
                        final float effectiveOpacity =
                                drawableOpacity * (partState == null ? 1.0F : partState.opacity());
                        if (effectiveVisible && effectiveOpacity > 0.0F) {
                            skippedEvaluatedMeshCount++;
                        }
                    }
                }
                return new PickSnapshot(
                        request,
                        poseSnapshot.state(),
                        List.of(),
                        Map.of(),
                        targetArtMeshIds,
                        skippedEvaluatedMeshCount,
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        poseSnapshot,
                        null);
            }

            final McpRenderGeometry.RenderContext before = render.context();
            McpVisualInspectSupport.verifyExpectedStateValue(request.expectedState(), before.state());

            final CubismModel model = before.model();
            final Map<String, ModelObjectReference> aliasMap = McpVisualInspectSupport.resolveAliasMap(model);
            final Map<String, McpVisualInspectSupport.EffectivePartState> partStates =
                    McpVisualInspectSupport.computePartHierarchy(model);
            final List<Drawable> allDrawables = model.drawables().all();
            final Set<String> targetArtMeshIds = McpVisualInspectSupport.resolvePickTargetArtMeshes(
                    model, aliasMap, request.targetIds(), allDrawables);
            final boolean filterTargets = targetArtMeshIds != null && !targetArtMeshIds.isEmpty();
            final Set<String> referencedMaskIds;
            if (filterTargets) {
                referencedMaskIds = new LinkedHashSet<>();
                for (Drawable drawable : allDrawables) {
                    if (!targetArtMeshIds.contains(drawable.id().value())) {
                        continue;
                    }
                    referencedMaskIds.addAll(McpVisualInspectSupport.extractArtMeshIds(
                            McpVisualInspectSupport.safeCall(drawable::maskIds, List.<ArtMeshId>of())));
                    final String parentPartId = McpVisualInspectSupport.safeCall(
                                    drawable::parentPartId, Optional.<PartId>empty())
                            .map(PartId::value)
                            .orElse(null);
                    final McpVisualInspectSupport.EffectivePartState partState =
                            parentPartId != null ? partStates.get(parentPartId) : null;
                    if (partState != null) {
                        referencedMaskIds.addAll(partState.maskIds());
                    }
                }
            } else {
                referencedMaskIds =
                        McpVisualInspectSupport.collectReferencedMaskIds(partStates, allDrawables, List.of());
            }

            final List<McpRasterPickTypes.PickMesh> pickMeshes = new ArrayList<>();
            final Map<String, McpRasterPickTypes.PickMesh> extraMaskMeshes = new LinkedHashMap<>();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model, allDrawables);
            final List<McpRasterPickTypes.PickQueryPoint> queryPoints = request.points();
            final List<McpRasterPickTypes.PickQueryRect> queryRects = request.rects();
            final McpMeshRasterizer.ViewTransform transform = request.transform();
            final double radiusModel = request.radiusModel();
            final double[] queryModelX = new double[queryPoints.size()];
            final double[] queryModelY = new double[queryPoints.size()];
            for (int q = 0; q < queryPoints.size(); q++) {
                final McpRasterPickTypes.PickQueryPoint query = queryPoints.get(q);
                queryModelX[q] = transform != null ? transform.pixelToModelX(query.x()) : query.x();
                queryModelY[q] = transform != null ? transform.pixelToModelY(query.y()) : query.y();
            }
            final double[][] queryModelRects = new double[queryRects.size()][4];
            for (int r = 0; r < queryRects.size(); r++) {
                final McpRasterPickTypes.PickQueryRect rect = queryRects.get(r);
                if (transform != null) {
                    final double mx0 = transform.pixelToModelX(rect.minX());
                    final double mx1 = transform.pixelToModelX(rect.maxX());
                    final double my0 = transform.pixelToModelY(rect.minY());
                    final double my1 = transform.pixelToModelY(rect.maxY());
                    queryModelRects[r][0] = Math.min(mx0, mx1);
                    queryModelRects[r][1] = Math.min(my0, my1);
                    queryModelRects[r][2] = Math.max(mx0, mx1);
                    queryModelRects[r][3] = Math.max(my0, my1);
                } else {
                    queryModelRects[r][0] = rect.minX();
                    queryModelRects[r][1] = rect.minY();
                    queryModelRects[r][2] = rect.maxX();
                    queryModelRects[r][3] = rect.maxY();
                }
            }
            int evaluatedMeshCount = 0;
            for (int index = 0; index < allDrawables.size(); index++) {
                final Drawable drawable = allDrawables.get(index);
                final String id = drawable.id().value();
                final boolean isTarget = !filterTargets || targetArtMeshIds.contains(id);
                final boolean isReferencedMask = referencedMaskIds.contains(id);
                final String parentPartId = McpVisualInspectSupport.safeCall(
                                drawable::parentPartId, Optional.<PartId>empty())
                        .map(PartId::value)
                        .orElse(null);
                final McpVisualInspectSupport.EffectivePartState partState =
                        parentPartId != null ? partStates.get(parentPartId) : null;
                final boolean drawableVisible = McpVisualInspectSupport.safeCall(
                        drawable::visibleInHierarchy, McpVisualInspectSupport.safeCall(drawable::visible, true));
                final boolean effectiveVisible =
                        drawableVisible && (partState == null || partState.visibleInHierarchy());
                final float drawableOpacity =
                        Math.max(0.0F, Math.min(1.0F, McpVisualInspectSupport.safeCall(drawable::getOpacity, 1.0F)));
                final float effectiveOpacity = drawableOpacity * (partState == null ? 1.0F : partState.opacity());

                final boolean isHiddenOrZero = !effectiveVisible || effectiveOpacity <= 0.0F;
                if (!request.includeHidden() && isHiddenOrZero) {
                    if (isReferencedMask) {
                        final String parentDeformerId = McpVisualInspectSupport.safeCall(
                                        drawable::parentDeformerId, Optional.<DeformerId>empty())
                                .map(DeformerId::value)
                                .orElse(null);
                        final float[] positions = McpBoundsUtils.evaluatedPositions(drawable, parentDeformerId != null);
                        final double[] aabb = McpMeshRasterizer.computePositionAabb(positions);
                        if (intersectsAnyPickQuery(aabb, queryModelX, queryModelY, radiusModel, queryModelRects)) {
                            final float[] uvs = McpVisualInspectSupport.safeFloatSequence(drawable::vertexUvs);
                            final int[] indices = McpVisualInspectSupport.safeIntSequence(drawable::indices);
                            final TexturePixels pixels = textureBatch
                                    .pixelsOf(
                                            drawable,
                                            () -> McpVisualInspectSupport.safeCall(
                                                    drawable::texturePixels, Optional.empty()))
                                    .orElse(null);
                            extraMaskMeshes.put(
                                    id,
                                    new McpRasterPickTypes.PickMesh(
                                            id,
                                            McpVisualInspectSupport.safeCall(drawable::name, id),
                                            parentDeformerId,
                                            parentPartId,
                                            McpVisualInspectSupport.safeCall(drawable::drawOrder, 0),
                                            index,
                                            1.0F,
                                            true,
                                            positions,
                                            uvs,
                                            indices,
                                            pixels,
                                            List.of(),
                                            false,
                                            aabb));
                        }
                    }
                    continue;
                }
                evaluatedMeshCount++;
                if (filterTargets && !isTarget && !isReferencedMask) {
                    continue;
                }
                final String parentDeformerId = McpVisualInspectSupport.safeCall(
                                drawable::parentDeformerId, Optional.<DeformerId>empty())
                        .map(DeformerId::value)
                        .orElse(null);
                final float[] positions = McpBoundsUtils.evaluatedPositions(drawable, parentDeformerId != null);
                final double[] aabb = McpMeshRasterizer.computePositionAabb(positions);
                if (!intersectsAnyPickQuery(aabb, queryModelX, queryModelY, radiusModel, queryModelRects)) {
                    continue;
                }
                final float[] uvs = McpVisualInspectSupport.safeFloatSequence(drawable::vertexUvs);
                final int[] indices = McpVisualInspectSupport.safeIntSequence(drawable::indices);
                final TexturePixels pixels = textureBatch
                        .pixelsOf(
                                drawable,
                                () -> McpVisualInspectSupport.safeCall(drawable::texturePixels, Optional.empty()))
                        .orElse(null);
                if (!isTarget) {
                    extraMaskMeshes.put(
                            id,
                            new McpRasterPickTypes.PickMesh(
                                    id,
                                    McpVisualInspectSupport.safeCall(drawable::name, id),
                                    parentDeformerId,
                                    parentPartId,
                                    McpVisualInspectSupport.safeCall(drawable::drawOrder, 0),
                                    index,
                                    effectiveOpacity,
                                    effectiveVisible,
                                    positions,
                                    uvs,
                                    indices,
                                    pixels,
                                    List.of(),
                                    false,
                                    aabb));
                    continue;
                }
                final List<String> ownMasks = McpVisualInspectSupport.extractArtMeshIds(
                        McpVisualInspectSupport.safeCall(drawable::maskIds, List.<ArtMeshId>of()));
                final boolean ownInvert = McpVisualInspectSupport.safeCall(drawable::invertedMask, false);
                final List<String> effectiveMasks = McpVisualInspectSupport.mergeMaskIds(ownMasks, partState);
                final boolean effectiveInvert =
                        ownMasks.isEmpty() ? (partState != null && partState.invertClippingMask()) : ownInvert;
                pickMeshes.add(new McpRasterPickTypes.PickMesh(
                        id,
                        McpVisualInspectSupport.safeCall(drawable::name, id),
                        parentDeformerId,
                        parentPartId,
                        McpVisualInspectSupport.safeCall(drawable::drawOrder, 0),
                        index,
                        effectiveOpacity,
                        effectiveVisible,
                        positions,
                        uvs,
                        indices,
                        pixels,
                        effectiveMasks,
                        effectiveInvert,
                        aabb));
            }

            final Map<String, McpRasterPickTypes.ChainNode> deformerNodes = new HashMap<>();
            final Map<String, String> deformerParents = new HashMap<>();
            for (Deformer deformer :
                    McpVisualInspectSupport.safeCall(() -> model.deformers().all(), List.<Deformer>of())) {
                final String id = deformer.id().value();
                final String kind = deformer instanceof WarpDeformer
                        ? "warp_deformer"
                        : deformer instanceof RotationDeformer ? "rotation_deformer" : "deformer";
                deformerNodes.put(
                        id,
                        new McpRasterPickTypes.ChainNode(
                                id, McpVisualInspectSupport.safeCall(deformer::name, id), kind));
                McpVisualInspectSupport.safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                        .ifPresent(parent -> deformerParents.put(id, parent.value()));
            }

            final Map<String, McpRasterPickTypes.ChainNode> partNodes = new HashMap<>();
            final Map<String, String> partParents = new HashMap<>();
            for (Part part :
                    McpVisualInspectSupport.safeCall(() -> model.parts().all(), List.<Part>of())) {
                final String id = part.id().value();
                partNodes.put(
                        id,
                        new McpRasterPickTypes.ChainNode(id, McpVisualInspectSupport.safeCall(part::name, id), null));
                McpVisualInspectSupport.safeCall(part::parentId, Optional.<PartId>empty())
                        .ifPresent(parent -> partParents.put(id, parent.value()));
            }

            final McpRenderGeometry.RenderContext after = render.context();
            if (!before.state().equals(after.state())) {
                throw new McpDomainSupport.Stale("Document, history, or pose changed during hit pick");
            }
            return new PickSnapshot(
                    request,
                    after.state(),
                    List.copyOf(pickMeshes),
                    Map.copyOf(extraMaskMeshes),
                    targetArtMeshIds,
                    evaluatedMeshCount,
                    Map.copyOf(deformerNodes),
                    Map.copyOf(deformerParents),
                    Map.copyOf(partNodes),
                    Map.copyOf(partParents),
                    null,
                    null);
        } catch (RuntimeException failure) {
            return PickSnapshot.failed(McpVisualInspectSupport.failure(failure));
        }
    }

    static boolean intersectsAnyPickQuery(
            final double[] aabb,
            final double[] queryModelX,
            final double[] queryModelY,
            final double radiusModel,
            final double[][] queryModelRects) {
        if (intersectsAnyPickPoint(aabb, queryModelX, queryModelY, radiusModel)) {
            return true;
        }
        if (aabb == null) {
            return false;
        }
        for (double[] rect : queryModelRects) {
            if (!(aabb[2] < rect[0] || aabb[0] > rect[2] || aabb[3] < rect[1] || aabb[1] > rect[3])) {
                return true;
            }
        }
        return false;
    }

    static boolean intersectsAnyPickPoint(
            final double[] aabb, final double[] queryModelX, final double[] queryModelY, final double radiusModel) {
        if (aabb == null) {
            return false;
        }
        final double minX = aabb[0] - radiusModel;
        final double minY = aabb[1] - radiusModel;
        final double maxX = aabb[2] + radiusModel;
        final double maxY = aabb[3] + radiusModel;
        for (int i = 0; i < queryModelX.length; i++) {
            final double mx = queryModelX[i];
            final double my = queryModelY[i];
            if (!(mx < minX || mx > maxX || my < minY || my > maxY)) {
                return true;
            }
        }
        return false;
    }

    Map<String, Object> computePick(final PickSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final PickRequest request = snapshot.request();
            final Map<String, Object> effectiveState;
            final List<McpRasterPickTypes.PickMesh> pickMeshes;
            final Map<String, McpRasterPickTypes.PickMesh> extraMaskMeshes;
            final Set<String> targetArtMeshIds;
            final int evaluatedMeshCount;
            final Map<String, McpRasterPickTypes.ChainNode> deformerNodes;
            final Map<String, String> deformerParents;
            final Map<String, McpRasterPickTypes.ChainNode> partNodes;
            final Map<String, String> partParents;

            if (snapshot.poseSnapshot() != null) {
                final McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot = snapshot.poseSnapshot();
                final Map<String, Float> resolvedPoseValues = new LinkedHashMap<>();
                for (McpSoftwarePoseEvaluator.ParameterSpec spec :
                        poseSnapshot.parametersById().values()) {
                    resolvedPoseValues.put(spec.id(), spec.baselineValue());
                }
                for (Map.Entry<String, Float> entry : request.parameters().entrySet()) {
                    final String paramId = entry.getKey();
                    final McpSoftwarePoseEvaluator.ParameterSpec spec =
                            poseSnapshot.parametersById().get(paramId);
                    if (spec == null) {
                        throw new NoSuchElementException("Unknown parameter: " + paramId);
                    }
                    final float value = entry.getValue();
                    if (value < spec.minimum() || value > spec.maximum()) {
                        throw new IllegalArgumentException("Parameter "
                                + paramId
                                + " value "
                                + value
                                + " outside ["
                                + spec.minimum()
                                + ", "
                                + spec.maximum()
                                + "]");
                    }
                    resolvedPoseValues.put(paramId, value);
                }
                targetArtMeshIds = snapshot.targetArtMeshIds() != null
                        ? snapshot.targetArtMeshIds()
                        : McpPoseHierarchyVisuals.resolvePickTargetArtMeshIds(poseSnapshot, request.targetIds());
                final McpSoftwarePoseEvaluator.CompiledPoseSnapshot compiled =
                        McpSoftwarePoseEvaluator.compile(poseSnapshot, targetArtMeshIds);
                final McpSoftwarePoseEvaluator.EvaluatedScene scene =
                        McpSoftwarePoseEvaluator.evaluateScene(compiled, resolvedPoseValues);
                final Map<String, String> partIdByDrawable = poseSnapshot.partIdByDrawableId();
                final Set<String> referencedMaskIds = poseSnapshot.referencedMaskIds();
                final List<McpRasterPickTypes.PickMesh> evaluatedPickMeshes =
                        new ArrayList<>(scene.meshes().size());
                final Map<String, McpRasterPickTypes.PickMesh> evaluatedExtraMasks = new LinkedHashMap<>();
                int meshCount = 0;
                for (McpMeshRasterizer.RenderMesh mesh : scene.meshes()) {
                    final boolean isHiddenOrZero = !mesh.visibleInHierarchy() || mesh.opacity() <= 0.0F;
                    final double[] aabb = McpMeshRasterizer.computePositionAabb(mesh.positions());
                    if (!request.includeHidden() && isHiddenOrZero) {
                        if (referencedMaskIds.contains(mesh.id())) {
                            evaluatedExtraMasks.put(
                                    mesh.id(),
                                    new McpRasterPickTypes.PickMesh(
                                            mesh.id(),
                                            mesh.name(),
                                            mesh.parentDeformerId(),
                                            partIdByDrawable.get(mesh.id()),
                                            mesh.drawOrder(),
                                            mesh.stableOrder(),
                                            1.0F,
                                            true,
                                            mesh.positions(),
                                            mesh.uvs(),
                                            mesh.indices(),
                                            mesh.pixels(),
                                            List.of(),
                                            false,
                                            aabb));
                        }
                        continue;
                    }
                    meshCount++;
                    evaluatedPickMeshes.add(new McpRasterPickTypes.PickMesh(
                            mesh.id(),
                            mesh.name(),
                            mesh.parentDeformerId(),
                            partIdByDrawable.get(mesh.id()),
                            mesh.drawOrder(),
                            mesh.stableOrder(),
                            mesh.opacity(),
                            mesh.visibleInHierarchy(),
                            mesh.positions(),
                            mesh.uvs(),
                            mesh.indices(),
                            mesh.pixels(),
                            mesh.maskIds(),
                            mesh.invertedMask(),
                            aabb));
                }
                effectiveState = poseSnapshot.stateForPose(resolvedPoseValues);
                pickMeshes = List.copyOf(evaluatedPickMeshes);
                extraMaskMeshes = Map.copyOf(evaluatedExtraMasks);
                evaluatedMeshCount = snapshot.evaluatedMeshCount() + meshCount;
                deformerNodes = McpPoseHierarchyVisuals.deformerChainNodes(poseSnapshot);
                deformerParents = McpPoseHierarchyVisuals.deformerParentIds(poseSnapshot);
                partNodes = McpPoseHierarchyVisuals.partChainNodes(poseSnapshot);
                partParents = McpPoseHierarchyVisuals.partParentIds(poseSnapshot);
            } else {
                effectiveState = snapshot.state();
                pickMeshes = snapshot.meshes();
                extraMaskMeshes = snapshot.extraMaskMeshes();
                targetArtMeshIds = snapshot.targetArtMeshIds();
                evaluatedMeshCount = snapshot.evaluatedMeshCount();
                deformerNodes = snapshot.deformerNodes();
                deformerParents = snapshot.deformerParents();
                partNodes = snapshot.partNodes();
                partParents = snapshot.partParents();
            }

            final List<McpRasterPickTypes.PickPointResult> results =
                    request.points().isEmpty()
                            ? List.of()
                            : McpMeshRasterizer.pickPoints(
                                    pickMeshes,
                                    extraMaskMeshes,
                                    targetArtMeshIds,
                                    deformerNodes,
                                    deformerParents,
                                    partNodes,
                                    partParents,
                                    request.points(),
                                    request.transform(),
                                    request.radiusModel(),
                                    request.includeTransparent(),
                                    request.maxHitsPerPoint());

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", effectiveState);
            output.put("coordinateSpace", request.coordinateSpace());
            output.put("radiusModel", request.radiusModel());
            output.put("radiusPx", request.radiusPx());
            output.put("includeHidden", request.includeHidden());
            output.put("includeTransparent", request.includeTransparent());
            output.put("evaluatedMeshCount", evaluatedMeshCount);
            output.put(
                    "results",
                    results.stream()
                            .map(McpRasterPickTypes.PickPointResult::toMap)
                            .toList());
            if (!request.rects().isEmpty()) {
                final List<McpRasterPickTypes.PickRectResult> rectResults = McpMeshRasterizerPicker.pickRects(
                        pickMeshes,
                        extraMaskMeshes,
                        targetArtMeshIds,
                        deformerNodes,
                        deformerParents,
                        partNodes,
                        partParents,
                        request.rects(),
                        request.transform(),
                        request.includeTransparent(),
                        request.maxHitsPerRect());
                output.put(
                        "rectResults",
                        rectResults.stream()
                                .map(McpRasterPickTypes.PickRectResult::toMap)
                                .toList());
            }
            return McpVisualInspectSupport.envelope(output, null);
        } catch (RuntimeException failure) {
            return McpVisualInspectSupport.failure(failure);
        }
    }

    record PickRequest(
            List<McpRasterPickTypes.PickQueryPoint> points,
            List<McpRasterPickTypes.PickQueryRect> rects,
            String coordinateSpace,
            McpMeshRasterizer.ViewTransform transform,
            double radiusModel,
            Double radiusPx,
            boolean includeHidden,
            boolean includeTransparent,
            int maxHitsPerPoint,
            int maxHitsPerRect,
            List<String> targetIds,
            Map<String, Float> parameters,
            Object expectedState) {}

    record PickSnapshot(
            PickRequest request,
            Map<String, Object> state,
            List<McpRasterPickTypes.PickMesh> meshes,
            Map<String, McpRasterPickTypes.PickMesh> extraMaskMeshes,
            Set<String> targetArtMeshIds,
            int evaluatedMeshCount,
            Map<String, McpRasterPickTypes.ChainNode> deformerNodes,
            Map<String, String> deformerParents,
            Map<String, McpRasterPickTypes.ChainNode> partNodes,
            Map<String, String> partParents,
            McpSoftwarePoseEvaluator.ModelPoseSnapshot poseSnapshot,
            Map<String, Object> error) {
        static PickSnapshot failed(final Map<String, Object> error) {
            return new PickSnapshot(
                    null, null, List.of(), Map.of(), null, 0, Map.of(), Map.of(), Map.of(), Map.of(), null, error);
        }
    }

    static McpMeshRasterizer.ModelRoi parseRoi(final Object raw) {
        return McpVisualInspectSupport.parseRoi(raw);
    }

    static McpRasterInspectTypes.InspectOverlays parseOverlays(final Object raw) {
        return McpVisualInspectSupport.parseOverlays(raw);
    }

    private static List<McpRasterPickTypes.PickQueryRect> parsePickRects(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("rects must be a non-empty array of {minX, minY, maxX, maxY} objects");
        }
        if (list.size() > McpVisualInspectSchemas.MAX_PICK_RECTS) {
            throw new McpDomainSupport.Budget(
                    "rects exceeds maximum count of " + McpVisualInspectSchemas.MAX_PICK_RECTS);
        }
        final List<McpRasterPickTypes.PickQueryRect> rects = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map =
                    McpDomainSupport.requireObject(item, "rect", Set.of("minX", "minY", "maxX", "maxY"));
            if (!map.keySet().equals(Set.of("minX", "minY", "maxX", "maxY"))) {
                throw new IllegalArgumentException("each rect requires minX, minY, maxX, and maxY");
            }
            final double minX = McpDomainSupport.number(map.get("minX"));
            final double minY = McpDomainSupport.number(map.get("minY"));
            final double maxX = McpDomainSupport.number(map.get("maxX"));
            final double maxY = McpDomainSupport.number(map.get("maxY"));
            if (maxX <= minX || maxY <= minY) {
                throw new IllegalArgumentException("each rect must satisfy maxX > minX and maxY > minY");
            }
            rects.add(new McpRasterPickTypes.PickQueryRect(minX, minY, maxX, maxY));
        }
        return List.copyOf(rects);
    }

    private static Map<String, Float> parsePoseParameters(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("parameters must be an object mapping parameter IDs to finite numbers");
        }
        if (map.size() > McpVisualInspectSchemas.MAX_POSE_PARAMETERS) {
            throw new McpDomainSupport.Budget(
                    "parameters exceeds maximum count of " + McpVisualInspectSchemas.MAX_POSE_PARAMETERS);
        }
        final Map<String, Float> parsed = new LinkedHashMap<>(map.size());
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            final String id = McpDomainSupport.text(entry.getKey(), MAX_ID_LENGTH);
            final double value = McpDomainSupport.number(entry.getValue());
            final float floatVal = (float) value;
            if (!Float.isFinite(floatVal)) {
                throw new IllegalArgumentException("parameter '" + id + "' must be a finite number");
            }
            parsed.put(id, floatVal);
        }
        return Map.copyOf(parsed);
    }
}
