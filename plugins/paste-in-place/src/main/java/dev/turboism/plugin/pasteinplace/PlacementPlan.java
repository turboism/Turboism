package dev.turboism.plugin.pasteinplace;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import java.util.List;
import java.util.Objects;

/** Ordered reparent operations and matched source-to-copy pairs for one in-place duplication. */
record PlacementPlan(List<Move> moves, List<Pair> pairs) {

    /** One reparent of {@code objectId} under {@code parentId} at {@code index}. */
    record Move(String objectId, String parentId, int index) {
        Move {
            Objects.requireNonNull(objectId, "objectId");
            Objects.requireNonNull(parentId, "parentId");
        }
    }

    /** Matched source object and its newly pasted copy. */
    record Pair(String sourceId, String copyId, EditObjectKind kind) {
        Pair {
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(copyId, "copyId");
            Objects.requireNonNull(kind, "kind");
        }
    }

    PlacementPlan {
        moves = List.copyOf(Objects.requireNonNull(moves, "moves"));
        pairs = List.copyOf(Objects.requireNonNull(pairs, "pairs"));
    }

    boolean isEmpty() {
        return moves.isEmpty();
    }
}
