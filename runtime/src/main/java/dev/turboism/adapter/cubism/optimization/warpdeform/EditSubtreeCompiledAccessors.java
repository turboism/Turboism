package dev.turboism.adapter.cubism.optimization.warpdeform;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Compiles monomorphic bytecode host accessors for {@link EditSubtreeHandles}.
 *
 * <p>Eliminates per-call {@code MethodHandle.invokeExact} overhead on EDT and DAG worker loops by
 * generating direct typed virtual calls against verified Cubism host classes.
 */
public final class EditSubtreeCompiledAccessors {

    static final String GENERATED_PACKAGE_PREFIX =
            EditSubtreeCompiledAccessors.class.getPackageName().replace('.', '/') + "/";
    static final String GENERATED_CLASS_PREFIX = GENERATED_PACKAGE_PREFIX + "CompiledHostOps_";
    static final String OVERLAY_CLASS_PREFIX = GENERATED_PACKAGE_PREFIX + "CompiledOverlayOps_";
    static final String OPS_INTERNAL = HostOps.class.getName().replace('.', '/');
    static final String OVERLAY_OPS_INTERNAL = OverlayOps.class.getName().replace('.', '/');
    static final String OBJECT_INTERNAL = "java/lang/Object";
    static final String OBJECT_CTORS_DESC = "()V";

