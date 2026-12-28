package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Prebound host call sites, field handles, and class checks for {@link NativeParameterControllerBridge}. */
final class NativeParameterControllerCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    final VerifiedMethodCallSite paramCtrlTrackSourceGroupSet;
    final VerifiedClassCheck paramCtrlGroupSetClass;
    final VerifiedMethodCallSite paramCtrlGroupSetMarkers;
    final VerifiedClassCheck paramCtrlMarkerClass;
    final VerifiedMethodCallSite paramCtrlMarkerGuid;
    final VerifiedMethodCallSite paramCtrlMarkerName;
    final VerifiedClassCheck paramCtrlLineMarkerClass;
    final VerifiedMethodCallSite paramCtrlMarkerStandAlone;
    final VerifiedMethodCallSite paramCtrlMarkerTargetAssessor;
    final VerifiedMethodCallSite paramCtrlMarkerSelectLock;
    final VerifiedMethodCallSite paramCtrlGroupSetPointList;
    final VerifiedMethodCallSite paramCtrlGroupSetAddPoint;
    final VerifiedMethodCallSite paramCtrlPointGuid;
    final VerifiedMethodCallSite paramCtrlGroupSetSetDirty;
    final VerifiedClassCheck artMeshParamCtrlPointClass;
    final VerifiedClassCheck instantDragEditPointClass;
    final VerifiedMethodCallSite artMeshParamCtrlPointSetOwnerArtMeshId;
    final VerifiedMethodCallSite artMeshParamCtrlPointSetTriangle;
    final VerifiedMethodCallSite artMeshParamCtrlPointRecoveryPoint;
    final VerifiedMethodCallSite vector2Set;
    final VerifiedMethodCallSite instantDragEditPointCanvasPos;
    final VerifiedMethodCallSite paramCtrlGroupSetRemovePoint;
    final VerifiedMethodCallSite paramCtrlJsonSerializerExport;
    final VerifiedMethodCallSite trackSourceGuid;
    final VerifiedMethodCallSite paramCtrlMarkerSetName;
    final VerifiedMethodCallSite paramCtrlMarkerSetStandAlone;
    final VerifiedMethodCallSite paramCtrlMarkerSetTargetAssessor;
    final VerifiedMethodCallSite paramCtrlMarkerSetSelectLock;
    final VerifiedFieldHandle paramCtrlJsonSerializerCompanion;
    final VerifiedClassCheck paramCtrlSingleMarkerClass;
    final VerifiedMethodCallSite paramCtrlMarkerTrackGuid;
    final VerifiedMethodCallSite paramCtrlSingleMarkerPointGuid;
    final VerifiedMethodCallSite paramCtrlGroupSetPoint;
    final VerifiedMethodCallSite paramCtrlLineMarkerStartPointGuid;
    final VerifiedMethodCallSite paramCtrlLineMarkerEndPointGuid;
    final VerifiedMethodCallSite sceneSourceParamCtrlCalcOrderSet;
    final VerifiedMethodCallSite paramCtrlCalcOrderSetRefresh;
    final VerifiedMethodCallSite paramCtrlCalcOrderSetList;
    final VerifiedMethodCallSite paramCtrlCalcGroupInfoGroupFromScene;
    final VerifiedMethodCallSite paramCtrlGroupHeadGuid;
    final VerifiedMethodCallSite paramCtrlCalcOrderSetUndo;
    final VerifiedMethodCallSite paramCtrlCalcGroupInfoSetEnabled;
    final VerifiedMethodCallSite paramCtrlCalcOrderSetSetList;
    final VerifiedFieldHandle paramCtrlBakeUtilsInstance;
    final VerifiedMethodCallSite paramCtrlBakeUtilsBakeGroups;
    final VerifiedMethodCallSite paramCtrlBakeUtilsPreviewBake;
    final VerifiedMethodCallSite paramCtrlTrackSourceGroupEffect;
    final VerifiedMethodCallSite paramCtrlGroupEffectRemoveMarkerAttrs;
    final VerifiedMethodCallSite paramCtrlGroupSetRemoveMarker;
    final VerifiedMethodCallSite paramCtrlGroupSetAddMarker;
    final VerifiedMethodCallSite paramCtrlTrackSourceOrAddGroupEffect;
    final VerifiedMethodCallSite paramCtrlGroupEffectAddMarkerAttrs;
    final VerifiedMethodCallSite paramCtrlCalcGroupInfoTrackGuid;
    final VerifiedMethodCallSite paramCtrlCalcGroupInfoEnabled;
    final VerifiedMethodCallSite paramCtrlGroupMarkers;
    final VerifiedMethodCallSite paramCtrlJsonSerializerImport;
    final VerifiedMethodCallSite paramCtrlTargetAssessorTargetMarkerGuid;
    final VerifiedMethodCallSite paramCtrlTargetAssessorTargetTrackGuid;
    final VerifiedClassCheck paramCtrlSingleAssessorClass;
    final VerifiedClassCheck paramCtrlDirectionAssessorClass;
    final VerifiedClassCheck paramCtrlAimAssessorClass;
    final VerifiedMethodCallSite paramCtrlAimAssessorEnablePreStartContact;
    final VerifiedMethodCallSite paramCtrlAimAssessorEnablePostEndContact;
    final VerifiedClassCheck paramCtrlAreaAssessorClass;
    final VerifiedMethodCallSite paramCtrlAreaAssessorEnablePreStartContact;
    final VerifiedMethodCallSite paramCtrlAreaAssessorEnablePostEndContact;
    final VerifiedMethodCallSite paramCtrlMarkerPointColor;
    final VerifiedMethodCallSite floatColorRed;
    final VerifiedMethodCallSite floatColorGreen;
    final VerifiedMethodCallSite floatColorBlue;
    final VerifiedMethodCallSite floatColorAlpha;
    final VerifiedMethodCallSite floatColorSetRed;
    final VerifiedMethodCallSite floatColorSetGreen;
    final VerifiedMethodCallSite floatColorSetBlue;
    final VerifiedMethodCallSite floatColorSetAlpha;
    final VerifiedMethodCallSite paramCtrlAimAssessorSetEnablePreStartContact;
    final VerifiedMethodCallSite paramCtrlAimAssessorSetEnablePostEndContact;
    final VerifiedMethodCallSite paramCtrlAreaAssessorSetEnablePreStartContact;
    final VerifiedMethodCallSite paramCtrlAreaAssessorSetEnablePostEndContact;
    final VerifiedMethodCallSite sceneSourceRootTrack;
    final VerifiedClassCheck paramCtrlTrackSourceClass;
    final VerifiedClassCheck trackGroupClass;
    final VerifiedMethodCallSite trackGroupChildren;
    final VerifiedMethodCallSite paramCtrlMarkerAddOrRemoveControlParam;
    final VerifiedMethodCallSite effectAttrs;
    final VerifiedMethodCallSite attrId;
    final VerifiedMethodCallSite attrSetValueAuto;
    final VerifiedMethodCallSite attrValue;
    final VerifiedMethodCallSite appControllerInstance;
    final VerifiedMethodCallSite appControllerCurrentProject;
    final VerifiedClassCheck projectClass;
    final VerifiedMethodCallSite modelSourceGuid;
    final VerifiedMethodCallSite projectChildren;
    final VerifiedClassCheck animationFileContentClass;
    final VerifiedMethodCallSite animationFileContentAnimation;
    final VerifiedMethodCallSite animationScenes;
    final VerifiedClassCheck trackModelClass;
    final VerifiedMethodCallSite trackModelModel;
    final VerifiedMethodCallSite trackModelResourceRef;
    final VerifiedMethodCallSite resourceFileSrcFile;
    final VerifiedMethodCallSite fileContentFile;
    final VerifiedMethodCallSite paramCtrlPointCanUseEffector;
    final VerifiedMethodCallSite artMeshParamCtrlPointOwnerArtMeshId;
    final VerifiedMethodCallSite artMeshParamCtrlPointTriangle;
    final VerifiedMethodCallSite pointInTrianglePtIndex1;
    final VerifiedMethodCallSite pointInTriangleWeight1;
    final VerifiedMethodCallSite pointInTrianglePtIndex2;
    final VerifiedMethodCallSite pointInTriangleWeight2;
    final VerifiedMethodCallSite pointInTrianglePtIndex3;
    final VerifiedMethodCallSite pointInTriangleWeight3;
    final VerifiedMethodCallSite vector2X;
    final VerifiedMethodCallSite vector2Y;
    final VerifiedMethodCallSite paramCtrlLineMarkerSetStartPointGuid;
    final VerifiedMethodCallSite paramCtrlLineMarkerSetEndPointGuid;
    final VerifiedMethodCallSite paramCtrlSingleMarkerSetPointGuid;
    final VerifiedMethodCallSite paramCtrlMarkerControlParamIds;
    final VerifiedMethodCallSite paramCtrlMarkerPointGuids;
    final VerifiedMethodCallSite undoAdd;
    final VerifiedMethodCallSite idValue;
    final VerifiedMethodCallSite guidValue;
    final VerifiedClassCheck paramCtrlTrackProviderClass;
    final VerifiedMethodCallSite paramCtrlTrackProviderAllTracks;
    final VerifiedConstructorCallSite parameterIdCreate;
    final VerifiedConstructorCallSite simpleUndoCreate;
    final VerifiedConstructorCallSite paramCtrlSingleMarkerCreate;
    final VerifiedConstructorCallSite paramCtrlLineMarkerCreate;
    final VerifiedConstructorCallSite paramCtrlSingleAssessorCreate;
    final VerifiedConstructorCallSite paramCtrlDirectionAssessorCreate;
    final VerifiedConstructorCallSite paramCtrlAimAssessorCreate;
    final VerifiedConstructorCallSite paramCtrlAreaAssessorCreate;
    final VerifiedConstructorCallSite paramCtrlJsonSerializerCreate;
    final VerifiedConstructorCallSite cArrayListCreate;
    final VerifiedConstructorCallSite paramCtrlSingleMarkerCreateWithPoint;
    final VerifiedConstructorCallSite paramCtrlLineMarkerCreateWithPoints;
    final VerifiedConstructorCallSite drawableIdCreate;
    final VerifiedConstructorCallSite vector2Create;
    final VerifiedConstructorCallSite artMeshParamCtrlPointCreate;
    final VerifiedConstructorCallSite instantDragEditPointCreate;
    final VerifiedConstructorCallSite pointInTriangleCreate;

    private NativeParameterControllerCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.paramCtrlTrackSourceGroupSet =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-source.group-set");
        this.paramCtrlGroupSetClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-group-set.class");
        this.paramCtrlGroupSetMarkers = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.markers");
        this.paramCtrlMarkerClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-marker.class");
        this.paramCtrlMarkerGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.guid");
        this.paramCtrlMarkerName = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.name");
        this.paramCtrlLineMarkerClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-line-marker.class");
        this.paramCtrlMarkerStandAlone = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.stand-alone");
        this.paramCtrlMarkerTargetAssessor =
                bundle.bindOptional("cubism.editor-model.param-ctrl-marker.target-assessor");
        this.paramCtrlMarkerSelectLock = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.select-lock");
        this.paramCtrlGroupSetPointList = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.point-list");
        this.paramCtrlGroupSetAddPoint = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.add-point");
        this.paramCtrlPointGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-point.guid");
        this.paramCtrlGroupSetSetDirty = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.set-dirty");
        this.artMeshParamCtrlPointClass =
                bundle.bindClassOptional("cubism.editor-model.art-mesh-param-ctrl-point.class");
        this.instantDragEditPointClass = bundle.bindClassOptional("cubism.editor-model.instant-drag-edit-point.class");
        this.artMeshParamCtrlPointSetOwnerArtMeshId =
                bundle.bindOptional("cubism.editor-model.art-mesh-param-ctrl-point.set-owner-art-mesh-id");
        this.artMeshParamCtrlPointSetTriangle =
                bundle.bindOptional("cubism.editor-model.art-mesh-param-ctrl-point.set-triangle");
        this.artMeshParamCtrlPointRecoveryPoint =
                bundle.bindOptional("cubism.editor-model.art-mesh-param-ctrl-point.recovery-point");
        this.vector2Set = bundle.bindOptional("cubism.editor-model.vector2.set");
        this.instantDragEditPointCanvasPos =
                bundle.bindOptional("cubism.editor-model.instant-drag-edit-point.canvas-pos");
        this.paramCtrlGroupSetRemovePoint =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.remove-point");
        this.paramCtrlJsonSerializerExport =
                bundle.bindOptional("cubism.editor-model.param-ctrl-json-serializer.export");
        this.trackSourceGuid = bundle.bindOptional("cubism.editor-model.track-source.guid");
        this.paramCtrlMarkerSetName = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.set-name");
        this.paramCtrlMarkerSetStandAlone =
                bundle.bindOptional("cubism.editor-model.param-ctrl-marker.set-stand-alone");
        this.paramCtrlMarkerSetTargetAssessor =
                bundle.bindOptional("cubism.editor-model.param-ctrl-marker.set-target-assessor");
        this.paramCtrlMarkerSetSelectLock =
                bundle.bindOptional("cubism.editor-model.param-ctrl-marker.set-select-lock");
        this.paramCtrlJsonSerializerCompanion =
                bundle.bindStaticFieldOptional("cubism.editor-model.param-ctrl-json-serializer.companion");
        this.paramCtrlSingleMarkerClass =
                bundle.bindClassOptional("cubism.editor-model.param-ctrl-single-marker.class");
        this.paramCtrlMarkerTrackGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.track-guid");
        this.paramCtrlSingleMarkerPointGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-single-marker.point-guid");
        this.paramCtrlGroupSetPoint = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.point");
        this.paramCtrlLineMarkerStartPointGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-line-marker.start-point-guid");
        this.paramCtrlLineMarkerEndPointGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-line-marker.end-point-guid");
        this.sceneSourceParamCtrlCalcOrderSet =
                bundle.bindOptional("cubism.editor-model.scene-source.param-ctrl-calc-order-set");
        this.paramCtrlCalcOrderSetRefresh =
                bundle.bindOptional("cubism.editor-model.param-ctrl-calc-order-set.refresh");
        this.paramCtrlCalcOrderSetList = bundle.bindOptional("cubism.editor-model.param-ctrl-calc-order-set.list");
        this.paramCtrlCalcGroupInfoGroupFromScene =
                bundle.bindOptional("cubism.editor-model.param-ctrl-calc-group-info.group-from-scene");
        this.paramCtrlGroupHeadGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-group.head-guid");
        this.paramCtrlCalcOrderSetUndo = bundle.bindOptional("cubism.editor-model.param-ctrl-calc-order-set.undo");
        this.paramCtrlCalcGroupInfoSetEnabled =
                bundle.bindOptional("cubism.editor-model.param-ctrl-calc-group-info.set-enabled");
        this.paramCtrlCalcOrderSetSetList =
                bundle.bindOptional("cubism.editor-model.param-ctrl-calc-order-set.set-list");
        this.paramCtrlBakeUtilsInstance =
                bundle.bindStaticFieldOptional("cubism.editor-model.param-ctrl-bake-utils.instance");
        this.paramCtrlBakeUtilsBakeGroups =
                bundle.bindOptional("cubism.editor-model.param-ctrl-bake-utils.bake-groups");
        this.paramCtrlBakeUtilsPreviewBake =
                bundle.bindOptional("cubism.editor-model.param-ctrl-bake-utils.preview-bake");
        this.paramCtrlTrackSourceGroupEffect =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-source.group-effect");
        this.paramCtrlGroupEffectRemoveMarkerAttrs =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs");
        this.paramCtrlGroupSetRemoveMarker =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.remove-marker");
        this.paramCtrlGroupSetAddMarker = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.add-marker");
        this.paramCtrlTrackSourceOrAddGroupEffect =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-source.or-add-group-effect");
        this.paramCtrlGroupEffectAddMarkerAttrs =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.add-marker-attrs");
        this.paramCtrlCalcGroupInfoTrackGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-calc-group-info.track-guid");
        this.paramCtrlCalcGroupInfoEnabled =
                bundle.bindOptional("cubism.editor-model.param-ctrl-calc-group-info.enabled");
        this.paramCtrlGroupMarkers = bundle.bindOptional("cubism.editor-model.param-ctrl-group.markers");
        this.paramCtrlJsonSerializerImport =
                bundle.bindOptional("cubism.editor-model.param-ctrl-json-serializer.import");
        this.paramCtrlTargetAssessorTargetMarkerGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-target-assessor.target-marker-guid");
        this.paramCtrlTargetAssessorTargetTrackGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-target-assessor.target-track-guid");
        this.paramCtrlSingleAssessorClass =
                bundle.bindClassOptional("cubism.editor-model.param-ctrl-single-assessor.class");
        this.paramCtrlDirectionAssessorClass =
                bundle.bindClassOptional("cubism.editor-model.param-ctrl-direction-assessor.class");
        this.paramCtrlAimAssessorClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-aim-assessor.class");
        this.paramCtrlAimAssessorEnablePreStartContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-aim-assessor.enable-pre-start-contact");
        this.paramCtrlAimAssessorEnablePostEndContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-aim-assessor.enable-post-end-contact");
        this.paramCtrlAreaAssessorClass =
                bundle.bindClassOptional("cubism.editor-model.param-ctrl-area-assessor.class");
        this.paramCtrlAreaAssessorEnablePreStartContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-area-assessor.enable-pre-start-contact");
        this.paramCtrlAreaAssessorEnablePostEndContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-area-assessor.enable-post-end-contact");
        this.paramCtrlMarkerPointColor = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.point-color");
        this.floatColorRed = bundle.bindOptional("cubism.editor-model.float-color.red");
        this.floatColorGreen = bundle.bindOptional("cubism.editor-model.float-color.green");
        this.floatColorBlue = bundle.bindOptional("cubism.editor-model.float-color.blue");
        this.floatColorAlpha = bundle.bindOptional("cubism.editor-model.float-color.alpha");
        this.floatColorSetRed = bundle.bindOptional("cubism.editor-model.float-color.set-red");
        this.floatColorSetGreen = bundle.bindOptional("cubism.editor-model.float-color.set-green");
        this.floatColorSetBlue = bundle.bindOptional("cubism.editor-model.float-color.set-blue");
        this.floatColorSetAlpha = bundle.bindOptional("cubism.editor-model.float-color.set-alpha");
        this.paramCtrlAimAssessorSetEnablePreStartContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-aim-assessor.set-enable-pre-start-contact");
        this.paramCtrlAimAssessorSetEnablePostEndContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-aim-assessor.set-enable-post-end-contact");
        this.paramCtrlAreaAssessorSetEnablePreStartContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-area-assessor.set-enable-pre-start-contact");
        this.paramCtrlAreaAssessorSetEnablePostEndContact =
                bundle.bindOptional("cubism.editor-model.param-ctrl-area-assessor.set-enable-post-end-contact");
        this.sceneSourceRootTrack = bundle.bindOptional("cubism.editor-model.scene-source.root-track");
        this.paramCtrlTrackSourceClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-track-source.class");
        this.trackGroupClass = bundle.bindClassOptional("cubism.editor-model.track-group.class");
        this.trackGroupChildren = bundle.bindOptional("cubism.editor-model.track-group.children");
        this.paramCtrlMarkerAddOrRemoveControlParam =
                bundle.bindOptional("cubism.editor-model.param-ctrl-marker.add-or-remove-control-param");
        this.effectAttrs = bundle.bindOptional("cubism.editor-model.effect.attrs");
        this.attrId = bundle.bindOptional("cubism.editor-model.attr.id");
        this.attrSetValueAuto = bundle.bindOptional("cubism.editor-model.attr.set-value-auto");
        this.attrValue = bundle.bindOptional("cubism.editor-model.attr.value");
        this.appControllerInstance = bundle.bindStaticOptional("cubism.editor-model.app-controller.instance");
        this.appControllerCurrentProject = bundle.bindOptional("cubism.editor-model.app-controller.current-project");
        this.projectClass = bundle.bindClassOptional("cubism.editor-model.project.class");
        this.modelSourceGuid = bundle.bindOptional("cubism.editor-model.model-source.guid");
        this.projectChildren = bundle.bindOptional("cubism.editor-model.project.children");
        this.animationFileContentClass = bundle.bindClassOptional("cubism.editor-model.animation-file-content.class");
        this.animationFileContentAnimation =
                bundle.bindOptional("cubism.editor-model.animation-file-content.animation");
        this.animationScenes = bundle.bindOptional("cubism.editor-model.animation.scenes");
        this.trackModelClass = bundle.bindClassOptional("cubism.editor-model.track-model.class");
        this.trackModelModel = bundle.bindOptional("cubism.editor-model.track-model.model");
        this.trackModelResourceRef = bundle.bindOptional("cubism.editor-model.track-model.resource-ref");
        this.resourceFileSrcFile = bundle.bindOptional("cubism.editor-model.resource-file.src-file");
        this.fileContentFile = bundle.bindOptional("cubism.editor-model.file-content.file");
        this.paramCtrlPointCanUseEffector =
                bundle.bindOptional("cubism.editor-model.param-ctrl-point.can-use-effector");
        this.artMeshParamCtrlPointOwnerArtMeshId =
                bundle.bindOptional("cubism.editor-model.art-mesh-param-ctrl-point.owner-art-mesh-id");
        this.artMeshParamCtrlPointTriangle =
                bundle.bindOptional("cubism.editor-model.art-mesh-param-ctrl-point.triangle");
        this.pointInTrianglePtIndex1 = bundle.bindOptional("cubism.editor-model.point-in-triangle.pt-index-1");
        this.pointInTriangleWeight1 = bundle.bindOptional("cubism.editor-model.point-in-triangle.weight-1");
        this.pointInTrianglePtIndex2 = bundle.bindOptional("cubism.editor-model.point-in-triangle.pt-index-2");
        this.pointInTriangleWeight2 = bundle.bindOptional("cubism.editor-model.point-in-triangle.weight-2");
        this.pointInTrianglePtIndex3 = bundle.bindOptional("cubism.editor-model.point-in-triangle.pt-index-3");
        this.pointInTriangleWeight3 = bundle.bindOptional("cubism.editor-model.point-in-triangle.weight-3");
        this.vector2X = bundle.bindOptional("cubism.editor-model.vector2.x");
        this.vector2Y = bundle.bindOptional("cubism.editor-model.vector2.y");
        this.paramCtrlLineMarkerSetStartPointGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-line-marker.set-start-point-guid");
        this.paramCtrlLineMarkerSetEndPointGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-line-marker.set-end-point-guid");
        this.paramCtrlSingleMarkerSetPointGuid =
                bundle.bindOptional("cubism.editor-model.param-ctrl-single-marker.set-point-guid");
        this.paramCtrlMarkerControlParamIds =
                bundle.bindOptional("cubism.editor-model.param-ctrl-marker.control-param-ids");
        this.paramCtrlMarkerPointGuids = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.point-guids");
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.paramCtrlTrackProviderClass =
                bundle.bindClassOptional("cubism.editor-model.param-ctrl-track-provider.class");
        this.paramCtrlTrackProviderAllTracks =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-provider.all-tracks");
        this.parameterIdCreate = bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PARAMETER_ID_CREATE);
        this.simpleUndoCreate = bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_SIMPLE_UNDO_CREATE);
        this.paramCtrlSingleMarkerCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_SINGLE_CREATE);
        this.paramCtrlLineMarkerCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_LINE_CREATE);
        this.paramCtrlSingleAssessorCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_SINGLE_ASSESSOR_CREATE);
        this.paramCtrlDirectionAssessorCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_DIRECTION_ASSESSOR_CREATE);
        this.paramCtrlAimAssessorCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_AIM_ASSESSOR_CREATE);
        this.paramCtrlAreaAssessorCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_AREA_ASSESSOR_CREATE);
        this.paramCtrlJsonSerializerCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_JSON_CREATE);
        this.cArrayListCreate = bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_C_ARRAY_LIST_CREATE);
        this.paramCtrlSingleMarkerCreateWithPoint =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_SINGLE_CREATE_WITH_POINT);
        this.paramCtrlLineMarkerCreateWithPoints =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_PC_LINE_CREATE_WITH_POINTS);
        this.drawableIdCreate = bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_DRAWABLE_ID_CREATE);
        this.vector2Create = bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_VECTOR2_CREATE);
        this.artMeshParamCtrlPointCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_ART_MESH_POINT_CREATE);
        this.instantDragEditPointCreate =
                bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_INSTANT_DRAG_POINT_CREATE);
        this.pointInTriangleCreate = bundle.bindConstructorOptional(ParameterControllerAliases.ALIAS_TRIANGLE_CREATE);
    }

    static NativeParameterControllerCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, NativeParameterControllerCallSites::new);
    }

    VerifiedMethodCallSite paramCtrlTrackSourceGroupSet() {
        return require(paramCtrlTrackSourceGroupSet, "cubism.editor-model.param-ctrl-track-source.group-set");
    }

    VerifiedClassCheck paramCtrlGroupSetClass() {
        return require(paramCtrlGroupSetClass, "cubism.editor-model.param-ctrl-group-set.class");
    }

    VerifiedMethodCallSite paramCtrlGroupSetMarkers() {
        return require(paramCtrlGroupSetMarkers, "cubism.editor-model.param-ctrl-group-set.markers");
    }

    VerifiedClassCheck paramCtrlMarkerClass() {
        return require(paramCtrlMarkerClass, "cubism.editor-model.param-ctrl-marker.class");
    }

    VerifiedMethodCallSite paramCtrlMarkerGuid() {
        return require(paramCtrlMarkerGuid, "cubism.editor-model.param-ctrl-marker.guid");
    }

    VerifiedMethodCallSite paramCtrlMarkerName() {
        return require(paramCtrlMarkerName, "cubism.editor-model.param-ctrl-marker.name");
    }

    VerifiedClassCheck paramCtrlLineMarkerClass() {
        return require(paramCtrlLineMarkerClass, "cubism.editor-model.param-ctrl-line-marker.class");
    }

    VerifiedMethodCallSite paramCtrlMarkerStandAlone() {
        return require(paramCtrlMarkerStandAlone, "cubism.editor-model.param-ctrl-marker.stand-alone");
    }

    VerifiedMethodCallSite paramCtrlMarkerTargetAssessor() {
        return require(paramCtrlMarkerTargetAssessor, "cubism.editor-model.param-ctrl-marker.target-assessor");
    }

    VerifiedMethodCallSite paramCtrlMarkerSelectLock() {
        return require(paramCtrlMarkerSelectLock, "cubism.editor-model.param-ctrl-marker.select-lock");
    }

    VerifiedMethodCallSite paramCtrlGroupSetPointList() {
        return require(paramCtrlGroupSetPointList, "cubism.editor-model.param-ctrl-group-set.point-list");
    }

    VerifiedMethodCallSite paramCtrlGroupSetAddPoint() {
        return require(paramCtrlGroupSetAddPoint, "cubism.editor-model.param-ctrl-group-set.add-point");
    }

    VerifiedMethodCallSite paramCtrlPointGuid() {
        return require(paramCtrlPointGuid, "cubism.editor-model.param-ctrl-point.guid");
    }

    VerifiedMethodCallSite paramCtrlGroupSetSetDirty() {
        return require(paramCtrlGroupSetSetDirty, "cubism.editor-model.param-ctrl-group-set.set-dirty");
    }

    VerifiedClassCheck artMeshParamCtrlPointClass() {
        return require(artMeshParamCtrlPointClass, "cubism.editor-model.art-mesh-param-ctrl-point.class");
    }

    VerifiedClassCheck instantDragEditPointClass() {
        return require(instantDragEditPointClass, "cubism.editor-model.instant-drag-edit-point.class");
    }

    VerifiedMethodCallSite artMeshParamCtrlPointSetOwnerArtMeshId() {
        return require(
                artMeshParamCtrlPointSetOwnerArtMeshId,
                "cubism.editor-model.art-mesh-param-ctrl-point.set-owner-art-mesh-id");
    }

    VerifiedMethodCallSite artMeshParamCtrlPointSetTriangle() {
        return require(artMeshParamCtrlPointSetTriangle, "cubism.editor-model.art-mesh-param-ctrl-point.set-triangle");
    }

    VerifiedMethodCallSite artMeshParamCtrlPointRecoveryPoint() {
        return require(
                artMeshParamCtrlPointRecoveryPoint, "cubism.editor-model.art-mesh-param-ctrl-point.recovery-point");
    }

    VerifiedMethodCallSite vector2Set() {
        return require(vector2Set, "cubism.editor-model.vector2.set");
    }

    VerifiedMethodCallSite instantDragEditPointCanvasPos() {
        return require(instantDragEditPointCanvasPos, "cubism.editor-model.instant-drag-edit-point.canvas-pos");
    }

    VerifiedMethodCallSite paramCtrlGroupSetRemovePoint() {
        return require(paramCtrlGroupSetRemovePoint, "cubism.editor-model.param-ctrl-group-set.remove-point");
    }

    VerifiedMethodCallSite paramCtrlJsonSerializerExport() {
        return require(paramCtrlJsonSerializerExport, "cubism.editor-model.param-ctrl-json-serializer.export");
    }

    VerifiedMethodCallSite trackSourceGuid() {
        return require(trackSourceGuid, "cubism.editor-model.track-source.guid");
    }

    VerifiedMethodCallSite paramCtrlMarkerSetName() {
        return require(paramCtrlMarkerSetName, "cubism.editor-model.param-ctrl-marker.set-name");
    }

    VerifiedMethodCallSite paramCtrlMarkerSetStandAlone() {
        return require(paramCtrlMarkerSetStandAlone, "cubism.editor-model.param-ctrl-marker.set-stand-alone");
    }

    VerifiedMethodCallSite paramCtrlMarkerSetTargetAssessor() {
        return require(paramCtrlMarkerSetTargetAssessor, "cubism.editor-model.param-ctrl-marker.set-target-assessor");
    }

    VerifiedMethodCallSite paramCtrlMarkerSetSelectLock() {
        return require(paramCtrlMarkerSetSelectLock, "cubism.editor-model.param-ctrl-marker.set-select-lock");
    }

    VerifiedFieldHandle paramCtrlJsonSerializerCompanion() {
        return require(paramCtrlJsonSerializerCompanion, "cubism.editor-model.param-ctrl-json-serializer.companion");
    }

    VerifiedClassCheck paramCtrlSingleMarkerClass() {
        return require(paramCtrlSingleMarkerClass, "cubism.editor-model.param-ctrl-single-marker.class");
    }

    VerifiedMethodCallSite paramCtrlMarkerTrackGuid() {
        return require(paramCtrlMarkerTrackGuid, "cubism.editor-model.param-ctrl-marker.track-guid");
    }

    VerifiedMethodCallSite paramCtrlSingleMarkerPointGuid() {
        return require(paramCtrlSingleMarkerPointGuid, "cubism.editor-model.param-ctrl-single-marker.point-guid");
    }

    VerifiedMethodCallSite paramCtrlGroupSetPoint() {
        return require(paramCtrlGroupSetPoint, "cubism.editor-model.param-ctrl-group-set.point");
    }

    VerifiedMethodCallSite paramCtrlLineMarkerStartPointGuid() {
        return require(
                paramCtrlLineMarkerStartPointGuid, "cubism.editor-model.param-ctrl-line-marker.start-point-guid");
    }

    VerifiedMethodCallSite paramCtrlLineMarkerEndPointGuid() {
        return require(paramCtrlLineMarkerEndPointGuid, "cubism.editor-model.param-ctrl-line-marker.end-point-guid");
    }

    VerifiedMethodCallSite sceneSourceParamCtrlCalcOrderSet() {
        return require(sceneSourceParamCtrlCalcOrderSet, "cubism.editor-model.scene-source.param-ctrl-calc-order-set");
    }

    VerifiedMethodCallSite paramCtrlCalcOrderSetRefresh() {
        return require(paramCtrlCalcOrderSetRefresh, "cubism.editor-model.param-ctrl-calc-order-set.refresh");
    }

    VerifiedMethodCallSite paramCtrlCalcOrderSetList() {
        return require(paramCtrlCalcOrderSetList, "cubism.editor-model.param-ctrl-calc-order-set.list");
    }

    VerifiedMethodCallSite paramCtrlCalcGroupInfoGroupFromScene() {
        return require(
                paramCtrlCalcGroupInfoGroupFromScene,
                "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene");
    }

    VerifiedMethodCallSite paramCtrlGroupHeadGuid() {
        return require(paramCtrlGroupHeadGuid, "cubism.editor-model.param-ctrl-group.head-guid");
    }

    VerifiedMethodCallSite paramCtrlCalcOrderSetUndo() {
        return require(paramCtrlCalcOrderSetUndo, "cubism.editor-model.param-ctrl-calc-order-set.undo");
    }

    VerifiedMethodCallSite paramCtrlCalcGroupInfoSetEnabled() {
        return require(paramCtrlCalcGroupInfoSetEnabled, "cubism.editor-model.param-ctrl-calc-group-info.set-enabled");
    }

    VerifiedMethodCallSite paramCtrlCalcOrderSetSetList() {
        return require(paramCtrlCalcOrderSetSetList, "cubism.editor-model.param-ctrl-calc-order-set.set-list");
    }

    VerifiedFieldHandle paramCtrlBakeUtilsInstance() {
        return require(paramCtrlBakeUtilsInstance, "cubism.editor-model.param-ctrl-bake-utils.instance");
    }

    VerifiedMethodCallSite paramCtrlBakeUtilsBakeGroups() {
        return require(paramCtrlBakeUtilsBakeGroups, "cubism.editor-model.param-ctrl-bake-utils.bake-groups");
    }

    VerifiedMethodCallSite paramCtrlBakeUtilsPreviewBake() {
        return require(paramCtrlBakeUtilsPreviewBake, "cubism.editor-model.param-ctrl-bake-utils.preview-bake");
    }

    VerifiedMethodCallSite paramCtrlTrackSourceGroupEffect() {
        return require(paramCtrlTrackSourceGroupEffect, "cubism.editor-model.param-ctrl-track-source.group-effect");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectRemoveMarkerAttrs() {
        return require(
                paramCtrlGroupEffectRemoveMarkerAttrs,
                "cubism.editor-model.param-ctrl-group-effect.remove-marker-attrs");
    }

    VerifiedMethodCallSite paramCtrlGroupSetRemoveMarker() {
        return require(paramCtrlGroupSetRemoveMarker, "cubism.editor-model.param-ctrl-group-set.remove-marker");
    }

    VerifiedMethodCallSite paramCtrlGroupSetAddMarker() {
        return require(paramCtrlGroupSetAddMarker, "cubism.editor-model.param-ctrl-group-set.add-marker");
    }

    VerifiedMethodCallSite paramCtrlTrackSourceOrAddGroupEffect() {
        return require(
                paramCtrlTrackSourceOrAddGroupEffect,
                "cubism.editor-model.param-ctrl-track-source.or-add-group-effect");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectAddMarkerAttrs() {
        return require(
                paramCtrlGroupEffectAddMarkerAttrs, "cubism.editor-model.param-ctrl-group-effect.add-marker-attrs");
    }

    VerifiedMethodCallSite paramCtrlCalcGroupInfoTrackGuid() {
        return require(paramCtrlCalcGroupInfoTrackGuid, "cubism.editor-model.param-ctrl-calc-group-info.track-guid");
    }

    VerifiedMethodCallSite paramCtrlCalcGroupInfoEnabled() {
        return require(paramCtrlCalcGroupInfoEnabled, "cubism.editor-model.param-ctrl-calc-group-info.enabled");
    }

    VerifiedMethodCallSite paramCtrlGroupMarkers() {
        return require(paramCtrlGroupMarkers, "cubism.editor-model.param-ctrl-group.markers");
    }

    VerifiedMethodCallSite paramCtrlJsonSerializerImport() {
        return require(paramCtrlJsonSerializerImport, "cubism.editor-model.param-ctrl-json-serializer.import");
    }

    VerifiedMethodCallSite paramCtrlTargetAssessorTargetMarkerGuid() {
        return require(
                paramCtrlTargetAssessorTargetMarkerGuid,
                "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid");
    }

    VerifiedMethodCallSite paramCtrlTargetAssessorTargetTrackGuid() {
        return require(
                paramCtrlTargetAssessorTargetTrackGuid,
                "cubism.editor-model.param-ctrl-target-assessor.target-track-guid");
    }

    VerifiedClassCheck paramCtrlSingleAssessorClass() {
        return require(paramCtrlSingleAssessorClass, "cubism.editor-model.param-ctrl-single-assessor.class");
    }

    VerifiedClassCheck paramCtrlDirectionAssessorClass() {
        return require(paramCtrlDirectionAssessorClass, "cubism.editor-model.param-ctrl-direction-assessor.class");
    }

    VerifiedClassCheck paramCtrlAimAssessorClass() {
        return require(paramCtrlAimAssessorClass, "cubism.editor-model.param-ctrl-aim-assessor.class");
    }

    VerifiedMethodCallSite paramCtrlAimAssessorEnablePreStartContact() {
        return require(
                paramCtrlAimAssessorEnablePreStartContact,
                "cubism.editor-model.param-ctrl-aim-assessor.enable-pre-start-contact");
    }

    VerifiedMethodCallSite paramCtrlAimAssessorEnablePostEndContact() {
        return require(
                paramCtrlAimAssessorEnablePostEndContact,
                "cubism.editor-model.param-ctrl-aim-assessor.enable-post-end-contact");
    }

    VerifiedClassCheck paramCtrlAreaAssessorClass() {
        return require(paramCtrlAreaAssessorClass, "cubism.editor-model.param-ctrl-area-assessor.class");
    }

    VerifiedMethodCallSite paramCtrlAreaAssessorEnablePreStartContact() {
        return require(
                paramCtrlAreaAssessorEnablePreStartContact,
                "cubism.editor-model.param-ctrl-area-assessor.enable-pre-start-contact");
    }

    VerifiedMethodCallSite paramCtrlAreaAssessorEnablePostEndContact() {
        return require(
                paramCtrlAreaAssessorEnablePostEndContact,
                "cubism.editor-model.param-ctrl-area-assessor.enable-post-end-contact");
    }

    VerifiedMethodCallSite paramCtrlMarkerPointColor() {
        return require(paramCtrlMarkerPointColor, "cubism.editor-model.param-ctrl-marker.point-color");
    }

    VerifiedMethodCallSite floatColorRed() {
        return require(floatColorRed, "cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return require(floatColorGreen, "cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return require(floatColorBlue, "cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return require(floatColorAlpha, "cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return require(floatColorSetRed, "cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return require(floatColorSetGreen, "cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return require(floatColorSetBlue, "cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return require(floatColorSetAlpha, "cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite paramCtrlAimAssessorSetEnablePreStartContact() {
        return require(
                paramCtrlAimAssessorSetEnablePreStartContact,
                "cubism.editor-model.param-ctrl-aim-assessor.set-enable-pre-start-contact");
    }

    VerifiedMethodCallSite paramCtrlAimAssessorSetEnablePostEndContact() {
        return require(
                paramCtrlAimAssessorSetEnablePostEndContact,
                "cubism.editor-model.param-ctrl-aim-assessor.set-enable-post-end-contact");
    }

    VerifiedMethodCallSite paramCtrlAreaAssessorSetEnablePreStartContact() {
        return require(
                paramCtrlAreaAssessorSetEnablePreStartContact,
                "cubism.editor-model.param-ctrl-area-assessor.set-enable-pre-start-contact");
    }

    VerifiedMethodCallSite paramCtrlAreaAssessorSetEnablePostEndContact() {
        return require(
                paramCtrlAreaAssessorSetEnablePostEndContact,
                "cubism.editor-model.param-ctrl-area-assessor.set-enable-post-end-contact");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return require(sceneSourceRootTrack, "cubism.editor-model.scene-source.root-track");
    }

    VerifiedClassCheck paramCtrlTrackSourceClass() {
        return require(paramCtrlTrackSourceClass, "cubism.editor-model.param-ctrl-track-source.class");
    }

    VerifiedClassCheck trackGroupClass() {
        return require(trackGroupClass, "cubism.editor-model.track-group.class");
    }

    VerifiedMethodCallSite trackGroupChildren() {
        return require(trackGroupChildren, "cubism.editor-model.track-group.children");
    }

    VerifiedMethodCallSite paramCtrlMarkerAddOrRemoveControlParam() {
        return require(
                paramCtrlMarkerAddOrRemoveControlParam,
                "cubism.editor-model.param-ctrl-marker.add-or-remove-control-param");
    }

    VerifiedMethodCallSite effectAttrs() {
        return require(effectAttrs, "cubism.editor-model.effect.attrs");
    }

    VerifiedMethodCallSite attrId() {
        return require(attrId, "cubism.editor-model.attr.id");
    }

    VerifiedMethodCallSite attrSetValueAuto() {
        return require(attrSetValueAuto, "cubism.editor-model.attr.set-value-auto");
    }

    VerifiedMethodCallSite attrValue() {
        return require(attrValue, "cubism.editor-model.attr.value");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return require(appControllerInstance, "cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite appControllerCurrentProject() {
        return require(appControllerCurrentProject, "cubism.editor-model.app-controller.current-project");
    }

    VerifiedClassCheck projectClass() {
        return require(projectClass, "cubism.editor-model.project.class");
    }

    VerifiedMethodCallSite modelSourceGuid() {
        return require(modelSourceGuid, "cubism.editor-model.model-source.guid");
    }

    VerifiedMethodCallSite projectChildren() {
        return require(projectChildren, "cubism.editor-model.project.children");
    }

    VerifiedClassCheck animationFileContentClass() {
        return require(animationFileContentClass, "cubism.editor-model.animation-file-content.class");
    }

    VerifiedMethodCallSite animationFileContentAnimation() {
        return require(animationFileContentAnimation, "cubism.editor-model.animation-file-content.animation");
    }

    VerifiedMethodCallSite animationScenes() {
        return require(animationScenes, "cubism.editor-model.animation.scenes");
    }

    VerifiedClassCheck trackModelClass() {
        return require(trackModelClass, "cubism.editor-model.track-model.class");
    }

    VerifiedMethodCallSite trackModelModel() {
        return require(trackModelModel, "cubism.editor-model.track-model.model");
    }

    VerifiedMethodCallSite trackModelResourceRef() {
        return require(trackModelResourceRef, "cubism.editor-model.track-model.resource-ref");
    }

    VerifiedMethodCallSite resourceFileSrcFile() {
        return require(resourceFileSrcFile, "cubism.editor-model.resource-file.src-file");
    }

    VerifiedMethodCallSite fileContentFile() {
        return require(fileContentFile, "cubism.editor-model.file-content.file");
    }

    VerifiedMethodCallSite paramCtrlPointCanUseEffector() {
        return require(paramCtrlPointCanUseEffector, "cubism.editor-model.param-ctrl-point.can-use-effector");
    }

    VerifiedMethodCallSite artMeshParamCtrlPointOwnerArtMeshId() {
        return require(
                artMeshParamCtrlPointOwnerArtMeshId, "cubism.editor-model.art-mesh-param-ctrl-point.owner-art-mesh-id");
    }

    VerifiedMethodCallSite artMeshParamCtrlPointTriangle() {
        return require(artMeshParamCtrlPointTriangle, "cubism.editor-model.art-mesh-param-ctrl-point.triangle");
    }

    VerifiedMethodCallSite pointInTrianglePtIndex1() {
        return require(pointInTrianglePtIndex1, "cubism.editor-model.point-in-triangle.pt-index-1");
    }

    VerifiedMethodCallSite pointInTriangleWeight1() {
        return require(pointInTriangleWeight1, "cubism.editor-model.point-in-triangle.weight-1");
    }

    VerifiedMethodCallSite pointInTrianglePtIndex2() {
        return require(pointInTrianglePtIndex2, "cubism.editor-model.point-in-triangle.pt-index-2");
    }

    VerifiedMethodCallSite pointInTriangleWeight2() {
        return require(pointInTriangleWeight2, "cubism.editor-model.point-in-triangle.weight-2");
    }

    VerifiedMethodCallSite pointInTrianglePtIndex3() {
        return require(pointInTrianglePtIndex3, "cubism.editor-model.point-in-triangle.pt-index-3");
    }

    VerifiedMethodCallSite pointInTriangleWeight3() {
        return require(pointInTriangleWeight3, "cubism.editor-model.point-in-triangle.weight-3");
    }

    VerifiedMethodCallSite vector2X() {
        return require(vector2X, "cubism.editor-model.vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return require(vector2Y, "cubism.editor-model.vector2.y");
    }

    VerifiedMethodCallSite paramCtrlLineMarkerSetStartPointGuid() {
        return require(
                paramCtrlLineMarkerSetStartPointGuid,
                "cubism.editor-model.param-ctrl-line-marker.set-start-point-guid");
    }

    VerifiedMethodCallSite paramCtrlLineMarkerSetEndPointGuid() {
        return require(
                paramCtrlLineMarkerSetEndPointGuid, "cubism.editor-model.param-ctrl-line-marker.set-end-point-guid");
    }

    VerifiedMethodCallSite paramCtrlSingleMarkerSetPointGuid() {
        return require(
                paramCtrlSingleMarkerSetPointGuid, "cubism.editor-model.param-ctrl-single-marker.set-point-guid");
    }

    VerifiedMethodCallSite paramCtrlMarkerControlParamIds() {
        return require(paramCtrlMarkerControlParamIds, "cubism.editor-model.param-ctrl-marker.control-param-ids");
    }

    VerifiedMethodCallSite paramCtrlMarkerPointGuids() {
        return require(paramCtrlMarkerPointGuids, "cubism.editor-model.param-ctrl-marker.point-guids");
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedClassCheck paramCtrlTrackProviderClass() {
        return require(paramCtrlTrackProviderClass, "cubism.editor-model.param-ctrl-track-provider.class");
    }

    VerifiedMethodCallSite paramCtrlTrackProviderAllTracks() {
        return require(paramCtrlTrackProviderAllTracks, "cubism.editor-model.param-ctrl-track-provider.all-tracks");
    }

    VerifiedConstructorCallSite parameterIdCreate() {
        return require(parameterIdCreate, ParameterControllerAliases.ALIAS_PARAMETER_ID_CREATE);
    }

    VerifiedConstructorCallSite simpleUndoCreate() {
        return require(simpleUndoCreate, ParameterControllerAliases.ALIAS_SIMPLE_UNDO_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlSingleMarkerCreate() {
        return require(paramCtrlSingleMarkerCreate, ParameterControllerAliases.ALIAS_PC_SINGLE_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlLineMarkerCreate() {
        return require(paramCtrlLineMarkerCreate, ParameterControllerAliases.ALIAS_PC_LINE_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlSingleAssessorCreate() {
        return require(paramCtrlSingleAssessorCreate, ParameterControllerAliases.ALIAS_PC_SINGLE_ASSESSOR_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlDirectionAssessorCreate() {
        return require(paramCtrlDirectionAssessorCreate, ParameterControllerAliases.ALIAS_PC_DIRECTION_ASSESSOR_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlAimAssessorCreate() {
        return require(paramCtrlAimAssessorCreate, ParameterControllerAliases.ALIAS_PC_AIM_ASSESSOR_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlAreaAssessorCreate() {
        return require(paramCtrlAreaAssessorCreate, ParameterControllerAliases.ALIAS_PC_AREA_ASSESSOR_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlJsonSerializerCreate() {
        return require(paramCtrlJsonSerializerCreate, ParameterControllerAliases.ALIAS_PC_JSON_CREATE);
    }

    VerifiedConstructorCallSite cArrayListCreate() {
        return require(cArrayListCreate, ParameterControllerAliases.ALIAS_C_ARRAY_LIST_CREATE);
    }

    VerifiedConstructorCallSite paramCtrlSingleMarkerCreateWithPoint() {
        return require(
                paramCtrlSingleMarkerCreateWithPoint, ParameterControllerAliases.ALIAS_PC_SINGLE_CREATE_WITH_POINT);
    }

    VerifiedConstructorCallSite paramCtrlLineMarkerCreateWithPoints() {
        return require(
                paramCtrlLineMarkerCreateWithPoints, ParameterControllerAliases.ALIAS_PC_LINE_CREATE_WITH_POINTS);
    }

    VerifiedConstructorCallSite drawableIdCreate() {
        return require(drawableIdCreate, ParameterControllerAliases.ALIAS_DRAWABLE_ID_CREATE);
    }

    VerifiedConstructorCallSite vector2Create() {
        return require(vector2Create, ParameterControllerAliases.ALIAS_VECTOR2_CREATE);
    }

    VerifiedConstructorCallSite artMeshParamCtrlPointCreate() {
        return require(artMeshParamCtrlPointCreate, ParameterControllerAliases.ALIAS_ART_MESH_POINT_CREATE);
    }

    VerifiedConstructorCallSite instantDragEditPointCreate() {
        return require(instantDragEditPointCreate, ParameterControllerAliases.ALIAS_INSTANT_DRAG_POINT_CREATE);
    }

    VerifiedConstructorCallSite pointInTriangleCreate() {
        return require(pointInTriangleCreate, ParameterControllerAliases.ALIAS_TRIANGLE_CREATE);
    }

    @Override
    public void close() {
        bundle.close();
    }

    private static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return handle;
    }
}
