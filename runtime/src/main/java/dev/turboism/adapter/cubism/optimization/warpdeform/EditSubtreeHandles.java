package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ModelUpdateTargetTable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Resolved {@link MethodHandle} and host type registry for edit-mode subtree updates and overlay elision.
 *
 * <p>Resolves version-specific updater and context descriptors against {@link ModelUpdateTargetTable}
 * and fails closed with {@link ReflectiveOperationException} if any required contract is absent.</p>
 */
final class EditSubtreeHandles {

    static final String CMODEL_OWNER = "com/live2d/cubism/doc/model/CModel";
    private static final String CMODEL_SOURCE_OWNER = "com/live2d/cubism/doc/model/CModelSource";
    static final String CPARAM_SET_OWNER = "com/live2d/cubism/doc/model/param/CParameterSet";
    static final String CPARAM_OWNER = "com/live2d/cubism/doc/model/param/CParameter";
    static final String CPARAM_SRC_OWNER = "com/live2d/cubism/doc/model/param/CParameterSource";
    static final String CPARAM_GUID_OWNER = "com/live2d/type/CParameterGuid";
    private static final String CE_VIEW_OWNER = "com/live2d/cubism/view/context/CEViewContext";
    private static final String CE_MODELING_VIEW_OWNER = "com/live2d/cubism/view/context/CEViewContext_ModelingView";
    private static final String CE_FORM_ANIM_VIEW_OWNER =
            "com/live2d/cubism/view/context/CEViewContext_FormAnimationView";
    private static final String COMPLETE_PACK_OWNER = "com/live2d/cubism/pack/CECompletePack";
    private static final String PANEL_WRAPPER_OWNER = "com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper";
    private static final String CMODELING_DOC_OWNER = "com/live2d/cubism/doc/modeling/CModelingDocument";
    private static final String AC_EDIT_MODE_OWNER = "com/live2d/cubism/doc/ACEditMode";
    private static final String EDIT_MODE_MAIN_OWNER = "com/live2d/cubism/doc/modeling/CModelingEditMode_Main";
    private static final String SELECTOR_MAIN_OWNER = "com/live2d/cubism/doc/modeling/CModelingSelector_Main";
    private static final String GUID_SELECTOR_OWNER = "com/live2d/cubism/doc/selection/ACGuidSelector";
    static final String AC_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformer";
    static final String AC_DEFORMER_SOURCE_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerSource";
    static final String AC_DEFORMER_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerForm";
    static final String AC_CONTROLLABLE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllable";
    static final String AC_CONTROLLABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    static final String AC_FORM_OWNER = "com/live2d/cubism/doc/model/ACForm";
    static final String ROT_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformer";
    private static final String ROT_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerForm";
    private static final String ROT_SOURCE_OWNER =
            "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerSource";
    private static final String ART_MESH_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMesh";
    private static final String ART_MESH_FORM_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm";
    private static final String ART_MESH_SOURCE_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    private static final String ART_MESH_SELECTION_OWNER =
            "com/live2d/cubism/doc/model/drawable/artMesh/ArtMeshSelection";
    private static final String SELECTION_DRAW_MESH_OWNER =
            "com/live2d/cubism/doc/model/drawable/artMesh/DrawEntity_ArtMesh_Selection";
    private static final String AC_DRAWABLE_OWNER = "com/live2d/cubism/doc/model/drawable/ACDrawable";
    private static final String ART_PATH_OWNER = "com/live2d/cubism/doc/model/drawable/artPath/CArtPath";
    static final String CPART_OWNER = "com/live2d/cubism/doc/model/parts/CPart";
    static final String CPART_SOURCE_OWNER = "com/live2d/cubism/doc/model/parts/CPartSource";
    static final String CPART_GUID_OWNER = "com/live2d/type/CPartGuid";
    private static final String CALIAS_OWNER = "com/live2d/cubism/doc/model/alias/CAlias";
    static final String GLUE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlue";
    static final String GLUE_SOURCE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueSource";
    static final String GLUE_FORM_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueForm";
    static final String AC_AFFECTER_OWNER = "com/live2d/cubism/doc/model/affecter/ACAffecter";
    static final String DEFORMER_GUID_OWNER = "com/live2d/type/CDeformerGuid";
    static final String DRAWABLE_GUID_OWNER = "com/live2d/type/CDrawableGuid";
    static final String COORD_TYPE_OWNER = "com/live2d/doc/CoordType";
    static final String CFLOAT_COLOR_OWNER = "com/live2d/type/CFloatColor";
    private static final String CCOLOR_OWNER = WarpDeformEditTarget.CCOLOR_OWNER;
    static final String KEYFORM_GRID_SOURCE_OWNER = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";
    static final String MORPH_SET_OWNER = "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTargetSet";
    static final String EXT_MORPH_SET_OWNER =
            "com/live2d/cubism/doc/model/morphTarget/extendedInterpolation/ExtendedKeyFormMorphTargetSet";
    private static final String I_MORPH_SET_OWNER = "com/live2d/cubism/doc/model/morphTarget/IKeyFormMorphTargetSet";
    private static final String I_MORPH_ITEM_OWNER = "com/live2d/cubism/doc/model/morphTarget/IKeyFormMorphTarget";
    private static final String KEYFORM_MORPH_OWNER = "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTarget";
    private static final String MORPH_UTILS_OWNER = "com/live2d/cubism/doc/model/morphTarget/MorphTargetUtils";
    private static final String MORPH_CONSTRAINT_SET_OWNER =
            "com/live2d/cubism/doc/model/morphTarget/MorphTargetBlendWeightConstraintSet";
    static final String ICOPYABLE_OWNER = "com/live2d/core/ICopyable";
    static final String IBLENDABLE_OWNER = "com/live2d/core/IBlendable";
    private static final String CPOINT_OWNER = "com/live2d/type/CPoint";
    private static final String CAMERA_WRAPPER_OWNER = "com/live2d/graphics3d/sceneGraph/GCameraManager$GCameraWrapper";
    private static final String SCENE_GRAPH_OWNER = "com/live2d/graphics3d/sceneGraph/GSceneGraph";
    private static final String CAMERA_MGR_OWNER = "com/live2d/cubism/view/context/CECameraManager";
    private static final String APP_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting";
    private static final String DRAW_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$DrawSetting";
    private static final String GUI_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$GuiSetting";
    private static final String WARNING_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$Warning";
    private static final String CANVAS_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$CanvasSetting";
    private static final String ARTMESH_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$ArtMesh";
    private static final String DEFORMER_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$Deformer";
    private static final String ROT_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$RotationDeformer";
    private static final String ROT_MODE_OWNER = "com/live2d/cubism/setting/AppSetting$RotationDeformer$Mode";
    private static final String DEV_SETTING_OWNER = "com/live2d/cubism/setting/AppSetting$DeveloperSetting";
    private static final String ROT_DRAW_NORMAL_OWNER =
            "com/live2d/cubism/doc/model/deformer/rotation/RotationDeformer_DrawNormal";
    private static final String ROT_DRAW_BONE_OWNER =
            "com/live2d/cubism/doc/model/deformer/rotation/RotationDeformer_DrawBone";
    private static final String GUID_OWNER = "com/live2d/type/Guid";
    private static final String AC_GUID_SELECTION_OWNER = "com/live2d/cubism/doc/selection/ACGuidSelection";
    private static final String IMMEDIATE_DRAWER_OWNER = OptimizationDeformHostNames.IMMEDIATE_DRAWER_OWNER;
    private static final String IMMEDIATE_POOL_OWNER = OptimizationDeformHostNames.IMMEDIATE_POOL_OWNER;
    private static final String IMMEDIATE_DRAWER_ITEM_OWNER = OptimizationDeformHostNames.IMMEDIATE_DRAWER_ITEM_OWNER;

    private static final String GET_RENDER_SYSTEM_METHOD = "getRenderSystem";
    private static final String RENDER_SYSTEM_IMMEDIATE_METHOD =
            OptimizationDeformHostNames.RENDER_SYSTEM_IMMEDIATE_METHOD;
    private static final String IMMEDIATE_POOLS_FIELD = OptimizationDeformHostNames.IMMEDIATE_POOLS_FIELD;
    private static final String IMMEDIATE_POOL_ACTIVE_MAP_FIELD =
            OptimizationDeformHostNames.IMMEDIATE_POOL_ACTIVE_MAP_FIELD;
    private static final String IMMEDIATE_ITEM_ENTITY_METHOD = OptimizationDeformHostNames.IMMEDIATE_ITEM_ENTITY_METHOD;
    private static final String GET_LINE_RENDERER_METHOD = "getLineRenderer";
    private static final String GET_LINE_POINT_COUNT_METHOD = "getLinePointCount";
    private static final String GET_POINT_RENDERER_METHOD = "getPointRenderer";
    private static final String GET_POINT_COUNT_METHOD = "getPointCount";
    private static final String GET_MESH_CONTAINER_METHOD = "getMeshContainer";
    private static final String GET_INDEX_COUNT_METHOD = "getIndexCount";

    private static final String SINGLETON_FIELD = OptimizationDeformHostNames.SINGLETON_FIELD2;
    private static final String INSTANCE_FIELD = "INSTANCE";
    private static final String COMPANION_FIELD = "Companion";
    private static final MethodType SINGLETON_GETTER = MethodType.methodType(Object.class);

    final Class<?> modelingDocClass;
    final Class<?> modelingViewClass;
    final Class<?> editModeClass;
    final Class<?> editModeMainClass;
    final Class<?> warpDeformerClass;
    final Class<?> rotDeformerClass;
    final Class<?> artMeshClass;
    final Class<?> formAnimViewClass;
    final Class<?> deformerGuidClass;
    final Class<?> drawableGuidClass;
    final Class<?> glueClass;
    final Class<?> actionPackClass;
    final Class<?> warpDrawClass;
    final Class<?> rotDrawNormalClass;
    final Class<?> rotDrawBoneClass;
    final Class<?> conflictPolyInterface;
    final boolean conflictPolygonFlag;
    final boolean legacyOverlayModel;

    final LazyValue updaterInstance;
    final LazyValue emptyDeformerGuid;
    final LazyValue canvasCoordType;
    private final MethodHandle getAppSetting;
    final LazyValue warpOInstance;
    private final MethodHandle getFormAnimation;
    final LazyValue morphTargetInstance;
    final LazyValue morphTargetUtilsInstance;
    final LazyValue keyFormMorphCompanion;
    final LazyValue morphConstraintEvalInstance;
    final LazyValue copyInfoDefault;
    final LazyValue utilBInstance;
    private final HostHandles.HostField appArtMeshField;
    final HostHandles.HostField rotModeBoneField;
    final HostHandles.HostField rotModeAutoField;

    final MethodHandle updaterUpdateAffectersSubset;
    final MethodHandle updaterOptimizeUpdateParam;
    final MethodHandle updCtxGetSubDivision;
    final MethodHandle updCtxGetSubParam;
    final MethodHandle updCtxGetBoolA;
    final MethodHandle updCtxGetBoolF;
    final MethodHandle updCtxGetGlueIntensity;
    final MethodHandle updCtxGetSelection;

    final MethodHandle modelGetAllDeformers;
    final MethodHandle modelGetAllArtMeshes;
    final MethodHandle modelGetAllParts;
    final MethodHandle modelGetAllAliases;
    final MethodHandle modelGetAllArtPaths;
    final MethodHandle modelGetAllAffecters;
    final MethodHandle modelGetAllDrawables;
    final MethodHandle modelGetParameterSet;
    final MethodHandle modelGetSource;
    final MethodHandle modelGetDeformer;
    final MethodHandle modelGetDrawable;
    final MethodHandle modelGetOpacity;
    final MethodHandle modelGetBaseColor;
    final MethodHandle modelGetRenderType;
    final MethodHandle modelGetZOffset;
    final MethodHandle modelGetSubDivisionEnabled;
    final MethodHandle modelGetSyncPartVis;
    final MethodHandle modelGetLastUpdatedTime;
    final MethodHandle modelSetLastUpdatedTime;
    final MethodHandle modelSourceIsEditing;

    final MethodHandle paramSetGetUpdateVersion;
    final MethodHandle paramSetGetParameters;
    final MethodHandle paramGetValue;
    final MethodHandle paramGetGuid;
    final MethodHandle paramGetSource;
    final MethodHandle paramSourceGetGuid;
    final MethodHandle paramSourceGetMaxValue;

