package dev.turboism.core.event;

import java.util.Objects;

/**
 * Signals that a runtime model export ({@code Operation.EXPORT}) was vetoed by a
 * {@code DocumentArchiveLifecycleEvent.BeforeVeto} subscriber.
 *
 * <p>Extends {@link IllegalStateException} so direct callers observe an explicit rejection while
 * bundle writers and command-layer adapters can abort companion output writes and map vetoes to
 * {@code EditorCommandResult.Status.REJECTED}.</p>
 */
public final class DocumentArchiveExportVetoedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** Veto reason. */
    private final String vetoReason;

    /**
     * Creates a new export veto exception with the subscriber-supplied cancellation reason.
     *
     * @param vetoReason non-null cancellation reason supplied by the vetoing subscriber
     */
    public DocumentArchiveExportVetoedException(final String vetoReason) {
        super("Runtime model export vetoed by plugin: " + Objects.requireNonNull(vetoReason, "vetoReason"));
        this.vetoReason = vetoReason;
    }

    /**
     * Returns the cancellation reason supplied by the vetoing subscriber.
     *
     * @return the veto reason
     */
    public String vetoReason() {
        return vetoReason;
    }
}
