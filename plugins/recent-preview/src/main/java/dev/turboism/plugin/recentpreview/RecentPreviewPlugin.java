package dev.turboism.plugin.recentpreview;

import dev.turboism.plugin.recentpreview.cache.PreviewCacheIndex;
import dev.turboism.plugin.recentpreview.cache.PreviewCacheWriteResult;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
 * {@link ProjectDocumentLifecycleEvent} states and model hooks, and AWT input idle callbacks
 * gate captures so rendering never collides with active canvas gestures.</p>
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

    static final int SAVE_IDLE_MILLIS = 1_500;
    /**
     * Input recency that marks the editor as actively used. A native render capture must never
     * start inside this window: it runs on the EDT and can freeze canvas interaction for seconds
     * on heavy models.
     */
    private static final long ACTIVE_INPUT_NANOS = TimeUnit.MILLISECONDS.toNanos(SAVE_IDLE_MILLIS);

    private static final int ACTIVE_MOUSE_BUTTON_MASK =
            InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON2_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK;

    private static final long MIN_REARM_DELAY_MILLIS = 1L;
    private static final long EDITING_INPUT_MASK = AWTEvent.MOUSE_EVENT_MASK
            | AWTEvent.MOUSE_MOTION_EVENT_MASK
            | AWTEvent.MOUSE_WHEEL_EVENT_MASK
            | AWTEvent.KEY_EVENT_MASK
            | AWTEvent.WINDOW_FOCUS_EVENT_MASK;
    private final AWTEventListener editingInput = this::onEditingInput;
    private final Set<Integer> pressedKeys = ConcurrentHashMap.newKeySet();
    private final AtomicLong deferredGeneration = new AtomicLong();
    private volatile int activeMouseButtons;
    private volatile DeferredCapture pendingDeferredCapture;
    private boolean idleCheckArmed;
    private volatile long lastInputNanos;
    private volatile ExecutorService captureWorker;
    private volatile CompletionStage<Void> preloadStage = CompletableFuture.completedStage(null);
    IdleDelayScheduler idleDelayScheduler = RecentPreviewPlugin::defaultEnqueueAfterDelay;

    @FunctionalInterface
    interface IdleDelayScheduler {
        void enqueueAfterDelay(long delayMillis, Runnable action);
    }

    private record DeferredCapture(long generation, String name, Optional<String> hint) {}

    private static void defaultEnqueueAfterDelay(final long delayMillis, final Runnable action) {
        CompletableFuture.delayedExecutor(delayMillis, TimeUnit.MILLISECONDS).execute(action);
    }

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
        lastInputNanos = 0L;
        activeMouseButtons = 0;
        pressedKeys.clear();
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
        activeMouseButtons = 0;
        pressedKeys.clear();
        preloadStage = CompletableFuture.completedStage(null);
        cancelSavedPreview();
        stopCaptureWorker();
        closeContribution();
        closeDeletionRegistration();
        if (controller != null) controller.disable();
        if (renderer != null) renderer.clearTransientState();
        fileNameHint = Optional.empty();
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

    // --- ModelFileHooks -----------------------------------------------------

    @Override
    public void beforeOpenModel(final ProjectFileOperation operation) {
        fileNameHint = operation.fileName().isPresent() ? operation.fileName() : Optional.of(operation.displayName());
    }

    @Override
    public void beforeSaveModel(final ProjectFileOperation operation) {
        fileNameHint = operation.fileName().isPresent() ? operation.fileName() : Optional.of(operation.displayName());
    }

    @Override
    public void onModelOpened(final ProjectContentSnapshot model) {
        if (!enabled || model == null) return;
        // Opening is as interactive as saving: an immediate render would collide with the
        // user's first gesture on the fresh canvas, so it waits for the same idle gate.
        deferSavedPreview(model.name(), fileNameHint);
    }

    @Override
    public void onModelSaved(final ProjectContentSnapshot model) {
        if (!enabled || model == null) return;
        deferSavedPreview(model.name(), fileNameHint);
    }

    /**
     * Schedules one idle-safe preview after a document-level lifecycle change.
     *
     * <p>The event carries a document identity rather than a file name, so the capture resolves the
     * recent-file entry from the identity the controller observes. A switched or saved document
     * therefore refreshes its thumbnail even when no model-file hook fired.</p>
     */
    @SubscribeEvent
    public void onProjectDocumentLifecycle(final ProjectDocumentLifecycleEvent event) {
        if (!enabled || !(event instanceof ProjectDocumentLifecycleEvent.After after) || !after.succeeded()) {
            return;
        }
        if (after.operation() != ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE
                && after.operation() != ProjectDocumentLifecycleEvent.Operation.OPEN
                && after.operation() != ProjectDocumentLifecycleEvent.Operation.SAVE) {
            return;
        }
        deferDocumentPreview(after.documentId());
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

    /** Coalesces saves and opens until the editor has been idle; any editing input postpones the capture. */
    private synchronized void deferSavedPreview(final String name, final Optional<String> hint) {
        if (!enabled) return;
        final long generation = deferredGeneration.incrementAndGet();
        pendingDeferredCapture = new DeferredCapture(generation, name, hint);
        armIdleCheckLocked(SAVE_IDLE_MILLIS);
    }

    private void armIdleCheckLocked(final long delayMillis) {
        if (!enabled || idleCheckArmed || pendingDeferredCapture == null) {
            return;
        }
        idleCheckArmed = true;
        idleDelayScheduler.enqueueAfterDelay(delayMillis, this::onIdleCheckDue);
    }

    /** Marks the editor active and tracks held buttons/keys without spawning delayed tasks per input event. */
    private void onEditingInput(final AWTEvent event) {
        if (event instanceof WindowEvent windowEvent) {
            if (windowEvent.getID() == WindowEvent.WINDOW_LOST_FOCUS) {
                activeMouseButtons = 0;
                pressedKeys.clear();
            }
            return;
        }
        if (event instanceof MouseEvent mouseEvent) {
            final int id = mouseEvent.getID();
            if (id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED) {
                activeMouseButtons = mouseEvent.getModifiersEx() & ACTIVE_MOUSE_BUTTON_MASK;
            }
        } else if (event instanceof KeyEvent keyEvent) {
            final int id = keyEvent.getID();
            if (id == KeyEvent.KEY_PRESSED) {
                pressedKeys.add(keyEvent.getKeyCode());
            } else if (id == KeyEvent.KEY_RELEASED) {
                pressedKeys.remove(keyEvent.getKeyCode());
            }
        }
        lastInputNanos = System.nanoTime();
    }

    private synchronized void rearmPendingCapture(final DeferredCapture capture) {
        if (!enabled || !Objects.equals(pendingDeferredCapture, capture)) {
            return;
        }
        final long remainingMillis = remainingIdleMillis();
        armIdleCheckLocked(remainingMillis > 0L ? remainingMillis : SAVE_IDLE_MILLIS);
    }

    /** Computes remaining milliseconds until the editor qualifies as idle, or zero when already idle. */
    private long remainingIdleMillis() {
        if (activeMouseButtons != 0 || !pressedKeys.isEmpty()) {
            return SAVE_IDLE_MILLIS;
        }
        final long elapsedNanos = System.nanoTime() - lastInputNanos;
        if (elapsedNanos >= ACTIVE_INPUT_NANOS) {
            return 0L;
        }
        final long remainingMillis = TimeUnit.NANOSECONDS.toMillis(ACTIVE_INPUT_NANOS - elapsedNanos) + 1L;
        return Math.min(SAVE_IDLE_MILLIS, Math.max(MIN_REARM_DELAY_MILLIS, remainingMillis));
    }

    /** True only when no mouse button or key is held and recent input has settled. */
    private boolean isEditorIdle() {
        return remainingIdleMillis() == 0L;
    }

    private void onIdleCheckDue() {
        final DeferredCapture capture;
        final RecentPreviewController current;
        synchronized (this) {
            idleCheckArmed = false;
            capture = pendingDeferredCapture;
            current = controller;
            if (!enabled || capture == null || current == null) {
                return;
            }
            // Re-arm once for the remaining idle window when input arrived or a button/key is held.
            final long remainingMillis = remainingIdleMillis();
            if (remainingMillis > 0L) {
                armIdleCheckLocked(remainingMillis);
                return;
            }
        }
        final ExecutorService worker = captureWorker;
        if (worker == null || worker.isShutdown()) {
            clearPendingCapture(capture);
            return;
        }
        try {
            worker.execute(() -> runDeferredCapture(capture, current));
        } catch (RuntimeException rejected) {
            clearPendingCapture(capture);
        }
    }

    /** Refreshes recent files and dispatches capture off the EDT so pre-save hits never touch the EDT. */
    private void runDeferredCapture(final DeferredCapture capture, final RecentPreviewController current) {
        if (!enabled || !Objects.equals(pendingDeferredCapture, capture)) return;
        if (!isEditorIdle()) {
            rearmPendingCapture(capture);
            return;
        }
        boolean completed = false;
        try {
            final List<RecentFileSummary> files = current.refreshFiles();
            if (!enabled || !Objects.equals(pendingDeferredCapture, capture)) return;
            if (!isEditorIdle()) {
                rearmPendingCapture(capture);
                return;
            }
            completed = true;
            RecentPreviewController.resolveIdIn(files, capture.name(), capture.hint())
                    .ifPresent(this::doCapture);
        } finally {
            if (completed) {
                clearPendingCapture(capture);
            }
        }
    }

    private synchronized void clearPendingCapture(final DeferredCapture capture) {
        if (Objects.equals(pendingDeferredCapture, capture)) {
            pendingDeferredCapture = null;
        }
    }

    private synchronized void cancelSavedPreview() {
        deferredGeneration.incrementAndGet();
        pendingDeferredCapture = null;
        idleCheckArmed = false;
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
            dispatchToUiThread(() -> doCapture(id));
        } else {
            doCapture(id);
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

    private void doCapture(final RecentFileId id) {
        if (!enabled) return;
        controller.capture(id).whenComplete((result, failure) -> {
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
