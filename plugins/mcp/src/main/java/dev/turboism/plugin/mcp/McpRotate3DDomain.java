package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Rotate3D;
import dev.turboism.sdk.cubism.model.Rotate3DBinding;
import dev.turboism.sdk.cubism.model.Rotate3DConfig;
import dev.turboism.sdk.cubism.model.Rotate3DKeyformScope;
import dev.turboism.sdk.cubism.model.Rotate3DMethod;
import dev.turboism.sdk.cubism.model.Rotate3DTargetKind;
import dev.turboism.sdk.permission.CubismPermissionException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism Apply 3D Rotation Expression ({@code CRotate3DExtension}) inspection and
 * transaction-eligible native-Undo authoring on Cubism Editor 5.1.00 through 5.3.05.
 */
final class McpRotate3DDomain {

    static final String READ = "turboism.rotate_3d.read";
    static final String APPLY = "turboism.rotate_3d.apply";

    static final String OP_APPLY_BINDING = "apply_binding";
    static final String OP_REMOVE_BINDING = "remove_binding";
    private static final List<String> OPERATIONS = List.of(OP_APPLY_BINDING, OP_REMOVE_BINDING);
    private static final List<String> ROTATION_METHODS = List.of("XY_ORDER", "YX_ORDER", "ARBITRARY_AXIS");
    private static final List<String> KEYFORM_SCOPES = List.of("ALL_KEYFORMS", "X_DIRECTION", "Y_DIRECTION", "CORNERS");
    private static final List<String> TARGET_KINDS =
            List.of("WARP_DEFORMER", "ROTATION_DEFORMER", "ART_MESH", "ART_PATH");

