package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for animation fade-setting, fade-reflection, and lip-sync commands.
 *
 * <p>Gated on the independent {@link EditorCommandAnimationVerificationManifest} slice. Every
 * mutating operation guards against active edits ({@code isEditing}), executes inside a single
 * native Undo step, and verifies Undo rollback on failure.</p>
 */
final class VerifiedAnimationEffectCommandExecutor implements VerifiedParameterizedCommandExecutor {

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
        final int undoPosBefore = support.undoPosition(scene.editMode());
        try {
            animationCommandResolver.invoke(
                    Aliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT, scene.editMode(), "Fade Setting");
            animationCommandResolver.invoke(
                    Aliases.ANIMATION_MOVIE_INFO_SET_FADE_IN, scene.movieInfo(), request.fadeInMillis());
            animationCommandResolver.invoke(
                    Aliases.ANIMATION_MOVIE_INFO_SET_FADE_OUT, scene.movieInfo(), request.fadeOutMillis());
            final int actualIn = (Integer)
                    animationCommandResolver.invoke(Aliases.ANIMATION_MOVIE_INFO_GET_FADE_IN, scene.movieInfo());
            final int actualOut = (Integer)
                    animationCommandResolver.invoke(Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT, scene.movieInfo());
            if (actualIn != request.fadeInMillis() || actualOut != request.fadeOutMillis()) {
                throw new IllegalStateException("Fade readback mismatch: in=" + actualIn + " out=" + actualOut);
            }
            animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT, scene.editMode(), false, null);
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
                Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT);
        final SceneContext scene = openSceneContext();
        if (scene == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (isEditing(scene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object rawTracks =
                animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS, scene.sceneSource());
        if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int undoPosBefore = support.undoPosition(scene.editMode());
        try {
            animationCommandResolver.invoke(
                    Aliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT, scene.editMode(), "Reflect Fade");
            if (request.applyFadeIn()) {
                animationCommandResolver.invoke(Aliases.ANIMATION_MOVIE_INFO_GET_FADE_IN, scene.movieInfo());
            }
            if (request.applyFadeOut()) {
                animationCommandResolver.invoke(Aliases.ANIMATION_MOVIE_INFO_GET_FADE_OUT, scene.movieInfo());
            }
            animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT, scene.editMode(), false, null);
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
                Aliases.ANIMATION_MODEL_TRACK_GET_LIPSYNC,
                Aliases.ANIMATION_LIPSYNC_SET_INVERT,
                Aliases.ANIMATION_LIPSYNC_SET_RELATIVE);
        final SceneContext scene = openSceneContext();
        if (scene == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (isEditing(scene.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object rawTracks =
                animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_SOURCE_ALL_TRACKS, scene.sceneSource());
        if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int undoPosBefore = support.undoPosition(scene.editMode());
        try {
            animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT, scene.editMode(), "LipSync");
            int updatedTracks = 0;
            for (Object track : tracks) {
                final Object lipSyncEffect =
                        animationCommandResolver.invoke(Aliases.ANIMATION_MODEL_TRACK_GET_LIPSYNC, track);
                if (lipSyncEffect != null) {
                    animationCommandResolver.invoke(
                            Aliases.ANIMATION_LIPSYNC_SET_INVERT, lipSyncEffect, request.invert());
                    animationCommandResolver.invoke(
                            Aliases.ANIMATION_LIPSYNC_SET_RELATIVE, lipSyncEffect, request.relative());
                    updatedTracks++;
                }
            }
            if (updatedTracks == 0) {
                support.rollbackEdit(scene.editMode(), undoPosBefore);
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT, scene.editMode(), false, null);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and cleanup merge with fatal prioritized before rethrow
            rollbackOrThrow(scene.editMode(), undoPosBefore, failure);
            throw failure;
        }
    }

    private void requireCommonAnimationSelectors() {
        support.requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.FILE_SCENE_CONTENT,
                Aliases.FILE_SCENE_DOCUMENT,
                Aliases.CANVAS_UNDO_MANAGER,
                Aliases.CANVAS_UNDO_POS,
                Aliases.CANVAS_UNDO,
                Aliases.CANVAS_END_EDIT_DEFAULT,
                Aliases.CANVAS_IS_EDITING,
                support.appInstanceAlias());
        VerifiedCommandSupport.requireResolvable(
                animationCommandResolver,
                Aliases.ANIMATION_SCENE_DOC_EDIT_MODE,
                Aliases.ANIMATION_SCENE_DOC_SCENE_SOURCE,
                Aliases.ANIMATION_SCENE_SOURCE_MOVIE_INFO,
                Aliases.ANIMATION_SCENE_EDIT_MODE_IS_EDITING,
                Aliases.ANIMATION_SCENE_EDIT_MODE_BEGIN_EDIT,
                Aliases.ANIMATION_SCENE_EDIT_MODE_END_EDIT);
    }

    private SceneContext openSceneContext() {
        final Object viewContext =
                support.resolver().invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, support.appInstance());
        if (viewContext == null || !support.resolver().isInstance(Aliases.FILE_SCENE_CONTENT, viewContext)) {
            return null;
        }
        final Object sceneDoc = support.resolver().invoke(Aliases.FILE_SCENE_DOCUMENT, viewContext);
        if (sceneDoc == null) {
            return null;
        }
        final Object editMode = animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_DOC_EDIT_MODE, sceneDoc);
        final Object sceneSource = animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_DOC_SCENE_SOURCE, sceneDoc);
        if (editMode == null || sceneSource == null) {
            return null;
        }
        final Object movieInfo =
                animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_SOURCE_MOVIE_INFO, sceneSource);
        if (movieInfo == null) {
            return null;
        }
        return new SceneContext(editMode, sceneSource, movieInfo);
    }

    private boolean isEditing(final Object editMode) {
        return (Boolean) animationCommandResolver.invoke(Aliases.ANIMATION_SCENE_EDIT_MODE_IS_EDITING, editMode);
    }

    private void rollbackOrThrow(final Object editMode, final int undoPosBefore, final Throwable failure) {
        try {
            support.rollbackEdit(editMode, undoPosBefore);
        } catch (RuntimeException | Error rollbackFailure) {
            // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
            throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
        }
    }

    private record SceneContext(Object editMode, Object sceneSource, Object movieInfo) {}
}
