package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.shell.shared.ShellHtml;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.ui.panel.CollapsibleSection;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingConstants;

/** Empty-state views, search matching, and form-grid helpers for {@link PluginSettingsWindow}. */
final class PluginSettingsViewSupport {

    private static final int LAYOUT_GAP = 8;

    private PluginSettingsViewSupport() {}

    static JPanel createEmptyPluginsPanel(
            final PluginLocalization i18n, final Runnable openInstalledPlugins, final Runnable openPluginMarket) {
        final JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        final JLabel title = new JLabel(i18n.text("plugin-settings.no-plugins"), SwingConstants.CENTER);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 14f));

        final JLabel guidance = new JLabel(
                "<html><div style='text-align:center;width:360px;'>"
                        + ShellHtml.escape(i18n.text("plugin-settings.no-plugins.guidance"))
                        + "</div></html>",
                SwingConstants.CENTER);
        guidance.setAlignmentX(Component.CENTER_ALIGNMENT);
        guidance.setForeground(ShellThemeTokens.mutedForeground(ShellThemeTokens.isDark(guidance)));

        stack.add(title);
        stack.add(Box.createVerticalStrut(8));
        stack.add(guidance);

        if (openInstalledPlugins != null || openPluginMarket != null) {
            final JPanel links = new JPanel(new FlowLayout(FlowLayout.CENTER, LAYOUT_GAP, 0));
            links.setOpaque(false);
            links.setAlignmentX(Component.CENTER_ALIGNMENT);
            if (openInstalledPlugins != null) {
                final JButton pluginsBtn = new JButton(i18n.text("plugin-settings.empty.open-plugins"));
                pluginsBtn.setName("plugin-settings.empty.open-plugins");
                pluginsBtn.addActionListener(e -> openInstalledPlugins.run());
                links.add(pluginsBtn);
            }
            if (openPluginMarket != null) {
                final JButton marketBtn = new JButton(i18n.text("plugin-settings.empty.open-market"));
                marketBtn.setName("plugin-settings.empty.open-market");
                marketBtn.addActionListener(e -> openPluginMarket.run());
                links.add(marketBtn);
            }
            stack.add(Box.createVerticalStrut(14));
            stack.add(links);
        }

        final JPanel wrapper = new JPanel(new GridBagLayout());
        wrapper.add(stack, new GridBagConstraints());
        return wrapper;
    }

    static JPanel createEmptyFilterPanel(final PluginLocalization i18n, final Runnable onClear) {
        final JPanel stack = new JPanel();
        stack.setOpaque(false);
        stack.setLayout(new BoxLayout(stack, BoxLayout.Y_AXIS));
        stack.setBorder(BorderFactory.createEmptyBorder(16, 12, 16, 12));

        final JLabel label = new JLabel(
                "<html><div style='text-align:center;width:180px;'>"
                        + ShellHtml.escape(i18n.text("plugin-settings.no-matches"))
                        + "</div></html>",
                SwingConstants.CENTER);
        label.setAlignmentX(Component.CENTER_ALIGNMENT);
        label.setForeground(ShellThemeTokens.mutedForeground(ShellThemeTokens.isDark(label)));

        final JButton clearButton = new JButton(i18n.text("common.clear-filters"));
        clearButton.setAlignmentX(Component.CENTER_ALIGNMENT);
        clearButton.addActionListener(e -> onClear.run());

        stack.add(label);
        stack.add(Box.createVerticalStrut(10));
        stack.add(clearButton);

        final JPanel wrapper = new JPanel(new GridBagLayout());
        wrapper.setBorder(BorderFactory.createLineBorder(ShellThemeTokens.borderColor()));
        wrapper.add(stack, new GridBagConstraints());
        return wrapper;
    }

    static boolean matchesPluginEntry(final PluginSettingsWindow.PluginEntry entry, final String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) {
            return true;
        }
        if (SettingsSearchSupport.containsIgnoreCase(entry.name(), normalizedQuery)) {
            return true;
        }
        if (SettingsSearchSupport.containsIgnoreCase(entry.id(), normalizedQuery)) {
            return true;
        }
        for (String tabTitle : entry.tabTitles()) {
            if (SettingsSearchSupport.containsIgnoreCase(tabTitle, normalizedQuery)) {
                return true;
            }
        }
        for (PluginSettingsWindow.IndexedSetting setting : entry.settings()) {
            if (setting.matches(normalizedQuery)) {
                return true;
            }
        }
        return false;
    }

    static int findFirstMatchingTabIndex(final List<String> tabTitles, final String normalizedQuery) {
        for (int i = 0; i < tabTitles.size(); i++) {
            if (SettingsSearchSupport.containsIgnoreCase(tabTitles.get(i), normalizedQuery)) {
                return i;
            }
        }
        return -1;
    }

    static void applySearchHighlights(
            final PluginSettingsWindow.PluginEntry selected,
            final String normalizedQuery,
            final Map<String, JTabbedPane> pluginTabbedPanes,
            final SettingsSearchSupport.SearchHighlightState highlightState) {
        highlightState.clear();
        if (selected == null || normalizedQuery == null || normalizedQuery.isEmpty()) {
            return;
        }
        final List<PluginSettingsWindow.IndexedSetting> matches = new ArrayList<>();
        for (PluginSettingsWindow.IndexedSetting setting : selected.settings()) {
            if (setting.matches(normalizedQuery)) {
                matches.add(setting);
            }
        }
        final JTabbedPane tabbed = pluginTabbedPanes.get(selected.id());
        if (matches.isEmpty()) {
            final int matchingTab = findFirstMatchingTabIndex(selected.tabTitles(), normalizedQuery);
            if (tabbed != null && matchingTab >= 0 && matchingTab < tabbed.getTabCount()) {
                tabbed.setSelectedIndex(matchingTab);
            }
            return;
        }
        final PluginSettingsWindow.IndexedSetting firstMatch = matches.get(0);
        if (tabbed != null && firstMatch.tabIndex() >= 0 && firstMatch.tabIndex() < tabbed.getTabCount()) {
            tabbed.setSelectedIndex(firstMatch.tabIndex());
        }
        for (PluginSettingsWindow.IndexedSetting match : matches) {
            if (match.sectionPanel() != null) {
                CollapsibleSection.setExpanded(match.sectionPanel(), true);
            }
            highlightState.highlight(match.components());
        }
        final JComponent scrollTarget = SettingsSearchSupport.firstScrollTarget(firstMatch.components());
        if (scrollTarget != null) {
            SettingsSearchSupport.scrollSettingIntoView(scrollTarget);
        }
    }

    static int findIndexByPluginId(
            final DefaultListModel<PluginSettingsWindow.PluginEntry> model, final String pluginId) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).id().equals(pluginId)) {
                return i;
            }
        }
        return -1;
    }

    static List<JComponent> captureAddedComponents(final JPanel content, final int beforeCount) {
        final List<JComponent> added = new ArrayList<>();
        for (int i = beforeCount; i < content.getComponentCount(); i++) {
            if (content.getComponent(i) instanceof JComponent component) {
                added.add(component);
            }
        }
        return added;
    }

    static List<String> extractOptionLabels(final SettingsControl control) {
        if (control instanceof SettingsControl.Choice choice) {
            return choice.options().stream().map(SettingsControl.Option::label).toList();
        }
        return List.of();
    }

    static JPanel form() {
        final JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        return panel;
    }

    static void grid(final JPanel panel, final int row, final JComponent component) {
        final GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = row;
        c.gridwidth = 2;
        c.weightx = 1.0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(4, 0, 4, 0);
        panel.add(component, c);
    }

    static void grid(final JPanel panel, final int row, final JLabel label, final JComponent component) {
        final GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = row;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.insets = new Insets(4, 0, 4, 12);
        panel.add(label, labelConstraints);
        final GridBagConstraints valueConstraints = new GridBagConstraints();
        valueConstraints.gridx = 1;
        valueConstraints.gridy = row;
        valueConstraints.weightx = 1.0;
        valueConstraints.fill = GridBagConstraints.HORIZONTAL;
        valueConstraints.insets = new Insets(4, 0, 4, 0);
        panel.add(component, valueConstraints);
    }

    static void flushPluginSection(
            final JPanel outer,
            final PendingPluginSection pending,
            final List<PluginSettingsWindow.IndexedSetting> indexedSettings,
            final java.util.Locale locale) {
        if (pending == null) {
            return;
        }
        final JPanel section = CollapsibleSection.create(pending.title(), pending.content(), true, locale, null);
        dev.turboism.shell.shared.ShellWindowHost.addFormSection(
                outer, dev.turboism.shell.shared.ShellWindowHost.nextFormRow(outer), section);
        if (indexedSettings != null) {
            if (pending.items().isEmpty()) {
                if (pending.title() != null && !pending.title().isBlank()) {
                    indexedSettings.add(new PluginSettingsWindow.IndexedSetting(
                            pending.tabIndex(),
                            pending.title(),
                            section,
                            "",
                            pending.title(),
                            List.of(),
                            List.of(section)));
                }
            } else {
                for (PendingIndexedSetting item : pending.items()) {
                    indexedSettings.add(new PluginSettingsWindow.IndexedSetting(
                            pending.tabIndex(),
                            pending.title(),
                            section,
                            item.controlId(),
                            item.label(),
                            item.optionLabels(),
                            item.components()));
                }
            }
        }
    }

    static void flushSettingsSection(
            final JPanel outer,
            final PendingSettingsSection pending,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<SettingsSearchBar.PendingSearchEntry> tabSearchEntries,
            final SettingsControlRenderer controlRenderer,
            final java.util.Locale locale,
            final String legacySectionNoteId) {
        if (pending == null) {
            return;
        }
        final String groupToggleTooltip =
                controlRenderer.formatTooltipForKey(OptimizationSettingsContribution.GROUP_TOGGLE_TOOLTIP_KEY);
        final javax.swing.JCheckBox groupCheckBox = toggleCoordinator.createGroupCheckBox(
                pending.noteId(), pending.title(), groupToggleTooltip, pending.toggles());
        final boolean expandedByDefault = !legacySectionNoteId.equals(pending.noteId());
        final JPanel section =
                CollapsibleSection.create(pending.title(), pending.content(), expandedByDefault, locale, groupCheckBox);
        controlRenderer.applyControlTooltip(pending.noteId(), section);
        dev.turboism.shell.shared.ShellWindowHost.addFormSection(
                outer, dev.turboism.shell.shared.ShellWindowHost.nextFormRow(outer), section);
        final String sectionTip = SettingsSearchSupport.stripHtml(section.getToolTipText());
        if (pending.searchItems().isEmpty()) {
            final List<String> tips = sectionTip.isEmpty() ? List.of() : List.of(sectionTip);
            tabSearchEntries.add(new SettingsSearchBar.PendingSearchEntry(
                    pending.title(), section, pending.noteId(), pending.title(), List.of(), tips, List.of(section)));
        } else {
            for (SettingsSearchBar.PendingSearchEntry item : pending.searchItems()) {
                final List<String> mergedTips = new ArrayList<>(item.tooltips());
                if (!sectionTip.isEmpty() && !mergedTips.contains(sectionTip)) {
                    mergedTips.add(sectionTip);
                }
                tabSearchEntries.add(new SettingsSearchBar.PendingSearchEntry(
                        pending.title(),
                        section,
                        item.controlId(),
                        item.label(),
                        item.optionLabels(),
                        List.copyOf(mergedTips),
                        item.components()));
            }
        }
    }

    static SettingsResetControls.ResetHandle resetHandleFromSaver(final SettingsControlRenderer.ControlSaver saver) {
        return new SettingsResetControls.ResetHandle(saver.hasDefault(), saver::isDefault, saver::resetToDefault);
    }

    static void focusFailingControl(
            final JTabbedPane tabs,
            final Map<String, Integer> tabIndices,
            final String tabId,
            final SettingsControlRenderer.ControlSaver saver) {
        final Integer tabIndex = tabIndices.get(tabId);
        if (tabIndex != null && tabIndex >= 0 && tabIndex < tabs.getTabCount()) {
            tabs.setSelectedIndex(tabIndex);
        }
        SettingsControlRenderer.focusControl(saver.focusTarget());
    }

    static SettingsWindows.SaveOutcome executeSaves(
            final List<ContributedSaver> saves, final JTabbedPane tabs, final Map<String, Integer> tabIndices) {
        boolean anySaved = false;
        boolean restartRequired = false;
        for (ContributedSaver save : saves) {
            final SettingsControlRenderer.ControlSaveStatus status;
            try {
                status = save.saver().save();
            } catch (RuntimeException failure) {
                focusFailingControl(tabs, tabIndices, save.tabId(), save.saver());
                throw failure;
            }
            if (status == SettingsControlRenderer.ControlSaveStatus.REJECTED) {
                focusFailingControl(tabs, tabIndices, save.tabId(), save.saver());
                return SettingsWindows.SaveOutcome.REJECTED;
            }
            if (status == SettingsControlRenderer.ControlSaveStatus.SAVED) {
                anySaved = true;
                if (save.requiresRestart()) {
                    restartRequired = true;
                }
            }
        }
        if (!anySaved) {
            return SettingsWindows.SaveOutcome.UNCHANGED;
        }
        return restartRequired
                ? SettingsWindows.SaveOutcome.SAVED_RESTART_REQUIRED
                : SettingsWindows.SaveOutcome.SAVED_IMMEDIATE;
    }

    record ContributedSaver(String tabId, SettingsControlRenderer.ControlSaver saver, boolean requiresRestart) {}

    record PendingIndexedSetting(
            String controlId, String label, List<String> optionLabels, List<JComponent> components) {}

    record PendingPluginSection(int tabIndex, String title, JPanel content, List<PendingIndexedSetting> items) {}

    record PendingSettingsSection(
            String noteId,
            String title,
            JPanel content,
            List<PerformanceToggleCoordinator.ToggleEntry> toggles,
            List<SettingsSearchBar.PendingSearchEntry> searchItems) {}
}
