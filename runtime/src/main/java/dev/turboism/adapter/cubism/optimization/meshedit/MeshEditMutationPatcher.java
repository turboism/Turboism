package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Patches Cubism ArtMesh host mutation entry points so {@link PointInTriangleAccelerator} tracks
 * managed vertex/index buffer epochs in {@code O(1)} without per-query full array fingerprinting.
 *
 * <p>Maintains strict fail-closed semantics: epoch fast paths activate only after all four ArtMesh
 * mutation-barrier classes pass ASM structural verification without rejection.
 */
final class MeshEditMutationPatcher {

    private static final String CONTRACT_ID = "meshedit-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String ART_MESH_FORM_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm";
    static final String ART_MESH_SOURCE_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    static final String MESH_POINT_REF_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/MeshPointRef";
    static final String ART_MESH_INTERNAL = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMesh";

    private static final String PIT_ACCEL_INTERNAL =
            "dev/turboism/adapter/cubism/optimization/meshedit/PointInTriangleAccelerator";

    private static final String FIELD_POSITIONS = "positions";
    private static final String FIELD_INDICES = "indices";
    private static final String FLOAT_ARRAY_DESC = "[F";
    private static final String INT_ARRAY_DESC = "[I";
    private static final String FLOAT_ARRAY_VOID_DESC = "([F)V";
    private static final String INT_ARRAY_VOID_DESC = "([I)V";

    private static final String INIT_NAME = "<init>";
    private static final String SET_POSITIONS_NAME = "setPositions";
    private static final String SET_INDICES_NAME = "setIndices";
    private static final String GET_POSITIONS_NAME = "getPositions";
    private static final String GET_POSITIONS_DESC = "()[F";
    private static final String SET_ZERO_NAME = "setZero";
    private static final String VOID_DESC = "()V";
    private static final String BLEND_NAME = "blend";
    private static final String BLEND_DESC = "(Lcom/live2d/core/IBlendable;F)V";
    private static final String INTERPOLATE_NAME = "interpolate";
    private static final String INTERPOLATE_DESC =
            "(Lcom/live2d/cubism/doc/model/interpolator/KeyformGridSource;Ljava/util/List;)V";
    private static final String INTERPOLATE_TEST_IMPL_NAME = "interpolate__testImpl";
    private static final String APPLY_BLENDING_NAME = "applyBlendingCoreForDrawable";
    private static final String REINIT_NAME = "reinit";
    private static final String REINIT_INSTANCE_NAME = "reinitInstance";
    private static final String REINIT_INSTANCE_DESC = "(Lcom/live2d/cubism/doc/model/ACParameterControllable;)V";
    private static final String DESERIALIZE_NAME = "deserialize";
    private static final String DESERIALIZE_DESC = "(Lorg/jdom/Element;Lcom/live2d/serialize/XmlReader;)V";
    private static final String SET_MESH_UPDATED_NAME = "setMeshUpdatedFlag__testImpl";
    private static final String TRANSFORM_NAME = "transform";
    private static final String TRANSFORM_FORM_RETURN_SUFFIX = ")L" + ART_MESH_FORM_INTERNAL + ";";
    private static final String MOVE_TO_ON_LOCAL_NAME = "moveToOnLocal";
    private static final String MOVE_TO_ON_LOCAL_DESC = "(Lcom/live2d/graphics3d/type/GVector2;F)V";
    private static final String PREPARE_AFFECTED_FORM_NAME = "prepareAffectedForm$cubism";
    private static final String PREPARE_AFFECTED_FORM_DESC = "()L" + ART_MESH_FORM_INTERNAL + ";";

    private static final String REGISTER_POSITIONS_NAME = "registerManagedPositions";
    private static final String REGISTER_INDICES_NAME = "registerManagedIndices";
    private static final String ON_POSITIONS_MUTATED_NAME = "onPositionsMutated";
    private static final String ON_INDICES_MUTATED_NAME = "onIndicesMutated";

    private static volatile boolean artMeshFormPatched;
    private static volatile boolean artMeshSourcePatched;
    private static volatile boolean meshPointRefPatched;
    private static volatile boolean artMeshPatched;
    private static volatile boolean anyHookRejected;

    private MeshEditMutationPatcher() {}

    static boolean isArtMeshMutationHooksActive() {
        return artMeshFormPatched && artMeshSourcePatched && meshPointRefPatched && artMeshPatched && !anyHookRejected;
    }

