package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpDomainSupport.messageOf;
import static dev.turboism.plugin.mcp.McpDomainSupport.optionalBoolean;
import static dev.turboism.plugin.mcp.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.McpDomainSupport.wave1Error;
import static dev.turboism.plugin.mcp.McpExpectedState.matchesStrictWave1State;
import static dev.turboism.plugin.mcp.McpExpectedState.parseStrictWave1State;
import static dev.turboism.plugin.mcp.McpExpectedState.strictWave1Schema;
import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoFace;
import dev.turboism.sdk.cubism.model.AutoFaceDeformerRequest;
import dev.turboism.sdk.cubism.model.AutoFaceModelStatus;
import dev.turboism.sdk.cubism.model.AutoFaceMotionRequest;
import dev.turboism.sdk.cubism.model.AutoFacePartSlot;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism Auto Generation of Facial Motion ({@code autoface}) local ONNX readiness checks
 * and transaction-eligible native-Undo headless authoring on Cubism Editor 5.0.00 through 5.3.05.
 */
final class McpAutoFaceDomain {

    static final String STATUS = "turboism.auto_face.status";
    static final String APPLY = "turboism.auto_face.apply";

    static final String OP_GENERATE_DEFORMERS = "generate_deformers";
    static final String OP_GENERATE_MOTION = "generate_motion";
    private static final List<String> OPERATIONS = List.of(OP_GENERATE_DEFORMERS, OP_GENERATE_MOTION);
    private static final List<String> PART_SLOTS =
            Arrays.stream(AutoFacePartSlot.values()).map(Enum::name).toList();

    private static final int MAX_ID_LENGTH = 256;
    private static final Set<String> STATUS_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS = Set.of(
            "expectedState",
            "operation",
            "partAssignments",
            "deformerAssignments",
            "xParameterId",
            "yParameterId",
            "generateFourCorners");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpAutoFaceDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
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
                                                        + "with native Undo admission and joins active authoring "
                                                        + "transactions without opening any dialog."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_GENERATE_MOTION,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Generates XY (and optional 4-corner) facial motion keyforms with "
                                                        + "native Undo admission and joins active authoring "
                                                        + "transactions after verifying local ONNX model files."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> status(final Map<String, Object> args) {
        try {
            if (!STATUS_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in auto_face.status");
            }
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final AutoFaceModelStatus modelStatus = active.model().autoFace().modelStatus();
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            putStatusFields(output, modelStatus);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in auto_face.apply");
            }
            final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
            final String operation = requiredText(args, "operation");
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }

            final AutoFaceDeformerRequest deformerRequest;
            final AutoFaceMotionRequest motionRequest;

