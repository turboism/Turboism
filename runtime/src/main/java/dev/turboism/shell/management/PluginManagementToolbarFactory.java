package dev.turboism.shell.management;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.Objects;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Builds the filter bar and two-row action toolbar for the installed-plugins dialog.
 */
public final class PluginManagementToolbarFactory {

    /** Created controls and composed panels wired back into the owning dialog. */
    public record Controls(
            JTextField filterField,
            JComboBox<String> runtimeFilter,
            JComboBox<String> statusFilter,
            JButton checkUpdatesButton,
            JButton updateAllButton,
            JButton installButton,
            JButton enableButton,
            JButton disableButton,
            JButton restrictedModeButton,
            JButton disableAllButton,
            JButton uninstallButton,
            JButton settingsButton,
            JButton detailsButton,
            JButton refreshButton,
            JPanel filteringPanel,
            JPanel actionsPanel) {}

    /** Action callbacks triggered by toolbar controls. */
    public record Actions(
            Runnable onFilterChanged,
            Runnable onCheckUpdates,
            Runnable onUpdateAll,
            Runnable onOpenMarket,
            Runnable onInstall,
            Runnable onEnableSelected,
            Runnable onDisableSelected,
            Runnable onToggleRestrictedMode,
            Runnable onDisableAll,
            Runnable onUninstallSelected,
            Runnable onOpenSettings,
            Runnable onShowDetails,
            Runnable onRefresh) {}

    private static final int BUTTON_GAP = 6;
    private static final int FILTER_COLUMNS = 16;
    private static final String COMMON_REFRESH_KEY = "common.refresh";
    private static final String PLUGINS_FILTER_KEY = "plugins.filter";
    private static final String PLUGINS_FILTER_TOOLTIP_KEY = "plugins.filter.tooltip";
    private static final String PLUGINS_STATUS_FILTER_ALL_KEY = "plugins.status-filter.all";
    private static final String PLUGINS_STATUS_FILTER_ENABLED_KEY = "plugins.status-filter.enabled";
    private static final String PLUGINS_STATUS_FILTER_DISABLED_KEY = "plugins.status-filter.disabled";
    private static final String PLUGINS_STATUS_FILTER_FAILED_KEY = "plugins.status-filter.failed";
    private static final String PLUGINS_STATUS_FILTER_PENDING_KEY = "plugins.status-filter.pending";
    private static final String PLUGINS_STATUS_FILTER_TOOLTIP_KEY = "plugins.status-filter.tooltip";
    private static final String PLUGINS_UPDATES_CHECK_KEY = "plugins.updates.check";
    private static final String PLUGINS_UPDATES_UPDATE_ALL_KEY = "plugins.updates.update-all";
    private static final String PLUGINS_MARKET_OPEN_KEY = "plugins.market.open";
    private static final String PLUGINS_INSTALL_KEY = "plugins.install";
    private static final String PLUGINS_ENABLE_KEY = "plugins.enable";
    private static final String PLUGINS_DISABLE_KEY = "plugins.disable";
    private static final String PLUGINS_DISABLE_ALL_KEY = "plugins.disable-all";
    private static final String PLUGINS_RESTRICTED_MODE_TOGGLE_NAME = "plugins.restricted-mode.toggle";
    private static final String PLUGINS_RESTRICTED_MODE_ENABLE_KEY = "plugins.restricted-mode.enable";
    private static final String PLUGINS_UNINSTALL_KEY = "plugins.uninstall";
    private static final String PLUGINS_SETTINGS_KEY = "plugins.settings";
    private static final String PLUGINS_DETAILS_KEY = "plugins.details";

    private PluginManagementToolbarFactory() {}

