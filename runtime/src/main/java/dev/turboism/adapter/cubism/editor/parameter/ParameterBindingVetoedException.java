package dev.turboism.adapter.cubism.editor.parameter;

import java.util.Objects;

/**
 * Signals that a parameter-binding or batch parameter-binding mutation was vetoed by a
 * {@code ParameterBindingLifecycleEvent.BeforeVeto} subscriber.
 *
 * <p>Extends {@link IllegalStateException} so direct API callers observe a standard rejection
 * exception while command-layer adapters can specifically map vetoes to
 * {@code EditorCommandResult.Status.REJECTED}.</p>
 */
public final class ParameterBindingVetoedException extends IllegalStateException {

    /** Veto reason. */
    private final String vetoReason;

    /**
     * Creates a new veto exception for the given operation label and cancellation reason.
     *
     * @param operationLabel human-readable operation label
     * @param vetoReason non-blank cancellation reason supplied by the subscriber
     */
    public ParameterBindingVetoedException(final String operationLabel, final String vetoReason) {
        super(Objects.requireNonNull(operationLabel, "operationLabel")
                + " vetoed by plugin: "
                + Objects.requireNonNull(vetoReason, "vetoReason"));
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
