package dev.turboism.shell.shared;

import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.event.HyperlinkEvent;
import javax.swing.table.AbstractTableModel;

/**
 * Shared modal preview dialog shown before starting a bulk plugin update from Plugin Market or
 * Plugin Management. Lists pending updates with version transitions, lets users uncheck plugins to
 * skip, displays third-party permission warnings via {@link PluginMarketReasonView}, and lazily
 * loads per-version changelogs on row selection.
 */
public final class BulkUpdatePreviewDialog {
    /**
     * One pending plugin update displayed in the bulk update preview dialog.
     *
     * @param plugin catalog plugin entry
     * @param displayName localized plugin display name
     * @param installedVersion currently installed version string (may be empty)
     * @param targetRelease target catalog release to install
     * @param readmeUrl online catalog page URL for permission reason links
     */
    public record UpdateItem(
            CatalogPlugin plugin,
            String displayName,
            String installedVersion,
            CatalogRelease targetRelease,
            String readmeUrl) {
        /**
         * Creates a new {@link UpdateItem} instance.
         *
         * @param plugin the plugin
         * @param displayName the display name
         * @param installedVersion the installed version
         * @param targetRelease the target release
         * @param readmeUrl the readme url
         */
        public UpdateItem {
            Objects.requireNonNull(plugin, "plugin");
            Objects.requireNonNull(displayName, "displayName");
            installedVersion = installedVersion == null ? "" : installedVersion;
            Objects.requireNonNull(targetRelease, "targetRelease");
            readmeUrl = readmeUrl == null ? "" : readmeUrl;
        }
    }

    private static final int DIALOG_WIDTH = 860;
    private static final int DIALOG_HEIGHT = 560;
    private static final int SPLIT_DIVIDER_LOCATION = 350;
    private static final int CHECKBOX_COLUMN_WIDTH = 64;
    private static final int VERSION_COLUMN_WIDTH = 132;
    private static final int PERMISSION_BANNER_HEIGHT = 135;

