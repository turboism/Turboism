package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.ui.panel.CollapsibleSection;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Builds the event-driven cross-tab live search bar and search index entries for the framework
 * settings dialog.
 */
public final class SettingsSearchBar {

    /** Swing component name for the live settings search input field. */
    public static final String SEARCH_FIELD_NAME = "settings.search";

    /** Swing component name for the match counter label. */
    public static final String SEARCH_COUNT_LABEL_NAME = "settings.search.count";

    /** Swing component name for the previous-match navigation button. */
    public static final String SEARCH_PREV_BUTTON_NAME = "settings.search.prev";

    /** Swing component name for the next-match navigation button. */
    public static final String SEARCH_NEXT_BUTTON_NAME = "settings.search.next";

    /** Swing component name for the clear-search button. */
    public static final String SEARCH_CLEAR_BUTTON_NAME = "settings.search.clear";

    private static final int SEARCH_BAR_GAP = 6;
    private static final int SEARCH_BAR_PADDING_TOP = 8;
    private static final int SEARCH_BAR_PADDING_HORIZONTAL = 12;
    private static final int SEARCH_BAR_PADDING_BOTTOM = 4;
    private static final int SEARCH_NAV_MARGIN_V = 2;
    private static final int SEARCH_NAV_MARGIN_H = 6;
    private static final String PLACEHOLDER_TEXT_PROPERTY = "JTextField.placeholderText";
    private static final String SEARCH_ESCAPE_ACTION_KEY = "turboism.settings.search.escape";
    private static final String SEARCH_NEXT_ACTION_KEY = "turboism.settings.search.next";
    private static final String SEARCH_PREV_ACTION_KEY = "turboism.settings.search.prev";
    private static final String SETTINGS_SEARCH_PLACEHOLDER_KEY = "settings.search.placeholder";
    private static final String SETTINGS_SEARCH_TOOLTIP_KEY = "settings.search.tooltip";
    private static final String SETTINGS_SEARCH_COUNT_KEY = "settings.search.count";
    private static final String SETTINGS_SEARCH_NO_MATCHES_KEY = "settings.search.no-matches";
    private static final String SETTINGS_SEARCH_PREV_KEY = "settings.search.prev";
    private static final String SETTINGS_SEARCH_NEXT_KEY = "settings.search.next";
    private static final String SETTINGS_SEARCH_CLEAR_KEY = "settings.search.clear";

    private SettingsSearchBar() {}

    /**
     * Unbound search index entry collected before a tab's final index and title are assigned.
     *
     * @param sectionTitle enclosing collapsible section title, or {@code null}
     * @param sectionPanel enclosing collapsible section panel, or {@code null}
     * @param controlId stable setting control identifier
     * @param label visible label text for the setting
     * @param optionLabels choice option labels associated with the setting
     * @param tooltips plain-text tooltips collected from the setting's components
     * @param components Swing components rendered for the setting row
     */
    public record PendingSearchEntry(
            String sectionTitle,
            JPanel sectionPanel,
            String controlId,
            String label,
            List<String> optionLabels,
            List<String> tooltips,
            List<JComponent> components) {}

