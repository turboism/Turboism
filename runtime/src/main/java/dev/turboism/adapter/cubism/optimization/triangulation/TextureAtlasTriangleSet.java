package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.TextureAtlasLoadingState;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.io.IOException;
import java.io.Serial;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ToIntFunction;

/** Preserves native triangle equality and insertion order with coordinate-based hash keys. */
public final class TextureAtlasTriangleSet extends LinkedHashSet<Object> {
    @Serial
    private static final long serialVersionUID = 1L;

    private static final String TABLE = "triangulation-optimization";
    private static final String[] CORNER_GETTERS = {
        OptimizationCommonHostNames.CORNER_GETTERS_A,
        OptimizationCommonHostNames.CORNER_GETTERS_B,
        OptimizationCommonHostNames.CORNER_GETTERS_C
    };
    private static final String INDEX_GETTER = "getIndex";
    private static final String X_GETTER = "getX";
    private static final String Y_GETTER = "getY";
    private static final String EQUALS_METHOD = "equals";
    private static final String HASH_CODE_METHOD = "hashCode";
    private static final int AXIS_MULTIPLIER = 31;
    private static final MethodType AXIS_TYPE = MethodType.methodType(float.class, Object.class);
    private static final MethodType CORNER_TYPE = MethodType.methodType(Object.class, Object.class);

