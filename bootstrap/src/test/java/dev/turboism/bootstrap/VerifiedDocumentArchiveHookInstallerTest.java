package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.adapter.cubism.weaving.SyntheticReferenceShapeTestSupport;
import dev.turboism.bootstrap.contributor.archive.DocumentArchiveHookContributor;
import dev.turboism.bootstrap.installer.archive.VerifiedDocumentArchiveHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.File;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests {@link VerifiedDocumentArchiveHookInstaller} and {@link DocumentArchiveHookContributor}
 * installation, retransformation, reversible shutdown, fail-closed admission, and kill-switch
 * behavior.
 */
final class VerifiedDocumentArchiveHookInstallerTest {

    @Test
    void installRetransformsBothTargetClassesAndCloseRestoresOriginalBytecode(@TempDir final Path tempDir)
            throws Exception {
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final Map<String, byte[]> rawClasses = compileSyntheticHostClasses(tempDir, profile);
        final byte[] formatBytes = rawClasses.get(profile.formatCheckOwner());
        final byte[] serializeBytes = rawClasses.get(profile.uuSerializeClass());
        assertNotNull(formatBytes);
        assertNotNull(serializeBytes);

        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final ByteArrayLoader loader = new ByteArrayLoader(getClass().getClassLoader(), rawClasses);
        final Class<?> formatClass = loader.loadClass(profile.formatCheckOwner().replace('/', '.'));
        final Class<?> serializeClass =
                loader.loadClass(profile.uuSerializeClass().replace('/', '.'));
        instrumentation.loadedClasses = new Class<?>[] {formatClass, serializeClass};
        instrumentation.rawBytesByClass = Map.of(formatClass, formatBytes, serializeClass, serializeBytes);

        final List<String> diagnostics = new ArrayList<>();
        try (AutoCloseable ignored = SyntheticReferenceShapeTestSupport.allowSyntheticReferenceForTests()) {
            final VerifiedDocumentArchiveHookInstaller installer = new VerifiedDocumentArchiveHookInstaller(
                    instrumentation.proxy(), null, loader, profile, null, diagnostics::add);
            installer.install();

            assertEquals(
                    2, instrumentation.activeTransformers.size(), "must install format-check and save transformers");
            assertEquals(1, instrumentation.retransformBatches.size());
            assertEquals(List.of(formatClass, serializeClass), instrumentation.retransformBatches.get(0));
            assertFalse(Arrays.equals(formatBytes, instrumentation.lastTransformedBytes.get(formatClass)));
            assertFalse(Arrays.equals(serializeBytes, instrumentation.lastTransformedBytes.get(serializeClass)));
            assertEquals(1, installer.saveMatches());
            assertTrue(diagnostics.isEmpty(), "unexpected diagnostics: " + diagnostics);

            installer.close();

            assertTrue(instrumentation.activeTransformers.isEmpty(), "close must remove all transformers");
            assertEquals(2, instrumentation.retransformBatches.size(), "close must restore original classes");
            assertTrue(Arrays.equals(formatBytes, instrumentation.lastTransformedBytes.get(formatClass)));
            assertTrue(Arrays.equals(serializeBytes, instrumentation.lastTransformedBytes.get(serializeClass)));
        }
    }

