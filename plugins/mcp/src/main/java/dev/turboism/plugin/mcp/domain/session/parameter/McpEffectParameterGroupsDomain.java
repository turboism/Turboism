package dev.turboism.plugin.mcp.domain.session.parameter;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.unsupportedError;
import static dev.turboism.plugin.mcp.support.McpExpectedState.matchesOptionalBindingWave1State;
import static dev.turboism.plugin.mcp.support.McpExpectedState.optionalBindingWave1Schema;
import static dev.turboism.plugin.mcp.support.McpExpectedState.parseOptionalBindingWave1State;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism Eye Blink and Lip Sync parameter groups ({@link EffectParameterGroups})
 * inspection and standalone native-Undo replacement on Cubism Editor 5.0.00 through 5.3.05.
 */
public final class McpEffectParameterGroupsDomain {

    /** Constant or field for read. */
    public static final String READ = "turboism.effect_parameter_groups.read";
    /** Constant or field for apply. */
    public static final String APPLY = "turboism.effect_parameter_groups.apply";
    /** Constant or field for op replace. */
    public static final String OP_REPLACE = "replace";

    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_PARAMETERS_PER_GROUP = 256;
    private static final Set<String> READ_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS =
            Set.of("expectedState", "eyeBlinkParameterIds", "lipSyncParameterIds");

    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    /**
     * Creates a new {@code McpEffectParameterGroupsDomain} instance.
     *
     * @param execution the execution
     * @param contextSupplier the context supplier
     */
    public McpEffectParameterGroupsDomain(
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
            return unsupportedError(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in effect_parameter_groups.apply");
            }
            final Map<String, Object> expectedState = parseOptionalBindingWave1State(args.get("expectedState"));
            final List<ParameterId> eyeBlinkIds =
                    parseParameterIds(args.get("eyeBlinkParameterIds"), "eyeBlinkParameterIds");
            final List<ParameterId> lipSyncIds =
                    parseParameterIds(args.get("lipSyncParameterIds"), "lipSyncParameterIds");
            final EffectParameterGroups.DocumentSpec spec =
                    new EffectParameterGroups.DocumentSpec(eyeBlinkIds, lipSyncIds);

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesOptionalBindingWave1State(expectedState, active.binding())) {
                return unsupportedError(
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
            return unsupportedError(failure);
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
                        entry("state", optionalBindingWave1Schema()),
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
                        entry("state", optionalBindingWave1Schema()),
                        entry("eyeBlinkParameterIds", parameterIdArraySchema()),
                        entry("lipSyncParameterIds", parameterIdArraySchema()),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> readDefinition() {
        return readToolDefinition(
                READ,
                "Read Eye Blink and Lip Sync Parameter Groups",
                "Reads the active model's Eye Blink and Lip Sync parameter groups (CEffectParameterGroups, "
                        + "distinct from UI parameter palette folders) on Cubism 5.0.00–5.3.05 and returns "
                        + "a fresh state token for turboism.effect_parameter_groups.apply.",
                object(Map.of(), List.of()),
                readOutputSchema());
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", optionalBindingWave1Schema()),
                        entry("eyeBlinkParameterIds", parameterIdArraySchema()),
                        entry("lipSyncParameterIds", parameterIdArraySchema())),
                List.of("expectedState", "eyeBlinkParameterIds", "lipSyncParameterIds"));
        return writeToolDefinition(
                APPLY,
                "Replace Eye Blink and Lip Sync Parameter Groups",
                "Replaces the active model's Eye Blink and Lip Sync parameter groups (CEffectParameterGroups) "
                        + "on Cubism 5.0.00–5.3.05 inside a standalone native Undo envelope. "
                        + "All referenced parameter IDs are validated against the active model before mutation. "
                        + "Requires a fresh expectedState token from turboism.effect_parameter_groups.read.",
                inputSchema,
                applyOutputSchema());
    }
}
