package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.domain.session.McpToolsCodec.*;
import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;
import static dev.turboism.plugin.mcp.support.McpWriteResults.toolResult;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.ProjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.UiScheduler;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;

/** MCP tool catalog and strict argument-to-SDK translation. */
public final class McpTools {

    /** Constant or field for list. */
    public static final String LIST = "turboism_model_objects_list";
    /** Constant or field for rename. */
    public static final String RENAME = "turboism_model_object_rename";
    /** Constant or field for reparent. */
    public static final String REPARENT = "turboism_model_object_reparent";
    /** Constant or field for reparent part meshes. */
    public static final String REPARENT_PART_MESHES = "turboism_model_object_reparent_part_meshes";
    /** Constant or field for create. */
    public static final String CREATE = "turboism_model_object_create";
    /** Constant or field for delete. */
    public static final String DELETE = "turboism_model_object_delete";
    /** Constant or field for parameters list. */
    public static final String PARAMETERS_LIST = "turboism_parameters_list";
    /** Constant or field for model hierarchy get. */
    public static final String MODEL_HIERARCHY_GET = "turboism_model_hierarchy_get";
    /** Constant or field for selection get. */
    public static final String SELECTION_GET = "turboism_selection_get";
    /** Constant or field for model snapshot get. */
    public static final String MODEL_SNAPSHOT_GET = "turboism_model_snapshot_get";
    /** Constant or field for model overview read. */
    public static final String MODEL_OVERVIEW_READ = "turboism_model_overview_read";
    /** Constant or field for clip masks list. */
    public static final String CLIP_MASKS_LIST = "turboism_clip_masks_list";

    static final Map<String, Object> READ_ONLY_HINTS = Map.of(
            "readOnlyHint", true,
            "destructiveHint", false,
            "idempotentHint", true);

