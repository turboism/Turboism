package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.core.runtime.work.FatalErrors;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Thin composition bridge coordinating {@link EditSubtreeBridge}, {@link EditOverlayBridge}, and
 * {@link BezierGridBridge} behind shared lifecycle, active-flag, and telemetry slots.
 *
 * <p>Each concern owns its own {@link System#getProperties()} callback slots, state, and kill switch.
 * This facade installs and withdraws all three bridges atomically for {@code VerifiedWarpDeformEditAccelerationInstaller}.</p>
 */
public final class WarpDeformEditBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived startup preference for all three bridges. */
    public static final String ENABLE_PROPERTY = WarpDeformEditTarget.ENABLE_PROPERTY;

    /** Shared {@link AtomicBoolean} slot gating inline bytecode loops when the weave is active. */
    public static final String ACTIVE_PROPERTY = "turboism.warp-deform-edit.active";

    /** Diagnostic counter snapshot slot ({@code Supplier<Map<String, Long>>}). */
    public static final String STATS_PROPERTY = "turboism.warp-deform-edit.stats";

    private static final String SLOT_PREFIX = "warp deform edit";
    private static final String ALREADY_INSTALLED_MESSAGE = "warp deform edit bridge already installed";
    private static final String STAT_ACTIVE = "active";
    private static final String STAT_FAILURES = "failures";

    private static final AtomicLong PREF_EPOCH = new AtomicLong();
    private static final CopyOnWriteArraySet<WarpDeformEditBridge> LIVE_BRIDGES = new CopyOnWriteArraySet<>();
    private static volatile boolean configuredDefault = true;

    private final EditSubtreeBridge subtreeBridge;
    private final EditOverlayBridge overlayBridge;
    private final BezierGridBridge bezierGridBridge;

    private volatile boolean preferenceEnabled;
    private volatile long lastObservedPrefEpoch = -1L;
    private final AtomicBoolean active = new AtomicBoolean();
    private final AtomicBoolean activeSlot = new AtomicBoolean();
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private final Map<String, Object> publishedSlots;
    private Properties installedProperties;

    /** Sets the default enable state across all three concern bridges when explicit properties are unset. */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        EditSubtreeBridge.setConfiguredDefault(enabled);
        EditOverlayBridge.setConfiguredDefault(enabled);
        BezierGridBridge.setConfiguredDefault(enabled);
        PREF_EPOCH.incrementAndGet();
        for (final WarpDeformEditBridge bridge : LIVE_BRIDGES) {
            bridge.isOperational();
        }
    }

    /** Returns whether this optimization is enabled by explicit property or configured default. */
    public static boolean enabledByPreference() {
        final String property = System.getProperty(ENABLE_PROPERTY);
        return property == null ? configuredDefault : Boolean.parseBoolean(property);
    }

    /**
     * Resolves all reviewed host members on {@code loader} and composes the three concern bridges.
     *
     * @param loader admitted Cubism host class loader
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public WarpDeformEditBridge(final ClassLoader loader) throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        final EditSubtreeHandles sharedHandles = EditSubtreeHandles.resolve(loader);
        final EditSubtreeBridge subtree = new EditSubtreeBridge(loader, sharedHandles);
        try {
            this.subtreeBridge = subtree;
            this.overlayBridge = new EditOverlayBridge(
                    loader, sharedHandles, subtree::latestCacheSnapshot, subtree::recordFullArrayHash);
            this.bezierGridBridge = new BezierGridBridge(loader);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            subtree.close();
            if (failure instanceof ReflectiveOperationException reflective) {
                throw reflective;
            }
            throw new ReflectiveOperationException("Failed composing warp deform edit bridges", failure);
        }
        refreshPreferenceEnabled();
        this.publishedSlots = buildComposedSlotMap();
    }

    /** Atomically publishes shared and per-concern callback slots into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(ALREADY_INSTALLED_MESSAGE);
        }
        installedProperties = WarpDeformSlotPublication.publish(publishedSlots, SLOT_PREFIX);
        boolean activated = false;
        try {
            refreshPreferenceEnabled();
            activeSlot.set(preferenceEnabled);
            subtreeBridge.activate();
            overlayBridge.activate();
            bezierGridBridge.activate();
            active.set(true);
            LIVE_BRIDGES.add(this);
            activated = true;
        } finally {
            if (!activated) {
                subtreeBridge.deactivate();
                overlayBridge.deactivate();
                bezierGridBridge.deactivate();
                activeSlot.set(false);
                WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
                installedProperties = null;
            }
        }
    }

    @Override
    public synchronized void close() {
        LIVE_BRIDGES.remove(this);
        activeSlot.set(false);
        subtreeBridge.deactivate();
        overlayBridge.deactivate();
        bezierGridBridge.deactivate();
        if (!active.compareAndSet(true, false)) {
            closeChildren();
            return;
        }
        WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
        installedProperties = null;
        closeChildren();
    }

    /** Returns immutable telemetry counters aggregated across all three concern bridges. */
    public Map<String, Long> snapshot() {
        final Map<String, Long> counters = new LinkedHashMap<>();
        counters.put(STAT_ACTIVE, isOperational() ? 1L : 0L);
        bezierGridBridge.appendCoreSnapshot(counters);
        overlayBridge.appendDrawSnapshot(counters);
        subtreeBridge.appendSnapshot(counters);
        overlayBridge.appendOverlayElisionSnapshot(counters);
        overlayBridge.appendSelectionElisionSnapshot(counters);
        bezierGridBridge.appendExtensionSnapshot(counters);
        final long totalFailures =
                subtreeBridge.failureCount() + overlayBridge.failureCount() + bezierGridBridge.failureCount();
        counters.put(STAT_FAILURES, totalFailures);
        return Map.copyOf(counters);
    }

    boolean hasKeyformOps() {
        return subtreeBridge.hasKeyformOps();
    }

    EditSubtreeBridge subtreeBridge() {
        return subtreeBridge;
    }

    EditOverlayBridge overlayBridge() {
        return overlayBridge;
    }

    BezierGridBridge bezierGridBridge() {
        return bezierGridBridge;
    }

    private void closeChildren() {
        subtreeBridge.close();
        overlayBridge.close();
        bezierGridBridge.close();
    }

    private void refreshPreferenceEnabled() {
        lastObservedPrefEpoch = PREF_EPOCH.get();
        preferenceEnabled = enabledByPreference();
    }

    private boolean isOperational() {
        if (lastObservedPrefEpoch != PREF_EPOCH.get()) {
            refreshPreferenceEnabled();
        }
        final boolean enabled = active.get() && preferenceEnabled;
        if (activeSlot.get() != enabled) {
            activeSlot.set(enabled);
        }
        return enabled;
    }

    private Map<String, Object> buildComposedSlotMap() {
        final Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(ACTIVE_PROPERTY, activeSlot);
        slots.putAll(bezierGridBridge.slots());
        slots.putAll(overlayBridge.slots());
        slots.putAll(subtreeBridge.slots());
        slots.put(STATS_PROPERTY, statistics);
        return Map.copyOf(slots);
    }
}
