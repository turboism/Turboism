package dev.turboism.adapter.cubism.shapecopypaste;

import java.util.Objects;

/**
 * Thrown when a {@code ShapeCopyPasteLifecycleEvent.BeforeVeto} subscriber cancels a shape
 * copy/paste blend-settings update before host mutation begins.
 */
public final class ShapeCopyPasteVetoedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;
    private final String vetoReason;

    /**
     * Creates a new veto exception for the given operation label and cancellation reason.
     *
     * @param operationLabel human-readable operation description
     * @param vetoReason cancellation reason supplied by the vetoing subscriber
     */
    public ShapeCopyPasteVetoedException(final String operationLabel, final String vetoReason) {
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
