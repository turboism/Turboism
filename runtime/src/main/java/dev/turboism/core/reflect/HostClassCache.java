package dev.turboism.core.reflect;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe host class lookup cache scoped to one {@link ClassLoader}.
 *
 * <p>Both positive resolutions and {@link ClassNotFoundException} misses (as
 * {@link Optional#empty()}) are cached so hot adapter paths never repeat
 * {@link Class#forName(String, boolean, ClassLoader)} lookups or throw/catch exceptions
 * on steady-state frames. Uninitialized ({@code initialize = false}) and initialized
 * ({@code initialize = true}) lookups are tracked separately so callers that require
 * class initialization (for example before reading a Kotlin {@code INSTANCE} static field)
 * still trigger {@code <clinit>}.</p>
 *
 * <p>Because each instance is held by a session or adapter bound to one host loader rather
 * than a global static map, unloaded host classloaders are never retained.</p>
 */
public final class HostClassCache {

    private final ClassLoader loader;
    private final ConcurrentHashMap<String, Optional<Class<?>>> uninitialized = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Optional<Class<?>>> initialized = new ConcurrentHashMap<>();

    /**
     * Creates a host class cache bound to a single {@link ClassLoader}.
     *
     * @param loader the class loader used for class resolution
     */
    public HostClassCache(final ClassLoader loader) {
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    /**
     * Loads a class by binary name without initializing it.
     *
     * @param name binary class name to load
     * @return the resolved class
     * @throws ClassNotFoundException when the class is not present in the bound loader
     */
    public Class<?> load(final String name) throws ClassNotFoundException {
        return load(name, false);
    }

    /**
     * Loads a class by binary name with the requested initialization flag.
     *
     * @param name binary class name to load
     * @param initialize whether to initialize the class if not already initialized
     * @return the resolved class
     * @throws ClassNotFoundException when the class is not present in the bound loader
     */
    public Class<?> load(final String name, final boolean initialize) throws ClassNotFoundException {
        final Optional<Class<?>> resolved = optionalLoad(name, initialize);
        if (resolved.isPresent()) {
            return resolved.get();
        }
        throw new ClassNotFoundException(name);
    }

    /**
     * Loads a class by binary name, caching {@link Optional#empty()} when absent.
     *
     * @param name binary class name to load
     * @param initialize whether to initialize the class if not already initialized
     * @return the resolved class, or {@link Optional#empty()} when absent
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
