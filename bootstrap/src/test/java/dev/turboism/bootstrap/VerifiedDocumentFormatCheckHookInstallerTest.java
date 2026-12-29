package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.adapter.cubism.archive.DocumentFormatCheckTransformer;
import dev.turboism.adapter.cubism.optimization.startup.StartupSuppressionInstaller.AttachmentMode;
import dev.turboism.bootstrap.contributor.DocumentFormatCheckHookContributor;
import dev.turboism.bootstrap.installer.VerifiedDocumentFormatCheckHookInstaller;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.io.File;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.Permissions;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests {@link VerifiedDocumentFormatCheckHookInstaller},
 * {@link DocumentFormatCheckHookContributor}, live premain install/retransform/close restoration,
 * and static 21-JAR verification across all reviewed Cubism Editor releases (5.0.00–5.3.05).
 */
final class VerifiedDocumentFormatCheckHookInstallerTest {

    @Test
    void installsTransformsRetransformsAndRestoresCleanlyOnClose(@TempDir final Path tempDir) throws Exception {
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final Path fakeArtifact = Files.writeString(tempDir.resolve("Live2D_Cubism.jar"), "synthetic");
        final byte[] rawOwner = generateSyntheticFormatCheckerClass(tempDir.resolve("src1"), profile);

        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final SyntheticHostClassLoader loader =
                new SyntheticHostClassLoader(getClass().getClassLoader(), fakeArtifact, profile.formatCheckOwner(), rawOwner, instrumentation);

        final AtomicInteger binds = new AtomicInteger();
        final AtomicInteger unbinds = new AtomicInteger();

        try (VerifiedDocumentFormatCheckHookInstaller installer = new VerifiedDocumentFormatCheckHookInstaller(
                instrumentation.proxy(),
                AttachmentMode.PREMAIN,
                loader,
                profile,
                fakeArtifact,
                binds::incrementAndGet,
                unbinds::incrementAndGet)) {
            assertEquals(profile.formatCheckOwner(), installer.targetClassName());
            installer.install();
            assertEquals(1, binds.get());
            assertEquals(0, unbinds.get());
            assertEquals(1, instrumentation.activeTransformers.size());

            final Class<?> loaded = loader.loadClass(profile.formatCheckOwner().replace('/', '.'));
            assertEquals(DocumentFormatCheckTransformer.Outcome.TARGET_TRANSFORMED, installer.transformOutcome());

            final Object instance = loaded.getDeclaredConstructor().newInstance();
            final Method isProject =
                    loaded.getDeclaredMethod(profile.formatCheckProjectMethod(), File.class, boolean.class);
            final Method isModel =
                    loaded.getDeclaredMethod(profile.formatCheckModelMethod(), File.class, boolean.class);
            final Method isAnim =
                    loaded.getDeclaredMethod(profile.formatCheckAnimationMethod(), File.class, boolean.class);

            assertTrue((boolean) isProject.invoke(instance, new File("hero.tcmo3"), false));
            assertTrue((boolean) isProject.invoke(instance, new File("walk.tcan3"), false));
            assertTrue((boolean) isModel.invoke(instance, new File("hero.tcmo3"), false));
            assertFalse((boolean) isModel.invoke(instance, new File("walk.tcan3"), false));
            assertTrue((boolean) isAnim.invoke(instance, new File("walk.tcan3"), false));
            assertFalse((boolean) isAnim.invoke(instance, new File("hero.tcmo3"), false));
            assertFalse((boolean) isProject.invoke(instance, new File("plain.txt"), false));
        }

        assertEquals(1, unbinds.get());
        assertTrue(instrumentation.activeTransformers.isEmpty());
    }

    @Test
    void retransformsAlreadyLoadedOwnerAndRestoresOriginalBytecodeOnClose(@TempDir final Path tempDir) throws Exception {
        final DocumentArchiveHostProfile profile =
                DocumentArchiveHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final Path fakeArtifact = Files.writeString(tempDir.resolve("Live2D_Cubism.jar"), "synthetic");
        final byte[] rawOwner = generateSyntheticFormatCheckerClass(tempDir.resolve("src2"), profile);

        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final SyntheticHostClassLoader loader =
                new SyntheticHostClassLoader(getClass().getClassLoader(), fakeArtifact, profile.formatCheckOwner(), rawOwner, null);
        final Class<?> preloaded = loader.loadClass(profile.formatCheckOwner().replace('/', '.'));

        instrumentation.loadedClasses = new Class<?>[] {preloaded};
        instrumentation.rawBytesByClass = Map.of(preloaded, rawOwner);
        instrumentation.protectionDomainsByClass = Map.of(preloaded, preloaded.getProtectionDomain());

        final VerifiedDocumentFormatCheckHookInstaller installer = new VerifiedDocumentFormatCheckHookInstaller(
                instrumentation.proxy(),
                AttachmentMode.PREMAIN,
                loader,
                profile,
                fakeArtifact,
                () -> {},
                () -> {});
        installer.install();

        assertEquals(1, instrumentation.activeTransformers.size());
        assertEquals(1, instrumentation.retransformBatches.size());
        assertEquals(List.of(preloaded), instrumentation.retransformBatches.get(0));
        final byte[] woven = instrumentation.lastTransformedBytes.get(preloaded);
        assertNotNull(woven);
        assertFalse(Arrays.equals(rawOwner, woven));
        assertEquals(DocumentFormatCheckTransformer.Outcome.TARGET_TRANSFORMED, installer.transformOutcome());

        installer.close();

        assertTrue(instrumentation.activeTransformers.isEmpty());
        assertEquals(2, instrumentation.retransformBatches.size());
        assertTrue(Arrays.equals(rawOwner, instrumentation.lastTransformedBytes.get(preloaded)));
    }

