package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Shared base call sites for verified Cubism Editor command adapters,
 * lazily bound on demand via {@link EditorDynamicCallSiteTable}.
 */
abstract class VerifiedCommandBaseCallSites implements AutoCloseable {

    final EditorDynamicCallSiteTable table;

    VerifiedCommandBaseCallSites(final EditorDynamicCallSiteTable table) {
        this.table = table;
    }

    VerifiedMethodCallSite modelingParameterIdDynM() {
        return table.requireMethod("cubism.editor-command.modeling.parameter.id");
    }

    VerifiedMethodCallSite modelingKeyformOnGridFormGuidDynM() {
        return table.requireMethod("cubism.editor-command.modeling.keyform-on-grid.form-guid");
    }

    VerifiedMethodCallSite modelingKeyformOnGridAccessKeyDynM() {
        return table.requireMethod("cubism.editor-command.modeling.keyform-on-grid.access-key");
    }

    VerifiedMethodCallSite modelingKeyformGridKeyformsOnGridDynM() {
        return table.requireMethod("cubism.editor-command.modeling.keyform-grid.keyforms-on-grid");
    }

    VerifiedMethodCallSite modelingKeyformGridAccessKeyKeysDynM() {
        return table.requireMethod("cubism.editor-command.modeling.keyform-grid-access-key.keys");
    }

    VerifiedMethodCallSite modelingKeyOnParameterGuidDynM() {
        return table.requireMethod("cubism.editor-command.modeling.key-on-parameter.guid");
    }

