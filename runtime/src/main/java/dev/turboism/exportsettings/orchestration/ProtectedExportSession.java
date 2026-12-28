package dev.turboism.exportsettings.orchestration;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.ProtectedExportHardeningPolicy;
import dev.turboism.exportsettings.ProtectedExportOrchestrator;
import dev.turboism.exportsettings.ProtectedExportOrchestrator.Phase;
import dev.turboism.exportsettings.ProtectedExportOrchestrator.Report;
import dev.turboism.exportsettings.ProtectedExportStaging;
import dev.turboism.exportsettings.ProtectedExportWatermarkLedger;
import dev.turboism.sdk.cubism.export.ProtectedExportCensus;
import dev.turboism.sdk.cubism.export.ProtectedExportPlan;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanner;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Mutable per-run protected-export session state machine; only the orchestrator worker mutates
 * phase fields after arming.
 *
 * @param <C> model census type owned by the orchestrator package
 * @param <T> preloaded texture page type owned by the orchestrator package
 * @param <H> hardening validation type owned by the orchestrator package
 */
public final class ProtectedExportSession<C, T, H> {
    public final long id;
    public final Object dialogOwner;
    public final Object document;
    public final Object modelSource;
    public final File sourceFile;
    public final long hostGeneration;
    public final ProtectedExportPlanner planner;
    public final ExportLifecycleCoordinator.Invocation exportInvocation;
    private final Path stagingRoot;
    private final Supplier<ExportLifecycleCoordinator> lifecycleCoordinatorSupplier;
    private final Consumer<Report> reporter;

    public final CountDownLatch completion = new CountDownLatch(1);
    public final CompletableFuture<Void> exportDone = new CompletableFuture<>();
    public final AtomicBoolean innerDialogSeen = new AtomicBoolean();
    public final AtomicBoolean aborted = new AtomicBoolean();
    public final AtomicBoolean chooserCancelled = new AtomicBoolean();
    public final AtomicBoolean redirectFired = new AtomicBoolean();
    public final AtomicReference<Object> innerDialogOwner = new AtomicReference<>();
    public final AtomicBoolean reportDelivered = new AtomicBoolean();
    public final ReentrantLock teardownLock = new ReentrantLock();

    public volatile Phase phase = Phase.ARMED;
    public volatile ProtectedExportCensus census;
    public volatile ProtectedExportPlan plan;
    public volatile SourceFileMetadata sourceMetadata;
    public volatile String sourceSha256;
    public volatile String modelGuid;
    public volatile Instant exportedAt;
    public volatile ProtectedExportWatermarkLedger.Entry pendingWatermarkEntry;
    public volatile ProtectedExportHardeningPolicy hardeningPolicy = ProtectedExportHardeningPolicy.BASELINE;
    public volatile boolean usesExtendedInterpolation;
    public volatile List<String> flattenedDeformerGuids = List.of();
    public volatile boolean allowSurvivingDeformers;
    public volatile H hardeningValidation;
    public volatile boolean originalModified;
    public volatile String originalUndoSignature;
    public volatile String originalSelectionSignature;
    public volatile Path stagingDir;
    public volatile File copyFile;
    public volatile Object copyDocument;
    public volatile Object copyModelSource;
    public volatile Object copyModelInstance;
    public volatile C originalCensus;
    public volatile C censusBefore;
    public volatile File realPick;
    public volatile File stagedPick;
    public volatile CubismMocExport inMemoryExport;
    public volatile List<T> stagedTexturePages = List.of();
    public volatile List<String> stagedPaths = List.of();
    public volatile List<Path> stagedFiles = List.of();
    public volatile Set<String> expectedDrawableIds = Set.of();
    public volatile ProtectedExportStaging.BehaviorSnapshot originalBehavior;
    public volatile ProtectedExportStaging.BehaviorSnapshot behavior;
    public volatile Map<String, ProtectedExportStaging.ParameterExpectation> expectedParameters = Map.of();
    public volatile Map<String, ProtectedExportStaging.ParameterExpectation> stagedParameters = Map.of();
    public volatile Set<String> expectedPartIds = Set.of();
    public volatile Set<String> expectedGlueIds = Set.of();
    public volatile List<ProtectedExportStaging.PhysicsSettingExpectation> expectedPhysicsSettings = List.of();
    public volatile List<String> expectedPhysicsSet = List.of();
    public volatile List<Path> publishedFiles = List.of();
    public volatile boolean originalRestored;
    public volatile List<String> cleanupErrors = List.of();

    public final StringBuilder flattenDiag = new StringBuilder(4096);

    private final ReentrantLock lifecycleWaitLock = new ReentrantLock();
    private final Condition lifecycleWaitChanged = lifecycleWaitLock.newCondition();
    private long lifecycleSignalSequence;

    public volatile Report pendingReport;

