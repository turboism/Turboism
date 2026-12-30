package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Component;
import java.awt.Container;
import java.awt.FlowLayout;
import java.awt.Insets;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.Document;

/** Shared inline reset-button, reset context-menu, built-in row, and tab-level reset helpers for settings dialogs. */
public final class SettingsResetControls {

    /** Component name suffix applied to inline reset buttons ({@code "<controlId>.reset"}). */
    public static final String RESET_BUTTON_SUFFIX = ".reset";

    /** Localization key for the inline reset button glyph. */
    public static final String RESET_CONTROL_LABEL_KEY = "settings.reset-control";

    /** Localization key for the inline reset button tooltip. */
    public static final String RESET_CONTROL_TOOLTIP_KEY = "settings.reset-control.tooltip";

    /** Localization key for the right-click reset menu item. */
    public static final String RESET_CONTROL_MENU_KEY = "settings.reset-control.menu";

    private static final String BUTTON_TYPE_PROPERTY = "JButton.buttonType";
    private static final String BUTTON_TYPE_BORDERLESS = "borderless";
    private static final int RESET_BUTTON_MARGIN_V = 1;
    private static final int RESET_BUTTON_MARGIN_H = 6;

    /**
     * Tracks whether a rendered control declares a default value and how to reset its UI state.
     *
     * @param hasDefault whether the control declares a default value
     * @param isDefault supplies {@code true} when the control currently matches its default value
     * @param resetAction resets the control UI to its default value and returns {@code true} if anything changed
     */
    public record ResetHandle(boolean hasDefault, BooleanSupplier isDefault, BooleanSupplier resetAction) {}

    /** Adds a two-column or three-column form row to a settings panel. */
    @FunctionalInterface
    public interface FormRowAdder {
        /**
         * Adds a row to {@code panel} at {@code row}.
         *
         * @param panel target settings form panel
         * @param row zero-based row index
         * @param label leading caption or checkbox
         * @param input main input or trailing panel
         * @param trailingAction optional trailing reset button, or {@code null} for two-column rows
         */
        void addRow(JPanel panel, int row, JComponent label, Component input, JComponent trailingAction);
    }

    private SettingsResetControls() {}

    /**
     * Creates a borderless inline reset button that stays hidden whenever the control is already at its default.
     *
     * @param i18n localization bundle
     * @param controlId stable settings control identifier
     * @param isDefault supplies {@code true} when the control currently matches its default value
     * @param resetAction resets the control to its default value
     * @return configured inline reset button
     */
    public static JButton createInlineResetButton(
            final PluginLocalization i18n,
            final String controlId,
            final BooleanSupplier isDefault,
            final BooleanSupplier resetAction) {
        final JButton button = new JButton(i18n.text(RESET_CONTROL_LABEL_KEY));
        button.setName(controlId + RESET_BUTTON_SUFFIX);
        button.setToolTipText(i18n.text(RESET_CONTROL_TOOLTIP_KEY));
        button.setFocusable(false);
        button.setMargin(
                new Insets(RESET_BUTTON_MARGIN_V, RESET_BUTTON_MARGIN_H, RESET_BUTTON_MARGIN_V, RESET_BUTTON_MARGIN_H));
        button.putClientProperty(BUTTON_TYPE_PROPERTY, BUTTON_TYPE_BORDERLESS);
        button.addActionListener(ignored -> {
            if (resetAction.getAsBoolean()) {
                syncResetButtonVisibility(button, isDefault.getAsBoolean());
            }
        });
        button.setVisible(!isDefault.getAsBoolean());
        return button;
    }

