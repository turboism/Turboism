package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.Map;
import java.util.Properties;

/**
 * Publishes and withdraws {@link System#getProperties()} callback slots atomically for warp-deform bridges.
 */
public final class WarpDeformSlotPublication {

    private static final String OCCUPIED_SUFFIX = " slot occupied: ";

    private WarpDeformSlotPublication() {}

    /**
     * Publishes all {@code slots} into {@link System#getProperties()} if every key is unoccupied.
     *
     * @param slots exact slot keys and values to publish
     * @param slotPrefix prefix used in occupancy failure messages
     * @return the {@link Properties} instance that received the slots
     */
    public static Properties publish(final Map<String, Object> slots, final String slotPrefix) {
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : slots.keySet()) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException(slotPrefix + OCCUPIED_SUFFIX + key);
                }
            }
            try {
                HostSlotRegistry.putAll(properties, slots);
                return properties;
            } catch (final RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                for (final Map.Entry<String, Object> entry : slots.entrySet()) {
                    HostSlotRegistry.remove(properties, entry.getKey(), entry.getValue());
                }
                throw failure;
            }
        }
    }

    /**
     * Removes only entries whose current values still match {@code slots}.
     *
     * @param properties target properties table, or {@code null} when never installed
     * @param slots previously published slot keys and values
     */
    public static void withdraw(final Properties properties, final Map<String, Object> slots) {
        if (properties == null) {
            return;
        }
        synchronized (properties) {
            for (final Map.Entry<String, Object> entry : slots.entrySet()) {
                HostSlotRegistry.remove(properties, entry.getKey(), entry.getValue());
            }
        }
    }
}
