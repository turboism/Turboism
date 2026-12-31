package dev.turboism.adapter.cubism.optimization.atlas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import java.awt.EventQueue;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies exact functional and pixel parity for mesh outlines, off-EDT triangulation apply,
 * row-major edge fill, UI list filtering, and Path2D pre-sizing against real Cubism bytecode.
 */
final class TextureAtlasPipelineParityTest {

    private static final String REF_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";
    private static final String FULL_REF_PROPERTY = "turboism.cubismRefRoot";
    private static final String FULL_REF_ENV = "TURBOISM_CUBISM_REF_ROOT";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final Path DEFAULT_FULL_REF_ROOT = Path.of("/opt/dev/projects/turboism/cubism-ref");
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String JDOM_JAR_NAME = "jdom-1.1.jar";
    private static final String JAR_SUFFIX = ".jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String STUB_PACKAGE_PREFIX = "org.jdom.";
    private static final int SEED = 0x5A17_93F1;
    private static final int GRID_SIDE = 10;
    private static final int SMALL_GRID_SIDE = 4;
    private static final float POINT_SPACING = 25.0f;
    private static final int EDGE_ALPHA_MOD = 16;

    @TempDir
    private static Path tempHostDir;

    private static String previousLogFilename;
    private static String previousLogsFilePath;
    private static boolean dataExistedBefore;

    @BeforeAll
    static void redirectHostTempOutputs() {
        dataExistedBefore = Files.exists(Path.of("data"));
        previousLogFilename = System.getProperty("logFilename");
        previousLogsFilePath = System.getProperty("logsFilePath");
        System.setProperty("logFilename", tempHostDir.resolve("cubism.log").toString());
        System.setProperty("logsFilePath", tempHostDir.toString());
    }

    @AfterAll
    static void restoreHostTempOutputs() throws IOException {
        restoreProperty("logFilename", previousLogFilename);
        restoreProperty("logsFilePath", previousLogsFilePath);
        if (!dataExistedBefore) {
            deleteRecursively(Path.of("data"));
        }
        deleteRecursively(Path.of("${sys:logFilename}"));
    }

