package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Prebound animation resource, timeline, and model-replacement call sites for {@link EditorTimelineCallSites}.
 */
final class TimelineAnimationCallSites {

    private final VerifiedClassCheck attrFClass;
    private final VerifiedClassCheck attrIClass;
    private final VerifiedClassCheck attrPtClass;
    private final VerifiedClassCheck attrClass;
    private final VerifiedClassCheck bezierPointClass;
    private final VerifiedClassCheck effectManagerClass;
    private final VerifiedClassCheck effectParameterClass;
    private final VerifiedClassCheck effectPartsVisibleClass;
    private final VerifiedClassCheck effectSceneTrackClass;
    private final VerifiedClassCheck effectClass;
    private final VerifiedClassCheck ldColorClass;
    private final VerifiedClassCheck movieInfoClass;
    private final VerifiedClassCheck mutableSequenceClass;
    private final VerifiedClassCheck resourceDataClass;
    private final VerifiedClassCheck resourceFileClass;
    private final VerifiedClassCheck resourceGroupClass;
    private final VerifiedClassCheck resourceLinkedGuideImagesClass;
    private final VerifiedClassCheck resourceLinkedImageClass;
    private final VerifiedClassCheck resourceLinkedMoc3Class;
    private final VerifiedClassCheck resourceLinkedModelClass;
    private final VerifiedClassCheck resourceLinkedQtCloneClass;
    private final VerifiedClassCheck resourceLinkedSoundClass;
    private final VerifiedClassCheck sceneDocumentClass;
    private final VerifiedClassCheck sceneSourceClass;
    private final VerifiedClassCheck trackGroupClass;
    private final VerifiedClassCheck trackGuideImageClass;
    private final VerifiedClassCheck trackImageClass;
    private final VerifiedClassCheck trackMoc3Class;
    private final VerifiedClassCheck trackModelClass;
    private final VerifiedClassCheck trackSceneClass;
    private final VerifiedClassCheck trackSoundClass;
    private final VerifiedClassCheck trackSourceClass;
    private final VerifiedClassCheck trackTextClass;
    private final VerifiedClassCheck vector2Class;
    private final VerifiedConstructorCallSite newAnimationTemplateDataCreate;
    private final VerifiedConstructorCallSite newAttrIdCreate;
    private final VerifiedConstructorCallSite newCarrayListCreate;
    private final VerifiedConstructorCallSite newColorCreate;
    private final VerifiedConstructorCallSite newEffectGuideImageDefaultCreate;
    private final VerifiedConstructorCallSite newEvalFlagsCreate;
    private final VerifiedConstructorCallSite newLambdaUndoCreate;
    private final VerifiedConstructorCallSite newLdColorCreateRgba;
    private final VerifiedConstructorCallSite newParamControllableGuidCreate;
    private final VerifiedConstructorCallSite newResourceGroupCreate;
    private final VerifiedConstructorCallSite newResourceLinkedGuideImagesCreate;
    private final VerifiedConstructorCallSite newResourceLinkedGuideImagesCreateEmpty;
    private final VerifiedConstructorCallSite newResourceLinkedImageCreate;
    private final VerifiedConstructorCallSite newResourceLinkedMoc3Create;
    private final VerifiedConstructorCallSite newResourceLinkedModelCreate;
    private final VerifiedConstructorCallSite newResourceLinkedSoundCreate;
    private final VerifiedConstructorCallSite newSceneGuidCreate;
    private final VerifiedConstructorCallSite newSceneGuidFromString;
    private final VerifiedConstructorCallSite newSceneHandlerCreate;
    private final VerifiedConstructorCallSite newSceneSourceCreate;
    private final VerifiedConstructorCallSite newSelectedAttrRowInfoCreate;
    private final VerifiedConstructorCallSite newSimpleUndoCreate;
    private final VerifiedConstructorCallSite newTrackGroupCreate;
    private final VerifiedConstructorCallSite newTrackGuidCreate;
    private final VerifiedConstructorCallSite newTrackGuidFromUuid;
    private final VerifiedConstructorCallSite newTrackMoc3Create;
    private final VerifiedConstructorCallSite newTrackModelCreate;
    private final VerifiedConstructorCallSite newVectorCreate;
    private final VerifiedConstructorCallSite newVector2Create;
    private final VerifiedMethodCallSite animationFileContentAddScene;
    private final VerifiedMethodCallSite animationFileContentDeleteScene;
    private final VerifiedMethodCallSite animationFileContentSceneDocs;
    private final VerifiedMethodCallSite animationRawScenes;
    private final VerifiedMethodCallSite animationResourceManager;
    private final VerifiedMethodCallSite animationScenes;
    private final VerifiedMethodCallSite attrFValueData;
    private final VerifiedMethodCallSite attrActive;
    private final VerifiedMethodCallSite attrEditable;
    private final VerifiedMethodCallSite attrGuid;
    private final VerifiedMethodCallSite attrId;
    private final VerifiedMethodCallSite attrKeyFrames;
    private final VerifiedMethodCallSite attrName;
    private final VerifiedMethodCallSite attrValue;
    private final VerifiedMethodCallSite bezierPointNext;
    private final VerifiedMethodCallSite bezierPointPrev;
    private final VerifiedMethodCallSite csizeHeight;
    private final VerifiedMethodCallSite csizeWidth;
    private final VerifiedMethodCallSite effectManagerEffects;
    private final VerifiedMethodCallSite effectSceneTrackAttrFrameNo;
    private final VerifiedMethodCallSite effectAttrs;
    private final VerifiedMethodCallSite effectId;
    private final VerifiedMethodCallSite guidValue;
    private final VerifiedMethodCallSite idValue;
    private final VerifiedMethodCallSite ldColorAlpha01;
    private final VerifiedMethodCallSite ldColorBlue01;
    private final VerifiedMethodCallSite ldColorGreen01;
    private final VerifiedMethodCallSite ldColorRed01;
    private final VerifiedMethodCallSite modelSourceGuid;
    private final VerifiedMethodCallSite movieInfoDuration;
    private final VerifiedMethodCallSite movieInfoFps;
    private final VerifiedMethodCallSite movieInfoHeight;
    private final VerifiedMethodCallSite movieInfoLoopMotion;
    private final VerifiedMethodCallSite movieInfoStartFrame;
    private final VerifiedMethodCallSite movieInfoWidth;
    private final VerifiedMethodCallSite movieInfoWorkspaceEnd;
    private final VerifiedMethodCallSite movieInfoWorkspaceStart;
    private final VerifiedMethodCallSite mutableSequenceCurveType;
    private final VerifiedMethodCallSite mutableSequencePoint;
    private final VerifiedMethodCallSite resourceDataCustomName;
    private final VerifiedMethodCallSite resourceDataIsValid;
    private final VerifiedMethodCallSite resourceDataName;
    private final VerifiedMethodCallSite resourceDataPath;
    private final VerifiedMethodCallSite resourceDataRename;
    private final VerifiedMethodCallSite resourceDataResourceRef;
    private final VerifiedMethodCallSite resourceEntryGuid;
    private final VerifiedMethodCallSite resourceEntryParent;
    private final VerifiedMethodCallSite resourceFileSetSrcFile;
    private final VerifiedMethodCallSite resourceGroupAddEntry;
    private final VerifiedMethodCallSite resourceGroupAddRef;
    private final VerifiedMethodCallSite resourceGroupChildren;
    private final VerifiedMethodCallSite resourceGroupName;
    private final VerifiedMethodCallSite resourceGroupRemoveEntry;
    private final VerifiedMethodCallSite resourceGroupSetName;
    private final VerifiedMethodCallSite resourceLinkedModelReload;
    private final VerifiedMethodCallSite resourceManagerGetResourceFor;
    private final VerifiedMethodCallSite resourceManagerRootGroup;
    private final VerifiedMethodCallSite resourceManagerUpdateMap;
    private final VerifiedMethodCallSite resourceRefIsAvailable;
    private final VerifiedMethodCallSite resourceRefIsValid;
    private final VerifiedMethodCallSite resourceRefReload;
    private final VerifiedMethodCallSite resourceRefSrcFile;
    private final VerifiedMethodCallSite resourceRefUsers;
    private final VerifiedMethodCallSite resourceReloadContextCreate;
    private final VerifiedMethodCallSite sceneDocumentResetAllViewContext;
    private final VerifiedMethodCallSite sceneDocumentSceneSource;
    private final VerifiedMethodCallSite sceneDocumentUpdateModified;
    private final VerifiedMethodCallSite sceneSourceDeepCopy;
    private final VerifiedMethodCallSite sceneSourceGuid;
    private final VerifiedMethodCallSite sceneSourceMarker;
    private final VerifiedMethodCallSite sceneSourceMovieInfo;
    private final VerifiedMethodCallSite sceneSourceRootTrack;
    private final VerifiedMethodCallSite sceneSourceSceneName;
    private final VerifiedMethodCallSite sceneSourceSetGuid;
    private final VerifiedMethodCallSite sceneSourceSetSceneName;
    private final VerifiedMethodCallSite sceneSourceTag;
    private final VerifiedMethodCallSite textLayerCap;
    private final VerifiedMethodCallSite textLayerDrawColor;
    private final VerifiedMethodCallSite textLayerFillColor;
    private final VerifiedMethodCallSite textLayerFont;
    private final VerifiedMethodCallSite textLayerFontSize;
    private final VerifiedMethodCallSite textLayerJoin;
    private final VerifiedMethodCallSite textLayerLineFeed;
    private final VerifiedMethodCallSite textLayerMiterLimit;
    private final VerifiedMethodCallSite textLayerStrokeWidth;
    private final VerifiedMethodCallSite textLayerText;
    private final VerifiedMethodCallSite textLayerTextAlign;
    private final VerifiedMethodCallSite textLayerVerticalLine;
    private final VerifiedMethodCallSite trackGroupChildren;
    private final VerifiedMethodCallSite trackGuideImageCreate;
    private final VerifiedMethodCallSite trackImageCreate;
    private final VerifiedMethodCallSite trackModelModel;
    private final VerifiedMethodCallSite trackModelResetModel;
    private final VerifiedMethodCallSite trackModelResourceRef;
    private final VerifiedMethodCallSite trackSceneCreate;
    private final VerifiedMethodCallSite trackSceneResourceSceneDuration;
    private final VerifiedMethodCallSite trackSceneResourceSceneEndFrame;
    private final VerifiedMethodCallSite trackSceneResourceSceneGuid;
    private final VerifiedMethodCallSite trackSceneResourceSceneSize;
    private final VerifiedMethodCallSite trackSceneResourceSceneStartFrame;
    private final VerifiedMethodCallSite trackSceneSceneTrackEffect;
    private final VerifiedMethodCallSite trackSceneTimeRemapRangeMax;
    private final VerifiedMethodCallSite trackSceneTimeRemapRangeMin;
    private final VerifiedMethodCallSite trackSceneTimeRemapped;
    private final VerifiedMethodCallSite trackSceneWorkAreaReferenced;
    private final VerifiedMethodCallSite trackSoundCreate;
    private final VerifiedMethodCallSite trackSourceDuration;
    private final VerifiedMethodCallSite trackSourceEditable;
    private final VerifiedMethodCallSite trackSourceEffectManager;
    private final VerifiedMethodCallSite trackSourceGuid;
    private final VerifiedMethodCallSite trackSourceKeyFrames;
    private final VerifiedMethodCallSite trackSourceMute;
    private final VerifiedMethodCallSite trackSourceName;
    private final VerifiedMethodCallSite trackSourceRepeat;
    private final VerifiedMethodCallSite trackSourceStart;
    private final VerifiedMethodCallSite trackSourceUserData;
    private final VerifiedMethodCallSite trackSourceVisible;
    private final VerifiedMethodCallSite trackTextCreate;
    private final VerifiedMethodCallSite trackTextTextLayer;
    private final VerifiedMethodCallSite vector2X;
    private final VerifiedMethodCallSite vector2Y;
    private final VerifiedFieldHandle resourceReloadContextCompanionStaticField;

