package dev.turboism.plugin.mcp;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.json.Json;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.Deque;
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

/**
 * Read-only visual inspection MCP domain for ArtMesh textures, texture atlas pages, and
 * current-keyframe deformer subtrees.
 *
 * <p>Never mutates visibility, parameters, selection, or Undo history.</p>
 */
final class McpVisualInspectDomain {

    static final String ART_MESH = "turboism.render.art_mesh";
    static final String TEXTURE_ATLAS = "turboism.render.texture_atlas";
    static final String DEFORMER = "turboism.render.deformer";

    private static final int DEFAULT_ART_MESH_MAX_DIM = 512;
    private static final int DEFAULT_ATLAS_MAX_DIM = 1024;
    private static final int DEFAULT_DEFORMER_MAX_DIM = 512;
    private static final int DEFAULT_ART_MESH_PADDING = 8;
    private static final int DEFAULT_DEFORMER_PADDING = 16;
    private static final int MAX_ID_LENGTH = 4096;
    private static final String MODE_TEXTURE = "texture";
    private static final String MODE_DEFORMED = "deformed";
    private static final String MIME_PNG = "image/png";
    private static final String PIXEL_COORDINATES = "origin-top-left,x-right,y-down";
    private static final String RENDERER_SOFTWARE = "software.mesh_rasterizer";
    private static final String PIXEL_SOURCE_DRAWABLE_CACHE = "drawable.texturePixels";
    private static final String PIXEL_SOURCE_ATLAS_CACHE = "textureAtlas.cachedImage";
    private static final String PIXEL_SOURCE_MOC_EXPORT = "model.exportMoc";

    private final McpExecutionBridge execution;
    private final McpRenderDomain render;

