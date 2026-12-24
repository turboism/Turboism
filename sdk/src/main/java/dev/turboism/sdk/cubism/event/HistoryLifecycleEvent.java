package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Cubism Undo-history operation.
 *
 * <p>Every runtime producer emits the same ordered trio: {@link Before} when the operation starts,
 * {@link On} when the history state is known to have moved, and {@link After} when the operation
 * settled. All three are asynchronous observations, so a subscriber observes the operation and
 * never vetoes it.</p>
 *
 * <p>{@link On#position()} and {@link After#position()} report the number of applied Undo entries.
 * Each state reports its entry count and cursor from the same history snapshot.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface HistoryLifecycleEvent extends TurboismEvent
        permits HistoryLifecycleEvent.Before, HistoryLifecycleEvent.On, HistoryLifecycleEvent.After {

    /**
     * Returns the history operation this state describes.
     *
     * @return the kind
     */
    Kind kind();

    /**
     * The history operation identity.
     *
     * <p>{@link #RECORD} covers a newly recorded native entry; {@link #TRANSACTION} covers the
     * runtime-committed authoring transaction that produced one or more entries.</p>
     */
    enum Kind {
        /** Undo option. */
        UNDO,
        /** Redo option. */
        REDO,
        /** Move to option. */
        MOVE_TO,
        /** Record option. */
        RECORD,
        /** Transaction option. */
        TRANSACTION
    }

    /**
     * State published when the operation starts.
     *
     * @param kind the operation that is starting
     * @param targetPosition the requested cursor position, empty when the operation has none
     */
    record Before(Kind kind, Optional<Integer> targetPosition) implements HistoryLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param kind the kind
         * @param targetPosition the target position
         */
        public Before {
            kind = Objects.requireNonNull(kind, "kind");
            targetPosition = Objects.requireNonNull(targetPosition, "targetPosition");
            targetPosition.ifPresent(position -> {
                if (position < 0) {
                    throw new IllegalArgumentException("targetPosition must not be negative");
                }
            });
        }
    }

    /**
     * State published when the operation moved the history state.
     *
     * @param kind the operation that ran
     * @param entryCount the projected entry total after the operation
     * @param position the Undo cursor after the operation
     */
    record On(Kind kind, int entryCount, int position) implements HistoryLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param kind the kind
         * @param entryCount the entry count
         * @param position the position
         */
        public On {
            kind = Objects.requireNonNull(kind, "kind");
            entryCount = requireCount(entryCount, "entryCount");
            position = requireCount(position, "position");
        }
    }

    /**
     * State published after the operation settled.
     *
     * @param kind the operation that ran
     * @param succeeded whether the operation reached its requested result
     * @param entryCount the projected entry total when the operation settled
     * @param position the Undo cursor when the operation settled
     */
    record After(Kind kind, boolean succeeded, int entryCount, int position) implements HistoryLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param kind the kind
         * @param succeeded the succeeded
         * @param entryCount the entry count
         * @param position the position
         */
        public After {
            kind = Objects.requireNonNull(kind, "kind");
            entryCount = requireCount(entryCount, "entryCount");
            position = requireCount(position, "position");
        }
    }

    private static int requireCount(final int value, final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return value;
    }
}