            if (OP_GENERATE_DEFORMERS.equals(operation)) {
                if ((args.containsKey("deformerAssignments") && args.get("deformerAssignments") != null)
                        || (args.containsKey("xParameterId") && args.get("xParameterId") != null)
                        || (args.containsKey("yParameterId") && args.get("yParameterId") != null)
                        || (args.containsKey("generateFourCorners") && args.get("generateFourCorners") != null)) {
                    throw new IllegalArgumentException(
                            "Only expectedState, operation, and partAssignments are allowed for generate_deformers");
                }
                deformerRequest = new AutoFaceDeformerRequest(parsePartAssignments(args.get("partAssignments")));
                motionRequest = null;
            } else {
                if (args.containsKey("partAssignments") && args.get("partAssignments") != null) {
                    throw new IllegalArgumentException("partAssignments must not be supplied for generate_motion");
                }
                final Map<AutoFacePartSlot, DeformerId> deformers =
                        parseDeformerAssignments(args.get("deformerAssignments"));
                final ParameterId xParam = new ParameterId(requiredText(args, "xParameterId"));
                final ParameterId yParam = new ParameterId(requiredText(args, "yParameterId"));
                final boolean generateFourCorners = optionalBoolean(args, "generateFourCorners", false);
                deformerRequest = null;
                motionRequest = new AutoFaceMotionRequest(deformers, xParam, yParam, generateFourCorners);
            }

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesStrictWave1State(expectedState, active.binding())) {
                return wave1Error(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; re-read "
                                + "auto_face.status.");
            }

            final CubismModel model = active.model();
            final AutoFace autoFace = model.autoFace();
            if (OP_GENERATE_DEFORMERS.equals(operation)) {
                autoFace.generateDeformers(deformerRequest);
            } else {
                autoFace.generateMotion(motionRequest);
            }

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", operation);
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            try {
                final McpStoredAuthoringDomain.Context after = contextSupplier.get();
                output.put("state", after.binding());
                putStatusFields(output, after.model().autoFace().modelStatus());
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static void putStatusFields(final Map<String, Object> target, final AutoFaceModelStatus status) {
        target.put("ready", status.ready());
        target.put("xyModelPresent", status.xyModelPresent());
        target.put("fourCornerModelPresent", status.fourCornerModelPresent());
        target.put("missingModelFiles", status.missingModelFiles());
        target.put("message", status.message());
    }

    private static Map<AutoFacePartSlot, PartId> parsePartAssignments(final Object raw) {
        if (!(raw instanceof Map<?, ?> rawMap) || rawMap.isEmpty()) {
            throw new IllegalArgumentException("partAssignments must be a non-empty object mapping slot -> partId");
        }
        final EnumMap<AutoFacePartSlot, PartId> result = new EnumMap<>(AutoFacePartSlot.class);
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            final AutoFacePartSlot slot = parseSlot(entry.getKey(), "partAssignments");
            if (!(entry.getValue() instanceof String partId) || partId.isBlank() || partId.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException("partAssignments." + slot.name()
                        + " must be a non-blank string up to " + MAX_ID_LENGTH + " chars");
            }
            result.put(slot, new PartId(partId));
        }
        return result;
    }

    private static Map<AutoFacePartSlot, DeformerId> parseDeformerAssignments(final Object raw) {
        if (!(raw instanceof Map<?, ?> rawMap) || rawMap.isEmpty()) {
            throw new IllegalArgumentException(
                    "deformerAssignments must be a non-empty object mapping slot -> deformerId");
        }
        final EnumMap<AutoFacePartSlot, DeformerId> result = new EnumMap<>(AutoFacePartSlot.class);
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            final AutoFacePartSlot slot = parseSlot(entry.getKey(), "deformerAssignments");
            if (!(entry.getValue() instanceof String deformerId)
                    || deformerId.isBlank()
                    || deformerId.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException("deformerAssignments." + slot.name()
                        + " must be a non-blank string up to " + MAX_ID_LENGTH + " chars");
            }
            result.put(slot, new DeformerId(deformerId));
        }
        return result;
    }

    private static AutoFacePartSlot parseSlot(final Object key, final String owner) {
        if (!(key instanceof String name) || !PART_SLOTS.contains(name)) {
            throw new IllegalArgumentException(owner + " contains unknown facial slot '" + key + "'; expected one of "
                    + String.join(", ", PART_SLOTS));
        }
        return AutoFacePartSlot.valueOf(name);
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

    private static Map<String, Object> statusOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", strictWave1Schema()),
                        entry("ready", Map.of("type", "boolean")),
                        entry("xyModelPresent", Map.of("type", "boolean")),
                        entry("fourCornerModelPresent", Map.of("type", "boolean")),
                        entry("missingModelFiles", Map.of("type", "array", "items", Map.of("type", "string"))),
                        entry("message", Map.of("type", "string")),
                        entry("error", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", strictWave1Schema()),
                        entry("ready", Map.of("type", "boolean")),
                        entry("xyModelPresent", Map.of("type", "boolean")),
                        entry("fourCornerModelPresent", Map.of("type", "boolean")),
                        entry("missingModelFiles", Map.of("type", "array", "items", Map.of("type", "string"))),
                        entry("message", Map.of("type", "string")),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> statusDefinition() {
        return readToolDefinition(
                STATUS,
                "Check Auto Facial Motion ONNX Status",
                "Checks local Auto Facial Motion ONNX model file presence (data/AI/face_deformer_xy.onnx "
                        + "and data/AI/face_deformer_4corner.onnx) on Cubism 5.0.00–5.3.05 without network "
                        + "downloads or OrtEnvironment initialization, returning a fresh state token for "
                        + "turboism.auto_face.apply.",
                object(Map.of(), List.of()),
                statusOutputSchema());
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", strictWave1Schema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("partAssignments", slotMapSchema()),
                        entry("deformerAssignments", slotMapSchema()),
                        entry("xParameterId", text(MAX_ID_LENGTH)),
                        entry("yParameterId", text(MAX_ID_LENGTH)),
                        entry("generateFourCorners", Map.of("type", "boolean"))),
                List.of("expectedState", "operation"));

        return writeToolDefinition(
                APPLY,
                "Generate Auto Facial Deformers or Motion",
                "Executes headless Auto Generation of Facial Motion (generate_deformers or generate_motion) "
                        + "on Cubism 5.0.00–5.3.05 with native Undo admission and joins active "
                        + "turboism.transaction.execute envelopes without opening any UI dialog or "
                        + "downloading ONNX models. Requires a fresh expectedState token from "
                        + "turboism.auto_face.status.",
                inputSchema,
                applyOutputSchema());
    }
}
