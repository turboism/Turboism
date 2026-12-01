package dev.turboism.shell;

import dev.turboism.config.optimization.Optimization;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.core.net.HttpLinks;
import dev.turboism.graal.ScriptEngineInstaller;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsSnapshot;
import dev.turboism.ui.panel.CollapsibleSection;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SpinnerNumberModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;

/** Runtime-owned core windows; plugins never receive Swing objects. */
final class CoreWindows implements AutoCloseable {
    private static final String PERFORMANCE_TAB_ID = "performance";
    private static final String SCRIPT_ENGINE_LABEL = "settings.script-engine.label";
    private static final String SCRIPT_ENGINE_DOWNLOAD = "settings.script-engine.download";
    private static final String SCRIPT_ENGINE_DOWNLOADING = "settings.script-engine.downloading";
    private static final String SCRIPT_ENGINE_INSTALLED = "settings.script-engine.installed";
    private static final String SCRIPT_ENGINE_FAILED = "settings.script-engine.failed";
    private static final int INSTALL_SUCCEEDED = 0;
    private final Optional<ScriptEngineInstaller> scriptEngineInstaller = ScriptEngineInstaller.discover();
    private final PluginLocalization i18n;
    private final RuntimeSettingsService settings;
    private final SettingsContributionSource settingsContributions;
    private final CorePluginManagement plugins;
    private final CoreLogWindow logWindow;
    private final KeybindingsWindow keybindingsWindow;
    private final Runnable openGuide;
    private JDialog settingsDialog;
    private JDialog pluginsDialog;
    private JDialog pluginDetailsDialog;
    private JDialog aboutDialog;
    private GuideWindow guideWindow;
    private UpdateNotesWindow updateNotesWindow;
    private FrameworkUpdatesWindow updatesWindow;
    private final java.util.concurrent.ExecutorService pluginDetailsExecutor =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-plugin-details"));
    private final AtomicBoolean closed = new AtomicBoolean();
    private ActiveSettingsAction activeSettingsAction;
    private long pluginDetailsRequest;
    private long pluginRefreshRequest;
    /** Fixed first-party download page; the client never opens a URL taken from the feed. */
    static final String UPDATE_DOWNLOAD_PAGE = TurboismEndpoints.DOWNLOAD_PAGE_URL;
    /** Fixed first-party online Plugin Directory page. */
    static final String PLUGIN_MARKET_PAGE = TurboismEndpoints.PLUGIN_MARKET_URL;

    private static volatile Consumer<String> testUpdateUrlObserver;
    private static volatile Runnable testUpdatesWindowObserver;
    private static volatile Consumer<URI> testSettingsLinkObserver;
    static final String ABOUT_HOMEPAGE = TurboismEndpoints.WWW_ORIGIN;
    static final String ABOUT_THANKS = TurboismEndpoints.THANKS_ORIGIN;
    static final String ABOUT_LICENSE = TurboismEndpoints.GITHUB_LICENSE_URL;
    static final String ABOUT_EULA = TurboismEndpoints.GITHUB_EULA_URL;
    static final String ABOUT_SPONSOR = TurboismEndpoints.SPONSOR_PAGE_URL;
    static final String ABOUT_SPONSOR_LABEL_KEY = "about.support-me";
    private static final String ABOUT_LINK_SEPARATOR = " / ";
    private static final int ABOUT_BODY_WIDTH = 360;
    private static final String LINK_COLOR_KEY = "Component.linkColor";
    private static final Color FALLBACK_LINK_COLOR = new Color(0x155dfc);
    private static final String REFERENCE_LINK_SUFFIX = ".reference";
    private static final String TOOLTIP_SUFFIX = ".tooltip";
    private static final String STARTUP_TAB_ID = "startup";
    private static final int STARTUP_CHANNEL_ROW = 0;
    static final String NEW_USER_GUIDE_LABEL_KEY = "settings.new-user-guide";
    private static final String SKIP_UPDATE_KEY = "settings.skip-update";
    private static final String SKIP_SPLASH_KEY = "settings.skip-splash";
    private static final String SKIP_INFORMATION_KEY = "settings.skip-information";
    private static final String AUTOMATIC_UPDATES_TOOLTIP_KEY = "settings.updates.automatic.tooltip";
    private static final String PLUGIN_UPDATES_TOOLTIP_KEY = "settings.plugins.automatic-updates.tooltip";
    private static final int REFERENCE_LINK_VERTICAL_PADDING = 2;
    private static final int REFERENCE_LINK_HORIZONTAL_PADDING = 4;
    private static final String HTML_UNDERLINE_PREFIX = "<html><u>";
    private static final String HTML_UNDERLINE_SUFFIX = "</u></html>";
    private static final String PERFORMANCE_SECTION_PREFIX = "performance.section.";
    private static final String LEGACY_SECTION_NOTE_ID =
            PERFORMANCE_SECTION_PREFIX + OptimizationCatalog.SECTION_LEGACY;
    private static final int TOOLTIP_WRAP_THRESHOLD = 40;
    private static final int TOOLTIP_WIDTH_PX = 360;
    private PluginTableModel pluginTableModel;
    private JTable pluginTable;
    private TableRowSorter<PluginTableModel> pluginSorter;
    private JLabel pluginStatus;
    private final PluginSettingsWindow pluginSettingsWindow;
    private final PluginMarketWindow pluginMarketWindow;

    CoreWindows(
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final RuntimeLogReader logs,
            final dev.turboism.internal.core.KeybindingService keybindings) {
        this(i18n, settings, settingsContributions, plugins, logs, keybindings, () -> {});
    }

