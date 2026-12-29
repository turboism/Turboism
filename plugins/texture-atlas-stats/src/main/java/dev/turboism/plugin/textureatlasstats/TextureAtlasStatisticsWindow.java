package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensityStatus;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;

/**
 * Standalone modeless Swing window displaying texture-atlas page occupancy and texel density
 * diagnostics.
 *
 * <p>Parents itself to the active modal texture-atlas editor dialog so users can inspect and sort
 * metrics alongside the editor without modality blocking.</p>
 */
final class TextureAtlasStatisticsWindow {

    private static final int WINDOW_WIDTH = 740;
    private static final int WINDOW_HEIGHT = 520;
    private static final int WINDOW_MIN_WIDTH = 560;
    private static final int WINDOW_MIN_HEIGHT = 400;
    private static final int ROOT_PADDING = 12;
    private static final int SECTION_GAP = 10;
    private static final int CARD_GRID_COLS = 2;
    private static final int CARD_GRID_GAP = 8;
    private static final int CARD_PADDING_V = 8;
    private static final int CARD_PADDING_H = 10;
    private static final int FILTER_GAP = 8;
    private static final int SEARCH_COLUMNS = 18;
    private static final int TABLE_ROW_HEIGHT = 24;
    private static final int STATUS_COL_WIDTH = 76;
    private static final int SIZE_COL_WIDTH = 104;
    private static final int SCALE_COL_WIDTH = 84;
    private static final int DENSITY_COL_WIDTH = 112;
    private static final int PAGE_RES_COL_WIDTH = 120;
    private static final int PAGE_COUNT_COL_WIDTH = 96;
    private static final int PAGE_OCC_COL_WIDTH = 110;
    private static final float TITLE_FONT_SIZE = 11f;
    private static final float VALUE_FONT_SIZE = 13f;
    private static final double PERCENT_SCALE = 100.0;
    private static final String ESCAPE_ACTION_KEY = "texture-atlas-stats.window.escape";
    private static final String ONE_DECIMAL_FORMAT = "%.1f";
    private static final String TWO_DECIMAL_FORMAT = "%.2f";
    private static final String PAGE_VALUE_FORMAT = "%s (%dx%d) - %s%%";
    private static final String DENSITY_VALUE_FORMAT = "%s / %s / %s px/u";
    private static final String NO_DATA = "-";

    private static final String KEY_WINDOW_TITLE = "texture-atlas-stats.window.title";
    private static final String KEY_UNAVAILABLE = "texture-atlas-stats.unavailable";
    private static final String KEY_DENSITY_BALANCED = "texture-atlas-stats.density.balanced";
    private static final String KEY_STATUS_UNDER = "texture-atlas-stats.status.under";
    private static final String KEY_STATUS_BALANCED = "texture-atlas-stats.status.balanced";
    private static final String KEY_STATUS_OVER = "texture-atlas-stats.status.over";
    private static final String KEY_CARD_IMAGES = "texture-atlas-stats.window.card.images";
    private static final String KEY_CARD_IMAGES_VALUE = "texture-atlas-stats.window.card.images.value";
    private static final String KEY_CARD_PAGE = "texture-atlas-stats.window.card.page";
    private static final String KEY_CARD_DENSITY = "texture-atlas-stats.window.card.density";
    private static final String KEY_CARD_BALANCE = "texture-atlas-stats.window.card.balance";
    private static final String KEY_CARD_BALANCE_LOW = "texture-atlas-stats.window.card.balance.low";
    private static final String KEY_CARD_BALANCE_OK = "texture-atlas-stats.window.card.balance.ok";
    private static final String KEY_CARD_BALANCE_HIGH = "texture-atlas-stats.window.card.balance.high";
    private static final String BALANCE_SEPARATOR = " / ";
    private static final String KEY_TAB_DENSITY = "texture-atlas-stats.window.tab.density";
    private static final String KEY_TAB_PAGES = "texture-atlas-stats.window.tab.pages";
    private static final String KEY_FILTER_IMBALANCED = "texture-atlas-stats.window.filter.imbalanced";
    private static final String KEY_FILTER_SEARCH = "texture-atlas-stats.window.filter.search";
    private static final String KEY_COL_STATUS = "texture-atlas-stats.window.col.status";
    private static final String KEY_COL_MESH = "texture-atlas-stats.window.col.mesh";
    private static final String KEY_COL_SIZE = "texture-atlas-stats.window.col.size";
    private static final String KEY_COL_SCALE = "texture-atlas-stats.window.col.scale";
    private static final String KEY_COL_DENSITY = "texture-atlas-stats.window.col.density";
    private static final String KEY_COL_PAGE = "texture-atlas-stats.window.col.page";
    private static final String KEY_COL_RESOLUTION = "texture-atlas-stats.window.col.resolution";
    private static final String KEY_COL_ITEMS = "texture-atlas-stats.window.col.items";
    private static final String KEY_COL_OCCUPANCY = "texture-atlas-stats.window.col.occupancy";
    private static final String KEY_PAGE_ACTIVE_FORMAT = "texture-atlas-stats.window.page.active";
    private static final String KEY_BUTTON_REFRESH = "texture-atlas-stats.window.button.refresh";
    private static final String KEY_BUTTON_CLOSE = "texture-atlas-stats.window.button.close";

