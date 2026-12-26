package dev.turboism.ui.appearance;

import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Shared FlatLaf custom-defaults properties file and authoritative in-memory publication state.
 *
 * <p>The legacy hook agent wrote theme overrides to a runtime properties file
 * and restored the native look by deleting it and calling
 * {@code FlatLaf.updateUI()} (missing sources are skipped). Turboism uses one
 * fixed file in the JVM temp directory so both the startup appearance coordinator
 * and the runtime appearance provider share the same source: applying writes
 * it, restoring deletes it. Wine isolates each Cubism prefix's temp directory,
 * so separate sessions never share the file.</p>
 *
 * <p>Publication status is tracked authoritatively in memory so rendering paths such as
 * {@code ThemedHostSurface} can query {@link #isPublished()} on the Swing EDT without triggering
 * filesystem {@code stat} calls. Disk writes and deletes are serialized onto a dedicated single
 * daemon thread with a monotonic sequence counter so rapid alternating operations always converge
 * on disk to the latest committed UI state.</p>
 */
public final class ThemeRuntimeProperties {

    private static final String FILE_NAME = "turboism-theme-runtime.properties";
    private static final String APPEARANCE_COMPONENT = "appearance";
    private static final long DEFAULT_FLUSH_TIMEOUT_MILLIS = 10_000L;

    private static final Object STATE_LOCK = new Object();
    private static final AtomicBoolean PUBLISHED = new AtomicBoolean(false);
    private static long sequence;
    private static volatile Consumer<Thread> ioThreadObserver;

    private static final ExecutorService PERSISTENCE_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        final Thread thread = new Thread(runnable, "turboism-theme-properties-io");
        thread.setDaemon(true);
        return thread;
    });

    private ThemeRuntimeProperties() {}

    /**
     * Returns the fixed location of the shared FlatLaf custom-defaults file in the JVM temp
     * directory.
     *
     * @return the fixed location of the shared FlatLaf custom-defaults file; the file need not
     *     exist
     */
    public static Path path() {
        return Path.of(System.getProperty("java.io.tmpdir"), FILE_NAME);
    }

    /**
     * Reports whether a Turboism theme currently publishes overrides.
     *
     * <p>Reads the authoritative in-memory publication flag without touching the filesystem, so
     * frequent calls on the Swing EDT never block on disk I/O.</p>
     *
     * @return {@code true} while a Turboism theme override is currently published
     */
    public static boolean isPublished() {
        return PUBLISHED.get();
    }

    /**
     * Marks overrides as published in memory and enqueues an asynchronous off-EDT write to the
     * shared properties file.
     *
     * <p>Safe to call from the Swing EDT: performs no disk I/O on the calling thread. Multiple
     * calls are serialized strictly in submission order; obsolete intermediate writes are skipped
     * when a newer write or delete has already been submitted.</p>
     *
     * @param values the FlatLaf defaults to publish
     */
    public static void enqueueWrite(final Map<String, String> values) {
        submitWrite(values, null);
    }

    /**
     * Marks overrides as unpublished in memory and enqueues an asynchronous off-EDT deletion of the
     * shared properties file.
     *
     * <p>Safe to call from the Swing EDT: performs no disk I/O on the calling thread.</p>
     */
    public static void enqueueDelete() {
        submitDelete();
    }

    /**
     * Replaces the shared properties file with one {@code key=value} line per entry, in
     * iteration order, UTF-8 encoded, waiting for the serialized off-EDT writer to finish.
     *
     * <p>Intended for off-EDT callers (such as startup coordination) that need the file present on
     * disk before registering it with FlatLaf.</p>
     *
     * @param values the FlatLaf defaults to publish
     * @throws IOException when the file cannot be written
     */
    public static void write(final Map<String, String> values) throws IOException {
        final AtomicReference<IOException> failure = new AtomicReference<>();
        final Future<?> future = submitWrite(values, failure);
        awaitFuture(future);
        final IOException ioFailure = failure.get();
        if (ioFailure != null) {
            throw ioFailure;
        }
    }

    /**
     * Marks overrides as unpublished and removes the shared properties file through the serialized
     * off-EDT queue, waiting for the queued deletion to finish.
     *
     * <p>Best effort: an I/O failure is logged and swallowed, and a missing file is not an
     * error.</p>
     */
    public static void delete() {
        awaitFuture(submitDelete());
    }

    /**
     * Waits until all previously submitted persistence tasks have completed on the off-EDT writer
     * thread. Primarily intended for deterministic verification in tests.
     *
     * @return {@code true} when the persistence queue drained before the default timeout
     */
    static boolean flush() {
        return awaitPendingPersistence(DEFAULT_FLUSH_TIMEOUT_MILLIS);
    }

    /**
     * Waits up to {@code timeoutMillis} for all previously submitted persistence tasks to finish
     * on the off-EDT writer thread.
     *
     * @param timeoutMillis maximum wait time in milliseconds
     * @return {@code true} when all pending tasks completed before the timeout elapsed
     */
    static boolean awaitPendingPersistence(final long timeoutMillis) {
        final Future<?> barrier = PERSISTENCE_EXECUTOR.submit(() -> {});
        try {
            barrier.get(Math.max(0L, timeoutMillis), TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (TimeoutException | ExecutionException failure) {
            return false;
        }
    }

    /** Package-private test hook invoked on the thread performing actual filesystem I/O. */
    static void setIoThreadObserverForTest(final Consumer<Thread> observer) {
        ioThreadObserver = observer;
    }

    private static Future<?> submitWrite(
            final Map<String, String> values, final AtomicReference<IOException> failureSink) {
        Objects.requireNonNull(values, "values");
        final Map<String, String> snapshot = copyPreservingOrder(values);
        final long opSeq;
        synchronized (STATE_LOCK) {
            PUBLISHED.set(true);
            opSeq = ++sequence;
            return PERSISTENCE_EXECUTOR.submit(() -> executeWrite(opSeq, snapshot, failureSink));
        }
    }

    private static Future<?> submitDelete() {
        final long opSeq;
        synchronized (STATE_LOCK) {
            PUBLISHED.set(false);
            opSeq = ++sequence;
            return PERSISTENCE_EXECUTOR.submit(() -> executeDelete(opSeq));
        }
    }

    private static void executeWrite(
            final long opSeq, final Map<String, String> snapshot, final AtomicReference<IOException> failureSink) {
        if (isSuperseded(opSeq)) {
            return;
        }
        notifyIoThreadObserver();
        try {
            final StringBuilder content = new StringBuilder();
            for (Map.Entry<String, String> entry : snapshot.entrySet()) {
                content.append(entry.getKey())
                        .append('=')
                        .append(entry.getValue())
                        .append('\n');
            }
            Files.writeString(path(), content.toString(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            if (failureSink != null) {
                failureSink.set(exception);
            }
            RuntimeDiagnostics.warn(
                    APPEARANCE_COMPONENT,
                    "Off-EDT write of " + FILE_NAME + " failed: "
                            + exception.getClass().getSimpleName());
        }
    }

    private static void executeDelete(final long opSeq) {
        if (isSuperseded(opSeq)) {
            return;
        }
        notifyIoThreadObserver();
        try {
            Files.deleteIfExists(path());
        } catch (IOException exception) {
            // Best-effort; FlatLaf skips missing sources, and a stale file only
            // re-applies values that updateUI would recompute anyway.
            RuntimeDiagnostics.warn(
                    APPEARANCE_COMPONENT,
                    "Off-EDT delete of " + FILE_NAME + " failed: "
                            + exception.getClass().getSimpleName());
        }
    }

    private static void notifyIoThreadObserver() {
        final Consumer<Thread> observer = ioThreadObserver;
        if (observer != null) {
            observer.accept(Thread.currentThread());
        }
    }

    private static boolean isSuperseded(final long opSeq) {
        synchronized (STATE_LOCK) {
            return opSeq != sequence;
        }
    }

    private static void awaitFuture(final Future<?> future) {
        try {
            future.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException failure) {
            RuntimeDiagnostics.warn(
                    APPEARANCE_COMPONENT,
                    "Off-EDT persistence task failed unexpectedly: "
                            + failure.getCause().getClass().getSimpleName());
        }
    }

    private static Map<String, String> copyPreservingOrder(final Map<String, String> values) {
        final LinkedHashMap<String, String> copy = new LinkedHashMap<>(values.size());
        for (Map.Entry<String, String> entry : values.entrySet()) {
            copy.put(entry.getKey(), entry.getValue());
        }
        return Collections.unmodifiableMap(copy);
    }
}
