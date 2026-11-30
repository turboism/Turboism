package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.ByteArrayOutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Replaces quadratic list scans and repeated ArtMesh filtering during MOC3 assembly.
 *
 * <p>Uses object-identity weak keys instead of {@code List.hashCode}/{@code equals} so mutating
 * append-only collections never invalidates the cache or incurs O(N) key hashing per lookup.</p>
 */
public final class MocExportIndexAccelerator {

    private static final int MIN_INDEXED_SIZE = 16;
    private static final int MIN_GUID_INDEXED_SIZE = 8;
    private static final int INITIAL_INDEX_CAPACITY = 64;
    private static final int DEFAULT_MOC_BUFFER_BYTES = 4 * 1024 * 1024;
    private static final int NOT_FOUND = -1;
    private static final String METHOD_GET_ALL_ART_MESHES = "getAllArtMeshes";
    private static final String METHOD_GET_DRAWABLE_SOURCE_SET = "getDrawableSourceSet";
    private static final String METHOD_GET_SOURCES = "getSources";
    private static final String METHOD_GET_GUID = "getGuid";

    private static final ClassValue<MethodHandle> GET_ALL_ART_MESHES_HANDLE =
            new ZeroArgHandleCache(METHOD_GET_ALL_ART_MESHES, List.class);
    private static final ClassValue<MethodHandle> GET_DRAWABLE_SOURCE_SET_HANDLE =
            new ZeroArgObjectHandleCache(METHOD_GET_DRAWABLE_SOURCE_SET);
    private static final ClassValue<MethodHandle> GET_SOURCES_HANDLE =
            new ZeroArgHandleCache(METHOD_GET_SOURCES, List.class);
    private static final ClassValue<MethodHandle> GET_GUID_HANDLE = new ZeroArgObjectHandleCache(METHOD_GET_GUID);

    private static final ThreadLocal<IdentityWeakCache<List<?>, IndexedList>> LIST_INDEX_CACHE =
            ThreadLocal.withInitial(IdentityWeakCache::new);
    private static final ThreadLocal<IdentityWeakCache<Collection<?>, InternedCollection>> INTERN_CACHE =
            ThreadLocal.withInitial(IdentityWeakCache::new);
    private static final ThreadLocal<IdentityWeakCache<Object, CachedArtMeshes>> ART_MESH_CACHE =
            ThreadLocal.withInitial(IdentityWeakCache::new);
    private static final ThreadLocal<IdentityWeakCache<List<?>, IndexedGuidList>> GUID_INDEX_CACHE =
            ThreadLocal.withInitial(IdentityWeakCache::new);
    private static final ThreadLocal<Integer> BUFFER_CAPACITY_DEPTH = ThreadLocal.withInitial(() -> 0);

    private MocExportIndexAccelerator() {}

    /**
     * Marks entry into a MOC3 serialization section so {@code util.c.b} pre-sizes its stream.
     */
    public static void enterMocBufferScope() {
        BUFFER_CAPACITY_DEPTH.set(BUFFER_CAPACITY_DEPTH.get() + 1);
    }

    /**
     * Releases the active MOC3 buffer sizing scope and clears per-thread export lookup caches.
     */
    public static void exitMocBufferScope() {
        final int next = Math.max(0, BUFFER_CAPACITY_DEPTH.get() - 1);
        if (next == 0) {
            BUFFER_CAPACITY_DEPTH.remove();
            LIST_INDEX_CACHE.remove();
            INTERN_CACHE.remove();
            ART_MESH_CACHE.remove();
            GUID_INDEX_CACHE.remove();
        } else {
            BUFFER_CAPACITY_DEPTH.set(next);
        }
    }

    /**
     * Returns the initial capacity for {@code com.live2d.util.c.b}'s backing stream.
     *
     * @return pre-sized capacity when building MOC3 payloads, zero for default sizing outside MOC3
     */
    public static int currentBufferInitialCapacity() {
        return BUFFER_CAPACITY_DEPTH.get() > 0 ? DEFAULT_MOC_BUFFER_BYTES : 0;
    }

    /**
     * Constructs an unsynchronized {@link ByteArrayOutputStream} pre-sized for MOC3 export.
     *
     * @return pre-sized fast output stream during MOC3 build or default-sized fast stream otherwise
     */
    public static ByteArrayOutputStream newByteArrayOutputStream() {
        return MocBinaryWriterSupport.newOutputStream();
    }

