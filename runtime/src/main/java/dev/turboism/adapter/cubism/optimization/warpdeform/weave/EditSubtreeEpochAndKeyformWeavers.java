package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeCoreWeavers.emitActiveGuard;
import static dev.turboism.adapter.cubism.optimization.warpdeform.weave.EditSubtreeCoreWeavers.emitAtomicSlotIncrement;

import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotNames;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Epoch-increment, form/source mutation, and fast keyform lookup ASM {@link MethodVisitor} weavers.
 */
public final class EditSubtreeEpochAndKeyformWeavers {

    private static final String CONTRACT_ID = "warp-deform-edit-acceleration";

    private static final String THROWABLE_OWNER = "java/lang/Throwable";
    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    private static final String INVOKE_EXACT_METHOD = "invokeExact";

    private static final String MH_ROT_SCRATCH_DESC = "(I)[F";
    private static final String MH_SELECTION_DRAW_ELIDE_DESC = "(Ljava/lang/Object;)Z";
    private static final String MH_SELECTION_DRAW_RECORD_DESC = "(Ljava/lang/Object;)V";
    private static final String MH_SELECTION_MESH_ELIDE_DESC = "(Ljava/lang/Object;Ljava/lang/Object;ZZ)Z";

    private static final String MH_UPDATE_CORE_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String MH_END_CORE_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String MH_SKIP_MESH_APPEARANCE_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String MH_OVERLAY_ELIDE_DESC =
            "(Ljava/lang/Object;Ljava/lang/Object;ZZLjava/lang/Object;Ljava/lang/Object;)Z";
    private static final String MH_OVERLAY_RECORD_DESC = "(Ljava/lang/Object;ZZLjava/lang/Object;Ljava/lang/Object;)V";
    private static final String MH_LEGACY_OVERLAY_ELIDE_DESC = "(Ljava/lang/Object;)Z";
    private static final String MH_LEGACY_OVERLAY_RECORD_DESC = "(Ljava/lang/Object;)V";

    private EditSubtreeEpochAndKeyformWeavers() {}

    /**
     * Increments an {@code AtomicLong} epoch slot on method entry, optionally filtered to ArtMesh keyform instances.
     */
    public static final class EpochIncrementEntryAdapter extends MethodVisitor {

        private static final String ATOMIC_LONG_OWNER = "java/util/concurrent/atomic/AtomicLong";

        private final int classVersion;
        private final String epochSlotProperty;
        private final boolean artMeshKeyformOnly;

