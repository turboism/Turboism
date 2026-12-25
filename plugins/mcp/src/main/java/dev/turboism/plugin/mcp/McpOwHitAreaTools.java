package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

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
final class McpOwHitAreaTools {

    static final String TOOL = "turboism.ow.hit_areas";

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

    McpOwHitAreaTools(final CubismFacade cubism, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    McpToolCatalog tools() {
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
                execution,
                this::dispatch)));
    }

    private OwHitAreaService service() {
        return cubism.owHitAreas();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredText(args, ARG_ACTION);
        try {
            return switch (action) {
                case ACTION_LIST -> {
                    final List<HitAreaSnapshot> items =
                            execution.ui(() -> service().listHitAreas());
                    yield envelope(listPayload(action, items));
                }
                case ACTION_GET -> {
                    final String idOrName = requiredText(args, ARG_ID_OR_NAME);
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
                    final String drawableId = requiredText(args, ARG_DRAWABLE_ID);
                    final String name = optionalText(args, ARG_NAME);
                    final HitAreaSnapshot created = execution.ui(() -> service().createHitArea(drawableId, name));
                    yield envelope(singlePayload(action, created));
                }
                case ACTION_RENAME -> {
                    final String idOrName = requiredText(args, ARG_ID_OR_NAME);
                    final String newName = requiredText(args, ARG_NEW_NAME);
                    final HitAreaSnapshot renamed = execution.ui(() -> service().renameHitArea(idOrName, newName));
                    yield envelope(singlePayload(action, renamed));
                }
                case ACTION_BIND_DRAWABLE -> {
                    final String idOrName = requiredText(args, ARG_ID_OR_NAME);
                    final String newDrawableId = requiredText(args, ARG_NEW_DRAWABLE_ID);
                    final HitAreaSnapshot rebound =
                            execution.ui(() -> service().bindHitAreaDrawable(idOrName, newDrawableId));
                    yield envelope(singlePayload(action, rebound));
                }
                case ACTION_DELETE -> {
                    final String idOrName = requiredText(args, ARG_ID_OR_NAME);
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

    private static String requiredText(final Map<String, Object> args, final String key) {
        final String value = optionalText(args, key);
        if (value == null) {
            throw new IllegalArgumentException(key + " is required");
        }
        return value;
    }

    private static String optionalText(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + MAX_NAME_LENGTH);
        }
        return trimmed;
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
