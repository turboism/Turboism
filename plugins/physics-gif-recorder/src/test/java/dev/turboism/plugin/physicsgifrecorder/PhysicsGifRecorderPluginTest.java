package dev.turboism.plugin.physicsgifrecorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.ioutils.PluginRecursiveDeletes;
import dev.turboism.plugin.physicsgifrecorder.encoder.PngSequenceExporterTest;
import dev.turboism.plugin.physicsgifrecorder.service.FrameStagingDirectory;
import dev.turboism.plugin.physicsgifrecorder.service.GifRecordingController;
import dev.turboism.plugin.physicsgifrecorder.ui.GifExportSettingsDialog;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.preview.PreviewFrame;
import dev.turboism.sdk.cubism.preview.PreviewFrameService;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.preview.PreviewFrameSourceClosedException;
import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * The plugin owns the GIF recording feature: the shortcuts drive its state machine, its control
 * strip is the only thing bound to a preview, and no recording command reaches the retired runtime
 * seam.
 */
class PhysicsGifRecorderPluginTest {

    private final Map<String, dev.turboism.sdk.action.ActionRegistry.Action> actions = new HashMap<>();
    private final AtomicReference<PreviewFrameSource> focused = new AtomicReference<>();
    private final List<Consumer<PreviewFocusEvent>> focusListeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger delayedSchedules = new AtomicInteger();

    @Test
    void disablingThePluginCancelsTheRecorderAndReleasesEveryRegistration() throws Exception {
        final PhysicsGifRecorderPlugin plugin = enabled(plugin());

        assertEquals(4, actions.size());
        assertEquals(
                "F7",
                actions.get("physics-gif-recorder.gif.record-pause")
                        .defaultShortcut()
                        .orElseThrow());
        assertEquals(
                "Shift+F7",
                actions.get("physics-gif-recorder.gif.pause").defaultShortcut().orElseThrow());
        assertEquals(
                "F8",
                actions.get("physics-gif-recorder.gif.stop").defaultShortcut().orElseThrow());
        assertEquals(
                "F9",
                actions.get("physics-gif-recorder.gif.discard")
                        .defaultShortcut()
                        .orElseThrow());

        plugin.disable();
        assertTrue(actions.isEmpty(), "disabling the plugin must unregister its shortcuts");
        assertNull(plugin.recording(), "disabling the plugin must release the recorder");
    }

    @Test
    void shortcutsDriveThePluginStateMachine() throws Exception {
        final PhysicsGifRecorderPlugin plugin = enabled(plugin());

        for (String name : List.of("record-pause", "pause", "stop", "discard")) {
            actions.get("physics-gif-recorder.gif." + name)
                    .handler()
                    .accept(new dev.turboism.sdk.action.ActionRegistry.ActionContext() {});
        }

        assertEquals(
                GifRecordingController.State.IDLE,
                plugin.recording().state(),
                "a command with no focused preview leaves the plugin idle");
    }

    @Test
    void focusEventsBindOneControlStripToTheFocusedPreviewAndReleaseItWhenCleared() throws Exception {
        final PhysicsGifRecorderPlugin plugin = enabled(plugin());
        assertEquals(0, delayedSchedules.get(), "focus observation must not schedule any polling timer");
        final FakeSource source = new FakeSource("cubism.preview.1");
        focused.set(source);

        emitFocus(PreviewFocusEvent.focused(source));

        assertSame(source, plugin.boundSource());
        assertEquals(1, source.attachments.get(), "the strip is attached once, not repeated on duplicate focus");
        final List<String> actionIds = actionIds(source.content.get());
        assertTrue(actionIds.contains("record"), "the strip carries the record control: " + actionIds);
        assertTrue(actionIds.contains("stop"), "the strip carries the stop control: " + actionIds);
        assertTrue(actionIds.contains("discard"), "the strip carries the discard control: " + actionIds);
        assertTrue(actionIds.contains("fps"), "the strip carries the frame-rate control: " + actionIds);

        emitFocus(PreviewFocusEvent.focused(source));
        assertEquals(1, source.attachments.get(), "the same preview is not re-attached");

        focused.set(null);
        emitFocus(PreviewFocusEvent.cleared());

        assertNull(plugin.boundSource());
        assertNull(source.content.get(), "the strip is withdrawn with the preview");
        assertTrue(source.closed.get(), "the released source is closed");

        plugin.disable();
        assertTrue(focusListeners.isEmpty(), "disabling the plugin must close its preview focus subscription");
    }

    @Test
    void stripRecordControlStartsRecordingThroughTheCapability() throws Exception {
        final PhysicsGifRecorderPlugin plugin = enabled(plugin());
        final FakeSource source = new FakeSource("cubism.preview.2");
        focused.set(source);
        emitFocus(PreviewFocusEvent.focused(source));

        source.action.accept("record", Optional.empty());

        await(() -> source.captures.get() > 0, "recording reads frames through PreviewFrameSource.capture()");
        // The fake surface refuses every frame, so the recording settles back to idle instead of
        // leaving the state machine stuck in RECORDING.
        await(
                () -> plugin.recording().state() == GifRecordingController.State.IDLE,
                "a failed capture returns the state machine to idle");
        // The strip is republished after the state settles, so wait for the empty cell instead of
        // sampling it once: a slower machine still showed the previous progress text.
        await(
                () -> statusValue(source.content.get()).isBlank(),
                "a finished run leaves no notice in the frame-rate line");
        plugin.disable();
    }

