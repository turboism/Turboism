package dev.turboism.kernel.logging;

import dev.turboism.ui.appearance.HostThemeReadiness;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Defers Turboism's writes into Cubism's native log palette until the host theme installs.
 *
 * <p>Cubism fixes one foreground per log level on the first native write, taking the color from
 * {@code UIManager}. Before the host look-and-feel populates the {@code CubismCommon.*} keys the
 * theme yields its magenta sentinel, so a notice written during startup paints every later native
 * log line magenta for the session. A notice submitted here runs once the theme colors exist; one
 * whose theme never arrives is dropped and stays visible in Turboism's own log instead.</p>
 */
public final class NativeLogGate {

    /** Default maximum time in milliseconds to wait for host theme readiness. */
    public static final long THEME_TIMEOUT_MILLIS = 30_000L;

    private static final String THREAD_NAME = "turboism-native-log";

    private NativeLogGate() {}

    /**
     * Publishes one native log write after the host theme colors are installed.
     *
     * @param publish write to perform against the Cubism log palette
     * @param skip receives one diagnostic when the theme never arrives or the write fails
     */
    public static void publishWhenReady(final Runnable publish, final Consumer<String> skip) {
        publishWhenReady(publish, skip, THEME_TIMEOUT_MILLIS);
    }

    /**
     * {@link #publishWhenReady(Runnable, Consumer)} with a bounded theme wait for tests.
     *
     * @param publish write to perform against the Cubism log palette
     * @param skip receives one diagnostic when the theme never arrives or the write fails
     * @param timeoutMillis maximum wait in milliseconds for theme readiness
     */
    public static void publishWhenReady(final Runnable publish, final Consumer<String> skip, final long timeoutMillis) {
        Objects.requireNonNull(publish, "publish");
        final Consumer<String> diagnostics = Objects.requireNonNull(skip, "skip");
        // Both the theme wait and the UIManager reads stay off the startup thread, which owns the
        // host handoff and must never park behind a busy EDT.
        final Thread thread = new Thread(
                () -> {
                    if (!HostThemeReadiness.awaitInstalled(timeoutMillis)) {
                        diagnostics.accept("Host theme colors were not installed; native log write skipped");
                        return;
                    }
                    publish(publish, diagnostics);
                },
                THREAD_NAME);
        thread.setDaemon(true);
        thread.start();
    }

    private static void publish(final Runnable publish, final Consumer<String> diagnostics) {
        try {
            publish.run();
        } catch (RuntimeException | LinkageError failure) {
            diagnostics.accept("Native log write failed safely: " + failure);
        }
    }
}
