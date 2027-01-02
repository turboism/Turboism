package dev.turboism.shell;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.internal.core.ShellHandle;
import dev.turboism.internal.core.ShellServices;
import dev.turboism.pluginmanagement.PluginAutoUpdateControl;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.CanvasHintNotification;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import dev.turboism.shell.keybindings.KeybindingsWindow;
import dev.turboism.shell.management.PluginManagementWindows;
import dev.turboism.shell.market.PluginMarketWindow;
import dev.turboism.shell.service.CoreShellSupport;
import dev.turboism.shell.service.MainToolbarHomeEntryService;
import dev.turboism.shell.settings.CoreUpdateSettingsContribution;
import dev.turboism.shell.settings.CubismJvmSettingsContribution;
import dev.turboism.shell.settings.OptimizationSettingsContribution;
import dev.turboism.shell.settings.PluginSettingsWindow;
import dev.turboism.shell.settings.SaveDirectoryHistoryProvider;
import dev.turboism.shell.settings.SettingsWindows;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.ShellWindowHost;
import dev.turboism.shell.updates.UpdateWindows;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The framework's own shell: the built-in Turboism menu, main-toolbar home entry, embedded
 * panel, settings, logs, About, plugin management, and update hints. It is runtime-owned
 * framework code, not a plugin; the plugin-facing {@link PluginContext} service bundle is
 * assembled for it by the runtime so the shell keeps consuming the same contribution
 * surfaces plugins use.
 */
public final class CoreShell implements ShellHandle {

    private PluginContext context;
    private PluginLogger logger;
    private MainToolbarHomeEntryService homeEntryService;
    private final ShellServices services;
    private CorePluginManagement plugins;
    private dev.turboism.sdk.runtime.RuntimeSettings settings;
    private Registration panelRegistration;
    private dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory;
    private dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService.Registration historyProviderRegistration;
    private ShellWindowHost windowHost;
    private InfoWindows infoWindows;
    private UpdateWindows updateWindows;
    private KeybindingsWindow keybindingsWindow;
    private SettingsWindows settingsWindows;
    private PluginManagementWindows pluginWindows;
    private PluginSettingsWindow pluginSettingsWindow;
    private PluginMarketWindow pluginMarketWindow;
    private ExecutorService pluginOperationExecutor;
    private volatile boolean closed;
    private final AtomicLong updateUiGeneration = new AtomicLong();
    private final AtomicLong pluginUpdateUiGeneration = new AtomicLong();
    /** Keyed hint id: re-issuing the same key refreshes the native hint instead of stacking one. */
    private static final String UPDATE_HINT_ID = "turboism-update-available";

    private static final String CHECK_RESULT_HINT_ID = "turboism-update-check-result";
    private static final String PLUGIN_UPDATE_HINT_ID = "turboism-plugin-updates-ready";
    private static final String PLUGIN_UPDATE_CHECK_RESULT_HINT_ID = "turboism-plugin-update-check-result";
    private static final float CHECK_RESULT_HINT_SECONDS = 5.0f;
    /** Delay so the host finishes its own startup windows before the guide takes focus. */
    private static final java.time.Duration GUIDE_STARTUP_DELAY = java.time.Duration.ofSeconds(2);
    /** Last entry in the menu: core items occupy 10..14 and About uses 90. */
    private static final int UPDATE_MENU_ORDER = 100;

    private CanvasHintHandle updateHint;
    /** Identity currently shown by the hint, so a newer build replaces the message. */
    private String updateHintIdentity;
    /** Identity the user dismissed, so acknowledging a build does not make it reappear. */
    private String dismissedHintIdentity;

    /**
     * Creates a new {@code CoreShell} instance.
     *
     * @param services the services
     */
    public CoreShell(final ShellServices services) {
        this.services = java.util.Objects.requireNonNull(services, "services");
    }

