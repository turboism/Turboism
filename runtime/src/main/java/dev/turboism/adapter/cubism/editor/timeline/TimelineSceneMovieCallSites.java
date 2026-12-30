package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Scene document, scene source, movie configuration, and geometry/color call sites for {@link EditorTimelineCallSites}.
 */
final class TimelineSceneMovieCallSites {

    final VerifiedMethodCallSite animationFileContentSceneDocs;
    final VerifiedClassCheck sceneDocumentClass;
    final VerifiedMethodCallSite sceneDocumentSceneSource;
    final VerifiedMethodCallSite sceneDocumentWidth;
    final VerifiedMethodCallSite sceneDocumentSetWidth;
    final VerifiedMethodCallSite sceneDocumentHeight;
    final VerifiedMethodCallSite sceneDocumentSetHeight;
    final VerifiedMethodCallSite animationFileContentCurrentSceneDoc;
    final VerifiedMethodCallSite vector2X;
    final VerifiedMethodCallSite vector2Y;
    final VerifiedClassCheck vector2Class;
    final VerifiedMethodCallSite guidValue;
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
    final VerifiedMethodCallSite sceneSourceMovieInfo;
    final VerifiedMethodCallSite sceneSourceRootTrack;
    final VerifiedMethodCallSite sceneSourceMarker;
    final VerifiedMethodCallSite sceneSourceSceneInstances;
    final VerifiedMethodCallSite sceneInstanceCurrentTime;
    final VerifiedMethodCallSite idValue;
    final VerifiedMethodCallSite sceneSourceGuid;
    final VerifiedMethodCallSite textLayerCreateSample;
    final VerifiedMethodCallSite textLayerSetText;
    final VerifiedMethodCallSite textLayerSetDirty;
    final VerifiedMethodCallSite textLayerText;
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
    final VerifiedMethodCallSite sceneInstanceRootTrack;
    final VerifiedClassCheck sceneInstanceClass;
    final VerifiedMethodCallSite sceneInstanceAllTracks;
    final VerifiedClassCheck animationFileContentClass;
    final VerifiedClassCheck movieInfoClass;
    final VerifiedClassCheck sceneSourceClass;
    final VerifiedClassCheck ldColorClass;
    final VerifiedClassCheck resourceManagerClass;
    final VerifiedClassCheck resourceGroupClass;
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

