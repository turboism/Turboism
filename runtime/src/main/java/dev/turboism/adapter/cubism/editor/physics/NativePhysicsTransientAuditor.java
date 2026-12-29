package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.CANCELLATION_BATCH_FRAMES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.DEFAULT_RELEASE_SCENARIOS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.DEFAULT_TRANSIENT_SCENARIOS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.EVALUATOR_CLASS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.FIT_EPSILON;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_DEFAULT_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_MAX_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_MIN_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_OUTPUT_TYPE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_OUTPUT_WEIGHT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_PARAMETERS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_POSITION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_VERTEX_INDEX;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_X;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_Y;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.ONE_SECOND_FRAMES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.PERCENT_SCALE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.RATIO_EPSILON;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.RESET_PEAK;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.SATURATION_BOUND_MARGIN;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.SATURATION_RATIO_LIMIT;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.SETTLE_RATIO_BAND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.SET_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.TRANSIENT_DELTA_SECONDS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.TRANSIENT_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.TWO_SECONDS_FRAMES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_DESTINATION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GRAVITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ID;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_INPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_VERTICES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_WIND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.effectiveScaleOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.groupIdOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.newInstance;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.type;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.typeNameOf;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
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
    private static final int GAZE_PHASE_FRAMES = 48;
    private static final int GAZE_PHASE_COUNT = 4;
    private static final int BLINK_CYCLE_FRAMES = 60;
    private static final int BLINK_ACTIVE_FRAMES = 9;
    private static final double BLINK_DENOMINATOR = 8.0;
    private static final int NOD_TAIL_FRAMES = 12;
    private static final double NOD_FREQUENCY_HZ = 1.2;
    private static final float GAZE_HIGH = 0.85F;
    private static final float GAZE_LOW = -0.85F;
    private static final float GAZE_MID = 0.50F;
    private static final float RELEASE_SETTLE_FLOOR = 1.0E-3F;
    private static final int RAMP_30F = 30;
    private static final int RAMP_15F = 15;
    private static final int RAMP_1F = 1;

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

    /** Pre-resolved output channel metadata and reusable scratch key for zero-alloc per-frame reads. */
    static final class OutputChannelBinding {
        private final Object output;
        private final Object parameter;
        private final Object rawIdKey;
        private final String parameterId;
        private final int vertexIndex;
        private final String type;
        private final float weight;
        private final float scale;
        private final float minValue;
        private final float maxValue;
        private final float defaultValue;
        private final float parameterMaxAbs;
        private final Method getValueMethod;
        Object resolvedScratchKey;
        boolean scratchScanAttempted;

        OutputChannelBinding(
                final Object output,
                final Object parameter,
                final Object rawIdKey,
                final String parameterId,
                final int vertexIndex,
                final String type,
                final float weight,
                final float scale,
                final float minValue,
                final float maxValue,
                final float defaultValue,
                final float parameterMaxAbs,
                final Method getValueMethod) {
            this.output = output;
            this.parameter = parameter;
            this.rawIdKey = rawIdKey;
            this.parameterId = parameterId;
            this.vertexIndex = vertexIndex;
            this.type = type;
            this.weight = weight;
            this.scale = scale;
            this.minValue = minValue;
            this.maxValue = maxValue;
            this.defaultValue = defaultValue;
            this.parameterMaxAbs = parameterMaxAbs;
            this.getValueMethod = getValueMethod;
            this.resolvedScratchKey = rawIdKey;
        }

        Object rawIdKey() {
            return rawIdKey;
        }

        String parameterId() {
            return parameterId;
        }

        int vertexIndex() {
            return vertexIndex;
        }

        String type() {
            return type;
        }

        float weight() {
            return weight;
        }

        float scale() {
            return scale;
        }

        float minValue() {
            return minValue;
        }

        float maxValue() {
            return maxValue;
        }

        float defaultValue() {
            return defaultValue;
        }

        float parameterMaxAbs() {
            return parameterMaxAbs;
        }

        float readFallbackValue(final float fallback) {
            if (parameter == null || getValueMethod == null) {
                return fallback;
            }
            return readFloat(invokeZeroArg(getValueMethod, parameter, GET_VALUE), fallback);
        }
    }

    /** Pre-bound parameter setter and bounds for zero-reflection per-frame input excitation. */
    private static final class DrivenInputBinding {
        private final Object parameter;
        private final float min;
        private final float max;
        private final float defaultValue;
        private final Method setValueMethod;

        private DrivenInputBinding(
                final Object parameter,
                final float min,
                final float max,
                final float defaultValue,
                final Method setValueMethod) {
            this.parameter = parameter;
            this.min = min;
            this.max = max;
            this.defaultValue = defaultValue;
            this.setValueMethod = setValueMethod;
        }

        static DrivenInputBinding resolve(final Object parameter) {
            if (parameter == null) {
                return null;
            }
            final Object parameterSource = invoke(parameter, GET_SOURCE);
            final float min = readFloat(invoke(parameterSource, GET_MIN_VALUE), RESET_PEAK);
            final float max = readFloat(invoke(parameterSource, GET_MAX_VALUE), RESET_PEAK);
            final float def = readFloat(invoke(parameterSource, GET_DEFAULT_VALUE), min);
            final Method setter = resolveFloatSetter(parameter, SET_VALUE);
            return new DrivenInputBinding(parameter, min, max, def, setter);
        }

        void applyNormalized(final float normalizedUnit, final float amplitude) {
            final float raw = normalizedUnit >= 0.0F
                    ? defaultValue + normalizedUnit * (max - defaultValue) * amplitude
                    : defaultValue + normalizedUnit * (defaultValue - min) * amplitude;
            final float clamped = Math.max(min, Math.min(max, raw));
            invokeFloatSetter(setValueMethod, parameter, SET_VALUE, clamped);
        }
    }

    /** Pre-bound neutral parameter reset entry cached once per audit. */
    private static final class NeutralParameterBinding {
        private final Object parameter;
        private final float defaultValue;
        private final Method setValueMethod;

        private NeutralParameterBinding(final Object parameter, final float defaultValue, final Method setValueMethod) {
            this.parameter = parameter;
            this.defaultValue = defaultValue;
            this.setValueMethod = setValueMethod;
        }

        void reset() {
            invokeFloatSetter(setValueMethod, parameter, SET_VALUE, defaultValue);
        }
    }

    /** Pre-resolved root/tip vertex references and cached coordinate getters for release response. */
    private static final class VertexPairReader {
        private final Object rootVertex;
        private final Object tipVertex;
        private final Method getPositionMethod;
        private Method getXMethod;
        private Method getYMethod;

        private VertexPairReader(final Object rootVertex, final Object tipVertex, final Method getPositionMethod) {
            this.rootVertex = rootVertex;
            this.tipVertex = tipVertex;
            this.getPositionMethod = getPositionMethod;
        }

        static VertexPairReader resolve(final Object nativeGroup) {
            final List<?> vertices = asList(invoke(nativeGroup, GET_VERTICES));
            if (vertices.isEmpty()) {
                return new VertexPairReader(null, null, null);
            }
            final Object root = vertices.get(Math.min(1, vertices.size() - 1));
            final Object tip = vertices.get(vertices.size() - 1);
            final Object sample = root != null ? root : tip;
            final Method getPos = sample == null ? null : resolveZeroArgMethod(sample, GET_POSITION);
            return new VertexPairReader(root, tip, getPos);
        }

        void readRest(final float[] restRoot, final float[] restTip) {
            readPair(rootVertex, restRoot);
            readPair(tipVertex, restTip);
        }

        void readFrame(
                final float[] rootX, final float[] rootY, final float[] tipX, final float[] tipY, final int frame) {
            readSingleInto(rootVertex, rootX, rootY, frame);
            readSingleInto(tipVertex, tipX, tipY, frame);
        }

        private void readPair(final Object vertex, final float[] out) {
            if (vertex == null || getPositionMethod == null) {
                out[0] = 0.0F;
                out[1] = 0.0F;
                return;
            }
            final Object pos = invokeZeroArg(getPositionMethod, vertex, GET_POSITION);
            if (pos == null) {
                out[0] = 0.0F;
                out[1] = 0.0F;
                return;
            }
            ensureXYMethods(pos);
            out[0] = readFloat(invokeZeroArg(getXMethod, pos, GET_X), RESET_PEAK);
            out[1] = readFloat(invokeZeroArg(getYMethod, pos, GET_Y), RESET_PEAK);
        }

        private void readSingleInto(final Object vertex, final float[] xs, final float[] ys, final int frame) {
            if (vertex == null || getPositionMethod == null) {
                xs[frame] = 0.0F;
                ys[frame] = 0.0F;
                return;
            }
            final Object pos = invokeZeroArg(getPositionMethod, vertex, GET_POSITION);
            if (pos == null) {
                xs[frame] = 0.0F;
                ys[frame] = 0.0F;
                return;
            }
            ensureXYMethods(pos);
            xs[frame] = readFloat(invokeZeroArg(getXMethod, pos, GET_X), RESET_PEAK);
            ys[frame] = readFloat(invokeZeroArg(getYMethod, pos, GET_Y), RESET_PEAK);
        }

        private void ensureXYMethods(final Object pos) {
            if (getXMethod == null || getXMethod.getDeclaringClass() != pos.getClass()) {
                getXMethod = resolveZeroArgMethod(pos, GET_X);
            }
            if (getYMethod == null || getYMethod.getDeclaringClass() != pos.getClass()) {
                getYMethod = resolveZeroArgMethod(pos, GET_Y);
            }
        }
    }

    /** Pre-parsed transient excitation waveform avoiding per-frame String parsing. */
    private static final class TransientWaveform {
        private enum Kind {
            SWEEP,
            GAZE,
            BLINK,
            NOD,
            DEFAULT_SINE
        }

        private final Kind kind;
        private final double frequencyHz;

        private TransientWaveform(final Kind kind, final double frequencyHz) {
            this.kind = kind;
            this.frequencyHz = frequencyHz;
        }

        static TransientWaveform parse(final String scenario) {
            final String normalized = scenario.toLowerCase(Locale.ROOT);
            if (normalized.startsWith("sweep_")) {
                final String freqText = normalized.substring("sweep_".length()).replace("hz", "");
                return new TransientWaveform(Kind.SWEEP, Double.parseDouble(freqText));
            }
            return switch (normalized) {
                case "gaze" -> new TransientWaveform(Kind.GAZE, 0.0);
                case "blink" -> new TransientWaveform(Kind.BLINK, 0.0);
                case "nod" -> new TransientWaveform(Kind.NOD, NOD_FREQUENCY_HZ);
                default -> new TransientWaveform(Kind.DEFAULT_SINE, 1.0);
            };
        }

        float sample(final int frame, final int excitationFrames) {
            final double t = (double) frame / (double) TRANSIENT_FPS;
            return switch (kind) {
                case SWEEP -> (float) Math.sin(2.0 * Math.PI * frequencyHz * t);
                case GAZE -> {
                    final int phase = (frame / GAZE_PHASE_FRAMES) % GAZE_PHASE_COUNT;
                    yield switch (phase) {
                        case 0 -> GAZE_HIGH;
                        case 1 -> GAZE_LOW;
                        case 2 -> GAZE_MID;
                        default -> 0.0F;
                    };
                }
                case BLINK -> {
                    final int cycle = frame % BLINK_CYCLE_FRAMES;
                    if (cycle < BLINK_ACTIVE_FRAMES) {
                        yield (float) -Math.sin(Math.PI * (double) cycle / BLINK_DENOMINATOR);
                    }
                    yield 0.0F;
                }
                case NOD -> {
                    final double envelope = frame < excitationFrames - NOD_TAIL_FRAMES ? 1.0 : 0.0;
                    yield (float) (envelope * Math.sin(2.0 * Math.PI * frequencyHz * t));
                }
                case DEFAULT_SINE -> (float) Math.sin(2.0 * Math.PI * t);
            };
        }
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
        private float[][] traces;
        private float[] frameSampleBuffer;
        private int frameCursor;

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
                    true, TRANSIENT_FPS, totalSteps, violations.isEmpty(), violations, channelMetrics, releaseMetrics);
        }
    }

    private static List<String> resolveScenarios(final PhysicsSimulatorService.TransientSimulationRequest request) {
        if (!request.scenarios().isEmpty()) {
            return request.scenarios();
        }
        return PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE.equals(request.mode())
                ? DEFAULT_RELEASE_SCENARIOS
                : DEFAULT_TRANSIENT_SCENARIOS;
    }

    private static NeutralParameterBinding[] resolveNeutralParameters(final List<?> modelParameters) {
        final List<NeutralParameterBinding> bindings = new ArrayList<>(modelParameters.size());
        for (final Object parameter : modelParameters) {
            if (parameter == null) {
                continue;
            }
            final Object parameterSource = invoke(parameter, GET_SOURCE);
            final float defaultValue = readFloat(invoke(parameterSource, GET_DEFAULT_VALUE), RESET_PEAK);
            final Method setter = resolveFloatSetter(parameter, SET_VALUE);
            bindings.add(new NeutralParameterBinding(parameter, defaultValue, setter));
        }
        return bindings.toArray(new NeutralParameterBinding[0]);
    }

    private static DrivenInputBinding[] resolveDrivenInputs(final List<Object> parameters) {
        final List<DrivenInputBinding> bindings = new ArrayList<>(parameters.size());
        for (final Object param : parameters) {
            final DrivenInputBinding binding = DrivenInputBinding.resolve(param);
            if (binding != null) {
                bindings.add(binding);
            }
        }
        return bindings.toArray(new DrivenInputBinding[0]);
    }

    static OutputChannelBinding[] resolveOutputChannelBindings(
            final Object nativeGroup, final Map<String, Object> parametersByGuid) {
        final List<OutputChannelBinding> channels = new ArrayList<>();
        for (final Object output : asList(invoke(nativeGroup, GET_OUTPUTS))) {
            if (output == null) {
                continue;
            }
            final Object destination = invoke(output, GET_DESTINATION);
            final Object parameter = parametersByGuid.get(NativePhysicsSimulatorBridge.guidValue(destination));
            final Object rawIdKey = parameter == null ? null : invoke(parameter, GET_ID);
            final String paramId = NativePhysicsSimulationEngine.parameterIdOf(destination, parameter);
            float min = -1.0F;
            float max = 1.0F;
            float def = 0.0F;
            float maxAbs = 1.0F;
            Method getValueMethod = null;
            if (parameter != null) {
                final Object paramSource = invoke(parameter, GET_SOURCE);
                min = readFloat(invoke(paramSource, GET_MIN_VALUE), -1.0F);
                max = readFloat(invoke(paramSource, GET_MAX_VALUE), 1.0F);
                def = readFloat(invoke(paramSource, GET_DEFAULT_VALUE), 0.0F);
                maxAbs = NativePhysicsSimulationEngine.parameterMaxAbs(parameter);
                getValueMethod = resolveZeroArgMethod(parameter, GET_VALUE);
            }
            channels.add(new OutputChannelBinding(
                    output,
                    parameter,
                    rawIdKey,
                    paramId,
                    readInt(invoke(output, GET_VERTEX_INDEX), 0),
                    typeNameOf(invoke(output, GET_OUTPUT_TYPE)),
                    readFloat(invoke(output, GET_OUTPUT_WEIGHT), 0.0F),
                    effectiveScaleOf(output),
                    min,
                    max,
                    def,
                    maxAbs,
                    getValueMethod));
        }
        return channels.toArray(new OutputChannelBinding[0]);
    }

    private static float releaseExcitationSample(
            final int frame, final int rampFrames, final int holdFrames, final float directionSign) {
        if (frame < rampFrames) {
            if (rampFrames == 1) {
                return directionSign;
            }
            final double phase = (double) (frame + 1) / (double) rampFrames;
            return (float) (directionSign * 0.5 * (1.0 - Math.cos(Math.PI * phase)));
        }
        if (frame < rampFrames + holdFrames) {
            return directionSign;
        }
        return 0.0F;
    }

    private static int parseReleaseRampFrames(final String scenario) {
        final String normalized = scenario.toLowerCase(Locale.ROOT);
        if (normalized.contains("30f") || "30".equals(normalized)) {
            return RAMP_30F;
        }
        if (normalized.contains("15f") || "15".equals(normalized)) {
            return RAMP_15F;
        }
        if (normalized.contains("1f") || "1".equals(normalized)) {
            return RAMP_1F;
        }
        throw new IllegalArgumentException("Unsupported release scenario: " + scenario);
    }

    private static PhysicsSimulatorService.TransientChannelMetric computeTransientChannelMetric(
            final String scenario,
            final String groupId,
            final OutputChannelBinding meta,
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
            final float[] posRestRoot,
            final float[] posRestTip,
            final float[] posRootX,
            final float[] posRootY,
            final float[] posTipX,
            final float[] posTipY,
            final float[] negRestRoot,
            final float[] negRestTip,
            final float[] negRootX,
            final float[] negRootY,
            final float[] negTipX,
            final float[] negTipY,
            final int releaseStartFrame,
            final int decayFrames,
            final PhysicsSimulatorService.TransientSimulationRequest request) {
        final float maxRootStep = Math.max(maxStep(posRootX, posRootY), maxStep(negRootX, negRootY));
        final float maxTipStep = Math.max(maxStep(posTipX, posTipY), maxStep(negTipX, negTipY));
        final int len = Math.min(posTipX.length, negTipX.length);
        float mirroredTipSpan = 0.0F;
        float halfMirrorError = 0.0F;
        final float[] posDisp = new float[len];
        final float[] negDisp = new float[len];
        float maxTipDisp = 0.0F;
        for (int i = 0; i < len; i++) {
            final float pdx = posTipX[i] - posRestTip[0];
            final float pdy = posTipY[i] - posRestTip[1];
            final float ndx = negTipX[i] - negRestTip[0];
            final float ndy = negTipY[i] - negRestTip[1];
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
        final float settleBand = Math.max(SETTLE_RATIO_BAND * maxTipDisp, RELEASE_SETTLE_FLOOR);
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

    private static Method resolveZeroArgMethod(final Object receiver, final String methodName) {
        final Class<?> owner = receiver.getClass();
        try {
            final Method method = MethodHandleCache.method(owner, methodName);
            return HostHandleBinder.open(method);
        } catch (NoSuchMethodException missing) {
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + owner.getSimpleName() + "." + methodName, missing);
        }
    }

    private static Object invokeZeroArg(final Method method, final Object receiver, final String methodName) {
        try {
            return HostHandleBinder.invokeMethod(method, receiver);
        } catch (IllegalAccessException failure) {
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + receiver.getClass().getSimpleName() + "." + methodName,
                    failure);
        } catch (InvocationTargetException failure) {
            throw NativePhysicsSimulatorBridge.unwrap(methodName, failure);
        }
    }

    private static Method resolveFloatSetter(final Object receiver, final String methodName) {
        final Class<?> owner = receiver.getClass();
        try {
            final Method method = MethodHandleCache.method(owner, methodName, float.class);
            return HostHandleBinder.open(method);
        } catch (NoSuchMethodException ignored) {
            final Object[] probe = {Float.valueOf(0.0F)};
            for (final Method candidate : MethodHandleCache.overloads(owner, methodName, 1)) {
                if (NativePhysicsSimulatorBridge.isAssignable(candidate.getParameterTypes(), probe)) {
                    return HostHandleBinder.open(candidate);
                }
            }
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + owner.getSimpleName() + "." + methodName);
        }
    }

    private static void invokeFloatSetter(
            final Method method, final Object receiver, final String methodName, final float value) {
        try {
            HostHandleBinder.invokeMethod(method, receiver, Float.valueOf(value));
        } catch (IllegalAccessException failure) {
            throw new UnsupportedOperationException(
                    "Cubism physics method unavailable: " + receiver.getClass().getSimpleName() + "." + methodName,
                    failure);
        } catch (InvocationTargetException failure) {
            throw NativePhysicsSimulatorBridge.unwrap(methodName, failure);
        }
    }
}
