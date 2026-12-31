package dev.turboism.adapter.cubism.optimization.warpdeform;

import static dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCompiledAccessors.*;
import static dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeOverlayAndKeyformEmitter.*;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.warpdeform.EditSubtreeCompiledAccessors.HostOps;
import dev.turboism.core.reflect.HostAccessorFactory;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.reflect.Method;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Bytecode emitter for monomorphic {@link HostOps} accessors.
 */
final class EditSubtreeHostOpsEmitter {

    private static final String[][] REQUIRED_HOST_CLASSES = {
        {CMODEL, "getAllDeformers"},
        {CPARAM_SET, "getUpdateVersion"},
        {CPARAM, "getValue"},
        {CPARAM_SRC, "getMaxValue"},
        {AC_CONTROLLABLE, "getPreDeformForm"},
        {AC_CONTROLLABLE_SRC, "getKeyformMorphTargets"},
        {AC_FORM, "getEditVersion"},
        {AC_DEFORMER, "getCalculatedTotalScale"},
        {AC_DEFORMER_FORM, "getMultiplyColor"},
        {AC_DEFORMER_SRC, "getUpdateVersion"},
        {WARP_FORM, "getPositions"},
        {WARP_DEFORMER, "setDeformedForm"},
        {ROT_FORM, "setAngle"},
        {ROT_DEFORMER, "setDeformedForm"},
        {ART_MESH, "getCopiedMeshVersion"},
        {ART_MESH_FORM, "transform"},
        {ART_MESH_SRC, "getMeshVersion"},
        {CPART, "getSource"},
        {CPART_SRC, "isVisibleInHierarchy"},
        {AC_AFFECTER, "getCached_editVersion"},
        {CGLUE, "getInterpolatedForm"},
        {CGLUE_SRC, "getTargetArtMeshA_guid"},
        {CGLUE_FORM, "getIntensity"},
        {CFLOAT_COLOR, "clamp"},
        {GMESH_CONTAINER, "getMesh"},
        {GMESH_BASE, "getPositions"}
    };

    private EditSubtreeHostOpsEmitter() {}

