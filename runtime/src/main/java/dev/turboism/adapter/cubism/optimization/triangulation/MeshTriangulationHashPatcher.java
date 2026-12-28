package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Replaces the host triangulator's constant {@code hashCode()} with a permutation-invariant hash.
 *
 * <p>The host keeps its triangle-corner triples in a hash set keyed by pairs of those triples. The
 * corner class hashes to a constant {@code 0}, which is legal — its {@code equals} accepts all six
 * orderings of the three corner points, so a constant does satisfy the contract — but it collapses
 * every element into one bucket. Once a bucket exceeds the treeify threshold the lookup degrades
 * towards linear scanning, which is measurable as {@code HashMap$TreeNode.find} samples.</p>
 *
 * <p>The replacement sums one term per corner point, so the result is unchanged by any permutation,
 * and each term is built from the point's coordinates only. The host's own point {@code hashCode}
 * mixes in an index that its {@code equals} ignores, so delegating to it would reintroduce an
 * inconsistency; the generated code reads the coordinates directly.</p>
 *
 * <p>Fail-closed by construction: only a class whose {@code hashCode()} body is exactly
 * {@code iconst_0; ireturn} with three same-typed fields {@code a}/{@code b}/{@code c} is accepted.
 * Everything else is refused and the caller keeps the original bytes.</p>
 */
public final class MeshTriangulationHashPatcher {

    private static final String CONTRACT_ID = "triangulation-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);
    private static final String POINT_OWNER = "com/live2d/graphics3d/editableMesh/triangulation/TriPoint";
    private static final String[] CORNER_FIELDS = {
        OptimizationMeshHostNames.CORNER_FIELDS_A,
        OptimizationMeshHostNames.CORNER_FIELDS_B,
        OptimizationMeshHostNames.CORNER_FIELDS_C
    };

    private final String expectedInternalName;
    private final String expectedFieldDescriptor;

    /**
     * Creates a new {@code MeshTriangulationHashPatcher} instance.
     *
     * @param expectedInternalName the expected internal name
     * @param expectedFieldDescriptor the expected field descriptor
     */
    public MeshTriangulationHashPatcher(final String expectedInternalName, final String expectedFieldDescriptor) {
        this.expectedInternalName = expectedInternalName;
        this.expectedFieldDescriptor = expectedFieldDescriptor;
    }

    /** Thrown when the class is not exactly the reviewed shape; the caller keeps the original. */
    public static final class NotApplicable extends RuntimeException {
        private static final long serialVersionUID = 1L;

        NotApplicable(final String message) {
            super(message);
        }
    }