    final MethodHandle viewGetDoc;
    final MethodHandle viewGetEditMode;
    final MethodHandle completePackGetCurrentViewContext;
    final MethodHandle completePackGetMainViewPanel;
    final MethodHandle glPanelGetWidth;
    final MethodHandle glPanelGetHeight;
    final MethodHandle overlayViewGetModelingView;
    final MethodHandle overlayViewGetCompletePack;
    final MethodHandle overlayViewGetModel;
    final MethodHandle modelingViewGetSceneGraph;
    final MethodHandle modelingViewIsDeformerVisible;
    final MethodHandle modelingViewIsDrawableLocked;
    final MethodHandle modelingViewIsDrawableEditable;
    final MethodHandle modelingViewIsBoundingBoxVisible;
    final MethodHandle modelingViewIsGridVisible;
    final MethodHandle modelingViewIsControllerVisible;
    final MethodHandle modelingViewGetDevelopSetting;
    final MethodHandle developSettingGetC;
    final MethodHandle modelingViewGetAppearanceSetting;
    final MethodHandle appearanceSettingGetA;
    final MethodHandle appearanceSettingGetD;
    final MethodHandle modelingViewGetOptionOrNull;
    final MethodHandle modelingViewGetCameraManager;
    final MethodHandle modelingViewGetLastActionPack;
    final MethodHandle cameraGetScale;
    final MethodHandle cameraGetWrapper;
    final MethodHandle cameraWrapperGetLookAt;
    final MethodHandle vec3GetX;
    final MethodHandle vec3GetY;
    final MethodHandle vec3GetZ;
    final MethodHandle utilBGetMousePos;
    final MethodHandle pointGetX;
    final MethodHandle pointGetY;
    final MethodHandle editModeIsEditing;
    final MethodHandle editModeMainGetSelector;
    final MethodHandle selectorGetSelectedObjects;
    final MethodHandle selectorGetSelectedCount;
    final MethodHandle selectorGetHoveringObject;
    final MethodHandle selectionGetGuid;
    final MethodHandle selectorIsSelected;
    final MethodHandle controllableGetSource;
    final MethodHandle controllableSourceGetTargetGuid;
    final MethodHandle controllableSourceGetParent;
    final MethodHandle controllableSourceGetParentGuid;

    final MethodHandle appSettingGetDraw;
    final MethodHandle drawSettingGetOptimizeArtMesh;
    final MethodHandle appSettingGetGui;
    final MethodHandle guiSettingGetWarning;
    final MethodHandle warningIsVisibleMask;
    final MethodHandle warningIsBlendMode;
    final MethodHandle appSettingGetCanvas;
    final MethodHandle canvasSettingGetHideSelected;
    final MethodHandle appSettingGetDeformer;
    final MethodHandle deformerSettingGetRotDeformer;
    final MethodHandle rotSettingGetMode;
    final MethodHandle appSettingGetDev;
    final MethodHandle devSettingGetShowChildUnderWarp;
    final MethodHandle devSettingGetHighLightDeformerChild;
    final MethodHandle warpOIsCtrlChildMode;
    final MethodHandle formAnimIsActive;
    final MethodHandle morphTargetApply;
    final MethodHandle morphTargetUseExtended;
    final MethodHandle morphTargetResolveBaseForm;
    final MethodHandle morphTargetSetGetList;
    final MethodHandle morphTargetSetGetConstraintSet;
    final MethodHandle morphTargetConstraintGetByParam;
    final MethodHandle morphItemGetParameterGuid;
    final MethodHandle morphItemGetKeyValue;
    final MethodHandle morphItemGetKeyform;
    final MethodHandle morphConstraintEval;

    final MethodHandle controllableGetPreDeformForm;
    final MethodHandle controllableGetPreClampMorphedForm;
    final MethodHandle controllableSetPreClampMorphedForm;

    final MethodHandle deformerGetGuid;
    final MethodHandle deformerGetTargetGuid;
    final MethodHandle deformerGetSource;
    final MethodHandle deformerGetDirtyDeformedForm;
    final MethodHandle deformerSetDirtyDeformedForm;
    final MethodHandle deformerGetInterpolatedForm;
    final MethodHandle deformerGetDeformedForm;
    final MethodHandle deformerGetAffectedForm;
    final MethodHandle deformerGetCalculatedForm;
    final MethodHandle deformerGetAnimatedForm;
    final MethodHandle deformerGetLocalAnimatedForm;
    final MethodHandle deformerGetCopiedUpdateVersion;
    final MethodHandle deformerIsParamOutsideHierarchy;
    final MethodHandle deformerSetParamOutsideAnyParents;
    final MethodHandle deformerGetCalcTotalScale;
    final MethodHandle deformerSetCalcTotalScale;
    final MethodHandle deformerGetCalcTotalOpacity;
    final MethodHandle deformerSetCalcTotalOpacity;
    final MethodHandle deformerGetCalcTotalMultiplyColor;
    final MethodHandle deformerGetCalcTotalScreenColor;
    final MethodHandle deformerGetCreateTransform;
    final MethodHandle deformerTransformTestImpl;
    final MethodHandle deformerGetChildren;
    final MethodHandle warpDeformerSetDeformedForm;
    final MethodHandle rotDeformerSetDeformedForm;

    final MethodHandle sourceGetUpdateVersion;
    final MethodHandle sourceReinitInstance;
    final MethodHandle sourceGetKeyforms;
    final MethodHandle sourceGetDefaultKeyForm;
    final MethodHandle sourceGetExtKeyformGrid;
    final MethodHandle sourceGetKeyformGrid;
    final MethodHandle sourceGetCoordType;
    final MethodHandle sourceGetMorphTargets;
    final MethodHandle sourceGetMorphSet;
    final MethodHandle sourceGetExtMorphSet;
    final MethodHandle sourceIsVisibleHierarchy;

    final MethodHandle rotSourceGetUseBoneUi;

    final MethodHandle formGetEditVersion;
    final MethodHandle formGetSource;
    final MethodHandle formIsParameterOutside;
    final MethodHandle formZero;
    final MethodHandle formBlend;
    final MethodHandle formPostBlend;
    final MethodHandle formDeepCopy;
    final MethodHandle formReinit;
    final MethodHandle deformerFormInterpolate;
    final MethodHandle deformerFormGetCoordType;
    final MethodHandle deformerFormSetCoordType;
    final MethodHandle deformerFormGetOpacity;
    final MethodHandle deformerFormSetOpacity;
    final MethodHandle deformerFormGetMultiplyColor;
    final MethodHandle deformerFormGetScreenColor;
    final MethodHandle warpFormGetPositions;
    final MethodHandle warpFormSetPositions;
    final MethodHandle rotFormGetOriginX;
    final MethodHandle rotFormGetOriginY;
    final MethodHandle rotFormGetAngle;
    final MethodHandle rotFormGetScale;
    final MethodHandle rotFormSetOriginX;
    final MethodHandle rotFormSetOriginY;
    final MethodHandle rotFormSetAngle;
    final MethodHandle rotFormSetScale;
    final MethodHandle rotFormIsReflectX;
    final MethodHandle rotFormIsReflectY;
    final MethodHandle rotFormSetReflectX;
    final MethodHandle rotFormSetReflectY;

    final MethodHandle floatColorGetR;
    final MethodHandle floatColorGetG;
    final MethodHandle floatColorGetB;
    final MethodHandle floatColorGetA;
    final MethodHandle floatColorSetR;
    final MethodHandle floatColorSetG;
    final MethodHandle floatColorSetB;
    final MethodHandle floatColorSetA;
    final MethodHandle floatColorClamp;
    final MethodHandle colorGetRed;
    final MethodHandle colorGetGreen;
    final MethodHandle colorGetBlue;
    final MethodHandle colorGetAlpha;

    final MethodHandle meshIsInvisible;
    final MethodHandle meshGetGuid;
    final MethodHandle meshGetTargetGuid;
    final MethodHandle meshGetSource;
    final MethodHandle meshGetInterpolatedForm;
    final MethodHandle meshGetDeformedForm;
    final MethodHandle meshSetDeformedForm;
    final MethodHandle meshGetAffectedForm;
    final MethodHandle meshSetAffectedForm;
    final MethodHandle meshGetCalculatedForm;
    final MethodHandle meshGetAnimatedForm;
    final MethodHandle meshGetLocalAnimatedForm;
    final MethodHandle meshGetCopiedMeshVersion;
    final MethodHandle meshSetParamOutsideAnyParents;
    final MethodHandle meshGetDrawOrder;
    final MethodHandle meshGetContainer;
    final MethodHandle meshContainerGetMesh;
    final MethodHandle meshBaseGetPositions;
    final MethodHandle meshSourceGetMeshVersion;
    final MethodHandle meshSourceIsVisibleHierarchy;
    final MethodHandle meshSourceIsVisible;
    final MethodHandle meshFormGetPositions;
    final MethodHandle meshFormTransform;
    final MethodHandle meshFormIsCompatible;
    final MethodHandle meshFormSetCoordType;
    final MethodHandle meshFormGetOpacity;
    final MethodHandle meshFormGetMultiplyColor;
    final MethodHandle meshFormGetScreenColor;

    final MethodHandle artPathGetTargetGuid;
    final MethodHandle partGetSource;
    final MethodHandle partSourceIsVisible;
    final MethodHandle partSourceIsVisibleHierarchy;
    final MethodHandle partGetInterpolatedForm;
    final MethodHandle partGetDrawOrder;

    final MethodHandle glueGetSource;
    final MethodHandle glueGetInterpolatedForm;
    final MethodHandle glueGetCachedEditVersion;
    final MethodHandle glueSourceGetEditVersion;
    final MethodHandle glueSourceGetWeights;
    final MethodHandle glueSourceGetBindVertexUids;
    final MethodHandle glueSourceGetMeshAGuid;
    final MethodHandle glueSourceGetMeshBGuid;
    final MethodHandle glueFormGetIntensity;

    final MethodHandle conflictGetCount;
    final MethodHandle actionPackGetEditMode;
    final MethodHandle actionPackGetSelected;
    final MethodHandle actionPackGetQ;
    final MethodHandle actionPackGetS;
    final MethodHandle actionPackGetU;
    final MethodHandle actionPackGetF;
    final MethodHandle actionPackGetG;
    final MethodHandle actionPackGetW;
    final MethodHandle actionPackGetXSet;
    final MethodHandle actionPackGetK;
    final MethodHandle actionPackGetD;
    final MethodHandle actionPackGetLList;
    final MethodHandle actionPackGetAm;
    final MethodHandle actionPackGetL;
    final MethodHandle actionPackGetM;
    final MethodHandle actionPackGetP;
    final MethodHandle actionPackGetDeformers;
    final Class<?> kotlinLazyClass;
    final MethodHandle lazyIsInitialized;
    final HostHandles.HostField actionPackLazyEField;
    final HostHandles.HostField actionPackLazyGField;
    final HostHandles.HostField actionPackLazyIField;
    final HostHandles.HostField actionPackLazyQField;
    final HostHandles.HostField actionPackLazyAField;
    final HostHandles.HostField actionPackLazyBField;
    final boolean actionPackQIsAbstract;
    final MethodHandle jViewGetModelingView;
    final MethodHandle entitySetEnabled;
    final MethodHandle entityGetEnabled;
    final MethodHandle entityGetParent;
    final MethodHandle sceneGraphSetVolatile;
    final HostHandles.HostField sceneGraphWillRenderField;
    final MethodHandle modelingViewGetRenderSystem;
    final MethodHandle renderSystemGetImmediateDrawer;
    final HostHandles.HostField immediateDrawerPoolsField;
    final HostHandles.HostField immediatePoolActiveMapField;
    final MethodHandle immediateItemGetEntity;
    final Class<?> simpleLinesEntityClass;
    final Class<?> simplePointsEntityClass;
    final Class<?> simpleMeshEntityClass;
    final MethodHandle simpleLinesGetLineRenderer;
    final MethodHandle lineRendererGetLinePointCount;
    final MethodHandle simplePointsGetPointRenderer;
    final MethodHandle pointRendererGetPointCount;
    final MethodHandle simpleMeshGetContainer;
    final MethodHandle meshBaseGetIndexCount;
    final MethodHandle artMeshSelectionDrawGetMesh;
    final MethodHandle meshSourceGetSelection;
    final MethodHandle artMeshSettingGetShowPoint;
    final MethodHandle canvasSettingGetShowPopupHovering;
    final MethodHandle warpDrawUpdate;
    final MethodHandle rotNormalDrawUpdate;
    final MethodHandle rotBoneDrawUpdate;
    final Class<?> artMeshSelectionClass;
    final EditSubtreeCompiledAccessors.HostOps acc;

