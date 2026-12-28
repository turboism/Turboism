package dev.turboism.shell.management;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Coordinates background plugin lifecycle actions (enable/disable, batch enable/disable,
 * uninstall, disable-all, restricted mode, pending-change discard, and update checks)
 * on the serial worker lane.
 */
public final class PluginLifecycleActionsCoordinator {

    /** Callbacks back into the owning plugins window. */
    public interface Host extends PluginFeedbackSink {
        void operationCompleted(CorePluginManagement.OperationResult result);

        void pendingDiscardCompleted(CorePluginManagement.OperationResult result);

        void onRestrictedModeResult(boolean enabled, CorePluginManagement.OperationResult result);

        boolean confirm(String title, String message);

        boolean confirmBatchUninstall(List<CorePluginManagement.PluginInfo> targets);

        List<CorePluginManagement.PluginInfo> selectedPlugins();

        boolean hasEnabledThirdPartyPlugin();
    }

    private static final String PLUGINS_ENABLE_KEY = "plugins.enable";
    private static final String PLUGINS_DISABLE_KEY = "plugins.disable";
    private static final String PLUGINS_ENABLE_BATCH_BUSY_KEY = "plugins.enable.batch.busy";
    private static final String PLUGINS_DISABLE_BATCH_BUSY_KEY = "plugins.disable.batch.busy";
    private static final String PLUGINS_DISABLE_ALL_KEY = "plugins.disable-all";
    private static final String PLUGINS_DISABLE_ALL_CONFIRM_KEY = "plugins.disable-all.confirm";
    private static final String PLUGINS_RESTRICTED_MODE_BUSY_ENABLE_KEY = "plugins.restricted-mode.busy.enable";
    private static final String PLUGINS_RESTRICTED_MODE_BUSY_EXIT_KEY = "plugins.restricted-mode.busy.exit";
    private static final String PLUGINS_UNINSTALL_KEY = "plugins.uninstall";
    private static final String PLUGINS_UNINSTALL_CONFIRM_KEY = "plugins.uninstall.confirm";
    private static final String PLUGINS_UNINSTALL_BATCH_BUSY_KEY = "plugins.uninstall.batch.busy";
    private static final String PLUGINS_OPERATION_FAILED_KEY = "plugins.operation-failed";
    private static final String PLUGINS_PENDING_DISCARD_BUSY_KEY = "plugins.pending.discard.busy";
    private static final String PLUGINS_UPDATES_UNAVAILABLE_KEY = "plugins.updates.unavailable";
    private static final String PLUGINS_UPDATES_CHECKING_KEY = "plugins.updates.checking";
    private static final String PLUGINS_UPDATES_READY_KEY = "plugins.updates.hint.ready";
    private static final String PLUGINS_UPDATES_UP_TO_DATE_KEY = "plugins.updates.up-to-date";

    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final ExecutorService executor;
    private final Host host;