    @Test
    void contributorEnforcesHostResolvedPhaseFailClosedAdmissionAndKillSwitch(@TempDir final Path tempDir)
            throws Exception {
        final DocumentArchiveHookContributor contributor = new DocumentArchiveHookContributor();
        assertEquals("TURBOISM_DOCUMENT_ARCHIVE_HOOK", contributor.id());
        assertEquals(HookContributor.Phase.HOST_RESOLVED, contributor.phase());
        assertEquals(VerifiedDocumentArchiveHookInstaller.HOOK_ID, contributor.policyId());
        assertTrue(contributor.defersWeave());
        assertTrue(contributor.closesOnProcessExit());
        assertFalse(contributor.requiredInSafeMode());

        final Path unreviewedJar = Files.writeString(tempDir.resolve("unreviewed.jar"), "not-a-reviewed-jar");
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final HookEnvironment unreviewedEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .fullRuntimeAdmission(true)
                .profile("5.3.05")
                .host(new HostClassLocator.LocatedHost(Object.class, getClass().getClassLoader(), unreviewedJar))
                .build();
        assertFalse(contributor.admitted(unreviewedEnv), "unreviewed host artifact must fail closed");
        assertThrows(
                IllegalArgumentException.class,
                () -> new VerifiedDocumentArchiveHookInstaller(
                        instrumentation.proxy(), unreviewedJar, getClass().getClassLoader(), null));

        final RuntimeStartupConfig disabledPolicy = new RuntimeStartupConfig(
                false, false, false, false, false, false, false, Set.of(VerifiedDocumentArchiveHookInstaller.HOOK_ID));
        final HookEnvironment disabledEnv = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .startupPolicy(disabledPolicy)
                .build();
        final String disabledRefusal = NativeOptimizationPolicy.startupPolicyRefusal(contributor, disabledEnv);
        assertNotNull(disabledRefusal, "hooks.disabledIds must refuse DocumentArchiveHookContributor");
        assertTrue(disabledRefusal.contains(VerifiedDocumentArchiveHookInstaller.HOOK_ID), disabledRefusal);
    }

