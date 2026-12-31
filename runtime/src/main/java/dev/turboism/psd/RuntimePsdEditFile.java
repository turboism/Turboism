package dev.turboism.psd;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdFileOperationResult;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.task.PluginCompletionFuture;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Runtime-owned {@link PsdEditFile} handle for one exported raw image.
 *
 * <p>Every operation re-validates plugin ownership, the model-session binding and current
 * permissions through the owning registry and permission checker; the handle exposes no path,
 * command or byte access. Opening hands the already validated allocation to the operating system's
 * default application, subscriptions publish runtime-issued staged revisions, and {@link #stop()}
 * revokes admission without deleting any file or closing the external application.</p>
 *
 * <p>This class does not implement the filesystem watcher: the session coordinator observes the
 * allocation and calls {@link #publishStableSave(PsdStableSnapshot.Snapshot)} with a staged,
 * digest-verified snapshot on its own bounded worker lane.</p>
 */
final class RuntimePsdEditFile implements PsdEditFile {
    static final int MAX_SUBSCRIPTIONS = 8;
    static final String PLUGIN_LISTENER_OPERATION_ID = "cubism.psd.edit.observe";

    private static final String OPEN_OPERATION = "model.textures.psdFile.openInDefaultApplication";
    private static final String OBSERVE_OPERATION = "model.textures.psdFile.observeSaves";
    private static final String PUBLISH_OPERATION = "model.textures.psdFile.publishStableSave";

    private record PsdSaveRevisionEvent(RuntimePsdEditFile source, PsdFileRevision revision)
            implements EventBus.TurboismEvent {}

    private final String pluginId;
    private final PsdEditRegistry.Binding binding;
    private final PsdTemporaryFile allocation;
    private final PsdEditRegistry registry;
    private final PermissionChecker permissionChecker;
    private final BooleanSupplier activeScope;
    private final Consumer<Runnable> continuationDispatcher;
    private final Executor executor;
    private final PsdDefaultApplicationLauncher launcher;
    private final PsdWatchHub watchHub;
    private final String baselineDigest;
    private final PsdStableSnapshot.FileMetadata baselineMetadata;
    private final RuntimeEventBroker eventBroker;
    private final PluginEventOwnerKey pluginEventOwner;

    private final Object stateLock = new Object();
    private final List<Subscription> activeRegistrations = new ArrayList<>();
    private final ArrayDeque<PsdFileRevision> issuedRevisions = new ArrayDeque<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final CompletableFuture<Void> drained = new CompletableFuture<>();
    private PsdWatchHub.WatchRegistration watchRegistration;
    private boolean stopped;

    RuntimePsdEditFile(
            final String pluginId,
            final PsdEditRegistry.Binding binding,
            final PsdTemporaryFile allocation,
            final PsdEditRegistry registry,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final Consumer<Runnable> continuationDispatcher,
            final Executor executor,
            final PsdDefaultApplicationLauncher launcher,
            final PsdWatchHub watchHub,
            final String baselineDigest,
            final PsdStableSnapshot.FileMetadata baselineMetadata) {
        this(
                pluginId,
                binding,
                allocation,
                registry,
                permissionChecker,
                activeScope,
                continuationDispatcher,
                executor,
                launcher,
                watchHub,
                baselineDigest,
                baselineMetadata,
                null,
                null);
    }

    RuntimePsdEditFile(
            final String pluginId,
            final PsdEditRegistry.Binding binding,
            final PsdTemporaryFile allocation,
            final PsdEditRegistry registry,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final Consumer<Runnable> continuationDispatcher,
            final Executor executor,
            final PsdDefaultApplicationLauncher launcher,
            final PsdWatchHub watchHub,
            final String baselineDigest,
            final PsdStableSnapshot.FileMetadata baselineMetadata,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey pluginEventOwner) {
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.binding = Objects.requireNonNull(binding, "binding");
        this.allocation = Objects.requireNonNull(allocation, "allocation");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
        this.continuationDispatcher = Objects.requireNonNull(continuationDispatcher, "continuationDispatcher");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.launcher = Objects.requireNonNull(launcher, "launcher");
        this.watchHub = Objects.requireNonNull(watchHub, "watchHub");
        this.baselineDigest = requireDigest(baselineDigest);
        this.baselineMetadata = baselineMetadata;
        final RuntimeEventBroker resolvedBroker =
                eventBroker != null ? eventBroker : RuntimeEventBroker.synchronousOnly();
        this.eventBroker = resolvedBroker;
        this.pluginEventOwner = pluginEventOwner != null ? pluginEventOwner : resolvedBroker.pluginOwner(this.pluginId);
    }

    /**
     * Records the export baseline token so a later stable save can retire the superseded stage, then
     * registers the allocation's private directory with the shared watch hub. The baseline digest is
     * never reported as an external save.
     */
    void beginWatching(final PsdFileRevision baseline) throws IOException {
        synchronized (stateLock) {
            issuedRevisions.addLast(Objects.requireNonNull(baseline, "baseline"));
            if (stopped) {
                return;
            }
        }
        final PsdWatchHub.WatchRegistration registration =
                watchHub.register(allocation, baselineDigest, baselineMetadata, this::publishStableSave);
        boolean closeImmediately = false;
        synchronized (stateLock) {
            if (stopped) {
                closeImmediately = true;
            } else {
                watchRegistration = registration;
            }
        }
        if (closeImmediately) {
            registration.close();
        }
    }

    @Override
    public CompletionStage<PsdFileOperationResult> openInDefaultApplication() {
        return openInApplication("");
    }

    @Override
    public CompletionStage<PsdFileOperationResult> openInApplication(final String executablePath) {
        final String application =
                Objects.requireNonNull(executablePath, "executablePath").strip();
        final PluginCompletionFuture<PsdFileOperationResult> completion = completion();
        final AtomicBoolean settled = new AtomicBoolean(false);
        try {
            requireOperational();
            permissionChecker.check(PermissionIds.TURBOISM_PROCESS, OPEN_OPERATION);
            permissionChecker.check(PermissionIds.TURBOISM_FILE_READ, OPEN_OPERATION);
            final Path path = registry.requireFile(binding, this).validatedPath();
            inFlight.incrementAndGet();
            try {
                executor.execute(() -> open(completion, settled, path, application));
            } catch (RejectedExecutionException queueRejected) {
                endWork();
                settle(completion, settled, result(PsdFileOperationResult.Status.REJECTED, "PSD_OPEN;queue=rejected"));
            }
        } catch (CubismPermissionException denied) {
            settle(completion, settled, result(PsdFileOperationResult.Status.REJECTED, "PSD_OPEN;permission=denied"));
        } catch (IllegalStateException inactive) {
            settle(completion, settled, result(PsdFileOperationResult.Status.UNAVAILABLE, "PSD_OPEN;handle=inactive"));
        } catch (SecurityException foreign) {
            settle(
                    completion,
                    settled,
                    result(PsdFileOperationResult.Status.REJECTED, "PSD_OPEN;handle=foreign_or_revoked"));
        } catch (IOException invalidAllocation) {
            settle(completion, settled, result(PsdFileOperationResult.Status.FAILED, "PSD_OPEN;allocation=invalid"));
        }
        return completion.stage();
    }

    @Override
    public Registration observeSaves(final Consumer<PsdFileRevision> listener) {
        final Consumer<PsdFileRevision> target = Objects.requireNonNull(listener, "listener");
        synchronized (stateLock) {
            requireOperational();
            permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, OBSERVE_OPERATION);
            permissionChecker.check(PermissionIds.TURBOISM_FILE_READ, OBSERVE_OPERATION);
            permissionChecker.check(PermissionIds.TURBOISM_FILE_WRITE, OBSERVE_OPERATION);
            registry.requireFile(binding, this);
            if (activeRegistrations.size() >= MAX_SUBSCRIPTIONS) {
                throw new IllegalStateException("PSD subscription quota exceeded");
            }
            // Plugin-owned subscriptions are held solely by the broker's subscription registry so
            // closing either the returned Registration, revoking this handle, or closing the
            // broker Owner releases all strong references to the plugin listener immediately.
            final Registration brokerRegistration = eventBroker.subscribeInternal(
                    pluginEventOwner,
                    PsdSaveRevisionEvent.class,
                    EventPriority.NORMAL,
                    PLUGIN_LISTENER_OPERATION_ID,
                    event -> {
                        if (event.source() == this) {
                            target.accept(event.revision());
                        }
                    });
            final Subscription registration = new Subscription(brokerRegistration);
            activeRegistrations.add(registration);
            return registration;
        }
    }

    @Override
    public CompletionStage<PsdFileOperationResult> stop() {
        final PluginCompletionFuture<PsdFileOperationResult> completion = completion();
        final AtomicBoolean settled = new AtomicBoolean(false);
        revokeInternal();
        if (inFlight.get() == 0) {
            drained.complete(null);
        }
        drained.whenComplete((ignored, failure) -> settle(
                completion, settled, result(PsdFileOperationResult.Status.STOPPED, "PSD_STOP;inFlight=settled")));
        return completion.stage();
    }

    /** This handle's runtime session binding; never exposed through the SDK. */
    PsdEditRegistry.Binding binding() {
        return binding;
    }

    /** Runtime-owned teardown used by the issuing service; publishes no plugin result. */
    void revokeInternal() {
        registry.revoke(this);
        final PsdWatchHub.WatchRegistration registration;
        final List<Registration> toClose;
        synchronized (stateLock) {
            stopped = true;
            toClose = new ArrayList<>(activeRegistrations.size());
            for (final Subscription subscription : activeRegistrations) {
                toClose.add(subscription.brokerRegistration);
            }
            activeRegistrations.clear();
            registration = watchRegistration;
            watchRegistration = null;
        }
        for (final Registration brokerRegistration : toClose) {
            brokerRegistration.close();
        }
        if (registration != null) {
            registration.close();
        }
    }

    /**
     * Publishes one already staged stable save. Only the runtime coordinator calls this, on its own
     * serialized worker lane, after digest verification; a foreign or superseded request fails
     * closed instead of notifying subscribers.
     */
    void publishStableSave(final PsdStableSnapshot.Snapshot snapshot) throws IOException {
        final PsdFileRevision revision;
        synchronized (stateLock) {
            requireOperational();
            permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PUBLISH_OPERATION);
            permissionChecker.check(PermissionIds.TURBOISM_FILE_READ, PUBLISH_OPERATION);
            permissionChecker.check(PermissionIds.TURBOISM_FILE_WRITE, PUBLISH_OPERATION);
            Objects.requireNonNull(snapshot, "snapshot");
            while (issuedRevisions.size() >= PsdEditRegistry.MAX_REVISIONS_PER_HANDLE) {
                registry.retireRevision(binding, this, issuedRevisions.removeFirst());
            }
            revision = registry.issueRevision(binding, this, snapshot);
            issuedRevisions.addLast(revision);
        }
        deliver(revision);
    }

    private void open(
            final PluginCompletionFuture<PsdFileOperationResult> completion,
            final AtomicBoolean settled,
            final Path path,
            final String application) {
        try {
            requireOperational();
            permissionChecker.check(PermissionIds.TURBOISM_PROCESS, OPEN_OPERATION);
            permissionChecker.check(PermissionIds.TURBOISM_FILE_READ, OPEN_OPERATION);
            registry.requireFile(binding, this).validatedPath();
            launcher.launch(path, application);
            settle(completion, settled, result(PsdFileOperationResult.Status.OPENED, "PSD_OPEN;launch=accepted"));
        } catch (IOException | RuntimeException launchFailure) {
            RuntimeDiagnostics.warn(
                    "psd-edit",
                    "External PSD open failed ("
                            + (application.isBlank() ? "default-app" : "custom-app")
                            + "): "
                            + launchFailure.getClass().getSimpleName()
                            + ": "
                            + launchFailure.getMessage());
            settle(completion, settled, result(PsdFileOperationResult.Status.FAILED, "PSD_OPEN;launch=failed"));
        } finally {
            endWork();
        }
    }

    private void deliver(final PsdFileRevision revision) {
        synchronized (stateLock) {
            if (stopped || activeRegistrations.isEmpty()) {
                return;
            }
        }
        eventBroker.publishRuntime(new PsdSaveRevisionEvent(this, revision));
    }

    private void endWork() {
        if (inFlight.decrementAndGet() == 0 && drained.isDone() == false && stopped) {
            drained.complete(null);
        }
    }

    private void settle(
            final PluginCompletionFuture<PsdFileOperationResult> completion,
            final AtomicBoolean settled,
            final PsdFileOperationResult result) {
        if (!settled.compareAndSet(false, true)) return;
        final Runnable publication = () -> completion.settle(result);
        try {
            continuationDispatcher.accept(publication);
        } catch (RuntimeException dispatcherFailure) {
            completion.settle(result);
        }
    }

    private static String requireDigest(final String digest) {
        Objects.requireNonNull(digest, "digest");
        if (!digest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("baseline digest must be a lowercase SHA-256 digest");
        }
        return digest;
    }

    private PluginCompletionFuture<PsdFileOperationResult> completion() {
        return new PluginCompletionFuture<>(continuationDispatcher, this::scopeIsActive);
    }

    private void requireOperational() {
        if (stopped || !scopeIsActive()) {
            throw new IllegalStateException("PSD edit handle is stopped or its plugin scope is inactive");
        }
    }

    private boolean scopeIsActive() {
        try {
            return activeScope.getAsBoolean();
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private static PsdFileOperationResult result(final PsdFileOperationResult.Status status, final String diagnostic) {
        return new PsdFileOperationResult(status, diagnostic);
    }

    /** Removes exactly this subscription; it never revokes the handle or stops other subscribers. */
    private final class Subscription implements Registration {

        private final Registration brokerRegistration;

        private Subscription(final Registration brokerRegistration) {
            this.brokerRegistration = Objects.requireNonNull(brokerRegistration, "brokerRegistration");
        }

        @Override
        public void close() {
            final Registration toClose;
            synchronized (stateLock) {
                toClose = activeRegistrations.remove(this) ? brokerRegistration : null;
            }
            if (toClose != null) {
                toClose.close();
            }
        }
    }
}
