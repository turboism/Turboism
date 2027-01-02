package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.adapter.cubism.weaving.WeakIdentityMap;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.io.ByteArrayOutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.SoftReference;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Replaces quadratic list scans and repeated ArtMesh filtering during MOC3 assembly.
 *
 * <p>Uses object-identity weak keys instead of {@code List.hashCode}/{@code equals} so mutating
 * append-only collections never invalidates the cache or incurs O(N) key hashing per lookup.
 * All per-thread lookup caches are gated on an active export cache scope and fail closed outside
 * a scope so worker and UI threads retain zero cached state.</p>
 */
public final class MocExportIndexAccelerator {

    private static final int MIN_INDEXED_SIZE = 16;
    private static final int MIN_GUID_INDEXED_SIZE = 8;
    private static final int INITIAL_INDEX_CAPACITY = 64;
    private static final int DEFAULT_MOC_BUFFER_BYTES = 4 * 1024 * 1024;
    private static final int NOT_FOUND = -1;
    private static final long FINGERPRINT_SEED = 0x9E3779B97F4A7C15L;
    private static final long FINGERPRINT_MULTIPLIER = 0xBF58476D1CE4E5B9L;
    private static final String TABLE = "export-support";
    private static final String BINDING_GET_ALL_ART_MESHES = "modelSource.getAllArtMeshes";
    private static final String BINDING_GET_DRAWABLE_SOURCE_SET = "modelSource.getDrawableSourceSet";
    private static final String BINDING_GET_SOURCES = "drawableSourceSet.getSources";
    private static final String BINDING_GET_GUID = "controllableSource.getGuid";

    private static final ReflectCaches.PerClassCache<MethodHandle> GET_ALL_ART_MESHES_HANDLE =
            zeroArgHandleCache(BINDING_GET_ALL_ART_MESHES, List.class);
    private static final ReflectCaches.PerClassCache<MethodHandle> GET_DRAWABLE_SOURCE_SET_HANDLE =
            zeroArgObjectHandleCache(BINDING_GET_DRAWABLE_SOURCE_SET);
    private static final ReflectCaches.PerClassCache<MethodHandle> GET_SOURCES_HANDLE =
            zeroArgHandleCache(BINDING_GET_SOURCES, List.class);
    private static final ReflectCaches.PerClassCache<MethodHandle> GET_GUID_HANDLE =
            zeroArgObjectHandleCache(BINDING_GET_GUID);

    private static final ThreadLocal<ExportCacheScopeState> CACHE_SCOPE = new ThreadLocal<>();

    private MocExportIndexAccelerator() {}

    /**
     * Marks entry into a scoped export or cloner lookup section so per-thread caches clear on exit.
     */
    public static void enterExportCacheScope() {
        enterScopeState();
    }

    /**
     * Releases the active export cache scope and clears per-thread lookup caches when depth reaches zero.
     */
    public static void exitExportCacheScope() {
        final ExportCacheScopeState state = CACHE_SCOPE.get();
        if (state == null) {
            CACHE_SCOPE.remove();
            return;
        }
        exitScopeState(state);
    }

    /**
     * Marks entry into a MOC3 serialization section so {@code util.c.b} pre-sizes its stream.
     */
    public static void enterMocBufferScope() {
        final ExportCacheScopeState state = enterScopeState();
        state.bufferCapacityDepth++;
    }

    /**
     * Releases the active MOC3 buffer sizing scope and clears per-thread export lookup caches.
     */
    public static void exitMocBufferScope() {
        final ExportCacheScopeState state = CACHE_SCOPE.get();
        if (state == null) {
            CACHE_SCOPE.remove();
            return;
        }
        if (state.bufferCapacityDepth > 0) {
            state.bufferCapacityDepth--;
        }
        exitScopeState(state);
    }

    static boolean hasActiveExportCacheScope() {
        return CACHE_SCOPE.get() != null;
    }

