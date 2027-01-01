package dev.turboism.shell.market;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/** Queued operation records, batch state tracking, and summary formatters for {@link MarketOperationCoordinator}. */
final class MarketBulkBatchSupport {

    private MarketBulkBatchSupport() {}

    record QueuedOperation(
            String pluginId,
            String displayName,
            DownloadControl downloadControl,
            Supplier<CompletionStage<OperationResult>> action,
            Runnable onRetry,
            boolean bulkItem,
            BulkBatchState batch) {}

    static final class BulkBatchState {
        final int total;
        final boolean abortOnFailure;
        final String targetDisplayName;
        int completed;
        int succeeded;
        int failed;
        int cancelled;
        boolean pendingRecoveryBlocked;
        String abortedByStepName;
        boolean abortedDueToCancellation;

        BulkBatchState(final int total, final boolean abortOnFailure, final String targetDisplayName) {
            this.total = total;
            this.abortOnFailure = abortOnFailure;
            this.targetDisplayName = targetDisplayName;
        }
    }

    static String formatBatchSummary(final PluginLocalization i18n, final BulkBatchState batch) {
        if (batch.abortOnFailure) {
            if (batch.failed == 0 && batch.cancelled == 0) {
                return i18n.format("market.dependencies.completed", batch.targetDisplayName, batch.succeeded);
            }
            final String failedStep =
                    batch.abortedByStepName != null ? batch.abortedByStepName : batch.targetDisplayName;
            if (batch.abortedDueToCancellation) {
                return i18n.format("market.dependencies.cancelled", batch.targetDisplayName, failedStep);
            }
            return i18n.format("market.dependencies.aborted", batch.targetDisplayName, failedStep);
        }
        return formatBulkSummary(i18n, batch);
    }

    static String formatBulkSummary(final PluginLocalization i18n, final BulkBatchState batch) {
        if (batch.failed == 0 && batch.cancelled == 0) {
            return i18n.format("market.bulk.summary", batch.succeeded, batch.total);
        }
        return i18n.format(
                "market.bulk.summary.with-issues", batch.succeeded, batch.total, batch.failed, batch.cancelled);
    }

    static int countAvailableUpdates(final MarketSnapshot snapshot) {
        if (snapshot == null) {
            return 0;
        }
        int count = 0;
        for (CatalogPlugin plugin : snapshot.catalog().plugins()) {
            final PluginMarketStatus st = snapshot.statuses().get(plugin.id());
            if (st != null
                    && st.type() == StatusType.UPDATE_AVAILABLE
                    && st.targetRelease().isPresent()) {
                count++;
            }
        }
        return count;
    }
}
