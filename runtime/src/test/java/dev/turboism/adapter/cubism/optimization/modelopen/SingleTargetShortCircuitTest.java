package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_STATIC;
import static org.objectweb.asm.Opcodes.ACC_SUPER;
import static org.objectweb.asm.Opcodes.ACONST_NULL;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.ICONST_0;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/**
 * Verifies per-{@link ClassLoader} completion short-circuiting for single-target model-open
 * structural patchers ({@link SaxBuilderFastPatcher}, {@link DirectTextureUploadPatcher}, and
 * {@link DeserializeGcElisionPatcher}).
 */
final class SingleTargetShortCircuitTest {

    private static final byte[] CORRUPT_CLASS_BYTES = new byte[] {0x00, 0x01, 0x02, 0x03};

    @Test
    void saxBuilderPatcherShortCircuitsSameLoaderWithoutParsingAndRemainsActiveForNewLoader() throws Exception {
        final String target = "com/live2d/util/x";
        final String sibling = "com/live2d/util/y";
        final byte[] targetBytes = buildSaxBuilderUtilClass(target);

        try (URLClassLoader loaderA = new URLClassLoader(new URL[0], null);
                URLClassLoader loaderB = new URLClassLoader(new URL[0], null)) {
            assertFalse(SaxBuilderFastPatcher.isCompletedFor(loaderA));
            assertNotNull(SaxBuilderFastPatcher.tryPatch(target, loaderA, targetBytes));
            assertTrue(SaxBuilderFastPatcher.isCompletedFor(loaderA));

            // Passing corrupt bytes proves ClassReader is never constructed after completion.
            assertNull(SaxBuilderFastPatcher.tryPatch(sibling, loaderA, CORRUPT_CLASS_BYTES));

            // A different ClassLoader must remain isolated and still patch normally.
            assertFalse(SaxBuilderFastPatcher.isCompletedFor(loaderB));
            assertNotNull(SaxBuilderFastPatcher.tryPatch(target, loaderB, targetBytes));
            assertTrue(SaxBuilderFastPatcher.isCompletedFor(loaderB));
        }
    }

    @Test
    void directTextureUploadPatcherShortCircuitsSameLoaderWithoutParsingAndRemainsActiveForNewLoader()
            throws Exception {
        final String target = "com/live2d/graphics3d/shader/FakeFactory";
        final String sibling = "com/live2d/graphics3d/shader/OtherShader";
        final byte[] targetBytes = buildTextureFactoryClass(target);

        try (URLClassLoader loaderA = new URLClassLoader(new URL[0], null);
                URLClassLoader loaderB = new URLClassLoader(new URL[0], null)) {
            assertFalse(DirectTextureUploadPatcher.isCompletedFor(loaderA));
            assertNotNull(DirectTextureUploadPatcher.tryPatch(target, loaderA, targetBytes));
            assertTrue(DirectTextureUploadPatcher.isCompletedFor(loaderA));

            // Passing corrupt bytes proves ClassReader is never constructed after completion.
            assertNull(DirectTextureUploadPatcher.tryPatch(sibling, loaderA, CORRUPT_CLASS_BYTES));

            // A different ClassLoader must still be patched.
            assertFalse(DirectTextureUploadPatcher.isCompletedFor(loaderB));
            assertNotNull(DirectTextureUploadPatcher.tryPatch(target, loaderB, targetBytes));
            assertTrue(DirectTextureUploadPatcher.isCompletedFor(loaderB));
        }
    }

    @Test
    void deserializeGcElisionAppCtrlShortCircuitsSameLoaderAndCompletesTransformerPrefixWork() throws Exception {
        final String appCtrlTarget = "com/live2d/cubism/appCtrlImpl/zz";
        final String appCtrlSibling = "com/live2d/cubism/appCtrlImpl/yy";
        final byte[] appCtrlBytes = buildAppCtrlClass(appCtrlTarget);
        final byte[] saxBytes = buildSaxBuilderUtilClass("com/live2d/util/q");
        final byte[] shaderBytes = buildTextureFactoryClass("com/live2d/graphics3d/shader/TexFactory");
        final ModelOpenAccelerationTransformer transformer = new ModelOpenAccelerationTransformer();

        try (URLClassLoader loaderA = new URLClassLoader(new URL[0], null);
                URLClassLoader loaderB = new URLClassLoader(new URL[0], null)) {
            assertFalse(transformer.isPrefixWorkComplete(loaderA));

            assertNotNull(transformer.transform(loaderA, appCtrlTarget, null, null, appCtrlBytes));
            assertTrue(DeserializeGcElisionPatcher.isAppCtrlCompletedFor(loaderA));
            // Corrupt bytes prove ClassReader is not constructed for subsequent appCtrlImpl classes.
            assertNull(DeserializeGcElisionPatcher.tryPatch(appCtrlSibling, loaderA, CORRUPT_CLASS_BYTES));
            assertFalse(transformer.isPrefixWorkComplete(loaderA));

            assertNotNull(transformer.transform(loaderA, "com/live2d/util/q", null, null, saxBytes));
            assertFalse(transformer.isPrefixWorkComplete(loaderA));

            assertNotNull(
                    transformer.transform(loaderA, "com/live2d/graphics3d/shader/TexFactory", null, null, shaderBytes));
            assertTrue(transformer.isPrefixWorkComplete(loaderA));

            // New ClassLoader remains isolated and uncompleted.
            assertFalse(transformer.isPrefixWorkComplete(loaderB));
            assertNotNull(DeserializeGcElisionPatcher.tryPatch(appCtrlTarget, loaderB, appCtrlBytes));
        }
    }

    private static byte[] buildSaxBuilderUtilClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "parse", "()Lorg/jdom/Document;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, "org/jdom/input/SAXBuilder");
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESPECIAL, "org/jdom/input/SAXBuilder", "<init>", "()V", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, "org/jdom/input/SAXBuilder", "build", "()Lorg/jdom/Document;", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildTextureFactoryClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, internalName, null, "java/lang/Object", null);
        final MethodVisitor flagged = cw.visitMethod(
                ACC_PUBLIC,
                DirectTextureUploadPatcher.FLAGGED_METHOD_NAME,
                DirectTextureUploadPatcher.FLAGGED_METHOD_DESC,
                null,
                null);
        flagged.visitCode();
        flagged.visitInsn(ICONST_0);
        flagged.visitInsn(IRETURN);
        flagged.visitMaxs(1, 7);
        flagged.visitEnd();

        final MethodVisitor mipmap = cw.visitMethod(
                ACC_PUBLIC,
                DirectTextureUploadPatcher.MIPMAP_METHOD_NAME,
                DirectTextureUploadPatcher.MIPMAP_METHOD_DESC,
                null,
                null);
        mipmap.visitCode();
        mipmap.visitInsn(ACONST_NULL);
        mipmap.visitInsn(ARETURN);
        mipmap.visitMaxs(1, 6);
        mipmap.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildAppCtrlClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, internalName, null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(
                ACC_PUBLIC,
                DeserializeGcElisionPatcher.MODELING_DOC_OPEN_METHOD_NAME,
                DeserializeGcElisionPatcher.MODELING_DOC_OPEN_METHOD_DESC,
                null,
                null);
        mv.visitCode();
        mv.visitMethodInsn(INVOKESTATIC, "java/lang/System", "gc", "()V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 6);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