    private static final int COL_STATUS = 0;
    private static final int COL_MESH = 1;
    private static final int COL_SIZE = 2;
    private static final int COL_SCALE = 3;
    private static final int COL_DENSITY = 4;

    private static final int PAGE_COL_NAME = 0;
    private static final int PAGE_COL_RESOLUTION = 1;
    private static final int PAGE_COL_ITEMS = 2;
    private static final int PAGE_COL_OCCUPANCY = 3;

    private final PluginLocalization i18n;
    private final Runnable refreshAction;
    private final Runnable onClosed;
    private final JDialog dialog;
    private final JLabel imagesValueLabel;
    private final JLabel pageValueLabel;
    private final JLabel densityValueLabel;
    private final JLabel balanceEmptyLabel;
    private final JLabel balanceLowLabel;
    private final JLabel balanceOkLabel;
    private final JLabel balanceHighLabel;
    private final JPanel balanceValuesPanel;
    private final JLabel densityStatusLabel;
    private final JCheckBox imbalancedOnlyCheckBox;
    private final JTextField searchField;
    private final DensityTableModel densityModel;
    private final PagesTableModel pagesModel;
    private TextureAtlasStatisticsSnapshot latestSnapshot;
    private boolean disposed;

    private TextureAtlasStatisticsWindow(
            final JDialog dialog,
            final PluginLocalization i18n,
            final Runnable refreshAction,
            final Runnable onClosed) {
        this.dialog = dialog;
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.refreshAction = Objects.requireNonNull(refreshAction, "refreshAction");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        this.imagesValueLabel = createValueLabel();
        this.pageValueLabel = createValueLabel();
        this.densityValueLabel = createValueLabel();
        this.balanceEmptyLabel = createValueLabel();
        this.balanceLowLabel = createColoredValueLabel(TurboismThemeTokens.warningForeground());
        this.balanceOkLabel = createColoredValueLabel(TurboismThemeTokens.successForeground());
        this.balanceHighLabel = createColoredValueLabel(TurboismThemeTokens.errorForeground());
        this.balanceValuesPanel = createBalanceValuesPanel(balanceLowLabel, balanceOkLabel, balanceHighLabel);
        this.densityStatusLabel = new JLabel();
        this.imbalancedOnlyCheckBox = new JCheckBox(i18n.text(KEY_FILTER_IMBALANCED), true);
        this.searchField = new JTextField(SEARCH_COLUMNS);
        this.densityModel = new DensityTableModel(i18n);
        this.pagesModel = new PagesTableModel(i18n);
        buildUi();
    }

