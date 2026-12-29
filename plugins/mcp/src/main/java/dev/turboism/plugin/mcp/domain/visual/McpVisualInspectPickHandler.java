package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain.*;

import dev.turboism.plugin.mcp.geometry.McpBoundsUtils;
import dev.turboism.plugin.mcp.geometry.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.McpRasterInspectTypes;
import dev.turboism.plugin.mcp.geometry.McpRasterPickTypes;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Internal handler for {@link McpVisualInspectDomain#INSPECT} and {@link McpVisualInspectDomain#PICK}. */
/** Internal handler for {@link McpVisualInspectDomain#PICK}. */
final class McpVisualInspectPickHandler {

    private final McpRenderDomain render;

    McpVisualInspectPickHandler(final McpRenderDomain render) {
        this.render = render;
    }

    McpRegisteredTool.PrepareResult<PickRequest> preparePick(final Map<String, Object> arguments) {
        try {
            final Set<String> allowed = Set.of(
                    "points",
                    "coordinateSpace",
                    "modelToPixelTransform",
                    "radiusPx",
                    "radiusModel",
                    "includeHidden",
                    "includeTransparent",
                    "maxHitsPerPoint",
                    "targetIds",
                    "expectedState");
            if (!arguments.containsKey("points") || !allowed.containsAll(arguments.keySet())) {
                throw new IllegalArgumentException(
                        "pick requires points and optional coordinateSpace, modelToPixelTransform, radiusPx, "
                                + "radiusModel, includeHidden, includeTransparent, maxHitsPerPoint, targetIds, "
                                + "expectedState");
            }
            final List<McpRasterPickTypes.PickQueryPoint> points =
                    McpVisualInspectSupport.parsePickPoints(arguments.get("points"));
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
            final List<String> targetIds = McpVisualInspectSupport.optionalIdList(
                    arguments, "targetIds", McpVisualInspectSchemas.MAX_TARGET_ART_MESHES);
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new PickRequest(
                    points,
                    coordinateSpace,
                    SPACE_PIXEL.equals(coordinateSpace) ? transform : null,
                    radiusModel,
                    radiusPx,
                    includeHidden,
                    includeTransparent,
                    maxHitsPerPoint,
                    targetIds,
                    expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(McpVisualInspectSupport.failure(failure));
        }
    }

    PickSnapshot snapshotPick(final PickRequest request) {
        try {
            final McpRenderGeometry.RenderContext before = render.context();
            McpVisualInspectSupport.verifyExpectedStateValue(request.expectedState(), before.state());

            final CubismModel model = before.model();
            final Map<String, ModelObjectReference> aliasMap = McpVisualInspectSupport.resolveAliasMap(model);
            final Map<String, McpVisualInspectSupport.EffectivePartState> partStates =
                    McpVisualInspectSupport.computePartHierarchy(model);
            final List<Drawable> allDrawables = model.drawables().all();
            final Set<String> referencedMaskIds =
                    McpVisualInspectSupport.collectReferencedMaskIds(partStates, allDrawables, List.of());
            final Set<String> targetArtMeshIds = McpVisualInspectSupport.resolvePickTargetArtMeshes(
                    model, aliasMap, request.targetIds(), allDrawables);

            final List<McpRasterPickTypes.PickMesh> pickMeshes = new ArrayList<>();
            final Map<String, McpRasterPickTypes.PickMesh> extraMaskMeshes = new LinkedHashMap<>();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
            final List<McpRasterPickTypes.PickQueryPoint> queryPoints = request.points();
            final McpMeshRasterizer.ViewTransform transform = request.transform();
            final double radiusModel = request.radiusModel();
            final double[] queryModelX = new double[queryPoints.size()];
            final double[] queryModelY = new double[queryPoints.size()];
            for (int q = 0; q < queryPoints.size(); q++) {
                final McpRasterPickTypes.PickQueryPoint query = queryPoints.get(q);
                queryModelX[q] = transform != null ? transform.pixelToModelX(query.x()) : query.x();
                queryModelY[q] = transform != null ? transform.pixelToModelY(query.y()) : query.y();
            }
            int evaluatedMeshCount = 0;
            for (int index = 0; index < allDrawables.size(); index++) {
                final Drawable drawable = allDrawables.get(index);
                final String id = drawable.id().value();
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
                    if (referencedMaskIds.contains(id)) {
                        final String parentDeformerId = McpVisualInspectSupport.safeCall(
                                        drawable::parentDeformerId, Optional.<DeformerId>empty())
                                .map(DeformerId::value)
                                .orElse(null);
                        final float[] positions = McpBoundsUtils.evaluatedPositions(drawable, parentDeformerId != null);
                        final double[] aabb = McpMeshRasterizer.computePositionAabb(positions);
                        if (intersectsAnyPickPoint(aabb, queryModelX, queryModelY, radiusModel)) {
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
                final String parentDeformerId = McpVisualInspectSupport.safeCall(
                                drawable::parentDeformerId, Optional.<DeformerId>empty())
                        .map(DeformerId::value)
                        .orElse(null);
                final float[] positions = McpBoundsUtils.evaluatedPositions(drawable, parentDeformerId != null);
                final double[] aabb = McpMeshRasterizer.computePositionAabb(positions);
                if (!intersectsAnyPickPoint(aabb, queryModelX, queryModelY, radiusModel)) {
                    continue;
                }
                final List<String> ownMasks = McpVisualInspectSupport.extractArtMeshIds(
                        McpVisualInspectSupport.safeCall(drawable::maskIds, List.<ArtMeshId>of()));
                final boolean ownInvert = McpVisualInspectSupport.safeCall(drawable::invertedMask, false);
                final List<String> effectiveMasks = McpVisualInspectSupport.mergeMaskIds(ownMasks, partState);
                final boolean effectiveInvert =
                        ownMasks.isEmpty() ? (partState != null && partState.invertClippingMask()) : ownInvert;
                final float[] uvs = McpVisualInspectSupport.safeFloatSequence(drawable::vertexUvs);
                final int[] indices = McpVisualInspectSupport.safeIntSequence(drawable::indices);
                final TexturePixels pixels = textureBatch
                        .pixelsOf(
                                drawable,
                                () -> McpVisualInspectSupport.safeCall(drawable::texturePixels, Optional.empty()))
                        .orElse(null);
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
                    null);
        } catch (RuntimeException failure) {
            return PickSnapshot.failed(McpVisualInspectSupport.failure(failure));
        }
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
            final List<McpRasterPickTypes.PickPointResult> results = McpMeshRasterizer.pickPoints(
                    snapshot.meshes(),
                    snapshot.extraMaskMeshes(),
                    snapshot.targetArtMeshIds(),
                    snapshot.deformerNodes(),
                    snapshot.deformerParents(),
                    snapshot.partNodes(),
                    snapshot.partParents(),
                    request.points(),
                    request.transform(),
                    request.radiusModel(),
                    request.includeTransparent(),
                    request.maxHitsPerPoint());

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", snapshot.state());
            output.put("coordinateSpace", request.coordinateSpace());
            output.put("radiusModel", request.radiusModel());
            output.put("radiusPx", request.radiusPx());
            output.put("includeHidden", request.includeHidden());
            output.put("includeTransparent", request.includeTransparent());
            output.put("evaluatedMeshCount", snapshot.evaluatedMeshCount());
            output.put(
                    "results",
                    results.stream()
                            .map(McpRasterPickTypes.PickPointResult::toMap)
                            .toList());
            return McpVisualInspectSupport.envelope(output, null);
        } catch (RuntimeException failure) {
            return McpVisualInspectSupport.failure(failure);
        }
    }

    record PickRequest(
            List<McpRasterPickTypes.PickQueryPoint> points,
            String coordinateSpace,
            McpMeshRasterizer.ViewTransform transform,
            double radiusModel,
            Double radiusPx,
            boolean includeHidden,
            boolean includeTransparent,
            int maxHitsPerPoint,
            List<String> targetIds,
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
            Map<String, Object> error) {
        static PickSnapshot failed(final Map<String, Object> error) {
            return new PickSnapshot(
                    null, null, List.of(), Map.of(), null, 0, Map.of(), Map.of(), Map.of(), Map.of(), error);
        }
    }

    static McpMeshRasterizer.ModelRoi parseRoi(final Object raw) {
        return McpVisualInspectSupport.parseRoi(raw);
    }

    static McpRasterInspectTypes.InspectOverlays parseOverlays(final Object raw) {
        return McpVisualInspectSupport.parseOverlays(raw);
    }
}
