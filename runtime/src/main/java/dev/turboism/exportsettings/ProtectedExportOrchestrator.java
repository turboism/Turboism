package dev.turboism.exportsettings;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.export.ProtectedExportCensus;
import dev.turboism.sdk.cubism.export.ProtectedExportPlan;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanResult;
import dev.turboism.sdk.cubism.export.ProtectedExportPlanner;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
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
    public static final String NOT_ADMITTED_KEY = "protected-export.not-admitted";

    /** Preflight failed key. */
    public static final String PREFLIGHT_FAILED_KEY = "protected-export.preflight-failed";
    /** Bind failed key. */
    public static final String BIND_FAILED_KEY = "protected-export.bind-failed";
    /** Flatten failed key. */
    public static final String FLATTEN_FAILED_KEY = "protected-export.flatten-failed";
    /** Obfuscate failed key. */
    public static final String OBFUSCATE_FAILED_KEY = "protected-export.obfuscation-failed";
    /** Behavior capture failed key. */
    public static final String BEHAVIOR_CAPTURE_FAILED_KEY = "protected-export.behavior-capture-failed";
    /** Behavior mismatch key. */
    public static final String BEHAVIOR_MISMATCH_KEY = "protected-export.behavior-mismatch";
    /** Export cancelled key. */
    public static final String EXPORT_CANCELLED_KEY = "protected-export.export-cancelled";
    /** Export failed key. */
    public static final String EXPORT_FAILED_KEY = "protected-export.export-failed";
    /** Revoked key. */
    public static final String REVOKED_KEY = "protected-export.revoked";
    /** Export timeout key. */
    public static final String EXPORT_TIMEOUT_KEY = "protected-export.export-timeout";
    /** Post-export artifact hardening or watermarking failed before validation. */
    public static final String HARDEN_FAILED_KEY = "protected-export.hardening-failed";

    /** Validation failed key. */
    public static final String VALIDATION_FAILED_KEY = "protected-export.validation-failed";
    /** Restore failed key. */
    public static final String RESTORE_FAILED_KEY = "protected-export.restore-failed";
    /** Publish failed key. */
    public static final String PUBLISH_FAILED_KEY = "protected-export.publish-failed";

    /** EDT marshalling seam; production wraps SwingUtilities, tests run inline. */
    public interface EdtDispatcher {
        /**
         * Runs {@code action} on the EDT and returns its result, blocking the caller.
         *
         * @param <T> the element or value type
         * @param action the action
         * @return the call
         * @throws java.lang.Exception if an error occurs
         */
        <T> T call(Callable<T> action) throws Exception;

        /**
         * Posts {@code task} to the EDT without blocking the caller.
         *
         * @param task the task
         */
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
        Optional<ProtectedExportWatermarkPromptDialog.WatermarkInput> prompt(
                ProtectedExportWatermarkPromptDialog.PromptRequest request);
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
    public interface DocumentLifecycleSubscription {
        /**
         * Subscribes {@code onLifecycleEvent} until the returned handle is closed.
         *
         * @param onLifecycleEvent callback invoked whenever a document lifecycle event occurs
         * @return handle that unsubscribes when closed
         */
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

    private final ProtectedExportHostOperations host;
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
    private final WatermarkPrompt watermarkPrompt;
    private final WatermarkLedgerSink watermarkLedgerSink;
    private final Locale locale;
    private final DocumentLifecycleSubscription lifecycleSubscription;
    /**
     * User-visible sink for pre-arm refusals. A refused {@link #requestExport} names the
     * bounded gate it stopped at; the default sink is a no-op so the orchestrator stays
     * inert without a product surface.
     */
    private volatile Consumer<ExportSettingsVetoDiagnostic> refusalReporter = diagnostic -> {};

    /** Default maximum number of ArtMeshes rewritten per EDT chunk during obfuscation. */
    static final int DEFAULT_OBFUSCATE_CHUNK_SIZE = 64;

    /** Default maximum number of behavior samples evaluated per EDT chunk during capture. */
    static final int DEFAULT_BEHAVIOR_SAMPLE_CHUNK_SIZE = 8;

    private final long bindTimeoutMillis;
    private final long exportCallbackTimeoutMillis;
    private final int obfuscateChunkSize;
    private final int behaviorSampleChunkSize;
    private final ExecutorService worker;
    private final AtomicLong sessionIds = new AtomicLong();
    private final AtomicReference<Session> armed = new AtomicReference<>();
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
            final ProtectedExportHostOperations host,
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
            final ProtectedExportHostOperations host,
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
                request -> Optional.of(new ProtectedExportWatermarkPromptDialog.WatermarkInput(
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
            final ProtectedExportHostOperations host,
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
            final ProtectedExportHostOperations host,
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
            final ProtectedExportHostOperations host,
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
        this.watermarkPrompt = Objects.requireNonNull(watermarkPrompt, "watermarkPrompt");
        this.watermarkLedgerSink = Objects.requireNonNull(watermarkLedgerSink, "watermarkLedgerSink");
        this.locale = locale == null ? Locale.ENGLISH : locale;
        this.lifecycleSubscription = Objects.requireNonNull(lifecycleSubscription, "lifecycleSubscription");
        this.bindTimeoutMillis = bindTimeoutMillis;
        this.exportCallbackTimeoutMillis = exportCallbackTimeoutMillis;
        this.obfuscateChunkSize = obfuscateChunkSize;
        this.behaviorSampleChunkSize = behaviorSampleChunkSize;
        this.worker = RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName("turboism-protected-export"));
    }

    /** Package-private test hook: aborts the currently armed session without shutting down the worker. */
    void abortActiveSessionForTest() {
        final Session session = armed.get();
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
    public void refusalReporter(final Consumer<ExportSettingsVetoDiagnostic> reporter) {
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
        final Session session = armed.get();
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
            refusalReporter.accept(new ExportSettingsVetoDiagnostic(NOT_ADMITTED_KEY, detail));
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
     * already begun by {@link RuntimeExportSettingsAuthority} when provided.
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
        final Session session = new Session(
                sessionIds.incrementAndGet(),
                dialogOwner,
                document,
                modelSource,
                sourceFile,
                hostGeneration.getAsLong(),
                planner,
                activeInvocation);
        if (!armed.compareAndSet(null, session)) {
            return refuse("busy", activeInvocation);
        }
        try {
            worker.execute(() -> run(session));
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
        final Session session = armed.get();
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
        final Session session = armed.get();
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
        final Session session = armed.get();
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

    private void run(final Session session) {
        try {
            preflight(session);
            promptWatermarkIfEnabled(session);
            bindCopy(session);
            captureOriginalBehavior(session);
            flatten(session);
            obfuscate(session);
            captureBehavior(session);
            compareBehavior(session);
            driveExport(session);
            awaitCompletion(session);
            hardenStagedArtifacts(session);
            validate(session);
            restore(session);
            publish(session);
            session.report(Phase.PUBLISHED, true, null);
        } catch (SessionRejection rejection) {
            session.fail(rejection.failureKey, rejection.detail);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            session.fail("protected-export.internal-failure", session.phase + " " + describe(failure));
        } finally {
            // Every terminal path — published, failed, cancelled — runs the same
            // teardown: put the original document back, verify its invariants,
            // retire the copy and task-owned files, and record what happened.
            // Teardown itself is guarded: a session must always deliver a report.
            try {
                session.cleanupErrors = restoreSession(session);
            } catch (Throwable teardown) {
                FatalErrors.rethrowIfFatal(teardown);
                session.cleanupErrors = List.of("teardown-threw: " + describe(teardown));
                if (session.pendingReport == null) {
                    session.report(Phase.FAILED, false, "protected-export.internal-failure", describe(teardown));
                }
            }
            armed.compareAndSet(session, null);
            session.deliverReport();
        }
    }

    // ------------------------------------------------------------------
    // Phases — every host access marshals to the EDT through edt.call
    // ------------------------------------------------------------------

    private void preflight(final Session session) throws Exception {
        final long generation = session.hostGeneration;
        final ProtectedExportHardeningPolicy policy =
                Objects.requireNonNullElse(hardeningPolicySupplier.get(), ProtectedExportHardeningPolicy.BASELINE);
        session.hardeningPolicy = policy;
        session.exportedAt = Instant.now();
        onEdt(() -> {
            requireGeneration(session, generation);
            requireLiveDocument(session);
            snapshotInvariants(session);
            final boolean usesExtended = host.usesExtendedInterpolation(session.modelSource);
            session.usesExtendedInterpolation = usesExtended;
            if (usesExtended && policy.deformerMode() == ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN) {
                throw new SessionRejection(PREFLIGHT_FAILED_KEY, "extended-interpolation");
            }
            session.modelGuid = host.modelSourceGuid(session.modelSource);
            // Identity census on the authoring source before any copy exists —
            // the bound copy must reproduce it exactly.
            session.originalCensus = modelCensus.censusModel(session.modelSource, PREFLIGHT_FAILED_KEY);
            // The planner input census resolves on the same source: only read
            // evidence, never a host object the plugin could act on.
            try {
                session.census = ProtectedExportCensusBuilder.build(host, session.modelSource);
            } catch (ProtectedExportRejection rejection) {
                throw new SessionRejection(PREFLIGHT_FAILED_KEY, rejection.getMessage());
            }
            return null;
        });
        // The plugin's planner and the admission of its plan are pure functions over
        // the census, so they run on the worker thread — never on the EDT.
        session.plan = admitPlan(session);
        try {
            final Path sourcePath = session.sourceFile.toPath();
            session.sourceMetadata = readSourceMetadata(sourcePath);
            if (session.modelGuid == null || session.modelGuid.isBlank()) {
                session.sourceSha256 = Sha256.hex(sourcePath);
            }
        } catch (IOException failure) {
            throw new SessionRejection(PREFLIGHT_FAILED_KEY);
        }
        session.phase = Phase.PREFLIGHTED;
    }

    private void promptWatermarkIfEnabled(final Session session) throws Exception {
        final ProtectedExportHardeningPolicy policy = session.hardeningPolicy;
        if ((!policy.watermarkEnabled() && !policy.visibleWatermarkEnabled()) || !policy.watermarkPromptOnExport()) {
            return;
        }
        final String seed =
                (session.modelGuid != null && !session.modelGuid.isBlank()) ? session.modelGuid : session.sourceSha256;
        final String modelName = ProtectedExportWatermarkTemplate.modelStem(session.sourceFile.getName());
        final ProtectedExportWatermarkPromptDialog.PromptRequest request =
                new ProtectedExportWatermarkPromptDialog.PromptRequest(
                        session.exportedAt,
                        seed,
                        modelName,
                        policy.watermarkAuthor(),
                        policy.watermarkRecipient(),
                        policy.watermarkNote(),
                        policy.watermarkPayload(),
                        policy.watermarkSecret(),
                        locale,
                        policy.watermarkEnabled(),
                        policy.visibleWatermarkEnabled(),
                        policy.visibleWatermarkText());
        final Optional<ProtectedExportWatermarkPromptDialog.WatermarkInput> response = watermarkPrompt.prompt(request);
        if (response == null || response.isEmpty()) {
            throw new SessionRejection(EXPORT_CANCELLED_KEY);
        }
        // Re-verify document and plugin admission after the modal prompt unwinds.
        requireSessionAdmittedOnEdt(session, false);
        final ProtectedExportWatermarkPromptDialog.WatermarkInput input = response.orElseThrow();
        final String effectiveVisibleText =
                input.visibleWatermarkText().isBlank() ? policy.visibleWatermarkText() : input.visibleWatermarkText();
        session.hardeningPolicy = policy.withWatermarkOverride(
                input.author(), input.recipient(), input.note(), input.payloadTemplate(), effectiveVisibleText);
    }

    private void bindCopy(final Session session) throws Exception {
        final Path stagingDir;
        try {
            Files.createDirectories(stagingRoot);
            stagingDir = Files.createTempDirectory(stagingRoot, "protected-export-" + session.id + "-");
            session.stagingDir = stagingDir;
            session.copyFile = stagingDir.resolve(session.sourceFile.getName()).toFile();
        } catch (IOException failure) {
            throw new SessionRejection(BIND_FAILED_KEY);
        }
        // The copy is serialized from the live model source, not copied from the
        // source file: a disk copy would silently drop the user's unsaved edits.
        // saveModel is a pure serializer — it never touches the document's dirty
        // flag, undo state or file binding.
        onEdt(() -> {
            requireGeneration(session, session.hostGeneration);
            if (!host.serializeModelSource(session.modelSource, session.copyFile) || !session.copyFile.isFile()) {
                throw new SessionRejection(BIND_FAILED_KEY);
            }
            host.openFile(session.copyFile);
            return null;
        });
        final Object bound = awaitBound(session, session.copyFile);
        if (bound == null || bound == session.document) {
            throw new SessionRejection(BIND_FAILED_KEY);
        }
        final Object copySource = onEdt(() -> {
            // The copy is active now; the original only needs to survive in the project.
            if (!host.projectContains(session.document)) {
                throw new SessionRejection(BIND_FAILED_KEY);
            }
            final Object source = host.documentModelSource(bound);
            if (source == null || source == session.modelSource) {
                throw new SessionRejection(BIND_FAILED_KEY);
            }
            final Object instance = host.modelSourceCurrentInstance(source);
            if (instance == null) {
                throw new SessionRejection(BIND_FAILED_KEY);
            }
            session.copyModelInstance = instance;
            return source;
        });
        session.copyDocument = bound;
        session.copyModelSource = copySource;
        // Binding confirmation: the copy's deformer census must reproduce the source's
        // exactly — a copy that re-parented, re-ordered or dropped a deformer is not the
        // model the plan was verified against.
        final ProtectedExportCensusBuilder.DeformerCensus copyCensus;
        try {
            copyCensus = onEdt(() -> ProtectedExportCensusBuilder.deformerCensus(host, copySource));
        } catch (ProtectedExportRejection rejection) {
            throw new SessionRejection(BIND_FAILED_KEY);
        }
        if (!sameDeformers(session.census, copyCensus)) {
            throw new SessionRejection(BIND_FAILED_KEY);
        }
        // Pre-mutation census on the bound copy: every later phase and the staged
        // validation compare against this snapshot, so a mutation that drifted
        // part/parameter/mesh identity — or a copy that never matched the source —
        // rejects instead of publishing.
        session.censusBefore = onEdt(() -> {
            final ProtectedExportModelCensus.ModelCensus census = modelCensus.censusModel(copySource, BIND_FAILED_KEY);
            if (!census.equals(session.originalCensus)) {
                throw new SessionRejection(BIND_FAILED_KEY);
            }
            return census;
        });
        session.expectedParameters = modelCensus.parameterExpectations(session.censusBefore);
        session.expectedPartIds = modelCensus.partIdSet(session.censusBefore);
        session.expectedGlueIds = modelCensus.glueIdSet(session.censusBefore);
        session.phase = Phase.COPY_BOUND;
    }

    private static boolean sameDeformers(
            final ProtectedExportCensus source, final ProtectedExportCensusBuilder.DeformerCensus copy) {
        return source.deformerGuids().equals(copy.guids())
                && source.deformerParentGuids().equals(copy.parentGuids());
    }

    /** The verified plan of an armed session; without one nothing may be rewritten. */
    private static ProtectedExportPlan requirePlan(final Session session) {
        final ProtectedExportPlan plan = session.plan;
        if (plan == null) {
            throw new SessionRejection(PREFLIGHT_FAILED_KEY);
        }
        return plan;
    }

    /**
     * Asks the contributed planner for a plan and admits it. The planner is plugin code
     * running on this worker thread against copied read evidence only; the admission then
     * proves the plan is the one this census allows, so the pipeline can still only
     * <em>refuse</em> a plan it did not verify.
     */
    private ProtectedExportPlan admitPlan(final Session session) {
        final ProtectedExportPlanResult result;
        try {
            result = session.planner.plan(session.census);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new SessionRejection(PREFLIGHT_FAILED_KEY, "planner-failed:" + describe(failure));
        }
        if (result == null) {
            throw new SessionRejection(PREFLIGHT_FAILED_KEY, "planner-unavailable");
        }
        if (result instanceof ProtectedExportPlanResult.Rejected rejected) {
            throw new SessionRejection(PREFLIGHT_FAILED_KEY, rejected.reasonKey());
        }
        if (!(result instanceof ProtectedExportPlanResult.Admitted admitted)) {
            throw new SessionRejection(PREFLIGHT_FAILED_KEY, "planner-unavailable");
        }
        try {
            ProtectedExportPlanAdmission.verify(admitted.plan(), session.census);
        } catch (ProtectedExportRejection rejection) {
            throw new SessionRejection(PREFLIGHT_FAILED_KEY, rejection.getMessage());
        }
        return admitted.plan();
    }

    private void flatten(final Session session) throws Exception {
        final boolean hybridMode =
                session.hardeningPolicy.deformerMode() == ProtectedExportHardeningPolicy.DeformerMode.HYBRID_OBFUSCATE;
        final List<String> flattened = new ArrayList<>();
        final Set<String> retained = new LinkedHashSet<>();

        final int keyformBudget = session.hardeningPolicy.maxKeyformsPerMesh();
        for (String guid : session.plan.deformerOrderLeafToRoot()) {
            if (hybridMode && hasRetainedChildDeformer(guid, session.census.deformerParentGuids(), retained)) {
                retained.add(guid);
                continue;
            }
            final Boolean applied = onEdt(() -> {
                requireGeneration(session, session.hostGeneration);
                requireLiveCopy(session);
                final Object liveSource = requireCopyModelSource(session);
                final Object source = resolveDeformer(liveSource, guid);
                if (source == null) {
                    return Boolean.FALSE;
                }
                if (hybridMode && host.usesExtendedInterpolationForSource(source)) {
                    diag(session, "retain-ext-interp d=" + guid);
                    return null;
                }
                if (hybridMode && exceedsHybridKeyformBudget(source, keyformBudget)) {
                    diag(session, "retain-budget d=" + guid);
                    return null;
                }
                diag(
                        session,
                        "deformer d=" + guid
                                + " bindings="
                                + host.keyformBindings(source).size()
                                + " children="
                                + host.deformerChildren(source).size());
                // Direct model-layer deformer baking via ModelHandler.a(List, CModel, true) —
                // never mutates editor UI selection state.
                host.bakeDeformer(liveSource, session.copyModelInstance, source);
                requireGeneration(session, session.hostGeneration);
                requireLiveCopy(session);
                final Object postSource = requireCopyModelSource(session);
                return resolveDeformer(postSource, guid) == null ? Boolean.TRUE : Boolean.FALSE;
            });
            if (applied == null && hybridMode) {
                retained.add(guid);
                continue;
            }
            if (!Boolean.TRUE.equals(applied)) {
                throw new SessionRejection(FLATTEN_FAILED_KEY);
            }
            flattened.add(guid);
        }
        session.flattenedDeformerGuids = List.copyOf(flattened);
        session.allowSurvivingDeformers = hybridMode && !retained.isEmpty();

        if (!session.allowSurvivingDeformers) {
            final boolean clean = onEdt(() -> {
                requireLiveCopy(session);
                for (Object deformer : host.allDeformers(requireCopyModelSource(session))) {
                    if (host.isWarpDeformer(deformer) || host.isRotationDeformer(deformer)) {
                        return Boolean.FALSE;
                    }
                }
                return Boolean.TRUE;
            });
            if (!clean) {
                throw new SessionRejection(FLATTEN_FAILED_KEY);
            }
        }
        session.phase = Phase.FLATTENED;
    }

    private static boolean hasRetainedChildDeformer(
            final String parentGuid, final Map<String, String> childToParent, final Set<String> retained) {
        for (Map.Entry<String, String> edge : childToParent.entrySet()) {
            if (parentGuid.equals(edge.getValue()) && retained.contains(edge.getKey())) {
                return true;
            }
        }
        return false;
    }

    private boolean exceedsHybridKeyformBudget(final Object deformerSource, final int budget) {
        final Map<String, Set<Float>> deformerKeys = collectBoundKeys(deformerSource);
        if (deformerKeys.isEmpty()) {
            return false;
        }
        for (Object child : host.deformerChildren(deformerSource)) {
            final Map<String, Set<Float>> merged = collectBoundKeys(child);
            for (Map.Entry<String, Set<Float>> entry : deformerKeys.entrySet()) {
                merged.computeIfAbsent(entry.getKey(), ignored -> new LinkedHashSet<>())
                        .addAll(entry.getValue());
            }
            long product = 1L;
            for (Set<Float> keys : merged.values()) {
                final int factor = Math.max(1, keys.size());
                product *= factor;
                if (product > budget) {
                    return true;
                }
            }
        }
        return false;
    }

    private Map<String, Set<Float>> collectBoundKeys(final Object controllableSource) {
        final Map<String, Set<Float>> byParam = new LinkedHashMap<>();
        for (Object binding : host.keyformBindings(controllableSource)) {
            final String paramId = host.keyformBindingParameterId(binding);
            if (paramId == null || paramId.isBlank()) {
                continue;
            }
            byParam.computeIfAbsent(paramId, ignored -> new LinkedHashSet<>()).addAll(host.keyformBindingKeys(binding));
        }
        return byParam;
    }

    private static void diag(final Session session, final String message) {
        final StringBuilder buffer = session.flattenDiag;
        if (buffer.length() + message.length() + 1 <= 4096) {
            buffer.append(message).append(';');
        }
    }

    /**
     * Rewrites every ArtMesh name and drawable ID on the disposable copy to the
     * deterministic GUID-derived token — never on the authoring document. Builds a
     * single GUID index on the EDT, applies ArtMesh rewrites in bounded event-driven
     * EDT chunks with read-back verification, batches physics/motion-sync settings
     * rewrites, and then runs the post-pass census requiring every ArtMesh and setting
     * to carry exactly its planned identity.
     */
    private void obfuscate(final Session session) throws Exception {
        // The plan was verified at preflight against the source census, and binding
        // proved the copy reproduces that census, so no identity is planned twice.
        final ProtectedExportPlan plan = requirePlan(session);
        final Map<String, Object> meshByGuid = onEdt(() -> {
            requireGeneration(session, session.hostGeneration);
            requireLiveCopy(session, OBFUSCATE_FAILED_KEY);
            final Object liveSource = requireCopyModelSource(session, OBFUSCATE_FAILED_KEY);
            final Map<String, Object> indexed = new LinkedHashMap<>();
            for (Object mesh : host.allArtMeshes(liveSource)) {
                final String guid = host.objectGuid(mesh);
                if (guid != null) {
                    indexed.putIfAbsent(guid, mesh);
                }
            }
            for (String plannedGuid : plan.artMeshTargets().keySet()) {
                final Object mesh = indexed.get(plannedGuid);
                if (mesh == null || !host.isArtMeshSource(mesh)) {
                    return null;
                }
            }
            return indexed;
        });
        if (meshByGuid == null) {
            throw new SessionRejection(OBFUSCATE_FAILED_KEY);
        }
        final List<Map.Entry<String, ProtectedExportPlan.Target>> artMeshEntries =
                new ArrayList<>(plan.artMeshTargets().entrySet());
        for (int start = 0; start < artMeshEntries.size(); start += obfuscateChunkSize) {
            final int from = start;
            final int to = Math.min(start + obfuscateChunkSize, artMeshEntries.size());
            requireGeneration(session, session.hostGeneration);
            final boolean applied = onEdt(() -> {
                requireGeneration(session, session.hostGeneration);
                requireLiveCopy(session, OBFUSCATE_FAILED_KEY);
                requireCopyModelSource(session, OBFUSCATE_FAILED_KEY);
                for (int i = from; i < to; i++) {
                    final Map.Entry<String, ProtectedExportPlan.Target> entry = artMeshEntries.get(i);
                    final Object mesh = meshByGuid.get(entry.getKey());
                    final ProtectedExportPlan.Target target = entry.getValue();
                    if (mesh == null || !host.isArtMeshSource(mesh)) {
                        return Boolean.FALSE;
                    }
                    host.setObjectLocalName(mesh, target.name());
                    host.setDrawableId(mesh, target.idToken());
                    if (!target.name().equals(host.objectLocalName(mesh))
                            || !target.idToken().equals(host.drawableIdString(mesh))) {
                        return Boolean.FALSE;
                    }
                }
                return Boolean.TRUE;
            });
            if (!Boolean.TRUE.equals(applied)) {
                throw new SessionRejection(OBFUSCATE_FAILED_KEY);
            }
        }
        // Physics and motion-sync settings: same GUID-hash obfuscation — name
        // and ID only; every behavior value is pinned by the content signature.
        if (!plan.physicsSettings().isEmpty() || !plan.motionSyncSettings().isEmpty()) {
            requireGeneration(session, session.hostGeneration);
            final boolean settingsApplied = onEdt(() -> {
                requireGeneration(session, session.hostGeneration);
                requireLiveCopy(session, OBFUSCATE_FAILED_KEY);
                final Object liveSource = requireCopyModelSource(session, OBFUSCATE_FAILED_KEY);
                if (!plan.physicsSettings().isEmpty()
                        && !applySettingsBatch(host.allPhysicsSettings(liveSource), plan.physicsSettings())) {
                    return Boolean.FALSE;
                }
                if (!plan.motionSyncSettings().isEmpty()
                        && !applySettingsBatch(host.allMotionSyncSettings(liveSource), plan.motionSyncSettings())) {
                    return Boolean.FALSE;
                }
                return Boolean.TRUE;
            });
            if (!Boolean.TRUE.equals(settingsApplied)) {
                throw new SessionRejection(OBFUSCATE_FAILED_KEY);
            }
        }
        final boolean consistent = onEdt(() -> {
            requireGeneration(session, session.hostGeneration);
            requireLiveCopy(session, OBFUSCATE_FAILED_KEY);
            final Object liveSource = requireCopyModelSource(session, OBFUSCATE_FAILED_KEY);
            for (Object mesh : host.allArtMeshes(liveSource)) {
                final ProtectedExportPlan.Target target = plan.artMeshTargets().get(host.objectGuid(mesh));
                if (target == null
                        || !target.name().equals(host.objectLocalName(mesh))
                        || !target.idToken().equals(host.drawableIdString(mesh))) {
                    return Boolean.FALSE;
                }
            }
            // Post-mutation census: parts and parameters must be byte-identical
            // to the bound snapshot (flatten may only drop deformer memberships);
            // every ArtMesh and every settings source must carry exactly its
            // planned obfuscated identity with an unchanged behavior signature.
            final ProtectedExportModelCensus.ModelCensus after =
                    modelCensus.censusModel(liveSource, OBFUSCATE_FAILED_KEY);
            modelCensus.verifyPostMutationCensus(session.censusBefore, after, plan, session.flattenedDeformerGuids);
            // The staged key contract reads the post-mutation census: binding
            // keys legitimately rewrite under flatten (consumed deformers,
            // non-serializing carriers), so staged key positions are asserted
            // against the surviving authored union, not the pre-mutation one.
            session.stagedParameters = modelCensus.parameterExpectations(after);
            session.expectedPhysicsSettings = modelCensus.physicsExpectations(after, plan);
            session.expectedPhysicsSet = after.physicsSetSignature();
            return Boolean.TRUE;
        });
        if (!Boolean.TRUE.equals(consistent)) {
            throw new SessionRejection(OBFUSCATE_FAILED_KEY);
        }
        final Set<String> drawableIds = new LinkedHashSet<>();
        plan.artMeshTargets().values().forEach(target -> drawableIds.add(target.idToken()));
        session.expectedDrawableIds = Set.copyOf(drawableIds);
        session.phase = Phase.OBFUSCATED;
    }

    /**
     * Pre-flatten behavior baseline: on the freshly bound copy — before any
     * deformer apply or rename — replay the deterministic parameter-sample
     * sequence and record evaluated ArtMesh positions keyed by the authored
     * source GUID. This is the authored-behavior half of the oracle; without it
     * a flatten that corrupted geometry would only prove the exporter
     * faithfully reproduces a damaged copy.
     */
    private void captureOriginalBehavior(final Session session) throws Exception {
        final Map<String, String> guidKeys = new LinkedHashMap<>();
        for (String guid : session.censusBefore.artMeshes().keySet()) {
            guidKeys.put(guid, guid);
        }
        session.originalBehavior = captureBehaviorSnapshot(session, guidKeys);
        session.phase = Phase.SOURCE_BEHAVIOR_CAPTURED;
    }

    /**
     * Behavior-oracle capture: on the disposable copy, post-flatten and
     * post-obfuscation, replay a deterministic parameter-sample sequence through
     * the host's own model evaluation and record evaluated ArtMesh positions per
     * drawable token. Validation replays the identical sequence on the staged
     * .moc3 through the owned Core runtime — this is the sampled-behavior
     * comparison, not a structural-equality proxy.
     */
    private void captureBehavior(final Session session) throws Exception {
        final ProtectedExportPlan plan = session.plan;
        if (plan == null) {
            throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY);
        }
        final Map<String, String> tokenKeys = new LinkedHashMap<>();
        for (Map.Entry<String, ProtectedExportPlan.Target> entry :
                plan.artMeshTargets().entrySet()) {
            tokenKeys.put(entry.getKey(), entry.getValue().idToken());
        }
        session.behavior = captureBehaviorSnapshot(session, tokenKeys);
        if (retainLastCapturedBehaviorForTest) {
            lastCapturedBehavior = session.behavior;
        }
        session.phase = Phase.BEHAVIOR_CAPTURED;
    }

    /**
     * Rejects publication when flatten/obfuscation changed authored behavior:
     * the pre-flatten GUID-keyed snapshot is compared against the post-mutation
     * token-keyed snapshot over the obfuscation plan mapping. A flatten that
     * scaled or shifted geometry — even when the exporter would faithfully
     * reproduce it — is a pre-export rejection, not a validated output.
     */
    private void compareBehavior(final Session session) {
        final Map<String, String> guidToToken = new LinkedHashMap<>();
        for (Map.Entry<String, ProtectedExportPlan.Target> entry :
                requirePlan(session).artMeshTargets().entrySet()) {
            guidToToken.put(entry.getKey(), entry.getValue().idToken());
        }
        final String drift;
        try {
            drift = ProtectedExportStaging.behaviorDrift(session.originalBehavior, session.behavior, guidToToken);
        } finally {
            // Release the pre-mutation snapshot once comparison finishes to reduce peak export heap.
            session.originalBehavior = null;
        }
        if (drift != null) {
            final String diagText = session.flattenDiag.toString();
            throw new SessionRejection(
                    BEHAVIOR_MISMATCH_KEY, drift + (diagText.isEmpty() ? "" : " |flatten:" + diagText));
        }
        session.phase = Phase.BEHAVIOR_COMPARED;
    }

    private record BehaviorCaptureState(
            Object source,
            Object instance,
            Map<String, Object> params,
            Map<String, Float> priorValues,
            Map<String, float[]> baseline) {}

    /**
     * Shared sampled-behavior capture on the copy's live instance: build a single
     * parameter ID index, set every parameter to its contract default, evaluate,
     * record the baseline frame, then replay samples in bounded event-driven EDT
     * chunks (value → evaluate → frame → back to default). Every touched parameter
     * is restored to the value it held before capture — on success, abort, and
     * failure — so sampling can never contaminate the export that follows.
     * {@code guidToKey} maps authored source GUID to the frame key (the GUID itself
     * pre-flatten, the drawable-ID token post-obfuscation).
     */
    private ProtectedExportStaging.BehaviorSnapshot captureBehaviorSnapshot(
            final Session session, final Map<String, String> guidToKey) throws Exception {
        final List<ProtectedExportStaging.BehaviorSample> samples = behaviorSamples(session.expectedParameters);
        final Map<String, ProtectedExportStaging.ParameterExpectation> expected = session.expectedParameters;
        final BehaviorCaptureState state = onEdt(() -> {
            requireGeneration(session, session.hostGeneration);
            requireLiveCopy(session, BEHAVIOR_CAPTURE_FAILED_KEY);
            final Object source = requireCopyModelSource(session, BEHAVIOR_CAPTURE_FAILED_KEY);
            final Object instance = session.copyModelInstance;
            if (instance == null) {
                throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY);
            }
            final Map<String, Object> paramById = new LinkedHashMap<>();
            for (Object parameter : host.liveParameters(source)) {
                final String id = host.parameterInstanceId(parameter);
                if (id != null) {
                    paramById.putIfAbsent(id, parameter);
                }
            }
            // Record the pre-capture state of every parameter we will touch so
            // it can be restored exactly — defaults are the sampling baseline,
            // not necessarily the live state.
            final Map<String, Object> params = new LinkedHashMap<>();
            final Map<String, Float> priorValues = new LinkedHashMap<>();
            for (var expectation : expected.values()) {
                final Object parameter = paramById.get(expectation.id());
                if (parameter == null) {
                    throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY);
                }
                params.put(expectation.id(), parameter);
                priorValues.put(expectation.id(), host.parameterInstanceValue(parameter));
            }
            boolean mutated = false;
            try {
                mutated = true;
                for (Map.Entry<String, Object> entry : params.entrySet()) {
                    host.setParameterInstanceValue(
                            entry.getValue(), expected.get(entry.getKey()).defaultValue());
                }
                host.evaluateModelInstance(instance);
                final Map<String, float[]> baseline = captureFrame(instance, guidToKey);
                return new BehaviorCaptureState(source, instance, params, priorValues, baseline);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (mutated) {
                    try {
                        restoreSampledParameters(params, priorValues, instance);
                    } catch (Throwable restoreFailure) {
                        FatalErrors.rethrowIfFatal(restoreFailure);
                        failure.addSuppressed(restoreFailure);
                    }
                }
                throw failure;
            }
        });
        if (state == null) {
            throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY);
        }
        Throwable primaryFailure = null;
        try {
            final List<Map<String, float[]>> frames = new ArrayList<>(samples.size());
            for (int start = 0; start < samples.size(); start += behaviorSampleChunkSize) {
                final int from = start;
                final int to = Math.min(start + behaviorSampleChunkSize, samples.size());
                requireGeneration(session, session.hostGeneration);
                final List<Map<String, float[]>> chunkFrames = onEdt(() -> {
                    requireGeneration(session, session.hostGeneration);
                    requireLiveCopy(session, BEHAVIOR_CAPTURE_FAILED_KEY);
                    final Object liveSource = requireCopyModelSource(session, BEHAVIOR_CAPTURE_FAILED_KEY);
                    if (liveSource != state.source() || session.copyModelInstance != state.instance()) {
                        throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY);
                    }
                    final List<Map<String, float[]>> batch = new ArrayList<>(to - from);
                    for (int i = from; i < to; i++) {
                        final var sample = samples.get(i);
                        final Object parameter = state.params().get(sample.parameterId());
                        host.setParameterInstanceValue(parameter, sample.value());
                        host.evaluateModelInstance(state.instance());
                        batch.add(captureFrame(state.instance(), guidToKey));
                        // Isolate the next sample: return this parameter to default.
                        host.setParameterInstanceValue(
                                parameter, expected.get(sample.parameterId()).defaultValue());
                    }
                    return batch;
                });
                frames.addAll(chunkFrames);
            }
            return new ProtectedExportStaging.BehaviorSnapshot(samples, state.baseline(), frames);
        } catch (Throwable failure) {
            primaryFailure = failure;
            throw failure;
        } finally {
            try {
                onEdt(() -> {
                    if (hostGeneration.getAsLong() != session.hostGeneration
                            || host.currentDocument() != session.copyDocument
                            || !host.projectContains(session.copyDocument)) {
                        return null;
                    }
                    final Object liveSource = host.documentModelSource(session.copyDocument);
                    if (liveSource == null
                            || liveSource != state.source()
                            || host.modelSourceCurrentInstance(liveSource) != state.instance()) {
                        return null;
                    }
                    restoreSampledParameters(state.params(), state.priorValues(), state.instance());
                    return null;
                });
            } catch (Throwable restoreFailure) {
                FatalErrors.rethrowIfFatal(restoreFailure);
                if (primaryFailure != null) {
                    primaryFailure.addSuppressed(restoreFailure);
                } else {
                    throw restoreFailure;
                }
            }
        }
    }

    private void restoreSampledParameters(
            final Map<String, Object> params, final Map<String, Float> priorValues, final Object instance) {
        for (Map.Entry<String, Object> entry : params.entrySet()) {
            host.setParameterInstanceValue(entry.getValue(), priorValues.get(entry.getKey()));
        }
        host.evaluateModelInstance(instance);
    }

    /**
     * Deterministic sample sequence from the parameter contract: parameters in
     * ID order, each contributing its minimum, maximum, and bound key positions
     * (the default is covered by the baseline frame). Capped so a pathological
     * model cannot turn validation into an unbounded sampling run.
     */
    private List<ProtectedExportStaging.BehaviorSample> behaviorSamples(
            final Map<String, ProtectedExportStaging.ParameterExpectation> expected) {
        final int maxSamples = 64;
        final List<ProtectedExportStaging.BehaviorSample> samples = new ArrayList<>();
        final List<String> ids = new ArrayList<>(expected.keySet());
        Collections.sort(ids);
        for (String id : ids) {
            final var expectation = expected.get(id);
            final Set<Float> points = new TreeSet<>();
            points.add(expectation.minimumValue());
            points.add(expectation.maximumValue());
            points.addAll(expectation.keys());
            for (float point : points) {
                if (!Float.isFinite(point)) {
                    continue;
                }
                if (samples.size() >= maxSamples) {
                    return List.copyOf(samples);
                }
                samples.add(new ProtectedExportStaging.BehaviorSample(id, point));
            }
        }
        return List.copyOf(samples);
    }

    /**
     * Evaluated positions of every mapped ArtMesh on the copy's live model
     * instance. {@code guidToKey} decides which authored meshes are captured
     * and under which key (source GUID pre-flatten, drawable token
     * post-obfuscation). The instance ArtMesh list is re-read on every call
     * because host evaluation may rebuild instance objects; a mapped mesh that
     * cannot be resolved or read fails the capture.
     */
    private Map<String, float[]> captureFrame(final Object modelInstance, final Map<String, String> guidToKey) {
        final Map<String, float[]> frame = new LinkedHashMap<>();
        for (Object mesh : host.modelInstanceArtMeshes(modelInstance)) {
            final Object meshSource = host.artMeshInstanceSource(mesh);
            final String guid = meshSource == null ? null : host.objectGuid(meshSource);
            final String key = guid == null ? null : guidToKey.get(guid);
            if (key == null) {
                continue;
            }
            final float[] positions = host.evaluatedArtMeshPositions(mesh);
            if (positions == null || positions.length == 0 || (positions.length & 1) != 0) {
                throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY, "invalid-positions:" + key);
            }
            for (float position : positions) {
                if (!Float.isFinite(position)) {
                    throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY, "non-finite-positions:" + key);
                }
            }
            frame.put(key, positions);
        }
        // Full plan coverage: a planned mesh absent from the live evaluation
        // is a capture failure, not a silently narrower comparison surface.
        for (String key : guidToKey.values()) {
            if (!frame.containsKey(key)) {
                throw new SessionRejection(BEHAVIOR_CAPTURE_FAILED_KEY, "uncaptured-drawable:" + key);
            }
        }
        return Map.copyOf(frame);
    }

    private void driveExport(final Session session) throws Exception {
        final File destination = host.resolveExportDestination(session.sourceFile);
        if (destination == null) {
            session.chooserCancelled.set(true);
            session.exportDone.complete(null);
            session.phase = Phase.EXPORT_DRIVEN;
            return;
        }
        session.realPick = destination;
        final File stagedPick = session.stagingPick(destination);
        exportWindow.set(true);
        try {
            // Programmatic EditorMocExportAccess extraction — runs on EDT solely to read
            // host model bytes and ARGB pixel buffers, releasing EDT before any disk writes
            // or PNG encoding occur on the background worker.
            edt.submit(() -> {
                try {
                    requireExportLive(session);
                    final String modelStem = ProtectedExportHostExportSurfaceOps.modelStemFromMocFile(stagedPick);
                    final CubismMocExport inMemory = host.exportMocInMemoryProgrammatically(
                            session.copyModelSource, session.copyModelInstance, modelStem, stagedPick.getName());
                    if (inMemory != null) {
                        requireExportLive(session);
                        if (armed.get() == session
                                && exportWindow.get()
                                && !closed.get()
                                && !session.aborted.get()
                                && hostGeneration.getAsLong() == session.hostGeneration
                                && optionBindingLive.getAsBoolean()) {
                            session.stagedPick = stagedPick;
                            session.inMemoryExport = inMemory;
                            session.completion.countDown();
                        }
                    } else {
                        final List<String> written = host.exportMocBundleProgrammatically(
                                session.copyModelSource, session.copyModelInstance, stagedPick);
                        requireExportLive(session);
                        if (written != null
                                && armed.get() == session
                                && exportWindow.get()
                                && !closed.get()
                                && !session.aborted.get()
                                && hostGeneration.getAsLong() == session.hostGeneration
                                && optionBindingLive.getAsBoolean()) {
                            session.stagedPick = stagedPick;
                            session.stagedPaths = List.copyOf(written);
                            session.completion.countDown();
                        }
                    }
                    session.exportDone.complete(null);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    session.exportDone.completeExceptionally(failure);
                }
            });
        } catch (RuntimeException failure) {
            exportWindow.set(false);
            throw failure;
        }
        session.phase = Phase.EXPORT_DRIVEN;
    }

    private void awaitCompletion(final Session session) throws Exception {
        try {
            if (session.aborted.get() || session.chooserCancelled.get()) {
                throw new SessionRejection(EXPORT_CANCELLED_KEY);
            }
            final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(exportCallbackTimeoutMillis);
            try {
                session.exportDone.get(exportCallbackTimeoutMillis, TimeUnit.MILLISECONDS);
            } catch (TimeoutException timeout) {
                throw new SessionRejection(EXPORT_TIMEOUT_KEY);
            } catch (ExecutionException wrapped) {
                final Throwable cause = wrapped.getCause();
                if (cause instanceof SessionRejection rejection) {
                    throw rejection;
                }
                throw new SessionRejection(EXPORT_FAILED_KEY, describe(cause));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new SessionRejection(EXPORT_FAILED_KEY);
            }
            if (session.aborted.get() || session.chooserCancelled.get()) {
                throw new SessionRejection(EXPORT_CANCELLED_KEY);
            }
            requireSessionAdmittedOnEdt(session, true);
            final long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0 || !session.completion.await(remaining, TimeUnit.MILLISECONDS)) {
                throw new SessionRejection(EXPORT_TIMEOUT_KEY);
            }
            requireExportLive(session);
            requireSessionAdmittedOnEdt(session, true);
            final CubismMocExport extracted = session.inMemoryExport;
            if (extracted != null) {
                session.inMemoryExport = null;
                try {
                    final ProtectedExportHostExportSurfaceOps.StagedMocBundle bundle =
                            ProtectedExportHostExportSurfaceOps.stageInMemoryExport(extracted, session.stagedPick);
                    session.stagedPaths = bundle.stagedPaths();
                    session.stagedTexturePages = bundle.texturePages();
                } catch (IOException | RuntimeException failure) {
                    throw new SessionRejection(EXPORT_FAILED_KEY, describe(failure));
                }
            }
            if (session.stagedPick == null || session.stagedPaths.isEmpty()) {
                throw new SessionRejection(EXPORT_FAILED_KEY);
            }
            session.phase = Phase.STAGED;
        } finally {
            exportWindow.set(false);
        }
    }

    private void hardenStagedArtifacts(final Session session) throws Exception {
        requireSessionAdmittedOnEdt(session, true);
        final List<ProtectedExportTexturePage> preloadedTextures = new ArrayList<>(session.stagedTexturePages);
        session.stagedTexturePages = List.of();
        if (!session.hardeningPolicy.requiresPostExportHardening()) {
            if (!preloadedTextures.isEmpty()) {
                try {
                    ProtectedExportTextureEncoder.writeAndReleaseDirtyPages(preloadedTextures);
                } catch (IOException | RuntimeException failure) {
                    throw new SessionRejection(EXPORT_FAILED_KEY, describe(failure));
                }
            }
            return;
        }
        final Path stagedParent =
                session.stagedPick.toPath().toAbsolutePath().normalize().getParent();
        if (stagedParent == null) {
            throw new SessionRejection(HARDEN_FAILED_KEY, "staging-root-missing");
        }
        final String seed =
                (session.modelGuid != null && !session.modelGuid.isBlank()) ? session.modelGuid : session.sourceSha256;
        final String modelName = ProtectedExportWatermarkTemplate.modelStem(session.sourceFile.getName());
        final ProtectedExportHardener.HardenedOutcome outcome;
        try {
            outcome = ProtectedExportHardener.harden(
                    session.hardeningPolicy,
                    stagedParent,
                    session.stagedPaths,
                    seed,
                    session.expectedDrawableIds,
                    session.stagedParameters,
                    session.expectedPartIds,
                    session.expectedGlueIds,
                    session.allowSurvivingDeformers,
                    session.exportedAt,
                    modelName,
                    preloadedTextures,
                    true,
                    ProtectedExportTextureEncoder.FAST_PNG_WRITER);
        } catch (IOException | RuntimeException failure) {
            throw new SessionRejection(HARDEN_FAILED_KEY, describe(failure));
        }
        session.stagedPaths = outcome.stagedPaths();
        session.expectedDrawableIds = outcome.expectedDrawableIds();
        session.stagedParameters = outcome.expectedParameters();
        session.expectedPartIds = outcome.expectedPartIds();
        session.expectedGlueIds = outcome.expectedGlueIds();
        session.pendingWatermarkEntry = outcome.watermarkLedgerEntry();
        session.hardeningValidation = new ProtectedExportStaging.HardeningValidation(
                outcome.parameterIdRemap(),
                outcome.allowSurvivingDeformers(),
                outcome.expectedDeformerIds(),
                outcome.mergeProvenance(),
                outcome.verifyGeometricWatermark(),
                outcome.verifyTextureWatermark(),
                outcome.expectedWatermarkTagHex(),
                outcome.expectedWatermarkFlags());
        session.phase = Phase.HARDENED;
    }

    private void validate(final Session session) throws Exception {
        requireSessionAdmittedOnEdt(session, true);
        final ProtectedExportStaging.Validation validation;
        try {
            validation = staging.validate(
                    session.stagedPick,
                    session.stagedPaths,
                    session.expectedDrawableIds,
                    session.stagedParameters,
                    session.expectedPartIds,
                    session.expectedGlueIds,
                    session.expectedPhysicsSettings,
                    session.expectedPhysicsSet,
                    session.behavior,
                    session.hardeningValidation);
        } finally {
            // Release the post-mutation behavior snapshot once validation finishes.
            session.behavior = null;
        }
        if (!validation.valid()) {
            throw new SessionRejection(
                    VALIDATION_FAILED_KEY + ":" + validation.failureKey(), validation.failureDetail());
        }
        session.stagedFiles = validation.stagedFiles();
        session.phase = Phase.VALIDATED;
    }

    private void restore(final Session session) throws Exception {
        // Restore the original as the SAME live document and verify every session
        // invariant before any output can be published.
        requireSessionAdmittedOnEdt(session, true);
        restoreOriginalDocument(session);
        final boolean intact = onEdt(() -> {
            try {
                return verifyInvariants(session) ? Boolean.TRUE : Boolean.FALSE;
            } catch (IOException failure) {
                return Boolean.FALSE;
            }
        });
        if (!Boolean.TRUE.equals(intact)) {
            throw new SessionRejection(RESTORE_FAILED_KEY);
        }
        closeCopy(session);
        session.phase = Phase.RESTORED;
    }

    /**
     * Reactivates the original document through the native open path and requires
     * the rebound document to be the very same instance — a reopened lookalike
     * means the original was closed underneath the session and fails closed.
     */
    private void restoreOriginalDocument(final Session session) throws Exception {
        restoreOriginalDocument(session, false);
    }

    private void restoreOriginalDocument(final Session session, final boolean cleanupContext) throws Exception {
        onEdt(() -> {
            host.openFile(session.sourceFile);
            return null;
        });
        if (awaitBound(session, session.sourceFile, cleanupContext) != session.document) {
            throw new SessionRejection(RESTORE_FAILED_KEY);
        }
    }

    private void publish(final Session session) throws Exception {
        // The last revocation barrier: the destination is touched only while the
        // session is still armed, admitted and bound to the live original
        // document — re-verified on the EDT immediately beforehand.
        onEdt(() -> {
            requireSessionAdmittedOnEdt(session, false);
            if (host.currentDocument() != session.document) {
                throw new SessionRejection(REVOKED_KEY);
            }
            return null;
        });
        try {
            session.publishedFiles = staging.publish(session.stagedPick, session.stagedFiles, session.realPick);
        } catch (IOException failure) {
            throw new SessionRejection(PUBLISH_FAILED_KEY, describePublishFailure(failure));
        }
        recordWatermarkLedgerSafely(session.pendingWatermarkEntry);
        session.phase = Phase.PUBLISHED;
    }

    private void recordWatermarkLedgerSafely(final ProtectedExportWatermarkLedger.Entry entry) {
        if (entry == null) {
            return;
        }
        try {
            watermarkLedgerSink.record(entry);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Local ledger persistence must never turn an already-published export into a failure.
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void requireGeneration(final Session session, final long expected) {
        if (hostGeneration.getAsLong() != expected
                || !optionBindingLive.getAsBoolean()
                || closed.get()
                || session.aborted.get()) {
            throw new SessionRejection(NOT_ADMITTED_KEY);
        }
    }

    /**
     * Cancellation precedes revocation in the report: an aborted or
     * chooser-cancelled session reports CANCELLED, everything else revoked.
     */
    private void requireExportLive(final Session session) {
        if (session.aborted.get() || session.chooserCancelled.get()) {
            throw new SessionRejection(EXPORT_CANCELLED_KEY);
        }
        requireSessionAdmitted(session);
    }

    /**
     * Worker-side revocation barrier for the export tail: the session must still
     * be the armed session of a live orchestrator, on the same host generation
     * with a live option binding, and neither cancelled nor chooser-cancelled.
     * Any break throws {@link #REVOKED_KEY} — the report names the revocation
     * instead of a generic failure.
     */
    private void requireSessionAdmitted(final Session session) {
        if (closed.get()
                || armed.get() != session
                || hostGeneration.getAsLong() != session.hostGeneration
                || !optionBindingLive.getAsBoolean()
                || session.aborted.get()
                || session.chooserCancelled.get()) {
            throw new SessionRejection(REVOKED_KEY);
        }
    }

    /**
     * Full revocation barrier marshalled onto the EDT: the worker-side state
     * plus live document identity. While the copy may be open
     * ({@code copyExpectedOpen}) both documents must still be in the project;
     * afterwards only the original's presence is required — the active-document
     * check belongs to the caller.
     */
    private void requireSessionAdmittedOnEdt(final Session session, final boolean copyExpectedOpen) throws Exception {
        onEdt(() -> {
            requireSessionAdmitted(session);
            if (!host.projectContains(session.document)
                    || (copyExpectedOpen
                            && session.copyDocument != null
                            && !host.projectContains(session.copyDocument))) {
                throw new SessionRejection(REVOKED_KEY);
            }
            return null;
        });
    }

    private void requireLiveDocument(final Session session) {
        if (host.currentDocument() != session.document || !host.projectContains(session.document)) {
            throw new SessionRejection(NOT_ADMITTED_KEY);
        }
    }

    private void requireLiveCopy(final Session session) {
        requireLiveCopy(session, FLATTEN_FAILED_KEY);
    }

    private void requireLiveCopy(final Session session, final String failureKey) {
        if (host.currentDocument() != session.copyDocument
                || !host.projectContains(session.copyDocument)
                || !host.projectContains(session.document)) {
            throw new SessionRejection(failureKey);
        }
    }

    /**
     * The live model source of the bound copy document — re-read from the document
     * (not the cached reference) and required to be the same source object carrying
     * the same live model instance captured at bind.
     */
    private Object requireCopyModelSource(final Session session) {
        return requireCopyModelSource(session, FLATTEN_FAILED_KEY);
    }

    private Object requireCopyModelSource(final Session session, final String failureKey) {
        final Object liveSource = host.documentModelSource(session.copyDocument);
        if (liveSource == null
                || liveSource != session.copyModelSource
                || host.modelSourceCurrentInstance(liveSource) != session.copyModelInstance) {
            throw new SessionRejection(failureKey);
        }
        return liveSource;
    }

    private Object resolveDeformer(final Object modelSource, final String guid) {
        for (Object deformer : host.allDeformers(modelSource)) {
            if (guid.equals(host.deformerGuid(deformer))) {
                return deformer;
            }
        }
        return null;
    }

    /**
     * Applies all planned settings identity rewrites in a single GUID-indexed pass
     * on the EDT: builds a GUID map once from {@code settings}, writes every planned
     * name and ID token, and reads back each entry to confirm.
     */
    private boolean applySettingsBatch(final List<?> settings, final Map<String, ProtectedExportPlan.Target> targets) {
        final Map<String, Object> byGuid = new LinkedHashMap<>();
        for (Object setting : settings) {
            final String guid = host.settingsGuid(setting);
            if (guid != null) {
                byGuid.putIfAbsent(guid, setting);
            }
        }
        for (Map.Entry<String, ProtectedExportPlan.Target> entry : targets.entrySet()) {
            final Object source = byGuid.get(entry.getKey());
            if (source == null) {
                return false;
            }
            final ProtectedExportPlan.Target target = entry.getValue();
            host.setSettingsName(source, target.name());
            host.setSettingsId(source, target.idToken());
            if (!target.name().equals(host.settingsName(source))
                    || !target.idToken().equals(host.settingsIdString(source))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Waits until the active document is a modeling document backed by {@code file}.
     * Subscribes to document lifecycle events before the initial EDT check so wakeups
     * cannot be missed. {@code cleanupContext} waits ignore the abort flag and remain
     * interrupt-tolerant — session teardown must still finish restoring the original.
     */
    private Object awaitBound(final Session session, final File file) throws Exception {
        return awaitBound(session, file, false);
    }

    private Object awaitBound(final Session session, final File file, final boolean cleanupContext) throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(bindTimeoutMillis);
        try (AutoCloseable subscription = lifecycleSubscription.subscribe(session::signalLifecycleWait)) {
            for (; ; ) {
                if (!cleanupContext && session.aborted.get()) {
                    return null;
                }
                final long observed = session.lifecycleSignalSequence();
                final Object document = readBoundDocument(file);
                if (document != null) {
                    return document;
                }
                if (!cleanupContext && session.aborted.get()) {
                    return null;
                }
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    return null;
                }
                if (!session.awaitLifecycleSignal(observed, remainingNanos, cleanupContext)) {
                    return readBoundDocument(file);
                }
            }
        }
    }

    private Object readBoundDocument(final File file) throws Exception {
        return onEdt(() -> {
            final Object current = host.currentDocument();
            return current != null && host.isModelingDocument(current) && file.equals(host.documentFile(current))
                    ? current
                    : null;
        });
    }

    /**
     * Closes the dirty copy through the proven mark-saved + native-close recipe.
     * A bind timeout can fire while the native open still lands afterwards, so a
     * missing {@code copyDocument} falls back to scanning the project's open
     * documents for one backed by the copy file.
     */
    private void closeCopy(final Session session) throws Exception {
        closeCopy(session, false);
    }

    private void closeCopy(final Session session, final boolean cleanupContext) throws Exception {
        Object copy = session.copyDocument;
        if (copy == null && session.copyFile != null) {
            copy = onEdt(() -> {
                for (Object document : host.projectDocuments()) {
                    if (session.copyFile.equals(host.documentFile(document))) {
                        return document;
                    }
                }
                return null;
            });
            if (copy != null) {
                session.copyDocument = copy;
            }
        }
        if (copy == null) {
            return;
        }
        final Object target = copy;
        try (AutoCloseable subscription = lifecycleSubscription.subscribe(session::signalLifecycleWait)) {
            onEdt(() -> {
                if (!host.projectContains(target)) {
                    return null;
                }
                host.markDocumentSaved(target);
                final Object content = host.documentFileContent(target);
                if (content != null) {
                    host.closeFileContent(content);
                }
                return null;
            });
            final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(bindTimeoutMillis);
            for (; ; ) {
                final long observed = session.lifecycleSignalSequence();
                final boolean detached = onEdt(() -> !host.projectContains(target));
                if (detached) {
                    break;
                }
                final long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    break;
                }
                if (!session.awaitLifecycleSignal(observed, remainingNanos, cleanupContext)) {
                    break;
                }
            }
        }
        if (onEdt(() -> host.projectContains(target))) {
            throw new SessionRejection(RESTORE_FAILED_KEY);
        }
        if (session.copyFile != null && session.copyFile.isFile() && !host.releaseFileHandleFor(session.copyFile)) {
            throw new SessionRejection(RESTORE_FAILED_KEY);
        }
        if (session.copyFile != null) {
            ProtectedExportStaging.deleteIfExists(session.copyFile.toPath());
            if (session.copyFile.isFile()) {
                throw new SessionRejection(RESTORE_FAILED_KEY);
            }
        }
    }

    /**
     * Terminal teardown shared by every exit path — success, failure and
     * cancellation. Reactivates the original document when a copy may have been
     * opened, closes the copy (including one that bound after a bind timeout),
     * removes task-owned files, and records every step that failed instead of
     * swallowing it. Idempotent: a retry after a partial pass completes whatever
     * is left.
     */
    private List<String> restoreSession(final Session session) {
        session.teardownLock.lock();
        try {
            return restoreSessionLocked(session);
        } finally {
            session.teardownLock.unlock();
        }
    }

    /**
     * Bounded variant for {@link #runTeardownFallback}: a worker wedged inside an
     * EDT call would otherwise park {@code close()} forever on the teardown
     * monitor. A failed acquisition surfaces as a cleanup error instead.
     */
    private List<String> restoreSessionBounded(final Session session, final long timeoutMillis) {
        boolean acquired = false;
        try {
            acquired = session.teardownLock.tryLock(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        if (!acquired) {
            return List.of("teardown-busy: worker still holds session teardown");
        }
        try {
            return restoreSessionLocked(session);
        } finally {
            session.teardownLock.unlock();
        }
    }

    private List<String> restoreSessionLocked(final Session session) {
        final List<String> errors = new ArrayList<>();
        if (session.copyFile != null) {
            try {
                restoreOriginalDocument(session, true);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                errors.add("restore-original: " + describe(failure));
            }
        }
        try {
            closeCopy(session, true);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            errors.add("close-copy: " + describe(failure));
        }
        try {
            ProtectedExportStaging.deleteRecursively(session.stagingDir);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            errors.add("staging: " + describe(failure));
        }
        session.originalRestored = verifyRestored(session, errors);
        if (session.copyFile != null && session.copyFile.isFile()) {
            errors.add("copy-file remains: " + session.copyFile);
        }
        if (session.stagingDir != null && Files.isDirectory(session.stagingDir)) {
            errors.add("staging remains: " + session.stagingDir);
        }
        return List.copyOf(errors);
    }

    /**
     * Verified end-state of the authoring session: the original document is the
     * active document again and every snapshotted invariant still holds. A session
     * that never reached preflight has no snapshot — then only document identity
     * is verifiable.
     */
    private boolean verifyRestored(final Session session, final List<String> errors) {
        try {
            return Boolean.TRUE.equals(onEdt(() -> {
                if (host.currentDocument() != session.document || !host.projectContains(session.document)) {
                    return false;
                }
                if (session.sourceMetadata == null) {
                    return true;
                }
                try {
                    return verifyInvariants(session);
                } catch (IOException failure) {
                    return false;
                }
            }));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            errors.add("verify-restored: " + describe(failure));
            return false;
        }
    }

    /** Compares snapshotted dirty flag, undo position, selection, and source file metadata on the EDT. */
    private boolean verifyInvariants(final Session session) throws IOException {
        final Object content = host.documentFileContent(session.document);
        final boolean modified = content != null && host.fileContentModified(content);
        final Object undo = host.documentUndoManager(session.document);
        final String undoSignature = undoPositionSignature(undo);
        final String selectionSignature = selectionSignature(session.document);
        if (session.originalModified != modified
                || !Objects.equals(session.originalUndoSignature, undoSignature)
                || !Objects.equals(session.originalSelectionSignature, selectionSignature)) {
            return false;
        }
        return readSourceMetadata(session.sourceFile.toPath()).equals(session.sourceMetadata);
    }

    private static SourceFileMetadata readSourceMetadata(final Path path) throws IOException {
        final BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
        return new SourceFileMetadata(attributes.fileKey(), attributes.size(), attributes.lastModifiedTime());
    }

    private void snapshotInvariants(final Session session) throws IOException {
        final Object content = host.documentFileContent(session.document);
        session.originalModified = content != null && host.fileContentModified(content);
        session.originalUndoSignature = undoPositionSignature(host.documentUndoManager(session.document));
        session.originalSelectionSignature = selectionSignature(session.document);
    }

    private String undoPositionSignature(final Object undoManager) {
        if (undoManager == null) {
            return "none";
        }
        return host.undoPosition(undoManager) + ":"
                + host.undoEditCount(undoManager) + ":"
                + host.undoCanUndo(undoManager);
    }

    private String selectionSignature(final Object document) {
        final Object selector = host.documentSelector(document);
        if (selector == null) {
            return "none";
        }
        final StringBuilder signature =
                new StringBuilder().append(host.selectedCount(selector)).append(':');
        for (Object item : host.selectedDeformers(selector)) {
            signature.append(System.identityHashCode(item)).append(',');
        }
        return signature.toString();
    }

    /**
     * Marshals work onto the EDT and unwraps the container exception so a
     * {@link SessionRejection} raised inside keeps its bounded failure identity.
     */
    private <T> T onEdt(final Callable<T> action) throws Exception {
        try {
            return edt.call(action);
        } catch (java.lang.reflect.InvocationTargetException | java.util.concurrent.ExecutionException wrapped) {
            final Throwable cause = wrapped.getCause();
            if (cause instanceof SessionRejection rejection) {
                throw rejection;
            }
            if (cause instanceof Exception exception) {
                throw exception;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw wrapped;
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        lastCapturedBehavior = null;
        worker.shutdownNow();
        final Session session = armed.getAndSet(null);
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
                runTeardownFallback(session);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            runTeardownFallback(session);
        }
    }

    /**
     * Teardown when the worker never delivered: cancel the report, run the shared
     * idempotent restore/cleanup on this thread, then deliver. Safe to enter while
     * the worker is still unwinding — {@link #restoreSession} serializes on the
     * session monitor and every step tolerates a second pass.
     */
    private void runTeardownFallback(final Session session) {
        if (session.reportDelivered.get()) {
            return;
        }
        if (session.pendingReport == null) {
            session.report(Phase.CANCELLED, false, EXPORT_CANCELLED_KEY);
        }
        session.cleanupErrors = restoreSessionBounded(session, 10_000L);
        session.deliverReport();
    }

    private record SourceFileMetadata(Object fileKey, long size, FileTime lastModifiedTime) {}

    /** Mutable per-run session state; only the worker thread mutates after arming. */
    private final class Session {
        final long id;
        final Object dialogOwner;
        final Object document;
        final Object modelSource;
        final File sourceFile;
        final long hostGeneration;
        final ProtectedExportPlanner planner;
        final ExportLifecycleCoordinator.Invocation exportInvocation;
        final CountDownLatch completion = new CountDownLatch(1);
        final java.util.concurrent.CompletableFuture<Void> exportDone = new java.util.concurrent.CompletableFuture<>();
        final AtomicBoolean innerDialogSeen = new AtomicBoolean();
        final AtomicBoolean aborted = new AtomicBoolean();
        final AtomicBoolean chooserCancelled = new AtomicBoolean();
        final AtomicBoolean redirectFired = new AtomicBoolean();
        final AtomicReference<Object> innerDialogOwner = new AtomicReference<>();
        final AtomicBoolean reportDelivered = new AtomicBoolean();
        final java.util.concurrent.locks.ReentrantLock teardownLock = new java.util.concurrent.locks.ReentrantLock();
        volatile Phase phase = Phase.ARMED;
        /** Planner input census of the authoring source; the copy must reproduce it. */
        volatile ProtectedExportCensus census;
        /** Plan admitted at preflight; the copy's flatten and obfuscation targets. */
        volatile ProtectedExportPlan plan;

        volatile SourceFileMetadata sourceMetadata;
        volatile String sourceSha256;
        volatile String modelGuid;
        volatile Instant exportedAt;
        volatile ProtectedExportWatermarkLedger.Entry pendingWatermarkEntry;
        volatile ProtectedExportHardeningPolicy hardeningPolicy = ProtectedExportHardeningPolicy.BASELINE;
        volatile boolean usesExtendedInterpolation;
        volatile List<String> flattenedDeformerGuids = List.of();
        volatile boolean allowSurvivingDeformers;
        volatile ProtectedExportStaging.HardeningValidation hardeningValidation =
                ProtectedExportStaging.HardeningValidation.NONE;
        volatile boolean originalModified;
        volatile String originalUndoSignature;
        volatile String originalSelectionSignature;
        volatile Path stagingDir;
        volatile File copyFile;
        volatile Object copyDocument;
        volatile Object copyModelSource;
        volatile Object copyModelInstance;
        volatile ProtectedExportModelCensus.ModelCensus originalCensus;
        volatile ProtectedExportModelCensus.ModelCensus censusBefore;
        volatile File realPick;
        volatile File stagedPick;
        volatile CubismMocExport inMemoryExport;
        volatile List<ProtectedExportTexturePage> stagedTexturePages = List.of();
        volatile List<String> stagedPaths = List.of();
        volatile List<Path> stagedFiles = List.of();
        volatile Set<String> expectedDrawableIds = Set.of();
        volatile ProtectedExportStaging.BehaviorSnapshot originalBehavior;
        volatile ProtectedExportStaging.BehaviorSnapshot behavior;
        volatile Map<String, ProtectedExportStaging.ParameterExpectation> expectedParameters = Map.of();
        /**
         * Post-mutation staged contract: same identity fields as
         * {@link #expectedParameters} but key positions from the ArtMesh-carrier
         * union only — the sole carriers that serialize moc3 key positions.
         */
        volatile Map<String, ProtectedExportStaging.ParameterExpectation> stagedParameters = Map.of();

        volatile Set<String> expectedPartIds = Set.of();
        volatile Set<String> expectedGlueIds = Set.of();
        /**
         * Staged physics contract in the host's settings-list order: every
         * physics3.json setting must carry its token pair plus the pinned
         * behavior signature, and the Meta block must reproduce the
         * settings-set tokens in {@link #expectedPhysicsSet}.
         */
        volatile List<ProtectedExportStaging.PhysicsSettingExpectation> expectedPhysicsSettings = List.of();

        volatile List<String> expectedPhysicsSet = List.of();
        volatile List<Path> publishedFiles = List.of();
        volatile boolean originalRestored;
        volatile List<String> cleanupErrors = List.of();
        /**
         * Bounded flatten diagnostics appended to a behavior-drift rejection
         * detail — per-deformer binding and children counts that pinpoint
         * which deformer diverged on the real host.
         */
        final StringBuilder flattenDiag = new StringBuilder(4096);

        final ReentrantLock lifecycleWaitLock = new ReentrantLock();
        final Condition lifecycleWaitChanged = lifecycleWaitLock.newCondition();
        long lifecycleSignalSequence;

        volatile Report pendingReport;

        Session(
                final long id,
                final Object dialogOwner,
                final Object document,
                final Object modelSource,
                final File sourceFile,
                final long hostGeneration,
                final ProtectedExportPlanner planner,
                final ExportLifecycleCoordinator.Invocation exportInvocation) {
            this.id = id;
            this.dialogOwner = dialogOwner;
            this.document = document;
            this.modelSource = modelSource;
            this.sourceFile = sourceFile;
            this.hostGeneration = hostGeneration;
            this.planner = planner;
            this.exportInvocation = exportInvocation;
        }

        File stagingPick(final File realPick) {
            final Path dir = stagingDir == null ? stagingRoot : stagingDir;
            return dir.resolve(realPick.getName()).toFile();
        }

        void report(final Phase reached, final boolean published, final String failureKey) {
            report(reached, published, failureKey, null);
        }

        void report(final Phase reached, final boolean published, final String failureKey, final String failureDetail) {
            phase = reached;
            // The terminal report is delivered only after teardown: restoration
            // and cleanup outcomes are attached at delivery time so a published,
            // failed or cancelled report always carries verified cleanup state.
            pendingReport =
                    new Report(id, reached, published, failureKey, publishedFiles, failureDetail, false, List.of());
        }

        void deliverReport() {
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
            final ExportLifecycleCoordinator coordinator = exportLifecycleCoordinator;
            if (coordinator != null && exportInvocation != null) {
                final Optional<String> targetName = ExportLifecycleCoordinator.sanitizeTargetName(realPick);
                if (report.published()) {
                    coordinator.complete(exportInvocation, true, Optional.empty(), targetName);
                } else {
                    final String failureKey =
                            report.failureKey() != null ? report.failureKey() : "protected-export.failed";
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

        void fail(final String failureKey) {
            fail(failureKey, null);
        }

        void fail(final String failureKey, final String failureDetail) {
            report(
                    EXPORT_CANCELLED_KEY.equals(failureKey) ? Phase.CANCELLED : Phase.FAILED,
                    false,
                    failureKey,
                    failureDetail);
        }

        long lifecycleSignalSequence() {
            lifecycleWaitLock.lock();
            try {
                return lifecycleSignalSequence;
            } finally {
                lifecycleWaitLock.unlock();
            }
        }

        void signalLifecycleWait() {
            lifecycleWaitLock.lock();
            try {
                lifecycleSignalSequence++;
                lifecycleWaitChanged.signalAll();
            } finally {
                lifecycleWaitLock.unlock();
            }
        }

        boolean awaitLifecycleSignal(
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

    /**
     * Bounded detail for a failed publish: the primary IOException plus up to
     * four suppressed diagnostics. A suppressed {@link
     * ProtectedExportStaging.RetainedRecoveryException} is instead emitted as
     * {@code recovery-path:} with the path verbatim — the recovery location must
     * stay complete to be usable and is never displaced by the suppressed cap.
     */
    private static String describePublishFailure(final IOException failure) {
        final StringBuilder detail = new StringBuilder(describe(failure));
        int reported = 0;
        int omitted = 0;
        for (final Throwable entry : failure.getSuppressed()) {
            if (entry instanceof ProtectedExportStaging.RetainedRecoveryException retained) {
                detail.append(" | recovery-path: ").append(retained.retainedPath());
            } else if (reported < 4) {
                reported++;
                detail.append(" | suppressed: ").append(describe(entry));
            } else {
                omitted++;
            }
        }
        if (omitted > 0) {
            detail.append(" | +").append(omitted).append(" more suppressed");
        }
        return detail.toString();
    }

    /**
     * Bounded one-line description of an unexpected failure for the terminal
     * report — class plus a truncated message, never a stack trace.
     */
    private static String describe(final Throwable failure) {
        final String message = failure.getMessage();
        final String text = failure.getClass().getName()
                + (message == null ? "" : ": " + message.replaceAll("\\s+", " ").strip());
        return text.length() > 200 ? text.substring(0, 200) : text;
    }
}