    /**
     * Compiles a direct bytecode {@link HostOps} accessor against {@code hostLoader}.
     *
     * @param hostLoader admitted Cubism host class loader
     * @return compiled accessor instance, or {@code null} if the loader lacks required host types
     */
    static HostOps tryCompile(final ClassLoader hostLoader) {
        if (hostLoader == null || !hasAllRequiredHostClasses(hostLoader)) {
            return null;
        }
        try {
            final String internalName = GENERATED_CLASS_PREFIX + CLASS_SEQ.incrementAndGet();
            final byte[] bytecode = generateBytecode(internalName, hostLoader);
            return HostAccessorFactory.defineBridgedInstance(
                    hostLoader,
                    HostOps.class.getClassLoader(),
                    internalName.replace('/', '.'),
                    bytecode,
                    HostOps.class);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static boolean hasAllRequiredHostClasses(final ClassLoader loader) {
        for (final String[] check : REQUIRED_HOST_CLASSES) {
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

    private static byte[] generateBytecode(final String internalName, final ClassLoader hostLoader) {
        final ClassWriter cw = HostClassWriters.newFrameWriter(hostLoader);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER,
                internalName,
                null,
                OBJECT_INTERNAL,
                new String[] {OPS_INTERNAL});

        emitDefaultConstructor(cw);
        emitModelAccessors(cw);
        emitDeformerAccessors(cw);
        emitMeshAccessors(cw);
        emitPartGlueAndParamAccessors(cw);
        emitMorphAndFormAccessors(cw);
        emitUpdateDeformerTotals(cw);
        emitTransformDeformerIfChild(cw);
        emitPrepareAndTransformArtMesh(cw);

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitModelAccessors(final ClassWriter cw) {
        emitUnaryVirtual(cw, "modelGetAllDeformers", DESC_OBJ_TO_LIST, CMODEL, "getAllDeformers", "()Ljava/util/List;");
        emitUnaryVirtual(cw, "modelGetAllArtMeshes", DESC_OBJ_TO_LIST, CMODEL, "getAllArtMeshes", "()Ljava/util/List;");
        emitUnaryVirtual(cw, "modelGetAllParts", DESC_OBJ_TO_LIST, CMODEL, "getAllParts", "()Ljava/util/List;");
        emitUnaryVirtual(cw, "modelGetAllArtPaths", DESC_OBJ_TO_LIST, CMODEL, "getAllArtPaths", "()Ljava/util/List;");
        emitUnaryVirtual(cw, "modelGetAllAffecters", DESC_OBJ_TO_LIST, CMODEL, "getAllAffecters", "()Ljava/util/List;");
        emitUnaryVirtual(
                cw, "modelGetParameterSet", DESC_OBJ_TO_OBJ, CMODEL, "getParameterSet", "()L" + CPARAM_SET + ";");
        emitBinaryVirtual(
                cw,
                "modelGetDeformer",
                DESC_OBJ_OBJ_OBJ,
                CMODEL,
                "getDeformer",
                "(L" + CDEFORMER_GUID + ";)L" + AC_DEFORMER + ";",
                CDEFORMER_GUID);
        emitUnaryVirtual(
                cw,
                "modelGetLastUpdatedTime",
                DESC_OBJ_TO_LONG,
                CMODEL,
                "getLastUpdatedTimeMSec",
                "()J",
                Opcodes.LRETURN);
        emitSetterLongVirtual(cw, "modelSetLastUpdatedTime", CMODEL, "setLastUpdatedTimeMSec");
        emitUnaryVirtual(
                cw,
                "paramSetGetUpdateVersion",
                DESC_OBJ_TO_INT,
                CPARAM_SET,
                "getUpdateVersion",
                "()I",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw, "paramSetGetParameters", DESC_OBJ_TO_LIST, CPARAM_SET, "getParameters", "()Ljava/util/List;");
    }

    private static void emitDeformerAccessors(final ClassWriter cw) {
        emitUnaryVirtual(
                cw, "deformerGetSource", DESC_OBJ_TO_OBJ, AC_DEFORMER, "getSource", "()L" + AC_DEFORMER_SRC + ";");
        emitUnaryVirtual(
                cw,
                "sourceGetUpdateVersion",
                DESC_OBJ_TO_INT,
                AC_DEFORMER_SRC,
                "getUpdateVersion",
                "()I",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "deformerGetCopiedUpdateVersion",
                DESC_OBJ_TO_INT,
                AC_DEFORMER,
                "getCopiedUpdateVersion",
                "()I",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "deformerGetDirtyDeformedForm",
                DESC_OBJ_TO_BOOL,
                AC_DEFORMER,
                "getDirtyDeformedForm",
                "()Z",
                Opcodes.IRETURN);
        emitSetterBoolVirtual(cw, "deformerSetDirtyDeformedForm", AC_DEFORMER, "setDirtyDeformedForm");
        emitUnaryVirtual(
                cw,
                "deformerIsParamOutsideHierarchy",
                DESC_OBJ_TO_BOOL,
                AC_CONTROLLABLE,
                "isParameterOutsideInHierarchy",
                "()Z",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "deformerGetInterpolatedForm",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER,
                "getInterpolatedForm",
                "()L" + AC_DEFORMER_FORM + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetDeformedForm",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER,
                "getDeformedForm",
                "()L" + AC_DEFORMER_FORM + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetAffectedForm",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER,
                "getAffectedForm",
                "()L" + AC_DEFORMER_FORM + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetCalculatedForm",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER,
                "getCalculatedForm",
                "()L" + AC_DEFORMER_FORM + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetLocalAnimatedForm",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER,
                "getLocalAnimatedForm",
                "()L" + AC_DEFORMER_FORM + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetAnimatedForm",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER,
                "getAnimatedForm",
                "()L" + AC_DEFORMER_FORM + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetPreDeformForm",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE,
                "getPreDeformForm",
                "()L" + AC_FORM + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetPreClampMorphedForm",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE,
                "getPreClampMorphedForm",
                "()L" + AC_FORM + ";");
        emitBinaryVoidVirtual(
                cw,
                "deformerSetPreClampMorphedForm",
                AC_CONTROLLABLE,
                "setPreClampMorphedForm",
                "(L" + AC_FORM + ";)V",
                AC_FORM);
        emitUnaryVirtual(cw, "deformerGetGuid", DESC_OBJ_TO_OBJ, AC_DEFORMER, "getGuid", "()L" + CDEFORMER_GUID + ";");
        emitUnaryVirtual(
                cw,
                "deformerGetTargetGuid",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER,
                "getTargetDeformerGuid",
                "()L" + CDEFORMER_GUID + ";");
        emitDeformerSetDeformedForm(cw);
        emitUnaryVirtual(cw, "warpFormGetPositions", DESC_OBJ_TO_FLOATS, WARP_FORM, "getPositions", "()[F");
        emitBinaryVoidVirtual(
                cw, "warpFormSetPositions", DESC_OBJ_FLOATS_VOID, WARP_FORM, "setPositions", "([F)V", null);
        emitUnaryVirtual(cw, "rotFormGetOriginX", DESC_OBJ_TO_FLOAT, ROT_FORM, "getOriginX", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "rotFormGetOriginY", DESC_OBJ_TO_FLOAT, ROT_FORM, "getOriginY", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "rotFormGetScale", DESC_OBJ_TO_FLOAT, ROT_FORM, "getScale", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "rotFormGetAngle", DESC_OBJ_TO_FLOAT, ROT_FORM, "getAngle", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "rotFormIsReflectX", DESC_OBJ_TO_BOOL, ROT_FORM, "isReflectX", "()Z", Opcodes.IRETURN);
        emitUnaryVirtual(cw, "rotFormIsReflectY", DESC_OBJ_TO_BOOL, ROT_FORM, "isReflectY", "()Z", Opcodes.IRETURN);
        emitSetterFloatVirtual(cw, "rotFormSetOriginX", ROT_FORM, "setOriginX");
        emitSetterFloatVirtual(cw, "rotFormSetOriginY", ROT_FORM, "setOriginY");
        emitSetterFloatVirtual(cw, "rotFormSetScale", ROT_FORM, "setScale");
        emitSetterFloatVirtual(cw, "rotFormSetAngle", ROT_FORM, "setAngle");
        emitSetterBoolVirtual(cw, "rotFormSetReflectX", ROT_FORM, "setReflectX");
        emitSetterBoolVirtual(cw, "rotFormSetReflectY", ROT_FORM, "setReflectY");
        emitUnaryVirtual(
                cw,
                "sourceGetKeyforms",
                DESC_OBJ_TO_LIST,
                AC_CONTROLLABLE_SRC,
                "getKeyforms",
                "()L" + CARRAY_LIST + ";");
        emitUnaryVirtual(
                cw,
                "sourceGetDefaultKeyForm",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getDefaultKeyForm",
                "()L" + AC_FORM + ";");
        emitUnaryVirtual(
                cw,
                "sourceGetExtKeyformGrid",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getExtendedKeyformGridSourceIfAvailable",
                "()L" + KEYFORM_GRID_SRC + ";");
        emitUnaryVirtual(
                cw,
                "sourceGetKeyformGrid",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getKeyformGridSource",
                "()L" + KEYFORM_GRID_SRC + ";");
        emitUnaryVirtual(
                cw,
                "sourceGetCoordType",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getCoordType",
                "()L" + COORD_TYPE + ";");
        emitUnaryVirtual(
                cw,
                "sourceGetMorphTargets",
                DESC_OBJ_TO_LIST,
                AC_CONTROLLABLE_SRC,
                "getKeyformMorphTargets",
                "()Ljava/util/List;");
        emitUnaryVirtual(
                cw,
                "sourceGetMorphSet",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getKeyformMorphTargetSet",
                "()L" + MORPH_SET + ";");
        emitUnaryVirtual(
                cw,
                "sourceGetExtMorphSet",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getExtendedKeyformMorphTargetSetIfAvailable",
                "()L" + EXT_MORPH_SET + ";");
        emitUnaryVirtual(
                cw,
                "controllableSourceIsVisible",
                DESC_OBJ_TO_BOOL,
                AC_CONTROLLABLE_SRC,
                "isVisible",
                "()Z",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "controllableSourceIsVisibleHierarchy",
                DESC_OBJ_TO_BOOL,
                AC_CONTROLLABLE_SRC,
                "isVisibleInHierarchy",
                "()Z",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "controllableSourceGetParent",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getParent",
                "()L" + CPART_SRC + ";");
        emitUnaryVirtual(
                cw,
                "controllableSourceGetParentGuid",
                DESC_OBJ_TO_OBJ,
                AC_CONTROLLABLE_SRC,
                "getParentGuid",
                "()L" + CPART_GUID + ";");
    }

    private static void emitMeshAccessors(final ClassWriter cw) {
        emitUnaryVirtual(cw, "meshIsInvisible", DESC_OBJ_TO_BOOL, ART_MESH, "isInvisible", "()Z", Opcodes.IRETURN);
        emitUnaryVirtual(cw, "meshGetSource", DESC_OBJ_TO_OBJ, ART_MESH, "getSource", "()L" + ART_MESH_SRC + ";");
        emitUnaryVirtual(
                cw,
                "meshSourceGetMeshVersion",
                DESC_OBJ_TO_INT,
                ART_MESH_SRC,
                "getMeshVersion",
                "()I",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "meshGetCopiedMeshVersion",
                DESC_OBJ_TO_INT,
                ART_MESH,
                "getCopiedMeshVersion",
                "()I",
                Opcodes.IRETURN);
        emitUnaryVirtual(cw, "meshGetDrawOrder", DESC_OBJ_TO_INT, ART_MESH, "getDrawOrder", "()I", Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "meshGetInterpolatedForm",
                DESC_OBJ_TO_OBJ,
                ART_MESH,
                "getInterpolatedForm",
                "()L" + ART_MESH_FORM + ";");
        emitUnaryVirtual(
                cw, "meshGetDeformedForm", DESC_OBJ_TO_OBJ, ART_MESH, "getDeformedForm", "()L" + ART_MESH_FORM + ";");
        emitUnaryVirtual(
                cw, "meshGetAffectedForm", DESC_OBJ_TO_OBJ, ART_MESH, "getAffectedForm", "()L" + ART_MESH_FORM + ";");
        emitUnaryVirtual(
                cw,
                "meshGetCalculatedForm",
                DESC_OBJ_TO_OBJ,
                ART_MESH,
                "getCalculatedForm",
                "()L" + ART_MESH_FORM + ";");
        emitUnaryVirtual(
                cw,
                "meshGetLocalAnimatedForm",
                DESC_OBJ_TO_OBJ,
                ART_MESH,
                "getLocalAnimatedForm",
                "()L" + ART_MESH_FORM + ";");
        emitUnaryVirtual(
                cw, "meshGetAnimatedForm", DESC_OBJ_TO_OBJ, ART_MESH, "getAnimatedForm", "()L" + ART_MESH_FORM + ";");
        emitUnaryVirtual(cw, "meshFormGetPositions", DESC_OBJ_TO_FLOATS, ART_MESH_FORM, "getPositions", "()[F");
        emitUnaryVirtual(
                cw, "meshGetContainer", DESC_OBJ_TO_OBJ, ART_MESH, "getMeshContainer", "()L" + GMESH_CONTAINER + ";");
        emitUnaryVirtual(
                cw, "meshContainerGetMesh", DESC_OBJ_TO_OBJ, GMESH_CONTAINER, "getMesh", "()L" + GMESH_BASE + ";");
        emitUnaryVirtual(cw, "meshBaseGetPositions", DESC_OBJ_TO_FLOATS, GMESH_BASE, "getPositions", "()[F");
        emitUnaryVirtual(cw, "meshGetGuid", DESC_OBJ_TO_OBJ, ART_MESH, "getGuid", "()L" + CDRAWABLE_GUID + ";");
        emitUnaryVirtual(
                cw,
                "meshGetTargetGuid",
                DESC_OBJ_TO_OBJ,
                ART_MESH,
                "getTargetDeformerGuid",
                "()L" + CDEFORMER_GUID + ";");
        emitUnaryVirtual(
                cw, "meshFormGetOpacity", DESC_OBJ_TO_FLOAT, ART_MESH_FORM, "getOpacity", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(
                cw,
                "meshFormGetMultiplyColor",
                DESC_OBJ_TO_OBJ,
                ART_MESH_FORM,
                "getMultiplyColor",
                "()" + CFLOAT_COLOR_DESC);
        emitUnaryVirtual(
                cw,
                "meshFormGetScreenColor",
                DESC_OBJ_TO_OBJ,
                ART_MESH_FORM,
                "getScreenColor",
                "()" + CFLOAT_COLOR_DESC);
    }

    private static void emitPartGlueAndParamAccessors(final ClassWriter cw) {
        emitUnaryVirtual(cw, "partGetSource", DESC_OBJ_TO_OBJ, CPART, "getSource", "()L" + CPART_SRC + ";");
        emitUnaryVirtual(cw, "partSourceIsVisible", DESC_OBJ_TO_BOOL, CPART_SRC, "isVisible", "()Z", Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "partSourceIsVisibleHierarchy",
                DESC_OBJ_TO_BOOL,
                CPART_SRC,
                "isVisibleInHierarchy",
                "()Z",
                Opcodes.IRETURN);
        emitUnaryVirtual(cw, "partGetDrawOrder", DESC_OBJ_TO_INT, CPART, "getDrawOrder", "()I", Opcodes.IRETURN);
        emitUnaryVirtual(
                cw, "partGetInterpolatedForm", DESC_OBJ_TO_OBJ, CPART, "getInterpolatedForm", "()L" + AC_FORM + ";");
        emitUnaryVirtual(cw, "glueGetSource", DESC_OBJ_TO_OBJ, CGLUE, "getSource", "()L" + CGLUE_SRC + ";");
        emitUnaryVirtual(
                cw, "glueGetInterpolatedForm", DESC_OBJ_TO_OBJ, CGLUE, "getInterpolatedForm", "()L" + CGLUE_FORM + ";");
        emitUnaryVirtual(
                cw,
                "glueGetCachedEditVersion",
                DESC_OBJ_TO_INT,
                AC_AFFECTER,
                "getCached_editVersion",
                "()I",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "glueSourceGetEditVersion",
                DESC_OBJ_TO_INT,
                CGLUE_SRC,
                "getEditVersion$cubism",
                "()I",
                Opcodes.IRETURN);
        emitUnaryVirtual(
                cw, "glueFormGetIntensity", DESC_OBJ_TO_FLOAT, CGLUE_FORM, "getIntensity", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "glueSourceGetWeights", DESC_OBJ_TO_FLOATS, CGLUE_SRC, "getWeights", "()[F");
        emitUnaryVirtual(cw, "glueSourceGetBindVertexUids", DESC_OBJ_TO_LONGS, CGLUE_SRC, "getBindVertexUids", "()[J");
        emitUnaryVirtual(
                cw,
                "glueSourceGetMeshAGuid",
                DESC_OBJ_TO_OBJ,
                CGLUE_SRC,
                "getTargetArtMeshA_guid",
                "()L" + CDRAWABLE_GUID + ";");
        emitUnaryVirtual(
                cw,
                "glueSourceGetMeshBGuid",
                DESC_OBJ_TO_OBJ,
                CGLUE_SRC,
                "getTargetArtMeshB_guid",
                "()L" + CDRAWABLE_GUID + ";");
        emitUnaryVirtual(cw, "paramGetValue", DESC_OBJ_TO_FLOAT, CPARAM, "getValue", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "paramGetGuid", DESC_OBJ_TO_OBJ, CPARAM, "getGuid", "()L" + CPARAM_GUID + ";");
        emitUnaryVirtual(cw, "paramGetSource", DESC_OBJ_TO_OBJ, CPARAM, "getSource", "()L" + CPARAM_SRC + ";");
        emitUnaryVirtual(cw, "paramSourceGetGuid", DESC_OBJ_TO_OBJ, CPARAM_SRC, "getGuid", "()L" + CPARAM_GUID + ";");
        emitUnaryVirtual(
                cw, "paramSourceGetMaxValue", DESC_OBJ_TO_FLOAT, CPARAM_SRC, "getMaxValue", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "colorGetR", DESC_OBJ_TO_FLOAT, CFLOAT_COLOR, "getR", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "colorGetG", DESC_OBJ_TO_FLOAT, CFLOAT_COLOR, "getG", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "colorGetB", DESC_OBJ_TO_FLOAT, CFLOAT_COLOR, "getB", "()F", Opcodes.FRETURN);
        emitUnaryVirtual(cw, "colorGetA", DESC_OBJ_TO_FLOAT, CFLOAT_COLOR, "getA", "()F", Opcodes.FRETURN);
        emitSetterFloatVirtual(cw, "colorSetR", CFLOAT_COLOR, "setR");
        emitSetterFloatVirtual(cw, "colorSetG", CFLOAT_COLOR, "setG");
        emitSetterFloatVirtual(cw, "colorSetB", CFLOAT_COLOR, "setB");
        emitSetterFloatVirtual(cw, "colorSetA", CFLOAT_COLOR, "setA");
        emitUnaryVirtual(cw, "floatColorClamp", DESC_OBJ_TO_OBJ, CFLOAT_COLOR, "clamp", "()" + CFLOAT_COLOR_DESC);
    }

    private static void emitMorphAndFormAccessors(final ClassWriter cw) {
        emitUnaryVirtual(cw, "formGetSource", DESC_OBJ_TO_OBJ, AC_FORM, "getSource", "()L" + AC_CONTROLLABLE_SRC + ";");
        emitUnaryVirtual(cw, "formGetEditVersion", DESC_OBJ_TO_INT, AC_FORM, "getEditVersion", "()I", Opcodes.IRETURN);
        emitUnaryVirtual(
                cw, "formIsParameterOutside", DESC_OBJ_TO_BOOL, AC_FORM, "isParameterOutside", "()Z", Opcodes.IRETURN);
        emitUnaryVirtual(
                cw,
                "deformerFormGetOpacity",
                DESC_OBJ_TO_FLOAT,
                AC_DEFORMER_FORM,
                "getOpacity",
                "()F",
                Opcodes.FRETURN);
        emitUnaryVirtual(
                cw,
                "deformerFormGetMultiplyColor",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER_FORM,
                "getMultiplyColor",
                "()" + CFLOAT_COLOR_DESC);
        emitUnaryVirtual(
                cw,
                "deformerFormGetScreenColor",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER_FORM,
                "getScreenColor",
                "()" + CFLOAT_COLOR_DESC);
        emitSetterFloatVirtual(cw, "deformerFormSetOpacity", AC_DEFORMER_FORM, "setOpacity");
        emitUnaryVirtual(
                cw,
                "deformerFormGetCoordType",
                DESC_OBJ_TO_OBJ,
                AC_DEFORMER_FORM,
                "getCoordType",
                "()L" + COORD_TYPE + ";");
        emitBinaryVoidVirtual(
                cw,
                "deformerFormSetCoordType",
                AC_DEFORMER_FORM,
                "setCoordType",
                "(L" + COORD_TYPE + ";)V",
                COORD_TYPE);

        // formZero(Object form): ((IBlendable) form).zero()
        final MethodVisitor z = cw.visitMethod(Opcodes.ACC_PUBLIC, "formZero", "(Ljava/lang/Object;)V", null, null);
        z.visitCode();
        z.visitVarInsn(Opcodes.ALOAD, 1);
        z.visitTypeInsn(Opcodes.CHECKCAST, IBLENDABLE);
        z.visitMethodInsn(Opcodes.INVOKEINTERFACE, IBLENDABLE, "zero", "()L" + IBLENDABLE + ";", true);
        z.visitInsn(Opcodes.POP);
        z.visitInsn(Opcodes.RETURN);
        z.visitMaxs(0, 0);
        z.visitEnd();

        // formBlend(Object dst, Object src, float weight)
        final MethodVisitor b = cw.visitMethod(Opcodes.ACC_PUBLIC, "formBlend", DESC_OBJ_OBJ_FLOAT_VOID, null, null);
        b.visitCode();
        b.visitVarInsn(Opcodes.ALOAD, 1);
        b.visitTypeInsn(Opcodes.CHECKCAST, IBLENDABLE);
        b.visitVarInsn(Opcodes.ALOAD, 2);
        b.visitTypeInsn(Opcodes.CHECKCAST, IBLENDABLE);
        b.visitVarInsn(Opcodes.FLOAD, 3);
        b.visitMethodInsn(Opcodes.INVOKEINTERFACE, IBLENDABLE, "blend", "(L" + IBLENDABLE + ";F)V", true);
        b.visitInsn(Opcodes.RETURN);
        b.visitMaxs(0, 0);
        b.visitEnd();

        // formPostBlend(Object form)
        final MethodVisitor pb =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "formPostBlend", "(Ljava/lang/Object;)V", null, null);
        pb.visitCode();
        pb.visitVarInsn(Opcodes.ALOAD, 1);
        pb.visitTypeInsn(Opcodes.CHECKCAST, IBLENDABLE);
        pb.visitMethodInsn(Opcodes.INVOKEINTERFACE, IBLENDABLE, "postBlend", "()V", true);
        pb.visitInsn(Opcodes.RETURN);
        pb.visitMaxs(0, 0);
        pb.visitEnd();

        // formIsCompatible(Object a, Object b)
        final MethodVisitor comp =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "formIsCompatible", DESC_OBJ_OBJ_BOOL, null, null);
        comp.visitCode();
        comp.visitVarInsn(Opcodes.ALOAD, 1);
        comp.visitTypeInsn(Opcodes.CHECKCAST, AC_FORM);
        comp.visitVarInsn(Opcodes.ALOAD, 2);
        comp.visitTypeInsn(Opcodes.CHECKCAST, AC_FORM);
        comp.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_FORM, "isCompatible", "(L" + AC_FORM + ";)Z", false);
        comp.visitInsn(Opcodes.IRETURN);
        comp.visitMaxs(0, 0);
        comp.visitEnd();

        // formDeepCopy(Object form, Object copyInfo)
        final MethodVisitor dc = cw.visitMethod(Opcodes.ACC_PUBLIC, "formDeepCopy", DESC_OBJ_OBJ_OBJ, null, null);
        dc.visitCode();
        dc.visitVarInsn(Opcodes.ALOAD, 1);
        dc.visitTypeInsn(Opcodes.CHECKCAST, ICOPYABLE);
        dc.visitVarInsn(Opcodes.ALOAD, 2);
        dc.visitTypeInsn(Opcodes.CHECKCAST, COPY_INFO);
        dc.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, ICOPYABLE, "deepCopy", "(L" + COPY_INFO + ";)L" + ICOPYABLE + ";", true);
        dc.visitInsn(Opcodes.ARETURN);
        dc.visitMaxs(0, 0);
        dc.visitEnd();

        // formReinit(Object dst, Object src, Object copyInfo)
        final MethodVisitor ri = cw.visitMethod(Opcodes.ACC_PUBLIC, "formReinit", DESC_OBJ_OBJ_OBJ_VOID, null, null);
        ri.visitCode();
        ri.visitVarInsn(Opcodes.ALOAD, 1);
        ri.visitTypeInsn(Opcodes.CHECKCAST, ICOPYABLE);
        ri.visitVarInsn(Opcodes.ALOAD, 2);
        ri.visitTypeInsn(Opcodes.CHECKCAST, ICOPYABLE);
        ri.visitVarInsn(Opcodes.ALOAD, 3);
        ri.visitTypeInsn(Opcodes.CHECKCAST, COPY_INFO);
        ri.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, ICOPYABLE, "reinit", "(L" + ICOPYABLE + ";L" + COPY_INFO + ";)V", true);
        ri.visitInsn(Opcodes.RETURN);
        ri.visitMaxs(0, 0);
        ri.visitEnd();
    }

