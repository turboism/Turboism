package dev.turboism.plugin.recentpreview;

import dev.turboism.plugin.recentpreview.cache.PreviewCacheIndex;
import dev.turboism.plugin.recentpreview.cache.PreviewCacheWriteResult;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewContributionService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewDeletedEvent;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewRenderer;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureService;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.UiScheduler;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;

/**
 * Recent-file preview thumbnail plugin: captures a bounded preview when a model is
 * opened or saved, keeps PNGs plus a no-path index in plugin-confined cache storage,
 * and contributes popup content (thumbnail + file name / last edit time) to
 * the host Recent Files hover bridge. All host services are optional: an unavailable
 * service logs a warning and the plugin degrades to no capture/no popup.
 *
 * <p>Document open, save and active-document switches arrive as
 * {@link ProjectDocumentLifecycleEvent} and {@link ProjectFileLifecycleEvent} states, and AWT input
 * idle callbacks gate captures so rendering never collides with active canvas gestures.</p>
 */
public final class RecentPreviewPlugin implements CubismPlugin {

    private PluginContext context;
    private UiScheduler uiScheduler;
    private RecentPreviewController controller;
    private PreviewCacheIndex cacheIndex;
    private RecentPreviewRendererImpl renderer;
    private Registration contribution;
    private Registration deletionRegistration;
    private volatile boolean enabled;
    private volatile Optional<String> fileNameHint = Optional.empty();
    private static final String LOADING_TEXT_KEY = "preview.loading";
    private static final String DEFAULT_LOADING_TEXT = "Loading preview…";
    private static final int MAX_REPLAY_ENTRIES = 12;
    private static final String CAPTURE_WORKER_THREAD_NAME = "recent-preview-capture";

    private static final int ACTIVE_MOUSE_BUTTON_MASK =
            InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON2_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK;

    private static final long EDITING_INPUT_MASK =
            AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.WINDOW_FOCUS_EVENT_MASK;
    private final AWTEventListener editingInput = this::onEditingInput;
    private final Set<Integer> pressedKeys = ConcurrentHashMap.newKeySet();
    private final Map<RecentFileId, Long> dirtyFileEpochs = new ConcurrentHashMap<>();
    private final AtomicLong deferredGeneration = new AtomicLong();
    private volatile int activeMouseButtons;
    private volatile DeferredCapture pendingDeferredCapture;
    private boolean captureDispatched;
    private volatile ExecutorService captureWorker;
    private volatile CompletionStage<Void> preloadStage = CompletableFuture.completedStage(null);
    private volatile String activeDocumentName;
    private volatile RecentFileId activeFileId;
    private long dirtySequence;
    private long activeDocumentDirtyEpoch;

    private record DeferredCapture(long generation, String name, Optional<String> hint) {}

    @Override
    public void init(final PluginContext context) {
        this.context = Objects.requireNonNull(context, "context");
        this.uiScheduler = context.uiScheduler();
        cacheIndex = new PreviewCacheIndex(context.storage());
        controller = new RecentPreviewController(
                context.services().find(RecentFileService.class).orElseGet(RecentFileService::unavailable),
                context.services()
                        .find(ScreenshotCaptureService.class)
                        .orElseGet(ScreenshotCaptureService::unavailable),
                cacheIndex,
                this::publishCaptured,
                this::publishDeleted);
        renderer =
                new RecentPreviewRendererImpl(controller, this::requestCapture, context.logger(), loadingText(context));
        context.disposableScope().register(() -> closeContribution());
        context.logger().info("Recent Preview plugin initialized");
    }

