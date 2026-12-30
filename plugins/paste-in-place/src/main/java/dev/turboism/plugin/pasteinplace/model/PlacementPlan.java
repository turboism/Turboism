package dev.turboism.plugin.pasteinplace.model;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import java.util.List;
import java.util.Objects;

/**
 * Ordered reparent operations and matched source-to-copy pairs for one in-place duplication.
 *
 * @param moves ordered reparent moves
 * @param pairs matched source-to-copy pairs
 */
public record PlacementPlan(List<Move> moves, List<Pair> pairs) {

    /**
     * One reparent of {@code objectId} under {@code parentId} at {@code index}.
     *
     * @param objectId identifier of the object to move
     * @param parentId identifier of the destination parent
     * @param index target child index under {@code parentId}
     */
    public record Move(String objectId, String parentId, int index) {
        /**
         * Validates move fields.
         *
         * @param objectId identifier of the object to move
         * @param parentId identifier of the destination parent
         * @param index target child index under {@code parentId}
         */
        public Move {
            Objects.requireNonNull(objectId, "objectId");
            Objects.requireNonNull(parentId, "parentId");
        }
    }

    /**
     * Matched source object and its newly pasted copy.
     *
     * @param sourceId source object identifier
     * @param copyId pasted copy identifier
     * @param kind object kind shared by source and copy
     */
    public record Pair(String sourceId, String copyId, EditObjectKind kind) {
        /**
         * Validates pair fields.
         *
         * @param sourceId source object identifier
         * @param copyId pasted copy identifier
         * @param kind object kind shared by source and copy
         */
        public Pair {
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(copyId, "copyId");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * Validates and defensively copies plan lists.
     *
     * @param moves ordered reparent moves
     * @param pairs matched source/copy pairs
     */
    public PlacementPlan {
        moves = List.copyOf(Objects.requireNonNull(moves, "moves"));
        pairs = List.copyOf(Objects.requireNonNull(pairs, "pairs"));
    }

    /**
     * Returns whether this plan requires no reparent moves.
     *
     * @return {@code true} if {@link #moves()} is empty
     */
    public boolean isEmpty() {
        return moves.isEmpty();
    }
}