    private final VerifiedConstructorCallSite newTrackSceneCreate;
    private final VerifiedConstructorCallSite newTrackImageCreate;
    private final VerifiedConstructorCallSite newTrackGuideImageCreate;
    private final VerifiedConstructorCallSite newTrackTextCreate;
    private final VerifiedConstructorCallSite newTrackSoundCreate;

    TimelineAnimationCallSites(final VerifiedCallSiteBundle bundle) {
        this.newTrackSceneCreate = bundle.bindConstructorOptional("cubism.editor-model.track-scene.create");
        this.newTrackImageCreate = bundle.bindConstructorOptional("cubism.editor-model.track-image.create");
        this.newTrackGuideImageCreate = bundle.bindConstructorOptional("cubism.editor-model.track-guide-image.create");
        this.newTrackTextCreate = bundle.bindConstructorOptional("cubism.editor-model.track-text.create");
        this.newTrackSoundCreate = bundle.bindConstructorOptional("cubism.editor-model.track-sound.create");
        this.attrFClass = bundle.bindClassOptional("cubism.editor-model.attr-f.class");
        this.attrIClass = bundle.bindClassOptional("cubism.editor-model.attr-i.class");
        this.attrPtClass = bundle.bindClassOptional("cubism.editor-model.attr-pt.class");
        this.attrClass = bundle.bindClassOptional("cubism.editor-model.attr.class");
        this.bezierPointClass = bundle.bindClassOptional("cubism.editor-model.bezier-point.class");
        this.effectManagerClass = bundle.bindClassOptional("cubism.editor-model.effect-manager.class");
        this.effectParameterClass = bundle.bindClassOptional("cubism.editor-model.effect-parameter.class");
        this.effectPartsVisibleClass = bundle.bindClassOptional("cubism.editor-model.effect-parts-visible.class");
        this.effectSceneTrackClass = bundle.bindClassOptional("cubism.editor-model.effect-scene-track.class");
        this.effectClass = bundle.bindClassOptional("cubism.editor-model.effect.class");
        this.ldColorClass = bundle.bindClassOptional("cubism.editor-model.ld-color.class");
        this.movieInfoClass = bundle.bindClassOptional("cubism.editor-model.movie-info.class");
        this.mutableSequenceClass = bundle.bindClassOptional("cubism.editor-model.mutable-sequence.class");
        this.resourceDataClass = bundle.bindClassOptional("cubism.editor-model.resource-data.class");
        this.resourceFileClass = bundle.bindClassOptional("cubism.editor-model.resource-file.class");
        this.resourceGroupClass = bundle.bindClassOptional("cubism.editor-model.resource-group.class");
        this.resourceLinkedGuideImagesClass =
                bundle.bindClassOptional("cubism.editor-model.resource-linked-guide-images.class");
        this.resourceLinkedImageClass = bundle.bindClassOptional("cubism.editor-model.resource-linked-image.class");
        this.resourceLinkedMoc3Class = bundle.bindClassOptional("cubism.editor-model.resource-linked-moc3.class");
        this.resourceLinkedModelClass = bundle.bindClassOptional("cubism.editor-model.resource-linked-model.class");
        this.resourceLinkedQtCloneClass =
                bundle.bindClassOptional("cubism.editor-model.resource-linked-qt-clone.class");
        this.resourceLinkedSoundClass = bundle.bindClassOptional("cubism.editor-model.resource-linked-sound.class");
        this.sceneDocumentClass = bundle.bindClassOptional("cubism.editor-model.scene-document.class");
        this.sceneSourceClass = bundle.bindClassOptional("cubism.editor-model.scene-source.class");
        this.trackGroupClass = bundle.bindClassOptional("cubism.editor-model.track-group.class");
        this.trackGuideImageClass = bundle.bindClassOptional("cubism.editor-model.track-guide-image.class");
        this.trackImageClass = bundle.bindClassOptional("cubism.editor-model.track-image.class");
        this.trackMoc3Class = bundle.bindClassOptional("cubism.editor-model.track-moc3.class");
        this.trackModelClass = bundle.bindClassOptional("cubism.editor-model.track-model.class");
        this.trackSceneClass = bundle.bindClassOptional("cubism.editor-model.track-scene.class");
        this.trackSoundClass = bundle.bindClassOptional("cubism.editor-model.track-sound.class");
        this.trackSourceClass = bundle.bindClassOptional("cubism.editor-model.track-source.class");
        this.trackTextClass = bundle.bindClassOptional("cubism.editor-model.track-text.class");
        this.vector2Class = bundle.bindClassOptional("cubism.editor-model.vector2.class");
        this.newAnimationTemplateDataCreate =
                bundle.bindConstructorOptional("cubism.editor-model.animation-template-data.create");
        this.newAttrIdCreate = bundle.bindConstructorOptional("cubism.editor-model.attr-id.create");
        this.newCarrayListCreate = bundle.bindConstructorOptional("cubism.editor-model.carray-list.create");
        this.newColorCreate = bundle.bindConstructorOptional("cubism.editor-model.color.create");
        this.newEffectGuideImageDefaultCreate =
                bundle.bindConstructorOptional("cubism.editor-model.effect-guide-image-default.create");
        this.newEvalFlagsCreate = bundle.bindConstructorOptional("cubism.editor-model.eval-flags.create");
        this.newLambdaUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.lambda-undo.create");
        this.newLdColorCreateRgba = bundle.bindConstructorOptional("cubism.editor-model.ld-color.create-rgba");
        this.newParamControllableGuidCreate =
                bundle.bindConstructorOptional("cubism.editor-model.param-controllable-guid.create");
        this.newResourceGroupCreate = bundle.bindConstructorOptional("cubism.editor-model.resource-group.create");
        this.newResourceLinkedGuideImagesCreate =
                bundle.bindConstructorOptional("cubism.editor-model.resource-linked-guide-images.create");
        this.newResourceLinkedGuideImagesCreateEmpty =
                bundle.bindConstructorOptional("cubism.editor-model.resource-linked-guide-images.create-empty");
        this.newResourceLinkedImageCreate =
                bundle.bindConstructorOptional("cubism.editor-model.resource-linked-image.create");
        this.newResourceLinkedMoc3Create =
                bundle.bindConstructorOptional("cubism.editor-model.resource-linked-moc3.create");
        this.newResourceLinkedModelCreate =
                bundle.bindConstructorOptional("cubism.editor-model.resource-linked-model.create");
        this.newResourceLinkedSoundCreate =
                bundle.bindConstructorOptional("cubism.editor-model.resource-linked-sound.create");
        this.newSceneGuidCreate = bundle.bindConstructorOptional("cubism.editor-model.scene-guid.create");
        this.newSceneGuidFromString = bundle.bindConstructorOptional("cubism.editor-model.scene-guid.from-string");
        this.newSceneHandlerCreate = bundle.bindConstructorOptional("cubism.editor-model.scene-handler.create");
        this.newSceneSourceCreate = bundle.bindConstructorOptional("cubism.editor-model.scene-source.create");
        this.newSelectedAttrRowInfoCreate =
                bundle.bindConstructorOptional("cubism.editor-model.selected-attr-row-info.create");
        this.newSimpleUndoCreate = bundle.bindConstructorOptional("cubism.editor-model.simple-undo.create");
        this.newTrackGroupCreate = bundle.bindConstructorOptional("cubism.editor-model.track-group.create");
        this.newTrackGuidCreate = bundle.bindConstructorOptional("cubism.editor-model.track-guid.create");
        this.newTrackGuidFromUuid = bundle.bindConstructorOptional("cubism.editor-model.track-guid.from-uuid");
        this.newTrackMoc3Create = bundle.bindConstructorOptional("cubism.editor-model.track-moc3.create");
        this.newTrackModelCreate = bundle.bindConstructorOptional("cubism.editor-model.track-model.create");
        this.newVectorCreate = bundle.bindConstructorOptional("cubism.editor-model.vector.create");
        this.newVector2Create = bundle.bindConstructorOptional("cubism.editor-model.vector2.create");
        this.animationFileContentAddScene = bundle.bindOptional("cubism.editor-model.animation-file-content.add-scene");
        this.animationFileContentDeleteScene =
                bundle.bindOptional("cubism.editor-model.animation-file-content.delete-scene");
        this.animationFileContentSceneDocs =
                bundle.bindOptional("cubism.editor-model.animation-file-content.scene-docs");
        this.animationRawScenes = bundle.bindOptional("cubism.editor-model.animation.raw-scenes");
        this.animationResourceManager = bundle.bindOptional("cubism.editor-model.animation.resource-manager");
        this.animationScenes = bundle.bindOptional("cubism.editor-model.animation.scenes");
        this.attrFValueData = bundle.bindOptional("cubism.editor-model.attr-f.value-data");
        this.attrActive = bundle.bindOptional("cubism.editor-model.attr.active");
        this.attrEditable = bundle.bindOptional("cubism.editor-model.attr.editable");
        this.attrGuid = bundle.bindOptional("cubism.editor-model.attr.guid");
        this.attrId = bundle.bindOptional("cubism.editor-model.attr.id");
        this.attrKeyFrames = bundle.bindOptional("cubism.editor-model.attr.key-frames");
        this.attrName = bundle.bindOptional("cubism.editor-model.attr.name");
        this.attrValue = bundle.bindOptional("cubism.editor-model.attr.value");
        this.bezierPointNext = bundle.bindOptional("cubism.editor-model.bezier-point.next");
        this.bezierPointPrev = bundle.bindOptional("cubism.editor-model.bezier-point.prev");
        this.csizeHeight = bundle.bindOptional("cubism.editor-model.csize.height");
        this.csizeWidth = bundle.bindOptional("cubism.editor-model.csize.width");
        this.effectManagerEffects = bundle.bindOptional("cubism.editor-model.effect-manager.effects");
        this.effectSceneTrackAttrFrameNo = bundle.bindOptional("cubism.editor-model.effect-scene-track.attr-frame-no");
        this.effectAttrs = bundle.bindOptional("cubism.editor-model.effect.attrs");
        this.effectId = bundle.bindOptional("cubism.editor-model.effect.id");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.ldColorAlpha01 = bundle.bindOptional("cubism.editor-model.ld-color.alpha01");
        this.ldColorBlue01 = bundle.bindOptional("cubism.editor-model.ld-color.blue01");
        this.ldColorGreen01 = bundle.bindOptional("cubism.editor-model.ld-color.green01");
        this.ldColorRed01 = bundle.bindOptional("cubism.editor-model.ld-color.red01");
        this.modelSourceGuid = bundle.bindOptional("cubism.editor-model.model-source.guid");
        this.movieInfoDuration = bundle.bindOptional("cubism.editor-model.movie-info.duration");
        this.movieInfoFps = bundle.bindOptional("cubism.editor-model.movie-info.fps");
        this.movieInfoHeight = bundle.bindOptional("cubism.editor-model.movie-info.height");
        this.movieInfoLoopMotion = bundle.bindOptional("cubism.editor-model.movie-info.loop-motion");
        this.movieInfoStartFrame = bundle.bindOptional("cubism.editor-model.movie-info.start-frame");
        this.movieInfoWidth = bundle.bindOptional("cubism.editor-model.movie-info.width");
        this.movieInfoWorkspaceEnd = bundle.bindOptional("cubism.editor-model.movie-info.workspace-end");
        this.movieInfoWorkspaceStart = bundle.bindOptional("cubism.editor-model.movie-info.workspace-start");
        this.mutableSequenceCurveType = bundle.bindOptional("cubism.editor-model.mutable-sequence.curve-type");
        this.mutableSequencePoint = bundle.bindOptional("cubism.editor-model.mutable-sequence.point");
        this.resourceDataCustomName = bundle.bindOptional("cubism.editor-model.resource-data.custom-name");
        this.resourceDataIsValid = bundle.bindOptional("cubism.editor-model.resource-data.is-valid");
        this.resourceDataName = bundle.bindOptional("cubism.editor-model.resource-data.name");
        this.resourceDataPath = bundle.bindOptional("cubism.editor-model.resource-data.path");
        this.resourceDataRename = bundle.bindOptional("cubism.editor-model.resource-data.rename");
        this.resourceDataResourceRef = bundle.bindOptional("cubism.editor-model.resource-data.resource-ref");
        this.resourceEntryGuid = bundle.bindOptional("cubism.editor-model.resource-entry.guid");
        this.resourceEntryParent = bundle.bindOptional("cubism.editor-model.resource-entry.parent");
        this.resourceFileSetSrcFile = bundle.bindOptional("cubism.editor-model.resource-file.set-src-file");
        this.resourceGroupAddEntry = bundle.bindOptional("cubism.editor-model.resource-group.add-entry");
        this.resourceGroupAddRef = bundle.bindOptional("cubism.editor-model.resource-group.add-ref");
        this.resourceGroupChildren = bundle.bindOptional("cubism.editor-model.resource-group.children");
        this.resourceGroupName = bundle.bindOptional("cubism.editor-model.resource-group.name");
        this.resourceGroupRemoveEntry = bundle.bindOptional("cubism.editor-model.resource-group.remove-entry");
        this.resourceGroupSetName = bundle.bindOptional("cubism.editor-model.resource-group.set-name");
        this.resourceLinkedModelReload = bundle.bindOptional("cubism.editor-model.resource-linked-model.reload");
        this.resourceManagerGetResourceFor =
                bundle.bindOptional("cubism.editor-model.resource-manager.get-resource-for");
        this.resourceManagerRootGroup = bundle.bindOptional("cubism.editor-model.resource-manager.root-group");
        this.resourceManagerUpdateMap = bundle.bindOptional("cubism.editor-model.resource-manager.update-map");
        this.resourceRefIsAvailable = bundle.bindOptional("cubism.editor-model.resource-ref.is-available");
        this.resourceRefIsValid = bundle.bindOptional("cubism.editor-model.resource-ref.is-valid");
        this.resourceRefReload = bundle.bindOptional("cubism.editor-model.resource-ref.reload");
        this.resourceRefSrcFile = bundle.bindOptional("cubism.editor-model.resource-ref.src-file");
        this.resourceRefUsers = bundle.bindOptional("cubism.editor-model.resource-ref.users");
        this.resourceReloadContextCreate = bundle.bindOptional("cubism.editor-model.resource-reload-context.create");
        this.sceneDocumentResetAllViewContext =
                bundle.bindOptional("cubism.editor-model.scene-document.reset-all-view-context");
        this.sceneDocumentSceneSource = bundle.bindOptional("cubism.editor-model.scene-document.scene-source");
        this.sceneDocumentUpdateModified = bundle.bindOptional("cubism.editor-model.scene-document.update-modified");
        this.sceneSourceDeepCopy = bundle.bindOptional("cubism.editor-model.scene-source.deep-copy");
        this.sceneSourceGuid = bundle.bindOptional("cubism.editor-model.scene-source.guid");
        this.sceneSourceMarker = bundle.bindOptional("cubism.editor-model.scene-source.marker");
        this.sceneSourceMovieInfo = bundle.bindOptional("cubism.editor-model.scene-source.movie-info");
        this.sceneSourceRootTrack = bundle.bindOptional("cubism.editor-model.scene-source.root-track");
        this.sceneSourceSceneName = bundle.bindOptional("cubism.editor-model.scene-source.scene-name");
        this.sceneSourceSetGuid = bundle.bindOptional("cubism.editor-model.scene-source.set-guid");
        this.sceneSourceSetSceneName = bundle.bindOptional("cubism.editor-model.scene-source.set-scene-name");
        this.sceneSourceTag = bundle.bindOptional("cubism.editor-model.scene-source.tag");
        this.textLayerCap = bundle.bindOptional("cubism.editor-model.text-layer.cap");
        this.textLayerDrawColor = bundle.bindOptional("cubism.editor-model.text-layer.draw-color");
        this.textLayerFillColor = bundle.bindOptional("cubism.editor-model.text-layer.fill-color");
        this.textLayerFont = bundle.bindOptional("cubism.editor-model.text-layer.font");
        this.textLayerFontSize = bundle.bindOptional("cubism.editor-model.text-layer.font-size");
        this.textLayerJoin = bundle.bindOptional("cubism.editor-model.text-layer.join");
        this.textLayerLineFeed = bundle.bindOptional("cubism.editor-model.text-layer.line-feed");
        this.textLayerMiterLimit = bundle.bindOptional("cubism.editor-model.text-layer.miter-limit");
        this.textLayerStrokeWidth = bundle.bindOptional("cubism.editor-model.text-layer.stroke-width");
        this.textLayerText = bundle.bindOptional("cubism.editor-model.text-layer.text");
        this.textLayerTextAlign = bundle.bindOptional("cubism.editor-model.text-layer.text-align");
        this.textLayerVerticalLine = bundle.bindOptional("cubism.editor-model.text-layer.vertical-line");
        this.trackGroupChildren = bundle.bindOptional("cubism.editor-model.track-group.children");
        this.trackGuideImageCreate = bundle.bindOptional("cubism.editor-model.track-guide-image.create");
        this.trackImageCreate = bundle.bindOptional("cubism.editor-model.track-image.create");
        this.trackModelModel = bundle.bindOptional("cubism.editor-model.track-model.model");
        this.trackModelResetModel = bundle.bindOptional("cubism.editor-model.track-model.reset-model");
        this.trackModelResourceRef = bundle.bindOptional("cubism.editor-model.track-model.resource-ref");
        this.trackSceneCreate = bundle.bindOptional("cubism.editor-model.track-scene.create");
        this.trackSceneResourceSceneDuration =
                bundle.bindOptional("cubism.editor-model.track-scene.resource-scene-duration");
        this.trackSceneResourceSceneEndFrame =
                bundle.bindOptional("cubism.editor-model.track-scene.resource-scene-end-frame");
        this.trackSceneResourceSceneGuid = bundle.bindOptional("cubism.editor-model.track-scene.resource-scene-guid");
        this.trackSceneResourceSceneSize = bundle.bindOptional("cubism.editor-model.track-scene.resource-scene-size");
        this.trackSceneResourceSceneStartFrame =
                bundle.bindOptional("cubism.editor-model.track-scene.resource-scene-start-frame");
        this.trackSceneSceneTrackEffect = bundle.bindOptional("cubism.editor-model.track-scene.scene-track-effect");
        this.trackSceneTimeRemapRangeMax = bundle.bindOptional("cubism.editor-model.track-scene.time-remap-range-max");
        this.trackSceneTimeRemapRangeMin = bundle.bindOptional("cubism.editor-model.track-scene.time-remap-range-min");
        this.trackSceneTimeRemapped = bundle.bindOptional("cubism.editor-model.track-scene.time-remapped");
        this.trackSceneWorkAreaReferenced = bundle.bindOptional("cubism.editor-model.track-scene.work-area-referenced");
        this.trackSoundCreate = bundle.bindOptional("cubism.editor-model.track-sound.create");
        this.trackSourceDuration = bundle.bindOptional("cubism.editor-model.track-source.duration");
        this.trackSourceEditable = bundle.bindOptional("cubism.editor-model.track-source.editable");
        this.trackSourceEffectManager = bundle.bindOptional("cubism.editor-model.track-source.effect-manager");
        this.trackSourceGuid = bundle.bindOptional("cubism.editor-model.track-source.guid");
        this.trackSourceKeyFrames = bundle.bindOptional("cubism.editor-model.track-source.key-frames");
        this.trackSourceMute = bundle.bindOptional("cubism.editor-model.track-source.mute");
        this.trackSourceName = bundle.bindOptional("cubism.editor-model.track-source.name");
        this.trackSourceRepeat = bundle.bindOptional("cubism.editor-model.track-source.repeat");
        this.trackSourceStart = bundle.bindOptional("cubism.editor-model.track-source.start");
        this.trackSourceUserData = bundle.bindOptional("cubism.editor-model.track-source.user-data");
        this.trackSourceVisible = bundle.bindOptional("cubism.editor-model.track-source.visible");
        this.trackTextCreate = bundle.bindOptional("cubism.editor-model.track-text.create");
        this.trackTextTextLayer = bundle.bindOptional("cubism.editor-model.track-text.text-layer");
        this.vector2X = bundle.bindOptional("cubism.editor-model.vector2.x");
        this.vector2Y = bundle.bindOptional("cubism.editor-model.vector2.y");
        this.resourceReloadContextCompanionStaticField =
                bundle.bindStaticFieldOptional("cubism.editor-model.resource-reload-context.companion");
    }