    private static final int MAX_ID_LENGTH = 256;
    private static final Set<String> READ_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS = Set.of(
            "expectedState", "operation", "targetId", "xParameterId", "yParameterId", "config", "resetDepthBuffer");
    private static final Set<String> STATE_KEYS = Set.of(
            "documentId",
            "modelId",
            "historyGeneration",
            "historyRevision",
            "historyDocumentBinding",
            "historyManagerBinding");
    private static final Set<String> CONFIG_KEYS = Set.of(
            "perspective",
            "cameraX",
            "cameraY",
            "centerX",
            "centerY",
            "zOffset",
            "rotationRangeX",
            "rotationRangeY",
            "rotationMethod",
            "depthEstimationEnabled",
            "symmetryX",
            "symmetryY",
            "keyformScope");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpRotate3DDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.1.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.rotate-3d.read",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "list",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Reads Apply 3D Rotation bindings for the active model with a fresh state "
                                                + "token."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.rotate-3d.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_APPLY_BINDING,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Creates or updates one Apply 3D Rotation expression binding on a "
                                                        + "deformer, ArtMesh, or ArtPath and joins active authoring "
                                                        + "transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REMOVE_BINDING,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Removes one Apply 3D Rotation expression binding from a target "
                                                        + "object and joins active authoring transactions."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!READ_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in rotate_3d.read");
            }
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final List<Map<String, Object>> bindings =
                    projectBindings(active.model().rotate3d().bindings());
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            output.put("bindingCount", bindings.size());
            output.put("bindings", bindings);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in rotate_3d.apply");
            }
            final Map<String, Object> expectedState = parseExpectedState(args.get("expectedState"));
            final String operation = requiredText(args, "operation");
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }
            final String targetId = requiredText(args, "targetId");
            final Rotate3D.BindingSpec spec;
            if (OP_APPLY_BINDING.equals(operation)) {
                final String xRaw = optionalText(args, "xParameterId");
                final String yRaw = optionalText(args, "yParameterId");
                final ParameterId xParam = xRaw == null ? null : new ParameterId(xRaw);
                final ParameterId yParam = yRaw == null ? null : new ParameterId(yRaw);
                if (!args.containsKey("config") || args.get("config") == null) {
                    throw new IllegalArgumentException("config is required for apply_binding");
                }
                final Rotate3DConfig.Spec config = parseConfig(args.get("config"));
                final boolean resetDepthBuffer = optionalBoolean(args, "resetDepthBuffer", false);
                spec = new Rotate3D.BindingSpec(targetId, xParam, yParam, config, resetDepthBuffer);
            } else {
                if ((args.containsKey("config") && args.get("config") != null)
                        || (args.containsKey("xParameterId") && args.get("xParameterId") != null)
                        || (args.containsKey("yParameterId") && args.get("yParameterId") != null)
                        || (args.containsKey("resetDepthBuffer") && args.get("resetDepthBuffer") != null)) {
                    throw new IllegalArgumentException(
                            "config, parameter IDs, and resetDepthBuffer must not be supplied for remove_binding");
                }
                spec = null;
            }

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesState(expectedState, active.binding())) {
                return error(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; re-read "
                                + "rotate_3d.read.");
            }

            final CubismModel model = active.model();
            final Rotate3D rotate3d = model.rotate3d();
            if (OP_APPLY_BINDING.equals(operation)) {
                rotate3d.applyBinding(spec);
            } else {
                rotate3d.removeBinding(targetId);
            }

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", operation);
            output.put("targetId", targetId);
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            try {
                final McpStoredAuthoringDomain.Context after = contextSupplier.get();
                output.put("state", after.binding());
                final List<Map<String, Object>> bindings =
                        projectBindings(after.model().rotate3d().bindings());
                output.put("bindingCount", bindings.size());
                output.put("bindings", bindings);
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static List<Map<String, Object>> projectBindings(final List<Rotate3DBinding> bindings) {
        final List<Map<String, Object>> rows = new ArrayList<>(bindings.size());
        for (final Rotate3DBinding binding : bindings) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("targetId", binding.targetId());
            final Rotate3DTargetKind targetKind = binding.targetKind();
            row.put("targetKind", targetKind.name());
            binding.xParameterId().ifPresent(id -> row.put("xParameterId", id.value()));
            binding.yParameterId().ifPresent(id -> row.put("yParameterId", id.value()));
            row.put("config", projectConfig(binding.config()));
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static Map<String, Object> projectConfig(final Rotate3DConfig config) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("perspective", config.perspective());
        map.put("cameraX", config.cameraX());
        map.put("cameraY", config.cameraY());
        map.put("centerX", config.centerX());
        map.put("centerY", config.centerY());
        map.put("zOffset", config.zOffset());
        map.put("rotationRangeX", config.rotationRangeX());
        map.put("rotationRangeY", config.rotationRangeY());
        map.put("rotationMethod", config.rotationMethod().name());
        map.put("depthEstimationEnabled", config.depthEstimationEnabled());
        map.put("symmetryX", config.symmetryX());
        map.put("symmetryY", config.symmetryY());
        map.put("keyformScope", config.keyformScope().name());
        return Collections.unmodifiableMap(map);
    }

    private static Rotate3DConfig.Spec parseConfig(final Object raw) {
        final Map<String, Object> map = requireObject(raw, "config", CONFIG_KEYS);
        final float perspective = requiredFiniteFloat(map, "perspective", "config");
        final float cameraX = requiredFiniteFloat(map, "cameraX", "config");
        final float cameraY = requiredFiniteFloat(map, "cameraY", "config");
        final float centerX = requiredFiniteFloat(map, "centerX", "config");
        final float centerY = requiredFiniteFloat(map, "centerY", "config");
        final float zOffset = requiredFiniteFloat(map, "zOffset", "config");
        final float rotationRangeX = requiredFiniteFloat(map, "rotationRangeX", "config");
        final float rotationRangeY = requiredFiniteFloat(map, "rotationRangeY", "config");
        final String methodName = requiredText(map, "rotationMethod");
        if (!ROTATION_METHODS.contains(methodName)) {
            throw new IllegalArgumentException(
                    "config.rotationMethod must be one of " + String.join(", ", ROTATION_METHODS));
        }
        final boolean depthEstimationEnabled = optionalBoolean(map, "depthEstimationEnabled", false);
        final boolean symmetryX = optionalBoolean(map, "symmetryX", false);
        final boolean symmetryY = optionalBoolean(map, "symmetryY", false);
        final String scopeName = optionalText(map, "keyformScope");
        final Rotate3DKeyformScope scope;
        if (scopeName == null) {
            scope = Rotate3DKeyformScope.ALL_KEYFORMS;
        } else if (KEYFORM_SCOPES.contains(scopeName)) {
            scope = Rotate3DKeyformScope.valueOf(scopeName);
        } else {
            throw new IllegalArgumentException(
                    "config.keyformScope must be one of " + String.join(", ", KEYFORM_SCOPES));
        }
        return new Rotate3DConfig.Spec(
                perspective,
                cameraX,
                cameraY,
                centerX,
                centerY,
                zOffset,
                rotationRangeX,
                rotationRangeY,
                Rotate3DMethod.valueOf(methodName),
                depthEstimationEnabled,
                symmetryX,
                symmetryY,
                scope);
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

    private static String optionalText(final Map<String, Object> map, final String key) {
        if (!map.containsKey(key) || map.get(key) == null) {
            return null;
        }
        return requiredText(map, key);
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

    private static float requiredFiniteFloat(final Map<String, Object> map, final String key, final String owner) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(owner + "." + key + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(owner + "." + key + " must be finite");
        }
        return value;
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
            return error("NOT_FOUND", messageOf(failure, "Target object or parameter not found"));
        }
        if (failure instanceof SecurityException || failure instanceof CubismPermissionException) {
            return error("PERMISSION_DENIED", "Model read/write permission is required");
        }
        if (failure instanceof UnsupportedOperationException) {
            return error(
                    "UNAVAILABLE",
                    messageOf(failure, "Apply 3D Rotation authoring is unavailable on this Cubism Editor version"));
        }
        if (failure instanceof IllegalArgumentException) {
            return error("INVALID_ARGUMENT", messageOf(failure, "Invalid Apply 3D Rotation request"));
        }
        return error("WRITE_FAILED", messageOf(failure, "Apply 3D Rotation operation failed"));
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

    private static Map<String, Object> configSchema() {
        return object(
                linked(
                        entry("perspective", Map.of("type", "number")),
                        entry("cameraX", Map.of("type", "number")),
                        entry("cameraY", Map.of("type", "number")),
                        entry("centerX", Map.of("type", "number")),
                        entry("centerY", Map.of("type", "number")),
                        entry("zOffset", Map.of("type", "number")),
                        entry("rotationRangeX", Map.of("type", "number")),
                        entry("rotationRangeY", Map.of("type", "number")),
                        entry("rotationMethod", Map.of("type", "string", "enum", ROTATION_METHODS)),
                        entry("depthEstimationEnabled", Map.of("type", "boolean")),
                        entry("symmetryX", Map.of("type", "boolean")),
                        entry("symmetryY", Map.of("type", "boolean")),
                        entry("keyformScope", Map.of("type", "string", "enum", KEYFORM_SCOPES))),
                List.of(
                        "perspective",
                        "cameraX",
                        "cameraY",
                        "centerX",
                        "centerY",
                        "zOffset",
                        "rotationRangeX",
                        "rotationRangeY",
                        "rotationMethod"));
    }

    private static Map<String, Object> bindingSchema() {
        return object(
                linked(
                        entry("targetId", text(MAX_ID_LENGTH)),
                        entry("targetKind", Map.of("type", "string", "enum", TARGET_KINDS)),
                        entry("xParameterId", text(MAX_ID_LENGTH)),
                        entry("yParameterId", text(MAX_ID_LENGTH)),
                        entry("config", configSchema())),
                List.of("targetId", "targetKind", "config"));
    }

    private static Map<String, Object> readOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", stateSchema()),
                        entry("bindingCount", nonNegativeInteger()),
                        entry("bindings", Map.of("type", "array", "items", bindingSchema())),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("targetId", text(MAX_ID_LENGTH)),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", stateSchema()),
                        entry("bindingCount", nonNegativeInteger()),
                        entry("bindings", Map.of("type", "array", "items", bindingSchema())),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read Apply 3D Rotation Bindings"),
                entry(
                        "description",
                        "Reads native Apply 3D Rotation Expression (CRotate3DExtension) bindings on Cubism "
                                + "5.1.00–5.3.05 and returns a fresh state token for turboism.rotate_3d.apply."),
                entry("inputSchema", object(Map.of(), List.of())),
                entry("outputSchema", readOutputSchema()),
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
                        entry("targetId", text(MAX_ID_LENGTH)),
                        entry("xParameterId", text(MAX_ID_LENGTH)),
                        entry("yParameterId", text(MAX_ID_LENGTH)),
                        entry("config", configSchema()),
                        entry("resetDepthBuffer", Map.of("type", "boolean"))),
                List.of("expectedState", "operation", "targetId"));

        return linked(
                entry("name", APPLY),
                entry("title", "Apply or Remove 3D Rotation Binding"),
                entry(
                        "description",
                        "Applies or removes a native Apply 3D Rotation Expression (CRotate3DExtension) binding on a "
                                + "deformer, ArtMesh, or ArtPath on Cubism 5.1.00–5.3.05 inside native Undo and "
                                + "joins active turboism.transaction.execute envelopes. Requires a fresh "
                                + "expectedState token from turboism.rotate_3d.read."),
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
