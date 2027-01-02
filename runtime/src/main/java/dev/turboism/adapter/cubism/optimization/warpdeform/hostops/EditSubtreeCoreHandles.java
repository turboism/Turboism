package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;

/**
 * Base registry of resolved core subtree, deformer, mesh, and glue host handles.
 */
public abstract class EditSubtreeCoreHandles {

    final Class<?> modelingDocClass;
    /** Resolved host handle {@code editModeClass}. */
    public final Class<?> editModeClass;
    /** Resolved host handle {@code artMeshClass}. */
    public final Class<?> artMeshClass;
    /** Resolved host handle {@code formAnimViewClass}. */
    public final Class<?> formAnimViewClass;
    /** Resolved host handle {@code deformerGuidClass}. */
    public final Class<?> deformerGuidClass;
    /** Resolved host handle {@code drawableGuidClass}. */
    public final Class<?> drawableGuidClass;
    /** Resolved host handle {@code glueClass}. */
    public final Class<?> glueClass;
    /** Resolved host handle {@code modelGetAllDeformers}. */
    public final MethodHandle modelGetAllDeformers;
    /** Resolved host handle {@code modelGetAllArtMeshes}. */
    public final MethodHandle modelGetAllArtMeshes;
    /** Resolved host handle {@code modelGetAllParts}. */
    public final MethodHandle modelGetAllParts;
    /** Resolved host handle {@code modelGetAllAliases}. */
    public final MethodHandle modelGetAllAliases;
    /** Resolved host handle {@code modelGetAllArtPaths}. */
    public final MethodHandle modelGetAllArtPaths;
    /** Resolved host handle {@code modelGetAllAffecters}. */
    public final MethodHandle modelGetAllAffecters;
    /** Resolved host handle {@code modelGetAllDrawables}. */
    public final MethodHandle modelGetAllDrawables;
    /** Resolved host handle {@code modelGetParameterSet}. */
    public final MethodHandle modelGetParameterSet;
    /** Resolved host handle {@code modelGetSource}. */
    public final MethodHandle modelGetSource;
    /** Resolved host handle {@code modelGetDeformer}. */
    public final MethodHandle modelGetDeformer;
    /** Resolved host handle {@code modelGetDrawable}. */
    public final MethodHandle modelGetDrawable;
    /** Resolved host handle {@code modelGetOpacity}. */
    public final MethodHandle modelGetOpacity;
    /** Resolved host handle {@code modelGetBaseColor}. */
    public final MethodHandle modelGetBaseColor;
    /** Resolved host handle {@code modelGetRenderType}. */
    public final MethodHandle modelGetRenderType;
    /** Resolved host handle {@code modelGetZOffset}. */
    public final MethodHandle modelGetZOffset;
    /** Resolved host handle {@code modelGetSubDivisionEnabled}. */
    public final MethodHandle modelGetSubDivisionEnabled;
    /** Resolved host handle {@code modelGetSyncPartVis}. */
    public final MethodHandle modelGetSyncPartVis;
    /** Resolved host handle {@code modelGetLastUpdatedTime}. */
    public final MethodHandle modelGetLastUpdatedTime;
    /** Resolved host handle {@code modelSetLastUpdatedTime}. */
    public final MethodHandle modelSetLastUpdatedTime;
    /** Resolved host handle {@code modelSourceIsEditing}. */
    public final MethodHandle modelSourceIsEditing;
    /** Resolved host handle {@code paramSetGetUpdateVersion}. */
    public final MethodHandle paramSetGetUpdateVersion;
    /** Resolved host handle {@code paramSetGetParameters}. */
    public final MethodHandle paramSetGetParameters;
    /** Resolved host handle {@code paramGetValue}. */
    public final MethodHandle paramGetValue;
    /** Resolved host handle {@code paramGetGuid}. */
    public final MethodHandle paramGetGuid;
    /** Resolved host handle {@code paramGetSource}. */
    public final MethodHandle paramGetSource;
    /** Resolved host handle {@code paramSourceGetGuid}. */
    public final MethodHandle paramSourceGetGuid;
    /** Resolved host handle {@code paramSourceGetMaxValue}. */
    public final MethodHandle paramSourceGetMaxValue;
    /** Resolved host handle {@code viewGetDoc}. */
    public final MethodHandle viewGetDoc;
    /** Resolved host handle {@code completePackGetMainViewPanel}. */
    public final MethodHandle completePackGetMainViewPanel;
    /** Resolved host handle {@code glPanelGetWidth}. */
    public final MethodHandle glPanelGetWidth;
    /** Resolved host handle {@code glPanelGetHeight}. */
    public final MethodHandle glPanelGetHeight;
    /** Resolved host handle {@code appearanceSettingGetD}. */
    public final MethodHandle appearanceSettingGetD;

