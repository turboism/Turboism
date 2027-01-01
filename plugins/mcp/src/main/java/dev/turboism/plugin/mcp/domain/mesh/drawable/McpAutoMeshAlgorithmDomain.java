package dev.turboism.plugin.mcp.domain.mesh.drawable;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Stateless MCP tools for inspecting, selecting, and configuring registered AutoMesh algorithms
 * exposed through {@link AutoMeshAlgorithmRegistry}.
 */
public final class McpAutoMeshAlgorithmDomain {

    /** Cross-package constant or field for algorithms inspect. */
    public static final String ALGORITHMS_INSPECT = "turboism.authoring.meshes.algorithms_inspect";
    /** Cross-package constant or field for algorithms configure. */
    public static final String ALGORITHMS_CONFIGURE = "turboism.authoring.meshes.algorithms_configure";

    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_VALUE_LENGTH = 65536;
    private static final int MAX_ERROR_LENGTH = 128;

    private static final Set<String> INSPECT_ARGS = Set.of("algorithmId");
    private static final Set<String> CONFIGURE_ARGS =
            Set.of("action", "algorithmId", "presetName", "parameterId", "value", "values");
    private static final List<String> CONFIGURE_ACTIONS =
            List.of("select", "select_preset", "set_parameter", "set_parameters");

    private final AutoMeshAlgorithmRegistry registry;
    private final McpExecutionBridge execution;

