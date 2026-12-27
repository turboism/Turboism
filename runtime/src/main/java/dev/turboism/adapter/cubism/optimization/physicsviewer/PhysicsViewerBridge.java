package dev.turboism.adapter.cubism.optimization.physicsviewer;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.Collections;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

/**
 * Publishes runtime enablement and render-rate policy for the woven Physics Settings window.
 *
 * <p>Rewritten host classes consult two JDK slots and never reference a Turboism type. The
 * attribute-panel weave reads {@link #ACTIVE_PROPERTY} as a {@link Predicate}. The viewer window
 * reads {@link #GL_FPS_CAP_PROPERTY} as an {@link Integer} holding the effective cap, so the woven
 * minimum collapses to the identity when the hook is inactive and no branch is needed at the call
 * site.</p>
 *
 * <p>The cap is a separate decision from the simulation rate: the host keeps advancing physics
 * substeps at the operator's frames-per-second value, while the OpenGL animator is limited to
 * {@link #DEFAULT_GL_FPS_CAP} frames per second. Lowering that value frees the event dispatch thread
 * for pointer input during slider drags.</p>
 */
public final class PhysicsViewerBridge implements AutoCloseable {

    /** Shared startup toggle property gating edit-mode acceleration hooks. */
    public static final String ENABLE_PROPERTY = PhysicsViewerTarget.ENABLE_PROPERTY;

    /** Explicit validation override property isolated from launcher policy. */
    public static final String VALIDATION_PROPERTY = PhysicsViewerTarget.VALIDATION_PROPERTY;

    /** System property slot holding the active {@link Predicate} gate for woven host methods. */
    public static final String ACTIVE_PROPERTY = "turboism.physics-viewer.active";

    /**
     * System property slot holding the live OpenGL render-rate cap as an
     * {@link java.util.function.IntSupplier}.
     */
    public static final String GL_FPS_CAP_PROPERTY = "turboism.physics-viewer.gl-fps-cap";

    /** Operator override of the OpenGL render-rate cap, in frames per second. */
    public static final String GL_FPS_CAP_OVERRIDE_PROPERTY = "turboism.physicsViewer.glFpsCap";

    /** Default OpenGL render-rate cap, in frames per second. */
    public static final int DEFAULT_GL_FPS_CAP = 60;

    /** Smallest cap the override may select, so a typo cannot freeze the preview. */
    private static final int MINIMUM_GL_FPS_CAP = 1;

    private static final Set<PhysicsViewerBridge> LIVE_BRIDGES =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static volatile boolean configuredDefault = true;
    private static volatile boolean resolvedEnabled = computeEnabled();
    private static volatile int resolvedCap = DEFAULT_GL_FPS_CAP;

    private final AtomicBoolean active = new AtomicBoolean();
    private volatile boolean operational;
    private final Predicate<Object> activeGate = ignored -> operational;
    private final IntSupplier capSupplier = this::effectiveCap;
    private Properties installedProperties;
    private Object previousActiveSlot;
    private Object previousCapSlot;
    private Object publishedCapSlot;

    /** Constructs a physics-viewer bridge ready to install on a host launch. */
    public PhysicsViewerBridge() {}

    /**
     * Records the policy-derived default activation state evaluated when system overrides are unset.
     *
     * @param enabled policy toggle state for the current launch
     */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
        refreshEnabled();
    }

    /**
     * Re-evaluates the override properties and republishes the visible slots of every live bridge.
     *
     * @return updated activation state visible to {@link #isEnabled()} and installed gates
     */
    public static boolean refreshEnabled() {
        final boolean enabled = computeEnabled();
        resolvedEnabled = enabled;
        resolvedCap = computeCap();
        synchronized (LIVE_BRIDGES) {
            for (final PhysicsViewerBridge bridge : LIVE_BRIDGES) {
                bridge.updateOperational();
            }
        }
        return enabled;
    }

    /**
     * Reports whether the physics-viewer weaves should run under the cached launch and override
     * configuration.
     *
     * @return {@code true} when an active override or the policy default enables the weaves
     */
    public static boolean isEnabled() {
        return resolvedEnabled;
    }

    /**
     * Reports the effective OpenGL render-rate cap in frames per second.
     *
     * @return the cap the woven viewer window applies to its OpenGL panel
     */
    public static int glFpsCap() {
        final int cap = resolvedCap;
        return cap > 0 ? cap : DEFAULT_GL_FPS_CAP;
    }

    private static boolean computeEnabled() {
        try {
            final String validation = System.getProperty(VALIDATION_PROPERTY);
            if (validation != null) {
                return Boolean.parseBoolean(validation);
            }
            final String property = System.getProperty(ENABLE_PROPERTY);
            return property == null ? configuredDefault : Boolean.parseBoolean(property);
        } catch (final SecurityException denied) {
            return false;
        }
    }

    private static int computeCap() {
        final String override = readOverride();
        if (override == null) {
            return DEFAULT_GL_FPS_CAP;
        }
        try {
            final int parsed = Integer.parseInt(override.trim());
            return Math.max(parsed, MINIMUM_GL_FPS_CAP);
        } catch (final NumberFormatException malformed) {
            return DEFAULT_GL_FPS_CAP;
        }
    }

    private static String readOverride() {
        try {
            return System.getProperty(GL_FPS_CAP_OVERRIDE_PROPERTY);
        } catch (final SecurityException denied) {
            return null;
        }
    }

    /**
     * Publishes the gate predicate and the effective render-rate cap before weaving.
     */
    public synchronized void install() {
        final Properties properties = HostSlotRegistry.backingProperties();
        if (installedProperties != null) {
            return;
        }
        refreshEnabled();
        previousActiveSlot = properties.get(ACTIVE_PROPERTY);
        previousCapSlot = properties.get(GL_FPS_CAP_PROPERTY);
        active.set(true);
        LIVE_BRIDGES.add(this);
        updateOperational();
        HostSlotRegistry.put(properties, ACTIVE_PROPERTY, activeGate);
        HostSlotRegistry.put(properties, GL_FPS_CAP_PROPERTY, capSupplier);
        publishedCapSlot = capSupplier;
        installedProperties = properties;
    }

    @Override
    public synchronized void close() {
        active.set(false);
        operational = false;
        LIVE_BRIDGES.remove(this);
        final Properties properties = installedProperties;
        if (properties == null) {
            return;
        }
        installedProperties = null;
        try {
            if (properties.get(ACTIVE_PROPERTY) == activeGate) {
                restore(properties, ACTIVE_PROPERTY, previousActiveSlot);
            }
            if (properties.get(GL_FPS_CAP_PROPERTY) == publishedCapSlot) {
                restore(properties, GL_FPS_CAP_PROPERTY, previousCapSlot);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        } finally {
            previousActiveSlot = null;
            previousCapSlot = null;
            publishedCapSlot = null;
        }
    }

    private static void restore(final Properties properties, final String key, final Object previous) {
        if (previous == null) {
            HostSlotRegistry.remove(properties, key);
        } else {
            HostSlotRegistry.put(properties, key, previous);
        }
    }

    private void updateOperational() {
        operational = active.get() && resolvedEnabled;
        final Properties properties = installedProperties;
        if (properties == null) {
            return;
        }
        try {
            HostSlotRegistry.put(properties, GL_FPS_CAP_PROPERTY, capSupplier);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Reports the cap the woven host code applies, as an identity when the hook is inactive.
     *
     * @return the effective cap, or {@link Integer#MAX_VALUE} when no cap applies
     */
    private int effectiveCap() {
        return operational ? glFpsCap() : Integer.MAX_VALUE;
    }
}
