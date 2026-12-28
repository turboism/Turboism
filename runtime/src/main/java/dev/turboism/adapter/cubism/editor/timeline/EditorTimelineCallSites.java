package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Prebound host call sites, field handles, and class checks for {@link EditorTimelineAccessCore}
 * and timeline projection helpers.
 */
public final class EditorTimelineCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final EditorTimelineDynamicCallSites dynamic;
    final VerifiedMethodCallSite attrFSetValueCurve;
    final VerifiedMethodCallSite attrSetValueAuto;
    final VerifiedMethodCallSite mutableSequenceSetCurveType;
    final VerifiedMethodCallSite animationFileContentSceneDocs;
    final VerifiedClassCheck sceneDocumentClass;
    final VerifiedMethodCallSite sceneDocumentSceneSource;
    final VerifiedMethodCallSite animationFileContentCurrentSceneDoc;
    final VerifiedMethodCallSite sceneHandlerBasicUndo;
    final VerifiedMethodCallSite sceneDocumentCurrentEditMode;
    final VerifiedMethodCallSite sceneDocumentCompletePack;
    final VerifiedMethodCallSite editModeBaseBegin;
    final VerifiedMethodCallSite undoAdd;
    final VerifiedMethodCallSite completePackUpdateProject;
    final VerifiedMethodCallSite completePackRepaintCanvas;
    final VerifiedMethodCallSite undoAddListener;
    final VerifiedMethodCallSite sceneDocumentUpdateModified;
    final VerifiedMethodCallSite undoGroupUndo;
    final VerifiedMethodCallSite editModeBaseEnd;
    final VerifiedMethodCallSite attrFValueData;
    final VerifiedClassCheck mutableSequenceClass;
    final VerifiedMethodCallSite attrKeyFrames;
    final VerifiedMethodCallSite attrValue;
    final VerifiedMethodCallSite vector2X;
    final VerifiedMethodCallSite vector2Y;
    final VerifiedClassCheck vector2Class;
    final VerifiedMethodCallSite guidValue;
    final VerifiedMethodCallSite bezierCtrlPointPos;
    final VerifiedMethodCallSite bezierCtrlPointValue;
    final VerifiedMethodCallSite bezierCtrlPointCorner;
    final VerifiedMethodCallSite sceneSourceSetSceneName;
    final VerifiedMethodCallSite sceneSourceSceneName;
    final VerifiedMethodCallSite sceneTimeFrame;
    final VerifiedMethodCallSite sceneTimeSetFrame;
    final VerifiedMethodCallSite animationFileContentSetCurrentSceneDoc;
    final VerifiedMethodCallSite sceneDocumentAnimation;
    final VerifiedMethodCallSite animationSetCurrentScene;
    final VerifiedMethodCallSite sceneSourceDefaultCurveType;
    final VerifiedMethodCallSite sceneSourceSetDefaultCurveType;
    final VerifiedMethodCallSite sceneSourceDefaultPartCurveType;
    final VerifiedMethodCallSite sceneSourceSetDefaultPartCurveType;
    final VerifiedMethodCallSite sceneSourceLockMarker;
    final VerifiedMethodCallSite sceneSourceSetLockMarker;
    final VerifiedMethodCallSite sceneSourceFreezeMode;
    final VerifiedMethodCallSite sceneSourceSetFreezeMode;
    final VerifiedMethodCallSite sceneSourceFreezePos;
    final VerifiedMethodCallSite sceneSourceSetFreezePos;
    final VerifiedMethodCallSite sceneSourceFixAspect;
    final VerifiedMethodCallSite sceneSourceSetFixAspect;
    final VerifiedMethodCallSite sceneSourceExportMotionFile;
    final VerifiedMethodCallSite sceneSourceSetExportMotionFile;
    final VerifiedMethodCallSite sceneSourceLoopMotionEditAssist;
    final VerifiedMethodCallSite sceneSourceSetLoopMotionEditAssist;
    final VerifiedMethodCallSite movieInfoSetStartFrame;
    final VerifiedMethodCallSite movieInfoStartFrame;
    final VerifiedMethodCallSite movieInfoSetDuration;
    final VerifiedMethodCallSite movieInfoDuration;
    final VerifiedMethodCallSite movieInfoSetFps;
    final VerifiedMethodCallSite movieInfoFps;
    final VerifiedMethodCallSite movieInfoSetWidth;
    final VerifiedMethodCallSite movieInfoWidth;
    final VerifiedMethodCallSite movieInfoSetHeight;
    final VerifiedMethodCallSite movieInfoHeight;
    final VerifiedMethodCallSite movieInfoSetLoopMotion;
    final VerifiedMethodCallSite movieInfoLoopMotion;
    final VerifiedMethodCallSite movieInfoSetWorkspaceStart;
    final VerifiedMethodCallSite movieInfoSetWorkspaceEnd;
    final VerifiedMethodCallSite movieInfoWorkspaceStart;
    final VerifiedMethodCallSite movieInfoWorkspaceEnd;
    final VerifiedMethodCallSite movieInfoFadeInMsec;
    final VerifiedMethodCallSite movieInfoSetFadeInMsec;
    final VerifiedMethodCallSite movieInfoFadeOutMsec;
    final VerifiedMethodCallSite movieInfoSetFadeOutMsec;
    final VerifiedMethodCallSite movieInfoBezierRestricted;
    final VerifiedMethodCallSite movieInfoSetBezierRestricted;
    final VerifiedMethodCallSite movieInfoBackground;
    final VerifiedMethodCallSite movieInfoSetBackground;
    final VerifiedMethodCallSite movieInfoFrameIndexType;
    final VerifiedMethodCallSite movieInfoSetFrameIndexType;
    final VerifiedMethodCallSite movieInfoDurationLock;
    final VerifiedMethodCallSite movieInfoSetDurationLock;
    final VerifiedMethodCallSite sceneSourceTargetVersion;
    final VerifiedMethodCallSite sceneSourceSetTargetVersion;
    final VerifiedMethodCallSite animationTargetVersion;
    final VerifiedMethodCallSite animationSetTargetVersion;
    final VerifiedMethodCallSite animationSmoothCurveLegacyMode;
    final VerifiedMethodCallSite animationSetSmoothCurveLegacyMode;
    final VerifiedClassCheck colorClass;
    final VerifiedMethodCallSite colorRed;
    final VerifiedMethodCallSite colorGreen;
    final VerifiedMethodCallSite colorBlue;
    final VerifiedMethodCallSite colorAlpha;
    final VerifiedFieldHandle animTargetVersionUnselected;
    final VerifiedFieldHandle animTargetVersionForMovie;
    final VerifiedFieldHandle animTargetVersionForUnitySdk;
    final VerifiedFieldHandle animTargetVersionForSdk;
    final VerifiedFieldHandle animTargetVersionForAePlugin;
    final VerifiedFieldHandle frameIndexTypeZeroIndex;
    final VerifiedFieldHandle frameIndexTypeOneIndex;
    final VerifiedMethodCallSite sceneSourceSetTag;
    final VerifiedMethodCallSite sceneSourceTag;
    final VerifiedMethodCallSite sceneSourceSetMarker;
    final VerifiedMethodCallSite trackGroupChildren;
    final VerifiedMethodCallSite trackGroupAddChild;
    final VerifiedMethodCallSite trackSourceParent;
    final VerifiedMethodCallSite trackGroupRemoveChild;
    final VerifiedMethodCallSite sceneSourceMovieInfo;
    final VerifiedMethodCallSite sceneSourceRootTrack;
    final VerifiedMethodCallSite sceneSourceMarker;
    final VerifiedMethodCallSite sceneSourceSceneInstances;
    final VerifiedMethodCallSite sceneInstanceCurrentTime;
    final VerifiedFieldHandle animationTemplateDataStart;
    final VerifiedFieldHandle animationTemplateDataEnd;
    final VerifiedFieldHandle animationTemplateDataRows;
    final VerifiedMethodCallSite selectedAttrRowInfoAttrId;
    final VerifiedMethodCallSite idValue;
    final VerifiedMethodCallSite selectedAttrRowInfoKeyframes;
    final VerifiedMethodCallSite selectedAttrRowInfoValues;
    final VerifiedMethodCallSite selectedAttrRowInfoPoints;
    final VerifiedMethodCallSite selectedAttrRowInfoTypes;
    final VerifiedMethodCallSite selectedAttrRowInfoBezierHandles;
    final VerifiedMethodCallSite selectedAttrRowInfoRangeMin;
    final VerifiedMethodCallSite selectedAttrRowInfoRangeMax;
    final VerifiedMethodCallSite selectedAttrRowInfoOrderNumber;
    final VerifiedMethodCallSite attrRemoveValueAuto;
    final VerifiedMethodCallSite attrPtSetValueAuto;
    final VerifiedMethodCallSite attrISetValueAuto;
    final VerifiedMethodCallSite mutableSequenceForceUpdate;
    final VerifiedMethodCallSite mutableSequenceCurveType;
    final VerifiedMethodCallSite mutableSequencePoint;
    final VerifiedMethodCallSite bezierPointPrev;
    final VerifiedMethodCallSite bezierPointNext;
    final VerifiedMethodCallSite bezierPointForceFixSmoothHandle;
    final VerifiedMethodCallSite bezierPointSetForceFixSmoothHandle;
    final VerifiedMethodCallSite trackTextTextLayer;
    final VerifiedMethodCallSite trackSourceSetDirty;
    final VerifiedClassCheck trackModelClass;
    final VerifiedMethodCallSite trackModelFormAnimationSet;
    final VerifiedMethodCallSite trackSourceSetUserData;
    final VerifiedMethodCallSite trackSourceSetName;
    final VerifiedMethodCallSite trackSourceName;
    final VerifiedMethodCallSite trackSourceSetStart;
    final VerifiedMethodCallSite trackSourceStart;
    final VerifiedMethodCallSite trackSourceSetDuration;
    final VerifiedMethodCallSite trackSourceDuration;
    final VerifiedMethodCallSite trackSourceSetVisible;
    final VerifiedMethodCallSite trackSourceVisible;
    final VerifiedMethodCallSite trackSourceSetEditable;
    final VerifiedMethodCallSite trackSourceEditable;
    final VerifiedMethodCallSite trackSourceSetMute;
    final VerifiedMethodCallSite trackSourceMute;
    final VerifiedMethodCallSite trackSourceSetRepeat;
    final VerifiedMethodCallSite trackSourceRepeat;
    final VerifiedMethodCallSite trackSourceGuide;
    final VerifiedMethodCallSite trackSourceSetGuide;
    final VerifiedMethodCallSite trackSourceSoloSwitch;
    final VerifiedMethodCallSite trackSourceSetSoloSwitch;
    final VerifiedMethodCallSite trackSourceSoloOrVisible;
    final VerifiedMethodCallSite trackSourceInternalOffset;
    final VerifiedMethodCallSite trackSourceSetInternalOffset;
    final VerifiedMethodCallSite trackSourceOriginPoint;
    final VerifiedMethodCallSite trackSourceSetOriginPoint;
    final VerifiedMethodCallSite trackSourceUserData;
    final VerifiedClassCheck trackGroupClass;
    final VerifiedMethodCallSite trackModelEyeBlink;
    final VerifiedMethodCallSite effectActive;
    final VerifiedMethodCallSite effectEyeBlinkName;
    final VerifiedMethodCallSite effectEyeBlinkParamAttrIds;
    final VerifiedFieldHandle effectEyeBlinkInvert;
    final VerifiedFieldHandle effectEyeBlinkRelative;
    final VerifiedMethodCallSite effectSetActive;
    final VerifiedMethodCallSite effectEyeBlinkSetName;
    final VerifiedMethodCallSite effectEyeBlinkSetParamAttrIds;
    final VerifiedMethodCallSite trackModelLipSync;
    final VerifiedMethodCallSite effectLipSyncName;
    final VerifiedMethodCallSite effectLipSyncParamAttrIds;
    final VerifiedMethodCallSite effectLipSyncInvert;
    final VerifiedMethodCallSite effectLipSyncRelative;
    final VerifiedFieldHandle effectLipSyncSyncTrackGuid;
    final VerifiedMethodCallSite effectLipSyncSetName;
    final VerifiedMethodCallSite effectLipSyncSetParamAttrIds;
    final VerifiedMethodCallSite effectLipSyncSetInvert;
    final VerifiedMethodCallSite effectLipSyncSetRelative;
    final VerifiedMethodCallSite trackModelFormEdit;
    final VerifiedMethodCallSite effectFormEditApplyEditResult;
    final VerifiedMethodCallSite effectFormEditLocalFormAnimation;
    final VerifiedMethodCallSite effectFormEditFlattenView;
    final VerifiedMethodCallSite effectFormEditSetApplyEditResult;
    final VerifiedMethodCallSite effectFormEditSetLocalFormAnimation;
    final VerifiedMethodCallSite effectFormEditSetFlattenView;
    final VerifiedClassCheck trackMotionExportableClass;
    final VerifiedMethodCallSite trackSceneSetWorkAreaReferenced;
    final VerifiedMethodCallSite trackSceneWorkAreaReferenced;
    final VerifiedMethodCallSite trackSceneAddTimeRemapEffect;
    final VerifiedMethodCallSite trackSceneRemoveTimeRemapEffect;
    final VerifiedMethodCallSite trackSceneTimeRemapped;
    final VerifiedClassCheck trackTextClass;
    final VerifiedClassCheck trackSceneClass;
    final VerifiedMethodCallSite formAnimationSetFormMap;
    final VerifiedMethodCallSite formKeyFormsGuid;
    final VerifiedMethodCallSite formKeyFormsName;
    final VerifiedMethodCallSite formKeyFormsKeyframes;
    final VerifiedMethodCallSite formFramePos;
    final VerifiedMethodCallSite formFrameTargetForm;
    final VerifiedMethodCallSite formFrameOriginalForm;
    final VerifiedMethodCallSite formKeyFormsParentDeformerGuid;
    final VerifiedMethodCallSite formAnimationSetIsSameTopology;
    final VerifiedMethodCallSite formAllPointRef;
    final VerifiedMethodCallSite pointRefPos;
    final VerifiedMethodCallSite formAnimationSetPrepareUndo;
    final VerifiedMethodCallSite formAnimationSetCreateKeyframe;
    final VerifiedMethodCallSite formAnimationSetUpdateTrackInstance;
    final VerifiedMethodCallSite pointRefMoveToLocal;
    final VerifiedMethodCallSite formSetUpdated;
    final VerifiedMethodCallSite formAnimationSetRemoveKeyframe;
    final VerifiedMethodCallSite formAnimationSetResetKeyframe;
    final VerifiedMethodCallSite formKeyFormsTimeRemapping;
    final VerifiedMethodCallSite formKeyFormsInterpolatedForm;
    final VerifiedMethodCallSite sceneSourceGuid;
    final VerifiedMethodCallSite trackSourceSoundEffect;
    final VerifiedMethodCallSite trackSoundSetMovie;
    final VerifiedMethodCallSite trackSoundReplaceResource;
    final VerifiedMethodCallSite trackSoundResourceDuration;
    final VerifiedMethodCallSite trackSourceVisualEffect;
    final VerifiedMethodCallSite trackImageSetImage;
    final VerifiedMethodCallSite trackImageReplaceResource;
    final VerifiedMethodCallSite trackGuideImageSetGuideImages;
    final VerifiedMethodCallSite trackGuideImageReplaceResource;
    final VerifiedMethodCallSite trackModelSetModel;
    final VerifiedMethodCallSite trackMoc3SetMoc3;
    final VerifiedMethodCallSite textLayerCreateSample;
    final VerifiedMethodCallSite trackTextSetTextLayer;
    final VerifiedMethodCallSite trackTextSetLayout;
    final VerifiedMethodCallSite textLayerSetText;
    final VerifiedMethodCallSite textLayerSetDirty;
    final VerifiedMethodCallSite trackSceneReplaceScene;
    final VerifiedMethodCallSite textLayerText;
    final VerifiedMethodCallSite trackSceneResourceSceneGuid;
    final VerifiedMethodCallSite trackModelModel;
    final VerifiedClassCheck trackMoc3Class;
    final VerifiedMethodCallSite trackSourceGuid;
    final VerifiedClassCheck trackSoundClass;
    final VerifiedClassCheck trackImageClass;
    final VerifiedClassCheck trackGuideImageClass;
    final VerifiedMethodCallSite trackGuideImageGuideImageEffect;
    final VerifiedMethodCallSite textLayerSetFontSize;
    final VerifiedMethodCallSite textLayerSetFont;
    final VerifiedMethodCallSite textLayerSetFillColor;
    final VerifiedMethodCallSite textLayerSetDrawColor;
    final VerifiedMethodCallSite textLayerSetStrokeWidth;
    final VerifiedMethodCallSite textLayerSetLineFeed;
    final VerifiedMethodCallSite textLayerSetVerticalLine;
    final VerifiedMethodCallSite textLayerSetTextAlign;
    final VerifiedMethodCallSite textLayerSetCap;
    final VerifiedMethodCallSite textLayerSetJoin;
    final VerifiedMethodCallSite textLayerSetMiterLimit;
    final VerifiedMethodCallSite movieInfoCenter;
    final VerifiedMethodCallSite trackSourceSetupVisualHandler;
    final VerifiedMethodCallSite trackGuideImageSetGuideImageEffect;
    final VerifiedMethodCallSite trackSourceEffectManager;
    final VerifiedMethodCallSite effectManagerAddEffect;
    final VerifiedMethodCallSite trackSourceSetupSoundHandler;
    final VerifiedMethodCallSite trackSourceSetGuid;
    final VerifiedMethodCallSite trackSourceSetup;
    final VerifiedMethodCallSite attrSetActive;
    final VerifiedMethodCallSite attrActive;
    final VerifiedMethodCallSite attrSetFreezeMode;
    final VerifiedMethodCallSite attrEditable;
    final VerifiedMethodCallSite sceneInstanceRootTrack;
    final VerifiedMethodCallSite trackInstanceUpdate;
    final VerifiedClassCheck sceneInstanceClass;
    final VerifiedMethodCallSite sceneInstanceAllTracks;
    final VerifiedClassCheck trackModelInstanceClass;
    final VerifiedMethodCallSite trackInstanceSource;
    final VerifiedMethodCallSite trackModelInstanceModelInstance;
    final VerifiedMethodCallSite modelParameterSet;
    final VerifiedMethodCallSite parameterSetParameters;
    final VerifiedMethodCallSite parameterId;
    final VerifiedMethodCallSite parameterValue;
    final VerifiedMethodCallSite sceneDocumentViewContexts;
    final VerifiedMethodCallSite bezierCtrlPointSetPos;
    final VerifiedMethodCallSite bezierCtrlPointSetValue;
    final VerifiedMethodCallSite bezierCtrlPointSetCorner;
    final VerifiedMethodCallSite attrGetOptionParam;
    final VerifiedMethodCallSite attrSetOptionParam;
    final VerifiedFieldHandle attrOptionParam;
    final VerifiedMethodCallSite attrTrack;
    final VerifiedMethodCallSite attrFReadOnly;
    final VerifiedClassCheck animationFileContentClass;
    final VerifiedClassCheck bezierCtrlPointClass;
    final VerifiedClassCheck movieInfoClass;
    final VerifiedClassCheck selectedAttrRowInfoClass;
    final VerifiedClassCheck animationTemplateDataClass;
    final VerifiedClassCheck bezierPointClass;
    final VerifiedClassCheck effectEyeBlinkClass;
    final VerifiedClassCheck effectLipSyncClass;
    final VerifiedClassCheck effectFormEditClass;
    final VerifiedClassCheck attrClass;
    final VerifiedClassCheck sceneSourceClass;
    final VerifiedClassCheck trackSourceClass;
    final VerifiedClassCheck effectSceneTrackClass;
    final VerifiedClassCheck ldColorClass;
    final VerifiedClassCheck effectManagerClass;
    final VerifiedClassCheck effectClass;
    final VerifiedFieldHandle curveTypeLinear;
    final VerifiedFieldHandle curveTypeBezier;
    final VerifiedFieldHandle curveTypeSmooth;
    final VerifiedFieldHandle curveTypeStep;
    final VerifiedFieldHandle curveTypeInverseStep;
    final VerifiedFieldHandle attrOptionKeyFadeInMsec;
    final VerifiedFieldHandle attrOptionKeyFadeOutMsec;

    final VerifiedClassCheck resourceManagerClass;
    final VerifiedClassCheck resourceGroupClass;
    final VerifiedClassCheck drawableFormClass;
    final VerifiedClassCheck deformerFormClass;
    final VerifiedClassCheck rotationFormClass;
    final VerifiedClassCheck artPathFormClass;
    final VerifiedClassCheck artPathPointClass;
    final VerifiedMethodCallSite drawableFormDrawOrder;
    final VerifiedMethodCallSite drawableFormSetDrawOrder;
    final VerifiedMethodCallSite drawableFormOpacity;
    final VerifiedMethodCallSite drawableFormSetOpacity;
    final VerifiedMethodCallSite drawableFormMultiplyColor;
    final VerifiedMethodCallSite drawableFormScreenColor;
    final VerifiedMethodCallSite deformerFormOpacity;
    final VerifiedMethodCallSite deformerFormSetOpacity;
    final VerifiedMethodCallSite deformerFormMultiplyColor;
    final VerifiedMethodCallSite deformerFormScreenColor;
    final VerifiedMethodCallSite rotationFormAngle;
    final VerifiedMethodCallSite rotationFormOriginX;
    final VerifiedMethodCallSite rotationFormOriginY;
    final VerifiedMethodCallSite rotationFormScale;
    final VerifiedMethodCallSite rotationFormReflectX;
    final VerifiedMethodCallSite rotationFormReflectY;
    final VerifiedMethodCallSite rotationFormSetAngle;
    final VerifiedMethodCallSite rotationFormSetOriginX;
    final VerifiedMethodCallSite rotationFormSetOriginY;
    final VerifiedMethodCallSite rotationFormSetScale;
    final VerifiedMethodCallSite rotationFormSetReflectX;
    final VerifiedMethodCallSite rotationFormSetReflectY;
    final VerifiedMethodCallSite artPathFormPositions;
    final VerifiedMethodCallSite artPathPointId;
    final VerifiedMethodCallSite artPathPointCurvePosition;
    final VerifiedMethodCallSite artPathPointWidth;
    final VerifiedMethodCallSite artPathPointOpacity;
    final VerifiedMethodCallSite artPathPointColor;
    final VerifiedMethodCallSite artPathPointCorner;
    final VerifiedMethodCallSite artPathPointSetWidth;
    final VerifiedMethodCallSite artPathPointSetOpacity;
    final VerifiedMethodCallSite artPathPointSetCorner;
    final VerifiedMethodCallSite splineCurvePointPoint;
    final VerifiedMethodCallSite splineCurvePointSetPoint;
    final VerifiedMethodCallSite vectorX;
    final VerifiedMethodCallSite vectorY;
    final VerifiedMethodCallSite floatColorRed;
    final VerifiedMethodCallSite floatColorGreen;
    final VerifiedMethodCallSite floatColorBlue;
    final VerifiedMethodCallSite floatColorAlpha;
    final VerifiedMethodCallSite floatColorSetRed;
    final VerifiedMethodCallSite floatColorSetGreen;
    final VerifiedMethodCallSite floatColorSetBlue;
    final VerifiedMethodCallSite floatColorSetAlpha;
    final VerifiedClassCheck paramCtrlTrackProviderClass;
    final VerifiedMethodCallSite paramCtrlTrackProviderAllTracks;
    final VerifiedMethodCallSite paramCtrlTrackSourceGroupEffect;
    final VerifiedClassCheck paramCtrlGroupEffectClass;
    final VerifiedMethodCallSite paramCtrlGroupEffectName;
    final VerifiedMethodCallSite effectId;
    final VerifiedFieldHandle paramCtrlGroupEffectBlendAttrIdPrefix;
    final VerifiedMethodCallSite paramCtrlTrackSourceGroupSet;
    final VerifiedClassCheck paramCtrlGroupSetClass;
    final VerifiedMethodCallSite paramCtrlGroupSetGroups;
    final VerifiedMethodCallSite paramCtrlGroupHeadGuid;
    final VerifiedMethodCallSite paramCtrlGroupEffectGroupList;
    final VerifiedClassCheck mvParamCtrlGroupClass;
    final VerifiedFieldHandle mvParamCtrlGroupHeadGuid;
    final VerifiedFieldHandle mvParamCtrlGroupExpanded;
    final VerifiedMethodCallSite paramCtrlGroupMarkers;
    final VerifiedMethodCallSite paramCtrlMarkerGuid;
    final VerifiedMethodCallSite paramCtrlGroupEffectFindBlendAttr;
    final VerifiedMethodCallSite effectAttrs;
    final VerifiedMethodCallSite attrId;
    final VerifiedMethodCallSite tempMotionSyncMapTempoInfoListUndo;
    final VerifiedMethodCallSite tempMotionSyncMapLoadSources;
    final VerifiedMethodCallSite tempMotionSyncMapIsTemporary;
    final VerifiedMethodCallSite tempMotionSyncMapResetSourceListAndUpdateTargetId;
    final VerifiedMethodCallSite tempMotionSyncMapRemoveAllTemporarySources;

    private EditorTimelineCallSites(final VerifiedCallSiteBundle bundle, final VerifiedMemberResolver resolver) {
        this.bundle = bundle;
        this.dynamic = bundle.register(EditorTimelineDynamicCallSites.bind(resolver));
        this.attrFSetValueCurve = bundle.bindOptional("cubism.editor-model.attr-f.set-value-curve");
        this.attrSetValueAuto = bundle.bindOptional("cubism.editor-model.attr.set-value-auto");
        this.mutableSequenceSetCurveType = bundle.bindOptional("cubism.editor-model.mutable-sequence.set-curve-type");
        this.animationFileContentSceneDocs =
                bundle.bindOptional("cubism.editor-model.animation-file-content.scene-docs");
        this.sceneDocumentClass = bundle.bindClassOptional("cubism.editor-model.scene-document.class");
        this.sceneDocumentSceneSource = bundle.bindOptional("cubism.editor-model.scene-document.scene-source");
        this.animationFileContentCurrentSceneDoc =
                bundle.bindOptional("cubism.editor-model.animation-file-content.current-scene-doc");
        this.sceneHandlerBasicUndo = bundle.bindOptional("cubism.editor-model.scene-handler.basic-undo");
        this.sceneDocumentCurrentEditMode = bundle.bindOptional("cubism.editor-model.scene-document.current-edit-mode");
        this.sceneDocumentCompletePack = bundle.bindOptional("cubism.editor-model.scene-document.complete-pack");
        this.editModeBaseBegin = bundle.bindOptional(EditorTimelineAccessCore.EDIT_MODE_BASE_BEGIN);
        this.undoAdd = bundle.bindOptional("cubism.editor-model.undo.add");
        this.completePackUpdateProject = bundle.bindOptional("cubism.editor-model.complete-pack.update-project");
        this.completePackRepaintCanvas = bundle.bindOptional("cubism.editor-model.complete-pack.repaint-canvas");
        this.undoAddListener = bundle.bindOptional("cubism.editor-model.undo.add-listener");
        this.sceneDocumentUpdateModified = bundle.bindOptional("cubism.editor-model.scene-document.update-modified");
        this.undoGroupUndo = bundle.bindOptional("cubism.editor-model.undo.group-undo");
        this.editModeBaseEnd = bundle.bindOptional("cubism.editor-model.edit-mode-base.end");
        this.attrFValueData = bundle.bindOptional("cubism.editor-model.attr-f.value-data");
        this.mutableSequenceClass = bundle.bindClassOptional("cubism.editor-model.mutable-sequence.class");
        this.attrKeyFrames = bundle.bindOptional("cubism.editor-model.attr.key-frames");
        this.attrValue = bundle.bindOptional("cubism.editor-model.attr.value");
        this.vector2X = bundle.bindOptional("cubism.editor-model.vector2.x");
        this.vector2Y = bundle.bindOptional("cubism.editor-model.vector2.y");
        this.vector2Class = bundle.bindClassOptional("cubism.editor-model.vector2.class");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.bezierCtrlPointPos = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.pos");
        this.bezierCtrlPointValue = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.value");
        this.bezierCtrlPointCorner = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.corner");
        this.sceneSourceSetSceneName = bundle.bindOptional("cubism.editor-model.scene-source.set-scene-name");
        this.sceneSourceSceneName = bundle.bindOptional("cubism.editor-model.scene-source.scene-name");
        this.sceneTimeFrame = bundle.bindOptional("cubism.editor-model.scene-time.frame");
        this.sceneTimeSetFrame = bundle.bindOptional("cubism.editor-model.scene-time.set-frame");
        this.animationFileContentSetCurrentSceneDoc =
                bundle.bindOptional("cubism.editor-model.animation-file-content.set-current-scene-doc");
        this.sceneDocumentAnimation = bundle.bindOptional("cubism.editor-model.scene-document.animation");
        this.animationSetCurrentScene = bundle.bindOptional("cubism.editor-model.animation.set-current-scene");
        this.sceneSourceDefaultCurveType = bundle.bindOptional("cubism.editor-model.scene-source.default-curve-type");
        this.sceneSourceSetDefaultCurveType =
                bundle.bindOptional("cubism.editor-model.scene-source.set-default-curve-type");
        this.sceneSourceDefaultPartCurveType =
                bundle.bindOptional("cubism.editor-model.scene-source.default-part-curve-type");
        this.sceneSourceSetDefaultPartCurveType =
                bundle.bindOptional("cubism.editor-model.scene-source.set-default-part-curve-type");
        this.sceneSourceLockMarker = bundle.bindOptional("cubism.editor-model.scene-source.lock-marker");
        this.sceneSourceSetLockMarker = bundle.bindOptional("cubism.editor-model.scene-source.set-lock-marker");
        this.sceneSourceFreezeMode = bundle.bindOptional("cubism.editor-model.scene-source.freeze-mode");
        this.sceneSourceSetFreezeMode = bundle.bindOptional("cubism.editor-model.scene-source.set-freeze-mode");
        this.sceneSourceFreezePos = bundle.bindOptional("cubism.editor-model.scene-source.freeze-pos");
        this.sceneSourceSetFreezePos = bundle.bindOptional("cubism.editor-model.scene-source.set-freeze-pos");
        this.sceneSourceFixAspect = bundle.bindOptional("cubism.editor-model.scene-source.fix-aspect");
        this.sceneSourceSetFixAspect = bundle.bindOptional("cubism.editor-model.scene-source.set-fix-aspect");
        this.sceneSourceExportMotionFile = bundle.bindOptional("cubism.editor-model.scene-source.export-motion-file");
        this.sceneSourceSetExportMotionFile =
                bundle.bindOptional("cubism.editor-model.scene-source.set-export-motion-file");
        this.sceneSourceLoopMotionEditAssist =
                bundle.bindOptional("cubism.editor-model.scene-source.loop-motion-edit-assist");
        this.sceneSourceSetLoopMotionEditAssist =
                bundle.bindOptional("cubism.editor-model.scene-source.set-loop-motion-edit-assist");
        this.movieInfoSetStartFrame = bundle.bindOptional("cubism.editor-model.movie-info.set-start-frame");
        this.movieInfoStartFrame = bundle.bindOptional("cubism.editor-model.movie-info.start-frame");
        this.movieInfoSetDuration = bundle.bindOptional("cubism.editor-model.movie-info.set-duration");
        this.movieInfoDuration = bundle.bindOptional("cubism.editor-model.movie-info.duration");
        this.movieInfoSetFps = bundle.bindOptional("cubism.editor-model.movie-info.set-fps");
        this.movieInfoFps = bundle.bindOptional("cubism.editor-model.movie-info.fps");
        this.movieInfoSetWidth = bundle.bindOptional("cubism.editor-model.movie-info.set-width");
        this.movieInfoWidth = bundle.bindOptional("cubism.editor-model.movie-info.width");
        this.movieInfoSetHeight = bundle.bindOptional("cubism.editor-model.movie-info.set-height");
        this.movieInfoHeight = bundle.bindOptional("cubism.editor-model.movie-info.height");
        this.movieInfoSetLoopMotion = bundle.bindOptional("cubism.editor-model.movie-info.set-loop-motion");
        this.movieInfoLoopMotion = bundle.bindOptional("cubism.editor-model.movie-info.loop-motion");
        this.movieInfoSetWorkspaceStart = bundle.bindOptional("cubism.editor-model.movie-info.set-workspace-start");
        this.movieInfoSetWorkspaceEnd = bundle.bindOptional("cubism.editor-model.movie-info.set-workspace-end");
        this.movieInfoWorkspaceStart = bundle.bindOptional("cubism.editor-model.movie-info.workspace-start");
        this.movieInfoWorkspaceEnd = bundle.bindOptional("cubism.editor-model.movie-info.workspace-end");
        this.movieInfoFadeInMsec = bundle.bindOptional("cubism.editor-model.movie-info.fade-in-msec");
        this.movieInfoSetFadeInMsec = bundle.bindOptional("cubism.editor-model.movie-info.set-fade-in-msec");
        this.movieInfoFadeOutMsec = bundle.bindOptional("cubism.editor-model.movie-info.fade-out-msec");
        this.movieInfoSetFadeOutMsec = bundle.bindOptional("cubism.editor-model.movie-info.set-fade-out-msec");
        this.movieInfoBezierRestricted = bundle.bindOptional("cubism.editor-model.movie-info.bezier-restricted");
        this.movieInfoSetBezierRestricted = bundle.bindOptional("cubism.editor-model.movie-info.set-bezier-restricted");
        this.movieInfoBackground = bundle.bindOptional("cubism.editor-model.movie-info.background");
        this.movieInfoSetBackground = bundle.bindOptional("cubism.editor-model.movie-info.set-background");
        this.movieInfoFrameIndexType = bundle.bindOptional("cubism.editor-model.movie-info.frame-index-type");
        this.movieInfoSetFrameIndexType = bundle.bindOptional("cubism.editor-model.movie-info.set-frame-index-type");
        this.movieInfoDurationLock = bundle.bindOptional("cubism.editor-model.movie-info.duration-lock");
        this.movieInfoSetDurationLock = bundle.bindOptional("cubism.editor-model.movie-info.set-duration-lock");
        this.sceneSourceTargetVersion = bundle.bindOptional("cubism.editor-model.scene-source.target-version");
        this.sceneSourceSetTargetVersion = bundle.bindOptional("cubism.editor-model.scene-source.set-target-version");
        this.animationTargetVersion = bundle.bindOptional("cubism.editor-model.animation.target-version");
        this.animationSetTargetVersion = bundle.bindOptional("cubism.editor-model.animation.set-target-version");
        this.animationSmoothCurveLegacyMode =
                bundle.bindOptional("cubism.editor-model.animation.smooth-curve-legacy-mode");
        this.animationSetSmoothCurveLegacyMode =
                bundle.bindOptional("cubism.editor-model.animation.set-smooth-curve-legacy-mode");
        this.colorClass = bundle.bindClassOptional("cubism.editor-model.color.class");
        this.colorRed = bundle.bindOptional("cubism.editor-model.color.red");
        this.colorGreen = bundle.bindOptional("cubism.editor-model.color.green");
        this.colorBlue = bundle.bindOptional("cubism.editor-model.color.blue");
        this.colorAlpha = bundle.bindOptional("cubism.editor-model.color.alpha");
        this.animTargetVersionUnselected =
                bundle.bindStaticFieldOptional("cubism.editor-model.anim-target-version.unselected");
        this.animTargetVersionForMovie =
                bundle.bindStaticFieldOptional("cubism.editor-model.anim-target-version.for-movie");
        this.animTargetVersionForUnitySdk =
                bundle.bindStaticFieldOptional("cubism.editor-model.anim-target-version.for-unity-sdk");
        this.animTargetVersionForSdk =
                bundle.bindStaticFieldOptional("cubism.editor-model.anim-target-version.for-sdk");
        this.animTargetVersionForAePlugin =
                bundle.bindStaticFieldOptional("cubism.editor-model.anim-target-version.for-ae-plugin");
        this.frameIndexTypeZeroIndex =
                bundle.bindStaticFieldOptional("cubism.editor-model.frame-index-type.zero-index");
        this.frameIndexTypeOneIndex = bundle.bindStaticFieldOptional("cubism.editor-model.frame-index-type.one-index");
        this.sceneSourceSetTag = bundle.bindOptional("cubism.editor-model.scene-source.set-tag");
        this.sceneSourceTag = bundle.bindOptional("cubism.editor-model.scene-source.tag");
        this.sceneSourceSetMarker = bundle.bindOptional("cubism.editor-model.scene-source.set-marker");
        this.trackGroupChildren = bundle.bindOptional("cubism.editor-model.track-group.children");
        this.trackGroupAddChild = bundle.bindOptional("cubism.editor-model.track-group.add-child");
        this.trackSourceParent = bundle.bindOptional("cubism.editor-model.track-source.parent");
        this.trackGroupRemoveChild = bundle.bindOptional("cubism.editor-model.track-group.remove-child");
        this.sceneSourceMovieInfo = bundle.bindOptional("cubism.editor-model.scene-source.movie-info");
        this.sceneSourceRootTrack = bundle.bindOptional("cubism.editor-model.scene-source.root-track");
        this.sceneSourceMarker = bundle.bindOptional("cubism.editor-model.scene-source.marker");
        this.sceneSourceSceneInstances = bundle.bindOptional("cubism.editor-model.scene-source.scene-instances");
        this.sceneInstanceCurrentTime = bundle.bindOptional("cubism.editor-model.scene-instance.current-time");
        this.animationTemplateDataStart = bundle.bindFieldOptional("cubism.editor-model.animation-template-data.start");
        this.animationTemplateDataEnd = bundle.bindFieldOptional("cubism.editor-model.animation-template-data.end");
        this.animationTemplateDataRows = bundle.bindFieldOptional("cubism.editor-model.animation-template-data.rows");
        this.selectedAttrRowInfoAttrId = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.attr-id");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.selectedAttrRowInfoKeyframes = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.keyframes");
        this.selectedAttrRowInfoValues = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.values");
        this.selectedAttrRowInfoPoints = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.points");
        this.selectedAttrRowInfoTypes = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.types");
        this.selectedAttrRowInfoBezierHandles =
                bundle.bindOptional("cubism.editor-model.selected-attr-row-info.bezier-handles");
        this.selectedAttrRowInfoRangeMin = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.range-min");
        this.selectedAttrRowInfoRangeMax = bundle.bindOptional("cubism.editor-model.selected-attr-row-info.range-max");
        this.selectedAttrRowInfoOrderNumber =
                bundle.bindOptional("cubism.editor-model.selected-attr-row-info.order-number");
        this.attrRemoveValueAuto = bundle.bindOptional("cubism.editor-model.attr.remove-value-auto");
        this.attrPtSetValueAuto = bundle.bindOptional("cubism.editor-model.attr-pt.set-value-auto");
        this.attrISetValueAuto = bundle.bindOptional("cubism.editor-model.attr-i.set-value-auto");
        this.mutableSequenceForceUpdate = bundle.bindOptional("cubism.editor-model.mutable-sequence.force-update");
        this.mutableSequenceCurveType = bundle.bindOptional("cubism.editor-model.mutable-sequence.curve-type");
        this.mutableSequencePoint = bundle.bindOptional("cubism.editor-model.mutable-sequence.point");
        this.bezierPointPrev = bundle.bindOptional("cubism.editor-model.bezier-point.prev");
        this.bezierPointNext = bundle.bindOptional("cubism.editor-model.bezier-point.next");
        this.bezierPointForceFixSmoothHandle =
                bundle.bindOptional("cubism.editor-model.bezier-point.force-fix-smooth-handle");
        this.bezierPointSetForceFixSmoothHandle =
                bundle.bindOptional("cubism.editor-model.bezier-point.set-force-fix-smooth-handle");
        this.trackTextTextLayer = bundle.bindOptional("cubism.editor-model.track-text.text-layer");
        this.trackSourceSetDirty = bundle.bindOptional("cubism.editor-model.track-source.set-dirty");
        this.trackModelClass = bundle.bindClassOptional("cubism.editor-model.track-model.class");
        this.trackModelFormAnimationSet = bundle.bindOptional("cubism.editor-model.track-model.form-animation-set");
        this.trackSourceSetUserData = bundle.bindOptional("cubism.editor-model.track-source.set-user-data");
        this.trackSourceSetName = bundle.bindOptional("cubism.editor-model.track-source.set-name");
        this.trackSourceName = bundle.bindOptional("cubism.editor-model.track-source.name");
        this.trackSourceSetStart = bundle.bindOptional("cubism.editor-model.track-source.set-start");
        this.trackSourceStart = bundle.bindOptional("cubism.editor-model.track-source.start");
        this.trackSourceSetDuration = bundle.bindOptional("cubism.editor-model.track-source.set-duration");
        this.trackSourceDuration = bundle.bindOptional("cubism.editor-model.track-source.duration");
        this.trackSourceSetVisible = bundle.bindOptional("cubism.editor-model.track-source.set-visible");
        this.trackSourceVisible = bundle.bindOptional("cubism.editor-model.track-source.visible");
        this.trackSourceSetEditable = bundle.bindOptional("cubism.editor-model.track-source.set-editable");
        this.trackSourceEditable = bundle.bindOptional("cubism.editor-model.track-source.editable");
        this.trackSourceSetMute = bundle.bindOptional("cubism.editor-model.track-source.set-mute");
        this.trackSourceMute = bundle.bindOptional("cubism.editor-model.track-source.mute");
        this.trackSourceSetRepeat = bundle.bindOptional("cubism.editor-model.track-source.set-repeat");
        this.trackSourceRepeat = bundle.bindOptional("cubism.editor-model.track-source.repeat");
        this.trackSourceGuide = bundle.bindOptional("cubism.editor-model.track-source.guide");
        this.trackSourceSetGuide = bundle.bindOptional("cubism.editor-model.track-source.set-guide");
        this.trackSourceSoloSwitch = bundle.bindOptional("cubism.editor-model.track-source.solo-switch");
        this.trackSourceSetSoloSwitch = bundle.bindOptional("cubism.editor-model.track-source.set-solo-switch");
        this.trackSourceSoloOrVisible = bundle.bindOptional("cubism.editor-model.track-source.solo-or-visible");
        this.trackSourceInternalOffset = bundle.bindOptional("cubism.editor-model.track-source.internal-offset");
        this.trackSourceSetInternalOffset = bundle.bindOptional("cubism.editor-model.track-source.set-internal-offset");
        this.trackSourceOriginPoint = bundle.bindOptional("cubism.editor-model.track-source.origin-point");
        this.trackSourceSetOriginPoint = bundle.bindOptional("cubism.editor-model.track-source.set-origin-point");
        this.trackSourceUserData = bundle.bindOptional("cubism.editor-model.track-source.user-data");
        this.trackGroupClass = bundle.bindClassOptional("cubism.editor-model.track-group.class");
        this.trackModelEyeBlink = bundle.bindOptional("cubism.editor-model.track-model.eye-blink");
        this.effectActive = bundle.bindOptional("cubism.editor-model.effect.active");
        this.effectEyeBlinkName = bundle.bindOptional("cubism.editor-model.effect-eye-blink.name");
        this.effectEyeBlinkParamAttrIds = bundle.bindOptional("cubism.editor-model.effect-eye-blink.param-attr-ids");
        this.effectEyeBlinkInvert = bundle.bindWritableFieldOptional("cubism.editor-model.effect-eye-blink.invert");
        this.effectEyeBlinkRelative = bundle.bindWritableFieldOptional("cubism.editor-model.effect-eye-blink.relative");
        this.effectSetActive = bundle.bindOptional("cubism.editor-model.effect.set-active");
        this.effectEyeBlinkSetName = bundle.bindOptional("cubism.editor-model.effect-eye-blink.set-name");
        this.effectEyeBlinkSetParamAttrIds =
                bundle.bindOptional("cubism.editor-model.effect-eye-blink.set-param-attr-ids");
        this.trackModelLipSync = bundle.bindOptional("cubism.editor-model.track-model.lip-sync");
        this.effectLipSyncName = bundle.bindOptional("cubism.editor-model.effect-lip-sync.name");
        this.effectLipSyncParamAttrIds = bundle.bindOptional("cubism.editor-model.effect-lip-sync.param-attr-ids");
        this.effectLipSyncInvert = bundle.bindOptional("cubism.editor-model.effect-lip-sync.invert");
        this.effectLipSyncRelative = bundle.bindOptional("cubism.editor-model.effect-lip-sync.relative");
        this.effectLipSyncSyncTrackGuid =
                bundle.bindWritableFieldOptional("cubism.editor-model.effect-lip-sync.sync-track-guid");
        this.effectLipSyncSetName = bundle.bindOptional("cubism.editor-model.effect-lip-sync.set-name");
        this.effectLipSyncSetParamAttrIds =
                bundle.bindOptional("cubism.editor-model.effect-lip-sync.set-param-attr-ids");
        this.effectLipSyncSetInvert = bundle.bindOptional("cubism.editor-model.effect-lip-sync.set-invert");
        this.effectLipSyncSetRelative = bundle.bindOptional("cubism.editor-model.effect-lip-sync.set-relative");
        this.trackModelFormEdit = bundle.bindOptional("cubism.editor-model.track-model.form-edit");
        this.effectFormEditApplyEditResult =
                bundle.bindOptional("cubism.editor-model.effect-form-edit.apply-edit-result");
        this.effectFormEditLocalFormAnimation =
                bundle.bindOptional("cubism.editor-model.effect-form-edit.local-form-animation");
        this.effectFormEditFlattenView = bundle.bindOptional("cubism.editor-model.effect-form-edit.flatten-view");
        this.effectFormEditSetApplyEditResult =
                bundle.bindOptional("cubism.editor-model.effect-form-edit.set-apply-edit-result");
        this.effectFormEditSetLocalFormAnimation =
                bundle.bindOptional("cubism.editor-model.effect-form-edit.set-local-form-animation");
        this.effectFormEditSetFlattenView =
                bundle.bindOptional("cubism.editor-model.effect-form-edit.set-flatten-view");
        this.trackMotionExportableClass = bundle.bindClassOptional("cubism.editor-model.track-motion-exportable.class");
        this.trackSceneSetWorkAreaReferenced =
                bundle.bindOptional("cubism.editor-model.track-scene.set-work-area-referenced");
        this.trackSceneWorkAreaReferenced = bundle.bindOptional("cubism.editor-model.track-scene.work-area-referenced");
        this.trackSceneAddTimeRemapEffect =
                bundle.bindOptional("cubism.editor-model.track-scene.add-time-remap-effect");
        this.trackSceneRemoveTimeRemapEffect =
                bundle.bindOptional("cubism.editor-model.track-scene.remove-time-remap-effect");
        this.trackSceneTimeRemapped = bundle.bindOptional("cubism.editor-model.track-scene.time-remapped");
        this.trackTextClass = bundle.bindClassOptional("cubism.editor-model.track-text.class");
        this.trackSceneClass = bundle.bindClassOptional("cubism.editor-model.track-scene.class");
        this.formAnimationSetFormMap = bundle.bindOptional("cubism.editor-model.form-animation-set.form-map");
        this.formKeyFormsGuid = bundle.bindOptional("cubism.editor-model.form-key-forms.guid");
        this.formKeyFormsName = bundle.bindOptional("cubism.editor-model.form-key-forms.name");
        this.formKeyFormsKeyframes = bundle.bindOptional("cubism.editor-model.form-key-forms.keyframes");
        this.formFramePos = bundle.bindOptional("cubism.editor-model.form-frame.pos");
        this.formFrameTargetForm = bundle.bindOptional("cubism.editor-model.form-frame.target-form");
        this.formFrameOriginalForm = bundle.bindOptional("cubism.editor-model.form-frame.original-form");
        this.formKeyFormsParentDeformerGuid =
                bundle.bindOptional("cubism.editor-model.form-key-forms.parent-deformer-guid");
        this.formAnimationSetIsSameTopology =
                bundle.bindOptional("cubism.editor-model.form-animation-set.is-same-topology");
        this.formAllPointRef = bundle.bindOptional("cubism.editor-model.form.all-point-ref");
        this.pointRefPos = bundle.bindOptional("cubism.editor-model.point-ref.pos");
        this.formAnimationSetPrepareUndo = bundle.bindOptional("cubism.editor-model.form-animation-set.prepare-undo");
        this.formAnimationSetCreateKeyframe =
                bundle.bindOptional("cubism.editor-model.form-animation-set.create-keyframe");
        this.formAnimationSetUpdateTrackInstance =
                bundle.bindOptional("cubism.editor-model.form-animation-set.update-track-instance");
        this.pointRefMoveToLocal = bundle.bindOptional("cubism.editor-model.point-ref.move-to-local");
        this.formSetUpdated = bundle.bindOptional("cubism.editor-model.form.set-updated");
        this.formAnimationSetRemoveKeyframe =
                bundle.bindOptional("cubism.editor-model.form-animation-set.remove-keyframe");
        this.formAnimationSetResetKeyframe =
                bundle.bindOptional("cubism.editor-model.form-animation-set.reset-keyframe");
        this.formKeyFormsTimeRemapping = bundle.bindOptional("cubism.editor-model.form-key-forms.time-remapping");
        this.formKeyFormsInterpolatedForm = bundle.bindOptional("cubism.editor-model.form-key-forms.interpolated-form");
        this.sceneSourceGuid = bundle.bindOptional("cubism.editor-model.scene-source.guid");
        this.trackSourceSoundEffect = bundle.bindOptional("cubism.editor-model.track-source.sound-effect");
        this.trackSoundSetMovie = bundle.bindOptional("cubism.editor-model.track-sound.set-movie");
        this.trackSoundReplaceResource = bundle.bindOptional("cubism.editor-model.track-sound.replace-resource");
        this.trackSoundResourceDuration = bundle.bindOptional("cubism.editor-model.track-sound.resource-duration");
        this.trackSourceVisualEffect = bundle.bindOptional("cubism.editor-model.track-source.visual-effect");
        this.trackImageSetImage = bundle.bindOptional("cubism.editor-model.track-image.set-image");
        this.trackImageReplaceResource = bundle.bindOptional("cubism.editor-model.track-image.replace-resource");
        this.trackGuideImageSetGuideImages =
                bundle.bindOptional("cubism.editor-model.track-guide-image.set-guide-images");
        this.trackGuideImageReplaceResource =
                bundle.bindOptional("cubism.editor-model.track-guide-image.replace-resource");
        this.trackModelSetModel = bundle.bindOptional("cubism.editor-model.track-model.set-model");
        this.trackMoc3SetMoc3 = bundle.bindOptional("cubism.editor-model.track-moc3.set-moc3");
        this.textLayerCreateSample = bundle.bindStaticOptional("cubism.editor-model.text-layer.create-sample");
        this.trackTextSetTextLayer = bundle.bindOptional("cubism.editor-model.track-text.set-text-layer");
        this.trackTextSetLayout = bundle.bindOptional("cubism.editor-model.track-text.set-layout");
        this.textLayerSetText = bundle.bindOptional("cubism.editor-model.text-layer.set-text");
        this.textLayerSetDirty = bundle.bindOptional("cubism.editor-model.text-layer.set-dirty");
        this.trackSceneReplaceScene = bundle.bindOptional("cubism.editor-model.track-scene.replace-scene");
        this.textLayerText = bundle.bindOptional("cubism.editor-model.text-layer.text");
        this.trackSceneResourceSceneGuid = bundle.bindOptional("cubism.editor-model.track-scene.resource-scene-guid");
        this.trackModelModel = bundle.bindOptional("cubism.editor-model.track-model.model");
        this.trackMoc3Class = bundle.bindClassOptional("cubism.editor-model.track-moc3.class");
        this.trackSourceGuid = bundle.bindOptional("cubism.editor-model.track-source.guid");
        this.trackSoundClass = bundle.bindClassOptional("cubism.editor-model.track-sound.class");
        this.trackImageClass = bundle.bindClassOptional("cubism.editor-model.track-image.class");
        this.trackGuideImageClass = bundle.bindClassOptional("cubism.editor-model.track-guide-image.class");
        this.trackGuideImageGuideImageEffect =
                bundle.bindOptional("cubism.editor-model.track-guide-image.guide-image-effect");
        this.textLayerSetFontSize = bundle.bindOptional("cubism.editor-model.text-layer.set-font-size");
        this.textLayerSetFont = bundle.bindOptional("cubism.editor-model.text-layer.set-font");
        this.textLayerSetFillColor = bundle.bindOptional("cubism.editor-model.text-layer.set-fill-color");
        this.textLayerSetDrawColor = bundle.bindOptional("cubism.editor-model.text-layer.set-draw-color");
        this.textLayerSetStrokeWidth = bundle.bindOptional("cubism.editor-model.text-layer.set-stroke-width");
        this.textLayerSetLineFeed = bundle.bindOptional("cubism.editor-model.text-layer.set-line-feed");
        this.textLayerSetVerticalLine = bundle.bindOptional("cubism.editor-model.text-layer.set-vertical-line");
        this.textLayerSetTextAlign = bundle.bindOptional("cubism.editor-model.text-layer.set-text-align");
        this.textLayerSetCap = bundle.bindOptional("cubism.editor-model.text-layer.set-cap");
        this.textLayerSetJoin = bundle.bindOptional("cubism.editor-model.text-layer.set-join");
        this.textLayerSetMiterLimit = bundle.bindOptional("cubism.editor-model.text-layer.set-miter-limit");
        this.movieInfoCenter = bundle.bindOptional("cubism.editor-model.movie-info.center");
        this.trackSourceSetupVisualHandler =
                bundle.bindOptional("cubism.editor-model.track-source.setup-visual-handler");
        this.trackGuideImageSetGuideImageEffect =
                bundle.bindOptional("cubism.editor-model.track-guide-image.set-guide-image-effect");
        this.trackSourceEffectManager = bundle.bindOptional("cubism.editor-model.track-source.effect-manager");
        this.effectManagerAddEffect = bundle.bindOptional("cubism.editor-model.effect-manager.add-effect");
        this.trackSourceSetupSoundHandler = bundle.bindOptional("cubism.editor-model.track-source.setup-sound-handler");
        this.trackSourceSetGuid = bundle.bindOptional("cubism.editor-model.track-source.set-guid");
        this.trackSourceSetup = bundle.bindOptional("cubism.editor-model.track-source.setup");
        this.attrSetActive = bundle.bindOptional("cubism.editor-model.attr.set-active");
        this.attrActive = bundle.bindOptional("cubism.editor-model.attr.active");
        this.attrSetFreezeMode = bundle.bindOptional("cubism.editor-model.attr.set-freeze-mode");
        this.attrEditable = bundle.bindOptional("cubism.editor-model.attr.editable");
        this.sceneInstanceRootTrack = bundle.bindOptional("cubism.editor-model.scene-instance.root-track");
        this.trackInstanceUpdate = bundle.bindOptional("cubism.editor-model.track-instance.update");
        this.sceneInstanceClass = bundle.bindClassOptional("cubism.editor-model.scene-instance.class");
        this.sceneInstanceAllTracks = bundle.bindOptional("cubism.editor-model.scene-instance.all-tracks");
        this.trackModelInstanceClass = bundle.bindClassOptional("cubism.editor-model.track-model-instance.class");
        this.trackInstanceSource = bundle.bindOptional("cubism.editor-model.track-instance.source");
        this.trackModelInstanceModelInstance =
                bundle.bindOptional("cubism.editor-model.track-model-instance.model-instance");
        this.modelParameterSet = bundle.bindOptional("cubism.editor-model.model.parameter-set");
        this.parameterSetParameters = bundle.bindOptional("cubism.editor-model.parameter-set.parameters");
        this.parameterId = bundle.bindOptional("cubism.editor-model.parameter.id");
        this.parameterValue = bundle.bindOptional("cubism.editor-model.parameter.value");
        this.sceneDocumentViewContexts = bundle.bindOptional("cubism.editor-model.scene-document.view-contexts");
        this.bezierCtrlPointSetPos = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.set-pos");
        this.bezierCtrlPointSetValue = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.set-value");
        this.bezierCtrlPointSetCorner = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.set-corner");
        this.attrGetOptionParam = bundle.bindOptional("cubism.editor-model.attr.get-option-param");
        this.attrSetOptionParam = bundle.bindOptional("cubism.editor-model.attr.set-option-param");
        this.attrOptionParam = bundle.bindFieldOptional("cubism.editor-model.attr.option-param");
        this.attrTrack = bundle.bindOptional("cubism.editor-model.attr.track");
        this.attrFReadOnly = bundle.bindOptional("cubism.editor-model.attr-f.read-only");
        this.animationFileContentClass = bundle.bindClassOptional("cubism.editor-model.animation-file-content.class");
        this.bezierCtrlPointClass = bundle.bindClassOptional("cubism.editor-model.bezier-ctrl-point.class");
        this.movieInfoClass = bundle.bindClassOptional("cubism.editor-model.movie-info.class");
        this.selectedAttrRowInfoClass = bundle.bindClassOptional("cubism.editor-model.selected-attr-row-info.class");
        this.animationTemplateDataClass = bundle.bindClassOptional("cubism.editor-model.animation-template-data.class");
        this.bezierPointClass = bundle.bindClassOptional("cubism.editor-model.bezier-point.class");
        this.effectEyeBlinkClass = bundle.bindClassOptional("cubism.editor-model.effect-eye-blink.class");
        this.effectLipSyncClass = bundle.bindClassOptional("cubism.editor-model.effect-lip-sync.class");
        this.effectFormEditClass = bundle.bindClassOptional("cubism.editor-model.effect-form-edit.class");
        this.attrClass = bundle.bindClassOptional("cubism.editor-model.attr.class");
        this.sceneSourceClass = bundle.bindClassOptional("cubism.editor-model.scene-source.class");
        this.trackSourceClass = bundle.bindClassOptional("cubism.editor-model.track-source.class");
        this.effectSceneTrackClass = bundle.bindClassOptional("cubism.editor-model.effect-scene-track.class");
        this.ldColorClass = bundle.bindClassOptional("cubism.editor-model.ld-color.class");
        this.effectManagerClass = bundle.bindClassOptional("cubism.editor-model.effect-manager.class");
        this.effectClass = bundle.bindClassOptional("cubism.editor-model.effect.class");
        this.curveTypeLinear = bundle.bindStaticFieldOptional("cubism.editor-model.curve-type.linear");
        this.curveTypeBezier = bundle.bindStaticFieldOptional("cubism.editor-model.curve-type.bezier");
        this.curveTypeSmooth = bundle.bindStaticFieldOptional("cubism.editor-model.curve-type.smooth");
        this.curveTypeStep = bundle.bindStaticFieldOptional("cubism.editor-model.curve-type.step");
        this.curveTypeInverseStep = bundle.bindStaticFieldOptional("cubism.editor-model.curve-type.inverse-step");
        this.attrOptionKeyFadeInMsec =
                bundle.bindStaticFieldOptional("cubism.editor-model.attr.option-key-fade-in-msec");
        this.attrOptionKeyFadeOutMsec =
                bundle.bindStaticFieldOptional("cubism.editor-model.attr.option-key-fade-out-msec");
        this.resourceManagerClass = bundle.bindClassOptional("cubism.editor-model.resource-manager.class");
        this.resourceGroupClass = bundle.bindClassOptional("cubism.editor-model.resource-group.class");
        this.drawableFormClass = bundle.bindClassOptional("cubism.editor-model.drawable-form.class");
        this.deformerFormClass = bundle.bindClassOptional("cubism.editor-model.deformer-form.class");
        this.rotationFormClass = bundle.bindClassOptional("cubism.editor-model.rotation-form.class");
        this.artPathFormClass = bundle.bindClassOptional("cubism.editor-model.art-path-form.class");
        this.artPathPointClass = bundle.bindClassOptional("cubism.editor-model.art-path-point.class");
        this.drawableFormDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.draw-order");
        this.drawableFormSetDrawOrder = bundle.bindOptional("cubism.editor-model.drawable-form.set-draw-order");
        this.drawableFormOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.opacity");
        this.drawableFormSetOpacity = bundle.bindOptional("cubism.editor-model.drawable-form.set-opacity");
        this.drawableFormMultiplyColor = bundle.bindOptional("cubism.editor-model.drawable-form.multiply-color");
        this.drawableFormScreenColor = bundle.bindOptional("cubism.editor-model.drawable-form.screen-color");
        this.deformerFormOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.opacity");
        this.deformerFormSetOpacity = bundle.bindOptional("cubism.editor-model.deformer-form.set-opacity");
        this.deformerFormMultiplyColor = bundle.bindOptional("cubism.editor-model.deformer-form.multiply-color");
        this.deformerFormScreenColor = bundle.bindOptional("cubism.editor-model.deformer-form.screen-color");
        this.rotationFormAngle = bundle.bindOptional("cubism.editor-model.rotation-form.angle");
        this.rotationFormOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.origin-x");
        this.rotationFormOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.origin-y");
        this.rotationFormScale = bundle.bindOptional("cubism.editor-model.rotation-form.scale");
        this.rotationFormReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-x");
        this.rotationFormReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.reflect-y");
        this.rotationFormSetAngle = bundle.bindOptional("cubism.editor-model.rotation-form.set-angle");
        this.rotationFormSetOriginX = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-x");
        this.rotationFormSetOriginY = bundle.bindOptional("cubism.editor-model.rotation-form.set-origin-y");
        this.rotationFormSetScale = bundle.bindOptional("cubism.editor-model.rotation-form.set-scale");
        this.rotationFormSetReflectX = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-x");
        this.rotationFormSetReflectY = bundle.bindOptional("cubism.editor-model.rotation-form.set-reflect-y");
        this.artPathFormPositions = bundle.bindOptional("cubism.editor-model.art-path-form.positions");
        this.artPathPointId = bundle.bindOptional("cubism.editor-model.art-path-point.id");
        this.artPathPointCurvePosition = bundle.bindOptional("cubism.editor-model.art-path-point.curve-position");
        this.artPathPointWidth = bundle.bindOptional("cubism.editor-model.art-path-point.width");
        this.artPathPointOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.opacity");
        this.artPathPointColor = bundle.bindOptional("cubism.editor-model.art-path-point.color");
        this.artPathPointCorner = bundle.bindOptional("cubism.editor-model.art-path-point.corner");
        this.artPathPointSetWidth = bundle.bindOptional("cubism.editor-model.art-path-point.set-width");
        this.artPathPointSetOpacity = bundle.bindOptional("cubism.editor-model.art-path-point.set-opacity");
        this.artPathPointSetCorner = bundle.bindOptional("cubism.editor-model.art-path-point.set-corner");
        this.splineCurvePointPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.point");
        this.splineCurvePointSetPoint = bundle.bindOptional("cubism.editor-model.spline-curve-point.set-point");
        this.vectorX = bundle.bindOptional("cubism.editor-model.vector.x");
        this.vectorY = bundle.bindOptional("cubism.editor-model.vector.y");
        this.floatColorRed = bundle.bindOptional("cubism.editor-model.float-color.red");
        this.floatColorGreen = bundle.bindOptional("cubism.editor-model.float-color.green");
        this.floatColorBlue = bundle.bindOptional("cubism.editor-model.float-color.blue");
        this.floatColorAlpha = bundle.bindOptional("cubism.editor-model.float-color.alpha");
        this.floatColorSetRed = bundle.bindOptional("cubism.editor-model.float-color.set-red");
        this.floatColorSetGreen = bundle.bindOptional("cubism.editor-model.float-color.set-green");
        this.floatColorSetBlue = bundle.bindOptional("cubism.editor-model.float-color.set-blue");
        this.floatColorSetAlpha = bundle.bindOptional("cubism.editor-model.float-color.set-alpha");
        this.paramCtrlTrackProviderClass =
                bundle.bindClassOptional("cubism.editor-model.param-ctrl-track-provider.class");
        this.paramCtrlTrackProviderAllTracks =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-provider.all-tracks");
        this.paramCtrlTrackSourceGroupEffect =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-source.group-effect");
        this.paramCtrlGroupEffectClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-group-effect.class");
        this.paramCtrlGroupEffectName = bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.name");
        this.effectId = bundle.bindOptional("cubism.editor-model.effect.id");
        this.paramCtrlGroupEffectBlendAttrIdPrefix =
                bundle.bindStaticFieldOptional("cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix");
        this.paramCtrlTrackSourceGroupSet =
                bundle.bindOptional("cubism.editor-model.param-ctrl-track-source.group-set");
        this.paramCtrlGroupSetClass = bundle.bindClassOptional("cubism.editor-model.param-ctrl-group-set.class");
        this.paramCtrlGroupSetGroups = bundle.bindOptional("cubism.editor-model.param-ctrl-group-set.groups");
        this.paramCtrlGroupHeadGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-group.head-guid");
        this.paramCtrlGroupEffectGroupList =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.group-list");
        this.mvParamCtrlGroupClass = bundle.bindClassOptional("cubism.editor-model.mv-param-ctrl-group.class");
        this.mvParamCtrlGroupHeadGuid = bundle.bindFieldOptional("cubism.editor-model.mv-param-ctrl-group.head-guid");
        this.mvParamCtrlGroupExpanded = bundle.bindFieldOptional("cubism.editor-model.mv-param-ctrl-group.expanded");
        this.paramCtrlGroupMarkers = bundle.bindOptional("cubism.editor-model.param-ctrl-group.markers");
        this.paramCtrlMarkerGuid = bundle.bindOptional("cubism.editor-model.param-ctrl-marker.guid");
        this.paramCtrlGroupEffectFindBlendAttr =
                bundle.bindOptional("cubism.editor-model.param-ctrl-group-effect.find-blend-attr");
        this.effectAttrs = bundle.bindOptional("cubism.editor-model.effect.attrs");
        this.attrId = bundle.bindOptional("cubism.editor-model.attr.id");
        this.tempMotionSyncMapTempoInfoListUndo =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo");
        this.tempMotionSyncMapLoadSources =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.load-sources");
        this.tempMotionSyncMapIsTemporary =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.is-temporary");
        this.tempMotionSyncMapResetSourceListAndUpdateTargetId =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id");
        this.tempMotionSyncMapRemoveAllTemporarySources =
                bundle.bindOptional("cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources");
    }

    /**
     * Binds all available timeline host call sites, field handles, and class checks from the
     * given resolver.
     *
     * @param resolver verified member resolver for the active Cubism Editor host
     * @return newly bound timeline call-site bundle
     */
    public static EditorTimelineCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, bundle -> new EditorTimelineCallSites(bundle, resolver));
    }

    VerifiedMethodCallSite attrFSetValueCurve() {
        return require(attrFSetValueCurve, "cubism.editor-model.attr-f.set-value-curve");
    }

    VerifiedMethodCallSite attrSetValueAuto() {
        return require(attrSetValueAuto, "cubism.editor-model.attr.set-value-auto");
    }

    VerifiedMethodCallSite mutableSequenceSetCurveType() {
        return require(mutableSequenceSetCurveType, "cubism.editor-model.mutable-sequence.set-curve-type");
    }

    VerifiedMethodCallSite animationFileContentSceneDocs() {
        return require(animationFileContentSceneDocs, "cubism.editor-model.animation-file-content.scene-docs");
    }

    VerifiedClassCheck sceneDocumentClass() {
        return require(sceneDocumentClass, "cubism.editor-model.scene-document.class");
    }

    VerifiedMethodCallSite sceneDocumentSceneSource() {
        return require(sceneDocumentSceneSource, "cubism.editor-model.scene-document.scene-source");
    }

    VerifiedMethodCallSite animationFileContentCurrentSceneDoc() {
        return require(
                animationFileContentCurrentSceneDoc, "cubism.editor-model.animation-file-content.current-scene-doc");
    }

    VerifiedMethodCallSite sceneHandlerBasicUndo() {
        return require(sceneHandlerBasicUndo, "cubism.editor-model.scene-handler.basic-undo");
    }

    VerifiedMethodCallSite sceneDocumentCurrentEditMode() {
        return require(sceneDocumentCurrentEditMode, "cubism.editor-model.scene-document.current-edit-mode");
    }

    VerifiedMethodCallSite sceneDocumentCompletePack() {
        return require(sceneDocumentCompletePack, "cubism.editor-model.scene-document.complete-pack");
    }

    VerifiedMethodCallSite editModeBaseBegin() {
        return require(editModeBaseBegin, EditorTimelineAccessCore.EDIT_MODE_BASE_BEGIN);
    }

    VerifiedMethodCallSite undoAdd() {
        return require(undoAdd, "cubism.editor-model.undo.add");
    }

    VerifiedMethodCallSite completePackUpdateProject() {
        return require(completePackUpdateProject, "cubism.editor-model.complete-pack.update-project");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return require(completePackRepaintCanvas, "cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite undoAddListener() {
        return require(undoAddListener, "cubism.editor-model.undo.add-listener");
    }

    VerifiedMethodCallSite sceneDocumentUpdateModified() {
        return require(sceneDocumentUpdateModified, "cubism.editor-model.scene-document.update-modified");
    }

    VerifiedMethodCallSite undoGroupUndo() {
        return require(undoGroupUndo, "cubism.editor-model.undo.group-undo");
    }

    VerifiedMethodCallSite editModeBaseEnd() {
        return require(editModeBaseEnd, "cubism.editor-model.edit-mode-base.end");
    }

    VerifiedMethodCallSite attrFValueData() {
        return require(attrFValueData, "cubism.editor-model.attr-f.value-data");
    }

    VerifiedClassCheck mutableSequenceClass() {
        return require(mutableSequenceClass, "cubism.editor-model.mutable-sequence.class");
    }

    VerifiedMethodCallSite attrKeyFrames() {
        return require(attrKeyFrames, "cubism.editor-model.attr.key-frames");
    }

    VerifiedMethodCallSite attrValue() {
        return require(attrValue, "cubism.editor-model.attr.value");
    }

    VerifiedMethodCallSite vector2X() {
        return require(vector2X, "cubism.editor-model.vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return require(vector2Y, "cubism.editor-model.vector2.y");
    }

    VerifiedClassCheck vector2Class() {
        return require(vector2Class, "cubism.editor-model.vector2.class");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite bezierCtrlPointPos() {
        return require(bezierCtrlPointPos, "cubism.editor-model.bezier-ctrl-point.pos");
    }

    VerifiedMethodCallSite bezierCtrlPointValue() {
        return require(bezierCtrlPointValue, "cubism.editor-model.bezier-ctrl-point.value");
    }

    VerifiedMethodCallSite bezierCtrlPointCorner() {
        return require(bezierCtrlPointCorner, "cubism.editor-model.bezier-ctrl-point.corner");
    }

    VerifiedMethodCallSite sceneSourceSetSceneName() {
        return require(sceneSourceSetSceneName, "cubism.editor-model.scene-source.set-scene-name");
    }

    VerifiedMethodCallSite sceneSourceSceneName() {
        return require(sceneSourceSceneName, "cubism.editor-model.scene-source.scene-name");
    }

    VerifiedMethodCallSite sceneTimeFrame() {
        return require(sceneTimeFrame, "cubism.editor-model.scene-time.frame");
    }

    VerifiedMethodCallSite sceneTimeSetFrame() {
        return require(sceneTimeSetFrame, "cubism.editor-model.scene-time.set-frame");
    }

    VerifiedMethodCallSite animationFileContentSetCurrentSceneDoc() {
        return require(
                animationFileContentSetCurrentSceneDoc,
                "cubism.editor-model.animation-file-content.set-current-scene-doc");
    }

    VerifiedMethodCallSite sceneDocumentAnimation() {
        return require(sceneDocumentAnimation, "cubism.editor-model.scene-document.animation");
    }

    VerifiedMethodCallSite animationSetCurrentScene() {
        return require(animationSetCurrentScene, "cubism.editor-model.animation.set-current-scene");
    }

    VerifiedMethodCallSite sceneSourceDefaultCurveType() {
        return require(sceneSourceDefaultCurveType, "cubism.editor-model.scene-source.default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultCurveType() {
        return require(sceneSourceSetDefaultCurveType, "cubism.editor-model.scene-source.set-default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceDefaultPartCurveType() {
        return require(sceneSourceDefaultPartCurveType, "cubism.editor-model.scene-source.default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultPartCurveType() {
        return require(
                sceneSourceSetDefaultPartCurveType, "cubism.editor-model.scene-source.set-default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceLockMarker() {
        return require(sceneSourceLockMarker, "cubism.editor-model.scene-source.lock-marker");
    }

    VerifiedMethodCallSite sceneSourceSetLockMarker() {
        return require(sceneSourceSetLockMarker, "cubism.editor-model.scene-source.set-lock-marker");
    }

    VerifiedMethodCallSite sceneSourceFreezeMode() {
        return require(sceneSourceFreezeMode, "cubism.editor-model.scene-source.freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceSetFreezeMode() {
        return require(sceneSourceSetFreezeMode, "cubism.editor-model.scene-source.set-freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceFreezePos() {
        return require(sceneSourceFreezePos, "cubism.editor-model.scene-source.freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceSetFreezePos() {
        return require(sceneSourceSetFreezePos, "cubism.editor-model.scene-source.set-freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceFixAspect() {
        return require(sceneSourceFixAspect, "cubism.editor-model.scene-source.fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceSetFixAspect() {
        return require(sceneSourceSetFixAspect, "cubism.editor-model.scene-source.set-fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceExportMotionFile() {
        return require(sceneSourceExportMotionFile, "cubism.editor-model.scene-source.export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceSetExportMotionFile() {
        return require(sceneSourceSetExportMotionFile, "cubism.editor-model.scene-source.set-export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceLoopMotionEditAssist() {
        return require(sceneSourceLoopMotionEditAssist, "cubism.editor-model.scene-source.loop-motion-edit-assist");
    }

    VerifiedMethodCallSite sceneSourceSetLoopMotionEditAssist() {
        return require(
                sceneSourceSetLoopMotionEditAssist, "cubism.editor-model.scene-source.set-loop-motion-edit-assist");
    }

    VerifiedMethodCallSite movieInfoSetStartFrame() {
        return require(movieInfoSetStartFrame, "cubism.editor-model.movie-info.set-start-frame");
    }

    VerifiedMethodCallSite movieInfoStartFrame() {
        return require(movieInfoStartFrame, "cubism.editor-model.movie-info.start-frame");
    }

    VerifiedMethodCallSite movieInfoSetDuration() {
        return require(movieInfoSetDuration, "cubism.editor-model.movie-info.set-duration");
    }

    VerifiedMethodCallSite movieInfoDuration() {
        return require(movieInfoDuration, "cubism.editor-model.movie-info.duration");
    }

    VerifiedMethodCallSite movieInfoSetFps() {
        return require(movieInfoSetFps, "cubism.editor-model.movie-info.set-fps");
    }

    VerifiedMethodCallSite movieInfoFps() {
        return require(movieInfoFps, "cubism.editor-model.movie-info.fps");
    }

    VerifiedMethodCallSite movieInfoSetWidth() {
        return require(movieInfoSetWidth, "cubism.editor-model.movie-info.set-width");
    }

    VerifiedMethodCallSite movieInfoWidth() {
        return require(movieInfoWidth, "cubism.editor-model.movie-info.width");
    }

    VerifiedMethodCallSite movieInfoSetHeight() {
        return require(movieInfoSetHeight, "cubism.editor-model.movie-info.set-height");
    }

    VerifiedMethodCallSite movieInfoHeight() {
        return require(movieInfoHeight, "cubism.editor-model.movie-info.height");
    }

    VerifiedMethodCallSite movieInfoSetLoopMotion() {
        return require(movieInfoSetLoopMotion, "cubism.editor-model.movie-info.set-loop-motion");
    }

    VerifiedMethodCallSite movieInfoLoopMotion() {
        return require(movieInfoLoopMotion, "cubism.editor-model.movie-info.loop-motion");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceStart() {
        return require(movieInfoSetWorkspaceStart, "cubism.editor-model.movie-info.set-workspace-start");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceEnd() {
        return require(movieInfoSetWorkspaceEnd, "cubism.editor-model.movie-info.set-workspace-end");
    }

    VerifiedMethodCallSite movieInfoWorkspaceStart() {
        return require(movieInfoWorkspaceStart, "cubism.editor-model.movie-info.workspace-start");
    }

    VerifiedMethodCallSite movieInfoWorkspaceEnd() {
        return require(movieInfoWorkspaceEnd, "cubism.editor-model.movie-info.workspace-end");
    }

    VerifiedMethodCallSite sceneSourceSetTag() {
        return require(sceneSourceSetTag, "cubism.editor-model.scene-source.set-tag");
    }

    VerifiedMethodCallSite sceneSourceTag() {
        return require(sceneSourceTag, "cubism.editor-model.scene-source.tag");
    }

    VerifiedMethodCallSite sceneSourceSetMarker() {
        return require(sceneSourceSetMarker, "cubism.editor-model.scene-source.set-marker");
    }

    VerifiedMethodCallSite trackGroupChildren() {
        return require(trackGroupChildren, "cubism.editor-model.track-group.children");
    }

    VerifiedMethodCallSite trackGroupAddChild() {
        return require(trackGroupAddChild, "cubism.editor-model.track-group.add-child");
    }

    VerifiedMethodCallSite trackSourceParent() {
        return require(trackSourceParent, "cubism.editor-model.track-source.parent");
    }

    VerifiedMethodCallSite trackGroupRemoveChild() {
        return require(trackGroupRemoveChild, "cubism.editor-model.track-group.remove-child");
    }

    VerifiedMethodCallSite sceneSourceMovieInfo() {
        return require(sceneSourceMovieInfo, "cubism.editor-model.scene-source.movie-info");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return require(sceneSourceRootTrack, "cubism.editor-model.scene-source.root-track");
    }

    VerifiedMethodCallSite sceneSourceMarker() {
        return require(sceneSourceMarker, "cubism.editor-model.scene-source.marker");
    }

    VerifiedMethodCallSite sceneSourceSceneInstances() {
        return require(sceneSourceSceneInstances, "cubism.editor-model.scene-source.scene-instances");
    }

    VerifiedMethodCallSite sceneInstanceCurrentTime() {
        return require(sceneInstanceCurrentTime, "cubism.editor-model.scene-instance.current-time");
    }

    VerifiedFieldHandle animationTemplateDataStart() {
        return require(animationTemplateDataStart, "cubism.editor-model.animation-template-data.start");
    }

    VerifiedFieldHandle animationTemplateDataEnd() {
        return require(animationTemplateDataEnd, "cubism.editor-model.animation-template-data.end");
    }

    VerifiedFieldHandle animationTemplateDataRows() {
        return require(animationTemplateDataRows, "cubism.editor-model.animation-template-data.rows");
    }

    VerifiedMethodCallSite selectedAttrRowInfoAttrId() {
        return require(selectedAttrRowInfoAttrId, "cubism.editor-model.selected-attr-row-info.attr-id");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite selectedAttrRowInfoKeyframes() {
        return require(selectedAttrRowInfoKeyframes, "cubism.editor-model.selected-attr-row-info.keyframes");
    }

    VerifiedMethodCallSite selectedAttrRowInfoValues() {
        return require(selectedAttrRowInfoValues, "cubism.editor-model.selected-attr-row-info.values");
    }

    VerifiedMethodCallSite selectedAttrRowInfoPoints() {
        return require(selectedAttrRowInfoPoints, "cubism.editor-model.selected-attr-row-info.points");
    }

    VerifiedMethodCallSite selectedAttrRowInfoTypes() {
        return require(selectedAttrRowInfoTypes, "cubism.editor-model.selected-attr-row-info.types");
    }

    VerifiedMethodCallSite selectedAttrRowInfoBezierHandles() {
        return require(selectedAttrRowInfoBezierHandles, "cubism.editor-model.selected-attr-row-info.bezier-handles");
    }

    VerifiedMethodCallSite selectedAttrRowInfoRangeMin() {
        return require(selectedAttrRowInfoRangeMin, "cubism.editor-model.selected-attr-row-info.range-min");
    }

    VerifiedMethodCallSite selectedAttrRowInfoRangeMax() {
        return require(selectedAttrRowInfoRangeMax, "cubism.editor-model.selected-attr-row-info.range-max");
    }

    VerifiedMethodCallSite selectedAttrRowInfoOrderNumber() {
        return require(selectedAttrRowInfoOrderNumber, "cubism.editor-model.selected-attr-row-info.order-number");
    }

    VerifiedMethodCallSite attrRemoveValueAuto() {
        return require(attrRemoveValueAuto, "cubism.editor-model.attr.remove-value-auto");
    }

    VerifiedMethodCallSite attrPtSetValueAuto() {
        return require(attrPtSetValueAuto, "cubism.editor-model.attr-pt.set-value-auto");
    }

    VerifiedMethodCallSite attrISetValueAuto() {
        return require(attrISetValueAuto, "cubism.editor-model.attr-i.set-value-auto");
    }

    VerifiedMethodCallSite mutableSequenceForceUpdate() {
        return require(mutableSequenceForceUpdate, "cubism.editor-model.mutable-sequence.force-update");
    }

    VerifiedMethodCallSite mutableSequenceCurveType() {
        return require(mutableSequenceCurveType, "cubism.editor-model.mutable-sequence.curve-type");
    }

    VerifiedMethodCallSite mutableSequencePoint() {
        return require(mutableSequencePoint, "cubism.editor-model.mutable-sequence.point");
    }

    VerifiedMethodCallSite bezierPointPrev() {
        return require(bezierPointPrev, "cubism.editor-model.bezier-point.prev");
    }

    VerifiedMethodCallSite bezierPointNext() {
        return require(bezierPointNext, "cubism.editor-model.bezier-point.next");
    }

    VerifiedMethodCallSite bezierPointForceFixSmoothHandle() {
        return require(bezierPointForceFixSmoothHandle, "cubism.editor-model.bezier-point.force-fix-smooth-handle");
    }

    VerifiedMethodCallSite bezierPointSetForceFixSmoothHandle() {
        return require(
                bezierPointSetForceFixSmoothHandle, "cubism.editor-model.bezier-point.set-force-fix-smooth-handle");
    }

    VerifiedMethodCallSite trackTextTextLayer() {
        return require(trackTextTextLayer, "cubism.editor-model.track-text.text-layer");
    }

    VerifiedMethodCallSite trackSourceSetDirty() {
        return require(trackSourceSetDirty, "cubism.editor-model.track-source.set-dirty");
    }

    VerifiedClassCheck trackModelClass() {
        return require(trackModelClass, "cubism.editor-model.track-model.class");
    }

    VerifiedMethodCallSite trackModelFormAnimationSet() {
        return require(trackModelFormAnimationSet, "cubism.editor-model.track-model.form-animation-set");
    }

    VerifiedMethodCallSite trackSourceSetUserData() {
        return require(trackSourceSetUserData, "cubism.editor-model.track-source.set-user-data");
    }

    VerifiedMethodCallSite trackSourceSetName() {
        return require(trackSourceSetName, "cubism.editor-model.track-source.set-name");
    }

    VerifiedMethodCallSite trackSourceName() {
        return require(trackSourceName, "cubism.editor-model.track-source.name");
    }

    VerifiedMethodCallSite trackSourceSetStart() {
        return require(trackSourceSetStart, "cubism.editor-model.track-source.set-start");
    }

    VerifiedMethodCallSite trackSourceStart() {
        return require(trackSourceStart, "cubism.editor-model.track-source.start");
    }

    VerifiedMethodCallSite trackSourceSetDuration() {
        return require(trackSourceSetDuration, "cubism.editor-model.track-source.set-duration");
    }

    VerifiedMethodCallSite trackSourceDuration() {
        return require(trackSourceDuration, "cubism.editor-model.track-source.duration");
    }

    VerifiedMethodCallSite trackSourceSetVisible() {
        return require(trackSourceSetVisible, "cubism.editor-model.track-source.set-visible");
    }

    VerifiedMethodCallSite trackSourceVisible() {
        return require(trackSourceVisible, "cubism.editor-model.track-source.visible");
    }

    VerifiedMethodCallSite trackSourceSetEditable() {
        return require(trackSourceSetEditable, "cubism.editor-model.track-source.set-editable");
    }

    VerifiedMethodCallSite trackSourceEditable() {
        return require(trackSourceEditable, "cubism.editor-model.track-source.editable");
    }

    VerifiedMethodCallSite trackSourceSetMute() {
        return require(trackSourceSetMute, "cubism.editor-model.track-source.set-mute");
    }

    VerifiedMethodCallSite trackSourceMute() {
        return require(trackSourceMute, "cubism.editor-model.track-source.mute");
    }

    VerifiedMethodCallSite trackSourceSetRepeat() {
        return require(trackSourceSetRepeat, "cubism.editor-model.track-source.set-repeat");
    }

    VerifiedMethodCallSite trackSourceRepeat() {
        return require(trackSourceRepeat, "cubism.editor-model.track-source.repeat");
    }

    VerifiedMethodCallSite trackSourceGuide() {
        return require(trackSourceGuide, "cubism.editor-model.track-source.guide");
    }

    VerifiedMethodCallSite trackSourceSetGuide() {
        return require(trackSourceSetGuide, "cubism.editor-model.track-source.set-guide");
    }

    VerifiedMethodCallSite trackSourceSoloSwitch() {
        return require(trackSourceSoloSwitch, "cubism.editor-model.track-source.solo-switch");
    }

    VerifiedMethodCallSite trackSourceSetSoloSwitch() {
        return require(trackSourceSetSoloSwitch, "cubism.editor-model.track-source.set-solo-switch");
    }

    VerifiedMethodCallSite trackSourceSoloOrVisible() {
        return require(trackSourceSoloOrVisible, "cubism.editor-model.track-source.solo-or-visible");
    }

    VerifiedMethodCallSite trackSourceInternalOffset() {
        return require(trackSourceInternalOffset, "cubism.editor-model.track-source.internal-offset");
    }

    VerifiedMethodCallSite trackSourceSetInternalOffset() {
        return require(trackSourceSetInternalOffset, "cubism.editor-model.track-source.set-internal-offset");
    }

    VerifiedMethodCallSite trackSourceOriginPoint() {
        return require(trackSourceOriginPoint, "cubism.editor-model.track-source.origin-point");
    }

    VerifiedMethodCallSite trackSourceSetOriginPoint() {
        return require(trackSourceSetOriginPoint, "cubism.editor-model.track-source.set-origin-point");
    }

    VerifiedMethodCallSite trackSourceUserData() {
        return require(trackSourceUserData, "cubism.editor-model.track-source.user-data");
    }

    VerifiedClassCheck trackGroupClass() {
        return require(trackGroupClass, "cubism.editor-model.track-group.class");
    }

    VerifiedMethodCallSite trackModelEyeBlink() {
        return require(trackModelEyeBlink, "cubism.editor-model.track-model.eye-blink");
    }

    VerifiedMethodCallSite effectActive() {
        return require(effectActive, "cubism.editor-model.effect.active");
    }

    VerifiedMethodCallSite effectEyeBlinkName() {
        return require(effectEyeBlinkName, "cubism.editor-model.effect-eye-blink.name");
    }

    VerifiedMethodCallSite effectEyeBlinkParamAttrIds() {
        return require(effectEyeBlinkParamAttrIds, "cubism.editor-model.effect-eye-blink.param-attr-ids");
    }

    VerifiedFieldHandle effectEyeBlinkInvert() {
        return require(effectEyeBlinkInvert, "cubism.editor-model.effect-eye-blink.invert");
    }

    VerifiedFieldHandle effectEyeBlinkRelative() {
        return require(effectEyeBlinkRelative, "cubism.editor-model.effect-eye-blink.relative");
    }

    VerifiedMethodCallSite effectSetActive() {
        return require(effectSetActive, "cubism.editor-model.effect.set-active");
    }

    VerifiedMethodCallSite effectEyeBlinkSetName() {
        return require(effectEyeBlinkSetName, "cubism.editor-model.effect-eye-blink.set-name");
    }

    VerifiedMethodCallSite effectEyeBlinkSetParamAttrIds() {
        return require(effectEyeBlinkSetParamAttrIds, "cubism.editor-model.effect-eye-blink.set-param-attr-ids");
    }

    VerifiedMethodCallSite trackModelLipSync() {
        return require(trackModelLipSync, "cubism.editor-model.track-model.lip-sync");
    }

    VerifiedMethodCallSite effectLipSyncName() {
        return require(effectLipSyncName, "cubism.editor-model.effect-lip-sync.name");
    }

    VerifiedMethodCallSite effectLipSyncParamAttrIds() {
        return require(effectLipSyncParamAttrIds, "cubism.editor-model.effect-lip-sync.param-attr-ids");
    }

    VerifiedMethodCallSite effectLipSyncInvert() {
        return require(effectLipSyncInvert, "cubism.editor-model.effect-lip-sync.invert");
    }

    VerifiedMethodCallSite effectLipSyncRelative() {
        return require(effectLipSyncRelative, "cubism.editor-model.effect-lip-sync.relative");
    }

    VerifiedFieldHandle effectLipSyncSyncTrackGuid() {
        return require(effectLipSyncSyncTrackGuid, "cubism.editor-model.effect-lip-sync.sync-track-guid");
    }

    VerifiedMethodCallSite effectLipSyncSetName() {
        return require(effectLipSyncSetName, "cubism.editor-model.effect-lip-sync.set-name");
    }

    VerifiedMethodCallSite effectLipSyncSetParamAttrIds() {
        return require(effectLipSyncSetParamAttrIds, "cubism.editor-model.effect-lip-sync.set-param-attr-ids");
    }

    VerifiedMethodCallSite effectLipSyncSetInvert() {
        return require(effectLipSyncSetInvert, "cubism.editor-model.effect-lip-sync.set-invert");
    }

    VerifiedMethodCallSite effectLipSyncSetRelative() {
        return require(effectLipSyncSetRelative, "cubism.editor-model.effect-lip-sync.set-relative");
    }

    VerifiedMethodCallSite trackModelFormEdit() {
        return require(trackModelFormEdit, "cubism.editor-model.track-model.form-edit");
    }

    VerifiedMethodCallSite effectFormEditApplyEditResult() {
        return require(effectFormEditApplyEditResult, "cubism.editor-model.effect-form-edit.apply-edit-result");
    }

    VerifiedMethodCallSite effectFormEditLocalFormAnimation() {
        return require(effectFormEditLocalFormAnimation, "cubism.editor-model.effect-form-edit.local-form-animation");
    }

    VerifiedMethodCallSite effectFormEditFlattenView() {
        return require(effectFormEditFlattenView, "cubism.editor-model.effect-form-edit.flatten-view");
    }

    VerifiedMethodCallSite effectFormEditSetApplyEditResult() {
        return require(effectFormEditSetApplyEditResult, "cubism.editor-model.effect-form-edit.set-apply-edit-result");
    }

    VerifiedMethodCallSite effectFormEditSetLocalFormAnimation() {
        return require(
                effectFormEditSetLocalFormAnimation, "cubism.editor-model.effect-form-edit.set-local-form-animation");
    }

    VerifiedMethodCallSite effectFormEditSetFlattenView() {
        return require(effectFormEditSetFlattenView, "cubism.editor-model.effect-form-edit.set-flatten-view");
    }

    VerifiedClassCheck trackMotionExportableClass() {
        return require(trackMotionExportableClass, "cubism.editor-model.track-motion-exportable.class");
    }

    VerifiedMethodCallSite trackSceneSetWorkAreaReferenced() {
        return require(trackSceneSetWorkAreaReferenced, "cubism.editor-model.track-scene.set-work-area-referenced");
    }

    VerifiedMethodCallSite trackSceneWorkAreaReferenced() {
        return require(trackSceneWorkAreaReferenced, "cubism.editor-model.track-scene.work-area-referenced");
    }

    VerifiedMethodCallSite trackSceneAddTimeRemapEffect() {
        return require(trackSceneAddTimeRemapEffect, "cubism.editor-model.track-scene.add-time-remap-effect");
    }

    VerifiedMethodCallSite trackSceneRemoveTimeRemapEffect() {
        return require(trackSceneRemoveTimeRemapEffect, "cubism.editor-model.track-scene.remove-time-remap-effect");
    }

    VerifiedMethodCallSite trackSceneTimeRemapped() {
        return require(trackSceneTimeRemapped, "cubism.editor-model.track-scene.time-remapped");
    }

    VerifiedClassCheck trackTextClass() {
        return require(trackTextClass, "cubism.editor-model.track-text.class");
    }

    VerifiedClassCheck trackSceneClass() {
        return require(trackSceneClass, "cubism.editor-model.track-scene.class");
    }

    VerifiedMethodCallSite formAnimationSetFormMap() {
        return require(formAnimationSetFormMap, "cubism.editor-model.form-animation-set.form-map");
    }

    VerifiedMethodCallSite formKeyFormsGuid() {
        return require(formKeyFormsGuid, "cubism.editor-model.form-key-forms.guid");
    }

    VerifiedMethodCallSite formKeyFormsName() {
        return require(formKeyFormsName, "cubism.editor-model.form-key-forms.name");
    }

    VerifiedMethodCallSite formKeyFormsKeyframes() {
        return require(formKeyFormsKeyframes, "cubism.editor-model.form-key-forms.keyframes");
    }

    VerifiedMethodCallSite formFramePos() {
        return require(formFramePos, "cubism.editor-model.form-frame.pos");
    }

    VerifiedMethodCallSite formFrameTargetForm() {
        return require(formFrameTargetForm, "cubism.editor-model.form-frame.target-form");
    }

    VerifiedMethodCallSite formFrameOriginalForm() {
        return require(formFrameOriginalForm, "cubism.editor-model.form-frame.original-form");
    }

    VerifiedMethodCallSite formKeyFormsParentDeformerGuid() {
        return require(formKeyFormsParentDeformerGuid, "cubism.editor-model.form-key-forms.parent-deformer-guid");
    }

    VerifiedMethodCallSite formAnimationSetIsSameTopology() {
        return require(formAnimationSetIsSameTopology, "cubism.editor-model.form-animation-set.is-same-topology");
    }

    VerifiedMethodCallSite formAllPointRef() {
        return require(formAllPointRef, "cubism.editor-model.form.all-point-ref");
    }

    VerifiedMethodCallSite pointRefPos() {
        return require(pointRefPos, "cubism.editor-model.point-ref.pos");
    }

    VerifiedMethodCallSite formAnimationSetPrepareUndo() {
        return require(formAnimationSetPrepareUndo, "cubism.editor-model.form-animation-set.prepare-undo");
    }

    VerifiedMethodCallSite formAnimationSetCreateKeyframe() {
        return require(formAnimationSetCreateKeyframe, "cubism.editor-model.form-animation-set.create-keyframe");
    }

    VerifiedMethodCallSite formAnimationSetUpdateTrackInstance() {
        return require(
                formAnimationSetUpdateTrackInstance, "cubism.editor-model.form-animation-set.update-track-instance");
    }

    VerifiedMethodCallSite pointRefMoveToLocal() {
        return require(pointRefMoveToLocal, "cubism.editor-model.point-ref.move-to-local");
    }

    VerifiedMethodCallSite formSetUpdated() {
        return require(formSetUpdated, "cubism.editor-model.form.set-updated");
    }

    VerifiedMethodCallSite formAnimationSetRemoveKeyframe() {
        return require(formAnimationSetRemoveKeyframe, "cubism.editor-model.form-animation-set.remove-keyframe");
    }

    VerifiedMethodCallSite formAnimationSetResetKeyframe() {
        return require(formAnimationSetResetKeyframe, "cubism.editor-model.form-animation-set.reset-keyframe");
    }

    VerifiedMethodCallSite formKeyFormsTimeRemapping() {
        return require(formKeyFormsTimeRemapping, "cubism.editor-model.form-key-forms.time-remapping");
    }

    VerifiedMethodCallSite formKeyFormsInterpolatedForm() {
        return require(formKeyFormsInterpolatedForm, "cubism.editor-model.form-key-forms.interpolated-form");
    }

    VerifiedMethodCallSite sceneSourceGuid() {
        return require(sceneSourceGuid, "cubism.editor-model.scene-source.guid");
    }

    VerifiedMethodCallSite trackSourceSoundEffect() {
        return require(trackSourceSoundEffect, "cubism.editor-model.track-source.sound-effect");
    }

    VerifiedMethodCallSite trackSoundSetMovie() {
        return require(trackSoundSetMovie, "cubism.editor-model.track-sound.set-movie");
    }

    VerifiedMethodCallSite trackSoundReplaceResource() {
        return require(trackSoundReplaceResource, "cubism.editor-model.track-sound.replace-resource");
    }

    VerifiedMethodCallSite trackSoundResourceDuration() {
        return require(trackSoundResourceDuration, "cubism.editor-model.track-sound.resource-duration");
    }

    VerifiedMethodCallSite trackSourceVisualEffect() {
        return require(trackSourceVisualEffect, "cubism.editor-model.track-source.visual-effect");
    }

    VerifiedMethodCallSite trackImageSetImage() {
        return require(trackImageSetImage, "cubism.editor-model.track-image.set-image");
    }

    VerifiedMethodCallSite trackImageReplaceResource() {
        return require(trackImageReplaceResource, "cubism.editor-model.track-image.replace-resource");
    }

    VerifiedMethodCallSite trackGuideImageSetGuideImages() {
        return require(trackGuideImageSetGuideImages, "cubism.editor-model.track-guide-image.set-guide-images");
    }

    VerifiedMethodCallSite trackGuideImageReplaceResource() {
        return require(trackGuideImageReplaceResource, "cubism.editor-model.track-guide-image.replace-resource");
    }

    VerifiedMethodCallSite trackModelSetModel() {
        return require(trackModelSetModel, "cubism.editor-model.track-model.set-model");
    }

    VerifiedMethodCallSite trackMoc3SetMoc3() {
        return require(trackMoc3SetMoc3, "cubism.editor-model.track-moc3.set-moc3");
    }

    VerifiedMethodCallSite textLayerCreateSample() {
        return require(textLayerCreateSample, "cubism.editor-model.text-layer.create-sample");
    }

    VerifiedMethodCallSite trackTextSetTextLayer() {
        return require(trackTextSetTextLayer, "cubism.editor-model.track-text.set-text-layer");
    }

    VerifiedMethodCallSite trackTextSetLayout() {
        return require(trackTextSetLayout, "cubism.editor-model.track-text.set-layout");
    }

    VerifiedMethodCallSite textLayerSetText() {
        return require(textLayerSetText, "cubism.editor-model.text-layer.set-text");
    }

    VerifiedMethodCallSite textLayerSetDirty() {
        return require(textLayerSetDirty, "cubism.editor-model.text-layer.set-dirty");
    }

    VerifiedMethodCallSite trackSceneReplaceScene() {
        return require(trackSceneReplaceScene, "cubism.editor-model.track-scene.replace-scene");
    }

    VerifiedMethodCallSite textLayerText() {
        return require(textLayerText, "cubism.editor-model.text-layer.text");
    }

    VerifiedMethodCallSite trackSceneResourceSceneGuid() {
        return require(trackSceneResourceSceneGuid, "cubism.editor-model.track-scene.resource-scene-guid");
    }

    VerifiedMethodCallSite trackModelModel() {
        return require(trackModelModel, "cubism.editor-model.track-model.model");
    }

    VerifiedClassCheck trackMoc3Class() {
        return require(trackMoc3Class, "cubism.editor-model.track-moc3.class");
    }

    VerifiedMethodCallSite trackSourceGuid() {
        return require(trackSourceGuid, "cubism.editor-model.track-source.guid");
    }

    VerifiedClassCheck trackSoundClass() {
        return require(trackSoundClass, "cubism.editor-model.track-sound.class");
    }

    VerifiedClassCheck trackImageClass() {
        return require(trackImageClass, "cubism.editor-model.track-image.class");
    }

    VerifiedClassCheck trackGuideImageClass() {
        return require(trackGuideImageClass, "cubism.editor-model.track-guide-image.class");
    }

    VerifiedMethodCallSite trackGuideImageGuideImageEffect() {
        return require(trackGuideImageGuideImageEffect, "cubism.editor-model.track-guide-image.guide-image-effect");
    }

    VerifiedMethodCallSite textLayerSetFontSize() {
        return require(textLayerSetFontSize, "cubism.editor-model.text-layer.set-font-size");
    }

    VerifiedMethodCallSite textLayerSetFont() {
        return require(textLayerSetFont, "cubism.editor-model.text-layer.set-font");
    }

    VerifiedMethodCallSite textLayerSetFillColor() {
        return require(textLayerSetFillColor, "cubism.editor-model.text-layer.set-fill-color");
    }

    VerifiedMethodCallSite textLayerSetDrawColor() {
        return require(textLayerSetDrawColor, "cubism.editor-model.text-layer.set-draw-color");
    }

    VerifiedMethodCallSite textLayerSetStrokeWidth() {
        return require(textLayerSetStrokeWidth, "cubism.editor-model.text-layer.set-stroke-width");
    }

    VerifiedMethodCallSite textLayerSetLineFeed() {
        return require(textLayerSetLineFeed, "cubism.editor-model.text-layer.set-line-feed");
    }

    VerifiedMethodCallSite textLayerSetVerticalLine() {
        return require(textLayerSetVerticalLine, "cubism.editor-model.text-layer.set-vertical-line");
    }

    VerifiedMethodCallSite textLayerSetTextAlign() {
        return require(textLayerSetTextAlign, "cubism.editor-model.text-layer.set-text-align");
    }

    VerifiedMethodCallSite textLayerSetCap() {
        return require(textLayerSetCap, "cubism.editor-model.text-layer.set-cap");
    }

    VerifiedMethodCallSite textLayerSetJoin() {
        return require(textLayerSetJoin, "cubism.editor-model.text-layer.set-join");
    }

    VerifiedMethodCallSite textLayerSetMiterLimit() {
        return require(textLayerSetMiterLimit, "cubism.editor-model.text-layer.set-miter-limit");
    }

    VerifiedMethodCallSite movieInfoCenter() {
        return require(movieInfoCenter, "cubism.editor-model.movie-info.center");
    }

    VerifiedMethodCallSite trackSourceSetupVisualHandler() {
        return require(trackSourceSetupVisualHandler, "cubism.editor-model.track-source.setup-visual-handler");
    }

    VerifiedMethodCallSite trackGuideImageSetGuideImageEffect() {
        return require(
                trackGuideImageSetGuideImageEffect, "cubism.editor-model.track-guide-image.set-guide-image-effect");
    }

    VerifiedMethodCallSite trackSourceEffectManager() {
        return require(trackSourceEffectManager, "cubism.editor-model.track-source.effect-manager");
    }

    VerifiedMethodCallSite effectManagerAddEffect() {
        return require(effectManagerAddEffect, "cubism.editor-model.effect-manager.add-effect");
    }

    VerifiedMethodCallSite trackSourceSetupSoundHandler() {
        return require(trackSourceSetupSoundHandler, "cubism.editor-model.track-source.setup-sound-handler");
    }

    VerifiedMethodCallSite trackSourceSetGuid() {
        return require(trackSourceSetGuid, "cubism.editor-model.track-source.set-guid");
    }

    VerifiedMethodCallSite trackSourceSetup() {
        return require(trackSourceSetup, "cubism.editor-model.track-source.setup");
    }

    VerifiedMethodCallSite attrSetActive() {
        return require(attrSetActive, "cubism.editor-model.attr.set-active");
    }

    VerifiedMethodCallSite attrActive() {
        return require(attrActive, "cubism.editor-model.attr.active");
    }

    VerifiedMethodCallSite attrSetFreezeMode() {
        return require(attrSetFreezeMode, "cubism.editor-model.attr.set-freeze-mode");
    }

    VerifiedMethodCallSite attrEditable() {
        return require(attrEditable, "cubism.editor-model.attr.editable");
    }

    VerifiedMethodCallSite sceneInstanceRootTrack() {
        return require(sceneInstanceRootTrack, "cubism.editor-model.scene-instance.root-track");
    }

    VerifiedMethodCallSite trackInstanceUpdate() {
        return require(trackInstanceUpdate, "cubism.editor-model.track-instance.update");
    }

    VerifiedClassCheck sceneInstanceClass() {
        return require(sceneInstanceClass, "cubism.editor-model.scene-instance.class");
    }

    VerifiedMethodCallSite sceneInstanceAllTracks() {
        return require(sceneInstanceAllTracks, "cubism.editor-model.scene-instance.all-tracks");
    }

    VerifiedClassCheck trackModelInstanceClass() {
        return require(trackModelInstanceClass, "cubism.editor-model.track-model-instance.class");
    }

    VerifiedMethodCallSite trackInstanceSource() {
        return require(trackInstanceSource, "cubism.editor-model.track-instance.source");
    }

    VerifiedMethodCallSite trackModelInstanceModelInstance() {
        return require(trackModelInstanceModelInstance, "cubism.editor-model.track-model-instance.model-instance");
    }

    VerifiedMethodCallSite modelParameterSet() {
        return require(modelParameterSet, "cubism.editor-model.model.parameter-set");
    }

    VerifiedMethodCallSite parameterSetParameters() {
        return require(parameterSetParameters, "cubism.editor-model.parameter-set.parameters");
    }

    VerifiedMethodCallSite parameterId() {
        return require(parameterId, "cubism.editor-model.parameter.id");
    }

    VerifiedMethodCallSite parameterValue() {
        return require(parameterValue, "cubism.editor-model.parameter.value");
    }

    VerifiedMethodCallSite sceneDocumentViewContexts() {
        return require(sceneDocumentViewContexts, "cubism.editor-model.scene-document.view-contexts");
    }

    VerifiedMethodCallSite bezierCtrlPointSetPos() {
        return require(bezierCtrlPointSetPos, "cubism.editor-model.bezier-ctrl-point.set-pos");
    }

    VerifiedMethodCallSite bezierCtrlPointSetValue() {
        return require(bezierCtrlPointSetValue, "cubism.editor-model.bezier-ctrl-point.set-value");
    }

    VerifiedMethodCallSite bezierCtrlPointSetCorner() {
        return require(bezierCtrlPointSetCorner, "cubism.editor-model.bezier-ctrl-point.set-corner");
    }

    VerifiedMethodCallSite attrGetOptionParam() {
        return require(attrGetOptionParam, "cubism.editor-model.attr.get-option-param");
    }

    VerifiedMethodCallSite attrSetOptionParam() {
        return require(attrSetOptionParam, "cubism.editor-model.attr.set-option-param");
    }

    VerifiedFieldHandle attrOptionParam() {
        return require(attrOptionParam, "cubism.editor-model.attr.option-param");
    }

    VerifiedMethodCallSite attrTrack() {
        return require(attrTrack, "cubism.editor-model.attr.track");
    }

    VerifiedMethodCallSite attrFReadOnly() {
        return require(attrFReadOnly, "cubism.editor-model.attr-f.read-only");
    }

    VerifiedClassCheck animationFileContentClass() {
        return require(animationFileContentClass, "cubism.editor-model.animation-file-content.class");
    }

    VerifiedClassCheck bezierCtrlPointClass() {
        return require(bezierCtrlPointClass, "cubism.editor-model.bezier-ctrl-point.class");
    }

    VerifiedClassCheck movieInfoClass() {
        return require(movieInfoClass, "cubism.editor-model.movie-info.class");
    }

    VerifiedClassCheck selectedAttrRowInfoClass() {
        return require(selectedAttrRowInfoClass, "cubism.editor-model.selected-attr-row-info.class");
    }

    VerifiedClassCheck animationTemplateDataClass() {
        return require(animationTemplateDataClass, "cubism.editor-model.animation-template-data.class");
    }

    VerifiedClassCheck bezierPointClass() {
        return require(bezierPointClass, "cubism.editor-model.bezier-point.class");
    }

    VerifiedClassCheck effectEyeBlinkClass() {
        return require(effectEyeBlinkClass, "cubism.editor-model.effect-eye-blink.class");
    }

    VerifiedClassCheck effectLipSyncClass() {
        return require(effectLipSyncClass, "cubism.editor-model.effect-lip-sync.class");
    }

    VerifiedClassCheck effectFormEditClass() {
        return require(effectFormEditClass, "cubism.editor-model.effect-form-edit.class");
    }

    VerifiedClassCheck attrClass() {
        return require(attrClass, "cubism.editor-model.attr.class");
    }

    VerifiedClassCheck sceneSourceClass() {
        return require(sceneSourceClass, "cubism.editor-model.scene-source.class");
    }

    VerifiedClassCheck trackSourceClass() {
        return require(trackSourceClass, "cubism.editor-model.track-source.class");
    }

    VerifiedClassCheck effectSceneTrackClass() {
        return require(effectSceneTrackClass, "cubism.editor-model.effect-scene-track.class");
    }

    VerifiedClassCheck ldColorClass() {
        return require(ldColorClass, "cubism.editor-model.ld-color.class");
    }

    VerifiedClassCheck effectManagerClass() {
        return require(effectManagerClass, "cubism.editor-model.effect-manager.class");
    }

    VerifiedClassCheck effectClass() {
        return require(effectClass, "cubism.editor-model.effect.class");
    }

    VerifiedFieldHandle curveTypeLinear() {
        return require(curveTypeLinear, "cubism.editor-model.curve-type.linear");
    }

    VerifiedFieldHandle curveTypeBezier() {
        return require(curveTypeBezier, "cubism.editor-model.curve-type.bezier");
    }

    VerifiedFieldHandle curveTypeSmooth() {
        return require(curveTypeSmooth, "cubism.editor-model.curve-type.smooth");
    }

    VerifiedFieldHandle curveTypeStep() {
        return require(curveTypeStep, "cubism.editor-model.curve-type.step");
    }

    VerifiedFieldHandle curveTypeInverseStep() {
        return require(curveTypeInverseStep, "cubism.editor-model.curve-type.inverse-step");
    }

    VerifiedFieldHandle attrOptionKeyFadeInMsec() {
        return require(attrOptionKeyFadeInMsec, "cubism.editor-model.attr.option-key-fade-in-msec");
    }

    VerifiedFieldHandle attrOptionKeyFadeOutMsec() {
        return require(attrOptionKeyFadeOutMsec, "cubism.editor-model.attr.option-key-fade-out-msec");
    }

    VerifiedFieldHandle curveTypeHandle(final dev.turboism.sdk.cubism.model.AnimationCurveType curveType) {
        return switch (curveType) {
            case LINEAR -> curveTypeLinear();
            case BEZIER -> curveTypeBezier();
            case SMOOTH -> curveTypeSmooth();
            case STEP -> curveTypeStep();
            case INVERSE_STEP -> curveTypeInverseStep();
        };
    }

    VerifiedFieldHandle staticFieldHandle(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.curve-type.bezier" -> curveTypeBezier();
            case "cubism.editor-model.curve-type.inverse-step" -> curveTypeInverseStep();
            case "cubism.editor-model.curve-type.linear" -> curveTypeLinear();
            case "cubism.editor-model.curve-type.smooth" -> curveTypeSmooth();
            case "cubism.editor-model.curve-type.step" -> curveTypeStep();
            case "cubism.editor-model.anim-target-version.unselected" -> animTargetVersionUnselected();
            case "cubism.editor-model.anim-target-version.for-movie" -> animTargetVersionForMovie();
            case "cubism.editor-model.anim-target-version.for-unity-sdk" -> animTargetVersionForUnitySdk();
            case "cubism.editor-model.anim-target-version.for-sdk" -> animTargetVersionForSdk();
            case "cubism.editor-model.anim-target-version.for-ae-plugin" -> animTargetVersionForAePlugin();
            case "cubism.editor-model.frame-index-type.zero-index" -> frameIndexTypeZeroIndex();
            case "cubism.editor-model.frame-index-type.one-index" -> frameIndexTypeOneIndex();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported timeline static field alias: " + alias,
                        null);
        };
    }

    VerifiedMethodCallSite movieInfoFadeInMsec() {
        return require(movieInfoFadeInMsec, "cubism.editor-model.movie-info.fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeInMsec() {
        return require(movieInfoSetFadeInMsec, "cubism.editor-model.movie-info.set-fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoFadeOutMsec() {
        return require(movieInfoFadeOutMsec, "cubism.editor-model.movie-info.fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeOutMsec() {
        return require(movieInfoSetFadeOutMsec, "cubism.editor-model.movie-info.set-fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoBezierRestricted() {
        return require(movieInfoBezierRestricted, "cubism.editor-model.movie-info.bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoSetBezierRestricted() {
        return require(movieInfoSetBezierRestricted, "cubism.editor-model.movie-info.set-bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoBackground() {
        return require(movieInfoBackground, "cubism.editor-model.movie-info.background");
    }

    VerifiedMethodCallSite movieInfoSetBackground() {
        return require(movieInfoSetBackground, "cubism.editor-model.movie-info.set-background");
    }

    VerifiedMethodCallSite movieInfoFrameIndexType() {
        return require(movieInfoFrameIndexType, "cubism.editor-model.movie-info.frame-index-type");
    }

    VerifiedMethodCallSite movieInfoSetFrameIndexType() {
        return require(movieInfoSetFrameIndexType, "cubism.editor-model.movie-info.set-frame-index-type");
    }

    VerifiedMethodCallSite movieInfoDurationLock() {
        return require(movieInfoDurationLock, "cubism.editor-model.movie-info.duration-lock");
    }

    VerifiedMethodCallSite movieInfoSetDurationLock() {
        return require(movieInfoSetDurationLock, "cubism.editor-model.movie-info.set-duration-lock");
    }

    VerifiedMethodCallSite sceneSourceTargetVersion() {
        return require(sceneSourceTargetVersion, "cubism.editor-model.scene-source.target-version");
    }

    VerifiedMethodCallSite sceneSourceSetTargetVersion() {
        return require(sceneSourceSetTargetVersion, "cubism.editor-model.scene-source.set-target-version");
    }

    VerifiedMethodCallSite animationTargetVersion() {
        return require(animationTargetVersion, "cubism.editor-model.animation.target-version");
    }

    VerifiedMethodCallSite animationSetTargetVersion() {
        return require(animationSetTargetVersion, "cubism.editor-model.animation.set-target-version");
    }

    VerifiedMethodCallSite animationSmoothCurveLegacyMode() {
        return require(animationSmoothCurveLegacyMode, "cubism.editor-model.animation.smooth-curve-legacy-mode");
    }

    VerifiedMethodCallSite animationSetSmoothCurveLegacyMode() {
        return require(animationSetSmoothCurveLegacyMode, "cubism.editor-model.animation.set-smooth-curve-legacy-mode");
    }

    VerifiedClassCheck colorClass() {
        return require(colorClass, "cubism.editor-model.color.class");
    }

    VerifiedMethodCallSite colorRed() {
        return require(colorRed, "cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite colorGreen() {
        return require(colorGreen, "cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorBlue() {
        return require(colorBlue, "cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorAlpha() {
        return require(colorAlpha, "cubism.editor-model.color.alpha");
    }

    VerifiedFieldHandle animTargetVersionUnselected() {
        return require(animTargetVersionUnselected, "cubism.editor-model.anim-target-version.unselected");
    }

    VerifiedFieldHandle animTargetVersionForMovie() {
        return require(animTargetVersionForMovie, "cubism.editor-model.anim-target-version.for-movie");
    }

    VerifiedFieldHandle animTargetVersionForUnitySdk() {
        return require(animTargetVersionForUnitySdk, "cubism.editor-model.anim-target-version.for-unity-sdk");
    }

    VerifiedFieldHandle animTargetVersionForSdk() {
        return require(animTargetVersionForSdk, "cubism.editor-model.anim-target-version.for-sdk");
    }

    VerifiedFieldHandle animTargetVersionForAePlugin() {
        return require(animTargetVersionForAePlugin, "cubism.editor-model.anim-target-version.for-ae-plugin");
    }

    VerifiedFieldHandle frameIndexTypeZeroIndex() {
        return require(frameIndexTypeZeroIndex, "cubism.editor-model.frame-index-type.zero-index");
    }

    VerifiedFieldHandle frameIndexTypeOneIndex() {
        return require(frameIndexTypeOneIndex, "cubism.editor-model.frame-index-type.one-index");
    }

    VerifiedFieldHandle animTargetVersionHandle(final dev.turboism.sdk.cubism.model.AnimationTargetVersion version) {
        return switch (version) {
            case UNSELECTED -> animTargetVersionUnselected();
            case FOR_MOVIE -> animTargetVersionForMovie();
            case FOR_UNITY_SDK -> animTargetVersionForUnitySdk();
            case FOR_SDK -> animTargetVersionForSdk();
            case FOR_AE_PLUGIN -> animTargetVersionForAePlugin();
        };
    }

    VerifiedFieldHandle frameIndexTypeHandle(
            final dev.turboism.sdk.cubism.model.AnimationFrameIndexType frameIndexType) {
        return switch (frameIndexType) {
            case ZERO_INDEX -> frameIndexTypeZeroIndex();
            case ONE_INDEX -> frameIndexTypeOneIndex();
        };
    }

    VerifiedClassCheck resourceManagerClass() {
        return require(resourceManagerClass, "cubism.editor-model.resource-manager.class");
    }

    VerifiedClassCheck resourceGroupClass() {
        return require(resourceGroupClass, "cubism.editor-model.resource-group.class");
    }

    VerifiedClassCheck drawableFormClass() {
        return require(drawableFormClass, "cubism.editor-model.drawable-form.class");
    }

    VerifiedClassCheck deformerFormClass() {
        return require(deformerFormClass, "cubism.editor-model.deformer-form.class");
    }

    VerifiedClassCheck rotationFormClass() {
        return require(rotationFormClass, "cubism.editor-model.rotation-form.class");
    }

    VerifiedClassCheck artPathFormClass() {
        return require(artPathFormClass, "cubism.editor-model.art-path-form.class");
    }

    VerifiedClassCheck artPathPointClass() {
        return require(artPathPointClass, "cubism.editor-model.art-path-point.class");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return require(drawableFormDrawOrder, "cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return require(drawableFormSetDrawOrder, "cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return require(drawableFormOpacity, "cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return require(drawableFormSetOpacity, "cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return require(drawableFormMultiplyColor, "cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return require(drawableFormScreenColor, "cubism.editor-model.drawable-form.screen-color");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return require(deformerFormOpacity, "cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return require(deformerFormSetOpacity, "cubism.editor-model.deformer-form.set-opacity");
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return require(deformerFormMultiplyColor, "cubism.editor-model.deformer-form.multiply-color");
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return require(deformerFormScreenColor, "cubism.editor-model.deformer-form.screen-color");
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return require(rotationFormAngle, "cubism.editor-model.rotation-form.angle");
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return require(rotationFormOriginX, "cubism.editor-model.rotation-form.origin-x");
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return require(rotationFormOriginY, "cubism.editor-model.rotation-form.origin-y");
    }

    VerifiedMethodCallSite rotationFormScale() {
        return require(rotationFormScale, "cubism.editor-model.rotation-form.scale");
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return require(rotationFormReflectX, "cubism.editor-model.rotation-form.reflect-x");
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return require(rotationFormReflectY, "cubism.editor-model.rotation-form.reflect-y");
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return require(rotationFormSetAngle, "cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return require(rotationFormSetOriginX, "cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return require(rotationFormSetOriginY, "cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return require(rotationFormSetScale, "cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return require(rotationFormSetReflectX, "cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return require(rotationFormSetReflectY, "cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return require(artPathFormPositions, "cubism.editor-model.art-path-form.positions");
    }

    VerifiedMethodCallSite artPathPointId() {
        return require(artPathPointId, "cubism.editor-model.art-path-point.id");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return require(artPathPointCurvePosition, "cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return require(artPathPointWidth, "cubism.editor-model.art-path-point.width");
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return require(artPathPointOpacity, "cubism.editor-model.art-path-point.opacity");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return require(artPathPointColor, "cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return require(artPathPointCorner, "cubism.editor-model.art-path-point.corner");
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return require(artPathPointSetWidth, "cubism.editor-model.art-path-point.set-width");
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return require(artPathPointSetOpacity, "cubism.editor-model.art-path-point.set-opacity");
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return require(artPathPointSetCorner, "cubism.editor-model.art-path-point.set-corner");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return require(splineCurvePointPoint, "cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return require(splineCurvePointSetPoint, "cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite vectorX() {
        return require(vectorX, "cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return require(vectorY, "cubism.editor-model.vector.y");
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

    VerifiedClassCheck classCheck(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.resource-manager.class" -> resourceManagerClass();
            case "cubism.editor-model.resource-group.class" -> resourceGroupClass();
            case "cubism.editor-model.art-path-point.class" -> artPathPointClass();
            case "cubism.editor-model.drawable-form.class" -> drawableFormClass();
            case "cubism.editor-model.deformer-form.class" -> deformerFormClass();
            case "cubism.editor-model.rotation-form.class" -> rotationFormClass();
            case "cubism.editor-model.art-path-form.class" -> artPathFormClass();
            case "cubism.editor-model.animation-file-content.class" -> animationFileContentClass();
            case "cubism.editor-model.animation-template-data.class" -> animationTemplateDataClass();
            case "cubism.editor-model.attr.class" -> attrClass();
            case "cubism.editor-model.bezier-ctrl-point.class" -> bezierCtrlPointClass();
            case "cubism.editor-model.bezier-point.class" -> bezierPointClass();
            case "cubism.editor-model.effect-eye-blink.class" -> effectEyeBlinkClass();
            case "cubism.editor-model.effect-form-edit.class" -> effectFormEditClass();
            case "cubism.editor-model.effect-lip-sync.class" -> effectLipSyncClass();
            case "cubism.editor-model.effect-manager.class" -> effectManagerClass();
            case "cubism.editor-model.effect-scene-track.class" -> effectSceneTrackClass();
            case "cubism.editor-model.effect.class" -> effectClass();
            case "cubism.editor-model.ld-color.class" -> ldColorClass();
            case "cubism.editor-model.movie-info.class" -> movieInfoClass();
            case "cubism.editor-model.scene-instance.class" -> sceneInstanceClass();
            case "cubism.editor-model.scene-source.class" -> sceneSourceClass();
            case "cubism.editor-model.selected-attr-row-info.class" -> selectedAttrRowInfoClass();
            case "cubism.editor-model.track-group.class" -> trackGroupClass();
            case "cubism.editor-model.track-source.class" -> trackSourceClass();
            case "cubism.editor-model.vector2.class" -> vector2Class();
            case "cubism.editor-model.param-ctrl-group-effect.class" -> paramCtrlGroupEffectClass();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported timeline class check alias: " + alias,
                        null);
        };
    }

    VerifiedClassCheck paramCtrlTrackProviderClass() {
        return require(paramCtrlTrackProviderClass, "cubism.editor-model.param-ctrl-track-provider.class");
    }

    VerifiedMethodCallSite paramCtrlTrackProviderAllTracks() {
        return require(paramCtrlTrackProviderAllTracks, "cubism.editor-model.param-ctrl-track-provider.all-tracks");
    }

    VerifiedMethodCallSite paramCtrlTrackSourceGroupEffect() {
        return require(paramCtrlTrackSourceGroupEffect, "cubism.editor-model.param-ctrl-track-source.group-effect");
    }

    VerifiedClassCheck paramCtrlGroupEffectClass() {
        return require(paramCtrlGroupEffectClass, "cubism.editor-model.param-ctrl-group-effect.class");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectName() {
        return require(paramCtrlGroupEffectName, "cubism.editor-model.param-ctrl-group-effect.name");
    }

    VerifiedMethodCallSite effectId() {
        return require(effectId, "cubism.editor-model.effect.id");
    }

    VerifiedFieldHandle paramCtrlGroupEffectBlendAttrIdPrefix() {
        return require(
                paramCtrlGroupEffectBlendAttrIdPrefix,
                "cubism.editor-model.param-ctrl-group-effect.blend-attr-id-prefix");
    }

    VerifiedMethodCallSite paramCtrlTrackSourceGroupSet() {
        return require(paramCtrlTrackSourceGroupSet, "cubism.editor-model.param-ctrl-track-source.group-set");
    }

    VerifiedClassCheck paramCtrlGroupSetClass() {
        return require(paramCtrlGroupSetClass, "cubism.editor-model.param-ctrl-group-set.class");
    }

    VerifiedMethodCallSite paramCtrlGroupSetGroups() {
        return require(paramCtrlGroupSetGroups, "cubism.editor-model.param-ctrl-group-set.groups");
    }

    VerifiedMethodCallSite paramCtrlGroupHeadGuid() {
        return require(paramCtrlGroupHeadGuid, "cubism.editor-model.param-ctrl-group.head-guid");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectGroupList() {
        return require(paramCtrlGroupEffectGroupList, "cubism.editor-model.param-ctrl-group-effect.group-list");
    }

    VerifiedClassCheck mvParamCtrlGroupClass() {
        return require(mvParamCtrlGroupClass, "cubism.editor-model.mv-param-ctrl-group.class");
    }

    VerifiedFieldHandle mvParamCtrlGroupHeadGuid() {
        return require(mvParamCtrlGroupHeadGuid, "cubism.editor-model.mv-param-ctrl-group.head-guid");
    }

    VerifiedFieldHandle mvParamCtrlGroupExpanded() {
        return require(mvParamCtrlGroupExpanded, "cubism.editor-model.mv-param-ctrl-group.expanded");
    }

    VerifiedMethodCallSite paramCtrlGroupMarkers() {
        return require(paramCtrlGroupMarkers, "cubism.editor-model.param-ctrl-group.markers");
    }

    VerifiedMethodCallSite paramCtrlMarkerGuid() {
        return require(paramCtrlMarkerGuid, "cubism.editor-model.param-ctrl-marker.guid");
    }

    VerifiedMethodCallSite paramCtrlGroupEffectFindBlendAttr() {
        return require(
                paramCtrlGroupEffectFindBlendAttr, "cubism.editor-model.param-ctrl-group-effect.find-blend-attr");
    }

    VerifiedMethodCallSite effectAttrs() {
        return require(effectAttrs, "cubism.editor-model.effect.attrs");
    }

    VerifiedMethodCallSite attrId() {
        return require(attrId, "cubism.editor-model.attr.id");
    }

    VerifiedMethodCallSite tempMotionSyncMapTempoInfoListUndo() {
        return require(
                tempMotionSyncMapTempoInfoListUndo, "cubism.editor-model.temp-motion-sync-map.tempo-info-list-undo");
    }

    VerifiedMethodCallSite tempMotionSyncMapLoadSources() {
        return require(tempMotionSyncMapLoadSources, "cubism.editor-model.temp-motion-sync-map.load-sources");
    }

    VerifiedMethodCallSite tempMotionSyncMapIsTemporary() {
        return require(tempMotionSyncMapIsTemporary, "cubism.editor-model.temp-motion-sync-map.is-temporary");
    }

    VerifiedMethodCallSite tempMotionSyncMapResetSourceListAndUpdateTargetId() {
        return require(
                tempMotionSyncMapResetSourceListAndUpdateTargetId,
                "cubism.editor-model.temp-motion-sync-map.reset-source-list-and-update-target-id");
    }

    VerifiedMethodCallSite tempMotionSyncMapRemoveAllTemporarySources() {
        return require(
                tempMotionSyncMapRemoveAllTemporarySources,
                "cubism.editor-model.temp-motion-sync-map.remove-all-temporary-sources");
    }

    VerifiedFieldHandle fadeOptionKeyHandle(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.attr.option-key-fade-in-msec" -> attrOptionKeyFadeInMsec();
            case "cubism.editor-model.attr.option-key-fade-out-msec" -> attrOptionKeyFadeOutMsec();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported fade option key alias: " + alias,
                        null);
        };
    }

    Object invoke(final String alias, final Object target) {
        return dynamic.invoke(alias, target);
    }

    Object invoke(final String alias, final Object target, final Object arg0) {
        return dynamic.invoke(alias, target, arg0);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1) {
        return dynamic.invoke(alias, target, arg0, arg1);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1, final Object arg2) {
        return dynamic.invoke(alias, target, arg0, arg1, arg2);
    }

    Object invoke(
            final String alias,
            final Object target,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3) {
        return dynamic.invoke(alias, target, arg0, arg1, arg2, arg3);
    }

    Object invoke(final String alias, final Object target, final Object... args) {
        return dynamic.invoke(alias, target, args);
    }

    Object invokeStatic(final String alias) {
        return dynamic.invokeStatic(alias);
    }

    Object invokeStatic(final String alias, final Object arg0) {
        return dynamic.invokeStatic(alias, arg0);
    }

    Object invokeStatic(final String alias, final Object arg0, final Object arg1) {
        return dynamic.invokeStatic(alias, arg0, arg1);
    }

    Object invokeStatic(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return dynamic.invokeStatic(alias, arg0, arg1, arg2);
    }

    Object invokeStatic(
            final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return dynamic.invokeStatic(alias, arg0, arg1, arg2, arg3);
    }

    Object invokeStatic(final String alias, final Object... args) {
        return dynamic.invokeStatic(alias, args);
    }

    Object readField(final String alias, final Object target) {
        return dynamic.readField(alias, target);
    }

    Object readStaticField(final String alias) {
        return dynamic.readStaticField(alias);
    }

    void writeField(final String alias, final Object target, final Object value) {
        dynamic.writeField(alias, target, value);
    }

    boolean isInstance(final String alias, final Object value) {
        return dynamic.isInstance(alias, value);
    }

    boolean isExactInstance(final String alias, final Object value) {
        return dynamic.isExactInstance(alias, value);
    }

    Object construct(final String alias) {
        return dynamic.construct(alias);
    }

    Object construct(final String alias, final Object arg0) {
        return dynamic.construct(alias, arg0);
    }

    Object construct(final String alias, final Object arg0, final Object arg1) {
        return dynamic.construct(alias, arg0, arg1);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2) {
        return dynamic.construct(alias, arg0, arg1, arg2);
    }

    Object construct(final String alias, final Object arg0, final Object arg1, final Object arg2, final Object arg3) {
        return dynamic.construct(alias, arg0, arg1, arg2, arg3);
    }

    Object construct(final String alias, final Object... args) {
        return dynamic.construct(alias, args);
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