    /**
     * Opens a new standalone statistics window, or returns {@code null} in a headless JVM.
     *
     * @param i18n plugin localization bundle
     * @param refreshAction callback invoked when the user presses Refresh
     * @param onClosed callback invoked once when the window closes
     * @return created window wrapper, or {@code null} when headless
     */
    static TextureAtlasStatisticsWindow create(
            final PluginLocalization i18n, final Runnable refreshAction, final Runnable onClosed) {
        final Window owner = resolveOwnerWindow();
        final JDialog dialog = TurboismWindowFactory.dialog(owner, i18n.text(KEY_WINDOW_TITLE), false);
        if (dialog == null) {
            return null;
        }
        final TextureAtlasStatisticsWindow window =
                new TextureAtlasStatisticsWindow(dialog, i18n, refreshAction, onClosed);
        dialog.setLocationRelativeTo(owner);
        return window;
    }

    void showAndFocus() {
        if (disposed) {
            return;
        }
        if (!dialog.isVisible()) {
            dialog.setVisible(true);
        }
        dialog.toFront();
        dialog.requestFocus();
    }

    boolean isShowing() {
        return !disposed && dialog.isShowing();
    }

    void update(final TextureAtlasStatisticsSnapshot snapshot) {
        if (disposed || snapshot == null) {
            return;
        }
        latestSnapshot = snapshot;
        if (!snapshot.available()) {
            final String unavailable = i18n.text(KEY_UNAVAILABLE);
            imagesValueLabel.setText(unavailable);
            pageValueLabel.setText(NO_DATA);
            densityValueLabel.setText(NO_DATA);
            showEmptyBalance();
            densityStatusLabel.setText(unavailable);
            densityModel.setEntries(List.of());
            pagesModel.setPages(List.of(), Optional.empty());
            return;
        }

        imagesValueLabel.setText(
                i18n.format(KEY_CARD_IMAGES_VALUE, snapshot.totalModelImages(), snapshot.currentPageModelImages()));

        if (snapshot.activePage().isPresent()) {
            final TextureAtlasEditorPage active = snapshot.activePage().get();
            pageValueLabel.setText(String.format(
                    Locale.ROOT,
                    PAGE_VALUE_FORMAT,
                    displayPageName(active),
                    active.width(),
                    active.height(),
                    formatOneDecimal(active.occupancyRatio() * PERCENT_SCALE)));
        } else {
            pageValueLabel.setText(NO_DATA);
        }

        final TexelDensitySummary density = snapshot.densitySummary();
        if (density != null && density.evaluatedCount() > 0) {
            densityValueLabel.setText(String.format(
                    Locale.ROOT,
                    DENSITY_VALUE_FORMAT,
                    formatTwoDecimals(density.min()),
                    formatTwoDecimals(density.median()),
                    formatTwoDecimals(density.max())));
            showBalanceCounts(density.underSampledCount(), density.balancedCount(), density.overSampledCount());
        } else {
            densityValueLabel.setText(NO_DATA);
            showEmptyBalance();
        }

        pagesModel.setPages(snapshot.pages(), snapshot.activePage());
        applyDensityFilter();
    }

    void close() {
        if (disposed) {
            return;
        }
        disposed = true;
        dialog.dispose();
    }

