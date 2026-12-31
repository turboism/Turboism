package dev.turboism.adapter.cubism.optimization.geometry;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.core.reflect.HostAccessorFactory;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * IEEE-754-exact local matrix math and hidden-class host transform accessor compiler for
 * {@link MatrixScratchBridge}.
 */
final class MatrixScratchAccessorEmitter {

    private static final String ENTITY_OWNER = "com/live2d/graphics3d/entity/GEntity";
    private static final String VECTOR3_OWNER = "com/live2d/graphics3d/type/GVector3";
    private static final String GET_ENTITY_METHOD = "getEntity";
    private static final String GET_ENTITY_DESCRIPTOR = "()L" + ENTITY_OWNER + ";";
    private static final String GET_PARENT_METHOD = "getParentEntity";
    private static final String GET_PARENT_DESCRIPTOR = "()L" + ENTITY_OWNER + ";";
    private static final String GET_TRANSFORM_METHOD = "getTransform";
    private static final String GET_TRANSFORM_DESCRIPTOR = "()L" + MatrixScratchTransformer.OWNER + ";";
    private static final String GET_POSITION_METHOD = "getPosition";
    private static final String GET_EULER_METHOD = "getEulerAngles";
    private static final String GET_SCALE_METHOD = "getScale";
    private static final String VECTOR3_DESCRIPTOR = "()L" + VECTOR3_OWNER + ";";
    private static final String STATIC_MATRIX_FIELD = hostSymbol("gTransform.internalStaticMatrixLocalToParentField");
    private static final String STATIC_MATRIX_DESCRIPTOR = "L" + MatrixScratchTransformer.MATRIX + ";";
    private static final String MATRIX_CONSTRUCTOR_DESCRIPTOR = "()V";
    private static final String MATRIX_DATA_METHOD = OptimizationMeshHostNames.MATRIX_DATA_METHOD;
    private static final String MATRIX_DATA_DESCRIPTOR = "()[F";
    private static final String VECTOR_X_METHOD = "getX";
    private static final String VECTOR_Y_METHOD = "getY";
    private static final String VECTOR_Z_METHOD = "getZ";
    private static final String FLOAT_GETTER_DESCRIPTOR = "()F";

    private static final String OBJECT_INTERNAL = "java/lang/Object";
    private static final String OBJECT_ARRAY_DESCRIPTOR = "[Ljava/lang/Object;";
    private static final String INT_ARRAY_INTERNAL = "[I";
    private static final String VAR_HANDLE_INTERNAL = "java/lang/invoke/VarHandle";
    private static final String VAR_HANDLE_DESCRIPTOR = "L" + VAR_HANDLE_INTERNAL + ";";
    private static final String FLOAT_INTERNAL = "java/lang/Float";
    private static final String FLOAT_TO_RAW_BITS_METHOD = "floatToRawIntBits";
    private static final String FLOAT_TO_RAW_BITS_DESCRIPTOR = "(F)I";
    private static final String CONSTRUCTOR_NAME = "<init>";
    private static final String VOID_DESCRIPTOR = "()V";
    private static final String BI_PREDICATE_INTERNAL = "java/util/function/BiPredicate";
    private static final String BI_FUNCTION_INTERNAL = "java/util/function/BiFunction";
    private static final String CONSUMER_INTERNAL = "java/util/function/Consumer";
    private static final String ACCESSOR_VAR_FIELD = "STATIC_MATRIX";
    private static final String READ_NODE_METHOD = "readNode";
    private static final String READ_NODE_DESCRIPTOR =
            "(L" + MatrixScratchTransformer.OWNER + ";" + OBJECT_ARRAY_DESCRIPTOR + ")Z";