    /**
     * Tab-bound search index entry used to match, expand, focus, and highlight settings across tabs.
     *
     * @param tabIndex index of the tab containing this setting
     * @param tabTitle localized title of the containing tab
     * @param sectionTitle enclosing collapsible section title, or {@code null}
     * @param sectionPanel enclosing collapsible section panel, or {@code null}
     * @param controlId stable setting control identifier
     * @param label visible label text for the setting
     * @param optionLabels choice option labels associated with the setting
     * @param tooltips plain-text tooltips collected from the setting's components
     * @param components Swing components rendered for the setting row
     */
    public record SearchEntry(
            int tabIndex,
            String tabTitle,
            String sectionTitle,
            JPanel sectionPanel,
            String controlId,
            String label,
            List<String> optionLabels,
            List<String> tooltips,
            List<JComponent> components) {

        /**
         * Tests whether any indexed metadata field of this setting matches {@code normalizedQuery}.
         *
         * @param normalizedQuery already-normalized lowercase query string
         * @return {@code true} when this entry matches the query
         */
        public boolean matches(final String normalizedQuery) {
            if (SettingsSearchSupport.containsIgnoreCase(tabTitle, normalizedQuery)
                    || SettingsSearchSupport.containsIgnoreCase(sectionTitle, normalizedQuery)
                    || SettingsSearchSupport.containsIgnoreCase(controlId, normalizedQuery)
                    || SettingsSearchSupport.containsIgnoreCase(label, normalizedQuery)) {
                return true;
            }
            for (String optionLabel : optionLabels) {
                if (SettingsSearchSupport.containsIgnoreCase(optionLabel, normalizedQuery)) {
                    return true;
                }
            }
            for (String tooltip : tooltips) {
                if (SettingsSearchSupport.containsIgnoreCase(tooltip, normalizedQuery)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Builds the top live search bar wired to {@code tabs} and {@code entries}.
     *
     * @param i18n localization bundle for search labels and tooltips
     * @param tabs settings tabbed pane to switch when focusing a match
     * @param entries indexed settings across all tabs
     * @param guardedClose callback invoked when Escape is pressed on an already-empty search field
     * @param highlightColorProvider resolves highlight colors for matched components
     * @return composed top search bar panel
     */
    public static JPanel create(
            final PluginLocalization i18n,
            final JTabbedPane tabs,
            final List<SearchEntry> entries,
            final Runnable guardedClose,
            final Function<JComponent, SettingsSearchSupport.HighlightColors> highlightColorProvider) {
        final JTextField searchField = new JTextField();
        searchField.setName(SEARCH_FIELD_NAME);
        searchField.putClientProperty(PLACEHOLDER_TEXT_PROPERTY, i18n.text(SETTINGS_SEARCH_PLACEHOLDER_KEY));
        searchField.setToolTipText(i18n.text(SETTINGS_SEARCH_TOOLTIP_KEY));
        searchField.getAccessibleContext().setAccessibleName(i18n.text(SETTINGS_SEARCH_PLACEHOLDER_KEY));

        final JLabel countLabel = new JLabel("");
        countLabel.setName(SEARCH_COUNT_LABEL_NAME);
        countLabel.setForeground(TurboismThemeTokens.textMuted(TurboismThemeTokens.isDark(countLabel)));

        final JButton prevButton =
                createSearchNavButton(SEARCH_PREV_BUTTON_NAME, "↑", i18n.text(SETTINGS_SEARCH_PREV_KEY));
        final JButton nextButton =
                createSearchNavButton(SEARCH_NEXT_BUTTON_NAME, "↓", i18n.text(SETTINGS_SEARCH_NEXT_KEY));
        final JButton clearButton =
                createSearchNavButton(SEARCH_CLEAR_BUTTON_NAME, "×", i18n.text(SETTINGS_SEARCH_CLEAR_KEY));
        prevButton.setEnabled(false);
        nextButton.setEnabled(false);
        clearButton.setEnabled(false);

        final SettingsSearchSupport.SearchHighlightState highlightState =
                new SettingsSearchSupport.SearchHighlightState(highlightColorProvider);
        final List<SearchEntry> matches = new ArrayList<>();
        final int[] currentIndex = {-1};

        final Consumer<Integer> focusMatch = targetIndex -> {
            if (matches.isEmpty() || targetIndex < 0 || targetIndex >= matches.size()) {
                return;
            }
            currentIndex[0] = targetIndex;
            final SearchEntry active = matches.get(targetIndex);
            if (active.tabIndex() >= 0 && active.tabIndex() < tabs.getTabCount()) {
                tabs.setSelectedIndex(active.tabIndex());
            }
            if (active.sectionPanel() != null) {
                CollapsibleSection.setExpanded(active.sectionPanel(), true);
            }
            final JComponent scrollTarget = SettingsSearchSupport.firstScrollTarget(active.components());
            if (scrollTarget != null) {
                SettingsSearchSupport.scrollSettingIntoView(scrollTarget);
            }
            countLabel.setText(i18n.format(SETTINGS_SEARCH_COUNT_KEY, targetIndex + 1, matches.size()));
        };

        final Runnable updateSearch = () -> {
            highlightState.clear();
            matches.clear();
            currentIndex[0] = -1;
            final String query = SettingsSearchSupport.normalizeQuery(searchField.getText());
            if (query.isEmpty()) {
                countLabel.setText("");
                prevButton.setEnabled(false);
                nextButton.setEnabled(false);
                clearButton.setEnabled(false);
                return;
            }
            clearButton.setEnabled(true);
            for (SearchEntry entry : entries) {
                if (entry.matches(query)) {
                    matches.add(entry);
                }
            }
            if (matches.isEmpty()) {
                countLabel.setText(i18n.text(SETTINGS_SEARCH_NO_MATCHES_KEY));
                prevButton.setEnabled(false);
                nextButton.setEnabled(false);
                return;
            }
            for (SearchEntry match : matches) {
                if (match.sectionPanel() != null) {
                    CollapsibleSection.setExpanded(match.sectionPanel(), true);
                }
                highlightState.highlight(match.components());
            }
            final boolean navigable = matches.size() > 1;
            prevButton.setEnabled(navigable);
            nextButton.setEnabled(navigable);
            focusMatch.accept(0);
        };

        final Runnable navigateNext = () -> {
            if (!matches.isEmpty()) {
                focusMatch.accept((currentIndex[0] + 1) % matches.size());
            }
        };
        final Runnable navigatePrev = () -> {
            if (!matches.isEmpty()) {
                focusMatch.accept((currentIndex[0] - 1 + matches.size()) % matches.size());
            }
        };

        prevButton.addActionListener(ignored -> navigatePrev.run());
        nextButton.addActionListener(ignored -> navigateNext.run());
        clearButton.addActionListener(ignored -> {
            searchField.setText("");
            searchField.requestFocusInWindow();
        });

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                updateSearch.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                updateSearch.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                updateSearch.run();
            }
        });

        searchField
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), SEARCH_ESCAPE_ACTION_KEY);
        searchField.getActionMap().put(SEARCH_ESCAPE_ACTION_KEY, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!searchField.getText().isEmpty()) {
                    searchField.setText("");
                } else {
                    guardedClose.run();
                }
            }
        });
        searchField
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), SEARCH_NEXT_ACTION_KEY);
        searchField.getActionMap().put(SEARCH_NEXT_ACTION_KEY, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                navigateNext.run();
            }
        });
        searchField
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), SEARCH_PREV_ACTION_KEY);
        searchField.getActionMap().put(SEARCH_PREV_ACTION_KEY, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent event) {
                navigatePrev.run();
            }
        });

        final JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, SEARCH_BAR_GAP, 0));
        controls.setOpaque(false);
        controls.add(countLabel);
        controls.add(prevButton);
        controls.add(nextButton);
        controls.add(clearButton);

        final JPanel bar = new JPanel(new BorderLayout(SEARCH_BAR_GAP, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(
                SEARCH_BAR_PADDING_TOP,
                SEARCH_BAR_PADDING_HORIZONTAL,
                SEARCH_BAR_PADDING_BOTTOM,
                SEARCH_BAR_PADDING_HORIZONTAL));
        bar.add(searchField, BorderLayout.CENTER);
        bar.add(controls, BorderLayout.EAST);
        return bar;
    }

    /**
     * Creates a pending search entry for a standalone settings action button.
     *
     * @param controlId stable identifier for the button
     * @param button rendered action button
     * @return pending search entry indexing the button's label and tooltip
     */
    public static PendingSearchEntry forButton(final String controlId, final JButton button) {
        return new PendingSearchEntry(
                null, null, controlId, button.getText(), List.of(), collectTooltips(button), List.of(button));
    }

    /**
     * Collects distinct plain-text tooltips from the supplied components.
     *
     * @param components components whose tooltips should be indexed
     * @return immutable list of distinct non-empty plain-text tooltips
     */
    public static List<String> collectTooltips(final JComponent... components) {
        final List<String> tooltips = new ArrayList<>();
        for (JComponent component : components) {
            if (component == null) {
                continue;
            }
            final String plain = SettingsSearchSupport.stripHtml(component.getToolTipText());
            if (!plain.isEmpty() && !tooltips.contains(plain)) {
                tooltips.add(plain);
            }
        }
        return List.copyOf(tooltips);
    }

    /**
     * Collects distinct plain-text tooltips from the supplied components and their direct children.
     *
     * @param components rendered row components
     * @return immutable list of distinct non-empty plain-text tooltips
     */
    public static List<String> collectTooltips(final List<JComponent> components) {
        final List<String> tooltips = new ArrayList<>();
        for (JComponent component : components) {
            final String plain = SettingsSearchSupport.stripHtml(component.getToolTipText());
            if (!plain.isEmpty() && !tooltips.contains(plain)) {
                tooltips.add(plain);
            }
            for (Component child : component.getComponents()) {
                if (child instanceof JComponent childComponent) {
                    final String childTip = SettingsSearchSupport.stripHtml(childComponent.getToolTipText());
                    if (!childTip.isEmpty() && !tooltips.contains(childTip)) {
                        tooltips.add(childTip);
                    }
                }
            }
        }
        return List.copyOf(tooltips);
    }

    /**
     * Captures the Swing components appended to {@code content} since {@code beforeCount}.
     *
     * @param content container panel that received newly rendered controls
     * @param beforeCount component count prior to rendering the control
     * @return immutable list of newly added {@link JComponent} instances
     */
    public static List<JComponent> captureAddedComponents(final JPanel content, final int beforeCount) {
        final int afterCount = content.getComponentCount();
        if (afterCount <= beforeCount) {
            return List.of();
        }
        final List<JComponent> captured = new ArrayList<>(afterCount - beforeCount);
        for (int i = beforeCount; i < afterCount; i++) {
            if (content.getComponent(i) instanceof JComponent component) {
                captured.add(component);
            }
        }
        return List.copyOf(captured);
    }

    /**
     * Extracts display labels for all options of a {@link SettingsControl.Choice} control.
     *
     * @param control declarative settings control
     * @return option labels for choice controls, or an empty list for other control types
     */
    public static List<String> extractOptionLabels(final SettingsControl control) {
        if (control instanceof SettingsControl.Choice choice) {
            return choice.options().stream().map(SettingsControl.Option::label).toList();
        }
        return List.of();
    }

    private static JButton createSearchNavButton(final String name, final String symbol, final String tooltip) {
        final JButton button = new JButton(symbol);
        button.setName(name);
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
        button.setFocusable(false);
        button.setMargin(
                new Insets(SEARCH_NAV_MARGIN_V, SEARCH_NAV_MARGIN_H, SEARCH_NAV_MARGIN_V, SEARCH_NAV_MARGIN_H));
        return button;
    }
}
