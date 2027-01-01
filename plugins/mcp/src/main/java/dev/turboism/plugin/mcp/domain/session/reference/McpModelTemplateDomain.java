package dev.turboism.plugin.mcp.domain.session.reference;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.template.ModelTemplateService;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.PresetColor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Exposes Cubism native Model Template management and application over MCP without leaking host paths. */
public final class McpModelTemplateDomain {
    /** Cross-package constant or field for list. */
    public static final String LIST = "turboism.templates.list";
    /** Cross-package constant or field for create. */
    public static final String CREATE = "turboism.templates.create";
    /** Cross-package constant or field for import. */
    public static final String IMPORT = "turboism.templates.import";
    /** Cross-package constant or field for delete. */
    public static final String DELETE = "turboism.templates.delete";
    /** Cross-package constant or field for preview. */
    public static final String PREVIEW = "turboism.templates.preview";
    /** Cross-package constant or field for apply. */
    public static final String APPLY = "turboism.templates.apply";

    private static final int MAX_IMPORT_BYTES = 128 * 1024 * 1024;
    private static final String CMO3_EXTENSION = "cmo3";

    private static final String NAME_KEY = "name";
    private static final String TITLE_KEY = "title";
    private static final String DESCRIPTION_KEY = "description";
    private static final String INPUT_KEY = "inputSchema";
    private static final String OUTPUT_KEY = "outputSchema";
    private static final String ANNOTATIONS_KEY = "annotations";
    private static final String OK = "ok";
    private static final String AVAILABILITY = "availability";
    private static final String AVAILABLE = "AVAILABLE";
    private static final String UNAVAILABLE = "UNAVAILABLE";
    private static final String CODE = "code";
    private static final String MESSAGE = "message";
    private static final String CONTENT = "content";
    private static final String TYPE = "type";
    private static final String TEXT = "text";
    private static final String STRUCTURED = "structuredContent";
    private static final String IS_ERROR = "isError";

    private static final String SUCCESS = "OK";
    private static final String INVALID = "INVALID_ARGUMENT";
    private static final String DENIED = "PERMISSION_DENIED";
    private static final String GRANT_UNAVAILABLE = "GRANT_UNAVAILABLE";
    private static final String UNKNOWN = "OUTCOME_UNKNOWN";

    private static final String ARG_TEMPLATE_ID = "templateId";
    private static final String ARG_NAME = "name";
    private static final String ARG_AUTHOR = "author";
    private static final String ARG_DESCRIPTION = "description";
    private static final String ARG_OVERWRITE = "overwrite";
    private static final String ARG_GRANT_ID = "grantId";
    private static final String ARG_TARGET_MESH_IDS = "targetArtMeshIds";
    private static final String ARG_MAPPINGS = "artMeshMappings";
    private static final String ARG_REPLACE_AUTO = "replaceAutoMappings";
    private static final String ARG_ID_MERGE_MODE = "idMergeMode";
    private static final String ARG_MERGE_OPTIONS = "mergeOptions";
    private static final String ARG_PHYSICS_NAME_MERGE_MODE = "physicsNameMergeMode";
    private static final String ARG_MOTION_SYNC_NAME_MERGE_MODE = "motionSyncNameMergeMode";
    private static final String ARG_PARAM_GROUP_LABEL_COLOR = "parameterGroupLabelColor";
    private static final String ARG_PART_LABEL_COLOR = "partLabelColor";
    private static final String ARG_DEFORMER_LABEL_COLOR = "deformerLabelColor";
    private static final String ARG_ART_MESH_LABEL_COLOR = "artMeshLabelColor";
    private static final String ARG_LABEL_COLOR_MODE = "mode";
    private static final String ARG_LABEL_PRESET_COLOR = "presetColor";
    private static final String ARG_TEMPLATE_MESH_ID = "templateArtMeshId";
    private static final String ARG_TARGET_MESH_ID = "targetArtMeshId";

