package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import dev.turboism.pluginmanagement.PluginCatalog;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.PluginMarketService.CatalogPluginLocalized;
import dev.turboism.pluginmanagement.PluginMarketService.MarketSnapshot;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import dev.turboism.pluginmanagement.PluginMetricsClient;
import dev.turboism.pluginmanagement.PluginMetricsClient.MetricCounts;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.ui.panel.WrapFlowLayout;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;

/**
 * In-app Plugin Market window for browsing the signed Plugin Directory catalog,
 * checking compatibility, viewing READMEs, and performing verified installs and updates.
 */
final class PluginMarketWindow {

    private static final String MARKET_BASE_URL = TurboismEndpoints.PLUGIN_MARKET_ITEM_PREFIX;
    private static final int TOP_FILTER_HGAP = 8;
    private static final int TOP_FILTER_VGAP = 6;
    private static final int DETAIL_META_HGAP = 6;
    private static final int DETAIL_META_VGAP = 2;
    private static final int DETAIL_ACTIONS_HGAP = 6;
    private static final int DETAIL_ACTIONS_VGAP = 4;
    private static final String CATEGORY_KEY_PREFIX = "plugin.category.";
    private static final Color LIKE_ACTIVE_FOREGROUND = new Color(190, 18, 60);
    private static final Color LIKE_ACTIVE_BACKGROUND = new Color(255, 241, 242);
    private static final Color LIKE_ACTIVE_DARK_FOREGROUND = new Color(255, 218, 226);
    private static final Color LIKE_ACTIVE_DARK_BACKGROUND = new Color(130, 24, 52);
    private static final Color METRIC_MUTED_FOREGROUND = new Color(90, 96, 110);
    private static final Color METRIC_MUTED_DARK_FOREGROUND = new Color(180, 184, 196);
    private static final Color TRUST_OFFICIAL_LIGHT_BG = new Color(220, 245, 230);
    private static final Color TRUST_OFFICIAL_LIGHT_FG = new Color(16, 92, 44);
    private static final Color TRUST_THIRD_PARTY_LIGHT_BG = new Color(245, 235, 220);
    private static final Color TRUST_THIRD_PARTY_LIGHT_FG = new Color(138, 62, 16);
    private static final Color TRUST_OFFICIAL_DARK_BG = new Color(8, 79, 33);
    private static final Color TRUST_OFFICIAL_DARK_FG = new Color(174, 243, 180);
    private static final Color TRUST_THIRD_PARTY_DARK_BG = new Color(147, 0, 10);
    private static final Color TRUST_THIRD_PARTY_DARK_FG = new Color(255, 218, 214);
    private static final Color HOT_RELOAD_SUPPORTED_LIGHT_BG = new Color(220, 245, 230);
    private static final Color HOT_RELOAD_SUPPORTED_LIGHT_FG = new Color(16, 92, 44);
    private static final Color HOT_RELOAD_RESTART_LIGHT_BG = new Color(252, 232, 216);
    private static final Color HOT_RELOAD_RESTART_LIGHT_FG = new Color(140, 58, 18);
    private static final Color HOT_RELOAD_SUPPORTED_DARK_BG = new Color(8, 79, 33);
    private static final Color HOT_RELOAD_SUPPORTED_DARK_FG = new Color(147, 214, 154);
    private static final Color HOT_RELOAD_RESTART_DARK_BG = new Color(92, 52, 18);
    private static final Color HOT_RELOAD_RESTART_DARK_FG = new Color(255, 220, 178);

    private enum QuickStatusFilter {
        ALL,
        INSTALLED,
        NOT_INSTALLED
    }

    private final PluginLocalization i18n;
    private final PluginMarketService marketService;
    private final Locale currentLocale;
    private JDialog dialog;
    private MarketTableModel tableModel;
    private JTable table;
    private TableRowSorter<MarketTableModel> sorter;

    private QuickStatusFilter quickFilter = QuickStatusFilter.ALL;
    private JToggleButton quickAllBtn;
    private JToggleButton quickInstalledBtn;
    private JToggleButton quickNotInstalledBtn;
    private boolean syncingStatusFilters;
    private JLabel pluginStatsLabel;

    private JTextField searchField;
    private JComboBox<CategoryFilter> categoryCombo;
    private JComboBox<String> tagCombo;
    private JComboBox<String> authorCombo;
    private JComboBox<StatusTypeFilter> statusCombo;
    private JComboBox<String> runtimeCombo;