    /**
     * The native preview pane is about 280 logical pixels wide, so the strip must stack the
     * transport icon buttons above the frame-rate field and the status. Counter, pause and resume
     * updates only change masks; the node layout must stay identical, because a strip that grows by
     * a line shrinks the preview and the recorder aborts on the changed preview size.
     */
    @Test
    void stripStacksControlsAndKeepsItsLayoutWhileTheRecordingStatusChanges() throws Exception {
        final byte[] png = previewPng();
        final RecordingSource source = new RecordingSource(png);
        final GifRecordingController controller = new GifRecordingController(
                TestLocalization.ENGLISH, NoopPluginLogger.INSTANCE, FakeDirectUiScheduler.direct());
        try {
            controller.bind(source);
            final PanelView idle = source.content.get();
            final PanelView.Row row = assertInstanceOf(PanelView.Row.class, idle);
            assertEquals(
                    List.of("record", "stop", "discard", "fps"),
                    actionIds(row),
                    "transport buttons and the frame-rate field share one row");
            final List<PanelView.ColorIconButton> transport = iconButtons(row);
            assertTrue(
                    transport.stream().allMatch(button -> button.pngBytes().length > 0),
                    "every transport control ships its bundled Lucide glyph");
            assertTrue(transport.get(0).enabled(), "record is available while idle");
            assertFalse(transport.get(1).enabled(), "stop is unavailable until a recording exists");
            assertFalse(transport.get(2).enabled(), "discard is unavailable until a recording exists");
            final PanelView.Centered cell = statusCell(row);
            assertTrue(cell.preferredWidth() > 0, "the status line reserves a fixed cell width");
            assertTrue(cell.preferredHeight() > 0, "the status line reserves one fixed text line");

            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(() -> statusValue(source.content.get()).startsWith("Recording"), "the counter reaches the strip");
            final PanelView recording = source.content.get();
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(() -> statusValue(source.content.get()).startsWith("Paused"), "pausing reaches the strip");
            final PanelView paused = source.content.get();
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(() -> statusValue(source.content.get()).startsWith("Recording"), "resuming reaches the strip");
            final PanelView resumed = source.content.get();

            assertEquals(layoutShape(idle), layoutShape(recording), "a counter update must not reflow the strip");
            assertEquals(layoutShape(idle), layoutShape(paused), "pausing must not reflow the strip");
            assertEquals(layoutShape(idle), layoutShape(resumed), "resuming must not reflow the strip");
            assertFalse(
                    java.util.Arrays.equals(recordMask(idle), recordMask(recording)),
                    "the record mask must show that the next press pauses");
            assertFalse(
                    java.util.Arrays.equals(recordMask(idle), recordMask(paused)),
                    "the record mask must show that the next press resumes");
            assertTrue(
                    java.util.Arrays.equals(recordMask(recording), recordMask(resumed)),
                    "resuming returns the record mask to the pause shape");
            for (int index : new int[] {1, 2}) {
                assertTrue(
                        iconButtons(row(recording)).get(index).enabled(),
                        "stop and discard accept input while a recording can be ended");
                assertTrue(
                        iconButtons(row(paused)).get(index).enabled(),
                        "stop and discard stay available while the recording is paused");
                assertTrue(
                        java.util.Arrays.equals(transportMask(recording, index), transportMask(paused, index)),
                        "stop and discard keep one glyph while a recording can be ended");
            }
            assertTrue(iconButtons(row(paused)).get(0).enabled(), "record stays available while paused");
        } finally {
            controller.command(GifRecordingController.Command.DISCARD);
            controller.close();
        }
    }

    @Test
    void discardExitsBlockedExportDialogWaitImmediately() throws Exception {
        final byte[] png = previewPng();
        final RecordingSource source = new RecordingSource(png);
        final java.util.concurrent.CountDownLatch dialogEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseDialog = new java.util.concurrent.CountDownLatch(1);
        final UiScheduler blockingUi = blockingUiScheduler(dialogEntered, releaseDialog, "fake-modal-dialog-ui");
        final GifRecordingController controller =
                new GifRecordingController(TestLocalization.ENGLISH, NoopPluginLogger.INSTANCE, blockingUi);
        try {
            controller.bind(source);
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(() -> statusValue(source.content.get()).startsWith("Recording"), "recording must start");
            controller.command(GifRecordingController.Command.STOP);
            assertTrue(
                    dialogEntered.await(3, java.util.concurrent.TimeUnit.SECONDS),
                    "export dialog must start on the UI thread");

            controller.command(GifRecordingController.Command.DISCARD);
            await(
                    () -> controller.state() == GifRecordingController.State.IDLE,
                    "Command.DISCARD must immediately interrupt and exit showDialog()");
        } finally {
            releaseDialog.countDown();
            controller.close();
        }
    }

