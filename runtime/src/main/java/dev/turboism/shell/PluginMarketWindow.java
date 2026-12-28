package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.CatalogPluginLocalized;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlan;
import dev.turboism.pluginmanagement.PluginMarketService.InstallPlanStep;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.market.MarketConfirmationDialogs;
import dev.turboism.shell.market.MarketDetailPresenter;
import dev.turboism.shell.market.MarketFilterSupport;
import dev.turboism.shell.market.MarketFilterSupport.CategoryOption;
import dev.turboism.shell.market.MarketMetricsState;
import dev.turboism.shell.market.MarketOperationCoordinator;
import dev.turboism.shell.market.MarketTableSupport;
import dev.turboism.shell.market.MarketTopFilterBar;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Window;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import javax.swing.table.TableRowSorter;

/**
 * In-app Plugin Market window for browsing the signed Plugin Directory catalog,
 * checking compatibility, viewing READMEs, and performing verified installs and updates.
 */
final class PluginMarketWindow {

    private static final String MARKET_BASE_URL = TurboismEndpoints.PLUGIN_MARKET_ITEM_PREFIX;

    enum StatusFilter {
        ALL,
        INSTALLED,
        UPDATE_AVAILABLE,
        NOT_INSTALLED
    }

    enum DetailEmptyState {
        LOADING,
        LOAD_FAILED,
        NO_SELECTION,
        FILTER_EMPTY
    }

    /** Lifecycle phase of a plugin operation in the market window. */
    enum PluginOperationPhase {
        IDLE,
        ROLLBACK_PREFLIGHT,
        QUEUED,
        RUNNING
    }

    @FunctionalInterface
    interface RollbackConfirmer {
        boolean confirm(String pluginName, String currentVersion, String targetVersion, List<String> brokenDependents);
    }

    private final PluginLocalization i18n;
    private final PluginMarketService marketService;
    private final Locale currentLocale;
    private final Predicate<String> hasPluginSettings;
    private final BiConsumer<Window, String> openPluginSettings;
    private final Runnable openPluginManagement;
    private final MarketOperationCoordinator operations;
    private final MarketMetricsState metricsState;
    private final MarketDetailPresenter detailPresenter;

    private JDialog dialog;
    private MarketTableModel tableModel;
    private JTable table;
    private TableRowSorter<MarketTableModel> sorter;
    private TableEmptyState tableEmptyState;

    private StatusFilter statusFilter = StatusFilter.ALL;
    private JToggleButton statusAllBtn;
    private JToggleButton statusInstalledBtn;
    private JToggleButton statusUpdatesBtn;
    private JToggleButton statusNotInstalledBtn;
    private JLabel pluginStatsLabel;
    private JButton clearFiltersBtn;

    private JTextField searchField;
    private JComboBox<CategoryOption> categoryCombo;
    private JComboBox<String> tagCombo;
    private JComboBox<String> authorCombo;
    private JComboBox<String> runtimeCombo;
    private JButton updateAllBtn;

    private ActionFeedback actionFeedback;
    private JPanel detailContainer;
    private JEditorPane readmePane;
    private JEditorPane changelogPane;
    private JTabbedPane detailTabs;
    private CatalogPlugin selectedPlugin;
    private MarketSnapshot snapshot;
    private boolean catalogLoading;
    private boolean catalogLoadFailed;
    private String catalogLoadErrorDetail;
    private long refreshGeneration;
    private long windowGeneration;

    private BiPredicate<CatalogPlugin, CatalogRelease> permissionConfirmer;
    private BiPredicate<CatalogPlugin, InstallPlan> dependencyInstallConfirmer;
    private RollbackConfirmer rollbackConfirmer;
    private BiFunction<String, String, CompletionStage<List<String>>> rollbackDependentsChecker;
    private Function<List<BulkUpdatePreviewDialog.UpdateItem>, Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
            bulkUpdatePreviewConfirmer;

    PluginMarketWindow(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final CorePluginManagement plugins,
            final Locale currentLocale) {
        this(i18n, marketService, plugins, currentLocale, pluginId -> false, (owner, pluginId) -> {});
    }

    PluginMarketWindow(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final CorePluginManagement plugins,
            final Locale currentLocale,
            final Predicate<String> hasPluginSettings,
            final BiConsumer<Window, String> openPluginSettings) {
        this(i18n, marketService, plugins, currentLocale, hasPluginSettings, openPluginSettings, null);
    }

