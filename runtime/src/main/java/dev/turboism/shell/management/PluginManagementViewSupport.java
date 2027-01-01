package dev.turboism.shell.management;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.PluginReadmeRenderer;
import dev.turboism.shell.shared.ShellHtml;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.shell.shared.TableEmptyState;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.TableRowSorter;

/** Confirmation prompts and count/empty-state view helpers for {@link PluginManagementWindows}. */
final class PluginManagementViewSupport {

    private static final String PLUGINS_UNINSTALL_KEY = "plugins.uninstall";
    private static final String PLUGINS_UNINSTALL_BATCH_CONFIRM_KEY = "plugins.uninstall.batch.confirm";
    private static final String PLUGINS_PENDING_DISCARD_CONFIRM_TITLE_KEY = "plugins.pending.discard.confirm.title";
    private static final String PLUGINS_PENDING_DISCARD_CONFIRM_HEADER_KEY = "plugins.pending.discard.confirm.header";
    private static final String PLUGINS_PENDING_DISCARD_CONFIRM_NOTE_KEY = "plugins.pending.discard.confirm.note";
    private static final String PLUGINS_COUNT_KEY = "plugins.count";
    private static final String PLUGINS_COUNT_FILTERED_KEY = "plugins.count.filtered";
    private static final String PLUGINS_EMPTY_KEY = "plugins.empty";
    private static final String PLUGINS_EMPTY_FILTERED_KEY = "plugins.empty.filtered";
    private static final String COMMON_CLEAR_FILTERS_KEY = "common.clear-filters";

    private PluginManagementViewSupport() {}

    static boolean confirmBatchUninstall(
            final Window owner, final PluginLocalization i18n, final List<CorePluginManagement.PluginInfo> targets) {
        final String names =
                targets.stream().map(plugin -> "• " + plugin.name()).collect(Collectors.joining("\n"));
        return CoreDialogs.confirm(
                owner,
                i18n.text(PLUGINS_UNINSTALL_KEY),
                i18n.format(PLUGINS_UNINSTALL_BATCH_CONFIRM_KEY, targets.size(), names));
    }

    static boolean confirmDiscardPendingChanges(
            final Window owner, final PluginLocalization i18n, final CorePluginManagement.PendingChanges observed) {
        final StringBuilder message = new StringBuilder(i18n.text(PLUGINS_PENDING_DISCARD_CONFIRM_HEADER_KEY));
        message.append("\n\n");
        for (final CorePluginManagement.PendingChange change : observed.changes()) {
            message.append("• ")
                    .append(PendingChangesBanner.formatPendingChange(i18n, change))
                    .append('\n');
        }
        message.append('\n').append(i18n.text(PLUGINS_PENDING_DISCARD_CONFIRM_NOTE_KEY));
        return CoreDialogs.confirm(owner, i18n.text(PLUGINS_PENDING_DISCARD_CONFIRM_TITLE_KEY), message.toString());
    }

    static void updatePluginCount(
            final PluginLocalization i18n,
            final JLabel pluginCountLabel,
            final PluginManagementWindows.PluginTableModel pluginTableModel,
            final JTable pluginTable,
            final boolean hasFilter,
            final Optional<CorePluginManagement.StartupSummary> latestStartupSummary,
            final PluginRefreshCoordinator refreshCoordinator) {
        if (pluginCountLabel == null || pluginTableModel == null) {
            return;
        }
        final String baseCount;
        if (hasFilter && pluginTable != null) {
            baseCount =
                    i18n.format(PLUGINS_COUNT_FILTERED_KEY, pluginTable.getRowCount(), pluginTableModel.getRowCount());
        } else {
            baseCount = i18n.format(PLUGINS_COUNT_KEY, pluginTableModel.installedPluginCount());
        }
        final Optional<CorePluginManagement.StartupSummary> summary =
                latestStartupSummary != null ? latestStartupSummary : refreshCoordinator.safeStartupSummary();
        if (summary.isEmpty()) {
            pluginCountLabel.setText(baseCount);
            return;
        }
        pluginCountLabel.setText(baseCount + " · " + refreshCoordinator.formatStartupSummary(summary.get()));
    }

