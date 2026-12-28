package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.properties;
import static dev.turboism.plugin.mcp.support.McpWriteResults.toolResult;

import dev.turboism.plugin.mcp.domain.common.McpListQuery;
import dev.turboism.plugin.mcp.domain.common.McpTransactionDomain;
import dev.turboism.plugin.mcp.geometry.McpBoundsUtils;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpSchemas;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelObjectSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectResourceSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.PsdDocumentSnapshot;
import dev.turboism.sdk.cubism.RenderStatusSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.TextureAtlasSnapshot;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.ProjectId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.AliasId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectCreateRequest;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.appearance.model.ParameterAppearance;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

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

    private static final Map<String, Object> READ_ONLY_HINTS = Map.of(
            "readOnlyHint", true,
            "destructiveHint", false,
            "idempotentHint", true);

    private final ModelObjectService service;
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
                                                stringSchema(
                                                        "Stable parameter ID to return (exact match); omitting lists all.",
                                                        1,
                                                        256)),
                                        entry(
                                                "name",
                                                stringSchema(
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
                                                stringSchema(
                                                        "Root node ID of the subtree to return; omitting returns the full tree.",
                                                        1,
                                                        256)),
                                        entry(
                                                "name",
                                                stringSchema(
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
                        "List ArtMesh clip masks",
                        "Lists ArtMesh clip-mask records of the active model. id filters by the "
                                + "Inspector-editable, user-visible ID (e.g. Warp1); guid filters by the "
                                + "generated, non-editable internal stable identifier; name filters by the "
                                + "user-visible mesh display name (case-insensitive substring). All filters may "
                                + "be combined (AND); omitting all lists every record. "
                                + McpListQuery.HELP,
                        McpSchemas.object(
                                McpListQuery.inputs(properties(
                                        entry(
                                                "id",
                                                stringSchema(
                                                        "User-visible, Inspector-editable ArtMesh ID to return (exact match).",
                                                        1,
                                                        256)),
                                        entry(
                                                "guid",
                                                stringSchema(
                                                        "Generated, non-editable internal ArtMesh GUID to return (exact match).",
                                                        1,
                                                        256)),
                                        entry(
                                                "name",
                                                stringSchema(
                                                        "Mesh display name to match (case-insensitive substring).",
                                                        1,
                                                        256)))),
                                List.of()),
                        READ_ONLY_HINTS),
                tool(
                        RENAME,
                        "Rename a Cubism model object",
                        "Renames one object by typed kind and stable Cubism ID through the Turboism authoring API.",
                        McpSchemas.object(
                                properties(
                                        entry("kind", kindSchema("Object family.")),
                                        entry("id", stringSchema("Stable Cubism object ID.", 1, 256)),
                                        entry("name", stringSchema("New display name.", 1, 256))),
                                List.of("kind", "id", "name")),
                        Map.of("readOnlyHint", false, "destructiveHint", false, "idempotentHint", true)),
                tool(
                        REPARENT,
                        "Reparent a Cubism model object",
                        "Moves an existing object under a new parent. Part targets accept only Part parents; ArtMesh and Deformer targets accept Part or Deformer parents. Index -1 appends to the parent.",
                        McpSchemas.object(
                                properties(
                                        entry("kind", kindSchema("Object family to move.")),
                                        entry("id", stringSchema("Stable Cubism object ID.", 1, 256)),
                                        entry(
                                                "parent",
                                                McpSchemas.object(
                                                        properties(
                                                                entry("kind", kindSchema("New parent object family.")),
                                                                entry(
                                                                        "id",
                                                                        stringSchema("New parent object ID.", 1, 256))),
                                                        List.of("kind", "id"))),
                                        entry(
                                                "index",
                                                integerSchema(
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
                                        entry("id", stringSchema("Stable Cubism object ID.", 1, 256)),
                                        entry(
                                                "policy",
                                                enumSchema(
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
                optionalString(arguments, "kind").map(McpTools::kind);
        final List<Map<String, Object>> objects = service.list().stream()
                .filter(value -> filter.isEmpty() || value.reference().kind() == filter.orElseThrow())
                .map(McpTools::descriptor)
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
            return parameters.stream().map(McpTools::parameter).toList();
        });
        return linked(entry("ok", true), entry("count", rows.size()), entry("parameters", rows));
    }

    /**
     * The active model of the object API, or empty when the session reports no model — matching
     * the previous query plane's empty-list semantics for an absent model. Must already run
     * inside the UI read boundary; it never dispatches on its own.
     */
    private Optional<CubismModel> activeModel() {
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
                entry("project", cubism.activeProject().map(McpTools::project).orElse(null)),
                entry(
                        "document",
                        cubism.activeDocument().map(McpTools::document).orElse(null)),
                entry("model", cubism.activeModel().map(McpTools::model).orElse(null)),
                entry("selection", selection(read.selection())),
                entry("parameters", list(read.parameters(), McpTools::parameterSnapshot)),
                entry("modelObjects", list(read.modelObjects(), McpTools::modelObject)),
                entry("meshes", list(read.meshes(), McpTools::artMesh)),
                entry("deformers", list(read.deformers(), McpTools::deformer)),
                entry("psdDocuments", list(read.psdDocuments(), McpTools::psdDocument)),
                entry("clipMasks", list(read.clipMasks(), McpTools::clipMask)),
                entry("textureAtlases", list(read.textureAtlases(), McpTools::textureAtlas)),
                entry(
                        "renderStatus",
                        read.renderStatus().map(McpTools::renderStatus).orElse(null)),
                entry("workspace", read.workspace().map(McpTools::workspace).orElse(null)),
                entry(
                        "themeStatus",
                        read.themeStatus().map(McpTools::themeStatus).orElse(null)));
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
                    .map(McpTools::descriptor)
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
        return readService(() -> {
            final McpExpectedState.Snapshot snapshot = query.resolveState(cubism);
            final List<ClipMaskRecord> records = clipMasks.collectClipMaskRecords().stream()
                    .filter(record -> idFilter.isEmpty() || record.id().equals(idFilter.orElseThrow()))
                    .filter(record -> guidFilter.isEmpty() || record.guid().equals(guidFilter.orElseThrow()))
                    .filter(record ->
                            nameFilter.isEmpty() || containsIgnoreCase(record.displayName(), nameFilter.orElseThrow()))
                    .filter(record -> query.accept(record.id(), record.guid(), record.displayName()))
                    .toList();
            return query.finish(
                    linked(
                            entry("ok", true),
                            entry("count", records.size()),
                            entry(
                                    "clipMasks",
                                    records.stream()
                                            .map(McpTools::clipMaskRecord)
                                            .toList())),
                    snapshot);
        });
    }

    private static McpListQuery listQuery(final Map<String, Object> arguments) {
        try {
            return new McpListQuery(arguments);
        } catch (IllegalArgumentException failure) {
            throw new ToolInputException(safeMessage(failure));
        }
    }

    private static final class ModelObjectHierarchy {
        private static final String ROOT_ID = "active-model";

        private final List<ModelObjectDescriptor> descriptors;
        private final Map<ModelObjectReference, ModelObjectDescriptor> byReference;
        private final Map<ModelObjectReference, List<ModelObjectDescriptor>> children;
        private final List<ModelObjectDescriptor> roots;

        private ModelObjectHierarchy(
                final List<ModelObjectDescriptor> descriptors,
                final Map<ModelObjectReference, ModelObjectDescriptor> byReference,
                final Map<ModelObjectReference, List<ModelObjectDescriptor>> children,
                final List<ModelObjectDescriptor> roots) {
            this.descriptors = descriptors;
            this.byReference = byReference;
            this.children = children;
            this.roots = roots;
        }

        static ModelObjectHierarchy from(final List<ModelObjectDescriptor> values) {
            final List<ModelObjectDescriptor> descriptors = List.copyOf(values);
            final LinkedHashMap<ModelObjectReference, ModelObjectDescriptor> byReference = new LinkedHashMap<>();
            for (ModelObjectDescriptor descriptor : descriptors) {
                if (byReference.putIfAbsent(descriptor.reference(), descriptor) != null) {
                    throw inconsistent("duplicate object reference " + descriptor.reference());
                }
            }
            final LinkedHashMap<ModelObjectReference, List<ModelObjectDescriptor>> children = new LinkedHashMap<>();
            final ArrayList<ModelObjectDescriptor> roots = new ArrayList<>();
            for (ModelObjectDescriptor descriptor : descriptors) {
                if (descriptor.parent().isEmpty()) {
                    roots.add(descriptor);
                    continue;
                }
                final ModelObjectReference parent = descriptor.parent().orElseThrow();
                if (!byReference.containsKey(parent)) {
                    throw inconsistent(descriptor.reference() + " references absent parent " + parent);
                }
                children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(descriptor);
            }
            final ModelObjectHierarchy hierarchy = new ModelObjectHierarchy(
                    descriptors, Map.copyOf(byReference), immutableChildren(children), List.copyOf(roots));
            for (ModelObjectDescriptor descriptor : descriptors) {
                hierarchy.assertAcyclic(descriptor.reference(), new java.util.LinkedHashSet<>());
            }
            return hierarchy;
        }

        List<ModelObjectDescriptor> descriptors() {
            return descriptors;
        }

        Map<String, Object> root() {
            return linked(
                    entry("id", ROOT_ID),
                    entry("name", "Active Model"),
                    entry("kind", "MODEL"),
                    entry("parentId", null),
                    entry("children", roots.stream().map(this::node).toList()));
        }

        Object findNode(final String id) {
            if (ROOT_ID.equals(id)) return root();
            final List<ModelObjectDescriptor> matches = descriptors.stream()
                    .filter(value -> value.reference().id().equals(id))
                    .toList();
            if (matches.size() > 1) {
                throw new ToolInputException("id is ambiguous across model-object kinds: " + id);
            }
            return matches.isEmpty() ? null : node(matches.get(0));
        }

        Map<String, Object> node(final ModelObjectDescriptor descriptor) {
            return linked(
                    entry("id", descriptor.reference().id()),
                    entry("name", descriptor.name()),
                    entry("kind", descriptor.reference().kind().name()),
                    entry(
                            "parentId",
                            descriptor.parent().map(ModelObjectReference::id).orElse(ROOT_ID)),
                    entry(
                            "children",
                            children.getOrDefault(descriptor.reference(), List.of()).stream()
                                    .map(this::node)
                                    .toList()));
        }

        private void assertAcyclic(
                final ModelObjectReference reference, final java.util.LinkedHashSet<ModelObjectReference> path) {
            if (!path.add(reference)) {
                throw inconsistent("cycle at " + reference);
            }
            for (ModelObjectDescriptor child : children.getOrDefault(reference, List.of())) {
                assertAcyclic(child.reference(), path);
            }
            path.remove(reference);
        }

        private static Map<ModelObjectReference, List<ModelObjectDescriptor>> immutableChildren(
                final Map<ModelObjectReference, List<ModelObjectDescriptor>> values) {
            final LinkedHashMap<ModelObjectReference, List<ModelObjectDescriptor>> result = new LinkedHashMap<>();
            values.forEach((key, value) -> result.put(key, List.copyOf(value)));
            return Map.copyOf(result);
        }

        private static ModelObjectOperationException inconsistent(final String detail) {
            return new ModelObjectOperationException(
                    ModelObjectOperationException.Code.FAILED,
                    "Authoritative model-object hierarchy is inconsistent: " + detail);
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
        return execution.ui(() -> renameOnUi(arguments));
    }

    Map<String, Object> renameOnUi(final Map<String, Object> arguments) {
        only(arguments, "kind", "id", "name");
        final ModelObjectReference target = reference(arguments);
        final String name = requiredString(arguments, "name", 256);
        return linked(entry("ok", true), entry("object", descriptor(service.rename(target, name))));
    }

    private Map<String, Object> reparent(final Map<String, Object> arguments) {
        return execution.ui(() -> reparentOnUi(arguments));
    }

    Map<String, Object> reparentOnUi(final Map<String, Object> arguments) {
        only(arguments, "kind", "id", "parent", "index");
        final ModelObjectReference target = reference(arguments);
        final Object parentValue = arguments.get("parent");
        if (parentValue == null) {
            throw new ToolInputException("parent is required");
        }
        final ModelObjectReference parent = reference(object(parentValue, "parent"));
        final int index = optionalInteger(arguments, "index").orElse(-1);
        if (index < -1) {
            throw new ToolInputException("index must be -1 or greater");
        }
        return linked(entry("ok", true), entry("object", descriptor(service.reparent(target, parent, index))));
    }

    private Map<String, Object> reparentPartMeshes(final Map<String, Object> arguments) {
        return execution.ui(() -> reparentPartMeshesOnUi(arguments, true));
    }

    Map<String, Object> reparentPartMeshesOnUi(final Map<String, Object> arguments, final boolean chunkTransactions) {
        only(arguments, "partIds", "parent", "includeDescendantParts", "index");
        final Object rawPartIds = arguments.get("partIds");
        if (!(rawPartIds instanceof List<?> list) || list.isEmpty() || list.size() > 128) {
            throw new ToolInputException("partIds must be a non-empty list of at most 128 part IDs");
        }
        final List<String> requestedPartIds = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > 256) {
                throw new ToolInputException("partIds entries must be non-blank strings up to 256 characters");
            }
            requestedPartIds.add(text);
        }
        final ModelObjectReference parent = reference(object(arguments.get("parent"), "parent"));
        if (parent.kind() == ModelObjectKind.ART_MESH) {
            throw new ToolInputException("parent cannot be an art_mesh");
        }
        final boolean includeDescendants =
                optionalBoolean(arguments, "includeDescendantParts").orElse(true);
        final int index = optionalInteger(arguments, "index").orElse(-1);
        if (index < -1) {
            throw new ToolInputException("index must be -1 or non-negative");
        }
        final CubismModel model = activeModel()
                .orElseThrow(() -> new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
        final List<dev.turboism.sdk.cubism.model.Part> allParts = model.parts().all();
        final java.util.Set<String> knownParts = new java.util.HashSet<>();
        final Map<String, List<String>> childParts = new java.util.HashMap<>();
        for (dev.turboism.sdk.cubism.model.Part part : allParts) {
            final String id = part.id().value();
            knownParts.add(id);
            part.parentId()
                    .ifPresent(parentId -> childParts
                            .computeIfAbsent(parentId.value(), ignored -> new ArrayList<>())
                            .add(id));
        }
        for (String partId : requestedPartIds) {
            if (!knownParts.contains(partId)) {
                throw new ModelObjectOperationException(
                        ModelObjectOperationException.Code.NOT_FOUND, "Unknown part ID: " + partId);
            }
        }
        final java.util.Set<String> resolvedParts = new java.util.LinkedHashSet<>(requestedPartIds);
        if (includeDescendants) {
            final java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>(requestedPartIds);
            while (!queue.isEmpty()) {
                final String current = queue.poll();
                for (String child : childParts.getOrDefault(current, List.of())) {
                    if (resolvedParts.add(child)) {
                        queue.add(child);
                    }
                }
            }
        }
        final List<ModelObjectReference> targets = new ArrayList<>();
        for (dev.turboism.sdk.cubism.model.Drawable drawable : model.drawables().all()) {
            final String partId = drawable.parentPartId().map(id -> id.value()).orElse(null);
            if (partId == null || !resolvedParts.contains(partId)) {
                continue;
            }
            targets.add(new ModelObjectReference(
                    ModelObjectKind.ART_MESH, drawable.id().value()));
        }
        final int batchSize = 48;
        dev.turboism.sdk.cubism.transaction.AuthoringTransactionService transactions = null;
        if (chunkTransactions) {
            try {
                final var candidate = cubism.authoringTransactions();
                if (candidate != null) {
                    transactions = candidate;
                }
            } catch (RuntimeException ignored) {
                // Fall back to standalone reparent calls when grouped transactions are unavailable.
            }
        }
        int reparentedCount = 0;
        if (transactions != null && !targets.isEmpty()) {
            for (int start = 0; start < targets.size(); start += batchSize) {
                final List<ModelObjectReference> chunk =
                        targets.subList(start, Math.min(start + batchSize, targets.size()));
                final var txResult = McpTransactionDomain.executeOrJoin(
                        transactions,
                        dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions.of("MCP reparent part meshes"),
                        () -> {
                            for (ModelObjectReference target : chunk) {
                                service.reparent(target, parent, index);
                            }
                            return chunk.size();
                        });
                if (txResult.outcome() != dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome.COMMITTED) {
                    throw new ModelObjectOperationException(
                            ModelObjectOperationException.Code.FAILED,
                            "Batched reparent transaction failed: " + txResult.outcome());
                }
                reparentedCount += chunk.size();
            }
        } else {
            for (ModelObjectReference target : targets) {
                service.reparent(target, parent, index);
                reparentedCount++;
            }
        }
        return linked(
                entry("ok", true),
                entry("matchedPartCount", resolvedParts.size()),
                entry("reparentedCount", reparentedCount),
                entry("targetParent", reference(parent)));
    }

    private Map<String, Object> create(final Map<String, Object> arguments) {
        return execution.ui(() -> createOnUi(arguments));
    }

    Map<String, Object> createOnUi(final Map<String, Object> arguments) {
        only(
                arguments,
                "kind",
                "name",
                "parent",
                "parentPartId",
                "referenceObject",
                "positions",
                "uvs",
                "triangleIndices",
                "rows",
                "columns",
                "quadTransform",
                "controlPoints",
                "originX",
                "originY",
                "width",
                "height",
                "angle",
                "scale",
                "reflectedX",
                "reflectedY",
                "fitPartIds",
                "includeDescendantParts",
                "paddingRatio",
                "pivotAnchorX",
                "pivotAnchorY");
        final ModelObjectKind kind = kind(requiredString(arguments, "kind", 64));
        final String name = requiredString(arguments, "name", 256);
        final Optional<ModelObjectReference> parent = optionalParent(arguments);
        if (kind == ModelObjectKind.ALIAS) {
            return createAliasOnUi(name, parent, arguments);
        }
        final Map<String, Object> resolvedArgs = resolveAutoFitBounds(kind, arguments);
        final ModelObjectCreateRequest request =
                switch (kind) {
                    case PART -> new ModelObjectCreateRequest.Part(name, parent);
                    case ART_MESH -> new ModelObjectCreateRequest.ArtMesh(name, parent, artMeshGeometry(resolvedArgs));
                    case WARP_DEFORMER ->
                        new ModelObjectCreateRequest.WarpDeformer(name, parent, warpGrid(resolvedArgs));
                    case ROTATION_DEFORMER ->
                        new ModelObjectCreateRequest.RotationDeformer(name, parent, rotationForm(resolvedArgs));
                    case GLUE -> throw new ToolInputException("Creating glue objects is not supported by this tool");
                    case ART_PATH ->
                        throw new ToolInputException("Creating art_path objects is not supported by this tool");
                    case ALIAS -> throw new AssertionError("Handled above");
                };
        return linked(entry("ok", true), entry("object", descriptor(service.create(request))));
    }

    private Map<String, Object> createAliasOnUi(
            final String name, final Optional<ModelObjectReference> parent, final Map<String, Object> arguments) {
        only(arguments, "kind", "name", "parent", "parentPartId", "referenceObject");
        final Object rawReference = arguments.get("referenceObject");
        if (rawReference == null) {
            throw new ToolInputException("referenceObject is required for alias creation");
        }
        final ModelObjectReference referenceObject = reference(object(rawReference, "referenceObject"));
        final Optional<String> rawParentPartId = optionalString(arguments, "parentPartId");
        if (parent.isPresent() && rawParentPartId.isPresent()) {
            throw new ToolInputException("Specify either parent or parentPartId, not both");
        }
        final Optional<PartId> parentPartId;
        if (rawParentPartId.isPresent()) {
            parentPartId = Optional.of(new PartId(rawParentPartId.orElseThrow()));
        } else if (parent.isPresent()) {
            if (parent.orElseThrow().kind() != ModelObjectKind.PART) {
                throw new ToolInputException("alias parent must be a part");
            }
            parentPartId = Optional.of(new PartId(parent.orElseThrow().id()));
        } else {
            parentPartId = Optional.empty();
        }
        final CubismModel model = activeModel()
                .orElseThrow(() -> new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
        final Alias created;
        try {
            created = parentPartId.isPresent()
                    ? model.aliases().create(name, parentPartId, referenceObject)
                    : model.aliases().create(name, referenceObject);
        } catch (IllegalArgumentException failure) {
            throw new ToolInputException(
                    failure.getMessage() == null ? "Invalid alias reference or parent" : failure.getMessage());
        } catch (java.util.NoSuchElementException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.NOT_FOUND,
                    failure.getMessage() == null ? "Referenced object or parent part not found" : failure.getMessage(),
                    failure);
        } catch (UnsupportedOperationException failure) {
            throw new ModelObjectOperationException(
                    ModelObjectOperationException.Code.UNAVAILABLE,
                    failure.getMessage() == null ? "Model Alias creation is unavailable" : failure.getMessage(),
                    failure);
        }
        Optional<PartId> resolvedParent;
        try {
            resolvedParent = created.parentPartId();
        } catch (UnsupportedOperationException ignored) {
            resolvedParent = parentPartId;
        }
        final ModelObjectDescriptor createdDescriptor = new ModelObjectDescriptor(
                new ModelObjectReference(ModelObjectKind.ALIAS, created.id().value()),
                created.name(),
                resolvedParent.map(id -> new ModelObjectReference(ModelObjectKind.PART, id.value())));
        return linked(entry("ok", true), entry("object", descriptor(createdDescriptor)));
    }

    /** Auto-computes deformer bounds or pivot from {@code fitPartIds} when requested. */
    private Map<String, Object> resolveAutoFitBounds(final ModelObjectKind kind, final Map<String, Object> arguments) {
        if (!arguments.containsKey("fitPartIds")) {
            return arguments;
        }
        if (kind != ModelObjectKind.WARP_DEFORMER && kind != ModelObjectKind.ROTATION_DEFORMER) {
            throw new ToolInputException("fitPartIds is supported only for warp_deformer and rotation_deformer");
        }
        final Object rawPartIds = arguments.get("fitPartIds");
        if (!(rawPartIds instanceof List<?> list) || list.isEmpty() || list.size() > 128) {
            throw new ToolInputException("fitPartIds must contain 1..128 part IDs");
        }
        final List<String> partIds = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > 256) {
                throw new ToolInputException("fitPartIds entries must be non-blank strings");
            }
            partIds.add(text);
        }
        final boolean includeDescendants =
                optionalBoolean(arguments, "includeDescendantParts").orElse(true);
        final CubismModel model = activeModel()
                .orElseThrow(() -> new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
        final McpBoundsUtils.Bounds rawBounds = McpBoundsUtils.boundsForParts(model, partIds, includeDescendants)
                .orElseThrow(() -> new ToolInputException("fitPartIds matched no ArtMeshes with valid geometry"));
        final LinkedHashMap<String, Object> resolved = new LinkedHashMap<>(arguments);
        if (kind == ModelObjectKind.WARP_DEFORMER && !arguments.containsKey("controlPoints")) {
            final double paddingRatio = optionalFloat(arguments, "paddingRatio").orElse(0.15F);
            if (!Double.isFinite(paddingRatio) || paddingRatio < 0.0 || paddingRatio > 2.0) {
                throw new ToolInputException("paddingRatio must be within [0, 2]");
            }
            final McpBoundsUtils.Bounds padded = rawBounds.padded(paddingRatio);
            resolved.putIfAbsent("originX", (float) padded.minX());
            resolved.putIfAbsent("originY", (float) padded.minY());
            resolved.putIfAbsent("width", (float) Math.max(1.0, padded.width()));
            resolved.putIfAbsent("height", (float) Math.max(1.0, padded.height()));
        } else if (kind == ModelObjectKind.ROTATION_DEFORMER) {
            final double paddingRatio = optionalFloat(arguments, "paddingRatio").orElse(0.0F);
            if (!Double.isFinite(paddingRatio) || paddingRatio < 0.0 || paddingRatio > 2.0) {
                throw new ToolInputException("paddingRatio must be within [0, 2]");
            }
            final McpBoundsUtils.Bounds fit = paddingRatio > 0.0 ? rawBounds.padded(paddingRatio) : rawBounds;
            final double anchorX = optionalFloat(arguments, "pivotAnchorX").orElse(0.5F);
            final double anchorY = optionalFloat(arguments, "pivotAnchorY").orElse(0.5F);
            resolved.putIfAbsent("originX", (float) (fit.minX() + fit.width() * anchorX));
            resolved.putIfAbsent("originY", (float) (fit.minY() + fit.height() * anchorY));
        }
        return resolved;
    }

    private Map<String, Object> delete(final Map<String, Object> arguments) {
        return execution.ui(() -> deleteOnUi(arguments));
    }

    Map<String, Object> deleteOnUi(final Map<String, Object> arguments) {
        only(arguments, "kind", "id", "policy");
        final ModelObjectReference target = reference(arguments);
        final ModelObjectDeletePolicy policy = optionalString(arguments, "policy")
                .map(value -> switch (value) {
                    case "reject_referenced" -> ModelObjectDeletePolicy.REJECT_REFERENCED;
                    case "cascade" -> ModelObjectDeletePolicy.CASCADE;
                    case "reflect_to_children" -> ModelObjectDeletePolicy.REFLECT_TO_CHILDREN;
                    default ->
                        throw new ToolInputException(
                                "policy must be reject_referenced, cascade, or reflect_to_children");
                })
                .orElse(ModelObjectDeletePolicy.REJECT_REFERENCED);
        if (target.kind() == ModelObjectKind.ALIAS) {
            final CubismModel model = activeModel()
                    .orElseThrow(() -> new ModelObjectOperationException(
                            ModelObjectOperationException.Code.UNAVAILABLE, "No active Cubism model"));
            try {
                model.aliases().remove(new AliasId(target.id()));
            } catch (IllegalArgumentException failure) {
                throw new ToolInputException(failure.getMessage() == null ? "Invalid alias id" : failure.getMessage());
            } catch (java.util.NoSuchElementException failure) {
                throw new ModelObjectOperationException(
                        ModelObjectOperationException.Code.NOT_FOUND,
                        failure.getMessage() == null ? "Alias not found: " + target.id() : failure.getMessage(),
                        failure);
            } catch (UnsupportedOperationException failure) {
                throw new ModelObjectOperationException(
                        ModelObjectOperationException.Code.UNAVAILABLE,
                        failure.getMessage() == null ? "Model Alias deletion is unavailable" : failure.getMessage(),
                        failure);
            }
        } else {
            service.delete(target, policy);
        }
        final String policyName =
                switch (policy) {
                    case CASCADE -> "cascade";
                    case REFLECT_TO_CHILDREN -> "reflect_to_children";
                    case REJECT_REFERENCED -> "reject_referenced";
                };
        return linked(
                entry("ok", true),
                entry("deleted", true),
                entry("target", reference(target)),
                entry("policy", policyName));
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

    private Map<String, Object> committedCreate(final ModelObjectOperationException failure) {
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

    private Map<String, Object> toolFailure(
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

    private static ArtMeshGeometry artMeshGeometry(final Map<String, Object> arguments) {
        final Optional<Object> positionsValue = Optional.ofNullable(arguments.get("positions"));
        final Optional<Object> uvsValue = Optional.ofNullable(arguments.get("uvs"));
        final Optional<Object> indicesValue = Optional.ofNullable(arguments.get("triangleIndices"));
        if (positionsValue.isEmpty() && uvsValue.isEmpty() && indicesValue.isEmpty()) {
            return new ArtMeshGeometry(
                    List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f)),
                    List.of(new Point2(0.0f, 0.0f), new Point2(1.0f, 0.0f), new Point2(0.0f, 1.0f)),
                    List.of(0, 1, 2));
        }
        if (positionsValue.isEmpty() || uvsValue.isEmpty() || indicesValue.isEmpty()) {
            throw new ToolInputException("positions, uvs, and triangleIndices must be supplied together");
        }
        return new ArtMeshGeometry(
                points(positionsValue.orElseThrow(), "positions"),
                points(uvsValue.orElseThrow(), "uvs"),
                integers(indicesValue.orElseThrow(), "triangleIndices"));
    }

    private static WarpGrid warpGrid(final Map<String, Object> arguments) {
        final int rows = optionalInteger(arguments, "rows").orElse(2);
        final int columns = optionalInteger(arguments, "columns").orElse(2);
        if (rows < 1 || rows > 64 || columns < 1 || columns > 64) {
            throw new ToolInputException("rows and columns must be between 1 and 64");
        }
        final boolean quadTransform =
                optionalBoolean(arguments, "quadTransform").orElse(false);
        final List<Point2> controlPoints;
        if (arguments.containsKey("controlPoints")) {
            controlPoints = points(arguments.get("controlPoints"), "controlPoints");
        } else {
            final float originX = optionalFloat(arguments, "originX").orElse(0.0f);
            final float originY = optionalFloat(arguments, "originY").orElse(0.0f);
            final float width = optionalFloat(arguments, "width").orElse(1.0f);
            final float height = optionalFloat(arguments, "height").orElse(1.0f);
            if (!(width > 0.0f) || !(height > 0.0f)) {
                throw new ToolInputException("width and height must be positive");
            }
            final ArrayList<Point2> generated = new ArrayList<>((rows + 1) * (columns + 1));
            for (int row = 0; row <= rows; row++) {
                final float y = originY + height * row / rows;
                for (int column = 0; column <= columns; column++) {
                    final float x = originX + width * column / columns;
                    generated.add(new Point2(x, y));
                }
            }
            controlPoints = List.copyOf(generated);
        }
        return new WarpGrid(rows, columns, quadTransform, controlPoints);
    }

    private static RotationDeformerForm rotationForm(final Map<String, Object> arguments) {
        return new RotationDeformerForm(
                optionalFloat(arguments, "angle").orElse(0.0f),
                optionalFloat(arguments, "originX").orElse(0.0f),
                optionalFloat(arguments, "originY").orElse(0.0f),
                optionalFloat(arguments, "scale").orElse(1.0f),
                optionalBoolean(arguments, "reflectedX").orElse(false),
                optionalBoolean(arguments, "reflectedY").orElse(false));
    }

    private static Optional<ModelObjectReference> optionalParent(final Map<String, Object> arguments) {
        final Object value = arguments.get("parent");
        if (value == null) return Optional.empty();
        return Optional.of(reference(object(value, "parent")));
    }

    private static ModelObjectReference reference(final Map<String, Object> values) {
        return new ModelObjectReference(kind(requiredString(values, "kind", 64)), requiredString(values, "id", 256));
    }

    private static ModelObjectKind kind(final String value) {
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "part" -> ModelObjectKind.PART;
            case "art_mesh", "artmesh" -> ModelObjectKind.ART_MESH;
            case "warp_deformer", "warp" -> ModelObjectKind.WARP_DEFORMER;
            case "rotation_deformer", "rotation" -> ModelObjectKind.ROTATION_DEFORMER;
            case "glue" -> ModelObjectKind.GLUE;
            case "art_path", "artpath" -> ModelObjectKind.ART_PATH;
            case "alias" -> ModelObjectKind.ALIAS;
            default ->
                throw new ToolInputException(
                        "kind must be part, art_mesh, warp_deformer, rotation_deformer, glue, art_path, or alias");
        };
    }

    private static Map<String, Object> descriptor(final ModelObjectDescriptor value) {
        return linked(
                entry("kind", wire(value.reference().kind())),
                entry("id", value.reference().id()),
                entry("name", value.name()),
                entry("parent", value.parent().map(McpTools::reference).orElse(null)));
    }

    private static Map<String, Object> reference(final ModelObjectReference value) {
        return linked(entry("kind", wire(value.kind())), entry("id", value.id()));
    }

    private static String wire(final ModelObjectKind kind) {
        return switch (kind) {
            case PART -> "part";
            case ART_MESH -> "art_mesh";
            case WARP_DEFORMER -> "warp_deformer";
            case ROTATION_DEFORMER -> "rotation_deformer";
            case GLUE -> "glue";
            case ART_PATH -> "art_path";
            case ALIAS -> "alias";
        };
    }

    private static Map<String, Object> parameter(final Parameter value) {
        final ParameterAppearance appearance = value.ui();
        return linked(
                entry("id", value.id().value()),
                entry("name", value.name().orElse("")),
                entry("currentValue", (double) value.getValue()),
                entry("minValue", (double) value.getMinimumValue()),
                entry("maxValue", (double) value.getMaximumValue()),
                entry("defaultValue", (double) value.getDefaultValue()),
                entry("visible", appearance.visible().orElse(false)),
                entry("editable", appearance.editable().orElse(false)));
    }

    private static Map<String, Object> clipMaskRecord(final ClipMaskRecord value) {
        return linked(
                entry("guid", value.guid()),
                entry("id", value.id()),
                entry("displayName", value.displayName()),
                entry("inverted", value.inverted()),
                entry("orderedMaskGuids", value.orderedMaskGuids()));
    }

    private static Map<String, Object> project(final ProjectSnapshot value) {
        return linked(
                entry("projectId", value.projectId()),
                entry("name", value.name()),
                entry(
                        "contents",
                        value.contents().stream().map(McpTools::projectContent).toList()),
                entry(
                        "documents",
                        value.documents().stream().map(McpTools::document).toList()));
    }

    private static Map<String, Object> projectContent(final ProjectContentSnapshot value) {
        return linked(
                entry("contentId", value.contentId()),
                entry("name", value.name()),
                entry("kind", value.kind().name()),
                entry("documentIds", value.documentIds()),
                entry(
                        "resources",
                        value.resources().stream()
                                .map(McpTools::projectResource)
                                .toList()));
    }

    private static Map<String, Object> projectResource(final ProjectResourceSnapshot value) {
        return linked(
                entry("resourceId", value.resourceId()),
                entry("name", value.name()),
                entry("kind", value.kind().name()),
                entry("relativePath", value.relativePath().orElse(null)));
    }

    private static Map<String, Object> document(final DocumentSnapshot value) {
        return linked(
                entry("documentId", value.documentId()),
                entry("name", value.name()),
                entry("kind", value.kind().name()),
                entry("relativePath", value.relativePath()),
                entry("contentId", value.contentId().orElse(null)),
                entry("model", value.model().map(McpTools::model).orElse(null)),
                entry("animation", value.animation().map(McpTools::animation).orElse(null)));
    }

    private static Map<String, Object> animation(final AnimationSnapshot value) {
        return linked(
                entry("animationId", value.animationId()),
                entry("name", value.name()),
                entry("sceneDocumentIds", value.sceneDocumentIds()),
                entry("activeSceneDocumentId", value.activeSceneDocumentId().orElse(null)));
    }

    private static Map<String, Object> model(final ModelSnapshot value) {
        return linked(
                entry("modelId", value.modelId()),
                entry("name", value.name()),
                entry(
                        "objects",
                        value.objects().stream().map(McpTools::modelObject).toList()),
                entry(
                        "parameters",
                        value.parameters().stream()
                                .map(McpTools::parameterSnapshot)
                                .toList()),
                entry(
                        "artMeshes",
                        value.artMeshes().stream().map(McpTools::artMesh).toList()),
                entry(
                        "deformers",
                        value.deformers().stream().map(McpTools::deformer).toList()));
    }

    private static Map<String, Object> modelObject(final ModelObjectSnapshot value) {
        if (value instanceof ParameterSnapshot parameter) return parameterSnapshot(parameter);
        if (value instanceof ArtMeshSnapshot mesh) return artMesh(mesh);
        if (value instanceof DeformerSnapshot deformer) return deformer(deformer);
        throw new IllegalArgumentException(
                "Unsupported model object snapshot: " + value.getClass().getName());
    }

    private static Map<String, Object> parameterSnapshot(final ParameterSnapshot value) {
        return linked(
                entry("id", value.id()),
                entry("name", value.name()),
                entry("value", value.value()),
                entry("defaultValue", value.defaultValue()),
                entry("minValue", value.minValue()),
                entry("maxValue", value.maxValue()),
                entry("visible", value.visible()),
                entry("editable", value.editable()));
    }

    private static Map<String, Object> artMesh(final ArtMeshSnapshot value) {
        return linked(
                entry("id", value.id()),
                entry("name", value.name()),
                entry("textureId", value.textureId().orElse(null)),
                entry("visible", value.visible()),
                entry("renderable", value.renderable()));
    }

    private static Map<String, Object> deformer(final DeformerSnapshot value) {
        return linked(
                entry("id", value.id()),
                entry("name", value.name()),
                entry("type", value.type().name()),
                entry("parentId", value.parentId().orElse(null)),
                entry("childIds", value.childIds()));
    }

    private static Map<String, Object> selection(final SelectionSnapshot value) {
        return linked(
                entry("selectedObjectIds", value.selectedObjectIds()),
                entry("activeParameterId", value.activeParameterId().orElse(null)),
                entry("activeArtMeshId", value.activeArtMeshId().orElse(null)),
                entry("activeDeformerId", value.activeDeformerId().orElse(null)));
    }

    private static Map<String, Object> psdDocument(final PsdDocumentSnapshot value) {
        return linked(
                entry("documentId", value.documentId()),
                entry("relativePath", value.relativePath()),
                entry("layers", value.layers().stream().map(McpTools::psdLayer).toList()));
    }

    private static Map<String, Object> psdLayer(final PsdDocumentSnapshot.PsdLayerSnapshot value) {
        return linked(
                entry("layerId", value.layerId()), entry("name", value.name()), entry("visible", value.visible()));
    }

    private static Map<String, Object> clipMask(final ClipMaskSnapshot value) {
        return linked(
                entry("targetMeshId", value.targetMeshId()),
                entry("orderedMaskSourceIds", value.orderedMaskSourceIds()),
                entry("inverted", value.inverted()));
    }

    private static Map<String, Object> textureAtlas(final TextureAtlasSnapshot value) {
        return linked(
                entry("atlasId", value.atlasId()),
                entry("width", value.width()),
                entry("height", value.height()),
                entry("textureIds", value.textureIds()));
    }

    private static Map<String, Object> renderStatus(final RenderStatusSnapshot value) {
        return linked(
                entry("rendering", value.rendering()),
                entry("framesPerSecond", value.framesPerSecond()),
                entry("rendererName", value.rendererName()));
    }

    private static Map<String, Object> workspace(final WorkspaceSnapshot value) {
        return linked(
                entry("workspaceId", value.workspaceId()),
                entry("displayName", value.displayName()),
                entry("rootRelativePath", value.rootRelativePath()),
                entry("recentProjectIds", value.recentProjectIds()));
    }

    private static Map<String, Object> themeStatus(final ThemeStatusSnapshot value) {
        return linked(
                entry("themeId", value.themeId()),
                entry("displayName", value.displayName()),
                entry("dark", value.dark()));
    }

    private static <T> Object list(final List<T> values, final Function<T, Map<String, Object>> serializer) {
        return values.isEmpty() ? null : values.stream().map(serializer).toList();
    }

    private static boolean containsIgnoreCase(final String text, final String fragment) {
        return text.toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT));
    }

    private static List<Point2> points(final Object value, final String label) {
        final List<Object> values = array(value, label);
        final ArrayList<Point2> result = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            final Map<String, Object> point = object(values.get(index), label + "[" + index + "]");
            only(point, "x", "y");
            result.add(new Point2(requiredFloat(point, "x"), requiredFloat(point, "y")));
        }
        return List.copyOf(result);
    }

    private static List<Integer> integers(final Object value, final String label) {
        final List<Object> values = array(value, label);
        final ArrayList<Integer> result = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            result.add(integer(values.get(index), label + "[" + index + "]"));
        }
        return List.copyOf(result);
    }

    private static String requiredString(final Map<String, Object> values, final String key, final int maxLength) {
        final Object value = values.get(key);
        if (!(value instanceof String text)) {
            throw new ToolInputException(key + " must be a string");
        }
        final String normalized = text.strip();
        if (normalized.isEmpty()) throw new ToolInputException(key + " must not be blank");
        if (normalized.length() > maxLength) {
            throw new ToolInputException(key + " must not exceed " + maxLength + " characters");
        }
        return normalized;
    }

    private static Optional<String> optionalString(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(requiredString(values, key, 256));
    }

    private static float requiredFloat(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key)) throw new ToolInputException(key + " is required");
        return floating(values.get(key), key);
    }

    private static Optional<Float> optionalFloat(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(floating(values.get(key), key));
    }

    private static float floating(final Object value, final String label) {
        if (!(value instanceof Number number)) {
            throw new ToolInputException(label + " must be a number");
        }
        final float result = number.floatValue();
        if (!Float.isFinite(result)) throw new ToolInputException(label + " must be finite");
        return result;
    }

    private static Optional<Integer> optionalInteger(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        return Optional.of(integer(values.get(key), key));
    }

    private static int integer(final Object value, final String label) {
        try {
            if (value instanceof BigDecimal decimal) return decimal.intValueExact();
            if (value instanceof Byte || value instanceof Short || value instanceof Integer) {
                return ((Number) value).intValue();
            }
            if (value instanceof Long number) return Math.toIntExact(number);
        } catch (ArithmeticException failure) {
            throw new ToolInputException(label + " must be a 32-bit integer");
        }
        throw new ToolInputException(label + " must be an integer");
    }

    private static Optional<Boolean> optionalBoolean(final Map<String, Object> values, final String key) {
        if (!values.containsKey(key) || values.get(key) == null) return Optional.empty();
        final Object value = values.get(key);
        if (!(value instanceof Boolean flag)) {
            throw new ToolInputException(key + " must be a boolean");
        }
        return Optional.of(flag);
    }

    private static Map<String, Object> object(final Object value, final String label) {
        if (!(value instanceof Map<?, ?> raw)) {
            throw new ToolInputException(label + " must be an object");
        }
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new ToolInputException(label + " contains a non-string key");
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static List<Object> array(final Object value, final String label) {
        if (!(value instanceof List<?> values)) {
            throw new ToolInputException(label + " must be an array");
        }
        return new ArrayList<>(values);
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final java.util.Set<String> names = java.util.Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) throw new ToolInputException("unknown argument: " + key);
        }
    }

    private static Map<String, Object> tool(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final Map<String, Object> annotations) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("annotations", annotations));
    }

    private static Map<String, Object> createSchema() {
        return McpSchemas.object(
                properties(
                        entry("kind", kindSchema("Object family to create.")),
                        entry("name", stringSchema("Display name.", 1, 256)),
                        entry(
                                "parent",
                                McpSchemas.object(
                                        properties(
                                                entry("kind", kindSchema("Parent object family.")),
                                                entry("id", stringSchema("Parent object ID.", 1, 256))),
                                        List.of("kind", "id"))),
                        entry("parentPartId", stringSchema("Optional parent Part ID for alias creation.", 1, 256)),
                        entry(
                                "referenceObject",
                                McpSchemas.object(
                                        properties(
                                                entry(
                                                        "kind",
                                                        kindSchema("Referenced object family for alias creation.")),
                                                entry("id", stringSchema("Referenced object ID.", 1, 256))),
                                        List.of("kind", "id"))),
                        entry("positions", pointArraySchema("ArtMesh vertex positions.")),
                        entry("uvs", pointArraySchema("ArtMesh UV coordinates.")),
                        entry(
                                "triangleIndices",
                                linked(
                                        entry("type", "array"),
                                        entry("description", "ArtMesh triangle vertex indices."),
                                        entry("items", Map.of("type", "integer", "minimum", 0)))),
                        entry("rows", integerSchema("Warp grid rows.", 1, 64)),
                        entry("columns", integerSchema("Warp grid columns.", 1, 64)),
                        entry("quadTransform", Map.of("type", "boolean")),
                        entry("controlPoints", pointArraySchema("Explicit Warp control points.")),
                        entry("originX", Map.of("type", "number")),
                        entry("originY", Map.of("type", "number")),
                        entry("width", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("height", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("angle", Map.of("type", "number")),
                        entry("scale", linked(entry("type", "number"), entry("exclusiveMinimum", 0))),
                        entry("reflectedX", Map.of("type", "boolean")),
                        entry("reflectedY", Map.of("type", "boolean"))),
                List.of("kind", "name"));
    }

    private static Map<String, Object> pointArraySchema(final String description) {
        return linked(
                entry("type", "array"),
                entry("description", description),
                entry(
                        "items",
                        McpSchemas.object(
                                properties(entry("x", Map.of("type", "number")), entry("y", Map.of("type", "number"))),
                                List.of("x", "y"))));
    }

    private static Map<String, Object> kindSchema(final String description) {
        return enumSchema(
                description, List.of("part", "art_mesh", "warp_deformer", "rotation_deformer", "art_path", "alias"));
    }

    private static Map<String, Object> enumSchema(final String description, final List<String> values) {
        return linked(entry("type", "string"), entry("description", description), entry("enum", values));
    }

    private static Map<String, Object> stringSchema(final String description, final int minimum, final int maximum) {
        return linked(
                entry("type", "string"),
                entry("description", description),
                entry("minLength", minimum),
                entry("maxLength", maximum));
    }

    private static Map<String, Object> integerSchema(final String description, final int minimum, final int maximum) {
        return linked(
                entry("type", "integer"),
                entry("description", description),
                entry("minimum", minimum),
                entry("maximum", maximum));
    }

    private static final class ToolInputException extends RuntimeException {
        private ToolInputException(final String message) {
            super(message);
        }
    }

    @FunctionalInterface
    private interface ServiceCall<T> {
        T run() throws CubismServiceException;
    }

    private static final class ReadServiceException extends RuntimeException {
        private ReadServiceException(final CubismServiceException failure) {
            super(
                    failure.getMessage() == null || failure.getMessage().isBlank()
                            ? "Cubism read service failed"
                            : failure.getMessage());
        }
    }
}
