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

    TimelineSceneMovieCallSites(final VerifiedCallSiteBundle b) {
        animationFileContentSceneDocs = bind(b, "cubism.editor-model.animation-file-content.scene-docs");
        sceneDocumentClass = bindClass(b, "cubism.editor-model.scene-document.class");
        sceneDocumentSceneSource = bind(b, "cubism.editor-model.scene-document.scene-source");
        sceneDocumentWidth = bind(b, "cubism.editor-model.scene-document.width");
        sceneDocumentSetWidth = bind(b, "cubism.editor-model.scene-document.set-width");
        sceneDocumentHeight = bind(b, "cubism.editor-model.scene-document.height");
        sceneDocumentSetHeight = bind(b, "cubism.editor-model.scene-document.set-height");
        animationFileContentCurrentSceneDoc = bind(b, "cubism.editor-model.animation-file-content.current-scene-doc");
        vector2X = bind(b, "cubism.editor-model.vector2.x");
        vector2Y = bind(b, "cubism.editor-model.vector2.y");
        vector2Class = bindClass(b, "cubism.editor-model.vector2.class");
        guidValue = bind(b, "cubism.editor-model.guid.value");
        sceneSourceSetSceneName = bind(b, "cubism.editor-model.scene-source.set-scene-name");
        sceneSourceSceneName = bind(b, "cubism.editor-model.scene-source.scene-name");
        sceneTimeFrame = bind(b, "cubism.editor-model.scene-time.frame");
        sceneTimeSetFrame = bind(b, "cubism.editor-model.scene-time.set-frame");
        animationFileContentSetCurrentSceneDoc =
                bind(b, "cubism.editor-model.animation-file-content.set-current-scene-doc");
        sceneDocumentAnimation = bind(b, "cubism.editor-model.scene-document.animation");
        animationSetCurrentScene = bind(b, "cubism.editor-model.animation.set-current-scene");
        sceneSourceDefaultCurveType = bind(b, "cubism.editor-model.scene-source.default-curve-type");
        sceneSourceSetDefaultCurveType = bind(b, "cubism.editor-model.scene-source.set-default-curve-type");
        sceneSourceDefaultPartCurveType = bind(b, "cubism.editor-model.scene-source.default-part-curve-type");
        sceneSourceSetDefaultPartCurveType = bind(b, "cubism.editor-model.scene-source.set-default-part-curve-type");
        sceneSourceLockMarker = bind(b, "cubism.editor-model.scene-source.lock-marker");
        sceneSourceSetLockMarker = bind(b, "cubism.editor-model.scene-source.set-lock-marker");
        sceneSourceFreezeMode = bind(b, "cubism.editor-model.scene-source.freeze-mode");
        sceneSourceSetFreezeMode = bind(b, "cubism.editor-model.scene-source.set-freeze-mode");
        sceneSourceFreezePos = bind(b, "cubism.editor-model.scene-source.freeze-pos");
        sceneSourceSetFreezePos = bind(b, "cubism.editor-model.scene-source.set-freeze-pos");
        sceneSourceFixAspect = bind(b, "cubism.editor-model.scene-source.fix-aspect");
        sceneSourceSetFixAspect = bind(b, "cubism.editor-model.scene-source.set-fix-aspect");
        sceneSourceExportMotionFile = bind(b, "cubism.editor-model.scene-source.export-motion-file");
        sceneSourceSetExportMotionFile = bind(b, "cubism.editor-model.scene-source.set-export-motion-file");
        sceneSourceLoopMotionEditAssist = bind(b, "cubism.editor-model.scene-source.loop-motion-edit-assist");
        sceneSourceSetLoopMotionEditAssist = bind(b, "cubism.editor-model.scene-source.set-loop-motion-edit-assist");
        movieInfoSetStartFrame = bind(b, "cubism.editor-model.movie-info.set-start-frame");
        movieInfoStartFrame = bind(b, "cubism.editor-model.movie-info.start-frame");
        movieInfoSetDuration = bind(b, "cubism.editor-model.movie-info.set-duration");
        movieInfoDuration = bind(b, "cubism.editor-model.movie-info.duration");
        movieInfoSetFps = bind(b, "cubism.editor-model.movie-info.set-fps");
        movieInfoFps = bind(b, "cubism.editor-model.movie-info.fps");
        movieInfoSetWidth = bind(b, "cubism.editor-model.movie-info.set-width");
        movieInfoWidth = bind(b, "cubism.editor-model.movie-info.width");
        movieInfoSetHeight = bind(b, "cubism.editor-model.movie-info.set-height");
        movieInfoHeight = bind(b, "cubism.editor-model.movie-info.height");
        movieInfoSetLoopMotion = bind(b, "cubism.editor-model.movie-info.set-loop-motion");
        movieInfoLoopMotion = bind(b, "cubism.editor-model.movie-info.loop-motion");
        movieInfoSetWorkspaceStart = bind(b, "cubism.editor-model.movie-info.set-workspace-start");
        movieInfoSetWorkspaceEnd = bind(b, "cubism.editor-model.movie-info.set-workspace-end");
        movieInfoWorkspaceStart = bind(b, "cubism.editor-model.movie-info.workspace-start");
        movieInfoWorkspaceEnd = bind(b, "cubism.editor-model.movie-info.workspace-end");
        movieInfoFadeInMsec = bind(b, "cubism.editor-model.movie-info.fade-in-msec");
        movieInfoSetFadeInMsec = bind(b, "cubism.editor-model.movie-info.set-fade-in-msec");
        movieInfoFadeOutMsec = bind(b, "cubism.editor-model.movie-info.fade-out-msec");
        movieInfoSetFadeOutMsec = bind(b, "cubism.editor-model.movie-info.set-fade-out-msec");
        movieInfoBezierRestricted = bind(b, "cubism.editor-model.movie-info.bezier-restricted");
        movieInfoSetBezierRestricted = bind(b, "cubism.editor-model.movie-info.set-bezier-restricted");
        movieInfoBackground = bind(b, "cubism.editor-model.movie-info.background");
        movieInfoSetBackground = bind(b, "cubism.editor-model.movie-info.set-background");
        movieInfoFrameIndexType = bind(b, "cubism.editor-model.movie-info.frame-index-type");
        movieInfoSetFrameIndexType = bind(b, "cubism.editor-model.movie-info.set-frame-index-type");
        movieInfoDurationLock = bind(b, "cubism.editor-model.movie-info.duration-lock");
        movieInfoSetDurationLock = bind(b, "cubism.editor-model.movie-info.set-duration-lock");
        sceneSourceTargetVersion = bind(b, "cubism.editor-model.scene-source.target-version");
        sceneSourceSetTargetVersion = bind(b, "cubism.editor-model.scene-source.set-target-version");
        animationTargetVersion = bind(b, "cubism.editor-model.animation.target-version");
        animationSetTargetVersion = bind(b, "cubism.editor-model.animation.set-target-version");
        animationSetSmoothCurveLegacyMode = bind(b, "cubism.editor-model.animation.set-smooth-curve-legacy-mode");
        colorClass = bindClass(b, "cubism.editor-model.color.class");
        colorRed = bind(b, "cubism.editor-model.color.red");
        colorGreen = bind(b, "cubism.editor-model.color.green");
        colorBlue = bind(b, "cubism.editor-model.color.blue");
        colorAlpha = bind(b, "cubism.editor-model.color.alpha");
        animTargetVersionUnselected = bindStaticField(b, "cubism.editor-model.anim-target-version.unselected");
        animTargetVersionForMovie = bindStaticField(b, "cubism.editor-model.anim-target-version.for-movie");
        animTargetVersionForUnitySdk = bindStaticField(b, "cubism.editor-model.anim-target-version.for-unity-sdk");
        animTargetVersionForSdk = bindStaticField(b, "cubism.editor-model.anim-target-version.for-sdk");
        animTargetVersionForAePlugin = bindStaticField(b, "cubism.editor-model.anim-target-version.for-ae-plugin");
        frameIndexTypeZeroIndex = bindStaticField(b, "cubism.editor-model.frame-index-type.zero-index");
        frameIndexTypeOneIndex = bindStaticField(b, "cubism.editor-model.frame-index-type.one-index");
        sceneSourceSetTag = bind(b, "cubism.editor-model.scene-source.set-tag");
        sceneSourceTag = bind(b, "cubism.editor-model.scene-source.tag");
        sceneSourceSetMarker = bind(b, "cubism.editor-model.scene-source.set-marker");
        sceneSourceMovieInfo = bind(b, "cubism.editor-model.scene-source.movie-info");
        sceneSourceRootTrack = bind(b, "cubism.editor-model.scene-source.root-track");
        sceneSourceMarker = bind(b, "cubism.editor-model.scene-source.marker");
        sceneSourceSceneInstances = bind(b, "cubism.editor-model.scene-source.scene-instances");
        sceneInstanceCurrentTime = bind(b, "cubism.editor-model.scene-instance.current-time");
        idValue = bind(b, "cubism.editor-model.id.value");
        sceneSourceGuid = bind(b, "cubism.editor-model.scene-source.guid");
        textLayerCreateSample = b.bindStaticOptional("cubism.editor-model.text-layer.create-sample");
        textLayerSetText = bind(b, "cubism.editor-model.text-layer.set-text");
        textLayerSetDirty = bind(b, "cubism.editor-model.text-layer.set-dirty");
        textLayerText = bind(b, "cubism.editor-model.text-layer.text");
        textLayerSetFontSize = bind(b, "cubism.editor-model.text-layer.set-font-size");
        textLayerSetFont = bind(b, "cubism.editor-model.text-layer.set-font");
        textLayerSetFillColor = bind(b, "cubism.editor-model.text-layer.set-fill-color");
        textLayerSetDrawColor = bind(b, "cubism.editor-model.text-layer.set-draw-color");
        textLayerSetStrokeWidth = bind(b, "cubism.editor-model.text-layer.set-stroke-width");
        textLayerSetLineFeed = bind(b, "cubism.editor-model.text-layer.set-line-feed");
        textLayerSetVerticalLine = bind(b, "cubism.editor-model.text-layer.set-vertical-line");
        textLayerSetTextAlign = bind(b, "cubism.editor-model.text-layer.set-text-align");
        textLayerSetCap = bind(b, "cubism.editor-model.text-layer.set-cap");
        textLayerSetJoin = bind(b, "cubism.editor-model.text-layer.set-join");
        textLayerSetMiterLimit = bind(b, "cubism.editor-model.text-layer.set-miter-limit");
        movieInfoCenter = bind(b, "cubism.editor-model.movie-info.center");
        sceneInstanceRootTrack = bind(b, "cubism.editor-model.scene-instance.root-track");
        sceneInstanceClass = bindClass(b, "cubism.editor-model.scene-instance.class");
        sceneInstanceAllTracks = bind(b, "cubism.editor-model.scene-instance.all-tracks");
        animationFileContentClass = bindClass(b, "cubism.editor-model.animation-file-content.class");
        movieInfoClass = bindClass(b, "cubism.editor-model.movie-info.class");
        sceneSourceClass = bindClass(b, "cubism.editor-model.scene-source.class");
        ldColorClass = bindClass(b, "cubism.editor-model.ld-color.class");
        resourceManagerClass = bindClass(b, "cubism.editor-model.resource-manager.class");
        resourceGroupClass = bindClass(b, "cubism.editor-model.resource-group.class");
        vectorX = bind(b, "cubism.editor-model.vector.x");
        vectorY = bind(b, "cubism.editor-model.vector.y");
        floatColorRed = bind(b, "cubism.editor-model.float-color.red");
        floatColorGreen = bind(b, "cubism.editor-model.float-color.green");
        floatColorBlue = bind(b, "cubism.editor-model.float-color.blue");
        floatColorAlpha = bind(b, "cubism.editor-model.float-color.alpha");
        floatColorSetRed = bind(b, "cubism.editor-model.float-color.set-red");
        floatColorSetGreen = bind(b, "cubism.editor-model.float-color.set-green");
        floatColorSetBlue = bind(b, "cubism.editor-model.float-color.set-blue");
        floatColorSetAlpha = bind(b, "cubism.editor-model.float-color.set-alpha");
    }

    VerifiedMethodCallSite animationFileContentSceneDocs() {
        return req(animationFileContentSceneDocs, "cubism.editor-model.animation-file-content.scene-docs");
    }

    VerifiedClassCheck sceneDocumentClass() {
        return req(sceneDocumentClass, "cubism.editor-model.scene-document.class");
    }

    VerifiedMethodCallSite sceneDocumentSceneSource() {
        return req(sceneDocumentSceneSource, "cubism.editor-model.scene-document.scene-source");
    }

    VerifiedMethodCallSite sceneDocumentWidth() {
        return req(sceneDocumentWidth, "cubism.editor-model.scene-document.width");
    }

    VerifiedMethodCallSite sceneDocumentSetWidth() {
        return req(sceneDocumentSetWidth, "cubism.editor-model.scene-document.set-width");
    }

    VerifiedMethodCallSite sceneDocumentHeight() {
        return req(sceneDocumentHeight, "cubism.editor-model.scene-document.height");
    }

    VerifiedMethodCallSite sceneDocumentSetHeight() {
        return req(sceneDocumentSetHeight, "cubism.editor-model.scene-document.set-height");
    }

    VerifiedMethodCallSite animationFileContentCurrentSceneDoc() {
        return req(animationFileContentCurrentSceneDoc, "cubism.editor-model.animation-file-content.current-scene-doc");
    }

    VerifiedMethodCallSite vector2X() {
        return req(vector2X, "cubism.editor-model.vector2.x");
    }

    VerifiedMethodCallSite vector2Y() {
        return req(vector2Y, "cubism.editor-model.vector2.y");
    }

    VerifiedClassCheck vector2Class() {
        return req(vector2Class, "cubism.editor-model.vector2.class");
    }

    VerifiedMethodCallSite guidValue() {
        return req(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite sceneSourceSetSceneName() {
        return req(sceneSourceSetSceneName, "cubism.editor-model.scene-source.set-scene-name");
    }

    VerifiedMethodCallSite sceneSourceSceneName() {
        return req(sceneSourceSceneName, "cubism.editor-model.scene-source.scene-name");
    }

    VerifiedMethodCallSite sceneTimeFrame() {
        return req(sceneTimeFrame, "cubism.editor-model.scene-time.frame");
    }

    VerifiedMethodCallSite sceneTimeSetFrame() {
        return req(sceneTimeSetFrame, "cubism.editor-model.scene-time.set-frame");
    }

    VerifiedMethodCallSite animationFileContentSetCurrentSceneDoc() {
        return req(
                animationFileContentSetCurrentSceneDoc,
                "cubism.editor-model.animation-file-content.set-current-scene-doc");
    }

    VerifiedMethodCallSite sceneDocumentAnimation() {
        return req(sceneDocumentAnimation, "cubism.editor-model.scene-document.animation");
    }

    VerifiedMethodCallSite animationSetCurrentScene() {
        return req(animationSetCurrentScene, "cubism.editor-model.animation.set-current-scene");
    }

    VerifiedMethodCallSite sceneSourceDefaultCurveType() {
        return req(sceneSourceDefaultCurveType, "cubism.editor-model.scene-source.default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultCurveType() {
        return req(sceneSourceSetDefaultCurveType, "cubism.editor-model.scene-source.set-default-curve-type");
    }

    VerifiedMethodCallSite sceneSourceDefaultPartCurveType() {
        return req(sceneSourceDefaultPartCurveType, "cubism.editor-model.scene-source.default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceSetDefaultPartCurveType() {
        return req(sceneSourceSetDefaultPartCurveType, "cubism.editor-model.scene-source.set-default-part-curve-type");
    }

    VerifiedMethodCallSite sceneSourceLockMarker() {
        return req(sceneSourceLockMarker, "cubism.editor-model.scene-source.lock-marker");
    }

    VerifiedMethodCallSite sceneSourceSetLockMarker() {
        return req(sceneSourceSetLockMarker, "cubism.editor-model.scene-source.set-lock-marker");
    }

    VerifiedMethodCallSite sceneSourceFreezeMode() {
        return req(sceneSourceFreezeMode, "cubism.editor-model.scene-source.freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceSetFreezeMode() {
        return req(sceneSourceSetFreezeMode, "cubism.editor-model.scene-source.set-freeze-mode");
    }

    VerifiedMethodCallSite sceneSourceFreezePos() {
        return req(sceneSourceFreezePos, "cubism.editor-model.scene-source.freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceSetFreezePos() {
        return req(sceneSourceSetFreezePos, "cubism.editor-model.scene-source.set-freeze-pos");
    }

    VerifiedMethodCallSite sceneSourceFixAspect() {
        return req(sceneSourceFixAspect, "cubism.editor-model.scene-source.fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceSetFixAspect() {
        return req(sceneSourceSetFixAspect, "cubism.editor-model.scene-source.set-fix-aspect");
    }

    VerifiedMethodCallSite sceneSourceExportMotionFile() {
        return req(sceneSourceExportMotionFile, "cubism.editor-model.scene-source.export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceSetExportMotionFile() {
        return req(sceneSourceSetExportMotionFile, "cubism.editor-model.scene-source.set-export-motion-file");
    }

    VerifiedMethodCallSite sceneSourceLoopMotionEditAssist() {
        return req(sceneSourceLoopMotionEditAssist, "cubism.editor-model.scene-source.loop-motion-edit-assist");
    }

    VerifiedMethodCallSite sceneSourceSetLoopMotionEditAssist() {
        return req(sceneSourceSetLoopMotionEditAssist, "cubism.editor-model.scene-source.set-loop-motion-edit-assist");
    }

    VerifiedMethodCallSite movieInfoSetStartFrame() {
        return req(movieInfoSetStartFrame, "cubism.editor-model.movie-info.set-start-frame");
    }

    VerifiedMethodCallSite movieInfoStartFrame() {
        return req(movieInfoStartFrame, "cubism.editor-model.movie-info.start-frame");
    }

    VerifiedMethodCallSite movieInfoSetDuration() {
        return req(movieInfoSetDuration, "cubism.editor-model.movie-info.set-duration");
    }

    VerifiedMethodCallSite movieInfoDuration() {
        return req(movieInfoDuration, "cubism.editor-model.movie-info.duration");
    }

    VerifiedMethodCallSite movieInfoSetFps() {
        return req(movieInfoSetFps, "cubism.editor-model.movie-info.set-fps");
    }

    VerifiedMethodCallSite movieInfoFps() {
        return req(movieInfoFps, "cubism.editor-model.movie-info.fps");
    }

    VerifiedMethodCallSite movieInfoSetWidth() {
        return req(movieInfoSetWidth, "cubism.editor-model.movie-info.set-width");
    }

    VerifiedMethodCallSite movieInfoWidth() {
        return req(movieInfoWidth, "cubism.editor-model.movie-info.width");
    }

    VerifiedMethodCallSite movieInfoSetHeight() {
        return req(movieInfoSetHeight, "cubism.editor-model.movie-info.set-height");
    }

    VerifiedMethodCallSite movieInfoHeight() {
        return req(movieInfoHeight, "cubism.editor-model.movie-info.height");
    }

    VerifiedMethodCallSite movieInfoSetLoopMotion() {
        return req(movieInfoSetLoopMotion, "cubism.editor-model.movie-info.set-loop-motion");
    }

    VerifiedMethodCallSite movieInfoLoopMotion() {
        return req(movieInfoLoopMotion, "cubism.editor-model.movie-info.loop-motion");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceStart() {
        return req(movieInfoSetWorkspaceStart, "cubism.editor-model.movie-info.set-workspace-start");
    }

    VerifiedMethodCallSite movieInfoSetWorkspaceEnd() {
        return req(movieInfoSetWorkspaceEnd, "cubism.editor-model.movie-info.set-workspace-end");
    }

    VerifiedMethodCallSite movieInfoWorkspaceStart() {
        return req(movieInfoWorkspaceStart, "cubism.editor-model.movie-info.workspace-start");
    }

    VerifiedMethodCallSite movieInfoWorkspaceEnd() {
        return req(movieInfoWorkspaceEnd, "cubism.editor-model.movie-info.workspace-end");
    }

    VerifiedMethodCallSite movieInfoFadeInMsec() {
        return req(movieInfoFadeInMsec, "cubism.editor-model.movie-info.fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeInMsec() {
        return req(movieInfoSetFadeInMsec, "cubism.editor-model.movie-info.set-fade-in-msec");
    }

    VerifiedMethodCallSite movieInfoFadeOutMsec() {
        return req(movieInfoFadeOutMsec, "cubism.editor-model.movie-info.fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoSetFadeOutMsec() {
        return req(movieInfoSetFadeOutMsec, "cubism.editor-model.movie-info.set-fade-out-msec");
    }

    VerifiedMethodCallSite movieInfoBezierRestricted() {
        return req(movieInfoBezierRestricted, "cubism.editor-model.movie-info.bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoSetBezierRestricted() {
        return req(movieInfoSetBezierRestricted, "cubism.editor-model.movie-info.set-bezier-restricted");
    }

    VerifiedMethodCallSite movieInfoBackground() {
        return req(movieInfoBackground, "cubism.editor-model.movie-info.background");
    }

    VerifiedMethodCallSite movieInfoSetBackground() {
        return req(movieInfoSetBackground, "cubism.editor-model.movie-info.set-background");
    }

    VerifiedMethodCallSite movieInfoFrameIndexType() {
        return req(movieInfoFrameIndexType, "cubism.editor-model.movie-info.frame-index-type");
    }

    VerifiedMethodCallSite movieInfoSetFrameIndexType() {
        return req(movieInfoSetFrameIndexType, "cubism.editor-model.movie-info.set-frame-index-type");
    }

    VerifiedMethodCallSite movieInfoDurationLock() {
        return req(movieInfoDurationLock, "cubism.editor-model.movie-info.duration-lock");
    }

    VerifiedMethodCallSite movieInfoSetDurationLock() {
        return req(movieInfoSetDurationLock, "cubism.editor-model.movie-info.set-duration-lock");
    }

    VerifiedMethodCallSite sceneSourceTargetVersion() {
        return req(sceneSourceTargetVersion, "cubism.editor-model.scene-source.target-version");
    }

    VerifiedMethodCallSite sceneSourceSetTargetVersion() {
        return req(sceneSourceSetTargetVersion, "cubism.editor-model.scene-source.set-target-version");
    }

    VerifiedMethodCallSite animationTargetVersion() {
        return req(animationTargetVersion, "cubism.editor-model.animation.target-version");
    }

    VerifiedMethodCallSite animationSetTargetVersion() {
        return req(animationSetTargetVersion, "cubism.editor-model.animation.set-target-version");
    }

    VerifiedMethodCallSite animationSetSmoothCurveLegacyMode() {
        return req(animationSetSmoothCurveLegacyMode, "cubism.editor-model.animation.set-smooth-curve-legacy-mode");
    }

    VerifiedClassCheck colorClass() {
        return req(colorClass, "cubism.editor-model.color.class");
    }

    VerifiedMethodCallSite colorRed() {
        return req(colorRed, "cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite colorGreen() {
        return req(colorGreen, "cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorBlue() {
        return req(colorBlue, "cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorAlpha() {
        return req(colorAlpha, "cubism.editor-model.color.alpha");
    }

    VerifiedFieldHandle animTargetVersionUnselected() {
        return req(animTargetVersionUnselected, "cubism.editor-model.anim-target-version.unselected");
    }

    VerifiedFieldHandle animTargetVersionForMovie() {
        return req(animTargetVersionForMovie, "cubism.editor-model.anim-target-version.for-movie");
    }

    VerifiedFieldHandle animTargetVersionForUnitySdk() {
        return req(animTargetVersionForUnitySdk, "cubism.editor-model.anim-target-version.for-unity-sdk");
    }

    VerifiedFieldHandle animTargetVersionForSdk() {
        return req(animTargetVersionForSdk, "cubism.editor-model.anim-target-version.for-sdk");
    }

    VerifiedFieldHandle animTargetVersionForAePlugin() {
        return req(animTargetVersionForAePlugin, "cubism.editor-model.anim-target-version.for-ae-plugin");
    }

    VerifiedFieldHandle frameIndexTypeZeroIndex() {
        return req(frameIndexTypeZeroIndex, "cubism.editor-model.frame-index-type.zero-index");
    }

    VerifiedFieldHandle frameIndexTypeOneIndex() {
        return req(frameIndexTypeOneIndex, "cubism.editor-model.frame-index-type.one-index");
    }

    VerifiedMethodCallSite sceneSourceSetTag() {
        return req(sceneSourceSetTag, "cubism.editor-model.scene-source.set-tag");
    }

    VerifiedMethodCallSite sceneSourceTag() {
        return req(sceneSourceTag, "cubism.editor-model.scene-source.tag");
    }

    VerifiedMethodCallSite sceneSourceSetMarker() {
        return req(sceneSourceSetMarker, "cubism.editor-model.scene-source.set-marker");
    }

    VerifiedMethodCallSite sceneSourceMovieInfo() {
        return req(sceneSourceMovieInfo, "cubism.editor-model.scene-source.movie-info");
    }

    VerifiedMethodCallSite sceneSourceRootTrack() {
        return req(sceneSourceRootTrack, "cubism.editor-model.scene-source.root-track");
    }

    VerifiedMethodCallSite sceneSourceMarker() {
        return req(sceneSourceMarker, "cubism.editor-model.scene-source.marker");
    }

    VerifiedMethodCallSite sceneSourceSceneInstances() {
        return req(sceneSourceSceneInstances, "cubism.editor-model.scene-source.scene-instances");
    }

    VerifiedMethodCallSite sceneInstanceCurrentTime() {
        return req(sceneInstanceCurrentTime, "cubism.editor-model.scene-instance.current-time");
    }

    VerifiedMethodCallSite idValue() {
        return req(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite sceneSourceGuid() {
        return req(sceneSourceGuid, "cubism.editor-model.scene-source.guid");
    }

    VerifiedMethodCallSite textLayerCreateSample() {
        return req(textLayerCreateSample, "cubism.editor-model.text-layer.create-sample");
    }

    VerifiedMethodCallSite textLayerSetText() {
        return req(textLayerSetText, "cubism.editor-model.text-layer.set-text");
    }

    VerifiedMethodCallSite textLayerSetDirty() {
        return req(textLayerSetDirty, "cubism.editor-model.text-layer.set-dirty");
    }

    VerifiedMethodCallSite textLayerText() {
        return req(textLayerText, "cubism.editor-model.text-layer.text");
    }

    VerifiedMethodCallSite textLayerSetFontSize() {
        return req(textLayerSetFontSize, "cubism.editor-model.text-layer.set-font-size");
    }

    VerifiedMethodCallSite textLayerSetFont() {
        return req(textLayerSetFont, "cubism.editor-model.text-layer.set-font");
    }

    VerifiedMethodCallSite textLayerSetFillColor() {
        return req(textLayerSetFillColor, "cubism.editor-model.text-layer.set-fill-color");
    }

    VerifiedMethodCallSite textLayerSetDrawColor() {
        return req(textLayerSetDrawColor, "cubism.editor-model.text-layer.set-draw-color");
    }

    VerifiedMethodCallSite textLayerSetStrokeWidth() {
        return req(textLayerSetStrokeWidth, "cubism.editor-model.text-layer.set-stroke-width");
    }

    VerifiedMethodCallSite textLayerSetLineFeed() {
        return req(textLayerSetLineFeed, "cubism.editor-model.text-layer.set-line-feed");
    }

    VerifiedMethodCallSite textLayerSetVerticalLine() {
        return req(textLayerSetVerticalLine, "cubism.editor-model.text-layer.set-vertical-line");
    }

    VerifiedMethodCallSite textLayerSetTextAlign() {
        return req(textLayerSetTextAlign, "cubism.editor-model.text-layer.set-text-align");
    }

    VerifiedMethodCallSite textLayerSetCap() {
        return req(textLayerSetCap, "cubism.editor-model.text-layer.set-cap");
    }

    VerifiedMethodCallSite textLayerSetJoin() {
        return req(textLayerSetJoin, "cubism.editor-model.text-layer.set-join");
    }

    VerifiedMethodCallSite textLayerSetMiterLimit() {
        return req(textLayerSetMiterLimit, "cubism.editor-model.text-layer.set-miter-limit");
    }

    VerifiedMethodCallSite movieInfoCenter() {
        return req(movieInfoCenter, "cubism.editor-model.movie-info.center");
    }

    VerifiedMethodCallSite sceneInstanceRootTrack() {
        return req(sceneInstanceRootTrack, "cubism.editor-model.scene-instance.root-track");
    }

    VerifiedClassCheck sceneInstanceClass() {
        return req(sceneInstanceClass, "cubism.editor-model.scene-instance.class");
    }

    VerifiedMethodCallSite sceneInstanceAllTracks() {
        return req(sceneInstanceAllTracks, "cubism.editor-model.scene-instance.all-tracks");
    }

    VerifiedClassCheck animationFileContentClass() {
        return req(animationFileContentClass, "cubism.editor-model.animation-file-content.class");
    }

    VerifiedClassCheck movieInfoClass() {
        return req(movieInfoClass, "cubism.editor-model.movie-info.class");
    }

    VerifiedClassCheck sceneSourceClass() {
        return req(sceneSourceClass, "cubism.editor-model.scene-source.class");
    }

    VerifiedClassCheck ldColorClass() {
        return req(ldColorClass, "cubism.editor-model.ld-color.class");
    }

    VerifiedClassCheck resourceManagerClass() {
        return req(resourceManagerClass, "cubism.editor-model.resource-manager.class");
    }

    VerifiedClassCheck resourceGroupClass() {
        return req(resourceGroupClass, "cubism.editor-model.resource-group.class");
    }

    VerifiedMethodCallSite vectorX() {
        return req(vectorX, "cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return req(vectorY, "cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite floatColorRed() {
        return req(floatColorRed, "cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return req(floatColorGreen, "cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return req(floatColorBlue, "cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return req(floatColorAlpha, "cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorSetRed() {
        return req(floatColorSetRed, "cubism.editor-model.float-color.set-red");
    }

    VerifiedMethodCallSite floatColorSetGreen() {
        return req(floatColorSetGreen, "cubism.editor-model.float-color.set-green");
    }

    VerifiedMethodCallSite floatColorSetBlue() {
        return req(floatColorSetBlue, "cubism.editor-model.float-color.set-blue");
    }

    VerifiedMethodCallSite floatColorSetAlpha() {
        return req(floatColorSetAlpha, "cubism.editor-model.float-color.set-alpha");
    }

    private static VerifiedMethodCallSite bind(final VerifiedCallSiteBundle b, final String alias) {
        return b.bindOptional(alias);
    }

    private static VerifiedClassCheck bindClass(final VerifiedCallSiteBundle b, final String alias) {
        return b.bindClassOptional(alias);
    }

    private static VerifiedFieldHandle bindStaticField(final VerifiedCallSiteBundle b, final String alias) {
        return b.bindStaticFieldOptional(alias);
    }

    private static <T> T req(final T handle, final String alias) {
        return EditorTimelineCallSites.require(handle, alias);
    }
}
