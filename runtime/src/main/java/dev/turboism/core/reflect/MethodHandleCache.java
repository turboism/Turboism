package dev.turboism.core.reflect;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe per-signature cache of resolved {@link Method} handles for hot reflective host paths.
 *
 * <p>Replaces repeated per-call {@code getMethod}/{@code getMethods}/{@code getDeclaredMethod}
 * scans in the host adapter layer (palette filtering, tree appearance bridges, physics/mesh UI
 * injection, screenshot capture). Keys use identity semantics for {@link Class} (a host class
 * loaded by a different class loader is a distinct cache entry), so the cache stays correct
 * across plugin-isolated class loaders while being hit on the steady-state host paths.</p>
 *
 * <p>Permanent misses are cached too: a loaded {@link Class}'s member set is immutable (class
 * redefinition cannot add, remove or rename members), so a {@link NoSuchMethodException}/
 * {@link NoSuchFieldException} — including the fail-closed "inaccessible" outcome — for a given
 * key is a permanent answer. The canonical exception instance is stored and rethrown, preserving
 * the exception type and message verbatim; only its stack trace still points at the first
 * resolution. {@link SecurityException} and other runtime failures are never cached.</p>
 *
 * <p>Lookups that require access to non-public members attempt
 * {@link Method#trySetAccessible()} once at resolution time (the granted access persists on the
 * cached {@link Method}); when that fails and the member is not already accessible, the lookup
 * fails closed with {@link NoSuchMethodException} so callers keep their existing
 * {@code ReflectiveOperationException} handling.</p>
 *
 * <p>This cache is the <em>finding</em> half of the host lookup policy: it answers "which member" and
 * never "how to invoke it". {@link HostHandles} builds on it — the per-arity overload lists below are
 * what turn a reviewed JVM descriptor into the one reviewed {@link Method}, and {@code HostHandles}
 * then opens it. A bridge that needs an invocable handle goes through {@code HostHandles} rather than
 * calling this class directly.</p>
 */
public final class MethodHandleCache {

    private enum Kind {
        /** Public lookup: {@link Class#getMethod}, inherited methods included. */
        PUBLIC,
        /** Declared on the exact class only (no superclass walk). */
        DECLARED,
        /** Declared walk: exact class, then superclasses, matched by parameter types. */
        DECLARED_UP,
        /** Declared walk: exact class, then superclasses, first match by name + arity. */
        DECLARED_UP_ARITY,
        /** Public overload list by name + arity ({@link Class#getMethods}). */
        PUBLIC_ARITY,
        /** Declared overload list by name + arity across the class hierarchy. */
        DECLARED_UP_ARITY_ALL,
        /** Declared field on the exact class only ({@link Class#getDeclaredField}). */
        DECLARED_FIELD,
        /** Declared field walk: exact class, then superclasses ({@link Class#getDeclaredField} loop). */
        DECLARED_FIELD_UP
    }

    private record MethodKey(Kind kind, Class<?> type, String name, List<Class<?>> parameterTypes, int arity) {
        MethodKey(final Kind kind, final Class<?> type, final String name, final Class<?>[] parameterTypes) {
            this(kind, type, name, parameterTypes.length == 0 ? List.of() : List.of(parameterTypes), -1);
        }

        MethodKey(final Kind kind, final Class<?> type, final String name, final int arity) {
            this(kind, type, name, List.of(), arity);
        }
    }

    private static final ConcurrentHashMap<MethodKey, Method> METHODS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<MethodKey, List<Method>> OVERLOADS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<MethodKey, Field> FIELDS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<MethodKey, ReflectiveOperationException> MISSES = new ConcurrentHashMap<>();

    private MethodHandleCache() {}

    /**
     * Publishes a resolved value once, so every concurrent resolver observes the same canonical
     * instance instead of the copy it produced itself.
     *
     * @param cache the cache to publish into
     * @param key the cache key
     * @param resolved the value this resolver produced
     * @param <K> the cache key type
     * @param <V> the cached value type
     * @return the value the cache holds for {@code key}, whichever resolver stored it first
     */
    private static <K, V> V canonicalize(final ConcurrentMap<K, V> cache, final K key, final V resolved) {
        final V existing = cache.putIfAbsent(key, resolved);
        return existing == null ? resolved : existing;
    }

