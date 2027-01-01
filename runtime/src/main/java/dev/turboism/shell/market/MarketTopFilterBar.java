package dev.turboism.shell.market;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.ui.panel.WrapFlowLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Builds and manages the top filter bar and status segment controls for Plugin Market. */
public final class MarketTopFilterBar {

    private static final int TOP_FILTER_HGAP = 8;
    private static final int TOP_FILTER_VGAP = 6;

    /**
     * Created filter bar controls wired back into the Plugin Market window.
     *
     * @param panel composed top filter bar panel
     * @param searchField free-text search field
     * @param statusAllBtn status segment button for all plugins
     * @param statusInstalledBtn status segment button for installed plugins
     * @param statusUpdatesBtn status segment button for plugins with available updates
     * @param statusNotInstalledBtn status segment button for not-installed plugins
     * @param categoryCombo category filter dropdown
     * @param tagCombo tag filter dropdown
     * @param authorCombo author filter dropdown
     * @param runtimeCombo runtime filter dropdown
     * @param updateAllBtn bulk update action button
     */
    public record Controls(
            JPanel panel,
            JTextField searchField,
            JToggleButton statusAllBtn,
            JToggleButton statusInstalledBtn,
            JToggleButton statusUpdatesBtn,
            JToggleButton statusNotInstalledBtn,
            JComboBox<MarketFilterSupport.CategoryOption> categoryCombo,
            JComboBox<String> tagCombo,
            JComboBox<String> authorCombo,
            JComboBox<String> runtimeCombo,
            JButton updateAllBtn) {}

    private MarketTopFilterBar() {}

    /**
     * Builds the top filter bar and wires its search, status segment, dropdown, and action callbacks.
     *
     * @param i18n localization helper
     * @param borderColor divider and segment border color
     * @param activeSegmentColors colors applied to the active status segment button
     * @param onFiltersChanged callback invoked when search or dropdown filters change
     * @param onStatusSelected callback invoked when a status segment button is selected
     * @param onRefresh callback invoked when the refresh button is clicked
     * @param onUpdateAll callback invoked when the update-all button is clicked
     * @return created controls and composed panel
     */
    public static Controls create(
            final PluginLocalization i18n,
            final Color borderColor,
            final ShellThemeTokens.BadgeColors activeSegmentColors,
            final Runnable onFiltersChanged,
            final Consumer<MarketFilterSupport.StatusMode> onStatusSelected,
            final Runnable onRefresh,
            final Runnable onUpdateAll) {
        final JPanel topFilter = new JPanel(new WrapFlowLayout(FlowLayout.LEFT, TOP_FILTER_HGAP, TOP_FILTER_VGAP));
        topFilter.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor), BorderFactory.createEmptyBorder(6, 8, 6, 8)));

        final JTextField searchField = new JTextField(16);
        searchField.setToolTipText(i18n.text("market.search"));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                onFiltersChanged.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                onFiltersChanged.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                onFiltersChanged.run();
            }
        });

        final JPanel strip = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0));
        strip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(borderColor, 1), BorderFactory.createEmptyBorder(2, 2, 2, 2)));

        final JToggleButton statusAllBtn = createStatusButton(
                i18n.text("market.state.all"), MarketFilterSupport.StatusMode.ALL, true, onStatusSelected);
        final JToggleButton statusInstalledBtn = createStatusButton(
                i18n.text("market.state.installed"), MarketFilterSupport.StatusMode.INSTALLED, false, onStatusSelected);
        final JToggleButton statusUpdatesBtn = createStatusButton(
                i18n.text("market.state.update-available"),
                MarketFilterSupport.StatusMode.UPDATE_AVAILABLE,
                false,
                onStatusSelected);
        final JToggleButton statusNotInstalledBtn = createStatusButton(
                i18n.text("market.state.not-installed"),
                MarketFilterSupport.StatusMode.NOT_INSTALLED,
                false,
                onStatusSelected);

        final ButtonGroup group = new ButtonGroup();
        group.add(statusAllBtn);
        group.add(statusInstalledBtn);
        group.add(statusUpdatesBtn);
        group.add(statusNotInstalledBtn);

        strip.add(statusAllBtn);
        strip.add(statusInstalledBtn);
        strip.add(statusUpdatesBtn);
        strip.add(statusNotInstalledBtn);
        refreshStatusSegmentStyles(
                activeSegmentColors, statusAllBtn, statusInstalledBtn, statusUpdatesBtn, statusNotInstalledBtn);

        final JComboBox<MarketFilterSupport.CategoryOption> categoryCombo =
                new JComboBox<>(new MarketFilterSupport.CategoryOption[] {
                    MarketFilterSupport.CategoryOption.all(i18n.text("market.state.all"))
                });
        categoryCombo.addActionListener(e -> onFiltersChanged.run());

        final JComboBox<String> tagCombo = new JComboBox<>(new String[] {i18n.text("market.state.all")});
        tagCombo.addActionListener(e -> onFiltersChanged.run());

        final JComboBox<String> authorCombo = new JComboBox<>(new String[] {i18n.text("market.state.all")});
        authorCombo.addActionListener(e -> onFiltersChanged.run());

        final JComboBox<String> runtimeCombo = new JComboBox<>(new String[] {
            i18n.text("plugins.runtime.all"), i18n.text("plugins.runtime.java"), i18n.text("plugins.runtime.python")
        });
        runtimeCombo.addActionListener(e -> onFiltersChanged.run());

        final JButton refreshBtn = new JButton(i18n.text("common.refresh"));
        refreshBtn.addActionListener(e -> onRefresh.run());

        final JButton updateAllBtn = new JButton(i18n.text("market.action.update-all"));
        updateAllBtn.setName("market.action.update-all");
        updateAllBtn.setEnabled(false);
        updateAllBtn.addActionListener(e -> onUpdateAll.run());

        topFilter.add(new JLabel(i18n.text("market.search")));
        topFilter.add(searchField);
        topFilter.add(strip);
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

        return new Controls(
                topFilter,
                searchField,
                statusAllBtn,
                statusInstalledBtn,
                statusUpdatesBtn,
                statusNotInstalledBtn,
                categoryCombo,
                tagCombo,
                authorCombo,
                runtimeCombo,
                updateAllBtn);
    }

    /**
     * Updates background and foreground colors on status segment toggle buttons to reflect selection state.
     *
     * @param active colors applied to selected buttons
     * @param buttons status segment toggle buttons to style
     */
    public static void refreshStatusSegmentStyles(
            final ShellThemeTokens.BadgeColors active, final JToggleButton... buttons) {
        final Color defaultBg = UIManager.getColor("Button.background");
        final Color defaultFg = UIManager.getColor("Button.foreground");
        for (final JToggleButton btn : buttons) {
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

    private static JToggleButton createStatusButton(
            final String label,
            final MarketFilterSupport.StatusMode mode,
            final boolean selected,
            final Consumer<MarketFilterSupport.StatusMode> onStatusSelected) {
        final JToggleButton button = new JToggleButton(label, selected);
        button.setFocusPainted(false);
        button.setMargin(new Insets(2, 8, 2, 8));
        button.addActionListener(ignored -> onStatusSelected.accept(mode));
        return button;
    }
}
