package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpWriteResults.toolResult;

import dev.turboism.plugin.mcp.domain.common.McpDomainConstants;
import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSchema;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpReferenceGraphSupport;
import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeletePreview;
import dev.turboism.sdk.cubism.model.relations.ModelObjectDeletePreviewRequest;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceNodeKind;
import dev.turboism.sdk.cubism.model.relations.ModelReferencePage;
import dev.turboism.sdk.cubism.model.relations.ModelReferenceQuery;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The production MCP domain surface for model objects in the active Cubism document.
 *
 * <p>Exposes typed {@value #READ} and {@value #WRITE} tools registered with exact input/output
 * schemas and {@link McpExecutionAffinity#UI_THREAD} so they join {@code
 * turboism.transaction.execute} natively. Every write requires compare-and-swap {@code
 * expectedState} validation before mutation, and {@code delete} requires explicit {@code
 * confirmDelete=true}.
 */
public final class McpProductionDomainCatalog {

    /** Cross-package constant or field for read. */
    public static final String READ = "turboism.model_objects.read";
    /** Cross-package constant or field for write. */
    public static final String WRITE = "turboism.model_objects.write";
    /** Cross-package constant or field for active document. */
    public static final String ACTIVE_DOCUMENT = McpDomainConstants.ACTIVE_DOCUMENT_URI;
    /** Cross-package constant or field for canvas hints. */
    public static final String CANVAS_HINTS = "turboism://active/canvas/hints";
    /** Cross-package constant or field for model overview. */
    public static final String MODEL_OVERVIEW = McpDomainConstants.MODEL_OVERVIEW_URI;
    /** Cross-package constant or field for model hierarchy. */
    public static final String MODEL_HIERARCHY = "turboism://active/model/hierarchy";
    /** Cross-package constant or field for clip masks. */
    public static final String CLIP_MASKS = McpDomainConstants.CLIP_MASKS_URI;

    private static final String READ_CAPABILITY_ID = "cubism.editor-model.model-objects.read";
    private static final String WRITE_CAPABILITY_ID = "cubism.editor-model.model-objects.write";
    private static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private static final String BOUNDS_KEY = "bounds";
    private static final List<String> FLAT_BOUNDS_KEYS = List.of("originX", "originY", "width", "height");
    private static final String FULL_DOCUMENT = ACTIVE_DOCUMENT + "?view=full";

    private final McpTools legacyTools;
    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Map<String, Object> readInputSchema;
    private final Map<String, Object> writeInputSchema;

    /**
     * Creates a new {@code McpProductionDomainCatalog} instance.
     *
     * @param legacyTools the legacy tools
     */
    public McpProductionDomainCatalog(final McpTools legacyTools) {
        this.legacyTools = Objects.requireNonNull(legacyTools, "legacyTools");
        this.cubism = Objects.requireNonNull(legacyTools.cubism(), "cubism");
        this.execution = Objects.requireNonNull(legacyTools.execution(), "execution");
        this.readInputSchema = readInputSchema();
        this.writeInputSchema = writeInputSchema();
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        readVersionSupport(),
                        execution,
                        this::readObjects),
                McpRegisteredTool.typed(
                        writeDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        writeVersionSupport(),
                        execution,
                        this::writeObject)));
    }

    /**
     * Handles resource catalog.
     *
     * @return the result
     */
    public McpResourceCatalog resourceCatalog() {
        return new McpResourceCatalog(resources(), List.of(), this::read);
    }

    List<Map<String, Object>> toolDefinitions() {
        return List.of(readDefinition(), writeDefinition());
    }

    /**
     * Handles call.
     *
     * @param name the name
     * @param arguments the arguments
     * @return the result
     */
    public Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        final Map<String, Object> checked = arguments == null ? Map.of() : arguments;
        return switch (Objects.requireNonNull(name, "name")) {
            case READ -> execution.ui(() -> readObjects(checked));
            case WRITE -> execution.ui(() -> writeObject(checked));
            default -> throw new IllegalArgumentException("Unknown MCP tool: " + name);
        };
    }

    /**
     * Handles resources.
     *
     * @return result of resources
     */
    public List<Map<String, Object>> resources() {
        return List.of(
                resource(
                        ACTIVE_DOCUMENT,
                        "Active document",
                        "Active identity, selection, and active canvas hints. Append ?view=full for the full snapshot."),
                resource(
                        CANVAS_HINTS,
                        "Active canvas hints",
                        "Active bottom-right Cubism canvas overlay warnings and hints."),
                resource(MODEL_OVERVIEW, "Active model overview", "Model objects and selection. " + McpListQuery.HELP),
                resource(MODEL_HIERARCHY, "Active model hierarchy", "The active model object hierarchy."),
                resource(
                        CLIP_MASKS,
                        "Active model clip masks",
                        "Clip-mask targets with ordered sources. " + McpListQuery.HELP));
    }

    /**
     * Handles read.
     *
     * @param uri uri
     * @return result of read
     */
    public List<Map<String, Object>> read(final String uri) {
        final Map<String, Object> content =
                switch (uri) {
                    case ACTIVE_DOCUMENT -> legacyTools.activeDocumentSummary();
                    case CANVAS_HINTS -> legacyTools.canvasHintsRead();
                    case FULL_DOCUMENT -> invoke(McpTools.MODEL_SNAPSHOT_GET, Map.of());
                    case MODEL_HIERARCHY -> invoke(McpTools.MODEL_HIERARCHY_GET, Map.of());
                    default ->
                        switch (McpListQuery.base(uri)) {
                            case MODEL_OVERVIEW -> legacyTools.overview(McpListQuery.parse(uri));
                            case CLIP_MASKS -> legacyTools.clipMasksList(Map.of(), McpListQuery.parse(uri));
                            default -> throw new McpResourceCatalog.ResourceNotFound(uri);
                        };
                };
        return List.of(linked(
                entry("uri", uri),
                entry("mimeType", "application/json"),
                entry("text", McpJsonSupport.stringify(content))));
    }

    // ---- read tool ----------------------------------------------------------

    private Map<String, Object> readObjects(final Map<String, Object> arguments) {
        try {
            final Map<String, Object> checked = stringMap(arguments, "arguments");
            if (!McpJsonSchema.validates(checked, readInputSchema)) {
                final String reason = McpJsonSchema.explain(checked, readInputSchema);
                return toolResult(
                        readFailure(
                                "INVALID_ARGUMENT",
                                "Model-object read arguments must match inputSchema"
                                        + (reason == null ? "" : ": " + reason)),
                        true);
            }
            final String operation = McpToolArgParsers.requiredNonBlankString(checked, "operation");
            final McpExpectedState.Snapshot state = McpExpectedState.capture(cubism);
            return switch (operation) {
                case "list" -> {
                    final Map<String, Object> query = new LinkedHashMap<>();
                    if (checked.containsKey("kind") && checked.get("kind") != null) {
                        query.put("kind", checked.get("kind"));
                    }
                    final Map<String, Object> raw = invokeOnUi(McpTools.LIST, query);
                    if (!Boolean.TRUE.equals(raw.get("ok"))) {
                        yield toolResult(readFailureFromLegacy(raw), true);
                    }
                    // Catalog snapshot raw map stores objects as List<Map<String, Object>>.
                    @SuppressWarnings("unchecked")
                    final List<Map<String, Object>> objects = (List<Map<String, Object>>) raw.get("objects");
                    yield toolResult(
                            linked(
                                    entry("ok", true),
                                    entry("operation", "list"),
                                    entry("state", state.toMap()),
                                    entry("count", objects.size()),
                                    entry("objects", objects)),
                            false);
                }
                case "get" -> {
                    final String kind = McpToolArgParsers.requiredNonBlankString(checked, "kind");
                    final String id = McpToolArgParsers.requiredNonBlankString(checked, "id");
                    final Map<String, Object> raw = invokeOnUi(McpTools.LIST, Map.of("kind", kind));
                    if (!Boolean.TRUE.equals(raw.get("ok"))) {
                        yield toolResult(readFailureFromLegacy(raw), true);
                    }
                    // Catalog snapshot raw map stores objects as List<Map<String, Object>>.
                    @SuppressWarnings("unchecked")
                    final List<Map<String, Object>> objects = (List<Map<String, Object>>) raw.get("objects");
                    final Map<String, Object> found = objects.stream()
                            .filter(item -> id.equals(item.get("id")) && kind.equals(item.get("kind")))
                            .findFirst()
                            .orElse(null);
                    if (found == null) {
                        yield toolResult(readFailure("NOT_FOUND", "Model object not found: " + kind + "/" + id), true);
                    }
                    yield toolResult(
                            linked(
                                    entry("ok", true),
                                    entry("operation", "get"),
                                    entry("state", state.toMap()),
                                    entry("object", found)),
                            false);
                }
                case "preview_delete" -> {
                    final ModelObjectKind kind = McpReferenceGraphSupport.parseObjectKind(
                            McpToolArgParsers.requiredNonBlankString(checked, "kind"));
                    final String id = McpToolArgParsers.requiredNonBlankString(checked, "id");
                    final ModelObjectDeletePolicy policy = McpReferenceGraphSupport.parsePolicy(
                            checked.get("policy"), ModelObjectDeletePolicy.REJECT_REFERENCED);
                    final ModelObjectDeletePreviewRequest request = new ModelObjectDeletePreviewRequest(
                            new ModelObjectReference(kind, id),
                            policy,
                            McpReferenceGraphSupport.parseCategories(checked.get("categories")),
                            McpReferenceGraphSupport.parseCursor(checked.get("cursor")),
                            McpReferenceGraphSupport.parseLimit(checked.get("limit")));
                    final ModelObjectDeletePreview preview = legacyTools.service.previewDelete(request);
                    final LinkedHashMap<String, Object> payload = linked(
                            entry("ok", true), entry("operation", "preview_delete"), entry("state", state.toMap()));
                    payload.putAll(McpReferenceGraphSupport.projectDeletePreview(preview));
                    yield toolResult(payload, false);
                }
                case "relations" -> {
                    final ModelReferenceNodeKind kind = McpReferenceGraphSupport.parseNodeKind(
                            McpToolArgParsers.requiredNonBlankString(checked, "kind"));
                    final String id = McpToolArgParsers.requiredNonBlankString(checked, "id");
                    final ModelReferenceQuery query = new ModelReferenceQuery(
                            kind,
                            id,
                            McpReferenceGraphSupport.parseDirection(checked.get("direction")),
                            McpReferenceGraphSupport.parseRoles(checked.get("roles")),
                            McpReferenceGraphSupport.parseCursor(checked.get("cursor")),
                            McpReferenceGraphSupport.parseLimit(checked.get("limit")));
                    final ModelReferencePage page = legacyTools.service.queryRelations(query);
                    final LinkedHashMap<String, Object> payload =
                            linked(entry("ok", true), entry("operation", "relations"), entry("state", state.toMap()));
                    payload.putAll(McpReferenceGraphSupport.projectRelationPage(page));
                    yield toolResult(payload, false);
                }
                default ->
                    toolResult(
                            readFailure(
                                    "INVALID_ARGUMENT", "operation must be list, get, preview_delete, or relations"),
                            true);
            };
        } catch (McpExpectedState.ValidationException failure) {
            return toolResult(readFailure(failure.code(), failure.getMessage()), true);
        } catch (ModelObjectOperationException failure) {
            return toolResult(readFailure(failure.code().name(), McpJsonSupport.safeMessage(failure)), true);
        } catch (IllegalArgumentException failure) {
            return toolResult(readFailure("INVALID_ARGUMENT", McpJsonSupport.safeMessage(failure)), true);
        } catch (RuntimeException failure) {
            return toolResult(readFailure("FAILED", McpJsonSupport.safeMessage(failure)), true);
        }
    }

    // ---- write tool ---------------------------------------------------------

    private Map<String, Object> writeObject(final Map<String, Object> arguments) {
        String operation = "write";
        try {
            final Map<String, Object> checked = stringMap(arguments, "arguments");
            if (checked.get("operation") instanceof String op && !op.isBlank()) {
                operation = op;
            }
            if (!McpJsonSchema.validates(checked, writeInputSchema)) {
                final String reason = McpJsonSchema.explain(checked, writeInputSchema);
                return toolResult(
                        writeFailure(
                                operation,
                                "NOT_APPLIED",
                                "INVALID_ARGUMENT",
                                "Model-object write arguments must match inputSchema"
                                        + (reason == null ? "" : ": " + reason)),
                        true);
            }
            final McpExpectedState.Snapshot before = McpExpectedState.verify(cubism, checked.get("expectedState"));
            if ("delete".equals(operation) && !Boolean.TRUE.equals(checked.get("confirmDelete"))) {
                return toolResult(
                        writeFailure(
                                operation,
                                "NOT_APPLIED",
                                "CONFIRM_DELETE_REQUIRED",
                                "Deletion requires explicit confirmDelete=true"),
                        true);
            }
            final LinkedHashMap<String, Object> legacyArgs = new LinkedHashMap<>(checked);
            legacyArgs.remove("operation");
            legacyArgs.remove("expectedState");
            legacyArgs.remove("confirmDelete");

            final String boundsError = normalizeWarpBounds(legacyArgs);
            if (boundsError != null) {
                return toolResult(writeFailure(operation, "NOT_APPLIED", "INVALID_ARGUMENT", boundsError), true);
            }

            final String legacyName =
                    switch (operation) {
                        case "create" -> McpTools.CREATE;
                        case "rename" -> McpTools.RENAME;
                        case "reparent" -> McpTools.REPARENT;
                        case "reparent_part_meshes" -> McpTools.REPARENT_PART_MESHES;
                        case "delete" -> McpTools.DELETE;
                        default -> null;
                    };
            if (legacyName == null) {
                return toolResult(
                        writeFailure(
                                operation,
                                "NOT_APPLIED",
                                "INVALID_ARGUMENT",
                                "operation must be create, rename, reparent, reparent_part_meshes, or delete"),
                        true);
            }

            final Map<String, Object> raw = invokeOnUi(legacyName, legacyArgs);
            if (!Boolean.TRUE.equals(raw.get("ok"))) {
                final Map<String, Object> error = raw.get("error") instanceof Map<?, ?> map
                        ? stringMap(map, "error")
                        : Map.of("code", "FAILED", "message", "Model object operation failed");
                final String code = String.valueOf(error.getOrDefault("code", "FAILED"));
                final String message = String.valueOf(error.getOrDefault("message", "Model object operation failed"));
                final String outcome = raw.get("outcome") instanceof String rawOutcome && !rawOutcome.isBlank()
                        ? rawOutcome
                        : (isPreMutationRejection(code) ? "NOT_APPLIED" : "OUTCOME_UNKNOWN");
                return toolResult(writeFailure(operation, outcome, code, message), true);
            }

            final LinkedHashMap<String, Object> payload = new LinkedHashMap<>();
            payload.put("ok", true);
            payload.put("operation", operation);
            payload.put("retryable", false);
            if (raw.containsKey("object")) {
                payload.put("object", raw.get("object"));
            }
            if (raw.containsKey("createdObjectId")) {
                payload.put("createdObjectId", raw.get("createdObjectId"));
            } else if (raw.get("object") instanceof Map<?, ?> objMap && objMap.get("id") instanceof String createdId) {
                if ("create".equals(operation)) {
                    payload.put("createdObjectId", createdId);
                }
            }
            if (raw.containsKey("kind")) {
                payload.put("kind", raw.get("kind"));
            } else if (raw.get("object") instanceof Map<?, ?> objMap && objMap.get("kind") instanceof String kind) {
                if ("create".equals(operation)) {
                    payload.put("kind", kind);
                }
            }
            if (raw.containsKey("deleted")) {
                payload.put("deleted", raw.get("deleted"));
            }
            if (raw.containsKey("target")) {
                payload.put("target", raw.get("target"));
            }
            if (raw.containsKey("policy")) {
                payload.put("policy", raw.get("policy"));
            }
            if (raw.containsKey("matchedPartCount")) {
                payload.put("matchedPartCount", raw.get("matchedPartCount"));
            }
            if (raw.containsKey("reparentedCount")) {
                payload.put("reparentedCount", raw.get("reparentedCount"));
            }
            if (raw.containsKey("targetParent")) {
                payload.put("targetParent", raw.get("targetParent"));
            }
            if ("APPLIED_WITH_READBACK_WARNING".equals(raw.get("outcome"))) {
                payload.put("outcome", "APPLIED_WITH_READBACK_WARNING");
                payload.put("postState", null);
                payload.put(
                        "readbackWarning",
                        String.valueOf(raw.getOrDefault(
                                "readbackWarning",
                                "The operation applied but post-commit readback reported a warning")));
                payload.put(
                        "diagnosticId",
                        String.valueOf(raw.getOrDefault(
                                "diagnosticId", UUID.randomUUID().toString())));
                return toolResult(payload, false);
            }

            try {
                final McpExpectedState.Snapshot after = McpExpectedState.capture(cubism);
                if (!after.documentId().equals(before.documentId())
                        || !after.modelId().equals(before.modelId())) {
                    throw new IllegalStateException("Active model changed during readback");
                }
                payload.put("outcome", "APPLIED");
                payload.put("postState", after.toMap());
            } catch (RuntimeException readbackFailure) {
                payload.put("outcome", "APPLIED_WITH_READBACK_WARNING");
                payload.put("postState", null);
                payload.put(
                        "readbackWarning",
                        "Native write completed, but postState could not be read; read again before another write");
                payload.put("diagnosticId", UUID.randomUUID().toString());
            }
            return toolResult(payload, false);
        } catch (McpExpectedState.ValidationException failure) {
            return toolResult(writeFailure(operation, "NOT_APPLIED", failure.code(), failure.getMessage()), true);
        } catch (IllegalArgumentException failure) {
            return toolResult(
                    writeFailure(operation, "NOT_APPLIED", "INVALID_ARGUMENT", McpJsonSupport.safeMessage(failure)),
                    true);
        } catch (RuntimeException failure) {
            return toolResult(
                    writeFailure(operation, "OUTCOME_UNKNOWN", "FAILED", McpJsonSupport.safeMessage(failure)), true);
        }
    }

    private static boolean isPreMutationRejection(final String code) {
        return "INVALID_ARGUMENT".equals(code)
                || "NOT_FOUND".equals(code)
                || "PERMISSION_DENIED".equals(code)
                || "REJECTED".equals(code)
                || "STALE".equals(code);
    }

    private static String normalizeWarpBounds(final Map<String, Object> arguments) {
        if (!arguments.containsKey(BOUNDS_KEY)) {
            return null;
        }
        for (String flatKey : FLAT_BOUNDS_KEYS) {
            if (arguments.containsKey(flatKey)) {
                return "warp_deformer create must not combine bounds with " + flatKey;
            }
        }
        final Map<String, Object> bounds = object(arguments.remove(BOUNDS_KEY), BOUNDS_KEY);
        arguments.put("originX", bounds.get("x"));
        arguments.put("originY", bounds.get("y"));
        arguments.put("width", bounds.get("width"));
        arguments.put("height", bounds.get("height"));
        return null;
    }

    private Map<String, Object> invoke(final String name, final Map<String, Object> arguments) {
        final Map<String, Object> response = legacyTools.call(name, arguments);
        return extractStructured(response);
    }

    private Map<String, Object> invokeOnUi(final String name, final Map<String, Object> arguments) {
        final Map<String, Object> response = legacyTools.callOnUi(name, arguments);
        return extractStructured(response);
    }

    private static Map<String, Object> extractStructured(final Map<String, Object> response) {
        final Object structured = response.get("structuredContent");
        if (!(structured instanceof Map<?, ?> raw)) {
            throw new IllegalStateException("Internal MCP tool did not return structured content");
        }
        return stringMap(raw, "structuredContent");
    }

    private static Map<String, Object> readFailure(final String code, final String message) {
        return linked(entry("ok", false), entry("code", code), entry("message", message));
    }

    private static Map<String, Object> readFailureFromLegacy(final Map<String, Object> raw) {
        final Map<String, Object> error = raw.get("error") instanceof Map<?, ?> map
                ? stringMap(map, "error")
                : Map.of("code", "FAILED", "message", "Model object read failed");
        return readFailure(
                String.valueOf(error.getOrDefault("code", "FAILED")),
                String.valueOf(error.getOrDefault("message", "Model object read failed")));
    }

    private static Map<String, Object> writeFailure(
            final String operation, final String outcome, final String code, final String message) {
        final LinkedHashMap<String, Object> output = linked(
                entry("ok", false),
                entry("operation", operation),
                entry("outcome", outcome),
                entry("retryable", false),
                entry("error", linked(entry("code", code), entry("message", message))));
        if ("OUTCOME_UNKNOWN".equals(outcome)) {
            output.put("diagnosticId", UUID.randomUUID().toString());
        }
        return output;
    }

    // ---- version support ----------------------------------------------------

    private static McpVersionSupport readVersionSupport() {
        return McpVersionSupport.exact(
                READ_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "list",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Typed UI-thread model object listing."),
                        McpVersionSupport.OperationSupport.available(
                                "get",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Typed UI-thread model object lookup."),
                        McpVersionSupport.OperationSupport.available(
                                "preview_delete",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Read-only revision-bound deletion impact preview."),
                        McpVersionSupport.OperationSupport.available(
                                "relations",
                                McpOperationEffect.READ,
                                true,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Read-only paginated bidirectional reference graph query.")));
    }

    private static McpVersionSupport writeVersionSupport() {
        return McpVersionSupport.exact(
                WRITE_CAPABILITY_ID,
                SUPPORTED_VERSIONS,
                List.of("create", "rename", "reparent", "reparent_part_meshes", "delete").stream()
                        .map(op -> McpVersionSupport.OperationSupport.available(
                                op,
                                McpOperationEffect.UNDOABLE_WRITE,
                                true,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Typed undoable model-object write eligible for turboism.transaction.execute."))
                        .toList());
    }

    // ---- tool definitions & exact schemas -----------------------------------

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read model objects"),
                entry(
                        "description",
                        "Lists or looks up Parts, ArtMeshes, Warp Deformers, and Rotation Deformers, previews "
                                + "deletion impacts (preview_delete), or queries bidirectional object/parameter/"
                                + "physics reference graphs (relations) in the active Cubism model together with a "
                                + "compare-and-swap state token for turboism.model_objects.write."),
                entry("inputSchema", readInputSchema()),
                entry("outputSchema", readOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true)));
    }

    private static Map<String, Object> writeDefinition() {
        return linked(
                entry("name", WRITE),
                entry("title", "Write model object"),
                entry(
                        "description",
                        "Applies one typed, undoable model-object mutation (create, rename, reparent, "
                                + "reparent_part_meshes, or delete) to the active Cubism model. Requires expectedState "
                                + "matching the current document, model, and history revision. Deletion requires "
                                + "explicit confirmDelete=true. Eligible for turboism.transaction.execute."),
                entry("inputSchema", writeInputSchema()),
                entry("outputSchema", writeOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", true,
                                "idempotentHint", false)));
    }

    private static Map<String, Object> readInputSchema() {
        return linked(entry(
                "oneOf",
                List.of(
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("list"))),
                                        entry("kind", readKindSchema())),
                                List.of("operation")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("get"))),
                                        entry("kind", readKindSchema()),
                                        entry("id", stringSchema())),
                                List.of("operation", "kind", "id")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("preview_delete"))),
                                        entry("kind", McpReferenceGraphSupport.objectKindSchema()),
                                        entry("id", stringSchema()),
                                        entry("policy", McpReferenceGraphSupport.policySchema()),
                                        entry("categories", McpReferenceGraphSupport.categoriesArraySchema()),
                                        entry("cursor", McpReferenceGraphSupport.cursorSchema()),
                                        entry("limit", McpReferenceGraphSupport.limitSchema())),
                                List.of("operation", "kind", "id")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("relations"))),
                                        entry("kind", McpReferenceGraphSupport.nodeKindSchema()),
                                        entry("id", stringSchema()),
                                        entry("direction", McpReferenceGraphSupport.directionSchema()),
                                        entry("roles", McpReferenceGraphSupport.rolesArraySchema()),
                                        entry("cursor", McpReferenceGraphSupport.cursorSchema()),
                                        entry("limit", McpReferenceGraphSupport.limitSchema())),
                                List.of("operation", "kind", "id")))));
    }

    private static Map<String, Object> readOutputSchema() {
        final Map<String, Object> listOk = McpSchemas.object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry("operation", linked(entry("type", "string"), entry("const", "list"))),
                        entry("state", McpExpectedState.schema()),
                        entry("count", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("objects", linked(entry("type", "array"), entry("items", descriptorSchema())))),
                List.of("ok", "operation", "state", "count", "objects"));
        final Map<String, Object> getOk = McpSchemas.object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry("operation", linked(entry("type", "string"), entry("const", "get"))),
                        entry("state", McpExpectedState.schema()),
                        entry("object", descriptorSchema())),
                List.of("ok", "operation", "state", "object"));
        final Map<String, Object> previewDeleteOk =
                McpReferenceGraphSupport.deletePreviewOutputSchema("preview_delete");
        final Map<String, Object> relationsOk = McpReferenceGraphSupport.relationsOutputSchema();
        final Map<String, Object> failure = McpSchemas.object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", false))),
                        entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("message", linked(entry("type", "string"), entry("minLength", 1)))),
                List.of("ok", "code", "message"));
        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(listOk, getOk, previewDeleteOk, relationsOk, failure)));
    }

    private static Map<String, Object> writeInputSchema() {
        final Map<String, Object> state = McpExpectedState.schema();
        return linked(entry(
                "oneOf",
                List.of(
                        createPartSchema(state),
                        createArtMeshSchema(state, false),
                        createArtMeshSchema(state, true),
                        createWarpDeformerSchema(state),
                        createRotationDeformerSchema(state),
                        createAliasSchema(state),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("rename"))),
                                        entry("expectedState", state),
                                        entry("kind", modelObjectKindSchema()),
                                        entry("id", stringSchema()),
                                        entry("name", stringSchema())),
                                List.of("operation", "expectedState", "kind", "id", "name")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("reparent"))),
                                        entry("expectedState", state),
                                        entry("kind", modelObjectKindSchema()),
                                        entry("id", stringSchema()),
                                        entry("parent", parentSchema(modelObjectKindSchema())),
                                        entry("index", Map.of("type", "integer", "minimum", -1))),
                                List.of("operation", "expectedState", "kind", "id", "parent")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("reparent_part_meshes"))),
                                        entry("expectedState", state),
                                        entry("partIds", nonEmptyBoundedArray(stringSchema(), 128)),
                                        entry("parent", parentSchema(parentKindSchema())),
                                        entry("includeDescendantParts", booleanSchema()),
                                        entry("index", Map.of("type", "integer", "minimum", -1))),
                                List.of("operation", "expectedState", "partIds", "parent")),
                        McpSchemas.object(
                                linked(
                                        entry("operation", enumSchema(List.of("delete"))),
                                        entry("expectedState", state),
                                        entry("kind", deleteKindSchema()),
                                        entry("id", stringSchema()),
                                        entry(
                                                "policy",
                                                enumSchema(List.of(
                                                        "reject_referenced", "cascade", "reflect_to_children"))),
                                        entry("confirmDelete", booleanSchema())),
                                List.of("operation", "expectedState", "kind", "id")))));
    }

    private static Map<String, Object> writeOutputSchema() {
        final Map<String, Object> applied = McpSchemas.object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry(
                                "operation",
                                enumSchema(List.of("create", "rename", "reparent", "reparent_part_meshes", "delete"))),
                        entry("outcome", linked(entry("type", "string"), entry("const", "APPLIED"))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry("postState", McpExpectedState.schema()),
                        entry("object", descriptorSchema()),
                        entry("createdObjectId", stringSchema()),
                        entry("kind", readKindSchema()),
                        entry("deleted", booleanSchema()),
                        entry("target", referenceSchema()),
                        entry("policy", enumSchema(List.of("reject_referenced", "cascade", "reflect_to_children"))),
                        entry("matchedPartCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("reparentedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("targetParent", referenceSchema())),
                List.of("ok", "operation", "outcome", "retryable", "postState"));
        final Map<String, Object> appliedWarning = McpSchemas.object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", true))),
                        entry(
                                "operation",
                                enumSchema(List.of("create", "rename", "reparent", "reparent_part_meshes", "delete"))),
                        entry(
                                "outcome",
                                linked(entry("type", "string"), entry("const", "APPLIED_WITH_READBACK_WARNING"))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry("postState", linked(entry("type", "null"))),
                        entry("readbackWarning", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("diagnosticId", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("object", descriptorSchema()),
                        entry("createdObjectId", stringSchema()),
                        entry("kind", readKindSchema()),
                        entry("deleted", booleanSchema()),
                        entry("target", referenceSchema()),
                        entry("policy", enumSchema(List.of("reject_referenced", "cascade", "reflect_to_children"))),
                        entry("matchedPartCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("reparentedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("targetParent", referenceSchema())),
                List.of("ok", "operation", "outcome", "retryable", "postState", "readbackWarning", "diagnosticId"));
        final Map<String, Object> failure = McpSchemas.object(
                linked(
                        entry("ok", linked(entry("type", "boolean"), entry("const", false))),
                        entry("operation", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("outcome", enumSchema(List.of("NOT_APPLIED", "OUTCOME_UNKNOWN"))),
                        entry("retryable", linked(entry("type", "boolean"), entry("const", false))),
                        entry("diagnosticId", linked(entry("type", "string"), entry("minLength", 1))),
                        entry(
                                "error",
                                McpSchemas.object(
                                        linked(
                                                entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                                                entry(
                                                        "message",
                                                        linked(entry("type", "string"), entry("minLength", 1)))),
                                        List.of("code", "message")))),
                List.of("ok", "operation", "outcome", "retryable", "error"));
        return linked(
                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                entry("oneOf", List.of(applied, appliedWarning, failure)));
    }

    private static Map<String, Object> descriptorSchema() {
        return McpSchemas.object(
                linked(
                        entry("kind", readKindSchema()),
                        entry("id", stringSchema()),
                        entry("name", linked(entry("type", "string"))),
                        entry("parent", linked(entry("oneOf", List.of(referenceSchema(), Map.of("type", "null")))))),
                List.of("kind", "id", "name", "parent"));
    }

    private static Map<String, Object> referenceSchema() {
        return McpSchemas.object(
                linked(entry("kind", readKindSchema()), entry("id", stringSchema())), List.of("kind", "id"));
    }

    private static Map<String, Object> createPartSchema(final Map<String, Object> state) {
        return McpSchemas.object(
                linked(
                        entry("operation", enumSchema(List.of("create"))),
                        entry("expectedState", state),
                        entry("kind", enumSchema(List.of("part"))),
                        entry("name", stringSchema()),
                        entry("parent", parentSchema(enumSchema(List.of("part"))))),
                List.of("operation", "expectedState", "kind", "name"));
    }

    private static Map<String, Object> createArtMeshSchema(
            final Map<String, Object> state, final boolean explicitGeometry) {
        final LinkedHashMap<String, Object> properties = linked(
                entry("operation", enumSchema(List.of("create"))),
                entry("expectedState", state),
                entry("kind", enumSchema(List.of("art_mesh"))),
                entry("name", stringSchema()),
                entry("parent", parentSchema(parentKindSchema())));
        if (explicitGeometry) {
            properties.put("positions", pointArraySchema(3));
            properties.put("uvs", pointArraySchema(3));
            properties.put(
                    "triangleIndices",
                    linked(
                            entry("type", "array"),
                            entry("minItems", 3),
                            entry("items", Map.of("type", "integer", "minimum", 0))));
        }
        return McpSchemas.object(
                properties,
                explicitGeometry
                        ? List.of("operation", "expectedState", "kind", "name", "positions", "uvs", "triangleIndices")
                        : List.of("operation", "expectedState", "kind", "name"));
    }

    private static Map<String, Object> createWarpDeformerSchema(final Map<String, Object> state) {
        return McpSchemas.object(
                linked(
                        entry("operation", enumSchema(List.of("create"))),
                        entry("expectedState", state),
                        entry("kind", enumSchema(List.of("warp_deformer"))),
                        entry("name", stringSchema()),
                        entry("parent", parentSchema(parentKindSchema())),
                        entry("rows", Map.of("type", "integer", "minimum", 1, "maximum", 64)),
                        entry("columns", Map.of("type", "integer", "minimum", 1, "maximum", 64)),
                        entry("quadTransform", Map.of("type", "boolean")),
                        entry("controlPoints", pointArraySchema(4)),
                        entry("originX", Map.of("type", "number")),
                        entry("originY", Map.of("type", "number")),
                        entry("width", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry("height", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry(
                                BOUNDS_KEY,
                                McpSchemas.object(
                                        linked(
                                                entry("x", Map.of("type", "number")),
                                                entry("y", Map.of("type", "number")),
                                                entry("width", Map.of("type", "number", "exclusiveMinimum", 0)),
                                                entry("height", Map.of("type", "number", "exclusiveMinimum", 0))),
                                        List.of("x", "y", "width", "height"))),
                        entry("fitPartIds", nonEmptyBoundedArray(stringSchema(), 128)),
                        entry("includeDescendantParts", booleanSchema()),
                        entry("paddingRatio", Map.of("type", "number", "minimum", 0, "maximum", 2))),
                List.of("operation", "expectedState", "kind", "name"));
    }

    private static Map<String, Object> createRotationDeformerSchema(final Map<String, Object> state) {
        return McpSchemas.object(
                linked(
                        entry("operation", enumSchema(List.of("create"))),
                        entry("expectedState", state),
                        entry("kind", enumSchema(List.of("rotation_deformer"))),
                        entry("name", stringSchema()),
                        entry("parent", parentSchema(parentKindSchema())),
                        entry("originX", Map.of("type", "number")),
                        entry("originY", Map.of("type", "number")),
                        entry("angle", Map.of("type", "number")),
                        entry("scale", Map.of("type", "number", "exclusiveMinimum", 0)),
                        entry("reflectedX", Map.of("type", "boolean")),
                        entry("reflectedY", Map.of("type", "boolean")),
                        entry("fitPartIds", nonEmptyBoundedArray(stringSchema(), 128)),
                        entry("includeDescendantParts", booleanSchema()),
                        entry("paddingRatio", Map.of("type", "number", "minimum", 0, "maximum", 2)),
                        entry("pivotAnchorX", Map.of("type", "number")),
                        entry("pivotAnchorY", Map.of("type", "number"))),
                List.of("operation", "expectedState", "kind", "name"));
    }

    private static Map<String, Object> createAliasSchema(final Map<String, Object> state) {
        return McpSchemas.object(
                linked(
                        entry("operation", enumSchema(List.of("create"))),
                        entry("expectedState", state),
                        entry("kind", enumSchema(List.of("alias"))),
                        entry("name", stringSchema()),
                        entry("referenceObject", referenceSchema()),
                        entry("parent", parentSchema(enumSchema(List.of("part")))),
                        entry("parentPartId", stringSchema())),
                List.of("operation", "expectedState", "kind", "name", "referenceObject"));
    }

    private static Map<String, Object> parentSchema(final Map<String, Object> kind) {
        return McpSchemas.object(linked(entry("kind", kind), entry("id", stringSchema())), List.of("kind", "id"));
    }

    private static Map<String, Object> modelObjectKindSchema() {
        return enumSchema(List.of("part", "art_mesh", "warp_deformer", "rotation_deformer"));
    }

    private static Map<String, Object> deleteKindSchema() {
        return enumSchema(List.of("part", "art_mesh", "warp_deformer", "rotation_deformer", "alias"));
    }

    private static Map<String, Object> readKindSchema() {
        return enumSchema(List.of("part", "art_mesh", "warp_deformer", "rotation_deformer", "glue", "alias"));
    }

    private static Map<String, Object> parentKindSchema() {
        return enumSchema(List.of("part", "warp_deformer", "rotation_deformer"));
    }

    private static Map<String, Object> resource(final String uri, final String title, final String description) {
        return linked(
                entry("uri", uri),
                entry("name", title.toLowerCase(java.util.Locale.ROOT).replace(' ', '-')),
                entry("title", title),
                entry("description", description),
                entry("mimeType", "application/json"));
    }

    private static Map<String, Object> pointArraySchema(final int minimumItems) {
        return linked(
                entry("type", "array"),
                entry("minItems", minimumItems),
                entry(
                        "items",
                        McpSchemas.object(
                                linked(entry("x", Map.of("type", "number")), entry("y", Map.of("type", "number"))),
                                List.of("x", "y"))));
    }

    private static Map<String, Object> stringSchema() {
        return Map.of("type", "string", "minLength", 1, "maxLength", 256);
    }

    private static Map<String, Object> object(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        return stringMap(raw, label);
    }

    private static Map<String, Object> stringMap(final Map<?, ?> raw, final String label) {
        final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(label + " contains a non-string key");
            }
            values.put(key, entry.getValue());
        }
        return values;
    }
}
