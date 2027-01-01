package dev.turboism.plugin.textureatlasstats;

import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.cubism.textureatlas.ArtMeshTexelDensity;
import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableRowSorter;

/**
 * Standalone modeless Swing window displaying texture-atlas RGBA VRAM budget monitoring, page
 * occupancy, texel density diagnostics, and interactive page-switch/quick-scale controls.
 *
 * <p>Parents itself to the active modal texture-atlas editor dialog so users can inspect, sort,
 * navigate pages, and adjust outlier scales alongside the editor without modality blocking.</p>
 */
final class TextureAtlasStatisticsWindow {

    private static final int WINDOW_WIDTH = 860;
    private static final int WINDOW_HEIGHT = 600;
    private static final int WINDOW_MIN_WIDTH = 660;
    private static final int WINDOW_MIN_HEIGHT = 460;
    private static final int ROOT_PADDING = 12;
    private static final int SECTION_GAP = 10;
    private static final int CARD_GRID_COLS = 3;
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
    private static final int PAGE_RES_COL_WIDTH = 116;
    private static final int PAGE_COUNT_COL_WIDTH = 96;
    private static final int PAGE_OCC_COL_WIDTH = 104;
    private static final int PAGE_VRAM_COL_WIDTH = 104;
    private static final float TITLE_FONT_SIZE = 11f;
    private static final float VALUE_FONT_SIZE = 13f;
    private static final double PERCENT_SCALE = 100.0;
    private static final double HALF_SCALE_FACTOR = 0.5;
    private static final double DOUBLE_SCALE_FACTOR = 2.0;
    private static final double RESET_SCALE_VALUE = 1.0;
    private static final String ESCAPE_ACTION_KEY = "texture-atlas-stats.window.escape";
    private static final String ONE_DECIMAL_FORMAT = "%.1f";
    private static final String TWO_DECIMAL_FORMAT = "%.2f";
    private static final String PAGE_VALUE_FORMAT = "%s (%dx%d) - %s%%";
    private static final String DENSITY_VALUE_FORMAT = "%s / %s / %s px/u";
    private static final String NO_DATA = "-";
    private static final String BALANCE_SEPARATOR = " / ";

    private static final String KEY_WINDOW_TITLE = "texture-atlas-stats.window.title";
    private static final String KEY_UNAVAILABLE = "texture-atlas-stats.unavailable";
    private static final String KEY_DENSITY_BALANCED = "texture-atlas-stats.density.balanced";
    private static final String KEY_CARD_IMAGES = "texture-atlas-stats.window.card.images";
    private static final String KEY_CARD_IMAGES_VALUE = "texture-atlas-stats.window.card.images.value";
    private static final String KEY_CARD_PAGE = "texture-atlas-stats.window.card.page";
    private static final String KEY_CARD_VRAM = "texture-atlas-stats.window.card.vram";
    private static final String KEY_CARD_VRAM_VALUE = "texture-atlas-stats.window.card.vram.value";
    private static final String KEY_CARD_PAGES_BUDGET = "texture-atlas-stats.window.card.pages-budget";
    private static final String KEY_CARD_PAGES_BUDGET_VALUE = "texture-atlas-stats.window.card.pages-budget.value";
    private static final String KEY_CARD_DENSITY = "texture-atlas-stats.window.card.density";
    private static final String KEY_CARD_BALANCE = "texture-atlas-stats.window.card.balance";
    private static final String KEY_CARD_BALANCE_LOW = "texture-atlas-stats.window.card.balance.low";
    private static final String KEY_CARD_BALANCE_OK = "texture-atlas-stats.window.card.balance.ok";
    private static final String KEY_CARD_BALANCE_HIGH = "texture-atlas-stats.window.card.balance.high";
    private static final String KEY_BUDGET_STATUS_OK = "texture-atlas-stats.budget.status.ok";
    private static final String KEY_BUDGET_STATUS_WARNING = "texture-atlas-stats.budget.status.warning";
    private static final String KEY_BUDGET_STATUS_EXCEEDED = "texture-atlas-stats.budget.status.exceeded";
    private static final String KEY_BUDGET_MAX_VRAM = "texture-atlas-stats.window.budget.max-vram";
    private static final String KEY_BUDGET_MAX_PAGES = "texture-atlas-stats.window.budget.max-pages";
    private static final String KEY_BUDGET_WARN_OCC = "texture-atlas-stats.window.budget.warn-occupancy";
    private static final String KEY_BUDGET_RESET = "texture-atlas-stats.window.budget.reset";
    private static final String KEY_TAB_DENSITY = "texture-atlas-stats.window.tab.density";
    private static final String KEY_TAB_PAGES = "texture-atlas-stats.window.tab.pages";
    private static final String KEY_FILTER_IMBALANCED = "texture-atlas-stats.window.filter.imbalanced";
    private static final String KEY_FILTER_SEARCH = "texture-atlas-stats.window.filter.search";
    private static final String KEY_FILTER_NO_MATCH = "texture-atlas-stats.window.filter.no-match";
    private static final String KEY_BUTTON_GO_TO_PAGE = "texture-atlas-stats.window.button.go-to-page";
    private static final String KEY_BUTTON_FOCUS_MESH = "texture-atlas-stats.window.button.focus-mesh";
    private static final String KEY_BUTTON_SCALE_HALF = "texture-atlas-stats.window.button.scale-half";
    private static final String KEY_BUTTON_SCALE_RESET = "texture-atlas-stats.window.button.scale-reset";
    private static final String KEY_BUTTON_SCALE_DOUBLE = "texture-atlas-stats.window.button.scale-double";
    private static final String KEY_BUTTON_SWITCH_PAGE = "texture-atlas-stats.window.button.switch-page";
    private static final String KEY_BUTTON_REFRESH = "texture-atlas-stats.window.button.refresh";
    private static final String KEY_BUTTON_CLOSE = "texture-atlas-stats.window.button.close";
    private static final String KEY_FEEDBACK_SCALE_APPLIED = "texture-atlas-stats.window.feedback.scale-applied";
    private static final String KEY_FEEDBACK_SCALE_CLAMPED = "texture-atlas-stats.window.feedback.scale-clamped";
    private static final String KEY_FEEDBACK_SCALE_FAILED = "texture-atlas-stats.window.feedback.scale-failed";
    private static final String KEY_FEEDBACK_ACTION_UNAVAILABLE =
            "texture-atlas-stats.window.feedback.action-unavailable";

