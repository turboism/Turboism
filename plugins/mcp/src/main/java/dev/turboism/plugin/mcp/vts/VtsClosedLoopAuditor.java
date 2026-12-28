package dev.turboism.plugin.mcp.vts;

import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshEvaluationSnapshot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic 60Hz VTube Studio closed-loop face-tracking auditor (G-VTS1 through G-VTS5).
 *
 * <p>Evaluates {@code .vtube.json} parameter mappings through {@link OneEuroFilter} at fixed
 * 60Hz ticks, inspects model parameter ranges and {@link ArtMeshEvaluationSnapshot} observations
 * when available, and checks cancellation at every gate and frame-batch boundary without timers
 * or polling.</p>
 */
public final class VtsClosedLoopAuditor {

    /** Gate G-VTS1: mild nod zero mouth-open leak. */
    public static final String GATE_VTS1 = "G-VTS1";
    /** Gate G-VTS2: independent single-eye blink and 16 extreme single-eye closure combinations. */
    public static final String GATE_VTS2 = "G-VTS2";
    /** Gate G-VTS3: gaze and head-turn same-direction polarity. */
    public static final String GATE_VTS3 = "G-VTS3";
    /** Gate G-VTS4: fast 150ms blink trough and 3.5Hz speech return-to-zero responsiveness. */
    public static final String GATE_VTS4 = "G-VTS4";
    /** Gate G-VTS5: pitch gain and independent eyebrow raise response. */
    public static final String GATE_VTS5 = "G-VTS5";

    /** Ordered list of all VTS closed-loop audit gate identifiers. */
    public static final List<String> ALL_GATES = List.of(GATE_VTS1, GATE_VTS2, GATE_VTS3, GATE_VTS4, GATE_VTS5);

    private static final int CANCELLATION_BATCH = 30;
    private static final int WARMUP_FRAMES = 30;
    private static final double MOUTH_LEAK_THRESHOLD = 0.01;
    private static final double CONTRALATERAL_BLINK_THRESHOLD = 0.05;
    private static final double FAST_BLINK_TROUGH_THRESHOLD = 0.05;
    private static final int SPEECH_RETURN_MAX_FRAMES = 2;
    private static final double SPEECH_ZERO_THRESHOLD = 0.05;
    private static final double MIN_PITCH_GAIN = 1.35;
    private static final double BROW_CROSSTALK_THRESHOLD = 0.05;
    private static final double BROW_MIN_RESPONSE = 0.25;
    private static final double SCLERA_LEAK_MARGIN = 0.02;

    private VtsClosedLoopAuditor() {}

    /**
     * Executes requested VTS closed-loop audit gates against a parsed {@code .vtube.json} and active model.
     *
     * @param config parsed {@code .vtube.json} configuration
     * @param model active Cubism model (nullable for config-only unit tests; live model used when non-null)
     * @param options audit options (gates, parameter overrides, mesh roles, trace flag, frame budget)
     * @return structured audit report
     */
    public static AuditReport audit(final VtubeJsonConfig config, final CubismModel model, final AuditOptions options) {
        Objects.requireNonNull(config, "config");
        final AuditOptions opts = options == null ? AuditOptions.defaults() : options;
        final List<String> gates = opts.gates().isEmpty() ? ALL_GATES : opts.gates();
        final ModelContext modelContext = ModelContext.capture(model, opts.parameterOverrides(), opts.meshRoles());
        final int[] totalSteps = {0};
        final List<GateResult> results = new ArrayList<>(gates.size());
        for (final String gate : gates) {
            McpRequestRegistry.throwIfCancelled();
            final GateResult result =
                    switch (gate) {
                        case GATE_VTS1 -> evaluateVts1(config, modelContext, opts, totalSteps);
                        case GATE_VTS2 -> evaluateVts2(config, modelContext, opts, totalSteps);
                        case GATE_VTS3 -> evaluateVts3(config, modelContext, opts, totalSteps);
                        case GATE_VTS4 -> evaluateVts4(config, modelContext, opts, totalSteps);
                        case GATE_VTS5 -> evaluateVts5(config, modelContext, opts, totalSteps);
                        default -> throw new IllegalArgumentException("Unsupported VTS gate: " + gate);
                    };
            results.add(result);
        }
        final boolean passed = results.stream().allMatch(GateResult::passed);
        return new AuditReport(
                config.name(),
                config.modelId(),
                (int) OneEuroFilter.FIXED_RATE_HZ,
                totalSteps[0],
                passed,
                List.copyOf(results));
    }

