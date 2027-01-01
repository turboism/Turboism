package dev.turboism.adapter.cubism.optimization.physics;

import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Reusable ASM bytecode sequence helpers shared across {@link PhysicsMethodEmitters}.
 */
final class PhysicsMethodEmitterSupport {

    private static final String MATH_OWNER = "java/lang/Math";
    private static final String SINGLETON_FIELD = PhysicsAccelerationTarget.MATH_SINGLETON_FIELD;
    private static final String VECTOR_X_METHOD = "getX";
    private static final String VECTOR_Y_METHOD = "getY";
    private static final String SET_X_METHOD = "setX";
    private static final String SET_Y_METHOD = "setY";
    private static final String INIT_METHOD = "<init>";

    private static final String VOID_FF_DESC = "(FF)V";
    private static final String F_VOID_DESC = "()F";
    private static final String F_SET_DESC = "(F)V";
    private static final String BOOL_VOID_DESC = "()Z";
    private static final String DD_D_DESC = "(DD)D";
    private static final String D_D_DESC = "(D)D";
    private static final String WRAP_FF_DESC = "(FF)F";
    private static final int ZERO_I = 0;

    private PhysicsMethodEmitterSupport() {}

    static void emitInputCase(
            final MethodVisitor mv,
            final String owner,
            final int lInput,
            final int accSlot,
            final int lWeight,
            final int lParam,
            final String kindPrefix,
            final Label startLabel,
            final Label nextLabel) {
        mv.visitLabel(startLabel);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ALOAD, lInput);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                PhysicsAccelerationTarget.INPUT_OWNER,
                "getSource",
                "()Lcom/live2d/type/CParameterGuid;",
                false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                owner,
                PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                PhysicsAccelerationTarget.FIND_PARAMETER_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, lParam);
        mv.visitVarInsn(Opcodes.ALOAD, lParam);
        mv.visitJumpInsn(Opcodes.IFNULL, nextLabel);

        mv.visitVarInsn(Opcodes.FLOAD, accSlot);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, lParam);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                PhysicsAccelerationTarget.SETTINGS_SOURCE_OWNER,
                "getNormalized" + kindPrefix + "ValueMin",
                F_VOID_DESC,
                false);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                PhysicsAccelerationTarget.SETTINGS_SOURCE_OWNER,
                "getNormalized" + kindPrefix + "ValueMax",
                F_VOID_DESC,
                false);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                PhysicsAccelerationTarget.SETTINGS_SOURCE_OWNER,
                "getNormalized" + kindPrefix + "DefaultValue",
                F_VOID_DESC,
                false);
        mv.visitVarInsn(Opcodes.ALOAD, lInput);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.INPUT_OWNER, "isReverse", BOOL_VOID_DESC, false);
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                owner,
                PhysicsAccelerationTarget.TARGET_METHOD_NAME,
                PhysicsAccelerationTarget.APPLY_INPUT_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.FLOAD, lWeight);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitInsn(Opcodes.FADD);
        mv.visitVarInsn(Opcodes.FSTORE, accSlot);
        mv.visitJumpInsn(Opcodes.GOTO, nextLabel);
    }

    static void emitOutputLinearCase(
            final MethodVisitor mv,
            final int lOut,
            final int dirSlot,
            final int valSlot,
            final Label startLabel,
            final Label doneLabel) {
        mv.visitLabel(startLabel);
        mv.visitVarInsn(Opcodes.FLOAD, dirSlot);
        mv.visitVarInsn(Opcodes.FSTORE, valSlot);
        emitMaybeReverse(mv, lOut, valSlot);
        mv.visitJumpInsn(Opcodes.GOTO, doneLabel);
    }

    static void emitMaybeReverse(final MethodVisitor mv, final int lOut, final int valSlot) {
        final Label keep = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, lOut);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.OUTPUT_OWNER, "isReverse", BOOL_VOID_DESC, false);
        mv.visitJumpInsn(Opcodes.IFEQ, keep);
        mv.visitVarInsn(Opcodes.FLOAD, valSlot);
        mv.visitInsn(Opcodes.ICONST_M1);
        mv.visitInsn(Opcodes.I2F);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitVarInsn(Opcodes.FSTORE, valSlot);
        mv.visitLabel(keep);
    }

    static void emitVectorAngleDiff(
            final MethodVisitor mv, final String mathOwner, final String mathDesc, final int v1Slot, final int v2Slot) {
        mv.visitFieldInsn(Opcodes.GETSTATIC, mathOwner, SINGLETON_FIELD, mathDesc);
        mv.visitVarInsn(Opcodes.ALOAD, v1Slot);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.VECTOR2_OWNER, VECTOR_Y_METHOD, F_VOID_DESC, false);
        mv.visitInsn(Opcodes.F2D);
        mv.visitVarInsn(Opcodes.ALOAD, v1Slot);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.VECTOR2_OWNER, VECTOR_X_METHOD, F_VOID_DESC, false);
        mv.visitInsn(Opcodes.F2D);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, MATH_OWNER, "atan2", DD_D_DESC, false);
        mv.visitInsn(Opcodes.D2F);
        mv.visitVarInsn(Opcodes.ALOAD, v2Slot);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.VECTOR2_OWNER, VECTOR_Y_METHOD, F_VOID_DESC, false);
        mv.visitInsn(Opcodes.F2D);
        mv.visitVarInsn(Opcodes.ALOAD, v2Slot);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.VECTOR2_OWNER, VECTOR_X_METHOD, F_VOID_DESC, false);
        mv.visitInsn(Opcodes.F2D);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, MATH_OWNER, "atan2", DD_D_DESC, false);
        mv.visitInsn(Opcodes.D2F);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                mathOwner,
                PhysicsAccelerationTarget.MATH_WRAP_ANGLE_METHOD,
                WRAP_FF_DESC,
                false);
    }

    static void emitNormalizePair(final MethodVisitor mv, final int xSlot, final int ySlot, final int lenSqSlot) {
        final Label skipNorm = new Label();
        mv.visitVarInsn(Opcodes.FLOAD, xSlot);
        mv.visitVarInsn(Opcodes.FLOAD, xSlot);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitVarInsn(Opcodes.FLOAD, ySlot);
        mv.visitVarInsn(Opcodes.FLOAD, ySlot);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitInsn(Opcodes.FADD);
        mv.visitVarInsn(Opcodes.FSTORE, lenSqSlot);
        mv.visitVarInsn(Opcodes.FLOAD, lenSqSlot);
        mv.visitInsn(Opcodes.F2D);
        mv.visitInsn(Opcodes.DCONST_0);
        mv.visitInsn(Opcodes.DCMPL);
        mv.visitJumpInsn(Opcodes.IFLE, skipNorm);
        mv.visitInsn(Opcodes.FCONST_1);
        mv.visitVarInsn(Opcodes.FLOAD, lenSqSlot);
        mv.visitInsn(Opcodes.F2D);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, MATH_OWNER, "sqrt", D_D_DESC, false);
        mv.visitInsn(Opcodes.D2F);
        mv.visitInsn(Opcodes.FDIV);
        mv.visitVarInsn(Opcodes.FSTORE, lenSqSlot);
        mv.visitVarInsn(Opcodes.FLOAD, xSlot);
        mv.visitVarInsn(Opcodes.FLOAD, lenSqSlot);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitVarInsn(Opcodes.FSTORE, xSlot);
        mv.visitVarInsn(Opcodes.FLOAD, ySlot);
        mv.visitVarInsn(Opcodes.FLOAD, lenSqSlot);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitVarInsn(Opcodes.FSTORE, ySlot);
        mv.visitLabel(skipNorm);
    }

    static void emitRejectIfEqual(
            final MethodVisitor mv,
            final int candidateSlot,
            final Label rejectLabel,
            final int s0,
            final int s1,
            final int s2,
            final int s3,
            final int s4,
            final int s5,
            final int s6) {
        final int[] slots = {s0, s1, s2, s3, s4, s5, s6};
        for (final int s : slots) {
            if (s < ZERO_I) {
                continue;
            }
            mv.visitVarInsn(Opcodes.ALOAD, candidateSlot);
            mv.visitVarInsn(Opcodes.ALOAD, s);
            mv.visitJumpInsn(Opcodes.IF_ACMPEQ, rejectLabel);
        }
    }

    static void emitWriteVectorInPlace(final MethodVisitor mv, final int vecSlot, final int xSlot, final int ySlot) {
        mv.visitVarInsn(Opcodes.ALOAD, vecSlot);
        mv.visitVarInsn(Opcodes.FLOAD, xSlot);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.VECTOR2_OWNER, SET_X_METHOD, F_SET_DESC, false);
        mv.visitVarInsn(Opcodes.ALOAD, vecSlot);
        mv.visitVarInsn(Opcodes.FLOAD, ySlot);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, PhysicsAccelerationTarget.VECTOR2_OWNER, SET_Y_METHOD, F_SET_DESC, false);
    }

    static void emitNewVector(final MethodVisitor mv, final int xSlot, final int ySlot) {
        mv.visitTypeInsn(Opcodes.NEW, PhysicsAccelerationTarget.VECTOR2_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.FLOAD, xSlot);
        mv.visitVarInsn(Opcodes.FLOAD, ySlot);
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, PhysicsAccelerationTarget.VECTOR2_OWNER, INIT_METHOD, VOID_FF_DESC, false);
    }
}