    final ModelObjectService service;
    private final McpToolsMutationHandler mutations = new McpToolsMutationHandler(this);
    private final CubismFacade cubism;
    private final ModelHierarchyQueryService hierarchyQuery;
    private final SelectionQueryService selectionQuery;
    private final CubismReadCapabilityService read;
    private final CubismClipMaskService clipMasks;
    private final PluginLogger logger;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpTools} instance.
     *
     * @param service the service
     * @param cubism the cubism
     * @param hierarchyQuery the hierarchy query
     * @param selectionQuery the selection query
     * @param read the read
     * @param clipMasks the clip masks
     * @param logger the logger
     * @param uiScheduler the ui scheduler
     */
    public McpTools(
            final ModelObjectService service,
            final CubismFacade cubism,
            final ModelHierarchyQueryService hierarchyQuery,
            final SelectionQueryService selectionQuery,
            final CubismReadCapabilityService read,
            final CubismClipMaskService clipMasks,
            final PluginLogger logger,
            final UiScheduler uiScheduler) {
        this(
                service,
                cubism,
                hierarchyQuery,
                selectionQuery,
                read,
                clipMasks,
                logger,
                new McpExecutionBridge(uiScheduler));
    }

    /**
     * Creates a new {@code McpTools} instance.
     *
     * @param service the service
     * @param cubism the cubism
     * @param hierarchyQuery the hierarchy query
     * @param selectionQuery the selection query
     * @param read the read
     * @param clipMasks the clip masks
     * @param logger the logger
     * @param execution the execution
     */
    public McpTools(
            final ModelObjectService service,
            final CubismFacade cubism,
            final ModelHierarchyQueryService hierarchyQuery,
            final SelectionQueryService selectionQuery,
            final CubismReadCapabilityService read,
            final CubismClipMaskService clipMasks,
            final PluginLogger logger,
            final McpExecutionBridge execution) {
        this.service = Objects.requireNonNull(service, "service");
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.hierarchyQuery = Objects.requireNonNull(hierarchyQuery, "hierarchyQuery");
        this.selectionQuery = Objects.requireNonNull(selectionQuery, "selectionQuery");
        this.read = Objects.requireNonNull(read, "read");
        this.clipMasks = Objects.requireNonNull(clipMasks, "clipMasks");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    CubismFacade cubism() {
        return cubism;
    }

    McpExecutionBridge execution() {
        return execution;
    }

    /**
     * Handles definitions.
     *
     * @return the result
     */
    public List<Map<String, Object>> definitions() {
        return List.of(
                tool(
                        LIST,
                        "List Cubism model objects",
                        "Lists Parts, ArtMeshes, Warp Deformers, and Rotation Deformers in the active modeling document.",
                        McpSchemas.object(
                                properties(entry("kind", kindSchema("Optional object-family filter."))), List.of()),
                        Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true)),
                tool(
                        PARAMETERS_LIST,
                        "List model parameters",
                        "Lists parameters of the active Cubism model. id filters by stable parameter ID (exact); "
                                + "name filters by parameter name (case-insensitive substring). Both may be combined (AND).",
                        McpSchemas.object(
                                properties(
                                        entry(
                                                "id",
                                                McpToolsCodec.stringSchema(
                                                        "Stable parameter ID to return (exact match); omitting lists all.",
                                                        1,
                                                        256)),
                                        entry(
                                                "name",
                                                McpToolsCodec.stringSchema(
                                                        "Parameter name to match (case-insensitive substring).",
                                                        1,
                                                        256))),
                                List.of()),
                        READ_ONLY_HINTS),
                tool(
                        MODEL_HIERARCHY_GET,
                        "Get the model object hierarchy",
                        "Returns the active model's object hierarchy as a nested tree. id returns one node and its "
                                + "subtree; name (case-insensitive substring, combinable with id as AND) returns every "
                                + "matching node and its subtree as a matches list.",
                        McpSchemas.object(
                                properties(
                                        entry(
                                                "id",
                                                McpToolsCodec.stringSchema(
                                                        "Root node ID of the subtree to return; omitting returns the full tree.",
                                                        1,
                                                        256)),
                                        entry(
                                                "name",
                                                McpToolsCodec.stringSchema(
                                                        "Node name to match (case-insensitive substring).", 1, 256))),
                                List.of()),
                        READ_ONLY_HINTS),
                tool(
                        SELECTION_GET,
                        "Get the current selection",
                        "Returns the active project, document, model, and selected parameters, ArtMeshes, deformers, and model objects.",
                        McpSchemas.object(properties(), List.of()),
                        READ_ONLY_HINTS),
                tool(
                        MODEL_SNAPSHOT_GET,
                        "Get a model snapshot",
                        "Returns a lightweight snapshot of the active project, document, model, selection, and all model/editor data families.",
                        McpSchemas.object(properties(), List.of()),
                        READ_ONLY_HINTS),
                tool(
                        MODEL_OVERVIEW_READ,
                        "Get the active model overview",
                        "Returns the active document, model, selection, and authoritative model objects in one read. "
                                + McpListQuery.HELP,
                        McpSchemas.object(McpListQuery.inputs(properties()), List.of()),
                        READ_ONLY_HINTS),
                tool(
                        CLIP_MASKS_LIST,
                        "List clip masks",
                        "Lists clip-mask records of the active model across ArtMesh, ArtPath, offscreen Part, "
                                + "and offscreen Alias targets. id filters by the Inspector-editable, user-visible "
                                + "ID (e.g. Warp1); guid filters by the generated, non-editable internal stable "
                                + "identifier; name filters by the user-visible display name (case-insensitive "
                                + "substring); targetKind filters by target kind (ART_MESH, ART_PATH, PART, or "
                                + "ALIAS). All filters may be combined (AND); omitting all lists every record. "
                                + McpListQuery.HELP,
                        McpSchemas.object(
                                McpListQuery.inputs(properties(
                                        entry(
                                                "id",
                                                McpToolsCodec.stringSchema(
                                                        "User-visible, Inspector-editable object ID to return (exact match).",
                                                        1,
                                                        256)),
                                        entry(
                                                "guid",
                                                McpToolsCodec.stringSchema(
                                                        "Generated, non-editable internal object GUID to return (exact match).",
                                                        1,
                                                        256)),
                                        entry(
                                                "name",
                                                McpToolsCodec.stringSchema(
                                                        "Object display name to match (case-insensitive substring).",
                                                        1,
                                                        256)),
                                        entry(
                                                "targetKind",
                                                McpToolsCodec.enumSchema(
                                                        "Clip-mask target kind to return.",
                                                        List.of("ART_MESH", "ART_PATH", "PART", "ALIAS"))))),
                                List.of()),
                        READ_ONLY_HINTS),
                tool(
                        RENAME,
                        "Rename a Cubism model object",
                        "Renames one object by typed kind and stable Cubism ID through the Turboism authoring API.",
                        McpSchemas.object(
                                properties(
                                        entry("kind", kindSchema("Object family.")),
                                        entry("id", McpToolsCodec.stringSchema("Stable Cubism object ID.", 1, 256)),
                                        entry("name", McpToolsCodec.stringSchema("New display name.", 1, 256))),
                                List.of("kind", "id", "name")),
                        Map.of("readOnlyHint", false, "destructiveHint", false, "idempotentHint", true)),
                tool(
                        REPARENT,
                        "Reparent a Cubism model object",
                        "Moves an existing object under a new parent. Part targets accept only Part parents; ArtMesh and Deformer targets accept Part or Deformer parents. Index -1 appends to the parent.",
                        McpSchemas.object(
                                properties(
                                        entry("kind", kindSchema("Object family to move.")),
                                        entry("id", McpToolsCodec.stringSchema("Stable Cubism object ID.", 1, 256)),
                                        entry(
                                                "parent",
                                                McpSchemas.object(
                                                        properties(
                                                                entry("kind", kindSchema("New parent object family.")),
                                                                entry(
                                                                        "id",
                                                                        McpToolsCodec.stringSchema(
                                                                                "New parent object ID.", 1, 256))),
                                                        List.of("kind", "id"))),
                                        entry(
                                                "index",
                                                McpToolsCodec.integerSchema(
                                                        "Sibling index under the new parent; -1 appends.",
                                                        -1,
                                                        Integer.MAX_VALUE))),
                                List.of("kind", "id", "parent")),
                        Map.of("readOnlyHint", false, "destructiveHint", false, "idempotentHint", true)),
                tool(
                        CREATE,
                        "Create a Cubism model object",
                        "Creates a Part, ArtMesh, Warp Deformer, or Rotation Deformer. ArtMesh defaults to a unit triangle; Warp defaults to a 2x2 unit grid; Rotation defaults to origin (0,0), angle 0, scale 1.",
                        createSchema(),
                        Map.of("readOnlyHint", false, "destructiveHint", false, "idempotentHint", false)),
                tool(
                        DELETE,
                        "Delete a Cubism model object",
                        "Deletes one object by kind and ID. The default policy rejects referenced objects; cascade must be explicit.",
                        McpSchemas.object(
                                properties(
                                        entry("kind", kindSchema("Object family.")),
                                        entry("id", McpToolsCodec.stringSchema("Stable Cubism object ID.", 1, 256)),
                                        entry(
                                                "policy",
                                                McpToolsCodec.enumSchema(
                                                        "Reference handling policy.",
                                                        List.of(
                                                                "reject_referenced",
                                                                "cascade",
                                                                "reflect_to_children")))),
                                List.of("kind", "id")),
                        Map.of("readOnlyHint", false, "destructiveHint", true, "idempotentHint", true)));
    }

    /**
     * Handles call.
     *
     * @param name the name
     * @param arguments the arguments
     * @return the result
     */
    public Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        final String toolName = Objects.requireNonNull(name, "name");
        final Map<String, Object> checkedArguments =
                new LinkedHashMap<>(Objects.requireNonNull(arguments, "arguments"));
        try {
            McpRequestRegistry.throwIfCancelled();
            final Map<String, Object> output =
                    switch (toolName) {
                        case LIST -> list(checkedArguments);
                        case RENAME -> rename(checkedArguments);
                        case REPARENT -> reparent(checkedArguments);
                        case REPARENT_PART_MESHES -> reparentPartMeshes(checkedArguments);
                        case CREATE -> create(checkedArguments);
                        case DELETE -> delete(checkedArguments);
                        case PARAMETERS_LIST -> parametersList(checkedArguments);
                        case MODEL_HIERARCHY_GET -> modelHierarchyGet(checkedArguments);
                        case SELECTION_GET -> selectionGet(checkedArguments);
                        case MODEL_SNAPSHOT_GET -> modelSnapshotGet(checkedArguments);
                        case MODEL_OVERVIEW_READ -> modelOverviewRead(checkedArguments);
                        case CLIP_MASKS_LIST -> clipMasksList(checkedArguments);
                        default -> throw new ToolInputException("Unknown MCP tool: " + toolName);
                    };
            return toolResult(output, false);
        } catch (CancellationException failure) {
            throw failure;
        } catch (ToolInputException failure) {
            // ToolInputException messages are authored client-facing argument feedback.
            return toolFailure("INVALID_ARGUMENT", failure.getMessage(), failure, false);
        } catch (McpExpectedState.ValidationException failure) {
            return toolFailure(failure.code(), failure.getMessage(), failure, false);
        } catch (ModelObjectOperationException failure) {
            if (failure.code() == ModelObjectOperationException.Code.COMMITTED && CREATE.equals(toolName)) {
                return committedCreate(failure);
            }
            return toolFailure(failure.code().name(), "The model object operation failed", failure, false);
        } catch (ReadServiceException failure) {
            return toolFailure("FAILED", "The read operation failed", failure, false);
        } catch (CubismPermissionException | SecurityException failure) {
            return toolFailure("PERMISSION_DENIED", "The plugin lacks the required permission", failure, false);
        } catch (RuntimeException failure) {
            return toolFailure("FAILED", "The tool call failed unexpectedly", failure, true);
        }
    }

    private Map<String, Object> list(final Map<String, Object> arguments) {
        return execution.ui(() -> listOnUi(arguments));
    }

    Map<String, Object> listOnUi(final Map<String, Object> arguments) {
        only(arguments, "kind");
        final Optional<ModelObjectKind> filter =
                optionalString(arguments, "kind").map(McpToolsCodec::kind);
        final List<Map<String, Object>> objects = service.list().stream()
                .filter(value -> filter.isEmpty() || value.reference().kind() == filter.orElseThrow())
                .map(McpToolsCodec::descriptor)
                .toList();
        return linked(entry("ok", true), entry("count", objects.size()), entry("objects", objects));
    }

    private Map<String, Object> parametersList(final Map<String, Object> arguments) {
        only(arguments, "id", "name");
        final Optional<String> idFilter = optionalString(arguments, "id");
        final Optional<String> nameFilter = optionalString(arguments, "name");
        // Model resolution, parameter selection, name filtering and per-parameter row
        // mapping — including the appearance reads — all run inside one UI read so the
        // listing observes one coherent host state: a mid-list model switch can no
        // longer split the snapshot or leak a raw stale exception past the read
        // boundary.
        final List<Map<String, Object>> rows = readService(() -> {
            final Optional<CubismModel> model = activeModel();
            final List<Parameter> parameters = idFilter
                    .map(value -> model.flatMap(active -> active.parameters().findById(new ParameterId(value)))
                            .map(List::of)
                            .orElseGet(List::of))
                    .orElseGet(
                            () -> model.map(active -> active.parameters().all()).orElseGet(List::of))
                    .stream()
                    .filter(parameter -> nameFilter.isEmpty()
                            || containsIgnoreCase(parameter.name().orElse(""), nameFilter.orElseThrow()))
                    .toList();
            return parameters.stream().map(McpToolsCodec::parameter).toList();
        });
        return linked(entry("ok", true), entry("count", rows.size()), entry("parameters", rows));
    }

    /**
     * The active model of the object API, or empty when the session reports no model — matching
     * the previous query plane's empty-list semantics for an absent model. Must already run
     * inside the UI read boundary; it never dispatches on its own.
     */
    Optional<CubismModel> activeModel() {
        try {
            return Optional.of(cubism.model().active());
        } catch (IllegalStateException unavailable) {
            return Optional.empty();
        }
    }

    private Map<String, Object> modelHierarchyGet(final Map<String, Object> arguments) {
        only(arguments, "id", "name");
        final Optional<String> idFilter = optionalString(arguments, "id");
        final Optional<String> nameFilter = optionalString(arguments, "name");
        final List<ModelObjectDescriptor> descriptors;
        try {
            descriptors = execution.ui(service::list);
        } catch (ModelObjectOperationException failure) {
            if (failure.code() != ModelObjectOperationException.Code.UNAVAILABLE
                    && failure.code() != ModelObjectOperationException.Code.STALE) {
                throw failure;
            }
            return linked(
                    entry("ok", true),
                    entry("availability", "UNAVAILABLE"),
                    entry("root", null),
                    entry("diagnosticCode", "MODEL_HIERARCHY_PROVIDER_UNAVAILABLE"));
        }
        final ModelObjectHierarchy hierarchy = ModelObjectHierarchy.from(descriptors);
        if (nameFilter.isPresent()) {
            final List<Map<String, Object>> matches = hierarchy.descriptors().stream()
                    .filter(value -> containsIgnoreCase(value.name(), nameFilter.orElseThrow()))
                    .map(hierarchy::node)
                    .toList();
            return linked(
                    entry("ok", true),
                    entry("availability", "AVAILABLE"),
                    entry("count", matches.size()),
                    entry("matches", matches));
        }
        final Object root = idFilter.map(hierarchy::findNode).orElseGet(hierarchy::root);
        return linked(
                entry("ok", true),
                entry("availability", "AVAILABLE"),
                entry("root", root),
                entry("diagnosticCode", null));
    }

    private Map<String, Object> selectionGet(final Map<String, Object> arguments) {
        only(arguments);
        final SelectionSummary selection = readService(selectionQuery::currentSelection);
        return linked(
                entry("ok", true),
                entry(
                        "projectId",
                        selection.activeProjectId().map(ProjectId::value).orElse(null)),
                entry(
                        "documentId",
                        selection.activeDocumentId().map(DocumentId::value).orElse(null)),
                entry(
                        "modelId",
                        selection.activeModelId().map(ModelObjectId::value).orElse(null)),
                entry(
                        "parameters",
                        selection.selectedParameterIds().stream()
                                .map(ParameterId::value)
                                .toList()),
                entry(
                        "artMeshes",
                        selection.selectedArtMeshIds().stream()
                                .map(ArtMeshId::value)
                                .toList()),
                entry(
                        "deformers",
                        selection.selectedDeformerIds().stream()
                                .map(DeformerId::value)
                                .toList()),
                entry(
                        "modelObjects",
                        selection.selectedModelObjectIds().stream()
                                .map(ModelObjectId::value)
                                .toList()));
    }

    Map<String, Object> activeDocumentSummary() {
        return readService(() -> {
            final var result = linked(
                    entry("ok", true),
                    entry(
                            "project",
                            cubism.activeProject()
                                    .map(p -> linked(entry("projectId", p.projectId()), entry("name", p.name())))
                                    .orElse(null)),
                    entry(
                            "document",
                            cubism.activeDocument()
                                    .map(McpTools::documentIdentity)
                                    .orElse(null)),
                    entry(
                            "model",
                            cubism.activeModel().map(McpTools::modelIdentity).orElse(null)));
            final var selected = selection(read.selection());
            selected.values().removeIf(value -> value == null || value instanceof List<?> list && list.isEmpty());
            if (!selected.isEmpty()) result.put("selection", selected);
            final var hints = canvasHintsPayload(read.activeCanvasHints());
            if (!hints.isEmpty()) result.put("canvasHints", hints);
            read.workspace()
                    .ifPresent(w -> result.put(
                            "workspace",
                            linked(entry("workspaceId", w.workspaceId()), entry("displayName", w.displayName()))));
            return result;
        });
    }

    Map<String, Object> canvasHintsRead() {
        return readService(() -> {
            final List<Map<String, Object>> hints = canvasHintsPayload(read.activeCanvasHints());
            return linked(entry("ok", true), entry("count", hints.size()), entry("hints", hints));
        });
    }

    private static List<Map<String, Object>> canvasHintsPayload(
            final List<dev.turboism.sdk.cubism.CanvasHintSnapshot> hints) {
        if (hints == null || hints.isEmpty()) return List.of();
        final List<Map<String, Object>> out = new ArrayList<>(hints.size());
        for (dev.turboism.sdk.cubism.CanvasHintSnapshot hint : hints) {
            final LinkedHashMap<String, Object> item =
                    linked(entry("message", hint.message()), entry("clickable", hint.clickable()));
            hint.key().ifPresent(key -> item.put("key", key));
            out.add(item);
        }
        return List.copyOf(out);
    }

    private static Map<String, Object> documentIdentity(final DocumentSnapshot value) {
        final var fields = linked(
                entry("documentId", value.documentId()),
                entry("name", value.name()),
                entry("kind", value.kind().name()),
                entry("relativePath", value.relativePath()));
        value.contentId().ifPresent(id -> fields.put("contentId", id));
        return fields;
    }

    private static Map<String, Object> modelIdentity(final ModelSnapshot value) {
        return linked(entry("modelId", value.modelId()), entry("name", value.name()));
    }

    private Map<String, Object> modelSnapshotGet(final Map<String, Object> arguments) {
        only(arguments);
        return readService(this::modelSnapshotOnUi);
    }

    /**
     * Captures every read family in one host read so the snapshot cannot tear across a mid-read model
     * switch. One read also removes thirteen host round-trips from each call.
     */
    private Map<String, Object> modelSnapshotOnUi() {
        return linked(
                entry("ok", true),
                entry(
                        "project",
                        cubism.activeProject().map(McpToolsCodec::project).orElse(null)),
                entry(
                        "document",
                        cubism.activeDocument().map(McpToolsCodec::document).orElse(null)),
                entry("model", cubism.activeModel().map(McpToolsCodec::model).orElse(null)),
                entry("selection", selection(read.selection())),
                entry("parameters", McpToolsCodec.list(read.parameters(), McpToolsCodec::parameterSnapshot)),
                entry("modelObjects", McpToolsCodec.list(read.modelObjects(), McpToolsCodec::modelObject)),
                entry("meshes", McpToolsCodec.list(read.meshes(), McpToolsCodec::artMesh)),
                entry("deformers", McpToolsCodec.list(read.deformers(), McpToolsCodec::deformer)),
                entry("psdDocuments", McpToolsCodec.list(read.psdDocuments(), McpToolsCodec::psdDocument)),
                entry("clipMasks", McpToolsCodec.list(read.clipMasks(), McpToolsCodec::clipMask)),
                entry("textureAtlases", McpToolsCodec.list(read.textureAtlases(), McpToolsCodec::textureAtlas)),
                entry(
                        "renderStatus",
                        read.renderStatus().map(McpToolsCodec::renderStatus).orElse(null)),
                entry(
                        "workspace",
                        read.workspace().map(McpToolsCodec::workspace).orElse(null)),
                entry(
                        "themeStatus",
                        read.themeStatus().map(McpToolsCodec::themeStatus).orElse(null)));
    }

    /**
     * Captures the overview projections in one host read. The overview publishes no parameter,
     * mesh, deformer, PSD, clip-mask, or atlas family, so this read never collects them.
     */
    private Map<String, Object> modelOverviewRead(final Map<String, Object> arguments) {
        only(arguments, McpListQuery.CONTAINS, McpListQuery.PAGE, McpListQuery.SIZE, McpListQuery.EXPECTED_STATE);
        return overview(listQuery(arguments));
    }

    Map<String, Object> overview(final McpListQuery query) {
        return readService(() -> modelOverviewOnUi(query));
    }

    private Map<String, Object> modelOverviewOnUi(final McpListQuery query) {
        final McpExpectedState.Snapshot snapshot = query.resolveState(cubism);
        final List<Map<String, Object>> objects;
        try {
            objects = service.list().stream()
                    .filter(row -> query.accept(row.reference().id(), row.name()))
                    .map(McpToolsCodec::descriptor)
                    .toList();
        } catch (ModelObjectOperationException failure) {
            if (failure.code() != ModelObjectOperationException.Code.UNAVAILABLE
                    && failure.code() != ModelObjectOperationException.Code.STALE) {
                throw failure;
            }
            return linked(
                    entry("ok", true),
                    entry(
                            "document",
                            cubism.activeDocument()
                                    .map(McpTools::documentIdentity)
                                    .orElse(null)),
                    entry("availability", "UNAVAILABLE"),
                    entry("diagnosticCode", "MODEL_OBJECT_PROVIDER_UNAVAILABLE"),
                    entry("model", null),
                    entry("selection", selection(read.selection())),
                    entry("objects", null));
        }
        return query.finish(
                linked(
                        entry("ok", true),
                        entry("availability", "AVAILABLE"),
                        entry(
                                "document",
                                cubism.activeDocument()
                                        .map(McpTools::documentIdentity)
                                        .orElse(null)),
                        entry(
                                "model",
                                cubism.activeModel()
                                        .map(McpTools::modelIdentity)
                                        .orElse(null)),
                        entry("selection", selection(read.selection())),
                        entry("objects", objects)),
                snapshot);
    }

    private Map<String, Object> clipMasksList(final Map<String, Object> arguments) {
        only(
                arguments,
                "id",
                "guid",
                "name",
                "targetKind",
                McpListQuery.CONTAINS,
                McpListQuery.PAGE,
                McpListQuery.SIZE,
                McpListQuery.EXPECTED_STATE);
        return clipMasksList(arguments, listQuery(arguments));
    }

    Map<String, Object> clipMasksList(final Map<String, Object> arguments, final McpListQuery query) {
        final Optional<String> idFilter = optionalString(arguments, "id");
        final Optional<String> guidFilter = optionalString(arguments, "guid");
        final Optional<String> nameFilter = optionalString(arguments, "name");
        final Optional<ClipMaskTargetKind> targetKindFilter = optionalTargetKind(arguments);
        return readService(() -> {
            final McpExpectedState.Snapshot snapshot = query.resolveState(cubism);
            final List<ClipMaskRecord> records = clipMasks.collectClipMaskRecords().stream()
                    .filter(record -> idFilter.isEmpty() || record.id().equals(idFilter.orElseThrow()))
                    .filter(record -> guidFilter.isEmpty() || record.guid().equals(guidFilter.orElseThrow()))
                    .filter(record ->
                            nameFilter.isEmpty() || containsIgnoreCase(record.displayName(), nameFilter.orElseThrow()))
                    .filter(record ->
                            targetKindFilter.isEmpty() || record.targetKind() == targetKindFilter.orElseThrow())
                    .filter(record -> query.accept(record.id(), record.guid(), record.displayName()))
                    .toList();
            return query.finish(
                    linked(
                            entry("ok", true),
                            entry("count", records.size()),
                            entry(
                                    "clipMasks",
                                    records.stream()
                                            .map(McpToolsCodec::clipMaskRecord)
                                            .toList())),
                    snapshot);
        });
    }

    private static Optional<ClipMaskTargetKind> optionalTargetKind(final Map<String, Object> arguments) {
        final Optional<String> raw = optionalString(arguments, "targetKind");
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        final String normalized = raw.orElseThrow().trim().toUpperCase(Locale.ROOT);
        try {
            return Optional.of(ClipMaskTargetKind.valueOf(normalized));
        } catch (IllegalArgumentException failure) {
            throw new ToolInputException("Unsupported targetKind: " + raw.orElseThrow()
                    + ". Expected one of ART_MESH, ART_PATH, PART, ALIAS.");
        }
    }

    private static McpListQuery listQuery(final Map<String, Object> arguments) {
        try {
            return new McpListQuery(arguments);
        } catch (IllegalArgumentException failure) {
            throw new ToolInputException(safeMessage(failure));
        }
    }

    private <T> T readService(final ServiceCall<T> call) {
        return execution.ui(() -> {
            try {
                return call.run();
            } catch (CubismServiceException failure) {
                throw new ReadServiceException(failure);
            }
        });
    }

    private Map<String, Object> rename(final Map<String, Object> arguments) {
        return mutations.rename(arguments);
    }

    Map<String, Object> renameOnUi(final Map<String, Object> arguments) {
        return mutations.renameOnUi(arguments);
    }

    private Map<String, Object> reparent(final Map<String, Object> arguments) {
        return mutations.reparent(arguments);
    }

    Map<String, Object> reparentOnUi(final Map<String, Object> arguments) {
        return mutations.reparentOnUi(arguments);
    }

    private Map<String, Object> reparentPartMeshes(final Map<String, Object> arguments) {
        return mutations.reparentPartMeshes(arguments);
    }

    Map<String, Object> reparentPartMeshesOnUi(final Map<String, Object> arguments, final boolean chunkTransaction) {
        return mutations.reparentPartMeshesOnUi(arguments, chunkTransaction);
    }

    private Map<String, Object> create(final Map<String, Object> arguments) {
        return mutations.create(arguments);
    }

    Map<String, Object> createOnUi(final Map<String, Object> arguments) {
        return mutations.createOnUi(arguments);
    }

    private Map<String, Object> delete(final Map<String, Object> arguments) {
        return mutations.delete(arguments);
    }

    Map<String, Object> deleteOnUi(final Map<String, Object> arguments) {
        return mutations.deleteOnUi(arguments);
    }

    Map<String, Object> callOnUi(final String name, final Map<String, Object> arguments) {
        final String toolName = Objects.requireNonNull(name, "name");
        final Map<String, Object> checkedArguments =
                new LinkedHashMap<>(Objects.requireNonNull(arguments, "arguments"));
        try {
            McpRequestRegistry.throwIfCancelled();
            final Map<String, Object> output =
                    switch (toolName) {
                        case LIST -> listOnUi(checkedArguments);
                        case RENAME -> renameOnUi(checkedArguments);
                        case REPARENT -> reparentOnUi(checkedArguments);
                        case REPARENT_PART_MESHES -> reparentPartMeshesOnUi(checkedArguments, false);
                        case CREATE -> createOnUi(checkedArguments);
                        case DELETE -> deleteOnUi(checkedArguments);
                        default -> throw new ToolInputException("Unknown MCP tool: " + toolName);
                    };
            return toolResult(output, false);
        } catch (CancellationException failure) {
            throw failure;
        } catch (ToolInputException failure) {
            return toolFailure("INVALID_ARGUMENT", failure.getMessage(), failure, false);
        } catch (ModelObjectOperationException failure) {
            if (failure.code() == ModelObjectOperationException.Code.COMMITTED && CREATE.equals(toolName)) {
                return committedCreate(failure);
            }
            return toolFailure(failure.code().name(), "The model object operation failed", failure, false);
        } catch (CubismPermissionException | SecurityException failure) {
            return toolFailure("PERMISSION_DENIED", "The plugin lacks the required permission", failure, false);
        } catch (RuntimeException failure) {
            return toolFailure("FAILED", "The tool call failed unexpectedly", failure, true);
        }
    }

    Map<String, Object> committedCreate(final ModelObjectOperationException failure) {
        final ModelObjectReference reference = failure.committedReference()
                .orElseThrow(() -> new IllegalStateException("COMMITTED create failure omitted its stable reference"));
        final String diagnosticId = java.util.UUID.randomUUID().toString();
        logger.warn("MCP model-object create committed with readback warning: " + diagnosticId + ": "
                + safeMessage(failure));
        return toolResult(
                linked(
                        entry("ok", true),
                        entry("outcome", "APPLIED_WITH_READBACK_WARNING"),
                        entry("retryable", false),
                        entry("createdObjectId", reference.id()),
                        entry("kind", wire(reference.kind())),
                        entry("readbackWarning", "The create applied but post-commit verification reported a warning"),
                        entry("diagnosticId", diagnosticId)),
                false);
    }

    Map<String, Object> toolFailure(
            final String code, final String message, final RuntimeException failure, final boolean logStack) {
        // The wire message is a fixed per-code text; the internal exception detail
        // (paths, class names, host internals) stays in the server-side log only.
        if (logStack) {
            logger.error("MCP tool execution failed: " + code + ": " + safeMessage(failure), failure);
        } else {
            logger.warn("MCP tool rejected: " + code + ": " + safeMessage(failure));
        }
        return toolResult(
                linked(entry("ok", false), entry("error", linked(entry("code", code), entry("message", message)))),
                true);
    }
}
