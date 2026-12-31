package dev.turboism.plugin.acp;

import dev.turboism.plugin.acp.session.AcpChatController;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpProjectAccess;
import dev.turboism.plugin.acp.support.AcpSelectionContext;
import dev.turboism.plugin.acp.ui.AcpChatWindow;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.event.CubismActivityChangedEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.toolbar.MainToolbarRegistry;
import java.awt.GraphicsEnvironment;
import java.time.Duration;
import java.util.Objects;

/**
 * Official automation plugin that connects Turboism to a user-installed ACP v1 agent.
 *
 * <p>The agent runs as a supervised subprocess speaking JSON-RPC over stdio; Turboism passes its
 * authenticated loopback MCP endpoint into each session so the agent can drive Cubism through
 * typed tools. Agent installation, provider configuration, and credentials stay with each
 * external agent — this plugin never bundles runtimes or stores secrets.</p>
 */
public final class TurboismAcpPlugin extends AbstractTurboismPlugin {

    static final String OPEN_ACTION_ID = "turboism-acp.open";
    static final String SETTINGS_ACTION_ID = "turboism-acp.settings.open";
    static final String TOOLBAR_CONTRIBUTION_ID = "turboism-acp.main-toolbar";
    private static final String TOOLBAR_ICON = "icons/main-toolbar-acp.png";
    private static final String TOOLBAR_HOVER_ICON = "icons/main-toolbar-acp-hover.png";
    // AFTER entries share one semantic anchor. Installing after Core's order 10 contribution makes
    // this later insertion land immediately left of Turboism Home while retaining the host divider.
    private static final int TOOLBAR_ORDER = 11;
    private static final String EMPTY_PROJECT = "";
    private volatile String activeProjectName = EMPTY_PROJECT;
    private volatile String activeModelName = EMPTY_PROJECT;
    private volatile AcpSelectionContext currentSelection = AcpSelectionContext.EMPTY;
    private final AcpModelEntityIndex entityIndex = new AcpModelEntityIndex();

    private final Runnable beforeWindowConstruction;
    private PluginLocalization localization;
    private AcpPluginSettings settings;
    private AcpChatWindow window;
    private AcpChatController controller;
    private volatile boolean enabled;
    private long generation;
    private UiScheduler uiScheduler;
    private PluginLogger logger;

    /** Creates the production plugin entrypoint. */
    public TurboismAcpPlugin() {
        this(() -> {});
    }

    TurboismAcpPlugin(final Runnable beforeWindowConstruction) {
        this.beforeWindowConstruction = Objects.requireNonNull(beforeWindowConstruction, "beforeWindowConstruction");
    }

    @Override
    public synchronized void init(final PluginContext context) {
        super.init(context);
        localization = context.localization();
        uiScheduler = context.uiScheduler();
        logger = context.logger();
        context.disposableScope().register(this::disposeUi);
        context.logger().info("Turboism ACP initialized");
    }