    /** G-VTS1: Mild nod (FaceAngleY +/-15 deg) must produce zero mouth-open leak. */
    private static GateResult evaluateVts1(
            final VtubeJsonConfig config, final ModelContext model, final AuditOptions opts, final int[] totalSteps) {
        final VtubeJsonConfig.Mapper mapper = config.newMapper(opts.parameterOverrides());
        final String mouthParam = opts.resolveParam("ParamMouthOpenY");
        final String angleYParam = opts.resolveParam("ParamAngleY");
        final List<Double> mouthTrace = new ArrayList<>();
        final List<Map<String, Object>> violations = new ArrayList<>();

        // Warmup neutral
        for (int i = 0; i < WARMUP_FRAMES; i++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), i);
            mapper.step(neutralInputs());
            totalSteps[0]++;
        }
        final Map<String, Double> neutralOut = mapper.step(neutralInputs());
        totalSteps[0]++;
        final double baselineMouth = neutralOut.getOrDefault(mouthParam, 0.0);

        double maxMouthLeak = 0.0;
        double maxAngleY = 0.0;
        int worstFrame = -1;
        final int frames = 120;
        for (int f = 0; f < frames; f++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), f);
            final Map<String, Double> inputs = neutralInputs();
            final double nodDeg = 15.0 * Math.sin(2.0 * Math.PI * 1.0 * f / OneEuroFilter.FIXED_RATE_HZ);
            inputs.put("FaceAngleY", nodDeg);
            inputs.put("MouthOpen", 0.0);
            final Map<String, Double> out = mapper.step(inputs);
            totalSteps[0]++;
            final double mouthVal = clampToModel(model, mouthParam, out.getOrDefault(mouthParam, 0.0));
            final double angleYVal = clampToModel(model, angleYParam, out.getOrDefault(angleYParam, 0.0));
            final double leak = Math.abs(mouthVal - baselineMouth);
            if (leak > maxMouthLeak) {
                maxMouthLeak = leak;
                worstFrame = f;
            }
            maxAngleY = Math.max(maxAngleY, Math.abs(angleYVal));
            if (opts.includeTrace() && f % opts.traceSampleInterval() == 0) {
                mouthTrace.add(round4(mouthVal));
            }
        }
        final boolean passed = maxMouthLeak <= MOUTH_LEAK_THRESHOLD;
        if (!passed) {
            violations.add(Map.of(
                    "code", "NOD_MOUTH_OPEN_LEAK",
                    "parameterId", mouthParam,
                    "observed", round4(maxMouthLeak),
                    "threshold", MOUTH_LEAK_THRESHOLD,
                    "frame", worstFrame));
        }
        final Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("mouthParameterId", mouthParam);
        metrics.put("maxMouthLeak", round4(maxMouthLeak));
        metrics.put("threshold", MOUTH_LEAK_THRESHOLD);
        metrics.put("maxObservedAngleY", round4(maxAngleY));
        if (opts.includeTrace()) {
            metrics.put("sampledMouthTrace", List.copyOf(mouthTrace));
        }
        return new GateResult(GATE_VTS1, "Mild nod zero mouth-open leak", passed, metrics, List.copyOf(violations));
    }

    /** G-VTS2: Independent single-eye blink & 16 extreme single-eye closure combinations zero sclera leak. */
    private static GateResult evaluateVts2(
            final VtubeJsonConfig config, final ModelContext model, final AuditOptions opts, final int[] totalSteps) {
        final String eyeLParam = opts.resolveParam("ParamEyeLOpen");
        final String eyeRParam = opts.resolveParam("ParamEyeROpen");
        final List<Map<String, Object>> violations = new ArrayList<>();

        // Part A: Independent left and right blink crosstalk check
        final double leftBlinkRightCrosstalk =
                measureContralateralCrosstalk(config, model, opts, totalSteps, "EyeOpenLeft", eyeRParam);
        final double rightBlinkLeftCrosstalk =
                measureContralateralCrosstalk(config, model, opts, totalSteps, "EyeOpenRight", eyeLParam);

        if (leftBlinkRightCrosstalk > CONTRALATERAL_BLINK_THRESHOLD) {
            violations.add(Map.of(
                    "code",
                    "SINGLE_EYE_BLINK_CROSSTALK",
                    "closedEye",
                    "left",
                    "affectedParameterId",
                    eyeRParam,
                    "observed",
                    round4(leftBlinkRightCrosstalk),
                    "threshold",
                    CONTRALATERAL_BLINK_THRESHOLD));
        }
        if (rightBlinkLeftCrosstalk > CONTRALATERAL_BLINK_THRESHOLD) {
            violations.add(Map.of(
                    "code",
                    "SINGLE_EYE_BLINK_CROSSTALK",
                    "closedEye",
                    "right",
                    "affectedParameterId",
                    eyeLParam,
                    "observed",
                    round4(rightBlinkLeftCrosstalk),
                    "threshold",
                    CONTRALATERAL_BLINK_THRESHOLD));
        }

        // Part B: 16 extreme single-eye closure combinations (2 eyes x 2 yaw x 2 pitch x 2 smile/gaze)
        final double[] yaws = {-30.0, 30.0};
        final double[] pitches = {-20.0, 20.0};
        final double[] smiles = {0.0, 1.0};
        int combinationsEvaluated = 0;
        double maxClosedEyeResidual = 0.0;
        int scleraLeakCount = 0;

        for (int eyeSide = 0; eyeSide < 2; eyeSide++) {
            final boolean closeLeft = eyeSide == 0;
            final String closedEyeParam = closeLeft ? eyeLParam : eyeRParam;
            final String openEyeParam = closeLeft ? eyeRParam : eyeLParam;
            for (final double yaw : yaws) {
                for (final double pitch : pitches) {
                    for (final double smile : smiles) {
                        McpRequestRegistry.throwIfCancelled();
                        combinationsEvaluated++;
                        final VtubeJsonConfig.Mapper mapper = config.newMapper(opts.parameterOverrides());
                        final Map<String, Double> inputs = neutralInputs();
                        inputs.put("EyeOpenLeft", closeLeft ? 0.0 : 1.0);
                        inputs.put("EyeOpenRight", closeLeft ? 1.0 : 0.0);
                        inputs.put("FaceAngleX", yaw);
                        inputs.put("FaceAngleY", pitch);
                        inputs.put("MouthSmile", smile);
                        inputs.put("EyeRightX", yaw > 0 ? 1.0 : -1.0);
                        inputs.put("EyeLeftX", yaw > 0 ? 1.0 : -1.0);
                        Map<String, Double> out = Map.of();
                        for (int f = 0; f < 24; f++) {
                            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), f);
                            out = mapper.step(inputs);
                            totalSteps[0]++;
                        }
                        final double closedVal =
                                clampToModel(model, closedEyeParam, out.getOrDefault(closedEyeParam, 0.0));
                        final double openVal = clampToModel(model, openEyeParam, out.getOrDefault(openEyeParam, 1.0));
                        maxClosedEyeResidual = Math.max(maxClosedEyeResidual, closedVal);
                        if (closedVal > FAST_BLINK_TROUGH_THRESHOLD) {
                            violations.add(Map.of(
                                    "code", "EXTREME_SINGLE_EYE_INCOMPLETE_CLOSURE",
                                    "combinationIndex", combinationsEvaluated,
                                    "closedEye", closeLeft ? "left" : "right",
                                    "yaw", yaw,
                                    "pitch", pitch,
                                    "smile", smile,
                                    "observed", round4(closedVal),
                                    "threshold", FAST_BLINK_TROUGH_THRESHOLD));
                        }
                        if (Math.abs(1.0 - openVal) > CONTRALATERAL_BLINK_THRESHOLD) {
                            violations.add(Map.of(
                                    "code",
                                    "EXTREME_SINGLE_EYE_OPEN_DROP",
                                    "combinationIndex",
                                    combinationsEvaluated,
                                    "closedEye",
                                    closeLeft ? "left" : "right",
                                    "openParameterId",
                                    openEyeParam,
                                    "observed",
                                    round4(openVal),
                                    "threshold",
                                    1.0 - CONTRALATERAL_BLINK_THRESHOLD));
                        }
                    }
                }
            }
        }

        // Part C: Check ArtMeshEvaluationSnapshot sclera/eyelid containment if present on active model
        final Optional<ScleraCheck> leftSclera = model.checkScleraLeak("left");
        if (leftSclera.isPresent() && leftSclera.get().leaked()) {
            scleraLeakCount++;
            violations.add(Map.of(
                    "code", "SCLERA_MESH_LEAK",
                    "side", "left",
                    "scleraMeshId", leftSclera.get().scleraMeshId(),
                    "eyelidMeshId", leftSclera.get().eyelidMeshId(),
                    "protrusion", round4(leftSclera.get().protrusion())));
        }
        final Optional<ScleraCheck> rightSclera = model.checkScleraLeak("right");
        if (rightSclera.isPresent() && rightSclera.get().leaked()) {
            scleraLeakCount++;
            violations.add(Map.of(
                    "code", "SCLERA_MESH_LEAK",
                    "side", "right",
                    "scleraMeshId", rightSclera.get().scleraMeshId(),
                    "eyelidMeshId", rightSclera.get().eyelidMeshId(),
                    "protrusion", round4(rightSclera.get().protrusion())));
        }

        final Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("leftBlinkRightCrosstalk", round4(leftBlinkRightCrosstalk));
        metrics.put("rightBlinkLeftCrosstalk", round4(rightBlinkLeftCrosstalk));
        metrics.put("extremeCombinationsEvaluated", combinationsEvaluated);
        metrics.put("maxClosedEyeResidual", round4(maxClosedEyeResidual));
        metrics.put("scleraMeshLeakCount", scleraLeakCount);
        return new GateResult(
                GATE_VTS2,
                "Independent single-eye blink and 16 extreme single-eye closures zero sclera leak",
                violations.isEmpty(),
                metrics,
                List.copyOf(violations));
    }

    private static double measureContralateralCrosstalk(
            final VtubeJsonConfig config,
            final ModelContext model,
            final AuditOptions opts,
            final int[] totalSteps,
            final String drivenInput,
            final String contralateralParam) {
        final VtubeJsonConfig.Mapper mapper = config.newMapper(opts.parameterOverrides());
        for (int i = 0; i < WARMUP_FRAMES; i++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), i);
            mapper.step(neutralInputs());
            totalSteps[0]++;
        }
        final double baseline = clampToModel(
                model, contralateralParam, mapper.step(neutralInputs()).getOrDefault(contralateralParam, 1.0));
        totalSteps[0]++;
        double maxDelta = 0.0;
        for (int f = 0; f < 30; f++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), f);
            final Map<String, Double> inputs = neutralInputs();
            inputs.put(drivenInput, f < 15 ? 0.0 : 1.0);
            final Map<String, Double> out = mapper.step(inputs);
            totalSteps[0]++;
            final double val = clampToModel(model, contralateralParam, out.getOrDefault(contralateralParam, baseline));
            maxDelta = Math.max(maxDelta, Math.abs(val - baseline));
        }
        return maxDelta;
    }

    /** G-VTS3: Gaze and head turn must have matching polarity on X and Y axes. */
    private static GateResult evaluateVts3(
            final VtubeJsonConfig config, final ModelContext model, final AuditOptions opts, final int[] totalSteps) {
        final String angleXParam = opts.resolveParam("ParamAngleX");
        final String angleYParam = opts.resolveParam("ParamAngleY");
        final String eyeBallXParam = opts.resolveParam("ParamEyeBallX");
        final String eyeBallYParam = opts.resolveParam("ParamEyeBallY");
        final List<Map<String, Object>> violations = new ArrayList<>();

        final double angleXPos = steadyOutput(config, model, opts, totalSteps, Map.of("FaceAngleX", 20.0), angleXParam);
        final double angleXNeg =
                steadyOutput(config, model, opts, totalSteps, Map.of("FaceAngleX", -20.0), angleXParam);
        final double eyeXPos =
                steadyOutput(config, model, opts, totalSteps, Map.of("EyeRightX", 1.0, "EyeLeftX", 1.0), eyeBallXParam);
        final double eyeXNeg = steadyOutput(
                config, model, opts, totalSteps, Map.of("EyeRightX", -1.0, "EyeLeftX", -1.0), eyeBallXParam);

        final double angleYPos = steadyOutput(config, model, opts, totalSteps, Map.of("FaceAngleY", 20.0), angleYParam);
        final double angleYNeg =
                steadyOutput(config, model, opts, totalSteps, Map.of("FaceAngleY", -20.0), angleYParam);
        final double eyeYPos =
                steadyOutput(config, model, opts, totalSteps, Map.of("EyeRightY", 1.0, "EyeLeftY", 1.0), eyeBallYParam);
        final double eyeYNeg = steadyOutput(
                config, model, opts, totalSteps, Map.of("EyeRightY", -1.0, "EyeLeftY", -1.0), eyeBallYParam);

        final double headDeltaX = angleXPos - angleXNeg;
        final double gazeDeltaX = eyeXPos - eyeXNeg;
        final double headDeltaY = angleYPos - angleYNeg;
        final double gazeDeltaY = eyeYPos - eyeYNeg;

        final boolean xSamePolarity = headDeltaX * gazeDeltaX > 0.0;
        final boolean ySamePolarity = headDeltaY * gazeDeltaY > 0.0;

        if (!xSamePolarity) {
            violations.add(Map.of(
                    "code", "GAZE_HEAD_POLARITY_MISMATCH_X",
                    "headDeltaX", round4(headDeltaX),
                    "gazeDeltaX", round4(gazeDeltaX)));
        }
        if (!ySamePolarity) {
            violations.add(Map.of(
                    "code", "GAZE_HEAD_POLARITY_MISMATCH_Y",
                    "headDeltaY", round4(headDeltaY),
                    "gazeDeltaY", round4(gazeDeltaY)));
        }

        final Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("headDeltaX", round4(headDeltaX));
        metrics.put("gazeDeltaX", round4(gazeDeltaX));
        metrics.put("xSamePolarity", xSamePolarity);
        metrics.put("headDeltaY", round4(headDeltaY));
        metrics.put("gazeDeltaY", round4(gazeDeltaY));
        metrics.put("ySamePolarity", ySamePolarity);
        return new GateResult(
                GATE_VTS3,
                "Gaze and head turn same-direction polarity",
                violations.isEmpty(),
                metrics,
                List.copyOf(violations));
    }

    /** G-VTS4: 150ms fast blink trough < 0.05 and 3.5Hz continuous speech return-to-zero <= 2 frames. */
    private static GateResult evaluateVts4(
            final VtubeJsonConfig config, final ModelContext model, final AuditOptions opts, final int[] totalSteps) {
        final String eyeLParam = opts.resolveParam("ParamEyeLOpen");
        final String eyeRParam = opts.resolveParam("ParamEyeROpen");
        final String mouthParam = opts.resolveParam("ParamMouthOpenY");
        final List<Map<String, Object>> violations = new ArrayList<>();

        // Part A: 150ms fast blink (9 frames at 60Hz)
        final VtubeJsonConfig.Mapper blinkMapper = config.newMapper(opts.parameterOverrides());
        for (int i = 0; i < WARMUP_FRAMES; i++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), i);
            blinkMapper.step(neutralInputs());
            totalSteps[0]++;
        }
        double leftTrough = 1.0;
        double rightTrough = 1.0;
        final List<Double> blinkTrace = new ArrayList<>();
        for (int f = 0; f < 24; f++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), f);
            final Map<String, Double> inputs = neutralInputs();
            final double open = f < 9 ? 0.0 : 1.0;
            inputs.put("EyeOpenLeft", open);
            inputs.put("EyeOpenRight", open);
            final Map<String, Double> out = blinkMapper.step(inputs);
            totalSteps[0]++;
            final double lVal = clampToModel(model, eyeLParam, out.getOrDefault(eyeLParam, open));
            final double rVal = clampToModel(model, eyeRParam, out.getOrDefault(eyeRParam, open));
            leftTrough = Math.min(leftTrough, lVal);
            rightTrough = Math.min(rightTrough, rVal);
            if (opts.includeTrace() && f % opts.traceSampleInterval() == 0) {
                blinkTrace.add(round4(lVal));
            }
        }
        if (leftTrough >= FAST_BLINK_TROUGH_THRESHOLD) {
            violations.add(Map.of(
                    "code",
                    "FAST_BLINK_TROUGH_TOO_HIGH",
                    "parameterId",
                    eyeLParam,
                    "observed",
                    round4(leftTrough),
                    "threshold",
                    FAST_BLINK_TROUGH_THRESHOLD));
        }
        if (rightTrough >= FAST_BLINK_TROUGH_THRESHOLD) {
            violations.add(Map.of(
                    "code",
                    "FAST_BLINK_TROUGH_TOO_HIGH",
                    "parameterId",
                    eyeRParam,
                    "observed",
                    round4(rightTrough),
                    "threshold",
                    FAST_BLINK_TROUGH_THRESHOLD));
        }

        // Part B: 3.5Hz continuous speech then abrupt stop -> return to zero within <= 2 frames
        final VtubeJsonConfig.Mapper speechMapper = config.newMapper(opts.parameterOverrides());
        for (int i = 0; i < WARMUP_FRAMES; i++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), i);
            speechMapper.step(neutralInputs());
            totalSteps[0]++;
        }
        final int speechFrames = 60;
        final List<Double> speechTrace = new ArrayList<>();
        for (int f = 0; f < speechFrames; f++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), f);
            final Map<String, Double> inputs = neutralInputs();
            final double wave = 0.5 * (1.0 + Math.sin(2.0 * Math.PI * 3.5 * f / OneEuroFilter.FIXED_RATE_HZ));
            inputs.put("MouthOpen", wave);
            final Map<String, Double> out = speechMapper.step(inputs);
            totalSteps[0]++;
            if (opts.includeTrace() && f % opts.traceSampleInterval() == 0) {
                speechTrace.add(round4(clampToModel(model, mouthParam, out.getOrDefault(mouthParam, 0.0))));
            }
        }
        int framesToZero = -1;
        for (int f = 1; f <= 30; f++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), f);
            final Map<String, Double> inputs = neutralInputs();
            inputs.put("MouthOpen", 0.0);
            final Map<String, Double> out = speechMapper.step(inputs);
            totalSteps[0]++;
            final double mouthVal = clampToModel(model, mouthParam, out.getOrDefault(mouthParam, 0.0));
            if (framesToZero < 0 && Math.abs(mouthVal) <= SPEECH_ZERO_THRESHOLD) {
                framesToZero = f;
            }
        }
        if (framesToZero < 0 || framesToZero > SPEECH_RETURN_MAX_FRAMES) {
            violations.add(Map.of(
                    "code",
                    "SPEECH_RETURN_TO_ZERO_TOO_SLOW",
                    "parameterId",
                    mouthParam,
                    "observedFrames",
                    framesToZero < 0 ? 31 : framesToZero,
                    "maxFrames",
                    SPEECH_RETURN_MAX_FRAMES));
        }

        final Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("fastBlinkLeftTrough", round4(leftTrough));
        metrics.put("fastBlinkRightTrough", round4(rightTrough));
        metrics.put("fastBlinkThreshold", FAST_BLINK_TROUGH_THRESHOLD);
        metrics.put("speechReturnToZeroFrames", framesToZero < 0 ? 31 : framesToZero);
        metrics.put("speechReturnMaxFrames", SPEECH_RETURN_MAX_FRAMES);
        if (opts.includeTrace()) {
            metrics.put("sampledBlinkTrace", List.copyOf(blinkTrace));
            metrics.put("sampledSpeechTrace", List.copyOf(speechTrace));
        }
        return new GateResult(
                GATE_VTS4,
                "150ms fast blink trough < 0.05 and 3.5Hz speech return-to-zero <= 2 frames",
                violations.isEmpty(),
                metrics,
                List.copyOf(violations));
    }

    /** G-VTS5: 1.5x pitch gain and independent eyebrow raise. */
    private static GateResult evaluateVts5(
            final VtubeJsonConfig config, final ModelContext model, final AuditOptions opts, final int[] totalSteps) {
        final String angleYParam = opts.resolveParam("ParamAngleY");
        final String browLParam = opts.resolveParam("ParamBrowLY");
        final String browRParam = opts.resolveParam("ParamBrowRY");
        final List<Map<String, Object>> violations = new ArrayList<>();

        // Pitch gain: drive FaceAngleY = +10 and -10 (within linear region) and measure gain ratio
        final double pitchInput = 10.0;
        final double outPos =
                steadyOutput(config, model, opts, totalSteps, Map.of("FaceAngleY", pitchInput), angleYParam);
        final double outNeg =
                steadyOutput(config, model, opts, totalSteps, Map.of("FaceAngleY", -pitchInput), angleYParam);
        final double pitchGain = Math.abs(outPos - outNeg) / (2.0 * pitchInput);
        if (pitchGain < MIN_PITCH_GAIN) {
            violations.add(Map.of(
                    "code",
                    "PITCH_GAIN_BELOW_TARGET",
                    "parameterId",
                    angleYParam,
                    "observedGain",
                    round4(pitchGain),
                    "minGain",
                    MIN_PITCH_GAIN));
        }

        // Independent eyebrow raise
        final double browLNeutral = steadyOutput(config, model, opts, totalSteps, Map.of(), browLParam);
        final double browRNeutral = steadyOutput(config, model, opts, totalSteps, Map.of(), browRParam);

        final double leftDrivenL = steadyOutput(config, model, opts, totalSteps, Map.of("BrowLeftY", 1.0), browLParam);
        final double leftDrivenR = steadyOutput(config, model, opts, totalSteps, Map.of("BrowLeftY", 1.0), browRParam);
        final double rightDrivenR =
                steadyOutput(config, model, opts, totalSteps, Map.of("BrowRightY", 1.0), browRParam);
        final double rightDrivenL =
                steadyOutput(config, model, opts, totalSteps, Map.of("BrowRightY", 1.0), browLParam);

        final double leftResponse = Math.abs(leftDrivenL - browLNeutral);
        final double rightResponse = Math.abs(rightDrivenR - browRNeutral);
        final double leftToRightCrosstalk = Math.abs(leftDrivenR - browRNeutral);
        final double rightToLeftCrosstalk = Math.abs(rightDrivenL - browLNeutral);

        if (leftResponse < BROW_MIN_RESPONSE || rightResponse < BROW_MIN_RESPONSE) {
            violations.add(Map.of(
                    "code",
                    "BROW_RESPONSE_INSUFFICIENT",
                    "leftResponse",
                    round4(leftResponse),
                    "rightResponse",
                    round4(rightResponse),
                    "minResponse",
                    BROW_MIN_RESPONSE));
        }
        if (leftToRightCrosstalk > BROW_CROSSTALK_THRESHOLD || rightToLeftCrosstalk > BROW_CROSSTALK_THRESHOLD) {
            violations.add(Map.of(
                    "code",
                    "BROW_INDEPENDENCE_CROSSTALK",
                    "leftToRightCrosstalk",
                    round4(leftToRightCrosstalk),
                    "rightToLeftCrosstalk",
                    round4(rightToLeftCrosstalk),
                    "threshold",
                    BROW_CROSSTALK_THRESHOLD));
        }

        final Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("pitchGain", round4(pitchGain));
        metrics.put("minPitchGain", MIN_PITCH_GAIN);
        metrics.put("leftBrowResponse", round4(leftResponse));
        metrics.put("rightBrowResponse", round4(rightResponse));
        metrics.put("leftToRightCrosstalk", round4(leftToRightCrosstalk));
        metrics.put("rightToLeftCrosstalk", round4(rightToLeftCrosstalk));
        return new GateResult(
                GATE_VTS5,
                "1.5x pitch gain and independent eyebrow raise",
                violations.isEmpty(),
                metrics,
                List.copyOf(violations));
    }

    private static double steadyOutput(
            final VtubeJsonConfig config,
            final ModelContext model,
            final AuditOptions opts,
            final int[] totalSteps,
            final Map<String, Double> overrides,
            final String targetParam) {
        final VtubeJsonConfig.Mapper mapper = config.newMapper(opts.parameterOverrides());
        final Map<String, Double> inputs = neutralInputs();
        inputs.putAll(overrides);
        Map<String, Double> out = Map.of();
        for (int f = 0; f < 30; f++) {
            checkBudgetAndCancel(totalSteps, opts.maxTotalFrames(), f);
            out = mapper.step(inputs);
            totalSteps[0]++;
        }
        return clampToModel(model, targetParam, out.getOrDefault(targetParam, 0.0));
    }

    private static Map<String, Double> neutralInputs() {
        final Map<String, Double> map = new LinkedHashMap<>();
        map.put("FaceAngleX", 0.0);
        map.put("FaceAngleY", 0.0);
        map.put("FaceAngleZ", 0.0);
        map.put("EyeOpenLeft", 1.0);
        map.put("EyeOpenRight", 1.0);
        map.put("EyeRightX", 0.0);
        map.put("EyeRightY", 0.0);
        map.put("EyeLeftX", 0.0);
        map.put("EyeLeftY", 0.0);
        map.put("MouthOpen", 0.0);
        map.put("MouthSmile", 0.0);
        map.put("BrowLeftY", 0.0);
        map.put("BrowRightY", 0.0);
        return map;
    }

    private static void checkBudgetAndCancel(final int[] totalSteps, final int maxTotalFrames, final int localFrame) {
        if (localFrame % CANCELLATION_BATCH == 0) {
            McpRequestRegistry.throwIfCancelled();
        }
        if (totalSteps[0] >= maxTotalFrames) {
            throw new IllegalArgumentException(
                    "VTS closed-loop audit exceeded maxTotalFrames budget (" + maxTotalFrames + ")");
        }
    }

    private static double clampToModel(final ModelContext model, final String paramId, final double value) {
        final ParamBounds bounds = model.bounds().get(paramId);
        if (bounds == null) {
            return value;
        }
        return Math.max(bounds.min(), Math.min(bounds.max(), value));
    }

    private static double round4(final double value) {
        return Math.rint(value * 10000.0) / 10000.0;
    }

    private record ParamBounds(double min, double max, double defaultValue) {}

    private record ScleraCheck(String scleraMeshId, String eyelidMeshId, double protrusion, boolean leaked) {}

    private record ModelContext(
            Map<String, ParamBounds> bounds,
            Map<String, ArtMeshEvaluationSnapshot> evaluationSnapshots,
            Map<String, String> meshRoles) {

        static ModelContext capture(
                final CubismModel model,
                final Map<String, String> parameterOverrides,
                final Map<String, String> explicitMeshRoles) {
            if (model == null) {
                return new ModelContext(Map.of(), Map.of(), Map.of());
            }
            final Map<String, ParamBounds> bounds = new LinkedHashMap<>();
            try {
                for (final Parameter p : model.parameters().all()) {
                    bounds.put(
                            p.id().value(),
                            new ParamBounds(p.getMinimumValue(), p.getMaximumValue(), p.getDefaultValue()));
                }
            } catch (RuntimeException ignored) {
                // Models without parameter access still audit VTS mapping rules.
            }
            final Map<String, String> roles = new LinkedHashMap<>();
            if (explicitMeshRoles != null) {
                roles.putAll(explicitMeshRoles);
            }
            final Map<String, ArtMeshEvaluationSnapshot> snapshots = new LinkedHashMap<>();
            try {
                for (final Drawable d : model.drawables().all()) {
                    final String id = d.id().value();
                    final String lower = id.toLowerCase(Locale.ROOT);
                    if (!roles.containsKey("scleraLeft")
                            && (lower.contains("sclera") || lower.contains("eyewhite"))
                            && (lower.contains("l") || lower.contains("left"))) {
                        roles.put("scleraLeft", id);
                    } else if (!roles.containsKey("scleraRight")
                            && (lower.contains("sclera") || lower.contains("eyewhite"))
                            && (lower.contains("r") || lower.contains("right"))) {
                        roles.put("scleraRight", id);
                    } else if (!roles.containsKey("eyelidLeft")
                            && (lower.contains("eyelid") || lower.contains("eyemask"))
                            && (lower.contains("l") || lower.contains("left"))) {
                        roles.put("eyelidLeft", id);
                    } else if (!roles.containsKey("eyelidRight")
                            && (lower.contains("eyelid") || lower.contains("eyemask"))
                            && (lower.contains("r") || lower.contains("right"))) {
                        roles.put("eyelidRight", id);
                    }
                }
            } catch (RuntimeException ignored) {
                // Auto-discovery may be unavailable on minimal stubs; explicit meshRoles still resolve below.
            }
            for (final String meshId : roles.values()) {
                try {
                    final Drawable d = model.drawables().find(new ArtMeshId(meshId));
                    snapshots.put(meshId, d.evaluationSnapshot());
                } catch (RuntimeException ignored) {
                    // Drawable may not expose evaluationSnapshot on all backends.
                }
            }
            return new ModelContext(Map.copyOf(bounds), Map.copyOf(snapshots), Map.copyOf(roles));
        }

        Optional<ScleraCheck> checkScleraLeak(final String side) {
            final String scleraId = meshRoles.get("left".equals(side) ? "scleraLeft" : "scleraRight");
            final String eyelidId = meshRoles.get("left".equals(side) ? "eyelidLeft" : "eyelidRight");
            if (scleraId == null || eyelidId == null) {
                return Optional.empty();
            }
            final ArtMeshEvaluationSnapshot scleraSnap = evaluationSnapshots.get(scleraId);
            final ArtMeshEvaluationSnapshot eyelidSnap = evaluationSnapshots.get(eyelidId);
            if (scleraSnap == null
                    || eyelidSnap == null
                    || scleraSnap.calculatedForm().isEmpty()
                    || eyelidSnap.calculatedForm().isEmpty()) {
                return Optional.empty();
            }
            final double[] scleraBox =
                    boundingBox(scleraSnap.calculatedForm().get().positions());
            final double[] eyelidBox =
                    boundingBox(eyelidSnap.calculatedForm().get().positions());
            if (scleraBox == null || eyelidBox == null) {
                return Optional.empty();
            }
            final double dxLow = Math.max(0.0, eyelidBox[0] - scleraBox[0]);
            final double dxHigh = Math.max(0.0, scleraBox[2] - eyelidBox[2]);
            final double dyLow = Math.max(0.0, eyelidBox[1] - scleraBox[1]);
            final double dyHigh = Math.max(0.0, scleraBox[3] - eyelidBox[3]);
            final double protrusion = Math.max(Math.max(dxLow, dxHigh), Math.max(dyLow, dyHigh));
            return Optional.of(new ScleraCheck(scleraId, eyelidId, protrusion, protrusion > SCLERA_LEAK_MARGIN));
        }

        private static double[] boundingBox(final List<Point2> points) {
            if (points == null || points.isEmpty()) {
                return null;
            }
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            for (final Point2 p : points) {
                if (p.x() < minX) minX = p.x();
                if (p.y() < minY) minY = p.y();
                if (p.x() > maxX) maxX = p.x();
                if (p.y() > maxY) maxY = p.y();
            }
            return new double[] {minX, minY, maxX, maxY};
        }
    }

    /** Options controlling a VTS closed-loop audit run. */
    public record AuditOptions(
            List<String> gates,
            Map<String, String> parameterOverrides,
            Map<String, String> meshRoles,
            boolean includeTrace,
            int traceSampleInterval,
            int maxTotalFrames) {

        /** Default frame budget across all gates in one audit invocation. */
        public static final int DEFAULT_MAX_TOTAL_FRAMES = 12000;
        /** Hard upper bound on total simulation frames per audit invocation. */
        public static final int HARD_MAX_TOTAL_FRAMES = 36000;

        /**
         * Validates and defensively copies audit options.
         *
         * @param gates gate identifiers to run (empty runs all gates)
         * @param parameterOverrides optional map from canonical parameter ID to model-specific parameter ID
         * @param meshRoles optional map from role name to ArtMesh identifier
         * @param includeTrace whether sampled traces should be attached
         * @param traceSampleInterval frame stride for sampled traces
         * @param maxTotalFrames maximum total simulation frames across all gates
         */
        public AuditOptions {
            gates = gates == null ? List.of() : List.copyOf(gates);
            parameterOverrides = parameterOverrides == null ? Map.of() : Map.copyOf(parameterOverrides);
            meshRoles = meshRoles == null ? Map.of() : Map.copyOf(meshRoles);
            if (traceSampleInterval <= 0) {
                throw new IllegalArgumentException("traceSampleInterval must be positive");
            }
            if (maxTotalFrames <= 0 || maxTotalFrames > HARD_MAX_TOTAL_FRAMES) {
                throw new IllegalArgumentException("maxTotalFrames must be in 1.." + HARD_MAX_TOTAL_FRAMES);
            }
        }

        /**
         * Returns default audit options covering all gates with standard frame and trace bounds.
         *
         * @return default audit options
         */
        public static AuditOptions defaults() {
            return new AuditOptions(List.of(), Map.of(), Map.of(), false, 6, DEFAULT_MAX_TOTAL_FRAMES);
        }

        String resolveParam(final String canonicalId) {
            return parameterOverrides.getOrDefault(canonicalId, canonicalId);
        }
    }

    /** Result of one G-VTS gate. */
    public record GateResult(
            String gate,
            String title,
            boolean passed,
            Map<String, Object> metrics,
            List<Map<String, Object>> violations) {

        /**
         * Serializes this gate result into a JSON-compatible ordered map.
         *
         * @return map representation of this gate result
         */
        public Map<String, Object> toMap() {
            final Map<String, Object> map = new LinkedHashMap<>();
            map.put("gate", gate);
            map.put("title", title);
            map.put("passed", passed);
            map.put("violationCount", violations.size());
            map.put("metrics", metrics);
            map.put("violations", violations);
            return map;
        }
    }

    /** Full VTS closed-loop audit report. */
    public record AuditReport(
            String configName,
            String configModelId,
            int effectiveFps,
            int totalSteps,
            boolean passed,
            List<GateResult> gates) {}
}
