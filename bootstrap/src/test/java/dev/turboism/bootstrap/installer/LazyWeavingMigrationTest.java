package dev.turboism.bootstrap.installer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract;
import dev.turboism.adapter.cubism.optimization.geometry.MatrixScratchTransformer;
import dev.turboism.adapter.cubism.optimization.geometry.RenderMatrixTransformer;
import dev.turboism.adapter.cubism.optimization.modelinstances.ModelInstanceCoalesceTarget;
import dev.turboism.bootstrap.installer.modelupdate.VerifiedModelInstanceCoalesceInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedMatrixScratchInstaller;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.WeaveSource;
import dev.turboism.bootstrap.weave.WeaveTarget;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies static JAR bytecode verification and load-time lazy weaving infrastructure added for
 * the 9 migrated default-enabled {@code HOST_RESOLVED} installers.
 */
final class LazyWeavingMigrationTest {

    private static final class FinalSample {}

    private static class NonFinalSample {}

    @Test
    void weaveSourceJdkTargetAndExternalTargetSwitchBetweenLazyAndEagerWithoutLoading(@TempDir final Path tempDir)
            throws Exception {
        final Path hostJar = writeJarWithClasses(tempDir.resolve("host.jar"), FinalSample.class, NonFinalSample.class);
        final Path externalJar = writeJarWithClasses(tempDir.resolve("external.jar"), FinalSample.class);

        final Instrumentation emptyInstrumentation = stubInstrumentation(new Class<?>[0]);
        final Instrumentation loadedInstrumentation =
                stubInstrumentation(new Class<?>[] {String.class, FinalSample.class});

        final InstallContext emptyContext = new InstallContext(
                emptyInstrumentation,
                hostJar,
                getClass().getClassLoader(),
                new RuntimeStartupConfig(false, false, false, false),
                Runtime.version().feature());

        final ClassFileTransformer noop = new ClassFileTransformer() {};
        try (JarFile jar = new JarFile(hostJar.toFile())) {
            final WeaveSource lazySource = new WeaveSource("test", emptyContext, jar);

            final WeaveTarget lazyJdk = lazySource.jdkTarget("java/lang/String", noop, 1, () -> 0, () -> null);
            assertTrue(lazyJdk.isLazyLoadTarget(), "unloaded JDK class must produce WeaveTarget.onLoad");
            assertNull(lazyJdk.type());
            assertEquals("java/lang/String", lazyJdk.targetInternalName());

            // Non-java.base JDK modules (java.desktop) must also resolve via jdkTarget without loading.
            final WeaveTarget lazyContainer = lazySource.jdkTarget("java/awt/Container", noop, 1, () -> 0, () -> null);
            assertTrue(lazyContainer.isLazyLoadTarget(), "unloaded java.desktop class must produce WeaveTarget.onLoad");
            assertNull(lazyContainer.type());
            assertEquals("java/awt/Container", lazyContainer.targetInternalName());

            final WeaveTarget lazyJComponent =
                    lazySource.jdkTarget("javax/swing/JComponent", noop, 1, () -> 0, () -> null);
            assertTrue(lazyJComponent.isLazyLoadTarget(), "unloaded javax.swing class must produce WeaveTarget.onLoad");
            assertNull(lazyJComponent.type());
            assertEquals("javax/swing/JComponent", lazyJComponent.targetInternalName());

            final String finalInternal = FinalSample.class.getName().replace('.', '/');
            final WeaveTarget lazyExternal =
                    lazySource.target(finalInternal, externalJar, noop, 1, () -> 0, () -> null);
            assertTrue(lazyExternal.isLazyLoadTarget(), "unloaded external-JAR class must produce WeaveTarget.onLoad");
            assertNull(lazyExternal.type());
            assertEquals(finalInternal, lazyExternal.targetInternalName());

            // Static verifyFinal checks ACC_FINAL from JAR bytecode without loading the class.
            lazySource.verifyFinal(finalInternal, "must be final: ");
            final String nonFinalInternal = NonFinalSample.class.getName().replace('.', '/');
            assertThrows(
                    IllegalStateException.class, () -> lazySource.verifyFinal(nonFinalInternal, "must be final: "));
        }

        final InstallContext loadedContext = new InstallContext(
                loadedInstrumentation,
                hostJar,
                getClass().getClassLoader(),
                new RuntimeStartupConfig(false, false, false, false),
                Runtime.version().feature());
        try (JarFile jar = new JarFile(hostJar.toFile())) {
            final WeaveSource eagerSource = new WeaveSource("test", loadedContext, jar);
            final WeaveTarget eagerJdk = eagerSource.jdkTarget("java/lang/String", noop, 1, () -> 0, () -> null);
            assertFalse(eagerJdk.isLazyLoadTarget(), "already-loaded JDK class must produce eager WeaveTarget.single");
            assertEquals(String.class, eagerJdk.type());
        }
    }

