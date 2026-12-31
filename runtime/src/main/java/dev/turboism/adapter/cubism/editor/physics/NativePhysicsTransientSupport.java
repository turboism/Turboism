package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.DEFAULT_RELEASE_SCENARIOS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.DEFAULT_TRANSIENT_SCENARIOS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.FIT_EPSILON;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_DEFAULT_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_MAX_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_MIN_VALUE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_OUTPUT_TYPE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.GET_OUTPUT_WEIGHT;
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
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.TRANSIENT_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulationEngine.TWO_SECONDS_FRAMES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_DESTINATION;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_ID;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_OUTPUTS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_VERTICES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.effectiveScaleOf;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readFloat;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.readInt;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.typeNameOf;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Package-private bindings, waveforms, and metric computations shared by
 * {@link NativePhysicsTransientAuditor} and {@link NativePhysicsSimulationEngine}.
 */
final class NativePhysicsTransientSupport {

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

    private NativePhysicsTransientSupport() {}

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

        Object output() {
            return output;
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
    static final class DrivenInputBinding {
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
    static final class NeutralParameterBinding {
        private final Object parameter;
        private final float defaultValue;
        private final Method setValueMethod;

        NeutralParameterBinding(final Object parameter, final float defaultValue, final Method setValueMethod) {
            this.parameter = parameter;
            this.defaultValue = defaultValue;
            this.setValueMethod = setValueMethod;
        }

        void reset() {
            invokeFloatSetter(setValueMethod, parameter, SET_VALUE, defaultValue);
        }
    }

    /** Pre-resolved root/tip vertex references and cached coordinate getters for release response. */
    static final class VertexPairReader {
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
    static final class TransientWaveform {
        private enum Kind {
            SWEEP,
            GAZE,
            BLINK,
            NOD,
            STEP_HOLD,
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
                case "step_hold" -> new TransientWaveform(Kind.STEP_HOLD, 0.0);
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
                case STEP_HOLD -> 1.0F;
                case DEFAULT_SINE -> (float) Math.sin(2.0 * Math.PI * t);
            };
        }
    }

    static List<String> resolveScenarios(final PhysicsSimulatorService.TransientSimulationRequest request) {
        if (!request.scenarios().isEmpty()) {
            return request.scenarios();
        }
        return PhysicsSimulatorService.TransientSimulationRequest.MODE_RELEASE_RESPONSE.equals(request.mode())
                ? DEFAULT_RELEASE_SCENARIOS
                : DEFAULT_TRANSIENT_SCENARIOS;
    }

    static NeutralParameterBinding[] resolveNeutralParameters(final List<?> modelParameters) {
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

    static DrivenInputBinding[] resolveDrivenInputs(final List<Object> parameters) {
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

    static float releaseExcitationSample(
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

    static int parseReleaseRampFrames(final String scenario) {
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

    static PhysicsSimulatorService.TransientChannelMetric computeTransientChannelMetric(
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
        final float unclampedPeakAbs = resolveUnclampedPeakAbs(meta.output(), peakAbs);
        final float reach = unclampedPeakAbs / denominator;
        final List<Float> sampled =
                request.includeTrace() ? downsample(trace, request.traceSampleInterval()) : List.of();
        final List<Float> normalizedSampled = request.includeTrace()
                ? downsampleNormalized(trace, restValue, denominator, request.traceSampleInterval())
                : List.of();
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
                sampled,
                reach,
                normalizedSampled);
    }

    private static float resolveUnclampedPeakAbs(final Object output, final float tracePeakAbs) {
        if (output == null) {
            return tracePeakAbs;
        }
        float peak = tracePeakAbs;
        final float belowMin = tryReadPeak(output, "getValueBelowMinimum");
        final float aboveMax = tryReadPeak(output, "getValueExceededMaximum");
        peak = Math.max(peak, Math.abs(belowMin));
        peak = Math.max(peak, Math.abs(aboveMax));
        return peak;
    }

    private static float tryReadPeak(final Object output, final String getter) {
        try {
            final float value = readFloat(invoke(output, getter), 0.0F);
            return Float.isFinite(value) ? value : 0.0F;
        } catch (RuntimeException | LinkageError ignored) {
            return 0.0F;
        }
    }

    private static List<Float> downsampleNormalized(
            final float[] trace, final float restValue, final float denominator, final int stride) {
        final List<Float> result = new ArrayList<>((trace.length + stride - 1) / stride);
        for (int i = 0; i < trace.length; i += stride) {
            final float normalized = (trace[i] - restValue) / denominator;
            result.add(Float.valueOf(Float.isFinite(normalized) ? normalized : 0.0F));
        }
        return List.copyOf(result);
    }

    static PhysicsSimulatorService.ReleaseResponseMetric computeReleaseResponseMetric(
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

    static List<Float> downsample(final float[] trace, final int stride) {
        final List<Float> result = new ArrayList<>((trace.length + stride - 1) / stride);
        for (int i = 0; i < trace.length; i += stride) {
            result.add(Float.valueOf(trace[i]));
        }
        return List.copyOf(result);
    }

    static Method resolveZeroArgMethod(final Object receiver, final String methodName) {
        return NativePhysicsSimulatorBridge.resolveZeroArgMethod(receiver, methodName);
    }

    static Object invokeZeroArg(final Method method, final Object receiver, final String methodName) {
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

    static Method resolveFloatSetter(final Object receiver, final String methodName) {
        return NativePhysicsSimulatorBridge.resolveFloatSetter(receiver, methodName);
    }

    static void invokeFloatSetter(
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
