package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Track, attribute, keyframe, Bezier curve, effect, and form call sites for {@link EditorTimelineCallSites}.
 */
final class TimelineTrackCurveCallSites {

    final VerifiedMethodCallSite attrFSetValueCurve;
    final VerifiedMethodCallSite attrSetValueAuto;
    final VerifiedMethodCallSite mutableSequenceSetCurveType;
    final VerifiedMethodCallSite attrFValueData;
    final VerifiedClassCheck mutableSequenceClass;
    final VerifiedMethodCallSite attrKeyFrames;
    final VerifiedMethodCallSite attrValue;
    final VerifiedMethodCallSite bezierCtrlPointPos;
    final VerifiedMethodCallSite bezierCtrlPointValue;
    final VerifiedMethodCallSite bezierCtrlPointCorner;
    final VerifiedMethodCallSite animationSmoothCurveLegacyMode;
    final VerifiedMethodCallSite trackGroupChildren;
    final VerifiedMethodCallSite trackGroupAddChild;
    final VerifiedMethodCallSite trackSourceParent;
    final VerifiedMethodCallSite trackGroupRemoveChild;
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
    final VerifiedMethodCallSite trackTextSetTextLayer;
    final VerifiedMethodCallSite trackTextSetLayout;
    final VerifiedMethodCallSite trackSceneReplaceScene;
    final VerifiedMethodCallSite trackSceneResourceSceneGuid;
    final VerifiedMethodCallSite trackModelModel;
    final VerifiedClassCheck trackMoc3Class;
    final VerifiedMethodCallSite trackSourceGuid;
    final VerifiedClassCheck trackSoundClass;
    final VerifiedClassCheck trackImageClass;
    final VerifiedClassCheck trackGuideImageClass;
    final VerifiedMethodCallSite trackGuideImageGuideImageEffect;
    final VerifiedMethodCallSite trackSourceSetupVisualHandler;
    final VerifiedMethodCallSite trackGuideImageSetGuideImageEffect;
    final VerifiedMethodCallSite trackSourceEffectManager;
    final VerifiedMethodCallSite effectManagerAddEffect;
    final VerifiedMethodCallSite effectManagerEffects;
    final VerifiedMethodCallSite trackSourceSetupSoundHandler;
    final VerifiedMethodCallSite trackSourceSetGuid;
    final VerifiedMethodCallSite trackSourceSetup;
    final VerifiedMethodCallSite attrSetActive;
    final VerifiedMethodCallSite attrActive;
    final VerifiedMethodCallSite attrSetFreezeMode;
    final VerifiedMethodCallSite attrEditable;
    final VerifiedMethodCallSite trackInstanceUpdate;
    final VerifiedClassCheck trackModelInstanceClass;
    final VerifiedMethodCallSite trackInstanceSource;
    final VerifiedMethodCallSite trackModelInstanceModelInstance;
    final VerifiedMethodCallSite bezierCtrlPointSetPos;
    final VerifiedMethodCallSite bezierCtrlPointSetValue;
    final VerifiedMethodCallSite bezierCtrlPointSetCorner;
    final VerifiedMethodCallSite attrGetOptionParam;
    final VerifiedMethodCallSite attrSetOptionParam;
    final VerifiedFieldHandle attrOptionParam;
    final VerifiedMethodCallSite attrTrack;
    final VerifiedMethodCallSite attrFReadOnly;
    final VerifiedClassCheck bezierCtrlPointClass;
    final VerifiedClassCheck bezierPointClass;
    final VerifiedClassCheck effectEyeBlinkClass;
    final VerifiedClassCheck effectLipSyncClass;
    final VerifiedClassCheck effectFormEditClass;
    final VerifiedClassCheck attrClass;
    final VerifiedClassCheck trackSourceClass;
    final VerifiedClassCheck effectSceneTrackClass;
    final VerifiedClassCheck effectManagerClass;
    final VerifiedClassCheck effectClass;
    final VerifiedFieldHandle curveTypeLinear;
    final VerifiedFieldHandle curveTypeBezier;
    final VerifiedFieldHandle curveTypeSmooth;
    final VerifiedFieldHandle curveTypeStep;
    final VerifiedFieldHandle curveTypeInverseStep;
    final VerifiedFieldHandle attrOptionKeyFadeInMsec;
    final VerifiedFieldHandle attrOptionKeyFadeOutMsec;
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
    final VerifiedMethodCallSite effectId;
    final VerifiedMethodCallSite effectAttrs;
    final VerifiedMethodCallSite attrId;
    final VerifiedClassCheck effectParameterClass;
    final VerifiedMethodCallSite effectParameterGroupList;
    final VerifiedClassCheck mvParameterGroupClass;
    final VerifiedMethodCallSite mvParameterGroupId;
    final VerifiedMethodCallSite mvParameterGroupGuid;
    final VerifiedMethodCallSite mvParameterGroupShyMode;
    final VerifiedMethodCallSite mvParameterGroupSetShyMode;
    final VerifiedMethodCallSite mvParameterGroupFreezeMode;
    final VerifiedMethodCallSite mvParameterGroupSetFreezeMode;
    final VerifiedMethodCallSite mvParameterGroupExpanded;
    final VerifiedMethodCallSite mvParameterGroupSetExpanded;
    final VerifiedMethodCallSite mvParameterGroupAttrFrameStep;
    final VerifiedMethodCallSite mvParameterGroupGetOrCreateFrameStepAttr;
    final VerifiedMethodCallSite mvParameterGroupSetFrameStepAttr;
    final VerifiedMethodCallSite mvParameterGroupDeleteFrameStepAttr;
    final VerifiedClassCheck effectVisualDefaultClass;
    final VerifiedMethodCallSite effectVisualDefaultAttrFrameStep;
    final VerifiedMethodCallSite effectVisualDefaultSetAttrFrameStep;
    final VerifiedClassCheck attrIClass;
    final VerifiedConstructorCallSite undoAddOrRemoveStepFrameCreate;

