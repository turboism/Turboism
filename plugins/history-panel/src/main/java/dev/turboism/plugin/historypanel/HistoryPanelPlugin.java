package dev.turboism.plugin.historypanel;

import dev.turboism.plugin.historypanel.service.HistoryPanelService;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.VerticalToolbarContribution;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Photoshop-style History pane plugin driven by a vertical tool-strip button.
 *
 * <p>Enable attaches a vertical History icon button to the Cubism main frame.
 * Clicking it toggles a toolbar flyout. Entry actions use snapshot-bound Undo/Redo
 * operations and remain unavailable when the reviewed host history service is absent.</p>
 *
 * <p>The pane refreshes from {@link HistoryLifecycleEvent.After}, {@link SelectionChangedEvent},
 * {@link ProjectDocumentLifecycleEvent.After}, and {@link ProjectFileLifecycleEvent.After} rather
 * than a fixed-delay poll: every host history change and document lifecycle transition already
 * produces an event, so a timer would only add latency and idle host reads.</p>
 */
public final class HistoryPanelPlugin implements TurboismPlugin {

    static final String TOGGLE_ACTION_ID = "history.panel.toggle";
    static final String PANEL_ID = "history.panel";
    static final String NAVIGATION_STATUS_ID = "history.panel.navigation";
    private static final String SEVERITY_WARNING = "WARNING";
    private static final String SEVERITY_ERROR = "ERROR";
    private static final String KEY_NAV_IDENTITY_UNAVAILABLE = "history.panel.navigation.identity-unavailable";
    private static final String KEY_NAV_IN_PROGRESS = "history.panel.navigation.in-progress";
    private static final String KEY_NAV_ENTRY_MISSING = "history.panel.navigation.entry-missing";
    private static final String KEY_NAV_BINDING_CHANGED = "history.panel.navigation.binding-changed";
    private static final String KEY_NAV_STOPPED_STALE = "history.panel.navigation.stopped-stale";
    private static final String KEY_NAV_STOPPED_PARTIAL = "history.panel.navigation.stopped-partial";
    private static final String KEY_NAV_STOPPED_UNAVAILABLE = "history.panel.navigation.stopped-unavailable";
    private static final String KEY_NAV_STOPPED_FAILED = "history.panel.navigation.stopped-failed";
    private static final int INITIAL_MOVE_BATCH_SIZE = 2;
    private static final int MAX_MOVE_BATCH_SIZE = 8;
    private static final long MOVE_BATCH_BUDGET_NANOS = Duration.ofMillis(32).toNanos();
    private static final Duration UI_TEARDOWN_TIMEOUT = Duration.ofSeconds(2);
    private static final String MOVE_STOPPED = "History navigation stopped: ";
    private static final String UNKNOWN_MOVE_DIAGNOSTIC = "unknown";

