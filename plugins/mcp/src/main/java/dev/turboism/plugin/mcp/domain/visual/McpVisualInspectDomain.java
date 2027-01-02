package dev.turboism.plugin.mcp.domain.visual;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpRenderGeometry;
import dev.turboism.plugin.mcp.geometry.McpTexturePixelBatch;
import dev.turboism.plugin.mcp.geometry.raster.McpMeshRasterizer;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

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
    static final int DEFAULT_MAX_HITS_PER_RECT = 32;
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

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final McpRenderDomain render;
    private final McpCaptureStore captureStore;
    private final McpVisualInspectFullHandler fullHandler;
    private final McpVisualInspectPickHandler pickHandler;

    /**
     * Creates a new {@code McpVisualInspectDomain} instance.
     *
     * @param cubism the cubism facade
     * @param execution the execution
     * @param render the render
     */
    public McpVisualInspectDomain(
            final CubismFacade cubism, final McpExecutionBridge execution, final McpRenderDomain render) {
        this(cubism, execution, render, new McpCaptureStore());
    }

    /**
     * Creates a new {@code McpVisualInspectDomain} instance with a shared capture store.
     *
     * @param cubism the cubism facade
     * @param execution the execution
     * @param render the render
     * @param captureStore the session-scoped capture store
     */
    public McpVisualInspectDomain(
            final CubismFacade cubism,
            final McpExecutionBridge execution,
            final McpRenderDomain render,
            final McpCaptureStore captureStore) {
        this.cubism = cubism;
        this.execution = Objects.requireNonNull(execution, "execution");
        this.render = Objects.requireNonNull(render, "render");
        this.captureStore = Objects.requireNonNull(captureStore, "captureStore");
        this.fullHandler = new McpVisualInspectFullHandler(this.render, this.captureStore);
        this.pickHandler = new McpVisualInspectPickHandler(this.cubism, this.render);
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
                        fullHandler::prepareInspect,
                        fullHandler::snapshotInspect,
                        fullHandler::computeInspect),
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.pickDefinition(),
                        McpOperationEffect.READ,
                        true,
                        support,
                        execution,
                        pickHandler::preparePick,
                        pickHandler::snapshotPick,
                        pickHandler::computePick)));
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
            final McpTexturePixelBatch textureBatch = new McpTexturePixelBatch(model, allDrawables);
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

    static boolean intersectsAnyPickPoint(
            final double[] aabb, final double[] queryModelX, final double[] queryModelY, final double radiusModel) {
        return McpVisualInspectPickHandler.intersectsAnyPickPoint(aabb, queryModelX, queryModelY, radiusModel);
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

    static List<String> optionalIdList(final Map<String, Object> arguments, final String key, final int maxItems) {
        return McpVisualInspectSupport.optionalIdList(arguments, key, maxItems);
    }
}
