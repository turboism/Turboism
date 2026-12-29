package dev.turboism.shell;

import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsSnapshot;
import dev.turboism.ui.panel.CollapsibleSection;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.SpinnerNumberModel;

/** Owns the framework settings dialog and keybindings window. */
final class SettingsWindows {

    static final String NEW_USER_GUIDE_LABEL_KEY = "settings.new-user-guide";

    private static final int SETTINGS_DIALOG_WIDTH = 780;
    private static final int SETTINGS_DIALOG_HEIGHT = 560;
    private static final int LOG_STORAGE_STEP_MIB = 10;
    private static final int MAINTENANCE_FLOW_GAP = 12;
    private static final int RUNTIME_TAB_INDEX = 100;
    private static final int PERFORMANCE_TAB_INDEX = 200;
    private static final int STARTUP_TAB_INDEX = 300;
    private static final int MAINTENANCE_TAB_INDEX = 400;
    private static final int STARTUP_CHANNEL_ROW = 0;
    private static final int ROW_LOG_LEVEL = 0;
    private static final int ROW_MAX_LOG_STORAGE = 1;
    private static final int ROW_LOCALE = 2;
    private static final int ROW_SAFE_MODE = 3;
    private static final int ROW_USE_TEXT_ICON = 4;
    private static final int ROW_SEPARATE_EXPORT_DIR = 5;
    private static final int ROW_WRITE_CONFIG_TO_PROJECT_FILE = 6;
    private static final int ROW_USE_STANDALONE_FORMAT = 7;

    private static final String RUNTIME_TAB_ID = "runtime";
    private static final String PERFORMANCE_TAB_ID = "performance";
    private static final String STARTUP_TAB_ID = "startup";
    private static final String MAINTENANCE_TAB_ID = "maintenance";
    private static final String PERFORMANCE_SECTION_PREFIX = "performance.section.";
    private static final String LEGACY_SECTION_NOTE_ID =
            PERFORMANCE_SECTION_PREFIX + OptimizationCatalog.SECTION_LEGACY;
    private static final String TOOLTIP_SUFFIX = ".tooltip";
    private static final String SKIP_UPDATE_KEY = "settings.skip-update";
    private static final String SKIP_SPLASH_KEY = "settings.skip-splash";
    private static final String SKIP_INFORMATION_KEY = "settings.skip-information";
    private static final String WINDOW_SETTINGS_TITLE_KEY = "window.settings.title";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String SETTINGS_SAVED_KEY = "settings.saved";
    private static final String SETTINGS_SAVED_IMMEDIATE_KEY = "settings.saved.immediate";
    private static final String SETTINGS_SAVE_FAILED_KEY = "settings.save-failed";
    private static final String SETTINGS_VALIDATION_FAILED_KEY = "plugin-settings.validation-failed";
    private static final String SETTINGS_SAFE_MODE_KEY = "settings.safe-mode";
    private static final String SETTINGS_LOG_LEVEL_KEY = "settings.log-level";
    private static final String SETTINGS_MAX_LOG_STORAGE_KEY = "settings.max-log-storage-mib";
    private static final String SETTINGS_LOCALE_KEY = "settings.locale";
    private static final String SETTINGS_LOCALE_AUTO_KEY = "settings.locale.auto";
    private static final String SETTINGS_LOCALE_RESTART_KEY = "settings.locale.restart-required";
    private static final String SETTINGS_SEPARATE_EXPORT_KEY = "settings.separate-export-save-directory";
    private static final String SETTINGS_USE_TEXT_ICON_KEY = "settings.use-text-icon";
    private static final String SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY = "settings.write-config-to-project-file";
    private static final String SETTINGS_USE_STANDALONE_FORMAT_KEY = "settings.use-standalone-format";
    private static final String SETTINGS_TAB_RUNTIME_KEY = "settings.tab.runtime";
    private static final String SETTINGS_TAB_PERFORMANCE_KEY = "settings.tab.performance";
    private static final String SETTINGS_TAB_STARTUP_KEY = "settings.tab.startup";
    private static final String SETTINGS_TAB_MAINTENANCE_KEY = "settings.tab.maintenance";
    private static final String SETTINGS_CLEAN_EMPTY_DOCKS_KEY = "settings.clean-empty-docks";
    static final String OPEN_HOME_LABEL_KEY = "settings.open-home";
    static final String EXPORT_PROFILE_LABEL_KEY = ProfileTransferController.EXPORT_PROFILE_LABEL_KEY;
    static final String IMPORT_PROFILE_LABEL_KEY = ProfileTransferController.IMPORT_PROFILE_LABEL_KEY;
    private static final String PROFILE_TRANSFER_THREAD_NAME = "turboism-profile-transfer";
    private static final String SETTINGS_OPEN_HOME_FAILED_KEY = "settings.open-home-failed";
    private static final String[] LOG_LEVEL_OPTIONS = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"};

