package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.LCONST_0;
import static org.objectweb.asm.Opcodes.LRETURN;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.DelegatedMethod;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.FrameWriterMode;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.LocalLoad;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.PatchSpec;
import dev.turboism.adapter.cubism.optimization.BufferedRandomAccessPatchScaffold.ReturnKind;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/**
 * Unit tests for {@link BufferedRandomAccessPatchScaffold} covering declarative validation,
 * optional superclass verification, idempotency, frame-writer modes, and delegated execution.
 */
final class BufferedRandomAccessPatchScaffoldTest {

    private static final String TARGET = "dev/turboism/adapter/cubism/optimization/SyntheticBufferedTarget";
    private static final String DELEGATE =
            "dev/turboism/adapter/cubism/optimization/BufferedRandomAccessPatchScaffoldTest$StubDelegate";
    private static final String RAF_FIELD = "raf";
    private static final String BUFFERED_FIELD = "turboism$buffered";

    /** Public stub delegate invoked by synthetic patched classes in unit tests. */
    public static final class StubDelegate {

        private final RandomAccessFile file;
        private long lastSeek = -1L;

        public StubDelegate(final RandomAccessFile file) {
            this.file = file;
        }

        public RandomAccessFile getFile() {
            return this.file;
        }

        public void seekTo(final long pos) {
            this.lastSeek = pos;
        }

        public long readLastSeek() {
            return this.lastSeek;
        }

        public int mixSlots(final byte[] ignored, final int second, final int third) {
            return second * 100 + third;
        }
    }

    @Test
    void validatesSpecAndRejectsDuplicateDelegatedMethods() {
        assertThrows(IllegalArgumentException.class, () -> LocalLoad.intSlot(-1));

        final DelegatedMethod first = new DelegatedMethod("a", "()J", "readLastSeek", List.of(), ReturnKind.LONG);
        final DelegatedMethod duplicate = new DelegatedMethod("a", "()J", "other", List.of(), ReturnKind.LONG);
        assertThrows(
                IllegalArgumentException.class,
                () -> new PatchSpec(
                        TARGET,
                        null,
                        DELEGATE,
                        RAF_FIELD,
                        BUFFERED_FIELD,
                        Set.of("<init>(Ljava/io/File;)V"),
                        FrameWriterMode.CLASSLOADER,
                        List.of(first, duplicate)));
    }

    @Test
    void enforcesExpectedSuperNameWhenProvidedAndSkipsWhenNull() {
        final byte[] hostBytes = buildSyntheticHost("java/lang/Object");
        final PatchSpec strictSpec = buildSpec("com/example/ExpectedSuper", FrameWriterMode.RESOURCE);
        assertNull(BufferedRandomAccessPatchScaffold.tryPatch(
                strictSpec, TARGET, getClass().getClassLoader(), hostBytes));

        final PatchSpec lenientSpec = buildSpec(null, FrameWriterMode.CLASSLOADER);
        final byte[] patched = BufferedRandomAccessPatchScaffold.tryPatch(
                lenientSpec, TARGET, getClass().getClassLoader(), hostBytes);
        assertNotNull(patched);
        assertNull(
                BufferedRandomAccessPatchScaffold.tryPatch(
                        lenientSpec, TARGET, getClass().getClassLoader(), patched),
                "Patched class must be idempotent on second pass");
    }

