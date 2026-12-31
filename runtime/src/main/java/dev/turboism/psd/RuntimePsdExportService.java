package dev.turboism.psd;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.psd.PsdExportResult;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.task.PluginCompletionFuture;
import dev.turboism.task.RuntimePluginTaskScheduler;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Per-plugin, runtime-private service for exporting a raw image into a controlled PSD handle.
 *
 * <p>The worker owns the temporary path and is the only code that passes it to the internal
 * {@link PsdExportHost} port. No path, host object, or native result is exposed through the SDK.
 * A readable native export from a session-bound port ({@link PsdSessionBoundHost}) issues a
 * {@link RuntimePsdEditFile} handle with an initial baseline revision; an unreadable export, or a
 * port that cannot prove its session identity, stays failed and issues nothing.</p>
 */
public final class RuntimePsdExportService implements AutoCloseable {
    private static final String OPERATION = "model.textures.exportRawImagePsd";
    private static final String EXPORT_VETOED_STATUS = "EXPORT_VETOED";
    private static final String UNAVAILABLE_STATUS = "UNAVAILABLE";
    private static final int WORKER_COUNT = 1;
    private static final int QUEUE_CAPACITY = 8;
    private static final Pattern SAFE_STATUS = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    private final String pluginId;
    private final PermissionChecker permissionChecker;
    private final BooleanSupplier activeScope;
    private final Consumer<Runnable> continuationDispatcher;
    private final TemporaryFileFactory temporaryFileFactory;
    private final PsdEditRegistry registry = new PsdEditRegistry();
    private final PsdDefaultApplicationLauncher launcher;
    private final PsdWatchHub watchHub;
    private final PsdExportLifecyclePort exportLifecycle;
    private final RuntimeEventBroker eventBroker;
    private final PluginEventOwnerKey pluginEventOwner;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final ExecutorService executor;
    private final List<RuntimePsdEditFile> handles = new ArrayList<>();

