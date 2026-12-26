package dev.turboism.runtime.log;

import dev.turboism.internal.Requirements;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Process-wide route for framework diagnostics that must not leak into Cubism's native log. */
public final class RuntimeDiagnostics {

    /** Severity of one framework diagnostic record. */
    public enum Level {
        /** Fine-grained trace diagnostics for low-level debugging. */
        TRACE,
        /** Detailed diagnostic events useful during development and troubleshooting. */
        DEBUG,
        /** Informational lifecycle and operational milestones. */
        INFO,
        /** Recoverable anomalies or degraded conditions. */
        WARN,
        /** Failures that impaired an operation or subsystem. */
        ERROR
    }

    /** Where framework diagnostic records are delivered. */
    @FunctionalInterface
    public interface Sink {
        /**
         * Reports whether callers should prepare optional diagnostics at this level. Implementations
         * must be cheap and thread-safe; existing sinks accept every level by default.
         *
         * @param level diagnostic severity to query
         * @return {@code true} if diagnostics at {@code level} should be emitted
         */
        default boolean isEnabled(final Level level) {
            return true;
        }

        /**
         * Receives one diagnostic record.
         *
         * <p>Called from arbitrary threads, including premain-phase replay; a sink must be
         *   cheap and must not throw — the caller swallows its failures.</p>
         *
         * @param level the record severity
         * @param component the subsystem the record belongs to
         * @param message the human-readable record text
         * @param failure the associated throwable, or {@code null}
         */
        void write(Level level, String component, String message, Throwable failure);
    }

    private static final int PENDING_LIMIT = 256;
    private static final Sink NONE = (level, component, message, failure) -> {};
    private static final Object STATE_LOCK = new Object();
    private static final AtomicReference<Sink> SINK = new AtomicReference<>(NONE);
    private static final java.util.List<Entry> PENDING = new java.util.ArrayList<>();

    private RuntimeDiagnostics() {}

    /**
     * Replaces the process-wide diagnostics sink; rejects a null sink. Diagnostics emitted before
     * the first sink is installed are buffered (bounded by {@code PENDING_LIMIT}) and replayed to
     * the new sink in order, so premain-phase records are not silently dropped.
     *
     * @param sink non-null diagnostics sink to install
     */
    public static void install(final Sink sink) {
        final java.util.List<Entry> pending;
        synchronized (STATE_LOCK) {
            SINK.set(Objects.requireNonNull(sink, "sink"));
            pending = new java.util.ArrayList<>(PENDING);
            PENDING.clear();
        }
        for (Entry entry : pending) {
            write(entry.level(), entry.component(), entry.message(), entry.failure());
        }
    }

    /** Resets the process-wide diagnostics sink to the no-op default and drops the buffer. */
    public static void clear() {
        synchronized (STATE_LOCK) {
            SINK.set(NONE);
            PENDING.clear();
        }
    }

    /**
     * Checks the installed sink without taking the startup-buffer lock. High-frequency callers
     * can skip diagnostic-only host reads and message construction when the level is disabled.
     * Returns {@code false} before installation or if the sink fails; ordinary ungated startup records
     * still use the bounded premain buffer.
     *
     * @param level diagnostic severity to query
     * @return {@code true} if a sink is installed and accepts {@code level}
     */
    public static boolean isEnabled(final Level level) {
        try {
            final Sink sink = SINK.get();
            return sink != NONE && sink.isEnabled(Objects.requireNonNull(level, "level"));
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    /**
     * Routes a TRACE diagnostic for the given component; skips on blank text.
     *
     * @param component subsystem name emitting the diagnostic
     * @param message human-readable diagnostic message
     */
    public static void trace(final String component, final String message) {
        write(Level.TRACE, component, message, null);
    }

    /**
     * Routes a DEBUG diagnostic for the given component; skips on blank text.
     *
     * @param component subsystem name emitting the diagnostic
     * @param message human-readable diagnostic message
     */
    public static void debug(final String component, final String message) {
        write(Level.DEBUG, component, message, null);
    }

    /**
     * Routes an INFO diagnostic for the given component; skips on blank text.
     *
     * @param component subsystem name emitting the diagnostic
     * @param message human-readable diagnostic message
     */
    public static void info(final String component, final String message) {
        write(Level.INFO, component, message, null);
    }

    /**
     * Routes a WARN diagnostic for the given component; skips on blank text.
     *
     * @param component subsystem name emitting the diagnostic
     * @param message human-readable diagnostic message
     */
    public static void warn(final String component, final String message) {
        write(Level.WARN, component, message, null);
    }

    /**
     * Routes an ERROR diagnostic with the optional failure for the given component.
     *
     * @param component subsystem name emitting the diagnostic
     * @param message human-readable diagnostic message
     * @param failure associated throwable, or {@code null} if none
     */
    public static void error(final String component, final String message, final Throwable failure) {
        write(Level.ERROR, component, message, failure);
    }

    private static void write(
            final Level level, final String component, final String message, final Throwable failure) {
        try {
            final Level checkedLevel = Objects.requireNonNull(level, "level");
            final String checkedComponent = Requirements.text(component, "component");
            final String checkedMessage = Requirements.text(message, "message");
            final Sink sink;
            synchronized (STATE_LOCK) {
                sink = SINK.get();
                if (sink == NONE) {
                    if (PENDING.size() < PENDING_LIMIT) {
                        PENDING.add(new Entry(checkedLevel, checkedComponent, checkedMessage, failure));
                    }
                    return;
                }
            }
            sink.write(checkedLevel, checkedComponent, checkedMessage, failure);
        } catch (RuntimeException | LinkageError ignored) {
            // Diagnostics must never escape into Cubism or destabilize the host.
        }
    }

    private record Entry(Level level, String component, String message, Throwable failure) {}
}
