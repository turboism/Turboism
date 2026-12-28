package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.AdjustedOutputScale;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.InputPresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.NormalizationRange;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentAction;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentRequest;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.OutputAdjustmentResult;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PendulumPresetVertex;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetCatalog;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetEntry;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.PresetKind;
import dev.turboism.sdk.ui.UserFileAccessService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism physics pendulum settings, preset-based authoring, group maintenance, output-scale
 * calibration, and live Physics Simulator control through cohesive MCP tools.
 */
public final class McpPhysicsDomain {

    /** Cross-package constant or field for read. */
    public static final String READ = "turboism.physics.read";
    /** Cross-package constant or field for apply. */
    public static final String APPLY = "turboism.physics.apply";

    /** Constant or field for arg mode. */
    public static final String ARG_MODE = "mode";
    /** Constant or field for arg groups. */
    public static final String ARG_GROUPS = "groups";
    /** Constant or field for arg group ids. */
    public static final String ARG_GROUP_IDS = "groupIds";
    /** Constant or field for arg group id. */
    public static final String ARG_GROUP_ID = "groupId";
    /** Constant or field for arg source group id. */
    public static final String ARG_SOURCE_GROUP_ID = "sourceGroupId";
    /** Constant or field for arg new group id. */
    public static final String ARG_NEW_GROUP_ID = "newGroupId";
    /** Constant or field for arg new group name. */
    public static final String ARG_NEW_GROUP_NAME = "newGroupName";
    /** Constant or field for arg ordered group ids. */
    public static final String ARG_ORDERED_GROUP_IDS = "orderedGroupIds";
    /** Constant or field for arg enabled. */
    public static final String ARG_ENABLED = "enabled";
    /** Constant or field for arg auto boost output. */
    public static final String ARG_AUTO_BOOST_OUTPUT = "autoBoostOutput";
    /** Constant or field for arg input preset. */
    public static final String ARG_INPUT_PRESET = "inputPreset";
    /** Constant or field for arg pendulum preset. */
    public static final String ARG_PENDULUM_PRESET = "pendulumPreset";
    /** Constant or field for arg include cursor tracking. */
    public static final String ARG_INCLUDE_CURSOR_TRACKING = "includeCursorTracking";
    /** Constant or field for arg include window state. */
    public static final String ARG_INCLUDE_WINDOW_STATE = "includeWindowState";
    /** Constant or field for arg include presets. */
    public static final String ARG_INCLUDE_PRESETS = "includePresets";
    /** Constant or field for arg include playlists. */
    public static final String ARG_INCLUDE_PLAYLISTS = "includePlaylists";
    /** Constant or field for arg normalization. */
    public static final String ARG_NORMALIZATION = "normalization";
    /** Constant or field for arg inputs. */
    public static final String ARG_INPUTS = "inputs";
    /** Constant or field for arg outputs. */
    public static final String ARG_OUTPUTS = "outputs";
    /** Constant or field for arg vertices. */
    public static final String ARG_VERTICES = "vertices";
    /** Constant or field for arg setting fps. */
    public static final String ARG_SETTING_FPS = "settingFps";
    /** Constant or field for arg gravity x. */
    public static final String ARG_GRAVITY_X = "gravityX";
    /** Constant or field for arg gravity y. */
    public static final String ARG_GRAVITY_Y = "gravityY";
    /** Constant or field for arg wind x. */
    public static final String ARG_WIND_X = "windX";
    /** Constant or field for arg wind y. */
    public static final String ARG_WIND_Y = "windY";

    private static final String OUT_CURSOR_TRACKING = "cursorTracking";
    private static final String OUT_WINDOW_STATE = "windowState";
    private static final String OUT_PRESETS = "presets";
    private static final String OUT_PLAYLISTS = "playlists";
    private static final String OUT_OUTPUT_ADJUSTMENTS = "outputAdjustments";

    /** Constant or field for mode upsert. */
    public static final String MODE_UPSERT = "upsert";
    /** Constant or field for mode replace. */
    public static final String MODE_REPLACE = "replace";
    /** Constant or field for mode delete. */
    public static final String MODE_DELETE = "delete";
    /** Constant or field for mode duplicate. */
    public static final String MODE_DUPLICATE = "duplicate";
    /** Constant or field for mode reorder. */
    public static final String MODE_REORDER = "reorder";
    /** Constant or field for mode set enabled. */
    public static final String MODE_SET_ENABLED = "set_enabled";
    /** Constant or field for mode separate groups. */
    public static final String MODE_SEPARATE_GROUPS = "separate_groups";
    /** Constant or field for mode clean invalid. */
    public static final String MODE_CLEAN_INVALID = "clean_invalid";
    /** Constant or field for mode reset fps. */
    public static final String MODE_RESET_FPS = "reset_fps";
    /** Constant or field for mode reset parameters. */
    public static final String MODE_RESET_PARAMETERS = "reset_parameters";

    private static final List<String> MODES = List.of(
            MODE_UPSERT,
            MODE_REPLACE,
            MODE_DELETE,
            MODE_DUPLICATE,
            MODE_REORDER,
            MODE_SET_ENABLED,
            MODE_SEPARATE_GROUPS,
            MODE_CLEAN_INVALID,
            MODE_RESET_FPS,
            MODE_RESET_PARAMETERS);
    private static final Set<String> GROUP_WRITE_MODES = Set.of(
            MODE_UPSERT,
            MODE_REPLACE,
            MODE_DELETE,
            MODE_DUPLICATE,
            MODE_REORDER,
            MODE_SET_ENABLED,
            MODE_SEPARATE_GROUPS);
    private static final Set<String> BOOSTABLE_MODES =
            Set.of(MODE_UPSERT, MODE_REPLACE, MODE_DUPLICATE, MODE_SEPARATE_GROUPS);

    /** Constant or field for source types. */
    public static final List<String> SOURCE_TYPES = List.of("X", "Y", "ANGLE");
    /** Constant or field for max groups. */
    public static final int MAX_GROUPS = 128;
    /** Constant or field for max bindings. */
    public static final int MAX_BINDINGS = 64;
    /** Constant or field for max vertices. */
    public static final int MAX_VERTICES = 32;
    /** Constant or field for max id length. */
    public static final int MAX_ID_LENGTH = 256;
    /** Constant or field for min fps. */
    public static final int MIN_FPS = 1;
    /** Constant or field for max fps. */
    public static final int MAX_FPS = 240;
    /** Constant or field for default norm min. */
    public static final float DEFAULT_NORM_MIN = -10.0F;
    /** Constant or field for default norm value. */
    public static final float DEFAULT_NORM_VALUE = 0.0F;
    /** Constant or field for default norm max. */
    public static final float DEFAULT_NORM_MAX = 10.0F;
    /** Constant or field for default weight. */
    public static final float DEFAULT_WEIGHT = 100.0F;
    /** Constant or field for default scale. */
    public static final float DEFAULT_SCALE = 1.0F;
    /** Constant or field for default zero. */
    public static final float DEFAULT_ZERO = 0.0F;
    /** Constant or field for default mobility. */
    public static final float DEFAULT_MOBILITY = 0.9F;
    /** Constant or field for default delay. */
    public static final float DEFAULT_DELAY = 0.9F;
    /** Constant or field for default acceleration. */
    public static final float DEFAULT_ACCELERATION = 1.0F;
    /** Constant or field for default radius. */
    public static final float DEFAULT_RADIUS = 10.0F;
    /** Constant or field for root mobility. */
    public static final float ROOT_MOBILITY = 0.0F;
    /** Constant or field for root delay. */
    public static final float ROOT_DELAY = 0.0F;
    /** Constant or field for default vertex index. */
    public static final int DEFAULT_VERTEX_INDEX = 1;

