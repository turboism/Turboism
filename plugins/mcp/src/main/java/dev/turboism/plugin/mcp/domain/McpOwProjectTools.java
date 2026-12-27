package dev.turboism.plugin.mcp.domain;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owproject.OwProjectService;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectCapabilities;
import dev.turboism.sdk.cubism.owproject.OwProjectService.ProjectStateSnapshot;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent MCP tool domain for decoupled Cubism Original Workflow ({@code OWViewer}) project
 * state inspection and headless persistence ({@value #TOOL}).
 *
 * <p>Uses {@link McpFileGrantDomain} write leases for {@code save_project_as}; raw filesystem paths
 * are never accepted.</p>
 */
public final class McpOwProjectTools {

    /** Cross-package constant or field for tool. */
    public static final String TOOL = "turboism.ow.project";

    private static final String ARG_ACTION = "action";
    private static final String ARG_GRANT_ID = "grantId";
    private static final String ARG_DIRTY = "dirty";

    private static final String ACTION_CAPABILITIES = "capabilities";
    private static final String ACTION_READ_STATE = "read_state";
    private static final String ACTION_SAVE_PROJECT = "save_project";
    private static final String ACTION_SAVE_PROJECT_AS = "save_project_as";
    private static final String ACTION_SET_DIRTY = "set_dirty";

    private static final List<String> ACTIONS = List.of(
            ACTION_CAPABILITIES, ACTION_READ_STATE, ACTION_SAVE_PROJECT, ACTION_SAVE_PROJECT_AS, ACTION_SET_DIRTY);

    private static final Set<String> MODEL3_EXTENSIONS = Set.of("model3.json", "json");

    private final CubismFacade cubism;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpOwProjectTools} instance.
     *
     * @param cubism the cubism facade
     * @param grants the file grant domain
     * @param execution the execution bridge
     */
    public McpOwProjectTools(
            final CubismFacade cubism, final McpFileGrantDomain grants, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Builds the tool catalog for Original Workflow project inspection and persistence.
     *
     * @return the tool catalog
     */
    public McpToolCatalog tools() {
        final List<String> versions = McpVersionMatrix.capability("cubism.ow.preview-diagnostics");
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpPhysicsDomain.toolDefinition(
                        TOOL,
                        "Inspect and headlessly save Original Workflow project state",
                        "Queries OWData_Project state (projectLoaded, projectPath, model3JsonName, dirty), "
                                + "updates dirty state, and performs headless save_project or grant-backed "
                                + "save_project_as without displaying Swing dialogs.",
                        inputSchema(),
                        false,
                        true),
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        "cubism.ow.preview-diagnostics",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_CAPABILITIES,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Queries Original Workflow project capability flags."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_READ_STATE,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads active Original Workflow project state."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SAVE_PROJECT,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Headlessly saves the active Original Workflow project."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SAVE_PROJECT_AS,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Headlessly saves the Original Workflow project through an authorized WRITE grant."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_SET_DIRTY,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Updates the Original Workflow project dirty flag."))),
                execution,
                this::dispatch)));
    }

    private OwProjectService service() {
        return cubism.owProject();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredText(args, ARG_ACTION);
        try {
            return switch (action) {
                case ACTION_CAPABILITIES -> {
                    final ProjectCapabilities caps =
                            execution.ui(() -> service().capabilities());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("projectStateSupported", caps.projectStateSupported());
                    out.put("saveProjectSupported", caps.saveProjectSupported());
                    out.put("saveProjectAsSupported", caps.saveProjectAsSupported());
                    out.put("dirtyControlSupported", caps.dirtyControlSupported());
                    out.put("unavailableReason", caps.unavailableReason());
                    yield envelope(out);
                }
                case ACTION_READ_STATE ->
                    envelope(statePayload(action, execution.ui(() -> service().readState())));
                case ACTION_SAVE_PROJECT ->
                    envelope(statePayload(action, execution.ui(() -> service().saveProject())));
                case ACTION_SAVE_PROJECT_AS -> envelope(statePayload(action, saveProjectAs(args)));
                case ACTION_SET_DIRTY -> {
                    final boolean dirty = requiredBoolean(args, ARG_DIRTY);
                    yield envelope(
                            statePayload(action, execution.ui(() -> service().setDirty(dirty))));
                }
                default -> throw new IllegalArgumentException("action must be one of " + ACTIONS);
            };
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private ProjectStateSnapshot saveProjectAs(final Map<String, Object> args) {
        final String grantId = requiredText(args, ARG_GRANT_ID);
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease =
                grants.consumeAllowedExtensions(session, grantId, UserFileMode.WRITE, MODEL3_EXTENSIONS)) {
            return execution.ui(() -> service().saveProjectAs(lease.handle()));
        }
    }

    private static Map<String, Object> statePayload(final String action, final ProjectStateSnapshot state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("projectLoaded", state.projectLoaded());
        out.put("projectPath", state.projectPath());
        out.put("model3JsonName", state.model3JsonName());
        out.put("dirty", state.dirty());
        return out;
    }

    private static boolean requiredBoolean(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    private static String requiredText(final Map<String, Object> args, final String key) {
        final Object raw = args == null ? null : args.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException(key + " must be a non-empty string");
        }
        return text.trim();
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        return envelope(out);
    }

    private static Map<String, Object> inputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(ACTIONS)),
                        entry(ARG_GRANT_ID, shortId()),
                        entry(ARG_DIRTY, booleanSchema())),
                List.of(ARG_ACTION));
    }
}
