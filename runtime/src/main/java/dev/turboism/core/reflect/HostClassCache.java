package dev.turboism.core.reflect;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe, {@link ClassLoader}-scoped host class lookup cache with negative caching.
 *
 * <p>Each instance is bound to a single {@link ClassLoader} (typically the admitted Cubism host
 * class loader) and caches both resolved classes and missing class lookups ({@link Optional#empty()})
 * separately for uninitialized and initialized resolution so repeated probes never re-enter
 * {@link Class#forName(String, boolean, ClassLoader)} or throw repeated
 * {@link ClassNotFoundException}s.</p>
 *
 * <p>Because instances are owned by session-scoped or adapter-scoped objects rather than a static
 * global map, unloaded host class loaders are never retained past their session lifetime.</p>
 */
public final class HostClassCache {

    private static final HostClassCache BOOTSTRAP_CACHE = new HostClassCache(null, true);
    private static final ReflectCaches.PerClassLoaderCache<HostClassCache> BY_LOADER =
            ReflectCaches.perClassLoader(HostClassCache::new);

    private final ClassLoader loader;
    private final ConcurrentHashMap<String, Optional<Class<?>>> uninitialized = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<Class<?>>> initialized = new ConcurrentHashMap<>();

    /**
     * Creates a host class cache bound to {@code loader}.
     *
     * @param loader the class loader used to resolve host class names
     */
    public HostClassCache(final ClassLoader loader) {
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    private HostClassCache(final ClassLoader loader, final boolean allowNull) {
        this.loader = allowNull ? loader : Objects.requireNonNull(loader, "loader");
    }

    /**
     * Returns the shared {@link HostClassCache} bound to {@code loader}, or the bootstrap-loader
     * cache when {@code loader} is {@code null}.
     *
     * <p>Entries are held via {@link ReflectCaches#perClassLoader}, so unloaded class loaders are
     * reclaimed automatically without timers or polling.</p>
     *
     * @param loader the class loader used to resolve classes, or {@code null} for the bootstrap loader
     * @return the cached {@link HostClassCache} for {@code loader}
     */
    public static HostClassCache forLoader(final ClassLoader loader) {
        return loader == null ? BOOTSTRAP_CACHE : BY_LOADER.get(loader);
    }

    /**
     * Loads a class by binary name using {@code loader} without initializing it.
     *
     * @param loader the class loader used to resolve the class, or {@code null} for the bootstrap loader
     * @param name the binary class name
     * @return the loaded class
     * @throws ClassNotFoundException if the class cannot be found by {@code loader}
     */
    public static Class<?> load(final ClassLoader loader, final String name) throws ClassNotFoundException {
        return forLoader(loader).load(name, false);
    }

    /**
     * Loads a class by binary name using {@code loader}, optionally initializing it.
     *
     * @param loader the class loader used to resolve the class, or {@code null} for the bootstrap loader
     * @param name the binary class name
     * @param initialize whether the class must be initialized
     * @return the loaded class
     * @throws ClassNotFoundException if the class cannot be found by {@code loader}
     */
    public static Class<?> load(final ClassLoader loader, final String name, final boolean initialize)
            throws ClassNotFoundException {
        return forLoader(loader).load(name, initialize);
    }

    /**
     * Attempts to load a class by binary name using {@code loader} without initializing it, caching
     * misses as {@link Optional#empty()}.
     *
     * @param loader the class loader used to resolve the class, or {@code null} for the bootstrap loader
     * @param name the binary class name
     * @return the loaded class, or {@link Optional#empty()} when absent
     */
    public static Optional<Class<?>> optionalLoad(final ClassLoader loader, final String name) {
        return forLoader(loader).optionalLoad(name, false);
    }

    /**
     * Attempts to load a class by binary name using {@code loader}, optionally initializing it,
     * caching misses as {@link Optional#empty()}.
     *
     * @param loader the class loader used to resolve the class, or {@code null} for the bootstrap loader
     * @param name the binary class name
     * @param initialize whether the class must be initialized
     * @return the loaded class, or {@link Optional#empty()} when absent
     */
    public static Optional<Class<?>> optionalLoad(
            final ClassLoader loader, final String name, final boolean initialize) {
        return forLoader(loader).optionalLoad(name, initialize);
    }

    /**
     * Returns the {@link ClassLoader} backing this cache.
     *
     * @return the bound class loader
     */
    public ClassLoader classLoader() {
        return loader;
    }

    /**
     * Loads a class by binary name without initializing it.
     *
     * @param name the binary class name
     * @return the loaded class
     * @throws ClassNotFoundException if the class cannot be found by the bound loader
     */
    public Class<?> load(final String name) throws ClassNotFoundException {
        return load(name, false);
    }

    /**
     * Loads a class by binary name, optionally initializing it.
     *
     * @param name the binary class name
     * @param initialize whether the class must be initialized
     * @return the loaded class
     * @throws ClassNotFoundException if the class cannot be found by the bound loader
     */
    public Class<?> load(final String name, final boolean initialize) throws ClassNotFoundException {
        Objects.requireNonNull(name, "name");
        final ConcurrentHashMap<String, Optional<Class<?>>> map = initialize ? initialized : uninitialized;
        final Optional<Class<?>> cached = map.get(name);
        if (cached != null && cached.isPresent()) {
            return cached.get();
        }
        final Class<?> resolved = Class.forName(name, initialize, loader);
        map.put(name, Optional.of(resolved));
        return resolved;
    }

    /**
     * Attempts to load a class by binary name without initializing it, caching misses as
     * {@link Optional#empty()}.
     *
     * @param name the binary class name
     * @return the loaded class, or {@link Optional#empty()} when absent
     */
    public Optional<Class<?>> optionalLoad(final String name) {
        return optionalLoad(name, false);
    }

    /**
     * Attempts to load a class by binary name, optionally initializing it, caching misses as
     * {@link Optional#empty()}.
     *
     * @param name the binary class name
     * @param initialize whether the class must be initialized
     * @return the loaded class, or {@link Optional#empty()} when absent
     */
    public Optional<Class<?>> optionalLoad(final String name, final boolean initialize) {
        Objects.requireNonNull(name, "name");
        final ConcurrentHashMap<String, Optional<Class<?>>> map = initialize ? initialized : uninitialized;
        return map.computeIfAbsent(name, key -> {
            try {
                return Optional.of(Class.forName(key, initialize, loader));
            } catch (ClassNotFoundException missing) {
                return Optional.empty();
            }
        });
    }
}
