package dev.turboism.shell.management;

import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates the event-driven sequential bulk plugin update queue for the
 * installed-plugins dialog.
 */
public final class PluginBulkUpdateCoordinator {

    /** Update candidate discovered from the market snapshot. */
    public record UpdateCandidate(
            PluginCatalog.CatalogPlugin plugin,
            String displayName,
            String installedVersion,
            PluginCatalog.CatalogRelease targetRelease,
            String readmeUrl) {}

    /** Callbacks back into the owning plugins window. */
    public interface Host extends PluginFeedbackSink {
        /**
         * Shows the bulk-update preview dialog and returns the user-selected candidates.
         *
         * @param candidates discovered update candidates
         * @return selected candidates to apply, or empty if cancelled
         */
        Optional<List<UpdateCandidate>> confirmPreview(List<UpdateCandidate> candidates);

        /**
         * Prompts the user to confirm custom permissions for non-official update candidates.
         *
         * @param selectedWithPermissions selected non-official candidates declaring permissions
         * @return {@code true} if the user approved the permissions
         */
        boolean confirmPermissionsIfCustom(List<UpdateCandidate> selectedWithPermissions);
    }

    private static final String PLUGINS_UPDATES_UNAVAILABLE_KEY = "plugins.updates.unavailable";
    private static final String PLUGINS_UPDATES_UP_TO_DATE_KEY = "plugins.updates.up-to-date";
    private static final String MARKET_STATUS_LOADING_KEY = "market.status.loading";
    private static final String MARKET_STATUS_CANCELLED_KEY = "market.status.cancelled";
    private static final String MARKET_BULK_PROGRESS_KEY = "market.bulk.progress";
    private static final String MARKET_BULK_SUMMARY_KEY = "market.bulk.summary";
    private static final String MARKET_BULK_SUMMARY_ISSUES_KEY = "market.bulk.summary.with-issues";

    private final PluginLocalization i18n;
    private final PluginMarketService marketService;
    private final String pluginMarketPageUrl;
    private final Host host;

    private final Deque<BulkUpdateItem> bulkUpdateQueue = new ArrayDeque<>();
    private BulkUpdateSession activeBulkUpdate;
    private volatile boolean bulkCancelRequested;
    private volatile DownloadControl activeBulkDownloadControl;

