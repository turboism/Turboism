package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationCallSiteTransformer;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationLifecycleTransformer;
import dev.turboism.bootstrap.installer.render.VerifiedGlGetErrorElisionInstaller;
import dev.turboism.bootstrap.installer.render.VerifiedUniformLocationInstaller;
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
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VerifiedUniformLocationInstallerTest {
    @Test
    void rejectsUnrequestedOldJvmSafeModeDisabledHookAndUnboundArtifact() {
        RuntimeStartupConfig normal = new RuntimeStartupConfig(false, false, false, false);
        Path missing = Path.of("missing-cubism-host.jar");
        assertFalse(VerifiedUniformLocationInstaller.admitted(missing, normal, false, 17));
        assertFalse(VerifiedUniformLocationInstaller.admitted(missing, normal, true, 16));
        assertFalse(VerifiedUniformLocationInstaller.admitted(
                missing, new RuntimeStartupConfig(true, false, false, false), true, 17));
        assertFalse(VerifiedUniformLocationInstaller.admitted(
                missing,
                new RuntimeStartupConfig(
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        Set.of(VerifiedUniformLocationInstaller.HOOK_ID)),
                true,
                17));
        assertFalse(
                VerifiedUniformLocationInstaller.admitted(missing, normal, true, 17),
                "an artifact without a reviewed uniform contract must not admit");
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void admitsRequestedArtifactWhoseShaderClassesMatchAReviewedContract() {
        final String supplied = System.getenv("TURBOISM_UNIFORM_HOST_JAR");
        assumeTrue(
                supplied != null && !supplied.isBlank() && Files.isRegularFile(Path.of(supplied)),
                "no TURBOISM_UNIFORM_HOST_JAR evidence supplied");
        assertTrue(VerifiedUniformLocationInstaller.admitted(
                Path.of(supplied), new RuntimeStartupConfig(false, false, false, false), true, 17));
    }

    @Test
    void startupAndFailureCleanupRemainBeforeUserRuntime() throws Exception {
        NativeOptimizationStartupOrder.assertBeforeRuntime();
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void exactReferencesExerciseRegistrationAndRestorationWithoutRunningEditor() throws Exception {
        try (Fixture fixture = fixture()) {
            VerifiedUniformLocationInstaller installer = new VerifiedUniformLocationInstaller(fixture.context());
            installer.install();
            assertTrue(System.getProperties().containsKey(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY));
            assertEquals(5, fixture.active.size());
            installer.close();
            assertTrue(installer.restored());
            assertEquals(0, fixture.active.size());
            assertFalse(System.getProperties().containsKey(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY));
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void failedRetransformRollsBackAllOwnedSlotsAndTransforms() throws Exception {
        try (Fixture fixture = fixture()) {
            VerifiedUniformLocationInstaller installer = new VerifiedUniformLocationInstaller(fixture.context());
            fixture.failHookRetransform = true;
            assertThrows(Exception.class, installer::install);
            assertEquals(0, fixture.active.size());
            assertFalse(System.getProperties().containsKey(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY));
            installer.close();
        }
    }

    @Test
    void incompleteMutationInventoryIsNotAdmitted(@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
        Path path = directory.resolve("missing-writers.jar");
        try (var output = new java.util.jar.JarOutputStream(Files.newOutputStream(path))) {
            output.putNextEntry(new java.util.jar.JarEntry("empty.txt"));
            output.closeEntry();
        }
        try (var jar = new java.util.jar.JarFile(path.toFile())) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> VerifiedUniformLocationInstaller.verifyMutationInventory(jar));
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void glGetErrorElisionCompositionInstallsAndRestoresInOrder() throws Exception {
        try (Fixture fixture = fixture()) {
            VerifiedGlGetErrorElisionInstaller elision =
                    new VerifiedGlGetErrorElisionInstaller(fixture.instrumentation, fixture.artifact, fixture.loader);
            elision.install();
            assertEquals(1, elision.elided());
            VerifiedUniformLocationInstaller uniform = new VerifiedUniformLocationInstaller(fixture.context());
            uniform.install();
            assertTrue(System.getProperties().containsKey(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY));
            uniform.close();
            assertTrue(uniform.restored(), "uniform restore must see the elided baseline it was admitted under");
            elision.close();
            assertTrue(elision.restored(), "elision restore must see the official baseline after uniform closed first");
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void foreignElidedBodyWithoutOurInstallationMarkerIsRejected() throws Exception {
        try (Fixture fixture = fixture()) {
            // A byte-identical elision produced by an unregistered transformer is
            // indistinguishable from foreign instrumentation: strict admission.
            var target = dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTarget.of(
                            dev.turboism.mapping.verification.contract.HostArtifactDigest.from(fixture.artifact))
                    .orElseThrow();
            byte[] reference;
            try (var jar = new java.util.jar.JarFile(fixture.artifact.toFile());
                    var input = jar.getInputStream(jar.getJarEntry(target.owner() + ".class"))) {
                reference = input.readAllBytes();
            }
            var foreign = new dev.turboism.adapter.cubism.optimization.glerror.GlGetErrorElisionTransformer(
                    fixture.loader, fixture.artifact, reference, target);
            fixture.active.add(foreign);
            IllegalStateException failure = assertThrows(
                    IllegalStateException.class, () -> new VerifiedUniformLocationInstaller(fixture.context()));
            assertTrue(
                    failure.getMessage().contains(target.owner() + "." + target.method()),
                    "the rejection must name the drifted method: " + failure.getMessage());
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void shaderUniformComposedBaselineIsAdmittedOnlyWithItsPatchRecord() throws Exception {
        final String shader = "com/live2d/graphics3d/shader/GShader";
        try (Fixture fixture = fixture()) {
            byte[] reference;
            try (var jar = new java.util.jar.JarFile(fixture.artifact.toFile());
                    var input = jar.getInputStream(jar.getJarEntry(shader + ".class"))) {
                reference = input.readAllBytes();
            }
            // Exactly the real retransform baseline: the shader-uniform hook is
            // registered retransformation-incapable, so its patched definition is what
            // this installer observes.
            fixture.baseline.put(
                    shader,
                    dev.turboism.adapter.cubism.optimization.shader.ShaderUniformTransformer.composedDefinition(
                            reference));
            IllegalStateException rejected = assertThrows(
                    IllegalStateException.class,
                    () -> new VerifiedUniformLocationInstaller(fixture.context()),
                    "a patched body without our own patch record is foreign instrumentation");
            assertTrue(rejected.getMessage().contains(shader + ".preDraw_exe"), rejected.getMessage());

            dev.turboism.adapter.cubism.optimization.shader.ShaderUniformTransformer.markPatched(
                    fixture.loader, shader);
            try {
                VerifiedUniformLocationInstaller uniform = new VerifiedUniformLocationInstaller(fixture.context());
                assertTrue(uniform.seamComposed(), "the composed shader seam must be recognised");
                uniform.install();
                assertTrue(System.getProperties().containsKey(UniformLocationCallSiteTransformer.LOOKUP_PROPERTY));
                uniform.close();
                assertTrue(uniform.restored(), "restore must see the composed baseline it was admitted under");
            } finally {
                dev.turboism.adapter.cubism.optimization.shader.ShaderUniformTransformer.clearPatched(
                        fixture.loader, shader);
            }
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void officialBaselineReportsAnUncomposedSeam() throws Exception {
        try (Fixture fixture = fixture()) {
            VerifiedUniformLocationInstaller uniform = new VerifiedUniformLocationInstaller(fixture.context());
            assertFalse(uniform.seamComposed());
            uniform.install();
            uniform.close();
            assertTrue(uniform.restored());
        }
    }

    @Test
    @HostAppLibArtifactTest(
            reason = "Requires bundled Cubism app/lib jogl-all.jar not present in the pure 21-JAR archive.")
    void elisionClosedBeforeUniformKeepsOfficialAdmission() throws Exception {
        try (Fixture fixture = fixture()) {
            VerifiedGlGetErrorElisionInstaller elision =
                    new VerifiedGlGetErrorElisionInstaller(fixture.instrumentation, fixture.artifact, fixture.loader);
            elision.install();
            elision.close();
            assertTrue(elision.restored());
            VerifiedUniformLocationInstaller uniform = new VerifiedUniformLocationInstaller(fixture.context());
            uniform.install();
            uniform.close();
            assertTrue(uniform.restored());
        }
    }

    private static Fixture fixture() throws Exception {
        String supplied = System.getenv("TURBOISM_UNIFORM_HOST_JAR");
        assumeTrue(supplied != null && !supplied.isBlank(), "exact reference artifact not supplied");
        return new Fixture(Path.of(supplied));
    }
    /** JVM instrumentation protocol double; bytecode and class identities are real references. */
    private static final class Fixture implements AutoCloseable {
        final Path artifact;
        final URLClassLoader loader;
        final List<ClassFileTransformer> active = new ArrayList<>();
        /** Initial bytes an upstream retransformation-incapable transformer already rewrote. */
        final java.util.Map<String, byte[]> baseline = new java.util.HashMap<>();

        final Instrumentation instrumentation;
        boolean failHookRetransform;

        Fixture(Path artifact) throws Exception {
            this.artifact = artifact;
            List<URL> urls = new ArrayList<>();
            try (var files = Files.walk(artifact.getParent(), 3)) {
                for (Path path :
                        files.filter(path -> path.toString().endsWith(".jar")).toList())
                    urls.add(path.toUri().toURL());
            }
            loader = new URLClassLoader(urls.toArray(URL[]::new), getClass().getClassLoader());
            instrumentation = (Instrumentation) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {Instrumentation.class}, (proxy, method, args) -> {
                        return switch (method.getName()) {
                            case "isRetransformClassesSupported", "isModifiableClass" -> true;
                            case "addTransformer" -> {
                                active.add((ClassFileTransformer) args[0]);
                                yield null;
                            }
                            case "removeTransformer" -> active.remove(args[0]);
                            case "retransformClasses" -> {
                                boolean containsHook = active.stream()
                                        .anyMatch(value -> value instanceof UniformLocationCallSiteTransformer
                                                || value instanceof UniformLocationLifecycleTransformer);
                                if (containsHook && failHookRetransform) {
                                    failHookRetransform = false;
                                    throw new UnmodifiableClassException("injected installation failure");
                                }
                                for (Class<?> type : (Class<?>[]) args[0]) {
                                    String internal = type.getName().replace('.', '/');
                                    byte[] bytes = baseline.get(internal);
                                    if (bytes == null) {
                                        try (var input = type.getResourceAsStream("/" + internal + ".class")) {
                                            bytes = input.readAllBytes();
                                        }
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
                                }
                                yield null;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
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
}
