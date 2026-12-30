package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.domain.animation.McpAnimationExportDomain.Key;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationResourceEntry;
import dev.turboism.sdk.cubism.model.AnimationResourceTree;
import dev.turboism.sdk.ui.UserFileMode;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;

/**
 * Handles async dialog-free collected animation export jobs (directory bundle / ZIP) for
 * {@link McpAnimationExportDomain}.
 */
final class McpAnimationCollectedExportHandler {

    private final McpAnimationExportDomain domain;
    private final Map<String, CollectedPlan> collectedPlans = new LinkedHashMap<>();
    private final Map<Key, CollectedJob> collectedJobs = new HashMap<>();
    private CollectedJob activeCollected;

    McpAnimationCollectedExportHandler(final McpAnimationExportDomain domain) {
        this.domain = domain;
    }

    Map<String, Object> plan(final Map<String, Object> args) {
        try {
            final String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) {
                return McpAnimationExportDomain.error("SESSION_REQUIRED");
            }
            final String operationId = McpDomainSupport.text(args.get("operationId"), 128);
            final String grantId = McpDomainSupport.text(args.get("grantId"), 128);
            final String overwritePolicyName = McpDomainSupport.text(args.get("overwritePolicy"), 64);
            final EditorOverwritePolicy overwritePolicy = EditorOverwritePolicy.valueOf(overwritePolicyName);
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
            final String sourceHash = McpWriteResults.digest(source);
            final String snapshotId = UUID.randomUUID().toString();
            final Map<String, Object> request = Map.of(
                    "operationId",
                    operationId,
                    "snapshotId",
                    snapshotId,
                    "grantId",
                    grantId,
                    "overwritePolicy",
                    overwritePolicy.name());
            final CollectedPlan plan = new CollectedPlan(
                    session,
                    format,
                    archiveAsZip,
                    archiveAsZip
                            ? McpAnimationExportDomain.COLLECTED_ZIP_EXTENSIONS
                            : McpAnimationExportDomain.COLLECTED_DIRECTORY_EXTENSIONS,
                    options,
                    overwritePolicy,
                    source,
                    sourceHash,
                    request,
                    domain.clock().getAsLong());
            synchronized (domain) {
                if (domain.isClosed()) {
                    return McpAnimationExportDomain.error("UNAVAILABLE");
                }
                domain.prune();
                while (collectedPlans.size() >= 16) {
                    collectedPlans.remove(collectedPlans.keySet().iterator().next());
                }
                collectedPlans.put(snapshotId, plan);
            }
            return McpWriteResults.envelope(Map.of(
                    "ok",
                    true,
                    "snapshotId",
                    snapshotId,
                    "format",
                    format,
                    "source",
                    source,
                    "sourceHash",
                    sourceHash,
                    "executeRequest",
                    request,
                    "writeAdmission",
                    "NOT_CHECKED"));
        } catch (RuntimeException failure) {
            return McpAnimationExportDomain.error(McpAnimationExportDomain.code(failure));
        }
    }

    Map<String, Object> start(final Map<String, Object> args) {
        synchronized (domain) {
            if (domain.isClosed() || domain.commands() == null) {
                return McpAnimationExportDomain.error("UNAVAILABLE");
            }
            final String session = McpRequestRegistry.currentSessionId();
            if (session.isBlank()) {
                return McpAnimationExportDomain.error("SESSION_REQUIRED");
            }
            final Key key = new Key(session, (String) args.get("operationId"));
            final String fingerprint = McpWriteResults.digest(args);
            final CollectedJob prior = collectedJobs.get(key);
            if (prior != null) {
                return fingerprint.equals(prior.fingerprint)
                        ? output(prior)
                        : McpAnimationExportDomain.error("OPERATION_ID_CONFLICT");
            }
            if (activeCollected != null) {
                return McpAnimationExportDomain.error("EXPORT_BUSY");
            }
            if (McpWriteResults.sessionEntryCount(collectedJobs, Key::session, session) >= 128) {
                return McpAnimationExportDomain.error("RESULT_STORE_FULL");
            }
            final CollectedJob job = new CollectedJob(key, fingerprint, Map.copyOf(args));
            collectedJobs.put(key, job);
            activeCollected = job;
            try {
                domain.worker().execute(() -> perform(job));
            } catch (RejectedExecutionException unavailable) {
                finish(job, "NOT_WRITTEN", "WORKER_UNAVAILABLE", null);
            }
            return output(job);
        }
    }

    private void perform(final CollectedJob job) {
        try {
            final record PreparedCollectedExport(CollectedPlan plan, EditorFileCommandRequest fileRequest) {}
            final PreparedCollectedExport prepared = McpRequestRegistry.inSession(
                    job.key.session(),
                    () -> domain.execution().ui(() -> {
                        check(job);
                        final CollectedPlan plan = getPlan(job);
                        final AnimationDocument document = domain.requireAnimationDocument();
                        verifyCollectedSource(document, plan.source);
                        if (!domain.commands().isAvailable()) {
                            finish(job, "NOT_WRITTEN", "UNAVAILABLE", null);
                            return null;
                        }
                        final boolean requireBundle = !plan.archiveAsZip;
                        synchronized (domain) {
                            check(job);
                            job.exportAdmitted = true;
                            job.sourceVerified = true;
                            job.resourceSummary = plan.source;
                            job.phase = "WRITE_PENDING";
                            job.lease = domain.grants()
                                    .consume(
                                            job.key.session(),
                                            (String) job.request.get("grantId"),
                                            UserFileMode.WRITE,
                                            plan.extensions,
                                            requireBundle);
                            check(job);
                            job.phase = "WRITING";
                            job.writeAdmitted = true;
                        }
                        final EditorFileCommandRequest fileRequest = new EditorFileCommandRequest(
                                EditorFileCommand.EXPORT_COLLECTED_ANIMATION,
                                job.lease.handle(),
                                plan.overwritePolicy,
                                java.util.Optional.of(plan.options));
                        return new PreparedCollectedExport(plan, fileRequest);
                    }));
            if (prepared == null) {
                return;
            }
            // Invoke commands.execute off the UI thread so file copying/ZIP packaging does not block the Swing EDT.
            final EditorCommandResult result = domain.commands().execute(prepared.fileRequest());
            if (result == null
                    || !EditorFileCommand.EXPORT_COLLECTED_ANIMATION.id().equals(result.commandId())) {
                finish(job, "OUTCOME_UNKNOWN", "RESULT_COMMAND_MISMATCH", null);
            } else if (result.executed()) {
                job.fileWriteConfirmed = true;
                finish(
                        job,
                        "WRITTEN",
                        "COLLECTED_ANIMATION_EXPORT_REPORTED",
                        result.status().name());
            } else if (result.status() == EditorCommandResult.Status.FAILED) {
                finish(job, "OUTCOME_UNKNOWN", "NATIVE_FAILED", result.status().name());
            } else {
                finish(
                        job,
                        "NOT_WRITTEN",
                        result.status().name(),
                        result.status().name());
            }
        } catch (CancellationException failure) {
            finish(job, "CANCELLED", "CANCELLED_BEFORE_WRITE", null);
        } catch (RuntimeException failure) {
            finish(
                    job,
                    job.writeAdmitted ? "OUTCOME_UNKNOWN" : "NOT_WRITTEN",
                    job.writeAdmitted ? "FILE_OUTCOME_UNKNOWN" : McpAnimationExportDomain.code(failure),
                    null);
        }
    }

    private CollectedPlan getPlan(final CollectedJob job) {
        synchronized (domain) {
            check(job);
            domain.prune();
            final CollectedPlan plan = collectedPlans.get(job.request.get("snapshotId"));
            if (plan == null || !plan.session.equals(job.key.session())) {
                throw new NoSuchElementException();
            }
            if (!plan.request.equals(job.request)) {
                throw new IllegalArgumentException();
            }
            return plan;
        }
    }

    private void check(final CollectedJob job) {
        synchronized (domain) {
            if (domain.isClosed() || job.cancelRequested || collectedJobs.get(job.key) != job) {
                throw new CancellationException();
            }
        }
    }

    private void finish(final CollectedJob job, final String outcome, final String code, final String nativeStatus) {
        final McpJobEvent event;
        synchronized (domain) {
            if (job.completedAt != null) {
                return;
            }
            job.outcome = outcome;
            job.code = code;
            job.nativeStatus = nativeStatus;
            job.phase = "TERMINAL";
            job.completedAt = Instant.now().toString();
            job.request = null;
            if (job.lease != null) {
                job.lease.close();
                job.lease = null;
            }
            if (activeCollected == job) {
                activeCollected = null;
            }
            job.completed.complete(null);
            event = new McpJobEvent(
                    job.key.session(),
                    "export.collected",
                    job.key.id(),
                    job.outcome,
                    job.code,
                    "WRITTEN".equals(job.outcome));
        }
        domain.emitJobEvent(event);
    }

    Map<String, Object> result(final Map<String, Object> args) {
        final int awaitTimeoutMs;
        try {
            awaitTimeoutMs = McpJobAwait.parseTimeoutMs(args);
        } catch (IllegalArgumentException invalid) {
            return McpAnimationExportDomain.error("INVALID_ARGUMENT");
        }
        final Key key = new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId"));
        final CollectedJob job;
        synchronized (domain) {
            if (domain.isClosed()) {
                return McpAnimationExportDomain.error("UNAVAILABLE");
            }
            job = collectedJobs.get(key);
            if (job == null) {
                return McpAnimationExportDomain.error("NOT_FOUND");
            }
            if (awaitTimeoutMs <= 0 || job.completed.isDone()) {
                return output(job);
            }
        }
        McpJobAwait.await(job.completed, awaitTimeoutMs);
        synchronized (domain) {
            if (domain.isClosed()) {
                return McpAnimationExportDomain.error("UNAVAILABLE");
            }
            final CollectedJob current = collectedJobs.get(key);
            return current == null ? McpAnimationExportDomain.error("NOT_FOUND") : output(current);
        }
    }

    Map<String, Object> cancel(final Map<String, Object> args) {
        synchronized (domain) {
            if (domain.isClosed()) {
                return McpAnimationExportDomain.error("UNAVAILABLE");
            }
            final CollectedJob job =
                    collectedJobs.get(new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId")));
            if (job == null) {
                return McpAnimationExportDomain.error("NOT_FOUND");
            }
            if (job.completedAt == null) {
                job.cancelRequested = true;
            }
            return output(job);
        }
    }

    void pruneBefore(final long now, final long ttlNanos) {
        collectedPlans.values().removeIf(plan -> now - plan.created >= ttlNanos);
    }

    void dropSession(final String session) {
        collectedPlans.values().removeIf(plan -> plan.session.equals(session));
        collectedJobs.entrySet().removeIf(entry -> {
            if (!entry.getKey().session().equals(session)) {
                return false;
            }
            entry.getValue().cancelRequested = true;
            entry.getValue().completed.complete(null);
            return true;
        });
    }

    void closeAll() {
        collectedPlans.clear();
        collectedJobs.values().forEach(job -> {
            job.cancelRequested = true;
            job.completed.complete(null);
        });
    }

    private Map<String, Object> output(final CollectedJob job) {
        synchronized (domain) {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", Set.of("RUNNING", "WRITTEN").contains(job.outcome));
            out.put("operationId", job.key.id());
            out.put("phase", job.phase);
            out.put("outcome", job.outcome);
            out.put("code", job.code);
            out.put("nativeStatus", job.nativeStatus);
            out.put("startedAt", job.startedAt);
            out.put("completedAt", job.completedAt);
            out.put("exportAdmitted", job.exportAdmitted);
            out.put("writeAdmitted", job.writeAdmitted);
            out.put("cancelRequested", job.cancelRequested);
            out.put("sourceStateVerified", job.sourceVerified);
            out.put("fileWriteConfirmed", job.fileWriteConfirmed);
            out.put("resourceSummary", job.resourceSummary);
            return McpWriteResults.envelope(out);
        }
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
            long created) {}

    static final class CollectedJob {
        final Key key;
        final String fingerprint;
        final String startedAt = Instant.now().toString();
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        Map<String, Object> request;
        Map<String, Object> resourceSummary;
        String phase = "QUEUED";
        String outcome = "RUNNING";
        String code = "QUEUED";
        String nativeStatus;
        String completedAt;
        boolean exportAdmitted;
        boolean writeAdmitted;
        boolean cancelRequested;
        boolean sourceVerified;
        boolean fileWriteConfirmed;
        McpFileGrantDomain.Lease lease;

        CollectedJob(final Key key, final String fingerprint, final Map<String, Object> request) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.request = request;
        }
    }
}