    CoreWindows(
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final RuntimeLogReader logs,
            final dev.turboism.internal.core.KeybindingService keybindings,
            final Runnable openGuide) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.settingsContributions = Objects.requireNonNull(settingsContributions, "settingsContributions");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.openGuide = Objects.requireNonNull(openGuide);
        this.logWindow = new CoreLogWindow(i18n, logs);
        this.keybindingsWindow = new KeybindingsWindow(i18n, keybindings);
        this.pluginSettingsWindow = new PluginSettingsWindow(
                i18n,
                settingsContributions instanceof dev.turboism.ui.settings.SettingsContributionStore s ? s : null,
                plugins,
                this::renderControl);
        final dev.turboism.pluginmanagement.PluginMarketService marketService =
                plugins instanceof dev.turboism.pluginmanagement.RuntimePluginManagementService rpms
                        ? rpms.marketService()
                        : null;
        this.pluginMarketWindow = marketService != null
                ? new PluginMarketWindow(i18n, marketService, plugins, Locale.getDefault(Locale.Category.DISPLAY))
                : null;
    }

    void showPluginMarket() {
        if (pluginMarketWindow != null) {
            pluginMarketWindow.show();
        } else {
            openPluginMarketPage();
        }
    }

    void showPluginSettings(final Optional<String> initialPluginId) {
        if (pluginSettingsWindow != null) {
            pluginSettingsWindow.show(initialPluginId);
        }
    }

    void showSettings() {
        CoreDialogs.onEdt(() -> {
            if (settingsDialog != null) settingsDialog.dispose();
            settingsDialog = createSettingsDialog();
            CoreDialogs.show(settingsDialog);
        });
    }

    void showPlugins() {
        CoreDialogs.onEdt(() -> {
            if (pluginsDialog == null) pluginsDialog = createPluginsDialog();
            refreshPlugins();
            CoreDialogs.show(pluginsDialog);
        });
    }

    void showLogs() {
        logWindow.show();
    }

    void showKeybindings() {
        keybindingsWindow.show();
    }

    void showAbout() {
        CoreDialogs.onEdt(() -> {
            if (aboutDialog == null) aboutDialog = createAboutDialog();
            CoreDialogs.show(aboutDialog);
        });
    }

    /**
     * Opens the guide at its first page. Only user dismissal runs the callback.
     */
    void showGuide(final Runnable dismissed) {
        CoreDialogs.onEdt(() -> {
            if (closed.get()) return;
            if (guideWindow == null) guideWindow = new GuideWindow(i18n, dismissed);
            guideWindow.show();
        });
    }

    /** Test seam: the guide window this shell owns, or {@code null} before it was first opened. */
    GuideWindow guideWindowForTesting() {
        return guideWindow;
    }

    /**
     * Opens the post-update release-notes card. {@code dismissed} runs once per user dismissal so the
     * caller persists the seen version; shell teardown never triggers it.
     */
    void showUpdateNotes(
            final dev.turboism.internal.core.UpdateNotesService.ReleaseNotes notes, final Runnable dismissed) {
        Objects.requireNonNull(notes, "notes");
        Objects.requireNonNull(dismissed, "dismissed");
        CoreDialogs.onEdt(() -> {
            if (closed.get()) return;
            if (updateNotesWindow != null) updateNotesWindow.dispose();
            updateNotesWindow = new UpdateNotesWindow(i18n, notes, dismissed);
            updateNotesWindow.show();
        });
    }

    /** Test seam: the release-notes window this shell owns, or {@code null} before it was first opened. */
    UpdateNotesWindow updateNotesWindowForTesting() {
        return updateNotesWindow;
    }

    void showUpdates(final CoreUpdateService updates) {
        final Runnable observer = testUpdatesWindowObserver;
        if (observer != null) {
            observer.run();
            return;
        }
        CoreDialogs.onEdt(() -> {
            if (closed.get()) return;
            if (updatesWindow == null) updatesWindow = new FrameworkUpdatesWindow(i18n, updates, plugins);
            updatesWindow.show();
        });
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        pluginDetailsExecutor.shutdownNow();
        // The log refresh timer stops here, on the calling thread: the disposal below is posted to
        // the host event queue and never runs while that queue is wedged, exiting, or absent, so a
        // timer stopped only inside that task would keep polling the log for the rest of the
        // session. CoreLogWindow.close() stops the timer synchronously and posts the dialog
        // disposal itself.
        logWindow.close();
        CoreDialogs.onEdt(() -> {
            keybindingsWindow.close();
            if (updatesWindow != null) updatesWindow.close();
            if (pluginSettingsWindow != null) pluginSettingsWindow.close();
            if (pluginMarketWindow != null) pluginMarketWindow.close();
            final ActiveSettingsAction active = activeSettingsAction;
            activeSettingsAction = null;
            if (active != null) {
                active.finished().set(true);
                active.handle().cancel();
                active.timer().stop();
                active.dialog().dispose();
            }
            if (settingsDialog != null) settingsDialog.dispose();
            if (pluginsDialog != null) pluginsDialog.dispose();
            if (pluginDetailsDialog != null) pluginDetailsDialog.dispose();
            if (aboutDialog != null) aboutDialog.dispose();
            if (guideWindow != null) guideWindow.dispose();
            if (updateNotesWindow != null) updateNotesWindow.dispose();
            settingsDialog = null;
            pluginsDialog = null;
            pluginDetailsDialog = null;
            aboutDialog = null;
        });
    }

    /** Test seam: reports whether the log refresh timer is still scheduled. */
    boolean refreshTimerRunning() {
        return logWindow.refreshTimerRunning();
    }

    /**
     * Test seam: reports whether {@link #close()} has released this window set. The dialog
     * disposal it posts to the EDT is not covered — this answers for the resources the owner
     * itself holds: the plugin-details executor and the log refresh timer.
     */
    boolean released() {
        return closed.get() && pluginDetailsExecutor.isShutdown() && !refreshTimerRunning();
    }

    private JDialog createSettingsDialog() {
        final JDialog dialog = CoreDialogs.create(text("window.settings.title"), 780, 560);
        dialog.setLayout(new BorderLayout());

        final RenderedSettings rendered = createSettingsContent(dialog);
        final JTabbedPane tabs = rendered.tabs();

        final JButton ok = new JButton(text("common.ok"));
        final JButton cancel = new JButton(text("common.cancel"));
        final java.util.function.BooleanSupplier save = () -> {
            try {
                if (!rendered.save().getAsBoolean()) {
                    return false;
                }
                CoreDialogs.message(dialog, text("common.turboism"), text("settings.saved"));
                return true;
            } catch (RuntimeException failure) {
                CoreDialogs.message(
                        dialog,
                        text("common.turboism"),
                        Objects.toString(failure.getMessage(), "Settings could not be saved."));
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
        final JCheckBox safeMode = new JCheckBox(text("settings.safe-mode"), value.safeMode());
        final JComboBox<String> logLevel =
                new JComboBox<>(new String[] {"TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL"});
        final JComboBox<String> locale = new JComboBox<>(RuntimeSettings.LOCALE_OPTIONS.toArray(String[]::new));
        locale.setSelectedItem(value.locale());
        logLevel.setSelectedItem(value.logLevel());
        final JSpinner maxLogStorage = new JSpinner(new SpinnerNumberModel(
                value.maxLogStorageMiB(),
                RuntimeSettings.MIN_MAX_LOG_STORAGE_MIB,
                RuntimeSettings.MAX_MAX_LOG_STORAGE_MIB,
                10));
        final JCheckBox skipUpdate = new JCheckBox(text(SKIP_UPDATE_KEY), value.skipStartupUpdateCheck());
        final JCheckBox skipSplash = new JCheckBox(text(SKIP_SPLASH_KEY), value.skipStartupSplash());
        final JCheckBox skipInformation = new JCheckBox(text(SKIP_INFORMATION_KEY), value.skipStartupInformation());
        setControlTooltip(SKIP_UPDATE_KEY + TOOLTIP_SUFFIX, skipUpdate);
        setControlTooltip(SKIP_SPLASH_KEY + TOOLTIP_SUFFIX, skipSplash);
        setControlTooltip(SKIP_INFORMATION_KEY + TOOLTIP_SUFFIX, skipInformation);
        final JCheckBox separateExportSaveDirectory =
                new JCheckBox(text("settings.separate-export-save-directory"), value.separateExportSaveDirectory());
        final JCheckBox useTextIcon = createUseTextIconCheckBox(value);

        final Map<String, BuiltinTab> builtins = new LinkedHashMap<>();
        final JPanel runtime = form();
        add(runtime, 0, new JLabel(text("settings.log-level")), logLevel);
        add(runtime, 1, new JLabel(text("settings.max-log-storage-mib")), maxLogStorage);
        add(
                runtime,
                2,
                new JLabel(text("settings.locale") + " (" + text("settings.locale.restart-required") + ")"),
                locale);
        add(runtime, 3, safeMode, new JLabel());
        add(runtime, 4, useTextIcon, new JLabel());
        add(runtime, 5, separateExportSaveDirectory, new JLabel());
        builtins.put("runtime", new BuiltinTab(text("settings.tab.runtime"), 100, runtime));

        builtins.put("performance", new BuiltinTab(text("settings.tab.performance"), 200, form()));

        final JPanel startup = form();
        int startupRow = STARTUP_CHANNEL_ROW + 1;
        add(startup, startupRow++, skipUpdate, new JLabel());
        add(startup, startupRow++, skipSplash, new JLabel());
        add(startup, startupRow, skipInformation, new JLabel());
        builtins.put(STARTUP_TAB_ID, new BuiltinTab(text("settings.tab.startup"), 300, startup));

        final JPanel maintenance = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 12));
        final JButton clean = new JButton(text("settings.clean-empty-docks"));
        clean.addActionListener(ignored -> CoreDialogs.message(
                owner, text("common.turboism"), settings.cleanEmptyDocks().message()));
        maintenance.add(clean);
        final JButton guide = new JButton(text(NEW_USER_GUIDE_LABEL_KEY));
        guide.addActionListener(ignored -> openGuide.run());
        maintenance.add(guide);
        builtins.put("maintenance", new BuiltinTab(text("settings.tab.maintenance"), 400, maintenance));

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
        return new JCheckBox(text("settings.use-text-icon"), value.useTextIcon());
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

    static void saveAndClose(final java.util.function.BooleanSupplier save, final Runnable close) {
        if (Objects.requireNonNull(save, "save").getAsBoolean()) {
            Objects.requireNonNull(close, "close").run();
        }
    }

    private RenderedSettings renderSettings(final JDialog owner, final Map<String, BuiltinTab> builtins) {
        final List<RenderedTab> renderedTabs = new ArrayList<>();
        for (Map.Entry<String, BuiltinTab> entry : builtins.entrySet()) {
            renderedTabs.add(new RenderedTab(
                    entry.getKey(),
                    entry.getValue().title(),
                    entry.getValue().index(),
                    entry.getValue().panel()));
        }
        final List<java.util.function.BooleanSupplier> saves = new ArrayList<>();
        final List<SettingsSnapshot.Tab> tabsToRender =
                settingsContributions instanceof dev.turboism.ui.settings.SettingsContributionStore store
                        ? store.snapshotFramework()
                        : settingsContributions.snapshot();
        for (SettingsSnapshot.Tab tab : tabsToRender) {
            RenderedTab rendered = renderedTabs.stream()
                    .filter(candidate -> candidate.id().equals(tab.id()))
                    .findFirst()
                    .orElseGet(() -> {
                        final RenderedTab created = new RenderedTab(
                                tab.id(), tab.title(), tab.index().orElse(Integer.MAX_VALUE), form());
                        renderedTabs.add(created);
                        return created;
                    });
            final PerformanceToggleCoordinator toggleCoordinator = new PerformanceToggleCoordinator();
            final JPanel outer = rendered.panel();
            JPanel content = outer;
            PendingSection activeSection = null;
            java.util.function.BooleanSupplier cubismJvmSave = null;
            int row = nextRow(outer);
            if (PERFORMANCE_TAB_ID.equals(tab.id()) && scriptEngineInstaller.isPresent()) {
                addScriptEngineDownload(owner, outer, row++, scriptEngineInstaller.orElseThrow());
            }
            for (SettingsSnapshot.Entry entry : tab.contributions()) {
                final SettingsControl control = entry.contribution().control();
                if (STARTUP_TAB_ID.equals(tab.id())
                        && CoreUpdateSettingsContribution.CHANNEL_CONTRIBUTION_ID.equals(control.id())) {
                    saves.add(renderControl(owner, outer, STARTUP_CHANNEL_ROW, control));
                } else if (control instanceof SettingsControl.Note note
                        && note.id().startsWith(PERFORMANCE_SECTION_PREFIX)) {
                    flushSection(outer, activeSection, toggleCoordinator);
                    activeSection = new PendingSection(note.id(), note.label(), form(), new ArrayList<>());
                    content = activeSection.content();
                    row = 0;
                } else {
                    final java.util.function.BooleanSupplier save = renderControl(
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
            // GraalVM availability uses the persisted custom path.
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
                            final int row = nextRow(startupTab.panel());
                            saves.add(renderControl(
                                    owner,
                                    startupTab.panel(),
                                    row,
                                    CoreUpdateSettingsContribution.createPluginUpdates(i18n, pluginUpdates)
                                            .control()));
                        });
            }
        }
        renderedTabs.sort(java.util.Comparator.comparingInt(RenderedTab::index).thenComparing(RenderedTab::id));
        final JTabbedPane tabs = new JTabbedPane();
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        for (RenderedTab tab : renderedTabs) {
            finishForm(tab.panel());
            tab.panel().getAccessibleContext().setAccessibleName(tab.title());
            tabs.addTab(tab.title(), new SettingsPageScrollPane(tab.panel()));
        }
        return new RenderedSettings(tabs, () -> {
            for (java.util.function.BooleanSupplier save : saves) {
                if (!save.getAsBoolean()) {
                    return false;
                }
            }
            return true;
        });
    }

    java.util.function.BooleanSupplier renderControl(
            final JDialog owner, final JPanel panel, final int row, final SettingsControl control) {
        return renderControl(owner, panel, row, control, null, null);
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
                    if (!closed.get() && owner.isDisplayable()) {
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
        add(panel, row, label, download);
    }

    private void flushSection(
            final JPanel outer, final PendingSection pending, final PerformanceToggleCoordinator toggleCoordinator) {
        if (pending == null) {
            return;
        }
        final String groupToggleTooltip =
                formatTooltipForKey(OptimizationSettingsContribution.GROUP_TOGGLE_TOOLTIP_KEY);
        final JCheckBox groupCheckBox = toggleCoordinator.createGroupCheckBox(
                pending.noteId(), pending.title(), groupToggleTooltip, pending.toggles());
        final boolean expandedByDefault = !LEGACY_SECTION_NOTE_ID.equals(pending.noteId());
        final JPanel section = CollapsibleSection.create(
                pending.title(), pending.content(), expandedByDefault, i18n.locale(), groupCheckBox);
        applyControlTooltip(pending.noteId(), section);
        addSection(outer, nextRow(outer), section);
    }

    private java.util.function.BooleanSupplier renderControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl control,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<PerformanceToggleCoordinator.ToggleEntry> sectionToggles) {
        if (control instanceof SettingsControl.Choice choice) {
            final JComboBox<SettingsControl.Option> combo =
                    new JComboBox<>(choice.options().toArray(SettingsControl.Option[]::new));
            final String initial = requireChoiceValue(choice, choice.binding().read());
            select(combo, initial);
            final String[] accepted = {initial};
            final boolean[] changing = {false};
            final boolean isPresetChoice = toggleCoordinator != null
                    && OptimizationSettingsContribution.PRESET_CONTRIBUTION_ID.equals(choice.id());
            if (isPresetChoice) {
                toggleCoordinator.registerPreset(combo, accepted, changing);
            }
            combo.addActionListener(ignored -> {
                if (changing[0]) return;
                final SettingsControl.Option selected = (SettingsControl.Option) combo.getSelectedItem();
                if (selected == null) return;
                if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(choice.id())) {
                    accepted[0] = selected.value();
                    return;
                }
                final SettingsChangeDecision decision = choice.validator().validate(accepted[0], selected.value());
                if (decision.accepted()) {
                    accepted[0] = selected.value();
                    if (isPresetChoice) {
                        toggleCoordinator.onPresetSelected(selected.value());
                    }
                    return;
                }
                changing[0] = true;
                try {
                    select(combo, accepted[0]);
                } finally {
                    changing[0] = false;
                }
                showRejectedChange(owner, decision);
            });
            final JLabel choiceLabel = new JLabel(choice.label());
            applyControlTooltip(choice.id(), choiceLabel, combo);
            add(panel, row, choiceLabel, combo);
            return () -> {
                if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(choice.id())) {
                    final SettingsChangeDecision decision = choice.validator().validate(initial, accepted[0]);
                    if (!decision.accepted()) {
                        showRejectedChange(owner, decision);
                        return false;
                    }
                }
                choice.binding().write(accepted[0]);
                return true;
            };
        }
        if (control instanceof SettingsControl.Toggle toggle) {
            return renderToggleControl(owner, panel, row, toggle, toggleCoordinator, sectionToggles);
        }
        if (control instanceof SettingsControl.Text text) {
            final String initial = Objects.toString(text.binding().read(), "");
            final JTextField field = new JTextField(initial, text.columns());
            if (CubismJvmSettingsContribution.PATH_CONTRIBUTION_ID.equals(text.id())) {
                final String placeholder = this.text("settings.cubism-jvm.graalvm-path-placeholder");
                field.putClientProperty("JTextField.placeholderText", placeholder);
                field.setToolTipText(placeholder);
            }
            add(panel, row, new JLabel(text.label()), field);
            return () -> {
                final String proposed = field.getText();
                final SettingsChangeDecision decision = text.validator().validate(initial, proposed);
                if (!decision.accepted()) {
                    showRejectedChange(owner, decision);
                    return false;
                }
                text.binding().write(proposed);
                return true;
            };
        }
        if (control instanceof SettingsControl.FilePath path) {
            final JTextField field =
                    new JTextField(Objects.toString(path.binding().read(), ""), path.columns());
            final JButton browse = new JButton(path.browseLabel());
            browse.addActionListener(ignored -> path.browse().get().ifPresent(field::setText));
            final JPanel input = new JPanel(new java.awt.BorderLayout(6, 0));
            input.add(field, java.awt.BorderLayout.CENTER);
            input.add(browse, java.awt.BorderLayout.EAST);
            add(panel, row, new JLabel(path.label()), input);
            return () -> {
                path.binding().write(field.getText());
                return true;
            };
        }
        if (control instanceof SettingsControl.Note note) {
            final JLabel caption = new JLabel(note.label());
            final boolean prominent =
                    "performance-restart-note".equals(note.id()) || "performance-recommendation".equals(note.id());
            final float noteSize = caption.getFont().getSize2D() - (prominent ? 0.0f : 2.0f);
            caption.setFont(caption.getFont().deriveFont(noteSize));
            final boolean hasTooltip = CubismJvmSettingsContribution.tooltipKey(note.id())
                    .filter(i18n::contains)
                    .isPresent();
            if (hasTooltip) {
                // A disabled component does not deliver hover events; keep the
                // recommendation note enabled but visually muted so its tooltip
                // can be discovered.
                caption.setForeground(javax.swing.UIManager.getColor("Label.disabledForeground"));
            } else {
                caption.setEnabled(false);
            }
            applyControlTooltip(note.id(), caption);
            add(panel, row, caption, new JLabel());
            return () -> true;
        }
        throw new IllegalArgumentException(
                "unsupported settings control: " + control.getClass().getName());
    }

    private java.util.function.BooleanSupplier renderToggleControl(
            final JDialog owner,
            final JPanel panel,
            final int row,
            final SettingsControl.Toggle toggle,
            final PerformanceToggleCoordinator toggleCoordinator,
            final List<PerformanceToggleCoordinator.ToggleEntry> sectionToggles) {
        final OptimizationSettingsContribution.OptimizationToggleBinding optBinding =
                toggle.binding() instanceof OptimizationSettingsContribution.OptimizationToggleBinding binding
                        ? binding
                        : null;
        final List<Optimization> optimizations;
        final Map<Optimization, Boolean> initialMembers = new LinkedHashMap<>();
        if (optBinding != null) {
            optimizations = optBinding.optimizations();
            for (final Optimization optimization : optimizations) {
                initialMembers.put(optimization, optBinding.readOptimization(optimization));
            }
        } else {
            final Optional<Optimization> singleOpt =
                    toggleCoordinator != null ? OptimizationCatalog.byContributionId(toggle.id()) : Optional.empty();
            if (singleOpt.isPresent()) {
                optimizations = List.of(singleOpt.get());
                initialMembers.put(
                        singleOpt.get(), Boolean.TRUE.equals(toggle.binding().read()));
            } else {
                optimizations = List.of();
            }
        }
        final boolean allInitial = optimizations.isEmpty()
                ? Boolean.TRUE.equals(toggle.binding().read())
                : optimizations.stream().allMatch(opt -> Boolean.TRUE.equals(initialMembers.get(opt)));
        final boolean anyInitial = optimizations.isEmpty()
                ? allInitial
                : optimizations.stream().anyMatch(opt -> Boolean.TRUE.equals(initialMembers.get(opt)));
        final JCheckBox checkbox = optimizations.size() > 1
                ? CollapsibleSection.createTriStateCheckBox(toggle.label(), allInitial)
                : new JCheckBox(toggle.label(), allInitial);
        if (optimizations.size() > 1) {
            CollapsibleSection.updateGroupCheckBoxState(checkbox, allInitial, anyInitial);
        }
        checkbox.setName(toggle.id());
        switch (toggle.id()) {
            case CoreUpdateSettingsContribution.CONTRIBUTION_ID ->
                setControlTooltip(AUTOMATIC_UPDATES_TOOLTIP_KEY, checkbox);
            case CoreUpdateSettingsContribution.PLUGIN_UPDATES_CONTRIBUTION_ID ->
                setControlTooltip(PLUGIN_UPDATES_TOOLTIP_KEY, checkbox);
            default -> applyControlTooltip(toggle.id(), checkbox);
        }
        final boolean[] accepted = {allInitial};
        final boolean[] changing = {false};
        final PerformanceToggleCoordinator.ToggleEntry entry = toggleCoordinator != null
                ? toggleCoordinator.registerToggle(
                        toggle.id(),
                        optimizations,
                        checkbox,
                        toggle,
                        initialMembers,
                        accepted,
                        changing,
                        sectionToggles)
                : null;
        checkbox.addActionListener(ignored -> {
            if (changing[0]) return;
            if (entry != null) {
                final boolean currentAll = entry.allAccepted();
                final boolean proposed = optimizations.size() > 1 ? !currentAll : checkbox.isSelected();
                final SettingsChangeDecision decision = toggle.validator().validate(currentAll, proposed);
                if (decision.accepted()) {
                    entry.applyUniformState(proposed);
                    toggleCoordinator.onToggleChanged(!optimizations.isEmpty());
                    return;
                }
                entry.syncCheckBox();
                showRejectedChange(owner, decision);
                return;
            }
            final boolean proposed = checkbox.isSelected();
            final SettingsChangeDecision decision = toggle.validator().validate(accepted[0], proposed);
            if (decision.accepted()) {
                accepted[0] = proposed;
                return;
            }
            changing[0] = true;
            try {
                checkbox.setSelected(accepted[0]);
            } finally {
                changing[0] = false;
            }
            showRejectedChange(owner, decision);
        });
        final java.awt.Component right = OptimizationSettingsContribution.referenceLink(i18n, toggle.id())
                .<java.awt.Component>map(link -> createReferenceLinkButton(toggle.id(), link))
                .orElseGet(JLabel::new);
        add(panel, row, checkbox, right);
        return () -> {
            if (entry != null && optBinding != null) {
                for (final Optimization optimization : optBinding.optimizations()) {
                    optBinding.writeOptimization(optimization, entry.memberState(optimization));
                }
            } else if (entry != null) {
                toggle.binding().write(entry.allAccepted());
            } else {
                toggle.binding().write(accepted[0]);
            }
            return true;
        };
    }

    private void applyControlTooltip(final String controlId, final javax.swing.JComponent... components) {
        CubismJvmSettingsContribution.tooltipKey(controlId).ifPresent(key -> setControlTooltip(key, components));
    }

    private void setControlTooltip(final String key, final javax.swing.JComponent... components) {
        final String tip = formatTooltipForKey(key);
        if (tip == null) {
            return;
        }
        for (javax.swing.JComponent component : components) {
            component.setToolTipText(tip);
        }
    }

    private String formatTooltipForKey(final String key) {
        if (!i18n.contains(key)) {
            return null;
        }
        final String raw = text(key);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.length() > TOOLTIP_WRAP_THRESHOLD && !raw.startsWith("<html>")
                ? "<html><div style='width: "
                        + TOOLTIP_WIDTH_PX
                        + "px;'>"
                        + raw.replace("&", "&amp;")
                                .replace("<", "&lt;")
                                .replace(">", "&gt;")
                                .replace("\n", "<br>")
                        + "</div></html>"
                : raw;
    }

    private static String requireChoiceValue(final SettingsControl.Choice choice, final String value) {
        final boolean present =
                choice.options().stream().anyMatch(option -> option.value().equals(value));
        if (!present) {
            throw new IllegalStateException("settings binding returned an unknown choice for " + choice.id());
        }
        return value;
    }

    private static void select(final JComboBox<SettingsControl.Option> combo, final String value) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            if (combo.getItemAt(index).value().equals(value)) {
                combo.setSelectedIndex(index);
                return;
            }
        }
        throw new IllegalArgumentException("unknown settings choice: " + value);
    }

    private void showRejectedChange(final JDialog owner, final SettingsChangeDecision decision) {
        if (decision.action().isEmpty() && decision.link().isEmpty()) {
            javax.swing.JOptionPane.showMessageDialog(
                    owner, decision.message(), decision.title(), javax.swing.JOptionPane.WARNING_MESSAGE);
            return;
        }
        final List<Object> options = new ArrayList<>();
        decision.action().ifPresent(action -> options.add(action.label()));
        decision.link().ifPresent(link -> options.add(link.label()));
        options.add(text("common.cancel"));
        final int choice = javax.swing.JOptionPane.showOptionDialog(
                owner,
                decision.message(),
                decision.title(),
                javax.swing.JOptionPane.DEFAULT_OPTION,
                javax.swing.JOptionPane.WARNING_MESSAGE,
                null,
                options.toArray(),
                options.get(0));
        if (choice < 0) return;
        if (decision.action().isPresent()) {
            if (choice == 0) {
                runSettingsAction(owner, decision.action().orElseThrow());
                return;
            }
            if (choice == 1 && decision.link().isPresent()) {
                openSettingsLink(decision.link().orElseThrow());
            }
            return;
        }
        if (choice == 0 && decision.link().isPresent()) {
            openSettingsLink(decision.link().orElseThrow());
        }
    }

    private void runSettingsAction(
            final JDialog owner, final dev.turboism.sdk.ui.settings.SettingsDecisionAction action) {
        final ActiveSettingsAction existing = activeSettingsAction;
        if (closed.get() || existing != null && !existing.finished().get()) return;
        final dev.turboism.sdk.ui.settings.SettingsActionHandle handle;
        try {
            handle = action.action().start();
        } catch (RuntimeException failure) {
            CoreDialogs.message(owner, text("common.turboism"), text("settings.action.start-failed"));
            return;
        }
        if (closed.get()) {
            handle.cancel();
            return;
        }
        final JDialog progressDialog = CoreDialogs.create(action.label(), 500, 150);
        if (progressDialog == null) {
            handle.cancel();
            return;
        }
        progressDialog.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
        progressDialog.setLayout(new BorderLayout(8, 8));
        final JLabel message = new JLabel();
        final javax.swing.JProgressBar progress = new javax.swing.JProgressBar();
        final JButton cancel = new JButton(text("common.cancel"));
        final AtomicBoolean finished = new AtomicBoolean(false);
        cancel.addActionListener(ignored -> {
            if (handle.cancel()) {
                cancel.setEnabled(false);
                message.setText(text("settings.action.cancelling"));
            }
        });
        final JPanel center = new JPanel(new BorderLayout(8, 8));
        center.setBorder(BorderFactory.createEmptyBorder(12, 16, 4, 16));
        center.add(message, BorderLayout.NORTH);
        center.add(progress, BorderLayout.CENTER);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        progressDialog.add(center, BorderLayout.CENTER);
        progressDialog.add(buttons, BorderLayout.SOUTH);

        final Runnable refresh = () -> {
            if (finished.get()) return;
            final dev.turboism.sdk.ui.settings.SettingsActionProgress value = handle.progress();
            message.setText(value.message());
            if (value.total() <= 0L) {
                progress.setIndeterminate(true);
            } else {
                progress.setIndeterminate(false);
                progress.setMaximum(1000);
                progress.setValue((int) Math.min(1000L, (value.completed() * 1000L) / value.total()));
            }
        };
        final javax.swing.Timer timer = new javax.swing.Timer(150, ignored -> refresh.run());
        activeSettingsAction = new ActiveSettingsAction(handle, progressDialog, timer, finished);
        refresh.run();
        handle.completion()
                .whenComplete((result, failure) -> CoreDialogs.onEdt(
                        () -> finishSettingsAction(owner, result, failure, finished, timer, progressDialog)));
        if (!finished.get()) {
            timer.start();
            CoreDialogs.show(progressDialog);
        }
    }

    private void finishSettingsAction(
            final JDialog owner,
            final dev.turboism.sdk.ui.settings.SettingsActionResult result,
            final Throwable failure,
            final AtomicBoolean finished,
            final javax.swing.Timer timer,
            final JDialog progressDialog) {
        if (!finished.compareAndSet(false, true)) return;
        timer.stop();
        progressDialog.dispose();
        if (activeSettingsAction != null && activeSettingsAction.dialog() == progressDialog) {
            activeSettingsAction = null;
        }
        if (closed.get()) return;
        if (failure != null || result == null) {
            CoreDialogs.message(owner, text("common.turboism"), text("settings.action.failed"));
            return;
        }
        CoreDialogs.message(owner, result.title(), result.message());
        if (result.succeeded() && settingsDialog == owner) {
            settingsDialog.dispose();
            settingsDialog = createSettingsDialog();
            CoreDialogs.show(settingsDialog);
        }
    }

    private JButton createReferenceLinkButton(
            final String toggleId, final dev.turboism.sdk.ui.settings.SettingsLink link) {
        final String escapedLabel = ShellHtml.escape(link.label());
        final JButton button = new JButton(HTML_UNDERLINE_PREFIX + escapedLabel + HTML_UNDERLINE_SUFFIX);
        button.setName(toggleId + REFERENCE_LINK_SUFFIX);
        button.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        button.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setFocusPainted(true);
        button.setOpaque(false);
        button.setBorder(BorderFactory.createEmptyBorder(
                REFERENCE_LINK_VERTICAL_PADDING,
                REFERENCE_LINK_HORIZONTAL_PADDING,
                REFERENCE_LINK_VERTICAL_PADDING,
                REFERENCE_LINK_HORIZONTAL_PADDING));
        final Color linkColor = javax.swing.UIManager.getColor(LINK_COLOR_KEY);
        button.setForeground(linkColor != null ? linkColor : FALLBACK_LINK_COLOR);
        button.setToolTipText(link.uri().toString());
        button.getAccessibleContext().setAccessibleName(link.label());
        button.addActionListener(ignored -> openSettingsLink(link));
        return button;
    }

    /** Registers a package-private observer to intercept settings link activations during tests. */
    static void setTestSettingsLinkObserver(final Consumer<URI> observer) {
        testSettingsLinkObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the package-private test-only settings link observer. */
    static void clearTestSettingsLinkObserver() {
        testSettingsLinkObserver = null;
    }

    private void openSettingsLink(final dev.turboism.sdk.ui.settings.SettingsLink link) {
        final Consumer<URI> observer = testSettingsLinkObserver;
        if (observer != null) {
            try {
                observer.accept(link.uri());
            } catch (RuntimeException failure) {
                CoreDialogs.message(settingsDialog, text("common.turboism"), link.openFailureMessage());
            }
            return;
        }
        try {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                throw new IOException("desktop browsing is unavailable");
            }
            Desktop.getDesktop().browse(link.uri());
        } catch (IOException | RuntimeException failure) {
            CoreDialogs.message(settingsDialog, text("common.turboism"), link.openFailureMessage());
        }
    }

    private record ActiveSettingsAction(
            dev.turboism.sdk.ui.settings.SettingsActionHandle handle,
            JDialog dialog,
            javax.swing.Timer timer,
            AtomicBoolean finished) {}

    record BuiltinTab(String title, int index, JPanel panel) {}

    private record RenderedTab(String id, String title, int index, JPanel panel) {}

    record RenderedSettings(JTabbedPane tabs, java.util.function.BooleanSupplier save) {}

    JDialog createPluginsDialog() {
        final JDialog dialog = CoreDialogs.create(text("window.plugins.title"), 900, 560);
        dialog.setLayout(new BorderLayout(8, 8));
        pluginTableModel = new PluginTableModel(i18n);
        final JLabel pluginCount = new JLabel(" ");
        pluginCount.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        pluginTableModel.addTableModelListener(
                ignored -> pluginCount.setText(i18n.format("plugins.count", pluginTableModel.installedPluginCount())));
        final JPanel header = new JPanel(new BorderLayout(8, 0));
        header.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 8));
        // The filter field and the auto-update toggle live here: the footer button row grows with
        // the plugin actions, and a narrow window used to hide them behind those buttons.
        final JPanel headerRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        header.add(pluginCount, BorderLayout.WEST);
        header.add(headerRight, BorderLayout.EAST);
        dialog.add(header, BorderLayout.NORTH);
        pluginTable = new JTable(pluginTableModel);
        pluginTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        pluginSorter = new TableRowSorter<>(pluginTableModel);
        pluginTable.setRowSorter(pluginSorter);
        pluginTable.setToolTipText(text("plugins.details.hint"));
        pluginTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(final java.awt.event.MouseEvent event) {
                if (pluginDetailsDoubleClick(event)) {
                    final int row = pluginTable.rowAtPoint(event.getPoint());
                    if (row >= 0) {
                        pluginTable.setRowSelectionInterval(row, row);
                        showSelectedPluginDetails();
                    }
                }
            }
        });
        pluginTable
                .getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "plugin-details");
        pluginTable.getActionMap().put("plugin-details", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(final java.awt.event.ActionEvent event) {
                showSelectedPluginDetails();
            }
        });
        pluginStatus = new JLabel(text("plugins.restart-hint"));

        final JTextField filter = new JTextField(20);
        filter.setToolTipText(text("plugins.filter.tooltip"));
        filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(final javax.swing.event.DocumentEvent event) {
                filter();
            }

            @Override
            public void removeUpdate(final javax.swing.event.DocumentEvent event) {
                filter();
            }

            @Override
            public void changedUpdate(final javax.swing.event.DocumentEvent event) {
                filter();
            }

            private void filter() {
                final String value = filter.getText().trim();
                pluginSorter.setRowFilter(
                        value.isEmpty() ? null : RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(value)));
            }
        });

        final JCheckBox autoUpdate = createPluginAutoUpdateCheckBox();
        final JButton checkUpdates = new JButton(text("plugins.updates.check"));
        checkUpdates.setName("plugins.updates.check");
        checkUpdates.addActionListener(ignored -> checkPluginUpdatesFromDialog());
        final JButton openMarket = new JButton(text("plugins.market.open"));
        openMarket.setName("plugins.market.open");
        openMarket.addActionListener(ignored -> showPluginMarket());
        final JButton install = new JButton(text("plugins.install"));
        install.addActionListener(
                ignored -> plugins.requestInstall(result -> CoreDialogs.onEdt(() -> operationCompleted(result))));
        final JButton enable = new JButton(text("plugins.enable"));
        enable.addActionListener(ignored -> setSelectedEnabled(true));
        final JButton disable = new JButton(text("plugins.disable"));
        disable.addActionListener(ignored -> setSelectedEnabled(false));
        final JButton uninstall = new JButton(text("plugins.uninstall"));
        uninstall.addActionListener(ignored -> uninstallSelected());
        final JButton details = new JButton(text("plugins.details"));
        details.addActionListener(ignored -> showSelectedPluginDetails());
        final JButton refresh = new JButton(text("common.refresh"));
        refresh.addActionListener(ignored -> refreshPlugins());

        final JPanel filtering = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        filtering.add(new JLabel(text("plugins.filter")));
        filtering.add(filter);
        filtering.add(autoUpdate);
        headerRight.add(filtering);
        // Acquisition and per-selection actions sit on separate right-aligned rows so English
        // labels fit within the window width without clipping past the left edge.
        final JPanel acquire = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        acquire.add(checkUpdates);
        acquire.add(openMarket);
        acquire.add(install);
        final JPanel selection = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        selection.add(enable);
        selection.add(disable);
        selection.add(uninstall);
        selection.add(details);
        selection.add(refresh);
        final JPanel actions = new JPanel(new BorderLayout(0, 6));
        actions.add(acquire, BorderLayout.NORTH);
        actions.add(selection, BorderLayout.SOUTH);

        final JPanel bottom = new JPanel(new BorderLayout(8, 6));
        bottom.setBorder(BorderFactory.createEmptyBorder(4, 8, 8, 8));
        bottom.add(pluginStatus, BorderLayout.NORTH);
        bottom.add(actions, BorderLayout.SOUTH);
        dialog.add(new JScrollPane(pluginTable), BorderLayout.CENTER);
        dialog.add(bottom, BorderLayout.SOUTH);
        return dialog;
    }

    static boolean pluginDetailsDoubleClick(final java.awt.event.MouseEvent event) {
        return event != null && event.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(event);
    }

    private void showSelectedPluginDetails() {
        final CorePluginManagement.PluginInfo plugin = selectedPlugin();
        if (plugin == null || closed.get()) return;
        final long request = ++pluginDetailsRequest;
        pluginStatus.setText(text("plugins.details.loading"));
        try {
            pluginDetailsExecutor.execute(() -> {
                final CorePluginManagement.PluginDetails details;
                try {
                    details = plugins.details(plugin.id())
                            .orElseGet(() -> CorePluginManagement.PluginDetails.summary(plugin));
                } catch (RuntimeException failure) {
                    CoreDialogs.onEdt(() -> pluginDetailsFailed(request));
                    return;
                }
                CoreDialogs.onEdt(() -> showPluginDetails(request, details));
            });
        } catch (java.util.concurrent.RejectedExecutionException closedExecutor) {
            pluginDetailsFailed(request);
        }
    }

    private void showPluginDetails(final long request, final CorePluginManagement.PluginDetails details) {
        if (closed.get() || request != pluginDetailsRequest) return;
        pluginStatus.setText(text("plugins.restart-hint"));
        if (pluginDetailsDialog != null) pluginDetailsDialog.dispose();
        pluginDetailsDialog = createPluginDetailsDialog(details);
        CoreDialogs.show(pluginDetailsDialog);
    }

    private void pluginDetailsFailed(final long request) {
        if (!closed.get() && request == pluginDetailsRequest) {
            pluginStatus.setText(text("plugins.details.load-failed"));
        }
    }

    JDialog createPluginDetailsDialog(final CorePluginManagement.PluginDetails details) {
        ensureSwingUis();
        final CorePluginManagement.PluginInfo plugin = details.plugin();
        final JDialog dialog = CoreDialogs.create(i18n.format("window.plugin-details.title", plugin.name()), 760, 620);
        dialog.setLayout(new BorderLayout(8, 8));

        final JPanel metadata = form();
        int row = 0;
        row = detail(metadata, row, "plugins.details.name", plugin.name());
        row = detail(metadata, row, "plugins.details.id", plugin.id());
        row = detail(metadata, row, "plugins.details.version", plugin.version());
        row = detail(metadata, row, "plugins.details.description", plugin.description());
        row = detail(metadata, row, "plugins.details.state", plugin.effectiveState());
        row = detail(metadata, row, "plugins.details.desired", plugin.desiredState());
        row = detail(
                metadata,
                row,
                "plugins.details.pending",
                plugin.pendingOperation().orElse(text("common.none")));
        row = detail(metadata, row, "plugins.details.category", text("plugin.category." + plugin.category()));
        row = detail(
                metadata,
                row,
                "plugins.details.hot-reload",
                details.hotReload() ? text("market.hot-reload.supported") : text("market.hot-reload.restart-required"));
        row = detail(metadata, row, "plugins.details.tags", valueOrNone(String.join(", ", plugin.tags())));
        row = detail(metadata, row, "plugins.details.api", valueOrNone(details.turboismApi()));
        row = detail(metadata, row, "plugins.details.authors", valueOrNone(formatAuthors(details.authors())));
        row = detail(metadata, row, "plugins.details.license", valueOrNone(details.license()));
        row = detail(metadata, row, "plugins.details.website", details.website().orElse(text("common.none")));
        row = detail(
                metadata, row, "plugins.details.dependencies", valueOrNone(formatDependencies(details.dependencies())));
        row = detail(
                metadata, row, "plugins.details.permissions", valueOrNone(formatPermissions(details.permissions())));
        row = detail(
                metadata, row, "plugins.details.capabilities", valueOrNone(String.join(", ", details.capabilities())));
        row = detail(
                metadata,
                row,
                "plugins.details.requires-cubism",
                details.requiresCubism() ? text("common.yes") : text("common.no"));
        if (details.requiresCubism()) {
            final Optional<CorePluginManagement.CubismCompatibility> compatibility = details.cubismCompatibility();
            row = detail(
                    metadata,
                    row,
                    "plugins.details.cubism-supported",
                    compatibility
                            .map(value -> formatVersions(value.supportedVersions()))
                            .orElse(text("plugins.details.undeclared")));
            row = detail(
                    metadata,
                    row,
                    "plugins.details.cubism-full",
                    compatibility
                            .flatMap(CorePluginManagement.CubismCompatibility::fullFeatureVersions)
                            .map(this::formatVersions)
                            .orElse(text("plugins.details.undeclared")));
            row = detail(
                    metadata,
                    row,
                    "plugins.details.cubism-partial",
                    compatibility
                            .flatMap(value -> value.fullFeatureVersions()
                                    .map(full -> value.supportedVersions().stream()
                                            .filter(version -> !full.contains(version))
                                            .toList()))
                            .map(this::formatVersions)
                            .orElse(text("plugins.details.undeclared")));
        }
        row = detail(metadata, row, "plugins.details.ui", details.ui());
        row = detail(
                metadata, row, "plugins.details.entrypoints", valueOrNone(String.join("\n", details.entrypoints())));
        row = detail(metadata, row, "plugins.details.resources", valueOrNone(String.join("\n", details.resources())));
        row = detail(metadata, row, "plugins.details.i18n-base", valueOrNone(details.i18nBaseName()));
        row = detail(metadata, row, "plugins.details.locales", valueOrNone(String.join(", ", details.locales())));
        row = detail(
                metadata,
                row,
                "plugins.details.event-exports",
                valueOrNone(formatEventExports(details.eventExports())));
        detail(metadata, row, "plugins.details.event-imports", valueOrNone(formatEventImports(details.eventImports())));

        final JEditorPane readme = new JEditorPane(
                "text/html",
                details.readme()
                        .map(PluginReadmeRenderer::render)
                        .orElseGet(() -> PluginReadmeRenderer.render(text("plugins.details.readme-unavailable"))));
        readme.setEditable(false);
        readme.setCaretPosition(0);
        readme.addHyperlinkListener(event -> {
            if (event.getEventType() == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED
                    && event.getURL() != null) {
                openExternal(event.getURL().toString());
            }
        });

        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(text("plugins.details.metadata"), new JScrollPane(metadata));
        tabs.addTab(text("plugins.details.readme"), new JScrollPane(readme));

        final JButton website = new JButton(text("plugins.details.open-website"));
        website.setEnabled(details.website().isPresent());
        website.addActionListener(ignored -> details.website().ifPresent(this::openExternal));
        final JButton close = new JButton(text("common.close"));
        close.addActionListener(ignored -> dialog.setVisible(false));
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttons.add(website);
        buttons.add(close);

        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        return dialog;
    }

    private int detail(final JPanel panel, final int row, final String labelKey, final String value) {
        final JLabel content = new JLabel("<html>" + ShellHtml.escape(value).replace("\n", "<br>") + "</html>");
        add(panel, row, new JLabel(text(labelKey)), content);
        return row + 1;
    }

    private String formatVersions(final List<String> versions) {
        if (versions.isEmpty()) return text("common.none");
        final List<String> lines = new ArrayList<>();
        for (int start = 0; start < versions.size(); start += 5) {
            lines.add(String.join(", ", versions.subList(start, Math.min(start + 5, versions.size()))));
        }
        return String.join("\n", lines);
    }

    private String valueOrNone(final String value) {
        return value == null || value.isBlank() ? text("common.none") : value;
    }

    private static String formatAuthors(final List<CorePluginManagement.Author> authors) {
        return authors.stream()
                .map(author -> author.email()
                        .map(email -> author.name() + " <" + email + ">")
                        .orElse(author.name()))
                .collect(java.util.stream.Collectors.joining(", "));
    }

    private static String formatDependencies(final List<CorePluginManagement.Dependency> dependencies) {
        return dependencies.stream()
                .map(dependency -> {
                    final StringBuilder value = new StringBuilder(dependency.id());
                    if (!dependency.version().isBlank()) value.append(' ').append(dependency.version());
                    if (!dependency.type().isBlank())
                        value.append(" [").append(dependency.type()).append(']');
                    dependency
                            .reason()
                            .filter(reason -> !reason.isBlank())
                            .ifPresent(reason -> value.append(" — ").append(reason));
                    return value.toString();
                })
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String formatPermissions(final List<CorePluginManagement.Permission> permissions) {
        return permissions.stream()
                .map(permission -> {
                    final StringBuilder value = new StringBuilder(permission.id());
                    if (!permission.scope().isBlank())
                        value.append(" [").append(permission.scope()).append(']');
                    permission
                            .reason()
                            .filter(reason -> !reason.isBlank())
                            .ifPresent(reason -> value.append(" — ").append(reason));
                    return value.toString();
                })
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String formatEventExports(final List<CorePluginManagement.EventExport> exports) {
        return exports.stream()
                .map(exported -> exported.id() + " " + exported.contractVersion() + " [" + exported.eventType() + "]")
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String formatEventImports(final List<CorePluginManagement.EventImport> imports) {
        return imports.stream()
                .map(imported -> imported.providerId() + ":" + imported.eventId()
                        + " " + imported.contractVersion() + " [" + imported.eventType() + "]"
                        + (imported.required() ? " required" : " optional"))
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private void openExternal(final String value) {
        if (!openHttpLink(value)) {
            CoreDialogs.message(pluginDetailsDialog, text("common.turboism"), text("plugins.details.open-failed"));
        }
    }

    private JDialog createAboutDialog() {
        ensureSwingUis();
        final JDialog dialog = CoreDialogs.create(text("window.about.title"), 380, 278);
        dialog.setLayout(new BorderLayout(0, 8));

        final JEditorPane content = new JEditorPane("text/html", aboutHtml(i18n, frameworkDisplayVersion()));
        content.setEditable(false);
        content.setOpaque(true);
        content.setBackground(Color.WHITE);
        content.addHyperlinkListener(event -> {
            if (event.getEventType() == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED
                    && event.getURL() != null) {
                openAboutLink(event.getURL().toString());
            }
        });

        // Center the pane as a component; the fixed-width table inside the HTML
        // wraps the tagline and defines the pane's preferred size.
        final JPanel body = new JPanel(new GridBagLayout());
        body.setBackground(Color.WHITE);
        body.add(content, new GridBagConstraints());

        dialog.add(body, BorderLayout.CENTER);
        return dialog;
    }

    /**
     * Host sessions occasionally boot with a broken Swing look-and-feel (every
     * component reports "no ComponentUI class" and paints nothing). Register the
     * JDK Basic UIs for the components this dialog uses as a fallback so the
     * About dialog still renders when the host L&F is unhealthy.
     */
    private static void ensureSwingUis() {
        // MultiUIDefaults.putIfAbsent ignores the look-and-feel fallback table.
        // Resolve through get() before adding an application-wide override.
        final javax.swing.UIDefaults defaults = javax.swing.UIManager.getDefaults();
        if (defaults.get("EditorPaneUI") == null)
            defaults.put("EditorPaneUI", "javax.swing.plaf.basic.BasicEditorPaneUI");
        if (defaults.get("PanelUI") == null) defaults.put("PanelUI", "javax.swing.plaf.basic.BasicPanelUI");
        if (defaults.get("ButtonUI") == null) defaults.put("ButtonUI", "javax.swing.plaf.basic.BasicButtonUI");
        if (defaults.get("LabelUI") == null) defaults.put("LabelUI", "javax.swing.plaf.basic.BasicLabelUI");
        if (defaults.get("TabbedPaneUI") == null)
            defaults.put("TabbedPaneUI", "javax.swing.plaf.basic.BasicTabbedPaneUI");
        if (defaults.get("ScrollPaneUI") == null)
            defaults.put("ScrollPaneUI", "javax.swing.plaf.basic.BasicScrollPaneUI");
    }

    /**
     * The About body is intentionally minimal and centered in the window: the
     * product name, the framework version, the tagline, and the
     * license, EULA, and sponsor links. The product name links to the website and the
     * version links to the download page.
     */
    static String aboutHtml(final PluginLocalization i18n, final String version) {
        return "<html><head><meta charset=\"UTF-8\"><style>"
                + "body{margin:0;width:" + ABOUT_BODY_WIDTH + "px;"
                + "font-family:Inter,\"Segoe UI\",\"Microsoft YaHei\",sans-serif;"
                + "background:#ffffff;color:#1f2937;}"
                + ".name{font-size:22px;font-weight:bold;text-align:center;}"
                + ".version{margin-top:4px;font-size:13px;color:#6b7280;text-align:center;}"
                + ".tagline{margin-top:10px;font-size:11px;color:#6495ED;text-align:center;}"
                + ".links{margin-top:14px;font-size:12px;text-align:center;}"
                + "a{text-decoration:none;}"
                + ".name a{color:#1f2937;}"
                + ".version a{color:#6b7280;}"
                + ".tagline a{color:#6495ED;}"
                + ".links a{color:#155dfc;}"
                + "</style></head><body>"
                + "<table width=\"" + ABOUT_BODY_WIDTH + "\" cellpadding=\"0\" cellspacing=\"0\">"
                + "<tr><td align=\"center\">"
                + "<div class=\"name\"><a href=\"" + ABOUT_HOMEPAGE + "\">"
                + ShellHtml.escape(i18n.text("common.turboism")) + "</a></div>"
                + "<div class=\"version\"><a href=\"" + UPDATE_DOWNLOAD_PAGE + "\">"
                + ShellHtml.escape(version) + "</a></div>"
                + "<div class=\"tagline\"><a href=\"" + ABOUT_THANKS + "\">"
                + ShellHtml.escape(i18n.text("about.tagline")) + "</a></div>"
                + "<div class=\"links\"><a href=\"" + ABOUT_LICENSE + "\">"
                + ShellHtml.escape(i18n.text("about.license")) + "</a>" + ABOUT_LINK_SEPARATOR
                + "<a href=\"" + ABOUT_EULA + "\">"
                + ShellHtml.escape(i18n.text("about.eula")) + "</a>" + ABOUT_LINK_SEPARATOR
                + "<a href=\"" + ABOUT_SPONSOR + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_SPONSOR_LABEL_KEY)) + "</a></div>"
                + "</td></tr></table>"
                + "</body></html>";
    }

    private void openAboutLink(final String value) {
        if (!ABOUT_HOMEPAGE.equals(value)
                && !ABOUT_THANKS.equals(value)
                && !UPDATE_DOWNLOAD_PAGE.equals(value)
                && !ABOUT_LICENSE.equals(value)
                && !ABOUT_EULA.equals(value)
                && !ABOUT_SPONSOR.equals(value)) {
            return;
        }
        if (!openHttpLink(value)) {
            CoreDialogs.message(aboutDialog, text("common.turboism"), text("about.open-failed"));
        }
    }

    JCheckBox createPluginAutoUpdateCheckBox() {
        final PluginAutoUpdateControl control = pluginAutoUpdate();
        final JCheckBox checkBox =
                new JCheckBox(text("settings.plugins.automatic-updates"), control.automaticPluginUpdatesEnabled());
        checkBox.setName(CoreUpdateSettingsContribution.PLUGIN_UPDATES_CONTRIBUTION_ID);
        checkBox.setEnabled(control.autoUpdateAvailable());
        checkBox.addActionListener(ignored -> {
            final boolean selected = checkBox.isSelected();
            final CoreUpdateService.PreferenceSaveResult saved = control.saveAutomaticPluginUpdatesEnabled(selected);
            if (!saved.saved()) {
                checkBox.setSelected(!selected);
                CoreDialogs.message(pluginsDialog, text("common.turboism"), saved.message());
            }
        });
        return checkBox;
    }

    private PluginAutoUpdateControl pluginAutoUpdate() {
        return plugins instanceof PluginAutoUpdateControl control ? control : PluginAutoUpdateControl.unavailable();
    }

    private void checkPluginUpdatesFromDialog() {
        final PluginAutoUpdateControl control = pluginAutoUpdate();
        if (!control.autoUpdateAvailable()) {
            if (pluginStatus != null) {
                pluginStatus.setText(text("plugins.updates.unavailable"));
            }
            return;
        }
        if (pluginStatus != null) {
            pluginStatus.setText(text("plugins.updates.checking"));
        }
        control.checkForPluginUpdates()
                .whenComplete((snapshot, failure) -> CoreDialogs.onEdt(() -> {
                    if (closed.get()) return;
                    if (pluginStatus != null) {
                        if (failure != null || snapshot == null) {
                            pluginStatus.setText(text("plugins.updates.unavailable"));
                        } else {
                            pluginStatus.setText(
                                    switch (snapshot.status()) {
                                        case UPDATES_STAGED -> text("plugins.updates.hint.ready");
                                        case UP_TO_DATE -> text("plugins.updates.up-to-date");
                                        default -> text("plugins.updates.unavailable");
                                    });
                        }
                    }
                    refreshPlugins();
                }));
    }

    private void openPluginMarketFromDialog() {
        if (!openPluginMarketPage()) {
            CoreDialogs.message(pluginsDialog, text("common.turboism"), text("plugins.details.open-failed"));
        }
    }

    boolean openUpdateDownloadPage() {
        return openUpdateHttpLink(UPDATE_DOWNLOAD_PAGE);
    }

    boolean openPluginMarketPage() {
        return openUpdateHttpLink(PLUGIN_MARKET_PAGE);
    }

    /** Package-private test seam used only to observe the validated production download action. */
    static void setTestUpdateUrlObserver(final Consumer<String> observer) {
        testUpdateUrlObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the package-private test-only download observer. */
    static void clearTestUpdateUrlObserver() {
        testUpdateUrlObserver = null;
    }

    /**
     * Package-private test seam: replaces the update window with an observer.
     *
     * <p>The real window is a modal Swing dialog, so a test that only needs to know the window was
     * requested records the request instead of building it.</p>
     */
    static void setTestUpdatesWindowObserver(final Runnable observer) {
        testUpdatesWindowObserver = Objects.requireNonNull(observer, "observer");
    }

    /** Clears the package-private test-only update window observer. */
    static void clearTestUpdatesWindowObserver() {
        testUpdatesWindowObserver = null;
    }

    private static boolean openUpdateHttpLink(final String value) {
        if (!UPDATE_DOWNLOAD_PAGE.equals(value) && !PLUGIN_MARKET_PAGE.equals(value)) return false;
        final Consumer<String> observer = testUpdateUrlObserver;
        if (observer != null) {
            try {
                observer.accept(value);
                return true;
            } catch (RuntimeException failure) {
                return false;
            }
        }
        return openHttpLink(value);
    }

    static boolean httpLinkAllowed(final String value) {
        return HttpLinks.isAllowed(value);
    }

    static boolean openHttpLink(final String value) {
        try {
            if (!httpLinkAllowed(value)
                    || !Desktop.isDesktopSupported()
                    || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                return false;
            }
            Desktop.getDesktop().browse(URI.create(value));
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    static String frameworkDisplayVersion() {
        return packagedVersionProperty("displayVersion", frameworkVersion());
    }

    private static String packagedVersionProperty(final String key, final String fallback) {
        try (java.io.InputStream stream =
                CoreWindows.class.getResourceAsStream("/META-INF/turboism/framework-version.properties")) {
            if (stream == null) return fallback;
            final java.util.Properties properties = new java.util.Properties();
            properties.load(stream);
            return properties.getProperty(key, fallback);
        } catch (java.io.IOException unavailable) {
            return fallback;
        }
    }

    static String frameworkVersion() {
        try (java.io.InputStream stream =
                CoreWindows.class.getResourceAsStream("/META-INF/turboism/framework-version.properties")) {
            if (stream == null) return "unknown";
            final java.util.Properties properties = new java.util.Properties();
            properties.load(stream);
            return properties.getProperty("version", "unknown");
        } catch (java.io.IOException unavailable) {
            return "unknown";
        }
    }

    private void setSelectedEnabled(final boolean enabled) {
        final CorePluginManagement.PluginInfo plugin = selectedPlugin();
        if (plugin == null || plugin.core()) return;
        operationCompleted(plugins.setEnabled(plugin.id(), enabled));
    }

    private void uninstallSelected() {
        final CorePluginManagement.PluginInfo plugin = selectedPlugin();
        if (plugin == null || plugin.core()) return;
        if (CoreDialogs.confirm(
                pluginsDialog, text("plugins.uninstall"), i18n.format("plugins.uninstall.confirm", plugin.name())))
            operationCompleted(plugins.uninstall(plugin.id()));
    }

    private CorePluginManagement.PluginInfo selectedPlugin() {
        final int row = pluginTable.getSelectedRow();
        return row < 0 ? null : pluginTableModel.plugin(pluginTable.convertRowIndexToModel(row));
    }

    private void operationCompleted(final CorePluginManagement.OperationResult result) {
        pluginStatus.setText(result.message());
        refreshPlugins();
    }

    private void refreshPlugins() {
        // plugins() enumerates the plugins directory and parses every JAR manifest —
        // far too slow for the EDT. Discover on the executor, land on the EDT, and drop
        // stale results the same way plugin details requests do.
        final long request = ++pluginRefreshRequest;
        try {
            pluginDetailsExecutor.execute(() -> {
                final java.util.List<CorePluginManagement.PluginInfo> installed;
                try {
                    installed = plugins.plugins();
                } catch (RuntimeException failure) {
                    CoreDialogs.onEdt(() -> pluginRefreshFailed(request));
                    return;
                }
                CoreDialogs.onEdt(() -> {
                    if (closed.get() || request != pluginRefreshRequest || pluginTableModel == null) {
                        return;
                    }
                    pluginTableModel.setPlugins(installed);
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            // The window is closing; the refresh result would be discarded anyway.
        }
    }

    private void pluginRefreshFailed(final long request) {
        if (!closed.get() && request == pluginRefreshRequest && pluginStatus != null) {
            pluginStatus.setText(text("plugins.operation-failed"));
        }
    }

    private JPanel form() {
        final JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        return panel;
    }

    private static int nextRow(final JPanel panel) {
        if (!(panel.getLayout() instanceof GridBagLayout layout)) return panel.getComponentCount();
        int row = 0;
        for (java.awt.Component component : panel.getComponents()) {
            row = Math.max(row, layout.getConstraints(component).gridy + 1);
        }
        return row;
    }

    private static void addSection(final JPanel panel, final int row, final JPanel section) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.gridx = 0;
        constraints.gridwidth = 2;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.insets = new Insets(6, 6, 6, 6);
        panel.add(section, constraints);
    }

    private static void add(
            final JPanel panel, final int row, final java.awt.Component left, final java.awt.Component right) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridy = row;
        constraints.insets = new Insets(6, 6, 6, 6);
        constraints.anchor = GridBagConstraints.WEST;
        constraints.gridx = 0;
        constraints.weightx = 0;
        panel.add(left, constraints);
        constraints.gridx = 1;
        constraints.weightx = 1;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        panel.add(right, constraints);
    }

    private static void finishForm(final JPanel panel) {
        if (!(panel.getLayout() instanceof GridBagLayout layout)) return;
        int row = 0;
        for (java.awt.Component component : panel.getComponents()) {
            row = Math.max(row, layout.getConstraints(component).gridy + 1);
        }
        final GridBagConstraints filler = new GridBagConstraints();
        filler.gridx = 0;
        filler.gridy = row;
        filler.gridwidth = 2;
        filler.weightx = 1;
        filler.weighty = 1;
        filler.fill = GridBagConstraints.BOTH;
        filler.anchor = GridBagConstraints.NORTHWEST;
        panel.add(javax.swing.Box.createGlue(), filler);
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    static final class PluginTableModel extends AbstractTableModel {
        private final PluginLocalization i18n;
        private List<CorePluginManagement.PluginInfo> rows = List.of();
        private final String[] columns;

        PluginTableModel(final PluginLocalization i18n) {
            this.i18n = i18n;
            columns = new String[] {
                i18n.text("plugins.column.name"), i18n.text("plugins.column.id"), i18n.text("plugins.column.author"),
                i18n.text("plugins.column.version"), i18n.text("plugins.column.state"),
                        i18n.text("plugins.column.desired"),
                i18n.text("plugins.column.pending"), i18n.text("plugins.column.category"),
                        i18n.text("plugins.column.tags")
            };
        }

        void setPlugins(final List<CorePluginManagement.PluginInfo> values) {
            rows = List.copyOf(values);
            fireTableDataChanged();
        }

        long installedPluginCount() {
            return rows.stream().filter(plugin -> !plugin.core()).count();
        }

        CorePluginManagement.PluginInfo plugin(final int row) {
            return rows.get(row);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(final int row, final int column) {
            final CorePluginManagement.PluginInfo plugin = rows.get(row);
            return switch (column) {
                case 0 -> plugin.name() + (plugin.core() ? " (" + i18n.text("plugins.core") + ")" : "");
                case 1 -> plugin.id();
                case 2 ->
                    plugin.authors().stream()
                            .map(CorePluginManagement.Author::name)
                            .collect(java.util.stream.Collectors.joining(", "));
                case 3 -> plugin.version();
                case 4 -> plugin.effectiveState();
                case 5 -> plugin.desiredState();
                case 6 -> plugin.pendingOperation().orElse("");
                case 7 -> i18n.text("plugin.category." + plugin.category());
                default -> String.join(", ", plugin.tags());
            };
        }
    }

    private record PendingSection(
            String noteId, String title, JPanel content, List<PerformanceToggleCoordinator.ToggleEntry> toggles) {}
}
