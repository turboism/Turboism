package dev.turboism.plugin.pasteinplace;

import java.util.List;
import java.util.Objects;

/** Ordered reparent operations that place each pasted object at its source's palette position. */
record PlacementPlan(List<Move> moves) {

    /** One reparent of {@code objectId} under {@code parentId} at {@code index}. */
    record Move(String objectId, String parentId, int index) {
        Move {
            Objects.requireNonNull(objectId, "objectId");
            Objects.requireNonNull(parentId, "parentId");
        }
    }

    PlacementPlan {
        moves = List.copyOf(Objects.requireNonNull(moves, "moves"));
    }

    boolean isEmpty() {
        return moves.isEmpty();
    }
}