    private record UpdaterMatch(
            ModelUpdateTargetTable.Row row,
            Class<?> updaterClass,
            Class<?> updateContextClass,
            Class<?> contextParamClass) {}

    private EditSubtreeHandles(final ClassLoader loader, final UpdaterMatch updater)
            throws ReflectiveOperationException {
        final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
        final MethodType floatArrUnary = MethodType.methodType(float[].class, Object.class);
        final MethodType voidUnary = MethodType.methodType(void.class, Object.class);
        final MethodType setBool = MethodType.methodType(void.class, Object.class, boolean.class);
        final MethodType setFloat = MethodType.methodType(void.class, Object.class, float.class);
        final MethodType setObj = MethodType.methodType(void.class, Object.class, Object.class);

        final String version = updater.row().version();
        final String actionPackOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.ACTION_PACK_OWNER_VALUE);
        final String actionPackBaseOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.ACTION_PACK_BASE_OWNER_VALUE);
        final String deformerGuidCompanionOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.DEFORMER_GUID_COMPANION_OWNER_VALUE);
        final String coordTypeCompanionOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.COORD_TYPE_COMPANION_OWNER_VALUE);
        final String keyformMorphCompanionOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.KEYFORM_MORPH_COMPANION_OWNER_VALUE);
        final String copyInfoOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.COPY_INFO_OWNER_VALUE);
        final String copyModeOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.COPY_MODE_OWNER_VALUE);
        final String utilBOwner = WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.UTIL_B_OWNER_VALUE);
        final String transformInterfaceOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.TRANSFORM_INTERFACE_OWNER_VALUE);
        final String warpOOwner = WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.WARP_O_OWNER_VALUE);
        final String formAnimTOwner =
                WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.FORM_ANIM_T_OWNER_VALUE);
        final String conflictPolyOwner = TargetClassTable.values(WarpDeformEditTarget.TARGET_TABLE, version)
                .get(WarpDeformEditTarget.CONFLICT_POLY_OWNER_VALUE);

        final Class<?> modelClass = HostHandles.load(loader, CMODEL_OWNER);
        final Class<?> modelSourceClass = HostHandles.load(loader, CMODEL_SOURCE_OWNER);
        final Class<?> paramSetClass = HostHandles.load(loader, CPARAM_SET_OWNER);
        final Class<?> paramClass = HostHandles.load(loader, CPARAM_OWNER);
        final Class<?> paramSrcClass = HostHandles.load(loader, CPARAM_SRC_OWNER);
        final Class<?> viewClass = HostHandles.load(loader, CE_VIEW_OWNER);
        modelingViewClass = HostHandles.load(loader, CE_MODELING_VIEW_OWNER);
        formAnimViewClass = tryOptionalLoad(loader, CE_FORM_ANIM_VIEW_OWNER);
        final Class<?> completePackClass = HostHandles.load(loader, COMPLETE_PACK_OWNER);
        final Class<?> panelWrapperClass = tryOptionalLoad(loader, PANEL_WRAPPER_OWNER);
        modelingDocClass = HostHandles.load(loader, CMODELING_DOC_OWNER);
        editModeClass = HostHandles.load(loader, AC_EDIT_MODE_OWNER);
        editModeMainClass = HostHandles.load(loader, EDIT_MODE_MAIN_OWNER);
        final Class<?> selectorMainClass = HostHandles.load(loader, SELECTOR_MAIN_OWNER);
        final Class<?> guidSelectorClass = HostHandles.load(loader, GUID_SELECTOR_OWNER);
        final Class<?> guidSelectionClass = HostHandles.load(loader, AC_GUID_SELECTION_OWNER);
        deformerGuidClass = HostHandles.load(loader, DEFORMER_GUID_OWNER);
        drawableGuidClass = HostHandles.load(loader, DRAWABLE_GUID_OWNER);
        actionPackClass = HostHandles.load(loader, actionPackOwner);
        final Class<?> actionPackBaseClass = HostHandles.load(loader, actionPackBaseOwner);
        final Class<?> acDeformerClass = HostHandles.load(loader, AC_DEFORMER_OWNER);
        final Class<?> acDeformerSourceClass = HostHandles.load(loader, AC_DEFORMER_SOURCE_OWNER);
        final Class<?> acDeformerFormClass = HostHandles.load(loader, AC_DEFORMER_FORM_OWNER);
        final Class<?> acControllableClass = HostHandles.load(loader, AC_CONTROLLABLE_OWNER);
        final Class<?> acControllableSourceClass = HostHandles.load(loader, AC_CONTROLLABLE_SOURCE_OWNER);
        final Class<?> acFormClass = HostHandles.load(loader, AC_FORM_OWNER);
        warpDeformerClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_DEFORMER_OWNER);
        final Class<?> warpFormClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_FORM_OWNER);
        rotDeformerClass = HostHandles.load(loader, ROT_DEFORMER_OWNER);
        final Class<?> rotFormClass = HostHandles.load(loader, ROT_FORM_OWNER);
        final Class<?> rotSourceClass = HostHandles.load(loader, ROT_SOURCE_OWNER);
        artMeshClass = HostHandles.load(loader, ART_MESH_OWNER);
        final Class<?> artMeshFormClass = HostHandles.load(loader, ART_MESH_FORM_OWNER);
        final Class<?> artMeshSourceClass = HostHandles.load(loader, ART_MESH_SOURCE_OWNER);
        final Class<?> acDrawableClass = HostHandles.load(loader, AC_DRAWABLE_OWNER);
        final Class<?> artPathClass = HostHandles.load(loader, ART_PATH_OWNER);
        final Class<?> partClass = HostHandles.load(loader, CPART_OWNER);
        final Class<?> partSourceClass = HostHandles.load(loader, CPART_SOURCE_OWNER);
        glueClass = HostHandles.load(loader, GLUE_OWNER);
        final Class<?> glueSourceClass = HostHandles.load(loader, GLUE_SOURCE_OWNER);
        final Class<?> glueFormClass = HostHandles.load(loader, GLUE_FORM_OWNER);
        final Class<?> deformerGuidCompanionClass = HostHandles.load(loader, deformerGuidCompanionOwner);
        final Class<?> coordTypeCompanionClass = HostHandles.load(loader, coordTypeCompanionOwner);
        final Class<?> floatColorClass = HostHandles.load(loader, CFLOAT_COLOR_OWNER);
        final Class<?> colorClass = HostHandles.load(loader, CCOLOR_OWNER);
        final Class<?> sceneGraphClass = HostHandles.load(loader, SCENE_GRAPH_OWNER);
        final Class<?> entityClass = HostHandles.load(loader, WarpDeformEditTarget.GENTITY_OWNER);
        final Class<?> cameraMgrClass = HostHandles.load(loader, CAMERA_MGR_OWNER);
        final Class<?> cameraWrapperClass = tryOptionalLoad(loader, CAMERA_WRAPPER_OWNER);
        final Class<?> vec3Class = tryOptionalLoad(loader, WarpDeformEditTarget.GVECTOR3_OWNER);
        final Class<?> utilBClass = tryOptionalLoad(loader, utilBOwner);
        final Class<?> cPointClass = tryOptionalLoad(loader, CPOINT_OWNER);
        final Class<?> copyInfoClass = tryOptionalLoad(loader, copyInfoOwner);
        final Class<?> copyModeClass = tryOptionalLoad(loader, copyModeOwner);
        final Class<?> iCopyableClass = tryOptionalLoad(loader, ICOPYABLE_OWNER);
        final Class<?> iBlendableClass = tryOptionalLoad(loader, IBLENDABLE_OWNER);
        final Class<?> morphUtilsClass = tryOptionalLoad(loader, MORPH_UTILS_OWNER);
        final Class<?> iMorphSetClass = tryOptionalLoad(loader, I_MORPH_SET_OWNER);
        final Class<?> iMorphItemClass = tryOptionalLoad(loader, I_MORPH_ITEM_OWNER);
        final Class<?> morphConstraintSetClass = tryOptionalLoad(loader, MORPH_CONSTRAINT_SET_OWNER);
        final Class<?> keyFormMorphCompanionClass = tryOptionalLoad(loader, keyformMorphCompanionOwner);
        this.artMeshSelectionClass = tryOptionalLoad(loader, ART_MESH_SELECTION_OWNER);
        final Class<?> selectionDrawMeshClass = tryOptionalLoad(loader, SELECTION_DRAW_MESH_OWNER);
        final Class<?> appSettingClass = HostHandles.load(loader, APP_SETTING_OWNER);
        final Class<?> drawSettingClass = HostHandles.load(loader, DRAW_SETTING_OWNER);
        final Class<?> guiSettingClass = tryOptionalLoad(loader, GUI_SETTING_OWNER);
        final Class<?> warningSettingClass = tryOptionalLoad(loader, WARNING_SETTING_OWNER);
        final Class<?> canvasSettingClass = HostHandles.load(loader, CANVAS_SETTING_OWNER);
        final Class<?> artMeshSettingClass = tryOptionalLoad(loader, ARTMESH_SETTING_OWNER);
        final Class<?> deformerSettingClass = HostHandles.load(loader, DEFORMER_SETTING_OWNER);
        final Class<?> rotSettingClass = HostHandles.load(loader, ROT_SETTING_OWNER);
        final Class<?> rotModeClass = HostHandles.load(loader, ROT_MODE_OWNER);
        final Class<?> devSettingClass = HostHandles.load(loader, DEV_SETTING_OWNER);
        final Class<?> warpOClass = HostHandles.load(loader, warpOOwner);
        final Class<?> formAnimTClass = HostHandles.load(loader, formAnimTOwner);
        final Class<?> meshContainerClass = HostHandles.load(loader, WarpDeformEditTarget.GMESH_CONTAINER_OWNER);
        final Class<?> meshBaseClass = HostHandles.load(loader, WarpDeformEditTarget.MESH_BASE_OWNER);
        warpDrawClass = HostHandles.load(loader, WarpDeformEditTarget.WARP_DRAW_OWNER);
        rotDrawNormalClass = HostHandles.load(loader, ROT_DRAW_NORMAL_OWNER);
        rotDrawBoneClass = HostHandles.load(loader, ROT_DRAW_BONE_OWNER);

        conflictPolygonFlag = updater.row().conflictPolygonFlag();
        legacyOverlayModel = WarpDeformEditTarget.hostFlag(version, WarpDeformEditTarget.LEGACY_OVERLAY_MODEL_FLAG);
        final String updCtxInternal = updater.row().updateContext();

        // Cubism must select its user data directory before an edit or draw callback reads settings.
        getAppSetting = HostHandles.getter(
                appSettingClass, INSTANCE_FIELD, appSettingClass.descriptorString(), SINGLETON_GETTER);
        getFormAnimation = HostHandles.getter(
                formAnimTClass, SINGLETON_FIELD, formAnimTClass.descriptorString(), SINGLETON_GETTER);
        try {
            final HostHandles.HostField updaterField = HostHandles.field(updater.updaterClass(), SINGLETON_FIELD);
            final HostHandles.HostField warpOField = HostHandles.field(warpOClass, SINGLETON_FIELD);
            final HostHandles.HostField defGuidCompanionField =
                    HostHandles.field(HostHandles.load(loader, DEFORMER_GUID_OWNER), COMPANION_FIELD);
            final MethodHandle emptyDeformerGuidGetter = HostHandles.virtual(
                    deformerGuidCompanionClass, SINGLETON_FIELD, "()L" + DEFORMER_GUID_OWNER + ";", objUnary);
            final HostHandles.HostField coordCompanionField =
                    HostHandles.field(HostHandles.load(loader, COORD_TYPE_OWNER), COMPANION_FIELD);
            final MethodHandle canvasCoordTypeGetter = HostHandles.virtual(
                    coordTypeCompanionClass,
                    OptimizationDeformHostNames.CANVAS_COORD_TYPE,
                    "()L" + COORD_TYPE_OWNER + ";",
                    objUnary);
            // Bootstrap binding runs before Cubism applies the Environment Settings language.
            // Defer static host reads so class initialization cannot cache translated labels early.
            updaterInstance = LazyValue.required("updater.a", () -> updaterField.get(null));
            warpOInstance = LazyValue.required("warp.o.a", () -> warpOField.get(null));
            emptyDeformerGuid = LazyValue.required("CDeformerGuid singleton", () -> {
                final Object companion =
                        Objects.requireNonNull(defGuidCompanionField.get(null), "CDeformerGuid.Companion");
                return emptyDeformerGuidGetter.invokeExact(companion);
            });
            canvasCoordType = LazyValue.required("CoordType canvas", () -> {
                final Object companion = Objects.requireNonNull(coordCompanionField.get(null), "CoordType.Companion");
                return canvasCoordTypeGetter.invokeExact(companion);
            });
            rotModeAutoField = HostHandles.field(rotModeClass, OptimizationDeformHostNames.ROT_MODE_AUTO);
            rotModeBoneField = HostHandles.field(rotModeClass, OptimizationDeformHostNames.ROT_MODE_BONE);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("Failed loading singleton/enum constants", failure);
        }

        if (WarpDeformEditTarget.hostFlag(version, WarpDeformEditTarget.SUPPORTS_SUBSET_AFFECTERS_FLAG)) {
            updaterUpdateAffectersSubset = HostHandles.virtual(
                    updater.updaterClass(),
                    OptimizationDeformHostNames.UPDATER_UPDATE_AFFECTERS_SUBSET,
                    "(L"
                            + CMODEL_OWNER
                            + ";L"
                            + CPARAM_SET_OWNER
                            + ";Ljava/util/List;Ljava/util/List;L"
                            + updCtxInternal
                            + ";F)V",
                    MethodType.methodType(
                            void.class,
                            Object.class,
                            Object.class,
                            Object.class,
                            Object.class,
                            Object.class,
                            Object.class,
                            float.class));
        } else {
            updaterUpdateAffectersSubset = null;
        }
        updaterOptimizeUpdateParam = HostHandles.virtual(
                updater.updaterClass(), OptimizationDeformHostNames.UPDATER_OPTIMIZE_UPDATE_PARAM, "()Z", boolUnary);

        updCtxGetSubDivision = HostHandles.virtual(
                updater.updateContextClass(), OptimizationDeformHostNames.UPD_CTX_GET_SUB_DIVISION, "()Z", boolUnary);
        updCtxGetSubParam = tryOptionalVirtual(
                updater.updateContextClass(),
                OptimizationDeformHostNames.UPD_CTX_GET_SUB_PARAM,
                "()Ljava/lang/Integer;",
                objUnary);
        updCtxGetBoolA = HostHandles.virtual(
                updater.updateContextClass(), OptimizationDeformHostNames.UPD_CTX_GET_BOOL_A, "()Z", boolUnary);
        updCtxGetBoolF = HostHandles.virtual(
                updater.updateContextClass(), OptimizationDeformHostNames.UPD_CTX_GET_BOOL_F, "()Z", boolUnary);
        updCtxGetGlueIntensity = HostHandles.virtual(
                updater.updateContextClass(),
                OptimizationDeformHostNames.UPD_CTX_GET_GLUE_INTENSITY,
                "()F",
                floatUnary);
        updCtxGetSelection = tryOptionalVirtual(
                updater.updateContextClass(),
                OptimizationDeformHostNames.UPD_CTX_GET_SELECTION,
                "()Ljava/util/List;",
                objUnary);

        modelGetAllDeformers = HostHandles.virtual(modelClass, "getAllDeformers", "()Ljava/util/List;", objUnary);
        modelGetAllArtMeshes = HostHandles.virtual(modelClass, "getAllArtMeshes", "()Ljava/util/List;", objUnary);
        modelGetAllParts = HostHandles.virtual(modelClass, "getAllParts", "()Ljava/util/List;", objUnary);
        modelGetAllAliases = tryOptionalVirtual(modelClass, "getAllAliases", "()Ljava/util/List;", objUnary);
        modelGetAllArtPaths = HostHandles.virtual(modelClass, "getAllArtPaths", "()Ljava/util/List;", objUnary);
        modelGetAllAffecters = HostHandles.virtual(modelClass, "getAllAffecters", "()Ljava/util/List;", objUnary);
        modelGetAllDrawables = HostHandles.virtual(modelClass, "getAllDrawables", "()Ljava/util/List;", objUnary);
        modelGetParameterSet =
                HostHandles.virtual(modelClass, "getParameterSet", "()L" + CPARAM_SET_OWNER + ";", objUnary);
        modelGetSource = HostHandles.virtual(modelClass, "getSource", "()L" + CMODEL_SOURCE_OWNER + ";", objUnary);
        modelGetDeformer = HostHandles.virtual(
                modelClass,
                "getDeformer",
                "(L" + DEFORMER_GUID_OWNER + ";)L" + AC_DEFORMER_OWNER + ";",
                MethodType.methodType(Object.class, Object.class, Object.class));
        modelGetDrawable = HostHandles.virtual(
                modelClass,
                "getDrawable",
                "(L" + DRAWABLE_GUID_OWNER + ";)L" + AC_DRAWABLE_OWNER + ";",
                MethodType.methodType(Object.class, Object.class, Object.class));
        modelGetOpacity = HostHandles.virtual(modelClass, "getOpacity", "()F", floatUnary);
        modelGetBaseColor = HostHandles.virtual(modelClass, "getBaseColor", "()L" + CCOLOR_OWNER + ";", objUnary);
        modelGetRenderType = HostHandles.virtual(
                modelClass, "getRenderType", "()Lcom/live2d/graphics3d/rendering/RenderType;", objUnary);
        modelGetZOffset = HostHandles.virtual(modelClass, "getZ_offset", "()F", floatUnary);
        modelGetSubDivisionEnabled = HostHandles.virtual(modelClass, "getSubDivisionEnabled", "()Z", boolUnary);
        modelGetSyncPartVis = HostHandles.virtual(modelClass, "getSyncWithPartSourceVisibility", "()Z", boolUnary);
        modelGetLastUpdatedTime = HostHandles.virtual(
                modelClass, "getLastUpdatedTimeMSec", "()J", MethodType.methodType(long.class, Object.class));
        modelSetLastUpdatedTime = HostHandles.virtual(
                modelClass,
                "setLastUpdatedTimeMSec",
                "(J)V",
                MethodType.methodType(void.class, Object.class, long.class));
        modelSourceIsEditing = HostHandles.virtual(modelSourceClass, "isModelEditing", "()Z", boolUnary);

        paramSetGetUpdateVersion = HostHandles.virtual(paramSetClass, "getUpdateVersion", "()I", intUnary);
        paramSetGetParameters = HostHandles.virtual(paramSetClass, "getParameters", "()Ljava/util/List;", objUnary);
        paramGetValue = HostHandles.virtual(paramClass, "getValue", "()F", floatUnary);
        paramGetGuid = tryOptionalVirtual(paramClass, "getGuid", "()L" + CPARAM_GUID_OWNER + ";", objUnary);
        paramGetSource = tryOptionalVirtual(paramClass, "getSource", "()L" + CPARAM_SRC_OWNER + ";", objUnary);
        paramSourceGetGuid = tryOptionalVirtual(paramSrcClass, "getGuid", "()L" + CPARAM_GUID_OWNER + ";", objUnary);
        paramSourceGetMaxValue = tryOptionalVirtual(paramSrcClass, "getMaxValue", "()F", floatUnary);

        viewGetDoc = HostHandles.virtual(viewClass, "getDoc", "()Lcom/live2d/cubism/doc/IDocument;", objUnary);
        viewGetEditMode =
                HostHandles.virtual(viewClass, "getCurrentEditMode", "()Lcom/live2d/doc/IEditMode;", objUnary);
        completePackGetCurrentViewContext =
                tryOptionalVirtual(completePackClass, "getCurrentViewContext", "()L" + CE_VIEW_OWNER + ";", objUnary);
        completePackGetMainViewPanel = panelWrapperClass == null
                ? null
                : tryOptionalVirtual(
                        completePackClass, "getMainViewPanel", "()L" + PANEL_WRAPPER_OWNER + ";", objUnary);
        glPanelGetWidth = tryOptionalVirtual(panelWrapperClass, "getWidth", "()I", intUnary);
        glPanelGetHeight = tryOptionalVirtual(panelWrapperClass, "getHeight", "()I", intUnary);
        modelingViewGetSceneGraph = HostHandles.virtual(
                modelingViewClass, "getSceneGraph", "()Lcom/live2d/cubism/view/context/CESceneGraphEx;", objUnary);
        modelingViewIsDeformerVisible = HostHandles.virtual(modelingViewClass, "isDeformerVisible", "()Z", boolUnary);
        modelingViewIsDrawableLocked = tryOptionalVirtual(modelingViewClass, "isDrawableLocked", "()Z", boolUnary);
        modelingViewIsDrawableEditable = tryOptionalVirtual(modelingViewClass, "isDrawableEditable", "()Z", boolUnary);
        modelingViewIsBoundingBoxVisible =
                tryOptionalVirtual(modelingViewClass, "isBoundingBoxVisible", "()Z", boolUnary);
        modelingViewIsGridVisible = tryOptionalVirtual(modelingViewClass, "isGridVisible", "()Z", boolUnary);
        modelingViewIsControllerVisible =
                tryOptionalVirtual(modelingViewClass, "isControllerVisible", "()Z", boolUnary);
        final MethodHandle[] devAndAppHandles =
                resolveModelingViewSettingHandles(modelingViewClass, objUnary, boolUnary, floatUnary);
        modelingViewGetDevelopSetting = devAndAppHandles[0];
        developSettingGetC = devAndAppHandles[1];
        modelingViewGetAppearanceSetting = devAndAppHandles[2];
        appearanceSettingGetA = devAndAppHandles[3];
        appearanceSettingGetD = devAndAppHandles[4];
        modelingViewGetOptionOrNull = tryOptionalVirtual(
                modelingViewClass,
                "getOption",
                "(Ljava/lang/Object;)Ljava/lang/Object;",
                setObj.changeReturnType(Object.class));
        modelingViewGetCameraManager =
                HostHandles.virtual(modelingViewClass, "getCameraManager", "()L" + CAMERA_MGR_OWNER + ";", objUnary);
        modelingViewGetLastActionPack = HostHandles.virtual(
                modelingViewClass, "getLastActionPack", "()L" + actionPackBaseOwner + ";", objUnary);
        cameraGetScale = HostHandles.virtual(cameraMgrClass, "getCameraScale", "()F", floatUnary);
        cameraGetWrapper = cameraWrapperClass == null
                ? null
                : tryOptionalVirtual(cameraMgrClass, "getCameraWrapper", "()L" + CAMERA_WRAPPER_OWNER + ";", objUnary);
        cameraWrapperGetLookAt = vec3Class == null
                ? null
                : tryOptionalVirtual(
                        cameraWrapperClass,
                        "getCameraLookAt",
                        "()L" + WarpDeformEditTarget.GVECTOR3_OWNER + ";",
                        objUnary);
        vec3GetX = tryOptionalVirtual(vec3Class, "getX", "()F", floatUnary);
        vec3GetY = tryOptionalVirtual(vec3Class, "getY", "()F", floatUnary);
        vec3GetZ = tryOptionalVirtual(vec3Class, "getZ", "()F", floatUnary);
        utilBInstance = LazyValue.nullable(() -> tryStaticField(utilBClass, SINGLETON_FIELD));
        utilBGetMousePos = cPointClass == null
                ? null
                : tryOptionalVirtual(
                        utilBClass,
                        OptimizationDeformHostNames.UTIL_B_GET_MOUSE_POS,
                        "()L" + CPOINT_OWNER + ";",
                        objUnary);
        pointGetX = tryOptionalVirtual(cPointClass, "getX", "()I", intUnary);
        pointGetY = tryOptionalVirtual(cPointClass, "getY", "()I", intUnary);
        appArtMeshField = tryOptionalField(artMeshSettingClass, INSTANCE_FIELD);
        artMeshSettingGetShowPoint = tryOptionalVirtual(artMeshSettingClass, "getShowArtMeshPoint", "()Z", boolUnary);
        canvasSettingGetShowPopupHovering =
                tryOptionalVirtual(canvasSettingClass, "isShowPopupHoveringObject", "()Z", boolUnary);
        editModeIsEditing = HostHandles.virtual(editModeClass, "isEditing", "()Z", boolUnary);
        editModeMainGetSelector =
                HostHandles.virtual(editModeMainClass, "getSelector", "()L" + SELECTOR_MAIN_OWNER + ";", objUnary);
        selectorGetSelectedObjects =
                HostHandles.virtual(selectorMainClass, "getSelectedObjects", "()Ljava/util/List;", objUnary);
        selectorGetSelectedCount = HostHandles.virtual(guidSelectorClass, "getSelectedCount", "()I", intUnary);
        selectorGetHoveringObject = HostHandles.virtual(
                guidSelectorClass, "getHoveringObject", "()L" + AC_GUID_SELECTION_OWNER + ";", objUnary);
        selectionGetGuid = HostHandles.virtual(guidSelectionClass, "getGuid", "()L" + GUID_OWNER + ";", objUnary);
        selectorIsSelected = HostHandles.virtual(
                guidSelectorClass,
                "isSelected",
                "(L" + GUID_OWNER + ";)Z",
                MethodType.methodType(boolean.class, Object.class, Object.class));
        controllableGetSource = HostHandles.virtual(
                acControllableClass, "getSource", "()L" + AC_CONTROLLABLE_SOURCE_OWNER + ";", objUnary);
        controllableSourceGetTargetGuid = HostHandles.virtual(
                acControllableSourceClass, "getTargetDeformerGuid", "()L" + DEFORMER_GUID_OWNER + ";", objUnary);
        controllableSourceGetParent =
                tryOptionalVirtual(acControllableSourceClass, "getParent", "()L" + CPART_SOURCE_OWNER + ";", objUnary);
        controllableSourceGetParentGuid = tryOptionalVirtual(
                acControllableSourceClass, "getParentGuid", "()L" + CPART_GUID_OWNER + ";", objUnary);

        appSettingGetDraw = HostHandles.virtual(appSettingClass, "getDraw", "()L" + DRAW_SETTING_OWNER + ";", objUnary);
        drawSettingGetOptimizeArtMesh = HostHandles.virtual(drawSettingClass, "getOptimizeArtMesh", "()Z", boolUnary);
        appSettingGetGui = guiSettingClass == null
                ? null
                : tryOptionalVirtual(appSettingClass, "getGui", "()L" + GUI_SETTING_OWNER + ";", objUnary);
        guiSettingGetWarning = warningSettingClass == null
                ? null
                : tryOptionalVirtual(guiSettingClass, "getWarning", "()L" + WARNING_SETTING_OWNER + ";", objUnary);
        warningIsVisibleMask = tryOptionalVirtual(warningSettingClass, "isVisibleMaskWarning", "()Z", boolUnary);
        warningIsBlendMode = tryOptionalVirtual(warningSettingClass, "isBlendModeAppearanceWarning", "()Z", boolUnary);
        appSettingGetCanvas =
                HostHandles.virtual(appSettingClass, "getCanvas", "()L" + CANVAS_SETTING_OWNER + ";", objUnary);
        canvasSettingGetHideSelected =
                HostHandles.virtual(canvasSettingClass, "getHideSelectedState", "()Z", boolUnary);
        appSettingGetDeformer =
                HostHandles.virtual(appSettingClass, "getDeformer", "()L" + DEFORMER_SETTING_OWNER + ";", objUnary);
        deformerSettingGetRotDeformer = HostHandles.virtual(
                deformerSettingClass, "getRotationDeformer", "()L" + ROT_SETTING_OWNER + ";", objUnary);
        rotSettingGetMode = HostHandles.virtual(rotSettingClass, "getMode", "()L" + ROT_MODE_OWNER + ";", objUnary);
        appSettingGetDev =
                HostHandles.virtual(appSettingClass, "getDeveloper", "()L" + DEV_SETTING_OWNER + ";", objUnary);
        devSettingGetShowChildUnderWarp =
                HostHandles.virtual(devSettingClass, "getShowChildUnderWarpDeformerCtrlMode", "()Z", boolUnary);
        devSettingGetHighLightDeformerChild =
                tryOptionalVirtual(devSettingClass, "getHighLightDeformerChild", "()Z", boolUnary);
        warpOIsCtrlChildMode = HostHandles.virtual(
                warpOClass, OptimizationDeformHostNames.WARP_O_IS_CTRL_CHILD_MODE, "()Z", boolUnary);
        formAnimIsActive = HostHandles.virtual(
                formAnimTClass,
                OptimizationDeformHostNames.FORM_ANIM_IS_ACTIVE,
                "(L" + CE_VIEW_OWNER + ";L" + CMODEL_OWNER + ";)Z",
                MethodType.methodType(boolean.class, Object.class, Object.class, Object.class));

        final MorphTargetBinding morphBinding = resolveMorphTarget(loader, version);
        morphTargetInstance = morphBinding == null
                ? LazyValue.missing()
                : LazyValue.required(
                        "morph target singleton",
                        () -> morphBinding.instanceField().get(null));
        morphTargetApply = morphBinding == null ? null : morphBinding.apply();
        morphConstraintEvalInstance = morphBinding == null || morphBinding.evaluator() == null
                ? LazyValue.missing()
                : LazyValue.required(
                        "morph evaluator singleton",
                        () -> morphBinding.evaluatorInstanceField().get(null));
        morphConstraintEval = morphBinding == null ? null : morphBinding.evaluator();
        morphTargetUtilsInstance = LazyValue.nullable(() -> tryStaticField(morphUtilsClass, SINGLETON_FIELD));
        morphTargetUseExtended = tryOptionalVirtual(
                morphUtilsClass,
                OptimizationDeformHostNames.MORPH_TARGET_USE_EXTENDED,
                "(L" + AC_CONTROLLABLE_SOURCE_OWNER + ";)Z",
                MethodType.methodType(boolean.class, Object.class, Object.class));
        keyFormMorphCompanion = LazyValue.nullable(
                () -> tryStaticField(HostHandles.load(loader, KEYFORM_MORPH_OWNER), COMPANION_FIELD));
        morphTargetResolveBaseForm = tryOptionalVirtual(
                keyFormMorphCompanionClass,
                OptimizationDeformHostNames.MORPH_TARGET_RESOLVE_BASE_FORM,
                "(L" + AC_CONTROLLABLE_SOURCE_OWNER + ";)L" + AC_FORM_OWNER + ";",
                setObj.changeReturnType(Object.class));
        morphTargetSetGetList = iMorphSetClass == null
                ? null
                : tryOptionalInterface(
                        iMorphSetClass,
                        "getMorphTargetList",
                        "(L" + CPARAM_GUID_OWNER + ";)Ljava/util/List;",
                        MethodType.methodType(Object.class, Object.class, Object.class));
        morphTargetSetGetConstraintSet = iMorphSetClass == null
                ? null
                : tryOptionalInterface(
                        iMorphSetClass,
                        "getBlendWeightConstraintSet",
                        "()L" + MORPH_CONSTRAINT_SET_OWNER + ";",
                        objUnary);
        morphTargetConstraintGetByParam = tryOptionalVirtual(
                morphConstraintSetClass,
                "getConstraintsByMorphTargetParameter",
                "(L" + CPARAM_GUID_OWNER + ";)Ljava/util/List;",
                MethodType.methodType(Object.class, Object.class, Object.class));
        morphItemGetParameterGuid = iMorphItemClass == null
                ? null
                : tryOptionalInterface(iMorphItemClass, "getParameterGuid", "()L" + CPARAM_GUID_OWNER + ";", objUnary);
        morphItemGetKeyValue = iMorphItemClass == null
                ? null
                : tryOptionalInterface(iMorphItemClass, "getKeyValue", "()Ljava/lang/Float;", objUnary);
        morphItemGetKeyform = iMorphItemClass == null
                ? null
                : tryOptionalInterface(iMorphItemClass, "getKeyform", "()L" + AC_FORM_OWNER + ";", objUnary);

        copyInfoDefault = LazyValue.nullable(() -> resolveDefaultCopyInfo(copyInfoClass, copyModeClass));
        controllableGetPreDeformForm =
                tryOptionalVirtual(acControllableClass, "getPreDeformForm", "()L" + AC_FORM_OWNER + ";", objUnary);
        controllableGetPreClampMorphedForm = tryOptionalVirtual(
                acControllableClass, "getPreClampMorphedForm", "()L" + AC_FORM_OWNER + ";", objUnary);
        controllableSetPreClampMorphedForm =
                tryOptionalVirtual(acControllableClass, "setPreClampMorphedForm", "(L" + AC_FORM_OWNER + ";)V", setObj);

        deformerGetGuid = HostHandles.virtual(acDeformerClass, "getGuid", "()L" + DEFORMER_GUID_OWNER + ";", objUnary);
        deformerGetTargetGuid = HostHandles.virtual(
                acDeformerClass, "getTargetDeformerGuid", "()L" + DEFORMER_GUID_OWNER + ";", objUnary);
        deformerGetSource =
                HostHandles.virtual(acDeformerClass, "getSource", "()L" + AC_DEFORMER_SOURCE_OWNER + ";", objUnary);
        deformerGetDirtyDeformedForm = HostHandles.virtual(acDeformerClass, "getDirtyDeformedForm", "()Z", boolUnary);
        deformerSetDirtyDeformedForm = HostHandles.virtual(acDeformerClass, "setDirtyDeformedForm", "(Z)V", setBool);
        deformerGetInterpolatedForm = HostHandles.virtual(
                acDeformerClass, "getInterpolatedForm", "()L" + AC_DEFORMER_FORM_OWNER + ";", objUnary);
        deformerGetDeformedForm =
                HostHandles.virtual(acDeformerClass, "getDeformedForm", "()L" + AC_DEFORMER_FORM_OWNER + ";", objUnary);
        deformerGetAffectedForm =
                tryOptionalVirtual(acDeformerClass, "getAffectedForm", "()L" + AC_DEFORMER_FORM_OWNER + ";", objUnary);
        deformerGetCalculatedForm = HostHandles.virtual(
                acDeformerClass, "getCalculatedForm", "()L" + AC_DEFORMER_FORM_OWNER + ";", objUnary);
        deformerGetAnimatedForm =
                HostHandles.virtual(acDeformerClass, "getAnimatedForm", "()L" + AC_DEFORMER_FORM_OWNER + ";", objUnary);
        deformerGetLocalAnimatedForm = HostHandles.virtual(
                acDeformerClass, "getLocalAnimatedForm", "()L" + AC_DEFORMER_FORM_OWNER + ";", objUnary);
        deformerGetCopiedUpdateVersion =
                HostHandles.virtual(acDeformerClass, "getCopiedUpdateVersion", "()I", intUnary);
        deformerIsParamOutsideHierarchy =
                HostHandles.virtual(acDeformerClass, "isParameterOutsideInHierarchy", "()Z", boolUnary);
        deformerSetParamOutsideAnyParents =
                HostHandles.virtual(acDeformerClass, "setParameterOutsideAnyParents", "(Z)V", setBool);
        deformerGetCalcTotalScale = HostHandles.virtual(acDeformerClass, "getCalculatedTotalScale", "()F", floatUnary);
        deformerSetCalcTotalScale = HostHandles.virtual(acDeformerClass, "setCalculatedTotalScale", "(F)V", setFloat);
        deformerGetCalcTotalOpacity =
                HostHandles.virtual(acDeformerClass, "getCalculatedTotalOpacity", "()F", floatUnary);
        deformerSetCalcTotalOpacity =
                HostHandles.virtual(acDeformerClass, "setCalculatedTotalOpacity", "(F)V", setFloat);
        deformerGetCalcTotalMultiplyColor = HostHandles.virtual(
                acDeformerClass, "getCalculatedTotalMultiplyColor", "()L" + CFLOAT_COLOR_OWNER + ";", objUnary);
        deformerGetCalcTotalScreenColor = HostHandles.virtual(
                acDeformerClass, "getCalculatedTotalScreenColor", "()L" + CFLOAT_COLOR_OWNER + ";", objUnary);
        deformerGetCreateTransform = HostHandles.virtual(
                acDeformerClass, "getCreateLocalToCanvasTransform", "()L" + transformInterfaceOwner + ";", objUnary);
        deformerTransformTestImpl = HostHandles.virtual(
                acDeformerClass, "transformDeformer_testImpl", "(L" + AC_DEFORMER_OWNER + ";)V", setObj);
        deformerGetChildren = HostHandles.virtual(
                acDeformerClass, "getChildren", "()Lcom/live2d/graphics3d/entity/Entities;", objUnary);
        warpDeformerSetDeformedForm = tryOptionalVirtual(
                warpDeformerClass, "setDeformedForm", "(L" + WarpDeformEditTarget.WARP_FORM_OWNER + ";)V", setObj);
        rotDeformerSetDeformedForm =
                tryOptionalVirtual(rotDeformerClass, "setDeformedForm", "(L" + ROT_FORM_OWNER + ";)V", setObj);

        sourceGetUpdateVersion = HostHandles.virtual(acDeformerSourceClass, "getUpdateVersion", "()I", intUnary);
        sourceReinitInstance = HostHandles.virtual(
                acControllableSourceClass, "reinitInstance", "(L" + AC_CONTROLLABLE_OWNER + ";)V", setObj);
        sourceGetKeyforms = HostHandles.virtual(
                acControllableSourceClass, "getKeyforms", "()Lcom/live2d/type/CArrayList;", objUnary);
        sourceGetDefaultKeyForm = tryOptionalVirtual(
                acControllableSourceClass, "getDefaultKeyForm", "()L" + AC_FORM_OWNER + ";", objUnary);
        sourceGetExtKeyformGrid = HostHandles.virtual(
                acControllableSourceClass,
                "getExtendedKeyformGridSourceIfAvailable",
                "()L" + KEYFORM_GRID_SOURCE_OWNER + ";",
                objUnary);
        sourceGetKeyformGrid = HostHandles.virtual(
                acControllableSourceClass, "getKeyformGridSource", "()L" + KEYFORM_GRID_SOURCE_OWNER + ";", objUnary);
        sourceGetCoordType = HostHandles.virtual(
                acControllableSourceClass, "getCoordType", "()L" + COORD_TYPE_OWNER + ";", objUnary);
        sourceGetMorphTargets = HostHandles.virtual(
                acControllableSourceClass, "getKeyformMorphTargets", "()Ljava/util/List;", objUnary);
        sourceGetMorphSet = tryOptionalVirtual(
                acControllableSourceClass, "getKeyformMorphTargetSet", "()L" + MORPH_SET_OWNER + ";", objUnary);
        sourceGetExtMorphSet = tryOptionalVirtual(
                acControllableSourceClass,
                "getExtendedKeyformMorphTargetSetIfAvailable",
                "()L" + EXT_MORPH_SET_OWNER + ";",
                objUnary);
        sourceIsVisibleHierarchy = HostHandles.virtual(acDeformerSourceClass, "isVisibleInHierarchy", "()Z", boolUnary);
        rotSourceGetUseBoneUi = HostHandles.virtual(rotSourceClass, "getUseBoneUi_testImpl", "()Z", boolUnary);

        formGetEditVersion = HostHandles.virtual(acFormClass, "getEditVersion", "()I", intUnary);
        formGetSource =
                tryOptionalVirtual(acFormClass, "getSource", "()L" + AC_CONTROLLABLE_SOURCE_OWNER + ";", objUnary);
        formIsParameterOutside = tryOptionalVirtual(acFormClass, "isParameterOutside", "()Z", boolUnary);
        formZero = iBlendableClass == null
                ? null
                : tryOptionalInterface(iBlendableClass, "zero", "()L" + IBLENDABLE_OWNER + ";", objUnary);
        formBlend = iBlendableClass == null
                ? null
                : tryOptionalInterface(
                        iBlendableClass,
                        "blend",
                        "(L" + IBLENDABLE_OWNER + ";F)V",
                        MethodType.methodType(void.class, Object.class, Object.class, float.class));
        formPostBlend =
                iBlendableClass == null ? null : tryOptionalInterface(iBlendableClass, "postBlend", "()V", voidUnary);
        formDeepCopy = (iCopyableClass == null || copyInfoClass == null)
                ? null
                : tryOptionalInterface(
                        iCopyableClass,
                        "deepCopy",
                        "(L" + copyInfoOwner + ";)L" + ICOPYABLE_OWNER + ";",
                        MethodType.methodType(Object.class, Object.class, Object.class));
        formReinit = (iCopyableClass == null || copyInfoClass == null)
                ? null
                : tryOptionalInterface(
                        iCopyableClass,
                        "reinit",
                        "(L" + ICOPYABLE_OWNER + ";L" + copyInfoOwner + ";)V",
                        MethodType.methodType(void.class, Object.class, Object.class, Object.class));
        deformerFormInterpolate = HostHandles.virtual(
                acDeformerFormClass,
                "interpolate__testImpl",
                "(L" + KEYFORM_GRID_SOURCE_OWNER + ";L" + CPARAM_SET_OWNER + ";L" + updCtxInternal + ";)V",
                MethodType.methodType(void.class, Object.class, Object.class, Object.class, Object.class));
        deformerFormGetCoordType =
                tryOptionalVirtual(acDeformerFormClass, "getCoordType", "()L" + COORD_TYPE_OWNER + ";", objUnary);
        deformerFormSetCoordType =
                HostHandles.virtual(acDeformerFormClass, "setCoordType", "(L" + COORD_TYPE_OWNER + ";)V", setObj);
        deformerFormGetOpacity = HostHandles.virtual(acDeformerFormClass, "getOpacity", "()F", floatUnary);
        deformerFormSetOpacity = tryOptionalVirtual(acDeformerFormClass, "setOpacity", "(F)V", setFloat);
        deformerFormGetMultiplyColor = HostHandles.virtual(
                acDeformerFormClass, "getMultiplyColor", "()L" + CFLOAT_COLOR_OWNER + ";", objUnary);
        deformerFormGetScreenColor =
                HostHandles.virtual(acDeformerFormClass, "getScreenColor", "()L" + CFLOAT_COLOR_OWNER + ";", objUnary);
        warpFormGetPositions = HostHandles.virtual(warpFormClass, "getPositions", "()[F", floatArrUnary);
        warpFormSetPositions = tryOptionalVirtual(
                warpFormClass, "setPositions", "([F)V", MethodType.methodType(void.class, Object.class, float[].class));
        rotFormGetOriginX = HostHandles.virtual(rotFormClass, "getOriginX", "()F", floatUnary);
        rotFormGetOriginY = HostHandles.virtual(rotFormClass, "getOriginY", "()F", floatUnary);
        rotFormGetAngle = HostHandles.virtual(rotFormClass, "getAngle", "()F", floatUnary);
        rotFormGetScale = HostHandles.virtual(rotFormClass, "getScale", "()F", floatUnary);
        rotFormSetOriginX = tryOptionalVirtual(rotFormClass, "setOriginX", "(F)V", setFloat);
        rotFormSetOriginY = tryOptionalVirtual(rotFormClass, "setOriginY", "(F)V", setFloat);
        rotFormSetAngle = tryOptionalVirtual(rotFormClass, "setAngle", "(F)V", setFloat);
        rotFormSetScale = tryOptionalVirtual(rotFormClass, "setScale", "(F)V", setFloat);
        rotFormIsReflectX = HostHandles.virtual(rotFormClass, "isReflectX", "()Z", boolUnary);
        rotFormIsReflectY = HostHandles.virtual(rotFormClass, "isReflectY", "()Z", boolUnary);
        rotFormSetReflectX = tryOptionalVirtual(rotFormClass, "setReflectX", "(Z)V", setBool);
        rotFormSetReflectY = tryOptionalVirtual(rotFormClass, "setReflectY", "(Z)V", setBool);

        floatColorGetR = HostHandles.virtual(floatColorClass, "getR", "()F", floatUnary);
        floatColorGetG = HostHandles.virtual(floatColorClass, "getG", "()F", floatUnary);
        floatColorGetB = HostHandles.virtual(floatColorClass, "getB", "()F", floatUnary);
        floatColorGetA = HostHandles.virtual(floatColorClass, "getA", "()F", floatUnary);
        floatColorSetR = HostHandles.virtual(floatColorClass, "setR", "(F)V", setFloat);
        floatColorSetG = HostHandles.virtual(floatColorClass, "setG", "(F)V", setFloat);
        floatColorSetB = HostHandles.virtual(floatColorClass, "setB", "(F)V", setFloat);
        floatColorSetA = HostHandles.virtual(floatColorClass, "setA", "(F)V", setFloat);
        floatColorClamp = tryOptionalVirtual(floatColorClass, "clamp", "()L" + CFLOAT_COLOR_OWNER + ";", objUnary);
        colorGetRed = HostHandles.virtual(colorClass, "getRed", "()F", floatUnary);
        colorGetGreen = HostHandles.virtual(colorClass, "getGreen", "()F", floatUnary);
        colorGetBlue = HostHandles.virtual(colorClass, "getBlue", "()F", floatUnary);
        colorGetAlpha = HostHandles.virtual(colorClass, "getAlpha", "()F", floatUnary);

        meshIsInvisible = tryOptionalVirtual(artMeshClass, "isInvisible", "()Z", boolUnary);

        meshGetGuid = HostHandles.virtual(artMeshClass, "getGuid", "()L" + DRAWABLE_GUID_OWNER + ";", objUnary);
        meshGetTargetGuid =
                HostHandles.virtual(artMeshClass, "getTargetDeformerGuid", "()L" + DEFORMER_GUID_OWNER + ";", objUnary);
        meshGetSource = HostHandles.virtual(artMeshClass, "getSource", "()L" + ART_MESH_SOURCE_OWNER + ";", objUnary);
        meshGetInterpolatedForm =
                HostHandles.virtual(artMeshClass, "getInterpolatedForm", "()L" + ART_MESH_FORM_OWNER + ";", objUnary);
        meshGetDeformedForm =
                HostHandles.virtual(artMeshClass, "getDeformedForm", "()L" + ART_MESH_FORM_OWNER + ";", objUnary);
        meshSetDeformedForm =
                HostHandles.virtual(artMeshClass, "setDeformedForm", "(L" + ART_MESH_FORM_OWNER + ";)V", setObj);
        meshGetAffectedForm =
                HostHandles.virtual(artMeshClass, "getAffectedForm", "()L" + ART_MESH_FORM_OWNER + ";", objUnary);
        meshSetAffectedForm =
                HostHandles.virtual(artMeshClass, "setAffectedForm", "(L" + ART_MESH_FORM_OWNER + ";)V", setObj);
        meshGetCalculatedForm =
                HostHandles.virtual(artMeshClass, "getCalculatedForm", "()L" + ART_MESH_FORM_OWNER + ";", objUnary);
        meshGetAnimatedForm =
                HostHandles.virtual(artMeshClass, "getAnimatedForm", "()L" + ART_MESH_FORM_OWNER + ";", objUnary);
        meshGetLocalAnimatedForm =
                HostHandles.virtual(artMeshClass, "getLocalAnimatedForm", "()L" + ART_MESH_FORM_OWNER + ";", objUnary);
        meshGetCopiedMeshVersion = HostHandles.virtual(artMeshClass, "getCopiedMeshVersion", "()I", intUnary);
        meshSetParamOutsideAnyParents =
                HostHandles.virtual(artMeshClass, "setParameterOutsideAnyParents", "(Z)V", setBool);
        meshGetDrawOrder = HostHandles.virtual(acDrawableClass, "getDrawOrder", "()I", intUnary);
        meshGetContainer = HostHandles.virtual(
                artMeshClass, "getMeshContainer", "()L" + WarpDeformEditTarget.GMESH_CONTAINER_OWNER + ";", objUnary);
        meshContainerGetMesh = HostHandles.virtual(
                meshContainerClass, "getMesh", "()L" + WarpDeformEditTarget.MESH_BASE_OWNER + ";", objUnary);
        meshBaseGetPositions = HostHandles.virtual(meshBaseClass, "getPositions", "()[F", floatArrUnary);
        meshSourceGetMeshVersion = HostHandles.virtual(artMeshSourceClass, "getMeshVersion", "()I", intUnary);
        meshSourceIsVisibleHierarchy =
                HostHandles.virtual(artMeshSourceClass, "isVisibleInHierarchy", "()Z", boolUnary);
        meshSourceIsVisible = HostHandles.virtual(artMeshSourceClass, "isVisible", "()Z", boolUnary);
        meshFormGetPositions = HostHandles.virtual(artMeshFormClass, "getPositions", "()[F", floatArrUnary);
        meshFormTransform = HostHandles.virtual(
                artMeshFormClass,
                "transform",
                "(L" + transformInterfaceOwner + ";L" + AC_FORM_OWNER + ";)L" + ART_MESH_FORM_OWNER + ";",
                MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
        meshFormIsCompatible = HostHandles.virtual(
                artMeshFormClass,
                "isCompatible",
                "(L" + AC_FORM_OWNER + ";)Z",
                MethodType.methodType(boolean.class, Object.class, Object.class));
        meshFormSetCoordType =
                HostHandles.virtual(artMeshFormClass, "setCoordType", "(L" + COORD_TYPE_OWNER + ";)V", setObj);
        meshFormGetOpacity = HostHandles.virtual(artMeshFormClass, "getOpacity", "()F", floatUnary);
        meshFormGetMultiplyColor =
                HostHandles.virtual(artMeshFormClass, "getMultiplyColor", "()L" + CFLOAT_COLOR_OWNER + ";", objUnary);
        meshFormGetScreenColor =
                HostHandles.virtual(artMeshFormClass, "getScreenColor", "()L" + CFLOAT_COLOR_OWNER + ";", objUnary);

        artPathGetTargetGuid =
                HostHandles.virtual(artPathClass, "getTargetDeformerGuid", "()L" + DEFORMER_GUID_OWNER + ";", objUnary);
        partGetSource = HostHandles.virtual(partClass, "getSource", "()L" + CPART_SOURCE_OWNER + ";", objUnary);
        partSourceIsVisible = HostHandles.virtual(partSourceClass, "isVisible", "()Z", boolUnary);
        partSourceIsVisibleHierarchy = HostHandles.virtual(partSourceClass, "isVisibleInHierarchy", "()Z", boolUnary);
        partGetInterpolatedForm =
                HostHandles.virtual(partClass, "getInterpolatedForm", "()L" + AC_FORM_OWNER + ";", objUnary);
        partGetDrawOrder = HostHandles.virtual(partClass, "getDrawOrder", "()I", intUnary);

        glueGetSource = HostHandles.virtual(glueClass, "getSource", "()L" + GLUE_SOURCE_OWNER + ";", objUnary);
        glueGetInterpolatedForm =
                HostHandles.virtual(glueClass, "getInterpolatedForm", "()L" + GLUE_FORM_OWNER + ";", objUnary);
        glueGetCachedEditVersion = HostHandles.virtual(
                HostHandles.load(loader, AC_AFFECTER_OWNER), "getCached_editVersion", "()I", intUnary);
        glueSourceGetEditVersion = HostHandles.virtual(glueSourceClass, "getEditVersion$cubism", "()I", intUnary);
        glueSourceGetWeights = HostHandles.virtual(
                glueSourceClass, "getWeights", "()[F", MethodType.methodType(float[].class, Object.class));
        glueSourceGetBindVertexUids = HostHandles.virtual(
                glueSourceClass, "getBindVertexUids", "()[J", MethodType.methodType(long[].class, Object.class));
        glueSourceGetMeshAGuid = HostHandles.virtual(
                glueSourceClass, "getTargetArtMeshA_guid", "()L" + DRAWABLE_GUID_OWNER + ";", objUnary);
        glueSourceGetMeshBGuid = HostHandles.virtual(
                glueSourceClass, "getTargetArtMeshB_guid", "()L" + DRAWABLE_GUID_OWNER + ";", objUnary);
        glueFormGetIntensity = HostHandles.virtual(glueFormClass, "getIntensity", "()F", floatUnary);

        if (conflictPolygonFlag) {
            conflictPolyInterface = HostHandles.load(loader, conflictPolyOwner);
            conflictGetCount =
                    HostHandles.virtual(conflictPolyInterface, "getCalcConflictPolygonCount", "()I", intUnary);
        } else {
            conflictPolyInterface = null;
            conflictGetCount = null;
        }

        actionPackGetEditMode = HostHandles.virtual(
                actionPackBaseClass,
                OptimizationDeformHostNames.ACTION_PACK_GET_EDIT_MODE,
                "()L" + EDIT_MODE_MAIN_OWNER + ";",
                objUnary);
        actionPackGetSelected = HostHandles.virtual(
                actionPackClass, OptimizationDeformHostNames.ACTION_PACK_GET_SELECTED, "()Ljava/util/List;", objUnary);
        actionPackQIsAbstract =
                isAbstractVirtualMethod(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_Q_IS_ABSTRACT);
        actionPackGetQ = actionPackQIsAbstract
                ? null
                : tryOptionalVirtual(
                        actionPackBaseClass,
                        OptimizationDeformHostNames.ACTION_PACK_GET_Q,
                        "()Ljava/util/List;",
                        objUnary);
        actionPackGetS = tryOptionalVirtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_S, "()Ljava/util/List;", objUnary);
        actionPackGetU = tryOptionalVirtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_U, "()Ljava/util/List;", objUnary);
        actionPackGetF = HostHandles.virtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_F, "()Ljava/util/List;", objUnary);
        actionPackGetG = HostHandles.virtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_G, "()Ljava/util/List;", objUnary);
        actionPackGetW = tryOptionalVirtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_W, "()Ljava/util/Set;", objUnary);
        actionPackGetXSet = tryOptionalVirtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_X_SET, "()Ljava/util/Set;", objUnary);
        actionPackGetK = tryOptionalVirtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_K, "()Ljava/util/List;", objUnary);
        actionPackGetD = tryOptionalVirtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_D, "()Ljava/util/List;", objUnary);
        actionPackGetLList = tryOptionalVirtual(
                actionPackBaseClass,
                OptimizationDeformHostNames.ACTION_PACK_GET_L_LIST,
                "()Ljava/util/List;",
                objUnary);
        actionPackGetAm = tryOptionalMethodReturnType(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_AM, objUnary);
        actionPackGetL = HostHandles.virtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_L, "()Z", boolUnary);
        actionPackGetM = HostHandles.virtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_M, "()Z", boolUnary);
        actionPackGetP = tryOptionalVirtual(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_P, "()Z", boolUnary);
        kotlinLazyClass = tryOptionalLoad(loader, "kotlin/Lazy");
        lazyIsInitialized = kotlinLazyClass == null
                ? null
                : tryOptionalInterface(kotlinLazyClass, "isInitialized", "()Z", boolUnary);
        actionPackLazyEField =
                tryOptionalField(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_LAZY_E_FIELD);
        actionPackLazyGField =
                tryOptionalField(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_LAZY_G_FIELD);
        actionPackLazyIField =
                tryOptionalField(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_LAZY_I_FIELD);
        actionPackLazyQField =
                tryOptionalField(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_LAZY_Q_FIELD);
        actionPackLazyAField =
                tryOptionalField(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_LAZY_A_FIELD);
        actionPackLazyBField =
                tryOptionalField(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_LAZY_B_FIELD);

        final Class<?> overlayViewClass = HostHandles.load(
                loader, WarpDeformEditTarget.hostValue(version, WarpDeformEditTarget.OVERLAY_VIEW_OWNER_VALUE));
        overlayViewGetModelingView = tryOptionalVirtual(
                overlayViewClass,
                OptimizationDeformHostNames.OVERLAY_VIEW_GET_MODELING_VIEW,
                "()L" + CE_MODELING_VIEW_OWNER + ";",
                objUnary);
        overlayViewGetCompletePack = tryOptionalVirtual(
                overlayViewClass,
                OptimizationDeformHostNames.OVERLAY_VIEW_GET_COMPLETE_PACK,
                "()L" + COMPLETE_PACK_OWNER + ";",
                objUnary);
        overlayViewGetModel = tryOptionalVirtual(
                overlayViewClass,
                OptimizationDeformHostNames.OVERLAY_VIEW_GET_MODEL,
                "()L" + CMODEL_OWNER + ";",
                objUnary);
        if (legacyOverlayModel) {
            jViewGetModelingView = overlayViewGetModelingView;
            actionPackGetDeformers = HostHandles.virtual(
                    actionPackBaseClass,
                    OptimizationDeformHostNames.ACTION_PACK_BASE_DEFORMERS_METHOD,
                    "()Ljava/util/List;",
                    objUnary);
        } else {
            jViewGetModelingView = null;
            actionPackGetDeformers = tryOptionalVirtual(
                    actionPackClass,
                    OptimizationDeformHostNames.ACTION_PACK_GET_DEFORMERS,
                    "()Ljava/util/List;",
                    objUnary);
        }

        entitySetEnabled = HostHandles.virtual(entityClass, "setEnabled", "(Z)V", setBool);
        entityGetEnabled = HostHandles.virtual(entityClass, "getEnabled", "()Z", boolUnary);
        entityGetParent = HostHandles.virtual(
                entityClass, "getParentEntity", "()L" + WarpDeformEditTarget.GENTITY_OWNER + ";", objUnary);
        sceneGraphSetVolatile = HostHandles.virtual(
                sceneGraphClass, "setVolatile", "(L" + WarpDeformEditTarget.GENTITY_OWNER + ";)V", setObj);
        sceneGraphWillRenderField = tryOptionalField(sceneGraphClass, "volatileEntities_willRender");
        final MethodHandle[] renderSystemHandles = resolveRenderSystemImmediateHandles(modelingViewClass, objUnary);
        modelingViewGetRenderSystem = renderSystemHandles[0];
        renderSystemGetImmediateDrawer = renderSystemHandles[1];
        final Class<?> immediateDrawerClass = tryOptionalLoad(loader, IMMEDIATE_DRAWER_OWNER);
        final Class<?> immediatePoolClass = tryOptionalLoad(loader, IMMEDIATE_POOL_OWNER);
        final Class<?> immediateItemClass = tryOptionalLoad(loader, IMMEDIATE_DRAWER_ITEM_OWNER);
        immediateDrawerPoolsField = tryOptionalField(immediateDrawerClass, IMMEDIATE_POOLS_FIELD);
        immediatePoolActiveMapField = tryOptionalField(immediatePoolClass, IMMEDIATE_POOL_ACTIVE_MAP_FIELD);
        immediateItemGetEntity = tryOptionalInterface(
                immediateItemClass,
                IMMEDIATE_ITEM_ENTITY_METHOD,
                "()L" + WarpDeformEditTarget.GENTITY_OWNER + ";",
                objUnary);
        simpleLinesEntityClass = tryOptionalLoad(loader, WarpDeformEditTarget.SIMPLE_LINES_ENTITY_OWNER);
        simplePointsEntityClass = tryOptionalLoad(loader, WarpDeformEditTarget.SIMPLE_POINTS_ENTITY_OWNER);
        simpleMeshEntityClass = tryOptionalLoad(loader, WarpDeformEditTarget.SIMPLE_MESH_ENTITY_OWNER);
        final Class<?> lineRendererClass = tryOptionalLoad(loader, WarpDeformEditTarget.GLINE_RENDERER_OWNER);
        final Class<?> pointRendererClass = tryOptionalLoad(loader, WarpDeformEditTarget.GPOINT_RENDERER_OWNER);
        simpleLinesGetLineRenderer = tryOptionalVirtual(
                simpleLinesEntityClass,
                GET_LINE_RENDERER_METHOD,
                "()L" + WarpDeformEditTarget.GLINE_RENDERER_OWNER + ";",
                objUnary);
        lineRendererGetLinePointCount =
                tryOptionalVirtual(lineRendererClass, GET_LINE_POINT_COUNT_METHOD, "()I", intUnary);
        simplePointsGetPointRenderer = tryOptionalVirtual(
                simplePointsEntityClass,
                GET_POINT_RENDERER_METHOD,
                "()L" + WarpDeformEditTarget.GPOINT_RENDERER_OWNER + ";",
                objUnary);
        pointRendererGetPointCount = tryOptionalVirtual(pointRendererClass, GET_POINT_COUNT_METHOD, "()I", intUnary);
        simpleMeshGetContainer = tryOptionalVirtual(
                simpleMeshEntityClass,
                GET_MESH_CONTAINER_METHOD,
                "()L" + WarpDeformEditTarget.GMESH_CONTAINER_OWNER + ";",
                objUnary);
        meshBaseGetIndexCount = tryOptionalVirtual(meshBaseClass, GET_INDEX_COUNT_METHOD, "()I", intUnary);
        artMeshSelectionDrawGetMesh =
                tryOptionalVirtual(selectionDrawMeshClass, "getArtMesh", "()L" + ART_MESH_OWNER + ";", objUnary);
        meshSourceGetSelection = tryOptionalVirtual(
                artMeshSourceClass, "getSelection", "()L" + ART_MESH_SELECTION_OWNER + ";", objUnary);
        final MethodType drawUpdateType = MethodType.methodType(void.class, Object.class, Object.class, boolean.class);
        final String drawUpdateDesc = "(L" + actionPackOwner + ";Z)V";
        warpDrawUpdate = HostHandles.virtual(warpDrawClass, "update", drawUpdateDesc, drawUpdateType);
        rotNormalDrawUpdate = HostHandles.virtual(rotDrawNormalClass, "update", drawUpdateDesc, drawUpdateType);
        rotBoneDrawUpdate = HostHandles.virtual(rotDrawBoneClass, "update", drawUpdateDesc, drawUpdateType);

        final EditSubtreeCompiledAccessors.HostOps compiled = EditSubtreeCompiledAccessors.tryCompile(loader);
        acc = compiled != null ? compiled : EditSubtreeCompiledAccessors.fallback(this);
    }

    /** Resolves all reviewed host handles against {@code loader}, failing closed when absent. */
    static EditSubtreeHandles resolve(final ClassLoader loader) throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        final UpdaterMatch updater = findUpdaterMatch(loader);
        return new EditSubtreeHandles(loader, updater);
    }

    private static UpdaterMatch findUpdaterMatch(final ClassLoader loader) throws ReflectiveOperationException {
        final Set<String> tried = new HashSet<>();
        for (final ModelUpdateTargetTable.Row row : ModelUpdateTargetTable.all()) {
            final String key = row.updater()
                    + '|'
                    + row.updateContext()
                    + '|'
                    + row.contextParam()
                    + '|'
                    + row.conflictPolygonFlag();
            if (!tried.add(key)) {
                continue;
            }
            try {
                final Class<?> upd = HostHandles.load(loader, row.updater());
                final Class<?> ctx = HostHandles.load(loader, row.updateContext());
                final Class<?> param = HostHandles.load(loader, row.contextParam());
                final String coreDesc = "(L"
                        + CMODEL_OWNER
                        + ";Ljava/util/List;L"
                        + row.updateContext()
                        + ";L"
                        + CE_VIEW_OWNER
                        + ";L"
                        + row.contextParam()
                        + ";)V";
                HostHandles.virtual(
                        upd,
                        OptimizationDeformHostNames.UPD_METHOD_A,
                        coreDesc,
                        MethodType.methodType(
                                void.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class));
                return new UpdaterMatch(row, upd, ctx, param);
            } catch (ReflectiveOperationException ignored) {
                // Continue probing the remaining reviewed host generations.
            }
        }
        throw new ReflectiveOperationException("No reviewed updater build matched classloader " + loader);
    }

    private record MorphTargetBinding(
            HostHandles.HostField instanceField,
            MethodHandle apply,
            HostHandles.HostField evaluatorInstanceField,
            MethodHandle evaluator) {}

    private static MorphTargetBinding resolveMorphTarget(final ClassLoader loader, final String version) {
        final java.util.Map<String, String> values =
                TargetClassTable.values(WarpDeformEditTarget.TARGET_TABLE, version);
        final String[] owners = {
            values.get(WarpDeformEditTarget.MORPH_C_OWNER_VALUE),
            values.get(WarpDeformEditTarget.MORPH_Y_OWNER_VALUE),
            values.get(WarpDeformEditTarget.MORPH_X_OWNER_VALUE),
        };
        for (final String owner : owners) {
            if (owner == null || owner.isBlank()) {
                continue;
            }
            try {
                final Class<?> cls = HostHandles.load(loader, owner);
                final HostHandles.HostField instanceField = HostHandles.field(cls, SINGLETON_FIELD);
                final MethodHandle apply = HostHandles.virtual(
                        cls,
                        OptimizationDeformHostNames.APPLY,
                        "(L" + AC_CONTROLLABLE_OWNER + ";Ljava/util/List;)V",
                        MethodType.methodType(void.class, Object.class, Object.class, Object.class));
                final MorphTargetBinding evaluator = resolveMorphConstraintEvaluator(loader, owner);
                return new MorphTargetBinding(
                        instanceField,
                        apply,
                        evaluator == null ? null : evaluator.instanceField(),
                        evaluator == null ? null : evaluator.evaluator());
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Probe older morph-target owner names across host releases.
            }
        }
        return null;
    }

    private static MorphTargetBinding resolveMorphConstraintEvaluator(
            final ClassLoader loader, final String morphOwner) {
        try {
            final Class<?> inner = HostHandles.load(loader, morphOwner + OptimizationDeformHostNames.INNER);
            final HostHandles.HostField instanceField = HostHandles.field(inner, SINGLETON_FIELD);
            final MethodHandle mh = HostHandles.virtual(
                    inner,
                    OptimizationDeformHostNames.INNER_METHOD_A,
                    "(Ljava/util/List;Ljava/util/List;)Ljava/lang/Float;",
                    MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
            return new MorphTargetBinding(null, null, instanceField, mh);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static Class<?> tryOptionalLoad(final ClassLoader loader, final String owner) {
        try {
            return HostHandles.load(loader, owner);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    Object appSettingInstance() throws Throwable {
        return (Object) getAppSetting.invokeExact();
    }

    Object formAnimTInstance() throws Throwable {
        return (Object) getFormAnimation.invokeExact();
    }

    Object appArtMeshInstance() {
        return readOptionalStaticField(appArtMeshField);
    }

    private static Object tryStaticField(final Class<?> owner, final String fieldName) {
        return readOptionalStaticField(tryOptionalField(owner, fieldName));
    }

    private static Object readOptionalStaticField(final HostHandles.HostField field) {
        if (field == null) {
            return null;
        }
        try {
            return field.get(null);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static HostHandles.HostField tryOptionalField(final Class<?> owner, final String fieldName) {
        if (owner == null) {
            return null;
        }
        try {
            return HostHandles.field(owner, fieldName);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static boolean isAbstractVirtualMethod(final Class<?> owner, final String methodName) {
        if (owner == null) {
            return false;
        }
        try {
            return java.lang.reflect.Modifier.isAbstract(
                    ReflectAccess.publicMethod(owner, methodName).getModifiers());
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return false;
        }
    }

    private static MethodHandle tryOptionalVirtual(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape) {
        if (owner == null) {
            return null;
        }
        try {
            return HostHandles.virtual(owner, name, descriptor, shape);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static MethodHandle tryOptionalInterface(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape) {
        return tryOptionalVirtual(owner, name, descriptor, shape);
    }

    private static MethodHandle tryOptionalMethodReturnType(
            final Class<?> owner, final String name, final MethodType shape) {
        if (owner == null) {
            return null;
        }
        try {
            final java.lang.reflect.Method method = ReflectAccess.publicMethod(owner, name);
            final String desc = "()L" + method.getReturnType().getName().replace('.', '/') + ";";
            return HostHandles.virtual(owner, name, desc, shape);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static MethodHandle[] resolveModelingViewSettingHandles(
            final Class<?> modelingViewClass,
            final MethodType objUnary,
            final MethodType boolUnary,
            final MethodType floatUnary) {
        final MethodHandle devGetter = tryOptionalMethodReturnType(modelingViewClass, "getDevelopSetting", objUnary);
        MethodHandle devGetC = null;
        if (devGetter != null) {
            try {
                final Class<?> ret = ReflectAccess.publicMethod(modelingViewClass, "getDevelopSetting")
                        .getReturnType();
                devGetC = tryOptionalVirtual(ret, OptimizationDeformHostNames.DEV_GET_C, "()Z", boolUnary);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        final MethodHandle appGetter = tryOptionalMethodReturnType(modelingViewClass, "getAppearanceSetting", objUnary);
        MethodHandle appGetA = null;
        MethodHandle appGetD = null;
        if (appGetter != null) {
            try {
                final Class<?> ret = ReflectAccess.publicMethod(modelingViewClass, "getAppearanceSetting")
                        .getReturnType();
                appGetA = tryOptionalVirtual(ret, OptimizationDeformHostNames.APP_GET_A, "()Z", boolUnary);
                appGetD = tryOptionalVirtual(ret, OptimizationDeformHostNames.APP_GET_D, "()F", floatUnary);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        return new MethodHandle[] {devGetter, devGetC, appGetter, appGetA, appGetD};
    }

    private static MethodHandle[] resolveRenderSystemImmediateHandles(
            final Class<?> modelingViewClass, final MethodType objUnary) {
        final MethodHandle renderSystemGetter =
                tryOptionalMethodReturnType(modelingViewClass, GET_RENDER_SYSTEM_METHOD, objUnary);
        MethodHandle immediateGetter = null;
        if (renderSystemGetter != null) {
            try {
                final Class<?> renderSystemClass = ReflectAccess.publicMethod(
                                modelingViewClass, GET_RENDER_SYSTEM_METHOD)
                        .getReturnType();
                immediateGetter = tryOptionalVirtual(
                        renderSystemClass,
                        RENDER_SYSTEM_IMMEDIATE_METHOD,
                        "()L" + IMMEDIATE_DRAWER_OWNER + ";",
                        objUnary);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
        }
        return new MethodHandle[] {renderSystemGetter, immediateGetter};
    }

    private static Object resolveDefaultCopyInfo(final Class<?> copyInfoClass, final Class<?> copyModeClass) {
        if (copyInfoClass == null || copyModeClass == null) {
            return null;
        }
        try {
            final Object modeA =
                    HostHandles.field(copyModeClass, SINGLETON_FIELD).get(null);
            final java.lang.reflect.Constructor<?> ctor =
                    ReflectAccess.publicConstructor(copyInfoClass, copyModeClass, boolean.class);
            return ctor.newInstance(modeA, false);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    @FunctionalInterface
    private interface LazyReader {
        Object read() throws Throwable;
    }

    /** Defers a host static read until runtime so class initialization cannot cache translations early. */
    static final class LazyValue {
        private final LazyReader reader;
        private volatile Object value;
        private volatile boolean resolved;

        private LazyValue(final LazyReader reader) {
            this.reader = Objects.requireNonNull(reader, "reader");
        }

        static LazyValue required(final String label, final LazyReader reader) {
            return new LazyValue(() -> Objects.requireNonNull(reader.read(), label));
        }

        static LazyValue nullable(final LazyReader reader) {
            return new LazyValue(reader);
        }

        static LazyValue missing() {
            return new LazyValue(() -> null);
        }

        Object get() throws Throwable {
            if (!resolved) {
                synchronized (this) {
                    if (!resolved) {
                        value = reader.read();
                        resolved = true;
                    }
                }
            }
            return value;
        }
    }

    /** Queries {@code MethodHandle} safely using {@code invokeExact} under the private lookup. */
    static long packColorRgba(final EditSubtreeHandles h, final Object floatColor) {
        final int r = Float.floatToRawIntBits(h.acc.colorGetR(floatColor));
        final int g = Float.floatToRawIntBits(h.acc.colorGetG(floatColor));
        final int b = Float.floatToRawIntBits(h.acc.colorGetB(floatColor));
        final int a = Float.floatToRawIntBits(h.acc.colorGetA(floatColor));
        return HashMix64.mixRgba(r, g, b, a);
    }

    static long packCColorRgba(final EditSubtreeHandles h, final Object color) throws Throwable {
        if (color == null) {
            return 0L;
        }
        final int r = Float.floatToRawIntBits((float) h.colorGetRed.invokeExact(color));
        final int g = Float.floatToRawIntBits((float) h.colorGetGreen.invokeExact(color));
        final int b = Float.floatToRawIntBits((float) h.colorGetBlue.invokeExact(color));
        final int a = Float.floatToRawIntBits((float) h.colorGetAlpha.invokeExact(color));
        return HashMix64.mixRgba(r, g, b, a);
    }

    static boolean sameFloatColor(
            final float r,
            final float g,
            final float b,
            final float a,
            final Object other,
            final EditSubtreeHandles h) {
        return Float.floatToRawIntBits(r) == Float.floatToRawIntBits(h.acc.colorGetR(other))
                && Float.floatToRawIntBits(g) == Float.floatToRawIntBits(h.acc.colorGetG(other))
                && Float.floatToRawIntBits(b) == Float.floatToRawIntBits(h.acc.colorGetB(other))
                && Float.floatToRawIntBits(a) == Float.floatToRawIntBits(h.acc.colorGetA(other));
    }
}
