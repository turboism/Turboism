package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.ApplyPresetRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CreatePresetRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CursorAxis;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CursorTrackingBinding;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.FadeType;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.InputPresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.NormalizationRange;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PendulumPresetVertex;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaybackAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistItemEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistMutationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PreviewMode;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseGroupEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseParameterEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPosePresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseUpdateRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.ReleaseResponseMetric;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupBlendMode;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SceneGroupItemEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatedOutputMetric;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulationResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatorTab;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatorWindowState;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.TransientChannelMetric;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.TransientSimulationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.TransientSimulationResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.WindowControlRequest;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import dev.turboism.sdk.ui.UserFileWriteResult;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism Physics Simulator preset authoring, output-scale simulation, physics JSON
 * import/export, cursor tracking, playlists, and live window control as separate MCP tools.
 */
public final class McpPhysicsSimulatorTools {

    /** Cross-package constant or field for presets. */
    public static final String PRESETS = "turboism.physics.presets";
    /** Cross-package constant or field for simulate. */
    public static final String SIMULATE = "turboism.physics.simulate";
    /** Cross-package constant or field for window. */
    public static final String WINDOW = "turboism.physics.window";

    private static final String ARG_ACTION = "action";
    private static final String ARG_KIND = "kind";
    private static final String ARG_NAME = "name";
    private static final String ARG_NEW_NAME = "newName";
    private static final String ARG_OVERWRITE = "overwrite";
    private static final String ARG_GROUP_NAME = "groupName";
    private static final String ARG_CREATE_IF_MISSING = "createIfMissing";
    private static final String ARG_GRANT_ID = "grantId";
    private static final String ARG_XML_CONTENT = "xmlContent";
    private static final String ARG_JSON_CONTENT = "jsonContent";
    private static final String ARG_STEPS_PER_SWEEP = "stepsPerSweep";
    private static final String ARG_EXCITATION_AMPLITUDE = "excitationAmplitude";
    private static final String ARG_APPLY_TO_LIVE_OUTPUTS = "applyToLiveOutputs";
    private static final String ARG_SCENARIOS = "scenarios";
    private static final String ARG_WARMUP_FRAMES = "warmupFrames";
    private static final String ARG_EXCITATION_FRAMES = "excitationFrames";
    private static final String ARG_DECAY_FRAMES = "decayFrames";
    private static final String ARG_MAX_SATURATION_TIME_RATIO = "maxSaturationTimeRatio";
    private static final String ARG_MAX_RESIDUAL_AFTER_2S_PERCENT = "maxResidualAfter2sPercent";
    private static final String ARG_INCLUDE_TRACE = "includeTrace";
    private static final String ARG_TRACE_SAMPLE_INTERVAL = "traceSampleInterval";
    private static final String ARG_MAX_TOTAL_FRAMES = "maxTotalFrames";
    private static final String ARG_SIMULATE_BEFORE_ADJUST = "simulateBeforeAdjust";
    private static final String ARG_TARGET_PERCENT = "targetPercent";
    private static final String ARG_MAX_SCALE = "maxScale";
    private static final String ARG_AUTO_UPDATE_MAX_OUTPUT = "autoUpdateMaxOutput";
    private static final String ARG_INCLUDE_FPS = "includeFps";
    private static final String ARG_PHYSICS_ENABLED = "physicsEnabled";
    private static final String ARG_CURSOR_TRACKING_ENABLED = "cursorTrackingEnabled";
    private static final String ARG_AUTO_BLINK_ENABLED = "autoBlinkEnabled";
    private static final String ARG_BREATH_ENABLED = "breathEnabled";
    private static final String ARG_HIT_AREA_VISIBLE = "hitAreaVisible";
    private static final String ARG_PHYSICS_LOG_ENABLED = "physicsLogEnabled";
    private static final String ARG_ANGLE_INTERPOLATION_ENABLED = "angleInterpolationEnabled";
    private static final String ARG_ACTIVE_TAB = "activeTab";
    private static final String ARG_SELECTED_GROUP_ID = "selectedGroupId";
    private static final String ARG_CALCULATION_FPS = "calculationFps";
    private static final String ARG_PREVIEW_MODE = "previewMode";
    private static final String ARG_PLAYBACK_ACTION = "playbackAction";
    private static final String ARG_LOOP_ENABLED = "loopEnabled";
    private static final String ARG_SHUFFLE_ENABLED = "shuffleEnabled";
    private static final String ARG_FADE_TYPE = "fadeType";
    private static final String ARG_FADE_DURATION_MS = "fadeDurationMs";
    private static final String ARG_INTERVAL_MS = "intervalMs";
    private static final String ARG_SELECTED_PLAYLIST_ID = "selectedPlaylistId";
    private static final String ARG_SELECTED_SCENE_ITEM = "selectedSceneItem";
    private static final String ARG_TRIGGER_RANDOM_POSE = "triggerRandomPose";
    private static final String ARG_RESET_PARAMETERS = "resetParametersToDefault";
    private static final String ARG_UNDO = "undo";
    private static final String ARG_REDO = "redo";
    private static final String ARG_COPY_OUTPUT_ROWS = "copyOutputRows";
    private static final String ARG_PASTE_OUTPUT_ROWS = "pasteOutputRows";
    private static final String ARG_BINDINGS = "bindings";
    private static final String ARG_MUTATION = "mutation";
    private static final String ARG_TARGET_ID = "targetId";
    private static final String ARG_ITEM_ID = "itemId";
    private static final String ARG_ITEM_INDEX = "itemIndex";
    private static final String ARG_BLEND_MODE = "blendMode";
    private static final String ARG_WEIGHT = "weight";
    private static final String ARG_TARGET_INDEX = "targetIndex";
    private static final String ARG_CURRENT_INDEX = "currentIndex";
    private static final String ARG_PRESET_INDEX = "presetIndex";
    private static final String ARG_PARAMETERS = "parameters";
    private static final String ARG_GROUPS = "groups";

    private static final String ACTION_LIST = "list";
    private static final String ACTION_GET = "get";
    private static final String ACTION_CREATE = "create";
    private static final String ACTION_UPDATE = "update";
    private static final String ACTION_RENAME = "rename";
    private static final String ACTION_DELETE = "delete";
    private static final String ACTION_APPLY = "apply";
    private static final String ACTION_RESET_INPUT = "reset_input";
    private static final String ACTION_RESET_PENDULUM = "reset_pendulum";
    private static final String ACTION_IMPORT_XML = "import_xml";
    private static final String ACTION_EXPORT_XML = "export_xml";
    private static final String ACTION_SIMULATE = "simulate";
    private static final String ACTION_AUDIT_TRANSIENT = "audit_transient";
    private static final String ACTION_AUDIT_RELEASE_RESPONSE = "audit_release_response";
    private static final String ACTION_BOOST_OUTPUT = "boost_output";
    private static final String ACTION_REDUCE_OUTPUT = "reduce_output";
    private static final String ACTION_FIT_OUTPUT = "fit_output";
    private static final String ACTION_RESET_OUTPUT_SCALE = "reset_output_scale";
    private static final String ACTION_RESET_MAX_OUTPUT = "reset_max_output";
    private static final String ACTION_EXPORT_JSON = "export_json";
    private static final String ACTION_IMPORT_JSON = "import_json";
    private static final String ACTION_READ_STATE = "read_state";
    private static final String ACTION_OPEN = "open";
    private static final String ACTION_CLOSE = "close";
    private static final String ACTION_CONFIGURE = "configure";
    private static final String ACTION_CURSOR_TRACKING_READ = "cursor_tracking_read";
    private static final String ACTION_CURSOR_TRACKING_WRITE = "cursor_tracking_write";
    private static final String ACTION_PLAYLISTS_READ = "playlists_read";
    private static final String ACTION_PLAYLISTS_MANAGE = "playlists_manage";
    private static final String ACTION_RANDOM_POSE_READ = "random_pose_read";
    private static final String ACTION_RANDOM_POSE_WRITE = "random_pose_write";
    private static final String ACTION_RANDOM_POSE_EXECUTE = "random_pose_execute";

    private static final List<String> PRESET_ACTIONS = List.of(
            ACTION_LIST,
            ACTION_GET,
            ACTION_CREATE,
            ACTION_UPDATE,
            ACTION_RENAME,
            ACTION_DELETE,
            ACTION_APPLY,
            ACTION_RESET_INPUT,
            ACTION_RESET_PENDULUM,
            ACTION_IMPORT_XML,
            ACTION_EXPORT_XML);
    private static final List<String> SIMULATE_ACTIONS = List.of(
            ACTION_SIMULATE,
            ACTION_AUDIT_TRANSIENT,
            ACTION_AUDIT_RELEASE_RESPONSE,
            ACTION_BOOST_OUTPUT,
            ACTION_REDUCE_OUTPUT,
            ACTION_FIT_OUTPUT,
            ACTION_RESET_OUTPUT_SCALE,
            ACTION_RESET_MAX_OUTPUT,
            ACTION_EXPORT_JSON,
            ACTION_IMPORT_JSON);
    private static final List<String> WINDOW_ACTIONS = List.of(
            ACTION_READ_STATE,
            ACTION_OPEN,
            ACTION_CLOSE,
            ACTION_CONFIGURE,
            ACTION_CURSOR_TRACKING_READ,
            ACTION_CURSOR_TRACKING_WRITE,
            ACTION_PLAYLISTS_READ,
            ACTION_PLAYLISTS_MANAGE,
            ACTION_RANDOM_POSE_READ,
            ACTION_RANDOM_POSE_WRITE,
            ACTION_RANDOM_POSE_EXECUTE);

    private static final String KIND_INPUT = "input";
    private static final String KIND_PHYSICS_MODEL = "physics_model";
    private static final String KIND_PENDULUM = "pendulum";
    private static final List<String> PRESET_KINDS = List.of(KIND_INPUT, KIND_PHYSICS_MODEL, KIND_PENDULUM);

    private static final String AXIS_X = "x";
    private static final String AXIS_Y = "y";
    private static final String AXIS_X_REVERSED = "x_reversed";
    private static final String AXIS_Y_REVERSED = "y_reversed";
    private static final String AXIS_NONE = "none";
    private static final List<String> CURSOR_AXES = List.of(
            AXIS_X,
            AXIS_Y,
            AXIS_X_REVERSED,
            AXIS_Y_REVERSED,
            AXIS_NONE,
            AXIS_X.toUpperCase(Locale.ROOT),
            AXIS_Y.toUpperCase(Locale.ROOT),
            AXIS_X_REVERSED.toUpperCase(Locale.ROOT),
            AXIS_Y_REVERSED.toUpperCase(Locale.ROOT),
            AXIS_NONE.toUpperCase(Locale.ROOT));
    private static final int MIN_PRESET_VERTICES = 1;
    private static final float MIN_PRESET_SEGMENT_LENGTH = 1.0E-4F;

