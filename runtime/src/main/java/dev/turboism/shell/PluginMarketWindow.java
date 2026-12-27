package dev.turboism.shell;

import dev.turboism.core.version.PluginVersion;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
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
import dev.turboism.pluginmanagement.PluginMetricsClient;
import dev.turboism.pluginmanagement.PluginMetricsClient.MetricCounts;
import dev.turboism.pluginmanagement.PluginReleaseCompatibility;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.ui.panel.WrapFlowLayout;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;

/**
 * In-app Plugin Market window for browsing the signed Plugin Directory catalog,
 * checking compatibility, viewing READMEs, and performing verified installs and updates.
 */
final class PluginMarketWindow {

    private static final String MARKET_BASE_URL = TurboismEndpoints.PLUGIN_MARKET_ITEM_PREFIX;
    private static final String CATEGORY_KEY_PREFIX = "plugin.category.";
    private static final int TOP_FILTER_HGAP = 8;
    private static final int TOP_FILTER_VGAP = 6;
    private static final int DETAIL_META_HGAP = 6;
    private static final int DETAIL_META_VGAP = 4;
    private static final int DETAIL_ACTIONS_HGAP = 6;
    private static final int LIKE_ICON_SIZE = 12;
    private static final int MAX_OPERATION_QUEUE_SIZE = 64;
    private static final int MAX_README_CACHE_SIZE = 32;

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
    private CatalogPlugin selectedPlugin;
    private MarketSnapshot snapshot;
    private boolean catalogLoading;
    private boolean catalogLoadFailed;
    private String catalogLoadErrorDetail;
    private long refreshGeneration;
    private long detailGeneration;
    private long windowGeneration;
    private CompletableFuture<?> pendingReadme;
    private DownloadControl currentDownload;
    private String pendingDeepLinkTarget;
    private long pendingDeepLinkGeneration = -1L;
    private DeepLinkConfirmation activeDeepLinkConfirmation;
    private BiPredicate<CatalogPlugin, CatalogRelease> permissionConfirmer;
    private BiPredicate<CatalogPlugin, InstallPlan> dependencyInstallConfirmer;
    private RollbackConfirmer rollbackConfirmer;
    private BiFunction<String, String, CompletionStage<List<String>>> rollbackDependentsChecker;
    private final Map<String, PluginOperationPhase> operationPhases = new HashMap<>();
    private final Deque<QueuedOperation> operationQueue = new ArrayDeque<>();
    private QueuedOperation currentOperation;
    private BulkBatchState activeBulkBatch;
    private final Map<String, String> selectedVersionByPlugin = new HashMap<>();
    private final Set<String> expandedOfficialPermissions = new HashSet<>();
    private final Map<String, MetricCounts> metricsById = new HashMap<>();
    private final Set<String> likedPluginIds = new HashSet<>();
    private final Set<String> togglingLikes = new HashSet<>();
    private final Map<ReadmeCacheKey, String> readmeMarkdownCache =
            new LinkedHashMap<>(MAX_README_CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(final Map.Entry<ReadmeCacheKey, String> eldest) {
                    return size() > MAX_README_CACHE_SIZE;
                }
            };
    private ReadmeCacheKey displayedReadmeKey;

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

    /** Returns the current operation lifecycle phase for the given plugin ID. */
    PluginOperationPhase operationPhase(final String pluginId) {
        return operationPhases.getOrDefault(pluginId, PluginOperationPhase.IDLE);
    }

    private boolean isPluginBusy(final String pluginId) {
        return operationPhase(pluginId) != PluginOperationPhase.IDLE;
    }

    private void setOperationPhase(final String pluginId, final PluginOperationPhase phase) {
        if (phase == null || phase == PluginOperationPhase.IDLE) {
            operationPhases.remove(pluginId);
        } else {
            operationPhases.put(pluginId, phase);
        }
    }

    /** Reports whether a non-blocking deep-link confirmation banner is currently active. */
    boolean hasActiveDeepLinkConfirmation() {
        return activeDeepLinkConfirmation != null;
    }

    /** Returns the plugin ID of the active deep-link confirmation banner, or {@code null} if none. */
    String activeDeepLinkConfirmationPluginId() {
        return activeDeepLinkConfirmation != null
                ? activeDeepLinkConfirmation.plugin().id()
                : null;
    }

    /** Confirms the active deep-link banner and enqueues the requested install or update. */
    boolean confirmActiveDeepLink() {
        final DeepLinkConfirmation confirmation = activeDeepLinkConfirmation;
        if (confirmation == null || isPluginBusy(confirmation.plugin().id())) {
            return false;
        }
        activeDeepLinkConfirmation = null;
        startPlannedInstallOrUpdate(confirmation.plugin(), confirmation.localized(), confirmation.release(), true);
        return true;
    }

    /** Dismisses the active deep-link banner without starting any download or installation. */
    void cancelActiveDeepLink() {
        if (activeDeepLinkConfirmation == null) {
            return;
        }
        activeDeepLinkConfirmation = null;
        if (selectedPlugin != null && detailContainer != null) {
            updateDetailPane(selectedPlugin);
        }
    }