    VerifiedClassCheck attrFClass() {
        return EditorTimelineCallSites.require(attrFClass, "cubism.editor-model.attr-f.class");
    }

    VerifiedClassCheck attrIClass() {
        return EditorTimelineCallSites.require(attrIClass, "cubism.editor-model.attr-i.class");
    }

    VerifiedClassCheck attrPtClass() {
        return EditorTimelineCallSites.require(attrPtClass, "cubism.editor-model.attr-pt.class");
    }

    VerifiedClassCheck attrClass() {
        return EditorTimelineCallSites.require(attrClass, "cubism.editor-model.attr.class");
    }

    VerifiedClassCheck bezierPointClass() {
        return EditorTimelineCallSites.require(bezierPointClass, "cubism.editor-model.bezier-point.class");
    }

    VerifiedClassCheck effectManagerClass() {
        return EditorTimelineCallSites.require(effectManagerClass, "cubism.editor-model.effect-manager.class");
    }

    VerifiedClassCheck effectParameterClass() {
        return EditorTimelineCallSites.require(effectParameterClass, "cubism.editor-model.effect-parameter.class");
    }

    VerifiedClassCheck effectPartsVisibleClass() {
        return EditorTimelineCallSites.require(
                effectPartsVisibleClass, "cubism.editor-model.effect-parts-visible.class");
    }

