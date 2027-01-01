package dev.turboism.shell.settings;

import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.internal.TurboismEndpoints;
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
import dev.turboism.shell.shared.ActionFeedback;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.ShellThemeTokens;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.ui.settings.SettingsContributionStore;
import java.awt.BorderLayout;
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
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;

/** Owns the framework settings dialog and keybindings window. */
public final class SettingsWindows {

    /** I18n key for the New User Guide menu label. */
    public static final String NEW_USER_GUIDE_LABEL_KEY = "settings.new-user-guide";

    static final String SEARCH_FIELD_NAME = SettingsSearchBar.SEARCH_FIELD_NAME;
    static final String SEARCH_COUNT_LABEL_NAME = SettingsSearchBar.SEARCH_COUNT_LABEL_NAME;
    static final String SEARCH_PREV_BUTTON_NAME = SettingsSearchBar.SEARCH_PREV_BUTTON_NAME;
    static final String SEARCH_NEXT_BUTTON_NAME = SettingsSearchBar.SEARCH_NEXT_BUTTON_NAME;
    static final String SEARCH_CLEAR_BUTTON_NAME = SettingsSearchBar.SEARCH_CLEAR_BUTTON_NAME;

    private static final int SETTINGS_DIALOG_WIDTH = 780;
    private static final int SETTINGS_DIALOG_HEIGHT = 560;
    private static final int RUNTIME_TAB_INDEX = 100;
    private static final int PERFORMANCE_TAB_INDEX = 200;
    private static final int STARTUP_TAB_INDEX = 300;
    private static final int MAINTENANCE_TAB_INDEX = 400;
    private static final int STARTUP_CHANNEL_ROW = 0;

