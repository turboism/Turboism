package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Bridges {@link PhysicsSimulatorService} to Cubism's native Physics Simulator, preset store,
 * simulation evaluator, {@code .physics3.json} codec, and live simulator window.
 *
 * <p>Every host class name, member name, limit, and diagnostic is a constant so a Cubism revision
 * changes this file and nothing else. Member resolution happens per call through
 * {@link MethodHandleCache}; resolution failures fail closed with
 * {@link UnsupportedOperationException} instead of degrading into silent no-ops.</p>
 */
public final class NativePhysicsSimulatorBridge {

    static final String APP_CLASS = "com.live2d.cubism.CEAppCtrl";

    static final String COMPANION_FIELD = "Companion";
    static final String APP_INSTANCE_GETTER = hostSymbol("appInstanceGetter");
    static final String CURRENT_VIEW_GETTER = "getCurrentViewContext";
    static final String MODEL_VIEW_CLASS = "com.live2d.cubism.view.context.CEViewContext_ModelingView";
    static final String GET_DOC = "getDoc";
    static final String GET_MODEL = "getModel";
    static final String GET_SOURCE = "getSource";
    static final String PHYSICS_SETTINGS_SET_GETTER = "getPhysicsSettingsSourceSet";
    static final String PARAMETER_SET_GETTER = "getParameterSet";
    static final String PARAMETER_SOURCE_SET_GETTER = "getParameterSourceSet";
    static final String UPDATE_MODEL_INSTANCES = "updateModelInstances";

    static final String PHYSICS_SETTINGS_SOURCE_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsSettingsSource";
    static final String PHYSICS_SETTINGS_SET_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsSettingsSourceSet";
    static final String PHYSICS_SETTING_ID_CLASS = "com.live2d.cubism.doc.model.id.CPhysicsSettingId";
    static final String PARAMETER_SET_CLASS = "com.live2d.cubism.doc.model.param.CParameterSet";
    static final String PARAMETER_GUID_CLASS = "com.live2d.type.CParameterGuid";

    static final String SETUP = "setup";
    static final String GET_SOURCES = "getSources";
    static final String ADD_SOURCE = "add";
    static final String GET_ID = "getId";
    static final String ID_STRING = "getIdString";
    static final String GET_NAME = "getName";
    static final String SET_NAME = "setName";
    static final String SET_ENABLE = "setEnable";
    static final String GET_ENABLE = "getEnable";
    static final String GET_GUID = "getGuid";
    static final String GUID_VALUE = "getUuidString";
    static final String GET_GRAVITY = "getGravity";
    static final String GET_WIND = "getWind";
    static final String GET_SETTING_FPS = "getSettingFPS";
    static final String SET_SETTING_FPS = "setSettingFPS";
    static final String GET_INPUTS = "getInputs";
    static final String GET_OUTPUTS = "getOutputs";
    static final String GET_VERTICES = "getVertices";
    static final String GET_TOTAL_ANGLE = "getTotalAngle";
    static final String GET_PARAMETERS = "getParameters";
    static final String GET_DEFAULT_VALUE = "getDefaultValue";
    static final String GET_MIN_VALUE = "getMinValue";
    static final String GET_MAX_VALUE = "getMaxValue";
    static final String GET_VALUE = "getValue";
    static final String GET_TYPE = "getType";
    static final String GET_WEIGHT = "getWeight";
    static final String IS_REVERSE = "isReverse";
    static final String GET_ANGLE_SCALE = "getAngleScale";
    static final String GET_TRANSLATION_SCALE = "getTranslationScale";
    static final String GET_VERTEX_INDEX = "getVertexIndex";
    static final String GET_DESTINATION = "getDestination";
    static final String GET_POSITION = "getPosition";
    static final String GET_MOBILITY = "getMobility";
    static final String GET_DELAY = "getDelay";
    static final String GET_ACCELERATION = "getAcceleration";
    static final String GET_RADIUS = "getRadius";
    static final String GET_X = "getX";
    static final String GET_Y = "getY";

    static final String TYPE_X = "X";
    static final String TYPE_Y = "Y";
    static final String TYPE_ANGLE = "ANGLE";
    static final String ENUM_Y = "SRC_TO_Y";
    static final String ENUM_ANGLE = "SRC_TO_G_ANGLE";

    static final String NORMALIZATION_POSITION_MIN = "getNormalizedPositionValueMin";
    static final String NORMALIZATION_POSITION_DEFAULT = "getNormalizedPositionDefaultValue";
    static final String NORMALIZATION_POSITION_MAX = "getNormalizedPositionValueMax";
    static final String NORMALIZATION_ANGLE_MIN = "getNormalizedAngleValueMin";
    static final String NORMALIZATION_ANGLE_DEFAULT = "getNormalizedAngleDefaultValue";
    static final String NORMALIZATION_ANGLE_MAX = "getNormalizedAngleValueMax";

