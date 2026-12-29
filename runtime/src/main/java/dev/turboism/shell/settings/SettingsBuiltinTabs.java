package dev.turboism.shell.settings;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/** Builds the built-in Runtime, Startup, and Maintenance panels for the framework settings dialog. */
public final class SettingsBuiltinTabs {

    private static final boolean DEFAULT_SAFE_MODE = false;
    private static final String DEFAULT_LOG_LEVEL = "INFO";
    private static final boolean DEFAULT_SKIP_STARTUP_UPDATE_CHECK = true;
    private static final boolean DEFAULT_SKIP_STARTUP_SPLASH = true;
    private static final boolean DEFAULT_SKIP_STARTUP_INFORMATION = true;
    private static final boolean DEFAULT_SEPARATE_EXPORT_SAVE_DIRECTORY = false;
    private static final boolean DEFAULT_USE_TEXT_ICON = false;
    private static final int LOG_STORAGE_STEP_MIB = 10;
    private static final int MAINTENANCE_FLOW_GAP = 12;
    private static final int STARTUP_CHANNEL_ROW = 0;
    private static final int ROW_LOG_LEVEL = 0;
    private static final int ROW_MAX_LOG_STORAGE = 1;
    private static final int ROW_LOCALE = 2;
    private static final int ROW_SAFE_MODE = 3;
    private static final int ROW_USE_TEXT_ICON = 4;
    private static final int ROW_SEPARATE_EXPORT_DIR = 5;
    private static final int ROW_WRITE_CONFIG_TO_PROJECT_FILE = 6;
    private static final int ROW_USE_STANDALONE_FORMAT = 7;

    private static final String TOOLTIP_SUFFIX = ".tooltip";
    private static final String SKIP_UPDATE_KEY = "settings.skip-update";
    private static final String SKIP_SPLASH_KEY = "settings.skip-splash";
    private static final String SKIP_INFORMATION_KEY = "settings.skip-information";
    private static final String SETTINGS_SAFE_MODE_KEY = "settings.safe-mode";
    private static final String SETTINGS_LOG_LEVEL_KEY = "settings.log-level";
    private static final String SETTINGS_MAX_LOG_STORAGE_KEY = "settings.max-log-storage-mib";
    private static final String SETTINGS_LOCALE_KEY = "settings.locale";
    private static final String SETTINGS_LOCALE_RESTART_KEY = "settings.locale.restart-required";
    private static final String SETTINGS_SEPARATE_EXPORT_KEY = "settings.separate-export-save-directory";
    private static final String SETTINGS_USE_TEXT_ICON_KEY = "settings.use-text-icon";
    private static final String SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY = "settings.write-config-to-project-file";
    private static final String SETTINGS_USE_STANDALONE_FORMAT_KEY = "settings.use-standalone-format";
    private static final String SETTINGS_CLEAN_EMPTY_DOCKS_KEY = "settings.clean-empty-docks";
    private static final String[] LOG_LEVEL_OPTIONS = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"};

    /** Applies a tooltip localized by key to one or more components. */
    @FunctionalInterface
    public interface TooltipSetter {
        /**
         * Applies the localized tooltip for {@code key} to {@code components}.
         *
         * @param key localization key
         * @param components components receiving the tooltip
         */
        void setTooltip(String key, JComponent... components);
    }

    /**
     * Assembled built-in Runtime and Startup tab panels, their reset handles, search entries, and value reader.
     *
     * @param runtimePanel Runtime tab form panel
     * @param runtimeResets Runtime tab reset handles
     * @param runtimeSearch Runtime tab search entries
     * @param startupPanel Startup tab form panel
     * @param startupResets Startup tab reset handles
     * @param startupSearch Startup tab search entries
     * @param currentRuntime supplier reading the current edited {@link RuntimeSettings}
     */
    public record BuiltinForms(
            JPanel runtimePanel,
            List<SettingsResetControls.ResetHandle> runtimeResets,
            List<SettingsSearchBar.PendingSearchEntry> runtimeSearch,
            JPanel startupPanel,
            List<SettingsResetControls.ResetHandle> startupResets,
            List<SettingsSearchBar.PendingSearchEntry> startupSearch,
            Supplier<RuntimeSettings> currentRuntime) {}

    /**
     * Assembled Maintenance tab panel, search entries, and profile transfer buttons.
     *
     * @param panel Maintenance tab panel
     * @param searchEntries Maintenance tab search entries
     * @param exportProfileButton export-profile button reference for busy-state toggling
     * @param importProfileButton import-profile button reference for busy-state toggling
     */
    public record MaintenancePanel(
            JPanel panel,
            List<SettingsSearchBar.PendingSearchEntry> searchEntries,
            JButton exportProfileButton,
            JButton importProfileButton) {}

