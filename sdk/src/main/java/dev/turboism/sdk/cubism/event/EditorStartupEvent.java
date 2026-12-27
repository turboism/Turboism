package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/** Typed states of the Turboism-visible Cubism Editor startup lifecycle. */
@CubismEditor
public sealed interface EditorStartupEvent extends TurboismEvent
        permits EditorStartupEvent.Before, EditorStartupEvent.On, EditorStartupEvent.After {

    /**
     * Returns the snapshot of the Editor instance this event concerns.
     *
     * @return the editor
     */
    EditorLifecycleSnapshot editor();

    /**
     * State published synchronously before Editor startup proceeds.
     *
     * @param editor the editor
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(EditorLifecycleSnapshot editor) implements EditorStartupEvent {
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
     * State published when Editor startup completes.
     *
     * @param editor the editor
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(EditorLifecycleSnapshot editor) implements EditorStartupEvent {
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
     * State published after the startup lifecycle finished.
     *
     * @param editor the editor
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(EditorLifecycleSnapshot editor) implements EditorStartupEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param editor the editor
         */
        public After {
            editor = Objects.requireNonNull(editor, "editor");
        }
    }
}
