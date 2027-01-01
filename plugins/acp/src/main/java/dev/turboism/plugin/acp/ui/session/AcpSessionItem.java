package dev.turboism.plugin.acp.ui.session;

import java.util.Objects;

/**
 * Session list row value object shared across ACP session UI components.
 *
 * @param sessionId unique session identifier
 * @param label display title
 * @param dateTime formatted timestamp for filtering or fallback display
 * @param model active model name
 * @param stamp compact relative timestamp label
 * @param pinned whether the session is pinned
 */
public record AcpSessionItem(
        String sessionId, String label, String dateTime, String model, String stamp, boolean pinned) {
    /**
     * Creates an unpinned session item with empty model and stamp labels.
     *
     * @param sessionId unique session identifier
     * @param label display title
     * @param dateTime formatted timestamp
     */
    public AcpSessionItem(final String sessionId, final String label, final String dateTime) {
        this(sessionId, label, dateTime, "", "", false);
    }

    /**
     * Creates an unpinned session item with an empty stamp label.
     *
     * @param sessionId unique session identifier
     * @param label display title
     * @param dateTime formatted timestamp
     * @param model active model name
     */
    public AcpSessionItem(final String sessionId, final String label, final String dateTime, final String model) {
        this(sessionId, label, dateTime, model, "", false);
    }

    /**
     * Creates an unpinned session item with explicit model and stamp labels.
     *
     * @param sessionId unique session identifier
     * @param label display title
     * @param dateTime formatted timestamp
     * @param model active model name
     * @param stamp compact relative timestamp label
     */
    public AcpSessionItem(
            final String sessionId, final String label, final String dateTime, final String model, final String stamp) {
        this(sessionId, label, dateTime, model, stamp, false);
    }

    /**
     * Validates non-null identifiers and normalizes optional model and stamp labels.
     *
     * @param sessionId unique session identifier
     * @param label display title
     * @param dateTime formatted timestamp
     * @param model active model name
     * @param stamp compact relative timestamp label
     * @param pinned whether the session is pinned
     */
    public AcpSessionItem {
        Objects.requireNonNull(sessionId, "sessionId");
        Objects.requireNonNull(label, "label");
        model = model == null ? "" : model;
        stamp = stamp == null ? "" : stamp;
    }

    @Override
    public String toString() {
        return label;
    }
}
