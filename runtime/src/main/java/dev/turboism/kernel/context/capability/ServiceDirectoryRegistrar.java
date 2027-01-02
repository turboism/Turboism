package dev.turboism.kernel.context.capability;

import dev.turboism.sdk.plugin.PluginService;
import java.util.function.Supplier;

/**
 * Narrow registration contract implemented by the runtime plugin service directory so capability
 * bundles can register their service slots without depending on {@code dev.turboism.kernel.context}.
 */
public interface ServiceDirectoryRegistrar {

    /**
     * Registers a service resolved through {@code source}; the slot is installed when the resolved
     * value is neither {@code null} nor the class of {@code unavailableSentinel}.
     *
     * @param member service slot identifier
     * @param source lazy supplier for the service instance
     * @param unavailableSentinel supplier for the unavailable sentinel instance
     */
    void install(PluginService member, Supplier<Object> source, Supplier<Object> unavailableSentinel);

    /**
     * Registers a service that reports installed whenever {@code source} returns a non-null value.
     *
     * @param member service slot identifier
     * @param source lazy supplier for the service instance
     */
    void installWhenPresent(PluginService member, Supplier<Object> source);
}
