package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpSchemas.array;
import static dev.turboism.plugin.mcp.support.McpSchemas.constant;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.enumSchema;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpSchemas.object;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpExpectedState;
import dev.turboism.plugin.mcp.support.McpJsonSupport;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.ReviewedVersions;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.plugin.psd.PsdLayerRelationDiff;
import dev.turboism.plugin.psd.UvAlphaCoverageEvaluator;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdExportResult;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.cubism.psd.PsdReplaceResult;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Session-scoped async PSD round-trip MCP domain wrapping
 * {@link ModelTextures#exportRawImagePsd(RawImageId)} and
 * {@link ModelTextures#replaceRawImagePsd(RawImageId, PsdEditFile, PsdFileRevision)}.
 *
 * <p>No raw filesystem paths are ever accepted or returned. Exported PSD edit
 * files are tracked behind opaque, session-bound {@code handleId} and
 * {@code revisionId} tokens and released via {@link PsdEditFile#stop()} when
 * released explicitly, when the owning session closes or idles out, or when
 * the MCP server shuts down.
 */
public final class McpPsdRoundTripDomain implements AutoCloseable {

    /** Cross-package constant or field for export. */
    public static final String EXPORT = "turboism.textures.psd.export";
    /** Cross-package constant or field for status. */
    public static final String STATUS = "turboism.textures.psd.status";
    /** Cross-package constant or field for replace. */
    public static final String REPLACE = "turboism.textures.psd.replace";
    /** Cross-package constant or field for release. */
    public static final String RELEASE = "turboism.textures.psd.release";

    private static final List<String> SUPPORTED_VERSIONS =
            ReviewedVersions.since("5.0.00").stream().sorted().toList();
    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_HANDLES_PER_SESSION = 32;
    private static final int MAX_JOBS_PER_SESSION = 64;
    private static final int MAX_REVISIONS_PER_HANDLE = 64;

    private final CubismFacade cubism;
    private final McpExecutionBridge execution;
    private final Consumer<McpJobEvent> jobObserver;
    private final Object lock = new Object();
    private final Map<String, HandleRecord> handles = new LinkedHashMap<>();
    private final Map<String, JobRecord> jobs = new LinkedHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates a new {@code McpPsdRoundTripDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     */
    public McpPsdRoundTripDomain(final CubismFacade cubism, final McpExecutionBridge execution) {
        this(cubism, execution, event -> {});
    }

    /**
     * Creates a new {@code McpPsdRoundTripDomain} instance.
     *
     * @param cubism the cubism
     * @param execution the execution
     * @param jobObserver the job observer
     */
    public McpPsdRoundTripDomain(
            final CubismFacade cubism, final McpExecutionBridge execution, final Consumer<McpJobEvent> jobObserver) {
        this.cubism = Objects.requireNonNull(cubism, "cubism");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.jobObserver = Objects.requireNonNull(jobObserver, "jobObserver");
    }

    /**
     * Handles tools.
     *
     * @return the result
     */
    public McpToolCatalog tools() {
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        exportDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        exportVersionSupport(),
                        execution,
                        this::exportPsd),
                McpRegisteredTool.typed(
                        statusDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.DIRECT,
                        true,
                        McpVersionSupport.exact("cubism.editor-model.texture.psd", SUPPORTED_VERSIONS),
                        execution,
                        this::status),
                McpRegisteredTool.typed(
                        replaceDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.DIRECT,
                        false,
                        replaceVersionSupport(),
                        execution,
                        this::replacePsd),
                McpRegisteredTool.typed(
                        releaseDefinition(),
                        McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                        McpExecutionAffinity.DIRECT,
                        false,
                        McpVersionSupport.exact("cubism.editor-model.texture.psd", SUPPORTED_VERSIONS),
                        execution,
                        this::releaseHandle)));
    }

    /**
     * Handles drop session.
     *
     * @param sessionId the session id
     */
    public void dropSession(final String sessionId) {
        if (sessionId == null) return;
        final List<HandleRecord> toRelease = new ArrayList<>();
        synchronized (lock) {
            handles.values().removeIf(record -> {
                if (sessionId.equals(record.sessionId)) {
                    record.active = false;
                    toRelease.add(record);
                    return true;
                }
                return false;
            });
            jobs.values().removeIf(job -> {
                if (sessionId.equals(job.sessionId)) {
                    job.completed.complete(null);
                    return true;
                }
                return false;
            });
        }
        toRelease.forEach(McpPsdRoundTripDomain::stopQuietly);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        final List<HandleRecord> toRelease;
        synchronized (lock) {
            toRelease = new ArrayList<>(handles.values());
            toRelease.forEach(record -> record.active = false);
            handles.clear();
            jobs.values().forEach(job -> job.completed.complete(null));
            jobs.clear();
        }
        toRelease.forEach(McpPsdRoundTripDomain::stopQuietly);
    }

    // ---- handlers -----------------------------------------------------------

    private Map<String, Object> exportPsd(final Map<String, Object> arguments) {
        try {
            if (closed.get()) {
                return failureEnvelope("SERVER_CLOSED", "PSD round-trip domain is closed");
            }
            only(arguments, "expectedState", "rawImageId");
            final Object rawExpectedState = arguments.get("expectedState");
            McpExpectedState.parseRequired(rawExpectedState);
            final String rawImageId = requireId(arguments, "rawImageId");
            final String sessionId = currentSession();

            synchronized (lock) {
                if (sessionHandleCount(sessionId) >= MAX_HANDLES_PER_SESSION) {
                    return failureEnvelope(
                            "HANDLE_LIMIT_EXCEEDED",
                            "Session has reached the maximum of " + MAX_HANDLES_PER_SESSION + " active PSD handles");
                }
                pruneSessionJobsLocked(sessionId);
            }

            final CompletionStage<PsdExportResult> stage = execution.ui(() -> {
                final ModelTextures textures = verifiedTexturesOnUi(rawExpectedState, rawImageId);
                return textures.exportRawImagePsd(new RawImageId(rawImageId));
            });

            final String jobId = UUID.randomUUID().toString();
            final JobRecord job = new JobRecord(jobId, sessionId, "export", rawImageId);
            synchronized (lock) {
                jobs.put(jobId, job);
            }

            stage.whenComplete((result, error) -> completeExport(job, result, error));

            return successEnvelope(job.snapshotForExportStart());
        } catch (PsdDomainException rejected) {
            return failureEnvelope(rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            return failureEnvelope(classifyFailure(failure), safeMessage(failure));
        }
    }

    private Map<String, Object> status(final Map<String, Object> arguments) {
        try {
            only(arguments, "jobId", "handleId", McpJobAwait.PARAM);
            final boolean hasJob = arguments.containsKey("jobId") && arguments.get("jobId") != null;
            final boolean hasHandle = arguments.containsKey("handleId") && arguments.get("handleId") != null;
            if (hasJob == hasHandle) {
                return failureEnvelope("INVALID_ARGUMENT", "Specify exactly one of jobId or handleId");
            }
            final int awaitTimeoutMs = McpJobAwait.parseTimeoutMs(arguments);
            final String sessionId = currentSession();
            if (hasJob) {
                final String jobId = requireId(arguments, "jobId");
                final JobRecord job;
                synchronized (lock) {
                    job = jobs.get(jobId);
                }
                if (job == null || !sessionId.equals(job.sessionId)) {
                    return failureEnvelope("UNKNOWN_JOB", "No PSD job with id '" + jobId + "' in this session");
                }
                if (awaitTimeoutMs > 0 && !job.completed.isDone()) {
                    McpJobAwait.await(job.completed, awaitTimeoutMs);
                }
                return successEnvelope(job.snapshotForStatus(this));
            }
            final String handleId = requireId(arguments, "handleId");
            final HandleRecord handle;
            synchronized (lock) {
                handle = handles.get(handleId);
            }
            if (handle == null || !sessionId.equals(handle.sessionId)) {
                return failureEnvelope("UNKNOWN_HANDLE", "No PSD handle with id '" + handleId + "' in this session");
            }
            return successEnvelope(handle.snapshotForStatus());
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (PsdDomainException rejected) {
            return failureEnvelope(rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            return failureEnvelope(classifyFailure(failure), safeMessage(failure));
        }
    }

    private Map<String, Object> replacePsd(final Map<String, Object> arguments) {
        try {
            if (closed.get()) {
                return failureEnvelope("SERVER_CLOSED", "PSD round-trip domain is closed");
            }
            only(arguments, "expectedState", "rawImageId", "handleId", "revisionId");
            final Object rawExpectedState = arguments.get("expectedState");
            McpExpectedState.parseRequired(rawExpectedState);
            final String rawImageId = requireId(arguments, "rawImageId");
            final String handleId = requireId(arguments, "handleId");
            final String revisionId = requireId(arguments, "revisionId");
            final String sessionId = currentSession();

            final PsdEditFile editFile;
            final PsdFileRevision revision;
            synchronized (lock) {
                final HandleRecord handle = handles.get(handleId);
                if (handle == null || !sessionId.equals(handle.sessionId) || !handle.active) {
                    return failureEnvelope(
                            "UNKNOWN_HANDLE", "No active PSD handle with id '" + handleId + "' in this session");
                }
                final RevisionEntry entry = handle.revisions.get(revisionId);
                if (entry == null) {
                    return failureEnvelope(
                            "UNKNOWN_REVISION",
                            "No PSD revision with id '" + revisionId + "' on handle '" + handleId + "'");
                }
                editFile = handle.file;
                revision = entry.revision;
                pruneSessionJobsLocked(sessionId);
            }

            final ReplaceDispatch dispatch = execution.ui(() -> {
                final ModelTextures textures = verifiedTexturesOnUi(rawExpectedState, rawImageId);
                final Optional<TextureRelationsSnapshot> beforeRelations = safeRelations(textures);
                final CompletionStage<PsdReplaceResult> stage =
                        textures.replaceRawImagePsd(new RawImageId(rawImageId), editFile, revision);
                return new ReplaceDispatch(stage, beforeRelations);
            });

            final String jobId = UUID.randomUUID().toString();
            final JobRecord job = new JobRecord(jobId, sessionId, "replace", rawImageId);
            job.handleId = handleId;
            job.revisionId = revisionId;
            synchronized (lock) {
                jobs.put(jobId, job);
            }

            dispatch.stage()
                    .whenComplete((result, error) -> completeReplace(job, dispatch.beforeRelations(), result, error));

            return successEnvelope(job.snapshotForReplaceStart());
        } catch (PsdDomainException rejected) {
            return failureEnvelope(rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            return failureEnvelope(classifyFailure(failure), safeMessage(failure));
        }
    }

    private Map<String, Object> releaseHandle(final Map<String, Object> arguments) {
        try {
            only(arguments, "handleId");
            final String handleId = requireId(arguments, "handleId");
            final String sessionId = currentSession();
            final HandleRecord removed;
            synchronized (lock) {
                final HandleRecord existing = handles.get(handleId);
                if (existing == null || !sessionId.equals(existing.sessionId)) {
                    return failureEnvelope(
                            "UNKNOWN_HANDLE", "No PSD handle with id '" + handleId + "' in this session");
                }
                removed = handles.remove(handleId);
                if (removed != null) {
                    removed.active = false;
                }
            }
            if (removed != null) {
                stopQuietly(removed);
            }
            return successEnvelope(linked(
                    entry("ok", true),
                    entry("operation", "release"),
                    entry("handleId", handleId),
                    entry("released", true)));
        } catch (PsdDomainException rejected) {
            return failureEnvelope(rejected.code, rejected.getMessage());
        } catch (RuntimeException failure) {
            return failureEnvelope(classifyFailure(failure), safeMessage(failure));
        }
    }

    // ---- async completion ---------------------------------------------------

    private void completeExport(final JobRecord job, final PsdExportResult result, final Throwable error) {
        if (error != null || result == null) {
            synchronized (lock) {
                job.status = "FAILED";
                job.diagnostic = "PSD export failed";
                job.completed.complete(null);
            }
            emitJobEvent(new McpJobEvent(job.sessionId, "textures.psd.export", job.jobId, "FAILED", "FAILED", false));
            return;
        }
        final PsdExportResult.Status status = result.status();
        if (status == PsdExportResult.Status.EXPORTED
                && result.file().isPresent()
                && result.initialRevision().isPresent()) {
            final PsdEditFile file = result.file().orElseThrow();
            final PsdFileRevision initial = result.initialRevision().orElseThrow();
            final String handleId = UUID.randomUUID().toString();
            final String revisionId = UUID.randomUUID().toString();
            final HandleRecord handle = new HandleRecord(handleId, job.sessionId, job.rawImageId, file);
            handle.recordRevision(revisionId, initial);

            boolean accept;
            synchronized (lock) {
                accept = !closed.get() && jobs.containsKey(job.jobId);
                if (accept) {
                    handles.put(handleId, handle);
                    job.status = status.name();
                    job.handleId = handleId;
                    job.revisionId = revisionId;
                    job.diagnostic = sanitizeDiagnostic(result.diagnostic());
                }
                job.completed.complete(null);
            }
            if (!accept) {
                stopFileQuietly(file);
                return;
            }
            try {
                final Registration reg = file.observeSaves(rev -> {
                    if (rev == null) return;
                    synchronized (lock) {
                        if (!handle.active) return;
                        handle.recordRevision(UUID.randomUUID().toString(), rev);
                    }
                });
                synchronized (lock) {
                    if (!handle.active) {
                        closeQuietly(reg);
                    } else {
                        handle.saveRegistration = reg;
                    }
                }
            } catch (RuntimeException ignored) {
                // Save observation is best-effort if the provider does not support watching.
            }
            emitJobEvent(new McpJobEvent(job.sessionId, "textures.psd.export", job.jobId, status.name(), "", true));
            return;
        }
        final String terminalStatus = status.name();
        synchronized (lock) {
            job.status = terminalStatus;
            job.diagnostic = sanitizeDiagnostic(result.diagnostic());
            job.completed.complete(null);
        }
        emitJobEvent(new McpJobEvent(
                job.sessionId, "textures.psd.export", job.jobId, terminalStatus, terminalStatus, false));
    }

    private void completeReplace(
            final JobRecord job,
            final Optional<TextureRelationsSnapshot> beforeRelations,
            final PsdReplaceResult result,
            final Throwable error) {
        if (error != null || result == null) {
            synchronized (lock) {
                job.status = "FAILED";
                job.diagnostic = "PSD replace failed";
                job.completed.complete(null);
            }
            emitJobEvent(new McpJobEvent(job.sessionId, "textures.psd.replace", job.jobId, "FAILED", "FAILED", false));
            return;
        }
        final PsdReplaceResult.Status status = result.status();
        final String terminalStatus = status.name();
        final boolean ok = status == PsdReplaceResult.Status.APPLIED;
        Map<String, Object> computedLayerDiff = null;
        Map<String, Object> computedCoverageSummary = null;
        if (ok) {
            final RawImageId beforeRaw = result.before() != null ? result.before() : new RawImageId(job.rawImageId);
            final RawImageId afterRaw = result.after().orElse(beforeRaw);
            final Optional<TextureRelationsSnapshot> afterRelations = resolveAfterRelations(result);
            final PsdLayerRelationDiff.Result diff =
                    PsdLayerRelationDiff.diff(beforeRelations, afterRelations, beforeRaw, afterRaw);
            if (diff.beforeAvailable() || diff.afterAvailable()) {
                computedLayerDiff = diff.toMap();
            }
            if (!diff.affectedArtMeshIds().isEmpty()) {
                computedCoverageSummary = analyzeAffectedMeshesCoverage(diff.affectedArtMeshIds());
            }
        }
        synchronized (lock) {
            job.status = terminalStatus;
            job.beforeRawImageId = result.before() != null ? result.before().value() : job.rawImageId;
            job.afterRawImageId = result.after().map(RawImageId::value).orElse(null);
            if (result.consumedRevision().isPresent()) {
                final HandleRecord handle = job.handleId != null ? handles.get(job.handleId) : null;
                job.consumedRevisionId = handle != null
                        ? handle.findRevisionId(result.consumedRevision().orElseThrow())
                        : job.revisionId;
            }
            job.layerDiff = computedLayerDiff;
            job.meshCoverageSummary = computedCoverageSummary;
            job.diagnostic = sanitizeDiagnostic(result.diagnostic());
            job.completed.complete(null);
        }
        emitJobEvent(new McpJobEvent(
                job.sessionId, "textures.psd.replace", job.jobId, terminalStatus, ok ? "" : terminalStatus, ok));
    }

    private Optional<TextureRelationsSnapshot> resolveAfterRelations(final PsdReplaceResult result) {
        final Optional<TextureRelationsSnapshot> direct =
                result.relations().filter(TextureRelationsSnapshot::isAvailable);
        if (direct.isPresent()) {
            return direct;
        }
        try {
            return execution.ui(() -> safeRelations(cubism.model().active().textures()));
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private Map<String, Object> analyzeAffectedMeshesCoverage(
            final List<dev.turboism.sdk.cubism.id.ArtMeshId> affectedArtMeshIds) {
        try {
            final UvAlphaCoverageEvaluator.BatchReport report = execution.ui(
                    () -> UvAlphaCoverageEvaluator.analyzeBatch(cubism.model().active(), affectedArtMeshIds));
            return report.toMap();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static Optional<TextureRelationsSnapshot> safeRelations(final ModelTextures textures) {
        try {
            final TextureRelationsSnapshot snapshot = textures.relations();
            return snapshot != null && snapshot.isAvailable() ? Optional.of(snapshot) : Optional.empty();
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    private void emitJobEvent(final McpJobEvent event) {
        if (event == null || event.sessionId().isBlank()) return;
        try {
            jobObserver.accept(event);
        } catch (RuntimeException ignored) {
            // Never let notification listeners disrupt PSD round-trip completion.
        }
    }

    // ---- helpers ------------------------------------------------------------

    private ModelTextures verifiedTexturesOnUi(final Object rawExpectedState, final String rawImageId) {
        final McpExpectedState.Snapshot verified;
        try {
            verified = McpExpectedState.verify(cubism, rawExpectedState);
        } catch (McpExpectedState.ValidationException mismatch) {
            throw new PsdDomainException(mismatch.code(), mismatch.getMessage());
        }
        final CubismModel model;
        try {
            model = cubism.model().active();
        } catch (IllegalStateException unavailable) {
            throw new PsdDomainException("NO_ACTIVE_MODEL", "Active Cubism model is unavailable");
        }
        final ModelTextures textures;
        try {
            textures = model.textures();
        } catch (UnsupportedOperationException unavailable) {
            throw new PsdDomainException(
                    "TEXTURE_PROVIDER_UNAVAILABLE", "ModelTextures provider is unavailable on the active Cubism model");
        }
        if (verified.documentId().isBlank()) {
            throw new PsdDomainException("NO_ACTIVE_DOCUMENT", "No active Cubism document");
        }
        boolean found = false;
        for (RawTexture raw : textures.rawImages()) {
            if (rawImageId.equals(raw.id().value())) {
                found = true;
                break;
            }
        }
        if (!found) {
            throw new PsdDomainException("UNKNOWN_TARGET", "No raw image with id '" + rawImageId + "'");
        }
        return textures;
    }

    private int sessionHandleCount(final String sessionId) {
        int count = 0;
        for (HandleRecord record : handles.values()) {
            if (sessionId.equals(record.sessionId) && record.active) {
                count++;
            }
        }
        return count;
    }

    private void pruneSessionJobsLocked(final String sessionId) {
        int count = 0;
        String oldest = null;
        for (JobRecord job : jobs.values()) {
            if (sessionId.equals(job.sessionId)) {
                if (oldest == null) oldest = job.jobId;
                count++;
            }
        }
        if (count >= MAX_JOBS_PER_SESSION && oldest != null) {
            jobs.remove(oldest);
        }
    }

    private static String currentSession() {
        return McpRequestRegistry.currentSessionId();
    }

    private static String sanitizeDiagnostic(final String raw) {
        if (raw == null || raw.isBlank()) return "";
        // Never leak raw filesystem paths through diagnostics.
        if (raw.contains(":\\") || raw.contains("/") || raw.contains("\\")) {
            return "Host reported a PSD round-trip diagnostic";
        }
        return raw.length() > 256 ? raw.substring(0, 256) : raw;
    }

    private static void stopQuietly(final HandleRecord record) {
        closeQuietly(record.saveRegistration);
        stopFileQuietly(record.file);
    }

    private static void closeQuietly(final Registration registration) {
        if (registration == null) return;
        try {
            registration.close();
        } catch (RuntimeException ignored) {
            // Best-effort cleanup.
        }
    }

    private static void stopFileQuietly(final PsdEditFile file) {
        if (file == null) return;
        try {
            file.stop();
        } catch (RuntimeException ignored) {
            // Best-effort cleanup.
        }
    }

    private static void only(final Map<String, Object> values, final String... allowed) {
        final Set<String> names = Set.of(allowed);
        for (String key : values.keySet()) {
            if (!names.contains(key)) {
                throw new PsdDomainException("INVALID_ARGUMENT", "unknown argument: " + key);
            }
        }
    }

    private static String requireId(final Map<String, Object> values, final String key) {
        final Object raw = values.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new PsdDomainException("INVALID_ARGUMENT", key + " must be a non-blank string");
        }
        if (text.length() > MAX_ID_LENGTH) {
            throw new PsdDomainException("INVALID_ARGUMENT", key + " exceeds max length");
        }
        if (text.chars().anyMatch(Character::isISOControl)) {
            throw new PsdDomainException("INVALID_ARGUMENT", key + " must not contain control characters");
        }
        return text;
    }

    private static String classifyFailure(final RuntimeException failure) {
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
            return "PERMISSION_DENIED";
        }
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) {
            return "TEXTURE_PROVIDER_UNAVAILABLE";
        }
        if (failure instanceof IllegalArgumentException) {
            return "INVALID_ARGUMENT";
        }
        return "PSD_ROUND_TRIP_FAILED";
    }

    private static String safeMessage(final RuntimeException failure) {
        if (failure instanceof SecurityException
                || failure instanceof dev.turboism.sdk.permission.CubismPermissionException) {
            return "PSD texture access is not permitted";
        }
        if (failure instanceof UnsupportedOperationException
                || failure instanceof dev.turboism.sdk.cubism.CubismEditorApiUnavailableException) {
            return "PSD round-trip provider is unavailable";
        }
        if (failure instanceof IllegalArgumentException) {
            return failure.getMessage() != null ? failure.getMessage() : "Invalid PSD round-trip arguments";
        }
        return "PSD round-trip operation failed";
    }

    private static Map<String, Object> successEnvelope(final Map<String, Object> output) {
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent",
                safe,
                "isError",
                false);
    }

    private static Map<String, Object> failureEnvelope(final String code, final String message) {
        final Map<String, Object> output = linked(entry("ok", false), entry("code", code), entry("message", message));
        final Map<String, Object> safe = McpJsonSupport.encodable(output);
        return Map.of(
                "content",
                List.of(Map.of("type", "text", "text", Json.stringify(safe))),
                "structuredContent",
                safe,
                "isError",
                true);
    }

    // ---- records ------------------------------------------------------------

    private record ReplaceDispatch(
            CompletionStage<PsdReplaceResult> stage, Optional<TextureRelationsSnapshot> beforeRelations) {}

    private record RevisionEntry(String revisionId, int sequence, PsdFileRevision revision) {}

    private static final class HandleRecord {
        final String handleId;
        final String sessionId;
        final String rawImageId;
        final PsdEditFile file;
        final LinkedHashMap<String, RevisionEntry> revisions = new LinkedHashMap<>();
        String latestRevisionId;
        int nextSequence = 1;
        boolean active = true;
        Registration saveRegistration;

        HandleRecord(final String handleId, final String sessionId, final String rawImageId, final PsdEditFile file) {
            this.handleId = handleId;
            this.sessionId = sessionId;
            this.rawImageId = rawImageId;
            this.file = file;
        }

        void recordRevision(final String revisionId, final PsdFileRevision revision) {
            while (revisions.size() >= MAX_REVISIONS_PER_HANDLE) {
                final String oldest = revisions.keySet().iterator().next();
                revisions.remove(oldest);
            }
            revisions.put(revisionId, new RevisionEntry(revisionId, nextSequence++, revision));
            latestRevisionId = revisionId;
        }

        String findRevisionId(final PsdFileRevision target) {
            for (RevisionEntry entry : revisions.values()) {
                if (Objects.equals(entry.revision, target)) {
                    return entry.revisionId;
                }
            }
            return latestRevisionId;
        }

        List<Map<String, Object>> revisionSummaries() {
            return revisions.values().stream()
                    .<Map<String, Object>>map(
                            entry -> linked(entry("revisionId", entry.revisionId), entry("sequence", entry.sequence)))
                    .toList();
        }

        Map<String, Object> snapshotForStatus() {
            final Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("operation", "status");
            out.put("kind", "handle");
            out.put("handleId", handleId);
            out.put("rawImageId", rawImageId);
            out.put("active", active);
            out.put("latestRevisionId", latestRevisionId);
            out.put("revisions", revisionSummaries());
            return out;
        }
    }

    private final class JobRecord {
        final String jobId;
        final String sessionId;
        final String jobType;
        final String rawImageId;
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        String status = "RUNNING";
        String handleId;
        String revisionId;
        String beforeRawImageId;
        String afterRawImageId;
        String consumedRevisionId;
        Map<String, Object> layerDiff;
        Map<String, Object> meshCoverageSummary;
        String diagnostic = "";

        JobRecord(final String jobId, final String sessionId, final String jobType, final String rawImageId) {
            this.jobId = jobId;
            this.sessionId = sessionId;
            this.jobType = jobType;
            this.rawImageId = rawImageId;
        }

        Map<String, Object> snapshotForExportStart() {
            synchronized (lock) {
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("operation", "export");
                out.put("jobId", jobId);
                out.put("rawImageId", rawImageId);
                out.put("status", status);
                if (handleId != null) out.put("handleId", handleId);
                if (revisionId != null) out.put("revisionId", revisionId);
                if (diagnostic != null && !diagnostic.isBlank()) out.put("diagnostic", diagnostic);
                return out;
            }
        }

        Map<String, Object> snapshotForReplaceStart() {
            synchronized (lock) {
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("operation", "replace");
                out.put("jobId", jobId);
                out.put("rawImageId", rawImageId);
                out.put("handleId", handleId);
                out.put("revisionId", revisionId);
                out.put("status", status);
                if (beforeRawImageId != null) out.put("beforeRawImageId", beforeRawImageId);
                if (afterRawImageId != null) out.put("afterRawImageId", afterRawImageId);
                if (consumedRevisionId != null) out.put("consumedRevisionId", consumedRevisionId);
                if (layerDiff != null) out.put("layerDiff", layerDiff);
                if (meshCoverageSummary != null) out.put("meshCoverageSummary", meshCoverageSummary);
                if (diagnostic != null && !diagnostic.isBlank()) out.put("diagnostic", diagnostic);
                return out;
            }
        }

        Map<String, Object> snapshotForStatus(final McpPsdRoundTripDomain owner) {
            synchronized (owner.lock) {
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("operation", "status");
                out.put("kind", "job");
                out.put("jobId", jobId);
                out.put("jobType", jobType);
                out.put("rawImageId", rawImageId);
                out.put("status", status);
                if (handleId != null) {
                    out.put("handleId", handleId);
                    final HandleRecord handle = owner.handles.get(handleId);
                    if (handle != null && sessionId.equals(handle.sessionId)) {
                        out.put("latestRevisionId", handle.latestRevisionId);
                        out.put("revisions", handle.revisionSummaries());
                    }
                }
                if (revisionId != null) out.put("revisionId", revisionId);
                if (beforeRawImageId != null) out.put("beforeRawImageId", beforeRawImageId);
                if (afterRawImageId != null) out.put("afterRawImageId", afterRawImageId);
                if (consumedRevisionId != null) out.put("consumedRevisionId", consumedRevisionId);
                if (layerDiff != null) out.put("layerDiff", layerDiff);
                if (meshCoverageSummary != null) out.put("meshCoverageSummary", meshCoverageSummary);
                if (diagnostic != null && !diagnostic.isBlank()) out.put("diagnostic", diagnostic);
                return out;
            }
        }
    }

    private static final class PsdDomainException extends RuntimeException {
        private final String code;

        PsdDomainException(final String code, final String message) {
            super(message);
            this.code = code;
        }
    }

    // ---- version support & definitions --------------------------------------

    private static McpVersionSupport exportVersionSupport() {
        return McpVersionSupport.exact(
                "cubism.editor-model.texture.psd",
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "export_raw_image_psd_job",
                                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                                false,
                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                SUPPORTED_VERSIONS,
                                "Session-scoped async PSD export job returning opaque handleId and revisionId tokens without exposing filesystem paths.")));
    }

    private static McpVersionSupport replaceVersionSupport() {
        return McpVersionSupport.exact(
                "cubism.editor-model.texture.psd",
                SUPPORTED_VERSIONS,
                List.of(
                        McpVersionSupport.OperationSupport.available(
                                "replace_raw_image_psd_job",
                                McpOperationEffect.UNDOABLE_WRITE,
                                false,
                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                SUPPORTED_VERSIONS,
                                "Session-scoped async PSD replace job consuming an opaque session-owned handleId and revisionId under native Undo.")));
    }

    private static Map<String, Object> idSchema() {
        return linked(entry("type", "string"), entry("minLength", 1), entry("maxLength", MAX_ID_LENGTH));
    }

    private static Map<String, Object> failureOutputSchema() {
        return object(
                linked(
                        entry("ok", constant(false)),
                        entry("code", linked(entry("type", "string"), entry("minLength", 1))),
                        entry("message", linked(entry("type", "string"), entry("minLength", 1)))),
                List.of("ok", "code", "message"));
    }

    private static Map<String, Object> revisionSummarySchema() {
        return object(
                linked(
                        entry("revisionId", idSchema()),
                        entry("sequence", linked(entry("type", "integer"), entry("minimum", 1)))),
                List.of("revisionId", "sequence"));
    }

    private static Map<String, Object> layerSummarySchema() {
        return object(
                linked(
                        entry("rawLayerId", idSchema()),
                        entry("psdLayerId", linked(entry("type", List.of("string", "null")))),
                        entry("name", linked(entry("type", "string"))),
                        entry("entryKind", enumSchema(List.of("PIXEL", "GROUP")))),
                List.of("rawLayerId", "psdLayerId", "name", "entryKind"));
    }

    private static Map<String, Object> layerDiffSchema() {
        return object(
                linked(
                        entry("beforeAvailable", linked(entry("type", "boolean"))),
                        entry("afterAvailable", linked(entry("type", "boolean"))),
                        entry("addedLayers", array(layerSummarySchema())),
                        entry("removedLayers", array(layerSummarySchema())),
                        entry("retainedLayers", array(layerSummarySchema())),
                        entry("addedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("removedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("retainedCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("affectedModelImageIds", array(idSchema())),
                        entry("affectedArtMeshIds", array(idSchema()))),
                List.of(
                        "beforeAvailable",
                        "afterAvailable",
                        "addedLayers",
                        "removedLayers",
                        "retainedLayers",
                        "addedCount",
                        "removedCount",
                        "retainedCount",
                        "affectedModelImageIds",
                        "affectedArtMeshIds"));
    }

    private static Map<String, Object> meshCoverageItemSchema() {
        return object(
                linked(
                        entry("artMeshId", idSchema()),
                        entry("status", enumSchema(List.of("ANALYZED", "TEXTURE_UNAVAILABLE", "BUDGET_EXCEEDED"))),
                        entry("coverageScope", enumSchema(List.of("MODEL_IMAGE_FULL", "ATLAS_UV_BOUNDS"))),
                        entry("sampledPixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("coveredPixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("opaquePixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("uncoveredOpaquePixels", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("uncoveredOpaqueFraction", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("uncoveredExceeded", linked(entry("type", "boolean"))),
                        entry("pixelCellsTested", linked(entry("type", "integer"), entry("minimum", 0)))),
                List.of(
                        "artMeshId",
                        "status",
                        "coverageScope",
                        "sampledPixels",
                        "coveredPixels",
                        "opaquePixels",
                        "uncoveredOpaquePixels",
                        "uncoveredOpaqueFraction",
                        "uncoveredExceeded",
                        "pixelCellsTested"));
    }

    private static Map<String, Object> meshCoverageSummarySchema() {
        return object(
                linked(
                        entry("status", enumSchema(List.of("ANALYZED", "TEXTURE_UNAVAILABLE", "BUDGET_EXCEEDED"))),
                        entry("alphaThreshold", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("maximumUncoveredOpaqueFraction", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("totalMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("analyzedMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("budgetExceededMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("textureUnavailableMeshes", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("uncoveredAlertCount", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("maxUncoveredOpaqueFraction", linked(entry("type", "number"), entry("minimum", 0.0))),
                        entry("totalPixelCellsTested", linked(entry("type", "integer"), entry("minimum", 0))),
                        entry("pixelTestBudget", linked(entry("type", "integer"), entry("minimum", 1))),
                        entry("meshes", array(meshCoverageItemSchema()))),
                List.of(
                        "status",
                        "alphaThreshold",
                        "maximumUncoveredOpaqueFraction",
                        "totalMeshes",
                        "analyzedMeshes",
                        "budgetExceededMeshes",
                        "textureUnavailableMeshes",
                        "uncoveredAlertCount",
                        "maxUncoveredOpaqueFraction",
                        "totalPixelCellsTested",
                        "pixelTestBudget",
                        "meshes"));
    }

    private static Map<String, Object> exportDefinition() {
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("export")),
                        entry("jobId", idSchema()),
                        entry("rawImageId", idSchema()),
                        entry(
                                "status",
                                enumSchema(List.of(
                                        "RUNNING", "EXPORTED", "UNAVAILABLE", "STALE_TARGET", "REJECTED", "FAILED"))),
                        entry("handleId", idSchema()),
                        entry("revisionId", idSchema()),
                        entry("diagnostic", linked(entry("type", "string")))),
                List.of("ok", "operation", "jobId", "rawImageId", "status"));
        return linked(
                entry("name", EXPORT),
                entry("title", "Export raw image as PSD edit handle"),
                entry(
                        "description",
                        "Starts a session-scoped async PSD export for one raw image and returns an opaque jobId "
                                + "(and opaque handleId/revisionId once ready). Never accepts or returns filesystem paths."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("expectedState", McpExpectedState.schema()),
                                        entry("rawImageId", idSchema())),
                                List.of("expectedState", "rawImageId"))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(ok, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> statusDefinition() {
        final Map<String, Object> jobOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("status")),
                        entry("kind", constant("job")),
                        entry("jobId", idSchema()),
                        entry("jobType", enumSchema(List.of("export", "replace"))),
                        entry("rawImageId", idSchema()),
                        entry(
                                "status",
                                enumSchema(List.of(
                                        "RUNNING",
                                        "EXPORTED",
                                        "APPLIED",
                                        "UNAVAILABLE",
                                        "STALE_TARGET",
                                        "REJECTED",
                                        "FAILED",
                                        "PARTIAL_FAILURE"))),
                        entry("handleId", idSchema()),
                        entry("revisionId", idSchema()),
                        entry("latestRevisionId", idSchema()),
                        entry("revisions", array(revisionSummarySchema())),
                        entry("beforeRawImageId", idSchema()),
                        entry("afterRawImageId", idSchema()),
                        entry("consumedRevisionId", idSchema()),
                        entry("layerDiff", layerDiffSchema()),
                        entry("meshCoverageSummary", meshCoverageSummarySchema()),
                        entry("diagnostic", linked(entry("type", "string")))),
                List.of("ok", "operation", "kind", "jobId", "jobType", "rawImageId", "status"));
        final Map<String, Object> handleOk = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("status")),
                        entry("kind", constant("handle")),
                        entry("handleId", idSchema()),
                        entry("rawImageId", idSchema()),
                        entry("active", linked(entry("type", "boolean"))),
                        entry("latestRevisionId", idSchema()),
                        entry("revisions", array(revisionSummarySchema()))),
                List.of(
                        "ok",
                        "operation",
                        "kind",
                        "handleId",
                        "rawImageId",
                        "active",
                        "latestRevisionId",
                        "revisions"));
        return linked(
                entry("name", STATUS),
                entry("title", "Read PSD round-trip job or handle status"),
                entry(
                        "description",
                        "Inspects a session-owned PSD export/replace job by jobId or an active PSD handle and its "
                                + "observed save revisions by handleId. Never returns filesystem paths."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("jobId", idSchema()),
                                        entry("handleId", idSchema()),
                                        entry(McpJobAwait.PARAM, McpJobAwait.schemaProperty())),
                                List.of())),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(jobOk, handleOk, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", true),
                                entry("destructiveHint", false),
                                entry("idempotentHint", true))));
    }

    private static Map<String, Object> replaceDefinition() {
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("replace")),
                        entry("jobId", idSchema()),
                        entry("rawImageId", idSchema()),
                        entry("handleId", idSchema()),
                        entry("revisionId", idSchema()),
                        entry(
                                "status",
                                enumSchema(List.of(
                                        "RUNNING",
                                        "APPLIED",
                                        "UNAVAILABLE",
                                        "STALE_TARGET",
                                        "REJECTED",
                                        "FAILED",
                                        "PARTIAL_FAILURE"))),
                        entry("beforeRawImageId", idSchema()),
                        entry("afterRawImageId", idSchema()),
                        entry("consumedRevisionId", idSchema()),
                        entry("layerDiff", layerDiffSchema()),
                        entry("meshCoverageSummary", meshCoverageSummarySchema()),
                        entry("diagnostic", linked(entry("type", "string")))),
                List.of("ok", "operation", "jobId", "rawImageId", "handleId", "revisionId", "status"));
        return linked(
                entry("name", REPLACE),
                entry("title", "Replace raw image from PSD edit handle"),
                entry(
                        "description",
                        "Starts a session-scoped async PSD replacement using an opaque session-owned handleId and "
                                + "revisionId. Validates expectedState before dispatching. Never accepts filesystem paths."),
                entry(
                        "inputSchema",
                        object(
                                linked(
                                        entry("expectedState", McpExpectedState.schema()),
                                        entry("rawImageId", idSchema()),
                                        entry("handleId", idSchema()),
                                        entry("revisionId", idSchema())),
                                List.of("expectedState", "rawImageId", "handleId", "revisionId"))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(ok, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", true),
                                entry("idempotentHint", false))));
    }

    private static Map<String, Object> releaseDefinition() {
        final Map<String, Object> ok = object(
                linked(
                        entry("ok", constant(true)),
                        entry("operation", constant("release")),
                        entry("handleId", idSchema()),
                        entry("released", constant(true))),
                List.of("ok", "operation", "handleId", "released"));
        return linked(
                entry("name", RELEASE),
                entry("title", "Release PSD edit handle"),
                entry(
                        "description",
                        "Revokes a session-owned PSD edit handle and invokes PsdEditFile#stop() to release native "
                                + "watchers and backing resources."),
                entry("inputSchema", object(linked(entry("handleId", idSchema())), List.of("handleId"))),
                entry(
                        "outputSchema",
                        linked(
                                entry("$schema", "https://json-schema.org/draft/2020-12/schema"),
                                entry("oneOf", List.of(ok, failureOutputSchema())))),
                entry(
                        "annotations",
                        linked(
                                entry("readOnlyHint", false),
                                entry("destructiveHint", false),
                                entry("idempotentHint", false))));
    }
}