    PluginMarketWindow(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final CorePluginManagement plugins,
            final Locale currentLocale,
            final Predicate<String> hasPluginSettings,
            final BiConsumer<Window, String> openPluginSettings,
            final Runnable openPluginManagement) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.marketService = Objects.requireNonNull(marketService, "marketService");
        Objects.requireNonNull(plugins, "plugins");
        this.currentLocale = currentLocale != null ? currentLocale : Locale.getDefault();
        this.hasPluginSettings = hasPluginSettings != null ? hasPluginSettings : pluginId -> false;
        this.openPluginSettings = openPluginSettings != null ? openPluginSettings : (owner, pluginId) -> {};
        this.openPluginManagement = openPluginManagement;
        this.permissionConfirmer = this::confirmPermissions;
        this.dependencyInstallConfirmer = this::confirmDependencyInstall;
        this.rollbackConfirmer = this::confirmRollback;
        this.rollbackDependentsChecker = marketService::checkRollbackDependents;
        this.operations =
                new MarketOperationCoordinator(i18n, marketService, this.currentLocale, createOperationHost());
        this.metricsState = new MarketMetricsState(
                marketService,
                CoreDialogs::onEdt,
                () -> windowGeneration,
                () -> refreshGeneration,
                () -> {
                    if (selectedPlugin != null) updateDetailPane(selectedPlugin);
                },
                pluginId -> {
                    if (selectedPlugin != null && selectedPlugin.id().equals(pluginId)) {
                        updateDetailPane(selectedPlugin);
                    }
                });
        this.detailPresenter = new MarketDetailPresenter(
                i18n, marketService, this.currentLocale, this.metricsState, createDetailHost());
    }

    /** Test seam to replace the interactive permission confirmation dialog. */
    void setPermissionConfirmer(final BiPredicate<CatalogPlugin, CatalogRelease> confirmer) {
        this.permissionConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    /** Test seam to replace the interactive merged dependency installation confirmation dialog. */
    void setDependencyInstallConfirmer(final BiPredicate<CatalogPlugin, InstallPlan> confirmer) {
        this.dependencyInstallConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    /** Test seam to replace the interactive rollback confirmation dialog. */
    void setRollbackConfirmer(final RollbackConfirmer confirmer) {
        this.rollbackConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    /** Test seam to replace the asynchronous rollback dependency check. */
    void setRollbackDependentsChecker(final BiFunction<String, String, CompletionStage<List<String>>> checker) {
        this.rollbackDependentsChecker = Objects.requireNonNull(checker, "checker");
    }

    /** Test seam to replace the interactive bulk update preview confirmation dialog. */
    void setBulkUpdatePreviewConfirmer(
            final Function<List<BulkUpdatePreviewDialog.UpdateItem>, Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
                    confirmer) {
        this.bulkUpdatePreviewConfirmer = Objects.requireNonNull(confirmer, "confirmer");
    }

    /** Returns the current operation lifecycle phase for the given plugin ID. */
    PluginOperationPhase operationPhase(final String pluginId) {
        return switch (operations.phase(pluginId)) {
            case IDLE -> PluginOperationPhase.IDLE;
            case ROLLBACK_PREFLIGHT -> PluginOperationPhase.ROLLBACK_PREFLIGHT;
            case QUEUED -> PluginOperationPhase.QUEUED;
            case RUNNING -> PluginOperationPhase.RUNNING;
        };
    }

    void show() {
        CoreDialogs.onEdt(() -> {
            if (dialog != null) {
                dialog.setVisible(true);
                dialog.toFront();
                refreshCatalog(false);
                return;
            }
            dialog = createDialog();
            CoreDialogs.show(dialog);
            refreshCatalog(false);
        });
    }

    void close() {
        CoreDialogs.onEdt(() -> {
            refreshGeneration++;
            windowGeneration++;
            operations.clearPhases();
            detailPresenter.resetOnClose();
            cancelAllQueuedOperations();
            if (dialog != null) {
                dialog.dispose();
                dialog = null;
            }
        });
    }

    private JDialog createDialog() {
        final JDialog win = CoreDialogs.create(i18n.text("market.title"), 1050, 680);
        if (win == null) return null;
        win.setLayout(new BorderLayout(0, 0));

        tableModel = new MarketTableModel();
        pluginStatsLabel = new JLabel(" ");
        pluginStatsLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        tableModel.addTableModelListener(ignored -> updateStatsLabel());

        clearFiltersBtn = new JButton(i18n.text("common.clear-filters"));
        clearFiltersBtn.setBorderPainted(false);
        clearFiltersBtn.setContentAreaFilled(false);
        clearFiltersBtn.setFocusPainted(false);
        clearFiltersBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        clearFiltersBtn.setForeground(ShellThemeTokens.linkForeground());
        clearFiltersBtn.setVisible(false);
        clearFiltersBtn.addActionListener(ignored -> clearFilters());

        table = new JTable(tableModel);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(28);
        table.getTableHeader().setReorderingAllowed(false);

        sorter = new TableRowSorter<>(tableModel);
        sorter.addRowSorterListener(e -> updateStatsLabel());
        table.setRowSorter(sorter);

        table.getColumnModel().getColumn(0).setPreferredWidth(170);
        table.getColumnModel().getColumn(1).setPreferredWidth(65);
        table.getColumnModel().getColumn(2).setPreferredWidth(75);
        table.getColumnModel().getColumn(3).setPreferredWidth(95);
        table.getColumnModel().getColumn(4).setPreferredWidth(110);
        table.getColumnModel().getColumn(5).setPreferredWidth(85);
        table.getColumnModel().getColumn(6).setPreferredWidth(130);
        table.getColumnModel()
                .getColumn(6)
                .setCellRenderer(new MarketTableSupport.StatusCellRenderer(
                        row -> tableModel != null ? tableModel.getStatus(row) : null,
                        (type, comp) -> statusForeground(type, ShellThemeTokens.isDark(comp))));

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                final int viewRow = table.getSelectedRow();
                if (viewRow >= 0) {
                    final int modelRow = table.convertRowIndexToModel(viewRow);
                    selectedPlugin = tableModel.getPlugin(modelRow);
                    updateDetailPane(selectedPlugin);
                } else {
                    selectedPlugin = null;
                    updateDetailPane(null);
                }
            }
        });

        final JPanel topFilter = createTopFilterBar();
        final JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(560, 480));
        tableEmptyState = new TableEmptyState(tableScroll);

        detailContainer = new JPanel(new BorderLayout());
        detailContainer.setPreferredSize(new Dimension(460, 480));

        readmePane = createMarkdownPane(null);
        changelogPane = createMarkdownPane("market.detail.changelog");

        final JPanel catalogHeader = new JPanel(new BorderLayout(8, 0));
        catalogHeader.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()));
        catalogHeader.add(pluginStatsLabel, BorderLayout.WEST);
        catalogHeader.add(clearFiltersBtn, BorderLayout.EAST);

        final JPanel catalogPanel = new JPanel(new BorderLayout());
        catalogPanel.add(catalogHeader, BorderLayout.NORTH);
        catalogPanel.add(tableEmptyState, BorderLayout.CENTER);

        final JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalogPanel, detailContainer);
        splitPane.setDividerLocation(560);

        actionFeedback = new ActionFeedback(i18n);
        win.add(topFilter, BorderLayout.NORTH);
        win.add(splitPane, BorderLayout.CENTER);
        win.add(actionFeedback, BorderLayout.SOUTH);
        updateDetailPane(null);
        return win;
    }

    private JPanel createTopFilterBar() {
        final MarketTopFilterBar.Controls controls = MarketTopFilterBar.create(
                i18n,
                ShellThemeTokens.borderColor(),
                toBadgeColors(ShellThemeTokens.segmentActiveBadge(ShellThemeTokens.isDark())),
                this::applyFilters,
                mode -> setStatusFilter(fromFilterStatusMode(mode)),
                () -> refreshCatalog(true),
                this::startUpdateAll);
        searchField = controls.searchField();
        statusAllBtn = controls.statusAllBtn();
        statusInstalledBtn = controls.statusInstalledBtn();
        statusUpdatesBtn = controls.statusUpdatesBtn();
        statusNotInstalledBtn = controls.statusNotInstalledBtn();
        categoryCombo = controls.categoryCombo();
        tagCombo = controls.tagCombo();
        authorCombo = controls.authorCombo();
        runtimeCombo = controls.runtimeCombo();
        updateAllBtn = controls.updateAllBtn();
        return controls.panel();
    }

    private static StatusFilter fromFilterStatusMode(final MarketFilterSupport.StatusMode mode) {
        return switch (mode) {
            case ALL -> StatusFilter.ALL;
            case INSTALLED -> StatusFilter.INSTALLED;
            case UPDATE_AVAILABLE -> StatusFilter.UPDATE_AVAILABLE;
            case NOT_INSTALLED -> StatusFilter.NOT_INSTALLED;
        };
    }

    private JEditorPane createMarkdownPane(final String componentName) {
        final JEditorPane pane = new JEditorPane("text/html", "");
        if (componentName != null) {
            pane.setName(componentName);
        }
        pane.setEditable(false);
        pane.setCaretPosition(0);
        pane.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                final String target = event.getURL() != null ? event.getURL().toExternalForm() : event.getDescription();
                if (target != null && !target.isBlank()) {
                    openUrl(target);
                }
            }
        });
        return pane;
    }

    void setStatusFilter(final StatusFilter next) {
        statusFilter = next != null ? next : StatusFilter.ALL;
        if (statusAllBtn != null) {
            statusAllBtn.setSelected(statusFilter == StatusFilter.ALL);
            statusInstalledBtn.setSelected(statusFilter == StatusFilter.INSTALLED);
            statusUpdatesBtn.setSelected(statusFilter == StatusFilter.UPDATE_AVAILABLE);
            statusNotInstalledBtn.setSelected(statusFilter == StatusFilter.NOT_INSTALLED);
            MarketTopFilterBar.refreshStatusSegmentStyles(
                    toBadgeColors(ShellThemeTokens.segmentActiveBadge(ShellThemeTokens.isDark())),
                    statusAllBtn,
                    statusInstalledBtn,
                    statusUpdatesBtn,
                    statusNotInstalledBtn);
        }
        applyFilters();
    }

    private void refreshCatalog(final boolean forceNetwork) {
        final long generation = ++refreshGeneration;
        catalogLoading = true;
        catalogLoadFailed = false;
        catalogLoadErrorDetail = null;
        if (snapshot == null && detailContainer != null) {
            updateDetailPane(null);
        }
        if (actionFeedback != null) {
            actionFeedback.showBusy(i18n.text("market.status.loading"));
        }
        metricsState.refresh(generation);
        marketService
                .loadSnapshot(forceNetwork)
                .thenAccept(value -> CoreDialogs.onEdt(() -> {
                    if (generation == refreshGeneration) applySnapshot(value, " ", false);
                }))
                .exceptionally(err -> {
                    CoreDialogs.onEdt(() -> {
                        if (generation != refreshGeneration) return;
                        catalogLoading = false;
                        catalogLoadFailed = true;
                        catalogLoadErrorDetail = UpdateFailureFormatter.format(i18n, err);
                        if (actionFeedback != null) {
                            actionFeedback.showFailure("market.status.error", err, () -> refreshCatalog(true));
                        }
                        if (tableEmptyState != null && (tableModel == null || tableModel.getRowCount() == 0)) {
                            tableEmptyState.showError(
                                    i18n.text("market.status.error"),
                                    catalogLoadErrorDetail,
                                    i18n.text("updates.install.retry"),
                                    () -> refreshCatalog(true));
                        }
                        if (snapshot == null && detailContainer != null) {
                            updateDetailPane(null);
                        }
                    });
                    return null;
                });
    }

    private void applySnapshot(final MarketSnapshot value, final String feedback, final boolean successTone) {
        final String selection = selectedPlugin == null ? null : selectedPlugin.id();
        catalogLoading = false;
        catalogLoadFailed = false;
        catalogLoadErrorDetail = null;
        snapshot = value;
        tableModel.setSnapshot(value);
        populateFilterDropdowns(value.catalog());
        applyFilters();
        updateUpdateAllButton();
        if (actionFeedback != null) {
            if (successTone && feedback != null && !feedback.isBlank()) {
                actionFeedback.showSuccess(feedback);
            } else {
                actionFeedback.showIdle(feedback);
            }
        }
        for (int row = 0; row < table.getRowCount(); row++) {
            if (Objects.equals(
                    selection,
                    tableModel.getPlugin(table.convertRowIndexToModel(row)).id())) {
                table.setRowSelectionInterval(row, row);
                return;
            }
        }
        if (table.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
        else {
            selectedPlugin = null;
            updateDetailPane(null);
        }
    }

    private void runOperation(
            final CatalogPlugin plugin,
            final Supplier<CompletionStage<OperationResult>> action,
            final Runnable onRetry) {
        operations.runOperation(plugin, action, onRetry);
    }

    private void startInstallOrUpdate(
            final CatalogPlugin plugin, final CatalogPluginLocalized loc, final CatalogRelease targetRel) {
        operations.startInstallOrUpdate(plugin, loc, targetRel);
    }

    void cancelAllQueuedOperations() {
        operations.cancelAllQueuedOperations();
    }

    int queuedOperationCount() {
        return operations.queuedOperationCount();
    }

    void startUpdateAll() {
        operations.startUpdateAll();
    }

    private void refreshSnapshotAfterOperations(
            final long generation, final String feedback, final boolean successTone) {
        marketService
                .snapshot(snapshot.catalog())
                .whenComplete((value, refreshFailure) -> CoreDialogs.onEdt(() -> {
                    if (generation != refreshGeneration) return;
                    if (refreshFailure == null) applySnapshot(value, feedback, successTone);
                    else if (actionFeedback != null) {
                        actionFeedback.showFailure("market.status.error", refreshFailure, () -> refreshCatalog(true));
                    }
                }));
    }

    private void updateUpdateAllButton() {
        if (updateAllBtn == null) {
            return;
        }
        final int updateCount = MarketOperationCoordinator.countAvailableUpdates(snapshot);
        if (updateCount > 0) {
            updateAllBtn.setText(i18n.format("market.action.update-all.count", updateCount));
        } else {
            updateAllBtn.setText(i18n.text("market.action.update-all"));
        }
        updateAllBtn.setEnabled(updateCount > 0 && !operations.hasActiveBulkBatch());
    }

    private void populateFilterDropdowns(final PluginCatalog catalog) {
        MarketFilterSupport.populateFilterDropdowns(i18n, catalog, categoryCombo, tagCombo, authorCombo);
        if (dialog != null) {
            dialog.getContentPane().revalidate();
            dialog.getContentPane().repaint();
        }
    }

    private void clearFilters() {
        if (searchField != null) searchField.setText("");
        if (categoryCombo != null) categoryCombo.setSelectedIndex(0);
        if (tagCombo != null) tagCombo.setSelectedIndex(0);
        if (authorCombo != null) authorCombo.setSelectedIndex(0);
        if (runtimeCombo != null) runtimeCombo.setSelectedIndex(0);
        setStatusFilter(StatusFilter.ALL);
    }

    private boolean hasActiveFilters() {
        final boolean hasSearch =
                searchField != null && !searchField.getText().trim().isEmpty();
        final boolean hasStatus = statusFilter != StatusFilter.ALL;
        final boolean hasCategory = categoryCombo != null && categoryCombo.getSelectedIndex() > 0;
        final boolean hasTag = tagCombo != null && tagCombo.getSelectedIndex() > 0;
        final boolean hasAuthor = authorCombo != null && authorCombo.getSelectedIndex() > 0;
        final boolean hasRuntime = runtimeCombo != null && runtimeCombo.getSelectedIndex() > 0;
        return hasSearch || hasStatus || hasCategory || hasTag || hasAuthor || hasRuntime;
    }

    private void applyFilters() {
        if (sorter == null) return;
        final MarketFilterSupport.FilterCriteria criteria = new MarketFilterSupport.FilterCriteria(
                toFilterStatusMode(statusFilter),
                searchField.getText().trim().toLowerCase(currentLocale),
                (CategoryOption) categoryCombo.getSelectedItem(),
                (String) tagCombo.getSelectedItem(),
                (String) authorCombo.getSelectedItem(),
                runtimeCombo != null ? runtimeCombo.getSelectedIndex() : 0,
                i18n.text("market.state.all"));
        sorter.setRowFilter(MarketFilterSupport.createRowFilter(
                tableModel::getPlugin, tableModel::getStatus, currentLocale, criteria));
        updateStatsLabel();
        updateTableEmptyState();
        if (selectedPlugin == null && detailContainer != null) {
            updateDetailPane(null);
        }
    }

    private static MarketFilterSupport.StatusMode toFilterStatusMode(final StatusFilter filter) {
        return switch (filter) {
            case ALL -> MarketFilterSupport.StatusMode.ALL;
            case INSTALLED -> MarketFilterSupport.StatusMode.INSTALLED;
            case UPDATE_AVAILABLE -> MarketFilterSupport.StatusMode.UPDATE_AVAILABLE;
            case NOT_INSTALLED -> MarketFilterSupport.StatusMode.NOT_INSTALLED;
        };
    }

    private void updateTableEmptyState() {
        if (tableEmptyState == null || table == null || catalogLoadFailed) return;
        if (table.getRowCount() > 0) {
            tableEmptyState.showContent();
            return;
        }
        if (hasActiveFilters()) {
            tableEmptyState.showEmpty(
                    i18n.text("market.status.empty"), i18n.text("common.clear-filters"), this::clearFilters);
        } else if (snapshot != null) {
            tableEmptyState.showEmpty(
                    i18n.text("market.status.empty"), i18n.text("common.refresh"), () -> refreshCatalog(true));
        }
    }

    private void updateStatsLabel() {
        if (pluginStatsLabel == null || tableModel == null) return;
        final int marketTotal = tableModel.getRowCount();
        final int visibleCount = table != null ? table.getRowCount() : marketTotal;
        final int localInstalled = snapshot == null
                ? 0
                : (int) snapshot.installed().stream()
                        .filter(p -> !CorePluginManagement.CORE_PLUGIN_ID.equals(p.id()))
                        .count();
        if (marketTotal == 0) {
            pluginStatsLabel.setText(" ");
        } else if (visibleCount == marketTotal) {
            pluginStatsLabel.setText(i18n.format("market.stats", marketTotal, localInstalled));
        } else {
            pluginStatsLabel.setText(i18n.format("market.stats.filtered", marketTotal, localInstalled, visibleCount));
        }
        if (clearFiltersBtn != null) {
            clearFiltersBtn.setVisible(hasActiveFilters());
        }
    }

    DetailEmptyState resolveDetailEmptyState() {
        if (catalogLoading && snapshot == null) {
            return DetailEmptyState.LOADING;
        }
        if (catalogLoadFailed && snapshot == null) {
            return DetailEmptyState.LOAD_FAILED;
        }
        if (table != null && table.getRowCount() > 0) {
            return DetailEmptyState.NO_SELECTION;
        }
        return DetailEmptyState.FILTER_EMPTY;
    }

    private void updateDetailPane(final CatalogPlugin plugin) {
        final String previousPluginId = selectedPlugin != null ? selectedPlugin.id() : null;
        selectedPlugin = plugin;
        final boolean resetTabIndex = plugin == null || !plugin.id().equals(previousPluginId);
        final MarketDetailPresenter.EmptyState emptyState =
                switch (resolveDetailEmptyState()) {
                    case LOADING -> MarketDetailPresenter.EmptyState.LOADING;
                    case LOAD_FAILED -> MarketDetailPresenter.EmptyState.LOAD_FAILED;
                    case NO_SELECTION -> MarketDetailPresenter.EmptyState.NO_SELECTION;
                    case FILTER_EMPTY -> MarketDetailPresenter.EmptyState.FILTER_EMPTY;
                };
        detailTabs = detailPresenter.populateDetailPane(
                detailContainer,
                readmePane,
                changelogPane,
                snapshot,
                plugin,
                resetTabIndex,
                emptyState,
                catalogLoadErrorDetail);
    }

    boolean confirmRollback(
            final String pluginName,
            final String currentVersion,
            final String targetVersion,
            final List<String> brokenDependents) {
        return MarketConfirmationDialogs.confirmRollback(
                dialog, i18n, pluginName, currentVersion, targetVersion, brokenDependents);
    }

    private void confirmAndUninstall(final CatalogPlugin plugin, final CatalogPluginLocalized loc) {
        if (operations.isBusy(plugin.id())) return;
        if (!CoreDialogs.confirm(
                dialog, i18n.text("market.action.uninstall"), i18n.format("plugins.uninstall.confirm", loc.name()))) {
            return;
        }
        if (actionFeedback != null && !operations.hasCurrentOperation()) {
            actionFeedback.showBusy(i18n.text("market.action.uninstall") + " " + loc.name() + "…");
        }
        runOperation(plugin, () -> marketService.uninstall(plugin.id()), () -> confirmAndUninstall(plugin, loc));
    }

    private static String renderMarkdownHtml(final JEditorPane pane, final String markdown) {
        final Color fg = pane != null && pane.getForeground() != null
                ? pane.getForeground()
                : Objects.requireNonNullElse(UIManager.getColor("EditorPane.foreground"), Color.BLACK);
        final Color bg = pane != null && pane.getBackground() != null
                ? pane.getBackground()
                : Objects.requireNonNullElse(UIManager.getColor("EditorPane.background"), Color.WHITE);
        return PluginReadmeRenderer.render(markdown, fg, bg);
    }

    Object[] permissionConfirmOptions() {
        return MarketConfirmationDialogs.permissionConfirmOptions(i18n);
    }

    private boolean confirmPermissions(final CatalogPlugin plugin, final CatalogRelease release) {
        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        final JEditorPane permissions = PluginMarketReasonView.permissions(
                i18n, loc.name(), plugin.isOfficial(), release, MARKET_BASE_URL + plugin.slug(), this::openUrl);
        final boolean thirdPartyWithPermissions =
                !plugin.isOfficial() && !release.permissions().isEmpty();
        return MarketConfirmationDialogs.confirmHtmlScrollDialog(
                dialog, i18n, permissions, "market.permission.confirm.title", 320, thirdPartyWithPermissions);
    }

    boolean confirmBulkPermissions(final List<PluginMarketReasonView.BulkPermissionItem> items) {
        final JEditorPane permissions = PluginMarketReasonView.bulkPermissions(i18n, items, this::openUrl);
        return MarketConfirmationDialogs.confirmHtmlScrollDialog(
                dialog, i18n, permissions, "market.permission.confirm.title", 340, true);
    }

    boolean confirmDependencyInstall(final CatalogPlugin targetPlugin, final InstallPlan plan) {
        final CatalogPluginLocalized targetLoc = PluginMarketService.localizePlugin(targetPlugin, currentLocale);
        final InstallPlanStep targetStep = plan.steps().get(plan.steps().size() - 1);
        final List<PluginMarketReasonView.DependencyInstallItem> dependencies = plan.dependencySteps().stream()
                .map(step -> {
                    final CatalogPluginLocalized depLoc =
                            PluginMarketService.localizePlugin(step.plugin(), currentLocale);
                    return new PluginMarketReasonView.DependencyInstallItem(
                            depLoc.name(),
                            step.plugin().id(),
                            step.release().version(),
                            step.plugin().isOfficial());
                })
                .toList();
        final List<PluginMarketReasonView.BulkPermissionItem> permissionItems = plan.steps().stream()
                .filter(step -> !step.plugin().isOfficial())
                .map(step -> {
                    final CatalogPluginLocalized stepLoc =
                            PluginMarketService.localizePlugin(step.plugin(), currentLocale);
                    return new PluginMarketReasonView.BulkPermissionItem(
                            stepLoc.name(),
                            step.release().version(),
                            step.release(),
                            MARKET_BASE_URL + step.plugin().slug());
                })
                .toList();
        final JEditorPane view = PluginMarketReasonView.dependencyInstallConfirmation(
                i18n, targetLoc.name(), targetStep.release().version(), dependencies, permissionItems, this::openUrl);
        return MarketConfirmationDialogs.confirmHtmlScrollDialog(
                dialog,
                i18n,
                view,
                "market.dependencies.confirm.title",
                permissionItems.isEmpty() ? 260 : 380,
                !permissionItems.isEmpty());
    }

    private void handleOperationResult(final OperationResult result) {
        handleOperationResult(result, null);
    }

    private void handleOperationResult(final OperationResult result, final Runnable onRetry) {
        if (actionFeedback == null) return;
        if (result != null
                && !result.accepted()
                && UpdateFailureFormatter.isPendingReviewOrRecovery(result.code(), result.message())
                && openPluginManagement != null) {
            final String reason = UpdateFailureFormatter.formatCode(i18n, result.code(), result.message());
            actionFeedback.showError(
                    i18n.format("market.status.install-failed", reason),
                    null,
                    i18n.text("updates.plugins.open-management"),
                    openPluginManagement);
            return;
        }
        actionFeedback.showOperationResult(result, "market.status.install-failed", onRetry);
    }

    private String formatStatusText(final PluginMarketStatus status) {
        return ShellResultLocalizer.formatMarketStatus(i18n, status);
    }

    private void recheckPythonEnvironment() {
        final MarketSnapshot current = snapshot;
        if (current == null) {
            refreshCatalog(false);
            return;
        }
        PythonInterpreterPreflight.clearVersionCache();
        final long generation = ++refreshGeneration;
        if (actionFeedback != null) {
            actionFeedback.showBusy(i18n.text("market.python.rechecking"));
        }
        marketService
                .snapshot(current.catalog())
                .whenComplete((value, failure) -> CoreDialogs.onEdt(() -> {
                    if (generation != refreshGeneration) return;
                    if (failure == null) {
                        applySnapshot(value, i18n.text("market.python.recheck-complete"), false);
                    } else if (actionFeedback != null) {
                        actionFeedback.showFailure("market.status.error", failure, this::recheckPythonEnvironment);
                    }
                }));
    }

    private static Color statusForeground(final StatusType type, final boolean dark) {
        if (type == null) return ShellThemeTokens.mutedForeground(dark);
        return switch (type) {
            case INSTALLED -> ShellThemeTokens.successForeground(dark);
            case UPDATE_AVAILABLE -> ShellThemeTokens.linkForeground(dark);
            case INCOMPATIBLE, LOAD_FAILED -> ShellThemeTokens.errorForeground(dark);
            case NOT_INSTALLED -> ShellThemeTokens.mutedForeground(dark);
        };
    }

    String localizeCategory(final String slug) {
        return MarketFilterSupport.localizeCategory(i18n, slug);
    }

    void openUrl(final String url) {
        if (!ShellWindowHost.openHttpLink(url)) {
            CoreDialogs.message(dialog, i18n.text("common.turboism"), i18n.text("plugins.details.open-failed"));
        }
    }

    private MarketOperationCoordinator.Host createOperationHost() {
        return new MarketOperationCoordinator.Host() {
            @Override
            public void runOnEdt(final Runnable task) {
                CoreDialogs.onEdt(task);
            }

            @Override
            public long currentWindowGeneration() {
                return windowGeneration;
            }

            @Override
            public long nextRefreshGeneration() {
                return ++refreshGeneration;
            }

            @Override
            public long currentRefreshGeneration() {
                return refreshGeneration;
            }

            @Override
            public MarketSnapshot currentSnapshot() {
                return snapshot;
            }

            @Override
            public String selectedPluginId() {
                return selectedPlugin != null ? selectedPlugin.id() : null;
            }

            @Override
            public boolean hasDetailContainer() {
                return detailContainer != null;
            }

            @Override
            public void refreshSelectedDetail() {
                if (detailContainer != null) {
                    updateDetailPane(selectedPlugin);
                }
            }

            @Override
            public void updateUpdateAllButton() {
                PluginMarketWindow.this.updateUpdateAllButton();
            }

            @Override
            public boolean hasFeedback() {
                return actionFeedback != null;
            }

            @Override
            public String feedbackStatusText() {
                return actionFeedback != null ? actionFeedback.statusText() : " ";
            }

            @Override
            public void showBusy(final String message, final Runnable onCancel) {
                if (onCancel != null) actionFeedback.showBusy(message, onCancel);
                else actionFeedback.showBusy(message);
            }

            @Override
            public void showProgress(final String message, final int percent, final Runnable onCancel) {
                actionFeedback.showProgress(message, percent, onCancel);
            }

            @Override
            public void showIdle(final String message) {
                actionFeedback.showIdle(message);
            }

            @Override
            public void showSuccess(final String message) {
                actionFeedback.showSuccess(message);
            }

            @Override
            public void showError(final String message, final Runnable onRetry) {
                actionFeedback.showError(message, onRetry);
            }

            @Override
            public void showErrorWithAction(final String message, final String actionLabel, final Runnable action) {
                actionFeedback.showError(message, null, actionLabel, action);
            }

            @Override
            public void showFailure(final String key, final Throwable failure, final Runnable onRetry) {
                actionFeedback.showFailure(key, failure, onRetry);
            }

            @Override
            public void setCancelEnabled(final boolean enabled) {
                actionFeedback.setCancelEnabled(enabled);
            }

            @Override
            public boolean isPendingReviewOrRecovery(final Throwable failure) {
                return UpdateFailureFormatter.isPendingReviewOrRecovery(failure);
            }

            @Override
            public boolean isPendingReviewOrRecovery(final String code, final String message) {
                return UpdateFailureFormatter.isPendingReviewOrRecovery(code, message);
            }

            @Override
            public boolean isCancellation(final OperationResult result) {
                return ShellResultLocalizer.isCancellation(result);
            }

            @Override
            public String formatFailure(final Throwable failure) {
                return UpdateFailureFormatter.format(i18n, failure);
            }

            @Override
            public String formatCompatibilityDetail(final PluginReleaseCompatibility.CompatibilityDetail detail) {
                return ShellResultLocalizer.formatCompatibilityDetail(i18n, detail);
            }

            @Override
            public boolean hasOpenPluginManagement() {
                return openPluginManagement != null;
            }

            @Override
            public void openPluginManagement() {
                if (openPluginManagement != null) openPluginManagement.run();
            }

            @Override
            public void handleOperationResult(final OperationResult result, final Runnable onRetry) {
                PluginMarketWindow.this.handleOperationResult(result, onRetry);
            }

            @Override
            public void refreshSnapshotAfterOperations(
                    final long generation, final String feedback, final boolean successTone) {
                PluginMarketWindow.this.refreshSnapshotAfterOperations(generation, feedback, successTone);
            }

            @Override
            public boolean confirmRollback(
                    final String pluginName,
                    final String currentVersion,
                    final String targetVersion,
                    final List<String> brokenDependents) {
                return rollbackConfirmer.confirm(pluginName, currentVersion, targetVersion, brokenDependents);
            }

            @Override
            public boolean confirmPermissions(final CatalogPlugin plugin, final CatalogRelease release) {
                return permissionConfirmer.test(plugin, release);
            }

            @Override
            public boolean confirmDependencyInstall(final CatalogPlugin plugin, final InstallPlan plan) {
                return dependencyInstallConfirmer.test(plugin, plan);
            }

            @Override
            public CompletionStage<List<String>> checkRollbackDependents(
                    final String pluginId, final String targetVersion) {
                return rollbackDependentsChecker.apply(pluginId, targetVersion);
            }

            @Override
            public Optional<List<String>> selectBulkUpdatePluginIds(
                    final List<MarketOperationCoordinator.UpdateCandidate> candidates) {
                final List<BulkUpdatePreviewDialog.UpdateItem> previewItems = candidates.stream()
                        .map(item -> new BulkUpdatePreviewDialog.UpdateItem(
                                item.plugin(),
                                item.localized().name(),
                                item.installedVersion(),
                                item.release(),
                                MARKET_BASE_URL + item.plugin().slug()))
                        .toList();
                final Function<
                                List<BulkUpdatePreviewDialog.UpdateItem>,
                                Optional<List<BulkUpdatePreviewDialog.UpdateItem>>>
                        confirmer = bulkUpdatePreviewConfirmer != null
                                ? bulkUpdatePreviewConfirmer
                                : items -> BulkUpdatePreviewDialog.show(
                                        dialog,
                                        i18n,
                                        marketService,
                                        snapshot.catalog().catalogVersion(),
                                        currentLocale,
                                        items,
                                        PluginMarketWindow.this::openUrl);
                return confirmer
                        .apply(previewItems)
                        .map(list ->
                                list.stream().map(item -> item.plugin().id()).toList());
            }
        };
    }

    private MarketDetailPresenter.Host createDetailHost() {
        return new MarketDetailPresenter.Host() {
            @Override
            public void runOnEdt(final Runnable task) {
                CoreDialogs.onEdt(task);
            }

            @Override
            public MarketDetailPresenter.ThemePalette themePalette() {
                final boolean dark = ShellThemeTokens.isDark();
                return new MarketDetailPresenter.ThemePalette(
                        ShellThemeTokens.cardBackground(dark),
                        ShellThemeTokens.cardSubtleBackground(dark),
                        ShellThemeTokens.borderColor(dark),
                        ShellThemeTokens.mutedForeground(dark),
                        ShellThemeTokens.errorForeground(dark),
                        ShellThemeTokens.warningForeground(dark),
                        ShellThemeTokens.linkForeground(dark),
                        ShellThemeTokens.primaryActionBackground(dark),
                        ShellThemeTokens.primaryActionForeground(dark),
                        ShellThemeTokens.likeActiveBadge(dark).foreground(),
                        toBadgeColors(ShellThemeTokens.officialBadge(dark)),
                        toBadgeColors(ShellThemeTokens.thirdPartyBadge(dark)),
                        toBadgeColors(ShellThemeTokens.neutralBadge(dark)),
                        toBadgeColors(ShellThemeTokens.hotReloadSupportedBadge(dark)),
                        toBadgeColors(ShellThemeTokens.hotReloadRestartBadge(dark)));
            }

            @Override
            public Color statusForeground(final StatusType type) {
                return PluginMarketWindow.statusForeground(type, ShellThemeTokens.isDark());
            }

            @Override
            public String escapeHtml(final String text) {
                return ShellHtml.escape(text);
            }

            @Override
            public String renderMarkdownHtml(final JEditorPane pane, final String markdown) {
                return PluginMarketWindow.renderMarkdownHtml(pane, markdown);
            }

            @Override
            public String localizeCategory(final String slug) {
                return PluginMarketWindow.this.localizeCategory(slug);
            }

            @Override
            public String formatStatusText(final PluginMarketStatus status) {
                return PluginMarketWindow.this.formatStatusText(status);
            }

            @Override
            public String formatPythonGuidanceDetail(final PluginReleaseCompatibility.CompatibilityDetail detail) {
                return ShellResultLocalizer.formatPythonGuidanceDetail(i18n, detail);
            }

            @Override
            public int classifyPermissionRisk(final String permissionId) {
                return switch (PluginMarketReasonView.classifyRisk(permissionId)) {
                    case HIGH -> 2;
                    case MEDIUM -> 1;
                    default -> 0;
                };
            }

            @Override
            public JEditorPane createDetailPermissionsPane(
                    final CatalogRelease release, final String marketUrl, final Color background) {
                return PluginMarketReasonView.detailPermissions(
                        i18n, release, marketUrl, PluginMarketWindow.this::openUrl, background);
            }

            @Override
            public JEditorPane createTruncationNotice(final String marketUrl) {
                return PluginMarketReasonView.truncationNotice(i18n, marketUrl, PluginMarketWindow.this::openUrl);
            }

            @Override
            public boolean isPluginBusy(final String pluginId) {
                return operations.isBusy(pluginId);
            }

            @Override
            public boolean hasPluginSettings(final String pluginId) {
                return hasPluginSettings.test(pluginId);
            }

            @Override
            public void openPluginSettings(final String pluginId) {
                openPluginSettings.accept(dialog, pluginId);
            }

            @Override
            public void openUrl(final String url) {
                PluginMarketWindow.this.openUrl(url);
            }

            @Override
            public void refreshCatalog() {
                PluginMarketWindow.this.refreshCatalog(true);
            }

            @Override
            public void recheckPythonEnvironment() {
                PluginMarketWindow.this.recheckPythonEnvironment();
            }

            @Override
            public void startRollback(
                    final CatalogPlugin plugin,
                    final CatalogPluginLocalized loc,
                    final String installedVersion,
                    final CatalogRelease targetRel) {
                operations.startRollback(plugin, loc, installedVersion, targetRel);
            }

            @Override
            public void startInstallOrUpdate(
                    final CatalogPlugin plugin, final CatalogPluginLocalized loc, final CatalogRelease targetRel) {
                operations.startInstallOrUpdate(plugin, loc, targetRel);
            }

            @Override
            public void confirmAndUninstall(final CatalogPlugin plugin, final CatalogPluginLocalized loc) {
                PluginMarketWindow.this.confirmAndUninstall(plugin, loc);
            }

            @Override
            public void toggleEnabled(final CatalogPlugin plugin, final boolean nextEnabled) {
                runOperation(plugin, () -> marketService.setEnabled(plugin.id(), nextEnabled), null);
            }

            @Override
            public void refreshSelectedDetailIfMatches(final String pluginId) {
                if (selectedPlugin != null && selectedPlugin.id().equals(pluginId)) {
                    updateDetailPane(selectedPlugin);
                }
            }
        };
    }

    private static MarketDetailPresenter.BadgeColors toBadgeColors(final ShellThemeTokens.BadgeColors colors) {
        return new MarketDetailPresenter.BadgeColors(colors.background(), colors.foreground(), colors.border());
    }

    final class MarketTableModel extends MarketTableSupport.MarketTableModelBase {
        MarketTableModel() {
            super(
                    i18n,
                    currentLocale,
                    PluginMarketWindow.this::localizeCategory,
                    PluginMarketWindow.this::formatStatusText);
        }

        void setSnapshot(final MarketSnapshot value) {
            snapshot = value;
            updateRows(value);
        }
    }
}