    private final AtomicBoolean navigating = new AtomicBoolean();
    private final AtomicReference<ActiveNavigation> activeNavigation = new AtomicReference<>();
    private final AtomicBoolean refreshing = new AtomicBoolean();
    private final AtomicBoolean refreshRequested = new AtomicBoolean();
    private PluginContext context;
    private PluginLogger logger;
    private dev.turboism.sdk.i18n.PluginLocalization localization;
    private volatile UiScheduler uiScheduler;
    private Registration panelRegistration;
    private final java.util.List<Registration> panelSubscriptions = new java.util.ArrayList<>();
    private volatile HistoryPanelService panelService;
    private boolean panelVisible;

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.localization = context.localization();
        this.uiScheduler = context.uiScheduler();
        logger.info("HistoryPanelPlugin initialized");
    }

    @Override
    public void enable() {
        try {
            context.disposableScope()
                    .register(registerAction(
                            TOGGLE_ACTION_ID, localization.text("history.panel.title"), ignored -> toggle()));
            context.disposableScope()
                    .register(context.services()
                            .require(UiHostCapabilityService.class)
                            .contributeVerticalToolbar(new VerticalToolbarContribution(
                                    HistoryPanelService.TOOLBAR_ID,
                                    List.of(new VerticalToolbarContribution.ToolButton(
                                            HistoryPanelService.TOOLBAR_BUTTON_ID,
                                            "icons/history.png",
                                            localization.text("history.button.tooltip"),
                                            TOGGLE_ACTION_ID)),
                                    VerticalToolbarContribution.VerticalSide.RIGHT)));
        } catch (RuntimeException failure) {
            closeDisposableScopeQuietly();
            throw failure;
        }
        logger.info("HistoryPanelPlugin enabled: vertical History tool-strip enrolled in disposable scope");
    }

    /**
     * Refreshes the open pane after a host history change.
     *
     * <p>Registered dynamically only while the pane is open so a closed pane neither activates
     * {@code Before}/{@code After} observation demand nor triggers idle refresh checks.</p>
     *
     * @param event the event
     */
    public void onHistoryLifecycle(final HistoryLifecycleEvent.After event) {
        refreshPanel();
    }

    /**
     * Refreshes the open pane after the active document or selection changed.
     *
     * @param event the event
     */
    public void onSelectionChanged(final SelectionChangedEvent event) {
        refreshPanel();
    }

    /**
     * Refreshes the open pane after a successful document switch, open, create, or close event.
     *
     * @param event the settled document lifecycle event
     */
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent.After event) {
        if (!event.succeeded()) {
            return;
        }
        final ProjectDocumentLifecycleEvent.Operation operation = event.operation();
        if (operation == ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE
                || operation == ProjectDocumentLifecycleEvent.Operation.OPEN
                || operation == ProjectDocumentLifecycleEvent.Operation.CREATE
                || operation == ProjectDocumentLifecycleEvent.Operation.CLOSE) {
            refreshPanel();
        }
    }

    /**
     * Refreshes the open pane after a successful project-file open, create, or close event.
     *
     * @param event the settled project-file lifecycle event
     */
    public void onProjectFileLifecycle(final ProjectFileLifecycleEvent.After event) {
        final ProjectFileOperationResult result = event.result();
        if (!result.succeeded()) {
            return;
        }
        final ProjectFileOperationType operation = result.request().operation();
        if (operation == ProjectFileOperationType.OPEN
                || operation == ProjectFileOperationType.CREATE
                || operation == ProjectFileOperationType.CLOSE) {
            refreshPanel();
        }
    }

    private void refreshPanel() {
        refreshRequested.set(true);
        while (!navigating.get() && refreshRequested.get() && refreshing.compareAndSet(false, true)) {
            try {
                refreshRequested.set(false);
                final HistoryPanelService service = panelService;
                if (service != null) {
                    service.refreshNow();
                }
            } finally {
                refreshing.set(false);
            }
        }
    }

    private void toggle() {
        if (panelVisible) {
            dismissPanel();
        } else {
            showPanel();
        }
    }

    private void showPanel() {
        if (panelVisible) {
            return;
        }
        panelVisible = true;
        registerMoveAction();
        if (panelRegistration == null) {
            try {
                final HistoryPanelService service = new HistoryPanelService(
                        context.cubism().history(),
                        context.services().require(UiHostCapabilityService.class),
                        taskScheduler(),
                        logger,
                        localization);
                // Event-driven mode: history, document, file, and selection lifecycle events drive the refresh.
                panelRegistration = service.enable();
                panelService = service;
            } catch (RuntimeException failure) {
                // A previous incomplete close may have left the panel contributed;
                // fall through to activation so the toggle still works.
                logger.warn("History panel contribution retried safely: " + failure.getMessage());
            }
        }
        registerPanelSubscriptions();
        logger.info("History panel toggled on (floating)");
    }

    /**
     * Resolves the bounded task scheduler seam; null (safe mode) leaves the pane
     * usable with the initial refresh and no polling.
     */
    private dev.turboism.sdk.task.PluginTaskScheduler taskScheduler() {
        final dev.turboism.sdk.task.PluginTaskScheduler scheduler = context.tasks();
        if (!scheduler.isAvailable()) {
            logger.warn("History panel task scheduler unavailable; pane shows without polling");
            return null;
        }
        return scheduler;
    }

    private void dismissPanel() {
        cancelActiveNavigation();
        if (!panelVisible) {
            return;
        }
        panelVisible = false;
        panelService = null;
        unregisterPanelSubscriptions();
        unregisterMoveAction();
        final Registration current = panelRegistration;
        panelRegistration = null;
        if (current != null) {
            try {
                current.close();
            } catch (RuntimeException failure) {
                // Host teardown of a floating frame can fail partially; the pane
                // is still dismissed from the toggle state.
                logger.warn("History panel close failed safely: " + failure.getMessage());
            }
        }
        logger.info("History panel toggled off");
    }

    private Registration moveActionRegistration;

    private synchronized void registerMoveAction() {
        if (moveActionRegistration != null) {
            return;
        }
        moveActionRegistration = registerInternalWidgetAction(
                HistoryPanelService.MOVE_ACTION_ID, localization.text("history.panel.title"), this::handleMoveAction);
    }

    private void handleMoveAction(final ActionRegistry.ActionContext actionContext) {
        final HistoryPanelService sourcePanel = panelService;
        if (sourcePanel == null || actionContext == null) {
            return;
        }
        final Optional<String> sourceId = actionContext.uiEvent().map(UiActionEvent::sourceId);
        if (sourceId.isEmpty()) {
            return;
        }
        final Optional<String> targetEntryId = HistoryPanelService.decodeToggleEntryId(sourceId.orElseThrow());
        if (targetEntryId.isEmpty()) {
            return;
        }
        final Optional<HistorySnapshot> rendered = sourcePanel.renderedSnapshot();
        if (rendered.isEmpty()) {
            return;
        }
        final HistorySnapshot snapshot = rendered.orElseThrow();
        if (snapshot.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return;
        }
        final List<HistoryEntry> entries = snapshot.entries();
        final List<String> expectedSequence = new ArrayList<>(entries.size());
        final String wantedId = targetEntryId.orElseThrow();
        int targetIndex = -1;
        for (int index = 0; index < entries.size(); index++) {
            final HistoryEntry entry = entries.get(index);
            final Optional<HistoryEntryId> id = entry.entryId();
            if (id.isEmpty()) {
                logger.warn("History navigation disabled: stable entry identity unavailable");
                notifyNavigationStatus(SEVERITY_WARNING, KEY_NAV_IDENTITY_UNAVAILABLE);
                return;
            }
            final String value = id.orElseThrow().value();
            expectedSequence.add(value);
            if (targetIndex < 0 && wantedId.equals(value)) {
                targetIndex = entry.index();
            }
        }
        if (targetIndex < 0) {
            logger.warn("History navigation rejected: target entry not found in rendered snapshot");
            notifyNavigationStatus(SEVERITY_WARNING, KEY_NAV_ENTRY_MISSING);
            refreshPanel();
            return;
        }
        navigate(sourcePanel, context.cubism().history(), snapshot, expectedSequence, targetIndex);
    }

    /**
     * Executes multi-step history jumps across event-driven EDT slices so Cubism can process
     * input and repaint between adaptive 32ms-budgeted batches.
     */
    private void navigate(
            final HistoryPanelService sourcePanel,
            final CubismHistory history,
            final HistorySnapshot expected,
            final List<String> expectedSequence,
            final int entryIndex) {
        if (panelService != sourcePanel) {
            return;
        }
        boolean replacing = false;
        if (!navigating.compareAndSet(false, true)) {
            if (!trySupersedeActiveNavigation(sourcePanel)) {
                logger.warn("History navigation skipped: another navigation is already in progress");
                notifyNavigationStatus(SEVERITY_WARNING, KEY_NAV_IN_PROGRESS);
                return;
            }
            replacing = true;
        }
        boolean handedOff = false;
        try {
            if (panelService != sourcePanel) {
                return;
            }
            final HistorySnapshot current = history.snapshot();
            if (!matchesBinding(expected, expectedSequence, current, replacing)) {
                logger.warn("History navigation rejected: snapshot binding changed");
                notifyNavigationStatus(SEVERITY_WARNING, KEY_NAV_BINDING_CHANGED);
                return;
            }
            final int target = entryIndex < current.position() ? entryIndex : entryIndex + 1;
            if (current.position() == target) {
                return;
            }
            final ActiveNavigation navigation = new ActiveNavigation(sourcePanel, history, target);
            activeNavigation.set(navigation);
            handedOff = true;
            runNavigationSlice(navigation, current, INITIAL_MOVE_BATCH_SIZE);
        } finally {
            if (!handedOff) {
                navigating.set(false);
                refreshPanel();
            }
        }
    }

    private boolean trySupersedeActiveNavigation(final HistoryPanelService sourcePanel) {
        final ActiveNavigation existing = activeNavigation.get();
        if (existing == null || existing.sourcePanel != sourcePanel) {
            return false;
        }
        if (!existing.trySupersede(logger)) {
            return false;
        }
        activeNavigation.compareAndSet(existing, null);
        return true;
    }

    private void runNavigationSlice(
            final ActiveNavigation navigation, final HistorySnapshot current, final int batchSize) {
        navigation.clearPendingContinuation(logger);
        if (!navigation.beginSlice()) {
            finishNavigation(navigation, false);
            return;
        }
        boolean scheduleNext = false;
        HistorySnapshot nextSnapshot = null;
        int nextBatchSize = INITIAL_MOVE_BATCH_SIZE;
        try {
            if (navigation.isCancelled()
                    || panelService != navigation.sourcePanel
                    || current.position() == navigation.target) {
                finishNavigation(navigation, false);
                return;
            }
            final int remaining = navigation.target - current.position();
            final int count = Math.min(batchSize, Math.abs(remaining));
            final int next = current.position() + Integer.signum(remaining) * count;
            final long started = System.nanoTime();
            final HistoryMoveResult result;
            try {
                result = navigation.history.moveTo(current, next);
            } catch (RuntimeException failure) {
                finishNavigation(navigation, false);
                throw failure;
            }
            if (result.outcome() != HistoryMoveResult.Outcome.MOVED
                    || result.snapshot().position() != next) {
                logger.warn(MOVE_STOPPED + result.diagnosticId().orElse(UNKNOWN_MOVE_DIAGNOSTIC));
                if (!navigation.isCancelled()) {
                    notifyMoveStopped(result.outcome());
                }
                finishNavigation(navigation, false);
                return;
            }
            final long elapsed = Math.max(1L, System.nanoTime() - started);
            nextBatchSize =
                    (int) Math.max(1L, Math.min(MAX_MOVE_BATCH_SIZE, MOVE_BATCH_BUDGET_NANOS * count / elapsed));
            nextSnapshot = result.snapshot();
            if (nextSnapshot.position() == navigation.target
                    || navigation.isCancelled()
                    || panelService != navigation.sourcePanel) {
                finishNavigation(navigation, false);
                return;
            }
            scheduleNext = true;
        } finally {
            navigation.endSlice();
        }
        if (scheduleNext) {
            scheduleNextNavigationSlice(navigation, nextSnapshot, nextBatchSize);
        }
    }

    private void scheduleNextNavigationSlice(
            final ActiveNavigation navigation, final HistorySnapshot nextSnapshot, final int nextBatchSize) {
        try {
            final UiScheduler scheduler = uiSchedulerForDispatch();
            final Registration handle = scheduler == null
                    ? null
                    : scheduler.runOnUiThread(() -> runNavigationSlice(navigation, nextSnapshot, nextBatchSize));
            if (handle == null) {
                if (!navigation.isFinished()) {
                    logger.warn("History navigation continuation rejected: UI scheduler returned null registration");
                    if (!navigation.isCancelled()) {
                        notifyNavigationStatus(SEVERITY_ERROR, KEY_NAV_STOPPED_FAILED);
                    }
                    finishNavigation(navigation, false);
                }
                return;
            }
            navigation.setPendingContinuation(handle, logger);
        } catch (RuntimeException failure) {
            logger.warn("History navigation continuation rejected: " + failure.getMessage());
            if (!navigation.isCancelled()) {
                notifyNavigationStatus(SEVERITY_ERROR, KEY_NAV_STOPPED_FAILED);
            }
            finishNavigation(navigation, false);
        }
    }

    private UiScheduler uiSchedulerForDispatch() {
        final UiScheduler cached = uiScheduler;
        return cached != null ? cached : context.uiScheduler();
    }

    private void finishNavigation(final ActiveNavigation navigation, final boolean marshalRefreshToEdt) {
        if (!navigation.markFinished()) {
            return;
        }
        navigation.closePendingContinuationQuietly(logger);
        activeNavigation.compareAndSet(navigation, null);
        navigating.set(false);
        if (marshalRefreshToEdt && !SwingUtilities.isEventDispatchThread()) {
            marshalRefreshPanelOnEdt();
        } else {
            refreshPanel();
        }
    }

    private void marshalRefreshPanelOnEdt() {
        final UiScheduler scheduler = uiScheduler;
        if (scheduler == null) {
            return;
        }
        try {
            scheduler.runUiTeardown(this::refreshPanel, UI_TEARDOWN_TIMEOUT);
        } catch (RuntimeException failure) {
            logger.warn("History navigation cancel refresh dispatch failed safely: " + failure.getMessage());
        }
    }

    private void cancelActiveNavigation() {
        final ActiveNavigation current = activeNavigation.getAndSet(null);
        if (current != null) {
            current.cancel(logger);
            finishNavigation(current, true);
        }
    }

    private void notifyMoveStopped(final HistoryMoveResult.Outcome outcome) {
        switch (outcome) {
            case REJECTED_STALE -> notifyNavigationStatus(SEVERITY_WARNING, KEY_NAV_STOPPED_STALE);
            case UNAVAILABLE -> notifyNavigationStatus(SEVERITY_ERROR, KEY_NAV_STOPPED_UNAVAILABLE);
            case FAILED_UNKNOWN_POSITION -> notifyNavigationStatus(SEVERITY_ERROR, KEY_NAV_STOPPED_FAILED);
            case PARTIAL_MOVE, INVALID_POSITION, NO_CHANGE, MOVED ->
                notifyNavigationStatus(SEVERITY_WARNING, KEY_NAV_STOPPED_PARTIAL);
        }
    }

    private void notifyNavigationStatus(final String severity, final String messageKey) {
        try {
            final UiHostCapabilityService uiHost = context.services().require(UiHostCapabilityService.class);
            if (!uiHost.isAvailable()) {
                logger.warn("History navigation status notification skipped: UI host unavailable");
                return;
            }
            uiHost.notifyStatus(new StatusNotification(NAVIGATION_STATUS_ID, severity, localization.text(messageKey)));
        } catch (RuntimeException failure) {
            logger.warn("History navigation status notification failed safely: " + failure.getMessage());
        }
    }

    private static boolean matchesBinding(
            final HistorySnapshot expected,
            final List<String> expectedSequence,
            final HistorySnapshot current,
            final boolean allowRevisionAdvance) {
        if (current.availability() != HistorySnapshot.Availability.AVAILABLE
                || current.generation() != expected.generation()
                || (!allowRevisionAdvance && current.revision() != expected.revision())
                || !current.documentBindingId().equals(expected.documentBindingId())
                || !current.managerBindingId().equals(expected.managerBindingId())
                || current.entries().size() != expectedSequence.size()) {
            return false;
        }
        for (int index = 0; index < expectedSequence.size(); index++) {
            final String currentId =
                    current.entries().get(index).entryId().map(id -> id.value()).orElse(null);
            if (!expectedSequence.get(index).equals(currentId)) {
                return false;
            }
        }
        return true;
    }

    private synchronized void registerPanelSubscriptions() {
        unregisterPanelSubscriptions();
        panelSubscriptions.add(
                context.eventBus().subscribe(HistoryLifecycleEvent.After.class, this::onHistoryLifecycle));
        panelSubscriptions.add(context.eventBus().subscribe(SelectionChangedEvent.class, this::onSelectionChanged));
        panelSubscriptions.add(context.eventBus()
                .subscribe(ProjectDocumentLifecycleEvent.After.class, this::onProjectDocumentLifecycle));
        panelSubscriptions.add(
                context.eventBus().subscribe(ProjectFileLifecycleEvent.After.class, this::onProjectFileLifecycle));
    }

    private synchronized void unregisterPanelSubscriptions() {
        for (final Registration registration : panelSubscriptions) {
            try {
                registration.close();
            } catch (RuntimeException failure) {
                logger.warn("History panel subscription close failed safely: " + failure.getMessage());
            }
        }
        panelSubscriptions.clear();
    }

    private synchronized void unregisterMoveAction() {
        final Registration registration = moveActionRegistration;
        moveActionRegistration = null;
        if (registration != null) {
            registration.close();
        }
    }

    private void closeDisposableScopeQuietly() {
        try {
            context.disposableScope().close();
        } catch (Exception closeFailure) {
            logger.warn("HistoryPanelPlugin enable rollback close failed: " + closeFailure.getMessage());
        }
    }

    @Override
    public void disable() {
        cancelActiveNavigation();
        dismissPanel();
        logger.info("HistoryPanelPlugin disabled");
    }

    @Override
    public void shutdown() {
        logger.info("HistoryPanelPlugin shutdown");
    }

    private Registration registerAction(
            final String id, final String label, final Consumer<ActionRegistry.ActionContext> handler) {
        return context.actions().register(id, ActionRegistry.Action.of(id, label, null, handler));
    }

    private Registration registerInternalWidgetAction(
            final String id, final String label, final Consumer<ActionRegistry.ActionContext> handler) {
        return context.actions().register(id, ActionRegistry.Action.internalWidget(id, label, handler));
    }

    private static final class ActiveNavigation {

        private final HistoryPanelService sourcePanel;
        private final CubismHistory history;
        private final int target;
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean finished = new AtomicBoolean();
        private final AtomicBoolean executingSlice = new AtomicBoolean();
        private final AtomicReference<Registration> pendingContinuation = new AtomicReference<>();

        private ActiveNavigation(final HistoryPanelService sourcePanel, final CubismHistory history, final int target) {
            this.sourcePanel = sourcePanel;
            this.history = history;
            this.target = target;
        }

        private boolean isCancelled() {
            return cancelled.get();
        }

        private boolean isFinished() {
            return finished.get();
        }

        private boolean markFinished() {
            return finished.compareAndSet(false, true);
        }

        private boolean beginSlice() {
            if (!executingSlice.compareAndSet(false, true)) {
                return false;
            }
            if (cancelled.get() || finished.get()) {
                executingSlice.set(false);
                return false;
            }
            return true;
        }

        private void endSlice() {
            executingSlice.set(false);
        }

        private boolean trySupersede(final PluginLogger logger) {
            if (!executingSlice.compareAndSet(false, true)) {
                return false;
            }
            try {
                if (!finished.compareAndSet(false, true)) {
                    return false;
                }
                cancelled.set(true);
                closePendingContinuationQuietly(logger);
                return true;
            } finally {
                executingSlice.set(false);
            }
        }

        private void clearPendingContinuation(final PluginLogger logger) {
            closePendingContinuationQuietly(logger);
        }

        private void setPendingContinuation(final Registration handle, final PluginLogger logger) {
            if (handle == null) {
                return;
            }
            if (cancelled.get() || finished.get()) {
                closeQuietly(handle, logger);
                return;
            }
            final Registration previous = pendingContinuation.getAndSet(handle);
            if (previous != null && previous != handle) {
                closeQuietly(previous, logger);
            }
            if (cancelled.get() || finished.get()) {
                closePendingContinuationQuietly(logger);
            }
        }

        private void cancel(final PluginLogger logger) {
            cancelled.set(true);
            closePendingContinuationQuietly(logger);
        }

        private void closePendingContinuationQuietly(final PluginLogger logger) {
            final Registration handle = pendingContinuation.getAndSet(null);
            if (handle != null) {
                closeQuietly(handle, logger);
            }
        }

        private static void closeQuietly(final Registration handle, final PluginLogger logger) {
            try {
                handle.close();
            } catch (RuntimeException failure) {
                if (logger != null) {
                    logger.warn("History navigation continuation close failed safely: " + failure.getMessage());
                }
            }
        }
    }
}
