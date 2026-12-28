package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.wave1Error;
import static dev.turboism.plugin.mcp.support.McpExpectedState.matchesStrictWave1State;
import static dev.turboism.plugin.mcp.support.McpExpectedState.parseStrictWave1State;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.model.CubismModel;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Package-private stateless execution skeleton for Wave 1 native extension MCP domains:
 * unknown-argument checking, strict {@code expectedState} verification, {@code STANDALONE_NATIVE_UNDO}
 * envelope assembly, and graceful post-write readback degradation.
 */
public final class McpExtensionToolSupport {

    private static final String STANDALONE_NATIVE_UNDO = "STANDALONE_NATIVE_UNDO";

    private McpExtensionToolSupport() {}

    /** ApplyHeader definition for apply header. */
    public record ApplyHeader(Map<String, Object> expectedState, String operation) {}

    /**
     * Handles require allowed keys.
     *
     * @param args args
     * @param allowedKeys allowed keys
     * @param toolLabel tool label
     */
    public static void requireAllowedKeys(
            final Map<String, Object> args, final Set<String> allowedKeys, final String toolLabel) {
        if (!allowedKeys.containsAll(args.keySet())) {
            throw new IllegalArgumentException("Unknown argument in " + toolLabel);
        }
    }

    /**
     * Handles parse apply header.
     *
     * @param args args
     * @param allowedKeys allowed keys
     * @param toolLabel tool label
     * @param allowedOperations allowed operations
     * @return result of parse apply header
     */
    public static ApplyHeader parseApplyHeader(
            final Map<String, Object> args,
            final Set<String> allowedKeys,
            final String toolLabel,
            final List<String> allowedOperations) {
        requireAllowedKeys(args, allowedKeys, toolLabel);
        final Map<String, Object> expectedState = parseStrictWave1State(args.get("expectedState"));
        final String operation = requiredText(args, "operation");
        if (!allowedOperations.contains(operation)) {
            throw new IllegalArgumentException("operation must be one of " + String.join(", ", allowedOperations));
        }
        return new ApplyHeader(expectedState, operation);
    }

    /**
     * Handles read.
     *
     * @param args args
     * @param allowedKeys allowed keys
     * @param toolLabel tool label
     * @param contextSupplier context supplier
     * @param payloadPopulator payload populator
     * @param errorMapper error mapper
     * @return result of read
     */
    public static Map<String, Object> read(
            final Map<String, Object> args,
            final Set<String> allowedKeys,
            final String toolLabel,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier,
            final BiConsumer<CubismModel, Map<String, Object>> payloadPopulator,
            final Function<RuntimeException, Map<String, Object>> errorMapper) {
        try {
            requireAllowedKeys(args, allowedKeys, toolLabel);
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            payloadPopulator.accept(active.model(), output);
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return errorMapper.apply(failure);
        }
    }

    /**
     * Handles execute strict apply.
     *
     * @param contextSupplier context supplier
     * @param expectedState expected state
     * @param readToolLabel read tool label
     * @param operation operation
     * @param identifierFields identifier fields
     * @param mutator mutator
     * @param readbackPopulator readback populator
     * @return result of execute strict apply
     */
    public static Map<String, Object> executeStrictApply(
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier,
            final Map<String, Object> expectedState,
            final String readToolLabel,
            final String operation,
            final Map<String, Object> identifierFields,
            final Consumer<CubismModel> mutator,
            final BiConsumer<CubismModel, Map<String, Object>> readbackPopulator) {
        final McpStoredAuthoringDomain.Context active = contextSupplier.get();
        if (!matchesStrictWave1State(expectedState, active.binding())) {
            return wave1Error(
                    "STALE_STATE",
                    "Document, model, or history state changed since expectedState was captured; re-read "
                            + readToolLabel
                            + ".");
        }

        mutator.accept(active.model());

        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", operation);
        output.putAll(identifierFields);
        output.put("undoEnvelope", STANDALONE_NATIVE_UNDO);
        try {
            final McpStoredAuthoringDomain.Context after = contextSupplier.get();
            output.put("state", after.binding());
            readbackPopulator.accept(after.model(), output);
        } catch (RuntimeException readbackFailure) {
            output.put("readbackUnavailable", true);
        }
        return envelope(Collections.unmodifiableMap(output));
    }

    /**
     * Handles put bindings.
     *
     * @param output output
     * @param bindings bindings
     */
    public static void putBindings(final Map<String, Object> output, final List<Map<String, Object>> bindings) {
        output.put("bindingCount", bindings.size());
        output.put("bindings", bindings);
    }
}
