package dev.turboism.adapter.cubism.optimization.geometry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies sort-batch camera inverse-matrix scoping, nesting, exception unwinding, event-driven
 * camera-cache lookup, and teardown semantics in {@link MatrixScratchBridge}.
 */
final class MatrixScratchSortBatchScopeTest {

    private static final long SORTING_VALID_BIT = 1L << 32;
    private static final String KEY_SORT_SCOPE_HITS = "sortScopeHits";
    private static final String KEY_SORT_SCOPE_FALLBACKS = "sortScopeFallbacks";

    @TempDir
    Path root;

    private final Function<Object, Object> previousCameraGetter = OptimizationRuntimeSignals.cameraMatrixCacheGetter();

    @AfterEach
    void restoreSignals() {
        OptimizationRuntimeSignals.setCameraMatrixCacheGetter(previousCameraGetter);
    }

    @Test
    void sortBatchScopesCameraMatrixLookupOnceAcrossMeshesAndMatchesNativeBits() throws Exception {
        try (SortingFixture f = sortingFixture()) {
            final AtomicBoolean admission = new AtomicBoolean(true);
            try (MatrixScratchBridge bridge = new MatrixScratchBridge(f.loader, admission)) {
                bridge.activate();
                assertTrue(bridge.supportsRenderFastPaths());

                final Object camera = f.camera(12.5f, -4.25f, 8.75f);
                final Object cachedInverse = f.inverseMatrixForCamera(camera);
                final AtomicInteger cacheLookups = new AtomicInteger();
                OptimizationRuntimeSignals.setCameraMatrixCacheGetter(cam -> {
                    cacheLookups.incrementAndGet();
                    return cam == camera ? cachedInverse : null;
                });

                final int meshCount = 16;
                final Object[] renderers = new Object[meshCount];
                final float[] expectedZ = new float[meshCount];
                for (int i = 0; i < meshCount; i++) {
                    renderers[i] = f.meshRenderer(i * 1.5f, -i * 0.75f, i * 2.25f, 0.5f, -1.0f, 3.0f);
                    expectedZ[i] = f.nativeSortingZ(renderers[i], camera);
                }

                assertTrue(bridge.sortBatchBeginCallback().test(camera));
                assertEquals(1, bridge.activeSortScopeDepth());
                assertEquals(1, cacheLookups.get(), "sort batch begin must resolve camera cache exactly once");

                try {
                    for (int i = 0; i < meshCount; i++) {
                        final long encoded = bridge.sortingCallback().applyAsLong(renderers[i], camera);
                        assertTrue((encoded & SORTING_VALID_BIT) != 0L, "mesh " + i + " must succeed on fast path");
                        final float actualZ = Float.intBitsToFloat((int) encoded);
                        assertEquals(
                                Float.floatToRawIntBits(expectedZ[i]),
                                Float.floatToRawIntBits(actualZ),
                                "bit-exact sorting Z for mesh " + i);
                    }
                } finally {
                    bridge.sortBatchEndCallback().run();
                }

                assertEquals(0, bridge.activeSortScopeDepth(), "scope depth must return to zero after batch exit");
                assertEquals(1, cacheLookups.get(), "per-mesh sorting must not re-query camera cache inside batch");
                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(meshCount, stats.get(KEY_SORT_SCOPE_HITS));
                assertEquals(0L, stats.get(KEY_SORT_SCOPE_FALLBACKS));
            }
        }
    }

