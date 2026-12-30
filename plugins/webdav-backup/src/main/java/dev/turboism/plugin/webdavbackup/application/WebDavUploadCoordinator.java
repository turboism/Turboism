package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/** Coordinates WebDAV batch artifact uploads and temporary artifact cleanup. */
public final class WebDavUploadCoordinator {

    /** Callbacks into plugin state and executors needed for upload coordination. */
    public interface Host {
        /**
         * Returns whether the plugin is currently enabled.
         *
         * @return {@code true} when enabled
         */
        boolean isEnabled();

        /**
         * Returns the active plugin context, or {@code null} when disabled.
         *
         * @return active plugin context or {@code null}
         */
        PluginContext currentContext();

        /**
         * Returns the active plugin context, throwing if unavailable.
         *
         * @return active plugin context
         */
        PluginContext requireContext();

        /**
         * Resolves or rebuilds the WebDAV sync target for the given context.
         *
         * @param ctx active plugin context
         * @return resolved sync target, or {@code null} if unconfigured
         */
        WebDavSyncTarget resolveOrRebuildTarget(PluginContext ctx);

        /**
         * Returns whether WebDAV synchronization is enabled in settings.
         *
         * @return {@code true} when sync is enabled
         */
        boolean isSyncEnabled();

        /**
         * Returns the executor service used for concurrent batch uploads.
         *
         * @return upload worker executor, or {@code null} when shut down
         */
        ExecutorService batchUploadWorkers();

        /**
         * Displays a failure status notification for the given file name.
         *
         * @param active active plugin context
         * @param fileName name of the file that failed to upload
         */
        void notifyFailureStatus(PluginContext active, String fileName);
    }

    private final Host host;
    private final WebDavSyncHistory syncHistory;
    private final Set<BackupArtifactHandle> pendingTempArtifacts;
    private final Set<String> scannedArtifacts;
    private final AtomicLong uploadSequence;

    /**
     * Creates an upload coordinator backed by the plugin host and shared tracking collections.
     *
     * @param host callbacks into owning plugin state
     * @param syncHistory sync history recorder
     * @param pendingTempArtifacts set tracking temporary artifacts awaiting cleanup
     * @param scannedArtifacts set tracking already-scanned artifact keys
     * @param uploadSequence sequence counter for upload task identifiers
     */
    public WebDavUploadCoordinator(
            final Host host,
            final WebDavSyncHistory syncHistory,
            final Set<BackupArtifactHandle> pendingTempArtifacts,
            final Set<String> scannedArtifacts,
            final AtomicLong uploadSequence) {
        this.host = Objects.requireNonNull(host, "host");
        this.syncHistory = Objects.requireNonNull(syncHistory, "syncHistory");
        this.pendingTempArtifacts = Objects.requireNonNull(pendingTempArtifacts, "pendingTempArtifacts");
        this.scannedArtifacts = Objects.requireNonNull(scannedArtifacts, "scannedArtifacts");
        this.uploadSequence = Objects.requireNonNull(uploadSequence, "uploadSequence");
    }

    /**
     * Retries a single failed sync event by id.
     *
     * @param eventId identifier of the failed sync event to retry
     */
    public void retrySyncEvent(final long eventId) {
        final PluginContext active = host.currentContext();
        if (active == null || !host.isEnabled()) {
            return;
        }
        final Optional<BackupArtifactHandle> retained = syncHistory.retryHandle(eventId);
        if (retained.isPresent()) {
            final BackupArtifactHandle handle = retained.get();
            scannedArtifacts.remove(handle.fileName() + ":" + handle.sizeBytes());
            submitUpload(active, List.of(handle));
            return;
        }
        // Temporary save-triggered artifacts were already discarded: re-run the current auto-backup artifact list.
        final List<BackupArtifactHandle> current = currentArtifactHandles();
        if (!current.isEmpty()) {
            for (BackupArtifactHandle handle : current) {
                scannedArtifacts.remove(handle.fileName() + ":" + handle.sizeBytes());
            }
            submitUpload(active, current);
        }
    }