    final MethodHandle modelingViewGetOptionOrNull;
    /** Resolved host handle {@code cameraGetWrapper}. */
    public final MethodHandle cameraGetWrapper;
    /** Resolved host handle {@code cameraWrapperGetLookAt}. */
    public final MethodHandle cameraWrapperGetLookAt;
    /** Resolved host handle {@code vec3GetX}. */
    public final MethodHandle vec3GetX;
    /** Resolved host handle {@code vec3GetY}. */
    public final MethodHandle vec3GetY;
    /** Resolved host handle {@code vec3GetZ}. */
    public final MethodHandle vec3GetZ;
    /** Resolved host handle {@code utilBGetMousePos}. */
    public final MethodHandle utilBGetMousePos;
    /** Resolved host handle {@code pointGetX}. */
    public final MethodHandle pointGetX;
    /** Resolved host handle {@code pointGetY}. */
    public final MethodHandle pointGetY;
    /** Resolved host handle {@code editModeIsEditing}. */
    public final MethodHandle editModeIsEditing;
    /** Resolved host handle {@code selectionGetGuid}. */
    public final MethodHandle selectionGetGuid;
    /** Resolved host handle {@code controllableGetSource}. */
    public final MethodHandle controllableGetSource;
    /** Resolved host handle {@code controllableSourceGetTargetGuid}. */
    public final MethodHandle controllableSourceGetTargetGuid;
    /** Resolved host handle {@code controllableSourceGetParent}. */
    public final MethodHandle controllableSourceGetParent;
    /** Resolved host handle {@code controllableSourceGetParentGuid}. */
    public final MethodHandle controllableSourceGetParentGuid;
    /** Resolved host handle {@code appSettingGetDraw}. */
    public final MethodHandle appSettingGetDraw;
    /** Resolved host handle {@code drawSettingGetOptimizeArtMesh}. */
    public final MethodHandle drawSettingGetOptimizeArtMesh;
    /** Resolved host handle {@code appSettingGetGui}. */
    public final MethodHandle appSettingGetGui;
    /** Resolved host handle {@code guiSettingGetWarning}. */
    public final MethodHandle guiSettingGetWarning;
    /** Resolved host handle {@code warningIsVisibleMask}. */
    public final MethodHandle warningIsVisibleMask;
    /** Resolved host handle {@code warningIsBlendMode}. */
    public final MethodHandle warningIsBlendMode;
    /** Resolved host handle {@code devSettingGetHighLightDeformerChild}. */
    public final MethodHandle devSettingGetHighLightDeformerChild;
    /** Resolved host handle {@code formAnimIsActive}. */
    public final MethodHandle formAnimIsActive;
    /** Resolved host handle {@code morphTargetUseExtended}. */
    public final MethodHandle morphTargetUseExtended;
    /** Resolved host handle {@code morphTargetResolveBaseForm}. */
    public final MethodHandle morphTargetResolveBaseForm;
    /** Resolved host handle {@code morphTargetSetGetList}. */
    public final MethodHandle morphTargetSetGetList;
    /** Resolved host handle {@code morphTargetSetGetConstraintSet}. */
    public final MethodHandle morphTargetSetGetConstraintSet;
    /** Resolved host handle {@code morphTargetConstraintGetByParam}. */
    public final MethodHandle morphTargetConstraintGetByParam;
    /** Resolved host handle {@code morphItemGetParameterGuid}. */
    public final MethodHandle morphItemGetParameterGuid;
    /** Resolved host handle {@code morphItemGetKeyValue}. */
    public final MethodHandle morphItemGetKeyValue;
    /** Resolved host handle {@code morphItemGetKeyform}. */
    public final MethodHandle morphItemGetKeyform;

    final MethodHandle controllableGetPreDeformForm;
    final MethodHandle controllableGetPreClampMorphedForm;
    final MethodHandle controllableSetPreClampMorphedForm;
    /** Resolved host handle {@code deformerSetDirtyDeformedForm}. */
    public final MethodHandle deformerSetDirtyDeformedForm;

