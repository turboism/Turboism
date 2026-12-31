package dev.turboism.screenshot;

import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.workspace.ScreenshotCaptureAdapter;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.CubismRenderedPixels;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureRequest;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureTargetUnavailableException;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

/**
 * Host-session-scoped screenshot capture and PNG encoding engine shared across plugin contexts.
 *
 * <p>Owns at most one {@code turboism-preview-encode} daemon thread per session (created lazily on
 * the first native capture) and shuts it down via {@link #close()} when the host session closes.
 * Blank-frame pixel sampling and PNG encoding execute on this background thread so the Swing EDT
 * only performs the native offscreen render call itself.</p>
 */
public final class SharedScreenshotCaptureEngine implements AutoCloseable {

    /** Upper bound on the dense-grid samples used by the blank-render check. */
    private static final int MAX_SOLIDITY_SAMPLES = 100_000;

    /** Diagnostic component shared with recent-preview logs. */
    private static final String DIAGNOSTIC_COMPONENT = "recent-preview";

    /** Thread name for the session-shared background PNG encoder. */
    static final String ENCODER_THREAD_NAME = "turboism-preview-encode";

    private final ScreenshotCaptureAdapter adapter;
    private final Supplier<CubismModelAccess> modelAccess;
    private final Supplier<Optional<RecentFileId>> currentFileId;
    private final Object encoderLock = new Object();
    private volatile boolean closed;
    private ExecutorService encoder;

    /**
     * Creates a shared screenshot capture engine.
     *
     * @param adapter the component capture pipeline used when the native render is unavailable
     * @param modelAccess resolves the session model access
     * @param currentFileId supplies the active project's recent-file id, or {@code null} when no
     *     target guard is bound
     */
    public SharedScreenshotCaptureEngine(
            final ScreenshotCaptureAdapter adapter,
            final Supplier<CubismModelAccess> modelAccess,
            final Supplier<Optional<RecentFileId>> currentFileId) {
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.modelAccess = Objects.requireNonNull(modelAccess, "modelAccess");
        this.currentFileId = currentFileId;
    }

    /**
     * Captures a bounded screenshot for {@code request}.
     *
     * @param request the bounded capture request
     * @return a completion stage yielding the encoded screenshot
     */
    public CompletionStage<ScreenshotCaptureResult> capture(final ScreenshotCaptureRequest request) {
        final ScreenshotCaptureRequest target = Objects.requireNonNull(request, "request");
        if (closed) {
            return CompletableFuture.failedStage(new ScreenshotCaptureTargetUnavailableException());
        }
        final CompletableFuture<ScreenshotCaptureResult> result = new CompletableFuture<>();
        final Runnable task = () -> captureOnEdt(target, result);
        // Dispatch asynchronously to the Swing EDT so scheduler worker threads never block on
        // EdtDispatch and trip task-budget timeouts during model loading or native rendering.
        if (SwingUtilities.isEventDispatchThread()) {
            task.run();
        } else {
            SwingUtilities.invokeLater(task);
        }
        return result;
    }