    /** Retries all failed sync events (non-temporary retained handles, or current auto-backup list). */
    public void retryFailedEvents() {
        final PluginContext active = host.currentContext();
        if (active == null || !host.isEnabled()) {
            return;
        }
        final List<WebDavSyncEvent> failed = syncHistory.failedEvents();
        if (failed.isEmpty()) {
            return;
        }
        final List<BackupArtifactHandle> handles = new ArrayList<>();
        final Set<String> seenKeys = new HashSet<>();
        boolean needsCurrentAutoBackupList = false;
        for (WebDavSyncEvent event : failed) {
            final Optional<BackupArtifactHandle> retained = syncHistory.retryHandle(event.id());
            if (retained.isPresent()) {
                final BackupArtifactHandle handle = retained.get();
                final String key = handle.fileName() + ":" + handle.sizeBytes();
                if (seenKeys.add(key)) {
                    scannedArtifacts.remove(key);
                    handles.add(handle);
                }
            } else {
                needsCurrentAutoBackupList = true;
            }
        }
        if (needsCurrentAutoBackupList) {
            for (BackupArtifactHandle handle : currentArtifactHandles()) {
                final String key = handle.fileName() + ":" + handle.sizeBytes();
                if (seenKeys.add(key)) {
                    scannedArtifacts.remove(key);
                    handles.add(handle);
                }
            }
        }
        if (!handles.isEmpty()) {
            submitUpload(active, handles);
        }
    }

    /**
     * Reads the artifacts the runtime currently exposes through the auto-backup service.
     *
     * @return list of currently exposed backup artifact handles
     */
    public List<BackupArtifactHandle> currentArtifactHandles() {
        final PluginContext current = host.currentContext();
        if (current == null) {
            return List.of();
        }
        try {
            return current.services().require(EditorAutoBackupService.class).artifacts();
        } catch (RuntimeException unavailable) {
            current.logger()
                    .warn("WEBDAV_ARTIFACTS_UNAVAILABLE reason="
                            + unavailable.getClass().getSimpleName());
            return List.of();
        }
    }

