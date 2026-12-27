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
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService.UserDataEntrySnapshot;
import dev.turboism.sdk.cubism.owuserdata.OwUserDataService.UserDataSnapshot;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent MCP tool domain for Cubism Original Workflow ({@code OWViewer}) UserData inspection
 * and lifecycle management ({@value #TOOL}).
 *
 * <p>Importing a {@code .userdata3.json} file requires a capability-scoped
 * {@link McpFileGrantDomain} grant and passes {@link dev.turboism.sdk.ui.UserFileHandle} into
 * {@link OwUserDataService}; raw filesystem paths are never accepted.</p>
 */
public final class McpOwUserDataTools {

    /** Cross-package constant or field for tool. */
    public static final String TOOL = "turboism.ow.user_data";

    private static final String ARG_ACTION = "action";
    private static final String ARG_GRANT_ID = "grantId";

    private static final String ACTION_LIST = "list";
    private static final String ACTION_IMPORT = "import";
    private static final String ACTION_UNLOAD = "unload";

    private static final List<String> ACTIONS = List.of(ACTION_LIST, ACTION_IMPORT, ACTION_UNLOAD);
    private static final Set<String> USERDATA3_EXTENSIONS = Set.of("json");

    private static final int MAX_NAME_LENGTH = 256;

    private final CubismFacade cubism;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpOwUserDataTools} instance.
     *
     * @param cubism the cubism
     * @param grants the grants
     * @param execution the execution
     */
    public McpOwUserDataTools(
            final CubismFacade cubism, final McpFileGrantDomain grants, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions = McpVersionMatrix.capability("cubism.ow.userdata");
        final List<String> coreVersions = McpVersionMatrix.operationStep("ow.userdata.core");
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpPhysicsDomain.toolDefinition(
                        TOOL,
                        "Manage Original Workflow UserData",
                        "Lists loaded .userdata3.json entries, imports a .userdata3.json file via user-authorized "
                                + "file grant, or unloads UserData from the active Cubism Original Workflow Viewer "
                                + "(OWViewer) project.",
                        inputSchema(),
                        false,
                        true),
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        "cubism.ow.userdata",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_LIST,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        coreVersions,
                                        "Lists loaded UserData entries in Original Workflow Viewer."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_IMPORT,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        coreVersions,
                                        "Imports a userdata3.json file through an authorized READ grant."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_UNLOAD,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        coreVersions,
                                        "Unloads active UserData from Original Workflow Viewer."))),
                execution,
                this::dispatch)));
    }

    private OwUserDataService service() {
        return cubism.owUserData();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredText(args, ARG_ACTION);
        try {
            final UserDataSnapshot snapshot =
                    switch (action) {
                        case ACTION_LIST -> execution.ui(() -> service().listUserData());
                        case ACTION_IMPORT -> {
                            final String grantId = requiredText(args, ARG_GRANT_ID);
                            final String session = McpRequestRegistry.currentSessionId();
                            try (McpFileGrantDomain.Lease lease = grants.consumeAllowedExtensions(
                                    session, grantId, UserFileMode.READ, USERDATA3_EXTENSIONS)) {
                                yield execution.ui(() -> service().importUserData(lease.handle()));
                            }
                        }
                        case ACTION_UNLOAD -> execution.ui(() -> service().unloadUserData());
                        default -> throw new IllegalArgumentException("action must be one of " + ACTIONS);
                    };
            return envelope(snapshotPayload(action, snapshot));
        } catch (RuntimeException failure) {
            return McpPhysicsDomain.error(failure);
        }
    }

    private static Map<String, Object> snapshotPayload(final String action, final UserDataSnapshot snapshot) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("loaded", snapshot.loaded());
        out.put("filePath", snapshot.filePath());
        out.put("count", snapshot.entries().size());
        out.put(
                "entries",
                snapshot.entries().stream().map(McpOwUserDataTools::entryMap).toList());
        return out;
    }

    private static Map<String, Object> entryMap(final UserDataEntrySnapshot entry) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("targetType", entry.targetType());
        out.put("targetId", entry.targetId());
        out.put("value", entry.value());
        return out;
    }

    private static String requiredText(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            throw new IllegalArgumentException(key + " is required");
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(key + " is required");
        }
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + MAX_NAME_LENGTH);
        }
        return trimmed;
    }

    private static Map<String, Object> inputSchema() {
        return object(
                properties(entry(ARG_ACTION, enumSchema(ACTIONS)), entry(ARG_GRANT_ID, text(MAX_NAME_LENGTH))),
                List.of(ARG_ACTION));
    }
}
