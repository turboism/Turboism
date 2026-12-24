package dev.turboism.sdk.cubism.history;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable direct hierarchy relation change captured for one history operation.
 *
 * @param kind the kind
 * @param before the before
 * @param after the after
 */
@CubismEditor
public record HistoryRelationChange(Kind kind, Endpoint before, Endpoint after) {

    /**
     * Creates a new {@code HistoryRelationChange} instance.
     *
     * @param kind the kind
     * @param before the before
     * @param after the after
     */
    public HistoryRelationChange {
        kind = Objects.requireNonNull(kind, "kind");
        before = Objects.requireNonNull(before, "before");
        after = Objects.requireNonNull(after, "after");
    }

    /** The direct relation family that changed. */
    @CubismEditor
    public enum Kind {
        /** Part membership option. */
        PART_MEMBERSHIP,
        /** Deformer parent option. */
        DEFORMER_PARENT
    }

    /** The captured state of one direct relation endpoint. */
    @CubismEditor
    public enum State {
        /** Target option. */
        TARGET,
        /** Root option. */
        ROOT,
        /** Unknown option. */
        UNKNOWN
    }

    /**
     * Immutable endpoint value; target endpoints require a stable target ID.
     *
     * @param state the state
     * @param target the target
     */
    @CubismEditor
    public record Endpoint(State state, Optional<HistoryTarget> target) {

        /**
         * Creates a new {@code Endpoint} instance.
         *
         * @param state the state
         * @param target the target
         */
        public Endpoint {
            state = Objects.requireNonNull(state, "state");
            target = Objects.requireNonNull(target, "target");
            switch (state) {
                case TARGET -> {
                    final HistoryTarget value =
                            target.orElseThrow(() -> new IllegalArgumentException("TARGET endpoint requires a target"));
                    if (value.id().isEmpty()) {
                        throw new IllegalArgumentException("TARGET endpoint requires a target ID");
                    }
                }
                case ROOT, UNKNOWN -> {
                    if (target.isPresent()) {
                        throw new IllegalArgumentException(state + " endpoint must not contain a target");
                    }
                }
            }
        }
    }
}
