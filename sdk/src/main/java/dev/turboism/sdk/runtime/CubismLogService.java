package dev.turboism.sdk.runtime;

import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Framework access to Cubism's own log stream.
 *
 * <p>Subscribers receive every log entry produced by Cubism (the same stream
 * the editor's log palette renders). {@link #setFilter(LogFilter)} publishes
 * the framework's pre-render filter so host adapters can stop non-matching
 * entries before they reach the log palette, while subscribers always see the
 * unfiltered stream (they apply their own matching when needed).</p>
 */
public interface CubismLogService {

    /**
     * Subscribes to Cubism log entries. The stream is unfiltered.
     *
     * @param listener the listener
     * @return the subscribe
     */
    Registration subscribe(Consumer<LogEntry> listener);

    /**
     * Publishes the pre-render filter for the Cubism log palette.
     *
     * @param filter the filter
     */
    void setFilter(LogFilter filter);

    /**
     * Returns the currently published filter.
     *
     * @return the filter
     */
    LogFilter filter();

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /** Severity levels reported by the Cubism log stream. */
    enum LogLevel {
        /** Trace option. */
        TRACE,
        /** Debug option. */
        DEBUG,
        /** Info option. */
        INFO,
        /** Warn option. */
        WARN,
        /** Error option. */
        ERROR,
        /** Fatal option. */
        FATAL
    }

    /**
     * One Cubism log entry.
     *
     * @param level the level
     * @param message the detail message
     * @param timestampNanos the timestamp nanos
     */
    record LogEntry(LogLevel level, String message, long timestampNanos) {
        /**
         * Creates a new {@code LogEntry} instance.
         *
         * @param level the level
         * @param message the detail message
         * @param timestampNanos the timestamp nanos
         */
        public LogEntry {
            Objects.requireNonNull(level, "level");
            Objects.requireNonNull(message, "message");
        }
    }

    /**
     * Pre-render filter for the Cubism log palette (level visibility + keyword).
     *
     * @param showInfo the show info
     * @param showWarn the show warn
     * @param showError the show error
     * @param keyword the keyword
     */
    record LogFilter(boolean showInfo, boolean showWarn, boolean showError, String keyword) {

        /**
         * Creates a new {@code LogFilter} instance.
         *
         * @param showInfo the show info
         * @param showWarn the show warn
         * @param showError the show error
         * @param keyword the keyword
         */
        public LogFilter {
            keyword = keyword == null ? "" : keyword;
        }

        /** @return a filter that hides nothing: every level visible and no keyword restriction. */
        public static LogFilter all() {
            return new LogFilter(true, true, true, "");
        }

        /**
         * Applies this filter to one entry. DEBUG and TRACE are folded into the INFO toggle and FATAL
         * into the ERROR toggle; the keyword is trimmed and matched case-insensitively as a substring
         * of the message.
         *
         * @param entry log entry to test
         * @return true when the entry's level is visible and the keyword (if any) occurs in its message
         */
        public boolean matches(final LogEntry entry) {
            final boolean levelVisible =
                    switch (entry.level()) {
                        case INFO, DEBUG, TRACE -> showInfo;
                        case WARN -> showWarn;
                        case ERROR, FATAL -> showError;
                    };
            if (!levelVisible) {
                return false;
            }
            final String normalized = keyword.trim().toLowerCase(java.util.Locale.ROOT);
            return normalized.isEmpty()
                    || entry.message().toLowerCase(java.util.Locale.ROOT).contains(normalized);
        }
    }

    /**
     * Returns a fail-closed instance: subscriptions deliver nothing and the filter is kept
     * locally without reaching the host.
     *
     * @return the unavailable
     */
    static CubismLogService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: calls refuse work without reaching the host. */
    enum Unavailable implements CubismLogService {
        /** Instance option. */
        INSTANCE;

        private LogFilter filter = LogFilter.all();

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration subscribe(final Consumer<LogEntry> listener) {
            Objects.requireNonNull(listener, "listener");
            return () -> {};
        }

        @Override
        public void setFilter(final LogFilter filter) {
            this.filter = Objects.requireNonNull(filter, "filter");
        }

        @Override
        public LogFilter filter() {
            return filter;
        }
    }
}
