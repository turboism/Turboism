package dev.turboism.plugin.mcp.domain.mesh.drawable;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.messageOf;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.optionalBoolean;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.wave1Error;
import static dev.turboism.plugin.mcp.support.McpExpectedState.strictWave1Schema;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.common.McpExtensionToolSupport;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Exposes Cubism Auto Generation of Facial Motion ({@code autoface}) local ONNX readiness checks,
 * per-part deformer division overrides, 7-region XY motion slider adjustments, and
 * transaction-eligible native-Undo headless authoring on Cubism Editor 5.0.00 through 5.3.05.
 */
public final class McpAutoFaceDomain {

    /** Constant or field for status. */
    public static final String STATUS = "turboism.auto_face.status";
    /** Constant or field for apply. */
    public static final String APPLY = "turboism.auto_face.apply";

    /** Constant or field for op generate deformers. */
    public static final String OP_GENERATE_DEFORMERS = "generate_deformers";
    /** Constant or field for op generate motion. */
    public static final String OP_GENERATE_MOTION = "generate_motion";
    /** Constant or field for op adjust motion sliders. */
    public static final String OP_ADJUST_MOTION_SLIDERS = "adjust_motion_sliders";

    private static final List<String> OPERATIONS =
            List.of(OP_GENERATE_DEFORMERS, OP_GENERATE_MOTION, OP_ADJUST_MOTION_SLIDERS);
    private static final List<String> PART_SLOTS =
            Arrays.stream(AutoFacePartSlot.values()).map(Enum::name).toList();
    private static final List<String> MOTION_REGIONS =
            Arrays.stream(AutoFace.MotionRegion.values()).map(Enum::name).toList();
    private static final Set<String> DIVISION_KEYS = Set.of("bezierX", "bezierY", "conversionX", "conversionY");