    @Test
    void nestedSortBatchScopesIsolateCamerasAndUnwindOnException() throws Exception {
        try (SortingFixture f = sortingFixture()) {
            final AtomicBoolean admission = new AtomicBoolean(true);
            OptimizationRuntimeSignals.setCameraMatrixCacheGetter(null);
            try (MatrixScratchBridge bridge = new MatrixScratchBridge(f.loader, admission)) {
                bridge.activate();
                final Object cameraA = f.camera(1.0f, 2.0f, 3.0f);
                final Object cameraB = f.camera(-7.5f, 4.0f, 15.25f);
                final Object renderer = f.meshRenderer(2.0f, -3.0f, 5.0f, 1.25f, 0.5f, -2.5f);

                final float expectedA = f.nativeSortingZ(renderer, cameraA);
                final float expectedB = f.nativeSortingZ(renderer, cameraB);

                assertTrue(bridge.sortBatchBeginCallback().test(cameraA));
                assertEquals(1, bridge.activeSortScopeDepth());
                try {
                    assertEquals(
                            Float.floatToRawIntBits(expectedA),
                            Float.floatToRawIntBits(
                                    decodeValid(bridge.sortingCallback().applyAsLong(renderer, cameraA))));

                    // Simulate nested render pass using a different camera that throws midway.
                    assertTrue(bridge.sortBatchBeginCallback().test(cameraB));
                    assertEquals(2, bridge.activeSortScopeDepth());
                    try {
                        assertEquals(
                                Float.floatToRawIntBits(expectedB),
                                Float.floatToRawIntBits(
                                        decodeValid(bridge.sortingCallback().applyAsLong(renderer, cameraB))));
                        throw new IllegalStateException("simulated inner sort failure");
                    } catch (final IllegalStateException expected) {
                        // Expected; unwind inner scope via finally semantics.
                    } finally {
                        bridge.sortBatchEndCallback().run();
                    }

                    assertEquals(1, bridge.activeSortScopeDepth(), "outer scope must remain active");
                    // Outer cameraA matrix must be intact even though inner cameraB used cameraInverseScratch.
                    assertEquals(
                            Float.floatToRawIntBits(expectedA),
                            Float.floatToRawIntBits(
                                    decodeValid(bridge.sortingCallback().applyAsLong(renderer, cameraA))));
                } finally {
                    bridge.sortBatchEndCallback().run();
                }

                assertEquals(0, bridge.activeSortScopeDepth(), "outermost scope must be completely cleared");
                final Map<String, Long> stats = bridge.snapshot();
                assertEquals(3L, stats.get(KEY_SORT_SCOPE_HITS));
                assertEquals(0L, stats.get(KEY_SORT_SCOPE_FALLBACKS));
            }
        }
    }

    @Test
    void outsideScopeFallbackUsesEventDrivenCameraSignalWithoutSystemPropertiesAndTeardownClearsScope()
            throws Exception {
        try (SortingFixture f = sortingFixture()) {
            final AtomicBoolean admission = new AtomicBoolean(true);
            try (MatrixScratchBridge bridge = new MatrixScratchBridge(f.loader, admission)) {
                bridge.activate();
                final Object camera = f.camera(3.5f, -1.5f, 6.0f);
                final Object renderer = f.meshRenderer(0.5f, 1.0f, -2.0f, 4.0f, -3.0f, 1.5f);
                final float expectedZ = f.nativeSortingZ(renderer, camera);
                final Object cachedInverse = f.inverseMatrixForCamera(camera);

                // Deliberately do NOT publish anything in System.getProperties("turboism.camera-matrix.get").
                final AtomicInteger signalCalls = new AtomicInteger();
                OptimizationRuntimeSignals.setCameraMatrixCacheGetter(cam -> {
                    signalCalls.incrementAndGet();
                    return cam == camera ? cachedInverse : null;
                });

                final float actualZ = decodeValid(bridge.sortingCallback().applyAsLong(renderer, camera));
                assertEquals(Float.floatToRawIntBits(expectedZ), Float.floatToRawIntBits(actualZ));
                assertEquals(1, signalCalls.get(), "fallback path must read OptimizationRuntimeSignals directly");
                assertEquals(0L, bridge.snapshot().get(KEY_SORT_SCOPE_HITS));
                assertEquals(1L, bridge.snapshot().get(KEY_SORT_SCOPE_FALLBACKS));

                assertTrue(bridge.sortBatchBeginCallback().test(camera));
                assertEquals(1, bridge.activeSortScopeDepth());
                bridge.deactivate();
                assertEquals(0, bridge.activeSortScopeDepth(), "deactivate must immediately clear scope");
                assertFalse(
                        bridge.sortBatchBeginCallback().test(camera),
                        "deactivated bridge must reject new sort batches");
                // Safe to invoke endSortBatch even after deactivation/close.
                bridge.sortBatchEndCallback().run();
                assertEquals(0, bridge.activeSortScopeDepth());
            }
        }
    }

    private static float decodeValid(final long encoded) {
        assertTrue((encoded & SORTING_VALID_BIT) != 0L, "expected valid encoded sorting Z");
        return Float.intBitsToFloat((int) encoded);
    }

