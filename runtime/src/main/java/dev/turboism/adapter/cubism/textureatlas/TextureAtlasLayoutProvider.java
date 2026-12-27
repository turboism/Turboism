package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import java.util.Optional;

/** Exact-version provider boundary for validated complete atlas plans. */
public interface TextureAtlasLayoutProvider {

    /**
     * @return the current authoring state the provider observes; empty when no atlas
     *         authoring surface is active
     */
    Optional<TextureAtlasAuthoringState> current();

    /**
     * Applies a validated layout plan when the observed state still matches.
     *
     * @param expected the authoring state the plan was validated against; a stale value
     *        rejects the apply rather than writing over a changed host
     * @param plan the complete atlas plan to apply
     * @return how the apply ended
     */
    ApplyOutcome apply(TextureAtlasAuthoringState expected, TextureAtlasLayoutPlan plan);

    /**
     * Applies a validated layout plan after the coordinator has already verified {@code verifiedCurrent}
     * against {@code expected}. Providers that retain a verified host projection may reuse it here
     * instead of re-projecting the entire model.
     *
     * @param expected the authoring state the plan was validated against
     * @param verifiedCurrent the freshly verified current authoring state observed by the coordinator
     * @param plan the complete atlas plan to apply
     * @return how the apply ended
     */
    default ApplyOutcome applyVerified(
            final TextureAtlasAuthoringState expected,
            final TextureAtlasAuthoringState verifiedCurrent,
            final TextureAtlasLayoutPlan plan) {
        return apply(verifiedCurrent, plan);
    }

    /**
     * Attaches the session broker used for runtime-owned texture-atlas observations.
     *
     * <p>A provider that captures host data models forwards the broker to its capture, so an
     * atlas change is observable even when no runtime layout apply caused it.</p>
     *
     * @param broker the session event broker
     */
    default void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        // A provider without a host capture has nothing to observe.
    }

    /**
     * Notifies the provider that it has been detached from its coordinator or that the
     * coordinator is closing, allowing any projection caches to be released immediately.
     */
    default void onDeactivate() {
        // Stateless providers have no cached state to release.
    }

    /** How a {@link #apply} attempt ended. */
    enum ApplyOutcome {
        /** The plan was applied to the host atlas. */
        APPLIED,
        /** The host already matched the plan; nothing was written. */
        NO_CHANGE,
        /** The apply was refused, for example a stale {@code expected} state. */
        REJECTED
    }
}