    TimelineTrackCurveCallSites(final VerifiedCallSiteBundle bundle) {
        this.attrFSetValueCurve = bundle.bindOptional("cubism.editor-model.attr-f.set-value-curve");
        this.attrSetValueAuto = bundle.bindOptional("cubism.editor-model.attr.set-value-auto");
        this.mutableSequenceSetCurveType = bundle.bindOptional("cubism.editor-model.mutable-sequence.set-curve-type");
        this.attrFValueData = bundle.bindOptional("cubism.editor-model.attr-f.value-data");
        this.mutableSequenceClass = bundle.bindClassOptional("cubism.editor-model.mutable-sequence.class");
        this.attrKeyFrames = bundle.bindOptional("cubism.editor-model.attr.key-frames");
        this.attrValue = bundle.bindOptional("cubism.editor-model.attr.value");
        this.bezierCtrlPointPos = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.pos");
        this.bezierCtrlPointValue = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.value");
        this.bezierCtrlPointCorner = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.corner");
        this.animationSmoothCurveLegacyMode =
                bundle.bindOptional("cubism.editor-model.animation.smooth-curve-legacy-mode");
        this.trackGroupChildren = bundle.bindOptional("cubism.editor-model.track-group.children");
        this.trackGroupAddChild = bundle.bindOptional("cubism.editor-model.track-group.add-child");
        this.trackSourceParent = bundle.bindOptional("cubism.editor-model.track-source.parent");
        this.trackGroupRemoveChild = bundle.bindOptional("cubism.editor-model.track-group.remove-child");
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
        this.trackTextSetTextLayer = bundle.bindOptional("cubism.editor-model.track-text.set-text-layer");
        this.trackTextSetLayout = bundle.bindOptional("cubism.editor-model.track-text.set-layout");
        this.trackSceneReplaceScene = bundle.bindOptional("cubism.editor-model.track-scene.replace-scene");
        this.trackSceneResourceSceneGuid = bundle.bindOptional("cubism.editor-model.track-scene.resource-scene-guid");
        this.trackModelModel = bundle.bindOptional("cubism.editor-model.track-model.model");
        this.trackMoc3Class = bundle.bindClassOptional("cubism.editor-model.track-moc3.class");
        this.trackSourceGuid = bundle.bindOptional("cubism.editor-model.track-source.guid");
        this.trackSoundClass = bundle.bindClassOptional("cubism.editor-model.track-sound.class");
        this.trackImageClass = bundle.bindClassOptional("cubism.editor-model.track-image.class");
        this.trackGuideImageClass = bundle.bindClassOptional("cubism.editor-model.track-guide-image.class");
        this.trackGuideImageGuideImageEffect =
                bundle.bindOptional("cubism.editor-model.track-guide-image.guide-image-effect");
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
        this.trackInstanceUpdate = bundle.bindOptional("cubism.editor-model.track-instance.update");
        this.trackModelInstanceClass = bundle.bindClassOptional("cubism.editor-model.track-model-instance.class");
        this.trackInstanceSource = bundle.bindOptional("cubism.editor-model.track-instance.source");
        this.trackModelInstanceModelInstance =
                bundle.bindOptional("cubism.editor-model.track-model-instance.model-instance");
        this.bezierCtrlPointSetPos = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.set-pos");
        this.bezierCtrlPointSetValue = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.set-value");
        this.bezierCtrlPointSetCorner = bundle.bindOptional("cubism.editor-model.bezier-ctrl-point.set-corner");
        this.attrGetOptionParam = bundle.bindOptional("cubism.editor-model.attr.get-option-param");
        this.attrSetOptionParam = bundle.bindOptional("cubism.editor-model.attr.set-option-param");
        this.attrOptionParam = bundle.bindFieldOptional("cubism.editor-model.attr.option-param");
        this.attrTrack = bundle.bindOptional("cubism.editor-model.attr.track");
        this.attrFReadOnly = bundle.bindOptional("cubism.editor-model.attr-f.read-only");
        this.bezierCtrlPointClass = bundle.bindClassOptional("cubism.editor-model.bezier-ctrl-point.class");
        this.bezierPointClass = bundle.bindClassOptional("cubism.editor-model.bezier-point.class");
        this.effectEyeBlinkClass = bundle.bindClassOptional("cubism.editor-model.effect-eye-blink.class");
        this.effectLipSyncClass = bundle.bindClassOptional("cubism.editor-model.effect-lip-sync.class");
        this.effectFormEditClass = bundle.bindClassOptional("cubism.editor-model.effect-form-edit.class");
        this.attrClass = bundle.bindClassOptional("cubism.editor-model.attr.class");
        this.trackSourceClass = bundle.bindClassOptional("cubism.editor-model.track-source.class");
        this.effectSceneTrackClass = bundle.bindClassOptional("cubism.editor-model.effect-scene-track.class");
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
        this.effectId = bundle.bindOptional("cubism.editor-model.effect.id");
        this.effectAttrs = bundle.bindOptional("cubism.editor-model.effect.attrs");
        this.attrId = bundle.bindOptional("cubism.editor-model.attr.id");
        this.effectParameterClass = bundle.bindClassOptional("cubism.editor-model.effect-parameter.class");
        this.effectManagerEffects = bundle.bindOptional("cubism.editor-model.effect-manager.effects");
        this.effectParameterGroupList =
                bundle.bindOptional("cubism.editor-model.effect-parameter.parameter-group-list");
        this.mvParameterGroupClass = bundle.bindClassOptional("cubism.editor-model.mv-parameter-group.class");
        this.mvParameterGroupId = bundle.bindOptional("cubism.editor-model.mv-parameter-group.id");
        this.mvParameterGroupGuid = bundle.bindOptional("cubism.editor-model.mv-parameter-group.guid");
        this.mvParameterGroupShyMode = bundle.bindOptional("cubism.editor-model.mv-parameter-group.shy-mode");
        this.mvParameterGroupSetShyMode = bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-shy-mode");
        this.mvParameterGroupFreezeMode = bundle.bindOptional("cubism.editor-model.mv-parameter-group.freeze-mode");
        this.mvParameterGroupSetFreezeMode =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-freeze-mode");
        this.mvParameterGroupExpanded = bundle.bindOptional("cubism.editor-model.mv-parameter-group.expanded");
        this.mvParameterGroupSetExpanded = bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-expanded");
        this.mvParameterGroupAttrFrameStep =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.attr-frame-step");
        this.mvParameterGroupGetOrCreateFrameStepAttr =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.get-or-create-frame-step-attr");
        this.mvParameterGroupSetFrameStepAttr =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.set-frame-step-attr");
        this.mvParameterGroupDeleteFrameStepAttr =
                bundle.bindOptional("cubism.editor-model.mv-parameter-group.delete-frame-step-attr");
        this.effectVisualDefaultClass = bundle.bindClassOptional("cubism.editor-model.effect-visual-default.class");
        this.effectVisualDefaultAttrFrameStep =
                bundle.bindOptional("cubism.editor-model.effect-visual-default.attr-frame-step");
        this.effectVisualDefaultSetAttrFrameStep =
                bundle.bindOptional("cubism.editor-model.effect-visual-default.set-attr-frame-step");
        this.attrIClass = bundle.bindClassOptional("cubism.editor-model.attr-i.class");
        this.undoAddOrRemoveStepFrameCreate =
                bundle.bindConstructorOptional("cubism.editor-model.undo-add-or-remove-step-frame.create");
    }

    VerifiedMethodCallSite attrFSetValueCurve() {
        return EditorTimelineCallSites.require(attrFSetValueCurve, "cubism.editor-model.attr-f.set-value-curve");
    }

    VerifiedMethodCallSite attrSetValueAuto() {
        return EditorTimelineCallSites.require(attrSetValueAuto, "cubism.editor-model.attr.set-value-auto");
    }

    VerifiedMethodCallSite mutableSequenceSetCurveType() {
        return EditorTimelineCallSites.require(
                mutableSequenceSetCurveType, "cubism.editor-model.mutable-sequence.set-curve-type");
    }

    VerifiedMethodCallSite attrFValueData() {
        return EditorTimelineCallSites.require(attrFValueData, "cubism.editor-model.attr-f.value-data");
    }

    VerifiedClassCheck mutableSequenceClass() {
        return EditorTimelineCallSites.require(mutableSequenceClass, "cubism.editor-model.mutable-sequence.class");
    }

    VerifiedMethodCallSite attrKeyFrames() {
        return EditorTimelineCallSites.require(attrKeyFrames, "cubism.editor-model.attr.key-frames");
    }

