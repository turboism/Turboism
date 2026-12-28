package dev.turboism.automesh.host;

import java.util.Objects;

/**
 * One user-facing message the guarded Auto Mesh Generate entry reports.
 *
 * <p>The guard runs inside host bytecode, so it may not touch a dialog directly. It publishes an
 * immutable notice instead. The composition layer renders every notice through the Editor's own
 * status surface, and {@link #popup()} states whether the runtime must also show an error
 * dialog.</p>
 *
 * @param severity how the host must render the notice
 * @param message the already-localized text
 * @param popup {@code true} when the runtime must also show an error dialog
 */
public record AutoMeshNotice(Severity severity, String message, boolean popup) {

    /**
     * Creates a status-bar-only notice.
     *
     * @param severity the severity
     * @param message the message
     */
    public AutoMeshNotice(final Severity severity, final String message) {
        this(severity, message, false);
    }

    /**
     * Creates a new {@code AutoMeshNotice} instance.
     *
     * @param severity the severity
     * @param message the message
     * @param popup whether popup is enabled
     */
    public AutoMeshNotice {
        severity = Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(message, "message");
        if (message.isBlank()) {
            throw new IllegalArgumentException("message must not be blank");
        }
    }

    /** Severity of one notice, mapped onto the host status surface's own severity vocabulary. */
    public enum Severity {

        /** The run completed as the user asked. */
        INFO,

        /** The run was refused or rejected, so the user must act. */
        WARNING,

        /** The runtime could not complete the run. */
        ERROR
    }
}
