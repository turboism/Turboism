package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_DESTINATION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GRAVITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GUID;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ID;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SETTING_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_VERTICES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_WIND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.ID_STRING;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.SETUP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.SET_SETTING_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.UPDATE_MODEL_INSTANCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.effectiveScaleOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.groupIdOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invokeFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.typeNameOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.writeEffectiveScale;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/**
 * Drives deterministic physics evaluation sweeps and output-scale calibration for
 * {@link NativePhysicsSimulatorBridge}.
 *
 * <p>Simulation runs Cubism's own {@code doc.gameData.physics.b} evaluator tick by tick, so the
 * reported peaks are the peaks the Editor itself would record. Model pose is fully restored before
 * the call returns; only the recorded peak trackers can survive, and only on request.</p>
 */
final class NativePhysicsSimulationEngine {

    private static final String EVALUATOR_CLASS = hostSymbol("evaluatorClass");

    private static final String EVALUATOR_STEP = hostSymbol("evaluatorStep");
    private static final String JSON_LOADER_CLASS = "com.live2d.cubism.doc.gameData.importer.CPhysicsJsonLoader";
    private static final String JSON_LOADER_IMPORT = hostSymbol("jsonLoaderImport");
    private static final String JSON_LOADER_ERRORS = hostSymbol("jsonLoaderErrors");
    private static final String JSON_LOADER_WARNINGS = hostSymbol("jsonLoaderWarnings");
    private static final String JSON_EXPORTER_CLASS = hostSymbol("jsonExporterClass");
    private static final String JSON_EXPORTER_WRITE = hostSymbol("jsonExporterWrite");
    private static final String CREATE_VERIFIED_SETTING_SET = "createVerifiedSettingSet";
    private static final String VERIFIED_WARNINGS = hostSymbol("verifiedWarnings");
    private static final String WARNING_GROUP = hostSymbol("warningGroup");
    private static final String WARNING_MESSAGE = hostSymbol("warningMessage");
    private static final String VECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final String ARRAY_LIST_CLASS = "com.live2d.type.CArrayList";
    private static final String FUNCTION1_CLASS = "kotlin.jvm.functions.Function1";
    private static final String UNIT_CLASS = "kotlin.Unit";
    private static final String UNIT_INSTANCE_FIELD = "INSTANCE";
    private static final String CONFIG_CLASS = "com.live2d.util.UUConfig";
    private static final String CONFIG_SINGLETON_FIELD = hostSymbol("configSingletonField");
    private static final String CONFIG_WRITE = hostSymbol("configWrite");
    private static final String PHYSICS_SETTINGS_SET_CLASS =
            "com.live2d.cubism.doc.gameData.physics.CPhysicsSettingsSourceSet";
    private static final String DEFAULT_FPS_FIELD = "DEFAULT_FPS";

    private static final String GET_MIN_VALUE = "getMinValue";
    private static final String GET_DEFAULT_VALUE = "getDefaultValue";
    private static final String GET_MAX_VALUE = "getMaxValue";
    private static final String GET_VALUE = "getValue";
    private static final String SET_VALUE = "setValue";
    private static final String GET_PARAMETERS = "getParameters";
    private static final String GET_POSITION = "getPosition";
    private static final String GET_OLD_POSITION = "getOldPosition";
    private static final String GET_LOCAL_POSITION = "getLocalPosition";
    private static final String GET_X = "getX";
    private static final String GET_Y = "getY";
    private static final String GET_PEAK_NEGATIVE = "getValueBelowMinimum";
    private static final String GET_PEAK_POSITIVE = "getValueExceededMaximum";
    private static final String SET_PEAK_NEGATIVE = "setValueBelowMinimum";
    private static final String SET_PEAK_POSITIVE = "setValueExceededMaximum";
    private static final String UPDATE_PHYSICS_SETTINGS = "updatePhysicsSettings";
    private static final String GET_OUTPUT_TYPE = "getType";
    private static final String GET_OUTPUT_WEIGHT = "getWeight";
    private static final String GET_VERTEX_INDEX = "getVertexIndex";
    private static final String SET_INPUTS = "setInputs";
    private static final String SET_OUTPUTS = "setOutputs";
    private static final String PARAMETER_SOURCE_GET = "get";

    private static final String OP_ADJUST_OUTPUT_SCALE = "physics.adjustOutputScale";
    private static final String LABEL_ADJUST_OUTPUT_SCALE = "Adjust Physics Output Scale";
    private static final String OP_IMPORT_JSON = "physics.importJson";
    private static final String LABEL_IMPORT_JSON = "Import Physics JSON";
    private static final String OP_RESET_FPS = "physics.resetCalculationFps";
    private static final String LABEL_RESET_FPS = "Reset Physics Calculation FPS";
    private static final String OP_CLEAN_INVALID_PARAMS = "physics.cleanInvalidParameters";
    private static final String LABEL_CLEAN_INVALID_PARAMS = "Clean Invalid Physics Parameters";

    private static final String AUTO_UPDATE_MAX_OUTPUT_CONFIG_KEY =
            "ViewerPhysicsUI.checkBtnAutoUpdateOutput.isSelected";

    private static final int MAX_PHYSICS_JSON_BYTES = 16 * 1024 * 1024;
    private static final String TEMP_PHYSICS_JSON_PREFIX = "turboism-physics-json-";
    private static final String PHYSICS_JSON_SUFFIX = ".physics3.json";

    private static final float MIN_SCALE = 0.001F;
    private static final int SCALE_DECIMALS = 3;
    private static final float RATIO_EPSILON = 1.0E-6F;
    private static final float FIT_EPSILON = 1.0E-4F;
    private static final float PERCENT_SCALE = 100.0F;
    private static final float NEUTRAL_SCALE = 1.0F;
    private static final float RESET_PEAK = 0.0F;
    private static final float MIN_NORMALIZED_LEVEL = 0.0F;
    private static final float MAX_NORMALIZED_LEVEL = 1.0F;
    private static final float IMPULSE_OVERSHOOT = 0.15F;
    private static final int MINIMUM_SWEEP_STEPS = 8;
    private static final int DEFAULT_ADJUST_SWEEP_STEPS = 120;
    private static final int EXCITATION_KEYFRAMES = 8;
    private static final int EVALUATOR_STEP_ARITY = 10;
    private static final int TRANSIENT_FPS = 60;
    private static final float TRANSIENT_DELTA_SECONDS = 1.0F / TRANSIENT_FPS;
    private static final int CANCELLATION_BATCH_FRAMES = 30;
    private static final int TWO_SECONDS_FRAMES = TRANSIENT_FPS * 2;
    private static final int ONE_SECOND_FRAMES = TRANSIENT_FPS;
    private static final float SATURATION_BOUND_MARGIN = 0.01F;
    private static final float SATURATION_RATIO_LIMIT = 0.99F;
    private static final float SETTLE_RATIO_BAND = 0.05F;
    private static final List<String> DEFAULT_TRANSIENT_SCENARIOS =
            List.of("sweep_0.5hz", "sweep_1.0hz", "sweep_1.35hz", "sweep_1.6hz", "gaze", "blink", "nod");
    private static final List<String> DEFAULT_RELEASE_SCENARIOS = List.of("release_1f", "release_15f", "release_30f");

    private static final String OPERATION_SIMULATE = "Simulate physics";
    private static final String OPERATION_SIMULATE_TRANSIENT = "Audit physics transient response";
    private static final String OPERATION_ADJUST_SCALE = "Adjust physics output scale";
    private static final String OPERATION_IMPORT_JSON = "Import physics JSON";
    private static final String OPERATION_EXPORT_JSON = "Export physics JSON";
    private static final String ERR_JSON_PAYLOAD = "Physics JSON payload is empty or oversized.";
    private static final String WARNING_SEPARATOR = ": ";

    private NativePhysicsSimulationEngine() {}

