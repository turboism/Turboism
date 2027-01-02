package dev.turboism.adapter.cubism.optimization.inspector;

import dev.turboism.adapter.cubism.optimization.ExternalMutationVersion;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Loader-neutral state machine for bypassing a full model-instance rebuild after an inspector
 * visual-property change.
 *
 * <p>The woven host bytecode only consults a JDK {@link Predicate} slot from
 * {@link System#getProperties()}. When the predicate answers {@code true}, the setter's native
 * full rebuild is skipped; the predicate has already refreshed the affected drawable's shader via
 * its public {@code setupShader(Map)} entry. The native source mutation and the setter's trailing
 * palette refresh still run, so the inspector stays consistent.</p>
 *
 * <p>Any reflection, host-shape or callback failure falls back to the unmodified native path.
 * Counters are exposed through {@value #STATS_PROPERTY}.</p>
 */
public final class InspectorPropertyBypassBridge implements AutoCloseable {

    /** Opt-in switch; the persisted policy default is supplied by the bootstrap installer. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.inspectorPropertyBypass";

    /** Validation-only switch used by host probes; explicit enable &lt; this override &lt; policy default. */
    public static final String VALIDATION_PROPERTY = "turboism.validation.inspectorPropertyBypass";

    /** Entry slot for {@code Predicate<Object>} receiving the inspector setter instance. */
    public static final String BYPASS_CALLBACK_PROPERTY = "turboism.inspector-property-bypass.bypass";

    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.inspector-property-bypass.stats";

    private static volatile boolean configuredDefault;

    private final Host host;
    private final AtomicBoolean active = new AtomicBoolean();
    private final Predicate<Object> bypass = this::shouldBypass;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private final LongAdder calls = new LongAdder(), bypassed = new LongAdder(), failures = new LongAdder();
    private Properties installedProperties;
    private boolean mutationVersionAcquired;
    private volatile boolean closed;

    /**
     * Resolves the reflective path from each inspector setter to its drawable.
     *
     * @param loader the admitted host loader
     * @throws ReflectiveOperationException when a reviewed drawable or shader entry is absent
     */
    public InspectorPropertyBypassBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(ReflectiveHost.resolve(Objects.requireNonNull(loader, "loader")));
    }

    InspectorPropertyBypassBridge(final Host host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Updates the persisted-config fallback used when neither JVM switch is set.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
    }

    /**
     * Whether the preference and any local override permit the bypass.
     *
     * @return {@code true} if enabled by preference succeeds
     */
    public static boolean enabledByPreference() {
        try {
            final String explicit = System.getProperty(ENABLE_PROPERTY);
            if (explicit != null) return Boolean.parseBoolean(explicit);
            if (Boolean.parseBoolean(System.getProperty(VALIDATION_PROPERTY, "false"))) return true;
            return configuredDefault;
        } catch (SecurityException denied) {
            return false;
        }
    }

    /** Occupies every callback slot; refuses to replace another installation. */
    public synchronized void install() {
        if (active.get()) throw new IllegalStateException("inspector property bypass already installed");
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : propertyKeys()) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException("inspector property bypass slots occupied: " + key);
                }
            }
            boolean installed = false;
            try {
                ExternalMutationVersion.acquire(properties);
                mutationVersionAcquired = true;
                HostSlotRegistry.put(properties, BYPASS_CALLBACK_PROPERTY, bypass);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
                installedProperties = properties;
                active.set(true);
                installed = true;
            } finally {
                if (!installed) {
                    removeSlots(properties);
                    if (mutationVersionAcquired) {
                        mutationVersionAcquired = false;
                        ExternalMutationVersion.release(properties);
                    }
                }
            }
        }
    }

    private static String[] propertyKeys() {
        return new String[] {BYPASS_CALLBACK_PROPERTY, STATS_PROPERTY};
    }

    /**
     * Refreshes exactly the affected drawable's shader instead of rebuilding every model instance.
     *
     * @param setter the native inspector setter instance
     * @return true only when the direct shader refresh completed and the native rebuild can be skipped
     */
    boolean shouldBypass(final Object setter) {
        if (closed || !active.get() || setter == null || !enabledByPreference()) return false;
        calls.increment();
        try {
            final Object drawable = host.drawable(setter);
            if (drawable == null) {
                failures.increment();
                return false;
            }
            host.setupShader(drawable);
            // Force the next model update to repopulate uniforms on the freshly allocated GMaterial.
            bumpExternalMutationVersion();
            bypassed.increment();
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            return false;
        }
    }

    private static void bumpExternalMutationVersion() {
        ExternalMutationVersion.bump();
    }

    /**
     * Snapshot for diagnostics and tests.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        return Map.of(
                "calls", calls.sum(),
                "bypassed", bypassed.sum(),
                "failures", failures.sum());
    }

    /** Clears all owned slots; outstanding callbacks immediately fall back to native. */
    @Override
    public synchronized void close() {
        closed = true;
        active.set(false);
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                removeSlots(properties);
                if (mutationVersionAcquired) {
                    mutationVersionAcquired = false;
                    ExternalMutationVersion.release(properties);
                }
            }
        }
    }

    private void removeSlots(final Properties properties) {
        HostSlotRegistry.remove(properties, BYPASS_CALLBACK_PROPERTY, bypass);
        HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
    }

    /** Minimal host surface, kept separate so the state machine is unit-testable. */
    interface Host {
        Object drawable(Object setter) throws Throwable;

        void setupShader(Object drawable) throws Throwable;
    }

    /**
     * Resolves a setter to its drawable through stable public inspector getters and the synthetic
     * outer-instance field used by the alpha-composition inner classes.
     */
    static final class ReflectiveHost implements Host {
        private static final String TABLE = "inspector-property-bypass";

        /** Erased receiver-first shape of every reference-returning accessor. */
        private static final MethodType REFERENCE = MethodType.methodType(Object.class, Object.class);

        /** Erased shape of {@code setupShader(Map)}. */
        private static final MethodType SHADER = MethodType.methodType(void.class, Object.class, Object.class);

        private final ConcurrentHashMap<Class<?>, Target> targets = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<Class<?>, MethodHandle> shaders = new ConcurrentHashMap<>();

        static ReflectiveHost resolve(final ClassLoader loader) throws ReflectiveOperationException {
            final ReflectiveHost host = new ReflectiveHost();
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
            // Fail the install before weaving when the reviewed seams or shader entry are absent.
            final Class<?> artMeshColor = binder.loadClass("artMeshColor");
            final Class<?> partsColor = binder.loadClass("partsColor");
            final Class<?> aliasColor = binder.loadClass("aliasColor");
            final Class<?> artMeshAlpha = binder.loadClass("artMeshAlpha");
            final Class<?> partsAlpha = binder.loadClass("partsAlpha");
            final Class<?> aliasAlpha = binder.loadClass("aliasAlpha");
            final Class<?> aliasWrapper = binder.loadClass("aliasWrapper");

            final MethodHandle artMeshDrawable = binder.virtual(artMeshColor, "artMeshWrapperDrawable", REFERENCE);
            final MethodHandle partsDrawable = binder.virtual(partsColor, "partsWrapperDrawable", REFERENCE);
            final MethodHandle aliasDrawable = binder.virtual(aliasWrapper, "aliasWrapperDrawable", REFERENCE);
            final MethodHandle artMeshOuter = binder.getter(artMeshAlpha, "artMeshAlphaOuter", REFERENCE);
            final MethodHandle partsOuter = binder.getter(partsAlpha, "partsAlphaOuter", REFERENCE);
            final MethodHandle aliasAlphaOuter = binder.getter(aliasAlpha, "aliasAlphaOuter", REFERENCE);
            final MethodHandle aliasColorOuter = binder.getter(aliasColor, "aliasColorOuter", REFERENCE);

            host.targets.put(artMeshColor, new Target(List.of(artMeshDrawable)));
            host.targets.put(partsColor, new Target(List.of(partsDrawable)));
            host.targets.put(aliasColor, new Target(List.of(aliasColorOuter, aliasDrawable)));
            host.targets.put(artMeshAlpha, new Target(List.of(artMeshOuter, artMeshDrawable)));
            host.targets.put(partsAlpha, new Target(List.of(partsOuter, partsDrawable)));
            host.targets.put(aliasAlpha, new Target(List.of(aliasAlphaOuter, aliasDrawable)));

            final Class<?> artMesh = binder.loadClass("artMesh");
            final Class<?> part = binder.loadClass("part");
            final Class<?> alias = binder.loadClass("alias");
            host.shaders.put(artMesh, binder.virtual(artMesh, "artMeshSetupShader", SHADER));
            host.shaders.put(part, binder.virtual(part, "partSetupShader", SHADER));
            host.shaders.put(alias, binder.virtual(alias, "aliasSetupShader", SHADER));
            return host;
        }

        @Override
        public Object drawable(final Object setter) throws Throwable {
            return target(setter.getClass()).drawable(setter);
        }

        @Override
        public void setupShader(final Object drawable) throws Throwable {
            shader(drawable.getClass()).invokeExact(drawable, (Object) null);
        }

        private static final List<String> DRAWABLE_GETTERS = List.of("getObj", "getArtMesh", "getPart");

        private Target target(final Class<?> setterType) throws ReflectiveOperationException {
            final Target exact = targets.get(setterType);
            if (exact != null) return exact;
            for (final Map.Entry<Class<?>, Target> entry : targets.entrySet()) {
                if (entry.getKey().isAssignableFrom(setterType)) {
                    targets.putIfAbsent(setterType, entry.getValue());
                    return entry.getValue();
                }
            }
            final Target resolved = resolveDynamicTarget(setterType);
            targets.putIfAbsent(setterType, resolved);
            return resolved;
        }

        private static Target resolveDynamicTarget(final Class<?> setterType) throws ReflectiveOperationException {
            final MethodHandle direct = drawableGetter(setterType);
            if (direct != null) return new Target(List.of(direct));
            for (final HostHandles.HostField field : HostHandles.declaredInstanceFieldsUp(setterType)) {
                final MethodHandle inner = drawableGetter(field.type());
                if (inner == null) continue;
                final MethodHandle outer = field.unreflectGetter(REFERENCE);
                return new Target(List.of(outer, inner));
            }
            throw new NoSuchFieldException(setterType.getName() + " has no drawable wrapper");
        }

        private static MethodHandle drawableGetter(final Class<?> type) {
            for (final String name : DRAWABLE_GETTERS) {
                try {
                    return HostHandles.virtualZeroArgReference(type, name, "()Ljava/lang/Object;", REFERENCE, false)
                            .handle();
                } catch (final HostHandles.HostMemberRefused ignored) {
                    // Try next candidate getter name.
                }
            }
            return null;
        }

        private MethodHandle shader(final Class<?> drawableType) throws ReflectiveOperationException {
            final MethodHandle exact = shaders.get(drawableType);
            if (exact != null) return exact;
            for (final Map.Entry<Class<?>, MethodHandle> entry : shaders.entrySet()) {
                if (entry.getKey().isAssignableFrom(drawableType)) {
                    shaders.putIfAbsent(drawableType, entry.getValue());
                    return entry.getValue();
                }
            }
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, drawableType.getClassLoader());
            final MethodHandle resolved = binder.virtual(drawableType, "artMeshSetupShader", SHADER);
            shaders.putIfAbsent(drawableType, resolved);
            return resolved;
        }
    }

    private record Target(List<MethodHandle> steps) {
        Object drawable(final Object setter) throws Throwable {
            Object current = setter;
            for (final MethodHandle step : steps) {
                current = (Object) step.invokeExact(current);
            }
            return current;
        }
    }
}
