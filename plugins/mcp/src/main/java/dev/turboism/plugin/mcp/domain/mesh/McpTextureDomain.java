package dev.turboism.plugin.mcp.domain.mesh;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.McpTexelDensityProjection;
import dev.turboism.plugin.mcp.geometry.McpTextureProjection;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AtlasPageAppendPlan;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelImagePlacement;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.json.Json;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Bounded, typed MCP texture-library read and write domain for the active Cubism
 * model. Reads return a fresh state token together with path-free rawImages,
 * modelImageGroups, and textureAtlases metadata. Writes accept exactly one
 * typed operation per request, require an {@code expectedState} matching the
 * latest read, and demand explicit confirmation for every deletion.
 *
 * <p>Writes execute through the existing {@link McpExecutionBridge} UI-thread
 * path so the native Undo envelope owns the mutation. Receipt identity is
 * constructed before (or immediately after) the native call so a successful
 * write followed by a readback failure is reported as
 * {@code APPLIED_WITH_READBACK_WARNING}, never {@code NOT_APPLIED}. A native
 * call that throws after submission is reported as {@code OUTCOME_UNKNOWN}.
 */
public final class McpTextureDomain {

    /** Constant or field for textures read. */
    public static final String TEXTURES_READ = "turboism.textures.read";
    /** Constant or field for textures write. */
    public static final String TEXTURES_WRITE = "turboism.textures.write";

    private static final String PROVIDER_CAPABILITY_ID = "cubism.editor-model.texture.write";
    private static final List<String> READ_SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();
    private static final List<String> SUPPORTED_VERSIONS = READ_SUPPORTED_VERSIONS;

    private static final int MAX_ITEMS = 8192;
    private static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_DIMENSION = 16384;
    private static final List<Integer> ALLOWED_PREVIEW_REDUCTION_RATIOS = List.of(1, 2, 4, 8);

    private static final String OP_ADD_MODEL_IMAGE_GROUP = "add_model_image_group";
    private static final String OP_REMOVE_MODEL_IMAGE = "remove_model_image";
    private static final String OP_ADD_TEXTURE_ATLAS = "add_texture_atlas";
    private static final String OP_APPEND_TEXTURE_ATLAS_PAGES = "append_texture_atlas_pages";
    private static final String OP_RESIZE_TEXTURE_ATLAS = "resize_texture_atlas";
    private static final String OP_REMOVE_TEXTURE_ATLAS = "remove_texture_atlas";
    private static final String OP_REMOVE_RAW_IMAGE = "remove_raw_image";
    private static final String OP_REBIND_ARTMESH_TEXTURE_INPUT = "rebind_artmesh_texture_input";
    private static final String OP_SET_TEXTURE_INPUT_MODE = "set_texture_input_mode";
    private static final String OP_SET_PREVIEW_REDUCTION_RATIO = "set_preview_reduction_ratio";
    private static final String OP_GENERATE_RAW_IMAGES_FROM_ATLAS = "generate_raw_images_from_atlas";

    private final CubismFacade cubism;

