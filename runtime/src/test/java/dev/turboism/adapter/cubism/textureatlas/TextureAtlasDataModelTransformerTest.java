package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class TextureAtlasDataModelTransformerTest {

    private static final String OWNER =
            "com/live2d/cubism/doc/modeling/ui/atlasEditor/modelImageList/TAE_ModelImageList";
    private static final String DATA_MODEL = "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/TAE_DataModel";
    private static final String DATA_MODEL_DESC = "L" + DATA_MODEL + ";";

    @Test
    void capturesOnlyAfterSuccessfulExactInitializationAndClearsOnClose() throws Exception {
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        final TextureAtlasDataModelTransformer transformer = new TextureAtlasDataModelTransformer(
                OWNER, "initGui", "()V", null, "getTaeDataModel", "()" + DATA_MODEL_DESC, capture.key());
        final byte[] transformed = transformer.transform(null, null, OWNER, null, null, fixtureClass());
        final FixtureLoader loader = new FixtureLoader(null);
        final Class<?> dataModelType = loader.define(DATA_MODEL.replace('/', '.'), dataModelClass());
        final Class<?> type = loader.define(OWNER.replace('/', '.'), transformed);
        final Object instance = type.getConstructor().newInstance();
        final Object dataModel = type.getField("dataModel").get(instance);
        try {
            type.getMethod("initGui").invoke(instance);
            assertSame(dataModel, capture.current().orElseThrow());

            final Object replacement = dataModelType.getConstructor().newInstance();
            type.getField("dataModel").set(instance, replacement);
            type.getField("fail").setBoolean(instance, true);
            org.junit.jupiter.api.Assertions.assertThrows(
                    InvocationTargetException.class,
                    () -> type.getMethod("initGui").invoke(instance));
            assertSame(dataModel, capture.current().orElseThrow());

            capture.close();
            assertTrue(capture.current().isEmpty());
        } finally {
            capture.close();
        }
    }

    @Test
    void rejectsMismatchedDataModelGetterSelectorFailClosed() {
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        try {
            final TextureAtlasDataModelTransformer mismatched = new TextureAtlasDataModelTransformer(
                    OWNER, "initGui", "()V", null, "wrongGetter", "()" + DATA_MODEL_DESC, capture.key());
            org.junit.jupiter.api.Assertions.assertNull(
                    mismatched.transform(null, null, OWNER, null, null, fixtureClass()));
        } finally {
            capture.close();
        }
    }

    private static byte[] dataModelClass() {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, DATA_MODEL, null, "java/lang/Object", null);
        final MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] fixtureClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, OWNER, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC, "dataModel", DATA_MODEL_DESC, null, null)
                .visitEnd();
        writer.visitField(Opcodes.ACC_PUBLIC, "fail", "Z", null, null).visitEnd();
        final MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitTypeInsn(Opcodes.NEW, DATA_MODEL);
        constructor.visitInsn(Opcodes.DUP);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, DATA_MODEL, "<init>", "()V", false);
        constructor.visitFieldInsn(Opcodes.PUTFIELD, OWNER, "dataModel", DATA_MODEL_DESC);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();

        final MethodVisitor getter =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "getTaeDataModel", "()" + DATA_MODEL_DESC, null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, OWNER, "dataModel", DATA_MODEL_DESC);
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(0, 0);
        getter.visitEnd();

        final MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "initGui", "()V", null, null);
        init.visitCode();
        final org.objectweb.asm.Label success = new org.objectweb.asm.Label();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitFieldInsn(Opcodes.GETFIELD, OWNER, "fail", "Z");
        init.visitJumpInsn(Opcodes.IFEQ, success);
        init.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
        init.visitInsn(Opcodes.DUP);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/IllegalStateException", "<init>", "()V", false);
        init.visitInsn(Opcodes.ATHROW);
        init.visitLabel(success);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static final class FixtureLoader extends ClassLoader {
        private FixtureLoader(final ClassLoader parent) {
            super(parent);
        }

        private Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