    /**
     * Installs a right-click {@code Reset to Default} context menu on one or more settings components.
     *
     * @param i18n localization bundle
     * @param isDefault supplies {@code true} when the control currently matches its default value
     * @param resetAction resets the control to its default value
     * @param targets components receiving the popup menu
     */
    public static void installResetContextMenu(
            final PluginLocalization i18n,
            final BooleanSupplier isDefault,
            final BooleanSupplier resetAction,
            final JComponent... targets) {
        final JPopupMenu menu = new JPopupMenu();
        final JMenuItem resetItem = new JMenuItem(i18n.text(RESET_CONTROL_MENU_KEY));
        resetItem.addActionListener(ignored -> {
            if (resetAction.getAsBoolean()) {
                resetItem.setEnabled(!isDefault.getAsBoolean());
            }
        });
        menu.add(resetItem);
        menu.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(final PopupMenuEvent event) {
                resetItem.setEnabled(!isDefault.getAsBoolean());
            }

            @Override
            public void popupMenuWillBecomeInvisible(final PopupMenuEvent event) {}

            @Override
            public void popupMenuCanceled(final PopupMenuEvent event) {}
        });
        for (JComponent target : targets) {
            if (target != null) {
                target.setComponentPopupMenu(menu);
            }
        }
    }

    /**
     * Updates an inline reset button's visibility so it is shown only when the control differs from its default.
     *
     * @param button inline reset button, or {@code null}
     * @param atDefault {@code true} when the control currently matches its default value
     */
    public static void syncResetButtonVisibility(final JButton button, final boolean atDefault) {
        if (button == null) {
            return;
        }
        final boolean shouldShow = !atDefault;
        if (button.isVisible() != shouldShow) {
            button.setVisible(shouldShow);
            final Container parent = button.getParent();
            if (parent != null) {
                parent.revalidate();
                parent.repaint();
            }
        }
    }

    /**
     * Attaches a document listener that forwards all text mutations to {@code notifyDirty}.
     *
     * @param document Swing text document to observe
     * @param notifyDirty callback invoked on insert, remove, and attribute updates
     */
    public static void attachDocumentDirtyListener(final Document document, final Runnable notifyDirty) {
        document.addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                notifyDirty.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                notifyDirty.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                notifyDirty.run();
            }
        });
    }

    /**
     * Compares a saved password string against a raw password character buffer without allocating a new string.
     *
     * @param saved previously saved or default password string
     * @param raw current password field characters
     * @return {@code true} if lengths or any character differ
     */
    public static boolean passwordDiffers(final String saved, final char[] raw) {
        if (saved.length() != raw.length) {
            return true;
        }
        for (int i = 0; i < raw.length; i++) {
            if (saved.charAt(i) != raw[i]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a built-in checkbox row with inline reset button, context menu, reset handle, and search entry.
     *
     * @param i18n localization bundle
     * @param rowAdder callback adding the row to the form panel
     * @param panel target form panel
     * @param row zero-based form row index
     * @param controlId stable control identifier
     * @param checkBox built-in checkbox component
     * @param defaultValue default boolean value
     * @param notifyDirty dirty-state notification callback
     * @param resets accumulator for tab-level reset handles
     * @param searchEntries accumulator for cross-tab search entries
     */
    public static void addBuiltinCheckBoxRow(
            final PluginLocalization i18n,
            final FormRowAdder rowAdder,
            final JPanel panel,
            final int row,
            final String controlId,
            final JCheckBox checkBox,
            final boolean defaultValue,
            final Runnable notifyDirty,
            final List<ResetHandle> resets,
            final List<SettingsSearchBar.PendingSearchEntry> searchEntries) {
        final BooleanSupplier isDefault = () -> checkBox.isSelected() == defaultValue;
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (checkBox.isSelected() == defaultValue) {
                syncReset.run();
                return false;
            }
            checkBox.setSelected(defaultValue);
            syncReset.run();
            notifyDirty.run();
            return true;
        };
        checkBox.addItemListener(ignored -> syncReset.run());
        final JButton resetButton = createInlineResetButton(i18n, controlId, isDefault, resetAction);
        resetButtonRef[0] = resetButton;
        installResetContextMenu(i18n, isDefault, resetAction, checkBox);
        final JPanel trailing = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        trailing.setOpaque(false);
        trailing.add(resetButton);
        rowAdder.addRow(panel, row, checkBox, trailing, null);
        resets.add(new ResetHandle(true, isDefault, resetAction));
        searchEntries.add(new SettingsSearchBar.PendingSearchEntry(
                null,
                null,
                controlId,
                checkBox.getText(),
                List.of(),
                SettingsSearchBar.collectTooltips(checkBox),
                List.of(checkBox)));
    }

    /**
     * Adds a built-in combo-box row with inline reset button, context menu, reset handle, and search entry.
     *
     * @param i18n localization bundle
     * @param rowAdder callback adding the row to the form panel
     * @param panel target form panel
     * @param row zero-based form row index
     * @param controlId stable control identifier
     * @param label row caption label
     * @param combo built-in combo box
     * @param defaultValue default selected item
     * @param optionLabels searchable option labels
     * @param notifyDirty dirty-state notification callback
     * @param resets accumulator for tab-level reset handles
     * @param searchEntries accumulator for cross-tab search entries
     */
    public static void addBuiltinComboRow(
            final PluginLocalization i18n,
            final FormRowAdder rowAdder,
            final JPanel panel,
            final int row,
            final String controlId,
            final JLabel label,
            final JComboBox<String> combo,
            final String defaultValue,
            final List<String> optionLabels,
            final Runnable notifyDirty,
            final List<ResetHandle> resets,
            final List<SettingsSearchBar.PendingSearchEntry> searchEntries) {
        final BooleanSupplier isDefault = () -> Objects.equals(defaultValue, combo.getSelectedItem());
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (Objects.equals(defaultValue, combo.getSelectedItem())) {
                syncReset.run();
                return false;
            }
            combo.setSelectedItem(defaultValue);
            syncReset.run();
            notifyDirty.run();
            return true;
        };
        combo.addActionListener(ignored -> syncReset.run());
        final JButton resetButton = createInlineResetButton(i18n, controlId, isDefault, resetAction);
        resetButtonRef[0] = resetButton;
        installResetContextMenu(i18n, isDefault, resetAction, label, combo);
        rowAdder.addRow(panel, row, label, combo, resetButton);
        resets.add(new ResetHandle(true, isDefault, resetAction));
        searchEntries.add(new SettingsSearchBar.PendingSearchEntry(
                null,
                null,
                controlId,
                label.getText(),
                optionLabels,
                SettingsSearchBar.collectTooltips(label, combo),
                List.of(label, combo)));
    }

    /**
     * Adds a built-in integer spinner row with inline reset button, context menu, reset handle, and search entry.
     *
     * @param i18n localization bundle
     * @param rowAdder callback adding the row to the form panel
     * @param panel target form panel
     * @param row zero-based form row index
     * @param controlId stable control identifier
     * @param label row caption label
     * @param spinner built-in spinner
     * @param defaultValue default integer value
     * @param notifyDirty dirty-state notification callback
     * @param resets accumulator for tab-level reset handles
     * @param searchEntries accumulator for cross-tab search entries
     */
    public static void addBuiltinSpinnerRow(
            final PluginLocalization i18n,
            final FormRowAdder rowAdder,
            final JPanel panel,
            final int row,
            final String controlId,
            final JLabel label,
            final JSpinner spinner,
            final int defaultValue,
            final Runnable notifyDirty,
            final List<ResetHandle> resets,
            final List<SettingsSearchBar.PendingSearchEntry> searchEntries) {
        final BooleanSupplier isDefault = () -> ((Number) spinner.getValue()).intValue() == defaultValue;
        final JButton[] resetButtonRef = {null};
        final Runnable syncReset = () -> syncResetButtonVisibility(resetButtonRef[0], isDefault.getAsBoolean());
        final BooleanSupplier resetAction = () -> {
            if (((Number) spinner.getValue()).intValue() == defaultValue) {
                syncReset.run();
                return false;
            }
            spinner.setValue(defaultValue);
            syncReset.run();
            notifyDirty.run();
            return true;
        };
        spinner.addChangeListener(ignored -> syncReset.run());
        final JButton resetButton = createInlineResetButton(i18n, controlId, isDefault, resetAction);
        resetButtonRef[0] = resetButton;
        installResetContextMenu(i18n, isDefault, resetAction, label, spinner);
        rowAdder.addRow(panel, row, label, spinner, resetButton);
        resets.add(new ResetHandle(true, isDefault, resetAction));
        searchEntries.add(new SettingsSearchBar.PendingSearchEntry(
                null,
                null,
                controlId,
                label.getText(),
                List.of(),
                SettingsSearchBar.collectTooltips(label, spinner),
                List.of(label, spinner)));
    }

    /**
     * Returns whether the currently selected tab in {@code tabs} has at least one non-default resettable control.
     *
     * @param tabs settings tabbed pane
     * @param resetsByTabIndex reset handles grouped by tab index
     * @return {@code true} if the active tab can be reset
     */
    public static boolean canResetActiveTab(final JTabbedPane tabs, final List<List<ResetHandle>> resetsByTabIndex) {
        final int selected = tabs.getSelectedIndex();
        if (selected < 0 || selected >= resetsByTabIndex.size()) {
            return false;
        }
        for (ResetHandle handle : resetsByTabIndex.get(selected)) {
            if (handle.hasDefault() && !handle.isDefault().getAsBoolean()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether the currently selected tab in {@code tabs} has at least one control declaring a default value.
     *
     * @param tabs settings tabbed pane
     * @param resetsByTabIndex reset handles grouped by tab index
     * @return {@code true} if the active tab declares at least one resettable default
     */
    public static boolean hasDefaultInActiveTab(
            final JTabbedPane tabs, final List<List<ResetHandle>> resetsByTabIndex) {
        final int selected = tabs.getSelectedIndex();
        if (selected < 0 || selected >= resetsByTabIndex.size()) {
            return false;
        }
        for (ResetHandle handle : resetsByTabIndex.get(selected)) {
            if (handle.hasDefault()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resets all non-default controls on the currently selected tab in {@code tabs} without persisting to disk.
     *
     * @param tabs settings tabbed pane
     * @param resetsByTabIndex reset handles grouped by tab index
     */
    public static void resetActiveTab(final JTabbedPane tabs, final List<List<ResetHandle>> resetsByTabIndex) {
        final int selected = tabs.getSelectedIndex();
        if (selected < 0 || selected >= resetsByTabIndex.size()) {
            return;
        }
        boolean anyReset = false;
        for (ResetHandle handle : resetsByTabIndex.get(selected)) {
            if (handle.hasDefault() && handle.resetAction().getAsBoolean()) {
                anyReset = true;
            }
        }
        if (anyReset) {
            tabs.repaint();
        }
    }
}
