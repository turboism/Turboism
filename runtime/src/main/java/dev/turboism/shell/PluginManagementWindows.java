package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.shell.management.PluginBulkUpdateCoordinator;
import dev.turboism.shell.management.PluginDetailsDialogBuilder;
import dev.turboism.shell.management.PluginLifecycleActionsCoordinator;
import dev.turboism.shell.management.PluginManagementToolbarFactory;
import dev.turboism.shell.management.PluginPackageDropSupport;
import dev.turboism.shell.management.PluginRefreshCoordinator;
import dev.turboism.shell.management.PluginTableSupport;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.table.TableRowSorter;

/** Owns the plugins, plugin details, plugin market, and plugin settings windows. */
final class PluginManagementWindows {

    /** Fixed first-party online Plugin Directory page. */
    static final String PLUGIN_MARKET_PAGE = TurboismEndpoints.PLUGIN_MARKET_URL;

    static final int RUNTIME_FILTER_ALL = PluginTableSupport.RUNTIME_FILTER_ALL;
    static final int RUNTIME_FILTER_JAVA = PluginTableSupport.RUNTIME_FILTER_JAVA;
    static final int RUNTIME_FILTER_PYTHON = PluginTableSupport.RUNTIME_FILTER_PYTHON;
    static final int STATUS_FILTER_ALL = PluginTableSupport.STATUS_FILTER_ALL;
    static final int STATUS_FILTER_ENABLED = PluginTableSupport.STATUS_FILTER_ENABLED;
    static final int STATUS_FILTER_DISABLED = PluginTableSupport.STATUS_FILTER_DISABLED;
    static final int STATUS_FILTER_FAILED = PluginTableSupport.STATUS_FILTER_FAILED;
    static final int STATUS_FILTER_PENDING = PluginTableSupport.STATUS_FILTER_PENDING;

    private static final int PLUGINS_DIALOG_WIDTH = 960;
    private static final int PLUGINS_DIALOG_HEIGHT = 560;
    private static final int LAYOUT_GAP = 8;
    private static final int BUTTON_GAP = 6;
    private static final int BORDER_SMALL = 4;
    private static final int BORDER_MEDIUM = 8;
    private static final int FILTER_COLUMNS = 16;
    private static final int DOUBLE_CLICK_COUNT = 2;
    private static final String DETAILS_THREAD_NAME = "turboism-plugin-details";
    private static final String DETAILS_ACTION_KEY = "plugin-details";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String COMMON_REFRESH_KEY = "common.refresh";
    private static final String WINDOW_PLUGINS_TITLE_KEY = "window.plugins.title";
    private static final String PLUGINS_COUNT_KEY = "plugins.count";
    private static final String PLUGINS_COUNT_FILTERED_KEY = "plugins.count.filtered";
    private static final String PLUGINS_DETAILS_HINT_KEY = "plugins.details.hint";
    private static final String PLUGINS_RESTART_HINT_KEY = "plugins.restart-hint";
    private static final String PLUGINS_FILTER_KEY = "plugins.filter";
    private static final String PLUGINS_FILTER_TOOLTIP_KEY = "plugins.filter.tooltip";
    private static final String PLUGINS_STATUS_FILTER_ALL_KEY = "plugins.status-filter.all";
    private static final String PLUGINS_STATUS_FILTER_ENABLED_KEY = "plugins.status-filter.enabled";
    private static final String PLUGINS_STATUS_FILTER_DISABLED_KEY = "plugins.status-filter.disabled";
    private static final String PLUGINS_STATUS_FILTER_FAILED_KEY = "plugins.status-filter.failed";
    private static final String PLUGINS_STATUS_FILTER_PENDING_KEY = "plugins.status-filter.pending";
    private static final String PLUGINS_STATUS_FILTER_TOOLTIP_KEY = "plugins.status-filter.tooltip";
    private static final String PLUGINS_UPDATES_CHECK_KEY = "plugins.updates.check";
    private static final String PLUGINS_UPDATES_UPDATE_ALL_KEY = "plugins.updates.update-all";
    private static final String PLUGINS_MARKET_OPEN_KEY = "plugins.market.open";
    private static final String PLUGINS_INSTALL_KEY = "plugins.install";
    private static final String PLUGINS_ENABLE_KEY = "plugins.enable";
    private static final String PLUGINS_DISABLE_KEY = "plugins.disable";
    private static final String PLUGINS_DISABLE_ALL_KEY = "plugins.disable-all";
    private static final String PLUGINS_RESTRICTED_MODE_TOGGLE_NAME = "plugins.restricted-mode.toggle";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_KEY = "plugins.restricted-mode.enable";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_TOOLTIP_KEY = "plugins.restricted-mode.enable.tooltip";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_CONFIRM_KEY = "plugins.restricted-mode.enable.confirm";
    private static final String PLUGINS_RESTRICTED_MODE_EXIT_SHORT_KEY = "plugins.restricted-mode.exit-short";
    private static final String PLUGINS_RESTRICTED_MODE_EXIT_TOOLTIP_KEY = "plugins.restricted-mode.exit.tooltip";
    private static final String PLUGINS_RESTRICTED_MODE_LOAD_ENABLED_KEY = "plugins.restricted-mode.load-enabled";
    private static final String PLUGINS_UNINSTALL_KEY = "plugins.uninstall";
    private static final String PLUGINS_UNINSTALL_BATCH_CONFIRM_KEY = "plugins.uninstall.batch.confirm";
    private static final String PLUGINS_SETTINGS_KEY = "plugins.settings";
    private static final String PLUGINS_DETAILS_KEY = "plugins.details";
    private static final String PLUGINS_DETAILS_LOADING_KEY = "plugins.details.loading";
    private static final String PLUGINS_DETAILS_LOAD_FAILED_KEY = "plugins.details.load-failed";
    private static final String PLUGINS_DETAILS_OPEN_FAILED_KEY = "plugins.details.open-failed";
    private static final String MARKET_BULK_PERMISSIONS_TITLE_KEY = "market.bulk.permissions.title";
    private static final String PLUGINS_OPERATION_FAILED_KEY = "plugins.operation-failed";
    private static final String PLUGINS_PENDING_DISCARD_SUCCESS_KEY = "plugins.pending.discard.success";
    private static final String PLUGINS_PENDING_DISCARD_CONFIRM_TITLE_KEY = "plugins.pending.discard.confirm.title";
    private static final String PLUGINS_PENDING_DISCARD_CONFIRM_HEADER_KEY = "plugins.pending.discard.confirm.header";
    private static final String PLUGINS_PENDING_DISCARD_CONFIRM_NOTE_KEY = "plugins.pending.discard.confirm.note";
    private static final String PLUGINS_EMPTY_KEY = "plugins.empty";
    private static final String PLUGINS_EMPTY_FILTERED_KEY = "plugins.empty.filtered";
    private static final String PLUGINS_DND_HINT_KEY = "plugins.dnd.hint";
    private static final String PLUGINS_UNSUPPORTED_FORMAT_KEY = "plugins.result.unsupported-package-format";
    private static final String COMMON_CLEAR_FILTERS_KEY = "common.clear-filters";
    private static final String UPDATES_RETRY_KEY = "updates.install.retry";