    private BulkUpdatePreviewDialog() {}
    /**
     * Shows the modal bulk update preview dialog on the EDT and returns the user-selected subset
     * of updates, or {@link Optional#empty()} when cancelled.
     *
     * @param owner parent window for modality positioning
     * @param i18n localization bundle
     * @param marketService plugin market service used for async changelog fetches
     * @param catalogVersion verified catalog generation number
     * @param locale preferred display locale
     * @param items candidate updates to review
     * @param openUrl external link handler
     * @return selected updates when confirmed, or empty when cancelled
     */
    public static Optional<List<UpdateItem>> show(
            final Window owner,
            final PluginLocalization i18n,
            final PluginMarketService marketService,
            final long catalogVersion,
            final Locale locale,
            final List<UpdateItem> items,
            final Consumer<String> openUrl) {
        if (items == null || items.isEmpty()) {
            return Optional.empty();
        }
        final JDialog dialog =
                new JDialog(owner, i18n.text("market.bulk.preview.title"), Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.setSize(DIALOG_WIDTH, DIALOG_HEIGHT);
        dialog.setMinimumSize(new Dimension(680, 440));
        dialog.setLocationRelativeTo(owner);

        final AtomicBoolean confirmed = new AtomicBoolean(false);
        final PreviewPanel panel = new PreviewPanel(
                i18n,
                marketService,
                catalogVersion,
                locale,
                items,
                openUrl,
                () -> {
                    confirmed.set(true);
                    dialog.dispose();
                },
                dialog::dispose);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                panel.dispose();
            }
        });
        dialog.setContentPane(panel);
        dialog.setVisible(true);
        panel.dispose();
        if (!confirmed.get()) {
            return Optional.empty();
        }
        final List<UpdateItem> selected = panel.selectedItems();
        return selected.isEmpty() ? Optional.empty() : Optional.of(selected);
    }
    /** Embeddable preview panel backing {@link BulkUpdatePreviewDialog} and UI tests. */
    public static final class PreviewPanel extends JPanel {
        /** Localization bundle used for preview table headers and labels. */
        private final PluginLocalization i18n;
        /** Marketplace service used to fetch release changelogs on demand. */
        private final PluginMarketService marketService;
        /** Catalog version associated with the previewed update batch. */
        private final long catalogVersion;
        /** Active UI locale used when resolving localized release notes. */
        private final Locale locale;
        /** Callback that opens a selected release URL in the system browser. */
        private final Consumer<String> openUrl;
        /** Backing table model tracking selectable update items. */
        private final PreviewTableModel tableModel;
        /** Table listing candidate plugin updates and selection checkboxes. */
        private final JTable table;
        /** Container displaying permission-change warnings for the selected update. */
        private final JPanel permissionBannerContainer;
        /** Header label showing the plugin name for the displayed changelog. */
        private final JLabel changelogTitleLabel;
        /** Button that opens the selected release page in an external browser. */
        private final JButton openReleaseButton;
        /** HTML pane rendering the selected plugin's release notes. */
        private final JEditorPane changelogPane;
        /** Confirmation button that proceeds with the selected plugin updates. */
        private final JButton confirmButton;
        /** Cache of fetched changelog HTML keyed by plugin identifier. */
        private final Map<String, Optional<String>> changelogCache = new HashMap<>();
        /** Monotonic counter used to discard stale asynchronous changelog loads. */
        private long changelogGeneration;
        /** Currently in-flight asynchronous changelog fetch, if any. */
        private CompletableFuture<?> pendingChangelog;
        /** Release URL associated with the currently selected table row. */
        private String currentReleaseUrl = "";
        /** Whether this preview panel has been disposed and should ignore callbacks. */
        private boolean disposed;

        /**
         * Creates a new {@link PreviewPanel} instance.
         *
         * @param i18n the i18n
         * @param marketService the market service
         * @param catalogVersion the catalog version
         * @param locale the locale
         * @param items the items
         * @param openUrl the open url
         * @param onConfirm the on confirm
         * @param onCancel the on cancel
         */
        public PreviewPanel(
                final PluginLocalization i18n,
                final PluginMarketService marketService,
                final long catalogVersion,
                final Locale locale,
                final List<UpdateItem> items,
                final Consumer<String> openUrl,
                final Runnable onConfirm,
                final Runnable onCancel) {
            super(new BorderLayout(0, 10));
            this.i18n = Objects.requireNonNull(i18n, "i18n");
            this.marketService = Objects.requireNonNull(marketService, "marketService");
            this.catalogVersion = catalogVersion;
            this.locale = locale != null ? locale : Locale.ENGLISH;
            this.openUrl = openUrl != null ? openUrl : ignored -> {};

            final boolean dark = ShellThemeTokens.isDark();
            setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

            // Top header + optional third-party permission risk warning
            final JPanel topStack = new JPanel();
            topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
            topStack.setOpaque(false);

            final JLabel subtitle = new JLabel(i18n.text("market.bulk.preview.subtitle"));
            subtitle.setAlignmentX(LEFT_ALIGNMENT);
            subtitle.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
            topStack.add(subtitle);

            permissionBannerContainer = new JPanel(new BorderLayout());
            permissionBannerContainer.setName("market.bulk.preview.permissions");
            permissionBannerContainer.setAlignmentX(LEFT_ALIGNMENT);
            permissionBannerContainer.setOpaque(false);
            topStack.add(permissionBannerContainer);

            add(topStack, BorderLayout.NORTH);

            // Left: checkable update list
            tableModel = new PreviewTableModel(i18n, items);
            table = new JTable(tableModel);
            table.setName("market.bulk.preview.table");
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.setRowHeight(26);
            table.getColumnModel().getColumn(0).setPreferredWidth(CHECKBOX_COLUMN_WIDTH);
            table.getColumnModel().getColumn(0).setMaxWidth(CHECKBOX_COLUMN_WIDTH + 16);
            table.getColumnModel().getColumn(2).setPreferredWidth(VERSION_COLUMN_WIDTH);
            table.getSelectionModel().addListSelectionListener(event -> {
                if (!event.getValueIsAdjusting()) {
                    onRowSelected();
                }
            });
            tableModel.addTableModelListener(event -> {
                refreshPermissionBanner();
                updateConfirmButton();
            });
            final JScrollPane tableScroll = new JScrollPane(table);

            // Right: changelog preview pane
            final JPanel changelogPanel = new JPanel(new BorderLayout());
            changelogPanel.setBorder(BorderFactory.createLineBorder(ShellThemeTokens.borderColor(dark)));

            final JPanel changelogHeader = new JPanel(new BorderLayout(8, 0));
            changelogHeader.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, ShellThemeTokens.borderColor(dark)),
                    BorderFactory.createEmptyBorder(6, 10, 6, 10)));
            changelogTitleLabel = new JLabel(i18n.text("market.details.changelog"));
            changelogTitleLabel.setFont(changelogTitleLabel.getFont().deriveFont(Font.BOLD, 12f));

            openReleaseButton = new JButton(i18n.text("market.changelog.open-release"));
            openReleaseButton.setName("market.bulk.preview.open-release");
            openReleaseButton.setBorderPainted(false);
            openReleaseButton.setContentAreaFilled(false);
            openReleaseButton.setFocusPainted(false);
            openReleaseButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            openReleaseButton.setForeground(ShellThemeTokens.linkForeground(dark));
            openReleaseButton.setVisible(false);
            openReleaseButton.addActionListener(ignored -> {
                if (isSafeHttpUrl(currentReleaseUrl)) {
                    this.openUrl.accept(currentReleaseUrl);
                }
            });
            changelogHeader.add(changelogTitleLabel, BorderLayout.WEST);
            changelogHeader.add(openReleaseButton, BorderLayout.EAST);

            changelogPane = new JEditorPane("text/html", "");
            changelogPane.setName("market.bulk.preview.changelog");
            changelogPane.setEditable(false);
            changelogPane.addHyperlinkListener(event -> {
                if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED) {
                    final String target =
                            event.getURL() != null ? event.getURL().toExternalForm() : event.getDescription();
                    if (isSafeHttpUrl(target)) {
                        this.openUrl.accept(target);
                    }
                }
            });
            final JScrollPane changelogScroll = new JScrollPane(changelogPane);
            changelogScroll.setBorder(BorderFactory.createEmptyBorder());
            changelogPanel.add(changelogHeader, BorderLayout.NORTH);
            changelogPanel.add(changelogScroll, BorderLayout.CENTER);

            final JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, tableScroll, changelogPanel);
            splitPane.setDividerLocation(SPLIT_DIVIDER_LOCATION);
            splitPane.setResizeWeight(0.42);
            add(splitPane, BorderLayout.CENTER);

            // Bottom action buttons
            final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            final JButton cancelButton = new JButton(i18n.text("common.cancel"));
            cancelButton.setName("market.bulk.preview.cancel");
            cancelButton.addActionListener(ignored -> {
                if (onCancel != null) {
                    onCancel.run();
                }
            });
            confirmButton = new JButton();
            confirmButton.setName("market.bulk.preview.confirm");
            confirmButton.setBackground(ShellThemeTokens.primaryActionBackground(dark));
            confirmButton.setForeground(ShellThemeTokens.primaryActionForeground(dark));
            confirmButton.addActionListener(ignored -> {
                if (onConfirm != null) {
                    onConfirm.run();
                }
            });
            footer.add(cancelButton);
            footer.add(confirmButton);
            add(footer, BorderLayout.SOUTH);

            refreshPermissionBanner();
            updateConfirmButton();
            if (tableModel.getRowCount() > 0) {
                table.setRowSelectionInterval(0, 0);
            } else {
                renderMarkdown(i18n.text("market.bulk.preview.select-prompt"));
            }
        }

        /**
         * Handles table.
         *
         * @return the result
         */
        public JTable table() {
            return table;
        }

        /**
         * Handles changelog pane.
         *
         * @return the result
         */
        public JEditorPane changelogPane() {
            return changelogPane;
        }

        /**
         * Handles confirm button.
         *
         * @return the result
         */
        public JButton confirmButton() {
            return confirmButton;
        }

        /**
         * Handles selected items.
         *
         * @return the result
         */
        public List<UpdateItem> selectedItems() {
            return tableModel.selectedItems();
        }

        /** Handles dispose. */
        public void dispose() {
            disposed = true;
            changelogGeneration++;
            if (pendingChangelog != null) {
                pendingChangelog.cancel(false);
                pendingChangelog = null;
            }
        }

        private void updateConfirmButton() {
            final int count = tableModel.selectedCount();
            confirmButton.setText(i18n.format("market.bulk.preview.confirm", count));
            confirmButton.setEnabled(count > 0);
        }

        private void refreshPermissionBanner() {
            final List<PluginMarketReasonView.BulkPermissionItem> permissionItems = tableModel.selectedItems().stream()
                    .filter(item -> !item.plugin().isOfficial()
                            && !item.targetRelease().permissions().isEmpty())
                    .map(item -> new PluginMarketReasonView.BulkPermissionItem(
                            item.displayName(), item.targetRelease().version(), item.targetRelease(), item.readmeUrl()))
                    .toList();
            permissionBannerContainer.removeAll();
            if (permissionItems.isEmpty()) {
                permissionBannerContainer.setVisible(false);
            } else {
                final JEditorPane permissionsPane =
                        PluginMarketReasonView.bulkPermissions(i18n, permissionItems, openUrl);
                final JScrollPane scroll = new JScrollPane(permissionsPane);
                scroll.setPreferredSize(new Dimension(0, PERMISSION_BANNER_HEIGHT));
                permissionBannerContainer.add(scroll, BorderLayout.CENTER);
                permissionBannerContainer.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));
                permissionBannerContainer.setVisible(true);
            }
            permissionBannerContainer.revalidate();
            permissionBannerContainer.repaint();
        }

        private void onRowSelected() {
            if (disposed) {
                return;
            }
            final long generation = ++changelogGeneration;
            if (pendingChangelog != null) {
                pendingChangelog.cancel(false);
                pendingChangelog = null;
            }
            final int row = table.getSelectedRow();
            if (row < 0 || row >= tableModel.getRowCount()) {
                changelogTitleLabel.setText(i18n.text("market.details.changelog"));
                currentReleaseUrl = "";
                openReleaseButton.setVisible(false);
                renderMarkdown(i18n.text("market.bulk.preview.select-prompt"));
                return;
            }
            final UpdateItem item = tableModel.itemAt(row);
            changelogTitleLabel.setText(
                    item.displayName() + " — v" + item.targetRelease().version());
            currentReleaseUrl = item.targetRelease().releaseUrl() != null
                    ? item.targetRelease().releaseUrl()
                    : "";
            openReleaseButton.setVisible(isSafeHttpUrl(currentReleaseUrl));

            final String cacheKey =
                    item.plugin().id() + "::" + item.targetRelease().version();
            final Optional<String> cached = changelogCache.get(cacheKey);
            if (cached != null) {
                renderChangelogResult(item, cached);
                return;
            }

            renderMarkdown(i18n.text("market.changelog.loading"));
            final CompletableFuture<Optional<String>> request = marketService
                    .loadChangelog(catalogVersion, item.plugin(), item.targetRelease(), locale)
                    .toCompletableFuture();
            pendingChangelog = request;
            request.whenComplete((result, failure) -> CoreDialogs.onEdt(() -> {
                if (disposed || generation != changelogGeneration) {
                    return;
                }
                final Optional<String> resolved = failure == null && result != null ? result : Optional.empty();
                if (failure == null) {
                    changelogCache.put(cacheKey, resolved);
                }
                renderChangelogResult(item, resolved);
            }));
        }

        private void renderChangelogResult(final UpdateItem item, final Optional<String> changelog) {
            if (changelog.isPresent() && !changelog.get().isBlank()) {
                renderMarkdown(changelog.get());
                return;
            }
            final StringBuilder fallback = new StringBuilder("> ").append(i18n.text("market.changelog.unavailable"));
            final String releaseUrl = item.targetRelease().releaseUrl();
            if (isSafeHttpUrl(releaseUrl)) {
                fallback.append("\n\n[")
                        .append(i18n.text("market.changelog.open-release"))
                        .append("](")
                        .append(releaseUrl)
                        .append(")");
            }
            renderMarkdown(fallback.toString());
        }

        private void renderMarkdown(final String markdown) {
            final Color fg = changelogPane.getForeground() != null
                    ? changelogPane.getForeground()
                    : Objects.requireNonNullElse(UIManager.getColor("EditorPane.foreground"), Color.BLACK);
            final Color bg = changelogPane.getBackground() != null
                    ? changelogPane.getBackground()
                    : Objects.requireNonNullElse(UIManager.getColor("EditorPane.background"), Color.WHITE);
            changelogPane.setText(PluginReadmeRenderer.render(markdown, fg, bg));
            changelogPane.setCaretPosition(0);
        }

        private static boolean isSafeHttpUrl(final String url) {
            return url != null && !url.isBlank() && (url.startsWith("https://") || url.startsWith("http://"));
        }
    }

    private static final class PreviewTableModel extends AbstractTableModel {
        private final PluginLocalization i18n;
        private final List<UpdateItem> items;
        private final boolean[] selected;

        PreviewTableModel(final PluginLocalization i18n, final List<UpdateItem> items) {
            this.i18n = i18n;
            this.items = List.copyOf(items);
            this.selected = new boolean[this.items.size()];
            java.util.Arrays.fill(this.selected, true);
        }

        @Override
        public int getRowCount() {
            return items.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(final int column) {
            return switch (column) {
                case 0 -> i18n.text("market.bulk.preview.column.update");
                case 1 -> i18n.text("market.bulk.preview.column.plugin");
                case 2 -> i18n.text("market.bulk.preview.column.version");
                default -> "";
            };
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(final int rowIndex, final int columnIndex) {
            return columnIndex == 0;
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final UpdateItem item = items.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> selected[rowIndex];
                case 1 -> item.displayName();
                case 2 -> formatVersionTransition(item);
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
            if (columnIndex == 0 && aValue instanceof Boolean checked) {
                if (selected[rowIndex] != checked) {
                    selected[rowIndex] = checked;
                    fireTableCellUpdated(rowIndex, columnIndex);
                }
            }
        }

        UpdateItem itemAt(final int rowIndex) {
            return items.get(rowIndex);
        }

        int selectedCount() {
            int count = 0;
            for (boolean checked : selected) {
                if (checked) {
                    count++;
                }
            }
            return count;
        }

        List<UpdateItem> selectedItems() {
            final List<UpdateItem> result = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                if (selected[i]) {
                    result.add(items.get(i));
                }
            }
            return List.copyOf(result);
        }

        private static String formatVersionTransition(final UpdateItem item) {
            final String target = "v" + item.targetRelease().version();
            if (item.installedVersion().isBlank()) {
                return target;
            }
            return "v" + item.installedVersion() + " \u2192 " + target;
        }
    }
}