    /**
     * Returns cached ArtMeshes for {@code modelSource} while its drawable source list stays intact.
     *
     * <p>Invalidates automatically whenever {@code drawableSourceSet.getSources()} changes
     * reference, size, or endpoint elements during export pre-passes.</p>
     *
     * @param modelSource Cubism {@code CModelSource} instance
     * @return ArtMesh list matching {@code CModelSource.getAllArtMeshes()}
     */
    @SuppressWarnings("unchecked")
    public static List<?> getAllArtMeshes(final Object modelSource) {
        if (modelSource == null) {
            throw new NullPointerException("modelSource");
        }
        final List<?> sources = readDrawableSources(modelSource);
        if (sources == null) {
            return invokeGetAllArtMeshes(modelSource);
        }
        final int sourcesSize = sources.size();
        final Object first = sourcesSize > 0 ? sources.get(0) : null;
        final Object last = sourcesSize > 0 ? sources.get(sourcesSize - 1) : null;
        final IdentityWeakCache<Object, CachedArtMeshes> cache = ART_MESH_CACHE.get();
        final CachedArtMeshes cached = cache.get(modelSource);
        if (cached != null
                && cached.sources == sources
                && cached.sourcesSize == sourcesSize
                && cached.first == first
                && cached.last == last) {
            return cached.artMeshes;
        }
        final List<?> fresh = invokeGetAllArtMeshes(modelSource);
        cache.put(modelSource, new CachedArtMeshes(sources, sourcesSize, first, last, fresh));
        return fresh;
    }

    /**
     * Returns the first index of an ArtMesh whose {@code getGuid()} equals {@code targetGuid}.
     *
     * @param artMeshes ArtMesh list to search
     * @param targetGuid expected drawable GUID or null
     * @return first matching index or {@code -1} if absent
     */
    public static int indexOfArtMeshByGuid(final List<?> artMeshes, final Object targetGuid) {
        return indexOfElementByGuid(artMeshes, targetGuid);
    }

    /**
     * Returns the first index of a deformer whose {@code getGuid()} equals {@code targetGuid}.
     *
     * @param deformers deformer list to search
     * @param targetGuid expected deformer GUID or null
     * @return first matching index or {@code -1} if absent
     */
    public static int indexOfDeformerByGuid(final List<?> deformers, final Object targetGuid) {
        return indexOfElementByGuid(deformers, targetGuid);
    }

    private static int indexOfElementByGuid(final List<?> list, final Object targetGuid) {
        if (list == null) {
            return NOT_FOUND;
        }
        final int size = list.size();
        if (size == 0) {
            return NOT_FOUND;
        }
        if (size < MIN_GUID_INDEXED_SIZE) {
            for (int i = 0; i < size; i++) {
                if (Objects.equals(invokeGetGuid(list.get(i)), targetGuid)) {
                    return i;
                }
            }
            return NOT_FOUND;
        }
        final Object first = list.get(0);
        final Object last = list.get(size - 1);
        final IdentityWeakCache<List<?>, IndexedGuidList> cache = GUID_INDEX_CACHE.get();
        IndexedGuidList indexed = cache.get(list);
        if (indexed == null || indexed.size != size || indexed.first != first || indexed.last != last) {
            indexed = new IndexedGuidList(size, first, last);
            for (int i = 0; i < size; i++) {
                indexed.map.putIfAbsent(invokeGetGuid(list.get(i)), i);
            }
            cache.put(list, indexed);
        }
        final Integer found = indexed.map.get(targetGuid);
        return found != null ? found : NOT_FOUND;
    }

    private static List<?> readDrawableSources(final Object modelSource) {
        final MethodHandle getSet = GET_DRAWABLE_SOURCE_SET_HANDLE.get(modelSource.getClass());
        if (getSet == null) {
            return null;
        }
        try {
            final Object sourceSet = getSet.invoke(modelSource);
            if (sourceSet == null) {
                return null;
            }
            final MethodHandle getSources = GET_SOURCES_HANDLE.get(sourceSet.getClass());
            if (getSources == null) {
                return null;
            }
            return (List<?>) getSources.invoke(sourceSet);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rethrowUnchecked(failure);
            return null;
        }
    }