    /**
     * Creates a bulk-update coordinator for the installed-plugins dialog.
     *
     * @param i18n localization helper for status and progress messages
     * @param marketService optional market service used to query snapshots and download updates
     * @param pluginMarketPageUrl base URL for plugin marketplace pages
     * @param host dialog callbacks for prompts and progress feedback
     */
    public PluginBulkUpdateCoordinator(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final String pluginMarketPageUrl,
            final Host host) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.marketService = marketService;
        this.pluginMarketPageUrl = Objects.requireNonNull(pluginMarketPageUrl, "pluginMarketPageUrl");
        this.host = Objects.requireNonNull(host, "host");
    }

    /** Loads the market snapshot, prompts for confirmation, and applies all selected plugin updates sequentially. */
    public void updateAllPluginsFromDialog() {
        if (host.isClosed() || host.isBusy()) {
            return;
        }
        if (marketService == null) {
            host.showError(i18n.text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::updateAllPluginsFromDialog);
            return;
        }
        host.setOperationBusy(true, i18n.text(MARKET_STATUS_LOADING_KEY));
        try {
            marketService
                    .loadSnapshot(false)
                    .whenComplete((snapshot, failure) -> host.onEdt(() -> {
                        if (host.isClosed()) {
                            return;
                        }
                        if (failure != null || snapshot == null) {
                            host.setOperationBusy(false, null);
                            if (failure != null) {
                                host.showFailure(
                                        PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::updateAllPluginsFromDialog);
                            } else {
                                host.showError(
                                        i18n.text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::updateAllPluginsFromDialog);
                            }
                            return;
                        }
                        final List<UpdateCandidate> previewItems = new ArrayList<>();
                        final Locale displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
                        final String baseUrl =
                                pluginMarketPageUrl.endsWith("/") ? pluginMarketPageUrl : pluginMarketPageUrl + "/";
                        for (PluginCatalog.CatalogPlugin plugin :
                                snapshot.catalog().plugins()) {
                            final PluginMarketStatus status =
                                    snapshot.statuses().get(plugin.id());
                            if (status != null
                                    && status.type() == StatusType.UPDATE_AVAILABLE
                                    && status.targetRelease().isPresent()) {
                                final PluginCatalog.CatalogRelease release =
                                        status.targetRelease().get();
                                final String displayName = PluginMarketService.localizePlugin(plugin, displayLocale)
                                        .name();
                                previewItems.add(new UpdateCandidate(
                                        plugin,
                                        displayName,
                                        status.installedVersion().orElse(""),
                                        release,
                                        baseUrl + plugin.slug()));
                            }
                        }
                        if (previewItems.isEmpty()) {
                            host.setOperationBusy(false, null);
                            host.showSuccess(i18n.text(PLUGINS_UPDATES_UP_TO_DATE_KEY));
                            return;
                        }
                        final Optional<List<UpdateCandidate>> confirmed = host.confirmPreview(previewItems);
                        if (confirmed.isEmpty() || confirmed.get().isEmpty()) {
                            host.setOperationBusy(false, i18n.text(MARKET_STATUS_CANCELLED_KEY));
                            return;
                        }
                        final List<BulkUpdateItem> updates = new ArrayList<>();
                        final List<UpdateCandidate> permissionItems = new ArrayList<>();
                        for (UpdateCandidate item : confirmed.get()) {
                            updates.add(new BulkUpdateItem(item.plugin(), item.displayName(), item.targetRelease()));
                            if (!item.plugin().isOfficial()
                                    && !item.targetRelease().permissions().isEmpty()) {
                                permissionItems.add(item);
                            }
                        }
                        if (!permissionItems.isEmpty() && !host.confirmPermissionsIfCustom(permissionItems)) {
                            host.setOperationBusy(false, i18n.text(MARKET_STATUS_CANCELLED_KEY));
                            return;
                        }
                        bulkCancelRequested = false;
                        bulkUpdateQueue.clear();
                        bulkUpdateQueue.addAll(updates);
                        activeBulkUpdate = new BulkUpdateSession(updates.size());
                        drainNextBulkUpdate();
                    }));
        } catch (RuntimeException failure) {
            host.setOperationBusy(false, null);
            host.showFailure(PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::updateAllPluginsFromDialog);
        }
    }

    /** Requests cancellation of the active download and remaining queued bulk updates. */
    public void cancelBulkUpdates() {
        bulkCancelRequested = true;
        final DownloadControl control = activeBulkDownloadControl;
        if (control != null) {
            control.cancel();
        }
    }

    private void drainNextBulkUpdate() {
        if (host.isClosed()) {
            bulkUpdateQueue.clear();
            activeBulkUpdate = null;
            return;
        }
        final BulkUpdateSession session = activeBulkUpdate;
        if (session == null) {
            host.setOperationBusy(false, null);
            return;
        }
        if (bulkCancelRequested || bulkUpdateQueue.isEmpty()) {
            if (bulkCancelRequested && !bulkUpdateQueue.isEmpty()) {
                session.cancelled += bulkUpdateQueue.size();
                bulkUpdateQueue.clear();
            }
            activeBulkUpdate = null;
            activeBulkDownloadControl = null;
            host.setOperationBusy(false, null);
            if (session.failed > 0 || session.cancelled > 0) {
                final String summary = i18n.format(
                        MARKET_BULK_SUMMARY_ISSUES_KEY,
                        session.applied,
                        session.total,
                        session.failed,
                        session.cancelled);
                if (session.failed > 0) {
                    host.showError(summary, null);
                } else {
                    host.showIdle(summary);
                }
            } else {
                final String summary = i18n.format(MARKET_BULK_SUMMARY_KEY, session.applied, session.total);
                host.showSuccess(summary);
            }
            host.refreshPluginsPreservingFeedback();
            return;
        }
        final BulkUpdateItem item = bulkUpdateQueue.pollFirst();
        final int currentIndex = session.completed() + 1;
        final String progressPrefix =
                i18n.format(MARKET_BULK_PROGRESS_KEY, currentIndex, session.total, item.displayName());
        final DownloadControl downloadControl = new DownloadControl();
        activeBulkDownloadControl = downloadControl;
        host.showBusy(progressPrefix, this::cancelBulkUpdates);
        marketService
                .installOrUpdate(
                        item.plugin(),
                        item.release(),
                        downloadControl,
                        progress -> host.onEdt(() -> {
                            if (host.isClosed() || activeBulkUpdate != session) {
                                return;
                            }
                            final long total = progress.totalBytes();
                            if (total > 0) {
                                final int itemPct =
                                        Math.toIntExact(Math.min(100L, (progress.receivedBytes() * 100L) / total));
                                final int overallPct = Math.min(
                                        100, ((session.completed() * 100) + itemPct) / Math.max(1, session.total));
                                host.showProgress(progressPrefix, overallPct, this::cancelBulkUpdates);
                            } else {
                                host.showBusy(progressPrefix, this::cancelBulkUpdates);
                            }
                        }))
                .whenComplete((result, failure) -> host.onEdt(() -> {
                    activeBulkDownloadControl = null;
                    if (host.isClosed()) {
                        return;
                    }
                    if (downloadControl.isCancelled() || bulkCancelRequested) {
                        if (result != null && result.accepted()) {
                            session.applied++;
                        } else {
                            session.cancelled++;
                        }
                    } else if (failure != null || result == null || !result.accepted()) {
                        session.failed++;
                    } else {
                        session.applied++;
                    }
                    drainNextBulkUpdate();
                }));
    }

    private record BulkUpdateItem(
            PluginCatalog.CatalogPlugin plugin, String displayName, PluginCatalog.CatalogRelease release) {}

    private static final class BulkUpdateSession {
        final int total;
        int applied;
        int failed;
        int cancelled;

        BulkUpdateSession(final int total) {
            this.total = total;
        }

        int completed() {
            return applied + failed + cancelled;
        }
    }
}