    // Host owners have exactly one declaration in this family; the compiler only names them here.
    static final String CMODEL = EditSubtreeHandles.CMODEL_OWNER;
    static final String CPARAM_SET = EditSubtreeHandles.CPARAM_SET_OWNER;
    static final String CPARAM = EditSubtreeHandles.CPARAM_OWNER;
    static final String CPARAM_SRC = EditSubtreeHandles.CPARAM_SRC_OWNER;
    static final String AC_CONTROLLABLE = EditSubtreeHandles.AC_CONTROLLABLE_OWNER;
    static final String AC_CONTROLLABLE_SRC = EditSubtreeHandles.AC_CONTROLLABLE_SOURCE_OWNER;
    static final String AC_FORM = EditSubtreeHandles.AC_FORM_OWNER;
    static final String AC_DEFORMER = EditSubtreeHandles.AC_DEFORMER_OWNER;
    static final String AC_DEFORMER_FORM = EditSubtreeHandles.AC_DEFORMER_FORM_OWNER;
    static final String AC_DEFORMER_SRC = EditSubtreeHandles.AC_DEFORMER_SOURCE_OWNER;
    static final String WARP_FORM = WarpDeformEditTarget.WARP_FORM_OWNER;
    static final String WARP_DEFORMER = WarpDeformEditTarget.WARP_DEFORMER_OWNER;
    static final String ROT_FORM = WarpDeformEditTarget.ROT_FORM_OWNER;
    static final String ROT_DEFORMER = EditSubtreeHandles.ROT_DEFORMER_OWNER;
    static final String ART_MESH = WarpDeformEditTarget.ART_MESH_OWNER;
    static final String ART_MESH_FORM = WarpDeformEditTarget.CART_MESH_FORM_OWNER;
    static final String ART_MESH_SRC = WarpDeformEditTarget.ART_MESH_SOURCE_OWNER;
    static final String CPART = EditSubtreeHandles.CPART_OWNER;
    static final String CPART_SRC = EditSubtreeHandles.CPART_SOURCE_OWNER;
    static final String CGLUE = EditSubtreeHandles.GLUE_OWNER;
    static final String CGLUE_SRC = EditSubtreeHandles.GLUE_SOURCE_OWNER;
    static final String CGLUE_FORM = EditSubtreeHandles.GLUE_FORM_OWNER;
    static final String AC_AFFECTER = EditSubtreeHandles.AC_AFFECTER_OWNER;
    static final String CFLOAT_COLOR = EditSubtreeHandles.CFLOAT_COLOR_OWNER;
    static final String CFLOAT_COLOR_DESC = "L" + CFLOAT_COLOR + ";";
    static final String COORD_TYPE = EditSubtreeHandles.COORD_TYPE_OWNER;
    static final String ICOPYABLE = EditSubtreeHandles.ICOPYABLE_OWNER;
    static final String IBLENDABLE = EditSubtreeHandles.IBLENDABLE_OWNER;
    static final String TRANSFORM_D = WarpDeformEditTarget.TRANSFORM_INTERFACE_OWNER;
    static final String KEYFORM_GRID_SRC = EditSubtreeHandles.KEYFORM_GRID_SOURCE_OWNER;
    static final String KEYFORM_BINDING_SRC = WarpDeformEditTarget.KEYFORM_BINDING_SOURCE_OWNER;
    static final String CPART_GUID = EditSubtreeHandles.CPART_GUID_OWNER;
    static final String MORPH_SET = EditSubtreeHandles.MORPH_SET_OWNER;
    static final String EXT_MORPH_SET = EditSubtreeHandles.EXT_MORPH_SET_OWNER;
    static final String CDEFORMER_GUID = EditSubtreeHandles.DEFORMER_GUID_OWNER;
    static final String CDRAWABLE_GUID = EditSubtreeHandles.DRAWABLE_GUID_OWNER;
    static final String CPARAM_GUID = EditSubtreeHandles.CPARAM_GUID_OWNER;
    static final String GMESH_CONTAINER = WarpDeformEditTarget.GMESH_CONTAINER_OWNER;
    static final String GMESH_BASE = WarpDeformEditTarget.MESH_BASE_OWNER;
    static final String GENTITY = WarpDeformEditTarget.GENTITY_OWNER;
    static final String GTRANSFORM = WarpDeformEditTarget.GTRANSFORM_OWNER;
    static final String GVECTOR3 = WarpDeformEditTarget.GVECTOR3_OWNER;
    static final String GSIMPLE_MESH_ENTITY = WarpDeformEditTarget.SIMPLE_MESH_ENTITY_OWNER;
    static final String GSIMPLE_LINES_ENTITY = WarpDeformEditTarget.SIMPLE_LINES_ENTITY_OWNER;
    static final String AG_RENDERER = WarpDeformEditTarget.RENDERER_OWNER;
    static final String GMESH_RENDERER = WarpDeformEditTarget.GMESH_RENDERER_OWNER;
    static final String GLINE_RENDERER = WarpDeformEditTarget.GLINE_RENDERER_OWNER;
    static final String GMATERIAL = WarpDeformEditTarget.GMATERIAL_OWNER;
    static final String SORTING_LAYER = WarpDeformEditTarget.SORTING_LAYER_OWNER;
    static final String FLOAT_BUFFER = WarpDeformEditTarget.FLOAT_BUFFER_OWNER;
    static final String INT_BUFFER = WarpDeformEditTarget.INT_BUFFER_OWNER;
    static final String CCOLOR = WarpDeformEditTarget.CCOLOR_OWNER;
    static final String COPY_INFO = WarpDeformEditTarget.COPY_INFO_OWNER;
    static final String CARRAY_LIST = WarpDeformEditTarget.CARRAY_LIST_OWNER;

    static final String DESC_OBJ_TO_OBJ = "(Ljava/lang/Object;)Ljava/lang/Object;";
    static final String DESC_OBJ_TO_LIST = "(Ljava/lang/Object;)Ljava/util/List;";
    static final String DESC_OBJ_TO_INT = "(Ljava/lang/Object;)I";
    static final String DESC_OBJ_TO_LONG = "(Ljava/lang/Object;)J";
    static final String DESC_OBJ_TO_FLOAT = "(Ljava/lang/Object;)F";
    static final String DESC_OBJ_TO_BOOL = "(Ljava/lang/Object;)Z";
    static final String DESC_OBJ_TO_FLOATS = "(Ljava/lang/Object;)[F";
    static final String DESC_OBJ_TO_INTS = "(Ljava/lang/Object;)[I";
    static final String DESC_OBJ_TO_LONGS = "(Ljava/lang/Object;)[J";
    static final String DESC_OBJ_VOID = "(Ljava/lang/Object;)V";
    static final String DESC_OBJ_OBJ_VOID = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    static final String DESC_OBJ_INT_VOID = "(Ljava/lang/Object;I)V";
    static final String DESC_OBJ_FLOATS_VOID = "(Ljava/lang/Object;[F)V";
    static final String DESC_OBJ_INTS_VOID = "(Ljava/lang/Object;[I)V";
    static final String DESC_OBJ_BOOL_VOID = "(Ljava/lang/Object;Z)V";
    static final String DESC_OBJ_FLOAT_VOID = "(Ljava/lang/Object;F)V";
    static final String DESC_OBJ_LONG_VOID = "(Ljava/lang/Object;J)V";
    static final String DESC_OBJ_OBJ_OBJ = "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    static final String DESC_OBJ_OBJ_BOOL = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    static final String DESC_OBJ_OBJ_BOOL_VOID = "(Ljava/lang/Object;Ljava/lang/Object;Z)V";
    static final String DESC_OBJ_OBJ_OBJ_VOID = "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    static final String DESC_OBJ_OBJ_FLOAT_VOID = "(Ljava/lang/Object;Ljava/lang/Object;F)V";

