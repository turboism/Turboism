package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

final class ModelOpenFlowPatcherTest {

    private static final String DOC_LOAD_DESC = "(Ljava/io/File;)V";
    private static final String COMPANION_LOAD_DESC = "(Ljava/io/File;Z)Lcom/live2d/cubism/doc/model/CModelSource;";
    private static final long VERIFY_TIMEOUT_SECONDS = 60L;

    private static final int MODE_NORMAL = 0;
    private static final int MODE_UNCAUGHT_CALLEE_EXCEPTION = 1;
    private static final int MODE_UNCAUGHT_INTERNAL_ATHROW = 2;
    private static final int MODE_CAUGHT_INTERNAL_ATHROW = 3;

    @AfterEach
    void cleanupThreadLocals() {
        SyntheticDocLoaderHooks.clear();
        ModelOpenFlowBridge.abortDocumentLoad();
    }

    @Test
    void documentLoaderPatchCleansUpAcrossNormalAndExceptionalExitsAndVerifies(@TempDir final Path tempDir)
            throws Exception {
        final byte[] raw = buildSyntheticDocumentLoaderClass();
        final byte[] patched = ModelOpenFlowPatcher.tryPatch(
                ModelOpenFlowPatcher.DOCUMENT_LOADER, ModelOpenFlowPatcherTest.class.getClassLoader(), raw);
        assertNotNull(patched, "DOCUMENT_LOADER stub must be patched");
        assertNull(
                ModelOpenFlowPatcher.tryPatch(
                        ModelOpenFlowPatcher.DOCUMENT_LOADER, ModelOpenFlowPatcherTest.class.getClassLoader(), patched),
                "DOCUMENT_LOADER patch must be idempotent");

        verifySyntheticClassUnderStrictVerifyAll(tempDir, patched);

        final SyntheticDocumentLoaderClassLoader loader =
                new SyntheticDocumentLoaderClassLoader(patched, ModelOpenFlowPatcherTest.class.getClassLoader());
        final Class<?> modelSourceClass = loader.loadClass(ModelOpenFlowPatcher.MODEL_SOURCE.replace('/', '.'));
        final Class<?> docLoaderClass = loader.loadClass(ModelOpenFlowPatcher.DOCUMENT_LOADER.replace('/', '.'));
        final Object docLoader = docLoaderClass.getDeclaredConstructor().newInstance();
        final Method loadMethod =
                docLoaderClass.getDeclaredMethod(OptimizationModelHostNames.DOC_LOAD_NAME, File.class);

        // 1. Normal return clears prior stale state on entry, elides duplicate setup, cleans thread-locals on exit,
        //    and transitions the active session into awaiting-first-frame without evicting pre-packed textures.
        final Object staleSource = modelSourceClass.getDeclaredConstructor().newInstance();
        final Object staleExt = new Object();
        final Object liveSource = modelSourceClass.getDeclaredConstructor().newInstance();
        final Object liveExt = new Object();
        final BufferedImage normalImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        ModelOpenFlowBridge.markFactorySetupCompleted(staleSource);
        ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(staleExt));