    /** Sweeps deterministic input excitations and reports the peak response of every output. */
    static PhysicsSimulatorService.SimulationResult simulate(final PhysicsSimulatorService.SimulationRequest request) {
        Objects.requireNonNull(request, "request");
        return EditorHostThread.dispatch(OPERATION_SIMULATE, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            return runSweeps(context, request, true);
        });
    }

    /** Runs a deterministic 60Hz transient or hold-and-release physics audit on the active model. */
    static PhysicsSimulatorService.TransientSimulationResult simulateTransient(
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        Objects.requireNonNull(request, "request");
        if (!request.applyToLiveOutputs()) {
            return EditorHostThread.dispatch(OPERATION_SIMULATE_TRANSIENT, () -> {
                final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                return runTransientAudit(context, request, NativePhysicsSimulationEngine::checkThreadNotInterrupted);
            });
        }
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                snapshotCurrentSpec(OPERATION_SIMULATE_TRANSIENT, authoring);
        return PhysicsSettingsWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                PhysicsSettingsLifecycleEvent.Operation.SIMULATE_TRANSIENT,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> EditorHostThread.dispatch(OPERATION_SIMULATE_TRANSIENT, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    PhysicsSettingsWriteCoordinator.revalidateTargetModel(authoring, snapshot, context);
                    return runTransientAudit(
                            context, request, NativePhysicsSimulationEngine::checkThreadNotInterrupted);
                }),
                result -> result != null && result.available());
    }

    private static void checkThreadNotInterrupted() {
        if (Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Physics transient simulation cancelled.");
        }
    }

    /** Applies one output-scale calibration action to the requested physics groups. */
    static PhysicsSimulatorService.OutputAdjustmentResult adjustOutputScale(
            final PhysicsSimulatorService.OutputAdjustmentRequest request) {
        Objects.requireNonNull(request, "request");
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                snapshotCurrentSpec(OPERATION_ADJUST_SCALE, authoring);
        final boolean[] mutated = {false};
        return PhysicsSettingsWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                PhysicsSettingsLifecycleEvent.Operation.ADJUST_OUTPUT_SCALE,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> EditorHostThread.dispatch(OPERATION_ADJUST_SCALE, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    PhysicsSettingsWriteCoordinator.revalidateTargetModel(authoring, snapshot, context);
                    final List<?> sources = asList(invoke(context.settingsSet(), GET_SOURCES));
                    final Map<String, Object> groupsById = groupsById(sources);
                    final List<String> groupIds = resolveGroupIds(sources, request.groupIds());
                    if (needsPeakMeasurement(request)) {
                        runSweeps(
                                context,
                                new PhysicsSimulatorService.SimulationRequest(
                                        groupIds, DEFAULT_ADJUST_SWEEP_STEPS, NEUTRAL_SCALE, true),
                                false);
                    }
                    final List<PhysicsSimulatorService.AdjustedOutputScale> adjusted = new ArrayList<>();
                    final List<PlannedOutputAdjustment> plans = new ArrayList<>();
                    final Map<String, Object> parametersByGuid = parametersByGuid(context);
                    for (final String groupId : groupIds) {
                        final Object nativeGroup = groupsById.get(groupId);
                        if (nativeGroup == null) {
                            continue;
                        }
                        planAdjustment(request, nativeGroup, parametersByGuid, adjusted, plans);
                    }
                    final boolean hasDocumentChange = plans.stream().anyMatch(PlannedOutputAdjustment::changesDocument);
                    if (hasDocumentChange) {
                        final String subjectId = "physics:output-scale";
                        authoring
                                .authoringWriter()
                                .apply(EditorAuthoringWrite.of(OP_ADJUST_OUTPUT_SCALE, LABEL_ADJUST_OUTPUT_SCALE)
                                        .subject(subjectId)
                                        .refusalLabel("PhysicsSimulator.adjustOutputScale")
                                        .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                                edit,
                                                transactionLabel,
                                                context.settingsSet(),
                                                () -> refreshPhysics(context)))
                                        .mutate(() -> {
                                            for (final PlannedOutputAdjustment plan : plans) {
                                                if (!plan.changesDocument()) {
                                                    continue;
                                                }
                                                if (plan.resetMax()) {
                                                    invokeFloat(plan.output(), SET_PEAK_NEGATIVE, RESET_PEAK);
                                                    invokeFloat(plan.output(), SET_PEAK_POSITIVE, RESET_PEAK);
                                                } else if (plan.scaleAdjusted()) {
                                                    writeEffectiveScale(plan.output(), plan.newScale());
                                                    clampPeaksToParameter(plan.output(), plan.parameter());
                                                }
                                            }
                                            refreshPhysics(context);
                                        })
                                        .verifyApplied(() -> verifyOutputAdjustments(plans))
                                        .compensate(() -> {
                                            for (final PlannedOutputAdjustment plan : plans) {
                                                if (!plan.changesDocument()) {
                                                    continue;
                                                }
                                                if (plan.scaleAdjusted()) {
                                                    writeEffectiveScale(plan.output(), plan.oldScale());
                                                }
                                                invokeFloat(plan.output(), SET_PEAK_NEGATIVE, plan.oldPeakNeg());
                                                invokeFloat(plan.output(), SET_PEAK_POSITIVE, plan.oldPeakPos());
                                            }
                                            refreshPhysics(context);
                                        })
                                        .restored(() -> verifyOutputAdjustmentsRestored(plans))
                                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                        .afterCommit(
                                                () -> authoring.notifyCommitted(subjectId, LABEL_ADJUST_OUTPUT_SCALE))
                                        .build());
                        mutated[0] = true;
                    }
                    if (request.autoUpdateMaxOutput() != null) {
                        applyAutoUpdateMaxOutput(
                                context, request.autoUpdateMaxOutput().booleanValue());
                        mutated[0] = true;
                    }
                    authoring.requireCurrentModel(snapshot.modelIdentity(), context.model());
                    return new PhysicsSimulatorService.OutputAdjustmentResult(true, request.action(), adjusted);
                }),
                result -> result != null && result.available() && mutated[0]);
    }

    /** Replaces the active model physics settings from a {@code .physics3.json} payload. */
    static PhysicsSimulatorService.PhysicsJsonImportResult importPhysicsJson(final byte[] jsonBytes) {
        if (jsonBytes == null || jsonBytes.length == 0 || jsonBytes.length > MAX_PHYSICS_JSON_BYTES) {
            throw new IllegalArgumentException(ERR_JSON_PAYLOAD);
        }
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final PhysicsSettingsWriteCoordinator.TargetSnapshot fallbackSnapshot =
                snapshotCurrentSpec(OPERATION_IMPORT_JSON, authoring);
        final int[] targetSpec =
                extractJsonTargetSpec(jsonBytes, fallbackSnapshot.groupCount(), fallbackSnapshot.settingFps());
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                new PhysicsSettingsWriteCoordinator.TargetSnapshot(
                        fallbackSnapshot.modelIdentity(),
                        fallbackSnapshot.model(),
                        fallbackSnapshot.settingsSet(),
                        targetSpec[0],
                        targetSpec[1]);
        return PhysicsSettingsWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                PhysicsSettingsLifecycleEvent.Operation.IMPORT_JSON,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> EditorHostThread.dispatch(OPERATION_IMPORT_JSON, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    PhysicsSettingsWriteCoordinator.revalidateTargetModel(authoring, snapshot, context);
                    Path tempFile = null;
                    try {
                        tempFile = Files.createTempFile(TEMP_PHYSICS_JSON_PREFIX, PHYSICS_JSON_SUFFIX);
                        Files.write(tempFile, jsonBytes);
                        final Class<?> loaderClass = type(context.loader(), JSON_LOADER_CLASS);
                        final Object loader = newInstance(loaderClass, new Class<?>[0]);
                        final File source = tempFile.toFile();
                        final PhysicsSettingsWriteCoordinator.SettingsBackup backup =
                                PhysicsSettingsWriteCoordinator.captureSettingsBackup(context.settingsSet());
                        final Object[] importedHolder = new Object[1];
                        final String subjectId = "physics:import-json";
                        authoring
                                .authoringWriter()
                                .apply(EditorAuthoringWrite.of(OP_IMPORT_JSON, LABEL_IMPORT_JSON)
                                        .subject(subjectId)
                                        .refusalLabel("PhysicsSimulator.importPhysicsJson")
                                        .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                                edit,
                                                transactionLabel,
                                                context.settingsSet(),
                                                () -> refreshPhysics(context)))
                                        .mutate(() -> {
                                            importedHolder[0] =
                                                    invoke(loader, JSON_LOADER_IMPORT, context.source(), source, null);
                                            refreshPhysics(context);
                                        })
                                        .verifyApplied(() -> verifyPhysicsImportApplied(
                                                context.settingsSet(), backup, importedHolder[0]))
                                        .compensate(() ->
                                                PhysicsSettingsWriteCoordinator.restoreSettingsBackup(context, backup))
                                        .restored(() -> PhysicsSettingsWriteCoordinator.verifySettingsBackup(
                                                context.settingsSet(), backup))
                                        .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                        .afterCommit(() -> {
                                            if (Boolean.TRUE.equals(importedHolder[0])) {
                                                authoring.notifyCommitted(subjectId, LABEL_IMPORT_JSON);
                                            }
                                        })
                                        .build());
                        authoring.requireCurrentModel(snapshot.modelIdentity(), context.model());
                        return new PhysicsSimulatorService.PhysicsJsonImportResult(
                                true,
                                Boolean.TRUE.equals(importedHolder[0]),
                                strings(invoke(loader, JSON_LOADER_ERRORS)),
                                warningMap(invoke(loader, JSON_LOADER_WARNINGS)),
                                currentSettingFps(context.settingsSet()));
                    } catch (IOException failure) {
                        throw new IllegalStateException(ERR_JSON_PAYLOAD, failure);
                    } finally {
                        deleteQuietly(tempFile);
                    }
                }),
                result -> result != null && result.imported());
    }

    /** Exports the active model physics settings as {@code .physics3.json} text. */
    static PhysicsSimulatorService.PhysicsJsonExportResult exportPhysicsJson(final boolean includeFps) {
        return EditorHostThread.dispatch(OPERATION_EXPORT_JSON, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            final Object verified = invoke(
                    context.settingsSet(), CREATE_VERIFIED_SETTING_SET, context.source(), Boolean.valueOf(includeFps));
            final Class<?> exporterClass = type(context.loader(), JSON_EXPORTER_CLASS);
            final Object exporter = newInstance(exporterClass, new Class<?>[0]);
            final Object json = invoke(exporter, JSON_EXPORTER_WRITE, context.source(), verified);
            return new PhysicsSimulatorService.PhysicsJsonExportResult(
                    true, json instanceof String text ? text : "", verifiedWarnings(verified));
        });
    }

    /** Resets the active model physics calculation FPS to Cubism's default value. */
    static int resetCalculationFps() {
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                EditorHostThread.dispatch(OPERATION_SIMULATE, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    final Object settingsSet = context.settingsSet();
                    if (settingsSet == null) {
                        throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
                    }
                    final String modelIdentity = NativePhysicsSimulatorBridge.resolveModelIdentity();
                    authoring.requireCurrentModel(modelIdentity, context.model());
                    final int groupCount =
                            asList(invoke(settingsSet, GET_SOURCES)).size();
                    final int defaultFps = defaultCalculationFps(context.loader());
                    return new PhysicsSettingsWriteCoordinator.TargetSnapshot(
                            modelIdentity, context.model(), settingsSet, groupCount, defaultFps);
                });
        final boolean[] mutated = {false};
        return PhysicsSettingsWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                PhysicsSettingsLifecycleEvent.Operation.RESET_CALCULATION_FPS,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> EditorHostThread.dispatch(OPERATION_SIMULATE, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    PhysicsSettingsWriteCoordinator.revalidateTargetModel(authoring, snapshot, context);
                    final int defaultFps = defaultCalculationFps(context.loader());
                    final Integer beforeFps = currentSettingFps(context.settingsSet());
                    if (beforeFps != null && beforeFps.intValue() == defaultFps) {
                        return effectiveFps(context.settingsSet(), defaultFps);
                    }
                    final String subjectId = "physics:calculation-fps";
                    authoring
                            .authoringWriter()
                            .apply(EditorAuthoringWrite.of(OP_RESET_FPS, LABEL_RESET_FPS)
                                    .subject(subjectId)
                                    .refusalLabel("PhysicsSimulator.resetCalculationFps")
                                    .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                            edit,
                                            transactionLabel,
                                            context.settingsSet(),
                                            () -> refreshPhysics(context)))
                                    .mutate(() -> {
                                        invoke(context.settingsSet(), SET_SETTING_FPS, Integer.valueOf(defaultFps));
                                        refreshPhysics(context);
                                    })
                                    .verifyApplied(() -> Objects.equals(
                                            currentSettingFps(context.settingsSet()), Integer.valueOf(defaultFps)))
                                    .compensate(() -> {
                                        if (beforeFps != null) {
                                            invoke(context.settingsSet(), SET_SETTING_FPS, beforeFps);
                                        }
                                        refreshPhysics(context);
                                    })
                                    .restored(() -> Objects.equals(currentSettingFps(context.settingsSet()), beforeFps))
                                    .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                    .afterCommit(() -> authoring.notifyCommitted(subjectId, LABEL_RESET_FPS))
                                    .build());
                    mutated[0] = true;
                    authoring.requireCurrentModel(snapshot.modelIdentity(), context.model());
                    NativePhysicsWindowController.refreshCalculationFps(Integer.valueOf(defaultFps));
                    return effectiveFps(context.settingsSet(), defaultFps);
                }),
                fps -> mutated[0] && fps != null && fps > 0);
    }

    /** Removes physics bindings whose parameter no longer exists on the active model. */
    static int cleanInvalidParameters() {
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                snapshotCurrentSpec(OPERATION_SIMULATE, authoring);
        return PhysicsSettingsWriteCoordinator.execute(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                PhysicsSettingsLifecycleEvent.Operation.CLEAN_INVALID_PARAMETERS,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> EditorHostThread.dispatch(OPERATION_SIMULATE, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    PhysicsSettingsWriteCoordinator.revalidateTargetModel(authoring, snapshot, context);
                    final Object parameterSources =
                            invoke(context.source(), NativePhysicsSimulatorBridge.PARAMETER_SOURCE_SET_GETTER);
                    if (parameterSources == null) {
                        return 0;
                    }
                    final List<PlannedPrune> plans = new ArrayList<>();
                    int removed = 0;
                    for (final Object nativeGroup : asList(invoke(context.settingsSet(), GET_SOURCES))) {
                        if (nativeGroup == null) {
                            continue;
                        }
                        final PlannedPrune plan = planPruneBindings(parameterSources, nativeGroup);
                        if (plan != null) {
                            plans.add(plan);
                            removed += plan.removedCount();
                        }
                    }
                    if (removed == 0) {
                        return 0;
                    }
                    final String subjectId = "physics:invalid-parameters";
                    authoring
                            .authoringWriter()
                            .apply(EditorAuthoringWrite.of(OP_CLEAN_INVALID_PARAMS, LABEL_CLEAN_INVALID_PARAMS)
                                    .subject(subjectId)
                                    .refusalLabel("PhysicsSimulator.cleanInvalidParameters")
                                    .admit((edit, transactionLabel) -> authoring.admitSimpleUndo(
                                            edit,
                                            transactionLabel,
                                            context.settingsSet(),
                                            () -> refreshPhysics(context)))
                                    .mutate(() -> {
                                        for (final PlannedPrune plan : plans) {
                                            invoke(
                                                    plan.group(),
                                                    SET_INPUTS,
                                                    newNativeList(context.loader(), plan.validInputs()));
                                            invoke(
                                                    plan.group(),
                                                    SET_OUTPUTS,
                                                    newNativeList(context.loader(), plan.validOutputs()));
                                        }
                                        refreshPhysics(context);
                                    })
                                    .verifyApplied(() -> verifyPruned(plans))
                                    .compensate(() -> {
                                        for (final PlannedPrune plan : plans) {
                                            invoke(
                                                    plan.group(),
                                                    SET_INPUTS,
                                                    newNativeList(context.loader(), plan.oldInputs()));
                                            invoke(
                                                    plan.group(),
                                                    SET_OUTPUTS,
                                                    newNativeList(context.loader(), plan.oldOutputs()));
                                        }
                                        refreshPhysics(context);
                                    })
                                    .restored(() -> verifyPruneRestored(plans))
                                    .refresh(PhysicsAuthoringRuntime.PHYSICS_REFRESH_REQUIREMENTS)
                                    .afterCommit(() -> authoring.notifyCommitted(subjectId, LABEL_CLEAN_INVALID_PARAMS))
                                    .build());
                    authoring.requireCurrentModel(snapshot.modelIdentity(), context.model());
                    return removed;
                }),
                removed -> removed != null && removed > 0);
    }

    /**
     * Computes the calibrated scale for one output binding.
     *
     * <p>Mirrors Cubism's output-scale dialog: the ratio of measured peak to parameter range drives
     * the new scale, the value rounds up to three decimals, and the result stays inside the caller's
     * cap. A zero-ratio output never changes scale because the ratio carries no signal.</p>
     */
    static ScaleAdjustment decideScale(
            final PhysicsSimulatorService.OutputAdjustmentAction action,
            final float peak,
            final float parameterMaxAbs,
            final float targetPercent,
            final float previousScale,
            final float maxScale) {
        Objects.requireNonNull(action, "action");
        if (action == PhysicsSimulatorService.OutputAdjustmentAction.RESET_SCALE) {
            return new ScaleAdjustment(NEUTRAL_SCALE, previousScale != NEUTRAL_SCALE);
        }
        if (action == PhysicsSimulatorService.OutputAdjustmentAction.RESET_MAX_OUTPUT) {
            return ScaleAdjustment.UNCHANGED;
        }
        if (parameterMaxAbs <= RATIO_EPSILON || peak <= RESET_PEAK) {
            return ScaleAdjustment.UNCHANGED;
        }
        final float ratio = peak / parameterMaxAbs;
        final float targetRatio = targetPercent / PERCENT_SCALE;
        final boolean required =
                switch (action) {
                    case BOOST -> ratio < targetRatio;
                    case REDUCE -> ratio > targetRatio;
                    case FIT -> Math.abs(ratio - targetRatio) > FIT_EPSILON;
                    default -> false;
                };
        if (!required) {
            return ScaleAdjustment.UNCHANGED;
        }
        final float rawScale = previousScale * targetRatio / ratio;
        final float rounded = BigDecimal.valueOf(rawScale)
                .setScale(SCALE_DECIMALS, RoundingMode.UP)
                .floatValue();
        final float clamped = Math.max(MIN_SCALE, Math.min(maxScale, rounded));
        if (clamped == previousScale) {
            return ScaleAdjustment.UNCHANGED;
        }
        return new ScaleAdjustment(clamped, true);
    }

    /** Reports the calculation FPS the host will actually use for an evaluation pass. */
    static int effectiveFps(final Object settingsSet, final int fallbackFps) {
        final Object rawFps = invoke(settingsSet, GET_SETTING_FPS);
        if (rawFps instanceof Integer fps && fps.intValue() > 0) {
            return fps.intValue();
        }
        return fallbackFps;
    }

    private static int defaultCalculationFps(final ClassLoader loader) {
        try {
            final Object value = NativePhysicsSimulatorBridge.getStaticField(
                    type(loader, PHYSICS_SETTINGS_SET_CLASS), DEFAULT_FPS_FIELD);
            return readInt(value, NativePhysicsSimulatorBridge.DEFAULT_CALCULATION_FPS);
        } catch (RuntimeException | LinkageError failure) {
            return NativePhysicsSimulatorBridge.DEFAULT_CALCULATION_FPS;
        }
    }

    private static Integer currentSettingFps(final Object settingsSet) {
        final Object raw = invoke(settingsSet, GET_SETTING_FPS);
        return raw instanceof Integer fps ? fps : null;
    }

    private static boolean needsPeakMeasurement(final PhysicsSimulatorService.OutputAdjustmentRequest request) {
        if (request.action() == PhysicsSimulatorService.OutputAdjustmentAction.RESET_SCALE
                || request.action() == PhysicsSimulatorService.OutputAdjustmentAction.RESET_MAX_OUTPUT) {
            return false;
        }
        return request.simulateBeforeAdjust();
    }

    private static void planAdjustment(
            final PhysicsSimulatorService.OutputAdjustmentRequest request,
            final Object nativeGroup,
            final Map<String, Object> parametersByGuid,
            final List<PhysicsSimulatorService.AdjustedOutputScale> adjusted,
            final List<PlannedOutputAdjustment> plans) {
        final String groupId = groupIdOf(nativeGroup);
        for (final Object output : asList(invoke(nativeGroup, GET_OUTPUTS))) {
            if (output == null) {
                continue;
            }
            final Object destination = invoke(output, GET_DESTINATION);
            final Object parameter = parametersByGuid.get(NativePhysicsSimulatorBridge.guidValue(destination));
            final float oldPeakNeg = readFloat(invoke(output, GET_PEAK_NEGATIVE), RESET_PEAK);
            final float oldPeakPos = readFloat(invoke(output, GET_PEAK_POSITIVE), RESET_PEAK);
            final float previousScale = effectiveScaleOf(output);
            if (request.action() == PhysicsSimulatorService.OutputAdjustmentAction.RESET_MAX_OUTPUT) {
                plans.add(new PlannedOutputAdjustment(
                        output, parameter, previousScale, previousScale, oldPeakNeg, oldPeakPos, true, false));
                adjusted.add(adjustedScale(groupId, output, parameter, previousScale, previousScale, 0.0F, false));
                continue;
            }
            final float peak = Math.max(Math.abs(oldPeakNeg), Math.abs(oldPeakPos));
            final float parameterMaxAbs = parameterMaxAbs(parameter);
            final ScaleAdjustment decision = decideScale(
                    request.action(),
                    peak,
                    parameterMaxAbs,
                    request.targetPercent(),
                    previousScale,
                    request.maxScale());
            final float newScale = decision.adjusted() ? decision.scale() : previousScale;
            plans.add(new PlannedOutputAdjustment(
                    output, parameter, previousScale, newScale, oldPeakNeg, oldPeakPos, false, decision.adjusted()));
            adjusted.add(adjustedScale(
                    groupId,
                    output,
                    parameter,
                    previousScale,
                    newScale,
                    percent(peak, parameterMaxAbs),
                    decision.adjusted()));
        }
    }

    private static void refreshPhysics(final NativePhysicsSimulatorBridge.HostContext context) {
        invoke(context.settingsSet(), SETUP, context.source());
        invoke(context.source(), UPDATE_MODEL_INSTANCES);
    }

    private static boolean verifyOutputAdjustments(final List<PlannedOutputAdjustment> plans) {
        for (final PlannedOutputAdjustment plan : plans) {
            if (!plan.changesDocument()) continue;
            if (plan.resetMax()) {
                if (Math.abs(readFloat(invoke(plan.output(), GET_PEAK_NEGATIVE), -1.0F) - RESET_PEAK) > RATIO_EPSILON
                        || Math.abs(readFloat(invoke(plan.output(), GET_PEAK_POSITIVE), -1.0F) - RESET_PEAK)
                                > RATIO_EPSILON) {
                    return false;
                }
            } else if (plan.scaleAdjusted()) {
                if (Math.abs(effectiveScaleOf(plan.output()) - plan.newScale()) > RATIO_EPSILON) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean verifyOutputAdjustmentsRestored(final List<PlannedOutputAdjustment> plans) {
        for (final PlannedOutputAdjustment plan : plans) {
            if (!plan.changesDocument()) continue;
            if (plan.scaleAdjusted() && Math.abs(effectiveScaleOf(plan.output()) - plan.oldScale()) > RATIO_EPSILON) {
                return false;
            }
            if (Math.abs(readFloat(invoke(plan.output(), GET_PEAK_NEGATIVE), -1.0F) - plan.oldPeakNeg()) > RATIO_EPSILON
                    || Math.abs(readFloat(invoke(plan.output(), GET_PEAK_POSITIVE), -1.0F) - plan.oldPeakPos())
                            > RATIO_EPSILON) {
                return false;
            }
        }
        return true;
    }

    private static PhysicsSettingsWriteCoordinator.TargetSnapshot snapshotCurrentSpec(
            final String operationLabel, final PhysicsAuthoringRuntime authoring) {
        return EditorHostThread.dispatch(operationLabel, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            final Object settingsSet = context.settingsSet();
            if (settingsSet == null) {
                throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
            }
            final String modelIdentity = NativePhysicsSimulatorBridge.resolveModelIdentity();
            authoring.requireCurrentModel(modelIdentity, context.model());
            final int groupCount = asList(invoke(settingsSet, GET_SOURCES)).size();
            final int settingFps = effectiveFps(settingsSet, 0);
            return new PhysicsSettingsWriteCoordinator.TargetSnapshot(
                    modelIdentity, context.model(), settingsSet, groupCount, settingFps);
        });
    }

    static int[] extractJsonTargetSpec(final byte[] jsonBytes, final int fallbackGroupCount, final int fallbackFps) {
        int groupCount = fallbackGroupCount;
        int settingFps = fallbackFps;
        try {
            final JsonNode root = RuntimeJson.standard().readTree(jsonBytes);
            if (root != null && root.isObject()) {
                final JsonNode physicsSettings = root.get("PhysicsSettings");
                if (physicsSettings != null && physicsSettings.isArray()) {
                    groupCount = physicsSettings.size();
                }
                final JsonNode metaFps = root.path("Meta").path("Fps");
                if (metaFps.isIntegralNumber() && metaFps.asInt() >= 0) {
                    settingFps = metaFps.asInt();
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Fall back to current settings counts when JSON is malformed; native importer handles validation.
        }
        return new int[] {groupCount, settingFps};
    }

    private static boolean verifyPhysicsImportApplied(
            final Object settingsSet,
            final PhysicsSettingsWriteCoordinator.SettingsBackup backup,
            final Object imported) {
        if (!Boolean.TRUE.equals(imported)) {
            return false;
        }
        final Object rawSources = invoke(settingsSet, GET_SOURCES);
        if (!(rawSources instanceof List<?> currentSources)) {
            return false;
        }
        if (!sameSourceList(currentSources, backup.sources())) {
            return true;
        }
        if (!Objects.equals(currentSettingFps(settingsSet), backup.fps())) {
            return true;
        }
        if (!Objects.equals(invoke(settingsSet, GET_GRAVITY), backup.gravity())) {
            return true;
        }
        return !Objects.equals(invoke(settingsSet, GET_WIND), backup.wind());
    }

    private static boolean sameSourceList(final List<?> current, final List<Object> backup) {
        if (current.size() != backup.size()) {
            return false;
        }
        for (int index = 0; index < current.size(); index++) {
            if (current.get(index) != backup.get(index)) {
                return false;
            }
        }
        return true;
    }

    private static PlannedPrune planPruneBindings(final Object parameterSources, final Object nativeGroup) {
        final List<Object> oldInputs = new ArrayList<>(asList(invoke(nativeGroup, GET_INPUTS)));
        final List<Object> oldOutputs = new ArrayList<>(asList(invoke(nativeGroup, GET_OUTPUTS)));
        final List<Object> validInputs = new ArrayList<>();
        int removed = 0;
        for (final Object input : oldInputs) {
            if (input != null && exists(parameterSources, invoke(input, GET_SOURCE))) {
                validInputs.add(input);
            } else if (input != null) {
                removed++;
            }
        }
        final List<Object> validOutputs = new ArrayList<>();
        for (final Object output : oldOutputs) {
            if (output != null && exists(parameterSources, invoke(output, GET_DESTINATION))) {
                validOutputs.add(output);
            } else if (output != null) {
                removed++;
            }
        }
        if (removed == 0) {
            return null;
        }
        return new PlannedPrune(
                nativeGroup,
                List.copyOf(oldInputs),
                List.copyOf(oldOutputs),
                List.copyOf(validInputs),
                List.copyOf(validOutputs),
                removed);
    }

    private static boolean verifyPruned(final List<PlannedPrune> plans) {
        for (final PlannedPrune plan : plans) {
            if (asList(invoke(plan.group(), GET_INPUTS)).size()
                            != plan.validInputs().size()
                    || asList(invoke(plan.group(), GET_OUTPUTS)).size()
                            != plan.validOutputs().size()) {
                return false;
            }
        }
        return true;
    }

    private static boolean verifyPruneRestored(final List<PlannedPrune> plans) {
        for (final PlannedPrune plan : plans) {
            if (asList(invoke(plan.group(), GET_INPUTS)).size()
                            != plan.oldInputs().size()
                    || asList(invoke(plan.group(), GET_OUTPUTS)).size()
                            != plan.oldOutputs().size()) {
                return false;
            }
        }
        return true;
    }

    private record PlannedOutputAdjustment(
            Object output,
            Object parameter,
            float oldScale,
            float newScale,
            float oldPeakNeg,
            float oldPeakPos,
            boolean resetMax,
            boolean scaleAdjusted) {
        boolean changesDocument() {
            return scaleAdjusted
                    || (resetMax && (Math.abs(oldPeakNeg) > RATIO_EPSILON || Math.abs(oldPeakPos) > RATIO_EPSILON));
        }
    }

    private record PlannedPrune(
            Object group,
            List<Object> oldInputs,
            List<Object> oldOutputs,
            List<Object> validInputs,
            List<Object> validOutputs,
            int removedCount) {}

    private static void clampPeaksToParameter(final Object output, final Object parameter) {
        if (parameter == null) {
            return;
        }
        final Object parameterSource = invoke(parameter, GET_SOURCE);
        if (parameterSource == null) {
            return;
        }
        invokeFloat(output, SET_PEAK_NEGATIVE, readFloat(invoke(parameterSource, GET_MIN_VALUE), RESET_PEAK));
        invokeFloat(output, SET_PEAK_POSITIVE, readFloat(invoke(parameterSource, GET_MAX_VALUE), RESET_PEAK));
    }

    private static PhysicsSimulatorService.AdjustedOutputScale adjustedScale(
            final String groupId,
            final Object output,
            final Object parameter,
            final float previousScale,
            final float newScale,
            final float percent,
            final boolean adjusted) {
        return new PhysicsSimulatorService.AdjustedOutputScale(
                groupId,
                parameterIdOf(invoke(output, GET_DESTINATION), parameter),
                readInt(invoke(output, GET_VERTEX_INDEX), 0),
                typeNameOf(invoke(output, GET_OUTPUT_TYPE)),
                previousScale,
                newScale,
                percent,
                adjusted);
    }

    static void applyAutoUpdateMaxOutput(
            final NativePhysicsSimulatorBridge.HostContext context, final boolean selected) {
        try {
            final Object config = NativePhysicsSimulatorBridge.getStaticField(
                    type(context.loader(), CONFIG_CLASS), CONFIG_SINGLETON_FIELD);
            invoke(config, CONFIG_WRITE, AUTO_UPDATE_MAX_OUTPUT_CONFIG_KEY, Boolean.valueOf(selected));
        } catch (RuntimeException | LinkageError ignored) {
            // The configuration store is best-effort; the live checkbox still carries the request.
        }
        NativePhysicsWindowController.applyAutoUpdateMaxOutputCheckbox(selected);
    }

    private static float parameterMaxAbs(final Object parameter) {
        if (parameter == null) {
            return RESET_PEAK;
        }
        final Object parameterSource = invoke(parameter, GET_SOURCE);
        if (parameterSource == null) {
            return RESET_PEAK;
        }
        final float min = readFloat(invoke(parameterSource, GET_MIN_VALUE), RESET_PEAK);
        final float max = readFloat(invoke(parameterSource, GET_MAX_VALUE), RESET_PEAK);
        return Math.max(Math.abs(min), Math.abs(max));
    }

    private static float percent(final float peak, final float parameterMaxAbs) {
        return parameterMaxAbs > RATIO_EPSILON ? (peak / parameterMaxAbs) * PERCENT_SCALE : RESET_PEAK;
    }

    private static Map<String, Object> parametersByGuid(final NativePhysicsSimulatorBridge.HostContext context) {
        if (context.parameterSet() == null) {
            return new LinkedHashMap<>();
        }
        return parametersByGuid(asList(invoke(context.parameterSet(), GET_PARAMETERS)));
    }

    private static Map<String, Object> parametersByGuid(final List<?> parameters) {
        final Map<String, Object> byGuid = new LinkedHashMap<>();
        for (final Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            final String guid = NativePhysicsSimulatorBridge.guidValue(invoke(parameter, GET_GUID));
            if (!guid.isEmpty()) {
                byGuid.putIfAbsent(guid, parameter);
            }
        }
        return byGuid;
    }

    private static Map<String, Object> groupsById(final List<?> sources) {
        final Map<String, Object> byId = new LinkedHashMap<>();
        for (final Object rawSource : sources) {
            if (rawSource != null) {
                byId.putIfAbsent(groupIdOf(rawSource), rawSource);
            }
        }
        return byId;
    }

    private static List<String> resolveGroupIds(final List<?> sources, final List<String> requested) {
        if (requested != null && !requested.isEmpty()) {
            return requested;
        }
        final List<String> enabled = new ArrayList<>();
        for (final Object rawSource : sources) {
            if (rawSource != null) {
                enabled.add(groupIdOf(rawSource));
            }
        }
        return enabled;
    }

    private static boolean exists(final Object parameterSources, final Object rawGuid) {
        if (rawGuid == null) {
            return false;
        }
        try {
            return invoke(parameterSources, PARAMETER_SOURCE_GET, rawGuid) != null;
        } catch (RuntimeException | LinkageError failure) {
            return false;
        }
    }

    private static Object newNativeList(final ClassLoader loader, final List<Object> values) {
        final Object list = newInstance(type(loader, ARRAY_LIST_CLASS), new Class<?>[0]);
        // Reflectively constructed host ArrayList is populated as List<Object>.
        @SuppressWarnings("unchecked")
        final List<Object> target = (List<Object>) list;
        target.addAll(values);
        return list;
    }

    static PhysicsSimulatorService.SimulationResult runSweeps(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.SimulationRequest request,
            final boolean honourApplyToLiveOutputs) {
        final Object settingsSet = context.settingsSet();
        if (settingsSet == null) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        final int fallbackFps = defaultCalculationFps(context.loader());
        final int fps = effectiveFps(settingsSet, fallbackFps);
        final float deltaSeconds = 1.0F / fps;
        final List<?> sources = asList(invoke(settingsSet, GET_SOURCES));
        final List<?> modelParameters =
                context.parameterSet() == null ? List.of() : asList(invoke(context.parameterSet(), GET_PARAMETERS));
        final Map<String, Object> groupsById = groupsById(sources);
        final Map<String, Object> parametersByGuid = parametersByGuid(modelParameters);
        final List<String> groupIds = resolveGroupIds(sources, request.groupIds());
        final Object gravity = invoke(settingsSet, GET_GRAVITY);
        final Object wind = invoke(settingsSet, GET_WIND);
        final Object evaluator = newInstance(type(context.loader(), EVALUATOR_CLASS), new Class<?>[0]);
        final Object noop = noopFunction(context.loader());
        final PoseSnapshot pose = PoseSnapshot.capture(context.loader(), modelParameters, sources);
        final Map<Object, float[]> previousPeaks = new LinkedHashMap<>();
        int totalSteps = 0;
        try {
            for (final String groupId : groupIds) {
                final Object nativeGroup = groupsById.get(groupId);
                if (nativeGroup == null) {
                    continue;
                }
                capturePeaks(nativeGroup, previousPeaks);
                prepareGroup(nativeGroup);
                totalSteps += sweepGroup(
                        context, request, nativeGroup, evaluator, gravity, wind, deltaSeconds, noop, parametersByGuid);
            }
            final List<PhysicsSimulatorService.SimulatedOutputMetric> metrics = new ArrayList<>();
            for (final String groupId : groupIds) {
                final Object nativeGroup = groupsById.get(groupId);
                if (nativeGroup == null) {
                    continue;
                }
                collectMetrics(groupId, nativeGroup, parametersByGuid, metrics);
            }
            if (honourApplyToLiveOutputs && !request.applyToLiveOutputs()) {
                previousPeaks.forEach(NativePhysicsSimulationEngine::restorePeak);
            }
            return new PhysicsSimulatorService.SimulationResult(true, fps, totalSteps, metrics);
        } finally {
            pose.restore(context);
        }
    }

    static PhysicsSimulatorService.TransientSimulationResult runTransientAudit(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.TransientSimulationRequest request,
            final Runnable cancellationCheck) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");
        final Runnable checkCancel = cancellationCheck == null
                ? NativePhysicsSimulationEngine::checkThreadNotInterrupted
                : cancellationCheck;
        final Object settingsSet = context.settingsSet();
        if (settingsSet == null) {
            throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
        }
        final List<?> sources = asList(invoke(settingsSet, GET_SOURCES));
        final List<?> modelParameters =
                context.parameterSet() == null ? List.of() : asList(invoke(context.parameterSet(), GET_PARAMETERS));
        final Map<String, Object> groupsById = groupsById(sources);
        final Map<String, Object> parametersByGuid = parametersByGuid(modelParameters);
        final List<String> groupIds = resolveGroupIds(sources, request.groupIds());
        final Object gravity = invoke(settingsSet, GET_GRAVITY);
        final Object wind = invoke(settingsSet, GET_WIND);
        final Object evaluator = newInstance(type(context.loader(), EVALUATOR_CLASS), new Class<?>[0]);
        final Object noop = noopFunction(context.loader());
        final PoseSnapshot pose = PoseSnapshot.capture(context.loader(), modelParameters, sources);
        final Map<Object, float[]> previousPeaks = new LinkedHashMap<>();
        final List<String> scenarios = resolveTransientScenarios(request);
        final boolean releaseMode =
                PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE.equals(request.mode());
        final List<PhysicsSimulatorService.TransientChannelMetric> channelMetrics = new ArrayList<>();
        final List<PhysicsSimulatorService.ReleaseResponseMetric> releaseMetrics = new ArrayList<>();
        final List<String> violations = new ArrayList<>();
        int totalSteps = 0;
        try {
            for (final String groupId : groupIds) {
                final Object nativeGroup = groupsById.get(groupId);
                if (nativeGroup != null) {
                    capturePeaks(nativeGroup, previousPeaks);
                }
            }
            for (final String groupId : groupIds) {
                checkCancel.run();
                final Object nativeGroup = groupsById.get(groupId);
                if (nativeGroup == null) {
                    continue;
                }
                final List<PositionSnapshot> initialGroupVertices = captureGroupVertices(nativeGroup);
                final GroupSweep sweep = new GroupSweep(
                        context,
                        nativeGroup,
                        evaluator,
                        gravity,
                        wind,
                        TRANSIENT_DELTA_SECONDS,
                        noop,
                        parametersByGuid);
                if (releaseMode) {
                    totalSteps = runReleaseScenariosForGroup(
                            context,
                            request,
                            groupId,
                            nativeGroup,
                            modelParameters,
                            parametersByGuid,
                            initialGroupVertices,
                            sweep,
                            scenarios,
                            totalSteps,
                            checkCancel,
                            releaseMetrics);
                } else {
                    totalSteps = runTransientScenariosForGroup(
                            context,
                            request,
                            groupId,
                            nativeGroup,
                            modelParameters,
                            parametersByGuid,
                            initialGroupVertices,
                            sweep,
                            scenarios,
                            totalSteps,
                            checkCancel,
                            channelMetrics,
                            violations);
                }
            }
            return new PhysicsSimulatorService.TransientSimulationResult(
                    true, TRANSIENT_FPS, totalSteps, violations.isEmpty(), violations, channelMetrics, releaseMetrics);
        } finally {
            if (!request.applyToLiveOutputs()) {
                previousPeaks.forEach(NativePhysicsSimulationEngine::restorePeak);
            }
            pose.restore(context);
        }
    }

    private static List<String> resolveTransientScenarios(
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        if (!request.scenarios().isEmpty()) {
            return request.scenarios();
        }
        return PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE.equals(request.mode())
                ? DEFAULT_RELEASE_SCENARIOS
                : DEFAULT_TRANSIENT_SCENARIOS;
    }

    private static int runTransientScenariosForGroup(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.TransientSimulationRequest request,
            final String groupId,
            final Object nativeGroup,
            final List<?> modelParameters,
            final Map<String, Object> parametersByGuid,
            final List<PositionSnapshot> initialGroupVertices,
            final GroupSweep sweep,
            final List<String> scenarios,
            final int initialTotalSteps,
            final Runnable checkCancel,
            final List<PhysicsSimulatorService.TransientChannelMetric> channelMetrics,
            final List<String> violations) {
        int totalSteps = initialTotalSteps;
        final List<OutputChannelMeta> outputs = resolveOutputChannels(nativeGroup, parametersByGuid);
        if (outputs.isEmpty()) {
            return totalSteps;
        }
        final int warmup = request.warmupFrames();
        final int excitation = request.excitationFrames();
        final int decay = request.decayFrames();
        final int activeFrames = excitation + decay;
        for (final String scenario : scenarios) {
            checkCancel.run();
            final int scenarioFrames = warmup + activeFrames;
            if (totalSteps + scenarioFrames > request.maxTotalFrames()) {
                throw new IllegalArgumentException("Transient physics audit frame budget exceeded ("
                        + (totalSteps + scenarioFrames)
                        + " > "
                        + request.maxTotalFrames()
                        + ").");
            }
            resetGroupAndParametersToNeutral(context.loader(), modelParameters, nativeGroup, initialGroupVertices);
            final List<Object> drivenParams = resolveScenarioInputParameters(nativeGroup, parametersByGuid, scenario);
            final float[] restValues = new float[outputs.size()];
            for (int i = 0; i < outputs.size(); i++) {
                restValues[i] = outputs.get(i).defaultValue();
            }
            for (int w = 0; w < warmup; w++) {
                if (w % CANCELLATION_BATCH_FRAMES == 0) {
                    checkCancel.run();
                }
                sweep.step(nativeGroup);
                totalSteps++;
                if (w == warmup - 1) {
                    final Map<String, Float> observed = sweep.readScratchOutputs();
                    for (int i = 0; i < outputs.size(); i++) {
                        restValues[i] = resolveObservedOutput(outputs.get(i), observed, restValues[i]);
                    }
                }
            }
            final float[][] traces = new float[outputs.size()][activeFrames];
            for (int frame = 0; frame < activeFrames; frame++) {
                if (frame % CANCELLATION_BATCH_FRAMES == 0) {
                    checkCancel.run();
                }
                final float u = frame < excitation ? transientWaveformSample(scenario, frame, excitation) : 0.0F;
                for (final Object param : drivenParams) {
                    applyNormalizedInput(param, u, request.excitationAmplitude());
                }
                sweep.step(nativeGroup);
                totalSteps++;
                final Map<String, Float> observed = sweep.readScratchOutputs();
                for (int i = 0; i < outputs.size(); i++) {
                    traces[i][frame] = resolveObservedOutput(outputs.get(i), observed, restValues[i]);
                }
            }
            for (int i = 0; i < outputs.size(); i++) {
                final OutputChannelMeta meta = outputs.get(i);
                final PhysicsSimulatorService.TransientChannelMetric metric = computeTransientChannelMetric(
                        scenario, groupId, meta, restValues[i], traces[i], excitation, decay, request);
                channelMetrics.add(metric);
                if (!metric.saturationPassed()) {
                    violations.add("SATURATION_EXCEEDED:"
                            + scenario
                            + ":"
                            + groupId
                            + ":"
                            + meta.parameterId()
                            + " saturationTimeRatio="
                            + metric.saturationTimeRatio()
                            + " >= "
                            + request.maxSaturationTimeRatio());
                }
                if (!metric.residualPassed()) {
                    violations.add("RESIDUAL_EXCEEDED:"
                            + scenario
                            + ":"
                            + groupId
                            + ":"
                            + meta.parameterId()
                            + " residualAfter2sStop="
                            + metric.residualAfter2sStop()
                            + "% >= "
                            + request.maxResidualAfter2sPercent()
                            + "%");
                }
            }
        }
        return totalSteps;
    }

    private static int runReleaseScenariosForGroup(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.TransientSimulationRequest request,
            final String groupId,
            final Object nativeGroup,
            final List<?> modelParameters,
            final Map<String, Object> parametersByGuid,
            final List<PositionSnapshot> initialGroupVertices,
            final GroupSweep sweep,
            final List<String> scenarios,
            final int initialTotalSteps,
            final Runnable checkCancel,
            final List<PhysicsSimulatorService.ReleaseResponseMetric> releaseMetrics) {
        int totalSteps = initialTotalSteps;
        final List<Object> allInputs = resolveScenarioInputParameters(nativeGroup, parametersByGuid, "release");
        if (allInputs.isEmpty()) {
            return totalSteps;
        }
        final Object primaryInput = allInputs.get(0);
        final String inputParamId = parameterIdOf(null, primaryInput);
        final int warmup = request.warmupFrames();
        final int holdFrames = Math.min(30, request.excitationFrames());
        final int decay = request.decayFrames();
        for (final String scenario : scenarios) {
            checkCancel.run();
            final int rampFrames = parseReleaseRampFrames(scenario);
            final int activeFrames = rampFrames + holdFrames + decay;
            final int neededFrames = 2 * (warmup + activeFrames);
            if (totalSteps + neededFrames > request.maxTotalFrames()) {
                throw new IllegalArgumentException("Release-response physics audit frame budget exceeded ("
                        + (totalSteps + neededFrames)
                        + " > "
                        + request.maxTotalFrames()
                        + ").");
            }
            final DirectionalRun positive = runDirectionalRelease(
                    context.loader(),
                    modelParameters,
                    nativeGroup,
                    initialGroupVertices,
                    sweep,
                    primaryInput,
                    1.0F,
                    request.excitationAmplitude(),
                    warmup,
                    rampFrames,
                    holdFrames,
                    decay,
                    checkCancel);
            totalSteps += positive.steps();
            final DirectionalRun negative = runDirectionalRelease(
                    context.loader(),
                    modelParameters,
                    nativeGroup,
                    initialGroupVertices,
                    sweep,
                    primaryInput,
                    -1.0F,
                    request.excitationAmplitude(),
                    warmup,
                    rampFrames,
                    holdFrames,
                    decay,
                    checkCancel);
            totalSteps += negative.steps();
            releaseMetrics.add(computeReleaseResponseMetric(
                    scenario,
                    rampFrames,
                    groupId,
                    inputParamId,
                    positive,
                    negative,
                    rampFrames + holdFrames,
                    decay,
                    request));
        }
        return totalSteps;
    }

    private static DirectionalRun runDirectionalRelease(
            final ClassLoader loader,
            final List<?> modelParameters,
            final Object nativeGroup,
            final List<PositionSnapshot> initialGroupVertices,
            final GroupSweep sweep,
            final Object primaryInput,
            final float directionSign,
            final float amplitude,
            final int warmup,
            final int rampFrames,
            final int holdFrames,
            final int decay,
            final Runnable checkCancel) {
        resetGroupAndParametersToNeutral(loader, modelParameters, nativeGroup, initialGroupVertices);
        int steps = 0;
        for (int w = 0; w < warmup; w++) {
            if (w % CANCELLATION_BATCH_FRAMES == 0) {
                checkCancel.run();
            }
            sweep.step(nativeGroup);
            steps++;
        }
        final float[] restRoot = readVertexXY(nativeGroup, false);
        final float[] restTip = readVertexXY(nativeGroup, true);
        final int activeFrames = rampFrames + holdFrames + decay;
        final float[] rootX = new float[activeFrames];
        final float[] rootY = new float[activeFrames];
        final float[] tipX = new float[activeFrames];
        final float[] tipY = new float[activeFrames];
        for (int frame = 0; frame < activeFrames; frame++) {
            if (frame % CANCELLATION_BATCH_FRAMES == 0) {
                checkCancel.run();
            }
            final float u;
            if (frame < rampFrames) {
                if (rampFrames == 1) {
                    u = directionSign;
                } else {
                    final double phase = (double) (frame + 1) / (double) rampFrames;
                    u = (float) (directionSign * 0.5 * (1.0 - Math.cos(Math.PI * phase)));
                }
            } else if (frame < rampFrames + holdFrames) {
                u = directionSign;
            } else {
                u = 0.0F;
            }
            applyNormalizedInput(primaryInput, u, amplitude);
            sweep.step(nativeGroup);
            steps++;
            final float[] root = readVertexXY(nativeGroup, false);
            final float[] tip = readVertexXY(nativeGroup, true);
            rootX[frame] = root[0];
            rootY[frame] = root[1];
            tipX[frame] = tip[0];
            tipY[frame] = tip[1];
        }
        return new DirectionalRun(steps, restRoot, restTip, rootX, rootY, tipX, tipY);
    }

    private static PhysicsSimulatorService.TransientChannelMetric computeTransientChannelMetric(
            final String scenario,
            final String groupId,
            final OutputChannelMeta meta,
            final float restValue,
            final float[] trace,
            final int excitationFrames,
            final int decayFrames,
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        float peakNeg = Float.POSITIVE_INFINITY;
        float peakPos = Float.NEGATIVE_INFINITY;
        int saturatedFrames = 0;
        final float range = meta.maxValue() - meta.minValue();
        final float maxAbs = meta.parameterMaxAbs();
        for (final float v : trace) {
            if (v < peakNeg) {
                peakNeg = v;
            }
            if (v > peakPos) {
                peakPos = v;
            }
            final boolean saturated;
            if (range > RATIO_EPSILON) {
                final float margin = SATURATION_BOUND_MARGIN * range;
                saturated = v <= meta.minValue() + margin || v >= meta.maxValue() - margin;
            } else if (maxAbs > RATIO_EPSILON) {
                saturated = Math.abs(v) >= SATURATION_RATIO_LIMIT * maxAbs;
            } else {
                saturated = false;
            }
            if (saturated) {
                saturatedFrames++;
            }
        }
        if (trace.length == 0) {
            peakNeg = restValue;
            peakPos = restValue;
        }
        final float peakAbs = Math.max(Math.abs(peakNeg), Math.abs(peakPos));
        final float denominator = maxAbs > RATIO_EPSILON ? maxAbs : Math.max(1.0F, peakAbs);
        final float peakRatio = peakAbs / denominator;
        final float saturationTimeRatio = trace.length == 0 ? 0.0F : (float) saturatedFrames / (float) trace.length;
        final int residualStart = excitationFrames + Math.min(Math.max(0, decayFrames - 1), TWO_SECONDS_FRAMES);
        float maxResidual = 0.0F;
        for (int i = residualStart; i < trace.length; i++) {
            final float diff = Math.abs(trace[i] - restValue);
            if (diff > maxResidual) {
                maxResidual = diff;
            }
        }
        final float residualAfter2sStop = (maxResidual / denominator) * PERCENT_SCALE;
        final float settleBand = Math.max(SETTLE_RATIO_BAND * denominator, FIT_EPSILON);
        int lastUnsettled = -1;
        for (int d = 0; d < decayFrames && excitationFrames + d < trace.length; d++) {
            if (Math.abs(trace[excitationFrames + d] - restValue) > settleBand) {
                lastUnsettled = d;
            }
        }
        final float settleSeconds = lastUnsettled < 0 ? 0.0F : (float) (lastUnsettled + 1) / (float) TRANSIENT_FPS;
        final int lastSecStart = Math.max(excitationFrames, trace.length - ONE_SECOND_FRAMES);
        float lastMin = Float.POSITIVE_INFINITY;
        float lastMax = Float.NEGATIVE_INFINITY;
        for (int i = lastSecStart; i < trace.length; i++) {
            if (trace[i] < lastMin) {
                lastMin = trace[i];
            }
            if (trace[i] > lastMax) {
                lastMax = trace[i];
            }
        }
        final float lastSecondSpan = lastMin <= lastMax ? lastMax - lastMin : 0.0F;
        final boolean saturationPassed = saturationTimeRatio < request.maxSaturationTimeRatio();
        final boolean residualPassed = residualAfter2sStop < request.maxResidualAfter2sPercent();
        final List<Float> sampled =
                request.includeTrace() ? downsample(trace, request.traceSampleInterval()) : List.of();
        return new PhysicsSimulatorService.TransientChannelMetric(
                scenario,
                groupId,
                meta.parameterId(),
                meta.vertexIndex(),
                meta.type(),
                meta.weight(),
                meta.scale(),
                peakNeg,
                peakPos,
                peakRatio,
                saturationTimeRatio,
                residualAfter2sStop,
                settleSeconds,
                lastSecondSpan,
                saturationPassed,
                residualPassed,
                sampled);
    }

    private static PhysicsSimulatorService.ReleaseResponseMetric computeReleaseResponseMetric(
            final String scenario,
            final int rampFrames,
            final String groupId,
            final String inputParameterId,
            final DirectionalRun pos,
            final DirectionalRun neg,
            final int releaseStartFrame,
            final int decayFrames,
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        final float maxRootStep = Math.max(maxStep(pos.rootX(), pos.rootY()), maxStep(neg.rootX(), neg.rootY()));
        final float maxTipStep = Math.max(maxStep(pos.tipX(), pos.tipY()), maxStep(neg.tipX(), neg.tipY()));
        final int len = Math.min(pos.tipX().length, neg.tipX().length);
        float mirroredTipSpan = 0.0F;
        float halfMirrorError = 0.0F;
        final float[] posDisp = new float[len];
        final float[] negDisp = new float[len];
        float maxTipDisp = 0.0F;
        for (int i = 0; i < len; i++) {
            final float pdx = pos.tipX()[i] - pos.restTip()[0];
            final float pdy = pos.tipY()[i] - pos.restTip()[1];
            final float ndx = neg.tipX()[i] - neg.restTip()[0];
            final float ndy = neg.tipY()[i] - neg.restTip()[1];
            final float span = (float) Math.hypot(pdx - ndx, pdy - ndy);
            if (span > mirroredTipSpan) {
                mirroredTipSpan = span;
            }
            final float mirrorErr = 0.5F * (float) Math.hypot(pdx + ndx, pdy - ndy);
            if (mirrorErr > halfMirrorError) {
                halfMirrorError = mirrorErr;
            }
            posDisp[i] = (float) Math.hypot(pdx, pdy);
            negDisp[i] = (float) Math.hypot(ndx, ndy);
            maxTipDisp = Math.max(maxTipDisp, Math.max(posDisp[i], negDisp[i]));
        }
        final float lastSecondSpan = Math.max(
                tailSpan(posDisp, releaseStartFrame, ONE_SECOND_FRAMES),
                tailSpan(negDisp, releaseStartFrame, ONE_SECOND_FRAMES));
        final float settleBand = Math.max(SETTLE_RATIO_BAND * maxTipDisp, 1.0E-3F);
        final float settleSeconds = Math.max(
                settleSecondsAfter(posDisp, releaseStartFrame, decayFrames, settleBand),
                settleSecondsAfter(negDisp, releaseStartFrame, decayFrames, settleBand));
        final List<Float> sampledPos =
                request.includeTrace() ? downsample(posDisp, request.traceSampleInterval()) : List.of();
        final List<Float> sampledNeg =
                request.includeTrace() ? downsample(negDisp, request.traceSampleInterval()) : List.of();
        return new PhysicsSimulatorService.ReleaseResponseMetric(
                scenario,
                rampFrames,
                groupId,
                inputParameterId,
                maxRootStep,
                maxTipStep,
                mirroredTipSpan,
                halfMirrorError,
                lastSecondSpan,
                settleSeconds,
                sampledPos,
                sampledNeg);
    }

    private static float maxStep(final float[] xs, final float[] ys) {
        float max = 0.0F;
        for (int i = 1; i < xs.length; i++) {
            final float step = (float) Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
            if (step > max) {
                max = step;
            }
        }
        return max;
    }

    private static float tailSpan(final float[] values, final int releaseStart, final int windowFrames) {
        if (values.length == 0) {
            return 0.0F;
        }
        final int start = Math.max(releaseStart, values.length - windowFrames);
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (int i = start; i < values.length; i++) {
            if (values[i] < min) {
                min = values[i];
            }
            if (values[i] > max) {
                max = values[i];
            }
        }
        return min <= max ? max - min : 0.0F;
    }

    private static float settleSecondsAfter(
            final float[] disp, final int releaseStart, final int decayFrames, final float settleBand) {
        int lastUnsettled = -1;
        for (int d = 0; d < decayFrames && releaseStart + d < disp.length; d++) {
            if (disp[releaseStart + d] > settleBand) {
                lastUnsettled = d;
            }
        }
        return lastUnsettled < 0 ? 0.0F : (float) (lastUnsettled + 1) / (float) TRANSIENT_FPS;
    }

    private static List<Float> downsample(final float[] trace, final int stride) {
        final List<Float> result = new ArrayList<>((trace.length + stride - 1) / stride);
        for (int i = 0; i < trace.length; i += stride) {
            result.add(Float.valueOf(trace[i]));
        }
        return List.copyOf(result);
    }

    private static int parseReleaseRampFrames(final String scenario) {
        final String normalized = scenario.toLowerCase(Locale.ROOT);
        if (normalized.contains("30f") || "30".equals(normalized)) {
            return 30;
        }
        if (normalized.contains("15f") || "15".equals(normalized)) {
            return 15;
        }
        if (normalized.contains("1f") || "1".equals(normalized)) {
            return 1;
        }
        throw new IllegalArgumentException("Unsupported release scenario: " + scenario);
    }

    private static float transientWaveformSample(final String scenario, final int frame, final int excitationFrames) {
        final String normalized = scenario.toLowerCase(Locale.ROOT);
        final double t = (double) frame / (double) TRANSIENT_FPS;
        if (normalized.startsWith("sweep_")) {
            final String freqText = normalized.substring("sweep_".length()).replace("hz", "");
            final double freq = Double.parseDouble(freqText);
            return (float) Math.sin(2.0 * Math.PI * freq * t);
        }
        return switch (normalized) {
            case "gaze" -> {
                final int phase = (frame / 48) % 4;
                yield switch (phase) {
                    case 0 -> 0.85F;
                    case 1 -> -0.85F;
                    case 2 -> 0.50F;
                    default -> 0.0F;
                };
            }
            case "blink" -> {
                final int cycle = frame % 60;
                if (cycle < 9) {
                    yield (float) -Math.sin(Math.PI * (double) cycle / 8.0);
                }
                yield 0.0F;
            }
            case "nod" -> {
                final double envelope = frame < excitationFrames - 12 ? 1.0 : 0.0;
                yield (float) (envelope * Math.sin(2.0 * Math.PI * 1.2 * t));
            }
            default -> (float) Math.sin(2.0 * Math.PI * 1.0 * t);
        };
    }

    private static void resetGroupAndParametersToNeutral(
            final ClassLoader loader,
            final List<?> modelParameters,
            final Object nativeGroup,
            final List<PositionSnapshot> initialGroupVertices) {
        for (final Object parameter : modelParameters) {
            if (parameter == null) {
                continue;
            }
            final Object parameterSource = invoke(parameter, GET_SOURCE);
            final float defaultValue = readFloat(invoke(parameterSource, GET_DEFAULT_VALUE), RESET_PEAK);
            invokeFloat(parameter, SET_VALUE, defaultValue);
        }
        for (final PositionSnapshot vertex : initialGroupVertices) {
            vertex.restore(loader);
        }
        prepareGroup(nativeGroup);
    }

    private static List<PositionSnapshot> captureGroupVertices(final Object nativeGroup) {
        final List<PositionSnapshot> vertices = new ArrayList<>();
        for (final Object vertex : asList(invoke(nativeGroup, GET_VERTICES))) {
            if (vertex != null) {
                vertices.add(PositionSnapshot.capture(vertex));
            }
        }
        return List.copyOf(vertices);
    }

    private static float[] readVertexXY(final Object nativeGroup, final boolean tip) {
        final List<?> vertices = asList(invoke(nativeGroup, GET_VERTICES));
        if (vertices.isEmpty()) {
            return new float[] {0.0F, 0.0F};
        }
        final int index = tip ? vertices.size() - 1 : Math.min(1, vertices.size() - 1);
        final Object vertex = vertices.get(index);
        if (vertex == null) {
            return new float[] {0.0F, 0.0F};
        }
        final Object pos = invoke(vertex, GET_POSITION);
        if (pos == null) {
            return new float[] {0.0F, 0.0F};
        }
        return new float[] {readFloat(invoke(pos, GET_X), RESET_PEAK), readFloat(invoke(pos, GET_Y), RESET_PEAK)};
    }

    private static List<Object> resolveScenarioInputParameters(
            final Object nativeGroup, final Map<String, Object> parametersByGuid, final String scenario) {
        final List<Object> all = new ArrayList<>();
        final List<Object> matched = new ArrayList<>();
        final String normalized = scenario.toLowerCase(Locale.ROOT);
        for (final Object input : asList(invoke(nativeGroup, GET_INPUTS))) {
            if (input == null) {
                continue;
            }
            final Object rawGuid = invoke(input, GET_SOURCE);
            if (rawGuid == null) {
                continue;
            }
            final String guid = NativePhysicsSimulatorBridge.guidValue(rawGuid);
            final Object param = guid.isEmpty() ? null : parametersByGuid.get(guid);
            if (param == null) {
                continue;
            }
            all.add(param);
            final String id = parameterIdOf(rawGuid, param).toLowerCase(Locale.ROOT);
            if ("gaze".equals(normalized) && (id.contains("eyeball") || id.contains("anglex"))) {
                matched.add(param);
            } else if ("blink".equals(normalized) && (id.contains("eye") && id.contains("open"))) {
                matched.add(param);
            } else if ("nod".equals(normalized) && id.contains("angley")) {
                matched.add(param);
            }
        }
        return matched.isEmpty() ? all : matched;
    }

    private static List<OutputChannelMeta> resolveOutputChannels(
            final Object nativeGroup, final Map<String, Object> parametersByGuid) {
        final List<OutputChannelMeta> channels = new ArrayList<>();
        for (final Object output : asList(invoke(nativeGroup, GET_OUTPUTS))) {
            if (output == null) {
                continue;
            }
            final Object destination = invoke(output, GET_DESTINATION);
            final Object parameter = parametersByGuid.get(NativePhysicsSimulatorBridge.guidValue(destination));
            final String paramId = parameterIdOf(destination, parameter);
            float min = -1.0F;
            float max = 1.0F;
            float def = 0.0F;
            float maxAbs = 1.0F;
            if (parameter != null) {
                final Object paramSource = invoke(parameter, GET_SOURCE);
                min = readFloat(invoke(paramSource, GET_MIN_VALUE), -1.0F);
                max = readFloat(invoke(paramSource, GET_MAX_VALUE), 1.0F);
                def = readFloat(invoke(paramSource, GET_DEFAULT_VALUE), 0.0F);
                maxAbs = parameterMaxAbs(parameter);
            }
            channels.add(new OutputChannelMeta(
                    output,
                    parameter,
                    paramId,
                    readInt(invoke(output, GET_VERTEX_INDEX), 0),
                    typeNameOf(invoke(output, GET_OUTPUT_TYPE)),
                    readFloat(invoke(output, GET_OUTPUT_WEIGHT), 0.0F),
                    effectiveScaleOf(output),
                    min,
                    max,
                    def,
                    maxAbs));
        }
        return channels;
    }

    private static float resolveObservedOutput(
            final OutputChannelMeta meta, final Map<String, Float> observedByParamId, final float fallback) {
        final Float fromScratch = observedByParamId.get(meta.parameterId());
        if (fromScratch != null && Float.isFinite(fromScratch.floatValue())) {
            return fromScratch.floatValue();
        }
        if (meta.parameter() != null) {
            return readFloat(invoke(meta.parameter(), GET_VALUE), fallback);
        }
        return fallback;
    }

    private static void applyNormalizedInput(
            final Object parameter, final float normalizedUnit, final float amplitude) {
        if (parameter == null) {
            return;
        }
        final Object parameterSource = invoke(parameter, GET_SOURCE);
        final float min = readFloat(invoke(parameterSource, GET_MIN_VALUE), RESET_PEAK);
        final float max = readFloat(invoke(parameterSource, GET_MAX_VALUE), RESET_PEAK);
        final float def = readFloat(invoke(parameterSource, GET_DEFAULT_VALUE), min);
        final float raw = normalizedUnit >= 0.0F
                ? def + normalizedUnit * (max - def) * amplitude
                : def + normalizedUnit * (def - min) * amplitude;
        final float clamped = Math.max(min, Math.min(max, raw));
        invokeFloat(parameter, SET_VALUE, clamped);
    }

    private record OutputChannelMeta(
            Object output,
            Object parameter,
            String parameterId,
            int vertexIndex,
            String type,
            float weight,
            float scale,
            float minValue,
            float maxValue,
            float defaultValue,
            float parameterMaxAbs) {}

    private record DirectionalRun(
            int steps, float[] restRoot, float[] restTip, float[] rootX, float[] rootY, float[] tipX, float[] tipY) {}

    private static void capturePeaks(final Object nativeGroup, final Map<Object, float[]> target) {
        for (final Object output : asList(invoke(nativeGroup, GET_OUTPUTS))) {
            if (output == null) {
                continue;
            }
            target.putIfAbsent(output, new float[] {
                readFloat(invoke(output, GET_PEAK_NEGATIVE), RESET_PEAK),
                readFloat(invoke(output, GET_PEAK_POSITIVE), RESET_PEAK)
            });
        }
    }

    private static void prepareGroup(final Object nativeGroup) {
        invoke(nativeGroup, UPDATE_PHYSICS_SETTINGS);
        for (final Object output : asList(invoke(nativeGroup, GET_OUTPUTS))) {
            if (output == null) {
                continue;
            }
            invokeFloat(output, SET_PEAK_NEGATIVE, RESET_PEAK);
            invokeFloat(output, SET_PEAK_POSITIVE, RESET_PEAK);
        }
    }

    private static int sweepGroup(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.SimulationRequest request,
            final Object nativeGroup,
            final Object evaluator,
            final Object gravity,
            final Object wind,
            final float deltaSeconds,
            final Object noop,
            final Map<String, Object> parametersByGuid) {
        final GroupSweep sweep =
                new GroupSweep(context, nativeGroup, evaluator, gravity, wind, deltaSeconds, noop, parametersByGuid);
        int steps = 0;
        for (final Object input : asList(invoke(nativeGroup, GET_INPUTS))) {
            if (input == null) {
                continue;
            }
            steps += sweep.excite(nativeGroup, request, List.of(input));
        }
        steps += sweep.excite(nativeGroup, request, null);
        return steps;
    }

    private static void collectMetrics(
            final String groupId,
            final Object nativeGroup,
            final Map<String, Object> parameters,
            final List<PhysicsSimulatorService.SimulatedOutputMetric> metrics) {
        for (final Object output : asList(invoke(nativeGroup, GET_OUTPUTS))) {
            if (output == null) {
                continue;
            }
            final float peakNegative = readFloat(invoke(output, GET_PEAK_NEGATIVE), RESET_PEAK);
            final float peakPositive = readFloat(invoke(output, GET_PEAK_POSITIVE), RESET_PEAK);
            final float peak = Math.max(Math.abs(peakNegative), Math.abs(peakPositive));
            final Object destination = invoke(output, GET_DESTINATION);
            final Object parameter = parameters.get(NativePhysicsSimulatorBridge.guidValue(destination));
            final float parameterMaxAbs = parameter == null ? RESET_PEAK : parameterMaxAbs(parameter);
            metrics.add(new PhysicsSimulatorService.SimulatedOutputMetric(
                    groupId,
                    parameterIdOf(destination, parameter),
                    readInt(invoke(output, GET_VERTEX_INDEX), 0),
                    typeNameOf(invoke(output, GET_OUTPUT_TYPE)),
                    readFloat(invoke(output, GET_OUTPUT_WEIGHT), 0.0F),
                    effectiveScaleOf(output),
                    peakNegative,
                    peakPositive,
                    percent(peak, parameterMaxAbs)));
        }
    }

    private static void restorePeak(final Object output, final float[] peaks) {
        invokeFloat(output, SET_PEAK_NEGATIVE, peaks[0]);
        invokeFloat(output, SET_PEAK_POSITIVE, peaks[1]);
    }

    private static Object noopFunction(final ClassLoader loader) {
        final Class<?> function1 = type(loader, FUNCTION1_CLASS);
        final Object unit = NativePhysicsSimulatorBridge.getStaticField(type(loader, UNIT_CLASS), UNIT_INSTANCE_FIELD);
        return Proxy.newProxyInstance(loader, new Class<?>[] {function1}, (proxy, method, args) -> {
            if ("equals".equals(method.getName())) {
                return Boolean.valueOf(proxy == args[0]);
            }
            if ("hashCode".equals(method.getName())) {
                return Integer.valueOf(System.identityHashCode(proxy));
            }
            if ("toString".equals(method.getName())) {
                return "turboism-physics-noop";
            }
            return unit;
        });
    }

    private static List<String> verifiedWarnings(final Object verified) {
        final List<String> warnings = new ArrayList<>();
        if (verified == null) {
            return warnings;
        }
        for (final Object warning : asList(invoke(verified, VERIFIED_WARNINGS))) {
            if (warning == null) {
                continue;
            }
            final Object group = invoke(warning, WARNING_GROUP);
            final Object message = invoke(warning, WARNING_MESSAGE);
            final String groupText = group instanceof String text ? text : "";
            final String messageText = message instanceof String text ? text : "";
            if (groupText.isBlank()) {
                warnings.add(messageText);
            } else {
                warnings.add(groupText + WARNING_SEPARATOR + messageText);
            }
        }
        return warnings;
    }

    private static List<String> strings(final Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        final List<String> result = new ArrayList<>(list.size());
        for (final Object item : list) {
            result.add(item == null ? "" : item.toString());
        }
        return result;
    }

    private static Map<String, List<String>> warningMap(final Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        final Map<String, List<String>> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            final String key = String.valueOf(entry.getKey());
            result.put(key, strings(entry.getValue()));
        }
        return result;
    }

    private static String parameterIdOf(final Object rawGuid, final Object parameter) {
        if (parameter != null) {
            final Object rawId = invoke(parameter, GET_ID);
            final Object idValue = rawId == null ? null : invoke(rawId, ID_STRING);
            if (idValue instanceof String text && !text.isBlank()) {
                return text;
            }
        }
        final String value = NativePhysicsSimulatorBridge.guidValue(rawGuid);
        return value.isEmpty() ? "<unbound>" : value;
    }

    private static void deleteQuietly(final Path tempFile) {
        if (tempFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException ignored) {
            // Temp import cleanup is best-effort; the imported document is already live.
        }
    }

    /** Result of one pure output-scale decision. */
    record ScaleAdjustment(float scale, boolean adjusted) {
        static final ScaleAdjustment UNCHANGED = new ScaleAdjustment(Float.NaN, false);
    }

    /** Per-group excitation sweeps that keep the evaluator configuration constant. */
    private static final class GroupSweep {
        private final NativePhysicsSimulatorBridge.HostContext context;
        private final Object evaluator;
        private final Object gravity;
        private final Object wind;
        private final Float deltaSeconds;
        private final Object noop;
        private final Map<String, Object> parametersByGuid;
        private final HashMap<Object, Object> scratchOutputs = new HashMap<>();
        private final Method evaluatorStep;

        GroupSweep(
                final NativePhysicsSimulatorBridge.HostContext context,
                final Object nativeGroup,
                final Object evaluator,
                final Object gravity,
                final Object wind,
                final float deltaSeconds,
                final Object noop,
                final Map<String, Object> parametersByGuid) {
            this.context = context;
            this.evaluator = evaluator;
            this.gravity = gravity;
            this.wind = wind;
            this.deltaSeconds = Float.valueOf(deltaSeconds);
            this.noop = noop;
            this.parametersByGuid = parametersByGuid;
            this.evaluatorStep = resolveEvaluatorStep(nativeGroup);
        }

        int excite(
                final Object nativeGroup,
                final PhysicsSimulatorService.SimulationRequest request,
                final List<Object> singleInput) {
            final List<Object> inputs =
                    singleInput == null ? new ArrayList<>(asList(invoke(nativeGroup, GET_INPUTS))) : singleInput;
            if (inputs.isEmpty()) {
                return 0;
            }
            final int steps = Math.max(MINIMUM_SWEEP_STEPS, request.stepsPerSweep());
            final List<Object> parameters = new ArrayList<>(inputs.size());
            final List<float[]> tracks = new ArrayList<>(inputs.size());
            for (final Object input : inputs) {
                final Object parameter = resolveInputParameter(input);
                parameters.add(parameter);
                tracks.add(track(parameter, request.excitationAmplitude(), steps));
            }
            for (int tick = 0; tick < steps; tick++) {
                for (int index = 0; index < inputs.size(); index++) {
                    applyLevel(parameters.get(index), tracks.get(index)[tick]);
                }
                step(nativeGroup);
            }
            return steps;
        }

        private Object resolveInputParameter(final Object input) {
            if (input == null) {
                return null;
            }
            final Object rawGuid = invoke(input, GET_SOURCE);
            if (rawGuid == null) {
                return null;
            }
            final String guid = NativePhysicsSimulatorBridge.guidValue(rawGuid);
            return guid.isEmpty() ? null : parametersByGuid.get(guid);
        }

        private Method resolveEvaluatorStep(final Object nativeGroup) {
            final Class<?> owner = evaluator.getClass();
            final Object[] prototypeArgs = {
                nativeGroup,
                context.parameterSet(),
                gravity,
                wind,
                deltaSeconds,
                noop,
                Boolean.FALSE,
                scratchOutputs,
                null,
                null
            };
            for (final Method candidate : MethodHandleCache.overloads(owner, EVALUATOR_STEP, EVALUATOR_STEP_ARITY)) {
                if (NativePhysicsSimulatorBridge.isAssignable(candidate.getParameterTypes(), prototypeArgs)) {
                    return HostHandleBinder.open(candidate);
                }
            }
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + owner.getSimpleName() + "." + EVALUATOR_STEP);
        }

        private void step(final Object nativeGroup) {
            scratchOutputs.clear();
            try {
                HostHandleBinder.invokeMethod(
                        evaluatorStep,
                        evaluator,
                        nativeGroup,
                        context.parameterSet(),
                        gravity,
                        wind,
                        deltaSeconds,
                        noop,
                        Boolean.FALSE,
                        scratchOutputs,
                        null,
                        null);
            } catch (IllegalAccessException failure) {
                throw new UnsupportedOperationException(
                        "Cubism physics method unavailable: "
                                + evaluator.getClass().getSimpleName()
                                + "."
                                + EVALUATOR_STEP,
                        failure);
            } catch (InvocationTargetException failure) {
                throw NativePhysicsSimulatorBridge.unwrap(EVALUATOR_STEP, failure);
            }
        }

        Map<String, Float> readScratchOutputs() {
            if (scratchOutputs.isEmpty()) {
                return Map.of();
            }
            final Map<String, Float> result = new HashMap<>(scratchOutputs.size() * 2);
            for (final Map.Entry<Object, Object> entry : scratchOutputs.entrySet()) {
                if (!(entry.getValue() instanceof Number num)) {
                    continue;
                }
                final Object key = entry.getKey();
                if (key == null) {
                    continue;
                }
                final String id;
                if (key instanceof String text) {
                    id = text;
                } else {
                    final Object rawId = invoke(key, ID_STRING);
                    id = rawId instanceof String text && !text.isBlank() ? text : key.toString();
                }
                result.put(id, Float.valueOf(num.floatValue()));
            }
            return result;
        }
    }

    /**
     * Builds one deterministic excitation track for a single input parameter.
     *
     * <p>The track ramps from the default value to the amplitude-scaled highs and lows, then sweeps
     * the full parameter range, injects an impulse at each extreme, and settles back on the default
     * value so the pendulum returns to rest before the next sweep.</p>
     */
    static float[] track(final Object parameter, final float amplitude, final int steps) {
        if (parameter == null) {
            return new float[steps];
        }
        final Object parameterSource = invoke(parameter, GET_SOURCE);
        final float min = readFloat(invoke(parameterSource, GET_MIN_VALUE), RESET_PEAK);
        final float max = readFloat(invoke(parameterSource, GET_MAX_VALUE), RESET_PEAK);
        final float defaultValue = readFloat(invoke(parameterSource, GET_DEFAULT_VALUE), min);
        final float range = max - min;
        final float defaultLevel = range <= 0.0F ? MIN_NORMALIZED_LEVEL : clamp((defaultValue - min) / range);
        final float highLevel = clamp(defaultLevel + (MAX_NORMALIZED_LEVEL - defaultLevel) * amplitude);
        final float lowLevel = clamp(defaultLevel - defaultLevel * amplitude);
        final float[] levels = {
            defaultLevel,
            highLevel,
            defaultLevel,
            lowLevel,
            defaultLevel,
            MAX_NORMALIZED_LEVEL,
            MIN_NORMALIZED_LEVEL,
            defaultLevel
        };
        final float[] track = new float[steps];
        final int segments = EXCITATION_KEYFRAMES - 1;
        final int segmentTicks = Math.max(1, steps / segments);
        for (int tick = 0; tick < steps; tick++) {
            final int segment = Math.min(segments - 1, tick / segmentTicks);
            final int withinSegment = tick - segment * segmentTicks;
            final float from = levels[segment];
            final float to = levels[segment + 1];
            final float ratio = (float) withinSegment / (float) segmentTicks;
            float level = from + (to - from) * ratio;
            if (withinSegment == 0 && isExtreme(levels[segment])) {
                level = clamp(level + Math.signum(to - from) * IMPULSE_OVERSHOOT);
            }
            track[tick] = min + clamp(level) * range;
        }
        return track;
    }

    private static boolean isExtreme(final float level) {
        return level <= MIN_NORMALIZED_LEVEL || level >= MAX_NORMALIZED_LEVEL;
    }

    private static float clamp(final float level) {
        return Math.max(MIN_NORMALIZED_LEVEL, Math.min(MAX_NORMALIZED_LEVEL, level));
    }

    private static void applyLevel(final Object parameter, final float value) {
        if (parameter != null) {
            invokeFloat(parameter, SET_VALUE, value);
        }
    }

    /** Parameter values and pendulum geometry captured before a sweep and restored afterwards. */
    private record PoseSnapshot(
            List<Object> parameters, List<Float> values, List<PositionSnapshot> vertices, ClassLoader loader) {

        static PoseSnapshot capture(final ClassLoader loader, final List<?> modelParameters, final List<?> groups) {
            final List<Object> parameters = new ArrayList<>();
            final List<Float> values = new ArrayList<>();
            for (final Object parameter : modelParameters) {
                if (parameter == null) {
                    continue;
                }
                parameters.add(parameter);
                values.add(Float.valueOf(readFloat(invoke(parameter, GET_VALUE), RESET_PEAK)));
            }
            final List<PositionSnapshot> vertices = new ArrayList<>();
            for (final Object nativeGroup : groups) {
                if (nativeGroup == null) {
                    continue;
                }
                for (final Object vertex : asList(invoke(nativeGroup, GET_VERTICES))) {
                    if (vertex != null) {
                        vertices.add(PositionSnapshot.capture(vertex));
                    }
                }
            }
            return new PoseSnapshot(List.copyOf(parameters), List.copyOf(values), List.copyOf(vertices), loader);
        }

        void restore(final NativePhysicsSimulatorBridge.HostContext context) {
            for (int index = 0; index < parameters.size(); index++) {
                invokeFloat(parameters.get(index), SET_VALUE, values.get(index).floatValue());
            }
            for (final PositionSnapshot vertex : vertices) {
                vertex.restore(loader);
            }
            invoke(context.source(), UPDATE_MODEL_INSTANCES);
        }
    }

    /** One pendulum vertex geometry captured as raw vector components. */
    private record PositionSnapshot(Object vertex, float[] position, float[] oldPosition, float[] localPosition) {

        static PositionSnapshot capture(final Object vertex) {
            return new PositionSnapshot(
                    vertex,
                    captureVector(invoke(vertex, GET_POSITION)),
                    captureVector(invoke(vertex, GET_OLD_POSITION)),
                    captureVector(invoke(vertex, GET_LOCAL_POSITION)));
        }

        private static float[] captureVector(final Object vector) {
            if (vector == null) {
                return null;
            }
            return new float[] {
                readFloat(invoke(vector, GET_X), RESET_PEAK), readFloat(invoke(vector, GET_Y), RESET_PEAK)
            };
        }

        void restore(final ClassLoader loader) {
            restoreVector(loader, "setPosition", position);
            restoreVector(loader, "setOldPosition", oldPosition);
            restoreVector(loader, "setLocalPosition", localPosition);
        }

        private void restoreVector(final ClassLoader loader, final String setter, final float[] components) {
            if (components == null) {
                return;
            }
            final Object vector = newInstance(
                    type(loader, VECTOR2_CLASS),
                    new Class<?>[] {float.class, float.class},
                    Float.valueOf(components[0]),
                    Float.valueOf(components[1]));
            invoke(vertex, setter, vector);
        }
    }
}