    private final PluginLocalization i18n;
    private final AtlasWindowActions actions;
    private final Runnable onClosed;
    private final JDialog dialog;
    private final JLabel imagesValueLabel;
    private final JLabel pageValueLabel;
    private final JLabel vramValueLabel;
    private final JPanel vramCard;
    private final JLabel pagesBudgetValueLabel;
    private final JPanel pagesBudgetCard;
    private final JLabel densityValueLabel;
    private final JLabel balanceEmptyLabel;
    private final JLabel balanceLowLabel;
    private final JLabel balanceOkLabel;
    private final JLabel balanceHighLabel;
    private final JPanel balanceValuesPanel;
    private final JSpinner maxVramSpinner;
    private final JSpinner maxPagesSpinner;
    private final JSpinner warnOccupancySpinner;
    private final JButton resetBudgetButton;
    private final JLabel densityStatusLabel;
    private final JCheckBox imbalancedOnlyCheckBox;
    private final JTextField searchField;
    private final TextureAtlasStatisticsTables.DensityTableModel densityModel;
    private final TextureAtlasStatisticsTables.PagesTableModel pagesModel;
    private final JTable densityTable;
    private final JTable pagesTable;
    private final JButton goToPageButton;
    private final JButton focusMeshButton;
    private final JButton scaleHalfButton;
    private final JButton scaleResetButton;
    private final JButton scaleDoubleButton;
    private final JButton switchPageButton;
    private Map<String, Integer> modelImagePageIndex = Map.of();
    private TextureAtlasStatisticsSnapshot latestSnapshot;
    private String pendingScaleFeedback;
    private long updateSequence;
    private boolean updatingBudgetControls;
    private boolean disposed;

