package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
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
import java.util.function.Supplier;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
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
    private static final String CANCEL_SPECULATIVE_METHOD = "cancelSpeculative";
    private static final String WRITE_PNG_METHOD = "writeImageAsPng";
    private static final String TO_BYTE_ARRAY_METHOD = "toByteArray";
    private static final String TO_MOC_SETTING_METHOD = "toMocSetting";
    private static final String MODEL_SOURCE_INTERNAL = "com/live2d/cubism/doc/model/CModelSource";
    private static final String PROGRESS_INTERNAL = "com/live2d/util/a/a";
    private static final String MOC_SETTING_INTERNAL = "com/live2d/cubism/doc/model/exporter/CMocExportSetting";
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
            assertTrue(calls.returnCount > 0, version + " missing ARETURN in exporter/b: " + calls);
            assertEquals(
                    calls.returnCount,
                    calls.cancelBeforeReturn,
                    version + " cancelSpeculative must run before every ARETURN: " + calls);
            assertEquals(1, calls.cancelBeforeThrow, version + " cancelSpeculative must run before ATHROW: " + calls);
            assertEquals(
                    calls.returnCount + 1,
                    calls.cancelCalls,
                    version + " unexpected cancelSpeculative call count: " + calls);
            assertTrue(
                    calls.catchAllHandlers > 0, version + " missing catch-all cleanup handler in exporter/b: " + calls);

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

    @Test
    void patchedModelExporterCancelsSpeculativeBatchOnEarlyReturn() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final CompletableFuture<byte[]> pendingPage = new CompletableFuture<>();
        try {
            final Object result = exporter.invoke(() -> {
                installSpeculativeBatch(pendingPage);
                return null;
            });
            assertNull(result);
            assertNull(speculativeBatch().get(), "early return must clear SPECULATIVE_BATCH");
            assertTrue(pendingPage.isCancelled(), "early return must cancel pending speculative futures");
        } finally {
            FastPngExporter.exit();
        }
    }

    @Test
    void patchedModelExporterCancelsSpeculativeBatchOnThrownException() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final CompletableFuture<byte[]> pendingPage = new CompletableFuture<>();
        final IllegalStateException failure = new IllegalStateException("moc3 build failed");
        try {
            final IllegalStateException thrown = assertThrows(
                    IllegalStateException.class,
                    () -> exporter.invoke(() -> {
                        installSpeculativeBatch(pendingPage);
                        throw failure;
                    }));
            assertSame(failure, thrown);
            assertNull(speculativeBatch().get(), "exception path must clear SPECULATIVE_BATCH");
            assertTrue(pendingPage.isCancelled(), "exception path must cancel pending speculative futures");
        } finally {
            FastPngExporter.exit();
        }
    }

    @Test
    void patchedModelExporterPreservesNormalSpeculativeHandoff() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final byte[] encoded = pageBytes("speculative-handoff");
        final CompletableFuture<byte[]> completedPage = CompletableFuture.completedFuture(encoded);
        try {
            final Object result = exporter.invoke(() -> {
                installSpeculativeBatch(completedPage);
                final FastPngExporter.SpeculativeBatch batch =
                        speculativeBatch().get();
                speculativeBatch().remove();
                return batch == null ? null : batch.tryJoin();
            });
            final byte[][] joined = (byte[][]) result;
            assertNotNull(joined);
            assertArrayEquals(encoded, joined[0]);
            assertFalse(completedPage.isCancelled(), "consumed speculative future must not be cancelled");
            assertNull(speculativeBatch().get());
        } finally {
            FastPngExporter.exit();
        }
    }

    @Test
    void patchedModelExporterCleanupPreservesOuterActiveBatch() throws Exception {
        final SyntheticModelExporter exporter = loadPatchedSyntheticModelExporter();
        final byte[] outerPage = pageBytes("outer-active-page");
        installPreparedPages(outerPage);
        final FastPngExporter.PreparedBatch outerBatch = activeBatch().get();
        try {
            final CompletableFuture<byte[]> earlyReturnPage = new CompletableFuture<>();
            assertNull(exporter.invoke(() -> {
                installSpeculativeBatch(earlyReturnPage);
                return null;
            }));
            assertNull(speculativeBatch().get());
            assertTrue(earlyReturnPage.isCancelled());
            assertSame(outerBatch, activeBatch().get(), "early return must not clear outer ACTIVE_BATCH");
            assertTrue(FastPngExporter.isCurrentPagePrepared());

            final CompletableFuture<byte[]> thrownPage = new CompletableFuture<>();
            assertThrows(
                    IllegalStateException.class,
                    () -> exporter.invoke(() -> {
                        installSpeculativeBatch(thrownPage);
                        throw new IllegalStateException("nested export failed");
                    }));
            assertNull(speculativeBatch().get());
            assertTrue(thrownPage.isCancelled());
            assertSame(outerBatch, activeBatch().get(), "exception cleanup must not clear outer ACTIVE_BATCH");
            assertTrue(FastPngExporter.isCurrentPagePrepared());
        } finally {
            FastPngExporter.exit();
        }
        assertNull(activeBatch().get());
    }

    private static void installSpeculativeBatch(final Future<byte[]> future) {
        speculativeBatch()
                .set(new FastPngExporter.SpeculativeBatch(
                        new BufferedImage[] {solidPage(OPAQUE_WHITE)}, 1, false, List.of(future)));
    }

    @SuppressWarnings("unchecked")
    private static ThreadLocal<FastPngExporter.SpeculativeBatch> speculativeBatch() {
        try {
            final Field field = FastPngExporter.class.getDeclaredField("SPECULATIVE_BATCH");
            field.setAccessible(true);
            return (ThreadLocal<FastPngExporter.SpeculativeBatch>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Failed to access SPECULATIVE_BATCH", e);
        }
    }

    private static SyntheticModelExporter loadPatchedSyntheticModelExporter() throws Exception {
        final byte[] raw = generateSyntheticModelExporterBytes();
        final byte[] patched = PngExportPatcher.patchModelExporter(raw);
        assertNotNull(patched, "synthetic exporter/b should be patched");
        assertNull(PngExportPatcher.patchModelExporter(patched), "synthetic exporter/b patch must be idempotent");

        final Map<String, byte[]> classes = new LinkedHashMap<>();
        classes.put(MODEL_SOURCE_INTERNAL.replace('/', '.'), generateEmptyPublicClassBytes(MODEL_SOURCE_INTERNAL));
        classes.put(PROGRESS_INTERNAL.replace('/', '.'), generateEmptyPublicClassBytes(PROGRESS_INTERNAL));
        classes.put(MOC_SETTING_INTERNAL.replace('/', '.'), generateEmptyPublicClassBytes(MOC_SETTING_INTERNAL));
        classes.put(MODEL_EXPORTER_CLASS.replace('/', '.'), patched);

        final ClassLoader loader = new ClassLoader(ExportPipelineOverlapAndZeroCopyTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                final byte[] bytes = classes.get(name);
                if (bytes != null) {
                    return defineClass(name, bytes, 0, bytes.length);
                }
                return super.findClass(name);
            }
        };

        final Class<?> modelSourceClass = Class.forName(MODEL_SOURCE_INTERNAL.replace('/', '.'), true, loader);
        final Class<?> progressClass = Class.forName(PROGRESS_INTERNAL.replace('/', '.'), true, loader);
        final Class<?> exporterClass = Class.forName(MODEL_EXPORTER_CLASS.replace('/', '.'), true, loader);
        final Object instance = exporterClass.getDeclaredConstructor().newInstance();
        final Field actionField = exporterClass.getDeclaredField("action");
        final Method exportMethod = exporterClass.getDeclaredMethod("a", modelSourceClass, progressClass);
        return new SyntheticModelExporter(instance, actionField, exportMethod);
    }

    private static byte[] generateEmptyPublicClassBytes(final String internalName) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateSyntheticModelExporterBytes() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                MODEL_EXPORTER_CLASS,
                null,
                "java/lang/Object",
                null);
        cw.visitField(Opcodes.ACC_PUBLIC, "action", "Ljava/util/function/Supplier;", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor toMocSetting = cw.visitMethod(
                Opcodes.ACC_PUBLIC, TO_MOC_SETTING_METHOD, "()L" + MOC_SETTING_INTERNAL + ";", null, null);
        toMocSetting.visitCode();
        toMocSetting.visitInsn(Opcodes.ACONST_NULL);
        toMocSetting.visitInsn(Opcodes.ARETURN);
        toMocSetting.visitMaxs(0, 0);
        toMocSetting.visitEnd();

        final String exportDesc = "(L" + MODEL_SOURCE_INTERNAL + ";L" + PROGRESS_INTERNAL + ";)Ljava/lang/Object;";
        final MethodVisitor export = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", exportDesc, null, null);
        export.visitCode();
        export.visitVarInsn(Opcodes.ALOAD, 0);
        export.visitFieldInsn(Opcodes.GETFIELD, MODEL_EXPORTER_CLASS, "action", "Ljava/util/function/Supplier;");
        export.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, "java/util/function/Supplier", "get", "()Ljava/lang/Object;", true);
        export.visitVarInsn(Opcodes.ASTORE, 3);
        export.visitVarInsn(Opcodes.ALOAD, 3);
        final Label normalReturn = new Label();
        export.visitJumpInsn(Opcodes.IFNONNULL, normalReturn);
        export.visitInsn(Opcodes.ACONST_NULL);
        export.visitInsn(Opcodes.ARETURN);
        export.visitLabel(normalReturn);
        export.visitVarInsn(Opcodes.ALOAD, 0);
        export.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                MODEL_EXPORTER_CLASS,
                TO_MOC_SETTING_METHOD,
                "()L" + MOC_SETTING_INTERNAL + ";",
                false);
        export.visitInsn(Opcodes.POP);
        export.visitVarInsn(Opcodes.ALOAD, 3);
        export.visitInsn(Opcodes.ARETURN);
        export.visitMaxs(0, 0);
        export.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class SyntheticModelExporter {
        private final Object instance;
        private final Field actionField;
        private final Method exportMethod;

        SyntheticModelExporter(final Object instance, final Field actionField, final Method exportMethod) {
            this.instance = instance;
            this.actionField = actionField;
            this.exportMethod = exportMethod;
        }

        Object invoke(final Supplier<Object> action) throws Exception {
            actionField.set(instance, action);
            try {
                return exportMethod.invoke(instance, null, null);
            } catch (InvocationTargetException e) {
                final Throwable cause = e.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (cause instanceof Error error) {
                    throw error;
                }
                throw e;
            }
        }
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
                                    private boolean prevWasCancel;

                                    @Override
                                    public void visitTryCatchBlock(
                                            final Label start,
                                            final Label end,
                                            final Label handler,
                                            final String type) {
                                        if (type == null) {
                                            calls.catchAllHandlers++;
                                        }
                                    }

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
                                        if (HELPER_INTERNAL.equals(owner) && CANCEL_SPECULATIVE_METHOD.equals(mName)) {
                                            calls.cancelCalls++;
                                            prevWasCancel = true;
                                            return;
                                        }
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.ARETURN) {
                                            calls.returnCount++;
                                            if (prevWasCancel) {
                                                calls.cancelBeforeReturn++;
                                            }
                                        } else if (opcode == Opcodes.ATHROW && prevWasCancel) {
                                            calls.cancelBeforeThrow++;
                                        }
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitIntInsn(final int opcode, final int operand) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fName,
                                            final String fDesc) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitInvokeDynamicInsn(
                                            final String dName,
                                            final String dDesc,
                                            final Handle bsm,
                                            final Object... bsmArgs) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitJumpInsn(final int opcode, final Label label) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitIincInsn(final int varIndex, final int increment) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitTableSwitchInsn(
                                            final int min, final int max, final Label dflt, final Label... labels) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitLookupSwitchInsn(
                                            final Label dflt, final int[] keys, final Label[] labels) {
                                        prevWasCancel = false;
                                    }

                                    @Override
                                    public void visitMultiANewArrayInsn(final String aDesc, final int numDimensions) {
                                        prevWasCancel = false;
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
        private int returnCount;
        private int cancelCalls;
        private int cancelBeforeReturn;
        private int cancelBeforeThrow;
        private int catchAllHandlers;

        @Override
        public String toString() {
            return "prestart=" + prestartCalls
                    + ", prestartIndex=" + prestartIndex
                    + ", mocSettingIndex=" + mocSettingIndex
                    + ", prestartBeforeMoc=" + prestartBeforeMoc
                    + ", returns=" + returnCount
                    + ", cancel=" + cancelCalls
                    + ", cancelBeforeReturn=" + cancelBeforeReturn
                    + ", cancelBeforeThrow=" + cancelBeforeThrow
                    + ", catchAllHandlers=" + catchAllHandlers;
        }
    }
}
