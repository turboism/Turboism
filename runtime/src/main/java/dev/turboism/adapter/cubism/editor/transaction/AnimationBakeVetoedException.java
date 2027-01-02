package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.sdk.cubism.animation.AnimationBakeLifecycleEvent;
import java.util.Objects;

/**
 * Thrown when an {@link AnimationBakeLifecycleEvent.BeforeVeto} subscriber cancels an animation
 * bake or effect/MotionSync settings write before any host transaction opens or background work
 * begins.
 */
public final class AnimationBakeVetoedException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    /** Vetoed animation bake operation kind. */
    private final AnimationBakeLifecycleEvent.Kind kind;

    /** Cancellation reason supplied by the vetoing subscriber. */
    private final String reason;

    /**
     * Creates a new animation bake veto exception.
     *
     * @param kind bake operation kind that was cancelled
     * @param reason cancellation reason supplied by the vetoing subscriber
     */
    public AnimationBakeVetoedException(final AnimationBakeLifecycleEvent.Kind kind, final String reason) {
        super("Animation bake operation " + Objects.requireNonNull(kind, "kind") + " vetoed: " + reason);
        this.kind = kind;
        this.reason = reason;
    }

    /**
     * Returns the cancelled animation bake kind.
     *
     * @return non-null bake kind
     */
    public AnimationBakeLifecycleEvent.Kind kind() {
        return kind;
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
