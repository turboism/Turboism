package dev.turboism.plugin.physicsgifrecorder.service;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import dev.turboism.plugin.physicsgifrecorder.encoder.ApngEncoder;
import dev.turboism.plugin.physicsgifrecorder.encoder.GifFrameEncoder;
import dev.turboism.plugin.physicsgifrecorder.ui.GifExportSettingsDialog;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.preview.PreviewFrameSource;
import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiScheduler;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Preview GIF recording: the state machine, the frame loop, the export policy and the control strip.
 *
 * <p>This is feature business logic, so it lives with the feature. The runtime contributes the
 * generic surface it needs — {@link PreviewFrameSource}: read one frame, put my strip here — while
 * this class owns the recording states, the pause/resume semantics, the disk-backed encoder, the
 * Gifsicle invocation, the pixel/size policy and every user-visible string.</p>
 *
 * <p>Threading: commands arrive on the host UI thread and only flip state; the frame loop and the
 * export run on one plugin-owned worker thread, which reads frames through the capability instead
 * of touching the OpenGL context itself. All strip updates go through the source, which marshals
 * them.</p>
 */
public final class GifRecordingController implements AutoCloseable {

    private static final String ACTION_RECORD = "record";
    private static final String ACTION_STOP = "stop";
    private static final String ACTION_DISCARD = "discard";
    private static final String ACTION_FPS = "fps";

    private static final int DEFAULT_FPS = 30;
    private static final int MIN_FPS = 1;
    private static final int MAX_FPS = 50;

    /** Counter publishes at this interval; per-frame UI updates would rebuild the strip 30×/s. */
    private static final long STATUS_INTERVAL_NANOS = TimeUnit.MILLISECONDS.toNanos(250);

    /**
     * Reserved status cell at the end of the transport row: one text line.
     *
     * <p>The width is a floor, not a cap: the cell stretches into the spare width of a wider pane.
     * A longer message, such as a saved file name, is clipped inside the cell. The recorder aborts
     * when the preview size changes, so the strip keeps one row and a constant height.</p>
     */
    private static final int STATUS_CELL_WIDTH = 96;

    private static final int STATUS_CELL_HEIGHT = 24;

    /** Frame rate carries two digits, so its field stays narrow and leaves width for the status. */
    private static final int FPS_CELL_WIDTH = 56;

    private static final int FPS_CELL_HEIGHT = 24;

    /** Bundled Lucide alpha masks; the runtime tints each mask with the active theme foreground. */
    private static final String ICON_DIRECTORY = "/icons/lucide/";

    private static final String ICON_SUFFIX = ".png";

    private static final String ICON_RECORD = "circle";

    private static final String ICON_PAUSE = "pause";

    private static final String ICON_RESUME = "play";

    private static final String ICON_STOP = "square";

    private static final String ICON_DISCARD = "x";

    private static final byte[] NO_ICON = new byte[0];

    /** Bound on one capability capture; a wedged host readback must not stall the recording. */
    private static final long CAPTURE_TIMEOUT_SECONDS = 30L;

    /** Maximum raw frames buffered between capture and background GIF encoding. */
    static final int DEFAULT_MAX_QUEUED_FRAMES = 8;

    /** Maximum total raw pixel bytes buffered between capture and background GIF encoding (32 MiB). */
    static final long DEFAULT_MAX_QUEUED_BYTES = 32L * 1024L * 1024L;

    /** Bounded wait for the background encoder thread to unwind on abort/cancel. */
    private static final long ENCODER_ABORT_JOIN_MILLIS = 5_000L;

    private final PluginLocalization i18n;
    private final PluginLogger logger;
    private final UiScheduler uiScheduler;
    private final OutcomeSink outcomes;
    private final FrameSinkFactory sinkFactory;
    private final int maxQueuedFrames;
    private final long maxQueuedBytes;
    private final java.util.Map<String, byte[]> icons = new java.util.concurrent.ConcurrentHashMap<>();
    private final Object gate = new Object();
    private final Object stripUpdateLock = new Object();
    private volatile State state = State.IDLE;
    private volatile boolean closed;
    private PreviewFrameSource source;
    private Registration strip;
    private int fps = DEFAULT_FPS;
    private int recordedFrames;
    private long lastStatusNanos;
    private String status = " ";
    private Thread worker;
    private GifExportSettingsDialog exportDialog;

