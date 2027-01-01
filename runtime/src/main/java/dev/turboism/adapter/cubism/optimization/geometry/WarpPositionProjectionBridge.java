package dev.turboism.adapter.cubism.optimization.geometry;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.Supplier;

/** Fresh read-only position projection. Attested native classes are supplied by bootstrap. */
public final class WarpPositionProjectionBridge implements AutoCloseable {
    /** Default-off request and live disable switch. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.warpPositionProjection";
    /** Loader-neutral callback slot; never exposes host objects through SDK. */
    public static final String CALLBACK_PROPERTY = "turboism.warp-position-projection.callback";
    /** Payload-free statistics. */
    public static final String STATS_PROPERTY = "turboism.warp-position-projection.stats";

    private static volatile boolean configuredDefault;

    /**
     * Sets the startup-configured default when the diagnostic system property is absent.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
    }

    /**
     * True when enabled by diagnostic property or global startup configuration.
     *
     * @return {@code true} if enabled by preference succeeds
     */
    public static boolean enabledByPreference() {
        final String value = System.getProperty(ENABLE_PROPERTY);
        return value == null ? configuredDefault : Boolean.parseBoolean(value);
    }

    private static final String BINDING_TABLE = "warp-position-projection";
    private static final int MAX_POINTS = 131_072;
    private final Class<?> formType;
    private final MethodHandle positions, source, vector;
    private final AtomicBoolean active = new AtomicBoolean();
    private final LongAdder calls = new LongAdder(), projected = new LongAdder(), points = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final Function<Object, Object> callback = this::project;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private Properties installedProperties;

    /**
     * Uses only reviewed pure accessors and the native fresh vector constructor.
     *
     * @param formType the form type
     * @param vectorType the vector type
     * @throws java.lang.ReflectiveOperationException if an error occurs
     */
    public WarpPositionProjectionBridge(Class<?> formType, Class<?> vectorType) throws ReflectiveOperationException {
        this.formType = formType;
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(BINDING_TABLE, formType.getClassLoader());
        positions = binder.virtual(formType, "getPositions", MethodType.methodType(float[].class, Object.class));
        source = binder.virtual(formType, "getSource", MethodType.methodType(Object.class, Object.class));
        vector = binder.construct(
                vectorType, "vectorCtor", MethodType.methodType(Object.class, float.class, float.class));
    }

    /** Rejects occupied slots rather than replacing another installation. */
    public synchronized void install() {
        if (active.get()) throw new IllegalStateException("warp projection already installed");
        Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(CALLBACK_PROPERTY) || properties.containsKey(STATS_PROPERTY)) {
                throw new IllegalStateException("warp projection slots occupied");
            }
            try {
                HostSlotRegistry.put(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
                installedProperties = properties;
                active.set(true);
            } catch (RuntimeException | Error failure) {
                HostSlotRegistry.remove(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                throw failure;
            }
        }
    }

    private Object project(Object form) {
        if (!active.get() || !enabledByPreference()) return null;
        calls.increment();
        if (form == null || form.getClass() != formType) return null;
        try {
            float[] input = (float[]) positions.invokeExact(form);
            if (input == null || input.length / 2 > MAX_POINTS) return null;
            int count = input.length / 2;
            // The native empty loop does not query/validate the source.
            Object owner = count == 0 ? null : (Object) source.invokeExact(form);
            if (count != 0 && owner == null) return null;
            ArrayList<Object> result = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                result.add((Object) vector.invokeExact(input[2 * i], input[2 * i + 1]));
            }
            if (input != (float[]) positions.invokeExact(form)
                    || (count != 0 && owner != (Object) source.invokeExact(form))
                    || !active.get()
                    || !enabledByPreference()) return null;
            projected.increment();
            points.add(count);
            return result;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // No native mutation has occurred. The original block owns errors and fallback.
            failures.increment();
            return null;
        }
    }

    /**
     * Work counts only; no allocation/RAM/CPU benefit is inferred from them.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        return Map.of(
                "active",
                active.get() ? 1L : 0L,
                "calls",
                calls.sum(),
                "projected",
                projected.sum(),
                "points",
                points.sum(),
                "failures",
                failures.sum());
    }

    /** Clears owned slots; outstanding callbacks discard results after closure. */
    @Override
    public synchronized void close() {
        active.set(false);
        Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null)
            synchronized (properties) {
                HostSlotRegistry.remove(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
            }
    }
}
