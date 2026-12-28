package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalBoolean;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalFloat;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalNonNegativeInt;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalNullableBoolean;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalTrimmedText;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.requiredTrimmedText;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.BlendMode;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionParameterSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionParameterUpdate;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ExpressionUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseGroupSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PosePartRowSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseRowUpdate;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseSnapshot;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.PoseUpdateRequest;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService.ViewerWindowState;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent MCP tool domain for Cubism Original Workflow ({@code OWViewer}) lifecycle,
 * native expression authoring, native pose authoring, and live preview control.
 *
 * <p>All disk reads and writes (projects, expressions, poses) require capability-scoped
 * {@link McpFileGrantDomain} grants and pass {@link dev.turboism.sdk.ui.UserFileHandle}
 * directly into {@link NativeExpressionPoseService}; raw filesystem paths are never accepted.</p>
 */
public final class McpExpressionPoseTools {

    /** Constant or field for window. */
    public static final String WINDOW = "turboism.expression_pose.window";
    /** Constant or field for expressions. */
    public static final String EXPRESSIONS = "turboism.expression_pose.expressions";
    /** Constant or field for pose. */
    public static final String POSE = "turboism.expression_pose.pose";

    private static final String ARG_ACTION = "action";
    private static final String ARG_NAME = "name";
    private static final String ARG_FILE_NAME = "fileName";
    private static final String ARG_GRANT_ID = "grantId";
    private static final String ARG_FADE_IN_MS = "fadeInMs";
    private static final String ARG_CLEAR_FADE_IN_MS = "clearFadeInMs";
    private static final String ARG_FADE_OUT_MS = "fadeOutMs";
    private static final String ARG_CLEAR_FADE_OUT_MS = "clearFadeOutMs";
    private static final String ARG_PARAMETERS = "parameters";
    private static final String ARG_PARAMETER_ID = "parameterId";
    private static final String ARG_ENABLED = "enabled";
    private static final String ARG_BLEND_MODE = "blendMode";
    private static final String ARG_VALUE = "value";
    private static final String ARG_ROWS = "rows";
    private static final String ARG_PART_ID = "partId";
    private static final String ARG_GROUP_INDEX = "groupIndex";
    private static final String ARG_LINK_PART_ID = "linkPartId";

    private static final String ACTION_READ_STATE = "read_state";
    private static final String ACTION_OPEN = "open";
    private static final String ACTION_CLOSE = "close";
    private static final String ACTION_OPEN_PROJECT = "open_project";
    private static final String ACTION_SAVE_PROJECT = "save_project";
    private static final String ACTION_SAVE_PROJECT_AS = "save_project_as";
    private static final String ACTION_PREVIEW_EXPRESSION = "preview_expression";
    private static final String ACTION_SYNC_POSE_PREVIEW = "sync_pose_preview";

    private static final String ACTION_LIST = "list";
    private static final String ACTION_GET = "get";
    private static final String ACTION_CREATE = "create";
    private static final String ACTION_IMPORT = "import";
    private static final String ACTION_UPDATE = "update";
    private static final String ACTION_SAVE = "save";
    private static final String ACTION_SAVE_TO = "save_to";
    private static final String ACTION_DELETE = "delete";

    private static final List<String> WINDOW_ACTIONS = List.of(
            ACTION_READ_STATE,
            ACTION_OPEN,
            ACTION_CLOSE,
            ACTION_OPEN_PROJECT,
            ACTION_SAVE_PROJECT,
            ACTION_SAVE_PROJECT_AS,
            ACTION_PREVIEW_EXPRESSION,
            ACTION_SYNC_POSE_PREVIEW);
    private static final List<String> EXPRESSION_ACTIONS = List.of(
            ACTION_LIST,
            ACTION_GET,
            ACTION_CREATE,
            ACTION_IMPORT,
            ACTION_UPDATE,
            ACTION_SAVE,
            ACTION_SAVE_TO,
            ACTION_DELETE);
    private static final List<String> POSE_ACTIONS = List.of(
            ACTION_GET, ACTION_CREATE, ACTION_IMPORT, ACTION_UPDATE, ACTION_SAVE, ACTION_SAVE_TO, ACTION_DELETE);
    private static final List<String> BLEND_MODES = List.of("Add", "Multiply", "Overwrite");

