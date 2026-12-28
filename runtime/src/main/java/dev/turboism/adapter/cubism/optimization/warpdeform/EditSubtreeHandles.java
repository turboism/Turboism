package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostHandleBinder;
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
    static final String CPARAM_SET_OWNER = "com/live2d/cubism/doc/model/param/CParameterSet";
    static final String CPARAM_OWNER = "com/live2d/cubism/doc/model/param/CParameter";
    static final String CPARAM_SRC_OWNER = "com/live2d/cubism/doc/model/param/CParameterSource";
    static final String CPARAM_GUID_OWNER = "com/live2d/type/CParameterGuid";
    static final String AC_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformer";
    static final String AC_DEFORMER_SOURCE_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerSource";
    static final String AC_DEFORMER_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerForm";
    static final String AC_CONTROLLABLE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllable";
    static final String AC_CONTROLLABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    static final String AC_FORM_OWNER = "com/live2d/cubism/doc/model/ACForm";
    static final String ROT_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformer";
    static final String CPART_OWNER = "com/live2d/cubism/doc/model/parts/CPart";
    static final String CPART_SOURCE_OWNER = "com/live2d/cubism/doc/model/parts/CPartSource";
    static final String CPART_GUID_OWNER = "com/live2d/type/CPartGuid";
    static final String GLUE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlue";
    static final String GLUE_SOURCE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueSource";
    static final String GLUE_FORM_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueForm";
    static final String AC_AFFECTER_OWNER = "com/live2d/cubism/doc/model/affecter/ACAffecter";
    static final String DEFORMER_GUID_OWNER = "com/live2d/type/CDeformerGuid";
    static final String DRAWABLE_GUID_OWNER = "com/live2d/type/CDrawableGuid";
    static final String COORD_TYPE_OWNER = "com/live2d/doc/CoordType";
    static final String CFLOAT_COLOR_OWNER = "com/live2d/type/CFloatColor";
    static final String KEYFORM_GRID_SOURCE_OWNER = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";
    static final String MORPH_SET_OWNER = "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTargetSet";
    static final String EXT_MORPH_SET_OWNER =
            "com/live2d/cubism/doc/model/morphTarget/extendedInterpolation/ExtendedKeyFormMorphTargetSet";
    static final String ICOPYABLE_OWNER = "com/live2d/core/ICopyable";
    static final String IBLENDABLE_OWNER = "com/live2d/core/IBlendable";

    private static final String HOST_BINDINGS = "edit-subtree";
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
            HostHandleBinder binder,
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
        final HostHandleBinder binder = updater.binder();

        modelingViewClass = binder.loadClass("modelingView");
        formAnimViewClass = binder.optionalClass("formAnimView");
        modelingDocClass = binder.loadClass("modelingDoc");
        editModeClass = binder.loadClass("editMode");
        editModeMainClass = binder.loadClass("editModeMain");
        deformerGuidClass = binder.loadClass("deformerGuid");
        drawableGuidClass = binder.loadClass("drawableGuid");
        actionPackClass = binder.loadClass("actionPack");
        final Class<?> actionPackBaseClass = binder.loadClass("actionPackBase");
        warpDeformerClass = binder.loadClass("warpDeformer");
        rotDeformerClass = binder.loadClass("rotDeformer");
        artMeshClass = binder.loadClass("artMesh");
        glueClass = binder.loadClass("glue");
        this.artMeshSelectionClass = binder.optionalClass("artMeshSelection");
        warpDrawClass = binder.loadClass("warpDraw");
        rotDrawNormalClass = binder.loadClass("rotDrawNormal");
        rotDrawBoneClass = binder.loadClass("rotDrawBone");

        conflictPolygonFlag = updater.row().conflictPolygonFlag();
        legacyOverlayModel = WarpDeformEditTarget.hostFlag(version, WarpDeformEditTarget.LEGACY_OVERLAY_MODEL_FLAG);

        // Cubism must select its user data directory before an edit or draw callback reads settings.
        getAppSetting = binder.getter("appSettingInstance", SINGLETON_GETTER);
        getFormAnimation = binder.getter("formAnimInstance", SINGLETON_GETTER);
        try {
            final HostHandles.HostField updaterField = binder.field(updater.updaterClass(), "updaterField");
            final HostHandles.HostField warpOField = binder.field("warpOField");
            final HostHandles.HostField defGuidCompanionField = binder.field("defGuidCompanionField");
            final MethodHandle emptyDeformerGuidGetter = binder.virtual("emptyDeformerGuidGetter", objUnary);
            final HostHandles.HostField coordCompanionField = binder.field("coordCompanionField");
            final MethodHandle canvasCoordTypeGetter = binder.virtual("canvasCoordTypeGetter", objUnary);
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
            rotModeAutoField = binder.field("rotModeAutoField");
            rotModeBoneField = binder.field("rotModeBoneField");
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("Failed loading singleton/enum constants", failure);
        }

        if (WarpDeformEditTarget.hostFlag(version, WarpDeformEditTarget.SUPPORTS_SUBSET_AFFECTERS_FLAG)) {
            updaterUpdateAffectersSubset = binder.virtual(
                    updater.updaterClass(),
                    "updaterUpdateAffectersSubset",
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
        updaterOptimizeUpdateParam = binder.virtual(updater.updaterClass(), "updaterOptimizeUpdateParam", boolUnary);

        updCtxGetSubDivision = binder.virtual(updater.updateContextClass(), "updCtxGetSubDivision", boolUnary);
        updCtxGetSubParam = binder.optionalVirtual(updater.updateContextClass(), "updCtxGetSubParam", objUnary);
        updCtxGetBoolA = binder.virtual(updater.updateContextClass(), "updCtxGetBoolA", boolUnary);
        updCtxGetBoolF = binder.virtual(updater.updateContextClass(), "updCtxGetBoolF", boolUnary);
        updCtxGetGlueIntensity = binder.virtual(updater.updateContextClass(), "updCtxGetGlueIntensity", floatUnary);
        updCtxGetSelection = binder.optionalVirtual(updater.updateContextClass(), "updCtxGetSelection", objUnary);

        modelGetAllDeformers = binder.virtual("modelGetAllDeformers", objUnary);
        modelGetAllArtMeshes = binder.virtual("modelGetAllArtMeshes", objUnary);
        modelGetAllParts = binder.virtual("modelGetAllParts", objUnary);
        modelGetAllAliases = binder.optionalVirtual("modelGetAllAliases", objUnary);
        modelGetAllArtPaths = binder.virtual("modelGetAllArtPaths", objUnary);
        modelGetAllAffecters = binder.virtual("modelGetAllAffecters", objUnary);
        modelGetAllDrawables = binder.virtual("modelGetAllDrawables", objUnary);
        modelGetParameterSet = binder.virtual("modelGetParameterSet", objUnary);
        modelGetSource = binder.virtual("modelGetSource", objUnary);
        modelGetDeformer =
                binder.virtual("modelGetDeformer", MethodType.methodType(Object.class, Object.class, Object.class));
        modelGetDrawable =
                binder.virtual("modelGetDrawable", MethodType.methodType(Object.class, Object.class, Object.class));
        modelGetOpacity = binder.virtual("modelGetOpacity", floatUnary);
        modelGetBaseColor = binder.virtual("modelGetBaseColor", objUnary);
        modelGetRenderType = binder.virtual("modelGetRenderType", objUnary);
        modelGetZOffset = binder.virtual("modelGetZOffset", floatUnary);
        modelGetSubDivisionEnabled = binder.virtual("modelGetSubDivisionEnabled", boolUnary);
        modelGetSyncPartVis = binder.virtual("modelGetSyncPartVis", boolUnary);
        modelGetLastUpdatedTime =
                binder.virtual("modelGetLastUpdatedTime", MethodType.methodType(long.class, Object.class));
        modelSetLastUpdatedTime =
                binder.virtual("modelSetLastUpdatedTime", MethodType.methodType(void.class, Object.class, long.class));
        modelSourceIsEditing = binder.virtual("modelSourceIsEditing", boolUnary);

        paramSetGetUpdateVersion = binder.virtual("paramSetGetUpdateVersion", intUnary);
        paramSetGetParameters = binder.virtual("paramSetGetParameters", objUnary);
        paramGetValue = binder.virtual("paramGetValue", floatUnary);
        paramGetGuid = binder.optionalVirtual("paramGetGuid", objUnary);
        paramGetSource = binder.optionalVirtual("paramGetSource", objUnary);
        paramSourceGetGuid = binder.optionalVirtual("paramSourceGetGuid", objUnary);
        paramSourceGetMaxValue = binder.optionalVirtual("paramSourceGetMaxValue", floatUnary);

        viewGetDoc = binder.virtual("viewGetDoc", objUnary);
        viewGetEditMode = binder.virtual("viewGetEditMode", objUnary);
        completePackGetCurrentViewContext = binder.optionalVirtual("completePackGetCurrentViewContext", objUnary);
        completePackGetMainViewPanel = binder.optionalVirtual("completePackGetMainViewPanel", objUnary);
        glPanelGetWidth = binder.optionalVirtual("glPanelGetWidth", intUnary);
        glPanelGetHeight = binder.optionalVirtual("glPanelGetHeight", intUnary);
        modelingViewGetSceneGraph = binder.virtual("modelingViewGetSceneGraph", objUnary);
        modelingViewIsDeformerVisible = binder.virtual("modelingViewIsDeformerVisible", boolUnary);
        modelingViewIsDrawableLocked = binder.optionalVirtual("modelingViewIsDrawableLocked", boolUnary);
        modelingViewIsDrawableEditable = binder.optionalVirtual("modelingViewIsDrawableEditable", boolUnary);
        modelingViewIsBoundingBoxVisible = binder.optionalVirtual("modelingViewIsBoundingBoxVisible", boolUnary);
        modelingViewIsGridVisible = binder.optionalVirtual("modelingViewIsGridVisible", boolUnary);
        modelingViewIsControllerVisible = binder.optionalVirtual("modelingViewIsControllerVisible", boolUnary);
        modelingViewGetDevelopSetting = binder.optionalVirtual("modelingViewGetDevelopSetting", objUnary);
        developSettingGetC = binder.optionalVirtual("developSettingGetC", boolUnary);
        modelingViewGetAppearanceSetting = binder.optionalVirtual("modelingViewGetAppearanceSetting", objUnary);
        appearanceSettingGetA = binder.optionalVirtual("appearanceSettingGetA", boolUnary);
        appearanceSettingGetD = binder.optionalVirtual("appearanceSettingGetD", floatUnary);
        modelingViewGetOptionOrNull = null;
        modelingViewGetCameraManager = binder.virtual("modelingViewGetCameraManager", objUnary);
        modelingViewGetLastActionPack = binder.virtual("modelingViewGetLastActionPack", objUnary);
        cameraGetScale = binder.virtual("cameraGetScale", floatUnary);
        cameraGetWrapper = binder.optionalVirtual("cameraGetWrapper", objUnary);
        cameraWrapperGetLookAt = binder.optionalVirtual("cameraWrapperGetLookAt", objUnary);
        vec3GetX = binder.optionalVirtual("vec3GetX", floatUnary);
        vec3GetY = binder.optionalVirtual("vec3GetY", floatUnary);
        vec3GetZ = binder.optionalVirtual("vec3GetZ", floatUnary);
        final HostHandles.HostField utilBField = binder.optionalField("utilBInstanceField");
        utilBInstance = LazyValue.nullable(() -> readOptionalStaticField(utilBField));
        utilBGetMousePos = binder.optionalVirtual("utilBGetMousePos", objUnary);
        pointGetX = binder.optionalVirtual("pointGetX", intUnary);
        pointGetY = binder.optionalVirtual("pointGetY", intUnary);
        appArtMeshField = binder.optionalField("appArtMeshField");
        artMeshSettingGetShowPoint = binder.optionalVirtual("artMeshSettingGetShowPoint", boolUnary);
        canvasSettingGetShowPopupHovering = binder.optionalVirtual("canvasSettingGetShowPopupHovering", boolUnary);
        editModeIsEditing = binder.virtual("editModeIsEditing", boolUnary);
        editModeMainGetSelector = binder.virtual("editModeMainGetSelector", objUnary);
        selectorGetSelectedObjects = binder.virtual("selectorGetSelectedObjects", objUnary);
        selectorGetSelectedCount = binder.virtual("selectorGetSelectedCount", intUnary);
        selectorGetHoveringObject = binder.virtual("selectorGetHoveringObject", objUnary);
        selectionGetGuid = binder.virtual("selectionGetGuid", objUnary);
        selectorIsSelected =
                binder.virtual("selectorIsSelected", MethodType.methodType(boolean.class, Object.class, Object.class));
        controllableGetSource = binder.virtual("controllableGetSource", objUnary);
        controllableSourceGetTargetGuid = binder.virtual("controllableSourceGetTargetGuid", objUnary);
        controllableSourceGetParent = binder.optionalVirtual("controllableSourceGetParent", objUnary);
        controllableSourceGetParentGuid = binder.optionalVirtual("controllableSourceGetParentGuid", objUnary);

        appSettingGetDraw = binder.virtual("appSettingGetDraw", objUnary);
        drawSettingGetOptimizeArtMesh = binder.virtual("drawSettingGetOptimizeArtMesh", boolUnary);
        appSettingGetGui = binder.optionalVirtual("appSettingGetGui", objUnary);
        guiSettingGetWarning = binder.optionalVirtual("guiSettingGetWarning", objUnary);
        warningIsVisibleMask = binder.optionalVirtual("warningIsVisibleMask", boolUnary);
        warningIsBlendMode = binder.optionalVirtual("warningIsBlendMode", boolUnary);
        appSettingGetCanvas = binder.virtual("appSettingGetCanvas", objUnary);
        canvasSettingGetHideSelected = binder.virtual("canvasSettingGetHideSelected", boolUnary);
        appSettingGetDeformer = binder.virtual("appSettingGetDeformer", objUnary);
        deformerSettingGetRotDeformer = binder.virtual("deformerSettingGetRotDeformer", objUnary);
        rotSettingGetMode = binder.virtual("rotSettingGetMode", objUnary);
        appSettingGetDev = binder.virtual("appSettingGetDev", objUnary);
        devSettingGetShowChildUnderWarp = binder.virtual("devSettingGetShowChildUnderWarp", boolUnary);
        devSettingGetHighLightDeformerChild = binder.optionalVirtual("devSettingGetHighLightDeformerChild", boolUnary);
        warpOIsCtrlChildMode = binder.virtual("warpOIsCtrlChildMode", boolUnary);
        formAnimIsActive = binder.virtual(
                "formAnimIsActive", MethodType.methodType(boolean.class, Object.class, Object.class, Object.class));

        final HostHandles.HostField morphInstField = binder.optionalField("morphTargetInstanceField");
        final MethodHandle morphApplyHandle = binder.optionalVirtual(
                "morphTargetApply", MethodType.methodType(void.class, Object.class, Object.class, Object.class));
        final HostHandles.HostField morphEvalInstField = binder.optionalField("morphConstraintEvalInstanceField");
        final MethodHandle morphEvalHandle = binder.optionalVirtual(
                "morphConstraintEval", MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
        morphTargetInstance = morphInstField == null || morphApplyHandle == null
                ? LazyValue.missing()
                : LazyValue.required("morph target singleton", () -> morphInstField.get(null));
        morphTargetApply = morphInstField == null ? null : morphApplyHandle;
        morphConstraintEvalInstance = morphEvalInstField == null || morphEvalHandle == null
                ? LazyValue.missing()
                : LazyValue.required("morph evaluator singleton", () -> morphEvalInstField.get(null));
        morphConstraintEval = morphEvalInstField == null ? null : morphEvalHandle;
        final HostHandles.HostField morphUtilsInstField = binder.optionalField("morphTargetUtilsInstanceField");
        morphTargetUtilsInstance = LazyValue.nullable(() -> readOptionalStaticField(morphUtilsInstField));
        morphTargetUseExtended = binder.optionalVirtual(
                "morphTargetUseExtended", MethodType.methodType(boolean.class, Object.class, Object.class));
        final HostHandles.HostField keyFormMorphCompField = binder.optionalField("keyFormMorphCompanionField");
        keyFormMorphCompanion = LazyValue.nullable(() -> readOptionalStaticField(keyFormMorphCompField));
        morphTargetResolveBaseForm =
                binder.optionalVirtual("morphTargetResolveBaseForm", setObj.changeReturnType(Object.class));
        morphTargetSetGetList = binder.optionalVirtual(
                "morphTargetSetGetList", MethodType.methodType(Object.class, Object.class, Object.class));
        morphTargetSetGetConstraintSet = binder.optionalVirtual("morphTargetSetGetConstraintSet", objUnary);
        morphTargetConstraintGetByParam = binder.optionalVirtual(
                "morphTargetConstraintGetByParam", MethodType.methodType(Object.class, Object.class, Object.class));
        morphItemGetParameterGuid = binder.optionalVirtual("morphItemGetParameterGuid", objUnary);
        morphItemGetKeyValue = binder.optionalVirtual("morphItemGetKeyValue", objUnary);
        morphItemGetKeyform = binder.optionalVirtual("morphItemGetKeyform", objUnary);

        final HostHandles.HostField copyModeAField = binder.optionalField("copyModeAField");
        final MethodHandle copyInfoCtor = binder.optionalConstruct(
                "copyInfoCtor", MethodType.methodType(Object.class, Object.class, boolean.class));
        copyInfoDefault = LazyValue.nullable(() -> resolveDefaultCopyInfo(copyModeAField, copyInfoCtor));
        controllableGetPreDeformForm = binder.optionalVirtual("controllableGetPreDeformForm", objUnary);
        controllableGetPreClampMorphedForm = binder.optionalVirtual("controllableGetPreClampMorphedForm", objUnary);
        controllableSetPreClampMorphedForm = binder.optionalVirtual("controllableSetPreClampMorphedForm", setObj);

        deformerGetGuid = binder.virtual("deformerGetGuid", objUnary);
        deformerGetTargetGuid = binder.virtual("deformerGetTargetGuid", objUnary);
        deformerGetSource = binder.virtual("deformerGetSource", objUnary);
        deformerGetDirtyDeformedForm = binder.virtual("deformerGetDirtyDeformedForm", boolUnary);
        deformerSetDirtyDeformedForm = binder.virtual("deformerSetDirtyDeformedForm", setBool);
        deformerGetInterpolatedForm = binder.virtual("deformerGetInterpolatedForm", objUnary);
        deformerGetDeformedForm = binder.virtual("deformerGetDeformedForm", objUnary);
        deformerGetAffectedForm = binder.optionalVirtual("deformerGetAffectedForm", objUnary);
        deformerGetCalculatedForm = binder.virtual("deformerGetCalculatedForm", objUnary);
        deformerGetAnimatedForm = binder.virtual("deformerGetAnimatedForm", objUnary);
        deformerGetLocalAnimatedForm = binder.virtual("deformerGetLocalAnimatedForm", objUnary);
        deformerGetCopiedUpdateVersion = binder.virtual("deformerGetCopiedUpdateVersion", intUnary);
        deformerIsParamOutsideHierarchy = binder.virtual("deformerIsParamOutsideHierarchy", boolUnary);
        deformerSetParamOutsideAnyParents = binder.virtual("deformerSetParamOutsideAnyParents", setBool);
        deformerGetCalcTotalScale = binder.virtual("deformerGetCalcTotalScale", floatUnary);
        deformerSetCalcTotalScale = binder.virtual("deformerSetCalcTotalScale", setFloat);
        deformerGetCalcTotalOpacity = binder.virtual("deformerGetCalcTotalOpacity", floatUnary);
        deformerSetCalcTotalOpacity = binder.virtual("deformerSetCalcTotalOpacity", setFloat);
        deformerGetCalcTotalMultiplyColor = binder.virtual("deformerGetCalcTotalMultiplyColor", objUnary);
        deformerGetCalcTotalScreenColor = binder.virtual("deformerGetCalcTotalScreenColor", objUnary);
        deformerGetCreateTransform = binder.virtual("deformerGetCreateTransform", objUnary);
        deformerTransformTestImpl = binder.virtual("deformerTransformTestImpl", setObj);
        deformerGetChildren = binder.virtual("deformerGetChildren", objUnary);
        warpDeformerSetDeformedForm = binder.optionalVirtual("warpDeformerSetDeformedForm", setObj);
        rotDeformerSetDeformedForm = binder.optionalVirtual("rotDeformerSetDeformedForm", setObj);

        sourceGetUpdateVersion = binder.virtual("sourceGetUpdateVersion", intUnary);
        sourceReinitInstance = binder.virtual("sourceReinitInstance", setObj);
        sourceGetKeyforms = binder.virtual("sourceGetKeyforms", objUnary);
        sourceGetDefaultKeyForm = binder.optionalVirtual("sourceGetDefaultKeyForm", objUnary);
        sourceGetExtKeyformGrid = binder.virtual("sourceGetExtKeyformGrid", objUnary);
        sourceGetKeyformGrid = binder.virtual("sourceGetKeyformGrid", objUnary);
        sourceGetCoordType = binder.virtual("sourceGetCoordType", objUnary);
        sourceGetMorphTargets = binder.virtual("sourceGetMorphTargets", objUnary);
        sourceGetMorphSet = binder.optionalVirtual("sourceGetMorphSet", objUnary);
        sourceGetExtMorphSet = binder.optionalVirtual("sourceGetExtMorphSet", objUnary);
        sourceIsVisibleHierarchy = binder.virtual("sourceIsVisibleHierarchy", boolUnary);
        rotSourceGetUseBoneUi = binder.virtual("rotSourceGetUseBoneUi", boolUnary);

        formGetEditVersion = binder.virtual("formGetEditVersion", intUnary);
        formGetSource = binder.optionalVirtual("formGetSource", objUnary);
        formIsParameterOutside = binder.optionalVirtual("formIsParameterOutside", boolUnary);
        formZero = binder.optionalVirtual("formZero", objUnary);
        formBlend = binder.optionalVirtual(
                "formBlend", MethodType.methodType(void.class, Object.class, Object.class, float.class));
        formPostBlend = binder.optionalVirtual("formPostBlend", voidUnary);
        formDeepCopy =
                binder.optionalVirtual("formDeepCopy", MethodType.methodType(Object.class, Object.class, Object.class));
        formReinit = binder.optionalVirtual(
                "formReinit", MethodType.methodType(void.class, Object.class, Object.class, Object.class));
        deformerFormInterpolate = binder.virtual(
                "deformerFormInterpolate",
                MethodType.methodType(void.class, Object.class, Object.class, Object.class, Object.class));
        deformerFormGetCoordType = binder.optionalVirtual("deformerFormGetCoordType", objUnary);
        deformerFormSetCoordType = binder.virtual("deformerFormSetCoordType", setObj);
        deformerFormGetOpacity = binder.virtual("deformerFormGetOpacity", floatUnary);
        deformerFormSetOpacity = binder.optionalVirtual("deformerFormSetOpacity", setFloat);
        deformerFormGetMultiplyColor = binder.virtual("deformerFormGetMultiplyColor", objUnary);
        deformerFormGetScreenColor = binder.virtual("deformerFormGetScreenColor", objUnary);
        warpFormGetPositions = binder.virtual("warpFormGetPositions", floatArrUnary);
        warpFormSetPositions = binder.optionalVirtual(
                "warpFormSetPositions", MethodType.methodType(void.class, Object.class, float[].class));
        rotFormGetOriginX = binder.virtual("rotFormGetOriginX", floatUnary);
        rotFormGetOriginY = binder.virtual("rotFormGetOriginY", floatUnary);
        rotFormGetAngle = binder.virtual("rotFormGetAngle", floatUnary);
        rotFormGetScale = binder.virtual("rotFormGetScale", floatUnary);
        rotFormSetOriginX = binder.optionalVirtual("rotFormSetOriginX", setFloat);
        rotFormSetOriginY = binder.optionalVirtual("rotFormSetOriginY", setFloat);
        rotFormSetAngle = binder.optionalVirtual("rotFormSetAngle", setFloat);
        rotFormSetScale = binder.optionalVirtual("rotFormSetScale", setFloat);
        rotFormIsReflectX = binder.virtual("rotFormIsReflectX", boolUnary);
        rotFormIsReflectY = binder.virtual("rotFormIsReflectY", boolUnary);
        rotFormSetReflectX = binder.optionalVirtual("rotFormSetReflectX", setBool);
        rotFormSetReflectY = binder.optionalVirtual("rotFormSetReflectY", setBool);

        floatColorGetR = binder.virtual("floatColorGetR", floatUnary);
        floatColorGetG = binder.virtual("floatColorGetG", floatUnary);
        floatColorGetB = binder.virtual("floatColorGetB", floatUnary);
        floatColorGetA = binder.virtual("floatColorGetA", floatUnary);
        floatColorSetR = binder.virtual("floatColorSetR", setFloat);
        floatColorSetG = binder.virtual("floatColorSetG", setFloat);
        floatColorSetB = binder.virtual("floatColorSetB", setFloat);
        floatColorSetA = binder.virtual("floatColorSetA", setFloat);
        floatColorClamp = binder.optionalVirtual("floatColorClamp", objUnary);
        colorGetRed = binder.virtual("colorGetRed", floatUnary);
        colorGetGreen = binder.virtual("colorGetGreen", floatUnary);
        colorGetBlue = binder.virtual("colorGetBlue", floatUnary);
        colorGetAlpha = binder.virtual("colorGetAlpha", floatUnary);

        meshIsInvisible = binder.optionalVirtual("meshIsInvisible", boolUnary);

        meshGetGuid = binder.virtual("meshGetGuid", objUnary);
        meshGetTargetGuid = binder.virtual("meshGetTargetGuid", objUnary);
        meshGetSource = binder.virtual("meshGetSource", objUnary);
        meshGetInterpolatedForm = binder.virtual("meshGetInterpolatedForm", objUnary);
        meshGetDeformedForm = binder.virtual("meshGetDeformedForm", objUnary);
        meshSetDeformedForm = binder.virtual("meshSetDeformedForm", setObj);
        meshGetAffectedForm = binder.virtual("meshGetAffectedForm", objUnary);
        meshSetAffectedForm = binder.virtual("meshSetAffectedForm", setObj);
        meshGetCalculatedForm = binder.virtual("meshGetCalculatedForm", objUnary);
        meshGetAnimatedForm = binder.virtual("meshGetAnimatedForm", objUnary);
        meshGetLocalAnimatedForm = binder.virtual("meshGetLocalAnimatedForm", objUnary);
        meshGetCopiedMeshVersion = binder.virtual("meshGetCopiedMeshVersion", intUnary);
        meshSetParamOutsideAnyParents = binder.virtual("meshSetParamOutsideAnyParents", setBool);
        meshGetDrawOrder = binder.virtual("meshGetDrawOrder", intUnary);
        meshGetContainer = binder.virtual("meshGetContainer", objUnary);
        meshContainerGetMesh = binder.virtual("meshContainerGetMesh", objUnary);
        meshBaseGetPositions = binder.virtual("meshBaseGetPositions", floatArrUnary);
        meshSourceGetMeshVersion = binder.virtual("meshSourceGetMeshVersion", intUnary);
        meshSourceIsVisibleHierarchy = binder.virtual("meshSourceIsVisibleHierarchy", boolUnary);
        meshSourceIsVisible = binder.virtual("meshSourceIsVisible", boolUnary);
        meshFormGetPositions = binder.virtual("meshFormGetPositions", floatArrUnary);
        meshFormTransform = binder.virtual(
                "meshFormTransform", MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
        meshFormIsCompatible = binder.virtual(
                "meshFormIsCompatible", MethodType.methodType(boolean.class, Object.class, Object.class));
        meshFormSetCoordType = binder.virtual("meshFormSetCoordType", setObj);
        meshFormGetOpacity = binder.virtual("meshFormGetOpacity", floatUnary);
        meshFormGetMultiplyColor = binder.virtual("meshFormGetMultiplyColor", objUnary);
        meshFormGetScreenColor = binder.virtual("meshFormGetScreenColor", objUnary);

        artPathGetTargetGuid = binder.virtual("artPathGetTargetGuid", objUnary);
        partGetSource = binder.virtual("partGetSource", objUnary);
        partSourceIsVisible = binder.virtual("partSourceIsVisible", boolUnary);
        partSourceIsVisibleHierarchy = binder.virtual("partSourceIsVisibleHierarchy", boolUnary);
        partGetInterpolatedForm = binder.virtual("partGetInterpolatedForm", objUnary);
        partGetDrawOrder = binder.virtual("partGetDrawOrder", intUnary);

        glueGetSource = binder.virtual("glueGetSource", objUnary);
        glueGetInterpolatedForm = binder.virtual("glueGetInterpolatedForm", objUnary);
        glueGetCachedEditVersion = binder.virtual("glueGetCachedEditVersion", intUnary);
        glueSourceGetEditVersion = binder.virtual("glueSourceGetEditVersion", intUnary);
        glueSourceGetWeights =
                binder.virtual("glueSourceGetWeights", MethodType.methodType(float[].class, Object.class));
        glueSourceGetBindVertexUids =
                binder.virtual("glueSourceGetBindVertexUids", MethodType.methodType(long[].class, Object.class));
        glueSourceGetMeshAGuid = binder.virtual("glueSourceGetMeshAGuid", objUnary);
        glueSourceGetMeshBGuid = binder.virtual("glueSourceGetMeshBGuid", objUnary);
        glueFormGetIntensity = binder.virtual("glueFormGetIntensity", floatUnary);

        if (conflictPolygonFlag) {
            conflictPolyInterface = binder.loadClass("conflictPoly");
            conflictGetCount = binder.virtual(conflictPolyInterface, "conflictGetCount", intUnary);
        } else {
            conflictPolyInterface = null;
            conflictGetCount = null;
        }

        actionPackGetEditMode = binder.virtual("actionPackGetEditMode", objUnary);
        actionPackGetSelected = binder.virtual("actionPackGetSelected", objUnary);
        actionPackQIsAbstract =
                isAbstractVirtualMethod(actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_Q_IS_ABSTRACT);
        actionPackGetQ = actionPackQIsAbstract ? null : binder.optionalVirtual("actionPackGetQ", objUnary);
        actionPackGetS = binder.optionalVirtual("actionPackGetS", objUnary);
        actionPackGetU = binder.optionalVirtual("actionPackGetU", objUnary);
        actionPackGetF = binder.virtual("actionPackGetF", objUnary);
        actionPackGetG = binder.virtual("actionPackGetG", objUnary);
        actionPackGetW = binder.optionalVirtual("actionPackGetW", objUnary);
        actionPackGetXSet = binder.optionalVirtual("actionPackGetXSet", objUnary);
        actionPackGetK = binder.optionalVirtual("actionPackGetK", objUnary);
        actionPackGetD = binder.optionalVirtual("actionPackGetD", objUnary);
        actionPackGetLList = binder.optionalVirtual("actionPackGetLList", objUnary);
        actionPackGetAm = tryOptionalMethodReturnType(
                actionPackBaseClass, OptimizationDeformHostNames.ACTION_PACK_GET_AM, objUnary);
        actionPackGetL = binder.virtual("actionPackGetL", boolUnary);
        actionPackGetM = binder.virtual("actionPackGetM", boolUnary);
        actionPackGetP = binder.optionalVirtual("actionPackGetP", boolUnary);
        kotlinLazyClass = binder.optionalClass("kotlinLazy");
        lazyIsInitialized = kotlinLazyClass == null ? null : binder.optionalVirtual("lazyIsInitialized", boolUnary);
        actionPackLazyEField = binder.optionalField("actionPackLazyEField");
        actionPackLazyGField = binder.optionalField("actionPackLazyGField");
        actionPackLazyIField = binder.optionalField("actionPackLazyIField");
        actionPackLazyQField = binder.optionalField("actionPackLazyQField");
        actionPackLazyAField = binder.optionalField("actionPackLazyAField");
        actionPackLazyBField = binder.optionalField("actionPackLazyBField");

        overlayViewGetModelingView = binder.optionalVirtual("overlayViewGetModelingView", objUnary);
        overlayViewGetCompletePack = binder.optionalVirtual("overlayViewGetCompletePack", objUnary);
        overlayViewGetModel = binder.optionalVirtual("overlayViewGetModel", objUnary);
        if (legacyOverlayModel) {
            jViewGetModelingView = overlayViewGetModelingView;
            actionPackGetDeformers = binder.virtual("actionPackBaseDeformers", objUnary);
        } else {
            jViewGetModelingView = null;
            actionPackGetDeformers = binder.optionalVirtual("actionPackGetDeformers", objUnary);
        }

        entitySetEnabled = binder.virtual("entitySetEnabled", setBool);
        entityGetEnabled = binder.virtual("entityGetEnabled", boolUnary);
        entityGetParent = binder.virtual("entityGetParent", objUnary);
        sceneGraphSetVolatile = binder.virtual("sceneGraphSetVolatile", setObj);
        sceneGraphWillRenderField = binder.optionalField("sceneGraphWillRenderField");
        modelingViewGetRenderSystem = binder.optionalVirtual("modelingViewGetRenderSystem", objUnary);
        renderSystemGetImmediateDrawer = binder.optionalVirtual("renderSystemGetImmediateDrawer", objUnary);
        immediateDrawerPoolsField = binder.optionalField("immediateDrawerPoolsField");
        immediatePoolActiveMapField = binder.optionalField("immediatePoolActiveMapField");
        immediateItemGetEntity = binder.optionalVirtual("immediateItemGetEntity", objUnary);
        simpleLinesEntityClass = binder.optionalClass("simpleLinesEntity");
        simplePointsEntityClass = binder.optionalClass("simplePointsEntity");
        simpleMeshEntityClass = binder.optionalClass("simpleMeshEntity");
        simpleLinesGetLineRenderer = binder.optionalVirtual("simpleLinesGetLineRenderer", objUnary);
        lineRendererGetLinePointCount = binder.optionalVirtual("lineRendererGetLinePointCount", intUnary);
        simplePointsGetPointRenderer = binder.optionalVirtual("simplePointsGetPointRenderer", objUnary);
        pointRendererGetPointCount = binder.optionalVirtual("pointRendererGetPointCount", intUnary);
        simpleMeshGetContainer = binder.optionalVirtual("simpleMeshGetContainer", objUnary);
        meshBaseGetIndexCount = binder.optionalVirtual("meshBaseGetIndexCount", intUnary);
        artMeshSelectionDrawGetMesh = binder.optionalVirtual("artMeshSelectionDrawGetMesh", objUnary);
        meshSourceGetSelection = binder.optionalVirtual("meshSourceGetSelection", objUnary);
        final MethodType drawUpdateType = MethodType.methodType(void.class, Object.class, Object.class, boolean.class);
        warpDrawUpdate = binder.virtual("warpDrawUpdate", drawUpdateType);
        rotNormalDrawUpdate = binder.virtual("rotNormalDrawUpdate", drawUpdateType);
        rotBoneDrawUpdate = binder.virtual("rotBoneDrawUpdate", drawUpdateType);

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
                final HostHandleBinder binder = HostHandleBinder.forVersion(HOST_BINDINGS, row.version(), loader);
                final Class<?> upd = binder.loadClass("updater");
                final Class<?> ctx = binder.loadClass("updateContext");
                final Class<?> param = binder.loadClass("contextParam");
                binder.virtual(
                        upd,
                        "updaterCoreProbe",
                        MethodType.methodType(
                                void.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class,
                                Object.class));
                return new UpdaterMatch(row, binder, upd, ctx, param);
            } catch (ReflectiveOperationException ignored) {
                // Continue probing the remaining reviewed host generations.
            }
        }
        throw new ReflectiveOperationException("No reviewed updater build matched classloader " + loader);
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

    private static boolean isAbstractVirtualMethod(final Class<?> owner, final String methodName) {
        if (owner == null) {
            return false;
        }
        try {
            return java.lang.reflect.Modifier.isAbstract(
                    dev.turboism.core.reflect.HostHandleBinder.publicMethod(owner, methodName)
                            .getModifiers());
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return false;
        }
    }

    private static MethodHandle tryOptionalMethodReturnType(
            final Class<?> owner, final String name, final MethodType shape) {
        if (owner == null) {
            return null;
        }
        try {
            final java.lang.reflect.Method method =
                    dev.turboism.core.reflect.HostHandleBinder.publicMethod(owner, name);
            return HostHandles.virtual(method, shape);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    private static Object resolveDefaultCopyInfo(
            final HostHandles.HostField copyModeAField, final MethodHandle copyInfoCtor) {
        if (copyModeAField == null || copyInfoCtor == null) {
            return null;
        }
        try {
            final Object modeA = copyModeAField.get(null);
            return copyInfoCtor.invokeExact(modeA, false);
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
