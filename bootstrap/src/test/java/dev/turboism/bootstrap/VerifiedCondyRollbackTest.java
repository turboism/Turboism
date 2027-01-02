package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.camera.CameraMatrixCacheBridge;
import dev.turboism.adapter.cubism.optimization.deferred.DeferredGlErrorCheckTransformer;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchBridge;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchTransformer;
import dev.turboism.adapter.cubism.optimization.meshsetup.SkippedFrameMeshSetupElisionBridge;
import dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalBridge;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationHookBridge;
import dev.turboism.bootstrap.installer.mesh.VerifiedSkippedFrameMeshSetupElisionInstaller;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedSortingInfoCacheInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedCameraMatrixCacheInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedDeferredGlErrorCheckInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedMatrixScratchInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedRenderPassTraversalInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedUniformLocationInstaller;
import dev.turboism.bootstrap.weave.Admission;
import dev.turboism.bootstrap.weave.BridgeLayer;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.JvmCheck;
import dev.turboism.bootstrap.weave.PolicyCheck;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveEffects;
import dev.turboism.bootstrap.weave.WeavePlan;
import dev.turboism.bootstrap.weave.WeaveSpec;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.mapping.verification.HostAppLibArtifactTest;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies multi-cycle installer publication before retransformation, close rollback, and
 * reinstallation across reviewed host installers in {@code :bootstrap:test}.
 */
final class VerifiedCondyRollbackTest {

