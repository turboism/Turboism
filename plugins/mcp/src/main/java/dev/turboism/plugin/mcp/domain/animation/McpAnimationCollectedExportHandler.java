package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Handles async dialog-free collected animation export jobs (directory bundle / ZIP) for
 * {@link McpAnimationExportDomain}.
 */
final class McpAnimationCollectedExportHandler {

    private final McpAnimationExportSupport.AsyncExportLifecycle<CollectedPlan> lifecycle;

    McpAnimationCollectedExportHandler(final McpAnimationExportDomain domain) {
        this.lifecycle = new McpAnimationExportSupport.AsyncExportLifecycle<>(
                domain, new McpAnimationExportSupport.AsyncExportStrategy<>() {
                    @Override
                    public String eventTopic() {
                        return "export.collected";
                    }

                    @Override
                    public String reportedCode() {
                        return "COLLECTED_ANIMATION_EXPORT_REPORTED";
                    }

                    @Override
                    public McpAnimationExportSupport.PlanDraft<CollectedPlan> preparePlan(
                            final Map<String, Object> args,
                            final String session,
                            final EditorOverwritePolicy overwritePolicy) {
                        final String format = McpDomainSupport.text(args.get("format"), 32);
                        final boolean archiveAsZip;
                        if ("DIRECTORY".equals(format)) {
                            archiveAsZip = false;
                        } else if ("ZIP".equals(format)) {
                            archiveAsZip = true;
                        } else {
                            throw new IllegalArgumentException("Unsupported format: " + format);
                        }
                        final EditorCollectedAnimationExportOptions options =
                                parseCollectedOptions(archiveAsZip, args.get("options"));
                        final AnimationDocument document = domain.requireAnimationDocument();
                        final Map<String, Object> source = summarizeCollectedSource(document);
                        final Set<String> extensions = archiveAsZip
                                ? McpAnimationExportDomain.COLLECTED_ZIP_EXTENSIONS
                                : McpAnimationExportDomain.COLLECTED_DIRECTORY_EXTENSIONS;
                        return McpAnimationExportSupport.PlanDraft.of(
                                source,
                                (planSession, policy, planSource, sourceHash, request, created) -> new CollectedPlan(
                                        planSession,
                                        format,
                                        archiveAsZip,
                                        extensions,
                                        options,
                                        policy,
                                        planSource,
                                        sourceHash,
                                        request,
                                        created),
                                "format",
                                format,
                                null);
                    }

                    @Override
                    public void verifySource(final AnimationDocument document, final CollectedPlan plan) {
                        verifyCollectedSource(document, plan.source());
                    }

                    @Override
                    public EditorFileCommand command(final CollectedPlan plan) {
                        return EditorFileCommand.EXPORT_COLLECTED_ANIMATION;
                    }

                    @Override
                    public boolean requireBundle(final CollectedPlan plan) {
                        return !plan.archiveAsZip();
                    }

                    @Override
                    public void onSourceVerified(
                            final McpAnimationExportSupport.AsyncExportJob job, final CollectedPlan plan) {
                        job.resourceSummary = plan.source();
                    }

                    @Override
                    public void populateOutput(
                            final McpAnimationExportSupport.AsyncExportJob job, final Map<String, Object> out) {
                        out.put("resourceSummary", job.resourceSummary);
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

    static Map<String, Object> summarizeCollectedSource(final AnimationDocument document) {
        final AnimationResourceTree tree = document.resources();
        final List<String> brokenGuids = tree.brokenEntries().stream()
                .map(AnimationResourceEntry::guid)
                .sorted()
                .toList();
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("animationName", document.animationName());
        out.put("totalCount", tree.entries().size());
        out.put("brokenCount", tree.brokenEntries().size());
        out.put("groupCount", tree.groups().size());
        out.put("brokenGuids", brokenGuids);
        return out;
    }

    static void verifyCollectedSource(final AnimationDocument document, final Map<String, Object> expected) {
        if (!expected.equals(summarizeCollectedSource(document))) {
            throw new McpDomainSupport.Stale();
        }
    }

    static EditorCollectedAnimationExportOptions parseCollectedOptions(final boolean archiveAsZip, final Object raw) {
        final Map<?, ?> map = raw instanceof Map<?, ?> m ? m : Map.of();
        final EditorCollectedAnimationExportOptions defaults = EditorCollectedAnimationExportOptions.defaults();
        return new EditorCollectedAnimationExportOptions(
                archiveAsZip,
                McpAnimationExportSupport.boolOpt(map, "includeUnusedResources", defaults.includeUnusedResources()),
                McpAnimationExportSupport.boolOpt(map, "failOnMissingResources", defaults.failOnMissingResources()));
    }

    record CollectedPlan(
            String session,
            String format,
            boolean archiveAsZip,
            Set<String> extensions,
            EditorCollectedAnimationExportOptions options,
            EditorOverwritePolicy overwritePolicy,
            Map<String, Object> source,
            String sourceHash,
            Map<String, Object> request,
            long created)
            implements McpAnimationExportSupport.AsyncExportPlan {}
}
