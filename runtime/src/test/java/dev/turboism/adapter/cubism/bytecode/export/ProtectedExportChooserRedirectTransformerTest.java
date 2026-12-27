package dev.turboism.adapter.cubism.bytecode.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.profile.CubismExportHostProfile;
import dev.turboism.core.reflect.HostSlotRegistry;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies bytecode transformation and JVM execution of {@link ProtectedExportChooserRedirectTransformer}
 * across exporter entry {@code a}, moc3 continuation {@code b}, and save-gated continuation {@code c}.
 */
class ProtectedExportChooserRedirectTransformerTest {

    private static final String OWNER = "dev/turboism/test/SyntheticNativeExporter";
    private static final String ENTRY_DESC = "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String CONT_DESC = "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String MOC3_CHOOSER_DESC = "(Ljava/lang/Object;Ljava/lang/String;)Ljava/io/File;";
    private static final String GATED_CHOOSER_DESC = "(Ljava/lang/String;ZLjava/lang/Object;)Ljava/io/File;";

    @AfterEach
    void tearDown() {
        final Properties props = HostSlotRegistry.backingProperties();
        synchronized (props) {
            props.remove(CubismExportHostProfile.CHOOSER_REDIRECT_KEY);
            props.remove(CubismExportHostProfile.EXPORT_SETTLE_KEY);
        }
    }

    @Test
    void instrumentsEntryAndContinuationsForSuccessCancelExceptionEarlyAbortAndIdempotency() throws Exception {
        final byte[] original = generateSyntheticExporter(true, 1);
        final ClassLoader hostLoader = new ByteArrayClassLoader(getClass().getClassLoader());
        final ProtectedExportChooserRedirectTransformer transformer = new ProtectedExportChooserRedirectTransformer(
                OWNER,
                "a",
                ENTRY_DESC,
                "b",
                CONT_DESC,
                "a",
                MOC3_CHOOSER_DESC,
                "c",
                CONT_DESC,
                "a",
                GATED_CHOOSER_DESC,
                hostLoader);

        final byte[] transformed = transformer.transform(null, hostLoader, OWNER, null, null, original);
        assertNotNull(transformed, "valid exporter shape must be transformed");
        assertNull(
                transformer.transform(null, hostLoader, OWNER, null, null, transformed),
                "re-transforming already instrumented bytes must be a no-op");

        final Class<?> exporterClass = ((ByteArrayClassLoader) hostLoader).define(OWNER.replace('/', '.'), transformed);
        final Object instance = exporterClass.getDeclaredConstructor().newInstance();
        final Method entry = exporterClass.getMethod("a", Object.class, Object.class, Object.class);

        final List<String> settles = new ArrayList<>();
        final Properties props = HostSlotRegistry.backingProperties();
        final Function<Object, Object> redirect = picked -> picked;
        final BiConsumer<Object, Object> settle = (ok, err) ->
                settles.add(ok + ":" + (err == null ? "none" : err.getClass().getSimpleName()));
        synchronized (props) {
            HostSlotRegistry.put(props, CubismExportHostProfile.CHOOSER_REDIRECT_KEY, redirect);
            HostSlotRegistry.put(props, CubismExportHostProfile.EXPORT_SETTLE_KEY, settle);
        }

        // 1. moc3 success: b settles true:none, then a returns settling false:none (ignored by authority once settled).
        entry.invoke(instance, "moc3-ok", null, null);
        assertEquals(List.of("true:none", "false:none"), settles);

        // 2. moc3 chooser cancel: b settles false:none, then a returns.
        settles.clear();
        entry.invoke(instance, "moc3-cancel", null, null);
        assertEquals(List.of("false:none", "false:none"), settles);

        // 3. moc3 exception (caught & swallowed inside a): b's throw handler settles false:IllegalStateException first!
        settles.clear();
        entry.invoke(instance, "moc3-throw", null, null);
        assertEquals(List.of("false:IllegalStateException", "false:none"), settles);

        // 4. gated continuation success: c settles true:none.
        settles.clear();
        entry.invoke(instance, "gated-ok", null, null);
        assertEquals(List.of("true:none", "false:none"), settles);

        // 5. early return in a before reaching b/c: a settles false:none.
        settles.clear();
        entry.invoke(instance, "early-abort", null, null);
        assertEquals(List.of("false:none"), settles);
    }

