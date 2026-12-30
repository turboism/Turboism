package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Domain-scoped executor for animation fade-setting, fade-reflection, and lip-sync commands.
 *
 * <p>Gated on the independent {@link EditorCommandAnimationVerificationManifest} slice. Every
 * mutating operation guards against active edits ({@code isEditing}), registers a native
 * {@code ACUndoable} entry on the active {@code GroupUndo} inside a single native Undo step,
 * verifies Undo rollback on failure, and marks the scene dirty and repaints the timeline.</p>
 */
final class VerifiedAnimationEffectCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final String LIVE2D_PARAM_ATTR_PREFIX = "live2dParam_";
    private static final String OPTION_KEY_LIP_SYNC_VOLUME_TYPE = "lipSyncVolumeType";
    private static final double ATTR_VALUE_TOLERANCE = 1e-6;
    private static final double SOUND_MUTE_DB_THRESHOLD = -48.0;
    private static final Method LIST_ADD = resolveListAddMethod();

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.FADE_SETTING,
            EditorParameterizedCommand.REFLECT_FADE,
            EditorParameterizedCommand.LIPSYNC);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver animationCommandResolver;

    VerifiedAnimationEffectCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver animationCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.animationCommandResolver = animationCommandResolver;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        if (animationCommandResolver == null
                || !support.resolver().cubismVersion().equals(animationCommandResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(animationCommandResolver.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        return switch (request.command()) {
            case FADE_SETTING -> fadeSetting((EditorFadeSettingRequest) request);
            case REFLECT_FADE -> reflectFade((EditorReflectFadeRequest) request);
            case LIPSYNC -> lipSync((EditorLipSyncRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult fadeSetting(final EditorFadeSettingRequest request) {
        requireCommonAnimationSelectors();
        VerifiedCommandSupport.requireResolvable(
                animationCommandResolver,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_IN,
                Aliases.ANIMATION_MOVIE_INFO_SET_FADE_IN,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT,
                Aliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT);
        final SceneContext scene = openSceneContext();
        if (scene == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (isEditing(scene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int prevFadeIn = (Integer) support.callSites(animationCommandResolver)
                .animationMovieInfoGetFadeIn()
                .invoke(scene.movieInfo());
        final int prevFadeOut = (Integer) support.callSites(animationCommandResolver)
                .animationMovieInfoGetFadeOut()
                .invoke(scene.movieInfo());
        final int targetFadeIn = request.fadeInMillis();
        final int targetFadeOut = request.fadeOutMillis();
        final int undoPosBefore = support.undoPosition(scene.editMode());
        try {
            final Object groupUndo = support.callSites(animationCommandResolver)
                    .animationSceneEditModeBeginEdit()
                    .invoke(scene.editMode(), "Fade Setting");
            registerSimpleUndo(
                    groupUndo,
                    "Fade Setting",
                    scene.sceneDoc(),
                    () -> {
                        support.callSites(animationCommandResolver)
                                .animationMovieInfoSetFadeIn()
                                .invoke(scene.movieInfo(), targetFadeIn);
                        support.callSites(animationCommandResolver)
                                .animationMovieInfoSetFadeOut()
                                .invoke(scene.movieInfo(), targetFadeOut);
                    },
                    () -> {
                        final int currentIn = (Integer) support.callSites(animationCommandResolver)
                                .animationMovieInfoGetFadeIn()
                                .invoke(scene.movieInfo());
                        if (currentIn != prevFadeIn) {
                            support.callSites(animationCommandResolver)
                                    .animationMovieInfoSetFadeIn()
                                    .invoke(scene.movieInfo(), prevFadeIn);
                        }
                        final int currentOut = (Integer) support.callSites(animationCommandResolver)
                                .animationMovieInfoGetFadeOut()
                                .invoke(scene.movieInfo());
                        if (currentOut != prevFadeOut) {
                            support.callSites(animationCommandResolver)
                                    .animationMovieInfoSetFadeOut()
                                    .invoke(scene.movieInfo(), prevFadeOut);
                        }
                    });
            support.callSites(animationCommandResolver)
                    .animationMovieInfoSetFadeIn()
                    .invoke(scene.movieInfo(), targetFadeIn);
            support.callSites(animationCommandResolver)
                    .animationMovieInfoSetFadeOut()
                    .invoke(scene.movieInfo(), targetFadeOut);
            final int actualIn = (Integer) support.callSites(animationCommandResolver)
                    .animationMovieInfoGetFadeIn()
                    .invoke(scene.movieInfo());
            final int actualOut = (Integer) support.callSites(animationCommandResolver)
                    .animationMovieInfoGetFadeOut()
                    .invoke(scene.movieInfo());
            if (actualIn != targetFadeIn || actualOut != targetFadeOut) {
                throw new IllegalStateException("Fade readback mismatch: in=" + actualIn + " out=" + actualOut);
            }
            support.callSites(animationCommandResolver)
                    .animationSceneEditModeEndEdit()
                    .invoke(scene.editMode(), false, null);
            markSceneDirtyAndRepaint(scene.sceneDoc());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(scene.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult reflectFade(final EditorReflectFadeRequest request) {
        requireCommonAnimationSelectors();
        VerifiedCommandSupport.requireResolvable(
                animationCommandResolver,
                Aliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_IN,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT,
                Aliases.ANIMATION_MODEL_TRACK_CLASS,
                Aliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM,
                Aliases.ANIMATION_EFFECT_GET_ATTR_LIST,
                Aliases.ANIMATION_ATTR_IS_EDITABLE,
                Aliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                Aliases.ANIMATION_ATTR_SET_OPTION_PARAM,
                Aliases.ANIMATION_ATTR_OPTION_KEY_FADE_IN_MSEC,
                Aliases.ANIMATION_ATTR_OPTION_KEY_FADE_OUT_MSEC);
        final SceneContext scene = openSceneContext();
        if (scene == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (isEditing(scene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object rawTracks = support.callSites(animationCommandResolver)
                .animationSceneSourceAllTracks()
                .invoke(scene.sceneSource());
        if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Integer fadeInMillis = request.applyFadeIn()
                ? (Integer) support.callSites(animationCommandResolver)
                        .animationMovieInfoGetFadeIn()
                        .invoke(scene.movieInfo())
                : null;
        final Integer fadeOutMillis = request.applyFadeOut()
                ? (Integer) support.callSites(animationCommandResolver)
                        .animationMovieInfoGetFadeOut()
                        .invoke(scene.movieInfo())
                : null;
        final String fadeInKey =
                request.applyFadeIn() ? readStaticString(Aliases.ANIMATION_ATTR_OPTION_KEY_FADE_IN_MSEC) : null;
        final String fadeOutKey =
                request.applyFadeOut() ? readStaticString(Aliases.ANIMATION_ATTR_OPTION_KEY_FADE_OUT_MSEC) : null;

        final List<FadeOptionSnapshot> snapshots = new ArrayList<>();
        for (Object track : tracks) {
            if (track == null
                    || !support.callSites(animationCommandResolver)
                            .animationModelTrackClass()
                            .isInstance(track)) {
                continue;
            }
            for (Object attr : collectTrackParameterAttributes(track)) {
                if (!Boolean.TRUE.equals(support.callSites(animationCommandResolver)
                        .animationAttrIsEditable()
                        .invoke(attr))) {
                    continue;
                }
                final Object prevIn = fadeInKey != null
                        ? support.callSites(animationCommandResolver)
                                .animationAttrGetOptionParam()
                                .invoke(attr, fadeInKey)
                        : null;
                final Object prevOut = fadeOutKey != null
                        ? support.callSites(animationCommandResolver)
                                .animationAttrGetOptionParam()
                                .invoke(attr, fadeOutKey)
                        : null;
                snapshots.add(new FadeOptionSnapshot(attr, prevIn, prevOut));
            }
        }
        if (snapshots.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final int undoPosBefore = support.undoPosition(scene.editMode());
        try {
            final Object groupUndo = support.callSites(animationCommandResolver)
                    .animationSceneEditModeBeginEdit()
                    .invoke(scene.editMode(), "Reflect Fade");
            registerSimpleUndo(
                    groupUndo,
                    "Reflect Fade",
                    scene.sceneDoc(),
                    () -> {
                        for (FadeOptionSnapshot snap : snapshots) {
                            if (fadeInMillis != null) {
                                support.callSites(animationCommandResolver)
                                        .animationAttrSetOptionParam()
                                        .invoke(snap.attr(), fadeInKey, fadeInMillis);
                            }
                            if (fadeOutMillis != null) {
                                support.callSites(animationCommandResolver)
                                        .animationAttrSetOptionParam()
                                        .invoke(snap.attr(), fadeOutKey, fadeOutMillis);
                            }
                        }
                    },
                    () -> {
                        for (FadeOptionSnapshot snap : snapshots) {
                            if (fadeInKey != null) {
                                support.callSites(animationCommandResolver)
                                        .animationAttrSetOptionParam()
                                        .invoke(snap.attr(), fadeInKey, snap.prevFadeIn());
                            }
                            if (fadeOutKey != null) {
                                support.callSites(animationCommandResolver)
                                        .animationAttrSetOptionParam()
                                        .invoke(snap.attr(), fadeOutKey, snap.prevFadeOut());
                            }
                        }
                    });
            for (FadeOptionSnapshot snap : snapshots) {
                if (fadeInMillis != null) {
                    writeAndVerifyFadeOption(snap.attr(), fadeInKey, fadeInMillis);
                }
                if (fadeOutMillis != null) {
                    writeAndVerifyFadeOption(snap.attr(), fadeOutKey, fadeOutMillis);
                }
            }
            support.callSites(animationCommandResolver)
                    .animationSceneEditModeEndEdit()
                    .invoke(scene.editMode(), false, null);
            markSceneDirtyAndRepaint(scene.sceneDoc());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(scene.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult lipSync(final EditorLipSyncRequest request) {
        requireCommonAnimationSelectors();
        VerifiedCommandSupport.requireResolvable(
                animationCommandResolver,
                Aliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS,
                Aliases.ANIMATION_MODEL_TRACK_CLASS,
                Aliases.ANIMATION_SOUND_TRACK_CLASS,
                Aliases.ANIMATION_TRACK_GET_NAME,
                Aliases.ANIMATION_TRACK_GET_GUID,
                Aliases.ANIMATION_MODEL_TRACK_GET_LIPSYNC,
                Aliases.ANIMATION_LIPSYNC_IS_INVERT,
                Aliases.ANIMATION_LIPSYNC_SET_INVERT,
                Aliases.ANIMATION_LIPSYNC_IS_RELATIVE,
                Aliases.ANIMATION_LIPSYNC_SET_RELATIVE,
                Aliases.ANIMATION_LIPSYNC_GET_EFFECT_PARAMETER_ATTR_IDS,
                Aliases.ANIMATION_LIPSYNC_SET_EFFECT_PARAMETER_ATTR_IDS,
                Aliases.ANIMATION_LIPSYNC_SYNC_TRACK_GUID,
                Aliases.ANIMATION_LIPSYNC_COMPANION,
                Aliases.ANIMATION_LIPSYNC_ATTR_EFFECT_LEVEL,
                Aliases.ANIMATION_LIPSYNC_ATTR_BASE,
                Aliases.ANIMATION_LIPSYNC_ATTR_SCALE,
                Aliases.ANIMATION_LIPSYNC_ATTR_SOUND_LEVEL,
                Aliases.ANIMATION_EFFECT_GET_ATTR,
                Aliases.ANIMATION_ATTR_GET_VALUE,
                Aliases.ANIMATION_ATTR_SET_VALUE_AUTO,
                Aliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM,
                Aliases.ANIMATION_EFFECT_GET_ATTR_LIST,
                Aliases.ANIMATION_ATTR_GET_ID,
                Aliases.ANIMATION_ID_VALUE,
                Aliases.ANIMATION_CARRAY_LIST_CREATE);
        if (request.volumeType().isPresent() || request.bakeAudioKeyframes()) {
            VerifiedCommandSupport.requireResolvable(
                    animationCommandResolver,
                    Aliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                    Aliases.ANIMATION_ATTR_SET_OPTION_PARAM,
                    Aliases.ANIMATION_LIPSYNC_VOLUME_TYPE_TRACK_OUTPUT,
                    Aliases.ANIMATION_LIPSYNC_VOLUME_TYPE_SOUND_SOURCE);
        }
        if (request.bakeAudioKeyframes()) {
            VerifiedCommandSupport.requireResolvable(
                    animationCommandResolver,
                    Aliases.ANIMATION_JAVA_SOUND_TRACK_CLASS,
                    Aliases.ANIMATION_SCENE_TRACK_CLASS,
                    Aliases.ANIMATION_JAVA_SOUND_TRACK_GET_SOUND_LEVEL,
                    Aliases.ANIMATION_SCENE_TRACK_GET_SOUND_LEVEL,
                    Aliases.ANIMATION_SOUND_TRACK_GET_START_FRAME,
                    Aliases.ANIMATION_TRACK_GET_START,
                    Aliases.ANIMATION_TRACK_GET_END,
                    Aliases.ANIMATION_TRACK_GET_MUTE,
                    Aliases.ANIMATION_TRACK_GET_SOUND_EFFECT,
                    Aliases.ANIMATION_SOUND_EFFECT_ATTR_VOLUME,
                    Aliases.ANIMATION_MOVIE_INFO_GET_FPS,
                    Aliases.ANIMATION_MOVIE_SOUND_LEVEL_GET_LEVEL01,
                    Aliases.ANIMATION_PROGRESS_CLASS,
                    Aliases.ANIMATION_ATTR_F_GET_VALUE_DATA,
                    Aliases.ANIMATION_ATTR_F_GET_KEY_FRAMES,
                    Aliases.ANIMATION_MUTABLE_SEQUENCE_CLASS,
                    Aliases.ANIMATION_MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO,
                    Aliases.ANIMATION_MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO,
                    Aliases.ANIMATION_MUTABLE_SEQUENCE_GET_DOUBLE_VALUE,
                    Aliases.ANIMATION_MUTABLE_SEQUENCE_FORCE_UPDATE);
        }
        final SceneContext scene = openSceneContext();
        if (scene == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (isEditing(scene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object rawTracks = support.callSites(animationCommandResolver)
                .animationSceneSourceAllTracks()
                .invoke(scene.sceneSource());
        if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object targetTrack =
                findUniqueTrackByName(tracks, Aliases.ANIMATION_MODEL_TRACK_CLASS, request.modelTrackName());
        if (targetTrack == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object lipSyncEffect = support.callSites(animationCommandResolver)
                .animationModelTrackGetLipsync()
                .invoke(targetTrack);
        if (lipSyncEffect == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final Object resolvedSoundTrack;
        final Object targetSoundTrackGuid;
        if (request.soundTrackName().isPresent()) {
            resolvedSoundTrack = findUniqueTrackByName(
                    tracks,
                    Aliases.ANIMATION_SOUND_TRACK_CLASS,
                    request.soundTrackName().get());
            if (resolvedSoundTrack == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            targetSoundTrackGuid = support.callSites(animationCommandResolver)
                    .animationTrackGetGuid()
                    .invoke(resolvedSoundTrack);
            if (targetSoundTrackGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        } else {
            resolvedSoundTrack = null;
            targetSoundTrackGuid = null;
        }

        final List<LipSyncAttrEdit> attrEdits = collectLipSyncAttrEdits(lipSyncEffect, request);
        if (attrEdits == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final Object soundLevelAttr = (request.volumeType().isPresent() || request.bakeAudioKeyframes())
                ? resolveLipSyncSoundLevelAttr(lipSyncEffect)
                : null;
        if ((request.volumeType().isPresent() || request.bakeAudioKeyframes()) && soundLevelAttr == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final Integer targetVolumeTypeNative = request.volumeType().isPresent()
                ? resolveNativeVolumeType(request.volumeType().get())
                : null;
        final Object prevVolumeTypeOption = request.volumeType().isPresent()
                ? support.callSites(animationCommandResolver)
                        .animationAttrGetOptionParam()
                        .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE)
                : null;

        final LipSyncBakePlan bakePlan;
        if (request.bakeAudioKeyframes()) {
            final Object bakeSoundTrack = resolvedSoundTrack != null
                    ? resolvedSoundTrack
                    : findUniqueSoundTrackByGuid(
                            tracks,
                            support.callSites(animationCommandResolver)
                                    .animationLipsyncSyncTrackGuidField()
                                    .read(lipSyncEffect));
            if (bakeSoundTrack == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final AnimationLipSyncEffect.VolumeType effectiveVolumeType = request.volumeType()
                    .orElseGet(() -> decodeVolumeTypeOption(support.callSites(animationCommandResolver)
                            .animationAttrGetOptionParam()
                            .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE)));
            bakePlan = prepareLipSyncBakePlan(
                    scene.movieInfo(), bakeSoundTrack, soundLevelAttr, effectiveVolumeType, request);
            if (bakePlan == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        } else {
            bakePlan = null;
        }

        final int targetFrame = request.targetFrame();
        final boolean prevInvert = (Boolean) support.callSites(animationCommandResolver)
                .animationLipsyncIsInvert()
                .invoke(lipSyncEffect);
        final boolean prevRelative = (Boolean) support.callSites(animationCommandResolver)
                .animationLipsyncIsRelative()
                .invoke(lipSyncEffect);
        final Object prevParamAttrIds = !request.parameterIds().isEmpty()
                ? copyAttrIdList(support.callSites(animationCommandResolver)
                        .animationLipsyncGetEffectParameterAttrIds()
                        .invoke(lipSyncEffect))
                : null;
        final Object prevSyncTrackGuid = request.soundTrackName().isPresent()
                ? support.callSites(animationCommandResolver)
                        .animationLipsyncSyncTrackGuidField()
                        .read(lipSyncEffect)
                : null;
        final AtomicReference<Object> newParamAttrIdsRef = new AtomicReference<>();

        final int undoPosBefore = support.undoPosition(scene.editMode());
        try {
            final Object groupUndo = support.callSites(animationCommandResolver)
                    .animationSceneEditModeBeginEdit()
                    .invoke(scene.editMode(), "LipSync");
            registerSimpleUndo(
                    groupUndo,
                    "LipSync",
                    scene.sceneDoc(),
                    () -> {
                        support.callSites(animationCommandResolver)
                                .animationLipsyncSetInvert()
                                .invoke(lipSyncEffect, request.invert());
                        support.callSites(animationCommandResolver)
                                .animationLipsyncSetRelative()
                                .invoke(lipSyncEffect, request.relative());
                        final Object newParamAttrIds = newParamAttrIdsRef.get();
                        if (newParamAttrIds != null) {
                            support.callSites(animationCommandResolver)
                                    .animationLipsyncSetEffectParameterAttrIds()
                                    .invoke(lipSyncEffect, copyAttrIdList(newParamAttrIds));
                        }
                        if (request.soundTrackName().isPresent()) {
                            support.callSites(animationCommandResolver)
                                    .animationLipsyncSyncTrackGuidWritableField()
                                    .write(lipSyncEffect, targetSoundTrackGuid);
                        }
                        if (targetVolumeTypeNative != null) {
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetOptionParam()
                                    .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE, targetVolumeTypeNative);
                        }
                        if (bakePlan != null) {
                            applyBakedCurve(
                                    bakePlan.sequence(),
                                    bakePlan.startFrame(),
                                    bakePlan.endFrame(),
                                    bakePlan.bakedKeyframes());
                        }
                        for (LipSyncAttrEdit edit : attrEdits) {
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetValueAuto()
                                    .invoke(edit.attr(), targetFrame, edit.targetValue());
                        }
                    },
                    () -> {
                        support.callSites(animationCommandResolver)
                                .animationLipsyncSetInvert()
                                .invoke(lipSyncEffect, prevInvert);
                        support.callSites(animationCommandResolver)
                                .animationLipsyncSetRelative()
                                .invoke(lipSyncEffect, prevRelative);
                        if (prevParamAttrIds != null) {
                            support.callSites(animationCommandResolver)
                                    .animationLipsyncSetEffectParameterAttrIds()
                                    .invoke(lipSyncEffect, copyAttrIdList(prevParamAttrIds));
                        }
                        if (request.soundTrackName().isPresent()) {
                            support.callSites(animationCommandResolver)
                                    .animationLipsyncSyncTrackGuidWritableField()
                                    .write(lipSyncEffect, prevSyncTrackGuid);
                        }
                        if (targetVolumeTypeNative != null) {
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetOptionParam()
                                    .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE, prevVolumeTypeOption);
                        }
                        if (bakePlan != null) {
                            applyBakedCurve(
                                    bakePlan.sequence(),
                                    bakePlan.startFrame(),
                                    bakePlan.endFrame(),
                                    bakePlan.preBakeKeyframes());
                        }
                        for (LipSyncAttrEdit edit : attrEdits) {
                            if (edit.prevValue() != null) {
                                support.callSites(animationCommandResolver)
                                        .animationAttrSetValueAuto()
                                        .invoke(edit.attr(), targetFrame, edit.prevValue());
                            }
                        }
                    });
            support.callSites(animationCommandResolver)
                    .animationLipsyncSetInvert()
                    .invoke(lipSyncEffect, request.invert());
            support.callSites(animationCommandResolver)
                    .animationLipsyncSetRelative()
                    .invoke(lipSyncEffect, request.relative());
            final boolean actualInvert = (Boolean) support.callSites(animationCommandResolver)
                    .animationLipsyncIsInvert()
                    .invoke(lipSyncEffect);
            final boolean actualRelative = (Boolean) support.callSites(animationCommandResolver)
                    .animationLipsyncIsRelative()
                    .invoke(lipSyncEffect);
            if (actualInvert != request.invert() || actualRelative != request.relative()) {
                throw new IllegalStateException(
                        "LipSync readback mismatch: invert=" + actualInvert + " relative=" + actualRelative);
            }
            if (!request.parameterIds().isEmpty()) {
                newParamAttrIdsRef.set(bindAndVerifyLipSyncParameters(targetTrack, lipSyncEffect, request));
            }
            if (request.soundTrackName().isPresent()) {
                support.callSites(animationCommandResolver)
                        .animationLipsyncSyncTrackGuidWritableField()
                        .write(lipSyncEffect, targetSoundTrackGuid);
                final Object actualGuid = support.callSites(animationCommandResolver)
                        .animationLipsyncSyncTrackGuidField()
                        .read(lipSyncEffect);
                if (!Objects.equals(actualGuid, targetSoundTrackGuid)) {
                    throw new IllegalStateException("LipSync syncTrackGuid readback mismatch: expected="
                            + targetSoundTrackGuid + " actual=" + actualGuid);
                }
            }
            if (targetVolumeTypeNative != null) {
                support.callSites(animationCommandResolver)
                        .animationAttrSetOptionParam()
                        .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE, targetVolumeTypeNative);
                final Object actualVolumeType = support.callSites(animationCommandResolver)
                        .animationAttrGetOptionParam()
                        .invoke(soundLevelAttr, OPTION_KEY_LIP_SYNC_VOLUME_TYPE);
                if (!(actualVolumeType instanceof Number num) || num.intValue() != targetVolumeTypeNative) {
                    throw new IllegalStateException("LipSync volumeType readback mismatch: expected="
                            + targetVolumeTypeNative + " actual=" + actualVolumeType);
                }
            }
            if (bakePlan != null) {
                applyBakedCurve(
                        bakePlan.sequence(), bakePlan.startFrame(), bakePlan.endFrame(), bakePlan.bakedKeyframes());
                verifyBakedCurve(bakePlan.sequence(), bakePlan.bakedKeyframes());
            }
            for (LipSyncAttrEdit edit : attrEdits) {
                support.callSites(animationCommandResolver)
                        .animationAttrSetValueAuto()
                        .invoke(edit.attr(), targetFrame, edit.targetValue());
                final Object actualValue = support.callSites(animationCommandResolver)
                        .animationAttrGetValue()
                        .invoke(edit.attr(), targetFrame);
                if (!(actualValue instanceof Number number)
                        || Math.abs(number.doubleValue() - edit.targetValue()) > ATTR_VALUE_TOLERANCE) {
                    throw new IllegalStateException("LipSync attribute readback mismatch for " + edit.name()
                            + " at frame " + targetFrame + ": expected=" + edit.targetValue()
                            + " actual=" + actualValue);
                }
            }
            support.callSites(animationCommandResolver)
                    .animationSceneEditModeEndEdit()
                    .invoke(scene.editMode(), false, null);
            markSceneDirtyAndRepaint(scene.sceneDoc());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(scene.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private void registerSimpleUndo(
            final Object groupUndo,
            final String label,
            final Object sceneDoc,
            final Runnable redoAction,
            final Runnable undoAction) {
        if (groupUndo == null) {
            throw new IllegalStateException("Animation beginEdit returned null GroupUndo for " + label);
        }
        final Object redo = animationCommandResolver.createFunctionalArgumentProxy(
                Aliases.ANIMATION_UNDO_FACTORY_CREATE, 2, ignored -> {
                    redoAction.run();
                    return null;
                });
        final Object undo = animationCommandResolver.createFunctionalArgumentProxy(
                Aliases.ANIMATION_UNDO_FACTORY_CREATE, 3, ignored -> {
                    undoAction.run();
                    return null;
                });
        final Object updated = animationCommandResolver.createFunctionalArgumentProxy(
                Aliases.ANIMATION_UNDO_FACTORY_CREATE, 4, ignored -> {
                    markSceneDirtyAndRepaint(sceneDoc);
                    return null;
                });
        final Object factory = support.callSites(animationCommandResolver)
                .animationUndoFactoryInstanceStaticField()
                .readStatic();
        final Object undoable = support.callSites(animationCommandResolver)
                .animationUndoFactoryCreate()
                .invoke(factory, label, Boolean.FALSE, redo, undo, updated);
        final Object accepted = support.callSites(animationCommandResolver)
                .animationGroupUndoAddEdit()
                .invoke(groupUndo, undoable, Boolean.TRUE);
        EditorAuthoringWrite.requireUndoAccepted(accepted, label);
    }

    private List<LipSyncAttrEdit> collectLipSyncAttrEdits(
            final Object lipSyncEffect, final EditorLipSyncRequest request) {
        if (request.effectLevel().isEmpty()
                && request.lipSyncBase().isEmpty()
                && request.lipSyncScale().isEmpty()
                && request.soundLevel().isEmpty()) {
            return List.of();
        }
        final Object companion = support.callSites(animationCommandResolver)
                .animationLipsyncCompanionStaticField()
                .readStatic();
        if (companion == null) {
            return null;
        }
        final List<LipSyncAttrEdit> edits = new ArrayList<>(4);
        final int targetFrame = request.targetFrame();
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_EFFECT_LEVEL,
                "effectLevel",
                request.effectLevel(),
                targetFrame)) {
            return null;
        }
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_BASE,
                "lipSyncBase",
                request.lipSyncBase(),
                targetFrame)) {
            return null;
        }
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_SCALE,
                "lipSyncScale",
                request.lipSyncScale(),
                targetFrame)) {
            return null;
        }
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_SOUND_LEVEL,
                "soundLevel",
                request.soundLevel(),
                targetFrame)) {
            return null;
        }
        return edits;
    }

    private boolean appendLipSyncAttrEdit(
            final List<LipSyncAttrEdit> edits,
            final Object lipSyncEffect,
            final Object companion,
            final String attrIdGetterAlias,
            final String name,
            final Optional<Double> targetValue,
            final int targetFrame) {
        if (targetValue.isEmpty()) {
            return true;
        }
        final Object attrId = support.callSites(animationCommandResolver)
                .methodByAlias(attrIdGetterAlias)
                .invoke(companion);
        if (attrId == null) {
            return false;
        }
        final Object attr = support.callSites(animationCommandResolver)
                .animationEffectGetAttr()
                .invoke(lipSyncEffect, attrId);
        if (attr == null) {
            return false;
        }
        final Object prevValue = support.callSites(animationCommandResolver)
                .animationAttrGetValue()
                .invoke(attr, targetFrame);
        edits.add(new LipSyncAttrEdit(name, attr, prevValue, targetValue.get()));
        return true;
    }

    private Object resolveLipSyncSoundLevelAttr(final Object lipSyncEffect) {
        final Object companion = support.callSites(animationCommandResolver)
                .animationLipsyncCompanionStaticField()
                .readStatic();
        if (companion == null) {
            return null;
        }
        final Object attrId = support.callSites(animationCommandResolver)
                .methodByAlias(Aliases.ANIMATION_LIPSYNC_ATTR_SOUND_LEVEL)
                .invoke(companion);
        if (attrId == null) {
            return null;
        }
        return support.callSites(animationCommandResolver)
                .animationEffectGetAttr()
                .invoke(lipSyncEffect, attrId);
    }

    private int resolveNativeVolumeType(final AnimationLipSyncEffect.VolumeType volumeType) {
        final Object raw =
                switch (volumeType) {
                    case TRACK_OUTPUT ->
                        support.callSites(animationCommandResolver)
                                .animationLipsyncVolumeTypeTrackOutput()
                                .invokeStatic();
                    case SOUND_SOURCE ->
                        support.callSites(animationCommandResolver)
                                .animationLipsyncVolumeTypeSoundSource()
                                .invokeStatic();
                };
        if (!(raw instanceof Number number)) {
            throw new IllegalStateException("Verified LipSync volume type constant is not a Number: " + raw);
        }
        return number.intValue();
    }

    private AnimationLipSyncEffect.VolumeType decodeVolumeTypeOption(final Object rawOption) {
        if (rawOption instanceof Number number) {
            final int soundSourceCode = resolveNativeVolumeType(AnimationLipSyncEffect.VolumeType.SOUND_SOURCE);
            if (number.intValue() == soundSourceCode) {
                return AnimationLipSyncEffect.VolumeType.SOUND_SOURCE;
            }
        }
        return AnimationLipSyncEffect.VolumeType.TRACK_OUTPUT;
    }

    private Object findUniqueSoundTrackByGuid(final List<?> tracks, final Object targetGuid) {
        if (targetGuid == null) {
            return null;
        }
        Object matched = null;
        for (Object track : tracks) {
            if (track == null
                    || !support.callSites(animationCommandResolver)
                            .classByAlias(Aliases.ANIMATION_SOUND_TRACK_CLASS)
                            .isInstance(track)) {
                continue;
            }
            final Object guid = support.callSites(animationCommandResolver)
                    .animationTrackGetGuid()
                    .invoke(track);
            if (Objects.equals(targetGuid, guid)) {
                if (matched != null) {
                    return null;
                }
                matched = track;
            }
        }
        return matched;
    }

    private LipSyncBakePlan prepareLipSyncBakePlan(
            final Object movieInfo,
            final Object soundTrack,
            final Object soundLevelAttr,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final EditorLipSyncRequest request) {
        final VerifiedCommandCallSites sites = support.callSites(animationCommandResolver);
        final Object rawFps = sites.animationMovieInfoGetFps().invoke(movieInfo);
        if (!(rawFps instanceof Number fpsNumber)
                || !Double.isFinite(fpsNumber.doubleValue())
                || fpsNumber.doubleValue() <= 0.0) {
            return null;
        }
        final double fps = fpsNumber.doubleValue();

        final Object progressProxy =
                animationCommandResolver.createNoOpInterfaceProxy(Aliases.ANIMATION_PROGRESS_CLASS);
        final Object movieSoundLevel;
        if (sites.animationJavaSoundTrackClass().isInstance(soundTrack)) {
            movieSoundLevel = sites.animationJavaSoundTrackGetSoundLevel().invoke(soundTrack, progressProxy);
        } else if (sites.animationSceneTrackClass().isInstance(soundTrack)) {
            movieSoundLevel = sites.animationSceneTrackGetSoundLevel().invoke(soundTrack, progressProxy);
        } else {
            return null;
        }
        if (movieSoundLevel == null) {
            return null;
        }

        final Object rawTrackStart = sites.animationTrackGetStart().invoke(soundTrack);
        final Object rawTrackEnd = sites.animationTrackGetEnd().invoke(soundTrack);
        final Object rawSoundStartFrame =
                sites.animationSoundTrackGetStartFrame().invoke(soundTrack);
        if (!(rawTrackStart instanceof Number trackStartNum)
                || !(rawTrackEnd instanceof Number trackEndNum)
                || !(rawSoundStartFrame instanceof Number soundStartNum)) {
            return null;
        }
        final int bakeStart = request.bakeStartFrame().orElse(trackStartNum.intValue());
        final int bakeEnd = request.bakeEndFrame().orElse(trackEndNum.intValue());
        if (bakeStart > bakeEnd) {
            return null;
        }
        final int soundStartFrame = soundStartNum.intValue();

        final Object valueData = sites.animationAttrFGetValueData().invoke(soundLevelAttr);
        if (valueData == null || !sites.animationMutableSequenceClass().isInstance(valueData)) {
            return null;
        }

        final Map<Integer, Double> preBakeKeyframes = new LinkedHashMap<>();
        final Object rawExistingFrames = sites.animationAttrFGetKeyFrames().invoke(soundLevelAttr);
        if (rawExistingFrames instanceof int[] existingFrames) {
            for (int frame : existingFrames) {
                if (frame >= bakeStart && frame <= bakeEnd) {
                    final Object val =
                            sites.animationMutableSequenceGetDoubleValue().invoke(valueData, frame);
                    if (val instanceof Number number && Double.isFinite(number.doubleValue())) {
                        preBakeKeyframes.put(frame, number.doubleValue());
                    }
                }
            }
        }

        final boolean muted = Boolean.TRUE.equals(sites.animationTrackGetMute().invoke(soundTrack));
        final Object soundEffect = sites.animationTrackGetSoundEffect().invoke(soundTrack);
        final Object volumeAttr = soundEffect == null
                ? null
                : sites.animationSoundEffectAttrVolumeField().read(soundEffect);

        final Map<Integer, Double> bakedKeyframes = new LinkedHashMap<>();
        final int step = request.bakeFrameStep();
        for (int frame = bakeStart; frame <= bakeEnd; frame += step) {
            final double timeSec = (frame - soundStartFrame) / fps;
            final Object rawLevel = sites.animationMovieSoundLevelGetLevel01().invoke(movieSoundLevel, timeSec);
            final double level01 =
                    rawLevel instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : 0.0;
            final double finalLevel = computeEffectiveLipSyncLevel(level01, volumeType, muted, volumeAttr, frame);
            bakedKeyframes.put(frame, finalLevel);
        }
        return new LipSyncBakePlan(valueData, bakeStart, bakeEnd, preBakeKeyframes, bakedKeyframes);
    }

    private double computeEffectiveLipSyncLevel(
            final double rawLevel,
            final AnimationLipSyncEffect.VolumeType volumeType,
            final boolean muted,
            final Object volumeAttr,
            final int frame) {
        if (volumeType == AnimationLipSyncEffect.VolumeType.SOUND_SOURCE) {
            return clamp01(rawLevel);
        }
        if (muted) {
            return 0.0;
        }
        if (volumeAttr == null) {
            return clamp01(rawLevel);
        }
        final Object rawDb = support.callSites(animationCommandResolver)
                .animationAttrGetValue()
                .invoke(volumeAttr, frame);
        if (!(rawDb instanceof Number dbNum) || !Double.isFinite(dbNum.doubleValue())) {
            return clamp01(rawLevel);
        }
        final double db = dbNum.doubleValue();
        final double gain = db <= SOUND_MUTE_DB_THRESHOLD ? 0.0 : Math.pow(10.0, db / 20.0);
        return clamp01(rawLevel * gain);
    }

    private void applyBakedCurve(
            final Object sequence, final int startFrame, final int endFrame, final Map<Integer, Double> keyframes) {
        final VerifiedCommandCallSites sites = support.callSites(animationCommandResolver);
        for (int frame = startFrame; frame <= endFrame; frame++) {
            sites.animationMutableSequenceRemoveDoubleValueAuto().invoke(sequence, frame);
        }
        for (Map.Entry<Integer, Double> entry : keyframes.entrySet()) {
            sites.animationMutableSequenceSetDoubleValueAuto().invoke(sequence, entry.getKey(), entry.getValue());
        }
        sites.animationMutableSequenceForceUpdate().invoke(sequence);
    }

    private void verifyBakedCurve(final Object sequence, final Map<Integer, Double> expectedKeyframes) {
        final VerifiedCommandCallSites sites = support.callSites(animationCommandResolver);
        for (Map.Entry<Integer, Double> entry : expectedKeyframes.entrySet()) {
            final Object actual = sites.animationMutableSequenceGetDoubleValue().invoke(sequence, entry.getKey());
            if (!(actual instanceof Number number)
                    || Math.abs(number.doubleValue() - entry.getValue()) > ATTR_VALUE_TOLERANCE) {
                throw new IllegalStateException("LipSync baked keyframe readback mismatch at frame " + entry.getKey()
                        + ": expected=" + entry.getValue() + " actual=" + actual);
            }
        }
    }

    private static double clamp01(final double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }

    private Object copyAttrIdList(final Object rawList) {
        final Object copy = support.callSites(animationCommandResolver)
                .newAnimationCarrayListCreate()
                .construct();
        if (!(copy instanceof List<?> targetList)) {
            throw new IllegalStateException("Constructed CArrayList is not a List: " + copy);
        }
        if (rawList instanceof Iterable<?> iterable) {
            for (Object element : iterable) {
                appendToList(targetList, element);
            }
        }
        return targetList;
    }

    private Object findUniqueTrackByName(final List<?> tracks, final String trackClassAlias, final String targetName) {
        Object matched = null;
        for (Object track : tracks) {
            if (track == null
                    || !support.callSites(animationCommandResolver)
                            .classByAlias(trackClassAlias)
                            .isInstance(track)) {
                continue;
            }
            final Object rawName = support.callSites(animationCommandResolver)
                    .animationTrackGetName()
                    .invoke(track);
            if (rawName instanceof String name && targetName.equals(name)) {
                if (matched != null) {
                    return null;
                }
                matched = track;
            }
        }
        return matched;
    }

    private List<Object> collectTrackParameterAttributes(final Object modelTrack) {
        final Object keyParam = support.callSites(animationCommandResolver)
                .animationModelTrackGetKeyParam()
                .invoke(modelTrack);
        if (keyParam == null) {
            return List.of();
        }
        final Object rawAttrs = support.callSites(animationCommandResolver)
                .animationEffectGetAttrList()
                .invoke(keyParam);
        if (rawAttrs == null) {
            return List.of();
        }
        final List<Object> result = new ArrayList<>();
        if (rawAttrs instanceof Object[] array) {
            for (Object attr : array) {
                if (attr != null) {
                    result.add(attr);
                }
            }
        } else if (rawAttrs instanceof Iterable<?> iterable) {
            for (Object attr : iterable) {
                if (attr != null) {
                    result.add(attr);
                }
            }
        }
        return result;
    }

    private void writeAndVerifyFadeOption(final Object attr, final String optionKey, final int expectedMillis) {
        support.callSites(animationCommandResolver)
                .animationAttrSetOptionParam()
                .invoke(attr, optionKey, expectedMillis);
        final Object raw = support.callSites(animationCommandResolver)
                .animationAttrGetOptionParam()
                .invoke(attr, optionKey);
        if (!(raw instanceof Number number) || number.intValue() != expectedMillis) {
            throw new IllegalStateException("Attribute fade option readback mismatch for key " + optionKey
                    + ": expected=" + expectedMillis + " actual=" + raw);
        }
    }

    private Object bindAndVerifyLipSyncParameters(
            final Object targetTrack, final Object lipSyncEffect, final EditorLipSyncRequest request) {
        final Map<String, Object> attrIdsByParameterId = new LinkedHashMap<>();
        for (Object attr : collectTrackParameterAttributes(targetTrack)) {
            final Object attrId = support.callSites(animationCommandResolver)
                    .animationAttrGetId()
                    .invoke(attr);
            if (attrId == null) {
                continue;
            }
            final Object rawId = support.callSites(animationCommandResolver)
                    .animationIdValue()
                    .invoke(attrId);
            if (rawId instanceof String idText && !idText.isBlank()) {
                attrIdsByParameterId.putIfAbsent(normalizeParameterId(idText), attrId);
            }
        }
        final Object rawList = support.callSites(animationCommandResolver)
                .newAnimationCarrayListCreate()
                .construct();
        if (!(rawList instanceof List<?> resolvedAttrIds)) {
            throw new IllegalStateException("Constructed CArrayList is not a List: " + rawList);
        }
        final List<String> expectedNormalized =
                new ArrayList<>(request.parameterIds().size());
        for (String requestedParamId : request.parameterIds()) {
            final String normalized = normalizeParameterId(requestedParamId);
            final Object attrId = attrIdsByParameterId.get(normalized);
            if (attrId == null) {
                throw new IllegalStateException("Unknown lip-sync parameter ID on model track '"
                        + request.modelTrackName() + "': " + requestedParamId);
            }
            appendToList(resolvedAttrIds, attrId);
            expectedNormalized.add(normalized);
        }
        support.callSites(animationCommandResolver)
                .animationLipsyncSetEffectParameterAttrIds()
                .invoke(lipSyncEffect, resolvedAttrIds);
        final Object rawReadback = support.callSites(animationCommandResolver)
                .animationLipsyncGetEffectParameterAttrIds()
                .invoke(lipSyncEffect);
        if (!(rawReadback instanceof List<?> actualList)) {
            throw new IllegalStateException("LipSync parameter attr IDs readback is not a List: " + rawReadback);
        }
        final List<String> actualNormalized = new ArrayList<>(actualList.size());
        for (Object attrId : actualList) {
            if (attrId == null) {
                throw new IllegalStateException("LipSync parameter attr IDs readback contained null entry");
            }
            final Object rawId = support.callSites(animationCommandResolver)
                    .animationIdValue()
                    .invoke(attrId);
            if (!(rawId instanceof String idText)) {
                throw new IllegalStateException("LipSync parameter attr ID readback value is not a String: " + rawId);
            }
            actualNormalized.add(normalizeParameterId(idText));
        }
        if (!expectedNormalized.equals(actualNormalized)) {
            throw new IllegalStateException("LipSync parameter binding readback mismatch: expected="
                    + expectedNormalized + " actual=" + actualNormalized);
        }
        return copyAttrIdList(resolvedAttrIds);
    }

    private static Method resolveListAddMethod() {
        try {
            return HostHandleBinder.publicMethod(List.class, "add", Object.class);
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static void appendToList(final List<?> list, final Object element) {
        try {
            HostHandleBinder.invokeMethod(LIST_ADD, list, element);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Failed to append lip-sync parameter attr ID to CArrayList", e);
        } catch (InvocationTargetException e) {
            final Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Failed to append lip-sync parameter attr ID to CArrayList", cause);
        }
    }

    private String readStaticString(final String alias) {
        final Object value = support.callSites(animationCommandResolver)
                .staticFieldByAlias(alias)
                .readStatic();
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException("Verified static option key is invalid for alias: " + alias);
        }
        return text;
    }

    private void markSceneDirtyAndRepaint(final Object sceneDoc) {
        support.callSites(animationCommandResolver).animationSceneDocMarkDirty().invoke(sceneDoc);
        final VerifiedMemberResolver baseResolver = support.resolver();
        final Object pack = support.callSites(baseResolver).canvasCompletePack().invoke(support.appInstance());
        if (pack == null) {
            return;
        }
        final Object updateManager =
                support.callSites(baseResolver).gridUpdateManager().invoke(pack);
        if (updateManager != null) {
            support.callSites(baseResolver).gridRepaintDefaultStatic().invokeStatic(updateManager, null, 1, null);
        }
    }

    private static String normalizeParameterId(final String rawId) {
        return rawId.startsWith(LIVE2D_PARAM_ATTR_PREFIX) ? rawId.substring(LIVE2D_PARAM_ATTR_PREFIX.length()) : rawId;
    }

    private void requireCommonAnimationSelectors() {
        support.sceneContext().requireSceneDocumentSelectors();
        support.requireResolvable(
                Aliases.CANVAS_UNDO_MANAGER,
                Aliases.CANVAS_UNDO_POS,
                Aliases.CANVAS_UNDO,
                Aliases.CANVAS_END_EDIT_DEFAULT,
                Aliases.CANVAS_IS_EDITING,
                Aliases.CANVAS_COMPLETE_PACK,
                Aliases.GRID_UPDATE_MANAGER,
                Aliases.GRID_REPAINT_DEFAULT);
        VerifiedCommandSupport.requireResolvable(
                animationCommandResolver,
                Aliases.ANIMATION_SCENE_DOC_EDIT_MODE,
                Aliases.ANIMATION_SCENE_DOC_SCENE_SOURCE,
                Aliases.ANIMATION_SCENE_DOC_MARK_DIRTY,
                Aliases.ANIMATION_SCENE_SOURCE_MOVIE_INFO,
                Aliases.ANIMATION_SCENE_EDIT_MODE_IS_EDITING,
                Aliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT,
                Aliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT,
                Aliases.ANIMATION_GROUP_UNDO_ADD_EDIT,
                Aliases.ANIMATION_UNDO_FACTORY_INSTANCE,
                Aliases.ANIMATION_UNDO_FACTORY_CREATE);
    }

    private SceneContext openSceneContext() {
        final Object sceneDoc = support.sceneContext().activeSceneDocument();
        if (sceneDoc == null) {
            return null;
        }
        final Object editMode = support.callSites(animationCommandResolver)
                .animationSceneDocEditMode()
                .invoke(sceneDoc);
        final Object sceneSource = support.callSites(animationCommandResolver)
                .animationSceneDocSceneSource()
                .invoke(sceneDoc);
        if (editMode == null || sceneSource == null) {
            return null;
        }
        final Object movieInfo = support.callSites(animationCommandResolver)
                .animationSceneSourceMovieInfo()
                .invoke(sceneSource);
        if (movieInfo == null) {
            return null;
        }
        return new SceneContext(sceneDoc, editMode, sceneSource, movieInfo);
    }

    private boolean isEditing(final Object editMode) {
        return (Boolean) support.callSites(animationCommandResolver)
                .animationSceneEditModeIsEditing()
                .invoke(editMode);
    }

    private void rollbackOrThrow(final Object editMode, final int undoPosBefore, final Throwable failure) {
        try {
            support.rollbackEdit(editMode, undoPosBefore);
        } catch (RuntimeException | Error rollbackFailure) {
            // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
            throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
        }
    }

    private record SceneContext(Object sceneDoc, Object editMode, Object sceneSource, Object movieInfo) {}

    private record FadeOptionSnapshot(Object attr, Object prevFadeIn, Object prevFadeOut) {}

    private record LipSyncAttrEdit(String name, Object attr, Object prevValue, double targetValue) {}

    private record LipSyncBakePlan(
            Object sequence,
            int startFrame,
            int endFrame,
            Map<Integer, Double> preBakeKeyframes,
            Map<Integer, Double> bakedKeyframes) {}
}