    VerifiedClassCheck effectSceneTrackClass() {
        return EditorTimelineCallSites.require(effectSceneTrackClass, "cubism.editor-model.effect-scene-track.class");
    }

    VerifiedClassCheck effectClass() {
        return EditorTimelineCallSites.require(effectClass, "cubism.editor-model.effect.class");
    }

    VerifiedClassCheck ldColorClass() {
        return EditorTimelineCallSites.require(ldColorClass, "cubism.editor-model.ld-color.class");
    }

    VerifiedClassCheck movieInfoClass() {
        return EditorTimelineCallSites.require(movieInfoClass, "cubism.editor-model.movie-info.class");
    }

    VerifiedClassCheck mutableSequenceClass() {
        return EditorTimelineCallSites.require(mutableSequenceClass, "cubism.editor-model.mutable-sequence.class");
    }

    VerifiedClassCheck resourceDataClass() {
        return EditorTimelineCallSites.require(resourceDataClass, "cubism.editor-model.resource-data.class");
    }

    VerifiedClassCheck resourceFileClass() {
        return EditorTimelineCallSites.require(resourceFileClass, "cubism.editor-model.resource-file.class");
    }

    VerifiedClassCheck resourceGroupClass() {
        return EditorTimelineCallSites.require(resourceGroupClass, "cubism.editor-model.resource-group.class");
    }

    VerifiedClassCheck resourceLinkedGuideImagesClass() {
        return EditorTimelineCallSites.require(
                resourceLinkedGuideImagesClass, "cubism.editor-model.resource-linked-guide-images.class");
    }

    VerifiedClassCheck resourceLinkedImageClass() {
        return EditorTimelineCallSites.require(
                resourceLinkedImageClass, "cubism.editor-model.resource-linked-image.class");
    }

    VerifiedClassCheck resourceLinkedMoc3Class() {
        return EditorTimelineCallSites.require(
                resourceLinkedMoc3Class, "cubism.editor-model.resource-linked-moc3.class");
    }

    VerifiedClassCheck resourceLinkedModelClass() {
        return EditorTimelineCallSites.require(
                resourceLinkedModelClass, "cubism.editor-model.resource-linked-model.class");
    }

    VerifiedClassCheck resourceLinkedQtCloneClass() {
        return EditorTimelineCallSites.require(
                resourceLinkedQtCloneClass, "cubism.editor-model.resource-linked-qt-clone.class");
    }

    VerifiedClassCheck resourceLinkedSoundClass() {
        return EditorTimelineCallSites.require(
                resourceLinkedSoundClass, "cubism.editor-model.resource-linked-sound.class");
    }

    VerifiedClassCheck sceneDocumentClass() {
        return EditorTimelineCallSites.require(sceneDocumentClass, "cubism.editor-model.scene-document.class");
    }

    VerifiedClassCheck sceneSourceClass() {
        return EditorTimelineCallSites.require(sceneSourceClass, "cubism.editor-model.scene-source.class");
    }

    VerifiedClassCheck trackGroupClass() {
        return EditorTimelineCallSites.require(trackGroupClass, "cubism.editor-model.track-group.class");
    }

    VerifiedClassCheck trackGuideImageClass() {
        return EditorTimelineCallSites.require(trackGuideImageClass, "cubism.editor-model.track-guide-image.class");
    }

    VerifiedClassCheck trackImageClass() {
        return EditorTimelineCallSites.require(trackImageClass, "cubism.editor-model.track-image.class");
    }

    VerifiedClassCheck trackMoc3Class() {
        return EditorTimelineCallSites.require(trackMoc3Class, "cubism.editor-model.track-moc3.class");
    }

    VerifiedClassCheck trackModelClass() {
        return EditorTimelineCallSites.require(trackModelClass, "cubism.editor-model.track-model.class");
    }

    VerifiedClassCheck trackSceneClass() {
        return EditorTimelineCallSites.require(trackSceneClass, "cubism.editor-model.track-scene.class");
    }

    VerifiedClassCheck trackSoundClass() {
        return EditorTimelineCallSites.require(trackSoundClass, "cubism.editor-model.track-sound.class");
    }

    VerifiedClassCheck trackSourceClass() {
        return EditorTimelineCallSites.require(trackSourceClass, "cubism.editor-model.track-source.class");
    }

    VerifiedClassCheck trackTextClass() {
        return EditorTimelineCallSites.require(trackTextClass, "cubism.editor-model.track-text.class");
    }

    VerifiedClassCheck vector2Class() {
        return EditorTimelineCallSites.require(vector2Class, "cubism.editor-model.vector2.class");
    }

    VerifiedConstructorCallSite newAnimationTemplateDataCreate() {
        return EditorTimelineCallSites.require(
                newAnimationTemplateDataCreate, "cubism.editor-model.animation-template-data.create");
    }

    VerifiedConstructorCallSite newAttrIdCreate() {
        return EditorTimelineCallSites.require(newAttrIdCreate, "cubism.editor-model.attr-id.create");
    }

    VerifiedConstructorCallSite newCarrayListCreate() {
        return EditorTimelineCallSites.require(newCarrayListCreate, "cubism.editor-model.carray-list.create");
    }

    VerifiedConstructorCallSite newColorCreate() {
        return EditorTimelineCallSites.require(newColorCreate, "cubism.editor-model.color.create");
    }

    VerifiedConstructorCallSite newEffectGuideImageDefaultCreate() {
        return EditorTimelineCallSites.require(
                newEffectGuideImageDefaultCreate, "cubism.editor-model.effect-guide-image-default.create");
    }

    VerifiedConstructorCallSite newEvalFlagsCreate() {
        return EditorTimelineCallSites.require(newEvalFlagsCreate, "cubism.editor-model.eval-flags.create");
    }

    VerifiedConstructorCallSite newLambdaUndoCreate() {
        return EditorTimelineCallSites.require(newLambdaUndoCreate, "cubism.editor-model.lambda-undo.create");
    }

    VerifiedConstructorCallSite newLdColorCreateRgba() {
        return EditorTimelineCallSites.require(newLdColorCreateRgba, "cubism.editor-model.ld-color.create-rgba");
    }