    private static ExportCacheScopeState enterScopeState() {
        ExportCacheScopeState state = CACHE_SCOPE.get();
        if (state == null) {
            state = new ExportCacheScopeState();
            CACHE_SCOPE.set(state);
        }
        state.scopeDepth++;
        return state;
    }

    private static void exitScopeState(final ExportCacheScopeState state) {
        final int next = Math.max(0, state.scopeDepth - 1);
        if (next == 0) {
            CACHE_SCOPE.remove();
        } else {
            state.scopeDepth = next;
        }
    }

    /**
     * Returns the initial capacity for {@code com.live2d.util.c.b}'s backing stream.
     *
     * @return pre-sized capacity when building MOC3 payloads, zero for default sizing outside MOC3
     */
    public static int currentBufferInitialCapacity() {
        final ExportCacheScopeState state = CACHE_SCOPE.get();
        return state != null && state.bufferCapacityDepth > 0 ? DEFAULT_MOC_BUFFER_BYTES : 0;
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
     * <p>When {@code drawableSourceSet.getSources()} implements {@link MutationEpochTracked} and
     * remains tracked, validates cache hits in {@code O(1)} time via reference identity, size, and
     * mutation epoch. For untracked {@link List} instances (or lists whose {@code subList} view
     * escaped), fails closed to endpoint and full identity-fingerprint validation. Executes uncached
     * when no export cache scope is active on the current thread.</p>
     *
     * @param modelSource Cubism {@code CModelSource} instance
     * @return ArtMesh list matching {@code CModelSource.getAllArtMeshes()}
     */
    // Verified host modelSource accessor returns List<?> of ArtMesh instances.
    @SuppressWarnings("unchecked")
    public static List<?> getAllArtMeshes(final Object modelSource) {
        if (modelSource == null) {
            throw new NullPointerException("modelSource");
        }
        final ExportCacheScopeState scope = CACHE_SCOPE.get();
        if (scope == null) {
            return invokeGetAllArtMeshes(modelSource);
        }
        final List<?> sources = readDrawableSources(modelSource);
        if (sources == null) {
            return invokeGetAllArtMeshes(modelSource);
        }
        final int sourcesSize = sources.size();
        final WeakIdentityMap<Object, SoftReference<CachedArtMeshes>> cache = scope.artMeshCache();
        final SoftReference<CachedArtMeshes> cachedRef = cache.get(modelSource);
        final CachedArtMeshes cached = cachedRef != null ? cachedRef.get() : null;

        if (sources instanceof MutationEpochTracked tracked && tracked.turboism$isMutationEpochTracked()) {
            final int currentEpoch = tracked.turboism$mutationEpoch();
            if (cached != null
                    && cached.epochTracked
                    && cached.sources == sources
                    && cached.sourcesSize == sourcesSize
                    && cached.mutationEpoch == currentEpoch) {
                return cached.artMeshes;
            }
            final List<?> fresh = invokeGetAllArtMeshes(modelSource);
            cache.put(
                    modelSource,
                    new SoftReference<>(CachedArtMeshes.forEpochTracked(sources, sourcesSize, currentEpoch, fresh)));
            return fresh;
        }

        final Object first = sourcesSize > 0 ? sources.get(0) : null;
        final Object last = sourcesSize > 0 ? sources.get(sourcesSize - 1) : null;
        if (cached != null
                && !cached.epochTracked
                && cached.sources == sources
                && cached.sourcesSize == sourcesSize
                && cached.first == first
                && cached.last == last) {
            final long fingerprint = computeIdentityFingerprint(sources, sourcesSize);
            if (cached.sourcesFingerprint == fingerprint) {
                return cached.artMeshes;
            }
            final List<?> fresh = invokeGetAllArtMeshes(modelSource);
            cache.put(
                    modelSource,
                    new SoftReference<>(
                            CachedArtMeshes.forFingerprinted(sources, sourcesSize, first, last, fingerprint, fresh)));
            return fresh;
        }
        final long fingerprint = computeIdentityFingerprint(sources, sourcesSize);
        final List<?> fresh = invokeGetAllArtMeshes(modelSource);
        cache.put(
                modelSource,
                new SoftReference<>(
                        CachedArtMeshes.forFingerprinted(sources, sourcesSize, first, last, fingerprint, fresh)));
        return fresh;
    }

    private static long computeIdentityFingerprint(final List<?> sources, final int size) {
        long hash = FINGERPRINT_SEED ^ size;
        if (sources instanceof RandomAccess) {
            for (int i = 0; i < size; i++) {
                final int id = System.identityHashCode(sources.get(i));
                hash = Long.rotateLeft(hash, 13) * FINGERPRINT_MULTIPLIER ^ (id & 0xFFFFFFFFL);
            }
        } else {
            for (final Object element : sources) {
                final int id = System.identityHashCode(element);
                hash = Long.rotateLeft(hash, 13) * FINGERPRINT_MULTIPLIER ^ (id & 0xFFFFFFFFL);
            }
        }
        return hash;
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
        final ExportCacheScopeState scope = CACHE_SCOPE.get();
        if (scope == null || size < MIN_GUID_INDEXED_SIZE || !(list instanceof RandomAccess)) {
            for (int i = 0; i < size; i++) {
                if (Objects.equals(invokeGetGuid(list.get(i)), targetGuid)) {
                    return i;
                }
            }
            return NOT_FOUND;
        }
        final Object first = list.get(0);
        final Object quarter = list.get(size >>> 2);
        final Object middle = list.get(size >>> 1);
        final Object threeQuarter = list.get((size * 3) >>> 2);
        final Object last = list.get(size - 1);
        final WeakIdentityMap<List<?>, IndexedGuidList> cache = scope.guidIndexCache();
        IndexedGuidList indexed = cache.get(list);
        if (indexed == null
                || indexed.size != size
                || indexed.first != first
                || indexed.quarter != quarter
                || indexed.middle != middle
                || indexed.threeQuarter != threeQuarter
                || indexed.last != last) {
            indexed = rebuildIndexedGuidList(list, size, first, quarter, middle, threeQuarter, last, cache);
        }
        Integer found = indexed.map.get(targetGuid);
        if (found != null) {
            if (found < size && Objects.equals(invokeGetGuid(list.get(found)), targetGuid)) {
                return found;
            }
            indexed = rebuildIndexedGuidList(list, size, first, quarter, middle, threeQuarter, last, cache);
            found = indexed.map.get(targetGuid);
        }
        return found != null ? found : NOT_FOUND;
    }

    private static IndexedGuidList rebuildIndexedGuidList(
            final List<?> list,
            final int size,
            final Object first,
            final Object quarter,
            final Object middle,
            final Object threeQuarter,
            final Object last,
            final WeakIdentityMap<List<?>, IndexedGuidList> cache) {
        final IndexedGuidList indexed = new IndexedGuidList(size, first, quarter, middle, threeQuarter, last);
        for (int i = 0; i < size; i++) {
            indexed.map.putIfAbsent(invokeGetGuid(list.get(i)), i);
        }
        cache.put(list, indexed);
        return indexed;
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
            return NOT_FOUND;
        }
        final int size = list.size();
        final ExportCacheScopeState scope = CACHE_SCOPE.get();
        if (scope == null || size < MIN_INDEXED_SIZE || !(list instanceof RandomAccess)) {
            return list.indexOf(target);
        }
        final Object first = list.get(0);
        final WeakIdentityMap<List<?>, IndexedList> cache = scope.listIndexCache();
        IndexedList indexed = cache.get(list);
        if (indexed == null || indexed.indexedCount > size || !indexed.matchesProbes(list, first)) {
            indexed = rebuildIndexedList(list, size, first, cache);
        } else if (indexed.indexedCount < size) {
            for (int i = indexed.indexedCount; i < size; i++) {
                indexed.map.putIfAbsent(list.get(i), i);
            }
            indexed.updateProbes(list, size, first);
        }
        Integer found = indexed.map.get(target);
        if (found != null) {
            if (found < size && Objects.equals(list.get(found), target)) {
                return found;
            }
            indexed = rebuildIndexedList(list, size, first, cache);
            found = indexed.map.get(target);
        }
        return found != null ? found : NOT_FOUND;
    }

