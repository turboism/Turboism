package dev.turboism.core.reflect;

import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Function;

/**
 * Shared, GC-friendly reflection metadata caches backed by {@link ClassValue} and weak
 * {@link ClassLoader} maps.
 *
 * <p>Adapters and optimization bridges use these helpers to cache composite host-member binding
 * records per {@link Class} or per {@link ClassLoader} without hand-rolling {@link ClassValue}
 * subclasses or synchronized {@link java.util.WeakHashMap} boilerplate. All entries are reclaimed
 * automatically when their owning class or class loader is unloaded, with no polling threads or
 * timers.</p>
 */
public final class ReflectCaches {

    private ReflectCaches() {}

    /**
     * Creates a {@link ClassValue}-backed per-class cache.
     *
     * @param resolver computes the cached value once per {@link Class}
     * @param <T> the cached value type
     * @return a thread-safe per-class cache
     */
    public static <T> PerClassCache<T> perClass(final Function<Class<?>, T> resolver) {
        Objects.requireNonNull(resolver, "resolver");
        return new PerClassCache<>(resolver);
    }

    /**
     * Creates a weak {@link ClassLoader}-scoped cache holding values through {@link SoftReference}s
     * so cached values that strongly reference classes from the loader never pin the loader against
     * garbage collection.
     *
     * @param resolver computes the cached value for a given {@link ClassLoader}
     * @param <T> the cached value type
     * @return a thread-safe per-class-loader cache
     */
    public static <T> PerClassLoaderCache<T> perClassLoader(final Function<ClassLoader, T> resolver) {
        Objects.requireNonNull(resolver, "resolver");
        return new PerClassLoaderCache<>(resolver);
    }

    /**
     * Functional interface for cache loaders that may throw a checked exception.
     *
     * @param <K> key type
     * @param <V> value type
     * @param <X> checked exception type
     */
    @FunctionalInterface
    public interface ThrowingFunction<K, V, X extends Throwable> {
        /**
         * Computes the value for {@code key}.
         *
         * @param key the lookup key
         * @return the computed value
         * @throws X if computation fails
         */
        V apply(K key) throws X;
    }

    /**
     * Creates a weak {@link ClassLoader}-scoped cache without a default resolver, for callers that
     * supply a per-call loader via {@link PerClassLoaderCache#getOrCompute(ClassLoader, ThrowingFunction)}.
     *
     * @param <T> the cached value type
     * @return a thread-safe per-class-loader cache
     */
    public static <T> PerClassLoaderCache<T> perClassLoader() {
        return new PerClassLoaderCache<>(null);
    }

    /**
     * Thread-safe cache keyed by {@link Class}, backed by {@link ClassValue}.
     *
     * @param <T> the cached value type
     */
    public static final class PerClassCache<T> {

        private final ClassValue<T> values;

        private PerClassCache(final Function<Class<?>, T> resolver) {
            this.values = new ClassValue<>() {
                @Override
                protected T computeValue(final Class<?> type) {
                    return resolver.apply(type);
                }
            };
        }

        /**
         * Returns the cached value for {@code type}, computing it on first access.
         *
         * @param type the target class
         * @return the cached value (may be {@code null} if the resolver returned {@code null})
         */
        public T get(final Class<?> type) {
            return values.get(Objects.requireNonNull(type, "type"));
        }

        /**
         * Removes the cached value for {@code type}, allowing recomputation on next access.
         *
         * @param type the target class
         */
        public void remove(final Class<?> type) {
            values.remove(Objects.requireNonNull(type, "type"));
        }
    }

    /**
     * Thread-safe cache keyed by {@link ClassLoader}, backed by a copy-on-write immutable snapshot
     * of weak-{@link ClassLoader} / soft-value entries so read hits execute lock-free while writes,
     * invalidations, and stale-entry compaction remain serialized.
     *
     * <p>A {@code null} {@link ClassLoader} (bootstrap loader) is supported.</p>
     *
     * @param <T> the cached value type
     */
    public static final class PerClassLoaderCache<T> {

        private static final Entry<?>[] EMPTY_SNAPSHOT = new Entry<?>[0];

        private final Function<ClassLoader, T> resolver;
        private final Object writeLock = new Object();
        private volatile Entry<T>[] snapshot = emptySnapshot();

        private PerClassLoaderCache(final Function<ClassLoader, T> resolver) {
            this.resolver = resolver;
        }

        @SuppressWarnings("unchecked")
        private static <T> Entry<T>[] emptySnapshot() {
            return (Entry<T>[]) EMPTY_SNAPSHOT;
        }