    /**
     * Creates a new {@code McpAutoMeshAlgorithmDomain} instance.
     *
     * @param registry the registry
     * @param execution the execution
     */
    public McpAutoMeshAlgorithmDomain(final AutoMeshAlgorithmRegistry registry, final McpExecutionBridge execution) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.execution = Objects.requireNonNull(execution, "execution");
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
                        inspectDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.mesh.automesh-algorithms",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "inspect_automesh_algorithms",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Lists registered AutoMesh algorithms, parameter descriptors, presets, and current selection."))),
                        execution,
                        this::inspect),
                McpRegisteredTool.typed(
                        configureDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.UI_THREAD,
                        false,
                        McpVersionSupport.exact(
                                "cubism.mesh.automesh-algorithms",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "configure_automesh_algorithm",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Selects an AutoMesh algorithm, selects a preset, or updates parameter values in session state."))),
                        execution,
                        this::configure)));
    }

    private Map<String, Object> inspect(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!INSPECT_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            final boolean available = registry.isAvailable();
            final Optional<String> selectedId = registry.selectedAlgorithmId();
            final List<AutoMeshAlgorithm> algorithms;
            if (args.containsKey("algorithmId") && args.get("algorithmId") != null) {
                final String id = McpDomainSupport.text(args.get("algorithmId"), MAX_ID_LENGTH);
                final Optional<AutoMeshAlgorithm> found = registry.find(id);
                if (found.isEmpty()) {
                    throw new NoSuchElementException("Unknown AutoMesh algorithm: " + id);
                }
                algorithms = List.of(found.orElseThrow());
            } else {
                algorithms = registry.algorithms();
            }

            final var rows = new ArrayList<Map<String, Object>>(algorithms.size());
            for (final AutoMeshAlgorithm algorithm : algorithms) {
                rows.add(describeAlgorithm(algorithm));
            }

            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("available", available);
            out.put("selectedAlgorithmId", selectedId.orElse(AutoMeshAlgorithm.NATIVE_ALGORITHM_ID));
            out.put("algorithms", Collections.unmodifiableList(rows));
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> configure(final Map<String, Object> args) {
        try {
            for (final String key : args.keySet()) {
                if (!CONFIGURE_ARGS.contains(key)) {
                    throw new IllegalArgumentException("Unexpected argument: " + key);
                }
            }
            if (!registry.isAvailable()) {
                throw new UnsupportedOperationException("AutoMeshAlgorithmRegistry is unavailable");
            }
            final String action = McpDomainSupport.text(args.get("action"), MAX_ID_LENGTH);
            if (!CONFIGURE_ACTIONS.contains(action)) {
                throw new IllegalArgumentException("Unsupported action: " + action);
            }
            final String algorithmId = args.get("algorithmId") == null
                    ? null
                    : McpDomainSupport.text(args.get("algorithmId"), MAX_ID_LENGTH);

            switch (action) {
                case "select" -> registry.select(algorithmId);
                case "select_preset" -> {
                    requireNonNullId(algorithmId, "algorithmId");
                    final String presetName = McpDomainSupport.text(args.get("presetName"), MAX_ID_LENGTH);
                    registry.selectPreset(algorithmId, presetName);
                }
                case "set_parameter" -> {
                    requireNonNullId(algorithmId, "algorithmId");
                    final String parameterId = McpDomainSupport.text(args.get("parameterId"), MAX_ID_LENGTH);
                    final String value = McpDomainSupport.text(args.get("value"), MAX_VALUE_LENGTH);
                    registry.setParameterValue(algorithmId, parameterId, value);
                }
                case "set_parameters" -> {
                    requireNonNullId(algorithmId, "algorithmId");
                    final Map<String, String> values = parseStringMap(args.get("values"));
                    registry.setParameterValues(algorithmId, values);
                }
                default -> throw new IllegalArgumentException("Unsupported action: " + action);
            }

            final var out = new LinkedHashMap<String, Object>();
            out.put("ok", true);
            out.put("action", action);
            out.put(
                    "selectedAlgorithmId",
                    registry.selectedAlgorithmId().orElse(AutoMeshAlgorithm.NATIVE_ALGORITHM_ID));
            if (algorithmId != null && !AutoMeshAlgorithm.NATIVE_ALGORITHM_ID.equals(algorithmId)) {
                final Optional<AutoMeshAlgorithm> live = registry.find(algorithmId);
                if (live.isPresent() && !live.orElseThrow().isNative()) {
                    out.put("algorithmId", algorithmId);
                    out.put(
                            "selectedPresetName",
                            registry.selectedPresetName(algorithmId).orElse(""));
                    out.put("parameterValues", registry.parameterValues(algorithmId));
                }
            }
            return envelope(out);
        } catch (RuntimeException failure) {
            return envelope(Map.of("ok", false, "error", errorCode(failure)));
        }
    }

    private Map<String, Object> describeAlgorithm(final AutoMeshAlgorithm algorithm) {
        final var row = new LinkedHashMap<String, Object>();
        row.put("id", algorithm.id());
        row.put("displayName", algorithm.displayName());
        row.put("description", algorithm.description());
        row.put("native", algorithm.isNative());
        final var params =
                new ArrayList<Map<String, Object>>(algorithm.parameters().size());
        for (final AlgorithmParameterDescriptor descriptor : algorithm.parameters()) {
            final var paramMap = new LinkedHashMap<String, Object>();
            paramMap.put("id", descriptor.id());
            paramMap.put("label", descriptor.label());
            paramMap.put("description", descriptor.description());
            paramMap.put("kind", descriptor.getClass().getSimpleName());
            paramMap.put("defaultValue", descriptor.canonicalDefaultValue());
            params.add(Collections.unmodifiableMap(paramMap));
        }
        row.put("parameters", Collections.unmodifiableList(params));
        if (algorithm.isNative()) {
            row.put("presets", List.of());
            row.put("selectedPresetName", "");
            row.put("parameterValues", List.of());
        } else {
            final List<AlgorithmPreset> presets = registry.presets(algorithm.id());
            final var presetRows = new ArrayList<Map<String, Object>>(presets.size());
            for (final AlgorithmPreset preset : presets) {
                presetRows.add(Map.of("name", preset.name(), "values", toKeyValueList(preset.values())));
            }
            row.put("presets", Collections.unmodifiableList(presetRows));
            row.put(
                    "selectedPresetName",
                    registry.selectedPresetName(algorithm.id()).orElse(""));
            row.put("parameterValues", toKeyValueList(registry.parameterValues(algorithm.id())));
        }
        return Collections.unmodifiableMap(row);
    }

    private static List<Map<String, String>> toKeyValueList(final Map<String, String> map) {
        final var entries = new ArrayList<Map<String, String>>(map.size());
        for (final Map.Entry<String, String> entry : map.entrySet()) {
            entries.add(Map.of("parameterId", entry.getKey(), "value", entry.getValue()));
        }
        return Collections.unmodifiableList(entries);
    }

    private static void requireNonNullId(final String value, final String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    private static Map<String, String> parseStringMap(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("values must be an object mapping parameterId to string value");
        }
        final var out = new LinkedHashMap<String, String>(map.size());
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key) || key.isBlank()) {
                throw new IllegalArgumentException("values keys must be non-empty strings");
            }
            final String val = entry.getValue() == null
                    ? ""
                    : McpDomainSupport.text(String.valueOf(entry.getValue()), MAX_VALUE_LENGTH);
            out.put(key, val);
        }
        return Collections.unmodifiableMap(out);
    }

    private static String errorCode(final RuntimeException failure) {
        if (failure instanceof NoSuchElementException) return "NOT_FOUND";
        if (failure instanceof IllegalArgumentException) return "INVALID_ARGUMENT";
        if (failure instanceof UnsupportedOperationException) return "UNAVAILABLE";
        if (failure instanceof SecurityException) return "PERMISSION_DENIED";
        return "INTERNAL_ERROR";
    }

    private static Map<String, Object> inspectDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("algorithmId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        final var input =
                Map.of("type", "object", "properties", props, "required", List.of(), "additionalProperties", false);
        final var paramItem = object(Map.of(
                "id",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "label",
                Map.of("type", "string", "maxLength", MAX_ID_LENGTH),
                "description",
                Map.of("type", "string", "maxLength", MAX_VALUE_LENGTH),
                "defaultValue",
                Map.of("type", "string", "maxLength", MAX_VALUE_LENGTH),
                "kind",
                Map.of("type", "string", "minLength", 1, "maxLength", 64)));
        final var presetItem = object(Map.of(
                "name",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "values",
                Map.of(
                        "type",
                        "array",
                        "items",
                        object(Map.of(
                                "parameterId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                                "value", Map.of("type", "string", "maxLength", MAX_VALUE_LENGTH))))));
        final var paramValueItem = object(Map.of(
                "parameterId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "value", Map.of("type", "string", "maxLength", MAX_VALUE_LENGTH)));
        final var algorithmItem = object(Map.of(
                "id",
                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH),
                "displayName",
                Map.of("type", "string", "maxLength", MAX_ID_LENGTH),
                "description",
                Map.of("type", "string", "maxLength", MAX_VALUE_LENGTH),
                "native",
                Map.of("type", "boolean"),
                "selectedPresetName",
                Map.of("type", "string", "maxLength", MAX_ID_LENGTH),
                "parameters",
                Map.of("type", "array", "items", paramItem),
                "presets",
                Map.of("type", "array", "items", presetItem),
                "parameterValues",
                Map.of("type", "array", "items", paramValueItem)));
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("available", Map.of("type", "boolean"));
        okFields.put("selectedAlgorithmId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        okFields.put("algorithms", Map.of("type", "array", "items", algorithmItem));
        final var output = Map.of(
                "oneOf",
                List.of(
                        object(okFields),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                ALGORITHMS_INSPECT,
                "title",
                "Inspect registered AutoMesh algorithms",
                "description",
                "Lists registered AutoMesh algorithms from AutoMeshAlgorithmRegistry along with their declared parameters, presets, current parameter values, and active selection.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true, "openWorldHint", false));
    }

    private static Map<String, Object> configureDefinition() {
        final var props = new LinkedHashMap<String, Object>();
        props.put("action", Map.of("enum", CONFIGURE_ACTIONS));
        props.put("algorithmId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("presetName", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("parameterId", Map.of("type", "string", "minLength", 1, "maxLength", MAX_ID_LENGTH));
        props.put("value", Map.of("type", "string", "maxLength", MAX_VALUE_LENGTH));
        props.put("values", Map.of("type", "object"));
        final var input = Map.of(
                "type", "object", "properties", props, "required", List.of("action"), "additionalProperties", false);
        final var okFields = new LinkedHashMap<String, Object>();
        okFields.put("ok", Map.of("const", true));
        okFields.put("action", Map.of("enum", CONFIGURE_ACTIONS));
        okFields.put("selectedAlgorithmId", Map.of("type", "string", "maxLength", MAX_ID_LENGTH));
        final var output = Map.of(
                "oneOf",
                List.of(
                        Map.of(
                                "type",
                                "object",
                                "properties",
                                okFields,
                                "required",
                                List.of("ok", "action", "selectedAlgorithmId"),
                                "additionalProperties",
                                true),
                        object(Map.of(
                                "ok",
                                Map.of("const", false),
                                "error",
                                Map.of("type", "string", "minLength", 1, "maxLength", MAX_ERROR_LENGTH)))));
        return Map.of(
                "name",
                ALGORITHMS_CONFIGURE,
                "title",
                "Configure registered AutoMesh algorithm selection and parameters",
                "description",
                "Selects a registered AutoMesh algorithm, selects one of its presets, or updates one or more parameter values in session state.",
                "inputSchema",
                input,
                "outputSchema",
                output,
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }
}