    /**
     * Creates a recording controller with a no-op outcome sink.
     *
     * @param i18n localization bundle
     * @param logger plugin logger
     * @param uiScheduler UI thread scheduler
     */
    public GifRecordingController(
            final PluginLocalization i18n, final PluginLogger logger, final UiScheduler uiScheduler) {
        this(i18n, logger, uiScheduler, (severity, message) -> {});
    }

    /**
     * Creates a recording controller publishing export outcomes to the given sink.
     *
     * @param i18n localization bundle
     * @param logger plugin logger
     * @param uiScheduler UI thread scheduler
     * @param outcomes terminal export outcome sink
     */
    public GifRecordingController(
            final PluginLocalization i18n,
            final PluginLogger logger,
            final UiScheduler uiScheduler,
            final OutcomeSink outcomes) {
        this(
                i18n,
                logger,
                uiScheduler,
                outcomes,
                GifRecordingController::openGifSink,
                DEFAULT_MAX_QUEUED_FRAMES,
                DEFAULT_MAX_QUEUED_BYTES);
    }

    /**
     * Creates a recording controller with a custom frame sink factory and queue limits.
     *
     * @param i18n localization bundle
     * @param logger plugin logger
     * @param uiScheduler UI thread scheduler
     * @param outcomes terminal export outcome sink
     * @param sinkFactory factory opening the disk-backed frame sink
     * @param maxQueuedFrames maximum buffered frames between capture and encoding
     * @param maxQueuedBytes maximum buffered pixel bytes between capture and encoding
     */
    public GifRecordingController(
            final PluginLocalization i18n,
            final PluginLogger logger,
            final UiScheduler uiScheduler,
            final OutcomeSink outcomes,
            final FrameSinkFactory sinkFactory,
            final int maxQueuedFrames,
            final long maxQueuedBytes) {
        this.i18n = i18n;
        this.logger = logger;
        this.uiScheduler = uiScheduler;
        this.outcomes = outcomes;
        this.sinkFactory = Objects.requireNonNull(sinkFactory, "sinkFactory");
        if (maxQueuedFrames < 1) {
            throw new IllegalArgumentException("maxQueuedFrames must be positive");
        }
        if (maxQueuedBytes < 1L) {
            throw new IllegalArgumentException("maxQueuedBytes must be positive");
        }
        this.maxQueuedFrames = maxQueuedFrames;
        this.maxQueuedBytes = maxQueuedBytes;
    }

    /** The recording states the strip and the commands drive. */
    public enum State {
        /** Ready and not recording. */
        IDLE,
        /** Actively capturing frames. */
        RECORDING,
        /** Capture paused with recorded frames retained. */
        PAUSED,
        /** Finalizing frame capture before export. */
        STOPPING,
        /** Encoding and saving the recorded frames. */
        EXPORTING,
        /** Discarding the active recording or export. */
        CANCELLING
    }

    /**
     * Binds the strip to {@code target}, replacing a previous binding.
     *
     * @param target the focused preview source, never {@code null}
     */
    public void bind(final PreviewFrameSource target) {
        final PreviewFrameSource stale;
        synchronized (gate) {
            if (source == target) return;
            if (closed) {
                // A binding attempted after teardown is refused, and the source it offered is
                // released here so the caller never has to track that race.
                closeQuietly(target);
                return;
            }
            stale = source;
            source = target;
            strip = null;
        }
        if (stale != null) closeQuietly(stale);
        final Registration attached = target.attachControls(renderStrip(), this::onControl);
        synchronized (gate) {
            if (source == target && !closed) {
                strip = attached;
                return;
            }
        }
        attached.close();
    }

    /**
     * Releases the current binding: the strip goes away and the source is closed.
     *
     * @param expected the source the caller bound; a superseded source is left to its own binding
     */
    public void unbind(final PreviewFrameSource expected) {
        final PreviewFrameSource stale;
        final Registration attached;
        synchronized (gate) {
            if (source != expected) return;
            stale = source;
            attached = strip;
            source = null;
            strip = null;
        }
        if (attached != null) attached.close();
        if (stale != null) closeQuietly(stale);
    }

