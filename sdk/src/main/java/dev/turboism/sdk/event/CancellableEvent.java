package dev.turboism.sdk.event;

import java.util.Optional;

/**
 * Contract for an event that a subscriber may veto before the operation it announces runs.
 *
 * <p>Cancellation is only meaningful inside a synchronous callback scope. The runtime creates
 * one event instance per subscriber, delivers it on the caller's thread, and reads the decision
 * before the protected operation proceeds. Retaining the instance past that scope is undefined,
 * because the decision is only consulted while the scope is open.</p>
 *
 * <p>{@link #cancel(String)} records the first reason a subscriber supplied; later calls are
 * ignored, so the reported reason always names the veto that stopped the operation.</p>
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT)
public interface CancellableEvent extends TurboismEvent {

    /**
     * Rejects the announced operation.
     *
     * @param reason the operator-facing explanation, never blank; only the first call is retained
     */
    void cancel(String reason);

    /**
     * Returns whether any subscriber vetoed the announced operation.
     *
     * @return {@code true} if is cancelled, otherwise {@code false}
     */
    boolean isCancelled();

    /**
     * Returns the retained cancellation reason, or empty while the event is not cancelled.
     *
     * @return an optional cancellation reason
     */
    Optional<String> cancellationReason();
}