    /** Wires the shell's services, then contributes every built-in surface. */
    @Override
    public void start(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        final dev.turboism.sdk.runtime.RuntimeSettingsService runtimeSettings = services.settings();
        this.settings = runtimeSettings.read();
        this.fileChooserHistory = context.services()
                .find(FileChooserHistoryService.class)
                .orElseGet(FileChooserHistoryService::unavailable);
        this.plugins = services.plugins();
        this.closed = false;
        this.pluginOperationExecutor =
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-shell-plugin-op"));
        context.disposableScope().register(pluginOperationExecutor::shutdownNow);
        this.homeEntryService = new MainToolbarHomeEntryService(
                context.services().find(UiHostCapabilityService.class).orElseGet(UiHostCapabilityService::unavailable),
                context.services().find(MainToolbarRegistry.class).orElseGet(MainToolbarRegistry::unavailable),
                context.menus(),
                localization(context),
                runtimeSettings,
                plugins);
        final PluginLocalization i18n = localization(context);
        this.windowHost = new ShellWindowHost();
        this.infoWindows = new InfoWindows(windowHost, i18n, services.logs());
        this.updateWindows = new UpdateWindows(windowHost, i18n, plugins, () -> {
            if (pluginWindows != null) {
                pluginWindows.showPlugins();
            }
        });
        this.keybindingsWindow = new KeybindingsWindow(i18n, services.keybindings());
        this.settingsWindows = new SettingsWindows(
                windowHost,
                i18n,
                runtimeSettings,
                services.settingsContributions(),
                plugins,
                services.keybindings(),
                this::openGuide,
                services.homeDirectory(),
                this::showPluginMarket,
                ignored -> {},
                keybindingsWindow::show,
                keybindingsWindow::show);
        final dev.turboism.ui.settings.SettingsContributionStore settingsStore =
                services.settingsContributions() instanceof dev.turboism.ui.settings.SettingsContributionStore store
                        ? store
                        : null;
        final PluginMarketService marketService = PluginManagementWindows.resolveMarketService(plugins);
        this.pluginSettingsWindow = new PluginSettingsWindow(
                i18n,
                settingsStore,
                plugins,
                settingsWindows.controlRenderer(),
                pluginOperationExecutor,
                () -> {
                    if (pluginWindows != null) pluginWindows.showPlugins();
                },
                this::showPluginMarket);
        this.pluginMarketWindow = marketService != null
                ? new PluginMarketWindow(
                        i18n,
                        marketService,
                        plugins,
                        java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY),
                        pluginId -> pluginWindows != null && pluginWindows.hasPluginSettings(pluginId),
                        pluginSettingsWindow::showModalForPlugin,
                        () -> {
                            if (pluginWindows != null) pluginWindows.showPlugins();
                        })
                : null;
        this.pluginWindows = new PluginManagementWindows(
                windowHost,
                i18n,
                services.settingsContributions(),
                plugins,
                marketService,
                services.sessionSafeMode(),
                new PluginManagementWindows.NavigationCallbacks(
                        this::showPluginMarket,
                        pluginSettingsWindow::showModalForPlugin,
                        pluginSettingsWindow::cachePluginDisplayNames,
                        infoWindows::showLogsFiltered));
        windowHost.onCloseEdt(() -> {
            keybindingsWindow.close();
            pluginSettingsWindow.close();
            if (pluginMarketWindow != null) pluginMarketWindow.close();
        });
        logger.info("Turboism core initialized");
        registerAction(
                MainToolbarHomeEntryService.ACTION_ID,
                i18n.text(MainToolbarHomeEntryService.ACTION_LABEL_KEY),
                ignored -> settingsWindows.showSettings());
        registerAction(
                MainToolbarHomeEntryService.MARKET_ACTION_ID,
                i18n.text("main-toolbar.market-menu.label"),
                "Ctrl+Alt+M",
                ignored -> pluginWindows.showPluginMarket());
        registerAction(
                MainToolbarHomeEntryService.PLUGINS_ACTION_ID,
                i18n.text("main-toolbar.plugins-menu.label"),
                "Ctrl+Alt+P",
                ignored -> pluginWindows.showPlugins());
        registerAction(
                MainToolbarHomeEntryService.PLUGIN_SETTINGS_ACTION_ID,
                i18n.text("main-toolbar.plugin-settings-menu.label"),
                ignored -> pluginSettingsWindow.show(Optional.empty()));
        registerAction(
                MainToolbarHomeEntryService.SETTINGS_ACTION_ID,
                i18n.text("main-toolbar.settings-menu.label"),
                "Ctrl+Alt+S",
                ignored -> settingsWindows.showSettings());
        registerAction(
                MainToolbarHomeEntryService.LOGS_ACTION_ID,
                i18n.text("main-toolbar.logs-menu.label"),
                "Ctrl+Alt+L",
                ignored -> infoWindows.showLogs());
        registerAction(
                MainToolbarHomeEntryService.KEYBINDINGS_ACTION_ID,
                i18n.text("main-toolbar.keybindings-menu.label"),
                "Ctrl+Shift+K",
                ignored -> settingsWindows.showKeybindings());
        registerAction(
                MainToolbarHomeEntryService.ABOUT_ACTION_ID,
                i18n.text("main-toolbar.about-menu.label"),
                ignored -> infoWindows.showAbout());
        registerAction(
                MainToolbarHomeEntryService.GUIDE_ACTION_ID,
                i18n.text(SettingsWindows.NEW_USER_GUIDE_LABEL_KEY),
                "Ctrl+Alt+G",
                ignored -> openGuide());
        registerSettingsActions();
        final PluginLocalization loc = localization(context);
        contributeSettings(OptimizationSettingsContribution.createPreset(loc, services.optimizationSettings()));
        for (final SettingsContribution contribution :
                OptimizationSettingsContribution.create(loc, services.optimizationSettings())) {
            contributeSettings(contribution);
        }
        contributeSettings(CubismJvmSettingsContribution.createPath(loc, services.cubismJvmSettings()));
        contributeSettings(CubismJvmSettingsContribution.create(loc, services.cubismJvmSettings()));
        contributeSettings(CubismJvmSettingsContribution.createBackupDisable(loc, services.cubismJvmSettings()));
        contributeSettings(CubismJvmSettingsContribution.createGcMode(loc, services.cubismJvmSettings()));
        contributeSettings(CubismJvmSettingsContribution.createMemoryProfile(loc, services.cubismJvmSettings()));
        contributeSettings(CubismJvmSettingsContribution.createMemoryProfileNote(loc));
        contributeSettings(CubismJvmSettingsContribution.createPerformanceRecommendationNote(loc));
        registerUpdateFeatures();
        registerPluginUpdateFeatures();
        registerPluginActions();
        registerPanelTabActions();
        context.disposableScope().register(plugins);
        registerHistoryProvider();
        context.disposableScope().register(windowHost);
        refreshPanel();
        context.disposableScope().register(homeEntryService.registerPluginMarketMenu());
        context.disposableScope().register(homeEntryService.registerPluginManagementMenu());
        context.disposableScope().register(homeEntryService.registerPluginSettingsMenu());
        context.disposableScope().register(homeEntryService.registerSettingsMenu());
        context.disposableScope().register(homeEntryService.registerKeybindingsMenu());
        context.disposableScope().register(homeEntryService.registerLogsMenu());
        context.disposableScope().register(homeEntryService.registerAboutMenu());
        context.disposableScope().register(homeEntryService.registerHomeEntry());
        if (services.update().available()) services.update().start();
        if (plugins instanceof PluginAutoUpdateControl pluginUpdates && pluginUpdates.autoUpdateAvailable()) {
            pluginUpdates.startPluginAutoUpdater();
        }
        logger.info("Turboism main toolbar icon mode selected: " + (settings.useTextIcon() ? "text" : "installer"));
        applyAutoBackupPreference(services.cubismJvmSettings().startupReduceAutoBackup());
        logger.info("Turboism core enabled");
        scheduleStartupCards();
    }

    /**
     * Opens one-time startup cards after the host finishes startup. Shows the onboarding guide first
     * when pending, followed by post-update release notes after user dismissal if also pending.
     */
    private void scheduleStartupCards() {
        final boolean showGuide = guideShouldShow();
        final java.util.Optional<dev.turboism.internal.core.UpdateNotesService.ReleaseNotes> pendingNotes =
                pendingReleaseNotes();
        if (!showGuide && pendingNotes.isEmpty()) return;
        try {
            context.disposableScope()
                    .register(context.uiScheduler()
                            .runOnUiThreadLater(
                                    () -> openStartupCards(showGuide, pendingNotes.orElse(null)), GUIDE_STARTUP_DELAY));
        } catch (RuntimeException rejected) {
            logger.warn("Startup card could not be scheduled");
        }
    }

    private void openStartupCards(
            final boolean showGuide, final dev.turboism.internal.core.UpdateNotesService.ReleaseNotes notes) {
        if (closed) return;
        if (showGuide) {
            infoWindows.showGuide(() -> {
                markGuideSeen();
                if (!closed && notes != null) {
                    updateWindows.showUpdateNotes(notes, () -> markReleaseNotesSeen(notes.version()));
                }
            });
            return;
        }
        if (notes != null) {
            updateWindows.showUpdateNotes(notes, () -> markReleaseNotesSeen(notes.version()));
        }
    }

    private void openGuide() {
        infoWindows.showGuide(this::markGuideSeen);
    }

    private boolean guideShouldShow() {
        try {
            return services.guide().shouldShowGuide();
        } catch (RuntimeException unavailable) {
            logger.warn("Startup guide preference is unavailable");
            return false;
        }
    }

    private void markGuideSeen() {
        try {
            services.guide().markGuideSeen();
        } catch (RuntimeException failure) {
            logger.warn("Startup guide dismissal could not be persisted");
        }
    }

    private java.util.Optional<dev.turboism.internal.core.UpdateNotesService.ReleaseNotes> pendingReleaseNotes() {
        try {
            return services.updateNotes().pendingReleaseNotes();
        } catch (RuntimeException unavailable) {
            logger.warn("Release notes service is unavailable");
            return java.util.Optional.empty();
        }
    }

    private void markReleaseNotesSeen(final String version) {
        try {
            services.updateNotes().markReleaseNotesSeen(version);
        } catch (RuntimeException failure) {
            logger.warn("Release notes acknowledgment could not be persisted");
        }
    }

    private void applyAutoBackupPreference(final boolean reduce) {
        CubismJvmSettingsContribution.applyAutoBackupPreference(context, logger, reduce);
    }

    @Override
    public void close() {
        closed = true;
        updateUiGeneration.incrementAndGet();
        pluginUpdateUiGeneration.incrementAndGet();
        closeUpdateHint();
        if (historyProviderRegistration != null) {
            historyProviderRegistration.unregister();
            historyProviderRegistration = null;
        }
        final ExecutorService opExecutor = pluginOperationExecutor;
        if (opExecutor != null) {
            opExecutor.shutdownNow();
        }
        // Release shell-owned windows immediately so timers and executors stop with the handle.
        // ShellWindowHost.close() is idempotent across both this path and disposableScope().
        final ShellWindowHost host = windowHost;
        if (host != null) {
            host.close();
        }
        logger.info("Turboism core shutdown");
    }

    private void showPluginMarket() {
        if (pluginMarketWindow != null) {
            pluginMarketWindow.show();
        } else {
            PluginManagementWindows.openPluginMarketPage();
        }
    }

    @Override
    public boolean showPluginSettingsModal(final Object ownerWindow, final String pluginId) {
        final PluginSettingsWindow settingsWin = pluginSettingsWindow;
        if (closed || settingsWin == null) {
            return false;
        }
        final java.awt.Window owner = ownerWindow instanceof java.awt.Window window ? window : null;
        return settingsWin.showModalForPlugin(owner, pluginId);
    }

    @Override
    public boolean showKeybindings(final String rowId, final String fallbackQuery) {
        final SettingsWindows windows = settingsWindows;
        if (closed || windows == null) {
            return false;
        }
        windows.showKeybindings(rowId, fallbackQuery);
        return true;
    }

    /** Test seam: returns the shared shell window lifecycle host, or {@code null} before {@link #start}. */
    ShellWindowHost windowHost() {
        return windowHost;
    }

    /** Test seam: reports whether the plugin operation serial lane executor has been shut down. */
    boolean pluginOperationExecutorShutdown() {
        return pluginOperationExecutor != null && pluginOperationExecutor.isShutdown();
    }

    /** Test seam: returns the info window family owned by this shell. */
    InfoWindows infoWindows() {
        return infoWindows;
    }

    /** Test seam: returns the update window family owned by this shell. */
    UpdateWindows updateWindows() {
        return updateWindows;
    }

    /** Test seam: returns the plugin management window family owned by this shell. */
    PluginManagementWindows pluginWindows() {
        return pluginWindows;
    }

    /** Test seam: reports whether the shell released all host-owned window resources. */
    boolean windowsReleased() {
        return windowHost != null
                && windowHost.isClosed()
                && pluginWindows.executorShutdown()
                && !infoWindows.refreshTimerRunning();
    }

    private void registerPluginUpdateFeatures() {
        if (!(plugins instanceof PluginAutoUpdateControl pluginUpdates) || !pluginUpdates.autoUpdateAvailable()) {
            return;
        }
        registerAction(
                PluginAutoUpdateControl.MANUAL_CHECK_ACTION_ID,
                localized("plugins.updates.check", "Check for plugin updates"),
                ignored -> pluginUpdates.checkForPluginUpdates());
        try {
            context.disposableScope()
                    .register(context.services()
                            .require(UiHostCapabilityService.class)
                            .contributeSettings(CoreUpdateSettingsContribution.createPluginUpdates(
                                    localization(context), pluginUpdates)));
        } catch (RuntimeException unavailable) {
            logger.warn("Plugin update preference contribution unavailable; continuing without it");
        }
        context.disposableScope().register(pluginUpdates.subscribePluginUpdates(this::onPluginUpdateSnapshot));
    }

    private void onPluginUpdateSnapshot(final PluginAutoUpdateControl.Snapshot snapshot) {
        if (closed) return;
        final long expectedUiGeneration = pluginUpdateUiGeneration.incrementAndGet();
        try {
            context.disposableScope()
                    .register(context.uiScheduler()
                            .runOnUiThread(() -> applyPluginUpdateSnapshot(snapshot, expectedUiGeneration)));
        } catch (RuntimeException rejected) {
            logger.warn("Plugin update UI dispatch was rejected safely");
        }
    }

    private void applyPluginUpdateSnapshot(
            final PluginAutoUpdateControl.Snapshot snapshot, final long expectedUiGeneration) {
        if (closed || pluginUpdateUiGeneration.get() != expectedUiGeneration) return;
        try {
            if (snapshot.status() == PluginAutoUpdateControl.Status.UPDATES_STAGED) {
                if (snapshot.reminder() || snapshot.userInitiated()) {
                    final String message = localized(
                            "plugins.updates.hint.ready", "Official plugin updates are ready; restart Cubism to apply");
                    context.disposableScope()
                            .register(context.services()
                                    .require(UiHostCapabilityService.class)
                                    .notifyDismissibleCanvasHint(new CanvasHintNotification(
                                            PLUGIN_UPDATE_HINT_ID, message, CanvasHintNotification.UNTIL_DISMISSED)));
                    logger.info("PLUGIN_UPDATE_HINT_SENT id=" + PLUGIN_UPDATE_HINT_ID + " count="
                            + snapshot.stagedUpdates().size());
                }
                refreshPanel();
            } else if (snapshot.userInitiated()) {
                final String message =
                        switch (snapshot.status()) {
                            case UP_TO_DATE ->
                                localized("plugins.updates.up-to-date", "Official plugins are up to date.");
                            case UNAVAILABLE ->
                                localized(
                                        "plugins.updates.unavailable",
                                        "Official plugin updates are currently unavailable.");
                            default -> null;
                        };
                if (message != null) {
                    context.disposableScope()
                            .register(context.services()
                                    .require(UiHostCapabilityService.class)
                                    .notifyDismissibleCanvasHint(new CanvasHintNotification(
                                            PLUGIN_UPDATE_CHECK_RESULT_HINT_ID, message, CHECK_RESULT_HINT_SECONDS)));
                }
            }
        } catch (RuntimeException unavailable) {
            logger.warn("Plugin update canvas hint was unavailable");
        }
    }

    private void registerUpdateFeatures() {
        final CoreUpdateService updates = services.update();
        if (!updates.available()) return;
        registerAction(
                CoreUpdateService.MANUAL_CHECK_ACTION_ID, localized("updates.check", "Check for updates"), ignored -> {
                    updateWindows.showUpdates(updates);
                    updates.checkManual();
                });
        try {
            final String root = localized("main-toolbar.menu-root.label", "Turboism");
            context.disposableScope()
                    .register(context.menus().contribute(new dev.turboism.sdk.menu.MenuRegistry.MenuContribution() {
                        @Override
                        public String menuPath() {
                            // One direct command: an intermediate submenu hid it behind an extra click.
                            return root + "/" + localized("updates.check", "Check for updates");
                        }

                        @Override
                        public String actionId() {
                            return CoreUpdateService.MANUAL_CHECK_ACTION_ID;
                        }

                        @Override
                        public int order() {
                            return UPDATE_MENU_ORDER;
                        }
                    }));
        } catch (RuntimeException unavailable) {
            logger.warn("Update menu contribution unavailable; continuing without it");
        }
        try {
            final UiHostCapabilityService uiHost = context.services().require(UiHostCapabilityService.class);
            final PluginLocalization i18n = localization(context);
            context.disposableScope()
                    .register(uiHost.contributeSettings(CoreUpdateSettingsContribution.create(i18n, updates)));
            context.disposableScope()
                    .register(uiHost.contributeSettings(CoreUpdateSettingsContribution.createChannel(i18n, updates)));
        } catch (RuntimeException unavailable) {
            logger.warn("Update preference contribution unavailable; continuing without it");
        }
        context.disposableScope().register(updates.subscribe(this::onUpdateSnapshot));
    }

    private void onUpdateSnapshot(final CoreUpdateService.Snapshot snapshot) {
        if (closed) return;
        final long expectedUiGeneration = updateUiGeneration.incrementAndGet();
        try {
            context.disposableScope()
                    .register(context.uiScheduler()
                            .runOnUiThread(() -> applyUpdateSnapshot(snapshot, expectedUiGeneration)));
        } catch (RuntimeException rejected) {
            logger.warn("Update UI dispatch was rejected safely");
        }
    }

    /**
     * Presents the update state in the host's own drawing-area hint.
     *
     * <p>The hint lifecycle is purely event-driven from {@link CoreUpdateService} snapshots: an
     * available update is shown directly with {@link CanvasHintNotification#UNTIL_DISMISSED} and a
     * click action that opens the update window, stays put across in-flight checks, and is closed
     * immediately on any non-update terminal state, user click, or shell shutdown. A user-visible
     * check result that is not an update is a one-shot notification, so it is sent dismissible and
     * expires on its own. Nothing is added to the docked panel or to the plugin tabs.</p>
     */
    private void applyUpdateSnapshot(final CoreUpdateService.Snapshot snapshot, final long expectedUiGeneration) {
        if (!isDeliverable(snapshot, expectedUiGeneration)) return;
        try {
            switch (snapshot.status()) {
                case UPDATE_AVAILABLE -> showUpdateHint(snapshot);
                case UP_TO_DATE, UNAVAILABLE -> {
                    // The current result no longer claims an update is available, so the hint must
                    // go at once rather than linger on a stale "click to download".
                    closeUpdateHint();
                    if (snapshot.userInitiated()) showCheckResultHint(snapshot);
                }
                case DISABLED, CLOSED -> closeUpdateHint();
                // A check in flight proves nothing about the update, so the hint the user is
                // already reading stays put instead of flickering away and back.
                case IDLE, CHECKING -> {}
            }
        } catch (RuntimeException unavailable) {
            logger.warn("Update canvas hint was unavailable");
        }
    }

    /**
     * Keeps one keyed hint on the drawing area while the update is worth showing.
     *
     * <p>The hint is click-to-open: clicking it opens the update window, where the user reads the
     * release notes, picks the update channel and starts the install. The hint is replaced rather
     * than duplicated when the offered identity changes, so a newer build never leaves the previous
     * build's message on screen. Opening the window also retires the hint, so a user who already
     * acted on it is not asked again for the same identity.</p>
     */
    private void showUpdateHint(final CoreUpdateService.Snapshot snapshot) {
        final String identity = snapshot.availableIdentity().orElse("a newer version");
        if (identity.equals(dismissedHintIdentity)) return;
        if (updateHint != null && identity.equals(updateHintIdentity)) return;
        closeUpdateHint();
        updateHintIdentity = identity;
        // The hint states that an update exists; the exact build stays in the log and the state
        // file, where it is diagnostics rather than something to read over the drawing area.
        final String message = localized("updates.hint.available", "Turboism update available");
        updateHint = context.services()
                .require(UiHostCapabilityService.class)
                .notifyCanvasHint(new CanvasHintNotification(
                        UPDATE_HINT_ID,
                        message,
                        CanvasHintNotification.UNTIL_DISMISSED,
                        Optional.of(this::openUpdatesFromHint)));
        logger.info("UPDATE_HINT_SENT id=" + UPDATE_HINT_ID + " identity=" + identity);
    }

    /** Opens the update window from the hint, then retires the hint for the shown identity. */
    private void openUpdatesFromHint() {
        dismissedHintIdentity = updateHintIdentity;
        logger.info("UPDATE_HINT_OPENED identity=" + updateHintIdentity);
        closeUpdateHint();
        final CoreUpdateService updates = services.update();
        if (updates.available()) {
            updateWindows.showUpdates(updates);
        }
    }

    private void closeUpdateHint() {
        final CanvasHintHandle hint = updateHint;
        updateHint = null;
        updateHintIdentity = null;
        if (hint == null) return;
        try {
            hint.close();
        } catch (RuntimeException failure) {
            logger.warn("Update canvas hint cleanup failed safely");
        }
    }

    /** One-shot, click-to-dismiss result of a check the user asked for. */
    private void showCheckResultHint(final CoreUpdateService.Snapshot snapshot) {
        final String message =
                switch (snapshot.status()) {
                    case UP_TO_DATE ->
                        format(
                                "updates.up-to-date",
                                "Turboism " + snapshot.localVersion() + " is up to date.",
                                snapshot.localVersion());
                    case UNAVAILABLE -> localized("updates.unavailable", "Turboism updates are currently unavailable.");
                    default -> null;
                };
        if (message == null) return;
        context.disposableScope()
                .register(context.services()
                        .require(UiHostCapabilityService.class)
                        .notifyDismissibleCanvasHint(
                                new CanvasHintNotification(CHECK_RESULT_HINT_ID, message, CHECK_RESULT_HINT_SECONDS)));
        logger.info("UPDATE_CHECK_RESULT_HINT_SENT status=" + snapshot.status());
    }

    // Reference equality is intentional: a different Snapshot instance, even an equal one,
    // means the service advanced past the state this pending delivery was captured for.
    @SuppressWarnings("ReferenceEquality")
    private boolean isDeliverable(final CoreUpdateService.Snapshot snapshot, final long expectedUiGeneration) {
        if (closed || updateUiGeneration.get() != expectedUiGeneration) return false;
        try {
            return services.update().snapshot() == snapshot;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private String format(final String key, final String fallback, final Object... arguments) {
        try {
            final String value = localization(context).format(key, arguments);
            return key.equals(value) ? fallback : value;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }

    /**
     * Registers the file-chooser history persistence provider backed by the
     * plugin config dir. Failures (safe mode, missing paths) are warn-only and
     * never block core startup.
     */
    private void registerHistoryProvider() {
        try {
            historyProviderRegistration = fileChooserHistory.registerProvider(
                    new SaveDirectoryHistoryProvider(context.paths().configDir()));
        } catch (RuntimeException failure) {
            logger.warn("File-chooser history provider registration failed safely: "
                    + failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
    }

    private void registerSettingsActions() {
        registerAction(
                "settings.safe-mode",
                localization(context).text("settings.safe-mode"),
                action -> update(action, "safe-mode"));
        registerAction(
                "settings.log-level",
                localization(context).text("settings.log-level"),
                action -> update(action, "log-level"));
        registerAction(
                "settings.skip-update",
                localization(context).text("settings.skip-update"),
                action -> update(action, "skip-update"));
        registerAction(
                "settings.skip-splash",
                localization(context).text("settings.skip-splash"),
                action -> update(action, "skip-splash"));
        registerAction(
                "settings.skip-information",
                localization(context).text("settings.skip-information"),
                action -> update(action, "skip-information"));
        registerAction(
                "settings.separate-export-save-directory",
                localization(context).text("settings.separate-export-save-directory"),
                action -> update(action, "separate-export-save-directory"));
        registerAction(
                "settings.use-text-icon",
                localization(context).text("settings.use-text-icon"),
                action -> update(action, "use-text-icon"));
        registerAction("settings.save", localization(context).text("settings.save"), ignored -> {
            settings = services.settings().save(settings);
            logger.info("Turboism settings saved; startup changes require restart");
        });
        registerAction(
                "settings.clean-empty-docks",
                localization(context).text("settings.clean-empty-docks"),
                ignored -> logger.info(services.settings().cleanEmptyDocks().message()));
    }

    private void registerPanelTabActions() {
        registerAction(
                "turboism.panel-tab.toggle-floating",
                localization(context).text("context-menu.panel-tab.float"),
                action -> action.panelTabSelection()
                        .ifPresentOrElse(
                                services.floatingPanelActions()::togglePanelFloating,
                                () -> logger.warn("Panel-tab floating action ignored without a native Tab selection")));
        // Floating is offered only for docked tabs; closing a floating tab docks it
        // back (native close interception), matching the legacy semantics.
        context.disposableScope()
                .register(context.services()
                        .require(ContextMenuRegistry.class)
                        .contribute(panelTabContribution(
                                "turboism.panel-tab.float", "context-menu.panel-tab.float", "panel.docked")));
    }

    private dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution panelTabContribution(
            final String id, final String labelKey, final String context) {
        final String label = localization(this.context).text(labelKey);
        return new dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuContribution(
                id,
                "turboism.panel-tab.toggle-floating",
                label,
                null,
                context,
                dev.turboism.sdk.ui.context.ContextMenuRegistry.Location.WORKSPACE_OBJECT,
                java.util.Set.of(),
                100,
                dev.turboism.sdk.ui.context.ContextMenuRegistry.Target.PANEL_TAB,
                dev.turboism.sdk.ui.context.ContextMenuRegistry.Operation.TOGGLE_PANEL_FLOATING,
                dev.turboism.sdk.ui.context.ContextMenuRegistry.ContextMenuEntry.item(
                        id, label, "turboism.panel-tab.toggle-floating"),
                dev.turboism.sdk.ui.context.ContextMenuRegistry.Placement.last());
    }

    private void registerPluginActions() {
        registerAction(
                MainToolbarHomeEntryService.INSTALL_ACTION_ID,
                localization(context).text("plugins.install"),
                ignored -> plugins.requestInstall(this::completeOperation));
        for (CorePluginManagement.PluginInfo plugin : plugins.plugins()) {
            if (plugin.core()) continue;
            registerAction(
                    "turboism.core.plugins.enable." + plugin.id(),
                    localization(context).format("plugins.enable", plugin.name()),
                    ignored -> runOperation(() -> plugins.setEnabled(plugin.id(), true)));
            registerAction(
                    "turboism.core.plugins.disable." + plugin.id(),
                    localization(context).format("plugins.disable", plugin.name()),
                    ignored -> runOperation(() -> plugins.setEnabled(plugin.id(), false)));
            registerAction(
                    "turboism.core.plugins.uninstall." + plugin.id(),
                    localization(context).format("plugins.uninstall", plugin.name()),
                    ignored -> {
                        if (context.services()
                                .require(UiHostCapabilityService.class)
                                .confirmDialog(new DialogRequest(
                                        "turboism.core.plugins.uninstall.confirm",
                                        localization(context).text("plugins.uninstall"),
                                        localization(context).format("plugins.uninstall.confirm", plugin.name()))))
                            runOperation(() -> plugins.uninstall(plugin.id()));
                    });
        }
    }

    private void runOperation(final java.util.function.Supplier<CorePluginManagement.OperationResult> operation) {
        final ExecutorService executor = pluginOperationExecutor;
        if (closed || executor == null) {
            return;
        }
        try {
            executor.execute(() -> {
                if (closed) {
                    return;
                }
                CorePluginManagement.OperationResult result;
                try {
                    result = operation.get();
                } catch (RuntimeException failure) {
                    result = CorePluginManagement.OperationResult.rejected(
                            "PLUGIN_OPERATION_FAILED",
                            localized("plugins.operation-failed", "Plugin operation failed safely."));
                }
                final CorePluginManagement.OperationResult finalResult = result;
                CoreDialogs.onEdt(() -> {
                    if (!closed) {
                        completeOperation(finalResult);
                    }
                });
            });
        } catch (RejectedExecutionException rejected) {
            // Shell teardown already shut down the executor.
        }
    }

    private void completeOperation(final CorePluginManagement.OperationResult result) {
        report(result);
        try {
            refreshPanel();
        } catch (RuntimeException failure) {
            logger.warn("Plugin management panel refresh failed safely");
        }
    }

    private void refreshPanel() {
        if (panelRegistration != null) panelRegistration.close();
        panelRegistration = homeEntryService.registerTurboismPanel();
        context.disposableScope().register(panelRegistration);
    }

    private void report(final CorePluginManagement.OperationResult result) {
        if (result.accepted()) logger.info(result.message());
        else logger.warn(result.message());
    }

    private String localized(final String key, final String fallback) {
        final String value = localization(context).text(key);
        return key.equals(value) ? fallback : value;
    }

    private void update(final ActionRegistry.ActionContext action, final String field) {
        settings = CoreShellSupport.applySettingsFieldUpdate(settings, action, field);
    }

    private static PluginLocalization localization(final PluginContext context) {
        return CoreShellSupport.localization(context);
    }

    private void contributeSettings(final SettingsContribution contribution) {
        context.disposableScope()
                .register(context.services()
                        .require(UiHostCapabilityService.class)
                        .contributeSettings(contribution));
    }

    private void registerAction(
            final String id, final String label, final Consumer<ActionRegistry.ActionContext> handler) {
        registerAction(id, label, null, handler);
    }

    /**
     * Registers a core-shell action; {@code shortcut} declares the default keybinding
     * (canonical {@code "Ctrl+Alt+K"} text) shown and rebindable in the keybindings window.
     */
    private void registerAction(
            final String id,
            final String label,
            final String shortcut,
            final Consumer<ActionRegistry.ActionContext> handler) {
        final Registration registration =
                context.actions().register(id, ActionRegistry.Action.of(id, label, shortcut, handler));
        context.disposableScope().register(registration);
    }
}