        /**
         * Returns the cached value for {@code loader}, computing it via the configured resolver
         * when absent or cleared.
         *
         * @param loader the class loader key (may be {@code null} for the bootstrap loader)
         * @return the cached value, or {@code null} if the resolver returned {@code null}
         */
        public T get(final ClassLoader loader) {
            final T existing = getOrNull(loader);
            if (existing != null || resolver == null) {
                return existing;
            }
            final T computed = resolver.apply(loader);
            if (computed == null) {
                return null;
            }
            return putIfAbsent(loader, computed);
        }

        /**
         * Returns the cached value for {@code loader} without computing a new entry if absent.
         *
         * @param loader the class loader key (may be {@code null} for the bootstrap loader)
         * @return the cached value, or {@code null} when absent or cleared
         */
        public T getOrNull(final ClassLoader loader) {
            final Entry<T>[] entries = snapshot;
            for (final Entry<T> entry : entries) {
                if (entry.matches(loader)) {
                    return entry.value();
                }
            }
            return null;
        }

        /**
         * Returns the cached value for {@code loader}, computing it with {@code supplier} when
         * absent or cleared.
         *
         * @param loader the class loader key (may be {@code null} for the bootstrap loader)
         * @param supplier computes the value if not yet cached
         * @param <X> checked exception type thrown by {@code supplier}
         * @return the cached or newly computed value, or {@code null} if {@code supplier} returned {@code null}
         * @throws X if {@code supplier} fails
         */
        public <X extends Throwable> T getOrCompute(
                final ClassLoader loader, final ThrowingFunction<ClassLoader, T, X> supplier) throws X {
            Objects.requireNonNull(supplier, "supplier");
            final T existing = getOrNull(loader);
            if (existing != null) {
                return existing;
            }
            final T computed = supplier.apply(loader);
            if (computed == null) {
                return null;
            }
            return putIfAbsent(loader, computed);
        }

        /**
         * Stores {@code value} for {@code loader} if no live entry is currently present.
         *
         * @param loader the class loader key (may be {@code null} for the bootstrap loader)
         * @param value the non-null value to store
         * @return the existing live value if already present, or {@code value} if newly inserted
         */
        public T putIfAbsent(final ClassLoader loader, final T value) {
            Objects.requireNonNull(value, "value");
            synchronized (writeLock) {
                final Entry<T>[] current = snapshot;
                int liveCount = 0;
                for (final Entry<T> entry : current) {
                    if (entry.matches(loader)) {
                        final T existing = entry.value();
                        if (existing != null) {
                            return existing;
                        }
                        continue;
                    }
                    if (entry.isLiveKey() && entry.value() != null) {
                        liveCount++;
                    }
                }
                @SuppressWarnings("unchecked")
                final Entry<T>[] next = (Entry<T>[]) new Entry<?>[liveCount + 1];
                int index = 0;
                for (final Entry<T> entry : current) {
                    if (!entry.matches(loader) && entry.isLiveKey() && entry.value() != null) {
                        next[index++] = entry;
                    }
                }
                next[index] = new Entry<>(loader, value);
                snapshot = index + 1 == next.length ? next : Arrays.copyOf(next, index + 1);
                return value;
            }
        }

        /**
         * Removes any cached entry associated with {@code loader}.
         *
         * @param loader the class loader key to evict
         */
        public void invalidate(final ClassLoader loader) {
            synchronized (writeLock) {
                final Entry<T>[] current = snapshot;
                if (current.length == 0) {
                    return;
                }
                @SuppressWarnings("unchecked")
                final Entry<T>[] next = (Entry<T>[]) new Entry<?>[current.length];
                int index = 0;
                boolean changed = false;
                for (final Entry<T> entry : current) {
                    if (entry.matches(loader) || !entry.isLiveKey() || entry.value() == null) {
                        changed = true;
                        continue;
                    }
                    next[index++] = entry;
                }
                if (!changed) {
                    return;
                }
                snapshot = index == 0 ? emptySnapshot() : Arrays.copyOf(next, index);
            }
        }

        private static final class Entry<T> extends WeakReference<ClassLoader> {
            private final boolean bootstrap;
            private final SoftReference<T> valueRef;

            private Entry(final ClassLoader loader, final T value) {
                super(loader);
                this.bootstrap = loader == null;
                this.valueRef = new SoftReference<>(value);
            }

            private boolean matches(final ClassLoader loader) {
                if (bootstrap) {
                    return loader == null;
                }
                return loader != null && get() == loader;
            }

            private boolean isLiveKey() {
                return bootstrap || get() != null;
            }

            private T value() {
                return valueRef.get();
            }
        }
    }
}
