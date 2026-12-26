package dev.turboism.adapter.cubism.optimization.export;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_SUPER;
import static org.objectweb.asm.Opcodes.ACONST_NULL;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.IFEQ;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.POP;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Verifies per-{@link ClassLoader} completion short-circuiting for single-target export structural
 * patchers ({@link EdgeAndDownscalePatcher} downscale branch and {@link ExportDiskWritePatcher}).
 */
final class ExportSingleTargetShortCircuitTest {

    private static final byte[] CORRUPT_CLASS_BYTES = new byte[] {0x00, 0x01, 0x02, 0x03};

    @Test
    void downscaleAndDiskWritePatchersShortCircuitSameLoaderWithoutParsingAndCompleteTransformer() throws Exception {
        final String downscaleTarget = "com/live2d/util/x/g";
        final String downscaleSibling = "com/live2d/util/y/g";
        final String diskWriteTarget = "com/live2d/cubism/doc/model/exporter/z";
        final String diskWriteSibling = "com/live2d/cubism/doc/model/exporter/w";

        final byte[] downscaleBytes = buildDownscaleClass(downscaleTarget);
        final byte[] diskWriteBytes = buildDiskWriteClass(diskWriteTarget);
        final RuntimeExportAccelerationTransformer transformer = new RuntimeExportAccelerationTransformer();

        try (URLClassLoader loaderA = new URLClassLoader(new URL[0], null);
                URLClassLoader loaderB = new URLClassLoader(new URL[0], null)) {
            assertFalse(transformer.isPrefixWorkComplete(loaderA));

            assertNotNull(transformer.transform(null, loaderA, downscaleTarget, null, null, downscaleBytes));
            assertTrue(EdgeAndDownscalePatcher.isDownscaleCompletedFor(loaderA));
            // Corrupt bytes prove ClassReader is never constructed for subsequent downscale candidates.
            assertNull(EdgeAndDownscalePatcher.patchDownscale(downscaleSibling, loaderA, CORRUPT_CLASS_BYTES));
            assertFalse(transformer.isPrefixWorkComplete(loaderA));

            assertNotNull(transformer.transform(null, loaderA, diskWriteTarget, null, null, diskWriteBytes));
            assertTrue(ExportDiskWritePatcher.isCompletedFor(loaderA));
            // Corrupt bytes prove ClassReader is never constructed for subsequent exporter classes.
            assertNull(ExportDiskWritePatcher.patch(diskWriteSibling, loaderA, CORRUPT_CLASS_BYTES));
            assertTrue(transformer.isPrefixWorkComplete(loaderA));

            // A different ClassLoader must remain isolated and still patch both targets.
            assertFalse(transformer.isPrefixWorkComplete(loaderB));
            assertNotNull(EdgeAndDownscalePatcher.patchDownscale(downscaleTarget, loaderB, downscaleBytes));
            assertNotNull(ExportDiskWritePatcher.patch(diskWriteTarget, loaderB, diskWriteBytes));
            assertTrue(transformer.isPrefixWorkComplete(loaderB));
        }
    }

    private static byte[] buildDownscaleClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, internalName, null, "java/lang/Object", null);

        final MethodVisitor downscale = cw.visitMethod(
                ACC_PUBLIC, OptimizationPersistenceHostNames.DOWNSCALE_METHOD, "(I[III[IIII)V", null, null);
        downscale.visitCode();
        downscale.visitInsn(RETURN);
        downscale.visitMaxs(0, 9);
        downscale.visitEnd();

        final MethodVisitor marker =
                cw.visitMethod(ACC_PUBLIC, "touch", "(Lcom/live2d/graphics/CWritableImage;)V", null, null);
        marker.visitCode();
        marker.visitInsn(RETURN);
        marker.visitMaxs(0, 2);
        marker.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] buildDiskWriteClass(final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_SUPER, internalName, null, "java/lang/Object", null);

        final MethodVisitor mv = cw.visitMethod(
                ACC_PUBLIC,
                OptimizationPersistenceHostNames.EXPORT_METHOD_NAME,
                OptimizationPersistenceHostNames.EXPORT_METHOD_DESC,
                null,
                null);
        mv.visitCode();
        final Label exit = new Label();
        mv.visitMethodInsn(INVOKESTATIC, "java/util/Collections", "emptyList", "()Ljava/util/List;", false);
        mv.visitInsn(POP);
        mv.visitInsn(0x03); // ICONST_0
        mv.visitJumpInsn(IFEQ, exit);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ACONST_NULL);
        mv.visitMethodInsn(
                INVOKEVIRTUAL,
                internalName,
                OptimizationPersistenceHostNames.BYTE_SINK_NAME,
                "(Ljava/io/File;[B)V",
                false);
        mv.visitLabel(exit);
        mv.visitInsn(RETURN);
        mv.visitMaxs(4, 6);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
