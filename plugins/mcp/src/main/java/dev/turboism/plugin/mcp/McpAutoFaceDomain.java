package dev.turboism.plugin.mcp;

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
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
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
    private static final Set<String> STATE_KEYS = Set.of(
            "documentId",
            "modelId",
            "historyGeneration",
            "historyRevision",
            "historyDocumentBinding",
            "historyManagerBinding");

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
            final Map<String, Object> expectedState = parseExpectedState(args.get("expectedState"));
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
            if (!matchesState(expectedState, active.binding())) {
                return error(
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

    private static Map<String, Object> parseExpectedState(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "expectedState", STATE_KEYS);
        final Map<String, Object> parsed = new LinkedHashMap<>();
        parsed.put("documentId", requiredText(map, "documentId"));
        parsed.put("modelId", requiredText(map, "modelId"));
        parsed.put("historyGeneration", requiredLong(map, "historyGeneration"));
        parsed.put("historyRevision", requiredLong(map, "historyRevision"));
        parsed.put("historyDocumentBinding", requiredText(map, "historyDocumentBinding"));
        parsed.put("historyManagerBinding", requiredText(map, "historyManagerBinding"));
        return parsed;
    }

    private static boolean matchesState(final Map<String, Object> expected, final Map<String, Object> actual) {
        if (!Objects.equals(expected.get("documentId"), actual.get("documentId"))
                || !Objects.equals(expected.get("modelId"), actual.get("modelId"))
                || !Objects.equals(expected.get("historyDocumentBinding"), actual.get("historyDocumentBinding"))
                || !Objects.equals(expected.get("historyManagerBinding"), actual.get("historyManagerBinding"))) {
            return false;
        }
        return numberEquals(expected.get("historyGeneration"), actual.get("historyGeneration"))
                && numberEquals(expected.get("historyRevision"), actual.get("historyRevision"));
    }

    private static boolean numberEquals(final Object a, final Object b) {
        return a instanceof Number na && b instanceof Number nb && na.longValue() == nb.longValue();
    }

    private static Map<String, Object> requireObject(
            final Object raw, final String label, final Set<String> allowedKeys) {
        if (!(raw instanceof Map<?, ?> rawMap)) {
            throw new IllegalArgumentException(label + " must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !allowedKeys.contains(key)) {
                throw new IllegalArgumentException("Unknown field in " + label + ": " + entry.getKey());
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static String requiredText(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof String value) || value.isBlank() || value.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException(key + " must be a non-blank string up to " + MAX_ID_LENGTH + " chars");
        }
        return value;
    }

    private static long requiredLong(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        final double asDouble = number.doubleValue();
        if (!Double.isFinite(asDouble) || Math.rint(asDouble) != asDouble || number.longValue() < 0L) {
            throw new IllegalArgumentException(key + " must be a non-negative integer");
        }
        return number.longValue();
    }

    private static boolean optionalBoolean(final Map<String, Object> map, final String key, final boolean fallback) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return fallback;
        }
        final Object raw = map.get(key);
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    private static Map<String, Object> error(final String code, final String message) {
        return envelope(Map.of("ok", false, "error", code, "message", message));
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        if (failure instanceof McpStoredAuthoringDomain.NoModel) {
            return error("NO_ACTIVE_MODEL", "No active model document");
        }
        if (failure instanceof McpDomainSupport.Stale) {
            return error("STALE_STATE", "Document, model, or history state changed; rediscover.");
        }
        if (failure instanceof NoSuchElementException) {
            return error("NOT_FOUND", messageOf(failure, "Target part, deformer, or parameter not found"));
        }
        if (failure instanceof SecurityException || failure instanceof CubismPermissionException) {
            return error("PERMISSION_DENIED", "Model read/write permission is required");
        }
        if (failure instanceof UnsupportedOperationException) {
            return error(
                    "UNAVAILABLE",
                    messageOf(failure, "Auto Facial Motion authoring is unavailable on this Cubism Editor version"));
        }
        if (failure instanceof IllegalStateException) {
            final String msg = messageOf(failure, "Auto Facial Motion ONNX model files are missing locally");
            if (msg.contains("ONNX")) {
                return error("MODEL_FILES_MISSING", msg);
            }
            return error("WRITE_FAILED", msg);
        }
        if (failure instanceof IllegalArgumentException) {
            return error("INVALID_ARGUMENT", messageOf(failure, "Invalid Auto Facial Motion request"));
        }
        return error("WRITE_FAILED", messageOf(failure, "Auto Facial Motion operation failed"));
    }

    private static String messageOf(final RuntimeException failure, final String fallback) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? fallback : msg;
    }

    private static Map<String, Object> stateSchema() {
        return object(
                linked(
                        entry("documentId", text(MAX_ID_LENGTH)),
                        entry("modelId", text(MAX_ID_LENGTH)),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("historyDocumentBinding", text(MAX_ID_LENGTH)),
                        entry("historyManagerBinding", text(MAX_ID_LENGTH))),
                List.of(
                        "documentId",
                        "modelId",
                        "historyGeneration",
                        "historyRevision",
                        "historyDocumentBinding",
                        "historyManagerBinding"));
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
                        entry("state", stateSchema()),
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
                        entry("state", stateSchema()),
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
        return linked(
                entry("name", STATUS),
                entry("title", "Check Auto Facial Motion ONNX Status"),
                entry(
                        "description",
                        "Checks local Auto Facial Motion ONNX model file presence (data/AI/face_deformer_xy.onnx "
                                + "and data/AI/face_deformer_4corner.onnx) on Cubism 5.0.00–5.3.05 without network "
                                + "downloads or OrtEnvironment initialization, returning a fresh state token for "
                                + "turboism.auto_face.apply."),
                entry("inputSchema", object(Map.of(), List.of())),
                entry("outputSchema", statusOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", stateSchema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("partAssignments", slotMapSchema()),
                        entry("deformerAssignments", slotMapSchema()),
                        entry("xParameterId", text(MAX_ID_LENGTH)),
                        entry("yParameterId", text(MAX_ID_LENGTH)),
                        entry("generateFourCorners", Map.of("type", "boolean"))),
                List.of("expectedState", "operation"));

        return linked(
                entry("name", APPLY),
                entry("title", "Generate Auto Facial Deformers or Motion"),
                entry(
                        "description",
                        "Executes headless Auto Generation of Facial Motion (generate_deformers or generate_motion) "
                                + "on Cubism 5.0.00–5.3.05 with native Undo admission and joins active "
                                + "turboism.transaction.execute envelopes without opening any UI dialog or "
                                + "downloading ONNX models. Requires a fresh expectedState token from "
                                + "turboism.auto_face.status."),
                entry("inputSchema", inputSchema),
                entry("outputSchema", applyOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", false,
                                "openWorldHint", false)));
    }
}
