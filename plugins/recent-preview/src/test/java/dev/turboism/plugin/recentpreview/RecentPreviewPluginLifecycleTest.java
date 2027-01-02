package dev.turboism.plugin.recentpreview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.recentfile.RecentFileService;
import dev.turboism.sdk.cubism.recentfile.RecentFileSummary;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCacheService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewCapturedEvent;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewContributionService;
import dev.turboism.sdk.cubism.recentpreview.RecentPreviewRenderer;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureService;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.storage.StorageListResult;
import dev.turboism.sdk.storage.StorageMutationResult;
import dev.turboism.sdk.storage.StorageReadResult;
import dev.turboism.sdk.storage.StorageWriteResult;
import dev.turboism.sdk.task.FixedDelayTaskRequest;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskHandle;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskOutcome;
import dev.turboism.sdk.task.TaskProgress;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.task.TaskSubmissionStatus;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import dev.turboism.test.ui.SwingUiTest;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

@SwingUiTest
final class RecentPreviewPluginLifecycleTest {

    @Test
    void enableContributesRendererAndDisableClosesIt() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(context(file, renderers, new int[] {0}, new AtomicInteger(), List.of()));
        plugin.enable();

        assertEquals(1, renderers.size());
        assertTrue(plugin.isEnabled());