    @Test
    @ReviewedCubismArtifactTest
    void contributorAdmitsEveryReviewedCubismArtifactWhenReferenceJarsArePresent() {
        final String env = System.getenv("TURBOISM_CUBISM_REF");
        Assumptions.assumeTrue(env != null && !env.isBlank() && Files.isDirectory(Path.of(env)));
        final Path root = Path.of(env);
        final DocumentArchiveHookContributor contributor = new DocumentArchiveHookContributor();
        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        int checked = 0;
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            Path jar = root.resolve(version).resolve("Live2D_Cubism.jar");
            if (!Files.isRegularFile(jar)) {
                jar = root.resolve("cubism-" + version).resolve("Live2D_Cubism.jar");
            }
            if (!Files.isRegularFile(jar)) {
                continue;
            }
            final HookEnvironment hookEnv = HookEnvironment.builder()
                    .instrumentation(instrumentation.proxy())
                    .fullRuntimeAdmission(true)
                    .profile(version)
                    .host(new HostClassLocator.LocatedHost(
                            Object.class, getClass().getClassLoader(), jar))
                    .build();
            assertTrue(contributor.admitted(hookEnv), "must admit reviewed Cubism " + version);
            checked++;
        }
        assertEquals(ReviewedHostArtifacts.all().size(), checked);
    }

    private static Map<String, byte[]> compileSyntheticHostClasses(
            final Path tempDir, final DocumentArchiveHostProfile profile) throws IOException {
        final Path srcDir = tempDir.resolve("src");
        final Path outDir = tempDir.resolve("classes");
        Files.createDirectories(outDir);

        final String formatSimple =
                profile.formatCheckOwner().substring(profile.formatCheckOwner().lastIndexOf('/') + 1);
        final String formatPkg = profile.formatCheckOwner()
                .substring(0, profile.formatCheckOwner().lastIndexOf('/'))
                .replace('/', '.');

        final List<Path> sources = List.of(
                writeSource(
                        srcDir,
                        profile.formatCheckOwner(),
                        "package " + formatPkg + ";\n"
                                + "import java.io.File;\n"
                                + "public final class " + formatSimple + " {\n"
                                + "  public final boolean a(File f, boolean b) { return false; }\n"
                                + "  public final boolean b(File f, boolean b) { return false; }\n"
                                + "  public final boolean c(File f, boolean b) { return false; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        "com/live2d/serialize/CompressOption",
                        "package com.live2d.serialize;\npublic final class CompressOption {}\n"),
                writeSource(
                        srcDir,
                        "com/live2d/graphics/CWritableImage",
                        "package com.live2d.graphics;\npublic final class CWritableImage {}\n"),
                writeSource(
                        srcDir,
                        profile.archiveWriterClass(),
                        "package com.live2d.serialize.archiver;\n"
                                + "import java.io.File;\n"
                                + "public final class ArchiveWriter {\n"
                                + "  public void write(File file) {}\n"
                                + "  public boolean verifyAfterWrite(File file) { return true; }\n"
                                + "}\n"),
                writeSource(
                        srcDir,
                        profile.uuSerializeClass(),
                        "package com.live2d.serialize;\n"
                                + "import com.live2d.graphics.CWritableImage;\n"
                                + "import com.live2d.serialize.archiver.ArchiveWriter;\n"
                                + "import java.io.File;\n"
                                + "import java.util.HashMap;\n"
                                + "public final class UUSerialize {\n"
                                + "  public boolean serializeToFile(\n"
                                + "      File file, Object obj, boolean b1, CompressOption opt,\n"
                                + "      CWritableImage img, HashMap map, boolean b2, int n) {\n"
                                + "    ArchiveWriter writer = new ArchiveWriter();\n"
                                + "    writer.write(file);\n"
                                + "    return writer.verifyAfterWrite(file);\n"
                                + "  }\n"
                                + "}\n"));

        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler required for test");
        final List<String> args = new ArrayList<>();
        args.add("-d");
        args.add(outDir.toString());
        for (final Path source : sources) {
            args.add(source.toString());
        }
        assertEquals(0, compiler.run(null, null, null, args.toArray(String[]::new)), "synthetic compilation failed");

        final Map<String, byte[]> classes = new LinkedHashMap<>();
        try (var walk = Files.walk(outDir)) {
            for (final Path classFile :
                    walk.filter(p -> p.toString().endsWith(".class")).toList()) {
                final String rel = outDir.relativize(classFile).toString().replace(File.separatorChar, '/');
                classes.put(rel.substring(0, rel.length() - ".class".length()), Files.readAllBytes(classFile));
            }
        }
        return classes;
    }

    private static Path writeSource(final Path srcDir, final String internalName, final String content)
            throws IOException {
        final Path file = srcDir.resolve(internalName + ".java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private static final class ByteArrayLoader extends ClassLoader {
        private final Map<String, byte[]> classes;

        ByteArrayLoader(final ClassLoader parent, final Map<String, byte[]> classes) {
            super(parent);
            this.classes = classes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final byte[] bytes = classes.get(name.replace('.', '/'));
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }

    private static final class RecordingInstrumentation {
        final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
        final List<List<Class<?>>> retransformBatches = new ArrayList<>();
        final Map<Class<?>, byte[]> lastTransformedBytes = new LinkedHashMap<>();
        Class<?>[] loadedClasses = new Class<?>[0];
        Map<Class<?>, byte[]> rawBytesByClass = Map.of();

        Instrumentation proxy() {
            final InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
                case "isRetransformClassesSupported", "isModifiableClass" -> true;
                case "addTransformer" -> {
                    activeTransformers.add((ClassFileTransformer) args[0]);
                    yield null;
                }
                case "removeTransformer" -> activeTransformers.remove(args[0]);
                case "getAllLoadedClasses" -> loadedClasses;
                case "retransformClasses" -> {
                    final Class<?>[] targets = (Class<?>[]) args[0];
                    retransformBatches.add(List.of(targets));
                    for (final Class<?> target : targets) {
                        byte[] current = rawBytesByClass.get(target);
                        final String internalName = target.getName().replace('.', '/');
                        for (final ClassFileTransformer transformer : List.copyOf(activeTransformers)) {
                            final byte[] transformed = transformer.transform(
                                    target.getModule(),
                                    target.getClassLoader(),
                                    internalName,
                                    target,
                                    target.getProtectionDomain(),
                                    current);
                            if (transformed != null) {
                                current = transformed;
                            }
                        }
                        lastTransformedBytes.put(target, current);
                    }
                    yield null;
                }
                default -> throw new UnsupportedOperationException(method.getName());
            };
            return (Instrumentation) Proxy.newProxyInstance(
                    Instrumentation.class.getClassLoader(), new Class<?>[] {Instrumentation.class}, handler);
        }
    }
}