    VerifiedMethodCallSite attrValue() {
        return EditorTimelineCallSites.require(attrValue, "cubism.editor-model.attr.value");
    }

    VerifiedMethodCallSite bezierCtrlPointPos() {
        return EditorTimelineCallSites.require(bezierCtrlPointPos, "cubism.editor-model.bezier-ctrl-point.pos");
    }

    VerifiedMethodCallSite bezierCtrlPointValue() {
        return EditorTimelineCallSites.require(bezierCtrlPointValue, "cubism.editor-model.bezier-ctrl-point.value");
    }

    VerifiedMethodCallSite bezierCtrlPointCorner() {
        return EditorTimelineCallSites.require(bezierCtrlPointCorner, "cubism.editor-model.bezier-ctrl-point.corner");
    }

    VerifiedMethodCallSite animationSmoothCurveLegacyMode() {
        return EditorTimelineCallSites.require(
                animationSmoothCurveLegacyMode, "cubism.editor-model.animation.smooth-curve-legacy-mode");
    }

    VerifiedMethodCallSite trackGroupChildren() {
        return EditorTimelineCallSites.require(trackGroupChildren, "cubism.editor-model.track-group.children");
    }

    VerifiedMethodCallSite trackGroupAddChild() {
        return EditorTimelineCallSites.require(trackGroupAddChild, "cubism.editor-model.track-group.add-child");
    }

    VerifiedMethodCallSite trackSourceParent() {
        return EditorTimelineCallSites.require(trackSourceParent, "cubism.editor-model.track-source.parent");
    }

    VerifiedMethodCallSite trackGroupRemoveChild() {
        return EditorTimelineCallSites.require(trackGroupRemoveChild, "cubism.editor-model.track-group.remove-child");
    }

    VerifiedMethodCallSite attrRemoveValueAuto() {
        return EditorTimelineCallSites.require(attrRemoveValueAuto, "cubism.editor-model.attr.remove-value-auto");
    }

    VerifiedMethodCallSite attrPtSetValueAuto() {
        return EditorTimelineCallSites.require(attrPtSetValueAuto, "cubism.editor-model.attr-pt.set-value-auto");
    }

    VerifiedMethodCallSite attrISetValueAuto() {
        return EditorTimelineCallSites.require(attrISetValueAuto, "cubism.editor-model.attr-i.set-value-auto");
    }

    VerifiedMethodCallSite mutableSequenceForceUpdate() {
        return EditorTimelineCallSites.require(
                mutableSequenceForceUpdate, "cubism.editor-model.mutable-sequence.force-update");
    }

    VerifiedMethodCallSite mutableSequenceCurveType() {
        return EditorTimelineCallSites.require(
                mutableSequenceCurveType, "cubism.editor-model.mutable-sequence.curve-type");
    }

    VerifiedMethodCallSite mutableSequencePoint() {
        return EditorTimelineCallSites.require(mutableSequencePoint, "cubism.editor-model.mutable-sequence.point");
    }

    VerifiedMethodCallSite bezierPointPrev() {
        return EditorTimelineCallSites.require(bezierPointPrev, "cubism.editor-model.bezier-point.prev");
    }

    VerifiedMethodCallSite bezierPointNext() {
        return EditorTimelineCallSites.require(bezierPointNext, "cubism.editor-model.bezier-point.next");
    }

    VerifiedMethodCallSite bezierPointForceFixSmoothHandle() {
        return EditorTimelineCallSites.require(
                bezierPointForceFixSmoothHandle, "cubism.editor-model.bezier-point.force-fix-smooth-handle");
    }

    VerifiedMethodCallSite bezierPointSetForceFixSmoothHandle() {
        return EditorTimelineCallSites.require(
                bezierPointSetForceFixSmoothHandle, "cubism.editor-model.bezier-point.set-force-fix-smooth-handle");
    }

    VerifiedMethodCallSite trackTextTextLayer() {
        return EditorTimelineCallSites.require(trackTextTextLayer, "cubism.editor-model.track-text.text-layer");
    }

    VerifiedMethodCallSite trackSourceSetDirty() {
        return EditorTimelineCallSites.require(trackSourceSetDirty, "cubism.editor-model.track-source.set-dirty");
    }

    VerifiedClassCheck trackModelClass() {
        return EditorTimelineCallSites.require(trackModelClass, "cubism.editor-model.track-model.class");
    }

    VerifiedMethodCallSite trackModelFormAnimationSet() {
        return EditorTimelineCallSites.require(
                trackModelFormAnimationSet, "cubism.editor-model.track-model.form-animation-set");
    }

    VerifiedMethodCallSite trackSourceSetUserData() {
        return EditorTimelineCallSites.require(
                trackSourceSetUserData, "cubism.editor-model.track-source.set-user-data");
    }

    VerifiedMethodCallSite trackSourceSetName() {
        return EditorTimelineCallSites.require(trackSourceSetName, "cubism.editor-model.track-source.set-name");
    }

    VerifiedMethodCallSite trackSourceName() {
        return EditorTimelineCallSites.require(trackSourceName, "cubism.editor-model.track-source.name");
    }

    VerifiedMethodCallSite trackSourceSetStart() {
        return EditorTimelineCallSites.require(trackSourceSetStart, "cubism.editor-model.track-source.set-start");
    }

    VerifiedMethodCallSite trackSourceStart() {
        return EditorTimelineCallSites.require(trackSourceStart, "cubism.editor-model.track-source.start");
    }

    VerifiedMethodCallSite trackSourceSetDuration() {
        return EditorTimelineCallSites.require(trackSourceSetDuration, "cubism.editor-model.track-source.set-duration");
    }

    VerifiedMethodCallSite trackSourceDuration() {
        return EditorTimelineCallSites.require(trackSourceDuration, "cubism.editor-model.track-source.duration");
    }

    VerifiedMethodCallSite trackSourceSetVisible() {
        return EditorTimelineCallSites.require(trackSourceSetVisible, "cubism.editor-model.track-source.set-visible");
    }

    VerifiedMethodCallSite trackSourceVisible() {
        return EditorTimelineCallSites.require(trackSourceVisible, "cubism.editor-model.track-source.visible");
    }

    VerifiedMethodCallSite trackSourceSetEditable() {
        return EditorTimelineCallSites.require(trackSourceSetEditable, "cubism.editor-model.track-source.set-editable");
    }

    VerifiedMethodCallSite trackSourceEditable() {
        return EditorTimelineCallSites.require(trackSourceEditable, "cubism.editor-model.track-source.editable");
    }

    VerifiedMethodCallSite trackSourceSetMute() {
        return EditorTimelineCallSites.require(trackSourceSetMute, "cubism.editor-model.track-source.set-mute");
    }

    VerifiedMethodCallSite trackSourceMute() {
        return EditorTimelineCallSites.require(trackSourceMute, "cubism.editor-model.track-source.mute");
    }

    VerifiedMethodCallSite trackSourceSetRepeat() {
        return EditorTimelineCallSites.require(trackSourceSetRepeat, "cubism.editor-model.track-source.set-repeat");
    }

