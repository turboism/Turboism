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
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.UiScheduler;
import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Recent-file preview thumbnail plugin: captures a bounded preview when a model is
 * opened or saved, keeps PNGs plus a no-path index in plugin-confined cache storage,
 * and contributes popup content (thumbnail + file name / last edit time) to
 * the host Recent Files hover bridge. All host services are optional: an unavailable
 * service logs a warning and the plugin degrades to no capture/no popup.
 *
 * <p>Document open, save and active-document switches arrive as
 * {@link ProjectDocumentLifecycleEvent} states, so a document identity change schedules an
 * idle-safe capture without waiting for the poll track.</p>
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
    /** Fixed-delay cadence of the poll-track fallback. */
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(3);

    private static final String POLL_TASK_ID = "recent-preview-poll";
    private static final String LOADING_TEXT_KEY = "preview.loading";
    private static final String DEFAULT_LOADING_TEXT = "Loading preview…";
    private static final int MAX_REPLAY_ENTRIES = 12;
    private static final int CACHE_REPLAY_DELAY_MILLIS = 6_000;
    private static final String CAPTURE_WORKER_THREAD_NAME = "recent-preview-capture";

    private RecentPreviewPoller poller;

    /** Poller clock (package-private so tests can drive the min-interval). */
    RecentPreviewPoller.Clock pollClock = System::currentTimeMillis;

    static final int SAVE_IDLE_MILLIS = 1_500;
    /**
     * Input recency that marks the editor as actively used. A fallback native render capture
     * must never start inside this window: it runs on the EDT and can freeze canvas interaction
     * for seconds on heavy models.
     */
    private static final long ACTIVE_INPUT_NANOS = java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(SAVE_IDLE_MILLIS);

    private static final int ACTIVE_MOUSE_BUTTON_MASK =
            InputEvent.BUTTON1_DOWN_MASK | InputEvent.BUTTON2_DOWN_MASK | InputEvent.BUTTON3_DOWN_MASK;

    private static final long EDITING_INPUT_MASK = AWTEvent.MOUSE_EVENT_MASK
            | AWTEvent.MOUSE_MOTION_EVENT_MASK
            | AWTEvent.MOUSE_WHEEL_EVENT_MASK
            | AWTEvent.KEY_EVENT_MASK
            | AWTEvent.WINDOW_FOCUS_EVENT_MASK;
    private final AWTEventListener editingInput = this::onEditingInput;
    private final Set<Integer> pressedKeys = ConcurrentHashMap.newKeySet();
    private volatile int activeMouseButtons;
    private volatile Timer savedPreviewTimer;
    private volatile long lastInputNanos;
    private volatile ExecutorService captureWorker;
    private TaskHandle pollTask;
    private volatile javax.swing.Timer cacheReplayTimer;
    private volatile CompletionStage<Void> preloadStage = CompletableFuture.completedStage(null);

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
        // The listener stays registered for the whole enabled lifetime so the poll track
        // and the deferred capture track share one activity signal.
        Toolkit.getDefaultToolkit().addAWTEventListener(editingInput, EDITING_INPUT_MASK);
        controller.enable();
        preloadStage = controller.preload().whenComplete((ignored, failure) -> {
            if (!enabled) return;
            publishCachedPreviews();
            refreshPopup();
        });
        contributeRenderer();
        provideCacheDeletion();
        startPoller();
        scheduleCacheReplay();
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
        stopPoller();
        stopCacheReplay();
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
        return savedPreviewTimer != null;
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

    /** Coalesces saves and opens until the editor has been idle; any editing input postpones the capture. */
    private synchronized void deferSavedPreview(final String name, final Optional<String> hint) {
        if (!enabled) return;
        cancelSavedPreview();
        final Timer timer =
                new Timer(SAVE_IDLE_MILLIS, event -> captureSavedPreview((Timer) event.getSource(), name, hint));
        timer.setRepeats(false);
        savedPreviewTimer = timer;
        timer.start();
    }

    /** Marks the editor active, tracks held buttons/keys, and postpones any pending capture. */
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
        final Timer timer = savedPreviewTimer;
        if (timer != null) timer.restart();
    }

    /** True only when no mouse button or key is held and recent input has settled. */
    private boolean isEditorIdle() {
        return activeMouseButtons == 0
                && pressedKeys.isEmpty()
                && System.nanoTime() - lastInputNanos >= ACTIVE_INPUT_NANOS;
    }

    private void captureSavedPreview(final Timer timer, final String name, final Optional<String> hint) {
        final RecentPreviewController current = controller;
        if (!enabled || savedPreviewTimer != timer || current == null) return;
        // Re-arm instead of blocking when input just arrived or a button/key is still held down.
        if (!isEditorIdle()) {
            timer.restart();
            return;
        }
        final ExecutorService worker = captureWorker;
        if (worker == null || worker.isShutdown()) {
            synchronized (this) {
                if (savedPreviewTimer == timer) cancelSavedPreview();
            }
            return;
        }
        try {
            worker.execute(() -> runDeferredCapture(timer, current, name, hint));
        } catch (RuntimeException rejected) {
            synchronized (this) {
                if (savedPreviewTimer == timer) cancelSavedPreview();
            }
        }
    }

    /** Refreshes recent files and dispatches capture off the EDT so pre-save hits never touch the EDT. */
    private void runDeferredCapture(
            final Timer timer, final RecentPreviewController current, final String name, final Optional<String> hint) {
        if (!enabled || savedPreviewTimer != timer) return;
        if (!isEditorIdle()) {
            timer.restart();
            return;
        }
        boolean completed = false;
        try {
            final List<RecentFileSummary> files = current.refreshFiles();
            if (!enabled || savedPreviewTimer != timer) return;
            if (!isEditorIdle()) {
                timer.restart();
                return;
            }
            completed = true;
            RecentPreviewController.resolveIdIn(files, name, hint).ifPresent(this::doCapture);
        } finally {
            if (completed) {
                synchronized (this) {
                    if (savedPreviewTimer == timer) {
                        cancelSavedPreview();
                    }
                }
            }
        }
    }

    private synchronized void cancelSavedPreview() {
        final Timer timer = savedPreviewTimer;
        if (timer == null) return;
        savedPreviewTimer = null;
        timer.stop();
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

    // --- poll-track fallback --------------------------------------------------

    /**
     * Starts the fixed-delay poller; degrades to the hook track alone when the task
     * scheduler is unavailable (safe mode). Idempotent.
     */
    private void startPoller() {
        stopPoller();
        if (context == null) return;
        final PluginTaskScheduler tasks = context.tasks();
        if (!tasks.isAvailable()) {
            context.logger().warn("Recent preview poller unavailable; hook track only");
            return;
        }
        poller = new RecentPreviewPoller(pollClock);
        final TaskSubmission submission;
        try {
            submission = tasks.scheduleWithFixedDelay(new FixedDelayTaskRequest(
                    new TaskId(POLL_TASK_ID),
                    PluginTaskKind.LOW_FREQUENCY_REFRESH,
                    PluginTaskPriority.LOW,
                    POLL_INTERVAL,
                    POLL_INTERVAL,
                    ignored -> pollOnce()));
        } catch (RuntimeException rejected) {
            context.logger()
                    .warn("Recent preview poller rejected: "
                            + rejected.getClass().getSimpleName());
            return;
        }
        if (submission.accepted()) {
            pollTask = submission.handle();
        } else {
            context.logger()
                    .warn("Recent preview poller not accepted: "
                            + submission.rejectionReason().map(Object::toString).orElse("unknown"));
        }
    }

    /**
     * Replays the disk cache once after the plugin load wave has settled. Dependents that
     * declare this plugin as an {@code after} dependency load just after this plugin's
     * {@code enable()}; the delayed replay gives their event subscribers time to attach.
     */
    private void scheduleCacheReplay() {
        stopCacheReplay();
        final javax.swing.Timer timer = new javax.swing.Timer(CACHE_REPLAY_DELAY_MILLIS, ignored -> {
            stopCacheReplay();
            final ExecutorService worker = captureWorker;
            if (enabled && worker != null && !worker.isShutdown()) {
                try {
                    worker.execute(this::publishCachedPreviews);
                } catch (RuntimeException ignoredRejection) {
                    // Plugin is disabling; replay is no longer needed.
                }
            }
        });
        timer.setRepeats(false);
        timer.start();
        cacheReplayTimer = timer;
    }

    /** Cancels the delayed cache replay; idempotent. */
    private void stopCacheReplay() {
        final javax.swing.Timer active = cacheReplayTimer;
        cacheReplayTimer = null;
        if (active != null) active.stop();
    }

    /** Cancels the poll task and drops the poller; idempotent. */
    private void stopPoller() {
        final TaskHandle active = pollTask;
        pollTask = null;
        poller = null;
        if (active != null) {
            try {
                active.close();
            } catch (RuntimeException ignored) {
                // The runtime already cleaned up; cancelling is best effort.
            }
        }
    }

    /**
     * One poll tick: refresh the recent-file projection, then request a poll-track
     * capture when the current document changed or its file was rewritten. The
     * controller dedupes against the hook track (id + lastModified); the popup is
     * refreshed only when new content was actually stored.
     */
    private void pollOnce() {
        if (!enabled || controller == null || poller == null || savedPreviewTimer != null) return;
        // Poll captures carry the same render cost as hook captures; a tick during a gesture
        // would freeze it, so the next tick retries after the editor went quiet.
        if (!isEditorIdle()) return;
        final List<RecentFileSummary> files;
        try {
            files = controller.refresh().toCompletableFuture().join();
        } catch (RuntimeException failure) {
            context.logger()
                    .warn("Recent preview poll refresh failed: "
                            + failure.getClass().getSimpleName());
            return;
        }
        final Optional<RecentFileId> target = poller.sample(files);
        if (target.isEmpty() || savedPreviewTimer != null || !isEditorIdle()) return;
        final RecentFileId id = target.orElseThrow();
        controller.pollCapture(id).whenComplete((result, failure) -> {
            if (!enabled) return;
            if (failure != null) {
                renderer.captureFailed(id);
                context.logger()
                        .warn("Recent preview poll capture failed: "
                                + failure.getClass().getSimpleName());
                refreshPopup();
            } else if (result == PreviewCacheWriteResult.STORED) {
                renderer.captureStored(id);
                refreshPopup();
            } else if (result == PreviewCacheWriteResult.RECENT_FILE_UNAVAILABLE) {
                renderer.captureFailed(id);
                refreshPopup();
            } else if (result != PreviewCacheWriteResult.DISABLED) {
                renderer.captureFailed(id);
                context.logger().warn("Recent preview poll capture not stored: " + result);
                refreshPopup();
            }
        });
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
            try {
                final BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(png.get()));
                if (decoded == null || decoded.getWidth() < 1 || decoded.getHeight() < 1) continue;
                publishCaptured(new RecentPreviewCapturedEvent(
                        file.id(),
                        file.displayName(),
                        new ScreenshotImage(decoded.getWidth(), decoded.getHeight(), png.get())));
                published++;
            } catch (java.io.IOException | RuntimeException failure) {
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
