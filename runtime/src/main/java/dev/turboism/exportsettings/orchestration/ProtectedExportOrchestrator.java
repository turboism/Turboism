package dev.turboism.exportsettings.orchestration;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.watermark.HardeningParameterExpectation;
import dev.turboism.exportsettings.watermark.ProtectedExportHardeningPolicy;
import dev.turboism.exportsettings.watermark.ProtectedExportTexturePage;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermarkLedger;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermarkPromptContract;
import dev.turboism.exportsettings.watermark.ProtectedExportWatermarkTemplate;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanner;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Armed-session orchestrator for protected export (approved F+S1 design).
 *
 * <p>Threading model:</p>
 * <ul>
 *   <li>{@link #requestExport} runs on the EDT inside the outer dialog's decide gate. It
 *       only admits or refuses: capture the dialog-bound model source, arm a session,
 *       and hand off to the orchestrator worker. The outer decide vetoes either way.</li>
 *   <li>The worker thread performs every phase, marshalling each host-object access onto
 *   the EDT through {@link EdtDispatcher}. Open/close and the inner export are driven on
 *   the EDT; the worker polls for native completion.</li>
 *   <li>During the bounded re-drive window the native settings dialog shows no
 *       contributed option (suppression), the native chooser pick is redirected to
 *       task-owned staging, and the worker callback delivers the staged output
 *       inventory.</li>
 * </ul>
 *
 * <p>Every failure rejects the run, restores the original session when bound, and
 * removes task-owned files. The user's real destination is never touched until staged
 * output validates and the original session verifies restored.</p>
 */
public final class ProtectedExportOrchestrator implements AutoCloseable {

    /** Bounded failure identities reported per run. */
    public static final String NOT_ADMITTED_KEY = ProtectedExportFailureKeys.NOT_ADMITTED_KEY;

    /** Preflight failed key. */
    public static final String PREFLIGHT_FAILED_KEY = ProtectedExportFailureKeys.PREFLIGHT_FAILED_KEY;
    /** Bind failed key. */
    public static final String BIND_FAILED_KEY = ProtectedExportFailureKeys.BIND_FAILED_KEY;
    /** Flatten failed key. */
    public static final String FLATTEN_FAILED_KEY = ProtectedExportFailureKeys.FLATTEN_FAILED_KEY;
    /** Obfuscate failed key. */
    public static final String OBFUSCATE_FAILED_KEY = ProtectedExportFailureKeys.OBFUSCATE_FAILED_KEY;
    /** Behavior capture failed key. */
    public static final String BEHAVIOR_CAPTURE_FAILED_KEY = ProtectedExportFailureKeys.BEHAVIOR_CAPTURE_FAILED_KEY;
    /** Behavior mismatch key. */
    public static final String BEHAVIOR_MISMATCH_KEY = ProtectedExportFailureKeys.BEHAVIOR_MISMATCH_KEY;
    /** Export cancelled key. */
    public static final String EXPORT_CANCELLED_KEY = ProtectedExportFailureKeys.EXPORT_CANCELLED_KEY;
    /** Export failed key. */
    public static final String EXPORT_FAILED_KEY = ProtectedExportFailureKeys.EXPORT_FAILED_KEY;
    /** Revoked key. */
    public static final String REVOKED_KEY = ProtectedExportFailureKeys.REVOKED_KEY;
    /** Export timeout key. */
    public static final String EXPORT_TIMEOUT_KEY = ProtectedExportFailureKeys.EXPORT_TIMEOUT_KEY;
    /** Post-export artifact hardening or watermarking failed before validation. */
    public static final String HARDEN_FAILED_KEY = ProtectedExportFailureKeys.HARDEN_FAILED_KEY;

    /** Validation failed key. */
    public static final String VALIDATION_FAILED_KEY = ProtectedExportFailureKeys.VALIDATION_FAILED_KEY;
    /** Restore failed key. */
    public static final String RESTORE_FAILED_KEY = ProtectedExportFailureKeys.RESTORE_FAILED_KEY;
    /** Publish failed key. */
    public static final String PUBLISH_FAILED_KEY = ProtectedExportFailureKeys.PUBLISH_FAILED_KEY;

    /** EDT marshalling seam; production wraps SwingUtilities, tests run inline. */
    public interface EdtDispatcher extends OrchestrationEdtDispatcher {
        /**
         * Runs {@code action} on the EDT and returns its result, blocking the caller.
         *
         * @param <T> the element or value type
         * @param action the action
         * @return the call
         * @throws java.lang.Exception if an error occurs
         */
        @Override
        <T> T call(Callable<T> action) throws Exception;

        /**
         * Posts {@code task} to the EDT without blocking the caller.
         *
         * @param task the task
         */
        @Override
        void submit(Runnable task);
    }

    /** Optional per-export prompt seam collecting session-scoped watermark metadata. */
    @FunctionalInterface
    public interface WatermarkPrompt {
        /**
         * Prompts the creator and returns confirmed metadata, or empty when cancelled.
         *
         * @param request the request
         * @return the prompt
         */
        Optional<ProtectedExportWatermarkPromptContract.WatermarkInput> prompt(
                ProtectedExportWatermarkPromptContract.PromptRequest request);
    }

    /** Private local sink recording non-secret forensic watermark metadata after publication. */
    @FunctionalInterface
    public interface WatermarkLedgerSink {
        /**
         * Persists one published watermark entry to the local plugin ledger.
         *
         * @param entry the entry
         */
        void record(ProtectedExportWatermarkLedger.Entry entry);
    }

    /**
     * Subscription seam for host project/document lifecycle transitions used to wake
     * document-bind and copy-close waits without polling.
     */
    @FunctionalInterface
    public interface DocumentLifecycleSubscription extends OrchestrationDocumentSubscription {
        /**
         * Subscribes {@code onLifecycleEvent} until the returned handle is closed.
         *
         * @param onLifecycleEvent callback invoked whenever a document lifecycle event occurs
         * @return handle that unsubscribes when closed
         */
        @Override
        AutoCloseable subscribe(Runnable onLifecycleEvent);
    }

    /** Session-phase trace for diagnostics and the fault-injection matrix. */
    public enum Phase {
        /** Armed. */
        ARMED,
        /** Preflighted. */
        PREFLIGHTED,
        /** Copy bound. */
        COPY_BOUND,
        /** Source behavior captured. */
        SOURCE_BEHAVIOR_CAPTURED,
        /** Flattened. */
        FLATTENED,
        /** Obfuscated. */
        OBFUSCATED,
        /** Behavior captured. */
        BEHAVIOR_CAPTURED,
        /** Behavior compared. */
        BEHAVIOR_COMPARED,
        /** Export driven. */
        EXPORT_DRIVEN,
        /** Staged. */
        STAGED,
        /** Hardened. */
        HARDENED,
        /** Validated. */
        VALIDATED,
        /** Restored. */
        RESTORED,
        /** Published. */
        PUBLISHED,
        /** Cancelled. */
        CANCELLED,
        /** Failed. */
        FAILED
    }

    /**
     * Terminal report for one armed session.
     *
     * <p>{@code originalRestored} is only {@code true} when the post-session check
     * verified the original document active again with every snapshotted invariant
     * intact; {@code cleanupErrors} lists every cleanup step that failed (empty means
     * task-owned state is verifiably gone). A terminal {@code PUBLISHED},
     * {@code FAILED} or {@code CANCELLED} phase never implies either by itself.</p>
     *
     * @param sessionId the session id
     * @param reached the reached
     * @param published whether published is enabled
     * @param failureKey the failure key
     * @param publishedFiles the published files
     * @param failureDetail the failure detail
     * @param originalRestored whether original restored is enabled
     * @param cleanupErrors the cleanup errors
     */
    public record Report(
            long sessionId,
            Phase reached,
            boolean published,
            String failureKey,
            List<Path> publishedFiles,
            String failureDetail,
            boolean originalRestored,
            List<String> cleanupErrors) {
        /**
         * Whether task-owned state was verifiably removed without error.
         *
         * @return {@code true} if cleaned up succeeds
         */
        public boolean cleanedUp() {
            return cleanupErrors.isEmpty();
        }
    }

    private final ProtectedExportHostPort host;
    /** Identity census and post-mutation drift verification for every armed session. */
    private final ProtectedExportModelCensus modelCensus;

    private final ProtectedExportStaging staging;
    private final Path stagingRoot;
    private final Supplier<Optional<String>> orchestrationOwner;
    private final String orchestratedOptionId;
    private final BooleanSupplier redirectSeamInstalled;
    private final BooleanSupplier optionBindingLive;
    private final LongSupplier hostGeneration;
    private final EdtDispatcher edt;
    private final Consumer<Report> reporter;
    private final Supplier<ProtectedExportHardeningPolicy> hardeningPolicySupplier;
    /**
     * User-visible sink for pre-arm refusals. A refused {@link #requestExport} names the
     * bounded gate it stopped at; the default sink is a no-op so the orchestrator stays
     * inert without a product surface.
     */
    private volatile BiConsumer<String, String> refusalReporter = (key, detail) -> {};

    /** Default maximum number of ArtMeshes rewritten per EDT chunk during obfuscation. */
    static final int DEFAULT_OBFUSCATE_CHUNK_SIZE = 64;

    /** Default maximum number of behavior samples evaluated per EDT chunk during capture. */
    static final int DEFAULT_BEHAVIOR_SAMPLE_CHUNK_SIZE = 8;

    private final ProtectedExportSessionGuards guards;
    private final ProtectedExportBehaviorCoordinator<
                    ProtectedExportStaging.BehaviorSnapshot, HardeningParameterExpectation>
            behaviorCoordinator;
    private final ProtectedExportRestoreCoordinator restoreCoordinator;
    private final ProtectedExportPreflightCoordinator<
                    ProtectedExportModelCensus.ModelCensus,
                    ProtectedExportTexturePage,
                    ProtectedExportStaging.HardeningValidation,
                    ProtectedExportStaging.BehaviorSnapshot,
                    HardeningParameterExpectation,
                    ProtectedExportStaging.PhysicsSettingExpectation>
            preflightCoordinator;
    private final ProtectedExportFlattenObfuscateCoordinator flattenObfuscateCoordinator;
    private final ProtectedExportPipelineRunner pipelineRunner;
    private final ProtectedExportDriverCoordinator<ProtectedExportTexturePage> driverCoordinator;
    private final ExecutorService worker;
    private final AtomicLong sessionIds = new AtomicLong();
    private final AtomicReference<
                    ProtectedExportSession<
                            ProtectedExportModelCensus.ModelCensus,
                            ProtectedExportTexturePage,
                            ProtectedExportStaging.HardeningValidation,
                            ProtectedExportStaging.BehaviorSnapshot,
                            HardeningParameterExpectation,
                            ProtectedExportStaging.PhysicsSettingExpectation>>
            armed = new AtomicReference<>();
    /** Hot only while our own native re-drive executes on the EDT. */
    private final AtomicBoolean exportWindow = new AtomicBoolean();

    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile ProtectedExportStaging.BehaviorSnapshot lastCapturedBehavior;
    private volatile boolean retainLastCapturedBehaviorForTest;

    /**
     * Constructs an orchestrator using the baseline (pre-hardening) policy.
     *
     * @param host the host
     * @param staging the staging
     * @param stagingRoot the staging root
     * @param orchestrationOwner the orchestration owner
     * @param orchestratedOptionId the orchestrated option id
     * @param redirectSeamInstalled the redirect seam installed
     * @param optionBindingLive the option binding live
     * @param hostGeneration the host generation
     * @param edt the edt
     * @param reporter the reporter
     * @param bindTimeoutMillis the bind timeout millis
     * @param exportCallbackTimeoutMillis the export callback timeout millis
     */
    public ProtectedExportOrchestrator(
            final ProtectedExportHostPort host,
            final ProtectedExportStaging staging,
            final Path stagingRoot,
            final Supplier<Optional<String>> orchestrationOwner,
            final String orchestratedOptionId,
            final BooleanSupplier redirectSeamInstalled,
            final BooleanSupplier optionBindingLive,
            final LongSupplier hostGeneration,
            final EdtDispatcher edt,
            final Consumer<Report> reporter,
            final long bindTimeoutMillis,
            final long exportCallbackTimeoutMillis) {
        this(
                host,
                staging,
                stagingRoot,
                orchestrationOwner,
                orchestratedOptionId,
                redirectSeamInstalled,
                optionBindingLive,
                hostGeneration,
                edt,
                reporter,
                bindTimeoutMillis,
                exportCallbackTimeoutMillis,
                () -> ProtectedExportHardeningPolicy.BASELINE);
    }

    /**
     * Constructs an orchestrator that reads live hardening and watermarking policy per export session.
     *
     * @param host the host
     * @param staging the staging
     * @param stagingRoot the staging root
     * @param orchestrationOwner the orchestration owner
     * @param orchestratedOptionId the orchestrated option id
     * @param redirectSeamInstalled the redirect seam installed
     * @param optionBindingLive the option binding live
     * @param hostGeneration the host generation
     * @param edt the edt
     * @param reporter the reporter
     * @param bindTimeoutMillis the bind timeout millis
     * @param exportCallbackTimeoutMillis the export callback timeout millis
     * @param hardeningPolicySupplier the hardening policy supplier
     */
    public ProtectedExportOrchestrator(
            final ProtectedExportHostPort host,
            final ProtectedExportStaging staging,
            final Path stagingRoot,
            final Supplier<Optional<String>> orchestrationOwner,
            final String orchestratedOptionId,
            final BooleanSupplier redirectSeamInstalled,
            final BooleanSupplier optionBindingLive,
            final LongSupplier hostGeneration,
            final EdtDispatcher edt,
            final Consumer<Report> reporter,
            final long bindTimeoutMillis,
            final long exportCallbackTimeoutMillis,
            final Supplier<ProtectedExportHardeningPolicy> hardeningPolicySupplier) {
        this(
                host,
                staging,
                stagingRoot,
                orchestrationOwner,
                orchestratedOptionId,
                redirectSeamInstalled,
                optionBindingLive,
                hostGeneration,
                edt,
                reporter,
                bindTimeoutMillis,
                exportCallbackTimeoutMillis,
                hardeningPolicySupplier,
                request -> Optional.of(new ProtectedExportWatermarkPromptContract.WatermarkInput(
                        request.initialAuthor(),
                        request.initialRecipient(),
                        request.initialNote(),
                        request.initialTemplate(),
                        request.initialVisibleWatermarkText())),
                entry -> {},
                Locale.ENGLISH);
    }

    /**
     * Constructs an orchestrator with full hardening policy, opt-in per-export watermark prompt,
     * and local watermark ledger persistence.
     *
     * @param host the host
     * @param staging the staging
     * @param stagingRoot the staging root
     * @param orchestrationOwner the orchestration owner
     * @param orchestratedOptionId the orchestrated option id
     * @param redirectSeamInstalled the redirect seam installed
     * @param optionBindingLive the option binding live
     * @param hostGeneration the host generation
     * @param edt the edt
     * @param reporter the reporter
     * @param bindTimeoutMillis the bind timeout millis
     * @param exportCallbackTimeoutMillis the export callback timeout millis
     * @param hardeningPolicySupplier the hardening policy supplier
     * @param watermarkPrompt the watermark prompt
     * @param watermarkLedgerSink the watermark ledger sink
     * @param locale the locale
     */
    public ProtectedExportOrchestrator(
            final ProtectedExportHostPort host,
            final ProtectedExportStaging staging,
            final Path stagingRoot,
            final Supplier<Optional<String>> orchestrationOwner,
            final String orchestratedOptionId,
            final BooleanSupplier redirectSeamInstalled,
            final BooleanSupplier optionBindingLive,
            final LongSupplier hostGeneration,
            final EdtDispatcher edt,
            final Consumer<Report> reporter,
            final long bindTimeoutMillis,
            final long exportCallbackTimeoutMillis,
            final Supplier<ProtectedExportHardeningPolicy> hardeningPolicySupplier,
            final WatermarkPrompt watermarkPrompt,
            final WatermarkLedgerSink watermarkLedgerSink,
            final Locale locale) {
        this(
                host,
                staging,
                stagingRoot,
                orchestrationOwner,
                orchestratedOptionId,
                redirectSeamInstalled,
                optionBindingLive,
                hostGeneration,
                edt,
                reporter,
                bindTimeoutMillis,
                exportCallbackTimeoutMillis,
                hardeningPolicySupplier,
                watermarkPrompt,
                watermarkLedgerSink,
                locale,
                listener -> () -> {});
    }

    /**
     * Constructs an orchestrator with full hardening policy, opt-in per-export watermark prompt,
     * local watermark ledger persistence, and a document lifecycle subscription for event-driven
     * bind/close waits.
     *
     * @param host Cubism host operations facade
     * @param staging staging area manager for temporary export artifacts
     * @param stagingRoot root directory for staged export files
     * @param orchestrationOwner supplier returning the active orchestration owner id
     * @param orchestratedOptionId export option id handled by this orchestrator
     * @param redirectSeamInstalled supplier reporting whether the redirect seam is active
     * @param optionBindingLive supplier reporting whether the export option binding is live
     * @param hostGeneration supplier returning the current host generation counter
     * @param edt EDT dispatcher used to serialize host UI operations
     * @param reporter terminal report consumer invoked at session completion
     * @param bindTimeoutMillis maximum time in milliseconds to wait for copy binding
     * @param exportCallbackTimeoutMillis maximum time in milliseconds to wait for export callback
     * @param hardeningPolicySupplier supplier providing the active hardening policy
     * @param watermarkPrompt prompt used to collect optional watermark metadata
     * @param watermarkLedgerSink sink recording watermark ledger entries
     * @param locale UI locale for user-facing diagnostics and prompts
     * @param lifecycleSubscription subscription delivering document lifecycle events
     */
    public ProtectedExportOrchestrator(
            final ProtectedExportHostPort host,
            final ProtectedExportStaging staging,
            final Path stagingRoot,
            final Supplier<Optional<String>> orchestrationOwner,
            final String orchestratedOptionId,
            final BooleanSupplier redirectSeamInstalled,
            final BooleanSupplier optionBindingLive,
            final LongSupplier hostGeneration,
            final EdtDispatcher edt,
            final Consumer<Report> reporter,
            final long bindTimeoutMillis,
            final long exportCallbackTimeoutMillis,
            final Supplier<ProtectedExportHardeningPolicy> hardeningPolicySupplier,
            final WatermarkPrompt watermarkPrompt,
            final WatermarkLedgerSink watermarkLedgerSink,
            final Locale locale,
            final DocumentLifecycleSubscription lifecycleSubscription) {
        this(
                host,
                staging,
                stagingRoot,
                orchestrationOwner,
                orchestratedOptionId,
                redirectSeamInstalled,
                optionBindingLive,
                hostGeneration,
                edt,
                reporter,
                bindTimeoutMillis,
                exportCallbackTimeoutMillis,
                hardeningPolicySupplier,
                watermarkPrompt,
                watermarkLedgerSink,
                locale,
                lifecycleSubscription,
                DEFAULT_OBFUSCATE_CHUNK_SIZE,
                DEFAULT_BEHAVIOR_SAMPLE_CHUNK_SIZE);
    }

    ProtectedExportOrchestrator(
            final ProtectedExportHostPort host,
            final ProtectedExportStaging staging,
            final Path stagingRoot,
            final Supplier<Optional<String>> orchestrationOwner,
            final String orchestratedOptionId,
            final BooleanSupplier redirectSeamInstalled,
            final BooleanSupplier optionBindingLive,
            final LongSupplier hostGeneration,
            final EdtDispatcher edt,
            final Consumer<Report> reporter,
            final long bindTimeoutMillis,
            final long exportCallbackTimeoutMillis,
            final Supplier<ProtectedExportHardeningPolicy> hardeningPolicySupplier,
            final WatermarkPrompt watermarkPrompt,
            final WatermarkLedgerSink watermarkLedgerSink,
            final Locale locale,
            final DocumentLifecycleSubscription lifecycleSubscription,
            final int obfuscateChunkSize,
            final int behaviorSampleChunkSize) {
        if (obfuscateChunkSize < 1) {
            throw new IllegalArgumentException("obfuscateChunkSize must be >= 1");
        }
        if (behaviorSampleChunkSize < 1) {
            throw new IllegalArgumentException("behaviorSampleChunkSize must be >= 1");
        }
        this.host = Objects.requireNonNull(host, "host");
        this.modelCensus = new ProtectedExportModelCensus(this.host);
        this.staging = Objects.requireNonNull(staging, "staging");
        this.stagingRoot = Objects.requireNonNull(stagingRoot, "stagingRoot");
        this.orchestrationOwner = Objects.requireNonNull(orchestrationOwner, "orchestrationOwner");
        this.orchestratedOptionId = Requirements.text(orchestratedOptionId, "orchestratedOptionId");
        this.redirectSeamInstalled = Objects.requireNonNull(redirectSeamInstalled, "redirectSeamInstalled");
        this.optionBindingLive = Objects.requireNonNull(optionBindingLive, "optionBindingLive");
        this.hostGeneration = Objects.requireNonNull(hostGeneration, "hostGeneration");
        this.edt = Objects.requireNonNull(edt, "edt");
        this.reporter = Objects.requireNonNull(reporter, "reporter");
        this.hardeningPolicySupplier = Objects.requireNonNull(hardeningPolicySupplier, "hardeningPolicySupplier");
        final WatermarkPrompt verifiedWatermarkPrompt = Objects.requireNonNull(watermarkPrompt, "watermarkPrompt");
        final WatermarkLedgerSink verifiedLedgerSink =
                Objects.requireNonNull(watermarkLedgerSink, "watermarkLedgerSink");
        final Locale effectiveLocale = locale == null ? Locale.ENGLISH : locale;
        final DocumentLifecycleSubscription verifiedLifecycleSubscription =
                Objects.requireNonNull(lifecycleSubscription, "lifecycleSubscription");
        this.guards = new ProtectedExportSessionGuards(
                this.host, this.edt, this.closed, this.armed::get, this.hostGeneration, this.optionBindingLive);
        this.behaviorCoordinator = new ProtectedExportBehaviorCoordinator<>(
                this.host,
                this.hostGeneration,
                behaviorSampleChunkSize,
                this.guards::onEdt,
                this.guards,
                ProtectedExportOrchestratorAdapters.behaviorStagingBridge());
        this.restoreCoordinator = new ProtectedExportRestoreCoordinator(
                this.host,
                verifiedLifecycleSubscription,
                bindTimeoutMillis,
                this.guards::onEdt,
                ProtectedExportOrchestratorAdapters.stagingPathCleanup());
        this.preflightCoordinator = new ProtectedExportPreflightCoordinator<>(
                this.host,
                this.stagingRoot,
                this.hardeningPolicySupplier,
                ProtectedExportHardeningPolicy.BASELINE,
                this.guards,
                this.restoreCoordinator,
                ProtectedExportOrchestratorAdapters.preflightCensusOps(this.host, this.modelCensus));
        this.flattenObfuscateCoordinator = new ProtectedExportFlattenObfuscateCoordinator(
                this.host, obfuscateChunkSize, this.guards::onEdt, this.guards);
        this.driverCoordinator = new ProtectedExportDriverCoordinator<>(
                this.host,
                this.edt,
                this.exportWindow,
                this.closed,
                this.armed::get,
                this.hostGeneration,
                this.optionBindingLive,
                exportCallbackTimeoutMillis,
                ProtectedExportOrchestratorAdapters.watermarkPromptBridge(verifiedWatermarkPrompt),
                entry -> {
                    if (entry instanceof ProtectedExportWatermarkLedger.Entry ledgerEntry) {
                        verifiedLedgerSink.record(ledgerEntry);
                    }
                },
                effectiveLocale,
                this.guards::requireExportLive,
                this.guards::requireSessionAdmittedOnEdt,
                this.host::modelStemFromMocFile,
                ProtectedExportWatermarkTemplate::modelStem,
                (extracted, stagedPick) -> {
                    final ProtectedExportSurfacePort.StagedMocBundle bundle =
                            this.host.stageInMemoryExport(extracted, stagedPick);
                    return new ProtectedExportDriverCoordinator.StagedBundle<>(
                            bundle.stagedPaths(), bundle.texturePages());
                });
        this.pipelineRunner = new ProtectedExportPipelineRunner(
                this.host,
                this.staging,
                this.modelCensus,
                this.guards,
                this.behaviorCoordinator,
                this.restoreCoordinator,
                this.preflightCoordinator,
                this.flattenObfuscateCoordinator,
                this.driverCoordinator,
                verifiedLedgerSink,
                this.armed,
                () -> this.retainLastCapturedBehaviorForTest,
                behavior -> this.lastCapturedBehavior = behavior);
        this.worker = RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-protected-export"));
    }

    /** Package-private test hook: aborts the currently armed session without shutting down the worker. */
    void abortActiveSessionForTest() {
        final ProtectedExportSession<?, ?, ?, ?, ?, ?> session = armed.get();
        if (session != null) {
            session.aborted.set(true);
            session.signalLifecycleWait();
        }
    }

    /** Package-private test hook: opts into retaining {@link #lastCapturedBehaviorForTest()} after export. */
    void enableLastCapturedBehaviorRetentionForTest() {
        retainLastCapturedBehaviorForTest = true;
    }

    /** Package-private test hook: returns the most recent post-obfuscation behavior snapshot. */
    ProtectedExportStaging.BehaviorSnapshot lastCapturedBehaviorForTest() {
        return lastCapturedBehavior;
    }

    /**
     * Whether the authority should route this contribution's decision through us.
     *
     * <p>The owner is resolved from the capability table on every call rather than pinned to a
     * plugin id, and it is resolved late on purpose: plugins load after this orchestrator exists,
     * so a session can only arm for a plugin that is entitled at export time.</p>
     *
     * @param pluginId the plugin id
     * @param optionId the option id
     * @return {@code true} if is orchestration option
     */
    public boolean isOrchestrationOption(final String pluginId, final String optionId) {
        if (!orchestratedOptionId.equals(optionId)) {
            return false;
        }
        final Optional<String> owner = orchestrationOwner.get();
        return owner.isPresent() && owner.get().equals(pluginId);
    }

    /**
     * Installs the user-visible sink for refused requests. Every refused
     * {@link #requestExport} reports {@link #NOT_ADMITTED_KEY} with the gate it stopped
     * at, so a vetoed confirmation never dies silently.
     *
     * @param reporter the reporter
     */
    public void refusalReporter(final BiConsumer<String, String> reporter) {
        refusalReporter = Objects.requireNonNull(reporter, "reporter");
    }

    /** Optional shared export lifecycle coordinator for publishing four-phase export events. */
    private volatile ExportLifecycleCoordinator exportLifecycleCoordinator;

    /**
     * Installs the shared {@link ExportLifecycleCoordinator} so protected-export sessions
     * publish {@link ExportLifecycleEvent} phases on admission, publication, failure, and
     * cancellation.
     *
     * @param coordinator shared export lifecycle coordinator, or {@code null} to detach
     */
    public void exportLifecycleCoordinator(final ExportLifecycleCoordinator coordinator) {
        exportLifecycleCoordinator = coordinator;
    }

    /**
     * Reports whether {@code dialogOwner} belongs to this orchestrator's active inner re-drive
     * export dialog so the outer native confirmation gate does not emit duplicate native events.
     *
     * @param dialogOwner native export dialog owner
     * @return {@code true} when {@code dialogOwner} is an inner re-drive dialog
     */
    public boolean isInnerExportDialog(final Object dialogOwner) {
        final ProtectedExportSession<?, ?, ?, ?, ?, ?> session = armed.get();
        if (session == null || dialogOwner == null) {
            return false;
        }
        return exportWindow.get() || dialogOwner == session.innerDialogOwner.get();
    }

    private boolean refuse(final String detail, final ExportLifecycleCoordinator.Invocation invocation) {
        final ExportLifecycleCoordinator coordinator = exportLifecycleCoordinator;
        if (coordinator != null && invocation != null) {
            final String summary =
                    detail == null || detail.isBlank() ? NOT_ADMITTED_KEY : NOT_ADMITTED_KEY + ": " + detail;
            coordinator.complete(invocation, false, Optional.of(summary));
        }
        try {
            refusalReporter.accept(NOT_ADMITTED_KEY, detail);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Reporting must never flip the fixed fail-closed refusal.
        }
        return false;
    }

    /**
     * Admits and arms a protected-export session for the confirmed outer dialog.
     *
     * <p>Runs on the EDT inside decide. Capture is limited to identity-bound host reads;
     * all heavy preflight executes on the orchestrator worker after the modal unwinds.
     * The outer export is vetoed regardless of the return value.</p>
     *
     * @param dialogOwner the confirmed export dialog owner
     * @param planner the planner contributed with the orchestrated option, or {@code null}
     *     when the contribution carries none — then the session cannot be planned and refuses
     * @return {@code true} only when a session armed and will run
     */
    public boolean requestExport(final Object dialogOwner, final ProtectedExportPlanner planner) {
        return requestExport(dialogOwner, planner, null);
    }

    /**
     * Admits and arms a protected-export session, adopting an {@link ExportLifecycleCoordinator.Invocation}
     * already begun by {@code RuntimeExportSettingsAuthority} when provided.
     *
     * @param dialogOwner the confirmed export dialog owner
     * @param planner the planner contributed with the orchestrated option, or {@code null}
     * @param outerInvocation optional lifecycle invocation started at the outer confirm gate
     * @return {@code true} only when a session armed and will run
     */
    public boolean requestExport(
            final Object dialogOwner,
            final ProtectedExportPlanner planner,
            final ExportLifecycleCoordinator.Invocation outerInvocation) {
        ExportLifecycleCoordinator.Invocation activeInvocation = outerInvocation;
        final ExportLifecycleCoordinator coordinator = exportLifecycleCoordinator;
        if (activeInvocation == null && coordinator != null) {
            activeInvocation = coordinator.begin(new ExportLifecycleEvent.Descriptor(
                    ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                    ExportLifecycleEvent.Origin.PROTECTED_EXPORT_ORCHESTRATOR,
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty()));
            if (activeInvocation.isCancelled()) {
                return refuse("event-vetoed", null);
            }
        }
        if (closed.get()) {
            return refuse("orchestrator-closed", activeInvocation);
        }
        if (planner == null) {
            return refuse("planner-missing", activeInvocation);
        }
        if (!redirectSeamInstalled.getAsBoolean()) {
            return refuse("redirect-seam-missing", activeInvocation);
        }
        if (dialogOwner == null || !host.isExportDialog(dialogOwner)) {
            return refuse("not-export-dialog", activeInvocation);
        }
        final Object modelSource;
        final Object document;
        final File sourceFile;
        try {
            modelSource = host.dialogModelSource(dialogOwner);
            document = modelSource == null ? null : host.modelSourceDocument(modelSource);
            sourceFile = document == null ? null : host.documentFile(document);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return refuse("host-read-failed", activeInvocation);
        }
        if (modelSource == null || document == null || sourceFile == null) {
            return refuse("document-incomplete", activeInvocation);
        }
        if (!host.isModelingDocument(document)) {
            return refuse("not-modeling-document", activeInvocation);
        }
        if (host.currentDocument() != document) {
            return refuse("document-not-active", activeInvocation);
        }
        if (!host.projectContains(document)) {
            return refuse("document-not-in-project", activeInvocation);
        }
        final ProtectedExportSession<
                        ProtectedExportModelCensus.ModelCensus,
                        ProtectedExportTexturePage,
                        ProtectedExportStaging.HardeningValidation,
                        ProtectedExportStaging.BehaviorSnapshot,
                        HardeningParameterExpectation,
                        ProtectedExportStaging.PhysicsSettingExpectation>
                session = new ProtectedExportSession<>(
                        sessionIds.incrementAndGet(),
                        dialogOwner,
                        document,
                        modelSource,
                        sourceFile,
                        hostGeneration.getAsLong(),
                        planner,
                        activeInvocation,
                        stagingRoot,
                        ProtectedExportHardeningPolicy.BASELINE,
                        ProtectedExportStaging.HardeningValidation.NONE,
                        () -> exportLifecycleCoordinator,
                        this::deliverOrchestrationReport);
        if (!armed.compareAndSet(null, session)) {
            return refuse("busy", activeInvocation);
        }
        try {
            worker.execute(() -> pipelineRunner.run(session));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            armed.compareAndSet(session, null);
            return refuse("worker-rejected", activeInvocation);
        }
        return true;
    }

    /**
     * Whether a dialog attach must present no contributed options. True for the whole
     * armed session: the inner re-drive dialog stays byte-identical to a native
     * unchecked run, and an interleaved native export cannot acquire the option.
     *
     * @param dialogOwner the dialog owner
     * @return {@code true} if suppress dialog options succeeds
     */
    public boolean suppressDialogOptions(final Object dialogOwner) {
        final ProtectedExportSession<?, ?, ?, ?, ?, ?> session = armed.get();
        if (session == null || dialogOwner == null) {
            return false;
        }
        if (exportWindow.get() && session.innerDialogOwner.compareAndSet(null, dialogOwner)) {
            session.innerDialogSeen.set(true);
        }
        return true;
    }

    /**
     * A dialog cancelled mid-window aborts the session's export phase.
     *
     * @param dialogOwner the dialog owner
     */
    public void dialogCancelled(final Object dialogOwner) {
        final ProtectedExportSession<?, ?, ?, ?, ?, ?> session = armed.get();
        if (session == null || dialogOwner == null) {
            return;
        }
        final Object inner = session.innerDialogOwner.get();
        if (inner != null && inner == dialogOwner) {
            session.aborted.set(true);
            session.signalLifecycleWait();
        }
    }

    /**
     * Chooser-result redirect. Outside the re-drive window every pick passes through —
     * including a concurrent native export — so only our own inner export can stage.
     *
     * @param picked the picked
     * @return the redirect picked file
     */
    public Object redirectPickedFile(final Object picked) {
        final ProtectedExportSession<?, ?, ?, ?, ?, ?> session = armed.get();
        if (session == null || !exportWindow.get()) {
            return picked;
        }
        if (picked == null) {
            session.chooserCancelled.set(true);
            return null;
        }
        if (!(picked instanceof File realPick)) {
            return null;
        }
        session.realPick = realPick;
        session.redirectFired.set(true);
        return session.stagingPick(realPick);
    }

    private void deliverOrchestrationReport(final OrchestrationReport report) {
        reporter.accept(new Report(
                report.sessionId(),
                Phase.valueOf(report.reached().name()),
                report.published(),
                report.failureKey(),
                report.publishedFiles(),
                report.failureDetail(),
                report.originalRestored(),
                report.cleanupErrors()));
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        lastCapturedBehavior = null;
        worker.shutdownNow();
        try {
            final ProtectedExportSession<?, ?, ?, ?, ?, ?> session = armed.getAndSet(null);
            if (session == null) {
                return;
            }
            session.aborted.set(true);
            session.signalLifecycleWait();
            try {
                // The worker owns teardown in its finally; give it a bounded drain so
                // callers do not race task-owned files still being deleted.
                if (!worker.awaitTermination(10L, TimeUnit.SECONDS)) {
                    // Worker never finished — a queued-but-never-started session or a
                    // wedged EDT call. Run the same idempotent teardown here.
                    restoreCoordinator.runTeardownFallback(session);
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                restoreCoordinator.runTeardownFallback(session);
            }
        } finally {
            if (host instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                    // Closing prebound call-site handles is best-effort during orchestrator teardown.
                }
            }
        }
    }
}
