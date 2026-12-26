package dev.turboism.permissions;

import dev.turboism.sdk.plugin.PluginContext;

/**
 * Capability implemented by unified SDK boundary proxies and contexts that can derive a
 * permission-narrowed {@link PluginContext} view without stacking an extra proxy layer.
 */
public interface SdkBoundaryNarrowable {

    /**
     * Derives a single-layer {@link PluginContext} boundary proxy that preserves the receiver's
     * underlying delegate, generation guard, availability policy, and base service gates while
     * adding the supplied narrowing policy.
     *
     * @param narrowingPolicy the script-session narrowing policy to apply; must not be null
     * @return the narrowed single-layer {@link PluginContext} view
     */
    PluginContext narrow(BoundaryNarrowingPolicy narrowingPolicy);
}