    VerifiedConstructorCallSite newParamControllableGuidCreate() {
        return EditorTimelineCallSites.require(
                newParamControllableGuidCreate, "cubism.editor-model.param-controllable-guid.create");
    }

    VerifiedConstructorCallSite newResourceGroupCreate() {
        return EditorTimelineCallSites.require(newResourceGroupCreate, "cubism.editor-model.resource-group.create");
    }

    VerifiedConstructorCallSite newResourceLinkedGuideImagesCreate() {
        return EditorTimelineCallSites.require(
                newResourceLinkedGuideImagesCreate, "cubism.editor-model.resource-linked-guide-images.create");
    }

    VerifiedConstructorCallSite newResourceLinkedGuideImagesCreateEmpty() {
        return EditorTimelineCallSites.require(
                newResourceLinkedGuideImagesCreateEmpty,
                "cubism.editor-model.resource-linked-guide-images.create-empty");
    }

    VerifiedConstructorCallSite newResourceLinkedImageCreate() {
        return EditorTimelineCallSites.require(
                newResourceLinkedImageCreate, "cubism.editor-model.resource-linked-image.create");
    }

    VerifiedConstructorCallSite newResourceLinkedMoc3Create() {
        return EditorTimelineCallSites.require(
                newResourceLinkedMoc3Create, "cubism.editor-model.resource-linked-moc3.create");
    }

    VerifiedConstructorCallSite newResourceLinkedModelCreate() {
        return EditorTimelineCallSites.require(
                newResourceLinkedModelCreate, "cubism.editor-model.resource-linked-model.create");
    }

    VerifiedConstructorCallSite newResourceLinkedSoundCreate() {
        return EditorTimelineCallSites.require(
                newResourceLinkedSoundCreate, "cubism.editor-model.resource-linked-sound.create");
    }

    VerifiedConstructorCallSite newSceneGuidCreate() {
        return EditorTimelineCallSites.require(newSceneGuidCreate, "cubism.editor-model.scene-guid.create");
    }

    VerifiedConstructorCallSite newSceneGuidFromString() {
        return EditorTimelineCallSites.require(newSceneGuidFromString, "cubism.editor-model.scene-guid.from-string");
    }

    VerifiedConstructorCallSite newSceneHandlerCreate() {
        return EditorTimelineCallSites.require(newSceneHandlerCreate, "cubism.editor-model.scene-handler.create");
    }

    VerifiedConstructorCallSite newSceneSourceCreate() {
        return EditorTimelineCallSites.require(newSceneSourceCreate, "cubism.editor-model.scene-source.create");
    }

    VerifiedConstructorCallSite newSelectedAttrRowInfoCreate() {
        return EditorTimelineCallSites.require(
                newSelectedAttrRowInfoCreate, "cubism.editor-model.selected-attr-row-info.create");
    }

    VerifiedConstructorCallSite newSimpleUndoCreate() {
        return EditorTimelineCallSites.require(newSimpleUndoCreate, "cubism.editor-model.simple-undo.create");
    }

    VerifiedConstructorCallSite newTrackGroupCreate() {
        return EditorTimelineCallSites.require(newTrackGroupCreate, "cubism.editor-model.track-group.create");
    }

    VerifiedConstructorCallSite newTrackGuidCreate() {
        return EditorTimelineCallSites.require(newTrackGuidCreate, "cubism.editor-model.track-guid.create");
    }

    VerifiedConstructorCallSite newTrackGuidFromUuid() {
        return EditorTimelineCallSites.require(newTrackGuidFromUuid, "cubism.editor-model.track-guid.from-uuid");
    }

    VerifiedConstructorCallSite newTrackMoc3Create() {
        return EditorTimelineCallSites.require(newTrackMoc3Create, "cubism.editor-model.track-moc3.create");
    }

    VerifiedConstructorCallSite newTrackModelCreate() {
        return EditorTimelineCallSites.require(newTrackModelCreate, "cubism.editor-model.track-model.create");
    }

    VerifiedConstructorCallSite newVectorCreate() {
        return EditorTimelineCallSites.require(newVectorCreate, "cubism.editor-model.vector.create");
    }

    VerifiedConstructorCallSite newVector2Create() {
        return EditorTimelineCallSites.require(newVector2Create, "cubism.editor-model.vector2.create");
    }

    VerifiedMethodCallSite animationFileContentAddScene() {
        return EditorTimelineCallSites.require(
                animationFileContentAddScene, "cubism.editor-model.animation-file-content.add-scene");
    }

    VerifiedMethodCallSite animationFileContentDeleteScene() {
        return EditorTimelineCallSites.require(
                animationFileContentDeleteScene, "cubism.editor-model.animation-file-content.delete-scene");
    }

    VerifiedMethodCallSite animationFileContentSceneDocs() {
        return EditorTimelineCallSites.require(
                animationFileContentSceneDocs, "cubism.editor-model.animation-file-content.scene-docs");
    }

    VerifiedMethodCallSite animationRawScenes() {
        return EditorTimelineCallSites.require(animationRawScenes, "cubism.editor-model.animation.raw-scenes");
    }

    VerifiedMethodCallSite animationResourceManager() {
        return EditorTimelineCallSites.require(
                animationResourceManager, "cubism.editor-model.animation.resource-manager");
    }

    VerifiedMethodCallSite animationScenes() {
        return EditorTimelineCallSites.require(animationScenes, "cubism.editor-model.animation.scenes");
    }

    VerifiedMethodCallSite attrFValueData() {
        return EditorTimelineCallSites.require(attrFValueData, "cubism.editor-model.attr-f.value-data");
    }

    VerifiedMethodCallSite attrActive() {
        return EditorTimelineCallSites.require(attrActive, "cubism.editor-model.attr.active");
    }

    VerifiedMethodCallSite attrEditable() {
        return EditorTimelineCallSites.require(attrEditable, "cubism.editor-model.attr.editable");
    }

    VerifiedMethodCallSite attrGuid() {
        return EditorTimelineCallSites.require(attrGuid, "cubism.editor-model.attr.guid");
    }

    VerifiedMethodCallSite attrId() {
        return EditorTimelineCallSites.require(attrId, "cubism.editor-model.attr.id");
    }

    VerifiedMethodCallSite attrKeyFrames() {
        return EditorTimelineCallSites.require(attrKeyFrames, "cubism.editor-model.attr.key-frames");
    }

    VerifiedMethodCallSite attrName() {
        return EditorTimelineCallSites.require(attrName, "cubism.editor-model.attr.name");
    }

    VerifiedMethodCallSite attrValue() {
        return EditorTimelineCallSites.require(attrValue, "cubism.editor-model.attr.value");
    }

    VerifiedMethodCallSite bezierPointNext() {
        return EditorTimelineCallSites.require(bezierPointNext, "cubism.editor-model.bezier-point.next");
    }

    VerifiedMethodCallSite bezierPointPrev() {
        return EditorTimelineCallSites.require(bezierPointPrev, "cubism.editor-model.bezier-point.prev");
    }

    VerifiedMethodCallSite csizeHeight() {
        return EditorTimelineCallSites.require(csizeHeight, "cubism.editor-model.csize.height");
    }

    VerifiedMethodCallSite csizeWidth() {
        return EditorTimelineCallSites.require(csizeWidth, "cubism.editor-model.csize.width");
    }

    VerifiedMethodCallSite effectManagerEffects() {
        return EditorTimelineCallSites.require(effectManagerEffects, "cubism.editor-model.effect-manager.effects");
    }

    VerifiedMethodCallSite effectSceneTrackAttrFrameNo() {
        return EditorTimelineCallSites.require(
                effectSceneTrackAttrFrameNo, "cubism.editor-model.effect-scene-track.attr-frame-no");
    }

    VerifiedMethodCallSite effectAttrs() {
        return EditorTimelineCallSites.require(effectAttrs, "cubism.editor-model.effect.attrs");
    }

    VerifiedMethodCallSite effectId() {
        return EditorTimelineCallSites.require(effectId, "cubism.editor-model.effect.id");
    }