    /** @return the current recording state, for diagnostics probes and lifecycle tests */
    public GifRecordingController.State state() {
        return state;
    }

    /**
     * Applies one user command.
     *
     * @param desired the requested transition
     */
    public void command(final Command desired) {
        if (closed) return;
        switch (desired) {
            case RECORD_PAUSE -> {
                if (state == State.IDLE) startRecording();
                else if (state == State.RECORDING) changeState(State.PAUSED);
                else if (state == State.PAUSED) changeState(State.RECORDING);
            }
            case PAUSE -> {
                if (state == State.RECORDING) changeState(State.PAUSED);
            }
            case STOP -> {
                if (state == State.RECORDING || state == State.PAUSED) changeState(State.STOPPING);
            }
            case DISCARD -> {
                final Thread active;
                final GifExportSettingsDialog dialog;
                synchronized (gate) {
                    if (state == State.IDLE || state == State.CANCELLING) {
                        return;
                    }
                    state = State.CANCELLING;
                    gate.notifyAll();
                    status = statusText(State.CANCELLING);
                    active = worker;
                    dialog = exportDialog;
                }
                refreshStrip();
                if (active != null) active.interrupt();
                if (dialog != null) dialog.close();
            }
        }
    }

    /** The commands a shortcut or a strip control dispatches. */
    public enum Command {
        /** Starts recording when idle, or toggles between recording and paused. */
        RECORD_PAUSE,
        /** Pauses an active recording. */
        PAUSE,
        /** Stops recording and starts export. */
        STOP,
        /** Cancels and discards the active recording or export. */
        DISCARD
    }

    @Override
    public void close() {
        final PreviewFrameSource stale;
        final Registration attached;
        final Thread active;
        final GifExportSettingsDialog dialog;
        synchronized (gate) {
            if (closed) return;
            closed = true;
            stale = source;
            attached = strip;
            source = null;
            strip = null;
            active = worker;
            dialog = exportDialog;
        }
        if (active != null) active.interrupt();
        if (dialog != null) dialog.close();
        if (attached != null) attached.close();
        if (stale != null) closeQuietly(stale);
    }

    private void onControl(final String actionId, final Optional<UiActionEvent> event) {
        switch (actionId) {
            case ACTION_RECORD -> command(Command.RECORD_PAUSE);
            case ACTION_STOP -> command(Command.STOP);
            case ACTION_DISCARD -> command(Command.DISCARD);
            case ACTION_FPS -> applyRate(event);
            default -> {
                // An unknown id belongs to a strip revision this controller no longer owns.
            }
        }
    }

    private void applyRate(final Optional<UiActionEvent> event) {
        if (state != State.IDLE) return;
        final String text = event.map(UiActionEvent::value)
                .filter(UiActionEvent.TextValue.class::isInstance)
                .map(UiActionEvent.TextValue.class::cast)
                .map(UiActionEvent.TextValue::value)
                .orElse("");
        try {
            final int parsed = Integer.parseInt(text.trim());
            if (parsed < MIN_FPS || parsed > MAX_FPS) throw new NumberFormatException(text);
            synchronized (gate) {
                fps = parsed;
            }
        } catch (NumberFormatException invalid) {
            logger.warn("GIF frame rate must be between " + MIN_FPS + " and " + MAX_FPS + "; keeping " + fps);
            refreshStrip();
        }
    }

    private void startRecording() {
        final PreviewFrameSource target;
        final int rate;
        synchronized (gate) {
            target = source;
            rate = fps;
        }
        if (target == null) {
            publishStatus(i18n.text("gif.no-preview"));
            return;
        }
        synchronized (gate) {
            recordedFrames = 0;
        }
        changeState(State.RECORDING);
        final Thread thread = new Thread(() -> runRecording(target, rate), "turboism-physics-gif-recorder");
        thread.setDaemon(true);
        synchronized (gate) {
            worker = thread;
        }
        thread.start();
    }

    /** Waits without capturing while paused; stopping keeps a first frame for an immediate stop. */
    private boolean awaitFrame(final long deadline) throws InterruptedException {
        synchronized (gate) {
            while (true) {
                checkCancelled();
                if (state == State.STOPPING) return recordedFrames == 0;
                if (state == State.PAUSED) {
                    gate.wait();
                    continue;
                }
                final long remaining = deadline - System.nanoTime();
                if (remaining <= 0) return true;
                TimeUnit.NANOSECONDS.timedWait(gate, remaining);
            }
        }
    }