    private static final float MIN_SEGMENT_LENGTH = 1.0E-4F;
    private static final String GROUP_ID_SEPARATOR = "_";
    private static final float BOOST_TARGET_PERCENT = 100.0F;
    private static final float BOOST_MAX_SCALE = 999.999F;

    private static final String TYPE_X = "X";
    private static final String TYPE_Y = "Y";
    private static final String TYPE_ANGLE = "ANGLE";
    private static final String PRESET_KEY_PREFIX = "##";
    private static final Map<String, String> LEGACY_PARAMETER_IDS = Map.ofEntries(
            Map.entry("PARAM_ANGLE_X", "ParamAngleX"),
            Map.entry("PARAM_ANGLE_Y", "ParamAngleY"),
            Map.entry("PARAM_ANGLE_Z", "ParamAngleZ"),
            Map.entry("PARAM_BODY_ANGLE_X", "ParamBodyAngleX"),
            Map.entry("PARAM_BODY_ANGLE_Y", "ParamBodyAngleY"),
            Map.entry("PARAM_BODY_ANGLE_Z", "ParamBodyAngleZ"),
            Map.entry("PARAM_BREATH", "ParamBreath"),
            Map.entry("PARAM_EYE_BALL_X", "ParamEyeBallX"),
            Map.entry("PARAM_EYE_BALL_Y", "ParamEyeBallY"),
            Map.entry("PARAM_EYE_L_OPEN", "ParamEyeLOpen"),
            Map.entry("PARAM_EYE_R_OPEN", "ParamEyeROpen"));