    private static volatile Consumer<String> testUpdateUrlObserver;

    private final ShellWindowHost windowHost;
    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final SettingsContributionStore settingsStore;
    private final boolean sessionSafeMode;
    private final Consumer<String> openPluginLogsHandler;
    private final ShellWindowHost.DialogSlot pluginsSlot;
    private final ShellWindowHost.DialogSlot pluginDetailsSlot;
    private final PluginSettingsWindow pluginSettingsWindow;
    private final PluginMarketService marketService;
    private final PluginMarketWindow pluginMarketWindow;
    private final ExecutorService pluginDetailsExecutor =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(DETAILS_THREAD_NAME));
    private final PluginDetailsDialogBuilder detailsDialogBuilder;
    private final PluginPackageDropSupport packageDropSupport;
    private final PluginBulkUpdateCoordinator bulkUpdateCoordinator;
    private final PluginLifecycleActionsCoordinator lifecycleActionsCoordinator;
    private final PluginRefreshCoordinator refreshCoordinator;

    private PluginTableModel pluginTableModel;
    private JTable pluginTable;
    private TableRowSorter<PluginTableModel> pluginSorter;
    private TableEmptyState pluginTableEmptyState;
    private RestrictedModeBanner restrictedModeBanner;
    private CorePluginManagement.RestrictedModeStatus currentRestrictedModeStatus =
            CorePluginManagement.RestrictedModeStatus.inactive();
    private boolean sessionSafeModeReleasedInWindow;
    private PendingChangesBanner pendingChangesBanner;
    private boolean highlightPendingBanner;
    private ActionFeedback pluginFeedback;
    private JLabel pluginCountLabel;
    private Optional<CorePluginManagement.StartupSummary> latestStartupSummary;
    private JTextField pluginFilterField;
    private JComboBox<String> pluginRuntimeFilter;
    private JComboBox<String> pluginStatusFilter;
    private JButton checkUpdatesButton;
    private JButton updateAllButton;
    private JButton installButton;
    private JButton enableButton;
    private JButton disableButton;
    private JButton restrictedModeButton;
    private JButton disableAllButton;
    private JButton uninstallButton;
    private JButton settingsButton;
    private JButton detailsButton;
    private JButton refreshButton;
    private int busyOperationCount;
    private long pluginDetailsRequest;
    private Predicate<List<PluginMarketReasonView.BulkPermissionItem>> bulkPermissionConfirmer;
    private boolean customBulkPermissionConfirmer;
    private Function<List<BulkUpdatePreviewDialog.UpdateItem>, Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
            bulkUpdatePreviewConfirmer;
    private Predicate<CorePluginManagement.PendingChanges> pendingDiscardConfirmer;
    private Predicate<List<CorePluginManagement.PluginInfo>> batchUninstallConfirmer;

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginSettingsWindow.ControlRenderer controlRenderer) {
        this(windowHost, i18n, settingsContributions, plugins, controlRenderer, marketServiceOf(plugins), false);
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginSettingsWindow.ControlRenderer controlRenderer,
            final boolean sessionSafeMode) {
        this(
                windowHost,
                i18n,
                settingsContributions,
                plugins,
                controlRenderer,
                marketServiceOf(plugins),
                sessionSafeMode);
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginSettingsWindow.ControlRenderer controlRenderer,
            final boolean sessionSafeMode,
            final Consumer<String> openPluginLogsHandler) {
        this(
                windowHost,
                i18n,
                settingsContributions,
                plugins,
                controlRenderer,
                marketServiceOf(plugins),
                sessionSafeMode,
                openPluginLogsHandler);
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginSettingsWindow.ControlRenderer controlRenderer,
            final PluginMarketService marketService) {
        this(windowHost, i18n, settingsContributions, plugins, controlRenderer, marketService, false, ignored -> {});
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginSettingsWindow.ControlRenderer controlRenderer,
            final PluginMarketService marketService,
            final boolean sessionSafeMode) {
        this(
                windowHost,
                i18n,
                settingsContributions,
                plugins,
                controlRenderer,
                marketService,
                sessionSafeMode,
                ignored -> {});
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginSettingsWindow.ControlRenderer controlRenderer,
            final PluginMarketService marketService,
            final boolean sessionSafeMode,
            final Consumer<String> openPluginLogsHandler) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        Objects.requireNonNull(settingsContributions, "settingsContributions");
        Objects.requireNonNull(controlRenderer, "controlRenderer");
        this.settingsStore = settingsContributions instanceof SettingsContributionStore store ? store : null;
        this.sessionSafeMode = sessionSafeMode;
        this.openPluginLogsHandler = Objects.requireNonNull(openPluginLogsHandler, "openPluginLogsHandler");
        this.pluginsSlot = windowHost.dialogSlot();
        this.pluginDetailsSlot = windowHost.dialogSlot();
        this.pluginSettingsWindow = new PluginSettingsWindow(
                i18n,
                settingsStore,
                plugins,
                controlRenderer,
                pluginDetailsExecutor,
                this::showPlugins,
                this::showPluginMarket);
        this.marketService = marketService;
        this.pluginMarketWindow = marketService != null
                ? new PluginMarketWindow(
                        i18n,
                        marketService,
                        plugins,
                        Locale.getDefault(Locale.Category.DISPLAY),
                        this::hasPluginSettings,
                        this::showPluginSettingsModal,
                        this::showPlugins)
                : null;
        this.bulkPermissionConfirmer = items -> JOptionPane.showConfirmDialog(
                        pluginsSlot.current(),
                        PluginMarketReasonView.bulkPermissions(i18n, items, this::openExternal),
                        text(MARKET_BULK_PERMISSIONS_TITLE_KEY),
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE)
                == JOptionPane.YES_OPTION;
        this.bulkUpdatePreviewConfirmer = items -> BulkUpdatePreviewDialog.show(
                pluginsSlot.current(),
                i18n,
                this.marketService,
                this.marketService != null ? this.marketService.currentCatalogVersion() : 0L,
                Locale.getDefault(Locale.Category.DISPLAY),
                items,
                this::openExternal);
        this.pendingDiscardConfirmer = this::confirmDiscardPendingChanges;
        this.batchUninstallConfirmer = this::confirmBatchUninstall;
        this.detailsDialogBuilder = new PluginDetailsDialogBuilder(i18n, new DetailsDialogHostOps());
        this.packageDropSupport = new PluginPackageDropSupport(
                () -> !windowHost.isClosed() && busyOperationCount == 0,
                component -> ShellThemeTokens.linkForeground(ShellThemeTokens.isDark(component)),
                () -> {
                    if (pluginFeedback != null && busyOperationCount == 0) {
                        pluginFeedback.showIdle(text(PLUGINS_DND_HINT_KEY));
                    }
                },
                () -> {
                    if (pluginFeedback != null) {
                        pluginFeedback.showError(text(PLUGINS_UNSUPPORTED_FORMAT_KEY), null);
                    }
                },
                this::startDroppedPathInstall);
        final CoordinatorHost coordinatorHost = new CoordinatorHost();
        this.bulkUpdateCoordinator =
                new PluginBulkUpdateCoordinator(i18n, this.marketService, PLUGIN_MARKET_PAGE, coordinatorHost);
        this.lifecycleActionsCoordinator =
                new PluginLifecycleActionsCoordinator(i18n, this.plugins, this.pluginDetailsExecutor, coordinatorHost);
        this.refreshCoordinator = new PluginRefreshCoordinator(
                i18n,
                this.plugins,
                this.pluginDetailsExecutor,
                coordinatorHost,
                this.sessionSafeMode,
                () -> sessionSafeModeReleasedInWindow,
                PendingChangesBanner.CODE_UNAVAILABLE,
                pluginSettingsWindow::cachePluginDisplayNames);
        windowHost.onCloseSync(pluginDetailsExecutor::shutdownNow);
        windowHost.onCloseEdt(() -> {
            bulkUpdateCoordinator.cancelBulkUpdates();
            pluginSettingsWindow.close();
            if (pluginMarketWindow != null) {
                pluginMarketWindow.close();
            }
        });
    }

    private static PluginMarketService marketServiceOf(final CorePluginManagement plugins) {
        return plugins instanceof RuntimePluginManagementService rpms ? rpms.marketService() : null;
    }

    void setBulkPermissionConfirmer(final Predicate<List<PluginMarketReasonView.BulkPermissionItem>> confirmer) {
        this.bulkPermissionConfirmer = Objects.requireNonNull(confirmer, "confirmer");
        this.customBulkPermissionConfirmer = true;
    }

    void setBulkUpdatePreviewConfirmer(
            final Function<List<BulkUpdatePreviewDialog.UpdateItem>, Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
                    confirmer) {
        this.bulkUpdatePreviewConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    void setPendingDiscardConfirmer(final Predicate<CorePluginManagement.PendingChanges> confirmer) {
        this.pendingDiscardConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    void setBatchUninstallConfirmer(final Predicate<List<CorePluginManagement.PluginInfo>> confirmer) {
        this.batchUninstallConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    PendingChangesBanner pendingChangesBanner() {
        return pendingChangesBanner;
    }

    RestrictedModeBanner restrictedModeBanner() {
        return restrictedModeBanner;
    }

    /** Opens or focuses the plugin management dialog and refreshes installed plugins off the EDT. */
    void showPlugins() {
        pluginsSlot.openOrFocus(this::createPluginsDialog, this::refreshPlugins);
    }

    /** Opens the in-app plugin market window, or falls back to the official web directory. */
    void showPluginMarket() {
        if (pluginMarketWindow != null) {
            pluginMarketWindow.show();
        } else {
            openPluginMarketPage();
        }
    }

    /** Returns the in-app plugin market window for package-private testing. */
    PluginMarketWindow pluginMarketWindow() {
        return pluginMarketWindow;
    }

    /** Opens the plugin settings window, optionally pre-selecting a plugin. */
    void showPluginSettings(final Optional<String> initialPluginId) {
        pluginSettingsWindow.show(initialPluginId);
    }

    /** Opens a modal single-plugin settings dialog parented to {@code owner}. */
    boolean showPluginSettingsModal(final Window owner, final String pluginId) {
        return pluginSettingsWindow.showModalForPlugin(owner, pluginId);
    }

    /** Reports whether the specified plugin currently contributes any settings. */
    boolean hasPluginSettings(final String pluginId) {
        return settingsStore != null
                && pluginId != null
                && !pluginId.isBlank()
                && !settingsStore.snapshotForPlugin(pluginId).isEmpty();
    }

    /** Reports whether the background plugin-details executor has been shut down. */
    boolean executorShutdown() {
        return pluginDetailsExecutor.isShutdown();
    }

    /** Registers a test observer to intercept official market and download URL activations. */
    static void setTestUpdateUrlObserver(final Consumer<String> observer) {
        testUpdateUrlObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the test observer for official market and download URL activations. */
    static void clearTestUpdateUrlObserver() {
        testUpdateUrlObserver = null;
    }

    boolean openPluginMarketPage() {
        return openOfficialLink(PLUGIN_MARKET_PAGE);
    }

    private static boolean openOfficialLink(final String value) {
        if (!UpdateWindows.UPDATE_DOWNLOAD_PAGE.equals(value) && !PLUGIN_MARKET_PAGE.equals(value)) {
            return false;
        }
        final Consumer<String> observer = testUpdateUrlObserver;
        if (observer != null) {
            try {
                observer.accept(value);
                return true;
            } catch (RuntimeException failure) {
                return false;
            }
        }
        return ShellWindowHost.openHttpLink(value);
    }

    static boolean pluginDetailsDoubleClick(final MouseEvent event) {
        return event != null && event.getClickCount() == DOUBLE_CLICK_COUNT && SwingUtilities.isLeftMouseButton(event);
    }

    JDialog createPluginsDialog() {
        busyOperationCount = 0;
        final JDialog dialog =
                CoreDialogs.create(text(WINDOW_PLUGINS_TITLE_KEY), PLUGINS_DIALOG_WIDTH, PLUGINS_DIALOG_HEIGHT);
        dialog.setLayout(new BorderLayout(LAYOUT_GAP, LAYOUT_GAP));
        pluginTableModel = new PluginTableModel(
                i18n, () -> busyOperationCount > 0, lifecycleActionsCoordinator::togglePluginEnabled);
        final JLabel pluginCount = new JLabel(" ");
        pluginCountLabel = pluginCount;
        pluginCount.setBorder(BorderFactory.createEmptyBorder(BORDER_MEDIUM, BORDER_MEDIUM, 0, BORDER_MEDIUM));
        pluginTableModel.addTableModelListener(ignored -> {
            updatePluginCount();
            updateActionButtons();
        });
        final JPanel header = new JPanel(new BorderLayout(LAYOUT_GAP, 0));
        header.setBorder(BorderFactory.createEmptyBorder(BORDER_SMALL, 0, 0, BORDER_MEDIUM));
        final JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        header.add(pluginCount, BorderLayout.WEST);
        header.add(headerRight, BorderLayout.EAST);
        final JPanel northPanel = new JPanel(new BorderLayout(0, BORDER_SMALL));
        final JPanel topBanners = new JPanel(new BorderLayout());
        restrictedModeBanner = new RestrictedModeBanner(i18n, () -> executeSetRestrictedMode(false));
        currentRestrictedModeStatus = refreshCoordinator.initialRestrictedModeStatus();
        restrictedModeBanner.update(currentRestrictedModeStatus, false);
        pluginTableModel.setRestrictedModeActive(currentRestrictedModeStatus.active());
        topBanners.add(restrictedModeBanner, BorderLayout.NORTH);
        pendingChangesBanner = new PendingChangesBanner(i18n, this::requestDiscardPendingChanges);
        topBanners.add(pendingChangesBanner, BorderLayout.CENTER);
        northPanel.add(topBanners, BorderLayout.NORTH);
        northPanel.add(header, BorderLayout.SOUTH);
        dialog.add(northPanel, BorderLayout.NORTH);

        pluginTable = new JTable(pluginTableModel);
        pluginTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        pluginTable.getTableHeader().setReorderingAllowed(false);
        PluginTableSupport.configurePluginTableColumns(pluginTable);
        pluginSorter = new TableRowSorter<>(pluginTableModel);
        configurePluginTableSorter(pluginSorter);
        pluginTable.setRowSorter(pluginSorter);
        pluginTable.getSelectionModel().addListSelectionListener(ignored -> updateActionButtons());
        pluginTable.setToolTipText(text(PLUGINS_DETAILS_HINT_KEY));
        pluginTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (pluginDetailsDoubleClick(event)) {
                    final int row = pluginTable.rowAtPoint(event.getPoint());
                    final int column = pluginTable.columnAtPoint(event.getPoint());
                    final int modelColumn = column >= 0 ? pluginTable.convertColumnIndexToModel(column) : -1;
                    if (row >= 0 && modelColumn != PluginTableModel.COLUMN_ENABLED) {
                        pluginTable.setRowSelectionInterval(row, row);
                        showSelectedPluginDetails();
                    }
                }
            }
        });
        pluginTable
                .getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), DETAILS_ACTION_KEY);
        pluginTable.getActionMap().put(DETAILS_ACTION_KEY, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                showSelectedPluginDetails();
            }
        });
        pluginFeedback = new ActionFeedback(i18n);
        pluginFeedback.showIdle(text(PLUGINS_RESTART_HINT_KEY));

        final PluginManagementToolbarFactory.Controls controls = PluginManagementToolbarFactory.create(
                i18n,
                new PluginManagementToolbarFactory.Actions(
                        this::applyPluginFilter,
                        lifecycleActionsCoordinator::checkPluginUpdatesFromDialog,
                        bulkUpdateCoordinator::updateAllPluginsFromDialog,
                        this::showPluginMarket,
                        this::requestManualInstall,
                        () -> lifecycleActionsCoordinator.setSelectedEnabled(true),
                        () -> lifecycleActionsCoordinator.setSelectedEnabled(false),
                        this::toggleRestrictedMode,
                        lifecycleActionsCoordinator::disableAllPlugins,
                        lifecycleActionsCoordinator::uninstallSelected,
                        this::openSelectedPluginSettings,
                        this::showSelectedPluginDetails,
                        this::refreshPlugins));
        pluginFilterField = controls.filterField();
        pluginRuntimeFilter = controls.runtimeFilter();
        pluginStatusFilter = controls.statusFilter();
        checkUpdatesButton = controls.checkUpdatesButton();
        updateAllButton = controls.updateAllButton();
        installButton = controls.installButton();
        enableButton = controls.enableButton();
        disableButton = controls.disableButton();
        restrictedModeButton = controls.restrictedModeButton();
        disableAllButton = controls.disableAllButton();
        uninstallButton = controls.uninstallButton();
        settingsButton = controls.settingsButton();
        detailsButton = controls.detailsButton();
        refreshButton = controls.refreshButton();
        headerRight.add(controls.filteringPanel());

        final JPanel bottom = new JPanel(new BorderLayout(LAYOUT_GAP, BUTTON_GAP));
        bottom.setBorder(BorderFactory.createEmptyBorder(BORDER_SMALL, BORDER_MEDIUM, BORDER_MEDIUM, BORDER_MEDIUM));
        bottom.add(pluginFeedback, BorderLayout.NORTH);
        bottom.add(controls.actionsPanel(), BorderLayout.SOUTH);
        final JScrollPane tableScroll = new JScrollPane(pluginTable);
        pluginTableEmptyState = new TableEmptyState(tableScroll);
        packageDropSupport.install(pluginTable, tableScroll, pluginTableEmptyState);
        dialog.add(pluginTableEmptyState, BorderLayout.CENTER);
        dialog.add(bottom, BorderLayout.SOUTH);
        updatePluginCount();
        updateActionButtons();
        return dialog;
    }

    private void applyPluginFilter() {
        if (pluginFilterField == null || pluginRuntimeFilter == null || pluginStatusFilter == null) {
            return;
        }
        final String value = pluginFilterField.getText().trim().toLowerCase(Locale.ROOT);
        final int runtimeIdx = pluginRuntimeFilter.getSelectedIndex();
        final int statusIdx = pluginStatusFilter.getSelectedIndex();
        if (value.isEmpty() && runtimeIdx <= 0 && statusIdx <= 0) {
            pluginSorter.setRowFilter(null);
        } else {
            pluginSorter.setRowFilter(createPluginRowFilter(value, runtimeIdx, statusIdx));
        }
        updatePluginCount();
        updatePluginTableEmptyState();
        updateActionButtons();
    }

    private void requestManualInstall() {
        final String installText = text(PLUGINS_INSTALL_KEY);
        setOperationBusy(true, installText.endsWith("...") ? installText : installText + "...");
        plugins.requestInstall(result -> CoreDialogs.onEdt(() -> operationCompleted(result)));
    }

    void setDropHighlight(final boolean active) {
        packageDropSupport.setDropHighlight(active);
    }

    boolean isDropHighlightActive() {
        return packageDropSupport.isDropHighlightActive();
    }

    private void startDroppedPathInstall(final List<Path> packagePaths) {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        final String installText = text(PLUGINS_INSTALL_KEY);
        setOperationBusy(true, installText.endsWith("...") ? installText : installText + "...");
        plugins.requestInstallPaths(packagePaths, result -> CoreDialogs.onEdt(() -> operationCompleted(result)));
    }

    JDialog createPluginDetailsDialog(final CorePluginManagement.PluginDetails details) {
        return detailsDialogBuilder.build(details);
    }

    private void showSelectedPluginDetails() {
        final CorePluginManagement.PluginInfo plugin = selectedPlugin();
        if (plugin == null || windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        final long request = ++pluginDetailsRequest;
        setOperationBusy(true, text(PLUGINS_DETAILS_LOADING_KEY));
        try {
            pluginDetailsExecutor.execute(() -> {
                final CorePluginManagement.PluginDetails details;
                try {
                    details = plugins.details(plugin.id())
                            .orElseGet(() -> CorePluginManagement.PluginDetails.summary(plugin));
                } catch (RuntimeException failure) {
                    CoreDialogs.onEdt(() -> pluginDetailsFailed(request));
                    return;
                }
                CoreDialogs.onEdt(() -> showPluginDetails(request, details));
            });
        } catch (RejectedExecutionException closedExecutor) {
            pluginDetailsFailed(request);
        }
    }

    private void showPluginDetails(final long request, final CorePluginManagement.PluginDetails details) {
        if (windowHost.isClosed()) {
            return;
        }
        final boolean current = request == pluginDetailsRequest;
        setOperationBusy(false, current ? text(PLUGINS_RESTART_HINT_KEY) : null);
        if (!current) {
            return;
        }
        pluginDetailsSlot.replaceNow(createPluginDetailsDialog(details));
    }

    private void pluginDetailsFailed(final long request) {
        if (windowHost.isClosed()) {
            return;
        }
        setOperationBusy(false, null);
        if (request == pluginDetailsRequest && pluginFeedback != null) {
            pluginFeedback.showError(text(PLUGINS_DETAILS_LOAD_FAILED_KEY), this::showSelectedPluginDetails);
        }
    }

    static String formatEventImports(
            final PluginLocalization i18n, final List<CorePluginManagement.EventImport> imports) {
        return PluginDetailsDialogBuilder.formatEventImports(i18n, imports);
    }

    private void openSelectedPluginSettings() {
        final CorePluginManagement.PluginInfo plugin = selectedPlugin();
        if (plugin == null || windowHost.isClosed() || busyOperationCount > 0 || !hasPluginSettings(plugin.id())) {
            return;
        }
        showPluginSettingsModal(pluginsSlot.current(), plugin.id());
    }

    static void configurePluginTableSorter(final TableRowSorter<PluginTableModel> sorter) {
        PluginTableSupport.configurePluginTableSorter(sorter);
    }

    static OptionalLong parseStartupTimeMillis(final Object value) {
        return PluginTableSupport.parseStartupTimeMillis(value);
    }

    static String formatStartupMillis(final PluginLocalization i18n, final long loadMillis) {
        return PluginTableSupport.formatStartupMillis(i18n, loadMillis);
    }

    static RowFilter<PluginTableModel, Integer> createPluginRowFilter(final String query, final int runtimeIdx) {
        return createPluginRowFilter(query, runtimeIdx, STATUS_FILTER_ALL);
    }

    static RowFilter<PluginTableModel, Integer> createPluginRowFilter(
            final String query, final int runtimeIdx, final int statusIdx) {
        return PluginTableSupport.createPluginRowFilter(query, runtimeIdx, statusIdx);
    }

    static boolean isFailedState(final String state) {
        return PluginTableSupport.isFailedState(state);
    }

    static boolean matchesStatusFilter(final CorePluginManagement.PluginInfo plugin, final int statusIdx) {
        return PluginTableSupport.matchesStatusFilter(plugin, statusIdx);
    }

    private void openExternal(final String value) {
        if (!ShellWindowHost.openHttpLink(value)) {
            CoreDialogs.message(
                    pluginDetailsSlot.current(), text(COMMON_TURBOISM_KEY), text(PLUGINS_DETAILS_OPEN_FAILED_KEY));
        }
    }

    private void toggleRestrictedMode() {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        if (currentRestrictedModeStatus.active()) {
            executeSetRestrictedMode(false);
            return;
        }
        if (CoreDialogs.confirm(
                pluginsSlot.current(),
                text(PLUGINS_RESTRICTED_MODE_ENABLE_KEY),
                text(PLUGINS_RESTRICTED_MODE_ENABLE_CONFIRM_KEY))) {
            executeSetRestrictedMode(true);
        }
    }

    void executeSetRestrictedMode(final boolean enabled) {
        lifecycleActionsCoordinator.executeSetRestrictedMode(enabled);
    }

    void executeDisableAll() {
        lifecycleActionsCoordinator.executeDisableAll();
    }

    private boolean hasEnabledThirdPartyPlugin() {
        return pluginTableModel != null && pluginTableModel.hasEnabledThirdPartyPlugin();
    }

    private boolean confirmBatchUninstall(final List<CorePluginManagement.PluginInfo> targets) {
        final String names =
                targets.stream().map(plugin -> "• " + plugin.name()).collect(Collectors.joining("\n"));
        return CoreDialogs.confirm(
                pluginsSlot.current(),
                text(PLUGINS_UNINSTALL_KEY),
                i18n.format(PLUGINS_UNINSTALL_BATCH_CONFIRM_KEY, targets.size(), names));
    }

    private void setOperationBusy(final boolean busy, final String statusText) {
        if (windowHost.isClosed()) {
            return;
        }
        final boolean wasBusy = busyOperationCount > 0;
        if (busy) {
            busyOperationCount++;
        } else if (busyOperationCount > 0) {
            busyOperationCount--;
        }
        final boolean stillBusy = busyOperationCount > 0;
        if (pluginFeedback != null && statusText != null) {
            if (stillBusy) {
                pluginFeedback.showBusy(statusText);
            } else {
                pluginFeedback.showIdle(statusText);
            }
        }
        updateActionButtons();
        if (wasBusy != stillBusy && pluginTable != null) {
            pluginTable.repaint();
        }
    }

    private void updateActionButtons() {
        final boolean busy = busyOperationCount > 0;
        final List<CorePluginManagement.PluginInfo> selected = selectedPlugins();
        final CorePluginManagement.PluginInfo singleSelected = selected.size() == 1 ? selected.get(0) : null;
        final List<CorePluginManagement.PluginInfo> mutableSelected =
                selected.stream().filter(plugin -> !plugin.core()).toList();
        final boolean hasMutableSelection = !mutableSelected.isEmpty();
        final boolean anyCanEnable =
                mutableSelected.stream().anyMatch(plugin -> !"ENABLED".equals(plugin.desiredState()));
        final boolean anyCanDisable =
                mutableSelected.stream().anyMatch(plugin -> !"DISABLED".equals(plugin.desiredState()));
        if (checkUpdatesButton != null) checkUpdatesButton.setEnabled(!busy);
        if (updateAllButton != null) updateAllButton.setEnabled(!busy);
        if (installButton != null) installButton.setEnabled(!busy);
        if (refreshButton != null) refreshButton.setEnabled(!busy);
        if (settingsButton != null) {
            settingsButton.setEnabled(!busy && singleSelected != null && hasPluginSettings(singleSelected.id()));
        }
        if (detailsButton != null) detailsButton.setEnabled(!busy && singleSelected != null);
        if (enableButton != null) enableButton.setEnabled(!busy && anyCanEnable);
        if (disableButton != null) disableButton.setEnabled(!busy && anyCanDisable);
        if (restrictedModeButton != null) {
            if (currentRestrictedModeStatus.active()) {
                restrictedModeButton.setText(text(
                        currentRestrictedModeStatus.persistedSafeMode()
                                ? PLUGINS_RESTRICTED_MODE_EXIT_SHORT_KEY
                                : PLUGINS_RESTRICTED_MODE_LOAD_ENABLED_KEY));
                restrictedModeButton.setToolTipText(text(PLUGINS_RESTRICTED_MODE_EXIT_TOOLTIP_KEY));
            } else {
                restrictedModeButton.setText(text(PLUGINS_RESTRICTED_MODE_ENABLE_KEY));
                restrictedModeButton.setToolTipText(text(PLUGINS_RESTRICTED_MODE_ENABLE_TOOLTIP_KEY));
            }
            restrictedModeButton.setEnabled(!busy);
        }
        if (disableAllButton != null) disableAllButton.setEnabled(!busy && hasEnabledThirdPartyPlugin());
        if (uninstallButton != null) uninstallButton.setEnabled(!busy && hasMutableSelection);
        if (restrictedModeBanner != null) restrictedModeBanner.setBusy(busy);
        if (pendingChangesBanner != null) pendingChangesBanner.setBusy(busy);
    }

    private List<CorePluginManagement.PluginInfo> selectedPlugins() {
        if (pluginTable == null || pluginTableModel == null) {
            return List.of();
        }
        final int[] viewRows = pluginTable.getSelectedRows();
        if (viewRows.length == 0) {
            return List.of();
        }
        final List<CorePluginManagement.PluginInfo> selected = new ArrayList<>(viewRows.length);
        for (final int viewRow : viewRows) {
            if (viewRow >= 0 && viewRow < pluginTable.getRowCount()) {
                selected.add(pluginTableModel.plugin(pluginTable.convertRowIndexToModel(viewRow)));
            }
        }
        return List.copyOf(selected);
    }

    private CorePluginManagement.PluginInfo selectedPlugin() {
        final List<CorePluginManagement.PluginInfo> selected = selectedPlugins();
        return selected.size() == 1 ? selected.get(0) : null;
    }

    private void requestDiscardPendingChanges() {
        if (windowHost.isClosed() || busyOperationCount > 0 || pendingChangesBanner == null) {
            return;
        }
        final CorePluginManagement.PendingChanges observed = pendingChangesBanner.currentPendingChanges();
        if (!PendingChangesBanner.canDiscard(observed)) {
            return;
        }
        if (!pendingDiscardConfirmer.test(observed)) {
            return;
        }
        lifecycleActionsCoordinator.discardPendingChanges(observed);
    }

    private boolean confirmDiscardPendingChanges(final CorePluginManagement.PendingChanges observed) {
        final StringBuilder message = new StringBuilder(text(PLUGINS_PENDING_DISCARD_CONFIRM_HEADER_KEY));
        message.append("\n\n");
        for (final CorePluginManagement.PendingChange change : observed.changes()) {
            message.append("• ")
                    .append(PendingChangesBanner.formatPendingChange(i18n, change))
                    .append('\n');
        }
        message.append('\n').append(text(PLUGINS_PENDING_DISCARD_CONFIRM_NOTE_KEY));
        return CoreDialogs.confirm(
                pluginsSlot.current(), text(PLUGINS_PENDING_DISCARD_CONFIRM_TITLE_KEY), message.toString());
    }

    private void pendingDiscardCompleted(final CorePluginManagement.OperationResult result) {
        if (windowHost.isClosed()) {
            return;
        }
        setOperationBusy(false, null);
        if (pluginFeedback != null) {
            if (result.accepted() && "PLUGIN_PENDING_DISCARDED".equals(result.code())) {
                pluginFeedback.showSuccess(text(PLUGINS_PENDING_DISCARD_SUCCESS_KEY));
            } else if (result.accepted()) {
                pluginFeedback.showOperationResult(result, PLUGINS_OPERATION_FAILED_KEY, null);
            } else {
                final String formatted = UpdateFailureFormatter.formatCode(i18n, result.code(), result.message());
                pluginFeedback.showError(formatted, null);
            }
        }
        refreshPlugins(true);
    }

    void operationCompleted(final CorePluginManagement.OperationResult result) {
        setOperationBusy(false, null);
        final boolean recoveryRequired =
                !result.accepted() && UpdateFailureFormatter.CODE_PENDING_RECOVERY_REQUIRED.equals(result.code());
        final boolean missingLocalDependency = !result.accepted()
                && ("PLUGIN_DEPENDENCY_MISSING".equals(result.code())
                        || "PLUGIN_DEPENDENCY_INCOMPATIBLE".equals(result.code()));
        if (pluginFeedback != null) {
            if (recoveryRequired) {
                pluginFeedback.showError(
                        UpdateFailureFormatter.formatCode(i18n, result.code(), result.message()), null);
            } else if (missingLocalDependency && marketService != null) {
                final String reason = ShellResultLocalizer.formatRejected(i18n, result);
                pluginFeedback.showError(reason, null, text(PLUGINS_MARKET_OPEN_KEY), this::showPluginMarket);
            } else {
                pluginFeedback.showOperationResult(result, PLUGINS_OPERATION_FAILED_KEY, null);
            }
        }
        if (recoveryRequired) {
            highlightPendingBanner = true;
        }
        refreshPlugins(true);
    }

    void refreshPlugins() {
        refreshPlugins(false);
    }

    private void refreshPlugins(final boolean preserveFeedback) {
        refreshCoordinator.refresh(preserveFeedback, this::applyRefreshSnapshot, this::pluginRefreshFailed);
    }

    private void applyRefreshSnapshot(final PluginRefreshCoordinator.RefreshSnapshot snapshot) {
        if (windowHost.isClosed()) {
            return;
        }
        if (snapshot.requestId() != refreshCoordinator.currentRequestId() || pluginTableModel == null) {
            setOperationBusy(false, null);
            return;
        }
        latestStartupSummary = snapshot.startupSummary();
        currentRestrictedModeStatus = snapshot.restrictedModeStatus();
        pluginTableModel.setRestrictedModeActive(currentRestrictedModeStatus.active());
        pluginTableModel.setPlugins(snapshot.installed());
        updatePluginCount();
        updatePluginTableEmptyState();
        setOperationBusy(false, snapshot.preserveFeedback() ? null : text(PLUGINS_RESTART_HINT_KEY));
        if (restrictedModeBanner != null) {
            restrictedModeBanner.update(currentRestrictedModeStatus, busyOperationCount > 0);
        }
        if (pendingChangesBanner != null) {
            final boolean highlight = highlightPendingBanner;
            highlightPendingBanner = false;
            pendingChangesBanner.update(snapshot.pendingChanges(), busyOperationCount > 0, highlight);
        }
    }

    private void pluginRefreshFailed(final long request, final Throwable failure) {
        if (windowHost.isClosed()) {
            return;
        }
        setOperationBusy(false, null);
        if (request == refreshCoordinator.currentRequestId()) {
            if (pluginFeedback != null) {
                pluginFeedback.showFailure(PLUGINS_OPERATION_FAILED_KEY, failure, this::refreshPlugins);
            }
            if (pluginTableEmptyState != null && (pluginTableModel == null || pluginTableModel.getRowCount() == 0)) {
                pluginTableEmptyState.showError(
                        text(PLUGINS_OPERATION_FAILED_KEY),
                        UpdateFailureFormatter.format(i18n, failure),
                        text(UPDATES_RETRY_KEY),
                        this::refreshPlugins);
            }
        }
    }

    private boolean hasPluginFilter() {
        return (pluginFilterField != null && !pluginFilterField.getText().isBlank())
                || (pluginRuntimeFilter != null && pluginRuntimeFilter.getSelectedIndex() > 0)
                || (pluginStatusFilter != null && pluginStatusFilter.getSelectedIndex() > 0);
    }

    private void updatePluginCount() {
        if (pluginCountLabel == null || pluginTableModel == null) {
            return;
        }
        final String baseCount;
        if (hasPluginFilter() && pluginTable != null) {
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

    private void updatePluginTableEmptyState() {
        if (pluginTableEmptyState == null || pluginTable == null || pluginTableModel == null) {
            return;
        }
        if (pluginTable.getRowCount() > 0) {
            pluginTableEmptyState.showContent();
            return;
        }
        if (hasPluginFilter()) {
            pluginTableEmptyState.showEmpty(text(PLUGINS_EMPTY_FILTERED_KEY), text(COMMON_CLEAR_FILTERS_KEY), () -> {
                if (pluginFilterField != null) pluginFilterField.setText("");
                if (pluginRuntimeFilter != null) pluginRuntimeFilter.setSelectedIndex(0);
                if (pluginStatusFilter != null) pluginStatusFilter.setSelectedIndex(0);
            });
        } else {
            pluginTableEmptyState.showEmpty(text(PLUGINS_EMPTY_KEY));
        }
    }

    static String localizeState(final PluginLocalization i18n, final String rawState) {
        return PluginTableSupport.localizeState(i18n, rawState);
    }

    static String localizePendingOperation(final PluginLocalization i18n, final String rawPending) {
        return PluginTableSupport.localizePendingOperation(i18n, rawPending);
    }

    static String formatStatus(final PluginLocalization i18n, final CorePluginManagement.PluginInfo plugin) {
        return formatStatus(i18n, plugin, false);
    }

    static String formatStatus(
            final PluginLocalization i18n,
            final CorePluginManagement.PluginInfo plugin,
            final boolean restrictedModeActive) {
        return PluginTableSupport.formatStatus(i18n, plugin, restrictedModeActive);
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    private final class DetailsDialogHostOps implements PluginDetailsDialogBuilder.HostOps {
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
            return PluginManagementWindows.this.hasPluginSettings(pluginId);
        }

        @Override
        public void showPluginSettingsModal(final Window owner, final String pluginId) {
            PluginManagementWindows.this.showPluginSettingsModal(owner, pluginId);
        }

        @Override
        public void openExternal(final String url) {
            PluginManagementWindows.this.openExternal(url);
        }

        @Override
        public void openPluginLogs(final String pluginId) {
            openPluginLogsHandler.accept(pluginId);
        }
    }

    private final class CoordinatorHost
            implements PluginBulkUpdateCoordinator.Host, PluginLifecycleActionsCoordinator.Host {
        @Override
        public boolean isClosed() {
            return windowHost.isClosed();
        }

        @Override
        public boolean isBusy() {
            return busyOperationCount > 0;
        }

        @Override
        public void onEdt(final Runnable task) {
            CoreDialogs.onEdt(task);
        }

        @Override
        public void setOperationBusy(final boolean busy, final String statusText) {
            PluginManagementWindows.this.setOperationBusy(busy, statusText);
        }

        @Override
        public void showError(final String message, final Runnable retryAction) {
            if (pluginFeedback != null) {
                pluginFeedback.showError(message, retryAction);
            }
        }

        @Override
        public void showFailure(final String fallbackKey, final Throwable failure, final Runnable retryAction) {
            if (pluginFeedback != null) {
                pluginFeedback.showFailure(fallbackKey, failure, retryAction);
            }
        }

        @Override
        public void showSuccess(final String message) {
            if (pluginFeedback != null) {
                pluginFeedback.showSuccess(message);
            }
        }

        @Override
        public void showIdle(final String message) {
            if (pluginFeedback != null) {
                pluginFeedback.showIdle(message);
            }
        }

        @Override
        public void showBusy(final String message, final Runnable cancelAction) {
            if (pluginFeedback != null) {
                pluginFeedback.showBusy(message, cancelAction);
            }
        }

        @Override
        public void showProgress(final String message, final int percent, final Runnable cancelAction) {
            if (pluginFeedback != null) {
                pluginFeedback.showProgress(message, percent, cancelAction);
            }
        }

        @Override
        public void refreshPluginsPreservingFeedback() {
            refreshPlugins(true);
        }

        @Override
        public Optional<List<PluginBulkUpdateCoordinator.UpdateCandidate>> confirmPreview(
                final List<PluginBulkUpdateCoordinator.UpdateCandidate> candidates) {
            final List<BulkUpdatePreviewDialog.UpdateItem> items = candidates.stream()
                    .map(c -> new BulkUpdatePreviewDialog.UpdateItem(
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
            final List<PluginMarketReasonView.BulkPermissionItem> items = selectedWithPermissions.stream()
                    .map(i -> new PluginMarketReasonView.BulkPermissionItem(
                            i.displayName(), i.targetRelease().version(), i.targetRelease(), i.readmeUrl()))
                    .toList();
            return bulkPermissionConfirmer.test(items);
        }

        @Override
        public void operationCompleted(final CorePluginManagement.OperationResult result) {
            PluginManagementWindows.this.operationCompleted(result);
        }

        @Override
        public void pendingDiscardCompleted(final CorePluginManagement.OperationResult result) {
            PluginManagementWindows.this.pendingDiscardCompleted(result);
        }

        @Override
        public void onRestrictedModeResult(final boolean enabled, final CorePluginManagement.OperationResult result) {
            if (result.accepted()) {
                sessionSafeModeReleasedInWindow = !enabled;
            }
            PluginManagementWindows.this.operationCompleted(result);
        }

        @Override
        public boolean confirm(final String title, final String message) {
            return CoreDialogs.confirm(pluginsSlot.current(), title, message);
        }

        @Override
        public boolean confirmBatchUninstall(final List<CorePluginManagement.PluginInfo> targets) {
            return batchUninstallConfirmer.test(targets);
        }

        @Override
        public List<CorePluginManagement.PluginInfo> selectedPlugins() {
            return PluginManagementWindows.this.selectedPlugins();
        }

        @Override
        public boolean hasEnabledThirdPartyPlugin() {
            return PluginManagementWindows.this.hasEnabledThirdPartyPlugin();
        }
    }

    static final class PluginTableModel extends PluginTableSupport.PluginTableModelBase {

        PluginTableModel(final PluginLocalization i18n) {
            super(i18n, () -> false, (plugin, enabled) -> {});
        }

        PluginTableModel(
                final PluginLocalization i18n,
                final BooleanSupplier busySupplier,
                final BiConsumer<CorePluginManagement.PluginInfo, Boolean> enabledToggleHandler) {
            super(i18n, busySupplier, enabledToggleHandler);
        }
    }
}
