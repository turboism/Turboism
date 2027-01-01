package dev.turboism.plugin.mcp.domain.mesh.texture;

import static dev.turboism.plugin.mcp.domain.mesh.texture.McpTextureDomain.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.geometry.quality.McpTexelDensityProjection;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.sdk.cubism.model.AtlasPageAppendPlan;
import java.util.List;
import java.util.Map;

/** Tool schemas and version-support descriptors backing {@link McpTextureDomain}. */
public final class McpTextureSchemas {

    private McpTextureSchemas() {}

    // ---- tool definitions ---------------------------------------------------

    static Map<String, Object> readDefinition() {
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

    static Map<String, Object> writeDefinition() {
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

    static McpVersionSupport writeVersionSupport() {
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
}
