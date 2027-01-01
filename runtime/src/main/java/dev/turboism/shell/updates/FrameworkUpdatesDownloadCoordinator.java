package dev.turboism.shell.updates;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.distribution.PreparedPluginJar;
import dev.turboism.internal.core.CoreFrameworkUpdates;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService;
import dev.turboism.pluginmanagement.CoordinatedPluginUpdateService.PluginUpdateRow;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.pluginmanagement.PluginUpdateGate;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.UpdateFailureFormatter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/** Executes coordinated framework + plugin download, verification, staging, commit, and lease cleanup on the worker. */
final class FrameworkUpdatesDownloadCoordinator {

    private static final String READY_FRAMEWORK_KEY = "updates.install.ready.framework";
    private static final String STAGED_COUNT_KEY = "updates.plugins.staged_count";
    private static final String ONLY_STAGED_COUNT_KEY = "updates.plugins.only_staged_count";

    /** Worker-owned resources, published to EDT only after preparation completes. Never reused by another batch. */
    static final class DownloadJob {
        final String version;
        final boolean framework;
        final boolean plugins;
        final PluginCatalogClient.DownloadControl control = new PluginCatalogClient.DownloadControl();
        List<PreparedPluginJar> prepared = List.of();
        PluginUpdateGate.Lease lease;
        volatile PluginCatalogClient.DownloadProgress pluginProgress;

        DownloadJob(final String version, final boolean framework, final boolean plugins) {
            this.version = version;
            this.framework = framework;
            this.plugins = plugins;
        }
    }

    record DownloadOutcome(String failure, boolean frameworkFailure, boolean blockedByPending) {}

    record CommitOutcome(String message, boolean pluginsOnlyCommitted, boolean blockedByPending) {}

    private final PluginLocalization i18n;
    private final CoreFrameworkUpdates updates;
    private final CorePluginManagement plugins;
    private final CoordinatedPluginUpdateService coordinatedService;

    FrameworkUpdatesDownloadCoordinator(
            final PluginLocalization i18n,
            final CoreFrameworkUpdates updates,
            final CorePluginManagement plugins,
            final CoordinatedPluginUpdateService coordinatedService) {
        this.i18n = i18n;
        this.updates = updates;
        this.plugins = plugins;
        this.coordinatedService = coordinatedService;
    }

    DownloadOutcome runDownload(
            final DownloadJob job,
            final List<PluginUpdateRow> rows,
            final int selectedCount,
            final Consumer<PluginCatalogClient.DownloadProgress> onProgressEdt) {
        String error = null;
        boolean frameworkFailure = false;
        boolean blockedByPending = false;
        try {
            acquireLease(job);
            if (job.control.isCancelled()) throw new CancellationException();
            final var framework = job.framework ? updates.download(job.version).toCompletableFuture() : null;
            if (coordinatedService != null) {
                final var result = coordinatedService.downloadAndPrepare(
                        rows, Optional.of(FrameworkBuildInfo.parseApiVersion(job.version)), job.control, value -> {
                            job.pluginProgress = value;
                            CoreDialogs.onEdt(() -> onProgressEdt.accept(value));
                        });
                if (!result.succeeded()) {
                    throw new CoordinatedPluginUpdateService.CoordinatedUpdateException(
                            result.code(), result.message());
                }
                job.prepared = List.copyOf(result.prepared());
                if (job.prepared.size() != selectedCount) throw new IllegalStateException("Incomplete plugin batch");
            }
            final var verified = framework == null ? null : framework.join();
            if (job.control.isCancelled()) throw new CancellationException();
            if (verified != null
                    && (verified.phase() != CoreFrameworkUpdates.Phase.STAGED
                            || !job.version.equals(verified.version()))) {
                frameworkFailure = true;
                throw new IllegalStateException(
                        verified.detail().isBlank() ? "Framework download not ready" : verified.detail());
            }
        } catch (Exception failure) {
            error = UpdateFailureFormatter.format(i18n, failure);
            blockedByPending = UpdateFailureFormatter.isPendingReviewOrRecovery(failure);
            if (job.framework) updates.cancel();
            cleanup(job);
        }
        return new DownloadOutcome(error, frameworkFailure, blockedByPending);
    }

    CommitOutcome runCommit(final DownloadJob job, final String certifiedVersion, final List<PreparedPluginJar> batch) {
        boolean pluginCommitSucceeded = false;
        boolean frameworkAttempted = false;
        boolean blockedByPending = false;
        String message;
        try {
            acquireLease(job);
            final var current = updates.snapshot();
            if (job.framework
                    && (current.phase() != CoreFrameworkUpdates.Phase.STAGED
                            || !certifiedVersion.equals(current.version()))) {
                throw new IllegalStateException("Framework plan changed");
            }
            if (coordinatedService != null) {
                final var result = coordinatedService.commitStagedBatch(
                        batch,
                        FrameworkBuildInfo.parseApiVersion(certifiedVersion),
                        plugins == null ? List.of() : List.copyOf(plugins.plugins()));
                if (!result.succeeded()) {
                    throw new CoordinatedPluginUpdateService.CoordinatedUpdateException(
                            result.code(), result.message());
                }
            }
            pluginCommitSucceeded = !batch.isEmpty();
            if (job.framework) {
                frameworkAttempted = true;
                final var queued = updates.installOnExit().toCompletableFuture().join();
                if (queued.phase() != CoreFrameworkUpdates.Phase.APPLY_PENDING) {
                    throw new IllegalStateException(queued.detail());
                }
            }
            if (job.framework) {
                message =
                        batch.isEmpty() ? i18n.text(READY_FRAMEWORK_KEY) : i18n.format(STAGED_COUNT_KEY, batch.size());
            } else {
                message = i18n.format(ONLY_STAGED_COUNT_KEY, batch.size());
            }
        } catch (Exception failure) {
            blockedByPending = UpdateFailureFormatter.isPendingReviewOrRecovery(failure);
            final String reason = UpdateFailureFormatter.format(i18n, failure);
            message = pluginCommitSucceeded
                    ? i18n.format("updates.plugins.partial_failure", reason)
                    : frameworkAttempted
                            ? i18n.text("updates.install.state.failed") + ": " + reason
                            : i18n.format("updates.plugins.conflict_pending", reason);
        } finally {
            cleanup(job); // Journalled packages are retained. No global cross-journal transaction is claimed.
        }
        return new CommitOutcome(message, pluginCommitSucceeded && !job.framework, blockedByPending);
    }

    private void acquireLease(final DownloadJob job) {
        if (coordinatedService != null && job.lease == null) {
            job.lease = PluginUpdateGate.acquireLease(coordinatedService.home())
                    .orElseThrow(() -> new IllegalStateException("Another plugin update batch owns the installation"));
        }
    }

    /** Only called on the worker; may wait for auto hot-apply, never blocks the EDT. */
    void cleanup(final DownloadJob job) {
        try {
            if (coordinatedService != null) coordinatedService.discardUncommitted(job.prepared);
        } finally {
            if (job.lease != null) {
                job.lease.close();
                job.lease = null;
            }
        }
    }

    static String currentApiVersion() {
        return FrameworkBuildInfo.current().apiVersion().toString();
    }
}
