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
                McpRegisteredTool.typed(
                        McpVisualInspectSchemas.artMeshDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        support,
                        execution,
                        this::renderArtMesh),
                McpRegisteredTool.typed(
                        McpVisualInspectSchemas.textureAtlasDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        support,
                        execution,
                        this::renderTextureAtlas),
                McpRegisteredTool.typed(
                        McpVisualInspectSchemas.deformerDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        support,
                        execution,
                        this::renderDeformer)));
    }

    private Map<String, Object> renderArtMesh(final Map<String, Object> arguments) {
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

            final McpRenderDomain.Context before = render.context();
            verifyExpectedState(arguments, before.state());

            final Drawable drawable = before.model().drawables().find(new ArtMeshId(artMeshId));
            final TexturePixels pixels = drawable.texturePixels()
                    .orElseThrow(
                            () -> new UnavailablePixels("ArtMesh '" + artMeshId + "' has no readable texture pixels"));
            final float[] uvs = toFloatArray(drawable.vertexUvs());
            final int[] indices = toIntArray(drawable.indices());
            final McpMeshRasterizer.PixelBounds uvBounds = McpMeshRasterizer.uvPixelBounds(pixels, uvs);
            final Optional<ArtMeshTextureInput> texInput = safeTextureInput(before.model(), drawable.id());

            final BufferedImage image;
            final Map<String, Object> modelToPixel;
            if (MODE_DEFORMED.equals(mode)) {
                final McpMeshRasterizer.RenderMesh mesh = toRenderMesh(drawable, 0, pixels, uvs, indices);
                final McpMeshRasterizer.CompositeResult composite =
                        McpMeshRasterizer.rasterizeDeformedMeshes(List.of(mesh), maxDimension, padding, false);
                image = composite.image();
                modelToPixel = composite.modelToPixelTransform();
            } else {
                image = McpMeshRasterizer.rasterizeArtMeshTexture(
                        pixels, uvs, indices, maskToMesh, maxDimension, padding);
                modelToPixel = null;
            }

            final McpRenderDomain.Context after = render.context();
            if (!before.state().equals(after.state())) {
                image.flush();
                throw new StaleState("Document, history, or pose changed during ArtMesh capture");
            }
            final int outWidth = image.getWidth();
            final int outHeight = image.getHeight();
            final byte[] png = McpMeshRasterizer.encodePng(image, McpMeshRasterizer.MAX_PNG_BYTES);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("captureId", UUID.randomUUID().toString());
            output.put("capturedAt", Instant.now().toString());
            output.put("state", after.state());
            output.put("artMeshId", drawable.id().value());
            output.put("name", safeCall(drawable::name, drawable.id().value()));
            output.put("guid", safeCall(drawable::guid, null));
            output.put("mode", mode);
            output.put("textureSourceKind", texInput.map(i -> i.kind().name()).orElse("UNKNOWN"));
            output.put(
                    "modelImageId",
                    texInput.flatMap(ArtMeshTextureInput::modelImageId)
                            .map(v -> v.value())
                            .orElse(null));
            output.put(
                    "textureAtlasId",
                    texInput.flatMap(ArtMeshTextureInput::textureAtlasId)
                            .map(v -> v.value())
                            .orElse(null));
            output.put("sourceRasterWidth", pixels.width());
            output.put("sourceRasterHeight", pixels.height());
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

    private Map<String, Object> renderTextureAtlas(final Map<String, Object> arguments) {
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
            final int maxDimension = optionalBoundedInt(
                    arguments, "maxDimension", DEFAULT_ATLAS_MAX_DIM, 1, McpMeshRasterizer.MAX_DIMENSION);
            final boolean showMeshBounds = optionalBoolean(arguments, "showMeshBounds", false);

            final McpRenderDomain.Context before = render.context();
            verifyExpectedState(arguments, before.state());

            final List<AtlasTexture> atlases = before.model().textures().textureAtlases();
            if (atlases.isEmpty()) {
                return error(
                        "NO_TEXTURE_ATLAS",
                        "Model has no texture atlas; use turboism.render.art_mesh to inspect individual ArtMesh textures");
            }
            final int resolvedIndex;
            if (hasAtlasId) {
                final String targetId = McpDomainSupport.text(arguments.get("atlasId"), MAX_ID_LENGTH);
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
                resolvedIndex = optionalBoundedInt(arguments, "atlasIndex", 0, 0, atlases.size() - 1);
            }
            final AtlasTexture atlas = atlases.get(resolvedIndex);
            final String atlasId = atlas.id().value();

            final List<Drawable> matchingDrawables = new ArrayList<>();
            TexturePixels atlasPixels = null;
            for (Drawable drawable : before.model().drawables().all()) {
                if (!matchesAtlas(before.model(), drawable, atlasId, resolvedIndex)) {
                    continue;
                }
                matchingDrawables.add(drawable);
                if (atlasPixels == null) {
                    final Optional<TexturePixels> candidate = drawable.texturePixels();
                    if (candidate.isPresent()) {
                        atlasPixels = candidate.get();
                    }
                }
            }

            final int srcWidth;
            final int srcHeight;
            final int[] srcArgb;
            final String pixelSource;
            if (atlasPixels != null) {
                srcWidth = atlasPixels.width();
                srcHeight = atlasPixels.height();
                srcArgb = atlasPixels.argb();
                pixelSource = PIXEL_SOURCE_DRAWABLE_CACHE;
            } else {
                final Optional<TexturePixels> directAtlasPixels =
                        before.model().textures().atlasPixels(atlas.id());
                if (directAtlasPixels.isPresent()) {
                    atlasPixels = directAtlasPixels.get();
                    srcWidth = atlasPixels.width();
                    srcHeight = atlasPixels.height();
                    srcArgb = atlasPixels.argb();
                    pixelSource = PIXEL_SOURCE_ATLAS_CACHE;
                } else {
                    throw new UnavailablePixels("Texture atlas '" + atlasId + "' has no readable cached pixels");
                }
            }

            final BufferedImage image = McpMeshRasterizer.scaleRaster(srcArgb, srcWidth, srcHeight, maxDimension);
            final int outWidth = image.getWidth();
            final int outHeight = image.getHeight();
            final double scaleX = (double) outWidth / srcWidth;
            final double scaleY = (double) outHeight / srcHeight;

            final List<Map<String, Object>> meshRows = new ArrayList<>(matchingDrawables.size());
            final List<McpMeshRasterizer.PixelBounds> overlayBoxes = new ArrayList<>();
            int overlayCounter = 0;
            for (Drawable drawable : matchingDrawables) {
                final float[] uvs = safeFloatSequence(drawable::vertexUvs);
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
                row.put("id", drawable.id().value());
                row.put("name", safeCall(drawable::name, drawable.id().value()));
                row.put("uvPixelBounds", uvBounds == null ? null : uvBounds.toMap());
                row.put("scaledPixelBounds", scaledBounds == null ? null : scaledBounds.toMap());
                if (showMeshBounds && scaledBounds != null) {
                    row.put("overlayIndex", ++overlayCounter);
                    overlayBoxes.add(scaledBounds);
                }
                meshRows.add(row);
            }
            if (showMeshBounds && !overlayBoxes.isEmpty()) {
                McpMeshRasterizer.drawRectOverlays(image, overlayBoxes);
            }

            final McpRenderDomain.Context after = render.context();
            if (!before.state().equals(after.state())) {
                image.flush();
                throw new StaleState("Document, history, or pose changed during texture atlas capture");
            }
            final byte[] png = McpMeshRasterizer.encodePng(image, McpMeshRasterizer.MAX_PNG_BYTES);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("captureId", UUID.randomUUID().toString());
            output.put("capturedAt", Instant.now().toString());
            output.put("state", after.state());
            output.put("atlasId", atlasId);
            output.put("atlasName", atlas.name());
            output.put("atlasIndex", resolvedIndex);
            output.put("atlasCount", atlases.size());
            output.put("declaredWidth", atlas.width());
            output.put("declaredHeight", atlas.height());
            output.put("sourceRasterWidth", srcWidth);
            output.put("sourceRasterHeight", srcHeight);
            output.put("width", outWidth);
            output.put("height", outHeight);
            output.put("pixelSource", pixelSource);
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

    private Map<String, Object> renderDeformer(final Map<String, Object> arguments) {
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

            final McpRenderDomain.Context before = render.context();
            verifyExpectedState(arguments, before.state());

            final CubismModel model = before.model();
            final Deformer root = model.deformers().find(new DeformerId(deformerId));
            final Set<String> subtreeDeformers = collectDeformerSubtree(model, deformerId, includeChildDeformers);
            final List<String> childDeformerIds = subtreeDeformers.stream()
                    .filter(id -> !id.equals(deformerId))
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
                if (!includeHidden && (!visible || opacity <= 0.0F)) {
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
                return error(
                        "NO_MESHES_UNDER_DEFORMER",
                        "Deformer '" + deformerId + "' has no ArtMeshes in the requested scope");
            }
            if (renderMeshes.isEmpty()) {
                return error(
                        "NO_VISIBLE_MESHES",
                        "No renderable ArtMeshes under deformer '"
                                + deformerId
                                + "' (matched="
                                + totalMatchedMeshes
                                + ", skippedHidden="
                                + skippedHidden
                                + ", skippedNoPixels="
                                + skippedNoPixels
                                + "); pass includeHidden=true to include hidden meshes");
            }

            renderMeshes.sort(Comparator.comparingInt(McpMeshRasterizer.RenderMesh::drawOrder)
                    .thenComparingInt(McpMeshRasterizer.RenderMesh::stableOrder));

            final McpMeshRasterizer.CompositeResult composite =
                    McpMeshRasterizer.rasterizeDeformedMeshes(renderMeshes, maxDimension, padding, showBounds);
            final BufferedImage image = composite.image();

            final McpRenderDomain.Context after = render.context();
            if (!before.state().equals(after.state())) {
                image.flush();
                throw new StaleState("Document, history, or pose changed during deformer capture");
            }
            final int outWidth = image.getWidth();
            final int outHeight = image.getHeight();
            final byte[] png = McpMeshRasterizer.encodePng(image, McpMeshRasterizer.MAX_PNG_BYTES);

            final String deformerKind = root instanceof WarpDeformer
                    ? "warp_deformer"
                    : root instanceof RotationDeformer ? "rotation_deformer" : "deformer";
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("captureId", UUID.randomUUID().toString());
            output.put("capturedAt", Instant.now().toString());
            output.put("state", after.state());
            output.put("parameters", after.parameters());
            output.put("deformerId", root.id().value());
            output.put("deformerName", safeCall(root::name, root.id().value()));
            output.put("deformerKind", deformerKind);
            output.put("includeChildDeformers", includeChildDeformers);
            output.put("includeHidden", includeHidden);
            output.put("childDeformerIds", childDeformerIds);
            output.put("matchedMeshCount", totalMatchedMeshes);
            output.put("renderedMeshCount", composite.meshes().size());
            output.put("skippedHiddenCount", skippedHidden);
            output.put("skippedNoPixelsCount", skippedNoPixels);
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

    private static void verifyExpectedState(final Map<String, Object> arguments, final Map<String, Object> actual) {
        if (arguments.containsKey("expectedState") && arguments.get("expectedState") != null) {
            McpRenderDomain.requireExpected(arguments.get("expectedState"), actual);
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
        final Object raw = arguments.get(key);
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