    static void updatePluginTableEmptyState(
            final PluginLocalization i18n,
            final TableEmptyState pluginTableEmptyState,
            final JTable pluginTable,
            final PluginManagementWindows.PluginTableModel pluginTableModel,
            final boolean hasFilter,
            final JTextField pluginFilterField,
            final JComboBox<String> pluginRuntimeFilter,
            final JComboBox<String> pluginStatusFilter) {
        if (pluginTableEmptyState == null || pluginTable == null || pluginTableModel == null) {
            return;
        }
        if (pluginTable.getRowCount() > 0) {
            pluginTableEmptyState.showContent();
            return;
        }
        if (hasFilter) {
            pluginTableEmptyState.showEmpty(
                    i18n.text(PLUGINS_EMPTY_FILTERED_KEY), i18n.text(COMMON_CLEAR_FILTERS_KEY), () -> {
                        if (pluginFilterField != null) pluginFilterField.setText("");
                        if (pluginRuntimeFilter != null) pluginRuntimeFilter.setSelectedIndex(0);
                        if (pluginStatusFilter != null) pluginStatusFilter.setSelectedIndex(0);
                    });
        } else {
            pluginTableEmptyState.showEmpty(i18n.text(PLUGINS_EMPTY_KEY));
        }
    }

    record DialogWidgets(
            JDialog dialog,
            PluginManagementWindows.PluginTableModel tableModel,
            JLabel countLabel,
            RestrictedModeBanner restrictedModeBanner,
            CorePluginManagement.RestrictedModeStatus restrictedModeStatus,
            PendingChangesBanner pendingChangesBanner,
            JTable table,
            TableRowSorter<PluginManagementWindows.PluginTableModel> sorter,
            ActionFeedback feedback,
            PluginManagementToolbarFactory.Controls toolbarControls,
            TableEmptyState emptyState) {}

