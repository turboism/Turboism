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
import java.io.File;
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
    private static final double ATTR_VALUE_TOLERANCE = 1e-6;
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
        final SceneContext scene = openSceneContext();
        if (scene == null || isEditing(scene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return switch (request.scope()) {
            case SCENE -> fadeSettingScene(scene, request);
            case SELECTED_PARAMETERS -> fadeSettingParameters(scene, request, true);
            case ALL_TRACK_PARAMETERS -> fadeSettingParameters(scene, request, false);
        };
    }

    private EditorCommandResult fadeSettingScene(final SceneContext scene, final EditorFadeSettingRequest request) {
        VerifiedCommandSupport.requireResolvable(
                animationCommandResolver,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_IN,
                Aliases.ANIMATION_MOVIE_INFO_SET_FADE_IN,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT,
                Aliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT);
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

    private EditorCommandResult fadeSettingParameters(
            final SceneContext scene, final EditorFadeSettingRequest request, final boolean selectedOnly) {
        VerifiedCommandSupport.requireResolvable(
                animationCommandResolver,
                Aliases.ANIMATION_SCENE_SOURCE_TIMELINE_INFO,
                Aliases.ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE,
                Aliases.ANIMATION_SCENE_EDIT_MODE_SELECTOR,
                Aliases.ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS,
                Aliases.ANIMATION_TRACK_GUID_CLASS,
                Aliases.ANIMATION_TIMELINE_INFO_ACTIVE_TRACK,
                Aliases.ANIMATION_EFFECT_COMPANION,
                Aliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN,
                Aliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT,
                Aliases.ANIMATION_ATTR_IS_EDITABLE,
                Aliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                Aliases.ANIMATION_ATTR_SET_OPTION_PARAM);
        if (selectedOnly) {
            VerifiedCommandSupport.requireResolvable(
                    animationCommandResolver, Aliases.ANIMATION_TIMELINE_INFO_SELECTED_ATTRS);
        } else {
            VerifiedCommandSupport.requireResolvable(
                    animationCommandResolver,
                    Aliases.ANIMATION_MODEL_TRACK_CLASS,
                    Aliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM,
                    Aliases.ANIMATION_EFFECT_GET_ATTR_LIST);
        }
        final Object selectedTrack = resolveSingleSelectedTrack(scene);
        if (selectedTrack == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<Object> candidateAttrs;
        if (selectedOnly) {
            final Object timelineInfo = support.callSites(animationCommandResolver)
                    .animationSceneSourceTimelineInfo()
                    .invoke(scene.sceneSource());
            if (timelineInfo == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            candidateAttrs = toObjectList(support.callSites(animationCommandResolver)
                    .animationTimelineInfoSelectedAttrs()
                    .invoke(timelineInfo));
        } else {
            if (!support.callSites(animationCommandResolver)
                    .animationModelTrackClass()
                    .isInstance(selectedTrack)) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            candidateAttrs = collectTrackParameterAttributes(selectedTrack);
        }
        final String fadeInKey = readEffectCompanionFadeKey(true);
        final String fadeOutKey = readEffectCompanionFadeKey(false);
        final List<FadeOptionSnapshot> snapshots = new ArrayList<>();
        for (Object attr : candidateAttrs) {
            if (attr == null
                    || !Boolean.TRUE.equals(support.callSites(animationCommandResolver)
                            .animationAttrIsEditable()
                            .invoke(attr))) {
                continue;
            }
            final Object prevIn = support.callSites(animationCommandResolver)
                    .animationAttrGetOptionParam()
                    .invoke(attr, fadeInKey);
            final Object prevOut = support.callSites(animationCommandResolver)
                    .animationAttrGetOptionParam()
                    .invoke(attr, fadeOutKey);
            snapshots.add(new FadeOptionSnapshot(attr, prevIn, prevOut));
        }
        if (snapshots.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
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
                        for (FadeOptionSnapshot snap : snapshots) {
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetOptionParam()
                                    .invoke(snap.attr(), fadeInKey, targetFadeIn);
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetOptionParam()
                                    .invoke(snap.attr(), fadeOutKey, targetFadeOut);
                        }
                    },
                    () -> {
                        for (FadeOptionSnapshot snap : snapshots) {
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetOptionParam()
                                    .invoke(snap.attr(), fadeInKey, snap.prevFadeIn());
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetOptionParam()
                                    .invoke(snap.attr(), fadeOutKey, snap.prevFadeOut());
                        }
                    });
            for (FadeOptionSnapshot snap : snapshots) {
                writeAndVerifyFadeOption(snap.attr(), fadeInKey, targetFadeIn);
                writeAndVerifyFadeOption(snap.attr(), fadeOutKey, targetFadeOut);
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
                Aliases.ANIMATION_SCENE_DOC_ANIMATION_CONTENT,
                Aliases.ANIMATION_CONTENT_SCENE_DOCS,
                Aliases.ANIMATION_SCENE_SOURCE_SCENE_NAME,
                Aliases.ANIMATION_SCENE_SOURCE_GUID,
                Aliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS,
                Aliases.ANIMATION_SCENE_SOURCE_TIMELINE_INFO,
                Aliases.ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE,
                Aliases.ANIMATION_SCENE_EDIT_MODE_SELECTOR,
                Aliases.ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS,
                Aliases.ANIMATION_TRACK_GUID_CLASS,
                Aliases.ANIMATION_TIMELINE_INFO_ACTIVE_TRACK,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_IN,
                Aliases.ANIMATION_MOVIE_INFO_SET_FADE_IN,
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT,
                Aliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT,
                Aliases.ANIMATION_MODEL_TRACK_CLASS,
                Aliases.ANIMATION_LIVE2D_MODEL_TRACK_CLASS,
                Aliases.ANIMATION_LIVE2D_MODEL_TRACK_MODEL_SOURCE_FILE,
                Aliases.ANIMATION_TRACK_GET_NAME,
                Aliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM,
                Aliases.ANIMATION_EFFECT_GET_ATTR_LIST,
                Aliases.ANIMATION_EFFECT_COMPANION,
                Aliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN,
                Aliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT,
                Aliases.ANIMATION_ATTR_IS_EDITABLE,
                Aliases.ANIMATION_ATTR_GET_ID,
                Aliases.ANIMATION_ID_VALUE,
                Aliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                Aliases.ANIMATION_ATTR_SET_OPTION_PARAM);
        final SceneContext sourceScene = openSceneContext();
        if (sourceScene == null || isEditing(sourceScene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object sourceTrack = resolveReflectFadeSourceTrack(sourceScene, request);
        if (sourceTrack == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final String fadeInKey = request.applyFadeIn() ? readEffectCompanionFadeKey(true) : null;
        final String fadeOutKey = request.applyFadeOut() ? readEffectCompanionFadeKey(false) : null;
        final Integer sourceSceneFadeIn = request.applyFadeIn()
                ? (Integer) support.callSites(animationCommandResolver)
                        .animationMovieInfoGetFadeIn()
                        .invoke(sourceScene.movieInfo())
                : null;
        final Integer sourceSceneFadeOut = request.applyFadeOut()
                ? (Integer) support.callSites(animationCommandResolver)
                        .animationMovieInfoGetFadeOut()
                        .invoke(sourceScene.movieInfo())
                : null;
        final Map<Object, SourceAttrFade> sourceAttrFades = collectSourceAttrFades(sourceTrack, fadeInKey, fadeOutKey);
        final String sourceModelPath = resolveModelSourcePath(sourceTrack);
        final String sourceTrackName = readTrackName(sourceTrack);

        final List<SceneContext> targetScenes = resolveReflectFadeTargetScenes(sourceScene, request);
        if (targetScenes == null || targetScenes.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        for (SceneContext targetScene : targetScenes) {
            if (isEditing(targetScene.editMode())) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        }

        final List<TargetSceneReflectPlan> plans = new ArrayList<>(targetScenes.size());
        for (SceneContext targetScene : targetScenes) {
            final int prevSceneFadeIn = (Integer) support.callSites(animationCommandResolver)
                    .animationMovieInfoGetFadeIn()
                    .invoke(targetScene.movieInfo());
            final int prevSceneFadeOut = (Integer) support.callSites(animationCommandResolver)
                    .animationMovieInfoGetFadeOut()
                    .invoke(targetScene.movieInfo());
            final List<AttrFadeWrite> attrWrites = collectTargetAttrWrites(
                    targetScene, sourceModelPath, sourceTrackName, sourceAttrFades, fadeInKey, fadeOutKey);
            plans.add(new TargetSceneReflectPlan(targetScene, prevSceneFadeIn, prevSceneFadeOut, attrWrites));
        }

        final List<CommittedScene> committedScenes = new ArrayList<>(plans.size());
        for (TargetSceneReflectPlan plan : plans) {
            final SceneContext targetScene = plan.scene();
            final int undoPosBefore = support.undoPosition(targetScene.editMode());
            try {
                final Object groupUndo = support.callSites(animationCommandResolver)
                        .animationSceneEditModeBeginEdit()
                        .invoke(targetScene.editMode(), "Reflect Fade");
                registerSimpleUndo(
                        groupUndo,
                        "Reflect Fade",
                        targetScene.sceneDoc(),
                        () -> applyReflectFadePlan(
                                plan, sourceSceneFadeIn, sourceSceneFadeOut, fadeInKey, fadeOutKey, false),
                        () -> revertReflectFadePlan(
                                plan, sourceSceneFadeIn != null, sourceSceneFadeOut != null, fadeInKey, fadeOutKey));
                applyReflectFadePlan(plan, sourceSceneFadeIn, sourceSceneFadeOut, fadeInKey, fadeOutKey, true);
                support.callSites(animationCommandResolver)
                        .animationSceneEditModeEndEdit()
                        .invoke(targetScene.editMode(), false, null);
                markSceneDirtyAndRepaint(targetScene.sceneDoc());
                committedScenes.add(new CommittedScene(targetScene.editMode(), targetScene.sceneDoc(), undoPosBefore));
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: multi-scene rollback merges cleanup errors with fatal prioritized before rethrow
                Throwable merged = failure;
                try {
                    support.rollbackEdit(targetScene.editMode(), undoPosBefore);
                } catch (RuntimeException | Error currentRollbackFailure) {
                    merged = FatalErrors.mergeForCleanup(currentRollbackFailure, merged);
                }
                for (int i = committedScenes.size() - 1; i >= 0; i--) {
                    final CommittedScene committed = committedScenes.get(i);
                    try {
                        rollbackCommittedScene(committed.editMode(), committed.undoPosBefore());
                        markSceneDirtyAndRepaint(committed.sceneDoc());
                    } catch (RuntimeException | Error committedRollbackFailure) {
                        merged = FatalErrors.mergeForCleanup(committedRollbackFailure, merged);
                    }
                }
                throw FatalErrors.propagate(merged);
            }
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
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

        final Object targetSoundTrackGuid;
        if (request.soundTrackName().isPresent()) {
            final Object soundTrack = findUniqueTrackByName(
                    tracks,
                    Aliases.ANIMATION_SOUND_TRACK_CLASS,
                    request.soundTrackName().get());
            if (soundTrack == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            targetSoundTrackGuid = support.callSites(animationCommandResolver)
                    .animationTrackGetGuid()
                    .invoke(soundTrack);
            if (targetSoundTrackGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        } else {
            targetSoundTrackGuid = null;
        }

        final List<LipSyncAttrEdit> attrEdits = collectLipSyncAttrEdits(lipSyncEffect, request);
        if (attrEdits == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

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
                        for (LipSyncAttrEdit edit : attrEdits) {
                            support.callSites(animationCommandResolver)
                                    .animationAttrSetValueAuto()
                                    .invoke(edit.attr(), 0, edit.targetValue());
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
                        for (LipSyncAttrEdit edit : attrEdits) {
                            if (edit.prevValue() != null) {
                                support.callSites(animationCommandResolver)
                                        .animationAttrSetValueAuto()
                                        .invoke(edit.attr(), 0, edit.prevValue());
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
            for (LipSyncAttrEdit edit : attrEdits) {
                support.callSites(animationCommandResolver)
                        .animationAttrSetValueAuto()
                        .invoke(edit.attr(), 0, edit.targetValue());
                final Object actualValue = support.callSites(animationCommandResolver)
                        .animationAttrGetValue()
                        .invoke(edit.attr(), 0);
                if (!(actualValue instanceof Number number)
                        || Math.abs(number.doubleValue() - edit.targetValue()) > ATTR_VALUE_TOLERANCE) {
                    throw new IllegalStateException("LipSync attribute readback mismatch for " + edit.name()
                            + ": expected=" + edit.targetValue() + " actual=" + actualValue);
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
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_EFFECT_LEVEL,
                "effectLevel",
                request.effectLevel())) {
            return null;
        }
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_BASE,
                "lipSyncBase",
                request.lipSyncBase())) {
            return null;
        }
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_SCALE,
                "lipSyncScale",
                request.lipSyncScale())) {
            return null;
        }
        if (!appendLipSyncAttrEdit(
                edits,
                lipSyncEffect,
                companion,
                Aliases.ANIMATION_LIPSYNC_ATTR_SOUND_LEVEL,
                "soundLevel",
                request.soundLevel())) {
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
            final Optional<Double> targetValue) {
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
                .invoke(attr, 0);
        edits.add(new LipSyncAttrEdit(name, attr, prevValue, targetValue.get()));
        return true;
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
        final Integer actual = parseOptionalInt(raw);
        if (actual == null || actual != expectedMillis) {
            throw new IllegalStateException("Attribute fade option readback mismatch for key " + optionKey
                    + ": expected=" + expectedMillis + " actual=" + raw);
        }
    }

    private Object resolveSingleSelectedTrack(final SceneContext scene) {
        final Object selector = support.callSites(animationCommandResolver)
                .animationSceneEditModeSelector()
                .invoke(scene.editMode());
        if (selector == null) {
            return null;
        }
        final List<Object> selectedGuids = toObjectList(support.callSites(animationCommandResolver)
                .animationTrackSelectorSelectedGuids()
                .invoke(selector));
        Object singleTrackGuid = null;
        for (Object guid : selectedGuids) {
            if (guid == null) {
                continue;
            }
            if (!support.callSites(animationCommandResolver)
                    .animationTrackGuidClass()
                    .isInstance(guid)) {
                continue;
            }
            if (singleTrackGuid != null) {
                return null;
            }
            singleTrackGuid = guid;
        }
        if (singleTrackGuid == null) {
            return null;
        }
        final Object byGuid = support.callSites(animationCommandResolver)
                .animationSceneSourceGetTrackSource()
                .invoke(scene.sceneSource(), singleTrackGuid);
        if (byGuid != null) {
            return byGuid;
        }
        final Object timelineInfo = support.callSites(animationCommandResolver)
                .animationSceneSourceTimelineInfo()
                .invoke(scene.sceneSource());
        return timelineInfo == null
                ? null
                : support.callSites(animationCommandResolver)
                        .animationTimelineInfoActiveTrack()
                        .invoke(timelineInfo);
    }

    private Object resolveReflectFadeSourceTrack(
            final SceneContext sourceScene, final EditorReflectFadeRequest request) {
        if (request.sourceModelTrackName().isPresent()) {
            final Object rawTracks = support.callSites(animationCommandResolver)
                    .animationSceneSourceAllTracks()
                    .invoke(sourceScene.sceneSource());
            if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
                return null;
            }
            return findUniqueTrackByName(
                    tracks,
                    Aliases.ANIMATION_LIVE2D_MODEL_TRACK_CLASS,
                    request.sourceModelTrackName().get());
        }
        final Object selectedTrack = resolveSingleSelectedTrack(sourceScene);
        if (selectedTrack == null
                || !support.callSites(animationCommandResolver)
                        .animationLive2dModelTrackClass()
                        .isInstance(selectedTrack)) {
            return null;
        }
        return selectedTrack;
    }

    private List<SceneContext> resolveReflectFadeTargetScenes(
            final SceneContext sourceScene, final EditorReflectFadeRequest request) {
        final Object animationContent = support.callSites(animationCommandResolver)
                .animationSceneDocAnimationContent()
                .invoke(sourceScene.sceneDoc());
        if (animationContent == null) {
            return null;
        }
        final List<Object> allSceneDocs = toObjectList(support.callSites(animationCommandResolver)
                .animationContentSceneDocs()
                .invoke(animationContent));
        if (allSceneDocs.isEmpty()) {
            return null;
        }
        final Object sourceSceneGuid = support.callSites(animationCommandResolver)
                .animationSceneSourceGuid()
                .invoke(sourceScene.sceneSource());
        final List<NamedSceneContext> otherScenes = new ArrayList<>();
        for (Object doc : allSceneDocs) {
            if (doc == null || doc == sourceScene.sceneDoc()) {
                continue;
            }
            final SceneContext candidate = openSceneContext(doc);
            if (candidate == null) {
                return null;
            }
            final Object candidateGuid = support.callSites(animationCommandResolver)
                    .animationSceneSourceGuid()
                    .invoke(candidate.sceneSource());
            if (sourceSceneGuid != null && Objects.equals(sourceSceneGuid, candidateGuid)) {
                continue;
            }
            final Object rawName = support.callSites(animationCommandResolver)
                    .animationSceneSourceSceneName()
                    .invoke(candidate.sceneSource());
            final String sceneName = rawName instanceof String text ? text : null;
            otherScenes.add(new NamedSceneContext(sceneName, candidate));
        }
        if (otherScenes.isEmpty()) {
            return null;
        }
        if (request.targetSceneNames().isEmpty()) {
            final List<SceneContext> allTargets = new ArrayList<>(otherScenes.size());
            for (NamedSceneContext entry : otherScenes) {
                allTargets.add(entry.scene());
            }
            return allTargets;
        }
        final List<SceneContext> filtered =
                new ArrayList<>(request.targetSceneNames().size());
        for (String requestedName : request.targetSceneNames()) {
            SceneContext matched = null;
            for (NamedSceneContext entry : otherScenes) {
                if (requestedName.equals(entry.name())) {
                    if (matched != null) {
                        return null;
                    }
                    matched = entry.scene();
                }
            }
            if (matched == null) {
                return null;
            }
            if (!filtered.contains(matched)) {
                filtered.add(matched);
            }
        }
        return filtered;
    }

    private Map<Object, SourceAttrFade> collectSourceAttrFades(
            final Object sourceTrack, final String fadeInKey, final String fadeOutKey) {
        final Map<Object, SourceAttrFade> result = new LinkedHashMap<>();
        for (Object attr : collectTrackParameterAttributes(sourceTrack)) {
            final Object attrId = support.callSites(animationCommandResolver)
                    .animationAttrGetId()
                    .invoke(attr);
            if (attrId == null) {
                continue;
            }
            final Integer fadeIn = fadeInKey != null
                    ? parseOptionalInt(support.callSites(animationCommandResolver)
                            .animationAttrGetOptionParam()
                            .invoke(attr, fadeInKey))
                    : null;
            final Integer fadeOut = fadeOutKey != null
                    ? parseOptionalInt(support.callSites(animationCommandResolver)
                            .animationAttrGetOptionParam()
                            .invoke(attr, fadeOutKey))
                    : null;
            if (fadeIn != null || fadeOut != null) {
                result.putIfAbsent(attrIdKey(attrId), new SourceAttrFade(fadeIn, fadeOut));
            }
        }
        return result;
    }

    private List<AttrFadeWrite> collectTargetAttrWrites(
            final SceneContext targetScene,
            final String sourceModelPath,
            final String sourceTrackName,
            final Map<Object, SourceAttrFade> sourceAttrFades,
            final String fadeInKey,
            final String fadeOutKey) {
        if (sourceAttrFades.isEmpty()) {
            return List.of();
        }
        final Object rawTracks = support.callSites(animationCommandResolver)
                .animationSceneSourceAllTracks()
                .invoke(targetScene.sceneSource());
        if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
            return List.of();
        }
        final List<AttrFadeWrite> writes = new ArrayList<>();
        for (Object track : tracks) {
            if (track == null
                    || !support.callSites(animationCommandResolver)
                            .animationLive2dModelTrackClass()
                            .isInstance(track)) {
                continue;
            }
            if (!matchesModelTrack(track, sourceModelPath, sourceTrackName)) {
                continue;
            }
            for (Object attr : collectTrackParameterAttributes(track)) {
                if (!Boolean.TRUE.equals(support.callSites(animationCommandResolver)
                        .animationAttrIsEditable()
                        .invoke(attr))) {
                    continue;
                }
                final Object attrId = support.callSites(animationCommandResolver)
                        .animationAttrGetId()
                        .invoke(attr);
                if (attrId == null) {
                    continue;
                }
                final SourceAttrFade srcFade = sourceAttrFades.get(attrIdKey(attrId));
                if (srcFade == null) {
                    continue;
                }
                final Object prevIn = srcFade.fadeInMillis() != null
                        ? support.callSites(animationCommandResolver)
                                .animationAttrGetOptionParam()
                                .invoke(attr, fadeInKey)
                        : null;
                final Object prevOut = srcFade.fadeOutMillis() != null
                        ? support.callSites(animationCommandResolver)
                                .animationAttrGetOptionParam()
                                .invoke(attr, fadeOutKey)
                        : null;
                writes.add(new AttrFadeWrite(attr, prevIn, prevOut, srcFade.fadeInMillis(), srcFade.fadeOutMillis()));
            }
        }
        return writes;
    }

    private boolean matchesModelTrack(
            final Object targetTrack, final String sourceModelPath, final String sourceTrackName) {
        final String targetModelPath = resolveModelSourcePath(targetTrack);
        if (sourceModelPath != null && targetModelPath != null) {
            return sourceModelPath.equals(targetModelPath);
        }
        final String targetTrackName = readTrackName(targetTrack);
        return sourceTrackName != null && sourceTrackName.equals(targetTrackName);
    }

    private String resolveModelSourcePath(final Object live2dModelTrack) {
        final Object rawFile = support.callSites(animationCommandResolver)
                .animationLive2dModelTrackModelSourceFile()
                .invoke(live2dModelTrack);
        if (rawFile instanceof File file) {
            final String path = file.getPath();
            return path.isBlank() ? null : path;
        }
        if (rawFile instanceof String text && !text.isBlank()) {
            return text;
        }
        return null;
    }

    private String readTrackName(final Object track) {
        final Object rawName = support.callSites(animationCommandResolver)
                .animationTrackGetName()
                .invoke(track);
        return rawName instanceof String text && !text.isBlank() ? text : null;
    }

    private Object attrIdKey(final Object attrId) {
        final Object raw =
                support.callSites(animationCommandResolver).animationIdValue().invoke(attrId);
        return raw instanceof String text && !text.isBlank() ? text : attrId;
    }

    private void applyReflectFadePlan(
            final TargetSceneReflectPlan plan,
            final Integer targetSceneFadeIn,
            final Integer targetSceneFadeOut,
            final String fadeInKey,
            final String fadeOutKey,
            final boolean verifyReadback) {
        final Object movieInfo = plan.scene().movieInfo();
        if (targetSceneFadeIn != null) {
            support.callSites(animationCommandResolver)
                    .animationMovieInfoSetFadeIn()
                    .invoke(movieInfo, targetSceneFadeIn);
            if (verifyReadback) {
                final int actualIn = (Integer) support.callSites(animationCommandResolver)
                        .animationMovieInfoGetFadeIn()
                        .invoke(movieInfo);
                if (actualIn != targetSceneFadeIn) {
                    throw new IllegalStateException(
                            "Reflect fade-in readback mismatch: expected=" + targetSceneFadeIn + " actual=" + actualIn);
                }
            }
        }
        if (targetSceneFadeOut != null) {
            support.callSites(animationCommandResolver)
                    .animationMovieInfoSetFadeOut()
                    .invoke(movieInfo, targetSceneFadeOut);
            if (verifyReadback) {
                final int actualOut = (Integer) support.callSites(animationCommandResolver)
                        .animationMovieInfoGetFadeOut()
                        .invoke(movieInfo);
                if (actualOut != targetSceneFadeOut) {
                    throw new IllegalStateException("Reflect fade-out readback mismatch: expected=" + targetSceneFadeOut
                            + " actual=" + actualOut);
                }
            }
        }
        for (AttrFadeWrite write : plan.attrWrites()) {
            if (write.targetFadeIn() != null) {
                if (verifyReadback) {
                    writeAndVerifyFadeOption(write.attr(), fadeInKey, write.targetFadeIn());
                } else {
                    support.callSites(animationCommandResolver)
                            .animationAttrSetOptionParam()
                            .invoke(write.attr(), fadeInKey, write.targetFadeIn());
                }
            }
            if (write.targetFadeOut() != null) {
                if (verifyReadback) {
                    writeAndVerifyFadeOption(write.attr(), fadeOutKey, write.targetFadeOut());
                } else {
                    support.callSites(animationCommandResolver)
                            .animationAttrSetOptionParam()
                            .invoke(write.attr(), fadeOutKey, write.targetFadeOut());
                }
            }
        }
    }

    private void revertReflectFadePlan(
            final TargetSceneReflectPlan plan,
            final boolean revertFadeIn,
            final boolean revertFadeOut,
            final String fadeInKey,
            final String fadeOutKey) {
        final Object movieInfo = plan.scene().movieInfo();
        if (revertFadeIn) {
            support.callSites(animationCommandResolver)
                    .animationMovieInfoSetFadeIn()
                    .invoke(movieInfo, plan.prevSceneFadeIn());
        }
        if (revertFadeOut) {
            support.callSites(animationCommandResolver)
                    .animationMovieInfoSetFadeOut()
                    .invoke(movieInfo, plan.prevSceneFadeOut());
        }
        for (AttrFadeWrite write : plan.attrWrites()) {
            if (write.targetFadeIn() != null && fadeInKey != null) {
                support.callSites(animationCommandResolver)
                        .animationAttrSetOptionParam()
                        .invoke(write.attr(), fadeInKey, write.prevFadeIn());
            }
            if (write.targetFadeOut() != null && fadeOutKey != null) {
                support.callSites(animationCommandResolver)
                        .animationAttrSetOptionParam()
                        .invoke(write.attr(), fadeOutKey, write.prevFadeOut());
            }
        }
    }

    private void rollbackCommittedScene(final Object editMode, final int undoPosBefore) {
        final VerifiedMemberResolver baseResolver = support.resolver();
        final Object undoManager =
                support.callSites(baseResolver).canvasUndoManager().invoke(editMode);
        final int posAfter =
                (Integer) support.callSites(baseResolver).canvasUndoPos().invoke(undoManager);
        if (posAfter > undoPosBefore) {
            support.callSites(baseResolver).canvasUndo().invoke(undoManager);
        }
        final int posRestored =
                (Integer) support.callSites(baseResolver).canvasUndoPos().invoke(undoManager);
        if (posRestored != undoPosBefore || isEditing(editMode)) {
            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                    "committed scene rollback unverified: expectedUndoPos=" + undoPosBefore + " actual=" + posRestored,
                    null);
        }
    }

    private String readEffectCompanionFadeKey(final boolean fadeIn) {
        final Object companion = support.callSites(animationCommandResolver)
                .animationEffectCompanionStaticField()
                .readStatic();
        if (companion == null) {
            throw new IllegalStateException("ICMvEffect.Companion is null");
        }
        final Object value = fadeIn
                ? support.callSites(animationCommandResolver)
                        .animationEffectCompanionKeyAttrFadeIn()
                        .invoke(companion)
                : support.callSites(animationCommandResolver)
                        .animationEffectCompanionKeyAttrFadeOut()
                        .invoke(companion);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException("ICMvEffect.Companion fade key is invalid: " + value);
        }
        return text;
    }

    private static Integer parseOptionalInt(final Object raw) {
        if (raw instanceof Number number) {
            return number.intValue();
        }
        if (raw instanceof String text && !text.isBlank()) {
            try {
                return Integer.parseInt(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static List<Object> toObjectList(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        final List<Object> result = new ArrayList<>();
        if (raw instanceof Object[] array) {
            for (Object item : array) {
                if (item != null) {
                    result.add(item);
                }
            }
        } else if (raw instanceof Iterable<?> iterable) {
            for (Object item : iterable) {
                if (item != null) {
                    result.add(item);
                }
            }
        }
        return result;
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
        return openSceneContext(sceneDoc);
    }

    private SceneContext openSceneContext(final Object sceneDoc) {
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

    private record NamedSceneContext(String name, SceneContext scene) {}

    private record FadeOptionSnapshot(Object attr, Object prevFadeIn, Object prevFadeOut) {}

    private record SourceAttrFade(Integer fadeInMillis, Integer fadeOutMillis) {}

    private record AttrFadeWrite(
            Object attr, Object prevFadeIn, Object prevFadeOut, Integer targetFadeIn, Integer targetFadeOut) {}

    private record TargetSceneReflectPlan(
            SceneContext scene, int prevSceneFadeIn, int prevSceneFadeOut, List<AttrFadeWrite> attrWrites) {}

    private record CommittedScene(Object editMode, Object sceneDoc, int undoPosBefore) {}

    private record LipSyncAttrEdit(String name, Object attr, Object prevValue, double targetValue) {}
}
