package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;

/**
 * Eliminates {@code O(V * S)} linear soft-selection weight searches in {@code DrawEntity_ArtMesh_Selection}.
 */
public final class EditableMeshSelectionOptimizer {

    private static final int CHANNELS_RGBA = 4;
    private static final int INITIAL_SCRATCH_CAPACITY = 256;
    static final int MAX_RETAINED_VERTICES = 65_536;

    private static final ThreadLocal<SoftSelectionScratch> SCRATCH = ThreadLocal.withInitial(SoftSelectionScratch::new);

    private static final ReflectCaches.PerClassCache<SelectorAccess> SELECTOR_ACCESS = ReflectCaches.perClass(type -> {
        return SelectorAccess.resolve(type);
    });

    private EditableMeshSelectionOptimizer() {}

    static void resetScratchForTest() {
        SCRATCH.remove();
    }

    static void setScratchStampForTest(final int stamp) {
        SCRATCH.get().stamp = stamp;
    }

    static int scratchCapacityForTest() {
        return SCRATCH.get().seenStamp.length;
    }

    /**
     * Populates a vertex color array in {@code O(V + S)} time preserving {@code PointSelector.firstOrNull}
     * match precedence and premultiplied RGB output.
     *
     * @param artMeshSelection {@code ArtMeshSelection} host instance
     * @param vertexCount total ArtMesh vertices
     * @param alpha base selection alpha
     * @param red base selection red component
     * @param green base selection green component
     * @param blue base selection blue component
     * @param outColors destination RGBA array of length {@code vertexCount * 4}
     * @return {@code true} if populated successfully; {@code false} to run native fallback
     */
    public static boolean fillSoftSelectionColors(
            final Object artMeshSelection,
            final int vertexCount,
            final float alpha,
            final float red,
            final float green,
            final float blue,
            final float[] outColors) {
        if (artMeshSelection == null
                || outColors == null
                || vertexCount < 0
                || outColors.length / CHANNELS_RGBA < vertexCount) {
            return false;
        }
        if (vertexCount == 0) {
            return true;
        }
        try {
            final SelectorAccess sa = SELECTOR_ACCESS.get(artMeshSelection.getClass());
            final Object selector = sa.getPointSelector.invokeExact(artMeshSelection);
            if (selector == null) {
                return false;
            }
            // Verified host selector implements Iterable over mesh-point reference objects.
            @SuppressWarnings("unchecked")
            final Iterable<Object> selected = (Iterable<Object>) selector;
            final float[] vertexWeights;
            final int[] seenStamp;
            final int activeStamp;
            if (vertexCount <= MAX_RETAINED_VERTICES) {
                final SoftSelectionScratch scratch = SCRATCH.get();
                scratch.reset(vertexCount);
                vertexWeights = scratch.vertexWeights;
                seenStamp = scratch.seenStamp;
                activeStamp = scratch.stamp;
            } else {
                vertexWeights = new float[vertexCount];
                seenStamp = new int[vertexCount];
                activeStamp = 1;
            }
            for (final Object ref : selected) {
                if (!sa.meshPointRefClass.isInstance(ref)) {
                    continue;
                }
                final int vIdx = (int) sa.meshPointRefIndex.invokeExact(ref);
                if (vIdx >= 0 && vIdx < vertexCount && seenStamp[vIdx] != activeStamp) {
                    seenStamp[vIdx] = activeStamp;
                    vertexWeights[vIdx] = (float) sa.getWeight.invokeExact(selector, ref, 0.0f);
                }
            }

            for (int v = 0; v < vertexCount; v++) {
                final float weight = seenStamp[v] == activeStamp ? vertexWeights[v] : 0.0f;
                final float effectiveAlpha = weight * alpha;
                final int base = v * CHANNELS_RGBA;
                outColors[base] = red * effectiveAlpha;
                outColors[base + 1] = green * effectiveAlpha;
                outColors[base + 2] = blue * effectiveAlpha;
                outColors[base + 3] = effectiveAlpha;
            }
            return true;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private static final class SoftSelectionScratch {

        float[] vertexWeights = new float[INITIAL_SCRATCH_CAPACITY];
        int[] seenStamp = new int[INITIAL_SCRATCH_CAPACITY];
        int stamp;

        void reset(final int vertexCount) {
            if (seenStamp.length < vertexCount) {
                int nextCap = seenStamp.length;
                while (nextCap < vertexCount && nextCap < MAX_RETAINED_VERTICES) {
                    nextCap = Math.min(MAX_RETAINED_VERTICES, nextCap << 1);
                }
                if (nextCap < vertexCount) {
                    nextCap = vertexCount;
                }
                seenStamp = new int[nextCap];
                vertexWeights = new float[nextCap];
                stamp = 1;
                return;
            }
            if (stamp == Integer.MAX_VALUE) {
                Arrays.fill(seenStamp, 0);
                stamp = 1;
            } else {
                stamp++;
            }
        }
    }

    private static final class SelectorAccess {

        final MethodHandle getPointSelector;
        final MethodHandle getWeight;
        final Class<?> meshPointRefClass;
        final MethodHandle meshPointRefIndex;

        private SelectorAccess(
                final MethodHandle getPointSelector,
                final MethodHandle getWeight,
                final Class<?> meshPointRefClass,
                final MethodHandle meshPointRefIndex) {
            this.getPointSelector = getPointSelector;
            this.getWeight = getWeight;
            this.meshPointRefClass = meshPointRefClass;
            this.meshPointRefIndex = meshPointRefIndex;
        }

        static SelectorAccess resolve(final Class<?> artMeshSelectionClass) {
            try {
                final ClassLoader loader = artMeshSelectionClass.getClassLoader();
                final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                final Class<?> selectorClass =
                        HostClassCache.load(loader, "com.live2d.doc.selection.PointSelector", false);
                final Class<?> iPointRef = HostClassCache.load(loader, "com.live2d.doc.selection.IPointRef", false);
                final Class<?> meshPointRef =
                        HostClassCache.load(loader, "com.live2d.cubism.doc.model.drawable.artMesh.MeshPointRef", false);
                return new SelectorAccess(
                        lookup.findVirtual(
                                        artMeshSelectionClass, "getPointSelector", MethodType.methodType(selectorClass))
                                .asType(MethodType.methodType(Object.class, Object.class)),
                        lookup.findVirtual(
                                        selectorClass,
                                        "getWeight",
                                        MethodType.methodType(float.class, iPointRef, float.class))
                                .asType(MethodType.methodType(float.class, Object.class, Object.class, float.class)),
                        meshPointRef,
                        lookup.findVirtual(
                                        meshPointRef,
                                        OptimizationMeshHostNames.MESH_POINT_METHOD_A,
                                        MethodType.methodType(int.class))
                                .asType(MethodType.methodType(int.class, Object.class)));
            } catch (final ReflectiveOperationException failure) {
                throw new IllegalStateException(
                        "Failed to bind soft-selection accessors for " + artMeshSelectionClass, failure);
            }
        }
    }
}