    private static final Set<String> MODEL3_EXTENSIONS = Set.of("json");
    private static final Set<String> EXP3_EXTENSIONS = Set.of("json");
    private static final Set<String> POSE3_EXTENSIONS = Set.of("json");

    private static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_FADE_MS = 600_000;
    private static final int MAX_PARAMETERS = 4096;
    private static final int MAX_POSE_ROWS = 4096;
    private static final int MAX_GROUP_INDEX = 10_000;

    private final CubismFacade cubism;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpExpressionPoseTools} instance.
     *
     * @param cubism the cubism
     * @param grants the grants
     * @param execution the execution
     */
    public McpExpressionPoseTools(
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
        final String capabilityId = "cubism.ow.expression-pose";
        final List<String> allVersions = McpVersionMatrix.capability(capabilityId);
        final List<String> previewControllerV2 =
                McpVersionMatrix.operationStep("ow.expression_pose.preview_controller_v2");
        final List<McpVersionSupport.OperationSupport> windowOps = new ArrayList<>();
        for (String action : WINDOW_ACTIONS) {
            windowOps.add(McpVersionSupport.OperationSupport.available(
                    action,
                    McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                    false,
                    McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                    allVersions,
                    "Original Workflow expression/pose viewer action " + action));
        }
        windowOps.add(McpVersionSupport.OperationSupport.available(
                "preview_controller_v2",
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                false,
                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                previewControllerV2,
                "Direct OW preview controller expression setter available from Cubism 5.2.03"));
        final List<McpVersionSupport.OperationSupport> expressionOps = EXPRESSION_ACTIONS.stream()
                .map(action -> McpVersionSupport.OperationSupport.available(
                        action,
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        false,
                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                        allVersions,
                        "Original Workflow native expression action " + action))
                .toList();
        final List<McpVersionSupport.OperationSupport> poseOps = POSE_ACTIONS.stream()
                .map(action -> McpVersionSupport.OperationSupport.available(
                        action,
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        false,
                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                        allVersions,
                        "Original Workflow native pose action " + action))
                .toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        definition(
                                WINDOW,
                                "Control the Original Workflow Expression & Pose viewer window",
                                "Reads, opens, and closes Cubism Original Workflow Viewer (OWViewer), opens or "
                                        + "saves .model3.json projects through user-authorized file grants, and "
                                        + "triggers live expression/pose preview synchronization.",
                                windowInputSchema(),
                                false),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(capabilityId, allVersions, windowOps),
                        execution,
                        this::window),
                McpRegisteredTool.typed(
                        definition(
                                EXPRESSIONS,
                                "Manage native Original Workflow expressions",
                                "Lists, reads, creates, imports, updates, saves, saves-to (via grant), and deletes "
                                        + "native .exp3.json expressions in the active Cubism Original Workflow "
                                        + "project.",
                                expressionsInputSchema(),
                                true),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(capabilityId, allVersions, expressionOps),
                        execution,
                        this::expressions),
                McpRegisteredTool.typed(
                        definition(
                                POSE,
                                "Manage native Original Workflow pose configuration",
                                "Reads, creates, imports, updates, saves, saves-to (via grant), and deletes the "
                                        + "native .pose3.json configuration in the active Cubism Original Workflow "
                                        + "project.",
                                poseInputSchema(),
                                true),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(capabilityId, allVersions, poseOps),
                        execution,
                        this::pose)));
    }

    private NativeExpressionPoseService service() {
        return cubism.expressionPose();
    }

    private Map<String, Object> window(final Map<String, Object> args) {
        final String action = requiredTrimmedText(args, ARG_ACTION, MAX_NAME_LENGTH);
        try {
            final ViewerWindowState state =
                    switch (action) {
                        case ACTION_READ_STATE -> execution.ui(() -> service().windowState());
                        case ACTION_OPEN -> execution.ui(() -> service().openWindow());
                        case ACTION_CLOSE -> execution.ui(() -> service().closeWindow());
                        case ACTION_OPEN_PROJECT -> openProject(args);
                        case ACTION_SAVE_PROJECT -> execution.ui(() -> service().saveProject());
                        case ACTION_SAVE_PROJECT_AS -> saveProjectAs(args);
                        case ACTION_PREVIEW_EXPRESSION -> {
                            final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                            yield execution.ui(() -> service().previewExpression(name));
                        }
                        case ACTION_SYNC_POSE_PREVIEW ->
                            execution.ui(() -> service().syncPosePreview());
                        default -> throw new IllegalArgumentException("action must be one of " + WINDOW_ACTIONS);
                    };
            return envelope(windowPayload(action, state));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private ViewerWindowState openProject(final Map<String, Object> args) {
        final String grantId = requiredTrimmedText(args, ARG_GRANT_ID, MAX_NAME_LENGTH);
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease =
                grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, MODEL3_EXTENSIONS)) {
            return execution.ui(() -> service().openProject(lease.handle()));
        }
    }

    private ViewerWindowState saveProjectAs(final Map<String, Object> args) {
        final String grantId = requiredTrimmedText(args, ARG_GRANT_ID, MAX_NAME_LENGTH);
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease =
                grants.consumeAllowedExtensions(session, grantId, UserFileMode.WRITE, MODEL3_EXTENSIONS)) {
            return execution.ui(() -> service().saveProjectAs(lease.handle()));
        }
    }

    private Map<String, Object> expressions(final Map<String, Object> args) {
        final String action = requiredTrimmedText(args, ARG_ACTION, MAX_NAME_LENGTH);
        try {
            return switch (action) {
                case ACTION_LIST -> {
                    final List<ExpressionSnapshot> list =
                            execution.ui(() -> service().listExpressions());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("count", list.size());
                    out.put(
                            "expressions",
                            list.stream()
                                    .map(McpExpressionPoseTools::expressionMap)
                                    .toList());
                    yield envelope(out);
                }
                case ACTION_GET -> {
                    final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                    final ExpressionSnapshot snapshot =
                            execution.ui(() -> service().expression(name));
                    yield envelope(expressionPayload(action, snapshot));
                }
                case ACTION_CREATE -> {
                    final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                    final String fileName = optionalTrimmedText(args, ARG_FILE_NAME, MAX_NAME_LENGTH);
                    final ExpressionSnapshot snapshot =
                            execution.ui(() -> service().createExpression(name, fileName));
                    yield envelope(expressionPayload(action, snapshot));
                }
                case ACTION_IMPORT -> {
                    final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                    final String grantId = requiredTrimmedText(args, ARG_GRANT_ID, MAX_NAME_LENGTH);
                    final String session = McpRequestRegistry.currentSessionId();
                    try (McpFileGrantDomain.Lease lease =
                            grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, EXP3_EXTENSIONS)) {
                        final ExpressionSnapshot snapshot =
                                execution.ui(() -> service().importExpression(name, lease.handle()));
                        yield envelope(expressionPayload(action, snapshot));
                    }
                }
                case ACTION_UPDATE -> {
                    final ExpressionUpdateRequest request = parseExpressionUpdate(args);
                    final ExpressionSnapshot snapshot =
                            execution.ui(() -> service().updateExpression(request));
                    yield envelope(expressionPayload(action, snapshot));
                }
                case ACTION_SAVE -> {
                    final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                    final ExpressionSnapshot snapshot =
                            execution.ui(() -> service().saveExpression(name));
                    yield envelope(expressionPayload(action, snapshot));
                }
                case ACTION_SAVE_TO -> {
                    final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                    final String grantId = requiredTrimmedText(args, ARG_GRANT_ID, MAX_NAME_LENGTH);
                    final String session = McpRequestRegistry.currentSessionId();
                    try (McpFileGrantDomain.Lease lease =
                            grants.consumeAllowedExtensions(session, grantId, UserFileMode.WRITE, EXP3_EXTENSIONS)) {
                        final ExpressionSnapshot snapshot =
                                execution.ui(() -> service().saveExpressionTo(name, lease.handle()));
                        yield envelope(expressionPayload(action, snapshot));
                    }
                }
                case ACTION_DELETE -> {
                    final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                    final ViewerWindowState state = execution.ui(() -> service().deleteExpression(name));
                    yield envelope(windowPayload(action, state));
                }
                default -> throw new IllegalArgumentException("action must be one of " + EXPRESSION_ACTIONS);
            };
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> pose(final Map<String, Object> args) {
        final String action = requiredTrimmedText(args, ARG_ACTION, MAX_NAME_LENGTH);
        try {
            return switch (action) {
                case ACTION_GET -> {
                    final PoseSnapshot snapshot = execution.ui(() -> service().pose());
                    yield envelope(posePayload(action, snapshot));
                }
                case ACTION_CREATE -> {
                    final String fileName = optionalTrimmedText(args, ARG_FILE_NAME, MAX_NAME_LENGTH);
                    final PoseSnapshot snapshot = execution.ui(() -> service().createPose(fileName));
                    yield envelope(posePayload(action, snapshot));
                }
                case ACTION_IMPORT -> {
                    final String grantId = requiredTrimmedText(args, ARG_GRANT_ID, MAX_NAME_LENGTH);
                    final String session = McpRequestRegistry.currentSessionId();
                    try (McpFileGrantDomain.Lease lease =
                            grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, POSE3_EXTENSIONS)) {
                        final PoseSnapshot snapshot =
                                execution.ui(() -> service().importPose(lease.handle()));
                        yield envelope(posePayload(action, snapshot));
                    }
                }
                case ACTION_UPDATE -> {
                    final PoseUpdateRequest request = parsePoseUpdate(args);
                    final PoseSnapshot snapshot = execution.ui(() -> service().updatePose(request));
                    yield envelope(posePayload(action, snapshot));
                }
                case ACTION_SAVE -> {
                    final PoseSnapshot snapshot = execution.ui(() -> service().savePose());
                    yield envelope(posePayload(action, snapshot));
                }
                case ACTION_SAVE_TO -> {
                    final String grantId = requiredTrimmedText(args, ARG_GRANT_ID, MAX_NAME_LENGTH);
                    final String session = McpRequestRegistry.currentSessionId();
                    try (McpFileGrantDomain.Lease lease =
                            grants.consumeAllowedExtensions(session, grantId, UserFileMode.WRITE, POSE3_EXTENSIONS)) {
                        final PoseSnapshot snapshot =
                                execution.ui(() -> service().savePoseTo(lease.handle()));
                        yield envelope(posePayload(action, snapshot));
                    }
                }
                case ACTION_DELETE -> {
                    final ViewerWindowState state = execution.ui(() -> service().deletePose());
                    yield envelope(windowPayload(action, state));
                }
                default -> throw new IllegalArgumentException("action must be one of " + POSE_ACTIONS);
            };
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static ExpressionUpdateRequest parseExpressionUpdate(final Map<String, Object> args) {
        final String name = requiredTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
        final Integer fadeInMs = optionalNonNegativeInt(args, ARG_FADE_IN_MS, MAX_FADE_MS);
        final boolean clearFadeInMs = optionalBoolean(args, ARG_CLEAR_FADE_IN_MS, false);
        final Integer fadeOutMs = optionalNonNegativeInt(args, ARG_FADE_OUT_MS, MAX_FADE_MS);
        final boolean clearFadeOutMs = optionalBoolean(args, ARG_CLEAR_FADE_OUT_MS, false);
        final List<ExpressionParameterUpdate> updates = new ArrayList<>();
        final Object rawParams = args.get(ARG_PARAMETERS);
        if (rawParams != null) {
            if (!(rawParams instanceof List<?> list)) {
                throw new IllegalArgumentException("parameters must be an array");
            }
            if (list.size() > MAX_PARAMETERS) {
                throw new IllegalArgumentException("parameters exceeds maximum size " + MAX_PARAMETERS);
            }
            for (final Object item : list) {
                if (!(item instanceof Map<?, ?> map)) {
                    throw new IllegalArgumentException("each parameter update must be an object");
                }
                // Validated expression parameter JSON object always has String keys.
                @SuppressWarnings("unchecked")
                final Map<String, Object> entry = (Map<String, Object>) map;
                final String parameterId = requiredTrimmedText(entry, ARG_PARAMETER_ID, MAX_NAME_LENGTH);
                final Boolean enabled = optionalNullableBoolean(entry, ARG_ENABLED);
                final String rawBlend = optionalTrimmedText(entry, ARG_BLEND_MODE, 64);
                final BlendMode blendMode = rawBlend == null ? null : BlendMode.fromExp3Name(rawBlend);
                final Float value = optionalFloat(entry, ARG_VALUE);
                updates.add(new ExpressionParameterUpdate(parameterId, enabled, blendMode, value));
            }
        }
        return new ExpressionUpdateRequest(name, fadeInMs, clearFadeInMs, fadeOutMs, clearFadeOutMs, updates);
    }

    private static PoseUpdateRequest parsePoseUpdate(final Map<String, Object> args) {
        final Boolean enabled = optionalNullableBoolean(args, ARG_ENABLED);
        final Integer fadeInMs = optionalNonNegativeInt(args, ARG_FADE_IN_MS, MAX_FADE_MS);
        final List<PoseRowUpdate> updates = new ArrayList<>();
        final Object rawRows = args.get(ARG_ROWS);
        if (rawRows != null) {
            if (!(rawRows instanceof List<?> list)) {
                throw new IllegalArgumentException("rows must be an array");
            }
            if (list.size() > MAX_POSE_ROWS) {
                throw new IllegalArgumentException("rows exceeds maximum size " + MAX_POSE_ROWS);
            }
            for (final Object item : list) {
                if (!(item instanceof Map<?, ?> map)) {
                    throw new IllegalArgumentException("each pose row update must be an object");
                }
                // Validated pose row JSON object always has String keys.
                @SuppressWarnings("unchecked")
                final Map<String, Object> entry = (Map<String, Object>) map;
                final String partId = requiredTrimmedText(entry, ARG_PART_ID, MAX_NAME_LENGTH);
                final Integer groupIndex = optionalNonNegativeInt(entry, ARG_GROUP_INDEX, MAX_GROUP_INDEX);
                final String linkPartId = optionalTrimmedText(entry, ARG_LINK_PART_ID, MAX_NAME_LENGTH);
                updates.add(new PoseRowUpdate(partId, groupIndex, linkPartId));
            }
        }
        return new PoseUpdateRequest(enabled, fadeInMs, updates);
    }

    private static Map<String, Object> windowPayload(final String action, final ViewerWindowState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("window", windowStateMap(state));
        return out;
    }

    private static Map<String, Object> expressionPayload(final String action, final ExpressionSnapshot snapshot) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("expression", expressionMap(snapshot));
        return out;
    }

    private static Map<String, Object> posePayload(final String action, final PoseSnapshot snapshot) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("pose", poseMap(snapshot));
        return out;
    }

    static Map<String, Object> windowStateMap(final ViewerWindowState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", state.available());
        out.put("open", state.open());
        out.put("active", state.active());
        out.put("projectLoaded", state.projectLoaded());
        out.put("projectPath", state.projectPath());
        out.put("model3JsonName", state.model3JsonName());
        out.put("dirty", state.dirty());
        out.put("activeExpressionName", state.activeExpressionName());
        out.put("expressionCount", state.expressionCount());
        out.put("poseLoaded", state.poseLoaded());
        return out;
    }

    static Map<String, Object> expressionMap(final ExpressionSnapshot snapshot) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", snapshot.name());
        out.put("filePath", snapshot.filePath());
        out.put("fadeInMs", snapshot.fadeInMs());
        out.put("fadeOutMs", snapshot.fadeOutMs());
        out.put("dirty", snapshot.dirty());
        out.put(
                "parameters",
                snapshot.parameters().stream()
                        .map(McpExpressionPoseTools::parameterMap)
                        .toList());
        return out;
    }

    private static Map<String, Object> parameterMap(final ExpressionParameterSnapshot param) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("parameterId", param.parameterId());
        out.put("enabled", param.enabled());
        out.put("blendMode", param.blendMode().exp3Name());
        out.put("value", param.value());
        return out;
    }

    static Map<String, Object> poseMap(final PoseSnapshot snapshot) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("available", snapshot.available());
        out.put("enabled", snapshot.enabled());
        out.put("filePath", snapshot.filePath());
        out.put("fadeInMs", snapshot.fadeInMs());
        out.put("dirty", snapshot.dirty());
        out.put(
                "rows",
                snapshot.rows().stream().map(McpExpressionPoseTools::poseRowMap).toList());
        out.put(
                "groups",
                snapshot.groups().stream()
                        .map(McpExpressionPoseTools::poseGroupMap)
                        .toList());
        return out;
    }

    private static Map<String, Object> poseRowMap(final PosePartRowSnapshot row) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("partId", row.partId());
        out.put("groupIndex", row.groupIndex());
        out.put("linkPartId", row.linkPartId());
        return out;
    }

    private static Map<String, Object> poseGroupMap(final PoseGroupSnapshot group) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("groupIndex", group.groupIndex());
        out.put(
                "parts",
                group.parts().stream().map(McpExpressionPoseTools::poseRowMap).toList());
        return out;
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        return McpPhysicsDomain.error(failure);
    }

    private static Map<String, Object> definition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final boolean idempotent) {
        return McpPhysicsDomain.toolDefinition(name, title, description, inputSchema, false, idempotent);
    }

    private static Map<String, Object> windowInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(WINDOW_ACTIONS)),
                        entry(ARG_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_GRANT_ID, text(MAX_NAME_LENGTH))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> expressionsInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(EXPRESSION_ACTIONS)),
                        entry(ARG_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_FILE_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_GRANT_ID, text(MAX_NAME_LENGTH)),
                        entry(ARG_FADE_IN_MS, integer(0, MAX_FADE_MS)),
                        entry(ARG_CLEAR_FADE_IN_MS, booleanSchema()),
                        entry(ARG_FADE_OUT_MS, integer(0, MAX_FADE_MS)),
                        entry(ARG_CLEAR_FADE_OUT_MS, booleanSchema()),
                        entry(ARG_PARAMETERS, boundedArray(expressionParameterSchema(), MAX_PARAMETERS))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> expressionParameterSchema() {
        return object(
                properties(
                        entry(ARG_PARAMETER_ID, text(MAX_NAME_LENGTH)),
                        entry(ARG_ENABLED, booleanSchema()),
                        entry(ARG_BLEND_MODE, enumSchema(BLEND_MODES)),
                        entry(ARG_VALUE, numberSchema())),
                List.of(ARG_PARAMETER_ID));
    }

    private static Map<String, Object> poseInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(POSE_ACTIONS)),
                        entry(ARG_FILE_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_GRANT_ID, text(MAX_NAME_LENGTH)),
                        entry(ARG_ENABLED, booleanSchema()),
                        entry(ARG_FADE_IN_MS, integer(0, MAX_FADE_MS)),
                        entry(ARG_ROWS, boundedArray(poseRowSchema(), MAX_POSE_ROWS))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> poseRowSchema() {
        return object(
                properties(
                        entry(ARG_PART_ID, text(MAX_NAME_LENGTH)),
                        entry(ARG_GROUP_INDEX, integer(0, MAX_GROUP_INDEX)),
                        entry(ARG_LINK_PART_ID, text(MAX_NAME_LENGTH))),
                List.of(ARG_PART_ID));
    }
}