    private void runRecording(final PreviewFrameSource target, final int rate) {
        Path raw = null;
        Outcome outcome = Outcome.silent(i18n.text("gif.cancelled"));
        try {
            raw = Files.createTempFile("turboism-physics-", ".gif");
            int width = 0;
            int height = 0;
            try (FrameSink encoder = sinkFactory.open(raw, rate)) {
                final BoundedFrameQueue queue = new BoundedFrameQueue(maxQueuedFrames, maxQueuedBytes);
                final AtomicReference<Throwable> encoderFailure = new AtomicReference<>();
                final Thread encoderThread =
                        new Thread(() -> runEncoder(queue, encoder, encoderFailure), "turboism-physics-gif-encoder");
                encoderThread.setDaemon(true);
                encoderThread.start();
                boolean normalDrain = false;
                try {
                    long next = System.nanoTime();
                    while (awaitFrame(next)) {
                        final long started = System.nanoTime();
                        final PreviewRawFrame frame = awaitRawCapture(target);
                        if (recordedFrames == 0) {
                            width = frame.width();
                            height = frame.height();
                        } else if (width != frame.width() || height != frame.height()) {
                            throw new IllegalStateException(i18n.text("gif.resized"));
                        }
                        rethrowIfFailed(encoderFailure.get());
                        if (!queue.put(frame)) {
                            rethrowIfFailed(encoderFailure.get());
                            break;
                        }
                        synchronized (gate) {
                            recordedFrames++;
                        }
                        publishFrameCount();
                        // Never burst to catch up after slow rendering/encoding.
                        next = Math.max(started + TimeUnit.SECONDS.toNanos(1) / rate, System.nanoTime());
                    }
                    queue.finish();
                    encoderThread.join();
                    normalDrain = true;
                    rethrowIfFailed(encoderFailure.get());
                } finally {
                    if (!normalDrain) {
                        queue.abort();
                        encoderThread.interrupt();
                        joinQuietly(encoderThread);
                    }
                }
            }
            checkCancelled();
            changeState(State.EXPORTING);
            outcome = exportRecording(raw, width, height, recordedFrames);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable failure) {
            outcome = Outcome.warning(i18n.text("gif.failed") + " " + failure.getMessage());
            logger.error("GIF recording failed", failure);
        } finally {
            deleteTemporary(raw);
            final Outcome finalOutcome = outcome;
            synchronized (gate) {
                worker = null;
                exportDialog = null;
                if (!closed) {
                    state = State.IDLE;
                    // The strip carries live transport progress only. A finished export belongs on
                    // the host status bar, where it does not sit in the frame-rate line.
                    status = statusText(State.IDLE);
                }
            }
            refreshStrip();
            finalOutcome.publishTo(outcomes);
        }
    }

