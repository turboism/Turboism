package dev.turboism.plugin.mcp.domain.visual;

import static dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain.*;

import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.quality.McpBoundsUtils;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.raster.McpPixelDiagnostics;
import dev.turboism.plugin.mcp.geometry.raster.McpRasterInspectTypes;
import dev.turboism.plugin.mcp.geometry.raster.McpWeightOverlayRenderer;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;

/** Internal handler for {@link McpVisualInspectDomain#INSPECT} and {@link McpVisualInspectDomain#PICK}. */
final class McpVisualInspectFullHandler {

    private final McpRenderDomain render;
    private final McpCaptureStore captureStore;

    McpVisualInspectFullHandler(final McpRenderDomain render, final McpCaptureStore captureStore) {
        this.render = render;
        this.captureStore = captureStore;
    }

    McpRegisteredTool.PrepareResult<InspectRequest> prepareInspect(final Map<String, Object> arguments) {
        try {
            final Set<String> allowed = Set.of(
                    "roi",
                    "paddingModel",
                    "maxDimension",
                    "width",
                    "height",
                    "padding",
                    "artMeshIds",
                    "deformerIds",
                    "partIds",
                    "includeHidden",
                    "includeChildDeformers",
                    "includeChildParts",
                    "overlays",
                    "pixelDiagnostics",
                    "retainCapture",
                    "expectedState");
            if (!allowed.containsAll(arguments.keySet())) {
                throw new IllegalArgumentException(
                        "inspect accepts optional roi, paddingModel, maxDimension, width, height, padding, "
                                + "artMeshIds, deformerIds, partIds, includeHidden, includeChildDeformers, "
                                + "includeChildParts, overlays, pixelDiagnostics, retainCapture, expectedState");
            }
            final McpMeshRasterizer.ModelRoi roi = arguments.containsKey("roi") && arguments.get("roi") != null
                    ? McpVisualInspectSupport.parseRoi(arguments.get("roi"))
                    : null;
            final double paddingModel = McpToolArgParsers.optionalNonNegativeDouble(arguments, "paddingModel", 0.0);
            final boolean hasWidth = arguments.containsKey("width") && arguments.get("width") != null;
            final boolean hasHeight = arguments.containsKey("height") && arguments.get("height") != null;
            if (hasWidth != hasHeight) {
                throw new IllegalArgumentException("width and height must be specified together");
            }
            final Integer width = hasWidth
                    ? McpVisualInspectSupport.optionalBoundedIntValue(
                            arguments.get("width"), "width", 1, 1, McpMeshRasterizer.MAX_DIMENSION)
                    : null;
            final Integer height = hasHeight
                    ? McpVisualInspectSupport.optionalBoundedIntValue(
                            arguments.get("height"), "height", 1, 1, McpMeshRasterizer.MAX_DIMENSION)
                    : null;
            if (width != null && (long) width * height > McpRenderDomain.MAX_PIXELS) {
                throw new McpDomainSupport.Budget("Render pixel budget exceeded");
            }
            final int maxDimension = McpToolArgParsers.optionalInt(
                    arguments, "maxDimension", DEFAULT_INSPECT_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final int defaultPadding = roi != null ? 0 : DEFAULT_INSPECT_PADDING;
            final int padding = McpToolArgParsers.optionalInt(
                    arguments, "padding", defaultPadding, 0, McpMeshRasterizer.MAX_PADDING);
            final List<String> artMeshIds = McpVisualInspectSupport.optionalIdList(
                    arguments, "artMeshIds", McpVisualInspectSchemas.MAX_TARGET_ART_MESHES);
            final List<String> deformerIds = McpVisualInspectSupport.optionalIdList(
                    arguments, "deformerIds", McpVisualInspectSchemas.MAX_TARGET_DEFORMERS);
            final List<String> partIds = McpVisualInspectSupport.optionalIdList(
                    arguments, "partIds", McpVisualInspectSchemas.MAX_TARGET_PARTS);
            final boolean includeHidden = McpToolArgParsers.optionalBoolean(arguments, "includeHidden", false);
            final boolean includeChildDeformers =
                    McpToolArgParsers.optionalBoolean(arguments, "includeChildDeformers", true);
            final boolean includeChildParts = McpToolArgParsers.optionalBoolean(arguments, "includeChildParts", true);
            final McpRasterInspectTypes.InspectOverlays overlays =
                    McpVisualInspectSupport.parseOverlays(arguments.get("overlays"));
            final McpPixelDiagnostics.Request pixelDiagnostics =
                    McpVisualInspectSupport.parsePixelDiagnostics(arguments.get("pixelDiagnostics"));
            final boolean retainCapture = McpToolArgParsers.optionalBoolean(arguments, "retainCapture", false);
            final String sessionId = McpRequestRegistry.currentSessionId();
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new InspectRequest(
                    roi,
                    paddingModel,
                    width,
                    height,
                    maxDimension,
                    padding,
                    artMeshIds,
                    deformerIds,
                    partIds,
                    includeHidden,
                    includeChildDeformers,
                    includeChildParts,
                    overlays,
                    pixelDiagnostics,
                    retainCapture,
                    sessionId,
                    expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(McpVisualInspectSupport.failure(failure));
        }
    }

    InspectSnapshot snapshotInspect(final InspectRequest request) {
        try {
            final McpRenderGeometry.RenderContext before = render.context();
            McpVisualInspectSupport.verifyExpectedStateValue(request.expectedState(), before.state());

            final CubismModel model = before.model();
            final Map<String, ModelObjectReference> aliasMap = McpVisualInspectSupport.resolveAliasMap(model);
            final Map<String, McpVisualInspectSupport.EffectivePartState> partStates =
                    McpVisualInspectSupport.computePartHierarchy(model);

            final Set<String> targetArtMeshSet = new LinkedHashSet<>();
            for (String meshId : request.artMeshIds()) {
                final String resolvedId =
                        McpVisualInspectSupport.resolveAliasId(aliasMap, meshId, ModelObjectKind.ART_MESH);
                final Drawable found = model.drawables().find(new ArtMeshId(resolvedId));
                targetArtMeshSet.add(found.id().value());
            }

            final Set<String> targetDeformerScope = new LinkedHashSet<>();
            for (String deformerId : request.deformerIds()) {
                final String resolvedId = McpVisualInspectSupport.resolveAliasDeformerId(aliasMap, deformerId);
                final Deformer found = model.deformers().find(new DeformerId(resolvedId));
                targetDeformerScope.addAll(McpVisualInspectSupport.collectDeformerSubtree(
                        model, found.id().value(), request.includeChildDeformers()));
            }

            final List<String> resolvedPartIds = request.partIds().stream()
                    .map(partId -> McpVisualInspectSupport.resolveAliasId(aliasMap, partId, ModelObjectKind.PART))
                    .toList();
            final Set<String> targetPartScope = resolvedPartIds.isEmpty()
                    ? Set.of()
                    : McpBoundsUtils.expandPartIds(model, resolvedPartIds, request.includeChildParts());

            final boolean hasTargets =
                    !targetArtMeshSet.isEmpty() || !targetDeformerScope.isEmpty() || !targetPartScope.isEmpty();
            final String framingMode = request.roi() != null ? "roi" : hasTargets ? "targets" : "full_model";

            final List<Drawable> allDrawables = model.drawables().all();
            final List<ArtPath> allArtPaths =
                    McpVisualInspectSupport.safeCall(() -> model.artPaths().all(), List.<ArtPath>of());
            final Set<String> referencedMaskIds =
                    McpVisualInspectSupport.collectReferencedMaskIds(partStates, allDrawables, allArtPaths);

            InspectRequest resolvedRequest = request;
            if (request.pixelDiagnostics() != null && request.pixelDiagnostics().withoutArtMeshId() != null) {
                final String rawWithoutId = request.pixelDiagnostics().withoutArtMeshId();
                final String resolvedWithoutId =
                        McpVisualInspectSupport.resolveAliasId(aliasMap, rawWithoutId, ModelObjectKind.ART_MESH);
                boolean foundWithout = false;
                for (Drawable drawable : allDrawables) {
                    if (resolvedWithoutId.equals(drawable.id().value())) {
                        foundWithout = true;
                        break;
                    }
                }
                if (!foundWithout) {
                    throw new McpPixelDiagnostics.MissingMesh("ArtMesh not found: " + rawWithoutId);
                }
                if (!resolvedWithoutId.equals(rawWithoutId)) {
                    resolvedRequest = request.withPixelDiagnostics(
                            request.pixelDiagnostics().withResolvedWithoutArtMeshId(resolvedWithoutId));
                }
            }

            final List<McpRasterInspectTypes.InspectMesh> inspectMeshes = new ArrayList<>();
            final Map<String, McpMeshRasterizer.RenderMesh> extraMaskMeshes = new LinkedHashMap<>();
            int matchedMeshCount = 0;
            int skippedHidden = 0;
            int skippedNoPixels = 0;
            final boolean needRest = request.overlays().strain();
            final boolean allowPixelLess = request.overlays().wireframe()
                    || request.overlays().strain()
                    || request.overlays().hasWeightOverlays();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model, allDrawables);
            for (int index = 0; index < allDrawables.size(); index++) {
                final Drawable drawable = allDrawables.get(index);
                matchedMeshCount++;
                final String id = drawable.id().value();
                final String parentDeformerId = McpVisualInspectSupport.safeCall(
                                drawable::parentDeformerId, Optional.<DeformerId>empty())
                        .map(DeformerId::value)
                        .orElse(null);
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
                final List<String> ownMasks = McpVisualInspectSupport.extractArtMeshIds(
                        McpVisualInspectSupport.safeCall(drawable::maskIds, List.<ArtMeshId>of()));
                final boolean ownInvert = McpVisualInspectSupport.safeCall(drawable::invertedMask, false);
                final List<String> effectiveMasks = McpVisualInspectSupport.mergeMaskIds(ownMasks, partState);
                final boolean effectiveInvert =
                        ownMasks.isEmpty() ? (partState != null && partState.invertClippingMask()) : ownInvert;

                if (!request.includeHidden() && (!effectiveVisible || effectiveOpacity <= 0.0F)) {
                    skippedHidden++;
                    if (referencedMaskIds.contains(id)) {
                        final Optional<TexturePixels> maskPixels = textureBatch.pixelsOf(drawable);
                        if (maskPixels.isPresent()) {
                            extraMaskMeshes.put(
                                    id,
                                    new McpMeshRasterizer.RenderMesh(
                                            id,
                                            McpVisualInspectSupport.safeCall(drawable::name, id),
                                            parentDeformerId,
                                            McpVisualInspectSupport.safeCall(drawable::drawOrder, 0),
                                            index,
                                            1.0F,
                                            true,
                                            McpBoundsUtils.evaluatedPositions(drawable, parentDeformerId != null),
                                            McpVisualInspectSupport.safeFloatSequence(drawable::vertexUvs),
                                            McpVisualInspectSupport.safeIntSequence(drawable::indices),
                                            maskPixels.get(),
                                            BlendMode.NORMAL,
                                            null,
                                            null,
                                            List.of(),
                                            false));
                        }
                    }
                    continue;
                }
                final Optional<TexturePixels> pixels = textureBatch.pixelsOf(drawable);
                if (pixels.isEmpty()) {
                    skippedNoPixels++;
                    if (!allowPixelLess) {
                        continue;
                    }
                }
                final boolean isTarget = targetArtMeshSet.contains(id)
                        || (parentDeformerId != null && targetDeformerScope.contains(parentDeformerId))
                        || (parentPartId != null && targetPartScope.contains(parentPartId));
                final float[] positions = McpBoundsUtils.evaluatedPositions(drawable, parentDeformerId != null);
                final float[] uvs = McpVisualInspectSupport.safeFloatSequence(drawable::vertexUvs);
                final int[] indices = McpVisualInspectSupport.safeIntSequence(drawable::indices);
                final float[] restPositions = needRest ? McpBoundsUtils.restPositions(drawable) : null;
                final Color multiply = McpVisualInspectSupport.combineMultiply(
                        McpVisualInspectSupport.safeCall(drawable::multiplyColor, null),
                        partState != null ? partState.multiplyColor() : null);
                final Color screen = McpVisualInspectSupport.combineScreen(
                        McpVisualInspectSupport.safeCall(drawable::screenColor, null),
                        partState != null ? partState.screenColor() : null);
                final McpMeshRasterizer.RenderMesh renderMesh = new McpMeshRasterizer.RenderMesh(
                        id,
                        McpVisualInspectSupport.safeCall(drawable::name, id),
                        parentDeformerId,
                        McpVisualInspectSupport.safeCall(drawable::drawOrder, 0),
                        index,
                        effectiveOpacity,
                        effectiveVisible,
                        positions,
                        uvs,
                        indices,
                        pixels.orElse(null),
                        McpVisualInspectSupport.safeCall(drawable::blendMode, BlendMode.NORMAL),
                        multiply,
                        screen,
                        effectiveMasks,
                        effectiveInvert);
                inspectMeshes.add(
                        new McpRasterInspectTypes.InspectMesh(renderMesh, parentPartId, restPositions, isTarget));
            }

            final List<McpMeshRasterizer.RenderArtPath> renderArtPaths = new ArrayList<>();
            for (int index = 0; index < allArtPaths.size(); index++) {
                final ArtPath artPath = allArtPaths.get(index);
                final String id = artPath.id().value();
                final String parentDeformerId = McpVisualInspectSupport.safeCall(
                                artPath::parentDeformerId, Optional.<DeformerId>empty())
                        .map(DeformerId::value)
                        .orElse(null);
                final String parentPartId = McpVisualInspectSupport.safeCall(
                                artPath::parentPartId, Optional.<PartId>empty())
                        .map(PartId::value)
                        .orElse(null);
                final McpVisualInspectSupport.EffectivePartState partState =
                        parentPartId != null ? partStates.get(parentPartId) : null;
                final boolean pathVisible = McpVisualInspectSupport.safeCall(artPath::visible, true);
                final boolean effectiveVisible = pathVisible && (partState == null || partState.visibleInHierarchy());
                final float pathOpacity =
                        Math.max(0.0F, Math.min(1.0F, McpVisualInspectSupport.safeCall(artPath::getOpacity, 1.0F)));
                final float effectiveOpacity = pathOpacity * (partState == null ? 1.0F : partState.opacity());
                if (!request.includeHidden() && (!effectiveVisible || effectiveOpacity <= 0.0F)) {
                    continue;
                }
                final List<ArtPathPoint> points =
                        McpVisualInspectSupport.safeCall(artPath::controlPoints, List.<ArtPathPoint>of());
                if (points.size() < 2) {
                    continue;
                }
                final List<String> ownMasks = McpVisualInspectSupport.extractArtMeshIds(
                        McpVisualInspectSupport.safeCall(artPath::clippingMaskIds, List.<ArtMeshId>of()));
                final boolean ownInvert = McpVisualInspectSupport.safeCall(artPath::invertClippingMask, false);
                final List<String> effectiveMasks = McpVisualInspectSupport.mergeMaskIds(ownMasks, partState);
                final boolean effectiveInvert =
                        ownMasks.isEmpty() ? (partState != null && partState.invertClippingMask()) : ownInvert;
                final Color multiply = McpVisualInspectSupport.combineMultiply(
                        McpVisualInspectSupport.safeCall(artPath::multiplyColor, null),
                        partState != null ? partState.multiplyColor() : null);
                final Color screen = McpVisualInspectSupport.combineScreen(
                        McpVisualInspectSupport.safeCall(artPath::screenColor, null),
                        partState != null ? partState.screenColor() : null);
                renderArtPaths.add(new McpMeshRasterizer.RenderArtPath(
                        id,
                        McpVisualInspectSupport.safeCall(artPath::name, id),
                        parentDeformerId,
                        McpVisualInspectSupport.safeCall(artPath::drawOrder, 0),
                        allDrawables.size() + index,
                        effectiveOpacity,
                        effectiveVisible,
                        McpVisualInspectSupport.safeCall(artPath::closed, false),
                        McpVisualInspectSupport.safeCall(artPath::curveType, Optional.<String>empty())
                                .orElse(null),
                        points,
                        McpVisualInspectSupport.safeCall(artPath::blendMode, BlendMode.NORMAL),
                        multiply,
                        screen,
                        effectiveMasks,
                        effectiveInvert));
            }

            final List<McpRasterInspectTypes.DeformerOverlayNode> deformerNodes =
                    request.overlays().deformers() || !targetDeformerScope.isEmpty()
                            ? McpVisualInspectSupport.snapshotDeformerOverlayNodes(model, targetDeformerScope)
                            : List.of();

            McpWeightOverlayRenderer.WeightSnapshot weightSnapshot = null;
            if (resolvedRequest.overlays().hasWeightOverlays()) {
                final McpWeightOverlayRenderer.WeightOverlayConfig rawWeightConfig =
                        resolvedRequest.overlays().weights() != null
                                ? resolvedRequest.overlays().weights()
                                : McpWeightOverlayRenderer.WeightOverlayConfig.defaults();
                if (!rawWeightConfig.deformerIds().isEmpty()) {
                    final Set<String> expandedWeightDeformers = new LinkedHashSet<>();
                    for (String deformerId : rawWeightConfig.deformerIds()) {
                        final String resolvedId = McpVisualInspectSupport.resolveAliasDeformerId(aliasMap, deformerId);
                        final Deformer found = model.deformers().find(new DeformerId(resolvedId));
                        expandedWeightDeformers.addAll(McpVisualInspectSupport.collectDeformerSubtree(
                                model, found.id().value(), resolvedRequest.includeChildDeformers()));
                    }
                    final McpRasterInspectTypes.InspectOverlays ov = resolvedRequest.overlays();
                    resolvedRequest = resolvedRequest.withOverlays(new McpRasterInspectTypes.InspectOverlays(
                            ov.wireframe(),
                            ov.strain(),
                            ov.deformers(),
                            ov.bounds(),
                            ov.isolate(),
                            ov.dimBackground(),
                            ov.backgroundDimOpacity(),
                            ov.targetOnly(),
                            ov.weightHeatmap(),
                            ov.weightPies(),
                            rawWeightConfig.withDeformerIds(List.copyOf(expandedWeightDeformers))));
                }
                weightSnapshot = McpVisualInspectSupport.snapshotWeights(model, allDrawables);
            }

            if (request.roi() == null
                    && inspectMeshes.isEmpty()
                    && renderArtPaths.isEmpty()
                    && deformerNodes.isEmpty()) {
                return InspectSnapshot.failed(McpVisualInspectSupport.error(
                        "NO_VISIBLE_MESHES",
                        "No renderable ArtMeshes in model (matched="
                                + matchedMeshCount
                                + ", skippedHidden="
                                + skippedHidden
                                + ", skippedNoPixels="
                                + skippedNoPixels
                                + "); pass includeHidden=true or an explicit roi"));
            }

            final McpRenderGeometry.RenderContext after = render.context();
            if (!before.state().equals(after.state())) {
                throw new McpDomainSupport.Stale("Document, history, or pose changed during full-model inspect");
            }
            return new InspectSnapshot(
                    resolvedRequest,
                    after.state(),
                    after.parameters(),
                    framingMode,
                    List.copyOf(targetArtMeshSet),
                    List.copyOf(targetDeformerScope),
                    List.copyOf(targetPartScope),
                    matchedMeshCount,
                    skippedHidden,
                    skippedNoPixels,
                    List.copyOf(inspectMeshes),
                    List.copyOf(renderArtPaths),
                    Map.copyOf(extraMaskMeshes),
                    deformerNodes,
                    weightSnapshot,
                    null);
        } catch (RuntimeException failure) {
            return InspectSnapshot.failed(McpVisualInspectSupport.failure(failure));
        }
    }

    Map<String, Object> computeInspect(final InspectSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final InspectRequest request = snapshot.request();
            final List<McpRasterInspectTypes.InspectMesh> sorted = new ArrayList<>(snapshot.meshes());
            sorted.sort(Comparator.comparingInt((McpRasterInspectTypes.InspectMesh m) ->
                            m.renderMesh().drawOrder())
                    .thenComparingInt(m -> m.renderMesh().stableOrder()));

            final McpRasterInspectTypes.InspectResult result = McpMeshRasterizer.rasterizeFullModelInspect(
                    sorted,
                    snapshot.artPaths(),
                    snapshot.extraMaskMeshes(),
                    snapshot.deformers(),
                    request.roi(),
                    request.paddingModel(),
                    request.width(),
                    request.height(),
                    request.maxDimension(),
                    request.padding(),
                    request.overlays(),
                    request.pixelDiagnostics(),
                    snapshot.weightSnapshot(),
                    McpRequestRegistry::throwIfCancelled);
            final BufferedImage image = result.image();
            final int outWidth = image.getWidth();
            final int outHeight = image.getHeight();
            final byte[] png = McpMeshRasterizer.encodePng(image, McpMeshRasterizer.MAX_PNG_BYTES);

            final String captureId = UUID.randomUUID().toString();
            final String capturedAt = Instant.now().toString();
            boolean captureRetained = false;
            if (request.retainCapture()) {
                final McpRasterInspectTypes.InspectOverlays ov = request.overlays();
                final boolean hasVisualOverlays = ov.wireframe()
                        || ov.strain()
                        || ov.deformers()
                        || ov.bounds()
                        || ov.isolate()
                        || ov.dimBackground()
                        || ov.targetOnly()
                        || ov.hasWeightOverlays();
                captureRetained = captureStore.put(
                        request.sessionId(),
                        McpCaptureStore.ofCleanArgb(
                                captureId,
                                capturedAt,
                                INSPECT,
                                snapshot.state(),
                                outWidth,
                                outHeight,
                                PIXEL_COORDINATES,
                                McpCaptureStore.ALPHA_MODE_STRAIGHT_ARGB,
                                result.transform(),
                                hasVisualOverlays,
                                result.cleanPixels()));
            }

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("captureId", captureId);
            output.put("capturedAt", capturedAt);
            output.put("state", snapshot.state());
            output.put("parameters", snapshot.parameters());
            output.put("framingMode", snapshot.framingMode());
            output.put("targetArtMeshIds", snapshot.targetArtMeshIds());
            output.put("targetDeformerIds", snapshot.targetDeformerIds());
            output.put("targetPartIds", snapshot.targetPartIds());
            output.put("includeHidden", request.includeHidden());
            output.put("matchedMeshCount", snapshot.matchedMeshCount());
            output.put("renderedMeshCount", result.meshes().size());
            output.put("skippedHiddenCount", snapshot.skippedHidden());
            output.put("skippedNoPixelsCount", snapshot.skippedNoPixels());
            output.put("renderedDeformerCount", result.renderedDeformerCount());
            output.put("overlays", request.overlays().toMap());
            output.put(
                    "strainSummary",
                    result.strainSummary() == null
                            ? null
                            : result.strainSummary().toMap());
            output.put(
                    "weightSummary",
                    result.weightSummary() == null
                            ? null
                            : result.weightSummary().toMap());
            output.put(
                    "meshes",
                    result.meshes().stream()
                            .map(McpMeshRasterizer.RenderedMeshInfo::toMap)
                            .toList());
            output.put("width", outWidth);
            output.put("height", outHeight);
            output.put("mimeType", MIME_PNG);
            output.put("byteLength", png.length);
            output.put("sha256", McpDigests.sha256Hex(png));
            output.put("renderer", RENDERER_SOFTWARE);
            output.put("pixelCoordinates", PIXEL_COORDINATES);
            output.put("modelToPixelTransform", result.transform().toMap());
            if (result.pixelDiagnostics() != null) {
                output.put("pixelDiagnostics", result.pixelDiagnostics().toMap());
            }
            output.put("captureRetained", captureRetained);
            return McpVisualInspectSupport.envelope(output, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            return McpVisualInspectSupport.error(
                    "ENCODING_FAILED", "Full-model inspect composite could not be encoded as PNG");
        } catch (McpDomainSupport.Budget budget) {
            return McpVisualInspectSupport.error(
                    "RESOURCE_LIMIT", Objects.requireNonNullElse(budget.getMessage(), "RESOURCE_LIMIT"));
        } catch (CancellationException canceled) {
            throw canceled;
        } catch (RuntimeException failure) {
            return McpVisualInspectSupport.failure(failure);
        }
    }

    record InspectRequest(
            McpMeshRasterizer.ModelRoi roi,
            double paddingModel,
            Integer width,
            Integer height,
            int maxDimension,
            int padding,
            List<String> artMeshIds,
            List<String> deformerIds,
            List<String> partIds,
            boolean includeHidden,
            boolean includeChildDeformers,
            boolean includeChildParts,
            McpRasterInspectTypes.InspectOverlays overlays,
            McpPixelDiagnostics.Request pixelDiagnostics,
            boolean retainCapture,
            String sessionId,
            Object expectedState) {
        InspectRequest withPixelDiagnostics(final McpPixelDiagnostics.Request updated) {
            return new InspectRequest(
                    roi,
                    paddingModel,
                    width,
                    height,
                    maxDimension,
                    padding,
                    artMeshIds,
                    deformerIds,
                    partIds,
                    includeHidden,
                    includeChildDeformers,
                    includeChildParts,
                    overlays,
                    updated,
                    retainCapture,
                    sessionId,
                    expectedState);
        }

        InspectRequest withOverlays(final McpRasterInspectTypes.InspectOverlays updated) {
            return new InspectRequest(
                    roi,
                    paddingModel,
                    width,
                    height,
                    maxDimension,
                    padding,
                    artMeshIds,
                    deformerIds,
                    partIds,
                    includeHidden,
                    includeChildDeformers,
                    includeChildParts,
                    updated,
                    pixelDiagnostics,
                    retainCapture,
                    sessionId,
                    expectedState);
        }
    }

    record InspectSnapshot(
            InspectRequest request,
            Map<String, Object> state,
            List<Map<String, Object>> parameters,
            String framingMode,
            List<String> targetArtMeshIds,
            List<String> targetDeformerIds,
            List<String> targetPartIds,
            int matchedMeshCount,
            int skippedHidden,
            int skippedNoPixels,
            List<McpRasterInspectTypes.InspectMesh> meshes,
            List<McpMeshRasterizer.RenderArtPath> artPaths,
            Map<String, McpMeshRasterizer.RenderMesh> extraMaskMeshes,
            List<McpRasterInspectTypes.DeformerOverlayNode> deformers,
            McpWeightOverlayRenderer.WeightSnapshot weightSnapshot,
            Map<String, Object> error) {
        static InspectSnapshot failed(final Map<String, Object> error) {
            return new InspectSnapshot(
                    null, null, null, null, List.of(), List.of(), List.of(), 0, 0, 0, List.of(), List.of(), Map.of(),
                    List.of(), null, error);
        }
    }
}