    VerifiedMethodCallSite modelingControllableGuidDynM() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.guid");
    }

    VerifiedMethodCallSite modelingControllableGetHandlerDynM() {
        return table.requireMethod("cubism.editor-command.modeling.controllable.get-handler");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeSelectedObjectDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-type.selected-object");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeAllObjectDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-type.all-object");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeAllDrawableDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetTypeAllDeformerDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetTopRightDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetTopLeftDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetBottomRightDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right");
    }

    VerifiedMethodCallSite modelingAutoBlendTargetKeyGroupSetBottomLeftDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left");
    }

    VerifiedMethodCallSite modelingAutoBlendSettingTargetKeyGroupDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.setting.target-key-group");
    }

    VerifiedMethodCallSite modelingAutoBlendOptionGroupSetTargetTypeDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
    }

    VerifiedMethodCallSite modelingAutoBlendEditDataTargetObjectsDynM() {
        return table.requireMethod("cubism.editor-command.modeling.auto-blend.edit-data.target-objects");
    }

    VerifiedMethodCallSite gridRepaintDefaultDynM() {
        return table.requireMethod("cubism.editor-command.grid.repaint-default");
    }

    VerifiedMethodCallSite animationLipsyncSyncTrackGuidDynM() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedMethodCallSite animationLipsyncAttrSoundLevelDynM() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.attr-sound-level");
    }

    VerifiedMethodCallSite animationLipsyncAttrScaleDynM() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.attr-scale");
    }

    VerifiedMethodCallSite animationLipsyncAttrEffectLevelDynM() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.attr-effect-level");
    }

    VerifiedMethodCallSite animationLipsyncAttrBaseDynM() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.attr-base");
    }

    VerifiedMethodCallSite animationAttrOptionKeyFadeOutMsecDynM() {
        return table.requireMethod("cubism.editor-command.animation.attr.option-key-fade-out-msec");
    }

    VerifiedMethodCallSite animationAttrOptionKeyFadeInMsecDynM() {
        return table.requireMethod("cubism.editor-command.animation.attr.option-key-fade-in-msec");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeAllObjectDynC() {
        return table.requireClassCheck("cubism.editor-command.modeling.auto-blend.target-type.all-object");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeAllDrawableDynC() {
        return table.requireClassCheck("cubism.editor-command.modeling.auto-blend.target-type.all-drawable");
    }

    VerifiedClassCheck modelingAutoBlendTargetTypeAllDeformerDynC() {
        return table.requireClassCheck("cubism.editor-command.modeling.auto-blend.target-type.all-deformer");
    }

    VerifiedClassCheck modelingAutoBlendOptionGroupSetTargetTypeDynC() {
        return table.requireClassCheck("cubism.editor-command.modeling.auto-blend.option-group.set-target-type");
    }

    VerifiedClassCheck animationTrackGetNameDynC() {
        return table.requireClassCheck("cubism.editor-command.animation.track.get-name");
    }

    VerifiedClassCheck animationTrackGetGuidDynC() {
        return table.requireClassCheck("cubism.editor-command.animation.track.get-guid");
    }

    VerifiedClassCheck animationSceneSourceAllTracksDynC() {
        return table.requireClassCheck("cubism.editor-command.animation.scene-source.all-tracks");
    }

    VerifiedClassCheck animationSceneDocSceneSourceDynC() {
        return table.requireClassCheck("cubism.editor-command.animation.scene-doc.scene-source");
    }

    VerifiedClassCheck animationModelTrackGetLipsyncDynC() {
        return table.requireClassCheck("cubism.editor-command.animation.model-track.get-lipsync");
    }

    VerifiedClassCheck animationModelTrackGetKeyParamDynC() {
        return table.requireClassCheck("cubism.editor-command.animation.model-track.get-key-param");
    }

    VerifiedClassCheck animationLipsyncSyncTrackGuidDynC() {
        return table.requireClassCheck("cubism.editor-command.animation.lipsync.sync-track-guid");
    }

    VerifiedFieldHandle modelingKeyformOnGridFormGuidDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.keyform-on-grid.form-guid");
    }

    VerifiedFieldHandle modelingKeyformOnGridAccessKeyDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.keyform-on-grid.access-key");
    }

    VerifiedFieldHandle modelingKeyformGridReverseOnParameterDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.keyform-grid.reverse-on-parameter");
    }

    VerifiedFieldHandle modelingKeyformGridKeyformsOnGridDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.keyform-grid.keyforms-on-grid");
    }

    VerifiedFieldHandle modelingKeyformGridContainsParameterDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.keyform-grid.contains-parameter");
    }

    VerifiedFieldHandle modelingKeyformGridAccessKeyKeysDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.keyform-grid-access-key.keys");
    }

    VerifiedFieldHandle modelingKeyOnParameterValueDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.key-on-parameter.value");
    }

    VerifiedFieldHandle modelingKeyOnParameterGuidDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.key-on-parameter.guid");
    }

    VerifiedFieldHandle modelingExtendedInterpTypeSnsCurveDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.extended-interp.type.sns-curve");
    }

    VerifiedFieldHandle modelingExtendedInterpTypeEllipseDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.extended-interp.type.ellipse");
    }

    VerifiedFieldHandle modelingExtendedInterpApplyDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.extended-interp.apply");
    }

    VerifiedFieldHandle modelingControllableKeyformsDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.controllable.keyforms");
    }

    VerifiedFieldHandle modelingControllableKeyformGridDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.controllable.keyform-grid");
    }

    VerifiedFieldHandle modelingControllableKeyformDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.controllable.keyform");
    }

    VerifiedFieldHandle modelingControllableHandlerCreateUndoKeyformEditDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.controllable-handler.create-undo-keyform-edit");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetTopRightDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-key-group.set-top-right");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetTopLeftDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-key-group.set-top-left");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetBottomRightDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-right");
    }

    VerifiedFieldHandle modelingAutoBlendTargetKeyGroupSetBottomLeftDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.target-key-group.set-bottom-left");
    }

    VerifiedFieldHandle modelingAutoBlendSettingTargetKeyGroupDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.setting.target-key-group");
    }

    VerifiedFieldHandle modelingAutoBlendBaseTypeUseDefaultValueDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.base-type.use-default-value");
    }

    VerifiedFieldHandle modelingAutoBlendBaseTypeUseCenterDynSF() {
        return table.requireStaticField("cubism.editor-command.modeling.auto-blend.base-type.use-center");
    }

    VerifiedFieldHandle animationModelTrackGetKeyParamDynSF() {
        return table.requireStaticField("cubism.editor-command.animation.model-track.get-key-param");
    }

    VerifiedMethodCallSite animationAttrGetId() {
        return table.requireMethod("cubism.editor-command.animation.attr.get-id");
    }

    VerifiedMethodCallSite animationAttrGetOptionParam() {
        return table.requireMethod("cubism.editor-command.animation.attr.get-option-param");
    }

    VerifiedMethodCallSite animationAttrGetValue() {
        return table.requireMethod("cubism.editor-command.animation.attr.get-value");
    }

    VerifiedMethodCallSite animationAttrIsEditable() {
        return table.requireMethod("cubism.editor-command.animation.attr.is-editable");
    }

    VerifiedMethodCallSite animationAttrSetOptionParam() {
        return table.requireMethod("cubism.editor-command.animation.attr.set-option-param");
    }

    VerifiedMethodCallSite animationAttrSetValueAuto() {
        return table.requireMethod("cubism.editor-command.animation.attr.set-value-auto");
    }

    VerifiedMethodCallSite animationEffectGetAttr() {
        return table.requireMethod("cubism.editor-command.animation.effect.get-attr");
    }

    VerifiedMethodCallSite animationEffectGetAttrList() {
        return table.requireMethod("cubism.editor-command.animation.effect.get-attr-list");
    }

    VerifiedMethodCallSite animationGroupUndoAddEdit() {
        return table.requireMethod("cubism.editor-command.animation.group-undo.add-edit");
    }

    VerifiedMethodCallSite animationIdValue() {
        return table.requireMethod("cubism.editor-command.animation.id.value");
    }

    VerifiedMethodCallSite animationLipsyncGetEffectParameterAttrIds() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.get-effect-parameter-attr-ids");
    }

    VerifiedMethodCallSite animationLipsyncIsInvert() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.is-invert");
    }

    VerifiedMethodCallSite animationLipsyncIsRelative() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.is-relative");
    }

    VerifiedMethodCallSite animationLipsyncSetEffectParameterAttrIds() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.set-effect-parameter-attr-ids");
    }

    VerifiedMethodCallSite animationLipsyncSetInvert() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.set-invert");
    }

    VerifiedMethodCallSite animationLipsyncSetRelative() {
        return table.requireMethod("cubism.editor-command.animation.lipsync.set-relative");
    }

    VerifiedMethodCallSite animationModelTrackGetKeyParam() {
        return table.requireMethod("cubism.editor-command.animation.model-track.get-key-param");
    }

    VerifiedMethodCallSite animationModelTrackGetLipsync() {
        return table.requireMethod("cubism.editor-command.animation.model-track.get-lipsync");
    }

    VerifiedMethodCallSite animationMovieInfoGetFadeIn() {
        return table.requireMethod("cubism.editor-command.animation.movie-info.get-fade-in");
    }

    VerifiedMethodCallSite animationMovieInfoGetFadeOut() {
        return table.requireMethod("cubism.editor-command.animation.movie-info.get-fade-out");
    }

    VerifiedMethodCallSite animationMovieInfoSetFadeIn() {
        return table.requireMethod("cubism.editor-command.animation.movie-info.set-fade-in");
    }

    VerifiedMethodCallSite animationMovieInfoSetFadeOut() {
        return table.requireMethod("cubism.editor-command.animation.movie-info.set-fade-out");
    }

    VerifiedMethodCallSite animationSceneDocEditMode() {
        return table.requireMethod("cubism.editor-command.animation.scene-doc.edit-mode");
    }

    VerifiedMethodCallSite animationSceneDocMarkDirty() {
        return table.requireMethod("cubism.editor-command.animation.scene-doc.mark-dirty");
    }

    VerifiedMethodCallSite animationSceneDocSceneSource() {
        return table.requireMethod("cubism.editor-command.animation.scene-doc.scene-source");
    }

    VerifiedMethodCallSite animationSceneEditModeBeginEdit() {
        return table.requireMethod("cubism.editor-command.animation.scene-edit-mode.begin-edit");
    }

    VerifiedMethodCallSite animationSceneEditModeEndEdit() {
        return table.requireMethod("cubism.editor-command.animation.scene-edit-mode.end-edit");
    }

    VerifiedMethodCallSite animationSceneEditModeIsEditing() {
        return table.requireMethod("cubism.editor-command.animation.scene-edit-mode.is-editing");
    }

    VerifiedMethodCallSite animationSceneSourceAllTracks() {
        return table.requireMethod("cubism.editor-command.animation.scene-source.all-tracks");
    }

    VerifiedMethodCallSite animationSceneSourceMovieInfo() {
        return table.requireMethod("cubism.editor-command.animation.scene-source.movie-info");
    }

    VerifiedMethodCallSite animationTrackGetGuid() {
        return table.requireMethod("cubism.editor-command.animation.track.get-guid");
    }

    VerifiedMethodCallSite animationTrackGetName() {
        return table.requireMethod("cubism.editor-command.animation.track.get-name");
    }

    VerifiedMethodCallSite animationUndoFactoryCreate() {
        return table.requireMethod("cubism.editor-command.animation.undo-factory.create");
    }

    VerifiedMethodCallSite canvasBeginEdit() {
        return table.requireMethod("cubism.editor-command.canvas.begin-edit");
    }

    VerifiedMethodCallSite canvasCanvas() {
        return table.requireMethod("cubism.editor-command.canvas.canvas");
    }

    VerifiedMethodCallSite canvasCompletePack() {
        return table.requireMethod("cubism.editor-command.canvas.complete-pack");
    }

    VerifiedMethodCallSite canvasCurrentViewContext() {
        return table.requireMethod("cubism.editor-command.canvas.current-view-context");
    }

    VerifiedMethodCallSite canvasDocSize() {
        return table.requireMethod("cubism.editor-command.canvas.doc-size");
    }

    VerifiedMethodCallSite canvasEditMode() {
        return table.requireMethod("cubism.editor-command.canvas.edit-mode");
    }

    VerifiedMethodCallSite canvasEditModeMain() {
        return table.requireMethod("cubism.editor-command.canvas.edit-mode-main");
    }

    VerifiedMethodCallSite canvasGroupAdd() {
        return table.requireMethod("cubism.editor-command.canvas.group-add");
    }

    VerifiedMethodCallSite canvasGroupUndo() {
        return table.requireMethod("cubism.editor-command.canvas.group-undo");
    }

    VerifiedMethodCallSite canvasHandler() {
        return table.requireMethod("cubism.editor-command.canvas.handler");
    }

    VerifiedMethodCallSite canvasIsEditing() {
        return table.requireMethod("cubism.editor-command.canvas.is-editing");
    }

    VerifiedMethodCallSite canvasMarkDirty() {
        return table.requireMethod("cubism.editor-command.canvas.mark-dirty");
    }

    VerifiedMethodCallSite canvasModel() {
        return table.requireMethod("cubism.editor-command.canvas.model");
    }

    VerifiedMethodCallSite canvasModelSource() {
        return table.requireMethod("cubism.editor-command.canvas.model-source");
    }

    VerifiedMethodCallSite canvasModelingDoc() {
        return table.requireMethod("cubism.editor-command.canvas.modeling-doc");
    }

    VerifiedMethodCallSite canvasNotifySize() {
        return table.requireMethod("cubism.editor-command.canvas.notify-size");
    }

    VerifiedMethodCallSite canvasPixelHeight() {
        return table.requireMethod("cubism.editor-command.canvas.pixel-height");
    }

    VerifiedMethodCallSite canvasPixelWidth() {
        return table.requireMethod("cubism.editor-command.canvas.pixel-width");
    }

    VerifiedMethodCallSite canvasScaleWithAnchor() {
        return table.requireMethod("cubism.editor-command.canvas.scale-with-anchor");
    }

    VerifiedMethodCallSite canvasSceneDoc() {
        return table.requireMethod("cubism.editor-command.canvas.scene-doc");
    }

    VerifiedMethodCallSite canvasSetPixelHeight() {
        return table.requireMethod("cubism.editor-command.canvas.set-pixel-height");
    }

    VerifiedMethodCallSite canvasSetPixelWidth() {
        return table.requireMethod("cubism.editor-command.canvas.set-pixel-width");
    }

    VerifiedMethodCallSite canvasSizeHeight() {
        return table.requireMethod("cubism.editor-command.canvas.size-height");
    }

    VerifiedMethodCallSite canvasSizeWidth() {
        return table.requireMethod("cubism.editor-command.canvas.size-width");
    }

    VerifiedMethodCallSite canvasUndo() {
        return table.requireMethod("cubism.editor-command.canvas.undo");
    }

    VerifiedMethodCallSite canvasUndoManager() {
        return table.requireMethod("cubism.editor-command.canvas.undo-manager");
    }

    VerifiedMethodCallSite canvasUndoPos() {
        return table.requireMethod("cubism.editor-command.canvas.undo-pos");
    }

    VerifiedMethodCallSite configRead() {
        return table.requireMethod("cubism.editor-command.config.read");
    }

    VerifiedMethodCallSite configWrite() {
        return table.requireMethod("cubism.editor-command.config.write");
    }

    VerifiedMethodCallSite fileAnimationCurrentScene() {
        return table.requireMethod("cubism.editor-command.file.animation.current-scene");
    }

    VerifiedMethodCallSite fileAnimationFile() {
        return table.requireMethod("cubism.editor-command.file.animation.file");
    }

    VerifiedMethodCallSite fileAnimationName() {
        return table.requireMethod("cubism.editor-command.file.animation.name");
    }

    VerifiedMethodCallSite fileAnimationResourceManager() {
        return table.requireMethod("cubism.editor-command.file.animation.resource-manager");
    }

    VerifiedMethodCallSite fileAnimationSaveAnimation() {
        return table.requireMethod("cubism.editor-command.file.animation.save-animation");
    }

    VerifiedMethodCallSite fileMediaAttrVolumeDoubleValue() {
        return table.requireMethod("cubism.editor-command.file.media.attr-volume.double-value");
    }

    VerifiedMethodCallSite fileMediaAttrVolumeKeyFrames() {
        return table.requireMethod("cubism.editor-command.file.media.attr-volume.key-frames");
    }

    VerifiedMethodCallSite fileMediaFrameTimeSet() {
        return table.requireMethod("cubism.editor-command.file.media.frame-time-set");
    }

    VerifiedMethodCallSite fileMediaImageUnpremultiplyApply() {
        return table.requireMethod("cubism.editor-command.file.media.image-unpremultiply.apply");
    }

    VerifiedMethodCallSite fileMediaLinkedTrackResourceRef() {
        return table.requireMethod("cubism.editor-command.file.media.linked-track.resource-ref");
    }

    VerifiedMethodCallSite fileMediaRenderCtxDispose() {
        return table.requireMethod("cubism.editor-command.file.media.render-ctx-dispose");
    }

    VerifiedMethodCallSite fileMediaRenderCtxRenderFrame() {
        return table.requireMethod("cubism.editor-command.file.media.render-ctx-render-frame");
    }

    VerifiedMethodCallSite fileMediaResourceRefSrcFile() {
        return table.requireMethod("cubism.editor-command.file.media.resource-ref.src-file");
    }

    VerifiedMethodCallSite fileMediaSceneHeight() {
        return table.requireMethod("cubism.editor-command.file.media.scene-height");
    }

    VerifiedMethodCallSite fileMediaSceneWidth() {
        return table.requireMethod("cubism.editor-command.file.media.scene-width");
    }

    VerifiedMethodCallSite fileMediaSoundEffectAttrVolume() {
        return table.requireMethod("cubism.editor-command.file.media.sound-effect.attr-volume");
    }

    VerifiedMethodCallSite fileMediaSoundTrackEntryEffectiveStartFrame() {
        return table.requireMethod("cubism.editor-command.file.media.sound-track-entry.effective-start-frame");
    }

    VerifiedMethodCallSite fileMediaSoundTrackEntryParentSceneTrack() {
        return table.requireMethod("cubism.editor-command.file.media.sound-track-entry.parent-scene-track");
    }

    VerifiedMethodCallSite fileMediaSoundTrackEntryTrack() {
        return table.requireMethod("cubism.editor-command.file.media.sound-track-entry.track");
    }

    VerifiedMethodCallSite fileMediaSoundTrackDefaultVolume() {
        return table.requireMethod("cubism.editor-command.file.media.sound-track.default-volume");
    }

    VerifiedMethodCallSite fileMediaSoundTrackStartFrame() {
        return table.requireMethod("cubism.editor-command.file.media.sound-track.start-frame");
    }

    VerifiedMethodCallSite fileMediaTrackDuration() {
        return table.requireMethod("cubism.editor-command.file.media.track.duration");
    }

    VerifiedMethodCallSite fileMediaTrackInternalOffset() {
        return table.requireMethod("cubism.editor-command.file.media.track.internal-offset");
    }

    VerifiedMethodCallSite fileMediaTrackIsRepeat() {
        return table.requireMethod("cubism.editor-command.file.media.track.is-repeat");
    }

    VerifiedMethodCallSite fileMediaTrackIsSoundTrack() {
        return table.requireMethod("cubism.editor-command.file.media.track.is-sound-track");
    }

    VerifiedMethodCallSite fileMediaTrackMute() {
        return table.requireMethod("cubism.editor-command.file.media.track.mute");
    }

    VerifiedMethodCallSite fileMediaTrackSoloOrVisible() {
        return table.requireMethod("cubism.editor-command.file.media.track.solo-or-visible");
    }

    VerifiedMethodCallSite fileMediaTrackSoundEffect() {
        return table.requireMethod("cubism.editor-command.file.media.track.sound-effect");
    }

    VerifiedMethodCallSite fileMediaTrackStart() {
        return table.requireMethod("cubism.editor-command.file.media.track.start");
    }

    VerifiedMethodCallSite fileMediaTrackVisibleInHierarchy() {
        return table.requireMethod("cubism.editor-command.file.media.track.visible-in-hierarchy");
    }

    VerifiedMethodCallSite fileMediaWritableImageBufferedImage() {
        return table.requireMethod("cubism.editor-command.file.media.writable-image.buffered-image");
    }

    VerifiedMethodCallSite fileMediaWritableImageWriteImage() {
        return table.requireMethod("cubism.editor-command.file.media.writable-image.write-image");
    }

    VerifiedMethodCallSite fileModelAllObjects() {
        return table.requireMethod("cubism.editor-command.file.model.all-objects");
    }

    VerifiedMethodCallSite fileModelAllParameters() {
        return table.requireMethod("cubism.editor-command.file.model.all-parameters");
    }

    VerifiedMethodCallSite fileModelAllParts() {
        return table.requireMethod("cubism.editor-command.file.model.all-parts");
    }

    VerifiedMethodCallSite fileModelUpdateParamInstance() {
        return table.requireMethod("cubism.editor-command.file.model.update-param-instance");
    }

    VerifiedMethodCallSite fileMotionExportJson() {
        return table.requireMethod("cubism.editor-command.file.motion.export-json");
    }

    VerifiedMethodCallSite fileMotionImportJson() {
        return table.requireMethod("cubism.editor-command.file.motion.import-json");
    }

    VerifiedMethodCallSite fileMotionImportResultDuration() {
        return table.requireMethod("cubism.editor-command.file.motion.import-result-duration");
    }

    VerifiedMethodCallSite fileMotionResultJson() {
        return table.requireMethod("cubism.editor-command.file.motion.result-json");
    }

    VerifiedMethodCallSite fileMovieInfoDuration() {
        return table.requireMethod("cubism.editor-command.file.movie-info.duration");
    }

    VerifiedMethodCallSite fileMovieInfoFps() {
        return table.requireMethod("cubism.editor-command.file.movie-info.fps");
    }

    VerifiedMethodCallSite fileObjectGetId() {
        return table.requireMethod("cubism.editor-command.file.object.get-id");
    }

    VerifiedMethodCallSite fileObjectGetName() {
        return table.requireMethod("cubism.editor-command.file.object.get-name");
    }

    VerifiedMethodCallSite fileObjectSetName() {
        return table.requireMethod("cubism.editor-command.file.object.set-name");
    }

    VerifiedMethodCallSite fileOpenModel() {
        return table.requireMethod("cubism.editor-command.file.open-model");
    }

    VerifiedMethodCallSite fileParamGetDefault() {
        return table.requireMethod("cubism.editor-command.file.param.get-default");
    }

    VerifiedMethodCallSite fileParamGetDescription() {
        return table.requireMethod("cubism.editor-command.file.param.get-description");
    }

    VerifiedMethodCallSite fileParamGetId() {
        return table.requireMethod("cubism.editor-command.file.param.get-id");
    }

    VerifiedMethodCallSite fileParamGetMax() {
        return table.requireMethod("cubism.editor-command.file.param.get-max");
    }

    VerifiedMethodCallSite fileParamGetMin() {
        return table.requireMethod("cubism.editor-command.file.param.get-min");
    }

    VerifiedMethodCallSite fileParamGetName() {
        return table.requireMethod("cubism.editor-command.file.param.get-name");
    }

    VerifiedMethodCallSite fileParamIsRepeat() {
        return table.requireMethod("cubism.editor-command.file.param.is-repeat");
    }

    VerifiedMethodCallSite fileParamSetDefault() {
        return table.requireMethod("cubism.editor-command.file.param.set-default");
    }

    VerifiedMethodCallSite fileParamSetDescription() {
        return table.requireMethod("cubism.editor-command.file.param.set-description");
    }

    VerifiedMethodCallSite fileParamSetMax() {
        return table.requireMethod("cubism.editor-command.file.param.set-max");
    }

    VerifiedMethodCallSite fileParamSetMin() {
        return table.requireMethod("cubism.editor-command.file.param.set-min");
    }

    VerifiedMethodCallSite fileParamSetName() {
        return table.requireMethod("cubism.editor-command.file.param.set-name");
    }

    VerifiedMethodCallSite fileParamSetRepeat() {
        return table.requireMethod("cubism.editor-command.file.param.set-repeat");
    }

    VerifiedMethodCallSite filePartPackageAppCurrentEditMode() {
        return table.requireMethod("cubism.editor-command.file.part-package.app-current-edit-mode");
    }

    VerifiedMethodCallSite filePartPackageAppResetTextureInput() {
        return table.requireMethod("cubism.editor-command.file.part-package.app-reset-texture-input");
    }

    VerifiedMethodCallSite filePartPackageArchiveFormatTagMainXml() {
        return table.requireMethod("cubism.editor-command.file.part-package.archive-format-tag-main-xml");
    }

    VerifiedMethodCallSite filePartPackageArchiveReaderClose() {
        return table.requireMethod("cubism.editor-command.file.part-package.archive-reader-close");
    }

    VerifiedMethodCallSite filePartPackageArchiveReaderFirstByTag() {
        return table.requireMethod("cubism.editor-command.file.part-package.archive-reader-first-by-tag");
    }

    VerifiedMethodCallSite filePartPackageCompanionExport() {
        return table.requireMethod("cubism.editor-command.file.part-package.companion-export");
    }

    VerifiedMethodCallSite filePartPackageCompanionImport() {
        return table.requireMethod("cubism.editor-command.file.part-package.companion-import");
    }

    VerifiedMethodCallSite filePartPackageDataBrushes() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-brushes");
    }

    VerifiedMethodCallSite filePartPackageDataCopyObjects() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-copy-objects");
    }

    VerifiedMethodCallSite filePartPackageDataModelImages() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-model-images");
    }

    VerifiedMethodCallSite filePartPackageDataParamsCopied() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-params-copied");
    }

    VerifiedMethodCallSite filePartPackageDataParamsDeformers() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-params-deformers");
    }

    VerifiedMethodCallSite filePartPackageDataRawImages() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-raw-images");
    }

    VerifiedMethodCallSite filePartPackageDataTargetDeformers() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-target-deformers");
    }

    VerifiedMethodCallSite filePartPackageDataTextureAtlases() {
        return table.requireMethod("cubism.editor-command.file.part-package.data-texture-atlases");
    }

    VerifiedMethodCallSite filePartPackageEditModeSelector() {
        return table.requireMethod("cubism.editor-command.file.part-package.edit-mode-selector");
    }

    VerifiedMethodCallSite filePartPackageFileExtension() {
        return table.requireMethod("cubism.editor-command.file.part-package.file-extension");
    }

    VerifiedMethodCallSite filePartPackageFormatVersion() {
        return table.requireMethod("cubism.editor-command.file.part-package.format-version");
    }

    VerifiedMethodCallSite filePartPackagePartAllDescendants() {
        return table.requireMethod("cubism.editor-command.file.part-package.part-all-descendants");
    }

    VerifiedMethodCallSite filePartPackageSelectorAdd() {
        return table.requireMethod("cubism.editor-command.file.part-package.selector-add");
    }

    VerifiedMethodCallSite filePartPackageSelectorClear() {
        return table.requireMethod("cubism.editor-command.file.part-package.selector-clear");
    }

    VerifiedMethodCallSite filePartPackageSelectorSelectedObjects() {
        return table.requireMethod("cubism.editor-command.file.part-package.selector-selected-objects");
    }

    VerifiedMethodCallSite filePartPackageSerializeDefVersionKey() {
        return table.requireMethod("cubism.editor-command.file.part-package.serialize-def-version-key");
    }

    VerifiedMethodCallSite filePartPackageSerializerReadFile() {
        return table.requireMethod("cubism.editor-command.file.part-package.serializer-read-file");
    }

    VerifiedMethodCallSite filePartPackageSerializerWriteFile() {
        return table.requireMethod("cubism.editor-command.file.part-package.serializer-write-file");
    }

    VerifiedMethodCallSite filePhysicsExportJson() {
        return table.requireMethod("cubism.editor-command.file.physics.export-json");
    }

    VerifiedMethodCallSite filePhysicsSettingsSet() {
        return table.requireMethod("cubism.editor-command.file.physics.settings-set");
    }

    VerifiedMethodCallSite filePhysicsVerifiedSet() {
        return table.requireMethod("cubism.editor-command.file.physics.verified-set");
    }

    VerifiedMethodCallSite fileResourceDataRef() {
        return table.requireMethod("cubism.editor-command.file.resource-data.ref");
    }

    VerifiedMethodCallSite fileResourceGroupAdd() {
        return table.requireMethod("cubism.editor-command.file.resource-group.add");
    }

    VerifiedMethodCallSite fileResourceManagerGetResourceFor() {
        return table.requireMethod("cubism.editor-command.file.resource-manager.get-resource-for");
    }

    boolean isClosed() {
        return table.isClosed();
    }

    int boundHandleCount() {
        return table.boundHandleCount();
    }

    @Override
    public void close() {
        table.close();
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        return table.requireMethodOrStaticMethod(alias);
    }

    VerifiedFieldHandle fieldByAlias(final String alias) {
        return table.requireFieldOrStaticField(alias);
    }

    VerifiedFieldHandle staticFieldByAlias(final String alias) {
        return table.requireStaticField(alias);
    }

    VerifiedClassCheck classByAlias(final String alias) {
        return table.requireClassCheck(alias);
    }
}
