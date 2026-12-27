package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/** Typed lifecycle states for one Runtime-confirmed semantic Cubism operation. */
@CubismEditor
public sealed interface CubismOperationLifecycleEvent extends TurboismEvent
        permits CubismOperationLifecycleEvent.Before,
                CubismOperationLifecycleEvent.On,
                CubismOperationLifecycleEvent.After {

    /**
     * Returns the semantic operation this lifecycle event describes.
     *
     * @return the operation
     */
    CubismOperationEvent operation();

    /** Observation published when the operation starts; delivered asynchronously through the
     *
     * @param operation the operation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(CubismOperationEvent operation) implements CubismOperationLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * State published when the operation runs.
     *
     * @param operation the operation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(CubismOperationEvent operation) implements CubismOperationLifecycleEvent {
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
     * State published after the operation resolved; {@code confirmed} reports Runtime confirmation.
     *
     * @param operation the operation
     * @param confirmed the confirmed
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(CubismOperationEvent operation, boolean confirmed) implements CubismOperationLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param confirmed the confirmed
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }
}
