package dev.turboism.shell.market;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.CatalogPluginLocalized;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlan;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlanStep;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Coordinates Plugin Market install, update, rollback, dependency-chain, and bulk-update operation
 * queues on the Swing EDT without polling loops or timers.
 */
public final class MarketOperationCoordinator {

    private static final int MAX_OPERATION_QUEUE_SIZE = 64;

    /** Per-plugin operation lifecycle phase tracked by the coordinator. */
    public enum OperationPhase {
        /** No operation is active or queued for the plugin. */
        IDLE,
        /** Checking dependent plugins before confirming a rollback. */
        ROLLBACK_PREFLIGHT,
        /** Operation is queued waiting for earlier operations to finish. */
        QUEUED,
        /** Operation is actively executing. */
        RUNNING
    }

    /**
     * Candidate plugin update presented in the bulk-update preview.
     *
     * @param plugin catalog plugin metadata
     * @param localized localized plugin name and summary
     * @param installedVersion currently installed version string
     * @param release target release to install
     */
    public record UpdateCandidate(
            CatalogPlugin plugin, CatalogPluginLocalized localized, String installedVersion, CatalogRelease release) {}

    /** Host callbacks back into the owning Plugin Market window. */
    public interface Host {
        /**
         * Schedules a UI task on the Swing Event Dispatch Thread.
         *
         * @param task action to execute on the EDT
         */
        void runOnEdt(Runnable task);

        /**
         * Returns the current window lifecycle generation used to ignore stale callbacks after close.
         *
         * @return current window generation
         */
        long currentWindowGeneration();

        /**
         * Increments and returns the next catalog refresh generation identifier.
         *
         * @return newly allocated refresh generation
         */
        long nextRefreshGeneration();

        /**
         * Returns the active catalog refresh generation identifier.
         *
         * @return current refresh generation
         */
        long currentRefreshGeneration();

        /**
         * Returns the most recently loaded market snapshot, or {@code null} if none is loaded.
         *
         * @return current market snapshot, or {@code null}
         */
        MarketSnapshot currentSnapshot();

        /**
         * Returns the identifier of the currently selected plugin, or {@code null} if none.
         *
         * @return selected plugin identifier, or {@code null}
         */
        String selectedPluginId();

        /**
         * Returns whether the detail container is initialized and ready for refresh.
         *
         * @return {@code true} if the detail container exists
         */
        boolean hasDetailContainer();

        /** Re-renders the currently selected plugin detail pane. */
        void refreshSelectedDetail();

        /** Updates the enabled state and badge text of the "Update All" button. */
        void updateUpdateAllButton();

        /**
         * Returns whether the feedback banner is mounted and available.
         *
         * @return {@code true} if feedback UI is available
         */
        boolean hasFeedback();

        /**
         * Returns the current text displayed in the feedback status banner.
         *
         * @return current feedback status text
         */
        String feedbackStatusText();

        /**
         * Displays an indeterminate busy indicator with an optional cancel callback.
         *
         * @param message localized status message
         * @param onCancel optional cancel callback
         */
        void showBusy(String message, Runnable onCancel);

        /**
         * Displays a determinate progress indicator with an optional cancel callback.
         *
         * @param message localized status message
         * @param percent completion percentage from 0 to 100
         * @param onCancel optional cancel callback
         */
        void showProgress(String message, int percent, Runnable onCancel);

        /**
         * Displays a neutral idle status message.
         *
         * @param message localized status message
         */
        void showIdle(String message);

        /**
         * Displays a success status message.
         *
         * @param message localized success message
         */
        void showSuccess(String message);

        /**
         * Displays an error message with an optional retry callback.
         *
         * @param message localized error message
         * @param onRetry optional retry callback
         */
        void showError(String message, Runnable onRetry);

        /**
         * Displays an error message with a custom action button.
         *
         * @param message localized error message
         * @param actionLabel localized button label
         * @param action callback invoked when the action button is clicked
         */
        void showErrorWithAction(String message, String actionLabel, Runnable action);

