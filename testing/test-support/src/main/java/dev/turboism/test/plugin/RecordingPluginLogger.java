package dev.turboism.test.plugin;

import dev.turboism.sdk.plugin.PluginLogger;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Recording test fake for {@link PluginLogger}.
 */
public class RecordingPluginLogger implements PluginLogger {

    /**
     * Immutable captured log entry.
     *
     * @param level log severity level name
     * @param message logged message text
     * @param throwable optional associated failure, or {@code null}
     */
    public record LogRecord(String level, String message, Throwable throwable) {
        /**
         * Validates required log record fields.
         *
         * @param level log severity level name
         * @param message logged message text
         * @param throwable optional associated failure, or {@code null}
         */
        public LogRecord {
            Objects.requireNonNull(level, "level");
            Objects.requireNonNull(message, "message");
        }
    }

    private final List<LogRecord> records = new CopyOnWriteArrayList<>();

    /** Captured non-null throwables logged via {@link #error(String, Throwable)}. */
    public final List<Throwable> failures = new CopyOnWriteArrayList<>();

    @Override
    public void debug(final String message) {
        records.add(new LogRecord("DEBUG", message, null));
    }

    @Override
    public void info(final String message) {
        records.add(new LogRecord("INFO", message, null));
    }

    @Override
    public void warn(final String message) {
        records.add(new LogRecord("WARN", message, null));
    }

    @Override
    public void error(final String message) {
        records.add(new LogRecord("ERROR", message, null));
    }

    @Override
    public void error(final String message, final Throwable throwable) {
        if (throwable != null) {
            failures.add(throwable);
        }
        records.add(new LogRecord("ERROR", message, throwable));
    }

    /**
     * Returns an immutable snapshot of all captured log records.
     *
     * @return captured log records
     */
    public List<LogRecord> records() {
        return List.copyOf(records);
    }

    /**
     * Returns an immutable snapshot of all captured error throwables.
     *
     * @return captured throwables
     */
    public List<Throwable> failures() {
        return List.copyOf(failures);
    }

    /**
     * Returns the message text of every captured log record in order.
     *
     * @return captured log messages
     */
    public List<String> messages() {
        return records.stream().map(LogRecord::message).toList();
    }

    /** Clears all captured log records. */
    public void clear() {
        records.clear();
    }
}