    final MethodHandle deformerGetAffectedForm;
    /** Resolved host handle {@code deformerGetAnimatedForm}. */
    public final MethodHandle deformerGetAnimatedForm;
    /** Resolved host handle {@code deformerGetLocalAnimatedForm}. */
    public final MethodHandle deformerGetLocalAnimatedForm;
    /** Resolved host handle {@code deformerGetCopiedUpdateVersion}. */
    public final MethodHandle deformerGetCopiedUpdateVersion;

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
    final MethodHandle warpDeformerSetDeformedForm;
    final MethodHandle rotDeformerSetDeformedForm;
    /** Resolved host handle {@code sourceReinitInstance}. */
    public final MethodHandle sourceReinitInstance;
    /** Resolved host handle {@code sourceGetKeyforms}. */
    public final MethodHandle sourceGetKeyforms;

    final MethodHandle sourceGetDefaultKeyForm;
    /** Resolved host handle {@code sourceGetExtKeyformGrid}. */
    public final MethodHandle sourceGetExtKeyformGrid;
    /** Resolved host handle {@code sourceGetKeyformGrid}. */
    public final MethodHandle sourceGetKeyformGrid;
    /** Resolved host handle {@code sourceGetCoordType}. */
    public final MethodHandle sourceGetCoordType;
    /** Resolved host handle {@code sourceGetMorphTargets}. */
    public final MethodHandle sourceGetMorphTargets;
    /** Resolved host handle {@code sourceGetMorphSet}. */
    public final MethodHandle sourceGetMorphSet;
    /** Resolved host handle {@code sourceGetExtMorphSet}. */
    public final MethodHandle sourceGetExtMorphSet;
    /** Resolved host handle {@code rotSourceGetUseBoneUi}. */
    public final MethodHandle rotSourceGetUseBoneUi;

    final MethodHandle formGetSource;
    final MethodHandle formIsParameterOutside;
    /** Resolved host handle {@code formZero}. */
    public final MethodHandle formZero;
    /** Resolved host handle {@code formBlend}. */
    public final MethodHandle formBlend;
    /** Resolved host handle {@code formPostBlend}. */
    public final MethodHandle formPostBlend;
    /** Resolved host handle {@code formDeepCopy}. */
    public final MethodHandle formDeepCopy;
    /** Resolved host handle {@code formReinit}. */
    public final MethodHandle formReinit;
    /** Resolved host handle {@code deformerFormInterpolate}. */
    public final MethodHandle deformerFormInterpolate;
    /** Resolved host handle {@code deformerFormGetCoordType}. */
    public final MethodHandle deformerFormGetCoordType;
    /** Resolved host handle {@code deformerFormSetCoordType}. */
    public final MethodHandle deformerFormSetCoordType;
    /** Resolved host handle {@code deformerFormGetOpacity}. */
    public final MethodHandle deformerFormGetOpacity;
    /** Resolved host handle {@code deformerFormSetOpacity}. */
    public final MethodHandle deformerFormSetOpacity;
    /** Resolved host handle {@code deformerFormGetMultiplyColor}. */
    public final MethodHandle deformerFormGetMultiplyColor;
    /** Resolved host handle {@code deformerFormGetScreenColor}. */
    public final MethodHandle deformerFormGetScreenColor;

    final MethodHandle warpFormSetPositions;
    /** Resolved host handle {@code rotFormGetOriginX}. */
    public final MethodHandle rotFormGetOriginX;
    /** Resolved host handle {@code rotFormGetOriginY}. */
    public final MethodHandle rotFormGetOriginY;
    /** Resolved host handle {@code rotFormGetAngle}. */
    public final MethodHandle rotFormGetAngle;
    /** Resolved host handle {@code rotFormGetScale}. */
    public final MethodHandle rotFormGetScale;
    /** Resolved host handle {@code rotFormSetOriginX}. */
    public final MethodHandle rotFormSetOriginX;
    /** Resolved host handle {@code rotFormSetOriginY}. */
    public final MethodHandle rotFormSetOriginY;
    /** Resolved host handle {@code rotFormSetAngle}. */
    public final MethodHandle rotFormSetAngle;
    /** Resolved host handle {@code rotFormSetScale}. */
    public final MethodHandle rotFormSetScale;
    /** Resolved host handle {@code rotFormIsReflectX}. */
    public final MethodHandle rotFormIsReflectX;
    /** Resolved host handle {@code rotFormIsReflectY}. */
    public final MethodHandle rotFormIsReflectY;
    /** Resolved host handle {@code rotFormSetReflectX}. */
    public final MethodHandle rotFormSetReflectX;
    /** Resolved host handle {@code rotFormSetReflectY}. */
    public final MethodHandle rotFormSetReflectY;
    /** Resolved host handle {@code floatColorGetR}. */
    public final MethodHandle floatColorGetR;
    /** Resolved host handle {@code floatColorGetG}. */
    public final MethodHandle floatColorGetG;
    /** Resolved host handle {@code floatColorGetB}. */
    public final MethodHandle floatColorGetB;
    /** Resolved host handle {@code floatColorGetA}. */
    public final MethodHandle floatColorGetA;

