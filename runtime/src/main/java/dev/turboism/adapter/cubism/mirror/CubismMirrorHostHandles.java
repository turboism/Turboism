package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * Resolves and caches reflective handles for Cubism host classes used by Mirror Relation
 * operations and real-time synchronization.
 */
final class CubismMirrorHostHandles {

    private static final String BINDING_TABLE = "cubism-mirror";

    private static final MethodType REF_0 = MethodType.methodType(Object.class);
    private static final MethodType REF_1 = MethodType.methodType(Object.class, Object.class);
    private static final MethodType REF_2 = MethodType.methodType(Object.class, Object.class, Object.class);
    private static final MethodType VOID_1 = MethodType.methodType(void.class, Object.class);
    private static final MethodType VOID_2 = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType VOID_3 =
            MethodType.methodType(void.class, Object.class, Object.class, Object.class);
    private static final MethodType VOID_OBJ_INT = MethodType.methodType(void.class, Object.class, int.class);
    private static final MethodType BOOL_1 = MethodType.methodType(boolean.class, Object.class);
    private static final MethodType INT_1 = MethodType.methodType(int.class, Object.class);
    private static final MethodType FLOAT_1 = MethodType.methodType(float.class, Object.class);
    private static final MethodType STRING_1 = MethodType.methodType(String.class, Object.class);

    final ClassLoader hostLoader;
    final Class<?> modelingDocumentClass;
    final Class<?> artMeshSourceClass;
    final Class<?> warpSourceClass;
    final Class<?> rotationSourceClass;
    final Class<?> function0Class;

    final MethodHandle appCtrlInstance;
    final MethodHandle appCtrlGetAllModelDocs;
    final MethodHandle appCtrlGetCurrentDoc;
    final MethodHandle appCtrlGetCompletePack;
    final MethodHandle appCtrlGetUpdateManager;

    final MethodHandle updateManagerGetSelectionGuids;
    final MethodHandle updateManagerSetSelection;
    final MethodHandle packUpdatePartPalette;
    final MethodHandle packUpdateDeformerPalette;
    final MethodHandle packUpdateParameter;
    final MethodHandle packRepaintCanvas;

    final MethodHandle docGetModelSource;
    final MethodHandle docGetCurrentEditMode;

    final MethodHandle editModeGetDoc;
    final MethodHandle editModeIsEditing;
    final MethodHandle editModeGetCurrentUndo;
    final MethodHandle editModeBeginEdit;
    final MethodHandle editModeEndEdit;

    final MethodHandle groupUndoPlusAssign;
    final MethodHandle groupUndoGetEditCount;
    final MethodHandle groupUndoUndo;

    final MethodHandle modelSourceGetGuid;
    final MethodHandle modelSourceGetCanvas;
    final MethodHandle modelSourceGetDocument;
    final MethodHandle modelSourceGetCurrentInstance;
    final MethodHandle modelSourceGetAllObjects;
    final MethodHandle modelSourceGetAllParts;
    final MethodHandle modelSourceGetRootPart;
    final MethodHandle modelSourceGetRootParameterGroup;
    final MethodHandle modelSourceGetParameterSourceSet;
    final MethodHandle modelSourceGetHandler;
    final MethodHandle modelSourceUpdateModelInstances;
    final MethodHandle modelSourceUpdateParamInstanceKeepValue;

    final MethodHandle modelHandlerAddControllable;
    final MethodHandle modelHandlerAddParameter;

    final MethodHandle modelGetObjectByGuid;
    final MethodHandle modelGetDeformerTransform;
    final MethodHandle modelGetParameterSet;

    final MethodHandle controllableGetGuid;
    final MethodHandle controllableGetId;
    final MethodHandle controllableGetLocalName;
    final MethodHandle controllableSetLocalName;
    final MethodHandle controllableGetParent;
    final MethodHandle controllableGetTargetDeformerGuid;
    final MethodHandle controllableGetKeyforms;
    final MethodHandle controllableGetDefaultKeyForm;
    final MethodHandle controllableGetKeyFormByGuid;
    final MethodHandle controllableGetKeyformGridSource;
    final MethodHandle controllableGetKeyformMorphTargetSet;
    final MethodHandle controllableGetHandler;
    final MethodHandle controllableDeepCopy;
    private final MethodHandle formDeepCopy;
    final MethodHandle morphTargetSetup;
    final MethodHandle controllableSetChildrensDirtyFlags;

    final MethodHandle drawableSetId;
    final MethodHandle deformerSetId;
    final MethodHandle deformerSetUpdatedFlag;

    final MethodHandle instanceGetCurrentKeyform;
    final MethodHandle instanceGetCurrentGridKeyform;

    final MethodHandle handlerCreateUndoAll;
    final MethodHandle handlerCreateUndoKeyform;
    final MethodHandle handlerCreateUndoGrid;
    final MethodHandle handlerCreateUndoMorph;

    final MethodHandle artMeshGetPositions;
    final MethodHandle artMeshGetIndices;
    final MethodHandle artMeshSetIndices;
    final MethodHandle artMeshFormGetPositions;
    final MethodHandle artMeshFormSetPositions;

    final MethodHandle warpGetRow;
    final MethodHandle warpGetCol;
    final MethodHandle warpIsQuadTransform;
    final MethodHandle warpFormGetPositions;
    final MethodHandle warpFormSetPositions;

    final MethodHandle rotationGetBaseAngle;
    final MethodHandle rotationSetBaseAngle;
    final MethodHandle rotationFormGetOriginX;
    final MethodHandle rotationFormSetOriginX;
    final MethodHandle rotationFormGetOriginY;
    final MethodHandle rotationFormSetOriginY;
    final MethodHandle rotationFormGetAngle;
    final MethodHandle rotationFormSetAngle;
    final MethodHandle rotationFormGetScale;
    final MethodHandle rotationFormSetScale;
    final MethodHandle rotationFormIsReflectX;
    final MethodHandle rotationFormSetReflectX;
    final MethodHandle rotationFormIsReflectY;
    final MethodHandle rotationFormSetReflectY;

    final MethodHandle formGetGuid;
    final MethodHandle formGetEditVersion;
    final MethodHandle formSetUpdated;
    final MethodHandle drawableFormGetOpacity;
    final MethodHandle drawableFormSetOpacity;
    final MethodHandle drawableFormGetDrawOrder;
    final MethodHandle drawableFormSetDrawOrder;
    final MethodHandle deformerFormGetOpacity;
    final MethodHandle deformerFormSetOpacity;

    final MethodHandle partGetId;
    final MethodHandle partGetGuid;
    final MethodHandle partGetHandler;
    final MethodHandle partHandlerAddChild;

