package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.modeling.ModelingSoloState;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Event published asynchronously when Cubism's modeling-view solo state changes.
 *
 * <p>Emitted directly from the runtime's exit hook on {@code CEViewContext_ModelingView} solo
 * state updates (and Cubism 5.3.00+ display-control setters) only when the normalized solo state
 * snapshot actually changed. Delivery is asynchronous and event-driven without timers or polling.
 * </p>
 *
 * @param previousState the previous modeling solo state snapshot
 * @param currentState the new modeling solo state snapshot
 */
@CubismEditor(from = "5.0.00")
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record ModelingSoloStateChangedEvent(ModelingSoloState previousState, ModelingSoloState currentState)
        implements TurboismEvent {

    /**
     * Creates a new {@code ModelingSoloStateChangedEvent} instance.
     *
     * @param previousState the previous modeling solo state snapshot
     * @param currentState the new modeling solo state snapshot
     */
    public ModelingSoloStateChangedEvent {
        previousState = Objects.requireNonNull(previousState, "previousState");
        currentState = Objects.requireNonNull(currentState, "currentState");
    }
}
