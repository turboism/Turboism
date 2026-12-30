package dev.turboism.plugin.deformerbatchrename;

import dev.turboism.plugin.deformerbatchrename.domain.RenamePlanner;
import dev.turboism.plugin.deformerbatchrename.service.RenameReadProgress;
import dev.turboism.plugin.deformerbatchrename.service.RenameReadRunner;
import dev.turboism.plugin.deformerbatchrename.ui.RenameDialog;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.CubismPlugin;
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
import dev.turboism.sdk.menu.MenuRegistry;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

/**
 * Unified multi-object batch rename plugin supporting Parts, Deformers, ArtMeshes, and Parameters.
 *
 * <p>The naming index and active selection snapshot are captured off the UI thread behind the
 * shared progress window so large models never freeze the Editor. All mode/scope/type/rule changes
 * re-derive previews in memory via event-driven Swing listeners, and one confirmed batch commits
 * inside a single native Undo transaction via {@link CubismModel#renameObjects(List)}.</p>
 */
public final class DeformerBatchRenamePlugin implements CubismPlugin {
    /** Action identifier that opens the batch-rename workbench dialog. */
    public static final String ACTION_ID = "deformer.rename.preview";

    private PluginContext context;
    private UiScheduler uiScheduler;
    private RenameReadRunner runner;
    private volatile boolean enabled;
    private volatile RenameDialog.WorkbenchDialog activeDialog;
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
        final RenameDialog.WorkbenchDialog dialogToClose = activeDialog;
        activeDialog = null;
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

    /** Reads the active model's naming index and current selection off the UI thread. */
    private RenameReadRunner.Snapshot readSnapshot() {
        final ModelNamingIndex index = context.cubism().model().active().namingIndex();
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
        return new RenameReadRunner.Snapshot(index, selection);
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
        final ModelId modelId;
        try {
            modelId = context.cubism().model().active().id();
        } catch (IllegalStateException missing) {
            notifyStatus("status.noModel", "INFO");
            return;
        }
        final long current = generation;
        active.requestRead(new RenameReadProgress(context.localization()), new RenameReadRunner.ResultSink() {
            @Override
            public void ready(final RenameReadRunner.Snapshot snapshot) {
                uiScheduler.runOnUiThread(() -> showPreview(current, modelId, snapshot));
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

    private void showPreview(
            final long expectedGeneration, final ModelId modelId, final RenameReadRunner.Snapshot snapshot) {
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
            final RenameDialog.WorkbenchDialog workbench = new RenameDialog.WorkbenchDialog(
                    context.localization(),
                    uiResources,
                    snapshot.index(),
                    snapshot.selection(),
                    lastRequest,
                    (accepted, finalRequest, selectedRows) -> {
                        activeDialog = null;
                        if (!enabled || expectedGeneration != generation) return;
                        lastRequest = finalRequest;
                        if (accepted && !selectedRows.isEmpty()) {
                            apply(modelId, snapshot.index(), selectedRows);
                        }
                    });
            activeDialog = workbench;
            workbench.setVisible(true);
        } catch (RuntimeException failure) {
            activeDialog = null;
            context.logger().warn("Batch rename workbench failed: " + failure);
            notifyStatus("status.failed", "ERROR");
        }
    }

    boolean apply(
            final ModelId modelId,
            final ModelNamingIndex snapshotIndex,
            final List<RenamePlanner.UnifiedRow> selectedRows) {
        try {
            final var result = context.cubism()
                    .authoringTransactions()
                    .execute(AuthoringTransactionOptions.of(text("action.rename")), () -> {
                        final CubismModel active = context.cubism().model().active();
                        if (!active.id().equals(modelId)) {
                            throw new IllegalStateException("Rename preview is stale");
                        }
                        // Fail-closed: verify the model's naming state has not drifted since preview.
                        final ModelNamingIndex current = active.namingIndex();
                        if (!current.equals(snapshotIndex)) {
                            throw new IllegalStateException("Rename preview is stale");
                        }
                        final List<ObjectRename> batch = selectedRows.stream()
                                .filter(row -> row.changed() && row.valid())
                                .map(RenamePlanner.UnifiedRow::toObjectRename)
                                .toList();
                        if (!batch.isEmpty()) {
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
                        }
                        return batch.size();
                    });
            final boolean success = result.outcome() == AuthoringTransactionOutcome.COMMITTED
                    || result.outcome() == AuthoringTransactionOutcome.NO_CHANGE;
            if (!success) {
                context.logger().warn("Batch rename: " + result.outcome() + " " + result.diagnosticId());
            }
            notifyStatus(success ? "status.done" : "status.failed", success ? "INFO" : "ERROR");
            return success;
        } catch (RuntimeException failure) {
            context.logger().warn("Batch rename failed: " + failure);
            notifyStatus("status.failed", "ERROR");
            return false;
        }
    }

    // Package-private test seams
    RenamePlanner.PlanRequest lastRequest() {
        return lastRequest;
    }

    void setLastRequest(final RenamePlanner.PlanRequest request) {
        this.lastRequest = request;
    }
}