    /**
     * Creates the service with the owning plugin task completion lane.
     *
     * @param pluginId the plugin id
     * @param permissionChecker the permission checker
     * @param activeScope the active scope
     * @param pluginTasks the plugin tasks
     */
    public RuntimePsdExportService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final RuntimePluginTaskScheduler pluginTasks) {
        this(pluginId, permissionChecker, activeScope, pluginTasks, null);
    }

    /**
     * Creates the service with the owning plugin task completion lane and export lifecycle port.
     *
     * @param pluginId owning plugin identifier
     * @param permissionChecker permission gate for model-read and file operations
     * @param activeScope supplier reporting whether the owning plugin scope is still active
     * @param pluginTasks owning plugin task completion scheduler
     * @param exportLifecycle optional export lifecycle port for four-phase publication
     */
    public RuntimePsdExportService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final RuntimePluginTaskScheduler pluginTasks,
            final PsdExportLifecyclePort exportLifecycle) {
        this(pluginId, permissionChecker, activeScope, pluginTasks, exportLifecycle, null, null);
    }

    /**
     * Creates the service with the owning plugin task completion lane, export lifecycle port, and
     * owner-isolated event broker for PSD save revision subscriptions.
     *
     * @param pluginId owning plugin identifier
     * @param permissionChecker permission gate for model-read and file operations
     * @param activeScope supplier reporting whether the owning plugin scope is still active
     * @param pluginTasks owning plugin task completion scheduler
     * @param exportLifecycle optional export lifecycle port for four-phase publication
     * @param eventBroker optional session event broker; falls back to
     *     {@link RuntimeEventBroker#synchronousOnly()} when null
     * @param pluginEventOwner optional plugin event owner key bound to {@code eventBroker}
     */
    public RuntimePsdExportService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final RuntimePluginTaskScheduler pluginTasks,
            final PsdExportLifecyclePort exportLifecycle,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey pluginEventOwner) {
        this(
                pluginId,
                permissionChecker,
                activeScope,
                Objects.requireNonNull(pluginTasks, "pluginTasks")::dispatchContinuation,
                PsdTemporaryFile::create,
                PsdDefaultApplicationLauncher.system(),
                new PsdWatchHub(pluginId),
                exportLifecycle,
                eventBroker,
                pluginEventOwner);
    }

    /** Test-only composition seam; it does not change the production queue or lifecycle policy. */
    RuntimePsdExportService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final Consumer<Runnable> continuationDispatcher,
            final TemporaryFileFactory temporaryFileFactory,
            final PsdDefaultApplicationLauncher launcher) {
        this(
                pluginId,
                permissionChecker,
                activeScope,
                continuationDispatcher,
                temporaryFileFactory,
                launcher,
                new PsdWatchHub(pluginId),
                null);
    }

    /** Test-only composition seam allowing deterministic WatchHub injection. */
    RuntimePsdExportService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final Consumer<Runnable> continuationDispatcher,
            final TemporaryFileFactory temporaryFileFactory,
            final PsdDefaultApplicationLauncher launcher,
            final PsdWatchHub watchHub) {
        this(
                pluginId,
                permissionChecker,
                activeScope,
                continuationDispatcher,
                temporaryFileFactory,
                launcher,
                watchHub,
                null);
    }

    /** Test-only composition seam allowing deterministic WatchHub and export lifecycle port injection. */
    RuntimePsdExportService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final Consumer<Runnable> continuationDispatcher,
            final TemporaryFileFactory temporaryFileFactory,
            final PsdDefaultApplicationLauncher launcher,
            final PsdWatchHub watchHub,
            final PsdExportLifecyclePort exportLifecycle) {
        this(
                pluginId,
                permissionChecker,
                activeScope,
                continuationDispatcher,
                temporaryFileFactory,
                launcher,
                watchHub,
                exportLifecycle,
                null,
                null);
    }

    /** Test-only composition seam allowing WatchHub, lifecycle port, and event broker injection. */
    RuntimePsdExportService(
            final String pluginId,
            final PermissionChecker permissionChecker,
            final BooleanSupplier activeScope,
            final Consumer<Runnable> continuationDispatcher,
            final TemporaryFileFactory temporaryFileFactory,
            final PsdDefaultApplicationLauncher launcher,
            final PsdWatchHub watchHub,
            final PsdExportLifecyclePort exportLifecycle,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey pluginEventOwner) {
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.permissionChecker = Objects.requireNonNull(permissionChecker, "permissionChecker");
        this.activeScope = Objects.requireNonNull(activeScope, "activeScope");
        this.continuationDispatcher = Objects.requireNonNull(continuationDispatcher, "continuationDispatcher");
        this.temporaryFileFactory = Objects.requireNonNull(temporaryFileFactory, "temporaryFileFactory");
        this.launcher = Objects.requireNonNull(launcher, "launcher");
        this.watchHub = Objects.requireNonNull(watchHub, "watchHub");
        this.exportLifecycle = exportLifecycle;
        final RuntimeEventBroker resolvedBroker =
                eventBroker != null ? eventBroker : RuntimeEventBroker.synchronousOnly();
        this.eventBroker = resolvedBroker;
        this.pluginEventOwner = pluginEventOwner != null ? pluginEventOwner : resolvedBroker.pluginOwner(this.pluginId);
        this.executor =
                RuntimeThreads.fixedLane(WORKER_COUNT, QUEUE_CAPACITY, new PsdExportThreadFactory(this.pluginId));
    }

    /**
     * Schedules one observation-only export for the current model-bound host port.
     *
     * <p>Admission is non-blocking. Permission and scope checks are repeated before queueing,
     * inside the worker, from the native admission callback, and on the completion lane before
     * publication.</p>
     *
     * @param host the host
     * @param source the source
     * @return the export raw image psd
     */
    public CompletionStage<PsdExportResult> exportRawImagePsd(final PsdExportHost host, final RawImageId source) {
        final PsdExportHost exportHost = Objects.requireNonNull(host, "host");
        final RawImageId rawImage = Objects.requireNonNull(source, "source");
        final PluginCompletionFuture<PsdExportResult> completion =
                new PluginCompletionFuture<>(continuationDispatcher, this::acceptsContinuation);
        final AtomicBoolean settled = new AtomicBoolean(false);

        try {
            requireOperational();
            checkPermissions();
        } catch (CubismPermissionException denied) {
            settle(completion, settled, rejected(rawImage, "PERMISSION_DENIED", UNAVAILABLE_STATUS));
            return completion.stage();
        } catch (InactiveOperation inactiveOperation) {
            settle(completion, settled, unavailable(rawImage, "SERVICE_UNAVAILABLE", UNAVAILABLE_STATUS));
            return completion.stage();
        } catch (RuntimeException failure) {
            settle(completion, settled, failed(rawImage, "ADMISSION_FAILURE", UNAVAILABLE_STATUS, false, false));
            return completion.stage();
        }

        final boolean nestedExportScope = exportLifecycle != null && exportLifecycle.isActiveOnCurrentThread();
        try {
            executor.execute(() -> run(exportHost, rawImage, completion, settled, nestedExportScope));
        } catch (RejectedExecutionException rejected) {
            settle(completion, settled, rejected(rawImage, "QUEUE_REJECTED", UNAVAILABLE_STATUS));
        }
        return completion.stage();
    }

    /** The one registry that issues this plugin's PSD file handles and revisions. */
    PsdEditRegistry registry() {
        return registry;
    }

    /**
     * Closes this service without interrupting a native call or waiting for the worker to exit.
     * Queued work remains in the executor, but every queued/running operation fails its next
     * runtime admission check and performs no further native call.
     */
    @Override
    public void close() {
        if (active.compareAndSet(true, false)) {
            final List<RuntimePsdEditFile> issued;
            synchronized (handles) {
                issued = new ArrayList<>(handles);
                handles.clear();
            }
            // Revoking a handle stops its watcher and future admission without deleting any file.
            for (final RuntimePsdEditFile handle : issued) {
                handle.revokeInternal();
            }
            registry.close();
            executor.shutdown();
            watchHub.close();
        }
    }

    private void run(
            final PsdExportHost host,
            final RawImageId source,
            final PluginCompletionFuture<PsdExportResult> completion,
            final AtomicBoolean settled,
            final boolean nestedExportScope) {
        final ExecutionOutcome outcome = execute(host, source, nestedExportScope);
        settle(completion, settled, outcome.result(), outcome.pendingLifecycle());
    }

    private ExecutionOutcome execute(
            final PsdExportHost host, final RawImageId source, final boolean nestedExportScope) {
        try {
            requireOperational();
            checkPermissions();
        } catch (CubismPermissionException denied) {
            return ExecutionOutcome.withoutLifecycle(rejected(source, "PERMISSION_DENIED", UNAVAILABLE_STATUS));
        } catch (InactiveOperation inactiveOperation) {
            return ExecutionOutcome.withoutLifecycle(unavailable(source, "SERVICE_UNAVAILABLE", UNAVAILABLE_STATUS));
        } catch (RuntimeException failure) {
            return ExecutionOutcome.withoutLifecycle(
                    failed(source, "WORKER_ADMISSION_FAILURE", UNAVAILABLE_STATUS, false, false));
        }

        if (exportLifecycle == null || nestedExportScope || exportLifecycle.isActiveOnCurrentThread()) {
            return ExecutionOutcome.withoutLifecycle(
                    executeNativeExport(host, source, new AtomicReference<>(Optional.empty())));
        }
        final PsdExportLifecyclePort.Identity identity = resolveActiveIdentity();
        final ExportLifecycleEvent.Descriptor descriptor = new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.TEXTURE_PSD,
                ExportLifecycleEvent.Origin.SDK_PSD_EXPORT,
                identity.documentId(),
                identity.modelId(),
                Optional.empty(),
                Optional.of(OPERATION));
        final PsdExportLifecyclePort.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            return ExecutionOutcome.withoutLifecycle(rejected(source, EXPORT_VETOED_STATUS, UNAVAILABLE_STATUS));
        }
        final AtomicReference<Optional<String>> resolvedTargetName = new AtomicReference<>(Optional.empty());
        final PsdExportResult outcome;
        try {
            outcome = exportLifecycle.runWithinActiveScope(() -> executeNativeExport(host, source, resolvedTargetName));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            exportLifecycle.complete(
                    invocation, false, Optional.of(failure.getClass().getSimpleName()), resolvedTargetName.get());
            throw failure;
        }
        return new ExecutionOutcome(outcome, new PendingLifecycle(invocation, resolvedTargetName.get()));
    }

    private PsdExportResult executeNativeExport(
            final PsdExportHost host,
            final RawImageId source,
            final AtomicReference<Optional<String>> resolvedTargetName) {
        try {
            final PsdTemporaryFile temporary =
                    Objects.requireNonNull(temporaryFileFactory.create(), "temporaryFileFactory result");
            final Path destination = temporary.validatedPath();
            if (exportLifecycle != null) {
                resolvedTargetName.set(exportLifecycle.sanitizeTargetName(destination));
            }
            final PsdExportHost.Observation observation = host.exportPsdTo(source, destination, this::admitNative);
            requireOperational();
            checkPermissions();
            if (observation != null) {
                if (exportLifecycle != null) {
                    final Optional<String> sanitizedSourceName =
                            exportLifecycle.sanitizeTargetName(observation.sourceName());
                    if (sanitizedSourceName.isPresent()) {
                        resolvedTargetName.set(sanitizedSourceName);
                    }
                }
                if (observation.readable()) {
                    temporary.useSourceName(observation.sourceName());
                }
            }
            return issue(source, host, temporary, Objects.requireNonNull(observation, "native observation"));
        } catch (CubismPermissionException denied) {
            return rejected(source, "PERMISSION_DENIED", UNAVAILABLE_STATUS);
        } catch (InactiveOperation inactiveOperation) {
            return unavailable(source, "SERVICE_UNAVAILABLE", UNAVAILABLE_STATUS);
        } catch (IllegalStateException staleTarget) {
            return staleTarget(source);
        } catch (IOException temporaryFailure) {
            return failed(source, "TEMPORARY_FILE_FAILURE", UNAVAILABLE_STATUS, false, false);
        } catch (RuntimeException nativeFailure) {
            return failed(source, "NATIVE_FAILURE", UNAVAILABLE_STATUS, false, false);
        }
    }

    private PsdExportLifecyclePort.Identity resolveActiveIdentity() {
        if (exportLifecycle == null) {
            return PsdExportLifecyclePort.Identity.EMPTY;
        }
        try {
            final PsdExportLifecyclePort.Identity resolved = exportLifecycle.activeIdentity();
            return resolved == null ? PsdExportLifecyclePort.Identity.EMPTY : resolved;
        } catch (RuntimeException ignored) {
            return PsdExportLifecyclePort.Identity.EMPTY;
        }
    }

    private void admitNative() {
        requireOperational();
        checkPermissions();
    }

    private PsdExportResult issue(
            final RawImageId source,
            final PsdExportHost host,
            final PsdTemporaryFile allocation,
            final PsdExportHost.Observation observation) {
        final String nativeStatus = safeStatus(observation.nativeStatus());
        final String integrityStatus = safeStatus(observation.integrityStatus());
        if (UNAVAILABLE_STATUS.equals(nativeStatus)) {
            return unavailable(source, nativeStatus, integrityStatus);
        }
        if (!observation.readable()) {
            final String detail = observation
                    .failure()
                    .map(failure -> ";phase=" + safeStatus(failure.phase())
                            + ";category=" + safeStatus(failure.category())
                            + ";saveReturned=" + failure.saveReturned())
                    .orElse("");
            return new PsdExportResult(
                    PsdExportResult.Status.FAILED,
                    diagnostic(nativeStatus, integrityStatus, false, observation.structureMatches()) + detail,
                    source,
                    Optional.empty(),
                    Optional.empty());
        }
        if (!(host instanceof PsdSessionBoundHost bound)) {
            // Fail closed: without a runtime-issued session identity a handle could be replayed
            // across documents that share a model id.
            return failed(source, "EXPORTED_UNBOUND", integrityStatus, true, observation.structureMatches());
        }
        RuntimePsdEditFile file = null;
        try {
            final PsdEditRegistry.Binding binding =
                    new PsdEditRegistry.Binding(bound.sessionIdentity(), bound.generation());
            final PsdStableSnapshot.Snapshot baselineSnapshot = PsdStableSnapshot.capture(allocation);
            file = new RuntimePsdEditFile(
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
                    baselineSnapshot.sha256(),
                    baselineSnapshot.sourceMetadata(),
                    eventBroker,
                    pluginEventOwner);
            registry.register(binding, file, allocation);
            final PsdFileRevision baseline = registry.issueRevision(binding, file, baselineSnapshot);
            synchronized (handles) {
                handles.add(file);
            }
            file.beginWatching(baseline);
            return new PsdExportResult(
                    PsdExportResult.Status.EXPORTED,
                    diagnostic(nativeStatus, integrityStatus, true, observation.structureMatches()),
                    source,
                    Optional.of(file),
                    Optional.of(baseline));
        } catch (IOException | RuntimeException handleFailure) {
            if (file != null) {
                file.revokeInternal();
                synchronized (handles) {
                    handles.remove(file);
                }
            }
            return failed(source, "EXPORTED_HANDLE_FAILED", integrityStatus, true, observation.structureMatches());
        }
    }

    private void settle(
            final PluginCompletionFuture<PsdExportResult> completion,
            final AtomicBoolean settled,
            final PsdExportResult result) {
        settle(completion, settled, result, null);
    }

    private void settle(
            final PluginCompletionFuture<PsdExportResult> completion,
            final AtomicBoolean settled,
            final PsdExportResult result,
            final PendingLifecycle pendingLifecycle) {
        if (!settled.compareAndSet(false, true)) {
            return;
        }
        final Runnable publication = () -> {
            final PsdExportResult finalResult = revalidateBeforeCompletion(result);
            completeLifecycle(pendingLifecycle, finalResult);
            completion.settle(finalResult);
        };
        try {
            continuationDispatcher.accept(publication);
        } catch (RuntimeException dispatcherFailure) {
            // A scheduler may be closing concurrently. Do not leave the plugin stage pending;
            // the fallback still applies the same final scope/permission boundary.
            final PsdExportResult finalResult = revalidateBeforeCompletion(result);
            completeLifecycle(pendingLifecycle, finalResult);
            completion.settle(finalResult);
        }
    }

    private void completeLifecycle(final PendingLifecycle pendingLifecycle, final PsdExportResult finalResult) {
        if (exportLifecycle == null || pendingLifecycle == null || !pendingLifecycle.markCompleted()) {
            return;
        }
        final boolean succeeded = finalResult != null && finalResult.status() == PsdExportResult.Status.EXPORTED;
        final Optional<String> failureSummary = succeeded
                ? Optional.empty()
                : Optional.of(
                        finalResult == null
                                ? PsdExportResult.Status.FAILED.name()
                                : finalResult.status().name());
        exportLifecycle.complete(
                pendingLifecycle.invocation(), succeeded, failureSummary, pendingLifecycle.resolvedTargetName());
    }

    private PsdExportResult revalidateBeforeCompletion(final PsdExportResult result) {
        try {
            requireOperational();
            checkPermissions();
            return result;
        } catch (CubismPermissionException denied) {
            return rejected(result.source(), "PERMISSION_DENIED", UNAVAILABLE_STATUS);
        } catch (InactiveOperation inactiveOperation) {
            return unavailable(result.source(), "SERVICE_UNAVAILABLE", UNAVAILABLE_STATUS);
        } catch (RuntimeException failure) {
            return failed(result.source(), "COMPLETION_ADMISSION_FAILURE", UNAVAILABLE_STATUS, false, false);
        }
    }

    private boolean acceptsContinuation() {
        return active.get() && scopeIsActive();
    }

    private void requireOperational() {
        if (!active.get() || !scopeIsActive()) {
            throw new InactiveOperation();
        }
    }

    private boolean scopeIsActive() {
        try {
            return activeScope.getAsBoolean();
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private void checkPermissions() {
        permissionChecker.check(PermissionIds.TURBOISM_CUBISM_MODEL_READ, OPERATION);
        permissionChecker.check(PermissionIds.TURBOISM_FILE_WRITE, OPERATION);
        permissionChecker.check(PermissionIds.TURBOISM_FILE_READ, OPERATION);
    }

    private static PsdExportResult unavailable(
            final RawImageId source, final String nativeStatus, final String integrityStatus) {
        return result(PsdExportResult.Status.UNAVAILABLE, source, nativeStatus, integrityStatus, false, false);
    }

    private static PsdExportResult rejected(
            final RawImageId source, final String nativeStatus, final String integrityStatus) {
        return result(PsdExportResult.Status.REJECTED, source, nativeStatus, integrityStatus, false, false);
    }

    private static PsdExportResult staleTarget(final RawImageId source) {
        return result(PsdExportResult.Status.STALE_TARGET, source, "STALE_TARGET", UNAVAILABLE_STATUS, false, false);
    }

    private static PsdExportResult failed(
            final RawImageId source,
            final String nativeStatus,
            final String integrityStatus,
            final boolean readable,
            final boolean structureMatches) {
        return result(PsdExportResult.Status.FAILED, source, nativeStatus, integrityStatus, readable, structureMatches);
    }

    private static PsdExportResult result(
            final PsdExportResult.Status status,
            final RawImageId source,
            final String nativeStatus,
            final String integrityStatus,
            final boolean readable,
            final boolean structureMatches) {
        return new PsdExportResult(
                status,
                diagnostic(nativeStatus, integrityStatus, readable, structureMatches),
                source,
                Optional.empty(),
                Optional.empty());
    }

    private static String diagnostic(
            final String nativeStatus,
            final String integrityStatus,
            final boolean readable,
            final boolean structureMatches) {
        return "PSD_NATIVE_EXPORT;status=" + safeStatus(nativeStatus)
                + ";integrity=" + safeStatus(integrityStatus)
                + ";readable=" + readable
                + ";structure=" + structureMatches;
    }

    private static String safeStatus(final String value) {
        final String candidate = value == null ? "" : value;
        return SAFE_STATUS.matcher(candidate).matches() ? candidate : "UNKNOWN";
    }

    @FunctionalInterface
    interface TemporaryFileFactory {
        PsdTemporaryFile create() throws IOException;
    }

    private static final class PsdExportThreadFactory implements ThreadFactory {
        private final ThreadFactory delegate;

        private PsdExportThreadFactory(final String pluginId) {
            this.delegate = RuntimeThreads.daemonThreads(
                    "turboism.psd-export." + RuntimeThreads.sanitizeNameFragment(pluginId));
        }

        @Override
        public Thread newThread(final Runnable task) {
            return delegate.newThread(task);
        }
    }

    private record ExecutionOutcome(PsdExportResult result, PendingLifecycle pendingLifecycle) {
        private static ExecutionOutcome withoutLifecycle(final PsdExportResult result) {
            return new ExecutionOutcome(result, null);
        }
    }

    private static final class PendingLifecycle {
        private final PsdExportLifecyclePort.Invocation invocation;
        private final Optional<String> resolvedTargetName;
        private final AtomicBoolean completed = new AtomicBoolean(false);

        private PendingLifecycle(
                final PsdExportLifecyclePort.Invocation invocation, final Optional<String> resolvedTargetName) {
            this.invocation = invocation;
            this.resolvedTargetName = resolvedTargetName;
        }

        private PsdExportLifecyclePort.Invocation invocation() {
            return invocation;
        }

        private Optional<String> resolvedTargetName() {
            return resolvedTargetName;
        }

        private boolean markCompleted() {
            return completed.compareAndSet(false, true);
        }
    }

    private static final class InactiveOperation extends RuntimeException {
        private InactiveOperation() {
            super(null, null, false, false);
        }
    }
}
