package dev.turboism.plugin.mcp.domain.mesh.texture;

import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.geometry.quality.McpUvAlphaCoverage;
import dev.turboism.plugin.mcp.support.McpDigests;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionMatrix;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpAsyncJobCoordinator;
import dev.turboism.plugin.mcp.transport.McpAsyncJobState;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.ui.*;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One bounded PNG read/registration job, with cancellation only before native transaction admission. */
public final class McpImageRegistrationDomain implements AutoCloseable {
    /** Constant or field for cancel. */
    /** Constant or field for start. */
    public static final String START = "turboism.assets.images.register", CANCEL = "turboism.assets.images.cancel";
    /** Tool name for replacing the texture of an already-bound ArtMesh with an authorized PNG. */
    public static final String REPLACE = "turboism.assets.images.replace";
    /** Tool name for fetching the result of a registered image job. */
    public static final String RESULT = "turboism.assets.images.result";

    /** Constant or field for max jobs. */
    /** Constant or field for max pixels. */
    /** Constant or field for max png bytes. */
    public static final int MAX_PNG_BYTES = 16 * 1024 * 1024, MAX_PIXELS = 16 * 1024 * 1024, MAX_JOBS = 128;

    private final UserFileAccessService files;
    private final McpFileGrantDomain grants;
    private final McpImageBindingDomain bindings;
    private final McpExecutionBridge execution;
    private final McpAsyncJobCoordinator<Job> coordinator;
    private Job active;

    /**
     * Creates a new {@link McpImageRegistrationDomain} instance.
     *
     * @param files files
     * @param grants grants
     * @param bindings bindings
     * @param execution execution
     */
    public McpImageRegistrationDomain(
            UserFileAccessService files,
            McpFileGrantDomain grants,
            McpImageBindingDomain bindings,
            McpExecutionBridge execution) {
        this(
                files,
                grants,
                bindings,
                execution,
                Executors.newSingleThreadExecutor(task -> {
                    var thread = new Thread(task, "turboism-mcp-image-registration");
                    thread.setDaemon(true);
                    return thread;
                }),
                event -> {});
    }

    /**
     * Creates a new {@link McpImageRegistrationDomain} instance.
     *
     * @param files files
     * @param grants grants
     * @param bindings bindings
     * @param execution execution
     * @param worker worker
     */
    public McpImageRegistrationDomain(
            UserFileAccessService files,
            McpFileGrantDomain grants,
            McpImageBindingDomain bindings,
            McpExecutionBridge execution,
            ExecutorService worker) {
        this(files, grants, bindings, execution, worker, event -> {});
    }

    /**
     * Creates a new {@link McpImageRegistrationDomain} instance.
     *
     * @param files files
     * @param grants grants
     * @param bindings bindings
     * @param execution execution
     * @param worker worker
     * @param jobObserver job observer
     */
    public McpImageRegistrationDomain(
            UserFileAccessService files,
            McpFileGrantDomain grants,
            McpImageBindingDomain bindings,
            McpExecutionBridge execution,
            ExecutorService worker,
            Consumer<McpJobEvent> jobObserver) {
        this.files = Objects.requireNonNull(files);
        this.grants = Objects.requireNonNull(grants);
        this.bindings = Objects.requireNonNull(bindings);
        this.execution = Objects.requireNonNull(execution);
        this.coordinator = new McpAsyncJobCoordinator<>(this, worker, jobObserver, this::output);
    }