    @Test
    void closeExitsBlockedExportDialogWaitImmediately() throws Exception {
        final byte[] png = previewPng();
        final RecordingSource source = new RecordingSource(png);
        final java.util.concurrent.CountDownLatch dialogEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseDialog = new java.util.concurrent.CountDownLatch(1);
        final UiScheduler blockingUi = blockingUiScheduler(dialogEntered, releaseDialog, "fake-modal-dialog-close-ui");
        final GifRecordingController controller =
                new GifRecordingController(TestLocalization.ENGLISH, NoopPluginLogger.INSTANCE, blockingUi);
        try {
            controller.bind(source);
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(() -> statusValue(source.content.get()).startsWith("Recording"), "recording must start");
            controller.command(GifRecordingController.Command.STOP);
            assertTrue(
                    dialogEntered.await(3, java.util.concurrent.TimeUnit.SECONDS),
                    "export dialog must start on the UI thread");

            controller.close();
            await(
                    () -> Thread.getAllStackTraces().keySet().stream()
                            .noneMatch(thread ->
                                    "turboism-physics-gif-recorder".equals(thread.getName()) && thread.isAlive()),
                    "close() must immediately interrupt and terminate the worker blocked in showDialog()");
        } finally {
            releaseDialog.countDown();
            controller.close();
        }
    }

    private static UiScheduler blockingUiScheduler(
            final java.util.concurrent.CountDownLatch dialogEntered,
            final java.util.concurrent.CountDownLatch releaseDialog,
            final String threadName) {
        return new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                final Thread ui = new Thread(
                        () -> {
                            dialogEntered.countDown();
                            try {
                                releaseDialog.await(5, java.util.concurrent.TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                        },
                        threadName);
                ui.setDaemon(true);
                ui.start();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                return () -> {};
            }
        };
    }

    private static PanelView.Centered statusCell(final PanelView row) {
        final PanelView.Row cells = assertInstanceOf(PanelView.Row.class, row);
        for (PanelView child : cells.children()) {
            if (child instanceof PanelView.Centered cell && cell.child() instanceof PanelView.Text) return cell;
        }
        throw new AssertionError("the status row has no reserved status cell: " + cells.children());
    }

    private static PanelView row(final PanelView view) {
        return assertInstanceOf(PanelView.Row.class, view);
    }

    private static List<PanelView.ColorIconButton> iconButtons(final PanelView row) {
        final PanelView.Row cells = assertInstanceOf(PanelView.Row.class, row);
        final List<PanelView.ColorIconButton> buttons = new ArrayList<>();
        for (PanelView child : cells.children()) {
            if (child instanceof PanelView.ColorIconButton button) buttons.add(button);
        }
        return buttons;
    }

    private static byte[] recordMask(final PanelView view) {
        return transportMask(view, 0);
    }

    private static byte[] transportMask(final PanelView view, final int index) {
        return iconButtons(row(view)).get(index).pngBytes();
    }

    private static String statusValue(final PanelView view) {
        final PanelView.Centered cell = statusCell(assertInstanceOf(PanelView.Row.class, view));
        return assertInstanceOf(PanelView.Text.class, cell.child()).value();
    }

    /** Layout identity of a strip: node kinds, fixed cell bounds and control ids, never text. */
    private static String layoutShape(final PanelView view) {
        final StringBuilder shape = new StringBuilder();
        appendShape(view, shape);
        return shape.toString();
    }

    private static void appendShape(final PanelView view, final StringBuilder shape) {
        if (view instanceof PanelView.Column column) {
            shape.append("column(");
            column.children().forEach(child -> appendShape(child, shape));
            shape.append(')');
        } else if (view instanceof PanelView.Row row) {
            shape.append("row(");
            row.children().forEach(child -> appendShape(child, shape));
            shape.append(')');
        } else if (view instanceof PanelView.Centered cell) {
            shape.append("cell(")
                    .append(cell.preferredWidth())
                    .append('x')
                    .append(cell.preferredHeight())
                    .append(',');
            appendShape(cell.child(), shape);
            shape.append(')');
        } else if (view instanceof PanelView.Button button) {
            shape.append("button:").append(button.actionId());
        } else if (view instanceof PanelView.TextInput input) {
            shape.append("input:").append(input.actionId()).append('=').append(input.value());
        } else if (view instanceof PanelView.Text) {
            shape.append("text");
        } else {
            shape.append(view.getClass().getSimpleName());
        }
    }

