package dev.turboism.plugin.mcp.domain.mesh.texture;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.quality.McpTexelDensityProjection;
import dev.turboism.plugin.mcp.geometry.quality.McpTextureProjection;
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
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.json.Json;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    static final String PROVIDER_CAPABILITY_ID = "cubism.editor-model.texture.write";
    private static final List<String> READ_SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();
    static final List<String> SUPPORTED_VERSIONS = READ_SUPPORTED_VERSIONS;

    static final int MAX_ITEMS = 8192;
    static final int MAX_NAME_LENGTH = 256;
    static final int MAX_ID_LENGTH = 256;
    static final int MAX_DIMENSION = 16384;
    static final List<Integer> ALLOWED_PREVIEW_REDUCTION_RATIOS = List.of(1, 2, 4, 8);

    static final String OP_ADD_MODEL_IMAGE_GROUP = "add_model_image_group";
    static final String OP_REMOVE_MODEL_IMAGE = "remove_model_image";
    static final String OP_ADD_TEXTURE_ATLAS = "add_texture_atlas";
    static final String OP_APPEND_TEXTURE_ATLAS_PAGES = "append_texture_atlas_pages";
    static final String OP_RESIZE_TEXTURE_ATLAS = "resize_texture_atlas";
    static final String OP_REMOVE_TEXTURE_ATLAS = "remove_texture_atlas";
    static final String OP_REMOVE_RAW_IMAGE = "remove_raw_image";
    static final String OP_REBIND_ARTMESH_TEXTURE_INPUT = "rebind_artmesh_texture_input";
    static final String OP_SET_TEXTURE_INPUT_MODE = "set_texture_input_mode";
    static final String OP_SET_PREVIEW_REDUCTION_RATIO = "set_preview_reduction_ratio";
    static final String OP_GENERATE_RAW_IMAGES_FROM_ATLAS = "generate_raw_images_from_atlas";

    private final CubismFacade cubism;
    private final McpTextureWriteExecutor writeExecutor;

    /**
     * Creates a new {@code McpTextureDomain} instance.
     *
     * @param cubism the cubism
     */
    public McpTextureDomain(final CubismFacade cubism) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.writeExecutor = new McpTextureWriteExecutor(this);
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
                        McpTextureSchemas.readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact("cubism.editor-model.texture.read", READ_SUPPORTED_VERSIONS),
                        execution,
                        arguments -> call(TEXTURES_READ, arguments)),
                McpRegisteredTool.typed(
                        McpTextureSchemas.writeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpTextureSchemas.writeVersionSupport(),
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

    private Map<String, Object> writeOperation(final Map<String, Object> arguments) {
        return writeExecutor.writeOperation(arguments);
    }

    CurrentSnapshot readCurrentSnapshot() {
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

    static String nativeFailureCode(final RuntimeException failure) {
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

    static Map<String, Object> writeFailure(final String code, final String message) {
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

    static void only(final Map<String, Object> values, final String... allowed) {
        final java.util.Set<String> names = java.util.Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) {
                throw new IllegalArgumentException("unknown argument: " + key);
            }
        }
    }

    static String boundedString(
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

    static int boundedDimension(final Map<String, Object> values, final String key) {
        final Object value = values.get(key);
        final long integer = exactNonNegativeLong(value, key);
        if (integer <= 0 || integer > MAX_DIMENSION) {
            throw new TextureWriteException(
                    "INVALID_ARGUMENT", key + " must be between 1 and " + MAX_DIMENSION + " inclusive");
        }
        return (int) integer;
    }

    static long exactNonNegativeLong(final Object raw, final String label) {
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

    // ---- state helpers ------------------------------------------------------

    static final class StateSnapshot {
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

    static final class CurrentSnapshot {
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

    record ResolvedModelImage(String id, String groupName) {}

    static final class TextureWriteException extends RuntimeException {
        final String code;

        TextureWriteException(final String code, final String message) {
            super(message);
            this.code = code;
        }
    }

    static Map<String, Object> stringMap(final Map<?, ?> raw, final String label) {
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