    private TextureAtlasStatisticsWindow(
            final JDialog dialog,
            final PluginLocalization i18n,
            final AtlasWindowActions actions,
            final Runnable onClosed) {
        this.dialog = dialog;
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.actions = Objects.requireNonNull(actions, "actions");
        this.onClosed = Objects.requireNonNull(onClosed, "onClosed");
        this.imagesValueLabel = createValueLabel();
        this.pageValueLabel = createValueLabel();
        this.vramValueLabel = createValueLabel();
        this.pagesBudgetValueLabel = createValueLabel();
        this.densityValueLabel = createValueLabel();
        this.balanceEmptyLabel = createValueLabel();
        this.balanceLowLabel = createColoredValueLabel(TurboismThemeTokens.warningForeground());
        this.balanceOkLabel = createColoredValueLabel(TurboismThemeTokens.successForeground());
        this.balanceHighLabel = createColoredValueLabel(TurboismThemeTokens.errorForeground());
        this.balanceValuesPanel = createBalanceValuesPanel(balanceLowLabel, balanceOkLabel, balanceHighLabel);
        this.vramCard = createMetricCard(i18n.text(KEY_CARD_VRAM), vramValueLabel);
        this.pagesBudgetCard = createMetricCard(i18n.text(KEY_CARD_PAGES_BUDGET), pagesBudgetValueLabel);
        this.maxVramSpinner = new JSpinner(new SpinnerNumberModel(
                TextureAtlasBudgetConfig.DEFAULT_MAX_VRAM_MB,
                TextureAtlasBudgetConfig.MIN_VRAM_MB,
                TextureAtlasBudgetConfig.MAX_VRAM_MB,
                4.0));
        this.maxPagesSpinner = new JSpinner(new SpinnerNumberModel(
                TextureAtlasBudgetConfig.DEFAULT_MAX_PAGES,
                TextureAtlasBudgetConfig.MIN_PAGES,
                TextureAtlasBudgetConfig.MAX_PAGES,
                1));
        this.warnOccupancySpinner = new JSpinner(new SpinnerNumberModel(
                TextureAtlasBudgetConfig.DEFAULT_PAGE_OCCUPANCY_WARN_PERCENT,
                TextureAtlasBudgetConfig.MIN_OCCUPANCY_WARN_PERCENT,
                TextureAtlasBudgetConfig.MAX_OCCUPANCY_WARN_PERCENT,
                5.0));
        this.resetBudgetButton = new JButton(i18n.text(KEY_BUDGET_RESET));
        this.densityStatusLabel = new JLabel();
        this.imbalancedOnlyCheckBox = new JCheckBox(i18n.text(KEY_FILTER_IMBALANCED), true);
        this.searchField = new JTextField(SEARCH_COLUMNS);
        this.densityModel = new TextureAtlasStatisticsTables.DensityTableModel(i18n);
        this.pagesModel = new TextureAtlasStatisticsTables.PagesTableModel(i18n);
        this.densityTable = new JTable(densityModel);
        this.pagesTable = new JTable(pagesModel);
        this.goToPageButton = new JButton(i18n.text(KEY_BUTTON_GO_TO_PAGE));
        this.focusMeshButton = new JButton(i18n.text(KEY_BUTTON_FOCUS_MESH));
        this.scaleHalfButton = new JButton(i18n.text(KEY_BUTTON_SCALE_HALF));
        this.scaleResetButton = new JButton(i18n.text(KEY_BUTTON_SCALE_RESET));
        this.scaleDoubleButton = new JButton(i18n.text(KEY_BUTTON_SCALE_DOUBLE));
        this.switchPageButton = new JButton(i18n.text(KEY_BUTTON_SWITCH_PAGE));
        buildUi();
    }

    /**
     * Opens a new standalone statistics window, or returns {@code null} in a headless JVM.
     *
     * @param i18n plugin localization bundle
     * @param actions controlled write/navigation callbacks
     * @param onClosed callback invoked once when the window closes
     * @return created window wrapper, or {@code null} when headless
     */
    static TextureAtlasStatisticsWindow create(
            final PluginLocalization i18n, final AtlasWindowActions actions, final Runnable onClosed) {
        final Window owner = resolveOwnerWindow();
        final JDialog dialog = TurboismWindowFactory.dialog(owner, i18n.text(KEY_WINDOW_TITLE), false);
        if (dialog == null) {
            return null;
        }
        final TextureAtlasStatisticsWindow window = new TextureAtlasStatisticsWindow(dialog, i18n, actions, onClosed);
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
        updateSequence++;
        latestSnapshot = snapshot;
        syncBudgetControls(snapshot.budgetConfig());
        modelImagePageIndex = indexModelImagePages(snapshot.pages());

        if (!snapshot.available()) {
            pendingScaleFeedback = null;
            final String unavailable = i18n.text(KEY_UNAVAILABLE);
            imagesValueLabel.setText(unavailable);
            pageValueLabel.setText(NO_DATA);
            vramValueLabel.setText(NO_DATA);
            vramValueLabel.setForeground(TurboismThemeTokens.textPrimary());
            applyCardStatusBorder(vramCard, TextureAtlasBudgetConfig.BudgetStatus.OK);
            pagesBudgetValueLabel.setText(NO_DATA);
            pagesBudgetValueLabel.setForeground(TurboismThemeTokens.textPrimary());
            applyCardStatusBorder(pagesBudgetCard, TextureAtlasBudgetConfig.BudgetStatus.OK);
            densityValueLabel.setText(NO_DATA);
            showEmptyBalance();
            densityStatusLabel.setText(unavailable);
            densityModel.setEntries(List.of());
            pagesModel.setPages(List.of(), Optional.empty());
            updateDensityActionButtons();
            updatePagesActionButtons();
            return;
        }

        imagesValueLabel.setText(
                i18n.format(KEY_CARD_IMAGES_VALUE, snapshot.totalModelImages(), snapshot.currentPageModelImages()));

        if (snapshot.activePage().isPresent()) {
            final TextureAtlasEditorPage active = snapshot.activePage().get();
            pageValueLabel.setText(String.format(
                    Locale.ROOT,
                    PAGE_VALUE_FORMAT,
                    TextureAtlasStatisticsTables.displayPageName(active),
                    active.width(),
                    active.height(),
                    formatOneDecimal(active.occupancyRatio() * PERCENT_SCALE)));
        } else {
            pageValueLabel.setText(NO_DATA);
        }

        updateBudgetCards(snapshot);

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

        final int previousPageSelection = selectedPageIndexOrMinusOne();
        pagesModel.setPages(snapshot.pages(), snapshot.activePage());
        restorePageSelection(previousPageSelection);
        applyDensityFilter(true);
        updatePagesActionButtons();
    }