    private static final float DEGREES_TO_RADIANS = (float) (Math.PI / 180.0);
    private static final float ZERO_F = 0.0f;
    private static final float ONE_F = 1.0f;
    private static final int MATRIX_DIM = 4;
    private static final int COL_0_OFFSET = 0;
    private static final int COL_1_OFFSET = 4;
    private static final int COL_2_OFFSET = 8;
    private static final int COL_3_OFFSET = 12;
    private static final int ROW_0 = 0;
    private static final int ROW_1 = 1;
    private static final int ROW_2 = 2;
    private static final int ROW_3 = 3;

    private MatrixScratchAccessorEmitter() {}

    static void computeLocalToParentMatrix(
            final float px,
            final float py,
            final float pz,
            final float ex,
            final float ey,
            final float ez,
            final float sx,
            final float sy,
            final float sz,
            final float[] m) {
        m[COL_0_OFFSET + ROW_0] = ONE_F;
        m[COL_0_OFFSET + ROW_1] = ZERO_F;
        m[COL_0_OFFSET + ROW_2] = ZERO_F;
        m[COL_0_OFFSET + ROW_3] = ZERO_F;
        m[COL_1_OFFSET + ROW_0] = ZERO_F;
        m[COL_1_OFFSET + ROW_1] = ONE_F;
        m[COL_1_OFFSET + ROW_2] = ZERO_F;
        m[COL_1_OFFSET + ROW_3] = ZERO_F;
        m[COL_2_OFFSET + ROW_0] = ZERO_F;
        m[COL_2_OFFSET + ROW_1] = ZERO_F;
        m[COL_2_OFFSET + ROW_2] = ONE_F;
        m[COL_2_OFFSET + ROW_3] = ZERO_F;
        // Preserve exact IEEE-754 signed-zero and NaN semantics of GMatrix44.a(px, py, pz).
        m[COL_3_OFFSET + ROW_0] = ((ONE_F * px + ZERO_F * py) + ZERO_F * pz) + ZERO_F;
        m[COL_3_OFFSET + ROW_1] = ((ZERO_F * px + ONE_F * py) + ZERO_F * pz) + ZERO_F;
        m[COL_3_OFFSET + ROW_2] = ((ZERO_F * px + ZERO_F * py) + ONE_F * pz) + ZERO_F;
        m[COL_3_OFFSET + ROW_3] = ((ZERO_F * px + ZERO_F * py) + ZERO_F * pz) + ONE_F;

        rotateY(m, ey * DEGREES_TO_RADIANS);
        rotateX(m, ex * DEGREES_TO_RADIANS);
        rotateZ(m, ez * DEGREES_TO_RADIANS);
        scale(m, sx, sy, sz);
    }

    private static void rotateY(final float[] m, final float radians) {
        final float cos = (float) Math.cos(radians);
        final float sin = (float) Math.sin(radians);
        for (int row = 0; row < MATRIX_DIM; row++) {
            final float left = m[COL_0_OFFSET + row];
            final float right = m[COL_2_OFFSET + row];
            m[COL_0_OFFSET + row] = left * cos + right * (-sin);
            m[COL_2_OFFSET + row] = left * sin + right * cos;
        }
    }

    private static void rotateX(final float[] m, final float radians) {
        final float cos = (float) Math.cos(radians);
        final float sin = (float) Math.sin(radians);
        for (int row = 0; row < MATRIX_DIM; row++) {
            final float left = m[COL_1_OFFSET + row];
            final float right = m[COL_2_OFFSET + row];
            m[COL_1_OFFSET + row] = left * cos + right * sin;
            m[COL_2_OFFSET + row] = left * (-sin) + right * cos;
        }
    }

    private static void rotateZ(final float[] m, final float radians) {
        final float cos = (float) Math.cos(radians);
        final float sin = (float) Math.sin(radians);
        for (int row = 0; row < MATRIX_DIM; row++) {
            final float left = m[COL_0_OFFSET + row];
            final float right = m[COL_1_OFFSET + row];
            m[COL_0_OFFSET + row] = left * cos + right * sin;
            m[COL_1_OFFSET + row] = left * (-sin) + right * cos;
        }
    }

