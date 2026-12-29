package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import java.util.Objects;

/**
 * Thrown when a synchronous {@link AnimationParameterGroupLifecycleEvent.BeforeVeto} subscriber
 * cancels an animation parameter group or native frame-step write before host mutation begins.
 */
public final class AnimationParameterGroupVetoedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** Vetoed parameter-group or frame-step operation kind. */
    private final AnimationParameterGroupLifecycleEvent.Operation operation;

    /** Non-null cancellation reason reported by the vetoing subscriber. */
    private final String vetoReason;

    AnimationParameterGroupVetoedException(
            final AnimationParameterGroupLifecycleEvent.Operation operation, final String vetoReason) {
        super("Animation parameter group operation " + Objects.requireNonNull(operation, "operation") + " was vetoed: "
                + Objects.requireNonNull(vetoReason, "vetoReason"));
        this.operation = operation;
        this.vetoReason = vetoReason;
    }

    /**
     * Operation kind that was vetoed.
     *
     * @return vetoed operation kind
     */
    public AnimationParameterGroupLifecycleEvent.Operation operation() {
        return operation;
    }

    /**
     * Reason reported by the cancelling subscriber.
     *
     * @return non-null veto reason
     */
    public String vetoReason() {
        return vetoReason;
    }
}
