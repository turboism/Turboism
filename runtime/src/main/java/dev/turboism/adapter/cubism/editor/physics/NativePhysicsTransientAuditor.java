package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.CANCELLATION_BATCH_FRAMES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.EVALUATOR_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.TRANSIENT_DELTA_SECONDS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.TRANSIENT_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GRAVITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_VERTICES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_WIND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.groupIdOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.computeReleaseResponseMetric;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.computeTransientChannelMetric;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.parseReleaseRampFrames;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.releaseExcitationSample;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.resolveDrivenInputs;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.resolveNeutralParameters;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.resolveOutputChannelBindings;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.resolveScenarios;

import dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.DrivenInputBinding;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.NeutralParameterBinding;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.OutputChannelBinding;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.TransientWaveform;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsTransientSupport.VertexPairReader;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Pre-resolved zero-allocation transient and release-response physics auditor with event-driven
 * cooperative Swing EDT slicing.
 *
 * <p>All per-frame output channel reads, input parameter writes, and pendulum vertex reads use
 * metadata and {@link Method} bindings resolved once before entering the 60Hz frame loop. Async
 * audits advance strictly via event-queue continuation ({@link SwingUtilities#invokeLater} by
 * default) without timers or polling, restoring the live model pose before yielding each EDT slice
 * and verifying cancellation and model/physics-settings identity on every slice entry.</p>
 */
final class NativePhysicsTransientAuditor {

    /** Maximum simulation frames executed inside one cooperative EDT slice. */
    static final int DEFAULT_SLICE_FRAME_BUDGET = 240;

    private static final int RELEASE_MAX_HOLD_FRAMES = 30;

    private NativePhysicsTransientAuditor() {}

    /** Runs a synchronous transient or release-response audit using the pre-resolved zero-alloc path. */
    static PhysicsSimulatorService.TransientSimulationResult runSync(
            final NativePhysicsSimulatorBridge.HostContext context,
            final PhysicsSimulatorService.TransientSimulationRequest request,
            final Runnable cancellationCheck) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(request, "request");
        final Runnable checkCancel = cancellationCheck == null
                ? NativePhysicsSimulationEngine::checkThreadNotInterrupted
                : cancellationCheck;
        final Session session =
                new Session(() -> context, request, Integer.MAX_VALUE, () -> false, checkCancel, null, null);
        return session.runAllSynchronously();
    }

    /** Schedules an event-driven, EDT-sliced transient or release-response audit on Swing's event queue. */
    static CompletionStage<PhysicsSimulatorService.TransientSimulationResult> runAsync(
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        Objects.requireNonNull(request, "request");
        return runAsync(
                NativePhysicsSimulatorBridge::hostContext,
                request,
                SwingUtilities::invokeLater,
                () -> false,
                DEFAULT_SLICE_FRAME_BUDGET);
    }

    /**
     * Schedules an event-driven, sliced transient or release-response audit with injectable context,
     * event-queue scheduler, cancellation predicate, and per-slice frame budget.
     */
    static CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> runAsync(
            final Supplier<NativePhysicsSimulatorBridge.HostContext> contextSupplier,
            final PhysicsSimulatorService.TransientSimulationRequest request,
            final Consumer<Runnable> sliceScheduler,
            final BooleanSupplier externalCancellation,
            final int sliceFrameBudget) {
        Objects.requireNonNull(contextSupplier, "contextSupplier");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(sliceScheduler, "sliceScheduler");
        if (sliceFrameBudget <= 0) {
            throw new IllegalArgumentException("sliceFrameBudget must be positive: " + sliceFrameBudget);
        }
        final BooleanSupplier cancelSupplier = externalCancellation == null ? () -> false : externalCancellation;
        final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future = new CompletableFuture<>();
        final Session session = new Session(
                contextSupplier,
                request,
                sliceFrameBudget,
                () -> future.isCancelled() || Thread.currentThread().isInterrupted() || cancelSupplier.getAsBoolean(),
                null,
                sliceScheduler,
                future);
        sliceScheduler.accept(session::runNextSlice);
        return future;
    }

    /** Structural fingerprint of the active model and physics groups checked on every EDT slice. */
    private record GroupFingerprint(
            Object nativeGroup, String groupId, int inputCount, int outputCount, int vertexCount) {}

    private record AuditGuardSnapshot(
            String modelIdentity,
            Object model,
            Object settingsSet,
            Object parameterSet,
            List<GroupFingerprint> groups) {

        static AuditGuardSnapshot capture(
                final NativePhysicsSimulatorBridge.HostContext context, final List<?> sources) {
            final List<GroupFingerprint> fingerprints = new ArrayList<>(sources.size());
            for (final Object group : sources) {
                if (group == null) {
                    continue;
                }
                fingerprints.add(new GroupFingerprint(
                        group,
                        groupIdOf(group),
                        asList(invoke(group, GET_INPUTS)).size(),
                        asList(invoke(group, GET_OUTPUTS)).size(),
                        asList(invoke(group, GET_VERTICES)).size()));
            }
            return new AuditGuardSnapshot(
                    NativePhysicsSimulatorBridge.resolveModelIdentity(),
                    context.model(),
                    context.settingsSet(),
                    context.parameterSet(),
                    List.copyOf(fingerprints));
        }

        boolean matches(final NativePhysicsSimulatorBridge.HostContext current) {
            if (current == null
                    || current.model() != model
                    || current.settingsSet() != settingsSet
                    || current.parameterSet() != parameterSet) {
                return false;
            }
            if (!Objects.equals(NativePhysicsSimulatorBridge.resolveModelIdentity(), modelIdentity)) {
                return false;
            }
            final List<?> currentSources = asList(invoke(current.settingsSet(), GET_SOURCES));
            int index = 0;
            for (final Object group : currentSources) {
                if (group == null) {
                    continue;
                }
                if (index >= groups.size()) {
                    return false;
                }
                final GroupFingerprint expected = groups.get(index);
                if (group != expected.nativeGroup()
                        || !Objects.equals(groupIdOf(group), expected.groupId())
                        || asList(invoke(group, GET_INPUTS)).size() != expected.inputCount()
                        || asList(invoke(group, GET_OUTPUTS)).size() != expected.outputCount()
                        || asList(invoke(group, GET_VERTICES)).size() != expected.vertexCount()) {
                    return false;
                }
                index++;
            }
            return index == groups.size();
        }
    }

    /** Stateful, sliceable execution session shared by synchronous and async transient audits. */
    private static final class Session {
        private enum Phase {
            UNINITIALIZED,
            GROUP_START,
            TRANSIENT_SCENARIO_START,
            TRANSIENT_WARMUP,
            TRANSIENT_ACTIVE,
            RELEASE_SCENARIO_START,
            RELEASE_POS_WARMUP,
            RELEASE_POS_ACTIVE,
            RELEASE_NEG_WARMUP,
            RELEASE_NEG_ACTIVE,
            COMPLETED
        }

        private final Supplier<NativePhysicsSimulatorBridge.HostContext> contextSupplier;
        private final PhysicsSimulatorService.TransientSimulationRequest request;
        private final int sliceFrameBudget;
        private final BooleanSupplier asyncCancelled;
        private final Runnable syncCancelCheck;
        private final Consumer<Runnable> sliceScheduler;
        private final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future;
        private final boolean releaseMode;
        private final List<String> scenarios;
        private final List<PhysicsSimulatorService.TransientChannelMetric> channelMetrics = new ArrayList<>();
        private final List<PhysicsSimulatorService.ReleaseResponseMetric> releaseMetrics = new ArrayList<>();
        private final List<String> violations = new ArrayList<>();

        private Phase phase = Phase.UNINITIALIZED;
        private NativePhysicsSimulatorBridge.HostContext context;
        private AuditGuardSnapshot guardSnapshot;
        private NativePhysicsSimulationEngine.PoseSnapshot livePose;
        private Map<Object, float[]> previousPeaks;
        private NeutralParameterBinding[] neutralParameters;
        private Map<String, Object> groupsById;
        private Map<String, Object> parametersByGuid;
        private List<String> groupIds;
        private Object gravity;
        private Object wind;
        private Object evaluator;
        private Object noop;

        private int groupIndex;
        private int scenarioIndex;
        private int totalSteps;

        // Current group state
        private String currentGroupId;
        private Object currentGroup;
        private List<NativePhysicsSimulationEngine.PositionSnapshot> initialGroupVertices;
        private NativePhysicsSimulationEngine.GroupSweep currentSweep;
        private OutputChannelBinding[] currentOutputs;
        private DrivenInputBinding releasePrimaryInput;
        private String releaseInputParamId;
        private VertexPairReader releaseVertexReader;

        // Current scenario state (transient)
        private String currentScenario;
        private TransientWaveform currentWaveform;
        private DrivenInputBinding[] currentDrivenParams;
        private float[] restValues;
        private float[] inputTrace;
        private float[][] traces;
        private float[] frameSampleBuffer;
        private int frameCursor;
        private List<Float> sampledInputTrace = List.of();

        // Current scenario state (release)
        private int currentRampFrames;
        private int currentHoldFrames;
        private float[] posRestRoot;
        private float[] posRestTip;
        private float[] posRootX;
        private float[] posRootY;
        private float[] posTipX;
        private float[] posTipY;
        private float[] negRestRoot;
        private float[] negRestTip;
        private float[] negRootX;
        private float[] negRootY;
        private float[] negTipX;
        private float[] negTipY;

        // Saved mid-scenario simulation vertex state across EDT yields
        private List<NativePhysicsSimulationEngine.PositionSnapshot> suspendedVertices;

        Session(
                final Supplier<NativePhysicsSimulatorBridge.HostContext> contextSupplier,
                final PhysicsSimulatorService.TransientSimulationRequest request,
                final int sliceFrameBudget,
                final BooleanSupplier asyncCancelled,
                final Runnable syncCancelCheck,
                final Consumer<Runnable> sliceScheduler,
                final CompletableFuture<PhysicsSimulatorService.TransientSimulationResult> future) {
            this.contextSupplier = contextSupplier;
            this.request = request;
            this.sliceFrameBudget = sliceFrameBudget;
            this.asyncCancelled = asyncCancelled;
            this.syncCancelCheck = syncCancelCheck;
            this.sliceScheduler = sliceScheduler;
            this.future = future;
            this.releaseMode =
                    PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE.equals(request.mode());
            this.scenarios = resolveScenarios(request);
        }

        PhysicsSimulatorService.TransientSimulationResult runAllSynchronously() {
            try {
                initialize();
                while (phase != Phase.COMPLETED) {
                    advanceBudget(Integer.MAX_VALUE);
                }
                return buildResult();
            } finally {
                restoreFinalState(false);
            }
        }

        void runNextSlice() {
            if (future.isDone()) {
                return;
            }
            boolean mutatedLivePose = false;
            try {
                if (phase == Phase.UNINITIALIZED) {
                    checkNotCancelled();
                    initialize();
                    mutatedLivePose = true;
                } else {
                    if (isCancelled()) {
                        abortCancelled(true);
                        return;
                    }
                    final NativePhysicsSimulatorBridge.HostContext current = contextSupplier.get();
                    if (!guardSnapshot.matches(current)) {
                        abortConcurrentModification();
                        return;
                    }
                    if (suspendedVertices != null) {
                        resumeSuspendedSimulationState();
                        mutatedLivePose = true;
                    }
                }
                advanceBudget(sliceFrameBudget);
                if (phase == Phase.COMPLETED) {
                    restoreFinalState(false);
                    future.complete(buildResult());
                } else {
                    if (currentGroup != null && isMidScenarioPhase()) {
                        suspendedVertices = NativePhysicsSimulationEngine.captureGroupVertices(currentGroup);
                    } else {
                        suspendedVertices = null;
                    }
                    livePose.restore(context);
                    if (isCancelled()) {
                        abortCancelled(false);
                        return;
                    }
                    sliceScheduler.accept(this::runNextSlice);
                }
            } catch (CancellationException cancelled) {
                if (mutatedLivePose) {
                    restoreFinalState(true);
                } else {
                    restorePeaksOnly();
                }
                future.completeExceptionally(cancelled);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (mutatedLivePose) {
                    restoreFinalState(true);
                } else {
                    restorePeaksOnly();
                }
                future.completeExceptionally(failure);
                if (failure instanceof Error error) {
                    throw error;
                }
            }
        }

        private void initialize() {
            context = contextSupplier.get();
            final Object settingsSet = context == null ? null : context.settingsSet();
            if (settingsSet == null) {
                throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
            }
            final List<?> sources = asList(invoke(settingsSet, GET_SOURCES));
            final List<?> modelParameters =
                    context.parameterSet() == null ? List.of() : asList(invoke(context.parameterSet(), GET_PARAMETERS));
            guardSnapshot = AuditGuardSnapshot.capture(context, sources);
            groupsById = NativePhysicsSimulationEngine.groupsById(sources);
            parametersByGuid = NativePhysicsSimulationEngine.parametersByGuid(modelParameters);
            groupIds = NativePhysicsSimulationEngine.resolveGroupIds(sources, request.groupIds());
            gravity = invoke(settingsSet, GET_GRAVITY);
            wind = invoke(settingsSet, GET_WIND);
            evaluator = newInstance(type(context.loader(), EVALUATOR_CLASS), new Class<?>[0]);
            noop = NativePhysicsSimulationEngine.noopFunction(context.loader());
            livePose = NativePhysicsSimulationEngine.PoseSnapshot.capture(context.loader(), modelParameters, sources);
            previousPeaks = new LinkedHashMap<>();
            for (final String groupId : groupIds) {
                final Object nativeGroup = groupsById.get(groupId);
                if (nativeGroup != null) {
                    NativePhysicsSimulationEngine.capturePeaks(nativeGroup, previousPeaks);
                }
            }
            neutralParameters = resolveNeutralParameters(modelParameters);
            groupIndex = 0;
            phase = Phase.GROUP_START;
        }

        private void advanceBudget(final int budget) {
            int remaining = budget;
            while (remaining > 0 && phase != Phase.COMPLETED) {
                switch (phase) {
                    case GROUP_START -> advanceGroupStart();
                    case TRANSIENT_SCENARIO_START -> advanceTransientScenarioStart();
                    case TRANSIENT_WARMUP -> remaining = advanceTransientWarmup(remaining);
                    case TRANSIENT_ACTIVE -> remaining = advanceTransientActive(remaining);
                    case RELEASE_SCENARIO_START -> advanceReleaseScenarioStart();
                    case RELEASE_POS_WARMUP -> remaining = advanceReleaseWarmup(remaining, true);
                    case RELEASE_POS_ACTIVE -> remaining = advanceReleaseActive(remaining, true);
                    case RELEASE_NEG_WARMUP -> remaining = advanceReleaseWarmup(remaining, false);
                    case RELEASE_NEG_ACTIVE -> remaining = advanceReleaseActive(remaining, false);
                    case UNINITIALIZED, COMPLETED -> {
                        return;
                    }
                }
            }
        }

        private void advanceGroupStart() {
            checkNotCancelled();
            while (groupIndex < groupIds.size()) {
                final String candidateId = groupIds.get(groupIndex++);
                final Object nativeGroup = groupsById.get(candidateId);
                if (nativeGroup == null) {
                    continue;
                }
                currentGroupId = candidateId;
                currentGroup = nativeGroup;
                initialGroupVertices = NativePhysicsSimulationEngine.captureGroupVertices(nativeGroup);
                currentSweep = new NativePhysicsSimulationEngine.GroupSweep(
                        context,
                        nativeGroup,
                        evaluator,
                        gravity,
                        wind,
                        TRANSIENT_DELTA_SECONDS,
                        noop,
                        parametersByGuid);
                scenarioIndex = 0;
                if (releaseMode) {
                    final List<Object> allInputs = NativePhysicsSimulationEngine.resolveScenarioInputParameters(
                            nativeGroup, parametersByGuid, "release");
                    if (allInputs.isEmpty()) {
                        continue;
                    }
                    final Object primary = allInputs.get(0);
                    releasePrimaryInput = DrivenInputBinding.resolve(primary);
                    releaseInputParamId = NativePhysicsSimulationEngine.parameterIdOf(null, primary);
                    releaseVertexReader = VertexPairReader.resolve(nativeGroup);
                    currentHoldFrames = Math.min(RELEASE_MAX_HOLD_FRAMES, request.excitationFrames());
                    phase = Phase.RELEASE_SCENARIO_START;
                    return;
                }
                currentOutputs = resolveOutputChannelBindings(nativeGroup, parametersByGuid);
                if (currentOutputs.length == 0) {
                    continue;
                }
                frameSampleBuffer = new float[currentOutputs.length];
                phase = Phase.TRANSIENT_SCENARIO_START;
                return;
            }
            currentGroup = null;
            phase = Phase.COMPLETED;
        }

        private void advanceTransientScenarioStart() {
            if (scenarioIndex >= scenarios.size()) {
                phase = Phase.GROUP_START;
                return;
            }
            checkNotCancelled();
            currentScenario = scenarios.get(scenarioIndex++);
            final int warmup = request.warmupFrames();
            final int activeFrames = request.excitationFrames() + request.decayFrames();
            final int scenarioFrames = warmup + activeFrames;
            if (totalSteps + scenarioFrames > request.maxTotalFrames()) {
                throw new IllegalArgumentException("Transient physics audit frame budget exceeded ("
                        + (totalSteps + scenarioFrames)
                        + " > "
                        + request.maxTotalFrames()
                        + ").");
            }
            resetToNeutralAndPrepareGroup();
            final List<Object> driven = NativePhysicsSimulationEngine.resolveScenarioInputParameters(
                    currentGroup, parametersByGuid, currentScenario);
            currentDrivenParams = resolveDrivenInputs(driven);
            currentWaveform = TransientWaveform.parse(currentScenario);
            restValues = new float[currentOutputs.length];
            for (int i = 0; i < currentOutputs.length; i++) {
                restValues[i] = currentOutputs[i].defaultValue();
            }
            inputTrace = new float[activeFrames];
            traces = new float[currentOutputs.length][activeFrames];
            frameCursor = 0;
            phase = warmup > 0 ? Phase.TRANSIENT_WARMUP : Phase.TRANSIENT_ACTIVE;
        }

        private int advanceTransientWarmup(final int remainingBudget) {
            final int warmup = request.warmupFrames();
            final int toRun = Math.min(remainingBudget, warmup - frameCursor);
            for (int step = 0; step < toRun; step++) {
                if (frameCursor % CANCELLATION_BATCH_FRAMES == 0) {
                    checkNotCancelled();
                }
                currentSweep.step(currentGroup);
                totalSteps++;
                if (frameCursor == warmup - 1) {
                    currentSweep.readScratchOutputsInto(currentOutputs, restValues, restValues);
                }
                frameCursor++;
            }
            if (frameCursor >= warmup) {
                frameCursor = 0;
                phase = Phase.TRANSIENT_ACTIVE;
            }
            return remainingBudget - toRun;
        }

        private int advanceTransientActive(final int remainingBudget) {
            final int excitation = request.excitationFrames();
            final int decay = request.decayFrames();
            final int activeFrames = excitation + decay;
            final float amplitude = request.excitationAmplitude();
            final int toRun = Math.min(remainingBudget, activeFrames - frameCursor);
            for (int step = 0; step < toRun; step++) {
                if (frameCursor % CANCELLATION_BATCH_FRAMES == 0) {
                    checkNotCancelled();
                }
                final float u = frameCursor < excitation ? currentWaveform.sample(frameCursor, excitation) : 0.0F;
                inputTrace[frameCursor] = u * amplitude;
                for (final DrivenInputBinding binding : currentDrivenParams) {
                    binding.applyNormalized(u, amplitude);
                }
                currentSweep.step(currentGroup);
                totalSteps++;
                currentSweep.readScratchOutputsInto(currentOutputs, frameSampleBuffer, restValues);
                for (int i = 0; i < currentOutputs.length; i++) {
                    traces[i][frameCursor] = frameSampleBuffer[i];
                }
                frameCursor++;
            }
            if (frameCursor >= activeFrames) {
                finalizeTransientScenario(excitation, decay);
                phase = Phase.TRANSIENT_SCENARIO_START;
            }
            return remainingBudget - toRun;
        }

        private void finalizeTransientScenario(final int excitation, final int decay) {
            if (request.includeTrace() && inputTrace != null) {
                sampledInputTrace = NativePhysicsTransientSupport.downsample(inputTrace, request.traceSampleInterval());
            }
            for (int i = 0; i < currentOutputs.length; i++) {
                final OutputChannelBinding meta = currentOutputs[i];
                final PhysicsSimulatorService.TransientChannelMetric metric = computeTransientChannelMetric(
                        currentScenario, currentGroupId, meta, restValues[i], traces[i], excitation, decay, request);
                channelMetrics.add(metric);
                if (!metric.saturationPassed()) {
                    violations.add("SATURATION_EXCEEDED:"
                            + currentScenario
                            + ":"
                            + currentGroupId
                            + ":"
                            + meta.parameterId()
                            + " saturationTimeRatio="
                            + metric.saturationTimeRatio()
                            + " >= "
                            + request.maxSaturationTimeRatio());
                }
                if (!metric.residualPassed()) {
                    violations.add("RESIDUAL_EXCEEDED:"
                            + currentScenario
                            + ":"
                            + currentGroupId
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

        private void advanceReleaseScenarioStart() {
            if (scenarioIndex >= scenarios.size()) {
                phase = Phase.GROUP_START;
                return;
            }
            checkNotCancelled();
            currentScenario = scenarios.get(scenarioIndex++);
            currentRampFrames = parseReleaseRampFrames(currentScenario);
            final int activeFrames = currentRampFrames + currentHoldFrames + request.decayFrames();
            final int neededFrames = 2 * (request.warmupFrames() + activeFrames);
            if (totalSteps + neededFrames > request.maxTotalFrames()) {
                throw new IllegalArgumentException("Release-response physics audit frame budget exceeded ("
                        + (totalSteps + neededFrames)
                        + " > "
                        + request.maxTotalFrames()
                        + ").");
            }
            posRestRoot = new float[2];
            posRestTip = new float[2];
            posRootX = new float[activeFrames];
            posRootY = new float[activeFrames];
            posTipX = new float[activeFrames];
            posTipY = new float[activeFrames];
            negRestRoot = new float[2];
            negRestTip = new float[2];
            negRootX = new float[activeFrames];
            negRootY = new float[activeFrames];
            negTipX = new float[activeFrames];
            negTipY = new float[activeFrames];
            resetToNeutralAndPrepareGroup();
            frameCursor = 0;
            if (request.warmupFrames() > 0) {
                phase = Phase.RELEASE_POS_WARMUP;
            } else {
                releaseVertexReader.readRest(posRestRoot, posRestTip);
                phase = Phase.RELEASE_POS_ACTIVE;
            }
        }

        private int advanceReleaseWarmup(final int remainingBudget, final boolean positive) {
            final int warmup = request.warmupFrames();
            final int toRun = Math.min(remainingBudget, warmup - frameCursor);
            for (int step = 0; step < toRun; step++) {
                if (frameCursor % CANCELLATION_BATCH_FRAMES == 0) {
                    checkNotCancelled();
                }
                currentSweep.step(currentGroup);
                totalSteps++;
                frameCursor++;
            }
            if (frameCursor >= warmup) {
                if (positive) {
                    releaseVertexReader.readRest(posRestRoot, posRestTip);
                    phase = Phase.RELEASE_POS_ACTIVE;
                } else {
                    releaseVertexReader.readRest(negRestRoot, negRestTip);
                    phase = Phase.RELEASE_NEG_ACTIVE;
                }
                frameCursor = 0;
            }
            return remainingBudget - toRun;
        }

        private int advanceReleaseActive(final int remainingBudget, final boolean positive) {
            final float directionSign = positive ? 1.0F : -1.0F;
            final float amplitude = request.excitationAmplitude();
            final int activeFrames = currentRampFrames + currentHoldFrames + request.decayFrames();
            final float[] rootX = positive ? posRootX : negRootX;
            final float[] rootY = positive ? posRootY : negRootY;
            final float[] tipX = positive ? posTipX : negTipX;
            final float[] tipY = positive ? posTipY : negTipY;
            final int toRun = Math.min(remainingBudget, activeFrames - frameCursor);
            for (int step = 0; step < toRun; step++) {
                if (frameCursor % CANCELLATION_BATCH_FRAMES == 0) {
                    checkNotCancelled();
                }
                final float u =
                        releaseExcitationSample(frameCursor, currentRampFrames, currentHoldFrames, directionSign);
                if (releasePrimaryInput != null) {
                    releasePrimaryInput.applyNormalized(u, amplitude);
                }
                currentSweep.step(currentGroup);
                totalSteps++;
                releaseVertexReader.readFrame(rootX, rootY, tipX, tipY, frameCursor);
                frameCursor++;
            }
            if (frameCursor >= activeFrames) {
                if (positive) {
                    resetToNeutralAndPrepareGroup();
                    frameCursor = 0;
                    if (request.warmupFrames() > 0) {
                        phase = Phase.RELEASE_NEG_WARMUP;
                    } else {
                        releaseVertexReader.readRest(negRestRoot, negRestTip);
                        phase = Phase.RELEASE_NEG_ACTIVE;
                    }
                } else {
                    releaseMetrics.add(computeReleaseResponseMetric(
                            currentScenario,
                            currentRampFrames,
                            currentGroupId,
                            releaseInputParamId,
                            posRestRoot,
                            posRestTip,
                            posRootX,
                            posRootY,
                            posTipX,
                            posTipY,
                            negRestRoot,
                            negRestTip,
                            negRootX,
                            negRootY,
                            negTipX,
                            negTipY,
                            currentRampFrames + currentHoldFrames,
                            request.decayFrames(),
                            request));
                    phase = Phase.RELEASE_SCENARIO_START;
                }
            }
            return remainingBudget - toRun;
        }

        private void resetToNeutralAndPrepareGroup() {
            resetParametersToNeutral();
            for (final NativePhysicsSimulationEngine.PositionSnapshot vertex : initialGroupVertices) {
                vertex.restore(context.loader());
            }
            NativePhysicsSimulationEngine.prepareGroup(currentGroup);
        }

        private void resumeSuspendedSimulationState() {
            resetParametersToNeutral();
            for (final NativePhysicsSimulationEngine.PositionSnapshot vertex : suspendedVertices) {
                vertex.restore(context.loader());
            }
            suspendedVertices = null;
        }

        private void resetParametersToNeutral() {
            for (final NeutralParameterBinding binding : neutralParameters) {
                binding.reset();
            }
        }

        private boolean isMidScenarioPhase() {
            return phase == Phase.TRANSIENT_WARMUP
                    || phase == Phase.TRANSIENT_ACTIVE
                    || phase == Phase.RELEASE_POS_WARMUP
                    || phase == Phase.RELEASE_POS_ACTIVE
                    || phase == Phase.RELEASE_NEG_WARMUP
                    || phase == Phase.RELEASE_NEG_ACTIVE;
        }

        private boolean isCancelled() {
            return asyncCancelled.getAsBoolean();
        }

        private void checkNotCancelled() {
            if (syncCancelCheck != null) {
                syncCancelCheck.run();
            }
            if (asyncCancelled.getAsBoolean()) {
                throw new CancellationException("Physics transient simulation cancelled.");
            }
        }

        private void abortCancelled(final boolean restorePoseIfSafe) {
            restorePeaksOnly();
            if (restorePoseIfSafe && livePose != null && context != null) {
                final NativePhysicsSimulatorBridge.HostContext current = contextSupplier.get();
                if (current != null && current.model() == context.model()) {
                    livePose.restore(context);
                }
            }
            future.completeExceptionally(new CancellationException("Physics transient simulation cancelled."));
        }

        private void abortConcurrentModification() {
            restorePeaksOnly();
            future.completeExceptionally(new IllegalStateException(
                    "Active model or physics settings changed during transient physics audit."));
        }

        private void restoreFinalState(final boolean forceRestorePeaks) {
            if (previousPeaks != null && (forceRestorePeaks || !request.applyToLiveOutputs())) {
                previousPeaks.forEach(NativePhysicsSimulationEngine::restorePeak);
            }
            if (livePose != null && context != null) {
                livePose.restore(context);
            }
        }

        private void restorePeaksOnly() {
            if (previousPeaks != null) {
                previousPeaks.forEach(NativePhysicsSimulationEngine::restorePeak);
            }
        }

        private PhysicsSimulatorService.TransientSimulationResult buildResult() {
            return new PhysicsSimulatorService.TransientSimulationResult(
                    true,
                    TRANSIENT_FPS,
                    totalSteps,
                    violations.isEmpty(),
                    violations,
                    channelMetrics,
                    releaseMetrics,
                    sampledInputTrace);
        }
    }
}