    private static void restoreProperty(final String key, final String previous) {
        if (previous == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, previous);
        }
    }

    private static void deleteRecursively(final Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            for (final Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void rowMajorEdgeFillMatchesOriginalColumnMajorAcrossRandomizedPatterns() throws Exception {
        final Random rng = new Random(SEED);
        final int[] widths = {1, 7, 16, 64, 129, 257};
        final int[] heights = {1, 13, 16, 64, 129, 173};
        final int[] distances = {0, 1, 3, 8, 24};

        for (int idx = 0; idx < widths.length; idx++) {
            final int w = widths[idx];
            final int h = heights[idx];
            final BufferedImage expectedImg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage actualImg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            final int[] expected = ((DataBufferInt) expectedImg.getRaster().getDataBuffer()).getData();
            final int[] actual = ((DataBufferInt) actualImg.getRaster().getDataBuffer()).getData();
            populatePatternPixels(rng, expected);
            System.arraycopy(expected, 0, actual, 0, expected.length);

            final int distance = distances[idx % distances.length];
            referenceColumnMajorEdgeFill(expected, w, h, distance);
            assertTrue(TextureAtlasEdgeFillDelegate.tryEdgeFill(actualImg, distance));
            assertArrayEquals(expected, actual, "Mismatch for " + w + "x" + h + " dist=" + distance);
        }

        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5304));
        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jar5304, null);
                IsolatedJarLoader patchedLoader =
                        new IsolatedJarLoader(jar5304, new TextureAtlasEdgeFillTransformer())) {
            final Method nativeFill =
                    nativeLoader.loadClass("jp.noids.graphics.h").getMethod("a", BufferedImage.class, int.class);
            final Method patchedFill =
                    patchedLoader.loadClass("jp.noids.graphics.h").getMethod("a", BufferedImage.class, int.class);
            final BufferedImage nativeImg = new BufferedImage(97, 83, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage fastImg = new BufferedImage(97, 83, BufferedImage.TYPE_INT_ARGB);
            final int[] nativePix = ((DataBufferInt) nativeImg.getRaster().getDataBuffer()).getData();
            final int[] fastPix = ((DataBufferInt) fastImg.getRaster().getDataBuffer()).getData();
            populatePatternPixels(rng, nativePix);
            System.arraycopy(nativePix, 0, fastPix, 0, nativePix.length);

            nativeFill.invoke(null, nativeImg, 6);
            patchedFill.invoke(null, fastImg, 6);
            assertArrayEquals(nativePix, fastPix, "Real Cubism h.a output diverged");
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void fastMeshOutlinesAndOffEdtApplyMatchNativeAcrossRealHostVersions() throws Exception {
        final Path jar5000 = hostJar("5.0.00");
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5000) && Files.isRegularFile(jar5304));
        for (final Path jarPath : List.of(jar5000, jar5304)) {
            verifyMeshParityOnJar(jarPath);
        }
    }

    private static void verifyMeshParityOnJar(final Path jarPath) throws Exception {
        final TextureAtlasLoadingTransformer transformer = new TextureAtlasLoadingTransformer(true);
        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jarPath, null);
                IsolatedJarLoader fastLoader = new IsolatedJarLoader(jarPath, transformer)) {
            // Large meshes (>= 48 pts) for off-EDT pipeline + small (< 48 pts) for O(E+T) fallback + non-Delaunay.
            final Object nativeLarge = createGridMesh(nativeLoader, GRID_SIDE, true, true);
            final Object fastLarge = createGridMesh(fastLoader, GRID_SIDE, true, true);
            final Object nativeLargePath = createGridMesh(nativeLoader, GRID_SIDE, true, false);
            final Object fastLargePath = createGridMesh(fastLoader, GRID_SIDE, true, false);
            final Object nativeSmall = createGridMesh(nativeLoader, SMALL_GRID_SIDE, true, true);
            final Object fastSmall = createGridMesh(fastLoader, SMALL_GRID_SIDE, true, true);
            final Object nativeNonDelaunay = createGridMesh(nativeLoader, GRID_SIDE, false, false);
            final Object fastNonDelaunay = createGridMesh(fastLoader, GRID_SIDE, false, false);

            // Compare b.b outline extraction bit-for-bit before solve mutates auto edges.
            final Object nativeOps = nativeLoader
                    .loadClass("com.live2d.graphics3d.editableMesh.b")
                    .getField("a")
                    .get(null);
            final Object fastOps = fastLoader
                    .loadClass("com.live2d.graphics3d.editableMesh.b")
                    .getField("a")
                    .get(null);
            final Method nativeOutline = nativeOps.getClass().getMethod("b", nativeLarge.getClass());
            final Method fastOutline = fastOps.getClass().getMethod("b", fastLarge.getClass());
            assertContourListsEqual((List<?>) nativeOutline.invoke(nativeOps, nativeLarge), (List<?>)
                    fastOutline.invoke(fastOps, fastLarge));

            solveNativeMesh(nativeLarge);
            solveNativeMesh(nativeLargePath);
            solveNativeMesh(nativeSmall);
            solveNativeMesh(nativeNonDelaunay);

            // Stage CArtMeshSource (extension & direct), CArtPathSource, and non-Delaunay through
            // resolveDrawableGroups.
            final List<Object> fastArtSources = List.of(
                    buildDrawableHolder(fastLoader, fastLarge, false),
                    buildArtPathHolder(fastLoader, fastLargePath),
                    buildArtPathHolder(fastLoader, fastSmall),
                    buildDrawableHolder(fastLoader, fastNonDelaunay, true));
            final Map<Object, List<Object>> drawables = Map.of("img", fastArtSources);
            final MethodHandle computeGroups = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "returnDrawables",
                            MethodType.methodType(HashMap.class, Object.class, Object.class));
            final MethodHandle runInit = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "runFastInit",
                            MethodType.methodType(void.class, Object.class));
            final InitState initState = new InitState(
                    drawables,
                    fastOps.getClass(),
                    computeGroups,
                    List.of(fastLarge, fastLargePath, fastSmall, fastNonDelaunay));

            assertFalse(TextureAtlasLoading.isInitializing());
            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(initState, runInit);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
            assertFalse(TextureAtlasLoading.isInitializing());

            assertMeshStateEqual(nativeLarge, fastLarge);
            assertMeshStateEqual(nativeLargePath, fastLargePath);
            assertMeshStateEqual(nativeSmall, fastSmall);
            assertMeshStateEqual(nativeNonDelaunay, fastNonDelaunay);
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void singlePassSnapshotAndFallbackPathsMatchNativeAcrossRealHostVersions() throws Exception {
        final Path jar5000 = hostJar("5.0.00");
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5000) && Files.isRegularFile(jar5304));
        for (final Path jarPath : List.of(jar5000, jar5304)) {
            verifySnapshotAndFallbackParityOnJar(jarPath);
        }
    }

    private static void verifySnapshotAndFallbackParityOnJar(final Path jarPath) throws Exception {
        final TextureAtlasLoadingTransformer transformer = new TextureAtlasLoadingTransformer(true);
        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jarPath, null);
                IsolatedJarLoader fastLoader = new IsolatedJarLoader(jarPath, transformer)) {
            // 1. Verify single-pass OutlineSnapshot points and fixedEdgeU/fixedEdgeV match exact host edge order.
            final Object fastGrid = createGridMesh(fastLoader, GRID_SIDE, true, true);
            final TextureAtlasMeshFastOps.OutlineSnapshot snapshot;
            try {
                snapshot = TextureAtlasMeshFastOps.extractOutlinesAndPoints(fastGrid);
            } catch (Throwable failure) {
                throw new AssertionError("extractOutlinesAndPoints failed on " + jarPath, failure);
            }
            assertSame(fastGrid.getClass().getMethod("getPoints").invoke(fastGrid), snapshot.points());
            final Class<?> edgeTypeClass = fastLoader.loadClass("com.live2d.graphics3d.editableMesh.MEdge$EdgeType");
            final Object autoType = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
            final List<?> allEdges =
                    (List<?>) fastGrid.getClass().getMethod("getEdges").invoke(fastGrid);
            final List<Integer> expectedU = new ArrayList<>();
            final List<Integer> expectedV = new ArrayList<>();
            for (final Object edge : allEdges) {
                if (edge.getClass().getMethod("getType").invoke(edge) != autoType) {
                    expectedU.add((int) edge.getClass().getMethod("getIndex1").invoke(edge));
                    expectedV.add((int) edge.getClass().getMethod("getIndex2").invoke(edge));
                }
            }
            assertArrayEquals(expectedU.stream().mapToInt(Integer::intValue).toArray(), snapshot.fixedEdgeU());
            assertArrayEquals(expectedV.stream().mapToInt(Integer::intValue).toArray(), snapshot.fixedEdgeV());

            // 2. Verify all-auto-edge (EMPTY_CONTOURS) and mutated-revision (STALE) paths fall back cleanly to native.
            final Object nativeAutoOnly = createAutoOnlyGridMesh(nativeLoader, GRID_SIDE);
            final Object fastAutoOnly = createAutoOnlyGridMesh(fastLoader, GRID_SIDE);
            final Object nativeStale = createGridMesh(nativeLoader, GRID_SIDE, true, true);
            final Object fastStale = createGridMesh(fastLoader, GRID_SIDE, true, true);

            final Object fastOps = fastLoader
                    .loadClass("com.live2d.graphics3d.editableMesh.b")
                    .getField("a")
                    .get(null);
            final List<Object> fastSources = List.of(
                    buildDrawableHolder(fastLoader, fastAutoOnly, false), buildArtPathHolder(fastLoader, fastStale));
            final Map<Object, List<Object>> drawables = Map.of("img", fastSources);
            final MethodHandle computeGroups = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "returnDrawables",
                            MethodType.methodType(HashMap.class, Object.class, Object.class));
            final MethodHandle runFallbackInit = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "runFallbackPathsInit",
                            MethodType.methodType(void.class, Object.class));
            final FallbackInitState state =
                    new FallbackInitState(drawables, fastOps.getClass(), computeGroups, fastAutoOnly, fastStale);

            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(state, runFallbackInit);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });

            // Apply the same revision bump to nativeStale before native solve so versions match.
            bumpEdgeRevision(nativeStale);
            solveNativeMesh(nativeAutoOnly);
            solveNativeMesh(nativeStale);

            assertMeshStateEqual(nativeAutoOnly, fastAutoOnly);
            assertMeshStateEqual(nativeStale, fastStale);
        }
    }

    @SuppressWarnings("unused")
    private static void runFallbackPathsInit(final Object rawState) throws Throwable {
        final FallbackInitState state = (FallbackInitState) rawState;
        TextureAtlasLoading.resolveDrawableGroups(
                state.drawables(), new Object(), state.meshOpsClass(), state.compute());
        assertTrue(
                TextureAtlasLoading.meshBatch().isPrepared(state.autoOnlyMesh()),
                "All-auto-edge mesh must be scheduled so EMPTY_CONTOURS path executes");
        assertTrue(
                TextureAtlasLoading.meshBatch().isPrepared(state.staleMesh()),
                "Stale mesh must be scheduled before revision mutation");

        // All-auto-edge mesh produces EMPTY_CONTOURS and must cleanly decline prepared apply.
        assertFalse(TextureAtlasParallelMeshes.tryApplyPrepared(state.autoOnlyMesh()));
        solveNativeMesh(state.autoOnlyMesh());

        // Mutate edge revision before apply so STALE revision check rejects the prepared task.
        bumpEdgeRevision(state.staleMesh());
        assertFalse(TextureAtlasParallelMeshes.tryApplyPrepared(state.staleMesh()));
        solveNativeMesh(state.staleMesh());
    }

    private static void bumpEdgeRevision(final Object mesh) throws Exception {
        final Field versionField = findDeclaredField(mesh.getClass(), "_edge_edit_version");
        versionField.setInt(mesh, versionField.getInt(mesh) + 1);
    }

    private static Object createAutoOnlyGridMesh(final ClassLoader loader, final int side) throws Exception {
        final Class<?> meshClass = loader.loadClass("com.live2d.graphics3d.editableMesh.GEditableMesh2");
        final Class<?> pointTypeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MPoint2$PointType");
        final Class<?> edgeTypeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge$EdgeType");
        final Object mesh = meshClass.getConstructor().newInstance();
        meshClass.getMethod("setUseDelaunayTriangulation", boolean.class).invoke(mesh, true);

        final Object normalPt = pointTypeClass.getField("NORMAL").get(null);
        final Object autoTriEdge = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
        final Method addPoint = meshClass.getMethod("addPoint", float.class, float.class, pointTypeClass, long.class);
        final Method addEdge =
                meshClass.getMethod("addEdgeIfNotExists", int.class, int.class, edgeTypeClass, boolean.class);
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                addPoint.invoke(mesh, x * POINT_SPACING, y * POINT_SPACING, normalPt, -1L);
            }
        }
        for (int x = 0; x < side - 1; x++) {
            addEdge.invoke(mesh, x, x + 1, autoTriEdge, false);
        }
        return mesh;
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void parallelPreviewScalingMatchesNativePixelByPixel() throws Throwable {
        final Path jar5000 = hostJar("5.0.00");
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5000) && Files.isRegularFile(jar5304));
        for (final Path jarPath : List.of(jar5000, jar5304)) {
            verifyPreviewParityOnJar(jarPath);
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void confirmBridgeAtlasMapMatchesNativeAndDropsGc() throws Exception {
        final Path jar5000 = hostJar("5.0.00");
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5000) && Files.isRegularFile(jar5304));
        for (final Path jarPath : List.of(jar5000, jar5304)) {
            verifyConfirmParityOnJar(jarPath);
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void uiListDelegateBindsCleanlyAcrossHostVersions() throws Exception {
        final List<Path> jars = allAvailableHostJars();
        Assumptions.assumeFalse(jars.isEmpty(), "Host artifacts directory is absent");
        for (final Path jarPath : jars) {
            try (IsolatedJarLoader patchedLoader =
                    new IsolatedJarLoader(jarPath, new TextureAtlasUiListTransformer())) {
                final Class<?> listClass =
                        patchedLoader.loadClass(TextureAtlasUiListTransformer.MODEL_IMAGE_LIST.replace('/', '.'));
                // Verify real host binding succeeds across versions and null short-circuits cleanly.
                assertTrue(TextureAtlasUiListDelegate.canBind(listClass), "UiListHost failed to bind on " + jarPath);
                assertFalse(TextureAtlasUiListDelegate.tryUpdateList(null));
                assertNotNull(listClass);
            }
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void uiListUpdateMatchesNativeAcrossAllModesAndShortCircuitsPartFiltering() throws Exception {
        final Path jar5000 = hostJar("5.0.00");
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5000) && Files.isRegularFile(jar5304));

        // 5.0.00 has no filterByParts field: verify all 5 filter modes match native updateList().
        verifyUiListParityOnJar(jar5000, false);

        // 5.3.04 has filterByParts field: verify all 5 filter modes for null, empty, and non-empty part filters,
        // and verify short-circuiting skips getAllArtMeshes() when filterParts is null or empty.
        verifyUiListParityOnJar(jar5304, true);
    }

    private static void verifyUiListParityOnJar(final Path jarPath, final boolean hasPartFilter) throws Exception {
        final UUID imgUsedSelectedId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        final UUID imgUsedUnselectedId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        final UUID imgUnusedVisibleId = UUID.fromString("00000000-0000-0000-0000-000000000003");
        final UUID imgUnusedHiddenId = UUID.fromString("00000000-0000-0000-0000-000000000004");
        final UUID partAId = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        final UUID partBId = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
        final List<UUID> imageOrder =
                List.of(imgUsedSelectedId, imgUsedUnselectedId, imgUnusedVisibleId, imgUnusedHiddenId);

        final List<String> imageNames = List.of("img-0", "img-1", "img-2", "img-3");

        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jarPath, stripArtMeshStaticInit(null));
                IsolatedJarLoader patchedLoader =
                        new IsolatedJarLoader(jarPath, stripArtMeshStaticInit(new TextureAtlasUiListTransformer()))) {
            final UiListFixture nativeFixture = buildUiListFixture(nativeLoader, imageOrder, partAId, partBId);
            final UiListFixture patchedFixture = buildUiListFixture(patchedLoader, imageOrder, partAId, partBId);

            assertEquals(hasPartFilter, nativeFixture.filterByPartsField() != null);
            assertEquals(hasPartFilter, patchedFixture.filterByPartsField() != null);

            final List<List<UUID>> partFilterCases =
                    hasPartFilter ? List.of(List.of(), List.of(partAId), List.of(partBId)) : List.of();

            // Always test null filterByParts (or no-filterByParts on 5.0.00).
            verifyAllModesParity(nativeFixture, patchedFixture, null);
            for (final List<UUID> filterCase : partFilterCases) {
                verifyAllModesParity(nativeFixture, patchedFixture, filterCase);
            }

            if (hasPartFilter) {
                // Break CModelSource.drawableSourceSet so any call to getAllArtMeshes() throws NPE.
                findDeclaredField(patchedFixture.modelSource().getClass(), "drawableSourceSet")
                        .set(patchedFixture.modelSource(), null);

                // Select CASE_ALL (first mode enum value whose switchMap entry is 1).
                final Object caseAllMode = findModeEnum(patchedFixture, 1);
                setComboMode(patchedFixture, caseAllMode);

                // filterParts == null must short-circuit without calling getAllArtMeshes().
                patchedFixture.filterByPartsField().set(patchedFixture.listWidget(), null);
                assertTrue(
                        TextureAtlasUiListDelegate.tryUpdateList(patchedFixture.listWidget()),
                        "Null filterByParts must short-circuit without invoking getAllArtMeshes()");
                assertEquals(imageNames, readDisplayedImageNames(patchedFixture));

                // Empty filterParts must short-circuit to empty list without calling getAllArtMeshes().
                patchedFixture.filterByPartsField().set(patchedFixture.listWidget(), List.of());
                assertTrue(
                        TextureAtlasUiListDelegate.tryUpdateList(patchedFixture.listWidget()),
                        "Empty filterByParts must short-circuit without invoking getAllArtMeshes()");
                assertEquals(List.of(), readDisplayedImageNames(patchedFixture));

                // Non-empty filterParts requires getAllArtMeshes(), so broken drawableSourceSet must trigger fallback.
                patchedFixture
                        .filterByPartsField()
                        .set(
                                patchedFixture.listWidget(),
                                List.of(patchedFixture.partGuids().get(partAId)));
                assertFalse(
                        TextureAtlasUiListDelegate.tryUpdateList(patchedFixture.listWidget()),
                        "Non-empty filterByParts must fall back cleanly when getAllArtMeshes() fails");
            }
        }
    }

    private static void verifyAllModesParity(
            final UiListFixture nativeFixture, final UiListFixture patchedFixture, final List<UUID> partFilterIds)
            throws Exception {
        if (nativeFixture.filterByPartsField() != null) {
            nativeFixture
                    .filterByPartsField()
                    .set(nativeFixture.listWidget(), toPartGuidList(nativeFixture, partFilterIds));
            patchedFixture
                    .filterByPartsField()
                    .set(patchedFixture.listWidget(), toPartGuidList(patchedFixture, partFilterIds));
        }

        final Object[] nativeModes = nativeFixture.modeEnumValues();
        final Object[] patchedModes = patchedFixture.modeEnumValues();
        assertEquals(5, nativeModes.length, "Expected 5 filter modes on TAE_ModelImageList$b");
        assertEquals(nativeModes.length, patchedModes.length);

        for (int i = 0; i < nativeModes.length; i++) {
            setComboMode(nativeFixture, nativeModes[i]);
            setComboMode(patchedFixture, patchedModes[i]);

            nativeFixture.listWidget().getClass().getMethod("updateList").invoke(nativeFixture.listWidget());
            assertTrue(
                    TextureAtlasUiListDelegate.tryUpdateList(patchedFixture.listWidget()),
                    "Delegate updateList failed for mode " + patchedModes[i] + " filter=" + partFilterIds);

            final List<String> expected = readDisplayedImageNames(nativeFixture);
            final List<String> actual = readDisplayedImageNames(patchedFixture);
            assertEquals(
                    expected,
                    actual,
                    "Displayed items diverged for mode " + patchedModes[i] + " filter=" + partFilterIds);
            if (partFilterIds == null) {
                assertFalse(expected.isEmpty(), "Fixture should produce non-empty items for mode " + patchedModes[i]);
            } else if (partFilterIds.isEmpty()) {
                assertTrue(expected.isEmpty(), "Empty part filter must produce empty list for mode " + patchedModes[i]);
            }
        }
    }

    private static List<Object> toPartGuidList(final UiListFixture fixture, final List<UUID> ids) {
        if (ids == null) {
            return null;
        }
        final List<Object> out = new ArrayList<>(ids.size());
        for (final UUID id : ids) {
            out.add(fixture.partGuids().get(id));
        }
        return out;
    }

    private static Object findModeEnum(final UiListFixture fixture, final int switchCase) throws Exception {
        final Class<?> switchClass = fixture.loader()
                .loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList$e");
        final int[] switchMap = (int[]) findDeclaredField(switchClass, "a").get(null);
        for (final Object mode : fixture.modeEnumValues()) {
            if (switchMap[((Enum<?>) mode).ordinal()] == switchCase) {
                return mode;
            }
        }
        throw new IllegalStateException("No mode enum for switch case " + switchCase);
    }

    private static void setComboMode(final UiListFixture fixture, final Object mode) throws Exception {
        EventQueue.invokeAndWait(() -> {
            try {
                fixture.comboBox()
                        .getClass()
                        .getMethod("setSelectedItem", Object.class)
                        .invoke(fixture.comboBox(), mode);
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
    }

    private static List<String> readDisplayedImageNames(final UiListFixture fixture) throws Exception {
        final Object jList =
                fixture.listControl().getClass().getMethod("getJList").invoke(fixture.listControl());
        final javax.swing.ListModel<?> listModel = (javax.swing.ListModel<?>)
                jList.getClass().getMethod("getModel").invoke(jList);
        final int size = listModel.getSize();
        final List<String> names = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            final Object item = listModel.getElementAt(i);
            final Object modelImage = item.getClass().getMethod("a").invoke(item);
            names.add((String) modelImage.getClass().getMethod("getName").invoke(modelImage));
        }
        return names;
    }

    private static UiListFixture buildUiListFixture(
            final ClassLoader loader, final List<UUID> imageOrder, final UUID partAId, final UUID partBId)
            throws Exception {
        final Class<?> listClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList");
        final Class<?> modeEnumClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList$b");
        final Class<?> itemClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList$d");
        final Class<?> dataModelClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE_DataModel");
        final Class<?> editLayerClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE__EditLayer_ModelImage");
        final Class<?> containerLayerClass = loader.loadClass("jp.noids.design.layer.core.ContainerLayer");
        final Class<?> iLayerClass = loader.loadClass("jp.noids.design.layer.core.ILayer");
        final Class<?> selectionMgrClass = loader.loadClass("jp.noids.framework.f.f");
        final Class<?> layerSelectionClass = loader.loadClass("jp.noids.design.layer.c.b");
        final Class<?> selectorIdClass = loader.loadClass("jp.noids.framework.ID$Selector");
        final Class<?> selectorBaseClass = loader.loadClass("jp.noids.framework.f.b");
        final Class<?> modelSourceClass = loader.loadClass("com.live2d.cubism.doc.model.CModelSource");
        final Class<?> modelImageClass = loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
        final Class<?> guidClass = loader.loadClass("com.live2d.type.CModelImageGuid");
        final Class<?> partGuidClass = loader.loadClass("com.live2d.type.CPartGuid");
        final Class<?> artMeshClass = loader.loadClass("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource");
        final Class<?> texExtClass =
                loader.loadClass("com.live2d.cubism.doc.model.extension.textureInput.CTextureInputExtension");
        final Class<?> texInputModelImgClass =
                loader.loadClass("com.live2d.cubism.doc.model.extension.textureInput.CTextureInput_ModelImage");
        final Class<?> comboClass = loader.loadClass("com.live2d.ui.control.CComboBox");
        final Class<?> cListClass = loader.loadClass("com.live2d.ui.control.CList");

        final Object modelSource = modelSourceClass.getConstructor().newInstance();
        final Object textureManager =
                modelSourceClass.getMethod("getTextureManager").invoke(modelSource);
        findDeclaredField(textureManager.getClass(), "_modelSource").set(textureManager, modelSource);
        final Object drawableSourceSet =
                findDeclaredField(modelSourceClass, "drawableSourceSet").get(modelSource);
        @SuppressWarnings("unchecked")
        final List<Object> drawableSources = (List<Object>)
                findDeclaredField(drawableSourceSet.getClass(), "_sources").get(drawableSourceSet);

        final Object partAGuid = partGuidClass.getConstructor(UUID.class).newInstance(partAId);
        final Object partBGuid = partGuidClass.getConstructor(UUID.class).newInstance(partBId);
        final Map<UUID, Object> partGuids = Map.of(partAId, partAGuid, partBId, partBGuid);

        final List<Object> modelImages = new ArrayList<>();
        final ArrayList<Object> listItems = new ArrayList<>();
        final HashMap<Object, java.util.HashSet<Object>> drawableMap = new HashMap<>();

        for (int i = 0; i < imageOrder.size(); i++) {
            final UUID uuid = imageOrder.get(i);
            final Object guid = guidClass.getConstructor(UUID.class).newInstance(uuid);
            final Object modelImage = allocateInstance(modelImageClass);
            findDeclaredField(modelImageClass, "guid").set(modelImage, guid);
            findDeclaredField(modelImageClass, "name").set(modelImage, "img-" + i);
            findDeclaredField(modelImageClass, "_modelSource").set(modelImage, modelSource);
            modelImages.add(modelImage);

            final Object item = allocateInstance(itemClass);
            findDeclaredField(itemClass, "a").set(item, modelImage);
            listItems.add(item);

            final Object artMesh = allocateInstance(artMeshClass);
            findDeclaredField(artMeshClass, "parentGuid").set(artMesh, (i % 2 == 0) ? partAGuid : partBGuid);
            // Make index 3 (imgUnusedHidden) invisible so CASE_UNUSED_VISIBLE excludes it.
            findDeclaredField(artMeshClass, "isVisible").setBoolean(artMesh, i != 3);
            findDeclaredField(artMeshClass, "isVisibleInHierarchy").setBoolean(artMesh, i != 3);
            final Object extensions = loader.loadClass("com.live2d.type.CArrayList")
                    .getConstructor()
                    .newInstance();
            findDeclaredField(artMeshClass, "_extensions").set(artMesh, extensions);

            final Object texExt = texExtClass.getConstructor().newInstance();
            final Object texInput = texInputModelImgClass.getConstructor().newInstance();
            findDeclaredField(texInputModelImgClass, "_modelImageGuid").set(texInput, guid);
            texExtClass
                    .getMethod(
                            "addTextureInput",
                            loader.loadClass("com.live2d.cubism.doc.model.extension.textureInput.ACTextureInput"))
                    .invoke(texExt, texInput);
            @SuppressWarnings("unchecked")
            final List<Object> exts = (List<Object>) extensions;
            exts.add(texExt);

            drawableSources.add(artMesh);
            final java.util.HashSet<Object> set = new java.util.HashSet<>();
            set.add(artMesh);
            drawableMap.put(guid, set);
        }

        // Build one atlas page containing edit layers for image 0 (used + selected) and image 1 (used + unselected).
        final Object layer0 = allocateInstance(editLayerClass);
        findDeclaredField(editLayerClass, "modelImage").set(layer0, modelImages.get(0));
        final Object layer1 = allocateInstance(editLayerClass);
        findDeclaredField(editLayerClass, "modelImage").set(layer1, modelImages.get(1));

        final Object container = containerLayerClass.getConstructor().newInstance();
        final Method addChild = containerLayerClass.getMethod("addChild", iLayerClass);
        addChild.invoke(container, layer0);
        addChild.invoke(container, layer1);

        final Object selectionMgr = selectionMgrClass.getConstructor().newInstance();
        final Object layerSelection = layerSelectionClass.getConstructor().newInstance();
        layerSelectionClass.getMethod("a", iLayerClass).invoke(layerSelection, layer0);
        final Object selectorKey = layerSelectionClass.getField("a").get(null);
        selectionMgrClass
                .getMethod("a", selectorIdClass, selectorBaseClass)
                .invoke(selectionMgr, selectorKey, layerSelection);

        // Locate page class from TAE_DataModel's ArrayList field whose generic type is in atlasEditor.impl.
        Field pagesField = null;
        Class<?> pageClass = null;
        for (final Field f : dataModelClass.getDeclaredFields()) {
            if (f.getType() == ArrayList.class) {
                final String generic = f.getGenericType().getTypeName();
                if (generic.contains("atlasEditor.impl.")) {
                    f.setAccessible(true);
                    pagesField = f;
                    final int lt = generic.indexOf('<');
                    final int gt = generic.lastIndexOf('>');
                    pageClass = loader.loadClass(generic.substring(lt + 1, gt));
                    break;
                }
            }
        }
        assertNotNull(pagesField, "Could not locate pages ArrayList field on TAE_DataModel");

        final Object page = allocateInstance(pageClass);
        findDeclaredField(pageClass, "c").set(page, container);
        findDeclaredField(pageClass, "d").set(page, selectionMgr);

        final ArrayList<Object> pages = new ArrayList<>();
        pages.add(page);

        final Object dataModel = allocateInstance(dataModelClass);
        findDeclaredField(dataModelClass, "c").set(dataModel, modelSource);
        findDeclaredField(dataModelClass, "d")
                .set(dataModel, allocateInstance(loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.f")));
        findDeclaredField(dataModelClass, "f").set(dataModel, drawableMap);
        pagesField.set(dataModel, pages);

        final Object[] modeEnumValues = modeEnumClass.getEnumConstants();
        final Object[] uiControls = new Object[2];
        EventQueue.invokeAndWait(() -> {
            try {
                uiControls[0] = comboClass.getConstructor(List.class).newInstance(List.of(modeEnumValues));
                uiControls[1] = cListClass.getConstructor().newInstance();
            } catch (Exception failure) {
                throw new RuntimeException(failure);
            }
        });
        final Object comboBox = uiControls[0];
        final Object listControl = uiControls[1];

        final Object listWidget = allocateInstance(listClass);
        findDeclaredField(listClass, "taeDataModel").set(listWidget, dataModel);
        findDeclaredField(listClass, "comboSelector").set(listWidget, comboBox);
        findDeclaredField(listClass, "allUsingModelImages").set(listWidget, listItems);
        findDeclaredField(listClass, "listModelImage").set(listWidget, listControl);

        Field filterByPartsField = null;
        try {
            filterByPartsField = listClass.getDeclaredField("filterByParts");
            filterByPartsField.setAccessible(true);
        } catch (NoSuchFieldException absentOn5000) {
            filterByPartsField = null;
        }

        return new UiListFixture(
                loader,
                dataModel,
                listWidget,
                modelSource,
                modelImages,
                comboBox,
                listControl,
                modeEnumValues,
                filterByPartsField,
                partGuids);
    }

    private static java.lang.instrument.ClassFileTransformer stripArtMeshStaticInit(
            final java.lang.instrument.ClassFileTransformer delegate) {
        final String artMeshInternal = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
        return new java.lang.instrument.ClassFileTransformer() {
            @Override
            public byte[] transform(
                    final ClassLoader loader,
                    final String className,
                    final Class<?> classBeingRedefined,
                    final ProtectionDomain protectionDomain,
                    final byte[] bytes)
                    throws java.lang.instrument.IllegalClassFormatException {
                byte[] current = delegate == null
                        ? bytes
                        : delegate.transform(loader, className, classBeingRedefined, protectionDomain, bytes);
                if (current == null) {
                    current = bytes;
                }
                if (!artMeshInternal.equals(className)) {
                    return current;
                }
                final ClassReader cr = new ClassReader(current);
                final ClassWriter cw = new ClassWriter(cr, 0);
                cr.accept(
                        new ClassVisitor(Opcodes.ASM9, cw) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String desc,
                                    final String sig,
                                    final String[] ex) {
                                final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                                if ("<clinit>".equals(name) && "()V".equals(desc)) {
                                    mv.visitCode();
                                    mv.visitInsn(Opcodes.RETURN);
                                    mv.visitMaxs(0, 0);
                                    mv.visitEnd();
                                    return null;
                                }
                                return mv;
                            }
                        },
                        0);
                return cw.toByteArray();
            }
        };
    }

    private record UiListFixture(
            ClassLoader loader,
            Object dataModel,
            Object listWidget,
            Object modelSource,
            List<Object> modelImages,
            Object comboBox,
            Object listControl,
            Object[] modeEnumValues,
            Field filterByPartsField,
            Map<UUID, Object> partGuids) {}

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void asyncPreviewBackfillBindsRealHostUiAndRefreshesModelImageList() throws Throwable {
        final Path jar5000 = hostJar("5.0.00");
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5000) && Files.isRegularFile(jar5304));
        for (final Path jarPath : List.of(jar5000, jar5304)) {
            verifyAsyncPreviewUiRefreshOnJar(jarPath);
        }
    }

    private static void verifyAsyncPreviewUiRefreshOnJar(final Path jarPath) throws Throwable {
        final UUID img0 = UUID.fromString("00000000-0000-0000-0000-000000000101");
        final UUID img1 = UUID.fromString("00000000-0000-0000-0000-000000000102");
        final UUID img2 = UUID.fromString("00000000-0000-0000-0000-000000000103");
        final UUID img3 = UUID.fromString("00000000-0000-0000-0000-000000000104");
        final UUID partA = UUID.fromString("00000000-0000-0000-0000-000000000201");
        final UUID partB = UUID.fromString("00000000-0000-0000-0000-000000000202");

        final BufferedImage largeSrc = new BufferedImage(640, 480, BufferedImage.TYPE_INT_ARGB);
        populatePatternPixels(
                new Random(SEED + 19), ((DataBufferInt) largeSrc.getRaster().getDataBuffer()).getData());

        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jarPath, null);
                IsolatedJarLoader patchedLoader = new IsolatedJarLoader(
                        jarPath, stripArtMeshStaticInit(new TextureAtlasLoadingTransformer(true)))) {
            final Object nativeLayer = createPreviewLayer(nativeLoader, largeSrc, false);
            final int[] expectedPixels = extractPreviewPixels(nativeLayer);
            assertNotNull(expectedPixels);

            final UiListFixture fixture =
                    buildUiListFixture(patchedLoader, List.of(img0, img1, img2, img3), partA, partB);
            final Class<?> dataModelClass = fixture.dataModel().getClass();
            assertTrue(
                    TextureAtlasPreviewImages.canBindUiAccessorForTest(dataModelClass),
                    "Declarative atlas-preview-images bindings must bind TAE_DataModel on " + jarPath);

            // Wire TAE_DataModel.d (f) -> f.<dialog> (f$b) -> f$b.<panel> (v) -> v.<list> (TAE_ModelImageList) so real
            // host TAE_DataModel.d() and TAE_DataModel.e() resolve our panel and list widget across 5.0.00..5.3.05.
            final Class<?> dialogClass = patchedLoader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.f$b");
            final Class<?> panelClass = patchedLoader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.v");
            final Object controller = findDeclaredField(dataModelClass, "d").get(fixture.dataModel());
            final Object dialog = allocateInstance(dialogClass);
            final Object panel = allocateInstance(panelClass);
            findInstanceFieldByType(panelClass, fixture.listWidget().getClass()).set(panel, fixture.listWidget());
            findInstanceFieldByType(dialogClass, panelClass).set(dialog, panel);
            findInstanceFieldByType(controller.getClass(), dialogClass).set(controller, dialog);

            // Attach real CImageResource instances so both layer preview scaling and TAE_ModelImageList$d.c()
            // thumbnails execute against real host images.
            final Class<?> imgResClass = patchedLoader.loadClass("com.live2d.graphics.CImageResource");
            final Class<?> affineClass = patchedLoader.loadClass("com.live2d.type.CAffine");
            final Class<?> groupClass =
                    patchedLoader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImageGroup");
            final Class<?> modelImageClass =
                    patchedLoader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
            final Object texMgr = fixture.modelSource()
                    .getClass()
                    .getMethod("getTextureManager")
                    .invoke(fixture.modelSource());
            final Object group = groupClass.getConstructor(String.class).newInstance("default");
            @SuppressWarnings("unchecked")
            final List<Object> groups = (List<Object>)
                    findDeclaredField(texMgr.getClass(), "_modelImageGroups").get(texMgr);
            groups.add(group);
            final Class<?> itemClass = patchedLoader.loadClass(
                    "com.live2d.cubism.doc.modeling.ui.atlasEditor.modelImageList.TAE_ModelImageList$d");
            final ArrayList<Object> realItems =
                    new ArrayList<>(fixture.modelImages().size());
            for (final Object modelImage : fixture.modelImages()) {
                final Object imgRes = imgResClass
                        .getConstructor(BufferedImage.class, boolean.class)
                        .newInstance(largeSrc, false);
                findDeclaredField(modelImageClass, "_filteredImage").set(modelImage, imgRes);
                findDeclaredField(modelImageClass, "_materialLocalToCanvasTransform")
                        .set(modelImage, affineClass.getConstructor().newInstance());
                groupClass
                        .getMethod(
                                "addModelImage$default",
                                groupClass,
                                modelImageClass,
                                int.class,
                                int.class,
                                Object.class)
                        .invoke(null, group, modelImage, -1, 2, null);
                realItems.add(itemClass.getConstructor(modelImageClass).newInstance(modelImage));
            }
            findDeclaredField(fixture.listWidget().getClass(), "allUsingModelImages")
                    .set(fixture.listWidget(), realItems);

            setComboMode(fixture, findModeEnum(fixture, 1));
            assertEquals(
                    List.of(),
                    readDisplayedImageNames(fixture),
                    "Model image list should start empty before async backfill completes");

            final List<Object> createdLayers = new ArrayList<>();
            final MethodHandle init = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "buildRealHostPreviewLayer",
                            MethodType.methodType(void.class, Object.class));
            final Object modelImage0 = fixture.modelImages().get(0);
            final RealHostPreviewContext context =
                    new RealHostPreviewContext(patchedLoader, fixture, modelImage0, createdLayers);
            // Attach context on the EDT so TextureAtlasLoading.run receives the real TAE_DataModel instance.
            EventQueue.invokeAndWait(() -> {
                REAL_HOST_PREVIEW_CONTEXT.set(context);
                try {
                    TextureAtlasLoading.run(fixture.dataModel(), init);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                } finally {
                    REAL_HOST_PREVIEW_CONTEXT.remove();
                }
            });

            assertTrue(
                    TextureAtlasPreviewImages.awaitActiveAsyncSessionForTest(10, TimeUnit.SECONDS),
                    "Async preview backfill did not complete in time on " + jarPath);
            EventQueue.invokeAndWait(() -> {});

            assertEquals(1, createdLayers.size());
            final Object layer = createdLayers.get(0);
            assertArrayEquals(
                    expectedPixels,
                    extractPreviewPixels(layer),
                    "Async backfilled preview pixels diverged on " + jarPath);
            assertTrue(
                    (boolean) layer.getClass().getMethod("getDirty$cubism").invoke(layer),
                    "Edit layer must be marked dirty after async preview backfill on " + jarPath);

            // Verify TAE_ModelImageList was refreshed automatically on EDT without manual updateList() calls.
            assertEquals(
                    List.of("img-0", "img-1", "img-2", "img-3"),
                    readDisplayedImageNames(fixture),
                    "TAE_ModelImageList should be refreshed automatically on async preview completion on " + jarPath);
            final Object jList =
                    fixture.listControl().getClass().getMethod("getJList").invoke(fixture.listControl());
            final javax.swing.ListModel<?> listModel = (javax.swing.ListModel<?>)
                    jList.getClass().getMethod("getModel").invoke(jList);
            for (int i = 0; i < listModel.getSize(); i++) {
                final Object item = listModel.getElementAt(i);
                final Object thumbnail = item.getClass().getMethod("c").invoke(item);
                assertNotNull(thumbnail, "List item " + i + " should produce a non-null thumbnail on " + jarPath);
            }
        }
    }

    private static final ThreadLocal<RealHostPreviewContext> REAL_HOST_PREVIEW_CONTEXT = new ThreadLocal<>();

    @SuppressWarnings("unused")
    private static void buildRealHostPreviewLayer(final Object dataModel) throws Exception {
        final RealHostPreviewContext ctx = REAL_HOST_PREVIEW_CONTEXT.get();
        final ClassLoader loader = ctx.loader();
        final Class<?> atlasClass = loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
        final Class<?> entryClass =
                loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry");
        final Class<?> guidClass = loader.loadClass("com.live2d.type.CModelImageGuid");
        final Class<?> affineClass = loader.loadClass("com.live2d.type.CAffine");
        final Class<?> layerClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE__EditLayer_ModelImage");

        final Object atlas = atlasClass.getConstructor().newInstance();
        findDeclaredField(atlasClass, "_modelSource").set(atlas, ctx.fixture().modelSource());
        final Object guid =
                findDeclaredField(ctx.modelImage().getClass(), "guid").get(ctx.modelImage());
        final Object entry = entryClass
                .getConstructor(atlasClass, guidClass, affineClass)
                .newInstance(atlas, guid, affineClass.getConstructor().newInstance());
        final Object layer = layerClass
                .getConstructor(dataModel.getClass(), atlasClass, entryClass, affineClass, List.class)
                .newInstance(
                        dataModel, atlas, entry, affineClass.getConstructor().newInstance(), List.of());
        assertNull(
                layerClass.getMethod("getPreviewImg$cubism").invoke(layer),
                "Large preview must stay deferred during synchronous initialize");
        layerClass.getMethod("setDirty$cubism", boolean.class).invoke(layer, false);
        ctx.outLayers().add(layer);
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void smallMeshBatchedTriangulationMatchesNativeWithMasksBlendModesAndDrawOrder() throws Exception {
        final Path jar5000 = hostJar("5.0.00");
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5000) && Files.isRegularFile(jar5304));
        for (final Path jarPath : List.of(jar5000, jar5304)) {
            verifySmallMeshBatchedParityOnJar(jarPath);
        }
    }

    private static void verifySmallMeshBatchedParityOnJar(final Path jarPath) throws Exception {
        final int[] sides = {3, 4, 5, 6, 3, 4, 5, 6}; // 9, 16, 25, 36 pts (all < 48)
        final String[] blendModes = {"NORMAL", "ADD", "MULTIPLY", "NORMAL", "ADD", "MULTIPLY", "NORMAL", "ADD"};
        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jarPath, stripArtMeshStaticInit(null));
                IsolatedJarLoader fastLoader = new IsolatedJarLoader(
                        jarPath, stripArtMeshStaticInit(new TextureAtlasLoadingTransformer(true)))) {
            final List<Object> nativeMeshes = new ArrayList<>(sides.length);
            final List<Object> fastMeshes = new ArrayList<>(sides.length);
            final List<Object> nativeSources = new ArrayList<>(sides.length);
            final List<Object> fastSources = new ArrayList<>(sides.length);
            final List<UUID> meshUuids = new ArrayList<>(sides.length);
            for (int i = 0; i < sides.length; i++) {
                meshUuids.add(new UUID(0x5A11_0000L, i + 1L));
            }

            for (int i = 0; i < sides.length; i++) {
                final Object nativeMesh = createGridMesh(nativeLoader, sides[i], true, true);
                final Object fastMesh = createGridMesh(fastLoader, sides[i], true, true);
                final List<UUID> clipIds =
                        switch (i % 3) {
                            case 1 -> List.of(meshUuids.get(0));
                            case 2 -> List.of(meshUuids.get(0), meshUuids.get(1));
                            default -> List.of();
                        };
                final boolean invertMask = (i % 2) == 1;
                final int drawOrder = 500 + i * 17;

                nativeMeshes.add(nativeMesh);
                fastMeshes.add(fastMesh);
                nativeSources.add(buildConfiguredArtMeshSource(
                        nativeLoader, nativeMesh, meshUuids.get(i), clipIds, invertMask, blendModes[i], drawOrder));
                fastSources.add(buildConfiguredArtMeshSource(
                        fastLoader, fastMesh, meshUuids.get(i), clipIds, invertMask, blendModes[i], drawOrder));
            }

            for (final Object nativeMesh : nativeMeshes) {
                solveNativeMesh(nativeMesh);
            }

            final Object fastOps = fastLoader
                    .loadClass("com.live2d.graphics3d.editableMesh.b")
                    .getField("a")
                    .get(null);
            final Map<Object, List<Object>> drawables = Map.of("small-batch-img", fastSources);
            final MethodHandle computeGroups = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "returnDrawables",
                            MethodType.methodType(HashMap.class, Object.class, Object.class));
            final MethodHandle runSmallInit = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "runSmallBatchInit",
                            MethodType.methodType(void.class, Object.class));
            final InitState initState = new InitState(drawables, fastOps.getClass(), computeGroups, fastMeshes);

            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(initState, runSmallInit);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });

            for (int i = 0; i < sides.length; i++) {
                assertMeshStateEqual(nativeMeshes.get(i), fastMeshes.get(i));
                assertDrawableMetadataEqual(nativeSources.get(i), fastSources.get(i), i);
            }
        }
    }

    @SuppressWarnings("unused")
    private static void runSmallBatchInit(final Object rawState) throws Throwable {
        final InitState state = (InitState) rawState;
        TextureAtlasLoading.resolveDrawableGroups(
                state.drawables(), new Object(), state.meshOpsClass(), state.compute());
        for (int i = 0; i < state.meshes().size(); i++) {
            assertTrue(
                    TextureAtlasLoading.meshBatch().isPrepared(state.meshes().get(i)),
                    "Small mesh " + i + " (<48 points) must be scheduled in a small batch");
        }
        for (final Object mesh : state.meshes()) {
            solveNativeMesh(mesh);
        }
    }

    private static Object buildConfiguredArtMeshSource(
            final ClassLoader loader,
            final Object editableMesh,
            final UUID guidUuid,
            final List<UUID> clipUuids,
            final boolean invertMask,
            final String blendModeName,
            final int drawOrder)
            throws Exception {
        final Class<?> artMeshClass = loader.loadClass("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource");
        final Class<?> extClass =
                loader.loadClass("com.live2d.cubism.doc.model.extension.editableMesh.CEditableMeshExtension");
        final Class<?> guidClass = loader.loadClass("com.live2d.type.CDrawableGuid");
        final Class<?> arrayListClass = loader.loadClass("com.live2d.type.CArrayList");
        final Class<?> colorCompClass = loader.loadClass("com.live2d.cubism.doc.model.drawable.ColorComposition");
        final Class<?> formClass = loader.loadClass("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshForm");

        final Object artMesh = allocateInstance(artMeshClass);
        findDeclaredField(artMeshClass, "guid")
                .set(artMesh, guidClass.getConstructor(UUID.class).newInstance(guidUuid));

        @SuppressWarnings("unchecked")
        final List<Object> extensions =
                (List<Object>) arrayListClass.getConstructor().newInstance();
        final Object ext = extClass.getConstructor().newInstance();
        findDeclaredField(extClass, "editableMesh").set(ext, editableMesh);
        extensions.add(ext);
        findDeclaredField(artMeshClass, "_extensions").set(artMesh, extensions);

        @SuppressWarnings("unchecked")
        final List<Object> clipList =
                (List<Object>) arrayListClass.getConstructor().newInstance();
        for (final UUID clipUuid : clipUuids) {
            clipList.add(guidClass.getConstructor(UUID.class).newInstance(clipUuid));
        }
        findDeclaredField(artMeshClass, "clipGuidList").set(artMesh, clipList);
        findDeclaredField(artMeshClass, "invertClippingMask").setBoolean(artMesh, invertMask);
        findDeclaredField(artMeshClass, "colorComposition")
                .set(artMesh, colorCompClass.getField(blendModeName).get(null));

        @SuppressWarnings("unchecked")
        final List<Object> keyforms =
                (List<Object>) arrayListClass.getConstructor().newInstance();
        final Object form = allocateInstance(formClass);
        findDeclaredField(formClass, "drawOrder").setInt(form, drawOrder);
        keyforms.add(form);
        findDeclaredField(artMeshClass, "keyforms").set(artMesh, keyforms);
        return artMesh;
    }

    private static void assertDrawableMetadataEqual(
            final Object expectedSource, final Object actualSource, final int index) throws Exception {
        final List<?> expectedClips = (List<?>)
                findDeclaredField(expectedSource.getClass(), "clipGuidList").get(expectedSource);
        final List<?> actualClips = (List<?>)
                findDeclaredField(actualSource.getClass(), "clipGuidList").get(actualSource);
        assertEquals(expectedClips.size(), actualClips.size(), "clipGuidList size mismatch at mesh " + index);
        for (int i = 0; i < expectedClips.size(); i++) {
            assertEquals(
                    expectedClips.get(i).toString(),
                    actualClips.get(i).toString(),
                    "clipGuid[" + i + "] mismatch at mesh " + index);
        }
        assertEquals(
                findDeclaredField(expectedSource.getClass(), "invertClippingMask")
                        .getBoolean(expectedSource),
                findDeclaredField(actualSource.getClass(), "invertClippingMask").getBoolean(actualSource),
                "invertClippingMask mismatch at mesh " + index);
        assertEquals(
                findDeclaredField(expectedSource.getClass(), "colorComposition")
                        .get(expectedSource)
                        .toString(),
                findDeclaredField(actualSource.getClass(), "colorComposition")
                        .get(actualSource)
                        .toString(),
                "colorComposition mismatch at mesh " + index);

        final List<?> expectedForms = (List<?>)
                findDeclaredField(expectedSource.getClass(), "keyforms").get(expectedSource);
        final List<?> actualForms =
                (List<?>) findDeclaredField(actualSource.getClass(), "keyforms").get(actualSource);
        assertEquals(expectedForms.size(), actualForms.size(), "keyforms size mismatch at mesh " + index);
        for (int i = 0; i < expectedForms.size(); i++) {
            assertEquals(
                    findDeclaredField(expectedForms.get(i).getClass(), "drawOrder")
                            .getInt(expectedForms.get(i)),
                    findDeclaredField(actualForms.get(i).getClass(), "drawOrder")
                            .getInt(actualForms.get(i)),
                    "drawOrder mismatch at mesh " + index);
        }
    }

    private static void verifyPreviewParityOnJar(final Path jarPath) throws Throwable {
        final TextureAtlasLoadingTransformer transformer = new TextureAtlasLoadingTransformer(true);
        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jarPath, null);
                IsolatedJarLoader patchedLoader = new IsolatedJarLoader(jarPath, transformer)) {
            final BufferedImage largeSrc = new BufferedImage(640, 480, BufferedImage.TYPE_INT_ARGB);
            final BufferedImage smallSrc = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
            final Random rng = new Random(SEED + 7);
            populatePatternPixels(rng, ((DataBufferInt) largeSrc.getRaster().getDataBuffer()).getData());
            populatePatternPixels(rng, ((DataBufferInt) smallSrc.getRaster().getDataBuffer()).getData());

            final Object nativeLargeLayer = createPreviewLayer(nativeLoader, largeSrc, false);
            final Object nativeSmallLayer = createPreviewLayer(nativeLoader, smallSrc, false);

            final List<Object> patchedLayers = new ArrayList<>();
            final MethodHandle previewInit = MethodHandles.lookup()
                    .findStatic(
                            TextureAtlasPipelineParityTest.class,
                            "buildPatchedPreviewLayers",
                            MethodType.methodType(void.class, Object.class));
            final PreviewInitState state = new PreviewInitState(patchedLoader, largeSrc, smallSrc, patchedLayers);
            EventQueue.invokeAndWait(() -> {
                try {
                    TextureAtlasLoading.run(state, previewInit);
                } catch (Throwable failure) {
                    throw new RuntimeException(failure);
                }
            });
            assertTrue(
                    TextureAtlasPreviewImages.awaitActiveAsyncSessionForTest(10, TimeUnit.SECONDS),
                    "Async preview backfill did not complete in time");
            EventQueue.invokeAndWait(() -> {});

            final int[] nativeLargePixels = extractPreviewPixels(nativeLargeLayer);
            final int[] patchedFirstPixels = extractPreviewPixels(patchedLayers.get(0));
            final int[] patchedSecondPixels = extractPreviewPixels(patchedLayers.get(1));
            assertArrayEquals(nativeLargePixels, patchedFirstPixels, "Parallel preview pixels diverged");
            assertArrayEquals(nativeLargePixels, patchedSecondPixels, "Deduplicated preview pixels diverged");
            assertEquals(extractPreviewPixels(nativeSmallLayer), extractPreviewPixels(patchedLayers.get(2)));
        }
    }

    @SuppressWarnings("unused")
    private static void buildPatchedPreviewLayers(final Object rawState) throws Exception {
        final PreviewInitState state = (PreviewInitState) rawState;
        final Object sharedLayer1 = createPreviewLayer(state.loader(), state.largeSrc(), false);
        final Object sharedLayer2 = createPreviewLayer(state.loader(), state.largeSrc(), true, sharedLayer1);
        final Object smallLayer = createPreviewLayer(state.loader(), state.smallSrc(), false);
        final Method getPreview = sharedLayer1.getClass().getMethod("getPreviewImg$cubism");
        // Verify previews > 250_000 pixels remain deferred until async EDT backfill completes.
        assertNull(getPreview.invoke(sharedLayer1));
        assertNull(getPreview.invoke(sharedLayer2));
        state.out().add(sharedLayer1);
        state.out().add(sharedLayer2);
        state.out().add(smallLayer);
    }

    private static Object createPreviewLayer(
            final ClassLoader loader,
            final BufferedImage src,
            final boolean shareResource,
            final Object... existingLayer)
            throws Exception {
        final Class<?> modelSourceClass = loader.loadClass("com.live2d.cubism.doc.model.CModelSource");
        final Class<?> atlasClass = loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
        final Class<?> entryClass =
                loader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry");
        final Class<?> modelImageClass = loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
        final Class<?> groupClass = loader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImageGroup");
        final Class<?> imgResClass = loader.loadClass("com.live2d.graphics.CImageResource");
        final Class<?> guidClass = loader.loadClass("com.live2d.type.CModelImageGuid");
        final Class<?> affineClass = loader.loadClass("com.live2d.type.CAffine");
        final Class<?> dataModelClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE_DataModel");
        final Class<?> layerClass =
                loader.loadClass("com.live2d.cubism.doc.modeling.ui.atlasEditor.impl.TAE__EditLayer_ModelImage");

        final Object modelSource = modelSourceClass.getConstructor().newInstance();
        final Object texMgr = modelSourceClass.getMethod("getTextureManager").invoke(modelSource);
        final Object group = groupClass.getConstructor(String.class).newInstance("default");
        @SuppressWarnings("unchecked")
        final List<Object> groups = (List<Object>)
                findDeclaredField(texMgr.getClass(), "_modelImageGroups").get(texMgr);
        groups.add(group);

        final Object guid = guidClass.getConstructor(UUID.class).newInstance(UUID.randomUUID());
        final Object modelImage = modelImageClass
                .getConstructor(modelSourceClass, String.class, guidClass)
                .newInstance(modelSource, "img", guid);
        final Object imgRes = shareResource && existingLayer.length > 0
                ? existingLayer[0].getClass().getMethod("getSrcImage").invoke(existingLayer[0])
                : imgResClass.getConstructor(BufferedImage.class, boolean.class).newInstance(src, false);
        findDeclaredField(modelImageClass, "_filteredImage").set(modelImage, imgRes);
        findDeclaredField(modelImageClass, "_materialLocalToCanvasTransform")
                .set(modelImage, affineClass.getConstructor().newInstance());
        groupClass
                .getMethod("addModelImage$default", groupClass, modelImageClass, int.class, int.class, Object.class)
                .invoke(null, group, modelImage, -1, 2, null);

        final Object atlas = atlasClass.getConstructor().newInstance();
        findDeclaredField(atlasClass, "_modelSource").set(atlas, modelSource);
        final Object entry = entryClass
                .getConstructor(atlasClass, guidClass, affineClass)
                .newInstance(atlas, guid, affineClass.getConstructor().newInstance());
        final Object dummyDataModel = allocateInstance(dataModelClass);

        return layerClass
                .getConstructor(dataModelClass, atlasClass, entryClass, affineClass, List.class)
                .newInstance(
                        dummyDataModel,
                        atlas,
                        entry,
                        affineClass.getConstructor().newInstance(),
                        List.of());
    }

    private static int[] extractPreviewPixels(final Object layer) throws Exception {
        final Object writable =
                layer.getClass().getMethod("getPreviewImg$cubism").invoke(layer);
        if (writable == null) {
            return null;
        }
        final BufferedImage buf = (BufferedImage)
                writable.getClass().getMethod("getJBufferedImage").invoke(writable);
        return buf.getRGB(0, 0, buf.getWidth(), buf.getHeight(), null, 0, buf.getWidth());
    }

    private static void verifyConfirmParityOnJar(final Path jarPath) throws Exception {
        final TextureAtlasUiListTransformer uiTransformer = new TextureAtlasUiListTransformer();
        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jarPath, null);
                IsolatedJarLoader patchedLoader = new IsolatedJarLoader(jarPath, uiTransformer)) {
            final byte[] rawConfirmTask = readJarEntry(jarPath, TextureAtlasUiListTransformer.CONFIRM_TASK);
            final byte[] patchedConfirmTask = uiTransformer.transform(
                    null, TextureAtlasUiListTransformer.CONFIRM_TASK, null, null, rawConfirmTask);
            assertNotNull(patchedConfirmTask);
            final AtomicInteger gcCount = new AtomicInteger();
            new ClassReader(patchedConfirmTask)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String desc,
                                        final String sig,
                                        final String[] ex) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                final int op,
                                                final String owner,
                                                final String m,
                                                final String d,
                                                final boolean itf) {
                                            if ("java/lang/System".equals(owner) && "gc".equals(m)) {
                                                gcCount.incrementAndGet();
                                            }
                                        }
                                    };
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            assertEquals(0, gcCount.get(), "Unconditional System.gc() must be removed from confirm task");

            final Class<?> modelSourceClass = patchedLoader.loadClass("com.live2d.cubism.doc.model.CModelSource");
            final Class<?> atlasClass =
                    patchedLoader.loadClass("com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas");
            final Class<?> entryClass = patchedLoader.loadClass(
                    "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry");
            final Class<?> modelImageClass =
                    patchedLoader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImage");
            final Class<?> groupClass =
                    patchedLoader.loadClass("com.live2d.cubism.doc.model.texture.modelImage.CModelImageGroup");
            final Class<?> guidClass = patchedLoader.loadClass("com.live2d.type.CModelImageGuid");
            final Class<?> affineClass = patchedLoader.loadClass("com.live2d.type.CAffine");

            final Object modelSource = modelSourceClass.getConstructor().newInstance();
            final Object texMgr =
                    modelSourceClass.getMethod("getTextureManager").invoke(modelSource);
            final Object group = groupClass.getConstructor(String.class).newInstance("default");
            @SuppressWarnings("unchecked")
            final List<Object> groups = (List<Object>)
                    findDeclaredField(texMgr.getClass(), "_modelImageGroups").get(texMgr);
            groups.add(group);
            @SuppressWarnings("unchecked")
            final List<Object> atlases = (List<Object>)
                    findDeclaredField(texMgr.getClass(), "_textureAtlases").get(texMgr);

            final Object guidA = guidClass.getConstructor(UUID.class).newInstance(UUID.randomUUID());
            final Object guidB = guidClass.getConstructor(UUID.class).newInstance(UUID.randomUUID());
            for (final Object guid : List.of(guidA, guidB)) {
                final Object img = modelImageClass
                        .getConstructor(modelSourceClass, String.class, guidClass)
                        .newInstance(modelSource, "img", guid);
                findDeclaredField(modelImageClass, "_materialLocalToCanvasTransform")
                        .set(img, affineClass.getConstructor().newInstance());
                groupClass
                        .getMethod(
                                "addModelImage$default",
                                groupClass,
                                modelImageClass,
                                int.class,
                                int.class,
                                Object.class)
                        .invoke(null, group, img, -1, 2, null);
            }
            final Object atlas1 = atlasClass.getConstructor().newInstance();
            final Object atlas2 = atlasClass.getConstructor().newInstance();
            findDeclaredField(atlasClass, "_modelSource").set(atlas1, modelSource);
            findDeclaredField(atlasClass, "_modelSource").set(atlas2, modelSource);
            final Object entryA1 = entryClass
                    .getConstructor(atlasClass, guidClass, affineClass)
                    .newInstance(atlas1, guidA, affineClass.getConstructor().newInstance());
            final Object entryB1 = entryClass
                    .getConstructor(atlasClass, guidClass, affineClass)
                    .newInstance(atlas1, guidB, affineClass.getConstructor().newInstance());
            final Object entryA2 = entryClass
                    .getConstructor(atlasClass, guidClass, affineClass)
                    .newInstance(atlas2, guidA, affineClass.getConstructor().newInstance());
            ((List<Object>) atlasClass.getMethod("getModelImages").invoke(atlas1)).addAll(List.of(entryA1, entryB1));
            ((List<Object>) atlasClass.getMethod("getModelImages").invoke(atlas2)).add(entryA2);
            atlases.addAll(List.of(atlas1, atlas2));

            final Map<Object, Object> actualMap = new HashMap<>();
            assertTrue(TextureAtlasUiListDelegate.tryPopulateAtlasEntries(modelSource, actualMap));
            assertEquals(2, actualMap.size());
            assertSame(entryA1, actualMap.get(guidA), "First occurrence must win when duplicate guids exist");
            assertSame(entryB1, actualMap.get(guidB));

            // Null entry GUID must decline cleanly and trigger native fallback.
            final Object entryNullGuid = allocateInstance(entryClass);
            ((List<Object>) atlasClass.getMethod("getModelImages").invoke(atlas2)).add(entryNullGuid);
            assertFalse(
                    TextureAtlasUiListDelegate.tryPopulateAtlasEntries(modelSource, new HashMap<>()),
                    "Null modelImageGuid entry must return false to fall back to native");
            ((List<Object>) atlasClass.getMethod("getModelImages").invoke(atlas2)).remove(entryNullGuid);

            // Execute full patched doc.model.texture.r.a(CModelSource) as well.
            final Object nativeSource = nativeLoader
                    .loadClass("com.live2d.cubism.doc.model.CModelSource")
                    .getConstructor()
                    .newInstance();
            final Object patchedBridge = patchedLoader
                    .loadClass("com.live2d.cubism.doc.model.texture.r")
                    .getField("a")
                    .get(null);
            final Object nativeBridge = nativeLoader
                    .loadClass("com.live2d.cubism.doc.model.texture.r")
                    .getField("a")
                    .get(null);
            patchedBridge.getClass().getMethod("a", modelSourceClass).invoke(patchedBridge, modelSource);
            nativeBridge.getClass().getMethod("a", nativeSource.getClass()).invoke(nativeBridge, nativeSource);
        }
    }

    private static byte[] readJarEntry(final Path jarPath, final String internalName) throws IOException {
        try (JarFile jar = new JarFile(jarPath.toFile(), false)) {
            final JarEntry entry = jar.getJarEntry(internalName + CLASS_SUFFIX);
            try (InputStream in = jar.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static Object allocateInstance(final Class<?> type) throws Exception {
        final Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        return ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(type);
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires Cubism app/lib log4j (org.apache.logging.log4j.LogManager) for host class linkage.")
    void pathWrapperPreSizingPreservesExactShapeSemantics() throws Exception {
        final Path jar5304 = hostJar("5.3.04");
        Assumptions.assumeTrue(Files.isRegularFile(jar5304));
        try (IsolatedJarLoader nativeLoader = new IsolatedJarLoader(jar5304, null);
                IsolatedJarLoader patchedLoader = new IsolatedJarLoader(jar5304, new TextureAtlasUiListTransformer())) {
            final Constructor<?> nativeCtor = nativeLoader
                    .loadClass("com.live2d.graphics3d.type.d")
                    .getConstructor(float[].class, int[].class, AffineTransform.class);
            final Constructor<?> patchedCtor = patchedLoader
                    .loadClass("com.live2d.graphics3d.type.d")
                    .getConstructor(float[].class, int[].class, AffineTransform.class);

            final float[] pts = {0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f};
            final int[] tris = {0, 1, 2, 0, 2, 3};
            final AffineTransform xform = AffineTransform.getTranslateInstance(5.0, -3.0);

            final Path2D.Float expectedPath = (Path2D.Float)
                    nativeCtor.getDeclaringClass().getMethod("a").invoke(nativeCtor.newInstance(pts, tris, xform));
            final Path2D.Float actualPath = (Path2D.Float)
                    patchedCtor.getDeclaringClass().getMethod("a").invoke(patchedCtor.newInstance(pts, tris, xform));

            assertPathsEqual(expectedPath, actualPath);
        }
    }

    @Test
    void drawableGroupsAreComputedOncePerSessionAcrossMultiplePages() throws Throwable {
        final AtomicInteger computeCalls = new AtomicInteger();
        final Map<Object, List<Object>> cached = new HashMap<>();
        final MethodHandle compute = MethodHandles.lookup()
                .findStatic(
                        TextureAtlasPipelineParityTest.class,
                        "countDrawableGroupCompute",
                        MethodType.methodType(Object.class, Object.class, Object.class));
        final MethodHandle runPages = MethodHandles.lookup()
                .findStatic(
                        TextureAtlasPipelineParityTest.class,
                        "simulateMultiPageGroupCalls",
                        MethodType.methodType(void.class, Object.class));

        final MultiPageState state = new MultiPageState(computeCalls, cached, compute);
        EventQueue.invokeAndWait(() -> {
            try {
                TextureAtlasLoading.run(state, runPages);
            } catch (Throwable failure) {
                throw new RuntimeException(failure);
            }
        });
        assertEquals(1, computeCalls.get(), "Drawable groups map must only compute once per session");
    }

    @SuppressWarnings("unused")
    private static Object countDrawableGroupCompute(final Object helper, final Object modelSource) {
        final MultiPageState state = (MultiPageState) helper;
        state.calls().incrementAndGet();
        return state.map();
    }

    @SuppressWarnings("unused")
    private static void simulateMultiPageGroupCalls(final Object rawState) throws Throwable {
        final MultiPageState state = (MultiPageState) rawState;
        for (int page = 0; page < 5; page++) {
            final Object got = TextureAtlasLoading.resolveDrawableGroups(state, rawState, null, state.compute());
            assertSame(state.map(), got);
        }
    }

    @SuppressWarnings("unused")
    private static HashMap<?, ?> returnDrawables(final Object helper, final Object modelSource) {
        return new HashMap<>((Map<?, ?>) helper);
    }

    @SuppressWarnings("unused")
    private static void runFastInit(final Object rawState) throws Throwable {
        final InitState state = (InitState) rawState;
        assertTrue(TextureAtlasLoading.isInitializing());
        TextureAtlasLoading.resolveDrawableGroups(
                state.drawables(), new Object(), state.meshOpsClass(), state.compute());
        assertTrue(
                TextureAtlasLoading.meshBatch().isPrepared(state.meshes().get(0)),
                "Large ArtMesh must be scheduled for off-EDT preparation");
        assertTrue(
                TextureAtlasLoading.meshBatch().isPrepared(state.meshes().get(1)),
                "Large ArtPath must be scheduled for off-EDT preparation");
        for (final Object mesh : state.meshes()) {
            solveNativeMesh(mesh);
        }
    }

    private static void solveNativeMesh(final Object mesh) throws Exception {
        final Class<?> meshClass = mesh.getClass();
        meshClass.getMethod("getGlPositions").invoke(mesh);
        for (final Method m : meshClass.getMethods()) {
            if ("getGlIndices$default".equals(m.getName()) && m.getParameterCount() == 5) {
                m.invoke(null, mesh, null, false, 3, null);
                return;
            }
        }
        throw new IllegalStateException("Missing getGlIndices$default");
    }

    private static Object createGridMesh(
            final ClassLoader loader, final int side, final boolean delaunay, final boolean includeNotInitializedEdge)
            throws Exception {
        final Class<?> meshClass = loader.loadClass("com.live2d.graphics3d.editableMesh.GEditableMesh2");
        final Class<?> pointTypeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MPoint2$PointType");
        final Class<?> edgeTypeClass = loader.loadClass("com.live2d.graphics3d.editableMesh.MEdge$EdgeType");
        final Object mesh = meshClass.getConstructor().newInstance();
        meshClass.getMethod("setUseDelaunayTriangulation", boolean.class).invoke(mesh, delaunay);

        final Object normalPt = pointTypeClass.getField("NORMAL").get(null);
        final Object normalEdge = edgeTypeClass.getField("NORMAL").get(null);
        final Object lockedEdge = edgeTypeClass.getField("LOCKED").get(null);
        final Object userTriEdge = edgeTypeClass.getField("USER_TRIANGULATION").get(null);
        final Object autoTriEdge = edgeTypeClass.getField("AUTO_TRIANGULATION").get(null);
        final Object notInitEdge = edgeTypeClass.getField("NOT_INITIALIZED").get(null);

        final Method addPoint = meshClass.getMethod("addPoint", float.class, float.class, pointTypeClass, long.class);
        final Method addEdge =
                meshClass.getMethod("addEdgeIfNotExists", int.class, int.class, edgeTypeClass, boolean.class);

        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                final float jitter = ((x + y) % 2 == 0) ? 0.5f : -0.35f;
                addPoint.invoke(mesh, x * POINT_SPACING + jitter, y * POINT_SPACING - jitter, normalPt, -1L);
            }
        }
        for (int x = 0; x < side - 1; x++) {
            addEdge.invoke(mesh, x, x + 1, lockedEdge, false);
            addEdge.invoke(mesh, (side - 1) * side + x, (side - 1) * side + x + 1, normalEdge, false);
        }
        for (int y = 0; y < side - 1; y++) {
            addEdge.invoke(mesh, y * side, (y + 1) * side, normalEdge, false);
            addEdge.invoke(mesh, y * side + side - 1, (y + 1) * side + side - 1, normalEdge, false);
        }
        if (side >= GRID_SIDE) {
            // Inner cutout polygon + pre-existing typed edges + stale auto edge.
            final int c = 3;
            addEdge.invoke(mesh, c * side + c, c * side + c + 1, userTriEdge, false);
            addEdge.invoke(mesh, c * side + c + 1, (c + 1) * side + c + 1, normalEdge, false);
            addEdge.invoke(mesh, (c + 1) * side + c + 1, (c + 1) * side + c, normalEdge, false);
            addEdge.invoke(mesh, (c + 1) * side + c, c * side + c, normalEdge, false);
            addEdge.invoke(mesh, 1, side + 1, autoTriEdge, false);
            if (includeNotInitializedEdge) {
                addEdge.invoke(mesh, 0, side + 1, notInitEdge, false);
            }
        }
        return mesh;
    }

    private static Object buildDrawableHolder(
            final ClassLoader loader, final Object editableMesh, final boolean directField) throws Exception {
        try {
            final Class<?> artMeshClass =
                    loader.loadClass("com.live2d.cubism.doc.model.drawable.artMesh.CArtMeshSource");
            final Object artMesh = artMeshClass.getConstructor().newInstance();
            if (directField) {
                artMeshClass
                        .getMethod("setEditableMesh", editableMesh.getClass())
                        .invoke(artMesh, editableMesh);
                return artMesh;
            }
            final Class<?> extClass =
                    loader.loadClass("com.live2d.cubism.doc.model.extension.editableMesh.CEditableMeshExtension");
            final Object ext = extClass.getConstructor().newInstance();
            final Field meshField = findDeclaredField(extClass, "editableMesh");
            meshField.set(ext, editableMesh);
            @SuppressWarnings("unchecked")
            final List<Object> exts =
                    (List<Object>) artMeshClass.getMethod("getExtensions").invoke(artMesh);
            exts.add(ext);
            return artMesh;
        } catch (LinkageError noJdomInStandaloneJar) {
            return buildArtPathHolder(loader, editableMesh);
        }
    }

    private static Object buildArtPathHolder(final ClassLoader loader, final Object editableMesh) throws Exception {
        final Class<?> modelSourceClass = loader.loadClass("com.live2d.cubism.doc.model.CModelSource");
        final Class<?> artPathClass = loader.loadClass("com.live2d.cubism.doc.model.drawable.artPath.CArtPathSource");
        final Class<?> brushClass = loader.loadClass("com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush");
        final Class<?> brushIdClass = loader.loadClass("com.live2d.cubism.doc.model.id.CArtPathBrushId");
        final Class<?> brushGuidClass = loader.loadClass("com.live2d.type.CArtPathBrushGuid");
        final Class<?> defaultMarkerClass = loader.loadClass("kotlin.jvm.internal.DefaultConstructorMarker");
        final Class<?> inputClass =
                loader.loadClass("com.live2d.cubism.doc.model.drawable.artPath.Line.CArtPathBrush_TextureInput");

        final Object modelSource = modelSourceClass.getConstructor().newInstance();
        final Object brush = brushClass
                .getConstructor(modelSourceClass, String.class, brushIdClass, int.class, defaultMarkerClass)
                .newInstance(modelSource, "brush", null, 4, null);
        final Object brushGuid = brushGuidClass.getConstructor(UUID.class).newInstance(UUID.randomUUID());
        brushClass.getMethod("setGuid", brushGuidClass).invoke(brush, brushGuid);
        final Object input = brushClass.getMethod("getTextureInput").invoke(brush);
        findDeclaredField(inputClass, "editableMesh").set(input, editableMesh);

        final Object brushSetting =
                modelSourceClass.getMethod("getArtPathBrushesSetting").invoke(modelSource);
        @SuppressWarnings("unchecked")
        final List<Object> brushes =
                (List<Object>) brushSetting.getClass().getMethod("getBrushes").invoke(brushSetting);
        brushes.add(brush);

        final Object artPath = artPathClass.getConstructor().newInstance();
        artPathClass.getMethod("set_modelSource", modelSourceClass).invoke(artPath, modelSource);
        artPathClass.getMethod("setBrushGuid", brushGuidClass).invoke(artPath, brushGuid);
        return artPath;
    }

    private static Field findDeclaredField(final Class<?> type, final String name) {
        Class<?> cur = type;
        while (cur != null) {
            try {
                final Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        throw new IllegalStateException("Field not found: " + name + " on " + type);
    }

    private static Field findInstanceFieldByType(final Class<?> owner, final Class<?> fieldType) {
        Class<?> cur = owner;
        while (cur != null) {
            for (final Field f : cur.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.getType() == fieldType) {
                    f.setAccessible(true);
                    return f;
                }
            }
            cur = cur.getSuperclass();
        }
        throw new IllegalStateException("Instance field of type " + fieldType + " not found on " + owner);
    }

    private static void assertContourListsEqual(final List<?> expected, final List<?> actual) {
        assertEquals(expected.size(), actual.size(), "Contour count mismatch");
        for (int i = 0; i < expected.size(); i++) {
            assertArrayEquals((int[]) expected.get(i), (int[]) actual.get(i), "Contour[" + i + "] mismatch");
        }
    }

    private static void assertMeshStateEqual(final Object expectedMesh, final Object actualMesh) throws Exception {
        final Class<?> ec = expectedMesh.getClass();
        final Class<?> ac = actualMesh.getClass();
        assertEquals(
                ec.getMethod("get_edge_edit_version").invoke(expectedMesh),
                ac.getMethod("get_edge_edit_version").invoke(actualMesh),
                "_edge_edit_version mismatch");
        assertEquals(
                ec.getMethod("getCache_version_gl_indices$core").invoke(expectedMesh),
                ac.getMethod("getCache_version_gl_indices$core").invoke(actualMesh),
                "cache_version_gl_indices mismatch");
        assertArrayEquals(
                (int[]) ec.getMethod("getCached_indices$core").invoke(expectedMesh),
                (int[]) ac.getMethod("getCached_indices$core").invoke(actualMesh),
                "cached_indices mismatch");

        final List<?> expectedEdges = (List<?>) ec.getMethod("getEdges").invoke(expectedMesh);
        final List<?> actualEdges = (List<?>) ac.getMethod("getEdges").invoke(actualMesh);
        assertEquals(expectedEdges.size(), actualEdges.size(), "_edges count mismatch");
        for (int i = 0; i < expectedEdges.size(); i++) {
            final Object ee = expectedEdges.get(i);
            final Object ae = actualEdges.get(i);
            assertEquals(
                    ee.getClass().getMethod("getIndex1").invoke(ee),
                    ae.getClass().getMethod("getIndex1").invoke(ae));
            assertEquals(
                    ee.getClass().getMethod("getIndex2").invoke(ee),
                    ae.getClass().getMethod("getIndex2").invoke(ae));
            assertEquals(
                    ee.getClass().getMethod("getType").invoke(ee).toString(),
                    ae.getClass().getMethod("getType").invoke(ae).toString(),
                    "EdgeType mismatch at " + i);
        }
    }

    private static void assertPathsEqual(final Path2D.Float expected, final Path2D.Float actual) {
        assertEquals(expected.getWindingRule(), actual.getWindingRule());
        final PathIterator itE = expected.getPathIterator(null);
        final PathIterator itA = actual.getPathIterator(null);
        final float[] coordsE = new float[6];
        final float[] coordsA = new float[6];
        while (!itE.isDone() || !itA.isDone()) {
            assertFalse(itE.isDone());
            assertFalse(itA.isDone());
            assertEquals(itE.currentSegment(coordsE), itA.currentSegment(coordsA));
            assertArrayEquals(coordsE, coordsA);
            itE.next();
            itA.next();
        }
    }

    private static void populatePatternPixels(final Random rng, final int[] pixels) {
        for (int i = 0; i < pixels.length; i++) {
            final int mode = rng.nextInt(EDGE_ALPHA_MOD);
            final int alpha;
            if (mode == 0) alpha = 0;
            else if (mode == 1) alpha = 1 + rng.nextInt(3);
            else if (mode <= 3) alpha = 4 + rng.nextInt(252);
            else alpha = 0;
            final int rgb = rng.nextInt(0x1_000_000);
            pixels[i] = (alpha << 24) | rgb;
        }
    }

    private static void referenceColumnMajorEdgeFill(
            final int[] pixels, final int width, final int height, final int distance) {
        for (int y = 0; y < height; y++) {
            int dist = 0;
            int rgb = -1;
            for (int x = 0; x < width; x++) {
                final int px = pixels[x + y * width];
                final int a = (px >>> 24) & 0xFF;
                if (a > 3) {
                    dist = 0;
                    rgb = px & 0x00FF_FFFF;
                } else if (rgb != -1 && dist < distance) {
                    pixels[x + y * width] = (px & 0xFF00_0000) | rgb;
                    if (a == 0) dist++;
                } else {
                    pixels[x + y * width] = 0x0080_8080;
                }
            }
            dist = 0;
            rgb = -1;
            for (int x = width - 1; x >= 0; x--) {
                final int px = pixels[x + y * width];
                final int a = (px >>> 24) & 0xFF;
                if (a > 3) {
                    dist = 0;
                    rgb = px & 0x00FF_FFFF;
                } else if (rgb != -1 && dist < distance) {
                    pixels[x + y * width] = (px & 0xFF00_0000) | rgb;
                    if (a == 0) dist++;
                }
            }
        }
        for (int x = 0; x < width; x++) {
            int dist = 0;
            int rgb = -1;
            for (int y = 0; y < height; y++) {
                final int px = pixels[x + y * width];
                final int a = (px >>> 24) & 0xFF;
                if (a > 3) {
                    dist = 0;
                    rgb = px & 0x00FF_FFFF;
                } else if (rgb != -1 && dist < distance) {
                    pixels[x + y * width] = (px & 0xFF00_0000) | rgb;
                    if (a == 0) dist++;
                }
            }
            dist = 0;
            rgb = -1;
            for (int y = height - 1; y >= 0; y--) {
                final int px = pixels[x + y * width];
                final int a = (px >>> 24) & 0xFF;
                if (a > 3) {
                    dist = 0;
                    rgb = px & 0x00FF_FFFF;
                } else if (rgb != -1 && dist < distance) {
                    pixels[x + y * width] = (px & 0xFF00_0000) | rgb;
                    if (a == 0) dist++;
                }
            }
        }
    }

    private record InitState(
            Map<Object, List<Object>> drawables, Class<?> meshOpsClass, MethodHandle compute, List<Object> meshes) {}

    private record FallbackInitState(
            Map<Object, List<Object>> drawables,
            Class<?> meshOpsClass,
            MethodHandle compute,
            Object autoOnlyMesh,
            Object staleMesh) {}

    private record PreviewInitState(
            ClassLoader loader, BufferedImage largeSrc, BufferedImage smallSrc, List<Object> out) {}

    private record RealHostPreviewContext(
            ClassLoader loader, UiListFixture fixture, Object modelImage, List<Object> outLayers) {}

    private record MultiPageState(AtomicInteger calls, Map<Object, List<Object>> map, MethodHandle compute) {}

    private static Path resolveArtifactsRoot() {
        final String prop = System.getProperty(REF_PROPERTY);
        return prop != null && !prop.isBlank()
                ? Path.of(prop)
                : System.getenv(REF_ENV) != null && !System.getenv(REF_ENV).isBlank()
                        ? Path.of(System.getenv(REF_ENV))
                        : Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME);
    }

    private static Path hostJar(final String version) {
        return resolveArtifactsRoot().resolve(version).resolve(JAR_NAME);
    }

    private static List<Path> allAvailableHostJars() throws IOException {
        final Path root = resolveArtifactsRoot();
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        final List<Path> jars = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(root)) {
            dirs.filter(Files::isDirectory).sorted().forEach(dir -> {
                final Path jar = dir.resolve(JAR_NAME);
                if (Files.isRegularFile(jar)) {
                    jars.add(jar);
                }
            });
        }
        return jars;
    }

    private static final class IsolatedJarLoader extends URLClassLoader {
        private final Path jarPath;
        private final JarFile hostJar;
        private final ProtectionDomain hostDomain;
        private final java.lang.instrument.ClassFileTransformer transformer;
        private final ClassLoader testParent;

        IsolatedJarLoader(final Path jarPath, final java.lang.instrument.ClassFileTransformer transformer)
                throws Exception {
            super(siblingUrls(jarPath), ClassLoader.getPlatformClassLoader());
            this.jarPath = jarPath;
            this.hostJar = new JarFile(jarPath.toFile(), false);
            this.hostDomain =
                    new ProtectionDomain(new CodeSource(jarPath.toUri().toURL(), (Certificate[]) null), null);
            this.transformer = transformer;
            this.testParent = TextureAtlasPipelineParityTest.class.getClassLoader();
        }

        private static URL[] siblingUrls(final Path jarPath) throws IOException {
            final List<URL> urls = new ArrayList<>();
            boolean hasJdom = false;
            boolean hasLog4j = false;
            try (var files = Files.walk(jarPath.getParent(), 2)) {
                for (final Path file : files.toList()) {
                    if (Files.isRegularFile(file) && file.toString().endsWith(JAR_SUFFIX) && !file.equals(jarPath)) {
                        urls.add(file.toUri().toURL());
                        final String name = file.getFileName().toString();
                        if (JDOM_JAR_NAME.equals(name)) hasJdom = true;
                        if (name.startsWith("log4j-")) hasLog4j = true;
                    }
                }
            }
            if (!hasJdom || !hasLog4j) {
                final String version = jarPath.getParent().getFileName().toString();
                addOptionalRefJars(version, urls);
            }
            return urls.toArray(URL[]::new);
        }

        private static void addOptionalRefJars(final String version, final List<URL> urls) throws IOException {
            final String prop = System.getProperty(FULL_REF_PROPERTY);
            final String env = System.getenv(FULL_REF_ENV);
            final List<Path> roots = new ArrayList<>();
            if (prop != null && !prop.isBlank()) roots.add(Path.of(prop));
            if (env != null && !env.isBlank()) roots.add(Path.of(env));
            roots.add(DEFAULT_FULL_REF_ROOT);
            for (final Path root : roots) {
                for (final Path dir :
                        List.of(root.resolve(version), root.resolve(version).resolve("jars"))) {
                    if (!Files.isDirectory(dir)) continue;
                    boolean added = false;
                    try (var stream = Files.list(dir)) {
                        for (final Path candidate : stream.sorted().toList()) {
                            final String name = candidate.getFileName().toString();
                            if (Files.isRegularFile(candidate)
                                    && name.endsWith(JAR_SUFFIX)
                                    && (name.startsWith("jdom") || name.startsWith("log4j"))) {
                                urls.add(candidate.toUri().toURL());
                                added = true;
                            }
                        }
                    }
                    if (added) {
                        return;
                    }
                }
            }
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final JarEntry entry = hostJar.getJarEntry(internal + CLASS_SUFFIX);
            if (entry != null) {
                try (InputStream in = hostJar.getInputStream(entry)) {
                    final byte[] original = in.readAllBytes();
                    byte[] bytes = original;
                    if (transformer != null) {
                        final byte[] patched = transformer.transform(this, internal, null, null, original);
                        if (patched != null) {
                            bytes = patched;
                        }
                    }
                    return defineClass(name, bytes, 0, bytes.length, hostDomain);
                } catch (IOException | java.lang.instrument.IllegalClassFormatException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            try {
                return super.findClass(name);
            } catch (ClassNotFoundException ignored) {
                try {
                    return testParent.loadClass(name);
                } catch (ClassNotFoundException absent) {
                    if (name.startsWith(STUB_PACKAGE_PREFIX)) {
                        final ClassWriter cw = new ClassWriter(0);
                        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
                        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
                        init.visitCode();
                        init.visitVarInsn(Opcodes.ALOAD, 0);
                        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
                        init.visitInsn(Opcodes.RETURN);
                        init.visitMaxs(1, 1);
                        init.visitEnd();
                        cw.visitEnd();
                        final byte[] stub = cw.toByteArray();
                        return defineClass(name, stub, 0, stub.length);
                    }
                    throw absent;
                }
            }
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("dev.turboism.")) {
                return testParent.loadClass(name);
            }
            return super.loadClass(name, resolve);
        }

        @Override
        public URL findResource(final String name) {
            final URL hostUrl = hostJarResourceUrl(name);
            return hostUrl != null ? hostUrl : super.findResource(name);
        }

        @Override
        public java.util.Enumeration<URL> findResources(final String name) throws IOException {
            final List<URL> urls = new ArrayList<>();
            final URL hostUrl = hostJarResourceUrl(name);
            if (hostUrl != null) {
                urls.add(hostUrl);
            }
            final var delegate = super.findResources(name);
            while (delegate.hasMoreElements()) {
                urls.add(delegate.nextElement());
            }
            return java.util.Collections.enumeration(urls);
        }

        private URL hostJarResourceUrl(final String name) {
            if (hostJar.getJarEntry(name) == null) {
                return null;
            }
            try {
                return new URL("jar", "", jarPath.toUri().toURL() + "!/" + name);
            } catch (java.net.MalformedURLException ignored) {
                return null;
            }
        }

        @Override
        public void close() throws IOException {
            try {
                super.close();
            } finally {
                hostJar.close();
            }
        }
    }
}