    static final AtomicLong CLASS_SEQ = new AtomicLong(0L);
    static final float UNIT_SCALE = 1.0f;

    private EditSubtreeCompiledAccessors() {}

    /**
     * Compiles a direct bytecode {@link HostOps} accessor against {@code hostLoader}.
     *
     * @param hostLoader admitted Cubism host class loader
     * @return compiled accessor instance, or {@code null} if the loader lacks required host types
     */
    static HostOps tryCompile(final ClassLoader hostLoader) {
        return EditSubtreeHostOpsEmitter.tryCompile(hostLoader);
    }

    /** Creates a fallback {@link HostOps} delegating every call to {@link EditSubtreeHandles}. */
    static HostOps fallback(final EditSubtreeHandles handles) {
        return new EditSubtreeFallbackHostOps(handles);
    }

    /**
     * Compiles a monomorphic {@link OverlayOps} accessor class against {@code hostLoader}.
     * Returns {@code null} when overlay host types are absent, allowing {@link EditSubtreeFallbackHostOps}
     * or MethodHandle fallback.
     */
    static OverlayOps tryCompileOverlay(final ClassLoader hostLoader) {
        return EditSubtreeOverlayAndKeyformEmitter.tryCompileOverlay(hostLoader);
    }

    static KeyformOps tryCompileKeyform(final ClassLoader hostLoader) {
        return EditSubtreeOverlayAndKeyformEmitter.tryCompileKeyform(hostLoader);
    }

