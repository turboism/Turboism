package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Scene document, scene source, movie configuration, and geometry/color call sites for {@link EditorTimelineCallSites}.
 */
final class TimelineSceneMovieCallSites {

    private static final String PREFIX = "cubism.editor-model.";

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
        this.animationFileContentSceneDocs = bind(bundle, "animation-file-content.scene-docs");
        this.sceneDocumentClass = bindClass(bundle, "scene-document.class");
        this.sceneDocumentSceneSource = bind(bundle, "scene-document.scene-source");
        this.sceneDocumentWidth = bind(bundle, "scene-document.width");
        this.sceneDocumentSetWidth = bind(bundle, "scene-document.set-width");
        this.sceneDocumentHeight = bind(bundle, "scene-document.height");
        this.sceneDocumentSetHeight = bind(bundle, "scene-document.set-height");
        this.animationFileContentCurrentSceneDoc = bind(bundle, "animation-file-content.current-scene-doc");
        this.vector2X = bind(bundle, "vector2.x");
        this.vector2Y = bind(bundle, "vector2.y");
        this.vector2Class = bindClass(bundle, "vector2.class");
        this.guidValue = bind(bundle, "guid.value");
        this.sceneSourceSetSceneName = bind(bundle, "scene-source.set-scene-name");
        this.sceneSourceSceneName = bind(bundle, "scene-source.scene-name");
        this.sceneTimeFrame = bind(bundle, "scene-time.frame");
        this.sceneTimeSetFrame = bind(bundle, "scene-time.set-frame");
        this.animationFileContentSetCurrentSceneDoc = bind(bundle, "animation-file-content.set-current-scene-doc");
        this.sceneDocumentAnimation = bind(bundle, "scene-document.animation");
        this.animationSetCurrentScene = bind(bundle, "animation.set-current-scene");
        this.sceneSourceDefaultCurveType = bind(bundle, "scene-source.default-curve-type");
        this.sceneSourceSetDefaultCurveType = bind(bundle, "scene-source.set-default-curve-type");
        this.sceneSourceDefaultPartCurveType = bind(bundle, "scene-source.default-part-curve-type");
        this.sceneSourceSetDefaultPartCurveType = bind(bundle, "scene-source.set-default-part-curve-type");
        this.sceneSourceLockMarker = bind(bundle, "scene-source.lock-marker");
        this.sceneSourceSetLockMarker = bind(bundle, "scene-source.set-lock-marker");
        this.sceneSourceFreezeMode = bind(bundle, "scene-source.freeze-mode");
        this.sceneSourceSetFreezeMode = bind(bundle, "scene-source.set-freeze-mode");
        this.sceneSourceFreezePos = bind(bundle, "scene-source.freeze-pos");
        this.sceneSourceSetFreezePos = bind(bundle, "scene-source.set-freeze-pos");
        this.sceneSourceFixAspect = bind(bundle, "scene-source.fix-aspect");
        this.sceneSourceSetFixAspect = bind(bundle, "scene-source.set-fix-aspect");
        this.sceneSourceExportMotionFile = bind(bundle, "scene-source.export-motion-file");
        this.sceneSourceSetExportMotionFile = bind(bundle, "scene-source.set-export-motion-file");
        this.sceneSourceLoopMotionEditAssist = bind(bundle, "scene-source.loop-motion-edit-assist");
        this.sceneSourceSetLoopMotionEditAssist = bind(bundle, "scene-source.set-loop-motion-edit-assist");
        this.movieInfoSetStartFrame = bind(bundle, "movie-info.set-start-frame");
        this.movieInfoStartFrame = bind(bundle, "movie-info.start-frame");
        this.movieInfoSetDuration = bind(bundle, "movie-info.set-duration");
        this.movieInfoDuration = bind(bundle, "movie-info.duration");
        this.movieInfoSetFps = bind(bundle, "movie-info.set-fps");
        this.movieInfoFps = bind(bundle, "movie-info.fps");
        this.movieInfoSetWidth = bind(bundle, "movie-info.set-width");
        this.movieInfoWidth = bind(bundle, "movie-info.width");
        this.movieInfoSetHeight = bind(bundle, "movie-info.set-height");
        this.movieInfoHeight = bind(bundle, "movie-info.height");
        this.movieInfoSetLoopMotion = bind(bundle, "movie-info.set-loop-motion");
        this.movieInfoLoopMotion = bind(bundle, "movie-info.loop-motion");
        this.movieInfoSetWorkspaceStart = bind(bundle, "movie-info.set-workspace-start");
        this.movieInfoSetWorkspaceEnd = bind(bundle, "movie-info.set-workspace-end");
        this.movieInfoWorkspaceStart = bind(bundle, "movie-info.workspace-start");
        this.movieInfoWorkspaceEnd = bind(bundle, "movie-info.workspace-end");
        this.movieInfoFadeInMsec = bind(bundle, "movie-info.fade-in-msec");
        this.movieInfoSetFadeInMsec = bind(bundle, "movie-info.set-fade-in-msec");
        this.movieInfoFadeOutMsec = bind(bundle, "movie-info.fade-out-msec");
        this.movieInfoSetFadeOutMsec = bind(bundle, "movie-info.set-fade-out-msec");
        this.movieInfoBezierRestricted = bind(bundle, "movie-info.bezier-restricted");
        this.movieInfoSetBezierRestricted = bind(bundle, "movie-info.set-bezier-restricted");
        this.movieInfoBackground = bind(bundle, "movie-info.background");
        this.movieInfoSetBackground = bind(bundle, "movie-info.set-background");
        this.movieInfoFrameIndexType = bind(bundle, "movie-info.frame-index-type");
        this.movieInfoSetFrameIndexType = bind(bundle, "movie-info.set-frame-index-type");
        this.movieInfoDurationLock = bind(bundle, "movie-info.duration-lock");
        this.movieInfoSetDurationLock = bind(bundle, "movie-info.set-duration-lock");
        this.sceneSourceTargetVersion = bind(bundle, "scene-source.target-version");
        this.sceneSourceSetTargetVersion = bind(bundle, "scene-source.set-target-version");
        this.animationTargetVersion = bind(bundle, "animation.target-version");
        this.animationSetTargetVersion = bind(bundle, "animation.set-target-version");
        this.animationSetSmoothCurveLegacyMode = bind(bundle, "animation.set-smooth-curve-legacy-mode");
        this.colorClass = bindClass(bundle, "color.class");
        this.colorRed = bind(bundle, "color.red");
        this.colorGreen = bind(bundle, "color.green");
        this.colorBlue = bind(bundle, "color.blue");
        this.colorAlpha = bind(bundle, "color.alpha");
        this.animTargetVersionUnselected = bindStaticField(bundle, "anim-target-version.unselected");
        this.animTargetVersionForMovie = bindStaticField(bundle, "anim-target-version.for-movie");
        this.animTargetVersionForUnitySdk = bindStaticField(bundle, "anim-target-version.for-unity-sdk");
        this.animTargetVersionForSdk = bindStaticField(bundle, "anim-target-version.for-sdk");
        this.animTargetVersionForAePlugin = bindStaticField(bundle, "anim-target-version.for-ae-plugin");
        this.frameIndexTypeZeroIndex = bindStaticField(bundle, "frame-index-type.zero-index");
        this.frameIndexTypeOneIndex = bindStaticField(bundle, "frame-index-type.one-index");
        this.sceneSourceSetTag = bind(bundle, "scene-source.set-tag");
        this.sceneSourceTag = bind(bundle, "scene-source.tag");
        this.sceneSourceSetMarker = bind(bundle, "scene-source.set-marker");
        this.sceneSourceMovieInfo = bind(bundle, "scene-source.movie-info");
        this.sceneSourceRootTrack = bind(bundle, "scene-source.root-track");
        this.sceneSourceMarker = bind(bundle, "scene-source.marker");
        this.sceneSourceSceneInstances = bind(bundle, "scene-source.scene-instances");
        this.sceneInstanceCurrentTime = bind(bundle, "scene-instance.current-time");
        this.idValue = bind(bundle, "id.value");
        this.sceneSourceGuid = bind(bundle, "scene-source.guid");
        this.textLayerCreateSample = bundle.bindStaticOptional(PREFIX + "text-layer.create-sample");
        this.textLayerSetText = bind(bundle, "text-layer.set-text");
        this.textLayerSetDirty = bind(bundle, "text-layer.set-dirty");
        this.textLayerText = bind(bundle, "text-layer.text");
        this.textLayerSetFontSize = bind(bundle, "text-layer.set-font-size");
        this.textLayerSetFont = bind(bundle, "text-layer.set-font");
        this.textLayerSetFillColor = bind(bundle, "text-layer.set-fill-color");
        this.textLayerSetDrawColor = bind(bundle, "text-layer.set-draw-color");
        this.textLayerSetStrokeWidth = bind(bundle, "text-layer.set-stroke-width");
        this.textLayerSetLineFeed = bind(bundle, "text-layer.set-line-feed");
        this.textLayerSetVerticalLine = bind(bundle, "text-layer.set-vertical-line");
        this.textLayerSetTextAlign = bind(bundle, "text-layer.set-text-align");
        this.textLayerSetCap = bind(bundle, "text-layer.set-cap");
        this.textLayerSetJoin = bind(bundle, "text-layer.set-join");
        this.textLayerSetMiterLimit = bind(bundle, "text-layer.set-miter-limit");
        this.movieInfoCenter = bind(bundle, "movie-info.center");
        this.sceneInstanceRootTrack = bind(bundle, "scene-instance.root-track");
        this.sceneInstanceClass = bindClass(bundle, "scene-instance.class");
        this.sceneInstanceAllTracks = bind(bundle, "scene-instance.all-tracks");
        this.animationFileContentClass = bindClass(bundle, "animation-file-content.class");
        this.movieInfoClass = bindClass(bundle, "movie-info.class");
        this.sceneSourceClass = bindClass(bundle, "scene-source.class");
        this.ldColorClass = bindClass(bundle, "ld-color.class");
        this.resourceManagerClass = bindClass(bundle, "resource-manager.class");
        this.resourceGroupClass = bindClass(bundle, "resource-group.class");
        this.vectorX = bind(bundle, "vector.x");
        this.vectorY = bind(bundle, "vector.y");
        this.floatColorRed = bind(bundle, "float-color.red");
        this.floatColorGreen = bind(bundle, "float-color.green");
        this.floatColorBlue = bind(bundle, "float-color.blue");
        this.floatColorAlpha = bind(bundle, "float-color.alpha");
        this.floatColorSetRed = bind(bundle, "float-color.set-red");
        this.floatColorSetGreen = bind(bundle, "float-color.set-green");
        this.floatColorSetBlue = bind(bundle, "float-color.set-blue");
        this.floatColorSetAlpha = bind(bundle, "float-color.set-alpha");
    }

    VerifiedMethodCallSite animationFileContentSceneDocs() {
        return req(animationFileContentSceneDocs, "animation-file-content.scene-docs");
    }

    VerifiedClassCheck sceneDocumentClass() {
        return req(sceneDocumentClass, "scene-document.class");
    }

    VerifiedMethodCallSite sceneDocumentSceneSource() {
        return req(sceneDocumentSceneSource, "scene-document.scene-source");
    }

    VerifiedMethodCallSite sceneDocumentWidth() {
        return req(sceneDocumentWidth, "scene-document.width");
    }

    VerifiedMethodCallSite sceneDocumentSetWidth() {
        return req(sceneDocumentSetWidth, "scene-document.set-width");
    }

    VerifiedMethodCallSite sceneDocumentHeight() {
        return req(sceneDocumentHeight, "scene-document.height");
    }

    VerifiedMethodCallSite sceneDocumentSetHeight() {
        return req(sceneDocumentSetHeight, "scene-document.set-height");
    }

    VerifiedMethodCallSite animationFileContentCurrentSceneDoc() {
        return req(animationFileContentCurrentSceneDoc, "animation-file-content.current-scene-doc");
    }

    VerifiedMethodCallSite vector2X() {
        return req(vector2X, "vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return req(vector2Y, "vector2.y");
    }

    VerifiedClassCheck vector2Class() {
        return req(vector2Class, "vector2.class");
    }

    VerifiedMethodCallSite guidValue() {
        return req(guidValue, "guid.value");
    }

    VerifiedMethodCallSite sceneSourceSetSceneName() {
        return req(sceneSourceSetSceneName, "scene-source.set-scene-name");
    }

    VerifiedMethodCallSite sceneSourceSceneName() {
        return req(sceneSourceSceneName, "scene-source.scene-name");
    }

    VerifiedMethodCallSite sceneTimeFrame() {
        return req(sceneTimeFrame, "scene-time.frame");
    }

    VerifiedMethodCallSite sceneTimeSetFrame() {
        return req(sceneTimeSetFrame, "scene-time.set-frame");
    }

    VerifiedMethodCallSite animationFileContentSetCurrentSceneDoc() {
        return req(animationFileContentSetCurrentSceneDoc, "animation-file-content.set-current-scene-doc");
    }

    VerifiedMethodCallSite sceneDocumentAnimation() {
        return req(sceneDocumentAnimation, "scene-document.animation");
    }

    VerifiedMethodCallSite animationSetCurrentScene() {
        return req(animationSetCurrentScene, "animation.set-current-scene");
    }

    VerifiedMethodCallSite sceneSourceDefaultCurveType() {
        return req(sceneSourceDefaultCurveType, "scene-source.default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultCurveType() {
        return req(sceneSourceSetDefaultCurveType, "scene-source.set-default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceDefaultPartCurveType() {
        return req(sceneSourceDefaultPartCurveType, "scene-source.default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultPartCurveType() {
        return req(sceneSourceSetDefaultPartCurveType, "scene-source.set-default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceLockMarker() {
        return req(sceneSourceLockMarker, "scene-source.lock-marker");
    }

    VerifiedMethodCallSite sceneSourceSetLockMarker() {
        return req(sceneSourceSetLockMarker, "scene-source.set-lock-marker");
    }

    VerifiedMethodCallSite sceneSourceFreezeMode() {
        return req(sceneSourceFreezeMode, "scene-source.freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceSetFreezeMode() {
        return req(sceneSourceSetFreezeMode, "scene-source.set-freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceFreezePos() {
        return req(sceneSourceFreezePos, "scene-source.freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceSetFreezePos() {
        return req(sceneSourceSetFreezePos, "scene-source.set-freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceFixAspect() {
        return req(sceneSourceFixAspect, "scene-source.fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceSetFixAspect() {
        return req(sceneSourceSetFixAspect, "scene-source.set-fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceExportMotionFile() {
        return req(sceneSourceExportMotionFile, "scene-source.export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceSetExportMotionFile() {
        return req(sceneSourceSetExportMotionFile, "scene-source.set-export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceLoopMotionEditAssist() {
        return req(sceneSourceLoopMotionEditAssist, "scene-source.loop-motion-edit-assist");
    }

    VerifiedMethodCallSite sceneSourceSetLoopMotionEditAssist() {
        return req(sceneSourceSetLoopMotionEditAssist, "scene-source.set-loop-motion-edit-assist");
    }

    VerifiedMethodCallSite movieInfoSetStartFrame() {
        return req(movieInfoSetStartFrame, "movie-info.set-start-frame");
    }

    VerifiedMethodCallSite movieInfoStartFrame() {
        return req(movieInfoStartFrame, "movie-info.start-frame");
    }

    VerifiedMethodCallSite movieInfoSetDuration() {
        return req(movieInfoSetDuration, "movie-info.set-duration");
    }

    VerifiedMethodCallSite movieInfoDuration() {
        return req(movieInfoDuration, "movie-info.duration");
    }

    VerifiedMethodCallSite movieInfoSetFps() {
        return req(movieInfoSetFps, "movie-info.set-fps");
    }

    VerifiedMethodCallSite movieInfoFps() {
        return req(movieInfoFps, "movie-info.fps");
    }

    VerifiedMethodCallSite movieInfoSetWidth() {
        return req(movieInfoSetWidth, "movie-info.set-width");
    }

    VerifiedMethodCallSite movieInfoWidth() {
        return req(movieInfoWidth, "movie-info.width");
    }

    VerifiedMethodCallSite movieInfoSetHeight() {
        return req(movieInfoSetHeight, "movie-info.set-height");
    }

    VerifiedMethodCallSite movieInfoHeight() {
        return req(movieInfoHeight, "movie-info.height");
    }

    VerifiedMethodCallSite movieInfoSetLoopMotion() {
        return req(movieInfoSetLoopMotion, "movie-info.set-loop-motion");
    }

    VerifiedMethodCallSite movieInfoLoopMotion() {
        return req(movieInfoLoopMotion, "movie-info.loop-motion");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceStart() {
        return req(movieInfoSetWorkspaceStart, "movie-info.set-workspace-start");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceEnd() {
        return req(movieInfoSetWorkspaceEnd, "movie-info.set-workspace-end");
    }

    VerifiedMethodCallSite movieInfoWorkspaceStart() {
        return req(movieInfoWorkspaceStart, "movie-info.workspace-start");
    }

    VerifiedMethodCallSite movieInfoWorkspaceEnd() {
        return req(movieInfoWorkspaceEnd, "movie-info.workspace-end");
    }

    VerifiedMethodCallSite movieInfoFadeInMsec() {
        return req(movieInfoFadeInMsec, "movie-info.fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeInMsec() {
        return req(movieInfoSetFadeInMsec, "movie-info.set-fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoFadeOutMsec() {
        return req(movieInfoFadeOutMsec, "movie-info.fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeOutMsec() {
        return req(movieInfoSetFadeOutMsec, "movie-info.set-fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoBezierRestricted() {
        return req(movieInfoBezierRestricted, "movie-info.bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoSetBezierRestricted() {
        return req(movieInfoSetBezierRestricted, "movie-info.set-bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoBackground() {
        return req(movieInfoBackground, "movie-info.background");
    }

    VerifiedMethodCallSite movieInfoSetBackground() {
        return req(movieInfoSetBackground, "movie-info.set-background");
    }

    VerifiedMethodCallSite movieInfoFrameIndexType() {
        return req(movieInfoFrameIndexType, "movie-info.frame-index-type");
    }

    VerifiedMethodCallSite movieInfoSetFrameIndexType() {
        return req(movieInfoSetFrameIndexType, "movie-info.set-frame-index-type");
    }

    VerifiedMethodCallSite movieInfoDurationLock() {
        return req(movieInfoDurationLock, "movie-info.duration-lock");
    }

    VerifiedMethodCallSite movieInfoSetDurationLock() {
        return req(movieInfoSetDurationLock, "movie-info.set-duration-lock");
    }

    VerifiedMethodCallSite sceneSourceTargetVersion() {
        return req(sceneSourceTargetVersion, "scene-source.target-version");
    }

    VerifiedMethodCallSite sceneSourceSetTargetVersion() {
        return req(sceneSourceSetTargetVersion, "scene-source.set-target-version");
    }

    VerifiedMethodCallSite animationTargetVersion() {
        return req(animationTargetVersion, "animation.target-version");
    }

    VerifiedMethodCallSite animationSetTargetVersion() {
        return req(animationSetTargetVersion, "animation.set-target-version");
    }

    VerifiedMethodCallSite animationSetSmoothCurveLegacyMode() {
        return req(animationSetSmoothCurveLegacyMode, "animation.set-smooth-curve-legacy-mode");
    }

    VerifiedClassCheck colorClass() {
        return req(colorClass, "color.class");
    }

    VerifiedMethodCallSite colorRed() {
        return req(colorRed, "color.red");
    }

    VerifiedMethodCallSite colorGreen() {
        return req(colorGreen, "color.green");
    }

    VerifiedMethodCallSite colorBlue() {
        return req(colorBlue, "color.blue");
    }

    VerifiedMethodCallSite colorAlpha() {
        return req(colorAlpha, "color.alpha");
    }

    VerifiedFieldHandle animTargetVersionUnselected() {
        return req(animTargetVersionUnselected, "anim-target-version.unselected");
    }

    VerifiedFieldHandle animTargetVersionForMovie() {
        return req(animTargetVersionForMovie, "anim-target-version.for-movie");
    }

    VerifiedFieldHandle animTargetVersionForUnitySdk() {
        return req(animTargetVersionForUnitySdk, "anim-target-version.for-unity-sdk");
    }

    VerifiedFieldHandle animTargetVersionForSdk() {
        return req(animTargetVersionForSdk, "anim-target-version.for-sdk");
    }

    VerifiedFieldHandle animTargetVersionForAePlugin() {
        return req(animTargetVersionForAePlugin, "anim-target-version.for-ae-plugin");
    }

    VerifiedFieldHandle frameIndexTypeZeroIndex() {
        return req(frameIndexTypeZeroIndex, "frame-index-type.zero-index");
    }

    VerifiedFieldHandle frameIndexTypeOneIndex() {
        return req(frameIndexTypeOneIndex, "frame-index-type.one-index");
    }

    VerifiedMethodCallSite sceneSourceSetTag() {
        return req(sceneSourceSetTag, "scene-source.set-tag");
    }

    VerifiedMethodCallSite sceneSourceTag() {
        return req(sceneSourceTag, "scene-source.tag");
    }

    VerifiedMethodCallSite sceneSourceSetMarker() {
        return req(sceneSourceSetMarker, "scene-source.set-marker");
    }

    VerifiedMethodCallSite sceneSourceMovieInfo() {
        return req(sceneSourceMovieInfo, "scene-source.movie-info");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return req(sceneSourceRootTrack, "scene-source.root-track");
    }

    VerifiedMethodCallSite sceneSourceMarker() {
        return req(sceneSourceMarker, "scene-source.marker");
    }

    VerifiedMethodCallSite sceneSourceSceneInstances() {
        return req(sceneSourceSceneInstances, "scene-source.scene-instances");
    }

    VerifiedMethodCallSite sceneInstanceCurrentTime() {
        return req(sceneInstanceCurrentTime, "scene-instance.current-time");
    }

    VerifiedMethodCallSite idValue() {
        return req(idValue, "id.value");
    }

    VerifiedMethodCallSite sceneSourceGuid() {
        return req(sceneSourceGuid, "scene-source.guid");
    }

    VerifiedMethodCallSite textLayerCreateSample() {
        return req(textLayerCreateSample, "text-layer.create-sample");
    }

    VerifiedMethodCallSite textLayerSetText() {
        return req(textLayerSetText, "text-layer.set-text");
    }

    VerifiedMethodCallSite textLayerSetDirty() {
        return req(textLayerSetDirty, "text-layer.set-dirty");
    }

    VerifiedMethodCallSite textLayerText() {
        return req(textLayerText, "text-layer.text");
    }

    VerifiedMethodCallSite textLayerSetFontSize() {
        return req(textLayerSetFontSize, "text-layer.set-font-size");
    }

    VerifiedMethodCallSite textLayerSetFont() {
        return req(textLayerSetFont, "text-layer.set-font");
    }

    VerifiedMethodCallSite textLayerSetFillColor() {
        return req(textLayerSetFillColor, "text-layer.set-fill-color");
    }

    VerifiedMethodCallSite textLayerSetDrawColor() {
        return req(textLayerSetDrawColor, "text-layer.set-draw-color");
    }

    VerifiedMethodCallSite textLayerSetStrokeWidth() {
        return req(textLayerSetStrokeWidth, "text-layer.set-stroke-width");
    }

    VerifiedMethodCallSite textLayerSetLineFeed() {
        return req(textLayerSetLineFeed, "text-layer.set-line-feed");
    }

    VerifiedMethodCallSite textLayerSetVerticalLine() {
        return req(textLayerSetVerticalLine, "text-layer.set-vertical-line");
    }

    VerifiedMethodCallSite textLayerSetTextAlign() {
        return req(textLayerSetTextAlign, "text-layer.set-text-align");
    }

    VerifiedMethodCallSite textLayerSetCap() {
        return req(textLayerSetCap, "text-layer.set-cap");
    }

    VerifiedMethodCallSite textLayerSetJoin() {
        return req(textLayerSetJoin, "text-layer.set-join");
    }

    VerifiedMethodCallSite textLayerSetMiterLimit() {
        return req(textLayerSetMiterLimit, "text-layer.set-miter-limit");
    }

    VerifiedMethodCallSite movieInfoCenter() {
        return req(movieInfoCenter, "movie-info.center");
    }

    VerifiedMethodCallSite sceneInstanceRootTrack() {
        return req(sceneInstanceRootTrack, "scene-instance.root-track");
    }

    VerifiedClassCheck sceneInstanceClass() {
        return req(sceneInstanceClass, "scene-instance.class");
    }

    VerifiedMethodCallSite sceneInstanceAllTracks() {
        return req(sceneInstanceAllTracks, "scene-instance.all-tracks");
    }

    VerifiedClassCheck animationFileContentClass() {
        return req(animationFileContentClass, "animation-file-content.class");
    }

    VerifiedClassCheck movieInfoClass() {
        return req(movieInfoClass, "movie-info.class");
    }

    VerifiedClassCheck sceneSourceClass() {
        return req(sceneSourceClass, "scene-source.class");
    }

    VerifiedClassCheck ldColorClass() {
        return req(ldColorClass, "ld-color.class");
    }

    VerifiedClassCheck resourceManagerClass() {
        return req(resourceManagerClass, "resource-manager.class");
    }

    VerifiedClassCheck resourceGroupClass() {
        return req(resourceGroupClass, "resource-group.class");
    }

    VerifiedMethodCallSite vectorX() {
        return req(vectorX, "vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return req(vectorY, "vector.y");
    }

    VerifiedMethodCallSite floatColorRed() {
        return req(floatColorRed, "float-color.red");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return req(floatColorGreen, "float-color.green");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return req(floatColorBlue, "float-color.blue");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return req(floatColorAlpha, "float-color.alpha");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return req(floatColorSetRed, "float-color.set-red");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return req(floatColorSetGreen, "float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return req(floatColorSetBlue, "float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return req(floatColorSetAlpha, "float-color.set-alpha");
    }

    private static VerifiedMethodCallSite bind(final VerifiedCallSiteBundle bundle, final String suffix) {
        return bundle.bindOptional(PREFIX + suffix);
    }

    private static VerifiedClassCheck bindClass(final VerifiedCallSiteBundle bundle, final String suffix) {
        return bundle.bindClassOptional(PREFIX + suffix);
    }

    private static VerifiedFieldHandle bindStaticField(final VerifiedCallSiteBundle bundle, final String suffix) {
        return bundle.bindStaticFieldOptional(PREFIX + suffix);
    }

    private static <T> T req(final T handle, final String suffix) {
        return EditorTimelineCallSites.require(handle, PREFIX + suffix);
    }
}