    private void buildUi() {
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setMinimumSize(new Dimension(WINDOW_MIN_WIDTH, WINDOW_MIN_HEIGHT));
        dialog.setPreferredSize(new Dimension(WINDOW_WIDTH, WINDOW_HEIGHT));
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(final WindowEvent event) {
                if (!disposed) {
                    disposed = true;
                    onClosed.run();
                }
            }
        });
        dialog.getRootPane()
                .registerKeyboardAction(
                        ignored -> dialog.dispose(),
                        ESCAPE_ACTION_KEY,
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);

        final JPanel root = new JPanel(new BorderLayout(0, SECTION_GAP));
        root.setBorder(BorderFactory.createEmptyBorder(ROOT_PADDING, ROOT_PADDING, ROOT_PADDING, ROOT_PADDING));
        root.add(buildSummaryGrid(), BorderLayout.NORTH);
        root.add(buildTabs(), BorderLayout.CENTER);
        root.add(buildFooterBar(), BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.pack();
    }

    private JPanel buildSummaryGrid() {
        final JPanel grid = new JPanel(new GridLayout(0, CARD_GRID_COLS, CARD_GRID_GAP, CARD_GRID_GAP));
        grid.setOpaque(false);
        grid.add(createMetricCard(i18n.text(KEY_CARD_IMAGES), imagesValueLabel));
        grid.add(createMetricCard(i18n.text(KEY_CARD_PAGE), pageValueLabel));
        grid.add(createMetricCard(i18n.text(KEY_CARD_DENSITY), densityValueLabel));
        grid.add(createMetricCard(i18n.text(KEY_CARD_BALANCE), buildBalanceValueContainer()));
        return grid;
    }

    private JPanel buildBalanceValueContainer() {
        final JPanel container = new JPanel(new BorderLayout());
        container.setOpaque(false);
        balanceValuesPanel.setVisible(false);
        container.add(balanceEmptyLabel, BorderLayout.WEST);
        container.add(balanceValuesPanel, BorderLayout.CENTER);
        return container;
    }

    private void showEmptyBalance() {
        balanceEmptyLabel.setText(NO_DATA);
        balanceEmptyLabel.setVisible(true);
        balanceValuesPanel.setVisible(false);
    }

    private void showBalanceCounts(final int under, final int balanced, final int over) {
        balanceLowLabel.setText(i18n.format(KEY_CARD_BALANCE_LOW, under));
        balanceOkLabel.setText(i18n.format(KEY_CARD_BALANCE_OK, balanced));
        balanceHighLabel.setText(i18n.format(KEY_CARD_BALANCE_HIGH, over));
        balanceEmptyLabel.setVisible(false);
        balanceValuesPanel.setVisible(true);
    }

    private JPanel createMetricCard(final String title, final JComponent valueComponent) {
        final JPanel card = new JPanel(new BorderLayout(0, 4));
        card.setBackground(TurboismThemeTokens.cardBackground());
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(CARD_PADDING_V, CARD_PADDING_H, CARD_PADDING_V, CARD_PADDING_H)));
        final JLabel titleLabel = new JLabel(title);
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.PLAIN, TITLE_FONT_SIZE));
        titleLabel.setForeground(TurboismThemeTokens.textMuted());
        card.add(titleLabel, BorderLayout.NORTH);
        card.add(valueComponent, BorderLayout.CENTER);
        return card;
    }

    private JTabbedPane buildTabs() {
        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(i18n.text(KEY_TAB_DENSITY), buildDensityTab());
        tabs.addTab(i18n.text(KEY_TAB_PAGES), buildPagesTab());
        return tabs;
    }

    private JPanel buildDensityTab() {
        final JPanel panel = new JPanel(new BorderLayout(0, FILTER_GAP));
        panel.setBorder(BorderFactory.createEmptyBorder(FILTER_GAP, 0, 0, 0));

        final JPanel controls = new JPanel(new BorderLayout(FILTER_GAP, 0));
        controls.setOpaque(false);
        imbalancedOnlyCheckBox.addActionListener(ignored -> applyDensityFilter());
        controls.add(imbalancedOnlyCheckBox, BorderLayout.WEST);

        final JPanel searchPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, FILTER_GAP, 0));
        searchPanel.setOpaque(false);
        searchPanel.add(new JLabel(i18n.text(KEY_FILTER_SEARCH)));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                applyDensityFilter();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                applyDensityFilter();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                applyDensityFilter();
            }
        });
        searchPanel.add(searchField);
        controls.add(searchPanel, BorderLayout.EAST);

        final JTable table = new JTable(densityModel);
        table.setRowHeight(TABLE_ROW_HEIGHT);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(false);
        table.setRowSorter(new TableRowSorter<>(densityModel));
        table.setFillsViewportHeight(true);

        table.getColumnModel().getColumn(COL_STATUS).setPreferredWidth(STATUS_COL_WIDTH);
        table.getColumnModel().getColumn(COL_STATUS).setMaxWidth(STATUS_COL_WIDTH + 24);
        table.getColumnModel().getColumn(COL_STATUS).setCellRenderer(new StatusCellRenderer(i18n));
        table.getColumnModel().getColumn(COL_SIZE).setPreferredWidth(SIZE_COL_WIDTH);
        table.getColumnModel().getColumn(COL_SIZE).setCellRenderer(rightAlignedRenderer());
        table.getColumnModel().getColumn(COL_SCALE).setPreferredWidth(SCALE_COL_WIDTH);
        table.getColumnModel()
                .getColumn(COL_SCALE)
                .setCellRenderer(new FormattedDoubleRenderer(TWO_DECIMAL_FORMAT, "x"));
        table.getColumnModel().getColumn(COL_DENSITY).setPreferredWidth(DENSITY_COL_WIDTH);
        table.getColumnModel()
                .getColumn(COL_DENSITY)
                .setCellRenderer(new FormattedDoubleRenderer(TWO_DECIMAL_FORMAT, ""));

        densityStatusLabel.setForeground(TurboismThemeTokens.textMuted());
        densityStatusLabel.setFont(densityStatusLabel.getFont().deriveFont(Font.PLAIN, TITLE_FONT_SIZE));

        panel.add(controls, BorderLayout.NORTH);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        panel.add(densityStatusLabel, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildPagesTab() {
        final JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(FILTER_GAP, 0, 0, 0));

        final JTable table = new JTable(pagesModel);
        table.setRowHeight(TABLE_ROW_HEIGHT);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowSorter(new TableRowSorter<>(pagesModel));
        table.setFillsViewportHeight(true);

        table.getColumnModel().getColumn(PAGE_COL_RESOLUTION).setPreferredWidth(PAGE_RES_COL_WIDTH);
        table.getColumnModel().getColumn(PAGE_COL_RESOLUTION).setCellRenderer(rightAlignedRenderer());
        table.getColumnModel().getColumn(PAGE_COL_ITEMS).setPreferredWidth(PAGE_COUNT_COL_WIDTH);
        table.getColumnModel().getColumn(PAGE_COL_ITEMS).setCellRenderer(rightAlignedRenderer());
        table.getColumnModel().getColumn(PAGE_COL_OCCUPANCY).setPreferredWidth(PAGE_OCC_COL_WIDTH);
        table.getColumnModel()
                .getColumn(PAGE_COL_OCCUPANCY)
                .setCellRenderer(new FormattedDoubleRenderer(ONE_DECIMAL_FORMAT, "%"));

        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        return panel;
    }

    private JPanel buildFooterBar() {
        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, FILTER_GAP, 0));
        footer.setOpaque(false);
        final JButton refreshButton = new JButton(i18n.text(KEY_BUTTON_REFRESH));
        refreshButton.addActionListener(ignored -> refreshAction.run());
        final JButton closeButton = new JButton(i18n.text(KEY_BUTTON_CLOSE));
        closeButton.addActionListener(ignored -> dialog.dispose());
        footer.add(refreshButton);
        footer.add(closeButton);
        return footer;
    }

    private void applyDensityFilter() {
        final TextureAtlasStatisticsSnapshot snapshot = latestSnapshot;
        if (snapshot == null || !snapshot.available()) {
            densityModel.setEntries(List.of());
            return;
        }
        final TexelDensitySummary summary = snapshot.densitySummary();
        if (summary == null || summary.evaluatedCount() == 0) {
            densityModel.setEntries(List.of());
            densityStatusLabel.setText(NO_DATA);
            return;
        }
        final boolean imbalancedOnly = imbalancedOnlyCheckBox.isSelected();
        final String query = searchField.getText().trim().toLowerCase(Locale.ROOT);
        final List<ArtMeshTexelDensity> source = imbalancedOnly ? summary.outliers() : summary.entries();
        final List<ArtMeshTexelDensity> filtered = new ArrayList<>(source.size());
        for (final ArtMeshTexelDensity entry : source) {
            if (query.isEmpty() || entry.artMeshName().toLowerCase(Locale.ROOT).contains(query)) {
                filtered.add(entry);
            }
        }
        densityModel.setEntries(filtered);
        if (summary.outliers().isEmpty()) {
            densityStatusLabel.setText(i18n.text(KEY_DENSITY_BALANCED));
        } else {
            densityStatusLabel.setText("");
        }
    }

    private static JLabel createValueLabel() {
        return createColoredValueLabel(TurboismThemeTokens.textPrimary());
    }

    private static JLabel createColoredValueLabel(final Color color) {
        final JLabel label = new JLabel(NO_DATA);
        label.setFont(label.getFont().deriveFont(Font.BOLD, VALUE_FONT_SIZE));
        label.setForeground(color);
        return label;
    }

    private static JPanel createBalanceValuesPanel(
            final JLabel lowLabel, final JLabel okLabel, final JLabel highLabel) {
        final JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        panel.setOpaque(false);
        panel.add(lowLabel);
        panel.add(createBalanceSeparator());
        panel.add(okLabel);
        panel.add(createBalanceSeparator());
        panel.add(highLabel);
        return panel;
    }

    private static JLabel createBalanceSeparator() {
        final JLabel separator = new JLabel(BALANCE_SEPARATOR);
        separator.setFont(separator.getFont().deriveFont(Font.PLAIN, VALUE_FONT_SIZE));
        separator.setForeground(TurboismThemeTokens.textMuted());
        return separator;
    }

    private static DefaultTableCellRenderer rightAlignedRenderer() {
        final DefaultTableCellRenderer renderer = new DefaultTableCellRenderer();
        renderer.setHorizontalAlignment(SwingConstants.RIGHT);
        return renderer;
    }

    private static Window resolveOwnerWindow() {
        final Window active =
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (active != null && active.isShowing()) {
            return active;
        }
        return TurboismWindowFactory.editorOwner();
    }

    private static String displayPageName(final TextureAtlasEditorPage page) {
        final String name = page.name();
        return (name == null || name.isBlank()) ? String.valueOf(page.pageIndex()) : name;
    }

    private static String formatOneDecimal(final double value) {
        return String.format(Locale.ROOT, ONE_DECIMAL_FORMAT, value);
    }

    private static String formatTwoDecimals(final double value) {
        return String.format(Locale.ROOT, TWO_DECIMAL_FORMAT, value);
    }

    private static String statusLabel(final TexelDensityStatus status, final PluginLocalization i18n) {
        return switch (status) {
            case UNDER_SAMPLED -> i18n.text(KEY_STATUS_UNDER);
            case BALANCED -> i18n.text(KEY_STATUS_BALANCED);
            case OVER_SAMPLED -> i18n.text(KEY_STATUS_OVER);
        };
    }

    private static final class DensityTableModel extends AbstractTableModel {
        private final String[] columns;
        private List<ArtMeshTexelDensity> rows = List.of();

        private DensityTableModel(final PluginLocalization i18n) {
            this.columns = new String[] {
                i18n.text(KEY_COL_STATUS),
                i18n.text(KEY_COL_MESH),
                i18n.text(KEY_COL_SIZE),
                i18n.text(KEY_COL_SCALE),
                i18n.text(KEY_COL_DENSITY)
            };
        }

        private void setEntries(final List<ArtMeshTexelDensity> next) {
            rows = List.copyOf(next);
            fireTableDataChanged();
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
            return switch (columnIndex) {
                case COL_STATUS -> TexelDensityStatus.class;
                case COL_SCALE, COL_DENSITY -> Double.class;
                default -> String.class;
            };
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final ArtMeshTexelDensity entry = rows.get(rowIndex);
            return switch (columnIndex) {
                case COL_STATUS -> entry.status();
                case COL_MESH -> entry.artMeshName();
                case COL_SIZE -> entry.textureWidth() + " x " + entry.textureHeight();
                case COL_SCALE -> entry.atlasScale();
                case COL_DENSITY -> entry.effectiveTexelsPerCanvasUnit();
                default -> "";
            };
        }
    }

    private static final class PagesTableModel extends AbstractTableModel {
        private final PluginLocalization i18n;
        private final String[] columns;
        private List<TextureAtlasEditorPage> rows = List.of();
        private int activeIndex = -1;

        private PagesTableModel(final PluginLocalization i18n) {
            this.i18n = i18n;
            this.columns = new String[] {
                i18n.text(KEY_COL_PAGE),
                i18n.text(KEY_COL_RESOLUTION),
                i18n.text(KEY_COL_ITEMS),
                i18n.text(KEY_COL_OCCUPANCY)
            };
        }

        private void setPages(
                final List<TextureAtlasEditorPage> next, final Optional<TextureAtlasEditorPage> activePage) {
            rows = List.copyOf(next);
            activeIndex = activePage.map(TextureAtlasEditorPage::pageIndex).orElse(-1);
            fireTableDataChanged();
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
            return switch (columnIndex) {
                case PAGE_COL_ITEMS -> Integer.class;
                case PAGE_COL_OCCUPANCY -> Double.class;
                default -> String.class;
            };
        }

        @Override
        public Object getValueAt(final int rowIndex, final int columnIndex) {
            final TextureAtlasEditorPage page = rows.get(rowIndex);
            return switch (columnIndex) {
                case PAGE_COL_NAME -> {
                    final String name = displayPageName(page);
                    yield page.pageIndex() == activeIndex ? i18n.format(KEY_PAGE_ACTIVE_FORMAT, name) : name;
                }
                case PAGE_COL_RESOLUTION -> page.width() + " x " + page.height();
                case PAGE_COL_ITEMS -> page.items().size();
                case PAGE_COL_OCCUPANCY -> page.occupancyRatio() * PERCENT_SCALE;
                default -> "";
            };
        }
    }

    private static final class StatusCellRenderer extends DefaultTableCellRenderer {
        private final PluginLocalization i18n;

        private StatusCellRenderer(final PluginLocalization i18n) {
            this.i18n = i18n;
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        @Override
        public Component getTableCellRendererComponent(
                final JTable table,
                final Object value,
                final boolean isSelected,
                final boolean hasFocus,
                final int row,
                final int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (value instanceof TexelDensityStatus status) {
                setText(statusLabel(status, i18n));
                if (!isSelected) {
                    setForeground(statusColor(status));
                }
            }
            return this;
        }

        private static Color statusColor(final TexelDensityStatus status) {
            return switch (status) {
                case UNDER_SAMPLED -> TurboismThemeTokens.warningForeground();
                case BALANCED -> TurboismThemeTokens.successForeground();
                case OVER_SAMPLED -> TurboismThemeTokens.errorForeground();
            };
        }
    }

    private static final class FormattedDoubleRenderer extends DefaultTableCellRenderer {
        private final String format;
        private final String suffix;

        private FormattedDoubleRenderer(final String format, final String suffix) {
            this.format = format;
            this.suffix = suffix;
            setHorizontalAlignment(SwingConstants.RIGHT);
        }

        @Override
        protected void setValue(final Object value) {
            if (value instanceof Number number) {
                setText(String.format(Locale.ROOT, format, number.doubleValue()) + suffix);
            } else {
                super.setValue(value);
            }
        }
    }
}