    private SettingsBuiltinTabs() {}

    /**
     * Builds the built-in Runtime and Startup settings form panels and wires dirty tracking, reset controls, and
     * search metadata.
     *
     * @param i18n localization bundle
     * @param value initial persisted runtime settings
     * @param useTextIcon pre-constructed {@code useTextIcon} checkbox
     * @param localeDisplayLabel formatter mapping stored locale codes to display labels
     * @param formPanelFactory creates a new settings form panel
     * @param rowAdder adds rows to a settings form panel
     * @param tooltipSetter applies localized tooltips to components
     * @param notifyDirty dirty-state notification callback
     * @return assembled built-in Runtime and Startup forms
     */
    public static BuiltinForms buildRuntimeAndStartupForms(
            final PluginLocalization i18n,
            final RuntimeSettings value,
            final JCheckBox useTextIcon,
            final Function<String, String> localeDisplayLabel,
            final Supplier<JPanel> formPanelFactory,
            final SettingsResetControls.FormRowAdder rowAdder,
            final TooltipSetter tooltipSetter,
            final Runnable notifyDirty) {
        final JCheckBox safeMode = new JCheckBox(i18n.text(SETTINGS_SAFE_MODE_KEY), value.safeMode());
        final JComboBox<String> logLevel = new JComboBox<>(LOG_LEVEL_OPTIONS);
        final JComboBox<String> locale = new JComboBox<>(RuntimeSettings.LOCALE_OPTIONS.toArray(String[]::new));
        locale.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object item,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                final String label = item instanceof String code ? localeDisplayLabel.apply(code) : "";
                return super.getListCellRendererComponent(list, label, index, isSelected, cellHasFocus);
            }
        });
        locale.setSelectedItem(value.locale());
        logLevel.setSelectedItem(value.logLevel());
        final JSpinner maxLogStorage = new JSpinner(new SpinnerNumberModel(
                value.maxLogStorageMiB(),
                RuntimeSettings.MIN_MAX_LOG_STORAGE_MIB,
                RuntimeSettings.MAX_MAX_LOG_STORAGE_MIB,
                LOG_STORAGE_STEP_MIB));
        final JCheckBox skipUpdate = new JCheckBox(i18n.text(SKIP_UPDATE_KEY), value.skipStartupUpdateCheck());
        final JCheckBox skipSplash = new JCheckBox(i18n.text(SKIP_SPLASH_KEY), value.skipStartupSplash());
        final JCheckBox skipInformation =
                new JCheckBox(i18n.text(SKIP_INFORMATION_KEY), value.skipStartupInformation());
        tooltipSetter.setTooltip(SKIP_UPDATE_KEY + TOOLTIP_SUFFIX, skipUpdate);
        tooltipSetter.setTooltip(SKIP_SPLASH_KEY + TOOLTIP_SUFFIX, skipSplash);
        tooltipSetter.setTooltip(SKIP_INFORMATION_KEY + TOOLTIP_SUFFIX, skipInformation);
        final JCheckBox separateExportSaveDirectory =
                new JCheckBox(i18n.text(SETTINGS_SEPARATE_EXPORT_KEY), value.separateExportSaveDirectory());
        final JCheckBox writeConfigToProjectFile =
                new JCheckBox(i18n.text(SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY), value.writeConfigToProjectFile());
        final JCheckBox useStandaloneFormat =
                new JCheckBox(i18n.text(SETTINGS_USE_STANDALONE_FORMAT_KEY), value.useStandaloneFormat());

        safeMode.addItemListener(ignored -> notifyDirty.run());
        logLevel.addActionListener(ignored -> notifyDirty.run());
        locale.addActionListener(ignored -> notifyDirty.run());
        maxLogStorage.addChangeListener(ignored -> notifyDirty.run());
        skipUpdate.addItemListener(ignored -> notifyDirty.run());
        skipSplash.addItemListener(ignored -> notifyDirty.run());
        skipInformation.addItemListener(ignored -> notifyDirty.run());
        separateExportSaveDirectory.addItemListener(ignored -> notifyDirty.run());
        useTextIcon.addItemListener(ignored -> notifyDirty.run());
        writeConfigToProjectFile.addItemListener(ignored -> notifyDirty.run());
        useStandaloneFormat.addItemListener(ignored -> notifyDirty.run());

        final JLabel logLevelLabel = new JLabel(i18n.text(SETTINGS_LOG_LEVEL_KEY));
        final JLabel maxLogStorageLabel = new JLabel(i18n.text(SETTINGS_MAX_LOG_STORAGE_KEY));
        final JLabel localeLabel =
                new JLabel(i18n.text(SETTINGS_LOCALE_KEY) + " (" + i18n.text(SETTINGS_LOCALE_RESTART_KEY) + ")");
        tooltipSetter.setTooltip(SETTINGS_LOG_LEVEL_KEY + TOOLTIP_SUFFIX, logLevelLabel, logLevel);
        tooltipSetter.setTooltip(SETTINGS_MAX_LOG_STORAGE_KEY + TOOLTIP_SUFFIX, maxLogStorageLabel, maxLogStorage);
        tooltipSetter.setTooltip(SETTINGS_LOCALE_KEY + TOOLTIP_SUFFIX, localeLabel, locale);
        tooltipSetter.setTooltip(SETTINGS_SAFE_MODE_KEY + TOOLTIP_SUFFIX, safeMode);
        tooltipSetter.setTooltip(SETTINGS_USE_TEXT_ICON_KEY + TOOLTIP_SUFFIX, useTextIcon);
        tooltipSetter.setTooltip(SETTINGS_SEPARATE_EXPORT_KEY + TOOLTIP_SUFFIX, separateExportSaveDirectory);
        tooltipSetter.setTooltip(SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY + TOOLTIP_SUFFIX, writeConfigToProjectFile);
        tooltipSetter.setTooltip(SETTINGS_USE_STANDALONE_FORMAT_KEY + TOOLTIP_SUFFIX, useStandaloneFormat);

        final List<SettingsResetControls.ResetHandle> runtimeResets = new ArrayList<>();
        final List<SettingsSearchBar.PendingSearchEntry> runtimeSearch = new ArrayList<>();
        final JPanel runtime = formPanelFactory.get();
        SettingsResetControls.addBuiltinComboRow(
                i18n,
                rowAdder,
                runtime,
                ROW_LOG_LEVEL,
                SETTINGS_LOG_LEVEL_KEY,
                logLevelLabel,
                logLevel,
                DEFAULT_LOG_LEVEL,
                List.of(LOG_LEVEL_OPTIONS),
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        SettingsResetControls.addBuiltinSpinnerRow(
                i18n,
                rowAdder,
                runtime,
                ROW_MAX_LOG_STORAGE,
                SETTINGS_MAX_LOG_STORAGE_KEY,
                maxLogStorageLabel,
                maxLogStorage,
                RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        final List<String> localeOptionLabels =
                RuntimeSettings.LOCALE_OPTIONS.stream().map(localeDisplayLabel).toList();
        SettingsResetControls.addBuiltinComboRow(
                i18n,
                rowAdder,
                runtime,
                ROW_LOCALE,
                SETTINGS_LOCALE_KEY,
                localeLabel,
                locale,
                RuntimeSettings.DEFAULT_LOCALE,
                localeOptionLabels,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                runtime,
                ROW_SAFE_MODE,
                SETTINGS_SAFE_MODE_KEY,
                safeMode,
                DEFAULT_SAFE_MODE,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                runtime,
                ROW_USE_TEXT_ICON,
                SETTINGS_USE_TEXT_ICON_KEY,
                useTextIcon,
                DEFAULT_USE_TEXT_ICON,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                runtime,
                ROW_SEPARATE_EXPORT_DIR,
                SETTINGS_SEPARATE_EXPORT_KEY,
                separateExportSaveDirectory,
                DEFAULT_SEPARATE_EXPORT_SAVE_DIRECTORY,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                runtime,
                ROW_WRITE_CONFIG_TO_PROJECT_FILE,
                SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY,
                writeConfigToProjectFile,
                RuntimeSettings.DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE,
                notifyDirty,
                runtimeResets,
                runtimeSearch);
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                runtime,
                ROW_USE_STANDALONE_FORMAT,
                SETTINGS_USE_STANDALONE_FORMAT_KEY,
                useStandaloneFormat,
                RuntimeSettings.DEFAULT_USE_STANDALONE_FORMAT,
                notifyDirty,
                runtimeResets,
                runtimeSearch);

        final List<SettingsResetControls.ResetHandle> startupResets = new ArrayList<>();
        final List<SettingsSearchBar.PendingSearchEntry> startupSearch = new ArrayList<>();
        final JPanel startup = formPanelFactory.get();
        int startupRow = STARTUP_CHANNEL_ROW + 1;
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                startup,
                startupRow++,
                SKIP_UPDATE_KEY,
                skipUpdate,
                DEFAULT_SKIP_STARTUP_UPDATE_CHECK,
                notifyDirty,
                startupResets,
                startupSearch);
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                startup,
                startupRow++,
                SKIP_SPLASH_KEY,
                skipSplash,
                DEFAULT_SKIP_STARTUP_SPLASH,
                notifyDirty,
                startupResets,
                startupSearch);
        SettingsResetControls.addBuiltinCheckBoxRow(
                i18n,
                rowAdder,
                startup,
                startupRow,
                SKIP_INFORMATION_KEY,
                skipInformation,
                DEFAULT_SKIP_STARTUP_INFORMATION,
                notifyDirty,
                startupResets,
                startupSearch);

        final Supplier<RuntimeSettings> currentRuntime = () -> new RuntimeSettings(
                safeMode.isSelected(),
                (String) logLevel.getSelectedItem(),
                ((Number) maxLogStorage.getValue()).intValue(),
                skipUpdate.isSelected(),
                skipSplash.isSelected(),
                skipInformation.isSelected(),
                separateExportSaveDirectory.isSelected(),
                (String) locale.getSelectedItem(),
                useTextIcon.isSelected(),
                writeConfigToProjectFile.isSelected(),
                useStandaloneFormat.isSelected());

        return new BuiltinForms(
                runtime, runtimeResets, runtimeSearch, startup, startupResets, startupSearch, currentRuntime);
    }

    /**
     * Builds the built-in Maintenance settings panel with action buttons and search entries.
     *
     * @param i18n localization bundle
     * @param tooltipSetter applies localized tooltips to buttons
     * @param newUserGuideKey localization key for the New User Guide button
     * @param openHomeKey localization key for the Open Home Directory button
     * @param exportProfileKey localization key for the Export Profile button
     * @param importProfileKey localization key for the Import Profile button
     * @param transferBusy whether a profile transfer is currently in progress
     * @param onCleanEmptyDocks callback for Clean Empty Docks
     * @param onOpenGuide callback for New User Guide
     * @param onOpenHome callback for Open Home Directory
     * @param onExportProfile callback for Export Profile
     * @param onImportProfile callback for Import Profile
     * @return assembled Maintenance panel and button references
     */
    public static MaintenancePanel buildMaintenancePanel(
            final PluginLocalization i18n,
            final TooltipSetter tooltipSetter,
            final String newUserGuideKey,
            final String openHomeKey,
            final String exportProfileKey,
            final String importProfileKey,
            final boolean transferBusy,
            final Runnable onCleanEmptyDocks,
            final Runnable onOpenGuide,
            final Runnable onOpenHome,
            final Runnable onExportProfile,
            final Runnable onImportProfile) {
        final List<SettingsSearchBar.PendingSearchEntry> search = new ArrayList<>();
        final JPanel maintenance =
                new JPanel(new FlowLayout(FlowLayout.LEFT, MAINTENANCE_FLOW_GAP, MAINTENANCE_FLOW_GAP));
        final JButton clean = new JButton(i18n.text(SETTINGS_CLEAN_EMPTY_DOCKS_KEY));
        tooltipSetter.setTooltip(SETTINGS_CLEAN_EMPTY_DOCKS_KEY + TOOLTIP_SUFFIX, clean);
        clean.addActionListener(ignored -> onCleanEmptyDocks.run());
        maintenance.add(clean);
        search.add(SettingsSearchBar.forButton(SETTINGS_CLEAN_EMPTY_DOCKS_KEY, clean));

        final JButton guide = new JButton(i18n.text(newUserGuideKey));
        tooltipSetter.setTooltip(newUserGuideKey + TOOLTIP_SUFFIX, guide);
        guide.addActionListener(ignored -> onOpenGuide.run());
        maintenance.add(guide);
        search.add(SettingsSearchBar.forButton(newUserGuideKey, guide));

        final JButton openHome = new JButton(i18n.text(openHomeKey));
        tooltipSetter.setTooltip(openHomeKey + TOOLTIP_SUFFIX, openHome);
        openHome.addActionListener(ignored -> onOpenHome.run());
        maintenance.add(openHome);
        search.add(SettingsSearchBar.forButton(openHomeKey, openHome));

        final JButton exportProfile = new JButton(i18n.text(exportProfileKey));
        exportProfile.setEnabled(!transferBusy);
        tooltipSetter.setTooltip(exportProfileKey + TOOLTIP_SUFFIX, exportProfile);
        exportProfile.addActionListener(ignored -> onExportProfile.run());
        maintenance.add(exportProfile);
        search.add(SettingsSearchBar.forButton(exportProfileKey, exportProfile));

        final JButton importProfile = new JButton(i18n.text(importProfileKey));
        importProfile.setEnabled(!transferBusy);
        tooltipSetter.setTooltip(importProfileKey + TOOLTIP_SUFFIX, importProfile);
        importProfile.addActionListener(ignored -> onImportProfile.run());
        maintenance.add(importProfile);
        search.add(SettingsSearchBar.forButton(importProfileKey, importProfile));

        return new MaintenancePanel(maintenance, search, exportProfile, importProfile);
    }
}
