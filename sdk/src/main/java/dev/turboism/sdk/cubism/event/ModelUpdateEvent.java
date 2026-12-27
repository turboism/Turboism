package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Typed observation states for one explicit Cubism model update.
 *
 * <p>The payload retains only the detached semantic-operation correlation value. A live
 * {@code CubismModel} is deliberately not exposed so subscribers cannot retain or escape host
 * handles across threads, and because asynchronous {@link On}/{@link After} delivery may occur
 * after the host callback returns.</p>
 */
@CubismEditor
public sealed interface ModelUpdateEvent extends TurboismEvent
        permits ModelUpdateEvent.Before, ModelUpdateEvent.On, ModelUpdateEvent.After {

    /**
     * Returns the detached correlation of the {@link CubismOperation#UPDATE_MODEL} operation.
     *
     * @return the operation
     */
    CubismOperationEvent operation();

    /**
     * Synchronous observation published on the calling thread before the update invocation runs
     * ({@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION}); non-cancellable and must not
     * block the host thread.
     *
     * <p>The payload carries only the detached semantic-operation correlation value and deliberately
     * omits a live {@code CubismModel} so subscribers cannot retain or escape host handles across
     * threads or beyond the callback.</p>
     *
     * @param operation the operation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(CubismOperationEvent operation) implements ModelUpdateEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         */
        public Before {
            operation = requireUpdate(operation);
        }
    }

    /**
     * State published when the update pass runs.
     *
     * @param operation the operation
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(CubismOperationEvent operation) implements ModelUpdateEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         */
        public On {
            operation = requireUpdate(operation);
        }
    }

    /**
     * State published after the update pass finished; {@code confirmed} reports Runtime confirmation.
     *
     * @param operation the operation
     * @param confirmed whether Runtime confirmed the update pass
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(CubismOperationEvent operation, boolean confirmed) implements ModelUpdateEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param confirmed whether Runtime confirmed the update pass
         */
        public After {
            operation = requireUpdate(operation);
        }

        /**
         * Creates a new confirmed {@code After} instance.
         *
         * @param operation the operation
         */
        public After(final CubismOperationEvent operation) {
            this(operation, true);
        }
    }

    private static CubismOperationEvent requireUpdate(final CubismOperationEvent operation) {
        final CubismOperationEvent value = Objects.requireNonNull(operation, "operation");
        if (value.operation() != CubismOperation.UPDATE_MODEL) {
            throw new IllegalArgumentException(
                    "Model update event requires UPDATE_MODEL operation: " + value.operation());
        }
        return value;
    }
}