    private static void scale(final float[] m, final float sx, final float sy, final float sz) {
        for (int row = 0; row < MATRIX_DIM; row++) {
            m[COL_0_OFFSET + row] = m[COL_0_OFFSET + row] * sx;
            m[COL_1_OFFSET + row] = m[COL_1_OFFSET + row] * sy;
            m[COL_2_OFFSET + row] = m[COL_2_OFFSET + row] * sz;
        }
    }

    static void multiplyGeneral(final float[] l, final float[] r, final float[] out) {
        // Keep exact row-major four-term summation order matching GMatrix44.b(..., false).
        for (int row = 0; row < MATRIX_DIM; row++) {
            final float l0 = l[COL_0_OFFSET + row];
            final float l1 = l[COL_1_OFFSET + row];
            final float l2 = l[COL_2_OFFSET + row];
            final float l3 = l[COL_3_OFFSET + row];
            out[COL_0_OFFSET + row] =
                    ((l0 * r[COL_0_OFFSET + ROW_0] + l1 * r[COL_0_OFFSET + ROW_1]) + l2 * r[COL_0_OFFSET + ROW_2])
                            + l3 * r[COL_0_OFFSET + ROW_3];
            out[COL_1_OFFSET + row] =
                    ((l0 * r[COL_1_OFFSET + ROW_0] + l1 * r[COL_1_OFFSET + ROW_1]) + l2 * r[COL_1_OFFSET + ROW_2])
                            + l3 * r[COL_1_OFFSET + ROW_3];
            out[COL_2_OFFSET + row] =
                    ((l0 * r[COL_2_OFFSET + ROW_0] + l1 * r[COL_2_OFFSET + ROW_1]) + l2 * r[COL_2_OFFSET + ROW_2])
                            + l3 * r[COL_2_OFFSET + ROW_3];
            out[COL_3_OFFSET + row] =
                    ((l0 * r[COL_3_OFFSET + ROW_0] + l1 * r[COL_3_OFFSET + ROW_1]) + l2 * r[COL_3_OFFSET + ROW_2])
                            + l3 * r[COL_3_OFFSET + ROW_3];
        }
    }

    static Object compileHostAccessor(final ClassLoader loader, final Class<?> transformType) {
        try {
            final Field staticField = HostHandleBinder.declaredField(transformType, STATIC_MATRIX_FIELD);
            final MethodHandles.Lookup privateLookup =
                    MethodHandles.privateLookupIn(transformType, MethodHandles.lookup());
            final VarHandle staticMatrixVarHandle = privateLookup.unreflectVarHandle(staticField);
            final String internalName = HostAccessorFactory.hiddenClassName(transformType, "MatrixHostAccessor");
            final MethodHandles.Lookup hiddenLookup =
                    HostAccessorFactory.defineHiddenLookup(transformType, buildAccessorClass(loader, internalName));
            final Class<?> accessorClass = hiddenLookup.lookupClass();
            hiddenLookup
                    .findStaticVarHandle(accessorClass, ACCESSOR_VAR_FIELD, VarHandle.class)
                    .set(staticMatrixVarHandle);
            return hiddenLookup
                    .findConstructor(accessorClass, MethodType.methodType(void.class))
                    .invoke();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static byte[] buildAccessorClass(final ClassLoader loader, final String internalName) {
        final ClassWriter writer = HostClassWriters.newFrameWriter(loader);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                internalName,
                null,
                OBJECT_INTERNAL,
                new String[] {BI_PREDICATE_INTERNAL, BI_FUNCTION_INTERNAL, CONSUMER_INTERNAL});
        writer.visitField(
                        Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, ACCESSOR_VAR_FIELD, VAR_HANDLE_DESCRIPTOR, null, null)
                .visitEnd();

        final MethodVisitor init =
                writer.visitMethod(Opcodes.ACC_PUBLIC, CONSTRUCTOR_NAME, VOID_DESCRIPTOR, null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT_INTERNAL, CONSTRUCTOR_NAME, VOID_DESCRIPTOR, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        emitReadNodeMethod(writer, internalName);
        emitTestSelfMethod(writer, internalName);
        emitApplyParentMethod(writer, internalName);
        emitApplyAllocateMatrixMethod(writer);

        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void emitReadNodeMethod(final ClassWriter writer, final String internalName) {
        final MethodVisitor mv = writer.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, READ_NODE_METHOD, READ_NODE_DESCRIPTOR, null, null);
        mv.visitCode();

        final Label noStatic = new Label();
        final Label missingVector = new Label();

        mv.visitFieldInsn(Opcodes.GETSTATIC, internalName, ACCESSOR_VAR_FIELD, VAR_HANDLE_DESCRIPTOR);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                VAR_HANDLE_INTERNAL,
                "get",
                "(L" + MatrixScratchTransformer.OWNER + ";)" + STATIC_MATRIX_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, 2);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitJumpInsn(Opcodes.IFNULL, noStatic);

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitInsn(Opcodes.AASTORE);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                MatrixScratchTransformer.MATRIX,
                MATRIX_DATA_METHOD,
                MATRIX_DATA_DESCRIPTOR,
                false);
        mv.visitInsn(Opcodes.AASTORE);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);