    private static volatile MessageDisplayer testMessageDisplayer;

    /** Outcome of committing the settings dialog. */
    enum SaveOutcome {
        REJECTED,
        UNCHANGED,
        SAVED_IMMEDIATE,
        SAVED_RESTART_REQUIRED
    }

    @FunctionalInterface
    interface MessageDisplayer {
        void show(JDialog owner, String title, String message);
    }

    /** Registers a test displayer to intercept settings save confirmation and error modals. */
    static void setTestMessageDisplayer(final MessageDisplayer displayer) {
        testMessageDisplayer = Objects.requireNonNull(displayer, "displayer");
    }

    /** Clears the test displayer for settings save modals. */
    static void clearTestMessageDisplayer() {
        testMessageDisplayer = null;
    }

    private final ShellWindowHost windowHost;
    private final PluginLocalization i18n;
    private final RuntimeSettingsService settings;
    private final SettingsContributionSource settingsContributions;
    private final CorePluginManagement plugins;
    private final Runnable openGuide;
    private final Optional<java.nio.file.Path> homeDirectory;
    private final Consumer<Boolean> onProfileImported;
    private final ShellWindowHost.DialogSlot settingsSlot;
    private final KeybindingsWindow keybindingsWindow;
    private final SettingsControlRenderer controlRenderer;
    private final ExecutorService profileTransferExecutor =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(PROFILE_TRANSFER_THREAD_NAME));
    private final ProfileTransferController profileTransfer;
    private JButton exportProfileButton;
    private JButton importProfileButton;

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide) {
        this(
                windowHost,
                i18n,
                settings,
                settingsContributions,
                plugins,
                keybindings,
                openGuide,
                Optional.empty(),
                () -> ShellWindowHost.openHttpLink(PluginManagementWindows.PLUGIN_MARKET_PAGE));
    }

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide,
            final Optional<java.nio.file.Path> homeDirectory) {
        this(
                windowHost,
                i18n,
                settings,
                settingsContributions,
                plugins,
                keybindings,
                openGuide,
                homeDirectory,
                () -> ShellWindowHost.openHttpLink(PluginManagementWindows.PLUGIN_MARKET_PAGE));
    }

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide,
            final Optional<java.nio.file.Path> homeDirectory,
            final Runnable openPluginMarket) {
        this(
                windowHost,
                i18n,
                settings,
                settingsContributions,
                plugins,
                keybindings,
                openGuide,
                homeDirectory,
                openPluginMarket,
                ignored -> {});
    }

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide,
            final Optional<java.nio.file.Path> homeDirectory,
            final Runnable openPluginMarket,
            final Consumer<Boolean> onProfileImported) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.settingsContributions = Objects.requireNonNull(settingsContributions, "settingsContributions");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.openGuide = Objects.requireNonNull(openGuide, "openGuide");
        this.homeDirectory = Objects.requireNonNull(homeDirectory, "homeDirectory");
        this.onProfileImported = Objects.requireNonNull(onProfileImported, "onProfileImported");
        this.settingsSlot = windowHost.dialogSlot();
        this.keybindingsWindow = new KeybindingsWindow(
                i18n, Objects.requireNonNull(keybindings, "keybindings"), profileTransferExecutor);
        windowHost.onCloseEdt(keybindingsWindow::close);
        this.controlRenderer = new SettingsControlRenderer(
                windowHost, i18n, this::liveSettingsDialog, this::reloadSettingsDialogIfOwner);
        windowHost.onCloseSync(profileTransferExecutor::shutdownNow);
        this.profileTransfer = new ProfileTransferController(
                i18n,
                plugins,
                keybindings,
                homeDirectory,
                Objects.requireNonNull(openPluginMarket, "openPluginMarket"),
                this::onProfileImportApplied,
                profileTransferExecutor,
                windowHost::isClosed,
                this::setProfileTransferBusy);
    }

    /** Opens the interactive profile import flow parented to {@code owner}. */
    void importProfileInteractive(final java.awt.Window owner) {
        profileTransfer.importProfileInteractive(owner);
    }

    /** Package-private test seam exposing the profile transfer controller. */
    ProfileTransferController profileTransferController() {
        return profileTransfer;
    }

    /** Exposes the control renderer so plugin settings pages reuse identical control semantics. */
    PluginSettingsWindow.ControlRenderer controlRenderer() {
        return controlRenderer;
    }

    /** Opens or focuses the framework settings dialog on the EDT without discarding unsaved edits. */
    void showSettings() {
        CoreDialogs.onEdt(() -> {
            if (windowHost.isClosed()) {
                return;
            }
            final JDialog current = settingsSlot.current();
            if (current != null && current.isVisible()) {
                CoreDialogs.show(current);
                return;
            }
            settingsSlot.replaceNow(createSettingsDialog());
        });
    }

    /** Package-private test seam exposing the currently managed framework settings dialog. */
    JDialog currentSettingsDialog() {
        return settingsSlot.current();
    }

    /** Opens or focuses the keybindings window. */
    void showKeybindings() {
        keybindingsWindow.show();
    }

    /** Opens or focuses the keybindings window targeting {@code rowId} or {@code fallbackQuery}. */
    void showKeybindings(final String rowId, final String fallbackQuery) {
        keybindingsWindow.show(rowId, fallbackQuery);
    }

    JDialog createSettingsDialog() {
        final JDialog dialog =
                CoreDialogs.create(text(WINDOW_SETTINGS_TITLE_KEY), SETTINGS_DIALOG_WIDTH, SETTINGS_DIALOG_HEIGHT);
        dialog.setLayout(new BorderLayout());

        final Runnable[] refreshDirty = {() -> {}};
        final RenderedSettings rendered = createSettingsContent(dialog, () -> refreshDirty[0].run());
        final JTabbedPane tabs = rendered.tabs();

        final ActionFeedback feedback = new ActionFeedback(i18n);
        feedback.showIdle("");
        final BooleanSupplier applySave = () -> {
            final boolean saved = commitSettings(dialog, rendered, feedback, false);
            refreshDirty[0].run();
            return saved;
        };
        final BooleanSupplier okSave = () -> {
            final boolean saved = commitSettings(dialog, rendered, feedback, true);
            refreshDirty[0].run();
            return saved;
        };
        final Runnable dismiss = () -> {
            settingsSlot.clearIfCurrent(dialog);
            dialog.setVisible(false);
            dialog.dispose();
        };
        final Runnable guardedClose = SettingsCloseGuard.install(dialog, i18n, rendered.isDirty(), okSave, dismiss);
        final SettingsFooterPanel footer =
                new SettingsFooterPanel(dialog, i18n, feedback, applySave, okSave, dismiss, guardedClose);
        refreshDirty[0] = () -> footer.setDirty(rendered.isDirty().getAsBoolean());
        refreshDirty[0].run();
        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);
        return dialog;
    }

    private boolean commitSettings(
            final JDialog dialog,
            final RenderedSettings rendered,
            final ActionFeedback feedback,
            final boolean closing) {
        try {
            final SaveOutcome outcome = rendered.saveOutcome().get();
            if (outcome == SaveOutcome.REJECTED) {
                feedback.showError(text(SETTINGS_VALIDATION_FAILED_KEY), null);
                return false;
            }
            if (outcome == SaveOutcome.SAVED_IMMEDIATE) {
                feedback.showSuccess(text(SETTINGS_SAVED_IMMEDIATE_KEY));
            } else if (outcome == SaveOutcome.SAVED_RESTART_REQUIRED) {
                feedback.showSuccess(text(SETTINGS_SAVED_KEY));
                if (closing) {
                    showMessage(dialog, text(COMMON_TURBOISM_KEY), text(SETTINGS_SAVED_KEY));
                }
            } else if (!closing) {
                feedback.showIdle("");
            }
            return true;
        } catch (RuntimeException failure) {
            final String message =
                    failure.getMessage() != null && !failure.getMessage().isBlank()
                            ? failure.getMessage()
                            : text(SETTINGS_SAVE_FAILED_KEY);
            feedback.showError(message, null);
            showError(dialog, text(COMMON_TURBOISM_KEY), message);
            return false;
        }
    }

    RenderedSettings createSettingsContent(final JDialog owner) {
        return createSettingsContent(owner, null);
    }

    RenderedSettings createSettingsContent(final JDialog owner, final Runnable onDirtyStateChanged) {
        final Runnable notifyDirty = onDirtyStateChanged != null ? onDirtyStateChanged : () -> {};
        final RuntimeSettings value = settings.read();
        final JCheckBox safeMode = new JCheckBox(text(SETTINGS_SAFE_MODE_KEY), value.safeMode());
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
                final String label = item instanceof String code ? localeDisplayLabel(i18n, code) : "";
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
        final JCheckBox skipUpdate = new JCheckBox(text(SKIP_UPDATE_KEY), value.skipStartupUpdateCheck());
        final JCheckBox skipSplash = new JCheckBox(text(SKIP_SPLASH_KEY), value.skipStartupSplash());
        final JCheckBox skipInformation = new JCheckBox(text(SKIP_INFORMATION_KEY), value.skipStartupInformation());
        controlRenderer.setControlTooltip(SKIP_UPDATE_KEY + TOOLTIP_SUFFIX, skipUpdate);
        controlRenderer.setControlTooltip(SKIP_SPLASH_KEY + TOOLTIP_SUFFIX, skipSplash);
        controlRenderer.setControlTooltip(SKIP_INFORMATION_KEY + TOOLTIP_SUFFIX, skipInformation);
        final JCheckBox separateExportSaveDirectory =
                new JCheckBox(text(SETTINGS_SEPARATE_EXPORT_KEY), value.separateExportSaveDirectory());
        final JCheckBox useTextIcon = createUseTextIconCheckBox(value);
        final JCheckBox writeConfigToProjectFile =
                new JCheckBox(text(SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY), value.writeConfigToProjectFile());
        final JCheckBox useStandaloneFormat =
                new JCheckBox(text(SETTINGS_USE_STANDALONE_FORMAT_KEY), value.useStandaloneFormat());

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

        final JLabel logLevelLabel = new JLabel(text(SETTINGS_LOG_LEVEL_KEY));
        final JLabel maxLogStorageLabel = new JLabel(text(SETTINGS_MAX_LOG_STORAGE_KEY));
        final JLabel localeLabel =
                new JLabel(text(SETTINGS_LOCALE_KEY) + " (" + text(SETTINGS_LOCALE_RESTART_KEY) + ")");
        controlRenderer.setControlTooltip(SETTINGS_LOG_LEVEL_KEY + TOOLTIP_SUFFIX, logLevelLabel, logLevel);
        controlRenderer.setControlTooltip(
                SETTINGS_MAX_LOG_STORAGE_KEY + TOOLTIP_SUFFIX, maxLogStorageLabel, maxLogStorage);
        controlRenderer.setControlTooltip(SETTINGS_LOCALE_KEY + TOOLTIP_SUFFIX, localeLabel, locale);
        controlRenderer.setControlTooltip(SETTINGS_SAFE_MODE_KEY + TOOLTIP_SUFFIX, safeMode);
        controlRenderer.setControlTooltip(SETTINGS_USE_TEXT_ICON_KEY + TOOLTIP_SUFFIX, useTextIcon);
        controlRenderer.setControlTooltip(SETTINGS_SEPARATE_EXPORT_KEY + TOOLTIP_SUFFIX, separateExportSaveDirectory);
        controlRenderer.setControlTooltip(
                SETTINGS_WRITE_CONFIG_TO_PROJECT_FILE_KEY + TOOLTIP_SUFFIX, writeConfigToProjectFile);
        controlRenderer.setControlTooltip(SETTINGS_USE_STANDALONE_FORMAT_KEY + TOOLTIP_SUFFIX, useStandaloneFormat);

        final Map<String, BuiltinTab> builtins = new LinkedHashMap<>();
        final JPanel runtime = ShellWindowHost.createFormPanel();
        ShellWindowHost.addFormRow(runtime, ROW_LOG_LEVEL, logLevelLabel, logLevel);
        ShellWindowHost.addFormRow(runtime, ROW_MAX_LOG_STORAGE, maxLogStorageLabel, maxLogStorage);
        ShellWindowHost.addFormRow(runtime, ROW_LOCALE, localeLabel, locale);
        ShellWindowHost.addFormRow(runtime, ROW_SAFE_MODE, safeMode, new JLabel());
        ShellWindowHost.addFormRow(runtime, ROW_USE_TEXT_ICON, useTextIcon, new JLabel());
        ShellWindowHost.addFormRow(runtime, ROW_SEPARATE_EXPORT_DIR, separateExportSaveDirectory, new JLabel());
        ShellWindowHost.addFormRow(runtime, ROW_WRITE_CONFIG_TO_PROJECT_FILE, writeConfigToProjectFile, new JLabel());
        ShellWindowHost.addFormRow(runtime, ROW_USE_STANDALONE_FORMAT, useStandaloneFormat, new JLabel());
        builtins.put(RUNTIME_TAB_ID, new BuiltinTab(text(SETTINGS_TAB_RUNTIME_KEY), RUNTIME_TAB_INDEX, runtime));

        builtins.put(
                PERFORMANCE_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_PERFORMANCE_KEY), PERFORMANCE_TAB_INDEX, ShellWindowHost.createFormPanel()));

        final JPanel startup = ShellWindowHost.createFormPanel();
        int startupRow = STARTUP_CHANNEL_ROW + 1;
        ShellWindowHost.addFormRow(startup, startupRow++, skipUpdate, new JLabel());
        ShellWindowHost.addFormRow(startup, startupRow++, skipSplash, new JLabel());
        ShellWindowHost.addFormRow(startup, startupRow, skipInformation, new JLabel());
        builtins.put(STARTUP_TAB_ID, new BuiltinTab(text(SETTINGS_TAB_STARTUP_KEY), STARTUP_TAB_INDEX, startup));

        final JPanel maintenance =
                new JPanel(new FlowLayout(FlowLayout.LEFT, MAINTENANCE_FLOW_GAP, MAINTENANCE_FLOW_GAP));
        final JButton clean = new JButton(text(SETTINGS_CLEAN_EMPTY_DOCKS_KEY));
        controlRenderer.setControlTooltip(SETTINGS_CLEAN_EMPTY_DOCKS_KEY + TOOLTIP_SUFFIX, clean);
        clean.addActionListener(ignored -> CoreDialogs.message(
                owner, text(COMMON_TURBOISM_KEY), settings.cleanEmptyDocks().message()));
        maintenance.add(clean);
        final JButton guide = new JButton(text(NEW_USER_GUIDE_LABEL_KEY));
        controlRenderer.setControlTooltip(NEW_USER_GUIDE_LABEL_KEY + TOOLTIP_SUFFIX, guide);
        guide.addActionListener(ignored -> openGuide.run());
        maintenance.add(guide);
        final JButton openHome = new JButton(text(OPEN_HOME_LABEL_KEY));
        controlRenderer.setControlTooltip(OPEN_HOME_LABEL_KEY + TOOLTIP_SUFFIX, openHome);
        openHome.addActionListener(ignored -> CoreDialogs.openDirectory(
                owner, text(COMMON_TURBOISM_KEY), homeDirectory.orElse(null), text(SETTINGS_OPEN_HOME_FAILED_KEY)));
        maintenance.add(openHome);
        final boolean transferBusy = profileTransfer.isTransferInProgress();
        final JButton exportProfile = new JButton(text(EXPORT_PROFILE_LABEL_KEY));
        exportProfile.setEnabled(!transferBusy);
        controlRenderer.setControlTooltip(EXPORT_PROFILE_LABEL_KEY + TOOLTIP_SUFFIX, exportProfile);
        exportProfile.addActionListener(ignored -> profileTransfer.exportProfileInteractive(owner));
        maintenance.add(exportProfile);
        final JButton importProfile = new JButton(text(IMPORT_PROFILE_LABEL_KEY));
        importProfile.setEnabled(!transferBusy);
        controlRenderer.setControlTooltip(IMPORT_PROFILE_LABEL_KEY + TOOLTIP_SUFFIX, importProfile);
        importProfile.addActionListener(ignored -> profileTransfer.importProfileInteractive(owner));
        maintenance.add(importProfile);
        this.exportProfileButton = exportProfile;
        this.importProfileButton = importProfile;
        builtins.put(
                MAINTENANCE_TAB_ID,
                new BuiltinTab(text(SETTINGS_TAB_MAINTENANCE_KEY), MAINTENANCE_TAB_INDEX, maintenance));

        final RenderedSettings rendered = renderSettings(owner, builtins, notifyDirty);
        final RuntimeSettings[] lastSaved = {value};
        final Supplier<RuntimeSettings> currentRuntime = () -> settingsFromControls(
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
        final BooleanSupplier isDirty = () ->
                !currentRuntime.get().equals(lastSaved[0]) || rendered.isDirty().getAsBoolean();
        final Supplier<SaveOutcome> saveOutcome = () -> {
            final SaveOutcome contributed = rendered.saveOutcome().get();
            if (contributed == SaveOutcome.REJECTED) {
                return SaveOutcome.REJECTED;
            }
            final RuntimeSettings next = currentRuntime.get();
            final boolean runtimeChanged = !next.equals(lastSaved[0]);
            boolean restartRequired = contributed == SaveOutcome.SAVED_RESTART_REQUIRED;
            if (runtimeChanged) {
                final boolean runtimeRestart = runtimeRequiresRestart(lastSaved[0], next);
                settings.save(next);
                lastSaved[0] = next;
                restartRequired = restartRequired || runtimeRestart;
            }
            if (!runtimeChanged && contributed == SaveOutcome.UNCHANGED) {
                return SaveOutcome.UNCHANGED;
            }
            return restartRequired ? SaveOutcome.SAVED_RESTART_REQUIRED : SaveOutcome.SAVED_IMMEDIATE;
        };
        return new RenderedSettings(
                rendered.tabs(), () -> saveOutcome.get() != SaveOutcome.REJECTED, saveOutcome, isDirty);
    }

    JCheckBox createUseTextIconCheckBox(final RuntimeSettings value) {
        return new JCheckBox(text(SETTINGS_USE_TEXT_ICON_KEY), value.useTextIcon());
    }

    static RuntimeSettings settingsFromControls(
            final boolean safeMode,
            final String logLevel,
            final int maxLogStorageMiB,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation,
            final boolean separateExportSaveDirectory,
            final String locale,
            final boolean useTextIcon) {
        return settingsFromControls(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                locale,
                useTextIcon,
                RuntimeSettings.DEFAULT_WRITE_CONFIG_TO_PROJECT_FILE,
                RuntimeSettings.DEFAULT_USE_STANDALONE_FORMAT);
    }

    static RuntimeSettings settingsFromControls(
            final boolean safeMode,
            final String logLevel,
            final int maxLogStorageMiB,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation,
            final boolean separateExportSaveDirectory,
            final String locale,
            final boolean useTextIcon,
            final boolean writeConfigToProjectFile,
            final boolean useStandaloneFormat) {
        return new RuntimeSettings(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                locale,
                useTextIcon,
                writeConfigToProjectFile,
                useStandaloneFormat);
    }

    /** Returns the localized Automatic label or native language name for a stored locale option. */
    static String localeDisplayLabel(final PluginLocalization i18n, final String localeCode) {
        if (localeCode == null) {
            return "";
        }
        return switch (localeCode) {
            case RuntimeSettings.DEFAULT_LOCALE -> i18n.text(SETTINGS_LOCALE_AUTO_KEY);
            case "en" -> "English";
            case "ja" -> "日本語";
            case "ko" -> "한국어";
            case "zh-Hans" -> "简体中文";
            case "zh-Hant" -> "繁體中文";
            default -> localeCode;
        };
    }

    /** Returns {@code true} when any restart-requiring field differs between {@code previous} and {@code next}. */
    static boolean runtimeRequiresRestart(final RuntimeSettings previous, final RuntimeSettings next) {
        return previous.safeMode() != next.safeMode()
                || !Objects.equals(previous.locale(), next.locale())
                || previous.useTextIcon() != next.useTextIcon()
                || previous.separateExportSaveDirectory() != next.separateExportSaveDirectory()
                || previous.skipStartupUpdateCheck() != next.skipStartupUpdateCheck()
                || previous.skipStartupSplash() != next.skipStartupSplash()
                || previous.skipStartupInformation() != next.skipStartupInformation();
    }

    static void saveAndClose(final BooleanSupplier save, final Runnable close) {
        if (Objects.requireNonNull(save, "save").getAsBoolean()) {
            Objects.requireNonNull(close, "close").run();
        }
    }

    RenderedSettings renderSettings(final JDialog owner, final Map<String, BuiltinTab> builtins) {
        return renderSettings(owner, builtins, null);
    }

    RenderedSettings renderSettings(
            final JDialog owner, final Map<String, BuiltinTab> builtins, final Runnable onDirtyStateChanged) {
        final Runnable notifyDirty = onDirtyStateChanged != null ? onDirtyStateChanged : () -> {};
        final List<RenderedTab> renderedTabs = new ArrayList<>();
        for (Map.Entry<String, BuiltinTab> entry : builtins.entrySet()) {
            renderedTabs.add(new RenderedTab(
                    entry.getKey(),
                    entry.getValue().title(),
                    entry.getValue().index(),
                    entry.getValue().panel()));
        }
        final List<ContributedSaver> saves = new ArrayList<>();
        final List<SettingsSnapshot.Tab> tabsToRender = settingsContributions instanceof SettingsContributionStore store
                ? store.snapshotFramework()
                : settingsContributions.snapshot();
        for (SettingsSnapshot.Tab tab : tabsToRender) {
            final RenderedTab rendered = renderedTabs.stream()
                    .filter(candidate -> candidate.id().equals(tab.id()))
                    .findFirst()
                    .orElseGet(() -> {
                        final RenderedTab created = new RenderedTab(
                                tab.id(),
                                tab.title(),
                                tab.index().orElse(Integer.MAX_VALUE),
                                ShellWindowHost.createFormPanel());
                        renderedTabs.add(created);
                        return created;
                    });
            final PerformanceToggleCoordinator toggleCoordinator = new PerformanceToggleCoordinator(notifyDirty);
            final JPanel outer = rendered.panel();
            JPanel content = outer;
            PendingSection activeSection = null;
            ContributedSaver cubismJvmSave = null;
            final boolean tabRequiresRestart = PERFORMANCE_TAB_ID.equals(tab.id());
            int row = ShellWindowHost.nextFormRow(outer);
            for (SettingsSnapshot.Entry entry : tab.contributions()) {
                final SettingsControl control = entry.contribution().control();
                if (STARTUP_TAB_ID.equals(tab.id())
                        && CoreUpdateSettingsContribution.CHANNEL_CONTRIBUTION_ID.equals(control.id())) {
                    saves.add(new ContributedSaver(
                            tab.id(),
                            controlRenderer.renderControlWithStatus(
                                    owner, outer, STARTUP_CHANNEL_ROW, control, null, null, notifyDirty),
                            false));
                } else if (control instanceof SettingsControl.Note note
                        && note.id().startsWith(PERFORMANCE_SECTION_PREFIX)) {
                    flushSection(outer, activeSection, toggleCoordinator);
                    activeSection = new PendingSection(
                            note.id(), note.label(), ShellWindowHost.createFormPanel(), new ArrayList<>());
                    content = activeSection.content();
                    row = 0;
                } else {
                    final SettingsControlRenderer.ControlSaver save = controlRenderer.renderControlWithStatus(
                            owner,
                            content,
                            row++,
                            control,
                            toggleCoordinator,
                            activeSection != null ? activeSection.toggles() : null,
                            notifyDirty);
                    final ContributedSaver contributed = new ContributedSaver(tab.id(), save, tabRequiresRestart);
                    if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(control.id())) {
                        cubismJvmSave = contributed;
                    } else {
                        saves.add(contributed);
                    }
                }
            }
            // Persist the JVM choice after the custom GraalVM path so validation reads the updated path.
            if (cubismJvmSave != null) {
                saves.add(cubismJvmSave);
            }
            flushSection(outer, activeSection, toggleCoordinator);
            toggleCoordinator.syncGroupStates();
        }
        if (plugins instanceof PluginAutoUpdateControl pluginUpdates && pluginUpdates.autoUpdateAvailable()) {
            final boolean alreadyContributed = settingsContributions.snapshot().stream()
                    .flatMap(tab -> tab.contributions().stream())
                    .anyMatch(entry -> CoreUpdateSettingsContribution.PLUGIN_UPDATES_CONTRIBUTION_ID.equals(
                            entry.contribution().id()));
            if (!alreadyContributed) {
                renderedTabs.stream()
                        .filter(candidate -> STARTUP_TAB_ID.equals(candidate.id()))
                        .findFirst()
                        .ifPresent(startupTab -> {
                            final int row = ShellWindowHost.nextFormRow(startupTab.panel());
                            saves.add(new ContributedSaver(
                                    STARTUP_TAB_ID,
                                    controlRenderer.renderControlWithStatus(
                                            owner,
                                            startupTab.panel(),
                                            row,
                                            CoreUpdateSettingsContribution.createPluginUpdates(i18n, pluginUpdates)
                                                    .control(),
                                            null,
                                            null,
                                            notifyDirty),
                                    false));
                        });
            }
        }
        renderedTabs.sort(Comparator.comparingInt(RenderedTab::index).thenComparing(RenderedTab::id));
        final JTabbedPane tabs = new JTabbedPane();
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        final Map<String, Integer> tabIndices = new LinkedHashMap<>();
        for (RenderedTab tab : renderedTabs) {
            ShellWindowHost.finishForm(tab.panel());
            tab.panel().getAccessibleContext().setAccessibleName(tab.title());
            tabIndices.put(tab.id(), tabs.getTabCount());
            tabs.addTab(tab.title(), new SettingsPageScrollPane(tab.panel()));
        }
        final Supplier<SaveOutcome> saveOutcome = () -> {
            boolean anySaved = false;
            boolean restartRequired = false;
            for (ContributedSaver save : saves) {
                final SettingsControlRenderer.ControlSaveStatus status;
                try {
                    status = save.saver().save();
                } catch (RuntimeException failure) {
                    focusFailingControl(tabs, tabIndices, save);
                    throw failure;
                }
                if (status == SettingsControlRenderer.ControlSaveStatus.REJECTED) {
                    focusFailingControl(tabs, tabIndices, save);
                    return SaveOutcome.REJECTED;
                }
                if (status == SettingsControlRenderer.ControlSaveStatus.SAVED) {
                    anySaved = true;
                    if (save.requiresRestart()) {
                        restartRequired = true;
                    }
                }
            }
            if (!anySaved) {
                return SaveOutcome.UNCHANGED;
            }
            return restartRequired ? SaveOutcome.SAVED_RESTART_REQUIRED : SaveOutcome.SAVED_IMMEDIATE;
        };
        final BooleanSupplier isDirty = () -> {
            for (ContributedSaver save : saves) {
                if (save.saver().isDirty()) {
                    return true;
                }
            }
            return false;
        };
        return new RenderedSettings(tabs, () -> saveOutcome.get() != SaveOutcome.REJECTED, saveOutcome, isDirty);
    }

    private JDialog liveSettingsDialog() {
        final JDialog current = settingsSlot.current();
        return current != null && current.isDisplayable() ? current : null;
    }

    private void reloadSettingsDialogIfOwner(final JDialog owner) {
        if (owner != null && owner.isDisplayable() && settingsSlot.current() == owner) {
            settingsSlot.replaceNow(createSettingsDialog());
        }
    }

    private void onProfileImportApplied(final java.awt.Window owner, final boolean restartRequired) {
        reloadSettingsDialogAfterImport(owner);
        onProfileImported.accept(restartRequired);
    }

    private void reloadSettingsDialogAfterImport(final java.awt.Window owner) {
        final JDialog current = settingsSlot.current();
        if (current != null && current.isDisplayable() && (owner == null || current == owner || current.isShowing())) {
            settingsSlot.replaceNow(createSettingsDialog());
        }
    }

    private void setProfileTransferBusy(final boolean busy) {
        final boolean enabled = !busy;
        if (exportProfileButton != null) {
            exportProfileButton.setEnabled(enabled);
        }
        if (importProfileButton != null) {
            importProfileButton.setEnabled(enabled);
        }
    }

    private void flushSection(
            final JPanel outer, final PendingSection pending, final PerformanceToggleCoordinator toggleCoordinator) {
        if (pending == null) {
            return;
        }
        final String groupToggleTooltip =
                controlRenderer.formatTooltipForKey(OptimizationSettingsContribution.GROUP_TOGGLE_TOOLTIP_KEY);
        final JCheckBox groupCheckBox = toggleCoordinator.createGroupCheckBox(
                pending.noteId(), pending.title(), groupToggleTooltip, pending.toggles());
        final boolean expandedByDefault = !LEGACY_SECTION_NOTE_ID.equals(pending.noteId());
        final JPanel section = CollapsibleSection.create(
                pending.title(), pending.content(), expandedByDefault, i18n.locale(), groupCheckBox);
        controlRenderer.applyControlTooltip(pending.noteId(), section);
        ShellWindowHost.addFormSection(outer, ShellWindowHost.nextFormRow(outer), section);
    }

    private static void focusFailingControl(
            final JTabbedPane tabs, final Map<String, Integer> tabIndices, final ContributedSaver save) {
        final Integer tabIndex = tabIndices.get(save.tabId());
        if (tabIndex != null && tabIndex >= 0 && tabIndex < tabs.getTabCount()) {
            tabs.setSelectedIndex(tabIndex);
        }
        SettingsControlRenderer.focusControl(save.saver().focusTarget());
    }

    private void showMessage(final JDialog owner, final String title, final String message) {
        final MessageDisplayer displayer = testMessageDisplayer;
        if (displayer != null) {
            displayer.show(owner, title, message);
            return;
        }
        CoreDialogs.message(owner, title, message);
    }

    private void showError(final JDialog owner, final String title, final String message) {
        final MessageDisplayer displayer = testMessageDisplayer;
        if (displayer != null) {
            displayer.show(owner, title, message);
            return;
        }
        CoreDialogs.error(owner, title, message);
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    record BuiltinTab(String title, int index, JPanel panel) {}

    private record RenderedTab(String id, String title, int index, JPanel panel) {}

    private record ContributedSaver(
            String tabId, SettingsControlRenderer.ControlSaver saver, boolean requiresRestart) {}

    record RenderedSettings(
            JTabbedPane tabs, BooleanSupplier save, Supplier<SaveOutcome> saveOutcome, BooleanSupplier isDirty) {
        RenderedSettings(final JTabbedPane tabs, final BooleanSupplier save, final Supplier<SaveOutcome> saveOutcome) {
            this(tabs, save, saveOutcome, () -> false);
        }
    }

    private record PendingSection(
            String noteId, String title, JPanel content, List<PerformanceToggleCoordinator.ToggleEntry> toggles) {}
}
