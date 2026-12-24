package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/** Typed states of one Cubism Editor exit request. */
@CubismEditor
public sealed interface EditorExitEvent extends TurboismEvent
        permits EditorExitEvent.Before, EditorExitEvent.On, EditorExitEvent.After {

    /**
     * Returns the snapshot of the Editor instance this event concerns.
     *
     * @return the editor
     */
    EditorLifecycleSnapshot editor();

    /**
     * State published synchronously before the exit request proceeds.
     *
     * @param editor the editor
     */
    record Before(EditorLifecycleSnapshot editor) implements EditorExitEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param editor the editor
         */
        public Before {
            editor = Objects.requireNonNull(editor, "editor");
        }
    }

    /**
     * State published when the exit request is accepted.
     *
     * @param editor the editor
     */
    record On(EditorLifecycleSnapshot editor) implements EditorExitEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param editor the editor
         */
        public On {
            editor = Objects.requireNonNull(editor, "editor");
        }
    }

    /**
     * State published after the exit request resolved with {@code result}.
     *
     * @param result the result
     */
    record After(EditorExitResult result) implements EditorExitEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param result the result
         */
        public After {
            result = Objects.requireNonNull(result, "result");
        }

        @Override
        public EditorLifecycleSnapshot editor() {
            return result.editor();
        }
    }
}
