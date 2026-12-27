package dev.turboism.sdk.performance;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Runtime-owned latest-only performance observation.
 *
 * <p>Sampling producers may coalesce intermediate snapshots when an earlier
 * publication is still pending. {@link #coalescedSamples()} reports how many
 * snapshots were replaced since the preceding delivered observation.</p>
 *
 * @param snapshot the snapshot
 * @param coalescedSamples the coalesced samples
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record PerformanceSampleEvent(PerformanceSnapshot snapshot, long coalescedSamples) implements TurboismEvent {

    /**
     * Creates a new {@code PerformanceSampleEvent} instance.
     *
     * @param snapshot the snapshot
     * @param coalescedSamples the coalesced samples
     */
    public PerformanceSampleEvent {
        snapshot = Objects.requireNonNull(snapshot, "snapshot");
        if (coalescedSamples < 0L) {
            throw new IllegalArgumentException("coalescedSamples must not be negative");
        }
    }
}
