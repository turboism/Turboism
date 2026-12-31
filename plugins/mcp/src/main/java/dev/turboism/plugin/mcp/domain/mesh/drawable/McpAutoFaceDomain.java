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
 * Exposes Cubism Auto Generation of Facial Motion ({@code autoface}) local ONNX readiness checks
 * and transaction-eligible native-Undo headless authoring on Cubism Editor 5.0.00 through 5.3.05.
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
        return McpExtensionToolSupport.read(
                args,
                STATUS_KEYS,
                "auto_face.status",
                contextSupplier,
                (model, output) -> putStatusFields(output, model.autoFace().modelStatus()),
                McpAutoFaceDomain::error);
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            final var header =
                    McpExtensionToolSupport.parseApplyHeader(args, APPLY_KEYS, "auto_face.apply", OPERATIONS);
            final String operation = header.operation();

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
                deformerRequest = new AutoFaceDeformerRequest(
                        parseSlotAssignments(args.get("partAssignments"), "partAssignments", "partId", PartId::new));
                motionRequest = null;
            } else {
                if (args.containsKey("partAssignments") && args.get("partAssignments") != null) {
                    throw new IllegalArgumentException("partAssignments must not be supplied for generate_motion");
                }
                final Map<AutoFacePartSlot, DeformerId> deformers = parseSlotAssignments(
                        args.get("deformerAssignments"), "deformerAssignments", "deformerId", DeformerId::new);
                final ParameterId xParam = new ParameterId(requiredText(args, "xParameterId"));
                final ParameterId yParam = new ParameterId(requiredText(args, "yParameterId"));
                final boolean generateFourCorners = optionalBoolean(args, "generateFourCorners", false);
                deformerRequest = null;
                motionRequest = new AutoFaceMotionRequest(deformers, xParam, yParam, generateFourCorners);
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
                        } else {
                            autoFace.generateMotion(motionRequest);
                        }
                    },
                    (model, output) -> putStatusFields(output, model.autoFace().modelStatus()));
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

    private static List<Map.Entry<String, Object>> statusPayloadSchemaEntries() {
        return List.of(
                entry("ready", booleanSchema()),
                entry("xyModelPresent", booleanSchema()),
                entry("fourCornerModelPresent", booleanSchema()),
                entry("missingModelFiles", array(stringSchema())),
                entry("message", stringSchema()));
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