    VerifiedMethodCallSite trackSourceRepeat() {
        return EditorTimelineCallSites.require(trackSourceRepeat, "cubism.editor-model.track-source.repeat");
    }

    VerifiedMethodCallSite trackSourceGuide() {
        return EditorTimelineCallSites.require(trackSourceGuide, "cubism.editor-model.track-source.guide");
    }

    VerifiedMethodCallSite trackSourceSetGuide() {
        return EditorTimelineCallSites.require(trackSourceSetGuide, "cubism.editor-model.track-source.set-guide");
    }

    VerifiedMethodCallSite trackSourceSoloSwitch() {
        return EditorTimelineCallSites.require(trackSourceSoloSwitch, "cubism.editor-model.track-source.solo-switch");
    }

    VerifiedMethodCallSite trackSourceSetSoloSwitch() {
        return EditorTimelineCallSites.require(
                trackSourceSetSoloSwitch, "cubism.editor-model.track-source.set-solo-switch");
    }

    VerifiedMethodCallSite trackSourceSoloOrVisible() {
        return EditorTimelineCallSites.require(
                trackSourceSoloOrVisible, "cubism.editor-model.track-source.solo-or-visible");
    }

    VerifiedMethodCallSite trackSourceInternalOffset() {
        return EditorTimelineCallSites.require(
                trackSourceInternalOffset, "cubism.editor-model.track-source.internal-offset");
    }

    VerifiedMethodCallSite trackSourceSetInternalOffset() {
        return EditorTimelineCallSites.require(
                trackSourceSetInternalOffset, "cubism.editor-model.track-source.set-internal-offset");
    }

    VerifiedMethodCallSite trackSourceOriginPoint() {
        return EditorTimelineCallSites.require(trackSourceOriginPoint, "cubism.editor-model.track-source.origin-point");
    }

    VerifiedMethodCallSite trackSourceSetOriginPoint() {
        return EditorTimelineCallSites.require(
                trackSourceSetOriginPoint, "cubism.editor-model.track-source.set-origin-point");
    }

    VerifiedMethodCallSite trackSourceUserData() {
        return EditorTimelineCallSites.require(trackSourceUserData, "cubism.editor-model.track-source.user-data");
    }

    VerifiedClassCheck trackGroupClass() {
        return EditorTimelineCallSites.require(trackGroupClass, "cubism.editor-model.track-group.class");
    }

    VerifiedMethodCallSite trackModelEyeBlink() {
        return EditorTimelineCallSites.require(trackModelEyeBlink, "cubism.editor-model.track-model.eye-blink");
    }

    VerifiedMethodCallSite effectActive() {
        return EditorTimelineCallSites.require(effectActive, "cubism.editor-model.effect.active");
    }

    VerifiedMethodCallSite effectEyeBlinkName() {
        return EditorTimelineCallSites.require(effectEyeBlinkName, "cubism.editor-model.effect-eye-blink.name");
    }

    VerifiedMethodCallSite effectEyeBlinkParamAttrIds() {
        return EditorTimelineCallSites.require(
                effectEyeBlinkParamAttrIds, "cubism.editor-model.effect-eye-blink.param-attr-ids");
    }

    VerifiedFieldHandle effectEyeBlinkInvert() {
        return EditorTimelineCallSites.require(effectEyeBlinkInvert, "cubism.editor-model.effect-eye-blink.invert");
    }

    VerifiedFieldHandle effectEyeBlinkRelative() {
        return EditorTimelineCallSites.require(effectEyeBlinkRelative, "cubism.editor-model.effect-eye-blink.relative");
    }

    VerifiedMethodCallSite effectSetActive() {
        return EditorTimelineCallSites.require(effectSetActive, "cubism.editor-model.effect.set-active");
    }

    VerifiedMethodCallSite effectEyeBlinkSetName() {
        return EditorTimelineCallSites.require(effectEyeBlinkSetName, "cubism.editor-model.effect-eye-blink.set-name");
    }

    VerifiedMethodCallSite effectEyeBlinkSetParamAttrIds() {
        return EditorTimelineCallSites.require(
                effectEyeBlinkSetParamAttrIds, "cubism.editor-model.effect-eye-blink.set-param-attr-ids");
    }

    VerifiedMethodCallSite trackModelLipSync() {
        return EditorTimelineCallSites.require(trackModelLipSync, "cubism.editor-model.track-model.lip-sync");
    }

    VerifiedMethodCallSite effectLipSyncName() {
        return EditorTimelineCallSites.require(effectLipSyncName, "cubism.editor-model.effect-lip-sync.name");
    }

    VerifiedMethodCallSite effectLipSyncParamAttrIds() {
        return EditorTimelineCallSites.require(
                effectLipSyncParamAttrIds, "cubism.editor-model.effect-lip-sync.param-attr-ids");
    }

    VerifiedMethodCallSite effectLipSyncInvert() {
        return EditorTimelineCallSites.require(effectLipSyncInvert, "cubism.editor-model.effect-lip-sync.invert");
    }

    VerifiedMethodCallSite effectLipSyncRelative() {
        return EditorTimelineCallSites.require(effectLipSyncRelative, "cubism.editor-model.effect-lip-sync.relative");
    }

    VerifiedFieldHandle effectLipSyncSyncTrackGuid() {
        return EditorTimelineCallSites.require(
                effectLipSyncSyncTrackGuid, "cubism.editor-model.effect-lip-sync.sync-track-guid");
    }

    VerifiedMethodCallSite effectLipSyncSetName() {
        return EditorTimelineCallSites.require(effectLipSyncSetName, "cubism.editor-model.effect-lip-sync.set-name");
    }

    VerifiedMethodCallSite effectLipSyncSetParamAttrIds() {
        return EditorTimelineCallSites.require(
                effectLipSyncSetParamAttrIds, "cubism.editor-model.effect-lip-sync.set-param-attr-ids");
    }

    VerifiedMethodCallSite effectLipSyncSetInvert() {
        return EditorTimelineCallSites.require(
                effectLipSyncSetInvert, "cubism.editor-model.effect-lip-sync.set-invert");
    }

    VerifiedMethodCallSite effectLipSyncSetRelative() {
        return EditorTimelineCallSites.require(
                effectLipSyncSetRelative, "cubism.editor-model.effect-lip-sync.set-relative");
    }

    VerifiedMethodCallSite trackModelFormEdit() {
        return EditorTimelineCallSites.require(trackModelFormEdit, "cubism.editor-model.track-model.form-edit");
    }

    VerifiedMethodCallSite effectFormEditApplyEditResult() {
        return EditorTimelineCallSites.require(
                effectFormEditApplyEditResult, "cubism.editor-model.effect-form-edit.apply-edit-result");
    }

    VerifiedMethodCallSite effectFormEditLocalFormAnimation() {
        return EditorTimelineCallSites.require(
                effectFormEditLocalFormAnimation, "cubism.editor-model.effect-form-edit.local-form-animation");
    }

    VerifiedMethodCallSite effectFormEditFlattenView() {
        return EditorTimelineCallSites.require(
                effectFormEditFlattenView, "cubism.editor-model.effect-form-edit.flatten-view");
    }

    VerifiedMethodCallSite effectFormEditSetApplyEditResult() {
        return EditorTimelineCallSites.require(
                effectFormEditSetApplyEditResult, "cubism.editor-model.effect-form-edit.set-apply-edit-result");
    }

