package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.CubismModelIdentity;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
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

    static final String APP_CTRL_CLASS = "com/live2d/cubism/CEAppCtrl";
    static final String UPDATE_MANAGER_CLASS = "com/live2d/cubism/CEUpdateManager";
    static final String COMPLETE_PACK_CLASS = "com/live2d/cubism/pack/CECompletePack";
    static final String EDIT_MODE_CLASS = "com/live2d/cubism/doc/ACEditMode";
    static final String MODELING_DOCUMENT_CLASS = "com/live2d/cubism/doc/modeling/CModelingDocument";
    static final String MODEL_SOURCE_CLASS = "com/live2d/cubism/doc/model/CModelSource";
    static final String IMAGE_CANVAS_CLASS = "com/live2d/graphics/CImageCanvas";
    static final String MODEL_CLASS = "com/live2d/cubism/doc/model/CModel";
    static final String MODEL_HANDLER_CLASS = "com/live2d/cubism/doc/model/ModelHandler";
    static final String CONTROLLABLE_SOURCE_CLASS = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    static final String CONTROLLABLE_CLASS = "com/live2d/cubism/doc/model/ACParameterControllable";
    static final String CONTROLLABLE_HANDLER_CLASS = "com/live2d/cubism/doc/model/ACParameterControllableHandler";
    static final String ART_MESH_SOURCE_CLASS = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    static final String ART_MESH_FORM_CLASS = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm";
    static final String DRAWABLE_SOURCE_CLASS = "com/live2d/cubism/doc/model/drawable/ACDrawableSource";
    static final String DRAWABLE_FORM_CLASS = "com/live2d/cubism/doc/model/drawable/ACDrawableForm";
    static final String DEFORMER_SOURCE_CLASS = "com/live2d/cubism/doc/model/deformer/ACDeformerSource";
    static final String DEFORMER_FORM_CLASS = "com/live2d/cubism/doc/model/deformer/ACDeformerForm";
    static final String WARP_SOURCE_CLASS = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource";
    static final String WARP_FORM_CLASS = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerForm";
    static final String ROTATION_SOURCE_CLASS = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerSource";
    static final String ROTATION_FORM_CLASS = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerForm";
    static final String FORM_BASE_CLASS = "com/live2d/cubism/doc/model/ACForm";
    static final String PART_SOURCE_CLASS = "com/live2d/cubism/doc/model/parts/CPartSource";
    static final String PART_HANDLER_CLASS = "com/live2d/cubism/doc/model/parts/PartHandler";
    static final String PARAM_SOURCE_CLASS = "com/live2d/cubism/doc/model/param/CParameterSource";
    static final String PARAM_SOURCE_SET_CLASS = "com/live2d/cubism/doc/model/param/CParameterSourceSet";
    static final String PARAM_SET_CLASS = "com/live2d/cubism/doc/model/param/CParameterSet";
    static final String PARAM_CLASS = "com/live2d/cubism/doc/model/param/CParameter";
    static final String GRID_SOURCE_CLASS = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";
    static final String KEYFORM_ON_GRID_CLASS = "com/live2d/cubism/doc/model/interpolator/KeyformOnGrid";
    static final String GRID_ACCESS_KEY_CLASS = "com/live2d/cubism/doc/model/interpolator/KeyformGridAccessKey";
    static final String KEY_ON_PARAM_CLASS = "com/live2d/cubism/doc/model/interpolator/KeyOnParameter";
    static final String BINDING_SOURCE_CLASS = "com/live2d/cubism/doc/model/interpolator/KeyformBindingSource";
    static final String MORPH_SET_CLASS = "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTargetSet";
    static final String MORPH_TARGET_CLASS = "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTarget";
    static final String TRANSFORM_CLASS = "com/live2d/doc/selection/ITransformBetweenLocalAndCanvas";
    static final String GVECTOR2_CLASS = "com/live2d/graphics3d/type/GVector2";
    static final String GROUP_UNDO_CLASS = "com/live2d/undo/GroupUndo";
    static final String COPY_PARAM_CLASS = MirrorHostNames.COPY_PARAM_CLASS;
    static final String COPY_MODE_CLASS = MirrorHostNames.COPY_MODE_CLASS;
    static final String GUID_CLASS = "com/live2d/type/Guid";
    static final String PARAM_GUID_CLASS = "com/live2d/type/CParameterGuid";
    static final String ID_BASE_CLASS = "com/live2d/core/id/Id";
    static final String DRAWABLE_ID_CLASS = "com/live2d/cubism/doc/model/id/CDrawableId";
    static final String DEFORMER_ID_CLASS = "com/live2d/cubism/doc/model/id/CDeformerId";
    static final String PARAM_ID_CLASS = "com/live2d/cubism/doc/model/id/CParameterId";
    static final String FUNCTION0_CLASS = "kotlin/jvm/functions/Function0";

    private static final String INT_DESCRIPTOR = "I";
    private static final String GET_INT_DESCRIPTOR = "()I";

    private static final MethodType REF_0 = MethodType.methodType(Object.class);
    private static final MethodType REF_1 = MethodType.methodType(Object.class, Object.class);
    private static final MethodType REF_2 = MethodType.methodType(Object.class, Object.class, Object.class);
    private static final MethodType REF_3 =
            MethodType.methodType(Object.class, Object.class, Object.class, Object.class);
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

        final Class<?> appCtrl = HostHandles.load(loader, APP_CTRL_CLASS);
        final Class<?> updateManager = HostHandles.load(loader, UPDATE_MANAGER_CLASS);
        final Class<?> completePack = HostHandles.load(loader, COMPLETE_PACK_CLASS);
        final Class<?> editMode = HostHandles.load(loader, EDIT_MODE_CLASS);
        this.modelingDocumentClass = HostHandles.load(loader, MODELING_DOCUMENT_CLASS);
        final Class<?> modelSource = HostHandles.load(loader, MODEL_SOURCE_CLASS);
        final Class<?> imageCanvas = HostHandles.load(loader, IMAGE_CANVAS_CLASS);
        final Class<?> model = HostHandles.load(loader, MODEL_CLASS);
        final Class<?> modelHandler = HostHandles.load(loader, MODEL_HANDLER_CLASS);
        final Class<?> controllableSource = HostHandles.load(loader, CONTROLLABLE_SOURCE_CLASS);
        final Class<?> controllable = HostHandles.load(loader, CONTROLLABLE_CLASS);
        final Class<?> controllableHandler = HostHandles.load(loader, CONTROLLABLE_HANDLER_CLASS);
        this.artMeshSourceClass = HostHandles.load(loader, ART_MESH_SOURCE_CLASS);
        final Class<?> artMeshForm = HostHandles.load(loader, ART_MESH_FORM_CLASS);
        final Class<?> drawableSource = HostHandles.load(loader, DRAWABLE_SOURCE_CLASS);
        final Class<?> drawableForm = HostHandles.load(loader, DRAWABLE_FORM_CLASS);
        final Class<?> deformerSource = HostHandles.load(loader, DEFORMER_SOURCE_CLASS);
        final Class<?> deformerForm = HostHandles.load(loader, DEFORMER_FORM_CLASS);
        this.warpSourceClass = HostHandles.load(loader, WARP_SOURCE_CLASS);
        final Class<?> warpForm = HostHandles.load(loader, WARP_FORM_CLASS);
        this.rotationSourceClass = HostHandles.load(loader, ROTATION_SOURCE_CLASS);
        final Class<?> rotationForm = HostHandles.load(loader, ROTATION_FORM_CLASS);
        final Class<?> formBase = HostHandles.load(loader, FORM_BASE_CLASS);
        final Class<?> partSource = HostHandles.load(loader, PART_SOURCE_CLASS);
        final Class<?> partHandler = HostHandles.load(loader, PART_HANDLER_CLASS);
        final Class<?> paramSource = HostHandles.load(loader, PARAM_SOURCE_CLASS);
        final Class<?> paramSourceSet = HostHandles.load(loader, PARAM_SOURCE_SET_CLASS);
        final Class<?> paramSet = HostHandles.load(loader, PARAM_SET_CLASS);
        final Class<?> param = HostHandles.load(loader, PARAM_CLASS);
        final Class<?> gridSource = HostHandles.load(loader, GRID_SOURCE_CLASS);
        final Class<?> keyformOnGrid = HostHandles.load(loader, KEYFORM_ON_GRID_CLASS);
        final Class<?> gridAccessKey = HostHandles.load(loader, GRID_ACCESS_KEY_CLASS);
        final Class<?> keyOnParam = HostHandles.load(loader, KEY_ON_PARAM_CLASS);
        final Class<?> bindingSource = HostHandles.load(loader, BINDING_SOURCE_CLASS);
        final Class<?> morphSet = HostHandles.load(loader, MORPH_SET_CLASS);
        final Class<?> morphTarget = HostHandles.load(loader, MORPH_TARGET_CLASS);
        final Class<?> transform = HostHandles.load(loader, TRANSFORM_CLASS);
        final Class<?> gVector2 = HostHandles.load(loader, GVECTOR2_CLASS);
        final Class<?> groupUndo = HostHandles.load(loader, GROUP_UNDO_CLASS);
        final Class<?> copyParam = HostHandles.load(loader, COPY_PARAM_CLASS);
        final Class<?> copyMode = HostHandles.load(loader, COPY_MODE_CLASS);
        final Class<?> guid = HostHandles.load(loader, GUID_CLASS);
        final Class<?> paramGuid = HostHandles.load(loader, PARAM_GUID_CLASS);
        final Class<?> idBase = HostHandles.load(loader, ID_BASE_CLASS);
        final Class<?> drawableId = HostHandles.load(loader, DRAWABLE_ID_CLASS);
        final Class<?> deformerId = HostHandles.load(loader, DEFORMER_ID_CLASS);
        final Class<?> paramId = HostHandles.load(loader, PARAM_ID_CLASS);
        this.function0Class = HostHandles.load(loader, FUNCTION0_CLASS);

        appCtrlInstance = HostHandles.unreflect(ReflectAccess.publicMethod(appCtrl, "access$get_instance$cp"))
                .asType(REF_0);
        appCtrlGetAllModelDocs = HostHandles.virtual(
                appCtrl, "getAllModelDocs", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));
        appCtrlGetCurrentDoc =
                HostHandles.virtual(appCtrl, "getCurrentDoc", "()Lcom/live2d/cubism/doc/IDocument;", REF_1);
        appCtrlGetCompletePack =
                HostHandles.virtual(appCtrl, "getCompletePack", "()Lcom/live2d/cubism/pack/CECompletePack;", REF_1);
        appCtrlGetUpdateManager =
                HostHandles.virtual(appCtrl, "getUpdateManager", "()Lcom/live2d/cubism/CEUpdateManager;", REF_1);

        updateManagerGetSelectionGuids = HostHandles.virtual(
                updateManager,
                "getSelectionGuidList",
                "()Ljava/util/List;",
                MethodType.methodType(List.class, Object.class));
        updateManagerSetSelection = HostHandles.virtual(
                updateManager,
                "setSelection",
                "(Ljava/lang/Object;Ljava/util/List;ZZ)V",
                MethodType.methodType(
                        void.class, Object.class, Object.class, List.class, boolean.class, boolean.class));
        packUpdatePartPalette = HostHandles.virtual(
                completePack,
                "updatePartPalette",
                "(Z)V",
                MethodType.methodType(void.class, Object.class, boolean.class));
        packUpdateDeformerPalette = HostHandles.virtual(
                completePack,
                "updateDeformerPalette",
                "(Z)V",
                MethodType.methodType(void.class, Object.class, boolean.class));
        packUpdateParameter = HostHandles.virtual(
                completePack,
                "updateParameter",
                "(Z)V",
                MethodType.methodType(void.class, Object.class, boolean.class));
        packRepaintCanvas = HostHandles.virtual(
                completePack, "repaintCanvas", "(Z)V", MethodType.methodType(void.class, Object.class, boolean.class));

        docGetModelSource = HostHandles.virtual(
                modelingDocumentClass, "getModelSource", "()Lcom/live2d/cubism/doc/model/CModelSource;", REF_1);
        docGetCurrentEditMode = HostHandles.virtual(
                modelingDocumentClass,
                "getCurrentEditMode",
                "()Lcom/live2d/cubism/doc/modeling/CModelingEditMode_Base;",
                REF_1);

        editModeGetDoc = HostHandles.virtual(editMode, "getDoc", "()Lcom/live2d/cubism/doc/IDocument;", REF_1);
        editModeIsEditing = HostHandles.virtual(editMode, "isEditing", "()Z", BOOL_1);
        editModeGetCurrentUndo =
                HostHandles.virtual(editMode, "getCurrentUndo", "()Lcom/live2d/undo/GroupUndo;", REF_1);
        editModeBeginEdit = HostHandles.virtual(
                editMode,
                "beginEdit",
                "(Ljava/lang/String;)Lcom/live2d/undo/GroupUndo;",
                MethodType.methodType(Object.class, Object.class, String.class));
        editModeEndEdit = HostHandles.virtual(
                editMode,
                "endEdit",
                "(ZLkotlin/jvm/functions/Function1;)Z",
                MethodType.methodType(boolean.class, Object.class, boolean.class, Object.class));

        groupUndoPlusAssign = HostHandles.virtual(groupUndo, "plusAssign", "(Lcom/live2d/undo/ACUndoable;)V", VOID_2);
        groupUndoGetEditCount = HostHandles.virtual(groupUndo, "getEditCount", "()I", INT_1);
        groupUndoUndo = HostHandles.virtual(groupUndo, "undo", "()V", VOID_1);

        modelSourceGetGuid = HostHandles.virtual(modelSource, "getGuid", "()Lcom/live2d/type/CModelGuid;", REF_1);
        modelSourceGetCanvas =
                HostHandles.virtual(modelSource, "getCanvas", "()Lcom/live2d/graphics/CImageCanvas;", REF_1);
        canvasGetPixelWidth = HostHandles.virtual(imageCanvas, "getPixelWidth", "()I", INT_1);
        canvasGetPixelHeight = HostHandles.virtual(imageCanvas, "getPixelHeight", "()I", INT_1);
        modelSourceGetDocument = HostHandles.virtual(
                modelSource, "getDocument", "()Lcom/live2d/cubism/doc/modeling/CModelingDocument;", REF_1);
        modelSourceGetCurrentInstance =
                HostHandles.virtual(modelSource, "getCurrentInstance", "()Lcom/live2d/cubism/doc/model/CModel;", REF_1);
        modelSourceGetAllObjects = HostHandles.virtual(
                modelSource, "getAllObjects", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));
        modelSourceGetAllParts = HostHandles.virtual(
                modelSource, "getAllParts", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));
        modelSourceGetRootPart = HostHandles.virtual(
                modelSource, "getRootPart", "()Lcom/live2d/cubism/doc/model/parts/CPartSource;", REF_1);
        modelSourceGetRootParameterGroup = HostHandles.virtual(
                modelSource,
                "getRootParameterGroup",
                "()Lcom/live2d/cubism/doc/model/param/group/CParameterGroup;",
                REF_1);
        modelSourceGetParameterSourceSet = HostHandles.virtual(
                modelSource,
                "getParameterSourceSet",
                "()Lcom/live2d/cubism/doc/model/param/CParameterSourceSet;",
                REF_1);
        modelSourceGetHandler =
                HostHandles.virtual(modelSource, "getHandler", "()Lcom/live2d/cubism/doc/model/ModelHandler;", REF_1);
        modelSourceUpdateModelInstances = HostHandles.virtual(modelSource, "updateModelInstances", "()V", VOID_1);
        modelSourceUpdateParamInstanceKeepValue =
                HostHandles.virtual(modelSource, "updateParamInstanceKeepValue", "()V", VOID_1);

        modelHandlerAddControllable = HostHandles.virtual(
                modelHandler,
                MirrorHostNames.MODEL_HANDLER_ADD_CONTROLLABLE_METHOD,
                "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;I)Lcom/live2d/undo/ACUndoable;",
                MethodType.methodType(Object.class, Object.class, Object.class, int.class));
        modelHandlerAddParameter = HostHandles.virtual(
                modelHandler,
                MirrorHostNames.MODEL_HANDLER_ADD_PARAMETER_METHOD,
                "(Lcom/live2d/cubism/doc/model/param/group/CParameterGroup;Lcom/live2d/cubism/doc/model/param/CParameterSource;I)Lcom/live2d/undo/ACUndoable;",
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class, int.class));

        modelGetObjectByGuid = HostHandles.virtual(
                model,
                "getObject",
                "(Lcom/live2d/type/Guid;)Lcom/live2d/cubism/doc/model/ACParameterControllable;",
                REF_2);
        modelGetDeformerTransform = HostHandles.virtual(
                model,
                "getDeformerTransform",
                "(Lcom/live2d/type/CDeformerGuid;)Lcom/live2d/doc/selection/ITransformBetweenLocalAndCanvas;",
                REF_2);
        modelGetParameterSet = HostHandles.virtual(
                model, "getParameterSet", "()Lcom/live2d/cubism/doc/model/param/CParameterSet;", REF_1);

        controllableGetGuid = HostHandles.virtual(
                controllableSource, "getGuid", "()Lcom/live2d/type/CParameterControllableGuid;", REF_1);
        controllableGetId = HostHandles.virtual(
                controllableSource, "getId", "()Lcom/live2d/cubism/doc/model/id/CParameterControllableId;", REF_1);
        controllableGetLocalName =
                HostHandles.virtual(controllableSource, "getLocalName", "()Ljava/lang/String;", STRING_1);
        controllableSetLocalName = HostHandles.virtual(
                controllableSource,
                "setLocalName",
                "(Ljava/lang/String;)V",
                MethodType.methodType(void.class, Object.class, String.class));
        controllableGetParent = HostHandles.virtual(
                controllableSource, "getParent", "()Lcom/live2d/cubism/doc/model/parts/CPartSource;", REF_1);
        controllableGetTargetDeformerGuid = HostHandles.virtual(
                controllableSource, "getTargetDeformerGuid", "()Lcom/live2d/type/CDeformerGuid;", REF_1);
        controllableGetKeyforms = HostHandles.virtual(
                controllableSource,
                "getKeyforms",
                "()Lcom/live2d/type/CArrayList;",
                MethodType.methodType(List.class, Object.class));
        controllableGetDefaultKeyForm = HostHandles.virtual(
                controllableSource, "getDefaultKeyForm", "()Lcom/live2d/cubism/doc/model/ACForm;", REF_1);
        controllableGetKeyFormByGuid = HostHandles.virtual(
                controllableSource,
                "getKeyForm",
                "(Lcom/live2d/type/CFormGuid;)Lcom/live2d/cubism/doc/model/ACForm;",
                REF_2);
        controllableGetKeyformGridSource = HostHandles.virtual(
                controllableSource,
                "getKeyformGridSource",
                "()Lcom/live2d/cubism/doc/model/interpolator/KeyformGridSource;",
                REF_1);
        controllableGetKeyformMorphTargetSet = HostHandles.virtual(
                controllableSource,
                "getKeyformMorphTargetSet",
                "()Lcom/live2d/cubism/doc/model/morphTarget/KeyFormMorphTargetSet;",
                REF_1);
        controllableGetHandler = HostHandles.virtual(
                controllableSource,
                "getHandler",
                "()Lcom/live2d/cubism/doc/model/ACParameterControllableHandler;",
                REF_1);
        controllableDeepCopy = HostHandles.virtual(
                controllableSource,
                "deepCopy",
                "(" + MirrorHostNames.COPY_PARAMETER_DESCRIPTOR
                        + ")Lcom/live2d/cubism/doc/model/ACParameterControllableSource;",
                REF_2);
        formDeepCopy = HostHandles.virtual(
                formBase,
                "deepCopy",
                "(" + MirrorHostNames.COPY_PARAMETER_DESCRIPTOR + ")L" + FORM_BASE_CLASS + ";",
                REF_2);
        morphTargetSetup = HostHandles.virtual(morphTarget, "setup", "(L" + CONTROLLABLE_SOURCE_CLASS + ";)V", VOID_2);
        controllableSetChildrensDirtyFlags =
                HostHandles.virtual(controllableSource, "setChildrensDirtyFlags", "()V", VOID_1);

        drawableSetId =
                HostHandles.virtual(drawableSource, "setId", "(Lcom/live2d/cubism/doc/model/id/CDrawableId;)V", VOID_2);
        deformerSetId =
                HostHandles.virtual(deformerSource, "setId", "(Lcom/live2d/cubism/doc/model/id/CDeformerId;)V", VOID_2);
        deformerSetUpdatedFlag = HostHandles.virtual(deformerSource, "setUpdatedFlag", "()V", VOID_1);

        instanceGetCurrentKeyform =
                HostHandles.virtual(controllable, "getCurrentKeyform", "()Lcom/live2d/cubism/doc/model/ACForm;", REF_1);
        instanceGetCurrentGridKeyform = HostHandles.virtual(
                controllable, "getCurrentGridKeyform", "()Lcom/live2d/cubism/doc/model/ACForm;", REF_1);

        handlerCreateUndoAll = HostHandles.virtual(
                controllableHandler,
                "createUndo_forAllEdit",
                "(Ljava/lang/String;)Lcom/live2d/undo/ACUndoable;",
                MethodType.methodType(Object.class, Object.class, String.class));
        handlerCreateUndoKeyform = HostHandles.virtual(
                controllableHandler,
                "createUndo_forKeyformEdit",
                "(Ljava/lang/String;)Lcom/live2d/undo/ACUndoable;",
                MethodType.methodType(Object.class, Object.class, String.class));
        handlerCreateUndoGrid = HostHandles.virtual(
                controllableHandler,
                "createUndo_forKeyformGridSourceEdit",
                "(Ljava/lang/String;)Lcom/live2d/undo/ACUndoable;",
                MethodType.methodType(Object.class, Object.class, String.class));
        handlerCreateUndoMorph = HostHandles.virtual(
                controllableHandler,
                "createUndo_forKeyformMorphTargetSetEdit",
                "(Ljava/lang/String;)Lcom/live2d/undo/ACUndoable;",
                MethodType.methodType(Object.class, Object.class, String.class));

        artMeshGetPositions = HostHandles.virtual(
                artMeshSourceClass, "getPositions", "()[F", MethodType.methodType(float[].class, Object.class));
        artMeshGetIndices = HostHandles.virtual(
                artMeshSourceClass, "getIndices", "()[I", MethodType.methodType(int[].class, Object.class));
        artMeshSetIndices = HostHandles.virtual(
                artMeshSourceClass,
                "setIndices",
                "([I)V",
                MethodType.methodType(void.class, Object.class, int[].class));
        artMeshFormGetPositions = HostHandles.virtual(
                artMeshForm, "getPositions", "()[F", MethodType.methodType(float[].class, Object.class));
        artMeshFormSetPositions = HostHandles.virtual(
                artMeshForm, "setPositions", "([F)V", MethodType.methodType(void.class, Object.class, float[].class));

        warpGetRow = HostHandles.virtual(warpSourceClass, "getRow", "()I", INT_1);
        warpGetCol = HostHandles.virtual(warpSourceClass, "getCol", "()I", INT_1);
        warpIsQuadTransform = HostHandles.virtual(warpSourceClass, "isQuadTransform", "()Z", BOOL_1);
        warpFormGetPositions = HostHandles.virtual(
                warpForm, "getPositions", "()[F", MethodType.methodType(float[].class, Object.class));
        warpFormSetPositions = HostHandles.virtual(
                warpForm, "setPositions", "([F)V", MethodType.methodType(void.class, Object.class, float[].class));

        rotationGetBaseAngle = HostHandles.virtual(rotationSourceClass, "getBaseAngle", "()F", FLOAT_1);
        rotationSetBaseAngle = HostHandles.virtual(
                rotationSourceClass,
                "setBaseAngle",
                "(F)V",
                MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetOriginX = HostHandles.virtual(rotationForm, "getOriginX", "()F", FLOAT_1);
        rotationFormSetOriginX = HostHandles.virtual(
                rotationForm, "setOriginX", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetOriginY = HostHandles.virtual(rotationForm, "getOriginY", "()F", FLOAT_1);
        rotationFormSetOriginY = HostHandles.virtual(
                rotationForm, "setOriginY", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetAngle = HostHandles.virtual(rotationForm, "getAngle", "()F", FLOAT_1);
        rotationFormSetAngle = HostHandles.virtual(
                rotationForm, "setAngle", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormGetScale = HostHandles.virtual(rotationForm, "getScale", "()F", FLOAT_1);
        rotationFormSetScale = HostHandles.virtual(
                rotationForm, "setScale", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        rotationFormIsReflectX = HostHandles.virtual(rotationForm, "isReflectX", "()Z", BOOL_1);
        rotationFormSetReflectX = HostHandles.virtual(
                rotationForm, "setReflectX", "(Z)V", MethodType.methodType(void.class, Object.class, boolean.class));
        rotationFormIsReflectY = HostHandles.virtual(rotationForm, "isReflectY", "()Z", BOOL_1);
        rotationFormSetReflectY = HostHandles.virtual(
                rotationForm, "setReflectY", "(Z)V", MethodType.methodType(void.class, Object.class, boolean.class));

        formGetGuid = HostHandles.virtual(formBase, "getGuid", "()Lcom/live2d/type/CFormGuid;", REF_1);
        formGetEditVersion = HostHandles.virtual(formBase, "getEditVersion", "()I", INT_1);
        formSetUpdated = HostHandles.virtual(formBase, "setUpdated", "()V", VOID_1);
        drawableFormGetOpacity = HostHandles.virtual(drawableForm, "getOpacity", "()F", FLOAT_1);
        drawableFormSetOpacity = HostHandles.virtual(
                drawableForm, "setOpacity", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        drawableFormGetDrawOrder = HostHandles.virtual(drawableForm, "getDrawOrder", "()I", INT_1);
        drawableFormSetDrawOrder = HostHandles.virtual(
                drawableForm, "setDrawOrder", "(I)V", MethodType.methodType(void.class, Object.class, int.class));
        deformerFormGetOpacity = HostHandles.virtual(deformerForm, "getOpacity", "()F", FLOAT_1);
        deformerFormSetOpacity = HostHandles.virtual(
                deformerForm, "setOpacity", "(F)V", MethodType.methodType(void.class, Object.class, float.class));

        partGetId = HostHandles.virtual(partSource, "getId", "()Lcom/live2d/cubism/doc/model/id/CPartId;", REF_1);
        partGetGuid = HostHandles.virtual(partSource, "getGuid", "()Lcom/live2d/type/CPartGuid;", REF_1);
        partGetHandler = HostHandles.virtual(
                partSource, "getHandler", "()Lcom/live2d/cubism/doc/model/parts/PartHandler;", REF_1);
        partHandlerAddChild = HostHandles.virtual(
                partHandler,
                "addPartChild",
                "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;I)Lcom/live2d/undo/ACUndoable;",
                MethodType.methodType(Object.class, Object.class, Object.class, int.class));

        paramSetGetSources = HostHandles.virtual(
                paramSourceSet, "getSources", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));
        paramSetGetByGuid = HostHandles.virtual(
                paramSourceSet,
                "get",
                "(Lcom/live2d/type/CParameterGuid;)Lcom/live2d/cubism/doc/model/param/CParameterSource;",
                REF_2);
        paramSourceGetId =
                HostHandles.virtual(paramSource, "getId", "()Lcom/live2d/cubism/doc/model/id/CParameterId;", REF_1);
        paramSourceSetId =
                HostHandles.virtual(paramSource, "setId", "(Lcom/live2d/cubism/doc/model/id/CParameterId;)V", VOID_2);
        paramSourceGetGuid = HostHandles.virtual(paramSource, "getGuid", "()Lcom/live2d/type/CParameterGuid;", REF_1);
        paramSourceSetGuid = HostHandles.virtual(paramSource, "setGuid", "(Lcom/live2d/type/CParameterGuid;)V", VOID_2);
        paramSourceGetName = HostHandles.virtual(paramSource, "getName", "()Ljava/lang/String;", STRING_1);
        paramSourceSetName = HostHandles.virtual(
                paramSource,
                "setName",
                "(Ljava/lang/String;)V",
                MethodType.methodType(void.class, Object.class, String.class));
        paramSourceGetMin = HostHandles.virtual(paramSource, "getMinValue", "()F", FLOAT_1);
        paramSourceSetMin = HostHandles.virtual(
                paramSource, "setMinValue", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        paramSourceGetMax = HostHandles.virtual(paramSource, "getMaxValue", "()F", FLOAT_1);
        paramSourceSetMax = HostHandles.virtual(
                paramSource, "setMaxValue", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        paramSourceGetDefault = HostHandles.virtual(paramSource, "getDefaultValue", "()F", FLOAT_1);
        paramSourceSetDefault = HostHandles.virtual(
                paramSource, "setDefaultValue", "(F)V", MethodType.methodType(void.class, Object.class, float.class));
        paramSourceIsRepeat = HostHandles.virtual(paramSource, "isRepeat", "()Z", BOOL_1);
        paramSourceSetRepeat = HostHandles.virtual(
                paramSource, "setRepeat", "(Z)V", MethodType.methodType(void.class, Object.class, boolean.class));
        paramSourceIsMorphTarget = HostHandles.virtual(paramSource, "isMorphTarget", "()Z", BOOL_1);
        paramSourceGetParamType = HostHandles.virtual(
                paramSource, "getParamType", "()Lcom/live2d/cubism/doc/model/param/CParameterSource$Type;", REF_1);
        paramSourceSetParamType = HostHandles.virtual(
                paramSource, "setParamType", "(Lcom/live2d/cubism/doc/model/param/CParameterSource$Type;)V", VOID_2);
        paramSourceGetParentGroup = HostHandles.virtual(
                paramSource, "getParentGroup", "()Lcom/live2d/cubism/doc/model/param/group/CParameterGroup;", REF_1);

        runtimeParamSetGetByGuid = HostHandles.virtual(
                paramSet,
                "get",
                "(Lcom/live2d/type/CParameterGuid;)Lcom/live2d/cubism/doc/model/param/CParameter;",
                REF_2);
        runtimeParamSetGetUpdateVersion = HostHandles.virtual(
                paramSet, MirrorHostNames.PARAM_SET_GET_UPDATE_VERSION_METHOD, GET_INT_DESCRIPTOR, INT_1);
        runtimeParamSetSetUpdateVersion = HostHandles.setter(
                paramSet, MirrorHostNames.PARAM_SET_UPDATE_VERSION_FIELD, INT_DESCRIPTOR, VOID_OBJ_INT);
        runtimeParamGetValue = HostHandles.virtual(param, "getValue", "()F", FLOAT_1);
        runtimeParamSetValue = HostHandles.virtual(
                param, "setValue", "(F)V", MethodType.methodType(void.class, Object.class, float.class));

        gridGetBindings = HostHandles.virtual(
                gridSource,
                "getKeyformBindings",
                "()Ljava/util/List;",
                MethodType.methodType(List.class, Object.class));
        gridGetKeyformsOnGrid = HostHandles.virtual(
                gridSource, "getKeyformsOnGrid", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));
        gridFindBinding = HostHandles.virtual(
                gridSource,
                "findKeyformBinding",
                "(Lcom/live2d/type/CParameterGuid;)Lcom/live2d/cubism/doc/model/interpolator/KeyformBindingSource;",
                REF_2);
        gridFindKeyformByAccessKey = HostHandles.virtual(
                gridSource,
                "findKeyform",
                "(Lcom/live2d/cubism/doc/model/interpolator/KeyformGridAccessKey;)Lcom/live2d/cubism/doc/model/interpolator/KeyformOnGrid;",
                REF_2);
        gridAddKey = HostHandles.virtual(
                gridSource,
                "addKey",
                "(FLcom/live2d/type/CParameterGuid;)V",
                MethodType.methodType(void.class, Object.class, float.class, Object.class));
        gridRemoveKey = HostHandles.virtual(
                gridSource,
                "removeKey",
                "(FLcom/live2d/type/CParameterGuid;)V",
                MethodType.methodType(void.class, Object.class, float.class, Object.class));
        gridRemoveAllKey = HostHandles.virtual(
                gridSource,
                "removeAllKey",
                "(Lcom/live2d/cubism/doc/model/param/CParameterSet;Lcom/live2d/type/CParameterGuid;)V",
                VOID_3);
        gridChangeParameter = HostHandles.virtual(
                gridSource,
                "changeKeyformsOnParameter",
                "(Lcom/live2d/type/CParameterGuid;Lcom/live2d/type/CParameterGuid;)V",
                VOID_3);
        gridRearrangeKeys = HostHandles.virtual(
                gridSource,
                "rearrangeKeyformsOnParameter",
                "(Lcom/live2d/type/CParameterGuid;Ljava/util/List;Ljava/util/List;)V",
                MethodType.methodType(void.class, Object.class, Object.class, List.class, List.class));
        gridReverseKeys = HostHandles.virtual(
                gridSource, "reverseKeyformsOnParameter", "(Lcom/live2d/type/CParameterGuid;)V", VOID_2);
        gridSetDirtyFlag = HostHandles.virtual(
                gridSource, "setDirtyFlag", "(Z)V", MethodType.methodType(void.class, Object.class, boolean.class));

        keyformOnGridGetAccessKey = HostHandles.virtual(
                keyformOnGrid,
                MirrorHostNames.KEYFORM_ON_GRID_ACCESS_KEY_METHOD,
                "()Lcom/live2d/cubism/doc/model/interpolator/KeyformGridAccessKey;",
                REF_1);
        keyformOnGridGetFormGuid = HostHandles.virtual(
                keyformOnGrid,
                MirrorHostNames.KEYFORM_ON_GRID_FORM_GUID_METHOD,
                "()Lcom/live2d/type/CFormGuid;",
                REF_1);
        accessKeyGetList = HostHandles.virtual(
                gridAccessKey,
                MirrorHostNames.GRID_ACCESS_KEY_LIST_METHOD,
                "()Ljava/util/List;",
                MethodType.methodType(List.class, Object.class));
        keyOnParamGetParamGuid =
                HostHandles.virtual(keyOnParam, "getParameterGuid", "()Lcom/live2d/type/CParameterGuid;", REF_1);
        keyOnParamGetValue = HostHandles.virtual(keyOnParam, "getValue", "()F", FLOAT_1);
        bindingGetParamGuid =
                HostHandles.virtual(bindingSource, "getParameterGuid", "()Lcom/live2d/type/CParameterGuid;", REF_1);
        bindingGetKeys = HostHandles.virtual(
                bindingSource, "getKeys", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));

        morphSetGetTargets = HostHandles.virtual(
                morphSet, "getMorphTargets", "()Ljava/util/List;", MethodType.methodType(List.class, Object.class));
        morphSetReplaceParameter = HostHandles.virtual(
                morphSet,
                "replaceParameter",
                "(Lcom/live2d/type/CParameterGuid;Lcom/live2d/type/CParameterGuid;)V",
                VOID_3);
        morphSetFindKeyform = HostHandles.virtual(
                morphSet,
                "findKeyform",
                "(Lcom/live2d/type/CParameterGuid;F)Lcom/live2d/cubism/doc/model/ACForm;",
                MethodType.methodType(Object.class, Object.class, Object.class, float.class));
        morphSetAdd = HostHandles.virtual(
                morphSet, "add", "(Lcom/live2d/cubism/doc/model/morphTarget/KeyFormMorphTarget;)V", VOID_2);
        morphSetRemove = HostHandles.virtual(
                morphSet, "remove", "(Lcom/live2d/cubism/doc/model/morphTarget/KeyFormMorphTarget;)V", VOID_2);
        morphTargetGetParamGuid =
                HostHandles.virtual(morphTarget, "getParameterGuid", "()Lcom/live2d/type/CParameterGuid;", REF_1);
        morphTargetGetKeyValue = HostHandles.virtual(
                morphTarget, "getKeyValue", "()Ljava/lang/Float;", MethodType.methodType(Float.class, Object.class));
        morphTargetGetKeyform =
                HostHandles.virtual(morphTarget, "getKeyform", "()Lcom/live2d/cubism/doc/model/ACForm;", REF_1);
        morphTargetSetParamAndKey = HostHandles.virtual(
                morphTarget,
                "setParameterAndKeyValue",
                "(Lcom/live2d/type/CParameterGuid;Ljava/lang/Float;)V",
                MethodType.methodType(void.class, Object.class, Object.class, Float.class));

        transformLocalToCanvas = HostHandles.virtual(
                transform,
                "transformLocalToCanvas",
                "(Lcom/live2d/graphics3d/type/GVector2;Lcom/live2d/graphics3d/type/GVector2;I)Lcom/live2d/graphics3d/type/GVector2;",
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class, int.class));
        transformCanvasToLocal = HostHandles.virtual(
                transform,
                "transformCanvasToLocal",
                "(Lcom/live2d/graphics3d/type/GVector2;Lcom/live2d/graphics3d/type/GVector2;I)Lcom/live2d/graphics3d/type/GVector2;",
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class, int.class));
        vectorGetX = HostHandles.virtual(gVector2, "getX", "()F", FLOAT_1);
        vectorGetY = HostHandles.virtual(gVector2, "getY", "()F", FLOAT_1);
        vectorCtor = ReflectAccess.publicConstructor(gVector2, float.class, float.class);

        guidGetUuidString = HostHandles.virtual(guid, "getUuidString", "()Ljava/lang/String;", STRING_1);
        idGetIdString = HostHandles.virtual(idBase, "getIdString", "()Ljava/lang/String;", STRING_1);
        drawableIdCtor = ReflectAccess.publicConstructor(drawableId, String.class);
        deformerIdCtor = ReflectAccess.publicConstructor(deformerId, String.class);
        paramIdCtor = ReflectAccess.publicConstructor(paramId, String.class);
        paramGuidCtor = ReflectAccess.publicConstructor(paramGuid, UUID.class);
        paramSourceCtor = ReflectAccess.publicConstructor(paramSource);
        morphTargetCtor = ReflectAccess.publicConstructor(morphTarget, formBase, paramGuid, float.class);
        copyParamCtor = ReflectAccess.publicConstructor(copyParam, copyMode, boolean.class);
        duplicateCopyMode = ReflectAccess.publicField(copyMode, MirrorHostNames.COPY_MODE_DEFAULT_FIELD)
                .get(null);
        copyParamDoCopy = HostHandles.virtual(
                copyParam,
                MirrorHostNames.COPY_PARAM_DO_COPY_METHOD,
                "(Lkotlin/jvm/functions/Function0;)Ljava/lang/Object;",
                REF_2);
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
            final Object copyParam = copyParamCtor.newInstance(duplicateCopyMode, Boolean.FALSE);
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
                final Object inVec = vectorCtor.newInstance(localXy[i], localXy[i + 1]);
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
                final Object inVec = vectorCtor.newInstance(canvasXy[i], canvasXy[i + 1]);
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