    private static final String OUT_TEMPLATES = "templates";
    private static final String OUT_TEMPLATE = "template";
    private static final String OUT_DELETED = "deleted";
    private static final String OUT_TEMPLATE_MESH_IDS = "templateArtMeshIds";
    private static final String OUT_TARGET_MESH_IDS = "targetArtMeshIds";
    private static final String OUT_AUTO_MAPPINGS = "autoMappings";
    private static final String OUT_TEMPLATE_DEFORMER_IDS = "templateDeformerIds";
    private static final String OUT_TEMPLATE_PARAMETER_IDS = "templateParameterIds";
    private static final String OUT_APPLIED_MAPPINGS = "appliedMappings";
    private static final String OUT_ADDED_DEFORMER_IDS = "addedDeformerIds";
    private static final String OUT_ADDED_PARAMETER_IDS = "addedParameterIds";
    private static final String OUT_TOTAL_DEFORMER_COUNT = "totalDeformerCount";
    private static final String OUT_TOTAL_PARAMETER_COUNT = "totalParameterCount";

    private static final String UNAVAILABLE_MESSAGE = "The active host has no available native Model Template provider";
    private static final String DENIED_MESSAGE = "The plugin lacks permission for Model Template operations";
    private static final String FAILURE_MESSAGE =
            "Model Template operation failed; inspect the active model and Undo history before retrying";