    @Test
    void contributorMetadataAndPremainAdmissionEnforced() {
        final DocumentFormatCheckHookContributor contributor = new DocumentFormatCheckHookContributor();
        assertEquals("TURBOISM_DOCUMENT_FORMAT_CHECK_HOOK", contributor.id());
        assertEquals(HookContributor.Phase.RUNTIME_STARTED, contributor.phase());
        assertTrue(contributor.closesOnProcessExit());
        assertTrue(contributor.requiredInSafeMode());

        final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
        final HookEnvironment admittedPremain = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .attachmentMode(AttachmentMode.PREMAIN)
                .profile("5.3.05")
                .fullRuntimeAdmission(true)
                .build();
        assertTrue(contributor.admitted(admittedPremain));

        final HookEnvironment rejectedAgentmain = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .attachmentMode(AttachmentMode.AGENTMAIN)
                .fullRuntimeAdmission(true)
                .build();
        assertFalse(contributor.admitted(rejectedAgentmain));
        assertThrows(IllegalStateException.class, () -> contributor.install(rejectedAgentmain));

        final HookEnvironment rejectedUnadmitted = HookEnvironment.builder()
                .instrumentation(instrumentation.proxy())
                .attachmentMode(AttachmentMode.PREMAIN)
                .fullRuntimeAdmission(false)
                .build();
        assertFalse(contributor.admitted(rejectedUnadmitted));
    }

    @Test
    void staticVerificationConfirmsFormatCheckWeavingAcrossAll21ReviewedReleases() throws Exception {
        final Path refRoot = ReviewedCubismArtifactTestPaths.root();
        Assumptions.assumeTrue(
                Files.isDirectory(refRoot), () -> "Cubism reference root not present: " + refRoot);

        final List<HostArtifactDigest> artifacts = ReviewedHostArtifacts.all();
        assertEquals(21, artifacts.size(), "Expected all 21 reviewed Cubism Editor JARs");

        for (final HostArtifactDigest artifact : artifacts) {
            final String version = ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final Path jarPath = ReviewedCubismArtifactTestPaths.jar(refRoot, version);
            Assumptions.assumeTrue(jarPath != null, () -> "Missing jar for " + version + " under " + refRoot);
            final DocumentArchiveHostProfile profile = DocumentArchiveHostProfile.forReviewedVersion(version)
                    .orElseThrow(() -> new AssertionError("Missing profile for " + version));
            final byte[] rawOwner = readClassBytes(jarPath, profile.formatCheckOwner(), version);
            final ProtectionDomain domain = protectionDomainFor(jarPath);

            final RecordingInstrumentation instrumentation = new RecordingInstrumentation();
            final ClassLoader hostLoader = getClass().getClassLoader();
            try (VerifiedDocumentFormatCheckHookInstaller installer = new VerifiedDocumentFormatCheckHookInstaller(
                    instrumentation.proxy(),
                    AttachmentMode.PREMAIN,
                    hostLoader,
                    profile,
                    jarPath.toAbsolutePath().normalize(),
                    () -> {},
                    () -> {})) {
                installer.install();
                assertEquals(1, instrumentation.activeTransformers.size(), version);
                final ClassFileTransformer transformer = instrumentation.activeTransformers.get(0);
                final byte[] woven = transformer.transform(
                        null, hostLoader, profile.formatCheckOwner(), null, domain, rawOwner);
                assertNotNull(woven, version + " expected woven formatCheckOwner bytecode");
                assertFalse(Arrays.equals(rawOwner, woven), version + " woven bytecode must differ from raw");
                assertEquals(
                        DocumentFormatCheckTransformer.Outcome.TARGET_TRANSFORMED,
                        installer.transformOutcome(),
                        version);

                // Wrong ProtectionDomain artifact must fail closed.
                final ProtectionDomain wrongDomain = protectionDomainFor(jarPath.getParent().resolve("wrong.jar"));
                assertNull(
                        transformer.transform(
                                null, hostLoader, profile.formatCheckOwner(), null, wrongDomain, rawOwner),
                        version + " wrong artifact must be rejected");
            }
            assertTrue(instrumentation.activeTransformers.isEmpty(), version);
        }
    }

