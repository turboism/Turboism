package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks a bridge-specific preference property, optional umbrella fallback property, epoch, and
 * active-instance refresh listeners without polling.
 */
public final class WarpDeformBridgePreference {

    private final String propertyKey;
    private final String fallbackPropertyKey;
    private final AtomicLong epoch = new AtomicLong();
    private final CopyOnWriteArraySet<Runnable> liveListeners = new CopyOnWriteArraySet<>();
    private volatile boolean configuredDefault = true;

    /**
     * Creates an independent preference channel for a warp-deform bridge.
     *
     * @param propertyKey primary system-property key for this bridge
     * @param fallbackPropertyKey optional umbrella system-property key checked when {@code propertyKey} is unset
     */
    public WarpDeformBridgePreference(final String propertyKey, final String fallbackPropertyKey) {
        this.propertyKey = Objects.requireNonNull(propertyKey, "propertyKey");
        this.fallbackPropertyKey = fallbackPropertyKey;
    }

    /**
     * Updates the configured default, increments the preference epoch, and synchronously refreshes
     * all registered live bridge listeners.
     *
     * @param enabled default enable state used when explicit system properties are unset
     */
    public void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        epoch.incrementAndGet();
        for (final Runnable listener : liveListeners) {
            listener.run();
        }
    }

    /**
     * Returns whether this preference channel is enabled by explicit system property or configured default.
     *
     * @return {@code true} when enabled
     */
    public boolean isEnabled() {
        final String own = System.getProperty(propertyKey);
        if (own != null) {
            return Boolean.parseBoolean(own);
        }
        if (fallbackPropertyKey != null) {
            final String fallback = System.getProperty(fallbackPropertyKey);
            if (fallback != null) {
                return Boolean.parseBoolean(fallback);
            }
        }
        return configuredDefault;
    }

    /**
     * Returns the current monotonically increasing preference epoch.
     *
     * @return current epoch value
     */
    public long epoch() {
        return epoch.get();
    }

    /**
     * Registers a stable listener to be notified synchronously when {@link #setConfiguredDefault(boolean)} changes.
     *
     * @param listener listener invoked on preference default updates
     */
    public void register(final Runnable listener) {
        liveListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /**
     * Unregisters a previously registered preference listener.
     *
     * @param listener listener to remove
     */
    public void unregister(final Runnable listener) {
        liveListeners.remove(listener);
    }
}
