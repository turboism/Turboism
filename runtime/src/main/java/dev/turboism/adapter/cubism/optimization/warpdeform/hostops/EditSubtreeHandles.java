package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformTargetTable;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.mapping.verification.ModelUpdateTargetTable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Resolved {@link MethodHandle} and host type registry for edit-mode subtree updates and overlay elision.
 *
 * <p>Resolves version-specific updater and context descriptors against {@link ModelUpdateTargetTable}
 * and fails closed with {@link ReflectiveOperationException} if any required contract is absent.</p>
 */
public final class EditSubtreeHandles extends EditSubtreeCoreHandles {

    private static final String HOST_BINDINGS = "edit-subtree";
    private static final MethodType SINGLETON_GETTER = MethodType.methodType(Object.class);

    /** Resolved host handle {@code modelingViewClass}. */
    public final Class<?> modelingViewClass;
    /** Resolved host handle {@code editModeMainClass}. */
    public final Class<?> editModeMainClass;
    /** Resolved host handle {@code warpDeformerClass}. */
    public final Class<?> warpDeformerClass;
    /** Resolved host handle {@code rotDeformerClass}. */
    public final Class<?> rotDeformerClass;
    /** Resolved host handle {@code actionPackClass}. */
    public final Class<?> actionPackClass;
    /** Resolved host handle {@code warpDrawClass}. */
    public final Class<?> warpDrawClass;
    /** Resolved host handle {@code rotDrawNormalClass}. */
    public final Class<?> rotDrawNormalClass;
    /** Resolved host handle {@code rotDrawBoneClass}. */
    public final Class<?> rotDrawBoneClass;
    /** Resolved host handle {@code conflictPolyInterface}. */
    public final Class<?> conflictPolyInterface;
    /** Resolved host handle {@code conflictPolygonFlag}. */
    public final boolean conflictPolygonFlag;
    /** Resolved host handle {@code legacyOverlayModel}. */
    public final boolean legacyOverlayModel;
    /** Resolved host handle {@code updaterInstance}. */
    public final HostLazyValue updaterInstance;
    /** Resolved host handle {@code emptyDeformerGuid}. */
    public final HostLazyValue emptyDeformerGuid;
    /** Resolved host handle {@code canvasCoordType}. */
    public final HostLazyValue canvasCoordType;
    /** Resolved host handle {@code warpOInstance}. */
    public final HostLazyValue warpOInstance;
    /** Resolved host handle {@code morphTargetInstance}. */
    public final HostLazyValue morphTargetInstance;
    /** Resolved host handle {@code morphTargetUtilsInstance}. */
    public final HostLazyValue morphTargetUtilsInstance;
    /** Resolved host handle {@code keyFormMorphCompanion}. */
    public final HostLazyValue keyFormMorphCompanion;
    /** Resolved host handle {@code morphConstraintEvalInstance}. */
    public final HostLazyValue morphConstraintEvalInstance;
    /** Resolved host handle {@code copyInfoDefault}. */
    public final HostLazyValue copyInfoDefault;
    /** Resolved host handle {@code utilBInstance}. */
    public final HostLazyValue utilBInstance;
    /** Resolved host handle {@code rotModeBoneField}. */
    public final HostHandles.HostField rotModeBoneField;
    /** Resolved host handle {@code rotModeAutoField}. */
    public final HostHandles.HostField rotModeAutoField;
    /** Resolved host handle {@code updaterUpdateAffectersSubset}. */
    public final MethodHandle updaterUpdateAffectersSubset;
    /** Resolved host handle {@code updaterOptimizeUpdateParam}. */
    public final MethodHandle updaterOptimizeUpdateParam;
    /** Resolved host handle {@code updCtxGetSubDivision}. */
    public final MethodHandle updCtxGetSubDivision;
    /** Resolved host handle {@code updCtxGetSubParam}. */
    public final MethodHandle updCtxGetSubParam;
    /** Resolved host handle {@code updCtxGetBoolA}. */
    public final MethodHandle updCtxGetBoolA;
    /** Resolved host handle {@code updCtxGetBoolF}. */
    public final MethodHandle updCtxGetBoolF;
    /** Resolved host handle {@code updCtxGetGlueIntensity}. */
    public final MethodHandle updCtxGetGlueIntensity;
    /** Resolved host handle {@code updCtxGetSelection}. */
    public final MethodHandle updCtxGetSelection;
    /** Resolved host handle {@code viewGetEditMode}. */
    public final MethodHandle viewGetEditMode;
    /** Resolved host handle {@code completePackGetCurrentViewContext}. */
    public final MethodHandle completePackGetCurrentViewContext;
    /** Resolved host handle {@code overlayViewGetModelingView}. */
    public final MethodHandle overlayViewGetModelingView;
    /** Resolved host handle {@code overlayViewGetCompletePack}. */
    public final MethodHandle overlayViewGetCompletePack;
    /** Resolved host handle {@code overlayViewGetModel}. */
    public final MethodHandle overlayViewGetModel;
    /** Resolved host handle {@code modelingViewGetSceneGraph}. */
    public final MethodHandle modelingViewGetSceneGraph;
    /** Resolved host handle {@code modelingViewIsDeformerVisible}. */
    public final MethodHandle modelingViewIsDeformerVisible;
    /** Resolved host handle {@code modelingViewIsDrawableLocked}. */
    public final MethodHandle modelingViewIsDrawableLocked;
    /** Resolved host handle {@code modelingViewIsDrawableEditable}. */
    public final MethodHandle modelingViewIsDrawableEditable;
    /** Resolved host handle {@code modelingViewIsBoundingBoxVisible}. */
    public final MethodHandle modelingViewIsBoundingBoxVisible;
    /** Resolved host handle {@code modelingViewIsGridVisible}. */
    public final MethodHandle modelingViewIsGridVisible;
    /** Resolved host handle {@code modelingViewIsControllerVisible}. */
    public final MethodHandle modelingViewIsControllerVisible;
    /** Resolved host handle {@code modelingViewGetDevelopSetting}. */
    public final MethodHandle modelingViewGetDevelopSetting;
    /** Resolved host handle {@code developSettingGetC}. */
    public final MethodHandle developSettingGetC;
    /** Resolved host handle {@code modelingViewGetAppearanceSetting}. */
    public final MethodHandle modelingViewGetAppearanceSetting;
    /** Resolved host handle {@code appearanceSettingGetA}. */
    public final MethodHandle appearanceSettingGetA;
    /** Resolved host handle {@code modelingViewGetCameraManager}. */
    public final MethodHandle modelingViewGetCameraManager;
    /** Resolved host handle {@code modelingViewGetLastActionPack}. */
    public final MethodHandle modelingViewGetLastActionPack;
    /** Resolved host handle {@code cameraGetScale}. */
    public final MethodHandle cameraGetScale;
    /** Resolved host handle {@code editModeMainGetSelector}. */
    public final MethodHandle editModeMainGetSelector;
    /** Resolved host handle {@code selectorGetSelectedObjects}. */
    public final MethodHandle selectorGetSelectedObjects;
    /** Resolved host handle {@code selectorGetSelectedCount}. */
    public final MethodHandle selectorGetSelectedCount;
    /** Resolved host handle {@code selectorGetHoveringObject}. */
    public final MethodHandle selectorGetHoveringObject;
    /** Resolved host handle {@code appSettingGetCanvas}. */
    public final MethodHandle appSettingGetCanvas;
    /** Resolved host handle {@code canvasSettingGetHideSelected}. */
    public final MethodHandle canvasSettingGetHideSelected;
    /** Resolved host handle {@code appSettingGetDeformer}. */
    public final MethodHandle appSettingGetDeformer;
    /** Resolved host handle {@code deformerSettingGetRotDeformer}. */
    public final MethodHandle deformerSettingGetRotDeformer;
    /** Resolved host handle {@code rotSettingGetMode}. */
    public final MethodHandle rotSettingGetMode;
    /** Resolved host handle {@code appSettingGetDev}. */
    public final MethodHandle appSettingGetDev;
    /** Resolved host handle {@code devSettingGetShowChildUnderWarp}. */
    public final MethodHandle devSettingGetShowChildUnderWarp;
    /** Resolved host handle {@code warpOIsCtrlChildMode}. */
    public final MethodHandle warpOIsCtrlChildMode;
    /** Resolved host handle {@code morphTargetApply}. */
    public final MethodHandle morphTargetApply;
    /** Resolved host handle {@code morphConstraintEval}. */
    public final MethodHandle morphConstraintEval;
    /** Resolved host handle {@code deformerGetGuid}. */
    public final MethodHandle deformerGetGuid;
    /** Resolved host handle {@code deformerGetTargetGuid}. */
    public final MethodHandle deformerGetTargetGuid;
    /** Resolved host handle {@code deformerGetSource}. */
    public final MethodHandle deformerGetSource;
    /** Resolved host handle {@code deformerGetDirtyDeformedForm}. */
    public final MethodHandle deformerGetDirtyDeformedForm;
    /** Resolved host handle {@code deformerGetInterpolatedForm}. */
    public final MethodHandle deformerGetInterpolatedForm;
    /** Resolved host handle {@code deformerGetDeformedForm}. */
    public final MethodHandle deformerGetDeformedForm;
    /** Resolved host handle {@code deformerGetCalculatedForm}. */
    public final MethodHandle deformerGetCalculatedForm;
    /** Resolved host handle {@code deformerGetChildren}. */
    public final MethodHandle deformerGetChildren;
    /** Resolved host handle {@code sourceGetUpdateVersion}. */
    public final MethodHandle sourceGetUpdateVersion;
    /** Resolved host handle {@code sourceIsVisibleHierarchy}. */
    public final MethodHandle sourceIsVisibleHierarchy;
    /** Resolved host handle {@code formGetEditVersion}. */
    public final MethodHandle formGetEditVersion;