    private static byte[] previewPng() throws java.io.IOException {
        final java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB);
        final java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image, "png", png);
        return png.toByteArray();
    }

    private static void await(final java.util.function.BooleanSupplier condition, final String message)
            throws InterruptedException {
        final long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        throw new AssertionError(message);
    }

    @Test
    void repeatedEnableIsIdempotentAndDoesNotSubscribeTwice() throws Exception {
        final AtomicInteger subscriptions = new AtomicInteger();
        final AtomicInteger unsubscriptions = new AtomicInteger();
        final PreviewFrameService frames = new PreviewFrameService() {
            @Override
            public Optional<PreviewFrameSource> focused() {
                return Optional.empty();
            }

            @Override
            public Registration subscribeFocusChanges(final Consumer<PreviewFocusEvent> listener) {
                subscriptions.incrementAndGet();
                return unsubscriptions::incrementAndGet;
            }
        };
        final PhysicsGifRecorderPlugin plugin = new PhysicsGifRecorderPlugin();
        plugin.init(context(frames));

        plugin.enable();
        plugin.enable();
        assertEquals(1, subscriptions.get(), "a second enable must be a no-op");
        assertEquals(0, unsubscriptions.get());

        plugin.disable();
        assertEquals(1, unsubscriptions.get(), "disable must unsubscribe exactly once");

        plugin.enable();
        assertEquals(2, subscriptions.get(), "re-enable must subscribe again");
        plugin.shutdown();
        assertEquals(2, unsubscriptions.get(), "shutdown must unsubscribe the re-enabled listener");
    }

    @Test
    void missingGifsicleRetainsLosslessStagingForSwitchingToPngSequenceAndCleansUpOnFinish() throws Exception {
        final java.nio.file.Path tempRoot = java.nio.file.Files.createTempDirectory("physics-recorder-e2e-");
        try {
            final java.awt.image.BufferedImage frameImage = PngSequenceExporterTest.gradientRgbaFrame(24, 16, 10);
            final byte[] png =
                    PngSequenceExporterTest.toPreviewFrame(frameImage).png();
            final RecordingSource source = new RecordingSource(24, 16, png);
            final java.nio.file.Path seqDir = tempRoot.resolve("exported-seq");
            final AtomicInteger attempts = new AtomicInteger();
            final AtomicReference<String> retryFailureMessage = new AtomicReference<>();
            final List<String> publishedOutcomes = new CopyOnWriteArrayList<>();

            final GifRecordingController controller = new GifRecordingController(
                    TestLocalization.ENGLISH,
                    NoopPluginLogger.INSTANCE,
                    FakeDirectUiScheduler.direct(),
                    (severity, message) -> publishedOutcomes.add(severity + ":" + message),
                    (w, h, previousFailure) -> {
                        final int attempt = attempts.incrementAndGet();
                        if (attempt == 1) {
                            return new GifExportSettingsDialog.Settings(
                                    tempRoot.resolve("out.gif"),
                                    w,
                                    h,
                                    100_000L,
                                    tempRoot.resolve("missing-gifsicle").toString(),
                                    GifExportSettingsDialog.Format.GIF,
                                    false,
                                    java.awt.Color.WHITE);
                        }
                        retryFailureMessage.set(previousFailure);
                        return new GifExportSettingsDialog.Settings(
                                seqDir,
                                w,
                                h,
                                Long.MAX_VALUE,
                                "",
                                GifExportSettingsDialog.Format.PNG_SEQUENCE,
                                true,
                                java.awt.Color.WHITE);
                    },
                    FrameStagingDirectory.DEFAULT_MAX_STAGING_BYTES);
            try {
                controller.bind(source);
                controller.command(GifRecordingController.Command.RECORD_PAUSE);
                await(() -> statusValue(source.content.get()).startsWith("Recording"), "recording must start");
                controller.command(GifRecordingController.Command.STOP);
                await(
                        () -> controller.state() == GifRecordingController.State.IDLE && !publishedOutcomes.isEmpty(),
                        "export retry to PNG_SEQUENCE must complete");

                assertEquals(2, attempts.get(), "should retry after missing Gifsicle");
                assertTrue(
                        retryFailureMessage.get() != null
                                && retryFailureMessage.get().contains("Gifsicle"),
                        "retry prompt must report missing Gifsicle");
                assertTrue(
                        java.nio.file.Files.isRegularFile(seqDir.resolve("physics_0001.png")),
                        "exported PNG sequence must exist");
                PngSequenceExporterTest.assertPixelsBitExact(
                        frameImage,
                        javax.imageio.ImageIO.read(
                                seqDir.resolve("physics_0001.png").toFile()));
                assertFalse(
                        java.nio.file.Files.exists(controller.lastStagingDirectory()),
                        "staging directory must be deleted after export completes");
            } finally {
                controller.close();
            }
        } finally {
            PluginRecursiveDeletes.deleteQuietly(tempRoot);
        }
    }

    @Test
    void resizeAbortDeletesTemporaryStagingDirectory() throws Exception {
        final byte[] png8 = PngSequenceExporterTest.toPreviewFrame(PngSequenceExporterTest.gradientRgbaFrame(8, 8, 1))
                .png();
        final byte[] png12 = PngSequenceExporterTest.toPreviewFrame(PngSequenceExporterTest.gradientRgbaFrame(12, 8, 2))
                .png();
        final AtomicInteger calls = new AtomicInteger();
        final PreviewFrameSource resizingSource = new PreviewFrameSource() {
            @Override
            public String surfaceId() {
                return "cubism.preview.resize";
            }

            @Override
            public int width() {
                return 8;
            }

            @Override
            public int height() {
                return 8;
            }

            @Override
            public CompletionStage<PreviewFrame> capture() {
                return CompletableFuture.completedFuture(
                        calls.incrementAndGet() == 1 ? new PreviewFrame(8, 8, png8) : new PreviewFrame(12, 8, png12));
            }

            @Override
            public Registration attachControls(
                    final PanelView content, final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
                return () -> {};
            }

            @Override
            public void updateControls(final PanelView content) {}

            @Override
            public void close() {}
        };
        final List<String> outcomes = new CopyOnWriteArrayList<>();
        final GifRecordingController controller = new GifRecordingController(
                TestLocalization.ENGLISH,
                NoopPluginLogger.INSTANCE,
                FakeDirectUiScheduler.direct(),
                (severity, message) -> outcomes.add(severity + ":" + message));
        try {
            controller.bind(resizingSource);
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(
                    () -> controller.state() == GifRecordingController.State.IDLE && !outcomes.isEmpty(),
                    "resize abort must settle back to idle");
            assertTrue(outcomes.get(0).startsWith("WARNING:"));
            assertFalse(
                    java.nio.file.Files.exists(controller.lastStagingDirectory()),
                    "staging directory must be deleted on resize abort");
        } finally {
            controller.close();
        }
    }

    @Test
    void discardButtonStaysEnabledDuringStoppingAndExportingWhileStopIsDisabled() throws Exception {
        final byte[] png = previewPng();
        final java.util.concurrent.CountDownLatch captureStarted = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseCapture = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch exportEntered = new java.util.concurrent.CountDownLatch(1);
        final AtomicReference<PanelView> latestStrip = new AtomicReference<>();
        final AtomicReference<BiConsumer<String, Optional<UiActionEvent>>> stripActions = new AtomicReference<>();
        final AtomicInteger captures = new AtomicInteger();

        final PreviewFrameSource source = new PreviewFrameSource() {
            @Override
            public String surfaceId() {
                return "cubism.preview.discard-enabled";
            }

            @Override
            public int width() {
                return 8;
            }

            @Override
            public int height() {
                return 8;
            }

            @Override
            public CompletionStage<PreviewFrame> capture() {
                if (captures.incrementAndGet() == 1) {
                    return CompletableFuture.completedFuture(new PreviewFrame(8, 8, png));
                }
                captureStarted.countDown();
                return CompletableFuture.supplyAsync(() -> {
                    try {
                        releaseCapture.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return new PreviewFrame(8, 8, png);
                });
            }

            @Override
            public Registration attachControls(
                    final PanelView content, final BiConsumer<String, Optional<UiActionEvent>> actions) {
                latestStrip.set(content);
                stripActions.set(actions);
                return () -> latestStrip.set(null);
            }

            @Override
            public void updateControls(final PanelView content) {
                latestStrip.set(content);
            }

            @Override
            public void close() {}
        };

        final GifRecordingController controller = new GifRecordingController(
                TestLocalization.ENGLISH,
                NoopPluginLogger.INSTANCE,
                FakeDirectUiScheduler.direct(),
                (severity, message) -> {},
                (w, h, previousFailure) -> {
                    exportEntered.countDown();
                    try {
                        Thread.sleep(5_000L);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return null;
                    }
                    return null;
                },
                FrameStagingDirectory.DEFAULT_MAX_STAGING_BYTES);
        try {
            controller.bind(source);
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            assertTrue(captureStarted.await(3, java.util.concurrent.TimeUnit.SECONDS));

            // Transition to STOPPING while second capture is in flight.
            controller.command(GifRecordingController.Command.STOP);
            await(() -> controller.state() == GifRecordingController.State.STOPPING, "must enter STOPPING");
            await(
                    () -> !iconButtons(row(latestStrip.get())).get(1).enabled()
                            && iconButtons(row(latestStrip.get())).get(2).enabled(),
                    "STOPPING must disable stop and keep discard enabled");

            // Release capture so controller enters EXPORTING.
            releaseCapture.countDown();
            assertTrue(exportEntered.await(3, java.util.concurrent.TimeUnit.SECONDS));
            await(() -> controller.state() == GifRecordingController.State.EXPORTING, "must enter EXPORTING");
            final List<PanelView.ColorIconButton> exportingButtons = iconButtons(row(latestStrip.get()));
            assertFalse(exportingButtons.get(0).enabled(), "record must be disabled while exporting");
            assertFalse(exportingButtons.get(1).enabled(), "stop must be disabled while exporting");
            assertTrue(exportingButtons.get(2).enabled(), "discard must stay enabled while exporting");

            // Clicking the strip discard button cancels the export and cleans up staging.
            stripActions.get().accept("discard", Optional.empty());
            await(() -> controller.state() == GifRecordingController.State.IDLE, "discard must return to IDLE");
            assertFalse(
                    java.nio.file.Files.exists(controller.lastStagingDirectory()),
                    "staging directory must be deleted after discard during export");
        } finally {
            releaseCapture.countDown();
            controller.close();
        }
    }

    @Test
    void exportProgressUpdatesControlStripStatusWithoutReflow() throws Exception {
        final java.nio.file.Path tempRoot = java.nio.file.Files.createTempDirectory("physics-recorder-progress-");
        try {
            final byte[] png = previewPng();
            final List<String> observedStatuses = new CopyOnWriteArrayList<>();
            final AtomicReference<PanelView> latestStrip = new AtomicReference<>();
            final RecordingSource baseSource = new RecordingSource(png);
            final PreviewFrameSource trackingSource = new PreviewFrameSource() {
                @Override
                public String surfaceId() {
                    return baseSource.surfaceId();
                }

                @Override
                public int width() {
                    return baseSource.width();
                }

                @Override
                public int height() {
                    return baseSource.height();
                }

                @Override
                public CompletionStage<PreviewFrame> capture() {
                    return baseSource.capture();
                }

                @Override
                public Registration attachControls(
                        final PanelView view, final BiConsumer<String, Optional<UiActionEvent>> actions) {
                    latestStrip.set(view);
                    observedStatuses.add(statusValue(view));
                    return baseSource.attachControls(view, actions);
                }

                @Override
                public void updateControls(final PanelView view) {
                    latestStrip.set(view);
                    observedStatuses.add(statusValue(view));
                    baseSource.updateControls(view);
                }

                @Override
                public void close() {
                    baseSource.close();
                }
            };

            final List<String> outcomes = new CopyOnWriteArrayList<>();
            final java.nio.file.Path outApng = tempRoot.resolve("progress.png");
            final GifRecordingController controller = new GifRecordingController(
                    TestLocalization.ENGLISH,
                    NoopPluginLogger.INSTANCE,
                    FakeDirectUiScheduler.direct(),
                    (severity, message) -> outcomes.add(severity + ":" + message),
                    (w, h, previousFailure) -> new GifExportSettingsDialog.Settings(
                            outApng,
                            w,
                            h,
                            Long.MAX_VALUE,
                            "",
                            GifExportSettingsDialog.Format.APNG,
                            true,
                            java.awt.Color.WHITE),
                    FrameStagingDirectory.DEFAULT_MAX_STAGING_BYTES);
            try {
                controller.bind(trackingSource);
                final String idleShape = layoutShape(latestStrip.get());
                controller.command(GifRecordingController.Command.RECORD_PAUSE);
                await(() -> statusValue(latestStrip.get()).startsWith("Recording"), "recording must start");
                controller.command(GifRecordingController.Command.STOP);
                await(
                        () -> controller.state() == GifRecordingController.State.IDLE && !outcomes.isEmpty(),
                        "APNG export must finish");

                assertTrue(
                        observedStatuses.stream().anyMatch(text -> text.matches("Encoding \\d+/\\d+")),
                        "control strip must display frame encoding progress: " + observedStatuses);
                assertEquals(idleShape, layoutShape(latestStrip.get()), "progress updates must not reflow strip");
                assertTrue(java.nio.file.Files.isRegularFile(outApng), "exported APNG must exist");
            } finally {
                controller.close();
            }
        } finally {
            PluginRecursiveDeletes.deleteQuietly(tempRoot);
        }
    }

    @Test
    void recordingUsesCaptureRawAsyncStagingAndExportsBitExactFrames() throws Exception {
        final java.nio.file.Path tempRoot = java.nio.file.Files.createTempDirectory("physics-recorder-raw-");
        try {
            final int width = 24;
            final int height = 16;
            final java.awt.image.BufferedImage expectedFrame =
                    PngSequenceExporterTest.gradientRgbaFrame(width, height, 17);
            final PreviewRawFrame rawFrame = toRawRgbaFrame(expectedFrame);
            final AtomicInteger rawCaptures = new AtomicInteger();
            final AtomicInteger pngCaptures = new AtomicInteger();
            final PreviewFrameSource rawSource = new PreviewFrameSource() {
                @Override
                public String surfaceId() {
                    return "cubism.preview.raw";
                }

                @Override
                public int width() {
                    return width;
                }

                @Override
                public int height() {
                    return height;
                }

                @Override
                public CompletionStage<PreviewFrame> capture() {
                    pngCaptures.incrementAndGet();
                    throw new AssertionError("recording loop must call captureRaw(), not capture()");
                }

                @Override
                public CompletionStage<PreviewRawFrame> captureRaw() {
                    rawCaptures.incrementAndGet();
                    return CompletableFuture.completedFuture(rawFrame);
                }

                @Override
                public Registration attachControls(
                        final PanelView content, final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
                    return () -> {};
                }

                @Override
                public void updateControls(final PanelView content) {}

                @Override
                public void close() {}
            };

            final java.nio.file.Path seqDir = tempRoot.resolve("seq");
            final List<String> outcomes = new CopyOnWriteArrayList<>();
            final GifRecordingController controller = new GifRecordingController(
                    TestLocalization.ENGLISH,
                    NoopPluginLogger.INSTANCE,
                    FakeDirectUiScheduler.direct(),
                    (severity, message) -> outcomes.add(severity + ":" + message),
                    (w, h, previousFailure) -> new GifExportSettingsDialog.Settings(
                            seqDir,
                            w,
                            h,
                            Long.MAX_VALUE,
                            "",
                            GifExportSettingsDialog.Format.PNG_SEQUENCE,
                            true,
                            java.awt.Color.WHITE),
                    FrameStagingDirectory.DEFAULT_MAX_STAGING_BYTES);
            try {
                controller.bind(rawSource);
                controller.command(GifRecordingController.Command.RECORD_PAUSE);
                await(() -> rawCaptures.get() >= 3, "recording must capture multiple raw frames");
                controller.command(GifRecordingController.Command.STOP);
                await(
                        () -> controller.state() == GifRecordingController.State.IDLE && !outcomes.isEmpty(),
                        "export after async raw staging must complete");

                assertEquals(0, pngCaptures.get(), "capture() must not be called when captureRaw() is available");
                assertTrue(outcomes.get(0).startsWith("INFO:"), "unexpected outcome: " + outcomes);
                PngSequenceExporterTest.assertPixelsBitExact(
                        expectedFrame,
                        javax.imageio.ImageIO.read(
                                seqDir.resolve("physics_0001.png").toFile()));
                assertFalse(
                        java.nio.file.Files.exists(controller.lastStagingDirectory()),
                        "staging directory must be deleted after export");
                assertNoLiveStagerThreads();
            } finally {
                controller.close();
            }
        } finally {
            PluginRecursiveDeletes.deleteQuietly(tempRoot);
        }
    }

    @Test
    void stagingLimitExceededAbortsRecordingAndCleansUpStagingAndWorkers() throws Exception {
        final PreviewRawFrame rawFrame = toRawRgbaFrame(PngSequenceExporterTest.gradientRgbaFrame(32, 32, 5));
        final PreviewFrameSource rawSource = new PreviewFrameSource() {
            @Override
            public String surfaceId() {
                return "cubism.preview.limit";
            }

            @Override
            public int width() {
                return 32;
            }

            @Override
            public int height() {
                return 32;
            }

            @Override
            public CompletionStage<PreviewFrame> capture() {
                throw new AssertionError("expected captureRaw()");
            }

            @Override
            public CompletionStage<PreviewRawFrame> captureRaw() {
                return CompletableFuture.completedFuture(rawFrame);
            }

            @Override
            public Registration attachControls(
                    final PanelView content, final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
                return () -> {};
            }

            @Override
            public void updateControls(final PanelView content) {}

            @Override
            public void close() {}
        };
        final List<String> outcomes = new CopyOnWriteArrayList<>();
        final GifRecordingController controller = new GifRecordingController(
                TestLocalization.ENGLISH,
                NoopPluginLogger.INSTANCE,
                FakeDirectUiScheduler.direct(),
                (severity, message) -> outcomes.add(severity + ":" + message),
                null,
                16L);
        try {
            controller.bind(rawSource);
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(
                    () -> controller.state() == GifRecordingController.State.IDLE && !outcomes.isEmpty(),
                    "exceeding maxStagingBytes must abort recording and return to IDLE");
            assertTrue(outcomes.get(0).startsWith("WARNING:"), "expected warning outcome: " + outcomes);
            assertFalse(
                    java.nio.file.Files.exists(controller.lastStagingDirectory()),
                    "staging directory must be deleted when staging limit is exceeded");
            assertNoLiveStagerThreads();
        } finally {
            controller.close();
        }
    }

    @Test
    void captureRawFailureFailsFastAndReleasesAllResources() throws Exception {
        final PreviewFrameSource failingRawSource = new PreviewFrameSource() {
            @Override
            public String surfaceId() {
                return "cubism.preview.raw-fail";
            }

            @Override
            public int width() {
                return 16;
            }

            @Override
            public int height() {
                return 16;
            }

            @Override
            public CompletionStage<PreviewFrame> capture() {
                throw new AssertionError("expected captureRaw()");
            }

            @Override
            public CompletionStage<PreviewRawFrame> captureRaw() {
                final CompletableFuture<PreviewRawFrame> failed = new CompletableFuture<>();
                failed.completeExceptionally(new IllegalStateException("GPU readback error"));
                return failed;
            }

            @Override
            public Registration attachControls(
                    final PanelView content, final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
                return () -> {};
            }

            @Override
            public void updateControls(final PanelView content) {}

            @Override
            public void close() {}
        };
        final List<String> outcomes = new CopyOnWriteArrayList<>();
        final GifRecordingController controller = new GifRecordingController(
                TestLocalization.ENGLISH,
                NoopPluginLogger.INSTANCE,
                FakeDirectUiScheduler.direct(),
                (severity, message) -> outcomes.add(severity + ":" + message));
        try {
            controller.bind(failingRawSource);
            controller.command(GifRecordingController.Command.RECORD_PAUSE);
            await(
                    () -> controller.state() == GifRecordingController.State.IDLE && !outcomes.isEmpty(),
                    "captureRaw failure must settle back to IDLE");
            assertTrue(outcomes.get(0).startsWith("WARNING:"), "expected warning outcome: " + outcomes);
            assertFalse(
                    java.nio.file.Files.exists(controller.lastStagingDirectory()),
                    "staging directory must be deleted on captureRaw failure");
            assertNoLiveStagerThreads();
        } finally {
            controller.close();
        }
    }

    private static PreviewRawFrame toRawRgbaFrame(final java.awt.image.BufferedImage image) {
        final int width = image.getWidth();
        final int height = image.getHeight();
        final byte[] rgba = new byte[width * height * 4];
        int offset = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int argb = image.getRGB(x, y);
                rgba[offset++] = (byte) ((argb >>> 16) & 0xFF);
                rgba[offset++] = (byte) ((argb >>> 8) & 0xFF);
                rgba[offset++] = (byte) (argb & 0xFF);
                rgba[offset++] = (byte) ((argb >>> 24) & 0xFF);
            }
        }
        return new PreviewRawFrame(width, height, PreviewRawFrame.PixelFormat.RGBA, rgba);
    }

    private static void assertNoLiveStagerThreads() {
        final boolean anyAlive = Thread.getAllStackTraces().keySet().stream()
                .anyMatch(thread -> thread.getName().startsWith("turboism-physics-frame-stager-") && thread.isAlive());
        assertFalse(anyAlive, "staging worker threads must terminate when recording ends");
    }

    private PhysicsGifRecorderPlugin enabled(final PhysicsGifRecorderPlugin plugin) throws Exception {
        plugin.init(context(new PreviewFrameService() {
            @Override
            public Optional<PreviewFrameSource> focused() {
                return Optional.ofNullable(focused.get());
            }

            @Override
            public Registration subscribeFocusChanges(final Consumer<PreviewFocusEvent> listener) {
                focusListeners.add(listener);
                final PreviewFrameSource current = focused.get();
                listener.accept(current == null ? PreviewFocusEvent.cleared() : PreviewFocusEvent.focused(current));
                return () -> focusListeners.remove(listener);
            }
        }));
        plugin.enable();
        return plugin;
    }

    private void emitFocus(final PreviewFocusEvent event) {
        for (Consumer<PreviewFocusEvent> listener : focusListeners) {
            listener.accept(event);
        }
    }

    private PhysicsGifRecorderPlugin plugin() {
        return new PhysicsGifRecorderPlugin();
    }

    private PluginContext context(final PreviewFrameService frames) {
        final UiScheduler scheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                delayedSchedules.incrementAndGet();
                return () -> {};
            }
        };
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "logger" -> logger();
                    case "localization" -> TestLocalization.ENGLISH;
                    case "uiScheduler" -> scheduler;
                    case "actions" ->
                        (dev.turboism.sdk.action.ActionRegistry) (id, action) -> {
                            actions.put(id, action);
                            return () -> actions.remove(id);
                        };
                    case "services" ->
                        PluginServices.builder()
                                .install(PreviewFrameService.class, frames)
                                .fallback(PluginServices.of((PluginContext) proxy))
                                .build();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static List<String> actionIds(final PanelView view) {
        final List<String> ids = new ArrayList<>();
        collect(view, ids);
        return ids;
    }

    private static void collect(final PanelView view, final List<String> ids) {
        if (view instanceof PanelView.Row row) row.children().forEach(child -> collect(child, ids));
        else if (view instanceof PanelView.Column column) column.children().forEach(child -> collect(child, ids));
        else if (view instanceof PanelView.Centered centered) collect(centered.child(), ids);
        else if (view instanceof PanelView.Button button) ids.add(button.actionId());
        else if (view instanceof PanelView.IconButton iconButton) ids.add(iconButton.actionId());
        else if (view instanceof PanelView.ColorIconButton colorIcon) ids.add(colorIcon.actionId());
        else if (view instanceof PanelView.TextInput input) ids.add(input.actionId());
        else if (view instanceof PanelView.Select select) ids.add(select.actionId());
        else if (view instanceof PanelView.Toggle toggle) ids.add(toggle.actionId());
    }

    private static PluginLogger logger() {
        return (PluginLogger) Proxy.newProxyInstance(
                PluginLogger.class.getClassLoader(),
                new Class<?>[] {PluginLogger.class},
                (proxy, method, arguments) -> null);
    }

    /** A preview source that serves readable frames, so the strip can be observed in every state. */
    private static final class RecordingSource implements PreviewFrameSource {

        private final String id = "cubism.preview.frames";
        private final int width;
        private final int height;
        private final byte[] png;
        private final AtomicReference<PanelView> content = new AtomicReference<>();

        private RecordingSource(final byte[] png) {
            this(8, 8, png);
        }

        private RecordingSource(final int width, final int height, final byte[] png) {
            this.width = width;
            this.height = height;
            this.png = png;
        }

        @Override
        public String surfaceId() {
            return id;
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }

        @Override
        public CompletionStage<PreviewFrame> capture() {
            return CompletableFuture.completedFuture(new PreviewFrame(width, height, png));
        }

        @Override
        public Registration attachControls(
                final PanelView view, final BiConsumer<String, Optional<UiActionEvent>> actions) {
            content.set(view);
            return () -> content.set(null);
        }

        @Override
        public void updateControls(final PanelView view) {
            content.set(view);
        }

        @Override
        public void close() {}
    }

    /** A preview source the plugin can bind, edit and release without a host surface. */
    private static final class FakeSource implements PreviewFrameSource {

        private final String id;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final AtomicInteger attachments = new AtomicInteger();
        private final AtomicInteger captures = new AtomicInteger();
        private final AtomicInteger updates = new AtomicInteger();
        private final AtomicReference<PanelView> content = new AtomicReference<>();
        private volatile BiConsumer<String, Optional<UiActionEvent>> action = (id, event) -> {};

        private FakeSource(final String id) {
            this.id = id;
        }

        @Override
        public String surfaceId() {
            return id;
        }

        @Override
        public int width() {
            return 640;
        }

        @Override
        public int height() {
            return 480;
        }

        @Override
        public CompletionStage<PreviewFrame> capture() {
            captures.incrementAndGet();
            final CompletableFuture<PreviewFrame> failed = new CompletableFuture<>();
            failed.completeExceptionally(new PreviewFrameSourceClosedException());
            return failed;
        }

        @Override
        public Registration attachControls(
                final PanelView view, final BiConsumer<String, Optional<UiActionEvent>> actions) {
            attachments.incrementAndGet();
            content.set(view);
            action = actions;
            return () -> content.set(null);
        }

        @Override
        public void updateControls(final PanelView view) {
            updates.incrementAndGet();
            if (content.get() != null) content.set(view);
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