    final MethodHandle paramSetGetSources;
    final MethodHandle paramSetGetByGuid;
    final MethodHandle paramSourceGetId;
    final MethodHandle paramSourceSetId;
    final MethodHandle paramSourceGetGuid;
    final MethodHandle paramSourceSetGuid;
    final MethodHandle paramSourceGetName;
    final MethodHandle paramSourceSetName;
    final MethodHandle paramSourceGetMin;
    final MethodHandle paramSourceSetMin;
    final MethodHandle paramSourceGetMax;
    final MethodHandle paramSourceSetMax;
    final MethodHandle paramSourceGetDefault;
    final MethodHandle paramSourceSetDefault;
    final MethodHandle paramSourceIsRepeat;
    final MethodHandle paramSourceSetRepeat;
    final MethodHandle paramSourceIsMorphTarget;
    final MethodHandle paramSourceGetParamType;
    final MethodHandle paramSourceSetParamType;
    final MethodHandle paramSourceGetParentGroup;

    final MethodHandle runtimeParamSetGetByGuid;
    final MethodHandle runtimeParamSetGetUpdateVersion;
    final MethodHandle runtimeParamSetSetUpdateVersion;
    final MethodHandle runtimeParamGetValue;
    final MethodHandle runtimeParamSetValue;

    final MethodHandle gridGetBindings;
    final MethodHandle gridGetKeyformsOnGrid;
    final MethodHandle gridFindBinding;
    final MethodHandle gridFindKeyformByAccessKey;
    final MethodHandle gridAddKey;
    final MethodHandle gridRemoveKey;
    final MethodHandle gridRemoveAllKey;
    final MethodHandle gridChangeParameter;
    final MethodHandle gridRearrangeKeys;
    final MethodHandle gridReverseKeys;
    final MethodHandle gridSetDirtyFlag;

    final MethodHandle keyformOnGridGetAccessKey;
    final MethodHandle keyformOnGridGetFormGuid;
    final MethodHandle accessKeyGetList;
    final MethodHandle keyOnParamGetParamGuid;
    final MethodHandle keyOnParamGetValue;
    final MethodHandle bindingGetParamGuid;
    final MethodHandle bindingGetKeys;

    final MethodHandle morphSetGetTargets;
    final MethodHandle morphSetReplaceParameter;
    final MethodHandle morphSetFindKeyform;
    final MethodHandle morphSetAdd;
    final MethodHandle morphSetRemove;
    final MethodHandle morphTargetGetParamGuid;
    final MethodHandle morphTargetGetKeyValue;
    final MethodHandle morphTargetGetKeyform;
    final MethodHandle morphTargetSetParamAndKey;
    final MethodHandle morphTargetBind5000;

    final MethodHandle canvasGetPixelWidth;
    final MethodHandle canvasGetPixelHeight;

    final MethodHandle transformLocalToCanvas;
    final MethodHandle transformCanvasToLocal;
    final MethodHandle vectorGetX;
    final MethodHandle vectorGetY;
    final Constructor<?> vectorCtor;

    final MethodHandle guidGetUuidString;
    final MethodHandle idGetIdString;
    final Constructor<?> drawableIdCtor;
    final Constructor<?> deformerIdCtor;
    final Constructor<?> paramIdCtor;
    final Constructor<?> paramGuidCtor;
    final Constructor<?> paramSourceCtor;
    final Constructor<?> morphTargetCtor;
    final Constructor<?> copyParamCtor;
    final Object duplicateCopyMode;
    final MethodHandle copyParamDoCopy;

    CubismMirrorHostHandles(final ClassLoader loader) throws ReflectiveOperationException {
        this.hostLoader = Objects.requireNonNull(loader, "loader");
        final HostHandleBinder binder = HostHandleBinder.forLoader(BINDING_TABLE, loader);

        this.modelingDocumentClass = binder.loadClass("modelingDocument");
        this.artMeshSourceClass = binder.loadClass("artMeshSource");
        this.warpSourceClass = binder.loadClass("warpSource");
        this.rotationSourceClass = binder.loadClass("rotationSource");
        final Class<?> formBase = binder.loadClass("formBase");
        final Class<?> paramSource = binder.loadClass("paramSource");
        final Class<?> morphTarget = binder.loadClass("morphTarget");
        final Class<?> gVector2 = binder.loadClass("gVector2");
        final Class<?> copyParam = binder.loadClass("copyParam");
        final Class<?> copyMode = binder.loadClass("copyMode");
        final Class<?> paramGuid = binder.loadClass("paramGuid");
        final Class<?> drawableId = binder.loadClass("drawableId");
        final Class<?> deformerId = binder.loadClass("deformerId");
        final Class<?> paramId = binder.loadClass("paramId");
        this.function0Class = binder.loadClass("function0");

        appCtrlInstance = binder.staticCall("appCtrlInstance", REF_0);
        appCtrlGetAllModelDocs =
                binder.virtual("appCtrlGetAllModelDocs", MethodType.methodType(List.class, Object.class));
        appCtrlGetCurrentDoc = binder.virtual("appCtrlGetCurrentDoc", REF_1);
        appCtrlGetCompletePack = binder.virtual("appCtrlGetCompletePack", REF_1);
        appCtrlGetUpdateManager = binder.virtual("appCtrlGetUpdateManager", REF_1);

        updateManagerGetSelectionGuids =
                binder.virtual("updateManagerGetSelectionGuids", MethodType.methodType(List.class, Object.class));
        updateManagerSetSelection = binder.virtual(
                "updateManagerSetSelection",
                MethodType.methodType(
                        void.class, Object.class, Object.class, List.class, boolean.class, boolean.class));
        packUpdatePartPalette =
                binder.virtual("packUpdatePartPalette", MethodType.methodType(void.class, Object.class, boolean.class));
        packUpdateDeformerPalette = binder.virtual(
                "packUpdateDeformerPalette", MethodType.methodType(void.class, Object.class, boolean.class));
        packUpdateParameter =
                binder.virtual("packUpdateParameter", MethodType.methodType(void.class, Object.class, boolean.class));
        packRepaintCanvas =
                binder.virtual("packRepaintCanvas", MethodType.methodType(void.class, Object.class, boolean.class));

        docGetModelSource = binder.virtual("docGetModelSource", REF_1);
        docGetCurrentEditMode = binder.virtual("docGetCurrentEditMode", REF_1);

        editModeGetDoc = binder.virtual("editModeGetDoc", REF_1);
        editModeIsEditing = binder.virtual("editModeIsEditing", BOOL_1);
        editModeGetCurrentUndo = binder.virtual("editModeGetCurrentUndo", REF_1);
        editModeBeginEdit =
                binder.virtual("editModeBeginEdit", MethodType.methodType(Object.class, Object.class, String.class));
        editModeEndEdit = binder.virtual(
                "editModeEndEdit", MethodType.methodType(boolean.class, Object.class, boolean.class, Object.class));

        groupUndoPlusAssign = binder.virtual("groupUndoPlusAssign", VOID_2);
        groupUndoGetEditCount = binder.virtual("groupUndoGetEditCount", INT_1);
        groupUndoUndo = binder.virtual("groupUndoUndo", VOID_1);

        modelSourceGetGuid = binder.virtual("modelSourceGetGuid", REF_1);
        modelSourceGetCanvas = binder.virtual("modelSourceGetCanvas", REF_1);
        canvasGetPixelWidth = binder.virtual("canvasGetPixelWidth", INT_1);
        canvasGetPixelHeight = binder.virtual("canvasGetPixelHeight", INT_1);
        modelSourceGetDocument = binder.virtual("modelSourceGetDocument", REF_1);
        modelSourceGetCurrentInstance = binder.virtual("modelSourceGetCurrentInstance", REF_1);
        modelSourceGetAllObjects =
                binder.virtual("modelSourceGetAllObjects", MethodType.methodType(List.class, Object.class));
        modelSourceGetAllParts =
                binder.virtual("modelSourceGetAllParts", MethodType.methodType(List.class, Object.class));
        modelSourceGetRootPart = binder.virtual("modelSourceGetRootPart", REF_1);
        modelSourceGetRootParameterGroup = binder.virtual("modelSourceGetRootParameterGroup", REF_1);
        modelSourceGetParameterSourceSet = binder.virtual("modelSourceGetParameterSourceSet", REF_1);
        modelSourceGetHandler = binder.virtual("modelSourceGetHandler", REF_1);
        modelSourceUpdateModelInstances = binder.virtual("modelSourceUpdateModelInstances", VOID_1);
        modelSourceUpdateParamInstanceKeepValue = binder.virtual("modelSourceUpdateParamInstanceKeepValue", VOID_1);

        modelHandlerAddControllable = binder.virtual(
                "modelHandlerAddControllable",
                MethodType.methodType(Object.class, Object.class, Object.class, int.class));
        modelHandlerAddParameter = binder.virtual(
                "modelHandlerAddParameter",
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class, int.class));

