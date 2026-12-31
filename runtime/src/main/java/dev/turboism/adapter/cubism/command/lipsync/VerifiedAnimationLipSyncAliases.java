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

    /** Selector alias for {@code CMutableSequence.Companion}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_COMPANION =
            "cubism.editor-command.animation.mutable-sequence.companion";

    /** Selector alias for {@code CMutableSequence$a.a(CMutableSequence, Progress)} Bezier curve fitting. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_OPTIMIZE_CURVE =
            "cubism.editor-command.animation.mutable-sequence.optimize-curve";

    /** Selector alias for {@code CMutableSequence(CMvAttrF, double)} constructor. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_CREATE =
            "cubism.editor-command.animation.mutable-sequence.create";

    /** Selector alias for {@code CMutableSequence.clear()}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_CLEAR =
            "cubism.editor-command.animation.mutable-sequence.clear";

    /** Selector alias for {@code CMutableSequence.getPoints()}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_POINTS =
            "cubism.editor-command.animation.mutable-sequence.points";

    /** Selector alias for {@code CMutableSequence.getPoint(int)}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_POINT =
            "cubism.editor-command.animation.mutable-sequence.point";

    /** Selector alias for {@code CMutableSequence.getCurveType(int)}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_CURVE_TYPE =
            "cubism.editor-command.animation.mutable-sequence.curve-type";

    /** Selector alias for {@code CMutableSequence.setCurveType(int, CCurveType)}. */
    public static final String ANIMATION_MUTABLE_SEQUENCE_SET_CURVE_TYPE =
            "cubism.editor-command.animation.mutable-sequence.set-curve-type";

    /** Selector alias for {@code CBezierPt.getPos()}. */
    public static final String ANIMATION_BEZIER_POINT_POS = "cubism.editor-command.animation.bezier-point.pos";

    /** Selector alias for {@code CBezierPt.getValue()}. */
    public static final String ANIMATION_BEZIER_POINT_VALUE = "cubism.editor-command.animation.bezier-point.value";

    /** Selector alias for {@code CBezierPt.getPrev$cubism()}. */
    public static final String ANIMATION_BEZIER_POINT_PREV = "cubism.editor-command.animation.bezier-point.prev";

    /** Selector alias for {@code CBezierPt.getNext$cubism()}. */
    public static final String ANIMATION_BEZIER_POINT_NEXT = "cubism.editor-command.animation.bezier-point.next";

    /** Selector alias for {@code CBezierCtrlPt.getPosF()}. */
    public static final String ANIMATION_BEZIER_CTRL_POINT_POS =
            "cubism.editor-command.animation.bezier-ctrl-point.pos";

    /** Selector alias for {@code CBezierCtrlPt.getDoubleValue()}. */
    public static final String ANIMATION_BEZIER_CTRL_POINT_VALUE =
            "cubism.editor-command.animation.bezier-ctrl-point.value";

    /** Selector alias for {@code CBezierCtrlPt.isCorner$cubism()}. */
    public static final String ANIMATION_BEZIER_CTRL_POINT_CORNER =
            "cubism.editor-command.animation.bezier-ctrl-point.corner";

    /** Selector alias for {@code CBezierCtrlPt.setPosF(float)}. */
    public static final String ANIMATION_BEZIER_CTRL_POINT_SET_POS =
            "cubism.editor-command.animation.bezier-ctrl-point.set-pos";

    /** Selector alias for {@code CBezierCtrlPt.setDoubleValue$cubism(double)}. */
    public static final String ANIMATION_BEZIER_CTRL_POINT_SET_VALUE =
            "cubism.editor-command.animation.bezier-ctrl-point.set-value";

    /** Selector alias for {@code CBezierCtrlPt.setCorner$cubism(boolean)}. */
    public static final String ANIMATION_BEZIER_CTRL_POINT_SET_CORNER =
            "cubism.editor-command.animation.bezier-ctrl-point.set-corner";

    /** Selector alias for {@code SimpleUndo(String, ICopyable, a)} constructor. */
    public static final String ANIMATION_SIMPLE_UNDO_CREATE = "cubism.editor-command.animation.simple-undo.create";

    /** Selector alias for {@code CMvEffect_LipSync} track-output volume type constant. */
    public static final String ANIMATION_LIPSYNC_VOLUME_TYPE_TRACK_OUTPUT =
            "cubism.editor-command.animation.lipsync.volume-type-track-output";

    /** Selector alias for {@code CMvEffect_LipSync} sound-source volume type constant. */
    public static final String ANIMATION_LIPSYNC_VOLUME_TYPE_SOUND_SOURCE =
            "cubism.editor-command.animation.lipsync.volume-type-sound-source";
}