    static final int APPEND_SOURCE_INDEX = -1;
    static final float DEFAULT_NORMALIZATION_MIN = -10.0F;
    static final float DEFAULT_NORMALIZATION_DEFAULT = 0.0F;
    static final float DEFAULT_NORMALIZATION_MAX = 10.0F;
    static final float DEFAULT_WEIGHT = 100.0F;
    static final float DEFAULT_SCALE = 1.0F;
    static final float DEFAULT_MOBILITY = 0.9F;
    static final float DEFAULT_DELAY = 0.9F;
    static final float DEFAULT_ACCELERATION = 1.0F;
    static final float DEFAULT_RADIUS = 10.0F;
    static final int DEFAULT_OUTPUT_VERTEX_INDEX = 1;
    static final int DEFAULT_CALCULATION_FPS = 120;

    static final String UNAVAILABLE = "Native Physics Simulator service is unavailable";

    /** Sentinel distinguishing an absent arity overload from a host method that returned null. */
    private static final Object MISSING = new Object();

    private static final System.Logger LOGGER = System.getLogger(NativePhysicsSimulatorBridge.class.getName());
    private static final String DEFAULT_MODEL_IDENTITY = "active-model";

    private static volatile WeakReference<ClassLoader> hostLoader = new WeakReference<>(null);
    private static volatile String cubismVersion;
    private static volatile PhysicsAuthoringRuntime authoringRuntime;
    private static volatile PhysicsSettingsLifecycleEvents lifecycleEvents;
    private static volatile Supplier<String> modelIdentitySupplier;

    private NativePhysicsSimulatorBridge() {}

    /**
     * Connects the verified host class loader so native physics classes can be resolved.
     *
     * @param loader the loader
     */
    public static void connect(final ClassLoader loader) {
        connect(loader, null);
    }

    /**
     * Connects the verified host class loader and reviewed Cubism version for symbol resolution.
     *
     * @param loader the verified host class loader
     * @param version the admitted Cubism Editor version, or {@code null} when unknown
     */
    public static void connect(final ClassLoader loader, final String version) {
        hostLoader = new WeakReference<>(Objects.requireNonNull(loader));
        cubismVersion = version == null || version.isBlank() ? null : version;
    }

    /**
     * Updates the reviewed Cubism version associated with the active host connection.
     *
     * @param version the admitted Cubism Editor version, or {@code null} when unknown
     */
    public static void setHostCubismVersion(final String version) {
        cubismVersion = version == null || version.isBlank() ? null : version;
    }

    /** Returns the reviewed Cubism version of the active host connection, or {@code null} when unknown. */
    static String cubismVersion() {
        return cubismVersion;
    }

    /**
     * Connects the verified authoring transaction runtime for document-mutating simulator writes.
     *
     * @param runtime the runtime
     */
    public static void connectAuthoringRuntime(final PhysicsAuthoringRuntime runtime) {
        authoringRuntime = runtime;
    }

    /**
     * Connects the session {@link PhysicsSettingsLifecycleEvents} publisher and active model
     * identity resolver for document-mutating simulator writes.
     *
     * @param events session physics-settings lifecycle publisher, or {@code null} to clear
     * @param identitySupplier supplier resolving the active logical model identity, or {@code null}
     */
    public static void connectLifecycleEvents(
            final PhysicsSettingsLifecycleEvents events, final Supplier<String> identitySupplier) {
        lifecycleEvents = events;
        modelIdentitySupplier = identitySupplier;
    }

    /** Disconnects the session physics-settings lifecycle publisher and identity resolver. */
    public static void disconnectLifecycleEvents() {
        lifecycleEvents = null;
        modelIdentitySupplier = null;
    }

    /** Disconnects the active authoring transaction runtime when a host connection releases. */
    public static void disconnectAuthoringRuntime() {
        authoringRuntime = null;
        cubismVersion = null;
        lifecycleEvents = null;
        modelIdentitySupplier = null;
    }

    static PhysicsSettingsLifecycleEvents lifecycleEvents() {
        return lifecycleEvents;
    }

    static String resolveModelIdentity() {
        final Supplier<String> supplier = modelIdentitySupplier;
        if (supplier != null) {
            try {
                final String identity = supplier.get();
                if (identity != null && !identity.isBlank()) {
                    return identity;
                }
            } catch (RuntimeException failure) {
                LOGGER.log(
                        System.Logger.Level.WARNING,
                        "Failed to resolve active model identity for physics write; falling back to '"
                                + DEFAULT_MODEL_IDENTITY
                                + "'.",
                        failure);
            }
        }
        return DEFAULT_MODEL_IDENTITY;
    }

    static PhysicsAuthoringRuntime requireAuthoringRuntime() {
        final PhysicsAuthoringRuntime runtime = authoringRuntime;
        if (runtime == null) {
            throw new UnsupportedOperationException(
                    "Physics authoring requires a verified authoring transaction runtime.");
        }
        return runtime;
    }

    /**
     * Reports whether a host class loader is connected; every operation fails closed without one.
     *
     * @return {@code true} if is connected
     */
    public static boolean isConnected() {
        return hostLoader.get() != null;
    }

    /**
     * Registers a constructed Physics Simulator preview panel for live window discovery.
     *
     * @param previewPanel the preview panel
     */
    public static void registerPreviewPanel(final Object previewPanel) {
        NativePhysicsWindowController.registerPreviewPanel(previewPanel);
    }

