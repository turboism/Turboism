package dev.turboism.plugin.acp.ui.session;

import java.util.Objects;

/** Session list row value object shared across ACP session UI components. */
public record AcpSessionItem(
        String sessionId, String label, String dateTime, String model, String stamp, boolean pinned) {
    public AcpSessionItem(final String sessionId, final String label, final String dateTime) {
        this(sessionId, label, dateTime, "", "", false);
    }

    public AcpSessionItem(final String sessionId, final String label, final String dateTime, final String model) {
        this(sessionId, label, dateTime, model, "", false);
    }

    public AcpSessionItem(
            final String sessionId, final String label, final String dateTime, final String model, final String stamp) {
        this(sessionId, label, dateTime, model, stamp, false);
    }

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