    static void setArtMeshMutationHooksActiveForTest(final boolean active) {
        artMeshFormPatched = active;
        artMeshSourcePatched = active;
        meshPointRefPatched = active;
        artMeshPatched = active;
        anyHookRejected = false;
    }

    static void markRejected(final String internalName) {
        if (ART_MESH_FORM_INTERNAL.equals(internalName)) {
            artMeshFormPatched = false;
            anyHookRejected = true;
        } else if (ART_MESH_SOURCE_INTERNAL.equals(internalName)) {
            artMeshSourcePatched = false;
            anyHookRejected = true;
        } else if (MESH_POINT_REF_INTERNAL.equals(internalName)) {
            meshPointRefPatched = false;
            anyHookRejected = true;
        } else if (ART_MESH_INTERNAL.equals(internalName)) {
            artMeshPatched = false;
            anyHookRejected = true;
        }
    }

    static byte[] patch(final String internalName, final byte[] bytes, final ClassLoader loader) {
        if (ART_MESH_FORM_INTERNAL.equals(internalName)) {
            return patchArtMeshForm(bytes, loader);
        }
        if (ART_MESH_SOURCE_INTERNAL.equals(internalName)) {
            return patchArtMeshSource(bytes, loader);
        }
        if (MESH_POINT_REF_INTERNAL.equals(internalName)) {
            return patchMeshPointRef(bytes, loader);
        }
        if (ART_MESH_INTERNAL.equals(internalName)) {
            return patchArtMesh(bytes, loader);
        }
        return null;
    }