    @Test
    void failsClosedWhenEntryMethodMissingOrChooserCardinalityDrifts() {
        final ClassLoader hostLoader = getClass().getClassLoader();
        final ProtectedExportChooserRedirectTransformer transformer = new ProtectedExportChooserRedirectTransformer(
                OWNER,
                "a",
                ENTRY_DESC,
                "b",
                CONT_DESC,
                "a",
                MOC3_CHOOSER_DESC,
                "c",
                CONT_DESC,
                "a",
                GATED_CHOOSER_DESC,
                hostLoader);

        assertNull(transformer.transform(null, hostLoader, OWNER, null, null, generateSyntheticExporter(false, 1)));
        assertNull(transformer.transform(null, hostLoader, OWNER, null, null, generateSyntheticExporter(true, 2)));
        assertTrue(true);
    }

    private static byte[] generateSyntheticExporter(final boolean includeEntry, final int moc3ChooserCalls) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, OWNER, null, "java/lang/Object", null);

        // Default constructor
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        // Private moc3 chooser: a(Object, String)File
        final MethodVisitor moc3Chooser = cw.visitMethod(Opcodes.ACC_PRIVATE, "a", MOC3_CHOOSER_DESC, null, null);
        moc3Chooser.visitCode();
        final Label moc3NotCancel = new Label();
        moc3Chooser.visitLdcInsn("moc3-cancel");
        moc3Chooser.visitVarInsn(Opcodes.ALOAD, 1);
        moc3Chooser.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/lang/Object", "equals", "(Ljava/lang/Object;)Z", false);
        moc3Chooser.visitJumpInsn(Opcodes.IFEQ, moc3NotCancel);
        moc3Chooser.visitInsn(Opcodes.ACONST_NULL);
        moc3Chooser.visitInsn(Opcodes.ARETURN);
        moc3Chooser.visitLabel(moc3NotCancel);
        moc3Chooser.visitTypeInsn(Opcodes.NEW, "java/io/File");
        moc3Chooser.visitInsn(Opcodes.DUP);
        moc3Chooser.visitLdcInsn("model.moc3");
        moc3Chooser.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/File", "<init>", "(Ljava/lang/String;)V", false);
        moc3Chooser.visitInsn(Opcodes.ARETURN);
        moc3Chooser.visitMaxs(0, 0);
        moc3Chooser.visitEnd();

        // Private gated chooser: a(String, boolean, Object)File
        final MethodVisitor gatedChooser = cw.visitMethod(Opcodes.ACC_PRIVATE, "a", GATED_CHOOSER_DESC, null, null);
        gatedChooser.visitCode();
        gatedChooser.visitTypeInsn(Opcodes.NEW, "java/io/File");
        gatedChooser.visitInsn(Opcodes.DUP);
        gatedChooser.visitLdcInsn("gated.moc3");
        gatedChooser.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/io/File", "<init>", "(Ljava/lang/String;)V", false);
        gatedChooser.visitInsn(Opcodes.ARETURN);
        gatedChooser.visitMaxs(0, 0);
        gatedChooser.visitEnd();

        // Private moc3 continuation: b(Object, Object, Object)Z
        final MethodVisitor b = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "b", CONT_DESC, null, null);
        b.visitCode();
        for (int i = 0; i < moc3ChooserCalls; i++) {
            b.visitVarInsn(Opcodes.ALOAD, 0);
            b.visitVarInsn(Opcodes.ALOAD, 1);
            b.visitLdcInsn("model");
            b.visitMethodInsn(Opcodes.INVOKESPECIAL, OWNER, "a", MOC3_CHOOSER_DESC, false);
            b.visitVarInsn(Opcodes.ASTORE, 4);
        }
        final Label bHasFile = new Label();
        b.visitVarInsn(Opcodes.ALOAD, 4);
        b.visitJumpInsn(Opcodes.IFNONNULL, bHasFile);
        b.visitInsn(Opcodes.ICONST_0);
        b.visitInsn(Opcodes.IRETURN);
        b.visitLabel(bHasFile);
        final Label bNoThrow = new Label();
        b.visitLdcInsn("moc3-throw");
        b.visitVarInsn(Opcodes.ALOAD, 1);
        b.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "equals", "(Ljava/lang/Object;)Z", false);
        b.visitJumpInsn(Opcodes.IFEQ, bNoThrow);
        b.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
        b.visitInsn(Opcodes.DUP);
        b.visitLdcInsn("disk error");
        b.visitMethodInsn(
                Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "(Ljava/lang/String;)V", false);
        b.visitInsn(Opcodes.ATHROW);
        b.visitLabel(bNoThrow);
        b.visitInsn(Opcodes.ICONST_1);
        b.visitInsn(Opcodes.IRETURN);
        b.visitMaxs(0, 0);
        b.visitEnd();

        // Private gated continuation: c(Object, Object, Object)Z
        final MethodVisitor c = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "c", CONT_DESC, null, null);
        c.visitCode();
        c.visitVarInsn(Opcodes.ALOAD, 0);
        c.visitLdcInsn("model");
        c.visitInsn(Opcodes.ICONST_0);
        c.visitVarInsn(Opcodes.ALOAD, 1);
        c.visitMethodInsn(Opcodes.INVOKESPECIAL, OWNER, "a", GATED_CHOOSER_DESC, false);
        final Label cHasFile = new Label();
        c.visitJumpInsn(Opcodes.IFNONNULL, cHasFile);
        c.visitInsn(Opcodes.ICONST_0);
        c.visitInsn(Opcodes.IRETURN);
        c.visitLabel(cHasFile);
        c.visitInsn(Opcodes.ICONST_1);
        c.visitInsn(Opcodes.IRETURN);
        c.visitMaxs(0, 0);
        c.visitEnd();

        if (includeEntry) {
            // Public entry: a(Object, Object, Object)V (early abort, or try { b/c } catch (Throwable) {})
            final MethodVisitor a = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "a", ENTRY_DESC, null, null);
            a.visitCode();
            final Label notEarly = new Label();
            a.visitLdcInsn("early-abort");
            a.visitVarInsn(Opcodes.ALOAD, 1);
            a.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "equals", "(Ljava/lang/Object;)Z", false);
            a.visitJumpInsn(Opcodes.IFEQ, notEarly);
            a.visitInsn(Opcodes.RETURN);
            a.visitLabel(notEarly);

            final Label tryStart = new Label();
            final Label tryEnd = new Label();
            final Label catchBlock = new Label();
            final Label done = new Label();
            a.visitTryCatchBlock(tryStart, tryEnd, catchBlock, "java/lang/Throwable");
            a.visitLabel(tryStart);
            final Label callB = new Label();
            a.visitLdcInsn("gated-ok");
            a.visitVarInsn(Opcodes.ALOAD, 1);
            a.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "equals", "(Ljava/lang/Object;)Z", false);
            a.visitJumpInsn(Opcodes.IFEQ, callB);
            a.visitVarInsn(Opcodes.ALOAD, 0);
            a.visitVarInsn(Opcodes.ALOAD, 1);
            a.visitVarInsn(Opcodes.ALOAD, 2);
            a.visitVarInsn(Opcodes.ALOAD, 3);
            a.visitMethodInsn(Opcodes.INVOKESPECIAL, OWNER, "c", CONT_DESC, false);
            a.visitInsn(Opcodes.POP);
            a.visitJumpInsn(Opcodes.GOTO, tryEnd);
            a.visitLabel(callB);
            a.visitVarInsn(Opcodes.ALOAD, 0);
            a.visitVarInsn(Opcodes.ALOAD, 1);
            a.visitVarInsn(Opcodes.ALOAD, 2);
            a.visitVarInsn(Opcodes.ALOAD, 3);
            a.visitMethodInsn(Opcodes.INVOKESPECIAL, OWNER, "b", CONT_DESC, false);
            a.visitInsn(Opcodes.POP);
            a.visitLabel(tryEnd);
            a.visitJumpInsn(Opcodes.GOTO, done);
            a.visitLabel(catchBlock);
            a.visitInsn(Opcodes.POP);
            a.visitLabel(done);
            a.visitInsn(Opcodes.RETURN);
            a.visitMaxs(0, 0);
            a.visitEnd();
        }

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class ByteArrayClassLoader extends ClassLoader {
        private ByteArrayClassLoader(final ClassLoader parent) {
            super(parent);
        }

        private Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
