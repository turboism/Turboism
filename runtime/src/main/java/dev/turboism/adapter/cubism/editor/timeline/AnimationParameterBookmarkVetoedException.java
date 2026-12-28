package dev.turboism.adapter.cubism.editor.timeline;

import java.util.Objects;

/**
 * Thrown when an {@code AnimationParameterBookmarkLifecycleEvent.BeforeVeto} subscriber cancels a
 * parameter bookmark write before {@code ACEditMode.beginEdit} opens.
 */
public final class AnimationParameterBookmarkVetoedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;
    private final String vetoReason;

    /**
     * Creates a new veto exception for the given operation label and cancellation reason.
     *
     * @param operationLabel human-readable operation description
     * @param vetoReason cancellation reason supplied by the vetoing subscriber
     */
    public AnimationParameterBookmarkVetoedException(final String operationLabel, final String vetoReason) {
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
