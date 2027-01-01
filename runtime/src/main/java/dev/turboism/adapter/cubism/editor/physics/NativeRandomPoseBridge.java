package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ID;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_MAX_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_MIN_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.ID_STRING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.UPDATE_MODEL_INSTANCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readBoolean;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.physics.simulator.PhysicsSimulatorWriteCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import javax.swing.JMenuItem;

/**
 * Bridges Cubism's {@code CRandomPoseSettingManager} and simulator random-pose actions to
 * {@link PhysicsSimulatorService}.
 *
 * <p>Uses only host symbols present across all 21 supported Cubism versions (5.0.00-5.3.05).
 * In particular, execution gates each parameter with {@code CRandomPoseSetting.doExecute(CParameter)}
 * and never calls {@code isExecute(CParameterId)}, which was introduced in Cubism 5.0.06.</p>
 */
public final class NativeRandomPoseBridge {

    private static final String MANAGER_GETTER = hostSymbol("randomPose.managerGetter");
    private static final String SETTINGS_GETTER = hostSymbol("randomPose.settingsGetter");
    private static final String CURRENT_INDEX_GETTER = hostSymbol("randomPose.currentIndexGetter");
    private static final String CURRENT_INDEX_SETTER = hostSymbol("randomPose.currentIndexSetter");
    private static final String CURRENT_GETTER = hostSymbol("randomPose.currentGetter");
    private static final String VERIFY_METHOD = hostSymbol("randomPose.verifyMethod");
    private static final String DEEP_COPY_METHOD = hostSymbol("randomPose.deepCopyMethod");
    private static final String REINIT_METHOD = hostSymbol("randomPose.reinitMethod");
    private static final String PARAMETERS_GETTER = hostSymbol("randomPose.parametersGetter");
    private static final String GROUPS_GETTER = hostSymbol("randomPose.groupsGetter");
    private static final String SCROLL_POSITION_GETTER = hostSymbol("randomPose.scrollPositionGetter");
    private static final String DO_EXECUTE_METHOD = hostSymbol("randomPose.doExecuteMethod");
    private static final String PARAM_ENABLE_GETTER = hostSymbol("randomPose.paramEnableGetter");
    private static final String PARAM_ENABLE_SETTER = hostSymbol("randomPose.paramEnableSetter");
    private static final String GROUP_EXPAND_GETTER = hostSymbol("randomPose.groupExpandGetter");
    private static final String GROUP_EXPAND_SETTER = hostSymbol("randomPose.groupExpandSetter");

    private static final String COPY_CONTEXT_CLASS = hostSymbol("randomPose.copyContextClass");
    private static final String PARAM_DATA_CLASS = hostSymbol("randomPose.paramDataClass");
    private static final String GROUP_DATA_CLASS = hostSymbol("randomPose.groupDataClass");
    private static final String PARAMETER_ID_CLASS = hostSymbol("randomPose.parameterIdClass");
    private static final String PARAMETER_GROUP_ID_CLASS = hostSymbol("randomPose.parameterGroupIdClass");
    private static final String MENU_LABEL_KEY = hostSymbol("randomPose.menuLabelKey");

    private static final String VIEWER_MENU_BAR_GETTER = hostSymbol("viewerMenuBarGetter");
    private static final String MESSAGE_BUNDLE_CLASS = hostSymbol("nativePhysicsWindowController.messageBundleClass");
    private static final String MESSAGE_BUNDLE_INSTANCE_FIELD =
            hostSymbol("nativePhysicsWindowController.messageBundleInstanceField");
    private static final String MESSAGE_BUNDLE_LOOKUP = hostSymbol("nativePhysicsWindowController.messageBundleLookup");

    private static final String VALUE_SETTER = "setValue";

    private static final String OPERATION_READ = "Read random pose settings";
    private static final String OPERATION_UPDATE = "Update random pose settings";
    private static final String OPERATION_EXECUTE = "Execute random pose";
    private static final String OP_UPDATE_RANDOM_POSE = "cubism.model.physics.update-random-pose";
    private static final String LABEL_UPDATE_RANDOM_POSE = "Turboism: Update Random Pose Settings";
    private static final String SUBJECT_RANDOM_POSE = "physics:random-pose";
    private static final String REFUSAL_UPDATE_RANDOM_POSE = "PhysicsSimulator.updateRandomPoseConfig";