    @Test
    void weavesConstructorAndExecutesDelegatedMethods(@TempDir final Path tempDir) throws Exception {
        final Path backingFile = tempDir.resolve("sample.bin");
        Files.write(backingFile, new byte[] {1, 2, 3, 4});

        final byte[] hostBytes = buildSyntheticHost("java/lang/Object");
        final PatchSpec spec = buildSpec("java/lang/Object", FrameWriterMode.RESOURCE);
        final byte[] patched = BufferedRandomAccessPatchScaffold.tryPatch(
                spec, TARGET, getClass().getClassLoader(), hostBytes);
        assertNotNull(patched);

        final String binaryName = TARGET.replace('/', '.');
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                if (binaryName.equals(name)) {
                    return defineClass(name, patched, 0, patched.length);
                }
                throw new ClassNotFoundException(name);
            }
        };

        final Class<?> patchedClass = Class.forName(binaryName, true, loader);
        final Constructor<?> ctor = patchedClass.getConstructor(File.class);
        final Object instance = ctor.newInstance(backingFile.toFile());
        final Method getRaf = patchedClass.getMethod("getRaf");
        final Method seek = patchedClass.getMethod("seek", long.class);
        final Method pos = patchedClass.getMethod("pos");
        final Method mix = patchedClass.getMethod("mix", byte[].class, int.class, int.class);

        try (RandomAccessFile raf = (RandomAccessFile) getRaf.invoke(instance)) {
            assertNotNull(raf);
            assertSame(raf, getRaf.invoke(instance));
            seek.invoke(instance, 42L);
            assertEquals(42L, (long) pos.invoke(instance));
            assertEquals(709, (int) mix.invoke(instance, new byte[0], 7, 9));
        }
    }

    @Test
    void returnsNullForWrongTargetOrNullBuffer() {
        final PatchSpec spec = buildSpec(null, FrameWriterMode.CLASSLOADER);
        assertNull(BufferedRandomAccessPatchScaffold.tryPatch(spec, TARGET, null, null));
        assertNull(BufferedRandomAccessPatchScaffold.tryPatch(
                spec, "dev/turboism/Other", null, buildSyntheticHost("java/lang/Object")));
    }

    private static PatchSpec buildSpec(final String expectedSuperName, final FrameWriterMode mode) {
        return new PatchSpec(
                TARGET,
                expectedSuperName,
                DELEGATE,
                RAF_FIELD,
                BUFFERED_FIELD,
                Set.of(
                        "<init>(Ljava/io/File;)V",
                        "getRaf()Ljava/io/RandomAccessFile;",
                        "seek(J)V",
                        "pos()J",
                        "mix([BII)I"),
                mode,
                List.of(
                        new DelegatedMethod(
                                "getRaf", "()Ljava/io/RandomAccessFile;", "getFile", List.of(), ReturnKind.REFERENCE),
                        new DelegatedMethod("seek", "(J)V", "seekTo", List.of(LocalLoad.longSlot(1)), ReturnKind.VOID),
                        new DelegatedMethod("pos", "()J", "readLastSeek", List.of(), ReturnKind.LONG),
                        new DelegatedMethod(
                                "mix",
                                "([BII)I",
                                "mixSlots",
                                List.of(LocalLoad.refSlot(1), LocalLoad.intSlot(2), LocalLoad.intSlot(3)),
                                ReturnKind.INT)));
    }

    private static byte[] buildSyntheticHost(final String superName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL, TARGET, null, superName, null);
        cw.visitField(ACC_PRIVATE | ACC_FINAL, RAF_FIELD, "Ljava/io/RandomAccessFile;", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "(Ljava/io/File;)V", null, new String[] {
            IOException.class.getName().replace('.', '/')
        });
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitTypeInsn(NEW, "java/io/RandomAccessFile");
        init.visitInsn(DUP);
        init.visitVarInsn(ALOAD, 1);
        init.visitLdcInsn("r");
        init.visitMethodInsn(
                INVOKESPECIAL, "java/io/RandomAccessFile", "<init>", "(Ljava/io/File;Ljava/lang/String;)V", false);
        init.visitFieldInsn(PUTFIELD, TARGET, RAF_FIELD, "Ljava/io/RandomAccessFile;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor getRaf = cw.visitMethod(ACC_PUBLIC, "getRaf", "()Ljava/io/RandomAccessFile;", null, null);
        getRaf.visitCode();
        getRaf.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);
        getRaf.visitInsn(ARETURN);
        getRaf.visitMaxs(0, 0);
        getRaf.visitEnd();

        final MethodVisitor seek = cw.visitMethod(ACC_PUBLIC, "seek", "(J)V", null, null);
        seek.visitCode();
        seek.visitInsn(RETURN);
        seek.visitMaxs(0, 0);
        seek.visitEnd();

        final MethodVisitor pos = cw.visitMethod(ACC_PUBLIC, "pos", "()J", null, null);
        pos.visitCode();
        pos.visitInsn(LCONST_0);
        pos.visitInsn(LRETURN);
        pos.visitMaxs(0, 0);
        pos.visitEnd();

        final MethodVisitor mix = cw.visitMethod(ACC_PUBLIC, "mix", "([BII)I", null, null);
        mix.visitCode();
        mix.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
        mix.visitInsn(org.objectweb.asm.Opcodes.IRETURN);
        mix.visitMaxs(0, 0);
        mix.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