    VerifiedMethodCallSite effectFormEditSetLocalFormAnimation() {
        return EditorTimelineCallSites.require(
                effectFormEditSetLocalFormAnimation, "cubism.editor-model.effect-form-edit.set-local-form-animation");
    }

    VerifiedMethodCallSite effectFormEditSetFlattenView() {
        return EditorTimelineCallSites.require(
                effectFormEditSetFlattenView, "cubism.editor-model.effect-form-edit.set-flatten-view");
    }

    VerifiedClassCheck trackMotionExportableClass() {
        return EditorTimelineCallSites.require(
                trackMotionExportableClass, "cubism.editor-model.track-motion-exportable.class");
    }

    VerifiedMethodCallSite trackSceneSetWorkAreaReferenced() {
        return EditorTimelineCallSites.require(
                trackSceneSetWorkAreaReferenced, "cubism.editor-model.track-scene.set-work-area-referenced");
    }

    VerifiedMethodCallSite trackSceneWorkAreaReferenced() {
        return EditorTimelineCallSites.require(
                trackSceneWorkAreaReferenced, "cubism.editor-model.track-scene.work-area-referenced");
    }

    VerifiedMethodCallSite trackSceneAddTimeRemapEffect() {
        return EditorTimelineCallSites.require(
                trackSceneAddTimeRemapEffect, "cubism.editor-model.track-scene.add-time-remap-effect");
    }

    VerifiedMethodCallSite trackSceneRemoveTimeRemapEffect() {
        return EditorTimelineCallSites.require(
                trackSceneRemoveTimeRemapEffect, "cubism.editor-model.track-scene.remove-time-remap-effect");
    }

    VerifiedMethodCallSite trackSceneTimeRemapped() {
        return EditorTimelineCallSites.require(trackSceneTimeRemapped, "cubism.editor-model.track-scene.time-remapped");
    }

    VerifiedClassCheck trackTextClass() {
        return EditorTimelineCallSites.require(trackTextClass, "cubism.editor-model.track-text.class");
    }

    VerifiedClassCheck trackSceneClass() {
        return EditorTimelineCallSites.require(trackSceneClass, "cubism.editor-model.track-scene.class");
    }

    VerifiedMethodCallSite formAnimationSetFormMap() {
        return EditorTimelineCallSites.require(
                formAnimationSetFormMap, "cubism.editor-model.form-animation-set.form-map");
    }

    VerifiedMethodCallSite formKeyFormsGuid() {
        return EditorTimelineCallSites.require(formKeyFormsGuid, "cubism.editor-model.form-key-forms.guid");
    }

    VerifiedMethodCallSite formKeyFormsName() {
        return EditorTimelineCallSites.require(formKeyFormsName, "cubism.editor-model.form-key-forms.name");
    }

    VerifiedMethodCallSite formKeyFormsKeyframes() {
        return EditorTimelineCallSites.require(formKeyFormsKeyframes, "cubism.editor-model.form-key-forms.keyframes");
    }

    VerifiedMethodCallSite formFramePos() {
        return EditorTimelineCallSites.require(formFramePos, "cubism.editor-model.form-frame.pos");
    }

    VerifiedMethodCallSite formFrameTargetForm() {
        return EditorTimelineCallSites.require(formFrameTargetForm, "cubism.editor-model.form-frame.target-form");
    }

    VerifiedMethodCallSite formFrameOriginalForm() {
        return EditorTimelineCallSites.require(formFrameOriginalForm, "cubism.editor-model.form-frame.original-form");
    }

    VerifiedMethodCallSite formKeyFormsParentDeformerGuid() {
        return EditorTimelineCallSites.require(
                formKeyFormsParentDeformerGuid, "cubism.editor-model.form-key-forms.parent-deformer-guid");
    }

    VerifiedMethodCallSite formAnimationSetIsSameTopology() {
        return EditorTimelineCallSites.require(
                formAnimationSetIsSameTopology, "cubism.editor-model.form-animation-set.is-same-topology");
    }

    VerifiedMethodCallSite formAllPointRef() {
        return EditorTimelineCallSites.require(formAllPointRef, "cubism.editor-model.form.all-point-ref");
    }

    VerifiedMethodCallSite pointRefPos() {
        return EditorTimelineCallSites.require(pointRefPos, "cubism.editor-model.point-ref.pos");
    }

    VerifiedMethodCallSite formAnimationSetPrepareUndo() {
        return EditorTimelineCallSites.require(
                formAnimationSetPrepareUndo, "cubism.editor-model.form-animation-set.prepare-undo");
    }

    VerifiedMethodCallSite formAnimationSetCreateKeyframe() {
        return EditorTimelineCallSites.require(
                formAnimationSetCreateKeyframe, "cubism.editor-model.form-animation-set.create-keyframe");
    }

    VerifiedMethodCallSite formAnimationSetUpdateTrackInstance() {
        return EditorTimelineCallSites.require(
                formAnimationSetUpdateTrackInstance, "cubism.editor-model.form-animation-set.update-track-instance");
    }

    VerifiedMethodCallSite pointRefMoveToLocal() {
        return EditorTimelineCallSites.require(pointRefMoveToLocal, "cubism.editor-model.point-ref.move-to-local");
    }

    VerifiedMethodCallSite formSetUpdated() {
        return EditorTimelineCallSites.require(formSetUpdated, "cubism.editor-model.form.set-updated");
    }

    VerifiedMethodCallSite formAnimationSetRemoveKeyframe() {
        return EditorTimelineCallSites.require(
                formAnimationSetRemoveKeyframe, "cubism.editor-model.form-animation-set.remove-keyframe");
    }

    VerifiedMethodCallSite formAnimationSetResetKeyframe() {
        return EditorTimelineCallSites.require(
                formAnimationSetResetKeyframe, "cubism.editor-model.form-animation-set.reset-keyframe");
    }

    VerifiedMethodCallSite formKeyFormsTimeRemapping() {
        return EditorTimelineCallSites.require(
                formKeyFormsTimeRemapping, "cubism.editor-model.form-key-forms.time-remapping");
    }

    VerifiedMethodCallSite formKeyFormsInterpolatedForm() {
        return EditorTimelineCallSites.require(
                formKeyFormsInterpolatedForm, "cubism.editor-model.form-key-forms.interpolated-form");
    }

    VerifiedMethodCallSite trackSourceSoundEffect() {
        return EditorTimelineCallSites.require(trackSourceSoundEffect, "cubism.editor-model.track-source.sound-effect");
    }

    VerifiedMethodCallSite trackSoundSetMovie() {
        return EditorTimelineCallSites.require(trackSoundSetMovie, "cubism.editor-model.track-sound.set-movie");
    }

    VerifiedMethodCallSite trackSoundReplaceResource() {
        return EditorTimelineCallSites.require(
                trackSoundReplaceResource, "cubism.editor-model.track-sound.replace-resource");
    }

    VerifiedMethodCallSite trackSoundResourceDuration() {
        return EditorTimelineCallSites.require(
                trackSoundResourceDuration, "cubism.editor-model.track-sound.resource-duration");
    }

