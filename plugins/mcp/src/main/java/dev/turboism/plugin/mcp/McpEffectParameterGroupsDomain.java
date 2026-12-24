package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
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
 * Exposes Cubism Eye Blink and Lip Sync parameter groups ({@link EffectParameterGroups})
 * inspection and standalone native-Undo replacement on Cubism Editor 5.0.00 through 5.3.05.
 */
final class McpEffectParameterGroupsDomain {

    static final String READ = "turboism.effect_parameter_groups.read";
    static final String APPLY = "turboism.effect_parameter_groups.apply";
    static final String OP_REPLACE = "replace";

    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_PARAMETERS_PER_GROUP = 256;
    private static final Set<String> READ_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS =
            Set.of("expectedState", "eyeBlinkParameterIds", "lipSyncParameterIds");
    private static final Set<String> STATE_KEYS = Set.of(
            "documentId",
            "modelId",
            "historyGeneration",
            "historyRevision",
            "historyDocumentBinding",
            "historyManagerBinding");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpEffectParameterGroupsDomain(
            final McpExecutionBridge execution, final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.effect-parameter-groups.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads active model Eye Blink and Lip Sync parameter groups with a fresh state token."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.effect-parameter-groups.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REPLACE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Replaces Eye Blink and Lip Sync parameter group memberships and joins active authoring transactions."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!READ_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in effect_parameter_groups.read");
            }
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final EffectParameterGroups groups = active.model().effectParameterGroups();
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            output.put("eyeBlinkParameterIds", projectIds(groups.eyeBlinkParameterIds()));
            output.put("lipSyncParameterIds", projectIds(groups.lipSyncParameterIds()));
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in effect_parameter_groups.apply");
            }
            final Map<String, Object> expectedState = parseExpectedState(args.get("expectedState"));
            final List<ParameterId> eyeBlinkIds =
                    parseParameterIds(args.get("eyeBlinkParameterIds"), "eyeBlinkParameterIds");
            final List<ParameterId> lipSyncIds =
                    parseParameterIds(args.get("lipSyncParameterIds"), "lipSyncParameterIds");
            final EffectParameterGroups.DocumentSpec spec =
                    new EffectParameterGroups.DocumentSpec(eyeBlinkIds, lipSyncIds);

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesState(expectedState, active.binding())) {
                return error(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; "
                                + "re-read effect_parameter_groups.read.");
            }

            final CubismModel model = active.model();
            final EffectParameterGroups updated = model.replaceEffectParameterGroups(spec);

            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_REPLACE);
            output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
            output.put("eyeBlinkParameterIds", projectIds(updated.eyeBlinkParameterIds()));
            output.put("lipSyncParameterIds", projectIds(updated.lipSyncParameterIds()));
            try {
                final McpStoredAuthoringDomain.Context after = contextSupplier.get();
                output.put("state", after.binding());
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private static List<String> projectIds(final List<ParameterId> ids) {
        final List<String> result = new ArrayList<>(ids.size());
        for (final ParameterId id : ids) {
            result.add(id.value());
        }
        return Collections.unmodifiableList(result);
    }

    private static List<ParameterId> parseParameterIds(final Object raw, final String field) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(field + " must be an array of parameter ID strings");
        }
        if (list.size() > MAX_PARAMETERS_PER_GROUP) {
            throw new IllegalArgumentException(field + " exceeds maximum size " + MAX_PARAMETERS_PER_GROUP);
        }
        final List<ParameterId> result = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(
                        field + " entries must be non-blank strings up to " + MAX_ID_LENGTH + " chars");
            }
            result.add(new ParameterId(text));
        }
        return result;
    }

    private static Map<String, Object> parseExpectedState(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("expectedState must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !STATE_KEYS.contains(key)) {
                throw new IllegalArgumentException("Unknown key in expectedState: " + entry.getKey());
            }
            result.put(key, entry.getValue());
        }
        if (!result.keySet().containsAll(List.of("documentId", "modelId", "historyGeneration", "historyRevision"))) {
            throw new IllegalArgumentException(
                    "expectedState must include documentId, modelId, historyGeneration, and historyRevision");
        }
        return result;
    }

    private static boolean matchesState(final Map<String, Object> expected, final Map<String, Object> actual) {
        if (!Objects.equals(expected.get("documentId"), actual.get("documentId"))
                || !Objects.equals(expected.get("modelId"), actual.get("modelId"))) {
            return false;
        }
        if (!longEquals(expected.get("historyGeneration"), actual.get("historyGeneration"))
                || !longEquals(expected.get("historyRevision"), actual.get("historyRevision"))) {
            return false;
        }
        if (expected.containsKey("historyDocumentBinding")
                && !Objects.equals(expected.get("historyDocumentBinding"), actual.get("historyDocumentBinding"))) {
            return false;
        }
        if (expected.containsKey("historyManagerBinding")
                && !Objects.equals(expected.get("historyManagerBinding"), actual.get("historyManagerBinding"))) {
            return false;
        }
        return true;
    }

    private static boolean longEquals(final Object left, final Object right) {
        if (!(left instanceof Number l) || !(right instanceof Number r)) {
            return false;
        }
        return l.longValue() == r.longValue();
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        final String code;
        if (failure instanceof CubismPermissionException) {
            code = "PERMISSION_DENIED";
        } else if (failure instanceof UnsupportedOperationException) {
            code = "UNSUPPORTED";
        } else if (failure instanceof NoSuchElementException) {
            code = "NOT_FOUND";
        } else if (failure instanceof IllegalArgumentException) {
            code = "INVALID_ARGUMENT";
        } else {
            code = "FAILED";
        }
        return error(code, McpJsonSupport.safeMessage(failure));
    }

    private static Map<String, Object> error(final String code, final String message) {
        return McpWriteResults.toolResult(
                linked(entry("ok", false), entry("error", code), entry("message", message)), true);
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
                List.of("documentId", "modelId", "historyGeneration", "historyRevision"));
    }

    private static Map<String, Object> parameterIdArraySchema() {
        return linked(
                entry("type", "array"),
                entry("maxItems", MAX_PARAMETERS_PER_GROUP),
                entry("items", text(MAX_ID_LENGTH)));
    }

    private static Map<String, Object> readOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", stateSchema()),
                        entry("eyeBlinkParameterIds", parameterIdArraySchema()),
                        entry("lipSyncParameterIds", parameterIdArraySchema()),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", List.of(OP_REPLACE))),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", stateSchema()),
                        entry("eyeBlinkParameterIds", parameterIdArraySchema()),
                        entry("lipSyncParameterIds", parameterIdArraySchema()),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read Eye Blink and Lip Sync Parameter Groups"),
                entry(
                        "description",
                        "Reads the active model's Eye Blink and Lip Sync parameter groups (CEffectParameterGroups, "
                                + "distinct from UI parameter palette folders) on Cubism 5.0.00–5.3.05 and returns "
                                + "a fresh state token for turboism.effect_parameter_groups.apply."),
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
                        entry("eyeBlinkParameterIds", parameterIdArraySchema()),
                        entry("lipSyncParameterIds", parameterIdArraySchema())),
                List.of("expectedState", "eyeBlinkParameterIds", "lipSyncParameterIds"));
        return linked(
                entry("name", APPLY),
                entry("title", "Replace Eye Blink and Lip Sync Parameter Groups"),
                entry(
                        "description",
                        "Replaces the active model's Eye Blink and Lip Sync parameter groups (CEffectParameterGroups) "
                                + "on Cubism 5.0.00–5.3.05 inside a standalone native Undo envelope. "
                                + "All referenced parameter IDs are validated against the active model before mutation. "
                                + "Requires a fresh expectedState token from turboism.effect_parameter_groups.read."),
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
