package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.TextureAtlasLoadingState;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.io.IOException;
import java.io.Serial;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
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

    private static final String TRIANGLE = TriangulationEdgeIndexPatcher.TRIANGLE.replace('/', '.');
    private static final String POINT = TriangulationEdgeIndexPatcher.POINT.replace('/', '.');
    private static final String VECTOR = "com.live2d.graphics3d.type.GVector2";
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
                    || !ReviewedHostArtifacts.isReviewed(HostArtifactDigest.cached(hostArtifact))) {
                return Optional.empty();
            }
            final Class<?> triangle = HostClassCache.load(loader, TRIANGLE, false);
            final Class<?> point = HostClassCache.load(loader, POINT, false);
            final Class<?> vector = HostClassCache.load(loader, VECTOR, false);
            if (!sharesOrigin(loader, hostArtifact, triangle, point, vector)) return Optional.empty();
            return cornerHash(triangle, point, vector);
        } catch (ReflectiveOperationException | IOException | LinkageError | SecurityException unsupported) {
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
            throws ReflectiveOperationException {
        if (!hasReviewedShape(triangle, point, vector)) return Optional.empty();
        final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        final MethodHandle[] corners = new MethodHandle[CORNER_GETTERS.length];
        for (int index = 0; index < corners.length; index++) {
            corners[index] = lookup.findVirtual(triangle, CORNER_GETTERS[index], MethodType.methodType(point))
                    .asType(CORNER_TYPE);
        }
        return Optional.of(new CornerHash(
                triangle,
                corners,
                lookup.findVirtual(point, X_GETTER, MethodType.methodType(float.class))
                        .asType(AXIS_TYPE),
                lookup.findVirtual(point, Y_GETTER, MethodType.methodType(float.class))
                        .asType(AXIS_TYPE)));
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

    private static boolean hasReviewedShape(final Class<?> triangle, final Class<?> point, final Class<?> vector)
            throws ReflectiveOperationException {
        if (!Modifier.isFinal(triangle.getModifiers())
                || triangle.getSuperclass() != Object.class
                || !Modifier.isFinal(point.getModifiers())
                || point.getSuperclass() != vector) {
            return false;
        }
        for (final String corner : CORNER_GETTERS) {
            if (HostHandleBinder.declaredField(triangle, corner).getType() != point) return false;
            final Method getter = HostHandleBinder.declaredMethodMember(triangle, corner);
            if (!Modifier.isPublic(getter.getModifiers())
                    || !Modifier.isFinal(getter.getModifiers())
                    || getter.getReturnType() != point) {
                return false;
            }
        }
        if (HostHandleBinder.declaredMethodMember(triangle, EQUALS_METHOD, Object.class)
                                .getReturnType()
                        != boolean.class
                || HostHandleBinder.declaredMethodMember(triangle, HASH_CODE_METHOD)
                                .getReturnType()
                        != int.class
                || HostHandleBinder.declaredMethodMember(point, EQUALS_METHOD, Object.class)
                                .getReturnType()
                        != boolean.class
                || HostHandleBinder.declaredMethodMember(point, HASH_CODE_METHOD)
                                .getReturnType()
                        != int.class) {
            return false;
        }
        final Method indexGetter = HostHandleBinder.declaredMethodMember(point, INDEX_GETTER);
        if (!Modifier.isPublic(indexGetter.getModifiers())
                || !Modifier.isFinal(indexGetter.getModifiers())
                || indexGetter.getReturnType() != int.class) {
            return false;
        }
        for (final String axis : new String[] {X_GETTER, Y_GETTER}) {
            final Method getter = HostHandleBinder.declaredMethodMember(vector, axis);
            if (!Modifier.isPublic(getter.getModifiers())
                    || !Modifier.isFinal(getter.getModifiers())
                    || getter.getReturnType() != float.class) {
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
