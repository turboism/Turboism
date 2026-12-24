package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one texture-atlas editor operation.
 *
 * <p>Every runtime producer emits the same ordered trio: {@link Before} when the operation starts,
 * {@link On} when the operation provably took effect, and {@link After} when it settled. All three
 * are asynchronous observations, so a subscriber never vetoes or mutates the operation.</p>
 *
 * <p>The contract exists so a subscriber refreshes on the actual atlas change instead of polling
 * the host editor session. {@link Operation#DATA_MODEL_CHANGED} reports a captured host data-model
 * object, which means the atlas contents may have changed without a runtime-invoked operation.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface TextureAtlasLifecycleEvent extends TurboismEvent
        permits TextureAtlasLifecycleEvent.Before, TextureAtlasLifecycleEvent.On, TextureAtlasLifecycleEvent.After {

    /**
     * Returns the texture-atlas operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /** The texture-atlas operation identity. */
    enum Operation {
        /** A texture-atlas editor data model was captured from the host. */
        OPEN_EDITOR,
        /** The authoring layout algorithm ran. */
        AUTO_LAYOUT,
        /** A validated layout plan was written to the atlas. */
        APPLY_LAYOUT,
        /** A host data-model object was captured, so atlas contents may have changed. */
        DATA_MODEL_CHANGED
    }

    /**
     * State published when the operation starts.
     *
     * @param operation the operation that is starting
     * @param algorithmId the selected layout algorithm, empty when the operation selects none
     */
    record Before(Operation operation, Optional<String> algorithmId) implements TextureAtlasLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param algorithmId the algorithm ID
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            algorithmId = Objects.requireNonNull(algorithmId, "algorithmId");
        }
    }

    /**
     * State published when the operation provably took effect.
     *
     * @param operation the operation that ran
     */
    record On(Operation operation) implements TextureAtlasLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * State published after the operation settled.
     *
     * @param operation the operation that ran
     * @param succeeded whether the operation reached its requested result
     * @param algorithmId the selected layout algorithm, empty when the operation selects none
     */
    record After(Operation operation, boolean succeeded, Optional<String> algorithmId)
            implements TextureAtlasLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param succeeded the succeeded
         * @param algorithmId the algorithm ID
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            algorithmId = Objects.requireNonNull(algorithmId, "algorithmId");
        }
    }
}
