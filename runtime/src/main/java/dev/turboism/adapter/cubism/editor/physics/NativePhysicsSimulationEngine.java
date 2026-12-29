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
import dev.turboism.core.io.TempFiles;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Drives deterministic physics evaluation sweeps and output-scale calibration for
 * {@link NativePhysicsSimulatorBridge}.
 *
 * <p>Simulation runs Cubism's own {@code doc.gameData.physics.b} evaluator tick by tick, so the
 * reported peaks are the peaks the Editor itself would record. Model pose is fully restored before
 * the call returns; only the recorded peak trackers can survive, and only on request.</p>
 */
final class NativePhysicsSimulationEngine {

    static final String EVALUATOR_CLASS = hostSymbol("evaluatorClass");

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

    static final String GET_MIN_VALUE = "getMinValue";
    static final String GET_DEFAULT_VALUE = "getDefaultValue";
    static final String GET_MAX_VALUE = "getMaxValue";
    static final String GET_VALUE = "getValue";
    static final String SET_VALUE = "setValue";
    static final String GET_PARAMETERS = "getParameters";
    static final String GET_POSITION = "getPosition";
    private static final String GET_OLD_POSITION = "getOldPosition";
    private static final String GET_LOCAL_POSITION = "getLocalPosition";
    static final String GET_X = "getX";
    static final String GET_Y = "getY";
    private static final String GET_PEAK_NEGATIVE = "getValueBelowMinimum";
    private static final String GET_PEAK_POSITIVE = "getValueExceededMaximum";
    private static final String SET_PEAK_NEGATIVE = "setValueBelowMinimum";
    private static final String SET_PEAK_POSITIVE = "setValueExceededMaximum";
    private static final String UPDATE_PHYSICS_SETTINGS = "updatePhysicsSettings";
    static final String GET_OUTPUT_TYPE = "getType";
    static final String GET_OUTPUT_WEIGHT = "getWeight";
    static final String GET_VERTEX_INDEX = "getVertexIndex";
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
    static final float RATIO_EPSILON = 1.0E-6F;
    static final float FIT_EPSILON = 1.0E-4F;
    static final float PERCENT_SCALE = 100.0F;
    private static final float NEUTRAL_SCALE = 1.0F;
    static final float RESET_PEAK = 0.0F;
    private static final float MIN_NORMALIZED_LEVEL = 0.0F;
    private static final float MAX_NORMALIZED_LEVEL = 1.0F;
    private static final float IMPULSE_OVERSHOOT = 0.15F;
    private static final int MINIMUM_SWEEP_STEPS = 8;
    private static final int DEFAULT_ADJUST_SWEEP_STEPS = 120;
    private static final int EXCITATION_KEYFRAMES = 8;
    private static final int EVALUATOR_STEP_ARITY = 10;
    static final int TRANSIENT_FPS = 60;
    static final float TRANSIENT_DELTA_SECONDS = 1.0F / TRANSIENT_FPS;
    static final int CANCELLATION_BATCH_FRAMES = 30;
    static final int TWO_SECONDS_FRAMES = TRANSIENT_FPS * 2;
    static final int ONE_SECOND_FRAMES = TRANSIENT_FPS;
    static final float SATURATION_BOUND_MARGIN = 0.01F;
    static final float SATURATION_RATIO_LIMIT = 0.99F;
    static final float SETTLE_RATIO_BAND = 0.05F;
    static final List<String> DEFAULT_TRANSIENT_SCENARIOS =
            List.of("sweep_0.5hz", "sweep_1.0hz", "sweep_1.35hz", "sweep_1.6hz", "gaze", "blink", "nod");
    static final List<String> DEFAULT_RELEASE_SCENARIOS = List.of("release_1f", "release_15f", "release_30f");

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
        return PhysicsSettingsWriteCoordinator.executeOnCurrentSpec(
                OPERATION_SIMULATE_TRANSIENT,
                PhysicsSettingsLifecycleEvent.Operation.SIMULATE_TRANSIENT,
                context ->
                        runTransientAudit(context, request, NativePhysicsSimulationEngine::checkThreadNotInterrupted),
                result -> result != null && result.available());
    }

    /** Asynchronously runs a cooperative, EDT-sliced 60Hz transient or release-response audit. */
    static CompletionStage<PhysicsSimulatorService.TransientSimulationResult> simulateTransientAsync(
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        Objects.requireNonNull(request, "request");
        if (!request.applyToLiveOutputs()) {
            return NativePhysicsTransientAuditor.runAsync(request);
        }
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final PhysicsSettingsWriteCoordinator.TargetSnapshot snapshot =
                PhysicsSettingsWriteCoordinator.snapshotCurrentSpec(OPERATION_SIMULATE_TRANSIENT, authoring);
        return PhysicsSettingsWriteCoordinator.executeAsync(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                PhysicsSettingsLifecycleEvent.Operation.SIMULATE_TRANSIENT,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> NativePhysicsTransientAuditor.runAsync(request),
                result -> result != null && result.available());
    }

    static CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> runTransientAuditAsync(
            final Supplier<NativePhysicsSimulatorBridge.HostContext> contextSupplier,
            final PhysicsSimulatorService.TransientSimulationRequest request,
            final Consumer<Runnable> sliceScheduler,
            final BooleanSupplier externalCancellation,
            final int sliceFrameBudget) {
        return NativePhysicsTransientAuditor.runAsync(
                contextSupplier, request, sliceScheduler, externalCancellation, sliceFrameBudget);
    }

    static void checkThreadNotInterrupted() {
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
                PhysicsSettingsWriteCoordinator.snapshotCurrentSpec(OPERATION_ADJUST_SCALE, authoring);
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
                PhysicsSettingsWriteCoordinator.snapshotCurrentSpec(OPERATION_IMPORT_JSON, authoring);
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
                    try (TempFiles.Handle tempFile = TempFiles.create(TEMP_PHYSICS_JSON_PREFIX, PHYSICS_JSON_SUFFIX)) {
                        Files.write(tempFile.path(), jsonBytes);
                        final Class<?> loaderClass = type(context.loader(), JSON_LOADER_CLASS);
                        final Object loader = newInstance(loaderClass, new Class<?>[0]);
                        final File source = tempFile.path().toFile();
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
                PhysicsSettingsWriteCoordinator.snapshotCurrentSpec(OPERATION_SIMULATE, authoring);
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

    static float parameterMaxAbs(final Object parameter) {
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

    static Map<String, Object> parametersByGuid(final List<?> parameters) {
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

    static Map<String, Object> groupsById(final List<?> sources) {
        final Map<String, Object> byId = new LinkedHashMap<>();
        for (final Object rawSource : sources) {
            if (rawSource != null) {
                byId.putIfAbsent(groupIdOf(rawSource), rawSource);
            }
        }
        return byId;
    }

    static List<String> resolveGroupIds(final List<?> sources, final List<String> requested) {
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
        return NativePhysicsTransientAuditor.runSync(context, request, cancellationCheck);
    }

    static List<PositionSnapshot> captureGroupVertices(final Object nativeGroup) {
        final List<PositionSnapshot> vertices = new ArrayList<>();
        for (final Object vertex : asList(invoke(nativeGroup, GET_VERTICES))) {
            if (vertex != null) {
                vertices.add(PositionSnapshot.capture(vertex));
            }
        }
        return List.copyOf(vertices);
    }

    static List<Object> resolveScenarioInputParameters(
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

    static void capturePeaks(final Object nativeGroup, final Map<Object, float[]> target) {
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

    static void prepareGroup(final Object nativeGroup) {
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

    static void restorePeak(final Object output, final float[] peaks) {
        invokeFloat(output, SET_PEAK_NEGATIVE, peaks[0]);
        invokeFloat(output, SET_PEAK_POSITIVE, peaks[1]);
    }

    static Object noopFunction(final ClassLoader loader) {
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

    static String parameterIdOf(final Object rawGuid, final Object parameter) {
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
    static final class GroupSweep {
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

        void step(final Object nativeGroup) {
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

        void readScratchOutputsInto(
                final NativePhysicsTransientSupport.OutputChannelBinding[] channels,
                final float[] destination,
                final float[] fallbacks) {
            if (scratchOutputs.isEmpty()) {
                for (int i = 0; i < channels.length; i++) {
                    destination[i] = channels[i].readFallbackValue(fallbacks[i]);
                }
                return;
            }
            for (int i = 0; i < channels.length; i++) {
                final NativePhysicsTransientSupport.OutputChannelBinding channel = channels[i];
                Object raw = channel.resolvedScratchKey != null ? scratchOutputs.get(channel.resolvedScratchKey) : null;
                if (raw == null && channel.rawIdKey() != null && channel.rawIdKey() != channel.resolvedScratchKey) {
                    raw = scratchOutputs.get(channel.rawIdKey());
                    if (raw != null) {
                        channel.resolvedScratchKey = channel.rawIdKey();
                    }
                }
                if (raw == null
                        && channel.parameterId() != null
                        && channel.parameterId() != channel.resolvedScratchKey) {
                    raw = scratchOutputs.get(channel.parameterId());
                    if (raw != null) {
                        channel.resolvedScratchKey = channel.parameterId();
                    }
                }
                if (raw == null && !channel.scratchScanAttempted) {
                    channel.scratchScanAttempted = true;
                    final Object discovered = discoverScratchKey(channel.parameterId());
                    if (discovered != null) {
                        channel.resolvedScratchKey = discovered;
                        raw = scratchOutputs.get(discovered);
                    }
                }
                if (raw instanceof Number num) {
                    final float value = num.floatValue();
                    if (Float.isFinite(value)) {
                        destination[i] = value;
                        continue;
                    }
                }
                destination[i] = channel.readFallbackValue(fallbacks[i]);
            }
        }

        private Object discoverScratchKey(final String targetParamId) {
            if (targetParamId == null || targetParamId.isEmpty()) {
                return null;
            }
            for (final Object key : scratchOutputs.keySet()) {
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
                if (targetParamId.equals(id)) {
                    return key;
                }
            }
            return null;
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
    record PoseSnapshot(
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
    record PositionSnapshot(Object vertex, float[] position, float[] oldPosition, float[] localPosition) {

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
