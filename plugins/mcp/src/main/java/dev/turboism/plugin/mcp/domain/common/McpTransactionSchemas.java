package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;
import static java.util.Map.entry;

import dev.turboism.plugin.mcp.geometry.pose.McpPreCommitGeometryGate;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Package-private schema and payload builders for {@link McpTransactionDomain}.
 */
final class McpTransactionSchemas {

    private McpTransactionSchemas() {}

    static boolean valueDepthExceeds(final Object value, final int maximum) {
        return valueDepthExceeds(value, maximum, 0);
    }

    static boolean valueDepthExceeds(final Object value, final int maximum, final int depth) {
        if (depth > maximum) return true;
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (valueDepthExceeds(entry.getValue(), maximum, depth + 1)) return true;
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                if (valueDepthExceeds(item, maximum, depth + 1)) return true;
            }
        }
        return false;
    }

    static Object deepCopy(final Object value) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, item) -> copy.put(String.valueOf(key), deepCopy(item)));
            return Collections.unmodifiableMap(copy);
        }
        if (value instanceof List<?> list) {
            final List<Object> copy = new ArrayList<>(list.size());
            for (Object item : list) copy.add(deepCopy(item));
            return List.copyOf(copy);
        }
        return value;
    }

    static Map<String, Object> transactionOutput(
            final AuthoringTransactionResult<List<Map<String, Object>>> result,
            final List<Map<String, Object>> executed,
            final McpPreCommitGeometryGate.SafetyReport safetyReport,
            final McpPreCommitGeometryGate.GeometrySafetyRejectedException geometryRejected,
            final McpPreCommitGeometryGate.Policy policy) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", result.successful());
        output.put("outcome", result.outcome().name());
        output.put("steps", List.copyOf(executed));
        result.receipt().ifPresent(receipt -> output.put("receipt", receiptPayload(receipt)));
        if (geometryRejected != null) {
            output.put("code", McpPreCommitGeometryGate.ERROR_CODE);
            output.put("diagnosticId", result.diagnosticId().orElse("mcp.transaction.geometry_safety_rejected"));
            output.put("safetyReport", geometryRejected.report().toMap());
        } else {
            result.diagnosticId().ifPresent(id -> output.put("diagnosticId", id));
            if (safetyReport != null) {
                output.put(
                        "safetyReport",
                        policy == McpPreCommitGeometryGate.Policy.WARN_ONLY && !safetyReport.safe()
                                ? safetyReport.toMap()
                                : safetyReport.toSummaryMap());
            }
        }
        return Collections.unmodifiableMap(output);
    }

    static Map<String, Object> receiptPayload(final AuthoringTransactionReceipt receipt) {
        final Map<String, Object> value = new LinkedHashMap<>();
        value.put("transactionId", receipt.transactionId());
        value.put("label", receipt.label());
        value.put("historyBefore", historyPayload(receipt.historyBefore()));
        value.put("historyAfter", historyPayload(receipt.historyAfter()));
        receipt.historyEntryId().ifPresent(id -> value.put("historyEntryId", id));
        return Collections.unmodifiableMap(value);
    }

    private static Map<String, Object> historyPayload(final HistorySnapshot snapshot) {
        return immutableMap(
                entry("availability", snapshot.availability().name()),
                entry("generation", snapshot.generation()),
                entry("revision", snapshot.revision()),
                entry("position", snapshot.position()),
                entry("canUndo", snapshot.canUndo()),
                entry("canRedo", snapshot.canRedo()));
    }

    static Map<String, Object> toolDefinition() {
        return immutableMap(
                entry("name", McpTransactionDomain.TRANSACTION_EXECUTE),
                entry("title", "Execute authoring transaction"),
                entry(
                        "description",
                        "Executes up to 64 explicitly transaction-eligible read and "
                                + "undoable-write tools inside one synchronous authoring transaction. A reference "
                                + "object has the form {\"$ref\":{\"step\":\"id\",\"pointer\":\"/path\"}}."),
                entry("inputSchema", transactionInputSchema()),
                entry("outputSchema", transactionOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    static Map<String, Object> transactionInputSchema() {
        final Map<String, Object> step = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry(
                                        "id",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("pattern", McpTransactionDomain.STEP_ID.pattern()))),
                                entry("tool", immutableMap(entry("type", "string"), entry("minLength", 1))),
                                entry("arguments", immutableMap(entry("type", "object"))))),
                entry("required", List.of("id", "tool")),
                entry("additionalProperties", false));
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry(
                                        "label",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("minLength", 1),
                                                entry("maxLength", AuthoringTransactionOptions.MAX_LABEL_LENGTH))),
                                entry(
                                        "steps",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("minItems", 1),
                                                entry("maxItems", McpTransactionDomain.MAX_STEPS),
                                                entry("items", step))),
                                entry("geometrySafety", McpPreCommitGeometryGate.policyInputSchema()))),
                entry("required", List.of("label", "steps")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> historySnapshotOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("availability", immutableMap(entry("type", "string"))),
                                entry("generation", immutableMap(entry("type", "integer"))),
                                entry("revision", immutableMap(entry("type", "integer"))),
                                entry("position", immutableMap(entry("type", "integer"))),
                                entry("canUndo", immutableMap(entry("type", "boolean"))),
                                entry("canRedo", immutableMap(entry("type", "boolean"))))),
                entry("required", List.of("availability", "generation", "revision", "position", "canUndo", "canRedo")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> receiptOutputSchema() {
        final Map<String, Object> history = historySnapshotOutputSchema();
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("transactionId", immutableMap(entry("type", "string"))),
                                entry("label", immutableMap(entry("type", "string"))),
                                entry("historyBefore", history),
                                entry("historyAfter", history),
                                entry("historyEntryId", immutableMap(entry("type", "string"))))),
                entry("required", List.of("transactionId", "label", "historyBefore", "historyAfter")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> executedStepOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("id", immutableMap(entry("type", "string"))),
                                entry("tool", immutableMap(entry("type", "string"))),
                                entry("output", immutableMap(entry("type", "object"))),
                                entry("diagnosticId", immutableMap(entry("type", "string"))))),
                entry("required", List.of("id", "tool", "output")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> transactionOutputSchema() {
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry(
                                        "outcome",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry(
                                                        "enum",
                                                        List.of(
                                                                "COMMITTED",
                                                                "NO_CHANGE",
                                                                "ROLLED_BACK",
                                                                "REJECTED_STALE",
                                                                "REJECTED_SCOPE",
                                                                "UNAVAILABLE",
                                                                "RECOVERY_FAILED",
                                                                "REJECTED_REQUEST")))),
                                entry(
                                        "steps",
                                        immutableMap(
                                                entry("type", "array"), entry("items", executedStepOutputSchema()))),
                                entry("receipt", receiptOutputSchema()),
                                entry("diagnosticId", immutableMap(entry("type", "string"))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("safetyReport", McpPreCommitGeometryGate.safetyReportSchema()))),
                entry("required", List.of("ok", "outcome", "steps")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> readBatchToolDefinition() {
        return immutableMap(
                entry("name", McpTransactionDomain.TRANSACTION_READ_BATCH),
                entry("title", "Execute read-only snapshot batch"),
                entry(
                        "description",
                        "Executes 1 to 32 read-only, transaction-eligible MCP tools inside a single UI-thread "
                                + "snapshot frame with optional backward $ref JSON-pointer references and consistent "
                                + "state verification. Strictly read-only; never mutates model state or Undo history."),
                entry("inputSchema", readBatchInputSchema()),
                entry("outputSchema", readBatchOutputSchema()),
                entry(
                        "annotations",
                        immutableMap(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    static Map<String, Object> readBatchInputSchema() {
        final Map<String, Object> step = immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry(
                                        "id",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("pattern", McpTransactionDomain.STEP_ID.pattern()))),
                                entry("tool", immutableMap(entry("type", "string"), entry("minLength", 1))),
                                entry("arguments", immutableMap(entry("type", "object"))))),
                entry("required", List.of("id", "tool")),
                entry("additionalProperties", false));
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry(
                                        "steps",
                                        immutableMap(
                                                entry("type", "array"),
                                                entry("minItems", 1),
                                                entry("maxItems", McpTransactionDomain.MAX_READ_BATCH_STEPS),
                                                entry("items", step))),
                                entry("expectedState", McpExpectedState.schema()))),
                entry("required", List.of("steps")),
                entry("additionalProperties", false));
    }

    static Map<String, Object> readBatchOutputSchema() {
        final Map<String, Object> nullableState =
                immutableMap(entry("oneOf", List.of(McpExpectedState.schema(), immutableMap(entry("type", "null")))));
        return immutableMap(
                entry("type", "object"),
                entry(
                        "properties",
                        immutableMap(
                                entry("ok", immutableMap(entry("type", "boolean"))),
                                entry(
                                        "outcome",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry(
                                                        "enum",
                                                        List.of(
                                                                "COMPLETED",
                                                                "STEP_FAILED",
                                                                "REJECTED_STALE",
                                                                "REJECTED_REQUEST")))),
                                entry("state", nullableState),
                                entry(
                                        "steps",
                                        immutableMap(
                                                entry("type", "array"), entry("items", executedStepOutputSchema()))),
                                entry("code", immutableMap(entry("type", "string"))),
                                entry("diagnosticId", immutableMap(entry("type", "string"))),
                                entry("message", immutableMap(entry("type", "string"))))),
                entry("required", List.of("ok", "outcome", "steps")),
                entry("additionalProperties", false));
    }
}