    @Test
    @ReviewedCubismArtifactTest
    void migratedInstallersPrepareLazyTargetsWithoutLoadingTargetClassesAgainstReviewedHostJar() throws Exception {
        final String refRoot = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        final String ref = refRoot != null && !refRoot.isBlank() ? refRoot : System.getenv("TURBOISM_CUBISM_REF");
        assumeTrue(ref != null && !ref.isBlank(), "reviewed Cubism reference archive directory required");

        final Path cubismJar = Files.walk(Path.of(ref), 2)
                .filter(p -> p.getFileName().toString().equals("Live2D_Cubism.jar"))
                .sorted()
                .findFirst()
                .orElseThrow();

        final AtomicInteger retransformCalls = new AtomicInteger();
        final List<ClassFileTransformer> transformers = new ArrayList<>();
        final Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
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
                        retransformCalls.incrementAndGet();
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final List<String> loadedNames = new ArrayList<>();
        try (URLClassLoader trackingLoader =
                new URLClassLoader(
                        new URL[] {cubismJar.toUri().toURL()}, getClass().getClassLoader()) {
                    @Override
                    protected Class<?> findClass(final String name) throws ClassNotFoundException {
                        loadedNames.add(name);
                        return super.findClass(name);
                    }
                }) {
            final InstallContext context = new InstallContext(
                    instrumentation,
                    cubismJar,
                    trackingLoader,
                    new RuntimeStartupConfig(false, false, false, false),
                    Runtime.version().feature());

            try (JarFile jar = new JarFile(cubismJar.toFile())) {
                final var bound = ReviewedHostContract.requireBound(
                        ReviewedHostContract.resolve(
                                cubismJar,
                                ReviewedHostContract.candidates(
                                        ModelInstanceCoalesceTarget.targetClasses(), ModelInstanceCoalesceTarget::new)),
                        "model-instance coalescing");
                final WeaveSource source = new WeaveSource("model-instance coalescing", context, jar);
                final List<WeaveTarget> coalesceTargets =
                        VerifiedModelInstanceCoalesceInstaller.PLAN.targets().create(bound, source);
                assertEquals(3, coalesceTargets.size());
                for (final WeaveTarget target : coalesceTargets) {
                    assertTrue(target.isLazyLoadTarget(), "unloaded coalesce target must be lazy: " + target);
                    assertNull(target.type());
                }
            }

            try (var matrix = new VerifiedMatrixScratchInstaller(context);
                    JarFile jar = new JarFile(cubismJar.toFile())) {
                final var bound = ReviewedHostContract.requireBound(
                        ReviewedHostContract.resolve(
                                cubismJar,
                                ReviewedHostContract.candidates(
                                        MatrixScratchTransformer.targetClasses(),
                                        version -> VerifiedMatrixScratchInstaller.HOOK_ID)),
                        "matrix scratch");
                final WeaveSource source = new WeaveSource("matrix scratch", context, jar);
                final List<WeaveTarget> matrixTargets = matrix.plan().targets().create(bound, source);
                assertFalse(matrixTargets.isEmpty());
                assertFalse(matrix.dependencyOwners().isEmpty());
                assertTrue(
                        matrixTargets.stream().anyMatch(WeaveTarget::isLazyLoadTarget),
                        "unloaded matrix targets must be lazy");
                assertTrue(
                        matrixTargets.stream().allMatch(t -> t.type() == null),
                        "unloaded matrix targets must not hold eager Class<?> references");
                assertEquals(0, retransformCalls.get(), "lazy prepare must not trigger eager retransformClasses");
            }

            final Set<String> forbiddenEagerLoads = Set.of(
                    ModelInstanceCoalesceTarget.SOURCE_OWNER.replace('/', '.'),
                    ModelInstanceCoalesceTarget.EDIT_MODE_OWNER.replace('/', '.'),
                    ModelInstanceCoalesceTarget.UNDO_MANAGER_OWNER.replace('/', '.'),
                    MatrixScratchTransformer.OWNER.replace('/', '.'),
                    RenderMatrixTransformer.MESH_RENDERER_OWNER.replace('/', '.'),
                    RenderMatrixTransformer.LINE_RENDERER_OWNER.replace('/', '.'),
                    RenderMatrixTransformer.SHADER_OWNER.replace('/', '.'),
                    RenderMatrixTransformer.CAMERA_OWNER.replace('/', '.'),
                    RenderMatrixTransformer.MATERIAL_OWNER.replace('/', '.'));
            for (final String forbidden : forbiddenEagerLoads) {
                assertFalse(
                        loadedNames.contains(forbidden),
                        "lazy installer must not eagerly load host class: " + forbidden);
            }
            assertEquals(0, LoadedClassIndex.snapshot(instrumentation).size());
        }
    }

    private static Path writeJarWithClasses(final Path jarPath, final Class<?>... classes) throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jarPath))) {
            for (final Class<?> type : classes) {
                final String entryName = type.getName().replace('.', '/') + ".class";
                out.putNextEntry(new JarEntry(entryName));
                try (InputStream in = type.getResourceAsStream("/" + entryName)) {
                    assertNotNull(in, "class resource missing: " + entryName);
                    final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    in.transferTo(buffer);
                    out.write(buffer.toByteArray());
                }
                out.closeEntry();
            }
        }
        return jarPath;
    }

    private static Instrumentation stubInstrumentation(final Class<?>[] loadedClasses) {
        return (Instrumentation) Proxy.newProxyInstance(
                LazyWeavingMigrationTest.class.getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isRetransformClassesSupported", "isModifiableClass" -> true;
                    case "getAllLoadedClasses" -> loadedClasses.clone();
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
