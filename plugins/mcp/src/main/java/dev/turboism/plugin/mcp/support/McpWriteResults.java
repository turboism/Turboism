package dev.turboism.plugin.mcp.support;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.json.Json;
import java.util.*;
import java.util.function.Function;

/** Common bounded wire semantics for retained transactional operation results. */
public final class McpWriteResults {
    /**
     * Handles out.
     *
     * @param id the id
     * @param outcome the outcome
     * @param code the code
     * @param receipt the receipt
     * @param diagnostic the diagnostic
     * @param before the before
     * @param after the after
     * @param verified the verified
     * @return the result
     */
    public static Map<String, Object> out(
            String id,
            String outcome,
            String code,
            Map<String, Object> receipt,
            String diagnostic,
            String before,
            String after,
            boolean verified) {
        var map = new LinkedHashMap<String, Object>();
        map.put(
                "ok",
                Set.of("APPLIED", "NO_CHANGE", "APPLIED_WITH_READBACK_WARNING").contains(outcome));
        map.put("operationId", id);
        map.put("outcome", outcome);
        map.put("code", code);
        map.put("receipt", receipt);
        map.put("diagnosticId", diagnostic);
        map.put("beforeHash", before);
        map.put("expectedAfterHash", after);
        map.put("readbackVerified", verified);
        return Collections.unmodifiableMap(map);
    }

    /**
     * Handles receipt.
     *
     * @param r the r
     * @return the result
     */
    public static Map<String, Object> receipt(AuthoringTransactionReceipt r) {
        var m = new LinkedHashMap<String, Object>();
        m.put("transactionId", r.transactionId());
        m.put("historyEntryId", r.historyEntryId().orElse(null));
        m.put("label", r.label());
        m.put("historyBefore", history(r.historyBefore()));
        m.put("historyAfter", history(r.historyAfter()));
        return Collections.unmodifiableMap(m);
    }

    private static Map<String, Object> history(dev.turboism.sdk.cubism.history.HistorySnapshot h) {
        return Map.of(
                "generation",
                h.generation(),
                "revision",
                h.revision(),
                "documentBindingId",
                h.documentBindingId(),
                "managerBindingId",
                h.managerBindingId());
    }

    /**
     * Handles envelope.
     *
     * @param value the value
     * @return the result
     */
    public static Map<String, Object> envelope(Map<String, Object> value) {
        var safe = McpJsonSupport.encodable(value);
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent",
                safe,
                "isError",
                !Boolean.TRUE.equals(value.get("ok")));
    }

    /**
     * Wraps {@code output} as an MCP tool result whose error flag the caller decides, for tools that
     * report a failure through a non-{@code ok} field.
     * @param output the output
     * @param error the error
     * @return the result
     */
    public static Map<String, Object> toolResult(final Map<String, Object> output, final boolean error) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return McpSchemas.linked(
                McpSchemas.entry(
                        "content",
                        List.of(McpSchemas.linked(
                                McpSchemas.entry("type", "text"), McpSchemas.entry("text", Json.stringify(safe))))),
                McpSchemas.entry("structuredContent", safe),
                McpSchemas.entry("isError", error));
    }

    /**
     * Handles digest.
     *
     * @param value the value
     * @return the result
     */
    public static String digest(Object value) {
        return McpDigests.canonicalJsonSha256Hex(value);
    }

    /**
     * Counts retained entries owned by {@code session} so separate sessions keep isolated budgets.
     *
     * @param <K> the map key type
     * @param store the store
     * @param sessionExtractor the session extractor
     * @param session the session
     * @return the result
     */
    public static <K> int sessionEntryCount(
            final Map<K, ?> store, final Function<K, String> sessionExtractor, final String session) {
        int count = 0;
        for (final K key : store.keySet()) {
            if (Objects.equals(sessionExtractor.apply(key), session)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Handles schema.
     *
     * @return the result
     */
    public static Map<String, Object> schema() {
        var history = object(Map.of(
                "generation",
                Map.of("type", "integer"),
                "revision",
                Map.of("type", "integer"),
                "documentBindingId",
                Map.of("type", "string"),
                "managerBindingId",
                Map.of("type", "string")));
        var receipt = object(Map.of(
                "transactionId",
                id(),
                "historyEntryId",
                nullable(),
                "label",
                id(),
                "historyBefore",
                history,
                "historyAfter",
                history));
        var fields = new LinkedHashMap<String, Object>();
        fields.put("ok", Map.of("type", "boolean"));
        fields.put("operationId", Map.of("type", "string", "maxLength", 128));
        fields.put(
                "outcome",
                Map.of(
                        "enum",
                        List.of(
                                "RUNNING",
                                "APPLIED",
                                "NO_CHANGE",
                                "NOT_APPLIED",
                                "ROLLED_BACK",
                                "OUTCOME_UNKNOWN",
                                "APPLIED_WITH_READBACK_WARNING")));
        fields.put("code", id());
        fields.put("receipt", Map.of("oneOf", List.of(receipt, Map.of("type", "null"))));
        fields.put("diagnosticId", nullable());
        fields.put("beforeHash", nullable());
        fields.put("expectedAfterHash", nullable());
        fields.put("readbackVerified", Map.of("type", "boolean"));
        return object(fields);
    }

    private static Map<String, Object> id() {
        return Map.of("type", "string", "minLength", 1, "maxLength", 4096);
    }

    private static Map<String, Object> nullable() {
        return Map.of("type", List.of("string", "null"));
    }
}
