package dev.turboism.adapter.cubism.command.fade;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Prebound host call sites, field handles, and class checks for Cubism 5.3.00+ fade-setting and
 * fade-reflection commands.
 */
public final class VerifiedFadeCommandCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    private final VerifiedMethodCallSite animationAttrGetId;
    private final VerifiedMethodCallSite animationAttrGetOptionParam;
    private final VerifiedMethodCallSite animationAttrIsEditable;
    private final VerifiedMethodCallSite animationAttrSetOptionParam;
    private final VerifiedMethodCallSite animationContentSceneDocs;
    private final VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeIn;
    private final VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeOut;
    private final VerifiedMethodCallSite animationEffectGetAttrList;
    private final VerifiedMethodCallSite animationIdValue;
    private final VerifiedMethodCallSite animationLive2dModelTrackModelSourceFile;
    private final VerifiedMethodCallSite animationModelTrackGetKeyParam;
    private final VerifiedMethodCallSite animationMovieInfoGetFadeIn;
    private final VerifiedMethodCallSite animationMovieInfoGetFadeOut;
    private final VerifiedMethodCallSite animationMovieInfoSetFadeIn;
    private final VerifiedMethodCallSite animationMovieInfoSetFadeOut;
    private final VerifiedMethodCallSite animationSceneDocAnimationContent;
    private final VerifiedMethodCallSite animationSceneEditModeBeginEdit;
    private final VerifiedMethodCallSite animationSceneEditModeEndEdit;
    private final VerifiedMethodCallSite animationSceneEditModeSelector;
    private final VerifiedMethodCallSite animationSceneSourceAllTracks;
    private final VerifiedMethodCallSite animationSceneSourceGetTrackSource;
    private final VerifiedMethodCallSite animationSceneSourceGuid;
    private final VerifiedMethodCallSite animationSceneSourceSceneName;
    private final VerifiedMethodCallSite animationSceneSourceTimelineInfo;
    private final VerifiedMethodCallSite animationTimelineInfoActiveTrack;
    private final VerifiedMethodCallSite animationTimelineInfoSelectedAttrs;
    private final VerifiedMethodCallSite animationTrackGetName;
    private final VerifiedMethodCallSite animationTrackSelectorSelectedGuids;
    private final VerifiedFieldHandle animationEffectCompanionStaticField;
    private final VerifiedClassCheck animationLive2dModelTrackClass;
    private final VerifiedClassCheck animationModelTrackClass;
    private final VerifiedClassCheck animationTrackGuidClass;

    private VerifiedFadeCommandCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.animationAttrGetId = bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_ATTR_GET_ID);
        this.animationAttrGetOptionParam =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_ATTR_GET_OPTION_PARAM);
        this.animationAttrIsEditable = bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_ATTR_IS_EDITABLE);
        this.animationAttrSetOptionParam =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_ATTR_SET_OPTION_PARAM);
        this.animationContentSceneDocs = bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_CONTENT_SCENE_DOCS);
        this.animationEffectCompanionKeyAttrFadeIn =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN);
        this.animationEffectCompanionKeyAttrFadeOut =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT);
        this.animationEffectGetAttrList =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_EFFECT_GET_ATTR_LIST);
        this.animationIdValue = bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_ID_VALUE);
        this.animationLive2dModelTrackModelSourceFile =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_MODEL_SOURCE_FILE);
        this.animationModelTrackGetKeyParam =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM);
        this.animationMovieInfoGetFadeIn =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_IN);
        this.animationMovieInfoGetFadeOut =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT);
        this.animationMovieInfoSetFadeIn =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_IN);
        this.animationMovieInfoSetFadeOut =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT);
        this.animationSceneDocAnimationContent =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_DOC_ANIMATION_CONTENT);
        this.animationSceneEditModeBeginEdit =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT);
        this.animationSceneEditModeEndEdit =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT);
        this.animationSceneEditModeSelector =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_SELECTOR);
        this.animationSceneSourceAllTracks =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS);
        this.animationSceneSourceGetTrackSource =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE);
        this.animationSceneSourceGuid = bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GUID);
        this.animationSceneSourceSceneName =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_SCENE_NAME);
        this.animationSceneSourceTimelineInfo =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_TIMELINE_INFO);
        this.animationTimelineInfoActiveTrack =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_ACTIVE_TRACK);
        this.animationTimelineInfoSelectedAttrs =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_SELECTED_ATTRS);
        this.animationTrackGetName = bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_TRACK_GET_NAME);
        this.animationTrackSelectorSelectedGuids =
                bundle.bindOptional(VerifiedFadeCommandAliases.ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS);
        this.animationEffectCompanionStaticField =
                bundle.bindStaticFieldOptional(VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION);
        this.animationLive2dModelTrackClass =
                bundle.bindClassOptional(VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_CLASS);
        this.animationModelTrackClass =
                bundle.bindClassOptional(VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_CLASS);
        this.animationTrackGuidClass = bundle.bindClassOptional(VerifiedFadeCommandAliases.ANIMATION_TRACK_GUID_CLASS);
    }

    /**
     * Opens a bound call-site table for the given verified animation command resolver.
     *
     * @param resolver verified animation command resolver
     * @return opened {@link VerifiedFadeCommandCallSites}
     */
    public static VerifiedFadeCommandCallSites open(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, VerifiedFadeCommandCallSites::new);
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

    VerifiedMethodCallSite animationAttrGetId() {
        return require(animationAttrGetId, VerifiedFadeCommandAliases.ANIMATION_ATTR_GET_ID);
    }

    VerifiedMethodCallSite animationAttrGetOptionParam() {
        return require(animationAttrGetOptionParam, VerifiedFadeCommandAliases.ANIMATION_ATTR_GET_OPTION_PARAM);
    }

    VerifiedMethodCallSite animationAttrIsEditable() {
        return require(animationAttrIsEditable, VerifiedFadeCommandAliases.ANIMATION_ATTR_IS_EDITABLE);
    }

    VerifiedMethodCallSite animationAttrSetOptionParam() {
        return require(animationAttrSetOptionParam, VerifiedFadeCommandAliases.ANIMATION_ATTR_SET_OPTION_PARAM);
    }

    VerifiedMethodCallSite animationContentSceneDocs() {
        return require(animationContentSceneDocs, VerifiedFadeCommandAliases.ANIMATION_CONTENT_SCENE_DOCS);
    }

    VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeIn() {
        return require(
                animationEffectCompanionKeyAttrFadeIn,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN);
    }

    VerifiedMethodCallSite animationEffectCompanionKeyAttrFadeOut() {
        return require(
                animationEffectCompanionKeyAttrFadeOut,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT);
    }

    VerifiedMethodCallSite animationEffectGetAttrList() {
        return require(animationEffectGetAttrList, VerifiedFadeCommandAliases.ANIMATION_EFFECT_GET_ATTR_LIST);
    }

    VerifiedMethodCallSite animationIdValue() {
        return require(animationIdValue, VerifiedFadeCommandAliases.ANIMATION_ID_VALUE);
    }

    VerifiedMethodCallSite animationLive2dModelTrackModelSourceFile() {
        return require(
                animationLive2dModelTrackModelSourceFile,
                VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_MODEL_SOURCE_FILE);
    }

    VerifiedMethodCallSite animationModelTrackGetKeyParam() {
        return require(animationModelTrackGetKeyParam, VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM);
    }

    VerifiedMethodCallSite animationMovieInfoGetFadeIn() {
        return require(animationMovieInfoGetFadeIn, VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_IN);
    }

    VerifiedMethodCallSite animationMovieInfoGetFadeOut() {
        return require(animationMovieInfoGetFadeOut, VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT);
    }

    VerifiedMethodCallSite animationMovieInfoSetFadeIn() {
        return require(animationMovieInfoSetFadeIn, VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_IN);
    }

    VerifiedMethodCallSite animationMovieInfoSetFadeOut() {
        return require(animationMovieInfoSetFadeOut, VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT);
    }

    VerifiedMethodCallSite animationSceneDocAnimationContent() {
        return require(
                animationSceneDocAnimationContent, VerifiedFadeCommandAliases.ANIMATION_SCENE_DOC_ANIMATION_CONTENT);
    }

    VerifiedMethodCallSite animationSceneEditModeBeginEdit() {
        return require(
                animationSceneEditModeBeginEdit, VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT);
    }

    VerifiedMethodCallSite animationSceneEditModeEndEdit() {
        return require(animationSceneEditModeEndEdit, VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT);
    }

    VerifiedMethodCallSite animationSceneEditModeSelector() {
        return require(animationSceneEditModeSelector, VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_SELECTOR);
    }

    VerifiedMethodCallSite animationSceneSourceAllTracks() {
        return require(animationSceneSourceAllTracks, VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS);
    }

    VerifiedMethodCallSite animationSceneSourceGetTrackSource() {
        return require(
                animationSceneSourceGetTrackSource, VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE);
    }

    VerifiedMethodCallSite animationSceneSourceGuid() {
        return require(animationSceneSourceGuid, VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GUID);
    }

    VerifiedMethodCallSite animationSceneSourceSceneName() {
        return require(animationSceneSourceSceneName, VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_SCENE_NAME);
    }

    VerifiedMethodCallSite animationSceneSourceTimelineInfo() {
        return require(
                animationSceneSourceTimelineInfo, VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_TIMELINE_INFO);
    }

    VerifiedMethodCallSite animationTimelineInfoActiveTrack() {
        return require(
                animationTimelineInfoActiveTrack, VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_ACTIVE_TRACK);
    }

    VerifiedMethodCallSite animationTimelineInfoSelectedAttrs() {
        return require(
                animationTimelineInfoSelectedAttrs, VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_SELECTED_ATTRS);
    }

    VerifiedMethodCallSite animationTrackGetName() {
        return require(animationTrackGetName, VerifiedFadeCommandAliases.ANIMATION_TRACK_GET_NAME);
    }

    VerifiedMethodCallSite animationTrackSelectorSelectedGuids() {
        return require(
                animationTrackSelectorSelectedGuids,
                VerifiedFadeCommandAliases.ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS);
    }

    VerifiedFieldHandle animationEffectCompanionStaticField() {
        return require(animationEffectCompanionStaticField, VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION);
    }

    VerifiedClassCheck animationLive2dModelTrackClass() {
        return require(animationLive2dModelTrackClass, VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_CLASS);
    }

    VerifiedClassCheck animationModelTrackClass() {
        return require(animationModelTrackClass, VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_CLASS);
    }

    VerifiedClassCheck animationTrackGuidClass() {
        return require(animationTrackGuidClass, VerifiedFadeCommandAliases.ANIMATION_TRACK_GUID_CLASS);
    }

    @Override
    public void close() {
        bundle.close();
    }
}
