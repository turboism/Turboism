package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class ModelingGuideNativeMethodTransformerTest {

    @Test
    void weavesGuideDrawSnapDragAndInputHooks() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final ClassLoader loader = getClass().getClassLoader();
        final ModelingGuideNativeMethodTransformer transformer =
                new ModelingGuideNativeMethodTransformer(profile, loader, null, ignored -> {});

        final byte[] guideOwner =
                transformer.transform(null, loader, profile.guideOwner(), null, null, guideOwnerFixture(profile));
        assertNotNull(guideOwner);
        assertContains(guideOwner, "contextAttached");
        assertContains(guideOwner, "beforeGuidePass");
        assertContains(guideOwner, "guideLineDraw");

        final byte[] snapOwner =
                transformer.transform(null, loader, profile.snapOwner(), null, null, snapFixture(profile));
        assertNotNull(snapOwner);
        assertContains(snapOwner, "snapToAngledGuides");

        final byte[] dragOwner =
                transformer.transform(null, loader, profile.dragDeltaOwner(), null, null, dragFixture(profile));
        assertNotNull(dragOwner);
        assertContains(dragOwner, "constrainDelta");

        final byte[] inputOwner = transformer.transform(
                null, loader, ModelingGuideHostProfile.inputOwner(), null, null, inputFixture(profile));
        assertNotNull(inputOwner);
        assertContains(inputOwner, "guideAxisInput");

        assertEquals(ModelingGuideNativeMethodTransformer.Outcome.TARGET_TRANSFORMED, transformer.outcome());
        assertEquals(
                java.util.Set.of(
                        profile.guideOwner(),
                        profile.snapOwner(),
                        profile.dragDeltaOwner(),
                        ModelingGuideHostProfile.inputOwner()),
                transformer.transformedOwners());
    }

    @Test
    void rejectsAnUnreviewedMethodShapeWithoutPartialTransformation() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final ClassLoader loader = getClass().getClassLoader();
        final ModelingGuideNativeMethodTransformer transformer =
                new ModelingGuideNativeMethodTransformer(profile, loader, null, ignored -> {});
        assertNull(
                transformer.transform(null, loader, profile.snapOwner(), null, null, emptyClass(profile.snapOwner())));
        assertEquals(ModelingGuideNativeMethodTransformer.Outcome.METHOD_SHAPE_MISMATCH, transformer.outcome());
        assertTrue(transformer.transformedOwners().isEmpty());
    }

    private static byte[] guideOwnerFixture(final ModelingGuideHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(
                Opcodes.V1_8,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                profile.guideOwner(),
                null,
                "java/lang/Object",
                null);
        final String contextDescriptor = profile.contextAttachDescriptor();
        final MethodVisitor attach =
                writer.visitMethod(Opcodes.ACC_PUBLIC, profile.contextAttachMethod(), contextDescriptor, null, null);
        attach.visitCode();
        attach.visitInsn(Opcodes.RETURN);
        attach.visitMaxs(0, 0);
        attach.visitEnd();

        final MethodVisitor pass =
                writer.visitMethod(Opcodes.ACC_PRIVATE, profile.guidePassMethod(), "()V", null, null);
        pass.visitCode();
        pass.visitInsn(Opcodes.RETURN);
        pass.visitMaxs(0, 0);
        pass.visitEnd();

        final MethodVisitor draw = writer.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                profile.guideDrawMethod(),
                profile.guideDrawDescriptor(),
                null,
                null);
        draw.visitCode();
        emitDrawCall(draw, profile);
        emitDrawCall(draw, profile);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void emitDrawCall(final MethodVisitor visitor, final ModelingGuideHostProfile profile) {
        visitor.visitVarInsn(Opcodes.ALOAD, 1);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.FCONST_0);
        visitor.visitInsn(Opcodes.FCONST_0);
        visitor.visitInsn(Opcodes.ICONST_0);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                profile.drawerClass(),
                profile.drawLineMethod(),
                profile.drawLineDescriptor(),
                false);
    }

    private static byte[] snapFixture(final ModelingGuideHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, profile.snapOwner(), null, "java/lang/Object", null);
        final MethodVisitor visitor =
                writer.visitMethod(Opcodes.ACC_PUBLIC, profile.snapMethod(), profile.snapDescriptor(), null, null);
        visitor.visitCode();
        visitor.visitInsn(Opcodes.RETURN);
        visitor.visitMaxs(0, 0);
        visitor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] dragFixture(final ModelingGuideHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, profile.dragDeltaOwner(), null, "java/lang/Object", null);
        final MethodVisitor visitor = writer.visitMethod(
                Opcodes.ACC_PUBLIC, profile.dragDeltaMethod(), profile.dragDeltaDescriptor(), null, null);
        visitor.visitCode();
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.ARETURN);
        visitor.visitMaxs(0, 0);
        visitor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] inputFixture(final ModelingGuideHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(
                Opcodes.V1_8,
                Opcodes.ACC_PUBLIC,
                ModelingGuideHostProfile.inputOwner(),
                null,
                "java/lang/Object",
                null);
        final MethodVisitor visitor = writer.visitMethod(
                Opcodes.ACC_PUBLIC,
                ModelingGuideHostProfile.inputMethod(),
                ModelingGuideHostProfile.inputDescriptor(),
                null,
                null);
        visitor.visitCode();
        visitor.visitInsn(Opcodes.RETURN);
        visitor.visitMaxs(0, 0);
        visitor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] emptyClass(final String internalName) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void assertContains(final byte[] bytes, final String marker) {
        assertTrue(new String(bytes, StandardCharsets.ISO_8859_1).contains(marker), marker);
    }
}
