package dev.turboism.plugin.mcp.domain.visual;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpBoundsUtils;
import dev.turboism.plugin.mcp.geometry.McpMeshRasterizer;
import dev.turboism.plugin.mcp.geometry.McpPixelDiagnostics;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.McpWeightOverlayRenderer;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;

/**
 * Read-only visual inspection MCP domain for ArtMesh textures, texture atlas pages, and
 * current-keyframe deformer subtrees.
 *
 * <p>Never mutates visibility, parameters, selection, or Undo history.</p>
 */
public final class McpVisualInspectDomain {

    /** Constant or field for art mesh. */
    public static final String ART_MESH = "turboism.render.art_mesh";
    /** Constant or field for texture atlas. */
    public static final String TEXTURE_ATLAS = "turboism.render.texture_atlas";
    /** Constant or field for deformer. */
    public static final String DEFORMER = "turboism.render.deformer";
    /** Constant or field for inspect. */
    public static final String INSPECT = "turboism.render.inspect";
    /** Constant or field for pick. */
    public static final String PICK = "turboism.render.pick";

    static final int DEFAULT_ART_MESH_MAX_DIM = 512;
    static final int DEFAULT_ATLAS_MAX_DIM = 1024;
    static final int DEFAULT_DEFORMER_MAX_DIM = 512;
    static final int DEFAULT_INSPECT_MAX_DIM = 512;
    static final int DEFAULT_ART_MESH_PADDING = 8;
    static final int DEFAULT_DEFORMER_PADDING = 16;
    static final int DEFAULT_INSPECT_PADDING = 8;
    static final double DEFAULT_BACKGROUND_DIM_OPACITY = 0.25;
    static final int DEFAULT_MAX_HITS_PER_POINT = 16;
    static final String SPACE_PIXEL = "pixel";
    static final String SPACE_MODEL = "model";
    static final int MAX_ID_LENGTH = 4096;
    static final String MODE_TEXTURE = "texture";
    static final String MODE_DEFORMED = "deformed";
    static final String MIME_PNG = "image/png";
    static final String PIXEL_COORDINATES = "origin-top-left,x-right,y-down";
    static final String RENDERER_SOFTWARE = "software.mesh_rasterizer";
    static final String PIXEL_SOURCE_DRAWABLE_CACHE = "drawable.texturePixels";
    static final String PIXEL_SOURCE_ATLAS_CACHE = "textureAtlas.cachedImage";
    /** Constant or field for glue weight supported versions. */
    public static final Set<String> GLUE_WEIGHT_SUPPORTED_VERSIONS = ReviewedVersions.since("5.0.00");

    private final McpExecutionBridge execution;
    private final McpRenderDomain render;
    private final McpCaptureStore captureStore;

    /**
     * Creates a new {@code McpVisualInspectDomain} instance.
     *
     * @param ignoredCubism the ignored cubism
     * @param execution the execution
     * @param render the render
     */
    public McpVisualInspectDomain(
            final CubismFacade ignoredCubism, final McpExecutionBridge execution, final McpRenderDomain render) {
        this(ignoredCubism, execution, render, new McpCaptureStore());
    }