    final MethodHandle floatColorSetR;
    final MethodHandle floatColorSetG;
    final MethodHandle floatColorSetB;
    final MethodHandle floatColorSetA;
    /** Resolved host handle {@code floatColorClamp}. */
    public final MethodHandle floatColorClamp;
    /** Resolved host handle {@code colorGetRed}. */
    public final MethodHandle colorGetRed;
    /** Resolved host handle {@code colorGetGreen}. */
    public final MethodHandle colorGetGreen;
    /** Resolved host handle {@code colorGetBlue}. */
    public final MethodHandle colorGetBlue;
    /** Resolved host handle {@code colorGetAlpha}. */
    public final MethodHandle colorGetAlpha;

    final MethodHandle meshIsInvisible;
    /** Resolved host handle {@code meshGetGuid}. */
    public final MethodHandle meshGetGuid;
    /** Resolved host handle {@code meshGetTargetGuid}. */
    public final MethodHandle meshGetTargetGuid;
    /** Resolved host handle {@code meshGetSource}. */
    public final MethodHandle meshGetSource;
    /** Resolved host handle {@code meshGetInterpolatedForm}. */
    public final MethodHandle meshGetInterpolatedForm;
    /** Resolved host handle {@code meshGetDeformedForm}. */
    public final MethodHandle meshGetDeformedForm;

    final MethodHandle meshSetDeformedForm;
    final MethodHandle meshGetAffectedForm;
    /** Resolved host handle {@code meshSetAffectedForm}. */
    public final MethodHandle meshSetAffectedForm;

    final MethodHandle meshGetCalculatedForm;
    /** Resolved host handle {@code meshGetAnimatedForm}. */
    public final MethodHandle meshGetAnimatedForm;
    /** Resolved host handle {@code meshGetLocalAnimatedForm}. */
    public final MethodHandle meshGetLocalAnimatedForm;
    /** Resolved host handle {@code meshGetCopiedMeshVersion}. */
    public final MethodHandle meshGetCopiedMeshVersion;

    final MethodHandle meshSetParamOutsideAnyParents;
    /** Resolved host handle {@code meshGetDrawOrder}. */
    public final MethodHandle meshGetDrawOrder;
    /** Resolved host handle {@code meshGetContainer}. */
    public final MethodHandle meshGetContainer;
    /** Resolved host handle {@code meshContainerGetMesh}. */
    public final MethodHandle meshContainerGetMesh;
    /** Resolved host handle {@code meshBaseGetPositions}. */
    public final MethodHandle meshBaseGetPositions;
    /** Resolved host handle {@code meshSourceGetMeshVersion}. */
    public final MethodHandle meshSourceGetMeshVersion;
    /** Resolved host handle {@code meshSourceIsVisibleHierarchy}. */
    public final MethodHandle meshSourceIsVisibleHierarchy;
    /** Resolved host handle {@code artMeshSettingGetShowPoint}. */
    public final MethodHandle artMeshSettingGetShowPoint;
    /** Resolved host handle {@code canvasSettingGetShowPopupHovering}. */
    public final MethodHandle canvasSettingGetShowPopupHovering;
    /** Resolved host handle {@code artMeshSelectionClass}. */
    public final Class<?> artMeshSelectionClass;