    McpToolCatalog tools() {
        var versions = ReviewedVersions.since("5.0.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        McpImageRegistrationSchemas.definition(START),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.texture.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "authorized_png_registration",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Session READ grant consumption plus bounded asynchronous PNG validation and owned model authoring transaction. File read is not Undoable; Runtime exact-host registration/Undo/permission checks remain authoritative."))),
                        execution,
                        this::start),
                McpRegisteredTool.typed(
                        McpImageRegistrationSchemas.definition(REPLACE),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.texture.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "authorized_png_replacement",
                                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Session READ grant consumption plus bounded asynchronous PNG validation, single-transaction registerImageAndRebind for bound/parent-deformed ArtMeshes, and post-commit UV alpha coverage report."))),
                        execution,
                        this::startReplace),
                McpRegisteredTool.typed(
                        McpImageRegistrationSchemas.definition(RESULT),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.texture.read",
                                McpVersionMatrix.capability("cubism.editor-model.texture.read"),
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "result",
                                        McpOperationEffect.READ,
                                        true,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        McpVersionMatrix.capability("cubism.editor-model.texture.read"),
                                        "Reads status and summary for an image registration job"))),
                        execution,
                        this::result),
                McpRegisteredTool.typed(
                        McpImageRegistrationSchemas.definition(CANCEL),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact(
                                "cubism.editor-model.texture.write",
                                versions,
                                List.of(McpVersionSupport.OperationSupport.available(
                                        "cancel",
                                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                        false,
                                        McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                        versions,
                                        "Requests cancellation of an image registration job"))),
                        execution,
                        this::cancel)));
    }

    private synchronized Map<String, Object> start(Map<String, Object> args) {
        return startInternal(args, false);
    }

    private synchronized Map<String, Object> startReplace(Map<String, Object> args) {
        if (args.containsKey("textureCoverageThresholds") && args.get("textureCoverageThresholds") != null) {
            try {
                McpUvAlphaCoverage.Thresholds.parse(args.get("textureCoverageThresholds"));
            } catch (RuntimeException invalid) {
                return error("INVALID_ARGUMENT");
            }
        }
        return startInternal(args, true);
    }

    private synchronized Map<String, Object> startInternal(Map<String, Object> args, boolean replace) {
        String session = McpRequestRegistry.currentSessionId();
        if (session.isBlank()) return error("SESSION_REQUIRED");
        if (coordinator.isClosed()) return error("UNAVAILABLE");
        if (args.get("name") instanceof String label
                && (label.isBlank() || label.chars().anyMatch(Character::isISOControl)))
            return error("INVALID_ARGUMENT");
        var key = new McpAsyncJobCoordinator.JobKey(session, (String) args.get("operationId"));
        var fingerprintInput = new LinkedHashMap<>(args);
        fingerprintInput.put("__mode", replace ? "replace" : "register");
        String fingerprint = McpWriteResults.digest(fingerprintInput);
        var previous = coordinator.get(key);
        if (previous != null)
            return previous.fingerprint.equals(fingerprint) ? output(previous) : error("OPERATION_ID_CONFLICT");
        if (active != null) return error("REGISTRATION_BUSY");
        if (coordinator.sessionJobCount(session) >= MAX_JOBS) return error("RESULT_STORE_FULL");
        var job = new Job(key, fingerprint, Map.copyOf(args), replace);
        coordinator.put(key, job);
        active = job;
        try {
            coordinator.execute(() -> begin(job));
        } catch (RejectedExecutionException failure) {
            finish(job, "NOT_APPLIED", "WORKER_UNAVAILABLE", null);
        }
        return output(job);
    }

    private void begin(Job job) {
        try {
            if (stop(job)) return;
            phase(job, "PREFLIGHT");
            var target = ui(
                    job,
                    () -> job.replace ? bindings.prepareReplacement(job.args) : bindings.prepareRegistration(job.args));
            synchronized (this) {
                if (stop(job)) return;
                job.lease =
                        grants.consume(job.key.session(), (String) job.args.get("grantId"), UserFileMode.READ, "png");
                job.phase = "READING";
                try {
                    Objects.requireNonNull(files.readBytesBounded(
                                    job.lease.handle(), ((Number) job.args.get("maxPngBytes")).intValue()))
                            .whenComplete((read, failure) -> receive(job, target, read, failure));
                } catch (RuntimeException failure) {
                    release(job);
                    finish(job, "NOT_APPLIED", "READ_ADMISSION_FAILED", null);
                }
            }
        } catch (RuntimeException failure) {
            finish(job, "NOT_APPLIED", McpImageBindingDomain.registrationError(failure), null);
        }
    }

    private synchronized void receive(
            Job job,
            McpImageBindingDomain.RegistrationTarget target,
            UserFileReadResult<byte[]> read,
            Throwable failure) {
        // Completion, not cancellation/disconnect, owns handle release. Never cancel a native read stage.
        release(job);
        if (stop(job)) return;
        try {
            coordinator.execute(() -> process(job, target, read, failure));
        } catch (RejectedExecutionException stopped) {
            finish(job, "NOT_APPLIED", "WORKER_UNAVAILABLE", null);
        }
    }

    private void process(
            Job job,
            McpImageBindingDomain.RegistrationTarget target,
            UserFileReadResult<byte[]> read,
            Throwable readFailure) {
        try {
            if (stop(job)) return;
            phase(job, "VALIDATING");
            if (readFailure != null || read == null) {
                finish(job, "NOT_APPLIED", "READ_FAILED", null);
                return;
            }
            if (read.error().isPresent()) {
                finish(job, "NOT_APPLIED", read.error().get().code().name(), null);
                return;
            }
            byte[] png = read.value().orElseThrow();
            if (png.length > ((Number) job.args.get("maxPngBytes")).intValue()) {
                finish(job, "NOT_APPLIED", "SDK_BUDGET_VIOLATION", null);
                return;
            }
            if (read.truncated()) {
                finish(job, "NOT_APPLIED", "TRUNCATED_PNG", null);
                return;
            }
            if (png.length < 24) {
                finish(job, "NOT_APPLIED", "INVALID_PNG", null);
                return;
            }
            int width = ByteBuffer.wrap(png, 16, 4).getInt(),
                    height = ByteBuffer.wrap(png, 20, 4).getInt();
            if (width <= 0 || height <= 0 || (long) width * height > ((Number) job.args.get("maxPixels")).longValue()) {
                finish(job, "NOT_APPLIED", "PIXEL_BUDGET_EXCEEDED", null);
                return;
            }
            AuthorizedImageContent content;
            try {
                content = AuthorizedImageContent.ofDimensionsBounded(png, (String) job.args.get("name"), width, height);
            } catch (IllegalArgumentException invalid) {
                finish(job, "NOT_APPLIED", "INVALID_PNG", null);
                return;
            }
            String sha = McpDigests.sha256Hex(content.copyBytes());
            synchronized (this) {
                job.fileEvidence = Map.of(
                        "sha256",
                        sha,
                        "byteLength",
                        png.length,
                        "width",
                        width,
                        "height",
                        height,
                        "fileStability",
                        "UNPROVEN");
            }
            if (job.args.containsKey("expectedSha256") && !sha.equals(job.args.get("expectedSha256"))) {
                finish(job, "NOT_APPLIED", "CONTENT_HASH_MISMATCH", null);
                return;
            }
            if (stop(job)) return;
            phase(job, "HOST_PENDING");
            final Map<String, Object> write;
            if (job.replace) {
                final boolean syncSourceUvs = Boolean.TRUE.equals(job.args.get("syncSourceUvs"));
                final boolean removePreviousInputs = !Boolean.FALSE.equals(job.args.get("removePreviousInputs"));
                final McpUvAlphaCoverage.Thresholds coverageThresholds =
                        McpUvAlphaCoverage.Thresholds.parse(job.args.get("textureCoverageThresholds"));
                write = ui(
                        job,
                        () -> bindings.replacePrepared(
                                target,
                                content,
                                job.key.id(),
                                syncSourceUvs,
                                removePreviousInputs,
                                coverageThresholds,
                                () -> {
                                    synchronized (this) {
                                        if (coordinator.isStopped(job.key, job)) throw new CancellationException();
                                        job.hostAdmitted = true;
                                        job.phase = "HOST_RUNNING";
                                    }
                                }));
            } else {
                write = ui(
                        job,
                        () -> bindings.registerPrepared(target, content, job.key.id(), () -> {
                            synchronized (this) {
                                if (coordinator.isStopped(job.key, job)) throw new CancellationException();
                                job.hostAdmitted = true;
                                job.phase = "HOST_RUNNING";
                            }
                        }));
            }
            finish(job, (String) write.get("outcome"), (String) write.get("code"), write);
        } catch (RuntimeException failure) {
            finish(
                    job,
                    job.hostAdmitted ? "OUTCOME_UNKNOWN" : "NOT_APPLIED",
                    job.hostAdmitted ? "HOST_OUTCOME_UNKNOWN" : McpImageBindingDomain.registrationError(failure),
                    null);
        }
    }

    private <T> T ui(Job job, Supplier<T> action) {
        return McpRequestRegistry.inSession(
                job.key.session(),
                () -> execution.ui(() -> {
                    synchronized (this) {
                        if (coordinator.isStopped(job.key, job)) throw new CancellationException();
                    }
                    return action.get();
                }));
    }

    private synchronized boolean stop(Job job) {
        if (coordinator.isStopped(job.key, job)) {
            finish(job, "CANCELLED", "CANCELLED_BEFORE_HOST", null);
            return true;
        }
        return false;
    }

    private synchronized void phase(Job job, String phase) {
        job.phase = phase;
    }

    private void finish(Job job, String outcome, String code, Map<String, Object> write) {
        final McpJobEvent event;
        synchronized (this) {
            if (job.completedAt != null) return;
            if (!job.hostAdmitted && coordinator.isStopped(job.key, job)) {
                outcome = "CANCELLED";
                code = "CANCELLED_BEFORE_HOST";
            }
            job.outcome = outcome;
            job.code = code;
            job.writeResult = write;
            job.phase = "TERMINAL";
            job.completedAt = Instant.now().toString();
            if (active == job) active = null;
            job.completed.complete(null);
            final boolean ok = Set.of("APPLIED", "NO_CHANGE", "APPLIED_WITH_READBACK_WARNING")
                    .contains(job.outcome);
            event = new McpJobEvent(
                    job.key.session(),
                    job.replace ? "assets.images.replace" : "assets.images.register",
                    job.key.id(),
                    job.outcome,
                    job.code,
                    ok);
        }
        coordinator.emitJobEvent(event);
    }

    private static void release(Job job) {
        if (job.lease != null) {
            job.lease.close();
            job.lease = null;
        }
    }

    private Map<String, Object> result(Map<String, Object> args) {
        return coordinator.result(args);
    }

    private Map<String, Object> cancel(Map<String, Object> args) {
        // A pending read/worker/native call continues holding the sole slot until actual completion.
        return coordinator.cancel(args);
    }

    /**
     * Handles drop session.
     *
     * @param session the session
     */
    public void dropSession(String session) {
        coordinator.dropSession(session);
    }

    @Override
    public void close() {
        coordinator.close();
    }

    private static Map<String, Object> error(String code) {
        return McpWriteResults.envelope(Map.of("ok", false, "error", code));
    }

    private synchronized Map<String, Object> output(Job job) {
        var value = new LinkedHashMap<String, Object>();
        value.put(
                "ok",
                Set.of("RUNNING", "APPLIED", "NO_CHANGE", "APPLIED_WITH_READBACK_WARNING")
                        .contains(job.outcome));
        value.put("operationId", job.key.id());
        value.put("phase", job.phase);
        value.put("outcome", job.outcome);
        value.put("code", job.code);
        value.put("startedAt", job.startedAt);
        value.put("completedAt", job.completedAt);
        value.put("cancelRequested", job.cancelRequested);
        value.put("hostAdmitted", job.hostAdmitted);
        value.put("hostCancellationConfirmed", false);
        value.put("fileEvidence", job.fileEvidence);
        value.put("writeResult", job.writeResult);
        return McpWriteResults.envelope(value);
    }

    private static final class Job implements McpAsyncJobState {
        final McpAsyncJobCoordinator.JobKey key;
        final String fingerprint;
        final Map<String, Object> args;
        final boolean replace;
        final String startedAt = Instant.now().toString();
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        String phase = "QUEUED", outcome = "RUNNING", code = "QUEUED", completedAt;
        boolean cancelRequested, hostAdmitted;
        Map<String, Object> fileEvidence, writeResult;
        McpFileGrantDomain.Lease lease;

        Job(McpAsyncJobCoordinator.JobKey key, String fingerprint, Map<String, Object> args, boolean replace) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.args = args;
            this.replace = replace;
        }

        @Override
        public CompletableFuture<Void> completed() {
            return completed;
        }

        @Override
        public boolean isCompleted() {
            return completedAt != null;
        }

        @Override
        public boolean isCancelRequested() {
            return cancelRequested;
        }

        @Override
        public void requestCancel() {
            cancelRequested = true;
        }
    }
}
