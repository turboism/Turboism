package dev.turboism.tests.plugin;

import java.awt.Dialog;
import java.awt.Window;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/**
 * Dependency-free Swing EDT and host-window helpers shared by standalone validation probes.
 */
public final class WindowsProbeSwingSupport {

    private static final long DEFAULT_EDT_TIMEOUT_MILLIS = 5_000L;

    private WindowsProbeSwingSupport() {}

    /** Executes {@code call} on the Swing EDT with the default timeout. */
    public static <T> T onEdt(final Callable<T> call) throws Exception {
        return onEdt(call, DEFAULT_EDT_TIMEOUT_MILLIS);
    }

    /** Executes {@code call} on the Swing EDT and fails if execution exceeds {@code timeoutMillis}. */
    public static <T> T onEdt(final Callable<T> call, final long timeoutMillis) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) return call.call();
        final AtomicReference<T> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final CountDownLatch completed = new CountDownLatch(1);
        SwingUtilities.invokeLater(() -> {
            try {
                result.set(call.call());
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                completed.countDown();
            }
        });
        if (!completed.await(timeoutMillis, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("EDT execution timed out after " + timeoutMillis + "ms");
        }
        final Throwable error = failure.get();
        if (error != null) {
            if (error instanceof Exception exception) throw exception;
            throw new RuntimeException(error);
        }
        return result.get();
    }

    /** Runs {@code operation} immediately on the EDT or schedules it via {@code invokeLater}. */
    public static void onEdt(final Runnable operation) {
        if (SwingUtilities.isEventDispatchThread()) {
            operation.run();
        } else {
            SwingUtilities.invokeLater(operation);
        }
    }

    /** Selects the largest visible, displayable non-dialog window from {@code windows}. */
    public static Window selectHostWindow(final Window[] windows) {
        Window target = null;
        long largestArea = -1L;
        for (final Window window : windows) {
            if (window instanceof Dialog || !window.isDisplayable() || !window.isVisible()) continue;
            final long area = (long) window.getWidth() * window.getHeight();
            if (area > largestArea) {
                target = window;
                largestArea = area;
            }
        }
        if (target == null) throw new IllegalStateException("No visible, displayable non-dialog host window found.");
        return target;
    }
}
