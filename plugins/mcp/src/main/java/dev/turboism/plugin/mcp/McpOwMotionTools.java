package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.owmotion.OwMotionService;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.EventMessageSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionEventSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionGroupSnapshot;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionPreviewState;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionSettingsUpdateRequest;
import dev.turboism.sdk.cubism.owmotion.OwMotionService.MotionSnapshot;
import dev.turboism.sdk.ui.UserFileMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Independent MCP tool domain for Cubism Original Workflow ({@code OWViewer}) motions, motion
 * groups, fade overrides, companion audio binding, event inspection, and live preview playback
 * ({@value #TOOL}).
 *
 * <p>All disk reads (motion JSON imports and companion audio binding) require capability-scoped
 * {@link McpFileGrantDomain} grants and pass {@link dev.turboism.sdk.ui.UserFileHandle} into
 * {@link OwMotionService}; raw filesystem paths are never accepted.</p>
 */
final class McpOwMotionTools {

    static final String TOOL = "turboism.ow.motions";

    private static final String ARG_ACTION = "action";
    private static final String ARG_GROUP_NAME = "groupName";
    private static final String ARG_MOTION_ID = "motionId";
    private static final String ARG_TARGET_GROUP_NAME = "targetGroupName";
    private static final String ARG_GRANT_ID = "grantId";
    private static final String ARG_LOOP = "loop";
    private static final String ARG_FADE_IN_AVAILABLE_IN_LOOP = "fadeInAvailableInLoop";
    private static final String ARG_FADE_IN_OVERRIDE_MS = "fadeInOverrideMs";
    private static final String ARG_CLEAR_FADE_IN_OVERRIDE = "clearFadeInOverride";
    private static final String ARG_FADE_OUT_OVERRIDE_MS = "fadeOutOverrideMs";
    private static final String ARG_CLEAR_FADE_OUT_OVERRIDE = "clearFadeOutOverride";

    private static final String ACTION_LIST_GROUPS = "list_groups";
    private static final String ACTION_LIST = "list";
    private static final String ACTION_GET = "get";
    private static final String ACTION_IMPORT = "import";
    private static final String ACTION_ASSIGN_GROUP = "assign_group";
    private static final String ACTION_UPDATE_SETTINGS = "update_settings";
    private static final String ACTION_BIND_AUDIO = "bind_audio";
    private static final String ACTION_CLEAR_AUDIO = "clear_audio";
    private static final String ACTION_DELETE = "delete";
    private static final String ACTION_PREVIEW_PLAY = "preview_play";
    private static final String ACTION_PREVIEW_STOP = "preview_stop";
    private static final String ACTION_LIST_EVENTS = "list_events";
    private static final String ACTION_RECENT_EVENT_MESSAGES = "recent_event_messages";

    private static final List<String> ACTIONS = List.of(
            ACTION_LIST_GROUPS,
            ACTION_LIST,
            ACTION_GET,
            ACTION_IMPORT,
            ACTION_ASSIGN_GROUP,
            ACTION_UPDATE_SETTINGS,
            ACTION_BIND_AUDIO,
            ACTION_CLEAR_AUDIO,
            ACTION_DELETE,
            ACTION_PREVIEW_PLAY,
            ACTION_PREVIEW_STOP,
            ACTION_LIST_EVENTS,
            ACTION_RECENT_EVENT_MESSAGES);

    private static final Set<String> MOTION3_EXTENSIONS = Set.of("json");
    private static final Set<String> AUDIO_EXTENSIONS = Set.of("wav", "mp3", "ogg", "flac", "aiff", "aif", "m4a");

    private static final int MAX_NAME_LENGTH = 256;
    private static final int MAX_FADE_MS = 600_000;

    private final CubismFacade cubism;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;

    McpOwMotionTools(final CubismFacade cubism, final McpFileGrantDomain grants, final McpExecutionBridge execution) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
    }

    McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(McpRegisteredTool.typed(
                McpPhysicsDomain.toolDefinition(
                        TOOL,
                        "Manage Original Workflow motions and preview playback",
                        "Lists, inspects, imports (via file grant), groups, configures fade/loop/audio settings, "
                                + "deletes, and previews native .motion3.json assets and motion UserData events in "
                                + "Cubism Original Workflow Viewer (OWViewer).",
                        inputSchema(),
                        false,
                        true),
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                McpExecutionAffinity.DIRECT,
                false,
                execution,
                this::dispatch)));
    }

    private OwMotionService service() {
        return cubism.owMotions();
    }

    private Map<String, Object> dispatch(final Map<String, Object> args) {
        final String action = requiredText(args, ARG_ACTION);
        try {
            return switch (action) {
                case ACTION_LIST_GROUPS -> {
                    final List<MotionGroupSnapshot> groups =
                            execution.ui(() -> service().listGroups());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("count", groups.size());
                    out.put(
                            "groups",
                            groups.stream().map(McpOwMotionTools::groupMap).toList());
                    yield envelope(out);
                }
                case ACTION_LIST -> {
                    final String groupName = optionalRawString(args, ARG_GROUP_NAME);
                    final List<MotionSnapshot> motions = groupName == null
                            ? execution.ui(() -> service().listMotions())
                            : execution.ui(() -> service().listMotions(groupName));
                    yield envelope(motionListPayload(action, motions));
                }
                case ACTION_GET -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final MotionSnapshot motion = execution.ui(() -> service().motion(motionId));
                    yield envelope(motionPayload(action, motion));
                }
                case ACTION_IMPORT -> {
                    final String groupName = optionalRawString(args, ARG_GROUP_NAME);
                    final String grantId = requiredText(args, ARG_GRANT_ID);
                    final String session = McpRequestRegistry.currentSessionId();
                    try (McpFileGrantDomain.Lease lease =
                            grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, MOTION3_EXTENSIONS)) {
                        final MotionSnapshot imported =
                                execution.ui(() -> service().importMotion(groupName, lease.handle()));
                        yield envelope(motionPayload(action, imported));
                    }
                }
                case ACTION_ASSIGN_GROUP -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final String targetGroup = optionalRawString(args, ARG_TARGET_GROUP_NAME);
                    final MotionSnapshot updated =
                            execution.ui(() -> service().assignGroup(motionId, targetGroup == null ? "" : targetGroup));
                    yield envelope(motionPayload(action, updated));
                }
                case ACTION_UPDATE_SETTINGS -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final MotionSettingsUpdateRequest request = new MotionSettingsUpdateRequest(
                            motionId,
                            optionalNullableBoolean(args, ARG_LOOP),
                            optionalNullableBoolean(args, ARG_FADE_IN_AVAILABLE_IN_LOOP),
                            optionalNonNegativeInt(args, ARG_FADE_IN_OVERRIDE_MS, MAX_FADE_MS),
                            optionalBoolean(args, ARG_CLEAR_FADE_IN_OVERRIDE, false),
                            optionalNonNegativeInt(args, ARG_FADE_OUT_OVERRIDE_MS, MAX_FADE_MS),
                            optionalBoolean(args, ARG_CLEAR_FADE_OUT_OVERRIDE, false));
                    final MotionSnapshot updated = execution.ui(() -> service().updateMotionSettings(request));
                    yield envelope(motionPayload(action, updated));
                }
                case ACTION_BIND_AUDIO -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final String grantId = requiredText(args, ARG_GRANT_ID);
                    final String session = McpRequestRegistry.currentSessionId();
                    try (McpFileGrantDomain.Lease lease =
                            grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, AUDIO_EXTENSIONS)) {
                        final MotionSnapshot updated =
                                execution.ui(() -> service().bindAudio(motionId, lease.handle()));
                        yield envelope(motionPayload(action, updated));
                    }
                }
                case ACTION_CLEAR_AUDIO -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final MotionSnapshot updated = execution.ui(() -> service().clearAudio(motionId));
                    yield envelope(motionPayload(action, updated));
                }
                case ACTION_DELETE -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final List<MotionSnapshot> remaining =
                            execution.ui(() -> service().deleteMotion(motionId));
                    yield envelope(motionListPayload(action, remaining));
                }
                case ACTION_PREVIEW_PLAY -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final MotionPreviewState state =
                            execution.ui(() -> service().previewPlay(motionId));
                    yield envelope(previewPayload(action, state));
                }
                case ACTION_PREVIEW_STOP -> {
                    final MotionPreviewState state =
                            execution.ui(() -> service().previewStop());
                    yield envelope(previewPayload(action, state));
                }
                case ACTION_LIST_EVENTS -> {
                    final String motionId = requiredText(args, ARG_MOTION_ID);
                    final List<MotionEventSnapshot> events =
                            execution.ui(() -> service().listEvents(motionId));
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("motionId", motionId);
                    out.put("count", events.size());
                    out.put(
                            "events",
                            events.stream().map(McpOwMotionTools::eventMap).toList());
                    yield envelope(out);
                }
                case ACTION_RECENT_EVENT_MESSAGES -> {
                    final List<EventMessageSnapshot> messages =
                            execution.ui(() -> service().recentEventMessages());
                    final Map<String, Object> out = new LinkedHashMap<>();
                    out.put("ok", true);
                    out.put("action", action);
                    out.put("count", messages.size());
                    out.put(
                            "eventMessages",
                            messages.stream()
                                    .map(McpOwMotionTools::eventMessageMap)
                                    .toList());
                    yield envelope(out);
                }
                default -> throw new IllegalArgumentException("action must be one of " + ACTIONS);
            };
        } catch (RuntimeException failure) {
            return McpPhysicsDomain.error(failure);
        }
    }

    private static Map<String, Object> motionListPayload(final String action, final List<MotionSnapshot> motions) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("count", motions.size());
        out.put("motions", motions.stream().map(McpOwMotionTools::motionMap).toList());
        return out;
    }

    private static Map<String, Object> motionPayload(final String action, final MotionSnapshot motion) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("motion", motionMap(motion));
        return out;
    }

    private static Map<String, Object> previewPayload(final String action, final MotionPreviewState state) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("action", action);
        out.put("playing", state.playing());
        out.put("activeMotionId", state.activeMotionId());
        out.put(
                "motionEvents",
                state.motionEvents().stream().map(McpOwMotionTools::eventMap).toList());
        out.put(
                "eventMessages",
                state.eventMessages().stream()
                        .map(McpOwMotionTools::eventMessageMap)
                        .toList());
        return out;
    }

    private static Map<String, Object> groupMap(final MotionGroupSnapshot group) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("name", group.name());
        out.put("motionIds", group.motionIds());
        return out;
    }

    private static Map<String, Object> motionMap(final MotionSnapshot m) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", m.id());
        out.put("name", m.name());
        out.put("groupName", m.groupName());
        out.put("filePath", m.filePath());
        out.put("durationSeconds", m.durationSeconds());
        out.put("loop", m.loop());
        out.put("fadeInAvailableInLoop", m.fadeInAvailableInLoop());
        out.put("fadeInMs", m.fadeInMs());
        out.put("fadeOutMs", m.fadeOutMs());
        out.put("fadeInOverrideMs", m.fadeInOverrideMs());
        out.put("fadeOutOverrideMs", m.fadeOutOverrideMs());
        out.put("soundFilePath", m.soundFilePath());
        out.put("events", m.events().stream().map(McpOwMotionTools::eventMap).toList());
        return out;
    }

    private static Map<String, Object> eventMap(final MotionEventSnapshot event) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("timeMs", event.timeMs());
        out.put("value", event.value());
        return out;
    }

    private static Map<String, Object> eventMessageMap(final EventMessageSnapshot msg) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", msg.text());
        out.put("addedTimeMs", msg.addedTimeMs());
        return out;
    }

    private static String requiredText(final Map<String, Object> args, final String key) {
        final String raw = optionalRawString(args, key);
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
        return raw.trim();
    }

    private static String optionalRawString(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        if (text.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException(key + " exceeds maximum length " + MAX_NAME_LENGTH);
        }
        return text;
    }

    private static boolean optionalBoolean(final Map<String, Object> args, final String key, final boolean fallback) {
        final Boolean value = optionalNullableBoolean(args, key);
        return value == null ? fallback : value.booleanValue();
    }

    private static Boolean optionalNullableBoolean(final Map<String, Object> args, final String key) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(key + " must be a boolean");
    }

    private static Integer optionalNonNegativeInt(final Map<String, Object> args, final String key, final int max) {
        final Object raw = args.get(key);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final int value = number.intValue();
        if (value < 0 || value > max) {
            throw new IllegalArgumentException(key + " must be between 0 and " + max);
        }
        return value;
    }

    private static Map<String, Object> inputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(ACTIONS)),
                        entry(ARG_GROUP_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_MOTION_ID, text(MAX_NAME_LENGTH)),
                        entry(ARG_TARGET_GROUP_NAME, text(MAX_NAME_LENGTH)),
                        entry(ARG_GRANT_ID, text(MAX_NAME_LENGTH)),
                        entry(ARG_LOOP, booleanSchema()),
                        entry(ARG_FADE_IN_AVAILABLE_IN_LOOP, booleanSchema()),
                        entry(ARG_FADE_IN_OVERRIDE_MS, integer(0, MAX_FADE_MS)),
                        entry(ARG_CLEAR_FADE_IN_OVERRIDE, booleanSchema()),
                        entry(ARG_FADE_OUT_OVERRIDE_MS, integer(0, MAX_FADE_MS)),
                        entry(ARG_CLEAR_FADE_OUT_OVERRIDE, booleanSchema())),
                List.of(ARG_ACTION));
    }
}