    /**
     * Hands the upload to the long-task lane: the save completion callback runs on the
     * plugin's completion lane, whose 5s bound would interrupt ordinary WebDAV transfers.
     *
     * @param active active plugin context
     * @param artifacts backup artifacts to upload
     */
    public void submitUpload(final PluginContext active, final List<BackupArtifactHandle> artifacts) {
        final List<BackupArtifactHandle> pending = List.copyOf(artifacts);
        final TaskSubmission submission = active.tasks()
                .submit(new PluginTaskRequest(
                        new TaskId("webdav-upload-" + uploadSequence.incrementAndGet()),
                        PluginTaskKind.LONG_RUNNING,
                        PluginTaskPriority.NORMAL,
                        token -> syncCompletedArtifacts(pending)));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_SYNC_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
            final String rejectedReason = active.localization()
                    .text(
                            "error.upload-rejected",
                            "Upload could not be scheduled right now. Open WebDAV Backup to retry.");
            for (BackupArtifactHandle artifact : pending) {
                syncHistory.recordFailure(artifact.fileName(), artifact.sizeBytes(), rejectedReason, artifact);
            }
            if (!pending.isEmpty()) {
                host.notifyFailureStatus(active, pending.get(0).fileName());
            }
            cleanupTempArtifacts(pending);
        }
    }

    private void syncCompletedArtifacts(final List<BackupArtifactHandle> artifacts) {
        final PluginContext ctx = host.requireContext();
        final WebDavSyncTarget active = host.resolveOrRebuildTarget(ctx);
        if (active == null) {
            ctx.logger().info("WEBDAV_SYNC_SKIPPED reason=target-unavailable");
            final String unavailableReason = ctx.localization()
                    .text(
                            "error.target-unavailable",
                            "WebDAV configuration is not ready. Open WebDAV Backup to check settings.");
            for (BackupArtifactHandle artifact : artifacts) {
                syncHistory.recordFailure(artifact.fileName(), artifact.sizeBytes(), unavailableReason, artifact);
            }
            if (!artifacts.isEmpty()) {
                host.notifyFailureStatus(ctx, artifacts.get(0).fileName());
            }
            cleanupTempArtifacts(artifacts);
            return;
        }
        final boolean syncEnabled = host.isSyncEnabled();
        try {
            final int uploadedCount = uploadBatch(ctx, active, artifacts, syncEnabled);
            if (uploadedCount > 0) {
                ctx.logger().info("WEBDAV_SYNC_COMPLETED files=" + uploadedCount);
            }
        } finally {
            cleanupTempArtifacts(artifacts);
        }
    }

    /**
     * Uploads a batch of artifacts concurrently on the dedicated dispatch pool, waiting for every
     * submitted upload to finish before returning so callers can safely clean up temporary artifacts.
     *
     * @param ctx active plugin context
     * @param active resolved WebDAV sync target
     * @param artifacts artifacts to upload
     * @param syncEnabled whether sync history should record successful uploads
     * @return number of artifacts successfully uploaded
     */
    public int uploadBatch(
            final PluginContext ctx,
            final WebDavSyncTarget active,
            final List<BackupArtifactHandle> artifacts,
            final boolean syncEnabled) {
        if (artifacts.isEmpty()) {
            return 0;
        }
        final ExecutorService dispatcher = host.batchUploadWorkers();
        if (dispatcher == null) {
            for (BackupArtifactHandle artifact : artifacts) {
                scannedArtifacts.remove(artifact.fileName() + ":" + artifact.sizeBytes());
            }
            return 0;
        }
        record SubmittedUpload(BackupArtifactHandle artifact, Future<Boolean> future) {}
        final List<SubmittedUpload> submitted = new ArrayList<>(artifacts.size());
        for (int index = 0; index < artifacts.size(); index++) {
            final BackupArtifactHandle artifact = artifacts.get(index);
            try {
                final Future<Boolean> future =
                        dispatcher.submit(() -> uploadSingleArtifact(ctx, active, artifact, syncEnabled));
                submitted.add(new SubmittedUpload(artifact, future));
            } catch (RejectedExecutionException stopped) {
                for (int remaining = index; remaining < artifacts.size(); remaining++) {
                    final BackupArtifactHandle unsubmitted = artifacts.get(remaining);
                    scannedArtifacts.remove(unsubmitted.fileName() + ":" + unsubmitted.sizeBytes());
                }
                break;
            }
        }
        int uploadedCount = 0;
        boolean interrupted = false;
        for (SubmittedUpload entry : submitted) {
            if (interrupted) {
                entry.future().cancel(true);
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
                continue;
            }
            try {
                if (Boolean.TRUE.equals(entry.future().get())) {
                    uploadedCount++;
                }
            } catch (InterruptedException caught) {
                interrupted = true;
                Thread.currentThread().interrupt();
                entry.future().cancel(true);
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
            } catch (CancellationException cancelled) {
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
            } catch (ExecutionException failure) {
                final Throwable cause = failure.getCause();
                if (cause instanceof ThreadDeath || cause instanceof VirtualMachineError) {
                    throw (Error) cause;
                }
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
            }
        }
        return uploadedCount;
    }

    private boolean uploadSingleArtifact(
            final PluginContext ctx,
            final WebDavSyncTarget active,
            final BackupArtifactHandle artifact,
            final boolean syncEnabled) {
        ctx.logger().info("WEBDAV_SYNC_UPLOAD file=" + artifact.fileName());
        try {
            active.sync(List.of(artifact));
            if (syncEnabled) {
                syncHistory.recordSuccess(artifact.fileName(), artifact.sizeBytes());
            }
            return true;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            ctx.logger().warn("WEBDAV_SYNC_FAILED " + failure.getClass().getSimpleName());
            scannedArtifacts.remove(artifact.fileName() + ":" + artifact.sizeBytes());
            final String friendlyReason = WebDavErrorMapper.toUserMessage(ctx.localization(), failure);
            syncHistory.recordFailure(artifact.fileName(), artifact.sizeBytes(), friendlyReason, artifact);
            host.notifyFailureStatus(ctx, artifact.fileName());
            return false;
        }
    }

    /**
     * Discards any temporary artifacts from the provided list and removes them from pending tracking.
     *
     * @param artifacts artifacts to inspect and discard if temporary
     */
    public void cleanupTempArtifacts(final List<BackupArtifactHandle> artifacts) {
        for (BackupArtifactHandle artifact : artifacts) {
            if (artifact.temporary()) {
                pendingTempArtifacts.remove(artifact);
                discardTempArtifact(artifact);
            }
        }
    }

    /** Discards all remaining tracked temporary artifacts. */
    public void cleanupPendingTempArtifacts() {
        for (BackupArtifactHandle artifact : List.copyOf(pendingTempArtifacts)) {
            pendingTempArtifacts.remove(artifact);
            discardTempArtifact(artifact);
        }
    }

    /**
     * Discards a single temporary artifact, logging warnings on failure.
     *
     * @param artifact temporary artifact handle to discard
     */
    public void discardTempArtifact(final BackupArtifactHandle artifact) {
        final PluginContext active = host.currentContext();
        try {
            artifact.discard();
            if (active != null) {
                active.logger().info("WEBDAV_TEMP_CLEANUP file=" + artifact.fileName());
            }
        } catch (IOException | RuntimeException failure) {
            if (active != null) {
                active.logger().warn("WEBDAV_TEMP_CLEANUP_FAILED file=" + artifact.fileName());
            }
        }
    }
}