    private static final int MAX_ID_LENGTH = 256;
    private static final Set<String> STATUS_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS = Set.of(
            "expectedState",
            "operation",
            "partAssignments",
            "divisionOverrides",
            "deformerAssignments",
            "xParameterId",
            "yParameterId",
            "generateFourCorners",
            "xIntensities",
            "yIntensities");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpAutoFaceDomain} instance.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpAutoFaceDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        statusDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.objects.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "status",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Checks local Auto Facial Motion ONNX model file presence without network "
                                                + "downloads or OrtEnvironment initialization and returns a fresh "
                                                + "state token."))),
                        execution,
                        this::status),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.auto-face.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_GENERATE_DEFORMERS,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Generates facial deformers for explicit facial part assignments "
                                                        + "with optional per-part division overrides, native Undo "
                                                        + "admission, and active transaction participation without "
                                                        + "opening any dialog."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_GENERATE_MOTION,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Generates XY (and optional 4-corner) facial motion keyforms with "
                                                        + "native Undo admission and joins active authoring "
                                                        + "transactions after verifying local ONNX model files."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_ADJUST_MOTION_SLIDERS,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Adjusts post-generation 7-region XY facial motion intensity sliders "
                                                        + "(0..25) without re-running ONNX inference, emitting native "
                                                        + "AutoFaceDeformerSliderUndo inside Editor Undo."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> status(final Map<String, Object> args) {
        return McpExtensionToolSupport.read(
                args,
                STATUS_KEYS,
                "auto_face.status",
                contextSupplier,
                (model, output) -> putStatusFields(output, model.autoFace()),
                McpAutoFaceDomain::error);
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            final var header =
                    McpExtensionToolSupport.parseApplyHeader(args, APPLY_KEYS, "auto_face.apply", OPERATIONS);
            final String operation = header.operation();

            final AutoFaceDeformerRequest deformerRequest;
            final AutoFaceMotionRequest motionRequest;
            final AutoFace.MotionSliderAdjustmentRequest sliderRequest;

            if (OP_GENERATE_DEFORMERS.equals(operation)) {
                if (hasNonNull(args, "deformerAssignments")
                        || hasNonNull(args, "xParameterId")
                        || hasNonNull(args, "yParameterId")
                        || hasNonNull(args, "generateFourCorners")
                        || hasNonNull(args, "xIntensities")
                        || hasNonNull(args, "yIntensities")) {
                    throw new IllegalArgumentException("Only expectedState, operation, partAssignments, and optional "
                            + "divisionOverrides are allowed for generate_deformers");
                }
                final Map<AutoFacePartSlot, PartId> partAssignments =
                        parseSlotAssignments(args.get("partAssignments"), "partAssignments", "partId", PartId::new);
                final Map<AutoFacePartSlot, AutoFaceDeformerRequest.Divisions> divisionOverrides =
                        parseDivisionOverrides(args.get("divisionOverrides"));
                deformerRequest = new AutoFaceDeformerRequest(partAssignments, divisionOverrides);
                motionRequest = null;
                sliderRequest = null;
            } else if (OP_GENERATE_MOTION.equals(operation)) {
                if (hasNonNull(args, "partAssignments")
                        || hasNonNull(args, "divisionOverrides")
                        || hasNonNull(args, "xIntensities")
                        || hasNonNull(args, "yIntensities")) {
                    throw new IllegalArgumentException(
                            "partAssignments, divisionOverrides, xIntensities, and yIntensities must not be "
                                    + "supplied for generate_motion");
                }
                final Map<AutoFacePartSlot, DeformerId> deformers = parseSlotAssignments(
                        args.get("deformerAssignments"), "deformerAssignments", "deformerId", DeformerId::new);
                final ParameterId xParam = new ParameterId(requiredText(args, "xParameterId"));
                final ParameterId yParam = new ParameterId(requiredText(args, "yParameterId"));
                final boolean generateFourCorners = optionalBoolean(args, "generateFourCorners", false);
                deformerRequest = null;
                motionRequest = new AutoFaceMotionRequest(deformers, xParam, yParam, generateFourCorners);
                sliderRequest = null;
            } else {
                if (hasNonNull(args, "partAssignments")
                        || hasNonNull(args, "divisionOverrides")
                        || hasNonNull(args, "deformerAssignments")
                        || hasNonNull(args, "xParameterId")
                        || hasNonNull(args, "yParameterId")
                        || hasNonNull(args, "generateFourCorners")) {
                    throw new IllegalArgumentException("Only expectedState, operation, xIntensities, and yIntensities "
                            + "are allowed for adjust_motion_sliders");
                }
                final Map<AutoFace.MotionRegion, Integer> xIntensities =
                        parseRegionIntensities(args.get("xIntensities"), "xIntensities");
                final Map<AutoFace.MotionRegion, Integer> yIntensities =
                        parseRegionIntensities(args.get("yIntensities"), "yIntensities");
                deformerRequest = null;
                motionRequest = null;
                sliderRequest = new AutoFace.MotionSliderAdjustmentRequest(xIntensities, yIntensities);
            }

            return McpExtensionToolSupport.executeStrictApply(
                    contextSupplier,
                    header.expectedState(),
                    "auto_face.status",
                    operation,
                    Map.of(),
                    model -> {
                        final AutoFace autoFace = model.autoFace();
                        if (OP_GENERATE_DEFORMERS.equals(operation)) {
                            autoFace.generateDeformers(deformerRequest);
                        } else if (OP_GENERATE_MOTION.equals(operation)) {
                            autoFace.generateMotion(motionRequest);
                        } else {
                            autoFace.adjustMotionSliders(sliderRequest);
                        }
                    },
                    (model, output) -> putStatusFields(output, model.autoFace()));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static boolean hasNonNull(final Map<String, Object> args, final String key) {
        return args.containsKey(key) && args.get(key) != null;
    }

    private static void putStatusFields(final Map<String, Object> target, final AutoFace autoFace) {
        final AutoFaceModelStatus status = autoFace.modelStatus();
        target.put("ready", status.ready());
        target.put("xyModelPresent", status.xyModelPresent());
        target.put("fourCornerModelPresent", status.fourCornerModelPresent());
        target.put("missingModelFiles", status.missingModelFiles());
        target.put("message", status.message());
        target.put("motionSliders", encodeMotionSliderState(readMotionSliderState(autoFace)));
    }

    private static AutoFace.MotionSliderState readMotionSliderState(final AutoFace autoFace) {
        try {
            final AutoFace.MotionSliderState state = autoFace.motionSliders();
            if (state != null) {
                return state;
            }
        } catch (UnsupportedOperationException ignored) {
            // Fall back to inactive snapshot when a minimal test or host lacks slider support.
        }
        return new AutoFace.MotionSliderState(
                false,
                new AutoFace.MotionSliderRange(
                        AutoFace.MotionSliderAdjustmentRequest.MIN_INTENSITY,
                        AutoFace.MotionSliderAdjustmentRequest.MAX_INTENSITY),
                Map.of(),
                Map.of());
    }

    private static Map<String, Object> encodeMotionSliderState(final AutoFace.MotionSliderState state) {
        final Map<String, Object> range = new LinkedHashMap<>();
        range.put("min", state.range().min());
        range.put("max", state.range().max());

        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("sessionActive", state.sessionActive());
        out.put("range", range);
        out.put("xIntensities", encodeRegionIntensities(state.xIntensities()));
        out.put("yIntensities", encodeRegionIntensities(state.yIntensities()));
        return out;
    }

    private static Map<String, Object> encodeRegionIntensities(final Map<AutoFace.MotionRegion, Integer> intensities) {
        final Map<String, Object> out = new LinkedHashMap<>();
        for (final AutoFace.MotionRegion region : AutoFace.MotionRegion.values()) {
            final Integer value = intensities.get(region);
            if (value != null) {
                out.put(region.name(), value);
            }
        }
        return out;
    }

    private static <T> Map<AutoFacePartSlot, T> parseSlotAssignments(
            final Object raw, final String owner, final String valueLabel, final Function<String, T> factory) {
        if (!(raw instanceof Map<?, ?> rawMap) || rawMap.isEmpty()) {
            throw new IllegalArgumentException(owner + " must be a non-empty object mapping slot -> " + valueLabel);
        }
        final EnumMap<AutoFacePartSlot, T> result = new EnumMap<>(AutoFacePartSlot.class);
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            final AutoFacePartSlot slot = parseSlot(entry.getKey(), owner);
            if (!(entry.getValue() instanceof String id) || id.isBlank() || id.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(
                        owner + "." + slot.name() + " must be a non-blank string up to " + MAX_ID_LENGTH + " chars");
            }
            result.put(slot, factory.apply(id));
        }
        return result;
    }

    private static Map<AutoFacePartSlot, AutoFaceDeformerRequest.Divisions> parseDivisionOverrides(final Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException("divisionOverrides must be an object mapping slot -> division settings");
        }
        if (rawMap.isEmpty()) {
            return Map.of();
        }
        final EnumMap<AutoFacePartSlot, AutoFaceDeformerRequest.Divisions> result =
                new EnumMap<>(AutoFacePartSlot.class);
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            final AutoFacePartSlot slot = parseSlot(entry.getKey(), "divisionOverrides");
            final String path = "divisionOverrides." + slot.name();
            if (!(entry.getValue() instanceof Map<?, ?> rawDiv)) {
                throw new IllegalArgumentException(
                        path + " must be an object with bezierX, bezierY, conversionX, " + "conversionY");
            }
            for (final Object key : rawDiv.keySet()) {
                if (!(key instanceof String keyName) || !DIVISION_KEYS.contains(keyName)) {
                    throw new IllegalArgumentException(path + " contains unknown key '" + key + "'");
                }
            }
            final int bezierX = requiredExactInt(rawDiv, "bezierX", path);
            final int bezierY = requiredExactInt(rawDiv, "bezierY", path);
            final int conversionX = requiredExactInt(rawDiv, "conversionX", path);
            final int conversionY = requiredExactInt(rawDiv, "conversionY", path);
            result.put(slot, new AutoFaceDeformerRequest.Divisions(bezierX, bezierY, conversionX, conversionY));
        }
        return result;
    }

    private static Map<AutoFace.MotionRegion, Integer> parseRegionIntensities(final Object raw, final String owner) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException(owner + " must be an object mapping motion region -> integer (0..25)");
        }
        if (rawMap.isEmpty()) {
            return Map.of();
        }
        final EnumMap<AutoFace.MotionRegion, Integer> result = new EnumMap<>(AutoFace.MotionRegion.class);
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            final AutoFace.MotionRegion region = parseRegion(entry.getKey(), owner);
            final int value = parseExactInt(entry.getValue(), owner + "." + region.name());
            result.put(region, value);
        }
        return result;
    }

    private static int requiredExactInt(final Map<?, ?> map, final String key, final String owner) {
        if (!map.containsKey(key) || map.get(key) == null) {
            throw new IllegalArgumentException(owner + "." + key + " is required");
        }
        return parseExactInt(map.get(key), owner + "." + key);
    }

    private static int parseExactInt(final Object raw, final String path) {
        if (raw instanceof Integer i) {
            return i;
        }
        if (raw instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
            return l.intValue();
        }
        if (raw instanceof Number n) {
            final double d = n.doubleValue();
            if (Double.isFinite(d) && d == Math.rint(d) && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE) {
                return (int) d;
            }
        }
        throw new IllegalArgumentException(path + " must be an integer");
    }

    private static AutoFacePartSlot parseSlot(final Object key, final String owner) {
        if (!(key instanceof String name) || !PART_SLOTS.contains(name)) {
            throw new IllegalArgumentException(owner + " contains unknown facial slot '" + key + "'; expected one of "
                    + String.join(", ", PART_SLOTS));
        }
        return AutoFacePartSlot.valueOf(name);
    }

    private static AutoFace.MotionRegion parseRegion(final Object key, final String owner) {
        if (!(key instanceof String name) || !MOTION_REGIONS.contains(name)) {
            throw new IllegalArgumentException(owner + " contains unknown motion region '" + key + "'; expected one of "
                    + String.join(", ", MOTION_REGIONS));
        }
        return AutoFace.MotionRegion.valueOf(name);
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        if (failure instanceof IllegalStateException
                && !(failure instanceof McpStoredAuthoringDomain.NoModel)
                && !(failure instanceof McpDomainSupport.Stale)) {
            final String msg = messageOf(failure, "Auto Facial Motion ONNX model files are missing locally");
            if (msg.contains("ONNX")) {
                return wave1Error("MODEL_FILES_MISSING", msg);
            }
            return wave1Error("WRITE_FAILED", msg);
        }
        return wave1Error(
                failure,
                "Target part, deformer, or parameter not found",
                "Auto Facial Motion authoring is unavailable on this Cubism Editor version",
                "Invalid Auto Facial Motion request",
                "Auto Facial Motion operation failed");
    }

    private static Map<String, Object> slotMapSchema() {
        final Map<String, Object> properties = new LinkedHashMap<>();
        for (final String slot : PART_SLOTS) {
            properties.put(slot, text(MAX_ID_LENGTH));
        }
        return object(properties, List.of());
    }

    private static Map<String, Object> divisionOverridesSchema() {
        final Map<String, Object> divisionObject = object(linked(
                entry(
                        "bezierX",
                        integer(
                                AutoFaceDeformerRequest.Divisions.MIN_BEZIER,
                                AutoFaceDeformerRequest.Divisions.MAX_BEZIER)),
                entry(
                        "bezierY",
                        integer(
                                AutoFaceDeformerRequest.Divisions.MIN_BEZIER,
                                AutoFaceDeformerRequest.Divisions.MAX_BEZIER)),
                entry(
                        "conversionX",
                        integer(
                                AutoFaceDeformerRequest.Divisions.MIN_CONVERSION,
                                AutoFaceDeformerRequest.Divisions.MAX_CONVERSION)),
                entry(
                        "conversionY",
                        integer(
                                AutoFaceDeformerRequest.Divisions.MIN_CONVERSION,
                                AutoFaceDeformerRequest.Divisions.MAX_CONVERSION))));
        final Map<String, Object> properties = new LinkedHashMap<>();
        for (final String slot : PART_SLOTS) {
            properties.put(slot, divisionObject);
        }
        return object(properties, List.of());
    }

    private static Map<String, Object> regionIntensityMapSchema() {
        final Map<String, Object> sliderInt = integer(
                AutoFace.MotionSliderAdjustmentRequest.MIN_INTENSITY,
                AutoFace.MotionSliderAdjustmentRequest.MAX_INTENSITY);
        final Map<String, Object> properties = new LinkedHashMap<>();
        for (final String region : MOTION_REGIONS) {
            properties.put(region, sliderInt);
        }
        return object(properties, List.of());
    }

    private static Map<String, Object> motionSlidersOutputSchema() {
        return object(linked(
                entry("sessionActive", booleanSchema()),
                entry("range", object(linked(entry("min", integerSchema()), entry("max", integerSchema())))),
                entry("xIntensities", regionIntensityMapSchema()),
                entry("yIntensities", regionIntensityMapSchema())));
    }

    private static List<Map.Entry<String, Object>> statusPayloadSchemaEntries() {
        return List.of(
                entry("ready", booleanSchema()),
                entry("xyModelPresent", booleanSchema()),
                entry("fourCornerModelPresent", booleanSchema()),
                entry("missingModelFiles", array(stringSchema())),
                entry("message", stringSchema()),
                entry("motionSliders", motionSlidersOutputSchema()));
    }

    private static Map<String, Object> statusOutputSchema() {
        return wave1ReadOutputSchema(statusPayloadSchemaEntries());
    }

    private static Map<String, Object> applyOutputSchema() {
        return wave1ApplyOutputSchema(OPERATIONS, List.of(), statusPayloadSchemaEntries());
    }

    private static Map<String, Object> statusDefinition() {
        return readToolDefinition(
                STATUS,
                "Check Auto Facial Motion ONNX Status",
                "Checks local Auto Facial Motion ONNX model file presence (data/AI/face_deformer_xy.onnx "
                        + "and data/AI/face_deformer_4corner.onnx) and post-generation motion slider session "
                        + "state on Cubism 5.0.00–5.3.05 without network downloads or OrtEnvironment "
                        + "initialization, returning a fresh state token for turboism.auto_face.apply.",
                object(Map.of(), List.of()),
                statusOutputSchema());
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("partAssignments", slotMapSchema()),
                        entry("divisionOverrides", divisionOverridesSchema()),
                        entry("deformerAssignments", slotMapSchema()),
                        entry("xParameterId", text(MAX_ID_LENGTH)),
                        entry("yParameterId", text(MAX_ID_LENGTH)),
                        entry("generateFourCorners", Map.of("type", "boolean")),
                        entry("xIntensities", regionIntensityMapSchema()),
                        entry("yIntensities", regionIntensityMapSchema())),
                List.of("expectedState", "operation"));

        return writeToolDefinition(
                APPLY,
                "Generate Auto Facial Deformers, Motion, or Adjust Motion Sliders",
                "Executes headless Auto Generation of Facial Motion (generate_deformers with optional "
                        + "divisionOverrides, generate_motion, or adjust_motion_sliders) on Cubism 5.0.00–5.3.05 "
                        + "with native Undo admission (including native AutoFaceDeformerSliderUndo) and joins "
                        + "active turboism.transaction.execute envelopes without opening any UI dialog or "
                        + "downloading ONNX models. Requires a fresh expectedState token from "
                        + "turboism.auto_face.status.",
                inputSchema,
                applyOutputSchema());
    }
}