    static void emitDefaultConstructor(final ClassWriter cw) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", OBJECT_CTORS_DESC, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT_INTERNAL, "<init>", OBJECT_CTORS_DESC, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    static void emitColorChannelCopy(
            final MethodVisitor mv, final int dstSlot, final int srcSlot, final String getter, final String setter) {
        mv.visitVarInsn(Opcodes.ALOAD, dstSlot);
        mv.visitVarInsn(Opcodes.ALOAD, srcSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, getter, "()F", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, setter, "(F)V", false);
    }

    static void emitMultiplyFloatColor(
            final MethodVisitor mv, final int dstSlot, final int localSlot, final int parentSlot) {
        emitColorChannelCopy(mv, dstSlot, localSlot, "getA", "setA");
        emitColorChannelMultiply(mv, dstSlot, localSlot, parentSlot, "getR", "setR");
        emitColorChannelMultiply(mv, dstSlot, localSlot, parentSlot, "getG", "setG");
        emitColorChannelMultiply(mv, dstSlot, localSlot, parentSlot, "getB", "setB");
    }

    private static void emitColorChannelMultiply(
            final MethodVisitor mv,
            final int dstSlot,
            final int localSlot,
            final int parentSlot,
            final String getter,
            final String setter) {
        mv.visitVarInsn(Opcodes.ALOAD, dstSlot);
        mv.visitVarInsn(Opcodes.ALOAD, localSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, getter, "()F", false);
        mv.visitVarInsn(Opcodes.ALOAD, parentSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, getter, "()F", false);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, setter, "(F)V", false);
    }

    static void emitScreenFloatColor(
            final MethodVisitor mv, final int dstSlot, final int localSlot, final int parentSlot) {
        emitColorChannelCopy(mv, dstSlot, localSlot, "getA", "setA");
        emitColorChannelScreen(mv, dstSlot, localSlot, parentSlot, "getR", "setR");
        emitColorChannelScreen(mv, dstSlot, localSlot, parentSlot, "getG", "setG");
        emitColorChannelScreen(mv, dstSlot, localSlot, parentSlot, "getB", "setB");
    }

    private static void emitColorChannelScreen(
            final MethodVisitor mv,
            final int dstSlot,
            final int localSlot,
            final int parentSlot,
            final String getter,
            final String setter) {
        // (l + p) - (l * p) preserving IEEE 754 float order
        mv.visitVarInsn(Opcodes.ALOAD, dstSlot);
        mv.visitVarInsn(Opcodes.ALOAD, localSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, getter, "()F", false);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, parentSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, getter, "()F", false);
        mv.visitInsn(Opcodes.DUP_X1);
        mv.visitInsn(Opcodes.FADD);
        mv.visitInsn(Opcodes.DUP_X2);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitInsn(Opcodes.FSUB);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFLOAT_COLOR, setter, "(F)V", false);
    }

    static void emitUnaryVirtual(
            final ClassWriter cw,
            final String name,
            final String desc,
            final String owner,
            final String targetMethod,
            final String targetDesc) {
        emitUnaryVirtual(cw, name, desc, owner, targetMethod, targetDesc, Opcodes.ARETURN);
    }

    static void emitUnaryVirtual(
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

    static void emitBinaryVirtual(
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

    static void emitBinaryVoidVirtual(
            final ClassWriter cw,
            final String name,
            final String owner,
            final String targetMethod,
            final String targetDesc,
            final String argType) {
        emitBinaryVoidVirtual(cw, name, DESC_OBJ_OBJ_VOID, owner, targetMethod, targetDesc, argType);
    }

    static void emitBinaryVoidVirtual(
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

    static void emitVoidVirtual(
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

    static void emitSetterIntVirtual(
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

    static void emitSetterBoolVirtual(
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

    static void emitSetterFloatVirtual(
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

    static void emitSetterLongVirtual(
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

    /** Direct host-accessor contract invoked by subtree coordination and topology caches. */
    public interface HostOps {

        /** Returns all deformers attached to {@code model}. */
        List<?> modelGetAllDeformers(Object model);

        /** Returns all ArtMeshes attached to {@code model}. */
        List<?> modelGetAllArtMeshes(Object model);

        /** Returns all parts attached to {@code model}. */
        List<?> modelGetAllParts(Object model);

        /** Returns all ArtPaths attached to {@code model}. */
        List<?> modelGetAllArtPaths(Object model);

        /** Returns all affecters attached to {@code model}. */
        List<?> modelGetAllAffecters(Object model);

        /** Returns the parameter set owned by {@code model}. */
        Object modelGetParameterSet(Object model);

        /** Resolves a deformer by {@code guid} on {@code model}. */
        Object modelGetDeformer(Object model, Object guid);

        /** Reads the last updated timestamp in milliseconds from {@code model}. */
        long modelGetLastUpdatedTime(Object model);

        /** Updates the last updated timestamp in milliseconds on {@code model}. */
        void modelSetLastUpdatedTime(Object model, long timeMs);

        /** Reads the update version counter from {@code paramSet}. */
        int paramSetGetUpdateVersion(Object paramSet);

        /** Returns all parameters in {@code paramSet}. */
        List<?> paramSetGetParameters(Object paramSet);

        /** Returns the source of {@code deformer}. */
        Object deformerGetSource(Object deformer);

        /** Reads the update version of a controllable {@code source}. */
        int sourceGetUpdateVersion(Object source);

        /** Reads the last synchronized update version of {@code deformer}. */
        int deformerGetCopiedUpdateVersion(Object deformer);

        /** Checks whether {@code deformer} requires deformed-form recalculation. */
        boolean deformerGetDirtyDeformedForm(Object deformer);

        /** Sets the dirty deformed-form flag on {@code deformer}. */
        void deformerSetDirtyDeformedForm(Object deformer, boolean dirty);

        /** Checks whether {@code deformer} or any ancestor lies outside parameters. */
        boolean deformerIsParamOutsideHierarchy(Object deformer);

        /** Returns the interpolated form of {@code deformer}. */
        Object deformerGetInterpolatedForm(Object deformer);

        /** Returns the deformed form of {@code deformer}. */
        Object deformerGetDeformedForm(Object deformer);

        /** Returns the affected form of {@code deformer}. */
        Object deformerGetAffectedForm(Object deformer);

        /** Returns the active calculated form of {@code deformer}. */
        Object deformerGetCalculatedForm(Object deformer);

        /** Returns the local animated form of {@code deformer}. */
        Object deformerGetLocalAnimatedForm(Object deformer);

        /** Returns the animated form of {@code deformer}. */
        Object deformerGetAnimatedForm(Object deformer);

        /** Returns the pre-deform form of {@code deformer}. */
        Object deformerGetPreDeformForm(Object deformer);

        /** Returns the pre-clamp morphed form of {@code deformer}. */
        Object deformerGetPreClampMorphedForm(Object deformer);

        /** Stores the pre-clamp morphed form on {@code deformer}. */
        void deformerSetPreClampMorphedForm(Object deformer, Object form);

        /** Returns the GUID of {@code deformer}. */
        Object deformerGetGuid(Object deformer);

        /** Returns the parent target deformer GUID of {@code deformer}. */
        Object deformerGetTargetGuid(Object deformer);

        /** Assigns the deformed form buffer on {@code deformer}. */
        void deformerSetDeformedForm(Object deformer, Object form);

        /** Returns the backing float coordinates of warp {@code form}. */
        float[] warpFormGetPositions(Object form);

        /** Replaces the backing float coordinates of warp {@code form}. */
        void warpFormSetPositions(Object form, float[] positions);

        /** Reads origin X coordinate of rotation deformer {@code form}. */
        float rotFormGetOriginX(Object form);

        /** Reads origin Y coordinate of rotation deformer {@code form}. */
        float rotFormGetOriginY(Object form);

        /** Reads the local scale of rotation deformer {@code form}. */
        float rotFormGetScale(Object form);

        /** Reads the local angle of rotation deformer {@code form}. */
        float rotFormGetAngle(Object form);

        /** Checks horizontal reflection flag on rotation deformer {@code form}. */
        boolean rotFormIsReflectX(Object form);

        /** Checks vertical reflection flag on rotation deformer {@code form}. */
        boolean rotFormIsReflectY(Object form);

        /** Writes origin X coordinate of rotation deformer {@code form}. */
        void rotFormSetOriginX(Object form, float originX);

        /** Writes origin Y coordinate of rotation deformer {@code form}. */
        void rotFormSetOriginY(Object form, float originY);

        /** Writes the local scale of rotation deformer {@code form}. */
        void rotFormSetScale(Object form, float scale);

        /** Writes the local angle of rotation deformer {@code form}. */
        void rotFormSetAngle(Object form, float angle);

        /** Writes horizontal reflection flag on rotation deformer {@code form}. */
        void rotFormSetReflectX(Object form, boolean reflectX);

        /** Writes vertical reflection flag on rotation deformer {@code form}. */
        void rotFormSetReflectY(Object form, boolean reflectY);

        /** Returns keyforms stored on {@code source}. */
        List<?> sourceGetKeyforms(Object source);

        /** Returns the default keyform on {@code source}. */
        Object sourceGetDefaultKeyForm(Object source);

        /** Returns the extended keyform grid source when active on {@code source}. */
        Object sourceGetExtKeyformGrid(Object source);

        /** Returns the base keyform grid source on {@code source}. */
        Object sourceGetKeyformGrid(Object source);

        /** Returns the coordinate type on {@code source}. */
        Object sourceGetCoordType(Object source);

        /** Returns morph targets declared on {@code source}. */
        List<?> sourceGetMorphTargets(Object source);

        /** Returns the base morph-target set on {@code source}. */
        Object sourceGetMorphSet(Object source);

        /** Returns the extended morph-target set when active on {@code source}. */
        Object sourceGetExtMorphSet(Object source);

        /** Checks direct visibility on controllable {@code source}. */
        boolean controllableSourceIsVisible(Object source);

        /** Checks hierarchical visibility on controllable {@code source}. */
        boolean controllableSourceIsVisibleHierarchy(Object source);

        /** Returns enclosing parent {@code CPartSource} of {@code source}, or {@code null}. */
        Object controllableSourceGetParent(Object source);

        /** Returns enclosing parent {@code CPartGuid} of {@code source}, or {@code null}. */
        Object controllableSourceGetParentGuid(Object source);

        /** Checks runtime invisibility on {@code mesh}. */
        boolean meshIsInvisible(Object mesh);

        /** Returns the source object of {@code mesh}. */
        Object meshGetSource(Object mesh);

        /** Reads the mesh structure version on {@code source}. */
        int meshSourceGetMeshVersion(Object source);

        /** Reads copied mesh structure version on {@code mesh}. */
        int meshGetCopiedMeshVersion(Object mesh);

        /** Reads draw order on {@code mesh}. */
        int meshGetDrawOrder(Object mesh);

        /** Returns the interpolated form of {@code mesh}. */
        Object meshGetInterpolatedForm(Object mesh);

        /** Returns the deformed form of {@code mesh}. */
        Object meshGetDeformedForm(Object mesh);

        /** Returns the affected form of {@code mesh}. */
        Object meshGetAffectedForm(Object mesh);

        /** Returns the calculated form of {@code mesh}. */
        Object meshGetCalculatedForm(Object mesh);

        /** Returns the local animated form of {@code mesh}. */
        Object meshGetLocalAnimatedForm(Object mesh);

        /** Returns the animated form of {@code mesh}. */
        Object meshGetAnimatedForm(Object mesh);

        /** Returns vertex positions backing ArtMesh {@code form}. */
        float[] meshFormGetPositions(Object form);

        /** Returns the mesh container component of {@code mesh}. */
        Object meshGetContainer(Object mesh);

        /** Returns the underlying GMesh from {@code container}. */
        Object meshContainerGetMesh(Object container);

        /** Returns vertex positions from underlying {@code meshBase}. */
        float[] meshBaseGetPositions(Object meshBase);

        /** Returns the GUID of {@code mesh}. */
        Object meshGetGuid(Object mesh);

        /** Returns the parent deformer GUID of {@code mesh}. */
        Object meshGetTargetGuid(Object mesh);

        /** Reads opacity on ArtMesh {@code form}. */
        float meshFormGetOpacity(Object form);

        /** Returns multiply color on ArtMesh {@code form}. */
        Object meshFormGetMultiplyColor(Object form);

        /** Returns screen color on ArtMesh {@code form}. */
        Object meshFormGetScreenColor(Object form);

        /** Returns the source object of {@code part}. */
        Object partGetSource(Object part);

        /** Checks direct visibility on {@code partSource}. */
        boolean partSourceIsVisible(Object partSource);

        /** Checks hierarchical visibility on {@code partSource}. */
        boolean partSourceIsVisibleHierarchy(Object partSource);

        /** Reads draw order on {@code part}. */
        int partGetDrawOrder(Object part);

        /** Returns the interpolated form of {@code part}. */
        Object partGetInterpolatedForm(Object part);

        /** Returns the source object of {@code glue}. */
        Object glueGetSource(Object glue);

        /** Returns the interpolated form of {@code glue}. */
        Object glueGetInterpolatedForm(Object glue);

        /** Reads cached edit version from {@code glue} affecter. */
        int glueGetCachedEditVersion(Object glue);

        /** Reads source edit version from {@code glueSource}. */
        int glueSourceGetEditVersion(Object glueSource);

        /** Reads glue intensity from {@code form}. */
        float glueFormGetIntensity(Object form);

        /** Returns the live vertex weight array owned by {@code glueSource}. */
        float[] glueSourceGetWeights(Object glueSource);

        /** Returns the bound vertex UID array owned by {@code glueSource}. */
        long[] glueSourceGetBindVertexUids(Object glueSource);

        /** Returns the first ArtMesh GUID linked by {@code glueSource}. */
        Object glueSourceGetMeshAGuid(Object glueSource);

        /** Returns the second ArtMesh GUID linked by {@code glueSource}. */
        Object glueSourceGetMeshBGuid(Object glueSource);

        /** Reads parameter value from {@code param}. */
        float paramGetValue(Object param);

        /** Returns the GUID of {@code param}. */
        Object paramGetGuid(Object param);

        /** Returns the source of {@code param}. */
        Object paramGetSource(Object param);

        /** Returns the GUID of {@code paramSource}. */
        Object paramSourceGetGuid(Object paramSource);

        /** Reads the maximum parameter value from {@code paramSource}. */
        float paramSourceGetMaxValue(Object paramSource);

        /** Reads red channel from {@code floatColor}. */
        float colorGetR(Object floatColor);

        /** Reads green channel from {@code floatColor}. */
        float colorGetG(Object floatColor);

        /** Reads blue channel from {@code floatColor}. */
        float colorGetB(Object floatColor);

        /** Reads alpha channel from {@code floatColor}. */
        float colorGetA(Object floatColor);

        /** Writes red channel on {@code floatColor}. */
        void colorSetR(Object floatColor, float value);

        /** Writes green channel on {@code floatColor}. */
        void colorSetG(Object floatColor, float value);

        /** Writes blue channel on {@code floatColor}. */
        void colorSetB(Object floatColor, float value);

        /** Writes alpha channel on {@code floatColor}. */
        void colorSetA(Object floatColor, float value);

        /** Clamps {@code floatColor} channels to valid bounds. */
        Object floatColorClamp(Object floatColor);

        /** Returns the source owning {@code form}. */
        Object formGetSource(Object form);

        /** Reads edit version counter on {@code form}. */
        int formGetEditVersion(Object form);

        /** Checks whether {@code form} evaluated outside parameter bounds. */
        boolean formIsParameterOutside(Object form);

        /** Reads opacity on deformer {@code form}. */
        float deformerFormGetOpacity(Object form);

        /** Returns multiply color on deformer {@code form}. */
        Object deformerFormGetMultiplyColor(Object form);

        /** Returns screen color on deformer {@code form}. */
        Object deformerFormGetScreenColor(Object form);

        /** Writes opacity on deformer {@code form}. */
        void deformerFormSetOpacity(Object form, float opacity);

        /** Reads coordinate type on deformer {@code form}. */
        Object deformerFormGetCoordType(Object form);

        /** Writes coordinate type on deformer {@code form}. */
        void deformerFormSetCoordType(Object form, Object coordType);

        /** Resets blendable {@code form} accumulators to zero. */
        void formZero(Object form);

        /** Accumulates weighted {@code src} into {@code dst}. */
        void formBlend(Object dst, Object src, float weight);

        /** Finalizes accumulated blend state on {@code form}. */
        void formPostBlend(Object form);

        /** Checks structural compatibility between forms {@code a} and {@code b}. */
        boolean formIsCompatible(Object a, Object b);

        /** Deep-copies {@code form} using {@code copyInfo}. */
        Object formDeepCopy(Object form, Object copyInfo);

        /** Reinitializes {@code dst} from {@code src} using {@code copyInfo}. */
        void formReinit(Object dst, Object src, Object copyInfo);

        /** Computes cumulative scale, opacity, and tint colors for {@code deformer}. */
        void updateDeformerTotals(Object deformer, Object parent, boolean isRotation);

        /** Transforms child {@code deformer} using {@code parent} and clears dirty state. */
        void transformDeformerIfChild(Object deformer, Object parent);

        /** Ensures buffer compatibility and transforms {@code mesh} through {@code parent}. */
        void prepareAndTransformArtMesh(Object mesh, Object parent, Object canvasCoordType);
    }

    /**
     * Compiled monomorphic host accessor contract for hot deformer corner and grid-line overlays.
     */
    public interface OverlayOps {

        /** Returns the {@code GTransform} component on {@code entity}. */
        Object entityGetTransform(Object entity);

        /** Returns the position {@code GVector3} on {@code transform}. */
        Object transformGetPosition(Object transform);

        /** Writes the Z coordinate on position {@code vec3}. */
        void vec3SetZ(Object vec3, float z);

        /** Returns the mesh container component on {@code entity}. */
        Object simpleMeshEntityGetContainer(Object entity);

        /** Returns the mesh renderer component on {@code entity}. */
        Object simpleMeshEntityGetRenderer(Object entity);

        /** Returns the underlying {@code GMesh} from {@code container}. */
        Object meshContainerGetMesh(Object container);

        /** Returns the {@code GMaterial} on {@code renderer}. */
        Object rendererGetMaterial(Object renderer);

        /** Returns the line renderer component on {@code entity}. */
        Object simpleLinesEntityGetRenderer(Object entity);

        /** Assigns {@code layer} onto line or mesh {@code renderer}. */
        void rendererSetSortingLayer(Object renderer, Object layer);

        /** Reads geometry step on line {@code renderer}. */
        int lineRendererGetStep(Object renderer);

        /** Sets geometry step on line {@code renderer}. */
        void lineRendererSetStep(Object renderer, int step);

        /** Returns position vertices on line {@code renderer}. */
        float[] lineRendererGetPositions(Object renderer);

        /** Sets position vertices on line {@code renderer}. */
        void lineRendererSetPositions(Object renderer, float[] positions);

        /** Returns index buffer values on line {@code renderer}. */
        int[] lineRendererGetIndices(Object renderer);

        /** Sets index buffer values on line {@code renderer}. */
        void lineRendererSetIndices(Object renderer, int[] indices);

        /** Rebuilds line mesh buffers on {@code renderer}. */
        void lineRendererUpdateMeshData(Object renderer);

        /** Returns position GPU buffer wrapper on line {@code renderer}. */
        Object lineRendererGetPositionsBuffer(Object renderer);

        /** Returns vertex position array on {@code mesh}. */
        float[] meshGetPositions(Object mesh);

        /** Returns index array on {@code mesh}. */
        int[] meshGetIndices(Object mesh);

        /** Returns float position GPU buffer wrapper on {@code mesh}. */
        Object meshGetPositionsBuffer(Object mesh);

        /** Returns int index GPU buffer wrapper on {@code mesh}. */
        Object meshGetIndicesBuffer(Object mesh);

        /** Uploads modified float GPU buffer contents. */
        void floatBufferUpload(Object buffer);

        /** Uploads modified int GPU buffer contents. */
        void intBufferUpload(Object buffer);

        /** Reads red channel on {@code color}. */
        float colorGetRed(Object color);

        /** Reads green channel on {@code color}. */
        float colorGetGreen(Object color);

        /** Reads blue channel on {@code color}. */
        float colorGetBlue(Object color);

        /** Reads alpha channel on {@code color}. */
        float colorGetAlpha(Object color);
    }

    /**
     * Compiled monomorphic host accessor contract for hot keyform grid and binding lookups.
     */
    public interface KeyformOps {

        /** Returns the list of parameter bindings on {@code grid}. */
        List<?> gridGetKeyformBindings(Object grid);

        /** Returns the flat list of keyforms on {@code grid}. */
        List<?> gridGetKeyformsOnGrid(Object grid);

        /** Returns the parameter guid bound to {@code binding}. */
        Object bindingGetParameterGuid(Object binding);

        /** Returns the parameter source bound to {@code binding}. */
        Object bindingGetParameter(Object binding);

        /** Returns the list of key values on {@code binding}. */
        List<?> bindingGetKeys(Object binding);

        /** Returns whether {@code paramSource} enables repeat wrapping. */
        boolean paramSourceIsRepeat(Object paramSource);

        /** Returns the minimum range limit on {@code paramSource}. */
        float paramSourceGetRangeMin(Object paramSource);

        /** Returns the maximum range limit on {@code paramSource}. */
        float paramSourceGetRangeMax(Object paramSource);

        /** Returns the key snap epsilon on {@code paramSource}. */
        float paramSourceGetSnapEpsilon(Object paramSource);

        /** Looks up a parameter instance in {@code paramSet} by {@code paramGuid}. */
        Object paramSetGet(Object paramSet, Object paramGuid);

        /** Reads the current scalar value on {@code param}. */
        float paramGetValue(Object param);
    }
}
