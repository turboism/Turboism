package dev.turboism.ui.appearance.control;

import dev.turboism.core.reflect.ReflectHandles;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link ClassValue}-backed host member cache shared by the native appearance bridges.
 *
 * <p>Every bridge entry point used to resolve its host members per painted cell: {@code Class.forName}
 * and {@code replace('/', '.')} name conversion in {@link NativeDeformerControlRowAppearanceBridge},
 * {@link dev.turboism.core.reflect.MethodHandleCache} key allocation, and
 * {@link java.lang.reflect.Method#invoke} argument handling. This cache resolves each (host class,
 * member) pair exactly once and hands out a receiver-first {@link MethodHandle} already adapted to the
 * shape the bridges call, so a warm paint performs map lookups only.</p>
 *
 * <p>The search rules stay one-for-one with the reflective helpers they replace instead of inventing a
 * dispatch order: {@link #zeroArg} keeps the {@code getMethod} public scope of
 * {@link NativeBridgeReflection#invoke(Object, String)}, {@link #declaredZeroArg} keeps the declared
 * exact-class scope the deformer-tree row source used, {@link #staticOneArg} keeps the verified static
 * panel accessor, {@link #intArg} keeps the single-{@code int} tree call, and {@link #fieldReader}
 * keeps the null-tolerant field read of {@link dev.turboism.core.reflect.ReflectAccess#readField}.</p>
 *
 * <p>Entries live on the host {@link Class} through {@link ClassValue}, so a host loader that goes
 * away takes its entries with it: no timers, no polling threads and no manual eviction. Misses are
 * cached as {@link Optional#empty()}, so an absent, unopenable or shape-mismatched member never
 * repeats a metadata scan, and a member that cannot be adapted fails closed exactly like the
 * reflective path it replaces.</p>
 */
final class NativeBridgeMemberCache {

    /** Receiver-first shape of a zero-argument reference-returning call. */
    private static final MethodType RECEIVER_CALL = MethodType.methodType(Object.class, Object.class);

    /** Receiver-first shape of a single {@code int} argument reference-returning call. */
    private static final MethodType INT_CALL = MethodType.methodType(Object.class, Object.class, int.class);

    private static final AtomicLong MEMBER_LOOKUPS = new AtomicLong();

    private static final AtomicLong COLD_RESOLUTIONS = new AtomicLong();

    private static final ClassValue<TypeCache> TYPES = new ClassValue<>() {
        @Override
        protected TypeCache computeValue(final Class<?> type) {
            return new TypeCache(type);
        }
    };

    private NativeBridgeMemberCache() {}

    /**
     * Returns the cached zero-argument public instance method named {@code name}, adapted to
     * {@code (Object)Object}.
     *
     * @param owner the receiver's class
     * @param name the method name
     * @return the adapted member, or {@link Optional#empty()} when absent, unopenable or unadaptable
     */
    static Optional<MethodHandle> zeroArg(final Class<?> owner, final String name) {
        MEMBER_LOOKUPS.incrementAndGet();
        return TYPES.get(Objects.requireNonNull(owner, "owner")).zeroArg(requireName(name));
    }

    /**
     * Returns the cached zero-argument method declared on the exact {@code owner}, adapted to
     * {@code (Object)Object}.
     *
     * @param owner the receiver's class
     * @param name the method name
     * @return the adapted member, or {@link Optional#empty()} when absent, unopenable or unadaptable
     */
    static Optional<MethodHandle> declaredZeroArg(final Class<?> owner, final String name) {
        MEMBER_LOOKUPS.incrementAndGet();
        return TYPES.get(Objects.requireNonNull(owner, "owner")).declaredZeroArg(requireName(name));
    }

    /**
     * Returns the cached static method named {@code name} whose single parameter is {@code owner},
     * adapted to {@code (Object)Object} so the enclosing panel is the only argument.
     *
     * @param owner the class declaring the static accessor, and its single parameter type
     * @param name the method name
     * @return the adapted member, or {@link Optional#empty()} when absent, unopenable or unadaptable
     */
    static Optional<MethodHandle> staticOneArg(final Class<?> owner, final String name) {
        MEMBER_LOOKUPS.incrementAndGet();
        return TYPES.get(Objects.requireNonNull(owner, "owner")).staticOneArg(requireName(name));
    }

    /**
     * Returns the cached instance method named {@code name} taking one {@code int}, adapted to
     * {@code (Object,int)Object}.
     *
     * @param owner the receiver's class
     * @param name the method name
     * @return the adapted member, or {@link Optional#empty()} when absent, unopenable or unadaptable
     */
    static Optional<MethodHandle> intArg(final Class<?> owner, final String name) {
        MEMBER_LOOKUPS.incrementAndGet();
        return TYPES.get(Objects.requireNonNull(owner, "owner")).intArg(requireName(name));
    }

    /**
     * Returns the cached getter of the instance field named {@code name}, walking {@code owner} and its
     * superclasses, adapted to {@code (Object)Object}.
     *
     * @param owner the receiver's class
     * @param name the field name
     * @return the adapted getter, or {@link Optional#empty()} when absent, unopenable or unadaptable
     */
    static Optional<MethodHandle> fieldReader(final Class<?> owner, final String name) {
        MEMBER_LOOKUPS.incrementAndGet();
        return TYPES.get(Objects.requireNonNull(owner, "owner")).fieldReader(requireName(name));
    }

    /**
     * Returns how many member lookups ran in this JVM, hits included, for fast-path regression tests.
     *
     * @return the number of member lookups requested by the bridges
     */
    static long memberLookupCount() {
        return MEMBER_LOOKUPS.get();
    }

    /**
     * Returns how many cold member resolutions ran in this JVM, for steady-state regression tests.
     *
     * @return the number of metadata scans performed on cache misses
     */
    static long coldResolutionCount() {
        return COLD_RESOLUTIONS.get();
    }

    private static String requireName(final String name) {
        return Objects.requireNonNull(name, "name");
    }

    /** Adapts a resolved handle to the bridge call shape; an unadaptable member is a cached miss. */
    private static Optional<MethodHandle> adapted(final Optional<MethodHandle> handle, final MethodType shape) {
        if (handle.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(handle.orElseThrow().asType(shape));
        } catch (RuntimeException mismatch) {
            return Optional.empty();
        }
    }

    private static final class TypeCache {

        private final Class<?> owner;
        private final ConcurrentHashMap<String, Optional<MethodHandle>> zeroArgMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> declaredZeroArgMembers =
                new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> staticOneArgMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> intArgMembers = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<String, Optional<MethodHandle>> fieldReaders = new ConcurrentHashMap<>();

        private TypeCache(final Class<?> owner) {
            this.owner = owner;
        }

        private Optional<MethodHandle> zeroArg(final String name) {
            return zeroArgMembers.computeIfAbsent(name, member -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return adapted(ReflectHandles.optionalMethod(owner, member), RECEIVER_CALL);
            });
        }

        private Optional<MethodHandle> declaredZeroArg(final String name) {
            return declaredZeroArgMembers.computeIfAbsent(name, member -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return adapted(ReflectHandles.optionalDeclaredMethod(owner, member), RECEIVER_CALL);
            });
        }

        private Optional<MethodHandle> staticOneArg(final String name) {
            return staticOneArgMembers.computeIfAbsent(name, member -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return adapted(ReflectHandles.optionalMethod(owner, member, owner), RECEIVER_CALL);
            });
        }

        private Optional<MethodHandle> intArg(final String name) {
            return intArgMembers.computeIfAbsent(name, member -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return adapted(ReflectHandles.optionalMethod(owner, member, int.class), INT_CALL);
            });
        }

        private Optional<MethodHandle> fieldReader(final String name) {
            return fieldReaders.computeIfAbsent(name, field -> {
                COLD_RESOLUTIONS.incrementAndGet();
                return adapted(ReflectHandles.optionalDeclaredFieldGetterUp(owner, field), RECEIVER_CALL);
            });
        }
    }
}