    private static void emitDeformerSetDeformedForm(final ClassWriter cw) {
        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "deformerSetDeformedForm", DESC_OBJ_OBJ_VOID, null, null);
        mv.visitCode();
        final Label rotLabel = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, WARP_DEFORMER);
        mv.visitJumpInsn(Opcodes.IFEQ, rotLabel);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, WARP_DEFORMER);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, WARP_FORM);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, WARP_DEFORMER, "setDeformedForm", "(L" + WARP_FORM + ";)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitLabel(rotLabel);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, ROT_DEFORMER);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, ROT_FORM);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ROT_DEFORMER, "setDeformedForm", "(L" + ROT_FORM + ";)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitUpdateDeformerTotals(final ClassWriter cw) {
        // void updateDeformerTotals(Object d, Object parent, boolean isRotation)
        // Locals: 1=dObj, 2=parentObj, 3=isRotation
        // 4=d(ACDeformer), 5=localForm(ACDeformerForm), 6=localScale(F), 7=localOp(F),
        // 8=localMul, 9=localScr, 10=totalMul, 11=totalScr, 12=parent(ACDeformer),
        // 13=pMul, 14=pScr
        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "updateDeformerTotals", DESC_OBJ_OBJ_BOOL_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, AC_DEFORMER);
        mv.visitVarInsn(Opcodes.ASTORE, 4);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "getInterpolatedForm", "()L" + AC_DEFORMER_FORM + ";", false);
        mv.visitVarInsn(Opcodes.ASTORE, 5);

        final Label notRot = new Label();
        final Label scaleDone = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitJumpInsn(Opcodes.IFEQ, notRot);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitTypeInsn(Opcodes.CHECKCAST, ROT_FORM);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ROT_FORM, "getScale", "()F", false);
        mv.visitJumpInsn(Opcodes.GOTO, scaleDone);
        mv.visitLabel(notRot);
        mv.visitLdcInsn(UNIT_SCALE);
        mv.visitLabel(scaleDone);
        mv.visitVarInsn(Opcodes.FSTORE, 6);

        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER_FORM, "getOpacity", "()F", false);
        mv.visitVarInsn(Opcodes.FSTORE, 7);

        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AC_DEFORMER_FORM, "getMultiplyColor", "()" + CFLOAT_COLOR_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 8);

        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER_FORM, "getScreenColor", "()" + CFLOAT_COLOR_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 9);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "getCalculatedTotalMultiplyColor", "()" + CFLOAT_COLOR_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 10);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "getCalculatedTotalScreenColor", "()" + CFLOAT_COLOR_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 11);

        final Label hasParent = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitJumpInsn(Opcodes.IFNONNULL, hasParent);

        // Root deformer: no parent
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_CONTROLLABLE, "setParameterOutsideAnyParents", "(Z)V", false);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.FLOAD, 6);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "setCalculatedTotalScale", "(F)V", false);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.FLOAD, 7);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "setCalculatedTotalOpacity", "(F)V", false);

        emitCopyFloatColor(mv, 10, 8);
        emitCopyFloatColor(mv, 11, 9);
        mv.visitInsn(Opcodes.RETURN);

        // Child deformer: has parent
        mv.visitLabel(hasParent);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, AC_DEFORMER);
        mv.visitVarInsn(Opcodes.ASTORE, 12);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 12);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_CONTROLLABLE, "isParameterOutsideInHierarchy", "()Z", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_CONTROLLABLE, "setParameterOutsideAnyParents", "(Z)V", false);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.FLOAD, 6);
        mv.visitVarInsn(Opcodes.ALOAD, 12);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "getCalculatedTotalScale", "()F", false);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "setCalculatedTotalScale", "(F)V", false);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.FLOAD, 7);
        mv.visitVarInsn(Opcodes.ALOAD, 12);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "getCalculatedTotalOpacity", "()F", false);
        mv.visitInsn(Opcodes.FMUL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "setCalculatedTotalOpacity", "(F)V", false);

        mv.visitVarInsn(Opcodes.ALOAD, 12);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "getCalculatedTotalMultiplyColor", "()" + CFLOAT_COLOR_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 13);
        emitMultiplyFloatColor(mv, 10, 8, 13);

        mv.visitVarInsn(Opcodes.ALOAD, 12);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "getCalculatedTotalScreenColor", "()" + CFLOAT_COLOR_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, 14);
        emitScreenFloatColor(mv, 11, 9, 14);

        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitCopyFloatColor(final MethodVisitor mv, final int dstSlot, final int srcSlot) {
        emitColorChannelCopy(mv, dstSlot, srcSlot, "getA", "setA");
        emitColorChannelCopy(mv, dstSlot, srcSlot, "getR", "setR");
        emitColorChannelCopy(mv, dstSlot, srcSlot, "getG", "setG");
        emitColorChannelCopy(mv, dstSlot, srcSlot, "getB", "setB");
    }

    private static void emitTransformDeformerIfChild(final ClassWriter cw) {
        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "transformDeformerIfChild", DESC_OBJ_OBJ_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, AC_DEFORMER);
        mv.visitVarInsn(Opcodes.ASTORE, 3);
        final Label skipTransform = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitJumpInsn(Opcodes.IFNULL, skipTransform);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, AC_DEFORMER);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "transformDeformer_testImpl", "(L" + AC_DEFORMER + ";)V", false);
        mv.visitLabel(skipTransform);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_DEFORMER, "setDirtyDeformedForm", "(Z)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitPrepareAndTransformArtMesh(final ClassWriter cw) {
        // void prepareAndTransformArtMesh(Object mesh, Object parent, Object canvasCoordType)
        // Locals: 1=meshObj, 2=parentObj, 3=coordTypeObj, 4=mesh, 5=parent, 6=preForm,
        // 7=out, 8=tr, 9=transformed
        final MethodVisitor mv =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "prepareAndTransformArtMesh", DESC_OBJ_OBJ_OBJ_VOID, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitTypeInsn(Opcodes.CHECKCAST, ART_MESH);
        mv.visitVarInsn(Opcodes.ASTORE, 4);

        final Label hasParent = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitJumpInsn(Opcodes.IFNONNULL, hasParent);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ART_MESH, "setDeformedForm", "(L" + ART_MESH_FORM + ";)V", false);
        mv.visitInsn(Opcodes.RETURN);

        mv.visitLabel(hasParent);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitTypeInsn(Opcodes.CHECKCAST, AC_DEFORMER);
        mv.visitVarInsn(Opcodes.ASTORE, 5);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ART_MESH, "getInterpolatedForm", "()L" + ART_MESH_FORM + ";", false);
        mv.visitVarInsn(Opcodes.ASTORE, 6);

        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ART_MESH, "getDeformedForm", "()L" + ART_MESH_FORM + ";", false);
        mv.visitVarInsn(Opcodes.ASTORE, 7);

        final Label keepOut = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 7);
        mv.visitJumpInsn(Opcodes.IFNULL, keepOut);
        mv.visitVarInsn(Opcodes.ALOAD, 7);
        mv.visitVarInsn(Opcodes.ALOAD, 6);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ART_MESH_FORM, "isCompatible", "(L" + AC_FORM + ";)Z", false);
        mv.visitJumpInsn(Opcodes.IFNE, keepOut);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, 7);

        mv.visitLabel(keepOut);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AC_DEFORMER,
                "getCreateLocalToCanvasTransform",
                "()L" + TRANSFORM_D + ";",
                false);
        mv.visitVarInsn(Opcodes.ASTORE, 8);

        mv.visitVarInsn(Opcodes.ALOAD, 6);
        mv.visitVarInsn(Opcodes.ALOAD, 8);
        mv.visitVarInsn(Opcodes.ALOAD, 7);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                ART_MESH_FORM,
                "transform",
                "(L" + TRANSFORM_D + ";L" + AC_FORM + ";)L" + ART_MESH_FORM + ";",
                false);
        mv.visitVarInsn(Opcodes.ASTORE, 9);

        mv.visitVarInsn(Opcodes.ALOAD, 9);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitTypeInsn(Opcodes.CHECKCAST, COORD_TYPE);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ART_MESH_FORM, "setCoordType", "(L" + COORD_TYPE + ";)V", false);

        final Label sameOut = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, 9);
        mv.visitVarInsn(Opcodes.ALOAD, 7);
        mv.visitJumpInsn(Opcodes.IF_ACMPEQ, sameOut);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 9);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ART_MESH, "setDeformedForm", "(L" + ART_MESH_FORM + ";)V", false);

        mv.visitLabel(sameOut);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitVarInsn(Opcodes.ALOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_CONTROLLABLE, "isParameterOutsideInHierarchy", "()Z", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AC_CONTROLLABLE, "setParameterOutsideAnyParents", "(Z)V", false);

        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
