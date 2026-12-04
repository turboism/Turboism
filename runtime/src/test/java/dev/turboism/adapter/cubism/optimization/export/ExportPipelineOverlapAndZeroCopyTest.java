package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Verifies the zero-copy PNG handoff and the speculative clean-atlas pre-start of runtime export.
 *
 * <p>Covers the two bytecode rewrites on every reviewed Cubism release plus the page handoff and the
 * speculative-page acceptance rules that decide whether prepared work may replace a page render.</p>
 */
final class ExportPipelineOverlapAndZeroCopyTest {

    private static final int EXPECTED_TOTAL_JARS = 21;
    private static final long VERIFY_TIMEOUT_SECONDS = 120L;
    private static final String JAR_NAME = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";
    private static final String VERSION_5305 = "5.3.05";
    private static final String REF_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_ENV = "TURBOISM_CUBISM_REF";
    private static final String ARTIFACTS_DIR_NAME = "cubism-host-artifacts";
    private static final String REFERENCE_5305_SUBPATH =
            "proton/pfx/drive_c/Program Files/Live2D Cubism 5.3/app/lib/" + JAR_NAME;
    private static final String PAGE_LOOP_CLASS = "com/live2d/cubism/doc/model/exporter/b$a";
    private static final String MODEL_EXPORTER_CLASS = "com/live2d/cubism/doc/model/exporter/b";
    private static final String HELPER_INTERNAL = Type.getInternalName(FastPngExporter.class);
    private static final String PAGE_PNG_METHOD = "writeExportPagePng";
    private static final String FINISH_BYTES_METHOD = "finishPngByteArray";
    private static final String ENTER_METHOD = "enterAndPrepare";
    private static final String PRESTART_METHOD = "prestartFromSourceModel";
    private static final String WRITE_PNG_METHOD = "writeImageAsPng";
    private static final String TO_BYTE_ARRAY_METHOD = "toByteArray";
    private static final String TO_MOC_SETTING_METHOD = "toMocSetting";
    private static final String WRITABLE_IMAGE_INTERNAL = "com/live2d/graphics/CWritableImage";
    private static final String BYTE_ARRAY_STREAM_INTERNAL = "java/io/ByteArrayOutputStream";
    private static final String CHILD_VERIFIER_CLASS =
            "dev.turboism.adapter.cubism.optimization.export.RuntimeExportRealHostPatchVerificationTest"
                    + "$ChildVerifier";
    private static final int PAGE_IMAGE_SIDE = 4;
    private static final int OPAQUE_WHITE = 0xFFFFFFFF;
    private static final int OPAQUE_GREEN = 0xFF00FF00;

    @Test
    void pageLoopPatchReplacesBothHandoffCallSitesOnAll21Releases(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final List<String> manifestLines = new ArrayList<>();
        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final byte[] raw = readClass(release.getValue(), PAGE_LOOP_CLASS);
            final byte[] patched = PngExportPatcher.patch(raw);

            assertNotNull(patched, version + " did not patch exporter/b$a");
            assertNull(PngExportPatcher.patch(patched), version + " exporter/b$a patch is not idempotent");

            final PageLoopCalls calls = scanPageLoop(patched);
            assertEquals(0, calls.rawPageWrites, version + " kept the stream page write: " + calls);
            assertEquals(0, calls.rawPageHandoffs, version + " kept the stream byte copy: " + calls);
            assertTrue(calls.pageWrites > 0, version + " lost the prepared page handoff: " + calls);
            assertEquals(calls.pageWrites, calls.pageHandoffs, version + " mismatched page handoff sites: " + calls);
            assertEquals(1, calls.enterCalls, version + " unexpected enterAndPrepare count: " + calls);
            assertEquals(2, calls.exitCalls, version + " exit must cover the return and throw paths: " + calls);

            writePatchedClass(tempDir, version, PAGE_LOOP_CLASS, patched);
            manifestLines.add(manifestLine(version, release.getValue(), tempDir, PAGE_LOOP_CLASS));
        }

