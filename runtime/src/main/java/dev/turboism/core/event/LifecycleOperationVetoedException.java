package dev.turboism.core.event;

import java.util.Objects;

/**
 * Thrown when a synchronous {@code BeforeVeto} subscriber cancels a runtime-owned Cubism write
 * operation before host mutation begins.
 */
public final class LifecycleOperationVetoedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;
    /** Veto reason. */
    private final String vetoReason;

    /**
     * Creates a new veto exception for the given operation label and cancellation reason.
     *
     * @param operationLabel human-readable operation description
     * @param vetoReason cancellation reason supplied by the vetoing subscriber
     */
    public LifecycleOperationVetoedException(final String operationLabel, final String vetoReason) {
        super(Objects.requireNonNull(operationLabel, "operationLabel")
                + " vetoed by subscriber: "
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
