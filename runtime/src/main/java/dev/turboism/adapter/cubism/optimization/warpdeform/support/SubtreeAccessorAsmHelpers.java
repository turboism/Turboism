package dev.turboism.adapter.cubism.optimization.warpdeform.support;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Low-level ASM bytecode emission helpers for compiled warp-deformer host accessors.
 */
public final class SubtreeAccessorAsmHelpers {

    private static final String OBJECT_INTERNAL = "java/lang/Object";
    private static final String OBJECT_CTORS_DESC = "()V";
    private static final String DESC_OBJ_VOID = "(Ljava/lang/Object;)V";
    private static final String DESC_OBJ_OBJ_VOID = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String DESC_OBJ_INT_VOID = "(Ljava/lang/Object;I)V";
    private static final String DESC_OBJ_BOOL_VOID = "(Ljava/lang/Object;Z)V";
    private static final String DESC_OBJ_FLOAT_VOID = "(Ljava/lang/Object;F)V";
    private static final String DESC_OBJ_LONG_VOID = "(Ljava/lang/Object;J)V";

    private SubtreeAccessorAsmHelpers() {}

    /**
     * Emits a public no-arg constructor delegating to {@code java.lang.Object.<init>}.
     *
     * @param cw target class writer
     */
    public static void emitDefaultConstructor(final ClassWriter cw) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", OBJECT_CTORS_DESC, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT_INTERNAL, "<init>", OBJECT_CTORS_DESC, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits a single float-color channel copy from {@code srcSlot} into {@code dstSlot}.
     *
     * @param mv method visitor
     * @param floatColorOwner internal class name of the host float color type
     * @param dstSlot destination local variable slot
     * @param srcSlot source local variable slot
     * @param getter channel getter method name
     * @param setter channel setter method name
     */
    public static void emitColorChannelCopy(
            final MethodVisitor mv,
            final String floatColorOwner,
            final int dstSlot,
            final int srcSlot,
            final String getter,
            final String setter) {
        mv.visitVarInsn(Opcodes.ALOAD, dstSlot);
        mv.visitVarInsn(Opcodes.ALOAD, srcSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, getter, "()F", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, setter, "(F)V", false);
    }

    /**
     * Emits RGBA multiply color composition into {@code dstSlot}.
     *
     * @param mv method visitor
     * @param floatColorOwner internal class name of the host float color type
     * @param dstSlot destination local variable slot
     * @param localSlot local color slot
     * @param parentSlot parent color slot
     */
    public static void emitMultiplyFloatColor(
            final MethodVisitor mv,
            final String floatColorOwner,
            final int dstSlot,
            final int localSlot,
            final int parentSlot) {
        emitColorChannelCopy(mv, floatColorOwner, dstSlot, localSlot, "getA", "setA");
        emitColorChannelMultiply(mv, floatColorOwner, dstSlot, localSlot, parentSlot, "getR", "setR");
        emitColorChannelMultiply(mv, floatColorOwner, dstSlot, localSlot, parentSlot, "getG", "setG");
        emitColorChannelMultiply(mv, floatColorOwner, dstSlot, localSlot, parentSlot, "getB", "setB");
    }

