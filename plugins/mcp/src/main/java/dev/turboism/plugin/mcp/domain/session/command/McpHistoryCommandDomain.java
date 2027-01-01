package dev.turboism.plugin.mcp.domain.session.command;

import static dev.turboism.plugin.mcp.support.McpJsonSupport.safeMessage;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.plugin.mcp.domain.common.McpResourceCatalog;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpOutputSchemas;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorDeformerValidationResult;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsRequest;
import dev.turboism.sdk.cubism.command.EditorModelingStatisticsResult;
import dev.turboism.sdk.cubism.command.EditorParameterMappingValidationResult;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorValidateDeformerDialogRequest;
import dev.turboism.sdk.cubism.command.EditorValidateParameterMappingDialogRequest;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.ModelStatistics;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Standalone MCP domain for active-document history and safe Editor commands.
 *
 * <p>This class deliberately owns only immutable MCP contracts and SDK translation. Transport,
 * session, and plugin-context composition remain outside this seam.</p>
 */
public final class McpHistoryCommandDomain {

    /** Cross-package constant or field for history resource. */
    public static final String HISTORY_RESOURCE = "turboism://active/document/history";

    /** Constant or field for editor commands resource. */
    public static final String EDITOR_COMMANDS_RESOURCE = "turboism://host/editor-commands";
    /** Cross-package constant or field for history read. */
    public static final String HISTORY_READ = "turboism.history.read";
    /** Cross-package constant or field for history undo. */
    public static final String HISTORY_UNDO = "turboism.history.undo";
    /** Cross-package constant or field for history redo. */
    public static final String HISTORY_REDO = "turboism.history.redo";

    /** Constant or field for editor commands execute. */
    public static final String EDITOR_COMMANDS_EXECUTE = "turboism.editor_commands.execute";

    static final String JSON_MIME_TYPE = "application/json";
    static final int MAX_ARGUMENT_STRING_LENGTH = 256;
    static final List<String> HISTORY_SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();

