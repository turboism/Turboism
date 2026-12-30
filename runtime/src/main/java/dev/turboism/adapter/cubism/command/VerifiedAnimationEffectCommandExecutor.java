package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.fade.FadeCommandHost;
import dev.turboism.adapter.cubism.command.fade.GeneratedFadeCommandCallSites;
import dev.turboism.adapter.cubism.command.fade.VerifiedFadeCommandExecutor;
import dev.turboism.adapter.cubism.command.lipsync.VerifiedAnimationLipSyncAliases;
import dev.turboism.adapter.cubism.command.lipsync.VerifiedAnimationLipSyncBakeSupport;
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
    private static final double ATTR_VALUE_TOLERANCE = 1e-6;
    private static final Method LIST_ADD = resolveListAddMethod();

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.FADE_SETTING,
            EditorParameterizedCommand.REFLECT_FADE,
            EditorParameterizedCommand.LIPSYNC);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver animationCommandResolver;
    private final VerifiedFadeCommandExecutor fadeExecutor;
    private final VerifiedAnimationLipSyncBakeSupport lipSyncBakeSupport;

    VerifiedAnimationEffectCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver animationCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.animationCommandResolver = animationCommandResolver;
        this.fadeExecutor = new VerifiedFadeCommandExecutor(asFadeHost());
        this.lipSyncBakeSupport = new VerifiedAnimationLipSyncBakeSupport(this::bakeCallSites);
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
            case FADE_SETTING -> fadeExecutor.fadeSetting((EditorFadeSettingRequest) request);
            case REFLECT_FADE -> fadeExecutor.reflectFade((EditorReflectFadeRequest) request);
            case LIPSYNC -> lipSync((EditorLipSyncRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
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
        requireVolumeTypeAndBakeSelectors(request);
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
                ? lipSyncBakeSupport.resolveLipSyncSoundLevelAttr(lipSyncEffect)
                : null;
        if ((request.volumeType().isPresent() || request.bakeAudioKeyframes()) && soundLevelAttr == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final Integer targetVolumeTypeNative = request.volumeType().isPresent()
                ? lipSyncBakeSupport.resolveNativeVolumeType(
                        request.volumeType().get())
                : null;
        final Object prevVolumeTypeOption = request.volumeType().isPresent()
                ? support.callSites(animationCommandResolver)
                        .animationAttrGetOptionParam()
                        .invoke(soundLevelAttr, VerifiedAnimationLipSyncBakeSupport.OPTION_KEY_LIP_SYNC_VOLUME_TYPE)
                : null;

        final VerifiedAnimationLipSyncBakeSupport.LipSyncBakePlan bakePlan;
        if (request.bakeAudioKeyframes()) {
            final Object bakeSoundTrack = resolvedSoundTrack != null
                    ? resolvedSoundTrack
                    : lipSyncBakeSupport.findUniqueSoundTrackByGuid(
                            tracks,
                            support.callSites(animationCommandResolver)
                                    .animationLipsyncSyncTrackGuidField()
                                    .read(lipSyncEffect));
            if (bakeSoundTrack == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final AnimationLipSyncEffect.VolumeType effectiveVolumeType = request.volumeType()
                    .orElseGet(
                            () -> lipSyncBakeSupport.decodeVolumeTypeOption(support.callSites(animationCommandResolver)
                                    .animationAttrGetOptionParam()
                                    .invoke(
                                            soundLevelAttr,
                                            VerifiedAnimationLipSyncBakeSupport.OPTION_KEY_LIP_SYNC_VOLUME_TYPE)));
            bakePlan = lipSyncBakeSupport.prepareLipSyncBakePlan(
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
                                    .invoke(
                                            soundLevelAttr,
                                            VerifiedAnimationLipSyncBakeSupport.OPTION_KEY_LIP_SYNC_VOLUME_TYPE,
                                            targetVolumeTypeNative);
                        }
                        if (bakePlan != null) {
                            lipSyncBakeSupport.applyBakedCurve(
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
                                    .invoke(
                                            soundLevelAttr,
                                            VerifiedAnimationLipSyncBakeSupport.OPTION_KEY_LIP_SYNC_VOLUME_TYPE,
                                            prevVolumeTypeOption);
                        }
                        if (bakePlan != null) {
                            lipSyncBakeSupport.applyBakedCurve(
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
                        .invoke(
                                soundLevelAttr,
                                VerifiedAnimationLipSyncBakeSupport.OPTION_KEY_LIP_SYNC_VOLUME_TYPE,
                                targetVolumeTypeNative);
                final Object actualVolumeType = support.callSites(animationCommandResolver)
                        .animationAttrGetOptionParam()
                        .invoke(soundLevelAttr, VerifiedAnimationLipSyncBakeSupport.OPTION_KEY_LIP_SYNC_VOLUME_TYPE);
                if (!(actualVolumeType instanceof Number num) || num.intValue() != targetVolumeTypeNative) {
                    throw new IllegalStateException("LipSync volumeType readback mismatch: expected="
                            + targetVolumeTypeNative + " actual=" + actualVolumeType);
                }
            }
            if (bakePlan != null) {
                lipSyncBakeSupport.applyBakedCurve(
                        bakePlan.sequence(), bakePlan.startFrame(), bakePlan.endFrame(), bakePlan.bakedKeyframes());
                lipSyncBakeSupport.verifyBakedCurve(bakePlan.sequence(), bakePlan.bakedKeyframes());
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

    private VerifiedAnimationLipSyncBakeSupport.BakeCallSites bakeCallSites() {
        final VerifiedCommandCallSites sites = support.callSites(animationCommandResolver);
        return new VerifiedAnimationLipSyncBakeSupport.BakeCallSites(
                sites.animationLipsyncCompanionStaticField(),
                sites.animationLipsyncAttrSoundLevelDynM(),
                sites.animationEffectGetAttr(),
                sites.animationLipsyncVolumeTypeTrackOutput(),
                sites.animationLipsyncVolumeTypeSoundSource(),
                sites.animationSoundTrackClass(),
                sites.animationTrackGetGuid(),
                sites.animationMovieInfoGetFps(),
                sites.animationProgressClass(),
                sites.animationJavaSoundTrackClass(),
                sites.animationJavaSoundTrackGetSoundLevel(),
                sites.animationSceneTrackClass(),
                sites.animationSceneTrackGetSoundLevel(),
                sites.animationTrackGetStart(),
                sites.animationTrackGetEnd(),
                sites.animationSoundTrackGetStartFrame(),
                sites.animationAttrFGetValueData(),
                sites.animationAttrFGetKeyFrames(),
                sites.animationMutableSequenceClass(),
                sites.animationMutableSequenceGetDoubleValue(),
                sites.animationMutableSequenceRemoveDoubleValueAuto(),
                sites.animationMutableSequenceSetDoubleValueAuto(),
                sites.animationMutableSequenceForceUpdate(),
                sites.animationTrackGetMute(),
                sites.animationTrackGetSoundEffect(),
                sites.animationSoundEffectAttrVolumeField(),
                sites.animationMovieSoundLevelGetLevel01(),
                sites.animationAttrGetValue());
    }

    private void requireVolumeTypeAndBakeSelectors(final EditorLipSyncRequest request) {
        if (request.volumeType().isPresent() || request.bakeAudioKeyframes()) {
            VerifiedCommandSupport.requireResolvable(
                    animationCommandResolver,
                    Aliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                    Aliases.ANIMATION_ATTR_SET_OPTION_PARAM,
                    VerifiedAnimationLipSyncAliases.ANIMATION_LIPSYNC_VOLUME_TYPE_TRACK_OUTPUT,
                    VerifiedAnimationLipSyncAliases.ANIMATION_LIPSYNC_VOLUME_TYPE_SOUND_SOURCE);
        }
        if (request.bakeAudioKeyframes()) {
            VerifiedCommandSupport.requireResolvable(
                    animationCommandResolver,
                    VerifiedAnimationLipSyncAliases.ANIMATION_JAVA_SOUND_TRACK_CLASS,
                    VerifiedAnimationLipSyncAliases.ANIMATION_SCENE_TRACK_CLASS,
                    VerifiedAnimationLipSyncAliases.ANIMATION_JAVA_SOUND_TRACK_GET_SOUND_LEVEL,
                    VerifiedAnimationLipSyncAliases.ANIMATION_SCENE_TRACK_GET_SOUND_LEVEL,
                    VerifiedAnimationLipSyncAliases.ANIMATION_SOUND_TRACK_GET_START_FRAME,
                    VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_START,
                    VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_END,
                    VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_MUTE,
                    VerifiedAnimationLipSyncAliases.ANIMATION_TRACK_GET_SOUND_EFFECT,
                    VerifiedAnimationLipSyncAliases.ANIMATION_SOUND_EFFECT_ATTR_VOLUME,
                    VerifiedAnimationLipSyncAliases.ANIMATION_MOVIE_INFO_GET_FPS,
                    VerifiedAnimationLipSyncAliases.ANIMATION_MOVIE_SOUND_LEVEL_GET_LEVEL01,
                    VerifiedAnimationLipSyncAliases.ANIMATION_PROGRESS_CLASS,
                    VerifiedAnimationLipSyncAliases.ANIMATION_ATTR_F_GET_VALUE_DATA,
                    VerifiedAnimationLipSyncAliases.ANIMATION_ATTR_F_GET_KEY_FRAMES,
                    VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_CLASS,
                    VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO,
                    VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO,
                    VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_GET_DOUBLE_VALUE,
                    VerifiedAnimationLipSyncAliases.ANIMATION_MUTABLE_SEQUENCE_FORCE_UPDATE);
        }
    }

    void registerSimpleUndo(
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

    void markSceneDirtyAndRepaint(final Object sceneDoc) {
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

    void requireCommonAnimationSelectors() {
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

    SceneContext openSceneContext() {
        final Object sceneDoc = support.sceneContext().activeSceneDocument();
        return openSceneContext(sceneDoc);
    }

    SceneContext openSceneContext(final Object sceneDoc) {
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

    boolean isEditing(final Object editMode) {
        return (Boolean) support.callSites(animationCommandResolver)
                .animationSceneEditModeIsEditing()
                .invoke(editMode);
    }

    void rollbackOrThrow(final Object editMode, final int undoPosBefore, final Throwable failure) {
        try {
            support.rollbackEdit(editMode, undoPosBefore);
        } catch (RuntimeException | Error rollbackFailure) {
            // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
            throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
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

    private FadeCommandHost asFadeHost() {
        return new FadeCommandHost() {
            @Override
            public void requireCommonAnimationSelectors() {
                VerifiedAnimationEffectCommandExecutor.this.requireCommonAnimationSelectors();
            }

            @Override
            public void requireAnimationSelectors(final String... aliases) {
                VerifiedCommandSupport.requireResolvable(animationCommandResolver, aliases);
            }

            @Override
            public FadeCommandHost.SceneContext openSceneContext() {
                return toFadeSceneContext(VerifiedAnimationEffectCommandExecutor.this.openSceneContext());
            }

            @Override
            public FadeCommandHost.SceneContext openSceneContext(final Object sceneDoc) {
                return toFadeSceneContext(VerifiedAnimationEffectCommandExecutor.this.openSceneContext(sceneDoc));
            }

            @Override
            public boolean isEditing(final Object editMode) {
                return VerifiedAnimationEffectCommandExecutor.this.isEditing(editMode);
            }

            @Override
            public int undoPosition(final Object editMode) {
                return support.undoPosition(editMode);
            }

            @Override
            public void registerSimpleUndo(
                    final Object groupUndo,
                    final String label,
                    final Object sceneDoc,
                    final Runnable redoAction,
                    final Runnable undoAction) {
                VerifiedAnimationEffectCommandExecutor.this.registerSimpleUndo(
                        groupUndo, label, sceneDoc, redoAction, undoAction);
            }

            @Override
            public void markSceneDirtyAndRepaint(final Object sceneDoc) {
                VerifiedAnimationEffectCommandExecutor.this.markSceneDirtyAndRepaint(sceneDoc);
            }

            @Override
            public void rollbackOrThrow(final Object editMode, final int undoPosBefore, final Throwable failure) {
                VerifiedAnimationEffectCommandExecutor.this.rollbackOrThrow(editMode, undoPosBefore, failure);
            }

            @Override
            public void rollbackEdit(final Object editMode, final int undoPosBefore) {
                support.rollbackEdit(editMode, undoPosBefore);
            }

            @Override
            public void rollbackCommittedScene(final Object editMode, final int undoPosBefore) {
                VerifiedAnimationEffectCommandExecutor.this.rollbackCommittedScene(editMode, undoPosBefore);
            }

            @Override
            public GeneratedFadeCommandCallSites fadeCallSites() {
                return support.fadeCallSites(animationCommandResolver);
            }
        };
    }

    private static FadeCommandHost.SceneContext toFadeSceneContext(final SceneContext scene) {
        return scene == null
                ? null
                : new FadeCommandHost.SceneContext(
                        scene.sceneDoc(), scene.editMode(), scene.sceneSource(), scene.movieInfo());
    }

    private record SceneContext(Object sceneDoc, Object editMode, Object sceneSource, Object movieInfo) {}

    private record LipSyncAttrEdit(String name, Object attr, Object prevValue, double targetValue) {}
}
