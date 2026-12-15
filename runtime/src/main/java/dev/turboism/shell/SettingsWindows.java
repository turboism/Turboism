package dev.turboism.shell;

import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.graal.ScriptEngineInstaller;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsSnapshot;
import dev.turboism.ui.panel.CollapsibleSection;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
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
    private static final int INSTALL_SUCCEEDED = 0;
    private static final int ROW_LOG_LEVEL = 0;
    private static final int ROW_MAX_LOG_STORAGE = 1;
    private static final int ROW_LOCALE = 2;
    private static final int ROW_SAFE_MODE = 3;
    private static final int ROW_USE_TEXT_ICON = 4;
    private static final int ROW_SEPARATE_EXPORT_DIR = 5;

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
    private static final String SCRIPT_ENGINE_LABEL = "settings.script-engine.label";
    private static final String SCRIPT_ENGINE_DOWNLOAD = "settings.script-engine.download";
    private static final String SCRIPT_ENGINE_DOWNLOADING = "settings.script-engine.downloading";
    private static final String SCRIPT_ENGINE_INSTALLED = "settings.script-engine.installed";
    private static final String SCRIPT_ENGINE_FAILED = "settings.script-engine.failed";
    private static final String WINDOW_SETTINGS_TITLE_KEY = "window.settings.title";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String COMMON_OK_KEY = "common.ok";
    private static final String COMMON_CANCEL_KEY = "common.cancel";
    private static final String SETTINGS_SAVED_KEY = "settings.saved";
    private static final String SETTINGS_SAVE_FALLBACK_MESSAGE = "Settings could not be saved.";
    private static final String SETTINGS_SAFE_MODE_KEY = "settings.safe-mode";
    private static final String SETTINGS_LOG_LEVEL_KEY = "settings.log-level";
    private static final String SETTINGS_MAX_LOG_STORAGE_KEY = "settings.max-log-storage-mib";
    private static final String SETTINGS_LOCALE_KEY = "settings.locale";
    private static final String SETTINGS_LOCALE_RESTART_KEY = "settings.locale.restart-required";
    private static final String SETTINGS_SEPARATE_EXPORT_KEY = "settings.separate-export-save-directory";
    private static final String SETTINGS_USE_TEXT_ICON_KEY = "settings.use-text-icon";
    private static final String SETTINGS_TAB_RUNTIME_KEY = "settings.tab.runtime";
    private static final String SETTINGS_TAB_PERFORMANCE_KEY = "settings.tab.performance";
    private static final String SETTINGS_TAB_STARTUP_KEY = "settings.tab.startup";
    private static final String SETTINGS_TAB_MAINTENANCE_KEY = "settings.tab.maintenance";
    private static final String SETTINGS_CLEAN_EMPTY_DOCKS_KEY = "settings.clean-empty-docks";
    static final String OPEN_HOME_LABEL_KEY = "settings.open-home";
    private static final String SETTINGS_OPEN_HOME_FAILED_KEY = "settings.open-home-failed";
    private static final String[] LOG_LEVEL_OPTIONS = {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"};

    private final Optional<ScriptEngineInstaller> scriptEngineInstaller = ScriptEngineInstaller.discover();
    private final ShellWindowHost windowHost;
    private final PluginLocalization i18n;
    private final RuntimeSettingsService settings;
    private final SettingsContributionSource settingsContributions;
    private final CorePluginManagement plugins;
    private final Runnable openGuide;
    private final Optional<java.nio.file.Path> homeDirectory;
    private final ShellWindowHost.DialogSlot settingsSlot;
    private final KeybindingsWindow keybindingsWindow;
    private final SettingsControlRenderer controlRenderer;

    SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide) {
        this(windowHost, i18n, settings, settingsContributions, plugins, keybindings, openGuide, Optional.empty());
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
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.settingsContributions = Objects.requireNonNull(settingsContributions, "settingsContributions");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.openGuide = Objects.requireNonNull(openGuide, "openGuide");
        this.homeDirectory = Objects.requireNonNull(homeDirectory, "homeDirectory");
        this.settingsSlot = windowHost.dialogSlot();
        this.keybindingsWindow = new KeybindingsWindow(i18n, Objects.requireNonNull(keybindings, "keybindings"));
        windowHost.onCloseEdt(keybindingsWindow::close);
        this.controlRenderer =
                new SettingsControlRenderer(windowHost, i18n, settingsSlot::current, this::reloadSettingsDialogIfOwner);
    }

    /** Exposes the control renderer so plugin settings pages reuse identical control semantics. */
    PluginSettingsWindow.ControlRenderer controlRenderer() {
        return controlRenderer;
    }

    /** Recreates and shows the framework settings dialog on the EDT. */
    void showSettings() {
        settingsSlot.replaceAndShow(this::createSettingsDialog);
    }

    /** Opens or focuses the keybindings window. */
    void showKeybindings() {
        keybindingsWindow.show();
    }

    JDialog createSettingsDialog() {
        final JDialog dialog =
                CoreDialogs.create(text(WINDOW_SETTINGS_TITLE_KEY), SETTINGS_DIALOG_WIDTH, SETTINGS_DIALOG_HEIGHT);
        dialog.setLayout(new BorderLayout());

        final RenderedSettings rendered = createSettingsContent(dialog);
        final JTabbedPane tabs = rendered.tabs();

        final JButton ok = new JButton(text(COMMON_OK_KEY));
        final JButton cancel = new JButton(text(COMMON_CANCEL_KEY));
        final BooleanSupplier save = () -> {
            try {
                if (!rendered.save().getAsBoolean()) {
                    return false;
                }
                CoreDialogs.message(dialog, text(COMMON_TURBOISM_KEY), text(SETTINGS_SAVED_KEY));
                return true;
            } catch (RuntimeException failure) {
                CoreDialogs.message(
                        dialog,
                        text(COMMON_TURBOISM_KEY),
                        Objects.toString(failure.getMessage(), SETTINGS_SAVE_FALLBACK_MESSAGE));
                return false;
            }
        };
        ok.addActionListener(ignored -> saveAndClose(save, () -> dialog.setVisible(false)));
        cancel.addActionListener(ignored -> dialog.setVisible(false));
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(ok);
        buttons.add(cancel);
        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        return dialog;
    }

    RenderedSettings createSettingsContent(final JDialog owner) {
        final RuntimeSettings value = settings.read();
        final JCheckBox safeMode = new JCheckBox(text(SETTINGS_SAFE_MODE_KEY), value.safeMode());
        final JComboBox<String> logLevel = new JComboBox<>(LOG_LEVEL_OPTIONS);
        final JComboBox<String> locale = new JComboBox<>(RuntimeSettings.LOCALE_OPTIONS.toArray(String[]::new));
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

        final Map<String, BuiltinTab> builtins = new LinkedHashMap<>();
        final JPanel runtime = ShellWindowHost.createFormPanel();
        ShellWindowHost.addFormRow(runtime, ROW_LOG_LEVEL, new JLabel(text(SETTINGS_LOG_LEVEL_KEY)), logLevel);
        ShellWindowHost.addFormRow(
                runtime, ROW_MAX_LOG_STORAGE, new JLabel(text(SETTINGS_MAX_LOG_STORAGE_KEY)), maxLogStorage);
        ShellWindowHost.addFormRow(
                runtime,
                ROW_LOCALE,
                new JLabel(text(SETTINGS_LOCALE_KEY) + " (" + text(SETTINGS_LOCALE_RESTART_KEY) + ")"),
                locale);
        ShellWindowHost.addFormRow(runtime, ROW_SAFE_MODE, safeMode, new JLabel());
        ShellWindowHost.addFormRow(runtime, ROW_USE_TEXT_ICON, useTextIcon, new JLabel());
        ShellWindowHost.addFormRow(runtime, ROW_SEPARATE_EXPORT_DIR, separateExportSaveDirectory, new JLabel());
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
        clean.addActionListener(ignored -> CoreDialogs.message(
                owner, text(COMMON_TURBOISM_KEY), settings.cleanEmptyDocks().message()));
        maintenance.add(clean);
        final JButton guide = new JButton(text(NEW_USER_GUIDE_LABEL_KEY));
        guide.addActionListener(ignored -> openGuide.run());
        maintenance.add(guide);
        final JButton openHome = new JButton(text(OPEN_HOME_LABEL_KEY));
        openHome.addActionListener(ignored -> CoreDialogs.openDirectory(
                owner, text(COMMON_TURBOISM_KEY), homeDirectory.orElse(null), text(SETTINGS_OPEN_HOME_FAILED_KEY)));
        maintenance.add(openHome);
        builtins.put(
                MAINTENANCE_TAB_ID,
                new BuiltinTab(text(SETTINGS_TAB_MAINTENANCE_KEY), MAINTENANCE_TAB_INDEX, maintenance));

        final RenderedSettings rendered = renderSettings(owner, builtins);
        return new RenderedSettings(rendered.tabs(), () -> {
            if (!rendered.save().getAsBoolean()) {
                return false;
            }
            settings.save(settingsFromControls(
                    safeMode.isSelected(),
                    (String) logLevel.getSelectedItem(),
                    ((Number) maxLogStorage.getValue()).intValue(),
                    skipUpdate.isSelected(),
                    skipSplash.isSelected(),
                    skipInformation.isSelected(),
                    separateExportSaveDirectory.isSelected(),
                    (String) locale.getSelectedItem(),
                    useTextIcon.isSelected()));
            return true;
        });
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
        return new RuntimeSettings(
                safeMode,
                logLevel,
                maxLogStorageMiB,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                separateExportSaveDirectory,
                locale,
                useTextIcon);
    }

    static void saveAndClose(final BooleanSupplier save, final Runnable close) {
        if (Objects.requireNonNull(save, "save").getAsBoolean()) {
            Objects.requireNonNull(close, "close").run();
        }
    }

    RenderedSettings renderSettings(final JDialog owner, final Map<String, BuiltinTab> builtins) {
        final List<RenderedTab> renderedTabs = new ArrayList<>();
        for (Map.Entry<String, BuiltinTab> entry : builtins.entrySet()) {
            renderedTabs.add(new RenderedTab(
                    entry.getKey(),
                    entry.getValue().title(),
                    entry.getValue().index(),
                    entry.getValue().panel()));
        }
        final List<BooleanSupplier> saves = new ArrayList<>();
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
            final PerformanceToggleCoordinator toggleCoordinator = new PerformanceToggleCoordinator();
            final JPanel outer = rendered.panel();
            JPanel content = outer;
            PendingSection activeSection = null;
            BooleanSupplier cubismJvmSave = null;
            int row = ShellWindowHost.nextFormRow(outer);
            if (PERFORMANCE_TAB_ID.equals(tab.id()) && scriptEngineInstaller.isPresent()) {
                addScriptEngineDownload(owner, outer, row++, scriptEngineInstaller.orElseThrow());
            }
            for (SettingsSnapshot.Entry entry : tab.contributions()) {
                final SettingsControl control = entry.contribution().control();
                if (STARTUP_TAB_ID.equals(tab.id())
                        && CoreUpdateSettingsContribution.CHANNEL_CONTRIBUTION_ID.equals(control.id())) {
                    saves.add(controlRenderer.render(owner, outer, STARTUP_CHANNEL_ROW, control));
                } else if (control instanceof SettingsControl.Note note
                        && note.id().startsWith(PERFORMANCE_SECTION_PREFIX)) {
                    flushSection(outer, activeSection, toggleCoordinator);
                    activeSection = new PendingSection(
                            note.id(), note.label(), ShellWindowHost.createFormPanel(), new ArrayList<>());
                    content = activeSection.content();
                    row = 0;
                } else {
                    final BooleanSupplier save = controlRenderer.renderControl(
                            owner,
                            content,
                            row++,
                            control,
                            toggleCoordinator,
                            activeSection != null ? activeSection.toggles() : null);
                    if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(control.id())) {
                        cubismJvmSave = save;
                    } else {
                        saves.add(save);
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
                            saves.add(controlRenderer.render(
                                    owner,
                                    startupTab.panel(),
                                    row,
                                    CoreUpdateSettingsContribution.createPluginUpdates(i18n, pluginUpdates)
                                            .control()));
                        });
            }
        }
        renderedTabs.sort(Comparator.comparingInt(RenderedTab::index).thenComparing(RenderedTab::id));
        final JTabbedPane tabs = new JTabbedPane();
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        for (RenderedTab tab : renderedTabs) {
            ShellWindowHost.finishForm(tab.panel());
            tab.panel().getAccessibleContext().setAccessibleName(tab.title());
            tabs.addTab(tab.title(), new SettingsPageScrollPane(tab.panel()));
        }
        return new RenderedSettings(tabs, () -> {
            for (BooleanSupplier save : saves) {
                if (!save.getAsBoolean()) {
                    return false;
                }
            }
            return true;
        });
    }

    private void reloadSettingsDialogIfOwner(final JDialog owner) {
        if (settingsSlot.current() == owner) {
            settingsSlot.replaceNow(createSettingsDialog());
        }
    }

    private void addScriptEngineDownload(
            final JDialog owner, final JPanel panel, final int row, final ScriptEngineInstaller installer) {
        final JLabel label = new JLabel(text(SCRIPT_ENGINE_LABEL));
        final JButton download = new JButton(text(SCRIPT_ENGINE_DOWNLOAD));
        download.addActionListener(ignored -> {
            try {
                final var completion = installer.install();
                download.setEnabled(false);
                download.setText(text(SCRIPT_ENGINE_DOWNLOADING));
                completion.whenComplete((exitCode, failure) -> CoreDialogs.onEdt(() -> {
                    download.setText(text(SCRIPT_ENGINE_DOWNLOAD));
                    download.setEnabled(true);
                    if (!windowHost.isClosed() && owner.isDisplayable()) {
                        final boolean installed = failure == null && exitCode == INSTALL_SUCCEEDED;
                        CoreDialogs.message(
                                owner,
                                text(SCRIPT_ENGINE_LABEL),
                                text(installed ? SCRIPT_ENGINE_INSTALLED : SCRIPT_ENGINE_FAILED));
                    }
                }));
            } catch (IOException failure) {
                CoreDialogs.message(owner, text(SCRIPT_ENGINE_LABEL), text(SCRIPT_ENGINE_FAILED));
            }
        });
        ShellWindowHost.addFormRow(panel, row, label, download);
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

    private String text(final String key) {
        return i18n.text(key);
    }

    record BuiltinTab(String title, int index, JPanel panel) {}

    private record RenderedTab(String id, String title, int index, JPanel panel) {}

    record RenderedSettings(JTabbedPane tabs, BooleanSupplier save) {}

    private record PendingSection(
            String noteId, String title, JPanel content, List<PerformanceToggleCoordinator.ToggleEntry> toggles) {}
}