    VerifiedMethodCallSite guidValue() {
        return EditorTimelineCallSites.require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idValue() {
        return EditorTimelineCallSites.require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite ldColorAlpha01() {
        return EditorTimelineCallSites.require(ldColorAlpha01, "cubism.editor-model.ld-color.alpha01");
    }

    VerifiedMethodCallSite ldColorBlue01() {
        return EditorTimelineCallSites.require(ldColorBlue01, "cubism.editor-model.ld-color.blue01");
    }

    VerifiedMethodCallSite ldColorGreen01() {
        return EditorTimelineCallSites.require(ldColorGreen01, "cubism.editor-model.ld-color.green01");
    }

    VerifiedMethodCallSite ldColorRed01() {
        return EditorTimelineCallSites.require(ldColorRed01, "cubism.editor-model.ld-color.red01");
    }

    VerifiedMethodCallSite modelSourceGuid() {
        return EditorTimelineCallSites.require(modelSourceGuid, "cubism.editor-model.model-source.guid");
    }

    VerifiedMethodCallSite movieInfoDuration() {
        return EditorTimelineCallSites.require(movieInfoDuration, "cubism.editor-model.movie-info.duration");
    }

    VerifiedMethodCallSite movieInfoFps() {
        return EditorTimelineCallSites.require(movieInfoFps, "cubism.editor-model.movie-info.fps");
    }

    VerifiedMethodCallSite movieInfoHeight() {
        return EditorTimelineCallSites.require(movieInfoHeight, "cubism.editor-model.movie-info.height");
    }

    VerifiedMethodCallSite movieInfoLoopMotion() {
        return EditorTimelineCallSites.require(movieInfoLoopMotion, "cubism.editor-model.movie-info.loop-motion");
    }

    VerifiedMethodCallSite movieInfoStartFrame() {
        return EditorTimelineCallSites.require(movieInfoStartFrame, "cubism.editor-model.movie-info.start-frame");
    }

    VerifiedMethodCallSite movieInfoWidth() {
        return EditorTimelineCallSites.require(movieInfoWidth, "cubism.editor-model.movie-info.width");
    }

    VerifiedMethodCallSite movieInfoWorkspaceEnd() {
        return EditorTimelineCallSites.require(movieInfoWorkspaceEnd, "cubism.editor-model.movie-info.workspace-end");
    }

    VerifiedMethodCallSite movieInfoWorkspaceStart() {
        return EditorTimelineCallSites.require(
                movieInfoWorkspaceStart, "cubism.editor-model.movie-info.workspace-start");
    }

    VerifiedMethodCallSite mutableSequenceCurveType() {
        return EditorTimelineCallSites.require(
                mutableSequenceCurveType, "cubism.editor-model.mutable-sequence.curve-type");
    }

    VerifiedMethodCallSite mutableSequencePoint() {
        return EditorTimelineCallSites.require(mutableSequencePoint, "cubism.editor-model.mutable-sequence.point");
    }

    VerifiedMethodCallSite resourceDataCustomName() {
        return EditorTimelineCallSites.require(resourceDataCustomName, "cubism.editor-model.resource-data.custom-name");
    }

    VerifiedMethodCallSite resourceDataIsValid() {
        return EditorTimelineCallSites.require(resourceDataIsValid, "cubism.editor-model.resource-data.is-valid");
    }

    VerifiedMethodCallSite resourceDataName() {
        return EditorTimelineCallSites.require(resourceDataName, "cubism.editor-model.resource-data.name");
    }

    VerifiedMethodCallSite resourceDataPath() {
        return EditorTimelineCallSites.require(resourceDataPath, "cubism.editor-model.resource-data.path");
    }

    VerifiedMethodCallSite resourceDataRename() {
        return EditorTimelineCallSites.require(resourceDataRename, "cubism.editor-model.resource-data.rename");
    }

    VerifiedMethodCallSite resourceDataResourceRef() {
        return EditorTimelineCallSites.require(
                resourceDataResourceRef, "cubism.editor-model.resource-data.resource-ref");
    }

    VerifiedMethodCallSite resourceEntryGuid() {
        return EditorTimelineCallSites.require(resourceEntryGuid, "cubism.editor-model.resource-entry.guid");
    }

    VerifiedMethodCallSite resourceEntryParent() {
        return EditorTimelineCallSites.require(resourceEntryParent, "cubism.editor-model.resource-entry.parent");
    }

    VerifiedMethodCallSite resourceFileSetSrcFile() {
        return EditorTimelineCallSites.require(
                resourceFileSetSrcFile, "cubism.editor-model.resource-file.set-src-file");
    }

    VerifiedMethodCallSite resourceGroupAddEntry() {
        return EditorTimelineCallSites.require(resourceGroupAddEntry, "cubism.editor-model.resource-group.add-entry");
    }

    VerifiedMethodCallSite resourceGroupAddRef() {
        return EditorTimelineCallSites.require(resourceGroupAddRef, "cubism.editor-model.resource-group.add-ref");
    }

    VerifiedMethodCallSite resourceGroupChildren() {
        return EditorTimelineCallSites.require(resourceGroupChildren, "cubism.editor-model.resource-group.children");
    }

    VerifiedMethodCallSite resourceGroupName() {
        return EditorTimelineCallSites.require(resourceGroupName, "cubism.editor-model.resource-group.name");
    }

    VerifiedMethodCallSite resourceGroupRemoveEntry() {
        return EditorTimelineCallSites.require(
                resourceGroupRemoveEntry, "cubism.editor-model.resource-group.remove-entry");
    }

    VerifiedMethodCallSite resourceGroupSetName() {
        return EditorTimelineCallSites.require(resourceGroupSetName, "cubism.editor-model.resource-group.set-name");
    }

    VerifiedMethodCallSite resourceLinkedModelReload() {
        return EditorTimelineCallSites.require(
                resourceLinkedModelReload, "cubism.editor-model.resource-linked-model.reload");
    }

    VerifiedMethodCallSite resourceManagerGetResourceFor() {
        return EditorTimelineCallSites.require(
                resourceManagerGetResourceFor, "cubism.editor-model.resource-manager.get-resource-for");
    }

    VerifiedMethodCallSite resourceManagerRootGroup() {
        return EditorTimelineCallSites.require(
                resourceManagerRootGroup, "cubism.editor-model.resource-manager.root-group");
    }

    VerifiedMethodCallSite resourceManagerUpdateMap() {
        return EditorTimelineCallSites.require(
                resourceManagerUpdateMap, "cubism.editor-model.resource-manager.update-map");
    }

    VerifiedMethodCallSite resourceRefIsAvailable() {
        return EditorTimelineCallSites.require(resourceRefIsAvailable, "cubism.editor-model.resource-ref.is-available");
    }

    VerifiedMethodCallSite resourceRefIsValid() {
        return EditorTimelineCallSites.require(resourceRefIsValid, "cubism.editor-model.resource-ref.is-valid");
    }

    VerifiedMethodCallSite resourceRefReload() {
        return EditorTimelineCallSites.require(resourceRefReload, "cubism.editor-model.resource-ref.reload");
    }

    VerifiedMethodCallSite resourceRefSrcFile() {
        return EditorTimelineCallSites.require(resourceRefSrcFile, "cubism.editor-model.resource-ref.src-file");
    }

    VerifiedMethodCallSite resourceRefUsers() {
        return EditorTimelineCallSites.require(resourceRefUsers, "cubism.editor-model.resource-ref.users");
    }

    VerifiedMethodCallSite resourceReloadContextCreate() {
        return EditorTimelineCallSites.require(
                resourceReloadContextCreate, "cubism.editor-model.resource-reload-context.create");
    }

    VerifiedMethodCallSite sceneDocumentResetAllViewContext() {
        return EditorTimelineCallSites.require(
                sceneDocumentResetAllViewContext, "cubism.editor-model.scene-document.reset-all-view-context");
    }

    VerifiedMethodCallSite sceneDocumentSceneSource() {
        return EditorTimelineCallSites.require(
                sceneDocumentSceneSource, "cubism.editor-model.scene-document.scene-source");
    }

    VerifiedMethodCallSite sceneDocumentUpdateModified() {
        return EditorTimelineCallSites.require(
                sceneDocumentUpdateModified, "cubism.editor-model.scene-document.update-modified");
    }

    VerifiedMethodCallSite sceneSourceDeepCopy() {
        return EditorTimelineCallSites.require(sceneSourceDeepCopy, "cubism.editor-model.scene-source.deep-copy");
    }

    VerifiedMethodCallSite sceneSourceGuid() {
        return EditorTimelineCallSites.require(sceneSourceGuid, "cubism.editor-model.scene-source.guid");
    }

    VerifiedMethodCallSite sceneSourceMarker() {
        return EditorTimelineCallSites.require(sceneSourceMarker, "cubism.editor-model.scene-source.marker");
    }

    VerifiedMethodCallSite sceneSourceMovieInfo() {
        return EditorTimelineCallSites.require(sceneSourceMovieInfo, "cubism.editor-model.scene-source.movie-info");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return EditorTimelineCallSites.require(sceneSourceRootTrack, "cubism.editor-model.scene-source.root-track");
    }

    VerifiedMethodCallSite sceneSourceSceneName() {
        return EditorTimelineCallSites.require(sceneSourceSceneName, "cubism.editor-model.scene-source.scene-name");
    }

    VerifiedMethodCallSite sceneSourceSetGuid() {
        return EditorTimelineCallSites.require(sceneSourceSetGuid, "cubism.editor-model.scene-source.set-guid");
    }

    VerifiedMethodCallSite sceneSourceSetSceneName() {
        return EditorTimelineCallSites.require(
                sceneSourceSetSceneName, "cubism.editor-model.scene-source.set-scene-name");
    }

    VerifiedMethodCallSite sceneSourceTag() {
        return EditorTimelineCallSites.require(sceneSourceTag, "cubism.editor-model.scene-source.tag");
    }

    VerifiedMethodCallSite textLayerCap() {
        return EditorTimelineCallSites.require(textLayerCap, "cubism.editor-model.text-layer.cap");
    }

    VerifiedMethodCallSite textLayerDrawColor() {
        return EditorTimelineCallSites.require(textLayerDrawColor, "cubism.editor-model.text-layer.draw-color");
    }

    VerifiedMethodCallSite textLayerFillColor() {
        return EditorTimelineCallSites.require(textLayerFillColor, "cubism.editor-model.text-layer.fill-color");
    }

    VerifiedMethodCallSite textLayerFont() {
        return EditorTimelineCallSites.require(textLayerFont, "cubism.editor-model.text-layer.font");
    }

    VerifiedMethodCallSite textLayerFontSize() {
        return EditorTimelineCallSites.require(textLayerFontSize, "cubism.editor-model.text-layer.font-size");
    }

    VerifiedMethodCallSite textLayerJoin() {
        return EditorTimelineCallSites.require(textLayerJoin, "cubism.editor-model.text-layer.join");
    }

    VerifiedMethodCallSite textLayerLineFeed() {
        return EditorTimelineCallSites.require(textLayerLineFeed, "cubism.editor-model.text-layer.line-feed");
    }

    VerifiedMethodCallSite textLayerMiterLimit() {
        return EditorTimelineCallSites.require(textLayerMiterLimit, "cubism.editor-model.text-layer.miter-limit");
    }

    VerifiedMethodCallSite textLayerStrokeWidth() {
        return EditorTimelineCallSites.require(textLayerStrokeWidth, "cubism.editor-model.text-layer.stroke-width");
    }

    VerifiedMethodCallSite textLayerText() {
        return EditorTimelineCallSites.require(textLayerText, "cubism.editor-model.text-layer.text");
    }

    VerifiedMethodCallSite textLayerTextAlign() {
        return EditorTimelineCallSites.require(textLayerTextAlign, "cubism.editor-model.text-layer.text-align");
    }

    VerifiedMethodCallSite textLayerVerticalLine() {
        return EditorTimelineCallSites.require(textLayerVerticalLine, "cubism.editor-model.text-layer.vertical-line");
    }

    VerifiedMethodCallSite trackGroupChildren() {
        return EditorTimelineCallSites.require(trackGroupChildren, "cubism.editor-model.track-group.children");
    }

    VerifiedMethodCallSite trackGuideImageCreate() {
        return EditorTimelineCallSites.require(trackGuideImageCreate, "cubism.editor-model.track-guide-image.create");
    }

    VerifiedMethodCallSite trackImageCreate() {
        return EditorTimelineCallSites.require(trackImageCreate, "cubism.editor-model.track-image.create");
    }

    VerifiedMethodCallSite trackModelModel() {
        return EditorTimelineCallSites.require(trackModelModel, "cubism.editor-model.track-model.model");
    }

    VerifiedMethodCallSite trackModelResetModel() {
        return EditorTimelineCallSites.require(trackModelResetModel, "cubism.editor-model.track-model.reset-model");
    }

    VerifiedMethodCallSite trackModelResourceRef() {
        return EditorTimelineCallSites.require(trackModelResourceRef, "cubism.editor-model.track-model.resource-ref");
    }

    VerifiedMethodCallSite trackSceneCreate() {
        return EditorTimelineCallSites.require(trackSceneCreate, "cubism.editor-model.track-scene.create");
    }

    VerifiedMethodCallSite trackSceneResourceSceneDuration() {
        return EditorTimelineCallSites.require(
                trackSceneResourceSceneDuration, "cubism.editor-model.track-scene.resource-scene-duration");
    }

    VerifiedMethodCallSite trackSceneResourceSceneEndFrame() {
        return EditorTimelineCallSites.require(
                trackSceneResourceSceneEndFrame, "cubism.editor-model.track-scene.resource-scene-end-frame");
    }

    VerifiedMethodCallSite trackSceneResourceSceneGuid() {
        return EditorTimelineCallSites.require(
                trackSceneResourceSceneGuid, "cubism.editor-model.track-scene.resource-scene-guid");
    }

    VerifiedMethodCallSite trackSceneResourceSceneSize() {
        return EditorTimelineCallSites.require(
                trackSceneResourceSceneSize, "cubism.editor-model.track-scene.resource-scene-size");
    }

    VerifiedMethodCallSite trackSceneResourceSceneStartFrame() {
        return EditorTimelineCallSites.require(
                trackSceneResourceSceneStartFrame, "cubism.editor-model.track-scene.resource-scene-start-frame");
    }

    VerifiedMethodCallSite trackSceneSceneTrackEffect() {
        return EditorTimelineCallSites.require(
                trackSceneSceneTrackEffect, "cubism.editor-model.track-scene.scene-track-effect");
    }

    VerifiedMethodCallSite trackSceneTimeRemapRangeMax() {
        return EditorTimelineCallSites.require(
                trackSceneTimeRemapRangeMax, "cubism.editor-model.track-scene.time-remap-range-max");
    }

    VerifiedMethodCallSite trackSceneTimeRemapRangeMin() {
        return EditorTimelineCallSites.require(
                trackSceneTimeRemapRangeMin, "cubism.editor-model.track-scene.time-remap-range-min");
    }

    VerifiedMethodCallSite trackSceneTimeRemapped() {
        return EditorTimelineCallSites.require(trackSceneTimeRemapped, "cubism.editor-model.track-scene.time-remapped");
    }

    VerifiedMethodCallSite trackSceneWorkAreaReferenced() {
        return EditorTimelineCallSites.require(
                trackSceneWorkAreaReferenced, "cubism.editor-model.track-scene.work-area-referenced");
    }

    VerifiedMethodCallSite trackSoundCreate() {
        return EditorTimelineCallSites.require(trackSoundCreate, "cubism.editor-model.track-sound.create");
    }

    VerifiedMethodCallSite trackSourceDuration() {
        return EditorTimelineCallSites.require(trackSourceDuration, "cubism.editor-model.track-source.duration");
    }

    VerifiedMethodCallSite trackSourceEditable() {
        return EditorTimelineCallSites.require(trackSourceEditable, "cubism.editor-model.track-source.editable");
    }

    VerifiedMethodCallSite trackSourceEffectManager() {
        return EditorTimelineCallSites.require(
                trackSourceEffectManager, "cubism.editor-model.track-source.effect-manager");
    }

    VerifiedMethodCallSite trackSourceGuid() {
        return EditorTimelineCallSites.require(trackSourceGuid, "cubism.editor-model.track-source.guid");
    }

    VerifiedMethodCallSite trackSourceKeyFrames() {
        return EditorTimelineCallSites.require(trackSourceKeyFrames, "cubism.editor-model.track-source.key-frames");
    }

    VerifiedMethodCallSite trackSourceMute() {
        return EditorTimelineCallSites.require(trackSourceMute, "cubism.editor-model.track-source.mute");
    }

    VerifiedMethodCallSite trackSourceName() {
        return EditorTimelineCallSites.require(trackSourceName, "cubism.editor-model.track-source.name");
    }

    VerifiedMethodCallSite trackSourceRepeat() {
        return EditorTimelineCallSites.require(trackSourceRepeat, "cubism.editor-model.track-source.repeat");
    }

    VerifiedMethodCallSite trackSourceStart() {
        return EditorTimelineCallSites.require(trackSourceStart, "cubism.editor-model.track-source.start");
    }

    VerifiedMethodCallSite trackSourceUserData() {
        return EditorTimelineCallSites.require(trackSourceUserData, "cubism.editor-model.track-source.user-data");
    }

    VerifiedMethodCallSite trackSourceVisible() {
        return EditorTimelineCallSites.require(trackSourceVisible, "cubism.editor-model.track-source.visible");
    }

    VerifiedMethodCallSite trackTextCreate() {
        return EditorTimelineCallSites.require(trackTextCreate, "cubism.editor-model.track-text.create");
    }

    VerifiedMethodCallSite trackTextTextLayer() {
        return EditorTimelineCallSites.require(trackTextTextLayer, "cubism.editor-model.track-text.text-layer");
    }

    VerifiedMethodCallSite vector2X() {
        return EditorTimelineCallSites.require(vector2X, "cubism.editor-model.vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return EditorTimelineCallSites.require(vector2Y, "cubism.editor-model.vector2.y");
    }

    VerifiedFieldHandle resourceReloadContextCompanionStaticField() {
        return EditorTimelineCallSites.require(
                resourceReloadContextCompanionStaticField, "cubism.editor-model.resource-reload-context.companion");
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.animation-file-content.add-scene" -> animationFileContentAddScene();
            case "cubism.editor-model.animation-file-content.delete-scene" -> animationFileContentDeleteScene();
            case "cubism.editor-model.animation-file-content.scene-docs" -> animationFileContentSceneDocs();
            case "cubism.editor-model.animation.raw-scenes" -> animationRawScenes();
            case "cubism.editor-model.animation.resource-manager" -> animationResourceManager();
            case "cubism.editor-model.animation.scenes" -> animationScenes();
            case "cubism.editor-model.attr-f.value-data" -> attrFValueData();
            case "cubism.editor-model.attr.active" -> attrActive();
            case "cubism.editor-model.attr.editable" -> attrEditable();
            case "cubism.editor-model.attr.guid" -> attrGuid();
            case "cubism.editor-model.attr.id" -> attrId();
            case "cubism.editor-model.attr.key-frames" -> attrKeyFrames();
            case "cubism.editor-model.attr.name" -> attrName();
            case "cubism.editor-model.attr.value" -> attrValue();
            case "cubism.editor-model.bezier-point.next" -> bezierPointNext();
            case "cubism.editor-model.bezier-point.prev" -> bezierPointPrev();
            case "cubism.editor-model.csize.height" -> csizeHeight();
            case "cubism.editor-model.csize.width" -> csizeWidth();
            case "cubism.editor-model.effect-manager.effects" -> effectManagerEffects();
            case "cubism.editor-model.effect-scene-track.attr-frame-no" -> effectSceneTrackAttrFrameNo();
            case "cubism.editor-model.effect.attrs" -> effectAttrs();
            case "cubism.editor-model.effect.id" -> effectId();
            case "cubism.editor-model.guid.value" -> guidValue();
            case "cubism.editor-model.id.value" -> idValue();
            case "cubism.editor-model.ld-color.alpha01" -> ldColorAlpha01();
            case "cubism.editor-model.ld-color.blue01" -> ldColorBlue01();
            case "cubism.editor-model.ld-color.green01" -> ldColorGreen01();
            case "cubism.editor-model.ld-color.red01" -> ldColorRed01();
            case "cubism.editor-model.model-source.guid" -> modelSourceGuid();
            case "cubism.editor-model.movie-info.duration" -> movieInfoDuration();
            case "cubism.editor-model.movie-info.fps" -> movieInfoFps();
            case "cubism.editor-model.movie-info.height" -> movieInfoHeight();
            case "cubism.editor-model.movie-info.loop-motion" -> movieInfoLoopMotion();
            case "cubism.editor-model.movie-info.start-frame" -> movieInfoStartFrame();
            case "cubism.editor-model.movie-info.width" -> movieInfoWidth();
            case "cubism.editor-model.movie-info.workspace-end" -> movieInfoWorkspaceEnd();
            case "cubism.editor-model.movie-info.workspace-start" -> movieInfoWorkspaceStart();
            case "cubism.editor-model.mutable-sequence.curve-type" -> mutableSequenceCurveType();
            case "cubism.editor-model.mutable-sequence.point" -> mutableSequencePoint();
            case "cubism.editor-model.resource-data.custom-name" -> resourceDataCustomName();
            case "cubism.editor-model.resource-data.is-valid" -> resourceDataIsValid();
            case "cubism.editor-model.resource-data.name" -> resourceDataName();
            case "cubism.editor-model.resource-data.path" -> resourceDataPath();
            case "cubism.editor-model.resource-data.rename" -> resourceDataRename();
            case "cubism.editor-model.resource-data.resource-ref" -> resourceDataResourceRef();
            case "cubism.editor-model.resource-entry.guid" -> resourceEntryGuid();
            case "cubism.editor-model.resource-entry.parent" -> resourceEntryParent();
            case "cubism.editor-model.resource-file.set-src-file" -> resourceFileSetSrcFile();
            case "cubism.editor-model.resource-group.add-entry" -> resourceGroupAddEntry();
            case "cubism.editor-model.resource-group.add-ref" -> resourceGroupAddRef();
            case "cubism.editor-model.resource-group.children" -> resourceGroupChildren();
            case "cubism.editor-model.resource-group.name" -> resourceGroupName();
            case "cubism.editor-model.resource-group.remove-entry" -> resourceGroupRemoveEntry();
            case "cubism.editor-model.resource-group.set-name" -> resourceGroupSetName();
            case "cubism.editor-model.resource-linked-model.reload" -> resourceLinkedModelReload();
            case "cubism.editor-model.resource-manager.get-resource-for" -> resourceManagerGetResourceFor();
            case "cubism.editor-model.resource-manager.root-group" -> resourceManagerRootGroup();
            case "cubism.editor-model.resource-manager.update-map" -> resourceManagerUpdateMap();
            case "cubism.editor-model.resource-ref.is-available" -> resourceRefIsAvailable();
            case "cubism.editor-model.resource-ref.is-valid" -> resourceRefIsValid();
            case "cubism.editor-model.resource-ref.reload" -> resourceRefReload();
            case "cubism.editor-model.resource-ref.src-file" -> resourceRefSrcFile();
            case "cubism.editor-model.resource-ref.users" -> resourceRefUsers();
            case "cubism.editor-model.resource-reload-context.create" -> resourceReloadContextCreate();
            case "cubism.editor-model.scene-document.reset-all-view-context" -> sceneDocumentResetAllViewContext();
            case "cubism.editor-model.scene-document.scene-source" -> sceneDocumentSceneSource();
            case "cubism.editor-model.scene-document.update-modified" -> sceneDocumentUpdateModified();
            case "cubism.editor-model.scene-source.deep-copy" -> sceneSourceDeepCopy();
            case "cubism.editor-model.scene-source.guid" -> sceneSourceGuid();
            case "cubism.editor-model.scene-source.marker" -> sceneSourceMarker();
            case "cubism.editor-model.scene-source.movie-info" -> sceneSourceMovieInfo();
            case "cubism.editor-model.scene-source.root-track" -> sceneSourceRootTrack();
            case "cubism.editor-model.scene-source.scene-name" -> sceneSourceSceneName();
            case "cubism.editor-model.scene-source.set-guid" -> sceneSourceSetGuid();
            case "cubism.editor-model.scene-source.set-scene-name" -> sceneSourceSetSceneName();
            case "cubism.editor-model.scene-source.tag" -> sceneSourceTag();
            case "cubism.editor-model.text-layer.cap" -> textLayerCap();
            case "cubism.editor-model.text-layer.draw-color" -> textLayerDrawColor();
            case "cubism.editor-model.text-layer.fill-color" -> textLayerFillColor();
            case "cubism.editor-model.text-layer.font" -> textLayerFont();
            case "cubism.editor-model.text-layer.font-size" -> textLayerFontSize();
            case "cubism.editor-model.text-layer.join" -> textLayerJoin();
            case "cubism.editor-model.text-layer.line-feed" -> textLayerLineFeed();
            case "cubism.editor-model.text-layer.miter-limit" -> textLayerMiterLimit();
            case "cubism.editor-model.text-layer.stroke-width" -> textLayerStrokeWidth();
            case "cubism.editor-model.text-layer.text" -> textLayerText();
            case "cubism.editor-model.text-layer.text-align" -> textLayerTextAlign();
            case "cubism.editor-model.text-layer.vertical-line" -> textLayerVerticalLine();
            case "cubism.editor-model.track-group.children" -> trackGroupChildren();
            case "cubism.editor-model.track-guide-image.create" -> trackGuideImageCreate();
            case "cubism.editor-model.track-image.create" -> trackImageCreate();
            case "cubism.editor-model.track-model.model" -> trackModelModel();
            case "cubism.editor-model.track-model.reset-model" -> trackModelResetModel();
            case "cubism.editor-model.track-model.resource-ref" -> trackModelResourceRef();
            case "cubism.editor-model.track-scene.create" -> trackSceneCreate();
            case "cubism.editor-model.track-scene.resource-scene-duration" -> trackSceneResourceSceneDuration();
            case "cubism.editor-model.track-scene.resource-scene-end-frame" -> trackSceneResourceSceneEndFrame();
            case "cubism.editor-model.track-scene.resource-scene-guid" -> trackSceneResourceSceneGuid();
            case "cubism.editor-model.track-scene.resource-scene-size" -> trackSceneResourceSceneSize();
            case "cubism.editor-model.track-scene.resource-scene-start-frame" -> trackSceneResourceSceneStartFrame();
            case "cubism.editor-model.track-scene.scene-track-effect" -> trackSceneSceneTrackEffect();
            case "cubism.editor-model.track-scene.time-remap-range-max" -> trackSceneTimeRemapRangeMax();
            case "cubism.editor-model.track-scene.time-remap-range-min" -> trackSceneTimeRemapRangeMin();
            case "cubism.editor-model.track-scene.time-remapped" -> trackSceneTimeRemapped();
            case "cubism.editor-model.track-scene.work-area-referenced" -> trackSceneWorkAreaReferenced();
            case "cubism.editor-model.track-sound.create" -> trackSoundCreate();
            case "cubism.editor-model.track-source.duration" -> trackSourceDuration();
            case "cubism.editor-model.track-source.editable" -> trackSourceEditable();
            case "cubism.editor-model.track-source.effect-manager" -> trackSourceEffectManager();
            case "cubism.editor-model.track-source.guid" -> trackSourceGuid();
            case "cubism.editor-model.track-source.key-frames" -> trackSourceKeyFrames();
            case "cubism.editor-model.track-source.mute" -> trackSourceMute();
            case "cubism.editor-model.track-source.name" -> trackSourceName();
            case "cubism.editor-model.track-source.repeat" -> trackSourceRepeat();
            case "cubism.editor-model.track-source.start" -> trackSourceStart();
            case "cubism.editor-model.track-source.user-data" -> trackSourceUserData();
            case "cubism.editor-model.track-source.visible" -> trackSourceVisible();
            case "cubism.editor-model.track-text.create" -> trackTextCreate();
            case "cubism.editor-model.track-text.text-layer" -> trackTextTextLayer();
            case "cubism.editor-model.vector2.x" -> vector2X();
            case "cubism.editor-model.vector2.y" -> vector2Y();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported timeline method alias: " + alias,
                        null);
        };
    }

    VerifiedConstructorCallSite constructorByAlias(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.track-scene.create" ->
                EditorTimelineCallSites.require(newTrackSceneCreate, alias);
            case "cubism.editor-model.track-image.create" ->
                EditorTimelineCallSites.require(newTrackImageCreate, alias);
            case "cubism.editor-model.track-guide-image.create" ->
                EditorTimelineCallSites.require(newTrackGuideImageCreate, alias);
            case "cubism.editor-model.track-text.create" -> EditorTimelineCallSites.require(newTrackTextCreate, alias);
            case "cubism.editor-model.track-sound.create" ->
                EditorTimelineCallSites.require(newTrackSoundCreate, alias);
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported timeline constructor alias: " + alias,
                        null);
        };
    }

    VerifiedClassCheck classCheck(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.attr-f.class" -> attrFClass();
            case "cubism.editor-model.attr-i.class" -> attrIClass();
            case "cubism.editor-model.attr-pt.class" -> attrPtClass();
            case "cubism.editor-model.attr.class" -> attrClass();
            case "cubism.editor-model.bezier-point.class" -> bezierPointClass();
            case "cubism.editor-model.effect-manager.class" -> effectManagerClass();
            case "cubism.editor-model.effect-parameter.class" -> effectParameterClass();
            case "cubism.editor-model.effect-parts-visible.class" -> effectPartsVisibleClass();
            case "cubism.editor-model.effect-scene-track.class" -> effectSceneTrackClass();
            case "cubism.editor-model.effect.class" -> effectClass();
            case "cubism.editor-model.ld-color.class" -> ldColorClass();
            case "cubism.editor-model.movie-info.class" -> movieInfoClass();
            case "cubism.editor-model.mutable-sequence.class" -> mutableSequenceClass();
            case "cubism.editor-model.resource-data.class" -> resourceDataClass();
            case "cubism.editor-model.resource-file.class" -> resourceFileClass();
            case "cubism.editor-model.resource-group.class" -> resourceGroupClass();
            case "cubism.editor-model.resource-linked-guide-images.class" -> resourceLinkedGuideImagesClass();
            case "cubism.editor-model.resource-linked-image.class" -> resourceLinkedImageClass();
            case "cubism.editor-model.resource-linked-moc3.class" -> resourceLinkedMoc3Class();
            case "cubism.editor-model.resource-linked-model.class" -> resourceLinkedModelClass();
            case "cubism.editor-model.resource-linked-qt-clone.class" -> resourceLinkedQtCloneClass();
            case "cubism.editor-model.resource-linked-sound.class" -> resourceLinkedSoundClass();
            case "cubism.editor-model.scene-document.class" -> sceneDocumentClass();
            case "cubism.editor-model.scene-source.class" -> sceneSourceClass();
            case "cubism.editor-model.track-group.class" -> trackGroupClass();
            case "cubism.editor-model.track-guide-image.class" -> trackGuideImageClass();
            case "cubism.editor-model.track-image.class" -> trackImageClass();
            case "cubism.editor-model.track-moc3.class" -> trackMoc3Class();
            case "cubism.editor-model.track-model.class" -> trackModelClass();
            case "cubism.editor-model.track-scene.class" -> trackSceneClass();
            case "cubism.editor-model.track-sound.class" -> trackSoundClass();
            case "cubism.editor-model.track-source.class" -> trackSourceClass();
            case "cubism.editor-model.track-text.class" -> trackTextClass();
            case "cubism.editor-model.vector2.class" -> vector2Class();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported timeline class alias: " + alias,
                        null);
        };
    }
}
