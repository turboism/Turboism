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
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.net.URI;
import java.util.ArrayList;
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
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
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
    private static final Color LIKE_ACTIVE_FOREGROUND = new Color(190, 18, 60);
    private static final Color LIKE_ACTIVE_BACKGROUND = new Color(255, 241, 242);
    private static final Color METRIC_MUTED_FOREGROUND = new Color(90, 96, 110);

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
    private JLabel pluginStatsLabel;

    private JTextField searchField;
    private JComboBox<String> categoryCombo;
    private JComboBox<String> tagCombo;
    private JComboBox<String> authorCombo;
    private JComboBox<StatusTypeFilter> statusCombo;
    private JComboBox<String> runtimeCombo;

    private JLabel statusLabel;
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

    PluginMarketWindow(
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final CorePluginManagement plugins,
            final Locale currentLocale) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.marketService = Objects.requireNonNull(marketService, "marketService");
        Objects.requireNonNull(plugins, "plugins");
        this.currentLocale = currentLocale != null ? currentLocale : Locale.getDefault();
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
        final JToggleButton allBtn = new JToggleButton(i18n.text("market.filter.quick.all"), true);
        final JToggleButton installedBtn = new JToggleButton(i18n.text("market.filter.quick.installed"), false);
        final JToggleButton notInstalledBtn = new JToggleButton(i18n.text("market.filter.quick.not-installed"), false);

        final ButtonGroup quickGroup = new ButtonGroup();
        quickGroup.add(allBtn);
        quickGroup.add(installedBtn);
        quickGroup.add(notInstalledBtn);

        allBtn.addActionListener(e -> {
            quickFilter = QuickStatusFilter.ALL;
            applyFilters();
        });
        installedBtn.addActionListener(e -> {
            quickFilter = QuickStatusFilter.INSTALLED;
            applyFilters();
        });
        notInstalledBtn.addActionListener(e -> {
            quickFilter = QuickStatusFilter.NOT_INSTALLED;
            applyFilters();
        });

        quickFilterPanel.add(allBtn);
        quickFilterPanel.add(installedBtn);
        quickFilterPanel.add(notInstalledBtn);

        table = new JTable(tableModel);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(28);
        table.getTableHeader().setReorderingAllowed(false);

        sorter = new TableRowSorter<>(tableModel);
        sorter.addRowSorterListener(e -> updateStatsLabel());
        table.setRowSorter(sorter);

        table.getColumnModel().getColumn(0).setPreferredWidth(180);
        table.getColumnModel().getColumn(1).setPreferredWidth(70);
        table.getColumnModel().getColumn(2).setPreferredWidth(100);
        table.getColumnModel().getColumn(3).setPreferredWidth(120);
        table.getColumnModel().getColumn(4).setPreferredWidth(80);
        table.getColumnModel().getColumn(5).setPreferredWidth(130);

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

        categoryCombo = new JComboBox<>(new String[] {i18n.text("market.state.all")});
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
        statusCombo.addActionListener(e -> applyFilters());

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
        readmePane.setCaretPosition(0);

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
        statusLabel = new JLabel(" ");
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
        bottomActions.add(cancelDownload);
        bottomBar.add(statusLabel, BorderLayout.WEST);
        bottomBar.add(bottomActions, BorderLayout.EAST);

        win.add(topFilter, BorderLayout.NORTH);
        win.add(splitPane, BorderLayout.CENTER);
        win.add(bottomBar, BorderLayout.SOUTH);
        return win;
    }

    private void refreshCatalog(final boolean forceNetwork) {
        final long generation = ++refreshGeneration;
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
                        statusLabel.setText(i18n.text("market.status.error") + ": " + err.getMessage());
                    });
                    return null;
                });
    }

    private void applySnapshot(final MarketSnapshot value, final String feedback) {
        final String selection = selectedPlugin == null ? null : selectedPlugin.id();
        snapshot = value;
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
        final long generation = ++refreshGeneration;
        final long window = windowGeneration;
        updateDetailPane(selectedPlugin);
        try {
            action.get()
                    .whenComplete((result, failure) -> CoreDialogs.onEdt(() -> {
                        activeOperations.remove(plugin.id());
                        currentDownload = null;
                        if (cancelDownload != null) cancelDownload.setEnabled(false);
                        if (window != windowGeneration) return;
                        if (generation != refreshGeneration) {
                            if (selectedPlugin != null && selectedPlugin.id().equals(plugin.id()))
                                updateDetailPane(selectedPlugin);
                            return;
                        }
                        if (failure != null) {
                            statusLabel.setText(i18n.format("market.status.install-failed", failure.getMessage()));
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
                                        if (refreshFailure == null) applySnapshot(value, feedback);
                                        else statusLabel.setText(feedback + " — " + refreshFailure.getMessage());
                                    }));
                        }
                    }));
        } catch (RuntimeException failure) {
            activeOperations.remove(plugin.id());
            currentDownload = null;
            if (cancelDownload != null) cancelDownload.setEnabled(false);
            statusLabel.setText(i18n.format("market.status.install-failed", failure.getMessage()));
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
        updateCombo(categoryCombo, categories, allText);
        updateCombo(tagCombo, tags, allText);
        updateCombo(authorCombo, authors, allText);
        if (dialog != null) {
            dialog.getContentPane().revalidate();
            dialog.getContentPane().repaint();
        }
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
        final String selCategory = (String) categoryCombo.getSelectedItem();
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
                if (selCategory != null && !allText.equals(selCategory)) {
                    final boolean catMatches = plugin.releases().stream()
                            .anyMatch(r -> r.category().equals(selCategory));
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
            detailContainer.revalidate();
            detailContainer.repaint();
            return;
        }

        final CatalogPluginLocalized loc = PluginMarketService.localizePlugin(plugin, currentLocale);
        final PluginMarketStatus status = snapshot.statuses().get(plugin.id());

        final JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));

        final JLabel nameLabel = new JLabel(loc.name());
        nameLabel.setFont(nameLabel.getFont().deriveFont(Font.BOLD, 18f));

        final JPanel metaRow = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, DETAIL_META_HGAP, DETAIL_META_VGAP));
        final JLabel trustBadge =
                new JLabel(plugin.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party"));
        trustBadge.setOpaque(true);
        trustBadge.setBackground(plugin.isOfficial() ? new Color(220, 245, 230) : new Color(245, 235, 220));
        trustBadge.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));

        final CatalogRelease targetRel =
                status.targetRelease().orElse(plugin.releases().get(0));
        final JLabel versionLabel = new JLabel("v" + targetRel.version());
        final JLabel categoryLabel = new JLabel("[" + targetRel.category() + "]");

        final JLabel hotReloadBadge = new JLabel(
                targetRel.hotReload()
                        ? i18n.text("market.hot-reload.supported")
                        : i18n.text("market.hot-reload.restart-required"));
        hotReloadBadge.setForeground(targetRel.hotReload() ? new Color(30, 130, 60) : new Color(150, 70, 30));

        metaRow.add(trustBadge);
        metaRow.add(versionLabel);
        metaRow.add(categoryLabel);
        metaRow.add(hotReloadBadge);

        final MetricCounts counts = metricsById.getOrDefault(plugin.id(), MetricCounts.ZERO);
        final JLabel downloadsMetricLabel =
                new JLabel("\u2193 " + PluginMetricsClient.formatCompactCount(counts.downloads()));
        downloadsMetricLabel.setForeground(METRIC_MUTED_FOREGROUND);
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

        browserBtn.addActionListener(e -> openUrl(MARKET_BASE_URL + plugin.slug()));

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

        uninstallBtn.addActionListener(e -> runOperation(plugin, () -> marketService.uninstall(plugin.id())));
        if (!activeOperations.isEmpty()) {
            installOrUpdateBtn.setEnabled(false);
            uninstallBtn.setEnabled(false);
            toggleBtn.setEnabled(false);
        }

        final boolean isLiked = likedPluginIds.contains(plugin.id());
        final JButton likeBtn =
                new JButton((isLiked ? "\u2665 " : "\u2661 ") + PluginMetricsClient.formatCompactCount(counts.likes()));
        if (isLiked) {
            likeBtn.setForeground(LIKE_ACTIVE_FOREGROUND);
            likeBtn.setBackground(LIKE_ACTIVE_BACKGROUND);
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
            final JEditorPane notice = PluginMarketReasonView.truncationNotice(
                    i18n, MARKET_BASE_URL + plugin.slug(), PluginMarketWindow::openUrl);
            notice.setAlignmentX(Component.LEFT_ALIGNMENT);
            header.add(notice);
        }

        // README / Details
        final String readmeHtml = PluginReadmeRenderer.render("# " + loc.name() + "\n\n" + loc.summary() + "\n\n" + "["
                + i18n.text("market.action.open-browser") + "](" + MARKET_BASE_URL + plugin.slug() + ")");
        readmePane.setText(readmeHtml);
        readmePane.setCaretPosition(0);
        if (!activeOperations.contains(plugin.id()) && status.installedVersion().isPresent()) {
            final var readmeRequest = marketService.loadReadme(plugin.id()).toCompletableFuture();
            pendingReadme = readmeRequest;
            readmeRequest
                    .thenApply(readme -> readme.map(PluginReadmeRenderer::render))
                    .thenAccept(html -> CoreDialogs.onEdt(() -> {
                        if (generation != detailGeneration || html.isEmpty()) return;
                        readmePane.setText(html.orElseThrow());
                        readmePane.setCaretPosition(0);
                    }))
                    .exceptionally(ignored -> null);
        }

        final JScrollPane readmeScroll = new JScrollPane(readmePane);
        readmeScroll.setBorder(BorderFactory.createTitledBorder(i18n.text("plugins.details.readme")));

        detailContainer.add(header, BorderLayout.NORTH);
        detailContainer.add(readmeScroll, BorderLayout.CENTER);
        detailContainer.revalidate();
        detailContainer.repaint();
    }

    private boolean confirmPermissions(final CatalogPlugin plugin, final CatalogRelease release) {
        final JEditorPane permissions = PluginMarketReasonView.permissions(
                i18n, release, MARKET_BASE_URL + plugin.slug(), PluginMarketWindow::openUrl);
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

    private static void openUrl(final String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception ignored) {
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
            i18n.text("market.title"), // Official vs Third party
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
                case 3 -> st.targetRelease().map(CatalogRelease::category).orElse("-");
                case 4 -> p.author();
                case 5 -> p.isOfficial() ? i18n.text("market.official") : i18n.text("market.third-party");
                case 6 -> formatStatusText(st);
                default -> "";
            };
        }
    }
}