    TimelineSceneMovieCallSites(final VerifiedCallSiteBundle bundle) {
        this.animationFileContentSceneDocs =
                bundle.bindOptional("cubism.editor-model.animation-file-content.scene-docs");
        this.sceneDocumentClass = bundle.bindClassOptional("cubism.editor-model.scene-document.class");
        this.sceneDocumentSceneSource = bundle.bindOptional("cubism.editor-model.scene-document.scene-source");
        this.sceneDocumentWidth = bundle.bindOptional("cubism.editor-model.scene-document.width");
        this.sceneDocumentSetWidth = bundle.bindOptional("cubism.editor-model.scene-document.set-width");
        this.sceneDocumentHeight = bundle.bindOptional("cubism.editor-model.scene-document.height");
        this.sceneDocumentSetHeight = bundle.bindOptional("cubism.editor-model.scene-document.set-height");
        this.animationFileContentCurrentSceneDoc =
                bundle.bindOptional("cubism.editor-model.animation-file-content.current-scene-doc");
        this.vector2X = bundle.bindOptional("cubism.editor-model.vector2.x");
        this.vector2Y = bundle.bindOptional("cubism.editor-model.vector2.y");
        this.vector2Class = bundle.bindClassOptional("cubism.editor-model.vector2.class");
        this.guidValue = bundle.bindOptional("cubism.editor-model.guid.value");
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
        this.sceneSourceMovieInfo = bundle.bindOptional("cubism.editor-model.scene-source.movie-info");
        this.sceneSourceRootTrack = bundle.bindOptional("cubism.editor-model.scene-source.root-track");
        this.sceneSourceMarker = bundle.bindOptional("cubism.editor-model.scene-source.marker");
        this.sceneSourceSceneInstances = bundle.bindOptional("cubism.editor-model.scene-source.scene-instances");
        this.sceneInstanceCurrentTime = bundle.bindOptional("cubism.editor-model.scene-instance.current-time");
        this.idValue = bundle.bindOptional("cubism.editor-model.id.value");
        this.sceneSourceGuid = bundle.bindOptional("cubism.editor-model.scene-source.guid");
        this.textLayerCreateSample = bundle.bindStaticOptional("cubism.editor-model.text-layer.create-sample");
        this.textLayerSetText = bundle.bindOptional("cubism.editor-model.text-layer.set-text");
        this.textLayerSetDirty = bundle.bindOptional("cubism.editor-model.text-layer.set-dirty");
        this.textLayerText = bundle.bindOptional("cubism.editor-model.text-layer.text");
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
        this.sceneInstanceRootTrack = bundle.bindOptional("cubism.editor-model.scene-instance.root-track");
        this.sceneInstanceClass = bundle.bindClassOptional("cubism.editor-model.scene-instance.class");
        this.sceneInstanceAllTracks = bundle.bindOptional("cubism.editor-model.scene-instance.all-tracks");
        this.animationFileContentClass = bundle.bindClassOptional("cubism.editor-model.animation-file-content.class");
        this.movieInfoClass = bundle.bindClassOptional("cubism.editor-model.movie-info.class");
        this.sceneSourceClass = bundle.bindClassOptional("cubism.editor-model.scene-source.class");
        this.ldColorClass = bundle.bindClassOptional("cubism.editor-model.ld-color.class");
        this.resourceManagerClass = bundle.bindClassOptional("cubism.editor-model.resource-manager.class");
        this.resourceGroupClass = bundle.bindClassOptional("cubism.editor-model.resource-group.class");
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
    }

    VerifiedMethodCallSite animationFileContentSceneDocs() {
        return EditorTimelineCallSites.require(
                animationFileContentSceneDocs, "cubism.editor-model.animation-file-content.scene-docs");
    }

    VerifiedClassCheck sceneDocumentClass() {
        return EditorTimelineCallSites.require(sceneDocumentClass, "cubism.editor-model.scene-document.class");
    }

    VerifiedMethodCallSite sceneDocumentSceneSource() {
        return EditorTimelineCallSites.require(
                sceneDocumentSceneSource, "cubism.editor-model.scene-document.scene-source");
    }

    VerifiedMethodCallSite sceneDocumentWidth() {
        return EditorTimelineCallSites.require(sceneDocumentWidth, "cubism.editor-model.scene-document.width");
    }

    VerifiedMethodCallSite sceneDocumentSetWidth() {
        return EditorTimelineCallSites.require(sceneDocumentSetWidth, "cubism.editor-model.scene-document.set-width");
    }

    VerifiedMethodCallSite sceneDocumentHeight() {
        return EditorTimelineCallSites.require(sceneDocumentHeight, "cubism.editor-model.scene-document.height");
    }

    VerifiedMethodCallSite sceneDocumentSetHeight() {
        return EditorTimelineCallSites.require(sceneDocumentSetHeight, "cubism.editor-model.scene-document.set-height");
    }

    VerifiedMethodCallSite animationFileContentCurrentSceneDoc() {
        return EditorTimelineCallSites.require(
                animationFileContentCurrentSceneDoc, "cubism.editor-model.animation-file-content.current-scene-doc");
    }