    private static IndexedList rebuildIndexedList(
            final List<?> list, final int size, final Object first, final WeakIdentityMap<List<?>, IndexedList> cache) {
        final IndexedList indexed = new IndexedList(Math.max(INITIAL_INDEX_CAPACITY, size));
        for (int i = 0; i < size; i++) {
            indexed.map.putIfAbsent(list.get(i), i);
        }
        indexed.updateProbes(list, size, first);
        cache.put(list, indexed);
        return indexed;
    }

    /**
     * Returns an equal element already stored in {@code collection}, or appends {@code candidate}.
     *
     * @param <T> element type stored in {@code collection}
     * @param collection backing collection preserving insertion order
     * @param candidate candidate instance to intern
     * @return existing canonical element or newly added {@code candidate}
     */
    // Interned cache entries originate from the same Collection<T> element type.
    @SuppressWarnings("unchecked")
    public static <T> T intern(final Collection<T> collection, final T candidate) {
        if (collection == null) {
            throw new NullPointerException("collection");
        }
        final int size = collection.size();
        final ExportCacheScopeState scope = CACHE_SCOPE.get();
        if (scope == null || size < MIN_INDEXED_SIZE) {
            if (collection instanceof List<?>) {
                final List<T> asList = (List<T>) collection;
                final int idx = asList.indexOf(candidate);
                if (idx >= 0) {
                    return asList.get(idx);
                }
                collection.add(candidate);
                return candidate;
            }
            for (final T existing : collection) {
                if (existing == null ? candidate == null : existing.equals(candidate)) {
                    return existing;
                }
            }
            collection.add(candidate);
            return candidate;
        }
        final WeakIdentityMap<Collection<?>, InternedCollection> cache = scope.internCache();
        InternedCollection interned = cache.get(collection);
        if (collection instanceof List<?> asList && collection instanceof RandomAccess) {
            final Object first = asList.get(0);
            if (interned == null
                    || interned.indices == null
                    || interned.indexedCount > size
                    || !interned.matchesProbes(asList, first)) {
                interned = rebuildInternedList(asList, size, first, cache);
            } else if (interned.indexedCount < size) {
                for (int i = interned.indexedCount; i < size; i++) {
                    interned.indices.putIfAbsent(asList.get(i), i);
                }
                interned.updateProbes(asList, size, first);
            }
            Integer found = interned.indices.get(candidate);
            if (found != null) {
                if (found < size) {
                    final Object actual = asList.get(found);
                    if (Objects.equals(actual, candidate)) {
                        return (T) actual;
                    }
                }
                interned = rebuildInternedList(asList, size, first, cache);
                found = interned.indices.get(candidate);
                if (found != null) {
                    return (T) asList.get(found);
                }
            }
            collection.add(candidate);
            final int newSize = asList.size();
            if (newSize > size) {
                interned.indices.putIfAbsent(candidate, newSize - 1);
                interned.updateProbes(asList, newSize, asList.get(0));
            }
            return candidate;
        }
        if (interned == null || interned.map == null || interned.indexedCount != size) {
            if (interned == null || interned.map == null || interned.indexedCount > size) {
                interned = InternedCollection.forCollection(Math.max(INITIAL_INDEX_CAPACITY, size));
                cache.put(collection, interned);
            } else {
                interned.map.clear();
            }
            for (final Object existing : collection) {
                interned.map.putIfAbsent(existing, existing);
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

    private static InternedCollection rebuildInternedList(
            final List<?> list,
            final int size,
            final Object first,
            final WeakIdentityMap<Collection<?>, InternedCollection> cache) {
        final InternedCollection interned = InternedCollection.forList(Math.max(INITIAL_INDEX_CAPACITY, size));
        for (int i = 0; i < size; i++) {
            interned.indices.putIfAbsent(list.get(i), i);
        }
        interned.updateProbes(list, size, first);
        cache.put(list, interned);
        return interned;
    }

    private static final class ExportCacheScopeState {
        private int scopeDepth;
        private int bufferCapacityDepth;
        private WeakIdentityMap<List<?>, IndexedList> listIndexCache;
        private WeakIdentityMap<Collection<?>, InternedCollection> internCache;
        private WeakIdentityMap<Object, SoftReference<CachedArtMeshes>> artMeshCache;
        private WeakIdentityMap<List<?>, IndexedGuidList> guidIndexCache;

        private WeakIdentityMap<List<?>, IndexedList> listIndexCache() {
            if (listIndexCache == null) {
                listIndexCache = new WeakIdentityMap<>();
            }
            return listIndexCache;
        }

        private WeakIdentityMap<Collection<?>, InternedCollection> internCache() {
            if (internCache == null) {
                internCache = new WeakIdentityMap<>();
            }
            return internCache;
        }

        private WeakIdentityMap<Object, SoftReference<CachedArtMeshes>> artMeshCache() {
            if (artMeshCache == null) {
                artMeshCache = new WeakIdentityMap<>();
            }
            return artMeshCache;
        }

        private WeakIdentityMap<List<?>, IndexedGuidList> guidIndexCache() {
            if (guidIndexCache == null) {
                guidIndexCache = new WeakIdentityMap<>();
            }
            return guidIndexCache;
        }
    }

    private static final class IndexedList {
        private final Map<Object, Integer> map;
        private int indexedCount;
        private Object first;
        private int quarterIndex;
        private Object quarter;
        private int middleIndex;
        private Object middle;
        private int threeQuarterIndex;
        private Object threeQuarter;
        private Object last;

        IndexedList(final int expectedSize) {
            this.map = new HashMap<>(expectedSize * 4 / 3 + 1);
        }

        private boolean matchesProbes(final List<?> list, final Object currentFirst) {
            return first == currentFirst
                    && last == list.get(indexedCount - 1)
                    && quarter == list.get(quarterIndex)
                    && middle == list.get(middleIndex)
                    && threeQuarter == list.get(threeQuarterIndex);
        }

        private void updateProbes(final List<?> list, final int size, final Object currentFirst) {
            indexedCount = size;
            first = currentFirst;
            quarterIndex = size >>> 2;
            quarter = list.get(quarterIndex);
            middleIndex = size >>> 1;
            middle = list.get(middleIndex);
            threeQuarterIndex = (size * 3) >>> 2;
            threeQuarter = list.get(threeQuarterIndex);
            last = list.get(size - 1);
        }
    }

    private static final class InternedCollection {
        private final Map<Object, Object> map;
        private final Map<Object, Integer> indices;
        private int indexedCount;
        private Object first;
        private int quarterIndex;
        private Object quarter;
        private int middleIndex;
        private Object middle;
        private int threeQuarterIndex;
        private Object threeQuarter;
        private Object last;

        private InternedCollection(final Map<Object, Object> map, final Map<Object, Integer> indices) {
            this.map = map;
            this.indices = indices;
        }

        static InternedCollection forCollection(final int expectedSize) {
            return new InternedCollection(new HashMap<>(expectedSize * 4 / 3 + 1), null);
        }

        static InternedCollection forList(final int expectedSize) {
            return new InternedCollection(null, new HashMap<>(expectedSize * 4 / 3 + 1));
        }

        private boolean matchesProbes(final List<?> list, final Object currentFirst) {
            return first == currentFirst
                    && last == list.get(indexedCount - 1)
                    && quarter == list.get(quarterIndex)
                    && middle == list.get(middleIndex)
                    && threeQuarter == list.get(threeQuarterIndex);
        }

        private void updateProbes(final List<?> list, final int size, final Object currentFirst) {
            indexedCount = size;
            first = currentFirst;
            quarterIndex = size >>> 2;
            quarter = list.get(quarterIndex);
            middleIndex = size >>> 1;
            middle = list.get(middleIndex);
            threeQuarterIndex = (size * 3) >>> 2;
            threeQuarter = list.get(threeQuarterIndex);
            last = list.get(size - 1);
        }
    }

    private static final class CachedArtMeshes {
        private final boolean epochTracked;
        private final List<?> sources;
        private final int sourcesSize;
        private final int mutationEpoch;
        private final Object first;
        private final Object last;
        private final long sourcesFingerprint;
        private final List<?> artMeshes;

        private CachedArtMeshes(
                final boolean epochTracked,
                final List<?> sources,
                final int sourcesSize,
                final int mutationEpoch,
                final Object first,
                final Object last,
                final long sourcesFingerprint,
                final List<?> artMeshes) {
            this.epochTracked = epochTracked;
            this.sources = sources;
            this.sourcesSize = sourcesSize;
            this.mutationEpoch = mutationEpoch;
            this.first = first;
            this.last = last;
            this.sourcesFingerprint = sourcesFingerprint;
            this.artMeshes = artMeshes;
        }

        static CachedArtMeshes forEpochTracked(
                final List<?> sources, final int sourcesSize, final int mutationEpoch, final List<?> artMeshes) {
            return new CachedArtMeshes(true, sources, sourcesSize, mutationEpoch, null, null, 0L, artMeshes);
        }

        static CachedArtMeshes forFingerprinted(
                final List<?> sources,
                final int sourcesSize,
                final Object first,
                final Object last,
                final long sourcesFingerprint,
                final List<?> artMeshes) {
            return new CachedArtMeshes(false, sources, sourcesSize, 0, first, last, sourcesFingerprint, artMeshes);
        }
    }

    private static final class IndexedGuidList {
        private final Map<Object, Integer> map;
        private final int size;
        private final Object first;
        private final Object quarter;
        private final Object middle;
        private final Object threeQuarter;
        private final Object last;

        IndexedGuidList(
                final int size,
                final Object first,
                final Object quarter,
                final Object middle,
                final Object threeQuarter,
                final Object last) {
            this.map = new HashMap<>(Math.max(INITIAL_INDEX_CAPACITY, size) * 4 / 3 + 1);
            this.size = size;
            this.first = first;
            this.quarter = quarter;
            this.middle = middle;
            this.threeQuarter = threeQuarter;
            this.last = last;
        }
    }

    private static ReflectCaches.PerClassCache<MethodHandle> zeroArgHandleCache(
            final String bindingId, final Class<?> returnType) {
        return ReflectCaches.perClass(type -> {
            try {
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, type.getClassLoader());
                final HostHandles.ResolvedMethod resolved = binder.virtualZeroArgReference(
                        type, bindingId, MethodType.methodType(returnType, Object.class), false);
                if (!returnType.isAssignableFrom(resolved.returnType())) {
                    return null;
                }
                return resolved.handle();
            } catch (HostHandles.HostMemberRefused | RuntimeException ignored) {
                return null;
            }
        });
    }

    private static ReflectCaches.PerClassCache<MethodHandle> zeroArgObjectHandleCache(final String bindingId) {
        return ReflectCaches.perClass(type -> {
            try {
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, type.getClassLoader());
                return binder.virtualZeroArgReference(
                                type, bindingId, MethodType.methodType(Object.class, Object.class), false)
                        .handle();
            } catch (HostHandles.HostMemberRefused | RuntimeException ignored) {
                return null;
            }
        });
    }
}
