package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.ADD_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.APPEND_SOURCE_INDEX;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_ACCELERATION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_DELAY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_MOBILITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_NORMALIZATION_DEFAULT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_NORMALIZATION_MAX;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_NORMALIZATION_MIN;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_RADIUS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_SCALE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.DEFAULT_WEIGHT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ACCELERATION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ANGLE_SCALE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_DELAY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_MOBILITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_POSITION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_RADIUS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_TRANSLATION_SCALE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_TYPE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_WEIGHT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_X;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_Y;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.IS_REVERSE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.NORMALIZATION_ANGLE_DEFAULT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.NORMALIZATION_ANGLE_MAX;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.NORMALIZATION_ANGLE_MIN;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.NORMALIZATION_POSITION_DEFAULT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.NORMALIZATION_POSITION_MAX;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.NORMALIZATION_POSITION_MIN;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.getField;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.groupIdOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.guidValue;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invokeFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readBoolean;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readVectorComponent;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.typeNameOf;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.io.TempFiles;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Owns Cubism's physics preset catalog for {@link NativePhysicsSimulatorBridge}.
 *
 * <p>The catalog is the app-global {@code physicsPreset.c} singleton. Every mutation persists the
 * merged store through {@code al.d()}, which writes the user preset XML without opening a dialog.
 * Built-in presets come from the factory resource and are never overwritten.</p>
 */
final class NativePhysicsPresetStore {

    private static final String APP_CONTROLLER_CLASS = hostSymbol("appControllerClass");

    private static final String APP_CONTROLLER_SINGLETON_FIELD = hostSymbol("appControllerSingletonField");
    private static final String APP_CONTROLLER_STORE_GETTER = hostSymbol("appControllerStoreGetter");
    private static final String APP_CONTROLLER_INITIALIZE = hostSymbol("appControllerInitialize");
    private static final String APP_CONTROLLER_PERSIST = hostSymbol("appControllerPersist");
    private static final String STORE_FACTORY_FIELD = hostSymbol("storeFactoryField");
    private static final String STORE_LIVE_GETTER = hostSymbol("storeLiveGetter");
    private static final String STORE_RESET_INPUT = hostSymbol("storeResetInput");
    private static final String STORE_RESET_PHYSICS_MODEL = hostSymbol("storeResetPhysicsModel");
    private static final String STORE_MERGE_FILE = hostSymbol("storeMergeFile");
    private static final String STORE_WRITE_FILE = hostSymbol("storeWriteFile");

    private static final String PRESET_CLASS = "com.live2d.cubism.appCtrlImpl.ui.physicsPreset.CPhysicsPreset";
    private static final String PRESET_INPUT_CLASS = PRESET_CLASS + hostSymbol("presetInputClassSuffix");
    private static final String PRESET_PENDULUM_CLASS = PRESET_CLASS + hostSymbol("presetPendulumClassSuffix");
    private static final String PRESET_INPUT_ITEM_CLASS = PRESET_CLASS + hostSymbol("presetInputItemClassSuffix");
    private static final String PRESET_PENDULUM_ITEM_CLASS = PRESET_CLASS + hostSymbol("presetPendulumItemClassSuffix");
    private static final String PRESET_NORMALIZATION_CLASS =
            PRESET_CLASS + hostSymbol("presetNormalizationClassSuffix");
    private static final String PRESET_INPUT_APPLIER_CLASS = hostSymbol("presetInputApplierClass");
    private static final String PRESET_PENDULUM_APPLIER_CLASS = hostSymbol("presetPendulumApplierClass");

    private static final String GET_INPUT_GROUP = "getInputGroup";
    private static final String GET_PHYSICS_MODEL_GROUP = "getPhysicsModelGroup";
    private static final String IS_NOT_EMPTY = "isNotEmpty";
    private static final String GET_ITEMS = hostSymbol("getItems");
    private static final String GET_NAME = hostSymbol("getName");
    private static final String SET_NAME = hostSymbol("setName");
    private static final String GET_POSITION_NORMALIZATION = hostSymbol("getPositionNormalization");
    private static final String GET_ANGLE_NORMALIZATION = hostSymbol("getAngleNormalization");
    private static final String ITEM_SOURCE = hostSymbol("itemSource");
    private static final String ITEM_WEIGHT = hostSymbol("itemWeight");
    private static final String ITEM_TYPE = hostSymbol("itemType");
    private static final String ITEM_REFLECT = hostSymbol("itemReflect");
    private static final String NORMALIZATION_MIN = hostSymbol("normalizationMin");
    private static final String NORMALIZATION_DEFAULT = hostSymbol("normalizationDefault");
    private static final String NORMALIZATION_MAX = hostSymbol("normalizationMax");
    private static final String VERTEX_INDEX = hostSymbol("vertexIndex");
    private static final String VERTEX_X = hostSymbol("vertexX");
    private static final String VERTEX_Y = hostSymbol("vertexY");
    private static final String VERTEX_MOBILITY = hostSymbol("vertexMobility");
    private static final String VERTEX_DELAY = hostSymbol("vertexDelay");
    private static final String VERTEX_ACCELERATION = hostSymbol("vertexAcceleration");
    private static final String VERTEX_LENGTH = hostSymbol("vertexLength");

    private static final String SET_INPUT_SETTING_FROM_PRESET = "setInputSettingFromPreset";
    private static final String SET_VERTEX_SETTING_FROM_PRESET = "setVertexSettingFromPreset";
    private static final String UPDATE_PHYSICS_SETTINGS = "updatePhysicsSettings";
    private static final String GET_VERTICES = "getVertices";
    private static final String SET_INPUTS = "setInputs";
    private static final String SET_VERTICES = "setVertices";
    private static final String SET_NORMALIZATION_POSITION_MIN = "setNormalizedPositionValueMin";
    private static final String SET_NORMALIZATION_POSITION_DEFAULT = "setNormalizedPositionDefaultValue";
    private static final String SET_NORMALIZATION_POSITION_MAX = "setNormalizedPositionValueMax";
    private static final String SET_NORMALIZATION_ANGLE_MIN = "setNormalizedAngleValueMin";
    private static final String SET_NORMALIZATION_ANGLE_DEFAULT = "setNormalizedAngleDefaultValue";
    private static final String SET_NORMALIZATION_ANGLE_MAX = "setNormalizedAngleValueMax";
    private static final String SET_ENABLE = "setEnable";
    private static final String SET_NAME_GROUP = "setName";
    private static final String ARRAY_LIST_CLASS = "com.live2d.type.CArrayList";
    private static final String PHYSICS_INPUT_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsInput";
    private static final String PHYSICS_VERTEX_CLASS = "com.live2d.cubism.doc.gameData.physics.CPhysicsVertex";
    private static final String VECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final float FLOAT_TOLERANCE = 1.0E-5F;
    private static final String OP_APPLY_PRESET = "physics.applyPreset";
    private static final String LABEL_APPLY_PRESET = "Apply Physics Preset";

