package dev.turboism.adapter.cubism.editor.bridge;

import java.util.Objects;

/**
 * Signals that a Parameter Controller authoring mutation was vetoed by a
 * {@code ParameterControllerLifecycleEvent.BeforeVeto} subscriber.
 *
 * <p>Extends {@link IllegalStateException} so direct API callers observe a standard rejection
 * exception while command-layer adapters can specifically distinguish plugin vetoes.</p>
 */
public final class ParameterControllerVetoedException extends IllegalStateException {

    /** Non-blank cancellation reason supplied by the vetoing subscriber. */
    private final String vetoReason;

    /**
     * Creates a new veto exception for the given operation label and cancellation reason.
     *
     * @param operationLabel human-readable operation label
     * @param vetoReason non-blank cancellation reason supplied by the subscriber
     */
    public ParameterControllerVetoedException(final String operationLabel, final String vetoReason) {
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
