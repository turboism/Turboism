package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.ui.panel.CollapsibleSection;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetAdapter;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TooManyListenersException;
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
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;

/** Owns the plugins, plugin details, plugin market, and plugin settings windows. */
final class PluginManagementWindows {

    /** Fixed first-party online Plugin Directory page. */
    static final String PLUGIN_MARKET_PAGE = TurboismEndpoints.PLUGIN_MARKET_URL;

    private static final int PLUGINS_DIALOG_WIDTH = 960;
    private static final int PLUGINS_DIALOG_HEIGHT = 560;
    private static final int DETAILS_DIALOG_WIDTH = 760;
    private static final int DETAILS_DIALOG_HEIGHT = 620;
    private static final int LAYOUT_GAP = 8;
    private static final int BUTTON_GAP = 6;
    private static final int BORDER_SMALL = 4;
    private static final int BORDER_MEDIUM = 8;
    private static final int FILTER_COLUMNS = 16;
    private static final int DOUBLE_CLICK_COUNT = 2;
    private static final int VERSION_GROUP_SIZE = 5;
    static final int RUNTIME_FILTER_ALL = 0;
    static final int RUNTIME_FILTER_JAVA = 1;
    static final int RUNTIME_FILTER_PYTHON = 2;
    static final int STATUS_FILTER_ALL = 0;
    static final int STATUS_FILTER_ENABLED = 1;
    static final int STATUS_FILTER_DISABLED = 2;
    static final int STATUS_FILTER_FAILED = 3;
    static final int STATUS_FILTER_PENDING = 4;
    private static final Set<String> FAILED_STATES = Set.of(
            "LOAD_FAILED",
            "ENABLE_FAILED",
            "DISABLE_FAILED",
            "DEPENDENCY_FAILED",
            "PERMISSION_DENIED",
            "INVALID_DESCRIPTOR",
            "CLASSLOADER_FAILED",
            "SHUTDOWN_FAILED");
    private static final String DETAILS_THREAD_NAME = "turboism-plugin-details";
    private static final String DETAILS_ACTION_KEY = "plugin-details";
    private static final String HTML_CONTENT_TYPE = "text/html";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String COMMON_REFRESH_KEY = "common.refresh";
    private static final String COMMON_CLOSE_KEY = "common.close";
    private static final String COMMON_NONE_KEY = "common.none";
    private static final String COMMON_YES_KEY = "common.yes";
    private static final String COMMON_NO_KEY = "common.no";
    private static final String WINDOW_PLUGINS_TITLE_KEY = "window.plugins.title";
    private static final String WINDOW_PLUGIN_DETAILS_TITLE_KEY = "window.plugin-details.title";
    private static final String PLUGINS_COUNT_KEY = "plugins.count";
    private static final String PLUGINS_COUNT_FILTERED_KEY = "plugins.count.filtered";
    private static final String PLUGINS_STARTUP_TIME_MS_KEY = "plugins.startup-time.ms";
    private static final String PLUGINS_STARTUP_SUMMARY_KEY = "plugins.startup-summary";
    private static final String PLUGINS_STARTUP_SUMMARY_WITH_EDT_KEY = "plugins.startup-summary.with-edt";
    private static final String PLUGINS_DETAILS_STARTUP_TIME_KEY = "plugins.details.startup-time";
    private static final String PLUGINS_DETAILS_EDT_WAIT_KEY = "plugins.details.edt-wait";
    private static final String PLUGINS_DETAILS_EDT_WAIT_VALUE_KEY = "plugins.details.edt-wait.value";
    private static final String PLUGINS_DETAILS_EDT_WAIT_NONE_KEY = "plugins.details.edt-wait.none";
    private static final String PLUGINS_DETAILS_STARTUP_PHASES_KEY = "plugins.details.startup-phases";
    private static final String STARTUP_TIME_PLACEHOLDER = "-";
    private static final String PLUGINS_REFRESHING_KEY = "plugins.refreshing";
    private static final String PENDING_UPDATE_PREFIX = "UPDATE (";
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
    private static final String PLUGINS_ENABLE_BATCH_BUSY_KEY = "plugins.enable.batch.busy";
    private static final String PLUGINS_DISABLE_BATCH_BUSY_KEY = "plugins.disable.batch.busy";
    private static final String PLUGINS_DISABLE_ALL_KEY = "plugins.disable-all";
    private static final String PLUGINS_DISABLE_ALL_CONFIRM_KEY = "plugins.disable-all.confirm";
    private static final String PLUGINS_RESTRICTED_MODE_TOGGLE_NAME = "plugins.restricted-mode.toggle";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_KEY = "plugins.restricted-mode.enable";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_TOOLTIP_KEY = "plugins.restricted-mode.enable.tooltip";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_CONFIRM_KEY = "plugins.restricted-mode.enable.confirm";
    private static final String PLUGINS_RESTRICTED_MODE_EXIT_SHORT_KEY = "plugins.restricted-mode.exit-short";
    private static final String PLUGINS_RESTRICTED_MODE_EXIT_TOOLTIP_KEY = "plugins.restricted-mode.exit.tooltip";
    private static final String PLUGINS_RESTRICTED_MODE_LOAD_ENABLED_KEY = "plugins.restricted-mode.load-enabled";
    private static final String PLUGINS_RESTRICTED_MODE_BUSY_ENABLE_KEY = "plugins.restricted-mode.busy.enable";
    private static final String PLUGINS_RESTRICTED_MODE_BUSY_EXIT_KEY = "plugins.restricted-mode.busy.exit";
    private static final String PLUGINS_STATE_RESTRICTED_PAUSED_KEY = "plugins.state.restricted-paused";
    private static final String PLUGINS_STATUS_RESTART_TO_ISOLATE_KEY = "plugins.status.restart-to-isolate";
    private static final String PLUGINS_UNINSTALL_KEY = "plugins.uninstall";
    private static final String PLUGINS_UNINSTALL_CONFIRM_KEY = "plugins.uninstall.confirm";
    private static final String PLUGINS_UNINSTALL_BATCH_BUSY_KEY = "plugins.uninstall.batch.busy";
    private static final String PLUGINS_UNINSTALL_BATCH_CONFIRM_KEY = "plugins.uninstall.batch.confirm";
    private static final String PLUGINS_SETTINGS_KEY = "plugins.settings";
    private static final String PLUGINS_DETAILS_KEY = "plugins.details";
    private static final String PLUGINS_DETAILS_LOADING_KEY = "plugins.details.loading";
    private static final String PLUGINS_DETAILS_LOAD_FAILED_KEY = "plugins.details.load-failed";
    private static final String PLUGINS_DETAILS_README_UNAVAILABLE_KEY = "plugins.details.readme-unavailable";
    private static final String PLUGINS_DETAILS_METADATA_KEY = "plugins.details.metadata";
    private static final String PLUGINS_DETAILS_TECHNICAL_SECTION_KEY = "plugins.details.technical-section";
    private static final String PLUGINS_DETAILS_EVENT_REQUIRED_KEY = "plugins.details.event-import.required";
    private static final String PLUGINS_DETAILS_EVENT_OPTIONAL_KEY = "plugins.details.event-import.optional";
    private static final String PLUGINS_DETAILS_README_KEY = "plugins.details.readme";
    private static final String PLUGINS_DETAILS_OPEN_WEBSITE_KEY = "plugins.details.open-website";
    private static final String PLUGINS_DETAILS_OPEN_FAILED_KEY = "plugins.details.open-failed";
    private static final String PLUGINS_DETAILS_UNDECLARED_KEY = "plugins.details.undeclared";
    private static final String PLUGINS_CATEGORY_PREFIX = "plugin.category.";
    private static final String MARKET_HOT_RELOAD_SUPPORTED_KEY = "market.hot-reload.supported";
    private static final String MARKET_HOT_RELOAD_RESTART_KEY = "market.hot-reload.restart-required";
    private static final String PLUGINS_UPDATES_UNAVAILABLE_KEY = "plugins.updates.unavailable";
    private static final String PLUGINS_UPDATES_CHECKING_KEY = "plugins.updates.checking";
    private static final String PLUGINS_UPDATES_READY_KEY = "plugins.updates.hint.ready";
    private static final String PLUGINS_UPDATES_UP_TO_DATE_KEY = "plugins.updates.up-to-date";
    private static final String MARKET_STATUS_LOADING_KEY = "market.status.loading";
    private static final String MARKET_STATUS_CANCELLED_KEY = "market.status.cancelled";
    private static final String MARKET_BULK_PROGRESS_KEY = "market.bulk.progress";
    private static final String MARKET_BULK_SUMMARY_KEY = "market.bulk.summary";
    private static final String MARKET_BULK_SUMMARY_ISSUES_KEY = "market.bulk.summary.with-issues";
    private static final String MARKET_BULK_PERMISSIONS_TITLE_KEY = "market.bulk.permissions.title";
    private static final String PLUGINS_OPERATION_FAILED_KEY = "plugins.operation-failed";
    private static final String PLUGINS_PENDING_DISCARD_BUSY_KEY = "plugins.pending.discard.busy";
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
    private final ShellWindowHost.DialogSlot pluginsSlot;
    private final ShellWindowHost.DialogSlot pluginDetailsSlot;
    private final PluginSettingsWindow pluginSettingsWindow;
    private final PluginMarketService marketService;
    private final PluginMarketWindow pluginMarketWindow;
    private final ExecutorService pluginDetailsExecutor =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(DETAILS_THREAD_NAME));
    private final Deque<BulkUpdateItem> bulkUpdateQueue = new ArrayDeque<>();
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
    private long pluginRefreshRequest;
    private BulkUpdateSession activeBulkUpdate;
    private volatile boolean bulkCancelRequested;
    private volatile DownloadControl activeBulkDownloadControl;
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
            final PluginMarketService marketService) {
        this(windowHost, i18n, settingsContributions, plugins, controlRenderer, marketService, false);
    }

    PluginManagementWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final PluginSettingsWindow.ControlRenderer controlRenderer,
            final PluginMarketService marketService,
            final boolean sessionSafeMode) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        Objects.requireNonNull(settingsContributions, "settingsContributions");
        Objects.requireNonNull(controlRenderer, "controlRenderer");
        this.settingsStore = settingsContributions instanceof SettingsContributionStore store ? store : null;
        this.sessionSafeMode = sessionSafeMode;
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
        windowHost.onCloseSync(pluginDetailsExecutor::shutdownNow);
        windowHost.onCloseEdt(() -> {
            cancelBulkUpdates();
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
    boolean showPluginSettingsModal(final java.awt.Window owner, final String pluginId) {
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
        pluginTableModel = new PluginTableModel(i18n, () -> busyOperationCount > 0, this::togglePluginEnabled);
        final JLabel pluginCount = new JLabel(" ");
        pluginCountLabel = pluginCount;
        pluginCount.setBorder(BorderFactory.createEmptyBorder(BORDER_MEDIUM, BORDER_MEDIUM, 0, BORDER_MEDIUM));
        pluginTableModel.addTableModelListener(ignored -> {
            updatePluginCount();
            updateActionButtons();
        });
        final JPanel header = new JPanel(new BorderLayout(LAYOUT_GAP, 0));
        header.setBorder(BorderFactory.createEmptyBorder(BORDER_SMALL, 0, 0, BORDER_MEDIUM));
        // Keep the filter field and auto-update toggle in the header so wide footer actions never hide them.
        final JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        header.add(pluginCount, BorderLayout.WEST);
        header.add(headerRight, BorderLayout.EAST);
        final JPanel northPanel = new JPanel(new BorderLayout(0, BORDER_SMALL));
        final JPanel topBanners = new JPanel(new BorderLayout());
        restrictedModeBanner = new RestrictedModeBanner(i18n, () -> executeSetRestrictedMode(false));
        currentRestrictedModeStatus = initialRestrictedModeStatus();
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
        configurePluginTableColumns(pluginTable);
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

        final JTextField filter = new JTextField(FILTER_COLUMNS);
        pluginFilterField = filter;
        filter.setToolTipText(text(PLUGINS_FILTER_TOOLTIP_KEY));
        final JComboBox<String> runtimeFilter = new JComboBox<>(
                new String[] {text("plugins.runtime.all"), text("plugins.runtime.java"), text("plugins.runtime.python")
                });
        pluginRuntimeFilter = runtimeFilter;
        final JComboBox<String> statusFilter = new JComboBox<>(new String[] {
            text(PLUGINS_STATUS_FILTER_ALL_KEY),
            text(PLUGINS_STATUS_FILTER_ENABLED_KEY),
            text(PLUGINS_STATUS_FILTER_DISABLED_KEY),
            text(PLUGINS_STATUS_FILTER_FAILED_KEY),
            text(PLUGINS_STATUS_FILTER_PENDING_KEY)
        });
        statusFilter.setToolTipText(text(PLUGINS_STATUS_FILTER_TOOLTIP_KEY));
        pluginStatusFilter = statusFilter;
        final Runnable applyPluginFilter = () -> {
            final String value = filter.getText().trim().toLowerCase(Locale.ROOT);
            final int runtimeIdx = runtimeFilter.getSelectedIndex();
            final int statusIdx = statusFilter.getSelectedIndex();
            if (value.isEmpty() && runtimeIdx <= 0 && statusIdx <= 0) {
                pluginSorter.setRowFilter(null);
                updatePluginCount();
                updatePluginTableEmptyState();
                updateActionButtons();
                return;
            }
            pluginSorter.setRowFilter(createPluginRowFilter(value, runtimeIdx, statusIdx));
            updatePluginCount();
            updatePluginTableEmptyState();
            updateActionButtons();
        };
        runtimeFilter.addActionListener(ignored -> applyPluginFilter.run());
        statusFilter.addActionListener(ignored -> applyPluginFilter.run());
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                applyPluginFilter.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                applyPluginFilter.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                applyPluginFilter.run();
            }
        });

        final JButton checkUpdates = new JButton(text(PLUGINS_UPDATES_CHECK_KEY));
        checkUpdatesButton = checkUpdates;
        checkUpdates.setName(PLUGINS_UPDATES_CHECK_KEY);
        checkUpdates.addActionListener(ignored -> checkPluginUpdatesFromDialog());
        final JButton updateAll = new JButton(text(PLUGINS_UPDATES_UPDATE_ALL_KEY));
        updateAllButton = updateAll;
        updateAll.setName(PLUGINS_UPDATES_UPDATE_ALL_KEY);
        updateAll.addActionListener(ignored -> updateAllPluginsFromDialog());
        final JButton openMarket = new JButton(text(PLUGINS_MARKET_OPEN_KEY));
        openMarket.setName(PLUGINS_MARKET_OPEN_KEY);
        openMarket.addActionListener(ignored -> showPluginMarket());
        final JButton install = new JButton(text(PLUGINS_INSTALL_KEY));
        installButton = install;
        install.addActionListener(ignored -> {
            final String installText = text(PLUGINS_INSTALL_KEY);
            setOperationBusy(true, installText.endsWith("...") ? installText : installText + "...");
            plugins.requestInstall(result -> CoreDialogs.onEdt(() -> operationCompleted(result)));
        });
        final JButton enable = new JButton(text(PLUGINS_ENABLE_KEY));
        enableButton = enable;
        enable.addActionListener(ignored -> setSelectedEnabled(true));
        final JButton disable = new JButton(text(PLUGINS_DISABLE_KEY));
        disableButton = disable;
        disable.addActionListener(ignored -> setSelectedEnabled(false));
        final JButton restrictedMode = new JButton(text(PLUGINS_RESTRICTED_MODE_ENABLE_KEY));
        restrictedModeButton = restrictedMode;
        restrictedMode.setName(PLUGINS_RESTRICTED_MODE_TOGGLE_NAME);
        restrictedMode.addActionListener(ignored -> toggleRestrictedMode());
        final JButton disableAll = new JButton(text(PLUGINS_DISABLE_ALL_KEY));
        disableAllButton = disableAll;
        disableAll.setName(PLUGINS_DISABLE_ALL_KEY);
        disableAll.addActionListener(ignored -> disableAllPlugins());
        final JButton uninstall = new JButton(text(PLUGINS_UNINSTALL_KEY));
        uninstallButton = uninstall;
        uninstall.addActionListener(ignored -> uninstallSelected());
        final JButton settings = new JButton(text(PLUGINS_SETTINGS_KEY));
        settingsButton = settings;
        settings.setName(PLUGINS_SETTINGS_KEY);
        settings.addActionListener(ignored -> openSelectedPluginSettings());
        final JButton details = new JButton(text(PLUGINS_DETAILS_KEY));
        detailsButton = details;
        details.addActionListener(ignored -> showSelectedPluginDetails());
        final JButton refresh = new JButton(text(COMMON_REFRESH_KEY));
        refreshButton = refresh;
        refresh.addActionListener(ignored -> refreshPlugins());

        final JPanel filtering = new JPanel(new FlowLayout(FlowLayout.LEFT, BUTTON_GAP, 0));
        filtering.add(new JLabel(text(PLUGINS_FILTER_KEY)));
        filtering.add(filter);
        filtering.add(runtimeFilter);
        filtering.add(statusFilter);
        headerRight.add(filtering);
        // Split acquisition and per-selection actions onto separate right-aligned rows to prevent label clipping.
        final JPanel acquire = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        acquire.add(restrictedMode);
        acquire.add(disableAll);
        acquire.add(checkUpdates);
        acquire.add(updateAll);
        acquire.add(openMarket);
        acquire.add(install);
        final JPanel selection = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        selection.add(enable);
        selection.add(disable);
        selection.add(uninstall);
        selection.add(settings);
        selection.add(details);
        selection.add(refresh);
        final JPanel actions = new JPanel(new BorderLayout(0, BUTTON_GAP));
        actions.add(acquire, BorderLayout.NORTH);
        actions.add(selection, BorderLayout.SOUTH);

        final JPanel bottom = new JPanel(new BorderLayout(LAYOUT_GAP, BUTTON_GAP));
        bottom.setBorder(BorderFactory.createEmptyBorder(BORDER_SMALL, BORDER_MEDIUM, BORDER_MEDIUM, BORDER_MEDIUM));
        bottom.add(pluginFeedback, BorderLayout.NORTH);
        bottom.add(actions, BorderLayout.SOUTH);
        final JScrollPane tableScroll = new JScrollPane(pluginTable);
        pluginTableEmptyState = new TableEmptyState(tableScroll);
        installPackageDropSupport(pluginTable, tableScroll, pluginTableEmptyState);
        dialog.add(pluginTableEmptyState, BorderLayout.CENTER);
        dialog.add(bottom, BorderLayout.SOUTH);
        updatePluginCount();
        updateActionButtons();
        return dialog;
    }

    private Border defaultDropBorder;
    private boolean dropHighlightActive;

    private void installPackageDropSupport(
            final JTable table, final JScrollPane tableScroll, final TableEmptyState emptyState) {
        defaultDropBorder = emptyState.getBorder();
        final TransferHandler handler = new PluginPackageTransferHandler();
        final DropTargetAdapter highlightListener = new DropTargetAdapter() {
            @Override
            public void dragEnter(final DropTargetDragEvent event) {
                if (canAcceptDropEvent(event)) {
                    setDropHighlight(true);
                }
            }

            @Override
            public void dragOver(final DropTargetDragEvent event) {
                if (canAcceptDropEvent(event)) {
                    setDropHighlight(true);
                }
            }

            @Override
            public void dragExit(final DropTargetEvent event) {
                setDropHighlight(false);
            }

            @Override
            public void drop(final DropTargetDropEvent event) {
                setDropHighlight(false);
            }
        };
        attachPackageDropTarget(table, handler, highlightListener);
        attachPackageDropTarget(tableScroll, handler, highlightListener);
        attachPackageDropTarget(tableScroll.getViewport(), handler, highlightListener);
        attachPackageDropTarget(emptyState, handler, highlightListener);
        for (Component child : emptyState.getComponents()) {
            if (child instanceof JComponent jChild && child != tableScroll) {
                attachPackageDropTarget(jChild, handler, highlightListener);
            }
        }
    }

    private static void attachPackageDropTarget(
            final JComponent component, final TransferHandler handler, final DropTargetAdapter listener) {
        component.setTransferHandler(handler);
        final DropTarget target = component.getDropTarget();
        if (target != null) {
            try {
                target.addDropTargetListener(listener);
            } catch (TooManyListenersException ignored) {
                // Swing TransferHandler already owns the drop listener on this component.
            }
        }
    }

    private boolean canAcceptDropEvent(final DropTargetDragEvent event) {
        return !windowHost.isClosed()
                && busyOperationCount == 0
                && event != null
                && event.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
    }

    void setDropHighlight(final boolean active) {
        if (pluginTableEmptyState == null || dropHighlightActive == active) {
            return;
        }
        dropHighlightActive = active;
        if (active) {
            final boolean dark = ShellThemeTokens.isDark(pluginTableEmptyState);
            final Color accent = ShellThemeTokens.linkForeground(dark);
            pluginTableEmptyState.setBorder(BorderFactory.createLineBorder(accent, 2));
            if (pluginFeedback != null && busyOperationCount == 0) {
                pluginFeedback.showIdle(text(PLUGINS_DND_HINT_KEY));
            }
        } else {
            pluginTableEmptyState.setBorder(defaultDropBorder);
        }
        pluginTableEmptyState.revalidate();
        pluginTableEmptyState.repaint();
    }

    boolean isDropHighlightActive() {
        return dropHighlightActive;
    }

    private void startDroppedPathInstall(final List<Path> packagePaths) {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        final String installText = text(PLUGINS_INSTALL_KEY);
        setOperationBusy(true, installText.endsWith("...") ? installText : installText + "...");
        plugins.requestInstallPaths(packagePaths, result -> CoreDialogs.onEdt(() -> operationCompleted(result)));
    }

    private static boolean isSupportedPackageFile(final File file) {
        if (file == null) {
            return false;
        }
        final Path path = file.toPath();
        if (Files.isDirectory(path)) {
            return false;
        }
        final String lower = file.getName().toLowerCase(Locale.ROOT);
        return lower.endsWith(".jar") || lower.endsWith(".zip");
    }

    private final class PluginPackageTransferHandler extends TransferHandler {

        @Override
        public boolean canImport(final TransferSupport support) {
            if (windowHost.isClosed() || busyOperationCount > 0 || support == null) {
                return false;
            }
            if (!support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                return false;
            }
            return true;
        }

        @Override
        public boolean importData(final TransferSupport support) {
            setDropHighlight(false);
            if (!canImport(support)) {
                return false;
            }
            final Object raw;
            try {
                raw = support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
            } catch (UnsupportedFlavorException | IOException | RuntimeException failure) {
                if (pluginFeedback != null) {
                    pluginFeedback.showError(text(PLUGINS_UNSUPPORTED_FORMAT_KEY), null);
                }
                return false;
            }
            if (!(raw instanceof List<?> items) || items.isEmpty()) {
                if (pluginFeedback != null) {
                    pluginFeedback.showError(text(PLUGINS_UNSUPPORTED_FORMAT_KEY), null);
                }
                return false;
            }
            final List<Path> paths = new ArrayList<>(items.size());
            for (final Object item : items) {
                if (!(item instanceof File file) || !isSupportedPackageFile(file)) {
                    if (pluginFeedback != null) {
                        pluginFeedback.showError(text(PLUGINS_UNSUPPORTED_FORMAT_KEY), null);
                    }
                    return false;
                }
                paths.add(file.toPath());
            }
            startDroppedPathInstall(paths);
            return true;
        }
    }

    JDialog createPluginDetailsDialog(final CorePluginManagement.PluginDetails details) {
        ShellWindowHost.ensureSwingUis();
        final CorePluginManagement.PluginInfo plugin = details.plugin();
        final JDialog dialog = CoreDialogs.create(
                i18n.format(WINDOW_PLUGIN_DETAILS_TITLE_KEY, plugin.name()),
                DETAILS_DIALOG_WIDTH,
                DETAILS_DIALOG_HEIGHT);
        dialog.setLayout(new BorderLayout(LAYOUT_GAP, LAYOUT_GAP));

        final JPanel metadata = ShellWindowHost.createFormPanel();
        int row = 0;
        row = detail(metadata, row, "plugins.details.name", plugin.name());
        row = detail(metadata, row, "plugins.details.version", plugin.version());
        row = detail(metadata, row, "plugins.details.description", plugin.description());
        row = detail(metadata, row, "plugins.details.state", localizeState(i18n, plugin.effectiveState()));
        row = detail(metadata, row, "plugins.details.desired", localizeState(i18n, plugin.desiredState()));
        row = detail(
                metadata,
                row,
                "plugins.details.pending",
                plugin.pendingOperation()
                        .map(pending -> localizePendingOperation(i18n, pending))
                        .orElse(text(COMMON_NONE_KEY)));
        row = detail(metadata, row, "plugins.details.category", text(PLUGINS_CATEGORY_PREFIX + plugin.category()));
        row = detail(
                metadata,
                row,
                "plugins.details.hot-reload",
                details.hotReload() ? text(MARKET_HOT_RELOAD_SUPPORTED_KEY) : text(MARKET_HOT_RELOAD_RESTART_KEY));
        row = detail(metadata, row, "plugins.details.authors", valueOrNone(formatAuthors(details.authors())));
        row = detail(metadata, row, "plugins.details.license", valueOrNone(details.license()));
        row = detail(metadata, row, "plugins.details.website", details.website().orElse(text(COMMON_NONE_KEY)));
        row = detail(metadata, row, "plugins.details.tags", valueOrNone(String.join(", ", plugin.tags())));
        row = detail(
                metadata, row, "plugins.details.dependencies", valueOrNone(formatDependencies(details.dependencies())));
        row = detail(
                metadata, row, "plugins.details.permissions", valueOrNone(formatPermissions(details.permissions())));
        row = detail(metadata, row, "plugins.details.locales", valueOrNone(String.join(", ", details.locales())));
        row = detail(metadata, row, "plugins.details.ui", details.ui());

        final JPanel technicalContent = ShellWindowHost.createFormPanel();
        int techRow = 0;
        techRow = detail(technicalContent, techRow, "plugins.details.id", plugin.id());
        techRow = detail(technicalContent, techRow, "plugins.details.api", valueOrNone(details.turboismApi()));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.capabilities",
                valueOrNone(String.join(", ", details.capabilities())));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.requires-cubism",
                details.requiresCubism() ? text(COMMON_YES_KEY) : text(COMMON_NO_KEY));
        if (details.requiresCubism()) {
            final Optional<CorePluginManagement.CubismCompatibility> compatibility = details.cubismCompatibility();
            techRow = detail(
                    technicalContent,
                    techRow,
                    "plugins.details.cubism-supported",
                    compatibility
                            .map(value -> formatVersions(value.supportedVersions()))
                            .orElse(text(PLUGINS_DETAILS_UNDECLARED_KEY)));
            techRow = detail(
                    technicalContent,
                    techRow,
                    "plugins.details.cubism-full",
                    compatibility
                            .flatMap(CorePluginManagement.CubismCompatibility::fullFeatureVersions)
                            .map(this::formatVersions)
                            .orElse(text(PLUGINS_DETAILS_UNDECLARED_KEY)));
            techRow = detail(
                    technicalContent,
                    techRow,
                    "plugins.details.cubism-partial",
                    compatibility
                            .flatMap(value -> value.fullFeatureVersions()
                                    .map(full -> value.supportedVersions().stream()
                                            .filter(version -> !full.contains(version))
                                            .toList()))
                            .map(this::formatVersions)
                            .orElse(text(PLUGINS_DETAILS_UNDECLARED_KEY)));
        }
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.entrypoints",
                valueOrNone(String.join("\n", details.entrypoints())));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.resources",
                valueOrNone(String.join("\n", details.resources())));
        techRow = detail(technicalContent, techRow, "plugins.details.i18n-base", valueOrNone(details.i18nBaseName()));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.event-exports",
                valueOrNone(formatEventExports(details.eventExports())));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.event-imports",
                valueOrNone(formatEventImports(i18n, details.eventImports())));
        final Optional<CorePluginManagement.StartupMetrics> startupMetrics = plugin.startupMetrics();
        techRow = detail(
                technicalContent,
                techRow,
                PLUGINS_DETAILS_STARTUP_TIME_KEY,
                startupMetrics
                        .map(metrics -> formatStartupMillis(i18n, metrics.loadMillis()))
                        .orElse(text(COMMON_NONE_KEY)));
        techRow = detail(
                technicalContent,
                techRow,
                PLUGINS_DETAILS_EDT_WAIT_KEY,
                startupMetrics.map(this::formatEdtWait).orElse(text(COMMON_NONE_KEY)));
        final String phaseTimeline = startupMetrics
                .map(CorePluginManagement.StartupMetrics::phaseTimeline)
                .filter(timeline -> !timeline.isBlank())
                .orElse(text(COMMON_NONE_KEY));
        wrappedDetail(technicalContent, techRow, PLUGINS_DETAILS_STARTUP_PHASES_KEY, phaseTimeline);

        final JPanel technicalSection = CollapsibleSection.create(
                text(PLUGINS_DETAILS_TECHNICAL_SECTION_KEY), technicalContent, false, i18n.locale());
        technicalSection.setName(PLUGINS_DETAILS_TECHNICAL_SECTION_KEY);
        ShellWindowHost.addFormSection(metadata, row, technicalSection);
        ShellWindowHost.finishForm(metadata);

        final JEditorPane readme = new JEditorPane(
                HTML_CONTENT_TYPE,
                details.readme()
                        .map(PluginReadmeRenderer::render)
                        .orElseGet(() -> PluginReadmeRenderer.render(text(PLUGINS_DETAILS_README_UNAVAILABLE_KEY))));
        readme.setEditable(false);
        readme.setCaretPosition(0);
        readme.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED && event.getURL() != null) {
                openExternal(event.getURL().toString());
            }
        });

        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(text(PLUGINS_DETAILS_METADATA_KEY), new JScrollPane(metadata));
        tabs.addTab(text(PLUGINS_DETAILS_README_KEY), new JScrollPane(readme));

        final JButton settings = new JButton(text(PLUGINS_SETTINGS_KEY));
        settings.setName(PLUGINS_SETTINGS_KEY);
        settings.setEnabled(hasPluginSettings(plugin.id()));
        settings.addActionListener(ignored -> showPluginSettingsModal(dialog, plugin.id()));
        final JButton website = new JButton(text(PLUGINS_DETAILS_OPEN_WEBSITE_KEY));
        website.setEnabled(details.website().isPresent());
        website.addActionListener(ignored -> details.website().ifPresent(this::openExternal));
        final JButton close = new JButton(text(COMMON_CLOSE_KEY));
        close.addActionListener(ignored -> dialog.setVisible(false));
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        buttons.add(settings);
        buttons.add(website);
        buttons.add(close);

        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        return dialog;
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

    private int detail(final JPanel panel, final int row, final String labelKey, final String value) {
        final JLabel content = new JLabel("<html>" + ShellHtml.escape(value).replace("\n", "<br>") + "</html>");
        ShellWindowHost.addFormRow(panel, row, new JLabel(text(labelKey)), content);
        return row + 1;
    }

    private int wrappedDetail(final JPanel panel, final int row, final String labelKey, final String value) {
        final String escaped = ShellHtml.escape(value).replace("\n", "<br>");
        final JLabel content = new JLabel("<html><div style='width: 360px'>" + escaped + "</div></html>");
        ShellWindowHost.addFormRow(panel, row, new JLabel(text(labelKey)), content);
        return row + 1;
    }

    private String formatVersions(final List<String> versions) {
        if (versions.isEmpty()) {
            return text(COMMON_NONE_KEY);
        }
        final List<String> lines = new ArrayList<>();
        for (int start = 0; start < versions.size(); start += VERSION_GROUP_SIZE) {
            lines.add(
                    String.join(", ", versions.subList(start, Math.min(start + VERSION_GROUP_SIZE, versions.size()))));
        }
        return String.join("\n", lines);
    }

    private String valueOrNone(final String value) {
        return value == null || value.isBlank() ? text(COMMON_NONE_KEY) : value;
    }

    private static String formatAuthors(final List<CorePluginManagement.Author> authors) {
        return authors.stream()
                .map(author -> author.email()
                        .map(email -> author.name() + " <" + email + ">")
                        .orElse(author.name()))
                .collect(Collectors.joining(", "));
    }

    private static String formatDependencies(final List<CorePluginManagement.Dependency> dependencies) {
        return dependencies.stream()
                .map(dependency -> {
                    final StringBuilder value = new StringBuilder(dependency.id());
                    if (!dependency.version().isBlank()) {
                        value.append(' ').append(dependency.version());
                    }
                    if (!dependency.type().isBlank()) {
                        value.append(" [").append(dependency.type()).append(']');
                    }
                    dependency
                            .reason()
                            .filter(reason -> !reason.isBlank())
                            .ifPresent(reason -> value.append(" — ").append(reason));
                    return value.toString();
                })
                .collect(Collectors.joining("\n"));
    }

    private static String formatPermissions(final List<CorePluginManagement.Permission> permissions) {
        return permissions.stream()
                .map(permission -> {
                    final StringBuilder value = new StringBuilder(permission.id());
                    if (!permission.scope().isBlank()) {
                        value.append(" [").append(permission.scope()).append(']');
                    }
                    permission
                            .reason()
                            .filter(reason -> !reason.isBlank())
                            .ifPresent(reason -> value.append(" — ").append(reason));
                    return value.toString();
                })
                .collect(Collectors.joining("\n"));
    }

    private static String formatEventExports(final List<CorePluginManagement.EventExport> exports) {
        return exports.stream()
                .map(exported -> exported.id() + " " + exported.contractVersion() + " [" + exported.eventType() + "]")
                .collect(Collectors.joining("\n"));
    }

    static String formatEventImports(
            final PluginLocalization i18n, final List<CorePluginManagement.EventImport> imports) {
        return imports.stream()
                .map(imported -> imported.providerId() + ":" + imported.eventId()
                        + " " + imported.contractVersion() + " [" + imported.eventType() + "] "
                        + i18n.text(
                                imported.required()
                                        ? PLUGINS_DETAILS_EVENT_REQUIRED_KEY
                                        : PLUGINS_DETAILS_EVENT_OPTIONAL_KEY))
                .collect(Collectors.joining("\n"));
    }

    private void openSelectedPluginSettings() {
        final CorePluginManagement.PluginInfo plugin = selectedPlugin();
        if (plugin == null || windowHost.isClosed() || busyOperationCount > 0 || !hasPluginSettings(plugin.id())) {
            return;
        }
        showPluginSettingsModal(pluginsSlot.current(), plugin.id());
    }

    private static void configurePluginTableColumns(final JTable table) {
        final TableColumnModel columns = table.getColumnModel();
        if (columns.getColumnCount() != PluginTableModel.COLUMN_COUNT) {
            return;
        }
        setColumnWidth(columns, PluginTableModel.COLUMN_ENABLED, 60, 50);
        columns.getColumn(PluginTableModel.COLUMN_ENABLED).setMaxWidth(75);
        columns.getColumn(PluginTableModel.COLUMN_ENABLED).setCellRenderer(enabledCheckboxRenderer());
        setColumnWidth(columns, PluginTableModel.COLUMN_NAME, 200, 140);
        setColumnWidth(columns, PluginTableModel.COLUMN_VERSION, 80, 65);
        setColumnWidth(columns, PluginTableModel.COLUMN_STATUS, 185, 120);
        setColumnWidth(columns, PluginTableModel.COLUMN_CATEGORY, 105, 80);
        setColumnWidth(columns, PluginTableModel.COLUMN_RUNTIME, 75, 65);
        setColumnWidth(columns, PluginTableModel.COLUMN_AUTHOR, 150, 95);
        setColumnWidth(columns, PluginTableModel.COLUMN_STARTUP_TIME, 90, 75);
        final DefaultTableCellRenderer rightAligned = new DefaultTableCellRenderer();
        rightAligned.setHorizontalAlignment(SwingConstants.RIGHT);
        columns.getColumn(PluginTableModel.COLUMN_STARTUP_TIME).setCellRenderer(rightAligned);
    }

    private static javax.swing.table.TableCellRenderer enabledCheckboxRenderer() {
        return new javax.swing.table.TableCellRenderer() {
            private final JCheckBox checkBox = new JCheckBox();

            @Override
            public Component getTableCellRendererComponent(
                    final JTable table,
                    final Object value,
                    final boolean isSelected,
                    final boolean hasFocus,
                    final int row,
                    final int column) {
                checkBox.setHorizontalAlignment(SwingConstants.CENTER);
                checkBox.setSelected(Boolean.TRUE.equals(value));
                checkBox.setOpaque(true);
                checkBox.setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
                checkBox.setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
                final int modelRow = table.convertRowIndexToModel(row);
                final boolean editable = table.getModel().isCellEditable(modelRow, PluginTableModel.COLUMN_ENABLED);
                checkBox.setEnabled(editable);
                return checkBox;
            }
        };
    }

    static void configurePluginTableSorter(final TableRowSorter<PluginTableModel> sorter) {
        sorter.setComparator(PluginTableModel.COLUMN_STARTUP_TIME, startupTimeComparator(sorter));
    }

    private static Comparator<Object> startupTimeComparator(final TableRowSorter<PluginTableModel> sorter) {
        return (left, right) -> {
            final OptionalLong leftMillis = parseStartupTimeMillis(left);
            final OptionalLong rightMillis = parseStartupTimeMillis(right);
            if (leftMillis.isEmpty() && rightMillis.isEmpty()) {
                return 0;
            }
            // Keep rows without startup metrics pinned at the bottom in both ascending and descending sorts.
            final boolean descending =
                    sortOrderForColumn(sorter, PluginTableModel.COLUMN_STARTUP_TIME) == SortOrder.DESCENDING;
            if (leftMillis.isEmpty()) {
                return descending ? -1 : 1;
            }
            if (rightMillis.isEmpty()) {
                return descending ? 1 : -1;
            }
            return Long.compare(leftMillis.getAsLong(), rightMillis.getAsLong());
        };
    }

    private static SortOrder sortOrderForColumn(final TableRowSorter<?> sorter, final int column) {
        for (final RowSorter.SortKey key : sorter.getSortKeys()) {
            if (key.getColumn() == column) {
                return key.getSortOrder();
            }
        }
        return SortOrder.UNSORTED;
    }

    static OptionalLong parseStartupTimeMillis(final Object value) {
        if (value == null) {
            return OptionalLong.empty();
        }
        final String text = value.toString().trim();
        if (text.isEmpty() || STARTUP_TIME_PLACEHOLDER.equals(text)) {
            return OptionalLong.empty();
        }
        int end = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong.of(Long.parseLong(text.substring(0, end)));
        } catch (NumberFormatException ignored) {
            return OptionalLong.empty();
        }
    }

    static String formatStartupMillis(final PluginLocalization i18n, final long loadMillis) {
        final long nonNegative = Math.max(0L, loadMillis);
        final String millisText = Long.toString(nonNegative);
        return i18n.contains(PLUGINS_STARTUP_TIME_MS_KEY)
                ? i18n.format(PLUGINS_STARTUP_TIME_MS_KEY, millisText)
                : millisText + " ms";
    }

    private String formatEdtWait(final CorePluginManagement.StartupMetrics metrics) {
        if (metrics.edtCalls() <= 0L) {
            return i18n.contains(PLUGINS_DETAILS_EDT_WAIT_NONE_KEY) ? text(PLUGINS_DETAILS_EDT_WAIT_NONE_KEY) : "0 ms";
        }
        final String waitText = Long.toString(metrics.edtWaitMillis());
        final String callsText = Long.toString(metrics.edtCalls());
        return i18n.contains(PLUGINS_DETAILS_EDT_WAIT_VALUE_KEY)
                ? i18n.format(PLUGINS_DETAILS_EDT_WAIT_VALUE_KEY, waitText, callsText)
                : waitText + " ms (" + callsText + ")";
    }

    private static void setColumnWidth(
            final TableColumnModel columns, final int index, final int preferred, final int min) {
        columns.getColumn(index).setPreferredWidth(preferred);
        columns.getColumn(index).setMinWidth(min);
    }

    static RowFilter<PluginTableModel, Integer> createPluginRowFilter(final String query, final int runtimeIdx) {
        return createPluginRowFilter(query, runtimeIdx, STATUS_FILTER_ALL);
    }

    static RowFilter<PluginTableModel, Integer> createPluginRowFilter(
            final String query, final int runtimeIdx, final int statusIdx) {
        final String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return new RowFilter<>() {
            @Override
            public boolean include(final Entry<? extends PluginTableModel, ? extends Integer> entry) {
                final CorePluginManagement.PluginInfo plugin = entry.getModel().plugin(entry.getIdentifier());
                if (runtimeIdx == RUNTIME_FILTER_JAVA && plugin.isPython()) {
                    return false;
                }
                if (runtimeIdx == RUNTIME_FILTER_PYTHON && !plugin.isPython()) {
                    return false;
                }
                if (!matchesStatusFilter(plugin, statusIdx)) {
                    return false;
                }
                if (normalized.isEmpty()) {
                    return true;
                }
                for (int col = 0; col < entry.getValueCount(); col++) {
                    if (col == PluginTableModel.COLUMN_ENABLED) {
                        continue;
                    }
                    final String cell = entry.getStringValue(col);
                    if (cell != null && cell.toLowerCase(Locale.ROOT).contains(normalized)) {
                        return true;
                    }
                }
                if (plugin.id() != null && plugin.id().toLowerCase(Locale.ROOT).contains(normalized)) {
                    return true;
                }
                for (String tag : plugin.tags()) {
                    if (tag != null && tag.toLowerCase(Locale.ROOT).contains(normalized)) {
                        return true;
                    }
                }
                return false;
            }
        };
    }

    static boolean isFailedState(final String state) {
        return state != null && FAILED_STATES.contains(state);
    }

    static boolean matchesStatusFilter(final CorePluginManagement.PluginInfo plugin, final int statusIdx) {
        if (plugin == null) {
            return false;
        }
        return switch (statusIdx) {
            case STATUS_FILTER_ALL -> true;
            case STATUS_FILTER_ENABLED ->
                "ENABLED".equals(plugin.desiredState()) && !isFailedState(plugin.effectiveState());
            case STATUS_FILTER_DISABLED -> "DISABLED".equals(plugin.desiredState());
            case STATUS_FILTER_FAILED -> isFailedState(plugin.effectiveState());
            case STATUS_FILTER_PENDING -> {
                final boolean hasPendingOp = plugin.pendingOperation().isPresent()
                        && !plugin.pendingOperation().get().isBlank();
                final boolean hasPendingStateChange = !isFailedState(plugin.effectiveState())
                        && plugin.desiredState() != null
                        && !plugin.desiredState().isBlank()
                        && !plugin.desiredState().equals(plugin.effectiveState());
                yield hasPendingOp || hasPendingStateChange;
            }
            default -> true;
        };
    }

    private void openExternal(final String value) {
        if (!ShellWindowHost.openHttpLink(value)) {
            CoreDialogs.message(
                    pluginDetailsSlot.current(), text(COMMON_TURBOISM_KEY), text(PLUGINS_DETAILS_OPEN_FAILED_KEY));
        }
    }

    private PluginAutoUpdateControl pluginAutoUpdate() {
        return plugins instanceof PluginAutoUpdateControl control ? control : PluginAutoUpdateControl.unavailable();
    }

    private void checkPluginUpdatesFromDialog() {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        final PluginAutoUpdateControl control = pluginAutoUpdate();
        if (!control.autoUpdateAvailable()) {
            if (pluginFeedback != null) {
                pluginFeedback.showError(text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::checkPluginUpdatesFromDialog);
            }
            return;
        }
        setOperationBusy(true, text(PLUGINS_UPDATES_CHECKING_KEY));
        try {
            control.checkForPluginUpdates()
                    .whenComplete((snapshot, failure) -> CoreDialogs.onEdt(() -> {
                        if (windowHost.isClosed()) {
                            return;
                        }
                        setOperationBusy(false, null);
                        if (pluginFeedback != null) {
                            if (failure != null) {
                                pluginFeedback.showFailure(
                                        PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::checkPluginUpdatesFromDialog);
                            } else if (snapshot == null) {
                                pluginFeedback.showError(
                                        text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::checkPluginUpdatesFromDialog);
                            } else {
                                switch (snapshot.status()) {
                                    case UPDATES_STAGED -> pluginFeedback.showSuccess(text(PLUGINS_UPDATES_READY_KEY));
                                    case UP_TO_DATE -> pluginFeedback.showSuccess(text(PLUGINS_UPDATES_UP_TO_DATE_KEY));
                                    default ->
                                        pluginFeedback.showError(
                                                text(PLUGINS_UPDATES_UNAVAILABLE_KEY),
                                                this::checkPluginUpdatesFromDialog);
                                }
                            }
                        }
                        refreshPlugins(true);
                    }));
        } catch (RuntimeException failure) {
            setOperationBusy(false, null);
            if (pluginFeedback != null) {
                pluginFeedback.showFailure(
                        PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::checkPluginUpdatesFromDialog);
            }
        }
    }

    private void updateAllPluginsFromDialog() {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        if (marketService == null) {
            if (pluginFeedback != null) {
                pluginFeedback.showError(text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::updateAllPluginsFromDialog);
            }
            return;
        }
        setOperationBusy(true, text(MARKET_STATUS_LOADING_KEY));
        try {
            marketService
                    .loadSnapshot(false)
                    .whenComplete((snapshot, failure) -> CoreDialogs.onEdt(() -> {
                        if (windowHost.isClosed()) {
                            return;
                        }
                        if (failure != null || snapshot == null) {
                            setOperationBusy(false, null);
                            if (pluginFeedback != null) {
                                if (failure != null) {
                                    pluginFeedback.showFailure(
                                            PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::updateAllPluginsFromDialog);
                                } else {
                                    pluginFeedback.showError(
                                            text(PLUGINS_UPDATES_UNAVAILABLE_KEY), this::updateAllPluginsFromDialog);
                                }
                            }
                            return;
                        }
                        final List<BulkUpdatePreviewDialog.UpdateItem> previewItems = new ArrayList<>();
                        final Locale displayLocale = Locale.getDefault(Locale.Category.DISPLAY);
                        final String baseUrl =
                                PLUGIN_MARKET_PAGE.endsWith("/") ? PLUGIN_MARKET_PAGE : PLUGIN_MARKET_PAGE + "/";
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
                                previewItems.add(new BulkUpdatePreviewDialog.UpdateItem(
                                        plugin,
                                        displayName,
                                        status.installedVersion().orElse(""),
                                        release,
                                        baseUrl + plugin.slug()));
                            }
                        }
                        if (previewItems.isEmpty()) {
                            setOperationBusy(false, null);
                            if (pluginFeedback != null) {
                                pluginFeedback.showSuccess(text(PLUGINS_UPDATES_UP_TO_DATE_KEY));
                            }
                            return;
                        }
                        final Optional<List<BulkUpdatePreviewDialog.UpdateItem>> confirmed =
                                bulkUpdatePreviewConfirmer.apply(previewItems);
                        if (confirmed.isEmpty() || confirmed.get().isEmpty()) {
                            setOperationBusy(false, text(MARKET_STATUS_CANCELLED_KEY));
                            return;
                        }
                        final List<BulkUpdateItem> updates = new ArrayList<>();
                        final List<PluginMarketReasonView.BulkPermissionItem> permissionItems = new ArrayList<>();
                        for (BulkUpdatePreviewDialog.UpdateItem item : confirmed.get()) {
                            updates.add(new BulkUpdateItem(item.plugin(), item.displayName(), item.targetRelease()));
                            if (!item.plugin().isOfficial()
                                    && !item.targetRelease().permissions().isEmpty()) {
                                permissionItems.add(new PluginMarketReasonView.BulkPermissionItem(
                                        item.displayName(),
                                        item.targetRelease().version(),
                                        item.targetRelease(),
                                        item.readmeUrl()));
                            }
                        }
                        if (customBulkPermissionConfirmer
                                && !permissionItems.isEmpty()
                                && !bulkPermissionConfirmer.test(permissionItems)) {
                            setOperationBusy(false, text(MARKET_STATUS_CANCELLED_KEY));
                            return;
                        }
                        bulkCancelRequested = false;
                        bulkUpdateQueue.clear();
                        bulkUpdateQueue.addAll(updates);
                        activeBulkUpdate = new BulkUpdateSession(updates.size());
                        drainNextBulkUpdate();
                    }));
        } catch (RuntimeException failure) {
            setOperationBusy(false, null);
            if (pluginFeedback != null) {
                pluginFeedback.showFailure(PLUGINS_UPDATES_UNAVAILABLE_KEY, failure, this::updateAllPluginsFromDialog);
            }
        }
    }

    private void drainNextBulkUpdate() {
        if (windowHost.isClosed()) {
            bulkUpdateQueue.clear();
            activeBulkUpdate = null;
            return;
        }
        final BulkUpdateSession session = activeBulkUpdate;
        if (session == null) {
            setOperationBusy(false, null);
            return;
        }
        if (bulkCancelRequested || bulkUpdateQueue.isEmpty()) {
            if (bulkCancelRequested && !bulkUpdateQueue.isEmpty()) {
                session.cancelled += bulkUpdateQueue.size();
                bulkUpdateQueue.clear();
            }
            activeBulkUpdate = null;
            activeBulkDownloadControl = null;
            setOperationBusy(false, null);
            if (pluginFeedback != null) {
                if (session.failed > 0 || session.cancelled > 0) {
                    final String summary = i18n.format(
                            MARKET_BULK_SUMMARY_ISSUES_KEY,
                            session.applied,
                            session.total,
                            session.failed,
                            session.cancelled);
                    if (session.failed > 0) {
                        pluginFeedback.showError(summary, null);
                    } else {
                        pluginFeedback.showIdle(summary);
                    }
                } else {
                    final String summary = i18n.format(MARKET_BULK_SUMMARY_KEY, session.applied, session.total);
                    pluginFeedback.showSuccess(summary);
                }
            }
            refreshPlugins(true);
            return;
        }
        final BulkUpdateItem item = bulkUpdateQueue.pollFirst();
        final int currentIndex = session.completed() + 1;
        final String progressPrefix =
                i18n.format(MARKET_BULK_PROGRESS_KEY, currentIndex, session.total, item.displayName());
        final DownloadControl downloadControl = new DownloadControl();
        activeBulkDownloadControl = downloadControl;
        if (pluginFeedback != null) {
            pluginFeedback.showBusy(progressPrefix, this::cancelBulkUpdates);
        }
        marketService
                .installOrUpdate(
                        item.plugin(),
                        item.release(),
                        downloadControl,
                        progress -> CoreDialogs.onEdt(() -> {
                            if (windowHost.isClosed() || pluginFeedback == null || activeBulkUpdate != session) {
                                return;
                            }
                            final long total = progress.totalBytes();
                            if (total > 0) {
                                final int itemPct =
                                        Math.toIntExact(Math.min(100L, (progress.receivedBytes() * 100L) / total));
                                final int overallPct = Math.min(
                                        100, ((session.completed() * 100) + itemPct) / Math.max(1, session.total));
                                pluginFeedback.showProgress(progressPrefix, overallPct, this::cancelBulkUpdates);
                            } else {
                                pluginFeedback.showBusy(progressPrefix, this::cancelBulkUpdates);
                            }
                        }))
                .whenComplete((result, failure) -> CoreDialogs.onEdt(() -> {
                    activeBulkDownloadControl = null;
                    if (windowHost.isClosed()) {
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

    private void cancelBulkUpdates() {
        bulkCancelRequested = true;
        final DownloadControl control = activeBulkDownloadControl;
        if (control != null) {
            control.cancel();
        }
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

    private void togglePluginEnabled(final CorePluginManagement.PluginInfo plugin, final boolean enabled) {
        if (plugin == null || plugin.core() || windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        final String actionLabel = text(enabled ? PLUGINS_ENABLE_KEY : PLUGINS_DISABLE_KEY);
        setOperationBusy(true, actionLabel + " " + plugin.name() + "...");
        try {
            pluginDetailsExecutor.execute(() -> {
                CorePluginManagement.OperationResult result;
                try {
                    result = plugins.setEnabled(plugin.id(), enabled);
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", text(PLUGINS_OPERATION_FAILED_KEY));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> operationCompleted(finalResult));
            });
        } catch (RejectedExecutionException rejected) {
            setOperationBusy(false, text(PLUGINS_OPERATION_FAILED_KEY));
        }
    }

    private void setSelectedEnabled(final boolean enabled) {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        final List<CorePluginManagement.PluginInfo> targets = selectedPlugins().stream()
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
        setOperationBusy(
                true,
                i18n.format(enabled ? PLUGINS_ENABLE_BATCH_BUSY_KEY : PLUGINS_DISABLE_BATCH_BUSY_KEY, targets.size()));
        try {
            pluginDetailsExecutor.execute(() -> {
                CorePluginManagement.OperationResult result;
                try {
                    result = plugins.setEnabledBatch(targetIds, enabled);
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", text(PLUGINS_OPERATION_FAILED_KEY));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> operationCompleted(finalResult));
            });
        } catch (RejectedExecutionException rejected) {
            setOperationBusy(false, text(PLUGINS_OPERATION_FAILED_KEY));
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
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        setOperationBusy(
                true, text(enabled ? PLUGINS_RESTRICTED_MODE_BUSY_ENABLE_KEY : PLUGINS_RESTRICTED_MODE_BUSY_EXIT_KEY));
        try {
            pluginDetailsExecutor.execute(() -> {
                CorePluginManagement.OperationResult result;
                try {
                    result = plugins.setRestrictedMode(enabled);
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", text(PLUGINS_OPERATION_FAILED_KEY));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> {
                    if (finalResult.accepted()) {
                        sessionSafeModeReleasedInWindow = !enabled;
                    }
                    operationCompleted(finalResult);
                });
            });
        } catch (RejectedExecutionException rejected) {
            setOperationBusy(false, text(PLUGINS_OPERATION_FAILED_KEY));
        }
    }

    private CorePluginManagement.RestrictedModeStatus initialRestrictedModeStatus() {
        if (sessionSafeMode && !sessionSafeModeReleasedInWindow) {
            return new CorePluginManagement.RestrictedModeStatus(false, true, true, 0, 0);
        }
        return CorePluginManagement.RestrictedModeStatus.inactive();
    }

    private CorePluginManagement.RestrictedModeStatus safeRestrictedModeStatus() {
        CorePluginManagement.RestrictedModeStatus observed;
        try {
            observed = plugins.restrictedModeStatus();
        } catch (RuntimeException unavailable) {
            observed = null;
        }
        if (observed == null) {
            observed = CorePluginManagement.RestrictedModeStatus.inactive();
        }
        if (sessionSafeMode
                && !sessionSafeModeReleasedInWindow
                && !observed.active()
                && !observed.persistedSafeMode()
                && !observed.sessionSafeMode()) {
            return new CorePluginManagement.RestrictedModeStatus(
                    false, true, true, observed.pausedCount(), observed.restartRequiredCount());
        }
        return observed;
    }

    private void disableAllPlugins() {
        if (windowHost.isClosed() || busyOperationCount > 0 || !hasEnabledThirdPartyPlugin()) {
            return;
        }
        if (CoreDialogs.confirm(
                pluginsSlot.current(), text(PLUGINS_DISABLE_ALL_KEY), text(PLUGINS_DISABLE_ALL_CONFIRM_KEY))) {
            executeDisableAll();
        }
    }

    void executeDisableAll() {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        setOperationBusy(true, text(PLUGINS_DISABLE_ALL_KEY) + "...");
        try {
            pluginDetailsExecutor.execute(() -> {
                CorePluginManagement.OperationResult result;
                try {
                    result = plugins.disableAll();
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", text(PLUGINS_OPERATION_FAILED_KEY));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> operationCompleted(finalResult));
            });
        } catch (RejectedExecutionException rejected) {
            setOperationBusy(false, text(PLUGINS_OPERATION_FAILED_KEY));
        }
    }

    private boolean hasEnabledThirdPartyPlugin() {
        return pluginTableModel != null && pluginTableModel.hasEnabledThirdPartyPlugin();
    }

    private void uninstallSelected() {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        final List<CorePluginManagement.PluginInfo> targets =
                selectedPlugins().stream().filter(plugin -> !plugin.core()).toList();
        if (targets.isEmpty()) {
            return;
        }
        if (targets.size() == 1) {
            final CorePluginManagement.PluginInfo plugin = targets.get(0);
            if (CoreDialogs.confirm(
                    pluginsSlot.current(),
                    text(PLUGINS_UNINSTALL_KEY),
                    i18n.format(PLUGINS_UNINSTALL_CONFIRM_KEY, plugin.name()))) {
                setOperationBusy(true, text(PLUGINS_UNINSTALL_KEY) + " " + plugin.name() + "...");
                try {
                    pluginDetailsExecutor.execute(() -> {
                        CorePluginManagement.OperationResult result;
                        try {
                            result = plugins.uninstall(plugin.id());
                        } catch (RuntimeException failure) {
                            result = CorePluginManagement.OperationResult.rejected(
                                    "PLUGIN_OPERATION_FAILED", text(PLUGINS_OPERATION_FAILED_KEY));
                        }
                        final CorePluginManagement.OperationResult finalResult = result;
                        CoreDialogs.onEdt(() -> operationCompleted(finalResult));
                    });
                } catch (RejectedExecutionException rejected) {
                    setOperationBusy(false, text(PLUGINS_OPERATION_FAILED_KEY));
                }
            }
            return;
        }
        if (!batchUninstallConfirmer.test(targets)) {
            return;
        }
        final List<String> targetIds =
                targets.stream().map(CorePluginManagement.PluginInfo::id).toList();
        setOperationBusy(true, i18n.format(PLUGINS_UNINSTALL_BATCH_BUSY_KEY, targets.size()));
        try {
            pluginDetailsExecutor.execute(() -> {
                CorePluginManagement.OperationResult result;
                try {
                    result = plugins.uninstallBatch(targetIds);
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", text(PLUGINS_OPERATION_FAILED_KEY));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> operationCompleted(finalResult));
            });
        } catch (RejectedExecutionException rejected) {
            setOperationBusy(false, text(PLUGINS_OPERATION_FAILED_KEY));
        }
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
        discardPendingChanges(observed);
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

    private void discardPendingChanges(final CorePluginManagement.PendingChanges observed) {
        if (windowHost.isClosed() || busyOperationCount > 0) {
            return;
        }
        setOperationBusy(true, text(PLUGINS_PENDING_DISCARD_BUSY_KEY));
        try {
            pluginDetailsExecutor.execute(() -> {
                CorePluginManagement.OperationResult result;
                try {
                    result = plugins.discardPendingChanges(observed.snapshot());
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED", text(PLUGINS_OPERATION_FAILED_KEY));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> pendingDiscardCompleted(finalResult));
            });
        } catch (RejectedExecutionException rejected) {
            setOperationBusy(false, text(PLUGINS_OPERATION_FAILED_KEY));
        }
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
        if (windowHost.isClosed()) {
            return;
        }
        // Discover plugins and pending journal state off the EDT so disk/manifest reads never block the UI thread.
        final long request = ++pluginRefreshRequest;
        setOperationBusy(true, preserveFeedback ? null : text(PLUGINS_REFRESHING_KEY));
        try {
            pluginDetailsExecutor.execute(() -> {
                final List<CorePluginManagement.PluginInfo> installed;
                try {
                    installed = plugins.plugins();
                    pluginSettingsWindow.cachePluginDisplayNames(installed);
                } catch (RuntimeException failure) {
                    CoreDialogs.onEdt(() -> pluginRefreshFailed(request, failure));
                    return;
                }
                CorePluginManagement.PendingChanges pending;
                try {
                    pending = plugins.pendingChanges();
                } catch (RuntimeException unavailable) {
                    pending = new CorePluginManagement.PendingChanges(
                            "", PendingChangesBanner.CODE_UNAVAILABLE, List.of());
                }
                final CorePluginManagement.PendingChanges observedPending = pending;
                final CorePluginManagement.RestrictedModeStatus observedRestricted = safeRestrictedModeStatus();
                final Optional<CorePluginManagement.StartupSummary> observedStartupSummary = safeStartupSummary();
                CoreDialogs.onEdt(() -> {
                    if (windowHost.isClosed()) {
                        return;
                    }
                    if (request != pluginRefreshRequest || pluginTableModel == null) {
                        setOperationBusy(false, null);
                        return;
                    }
                    latestStartupSummary = observedStartupSummary;
                    currentRestrictedModeStatus = observedRestricted;
                    pluginTableModel.setRestrictedModeActive(observedRestricted.active());
                    pluginTableModel.setPlugins(installed);
                    updatePluginCount();
                    updatePluginTableEmptyState();
                    setOperationBusy(false, preserveFeedback ? null : text(PLUGINS_RESTART_HINT_KEY));
                    if (restrictedModeBanner != null) {
                        restrictedModeBanner.update(observedRestricted, busyOperationCount > 0);
                    }
                    if (pendingChangesBanner != null) {
                        final boolean highlight = highlightPendingBanner;
                        highlightPendingBanner = false;
                        pendingChangesBanner.update(observedPending, busyOperationCount > 0, highlight);
                    }
                });
            });
        } catch (RejectedExecutionException rejected) {
            // Window teardown already shut down the executor.
            setOperationBusy(false, null);
        }
    }

    private void pluginRefreshFailed(final long request, final Throwable failure) {
        if (windowHost.isClosed()) {
            return;
        }
        setOperationBusy(false, null);
        if (request == pluginRefreshRequest) {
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

    private Optional<CorePluginManagement.StartupSummary> safeStartupSummary() {
        try {
            final Optional<CorePluginManagement.StartupSummary> summary = plugins.startupSummary();
            return summary == null ? Optional.empty() : summary;
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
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
                latestStartupSummary != null ? latestStartupSummary : safeStartupSummary();
        if (summary.isEmpty()) {
            pluginCountLabel.setText(baseCount);
            return;
        }
        pluginCountLabel.setText(baseCount + " · " + formatStartupSummary(summary.get()));
    }

    private String formatStartupSummary(final CorePluginManagement.StartupSummary summary) {
        final String windowText = Long.toString(summary.loadWindowMillis());
        if (summary.edtWaitMillis() > 0L) {
            final String edtText = Long.toString(summary.edtWaitMillis());
            return i18n.contains(PLUGINS_STARTUP_SUMMARY_WITH_EDT_KEY)
                    ? i18n.format(PLUGINS_STARTUP_SUMMARY_WITH_EDT_KEY, windowText, edtText)
                    : "Startup: " + windowText + " ms (EDT wait: " + edtText + " ms)";
        }
        return i18n.contains(PLUGINS_STARTUP_SUMMARY_KEY)
                ? i18n.format(PLUGINS_STARTUP_SUMMARY_KEY, windowText)
                : "Startup: " + windowText + " ms";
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
        if (rawState == null || rawState.isBlank()) {
            return "";
        }
        final String key =
                switch (rawState) {
                    case "ENABLED" -> "plugins.state.enabled";
                    case "DISABLED" -> "plugins.state.disabled";
                    case "NOT_INSTALLED" -> "plugins.state.not-installed";
                    case "DISCOVERED" -> "plugins.state.discovered";
                    case "RESOLVED" -> "plugins.state.resolved";
                    case "LOADED" -> "plugins.state.loaded";
                    case "LOAD_FAILED" -> "plugins.state.load-failed";
                    case "ENABLE_FAILED" -> "plugins.state.enable-failed";
                    case "DISABLE_FAILED" -> "plugins.state.disable-failed";
                    case "DEPENDENCY_FAILED" -> "plugins.state.dependency-failed";
                    case "PERMISSION_DENIED" -> "plugins.state.permission-denied";
                    case "INVALID_DESCRIPTOR" -> "plugins.state.invalid-descriptor";
                    case "CLASSLOADER_FAILED" -> "plugins.state.classloader-failed";
                    case "SHUTDOWN" -> "plugins.state.shutdown";
                    case "SHUTDOWN_FAILED" -> "plugins.state.shutdown-failed";
                    case "UNLOADED" -> "plugins.state.unloaded";
                    default -> null;
                };
        return key != null && i18n.contains(key) ? i18n.text(key) : rawState;
    }

    static String localizePendingOperation(final PluginLocalization i18n, final String rawPending) {
        if (rawPending == null || rawPending.isBlank()) {
            return "";
        }
        if ("INSTALL".equals(rawPending)) {
            return i18n.contains("plugins.pending.install") ? i18n.text("plugins.pending.install") : rawPending;
        }
        if ("UNINSTALL".equals(rawPending)) {
            return i18n.contains("plugins.pending.uninstall") ? i18n.text("plugins.pending.uninstall") : rawPending;
        }
        if (rawPending.startsWith(PENDING_UPDATE_PREFIX) && rawPending.endsWith(")")) {
            final String version = rawPending
                    .substring(PENDING_UPDATE_PREFIX.length(), rawPending.length() - 1)
                    .trim();
            if (!version.isEmpty() && i18n.contains("plugins.pending.update")) {
                return i18n.format("plugins.pending.update", version);
            }
        }
        return rawPending;
    }

    static String formatStatus(final PluginLocalization i18n, final CorePluginManagement.PluginInfo plugin) {
        return formatStatus(i18n, plugin, false);
    }

    static String formatStatus(
            final PluginLocalization i18n,
            final CorePluginManagement.PluginInfo plugin,
            final boolean restrictedModeActive) {
        final List<String> extras = new ArrayList<>();
        final String effective;
        if (restrictedModeActive && !plugin.core() && !isFailedState(plugin.effectiveState())) {
            if ("ENABLED".equals(plugin.effectiveState()) || "LOADED".equals(plugin.effectiveState())) {
                effective = localizeState(i18n, plugin.effectiveState());
                if (i18n.contains(PLUGINS_STATUS_RESTART_TO_ISOLATE_KEY)) {
                    extras.add(i18n.text(PLUGINS_STATUS_RESTART_TO_ISOLATE_KEY));
                }
            } else if (!"NOT_INSTALLED".equals(plugin.effectiveState())) {
                effective = i18n.contains(PLUGINS_STATE_RESTRICTED_PAUSED_KEY)
                        ? i18n.text(PLUGINS_STATE_RESTRICTED_PAUSED_KEY)
                        : localizeState(i18n, plugin.effectiveState());
                if (plugin.desiredState() != null && !plugin.desiredState().isBlank()) {
                    final String desired = localizeState(i18n, plugin.desiredState());
                    extras.add(
                            i18n.contains("plugins.status.after-restart")
                                    ? i18n.format("plugins.status.after-restart", desired)
                                    : desired);
                }
            } else {
                effective = localizeState(i18n, plugin.effectiveState());
            }
        } else {
            effective = localizeState(i18n, plugin.effectiveState());
            if (plugin.desiredState() != null
                    && !plugin.desiredState().isBlank()
                    && !plugin.desiredState().equals(plugin.effectiveState())) {
                final String desired = localizeState(i18n, plugin.desiredState());
                extras.add(
                        i18n.contains("plugins.status.after-restart")
                                ? i18n.format("plugins.status.after-restart", desired)
                                : desired);
            }
        }
        if (plugin.pendingOperation().isPresent()
                && !plugin.pendingOperation().get().isBlank()) {
            extras.add(localizePendingOperation(i18n, plugin.pendingOperation().get()));
        }
        if (extras.isEmpty()) {
            return effective;
        }
        return effective + " · " + String.join(" · ", extras);
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    static final class PluginTableModel extends AbstractTableModel {

        static final int COLUMN_ENABLED = 0;
        static final int COLUMN_NAME = 1;
        static final int COLUMN_VERSION = 2;
        static final int COLUMN_STATUS = 3;
        static final int COLUMN_CATEGORY = 4;
        static final int COLUMN_RUNTIME = 5;
        static final int COLUMN_AUTHOR = 6;
        static final int COLUMN_STARTUP_TIME = 7;
        static final int COLUMN_COUNT = 8;

        private final PluginLocalization i18n;
        private final BooleanSupplier busySupplier;
        private final BiConsumer<CorePluginManagement.PluginInfo, Boolean> enabledToggleHandler;
        private List<CorePluginManagement.PluginInfo> rows = List.of();
        private boolean restrictedModeActive;
        private final String[] columns;

        PluginTableModel(final PluginLocalization i18n) {
            this(i18n, () -> false, (plugin, enabled) -> {});
        }

        PluginTableModel(
                final PluginLocalization i18n,
                final BooleanSupplier busySupplier,
                final BiConsumer<CorePluginManagement.PluginInfo, Boolean> enabledToggleHandler) {
            this.i18n = i18n;
            this.busySupplier = Objects.requireNonNull(busySupplier, "busySupplier");
            this.enabledToggleHandler = Objects.requireNonNull(enabledToggleHandler, "enabledToggleHandler");
            columns = new String[] {
                i18n.text("plugins.column.enabled"),
                i18n.text("plugins.column.name"),
                i18n.text("plugins.column.version"),
                i18n.text("plugins.column.status"),
                i18n.text("plugins.column.category"),
                i18n.text("plugins.column.runtime"),
                i18n.text("plugins.column.author"),
                i18n.text("plugins.column.startup-time")
            };
        }

        void setPlugins(final List<CorePluginManagement.PluginInfo> values) {
            rows = List.copyOf(values);
            fireTableDataChanged();
        }

        void setRestrictedModeActive(final boolean active) {
            if (this.restrictedModeActive != active) {
                this.restrictedModeActive = active;
                fireTableDataChanged();
            }
        }

        long installedPluginCount() {
            return rows.stream().filter(plugin -> !plugin.core()).count();
        }

        boolean hasEnabledThirdPartyPlugin() {
            return rows.stream()
                    .anyMatch(plugin -> !plugin.core()
                            && ("ENABLED".equals(plugin.desiredState()) || "ENABLED".equals(plugin.effectiveState())));
        }

        CorePluginManagement.PluginInfo plugin(final int row) {
            return rows.get(row);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return columnIndex == COLUMN_ENABLED ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(final int rowIndex, final int columnIndex) {
            return columnIndex == COLUMN_ENABLED
                    && !busySupplier.getAsBoolean()
                    && rowIndex >= 0
                    && rowIndex < rows.size()
                    && !rows.get(rowIndex).core();
        }

        @Override
        public Object getValueAt(final int row, final int column) {
            final CorePluginManagement.PluginInfo plugin = rows.get(row);
            return switch (column) {
                case COLUMN_ENABLED -> plugin.core() || "ENABLED".equals(plugin.desiredState());
                case COLUMN_NAME -> plugin.name() + (plugin.core() ? " (" + i18n.text("plugins.core") + ")" : "");
                case COLUMN_VERSION -> plugin.version();
                case COLUMN_STATUS -> formatStatus(i18n, plugin, restrictedModeActive);
                case COLUMN_CATEGORY -> i18n.text(PLUGINS_CATEGORY_PREFIX + plugin.category());
                case COLUMN_RUNTIME ->
                    plugin.isPython() ? i18n.text("plugins.runtime.python") : i18n.text("plugins.runtime.java");
                case COLUMN_AUTHOR ->
                    plugin.authors().stream()
                            .map(CorePluginManagement.Author::name)
                            .collect(Collectors.joining(", "));
                case COLUMN_STARTUP_TIME ->
                    plugin.startupMetrics()
                            .map(metrics -> formatStartupMillis(i18n, metrics.loadMillis()))
                            .orElse(STARTUP_TIME_PLACEHOLDER);
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
            if (columnIndex != COLUMN_ENABLED
                    || !(aValue instanceof Boolean enabled)
                    || !isCellEditable(rowIndex, columnIndex)) {
                return;
            }
            final CorePluginManagement.PluginInfo plugin = rows.get(rowIndex);
            if (enabled == "ENABLED".equals(plugin.desiredState())) {
                return;
            }
            enabledToggleHandler.accept(plugin, enabled);
        }
    }
}
