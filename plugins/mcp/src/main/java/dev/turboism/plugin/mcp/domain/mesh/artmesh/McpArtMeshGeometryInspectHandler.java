package dev.turboism.plugin.mcp.domain.mesh.artmesh;

import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain.*;
import static dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryParsers.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames;
import dev.turboism.plugin.declarativemesh.geometry.CoordinateFrames.CroppedAlphaContext;
import dev.turboism.plugin.declarativemesh.geometry.SilhouetteAnalyzer;
import dev.turboism.plugin.declarativemesh.geometry.SilhouetteAnalyzer.SilhouetteSummary;
import dev.turboism.plugin.declarativemesh.model.DeclarativeMeshRecipe;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.TexturePixels;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Texture and silhouette inspection handlers for {@link McpArtMeshGeometryDomain}. */
public final class McpArtMeshGeometryInspectHandler {

    private final McpArtMeshGeometryDomain domain;

    McpArtMeshGeometryInspectHandler(final McpArtMeshGeometryDomain domain) {
        this.domain = domain;
    }

    McpRegisteredTool.PrepareResult<InspectTextureRequest> prepareInspectTexture(final Map<String, Object> args) {
        try {
            for (String key : args.keySet()) {
                if (!INSPECT_TEXTURE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final String artMeshId = McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH);
            final int maxDimension = parseOptionalInt(
                    args.get("maxDimension"),
                    McpArtMeshTextureInspector.DEFAULT_IMAGE_DIMENSION,
                    McpArtMeshTextureInspector.MIN_IMAGE_DIMENSION,
                    McpArtMeshTextureInspector.MAX_IMAGE_DIMENSION,
                    "maxDimension");
            final int paddingPixels = parseOptionalInt(
                    args.get("paddingPixels"),
                    McpArtMeshTextureInspector.DEFAULT_PADDING_PIXELS,
                    0,
                    McpArtMeshTextureInspector.MAX_PADDING_PIXELS,
                    "paddingPixels");
            final boolean fullTexture = parseOptionalBoolean(args.get("fullTexture"), false, "fullTexture");
            final boolean overlayMesh = parseOptionalBoolean(args.get("overlayMesh"), false, "overlayMesh");
            final boolean includeContours = parseOptionalBoolean(args.get("includeContours"), true, "includeContours");
            final int alphaThreshold = parseOptionalInt(
                    args.get("alphaThreshold"),
                    McpArtMeshTextureInspector.DEFAULT_ALPHA_THRESHOLD,
                    McpArtMeshTextureInspector.MIN_ALPHA_THRESHOLD,
                    McpArtMeshTextureInspector.MAX_ALPHA_THRESHOLD,
                    "alphaThreshold");
            final double contourTolerancePx = parseOptionalDouble(
                    args.get("contourTolerancePx"),
                    McpArtMeshTextureInspector.DEFAULT_CONTOUR_TOLERANCE_PX,
                    McpArtMeshTextureInspector.MIN_CONTOUR_TOLERANCE_PX,
                    McpArtMeshTextureInspector.MAX_CONTOUR_TOLERANCE_PX,
                    "contourTolerancePx");
            final var options = new McpArtMeshTextureInspector.Options(
                    maxDimension,
                    paddingPixels,
                    fullTexture,
                    overlayMesh,
                    includeContours,
                    alphaThreshold,
                    contourTolerancePx);
            return new McpRegisteredTool.PrepareResult.Ready<>(new InspectTextureRequest(artMeshId, options));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    InspectTextureSnapshot snapshotInspectTexture(final InspectTextureRequest request) {
        try {
            final var current = domain.context();
            final Drawable drawable = current.model().drawables().find(new ArtMeshId(request.artMeshId()));
            final Optional<TexturePixels> maybeTexture = drawable.texturePixels();
            if (maybeTexture.isEmpty()) {
                return InspectTextureSnapshot.failed(envelope(Map.of("ok", false, "error", "TEXTURE_UNAVAILABLE")));
            }
            final ArtMeshGeometry existing = sourceGeometry(drawable);
            return new InspectTextureSnapshot(request, existing, maybeTexture.orElseThrow(), null);
        } catch (RuntimeException failure) {
            return InspectTextureSnapshot.failed(envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    Map<String, Object> computeInspectTexture(final InspectTextureSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final InspectTextureRequest request = snapshot.request();
            final McpArtMeshTextureInspector.InspectionResult result =
                    McpArtMeshTextureInspector.inspect(snapshot.existing(), snapshot.texture(), request.options());

            final var transforms = new LinkedHashMap<String, Object>();
            transforms.put("imagePixelToCanvas", result.imagePixelToCanvas().asList());
            transforms.put("canvasToImagePixel", result.canvasToImagePixel().asList());
            transforms.put("canvasToUv", result.canvasToUv().asList());
            transforms.put("uvToCanvas", result.uvToCanvas().asList());

            final var currentMesh = new LinkedHashMap<String, Object>();
            currentMesh.put("vertexCount", result.vertexCount());
            currentMesh.put("triangleCount", result.triangleCount());

            final var contourRows =
                    new ArrayList<Map<String, Object>>(result.contours().size());
            for (McpArtMeshTextureInspector.Contour contour : result.contours()) {
                contourRows.add(contour.toMap());
            }

            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", request.artMeshId());
            out.put("textureWidth", result.textureWidth());
            out.put("textureHeight", result.textureHeight());
            out.put("imageWidth", result.imageWidth());
            out.put("imageHeight", result.imageHeight());
            out.put("crop", result.crop().toMap());
            out.put("scale", result.scale());
            out.put("overlayMesh", result.overlayMesh());
            out.put("meshBoundsCanvas", result.meshBoundsCanvas().toMap());
            out.put(
                    "opaqueBoundsCanvas",
                    result.opaqueBoundsCanvas() == null
                            ? null
                            : result.opaqueBoundsCanvas().toMap());
            out.put(
                    "opaqueBoundsImage",
                    result.opaqueBoundsImage() == null
                            ? null
                            : result.opaqueBoundsImage().toMap());
            out.put("transforms", Collections.unmodifiableMap(transforms));
            out.put("currentMesh", Collections.unmodifiableMap(currentMesh));
            out.put("contours", Collections.unmodifiableList(contourRows));
            return imageEnvelope(out, result.pngBase64());
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    McpRegisteredTool.PrepareResult<InspectSilhouetteRequest> prepareInspectSilhouette(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!INSPECT_SILHOUETTE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final int alphaThreshold = parseOptionalInt(
                    args.get("alphaThreshold"),
                    DeclarativeMeshRecipe.DEFAULT_ALPHA_THRESHOLD,
                    DeclarativeMeshRecipe.MIN_ALPHA_THRESHOLD,
                    DeclarativeMeshRecipe.MAX_ALPHA_THRESHOLD,
                    "alphaThreshold");
            final int paddingPixels = parseOptionalInt(
                    args.get("paddingPixels"),
                    McpSilhouetteRenderer.DEFAULT_SILHOUETTE_PADDING_PX,
                    0,
                    McpSilhouetteRenderer.MAX_SILHOUETTE_PADDING_PX,
                    "paddingPixels");
            final int maxDimension = parseOptionalInt(
                    args.get("maxDimension"),
                    McpSilhouetteRenderer.DEFAULT_SILHOUETTE_DIM,
                    McpSilhouetteRenderer.MIN_SILHOUETTE_DIM,
                    McpSilhouetteRenderer.MAX_SILHOUETTE_DIM,
                    "maxDimension");
            final boolean includeBodyOverview =
                    parseOptionalBoolean(args.get("includeBodyOverview"), false, "includeBodyOverview");
            final int bodyOverviewMaxDim = parseOptionalInt(
                    args.get("bodyOverviewMaxDimension"),
                    McpSilhouetteRenderer.DEFAULT_BODY_OVERVIEW_DIM,
                    McpSilhouetteRenderer.MIN_BODY_OVERVIEW_DIM,
                    McpSilhouetteRenderer.MAX_BODY_OVERVIEW_DIM,
                    "bodyOverviewMaxDimension");
            final boolean overlayCurrentMesh =
                    parseOptionalBoolean(args.get("overlayCurrentMesh"), false, "overlayCurrentMesh");
            final boolean includeDescendants =
                    parseOptionalBoolean(args.get("includeDescendantParts"), true, "includeDescendantParts");
            final boolean applyToAll = parseOptionalBoolean(args.get("applyToAll"), false, "applyToAll");
            final boolean useSelectionFlag = parseOptionalBoolean(args.get("useSelection"), false, "useSelection");

            final boolean hasSingleId = args.containsKey("artMeshId") && args.get("artMeshId") != null;
            final boolean hasIdList = args.containsKey("artMeshIds") && args.get("artMeshIds") != null;
            final boolean hasPartList = args.containsKey("partIds") && args.get("partIds") != null;
            if (hasSingleId && (hasIdList || hasPartList || applyToAll || useSelectionFlag)) {
                throw new IllegalArgumentException(
                        "artMeshId cannot be combined with artMeshIds, partIds, applyToAll, or useSelection");
            }
            if (useSelectionFlag && (hasIdList || hasPartList || applyToAll)) {
                throw new IllegalArgumentException(
                        "useSelection cannot be combined with artMeshIds, partIds, or applyToAll");
            }
            final String singleId = hasSingleId ? McpDomainSupport.text(args.get("artMeshId"), MAX_ID_LENGTH) : null;
            final Integer explicitMaxImages = args.get("maxImages") != null
                    ? parseOptionalInt(args.get("maxImages"), 0, 0, MAX_SILHOUETTE_BATCH_IMAGES, "maxImages")
                    : null;
            return new McpRegisteredTool.PrepareResult.Ready<>(new InspectSilhouetteRequest(
                    alphaThreshold,
                    paddingPixels,
                    maxDimension,
                    includeBodyOverview,
                    bodyOverviewMaxDim,
                    overlayCurrentMesh,
                    includeDescendants,
                    applyToAll,
                    hasSingleId,
                    singleId,
                    hasIdList,
                    hasPartList,
                    explicitMaxImages,
                    args));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(
                    envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    InspectSilhouetteSnapshot snapshotInspectSilhouette(final InspectSilhouetteRequest request) {
        try {
            final CubismModel model = domain.context().model();
            final boolean selectionResolved;
            final List<String> selectedArtMeshIds;
            final List<Drawable> resolvedTargets;
            if (request.hasSingleId()) {
                resolvedTargets = List.of(model.drawables().find(new ArtMeshId(request.singleId())));
                selectionResolved = false;
                selectedArtMeshIds = List.of();
            } else if (request.hasIdList() || request.hasPartList() || request.applyToAll()) {
                resolvedTargets =
                        resolveTargets(model, request.args(), request.applyToAll(), request.includeDescendants());
                selectionResolved = false;
                selectedArtMeshIds = List.of();
            } else {
                if (!domain.selectionQuery().isAvailable()) {
                    return InspectSilhouetteSnapshot.failed(
                            envelope(Map.of("ok", false, "error", ERROR_SELECTION_UNAVAILABLE)));
                }
                final SelectionTargets sel = domain.resolveSelectionTargets(model, request.includeDescendants());
                if (sel == null) {
                    return InspectSilhouetteSnapshot.failed(
                            envelope(Map.of("ok", false, "error", ERROR_SELECTION_UNAVAILABLE)));
                }
                if (sel.drawables().isEmpty()) {
                    return InspectSilhouetteSnapshot.failed(envelope(Map.of("ok", false, "error", ERROR_NO_SELECTION)));
                }
                resolvedTargets = sel.drawables();
                selectionResolved = true;
                selectedArtMeshIds = sel.ids();
            }

            final int totalTargetCount = resolvedTargets.size();
            final boolean truncated = totalTargetCount > MAX_EXPLICIT_TARGETS;
            final List<Drawable> boundedTargets =
                    truncated ? resolvedTargets.subList(0, MAX_EXPLICIT_TARGETS) : resolvedTargets;

            final int defaultMaxImages = boundedTargets.size() == 1
                    ? 1
                    : boundedTargets.size() <= DEFAULT_MULTI_SILHOUETTE_IMAGES ? boundedTargets.size() : 0;
            final int maxImages = request.explicitMaxImages() != null ? request.explicitMaxImages() : defaultMaxImages;

            final List<SilhouetteTargetSnapshot> targetSnapshots = new ArrayList<>(boundedTargets.size());
            final Set<String> candidateIds = new LinkedHashSet<>();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
            for (final Drawable drawable : boundedTargets) {
                final String id = drawable.id().value();
                final Optional<TexturePixels> maybeTexture = textureBatch.pixelsOf(drawable);
                if (maybeTexture.isEmpty()) {
                    if (boundedTargets.size() == 1) {
                        return InspectSilhouetteSnapshot.failed(
                                envelope(Map.of("ok", false, "error", ERROR_TEXTURE_UNAVAILABLE)));
                    }
                    targetSnapshots.add(SilhouetteTargetSnapshot.skipped(id, ERROR_TEXTURE_UNAVAILABLE));
                    continue;
                }
                try {
                    final ArtMeshGeometry existing = sourceGeometry(drawable);
                    final String name = safeDrawableName(drawable, id);
                    targetSnapshots.add(SilhouetteTargetSnapshot.ready(id, name, existing, maybeTexture.orElseThrow()));
                    candidateIds.add(id);
                } catch (IllegalStateException | IllegalArgumentException emptyOrInvalid) {
                    if (boundedTargets.size() == 1) {
                        throw emptyOrInvalid;
                    }
                    final String reason = truncateMessage(emptyOrInvalid.getMessage());
                    targetSnapshots.add(
                            SilhouetteTargetSnapshot.skipped(id, reason.isEmpty() ? ERROR_SOLVE_FAILED : reason));
                }
            }

            final List<McpMeshRasterizer.RenderMesh> bodyOverviewMeshes =
                    request.includeBodyOverview() && !candidateIds.isEmpty()
                            ? McpSilhouetteRenderer.snapshotBodyOverviewMeshes(model, candidateIds, textureBatch)
                            : List.of();

            return new InspectSilhouetteSnapshot(
                    request,
                    selectionResolved,
                    List.copyOf(selectedArtMeshIds),
                    totalTargetCount,
                    truncated,
                    maxImages,
                    List.copyOf(targetSnapshots),
                    bodyOverviewMeshes,
                    null);
        } catch (RuntimeException failure) {
            return InspectSilhouetteSnapshot.failed(envelope(Map.of("ok", false, "error", errorCode(failure))));
        }
    }

    Map<String, Object> computeInspectSilhouette(final InspectSilhouetteSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final InspectSilhouetteRequest request = snapshot.request();
            final List<SilhouetteTargetSnapshot> targets = snapshot.targets();
            final List<String> images = new ArrayList<>(Math.min(snapshot.maxImages(), targets.size()) + 1);
            final List<Map<String, Object>> targetRows = new ArrayList<>(targets.size());
            final List<Map<String, Object>> skippedRows = new ArrayList<>();
            final Set<String> inspectedIds = new LinkedHashSet<>();

            String primaryId = null;
            String primaryName = null;
            Map<String, Object> primaryCurrentMesh = null;
            Integer primaryImageWidth = null;
            Integer primaryImageHeight = null;
            Map<String, Object> primaryFrames = null;
            Map<String, Object> primarySilhouette = null;

            for (final SilhouetteTargetSnapshot target : targets) {
                if (target.skippedReason() != null) {
                    skippedRows.add(Map.of("artMeshId", target.id(), "reason", target.skippedReason()));
                    continue;
                }
                try {
                    final ArtMeshGeometry existing = target.existing();
                    final CroppedAlphaContext alphaContext = CoordinateFrames.extract(
                            existing, target.texture(), request.alphaThreshold(), request.paddingPixels());
                    final SilhouetteSummary summary = SilhouetteAnalyzer.analyze(alphaContext);
                    final Map<String, Object> currentMesh = Map.of(
                            "vertexCount",
                            existing.positions().size(),
                            "triangleCount",
                            existing.triangleIndices().size() / TRIANGLE_STRIDE);
                    final Map<String, Object> framesMap = coordinateFramesMap(alphaContext.frames());
                    final Map<String, Object> silhouetteMap = summary.toMap();

                    Integer imageIndex = null;
                    Integer imgW = null;
                    Integer imgH = null;
                    if (images.size() < snapshot.maxImages()) {
                        final McpSilhouetteRenderer.RenderedPng png = McpSilhouetteRenderer.renderCroppedSilhouette(
                                alphaContext, existing, request.maxDimension(), request.overlayCurrentMesh());
                        imageIndex = images.size();
                        imgW = png.width();
                        imgH = png.height();
                        images.add(png.pngBase64());
                    }

                    final var row = new LinkedHashMap<String, Object>();
                    row.put("artMeshId", target.id());
                    row.put("artMeshName", target.name());
                    row.put("currentMesh", currentMesh);
                    row.put("imageIndex", imageIndex);
                    row.put("imageWidth", imgW);
                    row.put("imageHeight", imgH);
                    row.put("coordinateFrames", framesMap);
                    row.put("silhouette", silhouetteMap);
                    targetRows.add(Collections.unmodifiableMap(row));
                    inspectedIds.add(target.id());

                    if (primaryId == null) {
                        primaryId = target.id();
                        primaryName = target.name();
                        primaryCurrentMesh = currentMesh;
                        primaryImageWidth = imgW;
                        primaryImageHeight = imgH;
                        primaryFrames = framesMap;
                        primarySilhouette = silhouetteMap;
                    }
                } catch (IllegalStateException | IllegalArgumentException emptyOrInvalid) {
                    if (targets.size() == 1) {
                        throw emptyOrInvalid;
                    }
                    final String reason = truncateMessage(emptyOrInvalid.getMessage());
                    skippedRows.add(
                            Map.of("artMeshId", target.id(), "reason", reason.isEmpty() ? ERROR_SOLVE_FAILED : reason));
                }
            }

            if (targetRows.isEmpty()) {
                return envelope(Map.of("ok", false, "error", ERROR_TEXTURE_UNAVAILABLE));
            }

            McpSilhouetteRenderer.BodyOverview bodyOverview = null;
            if (request.includeBodyOverview()) {
                bodyOverview = McpSilhouetteRenderer.renderBodyOverview(
                        snapshot.bodyOverviewMeshes(), inspectedIds, request.bodyOverviewMaxDim());
                if (bodyOverview != null) {
                    images.add(bodyOverview.pngBase64());
                }
            }

            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("artMeshId", primaryId);
            out.put("artMeshName", primaryName);
            out.put("selectionResolved", snapshot.selectionResolved());
            out.put("selectedArtMeshIds", snapshot.selectedArtMeshIds());
            out.put("currentMesh", primaryCurrentMesh);
            out.put("imageWidth", primaryImageWidth);
            out.put("imageHeight", primaryImageHeight);
            out.put("bodyOverviewIncluded", bodyOverview != null);
            out.put("bodyLocationNormalized", bodyOverview == null ? null : bodyOverview.targetBoundsNormalized());
            out.put("coordinateFrames", primaryFrames);
            out.put("silhouette", primarySilhouette);
            out.put("totalTargetCount", snapshot.totalTargetCount());
            out.put("inspectedCount", targetRows.size());
            out.put("skippedCount", skippedRows.size());
            out.put("truncated", snapshot.truncated());
            out.put("targets", Collections.unmodifiableList(targetRows));
            out.put("skipped", Collections.unmodifiableList(skippedRows));
            return multiImageEnvelope(out, images);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    record InspectTextureRequest(String artMeshId, McpArtMeshTextureInspector.Options options) {}

    record InspectTextureSnapshot(
            InspectTextureRequest request, ArtMeshGeometry existing, TexturePixels texture, Map<String, Object> error) {
        static InspectTextureSnapshot failed(final Map<String, Object> error) {
            return new InspectTextureSnapshot(null, null, null, error);
        }
    }

    record InspectSilhouetteRequest(
            int alphaThreshold,
            int paddingPixels,
            int maxDimension,
            boolean includeBodyOverview,
            int bodyOverviewMaxDim,
            boolean overlayCurrentMesh,
            boolean includeDescendants,
            boolean applyToAll,
            boolean hasSingleId,
            String singleId,
            boolean hasIdList,
            boolean hasPartList,
            Integer explicitMaxImages,
            Map<String, Object> args) {}

    record SilhouetteTargetSnapshot(
            String id, String name, ArtMeshGeometry existing, TexturePixels texture, String skippedReason) {
        static SilhouetteTargetSnapshot ready(
                final String id, final String name, final ArtMeshGeometry existing, final TexturePixels texture) {
            return new SilhouetteTargetSnapshot(id, name, existing, texture, null);
        }

        static SilhouetteTargetSnapshot skipped(final String id, final String reason) {
            return new SilhouetteTargetSnapshot(id, null, null, null, reason);
        }
    }

    record InspectSilhouetteSnapshot(
            InspectSilhouetteRequest request,
            boolean selectionResolved,
            List<String> selectedArtMeshIds,
            int totalTargetCount,
            boolean truncated,
            int maxImages,
            List<SilhouetteTargetSnapshot> targets,
            List<McpMeshRasterizer.RenderMesh> bodyOverviewMeshes,
            Map<String, Object> error) {
        static InspectSilhouetteSnapshot failed(final Map<String, Object> error) {
            return new InspectSilhouetteSnapshot(null, false, List.of(), 0, false, 0, List.of(), List.of(), error);
        }
    }
}