    /**
     * @return the method the exact class declares, or {@code null} so a hierarchy walk continues
     */
    private static Method declaredMethodOrNull(
            final Class<?> type, final String name, final Class<?>[] parameterTypes) {
        try {
            return type.getDeclaredMethod(name, parameterTypes);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    /**
     * @return the field the exact class declares, or {@code null} so a hierarchy walk continues
     */
    private static Field declaredFieldOrNull(final Class<?> type, final String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException absent) {
            return null;
        }
    }

    private static NoSuchMethodException miss(final MethodKey key, final NoSuchMethodException failure) {
        final ReflectiveOperationException existing = MISSES.putIfAbsent(key, failure);
        return (NoSuchMethodException) (existing == null ? failure : existing);
    }

    private static NoSuchFieldException miss(final MethodKey key, final NoSuchFieldException failure) {
        final ReflectiveOperationException existing = MISSES.putIfAbsent(key, failure);
        return (NoSuchFieldException) (existing == null ? failure : existing);
    }

    private static void rethrowCachedMiss(final MethodKey key) throws NoSuchMethodException {
        final ReflectiveOperationException miss = MISSES.get(key);
        if (miss != null) {
            throw (NoSuchMethodException) miss;
        }
    }

    private static void rethrowCachedFieldMiss(final MethodKey key) throws NoSuchFieldException {
        final ReflectiveOperationException miss = MISSES.get(key);
        if (miss != null) {
            throw (NoSuchFieldException) miss;
        }
    }

    /**
     * Public method lookup (inherited methods included), equivalent to {@link Class#getMethod}.
     *
     * @throws NoSuchMethodException when no public method matches
     */
    public static Method method(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        final MethodKey key = new MethodKey(Kind.PUBLIC, type, name, parameterTypes);
        final Method cached = METHODS.get(key);
        if (cached != null) {
            return cached;
        }
        rethrowCachedMiss(key);
        final Method resolved;
        try {
            resolved = type.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException failure) {
            throw miss(key, failure);
        }
        return canonicalize(METHODS, key, resolved);
    }

    /**
     * Declared method lookup on the exact class only, equivalent to {@link Class#getDeclaredMethod},
     * with the non-public access policy applied (see class javadoc).
     *
     * @throws NoSuchMethodException when the class has no such declared method or it cannot be accessed
     */
    public static Method declared(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        final MethodKey key = new MethodKey(Kind.DECLARED, type, name, parameterTypes);
        final Method cached = METHODS.get(key);
        if (cached != null) {
            return cached;
        }
        rethrowCachedMiss(key);
        try {
            return resolve(key, type.getDeclaredMethod(name, parameterTypes));
        } catch (NoSuchMethodException failure) {
            throw miss(key, failure);
        }
    }

    /**
     * Declared lookup walking the class hierarchy (exact class first, then superclasses),
     * equivalent to the legacy {@code getDeclaredMethod} loop, with the access policy applied.
     *
     * @throws NoSuchMethodException when no class in the hierarchy declares the method or it cannot be accessed
     */
    public static Method declaredUp(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        final MethodKey key = new MethodKey(Kind.DECLARED_UP, type, name, parameterTypes);
        final Method cached = METHODS.get(key);
        if (cached != null) {
            return cached;
        }
        rethrowCachedMiss(key);
        try {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                final Method declared = declaredMethodOrNull(current, name, parameterTypes);
                if (declared != null) {
                    return resolve(key, declared);
                }
            }
        } catch (NoSuchMethodException inaccessible) {
            throw miss(key, inaccessible);
        }
        throw miss(key, new NoSuchMethodException(type.getName() + "#" + name));
    }