    @Override
    public void enable() {
        requireContext();
        if (enabled) return;
        enabled = true;
        synchronized (this) {
            activeMouseButtons = 0;
            pressedKeys.clear();
            captureDispatched = false;
        }
        captureWorker = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, CAPTURE_WORKER_THREAD_NAME);
            thread.setDaemon(true);
            return thread;
        });
        // The listener stays registered for the whole enabled lifetime so deferred captures
        // postpone cleanly while the user is actively interacting with the canvas.
        Toolkit.getDefaultToolkit().addAWTEventListener(editingInput, EDITING_INPUT_MASK);
        controller.enable();
        preloadStage = controller.preload().whenComplete((ignored, failure) -> {
            if (!enabled) return;
            publishCachedPreviews();
            refreshPopup();
        });
        contributeRenderer();
        provideCacheDeletion();
    }

    @Override
    public void disable() {
        if (!enabled && contribution == null) {
            return;
        }
        enabled = false;
        Toolkit.getDefaultToolkit().removeAWTEventListener(editingInput);
        preloadStage = CompletableFuture.completedStage(null);
        cancelSavedPreview();
        stopCaptureWorker();
        closeContribution();
        closeDeletionRegistration();
        if (controller != null) controller.disable();
        if (renderer != null) renderer.clearTransientState();
        fileNameHint = Optional.empty();
        synchronized (this) {
            dirtyFileEpochs.clear();
            activeDocumentName = null;
            activeFileId = null;
            activeDocumentDirtyEpoch = 0L;
        }
    }

    @Override
    public void shutdown() {
        disable();
        renderer = null;
        controller = null;
        cacheIndex = null;
        uiScheduler = null;
        context = null;
    }

    boolean isEnabled() {
        return enabled;
    }

    /** True while a deferred open/save capture is still armed or running; test hook for ordering assertions. */
    boolean hasPendingDeferredCapture() {
        return pendingDeferredCapture != null;
    }

    // --- ProjectFileLifecycleEvent ------------------------------------------

    /**
     * Captures the pending file-name hint before a model open or save operation completes.
     *
     * @param event the pre-operation project file lifecycle event
     */
    @SubscribeEvent
    public void onProjectFileBefore(final ProjectFileLifecycleEvent.Before event) {
        if (event == null || event.operation().kind() != ProjectContentKind.MODEL) {
            return;
        }
        final ProjectFileOperation operation = event.operation();
        if (operation.operation() == ProjectFileOperationType.OPEN
                || operation.operation() == ProjectFileOperationType.SAVE) {
            fileNameHint =
                    operation.fileName().isPresent() ? operation.fileName() : Optional.of(operation.displayName());
        }
    }

    /**
     * Schedules an idle-safe preview capture when a model open or save operation completes.
     *
     * @param event the project file lifecycle event
     */
    @SubscribeEvent
    public void onProjectFileLifecycle(final ProjectFileLifecycleEvent.On event) {
        if (!enabled || event == null || event.operation().kind() != ProjectContentKind.MODEL) {
            return;
        }
        final ProjectContentSnapshot model = event.content();
        final ProjectFileOperationType operation = event.operation().operation();
        if (operation == ProjectFileOperationType.OPEN) {
            // Opening is as interactive as saving: an immediate render would collide with the
            // user's first gesture on the fresh canvas, so it waits for the same idle gate.
            noteActiveDocumentSwitch(model.name());
            deferSavedPreview(model.name(), fileNameHint);
        } else if (operation == ProjectFileOperationType.SAVE) {
            deferSavedPreview(model.name(), fileNameHint);
        }
    }

    /**
     * Marks the active document visually dirty after a committed Undo-history transition so the
     * next save refreshes its cached thumbnail.
     *
     * @param event the history lifecycle event
     */
    @SubscribeEvent
    public void onHistoryLifecycle(final HistoryLifecycleEvent event) {
        if (!enabled || !(event instanceof HistoryLifecycleEvent.After after) || !after.succeeded()) {
            return;
        }
        switch (after.kind()) {
            case RECORD, UNDO, REDO, MOVE_TO, TRANSACTION -> markActiveDocumentDirty();
        }
    }

    /**
     * Schedules one idle-safe preview after a document-level lifecycle change.
     *
     * <p>The event carries a document identity rather than a file name, so the capture resolves the
     * recent-file entry from the identity the controller observes. A switched or saved document
     * therefore refreshes its thumbnail even when no model-file hook fired.</p>
     *
     * @param event the event
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (!enabled || !(event instanceof ProjectDocumentLifecycleEvent.After after) || !after.succeeded()) {
            return;
        }
        if (after.operation() == ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE
                || after.operation() == ProjectDocumentLifecycleEvent.Operation.OPEN) {
            after.documentId().ifPresent(this::noteActiveDocumentSwitch);
            deferDocumentPreview(after.documentId());
            return;
        }
        if (after.operation() == ProjectDocumentLifecycleEvent.Operation.SAVE) {
            deferDocumentPreview(after.documentId());
        }
    }

    /**
     * Arms the idle-safe capture for one document identity transition.
     *
     * <p>An identity the controller cannot resolve leaves any already-armed capture untouched, so a
     * document the recent list does not know never cancels a pending capture for one it does.</p>
     */
    private void deferDocumentPreview(final java.util.Optional<String> documentId) {
        if (!enabled || documentId.isEmpty()) {
            return;
        }
        deferSavedPreview(documentId.orElseThrow(), Optional.empty());
    }

    /**
     * Replays cached previews when dependent plugins finish loading after this plugin enabled.
     *
     * @param event the plugin lifecycle event
     */
    @SubscribeEvent
    public void onPluginLifecycle(final PluginLifecycleEvent event) {
        if (!enabled
                || event == null
                || event.phase() != PluginLifecycleEvent.Phase.LOAD
                || event.outcome() != PluginLifecycleEvent.Outcome.SUCCEEDED) {
            return;
        }
        final ExecutorService worker = captureWorker;
        if (worker != null && !worker.isShutdown()) {
            try {
                worker.execute(this::replayCachedPreviews);
            } catch (RuntimeException ignoredRejection) {
                // Plugin is disabling; replay is no longer needed.
            }
        }
    }

    /** Coalesces saves and opens and dispatches capture once no mouse button or key is held. */
    private synchronized void deferSavedPreview(final String name, final Optional<String> hint) {
        if (!enabled) return;
        final DeferredCapture previous = pendingDeferredCapture;
        final Optional<String> effectiveHint = hint.isPresent()
                ? hint
                : (previous != null && Objects.equals(previous.name(), name) ? previous.hint() : Optional.empty());
        final long generation = deferredGeneration.incrementAndGet();
        pendingDeferredCapture = new DeferredCapture(generation, name, effectiveHint);
        dispatchPendingCaptureLocked();
    }

    private synchronized void noteActiveDocumentSwitch(final String name) {
        if (name == null || name.isBlank()) {
            return;
        }
        if (!Objects.equals(activeDocumentName, name)) {
            activeDocumentName = name;
            activeFileId = null;
            activeDocumentDirtyEpoch = 0L;
        }
    }

    private synchronized void markActiveDocumentDirty() {
        if (!enabled) {
            return;
        }
        final long epoch = ++dirtySequence;
        activeDocumentDirtyEpoch = epoch;
        final RecentFileId currentId = activeFileId;
        if (currentId != null) {
            dirtyFileEpochs.put(currentId, epoch);
        }
    }

    private synchronized long captureDirtyEpoch(final RecentFileId id, final String captureName) {
        if (activeDocumentName == null || Objects.equals(activeDocumentName, captureName)) {
            activeDocumentName = captureName;
            activeFileId = id;
            if (activeDocumentDirtyEpoch > 0L) {
                dirtyFileEpochs.merge(id, activeDocumentDirtyEpoch, Math::max);
            }
        }
        return dirtyFileEpochs.getOrDefault(id, 0L);
    }

    private synchronized void clearDirtyIfUnchanged(final RecentFileId id, final long capturedDirtyEpoch) {
        final Long current = dirtyFileEpochs.get(id);
        if (current != null && current <= capturedDirtyEpoch) {
            dirtyFileEpochs.remove(id);
        }
        if (id.equals(activeFileId) && activeDocumentDirtyEpoch <= capturedDirtyEpoch) {
            activeDocumentDirtyEpoch = 0L;
        }
    }

    /** Tracks held buttons/keys and triggers any pending capture on release or focus loss. */
    void onEditingInput(final AWTEvent event) {
        if (event instanceof WindowEvent windowEvent) {
            if (windowEvent.getID() == WindowEvent.WINDOW_LOST_FOCUS) {
                synchronized (this) {
                    activeMouseButtons = 0;
                    pressedKeys.clear();
                    dispatchPendingCaptureLocked();
                }
            }
            return;
        }
        if (event instanceof MouseEvent mouseEvent) {
            final int id = mouseEvent.getID();
            if (id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED) {
                synchronized (this) {
                    activeMouseButtons = mouseEvent.getModifiersEx() & ACTIVE_MOUSE_BUTTON_MASK;
                    if (id == MouseEvent.MOUSE_RELEASED) {
                        dispatchPendingCaptureLocked();
                    }
                }
            }
        } else if (event instanceof KeyEvent keyEvent) {
            final int id = keyEvent.getID();
            if (id == KeyEvent.KEY_PRESSED) {
                synchronized (this) {
                    pressedKeys.add(keyEvent.getKeyCode());
                }
            } else if (id == KeyEvent.KEY_RELEASED) {
                synchronized (this) {
                    pressedKeys.remove(keyEvent.getKeyCode());
                    dispatchPendingCaptureLocked();
                }
            }
        }
    }

    /** True when any mouse button or key is currently held down. */
    private boolean isInputActive() {
        return activeMouseButtons != 0 || !pressedKeys.isEmpty();
    }

    private void dispatchPendingCaptureLocked() {
        if (!enabled || captureDispatched || pendingDeferredCapture == null || isInputActive()) {
            return;
        }
        final ExecutorService worker = captureWorker;
        final RecentPreviewController current = controller;
        if (worker == null || worker.isShutdown() || current == null) {
            pendingDeferredCapture = null;
            return;
        }
        captureDispatched = true;
        try {
            worker.execute(() -> runDeferredCapture(current));
        } catch (RuntimeException rejected) {
            captureDispatched = false;
            pendingDeferredCapture = null;
        }
    }

    /** Refreshes recent files and dispatches capture off the EDT so pre-save hits never touch the EDT. */
    private void runDeferredCapture(final RecentPreviewController current) {
        final DeferredCapture capture;
        synchronized (this) {
            captureDispatched = false;
            capture = pendingDeferredCapture;
            if (!enabled || capture == null || isInputActive()) {
                return;
            }
        }
        final List<RecentFileSummary> files = current.refreshFiles();
        synchronized (this) {
            if (!enabled) {
                return;
            }
            if (!Objects.equals(pendingDeferredCapture, capture)) {
                dispatchPendingCaptureLocked();
                return;
            }
            if (isInputActive()) {
                return;
            }
            pendingDeferredCapture = null;
        }
        RecentPreviewController.resolveIdIn(files, capture.name(), capture.hint())
                .ifPresent(id -> {
                    final long observedDirtyEpoch = captureDirtyEpoch(id, capture.name());
                    doCapture(id, observedDirtyEpoch == 0L, observedDirtyEpoch);
                });
    }

    private synchronized void cancelSavedPreview() {
        deferredGeneration.incrementAndGet();
        activeMouseButtons = 0;
        pressedKeys.clear();
        pendingDeferredCapture = null;
        captureDispatched = false;
    }

    private void stopCaptureWorker() {
        final ExecutorService active = captureWorker;
        captureWorker = null;
        if (active != null) {
            active.shutdownNow();
        }
    }

    // --- capture + popup refresh ---------------------------------------------

    private void requestCapture(final RecentFileId id) {
        if (SwingUtilities.isEventDispatchThread()) {
            // Never run the host capture inline inside the popup render; let the
            // popup show immediately and refresh it when the capture completes.
            dispatchToUiThread(() -> doCapture(id, false, dirtyFileEpochs.getOrDefault(id, 0L)));
        } else {
            doCapture(id, false, dirtyFileEpochs.getOrDefault(id, 0L));
        }
    }

    private void dispatchToUiThread(final Runnable work) {
        final UiScheduler scheduler = uiScheduler;
        if (scheduler == null) {
            return;
        }
        try {
            scheduler.runOnUiThread(() -> {
                if (enabled) {
                    work.run();
                }
            });
        } catch (IllegalStateException fenced) {
            final PluginContext current = context;
            if (current != null) {
                current.logger().warn("Recent preview UI dispatch skipped: plugin generation is closed");
            }
        }
    }

    private void doCapture(final RecentFileId id, final boolean dedupe, final long capturedDirtyEpoch) {
        if (!enabled) return;
        controller.capture(id, dedupe).whenComplete((result, failure) -> {
            if (!enabled) return;
            if (failure != null) {
                renderer.captureFailed(id);
                context.logger()
                        .warn("Recent preview capture failed: "
                                + failure.getClass().getSimpleName());
                refreshPopup();
                return;
            }
            if (result == PreviewCacheWriteResult.STORED) {
                clearDirtyIfUnchanged(id, capturedDirtyEpoch);
                // One line per capture so host timelines can correlate the render cost with user gestures.
                context.logger().info("Recent preview capture stored id=" + id.value());
                renderer.captureStored(id);
                refreshPopup();
            } else if (result == PreviewCacheWriteResult.RECENT_FILE_UNAVAILABLE) {
                renderer.captureFailed(id);
                refreshPopup();
            } else if (result != PreviewCacheWriteResult.DISABLED) {
                renderer.captureFailed(id);
                context.logger().warn("Recent preview capture not stored: " + result);
                refreshPopup();
            }
        });
    }

    /**
     * Publishes the current disk-cache snapshot for recent files so dependents that start
     * alongside the plugin or load later can render a recent-project board immediately.
     */
    private void publishCachedPreviews() {
        final RecentPreviewController currentController = controller;
        final PluginContext currentContext = context;
        if (!enabled || currentController == null || currentContext == null) return;
        final List<RecentFileSummary> files;
        try {
            files = currentController.refresh().toCompletableFuture().join();
        } catch (RuntimeException failure) {
            currentContext
                    .logger()
                    .warn("Recent preview cache replay refresh failed: "
                            + failure.getClass().getSimpleName());
            return;
        }
        int published = 0;
        for (RecentFileSummary file : files) {
            if (published >= MAX_REPLAY_ENTRIES) break;
            final Optional<byte[]> png = currentController.image(file.id());
            if (png.isEmpty()) continue;
            final byte[] bytes = png.get();
            final long dimensions = PreviewCacheIndex.parsePngDimensions(bytes);
            if (dimensions < 0L) continue;
            final int width = (int) (dimensions >>> 32);
            final int height = (int) dimensions;
            try {
                publishCaptured(new RecentPreviewCapturedEvent(
                        file.id(), file.displayName(), new ScreenshotImage(width, height, bytes)));
                published++;
            } catch (RuntimeException failure) {
                currentContext
                        .logger()
                        .warn("Recent preview cache replay skipped one entry: "
                                + failure.getClass().getSimpleName());
            }
        }
        if (published > 0) {
            currentContext.logger().info("Recent preview cache replayed entries=" + published);
        }
    }

    private CompletionStage<Void> replayCachedPreviews() {
        if (!enabled) {
            return CompletableFuture.completedStage(null);
        }
        final CompletionStage<Void> activePreload = preloadStage;
        if (activePreload.toCompletableFuture().isDone()) {
            publishCachedPreviews();
            return CompletableFuture.completedStage(null);
        }
        // Run on the thread that completes preload: cache reads never touch the host UI thread.
        return activePreload.handle((ignored, failure) -> null).thenRun(() -> {
            if (enabled) {
                publishCachedPreviews();
            }
        });
    }

    /** Publishes the committed capture to dependent plugins without affecting the cache path. */
    private void publishCaptured(final RecentPreviewCapturedEvent event) {
        publishEvent(event);
    }

    /** Publishes a committed deletion so dependents drop their copy of the thumbnail. */
    private void publishDeleted(final RecentPreviewDeletedEvent event) {
        publishEvent(event);
    }

    private void publishEvent(final dev.turboism.sdk.event.TurboismEvent event) {
        final PluginContext current = context;
        if (!enabled || current == null) {
            return;
        }
        try {
            current.eventBus().publish(event);
        } catch (RuntimeException failure) {
            current.logger()
                    .warn("Recent preview event publish failed: "
                            + failure.getClass().getSimpleName());
        }
    }

    private static String loadingText(final PluginContext context) {
        return context.localization().text(LOADING_TEXT_KEY, DEFAULT_LOADING_TEXT);
    }

    private void refreshPopup() {
        final RecentPreviewContributionService service = context.services()
                .find(RecentPreviewContributionService.class)
                .orElseGet(RecentPreviewContributionService::unavailable);
        try {
            service.refresh();
        } catch (RuntimeException unavailable) {
            // Safe mode / missing bridge: nothing to refresh, never crash the EDT.
            context.logger()
                    .warn("Recent preview popup refresh unavailable: "
                            + unavailable.getClass().getSimpleName());
        }
    }

    private void contributeRenderer() {
        final RecentPreviewRenderer active = renderer;
        if (active == null) return;
        try {
            contribution = context.disposableScope()
                    .register(context.services()
                            .find(RecentPreviewContributionService.class)
                            .orElseGet(RecentPreviewContributionService::unavailable)
                            .contribute(active));
        } catch (RuntimeException unavailable) {
            // Safe mode / missing bridge: no popup contribution, capture still works.
            context.logger()
                    .warn("Recent preview popup contribution unavailable: "
                            + unavailable.getClass().getSimpleName());
        }
    }

    /**
     * Registers this plugin as the preview cache provider for on-demand deletion and replay.
     * The runtime broker routes dependent requests here so the cache stays owned by this plugin.
     */
    private void provideCacheDeletion() {
        final RecentPreviewCacheService service = context.services()
                .find(RecentPreviewCacheService.class)
                .orElseGet(RecentPreviewCacheService::unavailable);
        if (!service.isAvailable()) {
            return;
        }
        final RecentPreviewController active = controller;
        if (active == null) return;
        try {
            deletionRegistration = context.disposableScope()
                    .register(service.provide(
                            id -> active.delete(id).thenApply(removed -> {
                                if (Boolean.TRUE.equals(removed)) {
                                    refreshPopup();
                                }
                                return removed;
                            }),
                            this::replayCachedPreviews));
        } catch (RuntimeException unavailable) {
            context.logger()
                    .warn("Recent preview cache deletion registration failed: "
                            + unavailable.getClass().getSimpleName());
        }
    }

    /** Ends this plugin's cache-provider registration; idempotent. */
    private void closeDeletionRegistration() {
        final Registration active = deletionRegistration;
        deletionRegistration = null;
        if (active != null) {
            try {
                active.close();
            } catch (RuntimeException ignored) {
                // The runtime already cleaned up; closing is best effort.
            }
        }
    }

    private void closeContribution() {
        final Registration active = contribution;
        contribution = null;
        if (active != null) {
            try {
                active.close();
            } catch (RuntimeException ignored) {
                // The runtime already cleaned up; closing is best effort.
            }
        }
    }

    private void requireContext() {
        if (context == null) {
            throw new IllegalStateException("Recent Preview plugin must be initialized before enable.");
        }
    }
}
