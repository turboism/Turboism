package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsSimulatorCodec.*;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsSimulatorSchemas.*;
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
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.CursorTrackingBinding;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.InputPresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.NormalizationRange;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PendulumPresetVertex;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PlaylistCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.RandomPoseCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulationRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulationResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.SimulatorWindowState;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.TransientSimulationRequest;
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

    static final String ARG_ACTION = "action";
    static final String ARG_KIND = "kind";
    static final String ARG_NAME = "name";
    static final String ARG_NEW_NAME = "newName";
    static final String ARG_OVERWRITE = "overwrite";
    static final String ARG_GROUP_NAME = "groupName";
    static final String ARG_CREATE_IF_MISSING = "createIfMissing";
    static final String ARG_GRANT_ID = "grantId";
    static final String ARG_XML_CONTENT = "xmlContent";
    static final String ARG_JSON_CONTENT = "jsonContent";
    static final String ARG_STEPS_PER_SWEEP = "stepsPerSweep";
    static final String ARG_EXCITATION_AMPLITUDE = "excitationAmplitude";
    static final String ARG_APPLY_TO_LIVE_OUTPUTS = "applyToLiveOutputs";
    static final String ARG_SCENARIOS = "scenarios";
    static final String ARG_WARMUP_FRAMES = "warmupFrames";
    static final String ARG_EXCITATION_FRAMES = "excitationFrames";
    static final String ARG_DECAY_FRAMES = "decayFrames";
    static final String ARG_MAX_SATURATION_TIME_RATIO = "maxSaturationTimeRatio";
    static final String ARG_MAX_RESIDUAL_AFTER_2S_PERCENT = "maxResidualAfter2sPercent";
    static final String ARG_INCLUDE_TRACE = "includeTrace";
    static final String ARG_TRACE_SAMPLE_INTERVAL = "traceSampleInterval";
    static final String ARG_MAX_TOTAL_FRAMES = "maxTotalFrames";
    static final String ARG_SIMULATE_BEFORE_ADJUST = "simulateBeforeAdjust";
    static final String ARG_TARGET_PERCENT = "targetPercent";
    static final String ARG_MAX_SCALE = "maxScale";
    static final String ARG_AUTO_UPDATE_MAX_OUTPUT = "autoUpdateMaxOutput";
    static final String ARG_INCLUDE_FPS = "includeFps";
    static final String ARG_PHYSICS_ENABLED = "physicsEnabled";
    static final String ARG_CURSOR_TRACKING_ENABLED = "cursorTrackingEnabled";
    static final String ARG_AUTO_BLINK_ENABLED = "autoBlinkEnabled";
    static final String ARG_BREATH_ENABLED = "breathEnabled";
    static final String ARG_HIT_AREA_VISIBLE = "hitAreaVisible";
    static final String ARG_PHYSICS_LOG_ENABLED = "physicsLogEnabled";
    static final String ARG_ANGLE_INTERPOLATION_ENABLED = "angleInterpolationEnabled";
    static final String ARG_ACTIVE_TAB = "activeTab";
    static final String ARG_SELECTED_GROUP_ID = "selectedGroupId";
    static final String ARG_CALCULATION_FPS = "calculationFps";
    static final String ARG_PREVIEW_MODE = "previewMode";
    static final String ARG_PLAYBACK_ACTION = "playbackAction";
    static final String ARG_LOOP_ENABLED = "loopEnabled";
    static final String ARG_SHUFFLE_ENABLED = "shuffleEnabled";
    static final String ARG_FADE_TYPE = "fadeType";
    static final String ARG_FADE_DURATION_MS = "fadeDurationMs";
    static final String ARG_INTERVAL_MS = "intervalMs";
    static final String ARG_SELECTED_PLAYLIST_ID = "selectedPlaylistId";
    static final String ARG_SELECTED_SCENE_ITEM = "selectedSceneItem";
    static final String ARG_TRIGGER_RANDOM_POSE = "triggerRandomPose";
    static final String ARG_RESET_PARAMETERS = "resetParametersToDefault";
    static final String ARG_UNDO = "undo";
    static final String ARG_REDO = "redo";
    static final String ARG_COPY_OUTPUT_ROWS = "copyOutputRows";
    static final String ARG_PASTE_OUTPUT_ROWS = "pasteOutputRows";
    static final String ARG_BINDINGS = "bindings";
    static final String ARG_MUTATION = "mutation";
    static final String ARG_TARGET_ID = "targetId";
    static final String ARG_ITEM_ID = "itemId";
    static final String ARG_ITEM_INDEX = "itemIndex";
    static final String ARG_BLEND_MODE = "blendMode";
    static final String ARG_WEIGHT = "weight";
    static final String ARG_TARGET_INDEX = "targetIndex";
    static final String ARG_CURRENT_INDEX = "currentIndex";
    static final String ARG_PRESET_INDEX = "presetIndex";
    static final String ARG_PARAMETERS = "parameters";
    static final String ARG_GROUPS = "groups";

    static final String ACTION_LIST = "list";
    static final String ACTION_GET = "get";
    static final String ACTION_CREATE = "create";
    static final String ACTION_UPDATE = "update";
    static final String ACTION_RENAME = "rename";
    static final String ACTION_DELETE = "delete";
    static final String ACTION_APPLY = "apply";
    static final String ACTION_RESET_INPUT = "reset_input";
    static final String ACTION_RESET_PENDULUM = "reset_pendulum";
    static final String ACTION_IMPORT_XML = "import_xml";
    static final String ACTION_EXPORT_XML = "export_xml";
    static final String ACTION_SIMULATE = "simulate";
    static final String ACTION_AUDIT_TRANSIENT = "audit_transient";
    static final String ACTION_AUDIT_RELEASE_RESPONSE = "audit_release_response";
    static final String ACTION_BOOST_OUTPUT = "boost_output";
    static final String ACTION_REDUCE_OUTPUT = "reduce_output";
    static final String ACTION_FIT_OUTPUT = "fit_output";
    static final String ACTION_RESET_OUTPUT_SCALE = "reset_output_scale";
    static final String ACTION_RESET_MAX_OUTPUT = "reset_max_output";
    static final String ACTION_EXPORT_JSON = "export_json";
    static final String ACTION_IMPORT_JSON = "import_json";
    static final String ACTION_READ_STATE = "read_state";
    static final String ACTION_OPEN = "open";
    static final String ACTION_CLOSE = "close";
    static final String ACTION_CONFIGURE = "configure";
    static final String ACTION_CURSOR_TRACKING_READ = "cursor_tracking_read";
    static final String ACTION_CURSOR_TRACKING_WRITE = "cursor_tracking_write";
    static final String ACTION_PLAYLISTS_READ = "playlists_read";
    static final String ACTION_PLAYLISTS_MANAGE = "playlists_manage";
    static final String ACTION_RANDOM_POSE_READ = "random_pose_read";
    static final String ACTION_RANDOM_POSE_WRITE = "random_pose_write";
    static final String ACTION_RANDOM_POSE_EXECUTE = "random_pose_execute";

    static final List<String> PRESET_ACTIONS = List.of(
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
    static final List<String> SIMULATE_ACTIONS = List.of(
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
    static final List<String> WINDOW_ACTIONS = List.of(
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

    static final String KIND_INPUT = "input";
    static final String KIND_PHYSICS_MODEL = "physics_model";
    static final String KIND_PENDULUM = "pendulum";
    static final List<String> PRESET_KINDS = List.of(KIND_INPUT, KIND_PHYSICS_MODEL, KIND_PENDULUM);

    static final String AXIS_X = "x";
    static final String AXIS_Y = "y";
    static final String AXIS_X_REVERSED = "x_reversed";
    static final String AXIS_Y_REVERSED = "y_reversed";
    static final String AXIS_NONE = "none";
    static final List<String> CURSOR_AXES = List.of(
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
    static final int MIN_PRESET_VERTICES = 1;
    static final float MIN_PRESET_SEGMENT_LENGTH = 1.0E-4F;

    static final String TAB_PHYSICS = "physics";
    static final String TAB_PLAYLIST = "playlist";
    static final List<String> SIMULATOR_TABS = List.of(TAB_PHYSICS, TAB_PLAYLIST);

    static final String PREVIEW_MODE_A = "mode_a";
    static final String PREVIEW_MODE_B = "mode_b";
    static final String PREVIEW_MODE_POSE = "pose_adjust";
    static final List<String> PREVIEW_MODES = List.of(PREVIEW_MODE_A, PREVIEW_MODE_B, PREVIEW_MODE_POSE);

    static final String PLAYBACK_NONE = "none";
    static final String PLAYBACK_PLAY = "play";
    static final String PLAYBACK_STOP = "stop";
    static final String PLAYBACK_TOGGLE = "toggle_play";
    static final String PLAYBACK_NEXT = "next";
    static final List<String> PLAYBACK_ACTIONS =
            List.of(PLAYBACK_NONE, PLAYBACK_PLAY, PLAYBACK_STOP, PLAYBACK_TOGGLE, PLAYBACK_NEXT);

    static final String FADE_NONE = "none";
    static final String FADE_LINEAR = "linear";
    static final String FADE_EASE = "ease";
    static final List<String> FADE_TYPES = List.of(FADE_NONE, FADE_LINEAR, FADE_EASE);

    static final String MUTATION_CREATE_PLAYLIST = "create_playlist";
    static final String MUTATION_RENAME_PLAYLIST = "rename_playlist";
    static final String MUTATION_DUPLICATE_PLAYLIST = "duplicate_playlist";
    static final String MUTATION_DELETE_PLAYLIST = "delete_playlist";
    static final String MUTATION_SELECT_PLAYLIST = "select_playlist";
    static final String MUTATION_CREATE_SCENE_GROUP = "create_scene_group";
    static final String MUTATION_RENAME_SCENE_GROUP = "rename_scene_group";
    static final String MUTATION_DUPLICATE_SCENE_GROUP = "duplicate_scene_group";
    static final String MUTATION_DELETE_SCENE_GROUP = "delete_scene_group";
    static final String MUTATION_SELECT_SCENE_GROUP = "select_scene_group";
    static final String MUTATION_ADD_PLAYLIST_ITEM = "add_playlist_item";
    static final String MUTATION_REMOVE_PLAYLIST_ITEM = "remove_playlist_item";
    static final String MUTATION_REORDER_PLAYLIST_ITEM = "reorder_playlist_item";
    static final String MUTATION_ADD_SCENE_GROUP_ITEM = "add_scene_group_item";
    static final String MUTATION_UPDATE_SCENE_GROUP_ITEM = "update_scene_group_item";
    static final String MUTATION_REMOVE_SCENE_GROUP_ITEM = "remove_scene_group_item";
    static final String MUTATION_REORDER_SCENE_GROUP_ITEM = "reorder_scene_group_item";
    static final List<String> PLAYLIST_MUTATIONS = List.of(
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

    static final String BLEND_OVERWRITE = "overwrite";
    static final String BLEND_ADDITIVE = "additive";
    static final List<String> BLEND_MODES = List.of(BLEND_OVERWRITE, BLEND_ADDITIVE);
    static final int MAX_RANDOM_POSE_PRESET_INDEX = 64;
    static final int MAX_RANDOM_POSE_ENTRIES = 1024;

    static final int MIN_STEPS_PER_SWEEP = 10;
    static final int MAX_STEPS_PER_SWEEP = 1200;
    static final int DEFAULT_STEPS_PER_SWEEP = 120;
    static final float MIN_EXCITATION_AMPLITUDE = 0.05F;
    static final float MAX_EXCITATION_AMPLITUDE = 2.0F;
    static final float DEFAULT_EXCITATION_AMPLITUDE = 1.0F;
    static final float MIN_TARGET_PERCENT = 10.0F;
    static final float MAX_TARGET_PERCENT = 200.0F;
    static final float DEFAULT_TARGET_PERCENT = 100.0F;
    static final float MIN_MAX_SCALE = 1.0F;
    static final float MAX_MAX_SCALE = 999.999F;
    static final float DEFAULT_MAX_SCALE = 999.999F;
    static final float DEFAULT_CURSOR_WEIGHT = 1.0F;
    static final int MAX_CURSOR_BINDINGS = 64;
    static final int MIN_FADE_DURATION_MS = 0;
    static final int MAX_FADE_DURATION_MS = 60000;
    static final int MIN_INTERVAL_MS = 0;
    static final int MAX_INTERVAL_MS = 600000;
    static final int MIN_ITEM_INDEX = 0;
    static final int MAX_ITEM_INDEX = 100000;
    static final int MAX_XML_BYTES = 8 * 1024 * 1024;
    static final int MAX_INLINE_XML_CHARS = 2 * 1024 * 1024;
    static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    static final int MAX_INLINE_JSON_CHARS = 2 * 1024 * 1024;
    static final int MAX_RESPONSE_BYTES = 240 * 1024;
    static final int MAX_SCENARIOS = 16;
    static final int MAX_WARMUP_FRAMES = 600;
    static final int MAX_PHASE_FRAMES = 3600;
    static final int MAX_TRACE_SAMPLE_INTERVAL = 120;
    static final float MIN_SATURATION_RATIO = 0.001F;
    static final float MAX_SATURATION_RATIO = 1.0F;
    static final float MIN_RESIDUAL_PERCENT = 0.01F;
    static final float MAX_RESIDUAL_PERCENT = 100.0F;
    static final String XML_EXTENSION = "xml";
    static final String JSON_EXTENSION = "json";
    static final String PHYSICS_JSON_EXTENSION = "physics3.json";
    static final Set<String> JSON_EXTENSIONS = Set.of(JSON_EXTENSION, PHYSICS_JSON_EXTENSION);

    static final String OUT_AVAILABLE = "available";
    static final String OUT_ACTION = "action";
    static final String OUT_PRESET = "preset";
    static final String OUT_PLAYLISTS = "playlists";
    static final String CODE_WRITE_FAILED = "WRITE_FAILED";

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
                                        + "including toolbar flags, tab, calculation FPS, preview mode, menu "
                                        + "actions, cursor-tracking bindings, playlists, scene groups, and random "
                                        + "pose presets. Playback transport values are rejected: no mapped "
                                        + "Cubism 5.0.00-5.3.05 host exposes a transport entry, so play, stop, "
                                        + "toggle_play, and next fail with ERR_UNSUPPORTED_ACTION before any "
                                        + "window mutation and leave the shuffle preference untouched.",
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
        final var result = execution.stage(() -> simulator().simulateTransientAsync(request));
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

    private List<String> groupIds(final Map<String, Object> args) {
        if (!args.containsKey(McpPhysicsDomain.ARG_GROUP_IDS) || args.get(McpPhysicsDomain.ARG_GROUP_IDS) == null) {
            return List.of();
        }
        return McpPhysicsDomain.parseIdList(args.get(McpPhysicsDomain.ARG_GROUP_IDS));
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
        return McpPhysicsSimulatorCodec.catalog(catalog);
    }

    static Map<String, Object> windowState(final SimulatorWindowState state) {
        return McpPhysicsSimulatorCodec.windowState(state);
    }

    static Map<String, Object> playlists(final PlaylistCatalog catalog) {
        return McpPhysicsSimulatorCodec.playlists(catalog);
    }

    static Map<String, Object> randomPose(final RandomPoseCatalog catalog) {
        return McpPhysicsSimulatorCodec.randomPose(catalog);
    }

    static List<Map<String, Object>> cursorBindings(final List<CursorTrackingBinding> bindings) {
        return McpPhysicsSimulatorCodec.cursorBindings(bindings);
    }

    static List<PendulumPresetVertex> parsePresetVertices(final Object raw) {
        return McpPhysicsSimulatorCodec.parsePresetVertices(raw);
    }
}
