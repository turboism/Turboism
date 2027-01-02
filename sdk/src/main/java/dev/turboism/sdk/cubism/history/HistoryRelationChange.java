package dev.turboism.sdk.cubism.history;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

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
        PART_MEMBERSHIP(
                Set.of("PART", "ART_MESH", "ART_PATH", "WARP_DEFORMER", "ROTATION_DEFORMER", "GLUE", "ALIAS"),
                Set.of("PART")),
        /** Deformer parent option. */
        DEFORMER_PARENT(
                Set.of("ART_MESH", "ART_PATH", "WARP_DEFORMER", "ROTATION_DEFORMER"),
                Set.of("WARP_DEFORMER", "ROTATION_DEFORMER"));

        private final Set<String> childTypes;
        private final Set<String> parentTypes;

        Kind(final Set<String> childTypes, final Set<String> parentTypes) {
            this.childTypes = childTypes;
            this.parentTypes = parentTypes;
        }

        /**
         * Returns the unmodifiable set of legal child target types for this relation kind.
         *
         * @return the legal child target types
         */
        public Set<String> legalChildTypes() {
            return childTypes;
        }

        /**
         * Returns the unmodifiable set of legal parent target types for this relation kind.
         *
         * @return the legal parent target types
         */
        public Set<String> legalParentTypes() {
            return parentTypes;
        }

        /**
         * Returns whether {@code targetType} is a legal child target type for this relation kind.
         *
         * @param targetType the history target type token, or {@code null}
         * @return {@code true} if {@code targetType} is a legal child type, otherwise {@code false}
         */
        public boolean isLegalChildType(final String targetType) {
            return targetType != null && childTypes.contains(targetType);
        }

        /**
         * Returns whether {@code targetType} is a legal parent target type for this relation kind.
         *
         * @param targetType the history target type token, or {@code null}
         * @return {@code true} if {@code targetType} is a legal parent type, otherwise {@code false}
         */
        public boolean isLegalParentType(final String targetType) {
            return targetType != null && parentTypes.contains(targetType);
        }

        /**
         * Returns whether the given child and parent target types form a legal relation for this kind.
         *
         * @param childType the child target type token, or {@code null}
         * @param parentType the parent target type token, or {@code null}
         * @return {@code true} if both child and parent types are legal for this kind, otherwise {@code false}
         */
        public boolean isLegalRelation(final String childType, final String parentType) {
            return isLegalChildType(childType) && isLegalParentType(parentType);
        }

        /**
         * Returns whether {@code targetType} is a supported target type for any direct hierarchy relation kind.
         *
         * @param targetType the history target type token, or {@code null}
         * @return {@code true} if {@code targetType} is a legal child or parent type for at least one relation kind
         */
        public static boolean isSupportedTargetType(final String targetType) {
            if (targetType == null) {
                return false;
            }
            for (final Kind kind : values()) {
                if (kind.childTypes.contains(targetType) || kind.parentTypes.contains(targetType)) {
                    return true;
                }
            }
            return false;
        }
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
