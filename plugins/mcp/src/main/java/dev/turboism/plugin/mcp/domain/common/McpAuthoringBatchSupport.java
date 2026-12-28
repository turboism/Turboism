package dev.turboism.plugin.mcp.domain.common;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Domain-layer batch authoring scope and transaction helpers. */
public final class McpAuthoringBatchSupport {

    private McpAuthoringBatchSupport() {}

    /**
     * Resolves the active authoring context and rejects mismatched optional {@code documentId}/{@code modelId}.
     *
     * @param context the context supplier
     * @param args the tool arguments
     * @return the validated authoring context
     */
    public static McpStoredAuthoringDomain.Context requireAuthoringScope(
            final Supplier<McpStoredAuthoringDomain.Context> context, final Map<String, Object> args) {
        final var current = context.get();
        if (args.containsKey("documentId")
                && !McpDomainSupport.text(args.get("documentId"), McpDomainSupport.ID_LIMIT)
                        .equals(current.binding().get("documentId"))) {
            throw new McpDomainSupport.Stale();
        }
        if (args.containsKey("modelId")
                && !McpDomainSupport.text(args.get("modelId"), McpDomainSupport.ID_LIMIT)
                        .equals(current.binding().get("modelId"))) {
            throw new McpDomainSupport.Stale();
        }
        return current;
    }

    /**
     * Executes a batch of parsed operations in one Undo authoring transaction and formats the standard
     * batch result envelope.
     *
     * @param <T> the parsed operation type
     * @param cubism the Cubism facade
     * @param context the authoring context supplier
     * @param args the tool arguments
     * @param label the Undo transaction label
     * @param failurePrefix the failure message prefix
     * @param ops the parsed operations
     * @param applier the per-operation applier
     * @return the standard MCP write result envelope
     */
    public static <T> Map<String, Object> executeBatchAuthoringTransaction(
            final CubismFacade cubism,
            final Supplier<McpStoredAuthoringDomain.Context> context,
            final Map<String, Object> args,
            final String label,
            final String failurePrefix,
            final List<T> ops,
            final BiConsumer<CubismModel, T> applier) {
        final int[] appliedCount = new int[1];
        final int[] currentIndex = new int[] {-1};
        final RuntimeException[] innerFailure = new RuntimeException[1];
        final var tx = McpTransactionDomain.executeOrJoin(
                cubism.authoringTransactions(), AuthoringTransactionOptions.of(label), () -> {
                    try {
                        final CubismModel model =
                                requireAuthoringScope(context, args).model();
                        for (int idx = 0; idx < ops.size(); idx++) {
                            currentIndex[0] = idx;
                            applier.accept(model, ops.get(idx));
                            appliedCount[0]++;
                        }
                        return Boolean.TRUE;
                    } catch (RuntimeException ex) {
                        innerFailure[0] = ex;
                        throw ex;
                    }
                });
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("ok", tx.successful());
        result.put("appliedCount", appliedCount[0]);
        result.put("transactionOutcome", tx.outcome().name());
        result.put("state", context.get().binding());
        if (!tx.successful()) {
            result.put(
                    "error",
                    innerFailure[0] != null
                            ? McpDomainSupport.errorCode(
                                    innerFailure[0], tx.outcome().name())
                            : tx.outcome().name());
            final String detail = innerFailure[0] != null
                    ? "op[" + currentIndex[0] + "] "
                            + innerFailure[0].getClass().getSimpleName() + ": " + innerFailure[0].getMessage()
                    : tx.outcome().name();
            result.put("message", failurePrefix + " (" + tx.outcome().name() + "): " + detail);
        }
        return McpWriteResults.envelope(result);
    }
}