    private final CubismHistory history;
    private final EditorCommandService editorCommands;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpHistoryCommandDomain} instance.
     *
     * @param history the history
     * @param editorCommands the editor commands
     */
    public McpHistoryCommandDomain(final CubismHistory history, final EditorCommandService editorCommands) {
        this(history, editorCommands, immediateExecution());
    }

    /**
     * Creates a new {@code McpHistoryCommandDomain} instance.
     *
     * @param history the history
     * @param editorCommands the editor commands
     * @param execution the execution
     */
    public McpHistoryCommandDomain(
            final CubismHistory history,
            final EditorCommandService editorCommands,
            final McpExecutionBridge execution) {
        this.history = Objects.requireNonNull(history, "history");
        this.editorCommands = Objects.requireNonNull(editorCommands, "editorCommands");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    List<ResourceDefinition> resourceDefinitions() {
        return List.of(
                new ResourceDefinition(
                        HISTORY_RESOURCE,
                        "Active document history",
                        "Current immutable Undo-history snapshot for the active Cubism document.",
                        JSON_MIME_TYPE),
                new ResourceDefinition(
                        EDITOR_COMMANDS_RESOURCE,
                        "Editor command capabilities",
                        "Currently available direct Editor commands and the fixed typed request contracts.",
                        JSON_MIME_TYPE));
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(toolDefinitions().stream()
                .map(definition -> McpRegisteredTool.typed(
                        publicDefinition(definition),
                        effect(definition.name()),
                        McpExecutionAffinity.UI_THREAD,
                        HISTORY_READ.equals(definition.name()),
                        versionSupport(definition.name()),
                        execution,
                        arguments -> McpHistoryCommandSupport.toolEnvelope(call(definition.name(), arguments))))
                .toList());
    }

    private static Map<String, Object> publicDefinition(final ToolDefinition definition) {
        return immutableMap(
                entry("name", definition.name()),
                entry("title", definition.title()),
                entry("description", definition.description()),
                entry("inputSchema", definition.inputSchema()),
                entry("outputSchema", outputSchema(definition.name())),
                entry("annotations", definition.annotations()));
    }

    private static McpOperationEffect effect(final String name) {
        if (HISTORY_READ.equals(name)) return McpOperationEffect.READ;
        if (HISTORY_UNDO.equals(name) || HISTORY_REDO.equals(name)) {
            return McpOperationEffect.HISTORY_CONTROL;
        }
        return McpOperationEffect.EXTERNAL_SIDE_EFFECT;
    }

    private static McpVersionSupport versionSupport(final String name) {
        if (HISTORY_READ.equals(name)) {
            return McpVersionSupport.exact("cubism.editor-history.read", HISTORY_SUPPORTED_VERSIONS);
        }
        if (HISTORY_UNDO.equals(name) || HISTORY_REDO.equals(name)) {
            return McpVersionSupport.exact("cubism.editor-history.move", HISTORY_SUPPORTED_VERSIONS);
        }
        final String commandCap = "cubism.editor-ui.top-menu";
        final List<String> commandVersions = McpVersionMatrix.capability(commandCap);
        return McpVersionSupport.exact(
                commandCap,
                commandVersions,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "direct",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                commandVersions,
                                "Dispatches a verified EditorCommand across all 21 reviewed Cubism 5.x releases"),
                        McpVersionSupport.OperationSupport.available(
                                "typed",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                commandVersions,
                                "Dispatches a verified EditorParameterizedRequest across all 21 reviewed Cubism 5.x releases")));
    }

    private static McpExecutionBridge immediateExecution() {
        return new McpExecutionBridge(new dev.turboism.sdk.ui.UiScheduler() {
            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThread(final Runnable work) {
                work.run();
                return () -> {};
            }

            @Override
            public dev.turboism.sdk.plugin.Registration runOnUiThreadLater(
                    final Runnable work, final java.time.Duration delay) {
                throw new UnsupportedOperationException();
            }
        });
    }

    /**
     * Handles resources.
     *
     * @return the result
     */
    public McpResourceCatalog resources() {
        final List<ResourceDefinition> resourceList = resourceDefinitions();
        final Set<String> knownUris =
                Set.copyOf(resourceList.stream().map(ResourceDefinition::uri).toList());
        final List<Map<String, Object>> definitions = resourceList.stream()
                .map(definition -> immutableMap(
                        entry("uri", definition.uri()),
                        entry(
                                "name",
                                definition
                                        .name()
                                        .toLowerCase(java.util.Locale.ROOT)
                                        .replace(' ', '-')),
                        entry("title", definition.name()),
                        entry("description", definition.description()),
                        entry("mimeType", definition.mimeType())))
                .toList();
        return new McpResourceCatalog(definitions, List.of(), uri -> {
            // Reject foreign URIs before entering the UI bridge so combined catalogs can fall through.
            if (!knownUris.contains(uri)) {
                throw new McpResourceCatalog.ResourceNotFound(uri);
            }
            return execution.ui(() -> {
                final ResourceReadResult result;
                try {
                    result = read(uri);
                } catch (IllegalArgumentException failure) {
                    throw new McpResourceCatalog.ResourceNotFound(uri);
                }
                return List.of(immutableMap(
                        entry("uri", result.uri()),
                        entry("mimeType", result.mimeType()),
                        entry("text", McpJsonSupport.stringify(result.content()))));
            });
        });
    }

    List<ToolDefinition> toolDefinitions() {
        return List.of(
                new ToolDefinition(
                        HISTORY_READ,
                        "Read active document history",
                        "Returns the current immutable Undo-history snapshot, including stable Turboism "
                                + "entry identities and transaction identities when available.",
                        emptyObjectSchema(),
                        immutableMap(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))),
                new ToolDefinition(
                        HISTORY_UNDO,
                        "Undo active document history",
                        "Moves the active document Undo cursor backward by a positive number of steps. "
                                + "The required generation and revision must match a freshly read history snapshot.",
                        historyStepSchema(),
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))),
                new ToolDefinition(
                        HISTORY_REDO,
                        "Redo active document history",
                        "Moves the active document Undo cursor forward by a positive number of steps. "
                                + "The required generation and revision must match a freshly read history snapshot.",
                        historyStepSchema(),
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))),
                new ToolDefinition(
                        EDITOR_COMMANDS_EXECUTE,
                        "Execute an Editor command",
                        "Executes a currently available direct EditorCommand or a registered MCP-safe typed "
                                + "request contract. File-command requests and raw path fields are intentionally "
                                + "unsupported.",
                        McpHistoryCommandSupport.editorCommandSchema(),
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> outputSchema(final String name) {
        if (HISTORY_READ.equals(name)) return McpOutputSchemas.historyRead();
        if (HISTORY_UNDO.equals(name) || HISTORY_REDO.equals(name)) {
            return McpOutputSchemas.historyMove();
        }
        return McpOutputSchemas.editorCommand();
    }

    private static Map<String, Object> emptyObjectSchema() {
        return immutableMap(
                entry("type", "object"), entry("properties", Map.of()), entry("additionalProperties", false));
    }

    private static Map<String, Object> historyStepSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry(
                                        "expectedGeneration",
                                        immutableMap(entry("type", "integer"), entry("minimum", 0))),
                                entry("expectedRevision", immutableMap(entry("type", "integer"), entry("minimum", 0))),
                                entry("steps", immutableMap(entry("type", "integer"), entry("minimum", 1))),
                                entry(
                                        "expectedTopEntryId",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", 128))),
                                entry(
                                        "expectedTransactionId",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", 128))))),
                entry("required", List.of("expectedGeneration", "expectedRevision", "steps")),
                entry("additionalProperties", false));
    }

    /**
     * Handles read.
     *
     * @param uri uri
     * @return result of read
     */
    public ResourceReadResult read(final String uri) {
        final String requested = McpHistoryCommandSupport.requireText(uri, "uri");
        return switch (requested) {
            case HISTORY_RESOURCE ->
                new ResourceReadResult(requested, JSON_MIME_TYPE, historySnapshot(history.snapshot()));
            case EDITOR_COMMANDS_RESOURCE ->
                new ResourceReadResult(
                        requested,
                        JSON_MIME_TYPE,
                        immutableMap(
                                entry("availableDirectCommands", availableDirectCommandIds()),
                                entry("typedContracts", typedContracts()),
                                entry("nonHeadlessUiCommands", nonHeadlessUiCommands())));
            default -> throw new IllegalArgumentException("Unknown MCP resource: " + requested);
        };
    }

    /**
     * Handles call.
     *
     * @param toolName tool name
     * @param arguments arguments
     * @return result of call
     */
    public ToolCallResult call(final String toolName, final Map<String, Object> arguments) {
        final String requested = McpHistoryCommandSupport.requireText(toolName, "toolName");
        final Map<String, Object> checked = McpHistoryCommandSupport.immutableArguments(arguments);
        try {
            return switch (requested) {
                case HISTORY_READ -> ToolCallResult.success(readHistory(checked));
                case HISTORY_UNDO -> ToolCallResult.success(moveHistory(checked, true));
                case HISTORY_REDO -> ToolCallResult.success(moveHistory(checked, false));
                case EDITOR_COMMANDS_EXECUTE -> ToolCallResult.success(executeEditorCommand(checked));
                default -> ToolCallResult.failure("INVALID_ARGUMENT", "Unknown MCP tool: " + requested);
            };
        } catch (InputException failure) {
            return ToolCallResult.failure("INVALID_ARGUMENT", failure.getMessage());
        } catch (RuntimeException failure) {
            return ToolCallResult.failure("FAILED", safeMessage(failure));
        }
    }

    private Map<String, Object> readHistory(final Map<String, Object> arguments) {
        only(arguments);
        final HistorySnapshot snapshot = history.snapshot();
        return immutableMap(
                entry("ok", snapshot.availability() == HistorySnapshot.Availability.AVAILABLE),
                entry("snapshot", historySnapshot(snapshot)),
                entry(
                        "diagnosticId",
                        snapshot.availability() == HistorySnapshot.Availability.AVAILABLE
                                ? null
                                : "mcp.history.unavailable"));
    }

    private Map<String, Object> moveHistory(final Map<String, Object> arguments, final boolean undo) {
        only(
                arguments,
                "expectedGeneration",
                "expectedRevision",
                "steps",
                "expectedTopEntryId",
                "expectedTransactionId");
        final long expectedGeneration =
                McpHistoryCommandSupport.requiredNonNegativeLong(arguments, "expectedGeneration");
        final long expectedRevision = McpHistoryCommandSupport.requiredNonNegativeLong(arguments, "expectedRevision");
        final int steps = McpHistoryCommandSupport.requiredPositiveInteger(arguments, "steps");
        final HistorySnapshot current = history.snapshot();
        final HistoryMoveResult result;
        if (current.availability() != HistorySnapshot.Availability.AVAILABLE) {
            result = unavailable(current, "mcp.history.unavailable");
        } else if (current.generation() != expectedGeneration || current.revision() != expectedRevision) {
            result = stale(current);
        } else if (!guardMatches(current, undo, arguments)) {
            result = stale(current);
        } else {
            final int target = undo
                    ? Math.max(0, current.position() - steps)
                    : Math.min(current.entries().size(), current.position() + steps);
            result = history.moveTo(expectedGeneration, expectedRevision, target);
        }
        return historyMoveResult(result);
    }

    private static boolean guardMatches(
            final HistorySnapshot current, final boolean undo, final Map<String, Object> arguments) {
        final Optional<String> expectedEntryId =
                McpHistoryCommandSupport.optionalString(arguments, "expectedTopEntryId");
        final Optional<String> expectedTransactionId =
                McpHistoryCommandSupport.optionalString(arguments, "expectedTransactionId");
        if (expectedEntryId.isEmpty() && expectedTransactionId.isEmpty()) return true;
        final int guardedIndex = undo ? current.position() - 1 : current.position();
        if (guardedIndex < 0 || guardedIndex >= current.entries().size()) return false;
        final HistoryEntry guarded = current.entries().get(guardedIndex);
        return expectedEntryId
                        .map(expected -> guarded.entryId()
                                .map(id -> expected.equals(id.value()))
                                .orElse(false))
                        .orElse(true)
                && expectedTransactionId
                        .map(expected ->
                                guarded.transactionId().map(expected::equals).orElse(false))
                        .orElse(true);
    }

    private Map<String, Object> executeEditorCommand(final Map<String, Object> arguments) {
        final String kind = requiredString(arguments, "kind");
        if ("direct".equals(kind)) {
            only(arguments, "kind", "commandId");
            return commandResult(executeDirect(requiredString(arguments, "commandId")));
        }
        final EditorParameterizedRequest request =
                McpParameterizedCommandRegistry.defaultRegistry().parse(kind, arguments);
        if (request instanceof EditorModelingStatisticsRequest statsRequest) {
            final EditorModelingStatisticsResult statsResult = editorCommands.executeModelingStatistics(statsRequest);
            return statsResult
                    .statistics()
                    .map(stats ->
                            commandResultWithPayload(statsResult.commandResult(), "statistics", modelStatistics(stats)))
                    .orElseGet(() -> commandResult(statsResult.commandResult()));
        }
        if (request instanceof EditorValidateDeformerDialogRequest deformerRequest) {
            final EditorDeformerValidationResult validationResult =
                    editorCommands.executeDeformerValidation(deformerRequest);
            return validationResult
                    .report()
                    .map(report -> commandResultWithPayload(
                            validationResult.commandResult(),
                            "deformerValidation",
                            McpHistoryCommandSupport.deformerValidationReport(report)))
                    .orElseGet(() -> commandResult(validationResult.commandResult()));
        }
        if (request instanceof EditorValidateParameterMappingDialogRequest mappingRequest) {
            final EditorParameterMappingValidationResult validationResult =
                    editorCommands.executeParameterMappingValidation(mappingRequest);
            return validationResult
                    .report()
                    .map(report -> commandResultWithPayload(
                            validationResult.commandResult(),
                            "parameterMappingValidation",
                            McpHistoryCommandSupport.parameterMappingReport(report)))
                    .orElseGet(() -> commandResult(validationResult.commandResult()));
        }
        final EditorCommandResult result = editorCommands.execute(request);
        if (result.executed()
                && request instanceof dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest pasteRequest) {
            return commandResultWithPayload(
                    result,
                    "effectiveState",
                    immutableMap(
                            entry("overwriteKeyform", pasteRequest.overwriteKeyform()),
                            entry("blendWeight", pasteRequest.blendWeight()),
                            entry("readbackVerified", true)));
        }
        return commandResult(result);
    }

    private EditorCommandResult executeDirect(final String commandId) {
        final EditorCommand command = directCommand(commandId);
        final Set<EditorCommand> available = editorCommands.available();
        // The resource is informational only. The availability check immediately before execution
        // closes the interval between discovery and invocation without trying to infer host state.
        if (available == null || !available.contains(command)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.id());
        }
        return editorCommands.execute(command);
    }

    private static EditorCommand directCommand(final String commandId) {
        for (EditorCommand command : EditorCommand.values()) {
            if (command.id().equals(commandId)) return command;
        }
        throw new InputException("commandId is not a direct EditorCommand");
    }

    private List<String> availableDirectCommandIds() {
        final Set<EditorCommand> available = editorCommands.available();
        if (available == null || available.isEmpty()) return List.of();
        final ArrayList<String> ids = new ArrayList<>();
        for (EditorCommand command : EditorCommand.values()) {
            if (available.contains(command)) ids.add(command.id());
        }
        return List.copyOf(ids);
    }

    private static List<Map<String, Object>> typedContracts() {
        return McpParameterizedCommandRegistry.defaultRegistry().typedContracts();
    }

    private static List<Map<String, Object>> nonHeadlessUiCommands() {
        return McpParameterizedCommandRegistry.defaultRegistry().nonHeadlessUiCommands();
    }

    private static HistoryMoveResult stale(final HistorySnapshot current) {
        return new HistoryMoveResult(
                HistoryMoveResult.Outcome.REJECTED_STALE, current, Optional.of("mcp.history.precondition.stale"));
    }

    private static HistoryMoveResult unavailable(final HistorySnapshot current, final String diagnosticId) {
        return new HistoryMoveResult(HistoryMoveResult.Outcome.UNAVAILABLE, current, Optional.of(diagnosticId));
    }

    private static Map<String, Object> historyMoveResult(final HistoryMoveResult result) {
        return immutableMap(
                entry(
                        "ok",
                        result.outcome() == HistoryMoveResult.Outcome.MOVED
                                || result.outcome() == HistoryMoveResult.Outcome.NO_CHANGE),
                entry("outcome", result.outcome().name()),
                entry("snapshot", historySnapshot(result.snapshot())),
                entry("diagnosticId", result.diagnosticId().orElse(null)));
    }

    private static Map<String, Object> historySnapshot(final HistorySnapshot snapshot) {
        return immutableMap(
                entry("availability", snapshot.availability().name()),
                entry("generation", snapshot.generation()),
                entry("revision", snapshot.revision()),
                entry("position", snapshot.position()),
                entry(
                        "entries",
                        snapshot.entries().stream()
                                .map(McpHistoryCommandDomain::historyEntry)
                                .toList()),
                entry("canUndo", snapshot.canUndo()),
                entry("canRedo", snapshot.canRedo()));
    }

    private static Map<String, Object> historyEntry(final HistoryEntry value) {
        return immutableMap(
                entry("index", value.index()),
                entry("label", value.label()),
                entry("significant", value.significant()),
                entry("detailLevel", value.detailLevel().name()),
                entry("entryId", value.entryId().map(id -> id.value()).orElse(null)),
                entry("transactionId", value.transactionId().orElse(null)),
                entry(
                        "action",
                        value.action()
                                .map(McpHistoryCommandDomain::historyAction)
                                .orElse(null)),
                entry("detail", historyDetail(value.detail())));
    }

    private static Map<String, Object> historyAction(final HistoryAction value) {
        return immutableMap(
                entry("kind", value.kind().name()),
                entry("targetType", value.targetType()),
                entry("targetId", value.targetId()),
                entry("property", value.property()),
                entry("before", value.before().orElse(null)),
                entry("after", value.after().orElse(null)),
                entry("detailLevel", value.detailLevel().name()));
    }

    private static Map<String, Object> historyDetail(final dev.turboism.sdk.cubism.history.HistoryEntryDetail value) {
        return immutableMap(
                entry("summary", value.summary()),
                entry("detailLevel", value.detailLevel().name()),
                entry("origin", historyOrigin(value.origin())),
                entry(
                        "targets",
                        value.targets().stream()
                                .map(McpHistoryCommandDomain::historyTarget)
                                .toList()),
                entry(
                        "changes",
                        value.changes().stream()
                                .map(McpHistoryCommandDomain::historyChange)
                                .toList()),
                entry(
                        "group",
                        value.group().map(McpHistoryCommandDomain::historyGroup).orElse(null)),
                entry("degradationCode", value.degradationCode().orElse(null)));
    }

    private static Map<String, Object> historyOrigin(final dev.turboism.sdk.cubism.history.HistoryOrigin value) {
        return immutableMap(
                entry("kind", value.kind().name()),
                entry("producerId", value.producerId().orElse(null)),
                entry("operationId", value.operationId().orElse(null)));
    }

    private static Map<String, Object> historyTarget(final dev.turboism.sdk.cubism.history.HistoryTarget value) {
        return immutableMap(
                entry("type", value.type()),
                entry("id", value.id().orElse(null)),
                entry("displayName", value.displayName().orElse(null)));
    }

    private static Map<String, Object> historyChange(final dev.turboism.sdk.cubism.history.HistoryChange value) {
        return immutableMap(
                entry("operation", value.operation().name()),
                entry("targetIndex", value.targetIndex().orElse(null)),
                entry("property", value.property().orElse(null)),
                entry("before", value.before().orElse(null)),
                entry("after", value.after().orElse(null)),
                entry("context", historyEditContext(value.context())),
                entry(
                        "relation",
                        value.relation()
                                .map(McpHistoryCommandDomain::historyRelationChange)
                                .orElse(null)));
    }

    private static Map<String, Object> historyRelationChange(
            final dev.turboism.sdk.cubism.history.HistoryRelationChange value) {
        return immutableMap(
                entry("kind", value.kind().name()),
                entry("before", historyRelationEndpoint(value.before())),
                entry("after", historyRelationEndpoint(value.after())));
    }

    private static Map<String, Object> historyRelationEndpoint(
            final dev.turboism.sdk.cubism.history.HistoryRelationChange.Endpoint value) {
        return immutableMap(
                entry("state", value.state().name()),
                entry(
                        "target",
                        value.target()
                                .map(McpHistoryCommandDomain::historyTarget)
                                .orElse(null)));
    }

    private static Map<String, Object> historyEditContext(
            final dev.turboism.sdk.cubism.history.HistoryEditContext value) {
        return immutableMap(
                entry("kind", value.kind().name()),
                entry("formId", value.formId().orElse(null)),
                entry(
                        "coordinates",
                        value.coordinates().stream()
                                .map(McpHistoryCommandDomain::historyParameterCoordinate)
                                .toList()));
    }

    private static Map<String, Object> historyParameterCoordinate(
            final dev.turboism.sdk.cubism.history.HistoryParameterCoordinate value) {
        return immutableMap(entry("parameter", historyTarget(value.parameter())), entry("value", value.value()));
    }

    private static Map<String, Object> historyGroup(final dev.turboism.sdk.cubism.history.HistoryGroup value) {
        return immutableMap(
                entry("groupId", value.groupId().orElse(null)),
                entry(
                        "children",
                        value.children().stream()
                                .map(McpHistoryCommandDomain::historyDetail)
                                .toList()),
                entry("observedChildCount", value.observedChildCount()),
                entry("truncated", value.truncated()));
    }

    private static Map<String, Object> commandResult(final EditorCommandResult result) {
        return immutableMap(
                entry("ok", result.executed()),
                entry("status", result.status().name()),
                entry("commandId", result.commandId()),
                entry("executed", result.executed()));
    }

    private static Map<String, Object> commandResultWithPayload(
            final EditorCommandResult result, final String payloadKey, final Map<String, Object> payload) {
        return immutableMap(
                entry("ok", result.executed()),
                entry("status", result.status().name()),
                entry("commandId", result.commandId()),
                entry("executed", result.executed()),
                entry(payloadKey, payload));
    }

    private static Map<String, Object> modelStatistics(final ModelStatistics statistics) {
        return immutableMap(
                entry("parameterCount", statistics.parameterCount()),
                entry("partCount", statistics.partCount()),
                entry("drawableCount", statistics.drawableCount()),
                entry("artMeshCount", statistics.artMeshCount()),
                entry("deformerCount", statistics.deformerCount()),
                entry("vertexCount", statistics.vertexCount()),
                entry("triangleCount", statistics.triangleCount()),
                entry("textureCount", statistics.textureCount()),
                entry("maskedDrawableCount", statistics.maskedDrawableCount()),
                entry("maskGroupCount", statistics.maskGroupCount()),
                entry(
                        "offscreenRenderingCount",
                        statistics.offscreenRenderingCount().isPresent()
                                ? statistics.offscreenRenderingCount().getAsInt()
                                : null),
                entry(
                        "maxOffscreenDepth",
                        statistics.maxOffscreenDepth().isPresent()
                                ? statistics.maxOffscreenDepth().getAsInt()
                                : null));
    }

    /**
     * Extracts a required nested map argument.
     *
     * @param values input argument map
     * @param key required property key
     * @return nested argument map
     */
    public static Map<String, Object> requiredObject(final Map<String, Object> values, final String key) {
        return McpHistoryCommandSupport.requiredObject(values, key);
    }

    /**
     * Extracts a required string argument.
     *
     * @param values input argument map
     * @param key required property key
     * @return non-empty string value
     */
    public static String requiredString(final Map<String, Object> values, final String key) {
        return McpHistoryCommandSupport.requiredString(values, key);
    }

    /**
     * Extracts a required boolean argument.
     *
     * @param values input argument map
     * @param key required property key
     * @return boolean value
     */
    public static boolean requiredBoolean(final Map<String, Object> values, final String key) {
        return McpHistoryCommandSupport.requiredBoolean(values, key);
    }

    /**
     * Extracts a required integer argument.
     *
     * @param values input argument map
     * @param key required property key
     * @return integer value
     */
    public static int requiredInteger(final Map<String, Object> values, final String key) {
        return McpHistoryCommandSupport.requiredInteger(values, key);
    }

    /**
     * Extracts a required float argument.
     *
     * @param values input argument map
     * @param key required property key
     * @return float value
     */
    public static float requiredFloat(final Map<String, Object> values, final String key) {
        return McpHistoryCommandSupport.requiredFloat(values, key);
    }

    /**
     * Rejects unexpected keys outside the allowed set.
     *
     * @param values input argument map
     * @param allowed permitted property keys
     */
    public static void only(final Map<String, Object> values, final String... allowed) {
        McpHistoryCommandSupport.only(values, allowed);
    }

    /** ResourceDefinition definition for resource definition. */
    public record ResourceDefinition(String uri, String name, String description, String mimeType) {
        /**
         * Creates a new {@link ResourceDefinition} instance.
         *
         * @param uri uri
         * @param name name
         * @param description description
         * @param mimeType mime type
         */
        public ResourceDefinition {
            uri = McpHistoryCommandSupport.requireText(uri, "uri");
            name = McpHistoryCommandSupport.requireText(name, "name");
            description = McpHistoryCommandSupport.requireText(description, "description");
            mimeType = McpHistoryCommandSupport.requireText(mimeType, "mimeType");
        }
    }

    /** ToolDefinition definition for tool definition. */
    public record ToolDefinition(
            String name,
            String title,
            String description,
            Map<String, Object> inputSchema,
            Map<String, Object> annotations) {
        /**
         * Creates a new {@link ToolDefinition} instance.
         *
         * @param name name
         * @param title title
         * @param description description
         * @param inputSchema input schema
         * @param annotations annotations
         */
        public ToolDefinition {
            name = McpHistoryCommandSupport.requireText(name, "name");
            title = McpHistoryCommandSupport.requireText(title, "title");
            description = McpHistoryCommandSupport.requireText(description, "description");
            inputSchema = McpHistoryCommandSupport.immutableArguments(inputSchema);
            annotations = McpHistoryCommandSupport.immutableArguments(annotations);
        }
    }

    /** ResourceReadResult definition for resource read result. */
    public record ResourceReadResult(String uri, String mimeType, Map<String, Object> content) {
        /**
         * Creates a new {@link ResourceReadResult} instance.
         *
         * @param uri uri
         * @param mimeType mime type
         * @param content content
         */
        public ResourceReadResult {
            uri = McpHistoryCommandSupport.requireText(uri, "uri");
            mimeType = McpHistoryCommandSupport.requireText(mimeType, "mimeType");
            content = McpHistoryCommandSupport.immutableArguments(content);
        }
    }

    /** ToolCallResult definition for tool call result. */
    public record ToolCallResult(boolean isError, Map<String, Object> structuredContent) {
        /**
         * Creates a new {@link ToolCallResult} instance.
         *
         * @param isError is error
         * @param structuredContent structured content
         */
        public ToolCallResult {
            structuredContent = McpHistoryCommandSupport.immutableArguments(structuredContent);
        }

        static ToolCallResult success(final Map<String, Object> output) {
            return new ToolCallResult(false, output);
        }

        static ToolCallResult failure(final String code, final String message) {
            return new ToolCallResult(
                    true,
                    immutableMap(
                            entry("ok", false),
                            entry("error", immutableMap(entry("code", code), entry("message", message)))));
        }
    }

    /** InputException definition for input exception. */
    public static final class InputException extends RuntimeException {
        InputException(final String message) {
            super(message);
        }
    }
}