    private static final String MESSAGE_BUNDLE_CLASS = hostSymbol("messageBundleClass");
    private static final String MESSAGE_BUNDLE_INSTANCE_FIELD = hostSymbol("messageBundleInstanceField");
    private static final String MESSAGE_BUNDLE_LOOKUP = hostSymbol("messageBundleLookup");

    private static final String FACTORY_PRESET_RESOURCE = "res/values/physics/default_physics_preset40.xml";
    private static final String BUILT_IN_PREFIX = "##";
    private static final String TEMP_FILE_PREFIX = "turboism-physics-preset-";
    private static final String XML_SUFFIX = ".xml";
    private static final String PRESET_ELEMENT = "preset";
    private static final Pattern ATTRIBUTE_PATTERN = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*\"([^\"]*)\"");
    private static final String ALIAS_ATTRIBUTE = "tr_name";
    private static final String NAME_ATTRIBUTE = "name";

    private static final int MAX_PRESET_XML_BYTES = 4 * 1024 * 1024;
    private static final int INPUT_TYPE_X = 0;
    private static final int INPUT_TYPE_Y = 1;
    private static final int INPUT_TYPE_ANGLE = 2;
    private static final String TYPE_X = "X";
    private static final String TYPE_Y = "Y";
    private static final String TYPE_ANGLE = "ANGLE";

    private static final String OPERATION_LIST_PRESETS = "List physics presets";
    private static final String OPERATION_APPLY_PRESET = "Apply physics preset";
    private static final String ERR_EMPTY_XML = "Physics preset XML payload is empty or oversized.";
    private static final String ERR_BUILT_IN_READ_ONLY = "Built-in physics presets cannot be modified.";
    private static final String ERR_PRESET_EXISTS = "A physics preset with this name already exists.";
    private static final String ERR_PRESET_MISSING = "The requested physics preset does not exist.";
    private static final String ERR_GROUP_MISSING = "The requested physics group does not exist.";

    private NativePhysicsPresetStore() {}

    /** Lists every built-in and user-defined preset of both categories. */
    static PhysicsSimulatorService.PresetCatalog listPresets() {
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        try {
            final Catalog catalog = Catalog.open(loader);
            return new PhysicsSimulatorService.PresetCatalog(
                    true,
                    catalog.views(PhysicsSimulatorService.PresetKind.INPUT).stream()
                            .map(PresetView::entry)
                            .toList(),
                    catalog.views(PhysicsSimulatorService.PresetKind.PHYSICS_MODEL).stream()
                            .map(PresetView::entry)
                            .toList());
        } catch (RuntimeException | LinkageError failure) {
            return new PhysicsSimulatorService.PresetCatalog(false, List.of(), List.of());
        }
    }

    /** Creates one user-defined preset and persists the merged store. */
    static PhysicsSimulatorService.PresetEntry createPreset(final PhysicsSimulatorService.CreatePresetRequest request) {
        Objects.requireNonNull(request, "request");
        EditorHostThread.requireHostThread(OPERATION_LIST_PRESETS);
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.CREATE_PRESET,
                PhysicsSimulatorWriteCoordinator.optionalSubject(request.name()),
                () -> {
                    final Catalog catalog = Catalog.open(loader);
                    if (catalog.find(request.kind(), request.name()) != null) {
                        throw new IllegalArgumentException(ERR_PRESET_EXISTS);
                    }
                    return catalog.addNew(request);
                },
                Objects::nonNull);
    }

    /** Overwrites one user-defined preset and persists the merged store. */
    static PhysicsSimulatorService.PresetEntry updatePreset(final PhysicsSimulatorService.CreatePresetRequest request) {
        Objects.requireNonNull(request, "request");
        EditorHostThread.requireHostThread(OPERATION_LIST_PRESETS);
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.UPDATE_PRESET,
                PhysicsSimulatorWriteCoordinator.optionalSubject(request.name()),
                () -> {
                    final Catalog catalog = Catalog.open(loader);
                    final PresetView existing = catalog.find(request.kind(), request.name());
                    if (existing == null) {
                        throw new IllegalArgumentException(ERR_PRESET_MISSING);
                    }
                    if (existing.builtIn()) {
                        throw new IllegalArgumentException(ERR_BUILT_IN_READ_ONLY);
                    }
                    return catalog.replace(existing, request);
                },
                Objects::nonNull);
    }

    /** Renames one user-defined preset and persists the merged store. */
    static PhysicsSimulatorService.PresetEntry renamePreset(
            final PhysicsSimulatorService.PresetKind kind, final String currentName, final String newName) {
        Objects.requireNonNull(kind, "kind");
        if (newName == null || newName.isBlank()) {
            throw new IllegalArgumentException(ERR_PRESET_MISSING);
        }
        EditorHostThread.requireHostThread(OPERATION_LIST_PRESETS);
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        final Optional<String> subjectId = PhysicsSimulatorWriteCoordinator.optionalSubject(currentName)
                .or(() -> PhysicsSimulatorWriteCoordinator.optionalSubject(newName));
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.RENAME_PRESET,
                subjectId,
                () -> {
                    final Catalog catalog = Catalog.open(loader);
                    final PresetView existing = catalog.find(kind, currentName);
                    if (existing == null) {
                        throw new IllegalArgumentException(ERR_PRESET_MISSING);
                    }
                    if (existing.builtIn()) {
                        throw new IllegalArgumentException(ERR_BUILT_IN_READ_ONLY);
                    }
                    invoke(existing.raw(), SET_NAME, newName.strip());
                    catalog.persist();
                    return PresetView.describe(loader, existing.raw(), kind, catalog.factory(kind), catalog.aliases())
                            .entry();
                },
                Objects::nonNull);
    }

    /** Deletes one user-defined preset and persists the merged store. */
    static boolean deletePreset(final PhysicsSimulatorService.PresetKind kind, final String name) {
        Objects.requireNonNull(kind, "kind");
        EditorHostThread.requireHostThread(OPERATION_LIST_PRESETS);
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.DELETE_PRESET,
                PhysicsSimulatorWriteCoordinator.optionalSubject(name),
                () -> {
                    final Catalog catalog = Catalog.open(loader);
                    final PresetView existing = catalog.find(kind, name);
                    if (existing == null) {
                        return Boolean.FALSE;
                    }
                    if (existing.builtIn()) {
                        throw new IllegalArgumentException(ERR_BUILT_IN_READ_ONLY);
                    }
                    catalog.group(kind).removeIf(candidate -> candidate == existing.raw());
                    catalog.persist();
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    /** Imports a preset XML payload into the merged store and persists it. */
    static PhysicsSimulatorService.PresetCatalog importPresetsXml(final byte[] xmlBytes) {
        if (xmlBytes == null || xmlBytes.length == 0 || xmlBytes.length > MAX_PRESET_XML_BYTES) {
            throw new IllegalArgumentException(ERR_EMPTY_XML);
        }
        EditorHostThread.requireHostThread(OPERATION_LIST_PRESETS);
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.IMPORT_PRESETS_XML,
                Optional.of("presets-xml"),
                () -> {
                    try (TempFiles.Handle tempFile = TempFiles.create(TEMP_FILE_PREFIX, XML_SUFFIX)) {
                        Files.write(tempFile.path(), xmlBytes);
                        final Catalog catalog = Catalog.open(loader);
                        invoke(catalog.store(), STORE_MERGE_FILE, tempFile.path().toFile());
                        catalog.persist();
                        return listPresets();
                    } catch (IOException failure) {
                        throw new IllegalStateException(ERR_PRESET_MISSING, failure);
                    }
                },
                Objects::nonNull);
    }

    /** Exports the merged preset store as Cubism preset XML bytes. */
    static byte[] exportPresetsXml() {
        EditorHostThread.requireHostThread(OPERATION_LIST_PRESETS);
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        try (TempFiles.Handle tempFile = TempFiles.create(TEMP_FILE_PREFIX, XML_SUFFIX)) {
            final Catalog catalog = Catalog.open(loader);
            final File target = tempFile.path().toFile();
            invoke(catalog.store(), STORE_WRITE_FILE, target);
            return Files.readAllBytes(tempFile.path());
        } catch (IOException failure) {
            throw new IllegalStateException(ERR_PRESET_MISSING, failure);
        }
    }

    /** Resets one preset category to the factory defaults and persists the merged store. */
    static PhysicsSimulatorService.PresetCatalog resetPresets(final PhysicsSimulatorService.PresetKind kind) {
        Objects.requireNonNull(kind, "kind");
        EditorHostThread.requireHostThread(OPERATION_LIST_PRESETS);
        final ClassLoader loader = NativePhysicsSimulatorBridge.requireLoader();
        return PhysicsSimulatorWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.simulatorLifecycleEvents(),
                PhysicsSimulatorLifecycleEvent.Operation.RESET_PRESETS,
                Optional.of(kind.name()),
                () -> {
                    final Catalog catalog = Catalog.open(loader);
                    invoke(
                            catalog.store(),
                            kind == PhysicsSimulatorService.PresetKind.INPUT
                                    ? STORE_RESET_INPUT
                                    : STORE_RESET_PHYSICS_MODEL);
                    catalog.persist();
                    return listPresets();
                },
                Objects::nonNull);
    }

    /** Applies named presets to a physics group inside an authoring transaction and refreshes the live model. */
    static PhysicsSettings applyPreset(final PhysicsSimulatorService.ApplyPresetRequest request) {
        Objects.requireNonNull(request, "request");
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                EditorHostThread.dispatch(OPERATION_APPLY_PRESET, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    final Object settingsSet = context.settingsSet();
                    if (settingsSet == null) {
                        throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
                    }
                    final String modelIdentity = NativePhysicsSimulatorBridge.resolveModelIdentity();
                    authoring.requireCurrentModel(modelIdentity, context.model());
                    final List<?> sources = asList(invoke(settingsSet, GET_SOURCES));
                    final boolean missingGroup = findGroup(settingsSet, request.groupId()) == null;
                    final int targetGroupCount =
                            missingGroup && request.createIfMissing() ? sources.size() + 1 : sources.size();
                    final int targetFps = NativePhysicsSimulationEngine.effectiveFps(settingsSet, 0);
                    return new PhysicsSettingsWriteCoordinator.TargetSnapshot(
                            modelIdentity, context.model(), settingsSet, targetGroupCount, targetFps);
                });
        return PhysicsSettingsWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                PhysicsSettingsLifecycleEvent.Operation.APPLY_PRESET,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> EditorHostThread.dispatch(OPERATION_APPLY_PRESET, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    PhysicsSettingsWriteCoordinator.revalidateTargetModel(authoring, snapshot, context);
                    final Catalog catalog = Catalog.open(context.loader());
                    final Object settingsSet = context.settingsSet();
                    if (settingsSet == null) {
                        throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
                    }
                    final Object existingGroup = findGroup(settingsSet, request.groupId());
                    if (existingGroup == null && !request.createIfMissing()) {
                        throw new IllegalArgumentException(ERR_GROUP_MISSING);
                    }
                    final PresetView inputPreset =
                            resolvePreset(catalog, PhysicsSimulatorService.PresetKind.INPUT, request.inputPresetName());
                    final PresetView pendulumPreset = resolvePreset(
                            catalog, PhysicsSimulatorService.PresetKind.PHYSICS_MODEL, request.pendulumPresetName());
                    final PhysicsSettingsWriteCoordinator.SettingsBackup settingsBackup =
                            PhysicsSettingsWriteCoordinator.captureSettingsBackup(settingsSet);
                    final GroupBackup groupBackup = existingGroup != null ? captureGroupBackup(existingGroup) : null;
                    final String subjectId = "physics:preset:" + request.groupId();
                    authoring
                            .authoringWriter()
                            .apply(EditorAuthoringWrite.of(OP_APPLY_PRESET, LABEL_APPLY_PRESET)
                                    .subject(subjectId)
                                    .refusalLabel("PhysicsSimulator.applyPreset")
                                    .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                            edit,
                                            transactionLabel,
                                            settingsSet,
                                            () -> PhysicsSettingsWriteCoordinator.refreshPhysics(context)))
                                    .mutate(() -> {
                                        final Object nativeGroup =
                                                existingGroup != null ? existingGroup : createGroup(context, request);
                                        if (inputPreset != null) {
                                            applyInputPresetView(context, nativeGroup, inputPreset);
                                        }
                                        if (pendulumPreset != null) {
                                            applyPendulumPresetView(context, nativeGroup, pendulumPreset);
                                        }
                                        PhysicsSettingsWriteCoordinator.refreshPhysics(context);
                                    })
                                    .verifyApplied(() -> verifyPresetApplied(
                                            context, settingsSet, request.groupId(), inputPreset, pendulumPreset))
                                    .compensate(() -> {
                                        if (existingGroup == null) {
                                            PhysicsSettingsWriteCoordinator.restoreSettingsBackup(
                                                    context, settingsBackup);
                                        } else {
                                            restoreGroupBackup(context, existingGroup, groupBackup);
                                            PhysicsSettingsWriteCoordinator.refreshPhysics(context);
                                        }
                                    })
                                    .restored(() -> existingGroup == null
                                            ? PhysicsSettingsWriteCoordinator.verifySettingsBackup(
                                                    settingsSet, settingsBackup)
                                            : verifyGroupBackup(existingGroup, groupBackup))
                                    .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                    .afterCommit(() -> authoring.notifyCommitted(subjectId, LABEL_APPLY_PRESET))
                                    .build());
                    authoring.requireCurrentModel(snapshot.modelIdentity(), context.model());
                    return NativePhysicsSimulatorBridge.projectPhysicsSettings(context);
                }),
                Objects::nonNull);
    }

    private static Object createGroup(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.ApplyPresetRequest request) {
        final Class<?> settingIdClass = type(context.loader(), NativePhysicsSimulatorBridge.PHYSICS_SETTING_ID_CLASS);
        final Class<?> sourceClass = type(context.loader(), NativePhysicsSimulatorBridge.PHYSICS_SETTINGS_SOURCE_CLASS);
        final Object settingId = newInstance(settingIdClass, new Class<?>[] {String.class}, request.groupId());
        final Object nativeGroup = newInstance(sourceClass, new Class<?>[] {settingIdClass}, settingId);
        invoke(nativeGroup, SET_NAME_GROUP, request.groupName());
        invoke(nativeGroup, SET_ENABLE, Boolean.TRUE);
        invoke(context.settingsSet(), ADD_SOURCE, nativeGroup, Integer.valueOf(APPEND_SOURCE_INDEX));
        return nativeGroup;
    }

    private static Object findGroup(final Object settingsSet, final String groupId) {
        for (final Object rawSource : asList(invoke(settingsSet, GET_SOURCES))) {
            if (rawSource != null && groupId.equals(groupIdOf(rawSource))) {
                return rawSource;
            }
        }
        return null;
    }

    private static PresetView resolvePreset(
            final Catalog catalog, final PhysicsSimulatorService.PresetKind kind, final String presetName) {
        if (presetName == null || presetName.isBlank()) {
            return null;
        }
        final PresetView view = catalog.find(kind, presetName);
        if (view == null) {
            throw new IllegalArgumentException(ERR_PRESET_MISSING);
        }
        return view;
    }

    private static void applyInputPresetView(
            final NativePhysicsSimulatorBridge.HostContext context, final Object nativeGroup, final PresetView view) {
        final Class<?> applierClass = type(context.loader(), PRESET_INPUT_APPLIER_CLASS);
        final Object applier = newInstance(
                applierClass,
                new Class<?>[] {
                    type(context.loader(), PRESET_INPUT_CLASS),
                    type(context.loader(), NativePhysicsSimulatorBridge.PARAMETER_SET_CLASS),
                    boolean.class
                },
                view.raw(),
                context.parameterSet(),
                Boolean.FALSE);
        invoke(nativeGroup, SET_INPUT_SETTING_FROM_PRESET, applier);
    }

    private static void applyPendulumPresetView(
            final NativePhysicsSimulatorBridge.HostContext context, final Object nativeGroup, final PresetView view) {
        final Object vertices = invoke(nativeGroup, GET_VERTICES);
        final Class<?> applierClass = type(context.loader(), PRESET_PENDULUM_APPLIER_CLASS);
        final Object applier = newInstance(
                applierClass,
                new Class<?>[] {type(context.loader(), PRESET_PENDULUM_CLASS), vertices.getClass(), boolean.class},
                view.raw(),
                vertices,
                Boolean.FALSE);
        invoke(nativeGroup, SET_VERTEX_SETTING_FROM_PRESET, applier);
        invoke(nativeGroup, UPDATE_PHYSICS_SETTINGS);
    }

    static GroupBackup captureGroupBackup(final Object nativeGroup) {
        final Object rawInputsObj = invoke(nativeGroup, GET_INPUTS);
        final Object rawVerticesObj = invoke(nativeGroup, GET_VERTICES);
        final Class<?> inputsListClass = rawInputsObj != null ? rawInputsObj.getClass() : null;
        final Class<?> verticesListClass = rawVerticesObj != null ? rawVerticesObj.getClass() : null;
        final List<InputSnapshot> inputs = new ArrayList<>();
        for (final Object rawInput : asList(rawInputsObj)) {
            if (rawInput == null) {
                continue;
            }
            final Object sourceGuid = invoke(rawInput, GET_SOURCE);
            final Object translation = invoke(rawInput, GET_TRANSLATION_SCALE);
            inputs.add(new InputSnapshot(
                    rawInput.getClass(),
                    translation != null ? translation.getClass() : null,
                    sourceGuid,
                    guidValue(sourceGuid),
                    invoke(rawInput, GET_TYPE),
                    readFloat(invoke(rawInput, GET_WEIGHT), DEFAULT_WEIGHT),
                    readBoolean(invoke(rawInput, IS_REVERSE), false),
                    readFloat(invoke(rawInput, GET_ANGLE_SCALE), DEFAULT_SCALE),
                    readVectorComponent(translation, GET_X),
                    readVectorComponent(translation, GET_Y)));
        }
        final List<VertexSnapshot> vertices = new ArrayList<>();
        for (final Object rawVertex : asList(rawVerticesObj)) {
            if (rawVertex == null) {
                continue;
            }
            final Object position = invoke(rawVertex, GET_POSITION);
            vertices.add(new VertexSnapshot(
                    rawVertex.getClass(),
                    position != null ? position.getClass() : null,
                    readVectorComponent(position, GET_X),
                    readVectorComponent(position, GET_Y),
                    readFloat(invoke(rawVertex, GET_MOBILITY), DEFAULT_MOBILITY),
                    readFloat(invoke(rawVertex, GET_DELAY), DEFAULT_DELAY),
                    readFloat(invoke(rawVertex, GET_ACCELERATION), DEFAULT_ACCELERATION),
                    readFloat(invoke(rawVertex, GET_RADIUS), DEFAULT_RADIUS)));
        }
        return new GroupBackup(
                inputsListClass,
                verticesListClass,
                List.copyOf(inputs),
                List.copyOf(vertices),
                readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_MIN), DEFAULT_NORMALIZATION_MIN),
                readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_DEFAULT), DEFAULT_NORMALIZATION_DEFAULT),
                readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_MAX), DEFAULT_NORMALIZATION_MAX),
                readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_MIN), DEFAULT_NORMALIZATION_MIN),
                readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_DEFAULT), DEFAULT_NORMALIZATION_DEFAULT),
                readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_MAX), DEFAULT_NORMALIZATION_MAX));
    }

    static void restoreGroupBackup(
            final NativePhysicsSimulatorBridge.HostContext context,
            final Object nativeGroup,
            final GroupBackup backup) {
        final ClassLoader loader = context.loader();
        final List<Object> restoredInputs = new ArrayList<>(backup.inputs().size());
        for (final InputSnapshot snap : backup.inputs()) {
            final Class<?> inputClass = snap.hostClass() != null ? snap.hostClass() : type(loader, PHYSICS_INPUT_CLASS);
            final Class<?> vectorClass = snap.vectorClass() != null ? snap.vectorClass() : type(loader, VECTOR2_CLASS);
            final Object item = newInstance(inputClass, new Class<?>[0]);
            invoke(item, "setSource", snap.sourceGuid());
            invoke(item, "setType", snap.typeEnum());
            invokeFloat(item, "setWeight", snap.weight());
            invoke(item, "setReverse", Boolean.valueOf(snap.reverse()));
            invokeFloat(item, "setAngleScale", snap.angleScale());
            final Object translation = newInstance(
                    vectorClass,
                    new Class<?>[] {float.class, float.class},
                    Float.valueOf(snap.translationScaleX()),
                    Float.valueOf(snap.translationScaleY()));
            invoke(item, "setTranslationScale", translation);
            restoredInputs.add(item);
        }
        final List<Object> restoredVertices = new ArrayList<>(backup.vertices().size());
        for (final VertexSnapshot snap : backup.vertices()) {
            final Class<?> vertexClass =
                    snap.hostClass() != null ? snap.hostClass() : type(loader, PHYSICS_VERTEX_CLASS);
            final Class<?> vectorClass = snap.vectorClass() != null ? snap.vectorClass() : type(loader, VECTOR2_CLASS);
            final Object item = newInstance(vertexClass, new Class<?>[0]);
            final Object position = newInstance(
                    vectorClass,
                    new Class<?>[] {float.class, float.class},
                    Float.valueOf(snap.positionX()),
                    Float.valueOf(snap.positionY()));
            invoke(item, "setPosition", position);
            invokeFloat(item, "setMobility", snap.mobility());
            invokeFloat(item, "setDelay", snap.delay());
            invokeFloat(item, "setAcceleration", snap.acceleration());
            invokeFloat(item, "setRadius", snap.radius());
            restoredVertices.add(item);
        }
        invoke(nativeGroup, SET_INPUTS, newNativeList(loader, backup.inputsListClass(), restoredInputs));
        invoke(nativeGroup, SET_VERTICES, newNativeList(loader, backup.verticesListClass(), restoredVertices));
        invokeFloat(nativeGroup, SET_NORMALIZATION_POSITION_MIN, backup.positionMin());
        invokeFloat(nativeGroup, SET_NORMALIZATION_POSITION_DEFAULT, backup.positionDefault());
        invokeFloat(nativeGroup, SET_NORMALIZATION_POSITION_MAX, backup.positionMax());
        invokeFloat(nativeGroup, SET_NORMALIZATION_ANGLE_MIN, backup.angleMin());
        invokeFloat(nativeGroup, SET_NORMALIZATION_ANGLE_DEFAULT, backup.angleDefault());
        invokeFloat(nativeGroup, SET_NORMALIZATION_ANGLE_MAX, backup.angleMax());
        invoke(nativeGroup, UPDATE_PHYSICS_SETTINGS);
    }

    static boolean verifyGroupBackup(final Object nativeGroup, final GroupBackup backup) {
        if (!sameFloat(readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_MIN), Float.NaN), backup.positionMin())
                || !sameFloat(
                        readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_DEFAULT), Float.NaN),
                        backup.positionDefault())
                || !sameFloat(
                        readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_MAX), Float.NaN), backup.positionMax())
                || !sameFloat(readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_MIN), Float.NaN), backup.angleMin())
                || !sameFloat(
                        readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_DEFAULT), Float.NaN), backup.angleDefault())
                || !sameFloat(readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_MAX), Float.NaN), backup.angleMax())) {
            return false;
        }
        final List<?> currentInputs = asList(invoke(nativeGroup, GET_INPUTS));
        if (currentInputs.size() != backup.inputs().size()) {
            return false;
        }
        for (int index = 0; index < currentInputs.size(); index++) {
            final Object rawInput = currentInputs.get(index);
            final InputSnapshot expected = backup.inputs().get(index);
            if (rawInput == null) {
                return false;
            }
            final Object translation = invoke(rawInput, GET_TRANSLATION_SCALE);
            if (!Objects.equals(guidValue(invoke(rawInput, GET_SOURCE)), expected.sourceGuidValue())
                    || !Objects.equals(invoke(rawInput, GET_TYPE), expected.typeEnum())
                    || !sameFloat(readFloat(invoke(rawInput, GET_WEIGHT), Float.NaN), expected.weight())
                    || readBoolean(invoke(rawInput, IS_REVERSE), !expected.reverse()) != expected.reverse()
                    || !sameFloat(readFloat(invoke(rawInput, GET_ANGLE_SCALE), Float.NaN), expected.angleScale())
                    || !sameFloat(readVectorComponent(translation, GET_X), expected.translationScaleX())
                    || !sameFloat(readVectorComponent(translation, GET_Y), expected.translationScaleY())) {
                return false;
            }
        }
        final List<?> currentVertices = asList(invoke(nativeGroup, GET_VERTICES));
        if (currentVertices.size() != backup.vertices().size()) {
            return false;
        }
        for (int index = 0; index < currentVertices.size(); index++) {
            final Object rawVertex = currentVertices.get(index);
            final VertexSnapshot expected = backup.vertices().get(index);
            if (rawVertex == null) {
                return false;
            }
            final Object position = invoke(rawVertex, GET_POSITION);
            if (!sameFloat(readVectorComponent(position, GET_X), expected.positionX())
                    || !sameFloat(readVectorComponent(position, GET_Y), expected.positionY())
                    || !sameFloat(readFloat(invoke(rawVertex, GET_MOBILITY), Float.NaN), expected.mobility())
                    || !sameFloat(readFloat(invoke(rawVertex, GET_DELAY), Float.NaN), expected.delay())
                    || !sameFloat(readFloat(invoke(rawVertex, GET_ACCELERATION), Float.NaN), expected.acceleration())
                    || !sameFloat(readFloat(invoke(rawVertex, GET_RADIUS), Float.NaN), expected.radius())) {
                return false;
            }
        }
        return true;
    }

    static boolean verifyPresetApplied(
            final NativePhysicsSimulatorBridge.HostContext context,
            final Object settingsSet,
            final String groupId,
            final PresetView inputPreset,
            final PresetView pendulumPreset) {
        return verifyPresetEntriesApplied(
                context,
                settingsSet,
                groupId,
                inputPreset != null ? inputPreset.entry() : null,
                pendulumPreset != null ? pendulumPreset.entry() : null);
    }

    static boolean verifyPresetEntriesApplied(
            final NativePhysicsSimulatorBridge.HostContext context,
            final Object settingsSet,
            final String groupId,
            final PhysicsSimulatorService.PresetEntry inputEntry,
            final PhysicsSimulatorService.PresetEntry pendulumEntry) {
        final Object nativeGroup = findGroup(settingsSet, groupId);
        if (nativeGroup == null) {
            return false;
        }
        if (inputEntry != null && !verifyInputPresetEntryApplied(context, nativeGroup, inputEntry)) {
            return false;
        }
        if (pendulumEntry != null && !verifyPendulumPresetEntryApplied(nativeGroup, pendulumEntry)) {
            return false;
        }
        return true;
    }

    private static boolean verifyInputPresetEntryApplied(
            final NativePhysicsSimulatorBridge.HostContext context,
            final Object nativeGroup,
            final PhysicsSimulatorService.PresetEntry entry) {
        final PhysicsSimulatorService.NormalizationRange posNorm = entry.positionNormalization();
        if (posNorm != null
                && (!sameFloat(readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_MIN), Float.NaN), posNorm.min())
                        || !sameFloat(
                                readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_DEFAULT), Float.NaN),
                                posNorm.defaultValue())
                        || !sameFloat(
                                readFloat(invoke(nativeGroup, NORMALIZATION_POSITION_MAX), Float.NaN),
                                posNorm.max()))) {
            return false;
        }
        final PhysicsSimulatorService.NormalizationRange angNorm = entry.angleNormalization();
        if (angNorm != null
                && (!sameFloat(readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_MIN), Float.NaN), angNorm.min())
                        || !sameFloat(
                                readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_DEFAULT), Float.NaN),
                                angNorm.defaultValue())
                        || !sameFloat(
                                readFloat(invoke(nativeGroup, NORMALIZATION_ANGLE_MAX), Float.NaN), angNorm.max()))) {
            return false;
        }
        final Map<String, ParameterId> parametersByGuid = NativePhysicsSimulatorBridge.parametersByGuid(context);
        final Set<String> knownParamIds = new HashSet<>();
        for (final ParameterId id : parametersByGuid.values()) {
            knownParamIds.add(id.value());
        }
        final List<PhysicsSimulatorService.InputPresetEntry> expectedInputs = entry.inputs().stream()
                .filter(item -> knownParamIds.contains(item.parameterId()))
                .toList();
        final List<?> actualInputs = asList(invoke(nativeGroup, GET_INPUTS));
        if (actualInputs.size() != expectedInputs.size()) {
            return false;
        }
        for (int index = 0; index < actualInputs.size(); index++) {
            final Object rawInput = actualInputs.get(index);
            final PhysicsSimulatorService.InputPresetEntry expected = expectedInputs.get(index);
            if (rawInput == null) {
                return false;
            }
            final ParameterId actualParam = parametersByGuid.get(guidValue(invoke(rawInput, GET_SOURCE)));
            if (actualParam == null
                    || !expected.parameterId().equals(actualParam.value())
                    || !expected.type().equalsIgnoreCase(typeNameOf(invoke(rawInput, GET_TYPE)))
                    || !sameFloat(readFloat(invoke(rawInput, GET_WEIGHT), Float.NaN), expected.weight())
                    || readBoolean(invoke(rawInput, IS_REVERSE), !expected.reverse()) != expected.reverse()) {
                return false;
            }
        }
        return true;
    }

    private static boolean verifyPendulumPresetEntryApplied(
            final Object nativeGroup, final PhysicsSimulatorService.PresetEntry entry) {
        final List<PhysicsSimulatorService.PendulumPresetVertex> expectedVertices = entry.vertices();
        final List<?> actualVertices = asList(invoke(nativeGroup, GET_VERTICES));
        if (actualVertices.size() != expectedVertices.size()) {
            return false;
        }
        for (int index = 0; index < actualVertices.size(); index++) {
            final Object rawVertex = actualVertices.get(index);
            final PhysicsSimulatorService.PendulumPresetVertex expected = expectedVertices.get(index);
            if (rawVertex == null) {
                return false;
            }
            if (!sameFloat(readFloat(invoke(rawVertex, GET_MOBILITY), Float.NaN), expected.mobility())
                    || !sameFloat(readFloat(invoke(rawVertex, GET_DELAY), Float.NaN), expected.delay())
                    || !sameFloat(readFloat(invoke(rawVertex, GET_ACCELERATION), Float.NaN), expected.acceleration())
                    || !sameFloat(readFloat(invoke(rawVertex, GET_RADIUS), Float.NaN), expected.length())) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameFloat(final float left, final float right) {
        return Float.isFinite(left) && Float.isFinite(right) && Math.abs(left - right) <= FLOAT_TOLERANCE;
    }

    private static Object newNativeList(final ClassLoader loader, final Class<?> listClass, final List<Object> values) {
        final Class<?> resolvedClass = listClass != null ? listClass : type(loader, ARRAY_LIST_CLASS);
        final Object list = newInstance(resolvedClass, new Class<?>[0]);
        for (final Object value : values) {
            invoke(list, "add", value);
        }
        return list;
    }

    record InputSnapshot(
            Class<?> hostClass,
            Class<?> vectorClass,
            Object sourceGuid,
            String sourceGuidValue,
            Object typeEnum,
            float weight,
            boolean reverse,
            float angleScale,
            float translationScaleX,
            float translationScaleY) {}

    record VertexSnapshot(
            Class<?> hostClass,
            Class<?> vectorClass,
            float positionX,
            float positionY,
            float mobility,
            float delay,
            float acceleration,
            float radius) {}

    record GroupBackup(
            Class<?> inputsListClass,
            Class<?> verticesListClass,
            List<InputSnapshot> inputs,
            List<VertexSnapshot> vertices,
            float positionMin,
            float positionDefault,
            float positionMax,
            float angleMin,
            float angleDefault,
            float angleMax) {}

    /** Live preset store plus the factory snapshot that marks built-in entries. */
    record Catalog(
            ClassLoader loader,
            Object store,
            List<Object> inputGroup,
            List<Object> pendulumGroup,
            List<Object> factoryInputs,
            List<Object> factoryPendulums,
            Map<String, FactoryMeta> aliases) {

        static Catalog open(final ClassLoader loader) {
            final Object store = storeInstance(loader);
            Object live = invoke(store, STORE_LIVE_GETTER);
            if (!Boolean.TRUE.equals(invoke(live, IS_NOT_EMPTY))) {
                invoke(controllerInstance(loader), APP_CONTROLLER_INITIALIZE);
                live = invoke(store, STORE_LIVE_GETTER);
            }
            final Object factory = getField(store, STORE_FACTORY_FIELD);
            return new Catalog(
                    loader,
                    store,
                    mutableObjects(invoke(live, GET_INPUT_GROUP)),
                    mutableObjects(invoke(live, GET_PHYSICS_MODEL_GROUP)),
                    factory == null ? List.of() : objects(invoke(factory, GET_INPUT_GROUP)),
                    factory == null ? List.of() : objects(invoke(factory, GET_PHYSICS_MODEL_GROUP)),
                    readFactoryAliases(loader));
        }

        List<Object> group(final PhysicsSimulatorService.PresetKind kind) {
            return kind == PhysicsSimulatorService.PresetKind.INPUT ? inputGroup : pendulumGroup;
        }

        List<PresetView> views(final PhysicsSimulatorService.PresetKind kind) {
            final List<Object> raw = group(kind);
            final List<Object> factory = factory(kind);
            final List<PresetView> views = new ArrayList<>(raw.size());
            for (final Object preset : raw) {
                views.add(PresetView.describe(loader, preset, kind, factory, aliases));
            }
            return views;
        }

        PresetView find(final PhysicsSimulatorService.PresetKind kind, final String name) {
            if (name == null || name.isBlank()) {
                return null;
            }
            final String needle = name.strip().toLowerCase(Locale.ROOT);
            for (final PresetView view : views(kind)) {
                if (view.matches(needle)) {
                    return view;
                }
            }
            return null;
        }

        PhysicsSimulatorService.PresetEntry addNew(final PhysicsSimulatorService.CreatePresetRequest request) {
            final Object preset = buildPreset(request);
            group(request.kind()).add(preset);
            persist();
            return PresetView.describe(loader, preset, request.kind(), factory(request.kind()), aliases)
                    .entry();
        }

        PhysicsSimulatorService.PresetEntry replace(
                final PresetView existing, final PhysicsSimulatorService.CreatePresetRequest request) {
            final Object replacement = buildPreset(new PhysicsSimulatorService.CreatePresetRequest(
                    request.kind(),
                    existing.rawName(),
                    request.overwrite(),
                    request.positionNormalization(),
                    request.angleNormalization(),
                    request.inputs(),
                    request.vertices()));
            final List<Object> raw = group(request.kind());
            final int index = raw.indexOf(existing.raw());
            if (index < 0) {
                throw new IllegalArgumentException(ERR_PRESET_MISSING);
            }
            raw.set(index, replacement);
            persist();
            return PresetView.describe(loader, replacement, request.kind(), factory(request.kind()), aliases)
                    .entry();
        }

        void persist() {
            invoke(controllerInstance(loader), APP_CONTROLLER_PERSIST);
        }

        List<Object> factory(final PhysicsSimulatorService.PresetKind kind) {
            return kind == PhysicsSimulatorService.PresetKind.INPUT ? factoryInputs : factoryPendulums;
        }

        private Object buildPreset(final PhysicsSimulatorService.CreatePresetRequest request) {
            return request.kind() == PhysicsSimulatorService.PresetKind.INPUT
                    ? buildInputPreset(request)
                    : buildPendulumPreset(request);
        }

        private Object buildInputPreset(final PhysicsSimulatorService.CreatePresetRequest request) {
            final List<Object> items = new ArrayList<>();
            for (final PhysicsSimulatorService.InputPresetEntry entry : request.inputs()) {
                items.add(newInstance(
                        type(loader, PRESET_INPUT_ITEM_CLASS),
                        new Class<?>[] {String.class, float.class, int.class, boolean.class},
                        entry.parameterId(),
                        Float.valueOf(entry.weight()),
                        Integer.valueOf(inputTypeCode(entry.type())),
                        Boolean.valueOf(entry.reverse())));
            }
            return newInstance(
                    type(loader, PRESET_INPUT_CLASS),
                    new Class<?>[] {
                        String.class,
                        ArrayList.class,
                        type(loader, PRESET_NORMALIZATION_CLASS),
                        type(loader, PRESET_NORMALIZATION_CLASS)
                    },
                    request.name().strip(),
                    items,
                    buildNormalization(request.positionNormalization()),
                    buildNormalization(request.angleNormalization()));
        }

        private Object buildPendulumPreset(final PhysicsSimulatorService.CreatePresetRequest request) {
            final List<Object> items = new ArrayList<>();
            for (final PhysicsSimulatorService.PendulumPresetVertex vertex : request.vertices()) {
                items.add(newInstance(
                        type(loader, PRESET_PENDULUM_ITEM_CLASS),
                        new Class<?>[] {
                            int.class, float.class, float.class, float.class, float.class, float.class, float.class
                        },
                        Integer.valueOf(vertex.index()),
                        Float.valueOf(vertex.x()),
                        Float.valueOf(vertex.y()),
                        Float.valueOf(vertex.mobility()),
                        Float.valueOf(vertex.delay()),
                        Float.valueOf(vertex.acceleration()),
                        Float.valueOf(vertex.length())));
            }
            return newInstance(
                    type(loader, PRESET_PENDULUM_CLASS),
                    new Class<?>[] {String.class, ArrayList.class},
                    request.name().strip(),
                    items);
        }

        private Object buildNormalization(final PhysicsSimulatorService.NormalizationRange range) {
            return newInstance(
                    type(loader, PRESET_NORMALIZATION_CLASS),
                    new Class<?>[] {float.class, float.class, float.class},
                    Float.valueOf(range.min()),
                    Float.valueOf(range.defaultValue()),
                    Float.valueOf(range.max()));
        }

        private static int inputTypeCode(final String type) {
            final String normalized = type.strip().toUpperCase(Locale.ROOT);
            return switch (normalized) {
                case TYPE_Y -> INPUT_TYPE_Y;
                case TYPE_ANGLE -> INPUT_TYPE_ANGLE;
                default -> INPUT_TYPE_X;
            };
        }

        private static List<Object> mutableObjects(final Object value) {
            if (!(value instanceof List<?> list)) {
                throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
            }
            // Verified host preset list is narrowed to mutable List<Object>.
            @SuppressWarnings("unchecked")
            final List<Object> live = (List<Object>) list;
            return live;
        }

        private static List<Object> objects(final Object value) {
            return new ArrayList<>(asList(value));
        }

        private static Object controllerInstance(final ClassLoader loader) {
            return NativePhysicsSimulatorBridge.getStaticField(
                    type(loader, APP_CONTROLLER_CLASS), APP_CONTROLLER_SINGLETON_FIELD);
        }

        private static Object storeInstance(final ClassLoader loader) {
            final Object store = invoke(controllerInstance(loader), APP_CONTROLLER_STORE_GETTER);
            if (store == null) {
                throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
            }
            return store;
        }

        private static Map<String, FactoryMeta> readFactoryAliases(final ClassLoader loader) {
            final Map<String, FactoryMeta> aliases = new LinkedHashMap<>();
            try (var stream = loader.getResourceAsStream(FACTORY_PRESET_RESOURCE)) {
                if (stream == null) {
                    return aliases;
                }
                final String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                for (final String element : presetElements(text)) {
                    final String rawName = attribute(element, NAME_ATTRIBUTE);
                    final String alias = attribute(element, ALIAS_ATTRIBUTE);
                    if (rawName.isEmpty()) {
                        continue;
                    }
                    final String plainKey =
                            rawName.startsWith(BUILT_IN_PREFIX) ? rawName.substring(BUILT_IN_PREFIX.length()) : rawName;
                    final String localizedName = PresetView.localized(loader, plainKey);
                    final FactoryMeta meta = new FactoryMeta(rawName, plainKey, localizedName, alias);
                    aliases.putIfAbsent(rawName, meta);
                    aliases.putIfAbsent(plainKey, meta);
                    if (!localizedName.isBlank()) {
                        aliases.putIfAbsent(localizedName, meta);
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // An unreadable factory resource degrades to key-only preset labels.
            }
            return aliases;
        }

        private static List<String> presetElements(final String text) {
            final List<String> elements = new ArrayList<>();
            int cursor = 0;
            while (true) {
                final int start = text.indexOf("<" + PRESET_ELEMENT, cursor);
                if (start < 0) {
                    return elements;
                }
                final int end = text.indexOf('>', start);
                if (end < 0) {
                    return elements;
                }
                elements.add(text.substring(start, end));
                cursor = end + 1;
            }
        }

        private static String attribute(final String element, final String name) {
            final Matcher matcher = ATTRIBUTE_PATTERN.matcher(element);
            while (matcher.find()) {
                if (name.equals(matcher.group(1))) {
                    return matcher.group(2);
                }
            }
            return "";
        }
    }

    /** Factory metadata connecting a Cubism message key, localized title, and Japanese alias. */
    record FactoryMeta(String rawKey, String plainKey, String localizedName, String aliasName) {}

    /** One preset of the merged catalog with its resolved labels. */
    record PresetView(
            Object raw,
            String key,
            String plainKey,
            String rawName,
            String displayName,
            String aliasName,
            PhysicsSimulatorService.PresetKind kind,
            boolean builtIn,
            List<?> items) {

        static PresetView describe(
                final ClassLoader loader,
                final Object raw,
                final PhysicsSimulatorService.PresetKind kind,
                final List<Object> factoryGroup,
                final Map<String, FactoryMeta> aliases) {
            final String rawName = rawNameOf(raw);
            final FactoryMeta meta = aliases.get(rawName);
            final boolean builtIn =
                    meta != null || factoryGroup.stream().anyMatch(candidate -> rawName.equals(rawNameOf(candidate)));
            final String plainKey = meta != null
                    ? meta.plainKey()
                    : rawName.startsWith(BUILT_IN_PREFIX) ? rawName.substring(BUILT_IN_PREFIX.length()) : rawName;
            final String key = meta != null ? meta.rawKey() : rawName;
            final String displayName = meta != null && !meta.localizedName().isBlank()
                    ? meta.localizedName()
                    : builtIn ? localized(loader, plainKey) : rawName;
            final String aliasName = meta != null ? meta.aliasName() : "";
            return new PresetView(
                    raw,
                    key,
                    plainKey,
                    rawName,
                    displayName.isBlank() ? rawName : displayName,
                    aliasName,
                    kind,
                    builtIn,
                    asList(invoke(raw, GET_ITEMS)));
        }

        static String rawNameOf(final Object preset) {
            final Object name = preset == null ? null : invoke(preset, GET_NAME);
            return name instanceof String text ? text : "";
        }

        static String localized(final ClassLoader loader, final String key) {
            try {
                final Class<?> bundleClass = type(loader, MESSAGE_BUNDLE_CLASS);
                final Object bundle =
                        NativePhysicsSimulatorBridge.getStaticField(bundleClass, MESSAGE_BUNDLE_INSTANCE_FIELD);
                final Object text = invoke(bundle, MESSAGE_BUNDLE_LOOKUP, key, new String[0]);
                return text instanceof String resolved && !resolved.isBlank() ? resolved : key;
            } catch (RuntimeException | LinkageError failure) {
                return key;
            }
        }

        boolean matches(final String needle) {
            return key.toLowerCase(Locale.ROOT).equals(needle)
                    || plainKey.toLowerCase(Locale.ROOT).equals(needle)
                    || rawName.toLowerCase(Locale.ROOT).equals(needle)
                    || displayName.toLowerCase(Locale.ROOT).equals(needle)
                    || aliasName.toLowerCase(Locale.ROOT).equals(needle);
        }

        PhysicsSimulatorService.PresetEntry entry() {
            return new PhysicsSimulatorService.PresetEntry(
                    key,
                    rawName,
                    displayName,
                    aliasName,
                    kind,
                    builtIn,
                    normalization(GET_POSITION_NORMALIZATION),
                    normalization(GET_ANGLE_NORMALIZATION),
                    inputs(),
                    vertices());
        }

        private PhysicsSimulatorService.NormalizationRange normalization(final String getter) {
            if (kind != PhysicsSimulatorService.PresetKind.INPUT) {
                return null;
            }
            final Object range = invoke(raw, getter);
            if (range == null) {
                return null;
            }
            return new PhysicsSimulatorService.NormalizationRange(
                    readFloat(invoke(range, NORMALIZATION_MIN), 0.0F),
                    readFloat(invoke(range, NORMALIZATION_DEFAULT), 0.0F),
                    readFloat(invoke(range, NORMALIZATION_MAX), 0.0F));
        }

        private List<PhysicsSimulatorService.InputPresetEntry> inputs() {
            final List<PhysicsSimulatorService.InputPresetEntry> entries = new ArrayList<>();
            if (kind != PhysicsSimulatorService.PresetKind.INPUT) {
                return entries;
            }
            for (final Object item : items) {
                final Object source = invoke(item, ITEM_SOURCE);
                entries.add(new PhysicsSimulatorService.InputPresetEntry(
                        source instanceof String text ? text : "",
                        typeName(readInt(invoke(item, ITEM_TYPE), INPUT_TYPE_X)),
                        readFloat(invoke(item, ITEM_WEIGHT), 0.0F),
                        readBoolean(invoke(item, ITEM_REFLECT), false)));
            }
            return entries;
        }

        private List<PhysicsSimulatorService.PendulumPresetVertex> vertices() {
            final List<PhysicsSimulatorService.PendulumPresetVertex> entries = new ArrayList<>();
            if (kind != PhysicsSimulatorService.PresetKind.PHYSICS_MODEL) {
                return entries;
            }
            for (final Object item : items) {
                entries.add(new PhysicsSimulatorService.PendulumPresetVertex(
                        readInt(invoke(item, VERTEX_INDEX), 0),
                        readFloat(invoke(item, VERTEX_X), 0.0F),
                        readFloat(invoke(item, VERTEX_Y), 0.0F),
                        readFloat(invoke(item, VERTEX_MOBILITY), 0.0F),
                        readFloat(invoke(item, VERTEX_DELAY), 0.0F),
                        readFloat(invoke(item, VERTEX_ACCELERATION), 0.0F),
                        Math.max(0.0F, readFloat(invoke(item, VERTEX_LENGTH), 0.0F))));
            }
            return entries;
        }

        private static String typeName(final int code) {
            return switch (code) {
                case INPUT_TYPE_Y -> TYPE_Y;
                case INPUT_TYPE_ANGLE -> TYPE_ANGLE;
                default -> TYPE_X;
            };
        }
    }
}