    private static byte[] readClassBytes(final Path jarPath, final String internalName, final String version)
            throws Exception {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            final JarEntry entry = jar.getJarEntry(internalName + ".class");
            assertNotNull(entry, version + " missing " + internalName);
            try (InputStream in = jar.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static ProtectionDomain protectionDomainFor(final Path artifact) throws Exception {
        final CodeSource source =
                new CodeSource(artifact.toAbsolutePath().normalize().toUri().toURL(), (Certificate[]) null);
        return new ProtectionDomain(source, new Permissions());
    }

    private static byte[] generateSyntheticFormatCheckerClass(
            final Path workDir, final DocumentArchiveHostProfile profile) throws Exception {
        final String owner = profile.formatCheckOwner();
        final int lastSlash = owner.lastIndexOf('/');
        final String pkg = owner.substring(0, lastSlash).replace('/', '.');
        final String simpleName = owner.substring(lastSlash + 1);
        final Path srcFile = workDir.resolve(owner + ".java");
        Files.createDirectories(srcFile.getParent());
        final String source = "package " + pkg + ";\n"
                + "import java.io.File;\n"
                + "public class " + simpleName + " {\n"
                + "    public final boolean " + profile.formatCheckProjectMethod()
                + "(File f, boolean b) { return false; }\n"
                + "    public final boolean " + profile.formatCheckModelMethod()
                + "(File f, boolean b) { return false; }\n"
                + "    public final boolean " + profile.formatCheckAnimationMethod()
                + "(File f, boolean b) { return false; }\n"
                + "}\n";
        Files.writeString(srcFile, source, StandardCharsets.UTF_8);
        final Path outDir = workDir.resolve("out");
        Files.createDirectories(outDir);
        final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "JDK JavaCompiler required");
        final int rc = compiler.run(null, null, null, "-d", outDir.toString(), srcFile.toString());
        assertEquals(0, rc, "Synthetic format checker compilation failed");
        return Files.readAllBytes(outDir.resolve(owner + ".class"));
    }

    private static final class SyntheticHostClassLoader extends ClassLoader {
        private final Path artifact;
        private final String targetInternalName;
        private final byte[] rawBytes;
        private final RecordingInstrumentation instrumentation;

        SyntheticHostClassLoader(
                final ClassLoader parent,
                final Path artifact,
                final String targetInternalName,
                final byte[] rawBytes,
                final RecordingInstrumentation instrumentation) {
            super(parent);
            this.artifact = artifact.toAbsolutePath().normalize();
            this.targetInternalName = targetInternalName;
            this.rawBytes = rawBytes;
            this.instrumentation = instrumentation;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            if (!targetInternalName.equals(internal)) {
                throw new ClassNotFoundException(name);
            }
            try {
                final ProtectionDomain domain = protectionDomainFor(artifact);
                byte[] bytes = rawBytes;
                if (instrumentation != null) {
                    for (final ClassFileTransformer transformer : List.copyOf(instrumentation.activeTransformers)) {
                        final byte[] transformed =
                                transformer.transform(null, this, internal, null, domain, bytes);
                        if (transformed != null) {
                            bytes = transformed;
                        }
                    }
                }
                return defineClass(name, bytes, 0, bytes.length, domain);
            } catch (Exception ex) {
                throw new ClassNotFoundException(name, ex);
            }
        }
    }

    private static final class RecordingInstrumentation implements InvocationHandler {
        final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
        final List<List<Class<?>>> retransformBatches = new ArrayList<>();
        final Map<Class<?>, byte[]> lastTransformedBytes = new LinkedHashMap<>();
        Class<?>[] loadedClasses = new Class<?>[0];
        Map<Class<?>, byte[]> rawBytesByClass = Map.of();
        Map<Class<?>, ProtectionDomain> protectionDomainsByClass = Map.of();

        Instrumentation proxy() {
            return (Instrumentation) Proxy.newProxyInstance(
                    Instrumentation.class.getClassLoader(), new Class<?>[] {Instrumentation.class}, this);
        }

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) throws Throwable {
            return switch (method.getName()) {
                case "addTransformer" -> {
                    activeTransformers.add((ClassFileTransformer) args[0]);
                    yield null;
                }
                case "removeTransformer" -> activeTransformers.remove(args[0]);
                case "isRetransformClassesSupported" -> true;
                case "isModifiableClass" -> true;
                case "getAllLoadedClasses" -> loadedClasses.clone();
                case "retransformClasses" -> {
                    final Class<?>[] targets = (Class<?>[]) args[0];
                    retransformBatches.add(List.of(targets));
                    for (final Class<?> target : targets) {
                        byte[] current = rawBytesByClass.get(target);
                        final ProtectionDomain domain =
                                protectionDomainsByClass.getOrDefault(target, target.getProtectionDomain());
                        for (final ClassFileTransformer transformer : List.copyOf(activeTransformers)) {
                            final byte[] next = transformer.transform(
                                    target.getModule(),
                                    target.getClassLoader(),
                                    target.getName().replace('.', '/'),
                                    target,
                                    domain,
                                    current);
                            if (next != null) {
                                current = next;
                            }
                        }
                        lastTransformedBytes.put(target, current);
                    }
                    yield null;
                }
                default -> throw new UnsupportedOperationException(method.getName());
            };
        }
    }
}