    void close() {
        if (disposed) {
            return;
        }
        disposed = true;
        dialog.dispose();
    }

    JDialog dialog() {
        return dialog;
    }

    JTable densityTable() {
        return densityTable;
    }

    JTable pagesTable() {
        return pagesTable;
    }

    JButton goToPageButton() {
        return goToPageButton;
    }

    JButton focusMeshButton() {
        return focusMeshButton;
    }

    JButton scaleHalfButton() {
        return scaleHalfButton;
    }

    JButton scaleResetButton() {
        return scaleResetButton;
    }

    JButton scaleDoubleButton() {
        return scaleDoubleButton;
    }

    JButton switchPageButton() {
        return switchPageButton;
    }

    JSpinner maxVramSpinner() {
        return maxVramSpinner;
    }

    JSpinner maxPagesSpinner() {
        return maxPagesSpinner;
    }

    JSpinner warnOccupancySpinner() {
        return warnOccupancySpinner;
    }

    JButton resetBudgetButton() {
        return resetBudgetButton;
    }

    JLabel vramValueLabel() {
        return vramValueLabel;
    }

    JPanel vramCard() {
        return vramCard;
    }

    JLabel pagesBudgetValueLabel() {
        return pagesBudgetValueLabel;
    }

    JPanel pagesBudgetCard() {
        return pagesBudgetCard;
    }

    JLabel densityStatusLabel() {
        return densityStatusLabel;
    }

    JTextField searchField() {
        return searchField;
    }

    JCheckBox imbalancedOnlyCheckBox() {
        return imbalancedOnlyCheckBox;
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
        SwingDialogShortcuts.installEscapeToDispose(dialog, ESCAPE_ACTION_KEY, dialog::dispose);

        final JPanel northPanel = new JPanel(new BorderLayout(0, CARD_GRID_GAP));
        northPanel.setOpaque(false);
        northPanel.add(buildSummaryGrid(), BorderLayout.CENTER);
        northPanel.add(buildBudgetControlsBar(), BorderLayout.SOUTH);

        final JPanel root = new JPanel(new BorderLayout(0, SECTION_GAP));
        root.setBorder(BorderFactory.createEmptyBorder(ROOT_PADDING, ROOT_PADDING, ROOT_PADDING, ROOT_PADDING));
        root.add(northPanel, BorderLayout.NORTH);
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
        grid.add(vramCard);
        grid.add(pagesBudgetCard);
        grid.add(createMetricCard(i18n.text(KEY_CARD_DENSITY), densityValueLabel));
        grid.add(createMetricCard(i18n.text(KEY_CARD_BALANCE), buildBalanceValueContainer()));
        return grid;
    }

