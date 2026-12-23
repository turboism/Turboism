package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Typed lifecycle states of one native Cubism Editor clipboard operation ({@code Copy}, {@code Cut},
 * or {@code Paste}).
 *
 * <p>Every verified runtime producer emits the same ordered trio: {@link Before} right before the
 * native clipboard command runs, {@link On} when the command runs, and {@link After} once the
 * command has settled. All three are asynchronous observations, so a subscriber observes the
 * operation and never vetoes it. Text-field edits are filtered out by the runtime and never emit
 * this event.</p>
 *
 * <p>Unsupported Cubism versions fail closed and never emit this event.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface EditorClipboardLifecycleEvent extends TurboismEvent
        permits EditorClipboardLifecycleEvent.Before,
                EditorClipboardLifecycleEvent.On,
                EditorClipboardLifecycleEvent.After {

    /**
     * Returns the clipboard operation this state describes.
     *
     * @return the clipboard operation
     */
    Operation operation();

    /** The native clipboard operation identity. */
    enum Operation {
        /** Copy the current selection to the editor clipboard. */
        COPY,
        /** Cut the current selection to the editor clipboard. */
        CUT,
        /** Paste from the editor clipboard into the active document. */
        PASTE
    }

    /**
     * State published right before the native clipboard operation starts.
     *
     * @param operation the operation that is starting
     */
    record Before(Operation operation) implements EditorClipboardLifecycleEvent {
        /**
         * Validates that {@code operation} is non-null.
         *
         * @param operation the operation that is starting
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * State published while the native clipboard operation runs.
     *
     * @param operation the operation that ran
     */
    record On(Operation operation) implements EditorClipboardLifecycleEvent {
        /**
         * Validates that {@code operation} is non-null.
         *
         * @param operation the operation that ran
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * State published after the native clipboard operation settled.
     *
     * @param operation the operation that ran
     * @param succeeded whether the operation reached its requested result
     */
    record After(Operation operation, boolean succeeded) implements EditorClipboardLifecycleEvent {
        /**
         * Validates that {@code operation} is non-null.
         *
         * @param operation the operation that ran
         * @param succeeded whether the operation reached its requested result
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }
}