    /**
     * Declared lookup walking the class hierarchy and returning the first method matching
     * {@code name} and {@code arity} (parameter types are not known at the call site), with the
     * access policy applied.
     *
     * @throws NoSuchMethodException when no class in the hierarchy declares a matching method
     */
    public static Method declaredByArity(final Class<?> type, final String name, final int arity)
            throws NoSuchMethodException {
        final MethodKey key = new MethodKey(Kind.DECLARED_UP_ARITY, type, name, arity);
        final Method cached = METHODS.get(key);
        if (cached != null) {
            return cached;
        }
        rethrowCachedMiss(key);
        try {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                for (Method candidate : current.getDeclaredMethods()) {
                    if (candidate.getName().equals(name) && candidate.getParameterCount() == arity) {
                        return resolve(key, candidate);
                    }
                }
            }
        } catch (NoSuchMethodException failure) {
            throw miss(key, failure);
        }
        throw miss(key, new NoSuchMethodException(type.getName() + "#" + name));
    }

    /**
     * Cached list of all public methods (inherited included) matching {@code name} and {@code arity},
     * equivalent to the legacy {@code getMethods()} scan. The returned list is immutable and the
     * iteration order is the one observed at first resolution (callers that previously relied on the
     * unspecified {@code getMethods()} order keep working; the try-next-overload pattern is preserved).
     */
    public static List<Method> overloads(final Class<?> type, final String name, final int arity) {
        final MethodKey key = new MethodKey(Kind.PUBLIC_ARITY, type, name, arity);
        final List<Method> cached = OVERLOADS.get(key);
        if (cached != null) {
            return cached;
        }
        final List<Method> resolved = new ArrayList<>();
        for (Method candidate : type.getMethods()) {
            if (candidate.getName().equals(name) && candidate.getParameterCount() == arity) {
                resolved.add(candidate);
            }
        }
        final List<Method> stored = List.copyOf(resolved);
        return canonicalize(OVERLOADS, key, stored);
    }

    /**
     * Cached list of every declared method matching {@code name} and {@code arity} across the
     * class hierarchy (exact class first, then superclasses), equivalent to the legacy
     * {@code getDeclaredMethods()} walk. The returned list is immutable; empty when nothing
     * matches. No access policy is applied at resolution time — callers keep their existing
     * {@code setAccessible}/{@code canAccess} handling, whose effect persists on the shared
     * {@link Method} instances.
     */
    public static List<Method> declaredOverloads(final Class<?> type, final String name, final int arity) {
        final MethodKey key = new MethodKey(Kind.DECLARED_UP_ARITY_ALL, type, name, arity);
        final List<Method> cached = OVERLOADS.get(key);
        if (cached != null) {
            return cached;
        }
        final List<Method> resolved = new ArrayList<>();
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method candidate : current.getDeclaredMethods()) {
                if (candidate.getName().equals(name) && candidate.getParameterCount() == arity) {
                    resolved.add(candidate);
                }
            }
        }
        final List<Method> stored = List.copyOf(resolved);
        return canonicalize(OVERLOADS, key, stored);
    }

    /**
     * Declared field lookup on the exact class only, equivalent to {@link Class#getDeclaredField}.
     *
     * <p>Unlike the method lookups no access policy is applied at resolution time: callers keep
     * their existing {@code canAccess}/{@code trySetAccessible} handling, whose effect persists on
     * the shared {@link Field}. Permanent misses are cached per the class-level policy.</p>
     *
     * @throws NoSuchFieldException when the class declares no such field
     */
    public static Field declaredField(final Class<?> type, final String name) throws NoSuchFieldException {
        final MethodKey key = new MethodKey(Kind.DECLARED_FIELD, type, name, -1);
        final Field cached = FIELDS.get(key);
        if (cached != null) {
            return cached;
        }
        rethrowCachedFieldMiss(key);
        final Field resolved;
        try {
            resolved = type.getDeclaredField(name);
        } catch (NoSuchFieldException failure) {
            throw miss(key, failure);
        }
        return canonicalize(FIELDS, key, resolved);
    }

    /**
     * Declared field lookup walking the class hierarchy (exact class first, then superclasses),
     * equivalent to the legacy {@code getDeclaredField} loop.
     *
     * <p>Same access policy as {@link #declaredField}: none at resolution time — callers keep
     * their {@code canAccess}/{@code trySetAccessible} handling, whose effect persists on the
     * shared {@link Field}. Permanent misses are cached per the class-level policy.</p>
     *
     * @throws NoSuchFieldException when no class in the hierarchy declares the field
     */
    public static Field declaredFieldUp(final Class<?> type, final String name) throws NoSuchFieldException {
        final MethodKey key = new MethodKey(Kind.DECLARED_FIELD_UP, type, name, -1);
        final Field cached = FIELDS.get(key);
        if (cached != null) {
            return cached;
        }
        rethrowCachedFieldMiss(key);
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            final Field declared = declaredFieldOrNull(current, name);
            if (declared != null) {
                return canonicalize(FIELDS, key, declared);
            }
        }
        throw miss(key, new NoSuchFieldException(type.getName() + "#" + name));
    }

    private static Method resolve(final MethodKey key, final Method method) throws NoSuchMethodException {
        if (!method.trySetAccessible() && !method.canAccess(null)) {
            throw new NoSuchMethodException("inaccessible " + method);
        }
        return canonicalize(METHODS, key, method);
    }
}