    private static final ReflectCaches.PerClassCache<Optional<CornerHash>> HASHES = ReflectCaches.perClass(owner -> {
        try {
            if (owner.getModule().isNamed()) return Optional.empty();
            final ClassLoader loader = owner.getClassLoader();
            final Path hostArtifact = CodeSources.pathOf(owner.getProtectionDomain());
            if (loader == null
                    || hostArtifact == null
                    || !ReviewedHostArtifacts.isReviewed(HostArtifactDigestCache.cached(hostArtifact))) {
                return Optional.empty();
            }
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, loader);
            final Class<?> triangle = binder.loadClass("triTriangle");
            final Class<?> point = binder.loadClass("triPoint");
            final Class<?> vector = binder.loadClass("vector2");
            if (!sharesOrigin(loader, hostArtifact, triangle, point, vector)) return Optional.empty();
            return cornerHash(triangle, point, vector);
        } catch (HostHandles.HostMemberRefused | IOException | LinkageError | SecurityException unsupported) {
            return Optional.empty();
        }
    });

    /** Values. */
    private final LinkedHashMap<Key, Object> values = new LinkedHashMap<>();
    /** Hash. */
    private final ToIntFunction<Object> hash;

    TextureAtlasTriangleSet(final ToIntFunction<Object> hash) {
        this.hash = hash;
    }

    /**
     * Uses the reviewed collection only for triangle lists created while opening the atlas.
     *
     * @param original the original
     * @param owner the owner
     * @return the for atlas
     */
    public static LinkedHashSet<Object> forAtlas(final LinkedHashSet<Object> original, final Class<?> owner) {
        if (!TextureAtlasLoadingState.isInitializing()) return original;
        return HASHES.get(owner)
                .<LinkedHashSet<Object>>map(TextureAtlasTriangleSet::new)
                .orElse(original);
    }

    /**
     * Preserves edge lookup for accepted triangles in the atlas set.
     *
     * @param triangles the triangles
     * @param triangle the triangle
     * @param a the a value
     * @param b the b value
     * @param c the c value
     * @return {@code true} if add succeeds
     */
    public static boolean add(
            final LinkedHashSet<Object> triangles, final Object triangle, final int a, final int b, final int c) {
        return isIndexed(triangles)
                ? TriangulationEdgeIndex.add(triangles, triangle, a, b, c)
                : triangles.add(triangle);
    }

    /**
     * Removes the triangle and its indexed edges from the atlas set.
     *
     * @param triangles the triangles
     * @param triangle the triangle
     * @return {@code true} if remove succeeds
     */
    public static boolean remove(final LinkedHashSet<Object> triangles, final Object triangle) {
        return isIndexed(triangles) ? TriangulationEdgeIndex.remove(triangles, triangle) : triangles.remove(triangle);
    }

    /**
     * Uses native triangle equality for membership in either collection.
     *
     * @param triangles the triangles
     * @param triangle the triangle
     * @return {@code true} if contains
     */
    public static boolean contains(final LinkedHashSet<Object> triangles, final Object triangle) {
        return isIndexed(triangles)
                ? TriangulationEdgeIndex.contains(triangles, triangle)
                : triangles.contains(triangle);
    }

    /**
     * Releases edge lookup state when the host clears an atlas set.
     *
     * @param triangles the triangles
     */
    public static void clear(final LinkedHashSet<Object> triangles) {
        if (isIndexed(triangles)) {
            TriangulationEdgeIndex.clear(triangles);
        } else {
            triangles.clear();
        }
    }

    /**
     * Returns null when the caller must use the native edge scan.
     *
     * @param triangles the triangles
     * @param a the a value
     * @param b the b value
     * @return the try query
     */
    public static List<?> tryQuery(final LinkedHashSet<Object> triangles, final int a, final int b) {
        return isIndexed(triangles) ? TriangulationEdgeIndex.tryQuery(triangles, a, b) : null;
    }

    private static boolean isIndexed(final LinkedHashSet<Object> triangles) {
        return triangles instanceof TextureAtlasTriangleSet || triangles instanceof ExactVictimTriangleSet;
    }

    @Override
    public boolean add(final Object value) {
        return values.putIfAbsent(key(value), Objects.requireNonNull(value)) == null;
    }

    @Override
    public boolean contains(final Object value) {
        return values.containsKey(key(value));
    }

    @Override
    public boolean remove(final Object value) {
        return values.remove(key(value)) != null;
    }

    /** Removes the equal entry and returns its exact stored identity, or {@code null} if absent. */
    Object removeExact(final Object value) {
        return values.remove(key(value));
    }

    @Override
    public void clear() {
        values.clear();
    }

    @Override
    public Iterator<Object> iterator() {
        return values.values().iterator();
    }

    @Override
    public Object[] toArray() {
        return values.values().toArray();
    }

    @Override
    public <T> T[] toArray(final T[] target) {
        return values.values().toArray(target);
    }

    @Override
    public int size() {
        return values.size();
    }

    @Override
    public boolean isEmpty() {
        return values.isEmpty();
    }

    @Override
    public java.util.Spliterator<Object> spliterator() {
        return java.util.Spliterators.spliterator(this, java.util.Spliterator.ORDERED | java.util.Spliterator.DISTINCT);
    }

    private Key key(final Object value) {
        return new Key(value, hash.applyAsInt(value));
    }

    static Optional<CornerHash> cornerHash(final Class<?> triangle, final Class<?> point, final Class<?> vector)
            throws HostHandles.HostMemberRefused {
        if (!hasReviewedShape(triangle, point, vector)) return Optional.empty();
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, triangle.getClassLoader());
        final MethodHandle[] corners = new MethodHandle[] {
            binder.virtualZeroArgReference(triangle, "triTriangle.cornerA", CORNER_TYPE, false)
                    .handle(),
            binder.virtualZeroArgReference(triangle, "triTriangle.cornerB", CORNER_TYPE, false)
                    .handle(),
            binder.virtualZeroArgReference(triangle, "triTriangle.cornerC", CORNER_TYPE, false)
                    .handle()
        };
        return Optional.of(new CornerHash(
                triangle,
                corners,
                binder.virtual(point, "vector2.getX", AXIS_TYPE),
                binder.virtual(point, "vector2.getY", AXIS_TYPE)));
    }

    private static boolean sharesOrigin(final ClassLoader loader, final Path hostArtifact, final Class<?>... types) {
        for (final Class<?> type : types) {
            if (type.getClassLoader() != loader
                    || !hostArtifact.equals(CodeSources.pathOf(type.getProtectionDomain()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasReviewedShape(final Class<?> triangle, final Class<?> point, final Class<?> vector) {
        if (!Modifier.isFinal(triangle.getModifiers())
                || triangle.getSuperclass() != Object.class
                || !Modifier.isFinal(point.getModifiers())
                || point.getSuperclass() != vector) {
            return false;
        }
        final int publicFinal = Modifier.PUBLIC | Modifier.FINAL;
        for (final String corner : CORNER_GETTERS) {
            if (!HostHandles.hasDeclaredField(triangle, corner, point, 0)
                    || !HostHandles.hasDeclaredMethod(triangle, corner, point, publicFinal)) {
                return false;
            }
        }
        if (!HostHandles.hasDeclaredMethod(triangle, EQUALS_METHOD, boolean.class, 0, Object.class)
                || !HostHandles.hasDeclaredMethod(triangle, HASH_CODE_METHOD, int.class, 0)
                || !HostHandles.hasDeclaredMethod(point, EQUALS_METHOD, boolean.class, 0, Object.class)
                || !HostHandles.hasDeclaredMethod(point, HASH_CODE_METHOD, int.class, 0)) {
            return false;
        }
        if (!HostHandles.hasDeclaredMethod(point, INDEX_GETTER, int.class, publicFinal)) {
            return false;
        }
        for (final String axis : new String[] {X_GETTER, Y_GETTER}) {
            if (!HostHandles.hasDeclaredMethod(vector, axis, float.class, publicFinal)) {
                return false;
            }
        }
        return true;
    }

    private record Key(Object value, int hash) {
        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof Key key && Objects.equals(value, key.value);
        }
    }

    record CornerHash(Class<?> triangle, MethodHandle[] corners, MethodHandle x, MethodHandle y)
            implements ToIntFunction<Object> {
        @Override
        public int applyAsInt(final Object value) {
            if (!triangle.isInstance(value)) return Objects.hashCode(value);
            int hash = 0;
            try {
                for (final MethodHandle corner : corners) {
                    final Object point = corner.invokeExact(value);
                    hash += AXIS_MULTIPLIER * coordinateHash((float) x.invokeExact(point))
                            + coordinateHash((float) y.invokeExact(point));
                }
                return hash;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw FatalErrors.propagate(failure);
            }
        }

        private static int coordinateHash(final float value) {
            return value == 0.0f ? 0 : Float.hashCode(value);
        }
    }
}