    EditSubtreeCoreHandles(final HostTableHandleBinder binder) throws ReflectiveOperationException {
        final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
        final MethodType floatArrUnary = MethodType.methodType(float[].class, Object.class);
        final MethodType voidUnary = MethodType.methodType(void.class, Object.class);
        final MethodType setBool = MethodType.methodType(void.class, Object.class, boolean.class);
        final MethodType setFloat = MethodType.methodType(void.class, Object.class, float.class);
        final MethodType setObj = MethodType.methodType(void.class, Object.class, Object.class);
        final MethodType drawUpdateType = MethodType.methodType(void.class, Object.class, Object.class, boolean.class);
        final Class<?> actionPackBaseClass = binder.loadClass("actionPackBase");
        formAnimViewClass = binder.optionalClass("formAnimView");
        modelingDocClass = binder.loadClass("modelingDoc");
        editModeClass = binder.loadClass("editMode");
        deformerGuidClass = binder.loadClass("deformerGuid");
        drawableGuidClass = binder.loadClass("drawableGuid");
        artMeshClass = binder.loadClass("artMesh");
        glueClass = binder.loadClass("glue");
        this.artMeshSelectionClass = binder.optionalClass("artMeshSelection");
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
        completePackGetMainViewPanel = binder.optionalVirtual("completePackGetMainViewPanel", objUnary);
        glPanelGetWidth = binder.optionalVirtual("glPanelGetWidth", intUnary);
        glPanelGetHeight = binder.optionalVirtual("glPanelGetHeight", intUnary);
        appearanceSettingGetD = binder.optionalVirtual("appearanceSettingGetD", floatUnary);
        modelingViewGetOptionOrNull = null;
        cameraGetWrapper = binder.optionalVirtual("cameraGetWrapper", objUnary);
        cameraWrapperGetLookAt = binder.optionalVirtual("cameraWrapperGetLookAt", objUnary);
        vec3GetX = binder.optionalVirtual("vec3GetX", floatUnary);
        vec3GetY = binder.optionalVirtual("vec3GetY", floatUnary);
        vec3GetZ = binder.optionalVirtual("vec3GetZ", floatUnary);
        utilBGetMousePos = binder.optionalVirtual("utilBGetMousePos", objUnary);
        pointGetX = binder.optionalVirtual("pointGetX", intUnary);
        pointGetY = binder.optionalVirtual("pointGetY", intUnary);
        artMeshSettingGetShowPoint = binder.optionalVirtual("artMeshSettingGetShowPoint", boolUnary);
        canvasSettingGetShowPopupHovering = binder.optionalVirtual("canvasSettingGetShowPopupHovering", boolUnary);
        editModeIsEditing = binder.virtual("editModeIsEditing", boolUnary);
        selectionGetGuid = binder.virtual("selectionGetGuid", objUnary);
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
        devSettingGetHighLightDeformerChild = binder.optionalVirtual("devSettingGetHighLightDeformerChild", boolUnary);
        formAnimIsActive = binder.virtual(
                "formAnimIsActive", MethodType.methodType(boolean.class, Object.class, Object.class, Object.class));
        morphTargetUseExtended = binder.optionalVirtual(
                "morphTargetUseExtended", MethodType.methodType(boolean.class, Object.class, Object.class));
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
        controllableGetPreDeformForm = binder.optionalVirtual("controllableGetPreDeformForm", objUnary);
        controllableGetPreClampMorphedForm = binder.optionalVirtual("controllableGetPreClampMorphedForm", objUnary);
        controllableSetPreClampMorphedForm = binder.optionalVirtual("controllableSetPreClampMorphedForm", setObj);
        deformerSetDirtyDeformedForm = binder.virtual("deformerSetDirtyDeformedForm", setBool);
        deformerGetAffectedForm = binder.optionalVirtual("deformerGetAffectedForm", objUnary);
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
        warpDeformerSetDeformedForm = binder.optionalVirtual("warpDeformerSetDeformedForm", setObj);
        rotDeformerSetDeformedForm = binder.optionalVirtual("rotDeformerSetDeformedForm", setObj);
        sourceReinitInstance = binder.virtual("sourceReinitInstance", setObj);
        sourceGetKeyforms = binder.virtual("sourceGetKeyforms", objUnary);
        sourceGetDefaultKeyForm = binder.optionalVirtual("sourceGetDefaultKeyForm", objUnary);
        sourceGetExtKeyformGrid = binder.virtual("sourceGetExtKeyformGrid", objUnary);
        sourceGetKeyformGrid = binder.virtual("sourceGetKeyformGrid", objUnary);
        sourceGetCoordType = binder.virtual("sourceGetCoordType", objUnary);
        sourceGetMorphTargets = binder.virtual("sourceGetMorphTargets", objUnary);
        sourceGetMorphSet = binder.optionalVirtual("sourceGetMorphSet", objUnary);
        sourceGetExtMorphSet = binder.optionalVirtual("sourceGetExtMorphSet", objUnary);
        rotSourceGetUseBoneUi = binder.virtual("rotSourceGetUseBoneUi", boolUnary);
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
    }
}