    private static final String TAB_PHYSICS = "physics";
    private static final String TAB_PLAYLIST = "playlist";
    private static final List<String> SIMULATOR_TABS = List.of(TAB_PHYSICS, TAB_PLAYLIST);

    private static final String PREVIEW_MODE_A = "mode_a";
    private static final String PREVIEW_MODE_B = "mode_b";
    private static final String PREVIEW_MODE_POSE = "pose_adjust";
    private static final List<String> PREVIEW_MODES = List.of(PREVIEW_MODE_A, PREVIEW_MODE_B, PREVIEW_MODE_POSE);

    private static final String PLAYBACK_NONE = "none";
    private static final String PLAYBACK_PLAY = "play";
    private static final String PLAYBACK_STOP = "stop";
    private static final String PLAYBACK_TOGGLE = "toggle_play";
    private static final String PLAYBACK_NEXT = "next";
    private static final List<String> PLAYBACK_ACTIONS =
            List.of(PLAYBACK_NONE, PLAYBACK_PLAY, PLAYBACK_STOP, PLAYBACK_TOGGLE, PLAYBACK_NEXT);

    private static final String FADE_NONE = "none";
    private static final String FADE_LINEAR = "linear";
    private static final String FADE_EASE = "ease";
    private static final List<String> FADE_TYPES = List.of(FADE_NONE, FADE_LINEAR, FADE_EASE);

    private static final String MUTATION_CREATE_PLAYLIST = "create_playlist";
    private static final String MUTATION_RENAME_PLAYLIST = "rename_playlist";
    private static final String MUTATION_DUPLICATE_PLAYLIST = "duplicate_playlist";
    private static final String MUTATION_DELETE_PLAYLIST = "delete_playlist";
    private static final String MUTATION_SELECT_PLAYLIST = "select_playlist";
    private static final String MUTATION_CREATE_SCENE_GROUP = "create_scene_group";
    private static final String MUTATION_RENAME_SCENE_GROUP = "rename_scene_group";
    private static final String MUTATION_DUPLICATE_SCENE_GROUP = "duplicate_scene_group";
    private static final String MUTATION_DELETE_SCENE_GROUP = "delete_scene_group";
    private static final String MUTATION_SELECT_SCENE_GROUP = "select_scene_group";
    private static final String MUTATION_ADD_PLAYLIST_ITEM = "add_playlist_item";
    private static final String MUTATION_REMOVE_PLAYLIST_ITEM = "remove_playlist_item";
    private static final String MUTATION_REORDER_PLAYLIST_ITEM = "reorder_playlist_item";
    private static final String MUTATION_ADD_SCENE_GROUP_ITEM = "add_scene_group_item";
    private static final String MUTATION_UPDATE_SCENE_GROUP_ITEM = "update_scene_group_item";
    private static final String MUTATION_REMOVE_SCENE_GROUP_ITEM = "remove_scene_group_item";
    private static final String MUTATION_REORDER_SCENE_GROUP_ITEM = "reorder_scene_group_item";
    private static final List<String> PLAYLIST_MUTATIONS = List.of(
            MUTATION_CREATE_PLAYLIST,
            MUTATION_RENAME_PLAYLIST,
            MUTATION_DUPLICATE_PLAYLIST,
            MUTATION_DELETE_PLAYLIST,
            MUTATION_SELECT_PLAYLIST,
            MUTATION_CREATE_SCENE_GROUP,
            MUTATION_RENAME_SCENE_GROUP,
            MUTATION_DUPLICATE_SCENE_GROUP,
            MUTATION_DELETE_SCENE_GROUP,
            MUTATION_SELECT_SCENE_GROUP,
            MUTATION_ADD_PLAYLIST_ITEM,
            MUTATION_REMOVE_PLAYLIST_ITEM,
            MUTATION_REORDER_PLAYLIST_ITEM,
            MUTATION_ADD_SCENE_GROUP_ITEM,
            MUTATION_UPDATE_SCENE_GROUP_ITEM,
            MUTATION_REMOVE_SCENE_GROUP_ITEM,
            MUTATION_REORDER_SCENE_GROUP_ITEM);

    private static final String BLEND_OVERWRITE = "overwrite";
    private static final String BLEND_ADDITIVE = "additive";
    private static final List<String> BLEND_MODES = List.of(BLEND_OVERWRITE, BLEND_ADDITIVE);
    private static final int MAX_RANDOM_POSE_PRESET_INDEX = 64;
    private static final int MAX_RANDOM_POSE_ENTRIES = 1024;

    private static final int MIN_STEPS_PER_SWEEP = 10;
    private static final int MAX_STEPS_PER_SWEEP = 1200;
    private static final int DEFAULT_STEPS_PER_SWEEP = 120;
    private static final float MIN_EXCITATION_AMPLITUDE = 0.05F;
    private static final float MAX_EXCITATION_AMPLITUDE = 2.0F;
    private static final float DEFAULT_EXCITATION_AMPLITUDE = 1.0F;
    private static final float MIN_TARGET_PERCENT = 10.0F;
    private static final float MAX_TARGET_PERCENT = 200.0F;
    private static final float DEFAULT_TARGET_PERCENT = 100.0F;
    private static final float MIN_MAX_SCALE = 1.0F;
    private static final float MAX_MAX_SCALE = 999.999F;
    private static final float DEFAULT_MAX_SCALE = 999.999F;
    private static final float DEFAULT_CURSOR_WEIGHT = 1.0F;
    private static final int MAX_CURSOR_BINDINGS = 64;
    private static final int MIN_FADE_DURATION_MS = 0;
    private static final int MAX_FADE_DURATION_MS = 60000;
    private static final int MIN_INTERVAL_MS = 0;
    private static final int MAX_INTERVAL_MS = 600000;
    private static final int MIN_ITEM_INDEX = 0;
    private static final int MAX_ITEM_INDEX = 100000;
    private static final int MAX_XML_BYTES = 8 * 1024 * 1024;
    private static final int MAX_INLINE_XML_CHARS = 2 * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    private static final int MAX_INLINE_JSON_CHARS = 2 * 1024 * 1024;
    private static final int MAX_RESPONSE_BYTES = 240 * 1024;
    private static final int MAX_SCENARIOS = 16;
    private static final int MAX_WARMUP_FRAMES = 600;
    private static final int MAX_PHASE_FRAMES = 3600;
    private static final int MAX_TRACE_SAMPLE_INTERVAL = 120;
    private static final float MIN_SATURATION_RATIO = 0.001F;
    private static final float MAX_SATURATION_RATIO = 1.0F;
    private static final float MIN_RESIDUAL_PERCENT = 0.01F;
    private static final float MAX_RESIDUAL_PERCENT = 100.0F;
    private static final String XML_EXTENSION = "xml";
    private static final String JSON_EXTENSION = "json";
    private static final String PHYSICS_JSON_EXTENSION = "physics3.json";
    private static final Set<String> JSON_EXTENSIONS = Set.of(JSON_EXTENSION, PHYSICS_JSON_EXTENSION);

    private static final String OUT_AVAILABLE = "available";
    private static final String OUT_ACTION = "action";
    private static final String OUT_PRESET = "preset";
    private static final String OUT_PLAYLISTS = "playlists";
    private static final String CODE_WRITE_FAILED = "WRITE_FAILED";

