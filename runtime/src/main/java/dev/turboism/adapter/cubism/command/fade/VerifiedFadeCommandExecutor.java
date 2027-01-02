package dev.turboism.adapter.cubism.command.fade;

import dev.turboism.adapter.cubism.command.fade.FadeCommandHost.SceneContext;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Collaborator executing Cubism 5.3.00+ {@code FADE_SETTING} and {@code REFLECT_FADE} commands
 * using native {@code GroupUndo} transactions and multi-scene rollback.
 */
public final class VerifiedFadeCommandExecutor {

    private final FadeCommandHost host;

    /**
     * Creates a fade command executor backed by the given host bridge.
     *
     * @param host host bridge supplying scene context, undo registration, and prebound call sites
     */
    public VerifiedFadeCommandExecutor(final FadeCommandHost host) {
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Executes a {@code FADE_SETTING} request across scene, selected parameters, or all track
     * parameters scope.
     *
     * @param request fade setting request
     * @return execution result
     */
    public EditorCommandResult fadeSetting(final EditorFadeSettingRequest request) {
        host.requireCommonAnimationSelectors();
        final SceneContext scene = host.openSceneContext();
        if (scene == null || host.isEditing(scene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return switch (request.scope()) {
            case SCENE -> fadeSettingScene(scene, request);
            case SELECTED_PARAMETERS -> fadeSettingParameters(scene, request, true);
            case ALL_TRACK_PARAMETERS -> fadeSettingParameters(scene, request, false);
        };
    }

    private EditorCommandResult fadeSettingScene(final SceneContext scene, final EditorFadeSettingRequest request) {
        host.requireAnimationSelectors(
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_IN,
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_IN,
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT,
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT);
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final int prevFadeIn = (Integer) sites.animationMovieInfoGetFadeIn().invoke(scene.movieInfo());
        final int prevFadeOut = (Integer) sites.animationMovieInfoGetFadeOut().invoke(scene.movieInfo());
        final int targetFadeIn = request.fadeInMillis();
        final int targetFadeOut = request.fadeOutMillis();
        final int undoPosBefore = host.undoPosition(scene.editMode());
        try {
            final Object groupUndo = sites.animationSceneEditModeBeginEdit().invoke(scene.editMode(), "Fade Setting");
            host.registerSimpleUndo(
                    groupUndo,
                    "Fade Setting",
                    scene.sceneDoc(),
                    () -> {
                        sites.animationMovieInfoSetFadeIn().invoke(scene.movieInfo(), targetFadeIn);
                        sites.animationMovieInfoSetFadeOut().invoke(scene.movieInfo(), targetFadeOut);
                    },
                    () -> {
                        final int currentIn =
                                (Integer) sites.animationMovieInfoGetFadeIn().invoke(scene.movieInfo());
                        if (currentIn != prevFadeIn) {
                            sites.animationMovieInfoSetFadeIn().invoke(scene.movieInfo(), prevFadeIn);
                        }
                        final int currentOut =
                                (Integer) sites.animationMovieInfoGetFadeOut().invoke(scene.movieInfo());
                        if (currentOut != prevFadeOut) {
                            sites.animationMovieInfoSetFadeOut().invoke(scene.movieInfo(), prevFadeOut);
                        }
                    });
            sites.animationMovieInfoSetFadeIn().invoke(scene.movieInfo(), targetFadeIn);
            sites.animationMovieInfoSetFadeOut().invoke(scene.movieInfo(), targetFadeOut);
            final int actualIn = (Integer) sites.animationMovieInfoGetFadeIn().invoke(scene.movieInfo());
            final int actualOut = (Integer) sites.animationMovieInfoGetFadeOut().invoke(scene.movieInfo());
            if (actualIn != targetFadeIn || actualOut != targetFadeOut) {
                throw new IllegalStateException("Fade readback mismatch: in=" + actualIn + " out=" + actualOut);
            }
            sites.animationSceneEditModeEndEdit().invoke(scene.editMode(), false, null);
            host.markSceneDirtyAndRepaint(scene.sceneDoc());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            host.rollbackOrThrow(scene.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private EditorCommandResult fadeSettingParameters(
            final SceneContext scene, final EditorFadeSettingRequest request, final boolean selectedOnly) {
        host.requireAnimationSelectors(
                VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_TIMELINE_INFO,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_SELECTOR,
                VerifiedFadeCommandAliases.ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS,
                VerifiedFadeCommandAliases.ANIMATION_TRACK_GUID_CLASS,
                VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_ACTIVE_TRACK,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT,
                VerifiedFadeCommandAliases.ANIMATION_ATTR_IS_EDITABLE,
                VerifiedFadeCommandAliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                VerifiedFadeCommandAliases.ANIMATION_ATTR_SET_OPTION_PARAM);
        if (selectedOnly) {
            host.requireAnimationSelectors(VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_SELECTED_ATTRS);
        } else {
            host.requireAnimationSelectors(
                    VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_CLASS,
                    VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM,
                    VerifiedFadeCommandAliases.ANIMATION_EFFECT_GET_ATTR_LIST);
        }
        final Object selectedTrack = resolveSingleSelectedTrack(scene);
        if (selectedTrack == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final List<Object> candidateAttrs;
        if (selectedOnly) {
            final Object timelineInfo = sites.animationSceneSourceTimelineInfo().invoke(scene.sceneSource());
            if (timelineInfo == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            candidateAttrs =
                    toObjectList(sites.animationTimelineInfoSelectedAttrs().invoke(timelineInfo));
        } else {
            if (!sites.animationModelTrackClass().isInstance(selectedTrack)) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            candidateAttrs = collectTrackParameterAttributes(selectedTrack);
        }
        final String fadeInKey = readEffectCompanionFadeKey(true);
        final String fadeOutKey = readEffectCompanionFadeKey(false);
        final List<FadeOptionSnapshot> snapshots = new ArrayList<>();
        for (Object attr : candidateAttrs) {
            if (attr == null
                    || !Boolean.TRUE.equals(sites.animationAttrIsEditable().invoke(attr))) {
                continue;
            }
            final Object prevIn = sites.animationAttrGetOptionParam().invoke(attr, fadeInKey);
            final Object prevOut = sites.animationAttrGetOptionParam().invoke(attr, fadeOutKey);
            snapshots.add(new FadeOptionSnapshot(attr, prevIn, prevOut));
        }
        if (snapshots.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int targetFadeIn = request.fadeInMillis();
        final int targetFadeOut = request.fadeOutMillis();
        final int undoPosBefore = host.undoPosition(scene.editMode());
        try {
            final Object groupUndo = sites.animationSceneEditModeBeginEdit().invoke(scene.editMode(), "Fade Setting");
            host.registerSimpleUndo(
                    groupUndo,
                    "Fade Setting",
                    scene.sceneDoc(),
                    () -> {
                        for (FadeOptionSnapshot snap : snapshots) {
                            sites.animationAttrSetOptionParam().invoke(snap.attr(), fadeInKey, targetFadeIn);
                            sites.animationAttrSetOptionParam().invoke(snap.attr(), fadeOutKey, targetFadeOut);
                        }
                    },
                    () -> {
                        for (FadeOptionSnapshot snap : snapshots) {
                            restoreFadeOption(snap.attr(), fadeInKey, snap.prevFadeIn());
                            restoreFadeOption(snap.attr(), fadeOutKey, snap.prevFadeOut());
                        }
                    });
            for (FadeOptionSnapshot snap : snapshots) {
                writeAndVerifyFadeOption(snap.attr(), fadeInKey, targetFadeIn);
                writeAndVerifyFadeOption(snap.attr(), fadeOutKey, targetFadeOut);
            }
            sites.animationSceneEditModeEndEdit().invoke(scene.editMode(), false, null);
            host.markSceneDirtyAndRepaint(scene.sceneDoc());
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            host.rollbackOrThrow(scene.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    /**
     * Executes a cross-scene {@code REFLECT_FADE} request with per-scene native {@code GroupUndo}
     * and reverse-order multi-scene rollback on failure.
     *
     * @param request reflect fade request
     * @return execution result
     */
    public EditorCommandResult reflectFade(final EditorReflectFadeRequest request) {
        host.requireCommonAnimationSelectors();
        host.requireAnimationSelectors(
                VerifiedFadeCommandAliases.ANIMATION_SCENE_DOC_ANIMATION_CONTENT,
                VerifiedFadeCommandAliases.ANIMATION_CONTENT_SCENE_DOCS,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_SCENE_NAME,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GUID,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_TIMELINE_INFO,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_SOURCE_GET_TRACK_SOURCE,
                VerifiedFadeCommandAliases.ANIMATION_SCENE_EDIT_MODE_SELECTOR,
                VerifiedFadeCommandAliases.ANIMATION_TRACK_SELECTOR_SELECTED_GUIDS,
                VerifiedFadeCommandAliases.ANIMATION_TRACK_GUID_CLASS,
                VerifiedFadeCommandAliases.ANIMATION_TIMELINE_INFO_ACTIVE_TRACK,
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_IN,
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_IN,
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT,
                VerifiedFadeCommandAliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT,
                VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_CLASS,
                VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_CLASS,
                VerifiedFadeCommandAliases.ANIMATION_LIVE2D_MODEL_TRACK_MODEL_SOURCE_FILE,
                VerifiedFadeCommandAliases.ANIMATION_TRACK_GET_NAME,
                VerifiedFadeCommandAliases.ANIMATION_MODEL_TRACK_GET_KEY_PARAM,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_GET_ATTR_LIST,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_IN,
                VerifiedFadeCommandAliases.ANIMATION_EFFECT_COMPANION_KEY_ATTR_FADE_OUT,
                VerifiedFadeCommandAliases.ANIMATION_ATTR_IS_EDITABLE,
                VerifiedFadeCommandAliases.ANIMATION_ATTR_GET_ID,
                VerifiedFadeCommandAliases.ANIMATION_ID_VALUE,
                VerifiedFadeCommandAliases.ANIMATION_ATTR_GET_OPTION_PARAM,
                VerifiedFadeCommandAliases.ANIMATION_ATTR_SET_OPTION_PARAM);
        final SceneContext sourceScene = host.openSceneContext();
        if (sourceScene == null || host.isEditing(sourceScene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object sourceTrack = resolveReflectFadeSourceTrack(sourceScene, request);
        if (sourceTrack == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final String fadeInKey = request.applyFadeIn() ? readEffectCompanionFadeKey(true) : null;
        final String fadeOutKey = request.applyFadeOut() ? readEffectCompanionFadeKey(false) : null;
        final Integer sourceSceneFadeIn = request.applyFadeIn()
                ? (Integer) sites.animationMovieInfoGetFadeIn().invoke(sourceScene.movieInfo())
                : null;
        final Integer sourceSceneFadeOut = request.applyFadeOut()
                ? (Integer) sites.animationMovieInfoGetFadeOut().invoke(sourceScene.movieInfo())
                : null;
        final Map<Object, SourceAttrFade> sourceAttrFades = collectSourceAttrFades(sourceTrack, fadeInKey, fadeOutKey);
        final String sourceModelPath = resolveModelSourcePath(sourceTrack);
        final String sourceTrackName = readTrackName(sourceTrack);

        final List<SceneContext> targetScenes = resolveReflectFadeTargetScenes(sourceScene, request);
        if (targetScenes == null || targetScenes.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        for (SceneContext targetScene : targetScenes) {
            if (host.isEditing(targetScene.editMode())) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        }

        final List<TargetSceneReflectPlan> plans = new ArrayList<>(targetScenes.size());
        for (SceneContext targetScene : targetScenes) {
            final int prevSceneFadeIn =
                    (Integer) sites.animationMovieInfoGetFadeIn().invoke(targetScene.movieInfo());
            final int prevSceneFadeOut =
                    (Integer) sites.animationMovieInfoGetFadeOut().invoke(targetScene.movieInfo());
            final List<AttrFadeWrite> attrWrites = collectTargetAttrWrites(
                    targetScene, sourceModelPath, sourceTrackName, sourceAttrFades, fadeInKey, fadeOutKey);
            plans.add(new TargetSceneReflectPlan(targetScene, prevSceneFadeIn, prevSceneFadeOut, attrWrites));
        }

        final List<CommittedScene> committedScenes = new ArrayList<>(plans.size());
        for (TargetSceneReflectPlan plan : plans) {
            final SceneContext targetScene = plan.scene();
            final int undoPosBefore = host.undoPosition(targetScene.editMode());
            try {
                final Object groupUndo =
                        sites.animationSceneEditModeBeginEdit().invoke(targetScene.editMode(), "Reflect Fade");
                host.registerSimpleUndo(
                        groupUndo,
                        "Reflect Fade",
                        targetScene.sceneDoc(),
                        () -> applyReflectFadePlan(
                                plan, sourceSceneFadeIn, sourceSceneFadeOut, fadeInKey, fadeOutKey, false),
                        () -> revertReflectFadePlan(
                                plan, sourceSceneFadeIn != null, sourceSceneFadeOut != null, fadeInKey, fadeOutKey));
                applyReflectFadePlan(plan, sourceSceneFadeIn, sourceSceneFadeOut, fadeInKey, fadeOutKey, true);
                sites.animationSceneEditModeEndEdit().invoke(targetScene.editMode(), false, null);
                host.markSceneDirtyAndRepaint(targetScene.sceneDoc());
                committedScenes.add(new CommittedScene(targetScene.editMode(), targetScene.sceneDoc(), undoPosBefore));
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: multi-scene rollback merges cleanup errors with fatal prioritized before rethrow
                Throwable merged = failure;
                try {
                    host.rollbackEdit(targetScene.editMode(), undoPosBefore);
                } catch (RuntimeException | Error currentRollbackFailure) {
                    // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                    merged = FatalErrors.mergeForCleanup(currentRollbackFailure, merged);
                }
                for (int i = committedScenes.size() - 1; i >= 0; i--) {
                    final CommittedScene committed = committedScenes.get(i);
                    try {
                        host.rollbackCommittedScene(committed.editMode(), committed.undoPosBefore());
                        host.markSceneDirtyAndRepaint(committed.sceneDoc());
                    } catch (RuntimeException | Error committedRollbackFailure) {
                        // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                        merged = FatalErrors.mergeForCleanup(committedRollbackFailure, merged);
                    }
                }
                throw FatalErrors.propagate(merged);
            }
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private List<Object> collectTrackParameterAttributes(final Object modelTrack) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Object keyParam = sites.animationModelTrackGetKeyParam().invoke(modelTrack);
        if (keyParam == null) {
            return List.of();
        }
        return toObjectList(sites.animationEffectGetAttrList().invoke(keyParam));
    }

    private void writeAndVerifyFadeOption(final Object attr, final String optionKey, final int expectedMillis) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        sites.animationAttrSetOptionParam().invoke(attr, optionKey, expectedMillis);
        final Object raw = sites.animationAttrGetOptionParam().invoke(attr, optionKey);
        final Integer actual = parseOptionalInt(raw);
        if (actual == null || actual != expectedMillis) {
            throw new IllegalStateException("Attribute fade option readback mismatch for key " + optionKey
                    + ": expected=" + expectedMillis + " actual=" + raw);
        }
    }

    private void restoreFadeOption(final Object attr, final String optionKey, final Object previousValue) {
        host.fadeCallSites()
                .animationAttrSetOptionParam()
                .invoke(
                        attr,
                        optionKey,
                        previousValue != null ? previousValue : EditorFadeSettingRequest.INHERIT_MILLIS);
    }

    private Object resolveSingleSelectedTrack(final SceneContext scene) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Object selector = sites.animationSceneEditModeSelector().invoke(scene.editMode());
        if (selector == null) {
            return null;
        }
        final List<Object> selectedGuids =
                toObjectList(sites.animationTrackSelectorSelectedGuids().invoke(selector));
        Object singleTrackGuid = null;
        for (Object guid : selectedGuids) {
            if (guid == null || !sites.animationTrackGuidClass().isInstance(guid)) {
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
        final Object byGuid = sites.animationSceneSourceGetTrackSource().invoke(scene.sceneSource(), singleTrackGuid);
        if (byGuid != null) {
            return byGuid;
        }
        final Object timelineInfo = sites.animationSceneSourceTimelineInfo().invoke(scene.sceneSource());
        return timelineInfo == null
                ? null
                : sites.animationTimelineInfoActiveTrack().invoke(timelineInfo);
    }

    private Object resolveReflectFadeSourceTrack(
            final SceneContext sourceScene, final EditorReflectFadeRequest request) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        if (request.sourceModelTrackName().isPresent()) {
            final Object rawTracks = sites.animationSceneSourceAllTracks().invoke(sourceScene.sceneSource());
            if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
                return null;
            }
            return findUniqueLive2dModelTrackByName(
                    tracks, request.sourceModelTrackName().get());
        }
        final Object selectedTrack = resolveSingleSelectedTrack(sourceScene);
        if (selectedTrack == null || !sites.animationLive2dModelTrackClass().isInstance(selectedTrack)) {
            return null;
        }
        return selectedTrack;
    }

    private Object findUniqueLive2dModelTrackByName(final List<?> tracks, final String targetName) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        Object matched = null;
        for (Object track : tracks) {
            if (track == null || !sites.animationLive2dModelTrackClass().isInstance(track)) {
                continue;
            }
            final Object rawName = sites.animationTrackGetName().invoke(track);
            if (rawName instanceof String name && targetName.equals(name)) {
                if (matched != null) {
                    return null;
                }
                matched = track;
            }
        }
        return matched;
    }

    private List<SceneContext> resolveReflectFadeTargetScenes(
            final SceneContext sourceScene, final EditorReflectFadeRequest request) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Object animationContent =
                sites.animationSceneDocAnimationContent().invoke(sourceScene.sceneDoc());
        if (animationContent == null) {
            return null;
        }
        final List<Object> allSceneDocs =
                toObjectList(sites.animationContentSceneDocs().invoke(animationContent));
        if (allSceneDocs.isEmpty()) {
            return null;
        }
        final Object sourceSceneGuid = sites.animationSceneSourceGuid().invoke(sourceScene.sceneSource());
        final List<NamedSceneContext> otherScenes = new ArrayList<>();
        for (Object doc : allSceneDocs) {
            if (doc == null || doc == sourceScene.sceneDoc()) {
                continue;
            }
            final SceneContext candidate = host.openSceneContext(doc);
            if (candidate == null) {
                return null;
            }
            final Object candidateGuid = sites.animationSceneSourceGuid().invoke(candidate.sceneSource());
            if (sourceSceneGuid != null && Objects.equals(sourceSceneGuid, candidateGuid)) {
                continue;
            }
            final Object rawName = sites.animationSceneSourceSceneName().invoke(candidate.sceneSource());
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
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Map<Object, SourceAttrFade> result = new LinkedHashMap<>();
        for (Object attr : collectTrackParameterAttributes(sourceTrack)) {
            final Object attrId = sites.animationAttrGetId().invoke(attr);
            if (attrId == null) {
                continue;
            }
            final Integer fadeIn = fadeInKey != null
                    ? parseOptionalInt(sites.animationAttrGetOptionParam().invoke(attr, fadeInKey))
                    : null;
            final Integer fadeOut = fadeOutKey != null
                    ? parseOptionalInt(sites.animationAttrGetOptionParam().invoke(attr, fadeOutKey))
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
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Object rawTracks = sites.animationSceneSourceAllTracks().invoke(targetScene.sceneSource());
        if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
            return List.of();
        }
        final List<AttrFadeWrite> writes = new ArrayList<>();
        for (Object track : tracks) {
            if (track == null || !sites.animationLive2dModelTrackClass().isInstance(track)) {
                continue;
            }
            if (!matchesModelTrack(track, sourceModelPath, sourceTrackName)) {
                continue;
            }
            for (Object attr : collectTrackParameterAttributes(track)) {
                if (!Boolean.TRUE.equals(sites.animationAttrIsEditable().invoke(attr))) {
                    continue;
                }
                final Object attrId = sites.animationAttrGetId().invoke(attr);
                if (attrId == null) {
                    continue;
                }
                final SourceAttrFade srcFade = sourceAttrFades.get(attrIdKey(attrId));
                if (srcFade == null) {
                    continue;
                }
                final Object prevIn = srcFade.fadeInMillis() != null
                        ? sites.animationAttrGetOptionParam().invoke(attr, fadeInKey)
                        : null;
                final Object prevOut = srcFade.fadeOutMillis() != null
                        ? sites.animationAttrGetOptionParam().invoke(attr, fadeOutKey)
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
        final Object rawFile =
                host.fadeCallSites().animationLive2dModelTrackModelSourceFile().invoke(live2dModelTrack);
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
        final Object rawName = host.fadeCallSites().animationTrackGetName().invoke(track);
        return rawName instanceof String text && !text.isBlank() ? text : null;
    }

    private Object attrIdKey(final Object attrId) {
        final Object raw = host.fadeCallSites().animationIdValue().invoke(attrId);
        return raw instanceof String text && !text.isBlank() ? text : attrId;
    }

    private void applyReflectFadePlan(
            final TargetSceneReflectPlan plan,
            final Integer targetSceneFadeIn,
            final Integer targetSceneFadeOut,
            final String fadeInKey,
            final String fadeOutKey,
            final boolean verifyReadback) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Object movieInfo = plan.scene().movieInfo();
        if (targetSceneFadeIn != null) {
            sites.animationMovieInfoSetFadeIn().invoke(movieInfo, targetSceneFadeIn);
            if (verifyReadback) {
                final int actualIn =
                        (Integer) sites.animationMovieInfoGetFadeIn().invoke(movieInfo);
                if (actualIn != targetSceneFadeIn) {
                    throw new IllegalStateException(
                            "Reflect fade-in readback mismatch: expected=" + targetSceneFadeIn + " actual=" + actualIn);
                }
            }
        }
        if (targetSceneFadeOut != null) {
            sites.animationMovieInfoSetFadeOut().invoke(movieInfo, targetSceneFadeOut);
            if (verifyReadback) {
                final int actualOut =
                        (Integer) sites.animationMovieInfoGetFadeOut().invoke(movieInfo);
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
                    sites.animationAttrSetOptionParam().invoke(write.attr(), fadeInKey, write.targetFadeIn());
                }
            }
            if (write.targetFadeOut() != null) {
                if (verifyReadback) {
                    writeAndVerifyFadeOption(write.attr(), fadeOutKey, write.targetFadeOut());
                } else {
                    sites.animationAttrSetOptionParam().invoke(write.attr(), fadeOutKey, write.targetFadeOut());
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
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Object movieInfo = plan.scene().movieInfo();
        if (revertFadeIn) {
            sites.animationMovieInfoSetFadeIn().invoke(movieInfo, plan.prevSceneFadeIn());
        }
        if (revertFadeOut) {
            sites.animationMovieInfoSetFadeOut().invoke(movieInfo, plan.prevSceneFadeOut());
        }
        for (AttrFadeWrite write : plan.attrWrites()) {
            if (write.targetFadeIn() != null && fadeInKey != null) {
                restoreFadeOption(write.attr(), fadeInKey, write.prevFadeIn());
            }
            if (write.targetFadeOut() != null && fadeOutKey != null) {
                restoreFadeOption(write.attr(), fadeOutKey, write.prevFadeOut());
            }
        }
    }

    private String readEffectCompanionFadeKey(final boolean fadeIn) {
        final GeneratedFadeCommandCallSites sites = host.fadeCallSites();
        final Object companion = sites.animationEffectCompanionStaticField().readStatic();
        if (companion == null) {
            throw new IllegalStateException("ICMvEffect.Companion is null");
        }
        final Object value = fadeIn
                ? sites.animationEffectCompanionKeyAttrFadeIn().invoke(companion)
                : sites.animationEffectCompanionKeyAttrFadeOut().invoke(companion);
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

    private record NamedSceneContext(String name, SceneContext scene) {}

    private record FadeOptionSnapshot(Object attr, Object prevFadeIn, Object prevFadeOut) {}

    private record SourceAttrFade(Integer fadeInMillis, Integer fadeOutMillis) {}

    private record AttrFadeWrite(
            Object attr, Object prevFadeIn, Object prevFadeOut, Integer targetFadeIn, Integer targetFadeOut) {}

    private record TargetSceneReflectPlan(
            SceneContext scene, int prevSceneFadeIn, int prevSceneFadeOut, List<AttrFadeWrite> attrWrites) {}

    private record CommittedScene(Object editMode, Object sceneDoc, int undoPosBefore) {}
}