    /**
     * Lists Cubism's built-in and user-defined physics presets.
     *
     * @return the list presets
     */
    public static PhysicsSimulatorService.PresetCatalog listPresets() {
        requireHost();
        return NativePhysicsPresetStore.listPresets();
    }

    /**
     * Creates one user-defined physics preset and persists the merged store.
     *
     * @param request the request
     * @return the created preset
     */
    public static PhysicsSimulatorService.PresetEntry createPreset(
            final PhysicsSimulatorService.CreatePresetRequest request) {
        requireHost();
        return NativePhysicsPresetStore.createPreset(request);
    }

    /**
     * Overwrites one user-defined physics preset and persists the merged store.
     *
     * @param request the request
     * @return the update preset
     */
    public static PhysicsSimulatorService.PresetEntry updatePreset(
            final PhysicsSimulatorService.CreatePresetRequest request) {
        requireHost();
        return NativePhysicsPresetStore.updatePreset(request);
    }

    /**
     * Renames one user-defined physics preset and persists the merged store.
     *
     * @param kind the kind
     * @param currentName the current name
     * @param newName the new name
     * @return the rename preset
     */
    public static PhysicsSimulatorService.PresetEntry renamePreset(
            final PhysicsSimulatorService.PresetKind kind, final String currentName, final String newName) {
        requireHost();
        return NativePhysicsPresetStore.renamePreset(kind, currentName, newName);
    }

    /**
     * Deletes one user-defined physics preset and persists the merged store.
     *
     * @param kind the kind
     * @param name the name
     * @return {@code true} if delete preset succeeds
     */
    public static boolean deletePreset(final PhysicsSimulatorService.PresetKind kind, final String name) {
        requireHost();
        return NativePhysicsPresetStore.deletePreset(kind, name);
    }

    /**
     * Imports a Cubism preset XML payload into the merged store.
     *
     * @param xmlBytes the xml bytes
     * @return the import presets xml
     */
    public static PhysicsSimulatorService.PresetCatalog importPresetsXml(final byte[] xmlBytes) {
        requireHost();
        return NativePhysicsPresetStore.importPresetsXml(xmlBytes);
    }

    /**
     * Exports the merged preset store as a Cubism preset XML payload.
     *
     * @return the export presets xml
     */
    public static byte[] exportPresetsXml() {
        requireHost();
        return NativePhysicsPresetStore.exportPresetsXml();
    }

    /**
     * Resets one preset category back to Cubism factory defaults.
     *
     * @param kind the kind
     * @return the reset presets
     */
    public static PhysicsSimulatorService.PresetCatalog resetPresets(final PhysicsSimulatorService.PresetKind kind) {
        requireHost();
        return NativePhysicsPresetStore.resetPresets(kind);
    }

    /**
     * Applies input and/or pendulum presets to a physics group of the active model.
     *
     * @param request the request
     * @return the apply preset
     */
    public static PhysicsSettings applyPreset(final PhysicsSimulatorService.ApplyPresetRequest request) {
        requireHost();
        return NativePhysicsPresetStore.applyPreset(request);
    }

    /**
     * Sweeps deterministic input excitations across physics groups and reports output peaks.
     *
     * @param request the request
     * @return the simulate
     */
    public static PhysicsSimulatorService.SimulationResult simulate(
            final PhysicsSimulatorService.SimulationRequest request) {
        requireHost();
        return NativePhysicsSimulationEngine.simulate(request);
    }

    /**
     * Runs a deterministic 60Hz transient or hold-and-release physics audit on the active model.
     *
     * @param request transient simulation request
     * @return deterministic transient simulation result
     */
    public static PhysicsSimulatorService.TransientSimulationResult simulateTransient(
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        requireHost();
        return NativePhysicsSimulationEngine.simulateTransient(request);
    }

    /**
     * Asynchronously runs a deterministic 60Hz transient or hold-and-release physics audit on the
     * active model using cooperative event-driven EDT slicing.
     *
     * @param request transient simulation request
     * @return completion stage yielding the deterministic transient simulation result
     */
    public static java.util.concurrent.CompletionStage<PhysicsSimulatorService.TransientSimulationResult>
            simulateTransientAsync(final PhysicsSimulatorService.TransientSimulationRequest request) {
        requireHost();
        return NativePhysicsSimulationEngine.simulateTransientAsync(request);
    }

    /**
     * Boosts, reduces, fits, or resets physics output scale factors.
     *
     * @param request the request
     * @return the adjust output scale
     */
    public static PhysicsSimulatorService.OutputAdjustmentResult adjustOutputScale(
            final PhysicsSimulatorService.OutputAdjustmentRequest request) {
        requireHost();
        return NativePhysicsSimulationEngine.adjustOutputScale(request);
    }