    static DialogWidgets buildPluginsDialog(
            final PluginLocalization i18n,
            final int width,
            final int height,
            final int layoutGap,
            final int buttonGap,
            final int borderSmall,
            final int borderMedium,
            final java.util.function.BooleanSupplier busySupplier,
            final java.util.function.BiConsumer<CorePluginManagement.PluginInfo, Boolean> toggleEnabled,
            final Runnable onTableChanged,
            final Runnable onDisableRestrictedMode,
            final Runnable onDiscardPendingChanges,
            final Runnable onSelectionChanged,
            final Runnable onShowDetails,
            final PluginManagementToolbarFactory.Actions toolbarActions,
            final PluginRefreshCoordinator refreshCoordinator,
            final PluginPackageDropSupport packageDropSupport) {
        final JDialog dialog = CoreDialogs.create(i18n.text("window.plugins.title"), width, height);
        dialog.setLayout(new BorderLayout(layoutGap, layoutGap));
        final PluginManagementWindows.PluginTableModel tableModel =
                new PluginManagementWindows.PluginTableModel(i18n, busySupplier, toggleEnabled);
        final JLabel pluginCount = new JLabel(" ");
        pluginCount.setBorder(BorderFactory.createEmptyBorder(borderMedium, borderMedium, 0, borderMedium));
        tableModel.addTableModelListener(ignored -> onTableChanged.run());
        final JPanel header = new JPanel(new BorderLayout(layoutGap, 0));
        header.setBorder(BorderFactory.createEmptyBorder(borderSmall, 0, 0, borderMedium));
        final JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, buttonGap, 0));
        header.add(pluginCount, BorderLayout.WEST);
        header.add(headerRight, BorderLayout.EAST);
        final JPanel northPanel = new JPanel(new BorderLayout(0, borderSmall));
        final JPanel topBanners = new JPanel(new BorderLayout());
        final RestrictedModeBanner restrictedModeBanner = new RestrictedModeBanner(i18n, onDisableRestrictedMode);
        final CorePluginManagement.RestrictedModeStatus status = refreshCoordinator.initialRestrictedModeStatus();
        restrictedModeBanner.update(status, false);
        tableModel.setRestrictedModeActive(status.active());
        topBanners.add(restrictedModeBanner, BorderLayout.NORTH);
        final PendingChangesBanner pendingChangesBanner = new PendingChangesBanner(i18n, onDiscardPendingChanges);
        topBanners.add(pendingChangesBanner, BorderLayout.CENTER);
        northPanel.add(topBanners, BorderLayout.NORTH);
        northPanel.add(header, BorderLayout.SOUTH);
        dialog.add(northPanel, BorderLayout.NORTH);

        final JTable table = new JTable(tableModel);
        PluginTableSupport.configurePluginTableInteractions(
                table, i18n.text("plugins.details.hint"), onSelectionChanged, onShowDetails);
        final TableRowSorter<PluginManagementWindows.PluginTableModel> sorter = new TableRowSorter<>(tableModel);
        PluginManagementWindows.configurePluginTableSorter(sorter);
        table.setRowSorter(sorter);
        final ActionFeedback feedback = new ActionFeedback(i18n);
        feedback.showIdle(i18n.text("plugins.restart-hint"));

        final PluginManagementToolbarFactory.Controls controls =
                PluginManagementToolbarFactory.create(i18n, toolbarActions);
        headerRight.add(controls.filteringPanel());

        final JPanel bottom = new JPanel(new BorderLayout(layoutGap, buttonGap));
        bottom.setBorder(BorderFactory.createEmptyBorder(borderSmall, borderMedium, borderMedium, borderMedium));
        bottom.add(feedback, BorderLayout.NORTH);
        bottom.add(controls.actionsPanel(), BorderLayout.SOUTH);
        final JScrollPane tableScroll = new JScrollPane(table);
        final TableEmptyState emptyState = new TableEmptyState(tableScroll);
        packageDropSupport.install(table, tableScroll, emptyState);
        dialog.add(emptyState, BorderLayout.CENTER);
        dialog.add(bottom, BorderLayout.SOUTH);
        return new DialogWidgets(
                dialog,
                tableModel,
                pluginCount,
                restrictedModeBanner,
                status,
                pendingChangesBanner,
                table,
                sorter,
                feedback,
                controls,
                emptyState);
    }

    static PluginDetailsDialogBuilder.HostOps createDetailsHostOps(
            final java.util.function.Consumer<String> openExternal,
            final java.util.function.Predicate<String> hasPluginSettings,
            final java.util.function.BiPredicate<Window, String> openPluginSettingsModal,
            final java.util.function.Consumer<String> openPluginLogsHandler) {
        return new PluginDetailsDialogBuilder.HostOps() {
            @Override
            public void ensureSwingUis() {
                ShellWindowHost.ensureSwingUis();
            }

            @Override
            public JDialog createDialog(final String title, final int width, final int height) {
                return CoreDialogs.create(title, width, height);
            }

            @Override
            public JPanel createFormPanel() {
                return ShellWindowHost.createFormPanel();
            }

            @Override
            public void addFormRow(final JPanel panel, final int row, final JComponent label, final JComponent value) {
                ShellWindowHost.addFormRow(panel, row, label, value);
            }

            @Override
            public void addFormSection(final JPanel panel, final int row, final JPanel section) {
                ShellWindowHost.addFormSection(panel, row, section);
            }

            @Override
            public void finishForm(final JPanel panel) {
                ShellWindowHost.finishForm(panel);
            }

            @Override
            public String escapeHtml(final String value) {
                return ShellHtml.escape(value);
            }

            @Override
            public String renderReadme(final String markdown) {
                return PluginReadmeRenderer.render(markdown);
            }

            @Override
            public boolean hasPluginSettings(final String pluginId) {
                return hasPluginSettings.test(pluginId);
            }

            @Override
            public void showPluginSettingsModal(final Window owner, final String pluginId) {
                final boolean ignored = openPluginSettingsModal.test(owner, pluginId);
            }

            @Override
            public void openExternal(final String url) {
                openExternal.accept(url);
            }

            @Override
            public void openPluginLogs(final String pluginId) {
                openPluginLogsHandler.accept(pluginId);
            }
        };
    }

    interface CoordinatorHostAdapter extends PluginBulkUpdateCoordinator.Host, PluginLifecycleActionsCoordinator.Host {}

    static CoordinatorHostAdapter createCoordinatorHost(
            final java.util.function.BooleanSupplier closedSupplier,
            final java.util.function.BooleanSupplier busySupplier,
            final java.util.function.BiConsumer<Boolean, String> setOperationBusy,
            final java.util.function.Supplier<ActionFeedback> feedbackSupplier,
            final Runnable refreshPluginsPreservingFeedback,
            final java.util.function.Function<
                            List<dev.turboism.shell.shared.BulkUpdatePreviewDialog.UpdateItem>,
                            Optional<List<dev.turboism.shell.shared.BulkUpdatePreviewDialog.UpdateItem>>>
                    bulkUpdatePreviewConfirmer,
            final boolean customBulkPermissionConfirmer,
            final java.util.function.Predicate<
                            List<dev.turboism.shell.shared.PluginMarketReasonView.BulkPermissionItem>>
                    bulkPermissionConfirmer,
            final java.util.function.Consumer<CorePluginManagement.OperationResult> operationCompleted,
            final java.util.function.Consumer<CorePluginManagement.OperationResult> pendingDiscardCompleted,
            final java.util.function.BiConsumer<Boolean, CorePluginManagement.OperationResult> onRestrictedModeResult,
            final java.util.function.Supplier<JDialog> dialogSupplier,
            final java.util.function.Predicate<List<CorePluginManagement.PluginInfo>> batchUninstallConfirmer,
            final java.util.function.Supplier<List<CorePluginManagement.PluginInfo>> selectedPlugins,
            final java.util.function.BooleanSupplier hasEnabledThirdPartyPlugin) {
        return new CoordinatorHostAdapter() {
            @Override
            public boolean isClosed() {
                return closedSupplier.getAsBoolean();
            }

            @Override
            public boolean isBusy() {
                return busySupplier.getAsBoolean();
            }

            @Override
            public void onEdt(final Runnable task) {
                CoreDialogs.onEdt(task);
            }

            @Override
            public void setOperationBusy(final boolean busy, final String statusText) {
                setOperationBusy.accept(busy, statusText);
            }

            @Override
            public void showError(final String message, final Runnable retryAction) {
                final ActionFeedback feedback = feedbackSupplier.get();
                if (feedback != null) {
                    feedback.showError(message, retryAction);
                }
            }

            @Override
            public void showFailure(final String fallbackKey, final Throwable failure, final Runnable retryAction) {
                final ActionFeedback feedback = feedbackSupplier.get();
                if (feedback != null) {
                    feedback.showFailure(fallbackKey, failure, retryAction);
                }
            }

            @Override
            public void showSuccess(final String message) {
                final ActionFeedback feedback = feedbackSupplier.get();
                if (feedback != null) {
                    feedback.showSuccess(message);
                }
            }

            @Override
            public void showIdle(final String message) {
                final ActionFeedback feedback = feedbackSupplier.get();
                if (feedback != null) {
                    feedback.showIdle(message);
                }
            }

            @Override
            public void showBusy(final String message, final Runnable cancelAction) {
                final ActionFeedback feedback = feedbackSupplier.get();
                if (feedback != null) {
                    feedback.showBusy(message, cancelAction);
                }
            }

            @Override
            public void showProgress(final String message, final int percent, final Runnable cancelAction) {
                final ActionFeedback feedback = feedbackSupplier.get();
                if (feedback != null) {
                    feedback.showProgress(message, percent, cancelAction);
                }
            }

            @Override
            public void refreshPluginsPreservingFeedback() {
                refreshPluginsPreservingFeedback.run();
            }

            @Override
            public Optional<List<PluginBulkUpdateCoordinator.UpdateCandidate>> confirmPreview(
                    final List<PluginBulkUpdateCoordinator.UpdateCandidate> candidates) {
                final List<dev.turboism.shell.shared.BulkUpdatePreviewDialog.UpdateItem> items = candidates.stream()
                        .map(c -> new dev.turboism.shell.shared.BulkUpdatePreviewDialog.UpdateItem(
                                c.plugin(), c.displayName(), c.installedVersion(), c.targetRelease(), c.readmeUrl()))
                        .toList();
                return bulkUpdatePreviewConfirmer
                        .apply(items)
                        .map(selected -> selected.stream()
                                .map(i -> new PluginBulkUpdateCoordinator.UpdateCandidate(
                                        i.plugin(),
                                        i.displayName(),
                                        i.installedVersion(),
                                        i.targetRelease(),
                                        i.readmeUrl()))
                                .toList());
            }

            @Override
            public boolean confirmPermissionsIfCustom(
                    final List<PluginBulkUpdateCoordinator.UpdateCandidate> selectedWithPermissions) {
                if (!customBulkPermissionConfirmer) {
                    return true;
                }
                final List<dev.turboism.shell.shared.PluginMarketReasonView.BulkPermissionItem> items =
                        selectedWithPermissions.stream()
                                .map(i -> new dev.turboism.shell.shared.PluginMarketReasonView.BulkPermissionItem(
                                        i.displayName(), i.targetRelease().version(), i.targetRelease(), i.readmeUrl()))
                                .toList();
                return bulkPermissionConfirmer.test(items);
            }

            @Override
            public void operationCompleted(final CorePluginManagement.OperationResult result) {
                operationCompleted.accept(result);
            }

            @Override
            public void pendingDiscardCompleted(final CorePluginManagement.OperationResult result) {
                pendingDiscardCompleted.accept(result);
            }

            @Override
            public void onRestrictedModeResult(
                    final boolean enabled, final CorePluginManagement.OperationResult result) {
                onRestrictedModeResult.accept(enabled, result);
            }

            @Override
            public boolean confirm(final String title, final String message) {
                return CoreDialogs.confirm(dialogSupplier.get(), title, message);
            }

            @Override
            public boolean confirmBatchUninstall(final List<CorePluginManagement.PluginInfo> targets) {
                return batchUninstallConfirmer.test(targets);
            }

            @Override
            public List<CorePluginManagement.PluginInfo> selectedPlugins() {
                return selectedPlugins.get();
            }

            @Override
            public boolean hasEnabledThirdPartyPlugin() {
                return hasEnabledThirdPartyPlugin.getAsBoolean();
            }
        };
    }
}