    final MethodHandle meshSourceIsVisible;
    /** Resolved host handle {@code meshFormGetPositions}. */
    public final MethodHandle meshFormGetPositions;

    final MethodHandle meshFormTransform;
    final MethodHandle meshFormIsCompatible;
    final MethodHandle meshFormSetCoordType;
    /** Resolved host handle {@code meshFormGetOpacity}. */
    public final MethodHandle meshFormGetOpacity;
    /** Resolved host handle {@code meshFormGetMultiplyColor}. */
    public final MethodHandle meshFormGetMultiplyColor;
    /** Resolved host handle {@code meshFormGetScreenColor}. */
    public final MethodHandle meshFormGetScreenColor;
    /** Resolved host handle {@code artPathGetTargetGuid}. */
    public final MethodHandle artPathGetTargetGuid;
    /** Resolved host handle {@code partGetSource}. */
    public final MethodHandle partGetSource;
    /** Resolved host handle {@code partSourceIsVisible}. */
    public final MethodHandle partSourceIsVisible;
    /** Resolved host handle {@code partSourceIsVisibleHierarchy}. */
    public final MethodHandle partSourceIsVisibleHierarchy;
    /** Resolved host handle {@code partGetInterpolatedForm}. */
    public final MethodHandle partGetInterpolatedForm;
    /** Resolved host handle {@code partGetDrawOrder}. */
    public final MethodHandle partGetDrawOrder;
    /** Resolved host handle {@code glueGetSource}. */
    public final MethodHandle glueGetSource;
    /** Resolved host handle {@code glueGetInterpolatedForm}. */
    public final MethodHandle glueGetInterpolatedForm;
    /** Resolved host handle {@code glueGetCachedEditVersion}. */
    public final MethodHandle glueGetCachedEditVersion;
    /** Resolved host handle {@code glueSourceGetEditVersion}. */
    public final MethodHandle glueSourceGetEditVersion;
    /** Resolved host handle {@code glueSourceGetWeights}. */
    public final MethodHandle glueSourceGetWeights;
    /** Resolved host handle {@code glueSourceGetBindVertexUids}. */
    public final MethodHandle glueSourceGetBindVertexUids;
    /** Resolved host handle {@code glueSourceGetMeshAGuid}. */
    public final MethodHandle glueSourceGetMeshAGuid;
    /** Resolved host handle {@code glueSourceGetMeshBGuid}. */
    public final MethodHandle glueSourceGetMeshBGuid;
    /** Resolved host handle {@code glueFormGetIntensity}. */
    public final MethodHandle glueFormGetIntensity;
    /** Resolved host handle {@code conflictGetCount}. */
    public final MethodHandle conflictGetCount;
    /** Resolved host handle {@code actionPackGetEditMode}. */
    public final MethodHandle actionPackGetEditMode;
    /** Resolved host handle {@code actionPackGetSelected}. */
    public final MethodHandle actionPackGetSelected;
    /** Resolved host handle {@code actionPackGetQ}. */
    public final MethodHandle actionPackGetQ;
    /** Resolved host handle {@code actionPackGetS}. */
    public final MethodHandle actionPackGetS;
    /** Resolved host handle {@code actionPackGetU}. */
    public final MethodHandle actionPackGetU;
    /** Resolved host handle {@code actionPackGetF}. */
    public final MethodHandle actionPackGetF;
    /** Resolved host handle {@code actionPackGetG}. */
    public final MethodHandle actionPackGetG;
    /** Resolved host handle {@code actionPackGetW}. */
    public final MethodHandle actionPackGetW;
    /** Resolved host handle {@code actionPackGetXSet}. */
    public final MethodHandle actionPackGetXSet;
    /** Resolved host handle {@code actionPackGetK}. */
    public final MethodHandle actionPackGetK;
    /** Resolved host handle {@code actionPackGetD}. */
    public final MethodHandle actionPackGetD;
    /** Resolved host handle {@code actionPackGetLList}. */
    public final MethodHandle actionPackGetLList;
    /** Resolved host handle {@code actionPackGetAm}. */
    public final MethodHandle actionPackGetAm;
    /** Resolved host handle {@code actionPackGetL}. */
    public final MethodHandle actionPackGetL;
    /** Resolved host handle {@code actionPackGetM}. */
    public final MethodHandle actionPackGetM;
    /** Resolved host handle {@code actionPackGetP}. */
    public final MethodHandle actionPackGetP;
    /** Resolved host handle {@code actionPackGetDeformers}. */
    public final MethodHandle actionPackGetDeformers;
    /** Resolved host handle {@code kotlinLazyClass}. */
    public final Class<?> kotlinLazyClass;
    /** Resolved host handle {@code lazyIsInitialized}. */
    public final MethodHandle lazyIsInitialized;
    /** Resolved host handle {@code actionPackLazyEField}. */
    public final HostHandles.HostField actionPackLazyEField;
    /** Resolved host handle {@code actionPackLazyGField}. */
    public final HostHandles.HostField actionPackLazyGField;
    /** Resolved host handle {@code actionPackLazyIField}. */
    public final HostHandles.HostField actionPackLazyIField;
    /** Resolved host handle {@code actionPackLazyQField}. */
    public final HostHandles.HostField actionPackLazyQField;
    /** Resolved host handle {@code actionPackLazyAField}. */
    public final HostHandles.HostField actionPackLazyAField;
    /** Resolved host handle {@code actionPackLazyBField}. */
    public final HostHandles.HostField actionPackLazyBField;
    /** Resolved host handle {@code actionPackQIsAbstract}. */
    public final boolean actionPackQIsAbstract;
    /** Resolved host handle {@code jViewGetModelingView}. */
    public final MethodHandle jViewGetModelingView;
    /** Resolved host handle {@code entitySetEnabled}. */
    public final MethodHandle entitySetEnabled;
    /** Resolved host handle {@code entityGetEnabled}. */
    public final MethodHandle entityGetEnabled;
    /** Resolved host handle {@code entityGetParent}. */
    public final MethodHandle entityGetParent;
    /** Resolved host handle {@code sceneGraphSetVolatile}. */
    public final MethodHandle sceneGraphSetVolatile;
    /** Resolved host handle {@code sceneGraphWillRenderField}. */
    public final HostHandles.HostField sceneGraphWillRenderField;
    /** Resolved host handle {@code modelingViewGetRenderSystem}. */
    public final MethodHandle modelingViewGetRenderSystem;
    /** Resolved host handle {@code renderSystemGetImmediateDrawer}. */
    public final MethodHandle renderSystemGetImmediateDrawer;
    /** Resolved host handle {@code immediateDrawerPoolsField}. */
    public final HostHandles.HostField immediateDrawerPoolsField;
    /** Resolved host handle {@code immediatePoolActiveMapField}. */
    public final HostHandles.HostField immediatePoolActiveMapField;
    /** Resolved host handle {@code immediateItemGetEntity}. */
    public final MethodHandle immediateItemGetEntity;
    /** Resolved host handle {@code simpleLinesEntityClass}. */
    public final Class<?> simpleLinesEntityClass;
    /** Resolved host handle {@code simplePointsEntityClass}. */
    public final Class<?> simplePointsEntityClass;
    /** Resolved host handle {@code simpleMeshEntityClass}. */
    public final Class<?> simpleMeshEntityClass;
    /** Resolved host handle {@code simpleLinesGetLineRenderer}. */
    public final MethodHandle simpleLinesGetLineRenderer;
    /** Resolved host handle {@code lineRendererGetLinePointCount}. */
    public final MethodHandle lineRendererGetLinePointCount;
    /** Resolved host handle {@code simplePointsGetPointRenderer}. */
    public final MethodHandle simplePointsGetPointRenderer;
    /** Resolved host handle {@code pointRendererGetPointCount}. */
    public final MethodHandle pointRendererGetPointCount;
    /** Resolved host handle {@code simpleMeshGetContainer}. */
    public final MethodHandle simpleMeshGetContainer;
    /** Resolved host handle {@code meshBaseGetIndexCount}. */
    public final MethodHandle meshBaseGetIndexCount;
    /** Resolved host handle {@code artMeshSelectionDrawGetMesh}. */
    public final MethodHandle artMeshSelectionDrawGetMesh;
    /** Resolved host handle {@code meshSourceGetSelection}. */
    public final MethodHandle meshSourceGetSelection;
    /** Resolved host handle {@code warpDrawUpdate}. */
    public final MethodHandle warpDrawUpdate;
    /** Resolved host handle {@code rotNormalDrawUpdate}. */
    public final MethodHandle rotNormalDrawUpdate;
    /** Resolved host handle {@code rotBoneDrawUpdate}. */
    public final MethodHandle rotBoneDrawUpdate;
    /** Resolved host handle {@code selectorIsSelected}. */
    public final MethodHandle selectorIsSelected;
    /** Resolved host handle {@code warpFormGetPositions}. */
    public final MethodHandle warpFormGetPositions;
    /** Resolved host handle {@code acc}. */
    public final HostOps acc;

