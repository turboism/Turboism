package dev.turboism.adapter.cubism.optimization.stateelision;

import dev.turboism.core.reflect.HostSlotRegistry;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Supplier;

/**
 * System-property bridge between the transformed {@code GL4bcImpl} bytecode
 * (bootstrap class loader) and this runtime tracker. Mirrors the
 * upload-elision slot protocol: an {@link java.lang.invoke.MethodHandle}
 * consult, an invalidate handle, an exception-notify handle, a gate consumer
 * and a stats supplier. Consults run through {@code invokeExact} so no boxing
 * or array allocation happens on the call path.
 */
public final class RedundantStateElisionBridge {

    /** {@code (Ljava/lang/Object;IIIII)Z} — receiver GL impl, site id, four int args. */
    public static final String CONSULT_PROPERTY = "turboism.state-elision.consult";
    /** {@code (Ljava/lang/Object;I)V} — receiver GL impl, invalidator site id. */
    public static final String INVALIDATE_PROPERTY = "turboism.state-elision.invalidate";
    /** {@code (Ljava/lang/Object;)V} — receiver GL impl after a tracked call threw. */
    public static final String EXCEPTION_PROPERTY = "turboism.state-elision.exception";
    /** {@code java.util.function.Consumer<Boolean>} — leg-level elision gate. */
    public static final String GATE_PROPERTY = "turboism.state-elision.gate";
    /** {@code java.util.function.Supplier<Map<String,Long>>} — stats snapshot. */
    public static final String STATS_PROPERTY = "turboism.state-elision.stats";

    private final RedundantStateTracker tracker;
    private final MethodHandle consult;
    private final MethodHandle invalidate;
    private final MethodHandle exception;

    /**
     * Creates a new {@code RedundantStateElisionBridge} instance.
     *
     * @throws java.lang.ReflectiveOperationException if binding method handles fails
     */
    public RedundantStateElisionBridge() throws ReflectiveOperationException {
        this(new RedundantStateTracker());
    }

    RedundantStateElisionBridge(final RedundantStateTracker tracker) throws ReflectiveOperationException {
        this.tracker = Objects.requireNonNull(tracker, "tracker");
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        consult = lookup.bind(
                tracker,
                "consult",
                MethodType.methodType(
                        boolean.class, Object.class, int.class, int.class, int.class, int.class, int.class));
        invalidate = lookup.bind(tracker, "invalidate", MethodType.methodType(void.class, Object.class, int.class));
        exception = lookup.bind(tracker, "exception", MethodType.methodType(void.class, Object.class));
    }

    /** Publishes all slots; the transformer consults them via exact invoke. */
    public void install() {
        final Properties properties = HostSlotRegistry.backingProperties();
        HostSlotRegistry.put(properties, CONSULT_PROPERTY, consult);
        HostSlotRegistry.put(properties, INVALIDATE_PROPERTY, invalidate);
        HostSlotRegistry.put(properties, EXCEPTION_PROPERTY, exception);
        HostSlotRegistry.put(properties, GATE_PROPERTY, (java.util.function.Consumer<Boolean>) tracker::setArmed);
        HostSlotRegistry.put(
                properties, STATS_PROPERTY, (Supplier<Map<String, Long>>) () -> tracker.snapshot(tracker.armed()));
    }

    /** Disarms elision and removes every published slot. */
    public void uninstall() {
        tracker.setArmed(false);
        final Properties properties = HostSlotRegistry.backingProperties();
        HostSlotRegistry.remove(properties, CONSULT_PROPERTY);
        HostSlotRegistry.remove(properties, INVALIDATE_PROPERTY);
        HostSlotRegistry.remove(properties, EXCEPTION_PROPERTY);
        HostSlotRegistry.remove(properties, GATE_PROPERTY);
        HostSlotRegistry.remove(properties, STATS_PROPERTY);
    }

    /**
     * Exposes the tracker for installer wiring (invalidator site names).
     *
     * @return the tracker
     */
    public RedundantStateTracker tracker() {
        return tracker;
    }
}