    private final CubismFacade cubism;
    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpPhysicsSimulatorTools(
            final CubismFacade cubism,
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.userFiles = Objects.requireNonNull(userFiles, "userFiles");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final String capabilityId = "cubism.editor-model.physics.write";
        final List<String> allVersions = McpVersionMatrix.capability(capabilityId);
        final List<String> fpsApplyVersions = McpVersionMatrix.operationStep("physics.window.fps_apply");
        final List<McpVersionSupport.OperationSupport> presetOps = PRESET_ACTIONS.stream()
                .map(action -> McpVersionSupport.OperationSupport.available(
                        action,
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        false,
                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                        allVersions,
                        "Native physics simulator preset action " + action))
                .toList();
        final List<McpVersionSupport.OperationSupport> simulateOps = SIMULATE_ACTIONS.stream()
                .map(action -> {
                    final boolean readOnlyAudit =
                            ACTION_AUDIT_TRANSIENT.equals(action) || ACTION_AUDIT_RELEASE_RESPONSE.equals(action);
                    return McpVersionSupport.OperationSupport.available(
                            action,
                            readOnlyAudit ? McpOperationEffect.READ : McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                            false,
                            McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                            allVersions,
                            readOnlyAudit
                                    ? "Read-only 60Hz deterministic physics audit action " + action
                                    : "Native physics simulator calibration/JSON action " + action);
                })
                .toList();
        final List<McpVersionSupport.OperationSupport> windowOps = new ArrayList<>();
        for (String action : WINDOW_ACTIONS) {
            windowOps.add(McpVersionSupport.OperationSupport.available(
                    action,
                    McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                    false,
                    McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                    allVersions,
                    "Native physics simulator window action " + action));
        }
        windowOps.add(McpVersionSupport.OperationSupport.available(
                "configure_fps",
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                false,
                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                fpsApplyVersions,
                "Native Physics Simulator calculation FPS apply hook available from Cubism 5.0.05"));
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        definition(
                                PRESETS,
                                "Manage physics presets",
                                "Lists, reads, creates, updates, renames, deletes, applies, and resets Cubism "
                                        + "physics input and pendulum presets, and imports or exports preset XML "
                                        + "through a user-authorized file grant.",
                                presetsInputSchema(),
                                true),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(capabilityId, allVersions, presetOps),
                        execution,
                        this::presets),
                McpRegisteredTool.typed(
                        definition(
                                SIMULATE,
                                "Simulate and calibrate physics output",
                                "Runs deterministic physics simulation sweeps, read-only 60Hz transient/release-"
                                        + "response audits (audit_transient, audit_release_response), and Cubism's "
                                        + "output calibration: boost_output (Increase Output / 导出调整(提升)), "
                                        + "reduce_output (Decrease Output / 导出调整(降低)), fit_output, "
                                        + "reset_output_scale (Reset Scale / 重置放大倍数), reset_max_output "
                                        + "(Reset Max Output / 重置输出最大值), plus .physics3.json export and "
                                        + "import. An empty groupIds list covers every enabled group.",
                                simulateInputSchema(),
                                false),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(capabilityId, allVersions, simulateOps),
                        execution,
                        this::simulate),
                McpRegisteredTool.typed(
                        definition(
                                WINDOW,
                                "Control the Physics Simulator window",
                                "Reads, opens, closes, and configures the live Cubism Physics Simulator window "
                                        + "including toolbar flags, tab, calculation FPS, preview mode, playback "
                                        + "transport, menu actions, cursor-tracking bindings, playlists, scene "
                                        + "groups, and random pose presets.",
                                windowInputSchema(),
                                false),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(capabilityId, allVersions, windowOps),
                        execution,
                        this::window)));
    }

    private PhysicsSimulatorService simulator() {
        return cubism.physicsSimulator();
    }

    private Map<String, Object> presets(final Map<String, Object> args) {
        final String action = McpPhysicsDomain.requiredText(args, ARG_ACTION, McpPhysicsDomain.MAX_ID_LENGTH);
        try {
            return switch (action) {
                case ACTION_LIST ->
                    envelope(catalogPayload(
                            action, execution.ui(() -> simulator().listPresets())));
                case ACTION_GET -> getPreset(action, args);
                case ACTION_CREATE, ACTION_UPDATE -> writePreset(action, args);
                case ACTION_RENAME -> renamePreset(action, args);
                case ACTION_DELETE -> deletePreset(action, args);
                case ACTION_APPLY -> applyPreset(action, args);
                case ACTION_RESET_INPUT ->
                    envelope(catalogPayload(
                            action, execution.ui(() -> simulator().resetPresets(PresetKind.INPUT))));
                case ACTION_RESET_PENDULUM ->
                    envelope(catalogPayload(
                            action, execution.ui(() -> simulator().resetPresets(PresetKind.PHYSICS_MODEL))));
                case ACTION_IMPORT_XML -> importXml(action, args);
                case ACTION_EXPORT_XML -> exportXml(action, args);
                default -> throw new IllegalArgumentException("action must be one of " + PRESET_ACTIONS);
            };
        } catch (RuntimeException failure) {
            return McpPhysicsDomain.error(failure);
        }
    }

    private Map<String, Object> getPreset(final String action, final Map<String, Object> args) {
        final PresetCatalog catalog = execution.ui(() -> simulator().listPresets());
        if (!catalog.available()) {
            throw new UnsupportedOperationException("Physics presets are unavailable on this host");
        }
        final PresetKind kind = optionalKind(args.get(ARG_KIND));
        final String name = McpPhysicsDomain.requiredText(args, ARG_NAME, McpPhysicsDomain.MAX_ID_LENGTH);
        final PresetEntry found = findPreset(catalog, kind, name);
        if (found == null) {
            throw new NoSuchElementException("Unknown physics preset: " + name);
        }
        return envelope(linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, true),
                entry(OUT_ACTION, action),
                entry(OUT_PRESET, presetMap(found))));
    }

    private Map<String, Object> writePreset(final String action, final Map<String, Object> args) {
        final PresetKind kind = parseKind(args.get(ARG_KIND));
        final String name = McpPhysicsDomain.requiredText(args, ARG_NAME, McpPhysicsDomain.MAX_ID_LENGTH);
        final boolean overwrite = McpPhysicsDomain.flag(args, ARG_OVERWRITE) || ACTION_UPDATE.equals(action);
        final McpPhysicsDomain.NormBounds bounds = McpPhysicsDomain.parseNormalization(
                args.get(McpPhysicsDomain.ARG_NORMALIZATION), McpPhysicsDomain.NormBounds.defaults());
        final List<InputPresetEntry> inputs = kind == PresetKind.INPUT
                ? McpPhysicsDomain.toPresetInputs(McpPhysicsDomain.parseInputs(args.get(McpPhysicsDomain.ARG_INPUTS)))
                : List.of();
        final List<PendulumPresetVertex> vertices = kind == PresetKind.PHYSICS_MODEL
                ? parsePresetVertices(args.get(McpPhysicsDomain.ARG_VERTICES))
                : List.of();
        final CreatePresetRequest request = new CreatePresetRequest(
                kind,
                name,
                overwrite,
                new NormalizationRange(bounds.positionMin(), bounds.positionDefault(), bounds.positionMax()),
                new NormalizationRange(bounds.angleMin(), bounds.angleDefault(), bounds.angleMax()),
                inputs,
                vertices);
        final PresetEntry written = execution.ui(() -> ACTION_CREATE.equals(action)
                ? simulator().createPreset(request)
                : simulator().updatePreset(request));
        return envelope(linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, true),
                entry(OUT_ACTION, action),
                entry(OUT_PRESET, presetMap(written))));
    }

    private Map<String, Object> renamePreset(final String action, final Map<String, Object> args) {
        final PresetKind kind = parseKind(args.get(ARG_KIND));
        final String name = McpPhysicsDomain.requiredText(args, ARG_NAME, McpPhysicsDomain.MAX_ID_LENGTH);
        final String newName = McpPhysicsDomain.requiredText(args, ARG_NEW_NAME, McpPhysicsDomain.MAX_ID_LENGTH);
        final PresetEntry renamed = execution.ui(() -> simulator().renamePreset(kind, name, newName));
        return envelope(linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, true),
                entry(OUT_ACTION, action),
                entry(OUT_PRESET, presetMap(renamed))));
    }

    private Map<String, Object> deletePreset(final String action, final Map<String, Object> args) {
        final PresetKind kind = parseKind(args.get(ARG_KIND));
        final String name = McpPhysicsDomain.requiredText(args, ARG_NAME, McpPhysicsDomain.MAX_ID_LENGTH);
        final boolean deleted = execution.ui(() -> simulator().deletePreset(kind, name));
        return envelope(linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, true),
                entry(OUT_ACTION, action),
                entry("name", name),
                entry("kind", wireName(kind)),
                entry("deleted", deleted)));
    }

    private Map<String, Object> applyPreset(final String action, final Map<String, Object> args) {
        final String groupId =
                McpPhysicsDomain.requiredText(args, McpPhysicsDomain.ARG_GROUP_ID, McpPhysicsDomain.MAX_ID_LENGTH);
        final String groupName =
                McpPhysicsDomain.optionalText(args, ARG_GROUP_NAME, McpPhysicsDomain.MAX_ID_LENGTH, groupId);
        final String inputPreset = McpPhysicsDomain.optionalText(
                args, McpPhysicsDomain.ARG_INPUT_PRESET, McpPhysicsDomain.MAX_ID_LENGTH, null);
        final String pendulumPreset = McpPhysicsDomain.optionalText(
                args, McpPhysicsDomain.ARG_PENDULUM_PRESET, McpPhysicsDomain.MAX_ID_LENGTH, null);
        final boolean createIfMissing = McpPhysicsDomain.booleanArg(args, ARG_CREATE_IF_MISSING, true);
        final PhysicsSettings settings = execution.ui(() -> simulator()
                .applyPreset(new ApplyPresetRequest(groupId, groupName, inputPreset, pendulumPreset, createIfMissing)));
        final McpStoredAuthoringDomain.Context active = contextSupplier.get();
        final Map<String, Object> output =
                new LinkedHashMap<>(McpPhysicsDomain.projectSettings(settings, active.binding()));
        output.put(OUT_ACTION, action);
        output.put(OUT_AVAILABLE, true);
        output.put(McpPhysicsDomain.ARG_GROUP_ID, groupId);
        return envelope(output);
    }

    private Map<String, Object> importXml(final String action, final Map<String, Object> args) {
        final byte[] xmlBytes = readPayload(args, ARG_XML_CONTENT, MAX_INLINE_XML_CHARS, XML_EXTENSION, MAX_XML_BYTES);
        final PresetCatalog catalog = execution.ui(() -> simulator().importPresetsXml(xmlBytes));
        final Map<String, Object> output = catalogPayload(action, catalog);
        output.put("importedBytes", xmlBytes.length);
        return envelope(output);
    }

    private Map<String, Object> exportXml(final String action, final Map<String, Object> args) {
        final byte[] xmlBytes = execution.ui(() -> simulator().exportPresetsXml());
        final String grantId = McpPhysicsDomain.optionalText(args, ARG_GRANT_ID, McpPhysicsDomain.MAX_ID_LENGTH, null);
        final Map<String, Object> output = linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, true),
                entry(OUT_ACTION, action),
                entry("exportedBytes", xmlBytes.length));
        if (grantId != null) {
            if (!writePayload(grantId, xmlBytes, XML_EXTENSION, MAX_XML_BYTES)) {
                return McpPhysicsDomain.failure(CODE_WRITE_FAILED, "The authorized preset XML write did not complete");
            }
            output.put("written", true);
            output.put(ARG_GRANT_ID, grantId);
            return envelope(output);
        }
        if (xmlBytes.length > MAX_INLINE_XML_CHARS) {
            throw new IllegalArgumentException(
                    "Exported preset XML exceeds the inline budget; supply a WRITE xml grantId");
        }
        output.put(ARG_XML_CONTENT, new String(xmlBytes, StandardCharsets.UTF_8));
        return envelope(output);
    }

    private Map<String, Object> simulate(final Map<String, Object> args) {
        final String action = McpPhysicsDomain.requiredText(args, ARG_ACTION, McpPhysicsDomain.MAX_ID_LENGTH);
        try {
            return switch (action) {
                case ACTION_SIMULATE -> simulationSweep(action, args);
                case ACTION_AUDIT_TRANSIENT -> auditTransient(action, TransientSimulationRequest.MODE_TRANSIENT, args);
                case ACTION_AUDIT_RELEASE_RESPONSE ->
                    auditTransient(action, TransientSimulationRequest.MODE_RELEASE_RESPONSE, args);
                case ACTION_BOOST_OUTPUT -> adjustOutput(action, OutputAdjustmentAction.BOOST, args);
                case ACTION_REDUCE_OUTPUT -> adjustOutput(action, OutputAdjustmentAction.REDUCE, args);
                case ACTION_FIT_OUTPUT -> adjustOutput(action, OutputAdjustmentAction.FIT, args);
                case ACTION_RESET_OUTPUT_SCALE -> adjustOutput(action, OutputAdjustmentAction.RESET_SCALE, args);
                case ACTION_RESET_MAX_OUTPUT -> adjustOutput(action, OutputAdjustmentAction.RESET_MAX_OUTPUT, args);
                case ACTION_EXPORT_JSON -> exportJson(action, args);
                case ACTION_IMPORT_JSON -> importJson(action, args);
                default -> throw new IllegalArgumentException("action must be one of " + SIMULATE_ACTIONS);
            };
        } catch (RuntimeException failure) {
            return McpPhysicsDomain.error(failure);
        }
    }

    private Map<String, Object> simulationSweep(final String action, final Map<String, Object> args) {
        final Integer requestedSteps =
                McpPhysicsDomain.optionalInt(args, ARG_STEPS_PER_SWEEP, MIN_STEPS_PER_SWEEP, MAX_STEPS_PER_SWEEP);
        final int steps = requestedSteps == null ? DEFAULT_STEPS_PER_SWEEP : requestedSteps;
        final float amplitude = McpPhysicsDomain.boundedFloat(
                args,
                ARG_EXCITATION_AMPLITUDE,
                DEFAULT_EXCITATION_AMPLITUDE,
                MIN_EXCITATION_AMPLITUDE,
                MAX_EXCITATION_AMPLITUDE);
        final boolean applyToLive = McpPhysicsDomain.booleanArg(args, ARG_APPLY_TO_LIVE_OUTPUTS, true);
        final SimulationResult result = execution.ui(
                () -> simulator().simulate(new SimulationRequest(groupIds(args), steps, amplitude, applyToLive)));
        return envelope(linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, result.available()),
                entry(OUT_ACTION, action),
                entry(ARG_STEPS_PER_SWEEP, steps),
                entry(ARG_EXCITATION_AMPLITUDE, (double) amplitude),
                entry("effectiveFps", result.effectiveFps()),
                entry("totalSteps", result.totalSteps()),
                entry("outputs", simulatedOutputs(result.outputs()))));
    }

    private Map<String, Object> auditTransient(final String action, final String mode, final Map<String, Object> args) {
        McpRequestRegistry.throwIfCancelled();
        final List<String> scenarios = parseScenarios(args.get(ARG_SCENARIOS));
        final Integer requestedWarmup = McpPhysicsDomain.optionalInt(args, ARG_WARMUP_FRAMES, 0, MAX_WARMUP_FRAMES);
        final int warmupFrames =
                requestedWarmup == null ? TransientSimulationRequest.DEFAULT_WARMUP_FRAMES : requestedWarmup;
        final Integer requestedExcitation =
                McpPhysicsDomain.optionalInt(args, ARG_EXCITATION_FRAMES, 1, MAX_PHASE_FRAMES);
        final int excitationFrames = requestedExcitation == null
                ? TransientSimulationRequest.DEFAULT_EXCITATION_FRAMES
                : requestedExcitation;
        final Integer requestedDecay = McpPhysicsDomain.optionalInt(args, ARG_DECAY_FRAMES, 1, MAX_PHASE_FRAMES);
        final int decayFrames =
                requestedDecay == null ? TransientSimulationRequest.DEFAULT_DECAY_FRAMES : requestedDecay;
        final float amplitude = McpPhysicsDomain.boundedFloat(
                args,
                ARG_EXCITATION_AMPLITUDE,
                DEFAULT_EXCITATION_AMPLITUDE,
                MIN_EXCITATION_AMPLITUDE,
                MAX_EXCITATION_AMPLITUDE);
        final boolean applyToLive = McpPhysicsDomain.booleanArg(args, ARG_APPLY_TO_LIVE_OUTPUTS, false);
        final float maxSaturationRatio = McpPhysicsDomain.boundedFloat(
                args,
                ARG_MAX_SATURATION_TIME_RATIO,
                TransientSimulationRequest.DEFAULT_MAX_SATURATION_TIME_RATIO,
                MIN_SATURATION_RATIO,
                MAX_SATURATION_RATIO);
        final float maxResidualPercent = McpPhysicsDomain.boundedFloat(
                args,
                ARG_MAX_RESIDUAL_AFTER_2S_PERCENT,
                TransientSimulationRequest.DEFAULT_MAX_RESIDUAL_AFTER_2S_PERCENT,
                MIN_RESIDUAL_PERCENT,
                MAX_RESIDUAL_PERCENT);
        final boolean includeTrace = McpPhysicsDomain.booleanArg(args, ARG_INCLUDE_TRACE, false);
        final Integer requestedStride =
                McpPhysicsDomain.optionalInt(args, ARG_TRACE_SAMPLE_INTERVAL, 1, MAX_TRACE_SAMPLE_INTERVAL);
        final int traceSampleInterval =
                requestedStride == null ? TransientSimulationRequest.DEFAULT_TRACE_SAMPLE_INTERVAL : requestedStride;
        final Integer requestedMaxFrames = McpPhysicsDomain.optionalInt(
                args, ARG_MAX_TOTAL_FRAMES, 1, TransientSimulationRequest.HARD_MAX_TOTAL_FRAMES);
        final int maxTotalFrames =
                requestedMaxFrames == null ? TransientSimulationRequest.DEFAULT_MAX_TOTAL_FRAMES : requestedMaxFrames;
        final TransientSimulationRequest request = new TransientSimulationRequest(
                groupIds(args),
                mode,
                scenarios,
                warmupFrames,
                excitationFrames,
                decayFrames,
                amplitude,
                applyToLive,
                maxSaturationRatio,
                maxResidualPercent,
                includeTrace,
                traceSampleInterval,
                maxTotalFrames);
        final TransientSimulationResult result =
                execution.stage(() -> simulator().simulateTransientAsync(request));
        McpRequestRegistry.throwIfCancelled();
        final Map<String, Object> payload = linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, result.available()),
                entry(OUT_ACTION, action),
                entry("mode", mode),
                entry("effectiveFps", result.effectiveFps()),
                entry("totalSteps", result.totalSteps()),
                entry("passed", result.passed()),
                entry("violations", result.violations()),
                entry("channels", transientChannels(result.channels())),
                entry("releaseResponses", releaseResponses(result.releaseResponses())));
        if (McpDomainSupport.bytes(payload) > MAX_RESPONSE_BYTES) {
            return McpPhysicsDomain.failure(
                    "BUDGET_EXCEEDED", "Transient physics audit response exceeded 240 KiB byte budget");
        }
        return envelope(payload);
    }

    private Map<String, Object> adjustOutput(
            final String action, final OutputAdjustmentAction adjustment, final Map<String, Object> args) {
        final boolean simulateBefore = McpPhysicsDomain.booleanArg(args, ARG_SIMULATE_BEFORE_ADJUST, true);
        final float targetPercent = McpPhysicsDomain.boundedFloat(
                args, ARG_TARGET_PERCENT, DEFAULT_TARGET_PERCENT, MIN_TARGET_PERCENT, MAX_TARGET_PERCENT);
        final float maxScale =
                McpPhysicsDomain.boundedFloat(args, ARG_MAX_SCALE, DEFAULT_MAX_SCALE, MIN_MAX_SCALE, MAX_MAX_SCALE);
        final Boolean autoUpdate = McpPhysicsDomain.optionalBoolean(args, ARG_AUTO_UPDATE_MAX_OUTPUT);
        final OutputAdjustmentResult result = execution.ui(() -> simulator()
                .adjustOutputScale(new OutputAdjustmentRequest(
                        adjustment, groupIds(args), simulateBefore, targetPercent, maxScale, autoUpdate)));
        return envelope(linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, result.available()),
                entry(OUT_ACTION, action),
                entry(ARG_TARGET_PERCENT, (double) targetPercent),
                entry(ARG_MAX_SCALE, (double) maxScale),
                entry("outputs", McpPhysicsDomain.adjustedOutputs(result.outputs()))));
    }

    private Map<String, Object> exportJson(final String action, final Map<String, Object> args) {
        final boolean includeFps = McpPhysicsDomain.booleanArg(args, ARG_INCLUDE_FPS, true);
        final PhysicsSimulatorService.PhysicsJsonExportResult result =
                execution.ui(() -> simulator().exportPhysicsJson(includeFps));
        final Map<String, Object> output = linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, result.available()),
                entry(OUT_ACTION, action),
                entry(ARG_INCLUDE_FPS, includeFps),
                entry("warnings", result.warnings()));
        if (!result.available()) {
            return envelope(output);
        }
        final byte[] jsonBytes = result.jsonContent().getBytes(StandardCharsets.UTF_8);
        final String grantId = McpPhysicsDomain.optionalText(args, ARG_GRANT_ID, McpPhysicsDomain.MAX_ID_LENGTH, null);
        output.put("exportedBytes", jsonBytes.length);
        if (grantId != null) {
            if (!writeJsonPayload(grantId, jsonBytes)) {
                return McpPhysicsDomain.failure(
                        CODE_WRITE_FAILED, "The authorized physics JSON write did not complete");
            }
            output.put("written", true);
            output.put(ARG_GRANT_ID, grantId);
            return envelope(output);
        }
        if (jsonBytes.length > MAX_INLINE_JSON_CHARS) {
            throw new IllegalArgumentException(
                    "Exported physics JSON exceeds the inline budget; supply a WRITE json grantId");
        }
        output.put(ARG_JSON_CONTENT, result.jsonContent());
        return envelope(output);
    }

    private Map<String, Object> importJson(final String action, final Map<String, Object> args) {
        final byte[] jsonBytes = readJsonPayload(args);
        final PhysicsSimulatorService.PhysicsJsonImportResult result =
                execution.ui(() -> simulator().importPhysicsJson(jsonBytes));
        return envelope(linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, result.available()),
                entry(OUT_ACTION, action),
                entry("importedBytes", jsonBytes.length),
                entry("imported", result.imported()),
                entry("errors", result.errors()),
                entry("warnings", result.warnings()),
                entry("settingFps", result.settingFps())));
    }

    private Map<String, Object> window(final Map<String, Object> args) {
        final String action = McpPhysicsDomain.requiredText(args, ARG_ACTION, McpPhysicsDomain.MAX_ID_LENGTH);
        try {
            return switch (action) {
                case ACTION_READ_STATE ->
                    envelope(
                            windowPayload(action, execution.ui(() -> simulator().windowState())));
                case ACTION_OPEN -> envelope(windowPayload(action, simulator().openWindow()));
                case ACTION_CLOSE ->
                    envelope(linked(
                            entry("ok", true),
                            entry(OUT_ACTION, action),
                            entry("closed", execution.ui(() -> simulator().closeWindow()))));
                case ACTION_CONFIGURE ->
                    envelope(windowPayload(
                            action, execution.ui(() -> simulator().configureWindow(windowRequest(args)))));
                case ACTION_CURSOR_TRACKING_READ ->
                    envelope(
                            cursorPayload(action, execution.ui(() -> simulator().cursorTrackingSettings())));
                case ACTION_CURSOR_TRACKING_WRITE ->
                    envelope(cursorPayload(
                            action,
                            execution.ui(() -> simulator()
                                    .replaceCursorTrackingSettings(parseCursorBindings(args.get(ARG_BINDINGS))))));
                case ACTION_PLAYLISTS_READ ->
                    envelope(playlistPayload(
                            action, execution.ui(() -> simulator().playlists())));
                case ACTION_PLAYLISTS_MANAGE ->
                    envelope(playlistPayload(
                            action, execution.ui(() -> simulator().managePlaylists(playlistMutation(args)))));
                case ACTION_RANDOM_POSE_READ ->
                    envelope(randomPosePayload(
                            action, execution.ui(() -> simulator().randomPoseConfig())));
                case ACTION_RANDOM_POSE_WRITE ->
                    envelope(randomPosePayload(
                            action, execution.ui(() -> simulator().updateRandomPoseConfig(randomPoseUpdate(args)))));
                case ACTION_RANDOM_POSE_EXECUTE -> {
                    final Integer presetIndex =
                            McpPhysicsDomain.optionalInt(args, ARG_PRESET_INDEX, 0, MAX_RANDOM_POSE_PRESET_INDEX);
                    final List<String> randomized =
                            execution.ui(() -> simulator().executeRandomPose(presetIndex));
                    yield envelope(linked(
                            entry("ok", true),
                            entry(OUT_AVAILABLE, true),
                            entry(OUT_ACTION, action),
                            entry("randomizedParameters", randomized)));
                }
                default -> throw new IllegalArgumentException("action must be one of " + WINDOW_ACTIONS);
            };
        } catch (RuntimeException failure) {
            return McpPhysicsDomain.error(failure);
        }
    }

    private WindowControlRequest windowRequest(final Map<String, Object> args) {
        return new WindowControlRequest(
                McpPhysicsDomain.optionalBoolean(args, ARG_PHYSICS_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_CURSOR_TRACKING_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_AUTO_BLINK_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_BREATH_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_HIT_AREA_VISIBLE),
                McpPhysicsDomain.optionalBoolean(args, ARG_PHYSICS_LOG_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_ANGLE_INTERPOLATION_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_AUTO_UPDATE_MAX_OUTPUT),
                optionalTab(args.get(ARG_ACTIVE_TAB)),
                McpPhysicsDomain.optionalText(args, ARG_SELECTED_GROUP_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalInt(
                        args, ARG_CALCULATION_FPS, McpPhysicsDomain.MIN_FPS, McpPhysicsDomain.MAX_FPS),
                optionalPreviewMode(args.get(ARG_PREVIEW_MODE)),
                optionalPlaybackAction(args.get(ARG_PLAYBACK_ACTION)),
                McpPhysicsDomain.optionalBoolean(args, ARG_LOOP_ENABLED),
                McpPhysicsDomain.optionalBoolean(args, ARG_SHUFFLE_ENABLED),
                optionalFadeType(args.get(ARG_FADE_TYPE)),
                McpPhysicsDomain.optionalInt(args, ARG_FADE_DURATION_MS, MIN_FADE_DURATION_MS, MAX_FADE_DURATION_MS),
                McpPhysicsDomain.optionalInt(args, ARG_INTERVAL_MS, MIN_INTERVAL_MS, MAX_INTERVAL_MS),
                McpPhysicsDomain.optionalText(args, ARG_SELECTED_PLAYLIST_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_SELECTED_SCENE_ITEM, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.flag(args, ARG_TRIGGER_RANDOM_POSE),
                McpPhysicsDomain.flag(args, ARG_RESET_PARAMETERS),
                McpPhysicsDomain.flag(args, ARG_UNDO),
                McpPhysicsDomain.flag(args, ARG_REDO),
                McpPhysicsDomain.flag(args, ARG_COPY_OUTPUT_ROWS),
                McpPhysicsDomain.flag(args, ARG_PASTE_OUTPUT_ROWS));
    }

    private PlaylistMutationRequest playlistMutation(final Map<String, Object> args) {
        if (args.get(ARG_MUTATION) == null) {
            throw new IllegalArgumentException("playlists_manage requires a mutation");
        }
        final Integer itemIndex = McpPhysicsDomain.optionalInt(args, ARG_ITEM_INDEX, MIN_ITEM_INDEX, MAX_ITEM_INDEX);
        final Integer targetIndex =
                McpPhysicsDomain.optionalInt(args, ARG_TARGET_INDEX, MIN_ITEM_INDEX, MAX_ITEM_INDEX);
        final Float weight = args.containsKey(ARG_WEIGHT) && args.get(ARG_WEIGHT) != null
                ? Float.valueOf(McpPhysicsDomain.optionalFloat(args, ARG_WEIGHT, 1.0F))
                : null;
        return new PlaylistMutationRequest(
                parseMutation(args.get(ARG_MUTATION)),
                McpPhysicsDomain.optionalText(args, ARG_TARGET_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_NAME, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_NEW_NAME, McpPhysicsDomain.MAX_ID_LENGTH, null),
                McpPhysicsDomain.optionalText(args, ARG_ITEM_ID, McpPhysicsDomain.MAX_ID_LENGTH, null),
                itemIndex == null ? MIN_ITEM_INDEX : itemIndex,
                optionalBlendMode(args.get(ARG_BLEND_MODE)),
                weight,
                targetIndex == null ? MIN_ITEM_INDEX : targetIndex);
    }

    private RandomPoseUpdateRequest randomPoseUpdate(final Map<String, Object> args) {
        final Integer currentIndex =
                McpPhysicsDomain.optionalInt(args, ARG_CURRENT_INDEX, 0, MAX_RANDOM_POSE_PRESET_INDEX);
        final Integer presetIndex =
                McpPhysicsDomain.optionalInt(args, ARG_PRESET_INDEX, 0, MAX_RANDOM_POSE_PRESET_INDEX);
        final List<RandomPoseParameterEntry> parameters = parseRandomPoseParameters(args.get(ARG_PARAMETERS));
        final List<RandomPoseGroupEntry> groups = parseRandomPoseGroups(args.get(ARG_GROUPS));
        return new RandomPoseUpdateRequest(currentIndex, presetIndex, parameters, groups);
    }

    private List<String> groupIds(final Map<String, Object> args) {
        if (!args.containsKey(McpPhysicsDomain.ARG_GROUP_IDS) || args.get(McpPhysicsDomain.ARG_GROUP_IDS) == null) {
            return List.of();
        }
        return McpPhysicsDomain.parseIdList(args.get(McpPhysicsDomain.ARG_GROUP_IDS));
    }

    private static Map<String, Object> windowPayload(final String action, final SimulatorWindowState state) {
        return linked(entry("ok", true), entry(OUT_ACTION, action), entry("windowState", windowState(state)));
    }

    private static Map<String, Object> cursorPayload(final String action, final List<CursorTrackingBinding> bindings) {
        return linked(
                entry("ok", true),
                entry(OUT_AVAILABLE, true),
                entry(OUT_ACTION, action),
                entry("bindings", cursorBindings(bindings)));
    }

    private static Map<String, Object> playlistPayload(final String action, final PlaylistCatalog catalog) {
        return linked(entry("ok", true), entry(OUT_ACTION, action), entry(OUT_PLAYLISTS, playlists(catalog)));
    }

    private static Map<String, Object> randomPosePayload(final String action, final RandomPoseCatalog catalog) {
        return linked(entry("ok", true), entry(OUT_ACTION, action), entry("randomPose", randomPose(catalog)));
    }

    private byte[] readPayload(
            final Map<String, Object> args,
            final String inlineKey,
            final int maxChars,
            final String extension,
            final int maxBytes) {
        final String inline = McpPhysicsDomain.optionalText(args, inlineKey, maxChars, null);
        if (inline != null) {
            return inline.getBytes(StandardCharsets.UTF_8);
        }
        final String grantId = McpPhysicsDomain.optionalText(args, ARG_GRANT_ID, McpPhysicsDomain.MAX_ID_LENGTH, null);
        if (grantId == null) {
            throw new IllegalArgumentException("Supply " + inlineKey + " or a READ " + extension + " grantId");
        }
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease = grants.consume(session, grantId, UserFileMode.READ, extension)) {
            final UserFileReadResult<byte[]> read =
                    execution.stage(() -> userFiles.readBytesBounded(lease.handle(), maxBytes));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                throw new IllegalArgumentException("Failed to read the authorized " + extension + " payload");
            }
            return read.value().get();
        }
    }

    private byte[] readJsonPayload(final Map<String, Object> args) {
        final String inline = McpPhysicsDomain.optionalText(args, ARG_JSON_CONTENT, MAX_INLINE_JSON_CHARS, null);
        if (inline != null) {
            return inline.getBytes(StandardCharsets.UTF_8);
        }
        final String grantId = McpPhysicsDomain.optionalText(args, ARG_GRANT_ID, McpPhysicsDomain.MAX_ID_LENGTH, null);
        if (grantId == null) {
            throw new IllegalArgumentException("Supply jsonContent or a READ physics3.json grantId");
        }
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease =
                grants.consumeAllowedExtensions(session, grantId, UserFileMode.READ, JSON_EXTENSIONS)) {
            final UserFileReadResult<byte[]> read =
                    execution.stage(() -> userFiles.readBytesBounded(lease.handle(), MAX_JSON_BYTES));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                throw new IllegalArgumentException("Failed to read the authorized physics JSON payload");
            }
            return read.value().get();
        }
    }

    private boolean writePayload(final String grantId, final byte[] bytes, final String extension, final int maxBytes) {
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease = grants.consume(session, grantId, UserFileMode.WRITE, extension)) {
            final UserFileWriteResult write =
                    execution.stage(() -> userFiles.writeBytesAtomicBounded(lease.handle(), bytes, maxBytes));
            return write != null && write.written();
        }
    }

    private boolean writeJsonPayload(final String grantId, final byte[] bytes) {
        final String session = McpRequestRegistry.currentSessionId();
        try (McpFileGrantDomain.Lease lease =
                grants.consumeAllowedExtensions(session, grantId, UserFileMode.WRITE, JSON_EXTENSIONS)) {
            final UserFileWriteResult write =
                    execution.stage(() -> userFiles.writeBytesAtomicBounded(lease.handle(), bytes, MAX_JSON_BYTES));
            return write != null && write.written();
        }
    }

    static Map<String, Object> catalog(final PresetCatalog catalog) {
        return linked(
                entry(OUT_AVAILABLE, catalog.available()),
                entry(
                        "inputPresets",
                        catalog.inputPresets().stream()
                                .map(McpPhysicsSimulatorTools::presetMap)
                                .toList()),
                entry(
                        "pendulumPresets",
                        catalog.pendulumPresets().stream()
                                .map(McpPhysicsSimulatorTools::presetMap)
                                .toList()));
    }

    private static Map<String, Object> catalogPayload(final String action, final PresetCatalog catalog) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put(OUT_ACTION, action);
        output.putAll(catalog(catalog));
        return output;
    }

    private static Map<String, Object> presetMap(final PresetEntry preset) {
        return linked(
                entry("key", preset.key()),
                entry("name", preset.name()),
                entry("displayName", preset.displayName()),
                entry("aliasName", preset.aliasName()),
                entry("kind", wireName(preset.kind())),
                entry("builtIn", preset.builtIn()),
                entry("positionNormalization", rangeMap(preset.positionNormalization())),
                entry("angleNormalization", rangeMap(preset.angleNormalization())),
                entry(
                        "inputs",
                        preset.inputs().stream()
                                .map(input -> (Map<String, Object>) linked(
                                        entry("parameterId", input.parameterId()),
                                        entry("type", input.type()),
                                        entry("weight", (double) input.weight()),
                                        entry("reverse", input.reverse())))
                                .toList()),
                entry(
                        "vertices",
                        preset.vertices().stream()
                                .map(vertex -> (Map<String, Object>) linked(
                                        entry("index", vertex.index()),
                                        entry("x", (double) vertex.x()),
                                        entry("y", (double) vertex.y()),
                                        entry("mobility", (double) vertex.mobility()),
                                        entry("delay", (double) vertex.delay()),
                                        entry("acceleration", (double) vertex.acceleration()),
                                        entry("length", (double) vertex.length())))
                                .toList()));
    }

    private static Map<String, Object> rangeMap(final NormalizationRange range) {
        if (range == null) {
            return null;
        }
        return linked(
                entry("min", (double) range.min()),
                entry("default", (double) range.defaultValue()),
                entry("max", (double) range.max()));
    }

    static Map<String, Object> windowState(final SimulatorWindowState state) {
        return linked(
                entry(OUT_AVAILABLE, state.available()),
                entry("open", state.open()),
                entry("activeTab", wireName(state.activeTab())),
                entry("selectedGroupId", state.selectedGroupId()),
                entry("physicsEnabled", state.physicsEnabled()),
                entry("cursorTrackingEnabled", state.cursorTrackingEnabled()),
                entry("autoBlinkEnabled", state.autoBlinkEnabled()),
                entry("breathEnabled", state.breathEnabled()),
                entry("hitAreaVisible", state.hitAreaVisible()),
                entry("physicsLogEnabled", state.physicsLogEnabled()),
                entry("angleInterpolationEnabled", state.angleInterpolationEnabled()),
                entry("autoUpdateMaxOutput", state.autoUpdateMaxOutput()),
                entry("calculationFps", state.calculationFps()),
                entry("previewZoom", (double) state.previewZoom()),
                entry("previewMode", wireName(state.previewMode())),
                entry("playing", state.playing()),
                entry("loopEnabled", state.loopEnabled()),
                entry("shuffleEnabled", state.shuffleEnabled()),
                entry("fadeType", wireName(state.fadeType())),
                entry("fadeDurationMs", state.fadeDurationMs()),
                entry("intervalMs", state.intervalMs()),
                entry("selectedPlaylistId", state.selectedPlaylistId()),
                entry("selectedSceneItem", state.selectedSceneItem()));
    }

    static Map<String, Object> playlists(final PlaylistCatalog catalog) {
        return linked(
                entry(OUT_AVAILABLE, catalog.available()),
                entry("animationLinked", catalog.animationLinked()),
                entry("selectedPlaylistId", catalog.selectedPlaylistId()),
                entry("selectedSceneGroupId", catalog.selectedSceneGroupId()),
                entry(
                        "playlists",
                        catalog.playlists().stream()
                                .map(playlist -> (Map<String, Object>) linked(
                                        entry("id", playlist.id()),
                                        entry("name", playlist.name()),
                                        entry("items", items(playlist.items()))))
                                .toList()),
                entry(
                        "sceneGroups",
                        catalog.sceneGroups().stream()
                                .map(group -> (Map<String, Object>) linked(
                                        entry("id", group.id()),
                                        entry("name", group.name()),
                                        entry("items", items(group.items())),
                                        entry("blendItems", blendItems(group.blendItems()))))
                                .toList()));
    }

    private static List<Map<String, Object>> blendItems(final List<SceneGroupItemEntry> items) {
        return items.stream()
                .map(item -> (Map<String, Object>) linked(
                        entry("sceneId", item.sceneId()),
                        entry("sceneName", item.sceneName()),
                        entry("blendMode", wireName(item.blendMode())),
                        entry("weight", (double) item.weight()),
                        entry("durationSeconds", (double) item.durationSeconds())))
                .toList();
    }

    static Map<String, Object> randomPose(final RandomPoseCatalog catalog) {
        return linked(
                entry(OUT_AVAILABLE, catalog.available()),
                entry("currentIndex", catalog.currentIndex()),
                entry(
                        "presets",
                        catalog.presets().stream()
                                .map(McpPhysicsSimulatorTools::randomPosePreset)
                                .toList()));
    }

    private static Map<String, Object> randomPosePreset(final RandomPosePresetEntry preset) {
        return linked(
                entry("index", preset.index()),
                entry("scrollPosition", preset.scrollPosition()),
                entry(
                        "parameters",
                        preset.parameters().stream()
                                .map(p -> (Map<String, Object>)
                                        linked(entry("parameterId", p.parameterId()), entry("enabled", p.enabled())))
                                .toList()),
                entry(
                        "groups",
                        preset.groups().stream()
                                .map(g -> (Map<String, Object>)
                                        linked(entry("groupId", g.groupId()), entry("expanded", g.expanded())))
                                .toList()));
    }

    private static List<Map<String, Object>> items(final List<PlaylistItemEntry> items) {
        return items.stream()
                .map(item -> (Map<String, Object>) linked(
                        entry("id", item.id()),
                        entry("name", item.name()),
                        entry("kind", item.kind()),
                        entry("durationSeconds", (double) item.durationSeconds())))
                .toList();
    }

    static List<Map<String, Object>> cursorBindings(final List<CursorTrackingBinding> bindings) {
        return bindings.stream()
                .map(binding -> (Map<String, Object>) linked(
                        entry("parameterId", binding.parameterId()),
                        entry("axis", wireName(binding.axis())),
                        entry("weight", (double) binding.weight())))
                .toList();
    }

    private static List<Map<String, Object>> simulatedOutputs(final List<SimulatedOutputMetric> outputs) {
        return outputs.stream()
                .map(output -> (Map<String, Object>) linked(
                        entry("groupId", output.groupId()),
                        entry("parameterId", output.parameterId()),
                        entry("vertexIndex", output.vertexIndex()),
                        entry("type", output.type()),
                        entry("weight", (double) output.weight()),
                        entry("scale", (double) output.scale()),
                        entry("peakNegative", (double) output.peakNegative()),
                        entry("peakPositive", (double) output.peakPositive()),
                        entry("maxOutputPercent", (double) output.maxOutputPercent())))
                .toList();
    }

    private static List<String> parseScenarios(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_SCENARIOS) {
            throw new IllegalArgumentException("scenarios must be a list of at most " + MAX_SCENARIOS + " names");
        }
        final List<String> out = new ArrayList<>(list.size());
        for (Object item : list) {
            out.add(McpDomainSupport.text(item, McpPhysicsDomain.MAX_ID_LENGTH));
        }
        return List.copyOf(out);
    }

    private static List<Map<String, Object>> transientChannels(final List<TransientChannelMetric> channels) {
        return channels.stream()
                .map(channel -> {
                    final Map<String, Object> row = linked(
                            entry("scenario", channel.scenario()),
                            entry("groupId", channel.groupId()),
                            entry("parameterId", channel.parameterId()),
                            entry("vertexIndex", channel.vertexIndex()),
                            entry("type", channel.type()),
                            entry("weight", (double) channel.weight()),
                            entry("scale", (double) channel.scale()),
                            entry("peakNegative", (double) channel.peakNegative()),
                            entry("peakPositive", (double) channel.peakPositive()),
                            entry("peakRatio", (double) channel.peakRatio()),
                            entry("saturationTimeRatio", (double) channel.saturationTimeRatio()),
                            entry("residualAfter2sStop", (double) channel.residualAfter2sStop()),
                            entry("settleSeconds", (double) channel.settleSeconds()),
                            entry("lastSecondSpan", (double) channel.lastSecondSpan()),
                            entry("saturationPassed", channel.saturationPassed()),
                            entry("residualPassed", channel.residualPassed()));
                    if (!channel.sampledTrace().isEmpty()) {
                        row.put(
                                "sampledTrace",
                                channel.sampledTrace().stream()
                                        .map(Float::doubleValue)
                                        .toList());
                    }
                    return row;
                })
                .toList();
    }

    private static List<Map<String, Object>> releaseResponses(final List<ReleaseResponseMetric> responses) {
        return responses.stream()
                .map(metric -> {
                    final Map<String, Object> row = linked(
                            entry("scenario", metric.scenario()),
                            entry("rampFrames", metric.rampFrames()),
                            entry("groupId", metric.groupId()),
                            entry("inputParameterId", metric.inputParameterId()),
                            entry("maxRootStep", (double) metric.maxRootStep()),
                            entry("maxTipStep", (double) metric.maxTipStep()),
                            entry("mirroredTipSpan", (double) metric.mirroredTipSpan()),
                            entry("halfMirrorError", (double) metric.halfMirrorError()),
                            entry("lastSecondSpan", (double) metric.lastSecondSpan()),
                            entry("settleSeconds", (double) metric.settleSeconds()));
                    if (!metric.sampledPositiveTrace().isEmpty()) {
                        row.put(
                                "sampledPositiveTrace",
                                metric.sampledPositiveTrace().stream()
                                        .map(Float::doubleValue)
                                        .toList());
                    }
                    if (!metric.sampledNegativeTrace().isEmpty()) {
                        row.put(
                                "sampledNegativeTrace",
                                metric.sampledNegativeTrace().stream()
                                        .map(Float::doubleValue)
                                        .toList());
                    }
                    return row;
                })
                .toList();
    }

    /**
     * Parses moving pendulum segments for a preset definition.
     *
     * <p>Cubism stores only moving segments (index 1 and higher) inside pendulum presets, so every
     * authored item must resolve to a positive segment length without zeroing the first entry.</p>
     */
    static List<PendulumPresetVertex> parsePresetVertices(final Object raw) {
        if (!(raw instanceof List<?> list)
                || list.size() < MIN_PRESET_VERTICES
                || list.size() > McpPhysicsDomain.MAX_VERTICES) {
            throw new IllegalArgumentException("vertices must contain " + MIN_PRESET_VERTICES + ".."
                    + McpPhysicsDomain.MAX_VERTICES + " moving pendulum segments");
        }
        final List<PendulumPresetVertex> out = new ArrayList<>(list.size());
        float previousRawX = McpPhysicsDomain.DEFAULT_ZERO;
        float previousRawY = McpPhysicsDomain.DEFAULT_ZERO;
        float previousY = McpPhysicsDomain.DEFAULT_ZERO;
        for (int position = 0; position < list.size(); position++) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(list.get(position), "vertex");
            final Integer explicitIndex =
                    McpPhysicsDomain.optionalInt(map, "index", MIN_PRESET_VERTICES, McpPhysicsDomain.MAX_VERTICES);
            final int segmentIndex = explicitIndex == null ? position + 1 : explicitIndex;
            final float rawX = McpPhysicsDomain.optionalFloat(map, "x", McpPhysicsDomain.DEFAULT_ZERO);
            final boolean hasY = map.containsKey("y") && map.get("y") != null;
            final float rawY = hasY ? McpPhysicsDomain.optionalFloat(map, "y", previousRawY) : previousRawY;
            float length = McpPhysicsDomain.optionalFloat(
                    map, "length", McpPhysicsDomain.optionalFloat(map, "radius", McpPhysicsDomain.DEFAULT_ZERO));
            if (length <= MIN_PRESET_SEGMENT_LENGTH) {
                final float derived = (float) Math.hypot(rawX - previousRawX, rawY - previousRawY);
                if (derived > MIN_PRESET_SEGMENT_LENGTH) {
                    length = derived;
                } else {
                    throw new IllegalArgumentException("Preset pendulum segment " + segmentIndex
                            + " requires length > 0; set length, radius, or non-zero (x, y) deltas.");
                }
            }
            final float y = hasY ? rawY : previousY + length;
            out.add(new PendulumPresetVertex(
                    segmentIndex,
                    rawX,
                    y,
                    McpPhysicsDomain.optionalFloat(map, "mobility", McpPhysicsDomain.DEFAULT_MOBILITY),
                    McpPhysicsDomain.optionalFloat(map, "delay", McpPhysicsDomain.DEFAULT_DELAY),
                    McpPhysicsDomain.optionalFloat(map, "acceleration", McpPhysicsDomain.DEFAULT_ACCELERATION),
                    length));
            previousRawX = rawX;
            previousRawY = rawY;
            previousY = y;
        }
        return List.copyOf(out);
    }

    private static List<CursorTrackingBinding> parseCursorBindings(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_CURSOR_BINDINGS) {
            throw new IllegalArgumentException(
                    "bindings must be a list of at most " + MAX_CURSOR_BINDINGS + " cursor bindings");
        }
        final List<CursorTrackingBinding> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(item, "binding");
            out.add(new CursorTrackingBinding(
                    McpPhysicsDomain.requiredText(map, "parameterId", McpPhysicsDomain.MAX_ID_LENGTH),
                    parseAxis(map.get("axis")),
                    McpPhysicsDomain.optionalFloat(map, "weight", DEFAULT_CURSOR_WEIGHT)));
        }
        return List.copyOf(out);
    }

    private static PresetEntry findPreset(final PresetCatalog catalog, final PresetKind kind, final String name) {
        final String wanted = name.toLowerCase(Locale.ROOT);
        final List<PresetEntry> candidates = new ArrayList<>();
        if (kind == null || kind == PresetKind.INPUT) {
            candidates.addAll(catalog.inputPresets());
        }
        if (kind == null || kind == PresetKind.PHYSICS_MODEL) {
            candidates.addAll(catalog.pendulumPresets());
        }
        for (PresetEntry preset : candidates) {
            if (McpPhysicsDomain.PresetLookup.matchesPreset(preset, wanted)) {
                return preset;
            }
        }
        return null;
    }

    private static PresetKind parseKind(final Object raw) {
        if (raw == null) {
            throw new IllegalArgumentException("kind is required (input or physics_model)");
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case KIND_INPUT -> PresetKind.INPUT;
            case KIND_PHYSICS_MODEL, KIND_PENDULUM -> PresetKind.PHYSICS_MODEL;
            default -> throw new IllegalArgumentException("kind must be input or physics_model");
        };
    }

    private static PresetKind optionalKind(final Object raw) {
        return raw == null ? null : parseKind(raw);
    }

    private static CursorAxis parseAxis(final Object raw) {
        if (raw == null) {
            return CursorAxis.NONE;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case AXIS_X -> CursorAxis.X;
            case AXIS_Y -> CursorAxis.Y;
            case AXIS_X_REVERSED -> CursorAxis.X_REVERSED;
            case AXIS_Y_REVERSED -> CursorAxis.Y_REVERSED;
            case AXIS_NONE -> CursorAxis.NONE;
            default -> throw new IllegalArgumentException("axis must be x, y, x_reversed, y_reversed, or none");
        };
    }

    private static SimulatorTab optionalTab(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case TAB_PHYSICS -> SimulatorTab.PHYSICS;
            case TAB_PLAYLIST -> SimulatorTab.PLAYLIST;
            default -> throw new IllegalArgumentException("activeTab must be physics or playlist");
        };
    }

    private static PreviewMode optionalPreviewMode(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case PREVIEW_MODE_A -> PreviewMode.MODE_A;
            case PREVIEW_MODE_B -> PreviewMode.MODE_B;
            case PREVIEW_MODE_POSE -> PreviewMode.POSE_ADJUST;
            default -> throw new IllegalArgumentException("previewMode must be mode_a, mode_b, or pose_adjust");
        };
    }

    private static PlaybackAction optionalPlaybackAction(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case PLAYBACK_NONE -> PlaybackAction.NONE;
            case PLAYBACK_PLAY -> PlaybackAction.PLAY;
            case PLAYBACK_STOP -> PlaybackAction.STOP;
            case PLAYBACK_TOGGLE -> PlaybackAction.TOGGLE_PLAY;
            case PLAYBACK_NEXT -> PlaybackAction.NEXT;
            default ->
                throw new IllegalArgumentException("playbackAction must be none, play, stop, toggle_play, or next");
        };
    }

    private static FadeType optionalFadeType(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case FADE_NONE -> FadeType.NONE;
            case FADE_LINEAR -> FadeType.LINEAR;
            case FADE_EASE -> FadeType.EASE;
            default -> throw new IllegalArgumentException("fadeType must be none, linear, or ease");
        };
    }

    private static List<RandomPoseParameterEntry> parseRandomPoseParameters(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_RANDOM_POSE_ENTRIES) {
            throw new IllegalArgumentException(
                    "parameters must be a list of at most " + MAX_RANDOM_POSE_ENTRIES + " entries");
        }
        final List<RandomPoseParameterEntry> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(item, "parameter");
            out.add(new RandomPoseParameterEntry(
                    McpPhysicsDomain.requiredText(map, "parameterId", McpPhysicsDomain.MAX_ID_LENGTH),
                    McpPhysicsDomain.booleanArg(map, "enabled", true)));
        }
        return List.copyOf(out);
    }

    private static List<RandomPoseGroupEntry> parseRandomPoseGroups(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_RANDOM_POSE_ENTRIES) {
            throw new IllegalArgumentException(
                    "groups must be a list of at most " + MAX_RANDOM_POSE_ENTRIES + " entries");
        }
        final List<RandomPoseGroupEntry> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = McpPhysicsDomain.mapOf(item, "group");
            out.add(new RandomPoseGroupEntry(
                    McpPhysicsDomain.requiredText(map, "groupId", McpPhysicsDomain.MAX_ID_LENGTH),
                    McpPhysicsDomain.booleanArg(map, "expanded", false)));
        }
        return List.copyOf(out);
    }

    private static SceneGroupBlendMode optionalBlendMode(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case BLEND_OVERWRITE -> SceneGroupBlendMode.OVERWRITE;
            case BLEND_ADDITIVE -> SceneGroupBlendMode.ADDITIVE;
            default -> throw new IllegalArgumentException("blendMode must be overwrite or additive");
        };
    }

    private static PlaylistMutationAction parseMutation(final Object raw) {
        final String text =
                McpDomainSupport.text(raw, McpPhysicsDomain.MAX_ID_LENGTH).toLowerCase(Locale.ROOT);
        return switch (text) {
            case MUTATION_CREATE_PLAYLIST -> PlaylistMutationAction.CREATE_PLAYLIST;
            case MUTATION_RENAME_PLAYLIST -> PlaylistMutationAction.RENAME_PLAYLIST;
            case MUTATION_DUPLICATE_PLAYLIST -> PlaylistMutationAction.DUPLICATE_PLAYLIST;
            case MUTATION_DELETE_PLAYLIST -> PlaylistMutationAction.DELETE_PLAYLIST;
            case MUTATION_SELECT_PLAYLIST -> PlaylistMutationAction.SELECT_PLAYLIST;
            case MUTATION_CREATE_SCENE_GROUP -> PlaylistMutationAction.CREATE_SCENE_GROUP;
            case MUTATION_RENAME_SCENE_GROUP -> PlaylistMutationAction.RENAME_SCENE_GROUP;
            case MUTATION_DUPLICATE_SCENE_GROUP -> PlaylistMutationAction.DUPLICATE_SCENE_GROUP;
            case MUTATION_DELETE_SCENE_GROUP -> PlaylistMutationAction.DELETE_SCENE_GROUP;
            case MUTATION_SELECT_SCENE_GROUP -> PlaylistMutationAction.SELECT_SCENE_GROUP;
            case MUTATION_ADD_PLAYLIST_ITEM -> PlaylistMutationAction.ADD_PLAYLIST_ITEM;
            case MUTATION_REMOVE_PLAYLIST_ITEM -> PlaylistMutationAction.REMOVE_PLAYLIST_ITEM;
            case MUTATION_REORDER_PLAYLIST_ITEM -> PlaylistMutationAction.REORDER_PLAYLIST_ITEM;
            case MUTATION_ADD_SCENE_GROUP_ITEM -> PlaylistMutationAction.ADD_SCENE_GROUP_ITEM;
            case MUTATION_UPDATE_SCENE_GROUP_ITEM -> PlaylistMutationAction.UPDATE_SCENE_GROUP_ITEM;
            case MUTATION_REMOVE_SCENE_GROUP_ITEM -> PlaylistMutationAction.REMOVE_SCENE_GROUP_ITEM;
            case MUTATION_REORDER_SCENE_GROUP_ITEM -> PlaylistMutationAction.REORDER_SCENE_GROUP_ITEM;
            default -> throw new IllegalArgumentException("mutation must be one of " + PLAYLIST_MUTATIONS);
        };
    }

    private static String wireName(final Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static Map<String, Object> definition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final boolean idempotent) {
        return McpPhysicsDomain.toolDefinition(name, title, description, inputSchema, false, idempotent);
    }

    private static Map<String, Object> presetsInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(PRESET_ACTIONS)),
                        entry(ARG_KIND, enumSchema(PRESET_KINDS)),
                        entry(ARG_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_NEW_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_OVERWRITE, booleanSchema()),
                        entry(McpPhysicsDomain.ARG_NORMALIZATION, McpPhysicsDomain.normalizationSchema()),
                        entry(
                                McpPhysicsDomain.ARG_INPUTS,
                                boundedArray(McpPhysicsDomain.inputBindingSchema(), McpPhysicsDomain.MAX_BINDINGS)),
                        entry(
                                McpPhysicsDomain.ARG_VERTICES,
                                array(presetVertexSchema(), MIN_PRESET_VERTICES, McpPhysicsDomain.MAX_VERTICES)),
                        entry(McpPhysicsDomain.ARG_GROUP_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_GROUP_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(McpPhysicsDomain.ARG_INPUT_PRESET, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(McpPhysicsDomain.ARG_PENDULUM_PRESET, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_CREATE_IF_MISSING, booleanSchema()),
                        entry(ARG_GRANT_ID, id()),
                        entry(ARG_XML_CONTENT, text(MAX_INLINE_XML_CHARS))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> simulateInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(SIMULATE_ACTIONS)),
                        entry(
                                McpPhysicsDomain.ARG_GROUP_IDS,
                                boundedArray(text(McpPhysicsDomain.MAX_ID_LENGTH), McpPhysicsDomain.MAX_GROUPS)),
                        entry(ARG_STEPS_PER_SWEEP, integer(MIN_STEPS_PER_SWEEP, MAX_STEPS_PER_SWEEP)),
                        entry(
                                ARG_EXCITATION_AMPLITUDE,
                                Map.of(
                                        "type",
                                        "number",
                                        "minimum",
                                        MIN_EXCITATION_AMPLITUDE,
                                        "maximum",
                                        MAX_EXCITATION_AMPLITUDE)),
                        entry(ARG_APPLY_TO_LIVE_OUTPUTS, booleanSchema()),
                        entry(ARG_SIMULATE_BEFORE_ADJUST, booleanSchema()),
                        entry(
                                ARG_TARGET_PERCENT,
                                Map.of("type", "number", "minimum", MIN_TARGET_PERCENT, "maximum", MAX_TARGET_PERCENT)),
                        entry(
                                ARG_MAX_SCALE,
                                Map.of("type", "number", "minimum", MIN_MAX_SCALE, "maximum", MAX_MAX_SCALE)),
                        entry(ARG_AUTO_UPDATE_MAX_OUTPUT, booleanSchema()),
                        entry(ARG_INCLUDE_FPS, booleanSchema()),
                        entry(ARG_JSON_CONTENT, text(MAX_INLINE_JSON_CHARS)),
                        entry(ARG_GRANT_ID, id()),
                        entry(ARG_SCENARIOS, boundedArray(text(McpPhysicsDomain.MAX_ID_LENGTH), MAX_SCENARIOS)),
                        entry(ARG_WARMUP_FRAMES, integer(0, MAX_WARMUP_FRAMES)),
                        entry(ARG_EXCITATION_FRAMES, integer(1, MAX_PHASE_FRAMES)),
                        entry(ARG_DECAY_FRAMES, integer(1, MAX_PHASE_FRAMES)),
                        entry(
                                ARG_MAX_SATURATION_TIME_RATIO,
                                Map.of(
                                        "type",
                                        "number",
                                        "minimum",
                                        MIN_SATURATION_RATIO,
                                        "maximum",
                                        MAX_SATURATION_RATIO)),
                        entry(
                                ARG_MAX_RESIDUAL_AFTER_2S_PERCENT,
                                Map.of(
                                        "type",
                                        "number",
                                        "minimum",
                                        MIN_RESIDUAL_PERCENT,
                                        "maximum",
                                        MAX_RESIDUAL_PERCENT)),
                        entry(ARG_INCLUDE_TRACE, booleanSchema()),
                        entry(ARG_TRACE_SAMPLE_INTERVAL, integer(1, MAX_TRACE_SAMPLE_INTERVAL)),
                        entry(ARG_MAX_TOTAL_FRAMES, integer(1, TransientSimulationRequest.HARD_MAX_TOTAL_FRAMES))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> windowInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(WINDOW_ACTIONS)),
                        entry(ARG_PHYSICS_ENABLED, booleanSchema()),
                        entry(ARG_CURSOR_TRACKING_ENABLED, booleanSchema()),
                        entry(ARG_AUTO_BLINK_ENABLED, booleanSchema()),
                        entry(ARG_BREATH_ENABLED, booleanSchema()),
                        entry(ARG_HIT_AREA_VISIBLE, booleanSchema()),
                        entry(ARG_PHYSICS_LOG_ENABLED, booleanSchema()),
                        entry(ARG_ANGLE_INTERPOLATION_ENABLED, booleanSchema()),
                        entry(ARG_AUTO_UPDATE_MAX_OUTPUT, booleanSchema()),
                        entry(ARG_ACTIVE_TAB, enumSchema(SIMULATOR_TABS)),
                        entry(ARG_SELECTED_GROUP_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_CALCULATION_FPS, integer(McpPhysicsDomain.MIN_FPS, McpPhysicsDomain.MAX_FPS)),
                        entry(ARG_PREVIEW_MODE, enumSchema(PREVIEW_MODES)),
                        entry(ARG_PLAYBACK_ACTION, enumSchema(PLAYBACK_ACTIONS)),
                        entry(ARG_LOOP_ENABLED, booleanSchema()),
                        entry(ARG_SHUFFLE_ENABLED, booleanSchema()),
                        entry(ARG_FADE_TYPE, enumSchema(FADE_TYPES)),
                        entry(ARG_FADE_DURATION_MS, integer(MIN_FADE_DURATION_MS, MAX_FADE_DURATION_MS)),
                        entry(ARG_INTERVAL_MS, integer(MIN_INTERVAL_MS, MAX_INTERVAL_MS)),
                        entry(ARG_SELECTED_PLAYLIST_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_SELECTED_SCENE_ITEM, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_TRIGGER_RANDOM_POSE, booleanSchema()),
                        entry(ARG_RESET_PARAMETERS, booleanSchema()),
                        entry(ARG_UNDO, booleanSchema()),
                        entry(ARG_REDO, booleanSchema()),
                        entry(ARG_COPY_OUTPUT_ROWS, booleanSchema()),
                        entry(ARG_PASTE_OUTPUT_ROWS, booleanSchema()),
                        entry(ARG_BINDINGS, boundedArray(cursorBindingSchema(), MAX_CURSOR_BINDINGS)),
                        entry(ARG_MUTATION, enumSchema(PLAYLIST_MUTATIONS)),
                        entry(ARG_TARGET_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_NEW_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_ITEM_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_ITEM_INDEX, integer(MIN_ITEM_INDEX, MAX_ITEM_INDEX)),
                        entry(ARG_BLEND_MODE, enumSchema(BLEND_MODES)),
                        entry(ARG_WEIGHT, numberSchema()),
                        entry(ARG_TARGET_INDEX, integer(MIN_ITEM_INDEX, MAX_ITEM_INDEX)),
                        entry(ARG_CURRENT_INDEX, integer(0, MAX_RANDOM_POSE_PRESET_INDEX)),
                        entry(ARG_PRESET_INDEX, integer(0, MAX_RANDOM_POSE_PRESET_INDEX)),
                        entry(ARG_PARAMETERS, boundedArray(randomPoseParameterSchema(), MAX_RANDOM_POSE_ENTRIES)),
                        entry(ARG_GROUPS, boundedArray(randomPoseGroupSchema(), MAX_RANDOM_POSE_ENTRIES))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> randomPoseParameterSchema() {
        return object(
                properties(
                        entry("parameterId", text(McpPhysicsDomain.MAX_ID_LENGTH)), entry("enabled", booleanSchema())),
                List.of("parameterId"));
    }

    private static Map<String, Object> randomPoseGroupSchema() {
        return object(
                properties(entry("groupId", text(McpPhysicsDomain.MAX_ID_LENGTH)), entry("expanded", booleanSchema())),
                List.of("groupId"));
    }

    private static Map<String, Object> presetVertexSchema() {
        return object(
                properties(
                        entry("index", integer(MIN_PRESET_VERTICES, McpPhysicsDomain.MAX_VERTICES)),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("length", Map.of("type", "number", "minimum", 0)),
                        entry("radius", Map.of("type", "number", "minimum", 0))),
                List.of());
    }

    private static Map<String, Object> cursorBindingSchema() {
        return object(
                properties(
                        entry("parameterId", text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry("axis", enumSchema(CURSOR_AXES)),
                        entry("weight", numberSchema())),
                List.of("parameterId"));
    }
}
