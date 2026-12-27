package dev.turboism.plugin.mcp.transport;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/** Bounded process-local history of session and request activity on the Origin-checked loopback MCP endpoint (token-gated for mutating operations). */
public final class McpConnectionHistory {

    /** Maximum number of entries retained in the connection history ring buffer. */
    public static final int MAX_ENTRIES = 200;

    private final ArrayDeque<Entry> entries = new ArrayDeque<>();

    /**
     * Handles record.
     *
     * @param event the event
     * @param client the client
     * @param detail the detail
     */
    public synchronized void record(final Event event, final String client, final String detail) {
        entries.addLast(
                new Entry(Instant.now(), Objects.requireNonNull(event, "event"), bounded(client), bounded(detail)));
        while (entries.size() > MAX_ENTRIES) entries.removeFirst();
    }

    /**
     * Handles snapshot.
     *
     * @return the result
     */
    public synchronized List<Entry> snapshot() {
        return List.copyOf(entries);
    }

    /** Cross-package type {@code Event}. */
    public enum Event {
        /** Enum constant representing session created. */
        SESSION_CREATED,
        /** Enum constant representing session initialized. */
        SESSION_INITIALIZED,
        /** Enum constant representing request. */
        REQUEST,
        /** Enum constant representing session closed. */
        SESSION_CLOSED,
        /** Enum constant representing session expired. */
        SESSION_EXPIRED
    }

    /** Cross-package type {@code Entry}. */
    public record Entry(Instant timestamp, Event event, String client, String detail) {
        /**
         * Creates a new {@code Entry} instance.
         *
         * @param timestamp the timestamp
         * @param event the event
         * @param client the client
         * @param detail the detail
         */
        public Entry {
            timestamp = Objects.requireNonNull(timestamp, "timestamp");
            event = Objects.requireNonNull(event, "event");
            client = Objects.requireNonNull(client, "client");
            detail = Objects.requireNonNull(detail, "detail");
        }
    }

    private static String bounded(final String value) {
        final String text =
                Objects.requireNonNullElse(value, "").strip().replace('\r', ' ').replace('\n', ' ');
        return text.length() <= 160 ? text : text.substring(0, 160);
    }
}
