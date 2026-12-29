package dev.turboism.adapter.cubism.command;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.HashMap;
import java.util.Map;

/** Prebound handle base table for {@link VerifiedCommandCallSites}. */
abstract class VerifiedCommandBaseCallSites implements AutoCloseable {

    protected final VerifiedCallSiteBundle bundle;
    private final Map<String, VerifiedMethodCallSite> methodsByAlias = new HashMap<>();
    private final Map<String, VerifiedFieldHandle> fieldsByAlias = new HashMap<>();
    private final Map<String, VerifiedClassCheck> classesByAlias = new HashMap<>();
    private final VerifiedMethodCallSite modelingParameterIdDynM;
    private final VerifiedMethodCallSite modelingKeyformOnGridFormGuidDynM;
    private final VerifiedMethodCallSite modelingKeyformOnGridAccessKeyDynM;
    private final VerifiedMethodCallSite modelingKeyformGridKeyformsOnGridDynM;
    private final VerifiedMethodCallSite modelingKeyformGridAccessKeyKeysDynM;
    private final VerifiedMethodCallSite modelingKeyOnParameterGuidDynM;
    private final VerifiedMethodCallSite modelingControllableGuidDynM;
    private final VerifiedMethodCallSite modelingControllableGetHandlerDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetTypeSelectedObjectDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetTypeAllObjectDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetTypeAllDrawableDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetTypeAllDeformerDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetTopRightDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetTopLeftDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetBottomRightDynM;
    private final VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetBottomLeftDynM;
    private final VerifiedMethodCallSite modelingAutoBlendSettingTargetKeyGroupDynM;
    private final VerifiedMethodCallSite modelingAutoBlendOptionGroupSetTargetTypeDynM;
    private final VerifiedMethodCallSite modelingAutoBlendEditDataTargetObjectsDynM;
    private final VerifiedMethodCallSite gridRepaintDefaultDynM;
    private final VerifiedMethodCallSite animationLipsyncSyncTrackGuidDynM;
    private final VerifiedMethodCallSite animationLipsyncAttrSoundLevelDynM;
    private final VerifiedMethodCallSite animationLipsyncAttrScaleDynM;
    private final VerifiedMethodCallSite animationLipsyncAttrEffectLevelDynM;
    private final VerifiedMethodCallSite animationLipsyncAttrBaseDynM;
    private final VerifiedMethodCallSite animationAttrOptionKeyFadeOutMsecDynM;
    private final VerifiedMethodCallSite animationAttrOptionKeyFadeInMsecDynM;
    private final VerifiedClassCheck modelingAutoBlendTargetTypeAllObjectDynC;
    private final VerifiedClassCheck modelingAutoBlendTargetTypeAllDrawableDynC;
    private final VerifiedClassCheck modelingAutoBlendTargetTypeAllDeformerDynC;
    private final VerifiedClassCheck modelingAutoBlendOptionGroupSetTargetTypeDynC;
    private final VerifiedClassCheck animationTrackGetNameDynC;
    private final VerifiedClassCheck animationTrackGetGuidDynC;
    private final VerifiedClassCheck animationSceneSourceAllTracksDynC;
    private final VerifiedClassCheck animationSceneDocSceneSourceDynC;
    private final VerifiedClassCheck animationModelTrackGetLipsyncDynC;
    private final VerifiedClassCheck animationModelTrackGetKeyParamDynC;
    private final VerifiedClassCheck animationLipsyncSyncTrackGuidDynC;
    private final VerifiedFieldHandle modelingKeyformOnGridFormGuidDynSF;
    private final VerifiedFieldHandle modelingKeyformOnGridAccessKeyDynSF;
    private final VerifiedFieldHandle modelingKeyformGridReverseOnParameterDynSF;
    private final VerifiedFieldHandle modelingKeyformGridKeyformsOnGridDynSF;
    private final VerifiedFieldHandle modelingKeyformGridContainsParameterDynSF;
    private final VerifiedFieldHandle modelingKeyformGridAccessKeyKeysDynSF;
    private final VerifiedFieldHandle modelingKeyOnParameterValueDynSF;
    private final VerifiedFieldHandle modelingKeyOnParameterGuidDynSF;
    private final VerifiedFieldHandle modelingExtendedInterpTypeSnsCurveDynSF;
    private final VerifiedFieldHandle modelingExtendedInterpTypeEllipseDynSF;
    private final VerifiedFieldHandle modelingExtendedInterpApplyDynSF;
    private final VerifiedFieldHandle modelingControllableKeyformsDynSF;
    private final VerifiedFieldHandle modelingControllableKeyformGridDynSF;
    private final VerifiedFieldHandle modelingControllableKeyformDynSF;
    private final VerifiedFieldHandle modelingControllableHandlerCreateUndoKeyformEditDynSF;
    private final VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetTopRightDynSF;
    private final VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetTopLeftDynSF;
    private final VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetBottomRightDynSF;
    private final VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetBottomLeftDynSF;
    private final VerifiedFieldHandle modelingAutoBlendSettingTargetKeyGroupDynSF;
    private final VerifiedFieldHandle modelingAutoBlendBaseTypeUseDefaultValueDynSF;
    private final VerifiedFieldHandle modelingAutoBlendBaseTypeUseCenterDynSF;
    private final VerifiedFieldHandle animationModelTrackGetKeyParamDynSF;
    private final VerifiedMethodCallSite animationAttrGetId;
    private final VerifiedMethodCallSite animationAttrGetOptionParam;
    private final VerifiedMethodCallSite animationAttrGetValue;
    private final VerifiedMethodCallSite animationAttrIsEditable;
    private final VerifiedMethodCallSite animationAttrSetOptionParam;
    private final VerifiedMethodCallSite animationAttrSetValueAuto;
    private final VerifiedMethodCallSite animationEffectGetAttr;
    private final VerifiedMethodCallSite animationEffectGetAttrList;
    private final VerifiedMethodCallSite animationGroupUndoAddEdit;
    private final VerifiedMethodCallSite animationIdValue;
    private final VerifiedMethodCallSite animationLipsyncGetEffectParameterAttrIds;
    private final VerifiedMethodCallSite animationLipsyncIsInvert;
    private final VerifiedMethodCallSite animationLipsyncIsRelative;
    private final VerifiedMethodCallSite animationLipsyncSetEffectParameterAttrIds;
    private final VerifiedMethodCallSite animationLipsyncSetInvert;
    private final VerifiedMethodCallSite animationLipsyncSetRelative;
    private final VerifiedMethodCallSite animationModelTrackGetKeyParam;
    private final VerifiedMethodCallSite animationModelTrackGetLipsync;
    private final VerifiedMethodCallSite animationMovieInfoGetFadeIn;
    private final VerifiedMethodCallSite animationMovieInfoGetFadeOut;
    private final VerifiedMethodCallSite animationMovieInfoSetFadeIn;
    private final VerifiedMethodCallSite animationMovieInfoSetFadeOut;
    private final VerifiedMethodCallSite animationSceneDocEditMode;
    private final VerifiedMethodCallSite animationSceneDocMarkDirty;
    private final VerifiedMethodCallSite animationSceneDocSceneSource;
    private final VerifiedMethodCallSite animationSceneEditModeBeginEdit;
    private final VerifiedMethodCallSite animationSceneEditModeEndEdit;
    private final VerifiedMethodCallSite animationSceneEditModeIsEditing;
    private final VerifiedMethodCallSite animationSceneSourceAllTracks;
    private final VerifiedMethodCallSite animationSceneSourceMovieInfo;
    private final VerifiedMethodCallSite animationTrackGetGuid;
    private final VerifiedMethodCallSite animationTrackGetName;
    private final VerifiedMethodCallSite animationUndoFactoryCreate;
    private final VerifiedMethodCallSite animationSceneDocAnimationContent;
    private final VerifiedMethodCallSite animationContentSceneDocs;
    private final VerifiedMethodCallSite animationSceneSourceSceneName;
    private final VerifiedMethodCallSite animationSceneSourceGuid;
    private final VerifiedMethodCallSite animationSceneSourceTimelineInfo;
    private final VerifiedMethodCallSite animationSceneSourceGetTrackSource;
    private final VerifiedMethodCallSite animationSceneEditModeSelector;
    private final VerifiedMethodCallSite animationTrackSelectorSelectedGuids;
    private final VerifiedMethodCallSite animationLive2dModelTrackModelSourceFile;
    private final VerifiedMethodCallSite animationTimelineInfoActiveTrack;
    private final VerifiedMethodCallSite animationTimelineInfoSelectedAttrs;
    private final VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeIn;
    private final VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeOut;
    private final VerifiedMethodCallSite canvasBeginEdit;
    private final VerifiedMethodCallSite canvasCanvas;
    private final VerifiedMethodCallSite canvasCompletePack;
    private final VerifiedMethodCallSite canvasCurrentViewContext;
    private final VerifiedMethodCallSite canvasDocSize;
    private final VerifiedMethodCallSite canvasEditMode;
    private final VerifiedMethodCallSite canvasEditModeMain;
    private final VerifiedMethodCallSite canvasGroupAdd;
    private final VerifiedMethodCallSite canvasGroupUndo;
    private final VerifiedMethodCallSite canvasHandler;
    private final VerifiedMethodCallSite canvasIsEditing;
    private final VerifiedMethodCallSite canvasMarkDirty;
    private final VerifiedMethodCallSite canvasModel;
    private final VerifiedMethodCallSite canvasModelSource;
    private final VerifiedMethodCallSite canvasModelingDoc;
    private final VerifiedMethodCallSite canvasNotifySize;
    private final VerifiedMethodCallSite canvasPixelHeight;
    private final VerifiedMethodCallSite canvasPixelWidth;
    private final VerifiedMethodCallSite canvasScaleWithAnchor;
    private final VerifiedMethodCallSite canvasSceneDoc;
    private final VerifiedMethodCallSite canvasSetPixelHeight;
    private final VerifiedMethodCallSite canvasSetPixelWidth;
    private final VerifiedMethodCallSite canvasSizeHeight;
    private final VerifiedMethodCallSite canvasSizeWidth;
    private final VerifiedMethodCallSite canvasUndo;
    private final VerifiedMethodCallSite canvasUndoManager;
    private final VerifiedMethodCallSite canvasUndoPos;
    private final VerifiedMethodCallSite configRead;
    private final VerifiedMethodCallSite configWrite;
    private final VerifiedMethodCallSite fileAnimationCurrentScene;
    private final VerifiedMethodCallSite fileAnimationFile;
    private final VerifiedMethodCallSite fileAnimationName;
    private final VerifiedMethodCallSite fileAnimationResourceManager;
    private final VerifiedMethodCallSite fileAnimationSaveAnimation;
    private final VerifiedMethodCallSite fileMediaAttrVolumeDoubleValue;
    private final VerifiedMethodCallSite fileMediaAttrVolumeKeyFrames;
    private final VerifiedMethodCallSite fileMediaFrameTimeSet;
    private final VerifiedMethodCallSite fileMediaImageUnpremultiplyApply;
    private final VerifiedMethodCallSite fileMediaLinkedTrackResourceRef;
    private final VerifiedMethodCallSite fileMediaRenderCtxDispose;
    private final VerifiedMethodCallSite fileMediaRenderCtxRenderFrame;
    private final VerifiedMethodCallSite fileMediaResourceRefSrcFile;
    private final VerifiedMethodCallSite fileMediaSceneHeight;
    private final VerifiedMethodCallSite fileMediaSceneWidth;
    private final VerifiedMethodCallSite fileMediaSoundEffectAttrVolume;
    private final VerifiedMethodCallSite fileMediaSoundTrackEntryEffectiveStartFrame;
    private final VerifiedMethodCallSite fileMediaSoundTrackEntryParentSceneTrack;
    private final VerifiedMethodCallSite fileMediaSoundTrackEntryTrack;
    private final VerifiedMethodCallSite fileMediaSoundTrackDefaultVolume;
    private final VerifiedMethodCallSite fileMediaSoundTrackStartFrame;
    private final VerifiedMethodCallSite fileMediaTrackDuration;
    private final VerifiedMethodCallSite fileMediaTrackInternalOffset;
    private final VerifiedMethodCallSite fileMediaTrackIsRepeat;
    private final VerifiedMethodCallSite fileMediaTrackIsSoundTrack;
    private final VerifiedMethodCallSite fileMediaTrackMute;
    private final VerifiedMethodCallSite fileMediaTrackSoloOrVisible;
    private final VerifiedMethodCallSite fileMediaTrackSoundEffect;
    private final VerifiedMethodCallSite fileMediaTrackStart;
    private final VerifiedMethodCallSite fileMediaTrackVisibleInHierarchy;
    private final VerifiedMethodCallSite fileMediaWritableImageBufferedImage;
    private final VerifiedMethodCallSite fileMediaWritableImageWriteImage;
    private final VerifiedMethodCallSite fileModelAllObjects;
    private final VerifiedMethodCallSite fileModelAllParameters;
    private final VerifiedMethodCallSite fileModelAllParts;
    private final VerifiedMethodCallSite fileModelUpdateParamInstance;
    private final VerifiedMethodCallSite fileMotionExportJson;
    private final VerifiedMethodCallSite fileMotionImportJson;
    private final VerifiedMethodCallSite fileMotionImportResultDuration;
    private final VerifiedMethodCallSite fileMotionResultJson;
    private final VerifiedMethodCallSite fileMovieInfoDuration;
    private final VerifiedMethodCallSite fileMovieInfoFps;
    private final VerifiedMethodCallSite fileObjectGetId;
    private final VerifiedMethodCallSite fileObjectGetName;
    private final VerifiedMethodCallSite fileObjectSetName;
    private final VerifiedMethodCallSite fileOpenModel;
    private final VerifiedMethodCallSite fileParamGetDefault;
    private final VerifiedMethodCallSite fileParamGetDescription;
    private final VerifiedMethodCallSite fileParamGetId;
    private final VerifiedMethodCallSite fileParamGetMax;
    private final VerifiedMethodCallSite fileParamGetMin;
    private final VerifiedMethodCallSite fileParamGetName;
    private final VerifiedMethodCallSite fileParamIsRepeat;
    private final VerifiedMethodCallSite fileParamSetDefault;
    private final VerifiedMethodCallSite fileParamSetDescription;
    private final VerifiedMethodCallSite fileParamSetMax;
    private final VerifiedMethodCallSite fileParamSetMin;
    private final VerifiedMethodCallSite fileParamSetName;
    private final VerifiedMethodCallSite fileParamSetRepeat;
    private final VerifiedMethodCallSite filePartPackageAppCurrentEditMode;
    private final VerifiedMethodCallSite filePartPackageAppResetTextureInput;
    private final VerifiedMethodCallSite filePartPackageArchiveFormatTagMainXml;
    private final VerifiedMethodCallSite filePartPackageArchiveReaderClose;
    private final VerifiedMethodCallSite filePartPackageArchiveReaderFirstByTag;
    private final VerifiedMethodCallSite filePartPackageCompanionExport;
    private final VerifiedMethodCallSite filePartPackageCompanionImport;
    private final VerifiedMethodCallSite filePartPackageDataBrushes;
    private final VerifiedMethodCallSite filePartPackageDataCopyObjects;
    private final VerifiedMethodCallSite filePartPackageDataModelImages;
    private final VerifiedMethodCallSite filePartPackageDataParamsCopied;
    private final VerifiedMethodCallSite filePartPackageDataParamsDeformers;
    private final VerifiedMethodCallSite filePartPackageDataRawImages;
    private final VerifiedMethodCallSite filePartPackageDataTargetDeformers;
    private final VerifiedMethodCallSite filePartPackageDataTextureAtlases;
    private final VerifiedMethodCallSite filePartPackageEditModeSelector;
    private final VerifiedMethodCallSite filePartPackageFileExtension;
    private final VerifiedMethodCallSite filePartPackageFormatVersion;
    private final VerifiedMethodCallSite filePartPackagePartAllDescendants;
    private final VerifiedMethodCallSite filePartPackageSelectorAdd;
    private final VerifiedMethodCallSite filePartPackageSelectorClear;
    private final VerifiedMethodCallSite filePartPackageSelectorSelectedObjects;
    private final VerifiedMethodCallSite filePartPackageSerializeDefVersionKey;
    private final VerifiedMethodCallSite filePartPackageSerializerReadFile;
    private final VerifiedMethodCallSite filePartPackageSerializerWriteFile;
    private final VerifiedMethodCallSite filePhysicsExportJson;
    private final VerifiedMethodCallSite filePhysicsSettingsSet;
    private final VerifiedMethodCallSite filePhysicsVerifiedSet;
    private final VerifiedMethodCallSite fileResourceDataRef;
    private final VerifiedMethodCallSite fileResourceGroupAdd;
    private final VerifiedMethodCallSite fileResourceManagerGetResourceFor;

    VerifiedCommandBaseCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.modelingParameterIdDynM = bundle.bindOptional("cubism.editor-command.modeling.parameter.id");
        this.modelingKeyformOnGridFormGuidDynM =
                bundle.bindOptional("cubism.editor-command.modeling.keyform-on-grid.form-guid");
        this.modelingKeyformOnGridAccessKeyDynM =
                bundle.bindOptional("cubism.editor-command.modeling.keyform-on-grid.access-key");
        this.modelingKeyformGridKeyformsOnGridDynM =
                bundle.bindOptional("cubism.editor-command.modeling.keyform-grid.keyforms-on-grid");
        this.modelingKeyformGridAccessKeyKeysDynM =
                bundle.bindOptional("cubism.editor-command.modeling.keyform-grid-access-key.keys");
        this.modelingKeyOnParameterGuidDynM =
                bundle.bindOptional("cubism.editor-command.modeling.key-on-parameter.guid");
        this.modelingControllableGuidDynM = bundle.bindOptional("cubism.editor-command.modeling.controllable.guid");
        this.modelingControllableGetHandlerDynM =
                bundle.bindOptional("cubism.editor-command.modeling.controllable.get-handler");
        this.modelingAutoBlendTargetTypeSelectedObjectDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-type.selected-object");
        this.modelingAutoBlendTargetTypeAllObjectDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-type.all-object");
        this.modelingAutoBlendTargetTypeAllDrawableDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
        this.modelingAutoBlendTargetTypeAllDeformerDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
        this.modelingAutoBlendTargetKeyGroupSetTopRightDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right");
        this.modelingAutoBlendTargetKeyGroupSetTopLeftDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left");
        this.modelingAutoBlendTargetKeyGroupSetBottomRightDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right");
        this.modelingAutoBlendTargetKeyGroupSetBottomLeftDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left");
        this.modelingAutoBlendSettingTargetKeyGroupDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.setting.target-key-group");
        this.modelingAutoBlendOptionGroupSetTargetTypeDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
        this.modelingAutoBlendEditDataTargetObjectsDynM =
                bundle.bindOptional("cubism.editor-command.modeling.auto-blend.edit-data.target-objects");
        this.gridRepaintDefaultDynM = bundle.bindOptional("cubism.editor-command.grid.repaint-default");
        this.animationLipsyncSyncTrackGuidDynM =
                bundle.bindOptional("cubism.editor-command.animation.lipsync.sync-track-guid");
        this.animationLipsyncAttrSoundLevelDynM =
                bundle.bindOptional("cubism.editor-command.animation.lipsync.attr-sound-level");
        this.animationLipsyncAttrScaleDynM = bundle.bindOptional("cubism.editor-command.animation.lipsync.attr-scale");
        this.animationLipsyncAttrEffectLevelDynM =
                bundle.bindOptional("cubism.editor-command.animation.lipsync.attr-effect-level");
        this.animationLipsyncAttrBaseDynM = bundle.bindOptional("cubism.editor-command.animation.lipsync.attr-base");
        this.animationAttrOptionKeyFadeOutMsecDynM =
                bundle.bindOptional("cubism.editor-command.animation.attr.option-key-fade-out-msec");
        this.animationAttrOptionKeyFadeInMsecDynM =
                bundle.bindOptional("cubism.editor-command.animation.attr.option-key-fade-in-msec");
        this.modelingAutoBlendTargetTypeAllObjectDynC =
                bundle.bindClassOptional("cubism.editor-command.modeling.auto-blend.target-type.all-object");
        this.modelingAutoBlendTargetTypeAllDrawableDynC =
                bundle.bindClassOptional("cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
        this.modelingAutoBlendTargetTypeAllDeformerDynC =
                bundle.bindClassOptional("cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
        this.modelingAutoBlendOptionGroupSetTargetTypeDynC =
                bundle.bindClassOptional("cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
        this.animationTrackGetNameDynC = bundle.bindClassOptional("cubism.editor-command.animation.track.get-name");
        this.animationTrackGetGuidDynC = bundle.bindClassOptional("cubism.editor-command.animation.track.get-guid");
        this.animationSceneSourceAllTracksDynC =
                bundle.bindClassOptional("cubism.editor-command.animation.scene-source.all-tracks");
        this.animationSceneDocSceneSourceDynC =
                bundle.bindClassOptional("cubism.editor-command.animation.scene-doc.scene-source");
        this.animationModelTrackGetLipsyncDynC =
                bundle.bindClassOptional("cubism.editor-command.animation.model-track.get-lipsync");
        this.animationModelTrackGetKeyParamDynC =
                bundle.bindClassOptional("cubism.editor-command.animation.model-track.get-key-param");
        this.animationLipsyncSyncTrackGuidDynC =
                bundle.bindClassOptional("cubism.editor-command.animation.lipsync.sync-track-guid");
        this.modelingKeyformOnGridFormGuidDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.keyform-on-grid.form-guid");
        this.modelingKeyformOnGridAccessKeyDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.keyform-on-grid.access-key");
        this.modelingKeyformGridReverseOnParameterDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.keyform-grid.reverse-on-parameter");
        this.modelingKeyformGridKeyformsOnGridDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.keyform-grid.keyforms-on-grid");
        this.modelingKeyformGridContainsParameterDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.keyform-grid.contains-parameter");
        this.modelingKeyformGridAccessKeyKeysDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.keyform-grid-access-key.keys");
        this.modelingKeyOnParameterValueDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.key-on-parameter.value");
        this.modelingKeyOnParameterGuidDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.key-on-parameter.guid");
        this.modelingExtendedInterpTypeSnsCurveDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.extended-interp.type.sns-curve");
        this.modelingExtendedInterpTypeEllipseDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.extended-interp.type.ellipse");
        this.modelingExtendedInterpApplyDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.extended-interp.apply");
        this.modelingControllableKeyformsDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.controllable.keyforms");
        this.modelingControllableKeyformGridDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.controllable.keyform-grid");
        this.modelingControllableKeyformDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.controllable.keyform");
        this.modelingControllableHandlerCreateUndoKeyformEditDynSF = bundle.bindStaticFieldOptional(
                "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit");
        this.modelingAutoBlendTargetKeyGroupSetTopRightDynSF = bundle.bindStaticFieldOptional(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right");
        this.modelingAutoBlendTargetKeyGroupSetTopLeftDynSF = bundle.bindStaticFieldOptional(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left");
        this.modelingAutoBlendTargetKeyGroupSetBottomRightDynSF = bundle.bindStaticFieldOptional(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right");
        this.modelingAutoBlendTargetKeyGroupSetBottomLeftDynSF = bundle.bindStaticFieldOptional(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left");
        this.modelingAutoBlendSettingTargetKeyGroupDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.auto-blend.setting.target-key-group");
        this.modelingAutoBlendBaseTypeUseDefaultValueDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.auto-blend.base-type.use-default-value");
        this.modelingAutoBlendBaseTypeUseCenterDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.modeling.auto-blend.base-type.use-center");
        this.animationModelTrackGetKeyParamDynSF =
                bundle.bindStaticFieldOptional("cubism.editor-command.animation.model-track.get-key-param");
        this.animationAttrGetId = bundle.bindOptional("cubism.editor-command.animation.attr.get-id");
        this.animationAttrGetOptionParam = bundle.bindOptional("cubism.editor-command.animation.attr.get-option-param");
        this.animationAttrGetValue = bundle.bindOptional("cubism.editor-command.animation.attr.get-value");
        this.animationAttrIsEditable = bundle.bindOptional("cubism.editor-command.animation.attr.is-editable");
        this.animationAttrSetOptionParam = bundle.bindOptional("cubism.editor-command.animation.attr.set-option-param");
        this.animationAttrSetValueAuto = bundle.bindOptional("cubism.editor-command.animation.attr.set-value-auto");
        this.animationEffectGetAttr = bundle.bindOptional("cubism.editor-command.animation.effect.get-attr");
        this.animationEffectGetAttrList = bundle.bindOptional("cubism.editor-command.animation.effect.get-attr-list");
        this.animationGroupUndoAddEdit = bundle.bindOptional("cubism.editor-command.animation.group-undo.add-edit");
        this.animationIdValue = bundle.bindOptional("cubism.editor-command.animation.id.value");
        this.animationLipsyncGetEffectParameterAttrIds =
                bundle.bindOptional("cubism.editor-command.animation.lipsync.get-effect-parameter-attr-ids");
        this.animationLipsyncIsInvert = bundle.bindOptional("cubism.editor-command.animation.lipsync.is-invert");
        this.animationLipsyncIsRelative = bundle.bindOptional("cubism.editor-command.animation.lipsync.is-relative");
        this.animationLipsyncSetEffectParameterAttrIds =
                bundle.bindOptional("cubism.editor-command.animation.lipsync.set-effect-parameter-attr-ids");
        this.animationLipsyncSetInvert = bundle.bindOptional("cubism.editor-command.animation.lipsync.set-invert");
        this.animationLipsyncSetRelative = bundle.bindOptional("cubism.editor-command.animation.lipsync.set-relative");
        this.animationModelTrackGetKeyParam =
                bundle.bindOptional("cubism.editor-command.animation.model-track.get-key-param");
        this.animationModelTrackGetLipsync =
                bundle.bindOptional("cubism.editor-command.animation.model-track.get-lipsync");
        this.animationMovieInfoGetFadeIn =
                bundle.bindOptional("cubism.editor-command.animation.movie-info.get-fade-in");
        this.animationMovieInfoGetFadeOut =
                bundle.bindOptional("cubism.editor-command.animation.movie-info.get-fade-out");
        this.animationMovieInfoSetFadeIn =
                bundle.bindOptional("cubism.editor-command.animation.movie-info.set-fade-in");
        this.animationMovieInfoSetFadeOut =
                bundle.bindOptional("cubism.editor-command.animation.movie-info.set-fade-out");
        this.animationSceneDocEditMode = bundle.bindOptional("cubism.editor-command.animation.scene-doc.edit-mode");
        this.animationSceneDocMarkDirty = bundle.bindOptional("cubism.editor-command.animation.scene-doc.mark-dirty");
        this.animationSceneDocSceneSource =
                bundle.bindOptional("cubism.editor-command.animation.scene-doc.scene-source");
        this.animationSceneEditModeBeginEdit =
                bundle.bindOptional("cubism.editor-command.animation.scene-edit-mode.begin-edit");
        this.animationSceneEditModeEndEdit =
                bundle.bindOptional("cubism.editor-command.animation.scene-edit-mode.end-edit");
        this.animationSceneEditModeIsEditing =
                bundle.bindOptional("cubism.editor-command.animation.scene-edit-mode.is-editing");
        this.animationSceneSourceAllTracks =
                bundle.bindOptional("cubism.editor-command.animation.scene-source.all-tracks");
        this.animationSceneSourceMovieInfo =
                bundle.bindOptional("cubism.editor-command.animation.scene-source.movie-info");
        this.animationTrackGetGuid = bundle.bindOptional("cubism.editor-command.animation.track.get-guid");
        this.animationTrackGetName = bundle.bindOptional("cubism.editor-command.animation.track.get-name");
        this.animationUndoFactoryCreate = bundle.bindOptional("cubism.editor-command.animation.undo-factory.create");
        this.animationSceneDocAnimationContent =
                bundle.bindOptional("cubism.editor-command.animation.scene-doc.animation-content");
        this.animationContentSceneDocs =
                bundle.bindOptional("cubism.editor-command.animation.animation-content.scene-docs");
        this.animationSceneSourceSceneName =
                bundle.bindOptional("cubism.editor-command.animation.scene-source.scene-name");
        this.animationSceneSourceGuid = bundle.bindOptional("cubism.editor-command.animation.scene-source.guid");
        this.animationSceneSourceTimelineInfo =
                bundle.bindOptional("cubism.editor-command.animation.scene-source.timeline-info");
        this.animationSceneSourceGetTrackSource =
                bundle.bindOptional("cubism.editor-command.animation.scene-source.get-track-source");
        this.animationSceneEditModeSelector =
                bundle.bindOptional("cubism.editor-command.animation.scene-edit-mode.selector");
        this.animationTrackSelectorSelectedGuids =
                bundle.bindOptional("cubism.editor-command.animation.track-selector.selected-guids");
        this.animationLive2dModelTrackModelSourceFile =
                bundle.bindOptional("cubism.editor-command.animation.live2d-model-track.model-source-file");
        this.animationTimelineInfoActiveTrack =
                bundle.bindOptional("cubism.editor-command.animation.timeline-info.active-track");
        this.animationTimelineInfoSelectedAttrs =
                bundle.bindOptional("cubism.editor-command.animation.timeline-info.selected-attrs");
        this.animationEffectCompanionKeyAttrFadeIn =
                bundle.bindOptional("cubism.editor-command.animation.effect.companion.key-attr-fade-in");
        this.animationEffectCompanionKeyAttrFadeOut =
                bundle.bindOptional("cubism.editor-command.animation.effect.companion.key-attr-fade-out");
        this.canvasBeginEdit = bundle.bindOptional("cubism.editor-command.canvas.begin-edit");
        this.canvasCanvas = bundle.bindOptional("cubism.editor-command.canvas.canvas");
        this.canvasCompletePack = bundle.bindOptional("cubism.editor-command.canvas.complete-pack");
        this.canvasCurrentViewContext = bundle.bindOptional("cubism.editor-command.canvas.current-view-context");
        this.canvasDocSize = bundle.bindOptional("cubism.editor-command.canvas.doc-size");
        this.canvasEditMode = bundle.bindOptional("cubism.editor-command.canvas.edit-mode");
        this.canvasEditModeMain = bundle.bindOptional("cubism.editor-command.canvas.edit-mode-main");
        this.canvasGroupAdd = bundle.bindOptional("cubism.editor-command.canvas.group-add");
        this.canvasGroupUndo = bundle.bindOptional("cubism.editor-command.canvas.group-undo");
        this.canvasHandler = bundle.bindOptional("cubism.editor-command.canvas.handler");
        this.canvasIsEditing = bundle.bindOptional("cubism.editor-command.canvas.is-editing");
        this.canvasMarkDirty = bundle.bindOptional("cubism.editor-command.canvas.mark-dirty");
        this.canvasModel = bundle.bindOptional("cubism.editor-command.canvas.model");
        this.canvasModelSource = bundle.bindOptional("cubism.editor-command.canvas.model-source");
        this.canvasModelingDoc = bundle.bindOptional("cubism.editor-command.canvas.modeling-doc");
        this.canvasNotifySize = bundle.bindOptional("cubism.editor-command.canvas.notify-size");
        this.canvasPixelHeight = bundle.bindOptional("cubism.editor-command.canvas.pixel-height");
        this.canvasPixelWidth = bundle.bindOptional("cubism.editor-command.canvas.pixel-width");
        this.canvasScaleWithAnchor = bundle.bindOptional("cubism.editor-command.canvas.scale-with-anchor");
        this.canvasSceneDoc = bundle.bindOptional("cubism.editor-command.canvas.scene-doc");
        this.canvasSetPixelHeight = bundle.bindOptional("cubism.editor-command.canvas.set-pixel-height");
        this.canvasSetPixelWidth = bundle.bindOptional("cubism.editor-command.canvas.set-pixel-width");
        this.canvasSizeHeight = bundle.bindOptional("cubism.editor-command.canvas.size-height");
        this.canvasSizeWidth = bundle.bindOptional("cubism.editor-command.canvas.size-width");
        this.canvasUndo = bundle.bindOptional("cubism.editor-command.canvas.undo");
        this.canvasUndoManager = bundle.bindOptional("cubism.editor-command.canvas.undo-manager");
        this.canvasUndoPos = bundle.bindOptional("cubism.editor-command.canvas.undo-pos");
        this.configRead = bundle.bindOptional("cubism.editor-command.config.read");
        this.configWrite = bundle.bindOptional("cubism.editor-command.config.write");
        this.fileAnimationCurrentScene = bundle.bindOptional("cubism.editor-command.file.animation.current-scene");
        this.fileAnimationFile = bundle.bindOptional("cubism.editor-command.file.animation.file");
        this.fileAnimationName = bundle.bindOptional("cubism.editor-command.file.animation.name");
        this.fileAnimationResourceManager =
                bundle.bindOptional("cubism.editor-command.file.animation.resource-manager");
        this.fileAnimationSaveAnimation = bundle.bindOptional("cubism.editor-command.file.animation.save-animation");
        this.fileMediaAttrVolumeDoubleValue =
                bundle.bindOptional("cubism.editor-command.file.media.attr-volume.double-value");
        this.fileMediaAttrVolumeKeyFrames =
                bundle.bindOptional("cubism.editor-command.file.media.attr-volume.key-frames");
        this.fileMediaFrameTimeSet = bundle.bindOptional("cubism.editor-command.file.media.frame-time-set");
        this.fileMediaImageUnpremultiplyApply =
                bundle.bindOptional("cubism.editor-command.file.media.image-unpremultiply.apply");
        this.fileMediaLinkedTrackResourceRef =
                bundle.bindOptional("cubism.editor-command.file.media.linked-track.resource-ref");
        this.fileMediaRenderCtxDispose = bundle.bindOptional("cubism.editor-command.file.media.render-ctx-dispose");
        this.fileMediaRenderCtxRenderFrame =
                bundle.bindOptional("cubism.editor-command.file.media.render-ctx-render-frame");
        this.fileMediaResourceRefSrcFile =
                bundle.bindOptional("cubism.editor-command.file.media.resource-ref.src-file");
        this.fileMediaSceneHeight = bundle.bindOptional("cubism.editor-command.file.media.scene-height");
        this.fileMediaSceneWidth = bundle.bindOptional("cubism.editor-command.file.media.scene-width");
        this.fileMediaSoundEffectAttrVolume =
                bundle.bindOptional("cubism.editor-command.file.media.sound-effect.attr-volume");
        this.fileMediaSoundTrackEntryEffectiveStartFrame =
                bundle.bindOptional("cubism.editor-command.file.media.sound-track-entry.effective-start-frame");
        this.fileMediaSoundTrackEntryParentSceneTrack =
                bundle.bindOptional("cubism.editor-command.file.media.sound-track-entry.parent-scene-track");
        this.fileMediaSoundTrackEntryTrack =
                bundle.bindOptional("cubism.editor-command.file.media.sound-track-entry.track");
        this.fileMediaSoundTrackDefaultVolume =
                bundle.bindOptional("cubism.editor-command.file.media.sound-track.default-volume");
        this.fileMediaSoundTrackStartFrame =
                bundle.bindOptional("cubism.editor-command.file.media.sound-track.start-frame");
        this.fileMediaTrackDuration = bundle.bindOptional("cubism.editor-command.file.media.track.duration");
        this.fileMediaTrackInternalOffset =
                bundle.bindOptional("cubism.editor-command.file.media.track.internal-offset");
        this.fileMediaTrackIsRepeat = bundle.bindOptional("cubism.editor-command.file.media.track.is-repeat");
        this.fileMediaTrackIsSoundTrack = bundle.bindOptional("cubism.editor-command.file.media.track.is-sound-track");
        this.fileMediaTrackMute = bundle.bindOptional("cubism.editor-command.file.media.track.mute");
        this.fileMediaTrackSoloOrVisible =
                bundle.bindOptional("cubism.editor-command.file.media.track.solo-or-visible");
        this.fileMediaTrackSoundEffect = bundle.bindOptional("cubism.editor-command.file.media.track.sound-effect");
        this.fileMediaTrackStart = bundle.bindOptional("cubism.editor-command.file.media.track.start");
        this.fileMediaTrackVisibleInHierarchy =
                bundle.bindOptional("cubism.editor-command.file.media.track.visible-in-hierarchy");
        this.fileMediaWritableImageBufferedImage =
                bundle.bindOptional("cubism.editor-command.file.media.writable-image.buffered-image");
        this.fileMediaWritableImageWriteImage =
                bundle.bindOptional("cubism.editor-command.file.media.writable-image.write-image");
        this.fileModelAllObjects = bundle.bindOptional("cubism.editor-command.file.model.all-objects");
        this.fileModelAllParameters = bundle.bindOptional("cubism.editor-command.file.model.all-parameters");
        this.fileModelAllParts = bundle.bindOptional("cubism.editor-command.file.model.all-parts");
        this.fileModelUpdateParamInstance =
                bundle.bindOptional("cubism.editor-command.file.model.update-param-instance");
        this.fileMotionExportJson = bundle.bindOptional("cubism.editor-command.file.motion.export-json");
        this.fileMotionImportJson = bundle.bindOptional("cubism.editor-command.file.motion.import-json");
        this.fileMotionImportResultDuration =
                bundle.bindOptional("cubism.editor-command.file.motion.import-result-duration");
        this.fileMotionResultJson = bundle.bindOptional("cubism.editor-command.file.motion.result-json");
        this.fileMovieInfoDuration = bundle.bindOptional("cubism.editor-command.file.movie-info.duration");
        this.fileMovieInfoFps = bundle.bindOptional("cubism.editor-command.file.movie-info.fps");
        this.fileObjectGetId = bundle.bindOptional("cubism.editor-command.file.object.get-id");
        this.fileObjectGetName = bundle.bindOptional("cubism.editor-command.file.object.get-name");
        this.fileObjectSetName = bundle.bindOptional("cubism.editor-command.file.object.set-name");
        this.fileOpenModel = bundle.bindOptional("cubism.editor-command.file.open-model");
        this.fileParamGetDefault = bundle.bindOptional("cubism.editor-command.file.param.get-default");
        this.fileParamGetDescription = bundle.bindOptional("cubism.editor-command.file.param.get-description");
        this.fileParamGetId = bundle.bindOptional("cubism.editor-command.file.param.get-id");
        this.fileParamGetMax = bundle.bindOptional("cubism.editor-command.file.param.get-max");
        this.fileParamGetMin = bundle.bindOptional("cubism.editor-command.file.param.get-min");
        this.fileParamGetName = bundle.bindOptional("cubism.editor-command.file.param.get-name");
        this.fileParamIsRepeat = bundle.bindOptional("cubism.editor-command.file.param.is-repeat");
        this.fileParamSetDefault = bundle.bindOptional("cubism.editor-command.file.param.set-default");
        this.fileParamSetDescription = bundle.bindOptional("cubism.editor-command.file.param.set-description");
        this.fileParamSetMax = bundle.bindOptional("cubism.editor-command.file.param.set-max");
        this.fileParamSetMin = bundle.bindOptional("cubism.editor-command.file.param.set-min");
        this.fileParamSetName = bundle.bindOptional("cubism.editor-command.file.param.set-name");
        this.fileParamSetRepeat = bundle.bindOptional("cubism.editor-command.file.param.set-repeat");
        this.filePartPackageAppCurrentEditMode =
                bundle.bindOptional("cubism.editor-command.file.part-package.app-current-edit-mode");
        this.filePartPackageAppResetTextureInput =
                bundle.bindOptional("cubism.editor-command.file.part-package.app-reset-texture-input");
        this.filePartPackageArchiveFormatTagMainXml =
                bundle.bindOptional("cubism.editor-command.file.part-package.archive-format-tag-main-xml");
        this.filePartPackageArchiveReaderClose =
                bundle.bindOptional("cubism.editor-command.file.part-package.archive-reader-close");
        this.filePartPackageArchiveReaderFirstByTag =
                bundle.bindOptional("cubism.editor-command.file.part-package.archive-reader-first-by-tag");
        this.filePartPackageCompanionExport =
                bundle.bindOptional("cubism.editor-command.file.part-package.companion-export");
        this.filePartPackageCompanionImport =
                bundle.bindOptional("cubism.editor-command.file.part-package.companion-import");
        this.filePartPackageDataBrushes = bundle.bindOptional("cubism.editor-command.file.part-package.data-brushes");
        this.filePartPackageDataCopyObjects =
                bundle.bindOptional("cubism.editor-command.file.part-package.data-copy-objects");
        this.filePartPackageDataModelImages =
                bundle.bindOptional("cubism.editor-command.file.part-package.data-model-images");
        this.filePartPackageDataParamsCopied =
                bundle.bindOptional("cubism.editor-command.file.part-package.data-params-copied");
        this.filePartPackageDataParamsDeformers =
                bundle.bindOptional("cubism.editor-command.file.part-package.data-params-deformers");
        this.filePartPackageDataRawImages =
                bundle.bindOptional("cubism.editor-command.file.part-package.data-raw-images");
        this.filePartPackageDataTargetDeformers =
                bundle.bindOptional("cubism.editor-command.file.part-package.data-target-deformers");
        this.filePartPackageDataTextureAtlases =
                bundle.bindOptional("cubism.editor-command.file.part-package.data-texture-atlases");
        this.filePartPackageEditModeSelector =
                bundle.bindOptional("cubism.editor-command.file.part-package.edit-mode-selector");
        this.filePartPackageFileExtension =
                bundle.bindOptional("cubism.editor-command.file.part-package.file-extension");
        this.filePartPackageFormatVersion =
                bundle.bindOptional("cubism.editor-command.file.part-package.format-version");
        this.filePartPackagePartAllDescendants =
                bundle.bindOptional("cubism.editor-command.file.part-package.part-all-descendants");
        this.filePartPackageSelectorAdd = bundle.bindOptional("cubism.editor-command.file.part-package.selector-add");
        this.filePartPackageSelectorClear =
                bundle.bindOptional("cubism.editor-command.file.part-package.selector-clear");
        this.filePartPackageSelectorSelectedObjects =
                bundle.bindOptional("cubism.editor-command.file.part-package.selector-selected-objects");
        this.filePartPackageSerializeDefVersionKey =
                bundle.bindOptional("cubism.editor-command.file.part-package.serialize-def-version-key");
        this.filePartPackageSerializerReadFile =
                bundle.bindOptional("cubism.editor-command.file.part-package.serializer-read-file");
        this.filePartPackageSerializerWriteFile =
                bundle.bindOptional("cubism.editor-command.file.part-package.serializer-write-file");
        this.filePhysicsExportJson = bundle.bindOptional("cubism.editor-command.file.physics.export-json");
        this.filePhysicsSettingsSet = bundle.bindOptional("cubism.editor-command.file.physics.settings-set");
        this.filePhysicsVerifiedSet = bundle.bindOptional("cubism.editor-command.file.physics.verified-set");
        this.fileResourceDataRef = bundle.bindOptional("cubism.editor-command.file.resource-data.ref");
        this.fileResourceGroupAdd = bundle.bindOptional("cubism.editor-command.file.resource-group.add");
        this.fileResourceManagerGetResourceFor =
                bundle.bindOptional("cubism.editor-command.file.resource-manager.get-resource-for");
        registerMethod("cubism.editor-command.modeling.parameter.id", modelingParameterIdDynM);
        registerMethod("cubism.editor-command.modeling.keyform-on-grid.form-guid", modelingKeyformOnGridFormGuidDynM);
        registerMethod("cubism.editor-command.modeling.keyform-on-grid.access-key", modelingKeyformOnGridAccessKeyDynM);
        registerMethod(
                "cubism.editor-command.modeling.keyform-grid.keyforms-on-grid", modelingKeyformGridKeyformsOnGridDynM);
        registerMethod(
                "cubism.editor-command.modeling.keyform-grid-access-key.keys", modelingKeyformGridAccessKeyKeysDynM);
        registerMethod("cubism.editor-command.modeling.key-on-parameter.guid", modelingKeyOnParameterGuidDynM);
        registerMethod("cubism.editor-command.modeling.controllable.guid", modelingControllableGuidDynM);
        registerMethod("cubism.editor-command.modeling.controllable.get-handler", modelingControllableGetHandlerDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-type.selected-object",
                modelingAutoBlendTargetTypeSelectedObjectDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-type.all-object",
                modelingAutoBlendTargetTypeAllObjectDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-type.all-drawable",
                modelingAutoBlendTargetTypeAllDrawableDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-type.all-deformer",
                modelingAutoBlendTargetTypeAllDeformerDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right",
                modelingAutoBlendTargetKeyGroupSetTopRightDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left",
                modelingAutoBlendTargetKeyGroupSetTopLeftDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right",
                modelingAutoBlendTargetKeyGroupSetBottomRightDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left",
                modelingAutoBlendTargetKeyGroupSetBottomLeftDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.setting.target-key-group",
                modelingAutoBlendSettingTargetKeyGroupDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type",
                modelingAutoBlendOptionGroupSetTargetTypeDynM);
        registerMethod(
                "cubism.editor-command.modeling.auto-blend.edit-data.target-objects",
                modelingAutoBlendEditDataTargetObjectsDynM);
        registerMethod("cubism.editor-command.grid.repaint-default", gridRepaintDefaultDynM);
        registerMethod("cubism.editor-command.animation.lipsync.sync-track-guid", animationLipsyncSyncTrackGuidDynM);
        registerMethod("cubism.editor-command.animation.lipsync.attr-sound-level", animationLipsyncAttrSoundLevelDynM);
        registerMethod("cubism.editor-command.animation.lipsync.attr-scale", animationLipsyncAttrScaleDynM);
        registerMethod(
                "cubism.editor-command.animation.lipsync.attr-effect-level", animationLipsyncAttrEffectLevelDynM);
        registerMethod("cubism.editor-command.animation.lipsync.attr-base", animationLipsyncAttrBaseDynM);
        registerMethod(
                "cubism.editor-command.animation.attr.option-key-fade-out-msec", animationAttrOptionKeyFadeOutMsecDynM);
        registerMethod(
                "cubism.editor-command.animation.attr.option-key-fade-in-msec", animationAttrOptionKeyFadeInMsecDynM);
        registerMethod("cubism.editor-command.animation.attr.get-id", animationAttrGetId);
        registerMethod("cubism.editor-command.animation.attr.get-option-param", animationAttrGetOptionParam);
        registerMethod("cubism.editor-command.animation.attr.get-value", animationAttrGetValue);
        registerMethod("cubism.editor-command.animation.attr.is-editable", animationAttrIsEditable);
        registerMethod("cubism.editor-command.animation.attr.set-option-param", animationAttrSetOptionParam);
        registerMethod("cubism.editor-command.animation.attr.set-value-auto", animationAttrSetValueAuto);
        registerMethod("cubism.editor-command.animation.effect.get-attr", animationEffectGetAttr);
        registerMethod("cubism.editor-command.animation.effect.get-attr-list", animationEffectGetAttrList);
        registerMethod("cubism.editor-command.animation.group-undo.add-edit", animationGroupUndoAddEdit);
        registerMethod("cubism.editor-command.animation.id.value", animationIdValue);
        registerMethod(
                "cubism.editor-command.animation.lipsync.get-effect-parameter-attr-ids",
                animationLipsyncGetEffectParameterAttrIds);
        registerMethod("cubism.editor-command.animation.lipsync.is-invert", animationLipsyncIsInvert);
        registerMethod("cubism.editor-command.animation.lipsync.is-relative", animationLipsyncIsRelative);
        registerMethod(
                "cubism.editor-command.animation.lipsync.set-effect-parameter-attr-ids",
                animationLipsyncSetEffectParameterAttrIds);
        registerMethod("cubism.editor-command.animation.lipsync.set-invert", animationLipsyncSetInvert);
        registerMethod("cubism.editor-command.animation.lipsync.set-relative", animationLipsyncSetRelative);
        registerMethod("cubism.editor-command.animation.model-track.get-key-param", animationModelTrackGetKeyParam);
        registerMethod("cubism.editor-command.animation.model-track.get-lipsync", animationModelTrackGetLipsync);
        registerMethod("cubism.editor-command.animation.movie-info.get-fade-in", animationMovieInfoGetFadeIn);
        registerMethod("cubism.editor-command.animation.movie-info.get-fade-out", animationMovieInfoGetFadeOut);
        registerMethod("cubism.editor-command.animation.movie-info.set-fade-in", animationMovieInfoSetFadeIn);
        registerMethod("cubism.editor-command.animation.movie-info.set-fade-out", animationMovieInfoSetFadeOut);
        registerMethod("cubism.editor-command.animation.scene-doc.edit-mode", animationSceneDocEditMode);
        registerMethod("cubism.editor-command.animation.scene-doc.mark-dirty", animationSceneDocMarkDirty);
        registerMethod("cubism.editor-command.animation.scene-doc.scene-source", animationSceneDocSceneSource);
        registerMethod("cubism.editor-command.animation.scene-edit-mode.begin-edit", animationSceneEditModeBeginEdit);
        registerMethod("cubism.editor-command.animation.scene-edit-mode.end-edit", animationSceneEditModeEndEdit);
        registerMethod("cubism.editor-command.animation.scene-edit-mode.is-editing", animationSceneEditModeIsEditing);
        registerMethod("cubism.editor-command.animation.scene-source.all-tracks", animationSceneSourceAllTracks);
        registerMethod("cubism.editor-command.animation.scene-source.movie-info", animationSceneSourceMovieInfo);
        registerMethod("cubism.editor-command.animation.track.get-guid", animationTrackGetGuid);
        registerMethod("cubism.editor-command.animation.track.get-name", animationTrackGetName);
        registerMethod("cubism.editor-command.animation.undo-factory.create", animationUndoFactoryCreate);
        registerMethod(
                "cubism.editor-command.animation.scene-doc.animation-content", animationSceneDocAnimationContent);
        registerMethod("cubism.editor-command.animation.animation-content.scene-docs", animationContentSceneDocs);
        registerMethod("cubism.editor-command.animation.scene-source.scene-name", animationSceneSourceSceneName);
        registerMethod("cubism.editor-command.animation.scene-source.guid", animationSceneSourceGuid);
        registerMethod("cubism.editor-command.animation.scene-source.timeline-info", animationSceneSourceTimelineInfo);
        registerMethod(
                "cubism.editor-command.animation.scene-source.get-track-source", animationSceneSourceGetTrackSource);
        registerMethod("cubism.editor-command.animation.scene-edit-mode.selector", animationSceneEditModeSelector);
        registerMethod(
                "cubism.editor-command.animation.track-selector.selected-guids", animationTrackSelectorSelectedGuids);
        registerMethod(
                "cubism.editor-command.animation.live2d-model-track.model-source-file",
                animationLive2dModelTrackModelSourceFile);
        registerMethod("cubism.editor-command.animation.timeline-info.active-track", animationTimelineInfoActiveTrack);
        registerMethod(
                "cubism.editor-command.animation.timeline-info.selected-attrs", animationTimelineInfoSelectedAttrs);
        registerMethod(
                "cubism.editor-command.animation.effect.companion.key-attr-fade-in",
                animationEffectCompanionKeyAttrFadeIn);
        registerMethod(
                "cubism.editor-command.animation.effect.companion.key-attr-fade-out",
                animationEffectCompanionKeyAttrFadeOut);
        registerMethod("cubism.editor-command.canvas.begin-edit", canvasBeginEdit);
        registerMethod("cubism.editor-command.canvas.canvas", canvasCanvas);
        registerMethod("cubism.editor-command.canvas.complete-pack", canvasCompletePack);
        registerMethod("cubism.editor-command.canvas.current-view-context", canvasCurrentViewContext);
        registerMethod("cubism.editor-command.canvas.doc-size", canvasDocSize);
        registerMethod("cubism.editor-command.canvas.edit-mode", canvasEditMode);
        registerMethod("cubism.editor-command.canvas.edit-mode-main", canvasEditModeMain);
        registerMethod("cubism.editor-command.canvas.group-add", canvasGroupAdd);
        registerMethod("cubism.editor-command.canvas.group-undo", canvasGroupUndo);
        registerMethod("cubism.editor-command.canvas.handler", canvasHandler);
        registerMethod("cubism.editor-command.canvas.is-editing", canvasIsEditing);
        registerMethod("cubism.editor-command.canvas.mark-dirty", canvasMarkDirty);
        registerMethod("cubism.editor-command.canvas.model", canvasModel);
        registerMethod("cubism.editor-command.canvas.model-source", canvasModelSource);
        registerMethod("cubism.editor-command.canvas.modeling-doc", canvasModelingDoc);
        registerMethod("cubism.editor-command.canvas.notify-size", canvasNotifySize);
        registerMethod("cubism.editor-command.canvas.pixel-height", canvasPixelHeight);
        registerMethod("cubism.editor-command.canvas.pixel-width", canvasPixelWidth);
        registerMethod("cubism.editor-command.canvas.scale-with-anchor", canvasScaleWithAnchor);
        registerMethod("cubism.editor-command.canvas.scene-doc", canvasSceneDoc);
        registerMethod("cubism.editor-command.canvas.set-pixel-height", canvasSetPixelHeight);
        registerMethod("cubism.editor-command.canvas.set-pixel-width", canvasSetPixelWidth);
        registerMethod("cubism.editor-command.canvas.size-height", canvasSizeHeight);
        registerMethod("cubism.editor-command.canvas.size-width", canvasSizeWidth);
        registerMethod("cubism.editor-command.canvas.undo", canvasUndo);
        registerMethod("cubism.editor-command.canvas.undo-manager", canvasUndoManager);
        registerMethod("cubism.editor-command.canvas.undo-pos", canvasUndoPos);
        registerMethod("cubism.editor-command.config.read", configRead);
        registerMethod("cubism.editor-command.config.write", configWrite);
        registerMethod("cubism.editor-command.file.animation.current-scene", fileAnimationCurrentScene);
        registerMethod("cubism.editor-command.file.animation.file", fileAnimationFile);
        registerMethod("cubism.editor-command.file.animation.name", fileAnimationName);
        registerMethod("cubism.editor-command.file.animation.resource-manager", fileAnimationResourceManager);
        registerMethod("cubism.editor-command.file.animation.save-animation", fileAnimationSaveAnimation);
        registerMethod("cubism.editor-command.file.media.attr-volume.double-value", fileMediaAttrVolumeDoubleValue);
        registerMethod("cubism.editor-command.file.media.attr-volume.key-frames", fileMediaAttrVolumeKeyFrames);
        registerMethod("cubism.editor-command.file.media.frame-time-set", fileMediaFrameTimeSet);
        registerMethod("cubism.editor-command.file.media.image-unpremultiply.apply", fileMediaImageUnpremultiplyApply);
        registerMethod("cubism.editor-command.file.media.linked-track.resource-ref", fileMediaLinkedTrackResourceRef);
        registerMethod("cubism.editor-command.file.media.render-ctx-dispose", fileMediaRenderCtxDispose);
        registerMethod("cubism.editor-command.file.media.render-ctx-render-frame", fileMediaRenderCtxRenderFrame);
        registerMethod("cubism.editor-command.file.media.resource-ref.src-file", fileMediaResourceRefSrcFile);
        registerMethod("cubism.editor-command.file.media.scene-height", fileMediaSceneHeight);
        registerMethod("cubism.editor-command.file.media.scene-width", fileMediaSceneWidth);
        registerMethod("cubism.editor-command.file.media.sound-effect.attr-volume", fileMediaSoundEffectAttrVolume);
        registerMethod(
                "cubism.editor-command.file.media.sound-track-entry.effective-start-frame",
                fileMediaSoundTrackEntryEffectiveStartFrame);
        registerMethod(
                "cubism.editor-command.file.media.sound-track-entry.parent-scene-track",
                fileMediaSoundTrackEntryParentSceneTrack);
        registerMethod("cubism.editor-command.file.media.sound-track-entry.track", fileMediaSoundTrackEntryTrack);
        registerMethod("cubism.editor-command.file.media.sound-track.default-volume", fileMediaSoundTrackDefaultVolume);
        registerMethod("cubism.editor-command.file.media.sound-track.start-frame", fileMediaSoundTrackStartFrame);
        registerMethod("cubism.editor-command.file.media.track.duration", fileMediaTrackDuration);
        registerMethod("cubism.editor-command.file.media.track.internal-offset", fileMediaTrackInternalOffset);
        registerMethod("cubism.editor-command.file.media.track.is-repeat", fileMediaTrackIsRepeat);
        registerMethod("cubism.editor-command.file.media.track.is-sound-track", fileMediaTrackIsSoundTrack);
        registerMethod("cubism.editor-command.file.media.track.mute", fileMediaTrackMute);
        registerMethod("cubism.editor-command.file.media.track.solo-or-visible", fileMediaTrackSoloOrVisible);
        registerMethod("cubism.editor-command.file.media.track.sound-effect", fileMediaTrackSoundEffect);
        registerMethod("cubism.editor-command.file.media.track.start", fileMediaTrackStart);
        registerMethod("cubism.editor-command.file.media.track.visible-in-hierarchy", fileMediaTrackVisibleInHierarchy);
        registerMethod(
                "cubism.editor-command.file.media.writable-image.buffered-image", fileMediaWritableImageBufferedImage);
        registerMethod("cubism.editor-command.file.media.writable-image.write-image", fileMediaWritableImageWriteImage);
        registerMethod("cubism.editor-command.file.model.all-objects", fileModelAllObjects);
        registerMethod("cubism.editor-command.file.model.all-parameters", fileModelAllParameters);
        registerMethod("cubism.editor-command.file.model.all-parts", fileModelAllParts);
        registerMethod("cubism.editor-command.file.model.update-param-instance", fileModelUpdateParamInstance);
        registerMethod("cubism.editor-command.file.motion.export-json", fileMotionExportJson);
        registerMethod("cubism.editor-command.file.motion.import-json", fileMotionImportJson);
        registerMethod("cubism.editor-command.file.motion.import-result-duration", fileMotionImportResultDuration);
        registerMethod("cubism.editor-command.file.motion.result-json", fileMotionResultJson);
        registerMethod("cubism.editor-command.file.movie-info.duration", fileMovieInfoDuration);
        registerMethod("cubism.editor-command.file.movie-info.fps", fileMovieInfoFps);
        registerMethod("cubism.editor-command.file.object.get-id", fileObjectGetId);
        registerMethod("cubism.editor-command.file.object.get-name", fileObjectGetName);
        registerMethod("cubism.editor-command.file.object.set-name", fileObjectSetName);
        registerMethod("cubism.editor-command.file.open-model", fileOpenModel);
        registerMethod("cubism.editor-command.file.param.get-default", fileParamGetDefault);
        registerMethod("cubism.editor-command.file.param.get-description", fileParamGetDescription);
        registerMethod("cubism.editor-command.file.param.get-id", fileParamGetId);
        registerMethod("cubism.editor-command.file.param.get-max", fileParamGetMax);
        registerMethod("cubism.editor-command.file.param.get-min", fileParamGetMin);
        registerMethod("cubism.editor-command.file.param.get-name", fileParamGetName);
        registerMethod("cubism.editor-command.file.param.is-repeat", fileParamIsRepeat);
        registerMethod("cubism.editor-command.file.param.set-default", fileParamSetDefault);
        registerMethod("cubism.editor-command.file.param.set-description", fileParamSetDescription);
        registerMethod("cubism.editor-command.file.param.set-max", fileParamSetMax);
        registerMethod("cubism.editor-command.file.param.set-min", fileParamSetMin);
        registerMethod("cubism.editor-command.file.param.set-name", fileParamSetName);
        registerMethod("cubism.editor-command.file.param.set-repeat", fileParamSetRepeat);
        registerMethod(
                "cubism.editor-command.file.part-package.app-current-edit-mode", filePartPackageAppCurrentEditMode);
        registerMethod(
                "cubism.editor-command.file.part-package.app-reset-texture-input", filePartPackageAppResetTextureInput);
        registerMethod(
                "cubism.editor-command.file.part-package.archive-format-tag-main-xml",
                filePartPackageArchiveFormatTagMainXml);
        registerMethod(
                "cubism.editor-command.file.part-package.archive-reader-close", filePartPackageArchiveReaderClose);
        registerMethod(
                "cubism.editor-command.file.part-package.archive-reader-first-by-tag",
                filePartPackageArchiveReaderFirstByTag);
        registerMethod("cubism.editor-command.file.part-package.companion-export", filePartPackageCompanionExport);
        registerMethod("cubism.editor-command.file.part-package.companion-import", filePartPackageCompanionImport);
        registerMethod("cubism.editor-command.file.part-package.data-brushes", filePartPackageDataBrushes);
        registerMethod("cubism.editor-command.file.part-package.data-copy-objects", filePartPackageDataCopyObjects);
        registerMethod("cubism.editor-command.file.part-package.data-model-images", filePartPackageDataModelImages);
        registerMethod("cubism.editor-command.file.part-package.data-params-copied", filePartPackageDataParamsCopied);
        registerMethod(
                "cubism.editor-command.file.part-package.data-params-deformers", filePartPackageDataParamsDeformers);
        registerMethod("cubism.editor-command.file.part-package.data-raw-images", filePartPackageDataRawImages);
        registerMethod(
                "cubism.editor-command.file.part-package.data-target-deformers", filePartPackageDataTargetDeformers);
        registerMethod(
                "cubism.editor-command.file.part-package.data-texture-atlases", filePartPackageDataTextureAtlases);
        registerMethod("cubism.editor-command.file.part-package.edit-mode-selector", filePartPackageEditModeSelector);
        registerMethod("cubism.editor-command.file.part-package.file-extension", filePartPackageFileExtension);
        registerMethod("cubism.editor-command.file.part-package.format-version", filePartPackageFormatVersion);
        registerMethod(
                "cubism.editor-command.file.part-package.part-all-descendants", filePartPackagePartAllDescendants);
        registerMethod("cubism.editor-command.file.part-package.selector-add", filePartPackageSelectorAdd);
        registerMethod("cubism.editor-command.file.part-package.selector-clear", filePartPackageSelectorClear);
        registerMethod(
                "cubism.editor-command.file.part-package.selector-selected-objects",
                filePartPackageSelectorSelectedObjects);
        registerMethod(
                "cubism.editor-command.file.part-package.serialize-def-version-key",
                filePartPackageSerializeDefVersionKey);
        registerMethod(
                "cubism.editor-command.file.part-package.serializer-read-file", filePartPackageSerializerReadFile);
        registerMethod(
                "cubism.editor-command.file.part-package.serializer-write-file", filePartPackageSerializerWriteFile);
        registerMethod("cubism.editor-command.file.physics.export-json", filePhysicsExportJson);
        registerMethod("cubism.editor-command.file.physics.settings-set", filePhysicsSettingsSet);
        registerMethod("cubism.editor-command.file.physics.verified-set", filePhysicsVerifiedSet);
        registerMethod("cubism.editor-command.file.resource-data.ref", fileResourceDataRef);
        registerMethod("cubism.editor-command.file.resource-group.add", fileResourceGroupAdd);
        registerMethod(
                "cubism.editor-command.file.resource-manager.get-resource-for", fileResourceManagerGetResourceFor);
        registerField("cubism.editor-command.modeling.keyform-on-grid.form-guid", modelingKeyformOnGridFormGuidDynSF);
        registerField("cubism.editor-command.modeling.keyform-on-grid.access-key", modelingKeyformOnGridAccessKeyDynSF);
        registerField(
                "cubism.editor-command.modeling.keyform-grid.reverse-on-parameter",
                modelingKeyformGridReverseOnParameterDynSF);
        registerField(
                "cubism.editor-command.modeling.keyform-grid.keyforms-on-grid", modelingKeyformGridKeyformsOnGridDynSF);
        registerField(
                "cubism.editor-command.modeling.keyform-grid.contains-parameter",
                modelingKeyformGridContainsParameterDynSF);
        registerField(
                "cubism.editor-command.modeling.keyform-grid-access-key.keys", modelingKeyformGridAccessKeyKeysDynSF);
        registerField("cubism.editor-command.modeling.key-on-parameter.value", modelingKeyOnParameterValueDynSF);
        registerField("cubism.editor-command.modeling.key-on-parameter.guid", modelingKeyOnParameterGuidDynSF);
        registerField(
                "cubism.editor-command.modeling.extended-interp.type.sns-curve",
                modelingExtendedInterpTypeSnsCurveDynSF);
        registerField(
                "cubism.editor-command.modeling.extended-interp.type.ellipse", modelingExtendedInterpTypeEllipseDynSF);
        registerField("cubism.editor-command.modeling.extended-interp.apply", modelingExtendedInterpApplyDynSF);
        registerField("cubism.editor-command.modeling.controllable.keyforms", modelingControllableKeyformsDynSF);
        registerField("cubism.editor-command.modeling.controllable.keyform-grid", modelingControllableKeyformGridDynSF);
        registerField("cubism.editor-command.modeling.controllable.keyform", modelingControllableKeyformDynSF);
        registerField(
                "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit",
                modelingControllableHandlerCreateUndoKeyformEditDynSF);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right",
                modelingAutoBlendTargetKeyGroupSetTopRightDynSF);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left",
                modelingAutoBlendTargetKeyGroupSetTopLeftDynSF);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right",
                modelingAutoBlendTargetKeyGroupSetBottomRightDynSF);
        registerField(
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left",
                modelingAutoBlendTargetKeyGroupSetBottomLeftDynSF);
        registerField(
                "cubism.editor-command.modeling.auto-blend.setting.target-key-group",
                modelingAutoBlendSettingTargetKeyGroupDynSF);
        registerField(
                "cubism.editor-command.modeling.auto-blend.base-type.use-default-value",
                modelingAutoBlendBaseTypeUseDefaultValueDynSF);
        registerField(
                "cubism.editor-command.modeling.auto-blend.base-type.use-center",
                modelingAutoBlendBaseTypeUseCenterDynSF);
        registerField("cubism.editor-command.animation.model-track.get-key-param", animationModelTrackGetKeyParamDynSF);
        registerClass(
                "cubism.editor-command.modeling.auto-blend.target-type.all-object",
                modelingAutoBlendTargetTypeAllObjectDynC);
        registerClass(
                "cubism.editor-command.modeling.auto-blend.target-type.all-drawable",
                modelingAutoBlendTargetTypeAllDrawableDynC);
        registerClass(
                "cubism.editor-command.modeling.auto-blend.target-type.all-deformer",
                modelingAutoBlendTargetTypeAllDeformerDynC);
        registerClass(
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type",
                modelingAutoBlendOptionGroupSetTargetTypeDynC);
        registerClass("cubism.editor-command.animation.track.get-name", animationTrackGetNameDynC);
        registerClass("cubism.editor-command.animation.track.get-guid", animationTrackGetGuidDynC);
        registerClass("cubism.editor-command.animation.scene-source.all-tracks", animationSceneSourceAllTracksDynC);
        registerClass("cubism.editor-command.animation.scene-doc.scene-source", animationSceneDocSceneSourceDynC);
        registerClass("cubism.editor-command.animation.model-track.get-lipsync", animationModelTrackGetLipsyncDynC);
        registerClass("cubism.editor-command.animation.model-track.get-key-param", animationModelTrackGetKeyParamDynC);
        registerClass("cubism.editor-command.animation.lipsync.sync-track-guid", animationLipsyncSyncTrackGuidDynC);
    }

    VerifiedMethodCallSite modelingParameterIdDynM() {
        return require(modelingParameterIdDynM, "cubism.editor-command.modeling.parameter.id");
    }

    VerifiedMethodCallSite modelingKeyformOnGridFormGuidDynM() {
        return require(modelingKeyformOnGridFormGuidDynM, "cubism.editor-command.modeling.keyform-on-grid.form-guid");
    }

    VerifiedMethodCallSite modelingKeyformOnGridAccessKeyDynM() {
        return require(modelingKeyformOnGridAccessKeyDynM, "cubism.editor-command.modeling.keyform-on-grid.access-key");
    }

    VerifiedMethodCallSite modelingKeyformGridKeyformsOnGridDynM() {
        return require(
                modelingKeyformGridKeyformsOnGridDynM, "cubism.editor-command.modeling.keyform-grid.keyforms-on-grid");
    }

    VerifiedMethodCallSite modelingKeyformGridAccessKeyKeysDynM() {
        return require(
                modelingKeyformGridAccessKeyKeysDynM, "cubism.editor-command.modeling.keyform-grid-access-key.keys");
    }

    VerifiedMethodCallSite modelingKeyOnParameterGuidDynM() {
        return require(modelingKeyOnParameterGuidDynM, "cubism.editor-command.modeling.key-on-parameter.guid");
    }

    VerifiedMethodCallSite modelingControllableGuidDynM() {
        return require(modelingControllableGuidDynM, "cubism.editor-command.modeling.controllable.guid");
    }

    VerifiedMethodCallSite modelingControllableGetHandlerDynM() {
        return require(modelingControllableGetHandlerDynM, "cubism.editor-command.modeling.controllable.get-handler");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeSelectedObjectDynM() {
        return require(
                modelingAutoBlendTargetTypeSelectedObjectDynM,
                "cubism.editor-command.modeling.auto-blend.target-type.selected-object");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeAllObjectDynM() {
        return require(
                modelingAutoBlendTargetTypeAllObjectDynM,
                "cubism.editor-command.modeling.auto-blend.target-type.all-object");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeAllDrawableDynM() {
        return require(
                modelingAutoBlendTargetTypeAllDrawableDynM,
                "cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeAllDeformerDynM() {
        return require(
                modelingAutoBlendTargetTypeAllDeformerDynM,
                "cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetTopRightDynM() {
        return require(
                modelingAutoBlendTargetKeyGroupSetTopRightDynM,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetTopLeftDynM() {
        return require(
                modelingAutoBlendTargetKeyGroupSetTopLeftDynM,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetBottomRightDynM() {
        return require(
                modelingAutoBlendTargetKeyGroupSetBottomRightDynM,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetBottomLeftDynM() {
        return require(
                modelingAutoBlendTargetKeyGroupSetBottomLeftDynM,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left");
    }

    VerifiedMethodCallSite modelingAutoBlendSettingTargetKeyGroupDynM() {
        return require(
                modelingAutoBlendSettingTargetKeyGroupDynM,
                "cubism.editor-command.modeling.auto-blend.setting.target-key-group");
    }

    VerifiedMethodCallSite modelingAutoBlendOptionGroupSetTargetTypeDynM() {
        return require(
                modelingAutoBlendOptionGroupSetTargetTypeDynM,
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
    }

    VerifiedMethodCallSite modelingAutoBlendEditDataTargetObjectsDynM() {
        return require(
                modelingAutoBlendEditDataTargetObjectsDynM,
                "cubism.editor-command.modeling.auto-blend.edit-data.target-objects");
    }

    VerifiedMethodCallSite gridRepaintDefaultDynM() {
        return require(gridRepaintDefaultDynM, "cubism.editor-command.grid.repaint-default");
    }

    VerifiedMethodCallSite animationLipsyncSyncTrackGuidDynM() {
        return require(animationLipsyncSyncTrackGuidDynM, "cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedMethodCallSite animationLipsyncAttrSoundLevelDynM() {
        return require(animationLipsyncAttrSoundLevelDynM, "cubism.editor-command.animation.lipsync.attr-sound-level");
    }

    VerifiedMethodCallSite animationLipsyncAttrScaleDynM() {
        return require(animationLipsyncAttrScaleDynM, "cubism.editor-command.animation.lipsync.attr-scale");
    }

    VerifiedMethodCallSite animationLipsyncAttrEffectLevelDynM() {
        return require(
                animationLipsyncAttrEffectLevelDynM, "cubism.editor-command.animation.lipsync.attr-effect-level");
    }

    VerifiedMethodCallSite animationLipsyncAttrBaseDynM() {
        return require(animationLipsyncAttrBaseDynM, "cubism.editor-command.animation.lipsync.attr-base");
    }

    VerifiedMethodCallSite animationAttrOptionKeyFadeOutMsecDynM() {
        return require(
                animationAttrOptionKeyFadeOutMsecDynM, "cubism.editor-command.animation.attr.option-key-fade-out-msec");
    }

    VerifiedMethodCallSite animationAttrOptionKeyFadeInMsecDynM() {
        return require(
                animationAttrOptionKeyFadeInMsecDynM, "cubism.editor-command.animation.attr.option-key-fade-in-msec");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeAllObjectDynC() {
        return require(
                modelingAutoBlendTargetTypeAllObjectDynC,
                "cubism.editor-command.modeling.auto-blend.target-type.all-object");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeAllDrawableDynC() {
        return require(
                modelingAutoBlendTargetTypeAllDrawableDynC,
                "cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeAllDeformerDynC() {
        return require(
                modelingAutoBlendTargetTypeAllDeformerDynC,
                "cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
    }

    VerifiedClassCheck modelingAutoBlendOptionGroupSetTargetTypeDynC() {
        return require(
                modelingAutoBlendOptionGroupSetTargetTypeDynC,
                "cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
    }

    VerifiedClassCheck animationTrackGetNameDynC() {
        return require(animationTrackGetNameDynC, "cubism.editor-command.animation.track.get-name");
    }

    VerifiedClassCheck animationTrackGetGuidDynC() {
        return require(animationTrackGetGuidDynC, "cubism.editor-command.animation.track.get-guid");
    }

    VerifiedClassCheck animationSceneSourceAllTracksDynC() {
        return require(animationSceneSourceAllTracksDynC, "cubism.editor-command.animation.scene-source.all-tracks");
    }

    VerifiedClassCheck animationSceneDocSceneSourceDynC() {
        return require(animationSceneDocSceneSourceDynC, "cubism.editor-command.animation.scene-doc.scene-source");
    }

    VerifiedClassCheck animationModelTrackGetLipsyncDynC() {
        return require(animationModelTrackGetLipsyncDynC, "cubism.editor-command.animation.model-track.get-lipsync");
    }

    VerifiedClassCheck animationModelTrackGetKeyParamDynC() {
        return require(animationModelTrackGetKeyParamDynC, "cubism.editor-command.animation.model-track.get-key-param");
    }

    VerifiedClassCheck animationLipsyncSyncTrackGuidDynC() {
        return require(animationLipsyncSyncTrackGuidDynC, "cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedFieldHandle modelingKeyformOnGridFormGuidDynSF() {
        return require(modelingKeyformOnGridFormGuidDynSF, "cubism.editor-command.modeling.keyform-on-grid.form-guid");
    }

    VerifiedFieldHandle modelingKeyformOnGridAccessKeyDynSF() {
        return require(
                modelingKeyformOnGridAccessKeyDynSF, "cubism.editor-command.modeling.keyform-on-grid.access-key");
    }

    VerifiedFieldHandle modelingKeyformGridReverseOnParameterDynSF() {
        return require(
                modelingKeyformGridReverseOnParameterDynSF,
                "cubism.editor-command.modeling.keyform-grid.reverse-on-parameter");
    }

    VerifiedFieldHandle modelingKeyformGridKeyformsOnGridDynSF() {
        return require(
                modelingKeyformGridKeyformsOnGridDynSF, "cubism.editor-command.modeling.keyform-grid.keyforms-on-grid");
    }

    VerifiedFieldHandle modelingKeyformGridContainsParameterDynSF() {
        return require(
                modelingKeyformGridContainsParameterDynSF,
                "cubism.editor-command.modeling.keyform-grid.contains-parameter");
    }

    VerifiedFieldHandle modelingKeyformGridAccessKeyKeysDynSF() {
        return require(
                modelingKeyformGridAccessKeyKeysDynSF, "cubism.editor-command.modeling.keyform-grid-access-key.keys");
    }

    VerifiedFieldHandle modelingKeyOnParameterValueDynSF() {
        return require(modelingKeyOnParameterValueDynSF, "cubism.editor-command.modeling.key-on-parameter.value");
    }

    VerifiedFieldHandle modelingKeyOnParameterGuidDynSF() {
        return require(modelingKeyOnParameterGuidDynSF, "cubism.editor-command.modeling.key-on-parameter.guid");
    }

    VerifiedFieldHandle modelingExtendedInterpTypeSnsCurveDynSF() {
        return require(
                modelingExtendedInterpTypeSnsCurveDynSF,
                "cubism.editor-command.modeling.extended-interp.type.sns-curve");
    }

    VerifiedFieldHandle modelingExtendedInterpTypeEllipseDynSF() {
        return require(
                modelingExtendedInterpTypeEllipseDynSF, "cubism.editor-command.modeling.extended-interp.type.ellipse");
    }

    VerifiedFieldHandle modelingExtendedInterpApplyDynSF() {
        return require(modelingExtendedInterpApplyDynSF, "cubism.editor-command.modeling.extended-interp.apply");
    }

    VerifiedFieldHandle modelingControllableKeyformsDynSF() {
        return require(modelingControllableKeyformsDynSF, "cubism.editor-command.modeling.controllable.keyforms");
    }

    VerifiedFieldHandle modelingControllableKeyformGridDynSF() {
        return require(
                modelingControllableKeyformGridDynSF, "cubism.editor-command.modeling.controllable.keyform-grid");
    }

    VerifiedFieldHandle modelingControllableKeyformDynSF() {
        return require(modelingControllableKeyformDynSF, "cubism.editor-command.modeling.controllable.keyform");
    }

    VerifiedFieldHandle modelingControllableHandlerCreateUndoKeyformEditDynSF() {
        return require(
                modelingControllableHandlerCreateUndoKeyformEditDynSF,
                "cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetTopRightDynSF() {
        return require(
                modelingAutoBlendTargetKeyGroupSetTopRightDynSF,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetTopLeftDynSF() {
        return require(
                modelingAutoBlendTargetKeyGroupSetTopLeftDynSF,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetBottomRightDynSF() {
        return require(
                modelingAutoBlendTargetKeyGroupSetBottomRightDynSF,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetBottomLeftDynSF() {
        return require(
                modelingAutoBlendTargetKeyGroupSetBottomLeftDynSF,
                "cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left");
    }

    VerifiedFieldHandle modelingAutoBlendSettingTargetKeyGroupDynSF() {
        return require(
                modelingAutoBlendSettingTargetKeyGroupDynSF,
                "cubism.editor-command.modeling.auto-blend.setting.target-key-group");
    }

    VerifiedFieldHandle modelingAutoBlendBaseTypeUseDefaultValueDynSF() {
        return require(
                modelingAutoBlendBaseTypeUseDefaultValueDynSF,
                "cubism.editor-command.modeling.auto-blend.base-type.use-default-value");
    }

    VerifiedFieldHandle modelingAutoBlendBaseTypeUseCenterDynSF() {
        return require(
                modelingAutoBlendBaseTypeUseCenterDynSF,
                "cubism.editor-command.modeling.auto-blend.base-type.use-center");
    }

    VerifiedFieldHandle animationModelTrackGetKeyParamDynSF() {
        return require(
                animationModelTrackGetKeyParamDynSF, "cubism.editor-command.animation.model-track.get-key-param");
    }

    VerifiedMethodCallSite animationAttrGetId() {
        return require(animationAttrGetId, "cubism.editor-command.animation.attr.get-id");
    }

    VerifiedMethodCallSite animationAttrGetOptionParam() {
        return require(animationAttrGetOptionParam, "cubism.editor-command.animation.attr.get-option-param");
    }

    VerifiedMethodCallSite animationAttrGetValue() {
        return require(animationAttrGetValue, "cubism.editor-command.animation.attr.get-value");
    }

    VerifiedMethodCallSite animationAttrIsEditable() {
        return require(animationAttrIsEditable, "cubism.editor-command.animation.attr.is-editable");
    }

    VerifiedMethodCallSite animationAttrSetOptionParam() {
        return require(animationAttrSetOptionParam, "cubism.editor-command.animation.attr.set-option-param");
    }

    VerifiedMethodCallSite animationAttrSetValueAuto() {
        return require(animationAttrSetValueAuto, "cubism.editor-command.animation.attr.set-value-auto");
    }

    VerifiedMethodCallSite animationEffectGetAttr() {
        return require(animationEffectGetAttr, "cubism.editor-command.animation.effect.get-attr");
    }

    VerifiedMethodCallSite animationEffectGetAttrList() {
        return require(animationEffectGetAttrList, "cubism.editor-command.animation.effect.get-attr-list");
    }

    VerifiedMethodCallSite animationGroupUndoAddEdit() {
        return require(animationGroupUndoAddEdit, "cubism.editor-command.animation.group-undo.add-edit");
    }

    VerifiedMethodCallSite animationIdValue() {
        return require(animationIdValue, "cubism.editor-command.animation.id.value");
    }

    VerifiedMethodCallSite animationLipsyncGetEffectParameterAttrIds() {
        return require(
                animationLipsyncGetEffectParameterAttrIds,
                "cubism.editor-command.animation.lipsync.get-effect-parameter-attr-ids");
    }

    VerifiedMethodCallSite animationLipsyncIsInvert() {
        return require(animationLipsyncIsInvert, "cubism.editor-command.animation.lipsync.is-invert");
    }

    VerifiedMethodCallSite animationLipsyncIsRelative() {
        return require(animationLipsyncIsRelative, "cubism.editor-command.animation.lipsync.is-relative");
    }

    VerifiedMethodCallSite animationLipsyncSetEffectParameterAttrIds() {
        return require(
                animationLipsyncSetEffectParameterAttrIds,
                "cubism.editor-command.animation.lipsync.set-effect-parameter-attr-ids");
    }

    VerifiedMethodCallSite animationLipsyncSetInvert() {
        return require(animationLipsyncSetInvert, "cubism.editor-command.animation.lipsync.set-invert");
    }

    VerifiedMethodCallSite animationLipsyncSetRelative() {
        return require(animationLipsyncSetRelative, "cubism.editor-command.animation.lipsync.set-relative");
    }

    VerifiedMethodCallSite animationModelTrackGetKeyParam() {
        return require(animationModelTrackGetKeyParam, "cubism.editor-command.animation.model-track.get-key-param");
    }

    VerifiedMethodCallSite animationModelTrackGetLipsync() {
        return require(animationModelTrackGetLipsync, "cubism.editor-command.animation.model-track.get-lipsync");
    }

    VerifiedMethodCallSite animationMovieInfoGetFadeIn() {
        return require(animationMovieInfoGetFadeIn, "cubism.editor-command.animation.movie-info.get-fade-in");
    }

    VerifiedMethodCallSite animationMovieInfoGetFadeOut() {
        return require(animationMovieInfoGetFadeOut, "cubism.editor-command.animation.movie-info.get-fade-out");
    }

    VerifiedMethodCallSite animationMovieInfoSetFadeIn() {
        return require(animationMovieInfoSetFadeIn, "cubism.editor-command.animation.movie-info.set-fade-in");
    }

    VerifiedMethodCallSite animationMovieInfoSetFadeOut() {
        return require(animationMovieInfoSetFadeOut, "cubism.editor-command.animation.movie-info.set-fade-out");
    }

    VerifiedMethodCallSite animationSceneDocEditMode() {
        return require(animationSceneDocEditMode, "cubism.editor-command.animation.scene-doc.edit-mode");
    }

    VerifiedMethodCallSite animationSceneDocMarkDirty() {
        return require(animationSceneDocMarkDirty, "cubism.editor-command.animation.scene-doc.mark-dirty");
    }

    VerifiedMethodCallSite animationSceneDocSceneSource() {
        return require(animationSceneDocSceneSource, "cubism.editor-command.animation.scene-doc.scene-source");
    }

    VerifiedMethodCallSite animationSceneEditModeBeginEdit() {
        return require(animationSceneEditModeBeginEdit, "cubism.editor-command.animation.scene-edit-mode.begin-edit");
    }

    VerifiedMethodCallSite animationSceneEditModeEndEdit() {
        return require(animationSceneEditModeEndEdit, "cubism.editor-command.animation.scene-edit-mode.end-edit");
    }

    VerifiedMethodCallSite animationSceneEditModeIsEditing() {
        return require(animationSceneEditModeIsEditing, "cubism.editor-command.animation.scene-edit-mode.is-editing");
    }

    VerifiedMethodCallSite animationSceneSourceAllTracks() {
        return require(animationSceneSourceAllTracks, "cubism.editor-command.animation.scene-source.all-tracks");
    }

    VerifiedMethodCallSite animationSceneSourceMovieInfo() {
        return require(animationSceneSourceMovieInfo, "cubism.editor-command.animation.scene-source.movie-info");
    }

    VerifiedMethodCallSite animationTrackGetGuid() {
        return require(animationTrackGetGuid, "cubism.editor-command.animation.track.get-guid");
    }

    VerifiedMethodCallSite animationTrackGetName() {
        return require(animationTrackGetName, "cubism.editor-command.animation.track.get-name");
    }

    VerifiedMethodCallSite animationUndoFactoryCreate() {
        return require(animationUndoFactoryCreate, "cubism.editor-command.animation.undo-factory.create");
    }

    VerifiedMethodCallSite animationSceneDocAnimationContent() {
        return require(
                animationSceneDocAnimationContent, "cubism.editor-command.animation.scene-doc.animation-content");
    }

    VerifiedMethodCallSite animationContentSceneDocs() {
        return require(animationContentSceneDocs, "cubism.editor-command.animation.animation-content.scene-docs");
    }

    VerifiedMethodCallSite animationSceneSourceSceneName() {
        return require(animationSceneSourceSceneName, "cubism.editor-command.animation.scene-source.scene-name");
    }

    VerifiedMethodCallSite animationSceneSourceGuid() {
        return require(animationSceneSourceGuid, "cubism.editor-command.animation.scene-source.guid");
    }

    VerifiedMethodCallSite animationSceneSourceTimelineInfo() {
        return require(animationSceneSourceTimelineInfo, "cubism.editor-command.animation.scene-source.timeline-info");
    }

    VerifiedMethodCallSite animationSceneSourceGetTrackSource() {
        return require(
                animationSceneSourceGetTrackSource, "cubism.editor-command.animation.scene-source.get-track-source");
    }

    VerifiedMethodCallSite animationSceneEditModeSelector() {
        return require(animationSceneEditModeSelector, "cubism.editor-command.animation.scene-edit-mode.selector");
    }

    VerifiedMethodCallSite animationTrackSelectorSelectedGuids() {
        return require(
                animationTrackSelectorSelectedGuids, "cubism.editor-command.animation.track-selector.selected-guids");
    }

    VerifiedMethodCallSite animationLive2dModelTrackModelSourceFile() {
        return require(
                animationLive2dModelTrackModelSourceFile,
                "cubism.editor-command.animation.live2d-model-track.model-source-file");
    }

    VerifiedMethodCallSite animationTimelineInfoActiveTrack() {
        return require(animationTimelineInfoActiveTrack, "cubism.editor-command.animation.timeline-info.active-track");
    }

    VerifiedMethodCallSite animationTimelineInfoSelectedAttrs() {
        return require(
                animationTimelineInfoSelectedAttrs, "cubism.editor-command.animation.timeline-info.selected-attrs");
    }

    VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeIn() {
        return require(
                animationEffectCompanionKeyAttrFadeIn,
                "cubism.editor-command.animation.effect.companion.key-attr-fade-in");
    }

    VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeOut() {
        return require(
                animationEffectCompanionKeyAttrFadeOut,
                "cubism.editor-command.animation.effect.companion.key-attr-fade-out");
    }

    VerifiedMethodCallSite canvasBeginEdit() {
        return require(canvasBeginEdit, "cubism.editor-command.canvas.begin-edit");
    }

    VerifiedMethodCallSite canvasCanvas() {
        return require(canvasCanvas, "cubism.editor-command.canvas.canvas");
    }

    VerifiedMethodCallSite canvasCompletePack() {
        return require(canvasCompletePack, "cubism.editor-command.canvas.complete-pack");
    }

    VerifiedMethodCallSite canvasCurrentViewContext() {
        return require(canvasCurrentViewContext, "cubism.editor-command.canvas.current-view-context");
    }

    VerifiedMethodCallSite canvasDocSize() {
        return require(canvasDocSize, "cubism.editor-command.canvas.doc-size");
    }

    VerifiedMethodCallSite canvasEditMode() {
        return require(canvasEditMode, "cubism.editor-command.canvas.edit-mode");
    }

    VerifiedMethodCallSite canvasEditModeMain() {
        return require(canvasEditModeMain, "cubism.editor-command.canvas.edit-mode-main");
    }

    VerifiedMethodCallSite canvasGroupAdd() {
        return require(canvasGroupAdd, "cubism.editor-command.canvas.group-add");
    }

    VerifiedMethodCallSite canvasGroupUndo() {
        return require(canvasGroupUndo, "cubism.editor-command.canvas.group-undo");
    }

    VerifiedMethodCallSite canvasHandler() {
        return require(canvasHandler, "cubism.editor-command.canvas.handler");
    }

    VerifiedMethodCallSite canvasIsEditing() {
        return require(canvasIsEditing, "cubism.editor-command.canvas.is-editing");
    }

    VerifiedMethodCallSite canvasMarkDirty() {
        return require(canvasMarkDirty, "cubism.editor-command.canvas.mark-dirty");
    }

    VerifiedMethodCallSite canvasModel() {
        return require(canvasModel, "cubism.editor-command.canvas.model");
    }

    VerifiedMethodCallSite canvasModelSource() {
        return require(canvasModelSource, "cubism.editor-command.canvas.model-source");
    }

    VerifiedMethodCallSite canvasModelingDoc() {
        return require(canvasModelingDoc, "cubism.editor-command.canvas.modeling-doc");
    }

    VerifiedMethodCallSite canvasNotifySize() {
        return require(canvasNotifySize, "cubism.editor-command.canvas.notify-size");
    }

    VerifiedMethodCallSite canvasPixelHeight() {
        return require(canvasPixelHeight, "cubism.editor-command.canvas.pixel-height");
    }

    VerifiedMethodCallSite canvasPixelWidth() {
        return require(canvasPixelWidth, "cubism.editor-command.canvas.pixel-width");
    }

    VerifiedMethodCallSite canvasScaleWithAnchor() {
        return require(canvasScaleWithAnchor, "cubism.editor-command.canvas.scale-with-anchor");
    }

    VerifiedMethodCallSite canvasSceneDoc() {
        return require(canvasSceneDoc, "cubism.editor-command.canvas.scene-doc");
    }

    VerifiedMethodCallSite canvasSetPixelHeight() {
        return require(canvasSetPixelHeight, "cubism.editor-command.canvas.set-pixel-height");
    }

    VerifiedMethodCallSite canvasSetPixelWidth() {
        return require(canvasSetPixelWidth, "cubism.editor-command.canvas.set-pixel-width");
    }

    VerifiedMethodCallSite canvasSizeHeight() {
        return require(canvasSizeHeight, "cubism.editor-command.canvas.size-height");
    }

    VerifiedMethodCallSite canvasSizeWidth() {
        return require(canvasSizeWidth, "cubism.editor-command.canvas.size-width");
    }

    VerifiedMethodCallSite canvasUndo() {
        return require(canvasUndo, "cubism.editor-command.canvas.undo");
    }

    VerifiedMethodCallSite canvasUndoManager() {
        return require(canvasUndoManager, "cubism.editor-command.canvas.undo-manager");
    }

    VerifiedMethodCallSite canvasUndoPos() {
        return require(canvasUndoPos, "cubism.editor-command.canvas.undo-pos");
    }

    VerifiedMethodCallSite configRead() {
        return require(configRead, "cubism.editor-command.config.read");
    }

    VerifiedMethodCallSite configWrite() {
        return require(configWrite, "cubism.editor-command.config.write");
    }

    VerifiedMethodCallSite fileAnimationCurrentScene() {
        return require(fileAnimationCurrentScene, "cubism.editor-command.file.animation.current-scene");
    }

    VerifiedMethodCallSite fileAnimationFile() {
        return require(fileAnimationFile, "cubism.editor-command.file.animation.file");
    }

    VerifiedMethodCallSite fileAnimationName() {
        return require(fileAnimationName, "cubism.editor-command.file.animation.name");
    }

    VerifiedMethodCallSite fileAnimationResourceManager() {
        return require(fileAnimationResourceManager, "cubism.editor-command.file.animation.resource-manager");
    }

    VerifiedMethodCallSite fileAnimationSaveAnimation() {
        return require(fileAnimationSaveAnimation, "cubism.editor-command.file.animation.save-animation");
    }

    VerifiedMethodCallSite fileMediaAttrVolumeDoubleValue() {
        return require(fileMediaAttrVolumeDoubleValue, "cubism.editor-command.file.media.attr-volume.double-value");
    }

    VerifiedMethodCallSite fileMediaAttrVolumeKeyFrames() {
        return require(fileMediaAttrVolumeKeyFrames, "cubism.editor-command.file.media.attr-volume.key-frames");
    }

    VerifiedMethodCallSite fileMediaFrameTimeSet() {
        return require(fileMediaFrameTimeSet, "cubism.editor-command.file.media.frame-time-set");
    }

    VerifiedMethodCallSite fileMediaImageUnpremultiplyApply() {
        return require(fileMediaImageUnpremultiplyApply, "cubism.editor-command.file.media.image-unpremultiply.apply");
    }

    VerifiedMethodCallSite fileMediaLinkedTrackResourceRef() {
        return require(fileMediaLinkedTrackResourceRef, "cubism.editor-command.file.media.linked-track.resource-ref");
    }

    VerifiedMethodCallSite fileMediaRenderCtxDispose() {
        return require(fileMediaRenderCtxDispose, "cubism.editor-command.file.media.render-ctx-dispose");
    }

    VerifiedMethodCallSite fileMediaRenderCtxRenderFrame() {
        return require(fileMediaRenderCtxRenderFrame, "cubism.editor-command.file.media.render-ctx-render-frame");
    }

    VerifiedMethodCallSite fileMediaResourceRefSrcFile() {
        return require(fileMediaResourceRefSrcFile, "cubism.editor-command.file.media.resource-ref.src-file");
    }

    VerifiedMethodCallSite fileMediaSceneHeight() {
        return require(fileMediaSceneHeight, "cubism.editor-command.file.media.scene-height");
    }

    VerifiedMethodCallSite fileMediaSceneWidth() {
        return require(fileMediaSceneWidth, "cubism.editor-command.file.media.scene-width");
    }

    VerifiedMethodCallSite fileMediaSoundEffectAttrVolume() {
        return require(fileMediaSoundEffectAttrVolume, "cubism.editor-command.file.media.sound-effect.attr-volume");
    }

    VerifiedMethodCallSite fileMediaSoundTrackEntryEffectiveStartFrame() {
        return require(
                fileMediaSoundTrackEntryEffectiveStartFrame,
                "cubism.editor-command.file.media.sound-track-entry.effective-start-frame");
    }

    VerifiedMethodCallSite fileMediaSoundTrackEntryParentSceneTrack() {
        return require(
                fileMediaSoundTrackEntryParentSceneTrack,
                "cubism.editor-command.file.media.sound-track-entry.parent-scene-track");
    }

    VerifiedMethodCallSite fileMediaSoundTrackEntryTrack() {
        return require(fileMediaSoundTrackEntryTrack, "cubism.editor-command.file.media.sound-track-entry.track");
    }

    VerifiedMethodCallSite fileMediaSoundTrackDefaultVolume() {
        return require(fileMediaSoundTrackDefaultVolume, "cubism.editor-command.file.media.sound-track.default-volume");
    }

    VerifiedMethodCallSite fileMediaSoundTrackStartFrame() {
        return require(fileMediaSoundTrackStartFrame, "cubism.editor-command.file.media.sound-track.start-frame");
    }

    VerifiedMethodCallSite fileMediaTrackDuration() {
        return require(fileMediaTrackDuration, "cubism.editor-command.file.media.track.duration");
    }

    VerifiedMethodCallSite fileMediaTrackInternalOffset() {
        return require(fileMediaTrackInternalOffset, "cubism.editor-command.file.media.track.internal-offset");
    }

    VerifiedMethodCallSite fileMediaTrackIsRepeat() {
        return require(fileMediaTrackIsRepeat, "cubism.editor-command.file.media.track.is-repeat");
    }

    VerifiedMethodCallSite fileMediaTrackIsSoundTrack() {
        return require(fileMediaTrackIsSoundTrack, "cubism.editor-command.file.media.track.is-sound-track");
    }

    VerifiedMethodCallSite fileMediaTrackMute() {
        return require(fileMediaTrackMute, "cubism.editor-command.file.media.track.mute");
    }

    VerifiedMethodCallSite fileMediaTrackSoloOrVisible() {
        return require(fileMediaTrackSoloOrVisible, "cubism.editor-command.file.media.track.solo-or-visible");
    }

    VerifiedMethodCallSite fileMediaTrackSoundEffect() {
        return require(fileMediaTrackSoundEffect, "cubism.editor-command.file.media.track.sound-effect");
    }

    VerifiedMethodCallSite fileMediaTrackStart() {
        return require(fileMediaTrackStart, "cubism.editor-command.file.media.track.start");
    }

    VerifiedMethodCallSite fileMediaTrackVisibleInHierarchy() {
        return require(fileMediaTrackVisibleInHierarchy, "cubism.editor-command.file.media.track.visible-in-hierarchy");
    }

    VerifiedMethodCallSite fileMediaWritableImageBufferedImage() {
        return require(
                fileMediaWritableImageBufferedImage, "cubism.editor-command.file.media.writable-image.buffered-image");
    }

    VerifiedMethodCallSite fileMediaWritableImageWriteImage() {
        return require(fileMediaWritableImageWriteImage, "cubism.editor-command.file.media.writable-image.write-image");
    }

    VerifiedMethodCallSite fileModelAllObjects() {
        return require(fileModelAllObjects, "cubism.editor-command.file.model.all-objects");
    }

    VerifiedMethodCallSite fileModelAllParameters() {
        return require(fileModelAllParameters, "cubism.editor-command.file.model.all-parameters");
    }

    VerifiedMethodCallSite fileModelAllParts() {
        return require(fileModelAllParts, "cubism.editor-command.file.model.all-parts");
    }

    VerifiedMethodCallSite fileModelUpdateParamInstance() {
        return require(fileModelUpdateParamInstance, "cubism.editor-command.file.model.update-param-instance");
    }

    VerifiedMethodCallSite fileMotionExportJson() {
        return require(fileMotionExportJson, "cubism.editor-command.file.motion.export-json");
    }

    VerifiedMethodCallSite fileMotionImportJson() {
        return require(fileMotionImportJson, "cubism.editor-command.file.motion.import-json");
    }

    VerifiedMethodCallSite fileMotionImportResultDuration() {
        return require(fileMotionImportResultDuration, "cubism.editor-command.file.motion.import-result-duration");
    }

    VerifiedMethodCallSite fileMotionResultJson() {
        return require(fileMotionResultJson, "cubism.editor-command.file.motion.result-json");
    }

    VerifiedMethodCallSite fileMovieInfoDuration() {
        return require(fileMovieInfoDuration, "cubism.editor-command.file.movie-info.duration");
    }

    VerifiedMethodCallSite fileMovieInfoFps() {
        return require(fileMovieInfoFps, "cubism.editor-command.file.movie-info.fps");
    }

    VerifiedMethodCallSite fileObjectGetId() {
        return require(fileObjectGetId, "cubism.editor-command.file.object.get-id");
    }

    VerifiedMethodCallSite fileObjectGetName() {
        return require(fileObjectGetName, "cubism.editor-command.file.object.get-name");
    }

    VerifiedMethodCallSite fileObjectSetName() {
        return require(fileObjectSetName, "cubism.editor-command.file.object.set-name");
    }

    VerifiedMethodCallSite fileOpenModel() {
        return require(fileOpenModel, "cubism.editor-command.file.open-model");
    }

    VerifiedMethodCallSite fileParamGetDefault() {
        return require(fileParamGetDefault, "cubism.editor-command.file.param.get-default");
    }

    VerifiedMethodCallSite fileParamGetDescription() {
        return require(fileParamGetDescription, "cubism.editor-command.file.param.get-description");
    }

    VerifiedMethodCallSite fileParamGetId() {
        return require(fileParamGetId, "cubism.editor-command.file.param.get-id");
    }

    VerifiedMethodCallSite fileParamGetMax() {
        return require(fileParamGetMax, "cubism.editor-command.file.param.get-max");
    }

    VerifiedMethodCallSite fileParamGetMin() {
        return require(fileParamGetMin, "cubism.editor-command.file.param.get-min");
    }

    VerifiedMethodCallSite fileParamGetName() {
        return require(fileParamGetName, "cubism.editor-command.file.param.get-name");
    }

    VerifiedMethodCallSite fileParamIsRepeat() {
        return require(fileParamIsRepeat, "cubism.editor-command.file.param.is-repeat");
    }

    VerifiedMethodCallSite fileParamSetDefault() {
        return require(fileParamSetDefault, "cubism.editor-command.file.param.set-default");
    }

    VerifiedMethodCallSite fileParamSetDescription() {
        return require(fileParamSetDescription, "cubism.editor-command.file.param.set-description");
    }

    VerifiedMethodCallSite fileParamSetMax() {
        return require(fileParamSetMax, "cubism.editor-command.file.param.set-max");
    }

    VerifiedMethodCallSite fileParamSetMin() {
        return require(fileParamSetMin, "cubism.editor-command.file.param.set-min");
    }

    VerifiedMethodCallSite fileParamSetName() {
        return require(fileParamSetName, "cubism.editor-command.file.param.set-name");
    }

    VerifiedMethodCallSite fileParamSetRepeat() {
        return require(fileParamSetRepeat, "cubism.editor-command.file.param.set-repeat");
    }

    VerifiedMethodCallSite filePartPackageAppCurrentEditMode() {
        return require(
                filePartPackageAppCurrentEditMode, "cubism.editor-command.file.part-package.app-current-edit-mode");
    }

    VerifiedMethodCallSite filePartPackageAppResetTextureInput() {
        return require(
                filePartPackageAppResetTextureInput, "cubism.editor-command.file.part-package.app-reset-texture-input");
    }

    VerifiedMethodCallSite filePartPackageArchiveFormatTagMainXml() {
        return require(
                filePartPackageArchiveFormatTagMainXml,
                "cubism.editor-command.file.part-package.archive-format-tag-main-xml");
    }

    VerifiedMethodCallSite filePartPackageArchiveReaderClose() {
        return require(
                filePartPackageArchiveReaderClose, "cubism.editor-command.file.part-package.archive-reader-close");
    }

    VerifiedMethodCallSite filePartPackageArchiveReaderFirstByTag() {
        return require(
                filePartPackageArchiveReaderFirstByTag,
                "cubism.editor-command.file.part-package.archive-reader-first-by-tag");
    }

    VerifiedMethodCallSite filePartPackageCompanionExport() {
        return require(filePartPackageCompanionExport, "cubism.editor-command.file.part-package.companion-export");
    }

    VerifiedMethodCallSite filePartPackageCompanionImport() {
        return require(filePartPackageCompanionImport, "cubism.editor-command.file.part-package.companion-import");
    }

    VerifiedMethodCallSite filePartPackageDataBrushes() {
        return require(filePartPackageDataBrushes, "cubism.editor-command.file.part-package.data-brushes");
    }

    VerifiedMethodCallSite filePartPackageDataCopyObjects() {
        return require(filePartPackageDataCopyObjects, "cubism.editor-command.file.part-package.data-copy-objects");
    }

    VerifiedMethodCallSite filePartPackageDataModelImages() {
        return require(filePartPackageDataModelImages, "cubism.editor-command.file.part-package.data-model-images");
    }

    VerifiedMethodCallSite filePartPackageDataParamsCopied() {
        return require(filePartPackageDataParamsCopied, "cubism.editor-command.file.part-package.data-params-copied");
    }

    VerifiedMethodCallSite filePartPackageDataParamsDeformers() {
        return require(
                filePartPackageDataParamsDeformers, "cubism.editor-command.file.part-package.data-params-deformers");
    }

    VerifiedMethodCallSite filePartPackageDataRawImages() {
        return require(filePartPackageDataRawImages, "cubism.editor-command.file.part-package.data-raw-images");
    }

    VerifiedMethodCallSite filePartPackageDataTargetDeformers() {
        return require(
                filePartPackageDataTargetDeformers, "cubism.editor-command.file.part-package.data-target-deformers");
    }

    VerifiedMethodCallSite filePartPackageDataTextureAtlases() {
        return require(
                filePartPackageDataTextureAtlases, "cubism.editor-command.file.part-package.data-texture-atlases");
    }

    VerifiedMethodCallSite filePartPackageEditModeSelector() {
        return require(filePartPackageEditModeSelector, "cubism.editor-command.file.part-package.edit-mode-selector");
    }

    VerifiedMethodCallSite filePartPackageFileExtension() {
        return require(filePartPackageFileExtension, "cubism.editor-command.file.part-package.file-extension");
    }

    VerifiedMethodCallSite filePartPackageFormatVersion() {
        return require(filePartPackageFormatVersion, "cubism.editor-command.file.part-package.format-version");
    }

    VerifiedMethodCallSite filePartPackagePartAllDescendants() {
        return require(
                filePartPackagePartAllDescendants, "cubism.editor-command.file.part-package.part-all-descendants");
    }

    VerifiedMethodCallSite filePartPackageSelectorAdd() {
        return require(filePartPackageSelectorAdd, "cubism.editor-command.file.part-package.selector-add");
    }

    VerifiedMethodCallSite filePartPackageSelectorClear() {
        return require(filePartPackageSelectorClear, "cubism.editor-command.file.part-package.selector-clear");
    }

    VerifiedMethodCallSite filePartPackageSelectorSelectedObjects() {
        return require(
                filePartPackageSelectorSelectedObjects,
                "cubism.editor-command.file.part-package.selector-selected-objects");
    }

    VerifiedMethodCallSite filePartPackageSerializeDefVersionKey() {
        return require(
                filePartPackageSerializeDefVersionKey,
                "cubism.editor-command.file.part-package.serialize-def-version-key");
    }

    VerifiedMethodCallSite filePartPackageSerializerReadFile() {
        return require(
                filePartPackageSerializerReadFile, "cubism.editor-command.file.part-package.serializer-read-file");
    }

    VerifiedMethodCallSite filePartPackageSerializerWriteFile() {
        return require(
                filePartPackageSerializerWriteFile, "cubism.editor-command.file.part-package.serializer-write-file");
    }

    VerifiedMethodCallSite filePhysicsExportJson() {
        return require(filePhysicsExportJson, "cubism.editor-command.file.physics.export-json");
    }

    VerifiedMethodCallSite filePhysicsSettingsSet() {
        return require(filePhysicsSettingsSet, "cubism.editor-command.file.physics.settings-set");
    }

    VerifiedMethodCallSite filePhysicsVerifiedSet() {
        return require(filePhysicsVerifiedSet, "cubism.editor-command.file.physics.verified-set");
    }

    VerifiedMethodCallSite fileResourceDataRef() {
        return require(fileResourceDataRef, "cubism.editor-command.file.resource-data.ref");
    }

    VerifiedMethodCallSite fileResourceGroupAdd() {
        return require(fileResourceGroupAdd, "cubism.editor-command.file.resource-group.add");
    }

    VerifiedMethodCallSite fileResourceManagerGetResourceFor() {
        return require(
                fileResourceManagerGetResourceFor, "cubism.editor-command.file.resource-manager.get-resource-for");
    }

    @Override
    public void close() {
        bundle.close();
    }

    static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return handle;
    }

    void registerMethod(final String alias, final VerifiedMethodCallSite handle) {
        if (handle != null) {
            methodsByAlias.put(alias, handle);
        }
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        return require(methodsByAlias.get(alias), alias);
    }

    void registerField(final String alias, final VerifiedFieldHandle handle) {
        if (handle != null) {
            fieldsByAlias.put(alias, handle);
        }
    }

    VerifiedFieldHandle fieldByAlias(final String alias) {
        return require(fieldsByAlias.get(alias), alias);
    }

    VerifiedFieldHandle staticFieldByAlias(final String alias) {
        return require(fieldsByAlias.get(alias), alias);
    }

    void registerClass(final String alias, final VerifiedClassCheck handle) {
        if (handle != null) {
            classesByAlias.put(alias, handle);
        }
    }

    VerifiedClassCheck classByAlias(final String alias) {
        return require(classesByAlias.get(alias), alias);
    }
}
