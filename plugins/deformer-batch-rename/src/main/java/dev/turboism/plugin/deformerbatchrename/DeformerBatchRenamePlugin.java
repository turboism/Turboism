package dev.turboism.plugin.deformerbatchrename;

import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.DeformerRename;
import dev.turboism.sdk.cubism.model.ModelNamingIndex;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Unified multi-object batch rename plugin supporting Parts, Deformers, ArtMeshes, and Parameters.
 *
 * <p>The naming index and active selection snapshot are captured off the UI thread behind the
 * shared progress window so large models never freeze the Editor. While the modeless workbench is
 * open, SDK event-bus subscriptions detect external model/history/document changes without polling
 * and offer an in-place background refresh that preserves user rules and per-row exclusions. One
 * confirmed batch commits inside a single native Undo transaction via
 * {@link CubismModel#renameObjects(List)}.</p>
 */
public final class DeformerBatchRenamePlugin implements CubismPlugin {
    /** Action identifier that opens the batch-rename workbench dialog. */
    public static final String ACTION_ID = "deformer.rename.preview";

    /** Structured outcome status of a batch-rename commit attempt. */
    enum ApplyStatus {
        COMMITTED,
        STALE,
        NO_MODEL,
        FAILED
    }

    /** Structured commit result returned to the workbench dialog so it can keep alive on failure. */
    record ApplyResult(ApplyStatus status, String detail) {
        ApplyResult {
            Objects.requireNonNull(status, "status");
            detail = detail == null ? "" : detail;
        }

        static ApplyResult committed() {
            return new ApplyResult(ApplyStatus.COMMITTED, "");
        }

        static ApplyResult stale() {
            return new ApplyResult(ApplyStatus.STALE, "");
        }

        static ApplyResult noModel() {
            return new ApplyResult(ApplyStatus.NO_MODEL, "");
        }

        static ApplyResult failed(final String detail) {
            return new ApplyResult(ApplyStatus.FAILED, detail);
        }

        boolean isCommitted() {
            return status == ApplyStatus.COMMITTED;
        }
    }

    private final Object subscriptionLock = new Object();
    private final List<Registration> dialogSubscriptions = new ArrayList<>();
    private final AtomicInteger applyingDepth = new AtomicInteger();

    private PluginContext context;
    private UiScheduler uiScheduler;
    private RenameReadRunner runner;
    private volatile boolean enabled;
    private volatile RenameDialog.WorkbenchDialog activeDialog;
    private volatile ModelId activeModelId;
    private volatile ModelNamingIndex activeSnapshotIndex;
    private volatile long generation;

    /** Last-used workbench preferences, persisted in memory across opens. */
    private volatile RenamePlanner.PlanRequest lastRequest = RenamePlanner.PlanRequest.defaultRequest();

    @Override
    public void init(PluginContext context) {
        this.context = context;
        this.uiScheduler = context.uiScheduler();
    }

    @Override
    public void enable() {
        enabled = true;
        generation++;
        runner = new RenameReadRunner(this::readSnapshot);
        // The scope closes the runner so a disable that skips the explicit close still releases
        // the worker thread and the progress window.
        context.disposableScope().register(runner);
        context.disposableScope().register(context.actions().register(ACTION_ID, new ActionRegistry.Action() {
            @Override
            public String id() {
                return ACTION_ID;
            }

            @Override
            public String label() {
                return text("action.rename");
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> uiScheduler.runOnUiThread(DeformerBatchRenamePlugin.this::open);
            }
        }));
        context.disposableScope()
                .register(context.menus()
                        .contribute(
                                MenuRegistry.MenuContribution.of("Turboism/" + text("action.rename"), ACTION_ID, 140)));
    }

    @Override
    public void disable() {
        enabled = false;
        generation++;
        unsubscribeModelEvents();
        final RenameDialog.WorkbenchDialog dialogToClose = activeDialog;
        activeDialog = null;
        activeModelId = null;
        activeSnapshotIndex = null;
        if (dialogToClose != null && uiScheduler != null) {
            uiScheduler.runUiTeardown(dialogToClose::disposeFromLifecycle, Duration.ofSeconds(2));
        }
        final RenameReadRunner active = runner;
        runner = null;
        if (active != null) active.close();
    }

    @Override
    public void shutdown() {
        disable();
    }

    private String text(String key) {
        return context.localization().text(key);
    }

    private void notifyStatus(String key, String severity) {
        context.services()
                .require(UiHostCapabilityService.class)
                .notifyStatus(new StatusNotification(ACTION_ID, severity, text(key)));
    }

    /** Reads the active model's identity, naming index, and current selection off the UI thread. */
    private RenameReadRunner.Snapshot readSnapshot() {
        final CubismModel active = context.cubism().model().active();
        final ModelId modelId = active.id();
        final ModelNamingIndex index = active.namingIndex();
        RenamePlanner.SelectionFilter selection = RenamePlanner.SelectionFilter.empty();
        try {
            final SelectionQueryService query = context.selectionQuery();
            if (query != null) {
                final SelectionSummary summary = query.currentSelection();
                selection = RenamePlanner.SelectionFilter.fromSummary(summary, index);
            }
        } catch (Exception ignored) {
            // Selection query is optional; fall back to empty selection gracefully.
        }
        return new RenameReadRunner.Snapshot(modelId, index, selection);
    }

    private void open() {
        if (!enabled) return;
        final RenameDialog.WorkbenchDialog existing = activeDialog;
        if (existing != null) {
            existing.toFront();
            existing.requestFocus();
            return;
        }
        final RenameReadRunner active = runner;
        if (active == null) return;
        try {
            context.cubism().model().active().id();
        } catch (IllegalStateException missing) {
            notifyStatus("status.noModel", "INFO");
            return;
        }
        final long current = generation;
        active.requestRead(new RenameReadProgress(context.localization()), new RenameReadRunner.ResultSink() {
            @Override
            public void ready(final RenameReadRunner.Snapshot snapshot) {
                uiScheduler.runOnUiThread(() -> showPreview(current, snapshot));
            }

            @Override
            public void failed(final Throwable failure) {
                uiScheduler.runOnUiThread(() -> reportReadFailure(current, failure));
            }
        });
    }

    private void reportReadFailure(final long expectedGeneration, final Throwable failure) {
        if (!enabled || expectedGeneration != generation) return;
        if (failure instanceof IllegalStateException) {
            notifyStatus("status.noModel", "INFO");
            return;
        }
        context.logger().warn("Batch rename read failed: " + failure);
        notifyStatus("status.failed", "ERROR");
    }

    private void showPreview(final long expectedGeneration, final RenameReadRunner.Snapshot snapshot) {
        if (!enabled || expectedGeneration != generation || activeDialog != null) return;
        if (RenamePlanner.isEmptyIndex(snapshot.index())) {
            notifyStatus("status.empty", "INFO");
            return;
        }
        if (GraphicsEnvironment.isHeadless()) {
            context.logger().warn("Batch rename workbench cannot open in a headless environment.");
            notifyStatus("status.failed", "ERROR");
            return;
        }
        try {
            final UiResourceService uiResources =
                    context.services().find(UiResourceService.class).orElse(UiResourceService.unavailable());
            activeModelId = snapshot.modelId();
            activeSnapshotIndex = snapshot.index();
            final AtomicReference<RenameDialog.WorkbenchDialog> dialogRef = new AtomicReference<>();
            final RenameDialog.WorkbenchDialog workbench = new RenameDialog.WorkbenchDialog(
                    context.localization(),
                    uiResources,
                    snapshot.index(),
                    snapshot.selection(),
                    lastRequest,
                    new RenameDialog.Callback() {
                        @Override
                        public ApplyResult onConfirm(
                                final RenamePlanner.PlanRequest finalRequest,
                                final List<RenamePlanner.UnifiedRow> selectedRows) {
                            if (!enabled || expectedGeneration != generation) {
                                return ApplyResult.failed("");
                            }
                            lastRequest = finalRequest;
                            if (selectedRows.isEmpty()) {
                                return ApplyResult.committed();
                            }
                            final ModelId modelId = activeModelId;
                            final ModelNamingIndex index = activeSnapshotIndex;
                            if (modelId == null || index == null) {
                                return ApplyResult.noModel();
                            }
                            final ApplyResult result = apply(modelId, index, selectedRows);
                            if (result.isCommitted()) {
                                clearActiveDialog(dialogRef.get());
                            }
                            return result;
                        }

                        @Override
                        public void onCancel(final RenamePlanner.PlanRequest finalRequest) {
                            if (enabled && expectedGeneration == generation) {
                                lastRequest = finalRequest;
                            }
                            clearActiveDialog(dialogRef.get());
                        }

                        @Override
                        public void onRefreshRequested() {
                            refreshActiveDialog(expectedGeneration, dialogRef.get());
                        }
                    });
            dialogRef.set(workbench);
            subscribeModelEvents(expectedGeneration, workbench);
            activeDialog = workbench;
            workbench.setVisible(true);
        } catch (RuntimeException failure) {
            unsubscribeModelEvents();
            activeDialog = null;
            activeModelId = null;
            activeSnapshotIndex = null;
            context.logger().warn("Batch rename workbench failed: " + failure);
            notifyStatus("status.failed", "ERROR");
        }
    }

    private void clearActiveDialog(final RenameDialog.WorkbenchDialog dialog) {
        if (activeDialog == dialog) {
            activeDialog = null;
            activeModelId = null;
            activeSnapshotIndex = null;
            unsubscribeModelEvents();
        }
    }

    private void subscribeModelEvents(final long expectedGeneration, final RenameDialog.WorkbenchDialog dialog) {
        unsubscribeModelEvents();
        final EventBus bus = context.eventBus();
        if (bus == null) return;
        final List<Registration> created = new ArrayList<>(5);
        try {
            created.add(bus.subscribe(ModelObjectLifecycleEvent.After.class, event -> {
                if (event.succeeded()) {
                    markDialogStale(expectedGeneration, dialog);
                }
            }));
            created.add(bus.subscribe(PartNameEvent.After.class, event -> markDialogStale(expectedGeneration, dialog)));
            created.add(bus.subscribe(ParameterStructureLifecycleEvent.After.class, event -> {
                if (event.succeeded()) {
                    markDialogStale(expectedGeneration, dialog);
                }
            }));
            created.add(bus.subscribe(HistoryLifecycleEvent.After.class, event -> {
                if (event.succeeded()) {
                    markDialogStale(expectedGeneration, dialog);
                }
            }));
            created.add(bus.subscribe(ProjectDocumentLifecycleEvent.After.class, event -> {
                if (event.succeeded() && event.operation() != ProjectDocumentLifecycleEvent.Operation.SAVE) {
                    markDialogStale(expectedGeneration, dialog);
                }
            }));
            synchronized (subscriptionLock) {
                dialogSubscriptions.addAll(created);
            }
        } catch (RuntimeException failure) {
            for (Registration reg : created) {
                closeQuietly(reg);
            }
            throw failure;
        }
    }

    private void unsubscribeModelEvents() {
        final List<Registration> toClose;
        synchronized (subscriptionLock) {
            if (dialogSubscriptions.isEmpty()) return;
            toClose = List.copyOf(dialogSubscriptions);
            dialogSubscriptions.clear();
        }
        for (Registration reg : toClose) {
            closeQuietly(reg);
        }
    }

    private static void closeQuietly(final Registration registration) {
        try {
            registration.close();
        } catch (RuntimeException ignored) {
            // Unsubscribe cleanup should not mask lifecycle teardown.
        }
    }

    private void markDialogStale(final long expectedGeneration, final RenameDialog.WorkbenchDialog dialog) {
        if (applyingDepth.get() > 0) return;
        if (!enabled || expectedGeneration != generation || activeDialog != dialog) return;
        uiScheduler.runOnUiThread(() -> {
            if (!enabled || expectedGeneration != generation || activeDialog != dialog || dialog.isClosed()) {
                return;
            }
            dialog.markStale();
        });
    }

    private void refreshActiveDialog(final long expectedGeneration, final RenameDialog.WorkbenchDialog dialog) {
        if (!enabled || expectedGeneration != generation || activeDialog != dialog || dialog.isClosed()) return;
        final RenameReadRunner active = runner;
        if (active == null) return;
        final boolean alreadyRefreshing = dialog.isRefreshing();
        dialog.setRefreshing(true);
        final boolean started =
                active.requestRead(new RenameReadProgress(context.localization()), new RenameReadRunner.ResultSink() {
                    @Override
                    public void ready(final RenameReadRunner.Snapshot snapshot) {
                        uiScheduler.runOnUiThread(() -> applyRefreshedSnapshot(expectedGeneration, dialog, snapshot));
                    }

                    @Override
                    public void failed(final Throwable failure) {
                        uiScheduler.runOnUiThread(() -> handleRefreshFailure(expectedGeneration, dialog, failure));
                    }
                });
        if (!started && !alreadyRefreshing) {
            dialog.setRefreshing(false);
        }
    }

    private void applyRefreshedSnapshot(
            final long expectedGeneration,
            final RenameDialog.WorkbenchDialog dialog,
            final RenameReadRunner.Snapshot snapshot) {
        if (!enabled || expectedGeneration != generation || activeDialog != dialog || dialog.isClosed()) return;
        activeModelId = snapshot.modelId();
        activeSnapshotIndex = snapshot.index();
        dialog.applyRefreshedSnapshot(snapshot.index(), snapshot.selection());
    }

    private void handleRefreshFailure(
            final long expectedGeneration, final RenameDialog.WorkbenchDialog dialog, final Throwable failure) {
        if (!enabled || expectedGeneration != generation || activeDialog != dialog || dialog.isClosed()) return;
        dialog.setRefreshing(false);
        if (failure instanceof IllegalStateException) {
            dialog.showNoModelBanner();
            return;
        }
        context.logger().warn("Batch rename refresh failed: " + failure);
        dialog.showRefreshError();
    }

    ApplyResult apply(
            final ModelId modelId,
            final ModelNamingIndex snapshotIndex,
            final List<RenamePlanner.UnifiedRow> selectedRows) {
        final AtomicReference<ApplyStatus> failureStatus = new AtomicReference<>();
        final AtomicReference<String> failureDetail = new AtomicReference<>();
        applyingDepth.incrementAndGet();
        try {
            final var result = context.cubism()
                    .authoringTransactions()
                    .execute(AuthoringTransactionOptions.of(text("action.rename")), () -> {
                        final CubismModel active;
                        try {
                            active = context.cubism().model().active();
                        } catch (IllegalStateException missing) {
                            failureStatus.set(ApplyStatus.NO_MODEL);
                            throw missing;
                        }
                        if (!active.id().equals(modelId)) {
                            failureStatus.set(ApplyStatus.STALE);
                            throw new IllegalStateException("Rename preview is stale");
                        }
                        // Fail-closed: verify the model's naming state has not drifted since preview.
                        final ModelNamingIndex current = active.namingIndex();
                        if (!current.equals(snapshotIndex)) {
                            failureStatus.set(ApplyStatus.STALE);
                            throw new IllegalStateException("Rename preview is stale");
                        }
                        final List<ObjectRename> batch = selectedRows.stream()
                                .filter(row -> row.changed() && row.valid())
                                .map(RenamePlanner.UnifiedRow::toObjectRename)
                                .toList();
                        if (!batch.isEmpty()) {
                            try {
                                final boolean deformersOnly =
                                        batch.stream().allMatch(rename -> rename.kind() == ObjectRename.Kind.DEFORMER);
                                if (deformersOnly) {
                                    active.renameDeformers(batch.stream()
                                            .map(rename -> new DeformerRename(
                                                    new DeformerId(rename.objectId()),
                                                    rename.expectedName(),
                                                    rename.replacementName()))
                                            .toList());
                                } else {
                                    active.renameObjects(batch);
                                }
                            } catch (RuntimeException ex) {
                                failureDetail.set(ex.getMessage());
                                throw ex;
                            }
                        }
                        return batch.size();
                    });
            final boolean success = result.outcome() == AuthoringTransactionOutcome.COMMITTED
                    || result.outcome() == AuthoringTransactionOutcome.NO_CHANGE;
            if (success) {
                notifyStatus("status.done", "INFO");
                return ApplyResult.committed();
            }
            if (failureStatus.get() == ApplyStatus.STALE) {
                return ApplyResult.stale();
            }
            if (failureStatus.get() == ApplyStatus.NO_MODEL) {
                return ApplyResult.noModel();
            }
            context.logger().warn("Batch rename: " + result.outcome() + " " + result.diagnosticId());
            final String detail =
                    failureDetail.get() != null && !failureDetail.get().isBlank()
                            ? failureDetail.get()
                            : result.diagnosticId().orElse("");
            return ApplyResult.failed(detail);
        } catch (RuntimeException failure) {
            if (failureStatus.get() == ApplyStatus.STALE) {
                return ApplyResult.stale();
            }
            if (failureStatus.get() == ApplyStatus.NO_MODEL) {
                return ApplyResult.noModel();
            }
            context.logger().warn("Batch rename failed: " + failure);
            return ApplyResult.failed(failure.getMessage());
        } finally {
            applyingDepth.decrementAndGet();
        }
    }

    // Package-private test seams
    RenamePlanner.PlanRequest lastRequest() {
        return lastRequest;
    }

    RenameDialog.WorkbenchDialog activeDialog() {
        return activeDialog;
    }

    int activeSubscriptionCount() {
        synchronized (subscriptionLock) {
            return dialogSubscriptions.size();
        }
    }

    void openForTest() {
        open();
    }
}
