package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import java.util.Map;
import java.util.Set;

/**
 * Handles async native media export jobs (video, animated GIF, PNG sequence) for
 * {@link McpAnimationExportDomain}.
 */
final class McpAnimationMediaExportHandler {

    private final McpAnimationExportSupport.AsyncExportLifecycle<MediaPlan> lifecycle;

    McpAnimationMediaExportHandler(final McpAnimationExportDomain domain) {
        this.lifecycle = new McpAnimationExportSupport.AsyncExportLifecycle<>(
                domain, new McpAnimationExportSupport.AsyncExportStrategy<>() {
                    @Override
                    public String eventTopic() {
                        return "export.media";
                    }

                    @Override
                    public String reportedCode() {
                        return "NATIVE_MEDIA_EXPORT_REPORTED";
                    }

                    @Override
                    public McpAnimationExportSupport.PlanDraft<MediaPlan> preparePlan(
                            final Map<String, Object> args,
                            final String session,
                            final EditorOverwritePolicy overwritePolicy) {
                        final String mediaKind = McpDomainSupport.text(args.get("mediaKind"), 32);
                        final EditorFileCommand command = McpAnimationExportSupport.mediaCommandFor(mediaKind);
                        final Set<String> extensions = McpAnimationExportSupport.mediaExtensionsFor(mediaKind);
                        final String sceneGuid = args.get("sceneGuid") == null
                                ? null
                                : McpDomainSupport.text(args.get("sceneGuid"), 256);
                        final AnimationDocument document = domain.requireAnimationDocument();
                        final AnimationScene scene = McpAnimationExportSupport.resolveScene(document, sceneGuid);
                        final McpAnimationExportSupport.ParsedMediaOptions parsedOptions =
                                McpAnimationExportSupport.parseMediaOptions(mediaKind, args.get("options"), scene);
                        if (parsedOptions.errorResponse() != null) {
                            return McpAnimationExportSupport.PlanDraft.error(parsedOptions.errorResponse());
                        }
                        final EditorFileCommandOptions options = parsedOptions.options();
                        final Map<String, Object> source = McpAnimationExportSupport.summarizeSource(document, scene);
                        final Map<String, Object> extraFields = parsedOptions.exactLoopInfo() != null
                                ? Map.of("exactLoop", parsedOptions.exactLoopInfo())
                                : null;
                        return McpAnimationExportSupport.PlanDraft.of(
                                source,
                                (planSession, policy, planSource, sourceHash, request, created) -> new MediaPlan(
                                        planSession,
                                        scene.guid(),
                                        mediaKind,
                                        command,
                                        extensions,
                                        options,
                                        policy,
                                        planSource,
                                        sourceHash,
                                        request,
                                        created),
                                "mediaKind",
                                mediaKind,
                                extraFields);
                    }

                    @Override
                    public void verifySource(final AnimationDocument document, final MediaPlan plan) {
                        final AnimationScene scene = McpAnimationExportSupport.resolveScene(document, plan.sceneGuid());
                        McpAnimationExportSupport.verifySource(document, scene, plan.source());
                    }

                    @Override
                    public EditorFileCommand command(final MediaPlan plan) {
                        return plan.command();
                    }

                    @Override
                    public boolean requireBundle(final MediaPlan plan) {
                        return plan.command() == EditorFileCommand.EXPORT_PNG_SEQUENCE;
                    }
                });
    }

    Map<String, Object> plan(final Map<String, Object> args) {
        return lifecycle.plan(args);
    }

    Map<String, Object> start(final Map<String, Object> args) {
        return lifecycle.start(args);
    }

    Map<String, Object> result(final Map<String, Object> args) {
        return lifecycle.result(args);
    }

    Map<String, Object> cancel(final Map<String, Object> args) {
        return lifecycle.cancel(args);
    }

    void pruneBefore(final long now, final long ttlNanos) {
        lifecycle.pruneBefore(now, ttlNanos);
    }

    void dropSession(final String session) {
        lifecycle.dropSession(session);
    }

    void closeAll() {
        lifecycle.closeAll();
    }

    record MediaPlan(
            String session,
            String sceneGuid,
            String mediaKind,
            EditorFileCommand command,
            Set<String> extensions,
            EditorFileCommandOptions options,
            EditorOverwritePolicy overwritePolicy,
            Map<String, Object> source,
            String sourceHash,
            Map<String, Object> request,
            long created)
            implements McpAnimationExportSupport.AsyncExportPlan {}
}