    VerifiedMethodCallSite trackSourceVisualEffect() {
        return EditorTimelineCallSites.require(
                trackSourceVisualEffect, "cubism.editor-model.track-source.visual-effect");
    }

    VerifiedMethodCallSite trackImageSetImage() {
        return EditorTimelineCallSites.require(trackImageSetImage, "cubism.editor-model.track-image.set-image");
    }

    VerifiedMethodCallSite trackImageReplaceResource() {
        return EditorTimelineCallSites.require(
                trackImageReplaceResource, "cubism.editor-model.track-image.replace-resource");
    }

    VerifiedMethodCallSite trackGuideImageSetGuideImages() {
        return EditorTimelineCallSites.require(
                trackGuideImageSetGuideImages, "cubism.editor-model.track-guide-image.set-guide-images");
    }

    VerifiedMethodCallSite trackGuideImageReplaceResource() {
        return EditorTimelineCallSites.require(
                trackGuideImageReplaceResource, "cubism.editor-model.track-guide-image.replace-resource");
    }

    VerifiedMethodCallSite trackModelSetModel() {
        return EditorTimelineCallSites.require(trackModelSetModel, "cubism.editor-model.track-model.set-model");
    }

    VerifiedMethodCallSite trackMoc3SetMoc3() {
        return EditorTimelineCallSites.require(trackMoc3SetMoc3, "cubism.editor-model.track-moc3.set-moc3");
    }

    VerifiedMethodCallSite trackTextSetTextLayer() {
        return EditorTimelineCallSites.require(trackTextSetTextLayer, "cubism.editor-model.track-text.set-text-layer");
    }

    VerifiedMethodCallSite trackTextSetLayout() {
        return EditorTimelineCallSites.require(trackTextSetLayout, "cubism.editor-model.track-text.set-layout");
    }

    VerifiedMethodCallSite trackSceneReplaceScene() {
        return EditorTimelineCallSites.require(trackSceneReplaceScene, "cubism.editor-model.track-scene.replace-scene");
    }

    VerifiedMethodCallSite trackSceneResourceSceneGuid() {
        return EditorTimelineCallSites.require(
                trackSceneResourceSceneGuid, "cubism.editor-model.track-scene.resource-scene-guid");
    }

    VerifiedMethodCallSite trackModelModel() {
        return EditorTimelineCallSites.require(trackModelModel, "cubism.editor-model.track-model.model");
    }

    VerifiedClassCheck trackMoc3Class() {
        return EditorTimelineCallSites.require(trackMoc3Class, "cubism.editor-model.track-moc3.class");
    }

    VerifiedMethodCallSite trackSourceGuid() {
        return EditorTimelineCallSites.require(trackSourceGuid, "cubism.editor-model.track-source.guid");
    }

    VerifiedClassCheck trackSoundClass() {
        return EditorTimelineCallSites.require(trackSoundClass, "cubism.editor-model.track-sound.class");
    }

    VerifiedClassCheck trackImageClass() {
        return EditorTimelineCallSites.require(trackImageClass, "cubism.editor-model.track-image.class");
    }

    VerifiedClassCheck trackGuideImageClass() {
        return EditorTimelineCallSites.require(trackGuideImageClass, "cubism.editor-model.track-guide-image.class");
    }

    VerifiedMethodCallSite trackGuideImageGuideImageEffect() {
        return EditorTimelineCallSites.require(
                trackGuideImageGuideImageEffect, "cubism.editor-model.track-guide-image.guide-image-effect");
    }

    VerifiedMethodCallSite trackSourceSetupVisualHandler() {
        return EditorTimelineCallSites.require(
                trackSourceSetupVisualHandler, "cubism.editor-model.track-source.setup-visual-handler");
    }

    VerifiedMethodCallSite trackGuideImageSetGuideImageEffect() {
        return EditorTimelineCallSites.require(
                trackGuideImageSetGuideImageEffect, "cubism.editor-model.track-guide-image.set-guide-image-effect");
    }

    VerifiedMethodCallSite trackSourceEffectManager() {
        return EditorTimelineCallSites.require(
                trackSourceEffectManager, "cubism.editor-model.track-source.effect-manager");
    }

    VerifiedMethodCallSite effectManagerAddEffect() {
        return EditorTimelineCallSites.require(effectManagerAddEffect, "cubism.editor-model.effect-manager.add-effect");
    }

    VerifiedMethodCallSite trackSourceSetupSoundHandler() {
        return EditorTimelineCallSites.require(
                trackSourceSetupSoundHandler, "cubism.editor-model.track-source.setup-sound-handler");
    }

    VerifiedMethodCallSite trackSourceSetGuid() {
        return EditorTimelineCallSites.require(trackSourceSetGuid, "cubism.editor-model.track-source.set-guid");
    }

    VerifiedMethodCallSite trackSourceSetup() {
        return EditorTimelineCallSites.require(trackSourceSetup, "cubism.editor-model.track-source.setup");
    }

    VerifiedMethodCallSite attrSetActive() {
        return EditorTimelineCallSites.require(attrSetActive, "cubism.editor-model.attr.set-active");
    }

    VerifiedMethodCallSite attrActive() {
        return EditorTimelineCallSites.require(attrActive, "cubism.editor-model.attr.active");
    }

    VerifiedMethodCallSite attrSetFreezeMode() {
        return EditorTimelineCallSites.require(attrSetFreezeMode, "cubism.editor-model.attr.set-freeze-mode");
    }

    VerifiedMethodCallSite attrEditable() {
        return EditorTimelineCallSites.require(attrEditable, "cubism.editor-model.attr.editable");
    }

    VerifiedMethodCallSite trackInstanceUpdate() {
        return EditorTimelineCallSites.require(trackInstanceUpdate, "cubism.editor-model.track-instance.update");
    }

    VerifiedClassCheck trackModelInstanceClass() {
        return EditorTimelineCallSites.require(
                trackModelInstanceClass, "cubism.editor-model.track-model-instance.class");
    }

    VerifiedMethodCallSite trackInstanceSource() {
        return EditorTimelineCallSites.require(trackInstanceSource, "cubism.editor-model.track-instance.source");
    }

    VerifiedMethodCallSite trackModelInstanceModelInstance() {
        return EditorTimelineCallSites.require(
                trackModelInstanceModelInstance, "cubism.editor-model.track-model-instance.model-instance");
    }

    VerifiedMethodCallSite bezierCtrlPointSetPos() {
        return EditorTimelineCallSites.require(bezierCtrlPointSetPos, "cubism.editor-model.bezier-ctrl-point.set-pos");
    }

    VerifiedMethodCallSite bezierCtrlPointSetValue() {
        return EditorTimelineCallSites.require(
                bezierCtrlPointSetValue, "cubism.editor-model.bezier-ctrl-point.set-value");
    }

    VerifiedMethodCallSite bezierCtrlPointSetCorner() {
        return EditorTimelineCallSites.require(
                bezierCtrlPointSetCorner, "cubism.editor-model.bezier-ctrl-point.set-corner");
    }

    VerifiedMethodCallSite attrGetOptionParam() {
        return EditorTimelineCallSites.require(attrGetOptionParam, "cubism.editor-model.attr.get-option-param");
    }