    private JPanel buildBudgetControlsBar() {
        final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, FILTER_GAP, 4));
        bar.setBackground(TurboismThemeTokens.cardSubtleBackground());
        bar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(2, 6, 2, 6)));

        maxVramSpinner.setPreferredSize(new Dimension(82, 24));
        maxPagesSpinner.setPreferredSize(new Dimension(60, 24));
        warnOccupancySpinner.setPreferredSize(new Dimension(72, 24));

        maxVramSpinner.addChangeListener(ignored -> onBudgetControlsChanged());
        maxPagesSpinner.addChangeListener(ignored -> onBudgetControlsChanged());
        warnOccupancySpinner.addChangeListener(ignored -> onBudgetControlsChanged());
        resetBudgetButton.addActionListener(ignored -> actions.resetBudget());

        bar.add(new JLabel(i18n.text(KEY_BUDGET_MAX_VRAM)));
        bar.add(maxVramSpinner);
        bar.add(new JLabel(i18n.text(KEY_BUDGET_MAX_PAGES)));
        bar.add(maxPagesSpinner);
        bar.add(new JLabel(i18n.text(KEY_BUDGET_WARN_OCC)));
        bar.add(warnOccupancySpinner);
        bar.add(resetBudgetButton);
        return bar;
    }

    private void onBudgetControlsChanged() {
        if (updatingBudgetControls) {
            return;
        }
        final double maxVram = ((Number) maxVramSpinner.getValue()).doubleValue();
        final int maxPages = ((Number) maxPagesSpinner.getValue()).intValue();
        final double warnOcc = ((Number) warnOccupancySpinner.getValue()).doubleValue();
        actions.updateBudget(new TextureAtlasBudgetConfig(maxVram, maxPages, warnOcc));
    }

    private void syncBudgetControls(final TextureAtlasBudgetConfig config) {
        if (config == null) {
            return;
        }
        updatingBudgetControls = true;
        try {
            maxVramSpinner.setValue(config.maxVramMegabytes());
            maxPagesSpinner.setValue(config.maxPages());
            warnOccupancySpinner.setValue(config.pageOccupancyWarnPercent());
        } finally {
            updatingBudgetControls = false;
        }
    }

    private void updateBudgetCards(final TextureAtlasStatisticsSnapshot snapshot) {
        final TextureAtlasBudgetConfig config = snapshot.budgetConfig();
        final TextureAtlasBudgetConfig.BudgetEvaluation eval = snapshot.budgetEvaluation();

        final TextureAtlasBudgetConfig.BudgetStatus vramStatus = eval.vramStatus();
        final String statusText = budgetStatusLabel(vramStatus);
        vramValueLabel.setText(i18n.format(
                KEY_CARD_VRAM_VALUE,
                formatTwoDecimals(eval.totalVramMegabytes()),
                formatOneDecimal(config.maxVramMegabytes()),
                statusText));
        vramValueLabel.setForeground(budgetColor(vramStatus));
        applyCardStatusBorder(vramCard, vramStatus);

        pagesBudgetValueLabel.setText(i18n.format(
                KEY_CARD_PAGES_BUDGET_VALUE,
                eval.pageCount(),
                config.maxPages(),
                formatOneDecimal(eval.maxPageOccupancyPercent())));
        final TextureAtlasBudgetConfig.BudgetStatus pageCardStatus = eval.pageCountExceeded()
                ? TextureAtlasBudgetConfig.BudgetStatus.EXCEEDED
                : (eval.pageOccupancyWarning()
                        ? TextureAtlasBudgetConfig.BudgetStatus.WARNING
                        : TextureAtlasBudgetConfig.BudgetStatus.OK);
        pagesBudgetValueLabel.setForeground(budgetColor(pageCardStatus));
        applyCardStatusBorder(pagesBudgetCard, pageCardStatus);
    }

    private String budgetStatusLabel(final TextureAtlasBudgetConfig.BudgetStatus status) {
        return switch (status) {
            case OK -> i18n.text(KEY_BUDGET_STATUS_OK);
            case WARNING -> i18n.text(KEY_BUDGET_STATUS_WARNING);
            case EXCEEDED -> i18n.text(KEY_BUDGET_STATUS_EXCEEDED);
        };
    }

    private static Color budgetColor(final TextureAtlasBudgetConfig.BudgetStatus status) {
        return switch (status) {
            case OK -> TurboismThemeTokens.successForeground();
            case WARNING -> TurboismThemeTokens.warningForeground();
            case EXCEEDED -> TurboismThemeTokens.errorForeground();
        };
    }

    private static void applyCardStatusBorder(final JPanel card, final TextureAtlasBudgetConfig.BudgetStatus status) {
        final Color borderColor =
                switch (status) {
                    case OK -> TurboismThemeTokens.borderColor();
                    case WARNING -> TurboismThemeTokens.warningBanner().border();
                    case EXCEEDED -> TurboismThemeTokens.errorBanner().border();
                };
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor),
                BorderFactory.createEmptyBorder(CARD_PADDING_V, CARD_PADDING_H, CARD_PADDING_V, CARD_PADDING_H)));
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

        densityTable.setRowHeight(TABLE_ROW_HEIGHT);
        densityTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        densityTable.setAutoCreateRowSorter(false);
        densityTable.setRowSorter(new TableRowSorter<>(densityModel));
        densityTable.setFillsViewportHeight(true);
        densityTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateDensityActionButtons();
            }
        });

        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_STATUS)
                .setPreferredWidth(STATUS_COL_WIDTH);
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_STATUS)
                .setMaxWidth(STATUS_COL_WIDTH + 24);
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_STATUS)
                .setCellRenderer(new TextureAtlasStatisticsTables.StatusCellRenderer(i18n));
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_SIZE)
                .setPreferredWidth(SIZE_COL_WIDTH);
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_SIZE)
                .setCellRenderer(TextureAtlasStatisticsTables.rightAlignedRenderer());
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_SCALE)
                .setPreferredWidth(SCALE_COL_WIDTH);
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_SCALE)
                .setCellRenderer(new TextureAtlasStatisticsTables.FormattedDoubleRenderer(TWO_DECIMAL_FORMAT, "x"));
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_DENSITY)
                .setPreferredWidth(DENSITY_COL_WIDTH);
        densityTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.COL_DENSITY)
                .setCellRenderer(new TextureAtlasStatisticsTables.FormattedDoubleRenderer(TWO_DECIMAL_FORMAT, ""));

        goToPageButton.addActionListener(ignored -> handleGoToSelectedMeshPage());
        focusMeshButton.addActionListener(ignored -> handleFocusSelectedMesh());
        scaleHalfButton.addActionListener(ignored -> handleQuickScaleSelectedMesh(HALF_SCALE_FACTOR, true));
        scaleResetButton.addActionListener(ignored -> handleQuickScaleSelectedMesh(RESET_SCALE_VALUE, false));
        scaleDoubleButton.addActionListener(ignored -> handleQuickScaleSelectedMesh(DOUBLE_SCALE_FACTOR, true));

        final JPanel actionBar = new JPanel(new BorderLayout(0, 4));
        actionBar.setOpaque(false);
        final JPanel buttonsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, FILTER_GAP, 0));
        buttonsPanel.setOpaque(false);
        buttonsPanel.add(goToPageButton);
        buttonsPanel.add(focusMeshButton);
        buttonsPanel.add(scaleHalfButton);
        buttonsPanel.add(scaleResetButton);
        buttonsPanel.add(scaleDoubleButton);
        actionBar.add(buttonsPanel, BorderLayout.NORTH);

        final JPanel statusRow = new JPanel(new BorderLayout());
        statusRow.setOpaque(false);
        statusRow.setBorder(BorderFactory.createEmptyBorder(0, FILTER_GAP, 0, FILTER_GAP));
        densityStatusLabel.setForeground(TurboismThemeTokens.textMuted());
        densityStatusLabel.setFont(densityStatusLabel.getFont().deriveFont(Font.PLAIN, TITLE_FONT_SIZE));
        statusRow.add(densityStatusLabel, BorderLayout.WEST);
        actionBar.add(statusRow, BorderLayout.SOUTH);

        updateDensityActionButtons();

        panel.add(controls, BorderLayout.NORTH);
        panel.add(new JScrollPane(densityTable), BorderLayout.CENTER);
        panel.add(actionBar, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildPagesTab() {
        final JPanel panel = new JPanel(new BorderLayout(0, FILTER_GAP));
        panel.setBorder(BorderFactory.createEmptyBorder(FILTER_GAP, 0, 0, 0));

        pagesTable.setRowHeight(TABLE_ROW_HEIGHT);
        pagesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pagesTable.setRowSorter(new TableRowSorter<>(pagesModel));
        pagesTable.setFillsViewportHeight(true);
        pagesTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updatePagesActionButtons();
            }
        });
        pagesTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (event.getClickCount() == 2 && pagesTable.getSelectedRow() >= 0) {
                    handleSwitchToSelectedPage();
                }
            }
        });

        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_RESOLUTION)
                .setPreferredWidth(PAGE_RES_COL_WIDTH);
        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_RESOLUTION)
                .setCellRenderer(TextureAtlasStatisticsTables.rightAlignedRenderer());
        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_ITEMS)
                .setPreferredWidth(PAGE_COUNT_COL_WIDTH);
        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_ITEMS)
                .setCellRenderer(TextureAtlasStatisticsTables.rightAlignedRenderer());
        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_OCCUPANCY)
                .setPreferredWidth(PAGE_OCC_COL_WIDTH);
        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_OCCUPANCY)
                .setCellRenderer(new TextureAtlasStatisticsTables.FormattedDoubleRenderer(ONE_DECIMAL_FORMAT, "%"));
        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_VRAM)
                .setPreferredWidth(PAGE_VRAM_COL_WIDTH);
        pagesTable
                .getColumnModel()
                .getColumn(TextureAtlasStatisticsTables.PAGE_COL_VRAM)
                .setCellRenderer(new TextureAtlasStatisticsTables.FormattedDoubleRenderer(TWO_DECIMAL_FORMAT, " MB"));

        switchPageButton.addActionListener(ignored -> handleSwitchToSelectedPage());
        final JPanel pagesActionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, FILTER_GAP, 0));
        pagesActionBar.setOpaque(false);
        pagesActionBar.add(switchPageButton);
        updatePagesActionButtons();

        panel.add(new JScrollPane(pagesTable), BorderLayout.CENTER);
        panel.add(pagesActionBar, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel buildFooterBar() {
        final JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, FILTER_GAP, 0));
        footer.setOpaque(false);
        final JButton refreshButton = new JButton(i18n.text(KEY_BUTTON_REFRESH));
        refreshButton.addActionListener(ignored -> actions.refresh());
        final JButton closeButton = new JButton(i18n.text(KEY_BUTTON_CLOSE));
        closeButton.addActionListener(ignored -> dialog.dispose());
        footer.add(refreshButton);
        footer.add(closeButton);
        return footer;
    }

    private void applyDensityFilter() {
        pendingScaleFeedback = null;
        applyDensityFilter(false);
    }

    private void applyDensityFilter(final boolean preserveTransientFeedback) {
        final String previousMeshId =
                selectedDensityEntry() != null ? selectedDensityEntry().artMeshId() : null;
        final TextureAtlasStatisticsSnapshot snapshot = latestSnapshot;
        if (snapshot == null || !snapshot.available()) {
            densityModel.setEntries(List.of());
            updateDensityActionButtons();
            return;
        }
        final TexelDensitySummary summary = snapshot.densitySummary();
        if (summary == null || summary.evaluatedCount() == 0) {
            densityModel.setEntries(List.of());
            densityStatusLabel.setText(NO_DATA);
            updateDensityActionButtons();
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
        restoreDensitySelection(previousMeshId);
        if (preserveTransientFeedback && pendingScaleFeedback != null) {
            densityStatusLabel.setText(pendingScaleFeedback);
            pendingScaleFeedback = null;
        } else if (!query.isEmpty() && filtered.isEmpty()) {
            densityStatusLabel.setText(i18n.text(KEY_FILTER_NO_MATCH));
        } else if (summary.outliers().isEmpty()) {
            densityStatusLabel.setText(i18n.text(KEY_DENSITY_BALANCED));
        } else {
            densityStatusLabel.setText("");
        }
        updateDensityActionButtons();
    }

    private void handleGoToSelectedMeshPage() {
        final ArtMeshTexelDensity entry = selectedDensityEntry();
        if (entry == null) {
            return;
        }
        final Integer pageIndex = modelImagePageIndex.get(entry.modelImageId());
        if (pageIndex == null || !actions.selectPage(pageIndex)) {
            densityStatusLabel.setText(i18n.text(KEY_FEEDBACK_ACTION_UNAVAILABLE));
        }
    }

    private void handleFocusSelectedMesh() {
        final ArtMeshTexelDensity entry = selectedDensityEntry();
        if (entry == null || !actions.focusArtMesh(entry.artMeshId())) {
            densityStatusLabel.setText(i18n.text(KEY_FEEDBACK_ACTION_UNAVAILABLE));
        }
    }

    private void handleQuickScaleSelectedMesh(final double factorOrTarget, final boolean relative) {
        final ArtMeshTexelDensity entry = selectedDensityEntry();
        if (entry == null || entry.modelImageId().isBlank()) {
            return;
        }
        final double requested = relative ? entry.atlasScale() * factorOrTarget : factorOrTarget;
        final long sequenceBefore = updateSequence;
        final AtlasWindowActions.ScaleActionResult result = actions.scaleModelImage(entry.modelImageId(), requested);
        if (!result.applied()) {
            pendingScaleFeedback = null;
            densityStatusLabel.setText(i18n.text(KEY_FEEDBACK_SCALE_FAILED));
            return;
        }
        final String feedback = result.clamped()
                ? i18n.format(KEY_FEEDBACK_SCALE_CLAMPED, formatTwoDecimals(result.appliedScale()))
                : i18n.format(KEY_FEEDBACK_SCALE_APPLIED, formatTwoDecimals(result.appliedScale()));
        densityStatusLabel.setText(feedback);
        pendingScaleFeedback = updateSequence == sequenceBefore ? feedback : null;
    }

    private void handleSwitchToSelectedPage() {
        final int pageIndex = selectedPageIndexOrMinusOne();
        if (pageIndex >= 0) {
            actions.selectPage(pageIndex);
        }
    }

    private void updateDensityActionButtons() {
        final ArtMeshTexelDensity selected = selectedDensityEntry();
        final boolean hasSnapshot = latestSnapshot != null && latestSnapshot.available();
        final boolean sessionReady = hasSnapshot && actions.isSessionAvailable();
        final boolean mappedToPage = selected != null
                && !selected.modelImageId().isBlank()
                && modelImagePageIndex.containsKey(selected.modelImageId());
        final boolean canAtlasOperate = sessionReady && mappedToPage;

        goToPageButton.setEnabled(canAtlasOperate);
        scaleHalfButton.setEnabled(canAtlasOperate);
        scaleResetButton.setEnabled(canAtlasOperate);
        scaleDoubleButton.setEnabled(canAtlasOperate);

        final boolean canFocusMesh =
                hasSnapshot && selected != null && !selected.artMeshId().isBlank() && actions.isModelFocusAvailable();
        focusMeshButton.setEnabled(canFocusMesh);
    }

    private void updatePagesActionButtons() {
        final boolean hasSnapshot = latestSnapshot != null && latestSnapshot.available();
        final boolean canSwitch = hasSnapshot && actions.isSessionAvailable() && selectedPageIndexOrMinusOne() >= 0;
        switchPageButton.setEnabled(canSwitch);
    }

    private ArtMeshTexelDensity selectedDensityEntry() {
        final int viewRow = densityTable.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        final int modelRow = densityTable.convertRowIndexToModel(viewRow);
        return densityModel.entryAt(modelRow);
    }

    private int selectedPageIndexOrMinusOne() {
        final int viewRow = pagesTable.getSelectedRow();
        if (viewRow < 0) {
            return -1;
        }
        final int modelRow = pagesTable.convertRowIndexToModel(viewRow);
        final TextureAtlasEditorPage page = pagesModel.pageAt(modelRow);
        return page == null ? -1 : page.pageIndex();
    }

    private void restoreDensitySelection(final String artMeshId) {
        if (artMeshId == null || artMeshId.isEmpty()) {
            return;
        }
        final int modelRow = densityModel.indexOfArtMeshId(artMeshId);
        if (modelRow >= 0) {
            final int viewRow = densityTable.convertRowIndexToView(modelRow);
            if (viewRow >= 0) {
                densityTable.setRowSelectionInterval(viewRow, viewRow);
            }
        }
    }

    private void restorePageSelection(final int pageIndex) {
        if (pageIndex < 0) {
            return;
        }
        final int modelRow = pagesModel.indexOfPageIndex(pageIndex);
        if (modelRow >= 0) {
            final int viewRow = pagesTable.convertRowIndexToView(modelRow);
            if (viewRow >= 0) {
                pagesTable.setRowSelectionInterval(viewRow, viewRow);
            }
        }
    }

    private static Map<String, Integer> indexModelImagePages(final List<TextureAtlasEditorPage> pages) {
        if (pages == null || pages.isEmpty()) {
            return Map.of();
        }
        final Map<String, Integer> map = new HashMap<>();
        for (final TextureAtlasEditorPage page : pages) {
            if (page == null) {
                continue;
            }
            for (final TextureAtlasEditorItem item : page.items()) {
                if (item != null
                        && item.textureId() != null
                        && !item.textureId().isBlank()) {
                    map.putIfAbsent(item.textureId(), page.pageIndex());
                }
            }
        }
        return Map.copyOf(map);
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

    private static Window resolveOwnerWindow() {
        final Window active =
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (active != null && active.isShowing()) {
            return active;
        }
        return TurboismWindowFactory.editorOwner();
    }

    private static String formatOneDecimal(final double value) {
        return String.format(Locale.ROOT, ONE_DECIMAL_FORMAT, value);
    }

    private static String formatTwoDecimals(final double value) {
        return String.format(Locale.ROOT, TWO_DECIMAL_FORMAT, value);
    }
}
