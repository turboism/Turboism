package dev.turboism.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.SliceDescriptor;
import dev.turboism.mapping.verification.StaticSliceResolver21JarBridge;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Reusable 21-JAR static bytecode verification harness for {@link HookContributor}s.
 *
 * <p>Iterates every version in {@link ReviewedHostArtifacts#reviewedCubismVersions()}, opens the
 * reviewed {@code Live2D_Cubism.jar}, binds an isolated {@link ClassLoader} and concrete
 * {@link RecordingInstrumentation}, executes real {@link ClassFileTransformer#transform} passes on
 * raw JAR class bytes, and validates ASM structural bytecode legality without requiring host
 * {@code app/lib} dependencies or polling loops.</p>
 */
final class ReviewedHookContributor21JarHarness {

    private ReviewedHookContributor21JarHarness() {}

    @FunctionalInterface
    interface ReleaseVerifier {
        void verify(ReviewedRelease release) throws Exception;
    }

    /**
     * Resolves {@code TURBOISM_CUBISM_REF_ROOT} (or {@code turboism.cubismRefRoot}) and skips the
     * test via JUnit assumptions when unavailable.
     */
    static Path requireReviewedCubismRefRoot() {
        final String root = System.getProperty(
                "turboism.cubismRefRoot", System.getenv().getOrDefault("TURBOISM_CUBISM_REF_ROOT", ""));
        assumeTrue(!root.isBlank(), "Set TURBOISM_CUBISM_REF_ROOT to verify against real 21-JAR Cubism artifacts");
        final Path refRoot = Path.of(root);
        assertTrue(Files.isDirectory(refRoot), "TURBOISM_CUBISM_REF_ROOT is not a directory: " + refRoot);
        return refRoot;
    }

    /** Resolves the repository root containing {@code compatibility/cubism}. */
    static Path repositoryRoot() {
        final String configured = System.getProperty("turboism.test.repositoryRoot", "");
        if (!configured.isBlank()) {
            final Path path = Path.of(configured).toAbsolutePath().normalize();
            if (Files.isDirectory(path.resolve("compatibility/cubism"))) {
                return path;
            }
        }
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isDirectory(current.resolve("compatibility/cubism"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate repository root containing compatibility/cubism");
    }

    /**
     * Runs {@code verifier} against all 21 reviewed Cubism Editor JARs and asserts every release
     * was visited.
     */
    static void forEachReviewedRelease(final ReleaseVerifier verifier) throws Exception {
        final Path refRoot = requireReviewedCubismRefRoot();
        final Path repoRoot = repositoryRoot();
        final List<String> versions = List.copyOf(ReviewedHostArtifacts.reviewedCubismVersions());
        int verifiedCount = 0;
        for (final String version : versions) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            assertTrue(Files.isRegularFile(jarPath), "Missing reviewed Cubism JAR: " + jarPath);
            try (ReviewedRelease release = ReviewedRelease.open(version, jarPath, repoRoot)) {
                verifier.verify(release);
            }
            verifiedCount++;
        }
        assertEquals(
                versions.size(),
                verifiedCount,
                "Expected all " + versions.size() + " reviewed Cubism releases to be verified");
    }

    /**
     * Runs a real {@link ClassFileTransformer#transform} pass on {@code owner} from
     * {@code release}'s JAR and asserts non-null, modified, ASM-valid rewritten bytecode.
     */
    static byte[] verifyTransform(
            final ReviewedRelease release,
            final String label,
            final String owner,
            final ClassFileTransformer transformer)
            throws Exception {
        Objects.requireNonNull(transformer, label + " transformer");
        final byte[] raw = release.readClassBytes(owner);
        final byte[] woven = transformer.transform(null, release.loader(), owner, null, release.domain(), raw);
        assertNotNull(woven, label + " must rewrite " + owner + " for Cubism " + release.version());
        assertFalse(
                Arrays.equals(raw, woven),
                label + " returned unmodified bytecode for " + owner + " on Cubism " + release.version());
        assertValidAsmBytecode(woven, owner, label + " (" + release.version() + ")");
        return woven;
    }

    /**
     * Verifies structural ASM bytecode legality: full constant pool, frame expansion, method
     * instructions, exception tables, and round-trip serialization via {@link ClassWriter}.
     */
    static void assertValidAsmBytecode(final byte[] classBytes, final String expectedOwner, final String context) {
        final ClassReader reader = new ClassReader(classBytes);
        final ClassWriter roundTrip = new ClassWriter(0);
        final String[] visitedName = {null};
        final int[] methodCount = {0};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, roundTrip) {
                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        visitedName[0] = name;
                        super.visit(version, access, name, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        assertNotNull(name, "Null method name in " + context);
                        assertNotNull(descriptor, "Null method descriptor in " + context);
                        methodCount[0]++;
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                assertTrue(maxStack >= 0, "Negative maxStack on " + name + " in " + context);
                                assertTrue(maxLocals >= 0, "Negative maxLocals on " + name + " in " + context);
                                super.visitMaxs(maxStack, maxLocals);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        assertEquals(expectedOwner, visitedName[0], "Rewritten class internal name mismatch in " + context);
        assertTrue(methodCount[0] > 0, "Rewritten class has no methods in " + context);
        final byte[] reserialized = roundTrip.toByteArray();
        assertTrue(reserialized.length > 0, "Empty round-trip bytecode in " + context);
    }

    /** Isolated per-release handle holding the reviewed JAR, isolated ClassLoader, and resolver helper. */
    static final class ReviewedRelease implements AutoCloseable {

        private final String version;
        private final Path jarPath;
        private final Path repoRoot;
        private final HostArtifactDigest digest;
        private final JarFile jarFile;
        private final URLClassLoader loader;
        private final ProtectionDomain domain;

        private ReviewedRelease(
                final String version,
                final Path jarPath,
                final Path repoRoot,
                final HostArtifactDigest digest,
                final JarFile jarFile,
                final URLClassLoader loader,
                final ProtectionDomain domain) {
            this.version = version;
            this.jarPath = jarPath;
            this.repoRoot = repoRoot;
            this.digest = digest;
            this.jarFile = jarFile;
            this.loader = loader;
            this.domain = domain;
        }

        static ReviewedRelease open(final String version, final Path jarPath, final Path repoRoot) throws IOException {
            final HostArtifactDigest digest = HostArtifactDigest.cached(jarPath);
            final JarFile jarFile = new JarFile(jarPath.toFile());
            final URL jarUrl = jarPath.toUri().toURL();
            final URLClassLoader loader =
                    new ChildFirstHostJarClassLoader(jarUrl, ReviewedRelease.class.getClassLoader());
            final ProtectionDomain domain = new ProtectionDomain(new CodeSource(jarUrl, (Certificate[]) null), null);
            return new ReviewedRelease(version, jarPath, repoRoot, digest, jarFile, loader, domain);
        }

        String version() {
            return version;
        }

        Path jarPath() {
            return jarPath;
        }

        HostArtifactDigest digest() {
            return digest;
        }

        ClassLoader loader() {
            return loader;
        }

        ProtectionDomain domain() {
            return domain;
        }

        byte[] readClassBytes(final String internalName) throws IOException {
            final String entryName = internalName + ".class";
            final JarEntry entry = jarFile.getJarEntry(entryName);
            assertNotNull(entry, "Missing " + entryName + " in reviewed Cubism " + version + " JAR");
            try (InputStream in = jarFile.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }

        boolean hasClassEntry(final String internalName) {
            return jarFile.getJarEntry(internalName + ".class") != null;
        }

        VerifiedMemberResolver sliceResolver(final SliceDescriptor descriptor, final String recordSuffix)
                throws IOException {
            Objects.requireNonNull(descriptor, "descriptor");
            final String fileName = "cubism-" + version + "-" + recordSuffix + ".json";
            final Path generated =
                    repoRoot.resolve("build/generated/verification").resolve(fileName);
            final byte[] recordBytes;
            if (Files.isRegularFile(generated)) {
                recordBytes = Files.readAllBytes(generated);
            } else {
                final String resourcePath = "/META-INF/turboism/verification/" + fileName;
                try (InputStream in = ReviewedHookContributor21JarHarness.class.getResourceAsStream(resourcePath)) {
                    assertNotNull(
                            in,
                            "Missing reviewed slice record " + fileName + " (checked " + generated + " and "
                                    + resourcePath + ") for Cubism " + version);
                    recordBytes = in.readAllBytes();
                }
            }
            return StaticSliceResolver21JarBridge.verifyAndCreate(recordBytes, fileName, jarPath, loader);
        }

        @Override
        public void close() throws IOException {
            try {
                loader.close();
            } finally {
                jarFile.close();
            }
        }
    }

    /**
     * Child-first {@link URLClassLoader} for {@code com.live2d.*} classes so reviewed JAR classes
     * are never shadowed by test stubs on the test classpath while {@code dev.turboism.*} and JDK
     * classes remain resolvable for ASM frame computation.
     */
    private static final class ChildFirstHostJarClassLoader extends URLClassLoader {

        ChildFirstHostJarClassLoader(final URL jarUrl, final ClassLoader parent) {
            super(new URL[] {jarUrl}, parent);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) {
                    return loaded;
                }
                if (name.startsWith("com.live2d.")) {
                    try {
                        loaded = findClass(name);
                        if (resolve) {
                            resolveClass(loaded);
                        }
                        return loaded;
                    } catch (ClassNotFoundException ignored) {
                        // Fall through to parent if not present in the reviewed JAR.
                    }
                }
                return super.loadClass(name, resolve);
            }
        }
    }

    /**
     * Concrete {@link Instrumentation} double capturing registered transformers without
     * {@link java.lang.reflect.Proxy}.
     */
    static final class RecordingInstrumentation implements Instrumentation {

        private final ReviewedRelease release;
        private final List<ClassFileTransformer> activeTransformers = new ArrayList<>();
        private final List<ClassFileTransformer> allRegisteredTransformers = new ArrayList<>();
        private final List<List<Class<?>>> retransformCalls = new ArrayList<>();
        private final List<String> retransformedOwners = new ArrayList<>();

        RecordingInstrumentation() {
            this(null);
        }

        RecordingInstrumentation(final ReviewedRelease release) {
            this.release = release;
        }

        ClassFileTransformer singleTransformer(final String label) {
            assertEquals(
                    1,
                    activeTransformers.size(),
                    label + " expected exactly 1 registered transformer but found " + activeTransformers.size());
            return activeTransformers.get(0);
        }

        ClassFileTransformer latestTransformer(final String label) {
            assertFalse(activeTransformers.isEmpty(), label + " did not register any ClassFileTransformer");
            return activeTransformers.get(activeTransformers.size() - 1);
        }

        List<ClassFileTransformer> activeTransformers() {
            return List.copyOf(activeTransformers);
        }

        List<ClassFileTransformer> allRegisteredTransformers() {
            return List.copyOf(allRegisteredTransformers);
        }

        List<List<Class<?>>> retransformCalls() {
            return List.copyOf(retransformCalls);
        }

        List<String> retransformedOwners() {
            return List.copyOf(retransformedOwners);
        }

        @Override
        public void addTransformer(final ClassFileTransformer transformer, final boolean canRetransform) {
            Objects.requireNonNull(transformer, "transformer");
            activeTransformers.add(transformer);
            allRegisteredTransformers.add(transformer);
        }

        @Override
        public void addTransformer(final ClassFileTransformer transformer) {
            addTransformer(transformer, false);
        }

        @Override
        public boolean removeTransformer(final ClassFileTransformer transformer) {
            return activeTransformers.remove(transformer);
        }

        @Override
        public boolean isRetransformClassesSupported() {
            return true;
        }

        @Override
        public void retransformClasses(final Class<?>... classes) throws UnmodifiableClassException {
            retransformCalls.add(List.of(classes));
            if (release == null) {
                return;
            }
            for (final Class<?> target : classes) {
                final String owner = target.getName().replace('.', '/');
                if (!release.hasClassEntry(owner)) {
                    continue;
                }
                try {
                    byte[] current = release.readClassBytes(owner);
                    for (final ClassFileTransformer transformer : List.copyOf(activeTransformers)) {
                        final byte[] woven =
                                transformer.transform(null, release.loader(), owner, target, release.domain(), current);
                        if (woven != null) {
                            assertFalse(
                                    Arrays.equals(current, woven),
                                    "Retransform returned unmodified bytecode for " + owner + " on "
                                            + release.version());
                            assertValidAsmBytecode(woven, owner, "retransform(" + release.version() + ")");
                            current = woven;
                            retransformedOwners.add(owner);
                        }
                    }
                } catch (final Exception failure) {
                    throw new IllegalStateException(
                            "Failed to retransform " + owner + " on " + release.version(), failure);
                }
            }
        }

        @Override
        public boolean isRedefineClassesSupported() {
            return false;
        }

        @Override
        public void redefineClasses(final ClassDefinition... definitions) {
            throw new UnsupportedOperationException("redefineClasses not used in static verification");
        }

        @Override
        public boolean isModifiableClass(final Class<?> theClass) {
            return true;
        }

        @Override
        public Class<?>[] getAllLoadedClasses() {
            return new Class<?>[0];
        }

        @Override
        public Class<?>[] getInitiatedClasses(final ClassLoader loader) {
            return new Class<?>[0];
        }

        @Override
        public long getObjectSize(final Object objectToSize) {
            return 0L;
        }

        @Override
        public void appendToBootstrapClassLoaderSearch(final JarFile jarfile) {}

        @Override
        public void appendToSystemClassLoaderSearch(final JarFile jarfile) {}

        @Override
        public boolean isNativeMethodPrefixSupported() {
            return false;
        }

        @Override
        public void setNativeMethodPrefix(final ClassFileTransformer transformer, final String prefix) {}

        @Override
        public void redefineModule(
                final Module module,
                final Set<Module> extraReads,
                final Map<String, Set<Module>> extraExports,
                final Map<String, Set<Module>> extraOpens,
                final Set<Class<?>> extraUses,
                final Map<Class<?>, List<Class<?>>> extraProvides) {}

        @Override
        public boolean isModifiableModule(final Module module) {
            return false;
        }
    }
}