        modelGetObjectByGuid = binder.virtual("modelGetObjectByGuid", REF_2);
        modelGetDeformerTransform = binder.virtual("modelGetDeformerTransform", REF_2);
        modelGetParameterSet = binder.virtual("modelGetParameterSet", REF_1);

        controllableGetGuid = binder.virtual("controllableGetGuid", REF_1);
        controllableGetId = binder.virtual("controllableGetId", REF_1);
        controllableGetLocalName = binder.virtual("controllableGetLocalName", STRING_1);
        controllableSetLocalName = binder.virtual(
                "controllableSetLocalName", MethodType.methodType(void.class, Object.class, String.class));
        controllableGetParent = binder.virtual("controllableGetParent", REF_1);
        controllableGetTargetDeformerGuid = binder.virtual("controllableGetTargetDeformerGuid", REF_1);
        controllableGetKeyforms =
                binder.virtual("controllableGetKeyforms", MethodType.methodType(List.class, Object.class));
        controllableGetDefaultKeyForm = binder.virtual("controllableGetDefaultKeyForm", REF_1);
        controllableGetKeyFormByGuid = binder.virtual("controllableGetKeyFormByGuid", REF_2);
        controllableGetKeyformGridSource = binder.virtual("controllableGetKeyformGridSource", REF_1);
        controllableGetKeyformMorphTargetSet = binder.virtual("controllableGetKeyformMorphTargetSet", REF_1);
        controllableGetHandler = binder.virtual("controllableGetHandler", REF_1);
        controllableDeepCopy = binder.virtual("controllableDeepCopy", REF_2);
        formDeepCopy = binder.virtual("formDeepCopy", REF_2);
        morphTargetSetup = binder.virtual("morphTargetSetup", VOID_2);
        controllableSetChildrensDirtyFlags = binder.virtual("controllableSetChildrensDirtyFlags", VOID_1);

        drawableSetId = binder.virtual("drawableSetId", VOID_2);
        deformerSetId = binder.virtual("deformerSetId", VOID_2);
        deformerSetUpdatedFlag = binder.virtual("deformerSetUpdatedFlag", VOID_1);

        instanceGetCurrentKeyform = binder.virtual("instanceGetCurrentKeyform", REF_1);
        instanceGetCurrentGridKeyform = binder.virtual("instanceGetCurrentGridKeyform", REF_1);

        handlerCreateUndoAll =
                binder.virtual("handlerCreateUndoAll", MethodType.methodType(Object.class, Object.class, String.class));
        handlerCreateUndoKeyform = binder.virtual(
                "handlerCreateUndoKeyform", MethodType.methodType(Object.class, Object.class, String.class));
        handlerCreateUndoGrid = binder.virtual(
                "handlerCreateUndoGrid", MethodType.methodType(Object.class, Object.class, String.class));
        handlerCreateUndoMorph = binder.virtual(
                "handlerCreateUndoMorph", MethodType.methodType(Object.class, Object.class, String.class));

        artMeshGetPositions = binder.virtual("artMeshGetPositions", MethodType.methodType(float[].class, Object.class));
        artMeshGetIndices = binder.virtual("artMeshGetIndices", MethodType.methodType(int[].class, Object.class));
        artMeshSetIndices =
                binder.virtual("artMeshSetIndices", MethodType.methodType(void.class, Object.class, int[].class));
        artMeshFormGetPositions =
                binder.virtual("artMeshFormGetPositions", MethodType.methodType(float[].class, Object.class));
        artMeshFormSetPositions = binder.virtual(
                "artMeshFormSetPositions", MethodType.methodType(void.class, Object.class, float[].class));

        warpGetRow = binder.virtual("warpGetRow", INT_1);
        warpGetCol = binder.virtual("warpGetCol", INT_1);
        warpIsQuadTransform = binder.virtual("warpIsQuadTransform", BOOL_1);
        warpFormGetPositions =
                binder.virtual("warpFormGetPositions", MethodType.methodType(float[].class, Object.class));
        warpFormSetPositions =
                binder.virtual("warpFormSetPositions", MethodType.methodType(void.class, Object.class, float[].class));