    private static List<?> invokeGetAllArtMeshes(final Object modelSource) {
        final MethodHandle handle = GET_ALL_ART_MESHES_HANDLE.get(modelSource.getClass());
        if (handle == null) {
            throw new IllegalStateException(
                    "Missing getAllArtMeshes() on " + modelSource.getClass().getName());
        }
        try {
            return (List<?>) handle.invoke(modelSource);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rethrowUnchecked(failure);
            return null;
        }
    }

    private static Object invokeGetGuid(final Object element) {
        if (element == null) {
            return null;
        }
        final MethodHandle handle = GET_GUID_HANDLE.get(element.getClass());
        if (handle == null) {
            throw new IllegalStateException(
                    "Missing getGuid() on " + element.getClass().getName());
        }
        try {
            return handle.invoke(element);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rethrowUnchecked(failure);
            return null;
        }
    }

    private static void rethrowUnchecked(final Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException(failure);
    }

    /**
     * Returns the index of the first occurrence of {@code target} in {@code list}, or {@code -1}.
     *
     * @param list target list to search
     * @param target element to locate by {@code Object.equals}
     * @return first matching index or {@code -1} if absent
     */
    public static int indexOf(final List<?> list, final Object target) {
        if (list == null) {
            return -1;
        }
        final int size = list.size();
        if (size < MIN_INDEXED_SIZE) {
            return list.indexOf(target);
        }
        final IdentityWeakCache<List<?>, IndexedList> cache = LIST_INDEX_CACHE.get();
        IndexedList indexed = cache.get(list);
        if (indexed == null || indexed.indexedCount > size) {
            indexed = new IndexedList(Math.max(INITIAL_INDEX_CAPACITY, size));
            cache.put(list, indexed);
        }
        for (int i = indexed.indexedCount; i < size; i++) {
            indexed.map.putIfAbsent(list.get(i), i);
        }
        indexed.indexedCount = size;
        final Integer found = indexed.map.get(target);
        return found != null ? found : -1;
    }

    /**
     * Returns an equal element already stored in {@code collection}, or appends {@code candidate}.
     *
     * @param <T> element type stored in {@code collection}
     * @param collection backing collection preserving insertion order
     * @param candidate candidate instance to intern
     * @return existing canonical element or newly added {@code candidate}
     */
    @SuppressWarnings("unchecked")
    public static <T> T intern(final Collection<T> collection, final T candidate) {
        if (collection == null) {
            throw new NullPointerException("collection");
        }
        final int size = collection.size();
        if (size < MIN_INDEXED_SIZE && !(collection instanceof List<?>)) {
            for (final T existing : collection) {
                if (existing == null ? candidate == null : existing.equals(candidate)) {
                    return existing;
                }
            }
            collection.add(candidate);
            return candidate;
        }
        if (size < MIN_INDEXED_SIZE) {
            final List<T> asList = (List<T>) collection;
            final int idx = asList.indexOf(candidate);
            if (idx >= 0) {
                return asList.get(idx);
            }
            collection.add(candidate);
            return candidate;
        }
        final IdentityWeakCache<Collection<?>, InternedCollection> cache = INTERN_CACHE.get();
        InternedCollection interned = cache.get(collection);
        if (interned == null || interned.indexedCount != size) {
            if (interned == null || interned.indexedCount > size) {
                interned = new InternedCollection(Math.max(INITIAL_INDEX_CAPACITY, size));
                cache.put(collection, interned);
                for (final Object existing : collection) {
                    interned.map.putIfAbsent(existing, existing);
                }
            } else if (collection instanceof List<?> asList) {
                for (int i = interned.indexedCount; i < size; i++) {
                    final Object existing = asList.get(i);
                    interned.map.putIfAbsent(existing, existing);
                }
            } else {
                interned.map.clear();
                for (final Object existing : collection) {
                    interned.map.putIfAbsent(existing, existing);
                }
            }
            interned.indexedCount = size;
        }
        final Object existing = interned.map.get(candidate);
        if (existing != null || (candidate == null && interned.map.containsKey(null))) {
            return (T) existing;
        }
        collection.add(candidate);
        interned.map.putIfAbsent(candidate, candidate);
        interned.indexedCount = collection.size();
        return candidate;
    }

