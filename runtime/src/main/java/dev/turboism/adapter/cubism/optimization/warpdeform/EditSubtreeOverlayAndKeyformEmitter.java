package dev.turboism.adapter.cubism.optimization.warpdeform;

import static dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCompiledAccessors.*;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCompiledAccessors.KeyformOps;
import dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCompiledAccessors.OverlayOps;
import dev.turboism.core.reflect.HostAccessorFactory;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.reflect.Method;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Bytecode emitter for {@link OverlayOps} and {@link KeyformOps} compiled accessors.
 */
final class EditSubtreeOverlayAndKeyformEmitter {

    private EditSubtreeOverlayAndKeyformEmitter() {}

    /**
     * Compiles a monomorphic {@link OverlayOps} accessor class against {@code hostLoader}.
     * Returns {@code null} when overlay host types are absent, allowing {@link FallbackHostOps}
     * or MethodHandle fallback.
     */
    static OverlayOps tryCompileOverlay(final ClassLoader hostLoader) {
        if (hostLoader == null || !hasAllRequiredOverlayClasses(hostLoader)) {
            return null;
        }
        try {
            final long id = CLASS_SEQ.incrementAndGet();
            final String internalName = OVERLAY_CLASS_PREFIX + id;
            final byte[] bytecode = generateOverlayBytecode(internalName, hostLoader);
            return HostAccessorFactory.defineBridgedInstance(
                    hostLoader,
                    OverlayOps.class.getClassLoader(),
                    internalName.replace('/', '.'),
                    bytecode,
                    OverlayOps.class);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static boolean hasAllRequiredOverlayClasses(final ClassLoader loader) {
        final String[][] checks = {
            {GENTITY, "getTransform"},
            {GTRANSFORM, "getPosition"},
            {GVECTOR3, "setZ"},
            {GSIMPLE_MESH_ENTITY, "getMeshContainer"},
            {GSIMPLE_LINES_ENTITY, "getLineRenderer"},
            {AG_RENDERER, "setSortingLayer"},
            {GLINE_RENDERER, "updateMeshData"},
            {GMESH_CONTAINER, "getMesh"},
            {GMESH_BASE, "getIndices"},
            {FLOAT_BUFFER, OptimizationDeformHostNames.FLOAT_BUFFER_MEMBER_L},
            {INT_BUFFER, OptimizationDeformHostNames.INT_BUFFER_MEMBER_L},
            {CCOLOR, "getRed"}
        };
        for (final String[] check : checks) {
            try {
                final Class<?> type = HostClassCache.load(loader, check[0].replace('/', '.'), false);
                boolean found = false;
                for (final Method method : type.getMethods()) {
                    if (method.getName().equals(check[1])) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    return false;
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return false;
            }
        }
        return true;
    }

    private static byte[] generateOverlayBytecode(final String internalName, final ClassLoader hostLoader) {
        final ClassWriter cw = HostClassWriters.newFrameWriter(hostLoader);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                internalName,
                null,
                OBJECT_INTERNAL,
                new String[] {OVERLAY_OPS_INTERNAL});
        emitDefaultConstructor(cw);
        emitUnaryVirtual(cw, "entityGetTransform", DESC_OBJ_TO_OBJ, GENTITY, "getTransform", "()L" + GTRANSFORM + ";");
        emitUnaryVirtual(
                cw, "transformGetPosition", DESC_OBJ_TO_OBJ, GTRANSFORM, "getPosition", "()L" + GVECTOR3 + ";");
        emitSetterFloatVirtual(cw, "vec3SetZ", GVECTOR3, "setZ");
        emitUnaryVirtual(
                cw,
                "simpleMeshEntityGetContainer",
                DESC_OBJ_TO_OBJ,
                GSIMPLE_MESH_ENTITY,
                "getMeshContainer",
                "()L" + GMESH_CONTAINER + ";");
        emitUnaryVirtual(
                cw,
                "simpleMeshEntityGetRenderer",
                DESC_OBJ_TO_OBJ,
                GSIMPLE_MESH_ENTITY,
                "getMeshRenderer",
                "()L" + GMESH_RENDERER + ";");
        emitUnaryVirtual(
                cw, "meshContainerGetMesh", DESC_OBJ_TO_OBJ, GMESH_CONTAINER, "getMesh", "()L" + GMESH_BASE + ";");
        emitUnaryVirtual(
                cw, "rendererGetMaterial", DESC_OBJ_TO_OBJ, AG_RENDERER, "getMaterial", "()L" + GMATERIAL + ";");
        emitUnaryVirtual(
                cw,
                "simpleLinesEntityGetRenderer",
                DESC_OBJ_TO_OBJ,
                GSIMPLE_LINES_ENTITY,
                "getLineRenderer",
                "()L" + GLINE_RENDERER + ";");
        emitBinaryVoidVirtual(
                cw,
                "rendererSetSortingLayer",
                AG_RENDERER,
                "setSortingLayer",
                "(L" + SORTING_LAYER + ";)V",
                SORTING_LAYER);
        emitUnaryVirtual(cw, "lineRendererGetStep", DESC_OBJ_TO_INT, GLINE_RENDERER, "getStep", "()I", Opcodes.IRETURN);
        emitSetterIntVirtual(cw, "lineRendererSetStep", GLINE_RENDERER, "setStep");
        emitUnaryVirtual(cw, "lineRendererGetPositions", DESC_OBJ_TO_FLOATS, GLINE_RENDERER, "getPositions", "()[F");
        emitBinaryVoidVirtual(
                cw, "lineRendererSetPositions", DESC_OBJ_FLOATS_VOID, GLINE_RENDERER, "setPositions", "([F)V", null);
        emitUnaryVirtual(cw, "lineRendererGetIndices", DESC_OBJ_TO_INTS, GLINE_RENDERER, "getIndices", "()[I");
        emitBinaryVoidVirtual(
                cw, "lineRendererSetIndices", DESC_OBJ_INTS_VOID, GLINE_RENDERER, "setIndices", "([I)V", null);
        emitVoidVirtual(cw, "lineRendererUpdateMeshData", GLINE_RENDERER, "updateMeshData", "()V");
        emitUnaryVirtual(
                cw,
                "lineRendererGetPositionsBuffer",
                DESC_OBJ_TO_OBJ,
                GLINE_RENDERER,
                "getPositionsBuffer",
                "()L" + FLOAT_BUFFER + ";");
        emitUnaryVirtual(cw, "meshGetPositions", DESC_OBJ_TO_FLOATS, GMESH_BASE, "getPositions", "()[F");
        emitUnaryVirtual(cw, "meshGetIndices", DESC_OBJ_TO_INTS, GMESH_BASE, "getIndices", "()[I");
        emitUnaryVirtual(
                cw,
                "meshGetPositionsBuffer",
                DESC_OBJ_TO_OBJ,
                GMESH_BASE,
                "getPositionsBuffer",
                "()L" + FLOAT_BUFFER + ";");
        emitUnaryVirtual(
                cw, "meshGetIndicesBuffer", DESC_OBJ_TO_OBJ, GMESH_BASE, "getIndicesBuffer", "()L" + INT_BUFFER + ";");
        emitVoidVirtual(
                cw,
                "floatBufferUpload",
                FLOAT_BUFFER,
                OptimizationDeformHostNames.FLOAT_BUFFER_GENERATE_OVERLAY_BYTECODE_MEMBER_L,
                "()V");
        emitVoidVirtual(
                cw,
                "intBufferUpload",
                INT_BUFFER,
                OptimizationDeformHostNames.INT_BUFFER_GENERATE_OVERLAY_BYTECODE_MEMBER_L,
                "()V");
        emitUnaryVirtual(cw, "colorGetRed", DESC_OBJ_TO_FLOAT, CCOLOR, "getRed", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "colorGetGreen", DESC_OBJ_TO_FLOAT, CCOLOR, "getGreen", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "colorGetBlue", DESC_OBJ_TO_FLOAT, CCOLOR, "getBlue", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "colorGetAlpha", DESC_OBJ_TO_FLOAT, CCOLOR, "getAlpha", "()F", Opcodes.FRETURN);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final String[][] REQUIRED_KEYFORM_ZERO_ARG_METHODS = {
        {KEYFORM_GRID_SRC, "getKeyformBindings"},
        {KEYFORM_GRID_SRC, "getKeyformsOnGrid"},
        {KEYFORM_BINDING_SRC, "getParameterGuid"},
        {KEYFORM_BINDING_SRC, "getParameter"},
        {KEYFORM_BINDING_SRC, "getKeys"},
        {CPARAM_SRC, "isRepeat"},
        {CPARAM_SRC, "getRangeMin"},
        {CPARAM_SRC, "getRangeMax"},
        {CPARAM_SRC, "getSnapEpsilon"},
        {CPARAM, "getValue"},
    };

    static KeyformOps tryCompileKeyform(final ClassLoader hostLoader) {
        if (hostLoader == null) {
            return null;
        }
        try {
            for (final String[] req : REQUIRED_KEYFORM_ZERO_ARG_METHODS) {
                final Class<?> cls = HostClassCache.load(hostLoader, req[0].replace('/', '.'), false);
                HostHandleBinder.publicMethod(cls, req[1]);
            }
            final Class<?> paramSetCls = HostClassCache.load(hostLoader, CPARAM_SET.replace('/', '.'), false);
            final Class<?> paramGuidCls = HostClassCache.load(hostLoader, CPARAM_GUID.replace('/', '.'), false);
            HostHandleBinder.publicMethod(paramSetCls, "get", paramGuidCls);

            final String internalName = GENERATED_PACKAGE_PREFIX + "CompiledKeyformOps_" + CLASS_SEQ.incrementAndGet();
            final ClassWriter cw = HostClassWriters.newFrameWriter(hostLoader);
            final String iface = KeyformOps.class.getName().replace('.', '/');
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                    internalName,
                    null,
                    OBJECT_INTERNAL,
                    new String[] {iface});
            emitDefaultConstructor(cw);

            emitUnaryVirtual(
                    cw,
                    "gridGetKeyformBindings",
                    DESC_OBJ_TO_LIST,
                    KEYFORM_GRID_SRC,
                    "getKeyformBindings",
                    "()Ljava/util/List;");
            emitUnaryVirtual(
                    cw,
                    "gridGetKeyformsOnGrid",
                    DESC_OBJ_TO_LIST,
                    KEYFORM_GRID_SRC,
                    "getKeyformsOnGrid",
                    "()Ljava/util/List;");
            emitUnaryVirtual(
                    cw,
                    "bindingGetParameterGuid",
                    DESC_OBJ_TO_OBJ,
                    KEYFORM_BINDING_SRC,
                    "getParameterGuid",
                    "()L" + CPARAM_GUID + ";");
            emitUnaryVirtual(
                    cw,
                    "bindingGetParameter",
                    DESC_OBJ_TO_OBJ,
                    KEYFORM_BINDING_SRC,
                    "getParameter",
                    "()L" + CPARAM_SRC + ";");
            emitUnaryVirtual(
                    cw, "bindingGetKeys", DESC_OBJ_TO_LIST, KEYFORM_BINDING_SRC, "getKeys", "()Ljava/util/List;");
            emitUnaryVirtual(
                    cw, "paramSourceIsRepeat", DESC_OBJ_TO_BOOL, CPARAM_SRC, "isRepeat", "()Z", Opcodes.IRETURN);
            emitUnaryVirtual(
                    cw, "paramSourceGetRangeMin", DESC_OBJ_TO_FLOAT, CPARAM_SRC, "getRangeMin", "()F", Opcodes.FRETURN);
            emitUnaryVirtual(
                    cw, "paramSourceGetRangeMax", DESC_OBJ_TO_FLOAT, CPARAM_SRC, "getRangeMax", "()F", Opcodes.FRETURN);
            emitUnaryVirtual(
                    cw,
                    "paramSourceGetSnapEpsilon",
                    DESC_OBJ_TO_FLOAT,
                    CPARAM_SRC,
                    "getSnapEpsilon",
                    "()F",
                    Opcodes.FRETURN);

            final MethodVisitor paramSetGetMv = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    "paramSetGet",
                    "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                    null,
                    null);
            paramSetGetMv.visitCode();
            paramSetGetMv.visitVarInsn(Opcodes.ALOAD, 1);
            paramSetGetMv.visitTypeInsn(Opcodes.CHECKCAST, CPARAM_SET);
            paramSetGetMv.visitVarInsn(Opcodes.ALOAD, 2);
            paramSetGetMv.visitTypeInsn(Opcodes.CHECKCAST, CPARAM_GUID);
            paramSetGetMv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, CPARAM_SET, "get", "(L" + CPARAM_GUID + ";)L" + CPARAM + ";", false);
            paramSetGetMv.visitInsn(Opcodes.ARETURN);
            paramSetGetMv.visitMaxs(2, 3);
            paramSetGetMv.visitEnd();

            emitUnaryVirtual(cw, "paramGetValue", DESC_OBJ_TO_FLOAT, CPARAM, "getValue", "()F", Opcodes.FRETURN);
            cw.visitEnd();

            final byte[] bytecode = cw.toByteArray();
            return HostAccessorFactory.defineBridgedInstance(
                    hostLoader,
                    KeyformOps.class.getClassLoader(),
                    internalName.replace('/', '.'),
                    bytecode,
                    KeyformOps.class);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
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

    static void emitMultiplyFloatColor(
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

    static void emitScreenFloatColor(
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
}