        rotationGetBaseAngle = binder.virtual("rotationGetBaseAngle", FLOAT_1);
        rotationSetBaseAngle =
                binder.virtual("rotationSetBaseAngle", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetOriginX = binder.virtual("rotationFormGetOriginX", FLOAT_1);
        rotationFormSetOriginX =
                binder.virtual("rotationFormSetOriginX", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetOriginY = binder.virtual("rotationFormGetOriginY", FLOAT_1);
        rotationFormSetOriginY =
                binder.virtual("rotationFormSetOriginY", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetAngle = binder.virtual("rotationFormGetAngle", FLOAT_1);
        rotationFormSetAngle =
                binder.virtual("rotationFormSetAngle", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetScale = binder.virtual("rotationFormGetScale", FLOAT_1);
        rotationFormSetScale =
                binder.virtual("rotationFormSetScale", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormIsReflectX = binder.virtual("rotationFormIsReflectX", BOOL_1);
        rotationFormSetReflectX = binder.virtual(
                "rotationFormSetReflectX", MethodType.methodType(void.class, Object.class, boolean.class));
        rotationFormIsReflectY = binder.virtual("rotationFormIsReflectY", BOOL_1);
        rotationFormSetReflectY = binder.virtual(
                "rotationFormSetReflectY", MethodType.methodType(void.class, Object.class, boolean.class));

        formGetGuid = binder.virtual("formGetGuid", REF_1);
        formGetEditVersion = binder.virtual("formGetEditVersion", INT_1);
        formSetUpdated = binder.virtual("formSetUpdated", VOID_1);
        drawableFormGetOpacity = binder.virtual("drawableFormGetOpacity", FLOAT_1);
        drawableFormSetOpacity =
                binder.virtual("drawableFormSetOpacity", MethodType.methodType(void.class, Object.class, float.class));
        drawableFormGetDrawOrder = binder.virtual("drawableFormGetDrawOrder", INT_1);
        drawableFormSetDrawOrder =
                binder.virtual("drawableFormSetDrawOrder", MethodType.methodType(void.class, Object.class, int.class));
        deformerFormGetOpacity = binder.virtual("deformerFormGetOpacity", FLOAT_1);
        deformerFormSetOpacity =
                binder.virtual("deformerFormSetOpacity", MethodType.methodType(void.class, Object.class, float.class));

        partGetId = binder.virtual("partGetId", REF_1);
        partGetGuid = binder.virtual("partGetGuid", REF_1);
        partGetHandler = binder.virtual("partGetHandler", REF_1);
        partHandlerAddChild = binder.virtual(
                "partHandlerAddChild", MethodType.methodType(Object.class, Object.class, Object.class, int.class));

        paramSetGetSources = binder.virtual("paramSetGetSources", MethodType.methodType(List.class, Object.class));
        paramSetGetByGuid = binder.virtual("paramSetGetByGuid", REF_2);
        paramSourceGetId = binder.virtual("paramSourceGetId", REF_1);
        paramSourceSetId = binder.virtual("paramSourceSetId", VOID_2);
        paramSourceGetGuid = binder.virtual("paramSourceGetGuid", REF_1);
        paramSourceSetGuid = binder.virtual("paramSourceSetGuid", VOID_2);
        paramSourceGetName = binder.virtual("paramSourceGetName", STRING_1);
        paramSourceSetName =
                binder.virtual("paramSourceSetName", MethodType.methodType(void.class, Object.class, String.class));
        paramSourceGetMin = binder.virtual("paramSourceGetMin", FLOAT_1);
        paramSourceSetMin =
                binder.virtual("paramSourceSetMin", MethodType.methodType(void.class, Object.class, float.class));
        paramSourceGetMax = binder.virtual("paramSourceGetMax", FLOAT_1);
        paramSourceSetMax =
                binder.virtual("paramSourceSetMax", MethodType.methodType(void.class, Object.class, float.class));
        paramSourceGetDefault = binder.virtual("paramSourceGetDefault", FLOAT_1);
        paramSourceSetDefault =
                binder.virtual("paramSourceSetDefault", MethodType.methodType(void.class, Object.class, float.class));
        paramSourceIsRepeat = binder.virtual("paramSourceIsRepeat", BOOL_1);
        paramSourceSetRepeat =
                binder.virtual("paramSourceSetRepeat", MethodType.methodType(void.class, Object.class, boolean.class));
        paramSourceIsMorphTarget = binder.virtual("paramSourceIsMorphTarget", BOOL_1);
        paramSourceGetParamType = binder.virtual("paramSourceGetParamType", REF_1);
        paramSourceSetParamType = binder.virtual("paramSourceSetParamType", VOID_2);
        paramSourceGetParentGroup = binder.virtual("paramSourceGetParentGroup", REF_1);

        runtimeParamSetGetByGuid = binder.virtual("runtimeParamSetGetByGuid", REF_2);
        runtimeParamSetGetUpdateVersion = binder.virtual("runtimeParamSetGetUpdateVersion", INT_1);
        runtimeParamSetSetUpdateVersion = binder.setter("runtimeParamSetSetUpdateVersion", VOID_OBJ_INT);
        runtimeParamGetValue = binder.virtual("runtimeParamGetValue", FLOAT_1);
        runtimeParamSetValue =
                binder.virtual("runtimeParamSetValue", MethodType.methodType(void.class, Object.class, float.class));

        gridGetBindings = binder.virtual("gridGetBindings", MethodType.methodType(List.class, Object.class));
        gridGetKeyformsOnGrid =
                binder.virtual("gridGetKeyformsOnGrid", MethodType.methodType(List.class, Object.class));
        gridFindBinding = binder.virtual("gridFindBinding", REF_2);
        gridFindKeyformByAccessKey = binder.virtual("gridFindKeyformByAccessKey", REF_2);
        gridAddKey = binder.virtual(
                "gridAddKey", MethodType.methodType(void.class, Object.class, float.class, Object.class));
        gridRemoveKey = binder.virtual(
                "gridRemoveKey", MethodType.methodType(void.class, Object.class, float.class, Object.class));
        gridRemoveAllKey = binder.virtual("gridRemoveAllKey", VOID_3);
        gridChangeParameter = binder.virtual("gridChangeParameter", VOID_3);
        gridRearrangeKeys = binder.virtual(
                "gridRearrangeKeys",
                MethodType.methodType(void.class, Object.class, Object.class, List.class, List.class));
        gridReverseKeys = binder.virtual("gridReverseKeys", VOID_2);
        gridSetDirtyFlag =
                binder.virtual("gridSetDirtyFlag", MethodType.methodType(void.class, Object.class, boolean.class));

        keyformOnGridGetAccessKey = binder.virtual("keyformOnGridGetAccessKey", REF_1);
        keyformOnGridGetFormGuid = binder.virtual("keyformOnGridGetFormGuid", REF_1);
        accessKeyGetList = binder.virtual("accessKeyGetList", MethodType.methodType(List.class, Object.class));
        keyOnParamGetParamGuid = binder.virtual("keyOnParamGetParamGuid", REF_1);
        keyOnParamGetValue = binder.virtual("keyOnParamGetValue", FLOAT_1);
        bindingGetParamGuid = binder.virtual("bindingGetParamGuid", REF_1);
        bindingGetKeys = binder.virtual("bindingGetKeys", MethodType.methodType(List.class, Object.class));

        morphSetGetTargets = binder.virtual("morphSetGetTargets", MethodType.methodType(List.class, Object.class));
        morphSetReplaceParameter = binder.virtual("morphSetReplaceParameter", VOID_3);
        morphSetFindKeyform = binder.virtual(
                "morphSetFindKeyform", MethodType.methodType(Object.class, Object.class, Object.class, float.class));
        morphSetAdd = binder.virtual("morphSetAdd", VOID_2);
        morphSetRemove = binder.virtual("morphSetRemove", VOID_2);
        morphTargetGetParamGuid = binder.virtual("morphTargetGetParamGuid", REF_1);
        morphTargetGetKeyValue =
                binder.virtual("morphTargetGetKeyValue", MethodType.methodType(Float.class, Object.class));
        morphTargetGetKeyform = binder.virtual("morphTargetGetKeyform", REF_1);
        morphTargetSetParamAndKey = binder.optionalVirtual(
                "morphTargetSetParamAndKey",
                MethodType.methodType(void.class, Object.class, Object.class, Float.class));
        morphTargetBind5000 = binder.optionalVirtual(
                "morphTargetBind5000",
                MethodType.methodType(void.class, Object.class, Object.class, Float.class, Object.class));
        if (morphTargetSetParamAndKey == null && morphTargetBind5000 == null) {
            throw new NoSuchMethodException(
                    "Neither morphTargetSetParamAndKey nor morphTargetBind5000 could be bound on "
                            + morphTarget.getName());
        }

        transformLocalToCanvas = binder.virtual(
                "transformLocalToCanvas",
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class, int.class));
        transformCanvasToLocal = binder.virtual(
                "transformCanvasToLocal",
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class, int.class));
        vectorGetX = binder.virtual("vectorGetX", FLOAT_1);
        vectorGetY = binder.virtual("vectorGetY", FLOAT_1);
        vectorCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(gVector2, float.class, float.class);

        guidGetUuidString = binder.virtual("guidGetUuidString", STRING_1);
        idGetIdString = binder.virtual("idGetIdString", STRING_1);
        drawableIdCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(drawableId, String.class);
        deformerIdCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(deformerId, String.class);
        paramIdCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(paramId, String.class);
        paramGuidCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(paramGuid, UUID.class);
        paramSourceCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(paramSource);
        morphTargetCtor = dev.turboism.core.reflect.HostHandleBinder.publicConstructor(
                morphTarget, formBase, paramGuid, float.class);
        copyParamCtor =
                dev.turboism.core.reflect.HostHandleBinder.publicConstructor(copyParam, copyMode, boolean.class);
        duplicateCopyMode = dev.turboism.core.reflect.HostHandleBinder.publicField(
                        copyMode, MirrorHostNames.COPY_MODE_DEFAULT_FIELD)
                .get(null);
        copyParamDoCopy = binder.virtual("copyParamDoCopy", REF_2);
    }

    /** Creates a handle table backed by explicit class and method-handle resolvers (for unit tests). */
    CubismMirrorHostHandles(final Function<String, Class<?>> classes, final Function<String, MethodHandle> handles) {
        this.hostLoader = CubismMirrorHostHandles.class.getClassLoader();
        this.modelingDocumentClass = classes.apply("modelingDocumentClass");
        this.artMeshSourceClass = classes.apply("artMeshSourceClass");
        this.warpSourceClass = classes.apply("warpSourceClass");
        this.rotationSourceClass = classes.apply("rotationSourceClass");
        this.function0Class = classes.apply("function0Class");

        this.appCtrlInstance = handles.apply("appCtrlInstance");
        this.appCtrlGetAllModelDocs = handles.apply("appCtrlGetAllModelDocs");
        this.appCtrlGetCurrentDoc = handles.apply("appCtrlGetCurrentDoc");
        this.appCtrlGetCompletePack = handles.apply("appCtrlGetCompletePack");
        this.appCtrlGetUpdateManager = handles.apply("appCtrlGetUpdateManager");

        this.updateManagerGetSelectionGuids = handles.apply("updateManagerGetSelectionGuids");
        this.updateManagerSetSelection = handles.apply("updateManagerSetSelection");
        this.packUpdatePartPalette = handles.apply("packUpdatePartPalette");
        this.packUpdateDeformerPalette = handles.apply("packUpdateDeformerPalette");
        this.packUpdateParameter = handles.apply("packUpdateParameter");
        this.packRepaintCanvas = handles.apply("packRepaintCanvas");

        this.docGetModelSource = handles.apply("docGetModelSource");
        this.docGetCurrentEditMode = handles.apply("docGetCurrentEditMode");

        this.editModeGetDoc = handles.apply("editModeGetDoc");
        this.editModeIsEditing = handles.apply("editModeIsEditing");
        this.editModeGetCurrentUndo = handles.apply("editModeGetCurrentUndo");
        this.editModeBeginEdit = handles.apply("editModeBeginEdit");
        this.editModeEndEdit = handles.apply("editModeEndEdit");

        this.groupUndoPlusAssign = handles.apply("groupUndoPlusAssign");
        this.groupUndoGetEditCount = handles.apply("groupUndoGetEditCount");
        this.groupUndoUndo = handles.apply("groupUndoUndo");

        this.modelSourceGetGuid = handles.apply("modelSourceGetGuid");
        this.modelSourceGetCanvas = handles.apply("modelSourceGetCanvas");
        this.modelSourceGetDocument = handles.apply("modelSourceGetDocument");
        this.modelSourceGetCurrentInstance = handles.apply("modelSourceGetCurrentInstance");
        this.modelSourceGetAllObjects = handles.apply("modelSourceGetAllObjects");
        this.modelSourceGetAllParts = handles.apply("modelSourceGetAllParts");
        this.modelSourceGetRootPart = handles.apply("modelSourceGetRootPart");
        this.modelSourceGetRootParameterGroup = handles.apply("modelSourceGetRootParameterGroup");
        this.modelSourceGetParameterSourceSet = handles.apply("modelSourceGetParameterSourceSet");
        this.modelSourceGetHandler = handles.apply("modelSourceGetHandler");
        this.modelSourceUpdateModelInstances = handles.apply("modelSourceUpdateModelInstances");
        this.modelSourceUpdateParamInstanceKeepValue = handles.apply("modelSourceUpdateParamInstanceKeepValue");

        this.modelHandlerAddControllable = handles.apply("modelHandlerAddControllable");
        this.modelHandlerAddParameter = handles.apply("modelHandlerAddParameter");

        this.modelGetObjectByGuid = handles.apply("modelGetObjectByGuid");
        this.modelGetDeformerTransform = handles.apply("modelGetDeformerTransform");
        this.modelGetParameterSet = handles.apply("modelGetParameterSet");

        this.controllableGetGuid = handles.apply("controllableGetGuid");
        this.controllableGetId = handles.apply("controllableGetId");
        this.controllableGetLocalName = handles.apply("controllableGetLocalName");
        this.controllableSetLocalName = handles.apply("controllableSetLocalName");
        this.controllableGetParent = handles.apply("controllableGetParent");
        this.controllableGetTargetDeformerGuid = handles.apply("controllableGetTargetDeformerGuid");
        this.controllableGetKeyforms = handles.apply("controllableGetKeyforms");
        this.controllableGetDefaultKeyForm = handles.apply("controllableGetDefaultKeyForm");
        this.controllableGetKeyFormByGuid = handles.apply("controllableGetKeyFormByGuid");
        this.controllableGetKeyformGridSource = handles.apply("controllableGetKeyformGridSource");
        this.controllableGetKeyformMorphTargetSet = handles.apply("controllableGetKeyformMorphTargetSet");
        this.controllableGetHandler = handles.apply("controllableGetHandler");
        this.controllableDeepCopy = handles.apply("controllableDeepCopy");
        this.formDeepCopy = handles.apply("formDeepCopy");
        this.morphTargetSetup = handles.apply("morphTargetSetup");
        this.controllableSetChildrensDirtyFlags = handles.apply("controllableSetChildrensDirtyFlags");

        this.drawableSetId = handles.apply("drawableSetId");
        this.deformerSetId = handles.apply("deformerSetId");
        this.deformerSetUpdatedFlag = handles.apply("deformerSetUpdatedFlag");

        this.instanceGetCurrentKeyform = handles.apply("instanceGetCurrentKeyform");
        this.instanceGetCurrentGridKeyform = handles.apply("instanceGetCurrentGridKeyform");

        this.handlerCreateUndoAll = handles.apply("handlerCreateUndoAll");
        this.handlerCreateUndoKeyform = handles.apply("handlerCreateUndoKeyform");
        this.handlerCreateUndoGrid = handles.apply("handlerCreateUndoGrid");
        this.handlerCreateUndoMorph = handles.apply("handlerCreateUndoMorph");

        this.artMeshGetPositions = handles.apply("artMeshGetPositions");
        this.artMeshGetIndices = handles.apply("artMeshGetIndices");
        this.artMeshSetIndices = handles.apply("artMeshSetIndices");
        this.artMeshFormGetPositions = handles.apply("artMeshFormGetPositions");
        this.artMeshFormSetPositions = handles.apply("artMeshFormSetPositions");

        this.warpGetRow = handles.apply("warpGetRow");
        this.warpGetCol = handles.apply("warpGetCol");
        this.warpIsQuadTransform = handles.apply("warpIsQuadTransform");
        this.warpFormGetPositions = handles.apply("warpFormGetPositions");
        this.warpFormSetPositions = handles.apply("warpFormSetPositions");

        this.rotationGetBaseAngle = handles.apply("rotationGetBaseAngle");
        this.rotationSetBaseAngle = handles.apply("rotationSetBaseAngle");
        this.rotationFormGetOriginX = handles.apply("rotationFormGetOriginX");
        this.rotationFormSetOriginX = handles.apply("rotationFormSetOriginX");
        this.rotationFormGetOriginY = handles.apply("rotationFormGetOriginY");
        this.rotationFormSetOriginY = handles.apply("rotationFormSetOriginY");
        this.rotationFormGetAngle = handles.apply("rotationFormGetAngle");
        this.rotationFormSetAngle = handles.apply("rotationFormSetAngle");
        this.rotationFormGetScale = handles.apply("rotationFormGetScale");
        this.rotationFormSetScale = handles.apply("rotationFormSetScale");
        this.rotationFormIsReflectX = handles.apply("rotationFormIsReflectX");
        this.rotationFormSetReflectX = handles.apply("rotationFormSetReflectX");
        this.rotationFormIsReflectY = handles.apply("rotationFormIsReflectY");
        this.rotationFormSetReflectY = handles.apply("rotationFormSetReflectY");

        this.formGetGuid = handles.apply("formGetGuid");
        this.formGetEditVersion = handles.apply("formGetEditVersion");
        this.formSetUpdated = handles.apply("formSetUpdated");
        this.drawableFormGetOpacity = handles.apply("drawableFormGetOpacity");
        this.drawableFormSetOpacity = handles.apply("drawableFormSetOpacity");
        this.drawableFormGetDrawOrder = handles.apply("drawableFormGetDrawOrder");
        this.drawableFormSetDrawOrder = handles.apply("drawableFormSetDrawOrder");
        this.deformerFormGetOpacity = handles.apply("deformerFormGetOpacity");
        this.deformerFormSetOpacity = handles.apply("deformerFormSetOpacity");

        this.partGetId = handles.apply("partGetId");
        this.partGetGuid = handles.apply("partGetGuid");
        this.partGetHandler = handles.apply("partGetHandler");
        this.partHandlerAddChild = handles.apply("partHandlerAddChild");

        this.paramSetGetSources = handles.apply("paramSetGetSources");
        this.paramSetGetByGuid = handles.apply("paramSetGetByGuid");
        this.paramSourceGetId = handles.apply("paramSourceGetId");
        this.paramSourceSetId = handles.apply("paramSourceSetId");
        this.paramSourceGetGuid = handles.apply("paramSourceGetGuid");
        this.paramSourceSetGuid = handles.apply("paramSourceSetGuid");
        this.paramSourceGetName = handles.apply("paramSourceGetName");
        this.paramSourceSetName = handles.apply("paramSourceSetName");
        this.paramSourceGetMin = handles.apply("paramSourceGetMin");
        this.paramSourceSetMin = handles.apply("paramSourceSetMin");
        this.paramSourceGetMax = handles.apply("paramSourceGetMax");
        this.paramSourceSetMax = handles.apply("paramSourceSetMax");
        this.paramSourceGetDefault = handles.apply("paramSourceGetDefault");
        this.paramSourceSetDefault = handles.apply("paramSourceSetDefault");
        this.paramSourceIsRepeat = handles.apply("paramSourceIsRepeat");
        this.paramSourceSetRepeat = handles.apply("paramSourceSetRepeat");
        this.paramSourceIsMorphTarget = handles.apply("paramSourceIsMorphTarget");
        this.paramSourceGetParamType = handles.apply("paramSourceGetParamType");
        this.paramSourceSetParamType = handles.apply("paramSourceSetParamType");
        this.paramSourceGetParentGroup = handles.apply("paramSourceGetParentGroup");

        this.runtimeParamSetGetByGuid = handles.apply("runtimeParamSetGetByGuid");
        this.runtimeParamSetGetUpdateVersion = handles.apply("runtimeParamSetGetUpdateVersion");
        this.runtimeParamSetSetUpdateVersion = handles.apply("runtimeParamSetSetUpdateVersion");
        this.runtimeParamGetValue = handles.apply("runtimeParamGetValue");
        this.runtimeParamSetValue = handles.apply("runtimeParamSetValue");

        this.gridGetBindings = handles.apply("gridGetBindings");
        this.gridGetKeyformsOnGrid = handles.apply("gridGetKeyformsOnGrid");
        this.gridFindBinding = handles.apply("gridFindBinding");
        this.gridFindKeyformByAccessKey = handles.apply("gridFindKeyformByAccessKey");
        this.gridAddKey = handles.apply("gridAddKey");
        this.gridRemoveKey = handles.apply("gridRemoveKey");
        this.gridRemoveAllKey = handles.apply("gridRemoveAllKey");
        this.gridChangeParameter = handles.apply("gridChangeParameter");
        this.gridRearrangeKeys = handles.apply("gridRearrangeKeys");
        this.gridReverseKeys = handles.apply("gridReverseKeys");
        this.gridSetDirtyFlag = handles.apply("gridSetDirtyFlag");

        this.keyformOnGridGetAccessKey = handles.apply("keyformOnGridGetAccessKey");
        this.keyformOnGridGetFormGuid = handles.apply("keyformOnGridGetFormGuid");
        this.accessKeyGetList = handles.apply("accessKeyGetList");
        this.keyOnParamGetParamGuid = handles.apply("keyOnParamGetParamGuid");
        this.keyOnParamGetValue = handles.apply("keyOnParamGetValue");
        this.bindingGetParamGuid = handles.apply("bindingGetParamGuid");
        this.bindingGetKeys = handles.apply("bindingGetKeys");

        this.morphSetGetTargets = handles.apply("morphSetGetTargets");
        this.morphSetReplaceParameter = handles.apply("morphSetReplaceParameter");
        this.morphSetFindKeyform = handles.apply("morphSetFindKeyform");
        this.morphSetAdd = handles.apply("morphSetAdd");
        this.morphSetRemove = handles.apply("morphSetRemove");
        this.morphTargetGetParamGuid = handles.apply("morphTargetGetParamGuid");
        this.morphTargetGetKeyValue = handles.apply("morphTargetGetKeyValue");
        this.morphTargetGetKeyform = handles.apply("morphTargetGetKeyform");
        this.morphTargetSetParamAndKey = handles.apply("morphTargetSetParamAndKey");
        this.morphTargetBind5000 = handles.apply("morphTargetBind5000");

        this.canvasGetPixelWidth = handles.apply("canvasGetPixelWidth");
        this.canvasGetPixelHeight = handles.apply("canvasGetPixelHeight");

        this.transformLocalToCanvas = handles.apply("transformLocalToCanvas");
        this.transformCanvasToLocal = handles.apply("transformCanvasToLocal");
        this.vectorGetX = handles.apply("vectorGetX");
        this.vectorGetY = handles.apply("vectorGetY");
        this.vectorCtor = null;

        this.guidGetUuidString = handles.apply("guidGetUuidString");
        this.idGetIdString = handles.apply("idGetIdString");
        this.drawableIdCtor = null;
        this.deformerIdCtor = null;
        this.paramIdCtor = null;
        this.paramGuidCtor = null;
        this.paramSourceCtor = null;
        this.morphTargetCtor = null;
        this.copyParamCtor = null;
        this.duplicateCopyMode = null;
        this.copyParamDoCopy = handles.apply("copyParamDoCopy");
    }

    /** Executes native {@code CopyParam.doCopy { source.deepCopy(copyParam) }} to preserve full native fidelity. */
    Object deepDuplicate(final Object controllableSource) {
        return duplicate(controllableSource, controllableDeepCopy);
    }

    Object duplicateForm(final Object template) {
        return duplicate(template, formDeepCopy);
    }

    private Object duplicate(final Object source, final MethodHandle copier) {
        try {
            final Object copyParam = dev.turboism.core.reflect.HostHandleBinder.newInstance(
                    copyParamCtor, duplicateCopyMode, Boolean.FALSE);
            final Object fn0 =
                    Proxy.newProxyInstance(hostLoader, new Class<?>[] {function0Class}, (proxy, method, args) -> {
                        if ("invoke".equals(method.getName())) {
                            return copier.invokeExact(source, copyParam);
                        }
                        return null;
                    });
            return copyParamDoCopy.invokeExact(copyParam, fn0);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new IllegalStateException("Failed to deep-copy Cubism source object.", failure);
        }
    }

    /** Invokes a host MethodHandle and rethrows fatal errors unwrapped. */
    static RuntimeException rethrow(final String context, final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new IllegalStateException(context, failure);
    }

    String uuidString(final Object guidObject) {
        if (guidObject == null) {
            return "";
        }
        try {
            final String value = (String) guidGetUuidString.invokeExact(guidObject);
            return value == null ? "" : value;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to read Guid string.", failure);
        }
    }

    String idString(final Object idObject) {
        if (idObject == null) {
            return "";
        }
        try {
            final String value = (String) idGetIdString.invokeExact(idObject);
            return value == null ? "" : value;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to read Cubism Id string.", failure);
        }
    }

    /** Resolves the collision-free model identity for one live {@code CModelSource}. */
    String modelIdentity(final Object modelSource) {
        if (modelSource == null) {
            return "";
        }
        try {
            final String rawGuid = uuidString(modelSourceGetGuid.invokeExact(modelSource));
            if (rawGuid.isBlank()) {
                return "";
            }
            final Object doc = modelSourceGetDocument.invokeExact(modelSource);
            return CubismModelIdentity.resolveForDocument(doc, modelSource, rawGuid);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to resolve model identity.", failure);
        }
    }

    /** Resolves an open modeling document matching {@code modelGuid}, or null when closed. */
    Object findModelDocument(final String modelGuid) {
        try {
            final Object appCtrl = appCtrlInstance.invokeExact();
            if (appCtrl == null) {
                return null;
            }
            // Verified host handle returns List<Object> of model documents.
            @SuppressWarnings("unchecked")
            final List<Object> docs = (List<Object>) appCtrlGetAllModelDocs.invokeExact(appCtrl);
            if (docs == null) {
                return null;
            }
            for (final Object doc : docs) {
                if (doc == null) {
                    continue;
                }
                final Object source = docGetModelSource.invokeExact(doc);
                if (source != null) {
                    final String rawGuid = uuidString(modelSourceGetGuid.invokeExact(source));
                    if (modelGuid.equals(CubismModelIdentity.resolveForDocument(doc, source, rawGuid))) {
                        return doc;
                    }
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to locate modeling document.", failure);
        }
    }

    /** Finds a controllable source inside {@code modelSource} by GUID or ID string. */
    Object findObjectByIdOrGuid(final Object modelSource, final String idOrGuid) {
        if (modelSource == null || idOrGuid == null || idOrGuid.isBlank()) {
            return null;
        }
        try {
            // Verified host handle returns List<Object> of controllable model objects.
            @SuppressWarnings("unchecked")
            final List<Object> objects = (List<Object>) modelSourceGetAllObjects.invokeExact(modelSource);
            if (objects == null) {
                return null;
            }
            for (final Object obj : objects) {
                if (obj == null) {
                    continue;
                }
                if (idOrGuid.equals(uuidString(controllableGetGuid.invokeExact(obj)))
                        || idOrGuid.equals(idString(controllableGetId.invokeExact(obj)))) {
                    return obj;
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to find object by ID or GUID.", failure);
        }
    }

    /** Finds a controllable source inside {@code modelSource} by GUID string. */
    Object findObjectByGuid(final Object modelSource, final String objectGuid) {
        if (modelSource == null || objectGuid == null || objectGuid.isBlank()) {
            return null;
        }
        try {
            // Verified host handle returns List<Object> of controllable model objects.
            @SuppressWarnings("unchecked")
            final List<Object> objects = (List<Object>) modelSourceGetAllObjects.invokeExact(modelSource);
            if (objects == null) {
                return null;
            }
            for (final Object obj : objects) {
                if (obj != null && objectGuid.equals(uuidString(controllableGetGuid.invokeExact(obj)))) {
                    return obj;
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to find object by GUID.", failure);
        }
    }

    /** Finds a parameter source inside {@code modelSource} by parameter ID string. */
    Object findParameterById(final Object modelSource, final String parameterId) {
        if (modelSource == null || parameterId == null || parameterId.isBlank()) {
            return null;
        }
        try {
            final Object paramSet = modelSourceGetParameterSourceSet.invokeExact(modelSource);
            if (paramSet == null) {
                return null;
            }
            // Verified host handle returns List<Object> of parameter sources.
            @SuppressWarnings("unchecked")
            final List<Object> sources = (List<Object>) paramSetGetSources.invokeExact(paramSet);
            if (sources == null) {
                return null;
            }
            for (final Object param : sources) {
                if (param != null && parameterId.equals(idString(paramSourceGetId.invokeExact(param)))) {
                    return param;
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to find parameter by ID.", failure);
        }
    }

    /** Finds a parameter source inside {@code modelSource} by parameter GUID string. */
    Object findParameterByGuidString(final Object modelSource, final String paramGuid) {
        if (modelSource == null || paramGuid == null || paramGuid.isBlank()) {
            return null;
        }
        try {
            final Object paramSet = modelSourceGetParameterSourceSet.invokeExact(modelSource);
            if (paramSet == null) {
                return null;
            }
            // Verified host handle returns List<Object> of parameter sources.
            @SuppressWarnings("unchecked")
            final List<Object> sources = (List<Object>) paramSetGetSources.invokeExact(paramSet);
            if (sources == null) {
                return null;
            }
            for (final Object param : sources) {
                if (param != null && paramGuid.equals(uuidString(paramSourceGetGuid.invokeExact(param)))) {
                    return param;
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to find parameter by GUID.", failure);
        }
    }

    /** Finds a Part source inside {@code modelSource} by Part ID string. */
    Object findPartById(final Object modelSource, final String partId) {
        if (modelSource == null || partId == null || partId.isBlank()) {
            return null;
        }
        try {
            // Verified host handle returns List<Object> of model parts.
            @SuppressWarnings("unchecked")
            final List<Object> parts = (List<Object>) modelSourceGetAllParts.invokeExact(modelSource);
            if (parts == null) {
                return null;
            }
            for (final Object part : parts) {
                if (part != null && partId.equals(idString(partGetId.invokeExact(part)))) {
                    return part;
                }
            }
            return null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to find Part by ID.", failure);
        }
    }

    /** Returns the model canvas pixel center {@code [centerX, centerY]} in Cubism canvas space. */
    float[] canvasCenter(final Object modelSource) {
        if (modelSource == null) {
            return new float[] {0.0f, 0.0f};
        }
        try {
            final Object canvas = modelSourceGetCanvas.invokeExact(modelSource);
            if (canvas == null) {
                return new float[] {0.0f, 0.0f};
            }
            final int width = (int) canvasGetPixelWidth.invokeExact(canvas);
            final int height = (int) canvasGetPixelHeight.invokeExact(canvas);
            return new float[] {width * 0.5f, height * 0.5f};
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to read model canvas center.", failure);
        }
    }

    /** Transforms flattened {@code x,y} points from local coordinates into canvas coordinates. */
    float[] toCanvasPoints(final Object deformerTransform, final float[] localXy) {
        if (deformerTransform == null) {
            return localXy.clone();
        }
        try {
            final float[] out = new float[localXy.length];
            for (int i = 0; i + 1 < localXy.length; i += 2) {
                final Object inVec =
                        dev.turboism.core.reflect.HostHandleBinder.newInstance(vectorCtor, localXy[i], localXy[i + 1]);
                final Object res = transformLocalToCanvas.invokeExact(deformerTransform, inVec, (Object) null, 1);
                out[i] = (float) vectorGetX.invokeExact(res);
                out[i + 1] = (float) vectorGetY.invokeExact(res);
            }
            return out;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to transform local points to canvas space.", failure);
        }
    }

    /** Transforms flattened {@code x,y} points from canvas coordinates into local coordinates. */
    float[] toLocalPoints(final Object deformerTransform, final float[] canvasXy) {
        if (deformerTransform == null) {
            return canvasXy.clone();
        }
        try {
            final float[] out = new float[canvasXy.length];
            for (int i = 0; i + 1 < canvasXy.length; i += 2) {
                final Object inVec = dev.turboism.core.reflect.HostHandleBinder.newInstance(
                        vectorCtor, canvasXy[i], canvasXy[i + 1]);
                final Object res = transformCanvasToLocal.invokeExact(deformerTransform, inVec, (Object) null, 1);
                out[i] = (float) vectorGetX.invokeExact(res);
                out[i + 1] = (float) vectorGetY.invokeExact(res);
            }
            return out;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw rethrow("Failed to transform canvas points to local space.", failure);
        }
    }

    /** Refreshes Cubism palettes and canvas after structural or keyform mutations. */
    void refreshEditorUi(final boolean parts, final boolean deformers, final boolean parameters) {
        try {
            final Object appCtrl = appCtrlInstance.invokeExact();
            if (appCtrl == null) {
                return;
            }
            final Object pack = appCtrlGetCompletePack.invokeExact(appCtrl);
            if (pack == null) {
                return;
            }
            if (parts) {
                packUpdatePartPalette.invokeExact(pack, false);
            }
            if (deformers) {
                packUpdateDeformerPalette.invokeExact(pack, false);
            }
            if (parameters) {
                packUpdateParameter.invokeExact(pack, false);
            }
            packRepaintCanvas.invokeExact(pack, false);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
