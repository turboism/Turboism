package dev.turboism.exportsettings.orchestration;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.watermark.OrchestrationHardeningPolicy;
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
 * @param <BS> behavior snapshot type owned by the orchestrator package
 * @param <PE> parameter expectation type owned by the orchestrator package
 * @param <PS> physics setting expectation type owned by the orchestrator package
 */
public final class ProtectedExportSession<C, T, H, BS, PE, PS> {
    /** Monotonic session identifier. */
    public final long id;

    /** Confirmed outer export settings dialog owner. */
    public final Object dialogOwner;

    /** Original authoring document object. */
    public final Object document;

    /** Original authoring model source object. */
    public final Object modelSource;

    /** Authoring source file on disk. */
    public final File sourceFile;

    /** Host generation counter captured at arming time. */
    public final long hostGeneration;

    /** Contributed export planner for this session. */
    public final ProtectedExportPlanner planner;

    /** Optional export lifecycle invocation tracking handle. */
    public final ExportLifecycleCoordinator.Invocation exportInvocation;

    private final Path stagingRoot;
    private final Supplier<ExportLifecycleCoordinator> lifecycleCoordinatorSupplier;
    private final Consumer<OrchestrationReport> reporter;

    /** Latch released once native export staging completes. */
    public final CountDownLatch completion = new CountDownLatch(1);

    /** Future completed when the EDT native export invocation finishes. */
    public final CompletableFuture<Void> exportDone = new CompletableFuture<>();

    /** Flag indicating whether the suppressed inner settings dialog was observed. */
    public final AtomicBoolean innerDialogSeen = new AtomicBoolean();

    /** Flag indicating whether the session was aborted. */
    public final AtomicBoolean aborted = new AtomicBoolean();

    /** Flag indicating whether the user cancelled the destination chooser. */
    public final AtomicBoolean chooserCancelled = new AtomicBoolean();

    /** Flag indicating whether the native chooser redirect fired. */
    public final AtomicBoolean redirectFired = new AtomicBoolean();

    /** Reference to the suppressed inner dialog owner, if observed. */
    public final AtomicReference<Object> innerDialogOwner = new AtomicReference<>();

    /** Flag indicating whether the terminal report has been delivered. */
    public final AtomicBoolean reportDelivered = new AtomicBoolean();

    /** Lock serializing worker teardown and fallback teardown. */
    public final ReentrantLock teardownLock = new ReentrantLock();

    /** Current orchestration phase reached by this session. */
    public volatile OrchestrationPhase phase = OrchestrationPhase.ARMED;

    /** Public SDK census snapshot built during preflight. */
    public volatile ProtectedExportCensus census;

    /** Admitted protected export plan for this session. */
    public volatile ProtectedExportPlan plan;

    /** Source file size/mtime metadata captured during preflight. */
    public volatile SourceFileMetadata sourceMetadata;

    /** Source file SHA-256 fallback seed when model GUID is absent. */
    public volatile String sourceSha256;

    /** Model source GUID captured during preflight. */
    public volatile String modelGuid;

    /** Timestamp recorded when preflight started. */
    public volatile Instant exportedAt;

    /** Pending watermark ledger entry to record after publication. */
    public volatile Object pendingWatermarkEntry;

    /** Effective hardening and watermark policy for this session. */
    public volatile OrchestrationHardeningPolicy hardeningPolicy;

    /** Whether the source model uses extended interpolation. */
    public volatile boolean usesExtendedInterpolation;

    /** GUIDs of deformers flattened during this session. */
    public volatile List<String> flattenedDeformerGuids = List.of();

    /** Whether hybrid deformer mode permits surviving deformers. */
    public volatile boolean allowSurvivingDeformers;

    /** Post-export hardening validation outcome. */
    public volatile H hardeningValidation;

    /** Authoring document modified flag captured before mutation. */
    public volatile boolean originalModified;

    /** Authoring document undo stack signature captured before mutation. */
    public volatile String originalUndoSignature;

    /** Authoring document selection signature captured before mutation. */
    public volatile String originalSelectionSignature;

    /** Session-owned temporary staging directory. */
    public volatile Path stagingDir;

    /** Disposable copy file written inside {@link #stagingDir}. */
    public volatile File copyFile;

    /** Open disposable copy document handle. */
    public volatile Object copyDocument;

    /** Disposable copy model source handle. */
    public volatile Object copyModelSource;

    /** Disposable copy live model instance handle. */
    public volatile Object copyModelInstance;

    /** Internal census snapshot of the original authoring model. */
    public volatile C originalCensus;

    /** Internal census snapshot of the bound disposable copy before mutation. */
    public volatile C censusBefore;

    /** Real destination file selected by the user. */
    public volatile File realPick;

    /** Redirected staging target file corresponding to {@link #realPick}. */
    public volatile File stagedPick;

    /** Extracted in-memory MOC export bundle awaiting staging. */
    public volatile CubismMocExport inMemoryExport;

