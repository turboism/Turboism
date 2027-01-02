package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeTestSupport;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchBridge;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchTransformer;
import dev.turboism.bootstrap.installer.render.VerifiedMatrixScratchInstaller;
import dev.turboism.bootstrap.weave.HookInstallCostProbe;
import dev.turboism.bootstrap.weave.HookInstrumentation;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Offline protocol tests using actual reference classes, never a running Editor. */
class VerifiedMatrixScratchInstallerTest {
    private static final String GATE = MatrixScratchTransformer.ADMISSION_PROPERTY;
    private static final String CALLBACK = MatrixScratchTransformer.CALLBACK_PROPERTY;
    private static final String RENDER_CALLBACK = MatrixScratchBridge.RENDER_CALLBACK_PROPERTY;
    private static final String SORTING_CALLBACK = MatrixScratchBridge.SORTING_CALLBACK_PROPERTY;
    private static final String SORT_BATCH_BEGIN = MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY;
    private static final String SORT_BATCH_END = MatrixScratchBridge.SORT_BATCH_END_PROPERTY;
    private static final String STATS = MatrixScratchBridge.STATS_PROPERTY;
    private final Object previousGate = System.getProperties().get(GATE);
    private final Object previousCallback = System.getProperties().get(CALLBACK);
    private final Object previousRenderCallback = System.getProperties().get(RENDER_CALLBACK);
    private final Object previousSortingCallback = System.getProperties().get(SORTING_CALLBACK);
    private final Object previousSortBatchBegin = System.getProperties().get(SORT_BATCH_BEGIN);
    private final Object previousSortBatchEnd = System.getProperties().get(SORT_BATCH_END);
    private final Object previousStats = System.getProperties().get(STATS);

    @AfterEach
    void restore() {
        restoreProperty(GATE, previousGate);
        restoreProperty(CALLBACK, previousCallback);
        restoreProperty(RENDER_CALLBACK, previousRenderCallback);
        restoreProperty(SORTING_CALLBACK, previousSortingCallback);
        restoreProperty(SORT_BATCH_BEGIN, previousSortBatchBegin);
        restoreProperty(SORT_BATCH_END, previousSortBatchEnd);
        restoreProperty(STATS, previousStats);
    }

    private static void restoreProperty(String key, Object previousValue) {
        if (previousValue == null) System.getProperties().remove(key);
        else System.getProperties().put(key, previousValue);
    }