        SyntheticDocLoaderHooks.configure(MODE_NORMAL, liveSource, liveExt, staleSource, staleExt, normalImg);
        loadMethod.invoke(docLoader, new Object[] {null});
        assertFalse(SyntheticDocLoaderHooks.staleStateObservedOnEnter(), "beginFactoryOpen must clear stale state");
        assertEquals(0, SyntheticDocLoaderHooks.setupCalls(), "Duplicate setup() must be elided");
        assertFalse(ModelOpenFlowBridge.consumeFactorySetupCompleted(liveSource));
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(liveExt));
        assertTrue(ModelOpenFlowBridge.isLoadSessionActive(), "Normal return must keep session active for first frame");
        assertTrue(
                ModelOpenFlowBridge.isAwaitingFirstFrame(),
                "Normal return must transition session into awaiting-first-frame");
        assertEquals(
                16L * 16L * 4L,
                DirectTextureUploadBridge.prepackedCacheBytes(),
                "Normal return must retain pre-packed RGBA buffer for first-frame upload");
        ModelOpenFlowBridge.onFirstFrameRenderCompleted();
        assertFalse(ModelOpenFlowBridge.isLoadSessionActive());
        assertEquals(0L, DirectTextureUploadBridge.prepackedCacheBytes());

        // 2. Uncaught exception from callee runs catch-all abortDocumentLoad() cleanup.
        final Object calleeFailSource =
                modelSourceClass.getDeclaredConstructor().newInstance();
        final Object calleeFailExt = new Object();
        final BufferedImage calleeFailImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        SyntheticDocLoaderHooks.configure(
                MODE_UNCAUGHT_CALLEE_EXCEPTION, calleeFailSource, calleeFailExt, null, null, calleeFailImg);
        final InvocationTargetException calleeFailure =
                assertThrows(InvocationTargetException.class, () -> loadMethod.invoke(docLoader, new Object[] {null}));
        assertTrue(calleeFailure.getCause() instanceof IllegalStateException);
        assertEquals("callee failure", calleeFailure.getCause().getMessage());
        assertFalse(
                ModelOpenFlowBridge.consumeFactorySetupCompleted(calleeFailSource),
                "Catch-all must clear COMPLETED_FACTORY_SETUP on uncaught callee exception");
        assertFalse(
                ExtendedInterpolationParallelBridge.consumePrecomputed(calleeFailExt),
                "Catch-all must clear PRECOMPUTED_EXTENSIONS on uncaught callee exception");
        assertFalse(
                ModelOpenFlowBridge.isLoadSessionActive(),
                "Catch-all abortDocumentLoad must immediately close load session");
        assertEquals(
                0L,
                DirectTextureUploadBridge.prepackedCacheBytes(),
                "Catch-all abortDocumentLoad must immediately release pre-packed RGBA cache");

        // 3. Uncaught internal ATHROW runs catch-all abortDocumentLoad() cleanup.
        final Object athrowFailSource =
                modelSourceClass.getDeclaredConstructor().newInstance();
        final Object athrowFailExt = new Object();
        final BufferedImage athrowFailImg = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        SyntheticDocLoaderHooks.configure(
                MODE_UNCAUGHT_INTERNAL_ATHROW, athrowFailSource, athrowFailExt, null, null, athrowFailImg);
        final InvocationTargetException internalFailure =
                assertThrows(InvocationTargetException.class, () -> loadMethod.invoke(docLoader, new Object[] {null}));
        assertTrue(internalFailure.getCause() instanceof IllegalStateException);
        assertEquals("internal uncaught", internalFailure.getCause().getMessage());
        assertFalse(
                ModelOpenFlowBridge.consumeFactorySetupCompleted(athrowFailSource),
                "Catch-all must clear COMPLETED_FACTORY_SETUP on uncaught internal ATHROW");
        assertFalse(
                ExtendedInterpolationParallelBridge.consumePrecomputed(athrowFailExt),
                "Catch-all must clear PRECOMPUTED_EXTENSIONS on uncaught internal ATHROW");
        assertFalse(
                ModelOpenFlowBridge.isLoadSessionActive(),
                "Catch-all abortDocumentLoad must immediately close load session on internal ATHROW");
        assertEquals(
                0L,
                DirectTextureUploadBridge.prepackedCacheBytes(),
                "Catch-all abortDocumentLoad must immediately release pre-packed RGBA cache on internal ATHROW");

        // 4. Caught internal ATHROW preserves host catch handler and transitions to awaiting-first-frame on normal
        //    return.
        final Object caughtSource = modelSourceClass.getDeclaredConstructor().newInstance();
        final Object caughtExt = new Object();
        SyntheticDocLoaderHooks.configure(MODE_CAUGHT_INTERNAL_ATHROW, caughtSource, caughtExt);
        loadMethod.invoke(docLoader, new Object[] {null});
        assertEquals(1, SyntheticDocLoaderHooks.hostCatchCount(), "Host catch block must not be shadowed");
        assertFalse(ModelOpenFlowBridge.consumeFactorySetupCompleted(caughtSource));
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(caughtExt));
        assertTrue(ModelOpenFlowBridge.isAwaitingFirstFrame());
        ModelOpenFlowBridge.onFirstFrameRenderCompleted();
    }

    private static byte[] buildSyntheticDocumentLoaderClass() {
        final String hooksInternal = Type.getInternalName(SyntheticDocLoaderHooks.class);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                ModelOpenFlowPatcher.DOCUMENT_LOADER,
                null,
                "java/lang/Object",
                null);

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, OptimizationModelHostNames.DOC_LOAD_NAME, DOC_LOAD_DESC, null, null);
        mv.visitCode();
        final Label afterInternalAthrow = new Label();
        final Label tryStart = new Label();
        final Label tryEnd = new Label();
        final Label hostCatch = new Label();
        final Label afterCaughtAthrow = new Label();

        mv.visitTryCatchBlock(tryStart, tryEnd, hostCatch, "java/lang/IllegalArgumentException");

        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "onEnter", "()V", false);

        // Call MODEL_SOURCE_COMPANION factory method, then invoke CModelSource.setup() so patchDocumentLoader matches.
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                ModelOpenFlowPatcher.MODEL_SOURCE_COMPANION,
                OptimizationModelHostNames.COMPANION_LOAD_NAME,
                COMPANION_LOAD_DESC,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, 2);

        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ModelOpenFlowPatcher.MODEL_SOURCE, "setup", "()V", false);

        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "afterSetup", "()V", false);

        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "mode", "()I", false);
        mv.visitVarInsn(Opcodes.ISTORE, 3);

        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterInternalAthrow);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("internal uncaught");
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ATHROW);

        mv.visitLabel(afterInternalAthrow);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, afterCaughtAthrow);

        mv.visitLabel(tryStart);
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalArgumentException");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn("internal caught");
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalArgumentException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(Opcodes.ATHROW);
        mv.visitLabel(tryEnd);

        mv.visitLabel(hostCatch);
        mv.visitVarInsn(Opcodes.ASTORE, 4);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "recordHostCatch", "()V", false);

        mv.visitLabel(afterCaughtAthrow);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void verifySyntheticClassUnderStrictVerifyAll(final Path tempDir, final byte[] patched)
            throws Exception {
        final Path classFile =
                tempDir.resolve("synthetic-verify").resolve(ModelOpenFlowPatcher.DOCUMENT_LOADER + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, patched);

        final String javaExe =
                Path.of(System.getProperty("java.home"), "bin", "java").toString();
        final String classpath = System.getProperty("java.class.path");
        final Process process = new ProcessBuilder(
                        javaExe,
                        "-Xverify:all",
                        "-cp",
                        classpath,
                        SyntheticDocLoaderVerifier.class.getName(),
                        classFile.toString())
                .redirectErrorStream(true)
                .start();

        final String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes());
        }
        assertTrue(process.waitFor(VERIFY_TIMEOUT_SECONDS, TimeUnit.SECONDS), "Synthetic verifier timed out");
        assertEquals(0, process.exitValue(), "Synthetic bytecode verification failed:\n" + output);
    }

    /** Loads a patched synthetic document loader under {@code -Xverify:all}. */
    public static final class SyntheticDocLoaderVerifier {
        private SyntheticDocLoaderVerifier() {}

        /**
         * Loads and links the patched synthetic document loader class under strict JVM verification.
         *
         * @param args path to the patched class file
         * @throws Exception if verification fails
         */
        public static void main(final String[] args) throws Exception {
            final byte[] patched = Files.readAllBytes(Path.of(args[0]));
            final SyntheticDocumentLoaderClassLoader loader =
                    new SyntheticDocumentLoaderClassLoader(patched, SyntheticDocLoaderVerifier.class.getClassLoader());
            final Class<?> defined =
                    Class.forName(ModelOpenFlowPatcher.DOCUMENT_LOADER.replace('/', '.'), true, loader);
            defined.getDeclaredMethods();
        }
    }

    private static final class SyntheticDocumentLoaderClassLoader extends ClassLoader {
        private final byte[] docLoaderBytes;

        SyntheticDocumentLoaderClassLoader(final byte[] docLoaderBytes, final ClassLoader parent) {
            super(parent);
            this.docLoaderBytes = docLoaderBytes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            if (ModelOpenFlowPatcher.DOCUMENT_LOADER.replace('/', '.').equals(name)) {
                return defineClass(name, docLoaderBytes, 0, docLoaderBytes.length);
            }
            if (ModelOpenFlowPatcher.MODEL_SOURCE.replace('/', '.').equals(name)) {
                final byte[] bytes = buildStubModelSource();
                return defineClass(name, bytes, 0, bytes.length);
            }
            if (ModelOpenFlowPatcher.MODEL_SOURCE_COMPANION.replace('/', '.').equals(name)) {
                final byte[] bytes = buildStubModelSourceCompanion();
                return defineClass(name, bytes, 0, bytes.length);
            }
            return super.findClass(name);
        }

        private static byte[] buildStubModelSource() {
            final String hooksInternal = Type.getInternalName(SyntheticDocLoaderHooks.class);
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17, Opcodes.ACC_PUBLIC, ModelOpenFlowPatcher.MODEL_SOURCE, null, "java/lang/Object", null);

            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor setup = cw.visitMethod(Opcodes.ACC_PUBLIC, "setup", "()V", null, null);
            setup.visitCode();
            setup.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "recordSetupCall", "()V", false);
            setup.visitInsn(Opcodes.RETURN);
            setup.visitMaxs(0, 0);
            setup.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] buildStubModelSourceCompanion() {
            final String hooksInternal = Type.getInternalName(SyntheticDocLoaderHooks.class);
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    ModelOpenFlowPatcher.MODEL_SOURCE_COMPANION,
                    null,
                    "java/lang/Object",
                    null);

            final MethodVisitor load = cw.visitMethod(
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                    OptimizationModelHostNames.COMPANION_LOAD_NAME,
                    COMPANION_LOAD_DESC,
                    null,
                    null);
            load.visitCode();
            load.visitMethodInsn(Opcodes.INVOKESTATIC, hooksInternal, "factoryLoad", "()Ljava/lang/Object;", false);
            load.visitTypeInsn(Opcodes.CHECKCAST, ModelOpenFlowPatcher.MODEL_SOURCE);
            load.visitInsn(Opcodes.ARETURN);
            load.visitMaxs(0, 0);
            load.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    /** Thread-local hooks invoked by the synthetic document loader during tests. */
    public static final class SyntheticDocLoaderHooks {
        private static final ThreadLocal<Integer> MODE = ThreadLocal.withInitial(() -> MODE_NORMAL);
        private static final ThreadLocal<Object> MODEL_SOURCE = new ThreadLocal<>();
        private static final ThreadLocal<Object> LEAKED_EXT = new ThreadLocal<>();
        private static final ThreadLocal<Object> STALE_SOURCE = new ThreadLocal<>();
        private static final ThreadLocal<Object> STALE_EXT = new ThreadLocal<>();
        private static final ThreadLocal<BufferedImage> PREPACK_IMAGE = new ThreadLocal<>();
        private static final ThreadLocal<Boolean> STALE_STATE_ON_ENTER = ThreadLocal.withInitial(() -> Boolean.FALSE);
        private static final ThreadLocal<Integer> SETUP_CALLS = ThreadLocal.withInitial(() -> 0);
        private static final ThreadLocal<Integer> HOST_CATCHES = ThreadLocal.withInitial(() -> 0);

        private SyntheticDocLoaderHooks() {}

        static void configure(final int mode, final Object modelSource, final Object leakedExt) {
            configure(mode, modelSource, leakedExt, null, null, null);
        }

        static void configure(
                final int mode,
                final Object modelSource,
                final Object leakedExt,
                final Object staleSource,
                final Object staleExt,
                final BufferedImage prepackImage) {
            MODE.set(mode);
            MODEL_SOURCE.set(modelSource);
            LEAKED_EXT.set(leakedExt);
            STALE_SOURCE.set(staleSource);
            STALE_EXT.set(staleExt);
            PREPACK_IMAGE.set(prepackImage);
            STALE_STATE_ON_ENTER.set(Boolean.FALSE);
            SETUP_CALLS.set(0);
            HOST_CATCHES.set(0);
        }

        static void clear() {
            MODE.remove();
            MODEL_SOURCE.remove();
            LEAKED_EXT.remove();
            STALE_SOURCE.remove();
            STALE_EXT.remove();
            PREPACK_IMAGE.remove();
            STALE_STATE_ON_ENTER.remove();
            SETUP_CALLS.remove();
            HOST_CATCHES.remove();
        }

        static boolean staleStateObservedOnEnter() {
            return STALE_STATE_ON_ENTER.get();
        }

        static int setupCalls() {
            return SETUP_CALLS.get();
        }

        static int hostCatchCount() {
            return HOST_CATCHES.get();
        }

        /**
         * Returns the configured execution mode for the synthetic document loader method.
         *
         * @return mode constant
         */
        public static int mode() {
            return MODE.get();
        }

        /** Checks that {@code beginFactoryOpen()} already cleared stale thread-local state. */
        public static void onEnter() {
            final Object source = STALE_SOURCE.get();
            final Object ext = STALE_EXT.get();
            final boolean hadSource = source != null && ModelOpenFlowBridge.consumeFactorySetupCompleted(source);
            final boolean hadExt = ext != null && ExtendedInterpolationParallelBridge.consumePrecomputed(ext);
            STALE_STATE_ON_ENTER.set(hadSource || hadExt);
        }

        /**
         * Simulates factory setup completion on the configured synthetic model source.
         *
         * @return configured synthetic {@code CModelSource} instance
         */
        public static Object factoryLoad() {
            final Object source = MODEL_SOURCE.get();
            ModelOpenFlowBridge.markFactorySetupCompleted(source);
            return source;
        }

        /** Records an invocation of {@code CModelSource.setup()}. */
        public static void recordSetupCall() {
            SETUP_CALLS.set(SETUP_CALLS.get() + 1);
        }

        /**
         * Seeds pending thread-local state after setup and throws when configured for
         * {@code MODE_UNCAUGHT_CALLEE_EXCEPTION}.
         */
        public static void afterSetup() {
            final Object source = MODEL_SOURCE.get();
            final Object ext = LEAKED_EXT.get();
            if (source != null) {
                ModelOpenFlowBridge.markFactorySetupCompleted(source);
            }
            if (ext != null) {
                ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(ext));
            }
            final BufferedImage prepackImg = PREPACK_IMAGE.get();
            if (prepackImg != null) {
                DirectTextureUploadBridge.offerPrepackedRgba(
                        prepackImg,
                        prepackImg.getWidth(),
                        prepackImg.getHeight(),
                        false,
                        ModelOpenFlowBridge.loadSessionGeneration());
            }
            if (MODE.get() == MODE_UNCAUGHT_CALLEE_EXCEPTION) {
                throw new IllegalStateException("callee failure");
            }
        }

        /** Records that the synthetic host {@code catch} block executed. */
        public static void recordHostCatch() {
            HOST_CATCHES.set(HOST_CATCHES.get() + 1);
        }
    }
}