    private static byte[] patchArtMeshForm(final byte[] bytes, final ClassLoader loader) {
        final ClassReader reader = MeshEditAsmSupport.newClassReader(bytes);
        final FormShape shape = surveyArtMeshForm(reader);
        MeshEditAsmSupport.requireShape(shape.isValid(), "Incompatible CArtMeshForm mutation hook shape");

        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (mv == null) {
                            return null;
                        }
                        if (INIT_NAME.equals(name)) {
                            return new FieldCallbackVisitor(
                                    mv,
                                    ART_MESH_FORM_INTERNAL,
                                    FIELD_POSITIONS,
                                    FLOAT_ARRAY_DESC,
                                    REGISTER_POSITIONS_NAME,
                                    FLOAT_ARRAY_VOID_DESC,
                                    false);
                        }
                        if (SET_POSITIONS_NAME.equals(name) && FLOAT_ARRAY_VOID_DESC.equals(desc)) {
                            return new FieldCallbackVisitor(
                                    mv,
                                    ART_MESH_FORM_INTERNAL,
                                    FIELD_POSITIONS,
                                    FLOAT_ARRAY_DESC,
                                    ON_POSITIONS_MUTATED_NAME,
                                    FLOAT_ARRAY_VOID_DESC,
                                    true);
                        }
                        if (isFormReinit(name, desc)) {
                            return new FieldCallbackVisitor(
                                    mv,
                                    ART_MESH_FORM_INTERNAL,
                                    FIELD_POSITIONS,
                                    FLOAT_ARRAY_DESC,
                                    ON_POSITIONS_MUTATED_NAME,
                                    FLOAT_ARRAY_VOID_DESC,
                                    true);
                        }
                        if (isFormInPlaceMutator(name, desc)) {
                            return new FieldCallbackVisitor(
                                    mv,
                                    ART_MESH_FORM_INTERNAL,
                                    FIELD_POSITIONS,
                                    FLOAT_ARRAY_DESC,
                                    ON_POSITIONS_MUTATED_NAME,
                                    FLOAT_ARRAY_VOID_DESC,
                                    false);
                        }
                        if (isFormTransform(name, desc)) {
                            return new ReturnedFormPositionsCallbackVisitor(mv, true);
                        }
                        return mv;
                    }
                },
                ClassReader.SKIP_FRAMES);
        final byte[] patched = writer.toByteArray();
        artMeshFormPatched = true;
        return patched;
    }

    private static byte[] patchArtMeshSource(final byte[] bytes, final ClassLoader loader) {
        final ClassReader reader = MeshEditAsmSupport.newClassReader(bytes);
        final SourceShape shape = surveyArtMeshSource(reader);
        MeshEditAsmSupport.requireShape(shape.isValid(), "Incompatible CArtMeshSource mutation hook shape");

        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (mv == null) {
                            return null;
                        }
                        if (INIT_NAME.equals(name)) {
                            return new SourceDualFieldCallbackVisitor(
                                    mv, REGISTER_POSITIONS_NAME, REGISTER_INDICES_NAME, false);
                        }
                        if (SET_POSITIONS_NAME.equals(name) && FLOAT_ARRAY_VOID_DESC.equals(desc)) {
                            return new FieldCallbackVisitor(
                                    mv,
                                    ART_MESH_SOURCE_INTERNAL,
                                    FIELD_POSITIONS,
                                    FLOAT_ARRAY_DESC,
                                    ON_POSITIONS_MUTATED_NAME,
                                    FLOAT_ARRAY_VOID_DESC,
                                    true);
                        }
                        if (SET_INDICES_NAME.equals(name) && INT_ARRAY_VOID_DESC.equals(desc)) {
                            return new FieldCallbackVisitor(
                                    mv,
                                    ART_MESH_SOURCE_INTERNAL,
                                    FIELD_INDICES,
                                    INT_ARRAY_DESC,
                                    ON_INDICES_MUTATED_NAME,
                                    INT_ARRAY_VOID_DESC,
                                    true);
                        }
                        if (isSourceReinitOrDeserialize(name, desc)) {
                            return new SourceDualFieldCallbackVisitor(
                                    mv, ON_POSITIONS_MUTATED_NAME, ON_INDICES_MUTATED_NAME, true);
                        }
                        if ((REINIT_INSTANCE_NAME.equals(name) && REINIT_INSTANCE_DESC.equals(desc))
                                || (SET_MESH_UPDATED_NAME.equals(name) && VOID_DESC.equals(desc))) {
                            return new SourceDualFieldCallbackVisitor(
                                    mv, ON_POSITIONS_MUTATED_NAME, ON_INDICES_MUTATED_NAME, false);
                        }
                        return mv;
                    }
                },
                ClassReader.SKIP_FRAMES);
        final byte[] patched = writer.toByteArray();
        artMeshSourcePatched = true;
        return patched;
    }

    private static byte[] patchMeshPointRef(final byte[] bytes, final ClassLoader loader) {
        final ClassReader reader = MeshEditAsmSupport.newClassReader(bytes);
        final boolean[] found = new boolean[2];
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final Object value) {
                        if (FIELD_POSITIONS.equals(name) && FLOAT_ARRAY_DESC.equals(desc)) {
                            found[0] = true;
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (MOVE_TO_ON_LOCAL_NAME.equals(name) && MOVE_TO_ON_LOCAL_DESC.equals(desc)) {
                            found[1] = true;
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        MeshEditAsmSupport.requireShape(found[0] && found[1], "Incompatible MeshPointRef mutation hook shape");

        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (mv == null || !MOVE_TO_ON_LOCAL_NAME.equals(name) || !MOVE_TO_ON_LOCAL_DESC.equals(desc)) {
                            return mv;
                        }
                        return new FieldCallbackVisitor(
                                mv,
                                MESH_POINT_REF_INTERNAL,
                                FIELD_POSITIONS,
                                FLOAT_ARRAY_DESC,
                                ON_POSITIONS_MUTATED_NAME,
                                FLOAT_ARRAY_VOID_DESC,
                                false);
                    }
                },
                ClassReader.SKIP_FRAMES);
        final byte[] patched = writer.toByteArray();
        meshPointRefPatched = true;
        return patched;
    }

    private static byte[] patchArtMesh(final byte[] bytes, final ClassLoader loader) {
        final ClassReader reader = MeshEditAsmSupport.newClassReader(bytes);
        final boolean[] found = new boolean[1];
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (PREPARE_AFFECTED_FORM_NAME.equals(name) && PREPARE_AFFECTED_FORM_DESC.equals(desc)) {
                            found[0] = true;
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        MeshEditAsmSupport.requireShape(found[0], "Incompatible CArtMesh mutation hook shape");

        final ClassWriter writer = MeshEditAsmSupport.newClassWriter(reader, loader);
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (mv == null
                                || !PREPARE_AFFECTED_FORM_NAME.equals(name)
                                || !PREPARE_AFFECTED_FORM_DESC.equals(desc)) {
                            return mv;
                        }
                        return new ReturnedFormPositionsCallbackVisitor(mv, false);
                    }
                },
                ClassReader.SKIP_FRAMES);
        final byte[] patched = writer.toByteArray();
        artMeshPatched = true;
        return patched;
    }

    private static FormShape surveyArtMeshForm(final ClassReader reader) {
        final FormShape shape = new FormShape();
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final Object value) {
                        if (FIELD_POSITIONS.equals(name) && FLOAT_ARRAY_DESC.equals(desc)) {
                            shape.hasPositionsField = true;
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (INIT_NAME.equals(name)) {
                            shape.hasInit = true;
                        } else if (SET_POSITIONS_NAME.equals(name) && FLOAT_ARRAY_VOID_DESC.equals(desc)) {
                            shape.hasSetPositions = true;
                        } else if (SET_ZERO_NAME.equals(name) && VOID_DESC.equals(desc)) {
                            shape.hasSetZero = true;
                        } else if (BLEND_NAME.equals(name) && BLEND_DESC.equals(desc)) {
                            shape.hasBlend = true;
                        } else if (INTERPOLATE_NAME.equals(name) && INTERPOLATE_DESC.equals(desc)) {
                            shape.hasInterpolate = true;
                        } else if (isFormReinit(name, desc)) {
                            shape.hasReinit = true;
                        } else if (isFormTransform(name, desc)) {
                            shape.hasTransform = true;
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return shape;
    }

    private static SourceShape surveyArtMeshSource(final ClassReader reader) {
        final SourceShape shape = new SourceShape();
        reader.accept(
                new ClassVisitor(MeshEditAsmSupport.ASM_API) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final Object value) {
                        if (FIELD_POSITIONS.equals(name) && FLOAT_ARRAY_DESC.equals(desc)) {
                            shape.hasPositionsField = true;
                        } else if (FIELD_INDICES.equals(name) && INT_ARRAY_DESC.equals(desc)) {
                            shape.hasIndicesField = true;
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        if (INIT_NAME.equals(name)) {
                            shape.hasInit = true;
                        } else if (SET_POSITIONS_NAME.equals(name) && FLOAT_ARRAY_VOID_DESC.equals(desc)) {
                            shape.hasSetPositions = true;
                        } else if (SET_INDICES_NAME.equals(name) && INT_ARRAY_VOID_DESC.equals(desc)) {
                            shape.hasSetIndices = true;
                        } else if (DESERIALIZE_NAME.equals(name) && DESERIALIZE_DESC.equals(desc)) {
                            shape.hasDeserialize = true;
                        } else if (isFormReinit(name, desc)) {
                            shape.hasReinit = true;
                        } else if (REINIT_INSTANCE_NAME.equals(name) && REINIT_INSTANCE_DESC.equals(desc)) {
                            shape.hasReinitInstance = true;
                        } else if (SET_MESH_UPDATED_NAME.equals(name) && VOID_DESC.equals(desc)) {
                            shape.hasSetMeshUpdated = true;
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return shape;
    }

    private static boolean isFormReinit(final String name, final String desc) {
        return REINIT_NAME.equals(name) && desc.startsWith("(Lcom/live2d/core/ICopyable;") && desc.endsWith(")V");
    }

    private static boolean isSourceReinitOrDeserialize(final String name, final String desc) {
        return isFormReinit(name, desc) || (DESERIALIZE_NAME.equals(name) && DESERIALIZE_DESC.equals(desc));
    }

    private static boolean isFormInPlaceMutator(final String name, final String desc) {
        return (SET_ZERO_NAME.equals(name) && VOID_DESC.equals(desc))
                || (BLEND_NAME.equals(name) && BLEND_DESC.equals(desc))
                || (INTERPOLATE_NAME.equals(name) && INTERPOLATE_DESC.equals(desc))
                || (INTERPOLATE_TEST_IMPL_NAME.equals(name) && desc.endsWith(")V"))
                || (APPLY_BLENDING_NAME.equals(name) && desc.endsWith(")V"));
    }

    private static boolean isFormTransform(final String name, final String desc) {
        return TRANSFORM_NAME.equals(name) && desc.endsWith(TRANSFORM_FORM_RETURN_SUFFIX);
    }

    private static final class FieldCallbackVisitor extends MethodVisitor {

        private final String ownerInternal;
        private final String fieldName;
        private final String fieldDesc;
        private final String callbackName;
        private final String callbackDesc;
        private final boolean notifyOnEntry;

        private FieldCallbackVisitor(
                final MethodVisitor mv,
                final String ownerInternal,
                final String fieldName,
                final String fieldDesc,
                final String callbackName,
                final String callbackDesc,
                final boolean notifyOnEntry) {
            super(MeshEditAsmSupport.ASM_API, mv);
            this.ownerInternal = ownerInternal;
            this.fieldName = fieldName;
            this.fieldDesc = fieldDesc;
            this.callbackName = callbackName;
            this.callbackDesc = callbackDesc;
            this.notifyOnEntry = notifyOnEntry;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (notifyOnEntry) {
                emitFieldCallback();
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                emitFieldCallback();
            }
            super.visitInsn(opcode);
        }

        private void emitFieldCallback() {
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitFieldInsn(Opcodes.GETFIELD, ownerInternal, fieldName, fieldDesc);
            super.visitMethodInsn(Opcodes.INVOKESTATIC, PIT_ACCEL_INTERNAL, callbackName, callbackDesc, false);
        }
    }

    private static final class SourceDualFieldCallbackVisitor extends MethodVisitor {

        private final String positionsCallback;
        private final String indicesCallback;
        private final boolean notifyOnEntry;

        private SourceDualFieldCallbackVisitor(
                final MethodVisitor mv,
                final String positionsCallback,
                final String indicesCallback,
                final boolean notifyOnEntry) {
            super(MeshEditAsmSupport.ASM_API, mv);
            this.positionsCallback = positionsCallback;
            this.indicesCallback = indicesCallback;
            this.notifyOnEntry = notifyOnEntry;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (notifyOnEntry) {
                emitBothCallbacks();
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.RETURN) {
                emitBothCallbacks();
            }
            super.visitInsn(opcode);
        }

        private void emitBothCallbacks() {
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitFieldInsn(Opcodes.GETFIELD, ART_MESH_SOURCE_INTERNAL, FIELD_POSITIONS, FLOAT_ARRAY_DESC);
            super.visitMethodInsn(
                    Opcodes.INVOKESTATIC, PIT_ACCEL_INTERNAL, positionsCallback, FLOAT_ARRAY_VOID_DESC, false);
            super.visitVarInsn(Opcodes.ALOAD, 0);
            super.visitFieldInsn(Opcodes.GETFIELD, ART_MESH_SOURCE_INTERNAL, FIELD_INDICES, INT_ARRAY_DESC);
            super.visitMethodInsn(
                    Opcodes.INVOKESTATIC, PIT_ACCEL_INTERNAL, indicesCallback, INT_ARRAY_VOID_DESC, false);
        }
    }

    private static final class ReturnedFormPositionsCallbackVisitor extends MethodVisitor {

        private final boolean directFieldAccess;

        private ReturnedFormPositionsCallbackVisitor(final MethodVisitor mv, final boolean directFieldAccess) {
            super(MeshEditAsmSupport.ASM_API, mv);
            this.directFieldAccess = directFieldAccess;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == Opcodes.ARETURN) {
                final Label skip = new Label();
                super.visitInsn(Opcodes.DUP);
                super.visitJumpInsn(Opcodes.IFNULL, skip);
                super.visitInsn(Opcodes.DUP);
                if (directFieldAccess) {
                    super.visitFieldInsn(Opcodes.GETFIELD, ART_MESH_FORM_INTERNAL, FIELD_POSITIONS, FLOAT_ARRAY_DESC);
                } else {
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            ART_MESH_FORM_INTERNAL,
                            GET_POSITIONS_NAME,
                            GET_POSITIONS_DESC,
                            false);
                }
                super.visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        PIT_ACCEL_INTERNAL,
                        ON_POSITIONS_MUTATED_NAME,
                        FLOAT_ARRAY_VOID_DESC,
                        false);
                super.visitLabel(skip);
            }
            super.visitInsn(opcode);
        }
    }

    private static final class FormShape {
        boolean hasPositionsField;
        boolean hasInit;
        boolean hasSetPositions;
        boolean hasSetZero;
        boolean hasBlend;
        boolean hasInterpolate;
        boolean hasReinit;
        boolean hasTransform;

        boolean isValid() {
            return hasPositionsField
                    && hasInit
                    && hasSetPositions
                    && hasSetZero
                    && hasBlend
                    && hasInterpolate
                    && hasReinit
                    && hasTransform;
        }
    }

    private static final class SourceShape {
        boolean hasPositionsField;
        boolean hasIndicesField;
        boolean hasInit;
        boolean hasSetPositions;
        boolean hasSetIndices;
        boolean hasDeserialize;
        boolean hasReinit;
        boolean hasReinitInstance;
        boolean hasSetMeshUpdated;

        boolean isValid() {
            return hasPositionsField
                    && hasIndicesField
                    && hasInit
                    && hasSetPositions
                    && hasSetIndices
                    && hasDeserialize
                    && hasReinit
                    && hasReinitInstance
                    && hasSetMeshUpdated;
        }
    }
}