        mv.visitLabel(noStatic);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.AASTORE);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, MatrixScratchTransformer.OWNER, GET_POSITION_METHOD, VECTOR3_DESCRIPTOR, false);
        mv.visitVarInsn(Opcodes.ASTORE, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, MatrixScratchTransformer.OWNER, GET_EULER_METHOD, VECTOR3_DESCRIPTOR, false);
        mv.visitVarInsn(Opcodes.ASTORE, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, MatrixScratchTransformer.OWNER, GET_SCALE_METHOD, VECTOR3_DESCRIPTOR, false);
        mv.visitVarInsn(Opcodes.ASTORE, 5);

        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitJumpInsn(Opcodes.IFNULL, missingVector);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitJumpInsn(Opcodes.IFNULL, missingVector);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitJumpInsn(Opcodes.IFNULL, missingVector);

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitTypeInsn(Opcodes.CHECKCAST, INT_ARRAY_INTERNAL);
        mv.visitVarInsn(Opcodes.ASTORE, 6);

        emitWriteVectorBits(mv, 6, 3, MatrixScratchBridge.PX_BITS);
        emitWriteVectorBits(mv, 6, 4, MatrixScratchBridge.EX_BITS);
        emitWriteVectorBits(mv, 6, 5, MatrixScratchBridge.SX_BITS);

        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IRETURN);

        mv.visitLabel(missingVector);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitWriteVectorBits(
            final MethodVisitor mv, final int bitsLocal, final int vectorLocal, final int baseOffset) {
        emitWriteComponentBits(mv, bitsLocal, vectorLocal, baseOffset, VECTOR_X_METHOD);
        emitWriteComponentBits(mv, bitsLocal, vectorLocal, baseOffset + 1, VECTOR_Y_METHOD);
        emitWriteComponentBits(mv, bitsLocal, vectorLocal, baseOffset + 2, VECTOR_Z_METHOD);
    }

    private static void emitWriteComponentBits(
            final MethodVisitor mv,
            final int bitsLocal,
            final int vectorLocal,
            final int bitIndex,
            final String getterMethod) {
        mv.visitVarInsn(Opcodes.ALOAD, bitsLocal);
        mv.visitIntInsn(Opcodes.BIPUSH, bitIndex);
        mv.visitVarInsn(Opcodes.ALOAD, vectorLocal);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, VECTOR3_OWNER, getterMethod, FLOAT_GETTER_DESCRIPTOR, false);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC, FLOAT_INTERNAL, FLOAT_TO_RAW_BITS_METHOD, FLOAT_TO_RAW_BITS_DESCRIPTOR, false);
        mv.visitInsn(Opcodes.IASTORE);
    }

    private static void emitTestSelfMethod(final ClassWriter writer, final String internalName) {
        final MethodVisitor mv = writer.visitMethod(
                Opcodes.ACC_PUBLIC, "test", "(L" + OBJECT_INTERNAL + ";L" + OBJECT_INTERNAL + ";)Z", null, null);
        mv.visitCode();
        final Label missingEntity = new Label();

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, MatrixScratchTransformer.OWNER);
        mv.visitVarInsn(Opcodes.ASTORE, 3);

        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, MatrixScratchTransformer.OWNER, GET_ENTITY_METHOD, GET_ENTITY_DESCRIPTOR, false);
        mv.visitVarInsn(Opcodes.ASTORE, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitJumpInsn(Opcodes.IFNULL, missingEntity);

        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, OBJECT_ARRAY_DESCRIPTOR);
        mv.visitVarInsn(Opcodes.ASTORE, 5);

        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ENTITY_OWNER, GET_PARENT_METHOD, GET_PARENT_DESCRIPTOR, false);
        mv.visitInsn(Opcodes.AASTORE);

        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, internalName, READ_NODE_METHOD, READ_NODE_DESCRIPTOR, false);
        mv.visitInsn(Opcodes.IRETURN);

        mv.visitLabel(missingEntity);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitApplyParentMethod(final ClassWriter writer, final String internalName) {
        final MethodVisitor mv = writer.visitMethod(
                Opcodes.ACC_PUBLIC,
                "apply",
                "(L" + OBJECT_INTERNAL + ";L" + OBJECT_INTERNAL + ";)L" + OBJECT_INTERNAL + ";",
                null,
                null);
        mv.visitCode();
        final Label returnNull = new Label();

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, ENTITY_OWNER);
        mv.visitVarInsn(Opcodes.ASTORE, 3);

        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ENTITY_OWNER, GET_TRANSFORM_METHOD, GET_TRANSFORM_DESCRIPTOR, false);
        mv.visitVarInsn(Opcodes.ASTORE, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitJumpInsn(Opcodes.IFNULL, returnNull);

        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, OBJECT_ARRAY_DESCRIPTOR);
        mv.visitVarInsn(Opcodes.ASTORE, 5);

        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ENTITY_OWNER, GET_PARENT_METHOD, GET_PARENT_DESCRIPTOR, false);
        mv.visitInsn(Opcodes.AASTORE);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, internalName, READ_NODE_METHOD, READ_NODE_DESCRIPTOR, false);
        mv.visitJumpInsn(Opcodes.IFEQ, returnNull);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitInsn(Opcodes.ARETURN);

        mv.visitLabel(returnNull);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitApplyAllocateMatrixMethod(final ClassWriter writer) {
        final MethodVisitor mv =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "accept", "(L" + OBJECT_INTERNAL + ";)V", null, null);
        mv.visitCode();

        // Always allocate an unshared GMatrix44 so callers mutating .a() cannot alias cached entries.
        mv.visitTypeInsn(Opcodes.NEW, MatrixScratchTransformer.MATRIX);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                MatrixScratchTransformer.MATRIX,
                CONSTRUCTOR_NAME,
                MATRIX_CONSTRUCTOR_DESCRIPTOR,
                false);
        mv.visitVarInsn(Opcodes.ASTORE, 2);

        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, OBJECT_ARRAY_DESCRIPTOR);
        mv.visitVarInsn(Opcodes.ASTORE, 3);

        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                MatrixScratchTransformer.MATRIX,
                MATRIX_DATA_METHOD,
                MATRIX_DATA_DESCRIPTOR,
                false);
        mv.visitInsn(Opcodes.AASTORE);

        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitInsn(Opcodes.AASTORE);

        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