    /**
     * Creates a new {@code McpVisualInspectDomain} instance with a shared capture store.
     *
     * @param ignoredCubism the ignored cubism
     * @param execution the execution
     * @param render the render
     * @param captureStore the session-scoped capture store
     */
    public McpVisualInspectDomain(
            final CubismFacade ignoredCubism,
            final McpExecutionBridge execution,
            final McpRenderDomain render,
            final McpCaptureStore captureStore) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.render = Objects.requireNonNull(render, "render");
        this.captureStore = Objects.requireNonNull(captureStore, "captureStore");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final McpVersionSupport support = McpVersionSupport.exact(
                "cubism.editor-model.objects.read",
                versions,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "art_mesh",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only ArtMesh texture or deformed-pose software rasterization via Drawable.texturePixels."),
                        McpVersionSupport.OperationSupport.available(
                                "texture_atlas",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only texture atlas image projection from admitted drawable texture rasters."),
                        McpVersionSupport.OperationSupport.available(
                                "deformer",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only current-keyframe software composite of all ArtMeshes under a Deformer subtree."),
                        McpVersionSupport.OperationSupport.available(
                                "inspect",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only full-model software diagnostic compositor with ROI framing, reversible transforms, and wireframe/strain/weight/deformer/isolation overlays."),
                        McpVersionSupport.OperationSupport.available(
                                "pick",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only CPU triangle hit-picking against evaluated ArtMeshes with sampled alpha and parent Deformer/Part chains.")));
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.artMeshDefinition(),
                        McpOperationEffect.READ,
                        true,
                        support,
                        execution,
                        this::prepareArtMesh,
                        this::snapshotArtMesh,
                        this::computeArtMesh),
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.textureAtlasDefinition(),
                        McpOperationEffect.READ,
                        true,
                        support,
                        execution,
                        this::prepareTextureAtlas,
                        this::snapshotTextureAtlas,
                        this::computeTextureAtlas),
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.deformerDefinition(),
                        McpOperationEffect.READ,
                        true,
                        support,
                        execution,
                        this::prepareDeformer,
                        this::snapshotDeformer,
                        this::computeDeformer),
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.inspectDefinition(),
                        McpOperationEffect.READ,
                        true,
                        support,
                        execution,
                        this::prepareInspect,
                        this::snapshotInspect,
                        this::computeInspect),
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.pickDefinition(),
                        McpOperationEffect.READ,
                        true,
                        support,
                        execution,
                        this::preparePick,
                        this::snapshotPick,
                        this::computePick)));
    }

    private McpRegisteredTool.PrepareResult<ArtMeshRequest> prepareArtMesh(final Map<String, Object> arguments) {
        try {
            final Set<String> allowed =
                    Set.of("artMeshId", "mode", "maxDimension", "padding", "maskToMesh", "expectedState");
            if (!arguments.containsKey("artMeshId") || !allowed.containsAll(arguments.keySet())) {
                throw new IllegalArgumentException(
                        "art_mesh requires artMeshId and optional mode, maxDimension, padding, maskToMesh, expectedState");
            }
            final String artMeshId = McpDomainSupport.text(arguments.get("artMeshId"), MAX_ID_LENGTH);
            final String mode = arguments.containsKey("mode") && arguments.get("mode") != null
                    ? McpDomainSupport.text(arguments.get("mode"), 32)
                    : MODE_TEXTURE;
            if (!MODE_TEXTURE.equals(mode) && !MODE_DEFORMED.equals(mode)) {
                throw new IllegalArgumentException("mode must be 'texture' or 'deformed'");
            }
            final int maxDimension = McpToolArgParsers.optionalInt(
                    arguments, "maxDimension", DEFAULT_ART_MESH_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final int padding = McpToolArgParsers.optionalInt(
                    arguments, "padding", DEFAULT_ART_MESH_PADDING, 0, McpMeshRasterizer.MAX_PADDING);
            final boolean maskToMesh = McpToolArgParsers.optionalBoolean(arguments, "maskToMesh", true);
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(
                    new ArtMeshRequest(artMeshId, mode, maxDimension, padding, maskToMesh, expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(McpVisualInspectSupport.failure(failure));
        }
    }

    private ArtMeshSnapshot snapshotArtMesh(final ArtMeshRequest request) {
        try {
            final McpRenderGeometry.RenderContext before = render.context();
            McpVisualInspectSupport.verifyExpectedStateValue(request.expectedState(), before.state());

            final Drawable drawable = before.model().drawables().find(new ArtMeshId(request.artMeshId()));
            final TexturePixels pixels = drawable.texturePixels()
                    .orElseThrow(() -> new McpVisualInspectSupport.UnavailablePixels(
                            "ArtMesh '" + request.artMeshId() + "' has no readable texture pixels"));
            final float[] uvs = McpVisualInspectSupport.toFloatArray(drawable.vertexUvs());
            final int[] indices = McpVisualInspectSupport.toIntArray(drawable.indices());
            final Optional<ArtMeshTextureInput> texInput =
                    McpVisualInspectSupport.safeTextureInput(before.model(), drawable.id());
            final String resolvedId = drawable.id().value();
            final String name = McpVisualInspectSupport.safeCall(drawable::name, resolvedId);
            final String guid = McpVisualInspectSupport.safeCall(drawable::guid, null);
            final String textureSourceKind = texInput.map(i -> i.kind().name()).orElse("UNKNOWN");
            final String modelImageId = texInput.flatMap(ArtMeshTextureInput::modelImageId)
                    .map(v -> v.value())
                    .orElse(null);
            final String textureAtlasId = texInput.flatMap(ArtMeshTextureInput::textureAtlasId)
                    .map(v -> v.value())
                    .orElse(null);
            final McpMeshRasterizer.RenderMesh deformedMesh = MODE_DEFORMED.equals(request.mode())
                    ? McpVisualInspectSupport.toRenderMesh(drawable, 0, pixels, uvs, indices)
                    : null;

            final McpRenderGeometry.RenderContext after = render.context();
            if (!before.state().equals(after.state())) {
                throw new McpDomainSupport.Stale("Document, history, or pose changed during ArtMesh capture");
            }
            return new ArtMeshSnapshot(
                    request,
                    after.state(),
                    resolvedId,
                    name,
                    guid,
                    textureSourceKind,
                    modelImageId,
                    textureAtlasId,
                    pixels,
                    uvs,
                    indices,
                    deformedMesh,
                    null);
        } catch (RuntimeException failure) {
            return ArtMeshSnapshot.failed(McpVisualInspectSupport.failure(failure));
        }
    }

    private Map<String, Object> computeArtMesh(final ArtMeshSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final ArtMeshRequest request = snapshot.request();
            final McpMeshRasterizer.PixelBounds uvBounds =
                    McpMeshRasterizer.uvPixelBounds(snapshot.pixels(), snapshot.uvs());
            final BufferedImage image;
            final Map<String, Object> modelToPixel;
            if (MODE_DEFORMED.equals(request.mode())) {
                final McpMeshRasterizer.CompositeResult composite = McpMeshRasterizer.rasterizeDeformedMeshes(
                        List.of(snapshot.deformedMesh()), request.maxDimension(), request.padding(), false);
                image = composite.image();
                modelToPixel = composite.modelToPixelTransform();
            } else {
                image = McpMeshRasterizer.rasterizeArtMeshTexture(
                        snapshot.pixels(),
                        snapshot.uvs(),
                        snapshot.indices(),
                        request.maskToMesh(),
                        request.maxDimension(),
                        request.padding());
                modelToPixel = null;
            }
            final int outWidth = image.getWidth();
            final int outHeight = image.getHeight();
            final byte[] png = McpMeshRasterizer.encodePng(image, McpMeshRasterizer.MAX_PNG_BYTES);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("captureId", UUID.randomUUID().toString());
            output.put("capturedAt", Instant.now().toString());
            output.put("state", snapshot.state());
            output.put("artMeshId", snapshot.artMeshId());
            output.put("name", snapshot.name());
            output.put("guid", snapshot.guid());
            output.put("mode", request.mode());
            output.put("textureSourceKind", snapshot.textureSourceKind());
            output.put("modelImageId", snapshot.modelImageId());
            output.put("textureAtlasId", snapshot.textureAtlasId());
            output.put("sourceRasterWidth", snapshot.pixels().width());
            output.put("sourceRasterHeight", snapshot.pixels().height());
            output.put("uvPixelBounds", uvBounds.toMap());
            output.put("width", outWidth);
            output.put("height", outHeight);
            output.put("mimeType", MIME_PNG);
            output.put("byteLength", png.length);
            output.put("sha256", McpDigests.sha256Hex(png));
            output.put("renderer", RENDERER_SOFTWARE);
            output.put("pixelCoordinates", PIXEL_COORDINATES);
            output.put("modelToPixelTransform", modelToPixel);
            return McpVisualInspectSupport.envelope(output, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            return McpVisualInspectSupport.error("ENCODING_FAILED", "ArtMesh raster could not be encoded as PNG");
        } catch (RuntimeException failure) {
            return McpVisualInspectSupport.failure(failure);
        }
    }

    private McpRegisteredTool.PrepareResult<TextureAtlasRequest> prepareTextureAtlas(
            final Map<String, Object> arguments) {
        try {
            final Set<String> allowed =
                    Set.of("atlasId", "atlasIndex", "maxDimension", "showMeshBounds", "expectedState");
            if (!allowed.containsAll(arguments.keySet())) {
                throw new IllegalArgumentException(
                        "texture_atlas accepts optional atlasId, atlasIndex, maxDimension, showMeshBounds, expectedState");
            }
            final boolean hasAtlasId = arguments.containsKey("atlasId") && arguments.get("atlasId") != null;
            final boolean hasAtlasIndex = arguments.containsKey("atlasIndex") && arguments.get("atlasIndex") != null;
            if (hasAtlasId && hasAtlasIndex) {
                throw new IllegalArgumentException("Specify either atlasId or atlasIndex, not both");
            }
            final String atlasId = hasAtlasId ? McpDomainSupport.text(arguments.get("atlasId"), MAX_ID_LENGTH) : null;
            final Object atlasIndexRaw = hasAtlasIndex ? arguments.get("atlasIndex") : null;
            final int maxDimension = McpToolArgParsers.optionalInt(
                    arguments, "maxDimension", DEFAULT_ATLAS_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final boolean showMeshBounds = McpToolArgParsers.optionalBoolean(arguments, "showMeshBounds", false);
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new TextureAtlasRequest(
                    hasAtlasId, atlasId, atlasIndexRaw, maxDimension, showMeshBounds, expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(McpVisualInspectSupport.failure(failure));
        }
    }

    private TextureAtlasSnapshot snapshotTextureAtlas(final TextureAtlasRequest request) {
        try {
            final McpRenderGeometry.RenderContext before = render.context();
            McpVisualInspectSupport.verifyExpectedStateValue(request.expectedState(), before.state());

            final List<AtlasTexture> atlases = before.model().textures().textureAtlases();
            if (atlases.isEmpty()) {
                return TextureAtlasSnapshot.failed(
                        McpVisualInspectSupport.error(
                                "NO_TEXTURE_ATLAS",
                                "Model has no texture atlas; use turboism.render.art_mesh to inspect individual ArtMesh textures"));
            }
            final int resolvedIndex;
            if (request.hasAtlasId()) {
                final String targetId = request.atlasId();
                int match = -1;
                for (int i = 0; i < atlases.size(); i++) {
                    if (targetId.equals(atlases.get(i).id().value())) {
                        match = i;
                        break;
                    }
                }
                if (match < 0) {
                    throw new NoSuchElementException("Texture atlas not found: " + targetId);
                }
                resolvedIndex = match;
            } else {
                resolvedIndex = McpVisualInspectSupport.optionalBoundedIntValue(
                        request.atlasIndexRaw(), "atlasIndex", 0, 0, atlases.size() - 1);
            }
            final AtlasTexture atlas = atlases.get(resolvedIndex);
            final String atlasId = atlas.id().value();
            final String atlasName = atlas.name();
            final int declaredWidth = atlas.width();
            final int declaredHeight = atlas.height();

            final List<AtlasDrawableSnapshot> matchingDrawables = new ArrayList<>();
            TexturePixels atlasPixels = null;
            for (Drawable drawable : before.model().drawables().all()) {
                if (!McpVisualInspectSupport.matchesAtlas(before.model(), drawable, atlasId, resolvedIndex)) {
                    continue;
                }
                final String drawableId = drawable.id().value();
                matchingDrawables.add(new AtlasDrawableSnapshot(
                        drawableId,
                        McpVisualInspectSupport.safeCall(drawable::name, drawableId),
                        McpVisualInspectSupport.safeFloatSequence(drawable::vertexUvs)));
                if (atlasPixels == null) {
                    final Optional<TexturePixels> candidate = drawable.texturePixels();
                    if (candidate.isPresent()) {
                        atlasPixels = candidate.get();
                    }
                }
            }

            final String pixelSource;
            if (atlasPixels != null) {
                pixelSource = PIXEL_SOURCE_DRAWABLE_CACHE;
            } else {
                final Optional<TexturePixels> directAtlasPixels =
                        before.model().textures().atlasPixels(atlas.id());
                if (directAtlasPixels.isPresent()) {
                    atlasPixels = directAtlasPixels.get();
                    pixelSource = PIXEL_SOURCE_ATLAS_CACHE;
                } else {
                    throw new McpVisualInspectSupport.UnavailablePixels(
                            "Texture atlas '" + atlasId + "' has no readable cached pixels");
                }
            }

            final McpRenderGeometry.RenderContext after = render.context();
            if (!before.state().equals(after.state())) {
                throw new McpDomainSupport.Stale("Document, history, or pose changed during texture atlas capture");
            }
            return new TextureAtlasSnapshot(
                    request,
                    after.state(),
                    atlasId,
                    atlasName,
                    resolvedIndex,
                    atlases.size(),
                    declaredWidth,
                    declaredHeight,
                    atlasPixels,
                    pixelSource,
                    List.copyOf(matchingDrawables),
                    null);
        } catch (RuntimeException failure) {
            return TextureAtlasSnapshot.failed(McpVisualInspectSupport.failure(failure));
        }
    }

    private Map<String, Object> computeTextureAtlas(final TextureAtlasSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final TextureAtlasRequest request = snapshot.request();
            final TexturePixels atlasPixels = snapshot.atlasPixels();
            final int srcWidth = atlasPixels.width();
            final int srcHeight = atlasPixels.height();
            final int[] srcArgb = atlasPixels.argb();
            final BufferedImage image =
                    McpMeshRasterizer.scaleRaster(srcArgb, srcWidth, srcHeight, request.maxDimension());
            final int outWidth = image.getWidth();
            final int outHeight = image.getHeight();
            final double scaleX = (double) outWidth / srcWidth;
            final double scaleY = (double) outHeight / srcHeight;

            final List<Map<String, Object>> meshRows =
                    new ArrayList<>(snapshot.drawables().size());
            final List<McpMeshRasterizer.PixelBounds> overlayBoxes = new ArrayList<>();
            int overlayCounter = 0;
            for (AtlasDrawableSnapshot drawable : snapshot.drawables()) {
                final float[] uvs = drawable.uvs();
                final McpMeshRasterizer.PixelBounds uvBounds =
                        uvs.length >= 2 ? McpMeshRasterizer.uvPixelBounds(atlasPixels, uvs) : null;
                McpMeshRasterizer.PixelBounds scaledBounds = null;
                if (uvBounds != null) {
                    final int sx = Math.max(0, Math.min(outWidth - 1, (int) Math.floor(uvBounds.x() * scaleX)));
                    final int sy = Math.max(0, Math.min(outHeight - 1, (int) Math.floor(uvBounds.y() * scaleY)));
                    final int sw = Math.max(1, Math.min(outWidth - sx, (int) Math.ceil(uvBounds.width() * scaleX)));
                    final int sh = Math.max(1, Math.min(outHeight - sy, (int) Math.ceil(uvBounds.height() * scaleY)));
                    scaledBounds = new McpMeshRasterizer.PixelBounds(sx, sy, sw, sh);
                }
                final Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", drawable.id());
                row.put("name", drawable.name());
                row.put("uvPixelBounds", uvBounds == null ? null : uvBounds.toMap());
                row.put("scaledPixelBounds", scaledBounds == null ? null : scaledBounds.toMap());
                if (request.showMeshBounds() && scaledBounds != null) {
                    row.put("overlayIndex", ++overlayCounter);
                    overlayBoxes.add(scaledBounds);
                }
                meshRows.add(row);
            }
            if (request.showMeshBounds() && !overlayBoxes.isEmpty()) {
                McpMeshRasterizer.drawRectOverlays(image, overlayBoxes);
            }

            final byte[] png = McpMeshRasterizer.encodePng(image, McpMeshRasterizer.MAX_PNG_BYTES);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("captureId", UUID.randomUUID().toString());
            output.put("capturedAt", Instant.now().toString());
            output.put("state", snapshot.state());
            output.put("atlasId", snapshot.atlasId());
            output.put("atlasName", snapshot.atlasName());
            output.put("atlasIndex", snapshot.resolvedIndex());
            output.put("atlasCount", snapshot.atlasCount());
            output.put("declaredWidth", snapshot.declaredWidth());
            output.put("declaredHeight", snapshot.declaredHeight());
            output.put("sourceRasterWidth", srcWidth);
            output.put("sourceRasterHeight", srcHeight);
            output.put("width", outWidth);
            output.put("height", outHeight);
            output.put("pixelSource", snapshot.pixelSource());
            output.put("meshCount", meshRows.size());
            output.put("meshes", List.copyOf(meshRows));
            output.put("mimeType", MIME_PNG);
            output.put("byteLength", png.length);
            output.put("sha256", McpDigests.sha256Hex(png));
            output.put("renderer", RENDERER_SOFTWARE);
            output.put("pixelCoordinates", PIXEL_COORDINATES);
            return McpVisualInspectSupport.envelope(output, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            return McpVisualInspectSupport.error("ENCODING_FAILED", "Texture atlas raster could not be encoded as PNG");
        } catch (RuntimeException failure) {
            return McpVisualInspectSupport.failure(failure);
        }
    }

    private McpRegisteredTool.PrepareResult<DeformerRequest> prepareDeformer(final Map<String, Object> arguments) {
        try {
            final Set<String> allowed = Set.of(
                    "deformerId",
                    "maxDimension",
                    "padding",
                    "includeHidden",
                    "includeChildDeformers",
                    "showBounds",
                    "expectedState");
            if (!arguments.containsKey("deformerId") || !allowed.containsAll(arguments.keySet())) {
                throw new IllegalArgumentException(
                        "deformer requires deformerId and optional maxDimension, padding, includeHidden, "
                                + "includeChildDeformers, showBounds, expectedState");
            }
            final String deformerId = McpDomainSupport.text(arguments.get("deformerId"), MAX_ID_LENGTH);
            final int maxDimension = McpToolArgParsers.optionalInt(
                    arguments, "maxDimension", DEFAULT_DEFORMER_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final int padding = McpToolArgParsers.optionalInt(
                    arguments, "padding", DEFAULT_DEFORMER_PADDING, 0, McpMeshRasterizer.MAX_PADDING);
            final boolean includeHidden = McpToolArgParsers.optionalBoolean(arguments, "includeHidden", false);
            final boolean includeChildDeformers =
                    McpToolArgParsers.optionalBoolean(arguments, "includeChildDeformers", true);
            final boolean showBounds = McpToolArgParsers.optionalBoolean(arguments, "showBounds", false);
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new DeformerRequest(
                    deformerId,
                    maxDimension,
                    padding,
                    includeHidden,
                    includeChildDeformers,
                    showBounds,
                    expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(McpVisualInspectSupport.failure(failure));
        }
    }

    private DeformerSnapshot snapshotDeformer(final DeformerRequest request) {
        try {
            final McpRenderGeometry.RenderContext before = render.context();
            McpVisualInspectSupport.verifyExpectedStateValue(request.expectedState(), before.state());

            final CubismModel model = before.model();
            final Deformer root = model.deformers().find(new DeformerId(request.deformerId()));
            final String rootId = root.id().value();
            final String deformerName = McpVisualInspectSupport.safeCall(root::name, rootId);
            final String deformerKind = root instanceof WarpDeformer
                    ? "warp_deformer"
                    : root instanceof RotationDeformer ? "rotation_deformer" : "deformer";
            final Set<String> subtreeDeformers = McpVisualInspectSupport.collectDeformerSubtree(
                    model, request.deformerId(), request.includeChildDeformers());
            final List<String> childDeformerIds = subtreeDeformers.stream()
                    .filter(id -> !id.equals(request.deformerId()))
                    .toList();

            final List<McpMeshRasterizer.RenderMesh> renderMeshes = new ArrayList<>();
            int totalMatchedMeshes = 0;
            int skippedHidden = 0;
            int skippedNoPixels = 0;
            final List<Drawable> allDrawables = model.drawables().all();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
            for (int index = 0; index < allDrawables.size(); index++) {
                final Drawable drawable = allDrawables.get(index);
                final Optional<DeformerId> parent =
                        McpVisualInspectSupport.safeCall(drawable::parentDeformerId, Optional.empty());
                if (parent.isEmpty() || !subtreeDeformers.contains(parent.get().value())) {
                    continue;
                }
                totalMatchedMeshes++;
                final boolean visible = McpVisualInspectSupport.safeCall(
                        drawable::visibleInHierarchy, McpVisualInspectSupport.safeCall(drawable::visible, true));
                final float opacity = McpVisualInspectSupport.safeCall(drawable::getOpacity, 1.0F);
                if (!request.includeHidden() && (!visible || opacity <= 0.0F)) {
                    skippedHidden++;
                    continue;
                }
                final Optional<TexturePixels> pixels = textureBatch.pixelsOf(drawable);
                if (pixels.isEmpty()) {
                    skippedNoPixels++;
                    continue;
                }
                final float[] uvs = McpVisualInspectSupport.toFloatArray(drawable.vertexUvs());
                final int[] indices = McpVisualInspectSupport.toIntArray(drawable.indices());
                renderMeshes.add(McpVisualInspectSupport.toRenderMesh(drawable, index, pixels.get(), uvs, indices));
            }

            if (totalMatchedMeshes == 0) {
                return DeformerSnapshot.failed(McpVisualInspectSupport.error(
                        "NO_MESHES_UNDER_DEFORMER",
                        "Deformer '" + request.deformerId() + "' has no ArtMeshes in the requested scope"));
            }
            if (renderMeshes.isEmpty()) {
                return DeformerSnapshot.failed(McpVisualInspectSupport.error(
                        "NO_VISIBLE_MESHES",
                        "No renderable ArtMeshes under deformer '"
                                + request.deformerId()
                                + "' (matched="
                                + totalMatchedMeshes
                                + ", skippedHidden="
                                + skippedHidden
                                + ", skippedNoPixels="
                                + skippedNoPixels
                                + "); pass includeHidden=true to include hidden meshes"));
            }

            final McpRenderGeometry.RenderContext after = render.context();
            if (!before.state().equals(after.state())) {
                throw new McpDomainSupport.Stale("Document, history, or pose changed during deformer capture");
            }
            return new DeformerSnapshot(
                    request,
                    after.state(),
                    after.parameters(),
                    rootId,
                    deformerName,
                    deformerKind,
                    childDeformerIds,
                    totalMatchedMeshes,
                    skippedHidden,
                    skippedNoPixels,
                    List.copyOf(renderMeshes),
                    null);
        } catch (RuntimeException failure) {
            return DeformerSnapshot.failed(McpVisualInspectSupport.failure(failure));
        }
    }

    private Map<String, Object> computeDeformer(final DeformerSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final DeformerRequest request = snapshot.request();
            final List<McpMeshRasterizer.RenderMesh> sorted = new ArrayList<>(snapshot.renderMeshes());
            sorted.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                    .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));

            final McpMeshRasterizer.CompositeResult composite = McpMeshRasterizer.rasterizeDeformedMeshes(
                    sorted, request.maxDimension(), request.padding(), request.showBounds());
            final BufferedImage image = composite.image();
            final int outWidth = image.getWidth();
            final int outHeight = image.getHeight();
            final byte[] png = McpMeshRasterizer.encodePng(image, McpMeshRasterizer.MAX_PNG_BYTES);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("captureId", UUID.randomUUID().toString());
            output.put("capturedAt", Instant.now().toString());
            output.put("state", snapshot.state());
            output.put("parameters", snapshot.parameters());
            output.put("deformerId", snapshot.deformerId());
            output.put("deformerName", snapshot.deformerName());
            output.put("deformerKind", snapshot.deformerKind());
            output.put("includeChildDeformers", request.includeChildDeformers());
            output.put("includeHidden", request.includeHidden());
            output.put("childDeformerIds", snapshot.childDeformerIds());
            output.put("matchedMeshCount", snapshot.totalMatchedMeshes());
            output.put("renderedMeshCount", composite.meshes().size());
            output.put("skippedHiddenCount", snapshot.skippedHidden());
            output.put("skippedNoPixelsCount", snapshot.skippedNoPixels());
            output.put(
                    "meshes",
                    composite.meshes().stream()
                            .map(McpMeshRasterizer.RenderedMeshInfo::toMap)
                            .toList());
            output.put("width", outWidth);
            output.put("height", outHeight);
            output.put("mimeType", MIME_PNG);
            output.put("byteLength", png.length);
            output.put("sha256", McpDigests.sha256Hex(png));
            output.put("renderer", RENDERER_SOFTWARE);
            output.put("pixelCoordinates", PIXEL_COORDINATES);
            output.put("modelToPixelTransform", composite.modelToPixelTransform());
            return McpVisualInspectSupport.envelope(output, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            return McpVisualInspectSupport.error("ENCODING_FAILED", "Deformer composite could not be encoded as PNG");
        } catch (RuntimeException failure) {
            return McpVisualInspectSupport.failure(failure);
        }
    }

    private McpRegisteredTool.PrepareResult<InspectRequest> prepareInspect(final Map<String, Object> arguments) {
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
            final McpMeshRasterizer.InspectOverlays overlays =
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

    private InspectSnapshot snapshotInspect(final InspectRequest request) {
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

            final List<McpMeshRasterizer.InspectMesh> inspectMeshes = new ArrayList<>();
            final Map<String, McpMeshRasterizer.RenderMesh> extraMaskMeshes = new LinkedHashMap<>();
            int matchedMeshCount = 0;
            int skippedHidden = 0;
            int skippedNoPixels = 0;
            final boolean needRest = request.overlays().strain();
            final boolean allowPixelLess = request.overlays().wireframe()
                    || request.overlays().strain()
                    || request.overlays().hasWeightOverlays();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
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
                inspectMeshes.add(new McpMeshRasterizer.InspectMesh(renderMesh, parentPartId, restPositions, isTarget));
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

            final List<McpMeshRasterizer.DeformerOverlayNode> deformerNodes =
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
                    final McpMeshRasterizer.InspectOverlays ov = resolvedRequest.overlays();
                    resolvedRequest = resolvedRequest.withOverlays(new McpMeshRasterizer.InspectOverlays(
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

    private Map<String, Object> computeInspect(final InspectSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final InspectRequest request = snapshot.request();
            final List<McpMeshRasterizer.InspectMesh> sorted = new ArrayList<>(snapshot.meshes());
            sorted.sort(Comparator.comparingInt(
                            (McpMeshRasterizer.InspectMesh m) -> m.renderMesh().drawOrder())
                    .thenComparingInt(m -> m.renderMesh().stableOrder()));

            final McpMeshRasterizer.InspectResult result = McpMeshRasterizer.rasterizeFullModelInspect(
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
                final McpMeshRasterizer.InspectOverlays ov = request.overlays();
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

    private McpRegisteredTool.PrepareResult<PickRequest> preparePick(final Map<String, Object> arguments) {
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
            final List<McpMeshRasterizer.PickQueryPoint> points =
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

    private PickSnapshot snapshotPick(final PickRequest request) {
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

            final List<McpMeshRasterizer.PickMesh> pickMeshes = new ArrayList<>();
            final Map<String, McpMeshRasterizer.PickMesh> extraMaskMeshes = new LinkedHashMap<>();
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model);
            final List<McpMeshRasterizer.PickQueryPoint> queryPoints = request.points();
            final McpMeshRasterizer.ViewTransform transform = request.transform();
            final double radiusModel = request.radiusModel();
            final double[] queryModelX = new double[queryPoints.size()];
            final double[] queryModelY = new double[queryPoints.size()];
            for (int q = 0; q < queryPoints.size(); q++) {
                final McpMeshRasterizer.PickQueryPoint query = queryPoints.get(q);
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
                                    new McpMeshRasterizer.PickMesh(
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
                pickMeshes.add(new McpMeshRasterizer.PickMesh(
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

            final Map<String, McpMeshRasterizer.ChainNode> deformerNodes = new HashMap<>();
            final Map<String, String> deformerParents = new HashMap<>();
            for (Deformer deformer :
                    McpVisualInspectSupport.safeCall(() -> model.deformers().all(), List.<Deformer>of())) {
                final String id = deformer.id().value();
                final String kind = deformer instanceof WarpDeformer
                        ? "warp_deformer"
                        : deformer instanceof RotationDeformer ? "rotation_deformer" : "deformer";
                deformerNodes.put(
                        id,
                        new McpMeshRasterizer.ChainNode(
                                id, McpVisualInspectSupport.safeCall(deformer::name, id), kind));
                McpVisualInspectSupport.safeCall(deformer::parentDeformerId, Optional.<DeformerId>empty())
                        .ifPresent(parent -> deformerParents.put(id, parent.value()));
            }

            final Map<String, McpMeshRasterizer.ChainNode> partNodes = new HashMap<>();
            final Map<String, String> partParents = new HashMap<>();
            for (Part part :
                    McpVisualInspectSupport.safeCall(() -> model.parts().all(), List.<Part>of())) {
                final String id = part.id().value();
                partNodes.put(
                        id,
                        new McpMeshRasterizer.ChainNode(id, McpVisualInspectSupport.safeCall(part::name, id), null));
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

    private Map<String, Object> computePick(final PickSnapshot snapshot) {
        if (snapshot.error() != null) {
            return snapshot.error();
        }
        try {
            final PickRequest request = snapshot.request();
            final List<McpMeshRasterizer.PickPointResult> results = McpMeshRasterizer.pickPoints(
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
                            .map(McpMeshRasterizer.PickPointResult::toMap)
                            .toList());
            return McpVisualInspectSupport.envelope(output, null);
        } catch (RuntimeException failure) {
            return McpVisualInspectSupport.failure(failure);
        }
    }

    record ArtMeshRequest(
            String artMeshId, String mode, int maxDimension, int padding, boolean maskToMesh, Object expectedState) {}

    record ArtMeshSnapshot(
            ArtMeshRequest request,
            Map<String, Object> state,
            String artMeshId,
            String name,
            String guid,
            String textureSourceKind,
            String modelImageId,
            String textureAtlasId,
            TexturePixels pixels,
            float[] uvs,
            int[] indices,
            McpMeshRasterizer.RenderMesh deformedMesh,
            Map<String, Object> error) {
        static ArtMeshSnapshot failed(final Map<String, Object> error) {
            return new ArtMeshSnapshot(null, null, null, null, null, null, null, null, null, null, null, null, error);
        }
    }

    record TextureAtlasRequest(
            boolean hasAtlasId,
            String atlasId,
            Object atlasIndexRaw,
            int maxDimension,
            boolean showMeshBounds,
            Object expectedState) {}

    record AtlasDrawableSnapshot(String id, String name, float[] uvs) {}

    record TextureAtlasSnapshot(
            TextureAtlasRequest request,
            Map<String, Object> state,
            String atlasId,
            String atlasName,
            int resolvedIndex,
            int atlasCount,
            int declaredWidth,
            int declaredHeight,
            TexturePixels atlasPixels,
            String pixelSource,
            List<AtlasDrawableSnapshot> drawables,
            Map<String, Object> error) {
        static TextureAtlasSnapshot failed(final Map<String, Object> error) {
            return new TextureAtlasSnapshot(null, null, null, null, 0, 0, 0, 0, null, null, List.of(), error);
        }
    }

    record DeformerRequest(
            String deformerId,
            int maxDimension,
            int padding,
            boolean includeHidden,
            boolean includeChildDeformers,
            boolean showBounds,
            Object expectedState) {}

    record DeformerSnapshot(
            DeformerRequest request,
            Map<String, Object> state,
            List<Map<String, Object>> parameters,
            String deformerId,
            String deformerName,
            String deformerKind,
            List<String> childDeformerIds,
            int totalMatchedMeshes,
            int skippedHidden,
            int skippedNoPixels,
            List<McpMeshRasterizer.RenderMesh> renderMeshes,
            Map<String, Object> error) {
        static DeformerSnapshot failed(final Map<String, Object> error) {
            return new DeformerSnapshot(null, null, null, null, null, null, List.of(), 0, 0, 0, List.of(), error);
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
            McpMeshRasterizer.InspectOverlays overlays,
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

        InspectRequest withOverlays(final McpMeshRasterizer.InspectOverlays updated) {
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
            List<McpMeshRasterizer.InspectMesh> meshes,
            List<McpMeshRasterizer.RenderArtPath> artPaths,
            Map<String, McpMeshRasterizer.RenderMesh> extraMaskMeshes,
            List<McpMeshRasterizer.DeformerOverlayNode> deformers,
            McpWeightOverlayRenderer.WeightSnapshot weightSnapshot,
            Map<String, Object> error) {
        static InspectSnapshot failed(final Map<String, Object> error) {
            return new InspectSnapshot(
                    null, null, null, null, List.of(), List.of(), List.of(), 0, 0, 0, List.of(), List.of(), Map.of(),
                    List.of(), null, error);
        }
    }

    record PickRequest(
            List<McpMeshRasterizer.PickQueryPoint> points,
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
            List<McpMeshRasterizer.PickMesh> meshes,
            Map<String, McpMeshRasterizer.PickMesh> extraMaskMeshes,
            Set<String> targetArtMeshIds,
            int evaluatedMeshCount,
            Map<String, McpMeshRasterizer.ChainNode> deformerNodes,
            Map<String, String> deformerParents,
            Map<String, McpMeshRasterizer.ChainNode> partNodes,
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

    static McpMeshRasterizer.InspectOverlays parseOverlays(final Object raw) {
        return McpVisualInspectSupport.parseOverlays(raw);
    }

    static List<String> optionalIdList(final Map<String, Object> arguments, final String key, final int maxItems) {
        return McpVisualInspectSupport.optionalIdList(arguments, key, maxItems);
    }
}