    /**
     * Builds the filter bar and action toolbar controls for the installed-plugins dialog.
     *
     * @param i18n localization helper for button labels and tooltips
     * @param actions callbacks invoked by filter and action controls
     * @return created controls and composed Swing panels
     */
    public static Controls create(final PluginLocalization i18n, final Actions actions) {
        Objects.requireNonNull(i18n, "i18n");
        Objects.requireNonNull(actions, "actions");

        final JTextField filter = new JTextField(FILTER_COLUMNS);
        filter.setToolTipText(i18n.text(PLUGINS_FILTER_TOOLTIP_KEY));
        final JComboBox<String> runtimeFilter = new JComboBox<>(new String[] {
            i18n.text("plugins.runtime.all"), i18n.text("plugins.runtime.java"), i18n.text("plugins.runtime.python")
        });
        final JComboBox<String> statusFilter = new JComboBox<>(new String[] {
            i18n.text(PLUGINS_STATUS_FILTER_ALL_KEY),
            i18n.text(PLUGINS_STATUS_FILTER_ENABLED_KEY),
            i18n.text(PLUGINS_STATUS_FILTER_DISABLED_KEY),
            i18n.text(PLUGINS_STATUS_FILTER_FAILED_KEY),
            i18n.text(PLUGINS_STATUS_FILTER_PENDING_KEY)
        });
        statusFilter.setToolTipText(i18n.text(PLUGINS_STATUS_FILTER_TOOLTIP_KEY));
        runtimeFilter.addActionListener(ignored -> actions.onFilterChanged().run());
        statusFilter.addActionListener(ignored -> actions.onFilterChanged().run());
        filter.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                actions.onFilterChanged().run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                actions.onFilterChanged().run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                actions.onFilterChanged().run();
            }
        });

        final JButton checkUpdates = new JButton(i18n.text(PLUGINS_UPDATES_CHECK_KEY));
        checkUpdates.setName(PLUGINS_UPDATES_CHECK_KEY);
        checkUpdates.addActionListener(ignored -> actions.onCheckUpdates().run());
        final JButton updateAll = new JButton(i18n.text(PLUGINS_UPDATES_UPDATE_ALL_KEY));
        updateAll.setName(PLUGINS_UPDATES_UPDATE_ALL_KEY);
        updateAll.addActionListener(ignored -> actions.onUpdateAll().run());
        final JButton openMarket = new JButton(i18n.text(PLUGINS_MARKET_OPEN_KEY));
        openMarket.setName(PLUGINS_MARKET_OPEN_KEY);
        openMarket.addActionListener(ignored -> actions.onOpenMarket().run());
        final JButton install = new JButton(i18n.text(PLUGINS_INSTALL_KEY));
        install.addActionListener(ignored -> actions.onInstall().run());
        final JButton enable = new JButton(i18n.text(PLUGINS_ENABLE_KEY));
        enable.addActionListener(ignored -> actions.onEnableSelected().run());
        final JButton disable = new JButton(i18n.text(PLUGINS_DISABLE_KEY));
        disable.addActionListener(ignored -> actions.onDisableSelected().run());
        final JButton restrictedMode = new JButton(i18n.text(PLUGINS_RESTRICTED_MODE_ENABLE_KEY));
        restrictedMode.setName(PLUGINS_RESTRICTED_MODE_TOGGLE_NAME);
        restrictedMode.addActionListener(
                ignored -> actions.onToggleRestrictedMode().run());
        final JButton disableAll = new JButton(i18n.text(PLUGINS_DISABLE_ALL_KEY));
        disableAll.setName(PLUGINS_DISABLE_ALL_KEY);
        disableAll.addActionListener(ignored -> actions.onDisableAll().run());
        final JButton uninstall = new JButton(i18n.text(PLUGINS_UNINSTALL_KEY));
        uninstall.addActionListener(ignored -> actions.onUninstallSelected().run());
        final JButton settings = new JButton(i18n.text(PLUGINS_SETTINGS_KEY));
        settings.setName(PLUGINS_SETTINGS_KEY);
        settings.addActionListener(ignored -> actions.onOpenSettings().run());
        final JButton details = new JButton(i18n.text(PLUGINS_DETAILS_KEY));
        details.addActionListener(ignored -> actions.onShowDetails().run());
        final JButton refresh = new JButton(i18n.text(COMMON_REFRESH_KEY));
        refresh.addActionListener(ignored -> actions.onRefresh().run());

        final JPanel filtering = new JPanel(new FlowLayout(FlowLayout.LEFT, BUTTON_GAP, 0));
        filtering.add(new JLabel(i18n.text(PLUGINS_FILTER_KEY)));
        filtering.add(filter);
        filtering.add(runtimeFilter);
        filtering.add(statusFilter);

        final JPanel acquire = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        acquire.add(restrictedMode);
        acquire.add(disableAll);
        acquire.add(checkUpdates);
        acquire.add(updateAll);
        acquire.add(openMarket);
        acquire.add(install);
        final JPanel selection = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        selection.add(enable);
        selection.add(disable);
        selection.add(uninstall);
        selection.add(settings);
        selection.add(details);
        selection.add(refresh);
        final JPanel actionsPanel = new JPanel(new BorderLayout(0, BUTTON_GAP));
        actionsPanel.add(acquire, BorderLayout.NORTH);
        actionsPanel.add(selection, BorderLayout.SOUTH);

        return new Controls(
                filter,
                runtimeFilter,
                statusFilter,
                checkUpdates,
                updateAll,
                install,
                enable,
                disable,
                restrictedMode,
                disableAll,
                uninstall,
                settings,
                details,
                refresh,
                filtering,
                actionsPanel);
    }
}