        assertStrictlyVerifiable(tempDir.resolve("page-loop-manifest.tsv"), manifestLines);
    }

    @Test
    void modelExporterPatchStartsSpeculativePageWorkOnAll21Releases(@TempDir final Path tempDir) throws Exception {
        final Map<String, Path> releaseJars = discoverAll21ReleaseJars();
        Assumptions.assumeTrue(
                releaseJars.size() == EXPECTED_TOTAL_JARS,
                "Expected 21 local Cubism host JARs, found " + releaseJars.size());

        final List<String> manifestLines = new ArrayList<>();
        for (final Map.Entry<String, Path> release : releaseJars.entrySet()) {
            final String version = release.getKey();
            final byte[] raw = readClass(release.getValue(), MODEL_EXPORTER_CLASS);
            final byte[] patched = PngExportPatcher.patchModelExporter(raw);

            assertNotNull(patched, version + " did not patch exporter/b");
            assertNull(PngExportPatcher.patchModelExporter(patched), version + " exporter/b patch is not idempotent");

            final ModelEntryCalls calls = scanModelExporter(patched);
            assertEquals(1, calls.prestartCalls, version + " unexpected prestart count: " + calls);
            assertTrue(calls.prestartBeforeMoc, version + " prestart runs after the MOC3 build started: " + calls);

            writePatchedClass(tempDir, version, MODEL_EXPORTER_CLASS, patched);
            manifestLines.add(manifestLine(version, release.getValue(), tempDir, MODEL_EXPORTER_CLASS));
        }

        assertStrictlyVerifiable(tempDir.resolve("model-exporter-manifest.tsv"), manifestLines);
    }

    @Test
    void preparedPageReachesExportAsPageArrayWithoutStreamCopy() throws Exception {
        final byte[] firstPage = pageBytes("first-page");
        final byte[] secondPage = pageBytes("second-page");
        installPreparedPages(firstPage, secondPage);
        try {
            assertTrue(FastPngExporter.isCurrentPagePrepared());

            final ByteArrayOutputStream firstStream = new ByteArrayOutputStream();
            FastPngExporter.writeExportPagePng(null, firstStream);
            assertArrayEquals(firstPage, FastPngExporter.finishPngByteArray(firstStream));
            assertEquals(0, firstStream.size(), "prepared page entered the export stream");

            final ByteArrayOutputStream secondStream = new ByteArrayOutputStream();
            FastPngExporter.writeExportPagePng(null, secondStream);
            assertArrayEquals(secondPage, FastPngExporter.finishPngByteArray(secondStream));
            assertEquals(0, secondStream.size(), "prepared page entered the export stream");
            assertFalse(FastPngExporter.isCurrentPagePrepared());

            final ByteArrayOutputStream fallbackStream = new ByteArrayOutputStream();
            fallbackStream.write(pageBytes("host-encoded"));
            assertArrayEquals(pageBytes("host-encoded"), FastPngExporter.finishPngByteArray(fallbackStream));
        } finally {
            FastPngExporter.exit();
        }
        assertFalse(FastPngExporter.isCurrentPagePrepared(), "exit retained prepared page state");
    }

    @Test
    void speculativePagesAreAcceptedOnlyForIdenticalImagesAndSettings() {
        final BufferedImage first = solidPage(OPAQUE_WHITE);
        final BufferedImage second = solidPage(OPAQUE_GREEN);
        final byte[][] rendered = {pageBytes("speculative-first"), pageBytes("speculative-second")};
        final FastPngExporter.SpeculativeBatch batch = new FastPngExporter.SpeculativeBatch(
                new BufferedImage[] {first, second}, 2, true, completedPages(rendered));

        assertTrue(batch.matches(new BufferedImage[] {first, second}, 2, true));
        assertFalse(batch.matches(new BufferedImage[] {first, second}, 1, true), "scale change was accepted");
        assertFalse(batch.matches(new BufferedImage[] {first, second}, 2, false), "edge change was accepted");
        assertFalse(
                batch.matches(new BufferedImage[] {first, solidPage(OPAQUE_WHITE)}, 2, true),
                "equal pixels with a different image instance were accepted");
        assertFalse(batch.matches(new BufferedImage[] {first}, 2, true), "page count change was accepted");

        assertArrayEquals(rendered[1], batch.tryJoin()[1]);

        final CompletableFuture<byte[]> failedPage = new CompletableFuture<>();
        failedPage.completeExceptionally(new IllegalStateException("speculative page failed"));
        final FastPngExporter.SpeculativeBatch failing = new FastPngExporter.SpeculativeBatch(
                new BufferedImage[] {first, second},
                2,
                true,
                List.of(CompletableFuture.completedFuture(rendered[0]), failedPage));
        assertNull(failing.tryJoin(), "failed speculative page must fall back to an inline render");
    }

    @Test
    void speculativeStartStaysInertForUnresolvableHostShapes() {
        assertDoesNotThrow(() -> FastPngExporter.prestartFromSourceModel(null, null));
        assertDoesNotThrow(() -> FastPngExporter.prestartFromSourceModel(new Object(), new Object()));
        assertDoesNotThrow(() -> FastPngExporter.enterAndPrepare(null, 2, true));
        assertDoesNotThrow(FastPngExporter::exit);
        assertFalse(FastPngExporter.isCurrentPagePrepared());
    }

    private static void installPreparedPages(final byte[]... pages) throws Exception {
        final Constructor<FastPngExporter.PreparedBatch> constructor =
                FastPngExporter.PreparedBatch.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        final FastPngExporter.PreparedBatch batch = constructor.newInstance();
        batch.pages = pages;
        activeBatch().set(batch);
    }

    @SuppressWarnings("unchecked")
    private static ThreadLocal<FastPngExporter.PreparedBatch> activeBatch() throws Exception {
        final Field field = FastPngExporter.class.getDeclaredField("ACTIVE_BATCH");
        field.setAccessible(true);
        return (ThreadLocal<FastPngExporter.PreparedBatch>) field.get(null);
    }

    private static List<Future<byte[]>> completedPages(final byte[][] pages) {
        final List<Future<byte[]>> futures = new ArrayList<>(pages.length);
        for (final byte[] page : pages) {
            futures.add(CompletableFuture.completedFuture(page));
        }
        return futures;
    }

    private static BufferedImage solidPage(final int argb) {
        final BufferedImage page = new BufferedImage(PAGE_IMAGE_SIDE, PAGE_IMAGE_SIDE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < PAGE_IMAGE_SIDE; y++) {
            for (int x = 0; x < PAGE_IMAGE_SIDE; x++) {
                page.setRGB(x, y, argb);
            }
        }
        return page;
    }

    private static byte[] pageBytes(final String label) {
        return ("png-payload-" + label).getBytes(StandardCharsets.UTF_8);
    }

    private static PageLoopCalls scanPageLoop(final byte[] classBytes) {
        final PageLoopCalls calls = new PageLoopCalls();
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
                                if (!desc.endsWith(")Ljava/util/List;") || !desc.contains("CModelSource;")) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        if (HELPER_INTERNAL.equals(owner)) {
                                            if (ENTER_METHOD.equals(mName)) {
                                                calls.enterCalls++;
                                            } else if ("exit".equals(mName)) {
                                                calls.exitCalls++;
                                            } else if (PAGE_PNG_METHOD.equals(mName)) {
                                                calls.pageWrites++;
                                            } else if (FINISH_BYTES_METHOD.equals(mName)) {
                                                calls.pageHandoffs++;
                                            }
                                            return;
                                        }
                                        if (WRITABLE_IMAGE_INTERNAL.equals(owner) && WRITE_PNG_METHOD.equals(mName)) {
                                            calls.rawPageWrites++;
                                        }
                                        if (BYTE_ARRAY_STREAM_INTERNAL.equals(owner)
                                                && TO_BYTE_ARRAY_METHOD.equals(mName)) {
                                            calls.rawPageHandoffs++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES);
        return calls;
    }

    private static ModelEntryCalls scanModelExporter(final byte[] classBytes) {
        final ModelEntryCalls calls = new ModelEntryCalls();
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
                                if (!desc.startsWith("(Lcom/live2d/cubism/doc/model/CModelSource;")) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private int index;

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean itf) {
                                        index++;
                                        if (HELPER_INTERNAL.equals(owner) && PRESTART_METHOD.equals(mName)) {
                                            calls.prestartCalls++;
                                            calls.prestartIndex = index;
                                        }
                                        if (TO_MOC_SETTING_METHOD.equals(mName)) {
                                            calls.mocSettingIndex = index;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_FRAMES);
        calls.prestartBeforeMoc = calls.prestartIndex >= 0 && calls.mocSettingIndex > calls.prestartIndex;
        return calls;
    }

    private static String manifestLine(
            final String version, final Path jarPath, final Path patchRoot, final String internalName) {
        return String.join("\t", version, jarPath.toString(), patchRoot.toString(), internalName);
    }

    private static void writePatchedClass(
            final Path patchRoot, final String version, final String internalName, final byte[] classBytes)
            throws IOException {
        final Path outFile = patchRoot.resolve(version).resolve(internalName + CLASS_SUFFIX);
        Files.createDirectories(outFile.getParent());
        Files.write(outFile, classBytes);
    }

    private static void assertStrictlyVerifiable(final Path manifest, final List<String> manifestLines)
            throws Exception {
        Files.write(manifest, manifestLines);
        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        System.getProperty("java.class.path"),
                        CHILD_VERIFIER_CLASS,
                        manifest.toString(),
                        Integer.toString(manifestLines.size()))
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Verifier subprocess timed out");
        assertEquals(0, process.exitValue(), "Bytecode verification failed:\n" + output);
    }

    private static byte[] readClass(final Path jarPath, final String internalName) throws IOException {
        try (JarFile jarFile = new JarFile(jarPath.toFile(), false)) {
            final var entry = jarFile.getJarEntry(internalName + CLASS_SUFFIX);
            assertNotNull(entry, jarPath + " is missing " + internalName);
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
            final Path reference = resolve5305Jar();
            if (Files.isRegularFile(reference)) {
                result.put(VERSION_5305, reference);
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

    private static final class PageLoopCalls {
        private int pageWrites;
        private int pageHandoffs;
        private int enterCalls;
        private int exitCalls;
        private int rawPageWrites;
        private int rawPageHandoffs;

        @Override
        public String toString() {
            return "pageWrites=" + pageWrites
                    + ", pageHandoffs=" + pageHandoffs
                    + ", enter=" + enterCalls
                    + ", exit=" + exitCalls
                    + ", rawWrites=" + rawPageWrites
                    + ", rawHandoffs=" + rawPageHandoffs;
        }
    }

    private static final class ModelEntryCalls {
        private int prestartCalls;
        private int prestartIndex = -1;
        private int mocSettingIndex = -1;
        private boolean prestartBeforeMoc;

        @Override
        public String toString() {
            return "prestart=" + prestartCalls
                    + ", prestartIndex=" + prestartIndex
                    + ", mocSettingIndex=" + mocSettingIndex
                    + ", prestartBeforeMoc=" + prestartBeforeMoc;
        }
    }
}