    /**
     * Returns patched bytes, or throws {@link NotApplicable} when the shape is not recognised.
     *
     * @param original the original
     * @return the patch
     */
    public byte[] patch(final byte[] original) {
        inspect(original);
        final ClassWriter writer = AdapterBytecode.newMaxsWriter(AdapterBytecode.newClassReader(original));
        AdapterBytecode.newClassReader(original)
                .accept(
                        new ClassVisitor(Opcodes.ASM9, writer) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final MethodVisitor delegate =
                                        super.visitMethod(access, name, descriptor, signature, exceptions);
                                if (!"hashCode".equals(name) || !"()I".equals(descriptor)) return delegate;
                                return new ReplacementHash(delegate);
                            }
                        },
                        0);
        return writer.toByteArray();
    }

    /**
     * Emits {@code h(a) + h(b) + h(c)} where {@code h(p) = Float.hashCode(p.getX()) * 31 +
     * Float.hashCode(p.getY())}. Straight-line code, so no stack map frames are required.
     */
    private static final class ReplacementHash extends MethodVisitor {

        ReplacementHash(final MethodVisitor delegate) {
            super(Opcodes.ASM9, delegate);
        }

        @Override
        public void visitCode() {
            super.visitCode();
            emitCornerAHash();
            emitCornerBHash();
            mv.visitInsn(Opcodes.IADD);
            emitCornerCHash();
            mv.visitInsn(Opcodes.IADD);
            mv.visitInsn(Opcodes.IRETURN);
        }

        private void emitCornerAHash() {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(
                    Opcodes.GETFIELD,
                    MeshTriangulationHashTransformer.TARGET_INTERNAL_NAME,
                    OptimizationMeshHostNames.CORNER_FIELDS_A,
                    MeshTriangulationHashTransformer.POINT_DESCRIPTOR);
            emitGetXHashScaled();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(
                    Opcodes.GETFIELD,
                    MeshTriangulationHashTransformer.TARGET_INTERNAL_NAME,
                    OptimizationMeshHostNames.CORNER_FIELDS_A,
                    MeshTriangulationHashTransformer.POINT_DESCRIPTOR);
            emitGetYHashAdded();
        }

        private void emitCornerBHash() {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(
                    Opcodes.GETFIELD,
                    MeshTriangulationHashTransformer.TARGET_INTERNAL_NAME,
                    OptimizationMeshHostNames.CORNER_FIELDS_B,
                    MeshTriangulationHashTransformer.POINT_DESCRIPTOR);
            emitGetXHashScaled();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(
                    Opcodes.GETFIELD,
                    MeshTriangulationHashTransformer.TARGET_INTERNAL_NAME,
                    OptimizationMeshHostNames.CORNER_FIELDS_B,
                    MeshTriangulationHashTransformer.POINT_DESCRIPTOR);
            emitGetYHashAdded();
        }

        private void emitCornerCHash() {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(
                    Opcodes.GETFIELD,
                    MeshTriangulationHashTransformer.TARGET_INTERNAL_NAME,
                    OptimizationMeshHostNames.CORNER_FIELDS_C,
                    MeshTriangulationHashTransformer.POINT_DESCRIPTOR);
            emitGetXHashScaled();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(
                    Opcodes.GETFIELD,
                    MeshTriangulationHashTransformer.TARGET_INTERNAL_NAME,
                    OptimizationMeshHostNames.CORNER_FIELDS_C,
                    MeshTriangulationHashTransformer.POINT_DESCRIPTOR);
            emitGetYHashAdded();
        }

        private void emitGetXHashScaled() {
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, POINT_OWNER, "getX", "()F", false);
            // Canonicalizes -0.0f to +0.0f so hashCode agrees with TriPoint.equals (fcmpg == 0).
            mv.visitInsn(Opcodes.FCONST_0);
            mv.visitInsn(Opcodes.FADD);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "hashCode", "(F)I", false);
            mv.visitIntInsn(Opcodes.BIPUSH, 31);
            mv.visitInsn(Opcodes.IMUL);
        }

        private void emitGetYHashAdded() {
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, POINT_OWNER, "getY", "()F", false);
            // Canonicalizes -0.0f to +0.0f so hashCode agrees with TriPoint.equals (fcmpg == 0).
            mv.visitInsn(Opcodes.FCONST_0);
            mv.visitInsn(Opcodes.FADD);
            mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "hashCode", "(F)I", false);
            mv.visitInsn(Opcodes.IADD);
        }

        // Drop every original instruction of the constant-return body.
        @Override
        public void visitInsn(final int opcode) {}

        @Override
        public void visitIntInsn(final int opcode, final int operand) {}

        @Override
        public void visitVarInsn(final int opcode, final int index) {}

        @Override
        public void visitFieldInsn(
                final int opcode, final String owner, final String fieldName, final String fieldDescriptor) {}

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String methodName,
                final String methodDescriptor,
                final boolean isInterface) {}

        @Override
        public void visitLdcInsn(final Object value) {}

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {}

        @Override
        public void visitLabel(final Label label) {}
    }

    /** Validates the class shape and returns the internal name of the corner point type. */
    private String inspect(final byte[] original) {
        final String[] owner = new String[1];
        try {
            AdapterBytecode.newClassReader(original)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                private String internalName;
                                private final java.util.List<String> fieldNames = new java.util.ArrayList<>();
                                private final java.util.List<String> fieldTypes = new java.util.ArrayList<>();
                                private boolean sawConstantHash;
                                private int hashMethodCount;

                                @Override
                                public void visit(
                                        final int version,
                                        final int access,
                                        final String name,
                                        final String signature,
                                        final String superName,
                                        final String[] interfaces) {
                                    internalName = name;
                                }

                                @Override
                                public FieldVisitor visitField(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final Object value) {
                                    for (final String corner : CORNER_FIELDS) {
                                        if (corner.equals(name)) {
                                            fieldNames.add(name);
                                            fieldTypes.add(descriptor);
                                        }
                                    }
                                    return null;
                                }

                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final String[] exceptions) {
                                    if (!"hashCode".equals(name) || !"()I".equals(descriptor)) return null;
                                    hashMethodCount++;
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        private final java.util.List<Integer> opcodes = new java.util.ArrayList<>();

                                        @Override
                                        public void visitInsn(final int opcode) {
                                            opcodes.add(opcode);
                                        }

                                        @Override
                                        public void visitEnd() {
                                            sawConstantHash = opcodes.size() == 2
                                                    && opcodes.get(0) == Opcodes.ICONST_0
                                                    && opcodes.get(1) == Opcodes.IRETURN;
                                        }
                                    };
                                }

                                @Override
                                public void visitEnd() {
                                    if (!expectedInternalName.equals(internalName)
                                            || !MeshTriangulationHashTransformer.TARGET_INTERNAL_NAME.equals(
                                                    internalName)) {
                                        throw new NotApplicable("unexpected class: " + internalName);
                                    }
                                    if (hashMethodCount != 1 || !sawConstantHash) {
                                        throw new NotApplicable("hashCode() body is not the reviewed constant return");
                                    }
                                    if (fieldNames.size() != CORNER_FIELDS.length) {
                                        throw new NotApplicable("corner fields are missing");
                                    }
                                    String pointType = null;
                                    for (int index = 0; index < CORNER_FIELDS.length; index++) {
                                        if (!CORNER_FIELDS[index].equals(fieldNames.get(index))) {
                                            throw new NotApplicable(
                                                    "unexpected corner field: " + fieldNames.get(index));
                                        }
                                        if (!expectedFieldDescriptor.equals(fieldTypes.get(index))
                                                || !MeshTriangulationHashTransformer.POINT_DESCRIPTOR.equals(
                                                        fieldTypes.get(index))) {
                                            throw new NotApplicable(
                                                    "unexpected corner field type: " + fieldTypes.get(index));
                                        }
                                        final String candidate = Type.getType(fieldTypes.get(index))
                                                .getInternalName();
                                        if (pointType == null) {
                                            pointType = candidate;
                                        } else if (!pointType.equals(candidate)) {
                                            throw new NotApplicable("corner fields do not share one point type");
                                        }
                                    }
                                    owner[0] = pointType;
                                }
                            },
                            ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (NotApplicable rejected) {
            throw rejected;
        } catch (RuntimeException malformed) {
            throw new NotApplicable(
                    "class bytes are not parseable: " + malformed.getClass().getSimpleName());
        }
        if (!POINT_OWNER.equals(owner[0])) throw new NotApplicable("unexpected corner point owner: " + owner[0]);
        return owner[0];
    }
}