        /**
         * Creates a {@code EpochIncrementEntryAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param epochSlotProperty epochSlotProperty
         * @param artMeshKeyformOnly artMeshKeyformOnly
         */
        public EpochIncrementEntryAdapter(
                final MethodVisitor delegate,
                final int classVersion,
                final String epochSlotProperty,
                final boolean artMeshKeyformOnly) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.epochSlotProperty = epochSlotProperty;
            this.artMeshKeyformOnly = artMeshKeyformOnly;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label done = new Label();
            final Label popSkip = new Label();
            if (artMeshKeyformOnly) {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitTypeInsn(Opcodes.INSTANCEOF, WarpDeformHostDescriptors.CART_MESH_FORM_OWNER);
                mv.visitJumpInsn(Opcodes.IFEQ, done);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(
                        Opcodes.GETFIELD,
                        WarpDeformHostDescriptors.ACFORM_OWNER,
                        WarpDeformHostDescriptors.ACFORM_INSTANCE_FIELD,
                        WarpDeformHostDescriptors.ACFORM_INSTANCE_DESCRIPTOR);
                mv.visitJumpInsn(Opcodes.IFNONNULL, done);
            }
            emitActiveGuard(mv, classVersion, done);
            emitAtomicSlotIncrement(mv, classVersion, epochSlotProperty);
            mv.visitLabel(done);
        }
    }

    private static final String ATOMIC_LONG_OWNER = "java/util/concurrent/atomic/AtomicLong";
    private static final String ATOMIC_INCREMENT_METHOD = "incrementAndGet";
    private static final String ATOMIC_INCREMENT_DESC = "()J";

    /**
     * Routes {@code ACForm} mutations to ArtMesh keyform epoch, deformer source registry, or local mesh epoch.
     */
    public static final class AcFormMutationAdapter extends MethodVisitor {

        private static final String THREAD_LOCAL_OWNER = "java/lang/ThreadLocal";
        private static final String THREAD_LOCAL_GET_METHOD = "get";
        private static final String THREAD_LOCAL_GET_DESC = "()Ljava/lang/Object;";
        private static final String DEFORMER_MUTATION_MH_DESC = "(Ljava/lang/Object;)V";

        private final int classVersion;
        private final boolean onReturn;

        /**
         * Creates a {@code AcFormMutationAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param onReturn onReturn
         */
        public AcFormMutationAdapter(final MethodVisitor delegate, final int classVersion, final boolean onReturn) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.onReturn = onReturn;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (!onReturn) {
                emitHook();
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            if (onReturn && opcode == Opcodes.RETURN) {
                emitHook();
            }
            super.visitInsn(opcode);
        }

        private void emitHook() {
            final Label done = new Label();
            final Label runtimeInstance = new Label();
            final Label runtimePartForm = new Label();
            final Label runtimeGlueForm = new Label();
            final Label runtimeDeformerForm = new Label();
            final Label keyformGlueForm = new Label();
            final Label deformerKeyform = new Label();
            final Label keyformPartForm = new Label();
            final Label popSkip = new Label();

            // Dispatch runtime instances (_instance != null) to mesh, part, glue, or deformer local epoch.
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(
                    Opcodes.GETFIELD,
                    WarpDeformHostDescriptors.ACFORM_OWNER,
                    WarpDeformHostDescriptors.ACFORM_INSTANCE_FIELD,
                    WarpDeformHostDescriptors.ACFORM_INSTANCE_DESCRIPTOR);
            mv.visitJumpInsn(Opcodes.IFNONNULL, runtimeInstance);

            emitActiveGuard(mv, classVersion, done);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, WarpDeformHostDescriptors.CART_MESH_FORM_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, keyformPartForm);
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.MESH_KEYFORM_EPOCH_PROPERTY);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(keyformPartForm);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, WarpDeformHostDescriptors.PART_FORM_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, keyformGlueForm);
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.TOPOLOGY_MUTATION_EPOCH_PROPERTY);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(keyformGlueForm);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, WarpDeformHostDescriptors.GLUE_FORM_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, deformerKeyform);
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_GLUE_EPOCH_PROPERTY);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(deformerKeyform);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.DEFORMER_MUTATION_PROPERTY, popSkip);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    WarpDeformHostDescriptors.ACFORM_OWNER,
                    WarpDeformHostDescriptors.ACFORM_GET_SOURCE_INTERNAL_METHOD,
                    WarpDeformHostDescriptors.ACFORM_GET_SOURCE_INTERNAL_DESCRIPTOR,
                    false);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, DEFORMER_MUTATION_MH_DESC, false);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(runtimeInstance);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, WarpDeformHostDescriptors.CART_MESH_FORM_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, runtimePartForm);
            emitActiveGuard(mv, classVersion, done);
            emitNotFastMeshTransformGuard(mv, classVersion, done);
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_MESH_EPOCH_PROPERTY);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(runtimePartForm);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, WarpDeformHostDescriptors.PART_FORM_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, runtimeGlueForm);
            emitActiveGuard(mv, classVersion, done);
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.TOPOLOGY_MUTATION_EPOCH_PROPERTY);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(runtimeGlueForm);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, WarpDeformHostDescriptors.GLUE_FORM_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, runtimeDeformerForm);
            emitActiveGuard(mv, classVersion, done);
            emitNotFastMeshTransformGuard(mv, classVersion, done);
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_GLUE_EPOCH_PROPERTY);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(runtimeDeformerForm);
            emitActiveGuard(mv, classVersion, done);
            emitNotFastMeshTransformGuard(mv, classVersion, done);
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_DEFORMER_EPOCH_PROPERTY);
            mv.visitJumpInsn(Opcodes.GOTO, done);

            mv.visitLabel(popSkip);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(done);
        }

        static void emitNotFastMeshTransformGuard(
                final MethodVisitor mv, final int classVersion, final Label skipLabel) {
            final Label popProceed = new Label();
            final Label proceed = new Label();
            SlotBridgeEmitter.emitGetSlot(mv, classVersion, WarpDeformSlotNames.FAST_MESH_TRANSFORM_THREAD_PROPERTY);
            mv.visitInsn(Opcodes.DUP);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, THREAD_LOCAL_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, popProceed);
            mv.visitTypeInsn(Opcodes.CHECKCAST, THREAD_LOCAL_OWNER);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, THREAD_LOCAL_OWNER, THREAD_LOCAL_GET_METHOD, THREAD_LOCAL_GET_DESC, false);
            mv.visitJumpInsn(Opcodes.IFNONNULL, skipLabel);
            mv.visitJumpInsn(Opcodes.GOTO, proceed);
            mv.visitLabel(popProceed);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(proceed);
        }
    }

    /**
     * Increments {@code localMeshEpoch} (and optionally {@code meshKeyformEpoch}) on method entry,
     * optionally skipping fast parallel mesh transforms.
     */
    public static final class LocalMeshEpochEntryAdapter extends MethodVisitor {

        private final int classVersion;
        private final boolean guardFastMeshTransform;
        private final boolean alsoMeshKeyformEpoch;
        private final boolean alsoDirectMeshEpoch;
        private final boolean alsoTopologyEpoch;

        /**
         * Creates a {@code LocalMeshEpochEntryAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param guardFastMeshTransform guardFastMeshTransform
         * @param alsoMeshKeyformEpoch alsoMeshKeyformEpoch
         * @param alsoDirectMeshEpoch alsoDirectMeshEpoch
         */
        public LocalMeshEpochEntryAdapter(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean guardFastMeshTransform,
                final boolean alsoMeshKeyformEpoch,
                final boolean alsoDirectMeshEpoch) {
            this(delegate, classVersion, guardFastMeshTransform, alsoMeshKeyformEpoch, alsoDirectMeshEpoch, false);
        }

        /**
         * Creates a {@code LocalMeshEpochEntryAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param guardFastMeshTransform guardFastMeshTransform
         * @param alsoMeshKeyformEpoch alsoMeshKeyformEpoch
         * @param alsoDirectMeshEpoch alsoDirectMeshEpoch
         * @param alsoTopologyEpoch alsoTopologyEpoch
         */
        public LocalMeshEpochEntryAdapter(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean guardFastMeshTransform,
                final boolean alsoMeshKeyformEpoch,
                final boolean alsoDirectMeshEpoch,
                final boolean alsoTopologyEpoch) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.guardFastMeshTransform = guardFastMeshTransform;
            this.alsoMeshKeyformEpoch = alsoMeshKeyformEpoch;
            this.alsoDirectMeshEpoch = alsoDirectMeshEpoch;
            this.alsoTopologyEpoch = alsoTopologyEpoch;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label done = new Label();
            emitActiveGuard(mv, classVersion, done);
            if (guardFastMeshTransform) {
                AcFormMutationAdapter.emitNotFastMeshTransformGuard(mv, classVersion, done);
            }
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_MESH_EPOCH_PROPERTY);
            if (alsoMeshKeyformEpoch) {
                emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.MESH_KEYFORM_EPOCH_PROPERTY);
            }
            if (alsoDirectMeshEpoch) {
                emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.DIRECT_LOCAL_MESH_EPOCH_PROPERTY);
            }
            if (alsoTopologyEpoch) {
                emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.TOPOLOGY_MUTATION_EPOCH_PROPERTY);
            }
            mv.visitLabel(done);
        }
    }

    /**
     * Increments {@code localDeformerEpoch} on entry into runtime deformer mutation hooks.
     *
     * <p>When {@code guardFastMeshTransform} is true, self-mutations executed inside incremental
     * coordinator evaluation (EDT re-interpolation and DAG evaluation on EDT/workers) are suppressed
     * via {@link WarpDeformSlotNames#FAST_MESH_TRANSFORM_THREAD_PROPERTY}.</p>
     */
    public static final class LocalDeformerEpochEntryAdapter extends MethodVisitor {

        private final int classVersion;
        private final boolean guardFastMeshTransform;
        private final boolean alsoGlueEpoch;

        /**
         * Creates a {@code LocalDeformerEpochEntryAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param guardFastMeshTransform guardFastMeshTransform
         */
        public LocalDeformerEpochEntryAdapter(
                final MethodVisitor delegate, final int classVersion, final boolean guardFastMeshTransform) {
            this(delegate, classVersion, guardFastMeshTransform, false);
        }

        /**
         * Creates a {@code LocalDeformerEpochEntryAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param guardFastMeshTransform guardFastMeshTransform
         * @param alsoGlueEpoch alsoGlueEpoch
         */
        public LocalDeformerEpochEntryAdapter(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean guardFastMeshTransform,
                final boolean alsoGlueEpoch) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.guardFastMeshTransform = guardFastMeshTransform;
            this.alsoGlueEpoch = alsoGlueEpoch;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label done = new Label();
            emitActiveGuard(mv, classVersion, done);
            if (guardFastMeshTransform) {
                AcFormMutationAdapter.emitNotFastMeshTransformGuard(mv, classVersion, done);
            }
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_DEFORMER_EPOCH_PROPERTY);
            if (alsoGlueEpoch) {
                emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_GLUE_EPOCH_PROPERTY);
            }
            mv.visitLabel(done);
        }
    }

    /**
     * Increments {@code localGlueEpoch} (and optionally {@code topologyMutationEpoch}) on entry into
     * {@code CGlue}/{@code CGlueSource}/{@code CGlueForm} mutation hooks.
     *
     * <p>When {@code guardFastMeshTransform} is true, self-mutations executed inside incremental
     * coordinator evaluation (including {@code updaterUpdateAffectersSubset}) are suppressed via
     * {@link WarpDeformSlotNames#FAST_MESH_TRANSFORM_THREAD_PROPERTY}.</p>
     */
    public static final class LocalGlueEpochEntryAdapter extends MethodVisitor {

        private final int classVersion;
        private final boolean guardFastMeshTransform;
        private final boolean alsoTopologyEpoch;

        /**
         * Creates a {@code LocalGlueEpochEntryAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param guardFastMeshTransform guardFastMeshTransform
         * @param alsoTopologyEpoch alsoTopologyEpoch
         */
        public LocalGlueEpochEntryAdapter(
                final MethodVisitor delegate,
                final int classVersion,
                final boolean guardFastMeshTransform,
                final boolean alsoTopologyEpoch) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.guardFastMeshTransform = guardFastMeshTransform;
            this.alsoTopologyEpoch = alsoTopologyEpoch;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label done = new Label();
            emitActiveGuard(mv, classVersion, done);
            if (guardFastMeshTransform) {
                AcFormMutationAdapter.emitNotFastMeshTransformGuard(mv, classVersion, done);
            }
            emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.LOCAL_GLUE_EPOCH_PROPERTY);
            if (alsoTopologyEpoch) {
                emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.TOPOLOGY_MUTATION_EPOCH_PROPERTY);
            }
            mv.visitLabel(done);
        }
    }

    /**
     * Records a mutated deformer source instance on entry into {@code ACDeformerSource}/{@code CWarpDeformerSource}.
     */
    public static final class DeformerSourceMutationAdapter extends MethodVisitor {

        private static final String DEFORMER_MUTATION_MH_DESC = "(Ljava/lang/Object;)V";

        private final int classVersion;
        private final boolean alsoTopologyEpoch;

        /**
         * Creates a {@code DeformerSourceMutationAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         */
        public DeformerSourceMutationAdapter(final MethodVisitor delegate, final int classVersion) {
            this(delegate, classVersion, false);
        }

        /**
         * Creates a {@code DeformerSourceMutationAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param alsoTopologyEpoch alsoTopologyEpoch
         */
        public DeformerSourceMutationAdapter(
                final MethodVisitor delegate, final int classVersion, final boolean alsoTopologyEpoch) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.alsoTopologyEpoch = alsoTopologyEpoch;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label done = new Label();
            final Label popSkip = new Label();
            emitActiveGuard(mv, classVersion, done);
            if (alsoTopologyEpoch) {
                emitAtomicSlotIncrement(mv, classVersion, WarpDeformSlotNames.TOPOLOGY_MUTATION_EPOCH_PROPERTY);
            }
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.DEFORMER_MUTATION_PROPERTY, popSkip);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, DEFORMER_MUTATION_MH_DESC, false);
            mv.visitJumpInsn(Opcodes.GOTO, done);
            mv.visitLabel(popSkip);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(done);
        }
    }

    /**
     * Entry fast path for {@code KeyformBindingSource.getKeyIndicesInRange()}.
     */
    public static final class KeyIndicesInRangeAdapter extends MethodVisitor {

        private static final String MH_DESC = "(Ljava/lang/Object;)Ljava/util/List;";

        private final int classVersion;

        /**
         * Creates a {@code KeyIndicesInRangeAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         */
        public KeyIndicesInRangeAdapter(final MethodVisitor delegate, final int classVersion) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label original = new Label();
            final Label popOriginal = new Label();
            emitActiveGuard(mv, classVersion, original);
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.KEYFORM_INDICES_IN_RANGE_PROPERTY, popOriginal);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_DESC, false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitJumpInsn(Opcodes.IFNULL, popOriginal);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(popOriginal);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(original);
        }
    }

    /**
     * Entry fast path for {@code KeyformGridSource.findKeyform(...)}.
     */
    public static final class FindKeyformAdapter extends MethodVisitor {

        private static final String MH_DESC = "(Ljava/lang/Object;Ljava/lang/Object;I)Ljava/lang/Object;";
        private static final String ORDINAL_METHOD = "ordinal";
        private static final String ORDINAL_DESC = "()I";

        private final int classVersion;
        private final boolean hasSearchType;

        /**
         * Creates a {@code FindKeyformAdapter} instance.
         * @param delegate delegate
         * @param classVersion classVersion
         * @param hasSearchType hasSearchType
         */
        public FindKeyformAdapter(final MethodVisitor delegate, final int classVersion, final boolean hasSearchType) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.hasSearchType = hasSearchType;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            final Label original = new Label();
            final Label popOriginal = new Label();
            emitActiveGuard(mv, classVersion, original);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitJumpInsn(Opcodes.IFNULL, original);
            if (hasSearchType) {
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitJumpInsn(Opcodes.IFNULL, original);
            }
            SlotBridgeEmitter.emitMethodHandleConsult(
                    mv, classVersion, WarpDeformSlotNames.KEYFORM_FIND_PROPERTY, popOriginal);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            if (hasSearchType) {
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        WarpDeformHostDescriptors.PARAMETER_KEY_SEARCH_TYPE_OWNER,
                        ORDINAL_METHOD,
                        ORDINAL_DESC,
                        false);
            } else {
                mv.visitInsn(Opcodes.ICONST_M1);
            }
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, MH_DESC, false);
            mv.visitInsn(Opcodes.DUP);
            SlotBridgeEmitter.emitGetSlot(mv, classVersion, WarpDeformSlotNames.KEYFORM_UNHANDLED_PROPERTY);
            mv.visitJumpInsn(Opcodes.IF_ACMPEQ, popOriginal);
            mv.visitTypeInsn(Opcodes.CHECKCAST, WarpDeformHostDescriptors.KEYFORM_ON_GRID_OWNER);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitLabel(popOriginal);
            mv.visitInsn(Opcodes.POP);
            mv.visitLabel(original);
        }
    }
}