        /**
         * Displays a failure message derived from a thrown exception with a localized fallback key.
         *
         * @param key localization key for the fallback message
         * @param failure underlying failure
         * @param onRetry optional retry callback
         */
        void showFailure(String key, Throwable failure, Runnable onRetry);

        /**
         * Enables or disables the active operation cancel button.
         *
         * @param enabled {@code true} to enable cancellation
         */
        void setCancelEnabled(boolean enabled);

        /**
         * Returns whether a failure indicates pending review or recovery is required.
         *
         * @param failure thrown failure
         * @return {@code true} if pending review or recovery blocks the operation
         */
        boolean isPendingReviewOrRecovery(Throwable failure);

        /**
         * Returns whether a rejection code/message indicates pending review or recovery is required.
         *
         * @param code rejection code
         * @param message rejection message
         * @return {@code true} if pending review or recovery blocks the operation
         */
        boolean isPendingReviewOrRecovery(String code, String message);

        /**
         * Returns whether an operation result represents user cancellation.
         *
         * @param result operation outcome
         * @return {@code true} if cancelled
         */
        boolean isCancellation(OperationResult result);

        /**
         * Formats a failure into a user-facing reason string.
         *
         * @param failure thrown failure
         * @return formatted error message
         */
        String formatFailure(Throwable failure);

        /**
         * Formats a release compatibility detail into a user-facing explanation.
         *
         * @param detail compatibility rejection detail
         * @return formatted compatibility explanation
         */
        String formatCompatibilityDetail(PluginReleaseCompatibility.CompatibilityDetail detail);

        /**
         * Returns whether a callback to open the installed-plugins management dialog is available.
         *
         * @return {@code true} if plugin management can be opened
         */
        boolean hasOpenPluginManagement();

        /** Opens the installed-plugins management dialog. */
        void openPluginManagement();

        /**
         * Handles the outcome of a single plugin operation and updates the feedback banner.
         *
         * @param result operation outcome
         * @param onRetry optional retry callback
         */
        void handleOperationResult(OperationResult result, Runnable onRetry);

        /**
         * Refreshes the market snapshot after one or more operations complete.
         *
         * @param generation refresh generation guard
         * @param feedback summary feedback text to preserve
         * @param successTone {@code true} to display the feedback with success styling
         */
        void refreshSnapshotAfterOperations(long generation, String feedback, boolean successTone);

        /**
         * Prompts the user to confirm rolling back a plugin.
         *
         * @param pluginName localized plugin name
         * @param currentVersion currently installed version
         * @param targetVersion target rollback version
         * @param brokenDependents dependent plugins that may break
         * @return {@code true} if confirmed
         */
        boolean confirmRollback(
                String pluginName, String currentVersion, String targetVersion, List<String> brokenDependents);

        /**
         * Prompts the user to confirm declared permissions for a non-official plugin release.
         *
         * @param plugin catalog plugin metadata
         * @param release target release
         * @return {@code true} if confirmed
         */
        boolean confirmPermissions(CatalogPlugin plugin, CatalogRelease release);

        /**
         * Prompts the user to confirm installing a plugin together with its required dependencies.
         *
         * @param plugin target catalog plugin
         * @param plan resolved dependency install plan
         * @return {@code true} if confirmed
         */
        boolean confirmDependencyInstall(CatalogPlugin plugin, InstallPlan plan);

        /**
         * Asynchronously checks which installed plugins depend on the plugin being rolled back.
         *
         * @param pluginId target plugin identifier
         * @param targetVersion target rollback version
         * @return completion stage yielding names of dependent plugins that would break
         */
        CompletionStage<List<String>> checkRollbackDependents(String pluginId, String targetVersion);

        /**
         * Shows the bulk-update preview dialog and returns the user-selected plugin IDs.
         *
         * @param candidates available update candidates
         * @return selected plugin IDs, or empty if cancelled
         */
        Optional<List<String>> selectBulkUpdatePluginIds(List<UpdateCandidate> candidates);
    }