    private static final String ERR_UNSUPPORTED_ACTION = "The host does not expose this physics window action.";
    private static final String ERR_PRESET_OUT_OF_RANGE = "The requested random pose preset index is out of range.";

    private NativeRandomPoseBridge() {}

    /** Reads the active model's random-pose preset catalog. */
    static PhysicsSimulatorService.RandomPoseCatalog randomPoseConfig() {
        return EditorHostThread.dispatch(OPERATION_READ, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            return readCatalog(context.source());
        });
    }

    /** Updates the active model's random-pose configuration inside an authoring transaction. */
    static PhysicsSimulatorService.RandomPoseCatalog updateRandomPoseConfig(
            final PhysicsSimulatorService.RandomPoseUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.UPDATE_RANDOM_POSE_CONFIG,
                randomPoseSubjectId(request),
                () -> EditorHostThread.dispatch(OPERATION_UPDATE, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    return updateConfig(context.loader(), context.source(), authoring, request);
                }),
                result -> result != null && result.available());
    }

    /** Executes random pose randomization on enabled parameters of the selected or active preset. */
    static List<String> executeRandomPose(final Integer presetIndex) {
        final Optional<String> subjectId = Optional.of(
                presetIndex != null ? "preset:" + presetIndex : SUBJECT_RANDOM_POSE);
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.EXECUTE_RANDOM_POSE,
                subjectId,
                () -> EditorHostThread.dispatch(OPERATION_EXECUTE, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    return executeRandomPose(context, presetIndex);
                }),
                result -> result != null && !result.isEmpty());
    }

    private static Optional<String> randomPoseSubjectId(
            final PhysicsSimulatorService.RandomPoseUpdateRequest request) {
        final Integer targetIndex = request.presetIndex() != null ? request.presetIndex() : request.currentIndex();
        return Optional.of(targetIndex != null ? "preset:" + targetIndex : SUBJECT_RANDOM_POSE);
    }

    /** Package-private catalog reader used by production dispatch and unit tests. */
    static PhysicsSimulatorService.RandomPoseCatalog readCatalog(final Object modelSource) {
        final Object manager = randomPoseManager(modelSource);
        if (manager == null) {
            return new PhysicsSimulatorService.RandomPoseCatalog(false, 0, List.of());
        }
        final int currentIndex = readInt(invoke(manager, CURRENT_INDEX_GETTER), 0);
        final List<?> rawSettings = asList(invoke(manager, SETTINGS_GETTER));
        final List<PhysicsSimulatorService.RandomPosePresetEntry> presets = new ArrayList<>(rawSettings.size());
        for (int index = 0; index < rawSettings.size(); index++) {
            final Object setting = rawSettings.get(index);
            if (setting == null) {
                continue;
            }
            presets.add(projectPreset(index, setting));
        }
        return new PhysicsSimulatorService.RandomPoseCatalog(true, currentIndex, presets);
    }

    /** Package-private configuration updater used by unit tests without an authoring runtime. */
    static PhysicsSimulatorService.RandomPoseCatalog updateConfig(
            final ClassLoader loader,
            final Object modelSource,
            final PhysicsSimulatorService.RandomPoseUpdateRequest request) {
        return updateConfig(loader, modelSource, null, request);
    }

    /** Package-private transactional configuration updater used by production dispatch and unit tests. */
    static PhysicsSimulatorService.RandomPoseCatalog updateConfig(
            final ClassLoader loader,
            final Object modelSource,
            final PhysicsAuthoringRuntime authoring,
            final PhysicsSimulatorService.RandomPoseUpdateRequest request) {
        Objects.requireNonNull(request, "request");
        final Object manager = requireManager(modelSource);
        final List<?> settings = asList(invoke(manager, SETTINGS_GETTER));
        final PhysicsSimulatorService.RandomPoseCatalog beforeCatalog = readCatalog(modelSource);

        if (request.currentIndex() != null) {
            final int nextIndex = request.currentIndex().intValue();
            if (nextIndex < 0 || nextIndex >= settings.size()) {
                throw new IllegalArgumentException(ERR_PRESET_OUT_OF_RANGE);
            }
        }
        final int resolvedCurrentIndex =
                request.currentIndex() != null ? request.currentIndex().intValue() : beforeCatalog.currentIndex();
        if (request.presetIndex() != null) {
            final int requestedPresetIndex = request.presetIndex().intValue();
            if (requestedPresetIndex < 0 || requestedPresetIndex >= settings.size()) {
                throw new IllegalArgumentException(ERR_PRESET_OUT_OF_RANGE);
            }
        }
        final int targetIndex =
                request.presetIndex() != null ? request.presetIndex().intValue() : resolvedCurrentIndex;
        final boolean hasPresetMutations =
                !request.parameters().isEmpty() || !request.groups().isEmpty();
        if (hasPresetMutations
                && (targetIndex < 0 || targetIndex >= settings.size() || settings.get(targetIndex) == null)) {
            throw new IllegalArgumentException(ERR_PRESET_OUT_OF_RANGE);
        }

        final Map<String, Boolean> requestedParameters = effectiveParameterStates(request.parameters());
        final Map<String, Boolean> requestedGroups = effectiveGroupStates(request.groups());
        if (matchesRequest(beforeCatalog, targetIndex, request, requestedParameters, requestedGroups)) {
            return beforeCatalog;
        }

        final Runnable applyAndRefresh = () -> {
            if (request.currentIndex() != null) {
                invoke(
                        manager,
                        CURRENT_INDEX_SETTER,
                        Integer.valueOf(request.currentIndex().intValue()));
            }
            if (hasPresetMutations) {
                final List<?> liveSettings = asList(invoke(manager, SETTINGS_GETTER));
                if (targetIndex < 0 || targetIndex >= liveSettings.size() || liveSettings.get(targetIndex) == null) {
                    throw new IllegalArgumentException(ERR_PRESET_OUT_OF_RANGE);
                }
                final Object setting = liveSettings.get(targetIndex);
                applyParameterUpdates(loader, setting, request.parameters());
                applyGroupUpdates(loader, setting, request.groups());
            }
            refreshAfterChange(manager, modelSource);
        };

        if (authoring != null) {
            final Object beforeSnapshot = invoke(manager, DEEP_COPY_METHOD, newCopyContext(loader));
            authoring
                    .authoringWriter()
                    .apply(EditorAuthoringWrite.of(OP_UPDATE_RANDOM_POSE, LABEL_UPDATE_RANDOM_POSE)
                            .subject(SUBJECT_RANDOM_POSE)
                            .refusalLabel(REFUSAL_UPDATE_RANDOM_POSE)
                            .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                    edit, transactionLabel, manager, () -> refreshAfterChange(manager, modelSource)))
                            .mutate(applyAndRefresh)
                            .verifyApplied(() -> matchesRequest(
                                    readCatalog(modelSource),
                                    targetIndex,
                                    request,
                                    requestedParameters,
                                    requestedGroups))
                            .compensate(() -> {
                                invoke(manager, REINIT_METHOD, beforeSnapshot, newCopyContext(loader));
                                refreshAfterChange(manager, modelSource);
                            })
                            .restored(() -> readCatalog(modelSource).equals(beforeCatalog))
                            .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                            .afterCommit(() -> authoring.notifyCommitted(SUBJECT_RANDOM_POSE, LABEL_UPDATE_RANDOM_POSE))
                            .build());
        } else {
            applyAndRefresh.run();
        }
        return readCatalog(modelSource);
    }

    private static void refreshAfterChange(final Object manager, final Object modelSource) {
        invoke(manager, VERIFY_METHOD);
        invoke(modelSource, UPDATE_MODEL_INSTANCES);
    }

    private static Object newCopyContext(final ClassLoader loader) {
        return newInstance(type(loader, COPY_CONTEXT_CLASS), new Class<?>[0]);
    }

    private static Map<String, Boolean> effectiveParameterStates(
            final List<PhysicsSimulatorService.RandomPoseParameterEntry> updates) {
        final Map<String, Boolean> states = new LinkedHashMap<>();
        for (final PhysicsSimulatorService.RandomPoseParameterEntry update : updates) {
            states.put(update.parameterId(), Boolean.valueOf(update.enabled()));
        }
        return states;
    }

    private static Map<String, Boolean> effectiveGroupStates(
            final List<PhysicsSimulatorService.RandomPoseGroupEntry> updates) {
        final Map<String, Boolean> states = new LinkedHashMap<>();
        for (final PhysicsSimulatorService.RandomPoseGroupEntry update : updates) {
            states.put(update.groupId(), Boolean.valueOf(update.expanded()));
        }
        return states;
    }

    private static boolean matchesRequest(
            final PhysicsSimulatorService.RandomPoseCatalog catalog,
            final int targetIndex,
            final PhysicsSimulatorService.RandomPoseUpdateRequest request,
            final Map<String, Boolean> requestedParameters,
            final Map<String, Boolean> requestedGroups) {
        if (!catalog.available()) {
            return false;
        }
        if (request.currentIndex() != null
                && catalog.currentIndex() != request.currentIndex().intValue()) {
            return false;
        }
        if (requestedParameters.isEmpty() && requestedGroups.isEmpty()) {
            return true;
        }
        final PhysicsSimulatorService.RandomPosePresetEntry targetPreset = findPreset(catalog, targetIndex);
        if (targetPreset == null) {
            return false;
        }
        if (!requestedParameters.isEmpty()) {
            final Map<String, Boolean> currentParameters = new LinkedHashMap<>();
            for (final PhysicsSimulatorService.RandomPoseParameterEntry entry : targetPreset.parameters()) {
                currentParameters.put(entry.parameterId(), Boolean.valueOf(entry.enabled()));
            }
            for (final Map.Entry<String, Boolean> entry : requestedParameters.entrySet()) {
                if (!entry.getValue().equals(currentParameters.get(entry.getKey()))) {
                    return false;
                }
            }
        }
        if (!requestedGroups.isEmpty()) {
            final Map<String, Boolean> currentGroups = new LinkedHashMap<>();
            for (final PhysicsSimulatorService.RandomPoseGroupEntry entry : targetPreset.groups()) {
                currentGroups.put(entry.groupId(), Boolean.valueOf(entry.expanded()));
            }
            for (final Map.Entry<String, Boolean> entry : requestedGroups.entrySet()) {
                if (!entry.getValue().equals(currentGroups.get(entry.getKey()))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static PhysicsSimulatorService.RandomPosePresetEntry findPreset(
            final PhysicsSimulatorService.RandomPoseCatalog catalog, final int index) {
        for (final PhysicsSimulatorService.RandomPosePresetEntry preset : catalog.presets()) {
            if (preset.index() == index) {
                return preset;
            }
        }
        return null;
    }

    /** Package-private random-pose executor used by production dispatch and unit tests. */
    static List<String> executeRandomPose(
            final NativePhysicsSimulatorBridge.HostContext context, final Integer presetIndex) {
        final Object manager = requireManager(context.source());
        final Object setting;
        if (presetIndex != null) {
            final List<?> settings = asList(invoke(manager, SETTINGS_GETTER));
            final int idx = presetIndex.intValue();
            if (idx < 0 || idx >= settings.size()) {
                throw new IllegalArgumentException(ERR_PRESET_OUT_OF_RANGE);
            }
            setting = settings.get(idx);
        } else {
            setting = invoke(manager, CURRENT_GETTER);
        }
        if (setting == null || context.parameterSet() == null) {
            return List.of();
        }
        final List<String> randomizedIds = new ArrayList<>();
        for (final Object parameter : asList(invoke(context.parameterSet(), GET_PARAMETERS))) {
            if (parameter == null) {
                continue;
            }
            final Object allowed = invoke(setting, DO_EXECUTE_METHOD, parameter);
            if (allowed == null) {
                continue;
            }
            final Object source = HostHandleBinder.tryInvokeZeroArg(parameter, GET_SOURCE);
            final Object rangeOwner = source != null ? source : parameter;
            final float min = readFloat(invoke(rangeOwner, GET_MIN_VALUE), 0.0F);
            final float max = readFloat(invoke(rangeOwner, GET_MAX_VALUE), 0.0F);
            final float nextValue = min >= max
                    ? min
                    : (float) (min + ThreadLocalRandom.current().nextDouble() * (max - min));
            invoke(parameter, VALUE_SETTER, Float.valueOf(nextValue));
            final String id = parameterIdString(parameter);
            if (!id.isEmpty()) {
                randomizedIds.add(id);
            }
        }
        invoke(context.source(), UPDATE_MODEL_INSTANCES);
        NativePhysicsWindowController.repaintCanvas(context);
        return List.copyOf(randomizedIds);
    }

    /**
     * Triggers the simulator random-pose menu item resolved from the host message bundle.
     * Fails closed with {@link UnsupportedOperationException} when the menu item is absent.
     */
    static void triggerRandomPose(final NativePhysicsWindowController.ViewerWindow window) {
        if (window == null || window.viewer() == null) {
            throw new UnsupportedOperationException(ERR_UNSUPPORTED_ACTION);
        }
        clickMenuItem(window, MENU_LABEL_KEY);
    }

    private static PhysicsSimulatorService.RandomPosePresetEntry projectPreset(final int index, final Object setting) {
        final List<PhysicsSimulatorService.RandomPoseParameterEntry> parameters = new ArrayList<>();
        final Object rawParams = invoke(setting, PARAMETERS_GETTER);
        if (rawParams instanceof Map<?, ?> paramMap) {
            for (final Map.Entry<?, ?> entry : paramMap.entrySet()) {
                final String id = idText(entry.getKey());
                final Object data = entry.getValue();
                if (id.isEmpty() || data == null) {
                    continue;
                }
                parameters.add(new PhysicsSimulatorService.RandomPoseParameterEntry(
                        id, readBoolean(invoke(data, PARAM_ENABLE_GETTER), true)));
            }
        }
        final List<PhysicsSimulatorService.RandomPoseGroupEntry> groups = new ArrayList<>();
        final Object rawGroups = invoke(setting, GROUPS_GETTER);
        if (rawGroups instanceof Map<?, ?> groupMap) {
            for (final Map.Entry<?, ?> entry : groupMap.entrySet()) {
                final String id = idText(entry.getKey());
                final Object data = entry.getValue();
                if (id.isEmpty() || data == null) {
                    continue;
                }
                groups.add(new PhysicsSimulatorService.RandomPoseGroupEntry(
                        id, readBoolean(invoke(data, GROUP_EXPAND_GETTER), false)));
            }
        }
        final int scrollPosition = readInt(HostHandleBinder.tryInvokeZeroArg(setting, SCROLL_POSITION_GETTER), 0);
        return new PhysicsSimulatorService.RandomPosePresetEntry(index, parameters, groups, scrollPosition);
    }

    private static void applyParameterUpdates(
            final ClassLoader loader,
            final Object setting,
            final List<PhysicsSimulatorService.RandomPoseParameterEntry> updates) {
        if (updates.isEmpty()) {
            return;
        }
        final Object rawParams = invoke(setting, PARAMETERS_GETTER);
        if (!(rawParams instanceof Map<?, ?> paramMap)) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        for (final PhysicsSimulatorService.RandomPoseParameterEntry update : updates) {
            final Object existingKey = findMapKey(paramMap, update.parameterId());
            if (existingKey != null) {
                final Object data = paramMap.get(existingKey);
                if (data != null) {
                    invoke(data, PARAM_ENABLE_SETTER, Boolean.valueOf(update.enabled()));
                    continue;
                }
            }
            final Object key =
                    newInstance(type(loader, PARAMETER_ID_CLASS), new Class<?>[] {String.class}, update.parameterId());
            final Object data = newInstance(type(loader, PARAM_DATA_CLASS), new Class<?>[0]);
            invoke(data, PARAM_ENABLE_SETTER, Boolean.valueOf(update.enabled()));
            putMapEntry(paramMap, key, data);
        }
    }

    private static void applyGroupUpdates(
            final ClassLoader loader,
            final Object setting,
            final List<PhysicsSimulatorService.RandomPoseGroupEntry> updates) {
        if (updates.isEmpty()) {
            return;
        }
        final Object rawGroups = invoke(setting, GROUPS_GETTER);
        if (!(rawGroups instanceof Map<?, ?> groupMap)) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        for (final PhysicsSimulatorService.RandomPoseGroupEntry update : updates) {
            final Object existingKey = findMapKey(groupMap, update.groupId());
            if (existingKey != null) {
                final Object data = groupMap.get(existingKey);
                if (data != null) {
                    invoke(data, GROUP_EXPAND_SETTER, Boolean.valueOf(update.expanded()));
                    continue;
                }
            }
            final Object key = newInstance(
                    type(loader, PARAMETER_GROUP_ID_CLASS), new Class<?>[] {String.class}, update.groupId());
            final Object data = newInstance(type(loader, GROUP_DATA_CLASS), new Class<?>[0]);
            invoke(data, GROUP_EXPAND_SETTER, Boolean.valueOf(update.expanded()));
            putMapEntry(groupMap, key, data);
        }
    }

    private static void putMapEntry(final Map<?, ?> map, final Object key, final Object value) {
        try {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(Map.class, "put", Object.class, Object.class), map, key, value);
        } catch (ReflectiveOperationException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Failed to update random pose map entry", failure);
        }
    }

    private static Object findMapKey(final Map<?, ?> map, final String targetId) {
        for (final Object key : map.keySet()) {
            if (targetId.equals(idText(key))) {
                return key;
            }
        }
        return null;
    }

    private static Object randomPoseManager(final Object modelSource) {
        if (modelSource == null) {
            return null;
        }
        return invoke(modelSource, MANAGER_GETTER);
    }

    private static Object requireManager(final Object modelSource) {
        final Object manager = randomPoseManager(modelSource);
        if (manager == null) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        return manager;
    }

    private static String parameterIdString(final Object parameter) {
        final Object rawId = HostHandleBinder.tryInvokeZeroArg(parameter, GET_ID);
        return idText(rawId);
    }

    private static String idText(final Object rawId) {
        if (rawId == null) {
            return "";
        }
        final Object value = HostHandleBinder.tryInvokeZeroArg(rawId, ID_STRING);
        if (value instanceof String text) {
            return text;
        }
        return rawId.toString();
    }

    private static void clickMenuItem(final NativePhysicsWindowController.ViewerWindow window, final String labelKey) {
        final String label = localizedLabel(window.viewer().getClass().getClassLoader(), labelKey);
        final Object menuBar = HostHandleBinder.tryInvokeZeroArg(window.viewer(), VIEWER_MENU_BAR_GETTER);
        final JMenuItem item = findMenuItem(menuBar, label);
        if (item == null) {
            throw new UnsupportedOperationException(ERR_UNSUPPORTED_ACTION);
        }
        item.doClick();
    }

    private static JMenuItem findMenuItem(final Object menuBar, final String label) {
        if (menuBar == null) {
            return null;
        }
        final Object swingMenuBar = HostHandleBinder.tryInvokeZeroArg(menuBar, "getJMenuBar");
        if (!(swingMenuBar instanceof javax.swing.JMenuBar bar)) {
            return null;
        }
        for (int menuIndex = 0; menuIndex < bar.getMenuCount(); menuIndex++) {
            final javax.swing.JMenu menu = bar.getMenu(menuIndex);
            if (menu == null) {
                continue;
            }
            for (int itemIndex = 0; itemIndex < menu.getItemCount(); itemIndex++) {
                final JMenuItem item = menu.getItem(itemIndex);
                if (item != null && label != null && label.equals(item.getText())) {
                    return item;
                }
            }
        }
        return null;
    }

    private static String localizedLabel(final ClassLoader loader, final String key) {
        try {
            final Object bundle = NativePhysicsSimulatorBridge.getStaticField(
                    type(loader, MESSAGE_BUNDLE_CLASS), MESSAGE_BUNDLE_INSTANCE_FIELD);
            final Object text = invoke(bundle, MESSAGE_BUNDLE_LOOKUP, key, new String[0]);
            return text instanceof String resolved ? resolved : key;
        } catch (RuntimeException | LinkageError failure) {
            return key;
        }
    }
}
