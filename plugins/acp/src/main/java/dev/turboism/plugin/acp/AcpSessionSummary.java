package dev.turboism.plugin.acp;

import java.util.Objects;

/** Opaque durable ACP session identity plus optional agent- and document-provided display metadata. */
record AcpSessionSummary(String sessionId, String title, String updatedAt, String model) {

    AcpSessionSummary(final String sessionId, final String updatedAt) {
        this(sessionId, "", updatedAt);
    }

    AcpSessionSummary(final String sessionId, final String title, final String updatedAt) {
        this(sessionId, title, updatedAt, "");
    }

    AcpSessionSummary {
        sessionId = requireText(sessionId, "sessionId", 512);
        title = Objects.requireNonNullElse(title, "");
        updatedAt = Objects.requireNonNullElse(updatedAt, "");
        model = model == null ? "" : model.replaceAll("\\p{Cntrl}", " ").strip();
        if (model.length() > 160) {
            model = model.substring(0, Character.isHighSurrogate(model.charAt(159)) ? 159 : 160);
        }
    }

    private static String requireText(final String value, final String name, final int maximum) {
        final String text = Objects.requireNonNull(value, name);
        if (text.isBlank() || text.length() > maximum || text.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return text;
    }
}