    private final CubismFacade cubism;
    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpPhysicsDomain} instance.
     *
     * @param cubism the cubism
     * @param userFiles the user files
     * @param grants the grants
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpPhysicsDomain(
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

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.combine(
                readApplyTools(),
                new McpPhysicsSimulatorTools(cubism, userFiles, grants, execution, contextSupplier).tools());
    }

    private McpToolCatalog readApplyTools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "physics_read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads active model physics gravity, wind, FPS, pendulum groups, "
                                                        + "optional presets, playlists, cursor tracking, and simulator state."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.physics.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "physics_apply",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        true,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        versions,
                                        "Upserts, replaces, deletes, duplicates, reorders, enables, separates, "
                                                + "or cleans active model physics pendulum groups."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final PhysicsSettings settings = active.model().physicsSettings();
            final Map<String, Object> output = projectSettings(settings, active.binding());
            if (flag(args, ARG_INCLUDE_CURSOR_TRACKING)) {
                output.put(
                        OUT_CURSOR_TRACKING,
                        McpPhysicsSimulatorTools.cursorBindings(
                                cubism.physicsSimulator().cursorTrackingSettings()));
            }
            if (flag(args, ARG_INCLUDE_WINDOW_STATE)) {
                output.put(
                        OUT_WINDOW_STATE,
                        McpPhysicsSimulatorTools.windowState(
                                cubism.physicsSimulator().windowState()));
            }
            if (flag(args, ARG_INCLUDE_PRESETS)) {
                output.put(
                        OUT_PRESETS,
                        McpPhysicsSimulatorTools.catalog(
                                cubism.physicsSimulator().listPresets()));
            }
            if (flag(args, ARG_INCLUDE_PLAYLISTS)) {
                output.put(
                        OUT_PLAYLISTS,
                        McpPhysicsSimulatorTools.playlists(
                                cubism.physicsSimulator().playlists()));
            }
            return envelope(output);
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final CubismModel model = active.model();
            final PhysicsSettings existing = model.physicsSettings();
            final String mode = optionalText(args, ARG_MODE, MAX_ID_LENGTH, MODE_UPSERT);
            if (!MODES.contains(mode)) {
                throw new IllegalArgumentException("mode must be one of " + String.join(", ", MODES));
            }
            final PhysicsSimulatorService simulator = cubism.physicsSimulator();
            if (!GROUP_WRITE_MODES.contains(mode)) {
                return envelope(maintenance(mode, simulator, model, active));
            }
            final float gravityX = optionalFloat(args, ARG_GRAVITY_X, existing.gravityX());
            final float gravityY = optionalFloat(args, ARG_GRAVITY_Y, existing.gravityY());
            final float windX = optionalFloat(args, ARG_WIND_X, existing.windX());
            final float windY = optionalFloat(args, ARG_WIND_Y, existing.windY());
            final Integer settingFps = args.containsKey(ARG_SETTING_FPS)
                    ? (args.get(ARG_SETTING_FPS) == null
                            ? null
                            : boundedInt(args.get(ARG_SETTING_FPS), MIN_FPS, MAX_FPS))
                    : existing.settingFps();

            final LinkedHashMap<String, PhysicsSettings.GroupSpec> nextById = new LinkedHashMap<>();
            if (!MODE_REPLACE.equals(mode)) {
                for (PhysicsSettingsSource source : existing.sources()) {
                    nextById.put(source.id(), toGroupSpec(source));
                }
            }
            final List<String> affected = new ArrayList<>();
            switch (mode) {
                case MODE_DELETE -> deleteGroups(args, nextById);
                case MODE_DUPLICATE -> affected.add(duplicateGroup(args, nextById));
                case MODE_REORDER -> reorderGroups(args, nextById);
                case MODE_SET_ENABLED -> affected.addAll(setEnabled(args, nextById));
                case MODE_SEPARATE_GROUPS -> affected.addAll(separateGroup(args, nextById));
                default -> {
                    if (args.containsKey(ARG_GROUPS)) {
                        final PresetLookup presets = new PresetLookup(simulator);
                        final Set<String> modelParameters = modelParameterIds(model);
                        for (PhysicsSettings.GroupSpec group :
                                parseGroups(args.get(ARG_GROUPS), presets, modelParameters)) {
                            nextById.put(group.id(), group);
                            affected.add(group.id());
                        }
                    } else if (MODE_REPLACE.equals(mode)) {
                        // Replace with omitted groups clears every pendulum group.
                    }
                }
            }

            final PhysicsSettings.DocumentSpec document = new PhysicsSettings.DocumentSpec(
                    gravityX, gravityY, windX, windY, settingFps, List.copyOf(nextById.values()));
            model.replacePhysicsSettings(document);
            OutputAdjustmentResult adjustment = null;
            if (flag(args, ARG_AUTO_BOOST_OUTPUT) && BOOSTABLE_MODES.contains(mode)) {
                adjustment = simulator.adjustOutputScale(new OutputAdjustmentRequest(
                        OutputAdjustmentAction.BOOST,
                        List.copyOf(affected),
                        true,
                        BOOST_TARGET_PERCENT,
                        BOOST_MAX_SCALE,
                        null));
            }
            final Map<String, Object> output = projectSettings(model.physicsSettings(), active.binding());
            if (adjustment != null && adjustment.available()) {
                output.put(OUT_OUTPUT_ADJUSTMENTS, adjustedOutputs(adjustment.outputs()));
            }
            return envelope(output);
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> maintenance(
            final String mode,
            final PhysicsSimulatorService simulator,
            final CubismModel model,
            final McpStoredAuthoringDomain.Context active) {
        final Map<String, Object> output =
                new LinkedHashMap<>(projectSettings(model.physicsSettings(), active.binding()));
        switch (mode) {
            case MODE_CLEAN_INVALID -> output.put("cleanedCount", simulator.cleanInvalidParameters());
            case MODE_RESET_FPS -> output.put("settingFps", simulator.resetCalculationFps());
            case MODE_RESET_PARAMETERS -> simulator.resetParametersToDefault();
            default -> throw new IllegalArgumentException("unsupported maintenance mode: " + mode);
        }
        return output;
    }

    private static void deleteGroups(
            final Map<String, Object> args, final LinkedHashMap<String, PhysicsSettings.GroupSpec> nextById) {
        final Set<String> toDelete = parseIdSet(args.get(ARG_GROUP_IDS));
        if (toDelete.isEmpty()) {
            throw new IllegalArgumentException("delete mode requires non-empty groupIds");
        }
        for (String id : toDelete) {
            nextById.remove(id);
        }
    }

    private static String duplicateGroup(
            final Map<String, Object> args, final LinkedHashMap<String, PhysicsSettings.GroupSpec> nextById) {
        final String sourceId = requiredText(args, ARG_SOURCE_GROUP_ID, MAX_ID_LENGTH);
        final String newId = requiredText(args, ARG_NEW_GROUP_ID, MAX_ID_LENGTH);
        final PhysicsSettings.GroupSpec source = nextById.get(sourceId);
        if (source == null) {
            throw new NoSuchElementException("Unknown physics group: " + sourceId);
        }
        if (nextById.containsKey(newId)) {
            throw new IllegalArgumentException("Physics group already exists: " + newId);
        }
        final String newName = optionalText(args, ARG_NEW_GROUP_NAME, MAX_ID_LENGTH, source.name());
        final PhysicsSettings.GroupSpec copy = new PhysicsSettings.GroupSpec(
                newId,
                newName,
                source.enabled(),
                source.normalizationPositionMin(),
                source.normalizationPositionDefault(),
                source.normalizationPositionMax(),
                source.normalizationAngleMin(),
                source.normalizationAngleDefault(),
                source.normalizationAngleMax(),
                source.inputs(),
                source.outputs(),
                source.vertices());
        final LinkedHashMap<String, PhysicsSettings.GroupSpec> reordered = new LinkedHashMap<>();
        for (PhysicsSettings.GroupSpec group : nextById.values()) {
            reordered.put(group.id(), group);
            if (group.id().equals(sourceId)) {
                reordered.put(copy.id(), copy);
            }
        }
        nextById.clear();
        nextById.putAll(reordered);
        return newId;
    }

    private static void reorderGroups(
            final Map<String, Object> args, final LinkedHashMap<String, PhysicsSettings.GroupSpec> nextById) {
        final List<String> ordered = parseIdList(args.get(ARG_ORDERED_GROUP_IDS));
        if (ordered.isEmpty()) {
            throw new IllegalArgumentException("reorder mode requires non-empty orderedGroupIds");
        }
        final LinkedHashMap<String, PhysicsSettings.GroupSpec> reordered = new LinkedHashMap<>();
        for (String id : ordered) {
            final PhysicsSettings.GroupSpec group = nextById.get(id);
            if (group == null) {
                throw new NoSuchElementException("Unknown physics group: " + id);
            }
            if (reordered.put(id, group) != null) {
                throw new IllegalArgumentException("orderedGroupIds contains a duplicate: " + id);
            }
        }
        for (PhysicsSettings.GroupSpec group : nextById.values()) {
            reordered.putIfAbsent(group.id(), group);
        }
        nextById.clear();
        nextById.putAll(reordered);
    }

    private static List<String> setEnabled(
            final Map<String, Object> args, final LinkedHashMap<String, PhysicsSettings.GroupSpec> nextById) {
        final List<String> ids = parseIdList(args.get(ARG_GROUP_IDS));
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("set_enabled mode requires non-empty groupIds");
        }
        if (!(args.get(ARG_ENABLED) instanceof Boolean enabled)) {
            throw new IllegalArgumentException("set_enabled mode requires a boolean enabled field");
        }
        final List<String> affected = new ArrayList<>();
        for (String id : ids) {
            final PhysicsSettings.GroupSpec group = nextById.get(id);
            if (group == null) {
                throw new NoSuchElementException("Unknown physics group: " + id);
            }
            nextById.put(id, withEnabled(group, enabled));
            affected.add(id);
        }
        return affected;
    }

    private static PhysicsSettings.GroupSpec withEnabled(final PhysicsSettings.GroupSpec group, final boolean enabled) {
        return new PhysicsSettings.GroupSpec(
                group.id(),
                group.name(),
                enabled,
                group.normalizationPositionMin(),
                group.normalizationPositionDefault(),
                group.normalizationPositionMax(),
                group.normalizationAngleMin(),
                group.normalizationAngleDefault(),
                group.normalizationAngleMax(),
                group.inputs(),
                group.outputs(),
                group.vertices());
    }

    private static List<String> separateGroup(
            final Map<String, Object> args, final LinkedHashMap<String, PhysicsSettings.GroupSpec> nextById) {
        final String groupId = requiredText(args, ARG_GROUP_ID, MAX_ID_LENGTH);
        final PhysicsSettings.GroupSpec source = nextById.get(groupId);
        if (source == null) {
            throw new NoSuchElementException("Unknown physics group: " + groupId);
        }
        if (source.outputs().size() <= 1) {
            return List.of();
        }
        final LinkedHashMap<String, PhysicsSettings.GroupSpec> reordered = new LinkedHashMap<>();
        final List<String> created = new ArrayList<>();
        final Set<String> used = new LinkedHashSet<>(nextById.keySet());
        for (PhysicsSettings.GroupSpec group : nextById.values()) {
            if (!group.id().equals(groupId)) {
                reordered.put(group.id(), group);
                continue;
            }
            for (int index = 0; index < source.outputs().size(); index++) {
                final String suffix = uniqueSuffix(groupId, index + 1, used);
                final String id = groupId + GROUP_ID_SEPARATOR + suffix;
                used.add(id);
                final PhysicsSettings.GroupSpec split = new PhysicsSettings.GroupSpec(
                        id,
                        group.name() + GROUP_ID_SEPARATOR + suffix,
                        group.enabled(),
                        group.normalizationPositionMin(),
                        group.normalizationPositionDefault(),
                        group.normalizationPositionMax(),
                        group.normalizationAngleMin(),
                        group.normalizationAngleDefault(),
                        group.normalizationAngleMax(),
                        group.inputs(),
                        List.of(group.outputs().get(index)),
                        group.vertices());
                reordered.put(id, split);
                created.add(id);
            }
        }
        nextById.clear();
        nextById.putAll(reordered);
        return created;
    }

    private static String uniqueSuffix(final String base, final int start, final Set<String> used) {
        int suffix = start;
        while (used.contains(base + GROUP_ID_SEPARATOR + suffix)) {
            suffix++;
        }
        return Integer.toString(suffix);
    }

    static PhysicsSettings.GroupSpec toGroupSpec(final PhysicsSettingsSource source) {
        return new PhysicsSettings.GroupSpec(
                source.id(),
                source.name(),
                source.enabled(),
                source.normalizationPositionMin(),
                source.normalizationPositionDefault(),
                source.normalizationPositionMax(),
                source.normalizationAngleMin(),
                source.normalizationAngleDefault(),
                source.normalizationAngleMax(),
                source.inputs(),
                source.outputs(),
                sanitizeExistingVertices(source.vertices()));
    }

    /** Repairs legacy zero-length segments on untouched existing groups so upserts stay safe. */
    private static List<PhysicsSettings.PendulumVertex> sanitizeExistingVertices(
            final List<PhysicsSettings.PendulumVertex> raw) {
        if (raw == null || raw.isEmpty()) {
            return defaultVertices();
        }
        final List<PhysicsSettings.PendulumVertex> out = new ArrayList<>(raw.size());
        final PhysicsSettings.PendulumVertex root = raw.get(0);
        out.add(new PhysicsSettings.PendulumVertex(
                DEFAULT_ZERO, DEFAULT_ZERO, root.mobility(), root.delay(), root.acceleration(), DEFAULT_ZERO));
        float previousRawX = root.x();
        float previousRawY = root.y();
        float cumulativeY = DEFAULT_ZERO;
        for (int index = 1; index < raw.size(); index++) {
            final PhysicsSettings.PendulumVertex vertex = raw.get(index);
            float length = vertex.length();
            if (length <= MIN_SEGMENT_LENGTH) {
                final float derived = (float) Math.hypot(vertex.x() - previousRawX, vertex.y() - previousRawY);
                length = derived > MIN_SEGMENT_LENGTH ? derived : DEFAULT_RADIUS;
            }
            cumulativeY += length;
            out.add(new PhysicsSettings.PendulumVertex(
                    DEFAULT_ZERO, cumulativeY, vertex.mobility(), vertex.delay(), vertex.acceleration(), length));
            previousRawX = vertex.x();
            previousRawY = vertex.y();
        }
        return List.copyOf(out);
    }

    static Map<String, Object> projectSettings(final PhysicsSettings settings, final Map<String, Object> state) {
        final List<Map<String, Object>> groups = projectGroups(settings.sources());
        return linked(
                entry("ok", true),
                entry("state", state),
                entry("gravityX", (double) settings.gravityX()),
                entry("gravityY", (double) settings.gravityY()),
                entry("windX", (double) settings.windX()),
                entry("windY", (double) settings.windY()),
                entry("settingFps", settings.settingFps()),
                entry("groupCount", groups.size()),
                entry("groups", List.copyOf(groups)));
    }

    static List<Map<String, Object>> projectGroups(final List<? extends PhysicsSettingsSource> sources) {
        final List<Map<String, Object>> groups = new ArrayList<>();
        for (PhysicsSettingsSource source : sources) {
            groups.add(linked(
                    entry("id", source.id()),
                    entry("name", source.name()),
                    entry("enabled", source.enabled()),
                    entry("totalAngle", (double) source.totalAngle()),
                    entry("inputCount", source.inputCount()),
                    entry("outputCount", source.outputCount()),
                    entry("vertexCount", source.vertexCount()),
                    entry(
                            "normalization",
                            linked(
                                    entry("positionMin", (double) source.normalizationPositionMin()),
                                    entry("positionDefault", (double) source.normalizationPositionDefault()),
                                    entry("positionMax", (double) source.normalizationPositionMax()),
                                    entry("angleMin", (double) source.normalizationAngleMin()),
                                    entry("angleDefault", (double) source.normalizationAngleDefault()),
                                    entry("angleMax", (double) source.normalizationAngleMax()))),
                    entry(
                            "inputs",
                            source.inputs().stream()
                                    .map(McpPhysicsDomain::projectInput)
                                    .toList()),
                    entry(
                            "outputs",
                            source.outputs().stream()
                                    .map(McpPhysicsDomain::projectOutput)
                                    .toList()),
                    entry(
                            "vertices",
                            source.vertices().stream()
                                    .map(McpPhysicsDomain::projectVertex)
                                    .toList())));
        }
        return List.copyOf(groups);
    }

    private static Map<String, Object> projectInput(final PhysicsSettings.InputBinding input) {
        return linked(
                entry("parameterId", input.parameterId().value()),
                entry("type", input.type()),
                entry("weight", (double) input.weight()),
                entry("reverse", input.reverse()),
                entry("angleScale", (double) input.angleScale()),
                entry("translationScaleX", (double) input.translationScaleX()),
                entry("translationScaleY", (double) input.translationScaleY()));
    }

    private static Map<String, Object> projectOutput(final PhysicsSettings.OutputBinding output) {
        return linked(
                entry("parameterId", output.parameterId().value()),
                entry("vertexIndex", output.vertexIndex()),
                entry("type", output.type()),
                entry("weight", (double) output.weight()),
                entry("scale", (double) output.effectiveScale()),
                entry("reverse", output.reverse()),
                entry("angleScale", (double) output.angleScale()),
                entry("translationScaleX", (double) output.translationScaleX()),
                entry("translationScaleY", (double) output.translationScaleY()));
    }

    private static Map<String, Object> projectVertex(final PhysicsSettings.PendulumVertex vertex) {
        return linked(
                entry("x", (double) vertex.x()),
                entry("y", (double) vertex.y()),
                entry("mobility", (double) vertex.mobility()),
                entry("delay", (double) vertex.delay()),
                entry("acceleration", (double) vertex.acceleration()),
                entry("length", (double) vertex.length()),
                entry("radius", (double) vertex.radius()));
    }

    static List<Map<String, Object>> adjustedOutputs(final List<AdjustedOutputScale> outputs) {
        return outputs.stream()
                .map(item -> (Map<String, Object>) linked(
                        entry("groupId", item.groupId()),
                        entry("parameterId", item.parameterId()),
                        entry("vertexIndex", item.vertexIndex()),
                        entry("type", item.type()),
                        entry("previousScale", (double) item.previousScale()),
                        entry("newScale", (double) item.newScale()),
                        entry("measuredMaxOutputPercent", (double) item.measuredMaxOutputPercent()),
                        entry("adjusted", item.adjusted())))
                .toList();
    }

    static List<PhysicsSettings.GroupSpec> parseGroups(
            final Object raw, final PresetLookup presets, final Set<String> modelParameters) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_GROUPS) {
            throw new IllegalArgumentException("groups must be a list of at most " + MAX_GROUPS + " physics groups");
        }
        final List<PhysicsSettings.GroupSpec> result = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = mapOf(item, "group");
            final String id = McpDomainSupport.text(map.get("id"), MAX_ID_LENGTH);
            final String name = map.containsKey("name") ? McpDomainSupport.text(map.get("name"), MAX_ID_LENGTH) : id;
            final boolean enabled = !Boolean.FALSE.equals(map.get("enabled"));
            final PresetEntry inputPreset =
                    presets.find(PresetKind.INPUT, optionalText(map, ARG_INPUT_PRESET, MAX_ID_LENGTH, null));
            final PresetEntry pendulumPreset =
                    presets.find(PresetKind.PHYSICS_MODEL, optionalText(map, ARG_PENDULUM_PRESET, MAX_ID_LENGTH, null));
            final NormBounds norm =
                    parseNormalization(map.get(ARG_NORMALIZATION), presetNormalization(inputPreset, pendulumPreset));
            final List<PhysicsSettings.InputBinding> inputs = map.containsKey(ARG_INPUTS)
                    ? parseInputs(map.get(ARG_INPUTS))
                    : inputPreset == null ? List.of() : fromPresetInputs(inputPreset.inputs(), modelParameters);
            final List<PhysicsSettings.OutputBinding> outputs = parseOutputs(map.get(ARG_OUTPUTS));
            final List<PhysicsSettings.PendulumVertex> vertices = map.containsKey(ARG_VERTICES)
                    ? parseVertices(map.get(ARG_VERTICES), null)
                    : pendulumPreset == null ? defaultVertices() : fromPresetVertices(pendulumPreset.vertices());
            result.add(new PhysicsSettings.GroupSpec(
                    id,
                    name,
                    enabled,
                    norm.positionMin(),
                    norm.positionDefault(),
                    norm.positionMax(),
                    norm.angleMin(),
                    norm.angleDefault(),
                    norm.angleMax(),
                    inputs,
                    outputs,
                    vertices));
        }
        return result;
    }

    static List<PhysicsSettings.InputBinding> parseInputs(final Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list) || list.size() > MAX_BINDINGS) {
            throw new IllegalArgumentException("inputs exceeds maximum size " + MAX_BINDINGS);
        }
        final List<PhysicsSettings.InputBinding> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = mapOf(item, "input");
            out.add(new PhysicsSettings.InputBinding(
                    new ParameterId(McpDomainSupport.text(map.get("parameterId"), MAX_ID_LENGTH)),
                    parseType(map.get("type")),
                    optionalFloat(map, "weight", DEFAULT_WEIGHT),
                    Boolean.TRUE.equals(map.get("reverse")),
                    optionalFloat(map, "angleScale", DEFAULT_SCALE),
                    optionalFloat(map, "translationScaleX", DEFAULT_ZERO),
                    optionalFloat(map, "translationScaleY", DEFAULT_ZERO)));
        }
        return out;
    }

    static List<PhysicsSettings.OutputBinding> parseOutputs(final Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list) || list.size() > MAX_BINDINGS) {
            throw new IllegalArgumentException("outputs exceeds maximum size " + MAX_BINDINGS);
        }
        final List<PhysicsSettings.OutputBinding> out = new ArrayList<>(list.size());
        for (Object item : list) {
            final Map<String, Object> map = mapOf(item, "output");
            final int vertexIndex = map.containsKey("vertexIndex")
                    ? boundedInt(map.get("vertexIndex"), 0, MAX_VERTICES - 1)
                    : DEFAULT_VERTEX_INDEX;
            final String type = parseType(map.get("type"));
            float angleScale = DEFAULT_SCALE;
            float translationScaleX = DEFAULT_ZERO;
            float translationScaleY = DEFAULT_ZERO;
            if (map.containsKey("scale") && map.get("scale") != null) {
                final float scale = optionalFloat(map, "scale", DEFAULT_SCALE);
                switch (type) {
                    case TYPE_ANGLE -> angleScale = scale;
                    case TYPE_X -> translationScaleX = scale;
                    case TYPE_Y -> translationScaleY = scale;
                    default -> throw new IllegalStateException("Unexpected physics output type: " + type);
                }
            }
            out.add(new PhysicsSettings.OutputBinding(
                    new ParameterId(McpDomainSupport.text(map.get("parameterId"), MAX_ID_LENGTH)),
                    vertexIndex,
                    type,
                    optionalFloat(map, "weight", DEFAULT_WEIGHT),
                    Boolean.TRUE.equals(map.get("reverse")),
                    optionalFloat(map, "angleScale", angleScale),
                    optionalFloat(map, "translationScaleX", translationScaleX),
                    optionalFloat(map, "translationScaleY", translationScaleY)));
        }
        return out;
    }

    /**
     * Parses chained pendulum vertices. Moving segments require a positive length, either explicit
     * or derived from the authored position deltas.
     */
    static List<PhysicsSettings.PendulumVertex> parseVertices(
            final Object raw, final List<PhysicsSettings.PendulumVertex> fallback) {
        if (raw == null) {
            return fallback == null ? defaultVertices() : fallback;
        }
        if (!(raw instanceof List<?> list) || list.size() < 2 || list.size() > MAX_VERTICES) {
            throw new IllegalArgumentException("vertices must contain 2.." + MAX_VERTICES + " pendulum points");
        }
        final List<PhysicsSettings.PendulumVertex> out = new ArrayList<>(list.size());
        final Map<String, Object> root = mapOf(list.get(0), "vertex");
        out.add(new PhysicsSettings.PendulumVertex(
                DEFAULT_ZERO,
                DEFAULT_ZERO,
                optionalFloat(root, "mobility", ROOT_MOBILITY),
                optionalFloat(root, "delay", ROOT_DELAY),
                optionalFloat(root, "acceleration", DEFAULT_ACCELERATION),
                DEFAULT_ZERO));
        float previousRawX = optionalFloat(root, "x", DEFAULT_ZERO);
        float previousRawY = optionalFloat(root, "y", DEFAULT_ZERO);
        float previousY = DEFAULT_ZERO;
        for (int index = 1; index < list.size(); index++) {
            final Map<String, Object> map = mapOf(list.get(index), "vertex");
            final float rawX = optionalFloat(map, "x", DEFAULT_ZERO);
            final boolean hasY = map.containsKey("y") && map.get("y") != null;
            final float rawY = hasY ? optionalFloat(map, "y", previousRawY) : previousRawY;
            float length = optionalFloat(map, "length", optionalFloat(map, "radius", DEFAULT_ZERO));
            if (length <= MIN_SEGMENT_LENGTH) {
                final float derived = (float) Math.hypot(rawX - previousRawX, rawY - previousRawY);
                if (derived > MIN_SEGMENT_LENGTH) {
                    length = derived;
                } else {
                    throw new IllegalArgumentException("Pendulum segment " + index
                            + " requires length > 0; set length, radius, or non-zero (x, y) deltas, "
                            + "or supply a pendulumPreset.");
                }
            }
            final float y = hasY ? rawY : previousY + length;
            out.add(new PhysicsSettings.PendulumVertex(
                    rawX,
                    y,
                    optionalFloat(map, "mobility", DEFAULT_MOBILITY),
                    optionalFloat(map, "delay", DEFAULT_DELAY),
                    optionalFloat(map, "acceleration", DEFAULT_ACCELERATION),
                    length));
            previousRawX = rawX;
            previousRawY = rawY;
            previousY = y;
        }
        return List.copyOf(out);
    }

    static List<PhysicsSettings.PendulumVertex> defaultVertices() {
        return List.of(
                new PhysicsSettings.PendulumVertex(
                        DEFAULT_ZERO, DEFAULT_ZERO, ROOT_MOBILITY, ROOT_DELAY, DEFAULT_ACCELERATION, DEFAULT_ZERO),
                new PhysicsSettings.PendulumVertex(
                        DEFAULT_ZERO,
                        DEFAULT_RADIUS,
                        DEFAULT_MOBILITY,
                        DEFAULT_DELAY,
                        DEFAULT_ACCELERATION,
                        DEFAULT_RADIUS));
    }

    /**
     * Converts pendulum preset vertices into a complete group chain with a fixed root anchor.
     *
     * <p>Cubism pendulum presets store moving segments starting at index 1; prepending the fixed
     * root anchor keeps 1-based output vertex indices aligned with the live group.</p>
     */
    static List<PhysicsSettings.PendulumVertex> fromPresetVertices(final List<PendulumPresetVertex> vertices) {
        if (vertices == null || vertices.isEmpty()) {
            return defaultVertices();
        }
        final PendulumPresetVertex first = vertices.get(0);
        final boolean hasRoot = first.index() == 0 && first.length() <= MIN_SEGMENT_LENGTH;
        final List<PhysicsSettings.PendulumVertex> out = new ArrayList<>(vertices.size() + (hasRoot ? 0 : 1));
        float previousY = DEFAULT_ZERO;
        if (!hasRoot) {
            out.add(new PhysicsSettings.PendulumVertex(
                    DEFAULT_ZERO, DEFAULT_ZERO, ROOT_MOBILITY, ROOT_DELAY, DEFAULT_ACCELERATION, DEFAULT_ZERO));
        }
        for (int index = 0; index < vertices.size(); index++) {
            final PendulumPresetVertex vertex = vertices.get(index);
            if (hasRoot && index == 0) {
                out.add(new PhysicsSettings.PendulumVertex(
                        DEFAULT_ZERO,
                        DEFAULT_ZERO,
                        vertex.mobility(),
                        vertex.delay(),
                        vertex.acceleration(),
                        DEFAULT_ZERO));
                continue;
            }
            final float length = vertex.length() > MIN_SEGMENT_LENGTH ? vertex.length() : DEFAULT_RADIUS;
            final float y = vertex.y() > previousY ? vertex.y() : previousY + length;
            out.add(new PhysicsSettings.PendulumVertex(
                    vertex.x(), y, vertex.mobility(), vertex.delay(), vertex.acceleration(), length));
            previousY = y;
        }
        return List.copyOf(out);
    }

    /** Resolves input preset bindings and maps legacy Cubism 2 parameter IDs to Cubism 3+ IDs. */
    static List<PhysicsSettings.InputBinding> fromPresetInputs(
            final List<InputPresetEntry> inputs, final Set<String> modelParameters) {
        final List<PhysicsSettings.InputBinding> out = new ArrayList<>(inputs.size());
        for (InputPresetEntry input : inputs) {
            out.add(new PhysicsSettings.InputBinding(
                    new ParameterId(resolvePresetParameterId(input.parameterId(), modelParameters)),
                    parseType(input.type()),
                    input.weight(),
                    input.reverse(),
                    DEFAULT_SCALE,
                    DEFAULT_ZERO,
                    DEFAULT_ZERO));
        }
        return List.copyOf(out);
    }

    private static String resolvePresetParameterId(final String rawId, final Set<String> modelParameters) {
        if (modelParameters == null || modelParameters.isEmpty() || modelParameters.contains(rawId)) {
            return rawId;
        }
        final String modern = LEGACY_PARAMETER_IDS.get(rawId);
        return modern != null && modelParameters.contains(modern) ? modern : rawId;
    }

    private static Set<String> modelParameterIds(final CubismModel model) {
        try {
            final Set<String> ids = new LinkedHashSet<>();
            for (var parameter : model.parameters().all()) {
                ids.add(parameter.id().value());
            }
            return Set.copyOf(ids);
        } catch (UnsupportedOperationException unavailable) {
            return Set.of();
        }
    }

    static List<InputPresetEntry> toPresetInputs(final List<PhysicsSettings.InputBinding> inputs) {
        final List<InputPresetEntry> out = new ArrayList<>(inputs.size());
        for (PhysicsSettings.InputBinding input : inputs) {
            out.add(new InputPresetEntry(input.parameterId().value(), input.type(), input.weight(), input.reverse()));
        }
        return List.copyOf(out);
    }

    static NormBounds presetNormalization(final PresetEntry inputPreset, final PresetEntry pendulumPreset) {
        final NormalizationRange position = inputPreset == null ? null : inputPreset.positionNormalization();
        final NormalizationRange angle = inputPreset == null ? null : inputPreset.angleNormalization();
        if (position == null && angle == null) {
            return NormBounds.defaults();
        }
        return new NormBounds(
                position == null ? DEFAULT_NORM_MIN : position.min(),
                position == null ? DEFAULT_NORM_VALUE : position.defaultValue(),
                position == null ? DEFAULT_NORM_MAX : position.max(),
                angle == null ? DEFAULT_NORM_MIN : angle.min(),
                angle == null ? DEFAULT_NORM_VALUE : angle.defaultValue(),
                angle == null ? DEFAULT_NORM_MAX : angle.max());
    }

    static NormBounds parseNormalization(final Object raw, final NormBounds base) {
        if (raw == null) {
            return base;
        }
        final Map<String, Object> map = mapOf(raw, ARG_NORMALIZATION);
        return new NormBounds(
                optionalFloat(map, "positionMin", base.positionMin()),
                optionalFloat(map, "positionDefault", base.positionDefault()),
                optionalFloat(map, "positionMax", base.positionMax()),
                optionalFloat(map, "angleMin", base.angleMin()),
                optionalFloat(map, "angleDefault", base.angleDefault()),
                optionalFloat(map, "angleMax", base.angleMax()));
    }

    static Set<String> parseIdSet(final Object raw) {
        return new LinkedHashSet<>(parseIdList(raw));
    }

    static List<String> parseIdList(final Object raw) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_GROUPS) {
            throw new IllegalArgumentException("groupIds must be a list of at most " + MAX_GROUPS + " IDs");
        }
        final List<String> ids = new ArrayList<>(list.size());
        for (Object item : list) {
            ids.add(McpDomainSupport.text(item, MAX_ID_LENGTH));
        }
        return List.copyOf(ids);
    }

    static String parseType(final Object raw) {
        if (raw == null) return TYPE_X;
        final String text = McpDomainSupport.text(raw, 32).toUpperCase(Locale.ROOT);
        if (!SOURCE_TYPES.contains(text)) {
            throw new IllegalArgumentException("type must be X, Y, or ANGLE");
        }
        return text;
    }

    static float optionalFloat(final Map<String, Object> map, final String key, final float fallback) {
        if (!map.containsKey(key) || map.get(key) == null) return fallback;
        if (!(map.get(key) instanceof Number number) || !Float.isFinite(number.floatValue())) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return number.floatValue();
    }

    static int boundedInt(final Object raw, final int min, final int max) {
        if (!(raw instanceof Number number)) throw new IllegalArgumentException("Expected integer");
        final int value = number.intValue();
        if (value < min || value > max) {
            throw new IllegalArgumentException("Integer out of bounds [" + min + ", " + max + "]");
        }
        return value;
    }

    static Integer optionalInt(final Map<String, Object> map, final String key, final int min, final int max) {
        if (!map.containsKey(key) || map.get(key) == null) return null;
        return boundedInt(map.get(key), min, max);
    }

    static boolean flag(final Map<String, Object> map, final String key) {
        return Boolean.TRUE.equals(map.get(key));
    }

    static Boolean optionalBoolean(final Map<String, Object> map, final String key) {
        if (!map.containsKey(key) || map.get(key) == null) return null;
        if (!(map.get(key) instanceof Boolean value)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return value;
    }

    static boolean booleanArg(final Map<String, Object> map, final String key, final boolean fallback) {
        final Boolean value = optionalBoolean(map, key);
        return value == null ? fallback : value;
    }

    static float boundedFloat(
            final Map<String, Object> map, final String key, final float fallback, final float min, final float max) {
        if (!map.containsKey(key) || map.get(key) == null) return fallback;
        final float value = optionalFloat(map, key, fallback);
        if (value < min || value > max) {
            throw new IllegalArgumentException(key + " is out of bounds [" + min + ", " + max + "]");
        }
        return value;
    }

    static String optionalText(final Map<String, Object> map, final String key, final int max, final String fallback) {
        if (!map.containsKey(key) || map.get(key) == null) return fallback;
        return McpDomainSupport.text(map.get(key), max);
    }

    static String requiredText(final Map<String, Object> map, final String key, final int max) {
        return McpDomainSupport.text(map.get(key), max);
    }

    // Validated MCP physics JSON objects always have String keys.
    @SuppressWarnings("unchecked")
    static Map<String, Object> mapOf(final Object raw, final String label) {
        if (!(raw instanceof Map<?, ?> map)) throw new IllegalArgumentException(label + " must be an object");
        return (Map<String, Object>) map;
    }

    static Map<String, Object> error(final RuntimeException failure) {
        final String code = failure instanceof McpStoredAuthoringDomain.NoModel
                ? "NO_ACTIVE_MODEL"
                : failure instanceof NoSuchElementException
                        ? "NOT_FOUND"
                        : failure instanceof SecurityException
                                        || failure instanceof dev.turboism.sdk.permission.CubismPermissionException
                                ? "PERMISSION_DENIED"
                                : failure instanceof UnsupportedOperationException
                                        ? "UNAVAILABLE"
                                        : failure instanceof IllegalStateException
                                                        && "GRANT_UNAVAILABLE".equals(failure.getMessage())
                                                ? "GRANT_UNAVAILABLE"
                                                : failure instanceof IllegalArgumentException
                                                        ? "INVALID_ARGUMENT"
                                                        : "PHYSICS_FAILED";
        final String msg = failure.getMessage() == null ? code : failure.getMessage();
        return envelope(linked(entry("ok", false), entry("error", code), entry("message", msg)));
    }

    static Map<String, Object> failure(final String code, final String message) {
        return envelope(linked(entry("ok", false), entry("error", code), entry("message", message)));
    }

    static Map<String, Object> toolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final boolean readOnly,
            final boolean idempotent) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("outputSchema", outputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                readOnly,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                idempotent,
                                "openWorldHint",
                                false)));
    }

    static Map<String, Object> outputSchema() {
        final Map<String, Object> okOut = linked(
                entry("type", "object"),
                entry("properties", properties(entry("ok", constant(true)))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        final Map<String, Object> errOut = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())),
                List.of("ok", "error", "message"));
        return oneOf(okOut, errOut);
    }

    private static Map<String, Object> physicsOutputSchema() {
        final Map<String, Object> inputBindingOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("type", stringSchema()),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> outputBindingOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("vertexIndex", nonNegativeInteger()),
                        entry("type", stringSchema()),
                        entry("weight", numberSchema()),
                        entry("scale", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> groupOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("enabled", booleanSchema()),
                        entry("totalAngle", numberSchema()),
                        entry("inputCount", nonNegativeInteger()),
                        entry("outputCount", nonNegativeInteger()),
                        entry("vertexCount", nonNegativeInteger()),
                        entry("normalization", normalizationSchema()),
                        entry("inputs", array(inputBindingOut)),
                        entry("outputs", array(outputBindingOut)),
                        entry("vertices", array(vertexSchema()))),
                List.of(
                        "id",
                        "name",
                        "enabled",
                        "totalAngle",
                        "inputCount",
                        "outputCount",
                        "vertexCount",
                        "normalization",
                        "inputs",
                        "outputs",
                        "vertices"));
        final Map<String, Object> rangeOut = object(
                properties(
                        entry("min", numberSchema()), entry("default", numberSchema()), entry("max", numberSchema())),
                List.of("min", "default", "max"));
        final Map<String, Object> presetInputOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("type", stringSchema()),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema())),
                List.of("parameterId", "type", "weight", "reverse"));
        final Map<String, Object> presetVertexOut = object(
                properties(
                        entry("index", nonNegativeInteger()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("length", numberSchema())),
                List.of("index", "x", "y", "mobility", "delay", "acceleration", "length"));
        final Map<String, Object> presetOut = object(
                properties(
                        entry("key", stringSchema()),
                        entry("name", stringSchema()),
                        entry("displayName", nullableString()),
                        entry("aliasName", nullableString()),
                        entry("kind", nullableString()),
                        entry("builtIn", booleanSchema()),
                        entry("positionNormalization", nullable(rangeOut)),
                        entry("angleNormalization", nullable(rangeOut)),
                        entry("inputs", array(presetInputOut)),
                        entry("vertices", array(presetVertexOut))),
                List.of("key", "name", "builtIn", "inputs", "vertices"));
        final Map<String, Object> presetsCatalogOut = object(
                properties(
                        entry("available", booleanSchema()),
                        entry("inputPresets", array(presetOut)),
                        entry("pendulumPresets", array(presetOut))),
                List.of("available", "inputPresets", "pendulumPresets"));
        final Map<String, Object> windowStateOut = object(
                properties(
                        entry("available", booleanSchema()),
                        entry("open", booleanSchema()),
                        entry("activeTab", nullableString()),
                        entry("selectedGroupId", nullableString()),
                        entry("physicsEnabled", booleanSchema()),
                        entry("cursorTrackingEnabled", booleanSchema()),
                        entry("autoBlinkEnabled", booleanSchema()),
                        entry("breathEnabled", booleanSchema()),
                        entry("hitAreaVisible", booleanSchema()),
                        entry("physicsLogEnabled", booleanSchema()),
                        entry("angleInterpolationEnabled", booleanSchema()),
                        entry("autoUpdateMaxOutput", booleanSchema()),
                        entry("calculationFps", nullableNonNegativeInteger()),
                        entry("previewZoom", numberSchema()),
                        entry("previewMode", nullableString()),
                        entry("playing", booleanSchema()),
                        entry("loopEnabled", booleanSchema()),
                        entry("shuffleEnabled", booleanSchema()),
                        entry("fadeType", nullableString()),
                        entry("fadeDurationMs", nonNegativeInteger()),
                        entry("intervalMs", nonNegativeInteger()),
                        entry("selectedPlaylistId", nullableString()),
                        entry("selectedSceneItem", nullableString())),
                List.of("available", "open"));
        final Map<String, Object> playlistItemOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("kind", stringSchema()),
                        entry("durationSeconds", numberSchema())),
                List.of("id", "name", "kind", "durationSeconds"));
        final Map<String, Object> playlistEntryOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("items", array(playlistItemOut))),
                List.of("id", "name", "items"));
        final Map<String, Object> playlistsOut = object(
                properties(
                        entry("available", booleanSchema()),
                        entry("animationLinked", booleanSchema()),
                        entry("selectedPlaylistId", nullableString()),
                        entry("selectedSceneGroupId", nullableString()),
                        entry("playlists", array(playlistEntryOut)),
                        entry("sceneGroups", array(playlistEntryOut))),
                List.of("available", "animationLinked", "playlists", "sceneGroups"));
        final Map<String, Object> cursorBindingOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("axis", nullableString()),
                        entry("weight", numberSchema())),
                List.of("parameterId", "weight"));
        final Map<String, Object> outputAdjustmentOut = object(
                properties(
                        entry("groupId", stringSchema()),
                        entry("parameterId", stringSchema()),
                        entry("vertexIndex", nonNegativeInteger()),
                        entry("type", stringSchema()),
                        entry("previousScale", numberSchema()),
                        entry("newScale", numberSchema()),
                        entry("measuredMaxOutputPercent", numberSchema()),
                        entry("adjusted", booleanSchema())),
                List.of(
                        "groupId",
                        "parameterId",
                        "vertexIndex",
                        "type",
                        "previousScale",
                        "newScale",
                        "measuredMaxOutputPercent",
                        "adjusted"));
        final Map<String, Object> okOut = object(
                properties(
                        entry("ok", constant(true)),
                        entry("state", authoringState()),
                        entry("gravityX", numberSchema()),
                        entry("gravityY", numberSchema()),
                        entry("windX", numberSchema()),
                        entry("windY", numberSchema()),
                        entry("settingFps", nullableNonNegativeInteger()),
                        entry("groupCount", nonNegativeInteger()),
                        entry("groups", array(groupOut)),
                        entry(OUT_CURSOR_TRACKING, array(cursorBindingOut)),
                        entry(OUT_WINDOW_STATE, windowStateOut),
                        entry(OUT_PRESETS, presetsCatalogOut),
                        entry(OUT_PLAYLISTS, playlistsOut),
                        entry(OUT_OUTPUT_ADJUSTMENTS, array(outputAdjustmentOut)),
                        entry("cleanedCount", nonNegativeInteger())),
                List.of("ok", "state", "gravityX", "gravityY", "windX", "windY", "groupCount", "groups"));
        final Map<String, Object> errOut = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())),
                List.of("ok", "error", "message"));
        return oneOf(okOut, errOut);
    }

    static Map<String, Object> normalizationSchema() {
        return object(
                properties(
                        entry("positionMin", numberSchema()),
                        entry("positionDefault", numberSchema()),
                        entry("positionMax", numberSchema()),
                        entry("angleMin", numberSchema()),
                        entry("angleDefault", numberSchema()),
                        entry("angleMax", numberSchema())),
                List.of());
    }

    static Map<String, Object> inputBindingSchema() {
        return object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("type", enumSchema(SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
    }

    static Map<String, Object> outputBindingSchema() {
        return object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("vertexIndex", Map.of("type", "integer", "minimum", 0, "maximum", MAX_VERTICES - 1)),
                        entry("type", enumSchema(SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("scale", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
    }

    static Map<String, Object> vertexSchema() {
        return object(
                properties(
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("length", Map.of("type", "number", "minimum", 0)),
                        entry("radius", Map.of("type", "number", "minimum", 0))),
                List.of());
    }

    static Map<String, Object> groupSchema() {
        return object(
                properties(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("enabled", booleanSchema()),
                        entry(ARG_INPUT_PRESET, text(MAX_ID_LENGTH)),
                        entry(ARG_PENDULUM_PRESET, text(MAX_ID_LENGTH)),
                        entry(ARG_NORMALIZATION, normalizationSchema()),
                        entry(ARG_INPUTS, boundedArray(inputBindingSchema(), MAX_BINDINGS)),
                        entry(ARG_OUTPUTS, boundedArray(outputBindingSchema(), MAX_BINDINGS)),
                        entry(ARG_VERTICES, array(vertexSchema(), 2, MAX_VERTICES))),
                List.of("id"));
    }

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read physics settings"),
                entry(
                        "description",
                        "Reads active Cubism physics settings. Pendulum vertices expose length (segment length, "
                                + "above 0 for moving nodes with index 1 and higher) and radius. Outputs expose scale "
                                + "(Cubism Scale column; the default 1.0 is usually too small, so calibrate with "
                                + "boost_output or autoBoostOutput), weight (influence percent, 100 normal), "
                                + "angleScale, translationScaleX, translationScaleY, reverse, and vertexIndex. "
                                + "Optional flags add cursor tracking, simulator window state, presets, and playlists."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry(ARG_INCLUDE_CURSOR_TRACKING, booleanSchema()),
                                        entry(ARG_INCLUDE_WINDOW_STATE, booleanSchema()),
                                        entry(ARG_INCLUDE_PRESETS, booleanSchema()),
                                        entry(ARG_INCLUDE_PLAYLISTS, booleanSchema())),
                                List.of())),
                entry("outputSchema", physicsOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> applyDefinition() {
        return linked(
                entry("name", APPLY),
                entry("title", "Apply physics pendulum settings"),
                entry(
                        "description",
                        "Maintains Cubism physics groups in one native write: upsert (default), replace, delete, "
                                + "duplicate, reorder, set_enabled, separate_groups, clean_invalid, reset_fps, and "
                                + "reset_parameters. Groups accept inputPreset and pendulumPreset names, explicit "
                                + "inputs and vertices (length > 0 for moving nodes), output scale (Cubism Scale "
                                + "column) and weight (influence percent). autoBoostOutput runs Cubism's Increase "
                                + "Output calibration on affected groups."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry(ARG_MODE, enumSchema(MODES)),
                                        entry(ARG_GRAVITY_X, numberSchema()),
                                        entry(ARG_GRAVITY_Y, numberSchema()),
                                        entry(ARG_WIND_X, numberSchema()),
                                        entry(ARG_WIND_Y, numberSchema()),
                                        entry(ARG_SETTING_FPS, nullable(integer(MIN_FPS, MAX_FPS))),
                                        entry(ARG_GROUPS, boundedArray(groupSchema(), MAX_GROUPS)),
                                        entry(ARG_GROUP_IDS, boundedArray(text(MAX_ID_LENGTH), MAX_GROUPS)),
                                        entry(ARG_GROUP_ID, text(MAX_ID_LENGTH)),
                                        entry(ARG_SOURCE_GROUP_ID, text(MAX_ID_LENGTH)),
                                        entry(ARG_NEW_GROUP_ID, text(MAX_ID_LENGTH)),
                                        entry(ARG_NEW_GROUP_NAME, text(MAX_ID_LENGTH)),
                                        entry(ARG_ORDERED_GROUP_IDS, boundedArray(text(MAX_ID_LENGTH), MAX_GROUPS)),
                                        entry(ARG_ENABLED, booleanSchema()),
                                        entry(ARG_AUTO_BOOST_OUTPUT, booleanSchema())),
                                List.of())),
                entry("outputSchema", physicsOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    /** Resolves preset names once per physics write so repeated lookups share one catalog read. */
    static final class PresetLookup {
        private final PhysicsSimulatorService simulator;
        private PresetCatalog catalog;

        PresetLookup(final PhysicsSimulatorService simulator) {
            this.simulator = Objects.requireNonNull(simulator, "simulator");
        }

        PresetEntry find(final PresetKind kind, final String name) {
            if (name == null) {
                return null;
            }
            final PresetCatalog available = catalog();
            final List<PresetEntry> candidates =
                    kind == PresetKind.INPUT ? available.inputPresets() : available.pendulumPresets();
            final String wanted = name.toLowerCase(Locale.ROOT);
            for (PresetEntry preset : candidates) {
                if (matches(preset, wanted)) {
                    return preset;
                }
            }
            throw new NoSuchElementException("Unknown " + kind + " preset: " + name);
        }

        private PresetCatalog catalog() {
            if (catalog == null) {
                catalog = simulator.listPresets();
                if (!catalog.available()) {
                    throw new UnsupportedOperationException("Physics presets are unavailable on this host");
                }
            }
            return catalog;
        }

        static boolean matchesPreset(final PresetEntry preset, final String wanted) {
            final String normalizedWanted = stripPresetKeyPrefix(wanted);
            return preset.key().toLowerCase(Locale.ROOT).equals(wanted)
                    || stripPresetKeyPrefix(preset.key().toLowerCase(Locale.ROOT))
                            .equals(normalizedWanted)
                    || preset.name().toLowerCase(Locale.ROOT).equals(wanted)
                    || preset.displayName().toLowerCase(Locale.ROOT).equals(wanted)
                    || preset.aliasName().toLowerCase(Locale.ROOT).equals(wanted);
        }

        private static boolean matches(final PresetEntry preset, final String wanted) {
            return matchesPreset(preset, wanted);
        }

        private static String stripPresetKeyPrefix(final String text) {
            return text.startsWith(PRESET_KEY_PREFIX) ? text.substring(PRESET_KEY_PREFIX.length()) : text;
        }
    }

    /** Normalization ranges for one physics group. */
    record NormBounds(
            float positionMin,
            float positionDefault,
            float positionMax,
            float angleMin,
            float angleDefault,
            float angleMax) {

        static NormBounds defaults() {
            return new NormBounds(
                    DEFAULT_NORM_MIN,
                    DEFAULT_NORM_VALUE,
                    DEFAULT_NORM_MAX,
                    DEFAULT_NORM_MIN,
                    DEFAULT_NORM_VALUE,
                    DEFAULT_NORM_MAX);
        }
    }
}