    @Test
    void admissionNeedsRequestPolicyJvmAndABoundReviewedContract() {
        var normal = new RuntimeStartupConfig(false, false, false, false);
        Path missing = Path.of("missing-cubism-host.jar");
        assertFalse(VerifiedMatrixScratchInstaller.admitted(missing, normal, false, 17));
        assertFalse(VerifiedMatrixScratchInstaller.admitted(missing, normal, true, 16));
        assertFalse(VerifiedMatrixScratchInstaller.admitted(
                missing, new RuntimeStartupConfig(true, false, false, false), true, 17));
        assertFalse(VerifiedMatrixScratchInstaller.admitted(
                missing,
                new RuntimeStartupConfig(
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        Set.of(VerifiedMatrixScratchInstaller.HOOK_ID)),
                true,
                17));
        assertFalse(
                VerifiedMatrixScratchInstaller.admitted(missing, normal, true, 17),
                "an artifact without a reviewed matrix contract must not admit");
        assertFalse(
                VerifiedMatrixScratchInstaller.admitted(missing, normal, true, 25),
                "newer JVM still requires the reviewed target contract");
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void admitsRequestedArtifactWhoseMatrixClassesMatchAReviewedContract() {
        String supplied = System.getenv("TURBOISM_UNIFORM_HOST_JAR");
        assumeTrue(
                supplied != null && !supplied.isBlank() && Files.isRegularFile(Path.of(supplied)),
                "no TURBOISM_UNIFORM_HOST_JAR evidence supplied");
        assertTrue(VerifiedMatrixScratchInstaller.admitted(
                Path.of(supplied), new RuntimeStartupConfig(false, false, false, false), true, 17));
    }

    @Test
    void startupFailureAndShutdownOwnTheMatrixInstallation() throws Exception {
        NativeOptimizationStartupOrder.assertBeforeRuntime();
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void armsOnlyAfterTransformAndRestoresBeforeRemovingOwnedGate() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(RENDER_CALLBACK);
        System.getProperties().remove(SORTING_CALLBACK);
        System.getProperties().remove(SORT_BATCH_BEGIN);
        System.getProperties().remove(SORT_BATCH_END);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture();
                var installer = new VerifiedMatrixScratchInstaller(f.context())) {
            assertFalse(System.getProperties().containsKey(GATE));
            assertFalse(System.getProperties().containsKey(CALLBACK));
            assertFalse(System.getProperties().containsKey(RENDER_CALLBACK));
            assertFalse(System.getProperties().containsKey(SORTING_CALLBACK));
            assertFalse(System.getProperties().containsKey(SORT_BATCH_BEGIN));
            assertFalse(System.getProperties().containsKey(SORT_BATCH_END));
            assertFalse(System.getProperties().containsKey(STATS));
            installer.install();
            AtomicBoolean gate = (AtomicBoolean) System.getProperties().get(GATE);
            assertTrue(gate.get());
            assertTrue(System.getProperties().containsKey(CALLBACK));
            assertTrue(System.getProperties().containsKey(RENDER_CALLBACK));
            assertTrue(System.getProperties().containsKey(SORTING_CALLBACK));
            assertTrue(System.getProperties().containsKey(SORT_BATCH_BEGIN));
            assertTrue(System.getProperties().containsKey(SORT_BATCH_END));
            assertTrue(System.getProperties().containsKey(STATS));
            assertNotNull(f.transformedTransformBytes);
            assertFalse(Arrays.equals(f.originalTransformBytes, f.transformedTransformBytes));
            assertEquals(
                    3, f.active.size(), "one dependency observer, GTransform transform, and renderer matrix transform");
            assertTrue(f.installObservedDisarmed);
            installer.close();
            assertFalse(gate.get(), "old bytecode cannot start reuse during restoration");
            assertTrue(f.restoreObservedDisarmed);
            assertArrayEquals(f.originalTransformBytes, f.lastRetransformedTransformBytes);
            assertTrue(installer.restored());
            assertTrue(f.active.isEmpty());
            assertFalse(System.getProperties().containsKey(GATE));
            assertFalse(System.getProperties().containsKey(CALLBACK));
            assertFalse(System.getProperties().containsKey(RENDER_CALLBACK));
            assertFalse(System.getProperties().containsKey(SORTING_CALLBACK));
            assertFalse(System.getProperties().containsKey(SORT_BATCH_BEGIN));
            assertFalse(System.getProperties().containsKey(SORT_BATCH_END));
            assertFalse(System.getProperties().containsKey(STATS));
            installer.close();
            assertThrows(IllegalStateException.class, installer::install);
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void transformationFailureDisarmsAndRollsBack() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture();
                var installer = new VerifiedMatrixScratchInstaller(f.context())) {
            f.failTransform = true;
            assertThrows(Exception.class, installer::install);
            assertTrue(f.active.isEmpty());
            assertFalse(System.getProperties().containsKey(GATE));
            assertFalse(System.getProperties().containsKey(CALLBACK));
            assertFalse(System.getProperties().containsKey(STATS));
            assertTrue(installer.restored());
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void occupiedAdmissionIsPreservedAndNeverReused() throws Exception {
        AtomicBoolean foreign = new AtomicBoolean(true);
        System.getProperties().put(GATE, foreign);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture();
                var installer = new VerifiedMatrixScratchInstaller(f.context())) {
            assertThrows(IllegalStateException.class, installer::install);
            assertSame(foreign, System.getProperties().get(GATE));
            assertFalse(System.getProperties().containsKey(CALLBACK));
            assertFalse(System.getProperties().containsKey(STATS));
            assertTrue(foreign.get());
            assertTrue(f.active.isEmpty());
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void changedNativeMathCannotBeAdmitted() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture();
                var installer = new VerifiedMatrixScratchInstaller(f.context())) {
            f.changeMatrixBody = true;
            assertThrows(IllegalStateException.class, installer::install);
            assertTrue(f.active.isEmpty());
            assertFalse(System.getProperties().containsKey(GATE));
            assertFalse(System.getProperties().containsKey(CALLBACK));
            assertFalse(System.getProperties().containsKey(STATS));
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void dependencyChangeBetweenPreparationAndInstallIsRejected() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture();
                var installer = new VerifiedMatrixScratchInstaller(f.context())) {
            f.changeMatrixBody = true;
            assertThrows(IllegalStateException.class, installer::install);
            assertTrue(f.active.isEmpty());
            assertFalse(System.getProperties().containsKey(GATE));
            assertFalse(System.getProperties().containsKey(CALLBACK));
            assertFalse(System.getProperties().containsKey(STATS));
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void laterObservedMathChangeRetiresReuseWithoutRewritingTheDependency() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture();
                var installer = new VerifiedMatrixScratchInstaller(f.context())) {
            installer.install();
            var gate = (AtomicBoolean) System.getProperties().get(GATE);
            assertTrue(gate.get());
            f.changeMatrixBody = true;
            f.instrumentation.retransformClasses(f.loader.loadClass(MatrixScratchTransformer.MATRIX.replace('/', '.')));
            assertFalse(gate.get(), "a changed dependency must retire reuse");
            f.changeMatrixBody = false;
            f.instrumentation.retransformClasses(f.loader.loadClass(MatrixScratchTransformer.MATRIX.replace('/', '.')));
            assertFalse(gate.get(), "later matching bytecode must not revive the gate");
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void failedRemovalCannotBeReportedAsRestoredAndCanBeRetried() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture();
                var installer = new VerifiedMatrixScratchInstaller(f.context())) {
            installer.install();
            var gate = (AtomicBoolean) System.getProperties().get(GATE);
            f.failRemoval = true;
            assertThrows(IllegalStateException.class, installer::close);
            assertFalse(gate.get());
            assertFalse(installer.restored());
            assertFalse(System.getProperties().containsKey(GATE));
            assertFalse(System.getProperties().containsKey(CALLBACK));
            assertFalse(System.getProperties().containsKey(STATS));
            f.failRemoval = false;
            installer.close();
            assertTrue(installer.restored());
            assertTrue(f.active.isEmpty());
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void dependencyGuardRegistersExactTargetsWithZeroWildcardsAndRetiresOnlyOnDependencyChange() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(RENDER_CALLBACK);
        System.getProperties().remove(SORTING_CALLBACK);
        System.getProperties().remove(SORT_BATCH_BEGIN);
        System.getProperties().remove(SORT_BATCH_END);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture()) {
            final Instrumentation wrapped =
                    HookInstrumentation.wrap(f.instrumentation, VerifiedMatrixScratchInstaller.HOOK_ID);
            final InstallContext ctx = new InstallContext(
                    wrapped,
                    f.artifact,
                    f.loader,
                    new RuntimeStartupConfig(false, false, false, false),
                    Runtime.version().feature());
            try (var installer = new VerifiedMatrixScratchInstaller(ctx)) {
                installer.install();
                assertEquals(
                        0,
                        HookInstrumentation.wildcardCount(wrapped, true),
                        "retransform lane must have 0 wildcards after matrix scratch installation");
                assertEquals(
                        0, HookInstrumentation.wildcardCount(wrapped, false), "load-time lane must have 0 wildcards");
                assertEquals(
                        3,
                        HookInstrumentation.entryCount(wrapped, true),
                        "dependencyGuard, MatrixScratchTransformer, and RenderMatrixTransformer must be registered");
                assertEquals(1, f.active.size(), "multiplexer must register a single retransform lane");

                final AtomicBoolean gate =
                        (AtomicBoolean) System.getProperties().get(GATE);
                assertTrue(gate.get());

                // Unrelated class load takes O(1) fast path without triggering dependencyGuard.
                final ClassFileTransformer lane = f.active.get(0);
                assertNull(lane.transform(
                        getClass().getModule(), f.loader, "com/example/UnrelatedHostClass", null, null, new byte[0]));
                assertTrue(gate.get());

                // Dependency redefinition with altered bytecode routes directly to dependencyGuard and retires
                // admission.
                f.changeMatrixBody = true;
                wrapped.retransformClasses(f.loader.loadClass(MatrixScratchTransformer.MATRIX.replace('/', '.')));
                assertFalse(
                        gate.get(), "altered dependency bytecode must trigger dependencyGuard and retire admission");
            }
            assertEquals(0, HookInstrumentation.entryCount(wrapped, true));
            assertTrue(f.active.isEmpty());
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void preparationInvokesLogicalReferenceReadOncePerDependencyClass() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture()) {
            final Class<?> matrix = f.loader.loadClass(MatrixScratchTransformer.MATRIX.replace('/', '.'));
            assertTrue(
                    matrix.getDeclaredMethods().length > 5,
                    "expected GMatrix4x4 to declare multiple methods to verify grouped reference reading");
            HookInstallCostProbe.begin();
            try (var installer = new VerifiedMatrixScratchInstaller(f.context())) {
                installer.install();
                final long referenceReads = HookInstallCostProbe.referenceReads();
                // Each distinct dependency class incurs one logical readReferenceBytes call, plus GMeshRenderer
                // and GLineRenderer (GTransform is reused from the per-type map).
                final int expectedReads = installer.dependencyOwners().size() + 2;
                assertEquals(
                        expectedReads,
                        referenceReads,
                        "each dependency class and renderer target must incur at most one logical reference-read call");
            }
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void requireAllAndUnchangedPublishAvoidRedundantInspectClassCalls() throws Exception {
        System.getProperties().remove(GATE);
        System.getProperties().remove(CALLBACK);
        System.getProperties().remove(RENDER_CALLBACK);
        System.getProperties().remove(SORTING_CALLBACK);
        System.getProperties().remove(SORT_BATCH_BEGIN);
        System.getProperties().remove(SORT_BATCH_END);
        System.getProperties().remove(STATS);
        try (Fixture f = fixture()) {
            final long beforeConstruct = SyntheticReferenceShapeTestSupport.fingerprintCountForTests();
            try (var installer = new VerifiedMatrixScratchInstaller(f.context())) {
                final long constructFingerprints =
                        SyntheticReferenceShapeTestSupport.fingerprintCountForTests() - beforeConstruct;
                assertEquals(
                        0L,
                        constructFingerprints,
                        "lazy installer construction must not eagerly fingerprint host classes");

                final long beforeInstall = SyntheticReferenceShapeTestSupport.fingerprintCountForTests();
                installer.install();
                final long installFingerprints =
                        SyntheticReferenceShapeTestSupport.fingerprintCountForTests() - beforeInstall;
                final int dependencyCount = installer.dependencyOwners().size();
                final int loadedCount = installer.dependencyTypes().size();
                // requireAll() inspects reference once per dependency plus actual once per loaded dependency,
                // transformer constructors inspect the 3 target references, and retransformation inspects the
                // woven targets + dependencyGuard, while unchanged publish() skips re-fingerprinting loaded
                // dependencies (which would add another loadedCount fingerprints).
                assertTrue(
                        installFingerprints <= dependencyCount + loadedCount + 9L,
                        "expected unchanged publish() to skip re-fingerprinting dependencies; got "
                                + installFingerprints + " for dependencyCount=" + dependencyCount + ", loadedCount="
                                + loadedCount);
            }
        }
    }

    private static Fixture fixture() throws Exception {
        String supplied = System.getenv("TURBOISM_UNIFORM_HOST_JAR");
        assumeTrue(supplied != null && !supplied.isBlank(), "explicit reviewed archive is required");
        return new Fixture(Path.of(supplied).toAbsolutePath().normalize());
    }

    private static final class Fixture implements AutoCloseable {
        final Path artifact;
        final URLClassLoader loader;
        final Instrumentation instrumentation;
        final List<ClassFileTransformer> active = new ArrayList<>();
        final Set<Class<?>> loadedClasses = new java.util.LinkedHashSet<>();
        boolean failTransform, failRemoval, changeMatrixBody;
        boolean installObservedDisarmed, restoreObservedDisarmed, observedInstallation;
        byte[] originalTransformBytes, transformedTransformBytes, lastRetransformedTransformBytes;

        Fixture(Path artifact) throws Exception {
            this.artifact = artifact;
            List<URL> urls = new ArrayList<>();
            try (var paths = Files.walk(artifact.getParent(), 3)) {
                for (Path path :
                        paths.filter(p -> p.toString().endsWith(".jar")).toList())
                    urls.add(path.toUri().toURL());
            }
            loader = new URLClassLoader(urls.toArray(URL[]::new), getClass().getClassLoader()) {
                @Override
                protected Class<?> findClass(final String name) throws ClassNotFoundException {
                    final Class<?> defined = super.findClass(name);
                    loadedClasses.add(defined);
                    return defined;
                }
            };
            // Preload target and matrix dependency classes so eager retransform and rollback paths are exercised.
            loader.loadClass(MatrixScratchTransformer.OWNER.replace('/', '.'));
            loader.loadClass(
                    dev.turboism.adapter.cubism.optimization.geometry.RenderMatrixTransformer.MESH_RENDERER_OWNER
                            .replace('/', '.'));
            loader.loadClass(
                    dev.turboism.adapter.cubism.optimization.geometry.RenderMatrixTransformer.LINE_RENDERER_OWNER
                            .replace('/', '.'));
            loader.loadClass(MatrixScratchTransformer.MATRIX.replace('/', '.'));
            instrumentation = (Instrumentation) Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[] {Instrumentation.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isRetransformClassesSupported", "isModifiableClass" -> true;
                        case "getAllLoadedClasses" -> loadedClasses.toArray(Class<?>[]::new);
                        case "addTransformer" -> {
                            active.add((ClassFileTransformer) args[0]);
                            yield null;
                        }
                        case "removeTransformer" -> {
                            if (failRemoval && args[0] instanceof MatrixScratchTransformer) yield false;
                            yield active.remove(args[0]);
                        }
                        case "retransformClasses" -> {
                            boolean installing = active.stream().anyMatch(t -> t instanceof MatrixScratchTransformer);
                            Object entry = System.getProperties().get(GATE);
                            if (installing) {
                                installObservedDisarmed = entry instanceof AtomicBoolean gate && !gate.get();
                                observedInstallation = true;
                                if (failTransform) {
                                    failTransform = false;
                                    throw new UnmodifiableClassException("injected failure");
                                }
                            } else if (observedInstallation) {
                                restoreObservedDisarmed = !(entry instanceof AtomicBoolean gate) || !gate.get();
                            }
                            for (Class<?> type : (Class<?>[]) args[0]) {
                                byte[] bytes;
                                try (var input = type.getResourceAsStream(
                                        "/" + type.getName().replace('.', '/') + ".class")) {
                                    bytes = input.readAllBytes();
                                }
                                if (changeMatrixBody
                                        && type.getName().equals(MatrixScratchTransformer.MATRIX.replace('/', '.'))) {
                                    bytes = changeMatrix(bytes);
                                }
                                boolean isTarget =
                                        type.getName().equals(MatrixScratchTransformer.OWNER.replace('/', '.'));
                                if (isTarget && originalTransformBytes == null) {
                                    originalTransformBytes = bytes;
                                }
                                for (ClassFileTransformer transformer : List.copyOf(active)) {
                                    byte[] next = transformer.transform(
                                            type.getModule(),
                                            type.getClassLoader(),
                                            type.getName().replace('.', '/'),
                                            type,
                                            type.getProtectionDomain(),
                                            bytes);
                                    if (next != null) bytes = next;
                                }
                                if (isTarget) {
                                    if (installing) {
                                        transformedTransformBytes = bytes;
                                    }
                                    lastRetransformedTransformBytes = bytes;
                                }
                            }
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }

        /** The launch facts the shared protocol is installed with; the policy admits every hook. */
        InstallContext context() {
            return new InstallContext(
                    instrumentation,
                    artifact,
                    loader,
                    new RuntimeStartupConfig(false, false, false, false),
                    Runtime.version().feature());
        }
    }

    /** One schema-preserving instruction mutation in the trusted test reference, without ASM outside runtime. */
    private static byte[] changeMatrix(byte[] original) {
        byte[] changed = original.clone();
        var in = java.nio.ByteBuffer.wrap(changed);
        assertEquals(0xcafebabe, in.getInt());
        in.getShort();
        in.getShort();
        String[] utf = new String[Short.toUnsignedInt(in.getShort())];
        for (int index = 1; index < utf.length; index++) {
            int tag = Byte.toUnsignedInt(in.get());
            switch (tag) {
                case 1 -> {
                    byte[] text = new byte[Short.toUnsignedInt(in.getShort())];
                    in.get(text);
                    utf[index] = new String(text, java.nio.charset.StandardCharsets.UTF_8);
                }
                case 3, 4, 9, 10, 11, 12, 17, 18 -> in.position(in.position() + 4);
                case 5, 6 -> {
                    in.position(in.position() + 8);
                    index++;
                }
                case 7, 8, 16, 19, 20 -> in.position(in.position() + 2);
                case 15 -> in.position(in.position() + 3);
                default -> throw new AssertionError("unexpected constant-pool tag: " + tag);
            }
        }
        in.position(in.position() + 6);
        int interfaces = Short.toUnsignedInt(in.getShort());
        in.position(in.position() + 2 * interfaces);
        int fields = Short.toUnsignedInt(in.getShort());
        for (int field = 0; field < fields; field++) {
            in.position(in.position() + 6);
            skipAttributes(in);
        }
        int methods = Short.toUnsignedInt(in.getShort());
        for (int method = 0; method < methods; method++) {
            in.getShort();
            String name = utf[Short.toUnsignedInt(in.getShort())];
            String descriptor = utf[Short.toUnsignedInt(in.getShort())];
            int attributes = Short.toUnsignedInt(in.getShort());
            for (int attribute = 0; attribute < attributes; attribute++) {
                String kind = utf[Short.toUnsignedInt(in.getShort())];
                int length = in.getInt(), start = in.position();
                if (name.equals("b") && descriptor.equals("([F[F[FZ)V") && kind.equals("Code")) {
                    // Code starts after max_stack, max_locals and code_length.
                    // Both argument 1 and argument 2 have type float[]: the class
                    // remains structurally valid, but its first null check changes.
                    assertEquals(0x2b, Byte.toUnsignedInt(changed[start + 8]), "expected initial aload_1");
                    changed[start + 8] = 0x2c;
                    return changed;
                }
                in.position(start + length);
            }
        }
        throw new AssertionError("native multiplication Code attribute absent");
    }

    private static void skipAttributes(java.nio.ByteBuffer in) {
        int count = Short.toUnsignedInt(in.getShort());
        for (int attribute = 0; attribute < count; attribute++) {
            in.getShort();
            int length = in.getInt();
            in.position(in.position() + length);
        }
    }
}