    /**
     * Reports whether the underlying capture adapter is currently available.
     *
     * @return {@code true} when captures can be served
     */
    public boolean isAvailable() {
        if (closed) {
            return false;
        }
        // A probe failure (for example host-session teardown running on this
        // thread) means the host is unavailable; the contract never throws.
        try {
            return adapter.available();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Shuts down the shared background encoder thread pool; idempotent.
     */
    @Override
    public void close() {
        final ExecutorService active;
        synchronized (encoderLock) {
            closed = true;
            active = encoder;
            encoder = null;
        }
        if (active != null) {
            active.shutdownNow();
        }
    }

    boolean isClosed() {
        return closed;
    }

    private ExecutorService acquireEncoder() {
        synchronized (encoderLock) {
            if (closed) {
                return null;
            }
            if (encoder == null) {
                encoder = RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(ENCODER_THREAD_NAME));
            }
            return encoder;
        }
    }

    private void captureOnEdt(
            final ScreenshotCaptureRequest target, final CompletableFuture<ScreenshotCaptureResult> result) {
        if (closed) {
            result.completeExceptionally(new ScreenshotCaptureTargetUnavailableException());
            return;
        }
        try {
            if (!matchesActiveTarget(target.id())) {
                result.completeExceptionally(new ScreenshotCaptureTargetUnavailableException());
                return;
            }
            if (tryCaptureNativeOnEdt(target, result)) {
                return;
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnoseFallback("native-capture:unexpected " + failure.getClass().getSimpleName());
        }
        forwardFallback(target, result);
    }

    private boolean matchesActiveTarget(final RecentFileId requestedId) {
        if (currentFileId == null) {
            return true;
        }
        final Optional<RecentFileId> activeId;
        try {
            activeId = currentFileId.get();
        } catch (RuntimeException failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnoseFallback(
                    "native-capture:target-check-failed " + failure.getClass().getSimpleName());
            return true;
        }
        if (activeId == null) {
            return true;
        }
        return activeId.isPresent() && activeId.get().equals(requestedId);
    }

    /**
     * Renders the active model natively on the EDT and schedules blank-frame validation and PNG
     * encoding on the shared background thread.
     *
     * @return {@code true} when native pixels were captured and queued for off-EDT inspection and
     *     encoding, or {@code false} when the component pipeline must run as a fallback
     */
    private boolean tryCaptureNativeOnEdt(
            final ScreenshotCaptureRequest target, final CompletableFuture<ScreenshotCaptureResult> result) {
        final long edtWorkStart = System.nanoTime();
        final CubismModelAccess access;
        try {
            access = modelAccess.get();
        } catch (RuntimeException unavailable) {
            FatalErrors.rethrowIfFatal(unavailable);
            diagnoseFallback("native-capture:model-access-error "
                    + unavailable.getClass().getSimpleName());
            return false;
        }
        if (access == null || !access.isAvailable()) {
            diagnoseFallback("native-capture:model-access-unavailable");
            return false;
        }
        final CubismRenderedPixels pixels;
        try {
            pixels = access.active().renderPixels(target.maxWidth(), target.maxHeight());
        } catch (UnsupportedOperationException | IllegalStateException unavailable) {
            diagnoseFallback("native-capture:render-unavailable "
                    + unavailable.getClass().getSimpleName()
                    + ": "
                    + unavailable.getMessage());
            return false;
        } catch (RuntimeException failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnoseFallback(
                    "native-capture:render-failed " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            return false;
        }
        if (pixels == null || pixels.width() < 1 || pixels.height() < 1) {
            diagnoseFallback("native-capture:render-blank");
            return false;
        }
        diagnoseRenderDuration(edtWorkStart, pixels.width(), pixels.height());
        final ExecutorService activeEncoder = acquireEncoder();
        if (activeEncoder == null) {
            result.completeExceptionally(new ScreenshotCaptureTargetUnavailableException());
            return true;
        }
        try {
            activeEncoder.execute(() -> encodeOrFallback(target, pixels, result));
        } catch (RejectedExecutionException rejected) {
            result.completeExceptionally(new ScreenshotCaptureTargetUnavailableException());
        }
        return true;
    }

    private void encodeOrFallback(
            final ScreenshotCaptureRequest target,
            final CubismRenderedPixels pixels,
            final CompletableFuture<ScreenshotCaptureResult> result) {
        if (closed) {
            result.completeExceptionally(new ScreenshotCaptureTargetUnavailableException());
            return;
        }
        try {
            if (isBlank(pixels)) {
                diagnoseFallback("native-capture:render-blank");
                forwardFallback(target, result);
                return;
            }
            encodePng(target, pixels, result);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            result.completeExceptionally(failure);
        }
    }

    /** Reports the EDT stall one native render caused, so heavy-model captures stay measurable. */
    private static void diagnoseRenderDuration(final long edtWorkStartNanos, final int width, final int height) {
        try {
            RuntimeDiagnostics.info(
                    DIAGNOSTIC_COMPONENT,
                    "native-capture:render ms="
                            + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - edtWorkStartNanos)
                            + " size=" + width + "x" + height);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    private static void encodePng(
            final ScreenshotCaptureRequest target,
            final CubismRenderedPixels pixels,
            final CompletableFuture<ScreenshotCaptureResult> result) {
        try {
            final byte[] encoded = encodeRenderedPixelsPng(pixels);
            result.complete(new ScreenshotCaptureResult(
                    target.id(), new ScreenshotImage(pixels.width(), pixels.height(), encoded)));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            result.completeExceptionally(failure);
        }
    }

    static byte[] encodeRenderedPixelsPng(final CubismRenderedPixels pixels) throws IOException {
        final int width = pixels.width();
        final int height = pixels.height();
        final int[] argb = pixels.argb();
        final byte[] fast = FastPngEncoder.encodeArgbToBytes(argb, width, height);
        if (fast != null) {
            return fast;
        }
        return encodeRenderedPixelsFallbackPng(argb, width, height);
    }

    static byte[] encodeRenderedPixelsFallbackPng(final int[] argb, final int width, final int height)
            throws IOException {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        try {
            image.setRGB(0, 0, width, height, argb, 0, width);
            final ByteArrayOutputStream png = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", png)) {
                throw new IllegalStateException("PNG writer is unavailable");
            }
            return png.toByteArray();
        } finally {
            image.flush();
        }
    }

    private void forwardFallback(
            final ScreenshotCaptureRequest target, final CompletableFuture<ScreenshotCaptureResult> result) {
        try {
            adapter.capture(target).whenComplete((captured, failure) -> {
                if (failure != null) {
                    result.completeExceptionally(failure);
                } else {
                    result.complete(captured);
                }
            });
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            result.completeExceptionally(failure);
        }
    }

    private static void diagnoseFallback(final String message) {
        try {
            RuntimeDiagnostics.warn(DIAGNOSTIC_COMPONENT, message);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    /**
     * Whether the render sampled as effectively one colour. A blank render means the Editor
     * produced an empty surface, so the component pipeline is asked instead of publishing a
     * featureless thumbnail.
     */
    private static boolean isBlank(final CubismRenderedPixels pixels) {
        final int width = pixels.width();
        final int height = pixels.height();
        final int stride = Math.max(1, (int) Math.ceil(Math.sqrt((double) width * height / MAX_SOLIDITY_SAMPLES)));
        final int firstColor = pixels.argbAt(0, 0);
        for (int y = 0; y < height; y += stride) {
            for (int x = 0; x < width; x += stride) {
                if (pixels.argbAt(x, y) != firstColor) {
                    return false;
                }
            }
        }
        return true;
    }
}