    private SortingFixture sortingFixture() throws Exception {
        final Path src = root.resolve("src");
        final Path classes = root.resolve("classes");
        Files.createDirectories(src);
        Files.createDirectories(classes);

        final String vector3 = """
            package com.live2d.graphics3d.type;
            public final class GVector3 {
              private float x, y, z;
              public GVector3(float x, float y, float z) { this.x = x; this.y = y; this.z = z; }
              public float getX() { return x; }
              public float getY() { return y; }
              public float getZ() { return z; }
            }
            """;
        final String meshInternal = OptimizationMeshHostNames.MESH_OWNER;
        final int meshSlash = meshInternal.lastIndexOf('/');
        final String meshPackage = meshInternal.substring(0, meshSlash).replace('/', '.');
        final String meshSimple = meshInternal.substring(meshSlash + 1);
        final String invertMethod = OptimizationMeshHostNames.MATRIX_INVERT_METHOD;
        final String matrixDataMethod = OptimizationMeshHostNames.MATRIX_DATA_METHOD;
        final String componentsListMethod = OptimizationMeshHostNames.COMPONENTS_LIST_METHOD;

        final String matrix44 = """
            package com.live2d.graphics3d.type;
            public final class GMatrix44 {
              public final float[] data = new float[16];
              public GMatrix44() {
                data[0] = 1f; data[5] = 1f; data[10] = 1f; data[15] = 1f;
              }
              public float[] %s() { return data; }
              public GMatrix44 %s(GMatrix44 out) {
                float[] o = out.data;
                for (int i = 0; i < 16; i++) o[i] = 0f;
                o[0] = 1f; o[5] = 1f; o[10] = 1f; o[15] = 1f;
                o[12] = -data[12];
                o[13] = -data[13];
                o[14] = -data[14];
                return out;
              }
            }
            """.formatted(matrixDataMethod, invertMethod);
        final String components = """
            package com.live2d.graphics3d.entity;
            import java.util.ArrayList;
            import java.util.List;
            public final class Components {
              private final List<Object> list;
              public Components(List<Object> list) { this.list = new ArrayList<>(list); }
              public void add(Object c) { list.add(c); }
              public List<Object> %s() { return list; }
            }
            """.formatted(componentsListMethod);
        final String entity = """
            package com.live2d.graphics3d.entity;
            import com.live2d.graphics3d.component.GTransform;
            import java.util.List;
            public class GEntity {
              public GEntity parent;
              public GTransform transform;
              public Components components;
              public GEntity(GEntity parent, GTransform transform) {
                this.parent = parent;
                this.transform = transform;
                this.components = new Components(List.of(transform));
              }
              public GEntity getParentEntity() { return parent; }
              public GTransform getTransform() { return transform; }
              public Components getComponents() { return components; }
            }
            """;
        final String transform = """
            package com.live2d.graphics3d.component;
            import com.live2d.graphics3d.entity.GEntity;
            import com.live2d.graphics3d.type.GMatrix44;
            import com.live2d.graphics3d.type.GVector3;
            public final class GTransform {
              public GEntity entity;
              public GVector3 position;
              public GVector3 eulerAngles = new GVector3(0f, 0f, 0f);
              public GVector3 scale = new GVector3(1f, 1f, 1f);
              public GMatrix44 internalStaticMatrixLocalToParent;
              public GTransform(float x, float y, float z) {
                this.position = new GVector3(x, y, z);
              }
              public GEntity getEntity() { return entity; }
              public GVector3 getPosition() { return position; }
              public GVector3 getEulerAngles() { return eulerAngles; }
              public GVector3 getScale() { return scale; }
            }
            """;
        final String camera = """
            package com.live2d.graphics3d;
            import com.live2d.graphics3d.component.GTransform;
            import com.live2d.graphics3d.entity.GEntity;
            public final class GCamera extends GEntity {
              public GCamera(GEntity parent, GTransform transform) {
                super(parent, transform);
              }
            }
            """;
        final String mesh = """
            package %s;
            public final class %s {
              private final float[] positions;
              private final int step;
              public %s(float[] positions, int step) { this.positions = positions; this.step = step; }
              public float[] getPositions() { return positions; }
              public int getStep() { return step; }
            }
            """.formatted(meshPackage, meshSimple, meshSimple);
        final String meshContainer = """
            package com.live2d.graphics3d.component;
            import %s.%s;
            public final class GMeshContainer {
              private final %s mesh;
              public GMeshContainer(%s mesh) { this.mesh = mesh; }
              public %s getMesh() { return mesh; }
            }
            """.formatted(meshPackage, meshSimple, meshSimple, meshSimple, meshSimple);
        final String meshRenderer = """
            package com.live2d.graphics3d.component;
            import com.live2d.graphics3d.entity.GEntity;
            public final class GMeshRenderer {
              private final GMeshContainer container;
              private final GEntity entity;
              public GMeshRenderer(GMeshContainer container, GEntity entity) {
                this.container = container;
                this.entity = entity;
                entity.getComponents().add(container);
              }
              public GMeshContainer getMeshContainer() { return container; }
              public GEntity getEntity() { return entity; }
            }
            """;

        final String[] names = {
            "GVector3",
            "GMatrix44",
            "Components",
            "GEntity",
            "GTransform",
            "GCamera",
            meshSimple,
            "GMeshContainer",
            "GMeshRenderer"
        };
        final String[] sources = {
            vector3, matrix44, components, entity, transform, camera, mesh, meshContainer, meshRenderer
        };
        final List<String> args = new ArrayList<>(List.of("--release", "17", "-d", classes.toString()));
        for (int i = 0; i < names.length; i++) {
            final Path file = src.resolve(names[i] + ".java");
            Files.writeString(file, sources[i]);
            args.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
        final URLClassLoader loader =
                new URLClassLoader(new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
        return new SortingFixture(loader);
    }

    private static final class SortingFixture implements AutoCloseable {
        final URLClassLoader loader;
        final Class<?> entityCls;
        final Class<?> transformCls;
        final Class<?> cameraCls;
        final Class<?> matrixCls;
        final Class<?> meshCls;
        final Class<?> meshContainerCls;
        final Class<?> meshRendererCls;

        SortingFixture(final URLClassLoader loader) throws Exception {
            this.loader = loader;
            entityCls = loader.loadClass("com.live2d.graphics3d.entity.GEntity");
            transformCls = loader.loadClass("com.live2d.graphics3d.component.GTransform");
            cameraCls = loader.loadClass("com.live2d.graphics3d.GCamera");
            matrixCls = loader.loadClass("com.live2d.graphics3d.type.GMatrix44");
            meshCls = loader.loadClass(OptimizationMeshHostNames.MESH_OWNER.replace('/', '.'));
            meshContainerCls = loader.loadClass("com.live2d.graphics3d.component.GMeshContainer");
            meshRendererCls = loader.loadClass("com.live2d.graphics3d.component.GMeshRenderer");
        }

        Object camera(final float tx, final float ty, final float tz) throws Exception {
            final Object camTransform = transformCls
                    .getConstructor(float.class, float.class, float.class)
                    .newInstance(tx, ty, tz);
            final Object cam = cameraCls.getConstructor(entityCls, transformCls).newInstance(null, camTransform);
            transformCls.getField("entity").set(camTransform, cam);
            return cam;
        }

        Object inverseMatrixForCamera(final Object camera) throws Exception {
            final Object camTransform = cameraCls.getMethod("getTransform").invoke(camera);
            final Object pos = transformCls.getMethod("getPosition").invoke(camTransform);
            final float cx = (float) pos.getClass().getMethod("getX").invoke(pos);
            final float cy = (float) pos.getClass().getMethod("getY").invoke(pos);
            final float cz = (float) pos.getClass().getMethod("getZ").invoke(pos);
            final Object mat = matrixCls.getConstructor().newInstance();
            final float[] data = (float[]) matrixCls.getMethod("a").invoke(mat);
            data[12] = -cx;
            data[13] = -cy;
            data[14] = -cz;
            return mat;
        }

        Object meshRenderer(
                final float tx, final float ty, final float tz, final float vx, final float vy, final float vz)
                throws Exception {
            final Object tr = transformCls
                    .getConstructor(float.class, float.class, float.class)
                    .newInstance(tx, ty, tz);
            final Object entity =
                    entityCls.getConstructor(entityCls, transformCls).newInstance(null, tr);
            transformCls.getField("entity").set(tr, entity);
            final Object mesh =
                    meshCls.getConstructor(float[].class, int.class).newInstance(new float[] {vx, vy, vz}, 3);
            final Object container = meshContainerCls.getConstructor(meshCls).newInstance(mesh);
            return meshRendererCls.getConstructor(meshContainerCls, entityCls).newInstance(container, entity);
        }

        float nativeSortingZ(final Object renderer, final Object camera) throws Exception {
            final Object container =
                    meshRendererCls.getMethod("getMeshContainer").invoke(renderer);
            final Object mesh = meshContainerCls.getMethod("getMesh").invoke(container);
            final float[] positions =
                    (float[]) meshCls.getMethod("getPositions").invoke(mesh);
            final Object entity = meshRendererCls.getMethod("getEntity").invoke(renderer);
            final Object tr = entityCls.getMethod("getTransform").invoke(entity);
            final Object pos = transformCls.getMethod("getPosition").invoke(tr);
            final float wz =
                    positions[2] + (float) pos.getClass().getMethod("getZ").invoke(pos);
            final Object camTr = cameraCls.getMethod("getTransform").invoke(camera);
            final Object camPos = transformCls.getMethod("getPosition").invoke(camTr);
            final float cz = (float) camPos.getClass().getMethod("getZ").invoke(camPos);
            return wz - cz;
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }
    }
}