    @AfterEach
    void clearProperties() {
        final Properties properties = System.getProperties();
        properties.remove(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
        properties.remove(UniformLocationHookBridge.DEFER_QUERY_PROPERTY);
        properties.remove(UniformLocationHookBridge.DEFER_REPORT_PROPERTY);
        properties.remove(UniformLocationHookBridge.ENABLE_PROPERTY);
        properties.remove(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
        properties.remove(CameraMatrixCacheBridge.GET_PROPERTY);
        properties.remove(SkippedFrameMeshSetupElisionBridge.PREDICATE_PROPERTY);
        properties.remove(MatrixScratchTransformer.ADMISSION_PROPERTY);
        properties.remove(MatrixScratchBridge.CALLBACK_PROPERTY);
        properties.remove(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY);
        properties.remove(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY);
        properties.remove(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY);
        properties.remove(MatrixScratchBridge.SORT_BATCH_END_PROPERTY);
        properties.remove(MatrixScratchBridge.STATS_PROPERTY);
        properties.remove(RenderPassTraversalBridge.PRE_DRAW_LABELS_PROPERTY);
        properties.remove(RenderPassTraversalBridge.POST_DRAW_LABELS_PROPERTY);
        properties.remove(RenderPassTraversalBridge.UNIFORM_PAIR_PROPERTY);
    }

    @Test
    void restoreFailureStillDisarmsWovenJava17HostClassViaAtomicSlotCell() throws Exception {
        final String slotKey = "turboism.test.verified-install.restore-failure";
        HostSlotRegistry.remove(slotKey);
        final Path tempJar = Files.createTempFile("verified-install-restore-failure", ".jar");
        try (var jarOut = new java.util.jar.JarOutputStream(Files.newOutputStream(tempJar))) {
            jarOut.putNextEntry(new java.util.jar.JarEntry("META-INF/MANIFEST.MF"));
            jarOut.write("Manifest-Version: 1.0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jarOut.closeEntry();
        }
        try {
            final Class<?> targetType = VerifiedCondyRollbackTest.class;
            final AtomicBoolean failNextRetransform = new AtomicBoolean(false);
            final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
            final byte[] officialBytes = "official-host".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                    VerifiedCondyRollbackTest.class.getClassLoader(),
                    new Class<?>[] {Instrumentation.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isRetransformClassesSupported", "isModifiableClass" -> true;
                        case "getAllLoadedClasses" -> new Class<?>[] {targetType};
                        case "addTransformer" -> {
                            activeTransformers.add((ClassFileTransformer) args[0]);
                            yield null;
                        }
                        case "removeTransformer" -> activeTransformers.remove(args[0]);
                        case "retransformClasses" -> {
                            if (failNextRetransform.get()) {
                                throw new UnmodifiableClassException("simulated restoreOriginalDefinitions failure");
                            }
                            for (final Class<?> type : (Class<?>[]) args[0]) {
                                byte[] current = officialBytes.clone();
                                for (final ClassFileTransformer transformer : List.copyOf(activeTransformers)) {
                                    final byte[] next = transformer.transform(
                                            type.getModule(),
                                            type.getClassLoader(),
                                            type.getName().replace('.', '/'),
                                            type,
                                            type.getProtectionDomain(),
                                            current);
                                    if (next != null) {
                                        current = next;
                                    }
                                }
                            }
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final int[] matches = {0};
            final ClassFileTransformer countingTransformer = new ClassFileTransformer() {
                @Override
                public byte[] transform(
                        final Module module,
                        final ClassLoader loader,
                        final String className,
                        final Class<?> classBeingRedefined,
                        final ProtectionDomain protectionDomain,
                        final byte[] classfileBuffer) {
                    if (classBeingRedefined == targetType) {
                        matches[0]++;
                        final byte[] woven = classfileBuffer.clone();
                        woven[woven.length - 1] ^= 1;
                        return woven;
                    }
                    return null;
                }
            };
            final Supplier<String> callback = () -> "bridged";
            final WeaveSpec<String> spec = new WeaveSpec<>(
                    new Admission("test.restore-failure", PolicyCheck.REQUIRED, JvmCheck.AT_LEAST_17),
                    "restore-failure test",
                    artifact -> java.util.Optional.of("bound"),
                    new WeavePlan<>(
                            (contract, source) -> List.of(WeaveTarget.single(
                                    targetType, countingTransformer, 1, () -> matches[0], () -> null)),
                            WeavePlan.PostCheck.NONE),
                    (contract, ctx) -> new BridgeLayer() {
                        private HostSlotRegistry.Lease lease;

                        @Override
                        public void install() {
                            lease = HostSlotRegistry.publish(slotKey, callback);
                        }

                        @Override
                        public void close() {
                            if (lease != null) {
                                lease.close();
                            }
                        }
                    },
                    WeaveEffects.none());

            final InstallContext ctx = new InstallContext(
                    instrumentation,
                    tempJar,
                    targetType.getClassLoader(),
                    new RuntimeStartupConfig(false, false, false, false),
                    Runtime.version().feature());
            final var attempt = VerifiedInstall.install(spec, ctx);
            final var installed = assertInstanceOf(VerifiedInstall.Attempt.Installed.class, attempt);

            // Resolve the exact AtomicReference cell that Java 17 ConstantDynamic caches in the host class.
            @SuppressWarnings("unchecked")
            final Function<Object, Object> resolver =
                    (Function<Object, Object>) System.getProperties().get(HostSlotRegistry.SLOT_CELL_RESOLVER_PROPERTY);
            assertNotNull(resolver);
            final AtomicReference<?> cell = assertInstanceOf(AtomicReference.class, resolver.apply(slotKey));
            assertSame(callback, cell.get());

            // Simulate restoreOriginalDefinitions() failure during VerifiedInstall.release().
            failNextRetransform.set(true);
            assertThrows(RuntimeException.class, () -> installed.hook().close());
            assertFalse(installed.hook().restored());

            // Even though bytecode restoration failed, bridge.close() cleared the AtomicReference cell,
            // so any woven Java 17 host class immediately observes null and falls back to native.
            assertNull(cell.get());
            assertNull(HostSlotRegistry.get(slotKey));
        } finally {
            HostSlotRegistry.remove(slotKey);
            Files.deleteIfExists(tempJar);
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason =
                    "Requires bundled Cubism app/lib jogl-all.jar and kotlin-stdlib for deferred camera/mesh setup linkage.")
    void deferredCameraAndMeshSetupInstallersPublishBeforeRetransformAndRestoreAcrossCycles() throws Exception {
        final String configuredJar = System.getProperty("turboism.test.cubism5305Jar", "");
        final Path artifact = !configuredJar.isBlank()
                ? Path.of(configuredJar)
                : Path.of(
                        System.getProperty("user.home"),
                        ".local",
                        "share",
                        "cubism-reference",
                        "5.3.05",
                        "proton",
                        "pfx",
                        "drive_c",
                        "Program Files",
                        "Live2D Cubism 5.3",
                        "app",
                        "lib",
                        "Live2D_Cubism.jar");
        final Path libDir = artifact.getParent();
        assumeTrue(Files.isRegularFile(artifact) && libDir != null, "Cubism 5.3.05 reference lib directory absent");

        final List<URL> urls = new ArrayList<>();
        try (var jars = Files.walk(libDir, 2)) {
            for (final Path jar :
                    jars.filter(p -> p.toString().endsWith(".jar")).toList()) {
                urls.add(jar.toUri().toURL());
            }
        }
        final RuntimeStartupConfig config = new RuntimeStartupConfig(false, false, false, false);
        try (URLClassLoader loader =
                new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
            final RetransformRecorder recorder = new RetransformRecorder();
            final InstallContext context = new InstallContext(
                    recorder.instrumentation,
                    artifact,
                    loader,
                    config,
                    Runtime.version().feature());

            for (int cycle = 0; cycle < 2; cycle++) {
                recorder.resetSnapshots();
                try (var uniform = new VerifiedUniformLocationInstaller(context);
                        var deferred = new VerifiedDeferredGlErrorCheckInstaller(context, false);
                        var camera = new VerifiedCameraMatrixCacheInstaller(context);
                        var meshSetup = new VerifiedSkippedFrameMeshSetupElisionInstaller(context);
                        var sorting = new VerifiedSortingInfoCacheInstaller(context);
                        var matrixScratch = new VerifiedMatrixScratchInstaller(context);
                        var renderPass = new VerifiedRenderPassTraversalInstaller(context)) {
                    uniform.install();
                    assertTrue(
                            System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY)
                                    instanceof AtomicBoolean);
                    deferred.install();
                    camera.install();
                    meshSetup.install();
                    sorting.install();
                    matrixScratch.install();
                    renderPass.install();

                    assertFalse(recorder.rewritten.isEmpty(), "cycle " + cycle + " must retransform target classes");
                    assertNotNull(
                            recorder.observedAtFirstRetransform.get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY));
                    assertNotNull(recorder.observedAtFirstRetransform.get(CameraMatrixCacheBridge.GET_PROPERTY));
                    assertNotNull(recorder.observedAtFirstRetransform.get(
                            SkippedFrameMeshSetupElisionBridge.PREDICATE_PROPERTY));
                    assertTrue(
                            recorder.observedAtFirstRetransform.get(MatrixScratchTransformer.ADMISSION_PROPERTY)
                                    instanceof AtomicBoolean);
                    assertNotNull(
                            recorder.observedAtFirstRetransform.get(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY));
                    assertNotNull(
                            recorder.observedAtFirstRetransform.get(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY));
                    assertNotNull(
                            recorder.observedAtFirstRetransform.get(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY));
                    assertNotNull(recorder.observedAtFirstRetransform.get(MatrixScratchBridge.SORT_BATCH_END_PROPERTY));
                    assertNotNull(
                            recorder.observedAtFirstRetransform.get(RenderPassTraversalBridge.UNIFORM_PAIR_PROPERTY));

                    renderPass.close();
                    matrixScratch.close();
                    sorting.close();
                    meshSetup.close();
                    camera.close();
                    deferred.close();
                    uniform.close();
                    assertTrue(renderPass.restored());
                    assertTrue(matrixScratch.restored());
                    assertTrue(deferred.restored());
                    assertTrue(camera.restored());
                    assertTrue(meshSetup.restored());
                    assertTrue(sorting.restored());
                    assertTrue(uniform.restored());
                }
                recorder.assertAllRestored();
                assertNull(System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY));
                assertNull(System.getProperties().get(CameraMatrixCacheBridge.GET_PROPERTY));
                assertNull(System.getProperties().get(SkippedFrameMeshSetupElisionBridge.PREDICATE_PROPERTY));
                assertNull(System.getProperties().get(MatrixScratchTransformer.ADMISSION_PROPERTY));
                assertNull(System.getProperties().get(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY));
                assertNull(System.getProperties().get(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY));
                assertNull(System.getProperties().get(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY));
                assertNull(System.getProperties().get(MatrixScratchBridge.SORT_BATCH_END_PROPERTY));
                assertNull(System.getProperties().get(RenderPassTraversalBridge.UNIFORM_PAIR_PROPERTY));
            }
        }
    }

    private static final class RetransformRecorder {
        private final List<ClassFileTransformer> transformers = new ArrayList<>();
        private final Map<Class<?>, byte[]> original = new LinkedHashMap<>();
        private final Map<Class<?>, byte[]> current = new LinkedHashMap<>();
        private final List<Class<?>> rewritten = new ArrayList<>();
        private final Map<String, Object> observedAtFirstRetransform = new LinkedHashMap<>();
        private final Instrumentation instrumentation;

        RetransformRecorder() {
            this.instrumentation = (Instrumentation) Proxy.newProxyInstance(
                    RetransformRecorder.class.getClassLoader(),
                    new Class<?>[] {Instrumentation.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "isRetransformClassesSupported", "isModifiableClass" -> true;
                        case "getAllLoadedClasses" -> new Class<?>[0];
                        case "addTransformer" -> {
                            transformers.add((ClassFileTransformer) args[0]);
                            yield null;
                        }
                        case "removeTransformer" -> transformers.remove(args[0]);
                        case "retransformClasses" -> {
                            for (final Class<?> type : (Class<?>[]) args[0]) {
                                retransform(type);
                            }
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        void resetSnapshots() {
            rewritten.clear();
            observedAtFirstRetransform.clear();
        }

        private void retransform(final Class<?> type) throws Exception {
            captureSlotSnapshot(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
            captureSlotSnapshot(CameraMatrixCacheBridge.GET_PROPERTY);
            captureSlotSnapshot(SkippedFrameMeshSetupElisionBridge.PREDICATE_PROPERTY);
            captureSlotSnapshot(MatrixScratchTransformer.ADMISSION_PROPERTY);
            captureSlotSnapshot(MatrixScratchBridge.RENDER_CALLBACK_PROPERTY);
            captureSlotSnapshot(MatrixScratchBridge.SORTING_CALLBACK_PROPERTY);
            captureSlotSnapshot(MatrixScratchBridge.SORT_BATCH_BEGIN_PROPERTY);
            captureSlotSnapshot(MatrixScratchBridge.SORT_BATCH_END_PROPERTY);
            captureSlotSnapshot(RenderPassTraversalBridge.UNIFORM_PAIR_PROPERTY);

            byte[] bytes;
            try (var input = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
                assertNotNull(input, type.getName());
                bytes = input.readAllBytes();
            }
            original.putIfAbsent(type, bytes.clone());
            for (final ClassFileTransformer transformer : List.copyOf(transformers)) {
                final byte[] next = transformer.transform(
                        type.getModule(),
                        type.getClassLoader(),
                        type.getName().replace('.', '/'),
                        type,
                        type.getProtectionDomain(),
                        bytes);
                if (next != null) {
                    bytes = next;
                    if (!rewritten.contains(type)) {
                        rewritten.add(type);
                    }
                }
            }
            current.put(type, bytes);
        }

        private void captureSlotSnapshot(final String key) {
            if (!observedAtFirstRetransform.containsKey(key)) {
                final Object val = System.getProperties().get(key);
                if (val != null) {
                    observedAtFirstRetransform.put(key, val);
                }
            }
        }

        void assertAllRestored() {
            assertTrue(transformers.isEmpty(), "every transformer must be removed after close");
            for (final Class<?> type : rewritten) {
                assertArrayEquals(original.get(type), current.get(type), type.getName() + " must be restored");
                assertFalse(Arrays.equals(original.get(type), new byte[0]));
            }
        }
    }
}
