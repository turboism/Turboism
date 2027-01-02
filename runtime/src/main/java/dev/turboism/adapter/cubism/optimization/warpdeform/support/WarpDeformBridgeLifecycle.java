package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates slot publication, withdrawal, activation rollback, and preference-epoch caching for
 * standalone warp-deform bridges.
 */
public final class WarpDeformBridgeLifecycle {

    private static final Runnable NO_OP = () -> {};

    private final WarpDeformBridgePreference preference;
    private final String slotPrefix;
    private final String alreadyInstalledMessage;
    private final Map<String, Object> publishedSlots;
    private final Runnable beforeActivate;
    private final Runnable afterDeactivate;
    private final Runnable preferenceListener = this::isOperational;

    private final AtomicBoolean active = new AtomicBoolean();
    private volatile boolean preferenceEnabled;
    private volatile long lastObservedPrefEpoch = -1L;
    private Properties installedProperties;

    /**
     * Creates a lifecycle coordinator with no extra activation or deactivation hooks.
     *
     * @param preference bridge preference channel
     * @param slotPrefix prefix used in slot-occupancy error messages
     * @param alreadyInstalledMessage error message thrown on duplicate {@link #install()}
     * @param publishedSlots immutable map of callback slots owned by the bridge
     */
    public WarpDeformBridgeLifecycle(
            final WarpDeformBridgePreference preference,
            final String slotPrefix,
            final String alreadyInstalledMessage,
            final Map<String, Object> publishedSlots) {
        this(preference, slotPrefix, alreadyInstalledMessage, publishedSlots, NO_OP, NO_OP);
    }

    /**
     * Creates a lifecycle coordinator with optional hooks run before activation and after deactivation.
     *
     * @param preference bridge preference channel
     * @param slotPrefix prefix used in slot-occupancy error messages
     * @param alreadyInstalledMessage error message thrown on duplicate {@link #install()}
     * @param publishedSlots immutable map of callback slots owned by the bridge
     * @param beforeActivate hook invoked before marking the bridge active
     * @param afterDeactivate hook invoked after marking the bridge inactive
     */
    public WarpDeformBridgeLifecycle(
            final WarpDeformBridgePreference preference,
            final String slotPrefix,
            final String alreadyInstalledMessage,
            final Map<String, Object> publishedSlots,
            final Runnable beforeActivate,
            final Runnable afterDeactivate) {
        this.preference = Objects.requireNonNull(preference, "preference");
        this.slotPrefix = Objects.requireNonNull(slotPrefix, "slotPrefix");
        this.alreadyInstalledMessage = Objects.requireNonNull(alreadyInstalledMessage, "alreadyInstalledMessage");
        this.publishedSlots = Objects.requireNonNull(publishedSlots, "publishedSlots");
        this.beforeActivate = beforeActivate == null ? NO_OP : beforeActivate;
        this.afterDeactivate = afterDeactivate == null ? NO_OP : afterDeactivate;
        refreshPreferenceEnabled();
    }

    /**
     * Atomically publishes the bridge's slots and activates the bridge, rolling back published slots
     * if activation throws.
     */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(alreadyInstalledMessage);
        }
        installedProperties = WarpDeformSlotPublication.publish(publishedSlots, slotPrefix);
        boolean activated = false;
        try {
            activate();
            activated = true;
        } finally {
            if (!activated) {
                deactivate();
                WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
                installedProperties = null;
            }
        }
    }

    /**
     * Deactivates the bridge, withdraws any published slots, and invokes {@code cleanup}.
     *
     * @param cleanup bridge-specific cache or resource cleanup callback
     */
    public synchronized void close(final Runnable cleanup) {
        deactivate();
        WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
        installedProperties = null;
        if (cleanup != null) {
            cleanup.run();
        }
    }

    /** Activates this bridge without publishing slots (used when composed by {@link WarpDeformEditBridge}). */
    public synchronized void activate() {
        beforeActivate.run();
        refreshPreferenceEnabled();
        active.set(true);
        preference.register(preferenceListener);
    }

    /** Deactivates this bridge without withdrawing slots. */
    public synchronized void deactivate() {
        preference.unregister(preferenceListener);
        active.set(false);
        afterDeactivate.run();
    }

    /**
     * Returns whether this bridge is currently active and enabled by preference.
     *
     * @return {@code true} when active and enabled
     */
    public boolean isOperational() {
        if (lastObservedPrefEpoch != preference.epoch()) {
            refreshPreferenceEnabled();
        }
        return active.get() && preferenceEnabled;
    }

    /** Re-reads the preference channel and synchronizes the observed preference epoch. */
    public void refreshPreferenceEnabled() {
        lastObservedPrefEpoch = preference.epoch();
        preferenceEnabled = preference.isEnabled();
    }

    /**
     * Returns the immutable callback slot map managed by this lifecycle.
     *
     * @return published slot map
     */
    public Map<String, Object> slots() {
        return publishedSlots;
    }
}