    VerifiedMethodCallSite attrSetOptionParam() {
        return EditorTimelineCallSites.require(attrSetOptionParam, "cubism.editor-model.attr.set-option-param");
    }

    VerifiedFieldHandle attrOptionParam() {
        return EditorTimelineCallSites.require(attrOptionParam, "cubism.editor-model.attr.option-param");
    }

    VerifiedMethodCallSite attrTrack() {
        return EditorTimelineCallSites.require(attrTrack, "cubism.editor-model.attr.track");
    }

    VerifiedMethodCallSite attrFReadOnly() {
        return EditorTimelineCallSites.require(attrFReadOnly, "cubism.editor-model.attr-f.read-only");
    }

    VerifiedClassCheck bezierCtrlPointClass() {
        return EditorTimelineCallSites.require(bezierCtrlPointClass, "cubism.editor-model.bezier-ctrl-point.class");
    }

    VerifiedClassCheck bezierPointClass() {
        return EditorTimelineCallSites.require(bezierPointClass, "cubism.editor-model.bezier-point.class");
    }

    VerifiedClassCheck effectEyeBlinkClass() {
        return EditorTimelineCallSites.require(effectEyeBlinkClass, "cubism.editor-model.effect-eye-blink.class");
    }

    VerifiedClassCheck effectLipSyncClass() {
        return EditorTimelineCallSites.require(effectLipSyncClass, "cubism.editor-model.effect-lip-sync.class");
    }

    VerifiedClassCheck effectFormEditClass() {
        return EditorTimelineCallSites.require(effectFormEditClass, "cubism.editor-model.effect-form-edit.class");
    }

    VerifiedClassCheck attrClass() {
        return EditorTimelineCallSites.require(attrClass, "cubism.editor-model.attr.class");
    }

    VerifiedClassCheck trackSourceClass() {
        return EditorTimelineCallSites.require(trackSourceClass, "cubism.editor-model.track-source.class");
    }

    VerifiedClassCheck effectSceneTrackClass() {
        return EditorTimelineCallSites.require(effectSceneTrackClass, "cubism.editor-model.effect-scene-track.class");
    }

    VerifiedClassCheck effectManagerClass() {
        return EditorTimelineCallSites.require(effectManagerClass, "cubism.editor-model.effect-manager.class");
    }

    VerifiedClassCheck effectClass() {
        return EditorTimelineCallSites.require(effectClass, "cubism.editor-model.effect.class");
    }

    VerifiedFieldHandle curveTypeLinear() {
        return EditorTimelineCallSites.require(curveTypeLinear, "cubism.editor-model.curve-type.linear");
    }

    VerifiedFieldHandle curveTypeBezier() {
        return EditorTimelineCallSites.require(curveTypeBezier, "cubism.editor-model.curve-type.bezier");
    }

    VerifiedFieldHandle curveTypeSmooth() {
        return EditorTimelineCallSites.require(curveTypeSmooth, "cubism.editor-model.curve-type.smooth");
    }

    VerifiedFieldHandle curveTypeStep() {
        return EditorTimelineCallSites.require(curveTypeStep, "cubism.editor-model.curve-type.step");
    }

    VerifiedFieldHandle curveTypeInverseStep() {
        return EditorTimelineCallSites.require(curveTypeInverseStep, "cubism.editor-model.curve-type.inverse-step");
    }

    VerifiedFieldHandle attrOptionKeyFadeInMsec() {
        return EditorTimelineCallSites.require(
                attrOptionKeyFadeInMsec, "cubism.editor-model.attr.option-key-fade-in-msec");
    }

    VerifiedFieldHandle attrOptionKeyFadeOutMsec() {
        return EditorTimelineCallSites.require(
                attrOptionKeyFadeOutMsec, "cubism.editor-model.attr.option-key-fade-out-msec");
    }

    VerifiedClassCheck drawableFormClass() {
        return EditorTimelineCallSites.require(drawableFormClass, "cubism.editor-model.drawable-form.class");
    }

    VerifiedClassCheck deformerFormClass() {
        return EditorTimelineCallSites.require(deformerFormClass, "cubism.editor-model.deformer-form.class");
    }

    VerifiedClassCheck rotationFormClass() {
        return EditorTimelineCallSites.require(rotationFormClass, "cubism.editor-model.rotation-form.class");
    }

    VerifiedClassCheck artPathFormClass() {
        return EditorTimelineCallSites.require(artPathFormClass, "cubism.editor-model.art-path-form.class");
    }

