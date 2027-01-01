package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationFrameIndexType;
import dev.turboism.sdk.cubism.model.AnimationTargetVersion;

/**
 * Typed enum and selector routing helpers over {@link GeneratedEditorTimelineCallSites}.
 */
final class TimelineCallSiteRouting {

    private TimelineCallSiteRouting() {}

    static VerifiedFieldHandle curveTypeHandle(
            final GeneratedEditorTimelineCallSites handles, final AnimationCurveType curveType) {
        final GeneratedTimelineTrackCurveCallSites trackCurve = handles.trackCurve();
        return switch (curveType) {
            case LINEAR -> trackCurve.curveTypeLinear();
            case BEZIER -> trackCurve.curveTypeBezier();
            case SMOOTH -> trackCurve.curveTypeSmooth();
            case STEP -> trackCurve.curveTypeStep();
            case INVERSE_STEP -> trackCurve.curveTypeInverseStep();
        };
    }

    static VerifiedFieldHandle animTargetVersionHandle(
            final GeneratedEditorTimelineCallSites handles, final AnimationTargetVersion version) {
        final GeneratedTimelineSceneMovieCallSites sceneMovie = handles.sceneMovie();
        return switch (version) {
            case UNSELECTED -> sceneMovie.animTargetVersionUnselected();
            case FOR_MOVIE -> sceneMovie.animTargetVersionForMovie();
            case FOR_UNITY_SDK -> sceneMovie.animTargetVersionForUnitySdk();
            case FOR_SDK -> sceneMovie.animTargetVersionForSdk();
            case FOR_AE_PLUGIN -> sceneMovie.animTargetVersionForAePlugin();
        };
    }

    static VerifiedFieldHandle frameIndexTypeHandle(
            final GeneratedEditorTimelineCallSites handles, final AnimationFrameIndexType frameIndexType) {
        final GeneratedTimelineSceneMovieCallSites sceneMovie = handles.sceneMovie();
        return switch (frameIndexType) {
            case ZERO_INDEX -> sceneMovie.frameIndexTypeZeroIndex();
            case ONE_INDEX -> sceneMovie.frameIndexTypeOneIndex();
        };
    }

