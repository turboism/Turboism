package dev.turboism.plugin.textureatlasstats;

import dev.turboism.sdk.cubism.textureatlas.TexelDensitySummary;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasEditorPage;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.Locale;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/**
 * Top summary cards and budget threshold controls panel for {@link TextureAtlasStatisticsWindow}.
 */
final class TextureAtlasSummaryPanel {

    private static final int CARD_GRID_COLS = 3;
    private static final int CARD_GRID_GAP = 8;
    private static final int CARD_PADDING_V = 8;
    private static final int CARD_PADDING_H = 10;
    private static final int FILTER_GAP = 8;
    private static final float TITLE_FONT_SIZE = 11f;
    private static final float VALUE_FONT_SIZE = 13f;
    private static final double PERCENT_SCALE = 100.0;
    private static final String ONE_DECIMAL_FORMAT = "%.1f";
    private static final String TWO_DECIMAL_FORMAT = "%.2f";
    private static final String PAGE_VALUE_FORMAT = "%s (%dx%d) - %s%%";
    private static final String DENSITY_VALUE_FORMAT = "%s / %s / %s px/u";
    private static final String NO_DATA = "-";
    private static final String BALANCE_SEPARATOR = " / ";

    private static final String KEY_UNAVAILABLE = "texture-atlas-stats.unavailable";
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

    private final PluginLocalization i18n;
    private final AtlasWindowActions actions;
    private final JPanel rootPanel;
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
    private boolean updatingBudgetControls;

    TextureAtlasSummaryPanel(final PluginLocalization i18n, final AtlasWindowActions actions) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.actions = Objects.requireNonNull(actions, "actions");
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

        this.rootPanel = new JPanel(new BorderLayout(0, CARD_GRID_GAP));
        this.rootPanel.setOpaque(false);
        this.rootPanel.add(buildSummaryGrid(), BorderLayout.CENTER);
        this.rootPanel.add(buildBudgetControlsBar(), BorderLayout.SOUTH);
    }

    JPanel component() {
        return rootPanel;
    }

    void update(final TextureAtlasStatisticsSnapshot snapshot) {
        syncBudgetControls(snapshot.budgetConfig());

        if (!snapshot.available()) {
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

    private static String formatOneDecimal(final double value) {
        return String.format(Locale.ROOT, ONE_DECIMAL_FORMAT, value);
    }

    private static String formatTwoDecimals(final double value) {
        return String.format(Locale.ROOT, TWO_DECIMAL_FORMAT, value);
    }
}
