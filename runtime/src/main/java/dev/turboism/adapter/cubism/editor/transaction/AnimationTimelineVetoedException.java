package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.sdk.cubism.animation.AnimationTimelineLifecycleEvent;
import java.util.Objects;

/**
 * Thrown when an {@link AnimationTimelineLifecycleEvent.BeforeVeto} subscriber cancels an animation
 * timeline mutation before the host {@code ACEditMode} transaction opens.
 */
public final class AnimationTimelineVetoedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** Vetoed logical animation timeline operation. */
    private final AnimationTimelineLifecycleEvent.Operation operation;

    /** Cancellation reason supplied by the vetoing subscriber. */
    private final String reason;

    /**
     * Creates a new veto exception.
     *
     * @param operation logical animation timeline operation that was cancelled
     * @param reason cancellation reason supplied by the vetoing subscriber
     */
    public AnimationTimelineVetoedException(
            final AnimationTimelineLifecycleEvent.Operation operation, final String reason) {
        super("Animation timeline operation " + Objects.requireNonNull(operation, "operation") + " vetoed: " + reason);
        this.operation = operation;
        this.reason = reason;
    }

    /**
     * Returns the cancelled timeline operation.
     *
     * @return non-null timeline operation
     */
    public AnimationTimelineLifecycleEvent.Operation operation() {
        return operation;
    }

    /**
     * Returns the cancellation reason supplied by the vetoing subscriber.
     *
     * @return cancellation reason
     */
    public String reason() {
        return reason;
    }
}