    private JLabel statusLabel;
    private JProgressBar progressBar;
    private JButton retryButton;
    private JPanel detailContainer;
    private JEditorPane readmePane;
    private CatalogPlugin selectedPlugin;
    private MarketSnapshot snapshot;
    private long refreshGeneration;
    private long detailGeneration;
    private long windowGeneration;
    private CompletableFuture<?> pendingReadme;
    private DownloadControl currentDownload;
    private JButton cancelDownload;
    private final Set<String> activeOperations = new HashSet<>();
    private final Map<String, MetricCounts> metricsById = new HashMap<>();
    private final Set<String> likedPluginIds = new HashSet<>();
    private final Set<String> togglingLikes = new HashSet<>();
    Predicate<String> linkOpener = ShellWindowHost::openHttpLink;
    Runnable openFailureNotifier;
    Predicate<String> uninstallConfirmer;

    PluginMarketWindow(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final CorePluginManagement plugins,
            final Locale currentLocale) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.marketService = Objects.requireNonNull(marketService, "marketService");
        Objects.requireNonNull(plugins, "plugins");
        this.currentLocale = currentLocale != null ? currentLocale : Locale.getDefault();
        this.openFailureNotifier = () -> CoreDialogs.message(
                dialog, this.i18n.text("common.turboism"), this.i18n.text("plugins.details.open-failed"));
        this.uninstallConfirmer = pluginName -> CoreDialogs.confirm(
                dialog,
                this.i18n.text("market.action.uninstall"),
                this.i18n.format("plugins.uninstall.confirm", pluginName));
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
            detailGeneration++;
            windowGeneration++;
            if (pendingReadme != null) pendingReadme.cancel(false);
            if (currentDownload != null) currentDownload.cancel();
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
        pluginStatsLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));
        tableModel.addTableModelListener(ignored -> updateStatsLabel());

        final JPanel quickFilterPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        quickAllBtn = new JToggleButton(i18n.text("market.filter.quick.all"), true);
        quickInstalledBtn = new JToggleButton(i18n.text("market.filter.quick.installed"), false);
        quickNotInstalledBtn = new JToggleButton(i18n.text("market.filter.quick.not-installed"), false);

        final ButtonGroup quickGroup = new ButtonGroup();
        quickGroup.add(quickAllBtn);
        quickGroup.add(quickInstalledBtn);
        quickGroup.add(quickNotInstalledBtn);

        quickAllBtn.addActionListener(e -> onQuickFilterSelected(QuickStatusFilter.ALL));
        quickInstalledBtn.addActionListener(e -> onQuickFilterSelected(QuickStatusFilter.INSTALLED));
        quickNotInstalledBtn.addActionListener(e -> onQuickFilterSelected(QuickStatusFilter.NOT_INSTALLED));

        quickFilterPanel.add(quickAllBtn);
        quickFilterPanel.add(quickInstalledBtn);
        quickFilterPanel.add(quickNotInstalledBtn);

        table = new JTable(tableModel);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(28);
        table.getTableHeader().setReorderingAllowed(false);

        sorter = new TableRowSorter<>(tableModel);
        sorter.addRowSorterListener(e -> updateStatsLabel());
        table.setRowSorter(sorter);

        table.getColumnModel().getColumn(0).setPreferredWidth(180);
        table.getColumnModel().getColumn(1).setPreferredWidth(70);
        table.getColumnModel().getColumn(2).setPreferredWidth(80);
        table.getColumnModel().getColumn(3).setPreferredWidth(100);
        table.getColumnModel().getColumn(4).setPreferredWidth(110);
        table.getColumnModel().getColumn(5).setPreferredWidth(90);
        table.getColumnModel().getColumn(6).setPreferredWidth(140);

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

        // Top Filter Bar
        final JPanel topFilter = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, TOP_FILTER_HGAP, TOP_FILTER_VGAP));
        topFilter.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

        searchField = new JTextField(15);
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

        categoryCombo = new JComboBox<>(new CategoryFilter[] {new CategoryFilter(null, i18n.text("market.state.all"))});
        categoryCombo.addActionListener(e -> applyFilters());

        tagCombo = new JComboBox<>(new String[] {i18n.text("market.state.all")});
        tagCombo.addActionListener(e -> applyFilters());

        authorCombo = new JComboBox<>(new String[] {i18n.text("market.state.all")});
        authorCombo.addActionListener(e -> applyFilters());

        statusCombo = new JComboBox<>(new StatusTypeFilter[] {
            new StatusTypeFilter(null, i18n.text("market.state.all")),
            new StatusTypeFilter(StatusType.INSTALLED, i18n.text("market.state.installed")),
            new StatusTypeFilter(StatusType.UPDATE_AVAILABLE, i18n.text("market.state.update-available")),
            new StatusTypeFilter(StatusType.NOT_INSTALLED, i18n.text("market.state.not-installed")),
            new StatusTypeFilter(StatusType.INCOMPATIBLE, i18n.text("market.state.incompatible")),
            new StatusTypeFilter(StatusType.LOAD_FAILED, i18n.text("market.state.load-failed")),
        });
        statusCombo.addActionListener(e -> onStatusComboChanged());

        runtimeCombo = new JComboBox<>(new String[] {
            i18n.text("plugins.runtime.all"), i18n.text("plugins.runtime.java"), i18n.text("plugins.runtime.python")
        });
        runtimeCombo.addActionListener(e -> applyFilters());

        final JButton refreshBtn = new JButton(i18n.text("common.refresh"));
        refreshBtn.addActionListener(e -> refreshCatalog(true));

        topFilter.add(new JLabel(i18n.text("market.search")));
        topFilter.add(searchField);
        topFilter.add(new JLabel(i18n.text("market.filter.category")));
        topFilter.add(categoryCombo);
        topFilter.add(new JLabel(i18n.text("market.filter.tag")));
        topFilter.add(tagCombo);
        topFilter.add(new JLabel(i18n.text("market.filter.author")));
        topFilter.add(authorCombo);
        topFilter.add(new JLabel(i18n.text("market.filter.state")));
        topFilter.add(statusCombo);
        topFilter.add(new JLabel(i18n.text("market.filter.runtime")));
        topFilter.add(runtimeCombo);
        topFilter.add(refreshBtn);

        // Center Split Pane
        final JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setPreferredSize(new Dimension(580, 480));

        detailContainer = new JPanel(new BorderLayout());
        detailContainer.setPreferredSize(new Dimension(420, 480));
        detailContainer.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));

        readmePane = new JEditorPane("text/html", "");
        readmePane.setEditable(false);
        readmePane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        readmePane.setCaretPosition(0);
        readmePane.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                final String target = event.getURL() != null ? event.getURL().toExternalForm() : event.getDescription();
                if (target != null && !target.isBlank()) {
                    openExternal(target);
                }
            }
        });

        final JPanel catalogHeader = new JPanel(new BorderLayout(8, 0));
        catalogHeader.add(pluginStatsLabel, BorderLayout.WEST);
        catalogHeader.add(quickFilterPanel, BorderLayout.EAST);

        final JPanel catalogPanel = new JPanel(new BorderLayout());
        catalogPanel.add(catalogHeader, BorderLayout.NORTH);
        catalogPanel.add(tableScroll, BorderLayout.CENTER);

        final JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalogPanel, detailContainer);
        splitPane.setDividerLocation(580);

        // Bottom Status Bar
        final JPanel bottomBar = new JPanel(new BorderLayout(8, 0));
        bottomBar.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        progressBar = new JProgressBar();
        progressBar.setIndeterminate(true);
        progressBar.setPreferredSize(new Dimension(140, 14));
        progressBar.setVisible(false);
        statusLabel = new JLabel(" ");
        final JPanel statusPanel = new JPanel(new BorderLayout(8, 0));
        statusPanel.add(progressBar, BorderLayout.WEST);
        statusPanel.add(statusLabel, BorderLayout.CENTER);

        retryButton = new JButton(i18n.text("updates.install.retry"));
        retryButton.setVisible(false);
        retryButton.addActionListener(e -> refreshCatalog(true));

        // No footer close button: the window's own close control already ends the session, and the
        // footer is reserved for the actions that only exist here.
        cancelDownload = new JButton(i18n.text("common.cancel"));
        cancelDownload.setEnabled(false);
        cancelDownload.addActionListener(e -> {
            if (currentDownload == null) return;
            final boolean cancelled = currentDownload.cancel();
            cancelDownload.setEnabled(false);
            statusLabel.setText(i18n.text(cancelled ? "market.status.cancelling" : "market.status.applying"));
        });
        final JPanel bottomActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        bottomActions.add(retryButton);
        bottomActions.add(cancelDownload);
        bottomBar.add(statusPanel, BorderLayout.CENTER);
        bottomBar.add(bottomActions, BorderLayout.EAST);

        win.add(topFilter, BorderLayout.NORTH);
        win.add(splitPane, BorderLayout.CENTER);
        win.add(bottomBar, BorderLayout.SOUTH);
        return win;
    }

    private void onQuickFilterSelected(final QuickStatusFilter chosen) {
        if (syncingStatusFilters) {
            return;
        }
        quickFilter = chosen;
        syncingStatusFilters = true;
        try {
            if (statusCombo != null && statusCombo.getItemCount() > 0) {
                statusCombo.setSelectedIndex(0);
            }
        } finally {
            syncingStatusFilters = false;
        }
        applyFilters();
    }

    private void onStatusComboChanged() {
        if (syncingStatusFilters) {
            return;
        }
        final StatusTypeFilter selected = statusCombo == null ? null : (StatusTypeFilter) statusCombo.getSelectedItem();
        final StatusType type = selected == null ? null : selected.type;
        final QuickStatusFilter targetQuick;
        if (type == null) {
            targetQuick = QuickStatusFilter.ALL;
        } else {
            targetQuick = switch (type) {
                case INSTALLED, UPDATE_AVAILABLE, LOAD_FAILED -> QuickStatusFilter.INSTALLED;
                case NOT_INSTALLED -> QuickStatusFilter.NOT_INSTALLED;
                case INCOMPATIBLE -> QuickStatusFilter.ALL;
            };
        }
        quickFilter = targetQuick;
        syncingStatusFilters = true;
        try {
            if (targetQuick == QuickStatusFilter.INSTALLED && quickInstalledBtn != null) {
                quickInstalledBtn.setSelected(true);
            } else if (targetQuick == QuickStatusFilter.NOT_INSTALLED && quickNotInstalledBtn != null) {
                quickNotInstalledBtn.setSelected(true);
            } else if (quickAllBtn != null) {
                quickAllBtn.setSelected(true);
            }
        } finally {
            syncingStatusFilters = false;
        }
        applyFilters();
    }

    private void setBusy(final boolean busy) {
        if (progressBar != null) {
            progressBar.setVisible(busy);
        }
    }

    private void setRetryVisible(final boolean visible) {
        if (retryButton != null) {
            retryButton.setVisible(visible);
        }
    }

    private void refreshCatalog(final boolean forceNetwork) {
        final long generation = ++refreshGeneration;
        setBusy(true);
        setRetryVisible(false);
        statusLabel.setText(i18n.text("market.status.loading"));
        refreshMetrics(generation);
        marketService
                .loadSnapshot(forceNetwork)
                .thenAccept(value -> CoreDialogs.onEdt(() -> {
                    if (generation == refreshGeneration) applySnapshot(value, " ");
                }))
                .exceptionally(err -> {
                    CoreDialogs.onEdt(() -> {
                        if (generation != refreshGeneration) return;
                        setBusy(!activeOperations.isEmpty());
                        setRetryVisible(true);
                        statusLabel.setText(
                                i18n.text("market.status.error") + " " + UpdateFailureFormatter.format(i18n, err));
                    });
                    return null;
                });
    }

    private void applySnapshot(final MarketSnapshot value, final String feedback) {
        final String selection = selectedPlugin == null ? null : selectedPlugin.id();
        snapshot = value;
        setBusy(!activeOperations.isEmpty());
        setRetryVisible(false);
        tableModel.setSnapshot(value);
        populateFilterDropdowns(value.catalog());
        applyFilters();
        statusLabel.setText(feedback);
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

    private void runOperation(final CatalogPlugin plugin, final Supplier<CompletionStage<OperationResult>> action) {
        if (!activeOperations.isEmpty()) return;
        activeOperations.add(plugin.id());
        setBusy(true);
        setRetryVisible(false);
        final long generation = ++refreshGeneration;
        final long window = windowGeneration;
        updateDetailPane(selectedPlugin);
        try {
            action.get()
                    .whenComplete((result, failure) -> CoreDialogs.onEdt(() -> {
                        activeOperations.remove(plugin.id());
                        currentDownload = null;
                        if (cancelDownload != null) cancelDownload.setEnabled(false);
                        if (window != windowGeneration) {
                            setBusy(false);
                            return;
                        }
                        if (generation != refreshGeneration) {
                            setBusy(!activeOperations.isEmpty());
                            if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id()))
                                updateDetailPane(selectedPlugin);
                            return;
                        }
                        if (failure != null) {
                            setBusy(false);
                            statusLabel.setText(i18n.format(
                                    "market.status.install-failed", UpdateFailureFormatter.format(i18n, failure)));
                            updateDetailPane(selectedPlugin);
                            return;
                        }
                        handleOperationResult(result);
                        updateDetailPane(selectedPlugin);
                        if (result.accepted() && snapshot != null) {
                            final String feedback = statusLabel.getText();
                            marketService
                                    .snapshot(snapshot.catalog())
                                    .whenComplete((value, refreshFailure) -> CoreDialogs.onEdt(() -> {
                                        if (generation != refreshGeneration) return;
                                        setBusy(!activeOperations.isEmpty());
                                        if (refreshFailure == null) applySnapshot(value, feedback);
                                        else
                                            statusLabel.setText(feedback + " — "
                                                    + UpdateFailureFormatter.format(i18n, refreshFailure));
                                    }));
                        } else {
                            setBusy(!activeOperations.isEmpty());
                        }
                    }));
        } catch (RuntimeException failure) {
            activeOperations.remove(plugin.id());
            currentDownload = null;
            if (cancelDownload != null) cancelDownload.setEnabled(false);
            setBusy(false);
            statusLabel.setText(
                    i18n.format("market.status.install-failed", UpdateFailureFormatter.format(i18n, failure)));
            updateDetailPane(selectedPlugin);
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
        updateCategoryCombo(categoryCombo, categories, allText);
        updateCombo(tagCombo, tags, allText);
        updateCombo(authorCombo, authors, allText);
        if (dialog != null) {
            dialog.getContentPane().revalidate();
            dialog.getContentPane().repaint();
        }
    }

    private void updateCategoryCombo(
            final JComboBox<CategoryFilter> combo, final Set<String> slugs, final String allText) {
        final CategoryFilter selected = (CategoryFilter) combo.getSelectedItem();
        final String selectedSlug = selected == null ? null : selected.slug;
        final List<CategoryFilter> options = new ArrayList<>();
        for (final String slug : slugs) {
            options.add(new CategoryFilter(slug, localizeCategory(slug)));
        }
        options.sort(Comparator.comparing(CategoryFilter::label, String.CASE_INSENSITIVE_ORDER));
        options.add(0, new CategoryFilter(null, allText));
        combo.setModel(new DefaultComboBoxModel<>(options.toArray(CategoryFilter[]::new)));
        if (selectedSlug != null) {
            for (final CategoryFilter option : options) {
                if (selectedSlug.equals(option.slug)) {
                    combo.setSelectedItem(option);
                    return;
                }
            }
        }
        combo.setSelectedIndex(0);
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

    private void applyFilters() {
        if (sorter == null) return;
        final String search = searchField.getText().trim().toLowerCase(currentLocale);
        final CategoryFilter selCategory = (CategoryFilter) categoryCombo.getSelectedItem();
        final String selTag = (String) tagCombo.getSelectedItem();
        final String selAuthor = (String) authorCombo.getSelectedItem();
        final StatusTypeFilter selStatus = (StatusTypeFilter) statusCombo.getSelectedItem();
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

                if (quickFilter == QuickStatusFilter.INSTALLED) {
                    if (!isInstalled) {
                        return false;
                    }
                } else if (quickFilter == QuickStatusFilter.NOT_INSTALLED) {
                    if (isInstalled) {
                        return false;
                    }
                }

                if (selStatus != null && selStatus.type != null && status.type() != selStatus.type) {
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
                if (selCategory != null && selCategory.slug != null) {
                    final boolean catMatches = plugin.releases().stream()
                            .anyMatch(r -> r.category().equals(selCategory.slug));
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
        if (table != null && table.getRowCount() == 0 && detailContainer != null) {
            selectedPlugin = null;
            updateDetailPane(null);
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
    }

    private void updateDetailPane(final CatalogPlugin plugin) {
        final long generation = ++detailGeneration;
        if (pendingReadme != null) pendingReadme.cancel(false);
        detailContainer.removeAll();
        if (plugin == null) {
            if (table != null && table.getRowCount() == 0) {
                final JLabel emptyLabel = new JLabel(i18n.text("market.status.empty"), SwingConstants.CENTER);
                detailContainer.add(emptyLabel, BorderLayout.CENTER);
            }
            detailContainer.revalidate();
            detailContainer.repaint();
            return;
        }

        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        final PluginMarketStatus status = snapshot.statuses().get(plugin.id());
        final boolean darkTheme = isDarkTheme();

        final JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));

        final JLabel nameLabel = new JLabel(loc.name());
        nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 18f));

        final JPanel metaRow = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, DETAIL_META_HGAP, DETAIL_META_VGAP));
        final JLabel trustBadge =
                new JLabel(plugin.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party"));
        trustBadge.setOpaque(true);
        if (plugin.isOfficial()) {
            trustBadge.setBackground(darkTheme ? TRUST_OFFICIAL_DARK_BG : TRUST_OFFICIAL_LIGHT_BG);
            trustBadge.setForeground(darkTheme ? TRUST_OFFICIAL_DARK_FG : TRUST_OFFICIAL_LIGHT_FG);
        } else {
            trustBadge.setBackground(darkTheme ? TRUST_THIRD_PARTY_DARK_BG : TRUST_THIRD_PARTY_LIGHT_BG);
            trustBadge.setForeground(darkTheme ? TRUST_THIRD_PARTY_DARK_FG : TRUST_THIRD_PARTY_LIGHT_FG);
        }
        trustBadge.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));

        final CatalogRelease targetRel =
                status.targetRelease().orElse(plugin.releases().get(0));
        final JLabel versionLabel = new JLabel("v" + targetRel.version());
        final JLabel categoryLabel = new JLabel("[" + localizeCategory(targetRel.category()) + "]");

        final JLabel hotReloadBadge = new JLabel(
                targetRel.hotReload()
                        ? i18n.text("market.hot-reload.supported")
                        : i18n.text("market.hot-reload.restart-required"));
        hotReloadBadge.setOpaque(true);
        if (targetRel.hotReload()) {
            hotReloadBadge.setBackground(darkTheme ? HOT_RELOAD_SUPPORTED_DARK_BG : HOT_RELOAD_SUPPORTED_LIGHT_BG);
            hotReloadBadge.setForeground(darkTheme ? HOT_RELOAD_SUPPORTED_DARK_FG : HOT_RELOAD_SUPPORTED_LIGHT_FG);
        } else {
            hotReloadBadge.setBackground(darkTheme ? HOT_RELOAD_RESTART_DARK_BG : HOT_RELOAD_RESTART_LIGHT_BG);
            hotReloadBadge.setForeground(darkTheme ? HOT_RELOAD_RESTART_DARK_FG : HOT_RELOAD_RESTART_LIGHT_FG);
        }
        hotReloadBadge.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));

        metaRow.add(trustBadge);
        metaRow.add(versionLabel);
        metaRow.add(categoryLabel);
        metaRow.add(hotReloadBadge);

        final MetricCounts counts = metricsById.getOrDefault(plugin.id(), MetricCounts.ZERO);
        final JLabel downloadsMetricLabel =
                new JLabel("\u2193 " + PluginMetricsClient.formatCompactCount(counts.downloads()));
        downloadsMetricLabel.setForeground(darkTheme ? METRIC_MUTED_DARK_FOREGROUND : METRIC_MUTED_FOREGROUND);
        downloadsMetricLabel.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 4));
        metaRow.add(downloadsMetricLabel);

        final JLabel summaryLabel =
                new JLabel("<html><body style='width: 320px;'>" + ShellHtml.escape(loc.summary()) + "</body></html>");
        summaryLabel.setBorder(BorderFactory.createEmptyBorder(4, 2, 6, 2));

        final JPanel infoGrid = new JPanel(new GridBagLayout());
        int r = 0;
        gridRow(infoGrid, r++, i18n.text("plugins.details.author") + ":", plugin.author());
        gridRow(infoGrid, r++, i18n.text("plugins.details.license") + ":", plugin.license());
        gridRow(infoGrid, r++, i18n.text("plugins.details.tags") + ":", String.join(", ", targetRel.tags()));
        gridRow(infoGrid, r++, i18n.text("plugins.details.api") + ":", targetRel.turboismApi());
        gridRow(infoGrid, r++, i18n.text("plugins.details.state") + ":", formatStatusText(status));

        // Action Buttons Row
        final JPanel actions =
                new JPanel(new WrapFlowLayout(FlowLayout.LEFT, DETAIL_ACTIONS_HGAP, DETAIL_ACTIONS_VGAP));
        final JButton installOrUpdateBtn = new JButton();
        final JButton uninstallBtn = new JButton(i18n.text("market.action.uninstall"));
        final JButton toggleBtn = new JButton();
        final JButton browserBtn = new JButton(i18n.text("market.action.open-browser"));

        browserBtn.addActionListener(e -> openExternal(MARKET_BASE_URL + plugin.slug()));

        boolean isInstalled = status.type() == StatusType.INSTALLED
                || status.type() == StatusType.UPDATE_AVAILABLE
                || status.type() == StatusType.LOAD_FAILED;

        if (status.type() == StatusType.NOT_INSTALLED) {
            installOrUpdateBtn.setText(i18n.text("market.action.install"));
            installOrUpdateBtn.setEnabled(true);
        } else if (status.type() == StatusType.UPDATE_AVAILABLE) {
            installOrUpdateBtn.setText(i18n.text("market.action.update"));
            installOrUpdateBtn.setEnabled(true);
        } else {
            installOrUpdateBtn.setText(i18n.text("market.action.install"));
            installOrUpdateBtn.setEnabled(false);
        }

        if (isInstalled) {
            final boolean canUninstall =
                    !dev.turboism.internal.core.CorePluginManagement.CORE_PLUGIN_ID.equals(plugin.id());
            uninstallBtn.setEnabled(canUninstall);

            final CorePluginManagement.PluginInfo info = snapshot.installed().stream()
                    .filter(p -> p.id().equals(plugin.id()))
                    .findFirst()
                    .orElse(null);
            final boolean enabled = info == null || "ENABLED".equals(info.desiredState());
            toggleBtn.setText(enabled ? i18n.text("market.action.disable") : i18n.text("market.action.enable"));
            toggleBtn.setEnabled(true);
            toggleBtn.addActionListener(
                    e -> runOperation(plugin, () -> marketService.setEnabled(plugin.id(), !enabled)));
            actions.add(toggleBtn);
        } else {
            uninstallBtn.setEnabled(false);
        }

        installOrUpdateBtn.addActionListener(e -> {
            if (!activeOperations.isEmpty()) return;
            if (!plugin.isOfficial()) {
                // Confirm requested permissions
                if (!confirmPermissions(plugin, targetRel)) {
                    return;
                }
            }
            statusLabel.setText(i18n.format("market.status.installing", loc.name()));
            final DownloadControl control = new DownloadControl();
            currentDownload = control;
            cancelDownload.setEnabled(true);
            final long window = windowGeneration;
            final AtomicInteger lastPercent = new AtomicInteger(-1);
            runOperation(
                    plugin,
                    () -> marketService.installOrUpdate(plugin, targetRel, control, progress -> {
                        final int percent = (int) (100 * progress.receivedBytes() / progress.totalBytes());
                        if (lastPercent.getAndSet(percent) == percent) return;
                        CoreDialogs.onEdt(() -> {
                            if (window != windowGeneration || currentDownload != control || control.isCancelled())
                                return;
                            statusLabel.setText(
                                    percent == 100
                                            ? i18n.text("market.status.verifying")
                                            : i18n.format("market.status.downloading", loc.name(), percent));
                        });
                    }));
        });

        uninstallBtn.addActionListener(e -> {
            if (!activeOperations.isEmpty()) return;
            if (!uninstallConfirmer.test(loc.name())) return;
            runOperation(plugin, () -> marketService.uninstall(plugin.id()));
        });
        if (!activeOperations.isEmpty()) {
            installOrUpdateBtn.setEnabled(false);
            uninstallBtn.setEnabled(false);
            toggleBtn.setEnabled(false);
        }

        final boolean isLiked = likedPluginIds.contains(plugin.id());
        final JButton likeBtn =
                new JButton((isLiked ? "\u2665 " : "\u2661 ") + PluginMetricsClient.formatCompactCount(counts.likes()));
        if (isLiked) {
            likeBtn.setForeground(darkTheme ? LIKE_ACTIVE_DARK_FOREGROUND : LIKE_ACTIVE_FOREGROUND);
            likeBtn.setBackground(darkTheme ? LIKE_ACTIVE_DARK_BACKGROUND : LIKE_ACTIVE_BACKGROUND);
        }
        likeBtn.setEnabled(!togglingLikes.contains(plugin.id()));
        likeBtn.addActionListener(e -> togglePluginLike(plugin));

        actions.add(installOrUpdateBtn);
        if (isInstalled) {
            actions.add(uninstallBtn);
        }
        actions.add(likeBtn);
        actions.add(browserBtn);

        // BoxLayout aligns children by alignmentX; JLabel defaults to LEFT but JPanel to CENTER,
        // which shifts the badge row, grid and buttons relative to the title and summary.
        for (final JComponent part : new JComponent[] {nameLabel, metaRow, summaryLabel, infoGrid, actions}) {
            part.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        nameLabel.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        summaryLabel.setBorder(BorderFactory.createEmptyBorder(4, 6, 6, 2));

        header.add(nameLabel);
        header.add(metaRow);
        header.add(summaryLabel);
        header.add(infoGrid);
        header.add(actions);
        if (targetRel.hasTruncatedReasons()) {
            final JEditorPane notice =
                    PluginMarketReasonView.truncationNotice(i18n, MARKET_BASE_URL + plugin.slug(), this::openExternal);
            notice.setAlignmentX(Component.LEFT_ALIGNMENT);
            header.add(notice);
        }

        // README / Details
        final Color readmeFg = readmeForeground();
        final Color readmeBg = readmeBackground();
        final String fallbackReadmeHtml = PluginReadmeRenderer.render(
                "# " + loc.name() + "\n\n" + loc.summary() + "\n\n" + "[" + i18n.text("market.action.open-browser")
                        + "](" + MARKET_BASE_URL + plugin.slug() + ")",
                readmeFg,
                readmeBg);
        if (!activeOperations.contains(plugin.id()) && status.installedVersion().isPresent()) {
            readmePane.setText(PluginReadmeRenderer.render(i18n.text("market.readme.loading"), readmeFg, readmeBg));
            readmePane.setCaretPosition(0);
            final var readmeRequest = marketService.loadReadme(plugin.id()).toCompletableFuture();
            pendingReadme = readmeRequest;
            readmeRequest
                    .thenApply(readme -> readme.map(md -> PluginReadmeRenderer.render(md, readmeFg, readmeBg)))
                    .whenComplete((html, failure) -> CoreDialogs.onEdt(() -> {
                        if (generation != detailGeneration) return;
                        readmePane.setText(
                                failure == null && html != null && html.isPresent()
                                        ? html.orElseThrow()
                                        : fallbackReadmeHtml);
                        readmePane.setCaretPosition(0);
                    }));
        } else {
            readmePane.setText(fallbackReadmeHtml);
            readmePane.setCaretPosition(0);
        }

        final JScrollPane readmeScroll = new JScrollPane(readmePane);
        readmeScroll.setBorder(BorderFactory.createTitledBorder(i18n.text("plugins.details.readme")));

        detailContainer.add(header, BorderLayout.NORTH);
        detailContainer.add(readmeScroll, BorderLayout.CENTER);
        detailContainer.revalidate();
        detailContainer.repaint();
    }

    private boolean confirmPermissions(final CatalogPlugin plugin, final CatalogRelease release) {
        final JEditorPane permissions =
                PluginMarketReasonView.permissions(i18n, release, MARKET_BASE_URL + plugin.slug(), this::openExternal);
        final JScrollPane scroll = new JScrollPane(permissions);
        scroll.setPreferredSize(new Dimension(560, 320));
        final int choice = JOptionPane.showConfirmDialog(
                dialog,
                scroll,
                i18n.text("market.permission.confirm.title"),
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE);
        return choice == JOptionPane.OK_OPTION;
    }

    private void handleOperationResult(final OperationResult result) {
        if ("PLUGIN_DOWNLOAD_CANCELLED".equals(result.code())) {
            statusLabel.setText(i18n.text("market.status.cancelled"));
            return;
        }
        if (!result.accepted()) {
            statusLabel.setText(i18n.format("market.status.install-failed", result.code() + ": " + result.message()));
            return;
        }
        final String feedback = "PLUGIN_HOT_APPLIED".equals(result.code())
                ? i18n.text("market.applied")
                : i18n.text("market.restart-required");
        statusLabel.setText(feedback + " (" + result.message() + ")");
    }

    private String formatStatusText(final PluginMarketStatus status) {
        return switch (status.type()) {
            case INSTALLED ->
                i18n.text("market.state.installed") + " ("
                        + status.installedVersion().orElse("") + ")";
            case UPDATE_AVAILABLE ->
                i18n.text("market.state.update-available") + " ("
                        + status.installedVersion().orElse("") + " -> "
                        + status.targetRelease().map(CatalogRelease::version).orElse("") + ")";
            case NOT_INSTALLED -> i18n.text("market.state.not-installed");
            case INCOMPATIBLE ->
                i18n.text("market.state.incompatible") + " (" + status.reason().orElse("") + ")";
            case LOAD_FAILED ->
                i18n.text("market.state.load-failed") + " (" + status.reason().orElse("") + ")";
        };
    }

    private static void gridRow(final JPanel panel, final int row, final String label, final String value) {
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.anchor = GridBagConstraints.WEST;
        gbc.insets = new Insets(2, 6, 2, 8);
        final JLabel lbl = new JLabel(label);
        lbl.setFont(lbl.getFont().deriveFont(Font.BOLD));
        panel.add(lbl, gbc);

        gbc.gridx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        panel.add(new JLabel(value != null && !value.isBlank() ? value : "-"), gbc);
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

    private boolean isDarkTheme() {
        Color bg = UIManager.getColor("Panel.background");
        if (bg == null && detailContainer != null) {
            bg = detailContainer.getBackground();
        }
        return isDarkBackground(bg);
    }

    static boolean isDarkBackground(final Color background) {
        if (background == null) {
            return false;
        }
        final double luminance =
                0.299 * background.getRed() + 0.587 * background.getGreen() + 0.114 * background.getBlue();
        return luminance < 128.0;
    }

    private Color readmeForeground() {
        Color fg = readmePane != null ? readmePane.getForeground() : null;
        if (fg == null) {
            fg = UIManager.getColor("EditorPane.foreground");
        }
        if (fg == null) {
            fg = UIManager.getColor("Panel.foreground");
        }
        return fg != null ? fg : (isDarkTheme() ? new Color(227, 226, 230) : new Color(32, 33, 36));
    }

    private Color readmeBackground() {
        Color bg = readmePane != null ? readmePane.getBackground() : null;
        if (bg == null) {
            bg = UIManager.getColor("EditorPane.background");
        }
        if (bg == null) {
            bg = UIManager.getColor("Panel.background");
        }
        return bg != null ? bg : (isDarkTheme() ? new Color(18, 19, 22) : Color.WHITE);
    }

    private String localizeCategory(final String slug) {
        if (slug == null || slug.isBlank()) {
            return "-";
        }
        final String key = CATEGORY_KEY_PREFIX + slug;
        if (!i18n.contains(key)) {
            return slug;
        }
        final String localized = i18n.text(key);
        return localized == null || localized.isBlank() || key.equals(localized) ? slug : localized;
    }

    private void openExternal(final String url) {
        if (!linkOpener.test(url)) {
            openFailureNotifier.run();
        }
    }

    private record CategoryFilter(String slug, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record StatusTypeFilter(StatusType type, String label) {
        @Override
        public String toString() {
            return label;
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
}