    @Override
    public synchronized void enable() {
        super.enable();
        if (enabled) return;
        AcpPluginSettings enabledSettings = null;
        try {
            enabledSettings = new AcpPluginSettings(
                    context().config(), context().logger(), context().paths().stateDir());
            final Registration agentAction = action(OPEN_ACTION_ID, "action.open-agent", this::openAgentWindow);
            disposalScope().register(agentAction);
            final Registration settingsAction =
                    action(SETTINGS_ACTION_ID, "action.open-settings", this::openSettingsWindow);
            disposalScope().register(settingsAction);
            final Registration toolbar = context()
                    .services()
                    .require(MainToolbarRegistry.class)
                    .contributeButton(new MainToolbarRegistry.MainToolbarButtonContribution(
                            TOOLBAR_CONTRIBUTION_ID,
                            OPEN_ACTION_ID,
                            "toolbar.acp.label",
                            "toolbar.acp.tooltip",
                            new MainToolbarRegistry.IconVariants(
                                    TOOLBAR_ICON,
                                    java.util.Optional.of(TOOLBAR_HOVER_ICON),
                                    java.util.Optional.empty(),
                                    java.util.Optional.empty(),
                                    java.util.Optional.empty(),
                                    java.util.Optional.empty()),
                            MainToolbarRegistry.Placement.after(MainToolbarRegistry.Anchor.HOST_HOME_ENTRY),
                            TOOLBAR_ORDER));
            disposalScope().register(toolbar);
            settings = enabledSettings;
            enabled = true;
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: DisposableScope.close cleans up and rethrows fatal failure with priority
            try (DisposableScope rollback = new DisposableScope()) {
                if (enabledSettings != null) rollback.register(enabledSettings);
                rollback.register(super::disable);
                rollback.register(() -> {
                    throw failure;
                });
            } catch (Exception rollbackFailure) {
                if (rollbackFailure instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException("Turboism ACP startup rollback failed", rollbackFailure);
            }
        }
        context().logger().info("Turboism ACP enabled");
    }

    @Override
    public void disable() {
        final AcpChatController currentController;
        final AcpPluginSettings currentSettings;
        final AcpChatWindow currentWindow;
        synchronized (this) {
            enabled = false;
            generation++;
            currentWindow = window;
            window = null;
            currentController = controller;
            currentSettings = settings;
            settings = null;
            controller = null;
            currentSelection = AcpSelectionContext.EMPTY;
        }
        entityIndex.clear();
        // Reuse the SDK's reverse-order cleanup and fatal-error priority rules.
        try (DisposableScope cleanup = new DisposableScope()) {
            if (currentSettings != null) cleanup.register(currentSettings);
            cleanup.register(() -> disposeFrames(currentWindow));
            if (currentController != null) cleanup.register(currentController);
            cleanup.register(super::disable);
        } catch (Exception failure) {
            if (failure instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Turboism ACP disposal failed", failure);
        }
    }

    @Override
    public void shutdown() {
        try (DisposableScope cleanup = new DisposableScope()) {
            cleanup.register(() -> {
                synchronized (this) {
                    localization = null;
                    settings = null;
                }
            });
            cleanup.register(super::shutdown);
            cleanup.register(this::disable);
        } catch (Exception failure) {
            if (failure instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Turboism ACP shutdown failed", failure);
        }
    }

    private Registration action(final String id, final String labelKey, final Runnable handler) {
        return context().actions().register(id, new ActionRegistry.Action() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String label() {
                return localization.text(labelKey);
            }

            @Override
            public java.util.function.Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> handler.run();
            }
        });
    }

    private void openAgentWindow() {
        openWindow(WindowTarget.AGENT);
    }

    private void openSettingsWindow() {
        openWindow(WindowTarget.SETTINGS);
    }

    private void openWindow(final WindowTarget target) {
        final long openGeneration;
        synchronized (this) {
            if (!enabled) return;
            openGeneration = generation;
        }
        if (GraphicsEnvironment.isHeadless()) {
            context().logger().warn("Turboism ACP cannot open because the JVM is headless");
            return;
        }
        uiScheduler.runOnUiThread(() -> showWindow(target, openGeneration));
    }

    private void showWindow(final WindowTarget target, final long openGeneration) {
        beforeWindowConstruction.run();
        final AcpChatWindow toShow;
        final AcpChatController createdController;
        AcpChatController autoConnect = null;
        synchronized (this) {
            if (!enabled || generation != openGeneration || settings == null) return;
            if (window == null) {
                final AcpPluginSettings currentSettings = settings;
                final AcpChatWindow created = new AcpChatWindow(
                        localization,
                        currentSettings.agentId(),
                        currentSettings.customCommand(),
                        currentSettings.initialPrompt().orElse(""),
                        currentSettings.proxyAddress());
                created.setQuickCommandSettings(currentSettings);
                created.setAttachmentBaseDirectory(context().paths().stateDir());
                created.modelContext().bindModelEntityRefresh(this::requestEntityIndexRefresh);
                final AcpChatController next = new AcpChatController(
                        context(),
                        currentSettings,
                        created,
                        () -> activeModelName,
                        entityIndex,
                        () -> currentSelection,
                        () -> created.modelContext().isSelectionContextIncluded());
                created.bind(
                        () -> next.connect(
                                created.agentId(),
                                created.customCommand(),
                                created.initialPrompt(),
                                created.proxyAddress()),
                        text -> next.sendPrompt(text, created.attachments()),
                        next::cancel,
                        next::setConfigOption,
                        next::newSession,
                        next::selectSession,
                        next::refreshSessions,
                        next::detectAgents,
                        next::authenticate,
                        next::openAgentLogin,
                        next::logout,
                        () -> next.saveSettings(
                                created.agentId(),
                                created.customCommand(),
                                created.initialPrompt(),
                                created.proxyAddress()));
                created.bindExtendedControls(next::setPermissionMode);
                created.bindSessionDeletion(next::deleteSession);
                created.bindSessionManagement(next::renameSession, next::setSessionPinned, next::exportSessionMarkdown);
                created.bindProjectAccess(new AcpProjectAccess(context().paths().stateDir()), next::reloadSession);
                created.bindTargetSdkControl(next::setTargetSdk, next::syncTargetSdkFromEditor);
                created.bindTurnCheckpointAction(next::invokeTurnCheckpoint);
                created.bindGuideDismissed(() -> {
                    synchronized (TurboismAcpPlugin.this) {
                        if (enabled && settings == currentSettings) {
                            currentSettings.markGuideShown();
                        }
                    }
                });
                created.showTargetSdk(currentSettings.targetSdk());
                next.syncTargetSdkFromEditor();
                next.openHistory();
                window = created;
                controller = next;
                createdController = next;
            } else {
                createdController = null;
                if (controller != null) {
                    controller.syncTargetSdkFromEditor();
                }
            }
            toShow = window;
            if (toShow != null) {
                refreshActiveContext();
                toShow.showActiveProject(activeProjectName);
                toShow.modelContext().showModelEntities(entityIndex.cachedSnapshot());
                currentSelection = AcpSelectionContext.readSafely(context());
                toShow.modelContext().showSelectionContext(currentSelection);
                requestEntityIndexRefresh();
            }
            if (toShow != null && controller != null && target == WindowTarget.AGENT && toShow.claimAutoConnect()) {
                autoConnect = controller;
            }
            if (target == WindowTarget.SETTINGS) {
                presentSettingsWindow(toShow::showSettingsAndFront);
                if (createdController != null) createdController.detectAgentsIfNeeded();
                return;
            }
            final AcpChatController connection = autoConnect;
            final boolean showGuideOnOpen = !settings.guideShown();
            presentAgentWindow(connection == null ? null : connection::connect, toShow::showAgentAndFront);
            if (showGuideOnOpen) {
                toShow.showGuide();
            }
            if (createdController != null) createdController.detectAgentsIfNeeded();
        }
    }

    /**
     * Refreshes the Agent window header when the active Cubism project changes.
     *
     * @param event Cubism activity change event
     */
    @SubscribeEvent
    public void onCubismActivityChanged(final CubismActivityChangedEvent event) {
        if (event == null) return;
        entityIndex.invalidate();
        synchronized (this) {
            if (enabled && window == null) {
                currentSelection = AcpSelectionContext.EMPTY;
            }
        }
        scheduleActiveProjectRefresh();
        scheduleSelectionRefresh();
        requestEntityIndexRefresh();
    }

    /**
     * Refreshes the composer selection context chip when the Editor selection changes.
     *
     * @param event selection changed event
     */
    @SubscribeEvent
    public void onSelectionChanged(final SelectionChangedEvent event) {
        if (event == null) return;
        final AcpSelectionContext resolved = AcpSelectionContext.fromSelectionSummary(event.currentSelection());
        synchronized (this) {
            if (!enabled) return;
            currentSelection = resolved;
            if (window == null) return;
        }
        scheduleSelectionPublish(resolved);
    }

    /**
     * Refreshes the Agent window header after open, create, save, close, or tab switch settles.
     *
     * @param event project document lifecycle event
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        // Subscribe to the sealed parent so SelectionObservationPublisher detects demand for SWITCH_ACTIVE.
        if (!(event instanceof ProjectDocumentLifecycleEvent.After after) || !after.succeeded()) return;
        if (after.operation() == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
            entityIndex.clear();
            currentSelection = AcpSelectionContext.EMPTY;
            scheduleEntitySnapshotPublish();
            scheduleSelectionPublish(AcpSelectionContext.EMPTY);
        } else if (after.operation() != ProjectDocumentLifecycleEvent.Operation.SAVE) {
            entityIndex.invalidate();
            scheduleSelectionRefresh();
            requestEntityIndexRefresh();
        }
        scheduleActiveProjectRefresh();
    }

    /**
     * Invalidates the cached model entity index after structural model-object changes settle.
     *
     * @param event post-operation model object lifecycle event
     */
    @SubscribeEvent
    public void onModelObjectLifecycle(final ModelObjectLifecycleEvent.After event) {
        if (event == null || !event.succeeded()) return;
        entityIndex.invalidate();
        scheduleSelectionRefresh();
        requestEntityIndexRefresh();
    }

    /**
     * Invalidates the cached model entity index after parameter structure changes settle.
     *
     * @param event post-operation parameter structure lifecycle event
     */
    @SubscribeEvent
    public void onParameterStructureLifecycle(final ParameterStructureLifecycleEvent.After event) {
        if (event == null || !event.succeeded()) return;
        entityIndex.invalidate();
        scheduleSelectionRefresh();
        requestEntityIndexRefresh();
    }

    /**
     * Refreshes active turn checkpoints and model entity index after a native Cubism Undo history change settles.
     *
     * @param event post-operation history lifecycle event
     */
    @SubscribeEvent
    public void onHistoryLifecycle(final HistoryLifecycleEvent.After event) {
        if (event == null) return;
        if (event.succeeded()) {
            final HistoryLifecycleEvent.Kind kind = event.kind();
            if (kind == HistoryLifecycleEvent.Kind.UNDO
                    || kind == HistoryLifecycleEvent.Kind.REDO
                    || kind == HistoryLifecycleEvent.Kind.MOVE_TO) {
                entityIndex.invalidate();
                scheduleSelectionRefresh();
                requestEntityIndexRefresh();
            }
        }
        scheduleCheckpointRefresh();
    }

    /**
     * Refreshes the Agent window Target SDK selector after confirmed model-settings updates.
     *
     * @param event post-operation lifecycle event
     */
    @SubscribeEvent
    public void onCubismOperationLifecycle(final CubismOperationLifecycleEvent.After event) {
        if (event == null
                || !event.confirmed()
                || event.operation().operation() != CubismOperation.UPDATE_MODEL_SETTINGS) {
            return;
        }
        scheduleTargetSdkRefresh();
    }

    private void requestEntityIndexRefresh() {
        final PluginContext currentContext;
        synchronized (this) {
            if (!enabled || window == null) return;
            currentContext = context();
        }
        if (!entityIndex.refreshAsync(currentContext, this::scheduleEntitySnapshotPublish)) {
            if (!entityIndex.isDirty()) {
                scheduleEntitySnapshotPublish();
            }
        }
    }

    private void scheduleEntitySnapshotPublish() {
        final long activeGeneration;
        final UiScheduler scheduler;
        synchronized (this) {
            if (!enabled || window == null || uiScheduler == null) return;
            activeGeneration = generation;
            scheduler = uiScheduler;
        }
        final AcpModelEntityIndex.ModelEntitySnapshot snapshot = entityIndex.cachedSnapshot();
        scheduler.runOnUiThread(() -> {
            final AcpChatWindow currentWindow;
            synchronized (this) {
                if (!enabled || generation != activeGeneration || window == null) return;
                currentWindow = window;
            }
            currentWindow.modelContext().showModelEntities(snapshot);
        });
    }

    private void scheduleSelectionRefresh() {
        final PluginContext currentContext;
        synchronized (this) {
            if (!enabled || window == null) return;
            currentContext = context();
        }
        final AcpSelectionContext resolved = AcpSelectionContext.readSafely(currentContext);
        currentSelection = resolved;
        scheduleSelectionPublish(resolved);
    }

    private void scheduleSelectionPublish(final AcpSelectionContext selection) {
        final long activeGeneration;
        final UiScheduler scheduler;
        synchronized (this) {
            if (!enabled || window == null || uiScheduler == null) return;
            activeGeneration = generation;
            scheduler = uiScheduler;
        }
        scheduler.runOnUiThread(() -> {
            final AcpChatWindow currentWindow;
            synchronized (this) {
                if (!enabled || generation != activeGeneration || window == null) return;
                currentWindow = window;
            }
            currentWindow.modelContext().showSelectionContext(selection);
        });
    }

    AcpModelEntityIndex entityIndexForTest() {
        return entityIndex;
    }

    AcpSelectionContext currentSelectionForTest() {
        return currentSelection;
    }

    private void scheduleActiveProjectRefresh() {
        final long activeGeneration;
        final UiScheduler scheduler;
        synchronized (this) {
            if (!enabled || window == null || uiScheduler == null) return;
            activeGeneration = generation;
            scheduler = uiScheduler;
        }
        scheduler.runOnUiThread(() -> {
            final AcpChatWindow currentWindow;
            final AcpChatController currentController;
            synchronized (this) {
                if (!enabled || generation != activeGeneration || window == null) return;
                currentWindow = window;
                currentController = controller;
            }
            refreshActiveContext();
            currentWindow.showActiveProject(activeProjectName);
            if (currentController != null) {
                currentController.syncTargetSdkFromEditor();
                currentController.refreshTurnCheckpoints();
            }
        });
    }

    private void scheduleCheckpointRefresh() {
        final long activeGeneration;
        final UiScheduler scheduler;
        synchronized (this) {
            if (!enabled || controller == null || uiScheduler == null) return;
            activeGeneration = generation;
            scheduler = uiScheduler;
        }
        scheduler.runOnUiThread(() -> {
            final AcpChatController currentController;
            synchronized (this) {
                if (!enabled || generation != activeGeneration || controller == null) return;
                currentController = controller;
            }
            currentController.refreshTurnCheckpoints();
        });
    }

    private void scheduleTargetSdkRefresh() {
        final long activeGeneration;
        final UiScheduler scheduler;
        synchronized (this) {
            if (!enabled || controller == null || uiScheduler == null) return;
            activeGeneration = generation;
            scheduler = uiScheduler;
        }
        scheduler.runOnUiThread(() -> {
            final AcpChatController currentController;
            synchronized (this) {
                if (!enabled || generation != activeGeneration || controller == null) return;
                currentController = controller;
            }
            currentController.syncTargetSdkFromEditor();
        });
    }

    /** Caches the header project and sidebar model names; controller threads read the fields. */
    private void refreshActiveContext() {
        activeProjectName = resolveActiveProjectName();
        activeModelName = resolveActiveModelName();
    }

    /** The model document (for example {@code 猫儿少女.cmo3}) a conversation is bound to. */
    private String resolveActiveModelName() {
        try {
            final var cubism = context().cubism();
            return cubism.activeModelDocument()
                    .map(DocumentSnapshot::name)
                    .filter(name -> !name.isBlank())
                    .or(() ->
                            cubism.activeDocument().map(DocumentSnapshot::name).filter(name -> !name.isBlank()))
                    .or(() -> cubism.activeProject().map(ProjectSnapshot::name).filter(name -> !name.isBlank()))
                    .orElse(EMPTY_PROJECT);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException failure) {
            if (logger != null) {
                logger.warn("Turboism ACP failed to read active model name safely");
            }
            return EMPTY_PROJECT;
        }
    }

    private String resolveActiveProjectName() {
        try {
            final var cubism = context().cubism();
            return cubism.activeProject()
                    .map(ProjectSnapshot::name)
                    .filter(name -> !name.isBlank())
                    .or(() ->
                            cubism.activeDocument().map(DocumentSnapshot::name).filter(name -> !name.isBlank()))
                    .orElse(EMPTY_PROJECT);
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException failure) {
            if (logger != null) {
                logger.warn("Turboism ACP failed to read active project name safely");
            }
            return EMPTY_PROJECT;
        }
    }

    /** Starts first-open background work before the Agent frame claims foreground focus. */
    static void presentAgentWindow(final Runnable autoConnect, final Runnable showAndFocus) {
        if (autoConnect != null) autoConnect.run();
        Objects.requireNonNull(showAndFocus, "showAndFocus").run();
    }

    /** Opens pre-connection settings without touching MCP, ACP, or an agent session. */
    static void presentSettingsWindow(final Runnable showAndFocus) {
        Objects.requireNonNull(showAndFocus, "showAndFocus").run();
    }

    /**
     * Returns whether opening this target should start the first agent connection.
     *
     * <p>The Agent window connects immediately using the selected profile. The Settings window
     * remains available without starting an agent.</p>
     */
    static boolean shouldAutoConnect(final boolean agentWindow) {
        return agentWindow;
    }

    private void disposeUi() {
        final AcpChatController current;
        final AcpChatWindow currentWindow;
        synchronized (this) {
            enabled = false;
            generation++;
            current = controller;
            controller = null;
            currentWindow = window;
            window = null;
        }
        try (DisposableScope cleanup = new DisposableScope()) {
            cleanup.register(() -> disposeFrames(currentWindow));
            if (current != null) cleanup.register(current);
        } catch (Exception failure) {
            if (failure instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Turboism ACP UI disposal failed", failure);
        }
    }

    private void disposeFrames(final AcpChatWindow current) {
        if (current != null && !uiScheduler.runUiTeardown(current::dispose, Duration.ofSeconds(2))) {
            logger.warn("Turboism ACP window disposal deferred");
        }
    }

    private enum WindowTarget {
        AGENT,
        SETTINGS
    }
}
