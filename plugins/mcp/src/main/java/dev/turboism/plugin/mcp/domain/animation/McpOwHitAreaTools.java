package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.optionalTrimmedText;
import static dev.turboism.plugin.mcp.support.McpToolArgParsers.requiredTrimmedText;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService.HitAreaSnapshot;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Independent MCP tool domain for Cubism Original Workflow ({@code OWViewer}) HitArea inspection
 * and authoring ({@value #TOOL}).
 */
public final class McpOwHitAreaTools {

    /** Cross-package constant or field for tool. */
    public static final String TOOL = "turboism.ow.hit_areas";

    private static final String ARG_ACTION = "action";
    private static final String ARG_ID_OR_NAME = "idOrName";
    private static final String ARG_DRAWABLE_ID = "drawableId";
    private static final String ARG_NAME = "name";
    private static final String ARG_NEW_NAME = "newName";
    private static final String ARG_NEW_DRAWABLE_ID = "newDrawableId";

    private static final String ACTION_LIST = "list";
    private static final String ACTION_GET = "get";
    private static final String ACTION_LIST_DRAWABLES = "list_drawables";
    private static final String ACTION_CREATE = "create";
    private static final String ACTION_RENAME = "rename";
    private static final String ACTION_BIND_DRAWABLE = "bind_drawable";
    private static final String ACTION_DELETE = "delete";

    private static final List<String> ACTIONS = List.of(
            ACTION_LIST,
            ACTION_GET,
            ACTION_LIST_DRAWABLES,
            ACTION_CREATE,
            ACTION_RENAME,
            ACTION_BIND_DRAWABLE,
            ACTION_DELETE);

    private static final int MAX_NAME_LENGTH = 256;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpOwHitAreaTools} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpOwHitAreaTools(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions = McpVersionMatrix.capability("cubism.ow.hitarea");
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpPhysicsDomain.toolDefinition(
                        TOOL,
                        "Manage Original Workflow HitAreas",
                        "Lists, inspects, creates, renames, rebinds, and deletes native Cubism Original Workflow "
                                + "(OWViewer) HitArea entries bound to model Drawable IDs.",
                        inputSchema(),
                        false,
                        true),
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                McpVersionSupport.exact(
                        "cubism.ow.hitarea",
                        versions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_LIST,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Lists HitArea entries in Original Workflow Viewer."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_GET,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads one HitArea entry in Original Workflow Viewer."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_LIST_DRAWABLES,
                                        McpOperationEffect.READ,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Lists bindable Drawable IDs for Original Workflow HitAreas."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_CREATE,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Creates a HitArea entry in Original Workflow Viewer."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_RENAME,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Renames a HitArea entry in Original Workflow Viewer."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_BIND_DRAWABLE,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Rebinds a HitArea entry to a Drawable ID."),
                                McpVersionSupport.OperationSupport.available(
                                        ACTION_DELETE,
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Deletes a HitArea entry in Original Workflow Viewer."))),
                execution,
                this::dispatch)));
    }

    private OwHitAreaService service() {
        return cubism.owHitAreas();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredTrimmedText(args, ARG_ACTION, MAX_NAME_LENGTH);
        try {
            return switch (action) {
                case ACTION_LIST -> {
                    final List<HitAreaSnapshot> items =
                            execution.ui(() -> service().listHitAreas());
                    yield envelope(listPayload(action, items));
                }
                case ACTION_GET -> {
                    final String idOrName = requiredTrimmedText(args, ARG_ID_OR_NAME, MAX_NAME_LENGTH);
                    final HitAreaSnapshot item = execution.ui(() -> service().hitArea(idOrName));
                    yield envelope(singlePayload(action, item));
                }
                case ACTION_LIST_DRAWABLES -> {
                    final List<String> drawables = execution.ui(() -> service().listAvailableDrawables());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("count", drawables.size());
                    out.put("drawables", drawables);
                    yield envelope(out);
                }
                case ACTION_CREATE -> {
                    final String drawableId = requiredTrimmedText(args, ARG_DRAWABLE_ID, MAX_NAME_LENGTH);
                    final String name = optionalTrimmedText(args, ARG_NAME, MAX_NAME_LENGTH);
                    final HitAreaSnapshot created = execution.ui(() -> service().createHitArea(drawableId, name));
                    yield envelope(singlePayload(action, created));
                }
                case ACTION_RENAME -> {
                    final String idOrName = requiredTrimmedText(args, ARG_ID_OR_NAME, MAX_NAME_LENGTH);
                    final String newName = requiredTrimmedText(args, ARG_NEW_NAME, MAX_NAME_LENGTH);
                    final HitAreaSnapshot renamed = execution.ui(() -> service().renameHitArea(idOrName, newName));
                    yield envelope(singlePayload(action, renamed));
                }
                case ACTION_BIND_DRAWABLE -> {
                    final String idOrName = requiredTrimmedText(args, ARG_ID_OR_NAME, MAX_NAME_LENGTH);
                    final String newDrawableId = requiredTrimmedText(args, ARG_NEW_DRAWABLE_ID, MAX_NAME_LENGTH);
                    final HitAreaSnapshot rebound =
                            execution.ui(() -> service().bindHitAreaDrawable(idOrName, newDrawableId));
                    yield envelope(singlePayload(action, rebound));
                }
                case ACTION_DELETE -> {
                    final String idOrName = requiredTrimmedText(args, ARG_ID_OR_NAME, MAX_NAME_LENGTH);
                    final List<HitAreaSnapshot> remaining =
                            execution.ui(() -> service().deleteHitArea(idOrName));
                    yield envelope(listPayload(action, remaining));
                }
                default -> throw new IllegalArgumentException("action must be one of " + ACTIONS);
            };
        } catch (RuntimeException failure) {
            return McpPhysicsDomain.error(failure);
        }
    }

    private static Map<String, Object> listPayload(final String action, final List<HitAreaSnapshot> items) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("count", items.size());
        out.put("hitAreas", items.stream().map(McpOwHitAreaTools::hitAreaMap).toList());
        return out;
    }

    private static Map<String, Object> singlePayload(final String action, final HitAreaSnapshot item) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("hitArea", hitAreaMap(item));
        return out;
    }

    private static Map<String, Object> hitAreaMap(final HitAreaSnapshot item) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", item.id());
        out.put("name", item.name());
        out.put("drawableId", item.drawableId());
        return out;
    }

    private static Map<String, Object> inputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(ACTIONS)),
                        entry(ARG_ID_OR_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_DRAWABLE_ID, text(MAX_NAME_LENGTH)),
                        entry(ARG_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_NEW_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_NEW_DRAWABLE_ID, text(MAX_NAME_LENGTH))),
                List.of(ARG_ACTION));
    }
}
