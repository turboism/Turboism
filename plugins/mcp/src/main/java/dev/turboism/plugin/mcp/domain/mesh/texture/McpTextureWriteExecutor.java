package dev.turboism.plugin.mcp.domain.mesh.texture;

import static dev.turboism.plugin.mcp.domain.mesh.texture.McpTextureDomain.*;

import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AtlasPageAppendPlan;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelImagePlacement;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/** Executes typed write operations for {@link McpTextureDomain}. */
public final class McpTextureWriteExecutor {

    private final McpTextureDomain domain;

    McpTextureWriteExecutor(final McpTextureDomain domain) {
        this.domain = domain;
    }

    // ---- write --------------------------------------------------------------

    Map<String, Object> writeOperation(final Map<String, Object> arguments) {
        // Per-operation fields are validated by execute* methods; this entry
        // point only requires the shared expectedState/operation keys.
        if (!arguments.containsKey("expectedState") || !arguments.containsKey("operation")) {
            throw new IllegalArgumentException("expectedState and operation are required");
        }
        final StateSnapshot expected = StateSnapshot.fromRequired(arguments.get("expectedState"));
        final CurrentSnapshot current = domain.readCurrentSnapshot();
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
            final CurrentSnapshot after = domain.readCurrentSnapshot();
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
                .map(McpTextureWriteExecutor::projectTextureInputBinding)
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
}
