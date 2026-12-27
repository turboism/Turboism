package dev.turboism.sdk.runtime;

import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;

/**
 * Runtime-owned, privacy-safe batch of Cubism log observations.
 *
 * <p>The Runtime bounds and redacts messages before publication. A positive
 * {@link #droppedEntries()} value reports entries rejected since the preceding
 * batch because the observation queue was full. The direct
 * {@link CubismLogService} stream remains the command-side source for host log
 * filtering and exact in-process inspection.</p>
 *
 * @param entries the entries
 * @param droppedEntries the dropped entries
 */
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record CubismLogBatchEvent(List<Entry> entries, long droppedEntries) implements TurboismEvent {

    /**
     * Creates a new {@code CubismLogBatchEvent} instance.
     *
     * @param entries the entries
     * @param droppedEntries the dropped entries
     */
    public CubismLogBatchEvent {
        entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        if (droppedEntries < 0L) {
            throw new IllegalArgumentException("droppedEntries must not be negative");
        }
        if (entries.isEmpty() && droppedEntries == 0L) {
            throw new IllegalArgumentException("a log batch must contain entries or drop evidence");
        }
    }

    /**
     * One detached entry with no host logger object, throwable, or file handle.
     *
     * @param level the level
     * @param message the detail message
     * @param timestampNanos the timestamp nanos
     */
    public record Entry(CubismLogService.LogLevel level, String message, long timestampNanos) {
        /**
         * Creates a new {@code Entry} instance.
         *
         * @param level the level
         * @param message the detail message
         * @param timestampNanos the timestamp nanos
         */
        public Entry {
            level = Objects.requireNonNull(level, "level");
            message = Objects.requireNonNull(message, "message");
            if (timestampNanos < 0L) {
                throw new IllegalArgumentException("timestampNanos must not be negative");
            }
        }
    }
}
