package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import kotlin.Pair;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies the batched export artifact writer and its host loop rewrite.
 */
final class ExportDiskWritePatcherTest {

    private static final int EXPECTED_TOTAL_JARS = 21;
    private static final long VERIFY_TIMEOUT_SECONDS = 120L;
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String JAR_SUFFIX = ".jar";
    private static final String VERSION_5305 = "5.3.05";
    private static final String REF_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String REFERENCE_5305_SUBPATH =
            "proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/" + JAR_NAME;
    private static final Set<String> STUB_PREFIXES =
            Set.of("org.jdom.", "org.apache.logging.", "org.apache.commons.", "com.jogamp.");
    private static final String EXPORT_LOOP_CLASS = "com/live2d/cubism/doc/model/exporter/d";
    private static final String HELPER_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/export/ExportDiskWriterSupport";
    private static final String BYTE_SINK_DESC = "(Ljava/io/File;[B)V";
    private static final String MOC_FILE_NAME = "model.moc3";
    private static final String TEXTURE_DIRECTORY = "textures";
    private static final int WIDE_BATCH_FILES = 24;
    private static final int WIDE_PAYLOAD_BYTES = 64 * 1024;
    private static final int NARROW_BATCH_FILES = 3;
    private static final int NARROW_PAYLOAD_BYTES = 32;

    @Test
    void writeFilesKeepsOrderAndContentForWideAndNarrowBatches(@TempDir final Path root) throws IOException {
        final List<Pair<String, byte[]>> wide = artifacts(WIDE_BATCH_FILES, WIDE_PAYLOAD_BYTES);
        final List<String> widePaths = new ArrayList<>();
        ExportDiskWriterSupport.writeFiles(new File(root.toFile(), MOC_FILE_NAME), wide, widePaths);

        assertEquals(wide.size(), widePaths.size(), "Every artifact must report one path");
        for (int index = 0; index < wide.size(); index++) {
            final File expected = new File(root.toFile(), wide.get(index).getFirst());
            assertEquals(expected.getAbsolutePath(), widePaths.get(index), "Path order must follow the pair order");
            assertArrayEquals(
                    wide.get(index).getSecond(),
                    Files.readAllBytes(expected.toPath()),
                    "Artifact content must survive the lane");
        }

        final Path narrowRoot = root.resolve("narrow");
        Files.createDirectories(narrowRoot);
        final List<Pair<String, byte[]>> narrow = artifacts(NARROW_BATCH_FILES, NARROW_PAYLOAD_BYTES);
        final List<String> narrowPaths = new ArrayList<>();
        ExportDiskWriterSupport.writeFiles(new File(narrowRoot.toFile(), MOC_FILE_NAME), narrow, narrowPaths);

        assertEquals(narrow.size(), narrowPaths.size());
        for (int index = 0; index < narrow.size(); index++) {
            assertArrayEquals(
                    narrow.get(index).getSecond(),
                    Files.readAllBytes(Path.of(narrowPaths.get(index))),
                    "Narrow batch content must match");
        }
    }

    @Test
    void repeatedArtifactNamesKeepTheLastPayloadAndReportEveryPath(@TempDir final Path root) throws IOException {
        final List<Pair<String, byte[]>> artifacts = new ArrayList<>();
        artifacts.add(new Pair<>(MOC_FILE_NAME, "stale".getBytes(StandardCharsets.UTF_8)));
        artifacts.add(new Pair<>(MOC_FILE_NAME, "fresh".getBytes(StandardCharsets.UTF_8)));
        final List<String> written = new ArrayList<>();

        ExportDiskWriterSupport.writeFiles(new File(root.toFile(), MOC_FILE_NAME), artifacts, written);

        assertEquals(2, written.size(), "Every pair reports its path");
        assertEquals(
                "fresh",
                Files.readString(Path.of(written.get(1))),
                "The last payload must win so one target is never written twice");
    }

    @Test
    void recordedArtifactsFlushOnceAndPropagateFailures(@TempDir final Path root) throws IOException {
        final File first = new File(root.toFile(), "first.bin");
        final File second = new File(root.toFile(), TEXTURE_DIRECTORY + "/second.bin");
        ExportDiskWriterSupport.enqueue(new Object(), first, new byte[] {1, 2, 3});
        ExportDiskWriterSupport.enqueue(new Object(), second, new byte[] {4, 5, 6});
        ExportDiskWriterSupport.flush();

        assertTrue(first.isFile(), "Flush must write the first artifact");
        assertTrue(second.isFile(), "Flush must create the artifact directory and write");
        ExportDiskWriterSupport.flush();

        final File blockingParent = new File(root.toFile(), "blocked.bin");
        assertTrue(blockingParent.createNewFile(), "Write the file the directory must collide with");
        final File blocked = new File(blockingParent, "artifact.bin");
        ExportDiskWriterSupport.enqueue(new Object(), blocked, new byte[] {7});
        assertThrows(UncheckedIOException.class, ExportDiskWriterSupport::flush, "A blocked write must surface");
        ExportDiskWriterSupport.flush();
    }