    VerifiedMethodCallSite vector2X() {
        return EditorTimelineCallSites.require(vector2X, "cubism.editor-model.vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return EditorTimelineCallSites.require(vector2Y, "cubism.editor-model.vector2.y");
    }

    VerifiedClassCheck vector2Class() {
        return EditorTimelineCallSites.require(vector2Class, "cubism.editor-model.vector2.class");
    }

    VerifiedMethodCallSite guidValue() {
        return EditorTimelineCallSites.require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite sceneSourceSetSceneName() {
        return EditorTimelineCallSites.require(
                sceneSourceSetSceneName, "cubism.editor-model.scene-source.set-scene-name");
    }

    VerifiedMethodCallSite sceneSourceSceneName() {
        return EditorTimelineCallSites.require(sceneSourceSceneName, "cubism.editor-model.scene-source.scene-name");
    }

    VerifiedMethodCallSite sceneTimeFrame() {
        return EditorTimelineCallSites.require(sceneTimeFrame, "cubism.editor-model.scene-time.frame");
    }

    VerifiedMethodCallSite sceneTimeSetFrame() {
        return EditorTimelineCallSites.require(sceneTimeSetFrame, "cubism.editor-model.scene-time.set-frame");
    }

    VerifiedMethodCallSite animationFileContentSetCurrentSceneDoc() {
        return EditorTimelineCallSites.require(
                animationFileContentSetCurrentSceneDoc,
                "cubism.editor-model.animation-file-content.set-current-scene-doc");
    }

    VerifiedMethodCallSite sceneDocumentAnimation() {
        return EditorTimelineCallSites.require(sceneDocumentAnimation, "cubism.editor-model.scene-document.animation");
    }

    VerifiedMethodCallSite animationSetCurrentScene() {
        return EditorTimelineCallSites.require(
                animationSetCurrentScene, "cubism.editor-model.animation.set-current-scene");
    }

    VerifiedMethodCallSite sceneSourceDefaultCurveType() {
        return EditorTimelineCallSites.require(
                sceneSourceDefaultCurveType, "cubism.editor-model.scene-source.default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultCurveType() {
        return EditorTimelineCallSites.require(
                sceneSourceSetDefaultCurveType, "cubism.editor-model.scene-source.set-default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceDefaultPartCurveType() {
        return EditorTimelineCallSites.require(
                sceneSourceDefaultPartCurveType, "cubism.editor-model.scene-source.default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultPartCurveType() {
        return EditorTimelineCallSites.require(
                sceneSourceSetDefaultPartCurveType, "cubism.editor-model.scene-source.set-default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceLockMarker() {
        return EditorTimelineCallSites.require(sceneSourceLockMarker, "cubism.editor-model.scene-source.lock-marker");
    }

    VerifiedMethodCallSite sceneSourceSetLockMarker() {
        return EditorTimelineCallSites.require(
                sceneSourceSetLockMarker, "cubism.editor-model.scene-source.set-lock-marker");
    }

    VerifiedMethodCallSite sceneSourceFreezeMode() {
        return EditorTimelineCallSites.require(sceneSourceFreezeMode, "cubism.editor-model.scene-source.freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceSetFreezeMode() {
        return EditorTimelineCallSites.require(
                sceneSourceSetFreezeMode, "cubism.editor-model.scene-source.set-freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceFreezePos() {
        return EditorTimelineCallSites.require(sceneSourceFreezePos, "cubism.editor-model.scene-source.freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceSetFreezePos() {
        return EditorTimelineCallSites.require(
                sceneSourceSetFreezePos, "cubism.editor-model.scene-source.set-freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceFixAspect() {
        return EditorTimelineCallSites.require(sceneSourceFixAspect, "cubism.editor-model.scene-source.fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceSetFixAspect() {
        return EditorTimelineCallSites.require(
                sceneSourceSetFixAspect, "cubism.editor-model.scene-source.set-fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceExportMotionFile() {
        return EditorTimelineCallSites.require(
                sceneSourceExportMotionFile, "cubism.editor-model.scene-source.export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceSetExportMotionFile() {
        return EditorTimelineCallSites.require(
                sceneSourceSetExportMotionFile, "cubism.editor-model.scene-source.set-export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceLoopMotionEditAssist() {
        return EditorTimelineCallSites.require(
                sceneSourceLoopMotionEditAssist, "cubism.editor-model.scene-source.loop-motion-edit-assist");
    }

    VerifiedMethodCallSite sceneSourceSetLoopMotionEditAssist() {
        return EditorTimelineCallSites.require(
                sceneSourceSetLoopMotionEditAssist, "cubism.editor-model.scene-source.set-loop-motion-edit-assist");
    }

    VerifiedMethodCallSite movieInfoSetStartFrame() {
        return EditorTimelineCallSites.require(
                movieInfoSetStartFrame, "cubism.editor-model.movie-info.set-start-frame");
    }

    VerifiedMethodCallSite movieInfoStartFrame() {
        return EditorTimelineCallSites.require(movieInfoStartFrame, "cubism.editor-model.movie-info.start-frame");
    }

    VerifiedMethodCallSite movieInfoSetDuration() {
        return EditorTimelineCallSites.require(movieInfoSetDuration, "cubism.editor-model.movie-info.set-duration");
    }

    VerifiedMethodCallSite movieInfoDuration() {
        return EditorTimelineCallSites.require(movieInfoDuration, "cubism.editor-model.movie-info.duration");
    }

    VerifiedMethodCallSite movieInfoSetFps() {
        return EditorTimelineCallSites.require(movieInfoSetFps, "cubism.editor-model.movie-info.set-fps");
    }

    VerifiedMethodCallSite movieInfoFps() {
        return EditorTimelineCallSites.require(movieInfoFps, "cubism.editor-model.movie-info.fps");
    }

    VerifiedMethodCallSite movieInfoSetWidth() {
        return EditorTimelineCallSites.require(movieInfoSetWidth, "cubism.editor-model.movie-info.set-width");
    }

    VerifiedMethodCallSite movieInfoWidth() {
        return EditorTimelineCallSites.require(movieInfoWidth, "cubism.editor-model.movie-info.width");
    }

    VerifiedMethodCallSite movieInfoSetHeight() {
        return EditorTimelineCallSites.require(movieInfoSetHeight, "cubism.editor-model.movie-info.set-height");
    }

    VerifiedMethodCallSite movieInfoHeight() {
        return EditorTimelineCallSites.require(movieInfoHeight, "cubism.editor-model.movie-info.height");
    }

    VerifiedMethodCallSite movieInfoSetLoopMotion() {
        return EditorTimelineCallSites.require(
                movieInfoSetLoopMotion, "cubism.editor-model.movie-info.set-loop-motion");
    }

    VerifiedMethodCallSite movieInfoLoopMotion() {
        return EditorTimelineCallSites.require(movieInfoLoopMotion, "cubism.editor-model.movie-info.loop-motion");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceStart() {
        return EditorTimelineCallSites.require(
                movieInfoSetWorkspaceStart, "cubism.editor-model.movie-info.set-workspace-start");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceEnd() {
        return EditorTimelineCallSites.require(
                movieInfoSetWorkspaceEnd, "cubism.editor-model.movie-info.set-workspace-end");
    }

    VerifiedMethodCallSite movieInfoWorkspaceStart() {
        return EditorTimelineCallSites.require(
                movieInfoWorkspaceStart, "cubism.editor-model.movie-info.workspace-start");
    }

    VerifiedMethodCallSite movieInfoWorkspaceEnd() {
        return EditorTimelineCallSites.require(movieInfoWorkspaceEnd, "cubism.editor-model.movie-info.workspace-end");
    }

    VerifiedMethodCallSite movieInfoFadeInMsec() {
        return EditorTimelineCallSites.require(movieInfoFadeInMsec, "cubism.editor-model.movie-info.fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeInMsec() {
        return EditorTimelineCallSites.require(
                movieInfoSetFadeInMsec, "cubism.editor-model.movie-info.set-fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoFadeOutMsec() {
        return EditorTimelineCallSites.require(movieInfoFadeOutMsec, "cubism.editor-model.movie-info.fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeOutMsec() {
        return EditorTimelineCallSites.require(
                movieInfoSetFadeOutMsec, "cubism.editor-model.movie-info.set-fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoBezierRestricted() {
        return EditorTimelineCallSites.require(
                movieInfoBezierRestricted, "cubism.editor-model.movie-info.bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoSetBezierRestricted() {
        return EditorTimelineCallSites.require(
                movieInfoSetBezierRestricted, "cubism.editor-model.movie-info.set-bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoBackground() {
        return EditorTimelineCallSites.require(movieInfoBackground, "cubism.editor-model.movie-info.background");
    }

    VerifiedMethodCallSite movieInfoSetBackground() {
        return EditorTimelineCallSites.require(movieInfoSetBackground, "cubism.editor-model.movie-info.set-background");
    }

    VerifiedMethodCallSite movieInfoFrameIndexType() {
        return EditorTimelineCallSites.require(
                movieInfoFrameIndexType, "cubism.editor-model.movie-info.frame-index-type");
    }

    VerifiedMethodCallSite movieInfoSetFrameIndexType() {
        return EditorTimelineCallSites.require(
                movieInfoSetFrameIndexType, "cubism.editor-model.movie-info.set-frame-index-type");
    }

    VerifiedMethodCallSite movieInfoDurationLock() {
        return EditorTimelineCallSites.require(movieInfoDurationLock, "cubism.editor-model.movie-info.duration-lock");
    }

    VerifiedMethodCallSite movieInfoSetDurationLock() {
        return EditorTimelineCallSites.require(
                movieInfoSetDurationLock, "cubism.editor-model.movie-info.set-duration-lock");
    }

    VerifiedMethodCallSite sceneSourceTargetVersion() {
        return EditorTimelineCallSites.require(
                sceneSourceTargetVersion, "cubism.editor-model.scene-source.target-version");
    }

    VerifiedMethodCallSite sceneSourceSetTargetVersion() {
        return EditorTimelineCallSites.require(
                sceneSourceSetTargetVersion, "cubism.editor-model.scene-source.set-target-version");
    }

    VerifiedMethodCallSite animationTargetVersion() {
        return EditorTimelineCallSites.require(animationTargetVersion, "cubism.editor-model.animation.target-version");
    }

    VerifiedMethodCallSite animationSetTargetVersion() {
        return EditorTimelineCallSites.require(
                animationSetTargetVersion, "cubism.editor-model.animation.set-target-version");
    }

    VerifiedMethodCallSite animationSetSmoothCurveLegacyMode() {
        return EditorTimelineCallSites.require(
                animationSetSmoothCurveLegacyMode, "cubism.editor-model.animation.set-smooth-curve-legacy-mode");
    }

    VerifiedClassCheck colorClass() {
        return EditorTimelineCallSites.require(colorClass, "cubism.editor-model.color.class");
    }

    VerifiedMethodCallSite colorRed() {
        return EditorTimelineCallSites.require(colorRed, "cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite colorGreen() {
        return EditorTimelineCallSites.require(colorGreen, "cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorBlue() {
        return EditorTimelineCallSites.require(colorBlue, "cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorAlpha() {
        return EditorTimelineCallSites.require(colorAlpha, "cubism.editor-model.color.alpha");
    }

    VerifiedFieldHandle animTargetVersionUnselected() {
        return EditorTimelineCallSites.require(
                animTargetVersionUnselected, "cubism.editor-model.anim-target-version.unselected");
    }

    VerifiedFieldHandle animTargetVersionForMovie() {
        return EditorTimelineCallSites.require(
                animTargetVersionForMovie, "cubism.editor-model.anim-target-version.for-movie");
    }

    VerifiedFieldHandle animTargetVersionForUnitySdk() {
        return EditorTimelineCallSites.require(
                animTargetVersionForUnitySdk, "cubism.editor-model.anim-target-version.for-unity-sdk");
    }

    VerifiedFieldHandle animTargetVersionForSdk() {
        return EditorTimelineCallSites.require(
                animTargetVersionForSdk, "cubism.editor-model.anim-target-version.for-sdk");
    }

    VerifiedFieldHandle animTargetVersionForAePlugin() {
        return EditorTimelineCallSites.require(
                animTargetVersionForAePlugin, "cubism.editor-model.anim-target-version.for-ae-plugin");
    }

    VerifiedFieldHandle frameIndexTypeZeroIndex() {
        return EditorTimelineCallSites.require(
                frameIndexTypeZeroIndex, "cubism.editor-model.frame-index-type.zero-index");
    }

    VerifiedFieldHandle frameIndexTypeOneIndex() {
        return EditorTimelineCallSites.require(
                frameIndexTypeOneIndex, "cubism.editor-model.frame-index-type.one-index");
    }

    VerifiedMethodCallSite sceneSourceSetTag() {
        return EditorTimelineCallSites.require(sceneSourceSetTag, "cubism.editor-model.scene-source.set-tag");
    }

    VerifiedMethodCallSite sceneSourceTag() {
        return EditorTimelineCallSites.require(sceneSourceTag, "cubism.editor-model.scene-source.tag");
    }

    VerifiedMethodCallSite sceneSourceSetMarker() {
        return EditorTimelineCallSites.require(sceneSourceSetMarker, "cubism.editor-model.scene-source.set-marker");
    }

    VerifiedMethodCallSite sceneSourceMovieInfo() {
        return EditorTimelineCallSites.require(sceneSourceMovieInfo, "cubism.editor-model.scene-source.movie-info");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return EditorTimelineCallSites.require(sceneSourceRootTrack, "cubism.editor-model.scene-source.root-track");
    }

    VerifiedMethodCallSite sceneSourceMarker() {
        return EditorTimelineCallSites.require(sceneSourceMarker, "cubism.editor-model.scene-source.marker");
    }

    VerifiedMethodCallSite sceneSourceSceneInstances() {
        return EditorTimelineCallSites.require(
                sceneSourceSceneInstances, "cubism.editor-model.scene-source.scene-instances");
    }

    VerifiedMethodCallSite sceneInstanceCurrentTime() {
        return EditorTimelineCallSites.require(
                sceneInstanceCurrentTime, "cubism.editor-model.scene-instance.current-time");
    }

    VerifiedMethodCallSite idValue() {
        return EditorTimelineCallSites.require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite sceneSourceGuid() {
        return EditorTimelineCallSites.require(sceneSourceGuid, "cubism.editor-model.scene-source.guid");
    }

    VerifiedMethodCallSite textLayerCreateSample() {
        return EditorTimelineCallSites.require(textLayerCreateSample, "cubism.editor-model.text-layer.create-sample");
    }

    VerifiedMethodCallSite textLayerSetText() {
        return EditorTimelineCallSites.require(textLayerSetText, "cubism.editor-model.text-layer.set-text");
    }

    VerifiedMethodCallSite textLayerSetDirty() {
        return EditorTimelineCallSites.require(textLayerSetDirty, "cubism.editor-model.text-layer.set-dirty");
    }

    VerifiedMethodCallSite textLayerText() {
        return EditorTimelineCallSites.require(textLayerText, "cubism.editor-model.text-layer.text");
    }

    VerifiedMethodCallSite textLayerSetFontSize() {
        return EditorTimelineCallSites.require(textLayerSetFontSize, "cubism.editor-model.text-layer.set-font-size");
    }

    VerifiedMethodCallSite textLayerSetFont() {
        return EditorTimelineCallSites.require(textLayerSetFont, "cubism.editor-model.text-layer.set-font");
    }

    VerifiedMethodCallSite textLayerSetFillColor() {
        return EditorTimelineCallSites.require(textLayerSetFillColor, "cubism.editor-model.text-layer.set-fill-color");
    }

    VerifiedMethodCallSite textLayerSetDrawColor() {
        return EditorTimelineCallSites.require(textLayerSetDrawColor, "cubism.editor-model.text-layer.set-draw-color");
    }

    VerifiedMethodCallSite textLayerSetStrokeWidth() {
        return EditorTimelineCallSites.require(
                textLayerSetStrokeWidth, "cubism.editor-model.text-layer.set-stroke-width");
    }

    VerifiedMethodCallSite textLayerSetLineFeed() {
        return EditorTimelineCallSites.require(textLayerSetLineFeed, "cubism.editor-model.text-layer.set-line-feed");
    }

    VerifiedMethodCallSite textLayerSetVerticalLine() {
        return EditorTimelineCallSites.require(
                textLayerSetVerticalLine, "cubism.editor-model.text-layer.set-vertical-line");
    }

    VerifiedMethodCallSite textLayerSetTextAlign() {
        return EditorTimelineCallSites.require(textLayerSetTextAlign, "cubism.editor-model.text-layer.set-text-align");
    }

    VerifiedMethodCallSite textLayerSetCap() {
        return EditorTimelineCallSites.require(textLayerSetCap, "cubism.editor-model.text-layer.set-cap");
    }

    VerifiedMethodCallSite textLayerSetJoin() {
        return EditorTimelineCallSites.require(textLayerSetJoin, "cubism.editor-model.text-layer.set-join");
    }

    VerifiedMethodCallSite textLayerSetMiterLimit() {
        return EditorTimelineCallSites.require(
                textLayerSetMiterLimit, "cubism.editor-model.text-layer.set-miter-limit");
    }

    VerifiedMethodCallSite movieInfoCenter() {
        return EditorTimelineCallSites.require(movieInfoCenter, "cubism.editor-model.movie-info.center");
    }

    VerifiedMethodCallSite sceneInstanceRootTrack() {
        return EditorTimelineCallSites.require(sceneInstanceRootTrack, "cubism.editor-model.scene-instance.root-track");
    }

    VerifiedClassCheck sceneInstanceClass() {
        return EditorTimelineCallSites.require(sceneInstanceClass, "cubism.editor-model.scene-instance.class");
    }

    VerifiedMethodCallSite sceneInstanceAllTracks() {
        return EditorTimelineCallSites.require(sceneInstanceAllTracks, "cubism.editor-model.scene-instance.all-tracks");
    }

    VerifiedClassCheck animationFileContentClass() {
        return EditorTimelineCallSites.require(
                animationFileContentClass, "cubism.editor-model.animation-file-content.class");
    }

    VerifiedClassCheck movieInfoClass() {
        return EditorTimelineCallSites.require(movieInfoClass, "cubism.editor-model.movie-info.class");
    }

    VerifiedClassCheck sceneSourceClass() {
        return EditorTimelineCallSites.require(sceneSourceClass, "cubism.editor-model.scene-source.class");
    }

    VerifiedClassCheck ldColorClass() {
        return EditorTimelineCallSites.require(ldColorClass, "cubism.editor-model.ld-color.class");
    }

    VerifiedClassCheck resourceManagerClass() {
        return EditorTimelineCallSites.require(resourceManagerClass, "cubism.editor-model.resource-manager.class");
    }

    VerifiedClassCheck resourceGroupClass() {
        return EditorTimelineCallSites.require(resourceGroupClass, "cubism.editor-model.resource-group.class");
    }

    VerifiedMethodCallSite vectorX() {
        return EditorTimelineCallSites.require(vectorX, "cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return EditorTimelineCallSites.require(vectorY, "cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite floatColorRed() {
        return EditorTimelineCallSites.require(floatColorRed, "cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return EditorTimelineCallSites.require(floatColorGreen, "cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return EditorTimelineCallSites.require(floatColorBlue, "cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return EditorTimelineCallSites.require(floatColorAlpha, "cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return EditorTimelineCallSites.require(floatColorSetRed, "cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return EditorTimelineCallSites.require(floatColorSetGreen, "cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return EditorTimelineCallSites.require(floatColorSetBlue, "cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return EditorTimelineCallSites.require(floatColorSetAlpha, "cubism.editor-model.float-color.set-alpha");
    }
}