    static VerifiedFieldHandle staticFieldHandle(final GeneratedEditorTimelineCallSites handles, final String alias) {
        final GeneratedTimelineTrackCurveCallSites trackCurve = handles.trackCurve();
        final GeneratedTimelineSceneMovieCallSites sceneMovie = handles.sceneMovie();
        return switch (alias) {
            case "cubism.editor-model.curve-type.bezier" -> trackCurve.curveTypeBezier();
            case "cubism.editor-model.curve-type.inverse-step" -> trackCurve.curveTypeInverseStep();
            case "cubism.editor-model.curve-type.linear" -> trackCurve.curveTypeLinear();
            case "cubism.editor-model.curve-type.smooth" -> trackCurve.curveTypeSmooth();
            case "cubism.editor-model.curve-type.step" -> trackCurve.curveTypeStep();
            case "cubism.editor-model.anim-target-version.unselected" -> sceneMovie.animTargetVersionUnselected();
            case "cubism.editor-model.anim-target-version.for-movie" -> sceneMovie.animTargetVersionForMovie();
            case "cubism.editor-model.anim-target-version.for-unity-sdk" -> sceneMovie.animTargetVersionForUnitySdk();
            case "cubism.editor-model.anim-target-version.for-sdk" -> sceneMovie.animTargetVersionForSdk();
            case "cubism.editor-model.anim-target-version.for-ae-plugin" -> sceneMovie.animTargetVersionForAePlugin();
            case "cubism.editor-model.frame-index-type.zero-index" -> sceneMovie.frameIndexTypeZeroIndex();
            case "cubism.editor-model.frame-index-type.one-index" -> sceneMovie.frameIndexTypeOneIndex();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported timeline static field alias: " + alias,
                        null);
        };
    }

    static VerifiedClassCheck classCheck(final GeneratedEditorTimelineCallSites handles, final String alias) {
        final GeneratedTimelineSceneMovieCallSites sceneMovie = handles.sceneMovie();
        final GeneratedTimelineTrackCurveCallSites trackCurve = handles.trackCurve();
        final GeneratedTimelineEditLifecycleCallSites editLifecycle = handles.editLifecycle();
        final GeneratedTimelineParameterGroupCallSites parameterGroup = handles.parameterGroup();
        final GeneratedTimelinePointCurveCallSites pointCurve = handles.pointCurve();
        return switch (alias) {
            case "cubism.editor-model.resource-manager.class" -> sceneMovie.resourceManagerClass();
            case "cubism.editor-model.resource-group.class" -> sceneMovie.resourceGroupClass();
            case "cubism.editor-model.art-path-point.class" -> trackCurve.artPathPointClass();
            case "cubism.editor-model.drawable-form.class" -> trackCurve.drawableFormClass();
            case "cubism.editor-model.deformer-form.class" -> trackCurve.deformerFormClass();
            case "cubism.editor-model.rotation-form.class" -> trackCurve.rotationFormClass();
            case "cubism.editor-model.art-path-form.class" -> trackCurve.artPathFormClass();
            case "cubism.editor-model.animation-file-content.class" -> sceneMovie.animationFileContentClass();
            case "cubism.editor-model.animation-template-data.class" -> editLifecycle.animationTemplateDataClass();
            case "cubism.editor-model.attr.class" -> trackCurve.attrClass();
            case "cubism.editor-model.bezier-ctrl-point.class" -> trackCurve.bezierCtrlPointClass();
            case "cubism.editor-model.bezier-point.class" -> trackCurve.bezierPointClass();
            case "cubism.editor-model.effect-eye-blink.class" -> trackCurve.effectEyeBlinkClass();
            case "cubism.editor-model.effect-form-edit.class" -> trackCurve.effectFormEditClass();
            case "cubism.editor-model.effect-lip-sync.class" -> trackCurve.effectLipSyncClass();
            case "cubism.editor-model.effect-manager.class" -> trackCurve.effectManagerClass();
            case "cubism.editor-model.effect-scene-track.class" -> trackCurve.effectSceneTrackClass();
            case "cubism.editor-model.effect.class" -> trackCurve.effectClass();
            case "cubism.editor-model.ld-color.class" -> sceneMovie.ldColorClass();
            case "cubism.editor-model.movie-info.class" -> sceneMovie.movieInfoClass();
            case "cubism.editor-model.scene-instance.class" -> sceneMovie.sceneInstanceClass();
            case "cubism.editor-model.scene-source.class" -> sceneMovie.sceneSourceClass();
            case "cubism.editor-model.selected-attr-row-info.class" -> editLifecycle.selectedAttrRowInfoClass();
            case "cubism.editor-model.track-group.class" -> trackCurve.trackGroupClass();
            case "cubism.editor-model.track-source.class" -> trackCurve.trackSourceClass();
            case "cubism.editor-model.vector2.class" -> sceneMovie.vector2Class();
            case "cubism.editor-model.param-ctrl-group-effect.class" -> editLifecycle.paramCtrlGroupEffectClass();
            case "cubism.editor-model.effect-parameter.class" -> parameterGroup.effectParameterClass();
            case "cubism.editor-model.mv-parameter-group.class" -> parameterGroup.mvParameterGroupClass();
            case "cubism.editor-model.effect-visual-default.class" -> parameterGroup.effectVisualDefaultClass();
            case "cubism.editor-model.attr-i.class" -> parameterGroup.attrIClass();
            case "cubism.editor-model.xy-tns-sequence.class" -> pointCurve.xyTnsSequenceClass();
            case "cubism.editor-model.pt-tns.class" -> pointCurve.ptTnsClass();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported timeline class check alias: " + alias,
                        null);
        };
    }

    static VerifiedFieldHandle fadeOptionKeyHandle(final GeneratedEditorTimelineCallSites handles, final String alias) {
        final GeneratedTimelineTrackCurveCallSites trackCurve = handles.trackCurve();
        return switch (alias) {
            case "cubism.editor-model.attr.option-key-fade-in-msec" -> trackCurve.attrOptionKeyFadeInMsec();
            case "cubism.editor-model.attr.option-key-fade-out-msec" -> trackCurve.attrOptionKeyFadeOutMsec();
            default ->
                throw new VerifiedAccessException(
                        alias,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Unsupported fade option key alias: " + alias,
                        null);
        };
    }
}