    /**
     * Replaces the active model physics settings from a {@code .physics3.json} payload.
     *
     * @param jsonBytes the json bytes
     * @return the import physics json
     */
    public static PhysicsSimulatorService.PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
        requireHost();
        return NativePhysicsSimulationEngine.importPhysicsJson(jsonBytes);
    }

    /**
     * Exports the active model physics settings as {@code .physics3.json} text.
     *
     * @param includeFps whether include fps
     * @return the export physics json
     */
    public static PhysicsSimulatorService.PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
        requireHost();
        return NativePhysicsSimulationEngine.exportPhysicsJson(includeFps);
    }

    /**
     * Resets the active model physics calculation FPS to Cubism's default value.
     *
     * @return the reset calculation fps
     */
    public static int resetCalculationFps() {
        requireHost();
        return NativePhysicsSimulationEngine.resetCalculationFps();
    }

    /**
     * Removes physics bindings that reference parameters missing from the active model.
     *
     * @return the clean invalid parameters
     */
    public static int cleanInvalidParameters() {
        requireHost();
        return NativePhysicsSimulationEngine.cleanInvalidParameters();
    }

    /**
     * Reads cursor-tracking parameter bindings of the active model.
     *
     * @return the cursor tracking settings
     */
    public static List<PhysicsSimulatorService.CursorTrackingBinding> cursorTrackingSettings() {
        requireHost();
        return NativePhysicsWindowController.cursorTrackingSettings();
    }

    /**
     * Replaces cursor-tracking parameter bindings of the active model.
     *
     * @param bindings the bindings
     * @return the replace cursor tracking settings
     */
    public static List<PhysicsSimulatorService.CursorTrackingBinding> replaceCursorTrackingSettings(
            final List<PhysicsSimulatorService.CursorTrackingBinding> bindings) {
        requireHost();
        return NativePhysicsWindowController.replaceCursorTrackingSettings(bindings);
    }

    /** Resets every parameter of the active model to its default value. */
    public static void resetParametersToDefault() {
        requireHost();
        NativePhysicsWindowController.resetParametersToDefault();
    }

    /**
     * Reads the state of the live Physics Simulator window.
     *
     * @return the window state
     */
    public static PhysicsSimulatorService.SimulatorWindowState windowState() {
        requireHost();
        return NativePhysicsWindowController.windowState();
    }

    /**
     * Opens Cubism's Physics Simulator window without blocking the caller.
     *
     * @return the open window
     */
    public static PhysicsSimulatorService.SimulatorWindowState openWindow() {
        requireHost();
        return NativePhysicsWindowController.openWindow();
    }

    /**
     * Closes Cubism's Physics Simulator window when it is open.
     *
     * @return {@code true} if close window succeeds
     */
    public static boolean closeWindow() {
        requireHost();
        return NativePhysicsWindowController.closeWindow();
    }

    /**
     * Applies menu, preview, and playback controls to the live Physics Simulator window.
     *
     * @param request the request
     * @return the configure window
     */
    public static PhysicsSimulatorService.SimulatorWindowState configureWindow(
            final PhysicsSimulatorService.WindowControlRequest request) {
        requireHost();
        return NativePhysicsWindowController.configureWindow(request);
    }

    /**
     * Reads playlists and scene groups of the linked animation document.
     *
     * @return the playlists
     */
    public static PhysicsSimulatorService.PlaylistCatalog playlists() {
        requireHost();
        return NativeSceneBlendingBridge.playlists();
    }

    /**
     * Mutates playlists or scene groups of the linked animation document.
     *
     * @param request the request
     * @return the manage playlists
     */
    public static PhysicsSimulatorService.PlaylistCatalog managePlaylists(
            final PhysicsSimulatorService.PlaylistMutationRequest request) {
        requireHost();
        return NativeSceneBlendingBridge.managePlaylists(request);
    }

    /**
     * Reads the active model's random-pose preset configuration.
     *
     * @return the current random-pose catalog
     */
    public static PhysicsSimulatorService.RandomPoseCatalog randomPoseConfig() {
        requireHost();
        return NativeRandomPoseBridge.randomPoseConfig();
    }

    /**
     * Updates the active model's random-pose preset configuration.
     *
     * @param request the random-pose update request
     * @return the refreshed random-pose catalog
     */
    public static PhysicsSimulatorService.RandomPoseCatalog updateRandomPoseConfig(
            final PhysicsSimulatorService.RandomPoseUpdateRequest request) {
        requireHost();
        return NativeRandomPoseBridge.updateRandomPoseConfig(request);
    }

    /**
     * Executes random pose randomization on enabled parameters of the selected or active preset.
     *
     * @param presetIndex optional 0-based preset index, or {@code null} to use the active preset
     * @return the list of randomized parameter IDs
     */
    public static List<String> executeRandomPose(final Integer presetIndex) {
        requireHost();
        return NativeRandomPoseBridge.executeRandomPose(presetIndex);
    }

    static void requireHost() {
        if (hostLoader.get() == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
    }

    static ClassLoader requireLoader() {
        final ClassLoader loader = hostLoader.get();
        if (loader == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        return loader;
    }

    /** Snapshots the active modeling document surface required by every physics operation. */
    static HostContext hostContext() {
        final ClassLoader loader = requireLoader();
        final Class<?> appType = type(loader, APP_CLASS);
        final Object app = invoke(getStaticField(appType, COMPANION_FIELD), APP_INSTANCE_GETTER);
        if (app == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object view = invoke(app, CURRENT_VIEW_GETTER);
        if (view == null || !type(loader, MODEL_VIEW_CLASS).isInstance(view)) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object document = invoke(view, GET_DOC);
        final Object model = invoke(view, GET_MODEL);
        if (model == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object source = invoke(model, GET_SOURCE);
        if (source == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Object settingsSet = invoke(source, PHYSICS_SETTINGS_SET_GETTER);
        final Object parameterSet = invoke(model, PARAMETER_SET_GETTER);
        return new HostContext(loader, app, view, document, model, source, settingsSet, parameterSet);
    }

    /** Projects the live {@code CPhysicsSettingsSourceSet} into the SDK physics document view. */
    static PhysicsSettings projectPhysicsSettings(final HostContext context) {
        final Object settingsSet = context.settingsSet();
        final Object gravity = invoke(settingsSet, GET_GRAVITY);
        final Object wind = invoke(settingsSet, GET_WIND);
        final Object rawFps = invoke(settingsSet, GET_SETTING_FPS);
        final Integer fps = rawFps instanceof Integer value ? value : null;
        final float gravityX = readVectorComponent(gravity, GET_X);
        final float gravityY = readVectorComponent(gravity, GET_Y);
        final float windX = readVectorComponent(wind, GET_X);
        final float windY = readVectorComponent(wind, GET_Y);
        final Map<String, ParameterId> parametersByGuid = parametersByGuid(context);
        final List<PhysicsSettingsSource> sources = new ArrayList<>();
        for (final Object rawSource : asList(invoke(settingsSet, GET_SOURCES))) {
            if (rawSource == null) {
                continue;
            }
            sources.add(projectSettingsSource(rawSource, parametersByGuid));
        }
        return new PhysicsSettings() {
            @Override
            public float gravityX() {
                return gravityX;
            }

            @Override
            public float gravityY() {
                return gravityY;
            }

            @Override
            public float windX() {
                return windX;
            }

            @Override
            public float windY() {
                return windY;
            }

            @Override
            public Integer settingFps() {
                return fps;
            }

            @Override
            public List<PhysicsSettingsSource> sources() {
                return List.copyOf(sources);
            }
        };
    }

    /** Maps every live parameter GUID to the SDK parameter identity. */
    static Map<String, ParameterId> parametersByGuid(final HostContext context) {
        final Map<String, ParameterId> byGuid = new LinkedHashMap<>();
        final Object parameterSet = context.parameterSet();
        if (parameterSet == null) {
            return byGuid;
        }
        for (final Object parameter : asList(invoke(parameterSet, GET_PARAMETERS))) {
            if (parameter == null) {
                continue;
            }
            final Object rawGuid = invoke(parameter, GET_GUID);
            final Object rawValue = rawGuid == null ? null : invoke(rawGuid, GUID_VALUE);
            final Object rawId = invoke(parameter, GET_ID);
            final Object idValue = rawId == null ? null : invoke(rawId, ID_STRING);
            if (rawValue instanceof String guid && idValue instanceof String id && !id.isBlank()) {
                byGuid.putIfAbsent(guid, new ParameterId(id));
            }
        }
        return byGuid;
    }

    /** Returns the display name of a physics group, preferring the authored name over the id. */
    static String groupIdOf(final Object rawSource) {
        final Object id = invoke(rawSource, GET_ID);
        final Object idValue = id == null ? null : invoke(id, ID_STRING);
        return idValue instanceof String text ? text : "";
    }

    static String groupNameOf(final Object rawSource) {
        final Object name = invoke(rawSource, GET_NAME);
        return name instanceof String text ? text : "";
    }

    static String typeNameOf(final Object enumValue) {
        if (!(enumValue instanceof Enum<?> value)) {
            return TYPE_X;
        }
        return switch (value.name()) {
            case ENUM_Y -> TYPE_Y;
            case ENUM_ANGLE -> TYPE_ANGLE;
            default -> TYPE_X;
        };
    }

    static float effectiveScaleOf(final Object output) {
        final String type = typeNameOf(invoke(output, GET_TYPE));
        if (TYPE_ANGLE.equals(type)) {
            return readFloat(invoke(output, GET_ANGLE_SCALE), DEFAULT_SCALE);
        }
        final Object translation = invoke(output, GET_TRANSLATION_SCALE);
        return readVectorComponent(translation, TYPE_Y.equals(type) ? GET_Y : GET_X);
    }

    static void writeEffectiveScale(final Object output, final float scale) {
        final String type = typeNameOf(invoke(output, GET_TYPE));
        if (TYPE_ANGLE.equals(type)) {
            setNumber(output, "setAngleScale", scale);
            return;
        }
        final Object translation = invoke(output, GET_TRANSLATION_SCALE);
        if (translation == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        if (TYPE_Y.equals(type)) {
            setNumber(translation, "setY", scale);
        } else {
            setNumber(translation, "setX", scale);
        }
    }

    private static PhysicsSettingsSource projectSettingsSource(
            final Object rawSource, final Map<String, ParameterId> parametersByGuid) {
        final String id = groupIdOf(rawSource);
        final String name = groupNameOf(rawSource);
        final boolean enabled = readBoolean(invoke(rawSource, GET_ENABLE), true);
        final float positionMin = readFloat(invoke(rawSource, NORMALIZATION_POSITION_MIN), DEFAULT_NORMALIZATION_MIN);
        final float positionDefault =
                readFloat(invoke(rawSource, NORMALIZATION_POSITION_DEFAULT), DEFAULT_NORMALIZATION_DEFAULT);
        final float positionMax = readFloat(invoke(rawSource, NORMALIZATION_POSITION_MAX), DEFAULT_NORMALIZATION_MAX);
        final float angleMin = readFloat(invoke(rawSource, NORMALIZATION_ANGLE_MIN), DEFAULT_NORMALIZATION_MIN);
        final float angleDefault =
                readFloat(invoke(rawSource, NORMALIZATION_ANGLE_DEFAULT), DEFAULT_NORMALIZATION_DEFAULT);
        final float angleMax = readFloat(invoke(rawSource, NORMALIZATION_ANGLE_MAX), DEFAULT_NORMALIZATION_MAX);
        final float totalAngle = readFloat(invoke(rawSource, GET_TOTAL_ANGLE), DEFAULT_NORMALIZATION_DEFAULT);
        final List<PhysicsSettings.InputBinding> inputs = new ArrayList<>();
        for (final Object rawInput : asList(invoke(rawSource, GET_INPUTS))) {
            final ParameterId parameterId = parametersByGuid.get(guidValue(invoke(rawInput, GET_SOURCE)));
            if (parameterId == null) {
                continue;
            }
            final Object translation = invoke(rawInput, GET_TRANSLATION_SCALE);
            inputs.add(new PhysicsSettings.InputBinding(
                    parameterId,
                    typeNameOf(invoke(rawInput, GET_TYPE)),
                    readFloat(invoke(rawInput, GET_WEIGHT), DEFAULT_WEIGHT),
                    readBoolean(invoke(rawInput, IS_REVERSE), false),
                    readFloat(invoke(rawInput, GET_ANGLE_SCALE), DEFAULT_SCALE),
                    readVectorComponent(translation, GET_X),
                    readVectorComponent(translation, GET_Y)));
        }
        final List<PhysicsSettings.OutputBinding> outputs = new ArrayList<>();
        for (final Object rawOutput : asList(invoke(rawSource, GET_OUTPUTS))) {
            final ParameterId parameterId = parametersByGuid.get(guidValue(invoke(rawOutput, GET_DESTINATION)));
            if (parameterId == null) {
                continue;
            }
            final Object translation = invoke(rawOutput, GET_TRANSLATION_SCALE);
            outputs.add(new PhysicsSettings.OutputBinding(
                    parameterId,
                    readInt(invoke(rawOutput, GET_VERTEX_INDEX), DEFAULT_OUTPUT_VERTEX_INDEX),
                    typeNameOf(invoke(rawOutput, GET_TYPE)),
                    readFloat(invoke(rawOutput, GET_WEIGHT), DEFAULT_WEIGHT),
                    readBoolean(invoke(rawOutput, IS_REVERSE), false),
                    readFloat(invoke(rawOutput, GET_ANGLE_SCALE), DEFAULT_SCALE),
                    readVectorComponent(translation, GET_X),
                    readVectorComponent(translation, GET_Y)));
        }
        final List<PhysicsSettings.PendulumVertex> vertices = new ArrayList<>();
        for (final Object rawVertex : asList(invoke(rawSource, GET_VERTICES))) {
            final Object position = invoke(rawVertex, GET_POSITION);
            vertices.add(new PhysicsSettings.PendulumVertex(
                    readVectorComponent(position, GET_X),
                    readVectorComponent(position, GET_Y),
                    readFloat(invoke(rawVertex, GET_MOBILITY), DEFAULT_MOBILITY),
                    readFloat(invoke(rawVertex, GET_DELAY), DEFAULT_DELAY),
                    readFloat(invoke(rawVertex, GET_ACCELERATION), DEFAULT_ACCELERATION),
                    Math.max(0.0F, readFloat(invoke(rawVertex, GET_RADIUS), DEFAULT_RADIUS))));
        }
        return new PhysicsSettingsSource() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean enabled() {
                return enabled;
            }

            @Override
            public float totalAngle() {
                return totalAngle;
            }

            @Override
            public int inputCount() {
                return inputs.size();
            }

            @Override
            public int outputCount() {
                return outputs.size();
            }

            @Override
            public int vertexCount() {
                return vertices.size();
            }

            @Override
            public float normalizationPositionMin() {
                return positionMin;
            }

            @Override
            public float normalizationPositionDefault() {
                return positionDefault;
            }

            @Override
            public float normalizationPositionMax() {
                return positionMax;
            }

            @Override
            public float normalizationAngleMin() {
                return angleMin;
            }

            @Override
            public float normalizationAngleDefault() {
                return angleDefault;
            }

            @Override
            public float normalizationAngleMax() {
                return angleMax;
            }

            @Override
            public List<PhysicsSettings.InputBinding> inputs() {
                return List.copyOf(inputs);
            }

            @Override
            public List<PhysicsSettings.OutputBinding> outputs() {
                return List.copyOf(outputs);
            }

            @Override
            public List<PhysicsSettings.PendulumVertex> vertices() {
                return List.copyOf(vertices);
            }
        };
    }

    static String guidValue(final Object rawGuid) {
        if (rawGuid == null) {
            return "";
        }
        final Object value = invoke(rawGuid, GUID_VALUE);
        return value instanceof String text ? text : "";
    }

    static List<?> asList(final Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    static Class<?> type(final ClassLoader loader, final String name) {
        try {
            return HostClassCache.load(loader, name, false);
        } catch (ClassNotFoundException failure) {
            throw new UnsupportedOperationException("Cubism physics class unavailable: " + name, failure);
        }
    }

    static Object getStaticField(final Class<?> owner, final String name) {
        try {
            return HostHandleBinder.findField(owner, name).get(null);
        } catch (IllegalAccessException | NullPointerException failure) {
            throw new UnsupportedOperationException(
                    "Cubism physics field unavailable: " + owner.getSimpleName() + "." + name, failure);
        }
    }

    static Object getField(final Object target, final String name) {
        if (target == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final java.lang.reflect.Field field = HostHandleBinder.findField(target.getClass(), name);
        if (field == null) {
            throw new UnsupportedOperationException(
                    "Cubism physics field unavailable: " + target.getClass().getSimpleName() + "." + name);
        }
        try {
            return field.get(target);
        } catch (IllegalAccessException failure) {
            throw new UnsupportedOperationException("Cubism physics field is not readable: " + name, failure);
        }
    }

    static boolean setField(final Object target, final String name, final Object value) {
        if (target == null) {
            return false;
        }
        final java.lang.reflect.Field field = HostHandleBinder.findField(target.getClass(), name);
        if (field == null) {
            return false;
        }
        try {
            field.set(target, value);
            return true;
        } catch (IllegalAccessException failure) {
            throw new UnsupportedOperationException("Cubism physics field is not writable: " + name, failure);
        }
    }

    /**
     * Instantiates {@code owner} by exact parameter types, then by arity for obfuscated shapes.
     *
     * <p>The arity fallback keeps bridge code independent of a constructor's declared wrapper
     * types; a mismatch still fails closed with {@link UnsupportedOperationException}.</p>
     */
    static Object newInstance(final Class<?> owner, final Class<?>[] parameterTypes, final Object... arguments) {
        try {
            final Constructor<?> constructor = HostHandleBinder.declaredConstructorMember(owner, parameterTypes);
            HostHandleBinder.open(constructor);
            return HostHandleBinder.newInstance(constructor, arguments);
        } catch (NoSuchMethodException missing) {
            return newInstanceByArity(owner, missing, arguments);
        } catch (ReflectiveOperationException failure) {
            throw new UnsupportedOperationException(
                    "Failed to instantiate Cubism physics object: " + owner.getName(), failure);
        }
    }

    private static Object newInstanceByArity(
            final Class<?> owner, final NoSuchMethodException missing, final Object... arguments) {
        for (final Constructor<?> candidate : owner.getDeclaredConstructors()) {
            if (candidate.getParameterCount() != arguments.length
                    || !isAssignable(candidate.getParameterTypes(), arguments)) {
                continue;
            }
            try {
                HostHandleBinder.open(candidate);
                return HostHandleBinder.newInstance(candidate, arguments);
            } catch (ReflectiveOperationException failure) {
                throw new UnsupportedOperationException(
                        "Failed to instantiate Cubism physics object: " + owner.getName(), failure);
            }
        }
        throw new UnsupportedOperationException("Cubism physics constructor unavailable: " + owner.getName(), missing);
    }

    /**
     * Invokes {@code receiver.method(args)} by exact parameter types, then by name and arity.
     *
     * <p>The arity fallback keeps obfuscated single-letter members usable when a reviewed
     * descriptor differs only in boxing, in a package-private subtype, or when an argument is
     * {@code null} and therefore carries no parameter type.</p>
     */
    static Object invoke(final Object receiver, final String methodName, final Object... args) {
        if (receiver == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Class<?> owner = receiver.getClass();
        Throwable exactMiss = null;
        if (hasNoNullArgument(args)) {
            try {
                final Class<?>[] types = new Class<?>[args.length];
                for (int index = 0; index < args.length; index++) {
                    types[index] = args[index].getClass();
                }
                return HostHandleBinder.invokeMethod(findExactMethod(owner, methodName, types), receiver, args);
            } catch (NoSuchMethodException | IllegalAccessException failure) {
                exactMiss = failure;
            } catch (InvocationTargetException failure) {
                throw unwrap(methodName, failure);
            }
        }
        final Object fallback = invokeByArity(receiver, methodName, args);
        if (fallback != MISSING) {
            return fallback;
        }
        throw new UnsupportedOperationException(
                "Cubism physics method unavailable: " + owner.getSimpleName() + "." + methodName, exactMiss);
    }

    private static Method findExactMethod(final Class<?> owner, final String methodName, final Class<?>... types)
            throws NoSuchMethodException {
        return MethodHandleCache.method(owner, methodName, types);
    }

    static Method resolveZeroArgMethod(final Object receiver, final String methodName) {
        if (receiver == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Class<?> owner = receiver.getClass();
        try {
            return HostHandleBinder.open(findExactMethod(owner, methodName));
        } catch (NoSuchMethodException missing) {
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + owner.getSimpleName() + "." + methodName, missing);
        }
    }

    private static boolean hasNoNullArgument(final Object[] args) {
        for (final Object argument : args) {
            if (argument == null) {
                return false;
            }
        }
        return true;
    }

    static Method resolveFloatSetter(final Object receiver, final String methodName) {
        if (receiver == null) {
            throw new UnsupportedOperationException(UNAVAILABLE);
        }
        final Class<?> owner = receiver.getClass();
        try {
            return HostHandleBinder.open(MethodHandleCache.method(owner, methodName, float.class));
        } catch (NoSuchMethodException exactMiss) {
            final Method candidate = findByArity(owner, methodName, Float.valueOf(0.0F));
            if (candidate != null) {
                return HostHandleBinder.open(candidate);
            }
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + owner.getSimpleName() + "." + methodName, exactMiss);
        }
    }

    /**
     * Invokes a single-argument {@code float} setter/mutator by exact primitive signature first,
     * falling back to arity matching if a host revision declares a boxed {@link Float} parameter.
     */
    static Object invokeFloat(final Object receiver, final String methodName, final float value) {
        final Method method = resolveFloatSetter(receiver, methodName);
        try {
            return HostHandleBinder.invokeMethod(method, receiver, Float.valueOf(value));
        } catch (IllegalAccessException failure) {
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + receiver.getClass().getSimpleName() + "." + methodName,
                    failure);
        } catch (InvocationTargetException failure) {
            throw unwrap(methodName, failure);
        }
    }

    static RuntimeException unwrap(final String methodName, final InvocationTargetException failure) {
        if (failure.getCause() instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure.getCause() instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("Cubism physics invocation failed: " + methodName, failure.getCause());
    }

    static void setNumber(final Object receiver, final String methodName, final float value) {
        invokeFloat(receiver, methodName, value);
    }

    private static Method findByArity(final Class<?> owner, final String methodName, final Object... args) {
        for (final Method candidate : MethodHandleCache.overloads(owner, methodName, args.length)) {
            if (isAssignable(candidate.getParameterTypes(), args)) {
                return candidate;
            }
        }
        return null;
    }

    private static Object invokeByArity(final Object receiver, final String methodName, final Object... args) {
        final Method candidate = findByArity(receiver.getClass(), methodName, args);
        if (candidate == null) {
            return MISSING;
        }
        try {
            HostHandleBinder.open(candidate);
            return HostHandleBinder.invokeMethod(candidate, receiver, args);
        } catch (IllegalAccessException failure) {
            return MISSING;
        } catch (InvocationTargetException failure) {
            throw unwrap(methodName, failure);
        }
    }

    /**
     * Reports whether every argument fits its parameter, treating a boxed value as its primitive.
     *
     * <p>Cubism declares numeric members with primitive parameters while bridge call sites hold
     * wrapper values, so exact descriptor lookup alone cannot resolve them.</p>
     */
    static boolean isAssignable(final Class<?>[] parameterTypes, final Object[] args) {
        for (int index = 0; index < parameterTypes.length; index++) {
            if (!isParameterAssignable(parameterTypes[index], args[index])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isParameterAssignable(final Class<?> parameterType, final Object argument) {
        if (argument == null) {
            return !parameterType.isPrimitive();
        }
        if (parameterType.isInstance(argument)) {
            return true;
        }
        return parameterType.isPrimitive() && wrapperOf(parameterType).isInstance(argument);
    }

    private static Class<?> wrapperOf(final Class<?> primitive) {
        if (primitive == float.class) return Float.class;
        if (primitive == int.class) return Integer.class;
        if (primitive == boolean.class) return Boolean.class;
        if (primitive == double.class) return Double.class;
        if (primitive == long.class) return Long.class;
        if (primitive == short.class) return Short.class;
        if (primitive == byte.class) return Byte.class;
        if (primitive == char.class) return Character.class;
        return primitive;
    }

    static float readFloat(final Object value, final float fallback) {
        return value instanceof Number number && Float.isFinite(number.floatValue()) ? number.floatValue() : fallback;
    }

    static int readInt(final Object value, final int fallback) {
        return value instanceof Number number ? number.intValue() : fallback;
    }

    static boolean readBoolean(final Object value, final boolean fallback) {
        return value instanceof Boolean flag ? flag : fallback;
    }

    static float readVectorComponent(final Object vector, final String getter) {
        return vector == null
                ? DEFAULT_NORMALIZATION_DEFAULT
                : readFloat(invoke(vector, getter), DEFAULT_NORMALIZATION_DEFAULT);
    }

    /** Active modeling document surface shared by every physics operation. */
    record HostContext(
            ClassLoader loader,
            Object app,
            Object view,
            Object document,
            Object model,
            Object source,
            Object settingsSet,
            Object parameterSet) {
        HostContext {
            Objects.requireNonNull(loader, "loader");
        }
    }
}