    private void clearDeepLinkState() {
        pendingDeepLinkTarget = null;
        pendingDeepLinkGeneration = -1L;
        activeDeepLinkConfirmation = null;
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

    /**
     * Opens or focuses the Plugin Market window for a validated {@code turboism://plugin/<id>} deep
     * link, refreshes the verified catalog, selects the plugin by {@code id} or {@code slug}, and
     * prompts confirmation before installing or updating.
     */
    void openForDeepLink(final String pluginIdOrSlug) {
        final String validated = ProtocolDeepLink.isValidPluginId(pluginIdOrSlug)
                ? pluginIdOrSlug
                : ProtocolDeepLink.parsePluginId(pluginIdOrSlug).orElse(null);
        CoreDialogs.onEdt(() -> {
            if (dialog == null) {
                dialog = createDialog();
                CoreDialogs.show(dialog);
            } else {
                dialog.setVisible(true);
                dialog.toFront();
                dialog.requestFocus();
            }
            if (validated == null) {
                clearDeepLinkState();
                if (actionFeedback != null) {
                    actionFeedback.showError(i18n.text("market.deeplink.invalid"), null);
                }
                return;
            }
            refreshCatalog(false, validated);
        });
    }

    void close() {
        CoreDialogs.onEdt(() -> {
            refreshGeneration++;
            detailGeneration++;
            windowGeneration++;
            clearDeepLinkState();
            operationPhases.clear();
            displayedReadmeKey = null;
            readmeMarkdownCache.clear();
            if (pendingReadme != null) pendingReadme.cancel(false);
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
        win.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent event) {
                clearDeepLinkState();
            }
        });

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
        table.getColumnModel().getColumn(6).setCellRenderer(new StatusCellRenderer());

        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                final int viewRow = table.getSelectedRow();
                if (viewRow >= 0) {
                    final int modelRow = table.convertRowIndexToModel(viewRow);
                    selectedPlugin = tableModel.getPlugin(modelRow);
                    if (activeDeepLinkConfirmation != null
                            && (selectedPlugin == null
                                    || !selectedPlugin
                                            .id()
                                            .equals(activeDeepLinkConfirmation
                                                    .plugin()
                                                    .id()))) {
                        activeDeepLinkConfirmation = null;
                    }
                    updateDetailPane(selectedPlugin);
                } else {
                    selectedPlugin = null;
                    activeDeepLinkConfirmation = null;
                    updateDetailPane(null);
                }
            }
        });

        // Unified Top Filter Bar
        final JPanel topFilter = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, TOP_FILTER_HGAP, TOP_FILTER_VGAP));
        topFilter.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));

        searchField = new JTextField(16);
        searchField.setToolTipText(i18n.text("market.search"));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                applyFilters();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                applyFilters();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                applyFilters();
            }
        });

        final JPanel statusSegments = createStatusSegmentControl();

        categoryCombo = new JComboBox<>(new CategoryOption[] {CategoryOption.all(i18n.text("market.state.all"))});
        categoryCombo.addActionListener(e -> applyFilters());

        tagCombo = new JComboBox<>(new String[] {i18n.text("market.state.all")});
        tagCombo.addActionListener(e -> applyFilters());

        authorCombo = new JComboBox<>(new String[] {i18n.text("market.state.all")});
        authorCombo.addActionListener(e -> applyFilters());

        runtimeCombo = new JComboBox<>(new String[] {
            i18n.text("plugins.runtime.all"), i18n.text("plugins.runtime.java"), i18n.text("plugins.runtime.python")
        });
        runtimeCombo.addActionListener(e -> applyFilters());

        final JButton refreshBtn = new JButton(i18n.text("common.refresh"));
        refreshBtn.addActionListener(e -> refreshCatalog(true));

        updateAllBtn = new JButton(i18n.text("market.action.update-all"));
        updateAllBtn.setName("market.action.update-all");
        updateAllBtn.setEnabled(false);
        updateAllBtn.addActionListener(e -> startUpdateAll());

        topFilter.add(new JLabel(i18n.text("market.search")));
        topFilter.add(searchField);
        topFilter.add(statusSegments);
        topFilter.add(new JLabel(i18n.text("market.filter.category")));
        topFilter.add(categoryCombo);
        topFilter.add(new JLabel(i18n.text("market.filter.tag")));
        topFilter.add(tagCombo);
        topFilter.add(new JLabel(i18n.text("market.filter.author")));
        topFilter.add(authorCombo);
        topFilter.add(new JLabel(i18n.text("market.filter.runtime")));
        topFilter.add(runtimeCombo);
        topFilter.add(updateAllBtn);
        topFilter.add(refreshBtn);

        // Center Split Pane
        final JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(560, 480));
        tableEmptyState = new TableEmptyState(tableScroll);

        detailContainer = new JPanel(new BorderLayout());
        detailContainer.setPreferredSize(new Dimension(460, 480));

        readmePane = new JEditorPane("text/html", "");
        readmePane.setEditable(false);
        readmePane.setCaretPosition(0);
        readmePane.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                final String target = event.getURL() != null ? event.getURL().toExternalForm() : event.getDescription();
                if (target != null && !target.isBlank()) {
                    openUrl(target);
                }
            }
        });

        final JPanel catalogHeader = new JPanel(new BorderLayout(8, 0));
        catalogHeader.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor()));
        catalogHeader.add(pluginStatsLabel, BorderLayout.WEST);
        catalogHeader.add(clearFiltersBtn, BorderLayout.EAST);

        final JPanel catalogPanel = new JPanel(new BorderLayout());
        catalogPanel.add(catalogHeader, BorderLayout.NORTH);
        catalogPanel.add(tableEmptyState, BorderLayout.CENTER);

        final JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalogPanel, detailContainer);
        splitPane.setDividerLocation(560);

        // Bottom ActionFeedback Footer Bar
        actionFeedback = new ActionFeedback(i18n);

        win.add(topFilter, BorderLayout.NORTH);
        win.add(splitPane, BorderLayout.CENTER);
        win.add(actionFeedback, BorderLayout.SOUTH);
        updateDetailPane(null);
        return win;
    }

    private JPanel createStatusSegmentControl() {
        final JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        strip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ShellThemeTokens.borderColor(), 1),
                BorderFactory.createEmptyBorder(2, 2, 2, 2)));

        statusAllBtn = createStatusButton(i18n.text("market.state.all"), StatusFilter.ALL, true);
        statusInstalledBtn = createStatusButton(i18n.text("market.state.installed"), StatusFilter.INSTALLED, false);
        statusUpdatesBtn =
                createStatusButton(i18n.text("market.state.update-available"), StatusFilter.UPDATE_AVAILABLE, false);
        statusNotInstalledBtn =
                createStatusButton(i18n.text("market.state.not-installed"), StatusFilter.NOT_INSTALLED, false);

        final ButtonGroup group = new ButtonGroup();
        group.add(statusAllBtn);
        group.add(statusInstalledBtn);
        group.add(statusUpdatesBtn);
        group.add(statusNotInstalledBtn);

        strip.add(statusAllBtn);
        strip.add(statusInstalledBtn);
        strip.add(statusUpdatesBtn);
        strip.add(statusNotInstalledBtn);
        refreshStatusSegmentStyles();
        return strip;
    }

    private JToggleButton createStatusButton(final String label, final StatusFilter value, final boolean selected) {
        final JToggleButton button = new JToggleButton(label, selected);
        button.setFocusPainted(false);
        button.setMargin(new Insets(2, 8, 2, 8));
        button.addActionListener(ignored -> setStatusFilter(value));
        return button;
    }

    void setStatusFilter(final StatusFilter next) {
        statusFilter = next != null ? next : StatusFilter.ALL;
        if (statusAllBtn != null) {
            statusAllBtn.setSelected(statusFilter == StatusFilter.ALL);
            statusInstalledBtn.setSelected(statusFilter == StatusFilter.INSTALLED);
            statusUpdatesBtn.setSelected(statusFilter == StatusFilter.UPDATE_AVAILABLE);
            statusNotInstalledBtn.setSelected(statusFilter == StatusFilter.NOT_INSTALLED);
            refreshStatusSegmentStyles();
        }
        applyFilters();
    }

    private void refreshStatusSegmentStyles() {
        final boolean dark = ShellThemeTokens.isDark();
        final ShellThemeTokens.BadgeColors active = ShellThemeTokens.segmentActiveBadge(dark);
        final Color defaultBg = UIManager.getColor("Button.background");
        final Color defaultFg = UIManager.getColor("Button.foreground");
        for (final JToggleButton btn :
                new JToggleButton[] {statusAllBtn, statusInstalledBtn, statusUpdatesBtn, statusNotInstalledBtn}) {
            if (btn == null) continue;
            if (btn.isSelected()) {
                btn.setBackground(active.background());
                btn.setForeground(active.foreground());
            } else {
                btn.setBackground(defaultBg);
                btn.setForeground(defaultFg);
            }
        }
    }

    private void refreshCatalog(final boolean forceNetwork) {
        refreshCatalog(forceNetwork, null);
    }

    private void refreshCatalog(final boolean forceNetwork, final String deepLinkTarget) {
        final long generation = ++refreshGeneration;
        if (deepLinkTarget != null) {
            pendingDeepLinkTarget = deepLinkTarget;
            pendingDeepLinkGeneration = generation;
            activeDeepLinkConfirmation = null;
        } else {
            clearDeepLinkState();
        }
        catalogLoading = true;
        catalogLoadFailed = false;
        catalogLoadErrorDetail = null;
        if (snapshot == null && detailContainer != null) {
            updateDetailPane(null);
        }
        if (actionFeedback != null) {
            actionFeedback.showBusy(i18n.text("market.status.loading"));
        }
        refreshMetrics(generation);
        marketService
                .loadSnapshot(forceNetwork)
                .thenAccept(value -> CoreDialogs.onEdt(() -> {
                    if (generation == refreshGeneration) applySnapshot(value, " ", false, generation);
                }))
                .exceptionally(err -> {
                    CoreDialogs.onEdt(() -> {
                        if (generation == pendingDeepLinkGeneration) {
                            pendingDeepLinkTarget = null;
                            pendingDeepLinkGeneration = -1L;
                        }
                        if (generation != refreshGeneration) return;
                        clearDeepLinkState();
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
        applySnapshot(value, feedback, successTone, refreshGeneration);
    }

    private void applySnapshot(
            final MarketSnapshot value, final String feedback, final boolean successTone, final long generation) {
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
        if (pendingDeepLinkTarget != null
                && (pendingDeepLinkGeneration < 0L || pendingDeepLinkGeneration == generation)) {
            final String target = pendingDeepLinkTarget;
            pendingDeepLinkTarget = null;
            pendingDeepLinkGeneration = -1L;
            handleDeepLinkSelection(value, target);
            return;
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

    private void handleDeepLinkSelection(final MarketSnapshot value, final String target) {
        final CatalogPlugin matched =
                value.catalog().findPluginByIdOrSlug(target).orElse(null);
        if (matched == null) {
            activeDeepLinkConfirmation = null;
            if (table.getRowCount() > 0) {
                table.setRowSelectionInterval(0, 0);
            } else {
                selectedPlugin = null;
                updateDetailPane(null);
            }
            if (actionFeedback != null) {
                actionFeedback.showError(i18n.format("market.deeplink.not-found", target), null);
            }
            return;
        }
        final PluginMarketStatus status = value.statuses().get(matched.id());
        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(matched, currentLocale);
        if (status != null
                && (status.type() == StatusType.NOT_INSTALLED || status.type() == StatusType.UPDATE_AVAILABLE)) {
            final CatalogRelease targetRel =
                    status.targetRelease().orElse(matched.releases().get(0));
            selectedVersionByPlugin.put(matched.id(), targetRel.version());
            activeDeepLinkConfirmation =
                    new DeepLinkConfirmation(matched, loc, targetRel, status.type() == StatusType.UPDATE_AVAILABLE);
        } else {
            activeDeepLinkConfirmation = null;
        }
        clearFilters();
        int matchedViewRow = -1;
        for (int row = 0; row < table.getRowCount(); row++) {
            if (matched.id()
                    .equals(tableModel
                            .getPlugin(table.convertRowIndexToModel(row))
                            .id())) {
                matchedViewRow = row;
                break;
            }
        }
        if (matchedViewRow >= 0 && table.getSelectedRow() != matchedViewRow) {
            table.setRowSelectionInterval(matchedViewRow, matchedViewRow);
            table.scrollRectToVisible(table.getCellRect(matchedViewRow, 0, true));
        } else {
            if (matchedViewRow >= 0) {
                table.scrollRectToVisible(table.getCellRect(matchedViewRow, 0, true));
            }
            selectedPlugin = matched;
            updateDetailPane(matched);
        }
        if (dialog != null) {
            dialog.toFront();
            dialog.requestFocus();
        }
        if (status == null) {
            return;
        }
        if (status.type() == StatusType.INSTALLED) {
            if (actionFeedback != null) {
                actionFeedback.showIdle(i18n.format("market.deeplink.already-installed", loc.name()));
            }
        } else if (status.type() != StatusType.NOT_INSTALLED && status.type() != StatusType.UPDATE_AVAILABLE) {
            if (actionFeedback != null) {
                actionFeedback.showError(
                        i18n.format("market.deeplink.unavailable", loc.name(), formatStatusText(status)), null);
            }
        }
    }

    private void runOperation(
            final CatalogPlugin plugin,
            final Supplier<CompletionStage<OperationResult>> action,
            final Runnable onRetry) {
        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        enqueueOperation(new QueuedOperation(plugin.id(), loc.name(), null, action, onRetry, false, null));
    }

    private void enqueueOperation(final QueuedOperation operation) {
        final PluginOperationPhase phase = operationPhase(operation.pluginId());
        if (phase == PluginOperationPhase.QUEUED || phase == PluginOperationPhase.RUNNING) {
            return;
        }
        if (operationQueue.size() >= MAX_OPERATION_QUEUE_SIZE) {
            if (actionFeedback != null) {
                actionFeedback.showError(i18n.text("market.bulk.queue-full"), null);
            }
            return;
        }
        setOperationPhase(operation.pluginId(), PluginOperationPhase.QUEUED);
        operationQueue.addLast(operation);
        updateUpdateAllButton();
        if (selectedPlugin != null && selectedPlugin.id().equals(operation.pluginId())) {
            updateDetailPane(selectedPlugin);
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
            updateUpdateAllButton();
            return;
        }
        currentOperation = next;
        currentDownload = next.downloadControl();
        setOperationPhase(next.pluginId(), PluginOperationPhase.RUNNING);
        final long generation = ++refreshGeneration;
        final long window = windowGeneration;
        final BulkBatchState batch = next.batch() != null ? next.batch() : (next.bulkItem() ? activeBulkBatch : null);
        final Runnable cancelAction = next.downloadControl() != null || !operationQueue.isEmpty() || batch != null
                ? this::cancelActiveAndPendingOperations
                : null;
        if (actionFeedback != null) {
            if (batch != null) {
                final int index = batch.completed + 1;
                final String progressKey =
                        batch.abortOnFailure ? "market.dependencies.progress" : "market.bulk.progress";
                actionFeedback.showBusy(i18n.format(progressKey, index, batch.total, next.displayName()), cancelAction);
            } else if (next.downloadControl() != null) {
                actionFeedback.showBusy(i18n.format("market.status.installing", next.displayName()), cancelAction);
            }
        }
        updateUpdateAllButton();
        if (selectedPlugin != null && selectedPlugin.id().equals(next.pluginId())) {
            updateDetailPane(selectedPlugin);
        }
        try {
            next.action()
                    .get()
                    .whenComplete((result, failure) ->
                            CoreDialogs.onEdt(() -> onOperationCompleted(next, result, failure, generation, window)));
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
        setOperationPhase(completed.pluginId(), PluginOperationPhase.IDLE);
        if (Objects.equals(currentOperation, completed)) {
            currentOperation = null;
        }
        if (currentDownload == completed.downloadControl()) {
            currentDownload = null;
        }
        if (window != windowGeneration) {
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
                if (UpdateFailureFormatter.isPendingReviewOrRecovery(failure)) {
                    batch.pendingRecoveryBlocked = true;
                }
            } else if (ShellResultLocalizer.isCancellation(result)) {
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
                if (result != null
                        && UpdateFailureFormatter.isPendingReviewOrRecovery(result.code(), result.message())) {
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
            if (actionFeedback != null) {
                if (allSucceeded) {
                    actionFeedback.showSuccess(summary);
                } else if (batch.pendingRecoveryBlocked && openPluginManagement != null) {
                    actionFeedback.showError(
                            summary + " " + i18n.text("updates.error.pending_recovery_required"),
                            null,
                            i18n.text("updates.plugins.open-management"),
                            openPluginManagement);
                } else {
                    actionFeedback.showError(summary, null);
                }
            }
            updateUpdateAllButton();
            updateDetailPane(selectedPlugin);
            if (!operationQueue.isEmpty()) {
                drainNextOperation();
                return;
            }
            if (batch.succeeded > 0 && snapshot != null) {
                refreshSnapshotAfterOperations(generation, summary, allSucceeded);
            }
            return;
        }

        if (!operationQueue.isEmpty()) {
            drainNextOperation();
            return;
        }
        if (generation != refreshGeneration) {
            updateUpdateAllButton();
            if (selectedPlugin != null && selectedPlugin.id().equals(completed.pluginId())) {
                updateDetailPane(selectedPlugin);
            }
            return;
        }
        if (failure != null) {
            if (actionFeedback != null) {
                if (UpdateFailureFormatter.isPendingReviewOrRecovery(failure) && openPluginManagement != null) {
                    final String reason = UpdateFailureFormatter.format(i18n, failure);
                    actionFeedback.showError(
                            i18n.format("market.status.install-failed", reason),
                            null,
                            i18n.text("updates.plugins.open-management"),
                            openPluginManagement);
                } else {
                    actionFeedback.showFailure("market.status.install-failed", failure, completed.onRetry());
                }
            }
            updateUpdateAllButton();
            updateDetailPane(selectedPlugin);
            return;
        }
        handleOperationResult(result, completed.onRetry());
        updateUpdateAllButton();
        updateDetailPane(selectedPlugin);
        if (result != null && result.accepted() && snapshot != null) {
            final String feedback = actionFeedback != null ? actionFeedback.statusText() : " ";
            refreshSnapshotAfterOperations(generation, feedback, true);
        }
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

    private void cancelActiveAndPendingOperations() {
        final int pendingCancelled = cancelPendingOperationsOnly();
        if (activeBulkBatch != null && pendingCancelled > 0) {
            activeBulkBatch.cancelled += pendingCancelled;
        }
        final DownloadControl active = currentDownload;
        if (active != null) {
            final boolean cancelled = active.cancel();
            if (actionFeedback != null) {
                actionFeedback.setCancelEnabled(false);
                actionFeedback.showBusy(i18n.text(cancelled ? "market.status.cancelling" : "market.status.applying"));
            }
        }
        updateUpdateAllButton();
    }

    void cancelAllQueuedOperations() {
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
            setOperationPhase(pending.pluginId(), PluginOperationPhase.IDLE);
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
                setOperationPhase(pending.pluginId(), PluginOperationPhase.IDLE);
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

    int queuedOperationCount() {
        return operationQueue.size();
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

    private void updateUpdateAllButton() {
        if (updateAllBtn == null) {
            return;
        }
        final int updateCount = countAvailableUpdates();
        if (updateCount > 0) {
            updateAllBtn.setText(i18n.format("market.action.update-all.count", updateCount));
        } else {
            updateAllBtn.setText(i18n.text("market.action.update-all"));
        }
        updateAllBtn.setEnabled(updateCount > 0 && activeBulkBatch == null);
    }

    private int countAvailableUpdates() {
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

    void startUpdateAll() {
        if (snapshot == null || activeBulkBatch != null) {
            return;
        }
        final List<UpdateCandidate> updates = new ArrayList<>();
        for (CatalogPlugin plugin : snapshot.catalog().plugins()) {
            final PluginMarketStatus st = snapshot.statuses().get(plugin.id());
            if (st != null
                    && st.type() == StatusType.UPDATE_AVAILABLE
                    && st.targetRelease().isPresent()
                    && !isPluginBusy(plugin.id())) {
                final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
                updates.add(new UpdateCandidate(plugin, loc, st.targetRelease().get()));
            }
        }
        if (updates.isEmpty()) {
            if (actionFeedback != null) {
                actionFeedback.showIdle(i18n.text("market.bulk.no-updates"));
            }
            return;
        }
        final List<PluginMarketReasonView.BulkPermissionItem> permissionItems = updates.stream()
                .filter(item -> !item.plugin().isOfficial()
                        && !item.release().permissions().isEmpty())
                .map(item -> new PluginMarketReasonView.BulkPermissionItem(
                        item.localized().name(),
                        item.release().version(),
                        item.release(),
                        MARKET_BASE_URL + item.plugin().slug()))
                .toList();
        if (!permissionItems.isEmpty() && !confirmBulkPermissions(permissionItems)) {
            return;
        }
        final int cappedCount = Math.min(updates.size(), MAX_OPERATION_QUEUE_SIZE - operationQueue.size());
        if (cappedCount <= 0) {
            if (actionFeedback != null) {
                actionFeedback.showError(i18n.text("market.bulk.queue-full"), null);
            }
            return;
        }
        final BulkBatchState bulkBatch = new BulkBatchState(cappedCount, false, null);
        activeBulkBatch = bulkBatch;
        for (int i = 0; i < cappedCount; i++) {
            final UpdateCandidate item = updates.get(i);
            enqueueInstallOrUpdate(item.plugin(), item.localized(), item.release(), false, true, bulkBatch);
        }
    }

    private void populateFilterDropdowns(final PluginCatalog catalog) {
        final Set<String> categories = new HashSet<>();
        final Set<String> tags = new HashSet<>();
        final Set<String> authors = new HashSet<>();

        for (CatalogPlugin p : catalog.plugins()) {
            authors.add(p.author());
            for (CatalogRelease r : p.releases()) {
                categories.add(r.category());
                tags.addAll(r.tags());
            }
        }

        final String allText = i18n.text("market.state.all");
        updateCategoryCombo(categories, allText);
        updateCombo(tagCombo, tags, allText);
        updateCombo(authorCombo, authors, allText);
        if (dialog != null) {
            dialog.getContentPane().revalidate();
            dialog.getContentPane().repaint();
        }
    }

    private void updateCategoryCombo(final Set<String> categorySlugs, final String allText) {
        final CategoryOption selected = (CategoryOption) categoryCombo.getSelectedItem();
        final String selectedSlug = selected != null ? selected.slug() : null;
        final List<CategoryOption> options = new ArrayList<>();
        for (final String slug : categorySlugs) {
            options.add(new CategoryOption(slug, localizeCategory(slug)));
        }
        options.sort(Comparator.comparing(CategoryOption::label, String.CASE_INSENSITIVE_ORDER));
        options.add(0, CategoryOption.all(allText));
        categoryCombo.setModel(new DefaultComboBoxModel<>(options.toArray(CategoryOption[]::new)));
        if (selectedSlug != null) {
            for (final CategoryOption option : options) {
                if (selectedSlug.equals(option.slug())) {
                    categoryCombo.setSelectedItem(option);
                    return;
                }
            }
        }
        categoryCombo.setSelectedIndex(0);
    }

    private static void updateCombo(final JComboBox<String> combo, final Set<String> items, final String allText) {
        final String selected = (String) combo.getSelectedItem();
        final List<String> sorted = new ArrayList<>(items);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);
        sorted.add(0, allText);
        combo.setModel(new DefaultComboBoxModel<>(sorted.toArray(String[]::new)));
        if (selected != null && sorted.contains(selected)) {
            combo.setSelectedItem(selected);
        } else {
            combo.setSelectedIndex(0);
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
        final String search = searchField.getText().trim().toLowerCase(currentLocale);
        final CategoryOption selCategory = (CategoryOption) categoryCombo.getSelectedItem();
        final String selTag = (String) tagCombo.getSelectedItem();
        final String selAuthor = (String) authorCombo.getSelectedItem();
        final int runtimeIdx = runtimeCombo != null ? runtimeCombo.getSelectedIndex() : 0;
        final String allText = i18n.text("market.state.all");

        sorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends MarketTableModel, ? extends Integer> entry) {
                final CatalogPlugin plugin = tableModel.getPlugin(entry.getIdentifier());
                final PluginMarketStatus status = tableModel.getStatus(entry.getIdentifier());

                final boolean isInstalled = status.installedVersion().isPresent()
                        || status.type() == StatusType.INSTALLED
                        || status.type() == StatusType.UPDATE_AVAILABLE
                        || status.type() == StatusType.LOAD_FAILED;

                if (statusFilter == StatusFilter.INSTALLED && !isInstalled) {
                    return false;
                }
                if (statusFilter == StatusFilter.UPDATE_AVAILABLE && status.type() != StatusType.UPDATE_AVAILABLE) {
                    return false;
                }
                if (statusFilter == StatusFilter.NOT_INSTALLED && isInstalled) {
                    return false;
                }
                if (runtimeIdx > 0) {
                    final boolean isPython = status.targetRelease()
                            .map(CatalogRelease::isPython)
                            .orElseGet(() -> plugin.releases()
                                    .get(plugin.releases().size() - 1)
                                    .isPython());
                    if (runtimeIdx == 1 && isPython) {
                        return false;
                    }
                    if (runtimeIdx == 2 && !isPython) {
                        return false;
                    }
                }
                if (selAuthor != null
                        && !allText.equals(selAuthor)
                        && !plugin.author().equals(selAuthor)) {
                    return false;
                }
                if (selCategory != null && selCategory.slug() != null) {
                    final boolean catMatches = plugin.releases().stream()
                            .anyMatch(r -> r.category().equals(selCategory.slug()));
                    if (!catMatches) return false;
                }
                if (selTag != null && !allText.equals(selTag)) {
                    final boolean tagMatches =
                            plugin.releases().stream().anyMatch(r -> r.tags().contains(selTag));
                    if (!tagMatches) return false;
                }
                if (!search.isEmpty()) {
                    final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
                    final String haystack = (plugin.id() + " " + plugin.slug() + " " + loc.name() + " "
                                    + loc.summary() + " " + plugin.author() + " "
                                    + String.join(" ", plugin.releases().get(0).tags()))
                            .toLowerCase(currentLocale);
                    if (!haystack.contains(search)) {
                        return false;
                    }
                }
                return true;
            }
        });
        updateStatsLabel();
        updateTableEmptyState();
        if (selectedPlugin == null && detailContainer != null) {
            updateDetailPane(null);
        }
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
                        .filter(p -> !dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID.equals(p.id()))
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

    private JComponent createDetailEmptyView(final DetailEmptyState state) {
        final boolean dark = ShellThemeTokens.isDark();
        if (state == DetailEmptyState.LOAD_FAILED) {
            final JPanel stack = new JPanel();
            stack.setOpaque(false);
            stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
            stack.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

            final JLabel title = new JLabel(i18n.text("market.status.error"), SwingConstants.CENTER);
            title.setName("market.detail.empty-state");
            title.setAlignmentX(Component.CENTER_ALIGNMENT);
            title.setFont(title.getFont().deriveFont(Font.BOLD, 13f));
            title.setForeground(ShellThemeTokens.errorForeground(dark));
            stack.add(title);

            if (catalogLoadErrorDetail != null && !catalogLoadErrorDetail.isBlank()) {
                stack.add(Box.createVerticalStrut(6));
                final JLabel detail = new JLabel(
                        "<html><div style='text-align:center;width:320px;'>"
                                + ShellHtml.escape(catalogLoadErrorDetail)
                                + "</div></html>",
                        SwingConstants.CENTER);
                detail.setAlignmentX(Component.CENTER_ALIGNMENT);
                detail.setForeground(ShellThemeTokens.mutedForeground(dark));
                stack.add(detail);
            }

            stack.add(Box.createVerticalStrut(12));
            final JButton retryBtn = new JButton(i18n.text("updates.install.retry"));
            retryBtn.setName("market.detail.retry");
            retryBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
            retryBtn.addActionListener(ignored -> refreshCatalog(true));
            stack.add(retryBtn);

            final JPanel centered = new JPanel(new GridBagLayout());
            centered.setOpaque(false);
            centered.add(stack, new GridBagConstraints());
            return centered;
        }
        final String key =
                switch (state) {
                    case LOADING -> "market.status.loading";
                    case NO_SELECTION -> "market.status.select-plugin";
                    case FILTER_EMPTY -> "market.status.empty";
                    case LOAD_FAILED -> "market.status.error";
                };
        final JLabel empty = new JLabel(i18n.text(key), SwingConstants.CENTER);
        empty.setName("market.detail.empty-state");
        empty.setForeground(ShellThemeTokens.mutedForeground(dark));
        empty.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));
        return empty;
    }

    private void updateDetailPane(final CatalogPlugin plugin) {
        selectedPlugin = plugin;
        final long generation = ++detailGeneration;
        if (pendingReadme != null) pendingReadme.cancel(false);
        detailContainer.removeAll();
        if (plugin == null) {
            displayedReadmeKey = null;
            detailContainer.add(createDetailEmptyView(resolveDetailEmptyState()), BorderLayout.CENTER);
            detailContainer.revalidate();
            detailContainer.repaint();
            return;
        }

        final boolean dark = ShellThemeTokens.isDark();
        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        final PluginMarketStatus status = snapshot.statuses().get(plugin.id());
        final List<CatalogRelease> compatibleReleases = status.compatibleReleases();
        final CatalogRelease targetRel = resolveSelectedRelease(plugin, status);
        final MetricCounts counts = metricsById.getOrDefault(plugin.id(), MetricCounts.ZERO);

        // Elevated Header Card
        final JPanel headerCard = new JPanel();
        headerCard.setLayout(new BoxLayout(headerCard, BoxLayout.Y_AXIS));
        headerCard.setBackground(ShellThemeTokens.cardBackground(dark));
        headerCard.setOpaque(true);
        headerCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor(dark)),
                BorderFactory.createEmptyBorder(12, 14, 12, 14)));

        final JPanel titleRow = new JPanel(new BorderLayout(8, 0));
        titleRow.setOpaque(false);

        final JLabel nameLabel = new JLabel(loc.name());
        nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 17f));
        titleRow.add(nameLabel, BorderLayout.CENTER);

        final JPanel actions = createWrapRowPanel(DETAIL_ACTIONS_HGAP, DETAIL_META_VGAP);

        final JButton installOrUpdateBtn = new JButton();
        installOrUpdateBtn.setName("market.action.primary");
        final JButton uninstallBtn = new JButton(i18n.text("market.action.uninstall"));
        final JButton toggleBtn = new JButton();

        final boolean isInstalled = status.type() == StatusType.INSTALLED
                || status.type() == StatusType.UPDATE_AVAILABLE
                || status.type() == StatusType.LOAD_FAILED;
        final boolean pluginBusy = isPluginBusy(plugin.id());

        int versionCompare = 0;
        boolean hasComparableInstalled = false;
        if (status.installedVersion().isPresent()) {
            try {
                versionCompare = PluginVersion.parse(targetRel.version())
                        .compareTo(PluginVersion.parse(status.installedVersion().get()));
                hasComparableInstalled = true;
            } catch (IllegalArgumentException ignored) {
                hasComparableInstalled = false;
            }
        }
        final boolean isRollback = hasComparableInstalled && versionCompare < 0;

        if (status.type() == StatusType.INCOMPATIBLE || compatibleReleases.isEmpty()) {
            installOrUpdateBtn.setText(i18n.text("market.action.install"));
            installOrUpdateBtn.setEnabled(false);
        } else if (!isInstalled || status.installedVersion().isEmpty()) {
            installOrUpdateBtn.setText(i18n.text("market.action.install"));
            installOrUpdateBtn.setEnabled(true);
        } else if (versionCompare > 0) {
            installOrUpdateBtn.setText(i18n.text("market.action.update"));
            installOrUpdateBtn.setEnabled(true);
        } else if (isRollback) {
            installOrUpdateBtn.setText(i18n.text("market.action.rollback"));
            installOrUpdateBtn.setEnabled(true);
        } else {
            installOrUpdateBtn.setText(i18n.text("market.state.installed"));
            installOrUpdateBtn.setEnabled(false);
        }
        if (installOrUpdateBtn.isEnabled()) {
            installOrUpdateBtn.setBackground(ShellThemeTokens.primaryActionBackground(dark));
            installOrUpdateBtn.setForeground(ShellThemeTokens.primaryActionForeground(dark));
        }

        if (isInstalled) {
            final boolean canUninstall =
                    !dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID.equals(plugin.id());
            uninstallBtn.setEnabled(canUninstall);
            uninstallBtn.setForeground(ShellThemeTokens.errorForeground(dark));

            final CorePluginManagement.PluginInfo info = snapshot.installed().stream()
                    .filter(p -> p.id().equals(plugin.id()))
                    .findFirst()
                    .orElse(null);
            final boolean enabled = info == null || "ENABLED".equals(info.desiredState());
            toggleBtn.setText(enabled ? i18n.text("market.action.disable") : i18n.text("market.action.enable"));
            toggleBtn.setEnabled(true);
            toggleBtn.addActionListener(
                    e -> runOperation(plugin, () -> marketService.setEnabled(plugin.id(), !enabled), null));
        } else {
            uninstallBtn.setEnabled(false);
        }

        if (isRollback) {
            final String installedVersion = status.installedVersion().orElse("");
            installOrUpdateBtn.addActionListener(e -> startRollback(plugin, loc, installedVersion, targetRel));
        } else {
            final Runnable startInstallOrUpdate = () -> startInstallOrUpdate(plugin, loc, targetRel);
            installOrUpdateBtn.addActionListener(e -> startInstallOrUpdate.run());
        }
        uninstallBtn.addActionListener(e -> confirmAndUninstall(plugin, loc));

        if (pluginBusy) {
            installOrUpdateBtn.setEnabled(false);
            uninstallBtn.setEnabled(false);
            toggleBtn.setEnabled(false);
        }

        final JButton likeBtn = createLikeButton(plugin, counts, dark);

        if (!compatibleReleases.isEmpty()) {
            final JComboBox<ReleaseOption> versionCombo =
                    createVersionSelector(plugin, status, compatibleReleases, targetRel, pluginBusy);
            actions.add(new JLabel(i18n.text("market.version.label")));
            actions.add(versionCombo);
            actions.add(installOrUpdateBtn);
        } else if (status.type() == StatusType.NOT_INSTALLED || status.type() == StatusType.UPDATE_AVAILABLE) {
            actions.add(installOrUpdateBtn);
        }
        if (isInstalled) {
            if (hasPluginSettings.test(plugin.id())) {
                final JButton settingsBtn = new JButton(i18n.text("market.action.settings"));
                settingsBtn.setName("market.action.settings");
                settingsBtn.setEnabled(!pluginBusy);
                settingsBtn.addActionListener(e -> openPluginSettings.accept(dialog, plugin.id()));
                actions.add(settingsBtn);
            }
            actions.add(toggleBtn);
            actions.add(uninstallBtn);
        }
        titleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, titleRow.getPreferredSize().height));

        // Semantic Pills Row
        final JPanel metaRow = createWrapRowPanel(DETAIL_META_HGAP, DETAIL_META_VGAP);
        final JLabel trustBadge = createPill(
                plugin.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party"),
                plugin.isOfficial() ? ShellThemeTokens.officialBadge(dark) : ShellThemeTokens.thirdPartyBadge(dark));
        final JLabel versionBadge = createPill("v" + targetRel.version(), ShellThemeTokens.neutralBadge(dark));
        final JLabel categoryBadge =
                createPill(localizeCategory(targetRel.category()), ShellThemeTokens.neutralBadge(dark));
        final JLabel hotReloadBadge = createPill(
                targetRel.hotReload()
                        ? i18n.text("market.hot-reload.supported")
                        : i18n.text("market.hot-reload.restart-required"),
                targetRel.hotReload()
                        ? ShellThemeTokens.hotReloadSupportedBadge(dark)
                        : ShellThemeTokens.hotReloadRestartBadge(dark));
        final JLabel downloadsMetricLabel =
                new JLabel("\u2193 " + PluginMetricsClient.formatCompactCount(counts.downloads()));
        downloadsMetricLabel.setForeground(ShellThemeTokens.mutedForeground(dark));
        downloadsMetricLabel.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 4));

        metaRow.add(trustBadge);
        metaRow.add(versionBadge);
        metaRow.add(categoryBadge);
        metaRow.add(hotReloadBadge);
        if (targetRel.requiresPython().isPresent()) {
            metaRow.add(createPill(
                    "Python " + targetRel.requiresPython().orElseThrow(), ShellThemeTokens.neutralBadge(dark)));
        }
        metaRow.add(downloadsMetricLabel);
        metaRow.add(likeBtn);

        final JLabel summaryLabel =
                new JLabel("<html><body style='width: 340px;'>" + ShellHtml.escape(loc.summary()) + "</body></html>");
        summaryLabel.setForeground(ShellThemeTokens.mutedForeground(dark));
        summaryLabel.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));

        for (final JComponent part : new JComponent[] {titleRow, actions, metaRow, summaryLabel}) {
            part.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        headerCard.add(titleRow);
        if (actions.getComponentCount() > 0) {
            headerCard.add(Box.createVerticalStrut(6));
            headerCard.add(actions);
        }
        headerCard.add(Box.createVerticalStrut(6));
        headerCard.add(metaRow);
        headerCard.add(summaryLabel);

        // Compact 2-Column Metadata Strip
        final JPanel metadataStrip = new JPanel(new GridBagLayout());
        metadataStrip.setBackground(ShellThemeTokens.cardSubtleBackground(dark));
        metadataStrip.setOpaque(true);
        metadataStrip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor(dark)),
                BorderFactory.createEmptyBorder(8, 14, 8, 14)));

        addMetadataPair(metadataStrip, 0, 0, i18n.text("plugins.details.author"), plugin.author(), dark);
        addMetadataPair(metadataStrip, 0, 2, i18n.text("plugins.details.license"), plugin.license(), dark);
        addMetadataPair(
                metadataStrip, 1, 0, i18n.text("plugins.details.tags"), String.join(", ", targetRel.tags()), dark);
        addMetadataPair(metadataStrip, 1, 2, i18n.text("plugins.details.api"), targetRel.turboismApi(), dark);
        addFullWidthMetadataRow(
                metadataStrip,
                2,
                i18n.text("plugins.details.state"),
                formatStatusText(status),
                statusForeground(status.type(), dark),
                dark);

        final JPanel topStack = new JPanel();
        topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
        if (activeDeepLinkConfirmation != null
                && activeDeepLinkConfirmation.plugin().id().equals(plugin.id())) {
            final JPanel deepLinkBanner =
                    createDeepLinkConfirmationBanner(activeDeepLinkConfirmation, pluginBusy, dark);
            deepLinkBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
            topStack.add(deepLinkBanner);
        }
        headerCard.setAlignmentX(Component.LEFT_ALIGNMENT);
        metadataStrip.setAlignmentX(Component.LEFT_ALIGNMENT);
        topStack.add(headerCard);
        topStack.add(metadataStrip);
        if (status.type() == StatusType.INCOMPATIBLE) {
            status.compatibilityDetail()
                    .filter(detail -> detail.rejection() == PluginReleaseCompatibility.Rejection.PYTHON_VERSION)
                    .ifPresent(detail -> {
                        final JPanel pythonBanner = createPythonGuidanceBanner(detail, dark);
                        pythonBanner.setAlignmentX(Component.LEFT_ALIGNMENT);
                        topStack.add(pythonBanner);
                    });
        }
        final JComponent permissionsSection = createPermissionsSection(plugin, targetRel, dark);
        permissionsSection.setAlignmentX(Component.LEFT_ALIGNMENT);
        topStack.add(permissionsSection);
        if (targetRel.hasTruncatedReasons()) {
            final JEditorPane notice =
                    PluginMarketReasonView.truncationNotice(i18n, MARKET_BASE_URL + plugin.slug(), this::openUrl);
            notice.setAlignmentX(Component.LEFT_ALIGNMENT);
            topStack.add(notice);
        }

        // README Section
        final JPanel readmeHeader = new JPanel(new BorderLayout(8, 0));
        readmeHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor(dark)),
                BorderFactory.createEmptyBorder(8, 14, 6, 14)));
        final JLabel readmeTitle = new JLabel(i18n.text("plugins.details.readme"));
        readmeTitle.setFont(readmeTitle.getFont().deriveFont(Font.BOLD, 12f));
        final JButton openBrowserLink = new JButton(i18n.text("market.action.open-browser"));
        openBrowserLink.setBorderPainted(false);
        openBrowserLink.setContentAreaFilled(false);
        openBrowserLink.setFocusPainted(false);
        openBrowserLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        openBrowserLink.setForeground(ShellThemeTokens.linkForeground(dark));
        openBrowserLink.addActionListener(e -> openUrl(MARKET_BASE_URL + plugin.slug()));
        readmeHeader.add(readmeTitle, BorderLayout.WEST);
        readmeHeader.add(openBrowserLink, BorderLayout.EAST);

        final String fallbackMarkdown = "# " + loc.name() + "\n\n" + loc.summary() + "\n\n> "
                + i18n.text("market.readme.unavailable") + "\n\n[" + i18n.text("market.action.open-browser") + "]("
                + MARKET_BASE_URL + plugin.slug() + ")";
        final ReadmeCacheKey readmeKey =
                new ReadmeCacheKey(plugin.id(), targetRel.version(), currentLocale.toLanguageTag());
        final String cachedReadme = readmeMarkdownCache.get(readmeKey);
        if (cachedReadme != null) {
            if (!readmeKey.equals(displayedReadmeKey)) {
                readmePane.setText(renderReadmeHtml(cachedReadme));
                readmePane.setCaretPosition(0);
                displayedReadmeKey = readmeKey;
            }
        } else if (pluginBusy) {
            if (!readmeKey.equals(displayedReadmeKey)) {
                displayedReadmeKey = null;
                readmePane.setText(renderReadmeHtml(i18n.text("market.readme.operation-in-progress")));
                readmePane.setCaretPosition(0);
            }
        } else {
            displayedReadmeKey = null;
            readmePane.setText(renderReadmeHtml(i18n.text("market.readme.loading")));
            readmePane.setCaretPosition(0);
            final long catalogVersion = snapshot != null ? snapshot.catalog().catalogVersion() : 0L;
            final var readmeRequest = marketService
                    .loadReadme(catalogVersion, plugin, targetRel, currentLocale)
                    .toCompletableFuture();
            pendingReadme = readmeRequest;
            readmeRequest
                    .thenAccept(readme -> CoreDialogs.onEdt(() -> {
                        if (generation != detailGeneration) return;
                        if (readme.isPresent()) {
                            final String markdown = readme.get();
                            readmeMarkdownCache.put(readmeKey, markdown);
                            displayedReadmeKey = readmeKey;
                            readmePane.setText(renderReadmeHtml(markdown));
                            readmePane.setCaretPosition(0);
                        } else {
                            displayedReadmeKey = null;
                            readmePane.setText(renderReadmeHtml(fallbackMarkdown));
                            readmePane.setCaretPosition(0);
                        }
                    }))
                    .exceptionally(ignored -> {
                        CoreDialogs.onEdt(() -> {
                            if (generation != detailGeneration) return;
                            displayedReadmeKey = null;
                            readmePane.setText(renderReadmeHtml(fallbackMarkdown));
                            readmePane.setCaretPosition(0);
                        });
                        return null;
                    });
        }

        final JScrollPane readmeScroll = new JScrollPane(readmePane);
        readmeScroll.setBorder(BorderFactory.createEmptyBorder());
        final JPanel readmeSection = new JPanel(new BorderLayout());
        readmeSection.add(readmeHeader, BorderLayout.NORTH);
        readmeSection.add(readmeScroll, BorderLayout.CENTER);

        detailContainer.add(topStack, BorderLayout.NORTH);
        detailContainer.add(readmeSection, BorderLayout.CENTER);
        detailContainer.revalidate();
        detailContainer.repaint();
    }

    private JComponent createPermissionsSection(
            final CatalogPlugin plugin, final CatalogRelease targetRel, final boolean dark) {
        final List<PluginCatalog.CatalogPermission> perms = targetRel.permissions();
        final JPanel section = new JPanel();
        section.setName("market.detail.permissions");
        section.setLayout(new BoxLayout(section, BoxLayout.Y_AXIS));
        section.setBackground(ShellThemeTokens.cardSubtleBackground(dark));
        section.setOpaque(true);
        section.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor(dark)),
                BorderFactory.createEmptyBorder(8, 14, 8, 14)));

        final JPanel header = createWrapRowPanel(DETAIL_META_HGAP, 2);
        header.setAlignmentX(Component.LEFT_ALIGNMENT);

        final String titleText = perms.isEmpty()
                ? i18n.text("plugins.details.permissions")
                : i18n.format("market.permissions.count", perms.size());
        final JLabel title = new JLabel(titleText);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12f));
        header.add(title);

        if (perms.isEmpty()) {
            final JLabel noneLabel = new JLabel(i18n.text("market.permissions.none"));
            noneLabel.setName("market.detail.permissions.empty");
            noneLabel.setForeground(ShellThemeTokens.mutedForeground(dark));
            header.add(noneLabel);
            section.add(header);
            return section;
        }

        long highCount = 0;
        long mediumCount = 0;
        for (PluginCatalog.CatalogPermission perm : perms) {
            final var risk = PluginMarketReasonView.classifyRisk(perm.id());
            if (risk == PluginMarketReasonView.PermissionRiskLevel.HIGH) {
                highCount++;
            } else if (risk == PluginMarketReasonView.PermissionRiskLevel.MEDIUM) {
                mediumCount++;
            }
        }
        if (highCount > 0) {
            final JLabel highPill = createPill(
                    i18n.text("market.permission.risk.high") + " · " + highCount,
                    ShellThemeTokens.thirdPartyBadge(dark));
            highPill.setName("market.detail.permissions.high-badge");
            header.add(highPill);
        }
        if (mediumCount > 0) {
            final JLabel mediumPill = createPill(
                    i18n.text("market.permission.risk.medium") + " · " + mediumCount,
                    ShellThemeTokens.hotReloadRestartBadge(dark));
            mediumPill.setName("market.detail.permissions.medium-badge");
            header.add(mediumPill);
        }

        final boolean showList;
        if (plugin.isOfficial()) {
            final boolean expanded = expandedOfficialPermissions.contains(plugin.id());
            final JButton toggle = new JButton(i18n.format(
                    expanded ? "market.permissions.toggle.hide" : "market.permissions.toggle.show", perms.size()));
            toggle.setName("market.detail.permissions.toggle");
            toggle.setMargin(new Insets(0, 4, 0, 4));
            toggle.setBorderPainted(false);
            toggle.setContentAreaFilled(false);
            toggle.setFocusPainted(false);
            toggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            toggle.setForeground(ShellThemeTokens.linkForeground(dark));
            toggle.addActionListener(ignored -> {
                if (expandedOfficialPermissions.contains(plugin.id())) {
                    expandedOfficialPermissions.remove(plugin.id());
                } else {
                    expandedOfficialPermissions.add(plugin.id());
                }
                if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id())) {
                    updateDetailPane(selectedPlugin);
                }
            });
            header.add(toggle);
            showList = expanded;
        } else {
            showList = true;
        }

        section.add(header);
        if (showList) {
            final JEditorPane listPane = PluginMarketReasonView.detailPermissions(
                    i18n, targetRel, MARKET_BASE_URL + plugin.slug(), this::openUrl, section.getBackground());
            listPane.setName("market.detail.permissions.list");
            final JScrollPane permScroll = new JScrollPane(listPane);
            permScroll.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
            permScroll.setOpaque(false);
            permScroll.getViewport().setOpaque(false);
            final int prefHeight = Math.min(120, Math.max(44, perms.size() * 26 + 14));
            permScroll.setPreferredSize(new Dimension(380, prefHeight));
            permScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 120));
            permScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
            section.add(permScroll);
        }
        return section;
    }

    private CatalogRelease resolveSelectedRelease(final CatalogPlugin plugin, final PluginMarketStatus status) {
        final List<CatalogRelease> compatible = status.compatibleReleases();
        if (!compatible.isEmpty()) {
            final String preferredVersion = selectedVersionByPlugin.get(plugin.id());
            if (preferredVersion != null) {
                for (CatalogRelease release : compatible) {
                    if (preferredVersion.equals(release.version())) {
                        return release;
                    }
                }
            }
            return status.targetRelease().orElse(compatible.get(0));
        }
        return status.targetRelease().orElse(plugin.releases().get(0));
    }

    private JComboBox<ReleaseOption> createVersionSelector(
            final CatalogPlugin plugin,
            final PluginMarketStatus status,
            final List<CatalogRelease> compatibleReleases,
            final CatalogRelease selectedRelease,
            final boolean pluginBusy) {
        final String installedVer = status.installedVersion().orElse(null);
        final String latestVer = compatibleReleases.get(0).version();
        final ReleaseOption[] options = new ReleaseOption[compatibleReleases.size()];
        ReleaseOption selectedOption = null;
        for (int i = 0; i < compatibleReleases.size(); i++) {
            final CatalogRelease rel = compatibleReleases.get(i);
            final StringBuilder label = new StringBuilder("v").append(rel.version());
            if (rel.version().equals(installedVer)) {
                label.append(" (").append(i18n.text("market.state.installed")).append(")");
            } else if (rel.version().equals(latestVer)) {
                label.append(" (").append(i18n.text("market.version.latest")).append(")");
            }
            options[i] = new ReleaseOption(rel, label.toString());
            if (rel.version().equals(selectedRelease.version())) {
                selectedOption = options[i];
            }
        }
        final JComboBox<ReleaseOption> combo = new JComboBox<>(options);
        combo.setName("market.version.selector");
        if (selectedOption != null) {
            combo.setSelectedItem(selectedOption);
        }
        combo.setEnabled(compatibleReleases.size() > 1 && !pluginBusy);
        combo.addActionListener(ignored -> {
            final ReleaseOption picked = (ReleaseOption) combo.getSelectedItem();
            if (picked == null) {
                return;
            }
            final String version = picked.release().version();
            if (!Objects.equals(selectedVersionByPlugin.get(plugin.id()), version)) {
                selectedVersionByPlugin.put(plugin.id(), version);
                if (activeDeepLinkConfirmation != null
                        && activeDeepLinkConfirmation.plugin().id().equals(plugin.id())) {
                    activeDeepLinkConfirmation = null;
                }
                if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id())) {
                    updateDetailPane(selectedPlugin);
                }
            }
        });
        return combo;
    }

    private void startRollback(
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final String installedVersion,
            final CatalogRelease targetRel) {
        if (isPluginBusy(plugin.id())) return;
        setOperationPhase(plugin.id(), PluginOperationPhase.ROLLBACK_PREFLIGHT);
        if (actionFeedback != null) {
            actionFeedback.showBusy(i18n.format("market.rollback.checking-dependents", loc.name()));
        }
        if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id()) && detailContainer != null) {
            updateDetailPane(selectedPlugin);
        }
        final long window = windowGeneration;
        final CompletionStage<List<String>> checkStage;
        try {
            checkStage = rollbackDependentsChecker.apply(plugin.id(), targetRel.version());
        } catch (RuntimeException failure) {
            onRollbackPreflightCompleted(plugin, loc, installedVersion, targetRel, window, null, failure);
            return;
        }
        checkStage.whenComplete((brokenDependents, failure) -> CoreDialogs.onEdt(() -> onRollbackPreflightCompleted(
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
        if (window != windowGeneration || operationPhase(plugin.id()) != PluginOperationPhase.ROLLBACK_PREFLIGHT) {
            return;
        }
        setOperationPhase(plugin.id(), PluginOperationPhase.IDLE);
        if (failure != null) {
            if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id()) && detailContainer != null) {
                updateDetailPane(selectedPlugin);
            }
            if (actionFeedback != null) {
                actionFeedback.showFailure(
                        "market.rollback.check-failed",
                        failure,
                        () -> startRollback(plugin, loc, installedVersion, targetRel));
            }
            return;
        }
        final List<String> warnings = brokenDependents != null ? brokenDependents : List.of();
        if (!rollbackConfirmer.confirm(loc.name(), installedVersion, targetRel.version(), warnings)) {
            if (actionFeedback != null) {
                actionFeedback.showIdle(" ");
            }
            if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id()) && detailContainer != null) {
                updateDetailPane(selectedPlugin);
            }
            return;
        }
        if (!plugin.isOfficial() && !permissionConfirmer.test(plugin, targetRel)) {
            if (actionFeedback != null) {
                actionFeedback.showIdle(" ");
            }
            if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id()) && detailContainer != null) {
                updateDetailPane(selectedPlugin);
            }
            return;
        }
        enqueueInstallOrUpdate(plugin, loc, targetRel, true, false, installedVersion);
    }

    boolean confirmRollback(
            final String pluginName,
            final String currentVersion,
            final String targetVersion,
            final List<String> brokenDependents) {
        final StringBuilder message = new StringBuilder(
                i18n.format("market.rollback.confirm.message", pluginName, currentVersion, targetVersion));
        if (brokenDependents != null && !brokenDependents.isEmpty()) {
            message.append("\n\n").append(i18n.text("market.rollback.confirm.dependents-warning"));
            for (String dep : brokenDependents) {
                message.append("\n- ").append(dep);
            }
        }
        final int choice = JOptionPane.showConfirmDialog(
                dialog,
                message.toString(),
                i18n.text("market.rollback.confirm.title"),
                JOptionPane.OK_CANCEL_OPTION,
                brokenDependents != null && !brokenDependents.isEmpty()
                        ? JOptionPane.WARNING_MESSAGE
                        : JOptionPane.QUESTION_MESSAGE);
        return choice == JOptionPane.OK_OPTION;
    }

    private void startInstallOrUpdate(
            final CatalogPlugin plugin, final CatalogPluginLocalized loc, final CatalogRelease targetRel) {
        if (activeDeepLinkConfirmation != null
                && activeDeepLinkConfirmation.plugin().id().equals(plugin.id())) {
            activeDeepLinkConfirmation = null;
        }
        startPlannedInstallOrUpdate(plugin, loc, targetRel, false);
    }

    private void startPlannedInstallOrUpdate(
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final CatalogRelease targetRel,
            final boolean skipPermissionConfirm) {
        if (isPluginBusy(plugin.id())) return;
        final boolean hasRequiredDependencies =
                targetRel.dependencies().stream().anyMatch(PluginCatalog.CatalogDependency::isRequired);
        if (!hasRequiredDependencies) {
            if (!skipPermissionConfirm && !plugin.isOfficial() && !permissionConfirmer.test(plugin, targetRel)) {
                if (actionFeedback != null && currentOperation == null) {
                    actionFeedback.showIdle(i18n.text("market.status.cancelled"));
                }
                return;
            }
            enqueueInstallOrUpdate(plugin, loc, targetRel, false, false, null, "");
            return;
        }
        final long window = windowGeneration;
        if (actionFeedback != null && currentOperation == null) {
            actionFeedback.showBusy(i18n.format("market.dependencies.resolving", loc.name()));
        }
        marketService
                .resolveInstallPlan(plugin, targetRel)
                .whenComplete((plan, failure) -> CoreDialogs.onEdt(() -> {
                    if (window != windowGeneration || isPluginBusy(plugin.id())) {
                        return;
                    }
                    if (failure != null) {
                        if (actionFeedback != null) {
                            actionFeedback.showFailure(
                                    "market.status.install-failed",
                                    failure,
                                    () -> startPlannedInstallOrUpdate(plugin, loc, targetRel, skipPermissionConfirm));
                        }
                        return;
                    }
                    if (plan == null || !plan.resolved()) {
                        if (actionFeedback != null) {
                            final String detailText =
                                    plan != null && plan.failureDetail().isPresent()
                                            ? ShellResultLocalizer.formatCompatibilityDetail(
                                                    i18n, plan.failureDetail().orElseThrow())
                                            : i18n.text("market.incompatible.generic");
                            actionFeedback.showError(i18n.format("market.dependencies.blocked", detailText), null);
                        }
                        return;
                    }
                    if (plan.dependencySteps().isEmpty()) {
                        if (!skipPermissionConfirm
                                && !plugin.isOfficial()
                                && !permissionConfirmer.test(plugin, targetRel)) {
                            if (actionFeedback != null && currentOperation == null) {
                                actionFeedback.showIdle(i18n.text("market.status.cancelled"));
                            }
                            return;
                        }
                        enqueueInstallOrUpdate(plugin, loc, targetRel, false, false, null, "");
                        return;
                    }
                    final List<InstallPlanStep> steps = plan.steps();
                    if (operationQueue.size() + steps.size() > MAX_OPERATION_QUEUE_SIZE) {
                        if (actionFeedback != null) {
                            actionFeedback.showError(i18n.text("market.bulk.queue-full"), null);
                        }
                        return;
                    }
                    for (InstallPlanStep step : steps) {
                        if (isPluginBusy(step.plugin().id())) {
                            if (actionFeedback != null) {
                                actionFeedback.showError(i18n.text("plugins.result.pending-busy"), null);
                            }
                            return;
                        }
                    }
                    if (!dependencyInstallConfirmer.test(plugin, plan)) {
                        if (actionFeedback != null && currentOperation == null) {
                            actionFeedback.showIdle(i18n.text("market.status.cancelled"));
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
            final BulkBatchState batch) {
        enqueueInstallOrUpdate(plugin, loc, targetRel, allowDowngrade, bulkItem, batch, "");
    }

    private void enqueueInstallOrUpdate(
            final CatalogPlugin plugin,
            final CatalogPluginLocalized loc,
            final CatalogRelease targetRel,
            final boolean allowDowngrade,
            final boolean bulkItem,
            final String installedVersionForRollback) {
        enqueueInstallOrUpdate(
                plugin,
                loc,
                targetRel,
                allowDowngrade,
                bulkItem,
                bulkItem ? activeBulkBatch : null,
                installedVersionForRollback);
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
        final long window = windowGeneration;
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
                    CoreDialogs.onEdt(() -> {
                        if (window != windowGeneration || currentDownload != control || control.isCancelled()) {
                            return;
                        }
                        if (actionFeedback != null) {
                            final BulkBatchState activeBatch =
                                    batch != null ? batch : (bulkItem ? activeBulkBatch : null);
                            final String prefix = activeBatch != null
                                    ? "[" + (activeBatch.completed + 1) + "/" + activeBatch.total + "] "
                                    : "";
                            if (percent == 100) {
                                actionFeedback.showBusy(prefix + i18n.text("market.status.verifying"));
                            } else {
                                actionFeedback.showProgress(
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

    private void confirmAndUninstall(final CatalogPlugin plugin, final CatalogPluginLocalized loc) {
        if (isPluginBusy(plugin.id())) return;
        if (!CoreDialogs.confirm(
                dialog, i18n.text("market.action.uninstall"), i18n.format("plugins.uninstall.confirm", loc.name()))) {
            return;
        }
        if (actionFeedback != null && currentOperation == null) {
            actionFeedback.showBusy(i18n.text("market.action.uninstall") + " " + loc.name() + "…");
        }
        runOperation(plugin, () -> marketService.uninstall(plugin.id()), () -> confirmAndUninstall(plugin, loc));
    }

    private String renderReadmeHtml(final String markdown) {
        final Color fg = readmePane != null && readmePane.getForeground() != null
                ? readmePane.getForeground()
                : Objects.requireNonNullElse(UIManager.getColor("EditorPane.foreground"), Color.BLACK);
        final Color bg = readmePane != null && readmePane.getBackground() != null
                ? readmePane.getBackground()
                : Objects.requireNonNullElse(UIManager.getColor("EditorPane.background"), Color.WHITE);
        return PluginReadmeRenderer.render(markdown, fg, bg);
    }

    /**
     * Creates a transparent wrapping row panel capped vertically to its wrapped preferred height so
     * {@link BoxLayout} parents never stretch it into a blank row.
     */
    private static JPanel createWrapRowPanel(final int hgap, final int vgap) {
        final JPanel panel = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, hgap, vgap)) {
            @Override
            public Dimension getMaximumSize() {
                final Dimension preferred = getPreferredSize();
                return new Dimension(Integer.MAX_VALUE, preferred.height);
            }
        };
        panel.setOpaque(false);
        return panel;
    }

    /**
     * Builds the borderless like toggle shown next to the download counter: a filled heart when
     * liked, an outline heart otherwise, followed by the shared like count.
     */
    private JButton createLikeButton(final CatalogPlugin plugin, final MetricCounts counts, final boolean dark) {
        final boolean isLiked = likedPluginIds.contains(plugin.id());
        final Color foreground =
                isLiked ? ShellThemeTokens.likeActiveBadge(dark).foreground() : ShellThemeTokens.mutedForeground(dark);

        final JButton button = new JButton(PluginMetricsClient.formatCompactCount(counts.likes()));
        button.setIcon(new HeartIcon(LIKE_ICON_SIZE, isLiked));
        button.setIconTextGap(4);
        button.setFont(button.getFont().deriveFont(Font.BOLD, 11f));
        button.setForeground(foreground);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setOpaque(false);
        button.setFocusable(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        button.setEnabled(!togglingLikes.contains(plugin.id()));
        button.addActionListener(e -> togglePluginLike(plugin));
        return button;
    }

    private static JLabel createPill(final String text, final ShellThemeTokens.BadgeColors colors) {
        final JLabel pill = new JLabel(text);
        pill.setOpaque(true);
        pill.setBackground(colors.background());
        pill.setForeground(colors.foreground());
        pill.setFont(pill.getFont().deriveFont(Font.BOLD, 11f));
        final Border line = BorderFactory.createLineBorder(colors.border(), 1);
        final Border pad = BorderFactory.createEmptyBorder(2, 7, 2, 7);
        pill.setBorder(BorderFactory.createCompoundBorder(line, pad));
        return pill;
    }

    private static void addMetadataPair(
            final JPanel panel,
            final int row,
            final int colOffset,
            final String label,
            final String value,
            final boolean dark) {
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = row;
        gbc.gridx = colOffset;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(2, colOffset == 0 ? 0 : 16, 2, 8);
        final JLabel keyLabel = new JLabel(label);
        keyLabel.setForeground(ShellThemeTokens.mutedForeground(dark));
        panel.add(keyLabel, gbc);

        gbc.gridx = colOffset + 1;
        gbc.weightx = 0.5;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(2, 0, 2, 0);
        final JLabel valLabel = new JLabel(value != null && !value.isBlank() ? value : "-");
        panel.add(valLabel, gbc);
    }

    private static void addFullWidthMetadataRow(
            final JPanel panel,
            final int row,
            final String label,
            final String value,
            final Color valueColor,
            final boolean dark) {
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = row;
        gbc.gridx = 0;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(4, 0, 0, 8);
        final JLabel keyLabel = new JLabel(label);
        keyLabel.setForeground(ShellThemeTokens.mutedForeground(dark));
        panel.add(keyLabel, gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 3;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(4, 0, 0, 0);
        final JLabel valLabel = new JLabel(value != null && !value.isBlank() ? value : "-");
        if (valueColor != null) {
            valLabel.setForeground(valueColor);
        }
        panel.add(valLabel, gbc);
    }

    Object[] permissionConfirmOptions() {
        return new Object[] {i18n.text("market.permission.confirm.continue"), i18n.text("common.cancel")};
    }

    private boolean confirmPermissions(final CatalogPlugin plugin, final CatalogRelease release) {
        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        final JEditorPane permissions = PluginMarketReasonView.permissions(
                i18n, loc.name(), plugin.isOfficial(), release, MARKET_BASE_URL + plugin.slug(), this::openUrl);
        final JScrollPane scroll = new JScrollPane(permissions);
        scroll.setPreferredSize(new Dimension(560, 320));
        final Object[] options = permissionConfirmOptions();
        final boolean thirdPartyWithPermissions =
                !plugin.isOfficial() && !release.permissions().isEmpty();
        final int choice = JOptionPane.showOptionDialog(
                dialog,
                scroll,
                i18n.text("market.permission.confirm.title"),
                JOptionPane.OK_CANCEL_OPTION,
                thirdPartyWithPermissions ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[1]);
        return choice == 0;
    }

    boolean confirmBulkPermissions(final List<PluginMarketReasonView.BulkPermissionItem> items) {
        final JEditorPane permissions = PluginMarketReasonView.bulkPermissions(i18n, items, this::openUrl);
        final JScrollPane scroll = new JScrollPane(permissions);
        scroll.setPreferredSize(new Dimension(560, 340));
        final Object[] options = permissionConfirmOptions();
        final int choice = JOptionPane.showOptionDialog(
                dialog,
                scroll,
                i18n.text("market.permission.confirm.title"),
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[1]);
        return choice == 0;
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
        final JScrollPane scroll = new JScrollPane(view);
        scroll.setPreferredSize(new Dimension(560, permissionItems.isEmpty() ? 260 : 380));
        final Object[] options = permissionConfirmOptions();
        final int choice = JOptionPane.showOptionDialog(
                dialog,
                scroll,
                i18n.text("market.dependencies.confirm.title"),
                JOptionPane.OK_CANCEL_OPTION,
                permissionItems.isEmpty() ? JOptionPane.QUESTION_MESSAGE : JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[1]);
        return choice == 0;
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

    private JPanel createDeepLinkConfirmationBanner(
            final DeepLinkConfirmation confirmation, final boolean pluginBusy, final boolean dark) {
        final CatalogPlugin plugin = confirmation.plugin();
        final CatalogPluginLocalized loc = confirmation.localized();
        final CatalogRelease targetRel = confirmation.release();
        final List<PluginCatalog.CatalogPermission> perms = targetRel.permissions();

        long highCount = 0;
        long mediumCount = 0;
        long standardCount = 0;
        for (PluginCatalog.CatalogPermission perm : perms) {
            switch (PluginMarketReasonView.classifyRisk(perm.id())) {
                case HIGH -> highCount++;
                case MEDIUM -> mediumCount++;
                case STANDARD -> standardCount++;
            }
        }

        final Color accentColor = !plugin.isOfficial() && highCount > 0
                ? ShellThemeTokens.warningForeground(dark)
                : ShellThemeTokens.primaryActionBackground(dark);

        final JPanel banner = new JPanel();
        banner.setName("market.deeplink.banner");
        banner.setLayout(new BoxLayout(banner, BoxLayout.Y_AXIS));
        banner.setOpaque(true);
        banner.setBackground(ShellThemeTokens.cardBackground(dark));
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 3, 1, 0, accentColor),
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor(dark)),
                        BorderFactory.createEmptyBorder(10, 12, 10, 14))));

        final JPanel headerRow = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, DETAIL_META_HGAP, 2));
        headerRow.setOpaque(false);
        headerRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JLabel title = new JLabel(i18n.text(
                confirmation.update()
                        ? "market.deeplink.banner.title.update"
                        : "market.deeplink.banner.title.install"));
        title.setName("market.deeplink.banner.title");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12f));
        title.setForeground(accentColor);
        headerRow.add(title);

        final JLabel trustBadge = createPill(
                plugin.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party"),
                plugin.isOfficial() ? ShellThemeTokens.officialBadge(dark) : ShellThemeTokens.thirdPartyBadge(dark));
        trustBadge.setName("market.deeplink.banner.trust");
        headerRow.add(trustBadge);

        final JLabel versionBadge = createPill("v" + targetRel.version(), ShellThemeTokens.neutralBadge(dark));
        versionBadge.setName("market.deeplink.banner.version");
        headerRow.add(versionBadge);

        final String messageKey = confirmation.update()
                ? "market.deeplink.banner.message.update"
                : "market.deeplink.banner.message.install";
        final javax.swing.JTextArea message = createWrappingBannerText(
                i18n.format(messageKey, loc.name(), targetRel.version()), UIManager.getColor("Label.foreground"));
        message.setName("market.deeplink.banner.message");

        banner.add(headerRow);
        banner.add(Box.createVerticalStrut(4));
        banner.add(message);
        banner.add(Box.createVerticalStrut(4));

        if (!perms.isEmpty()) {
            final JPanel riskRow = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, DETAIL_META_HGAP, 2));
            riskRow.setOpaque(false);
            riskRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            if (highCount > 0) {
                final JLabel highPill = createPill(
                        i18n.text("market.permission.risk.high") + " · " + highCount,
                        ShellThemeTokens.thirdPartyBadge(dark));
                highPill.setName("market.deeplink.banner.risk.high");
                riskRow.add(highPill);
            }
            if (mediumCount > 0) {
                final JLabel mediumPill = createPill(
                        i18n.text("market.permission.risk.medium") + " · " + mediumCount,
                        ShellThemeTokens.hotReloadRestartBadge(dark));
                mediumPill.setName("market.deeplink.banner.risk.medium");
                riskRow.add(mediumPill);
            }
            if (standardCount > 0) {
                final JLabel standardPill = createPill(
                        i18n.text("market.permission.risk.standard") + " · " + standardCount,
                        ShellThemeTokens.neutralBadge(dark));
                standardPill.setName("market.deeplink.banner.risk.standard");
                riskRow.add(standardPill);
            }
            banner.add(riskRow);
            banner.add(Box.createVerticalStrut(2));
        }

        final javax.swing.JTextArea permSummary = createWrappingBannerText(
                PluginMarketReasonView.formatPermissionSummary(i18n, perms), ShellThemeTokens.mutedForeground(dark));
        permSummary.setName("market.deeplink.banner.permissions");
        banner.add(permSummary);
        banner.add(Box.createVerticalStrut(8));

        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JButton confirmBtn = new JButton(i18n.text(
                confirmation.update()
                        ? "market.deeplink.banner.confirm.update"
                        : "market.deeplink.banner.confirm.install"));
        confirmBtn.setName("market.deeplink.banner.confirm");
        confirmBtn.setEnabled(!pluginBusy);
        if (!pluginBusy) {
            confirmBtn.setBackground(ShellThemeTokens.primaryActionBackground(dark));
            confirmBtn.setForeground(ShellThemeTokens.primaryActionForeground(dark));
        }
        confirmBtn.addActionListener(ignored -> confirmActiveDeepLink());

        final JButton cancelBtn = new JButton(i18n.text("common.cancel"));
        cancelBtn.setName("market.deeplink.banner.cancel");
        cancelBtn.addActionListener(ignored -> cancelActiveDeepLink());

        actions.add(confirmBtn);
        actions.add(cancelBtn);
        banner.add(actions);
        return banner;
    }

    private JPanel createPythonGuidanceBanner(
            final PluginReleaseCompatibility.CompatibilityDetail detail, final boolean dark) {
        final JPanel banner = new JPanel();
        banner.setName("market.python.guidance.banner");
        banner.setLayout(new BoxLayout(banner, BoxLayout.Y_AXIS));
        banner.setOpaque(true);
        banner.setBackground(ShellThemeTokens.cardBackground(dark));
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor(dark)),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)));

        final JLabel title = new JLabel(i18n.text("market.python.guidance.title"));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12f));
        title.setForeground(ShellThemeTokens.warningForeground(dark));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);

        final javax.swing.JTextArea reason = createWrappingBannerText(
                ShellResultLocalizer.formatPythonGuidanceDetail(i18n, detail), UIManager.getColor("Label.foreground"));
        reason.setName("market.python.guidance.reason");

        final javax.swing.JTextArea paths = createWrappingBannerText(
                i18n.text("market.python.guidance.paths"), ShellThemeTokens.mutedForeground(dark));
        paths.setName("market.python.guidance.paths");

        final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);

        final JButton guideButton = new JButton(i18n.text("market.action.python-guide"));
        guideButton.setName("market.action.python-guide");
        guideButton.addActionListener(ignored -> openUrl(TurboismEndpoints.DOCS_ORIGIN));

        final JButton recheckButton = new JButton(i18n.text("market.action.recheck-python"));
        recheckButton.setName("market.action.recheck-python");
        recheckButton.addActionListener(ignored -> recheckPythonEnvironment());

        actions.add(guideButton);
        actions.add(recheckButton);

        banner.add(title);
        banner.add(Box.createVerticalStrut(4));
        banner.add(reason);
        banner.add(Box.createVerticalStrut(4));
        banner.add(paths);
        banner.add(Box.createVerticalStrut(8));
        banner.add(actions);
        return banner;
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

    private static javax.swing.JTextArea createWrappingBannerText(final String text, final Color foreground) {
        final javax.swing.JTextArea area = new javax.swing.JTextArea(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(BorderFactory.createEmptyBorder());
        final Font labelFont = UIManager.getFont("Label.font");
        if (labelFont != null) {
            area.setFont(labelFont);
        }
        if (foreground != null) {
            area.setForeground(foreground);
        }
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        return area;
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
        if (slug == null || slug.isBlank()) {
            return "-";
        }
        final String key = CATEGORY_KEY_PREFIX + slug;
        if (i18n.contains(key)) {
            final String localized = i18n.text(key);
            if (!key.equals(localized)) {
                return localized;
            }
        }
        return slug;
    }

    private void refreshMetrics(final long generation) {
        final long window = windowGeneration;
        marketService
                .loadMetrics()
                .whenComplete((loaded, failure) -> CoreDialogs.onEdt(() -> {
                    if (failure != null
                            || window != windowGeneration
                            || generation != refreshGeneration
                            || loaded == null) {
                        return;
                    }
                    metricsById.clear();
                    metricsById.putAll(loaded.metrics());
                    likedPluginIds.clear();
                    likedPluginIds.addAll(loaded.likedIds());
                    if (selectedPlugin != null) {
                        updateDetailPane(selectedPlugin);
                    }
                }));
    }

    private void togglePluginLike(final CatalogPlugin plugin) {
        if (!togglingLikes.add(plugin.id())) return;
        final boolean wasLiked = likedPluginIds.contains(plugin.id());
        if (wasLiked) {
            likedPluginIds.remove(plugin.id());
        } else {
            likedPluginIds.add(plugin.id());
        }
        final MetricCounts current = metricsById.getOrDefault(plugin.id(), MetricCounts.ZERO);
        metricsById.put(
                plugin.id(),
                new MetricCounts(current.downloads(), Math.max(0L, current.likes() + (wasLiked ? -1L : 1L))));
        if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id())) {
            updateDetailPane(selectedPlugin);
        }
        final long window = windowGeneration;
        marketService
                .toggleLike(plugin.id())
                .whenComplete((result, failure) -> CoreDialogs.onEdt(() -> {
                    togglingLikes.remove(plugin.id());
                    if (window != windowGeneration) return;
                    if (failure == null && result != null) {
                        if (result.liked()) likedPluginIds.add(plugin.id());
                        else likedPluginIds.remove(plugin.id());
                        metricsById.put(plugin.id(), new MetricCounts(result.downloads(), result.likes()));
                    } else {
                        if (wasLiked) likedPluginIds.add(plugin.id());
                        else likedPluginIds.remove(plugin.id());
                        metricsById.put(plugin.id(), current);
                    }
                    if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id())) {
                        updateDetailPane(selectedPlugin);
                    }
                }));
    }

    void openUrl(final String url) {
        if (!ShellWindowHost.openHttpLink(url)) {
            CoreDialogs.message(dialog, i18n.text("common.turboism"), i18n.text("plugins.details.open-failed"));
        }
    }

    private record DeepLinkConfirmation(
            CatalogPlugin plugin, CatalogPluginLocalized localized, CatalogRelease release, boolean update) {}

    private record ReadmeCacheKey(String pluginId, String version, String localeTag) {}

    private record ReleaseOption(CatalogRelease release, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record QueuedOperation(
            String pluginId,
            String displayName,
            DownloadControl downloadControl,
            Supplier<CompletionStage<OperationResult>> action,
            Runnable onRetry,
            boolean bulkItem,
            BulkBatchState batch) {}

    private record UpdateCandidate(CatalogPlugin plugin, CatalogPluginLocalized localized, CatalogRelease release) {}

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

    private record CategoryOption(String slug, String label) {
        static CategoryOption all(final String allLabel) {
            return new CategoryOption(null, allLabel);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final class StatusCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(
                final JTable tbl,
                final Object value,
                final boolean isSelected,
                final boolean hasFocus,
                final int row,
                final int column) {
            final Component c = super.getTableCellRendererComponent(tbl, value, isSelected, hasFocus, row, column);
            if (!isSelected && tableModel != null) {
                final int modelRow = tbl.convertRowIndexToModel(row);
                final PluginMarketStatus st = tableModel.getStatus(modelRow);
                c.setForeground(statusForeground(st != null ? st.type() : null, ShellThemeTokens.isDark(tbl)));
            }
            return c;
        }
    }

    final class MarketTableModel extends AbstractTableModel {
        private final String[] columns = new String[] {
            i18n.text("plugins.details.name"),
            i18n.text("plugins.column.runtime"),
            i18n.text("plugins.details.version"),
            i18n.text("plugins.details.category"),
            i18n.text("plugins.details.author"),
            i18n.text("market.column.source"),
            i18n.text("plugins.details.state")
        };
        private List<CatalogPlugin> pluginRows = List.of();
        private List<PluginMarketStatus> statusRows = List.of();

        void setSnapshot(final MarketSnapshot value) {
            snapshot = value;
            if (value == null) {
                pluginRows = List.of();
                statusRows = List.of();
            } else {
                pluginRows = value.catalog().plugins();
                statusRows = pluginRows.stream()
                        .map(p -> value.statuses().get(p.id()))
                        .toList();
            }
            fireTableDataChanged();
        }

        CatalogPlugin getPlugin(final int row) {
            return row >= 0 && row < pluginRows.size() ? pluginRows.get(row) : null;
        }

        PluginMarketStatus getStatus(final int row) {
            return row >= 0 && row < statusRows.size() ? statusRows.get(row) : null;
        }

        @Override
        public int getRowCount() {
            return pluginRows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            final CatalogPlugin p = pluginRows.get(rowIndex);
            final PluginMarketStatus st = statusRows.get(rowIndex);
            final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(p, currentLocale);

            return switch (columnIndex) {
                case 0 -> loc.name();
                case 1 ->
                    st.targetRelease()
                            .map(r -> r.isPython()
                                    ? i18n.text("plugins.runtime.python")
                                    : i18n.text("plugins.runtime.java"))
                            .orElse(i18n.text("plugins.runtime.java"));
                case 2 -> st.targetRelease().map(CatalogRelease::version).orElse("-");
                case 3 ->
                    st.targetRelease().map(r -> localizeCategory(r.category())).orElse("-");
                case 4 -> p.author();
                case 5 -> p.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party");
                case 6 -> formatStatusText(st);
                default -> "";
            };
        }
    }

    /**
     * Heart glyph drawn with Java2D so the like affordance does not depend on the platform font
     * carrying a heart character: filled for a saved like, stroked for an outline.
     */
    private static final class HeartIcon implements Icon {

        private static final Path2D.Double SHAPE = heartShape();

        private final int size;
        private final boolean filled;

        HeartIcon(final int size, final boolean filled) {
            this.size = size;
            this.filled = filled;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(final Component component, final Graphics graphics, final int x, final int y) {
            final Graphics2D g2 = (Graphics2D) graphics.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g2.translate(x, y);
                g2.scale(size, size);
                g2.setColor(color(component));
                if (filled) {
                    g2.fill(SHAPE);
                } else {
                    g2.setStroke(new BasicStroke(1.6f / size, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.draw(SHAPE);
                }
            } finally {
                g2.dispose();
            }
        }

        private static Color color(final Component component) {
            if (component == null) {
                return Color.GRAY;
            }
            if (component.isEnabled()) {
                return component.getForeground();
            }
            final Color disabled = UIManager.getColor("Button.disabledText");
            return disabled != null ? disabled : component.getForeground();
        }

        private static Path2D.Double heartShape() {
            final Path2D.Double path = new Path2D.Double();
            path.moveTo(0.50, 0.93);
            path.curveTo(0.08, 0.66, 0.00, 0.42, 0.14, 0.24);
            path.curveTo(0.27, 0.06, 0.44, 0.10, 0.50, 0.26);
            path.curveTo(0.56, 0.10, 0.73, 0.06, 0.86, 0.24);
            path.curveTo(1.00, 0.42, 0.92, 0.66, 0.50, 0.93);
            path.closePath();
            return path;
        }
    }
}
