package dev.turboism.adapter.cubism.command.fade;

/**
 * Cubism 5.3.00+ fade-setting and fade-reflection selector aliases externalized in
 * {@code compatibility/cubism/verification-src/editor-command-animation.json}.
 */
public final class VerifiedFadeCommandAliases {

    private VerifiedFadeCommandAliases() {}

    /** Alias for {@code CAnimationSceneDoc.getAnimationContent()}. */
    public static final String ANIMATION_SCENE_DOC_ANIMATION_CONTENT =
            "cubism.editor-command.animation.scene-doc.animation-content";

    /** Alias for {@code CAnimationFileContent.getSceneDocs()}. */
    public static final String ANIMATION_CONTENT_SCENE_DOCS =
            "cubism.editor-command.animation.animation-content.scene-docs";

    /** Alias for {@code CAnimationSceneSource.getSceneName()}. */
    public static final String ANIMATION_SCENE_SOURCE_SCENE_NAME =
            "cubism.editor-command.animation.scene-source.scene-name";

    /** Alias for {@code CAnimationSceneSource.getGuid()}. */
    public static final String ANIMATION_SCENE_SOURCE_GUID = "cubism.editor-command.animation.scene-source.guid";

    /** Alias for {@code CAnimationSceneSource.getTimelineInfo()}. */
    public static final String ANIMATION_SCENE_SOURCE_TIMELINE_INFO =
            "cubism.editor-command.animation.scene-source.timeline-info";

    /** Alias for {@code CAnimationSceneSource.getTrackSource(CMvTrackGuid)}. */
    public static final String ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE =
            "cubism.editor-command.animation.scene-source.get-track-source";

    /** Alias for {@code CAnimationSceneEditMode.getSelector()}. */
    public static final String ANIMATION_SCENE_EDIT_MODE_SELECTOR =
            "cubism.editor-command.animation.scene-edit-mode.selector";

    /** Alias for {@code CTrackSelector.getSelectedGuids()}. */
    public static final String ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS =
            "cubism.editor-command.animation.track-selector.selected-guids";

    /** Alias for {@code CMvTrackGuid} class check. */
    public static final String ANIMATION_TRACK_GUID_CLASS = "cubism.editor-command.animation.track-guid.class";

    /** Alias for {@code CMvTrack_Live2DModel_Source} class check. */
    public static final String ANIMATION_LIVE2D_MODEL_TRACK_CLASS =
            "cubism.editor-command.animation.live2d-model-track.class";

    /** Alias for {@code CMvTrack_Live2DModel_Source.getModelSourceFile()}. */
    public static final String ANIMATION_LIVE2D_MODEL_TRACK_MODEL_SOURCE_FILE =
            "cubism.editor-command.animation.live2d-model-track.model-source-file";

    /** Alias for timeline info active track accessor. */
    public static final String ANIMATION_TIMELINE_INFO_ACTIVE_TRACK =
            "cubism.editor-command.animation.timeline-info.active-track";

    /** Alias for timeline info selected attributes accessor. */
    public static final String ANIMATION_TIMELINE_INFO_SELECTED_ATTRS =
            "cubism.editor-command.animation.timeline-info.selected-attrs";

    /** Alias for {@code ICMvEffect.Companion} static field. */
    public static final String ANIMATION_EFFECT_COMPANION = "cubism.editor-command.animation.effect.companion";

    /** Alias for {@code ICMvEffect.Companion} attribute fade-in option key getter. */
    public static final String ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN =
            "cubism.editor-command.animation.effect.companion.key-attr-fade-in";

    /** Alias for {@code ICMvEffect.Companion} attribute fade-out option key getter. */
    public static final String ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT =
            "cubism.editor-command.animation.effect.companion.key-attr-fade-out";

    static final String ANIMATION_SCENE_SOURCE_ALL_TRACKS = "cubism.editor-command.animation.scene-source.all-tracks";
    static final String ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT =
            "cubism.editor-command.animation.scene-edit-mode.begin-edit";
    static final String ANIMATION_SCENE_EDIT_MODE_END_EDIT = "cubism.editor-command.animation.scene-edit-mode.end-edit";
    static final String ANIMATION_MOVIE_INFO_GET_FADE_IN = "cubism.editor-command.animation.movie-info.get-fade-in";
    static final String ANIMATION_MOVIE_INFO_SET_FADE_IN = "cubism.editor-command.animation.movie-info.set-fade-in";
    static final String ANIMATION_MOVIE_INFO_GET_FADE_OUT = "cubism.editor-command.animation.movie-info.get-fade-out";
    static final String ANIMATION_MOVIE_INFO_SET_FADE_OUT = "cubism.editor-command.animation.movie-info.set-fade-out";
    static final String ANIMATION_MODEL_TRACK_CLASS = "cubism.editor-command.animation.model-track.class";
    static final String ANIMATION_TRACK_GET_NAME = "cubism.editor-command.animation.track.get-name";
    static final String ANIMATION_MODEL_TRACK_GET_KEY_PARAM =
            "cubism.editor-command.animation.model-track.get-key-param";
    static final String ANIMATION_EFFECT_GET_ATTR_LIST = "cubism.editor-command.animation.effect.get-attr-list";
    static final String ANIMATION_ATTR_IS_EDITABLE = "cubism.editor-command.animation.attr.is-editable";
    static final String ANIMATION_ATTR_GET_ID = "cubism.editor-command.animation.attr.get-id";
    static final String ANIMATION_ID_VALUE = "cubism.editor-command.animation.id.value";
    static final String ANIMATION_ATTR_GET_OPTION_PARAM = "cubism.editor-command.animation.attr.get-option-param";
    static final String ANIMATION_ATTR_SET_OPTION_PARAM = "cubism.editor-command.animation.attr.set-option-param";
}