    private final MethodHandle getAppSetting;
    private final MethodHandle getFormAnimation;
    private final HostHandles.HostField appArtMeshField;

    private record UpdaterMatch(
            ModelUpdateTargetTable.Row row,
            HostTableHandleBinder binder,
            Class<?> updaterClass,
            Class<?> updateContextClass,
            Class<?> contextParamClass) {}

    private EditSubtreeHandles(
            final ClassLoader loader,
            final UpdaterMatch updater,
            final Function<EditSubtreeHandles, HostOps> opsFactory)
            throws ReflectiveOperationException {
        super(updater.binder());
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
        final HostTableHandleBinder binder = updater.binder();

        modelingViewClass = binder.loadClass("modelingView");
        editModeMainClass = binder.loadClass("editModeMain");
        actionPackClass = binder.loadClass("actionPack");
        final Class<?> actionPackBaseClass = binder.loadClass("actionPackBase");
        warpDeformerClass = binder.loadClass("warpDeformer");
        rotDeformerClass = binder.loadClass("rotDeformer");
        warpDrawClass = binder.loadClass("warpDraw");
        rotDrawNormalClass = binder.loadClass("rotDrawNormal");
        rotDrawBoneClass = binder.loadClass("rotDrawBone");

        conflictPolygonFlag = updater.row().conflictPolygonFlag();
        legacyOverlayModel = WarpDeformTargetTable.hostFlag(version, WarpDeformTargetTable.LEGACY_OVERLAY_MODEL_FLAG);

        // Cubism must select its user data directory before an edit or draw callback reads settings.
        getAppSetting = binder.getter("appSettingInstance", SINGLETON_GETTER);
        getFormAnimation = binder.getter("formAnimInstance", SINGLETON_GETTER);
        selectorIsSelected =
                binder.virtual("selectorIsSelected", MethodType.methodType(boolean.class, Object.class, Object.class));
        warpFormGetPositions = binder.virtual("warpFormGetPositions", floatArrUnary);
        try {
            final HostHandles.HostField updaterField = binder.field(updater.updaterClass(), "updaterField");
            final HostHandles.HostField warpOField = binder.field("warpOField");
            final HostHandles.HostField defGuidCompanionField = binder.field("defGuidCompanionField");
            final MethodHandle emptyDeformerGuidGetter = binder.virtual("emptyDeformerGuidGetter", objUnary);
            final HostHandles.HostField coordCompanionField = binder.field("coordCompanionField");
            final MethodHandle canvasCoordTypeGetter = binder.virtual("canvasCoordTypeGetter", objUnary);
            // Bootstrap binding runs before Cubism applies the Environment Settings language.
            // Defer static host reads so class initialization cannot cache translated labels early.
            updaterInstance = HostLazyValue.required("updater.a", () -> updaterField.get(null));
            warpOInstance = HostLazyValue.required("warp.o.a", () -> warpOField.get(null));
            emptyDeformerGuid = HostLazyValue.required("CDeformerGuid singleton", () -> {
                final Object companion =
                        Objects.requireNonNull(defGuidCompanionField.get(null), "CDeformerGuid.Companion");
                return emptyDeformerGuidGetter.invokeExact(companion);
            });
            canvasCoordType = HostLazyValue.required("CoordType canvas", () -> {
                final Object companion = Objects.requireNonNull(coordCompanionField.get(null), "CoordType.Companion");
                return canvasCoordTypeGetter.invokeExact(companion);
            });
            rotModeAutoField = binder.field("rotModeAutoField");
            rotModeBoneField = binder.field("rotModeBoneField");
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("Failed loading singleton/enum constants", failure);
        }

        if (WarpDeformTargetTable.hostFlag(version, WarpDeformTargetTable.SUPPORTS_SUBSET_AFFECTERS_FLAG)) {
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

        viewGetEditMode = binder.virtual("viewGetEditMode", objUnary);
        completePackGetCurrentViewContext = binder.optionalVirtual("completePackGetCurrentViewContext", objUnary);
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
        modelingViewGetCameraManager = binder.virtual("modelingViewGetCameraManager", objUnary);
        modelingViewGetLastActionPack = binder.virtual("modelingViewGetLastActionPack", objUnary);
        cameraGetScale = binder.virtual("cameraGetScale", floatUnary);
        final HostHandles.HostField utilBField = binder.optionalField("utilBInstanceField");
        utilBInstance = HostLazyValue.nullable(() -> readOptionalStaticField(utilBField));
        appArtMeshField = binder.optionalField("appArtMeshField");
        editModeMainGetSelector = binder.virtual("editModeMainGetSelector", objUnary);
        selectorGetSelectedObjects = binder.virtual("selectorGetSelectedObjects", objUnary);
        selectorGetSelectedCount = binder.virtual("selectorGetSelectedCount", intUnary);
        selectorGetHoveringObject = binder.virtual("selectorGetHoveringObject", objUnary);

        appSettingGetCanvas = binder.virtual("appSettingGetCanvas", objUnary);
        canvasSettingGetHideSelected = binder.virtual("canvasSettingGetHideSelected", boolUnary);
        appSettingGetDeformer = binder.virtual("appSettingGetDeformer", objUnary);
        deformerSettingGetRotDeformer = binder.virtual("deformerSettingGetRotDeformer", objUnary);
        rotSettingGetMode = binder.virtual("rotSettingGetMode", objUnary);
        appSettingGetDev = binder.virtual("appSettingGetDev", objUnary);
        devSettingGetShowChildUnderWarp = binder.virtual("devSettingGetShowChildUnderWarp", boolUnary);
        warpOIsCtrlChildMode = binder.virtual("warpOIsCtrlChildMode", boolUnary);

        final HostHandles.HostField morphInstField = binder.optionalField("morphTargetInstanceField");
        final MethodHandle morphApplyHandle = binder.optionalVirtual(
                "morphTargetApply", MethodType.methodType(void.class, Object.class, Object.class, Object.class));
        final HostHandles.HostField morphEvalInstField = binder.optionalField("morphConstraintEvalInstanceField");
        final MethodHandle morphEvalHandle = binder.optionalVirtual(
                "morphConstraintEval", MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
        morphTargetInstance = morphInstField == null || morphApplyHandle == null
                ? HostLazyValue.missing()
                : HostLazyValue.required("morph target singleton", () -> morphInstField.get(null));
        morphTargetApply = morphInstField == null ? null : morphApplyHandle;
        morphConstraintEvalInstance = morphEvalInstField == null || morphEvalHandle == null
                ? HostLazyValue.missing()
                : HostLazyValue.required("morph evaluator singleton", () -> morphEvalInstField.get(null));
        morphConstraintEval = morphEvalInstField == null ? null : morphEvalHandle;
        final HostHandles.HostField morphUtilsInstField = binder.optionalField("morphTargetUtilsInstanceField");
        morphTargetUtilsInstance = HostLazyValue.nullable(() -> readOptionalStaticField(morphUtilsInstField));
        final HostHandles.HostField keyFormMorphCompField = binder.optionalField("keyFormMorphCompanionField");
        keyFormMorphCompanion = HostLazyValue.nullable(() -> readOptionalStaticField(keyFormMorphCompField));

        final HostHandles.HostField copyModeAField = binder.optionalField("copyModeAField");
        final MethodHandle copyInfoCtor = binder.optionalConstruct(
                "copyInfoCtor", MethodType.methodType(Object.class, Object.class, boolean.class));
        copyInfoDefault = HostLazyValue.nullable(() -> resolveDefaultCopyInfo(copyModeAField, copyInfoCtor));

        deformerGetGuid = binder.virtual("deformerGetGuid", objUnary);
        deformerGetTargetGuid = binder.virtual("deformerGetTargetGuid", objUnary);
        deformerGetSource = binder.virtual("deformerGetSource", objUnary);
        deformerGetDirtyDeformedForm = binder.virtual("deformerGetDirtyDeformedForm", boolUnary);
        deformerGetInterpolatedForm = binder.virtual("deformerGetInterpolatedForm", objUnary);
        deformerGetDeformedForm = binder.virtual("deformerGetDeformedForm", objUnary);
        deformerGetCalculatedForm = binder.virtual("deformerGetCalculatedForm", objUnary);
        deformerGetChildren = binder.virtual("deformerGetChildren", objUnary);

        sourceGetUpdateVersion = binder.virtual("sourceGetUpdateVersion", intUnary);
        sourceIsVisibleHierarchy = binder.virtual("sourceIsVisibleHierarchy", boolUnary);

        formGetEditVersion = binder.virtual("formGetEditVersion", intUnary);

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
        actionPackQIsAbstract = binder.isAbstractVirtual(actionPackBaseClass, "actionPackGetQ");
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
        actionPackGetAm = binder.optionalVirtual(actionPackBaseClass, "actionPackGetAm", objUnary);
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

        acc = Objects.requireNonNull(opsFactory.apply(this), "acc");
    }

    /** Resolves all reviewed host handles against {@code loader}, failing closed when absent. */
    static EditSubtreeHandles resolve(final ClassLoader loader, final Function<EditSubtreeHandles, HostOps> opsFactory)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        Objects.requireNonNull(opsFactory, "opsFactory");
        final UpdaterMatch updater = findUpdaterMatch(loader);
        return new EditSubtreeHandles(loader, updater, opsFactory);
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
                final HostTableHandleBinder binder =
                        HostTableHandleBinder.forVersion(HOST_BINDINGS, row.version(), loader);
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

    /**
     * Returns the host application settings singleton.
     * @return host app settings
     * @throws Throwable on host error
     * @return result
     */
    public Object appSettingInstance() throws Throwable {
        return (Object) getAppSetting.invokeExact();
    }

    /**
     * Returns the host form-animation singleton.
     * @return host form-animation instance
     * @throws Throwable on host error
     * @return result
     */
    public Object formAnimTInstance() throws Throwable {
        return (Object) getFormAnimation.invokeExact();
    }

    /**
     * Returns the optional host ArtMesh settings singleton.
     * @return host ArtMesh settings or {@code null}
     * @return result
     */
    public Object appArtMeshInstance() {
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

    /**
     * Packs a host float color into a 64-bit hash.
     * @param h handles
     * @param floatColor host color
     * @return packed RGBA hash
     * @param h h
     * @param floatColor floatColor
     * @return result
     */
    public static long packColorRgba(final EditSubtreeHandles h, final Object floatColor) {
        final int r = Float.floatToRawIntBits(h.acc.colorGetR(floatColor));
        final int g = Float.floatToRawIntBits(h.acc.colorGetG(floatColor));
        final int b = Float.floatToRawIntBits(h.acc.colorGetB(floatColor));
        final int a = Float.floatToRawIntBits(h.acc.colorGetA(floatColor));
        return HashMix64.mixRgba(r, g, b, a);
    }

    /**
     * Packs a host {@code CColor} into a 64-bit hash.
     * @param h handles
     * @param color host color
     * @return packed RGBA hash
     * @throws Throwable on host error
     * @param h h
     * @param color color
     * @return result
     */
    public static long packCColorRgba(final EditSubtreeHandles h, final Object color) throws Throwable {
        if (color == null) {
            return 0L;
        }
        final int r = Float.floatToRawIntBits((float) h.colorGetRed.invokeExact(color));
        final int g = Float.floatToRawIntBits((float) h.colorGetGreen.invokeExact(color));
        final int b = Float.floatToRawIntBits((float) h.colorGetBlue.invokeExact(color));
        final int a = Float.floatToRawIntBits((float) h.colorGetAlpha.invokeExact(color));
        return HashMix64.mixRgba(r, g, b, a);
    }

    /**
     * Compares raw RGBA float components against a host color object.
     * @param r red
     * @param g green
     * @param b blue
     * @param a alpha
     * @param other host color
     * @param h handles
     * @return {@code true} if identical
     * @param r r
     * @param g g
     * @param b b
     * @param a a
     * @param other other
     * @param h h
     * @return result
     */
    public static boolean sameFloatColor(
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
