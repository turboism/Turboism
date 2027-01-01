package dev.turboism.shell.management;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.BulkUpdatePreviewDialog;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.PluginMarketReasonView;
import dev.turboism.shell.shared.ShellResultLocalizer;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.shell.shared.TableEmptyState;
import dev.turboism.shell.shared.UpdateFailureFormatter;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.table.TableRowSorter;

/** Owns the plugins, plugin details, plugin market, and plugin settings windows. */
public final class PluginManagementWindows {

    /** Fixed first-party online Plugin Directory page. */
    /** Official web plugin market page URL. */
    public static final String PLUGIN_MARKET_PAGE = TurboismEndpoints.PLUGIN_MARKET_URL;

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
    private static final String DETAILS_THREAD_NAME = "turboism-plugin-details";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String WINDOW_PLUGINS_TITLE_KEY = "window.plugins.title";
    private static final String PLUGINS_DETAILS_HINT_KEY = "plugins.details.hint";
    private static final String PLUGINS_RESTART_HINT_KEY = "plugins.restart-hint";
    private static final String PLUGINS_MARKET_OPEN_KEY = "plugins.market.open";
    private static final String PLUGINS_INSTALL_KEY = "plugins.install";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_KEY = "plugins.restricted-mode.enable";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_CONFIRM_KEY = "plugins.restricted-mode.enable.confirm";
    private static final String PLUGINS_DETAILS_LOADING_KEY = "plugins.details.loading";
    private static final String PLUGINS_DETAILS_LOAD_FAILED_KEY = "plugins.details.load-failed";
    private static final String PLUGINS_DETAILS_OPEN_FAILED_KEY = "plugins.details.open-failed";
    private static final String MARKET_BULK_PERMISSIONS_TITLE_KEY = "market.bulk.permissions.title";
    private static final String PLUGINS_OPERATION_FAILED_KEY = "plugins.operation-failed";
    private static final String PLUGINS_PENDING_DISCARD_SUCCESS_KEY = "plugins.pending.discard.success";
    private static final String PLUGINS_DND_HINT_KEY = "plugins.dnd.hint";
    private static final String PLUGINS_UNSUPPORTED_FORMAT_KEY = "plugins.result.unsupported-package-format";
    private static final String UPDATES_RETRY_KEY = "updates.install.retry";

    private static volatile Consumer<String> testUpdateUrlObserver;

    private final ShellWindowHost windowHost;
    private final PluginLocalization i18n;
    private final CorePluginManagement plugins;
    private final SettingsContributionStore settingsStore;
    private final boolean sessionSafeMode;
    private final Runnable openPluginMarketHandler;
    private final BiPredicate<Window, String> openPluginSettingsModalHandler;
    private final Consumer<List<CorePluginManagement.PluginInfo>> onPluginsRefreshedHandler;
    private final Consumer<String> openPluginLogsHandler;
    private final ShellWindowHost.DialogSlot pluginsSlot;
    private final ShellWindowHost.DialogSlot pluginDetailsSlot;
    private final PluginMarketService marketService;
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
    private PluginManagementToolbarFactory.Controls toolbarControls;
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

    /** Cross-domain navigation callbacks supplied by the composition root ({@code CoreShell}). */
    public record NavigationCallbacks(
            Runnable openPluginMarket,
            BiPredicate<Window, String> openPluginSettingsModal,
            Consumer<List<CorePluginManagement.PluginInfo>> onPluginsRefreshed,
            Consumer<String> openPluginLogs) {
        /**
         * Returns default no-op callbacks suitable for standalone tests.
         *
         * @return the result
         */
        public static NavigationCallbacks defaults() {
            return new NavigationCallbacks(null, (owner, pluginId) -> false, ignored -> {}, ignored -> {});
        }
    }

