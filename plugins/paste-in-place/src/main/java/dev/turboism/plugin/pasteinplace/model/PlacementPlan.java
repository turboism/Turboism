package dev.turboism.plugin.pasteinplace.model;

import dev.turboism.sdk.cubism.edit.EditObjectKind;
import java.util.List;
import java.util.Objects;

/** Ordered reparent operations and matched source-to-copy pairs for one in-place duplication. */
public record PlacementPlan(List<Move> moves, List<Pair> pairs) {

    /** One reparent of {@code objectId} under {@code parentId} at {@code index}. */
    public record Move(String objectId, String parentId, int index) {
        public Move {
            Objects.requireNonNull(objectId, "objectId");
            Objects.requireNonNull(parentId, "parentId");
        }
    }

    /** Matched source object and its newly pasted copy. */
    public record Pair(String sourceId, String copyId, EditObjectKind kind) {
        public Pair {
            Objects.requireNonNull(sourceId, "sourceId");
            Objects.requireNonNull(copyId, "copyId");
            Objects.requireNonNull(kind, "kind");
        }
    }

    public PlacementPlan {
        moves = List.copyOf(Objects.requireNonNull(moves, "moves"));
        pairs = List.copyOf(Objects.requireNonNull(pairs, "pairs"));
    }

    public boolean isEmpty() {
        return moves.isEmpty();
    }
}