    private static final class IdentityWeakCache<K, V> {
        private final Map<IdentityKey, V> entries = new HashMap<>();
        private final ReferenceQueue<Object> queue = new ReferenceQueue<>();
        private final ProbeKey probe = new ProbeKey();
        private WeakReference<K> lastKeyRef;
        private V lastValue;

        V get(final K key) {
            if (lastKeyRef != null && lastKeyRef.get() == key) {
                return lastValue;
            }
            probe.target = key;
            probe.hash = System.identityHashCode(key);
            final V found = entries.get(probe);
            probe.target = null;
            if (found != null) {
                lastKeyRef = new WeakReference<>(key);
                lastValue = found;
            }
            return found;
        }

        void put(final K key, final V value) {
            expungeStale();
            final WeakIdentityKey weakKey = new WeakIdentityKey(key, queue);
            entries.put(weakKey, value);
            lastKeyRef = new WeakReference<>(key);
            lastValue = value;
        }

        private void expungeStale() {
            Reference<?> ref;
            while ((ref = queue.poll()) != null) {
                entries.remove(ref);
            }
        }
    }

    private interface IdentityKey {
        Object referent();
    }

    private static final class ProbeKey implements IdentityKey {
        private Object target;
        private int hash;

        @Override
        public Object referent() {
            return target;
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object obj) {
            return obj instanceof IdentityKey other && other.referent() == target;
        }
    }

    private static final class WeakIdentityKey extends WeakReference<Object> implements IdentityKey {
        private final int hash;

        WeakIdentityKey(final Object referent, final ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.hash = System.identityHashCode(referent);
        }

        @Override
        public Object referent() {
            return get();
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof IdentityKey other)) {
                return false;
            }
            final Object mine = get();
            return mine != null && mine == other.referent();
        }
    }

    private static final class IndexedList {
        private final Map<Object, Integer> map;
        private int indexedCount;

        IndexedList(final int expectedSize) {
            this.map = new HashMap<>(expectedSize * 4 / 3 + 1);
        }
    }

    private static final class InternedCollection {
        private final Map<Object, Object> map;
        private int indexedCount;

        InternedCollection(final int expectedSize) {
            this.map = new HashMap<>(expectedSize * 4 / 3 + 1);
        }
    }

    private static final class CachedArtMeshes {
        private final List<?> sources;
        private final int sourcesSize;
        private final Object first;
        private final Object last;
        private final List<?> artMeshes;

        CachedArtMeshes(
                final List<?> sources,
                final int sourcesSize,
                final Object first,
                final Object last,
                final List<?> artMeshes) {
            this.sources = sources;
            this.sourcesSize = sourcesSize;
            this.first = first;
            this.last = last;
            this.artMeshes = artMeshes;
        }
    }

    private static final class IndexedGuidList {
        private final Map<Object, Integer> map;
        private final int size;
        private final Object first;
        private final Object last;

        IndexedGuidList(final int size, final Object first, final Object last) {
            this.map = new HashMap<>(Math.max(INITIAL_INDEX_CAPACITY, size) * 4 / 3 + 1);
            this.size = size;
            this.first = first;
            this.last = last;
        }
    }

    private static final class ZeroArgHandleCache extends ClassValue<MethodHandle> {
        private final String methodName;
        private final Class<?> returnType;

        ZeroArgHandleCache(final String methodName, final Class<?> returnType) {
            this.methodName = methodName;
            this.returnType = returnType;
        }

        @Override
        protected MethodHandle computeValue(final Class<?> type) {
            try {
                final var method = type.getMethod(methodName);
                if (!returnType.isAssignableFrom(method.getReturnType())) {
                    return null;
                }
                return MethodHandles.lookup().unreflect(method).asType(MethodType.methodType(returnType, Object.class));
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }
    }

    private static final class ZeroArgObjectHandleCache extends ClassValue<MethodHandle> {
        private final String methodName;

        ZeroArgObjectHandleCache(final String methodName) {
            this.methodName = methodName;
        }

        @Override
        protected MethodHandle computeValue(final Class<?> type) {
            try {
                final var method = type.getMethod(methodName);
                if (method.getReturnType() == void.class) {
                    return null;
                }
                return MethodHandles.lookup()
                        .unreflect(method)
                        .asType(MethodType.methodType(Object.class, Object.class));
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }
    }
}
