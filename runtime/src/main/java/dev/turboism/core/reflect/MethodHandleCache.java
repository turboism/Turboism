package dev.turboism.core.reflect;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Thread-safe per-signature cache of resolved {@link Method} and {@link Field} handles for hot
 * reflective host paths.
 *
 * <p>Replaces repeated per-call {@code getMethod}/{@code getMethods}/{@code getDeclaredMethod}
 * scans in the host adapter layer (palette filtering, tree appearance bridges, physics/mesh UI
 * injection, screenshot capture). Cache state is attached to each target {@link Class} via
 * {@link ReflectCaches#perClass} ({@link ClassValue}), so a host or plugin class loaded by a
 * distinct class loader gets an isolated cache that is automatically reclaimed by garbage
 * collection when the class and its class loader unload, with no timers or polling threads.</p>
 *
 * <p>Steady-state cache hits avoid temporary key and parameter-list allocations: zero-argument
 * method and field lookups probe per-class {@link ConcurrentHashMap} tables directly by member
 * name, multi-argument lookups scan a compact copy-on-write {@code SignatureBucket}, and
 * arity-based lookups scan a compact copy-on-write {@code ArityBucket}. When a lookup on a
 * long-lived class references a parameter type from a different non-bootstrap {@link ClassLoader},
 * that parameter type is held via {@link WeakReference} so the lookup never pins the foreign
 * class loader.</p>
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

    private static final Class<?>[] EMPTY_PARAMS = new Class<?>[0];

    private static final ReflectCaches.PerClassCache<ClassCache> CACHE =
            ReflectCaches.perClass(ignored -> new ClassCache());

    private MethodHandleCache() {}

    /**
     * Per-class lookup tables attached via {@link ClassValue}.
     *
     * <p>Zero-argument and field lookups map directly from member name to either the resolved
     * member or its canonical permanent-miss exception. Multi-argument and arity lookups map from
     * member name to compact lock-free-read copy-on-write buckets.</p>
     */
    private static final class ClassCache {
        private final ConcurrentHashMap<String, Object> publicZeroArg = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Object> declaredZeroArg = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Object> declaredUpZeroArg = new ConcurrentHashMap<>();

        private final ConcurrentHashMap<String, SignatureBucket> publicBySignature = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, SignatureBucket> declaredBySignature = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, SignatureBucket> declaredUpBySignature = new ConcurrentHashMap<>();

        private final ConcurrentHashMap<String, ArityBucket> declaredByArity = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, OverloadBucket> publicOverloads = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, OverloadBucket> declaredOverloads = new ConcurrentHashMap<>();

        private final ConcurrentHashMap<String, Object> declaredFields = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Object> declaredFieldsUp = new ConcurrentHashMap<>();
    }

    /**
     * Compact copy-on-write bucket for multi-argument method signatures sharing the same owner class,
     * lookup kind, and method name.
     */
    private static final class SignatureBucket {
        private static final SignatureEntry[] EMPTY = new SignatureEntry[0];
        private volatile SignatureEntry[] entries = EMPTY;

        Object get(final Class<?>[] parameterTypes) {
            final SignatureEntry[] snapshot = entries;
            for (int i = 0; i < snapshot.length; i++) {
                final SignatureEntry entry = snapshot[i];
                if (entry.matches(parameterTypes)) {
                    return entry.result;
                }
            }
            return null;
        }

        synchronized Object putIfAbsent(
                final ClassLoader ownerLoader, final Class<?>[] parameterTypes, final Object result) {
            final SignatureEntry[] current = entries;
            int liveCount = 0;
            for (int i = 0; i < current.length; i++) {
                final SignatureEntry entry = current[i];
                if (entry.matches(parameterTypes)) {
                    return entry.result;
                }
                if (!entry.isStale()) {
                    liveCount++;
                }
            }
            final SignatureEntry[] next = new SignatureEntry[liveCount + 1];
            int idx = 0;
            for (int i = 0; i < current.length; i++) {
                final SignatureEntry entry = current[i];
                if (!entry.isStale()) {
                    next[idx++] = entry;
                }
            }
            next[idx] = SignatureEntry.create(ownerLoader, parameterTypes, result);
            entries = next;
            return result;
        }
    }

    /**
     * Immutable signature entry storing cloned parameter types and their canonical lookup outcome.
     *
     * <p>When all parameter types belong to the bootstrap loader or the owner's own loader, the
     * cloned {@link Class} array is stored directly for fast {@link Arrays#equals} matching. When
     * any parameter type comes from a foreign non-bootstrap loader, foreign elements are wrapped in
     * {@link WeakReference}s so the owning class's {@link ClassValue} never pins a transient loader.</p>
     */
    private static final class SignatureEntry {
        private final Class<?>[] strongTypes;
        private final Object[] mixedTypes;
        private final Object result;

        private SignatureEntry(final Class<?>[] strongTypes, final Object[] mixedTypes, final Object result) {
            this.strongTypes = strongTypes;
            this.mixedTypes = mixedTypes;
            this.result = result;
        }

        static SignatureEntry create(
                final ClassLoader ownerLoader, final Class<?>[] parameterTypes, final Object result) {
            boolean hasForeignLoader = false;
            for (int i = 0; i < parameterTypes.length; i++) {
                final Class<?> param = parameterTypes[i];
                if (param != null) {
                    final ClassLoader paramLoader = param.getClassLoader();
                    if (paramLoader != null && paramLoader != ownerLoader) {
                        hasForeignLoader = true;
                        break;
                    }
                }
            }
            if (!hasForeignLoader) {
                return new SignatureEntry(parameterTypes.clone(), null, result);
            }
            final Object[] mixed = new Object[parameterTypes.length];
            for (int i = 0; i < parameterTypes.length; i++) {
                final Class<?> param = parameterTypes[i];
                if (param == null) {
                    mixed[i] = null;
                } else {
                    final ClassLoader paramLoader = param.getClassLoader();
                    mixed[i] = (paramLoader != null && paramLoader != ownerLoader) ? new WeakReference<>(param) : param;
                }
            }
            return new SignatureEntry(null, mixed, result);
        }

        boolean matches(final Class<?>[] parameterTypes) {
            if (strongTypes != null) {
                return Arrays.equals(strongTypes, parameterTypes);
            }
            if (mixedTypes.length != parameterTypes.length) {
                return false;
            }
            for (int i = 0; i < mixedTypes.length; i++) {
                final Object expected = mixedTypes[i];
                final Class<?> actual = parameterTypes[i];
                if (expected instanceof WeakReference<?> ref) {
                    final Object referent = ref.get();
                    if (referent == null || referent != actual) {
                        return false;
                    }
                } else if (expected != actual) {
                    return false;
                }
            }
            return true;
        }

        boolean isStale() {
            if (mixedTypes == null) {
                return false;
            }
            for (int i = 0; i < mixedTypes.length; i++) {
                if (mixedTypes[i] instanceof WeakReference<?> ref && ref.get() == null) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Compact copy-on-write bucket keyed by {@code int} parameter arity, avoiding {@link Integer}
     * boxing for arbitrary arities while keeping read hits lock-free and allocation-free.
     */
    private static final class ArityBucket {
        private static final ArityEntry[] EMPTY = new ArityEntry[0];
        private volatile ArityEntry[] entries = EMPTY;

        Object get(final int arity) {
            final ArityEntry[] snapshot = entries;
            for (int i = 0; i < snapshot.length; i++) {
                final ArityEntry entry = snapshot[i];
                if (entry.arity == arity) {
                    return entry.value;
                }
            }
            return null;
        }

        synchronized Object putIfAbsent(final int arity, final Object value) {
            final ArityEntry[] current = entries;
            for (int i = 0; i < current.length; i++) {
                final ArityEntry entry = current[i];
                if (entry.arity == arity) {
                    return entry.value;
                }
            }
            final ArityEntry[] next = Arrays.copyOf(current, current.length + 1);
            next[current.length] = new ArityEntry(arity, value);
            entries = next;
            return value;
        }
    }

    private static final class ArityEntry {
        private final int arity;
        private final Object value;

        private ArityEntry(final int arity, final Object value) {
            this.arity = arity;
            this.value = value;
        }
    }

    /**
     * Compact copy-on-write bucket keyed by {@code int} parameter arity for immutable overload
     * lists, avoiding {@link Integer} boxing and unchecked casts.
     */
    private static final class OverloadBucket {
        private static final OverloadEntry[] EMPTY = new OverloadEntry[0];
        private volatile OverloadEntry[] entries = EMPTY;

        List<Method> get(final int arity) {
            final OverloadEntry[] snapshot = entries;
            for (int i = 0; i < snapshot.length; i++) {
                final OverloadEntry entry = snapshot[i];
                if (entry.arity == arity) {
                    return entry.methods;
                }
            }
            return null;
        }

        synchronized List<Method> putIfAbsent(final int arity, final List<Method> methods) {
            final OverloadEntry[] current = entries;
            for (int i = 0; i < current.length; i++) {
                final OverloadEntry entry = current[i];
                if (entry.arity == arity) {
                    return entry.methods;
                }
            }
            final OverloadEntry[] next = Arrays.copyOf(current, current.length + 1);
            next[current.length] = new OverloadEntry(arity, methods);
            entries = next;
            return methods;
        }
    }

    private static final class OverloadEntry {
        private final int arity;
        private final List<Method> methods;

        private OverloadEntry(final int arity, final List<Method> methods) {
            this.arity = arity;
            this.methods = methods;
        }
    }

    /**
     * Publishes a resolved value once, so every concurrent resolver observes the same canonical
     * instance instead of the copy it produced itself.
     */
    private static Object canonicalize(
            final ConcurrentMap<String, Object> cache, final String name, final Object value) {
        final Object existing = cache.putIfAbsent(name, value);
        return existing == null ? value : existing;
    }

    private static Method unwrapMethod(final Object cached) throws NoSuchMethodException {
        if (cached instanceof Method method) {
            return method;
        }
        throw (NoSuchMethodException) cached;
    }

    private static Field unwrapField(final Object cached) throws NoSuchFieldException {
        if (cached instanceof Field field) {
            return field;
        }
        throw (NoSuchFieldException) cached;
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

    private static Method ensureAccessible(final Method method) throws NoSuchMethodException {
        if (!method.trySetAccessible() && !method.canAccess(null)) {
            throw new NoSuchMethodException("inaccessible " + method);
        }
        return method;
    }

    private static Object resolvePublic(final Class<?> type, final String name, final Class<?>[] parameterTypes) {
        try {
            return type.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException failure) {
            return failure;
        }
    }

    private static Object resolveDeclared(final Class<?> type, final String name, final Class<?>[] parameterTypes) {
        try {
            return ensureAccessible(type.getDeclaredMethod(name, parameterTypes));
        } catch (NoSuchMethodException failure) {
            return failure;
        }
    }

    private static Object resolveDeclaredUp(final Class<?> type, final String name, final Class<?>[] parameterTypes) {
        try {
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                final Method declared = declaredMethodOrNull(current, name, parameterTypes);
                if (declared != null) {
                    return ensureAccessible(declared);
                }
            }
        } catch (NoSuchMethodException inaccessible) {
            return inaccessible;
        }
        return new NoSuchMethodException(type.getName() + "#" + name);
    }

    private static Method lookupZeroArg(
            final ConcurrentHashMap<String, Object> table, final String name, final Object resolved)
            throws NoSuchMethodException {
        return unwrapMethod(canonicalize(table, name, resolved));
    }

    private static Method lookupBySignature(
            final ConcurrentHashMap<String, SignatureBucket> table,
            final Class<?> type,
            final String name,
            final Class<?>[] parameterTypes,
            final Object resolved)
            throws NoSuchMethodException {
        final SignatureBucket bucket = table.computeIfAbsent(name, ignored -> new SignatureBucket());
        return unwrapMethod(bucket.putIfAbsent(type.getClassLoader(), parameterTypes, resolved));
    }

    /**
     * Zero-argument public method lookup (inherited methods included), equivalent to
     * {@link Class#getMethod(String, Class[])} with no parameters.
     *
     * @param type the target class
     * @param name the exact method name
     * @return the cached public {@link Method}
     * @throws NoSuchMethodException when no zero-argument public method matches
     */
    public static Method method(final Class<?> type, final String name) throws NoSuchMethodException {
        final ConcurrentHashMap<String, Object> table = CACHE.get(type).publicZeroArg;
        final Object cached = table.get(name);
        if (cached != null) {
            return unwrapMethod(cached);
        }
        return lookupZeroArg(table, name, resolvePublic(type, name, EMPTY_PARAMS));
    }

    /**
     * Public method lookup (inherited methods included), equivalent to {@link Class#getMethod}.
     *
     * @param type the target class
     * @param name the exact method name
     * @param parameterTypes the exact parameter types
     * @return the cached public {@link Method}
     * @throws NoSuchMethodException when no public method matches
     */
    public static Method method(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        if (parameterTypes.length == 0) {
            return method(type, name);
        }
        final ConcurrentHashMap<String, SignatureBucket> table = CACHE.get(type).publicBySignature;
        final SignatureBucket bucket = table.get(name);
        if (bucket != null) {
            final Object cached = bucket.get(parameterTypes);
            if (cached != null) {
                return unwrapMethod(cached);
            }
        }
        return lookupBySignature(table, type, name, parameterTypes, resolvePublic(type, name, parameterTypes));
    }

    /**
     * Zero-argument declared method lookup on the exact class only, equivalent to
     * {@link Class#getDeclaredMethod(String, Class[])} with no parameters and the non-public
     * access policy applied (see class javadoc).
     *
     * @param type the declaring class
     * @param name the exact method name
     * @return the cached declared {@link Method}
     * @throws NoSuchMethodException when the class has no such declared method or it cannot be accessed
     */
    public static Method declared(final Class<?> type, final String name) throws NoSuchMethodException {
        final ConcurrentHashMap<String, Object> table = CACHE.get(type).declaredZeroArg;
        final Object cached = table.get(name);
        if (cached != null) {
            return unwrapMethod(cached);
        }
        return lookupZeroArg(table, name, resolveDeclared(type, name, EMPTY_PARAMS));
    }

    /**
     * Declared method lookup on the exact class only, equivalent to {@link Class#getDeclaredMethod},
     * with the non-public access policy applied (see class javadoc).
     *
     * @param type the declaring class
     * @param name the exact method name
     * @param parameterTypes the exact parameter types
     * @return the cached declared {@link Method}
     * @throws NoSuchMethodException when the class has no such declared method or it cannot be accessed
     */
    public static Method declared(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        if (parameterTypes.length == 0) {
            return declared(type, name);
        }
        final ConcurrentHashMap<String, SignatureBucket> table = CACHE.get(type).declaredBySignature;
        final SignatureBucket bucket = table.get(name);
        if (bucket != null) {
            final Object cached = bucket.get(parameterTypes);
            if (cached != null) {
                return unwrapMethod(cached);
            }
        }
        return lookupBySignature(table, type, name, parameterTypes, resolveDeclared(type, name, parameterTypes));
    }

    /**
     * Zero-argument declared lookup walking the class hierarchy (exact class first, then
     * superclasses), equivalent to the legacy {@code getDeclaredMethod} loop with no parameters
     * and the access policy applied.
     *
     * @param type the starting class
     * @param name the exact method name
     * @return the cached declared {@link Method}
     * @throws NoSuchMethodException when no class in the hierarchy declares the method or it cannot be accessed
     */
    public static Method declaredUp(final Class<?> type, final String name) throws NoSuchMethodException {
        final ConcurrentHashMap<String, Object> table = CACHE.get(type).declaredUpZeroArg;
        final Object cached = table.get(name);
        if (cached != null) {
            return unwrapMethod(cached);
        }
        return lookupZeroArg(table, name, resolveDeclaredUp(type, name, EMPTY_PARAMS));
    }

    /**
     * Declared lookup walking the class hierarchy (exact class first, then superclasses),
     * equivalent to the legacy {@code getDeclaredMethod} loop, with the access policy applied.
     *
     * @param type the starting class
     * @param name the exact method name
     * @param parameterTypes the exact parameter types
     * @return the cached declared {@link Method}
     * @throws NoSuchMethodException when no class in the hierarchy declares the method or it cannot be accessed
     */
    public static Method declaredUp(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        if (parameterTypes.length == 0) {
            return declaredUp(type, name);
        }
        final ConcurrentHashMap<String, SignatureBucket> table = CACHE.get(type).declaredUpBySignature;
        final SignatureBucket bucket = table.get(name);
        if (bucket != null) {
            final Object cached = bucket.get(parameterTypes);
            if (cached != null) {
                return unwrapMethod(cached);
            }
        }
        return lookupBySignature(table, type, name, parameterTypes, resolveDeclaredUp(type, name, parameterTypes));
    }

    /**
     * Declared lookup walking the class hierarchy and returning the first method matching
     * {@code name} and {@code arity} (parameter types are not known at the call site), with the
     * access policy applied.
     *
     * @param type the starting class
     * @param name the exact method name
     * @param arity the required parameter count
     * @return the cached declared {@link Method}
     * @throws NoSuchMethodException when no class in the hierarchy declares a matching method
     */
    public static Method declaredByArity(final Class<?> type, final String name, final int arity)
            throws NoSuchMethodException {
        final ConcurrentHashMap<String, ArityBucket> table = CACHE.get(type).declaredByArity;
        final ArityBucket existingBucket = table.get(name);
        if (existingBucket != null) {
            final Object cached = existingBucket.get(arity);
            if (cached != null) {
                return unwrapMethod(cached);
            }
        }
        Object resolved = null;
        try {
            outer:
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                for (Method candidate : current.getDeclaredMethods()) {
                    if (candidate.getName().equals(name) && candidate.getParameterCount() == arity) {
                        resolved = ensureAccessible(candidate);
                        break outer;
                    }
                }
            }
        } catch (NoSuchMethodException failure) {
            resolved = failure;
        }
        if (resolved == null) {
            resolved = new NoSuchMethodException(type.getName() + "#" + name);
        }
        final ArityBucket bucket = table.computeIfAbsent(name, ignored -> new ArityBucket());
        return unwrapMethod(bucket.putIfAbsent(arity, resolved));
    }

    /**
     * Cached list of all public methods (inherited included) matching {@code name} and {@code arity},
     * equivalent to the legacy {@code getMethods()} scan. The returned list is immutable and the
     * iteration order is the one observed at first resolution (callers that previously relied on the
     * unspecified {@code getMethods()} order keep working; the try-next-overload pattern is preserved).
     *
     * @param type the target class
     * @param name the exact method name
     * @param arity the required parameter count
     * @return immutable list of matching public methods
     */
    public static List<Method> overloads(final Class<?> type, final String name, final int arity) {
        final ConcurrentHashMap<String, OverloadBucket> table = CACHE.get(type).publicOverloads;
        final OverloadBucket existingBucket = table.get(name);
        if (existingBucket != null) {
            final List<Method> cached = existingBucket.get(arity);
            if (cached != null) {
                return cached;
            }
        }
        final List<Method> resolved = new ArrayList<>();
        for (Method candidate : type.getMethods()) {
            if (candidate.getName().equals(name) && candidate.getParameterCount() == arity) {
                resolved.add(candidate);
            }
        }
        final List<Method> stored = List.copyOf(resolved);
        final OverloadBucket bucket = table.computeIfAbsent(name, ignored -> new OverloadBucket());
        return bucket.putIfAbsent(arity, stored);
    }

    /**
     * Cached list of every declared method matching {@code name} and {@code arity} across the
     * class hierarchy (exact class first, then superclasses), equivalent to the legacy
     * {@code getDeclaredMethods()} walk. The returned list is immutable; empty when nothing
     * matches. No access policy is applied at resolution time — callers keep their existing
     * {@code setAccessible}/{@code canAccess} handling, whose effect persists on the shared
     * {@link Method} instances.
     *
     * @param type the starting class
     * @param name the exact method name
     * @param arity the required parameter count
     * @return immutable list of matching declared methods
     */
    public static List<Method> declaredOverloads(final Class<?> type, final String name, final int arity) {
        final ConcurrentHashMap<String, OverloadBucket> table = CACHE.get(type).declaredOverloads;
        final OverloadBucket existingBucket = table.get(name);
        if (existingBucket != null) {
            final List<Method> cached = existingBucket.get(arity);
            if (cached != null) {
                return cached;
            }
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
        final OverloadBucket bucket = table.computeIfAbsent(name, ignored -> new OverloadBucket());
        return bucket.putIfAbsent(arity, stored);
    }

    /**
     * Declared field lookup on the exact class only, equivalent to {@link Class#getDeclaredField}.
     *
     * <p>Unlike the method lookups no access policy is applied at resolution time: callers keep
     * their existing {@code canAccess}/{@code trySetAccessible} handling, whose effect persists on
     * the shared {@link Field}. Permanent misses are cached per the class-level policy.</p>
     *
     * @param type the declaring class
     * @param name the exact field name
     * @return the cached declared {@link Field}
     * @throws NoSuchFieldException when the class declares no such field
     */
    public static Field declaredField(final Class<?> type, final String name) throws NoSuchFieldException {
        final ConcurrentHashMap<String, Object> table = CACHE.get(type).declaredFields;
        final Object cached = table.get(name);
        if (cached != null) {
            return unwrapField(cached);
        }
        final Object resolved;
        try {
            resolved = type.getDeclaredField(name);
        } catch (NoSuchFieldException failure) {
            return unwrapField(canonicalize(table, name, failure));
        }
        return unwrapField(canonicalize(table, name, resolved));
    }

    /**
     * Declared field lookup walking the class hierarchy (exact class first, then superclasses),
     * equivalent to the legacy {@code getDeclaredField} loop.
     *
     * <p>Same access policy as {@link #declaredField}: none at resolution time — callers keep
     * their existing {@code canAccess}/{@code trySetAccessible} handling, whose effect persists on
     * the shared {@link Field}. Permanent misses are cached per the class-level policy.</p>
     *
     * @param type the starting class
     * @param name the exact field name
     * @return the cached declared {@link Field}
     * @throws NoSuchFieldException when no class in the hierarchy declares the field
     */
    public static Field declaredFieldUp(final Class<?> type, final String name) throws NoSuchFieldException {
        final ConcurrentHashMap<String, Object> table = CACHE.get(type).declaredFieldsUp;
        final Object cached = table.get(name);
        if (cached != null) {
            return unwrapField(cached);
        }
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            final Field declared = declaredFieldOrNull(current, name);
            if (declared != null) {
                return unwrapField(canonicalize(table, name, declared));
            }
        }
        return unwrapField(canonicalize(table, name, new NoSuchFieldException(type.getName() + "#" + name)));
    }
}
