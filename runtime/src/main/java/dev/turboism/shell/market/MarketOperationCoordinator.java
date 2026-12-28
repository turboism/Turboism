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

    public enum OperationPhase {
        IDLE,
        ROLLBACK_PREFLIGHT,
        QUEUED,
        RUNNING
    }

    public record UpdateCandidate(
            CatalogPlugin plugin, CatalogPluginLocalized localized, String installedVersion, CatalogRelease release) {}

    public interface Host {
        void runOnEdt(Runnable task);

        long currentWindowGeneration();

        long nextRefreshGeneration();

        long currentRefreshGeneration();

        MarketSnapshot currentSnapshot();

        String selectedPluginId();

        boolean hasDetailContainer();

        void refreshSelectedDetail();

        void updateUpdateAllButton();

        boolean hasFeedback();

        String feedbackStatusText();

        void showBusy(String message, Runnable onCancel);

        void showProgress(String message, int percent, Runnable onCancel);

        void showIdle(String message);

        void showSuccess(String message);

        void showError(String message, Runnable onRetry);

        void showErrorWithAction(String message, String actionLabel, Runnable action);

        void showFailure(String key, Throwable failure, Runnable onRetry);

        void setCancelEnabled(boolean enabled);

        boolean isPendingReviewOrRecovery(Throwable failure);

        boolean isPendingReviewOrRecovery(String code, String message);

        boolean isCancellation(OperationResult result);

        String formatFailure(Throwable failure);

        String formatCompatibilityDetail(PluginReleaseCompatibility.CompatibilityDetail detail);

        boolean hasOpenPluginManagement();

        void openPluginManagement();

        void handleOperationResult(OperationResult result, Runnable onRetry);

        void refreshSnapshotAfterOperations(long generation, String feedback, boolean successTone);

        boolean confirmRollback(
                String pluginName, String currentVersion, String targetVersion, List<String> brokenDependents);

        boolean confirmPermissions(CatalogPlugin plugin, CatalogRelease release);

        boolean confirmDependencyInstall(CatalogPlugin plugin, InstallPlan plan);

        CompletionStage<List<String>> checkRollbackDependents(String pluginId, String targetVersion);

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

    public OperationPhase phase(final String pluginId) {
        return operationPhases.getOrDefault(pluginId, OperationPhase.IDLE);
    }

    public boolean isBusy(final String pluginId) {
        return phase(pluginId) != OperationPhase.IDLE;
    }

    public void clearPhases() {
        operationPhases.clear();
    }

    public boolean hasActiveBulkBatch() {
        return activeBulkBatch != null;
    }

    public boolean hasCurrentOperation() {
        return currentOperation != null;
    }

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
