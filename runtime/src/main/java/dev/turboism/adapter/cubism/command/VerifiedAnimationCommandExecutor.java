package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor;
import dev.turboism.adapter.cubism.editor.transaction.AnimationBakeLifecycleEvents;
import dev.turboism.mapping.verification.EditorCommandAnimationVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.animation.AnimationBakeLifecycleEvent;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorNewAnimationRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Domain-scoped executor for animation document creation commands.
 *
 * <p>Gated on the independent {@link EditorCommandAnimationVerificationManifest} slice so
 * animation command verification failures remain isolated from other command domains.</p>
 */
final class VerifiedAnimationCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(EditorParameterizedCommand.NEW_ANIMATION);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver animationCommandResolver;

    VerifiedAnimationCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver animationCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.animationCommandResolver = animationCommandResolver;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    private static final Set<String> NEW_ANIMATION_ALIASES = Set.of(
            Aliases.ANIMATION_COMPANION,
            Aliases.ANIMATION_CREATE,
            Aliases.ANIMATION_SETUP,
            Aliases.ANIMATION_VERIFY,
            Aliases.ANIMATION_OPENER_INSTANCE,
            Aliases.ANIMATION_OPEN_CONTENT);

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        final EditorNewAnimationRequest createRequest = (EditorNewAnimationRequest) request;
        final VerifiedMemberResolver animation = animationCommandResolver;
        if (animation == null
                || !animation.authorizesFeature(
                        EditorCommandAnimationVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandAnimationVerificationManifest.CAPABILITY_ID,
                        NEW_ANIMATION_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        VerifiedCommandSupport.requireResolvable(
                animation,
                Aliases.ANIMATION_COMPANION,
                Aliases.ANIMATION_CREATE,
                Aliases.ANIMATION_SETUP,
                Aliases.ANIMATION_VERIFY,
                Aliases.ANIMATION_OPENER_INSTANCE,
                Aliases.ANIMATION_OPEN_CONTENT);
        support.requireResolvable(support.appInstanceAlias());
        final Object app = support.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object companion =
                support.domainCallSites(animation).animationCompanion().readStatic();
        final Object animationDoc =
                support.domainCallSites(animation).animationCreate().invoke(companion, createRequest.name());
        if (animationDoc == null) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        support.domainCallSites(animation).animationSetup().invoke(animationDoc);
        support.domainCallSites(animation).animationVerify().invokeStatic(animationDoc, false, null, 3, null);
        final Object opener =
                support.domainCallSites(animation).animationOpenerInstance().readStatic();
        final Object opened = support.domainCallSites(animation)
                .animationOpenContent()
                .invoke(opener, app, animationDoc, null, false, null);
        return opened != null
                ? new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId())
                : new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
    }

    static EditorCommandResult withCreateSceneFromSoundsHook(
            final AnimationBakeLifecycleEvents events,
            final java.util.function.Supplier<EditorCommandResult> action) {
        return VerifiedCreateSceneFromSoundsExecutor.withBakeLifecycleHook(
                createSceneFromSoundsHook(events), action);
    }

    static VerifiedCreateSceneFromSoundsExecutor.BakeLifecycleHook createSceneFromSoundsHook(
            final AnimationBakeLifecycleEvents events) {
        final AnimationBakeLifecycleEvents resolved = events == null ? AnimationBakeLifecycleEvents.NO_OP : events;
        return new VerifiedCreateSceneFromSoundsExecutor.BakeLifecycleHook() {
            @Override
            public Optional<String> checkBeforeVetoAndPublishBefore(
                    final String targetId, final Optional<String> audioSourceId) {
                return resolved.checkBeforeVetoAndPublishBefore(
                        AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS,
                        AnimationBakeLifecycleEvent.Mode.SYNC,
                        targetId,
                        Optional.empty(),
                        Optional.empty(),
                        audioSourceId);
            }

            @Override
            public void publishOn(
                    final String targetId,
                    final Optional<String> audioSourceId,
                    final int bakedParameterCount,
                    final int totalKeyframesWritten,
                    final int createdSceneCount) {
                resolved.publishOn(
                        AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS,
                        AnimationBakeLifecycleEvent.Mode.SYNC,
                        targetId,
                        Optional.empty(),
                        Optional.empty(),
                        audioSourceId,
                        new AnimationBakeLifecycleEvents.BakeMetrics(
                                bakedParameterCount, totalKeyframesWritten, createdSceneCount));
            }

            @Override
            public void publishAfter(
                    final String targetId,
                    final Optional<String> audioSourceId,
                    final int bakedParameterCount,
                    final int totalKeyframesWritten,
                    final int createdSceneCount,
                    final boolean succeeded) {
                resolved.publishAfter(
                        AnimationBakeLifecycleEvent.Kind.CREATE_SCENE_FROM_SOUNDS,
                        AnimationBakeLifecycleEvent.Mode.SYNC,
                        targetId,
                        Optional.empty(),
                        Optional.empty(),
                        audioSourceId,
                        new AnimationBakeLifecycleEvents.BakeMetrics(
                                bakedParameterCount, totalKeyframesWritten, createdSceneCount),
                        succeeded);
            }
        };
    }
}