    /** Preloaded texture pages staged from an in-memory export. */
    public volatile List<T> stagedTexturePages = List.of();

    /** Relative/absolute paths reported by the native export driver. */
    public volatile List<String> stagedPaths = List.of();

    /** Validated staged file paths ready for publication. */
    public volatile List<Path> stagedFiles = List.of();

    /** Expected drawable IDs after obfuscation. */
    public volatile Set<String> expectedDrawableIds = Set.of();

    /** Pre-mutation behavior snapshot captured on the disposable copy. */
    public volatile BS originalBehavior;

    /** Post-mutation behavior snapshot captured on the disposable copy. */
    public volatile BS behavior;

    /** Expected parameter definitions captured before mutation. */
    public volatile Map<String, PE> expectedParameters = Map.of();

    /** Expected parameter definitions after obfuscation. */
    public volatile Map<String, PE> stagedParameters = Map.of();

    /** Expected Part IDs captured before mutation. */
    public volatile Set<String> expectedPartIds = Set.of();

    /** Expected Glue IDs captured before mutation. */
    public volatile Set<String> expectedGlueIds = Set.of();

    /** Expected physics settings after obfuscation. */
    public volatile List<PS> expectedPhysicsSettings = List.of();

    /** Expected physics setting identifiers. */
    public volatile List<String> expectedPhysicsSet = List.of();

    /** Published artifact paths written to the real destination. */
    public volatile List<Path> publishedFiles = List.of();

    /** Whether post-session verification confirmed original document restoration. */
    public volatile boolean originalRestored;

    /** Cleanup errors recorded during teardown. */
    public volatile List<String> cleanupErrors = List.of();

    /** Bounded diagnostic buffer collecting deformer-flattening trace entries. */
    public final StringBuilder flattenDiag = new StringBuilder(4096);

    private final ReentrantLock lifecycleWaitLock = new ReentrantLock();
    private final Condition lifecycleWaitChanged = lifecycleWaitLock.newCondition();
    private long lifecycleSignalSequence;

    /** Terminal report queued for delivery after teardown completes. */
    public volatile OrchestrationReport pendingReport;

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
     * @param initialHardeningPolicy baseline hardening policy before preflight refresh
     * @param initialHardeningValidation initial hardening validation state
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
            final OrchestrationHardeningPolicy initialHardeningPolicy,
            final H initialHardeningValidation,
            final Supplier<ExportLifecycleCoordinator> lifecycleCoordinatorSupplier,
            final Consumer<OrchestrationReport> reporter) {
        this.id = id;
        this.dialogOwner = dialogOwner;
        this.document = document;
        this.modelSource = modelSource;
        this.sourceFile = sourceFile;
        this.hostGeneration = hostGeneration;
        this.planner = planner;
        this.exportInvocation = exportInvocation;
        this.stagingRoot = stagingRoot;
        this.hardeningPolicy = initialHardeningPolicy;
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

    /**
     * Records a terminal report without diagnostic detail.
     *
     * @param reached furthest phase reached
     * @param published whether validated output was published
     * @param failureKey bounded failure key, or {@code null} on success
     */
    public void report(final OrchestrationPhase reached, final boolean published, final String failureKey) {
        report(reached, published, failureKey, null);
    }

    /**
     * Records a terminal report to be delivered after teardown completes.
     *
     * @param reached furthest phase reached
     * @param published whether validated output was published
     * @param failureKey bounded failure key, or {@code null} on success
     * @param failureDetail optional bounded diagnostic detail
     */
    public void report(
            final OrchestrationPhase reached,
            final boolean published,
            final String failureKey,
            final String failureDetail) {
        phase = reached;
        pendingReport = new OrchestrationReport(
                id, reached, published, failureKey, publishedFiles, failureDetail, false, List.of());
    }

    /** Delivers the pending report with verified restoration and cleanup outcomes attached. */
    public void deliverReport() {
        final OrchestrationReport pending = pendingReport;
        if (pending == null) {
            return;
        }
        pendingReport = null;
        final OrchestrationReport report = new OrchestrationReport(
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

    /**
     * Records a failure or cancellation without diagnostic detail.
     *
     * @param failureKey bounded failure key
     */
    public void fail(final String failureKey) {
        fail(failureKey, null);
    }

    /**
     * Records a failure or cancellation with optional diagnostic detail.
     *
     * @param failureKey bounded failure key
     * @param failureDetail optional bounded diagnostic detail
     */
    public void fail(final String failureKey, final String failureDetail) {
        report(
                ProtectedExportFailureKeys.EXPORT_CANCELLED_KEY.equals(failureKey)
                        ? OrchestrationPhase.CANCELLED
                        : OrchestrationPhase.FAILED,
                false,
                failureKey,
                failureDetail);
    }

    /**
     * Returns the current document lifecycle signal sequence number.
     *
     * @return monotonic lifecycle signal sequence counter
     */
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