    @Test
    void parallelEligibilityFollowsTheThresholdContract() {
        assertFalse(
                ExportDiskWriterSupport.isParallelEligible(1, 64L * 1024L * 1024L), "One artifact is never batched");
        assertFalse(ExportDiskWriterSupport.isParallelEligible(2, 8L), "A tiny payload stays sequential");
        assertTrue(ExportDiskWriterSupport.isParallelEligible(2, 1024L * 1024L), "A large payload is batched");
        assertTrue(ExportDiskWriterSupport.isParallelEligible(WIDE_BATCH_FILES, 1024L * 1024L));
    }

    @Test
    void patchesAll21HostReleasesWithStrictVerifyAllAndIdempotency(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final List<String> manifestLines = new ArrayList<>();
        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final Path jarPath = release.getValue();
            final byte[] raw = readEntry(jarPath, EXPORT_LOOP_CLASS);
            assertNotNull(raw, version + " missing " + EXPORT_LOOP_CLASS);
            assertEquals(1, countByteSinkCalls(raw), version + " host loop must carry exactly one byte sink");

            final byte[] patched = ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, raw);
            assertNotNull(patched, version + " failed to patch " + EXPORT_LOOP_CLASS);
            assertFalse(java.util.Arrays.equals(raw, patched), version + " returned identical bytes");
            assertEquals(0, countByteSinkCalls(patched), version + " byte sink call survived the patch");
            assertEquals(1, countHelperCalls(patched, "enqueue"), version + " expected one batched enqueue");
            assertEquals(1, countHelperCalls(patched, "flush"), version + " expected one batch flush");
            assertNull(ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, patched), version + " patch was not idempotent");

            final Path outFile = tempDir.resolve(version).resolve(EXPORT_LOOP_CLASS + CLASS_SUFFIX);
            Files.createDirectories(outFile.getParent());
            Files.write(outFile, patched);
            manifestLines.add(String.join(
                    "\t", version, jarPath.toString(), outFile.getParent().toString(), EXPORT_LOOP_CLASS));
        }

        final Path manifest = tempDir.resolve("manifest.tsv");
        Files.write(manifest, manifestLines);
        runStrictVerifySubprocess(manifest, manifestLines.size());
    }

    @Test
    void patchIgnoresClassesItCannotMatch() {
        assertNull(ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, null));
        assertNull(ExportDiskWritePatcher.patch("com/live2d/util/w", buildExporterLoopStub()), "Foreign owner");
        assertNull(
                ExportDiskWritePatcher.patch(EXPORT_LOOP_CLASS, buildExporterLoopStub()),
                "A loop without a byte sink and its exit label must stay untouched");
    }

    private static byte[] buildExporterLoopStub() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, EXPORT_LOOP_CLASS, null, "java/lang/Object", null);
        final MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC, "a", "(Lcom/live2d/util/a/a;)V", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static List<Pair<String, byte[]>> artifacts(final int count, final int payloadBytes) {
        final List<Pair<String, byte[]>> artifacts = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final byte[] payload = new byte[payloadBytes];
            for (int offset = 0; offset < payloadBytes; offset++) {
                payload[offset] = (byte) (index * 31 + offset);
            }
            artifacts.add(new Pair<>(artifactName(index), payload));
        }
        return artifacts;
    }

    private static String artifactName(final int index) {
        return index % 2 == 0 ? "artifact-" + index + ".moc3" : TEXTURE_DIRECTORY + "/artifact-" + index + ".png";
    }

    private static int countByteSinkCalls(final byte[] classBytes) {
        final int[] found = new int[1];
        new ClassReader(classBytes)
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
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (opcode == Opcodes.INVOKEVIRTUAL
                                                && "a".equals(mName)
                                                && BYTE_SINK_DESC.equals(mDesc)) {
                                            found[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static int countHelperCalls(final byte[] classBytes, final String helperMethod) {
        final int[] found = new int[1];
        new ClassReader(classBytes)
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
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && HELPER_INTERNAL.equals(owner)
                                                && helperMethod.equals(mName)) {
                                            found[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static byte[] readEntry(final Path jarPath, final String internalName) throws IOException {
        try (JarFile jarFile = new JarFile(jarPath.toFile(), false)) {
            final JarEntry entry = jarFile.getJarEntry(internalName + CLASS_SUFFIX);
            if (entry == null) {
                return null;
            }
            try (InputStream in = jarFile.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static Map<String, Path> discoverAll21ReleaseJars() throws IOException {
        final Map<String, Path> result = new LinkedHashMap<>();
        final Path root = resolveArtifactsRoot();
        if (Files.isDirectory(root)) {
            try (var dirs = Files.list(root)) {
                dirs.filter(Files::isDirectory)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                        .forEach(dir -> {
                            final Path jar = dir.resolve(JAR_NAME);
                            if (Files.isRegularFile(jar)) {
                                result.put(dir.getFileName().toString(), jar);
                            }
                        });
            }
        }
        if (!result.containsKey(VERSION_5305)) {
            final Path ref5305 = resolve5305Jar();
            if (Files.isRegularFile(ref5305)) {
                result.put(VERSION_5305, ref5305);
            }
        }
        return result;
    }

    private static Path resolveArtifactsRoot() {
        final String prop = System.getProperty(REF_PROPERTY);
        if (prop != null && !prop.isBlank()) {
            return Path.of(prop);
        }
        final String env = System.getenv(REF_ENV);
        if (env != null && !env.isBlank()) {
            return Path.of(env);
        }
        return Path.of(System.getProperty("user.home"), ARTIFACTS_DIR_NAME);
    }

    private static Path resolve5305Jar() {
        return Path.of(
                System.getProperty("user.home"),
                ".local",
                "share",
                "cubism-reference",
                VERSION_5305,
                REFERENCE_5305_SUBPATH);
    }

    private static void runStrictVerifySubprocess(final Path manifestList, final int expectedVerifiedCount)
            throws Exception {
        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final String classpath = System.getProperty("java.class.path");
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        classpath,
                        ChildVerifier.class.getName(),
                        manifestList.toString(),
                        Integer.toString(expectedVerifiedCount))
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Verifier subprocess timed out");
        assertEquals(0, process.exitValue(), "Bytecode verification failed:\n" + output);
    }

    /** Loads every patched exporter loop under {@code -Xverify:all} inside an isolated loader. */
    public static final class ChildVerifier {
        private ChildVerifier() {}

        /**
         * Verifies all manifest entries using strict JVM bytecode verification.
         *
         * @param args manifest path and expected verified class count
         * @throws Exception if any patched class fails verification or count mismatches
         */
        public static void main(final String[] args) throws Exception {
            final List<String> lines = Files.readAllLines(Path.of(args[0]));
            final int expectedCount = Integer.parseInt(args[1]);
            String currentVersion = null;
            PatchedHostLoader currentLoader = null;
            int verifiedCount = 0;
            try {
                for (final String line : lines) {
                    if (line.isBlank()) {
                        continue;
                    }
                    final String[] parts = line.split("\t");
                    final String version = parts[0];
                    final Path jarPath = Path.of(parts[1]);
                    final Path patchRoot = Path.of(parts[2]);
                    final String internalName = parts[3];
                    if (!version.equals(currentVersion)) {
                        if (currentLoader != null) {
                            currentLoader.close();
                        }
                        currentVersion = version;
                        currentLoader = new PatchedHostLoader(jarPath, patchRoot, ChildVerifier.class.getClassLoader());
                    }
                    final Class<?> defined = Class.forName(internalName.replace('/', '.'), false, currentLoader);
                    defined.getDeclaredMethods();
                    verifiedCount++;
                }
            } finally {
                if (currentLoader != null) {
                    currentLoader.close();
                }
            }
            if (verifiedCount != expectedCount) {
                throw new IllegalStateException(
                        "Expected " + expectedCount + " verified classes, got " + verifiedCount);
            }
        }
    }

    private static final class PatchedHostLoader extends URLClassLoader {
        private final JarFile hostJar;
        private final Path patchRoot;
        private final ClassLoader hostParent;

        PatchedHostLoader(final Path jarPath, final Path patchRoot, final ClassLoader hostParent) throws IOException {
            super(siblingUrls(jarPath), ClassLoader.getPlatformClassLoader());
            this.hostJar = new JarFile(jarPath.toFile(), false);
            this.patchRoot = patchRoot;
            this.hostParent = hostParent;
        }

        private static URL[] siblingUrls(final Path jarPath) throws IOException {
            final List<URL> urls = new ArrayList<>();
            try (var files = Files.walk(jarPath.getParent(), 2)) {
                for (final Path file : files.toList()) {
                    if (Files.isRegularFile(file) && file.toString().endsWith(JAR_SUFFIX) && !file.equals(jarPath)) {
                        urls.add(file.toUri().toURL());
                    }
                }
            }
            return urls.toArray(URL[]::new);
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final Path patchedFile = patchRoot.resolve(internal + CLASS_SUFFIX);
            if (Files.isRegularFile(patchedFile)) {
                try {
                    final byte[] bytes = Files.readAllBytes(patchedFile);
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            final JarEntry hostEntry = hostJar.getJarEntry(internal + CLASS_SUFFIX);
            if (hostEntry != null) {
                try (InputStream in = hostJar.getInputStream(hostEntry)) {
                    final byte[] bytes = in.readAllBytes();
                    return defineClass(name, bytes, 0, bytes.length);
                } catch (IOException failure) {
                    throw new ClassNotFoundException(name, failure);
                }
            }
            try {
                return super.findClass(name);
            } catch (ClassNotFoundException ignored) {
                try {
                    return hostParent.loadClass(name);
                } catch (ClassNotFoundException absent) {
                    for (final String prefix : STUB_PREFIXES) {
                        if (name.startsWith(prefix)) {
                            final ClassWriter cw = new ClassWriter(0);
                            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internal, null, "java/lang/Object", null);
                            cw.visitEnd();
                            final byte[] stub = cw.toByteArray();
                            return defineClass(name, stub, 0, stub.length);
                        }
                    }
                    throw absent;
                }
            }
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("dev.turboism.") || name.startsWith("kotlin.")) {
                return hostParent.loadClass(name);
            }
            return super.loadClass(name, resolve);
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