    private final CubismFacade cubism;
    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpModelTemplateDomain} instance.
     *
     * @param cubism the cubism
     * @param userFiles the user files
     * @param grants the grants
     * @param execution the execution
     */
    public McpModelTemplateDomain(
            final CubismFacade cubism,
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.userFiles = Objects.requireNonNull(userFiles, "userFiles");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.1.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        listDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.template.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "list",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Lists local and official Cubism Model Templates without exposing host "
                                                + "filesystem paths."))),
                        execution,
                        arguments -> listTemplates()),
                McpRegisteredTool.typed(
                        createDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.template.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "create",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Saves the active modeling document as a local Cubism Model Template."))),
                        execution,
                        this::createTemplate),
                McpRegisteredTool.typed(
                        importDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.template.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "import",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Imports a user-granted .cmo3 file into Cubism's local template library."))),
                        execution,
                        this::importTemplate),
                McpRegisteredTool.typed(
                        deleteDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.template.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "delete",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Deletes a local Cubism Model Template; official templates remain "
                                                + "read-only."))),
                        execution,
                        this::deleteTemplate),
                McpRegisteredTool.typed(
                        previewDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.template.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "preview",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Loads a template and computes native ArtMesh auto-pairings without mutating "
                                                + "the active model."))),
                        execution,
                        this::previewTemplate),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.template.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "apply",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Applies a Cubism Model Template to the active modeling document as a single "
                                                + "undoable operation."))),
                        execution,
                        this::applyTemplate)));
    }

    private Map<String, Object> listTemplates() {
        try {
            final ModelTemplateService.TemplateCatalog catalog =
                    cubism.templates().list();
            final List<Map<String, Object>> items = catalog.templates().stream()
                    .map(McpModelTemplateDomain::entryMap)
                    .toList();
            return envelope(properties(
                    entry(OK, catalog.available()),
                    entry(AVAILABILITY, catalog.available() ? AVAILABLE : UNAVAILABLE),
                    entry(CODE, catalog.available() ? SUCCESS : UNAVAILABLE),
                    entry(MESSAGE, catalog.available() ? "Listed model templates" : UNAVAILABLE_MESSAGE),
                    entry(OUT_TEMPLATES, items)));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        }
    }

    private Map<String, Object> createTemplate(final Map<String, Object> arguments) {
        final String name = nonBlankString(arguments.get(ARG_NAME));
        if (name == null) {
            return failure(INVALID, "Supply a nonblank template name");
        }
        final String author = optionalString(arguments.get(ARG_AUTHOR));
        final String description = optionalString(arguments.get(ARG_DESCRIPTION));
        final boolean overwrite = Boolean.TRUE.equals(arguments.get(ARG_OVERWRITE));
        try {
            final ModelTemplateService.TemplateEntry created = cubism.templates()
                    .create(new ModelTemplateService.CreateRequest(name, author, description, overwrite));
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, "Created local model template"),
                    entry(OUT_TEMPLATE, entryMap(created))));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid template creation arguments"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, FAILURE_MESSAGE));
        }
    }

    private Map<String, Object> importTemplate(final Map<String, Object> arguments) {
        final String name = nonBlankString(arguments.get(ARG_NAME));
        final String grantId = nonBlankString(arguments.get(ARG_GRANT_ID));
        if (name == null || grantId == null) {
            return failure(INVALID, "Supply a nonblank template name and a READ .cmo3 grantId");
        }
        final String author = optionalString(arguments.get(ARG_AUTHOR));
        final String description = optionalString(arguments.get(ARG_DESCRIPTION));
        final boolean overwrite = Boolean.TRUE.equals(arguments.get(ARG_OVERWRITE));
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease = grants.consume(session, grantId, UserFileMode.READ, CMO3_EXTENSION)) {
            final UserFileReadResult<byte[]> read =
                    execution.stage(() -> userFiles.readBytesBounded(lease.handle(), MAX_IMPORT_BYTES));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                return failure(INVALID, "Failed to read authorized .cmo3 template payload");
            }
            final byte[] cmo3Bytes = read.value().get();
            final ModelTemplateService.TemplateEntry imported = execution.ui(() -> cubism.templates()
                    .importTemplate(new ModelTemplateService.ImportRequest(
                            name, author, description, cmo3Bytes, null, overwrite)));
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, "Imported local model template"),
                    entry(OUT_TEMPLATE, entryMap(imported))));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid template import arguments"));
        } catch (IllegalStateException failure) {
            if (GRANT_UNAVAILABLE.equals(failure.getMessage())) {
                return failure(GRANT_UNAVAILABLE, "The requested file grant is absent, expired, or consumed");
            }
            return failure(UNKNOWN, safeMessage(failure, FAILURE_MESSAGE));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, FAILURE_MESSAGE));
        }
    }

    private Map<String, Object> deleteTemplate(final Map<String, Object> arguments) {
        final String templateId = nonBlankString(arguments.get(ARG_TEMPLATE_ID));
        if (templateId == null) {
            return failure(INVALID, "Supply a nonblank templateId");
        }
        try {
            final boolean deleted = cubism.templates().delete(templateId);
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, deleted ? "Deleted local model template" : "Local model template was not found"),
                    entry(ARG_TEMPLATE_ID, templateId),
                    entry(OUT_DELETED, deleted)));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid templateId"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, FAILURE_MESSAGE));
        }
    }

    private Map<String, Object> previewTemplate(final Map<String, Object> arguments) {
        final String templateId = nonBlankString(arguments.get(ARG_TEMPLATE_ID));
        if (templateId == null) {
            return failure(INVALID, "Supply a nonblank templateId");
        }
        final List<String> targetMeshIds = parseOptionalStringList(arguments.get(ARG_TARGET_MESH_IDS));
        if (targetMeshIds == null) {
            return failure(INVALID, "targetArtMeshIds must be an array of nonblank strings");
        }
        try {
            final ModelTemplateService.TemplatePreview preview =
                    cubism.templates().preview(new ModelTemplateService.PreviewRequest(templateId, targetMeshIds));
            return envelope(properties(
                    entry(OK, preview.available()),
                    entry(AVAILABILITY, preview.available() ? AVAILABLE : UNAVAILABLE),
                    entry(CODE, preview.available() ? SUCCESS : UNAVAILABLE),
                    entry(MESSAGE, preview.available() ? "Previewed model template" : UNAVAILABLE_MESSAGE),
                    entry(ARG_TEMPLATE_ID, preview.templateId()),
                    entry(OUT_TEMPLATE_MESH_IDS, preview.templateArtMeshIds()),
                    entry(OUT_TARGET_MESH_IDS, preview.targetArtMeshIds()),
                    entry(OUT_AUTO_MAPPINGS, mappingList(preview.autoMappings())),
                    entry(OUT_TEMPLATE_DEFORMER_IDS, preview.templateDeformerIds()),
                    entry(OUT_TEMPLATE_PARAMETER_IDS, preview.templateParameterIds())));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid template preview arguments"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, FAILURE_MESSAGE));
        }
    }

    private Map<String, Object> applyTemplate(final Map<String, Object> arguments) {
        final String templateId = nonBlankString(arguments.get(ARG_TEMPLATE_ID));
        if (templateId == null) {
            return failure(INVALID, "Supply a nonblank templateId");
        }
        final List<String> targetMeshIds = parseOptionalStringList(arguments.get(ARG_TARGET_MESH_IDS));
        if (targetMeshIds == null) {
            return failure(INVALID, "targetArtMeshIds must be an array of nonblank strings");
        }
        final List<ModelTemplateService.ArtMeshMapping> mappings = parseOptionalMappings(arguments.get(ARG_MAPPINGS));
        if (mappings == null) {
            return failure(INVALID, "artMeshMappings must be an array of {templateArtMeshId, targetArtMeshId} objects");
        }
        final ModelTemplateService.IdMergeMode mergeMode = parseIdMergeMode(arguments.get(ARG_ID_MERGE_MODE));
        if (mergeMode == null) {
            return failure(INVALID, "idMergeMode must be OVERWRITE or ADD");
        }
        final ModelTemplateService.MergeOptions mergeOptions = parseMergeOptions(arguments.get(ARG_MERGE_OPTIONS));
        if (mergeOptions == null) {
            return failure(INVALID, "mergeOptions contains an invalid merge mode or label-color setting");
        }
        final boolean replaceAuto = Boolean.TRUE.equals(arguments.get(ARG_REPLACE_AUTO));
        try {
            final ModelTemplateService.ApplyResult result = cubism.templates()
                    .apply(new ModelTemplateService.ApplyRequest(
                            templateId, targetMeshIds, mappings, replaceAuto, mergeMode, mergeOptions));
            return envelope(properties(
                    entry(OK, true),
                    entry(AVAILABILITY, AVAILABLE),
                    entry(CODE, SUCCESS),
                    entry(MESSAGE, "Applied model template"),
                    entry(ARG_TEMPLATE_ID, result.templateId()),
                    entry(ARG_ID_MERGE_MODE, result.idMergeMode().name()),
                    entry(OUT_APPLIED_MAPPINGS, mappingList(result.appliedMappings())),
                    entry(OUT_ADDED_DEFORMER_IDS, result.addedDeformerIds()),
                    entry(OUT_ADDED_PARAMETER_IDS, result.addedParameterIds()),
                    entry(OUT_TOTAL_DEFORMER_COUNT, result.totalDeformerCount()),
                    entry(OUT_TOTAL_PARAMETER_COUNT, result.totalParameterCount())));
        } catch (CubismPermissionException | SecurityException failure) {
            return failure(DENIED, DENIED_MESSAGE);
        } catch (UnsupportedOperationException failure) {
            return failure(UNAVAILABLE, UNAVAILABLE_MESSAGE);
        } catch (IllegalArgumentException failure) {
            return failure(INVALID, safeMessage(failure, "Invalid template application arguments"));
        } catch (RuntimeException failure) {
            return failure(UNKNOWN, safeMessage(failure, FAILURE_MESSAGE));
        }
    }

    private static Map<String, Object> listDefinition() {
        return toolDefinition(
                LIST,
                "List model templates",
                "Lists local and official Cubism Model Templates available in the host library.",
                object(Map.of()),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(OUT_TEMPLATES, array(templateEntrySchema()))),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                true,
                false,
                true);
    }

    private static Map<String, Object> createDefinition() {
        return toolDefinition(
                CREATE,
                "Create model template",
                "Exports the active modeling document into Cubism's local model template library without dialogs.",
                object(
                        properties(
                                entry(ARG_NAME, stringSchema()),
                                entry(ARG_AUTHOR, stringSchema()),
                                entry(ARG_DESCRIPTION, stringSchema()),
                                entry(ARG_OVERWRITE, booleanSchema())),
                        List.of(ARG_NAME)),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(OUT_TEMPLATE, templateEntrySchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                false,
                false);
    }

    private static Map<String, Object> importDefinition() {
        return toolDefinition(
                IMPORT,
                "Import model template",
                "Imports a user-authorized .cmo3 file grant into Cubism's local model template library.",
                object(
                        properties(
                                entry(ARG_GRANT_ID, id()),
                                entry(ARG_NAME, stringSchema()),
                                entry(ARG_AUTHOR, stringSchema()),
                                entry(ARG_DESCRIPTION, stringSchema()),
                                entry(ARG_OVERWRITE, booleanSchema())),
                        List.of(ARG_GRANT_ID, ARG_NAME)),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(OUT_TEMPLATE, templateEntrySchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                false,
                false);
    }

    private static Map<String, Object> deleteDefinition() {
        return toolDefinition(
                DELETE,
                "Delete local model template",
                "Deletes a local user model template by templateId. Official templates are read-only.",
                object(properties(entry(ARG_TEMPLATE_ID, id())), List.of(ARG_TEMPLATE_ID)),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(ARG_TEMPLATE_ID, stringSchema()),
                                entry(OUT_DELETED, booleanSchema())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                true,
                false);
    }

    private static Map<String, Object> previewDefinition() {
        return toolDefinition(
                PREVIEW,
                "Preview model template",
                "Inspects a template's ArtMeshes, deformers, and parameters and computes native auto-pairings against the active model without mutating it.",
                object(
                        properties(entry(ARG_TEMPLATE_ID, id()), entry(ARG_TARGET_MESH_IDS, array(id()))),
                        List.of(ARG_TEMPLATE_ID)),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(ARG_TEMPLATE_ID, stringSchema()),
                                entry(OUT_TEMPLATE_MESH_IDS, array(stringSchema())),
                                entry(OUT_TARGET_MESH_IDS, array(stringSchema())),
                                entry(OUT_AUTO_MAPPINGS, array(mappingSchema())),
                                entry(OUT_TEMPLATE_DEFORMER_IDS, array(stringSchema())),
                                entry(OUT_TEMPLATE_PARAMETER_IDS, array(stringSchema()))),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                true,
                false,
                true);
    }

    private static Map<String, Object> applyDefinition() {
        return toolDefinition(
                APPLY,
                "Apply model template",
                "Applies a native Cubism Model Template to the active modeling document in one standalone Undo group, creating deformers, parameter bindings, and deformations.",
                object(
                        properties(
                                entry(ARG_TEMPLATE_ID, id()),
                                entry(ARG_TARGET_MESH_IDS, array(id())),
                                entry(ARG_MAPPINGS, array(mappingSchema())),
                                entry(ARG_REPLACE_AUTO, booleanSchema()),
                                entry(ARG_ID_MERGE_MODE, enumSchema(List.of("OVERWRITE", "ADD"))),
                                entry(ARG_MERGE_OPTIONS, mergeOptionsSchema())),
                        List.of(ARG_TEMPLATE_ID)),
                object(
                        properties(
                                entry(OK, booleanSchema()),
                                entry(AVAILABILITY, enumSchema(List.of(AVAILABLE, UNAVAILABLE))),
                                entry(CODE, stringSchema()),
                                entry(MESSAGE, stringSchema()),
                                entry(ARG_TEMPLATE_ID, stringSchema()),
                                entry(ARG_ID_MERGE_MODE, stringSchema()),
                                entry(OUT_APPLIED_MAPPINGS, array(mappingSchema())),
                                entry(OUT_ADDED_DEFORMER_IDS, array(stringSchema())),
                                entry(OUT_ADDED_PARAMETER_IDS, array(stringSchema())),
                                entry(OUT_TOTAL_DEFORMER_COUNT, nonNegativeInteger()),
                                entry(OUT_TOTAL_PARAMETER_COUNT, nonNegativeInteger())),
                        List.of(OK, AVAILABILITY, CODE, MESSAGE)),
                false,
                false,
                false);
    }

    private static Map<String, Object> toolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> outputSchema,
            final boolean readOnly,
            final boolean destructive,
            final boolean idempotent) {
        return properties(
                entry(NAME_KEY, name),
                entry(TITLE_KEY, title),
                entry(DESCRIPTION_KEY, description),
                entry(INPUT_KEY, inputSchema),
                entry(OUTPUT_KEY, outputSchema),
                entry(
                        ANNOTATIONS_KEY,
                        Map.of(
                                "readOnlyHint", readOnly,
                                "destructiveHint", destructive,
                                "idempotentHint", idempotent,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> templateEntrySchema() {
        return object(properties(
                entry("id", stringSchema()),
                entry("name", stringSchema()),
                entry("scope", enumSchema(List.of("LOCAL", "OFFICIAL"))),
                entry("author", stringSchema()),
                entry("description", stringSchema()),
                entry("hasThumbnail", booleanSchema()),
                entry("attachmentCount", nonNegativeInteger())));
    }

    private static Map<String, Object> mappingSchema() {
        return object(
                properties(entry(ARG_TEMPLATE_MESH_ID, id()), entry(ARG_TARGET_MESH_ID, id())),
                List.of(ARG_TEMPLATE_MESH_ID, ARG_TARGET_MESH_ID));
    }

    private static Map<String, Object> mergeOptionsSchema() {
        final Map<String, Object> nameMerge = enumSchema(List.of("SKIP", "RENAME"));
        final Map<String, Object> labelColorSetting = object(
                properties(
                        entry(
                                ARG_LABEL_COLOR_MODE,
                                enumSchema(List.of("USE_SPECIFIED", "USE_TEMPLATE", "USE_ORIGINAL"))),
                        entry(
                                ARG_LABEL_PRESET_COLOR,
                                enumSchema(List.of("RED", "ORANGE", "YELLOW", "GREEN", "BLUE", "PURPLE", "GRAY")))),
                List.of(ARG_LABEL_COLOR_MODE));
        return object(
                properties(
                        entry(ARG_PHYSICS_NAME_MERGE_MODE, nameMerge),
                        entry(ARG_MOTION_SYNC_NAME_MERGE_MODE, nameMerge),
                        entry(ARG_PARAM_GROUP_LABEL_COLOR, labelColorSetting),
                        entry(ARG_PART_LABEL_COLOR, labelColorSetting),
                        entry(ARG_DEFORMER_LABEL_COLOR, labelColorSetting),
                        entry(ARG_ART_MESH_LABEL_COLOR, labelColorSetting)),
                List.of());
    }

    private static Map<String, Object> entryMap(final ModelTemplateService.TemplateEntry item) {
        final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("id", item.id());
        map.put("name", item.name());
        map.put("scope", item.scope().name());
        map.put("author", item.author());
        map.put("description", item.description());
        map.put("hasThumbnail", item.hasThumbnail());
        map.put("attachmentCount", item.attachmentCount());
        return map;
    }

    private static List<Map<String, Object>> mappingList(final List<ModelTemplateService.ArtMeshMapping> items) {
        return items.stream()
                .map(m -> properties(
                        entry(ARG_TEMPLATE_MESH_ID, m.templateArtMeshId()),
                        entry(ARG_TARGET_MESH_ID, m.targetArtMeshId())))
                .toList();
    }

    private static String nonBlankString(final Object raw) {
        return raw instanceof String text && !text.isBlank() ? text.trim() : null;
    }

    private static String optionalString(final Object raw) {
        return raw instanceof String text ? text : "";
    }

    private static List<String> parseOptionalStringList(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            return null;
        }
        final ArrayList<String> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) {
                return null;
            }
            out.add(text);
        }
        return List.copyOf(out);
    }

    private static List<ModelTemplateService.ArtMeshMapping> parseOptionalMappings(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            return null;
        }
        final ArrayList<ModelTemplateService.ArtMeshMapping> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                return null;
            }
            final String templateMeshId = nonBlankString(map.get(ARG_TEMPLATE_MESH_ID));
            final String targetMeshId = nonBlankString(map.get(ARG_TARGET_MESH_ID));
            if (templateMeshId == null || targetMeshId == null) {
                return null;
            }
            out.add(new ModelTemplateService.ArtMeshMapping(templateMeshId, targetMeshId));
        }
        return List.copyOf(out);
    }

    private static ModelTemplateService.IdMergeMode parseIdMergeMode(final Object raw) {
        if (raw == null) {
            return ModelTemplateService.IdMergeMode.OVERWRITE;
        }
        if (!(raw instanceof String text)) {
            return null;
        }
        try {
            return ModelTemplateService.IdMergeMode.valueOf(text.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static ModelTemplateService.MergeOptions parseMergeOptions(final Object raw) {
        if (raw == null) {
            return ModelTemplateService.MergeOptions.defaults();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        final ModelTemplateService.NameMergeMode physics =
                parseOptionalNameMergeMode(map.get(ARG_PHYSICS_NAME_MERGE_MODE));
        if (map.containsKey(ARG_PHYSICS_NAME_MERGE_MODE) && physics == null) {
            return null;
        }
        final ModelTemplateService.NameMergeMode motionSync =
                parseOptionalNameMergeMode(map.get(ARG_MOTION_SYNC_NAME_MERGE_MODE));
        if (map.containsKey(ARG_MOTION_SYNC_NAME_MERGE_MODE) && motionSync == null) {
            return null;
        }
        final ModelTemplateService.LabelColorMergeSetting paramGroup =
                parseOptionalLabelColorSetting(map.get(ARG_PARAM_GROUP_LABEL_COLOR));
        if (map.containsKey(ARG_PARAM_GROUP_LABEL_COLOR) && paramGroup == null) {
            return null;
        }
        final ModelTemplateService.LabelColorMergeSetting part =
                parseOptionalLabelColorSetting(map.get(ARG_PART_LABEL_COLOR));
        if (map.containsKey(ARG_PART_LABEL_COLOR) && part == null) {
            return null;
        }
        final ModelTemplateService.LabelColorMergeSetting deformer =
                parseOptionalLabelColorSetting(map.get(ARG_DEFORMER_LABEL_COLOR));
        if (map.containsKey(ARG_DEFORMER_LABEL_COLOR) && deformer == null) {
            return null;
        }
        final ModelTemplateService.LabelColorMergeSetting artMesh =
                parseOptionalLabelColorSetting(map.get(ARG_ART_MESH_LABEL_COLOR));
        if (map.containsKey(ARG_ART_MESH_LABEL_COLOR) && artMesh == null) {
            return null;
        }
        return new ModelTemplateService.MergeOptions(physics, motionSync, paramGroup, part, deformer, artMesh);
    }

    private static ModelTemplateService.NameMergeMode parseOptionalNameMergeMode(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            return null;
        }
        try {
            return ModelTemplateService.NameMergeMode.valueOf(text.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static ModelTemplateService.LabelColorMergeSetting parseOptionalLabelColorSetting(final Object raw) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            return null;
        }
        if (!(map.get(ARG_LABEL_COLOR_MODE) instanceof String modeText)) {
            return null;
        }
        final ModelTemplateService.LabelColorMergeMode mode;
        try {
            mode = ModelTemplateService.LabelColorMergeMode.valueOf(
                    modeText.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        final Object rawPreset = map.get(ARG_LABEL_PRESET_COLOR);
        final NativeLabelColor color;
        if (rawPreset == null) {
            color = new NativeLabelColor.Default();
        } else if (rawPreset instanceof String presetText) {
            try {
                color = new NativeLabelColor.Preset(
                        PresetColor.valueOf(presetText.trim().toUpperCase()));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        } else {
            return null;
        }
        return new ModelTemplateService.LabelColorMergeSetting(mode, color);
    }

    private static String safeMessage(final Throwable failure, final String fallback) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? fallback : msg;
    }

    private static Map<String, Object> failure(final String code, final String message) {
        return envelope(properties(
                entry(OK, false), entry(AVAILABILITY, UNAVAILABLE), entry(CODE, code), entry(MESSAGE, message)));
    }

    private static Map<String, Object> envelope(final Map<String, Object> output) {
        return Map.of(
                CONTENT,
                List.of(Map.of(TYPE, TEXT, TEXT, Json.stringify(output))),
                STRUCTURED,
                output,
                IS_ERROR,
                !Boolean.TRUE.equals(output.get(OK)));
    }
}