    McpVisualInspectDomain(
            final CubismFacade ignoredCubism, final McpExecutionBridge execution, final McpRenderDomain render) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.render = Objects.requireNonNull(render, "render");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        final McpVersionSupport support = McpVersionSupport.exact(
                "cubism.editor-model.objects.read",
                versions,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "art_mesh",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only ArtMesh texture or deformed-pose software rasterization via Drawable.texturePixels."),
                        McpVersionSupport.OperationSupport.available(
                                "texture_atlas",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only texture atlas image projection from admitted drawable texture rasters."),
                        McpVersionSupport.OperationSupport.available(
                                "deformer",
                                McpOperationEffect.READ,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                versions,
                                "Read-only current-keyframe software composite of all ArtMeshes under a Deformer subtree.")));
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.artMeshDefinition(),
                        McpOperationEffect.READ,
                        false,
                        support,
                        execution,
                        this::prepareArtMesh,
                        this::snapshotArtMesh,
                        this::computeArtMesh),
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.textureAtlasDefinition(),
                        McpOperationEffect.READ,
                        false,
                        support,
                        execution,
                        this::prepareTextureAtlas,
                        this::snapshotTextureAtlas,
                        this::computeTextureAtlas),
                McpRegisteredTool.typedUiSnapshot(
                        McpVisualInspectSchemas.deformerDefinition(),
                        McpOperationEffect.READ,
                        false,
                        support,
                        execution,
                        this::prepareDeformer,
                        this::snapshotDeformer,
                        this::computeDeformer)));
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
            final int maxDimension = optionalBoundedInt(
                    arguments, "maxDimension", DEFAULT_ART_MESH_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final int padding = optionalBoundedInt(
                    arguments, "padding", DEFAULT_ART_MESH_PADDING, 0, McpMeshRasterizer.MAX_PADDING);
            final boolean maskToMesh = optionalBoolean(arguments, "maskToMesh", true);
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(
                    new ArtMeshRequest(artMeshId, mode, maxDimension, padding, maskToMesh, expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(failure(failure));
        }
    }

    private ArtMeshSnapshot snapshotArtMesh(final ArtMeshRequest request) {
        try {
            final McpRenderDomain.Context before = render.context();
            verifyExpectedStateValue(request.expectedState(), before.state());

            final Drawable drawable = before.model().drawables().find(new ArtMeshId(request.artMeshId()));
            final TexturePixels pixels = drawable.texturePixels()
                    .orElseThrow(() -> new UnavailablePixels(
                            "ArtMesh '" + request.artMeshId() + "' has no readable texture pixels"));
            final float[] uvs = toFloatArray(drawable.vertexUvs());
            final int[] indices = toIntArray(drawable.indices());
            final Optional<ArtMeshTextureInput> texInput = safeTextureInput(before.model(), drawable.id());
            final String resolvedId = drawable.id().value();
            final String name = safeCall(drawable::name, resolvedId);
            final String guid = safeCall(drawable::guid, null);
            final String textureSourceKind = texInput.map(i -> i.kind().name()).orElse("UNKNOWN");
            final String modelImageId = texInput.flatMap(ArtMeshTextureInput::modelImageId)
                    .map(v -> v.value())
                    .orElse(null);
            final String textureAtlasId = texInput.flatMap(ArtMeshTextureInput::textureAtlasId)
                    .map(v -> v.value())
                    .orElse(null);
            final McpMeshRasterizer.RenderMesh deformedMesh =
                    MODE_DEFORMED.equals(request.mode()) ? toRenderMesh(drawable, 0, pixels, uvs, indices) : null;

            final McpRenderDomain.Context after = render.context();
            if (!before.state().equals(after.state())) {
                throw new StaleState("Document, history, or pose changed during ArtMesh capture");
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
            return ArtMeshSnapshot.failed(failure(failure));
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
            return envelope(output, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            return error("ENCODING_FAILED", "ArtMesh raster could not be encoded as PNG");
        } catch (RuntimeException failure) {
            return failure(failure);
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
            final int maxDimension = optionalBoundedInt(
                    arguments, "maxDimension", DEFAULT_ATLAS_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final boolean showMeshBounds = optionalBoolean(arguments, "showMeshBounds", false);
            final Object expectedState = arguments.get("expectedState");
            return new McpRegisteredTool.PrepareResult.Ready<>(new TextureAtlasRequest(
                    hasAtlasId, atlasId, atlasIndexRaw, maxDimension, showMeshBounds, expectedState));
        } catch (RuntimeException failure) {
            return new McpRegisteredTool.PrepareResult.Complete<>(failure(failure));
        }
    }

    private TextureAtlasSnapshot snapshotTextureAtlas(final TextureAtlasRequest request) {
        try {
            final McpRenderDomain.Context before = render.context();
            verifyExpectedStateValue(request.expectedState(), before.state());

            final List<AtlasTexture> atlases = before.model().textures().textureAtlases();
            if (atlases.isEmpty()) {
                return TextureAtlasSnapshot.failed(
                        error(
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
                resolvedIndex =
                        optionalBoundedIntValue(request.atlasIndexRaw(), "atlasIndex", 0, 0, atlases.size() - 1);
            }
            final AtlasTexture atlas = atlases.get(resolvedIndex);
            final String atlasId = atlas.id().value();
            final String atlasName = atlas.name();
            final int declaredWidth = atlas.width();
            final int declaredHeight = atlas.height();

            final List<AtlasDrawableSnapshot> matchingDrawables = new ArrayList<>();
            TexturePixels atlasPixels = null;
            for (Drawable drawable : before.model().drawables().all()) {
                if (!matchesAtlas(before.model(), drawable, atlasId, resolvedIndex)) {
                    continue;
                }
                final String drawableId = drawable.id().value();
                matchingDrawables.add(new AtlasDrawableSnapshot(
                        drawableId, safeCall(drawable::name, drawableId), safeFloatSequence(drawable::vertexUvs)));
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
                    throw new UnavailablePixels("Texture atlas '" + atlasId + "' has no readable cached pixels");
                }
            }

            final McpRenderDomain.Context after = render.context();
            if (!before.state().equals(after.state())) {
                throw new StaleState("Document, history, or pose changed during texture atlas capture");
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
            return TextureAtlasSnapshot.failed(failure(failure));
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
            return envelope(output, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            return error("ENCODING_FAILED", "Texture atlas raster could not be encoded as PNG");
        } catch (RuntimeException failure) {
            return failure(failure);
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
            final int maxDimension = optionalBoundedInt(
                    arguments, "maxDimension", DEFAULT_DEFORMER_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final int padding = optionalBoundedInt(
                    arguments, "padding", DEFAULT_DEFORMER_PADDING, 0, McpMeshRasterizer.MAX_PADDING);
            final boolean includeHidden = optionalBoolean(arguments, "includeHidden", false);
            final boolean includeChildDeformers = optionalBoolean(arguments, "includeChildDeformers", true);
            final boolean showBounds = optionalBoolean(arguments, "showBounds", false);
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
            return new McpRegisteredTool.PrepareResult.Complete<>(failure(failure));
        }
    }

    private DeformerSnapshot snapshotDeformer(final DeformerRequest request) {
        try {
            final McpRenderDomain.Context before = render.context();
            verifyExpectedStateValue(request.expectedState(), before.state());

            final CubismModel model = before.model();
            final Deformer root = model.deformers().find(new DeformerId(request.deformerId()));
            final String rootId = root.id().value();
            final String deformerName = safeCall(root::name, rootId);
            final String deformerKind = root instanceof WarpDeformer
                    ? "warp_deformer"
                    : root instanceof RotationDeformer ? "rotation_deformer" : "deformer";
            final Set<String> subtreeDeformers =
                    collectDeformerSubtree(model, request.deformerId(), request.includeChildDeformers());
            final List<String> childDeformerIds = subtreeDeformers.stream()
                    .filter(id -> !id.equals(request.deformerId()))
                    .toList();

            final List<McpMeshRasterizer.RenderMesh> renderMeshes = new ArrayList<>();
            int totalMatchedMeshes = 0;
            int skippedHidden = 0;
            int skippedNoPixels = 0;
            final List<Drawable> allDrawables = model.drawables().all();
            for (int index = 0; index < allDrawables.size(); index++) {
                final Drawable drawable = allDrawables.get(index);
                final Optional<DeformerId> parent = safeCall(drawable::parentDeformerId, Optional.empty());
                if (parent.isEmpty() || !subtreeDeformers.contains(parent.get().value())) {
                    continue;
                }
                totalMatchedMeshes++;
                final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
                final float opacity = safeCall(drawable::getOpacity, 1.0F);
                if (!request.includeHidden() && (!visible || opacity <= 0.0F)) {
                    skippedHidden++;
                    continue;
                }
                final Optional<TexturePixels> pixels = drawable.texturePixels();
                if (pixels.isEmpty()) {
                    skippedNoPixels++;
                    continue;
                }
                final float[] uvs = toFloatArray(drawable.vertexUvs());
                final int[] indices = toIntArray(drawable.indices());
                renderMeshes.add(toRenderMesh(drawable, index, pixels.get(), uvs, indices));
            }

            if (totalMatchedMeshes == 0) {
                return DeformerSnapshot.failed(error(
                        "NO_MESHES_UNDER_DEFORMER",
                        "Deformer '" + request.deformerId() + "' has no ArtMeshes in the requested scope"));
            }
            if (renderMeshes.isEmpty()) {
                return DeformerSnapshot.failed(error(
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

            final McpRenderDomain.Context after = render.context();
            if (!before.state().equals(after.state())) {
                throw new StaleState("Document, history, or pose changed during deformer capture");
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
            return DeformerSnapshot.failed(failure(failure));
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
            return envelope(output, Base64.getEncoder().encodeToString(png));
        } catch (IOException failure) {
            return error("ENCODING_FAILED", "Deformer composite could not be encoded as PNG");
        } catch (RuntimeException failure) {
            return failure(failure);
        }
    }

    private static Set<String> collectDeformerSubtree(
            final CubismModel model, final String rootId, final boolean includeChildren) {
        final Set<String> visited = new LinkedHashSet<>();
        visited.add(rootId);
        if (!includeChildren) {
            return visited;
        }
        final Map<String, List<String>> childrenByParent = new HashMap<>();
        for (Deformer deformer : model.deformers().all()) {
            final Optional<DeformerId> parent = safeCall(deformer::parentDeformerId, Optional.empty());
            if (parent.isPresent()) {
                childrenByParent
                        .computeIfAbsent(parent.get().value(), ignored -> new ArrayList<>())
                        .add(deformer.id().value());
            }
        }
        final Deque<String> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            final String current = queue.removeFirst();
            for (String child : childrenByParent.getOrDefault(current, List.of())) {
                if (visited.add(child)) {
                    queue.addLast(child);
                }
            }
        }
        return visited;
    }

    private static boolean matchesAtlas(
            final CubismModel model, final Drawable drawable, final String atlasId, final int atlasIndex) {
        final Optional<ArtMeshTextureInput> input = safeTextureInput(model, drawable.id());
        if (input.isPresent()) {
            return input.get().kind() == ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION
                    && input.get()
                            .textureAtlasId()
                            .map(v -> atlasId.equals(v.value()))
                            .orElse(false);
        }
        return safeCall(drawable::textureIndex, -1) == atlasIndex;
    }

    private static Optional<ArtMeshTextureInput> safeTextureInput(final CubismModel model, final ArtMeshId id) {
        try {
            return model.textures().textureInput(id);
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private static McpMeshRasterizer.RenderMesh toRenderMesh(
            final Drawable drawable,
            final int stableOrder,
            final TexturePixels pixels,
            final float[] uvs,
            final int[] indices) {
        final float[] positions = toFloatArray(drawable.vertexPositions());
        final String parentId = safeCall(drawable::parentDeformerId, Optional.<DeformerId>empty())
                .map(DeformerId::value)
                .orElse(null);
        final int drawOrder = safeCall(drawable::drawOrder, 0);
        final float opacity = Math.max(0.0F, Math.min(1.0F, safeCall(drawable::getOpacity, 1.0F)));
        final boolean visible = safeCall(drawable::visibleInHierarchy, safeCall(drawable::visible, true));
        final BlendMode blendMode = safeCall(drawable::blendMode, BlendMode.NORMAL);
        final Color multiply = safeCall(drawable::multiplyColor, null);
        final Color screen = safeCall(drawable::screenColor, null);
        return new McpMeshRasterizer.RenderMesh(
                drawable.id().value(),
                safeCall(drawable::name, drawable.id().value()),
                parentId,
                drawOrder,
                stableOrder,
                opacity,
                visible,
                positions,
                uvs,
                indices,
                pixels,
                blendMode,
                multiply,
                screen);
    }

    private static void verifyExpectedStateValue(final Object expectedState, final Map<String, Object> actual) {
        if (expectedState != null) {
            McpRenderDomain.requireExpected(expectedState, actual);
        }
    }

    private static float[] toFloatArray(final FloatSequence seq) {
        final float[] out = new float[seq.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = seq.get(i);
        }
        return out;
    }

    private static float[] safeFloatSequence(final java.util.function.Supplier<FloatSequence> reader) {
        try {
            return toFloatArray(reader.get());
        } catch (RuntimeException ignored) {
            return new float[0];
        }
    }

    private static int[] toIntArray(final IntSequence seq) {
        final int[] out = new int[seq.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = seq.get(i);
        }
        return out;
    }

    private static int optionalBoundedInt(
            final Map<String, Object> arguments, final String key, final int fallback, final int min, final int max) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return fallback;
        }
        return optionalBoundedIntValue(arguments.get(key), key, fallback, min, max);
    }

    private static int optionalBoundedIntValue(
            final Object raw, final String key, final int fallback, final int min, final int max) {
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final int value;
        try {
            value = new BigDecimal(number.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException failure) {
            throw new IllegalArgumentException(key + " must be a finite integer", failure);
        }
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return value;
    }

    private static boolean optionalBoolean(
            final Map<String, Object> arguments, final String key, final boolean fallback) {
        if (!arguments.containsKey(key) || arguments.get(key) == null) {
            return fallback;
        }
        final Object raw = arguments.get(key);
        if (!(raw instanceof Boolean value)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value;
    }

    private static <T> T safeCall(final java.util.function.Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value == null ? fallback : value;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static Map<String, Object> failure(final RuntimeException failure) {
        final String code;
        if (failure instanceof NoSuchElementException) {
            code = "NOT_FOUND";
        } else if (failure instanceof UnavailablePixels) {
            code = "TEXTURE_PIXELS_UNAVAILABLE";
        } else if (failure instanceof StaleState) {
            code = "STALE_STATE";
        } else if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
            code = "PERMISSION_DENIED";
        } else if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) {
            code = "UNAVAILABLE";
        } else if (failure instanceof IllegalArgumentException) {
            code = "INVALID_ARGUMENT";
        } else {
            code = "RENDER_FAILED";
        }
        final String message = failure instanceof IllegalArgumentException
                        || failure instanceof NoSuchElementException
                        || failure instanceof UnavailablePixels
                        || failure instanceof StaleState
                ? Objects.requireNonNullElse(failure.getMessage(), code)
                : "Visual inspection failed";
        return error(code, message);
    }

    private static Map<String, Object> error(final String code, final String message) {
        return envelope(Map.of("ok", false, "error", Map.of("code", code, "message", message)), null);
    }

    private static Map<String, Object> envelope(final Map<String, Object> output, final String png) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        final List<Map<String, Object>> content = new ArrayList<>();
        content.add(Map.of("type", "text", "text", Json.stringify(safe)));
        if (png != null) {
            content.add(Map.of("type", "image", "mimeType", MIME_PNG, "data", png));
        }
        return Map.of(
                "content",
                List.copyOf(content),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(output.get("ok")));
    }

    private record ArtMeshRequest(
            String artMeshId, String mode, int maxDimension, int padding, boolean maskToMesh, Object expectedState) {}

    private record ArtMeshSnapshot(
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

    private record TextureAtlasRequest(
            boolean hasAtlasId,
            String atlasId,
            Object atlasIndexRaw,
            int maxDimension,
            boolean showMeshBounds,
            Object expectedState) {}

    private record AtlasDrawableSnapshot(String id, String name, float[] uvs) {}

    private record TextureAtlasSnapshot(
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

    private record DeformerRequest(
            String deformerId,
            int maxDimension,
            int padding,
            boolean includeHidden,
            boolean includeChildDeformers,
            boolean showBounds,
            Object expectedState) {}

    private record DeformerSnapshot(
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

    private static final class StaleState extends IllegalStateException {
        StaleState(final String message) {
            super(message);
        }
    }

    private static final class UnavailablePixels extends IllegalStateException {
        UnavailablePixels(final String message) {
            super(message);
        }
    }
}