    /**
     * Creates a newly armed session.
     *
     * @param id monotonic session identifier
     * @param dialogOwner confirmed outer dialog owner
     * @param document authoring document object
     * @param modelSource authoring model source object
     * @param sourceFile authoring source file on disk
     * @param hostGeneration host generation counter at arming time
     * @param planner contributed export planner
     * @param exportInvocation optional export lifecycle invocation
     * @param stagingRoot fallback staging root directory
     * @param lifecycleCoordinatorSupplier supplier of the optional export lifecycle coordinator
     * @param reporter terminal report consumer
     */
    public ProtectedExportSession(
            final long id,
            final Object dialogOwner,
            final Object document,
            final Object modelSource,
            final File sourceFile,
            final long hostGeneration,
            final ProtectedExportPlanner planner,
            final ExportLifecycleCoordinator.Invocation exportInvocation,
            final Path stagingRoot,
            final H initialHardeningValidation,
            final Supplier<ExportLifecycleCoordinator> lifecycleCoordinatorSupplier,
            final Consumer<Report> reporter) {
        this.id = id;
        this.dialogOwner = dialogOwner;
        this.document = document;
        this.modelSource = modelSource;
        this.sourceFile = sourceFile;
        this.hostGeneration = hostGeneration;
        this.planner = planner;
        this.exportInvocation = exportInvocation;
        this.stagingRoot = stagingRoot;
        this.hardeningValidation = initialHardeningValidation;
        this.lifecycleCoordinatorSupplier = lifecycleCoordinatorSupplier;
        this.reporter = reporter;
    }

    /**
     * Resolves the staged file target corresponding to {@code realPick}.
     *
     * @param realPick user-selected destination file
     * @return staged destination file under the session staging directory
     */
    public File stagingPick(final File realPick) {
        final Path dir = stagingDir == null ? stagingRoot : stagingDir;
        return dir.resolve(realPick.getName()).toFile();
    }

    /** Records a terminal report without diagnostic detail. */
    public void report(final Phase reached, final boolean published, final String failureKey) {
        report(reached, published, failureKey, null);
    }

    /** Records a terminal report to be delivered after teardown completes. */
    public void report(
            final Phase reached, final boolean published, final String failureKey, final String failureDetail) {
        phase = reached;
        pendingReport = new Report(id, reached, published, failureKey, publishedFiles, failureDetail, false, List.of());
    }

    /** Delivers the pending report with verified restoration and cleanup outcomes attached. */
    public void deliverReport() {
        final Report pending = pendingReport;
        if (pending == null) {
            return;
        }
        pendingReport = null;
        final Report report = new Report(
                pending.sessionId(),
                pending.reached(),
                pending.published(),
                pending.failureKey(),
                pending.publishedFiles(),
                pending.failureDetail(),
                originalRestored,
                cleanupErrors);
        reportDelivered.set(true);
        final ExportLifecycleCoordinator coordinator = lifecycleCoordinatorSupplier.get();
        if (coordinator != null && exportInvocation != null) {
            final Optional<String> targetName = ExportLifecycleCoordinator.sanitizeTargetName(realPick);
            if (report.published()) {
                coordinator.complete(exportInvocation, true, Optional.empty(), targetName);
            } else {
                final String failureKey = report.failureKey() != null ? report.failureKey() : "protected-export.failed";
                final String summary = report.failureDetail() != null
                                && !report.failureDetail().isBlank()
                        ? failureKey + ": " + report.failureDetail()
                        : failureKey;
                coordinator.complete(exportInvocation, false, Optional.of(summary), targetName);
            }
        }
        try {
            reporter.accept(report);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Reporting must never disturb session teardown.
        }
    }

    /** Records a failure or cancellation without diagnostic detail. */
    public void fail(final String failureKey) {
        fail(failureKey, null);
    }

    /** Records a failure or cancellation with optional diagnostic detail. */
    public void fail(final String failureKey, final String failureDetail) {
        report(
                ProtectedExportOrchestrator.EXPORT_CANCELLED_KEY.equals(failureKey) ? Phase.CANCELLED : Phase.FAILED,
                false,
                failureKey,
                failureDetail);
    }

    /** Returns the current document lifecycle signal sequence number. */
    public long lifecycleSignalSequence() {
        lifecycleWaitLock.lock();
        try {
            return lifecycleSignalSequence;
        } finally {
            lifecycleWaitLock.unlock();
        }
    }

    /** Wakes any thread waiting on a document lifecycle transition. */
    public void signalLifecycleWait() {
        lifecycleWaitLock.lock();
        try {
            lifecycleSignalSequence++;
            lifecycleWaitChanged.signalAll();
        } finally {
            lifecycleWaitLock.unlock();
        }
    }

    /**
     * Waits event-driven for a document lifecycle signal beyond {@code observedSequence}.
     *
     * @param observedSequence sequence number observed before the condition check
     * @param remainingNanos maximum wait duration in nanoseconds
     * @param cleanupContext {@code true} during teardown where aborts and interrupts are tolerated
     * @return {@code true} if signalled or aborted, {@code false} on timeout
     * @throws InterruptedException if interrupted outside cleanup context
     */
    public boolean awaitLifecycleSignal(
            final long observedSequence, final long remainingNanos, final boolean cleanupContext)
            throws InterruptedException {
        final long deadline = System.nanoTime() + remainingNanos;
        boolean interrupted = false;
        lifecycleWaitLock.lock();
        try {
            while (lifecycleSignalSequence == observedSequence && (cleanupContext || !aborted.get())) {
                final long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    return false;
                }
                try {
                    lifecycleWaitChanged.awaitNanos(remaining);
                } catch (InterruptedException wake) {
                    if (!cleanupContext) {
                        throw wake;
                    }
                    interrupted = true;
                }
            }
            return true;
        } finally {
            lifecycleWaitLock.unlock();
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