    private final PluginLocalization i18n;
    private final PluginMarketService marketService;
    private final Locale currentLocale;
    private final Host host;
    private final Map<String, OperationPhase> operationPhases = new HashMap<>();
    private final Deque<QueuedOperation> operationQueue = new ArrayDeque<>();
    private QueuedOperation currentOperation;
    private BulkBatchState activeBulkBatch;
    private DownloadControl currentDownload;

    /**
     * Creates a Plugin Market operation coordinator.
     *
     * @param i18n localization helper for progress and summary messages
     * @param marketService market service executing install, update, and dependency resolution
     * @param currentLocale active UI locale
     * @param host owning window callbacks
     */
    public MarketOperationCoordinator(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final Locale currentLocale,
            final Host host) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.marketService = Objects.requireNonNull(marketService, "marketService");
        this.currentLocale = Objects.requireNonNull(currentLocale, "currentLocale");
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Returns the current operation phase for the specified plugin.
     *
     * @param pluginId plugin identifier
     * @return current operation phase, defaulting to {@link OperationPhase#IDLE}
     */
    public OperationPhase phase(final String pluginId) {
        return operationPhases.getOrDefault(pluginId, OperationPhase.IDLE);
    }

    /**
     * Returns whether the specified plugin has an active or queued operation.
     *
     * @param pluginId plugin identifier
     * @return {@code true} if the plugin is not idle
     */
    public boolean isBusy(final String pluginId) {
        return phase(pluginId) != OperationPhase.IDLE;
    }

    /** Clears all tracked per-plugin operation phases. */
    public void clearPhases() {
        operationPhases.clear();
    }

    /**
     * Returns whether a bulk-update batch is currently in progress.
     *
     * @return {@code true} if a bulk batch is active
     */
    public boolean hasActiveBulkBatch() {
        return activeBulkBatch != null;
    }

    /**
     * Returns whether an operation is currently running.
     *
     * @return {@code true} if an active operation is in flight
     */
    public boolean hasCurrentOperation() {
        return currentOperation != null;
    }

    /**
     * Returns the number of operations waiting in the queue.
     *
     * @return queued operation count
     */
    public int queuedOperationCount() {
        return operationQueue.size();
    }

    private void setPhase(final String pluginId, final OperationPhase phase) {
        if (phase == null || phase == OperationPhase.IDLE) {
            operationPhases.remove(pluginId);
        } else {
            operationPhases.put(pluginId, phase);
        }
    }

    /**
     * Enqueues a single asynchronous plugin operation (such as enable, disable, or uninstall).
     *
     * @param plugin target catalog plugin
     * @param action supplier producing the asynchronous operation stage
     * @param onRetry optional retry callback if the operation fails
     */
    public void runOperation(
            final CatalogPlugin plugin,
            final Supplier<CompletionStage<OperationResult>> action,
            final Runnable onRetry) {
        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        enqueueOperation(new QueuedOperation(plugin.id(), loc.name(), null, action, onRetry, false, null));
    }

    private void enqueueOperation(final QueuedOperation operation) {
        final OperationPhase current = phase(operation.pluginId());
        if (current == OperationPhase.QUEUED || current == OperationPhase.RUNNING) {
            return;
        }
        if (operationQueue.size() >= MAX_OPERATION_QUEUE_SIZE) {
            if (host.hasFeedback()) {
                host.showError(i18n.text("market.bulk.queue-full"), null);
            }
            return;
        }
        setPhase(operation.pluginId(), OperationPhase.QUEUED);
        operationQueue.addLast(operation);
        host.updateUpdateAllButton();
        if (Objects.equals(host.selectedPluginId(), operation.pluginId())) {
            host.refreshSelectedDetail();
        }
        if (currentOperation == null) {
            drainNextOperation();
        }
    }

    private void drainNextOperation() {
        final QueuedOperation next = operationQueue.pollFirst();
        if (next == null) {
            currentOperation = null;
            currentDownload = null;
            host.updateUpdateAllButton();
            return;
        }
        currentOperation = next;
        currentDownload = next.downloadControl();
        setPhase(next.pluginId(), OperationPhase.RUNNING);
        final long generation = host.nextRefreshGeneration();
        final long window = host.currentWindowGeneration();
        final BulkBatchState batch = next.batch() != null ? next.batch() : (next.bulkItem() ? activeBulkBatch : null);
        final Runnable cancelAction = next.downloadControl() != null || !operationQueue.isEmpty() || batch != null
                ? this::cancelActiveAndPendingOperations
                : null;
        if (host.hasFeedback()) {
            if (batch != null) {
                final int index = batch.completed + 1;
                final String progressKey =
                        batch.abortOnFailure ? "market.dependencies.progress" : "market.bulk.progress";
                host.showBusy(i18n.format(progressKey, index, batch.total, next.displayName()), cancelAction);
            } else if (next.downloadControl() != null) {
                host.showBusy(i18n.format("market.status.installing", next.displayName()), cancelAction);
            }
        }
        host.updateUpdateAllButton();
        if (Objects.equals(host.selectedPluginId(), next.pluginId())) {
            host.refreshSelectedDetail();
        }
        try {
            next.action()
                    .get()
                    .whenComplete((result, failure) ->
                            host.runOnEdt(() -> onOperationCompleted(next, result, failure, generation, window)));
        } catch (RuntimeException failure) {
            onOperationCompleted(next, null, failure, generation, window);
        }
    }

    private void onOperationCompleted(
            final QueuedOperation completed,
            final OperationResult result,
            final Throwable failure,
            final long generation,
            final long window) {
        setPhase(completed.pluginId(), OperationPhase.IDLE);
        if (Objects.equals(currentOperation, completed)) {
            currentOperation = null;
        }
        if (currentDownload == completed.downloadControl()) {
            currentDownload = null;
        }
        if (window != host.currentWindowGeneration()) {
            return;
        }
        final BulkBatchState batch =
                completed.batch() != null ? completed.batch() : (completed.bulkItem() ? activeBulkBatch : null);
        if (batch != null) {
            batch.completed++;
            final boolean stepSucceeded;
            final boolean stepCancelled;
            if (failure != null) {
                batch.failed++;
                stepSucceeded = false;
                stepCancelled = false;
                if (host.isPendingReviewOrRecovery(failure)) {
                    batch.pendingRecoveryBlocked = true;
                }
            } else if (host.isCancellation(result)) {
                batch.cancelled++;
                stepSucceeded = false;
                stepCancelled = true;
            } else if (result != null && result.accepted()) {
                batch.succeeded++;
                stepSucceeded = true;
                stepCancelled = false;
            } else {
                batch.failed++;
                stepSucceeded = false;
                stepCancelled = false;
                if (result != null && host.isPendingReviewOrRecovery(result.code(), result.message())) {
                    batch.pendingRecoveryBlocked = true;
                }
            }
            if (!stepSucceeded && batch.abortOnFailure) {
                final int aborted = cancelPendingOperationsForBatch(batch);
                batch.cancelled += aborted;
                batch.abortedByStepName = completed.displayName();
                batch.abortedDueToCancellation = stepCancelled;
            }
            if (hasQueuedOperationsForBatch(batch)) {
                drainNextOperation();
                return;
            }
            if (activeBulkBatch == batch) {
                activeBulkBatch = null;
            }
            final String summary = formatBatchSummary(batch);
            final boolean allSucceeded = batch.failed == 0 && batch.cancelled == 0;
            if (host.hasFeedback()) {
                if (allSucceeded) {
                    host.showSuccess(summary);
                } else if (batch.pendingRecoveryBlocked && host.hasOpenPluginManagement()) {
                    host.showErrorWithAction(
                            summary + " " + i18n.text("updates.error.pending_recovery_required"),
                            i18n.text("updates.plugins.open-management"),
                            host::openPluginManagement);
                } else {
                    host.showError(summary, null);
                }
            }
            host.updateUpdateAllButton();
            host.refreshSelectedDetail();
            if (!operationQueue.isEmpty()) {
                drainNextOperation();
                return;
            }
            if (batch.succeeded > 0 && host.currentSnapshot() != null) {
                host.refreshSnapshotAfterOperations(generation, summary, allSucceeded);
            }
            return;
        }

        if (!operationQueue.isEmpty()) {
            drainNextOperation();
            return;
        }
        if (generation != host.currentRefreshGeneration()) {
            host.updateUpdateAllButton();
            if (Objects.equals(host.selectedPluginId(), completed.pluginId())) {
                host.refreshSelectedDetail();
            }
            return;
        }
        if (failure != null) {
            if (host.hasFeedback()) {
                if (host.isPendingReviewOrRecovery(failure) && host.hasOpenPluginManagement()) {
                    final String reason = host.formatFailure(failure);
                    host.showErrorWithAction(
                            i18n.format("market.status.install-failed", reason),
                            i18n.text("updates.plugins.open-management"),
                            host::openPluginManagement);
                } else {
                    host.showFailure("market.status.install-failed", failure, completed.onRetry());
                }
            }
            host.updateUpdateAllButton();
            host.refreshSelectedDetail();
            return;
        }
        host.handleOperationResult(result, completed.onRetry());
        host.updateUpdateAllButton();
        host.refreshSelectedDetail();
        if (result != null && result.accepted() && host.currentSnapshot() != null) {
            final String feedback = host.hasFeedback() ? host.feedbackStatusText() : " ";
            host.refreshSnapshotAfterOperations(generation, feedback, true);
        }
    }

    /** Cancels all queued operations and requests cancellation of the active download, updating UI feedback. */
    public void cancelActiveAndPendingOperations() {
        final int pendingCancelled = cancelPendingOperationsOnly();
        if (activeBulkBatch != null && pendingCancelled > 0) {
            activeBulkBatch.cancelled += pendingCancelled;
        }
        final DownloadControl active = currentDownload;
        if (active != null) {
            final boolean cancelled = active.cancel();
            if (host.hasFeedback()) {
                host.setCancelEnabled(false);
                host.showBusy(i18n.text(cancelled ? "market.status.cancelling" : "market.status.applying"), null);
            }
        }
        host.updateUpdateAllButton();
    }

    /** Silently cancels all queued and active operations and clears bulk-batch state on window close. */
    public void cancelAllQueuedOperations() {
        cancelPendingOperationsOnly();
        if (currentDownload != null) {
            currentDownload.cancel();
        }
        activeBulkBatch = null;
    }

    private int cancelPendingOperationsOnly() {
        int count = 0;
        while (!operationQueue.isEmpty()) {
            final QueuedOperation pending = operationQueue.pollFirst();
            setPhase(pending.pluginId(), OperationPhase.IDLE);
            if (pending.downloadControl() != null) {
                pending.downloadControl().cancel();
            }
            count++;
        }
        return count;
    }

    private int cancelPendingOperationsForBatch(final BulkBatchState batch) {
        int count = 0;
        final var iterator = operationQueue.iterator();
        while (iterator.hasNext()) {
            final QueuedOperation pending = iterator.next();
            if (pending.batch() == batch) {
                iterator.remove();
                setPhase(pending.pluginId(), OperationPhase.IDLE);
                if (pending.downloadControl() != null) {
                    pending.downloadControl().cancel();
                }
                count++;
            }
        }
        return count;
    }

    private boolean hasQueuedOperationsForBatch(final BulkBatchState batch) {
        for (QueuedOperation pending : operationQueue) {
            if (pending.batch() == batch) {
                return true;
            }
        }
        return false;
    }

    private String formatBatchSummary(final BulkBatchState batch) {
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
        return formatBulkSummary(batch);
    }

    private String formatBulkSummary(final BulkBatchState batch) {
        if (batch.failed == 0 && batch.cancelled == 0) {
            return i18n.format("market.bulk.summary", batch.succeeded, batch.total);
        }
        return i18n.format(
                "market.bulk.summary.with-issues", batch.succeeded, batch.total, batch.failed, batch.cancelled);
    }

    /**
     * Counts how many plugins in the snapshot have a compatible update available.
     *
     * @param snapshot market snapshot, or {@code null}
     * @return number of plugins with an available update
     */
    public static int countAvailableUpdates(final MarketSnapshot snapshot) {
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

    /** Prompts for bulk-update selection and enqueues all confirmed plugin updates. */
    public void startUpdateAll() {
        final MarketSnapshot snapshot = host.currentSnapshot();
        if (snapshot == null || activeBulkBatch != null) {
            return;
        }
        final List<UpdateCandidate> candidates = new ArrayList<>();
        final Map<String, UpdateCandidate> candidatesById = new HashMap<>();
        for (CatalogPlugin plugin : snapshot.catalog().plugins()) {
            final PluginMarketStatus st = snapshot.statuses().get(plugin.id());
            if (st != null
                    && st.type() == StatusType.UPDATE_AVAILABLE
                    && st.targetRelease().isPresent()
                    && !isBusy(plugin.id())) {
                final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
                final CatalogRelease release = st.targetRelease().get();
                final UpdateCandidate candidate =
                        new UpdateCandidate(plugin, loc, st.installedVersion().orElse(""), release);
                candidates.add(candidate);
                candidatesById.put(plugin.id(), candidate);
            }
        }
        if (candidates.isEmpty()) {
            if (host.hasFeedback()) {
                host.showIdle(i18n.text("market.bulk.no-updates"));
            }
            return;
        }
        final Optional<List<String>> confirmedIds = host.selectBulkUpdatePluginIds(candidates);
        if (confirmedIds.isEmpty() || confirmedIds.get().isEmpty()) {
            return;
        }
        final List<UpdateCandidate> updates = confirmedIds.get().stream()
                .map(candidatesById::get)
                .filter(Objects::nonNull)
                .toList();
        if (updates.isEmpty()) {
            return;
        }
        final int cappedCount = Math.min(updates.size(), MAX_OPERATION_QUEUE_SIZE - operationQueue.size());
        if (cappedCount <= 0) {
            if (host.hasFeedback()) {
                host.showError(i18n.text("market.bulk.queue-full"), null);
            }
            return;
        }
        final BulkBatchState bulkBatch = new BulkBatchState(cappedCount, false, null);
        activeBulkBatch = bulkBatch;
        for (int i = 0; i < cappedCount; i++) {
            final UpdateCandidate item = updates.get(i);
            enqueueInstallOrUpdate(item.plugin(), item.localized(), item.release(), false, true, bulkBatch, "");
        }
    }

    /**
     * Starts the rollback preflight check and confirmation flow for a plugin.
     *
     * @param plugin catalog plugin metadata
     * @param loc localized plugin metadata
     * @param installedVersion currently installed version
     * @param targetRel target release to roll back to
     */
    public void startRollback(
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final String installedVersion,
            final CatalogRelease targetRel) {
        if (isBusy(plugin.id())) return;
        setPhase(plugin.id(), OperationPhase.ROLLBACK_PREFLIGHT);
        if (host.hasFeedback()) {
            host.showBusy(i18n.format("market.rollback.checking-dependents", loc.name()), null);
        }
        if (Objects.equals(host.selectedPluginId(), plugin.id()) && host.hasDetailContainer()) {
            host.refreshSelectedDetail();
        }
        final long window = host.currentWindowGeneration();
        final CompletionStage<List<String>> checkStage;
        try {
            checkStage = host.checkRollbackDependents(plugin.id(), targetRel.version());
        } catch (RuntimeException failure) {
            onRollbackPreflightCompleted(plugin, loc, installedVersion, targetRel, window, null, failure);
            return;
        }
        checkStage.whenComplete((brokenDependents, failure) -> host.runOnEdt(() -> onRollbackPreflightCompleted(
                plugin, loc, installedVersion, targetRel, window, brokenDependents, failure)));
    }

    private void onRollbackPreflightCompleted(
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final String installedVersion,
            final CatalogRelease targetRel,
            final long window,
            final List<String> brokenDependents,
            final Throwable failure) {
        if (window != host.currentWindowGeneration() || phase(plugin.id()) != OperationPhase.ROLLBACK_PREFLIGHT) {
            return;
        }
        setPhase(plugin.id(), OperationPhase.IDLE);
        if (failure != null) {
            if (Objects.equals(host.selectedPluginId(), plugin.id()) && host.hasDetailContainer()) {
                host.refreshSelectedDetail();
            }
            if (host.hasFeedback()) {
                host.showFailure(
                        "market.rollback.check-failed",
                        failure,
                        () -> startRollback(plugin, loc, installedVersion, targetRel));
            }
            return;
        }
        final List<String> warnings = brokenDependents != null ? brokenDependents : List.of();
        if (!host.confirmRollback(loc.name(), installedVersion, targetRel.version(), warnings)) {
            if (host.hasFeedback()) {
                host.showIdle(" ");
            }
            if (Objects.equals(host.selectedPluginId(), plugin.id()) && host.hasDetailContainer()) {
                host.refreshSelectedDetail();
            }
            return;
        }
        if (!plugin.isOfficial() && !host.confirmPermissions(plugin, targetRel)) {
            if (host.hasFeedback()) {
                host.showIdle(" ");
            }
            if (Objects.equals(host.selectedPluginId(), plugin.id()) && host.hasDetailContainer()) {
                host.refreshSelectedDetail();
            }
            return;
        }
        enqueueInstallOrUpdate(plugin, loc, targetRel, true, false, null, installedVersion);
    }

    /**
     * Starts an install or update flow, resolving required dependency plans when declared.
     *
     * @param plugin catalog plugin metadata
     * @param loc localized plugin metadata
     * @param targetRel target release to install or update to
     */
    public void startInstallOrUpdate(
            final CatalogPlugin plugin, final CatalogPluginLocalized loc, final CatalogRelease targetRel) {
        if (isBusy(plugin.id())) return;
        final boolean hasRequiredDependencies =
                targetRel.dependencies().stream().anyMatch(PluginCatalog.CatalogDependency::isRequired);
        if (!hasRequiredDependencies) {
            if (!plugin.isOfficial() && !host.confirmPermissions(plugin, targetRel)) {
                if (host.hasFeedback() && currentOperation == null) {
                    host.showIdle(i18n.text("market.status.cancelled"));
                }
                return;
            }
            enqueueInstallOrUpdate(plugin, loc, targetRel, false, false, null, "");
            return;
        }
        final long window = host.currentWindowGeneration();
        if (host.hasFeedback() && currentOperation == null) {
            host.showBusy(i18n.format("market.dependencies.resolving", loc.name()), null);
        }
        marketService
                .resolveInstallPlan(plugin, targetRel)
                .whenComplete((plan, failure) -> host.runOnEdt(() -> {
                    if (window != host.currentWindowGeneration() || isBusy(plugin.id())) {
                        return;
                    }
                    if (failure != null) {
                        if (host.hasFeedback()) {
                            host.showFailure(
                                    "market.status.install-failed",
                                    failure,
                                    () -> startInstallOrUpdate(plugin, loc, targetRel));
                        }
                        return;
                    }
                    if (plan == null || !plan.resolved()) {
                        if (host.hasFeedback()) {
                            final String detailText =
                                    plan != null && plan.failureDetail().isPresent()
                                            ? host.formatCompatibilityDetail(
                                                    plan.failureDetail().orElseThrow())
                                            : i18n.text("market.incompatible.generic");
                            host.showError(i18n.format("market.dependencies.blocked", detailText), null);
                        }
                        return;
                    }
                    if (plan.dependencySteps().isEmpty()) {
                        if (!plugin.isOfficial() && !host.confirmPermissions(plugin, targetRel)) {
                            if (host.hasFeedback() && currentOperation == null) {
                                host.showIdle(i18n.text("market.status.cancelled"));
                            }
                            return;
                        }
                        enqueueInstallOrUpdate(plugin, loc, targetRel, false, false, null, "");
                        return;
                    }
                    final List<InstallPlanStep> steps = plan.steps();
                    if (operationQueue.size() + steps.size() > MAX_OPERATION_QUEUE_SIZE) {
                        if (host.hasFeedback()) {
                            host.showError(i18n.text("market.bulk.queue-full"), null);
                        }
                        return;
                    }
                    for (InstallPlanStep step : steps) {
                        if (isBusy(step.plugin().id())) {
                            if (host.hasFeedback()) {
                                host.showError(i18n.text("plugins.result.pending-busy"), null);
                            }
                            return;
                        }
                    }
                    if (!host.confirmDependencyInstall(plugin, plan)) {
                        if (host.hasFeedback() && currentOperation == null) {
                            host.showIdle(i18n.text("market.status.cancelled"));
                        }
                        return;
                    }
                    final BulkBatchState dependencyBatch = new BulkBatchState(steps.size(), true, loc.name());
                    for (InstallPlanStep step : steps) {
                        final CatalogPluginLocalized stepLoc =
                                PluginMarketService.localizePlugin(step.plugin(), currentLocale);
                        enqueueInstallOrUpdate(
                                step.plugin(), stepLoc, step.release(), false, true, dependencyBatch, "");
                    }
                }));
    }

    private void enqueueInstallOrUpdate(
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final CatalogRelease targetRel,
            final boolean allowDowngrade,
            final boolean bulkItem,
            final BulkBatchState batch,
            final String installedVersionForRollback) {
        final DownloadControl control = new DownloadControl();
        final long window = host.currentWindowGeneration();
        final AtomicInteger lastPercent = new AtomicInteger(-1);
        final Runnable cancelAction = this::cancelActiveAndPendingOperations;
        final Supplier<CompletionStage<OperationResult>> action = () -> marketService.installOrUpdate(
                plugin,
                targetRel,
                control,
                progress -> {
                    final int percent = progress.totalBytes() > 0
                            ? (int) (100 * progress.receivedBytes() / progress.totalBytes())
                            : 0;
                    if (lastPercent.getAndSet(percent) == percent) return;
                    host.runOnEdt(() -> {
                        if (window != host.currentWindowGeneration()
                                || currentDownload != control
                                || control.isCancelled()) {
                            return;
                        }
                        if (host.hasFeedback()) {
                            final BulkBatchState activeBatch =
                                    batch != null ? batch : (bulkItem ? activeBulkBatch : null);
                            final String prefix = activeBatch != null
                                    ? "[" + (activeBatch.completed + 1) + "/" + activeBatch.total + "] "
                                    : "";
                            if (percent == 100) {
                                host.showBusy(prefix + i18n.text("market.status.verifying"), null);
                            } else {
                                host.showProgress(
                                        prefix + i18n.format("market.status.downloading", loc.name(), percent),
                                        percent,
                                        cancelAction);
                            }
                        }
                    });
                },
                allowDowngrade);
        final Runnable retry = bulkItem
                ? null
                : (allowDowngrade
                        ? () -> startRollback(plugin, loc, installedVersionForRollback, targetRel)
                        : () -> startInstallOrUpdate(plugin, loc, targetRel));
        enqueueOperation(new QueuedOperation(plugin.id(), loc.name(), control, action, retry, bulkItem, batch));
    }

    private record QueuedOperation(
            String pluginId,
            String displayName,
            DownloadControl downloadControl,
            Supplier<CompletionStage<OperationResult>> action,
            Runnable onRetry,
            boolean bulkItem,
            BulkBatchState batch) {}

    private static final class BulkBatchState {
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
}
