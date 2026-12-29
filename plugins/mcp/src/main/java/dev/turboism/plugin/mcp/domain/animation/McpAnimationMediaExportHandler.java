package dev.turboism.plugin.mcp.domain.animation;

import dev.turboism.plugin.mcp.domain.animation.McpAnimationExportDomain.Key;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.ui.UserFileMode;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;

/**
 * Handles async native media export jobs (video, animated GIF, PNG sequence) for
 * {@link McpAnimationExportDomain}.
 */
final class McpAnimationMediaExportHandler {

    private final McpAnimationExportDomain domain;
    private final Map<String, MediaPlan> mediaPlans = new LinkedHashMap<>();
    private final Map<Key, MediaJob> mediaJobs = new HashMap<>();
    private MediaJob activeMedia;

    McpAnimationMediaExportHandler(final McpAnimationExportDomain domain) {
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
            final String mediaKind = McpDomainSupport.text(args.get("mediaKind"), 32);
            final EditorFileCommand command = McpAnimationExportSupport.mediaCommandFor(mediaKind);
            final Set<String> extensions = McpAnimationExportSupport.mediaExtensionsFor(mediaKind);
            final String sceneGuid =
                    args.get("sceneGuid") == null ? null : McpDomainSupport.text(args.get("sceneGuid"), 256);
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene = McpAnimationExportSupport.resolveScene(document, sceneGuid);
            final McpAnimationExportSupport.ParsedMediaOptions parsedOptions =
                    McpAnimationExportSupport.parseMediaOptions(mediaKind, args.get("options"), scene);
            if (parsedOptions.errorResponse() != null) {
                return parsedOptions.errorResponse();
            }
            final EditorFileCommandOptions options = parsedOptions.options();
            final Map<String, Object> source = McpAnimationExportSupport.summarizeSource(document, scene);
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
            final MediaPlan plan = new MediaPlan(
                    session,
                    scene.guid(),
                    mediaKind,
                    command,
                    extensions,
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
                while (mediaPlans.size() >= 16) {
                    mediaPlans.remove(mediaPlans.keySet().iterator().next());
                }
                mediaPlans.put(snapshotId, plan);
            }
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("snapshotId", snapshotId);
            out.put("mediaKind", mediaKind);
            out.put("source", source);
            out.put("sourceHash", sourceHash);
            out.put("executeRequest", request);
            out.put("writeAdmission", "NOT_CHECKED");
            if (parsedOptions.exactLoopInfo() != null) {
                out.put("exactLoop", parsedOptions.exactLoopInfo());
            }
            return McpWriteResults.envelope(out);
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
            final MediaJob prior = mediaJobs.get(key);
            if (prior != null) {
                return fingerprint.equals(prior.fingerprint)
                        ? output(prior)
                        : McpAnimationExportDomain.error("OPERATION_ID_CONFLICT");
            }
            if (activeMedia != null) {
                return McpAnimationExportDomain.error("EXPORT_BUSY");
            }
            if (McpWriteResults.sessionEntryCount(mediaJobs, Key::session, session) >= 128) {
                return McpAnimationExportDomain.error("RESULT_STORE_FULL");
            }
            final MediaJob job = new MediaJob(key, fingerprint, Map.copyOf(args));
            mediaJobs.put(key, job);
            activeMedia = job;
            try {
                domain.worker().execute(() -> perform(job));
            } catch (RejectedExecutionException unavailable) {
                finish(job, "NOT_WRITTEN", "WORKER_UNAVAILABLE", null);
            }
            return output(job);
        }
    }

    private void perform(final MediaJob job) {
        try {
            final record PreparedMediaExport(MediaPlan plan, EditorFileCommandRequest fileRequest) {}
            final PreparedMediaExport prepared = McpRequestRegistry.inSession(
                    job.key.session(),
                    () -> domain.execution().ui(() -> {
                        check(job);
                        final MediaPlan plan = getPlan(job);
                        final AnimationDocument document = domain.requireAnimationDocument();
                        final AnimationScene scene = McpAnimationExportSupport.resolveScene(document, plan.sceneGuid);
                        McpAnimationExportSupport.verifySource(document, scene, plan.source);
                        if (!domain.commands().isAvailable()) {
                            finish(job, "NOT_WRITTEN", "UNAVAILABLE", null);
                            return null;
                        }
                        final boolean requireBundle = plan.command == EditorFileCommand.EXPORT_PNG_SEQUENCE;
                        synchronized (domain) {
                            check(job);
                            job.exportAdmitted = true;
                            job.sourceVerified = true;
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
                                plan.command,
                                job.lease.handle(),
                                plan.overwritePolicy,
                                java.util.Optional.of(plan.options));
                        return new PreparedMediaExport(plan, fileRequest);
                    }));
            if (prepared == null) {
                return;
            }
            // Invoke commands.execute off the UI thread so video encoding does not block the Swing EDT.
            final EditorCommandResult result = domain.commands().execute(prepared.fileRequest());
            if (result == null || !prepared.plan().command.id().equals(result.commandId())) {
                finish(job, "OUTCOME_UNKNOWN", "RESULT_COMMAND_MISMATCH", null);
            } else if (result.executed()) {
                job.fileWriteConfirmed = true;
                finish(
                        job,
                        "WRITTEN",
                        "NATIVE_MEDIA_EXPORT_REPORTED",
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

    private MediaPlan getPlan(final MediaJob job) {
        synchronized (domain) {
            check(job);
            domain.prune();
            final MediaPlan plan = mediaPlans.get(job.request.get("snapshotId"));
            if (plan == null || !plan.session.equals(job.key.session())) {
                throw new NoSuchElementException();
            }
            if (!plan.request.equals(job.request)) {
                throw new IllegalArgumentException();
            }
            return plan;
        }
    }

    private void check(final MediaJob job) {
        synchronized (domain) {
            if (domain.isClosed() || job.cancelRequested || mediaJobs.get(job.key) != job) {
                throw new CancellationException();
            }
        }
    }

    private void finish(final MediaJob job, final String outcome, final String code, final String nativeStatus) {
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
            if (activeMedia == job) {
                activeMedia = null;
            }
            job.completed.complete(null);
            event = new McpJobEvent(
                    job.key.session(),
                    "export.media",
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
        final MediaJob job;
        synchronized (domain) {
            if (domain.isClosed()) {
                return McpAnimationExportDomain.error("UNAVAILABLE");
            }
            job = mediaJobs.get(key);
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
            final MediaJob current = mediaJobs.get(key);
            return current == null ? McpAnimationExportDomain.error("NOT_FOUND") : output(current);
        }
    }

    Map<String, Object> cancel(final Map<String, Object> args) {
        synchronized (domain) {
            if (domain.isClosed()) {
                return McpAnimationExportDomain.error("UNAVAILABLE");
            }
            final MediaJob job =
                    mediaJobs.get(new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId")));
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
        mediaPlans.values().removeIf(plan -> now - plan.created >= ttlNanos);
    }

    void dropSession(final String session) {
        mediaPlans.values().removeIf(plan -> plan.session.equals(session));
        mediaJobs.entrySet().removeIf(entry -> {
            if (!entry.getKey().session().equals(session)) {
                return false;
            }
            entry.getValue().cancelRequested = true;
            entry.getValue().completed.complete(null);
            return true;
        });
    }

    void closeAll() {
        mediaPlans.clear();
        mediaJobs.values().forEach(job -> {
            job.cancelRequested = true;
            job.completed.complete(null);
        });
    }

    private Map<String, Object> output(final MediaJob job) {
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
            return McpWriteResults.envelope(out);
        }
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
            long created) {}

    static final class MediaJob {
        final Key key;
        final String fingerprint;
        final String startedAt = Instant.now().toString();
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        Map<String, Object> request;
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

        MediaJob(final Key key, final String fingerprint, final Map<String, Object> request) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.request = request;
        }
    }
}