    public PluginLifecycleActionsCoordinator(
            final PluginLocalization i18n,
            final CorePluginManagement plugins,
            final ExecutorService executor,
            final Host host) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.host = Objects.requireNonNull(host, "host");
    }

    public void checkPluginUpdatesFromDialog() {
        if (host.isClosed() || host.isBusy()) {
            return;
        }
        final PluginAutoUpdateControl control =
                plugins instanceof PluginAutoUpdateControl c ? c : PluginAutoUpdateControl.unavailable();
        if (!control.autoUpdateAvailable()) {
            host.showError(i18n.text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::checkPluginUpdatesFromDialog);
            return;
        }
        host.setOperationBusy(true, i18n.text(PLUGINS_UPDATES_CHECKING_KEY));
        try {
            control.checkForPluginUpdates()
                    .whenComplete((snapshot, failure) -> host.onEdt(() -> {
                        if (host.isClosed()) {
                            return;
                        }
                        host.setOperationBusy(false, null);
                        if (failure != null) {
                            host.showFailure(
                                    PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::checkPluginUpdatesFromDialog);
                        } else if (snapshot == null) {
                            host.showError(
                                    i18n.text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::checkPluginUpdatesFromDialog);
                        } else {
                            switch (snapshot.status()) {
                                case UPDATES_STAGED -> host.showSuccess(i18n.text(PLUGINS_UPDATES_READY_KEY));
                                case UP_TO_DATE -> host.showSuccess(i18n.text(PLUGINS_UPDATES_UP_TO_DATE_KEY));
                                default ->
                                    host.showError(
                                            i18n.text(PLUGINS_UPDATES_UNAVAILABLE_KEY),
                                            this::checkPluginUpdatesFromDialog);
                            }
                        }
                        host.refreshPluginsPreservingFeedback();
                    }));
        } catch (RuntimeException failure) {
            host.setOperationBusy(false, null);
            host.showFailure(PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::checkPluginUpdatesFromDialog);
        }
    }

    public void togglePluginEnabled(final CorePluginManagement.PluginInfo plugin, final boolean enabled) {
        if (plugin == null || plugin.core() || host.isClosed() || host.isBusy()) {
            return;
        }
        final String actionLabel = i18n.text(enabled ? PLUGINS_ENABLE_KEY : PLUGINS_DISABLE_KEY);
        runOperation(
                actionLabel + " " + plugin.name() + "...",
                () -> plugins.setEnabled(plugin.id(), enabled),
                host::operationCompleted);
    }

    public void setSelectedEnabled(final boolean enabled) {
        if (host.isClosed() || host.isBusy()) {
            return;
        }
        final List<CorePluginManagement.PluginInfo> targets = host.selectedPlugins().stream()
                .filter(plugin -> !plugin.core())
                .filter(plugin ->
                        enabled ? !"ENABLED".equals(plugin.desiredState()) : !"DISABLED".equals(plugin.desiredState()))
                .toList();
        if (targets.isEmpty()) {
            return;
        }
        if (targets.size() == 1) {
            togglePluginEnabled(targets.get(0), enabled);
            return;
        }
        final List<String> targetIds =
                targets.stream().map(CorePluginManagement.PluginInfo::id).toList();
        runOperation(
                i18n.format(enabled ? PLUGINS_ENABLE_BATCH_BUSY_KEY : PLUGINS_DISABLE_BATCH_BUSY_KEY, targets.size()),
                () -> plugins.setEnabledBatch(targetIds, enabled),
                host::operationCompleted);
    }

    public void executeSetRestrictedMode(final boolean enabled) {
        if (host.isClosed() || host.isBusy()) {
            return;
        }
        runOperation(
                i18n.text(enabled ? PLUGINS_RESTRICTED_MODE_BUSY_ENABLE_KEY : PLUGINS_RESTRICTED_MODE_BUSY_EXIT_KEY),
                () -> plugins.setRestrictedMode(enabled),
                result -> host.onRestrictedModeResult(enabled, result));
    }

    public void disableAllPlugins() {
        if (host.isClosed() || host.isBusy() || !host.hasEnabledThirdPartyPlugin()) {
            return;
        }
        if (host.confirm(i18n.text(PLUGINS_DISABLE_ALL_KEY), i18n.text(PLUGINS_DISABLE_ALL_CONFIRM_KEY))) {
            executeDisableAll();
        }
    }

    public void executeDisableAll() {
        if (host.isClosed() || host.isBusy()) {
            return;
        }
        runOperation(i18n.text(PLUGINS_DISABLE_ALL_KEY) + "...", plugins::disableAll, host::operationCompleted);
    }

    public void uninstallSelected() {
        if (host.isClosed() || host.isBusy()) {
            return;
        }
        final List<CorePluginManagement.PluginInfo> targets =
                host.selectedPlugins().stream().filter(plugin -> !plugin.core()).toList();
        if (targets.isEmpty()) {
            return;
        }
        if (targets.size() == 1) {
            final CorePluginManagement.PluginInfo plugin = targets.get(0);
            if (host.confirm(
                    i18n.text(PLUGINS_UNINSTALL_KEY), i18n.format(PLUGINS_UNINSTALL_CONFIRM_KEY, plugin.name()))) {
                runOperation(
                        i18n.text(PLUGINS_UNINSTALL_KEY) + " " + plugin.name() + "...",
                        () -> plugins.uninstall(plugin.id()),
                        host::operationCompleted);
            }
            return;
        }
        if (!host.confirmBatchUninstall(targets)) {
            return;
        }
        final List<String> targetIds =
                targets.stream().map(CorePluginManagement.PluginInfo::id).toList();
        runOperation(
                i18n.format(PLUGINS_UNINSTALL_BATCH_BUSY_KEY, targets.size()),
                () -> plugins.uninstallBatch(targetIds),
                host::operationCompleted);
    }

    public void discardPendingChanges(final CorePluginManagement.PendingChanges observed) {
        if (host.isClosed() || host.isBusy()) {
            return;
        }
        runOperation(
                i18n.text(PLUGINS_PENDING_DISCARD_BUSY_KEY),
                () -> plugins.discardPendingChanges(observed.snapshot()),
                host::pendingDiscardCompleted);
    }

    private void runOperation(
            final String busyText,
            final Supplier<CorePluginManagement.OperationResult> action,
            final Consumer<CorePluginManagement.OperationResult> onComplete) {
        host.setOperationBusy(true, busyText);
        try {
            executor.execute(() -> {
                CorePluginManagement.OperationResult result;
                try {
                    result = action.get();
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", i18n.text(PLUGINS_OPERATION_FAILED_KEY));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                host.onEdt(() -> onComplete.accept(finalResult));
            });
        } catch (RejectedExecutionException rejected) {
            host.setOperationBusy(false, i18n.text(PLUGINS_OPERATION_FAILED_KEY));
        }
    }
}