    VerifiedClassCheck artPathPointClass() {
        return EditorTimelineCallSites.require(artPathPointClass, "cubism.editor-model.art-path-point.class");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return EditorTimelineCallSites.require(drawableFormDrawOrder, "cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return EditorTimelineCallSites.require(
                drawableFormSetDrawOrder, "cubism.editor-model.drawable-form.set-draw-order");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return EditorTimelineCallSites.require(drawableFormOpacity, "cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite drawableFormSetOpacity() {
        return EditorTimelineCallSites.require(drawableFormSetOpacity, "cubism.editor-model.drawable-form.set-opacity");
    }

    VerifiedMethodCallSite drawableFormMultiplyColor() {
        return EditorTimelineCallSites.require(
                drawableFormMultiplyColor, "cubism.editor-model.drawable-form.multiply-color");
    }

    VerifiedMethodCallSite drawableFormScreenColor() {
        return EditorTimelineCallSites.require(
                drawableFormScreenColor, "cubism.editor-model.drawable-form.screen-color");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return EditorTimelineCallSites.require(deformerFormOpacity, "cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite deformerFormSetOpacity() {
        return EditorTimelineCallSites.require(deformerFormSetOpacity, "cubism.editor-model.deformer-form.set-opacity");
    }

    VerifiedMethodCallSite deformerFormMultiplyColor() {
        return EditorTimelineCallSites.require(
                deformerFormMultiplyColor, "cubism.editor-model.deformer-form.multiply-color");
    }

    VerifiedMethodCallSite deformerFormScreenColor() {
        return EditorTimelineCallSites.require(
                deformerFormScreenColor, "cubism.editor-model.deformer-form.screen-color");
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return EditorTimelineCallSites.require(rotationFormAngle, "cubism.editor-model.rotation-form.angle");
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return EditorTimelineCallSites.require(rotationFormOriginX, "cubism.editor-model.rotation-form.origin-x");
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return EditorTimelineCallSites.require(rotationFormOriginY, "cubism.editor-model.rotation-form.origin-y");
    }

    VerifiedMethodCallSite rotationFormScale() {
        return EditorTimelineCallSites.require(rotationFormScale, "cubism.editor-model.rotation-form.scale");
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return EditorTimelineCallSites.require(rotationFormReflectX, "cubism.editor-model.rotation-form.reflect-x");
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return EditorTimelineCallSites.require(rotationFormReflectY, "cubism.editor-model.rotation-form.reflect-y");
    }

    VerifiedMethodCallSite rotationFormSetAngle() {
        return EditorTimelineCallSites.require(rotationFormSetAngle, "cubism.editor-model.rotation-form.set-angle");
    }

    VerifiedMethodCallSite rotationFormSetOriginX() {
        return EditorTimelineCallSites.require(
                rotationFormSetOriginX, "cubism.editor-model.rotation-form.set-origin-x");
    }

    VerifiedMethodCallSite rotationFormSetOriginY() {
        return EditorTimelineCallSites.require(
                rotationFormSetOriginY, "cubism.editor-model.rotation-form.set-origin-y");
    }

    VerifiedMethodCallSite rotationFormSetScale() {
        return EditorTimelineCallSites.require(rotationFormSetScale, "cubism.editor-model.rotation-form.set-scale");
    }

    VerifiedMethodCallSite rotationFormSetReflectX() {
        return EditorTimelineCallSites.require(
                rotationFormSetReflectX, "cubism.editor-model.rotation-form.set-reflect-x");
    }

    VerifiedMethodCallSite rotationFormSetReflectY() {
        return EditorTimelineCallSites.require(
                rotationFormSetReflectY, "cubism.editor-model.rotation-form.set-reflect-y");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return EditorTimelineCallSites.require(artPathFormPositions, "cubism.editor-model.art-path-form.positions");
    }

    VerifiedMethodCallSite artPathPointId() {
        return EditorTimelineCallSites.require(artPathPointId, "cubism.editor-model.art-path-point.id");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return EditorTimelineCallSites.require(
                artPathPointCurvePosition, "cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return EditorTimelineCallSites.require(artPathPointWidth, "cubism.editor-model.art-path-point.width");
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return EditorTimelineCallSites.require(artPathPointOpacity, "cubism.editor-model.art-path-point.opacity");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return EditorTimelineCallSites.require(artPathPointColor, "cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return EditorTimelineCallSites.require(artPathPointCorner, "cubism.editor-model.art-path-point.corner");
    }

    VerifiedMethodCallSite artPathPointSetWidth() {
        return EditorTimelineCallSites.require(artPathPointSetWidth, "cubism.editor-model.art-path-point.set-width");
    }

    VerifiedMethodCallSite artPathPointSetOpacity() {
        return EditorTimelineCallSites.require(
                artPathPointSetOpacity, "cubism.editor-model.art-path-point.set-opacity");
    }

    VerifiedMethodCallSite artPathPointSetCorner() {
        return EditorTimelineCallSites.require(artPathPointSetCorner, "cubism.editor-model.art-path-point.set-corner");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return EditorTimelineCallSites.require(splineCurvePointPoint, "cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite splineCurvePointSetPoint() {
        return EditorTimelineCallSites.require(
                splineCurvePointSetPoint, "cubism.editor-model.spline-curve-point.set-point");
    }

    VerifiedMethodCallSite effectId() {
        return EditorTimelineCallSites.require(effectId, "cubism.editor-model.effect.id");
    }

    VerifiedMethodCallSite effectAttrs() {
        return EditorTimelineCallSites.require(effectAttrs, "cubism.editor-model.effect.attrs");
    }

    VerifiedMethodCallSite attrId() {
        return EditorTimelineCallSites.require(attrId, "cubism.editor-model.attr.id");
    }

    VerifiedClassCheck effectParameterClass() {
        return EditorTimelineCallSites.require(effectParameterClass, "cubism.editor-model.effect-parameter.class");
    }

    VerifiedMethodCallSite effectParameterGroupList() {
        return EditorTimelineCallSites.require(
                effectParameterGroupList, "cubism.editor-model.effect-parameter.parameter-group-list");
    }

    VerifiedClassCheck mvParameterGroupClass() {
        return EditorTimelineCallSites.require(mvParameterGroupClass, "cubism.editor-model.mv-parameter-group.class");
    }

    VerifiedMethodCallSite mvParameterGroupId() {
        return EditorTimelineCallSites.require(mvParameterGroupId, "cubism.editor-model.mv-parameter-group.id");
    }

    VerifiedMethodCallSite mvParameterGroupGuid() {
        return EditorTimelineCallSites.require(mvParameterGroupGuid, "cubism.editor-model.mv-parameter-group.guid");
    }

    VerifiedMethodCallSite mvParameterGroupShyMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupShyMode, "cubism.editor-model.mv-parameter-group.shy-mode");
    }

    VerifiedMethodCallSite mvParameterGroupSetShyMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetShyMode, "cubism.editor-model.mv-parameter-group.set-shy-mode");
    }

    VerifiedMethodCallSite mvParameterGroupFreezeMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupFreezeMode, "cubism.editor-model.mv-parameter-group.freeze-mode");
    }

    VerifiedMethodCallSite mvParameterGroupSetFreezeMode() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetFreezeMode, "cubism.editor-model.mv-parameter-group.set-freeze-mode");
    }

    VerifiedMethodCallSite mvParameterGroupExpanded() {
        return EditorTimelineCallSites.require(
                mvParameterGroupExpanded, "cubism.editor-model.mv-parameter-group.expanded");
    }

    VerifiedMethodCallSite mvParameterGroupSetExpanded() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetExpanded, "cubism.editor-model.mv-parameter-group.set-expanded");
    }

    VerifiedMethodCallSite mvParameterGroupAttrFrameStep() {
        return EditorTimelineCallSites.require(
                mvParameterGroupAttrFrameStep, "cubism.editor-model.mv-parameter-group.attr-frame-step");
    }

    VerifiedMethodCallSite mvParameterGroupGetOrCreateFrameStepAttr() {
        return EditorTimelineCallSites.require(
                mvParameterGroupGetOrCreateFrameStepAttr,
                "cubism.editor-model.mv-parameter-group.get-or-create-frame-step-attr");
    }

    VerifiedMethodCallSite mvParameterGroupSetFrameStepAttr() {
        return EditorTimelineCallSites.require(
                mvParameterGroupSetFrameStepAttr, "cubism.editor-model.mv-parameter-group.set-frame-step-attr");
    }

    VerifiedMethodCallSite mvParameterGroupDeleteFrameStepAttr() {
        return EditorTimelineCallSites.require(
                mvParameterGroupDeleteFrameStepAttr, "cubism.editor-model.mv-parameter-group.delete-frame-step-attr");
    }

    VerifiedClassCheck effectVisualDefaultClass() {
        return EditorTimelineCallSites.require(
                effectVisualDefaultClass, "cubism.editor-model.effect-visual-default.class");
    }

    VerifiedMethodCallSite effectVisualDefaultAttrFrameStep() {
        return EditorTimelineCallSites.require(
                effectVisualDefaultAttrFrameStep, "cubism.editor-model.effect-visual-default.attr-frame-step");
    }

    VerifiedMethodCallSite effectVisualDefaultSetAttrFrameStep() {
        return EditorTimelineCallSites.require(
                effectVisualDefaultSetAttrFrameStep, "cubism.editor-model.effect-visual-default.set-attr-frame-step");
    }

    VerifiedClassCheck attrIClass() {
        return EditorTimelineCallSites.require(attrIClass, "cubism.editor-model.attr-i.class");
    }

    VerifiedConstructorCallSite undoAddOrRemoveStepFrameCreate() {
        return EditorTimelineCallSites.require(
                undoAddOrRemoveStepFrameCreate, "cubism.editor-model.undo-add-or-remove-step-frame.create");
    }

    VerifiedMethodCallSite effectManagerEffects() {
        return EditorTimelineCallSites.require(effectManagerEffects, "cubism.editor-model.effect-manager.effects");
    }
}