    /**
     * Creates plugin management windows with default callbacks.
     *
     * @param windowHost the window host
     * @param i18n the i18n
     * @param settingsContributions the settings contributions
     * @param plugins the plugins
     */
    public PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins) {
        this(
                windowHost,
                i18n,
                settingsContributions,
                plugins,
                marketServiceOf(plugins),
                false,
                NavigationCallbacks.defaults());
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final boolean sessionSafeMode) {
        this(
                windowHost,
                i18n,
                settingsContributions,
                plugins,
                marketServiceOf(plugins),
                sessionSafeMode,
                NavigationCallbacks.defaults());
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginMarketService marketService) {
        this(windowHost, i18n, settingsContributions, plugins, marketService, false, NavigationCallbacks.defaults());
    }

    /**
     * Creates plugin management windows with full collaborators and cross-domain navigation callbacks.
     *
     * @param windowHost the window host
     * @param i18n the i18n
     * @param settingsContributions the settings contributions
     * @param plugins the plugins
     * @param marketService the market service
     * @param sessionSafeMode the session safe mode
     * @param callbacks the callbacks
     */
    public PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginMarketService marketService,
            final boolean sessionSafeMode,
            final NavigationCallbacks callbacks) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        Objects.requireNonNull(settingsContributions, "settingsContributions");
        final NavigationCallbacks resolvedCallbacks = callbacks != null ? callbacks : NavigationCallbacks.defaults();
        this.settingsStore = settingsContributions instanceof SettingsContributionStore store ? store : null;
        this.sessionSafeMode = sessionSafeMode;
        this.openPluginMarketHandler = resolvedCallbacks.openPluginMarket();
        this.openPluginSettingsModalHandler = resolvedCallbacks.openPluginSettingsModal() != null
                ? resolvedCallbacks.openPluginSettingsModal()
                : (owner, pluginId) -> false;
        this.onPluginsRefreshedHandler =
                resolvedCallbacks.onPluginsRefreshed() != null ? resolvedCallbacks.onPluginsRefreshed() : ignored -> {};
        this.openPluginLogsHandler =
                resolvedCallbacks.openPluginLogs() != null ? resolvedCallbacks.openPluginLogs() : ignored -> {};
        this.pluginsSlot = windowHost.dialogSlot();
        this.pluginDetailsSlot = windowHost.dialogSlot();
        this.marketService = marketService;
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
        this.detailsDialogBuilder = new PluginDetailsDialogBuilder(
                i18n,
                PluginManagementViewSupport.createDetailsHostOps(
                        this::openExternal,
                        this::hasPluginSettings,
                        this::showPluginSettingsModal,
                        openPluginLogsHandler));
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
        final PluginManagementViewSupport.CoordinatorHostAdapter coordinatorHost =
                PluginManagementViewSupport.createCoordinatorHost(
                        windowHost::isClosed,
                        () -> busyOperationCount > 0,
                        this::setOperationBusy,
                        () -> pluginFeedback,
                        () -> refreshPlugins(true),
                        items -> this.bulkUpdatePreviewConfirmer.apply(items),
                        this.customBulkPermissionConfirmer,
                        this.bulkPermissionConfirmer,
                        this::operationCompleted,
                        this::pendingDiscardCompleted,
                        (enabled, result) -> {
                            if (result.accepted()) {
                                sessionSafeModeReleasedInWindow = !enabled;
                            }
                            operationCompleted(result);
                        },
                        pluginsSlot::current,
                        targets -> this.batchUninstallConfirmer.test(targets),
                        this::selectedPlugins,
                        this::hasEnabledThirdPartyPlugin);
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
                this.onPluginsRefreshedHandler);
        windowHost.onCloseSync(pluginDetailsExecutor::shutdownNow);
        windowHost.onCloseEdt(bulkUpdateCoordinator::cancelBulkUpdates);
    }

    private static PluginMarketService marketServiceOf(final CorePluginManagement plugins) {
        return plugins instanceof RuntimePluginManagementService rpms ? rpms.marketService() : null;
    }

    void setBulkUpdatePreviewConfirmer(
            final Function<List<BulkUpdatePreviewDialog.UpdateItem>, Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
                    confirmer) {
        this.bulkUpdatePreviewConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    /**
     * Sets pending discard confirmer.
     *
     * @param confirmer the confirmer
     */
    public void setPendingDiscardConfirmer(final Predicate<CorePluginManagement.PendingChanges> confirmer) {
        this.pendingDiscardConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    void setBatchUninstallConfirmer(final Predicate<List<CorePluginManagement.PluginInfo>> confirmer) {
        this.batchUninstallConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    /**
     * Handles pending changes banner.
     *
     * @return the result
     */
    public PendingChangesBanner pendingChangesBanner() {
        return pendingChangesBanner;
    }

    RestrictedModeBanner restrictedModeBanner() {
        return restrictedModeBanner;
    }

    /** Opens or focuses the plugin management dialog and refreshes installed plugins off the EDT. */
    public void showPlugins() {
        pluginsSlot.openOrFocus(this::createPluginsDialog, this::refreshPlugins);
    }

    /** Opens the in-app plugin market window via callback, or falls back to the official web directory. */
    public void showPluginMarket() {
        if (openPluginMarketHandler != null) {
            openPluginMarketHandler.run();
        } else {
            openPluginMarketPage();
        }
    }

    /** Opens a modal single-plugin settings dialog parented to {@code owner}. */
    boolean showPluginSettingsModal(final Window owner, final String pluginId) {
        return openPluginSettingsModalHandler.test(owner, pluginId);
    }

    /**
     * Reports whether the specified plugin currently contributes any settings.
     *
     * @param pluginId the plugin id
     * @return the result
     */
    public boolean hasPluginSettings(final String pluginId) {
        return settingsStore != null
                && pluginId != null
                && !pluginId.isBlank()
                && !settingsStore.snapshotForPlugin(pluginId).isEmpty();
    }

    /**
     * Reports whether the background plugin-details executor has been shut down.
     *
     * @return the result
     */
    public boolean executorShutdown() {
        return pluginDetailsExecutor.isShutdown();
    }

    /**
     * Returns the resolved market service for the given plugin management service, if available.
     *
     * @param plugins the plugins
     * @return the result
     */
    public static PluginMarketService resolveMarketService(final CorePluginManagement plugins) {
        return marketServiceOf(plugins);
    }

    /**
     * Registers a test observer to intercept official market and download URL activations.
     *
     * @param observer the observer
     */
    public static void setTestUpdateUrlObserver(final Consumer<String> observer) {
        testUpdateUrlObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the test observer for official market and download URL activations. */
    public static void clearTestUpdateUrlObserver() {
        testUpdateUrlObserver = null;
    }

    /**
     * Handles open plugin market page.
     *
     * @return the result
     */
    public static boolean openPluginMarketPage() {
        return openOfficialLink(PLUGIN_MARKET_PAGE);
    }

    private static boolean openOfficialLink(final String value) {
        if (!TurboismEndpoints.DOWNLOAD_PAGE_URL.equals(value) && !PLUGIN_MARKET_PAGE.equals(value)) {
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

    /**
     * Handles plugin details double click.
     *
     * @param event the event
     * @return the result
     */
    public static boolean pluginDetailsDoubleClick(final MouseEvent event) {
        return PluginTableSupport.isDetailsDoubleClick(event);
    }

    /**
     * Creates plugins dialog.
     *
     * @return the result
     */
    public JDialog createPluginsDialog() {
        busyOperationCount = 0;
        final PluginManagementViewSupport.DialogWidgets widgets = PluginManagementViewSupport.buildPluginsDialog(
                i18n,
                PLUGINS_DIALOG_WIDTH,
                PLUGINS_DIALOG_HEIGHT,
                LAYOUT_GAP,
                BUTTON_GAP,
                BORDER_SMALL,
                BORDER_MEDIUM,
                () -> busyOperationCount > 0,
                lifecycleActionsCoordinator::togglePluginEnabled,
                () -> {
                    updatePluginCount();
                    updateActionButtons();
                },
                () -> executeSetRestrictedMode(false),
                this::requestDiscardPendingChanges,
                this::updateActionButtons,
                this::showSelectedPluginDetails,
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
                        this::refreshPlugins),
                refreshCoordinator,
                packageDropSupport);
        pluginTableModel = widgets.tableModel();
        pluginCountLabel = widgets.countLabel();
        restrictedModeBanner = widgets.restrictedModeBanner();
        currentRestrictedModeStatus = widgets.restrictedModeStatus();
        pendingChangesBanner = widgets.pendingChangesBanner();
        pluginTable = widgets.table();
        pluginSorter = widgets.sorter();
        pluginFeedback = widgets.feedback();
        toolbarControls = widgets.toolbarControls();
        pluginFilterField = toolbarControls.filterField();
        pluginRuntimeFilter = toolbarControls.runtimeFilter();
        pluginStatusFilter = toolbarControls.statusFilter();
        checkUpdatesButton = toolbarControls.checkUpdatesButton();
        updateAllButton = toolbarControls.updateAllButton();
        installButton = toolbarControls.installButton();
        enableButton = toolbarControls.enableButton();
        disableButton = toolbarControls.disableButton();
        restrictedModeButton = toolbarControls.restrictedModeButton();
        disableAllButton = toolbarControls.disableAllButton();
        uninstallButton = toolbarControls.uninstallButton();
        settingsButton = toolbarControls.settingsButton();
        detailsButton = toolbarControls.detailsButton();
        refreshButton = toolbarControls.refreshButton();
        pluginTableEmptyState = widgets.emptyState();
        updatePluginCount();
        updateActionButtons();
        return widgets.dialog();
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

    /**
     * Creates plugin details dialog.
     *
     * @param details the details
     * @return the result
     */
    public JDialog createPluginDetailsDialog(final CorePluginManagement.PluginDetails details) {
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

    /**
     * Handles format event imports.
     *
     * @param i18n the i18n
     * @param imports the imports
     * @return the result
     */
    public static String formatEventImports(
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
        return PluginManagementViewSupport.confirmBatchUninstall(pluginsSlot.current(), i18n, targets);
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
        PluginManagementToolbarFactory.updateActionButtons(
                toolbarControls,
                i18n,
                busy,
                selectedPlugins(),
                this::hasPluginSettings,
                currentRestrictedModeStatus,
                hasEnabledThirdPartyPlugin());
        if (restrictedModeBanner != null) restrictedModeBanner.setBusy(busy);
        if (pendingChangesBanner != null) pendingChangesBanner.setBusy(busy);
    }

    private List<CorePluginManagement.PluginInfo> selectedPlugins() {
        return PluginTableSupport.selectedPlugins(pluginTable, pluginTableModel);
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
        return PluginManagementViewSupport.confirmDiscardPendingChanges(pluginsSlot.current(), i18n, observed);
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

    /**
     * Handles operation completed.
     *
     * @param result the result
     */
    public void operationCompleted(final CorePluginManagement.OperationResult result) {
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

    /** Handles refresh plugins. */
    public void refreshPlugins() {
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
        PluginManagementViewSupport.updatePluginCount(
                i18n,
                pluginCountLabel,
                pluginTableModel,
                pluginTable,
                hasPluginFilter(),
                latestStartupSummary,
                refreshCoordinator);
    }

    private void updatePluginTableEmptyState() {
        PluginManagementViewSupport.updatePluginTableEmptyState(
                i18n,
                pluginTableEmptyState,
                pluginTable,
                pluginTableModel,
                hasPluginFilter(),
                pluginFilterField,
                pluginRuntimeFilter,
                pluginStatusFilter);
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

    /** Shell UI plugin table model type. */
    public static final class PluginTableModel extends PluginTableSupport.PluginTableModelBase {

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