    private static void runEncoder(
            final BoundedFrameQueue queue, final FrameSink encoder, final AtomicReference<Throwable> encoderFailure) {
        BufferedImage reusable = null;
        try {
            while (true) {
                final PreviewRawFrame frame = queue.take();
                if (frame == null) {
                    return;
                }
                if (reusable == null
                        || reusable.getWidth() != frame.width()
                        || reusable.getHeight() != frame.height()) {
                    reusable = new BufferedImage(frame.width(), frame.height(), BufferedImage.TYPE_INT_RGB);
                }
                copyRawPixels(frame, reusable);
                encoder.append(reusable);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            queue.abort();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            encoderFailure.compareAndSet(null, fatal);
            queue.abort();
            throw fatal;
        } catch (Throwable failure) {
            encoderFailure.compareAndSet(null, failure);
            queue.abort();
        }
    }

    private static void copyRawPixels(final PreviewRawFrame frame, final BufferedImage target) {
        final int[] dst = ((DataBufferInt) target.getRaster().getDataBuffer()).getData();
        final byte[] src = frame.pixels();
        final int step = frame.format().bytesPerPixel();
        for (int i = 0, s = 0; i < dst.length; i++, s += step) {
            dst[i] = ((src[s] & 0xFF) << 16) | ((src[s + 1] & 0xFF) << 8) | (src[s + 2] & 0xFF);
        }
    }

    private static void rethrowIfFailed(final Throwable failure) throws Exception {
        if (failure == null) {
            return;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof Exception exception) {
            throw exception;
        }
        throw new IllegalStateException("GIF encoder failed", failure);
    }

    private static void joinQuietly(final Thread thread) {
        final boolean wasInterrupted = Thread.interrupted();
        try {
            thread.join(ENCODER_ABORT_JOIN_MILLIS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            if (wasInterrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private PreviewRawFrame awaitRawCapture(final PreviewFrameSource target)
            throws InterruptedException, ExecutionException, TimeoutException {
        return target.captureRaw().toCompletableFuture().get(CAPTURE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private Outcome exportRecording(final Path raw, final int width, final int height, final int count)
            throws InterruptedException {
        String error = null;
        while (true) {
            checkCancelled();
            publishStatus(i18n.text("gif.export"));
            final String previousFailure = error;
            final GifExportSettingsDialog.Settings settings = showDialog(width, height, previousFailure);
            if (settings == null) {
                // A cancelled dialog is not news; a failure the operator dismissed still is.
                return error == null ? Outcome.silent(i18n.text("gif.cancelled")) : Outcome.warning(error);
            }
            checkCancelled();
            Path optimized = null;
            try {
                final Path destination = settings.destination();
                if (settings.format() == GifExportSettingsDialog.Format.APNG) {
                    // Animated PNG needs no optimizer: it is written straight from the recording.
                    optimized = Files.createTempFile(destination.getParent(), ".turboism-physics-", ".png");
                    publishStatus(i18n.text("gif.encoding"));
                    ApngEncoder.write(raw, optimized, frameDelayMillis());
                } else {
                    optimized = Files.createTempFile(destination.getParent(), ".turboism-physics-", ".gif");
                    publishStatus(i18n.text("gif.optimizing"));
                    GifFrameEncoder.optimize(
                            settings.executable(),
                            raw,
                            optimized,
                            settings.maxBytes(),
                            settings.width(),
                            settings.height(),
                            count);
                }
                checkCancelled();
                synchronized (gate) {
                    checkCancelled();
                    publish(optimized, destination);
                }
                final GifExportSettingsDialog dialog = exportDialog;
                if (dialog != null) dialog.rememberDirectory(destination);
                return Outcome.info(i18n.text("gif.saved") + " " + destination.getFileName() + " ("
                        + Files.size(destination) + " B)");
            } catch (GifFrameEncoder.OptimizerUnavailableException missing) {
                checkCancelled();
                // Keep the recording and tell the operator how to recover; the unoptimized path
                // needs no optimizer at all.
                error = i18n.format("gif.gifsicle.missing", missing.executable());
                logger.warn("GIF optimizer is unavailable: " + missing.executable());
            } catch (IOException failure) {
                checkCancelled();
                error = i18n.text("gif.failed") + " " + failure.getMessage();
                logger.error("GIF export failed; recording retained for retry", failure);
            } finally {
                deleteTemporary(optimized);
            }
        }
    }

    /** Replaces the destination with the finished recording, preferring a single atomic rename. */
    private static void publish(final Path optimized, final Path destination) throws IOException {
        PluginAtomicFiles.moveReplacing(optimized, destination, PluginAtomicFiles.Durability.NONE);
    }

    /**
     * Shows the export dialog on the host UI thread and waits for its answer.
     *
     * <p>The dialog is modal over the Editor, so the wait must stay interruptible: cancelling the
     * recording disposes the dialog, which makes the pending {@code show} return and this method
     * throw {@link InterruptedException} on its next poll.
     *
     * <p>A dialog that fails to open is reported as an export failure, not as a cancellation, so the
     * user learns the recording could not be exported instead of reading a silent cancel.</p>
     */
    private GifExportSettingsDialog.Settings showDialog(final int width, final int height, final String previousFailure)
            throws InterruptedException {
        final Object[] answer = new Object[1];
        final RuntimeException[] broken = new RuntimeException[1];
        final CountDownLatch settled = new CountDownLatch(1);
        uiScheduler.runOnUiThread(() -> {
            try {
                final GifExportSettingsDialog dialog;
                synchronized (gate) {
                    if (closed || state == State.CANCELLING) return;
                    if (exportDialog == null) exportDialog = new GifExportSettingsDialog(i18n, logger, width, height);
                    dialog = exportDialog;
                }
                answer[0] = dialog.show(previousFailure);
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (RuntimeException failure) {
                // A broken dialog is a failure, not a cancel: the caller must report it instead of
                // deleting the recording silently as if the operator had cancelled.
                logger.error("GIF export dialog failed", failure);
                broken[0] = failure;
            } finally {
                settled.countDown();
            }
        });
        checkCancelled();
        settled.await();
        checkCancelled();
        if (broken[0] != null) {
            throw new IllegalStateException("export settings dialog failed", broken[0]);
        }
        return (GifExportSettingsDialog.Settings) answer[0];
    }

    /** Per-frame delay of the recording, in milliseconds. */
    private int frameDelayMillis() {
        final int currentFps;
        synchronized (gate) {
            currentFps = fps;
        }
        return (int) Math.max(1L, Math.round(1000.0 / Math.max(1, currentFps)));
    }

    private void checkCancelled() throws InterruptedException {
        if (closed || state == State.CANCELLING || Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }

    private void deleteTemporary(final Path path) {
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException failure) {
            logger.error("GIF temporary cleanup failed", failure);
        }
    }

    private void changeState(final State value) {
        synchronized (gate) {
            state = value;
            gate.notifyAll();
            status = statusText(value);
        }
        refreshStrip();
    }

    private void publishFrameCount() {
        final long now = System.nanoTime();
        if (now - lastStatusNanos < STATUS_INTERVAL_NANOS) return;
        lastStatusNanos = now;
        synchronized (gate) {
            if (state != State.RECORDING) return;
            status = statusText(State.RECORDING);
        }
        refreshStrip();
    }

    private void publishStatus(final String value) {
        synchronized (gate) {
            status = value;
        }
        refreshStrip();
    }

    private String statusText(final State value) {
        return switch (value) {
            case IDLE -> " ";
            case RECORDING -> i18n.text("gif.recording") + " " + recordedFrames;
            case PAUSED -> i18n.text("gif.status.paused") + " " + recordedFrames;
            case STOPPING -> i18n.text("gif.preparing");
            case EXPORTING -> i18n.text("gif.export");
            case CANCELLING -> i18n.text("gif.cancelling");
        };
    }

    private void refreshStrip() {
        synchronized (stripUpdateLock) {
            final PreviewFrameSource target;
            final State current;
            final String statusText;
            final int currentFps;
            synchronized (gate) {
                if (closed || source == null) return;
                target = source;
                current = state;
                statusText = status;
                currentFps = fps;
            }
            try {
                target.updateControls(renderStrip(current, statusText, currentFps));
            } catch (ThreadDeath | VirtualMachineError fatal) {
                throw fatal;
            } catch (RuntimeException stale) {
                logger.debug("GIF control strip update dropped: " + stale.getMessage());
            }
        }
    }

    /**
     * Renders the strip as one row: transport icon buttons, frame rate and status.
     *
     * <p>Every cell keeps a constant height while the status text changes, because a taller strip
     * shrinks the preview and the recorder then aborts on a preview that changed size.</p>
     */
    private PanelView renderStrip() {
        final State current;
        final String statusText;
        final int currentFps;
        synchronized (gate) {
            current = state;
            statusText = status;
            currentFps = fps;
        }
        return renderStrip(current, statusText, currentFps);
    }

    private PanelView renderStrip(final State current, final String statusText, final int currentFps) {
        final boolean endable = canEndRecording(current);
        return PanelView.row(
                control(ACTION_RECORD, recordIcon(current), recordLabel(current), canToggleRecording(current)),
                control(ACTION_STOP, ICON_STOP, i18n.text("gif.control.stop"), endable),
                control(ACTION_DISCARD, ICON_DISCARD, i18n.text("gif.control.discard"), endable),
                PanelView.centered(
                        PanelView.textInput(ACTION_FPS, i18n.text("gif.fps"), Integer.toString(currentFps), ACTION_FPS),
                        FPS_CELL_WIDTH,
                        FPS_CELL_HEIGHT),
                PanelView.centered(PanelView.text(statusText), STATUS_CELL_WIDTH, STATUS_CELL_HEIGHT));
    }

    /** Stop and discard act only on a recording that is running or paused. */
    private static boolean canEndRecording(final State current) {
        return current == State.RECORDING || current == State.PAUSED;
    }

    /** The record control toggles only while no export or cancellation is running. */
    private static boolean canToggleRecording(final State current) {
        return current == State.IDLE || canEndRecording(current);
    }

    /**
     * Builds one strip control from a bundled Lucide mask.
     *
     * <p>A missing mask falls back to a text button, so a stripped build keeps every command
     * reachable instead of showing an empty control.</p>
     */
    private PanelView control(final String actionId, final String iconName, final String label, final boolean enabled) {
        final byte[] icon = icons.computeIfAbsent(iconName, this::loadIcon);
        return icon.length == 0
                ? PanelView.button(actionId, label, actionId)
                : PanelView.colorIconButton(actionId, icon, label, actionId, enabled);
    }

    private byte[] loadIcon(final String name) {
        final String path = ICON_DIRECTORY + name + ICON_SUFFIX;
        try (java.io.InputStream stream = GifRecordingController.class.getResourceAsStream(path)) {
            if (stream == null) {
                logger.warn("GIF control icon is missing: " + path);
                return NO_ICON;
            }
            return stream.readAllBytes();
        } catch (IOException failure) {
            logger.warn("GIF control icon could not be read: " + name);
            return NO_ICON;
        }
    }

    /** The transport icon that matches what a press on the record control does next. */
    private String recordIcon(final State current) {
        return switch (current) {
            case RECORDING -> ICON_PAUSE;
            case PAUSED -> ICON_RESUME;
            default -> ICON_RECORD;
        };
    }

    private String recordLabel(final State current) {
        return switch (current) {
            case RECORDING -> i18n.text("gif.control.pause");
            case PAUSED -> i18n.text("gif.control.resume");
            default -> i18n.text("gif.record");
        };
    }

    private static void closeQuietly(final PreviewFrameSource target) {
        try {
            target.close();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException alreadyGone) {
            // A source closed by its generation fence is already gone; nothing to release.
        }
    }

    private static FrameSink openGifSink(final Path destination, final int rate) throws IOException {
        final GifFrameEncoder delegate = new GifFrameEncoder(destination, rate);
        return new FrameSink() {
            @Override
            public void append(final BufferedImage image) throws IOException {
                delegate.append(image);
            }

            @Override
            public void close() throws IOException {
                delegate.close();
            }
        };
    }

    /** Disk-backed frame sink consumed by the background encoder thread. */
    public interface FrameSink extends AutoCloseable {
        /**
         * Appends one rendered frame to the recording.
         *
         * @param image frame image to write
         * @throws IOException when writing the frame fails
         */
        void append(BufferedImage image) throws IOException;

        @Override
        void close() throws IOException;
    }

    /** Factory opening a {@link FrameSink} for one recording session. */
    @FunctionalInterface
    public interface FrameSinkFactory {
        /**
         * Opens a frame sink targeting {@code destination} at the given frame rate.
         *
         * @param destination output recording path
         * @param fps target frames per second
         * @return opened frame sink
         * @throws IOException when initializing the sink fails
         */
        FrameSink open(Path destination, int fps) throws IOException;
    }

    /**
     * Publishes one finished export to the host status bar.
     *
     * <p>The strip is a transport control line; a saved-file notice there took the frame-rate cell
     * and stayed until the next recording. The plugin binds this sink to the host status region.</p>
     */
    @FunctionalInterface
    public interface OutcomeSink {
        /**
         * Publishes an export status notice.
         *
         * @param severity status severity level
         * @param message localized status message
         */
        void publish(String severity, String message);
    }

    /**
     * Terminal result of one recording run.
     *
     * @param message the text to report
     * @param severity the host status severity, or {@code null} when nothing should be published
     */
    public record Outcome(String message, String severity) {

        static Outcome info(final String message) {
            return new Outcome(message, "INFO");
        }

        static Outcome warning(final String message) {
            return new Outcome(message, "WARNING");
        }

        static Outcome silent(final String message) {
            return new Outcome(message, null);
        }

        void publishTo(final OutcomeSink sink) {
            if (severity != null) sink.publish(severity, message);
        }
    }
}