    /**
     * Creates a new {@code McpTextureDomain} instance.
     *
     * @param cubism the cubism
     */
    public McpTextureDomain(final CubismFacade cubism) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
    }

    /**
     * Handles tools.
     *
     * @param execution the execution
     * @return the result
     */
    public McpToolCatalog tools(final McpExecutionBridge execution) {
        Objects.requireNonNull(execution, "execution");
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.editor-model.texture.read", READ_SUPPORTED_VERSIONS),
                        execution,
                        arguments -> call(TEXTURES_READ, arguments)),
                McpRegisteredTool.typed(
                        writeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        writeVersionSupport(),
                        execution,
                        arguments -> call(TEXTURES_WRITE, arguments))));
    }

    Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        Map<String, Object> output;
        try {
            output = switch (name) {
                case TEXTURES_READ -> readOperation(arguments);
                case TEXTURES_WRITE -> writeOperation(arguments);
                default -> failure("UNKNOWN_TOOL", "Unknown texture tool: " + name);
            };
        } catch (TextureWriteException rejected) {
            output = rejected(name, rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            if (failure instanceof SecurityException
                    || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
                output = rejected(name, "PERMISSION_DENIED", "Texture access is not permitted");
            } else if (failure instanceof UnsupportedOperationException
                    || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) {
                output = rejected(name, "TEXTURE_PROVIDER_UNAVAILABLE", "No admitted texture provider is available");
            } else if (failure instanceof IllegalArgumentException) {
                output = rejected(name, "INVALID_ARGUMENT", "Texture arguments do not match the operation contract");
            } else {
                output = rejected(name, "READ_FAILED", "Could not inspect the active texture state before writing");
            }
        }
        final boolean ok = Boolean.TRUE.equals(output.get("ok"));
        return envelope(output, !ok);
    }

    // ---- read ---------------------------------------------------------------

    private Map<String, Object> readOperation(final Map<String, Object> arguments) {
        only(
                arguments,
                "operation",
                "includeModelImages",
                "modelImageOffset",
                "modelImageLimit",
                "includeTexelDensity",
                "texelDensityReference");
        final String operation = McpToolArgParsers.requiredNonBlankString(arguments, "operation");
        if (!"list".equals(operation)) {
            return failure("INVALID_ARGUMENT", "operation must be list");
        }
        final boolean includeModelImages = McpToolArgParsers.optionalBoolean(arguments, "includeModelImages", true);
        final boolean includeTexelDensity = McpToolArgParsers.optionalBoolean(arguments, "includeTexelDensity", false);
        final McpTexelDensityProjection.ReferenceOption densityRef =
                McpTexelDensityProjection.parseReference(arguments.get("texelDensityReference"));
        final boolean paginated = arguments.containsKey("modelImageOffset") || arguments.containsKey("modelImageLimit");
        final int modelImageOffset =
                McpToolArgParsers.optionalInt(arguments, "modelImageOffset", 0, 0, Integer.MAX_VALUE);
        final int modelImageLimit =
                McpToolArgParsers.optionalInt(arguments, "modelImageLimit", MAX_ITEMS, 1, MAX_ITEMS);
        final Optional<DocumentSnapshot> document = cubism.activeDocument();
        if (document.isEmpty()) {
            return failure("NO_ACTIVE_DOCUMENT", "No active Cubism document");
        }
        final DocumentSnapshot doc = document.orElseThrow();
        if (!doc.isModelDocument()) {
            return failure("NO_ACTIVE_MODEL", "Active document is not a MODEL document");
        }
        final ModelSnapshot model = doc.model().orElseThrow();
        final CubismModel cubismModel;
        try {
            cubismModel = cubism.model().active();
        } catch (IllegalStateException failure) {
            return failure("NO_ACTIVE_MODEL", "Active Cubism model is unavailable");
        }
        final ModelTextures textures;
        try {
            textures = cubismModel.textures();
        } catch (UnsupportedOperationException failure) {
            return failure(
                    "TEXTURE_PROVIDER_UNAVAILABLE", "ModelTextures provider is unavailable on the active Cubism model");
        }
        final HistorySnapshot history;
        try {
            history = cubism.history().snapshot();
        } catch (RuntimeException failure) {
            return failure("HISTORY_UNAVAILABLE", "Could not read native Undo history snapshot");
        }
        if (history.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return failure("HISTORY_UNAVAILABLE", "Native Undo history is unavailable");
        }
        final StateSnapshot state = StateSnapshot.of(doc.documentId(), model.modelId(), history);
        final List<RawTexture> rawImages = textures.rawImages();
        final List<ModelImageGroup> groups = textures.modelImageGroups();
        final List<AtlasTexture> atlases = textures.textureAtlases();
        if (rawImages.size() > MAX_ITEMS || groups.size() > MAX_ITEMS || atlases.size() > MAX_ITEMS) {
            return failure(
                    "TEXTURE_LIST_OVERFLOW", "Texture projection exceeds the bounded item count of " + MAX_ITEMS);
        }
        long totalModelImages = 0;
        for (ModelImageGroup group : groups) {
            totalModelImages += group.modelImages().size();
            if (includeModelImages && !paginated && totalModelImages > MAX_ITEMS) {
                return failure(
                        "TEXTURE_LIST_OVERFLOW",
                        "Nested model images exceed the bounded item count of "
                                + MAX_ITEMS
                                + "; pass includeModelImages=false or modelImageOffset/modelImageLimit");
            }
        }
        final dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary densitySummary;
        if (includeTexelDensity) {
            List<dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage> editorPages = List.of();
            try {
                final var editor = cubism.textureAtlasEditorSession();
                if (editor.isAvailable() && editor.isWindowOpen()) {
                    editorPages = editor.pages();
                }
            } catch (RuntimeException ignored) {
                // Fall back to unscaled native density when editor session is unavailable.
            }
            densitySummary = McpTexelDensityProjection.analyzeModelSafe(cubismModel, editorPages, densityRef);
        } else {
            densitySummary = null;
        }
        final Map<String, McpTexelDensityProjection.ModelImageDensity> densityByImage =
                McpTexelDensityProjection.byModelImage(densitySummary);
        final List<Map<String, Object>> projectedGroups =
                projectModelImageGroups(groups, includeModelImages, modelImageOffset, modelImageLimit, densityByImage);
        final ModelTextures.TextureInputMode textureInputMode = textures.textureInputMode();
        Integer previewReductionRatio = null;
        try {
            previewReductionRatio = textures.previewReductionRatio();
        } catch (UnsupportedOperationException ignored) {
            // Provider does not expose previewReductionRatio; emit null.
        }
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", "list");
        output.put("stateToken", state.token());
        output.put("state", state.expose());
        output.put("textureInputMode", textureInputMode.name());
        output.put("previewReductionRatio", previewReductionRatio);
        output.put(
                "rawImages",
                rawImages.stream().map(McpTextureProjection::rawTexture).toList());
        output.put("modelImageGroups", projectedGroups);
        output.put(
                "textureAtlases",
                atlases.stream().map(McpTextureProjection::atlasTexture).toList());
        output.put(
                "counts",
                linked(
                        entry("rawImages", rawImages.size()),
                        entry("modelImageGroups", groups.size()),
                        entry("textureAtlases", atlases.size()),
                        entry("modelImages", totalModelImages)));
        output.put(
                "capabilities",
                linked(
                        entry("appendTextureAtlasPages", textures.supportsAppendTextureAtlasPages()),
                        entry("textureInputModeControl", textures.supportsTextureInputModeControl()),
                        entry("previewReductionRatioControl", textures.supportsPreviewReductionRatioControl()),
                        entry(
                                "generateRawImagesFromTextureAtlas",
                                textures.supportsGenerateRawImagesFromTextureAtlas())));
        if (includeTexelDensity) {
            output.put("texelDensitySummary", McpTexelDensityProjection.summaryToMap(densitySummary));
        }
        return output;
    }

    private static List<Map<String, Object>> projectModelImageGroups(
            final List<ModelImageGroup> groups,
            final boolean includeModelImages,
            final int offset,
            final int limit,
            final Map<String, McpTexelDensityProjection.ModelImageDensity> densityByImage) {
        final List<Map<String, Object>> projected = new java.util.ArrayList<>(groups.size());
        int cursor = 0;
        int emitted = 0;
        for (ModelImageGroup group : groups) {
            final List<ModelImageEntry> source = group.modelImages();
            final List<Map<String, Object>> entries;
            if (!includeModelImages || emitted >= limit) {
                entries = List.of();
            } else {
                final int groupStart = cursor;
                final int groupEnd = cursor + source.size();
                if (groupEnd <= offset) {
                    entries = List.of();
                } else {
                    final int localStart = Math.max(0, offset - groupStart);
                    final int localEnd = Math.min(source.size(), localStart + (limit - emitted));
                    entries = source.subList(localStart, localEnd).stream()
                            .map(img -> projectModelImage(
                                    img, densityByImage.get(img.id().value())))
                            .toList();
                    emitted += entries.size();
                }
            }
            cursor += source.size();
            projected.add(linked(
                    entry("groupName", group.groupName()),
                    entry("memo", group.memo()),
                    entry("modelImages", entries),
                    entry("modelImageCount", source.size())));
        }
        return List.copyOf(projected);
    }

    private static Map<String, Object> projectModelImage(
            final ModelImageEntry image, final McpTexelDensityProjection.ModelImageDensity density) {
        if (density == null) {
            return McpTextureProjection.modelImage(image);
        }
        final Map<String, Object> row = new LinkedHashMap<>(McpTextureProjection.modelImage(image));
        row.put("texelsPerCanvasUnit", density.texelsPerCanvasUnit());
        row.put("heat", density.heat());
        row.put("densityStatus", density.densityStatus().name());
        return java.util.Collections.unmodifiableMap(row);
    }

    // ---- write --------------------------------------------------------------

    private Map<String, Object> writeOperation(final Map<String, Object> arguments) {
        // Per-operation fields are validated by execute* methods; this entry
        // point only requires the shared expectedState/operation keys.
        if (!arguments.containsKey("expectedState") || !arguments.containsKey("operation")) {
            throw new IllegalArgumentException("expectedState and operation are required");
        }
        final StateSnapshot expected = StateSnapshot.fromRequired(arguments.get("expectedState"));
        final CurrentSnapshot current = readCurrentSnapshot();
        if (!current.documentId().equals(expected.documentId())
                || !current.modelId().equals(expected.modelId())) {
            return writeFailure("STALE_STATE", "Expected state targets a different document or model");
        }
        if (current.historyGeneration() != expected.historyGeneration()
                || current.historyRevision() != expected.historyRevision()) {
            return writeFailure("STALE_STATE", "Expected state generation/revision no longer matches");
        }
        final String operation = McpToolArgParsers.requiredNonBlankString(arguments, "operation");
        final Map<String, Object> preview;
        try {
            preview = switch (operation) {
                case OP_ADD_MODEL_IMAGE_GROUP -> executeAddModelImageGroup(arguments, current);
                case OP_REMOVE_MODEL_IMAGE -> executeRemoveModelImage(arguments, current);
                case OP_ADD_TEXTURE_ATLAS -> executeAddTextureAtlas(arguments, current);
                case OP_APPEND_TEXTURE_ATLAS_PAGES -> executeAppendTextureAtlasPages(arguments, current);
                case OP_RESIZE_TEXTURE_ATLAS -> executeResizeTextureAtlas(arguments, current);
                case OP_REMOVE_TEXTURE_ATLAS -> executeRemoveTextureAtlas(arguments, current);
                case OP_REMOVE_RAW_IMAGE -> executeRemoveRawImage(arguments, current);
                case OP_REBIND_ARTMESH_TEXTURE_INPUT -> executeRebindArtMeshTextureInput(arguments, current);
                case OP_SET_TEXTURE_INPUT_MODE -> executeSetTextureInputMode(arguments, current);
                case OP_SET_PREVIEW_REDUCTION_RATIO -> executeSetPreviewReductionRatio(arguments, current);
                case OP_GENERATE_RAW_IMAGES_FROM_ATLAS -> executeGenerateRawImagesFromAtlas(arguments, current);
                default ->
                    writeFailure(
                            "INVALID_ARGUMENT",
                            "operation must be one of: "
                                    + OP_ADD_MODEL_IMAGE_GROUP + ", "
                                    + OP_REMOVE_MODEL_IMAGE + ", "
                                    + OP_ADD_TEXTURE_ATLAS + ", "
                                    + OP_APPEND_TEXTURE_ATLAS_PAGES + ", "
                                    + OP_RESIZE_TEXTURE_ATLAS + ", "
                                    + OP_REMOVE_TEXTURE_ATLAS + ", "
                                    + OP_REMOVE_RAW_IMAGE + ", "
                                    + OP_REBIND_ARTMESH_TEXTURE_INPUT + ", "
                                    + OP_SET_TEXTURE_INPUT_MODE + ", "
                                    + OP_SET_PREVIEW_REDUCTION_RATIO + ", "
                                    + OP_GENERATE_RAW_IMAGES_FROM_ATLAS);
            };
        } catch (TextureWriteException rejected) {
            return writeFailure(rejected.code, rejected.getMessage());
        }
        if (!Boolean.TRUE.equals(preview.get("ok"))) return preview;
        // The preview already carries ok=true and the receipt; only need to attach
        // the outcome/post-state. If readback fails after a successful native write,
        // the previewed identity is still valid.
        final Map<String, Object> refreshed;
        try {
            final CurrentSnapshot after = readCurrentSnapshot();
            if (!after.documentId().equals(current.documentId())
                    || !after.modelId().equals(current.modelId())) {
                throw new IllegalStateException("Active model changed during readback");
            }
            refreshed = after.expose();
        } catch (RuntimeException failure) {
            final Map<String, Object> warning = new LinkedHashMap<>(preview);
            warning.put("outcome", "APPLIED_WITH_READBACK_WARNING");
            warning.put("retryable", false);
            warning.put("postState", null);
            warning.put(
                    "readbackWarning",
                    "Native write completed, but its post-state could not be read; read again before another write");
            return warning;
        }
        final Map<String, Object> ok = new LinkedHashMap<>(preview);
        ok.put("outcome", "APPLIED");
        ok.put("retryable", false);
        ok.put("postState", refreshed);
        if (OP_REBIND_ARTMESH_TEXTURE_INPUT.equals(operation)) {
            ok.put("stateToken", UUID.randomUUID().toString());
        }
        return ok;
    }

    private Map<String, Object> executeAddModelImageGroup(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "name");
        final String name = boundedString(arguments, "name", MAX_NAME_LENGTH, "name");
        if (name.isBlank()) {
            throw new TextureWriteException("INVALID_ARGUMENT", "name must not be blank");
        }
        for (ModelImageGroup existing : current.textures().modelImageGroups()) {
            if (name.equals(existing.groupName())) {
                throw new TextureWriteException(
                        "DUPLICATE_GROUP", "A model image group named '" + name + "' already exists");
            }
        }
        final String receipt = UUID.randomUUID().toString();
        try {
            current.textures().addModelImageGroup(name);
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native addModelImageGroup did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_ADD_MODEL_IMAGE_GROUP);
        preview.put("receipt", receipt);
        preview.put("groupName", name);
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeRemoveModelImage(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "id", "confirmDelete");
        final String id = boundedString(arguments, "id", MAX_ID_LENGTH, "id");
        if (id.isBlank()) {
            throw new TextureWriteException("INVALID_ARGUMENT", "id must not be blank");
        }
        requireConfirmDelete(arguments);
        final ResolvedModelImage resolved = locateModelImage(current, id)
                .orElseThrow(() -> new TextureWriteException("UNKNOWN_TARGET", "No model image with id '" + id + "'"));
        final String receipt = UUID.randomUUID().toString();
        try {
            current.textures().removeModelImage(new ModelImageId(resolved.id()));
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native removeModelImage did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_REMOVE_MODEL_IMAGE);
        preview.put("receipt", receipt);
        preview.put("id", resolved.id());
        preview.put("groupName", resolved.groupName());
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeAddTextureAtlas(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "name", "widthPixels", "heightPixels");
        final String name = boundedString(arguments, "name", MAX_NAME_LENGTH, "name");
        if (name.isBlank()) {
            throw new TextureWriteException("INVALID_ARGUMENT", "name must not be blank");
        }
        final int widthPixels = boundedDimension(arguments, "widthPixels");
        final int heightPixels = boundedDimension(arguments, "heightPixels");
        final String receipt = UUID.randomUUID().toString();
        final String generatedId;
        try {
            generatedId = current.textures()
                    .addTextureAtlas(name, widthPixels, heightPixels)
                    .value();
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native addTextureAtlas did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_ADD_TEXTURE_ATLAS);
        preview.put("receipt", receipt);
        preview.put("id", generatedId);
        preview.put("name", name);
        preview.put("widthPixels", widthPixels);
        preview.put("heightPixels", heightPixels);
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeResizeTextureAtlas(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "id", "widthPixels", "heightPixels");
        final String id = boundedString(arguments, "id", MAX_ID_LENGTH, "id");
        if (id.isBlank()) {
            throw new TextureWriteException("INVALID_ARGUMENT", "id must not be blank");
        }
        final int widthPixels = boundedDimension(arguments, "widthPixels");
        final int heightPixels = boundedDimension(arguments, "heightPixels");
        final AtlasTexture target = current.textures().textureAtlases().stream()
                .filter(atlas -> id.equals(atlas.id().value()))
                .findFirst()
                .orElseThrow(
                        () -> new TextureWriteException("UNKNOWN_TARGET", "No texture atlas with id '" + id + "'"));
        final String receipt = UUID.randomUUID().toString();
        try {
            current.textures().resizeTextureAtlas(target.id(), widthPixels, heightPixels);
        } catch (IllegalArgumentException invalid) {
            throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native resizeTextureAtlas did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_RESIZE_TEXTURE_ATLAS);
        preview.put("receipt", receipt);
        preview.put("id", target.id().value());
        preview.put("name", target.name());
        preview.put("widthPixels", widthPixels);
        preview.put("heightPixels", heightPixels);
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeAppendTextureAtlasPages(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(
                arguments,
                "expectedState",
                "operation",
                "pageWidth",
                "pageHeight",
                "pageCount",
                "pageNames",
                "placements");
        if (!current.textures().supportsAppendTextureAtlasPages()) {
            throw new TextureWriteException(
                    "CAPABILITY_UNAVAILABLE", "appendTextureAtlasPages is not supported by the active Cubism host");
        }
        final int pageWidth = boundedAtlasPageDimension(arguments, "pageWidth");
        final int pageHeight = boundedAtlasPageDimension(arguments, "pageHeight");
        final int pageCount = boundedAtlasPageCount(arguments, "pageCount");
        final long totalPixels = (long) pageWidth * (long) pageHeight * (long) pageCount;
        if (totalPixels > AtlasPageAppendPlan.MAX_TOTAL_PIXELS) {
            throw new TextureWriteException(
                    "INVALID_ARGUMENT",
                    "Total pixels (" + totalPixels + ") exceeds maximum of " + AtlasPageAppendPlan.MAX_TOTAL_PIXELS);
        }
        final List<String> pageNames = parseOptionalPageNames(arguments.get("pageNames"));
        final List<ModelImagePlacement> placements = parsePlacements(arguments.get("placements"), current);
        final AtlasPageAppendPlan plan;
        try {
            plan = new AtlasPageAppendPlan(pageWidth, pageHeight, pageCount, pageNames, placements);
        } catch (IllegalArgumentException invalid) {
            throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
        }
        final String receipt = UUID.randomUUID().toString();
        final List<String> appendedAtlasIds;
        try {
            appendedAtlasIds = current.textures().appendTextureAtlasPages(plan).stream()
                    .map(TextureAtlasId::value)
                    .toList();
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native appendTextureAtlasPages did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_APPEND_TEXTURE_ATLAS_PAGES);
        preview.put("receipt", receipt);
        preview.put("appendedAtlasIds", appendedAtlasIds);
        preview.put("pageCount", pageCount);
        preview.put("pageWidth", pageWidth);
        preview.put("pageHeight", pageHeight);
        preview.put("placementCount", placements.size());
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private static int boundedAtlasPageDimension(final Map<String, Object> values, final String key) {
        final long parsed = exactNonNegativeLong(values.get(key), key);
        if (parsed < 1 || parsed > AtlasPageAppendPlan.MAX_PAGE_DIMENSION) {
            throw new TextureWriteException(
                    "INVALID_ARGUMENT",
                    key + " must be between 1 and " + AtlasPageAppendPlan.MAX_PAGE_DIMENSION + " inclusive");
        }
        return (int) parsed;
    }

    private static int boundedAtlasPageCount(final Map<String, Object> values, final String key) {
        final long parsed = exactNonNegativeLong(values.get(key), key);
        if (parsed < 1 || parsed > AtlasPageAppendPlan.MAX_PAGE_COUNT) {
            throw new TextureWriteException(
                    "INVALID_ARGUMENT",
                    key + " must be between 1 and " + AtlasPageAppendPlan.MAX_PAGE_COUNT + " inclusive");
        }
        return (int) parsed;
    }

    private static List<String> parseOptionalPageNames(final Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) {
            throw new TextureWriteException("INVALID_ARGUMENT", "pageNames must be an array");
        }
        if (list.size() > AtlasPageAppendPlan.MAX_PAGE_COUNT) {
            throw new TextureWriteException(
                    "INVALID_ARGUMENT", "pageNames exceeds maximum of " + AtlasPageAppendPlan.MAX_PAGE_COUNT);
        }
        final List<String> result = new java.util.ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String name) || name.isBlank()) {
                throw new TextureWriteException("INVALID_ARGUMENT", "pageNames entries must be non-blank strings");
            }
            if (name.codePointCount(0, name.length()) > MAX_NAME_LENGTH) {
                throw new TextureWriteException(
                        "INVALID_ARGUMENT", "pageNames entry exceeds max length of " + MAX_NAME_LENGTH);
            }
            if (name.chars().anyMatch(Character::isISOControl)) {
                throw new TextureWriteException(
                        "INVALID_ARGUMENT", "pageNames entries must not contain control characters");
            }
            result.add(name);
        }
        return List.copyOf(result);
    }

    private static List<ModelImagePlacement> parsePlacements(final Object raw, final CurrentSnapshot current) {
        if (!(raw instanceof List<?> list)) {
            throw new TextureWriteException("INVALID_ARGUMENT", "placements must be an array");
        }
        if (list.size() > MAX_ITEMS) {
            throw new TextureWriteException("INVALID_ARGUMENT", "placements exceeds maximum of " + MAX_ITEMS);
        }
        final List<ModelImagePlacement> result = new java.util.ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new TextureWriteException("INVALID_ARGUMENT", "placements entries must be objects");
            }
            final Map<String, Object> fields = stringMap(map, "placement");
            only(fields, "modelImageId", "pageIndex", "x", "y", "width", "height");
            final String modelImageId = boundedString(fields, "modelImageId", MAX_ID_LENGTH, "modelImageId");
            if (modelImageId.isBlank()) {
                throw new TextureWriteException("INVALID_ARGUMENT", "modelImageId must not be blank");
            }
            if (locateModelImage(current, modelImageId).isEmpty()) {
                throw new TextureWriteException("UNKNOWN_TARGET", "No model image with id '" + modelImageId + "'");
            }
            final int pageIndex = Math.toIntExact(exactNonNegativeLong(fields.get("pageIndex"), "pageIndex"));
            final int x = Math.toIntExact(exactNonNegativeLong(fields.get("x"), "x"));
            final int y = Math.toIntExact(exactNonNegativeLong(fields.get("y"), "y"));
            final int width = Math.toIntExact(exactNonNegativeLong(fields.get("width"), "width"));
            final int height = Math.toIntExact(exactNonNegativeLong(fields.get("height"), "height"));
            try {
                result.add(new ModelImagePlacement(new ModelImageId(modelImageId), pageIndex, x, y, width, height));
            } catch (IllegalArgumentException invalid) {
                throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
            }
        }
        return List.copyOf(result);
    }

    private Map<String, Object> executeRemoveTextureAtlas(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "id", "confirmDelete");
        final String id = boundedString(arguments, "id", MAX_ID_LENGTH, "id");
        if (id.isBlank()) {
            throw new TextureWriteException("INVALID_ARGUMENT", "id must not be blank");
        }
        requireConfirmDelete(arguments);
        if (!locateAtlas(current, id).isPresent()) {
            throw new TextureWriteException("UNKNOWN_TARGET", "No texture atlas with id '" + id + "'");
        }
        final String receipt = UUID.randomUUID().toString();
        try {
            current.textures().removeTextureAtlas(new TextureAtlasId(id));
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native removeTextureAtlas did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_REMOVE_TEXTURE_ATLAS);
        preview.put("receipt", receipt);
        preview.put("id", id);
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeRemoveRawImage(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "id", "confirmDelete");
        final String id = boundedString(arguments, "id", MAX_ID_LENGTH, "id");
        if (id.isBlank()) {
            throw new TextureWriteException("INVALID_ARGUMENT", "id must not be blank");
        }
        requireConfirmDelete(arguments);
        if (!locateRawImage(current, id).isPresent()) {
            throw new TextureWriteException("UNKNOWN_TARGET", "No raw image with id '" + id + "'");
        }
        final String receipt = UUID.randomUUID().toString();
        try {
            current.textures().removeRawImage(new RawImageId(id));
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native removeRawImage did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_REMOVE_RAW_IMAGE);
        preview.put("receipt", receipt);
        preview.put("id", id);
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeRebindArtMeshTextureInput(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(
                arguments,
                "expectedState",
                "operation",
                "artMeshId",
                "targetKind",
                "modelImageId",
                "textureAtlasId",
                "syncSourceUvs",
                "removePreviousInputs");
        final String artMeshId = boundedString(arguments, "artMeshId", MAX_ID_LENGTH, "artMeshId");
        if (artMeshId.isBlank()) {
            throw new TextureWriteException("INVALID_ARGUMENT", "artMeshId must not be blank");
        }
        final String targetKind = boundedString(arguments, "targetKind", MAX_NAME_LENGTH, "targetKind");
        final boolean syncSourceUvs = McpToolArgParsers.optionalBoolean(arguments, "syncSourceUvs", true);
        final boolean removePreviousInputs =
                McpToolArgParsers.optionalBoolean(arguments, "removePreviousInputs", false);
        final String receipt = UUID.randomUUID().toString();
        final ArtMeshTextureInputs updated;
        switch (targetKind) {
            case "model_image" -> {
                if (arguments.get("textureAtlasId") != null) {
                    throw new TextureWriteException(
                            "INVALID_ARGUMENT", "textureAtlasId must not be provided when targetKind is model_image");
                }
                final String modelImageId = boundedString(arguments, "modelImageId", MAX_ID_LENGTH, "modelImageId");
                if (modelImageId.isBlank()) {
                    throw new TextureWriteException("INVALID_ARGUMENT", "modelImageId must not be blank");
                }
                if (locateModelImage(current, modelImageId).isEmpty()) {
                    throw new TextureWriteException("UNKNOWN_TARGET", "No model image with id '" + modelImageId + "'");
                }
                try {
                    updated = current.textures()
                            .rebindModelImage(
                                    new ArtMeshId(artMeshId),
                                    new ModelImageId(modelImageId),
                                    syncSourceUvs,
                                    removePreviousInputs);
                } catch (NoSuchElementException missing) {
                    throw new TextureWriteException("UNKNOWN_TARGET", missing.getMessage());
                } catch (IllegalArgumentException invalid) {
                    throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
                } catch (RuntimeException failure) {
                    throw new TextureWriteException(
                            nativeFailureCode(failure),
                            "Native rebindModelImage did not complete normally; do not retry automatically");
                }
            }
            case "texture_atlas_region" -> {
                if (arguments.get("modelImageId") != null) {
                    throw new TextureWriteException(
                            "INVALID_ARGUMENT",
                            "modelImageId must not be provided when targetKind is texture_atlas_region");
                }
                final String textureAtlasId =
                        boundedString(arguments, "textureAtlasId", MAX_ID_LENGTH, "textureAtlasId");
                if (textureAtlasId.isBlank()) {
                    throw new TextureWriteException("INVALID_ARGUMENT", "textureAtlasId must not be blank");
                }
                if (locateAtlas(current, textureAtlasId).isEmpty()) {
                    throw new TextureWriteException(
                            "UNKNOWN_TARGET", "No texture atlas with id '" + textureAtlasId + "'");
                }
                try {
                    updated = current.textures()
                            .rebindTextureAtlasRegion(
                                    new ArtMeshId(artMeshId),
                                    new TextureAtlasId(textureAtlasId),
                                    syncSourceUvs,
                                    removePreviousInputs);
                } catch (NoSuchElementException missing) {
                    throw new TextureWriteException("UNKNOWN_TARGET", missing.getMessage());
                } catch (IllegalArgumentException invalid) {
                    throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
                } catch (RuntimeException failure) {
                    throw new TextureWriteException(
                            nativeFailureCode(failure),
                            "Native rebindTextureAtlasRegion did not complete normally; do not retry automatically");
                }
            }
            default ->
                throw new TextureWriteException(
                        "INVALID_ARGUMENT", "targetKind must be either model_image or texture_atlas_region");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_REBIND_ARTMESH_TEXTURE_INPUT);
        preview.put("receipt", receipt);
        preview.put("artMeshId", updated.id().value());
        preview.put("textureInputs", projectArtMeshTextureInputs(updated));
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeSetTextureInputMode(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "mode");
        final String modeRaw = boundedString(arguments, "mode", MAX_NAME_LENGTH, "mode");
        final ModelTextures.TextureInputMode mode =
                switch (modeRaw) {
                    case "MODEL_IMAGE" -> ModelTextures.TextureInputMode.MODEL_IMAGE;
                    case "TEXTURE_ATLAS" -> ModelTextures.TextureInputMode.TEXTURE_ATLAS;
                    default ->
                        throw new TextureWriteException(
                                "INVALID_ARGUMENT", "mode must be MODEL_IMAGE or TEXTURE_ATLAS");
                };
        if (!current.textures().supportsTextureInputModeControl()) {
            throw new TextureWriteException(
                    "CAPABILITY_UNAVAILABLE", "setTextureInputMode is not supported by the active Cubism host");
        }
        final String receipt = UUID.randomUUID().toString();
        try {
            current.textures().setTextureInputMode(mode);
        } catch (IllegalArgumentException invalid) {
            throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native setTextureInputMode did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_SET_TEXTURE_INPUT_MODE);
        preview.put("receipt", receipt);
        preview.put("textureInputMode", mode.name());
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeSetPreviewReductionRatio(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "ratio");
        final long ratio = exactNonNegativeLong(arguments.get("ratio"), "ratio");
        if (ratio > Integer.MAX_VALUE || !ALLOWED_PREVIEW_REDUCTION_RATIOS.contains((int) ratio)) {
            throw new TextureWriteException("INVALID_ARGUMENT", "ratio must be one of 1, 2, 4, or 8");
        }
        if (!current.textures().supportsPreviewReductionRatioControl()) {
            throw new TextureWriteException(
                    "CAPABILITY_UNAVAILABLE", "setPreviewReductionRatio is not supported by the active Cubism host");
        }
        final String receipt = UUID.randomUUID().toString();
        try {
            current.textures().setPreviewReductionRatio((int) ratio);
        } catch (IllegalArgumentException invalid) {
            throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native setPreviewReductionRatio did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_SET_PREVIEW_REDUCTION_RATIO);
        preview.put("receipt", receipt);
        preview.put("previewReductionRatio", (int) ratio);
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private Map<String, Object> executeGenerateRawImagesFromAtlas(
            final Map<String, Object> arguments, final CurrentSnapshot current) {
        only(arguments, "expectedState", "operation", "artMeshIds");
        final List<ArtMeshId> targets = parseOptionalArtMeshIds(arguments.get("artMeshIds"));
        if (!current.textures().supportsGenerateRawImagesFromTextureAtlas()) {
            throw new TextureWriteException(
                    "CAPABILITY_UNAVAILABLE",
                    "generateRawImagesFromTextureAtlas is not supported by the active Cubism host");
        }
        final boolean hasLockedCachedAtlas =
                current.textures().textureAtlases().stream().anyMatch(AtlasTexture::lockedCachedAtlas);
        if (!hasLockedCachedAtlas) {
            throw new TextureWriteException(
                    "PRECONDITION_FAILED",
                    "No locked cached texture atlas image is available for raw-image restoration");
        }
        final String receipt = UUID.randomUUID().toString();
        final ModelTextures.RawImagesFromAtlasResult result;
        try {
            result = current.textures().generateRawImagesFromTextureAtlas(targets);
        } catch (NoSuchElementException missing) {
            throw new TextureWriteException("UNKNOWN_TARGET", missing.getMessage());
        } catch (IllegalArgumentException invalid) {
            throw new TextureWriteException("INVALID_ARGUMENT", invalid.getMessage());
        } catch (RuntimeException failure) {
            throw new TextureWriteException(
                    nativeFailureCode(failure),
                    "Native generateRawImagesFromTextureAtlas did not complete normally; do not retry automatically");
        }
        final Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("ok", true);
        preview.put("operation", OP_GENERATE_RAW_IMAGES_FROM_ATLAS);
        preview.put("receipt", receipt);
        preview.put(
                "rawImageIds",
                result.rawImageIds().stream().map(RawImageId::value).toList());
        preview.put("modelImageGroupName", result.modelImageGroupName());
        preview.put(
                "affectedArtMeshIds",
                result.affectedArtMeshIds().stream().map(ArtMeshId::value).toList());
        preview.put("diagnosticId", "mcp.textures.write.applied");
        return preview;
    }

    private static List<ArtMeshId> parseOptionalArtMeshIds(final Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) {
            throw new TextureWriteException("INVALID_ARGUMENT", "artMeshIds must be an array");
        }
        if (list.size() > MAX_ITEMS) {
            throw new TextureWriteException("INVALID_ARGUMENT", "artMeshIds exceeds maximum of " + MAX_ITEMS);
        }
        final List<ArtMeshId> result = new java.util.ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String id) || id.isBlank()) {
                throw new TextureWriteException("INVALID_ARGUMENT", "artMeshIds entries must be non-blank strings");
            }
            if (id.codePointCount(0, id.length()) > MAX_ID_LENGTH) {
                throw new TextureWriteException(
                        "INVALID_ARGUMENT", "artMeshIds entry exceeds max length of " + MAX_ID_LENGTH);
            }
            if (id.chars().anyMatch(Character::isISOControl)) {
                throw new TextureWriteException(
                        "INVALID_ARGUMENT", "artMeshIds entries must not contain control characters");
            }
            result.add(new ArtMeshId(id));
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> projectArtMeshTextureInputs(final ArtMeshTextureInputs snapshot) {
        final List<Map<String, Object>> projectedInputs = snapshot.inputs().stream()
                .map(McpTextureDomain::projectTextureInputBinding)
                .toList();
        final Map<String, Object> projected = new LinkedHashMap<>();
        projected.put("artMeshId", snapshot.id().value());
        projected.put(
                "currentInputIndex",
                snapshot.currentInputIndex().isPresent()
                        ? snapshot.currentInputIndex().getAsInt()
                        : null);
        projected.put("inputs", projectedInputs);
        return projected;
    }

    private static Map<String, Object> projectTextureInputBinding(final TextureInputBinding binding) {
        final Map<String, Object> projected = new LinkedHashMap<>();
        projected.put("kind", binding.kind().name());
        projected.put(
                "modelImageId", binding.modelImageId().map(ModelImageId::value).orElse(null));
        projected.put(
                "textureAtlasId",
                binding.textureAtlasId().map(TextureAtlasId::value).orElse(null));
        projected.put("resolutionState", binding.resolutionState().name());
        return projected;
    }

    private static Optional<ResolvedModelImage> locateModelImage(final CurrentSnapshot current, final String id) {
        for (ModelImageGroup group : current.textures().modelImageGroups()) {
            for (ModelImageEntry entry : group.modelImages()) {
                if (id.equals(entry.id().value())) {
                    return Optional.of(new ResolvedModelImage(entry.id().value(), group.groupName()));
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<AtlasTexture> locateAtlas(final CurrentSnapshot current, final String id) {
        for (AtlasTexture atlas : current.textures().textureAtlases()) {
            if (id.equals(atlas.id().value())) return Optional.of(atlas);
        }
        return Optional.empty();
    }

    private static Optional<RawTexture> locateRawImage(final CurrentSnapshot current, final String id) {
        for (RawTexture raw : current.textures().rawImages()) {
            if (id.equals(raw.id().value())) return Optional.of(raw);
        }
        return Optional.empty();
    }

    private static void requireConfirmDelete(final Map<String, Object> arguments) {
        final Object value = arguments.get("confirmDelete");
        if (!Boolean.TRUE.equals(value)) {
            throw new TextureWriteException("CONFIRM_DELETE_REQUIRED", "Deletion requires explicit confirmDelete=true");
        }
    }

    private CurrentSnapshot readCurrentSnapshot() {
        final DocumentSnapshot document = cubism.activeDocument()
                .orElseThrow(() -> new TextureWriteException("NO_ACTIVE_DOCUMENT", "No active Cubism document"));
        if (!document.isModelDocument()) {
            throw new TextureWriteException("NO_ACTIVE_MODEL", "Active document is not a MODEL document");
        }
        final ModelSnapshot model = document.model()
                .orElseThrow(() -> new TextureWriteException(
                        "NO_ACTIVE_MODEL", "Active document does not expose a model snapshot"));
        final CubismModel cubismModel;
        try {
            cubismModel = cubism.model().active();
        } catch (IllegalStateException failure) {
            throw new TextureWriteException("NO_ACTIVE_MODEL", "Active Cubism model is unavailable");
        }
        final ModelTextures textures;
        try {
            textures = cubismModel.textures();
        } catch (UnsupportedOperationException failure) {
            throw new TextureWriteException(
                    "TEXTURE_PROVIDER_UNAVAILABLE", "ModelTextures provider is unavailable on the active Cubism model");
        }
        final HistorySnapshot history = cubism.history().snapshot();
        if (history.availability() != HistorySnapshot.Availability.AVAILABLE) {
            throw new TextureWriteException("HISTORY_UNAVAILABLE", "Native Undo history is unavailable");
        }
        return new CurrentSnapshot(
                document.documentId(), model.modelId(), history.generation(), history.revision(), textures);
    }

    // ---- envelopes ----------------------------------------------------------

    private static Map<String, Object> envelope(final Map<String, Object> output, final boolean isError) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent", safe,
                "isError", isError);
    }

    private static Map<String, Object> failure(final String code, final String message) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", false);
        output.put("code", code);
        output.put("message", message);
        return output;
    }

    private static String nativeFailureCode(final RuntimeException failure) {
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
            return "PERMISSION_DENIED";
        }
        if (failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) {
            return "TEXTURE_PROVIDER_UNAVAILABLE";
        }
        // The SDK's untyped native exception cannot prove whether the mutation was rolled back.
        return "NATIVE_WRITE_FAILED";
    }

    private static Map<String, Object> rejected(final String name, final String code, final String message) {
        return TEXTURES_WRITE.equals(name) ? writeFailure(code, message) : failure(code, message);
    }

    private static Map<String, Object> writeFailure(final String code, final String message) {
        final String outcome = "NATIVE_WRITE_FAILED".equals(code) ? "OUTCOME_UNKNOWN" : "NOT_APPLIED";
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", false);
        output.put("operation", "write");
        output.put("outcome", outcome);
        output.put("retryable", false);
        output.put(
                "error",
                linked(
                        entry("code", code),
                        entry("message", message),
                        entry("outcome", outcome),
                        entry("retryable", false)));
        return output;
    }

    // ---- input validation helpers -------------------------------------------

    private static void only(final Map<String, Object> values, final String... allowed) {
        final java.util.Set<String> names = java.util.Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) {
                throw new IllegalArgumentException("unknown argument: " + key);
            }
        }
    }

    private static String boundedString(
            final Map<String, Object> values, final String key, final int maxLength, final String label) {
        final Object value = values.get(key);
        if (!(value instanceof String text)) {
            throw new TextureWriteException("INVALID_ARGUMENT", label + " must be a string");
        }
        if (text.codePointCount(0, text.length()) > maxLength) {
            throw new TextureWriteException("INVALID_ARGUMENT", label + " exceeds the bounded length of " + maxLength);
        }
        if (text.chars().anyMatch(Character::isISOControl)) {
            throw new TextureWriteException("INVALID_ARGUMENT", label + " must not contain control characters");
        }
        return text;
    }

    private static int boundedDimension(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        final long integer = exactNonNegativeLong(value, key);
        if (integer <= 0 || integer > MAX_DIMENSION) {
            throw new TextureWriteException(
                    "INVALID_ARGUMENT", key + " must be between 1 and " + MAX_DIMENSION + " inclusive");
        }
        return (int) integer;
    }

    private static long exactNonNegativeLong(final Object raw, final String label) {
        if (!(raw instanceof Number number)) {
            throw new TextureWriteException("INVALID_ARGUMENT", label + " must be an integer");
        }
        try {
            final long value = new java.math.BigDecimal(number.toString()).longValueExact();
            if (value < 0) throw new ArithmeticException("negative");
            return value;
        } catch (NumberFormatException | ArithmeticException invalid) {
            throw new TextureWriteException("INVALID_ARGUMENT", label + " must be an exact nonnegative 64-bit integer");
        }
    }

    // ---- tool definitions ---------------------------------------------------

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", TEXTURES_READ),
                entry("title", "Read texture library"),
                entry(
                        "description",
                        "Returns path-free rawImages, modelImageGroups, textureAtlases (including "
                                + "lockedCachedAtlas), textureInputMode, previewReductionRatio, and "
                                + "texture capability flags for the active model. Pass the returned "
                                + "state object (documentId/modelId/historyGeneration/historyRevision) "
                                + "as expectedState on turboism.textures.write. stateToken is only a "
                                + "read-correlation ID, not a write authorization token."),
                entry(
                        "inputSchema",
                        linked(
                                entry("type", "object"),
                                entry(
                                        "properties",
                                        linked(
                                                entry(
                                                        "operation",
                                                        linked(
                                                                entry("type", "string"),
                                                                entry("enum", List.of("list")),
                                                                entry("const", "list"))),
                                                entry("includeModelImages", linked(entry("type", "boolean"))),
                                                entry(
                                                        "modelImageOffset",
                                                        linked(entry("type", "integer"), entry("minimum", 0))),
                                                entry(
                                                        "modelImageLimit",
                                                        linked(
                                                                entry("type", "integer"),
                                                                entry("minimum", 1),
                                                                entry("maximum", MAX_ITEMS))),
                                                entry("includeTexelDensity", linked(entry("type", "boolean"))),
                                                entry(
                                                        "texelDensityReference",
                                                        McpTexelDensityProjection.referenceInputSchema()))),
                                entry("required", List.of("operation")),
                                entry("additionalProperties", false))),
                entry("outputSchema", readOutputSchema()),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> writeDefinition() {
        return linked(
                entry("name", TEXTURES_WRITE),
                entry("title", "Apply one texture-library write"),
                entry(
                        "description",
                        "Applies exactly one typed texture-library operation to the active "
                                + "model under the native Undo envelope (including model image groups, "
                                + "texture atlases, ArtMesh texture rebinding, set_texture_input_mode, "
                                + "set_preview_reduction_ratio, and generate_raw_images_from_atlas). "
                                + "Requires an expectedState matching the latest turboism.textures.read. "
                                + "Deletions require explicit confirmDelete=true. Model image groups are "
                                + "addressed by groupName (no stable GUID exists), so duplicate names "
                                + "are rejected before creation."),
                entry("inputSchema", writeInputSchema()),
                entry("outputSchema", writeOutputSchema()),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    private static McpVersionSupport writeVersionSupport() {
        return McpVersionSupport.exact(
                PROVIDER_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(
                                OP_ADD_MODEL_IMAGE_GROUP,
                                OP_REMOVE_MODEL_IMAGE,
                                OP_ADD_TEXTURE_ATLAS,
                                OP_APPEND_TEXTURE_ATLAS_PAGES,
                                OP_RESIZE_TEXTURE_ATLAS,
                                OP_REMOVE_TEXTURE_ATLAS,
                                OP_REMOVE_RAW_IMAGE,
                                OP_REBIND_ARTMESH_TEXTURE_INPUT,
                                OP_SET_TEXTURE_INPUT_MODE,
                                OP_SET_PREVIEW_REDUCTION_RATIO,
                                OP_GENERATE_RAW_IMAGES_FROM_ATLAS)
                        .stream()
                        .map(operation -> McpVersionSupport.OperationSupport.available(
                                operation,
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Native-Undo adapter participating in ambient authoring transactions with runtime "
                                        + "regressions; exact-host readiness is tracked separately."))
                        .toList());
    }

    private static Map<String, Object> writeInputSchema() {
        final Map<String, Object> state = stateSchema();
        // The handler enforces the bounded name length so it can emit the
        // precise INVALID_ARGUMENT code; the schema only constrains the type.
        final Map<String, Object> nameField = linked(entry("type", "string"), entry("minLength", 1));
        final Map<String, Object> idField =
                linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", MAX_ID_LENGTH));
        final Map<String, Object> confirmDelete = linked(entry("type", "boolean"));
        // The handler enforces bounds (1..MAX_DIMENSION) so it can emit the
        // precise INVALID_ARGUMENT code; the schema only constrains the type.
        final Map<String, Object> dimension = linked(entry("type", "integer"));
        final Map<String, Object> addGroup = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_ADD_MODEL_IMAGE_GROUP))),
                        entry("expectedState", state),
                        entry("name", nameField)),
                List.of("operation", "expectedState", "name"));
        final Map<String, Object> removeModelImage = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_REMOVE_MODEL_IMAGE))),
                        entry("expectedState", state),
                        entry("id", idField),
                        entry("confirmDelete", confirmDelete)),
                List.of("operation", "expectedState", "id"));
        final Map<String, Object> addAtlas = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_ADD_TEXTURE_ATLAS))),
                        entry("expectedState", state),
                        entry("name", nameField),
                        entry("widthPixels", dimension),
                        entry("heightPixels", dimension)),
                List.of("operation", "expectedState", "name", "widthPixels", "heightPixels"));
        final Map<String, Object> placementSchema = object(
                linked(
                        entry("modelImageId", idField),
                        entry("pageIndex", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("x", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("y", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("width", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("height", linked(entry("type", "integer"), entry("minimum", 1)))),
                List.of("modelImageId", "pageIndex", "x", "y", "width", "height"));
        final Map<String, Object> appendAtlasPages = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_APPEND_TEXTURE_ATLAS_PAGES))),
                        entry("expectedState", state),
                        entry("pageWidth", dimension),
                        entry("pageHeight", dimension),
                        entry("pageCount", dimension),
                        entry(
                                "pageNames",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", AtlasPageAppendPlan.MAX_PAGE_COUNT),
                                        entry("items", nameField))),
                        entry(
                                "placements",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", MAX_ITEMS),
                                        entry("items", placementSchema)))),
                List.of("operation", "expectedState", "pageWidth", "pageHeight", "pageCount", "placements"));
        final Map<String, Object> resizeAtlas = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_RESIZE_TEXTURE_ATLAS))),
                        entry("expectedState", state),
                        entry("id", idField),
                        entry("widthPixels", dimension),
                        entry("heightPixels", dimension)),
                List.of("operation", "expectedState", "id", "widthPixels", "heightPixels"));
        final Map<String, Object> removeAtlas = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_REMOVE_TEXTURE_ATLAS))),
                        entry("expectedState", state),
                        entry("id", idField),
                        entry("confirmDelete", confirmDelete)),
                List.of("operation", "expectedState", "id"));
        final Map<String, Object> removeRaw = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_REMOVE_RAW_IMAGE))),
                        entry("expectedState", state),
                        entry("id", idField),
                        entry("confirmDelete", confirmDelete)),
                List.of("operation", "expectedState", "id"));
        final Map<String, Object> rebindArtMesh = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_REBIND_ARTMESH_TEXTURE_INPUT))),
                        entry("expectedState", state),
                        entry("artMeshId", idField),
                        entry("targetKind", enumSchema(List.of("model_image", "texture_atlas_region"))),
                        entry("modelImageId", idField),
                        entry("textureAtlasId", idField),
                        entry("syncSourceUvs", linked(entry("type", "boolean"))),
                        entry("removePreviousInputs", linked(entry("type", "boolean")))),
                List.of("operation", "expectedState", "artMeshId", "targetKind"));
        final Map<String, Object> setTextureInputMode = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_SET_TEXTURE_INPUT_MODE))),
                        entry("expectedState", state),
                        entry("mode", enumSchema(List.of("MODEL_IMAGE", "TEXTURE_ATLAS")))),
                List.of("operation", "expectedState", "mode"));
        final Map<String, Object> setPreviewReductionRatio = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_SET_PREVIEW_REDUCTION_RATIO))),
                        entry("expectedState", state),
                        entry(
                                "ratio",
                                linked(entry("type", "integer"), entry("enum", ALLOWED_PREVIEW_REDUCTION_RATIOS)))),
                List.of("operation", "expectedState", "ratio"));
        final Map<String, Object> generateRawImagesFromAtlas = object(
                linked(
                        entry("operation", enumSchema(List.of(OP_GENERATE_RAW_IMAGES_FROM_ATLAS))),
                        entry("expectedState", state),
                        entry(
                                "artMeshIds",
                                linked(entry("type", "array"), entry("maxItems", MAX_ITEMS), entry("items", idField)))),
                List.of("operation", "expectedState"));
        return linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry("expectedState", state),
                                entry(
                                        "operation",
                                        linked(
                                                entry("type", "string"),
                                                entry(
                                                        "enum",
                                                        List.of(
                                                                OP_ADD_MODEL_IMAGE_GROUP,
                                                                OP_REMOVE_MODEL_IMAGE,
                                                                OP_ADD_TEXTURE_ATLAS,
                                                                OP_APPEND_TEXTURE_ATLAS_PAGES,
                                                                OP_RESIZE_TEXTURE_ATLAS,
                                                                OP_REMOVE_TEXTURE_ATLAS,
                                                                OP_REMOVE_RAW_IMAGE,
                                                                OP_REBIND_ARTMESH_TEXTURE_INPUT,
                                                                OP_SET_TEXTURE_INPUT_MODE,
                                                                OP_SET_PREVIEW_REDUCTION_RATIO,
                                                                OP_GENERATE_RAW_IMAGES_FROM_ATLAS)))))),
                entry("required", List.of("expectedState", "operation")),
                entry(
                        "oneOf",
                        List.of(
                                addGroup,
                                removeModelImage,
                                addAtlas,
                                appendAtlasPages,
                                resizeAtlas,
                                removeAtlas,
                                removeRaw,
                                rebindArtMesh,
                                setTextureInputMode,
                                setPreviewReductionRatio,
                                generateRawImagesFromAtlas)));
    }

    private static Map<String, Object> readOutputSchema() {
        final Map<String, Object> success = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                                entry("operation", linked(entry("type", "string"), entry("const", "list"))),
                                entry(
                                        "stateToken",
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", 256))),
                                entry("state", stateSchema()),
                                entry("textureInputMode", enumSchema(List.of("MODEL_IMAGE", "TEXTURE_ATLAS", "UNSET"))),
                                entry("previewReductionRatio", linked(entry("type", List.of("integer", "null")))),
                                entry(
                                        "rawImages",
                                        linked(
                                                entry("type", "array"),
                                                entry("maxItems", MAX_ITEMS),
                                                entry("items", rawTextureSchema()))),
                                entry(
                                        "modelImageGroups",
                                        linked(
                                                entry("type", "array"),
                                                entry("maxItems", MAX_ITEMS),
                                                entry("items", modelImageGroupSchema()))),
                                entry(
                                        "textureAtlases",
                                        linked(
                                                entry("type", "array"),
                                                entry("maxItems", MAX_ITEMS),
                                                entry("items", atlasTextureSchema()))),
                                entry(
                                        "counts",
                                        linked(
                                                entry("type", "object"),
                                                entry(
                                                        "properties",
                                                        linked(
                                                                entry(
                                                                        "rawImages",
                                                                        linked(
                                                                                entry("type", "integer"),
                                                                                entry("minimum", 0))),
                                                                entry(
                                                                        "modelImageGroups",
                                                                        linked(
                                                                                entry("type", "integer"),
                                                                                entry("minimum", 0))),
                                                                entry(
                                                                        "textureAtlases",
                                                                        linked(
                                                                                entry("type", "integer"),
                                                                                entry("minimum", 0))),
                                                                entry(
                                                                        "modelImages",
                                                                        linked(
                                                                                entry("type", "integer"),
                                                                                entry("minimum", 0))))),
                                                entry(
                                                        "required",
                                                        List.of("rawImages", "modelImageGroups", "textureAtlases")),
                                                entry("additionalProperties", false))),
                                entry(
                                        "capabilities",
                                        object(
                                                linked(
                                                        entry(
                                                                "appendTextureAtlasPages",
                                                                linked(entry("type", "boolean"))),
                                                        entry(
                                                                "textureInputModeControl",
                                                                linked(entry("type", "boolean"))),
                                                        entry(
                                                                "previewReductionRatioControl",
                                                                linked(entry("type", "boolean"))),
                                                        entry(
                                                                "generateRawImagesFromTextureAtlas",
                                                                linked(entry("type", "boolean")))),
                                                List.of(
                                                        "appendTextureAtlasPages",
                                                        "textureInputModeControl",
                                                        "previewReductionRatioControl",
                                                        "generateRawImagesFromTextureAtlas"))),
                                entry("texelDensitySummary", nullable(McpTexelDensityProjection.summarySchema())))),
                entry(
                        "required",
                        List.of(
                                "ok",
                                "operation",
                                "stateToken",
                                "state",
                                "textureInputMode",
                                "previewReductionRatio",
                                "rawImages",
                                "modelImageGroups",
                                "textureAtlases",
                                "counts",
                                "capabilities")),
                entry("additionalProperties", false));
        final Map<String, Object> failure = linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry("ok", linked(entry("type", "boolean"), entry("const", false))),
                                entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                                entry("message", linked(entry("type", "string"), entry("minLength", 1))))),
                entry("required", List.of("ok", "code", "message")),
                entry("additionalProperties", false));
        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(success, failure)));
    }

    private static Map<String, Object> writeOutputSchema() {
        // The write success envelope enumerates every operation-specific identity
        // field as an optional property so that the schema remains exact while
        // remaining honest about which identities the domain actually returns.
        final Map<String, Object> stringField =
                linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", MAX_NAME_LENGTH));
        final Map<String, Object> idField =
                linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", MAX_ID_LENGTH));
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry("operation", linked(entry("type", "string"))),
                        entry(
                                "receipt",
                                linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", 256))),
                        entry("outcome", linked(entry("type", "string"), entry("const", "APPLIED"))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry("postState", stateSchema()),
                        entry("diagnosticId", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("groupName", stringField),
                        entry("id", idField),
                        entry("name", stringField),
                        entry("widthPixels", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("heightPixels", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("appendedAtlasIds", linked(entry("type", "array"), entry("items", idField))),
                        entry("pageCount", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("pageWidth", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("pageHeight", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("placementCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("artMeshId", idField),
                        entry(
                                "stateToken",
                                linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", 256))),
                        entry("textureInputs", artMeshTextureInputsSchema()),
                        entry("textureInputMode", enumSchema(List.of("MODEL_IMAGE", "TEXTURE_ATLAS"))),
                        entry(
                                "previewReductionRatio",
                                linked(entry("type", "integer"), entry("enum", List.of(1, 2, 4, 8)))),
                        entry("rawImageIds", linked(entry("type", "array"), entry("items", idField))),
                        entry(
                                "modelImageGroupName",
                                linked(entry("type", "string"), entry("maxLength", MAX_NAME_LENGTH))),
                        entry("affectedArtMeshIds", linked(entry("type", "array"), entry("items", idField)))),
                List.of("ok", "operation", "receipt", "outcome", "retryable", "postState"));
        final Map<String, Object> okWithWarning = object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry("operation", linked(entry("type", "string"))),
                        entry(
                                "receipt",
                                linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", 256))),
                        entry(
                                "outcome",
                                linked(entry("type", "string"), entry("const", "APPLIED_WITH_READBACK_WARNING"))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry("postState", linked(entry("type", "null"))),
                        entry("readbackWarning", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("diagnosticId", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("groupName", stringField),
                        entry("id", idField),
                        entry("name", stringField),
                        entry("widthPixels", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("heightPixels", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("appendedAtlasIds", linked(entry("type", "array"), entry("items", idField))),
                        entry("pageCount", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("pageWidth", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("pageHeight", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("placementCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("artMeshId", idField),
                        entry("textureInputs", artMeshTextureInputsSchema()),
                        entry("textureInputMode", enumSchema(List.of("MODEL_IMAGE", "TEXTURE_ATLAS"))),
                        entry(
                                "previewReductionRatio",
                                linked(entry("type", "integer"), entry("enum", List.of(1, 2, 4, 8)))),
                        entry("rawImageIds", linked(entry("type", "array"), entry("items", idField))),
                        entry(
                                "modelImageGroupName",
                                linked(entry("type", "string"), entry("maxLength", MAX_NAME_LENGTH))),
                        entry("affectedArtMeshIds", linked(entry("type", "array"), entry("items", idField)))),
                List.of("ok", "operation", "receipt", "outcome", "retryable", "postState", "readbackWarning"));
        final Map<String, Object> failure = object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", false))),
                        entry("operation", linked(entry("type", "string"))),
                        entry(
                                "outcome",
                                linked(
                                        entry("type", "string"),
                                        entry("enum", List.of("NOT_APPLIED", "OUTCOME_UNKNOWN")))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry(
                                "error",
                                linked(
                                        entry("type", "object"),
                                        entry(
                                                "properties",
                                                linked(
                                                        entry(
                                                                "code",
                                                                linked(entry("type", "string"), entry("minLength", 1))),
                                                        entry(
                                                                "message",
                                                                linked(entry("type", "string"), entry("minLength", 1))),
                                                        entry(
                                                                "outcome",
                                                                linked(
                                                                        entry("type", "string"),
                                                                        entry(
                                                                                "enum",
                                                                                List.of(
                                                                                        "NOT_APPLIED",
                                                                                        "OUTCOME_UNKNOWN")))),
                                                        entry(
                                                                "retryable",
                                                                linked(
                                                                        entry("type", "boolean"),
                                                                        entry("const", false))))),
                                        entry("required", List.of("code", "message", "outcome", "retryable")),
                                        entry("additionalProperties", false)))),
                List.of("ok", "operation", "outcome", "retryable", "error"));
        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(ok, okWithWarning, failure)));
    }

    private static Map<String, Object> stateSchema() {
        return linked(
                entry("type", "object"),
                entry(
                        "properties",
                        linked(
                                entry(
                                        "documentId",
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", MAX_ID_LENGTH))),
                                entry(
                                        "modelId",
                                        linked(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", MAX_ID_LENGTH))),
                                entry("historyGeneration", linked(entry("type", "integer"), entry("minimum", 0))),
                                entry("historyRevision", linked(entry("type", "integer"), entry("minimum", 0))))),
                entry("required", List.of("documentId", "modelId", "historyGeneration", "historyRevision")),
                entry("additionalProperties", false));
    }

    private static Map<String, Object> rawTextureSchema() {
        return object(
                linked(
                        entry(
                                "id",
                                linked(
                                        entry("type", "string"),
                                        entry("minLength", 1),
                                        entry("maxLength", MAX_ID_LENGTH))),
                        entry("name", linked(entry("type", "string"), entry("maxLength", MAX_NAME_LENGTH))),
                        entry("width", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("height", linked(entry("type", "integer"), entry("minimum", 0)))),
                List.of("id", "name", "width", "height"));
    }

    private static Map<String, Object> modelImageGroupSchema() {
        return object(
                linked(
                        entry("groupName", linked(entry("type", "string"), entry("maxLength", MAX_NAME_LENGTH))),
                        entry("memo", linked(entry("type", "string"))),
                        entry(
                                "modelImages",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", MAX_ITEMS),
                                        entry("items", modelImageSchema()))),
                        entry("modelImageCount", linked(entry("type", "integer"), entry("minimum", 0)))),
                List.of("groupName", "memo", "modelImages", "modelImageCount"));
    }

    private static Map<String, Object> modelImageSchema() {
        return object(
                linked(
                        entry(
                                "id",
                                linked(
                                        entry("type", "string"),
                                        entry("minLength", 1),
                                        entry("maxLength", MAX_ID_LENGTH))),
                        entry("name", linked(entry("type", "string"), entry("maxLength", MAX_NAME_LENGTH))),
                        entry("width", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("height", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("texelsPerCanvasUnit", linked(entry("type", "number"))),
                        entry("heat", linked(entry("type", "number"))),
                        entry("densityStatus", McpTexelDensityProjection.statusSchema())),
                List.of("id", "name", "width", "height"));
    }

    private static Map<String, Object> atlasTextureSchema() {
        return object(
                linked(
                        entry(
                                "id",
                                linked(
                                        entry("type", "string"),
                                        entry("minLength", 1),
                                        entry("maxLength", MAX_ID_LENGTH))),
                        entry("name", linked(entry("type", "string"), entry("maxLength", MAX_NAME_LENGTH))),
                        entry("width", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("height", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("atlasVersion", linked(entry("type", "integer"))),
                        entry("modelImageCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("lockedCachedAtlas", linked(entry("type", "boolean")))),
                List.of("id", "name", "width", "height", "atlasVersion", "modelImageCount", "lockedCachedAtlas"));
    }

    private static Map<String, Object> artMeshTextureInputsSchema() {
        final Map<String, Object> nullableId =
                linked(entry("type", List.of("string", "null")), entry("maxLength", MAX_ID_LENGTH));
        final Map<String, Object> inputItem = object(
                linked(
                        entry("kind", enumSchema(List.of("MODEL_IMAGE", "ATLAS", "UNKNOWN"))),
                        entry("modelImageId", nullableId),
                        entry("textureAtlasId", nullableId),
                        entry("resolutionState", enumSchema(List.of("RESOLVED", "UNKNOWN", "UNAVAILABLE")))),
                List.of("kind", "modelImageId", "textureAtlasId", "resolutionState"));
        return object(
                linked(
                        entry(
                                "artMeshId",
                                linked(
                                        entry("type", "string"),
                                        entry("minLength", 1),
                                        entry("maxLength", MAX_ID_LENGTH))),
                        entry("currentInputIndex", linked(entry("type", List.of("integer", "null")))),
                        entry(
                                "inputs",
                                linked(
                                        entry("type", "array"),
                                        entry("maxItems", MAX_ITEMS),
                                        entry("items", inputItem)))),
                List.of("artMeshId", "currentInputIndex", "inputs"));
    }

    // ---- state helpers ------------------------------------------------------

    private static final class StateSnapshot {
        private final String documentId;
        private final String modelId;
        private final long historyGeneration;
        private final long historyRevision;
        private final String token;

        private StateSnapshot(
                final String documentId,
                final String modelId,
                final long historyGeneration,
                final long historyRevision,
                final String token) {
            this.documentId = documentId;
            this.modelId = modelId;
            this.historyGeneration = historyGeneration;
            this.historyRevision = historyRevision;
            this.token = token;
        }

        static StateSnapshot of(final String documentId, final String modelId, final HistorySnapshot history) {
            return new StateSnapshot(
                    documentId,
                    modelId,
                    history.generation(),
                    history.revision(),
                    UUID.randomUUID().toString());
        }

        static StateSnapshot fromRequired(final Object raw) {
            if (!(raw instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("expectedState must be an object");
            }
            final Map<String, Object> values = stringMap(map, "expectedState");
            final String documentId = McpToolArgParsers.requiredNonBlankString(values, "documentId");
            final String modelId = McpToolArgParsers.requiredNonBlankString(values, "modelId");
            if (documentId.length() > MAX_ID_LENGTH || modelId.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException("expectedState identity fields exceed the bounded length");
            }
            final Object generationValue = values.get("historyGeneration");
            final Object revisionValue = values.get("historyRevision");
            if (!(generationValue instanceof Number) || !(revisionValue instanceof Number)) {
                throw new IllegalArgumentException("expectedState generation/revision must be numeric");
            }
            final long generation = exactNonNegativeLong(generationValue, "historyGeneration");
            final long revision = exactNonNegativeLong(revisionValue, "historyRevision");
            if (generation < 0 || revision < 0) {
                throw new IllegalArgumentException("expectedState generation/revision must not be negative");
            }
            return new StateSnapshot(documentId, modelId, generation, revision, "");
        }

        String documentId() {
            return documentId;
        }

        String modelId() {
            return modelId;
        }

        long historyGeneration() {
            return historyGeneration;
        }

        long historyRevision() {
            return historyRevision;
        }

        String token() {
            return token;
        }

        Map<String, Object> expose() {
            final Map<String, Object> result = new LinkedHashMap<>();
            result.put("documentId", documentId);
            result.put("modelId", modelId);
            result.put("historyGeneration", historyGeneration);
            result.put("historyRevision", historyRevision);
            return result;
        }
    }

    private static final class CurrentSnapshot {
        private final String documentId;
        private final String modelId;
        private final long historyGeneration;
        private final long historyRevision;
        private final ModelTextures textures;

        CurrentSnapshot(
                final String documentId,
                final String modelId,
                final long historyGeneration,
                final long historyRevision,
                final ModelTextures textures) {
            this.documentId = documentId;
            this.modelId = modelId;
            this.historyGeneration = historyGeneration;
            this.historyRevision = historyRevision;
            this.textures = textures;
        }

        String documentId() {
            return documentId;
        }

        String modelId() {
            return modelId;
        }

        long historyGeneration() {
            return historyGeneration;
        }

        long historyRevision() {
            return historyRevision;
        }

        ModelTextures textures() {
            return textures;
        }

        Map<String, Object> expose() {
            final Map<String, Object> result = new LinkedHashMap<>();
            result.put("documentId", documentId);
            result.put("modelId", modelId);
            result.put("historyGeneration", historyGeneration);
            result.put("historyRevision", historyRevision);
            return result;
        }
    }

    private record ResolvedModelImage(String id, String groupName) {}

    private static final class TextureWriteException extends RuntimeException {
        private final String code;

        TextureWriteException(final String code, final String message) {
            super(message);
            this.code = code;
        }
    }

    private static Map<String, Object> stringMap(final Map<?, ?> raw, final String label) {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " contains a non-string key");
            }
            result.put(key, entry.getValue());
        }
        return result;
    }
}