        plugin.disable();
        assertFalse(plugin.isEnabled());
        assertTrue(renderers.isEmpty());
    }

    @Test
    void publishesCommittedCaptureToDependentPlugins() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecordingEventBus events = new RecordingEventBus();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(
                context(List.of(file), renderers, captures, refreshes, warnings, new RecordingTaskScheduler(), events));
        plugin.enable();
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
        awaitCaptures(captures, 1);
        awaitCondition(() -> !events.published.isEmpty());

        final RecentPreviewCapturedEvent captured = (RecentPreviewCapturedEvent) events.published.get(0);
        assertEquals(file.id(), captured.id());
        assertEquals("One.cmo3", captured.displayName());
        assertEquals(1, captured.image().width());
        assertEquals(1, captured.image().height());
        assertEquals(150, ((dev.turboism.sdk.ui.PanelView.ScaledImage) captured.thumbnail()).maxWidth());
        plugin.shutdown();
    }

    @Test
    void documentSwitchSchedulesAnIdleSafeCaptureOfTheActiveDocument() throws Exception {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final AtomicInteger refreshes = new AtomicInteger();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(context(file, renderers, captures, refreshes, List.of()));
        plugin.enable();

        final java.awt.Component canvas = new javax.swing.JPanel();
        pressMouseButton(canvas);
        plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                true,
                Optional.of("One"),
                Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));

        assertTrue(plugin.hasPendingDeferredCapture(), "a document switch must arm the deferred capture while busy");
        assertEquals(0, captures[0], "held input must defer document-switch capture");

        releaseMouseButton(canvas);
        awaitCaptures(captures, 1);
        plugin.shutdown();
    }

    @Test
    void failedDocumentLifecycleNeverArmsACapture() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();
        plugin.init(context(file, renderers, new int[] {0}, new AtomicInteger(), List.of()));
        plugin.enable();

        plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.CLOSE,
                false,
                Optional.of("content-1"),
                Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));

        assertFalse(plugin.hasPendingDeferredCapture());
        plugin.shutdown();
    }

    @Test
    void requestReplayPublishesPreviouslyCapturedPreviewsForLateSubscribers() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecordingEventBus events = new RecordingEventBus();
        final RecordingCacheBroker cacheBroker = new RecordingCacheBroker();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        final ScreenshotCaptureService screenshots = request -> {
            captures[0]++;
            return CompletableFuture.completedStage(
                    new ScreenshotCaptureResult(request.id(), new ScreenshotImage(1, 1, png())));
        };
        plugin.init(context(
                List.of(file),
                renderers,
                screenshots,
                refreshes,
                warnings,
                new RecordingTaskScheduler(),
                events,
                cacheBroker));
        plugin.enable();
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
        awaitCaptures(captures, 1);
        awaitCondition(() -> !events.published.isEmpty());
        events.published.clear();

        cacheBroker.requestReplay().toCompletableFuture().join();
        assertEquals(1, events.published.size());
        final RecentPreviewCapturedEvent replayed = (RecentPreviewCapturedEvent) events.published.get(0);
        assertEquals(file.id(), replayed.id());
        assertEquals("One.cmo3", replayed.displayName());
        plugin.shutdown();
    }

    @Test
    void replayPublishesValidCachedEntriesAndSkipsCorruptEntries() throws Exception {
        final RecentFileSummary validFile = new RecentFileSummary(new RecentFileId("valid-1"), "Valid.cmo3");
        final RecentFileSummary corruptFile = new RecentFileSummary(new RecentFileId("corrupt-1"), "Corrupt.cmo3");
        final byte[] validPng = encodePng(120, 80);
        final byte[] corruptPng = validPng.clone();
        corruptPng[32] ^= 0x01; // Corrupt IHDR CRC-32.

        final java.util.Map<String, byte[]> diskCache = java.util.Map.of(
                dev.turboism.plugin.recentpreview.cache.PreviewCacheIndex.imageRelativePath("valid-1"), validPng,
                dev.turboism.plugin.recentpreview.cache.PreviewCacheIndex.imageRelativePath("corrupt-1"), corruptPng);

        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecordingEventBus events = new RecordingEventBus();
        final RecordingCacheBroker cacheBroker = new RecordingCacheBroker();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        final PluginContext base = context(
                List.of(validFile, corruptFile),
                renderers,
                request -> CompletableFuture.failedStage(new UnsupportedOperationException("no live capture")),
                refreshes,
                warnings,
                new RecordingTaskScheduler(),
                events,
                cacheBroker);
        final PluginStorage seededStorage = (PluginStorage) Proxy.newProxyInstance(
                PluginStorage.class.getClassLoader(), new Class<?>[] {PluginStorage.class}, (proxy, method, args) -> {
                    if (method.getName().equals("readBytes")) {
                        final dev.turboism.sdk.storage.StoragePath path =
                                (dev.turboism.sdk.storage.StoragePath) args[0];
                        return CompletableFuture.completedStage(new StorageReadResult<>(
                                Optional.ofNullable(diskCache.get(path.relativePath())), Optional.empty(), false));
                    }
                    return Proxy.getInvocationHandler(base.storage()).invoke(base.storage(), method, args);
                });
        final PluginContext seededContext = (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    if (method.getName().equals("storage")) {
                        return seededStorage;
                    }
                    return Proxy.getInvocationHandler(base).invoke(base, method, args);
                });

        plugin.init(seededContext);
        plugin.enable();
        awaitCondition(() -> !events.published.isEmpty());

        assertEquals(1, events.published.size());
        final RecentPreviewCapturedEvent initial = (RecentPreviewCapturedEvent) events.published.get(0);
        assertEquals(validFile.id(), initial.id());
        assertEquals("Valid.cmo3", initial.displayName());
        assertEquals(120, initial.image().width());
        assertEquals(80, initial.image().height());

        events.published.clear();
        cacheBroker.requestReplay().toCompletableFuture().join();
        assertEquals(1, events.published.size());
        final RecentPreviewCapturedEvent replayed = (RecentPreviewCapturedEvent) events.published.get(0);
        assertEquals(validFile.id(), replayed.id());
        assertEquals(120, replayed.image().width());
        assertEquals(80, replayed.image().height());
        plugin.shutdown();
    }

    private static byte[] encodePng(final int width, final int height) throws Exception {
        final java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        assertTrue(javax.imageio.ImageIO.write(image, "png", out));
        return out.toByteArray();
    }

    @Test
    void openedAndSavedModelsCaptureAfterInputGoesIdleAndRepeatedSavesCoalesce() throws Exception {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        final RecordingTaskScheduler tasks = new RecordingTaskScheduler();
        plugin.init(context(List.of(file), renderers, captures, refreshes, warnings, tasks));
        plugin.enable();

        final java.awt.Component canvas = new javax.swing.JPanel();
        pressMouseButton(canvas);
        plugin.onProjectFileBefore(new ProjectFileLifecycleEvent.Before(new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.OPEN,
                Optional.of("content-1"),
                "One.cmo3",
                Optional.of("One.cmo3"))));
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
        assertEquals(0, captures[0]);
        assertTrue(plugin.hasPendingDeferredCapture());
        releaseMouseButton(canvas);
        awaitCaptures(captures, 1);

        plugin.onProjectFileBefore(new ProjectFileLifecycleEvent.Before(new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.SAVE,
                Optional.of("content-1"),
                "One.cmo3",
                Optional.of("One.cmo3"))));
        assertEquals(1, captures[0]);

        plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD, true, 1, 1));
        pressMouseButton(canvas);
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-1", "One"));
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-1", "One"));
        assertEquals(1, captures[0]);
        assertTrue(plugin.hasPendingDeferredCapture());
        releaseMouseButton(canvas);
        awaitCaptures(captures, 2);
        plugin.shutdown();

        assertTrue(refreshes.get() >= 1);
        assertTrue(warnings.isEmpty());
    }

    @Test
    void deferredSaveCaptureRunsOffEdtAndWaitsWhileButtonOrKeyIsHeld() throws Exception {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final boolean[] captureOnEdt = {true};
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        final ScreenshotCaptureService screenshots = request -> {
            captureOnEdt[0] = javax.swing.SwingUtilities.isEventDispatchThread();
            captures[0]++;
            return CompletableFuture.completedStage(
                    new ScreenshotCaptureResult(request.id(), new ScreenshotImage(1, 1, png())));
        };
        plugin.init(context(
                List.of(file),
                renderers,
                screenshots,
                refreshes,
                warnings,
                new RecordingTaskScheduler(),
                new RecordingEventBus(),
                new RecordingCacheBroker()));
        plugin.enable();

        final java.awt.Component canvas = new javax.swing.JPanel();
        pressMouseButton(canvas);
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-1", "One"));
        assertEquals(0, captures[0], "held mouse button must block deferred capture");
        assertTrue(plugin.hasPendingDeferredCapture());

        releaseMouseButton(canvas);
        awaitCaptures(captures, 1);
        assertFalse(captureOnEdt[0], "deferred save capture must run off the EDT");
        plugin.shutdown();
    }

    @Test
    void enableDoesNotScheduleFixedDelayPollerAndLifecycleEventsDriveCaptures() throws Exception {
        final List<RecentFileSummary> files = new ArrayList<>(List.of(new RecentFileSummary(
                new RecentFileId("one"),
                "One.cmo3",
                Optional.of(Instant.parse("2026-08-05T12:00:00Z")),
                Optional.empty())));
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecordingTaskScheduler tasks = new RecordingTaskScheduler();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(context(files, renderers, captures, refreshes, warnings, tasks));
        plugin.enable();

        assertTrue(tasks.fixedDelay.isEmpty(), "enable() must not schedule a fixed-delay polling task");

        // Model open triggers a capture.
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
        awaitCaptures(captures, 1);
        awaitCondition(() -> !plugin.hasPendingDeferredCapture());

        // Project document save lifecycle event schedules a fresh capture.
        files.set(
                0,
                new RecentFileSummary(
                        new RecentFileId("one"),
                        "One.cmo3",
                        Optional.of(Instant.parse("2026-08-05T13:00:00Z")),
                        Optional.empty()));
        plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SAVE,
                true,
                Optional.of("One"),
                Optional.empty()));
        awaitCaptures(captures, 2);

        plugin.disable();
        assertTrue(tasks.fixedDelay.isEmpty());
    }

    @Test
    void failedHookCaptureClearsHoverLoadingStateAndAllowsRetry() throws Exception {
        final RecentFileSummary file = new RecentFileSummary(
                new RecentFileId("one"),
                "One.cmo3",
                Optional.of(Instant.parse("2026-08-05T12:00:00Z")),
                Optional.empty());
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecordingTaskScheduler tasks = new RecordingTaskScheduler();
        final CompletableFuture<ScreenshotCaptureResult> pending = new CompletableFuture<>();
        final AtomicInteger captures = new AtomicInteger();
        final ScreenshotCaptureService screenshots = request -> {
            captures.incrementAndGet();
            return pending;
        };
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(context(List.of(file), renderers, screenshots, refreshes, warnings, tasks));
        plugin.enable();
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
        awaitCondition(() -> captures.get() >= 1);

        final RecentPreviewRenderer renderer = renderers.get(0);
        assertTrue(renderer.render(file).isPresent(), "hover must show loading while the capture runs");
        pending.completeExceptionally(new IllegalStateException("capture failed"));
        awaitCondition(() -> refreshes.get() >= 1);

        assertTrue(renderer.render(file).isEmpty(), "the completion refresh hides failed loading once");
        assertTrue(renderer.render(file).isPresent(), "a later hover may request capture again");
        awaitCondition(() -> captures.get() >= 2);
        plugin.disable();
    }

    @Test
    void unavailableHookCaptureRefreshesWithoutWarning() throws Exception {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final ScreenshotCaptureService screenshots = request -> CompletableFuture.failedStage(
                new dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureTargetUnavailableException());
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(context(List.of(file), renderers, screenshots, refreshes, warnings, new RecordingTaskScheduler()));
        plugin.enable();
        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));

        awaitCondition(() -> refreshes.get() >= 1);
        assertTrue(warnings.isEmpty());
        plugin.disable();
    }

    @Test
    void disableStopsFurtherHookCaptures() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(context(file, renderers, captures, new AtomicInteger(), List.of()));
        plugin.enable();
        plugin.disable();

        plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
        assertEquals(0, captures[0]);
        assertTrue(renderers.isEmpty());
    }

    @Test
    void shutdownClearsAllReferencesAndRegistrations() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        plugin.init(context(file, renderers, new int[] {0}, new AtomicInteger(), List.of()));
        plugin.enable();
        plugin.shutdown();

        assertFalse(plugin.isEnabled());
        assertTrue(renderers.isEmpty());
    }

    @Test
    void unavailableContributionServiceDegradesToNoPopupWithoutCrashing() {
        final RecentFileSummary file = new RecentFileSummary(new RecentFileId("one"), "One.cmo3");
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();

        // recentPreviews() returns the unavailable sentinel (safe mode).
        plugin.init(unsafeContext(file, captures, refreshes, warnings));
        plugin.enable();

        assertTrue(plugin.isEnabled());
        assertTrue(renderers.isEmpty());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("popup contribution unavailable")));
    }

    @Test
    void keyReleaseAndWindowFocusLostDeliverDeferredCapturesWithoutTimers() throws Exception {
        final RecentFileSummary file = new RecentFileSummary(
                new RecentFileId("one"), "One.cmo3", Optional.of(Instant.EPOCH), Optional.empty());
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final AtomicInteger refreshes = new AtomicInteger();
        final List<String> warnings = new ArrayList<>();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();
        plugin.init(context(file, renderers, captures, refreshes, warnings));
        plugin.enable();
        final javax.swing.JPanel canvas = new javax.swing.JPanel();
        try {
            // Holding a key defers capture until KEY_RELEASED.
            javax.swing.SwingUtilities.invokeAndWait(() -> plugin.onEditingInput(new java.awt.event.KeyEvent(
                    canvas,
                    java.awt.event.KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(),
                    0,
                    java.awt.event.KeyEvent.VK_SPACE,
                    ' ')));
            plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-1", "One"));
            assertEquals(0, captures[0], "held key must defer capture");
            assertTrue(plugin.hasPendingDeferredCapture());

            javax.swing.SwingUtilities.invokeAndWait(() -> plugin.onEditingInput(new java.awt.event.KeyEvent(
                    canvas,
                    java.awt.event.KeyEvent.KEY_RELEASED,
                    System.currentTimeMillis(),
                    0,
                    java.awt.event.KeyEvent.VK_SPACE,
                    ' ')));
            awaitCaptures(captures, 1);
            awaitCondition(() -> !plugin.hasPendingDeferredCapture());

            // Holding input and losing window focus clears active input and triggers capture.
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD, true, 1, 1));
            pressMouseButton(canvas);
            plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-1", "One"));
            assertEquals(1, captures[0], "held mouse button must defer capture until focus is lost");
            assertTrue(plugin.hasPendingDeferredCapture());

            final java.awt.Window window = new java.awt.Window(null);
            try {
                javax.swing.SwingUtilities.invokeAndWait(() -> plugin.onEditingInput(
                        new java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_LOST_FOCUS)));
                awaitCaptures(captures, 2);
                awaitCondition(() -> !plugin.hasPendingDeferredCapture());
            } finally {
                window.dispose();
            }
        } finally {
            plugin.disable();
        }
    }

    @Test
    void openAndSwitchActiveSkipRenderWhenPreloadedCacheMatchesLastModified() throws Exception {
        final Instant stamp = Instant.parse("2026-08-05T12:00:00Z");
        final RecentFileSummary one =
                new RecentFileSummary(new RecentFileId("one"), "One.cmo3", Optional.of(stamp), Optional.empty());
        final RecentFileSummary two =
                new RecentFileSummary(new RecentFileId("two"), "Two.cmo3", Optional.of(stamp), Optional.empty());
        final byte[] validPng = encodePng(16, 16);
        final java.util.Map<String, byte[]> diskCache = java.util.Map.of(
                dev.turboism.plugin.recentpreview.cache.PreviewCacheIndex.imageRelativePath("one"), validPng,
                dev.turboism.plugin.recentpreview.cache.PreviewCacheIndex.imageRelativePath("two"), validPng);
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final RecordingEventBus events = new RecordingEventBus();
        final PluginContext base = context(
                List.of(one, two),
                renderers,
                captures,
                new AtomicInteger(),
                new ArrayList<>(),
                new RecordingTaskScheduler(),
                events);
        final PluginStorage seededStorage = (PluginStorage) Proxy.newProxyInstance(
                PluginStorage.class.getClassLoader(), new Class<?>[] {PluginStorage.class}, (proxy, method, args) -> {
                    if (method.getName().equals("readBytes")) {
                        final dev.turboism.sdk.storage.StoragePath path =
                                (dev.turboism.sdk.storage.StoragePath) args[0];
                        return CompletableFuture.completedStage(new StorageReadResult<>(
                                Optional.ofNullable(diskCache.get(path.relativePath())), Optional.empty(), false));
                    }
                    return Proxy.getInvocationHandler(base.storage()).invoke(base.storage(), method, args);
                });
        final PluginContext seededContext = (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(), new Class<?>[] {PluginContext.class}, (proxy, method, args) -> {
                    if (method.getName().equals("storage")) {
                        return seededStorage;
                    }
                    return Proxy.getInvocationHandler(base).invoke(base, method, args);
                });
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();
        plugin.init(seededContext);
        plugin.enable();
        try {
            awaitCondition(() -> events.published.size() >= 2);
            plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
            awaitCondition(() -> !plugin.hasPendingDeferredCapture());
            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.OPEN,
                    true,
                    Optional.of("One"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            awaitCondition(() -> !plugin.hasPendingDeferredCapture());
            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("Two"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            awaitCondition(() -> !plugin.hasPendingDeferredCapture());
            // Flush the worker by performing an edit + save on Two and verifying only that 1 capture occurred.
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD, true, 1, 1));
            plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-2", "Two"));
            awaitCaptures(captures, 1);
        } finally {
            plugin.shutdown();
        }
    }

    @Test
    void uneditedSavesSkipCaptureAndHistoryEditBeforeSaveUpdatesCacheAndPublishesEvent() throws Exception {
        final Instant stamp = Instant.parse("2026-08-05T12:00:00Z");
        final RecentFileSummary one =
                new RecentFileSummary(new RecentFileId("one"), "One.cmo3", Optional.of(stamp), Optional.empty());
        final List<RecentPreviewRenderer> renderers = new ArrayList<>();
        final int[] captures = {0};
        final RecordingEventBus events = new RecordingEventBus();
        final RecentPreviewPlugin plugin = new RecentPreviewPlugin();
        plugin.init(context(
                List.of(one),
                renderers,
                captures,
                new AtomicInteger(),
                new ArrayList<>(),
                new RecordingTaskScheduler(),
                events));
        plugin.enable();
        try {
            // Initial open captures uncached model.
            plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.OPEN, "content-1", "One"));
            awaitCaptures(captures, 1);
            awaitCondition(() -> !events.published.isEmpty());
            events.published.clear();

            // Failed history event and repeated unedited saves (both callbacks) must not re-render.
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.RECORD, false, 1, 1));
            plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-1", "One"));
            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SAVE,
                    true,
                    Optional.of("One"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            awaitCondition(() -> !plugin.hasPendingDeferredCapture());
            // Drain the single-threaded capture worker before marking the document dirty so the
            // in-flight unedited-save task cannot observe the subsequent history edit.
            plugin.onPluginLifecycle(new dev.turboism.sdk.runtime.PluginLifecycleEvent(
                    "test.fence",
                    1L,
                    dev.turboism.sdk.runtime.PluginLifecycleEvent.Phase.LOAD,
                    dev.turboism.sdk.runtime.PluginLifecycleEvent.Outcome.SUCCEEDED));
            awaitCondition(() -> !events.published.isEmpty());
            events.published.clear();
            assertEquals(1, captures[0]);

            // A committed history edit marks the active document dirty so the next save refreshes once.
            plugin.onHistoryLifecycle(new dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.HistoryLifecycleEvent.Kind.UNDO, true, 1, 0));
            final java.awt.Component canvas = new javax.swing.JPanel();
            pressMouseButton(canvas);
            plugin.onProjectFileLifecycle(modelFileOn(ProjectFileOperationType.SAVE, "content-1", "One"));
            plugin.onProjectDocumentLifecycle(new dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.After(
                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.Operation.SAVE,
                    true,
                    Optional.of("One"),
                    Optional.of(dev.turboism.sdk.cubism.DocumentKind.MODEL)));
            assertEquals(1, captures[0]);
            releaseMouseButton(canvas);
            awaitCaptures(captures, 2);
            awaitCondition(() -> events.published.size() == 1);
            final RecentPreviewCapturedEvent published = (RecentPreviewCapturedEvent) events.published.get(0);
            assertEquals(one.id(), published.id());
        } finally {
            plugin.shutdown();
        }
    }

    private static ProjectFileLifecycleEvent.On modelFileOn(
            final ProjectFileOperationType operation, final String contentId, final String name) {
        return new ProjectFileLifecycleEvent.On(
                new ProjectFileOperation(
                        ProjectContentKind.MODEL, operation, Optional.of(contentId), name, Optional.empty()),
                new ProjectContentSnapshot(contentId, name, ProjectContentKind.MODEL, Optional.empty(), List.of()));
    }

    private static void awaitCaptures(final int[] captures, final int expected) {
        awaitCondition(() -> captures[0] >= expected);
        assertEquals(expected, captures[0]);
    }

    private static void pressMouseButton(final java.awt.Component canvas) throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> canvas.dispatchEvent(new java.awt.event.MouseEvent(
                canvas,
                java.awt.event.MouseEvent.MOUSE_PRESSED,
                System.currentTimeMillis(),
                java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                20,
                20,
                1,
                false,
                java.awt.event.MouseEvent.BUTTON1)));
    }

    private static void releaseMouseButton(final java.awt.Component canvas) throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(() -> canvas.dispatchEvent(new java.awt.event.MouseEvent(
                canvas,
                java.awt.event.MouseEvent.MOUSE_RELEASED,
                System.currentTimeMillis(),
                0,
                20,
                20,
                1,
                false,
                java.awt.event.MouseEvent.BUTTON1)));
    }

    private static void awaitCondition(final java.util.function.BooleanSupplier condition) {
        final long deadline = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.yield();
        }
        assertTrue(condition.getAsBoolean());
    }

    private static PluginContext context(
            final RecentFileSummary file,
            final List<RecentPreviewRenderer> renderers,
            final int[] captures,
            final AtomicInteger refreshes,
            final List<String> warnings) {
        return context(List.of(file), renderers, captures, refreshes, warnings, new RecordingTaskScheduler());
    }

    private static PluginContext context(
            final List<RecentFileSummary> files,
            final List<RecentPreviewRenderer> renderers,
            final int[] captures,
            final AtomicInteger refreshes,
            final List<String> warnings,
            final RecordingTaskScheduler tasks) {
        return context(files, renderers, captures, refreshes, warnings, tasks, new RecordingEventBus());
    }

    private static PluginContext context(
            final List<RecentFileSummary> files,
            final List<RecentPreviewRenderer> renderers,
            final int[] captures,
            final AtomicInteger refreshes,
            final List<String> warnings,
            final RecordingTaskScheduler tasks,
            final EventBus eventBus) {
        final ScreenshotCaptureService screenshots = request -> {
            captures[0]++;
            return CompletableFuture.completedStage(
                    new ScreenshotCaptureResult(request.id(), new ScreenshotImage(1, 1, png())));
        };
        return context(files, renderers, screenshots, refreshes, warnings, tasks, eventBus);
    }

    private static PluginContext context(
            final List<RecentFileSummary> files,
            final List<RecentPreviewRenderer> renderers,
            final ScreenshotCaptureService screenshots,
            final AtomicInteger refreshes,
            final List<String> warnings,
            final RecordingTaskScheduler tasks) {
        return context(files, renderers, screenshots, refreshes, warnings, tasks, new RecordingEventBus());
    }

    private static PluginContext context(
            final List<RecentFileSummary> files,
            final List<RecentPreviewRenderer> renderers,
            final ScreenshotCaptureService screenshots,
            final AtomicInteger refreshes,
            final List<String> warnings,
            final RecordingTaskScheduler tasks,
            final EventBus eventBus) {
        return context(
                files,
                renderers,
                screenshots,
                refreshes,
                warnings,
                tasks,
                eventBus,
                RecentPreviewCacheService.unavailable());
    }

    private static PluginContext context(
            final List<RecentFileSummary> files,
            final List<RecentPreviewRenderer> renderers,
            final ScreenshotCaptureService screenshots,
            final AtomicInteger refreshes,
            final List<String> warnings,
            final RecordingTaskScheduler tasks,
            final EventBus eventBus,
            final RecentPreviewCacheService cacheService) {
        final DisposableScope scope = new DisposableScope();
        final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (proxy, method, args) -> {
                    if (method.getName().equals("warn") && args != null && args.length > 0) {
                        warnings.add(String.valueOf(args[0]));
                    }
                    return null;
                });
        final PluginStorage storage = (PluginStorage) Proxy.newProxyInstance(
                PluginStorage.class.getClassLoader(), new Class<?>[] {PluginStorage.class}, (proxy, method, args) -> {
                    if (method.getName().equals("readBytes")) {
                        return CompletableFuture.completedStage(
                                new StorageReadResult<>(Optional.empty(), Optional.empty(), false));
                    }
                    if (method.getName().equals("writeBytesAtomic")) {
                        return CompletableFuture.completedStage(new StorageWriteResult(true, Optional.empty()));
                    }
                    if (method.getName().equals("writeUtf8Atomic")) {
                        return CompletableFuture.completedStage(new StorageWriteResult(true, Optional.empty()));
                    }
                    if (method.getName().equals("moveAtomic")
                            || method.getName().equals("delete")) {
                        return CompletableFuture.completedStage(new StorageMutationResult(true, Optional.empty()));
                    }
                    if (method.getName().equals("list")) {
                        return CompletableFuture.completedStage(
                                new StorageListResult(List.of(), Optional.empty(), false));
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
        final RecentFileService recentFiles = () -> List.copyOf(files);
        final RecentPreviewContributionService popups = new RecentPreviewContributionService() {
            @Override
            public Registration contribute(final RecentPreviewRenderer renderer) {
                renderers.add(renderer);
                return () -> renderers.remove(renderer);
            }

            @Override
            public void refresh() {
                refreshes.incrementAndGet();
            }
        };
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "storage" -> storage;
                    case "services" ->
                        PluginServices.builder()
                                .install(RecentFileService.class, recentFiles)
                                .install(ScreenshotCaptureService.class, screenshots)
                                .install(RecentPreviewContributionService.class, popups)
                                .install(RecentPreviewCacheService.class, cacheService)
                                .fallback(PluginServices.of((PluginContext) proxy))
                                .build();
                    case "logger" -> logger;
                    case "disposableScope" -> scope;
                    case "tasks" -> tasks;
                    case "localization" -> dev.turboism.sdk.i18n.PluginLocalization.unavailable();
                    case "uiScheduler" -> new FakeDirectUiScheduler();
                    case "eventBus" -> eventBus;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static final class RecordingTaskScheduler implements PluginTaskScheduler {
        private final List<FixedDelayTaskRequest> fixedDelay = new ArrayList<>();
        private final AtomicInteger closedHandles = new AtomicInteger();

        @Override
        public TaskSubmission submit(final PluginTaskRequest request) {
            throw new UnsupportedOperationException("submit");
        }

        @Override
        public TaskSubmission scheduleWithFixedDelay(final FixedDelayTaskRequest request) {
            fixedDelay.add(request);
            return new TaskSubmission(
                    TaskSubmissionStatus.ACCEPTED,
                    new TaskHandle() {
                        private boolean closed;

                        @Override
                        public TaskId id() {
                            return request.id();
                        }

                        @Override
                        public TaskProgress progress() {
                            return new TaskProgress(0, Optional.empty());
                        }

                        @Override
                        public boolean cancel() {
                            closed = true;
                            return !closed;
                        }

                        @Override
                        public CompletionStage<TaskOutcome> completion() {
                            return null;
                        }

                        @Override
                        public void close() {
                            if (!closed) {
                                closed = true;
                                closedHandles.incrementAndGet();
                            }
                        }
                    },
                    Optional.empty());
        }
    }

    private static final class RecordingCacheBroker implements RecentPreviewCacheService {
        private ReplayHandler replayHandler;

        @Override
        public CompletionStage<Boolean> delete(final RecentFileId id) {
            return CompletableFuture.completedStage(false);
        }

        @Override
        public Registration provide(final DeletionHandler handler) {
            return () -> {};
        }

        @Override
        public Registration provide(final DeletionHandler deletionHandler, final ReplayHandler replayHandler) {
            this.replayHandler = replayHandler;
            return () -> this.replayHandler = null;
        }

        @Override
        public CompletionStage<Void> requestReplay() {
            return replayHandler == null ? CompletableFuture.completedStage(null) : replayHandler.replay();
        }
    }

    private static final class RecordingEventBus implements EventBus {
        private final List<TurboismEvent> published = new CopyOnWriteArrayList<>();

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type, final java.util.function.Consumer<T> listener) {
            return () -> {};
        }

        @Override
        public <T extends TurboismEvent> void publish(final T event) {
            published.add(event);
        }
    }

    private static CancellationToken noopToken() {
        return new CancellationToken() {
            @Override
            public boolean isCancellationRequested() {
                return false;
            }

            @Override
            public void checkCanceled() {}
        };
    }

    private static PluginContext unsafeContext(
            final RecentFileSummary file,
            final int[] captures,
            final AtomicInteger refreshes,
            final List<String> warnings) {
        final PluginContext safe = context(file, new ArrayList<>(), captures, refreshes, warnings);
        final PluginServiceDirectory safeServices = safe.services();
        final PluginServiceDirectory withoutPreviews = new PluginServiceDirectory() {
            @Override
            public java.util.Set<PluginService> installed() {
                final java.util.Set<PluginService> installed = java.util.EnumSet.copyOf(safeServices.installed());
                installed.remove(PluginService.RECENT_PREVIEWS);
                return installed;
            }

            @Override
            public <T> Optional<T> find(final Class<T> serviceType) {
                return serviceType == RecentPreviewContributionService.class
                        ? Optional.empty()
                        : safeServices.find(serviceType);
            }
        };
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "services" -> withoutPreviews;
                    default ->
                        java.lang.reflect.Proxy.getInvocationHandler(safe).invoke(proxy, method, args);
                });
    }

    private static byte[] png() {
        return java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
    }
}