    private static final String RUNTIME_TAB_ID = "runtime";
    private static final String PERFORMANCE_TAB_ID = "performance";
    private static final String STARTUP_TAB_ID = "startup";
    private static final String MAINTENANCE_TAB_ID = "maintenance";
    private static final String PERFORMANCE_SECTION_PREFIX = "performance.section.";
    private static final String LEGACY_SECTION_NOTE_ID =
            PERFORMANCE_SECTION_PREFIX + OptimizationCatalog.SECTION_LEGACY;
    private static final String WINDOW_SETTINGS_TITLE_KEY = "window.settings.title";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String SETTINGS_SAVED_KEY = "settings.saved";
    private static final String SETTINGS_SAVED_IMMEDIATE_KEY = "settings.saved.immediate";
    private static final String SETTINGS_SAVE_FAILED_KEY = "settings.save-failed";
    private static final String SETTINGS_VALIDATION_FAILED_KEY = "plugin-settings.validation-failed";
    private static final String SETTINGS_LOCALE_AUTO_KEY = "settings.locale.auto";
    private static final String SETTINGS_USE_TEXT_ICON_KEY = "settings.use-text-icon";
    private static final String SETTINGS_TAB_RUNTIME_KEY = "settings.tab.runtime";
    private static final String SETTINGS_TAB_PERFORMANCE_KEY = "settings.tab.performance";
    private static final String SETTINGS_TAB_STARTUP_KEY = "settings.tab.startup";
    private static final String SETTINGS_TAB_MAINTENANCE_KEY = "settings.tab.maintenance";
    static final String OPEN_HOME_LABEL_KEY = "settings.open-home";
    static final String EXPORT_PROFILE_LABEL_KEY = ProfileTransferController.EXPORT_PROFILE_LABEL_KEY;
    static final String IMPORT_PROFILE_LABEL_KEY = ProfileTransferController.IMPORT_PROFILE_LABEL_KEY;
    private static final String PROFILE_TRANSFER_THREAD_NAME = "turboism-profile-transfer";
    private static final String SETTINGS_OPEN_HOME_FAILED_KEY = "settings.open-home-failed";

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
    private final Runnable openKeybindings;
    private final java.util.function.BiConsumer<String, String> openKeybindingsTarget;
    private final SettingsControlRenderer controlRenderer;
    private final ExecutorService profileTransferExecutor =
            RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(PROFILE_TRANSFER_THREAD_NAME));
    private final ProfileTransferController profileTransfer;
    private JButton exportProfileButton;
    private JButton importProfileButton;

    /**
     * Creates a new {@link SettingsWindows} instance.
     *
     * @param windowHost the window host
     * @param i18n the i18n
     * @param settings the settings
     * @param settingsContributions the settings contributions
     * @param plugins the plugins
     * @param keybindings the keybindings
     * @param openGuide the open guide
     */
    public SettingsWindows(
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
                () -> ShellWindowHost.openHttpLink(TurboismEndpoints.PLUGIN_MARKET_URL));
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
                () -> ShellWindowHost.openHttpLink(TurboismEndpoints.PLUGIN_MARKET_URL));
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
                onProfileImported,
                () -> {},
                (rowId, query) -> {});
    }

    /**
     * Creates the framework settings window family with cross-domain callbacks.
     *
     * @param windowHost the window host
     * @param i18n the i18n
     * @param settings the settings
     * @param settingsContributions the settings contributions
     * @param plugins the plugins
     * @param keybindings the keybindings
     * @param openGuide the open guide
     * @param homeDirectory the home directory
     * @param openPluginMarket the open plugin market
     * @param onProfileImported the on profile imported
     * @param openKeybindings the open keybindings
     * @param openKeybindingsTarget the open keybindings target
     */
    public SettingsWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeSettingsService settings,
            final SettingsContributionSource settingsContributions,
            final CorePluginManagement plugins,
            final KeybindingService keybindings,
            final Runnable openGuide,
            final Optional<java.nio.file.Path> homeDirectory,
            final Runnable openPluginMarket,
            final Consumer<Boolean> onProfileImported,
            final Runnable openKeybindings,
            final java.util.function.BiConsumer<String, String> openKeybindingsTarget) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.settingsContributions = Objects.requireNonNull(settingsContributions, "settingsContributions");
        this.plugins = Objects.requireNonNull(plugins, "plugins");
        this.openGuide = Objects.requireNonNull(openGuide, "openGuide");
        this.homeDirectory = Objects.requireNonNull(homeDirectory, "homeDirectory");
        this.onProfileImported = Objects.requireNonNull(onProfileImported, "onProfileImported");
        this.openKeybindings = openKeybindings != null ? openKeybindings : () -> {};
        this.openKeybindingsTarget = openKeybindingsTarget != null ? openKeybindingsTarget : (rowId, query) -> {};
        this.settingsSlot = windowHost.dialogSlot();
        Objects.requireNonNull(keybindings, "keybindings");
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

    /**
     * Exposes the control renderer so plugin settings pages reuse identical control semantics.
     *
     * @return the result
     */
    public PluginSettingsWindow.ControlRenderer controlRenderer() {
        return controlRenderer;
    }

    /** Opens or focuses the framework settings dialog on the EDT without discarding unsaved edits. */
    public void showSettings() {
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
    public void showKeybindings() {
        openKeybindings.run();
    }

    /**
     * Opens or focuses the keybindings window targeting {@code rowId} or {@code fallbackQuery}.
     *
     * @param rowId the row id
     * @param fallbackQuery the fallback query
     */
    public void showKeybindings(final String rowId, final String fallbackQuery) {
        openKeybindingsTarget.accept(rowId, fallbackQuery);
    }

    /**
     * Creates settings dialog.
     *
     * @return the result
     */
    public JDialog createSettingsDialog() {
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
        final SettingsFooterPanel.ResetPageConfig resetPage = new SettingsFooterPanel.ResetPageConfig(
                rendered.activeTabTitle(),
                () -> {
                    if (rendered.canResetActiveTab().getAsBoolean()) {
                        return SettingsFooterPanel.ResetPageState.RESETTABLE;
                    }
                    return rendered.hasDefaultInActiveTab().getAsBoolean()
                            ? SettingsFooterPanel.ResetPageState.ALREADY_DEFAULT
                            : SettingsFooterPanel.ResetPageState.NO_DEFAULTS;
                },
                () -> {
                    rendered.resetActiveTab().run();
                    refreshDirty[0].run();
                });
        final SettingsFooterPanel footer =
                new SettingsFooterPanel(dialog, i18n, feedback, applySave, okSave, dismiss, guardedClose, resetPage);
        refreshDirty[0] = () -> footer.setDirty(rendered.isDirty().getAsBoolean());
        tabs.addChangeListener(ignored -> footer.refreshResetState());
        refreshDirty[0].run();
        final JPanel searchBar = SettingsSearchBar.create(
                i18n, tabs, rendered.searchEntries(), guardedClose, SettingsWindows::searchHighlightColors);
        dialog.add(searchBar, BorderLayout.NORTH);
        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(footer, BorderLayout.SOUTH);
        return dialog;
    }

    private static SettingsSearchSupport.HighlightColors searchHighlightColors(final JComponent component) {
        final ShellThemeTokens.BadgeColors badge =
                ShellThemeTokens.segmentActiveBadge(ShellThemeTokens.isDark(component));
        return new SettingsSearchSupport.HighlightColors(badge.background(), badge.border());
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
        final SettingsResetControls.FormRowAdder rowAdder = (panel, row, label, input, trailingAction) -> {
            if (trailingAction != null) {
                ShellWindowHost.addFormRow(panel, row, label, input, trailingAction);
            } else {
                ShellWindowHost.addFormRow(panel, row, label, input);
            }
        };
        final SettingsBuiltinTabs.BuiltinForms builtinForms = SettingsBuiltinTabs.buildRuntimeAndStartupForms(
                i18n,
                value,
                createUseTextIconCheckBox(value),
                code -> localeDisplayLabel(i18n, code),
                ShellWindowHost::createFormPanel,
                rowAdder,
                controlRenderer::setControlTooltip,
                notifyDirty);

        final Map<String, BuiltinTab> builtins = new LinkedHashMap<>();
        builtins.put(
                RUNTIME_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_RUNTIME_KEY),
                        RUNTIME_TAB_INDEX,
                        builtinForms.runtimePanel(),
                        builtinForms.runtimeResets(),
                        builtinForms.runtimeSearch()));
        builtins.put(
                PERFORMANCE_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_PERFORMANCE_KEY), PERFORMANCE_TAB_INDEX, ShellWindowHost.createFormPanel()));
        builtins.put(
                STARTUP_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_STARTUP_KEY),
                        STARTUP_TAB_INDEX,
                        builtinForms.startupPanel(),
                        builtinForms.startupResets(),
                        builtinForms.startupSearch()));

        final SettingsBuiltinTabs.MaintenancePanel maintenance = SettingsBuiltinTabs.buildMaintenancePanel(
                i18n,
                controlRenderer::setControlTooltip,
                NEW_USER_GUIDE_LABEL_KEY,
                OPEN_HOME_LABEL_KEY,
                EXPORT_PROFILE_LABEL_KEY,
                IMPORT_PROFILE_LABEL_KEY,
                profileTransfer.isTransferInProgress(),
                () -> CoreDialogs.message(
                        owner,
                        text(COMMON_TURBOISM_KEY),
                        settings.cleanEmptyDocks().message()),
                openGuide,
                () -> CoreDialogs.openDirectory(
                        owner,
                        text(COMMON_TURBOISM_KEY),
                        homeDirectory.orElse(null),
                        text(SETTINGS_OPEN_HOME_FAILED_KEY)),
                () -> profileTransfer.exportProfileInteractive(owner),
                () -> profileTransfer.importProfileInteractive(owner));
        this.exportProfileButton = maintenance.exportProfileButton();
        this.importProfileButton = maintenance.importProfileButton();
        builtins.put(
                MAINTENANCE_TAB_ID,
                new BuiltinTab(
                        text(SETTINGS_TAB_MAINTENANCE_KEY),
                        MAINTENANCE_TAB_INDEX,
                        maintenance.panel(),
                        List.of(),
                        maintenance.searchEntries()));

        final RenderedSettings rendered = renderSettings(owner, builtins, notifyDirty);
        final RuntimeSettings[] lastSaved = {value};
        final Supplier<RuntimeSettings> currentRuntime = builtinForms.currentRuntime();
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
                rendered.tabs(),
                () -> saveOutcome.get() != SaveOutcome.REJECTED,
                saveOutcome,
                isDirty,
                rendered.canResetActiveTab(),
                rendered.hasDefaultInActiveTab(),
                rendered.resetActiveTab(),
                rendered.activeTabTitle(),
                rendered.searchEntries());
    }

    /**
     * Creates use text icon check box.
     *
     * @param value the value
     * @return the result
     */
    public JCheckBox createUseTextIconCheckBox(final RuntimeSettings value) {
        return new JCheckBox(text(SETTINGS_USE_TEXT_ICON_KEY), value.useTextIcon());
    }

    /**
     * Handles settings from controls.
     *
     * @param safeMode the safe mode
     * @param logLevel the log level
     * @param maxLogStorageMiB the max log storage mi b
     * @param skipStartupUpdateCheck the skip startup update check
     * @param skipStartupSplash the skip startup splash
     * @param skipStartupInformation the skip startup information
     * @param separateExportSaveDirectory the separate export save directory
     * @param locale the locale
     * @param useTextIcon the use text icon
     * @return the result
     */
    public static RuntimeSettings settingsFromControls(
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

    /**
     * Handles settings from controls.
     *
     * @param safeMode the safe mode
     * @param logLevel the log level
     * @param maxLogStorageMiB the max log storage mi b
     * @param skipStartupUpdateCheck the skip startup update check
     * @param skipStartupSplash the skip startup splash
     * @param skipStartupInformation the skip startup information
     * @param separateExportSaveDirectory the separate export save directory
     * @param locale the locale
     * @param useTextIcon the use text icon
     * @param writeConfigToProjectFile the write config to project file
     * @param useStandaloneFormat the use standalone format
     * @return the result
     */
    public static RuntimeSettings settingsFromControls(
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

    /**
     * Handles save and close.
     *
     * @param save the save
     * @param close the close
     */
    public static void saveAndClose(final BooleanSupplier save, final Runnable close) {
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
                    entry.getValue().panel(),
                    new ArrayList<>(entry.getValue().resets()),
                    new ArrayList<>(entry.getValue().searchEntries())));
        }
        final List<PluginSettingsViewSupport.ContributedSaver> saves = new ArrayList<>();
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
                                ShellWindowHost.createFormPanel(),
                                new ArrayList<>(),
                                new ArrayList<>());
                        renderedTabs.add(created);
                        return created;
                    });
            final PerformanceToggleCoordinator toggleCoordinator = new PerformanceToggleCoordinator(notifyDirty);
            final JPanel outer = rendered.panel();
            JPanel content = outer;
            PluginSettingsViewSupport.PendingSettingsSection activeSection = null;
            PluginSettingsViewSupport.ContributedSaver cubismJvmSave = null;
            final boolean tabRequiresRestart = PERFORMANCE_TAB_ID.equals(tab.id());
            int row = ShellWindowHost.nextFormRow(outer);
            for (SettingsSnapshot.Entry entry : tab.contributions()) {
                final SettingsControl control = entry.contribution().control();
                if (STARTUP_TAB_ID.equals(tab.id())
                        && CoreUpdateSettingsContribution.CHANNEL_CONTRIBUTION_ID.equals(control.id())) {
                    final int beforeCount = outer.getComponentCount();
                    final SettingsControlRenderer.ControlSaver save = controlRenderer.renderControlWithStatus(
                            owner, outer, STARTUP_CHANNEL_ROW, control, null, null, notifyDirty);
                    saves.add(new PluginSettingsViewSupport.ContributedSaver(tab.id(), save, false));
                    rendered.resets().add(PluginSettingsViewSupport.resetHandleFromSaver(save));
                    final List<JComponent> added = SettingsSearchBar.captureAddedComponents(outer, beforeCount);
                    rendered.searchEntries()
                            .add(new SettingsSearchBar.PendingSearchEntry(
                                    null,
                                    null,
                                    control.id(),
                                    control.label(),
                                    SettingsSearchBar.extractOptionLabels(control),
                                    SettingsSearchBar.collectTooltips(added),
                                    added));
                } else if (control instanceof SettingsControl.Note note
                        && note.id().startsWith(PERFORMANCE_SECTION_PREFIX)) {
                    PluginSettingsViewSupport.flushSettingsSection(
                            outer,
                            activeSection,
                            toggleCoordinator,
                            rendered.searchEntries(),
                            controlRenderer,
                            i18n.locale(),
                            LEGACY_SECTION_NOTE_ID);
                    activeSection = new PluginSettingsViewSupport.PendingSettingsSection(
                            note.id(),
                            note.label(),
                            ShellWindowHost.createFormPanel(),
                            new ArrayList<>(),
                            new ArrayList<>());
                    content = activeSection.content();
                    row = 0;
                } else {
                    final int beforeCount = content.getComponentCount();
                    final SettingsControlRenderer.ControlSaver save = controlRenderer.renderControlWithStatus(
                            owner,
                            content,
                            row++,
                            control,
                            toggleCoordinator,
                            activeSection != null ? activeSection.toggles() : null,
                            notifyDirty);
                    final PluginSettingsViewSupport.ContributedSaver contributed =
                            new PluginSettingsViewSupport.ContributedSaver(tab.id(), save, tabRequiresRestart);
                    if (CubismJvmSettingsContribution.CONTRIBUTION_ID.equals(control.id())) {
                        cubismJvmSave = contributed;
                    } else {
                        saves.add(contributed);
                    }
                    rendered.resets().add(PluginSettingsViewSupport.resetHandleFromSaver(save));
                    final List<JComponent> added = SettingsSearchBar.captureAddedComponents(content, beforeCount);
                    final SettingsSearchBar.PendingSearchEntry searchItem = new SettingsSearchBar.PendingSearchEntry(
                            activeSection != null ? activeSection.title() : null,
                            null,
                            control.id(),
                            control.label(),
                            SettingsSearchBar.extractOptionLabels(control),
                            SettingsSearchBar.collectTooltips(added),
                            added);
                    if (activeSection != null) {
                        activeSection.searchItems().add(searchItem);
                    } else {
                        rendered.searchEntries().add(searchItem);
                    }
                }
            }
            // Persist the JVM choice after the custom GraalVM path so validation reads the updated path.
            if (cubismJvmSave != null) {
                saves.add(cubismJvmSave);
            }
            PluginSettingsViewSupport.flushSettingsSection(
                    outer,
                    activeSection,
                    toggleCoordinator,
                    rendered.searchEntries(),
                    controlRenderer,
                    i18n.locale(),
                    LEGACY_SECTION_NOTE_ID);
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
                            final int beforeCount = startupTab.panel().getComponentCount();
                            final SettingsControl pluginUpdatesControl =
                                    CoreUpdateSettingsContribution.createPluginUpdates(i18n, pluginUpdates)
                                            .control();
                            final SettingsControlRenderer.ControlSaver save = controlRenderer.renderControlWithStatus(
                                    owner, startupTab.panel(), row, pluginUpdatesControl, null, null, notifyDirty);
                            saves.add(new PluginSettingsViewSupport.ContributedSaver(STARTUP_TAB_ID, save, false));
                            startupTab.resets().add(PluginSettingsViewSupport.resetHandleFromSaver(save));
                            final List<JComponent> added =
                                    SettingsSearchBar.captureAddedComponents(startupTab.panel(), beforeCount);
                            startupTab
                                    .searchEntries()
                                    .add(new SettingsSearchBar.PendingSearchEntry(
                                            null,
                                            null,
                                            pluginUpdatesControl.id(),
                                            pluginUpdatesControl.label(),
                                            List.of(),
                                            SettingsSearchBar.collectTooltips(added),
                                            added));
                        });
            }
        }
        renderedTabs.sort(Comparator.comparingInt(RenderedTab::index).thenComparing(RenderedTab::id));
        final JTabbedPane tabs = new JTabbedPane();
        tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        final Map<String, Integer> tabIndices = new LinkedHashMap<>();
        final List<List<SettingsResetControls.ResetHandle>> resetsByTabIndex = new ArrayList<>();
        final List<SettingsSearchBar.SearchEntry> allSearchEntries = new ArrayList<>();
        for (RenderedTab tab : renderedTabs) {
            ShellWindowHost.finishForm(tab.panel());
            tab.panel().getAccessibleContext().setAccessibleName(tab.title());
            final int tabIndex = tabs.getTabCount();
            tabIndices.put(tab.id(), tabIndex);
            resetsByTabIndex.add(List.copyOf(tab.resets()));
            for (SettingsSearchBar.PendingSearchEntry pending : tab.searchEntries()) {
                allSearchEntries.add(new SettingsSearchBar.SearchEntry(
                        tabIndex,
                        tab.title(),
                        pending.sectionTitle(),
                        pending.sectionPanel(),
                        pending.controlId(),
                        pending.label(),
                        pending.optionLabels(),
                        pending.tooltips(),
                        pending.components()));
            }
            tabs.addTab(tab.title(), new SettingsPageScrollPane(tab.panel()));
        }
        final Supplier<SaveOutcome> saveOutcome = () -> PluginSettingsViewSupport.executeSaves(saves, tabs, tabIndices);
        final BooleanSupplier isDirty = () -> {
            for (PluginSettingsViewSupport.ContributedSaver save : saves) {
                if (save.saver().isDirty()) {
                    return true;
                }
            }
            return false;
        };
        final BooleanSupplier canResetActiveTab = () -> SettingsResetControls.canResetActiveTab(tabs, resetsByTabIndex);
        final BooleanSupplier hasDefaultInActiveTab =
                () -> SettingsResetControls.hasDefaultInActiveTab(tabs, resetsByTabIndex);
        final Runnable resetActiveTab = () -> SettingsResetControls.resetActiveTab(tabs, resetsByTabIndex);
        final Supplier<String> activeTabTitle = () -> {
            final int selected = tabs.getSelectedIndex();
            return selected >= 0 && selected < tabs.getTabCount() ? tabs.getTitleAt(selected) : "";
        };
        return new RenderedSettings(
                tabs,
                () -> saveOutcome.get() != SaveOutcome.REJECTED,
                saveOutcome,
                isDirty,
                canResetActiveTab,
                hasDefaultInActiveTab,
                resetActiveTab,
                activeTabTitle,
                List.copyOf(allSearchEntries));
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

    record BuiltinTab(
            String title,
            int index,
            JPanel panel,
            List<SettingsResetControls.ResetHandle> resets,
            List<SettingsSearchBar.PendingSearchEntry> searchEntries) {
        BuiltinTab(final String title, final int index, final JPanel panel) {
            this(title, index, panel, List.of(), List.of());
        }
    }

    private record RenderedTab(
            String id,
            String title,
            int index,
            JPanel panel,
            List<SettingsResetControls.ResetHandle> resets,
            List<SettingsSearchBar.PendingSearchEntry> searchEntries) {}

    record RenderedSettings(
            JTabbedPane tabs,
            BooleanSupplier save,
            Supplier<SaveOutcome> saveOutcome,
            BooleanSupplier isDirty,
            BooleanSupplier canResetActiveTab,
            BooleanSupplier hasDefaultInActiveTab,
            Runnable resetActiveTab,
            Supplier<String> activeTabTitle,
            List<SettingsSearchBar.SearchEntry> searchEntries) {
        RenderedSettings(final JTabbedPane tabs, final BooleanSupplier save, final Supplier<SaveOutcome> saveOutcome) {
            this(tabs, save, saveOutcome, () -> false);
        }

        RenderedSettings(
                final JTabbedPane tabs,
                final BooleanSupplier save,
                final Supplier<SaveOutcome> saveOutcome,
                final BooleanSupplier isDirty) {
            this(tabs, save, saveOutcome, isDirty, () -> false, () -> false, () -> {}, () -> "", List.of());
        }
    }
}
