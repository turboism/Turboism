package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;

/**
 * Prebound host call sites, field handles, and class checks for {@link EditorTimelineAccessCore}
 * and timeline projection helpers.
 */
public final class EditorTimelineCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final TimelineAnimationCallSites animation;
    private final TimelineSceneMovieCallSites sceneMovie;
    private final TimelineTrackCurveCallSites trackCurve;
    private final TimelinePasteParameterCallSites pasteParameter;
    private final TimelinePointCurveCallSites pointCurve;
    private final TimelineParameterGroupCallSites parameterGroup;
    private final TimelineEditLifecycleCallSites editLifecycle;
    private final TimelineAttributePropertiesCallSites attributeProperties;

    private EditorTimelineCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.animation = new TimelineAnimationCallSites(bundle);
        this.sceneMovie = new TimelineSceneMovieCallSites(bundle);
        this.trackCurve = new TimelineTrackCurveCallSites(bundle);
        this.pasteParameter = new TimelinePasteParameterCallSites(bundle);
        this.pointCurve = new TimelinePointCurveCallSites(bundle);
        this.parameterGroup = new TimelineParameterGroupCallSites(bundle);
        this.editLifecycle = new TimelineEditLifecycleCallSites(bundle);
        this.attributeProperties = new TimelineAttributePropertiesCallSites(bundle);
    }

    /**
     * Binds all timeline call sites, field handles, and class checks against the verified resolver.
     *
     * @param resolver verified Cubism member resolver
     * @return bound call-site bundle for timeline operations
     */
    public static EditorTimelineCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, EditorTimelineCallSites::new);
    }

    TimelineAnimationCallSites animation() {
        return animation;
    }

    TimelineSceneMovieCallSites sceneMovie() {
        return sceneMovie;
    }

    TimelineTrackCurveCallSites trackCurve() {
        return trackCurve;
    }

    TimelinePasteParameterCallSites pasteParameter() {
        return pasteParameter;
    }

    TimelinePointCurveCallSites pointCurve() {
        return pointCurve;
    }

    TimelineParameterGroupCallSites parameterGroup() {
        return parameterGroup;
    }

    TimelineEditLifecycleCallSites editLifecycle() {
        return editLifecycle;
    }

    TimelineAttributePropertiesCallSites attributeProperties() {
        return attributeProperties;
    }

    VerifiedFieldHandle curveTypeHandle(final dev.turboism.sdk.cubism.model.AnimationCurveType curveType) {
        return switch (curveType) {
            case LINEAR -> trackCurve.curveTypeLinear();
            case BEZIER -> trackCurve.curveTypeBezier();
            case SMOOTH -> trackCurve.curveTypeSmooth();
            case STEP -> trackCurve.curveTypeStep();
            case INVERSE_STEP -> trackCurve.curveTypeInverseStep();
        };
    }

    VerifiedFieldHandle animTargetVersionHandle(final dev.turboism.sdk.cubism.model.AnimationTargetVersion version) {
        return switch (version) {
            case UNSELECTED -> sceneMovie.animTargetVersionUnselected();
            case FOR_MOVIE -> sceneMovie.animTargetVersionForMovie();
            case FOR_UNITY_SDK -> sceneMovie.animTargetVersionForUnitySdk();
            case FOR_SDK -> sceneMovie.animTargetVersionForSdk();
            case FOR_AE_PLUGIN -> sceneMovie.animTargetVersionForAePlugin();
        };
    }

    VerifiedFieldHandle frameIndexTypeHandle(
            final dev.turboism.sdk.cubism.model.AnimationFrameIndexType frameIndexType) {
        return switch (frameIndexType) {
            case ZERO_INDEX -> sceneMovie.frameIndexTypeZeroIndex();
            case ONE_INDEX -> sceneMovie.frameIndexTypeOneIndex();
        };
    }

    VerifiedFieldHandle adaptTypeHandle(final dev.turboism.sdk.cubism.model.AnimationAttributeAdaptType adaptType) {
        return switch (adaptType) {
            case UNDEFINED -> attributeProperties.attrAdaptTypeUndefined();
            case ABSOLUTE -> attributeProperties.attrAdaptTypeAbsolute();
            case RELATIVE -> attributeProperties.attrAdaptTypeRelative();
        };
    }

    VerifiedFieldHandle staticFieldHandle(final String alias) {
        return switch (alias) {
            case "cubism.editor-model.attr-adapt-type.undefined" -> attributeProperties.attrAdaptTypeUndefined();
            case "cubism.editor-model.attr-adapt-type.absolute" -> attributeProperties.attrAdaptTypeAbsolute();
            case "cubism.editor-model.attr-adapt-type.relative" -> attributeProperties.attrAdaptTypeRelative();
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

    VerifiedClassCheck classCheck(final String alias) {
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
            case "cubism.editor-model.attr-adapt-type.class" -> attributeProperties.attrAdaptTypeClass();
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

    VerifiedFieldHandle fadeOptionKeyHandle(final String alias) {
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
}
