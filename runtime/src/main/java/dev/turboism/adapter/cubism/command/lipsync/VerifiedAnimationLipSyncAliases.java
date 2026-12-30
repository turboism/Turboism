package dev.turboism.adapter.cubism.command.lipsync;

/** Selector aliases for animation LipSync audio keyframe baking and volume-type persistence. */
public final class VerifiedAnimationLipSyncAliases {

    private VerifiedAnimationLipSyncAliases() {}

    /** Selector alias for {@code CMvTrack_JavaSoundTrack_Source}. */
    public static final String ANIMATION_JAVA_SOUND_TRACK_CLASS =
            "cubism.editor-command.animation.java-sound-track.class";

    /** Selector alias for {@code CMvTrack_Scene_Source}. */
    public static final String ANIMATION_SCENE_TRACK_CLASS = "cubism.editor-command.animation.scene-track.class";

    /** Selector alias for {@code CMvTrack_JavaSoundTrack_Source.getSoundLevel(Progress)}. */
    public static final String ANIMATION_JAVA_SOUND_TRACK_GET_SOUND_LEVEL =
            "cubism.editor-command.animation.java-sound-track.get-sound-level";

    /** Selector alias for {@code CMvTrack_Scene_Source.getSoundLevel(Progress)}. */
    public static final String ANIMATION_SCENE_TRACK_GET_SOUND_LEVEL =
            "cubism.editor-command.animation.scene-track.get-sound-level";

    /** Selector alias for {@code IMvSoundTrack.getSoundStartFrame()}. */
    public static final String ANIMATION_SOUND_TRACK_GET_START_FRAME =
            "cubism.editor-command.animation.sound-track.get-start-frame";

    /** Selector alias for {@code CMvTrack_Source.getStart()}. */
    public static final String ANIMATION_TRACK_GET_START = "cubism.editor-command.animation.track.get-start";

    /** Selector alias for {@code CMvTrack_Source.getEnd()}. */
    public static final String ANIMATION_TRACK_GET_END = "cubism.editor-command.animation.track.get-end";

    /** Selector alias for {@code CMvTrack_Source.isMuted()}. */
    public static final String ANIMATION_TRACK_GET_MUTE = "cubism.editor-command.animation.track.get-mute";

    /** Selector alias for {@code CMvTrack_Source.getSoundEffect()}. */
    public static final String ANIMATION_TRACK_GET_SOUND_EFFECT =
            "cubism.editor-command.animation.track.get-sound-effect";

    /** Selector alias for {@code CMvEffect_Sound.attrVolume}. */
    public static final String ANIMATION_SOUND_EFFECT_ATTR_VOLUME =
            "cubism.editor-command.animation.sound-effect.attr-volume";

    /** Selector alias for {@code MovieInfo.getFps()}. */
    public static final String ANIMATION_MOVIE_INFO_GET_FPS = "cubism.editor-command.animation.movie-info.get-fps";

    /** Selector alias for {@code MovieSoundLevel.getLevel01(double)}. */
    public static final String ANIMATION_MOVIE_SOUND_LEVEL_GET_LEVEL01 =
            "cubism.editor-command.animation.movie-sound-level.get-level01";

    /** Selector alias for {@code Progress}. */
    public static final String ANIMATION_PROGRESS_CLASS = "cubism.editor-command.animation.progress.class";

    /** Selector alias for {@code CAttr_F.getValueData()}. */
    public static final String ANIMATION_ATTR_F_GET_VALUE_DATA =
            "cubism.editor-command.animation.attr-f.get-value-data";

    /** Selector alias for {@code CAttr_F.getKeyFrames()}. */
    public static final String ANIMATION_ATTR_F_GET_KEY_FRAMES =
            "cubism.editor-command.animation.attr-f.get-key-frames";

    /** Selector alias for {@code CMutableSequence}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_CLASS =
            "cubism.editor-command.animation.mutable-sequence.class";

    /** Selector alias for {@code CMutableSequence.removeDoubleValueAuto(int)}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO =
            "cubism.editor-command.animation.mutable-sequence.remove-double-value-auto";

    /** Selector alias for {@code CMutableSequence.setDoubleValueAuto(int, double)}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO =
            "cubism.editor-command.animation.mutable-sequence.set-double-value-auto";

    /** Selector alias for {@code CMutableSequence.getDoubleValue(int)}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_GET_DOUBLE_VALUE =
            "cubism.editor-command.animation.mutable-sequence.get-double-value";

    /** Selector alias for {@code CMutableSequence.forceUpdate()}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_FORCE_UPDATE =
            "cubism.editor-command.animation.mutable-sequence.force-update";

    /** Selector alias for {@code CMvEffect_LipSync} track-output volume type constant. */
    public static final String ANIMATION_LIPSYNC_VOLUME_TYPE_TRACK_OUTPUT =
            "cubism.editor-command.animation.lipsync.volume-type-track-output";

    /** Selector alias for {@code CMvEffect_LipSync} sound-source volume type constant. */
    public static final String ANIMATION_LIPSYNC_VOLUME_TYPE_SOUND_SOURCE =
            "cubism.editor-command.animation.lipsync.volume-type-sound-source";
}