    private static void emitColorChannelMultiply(
            final MethodVisitor mv,
            final String floatColorOwner,
            final int dstSlot,
            final int localSlot,
            final int parentSlot,
            final String getter,
            final String setter) {
        mv.visitVarInsn(Opcodes.ALOAD, dstSlot);
        mv.visitVarInsn(Opcodes.ALOAD, localSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, getter, "()F", false);
        mv.visitVarInsn(Opcodes.ALOAD, parentSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, getter, "()F", false);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, setter, "(F)V", false);
    }

    /**
     * Emits RGBA screen color composition into {@code dstSlot}.
     *
     * @param mv method visitor
     * @param floatColorOwner internal class name of the host float color type
     * @param dstSlot destination local variable slot
     * @param localSlot local color slot
     * @param parentSlot parent color slot
     */
    public static void emitScreenFloatColor(
            final MethodVisitor mv,
            final String floatColorOwner,
            final int dstSlot,
            final int localSlot,
            final int parentSlot) {
        emitColorChannelCopy(mv, floatColorOwner, dstSlot, localSlot, "getA", "setA");
        emitColorChannelScreen(mv, floatColorOwner, dstSlot, localSlot, parentSlot, "getR", "setR");
        emitColorChannelScreen(mv, floatColorOwner, dstSlot, localSlot, parentSlot, "getG", "setG");
        emitColorChannelScreen(mv, floatColorOwner, dstSlot, localSlot, parentSlot, "getB", "setB");
    }

    private static void emitColorChannelScreen(
            final MethodVisitor mv,
            final String floatColorOwner,
            final int dstSlot,
            final int localSlot,
            final int parentSlot,
            final String getter,
            final String setter) {
        // (l + p) - (l * p) preserving IEEE 754 float order
        mv.visitVarInsn(Opcodes.ALOAD, dstSlot);
        mv.visitVarInsn(Opcodes.ALOAD, localSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, getter, "()F", false);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, parentSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, getter, "()F", false);
        mv.visitInsn(Opcodes.DUP_X1);
        mv.visitInsn(Opcodes.FADD);
        mv.visitInsn(Opcodes.DUP_X2);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitInsn(Opcodes.FSUB);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, floatColorOwner, setter, "(F)V", false);
    }

    /**
     * Emits a unary virtual invocation returning a reference.
     *
     * @param cw class writer
     * @param name generated method name
     * @param desc generated method descriptor
     * @param owner target owner internal name
     * @param targetMethod target method name
     * @param targetDesc target method descriptor
     */
    public static void emitUnaryVirtual(
            final ClassWriter cw,
            final String name,
            final String desc,
            final String owner,
            final String targetMethod,
            final String targetDesc) {
        emitUnaryVirtual(cw, name, desc, owner, targetMethod, targetDesc, Opcodes.ARETURN);
    }

    /**
     * Emits a unary virtual invocation with an explicit return opcode.
     *
     * @param cw class writer
     * @param name generated method name
     * @param desc generated method descriptor
     * @param owner target owner internal name
     * @param targetMethod target method name
     * @param targetDesc target method descriptor
     * @param returnOpcode JVM return opcode
     */
    public static void emitUnaryVirtual(
            final ClassWriter cw,
            final String name,
            final String desc,
            final String owner,
            final String targetMethod,
            final String targetDesc,
            final int returnOpcode) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, targetDesc, false);
        mv.visitInsn(returnOpcode);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits a binary virtual invocation returning a reference.
     *
     * @param cw class writer
     * @param name generated method name
     * @param desc generated method descriptor
     * @param owner target owner internal name
     * @param targetMethod target method name
     * @param targetDesc target method descriptor
     * @param argType second parameter internal class name
     */
    public static void emitBinaryVirtual(
            final ClassWriter cw,
            final String name,
            final String desc,
            final String owner,
            final String targetMethod,
            final String targetDesc,
            final String argType) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, argType);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, targetDesc, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits a binary void virtual invocation with {@code (Object, Object)V} signature.
     *
     * @param cw class writer
     * @param name generated method name
     * @param owner target owner internal name
     * @param targetMethod target method name
     * @param targetDesc target method descriptor
     * @param argType optional second parameter internal class name to checkcast
     */
    public static void emitBinaryVoidVirtual(
            final ClassWriter cw,
            final String name,
            final String owner,
            final String targetMethod,
            final String targetDesc,
            final String argType) {
        emitBinaryVoidVirtual(cw, name, DESC_OBJ_OBJ_VOID, owner, targetMethod, targetDesc, argType);
    }

    /**
     * Emits a binary void virtual invocation with a custom descriptor.
     *
     * @param cw class writer
     * @param name generated method name
     * @param methodDesc generated method descriptor
     * @param owner target owner internal name
     * @param targetMethod target method name
     * @param targetDesc target method descriptor
     * @param argType optional second parameter internal class name to checkcast
     */
    public static void emitBinaryVoidVirtual(
            final ClassWriter cw,
            final String name,
            final String methodDesc,
            final String owner,
            final String targetMethod,
            final String targetDesc,
            final String argType) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, methodDesc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        if (argType != null) {
            mv.visitTypeInsn(Opcodes.CHECKCAST, argType);
        }
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, targetDesc, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits a unary void virtual invocation.
     *
     * @param cw class writer
     * @param name generated method name
     * @param owner target owner internal name
     * @param targetMethod target method name
     * @param desc target method descriptor
     */
    public static void emitVoidVirtual(
            final ClassWriter cw, final String name, final String owner, final String targetMethod, final String desc) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, DESC_OBJ_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, desc, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits an {@code int} setter virtual invocation.
     *
     * @param cw class writer
     * @param name generated method name
     * @param owner target owner internal name
     * @param targetMethod target method name
     */
    public static void emitSetterIntVirtual(
            final ClassWriter cw, final String name, final String owner, final String targetMethod) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, DESC_OBJ_INT_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, "(I)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits a {@code boolean} setter virtual invocation.
     *
     * @param cw class writer
     * @param name generated method name
     * @param owner target owner internal name
     * @param targetMethod target method name
     */
    public static void emitSetterBoolVirtual(
            final ClassWriter cw, final String name, final String owner, final String targetMethod) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, DESC_OBJ_BOOL_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, "(Z)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits a {@code float} setter virtual invocation.
     *
     * @param cw class writer
     * @param name generated method name
     * @param owner target owner internal name
     * @param targetMethod target method name
     */
    public static void emitSetterFloatVirtual(
            final ClassWriter cw, final String name, final String owner, final String targetMethod) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, DESC_OBJ_FLOAT_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitVarInsn(Opcodes.FLOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, "(F)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /**
     * Emits a {@code long} setter virtual invocation.
     *
     * @param cw class writer
     * @param name generated method name
     * @param owner target owner internal name
     * @param targetMethod target method name
     */
    public static void emitSetterLongVirtual(
            final ClassWriter cw, final String name, final String owner, final String targetMethod) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, DESC_OBJ_LONG_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, owner);
        mv.visitVarInsn(Opcodes.LLOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, targetMethod, "(J)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
