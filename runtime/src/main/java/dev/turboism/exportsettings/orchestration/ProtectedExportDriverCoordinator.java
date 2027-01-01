package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.watermark.OrchestrationHardeningPolicy;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Coordinates the per-export watermark prompt, programmatic native export re-drive,
 * completion await/staging, and post-publish watermark ledger recording.
 *
 * @param <T> preloaded texture page type owned by the exportsettings package
 */
public final class ProtectedExportDriverCoordinator<T> {

    /**
     * Result of staging an in-memory MOC export bundle to disk.
     *
     * @param <T> preloaded texture page type
     * @param stagedPaths staged file paths relative to or inside the staging directory
     * @param texturePages preloaded texture pages staged alongside the MOC3
     */
    public record StagedBundle<T>(List<String> stagedPaths, List<T> texturePages) {}

    /**
     * Per-export watermark prompt request payload decoupled from Swing dialog types.
     *
     * @param exportedAt timestamp recorded for the export session
     * @param seed model GUID or source file SHA-256 fallback seed
     * @param modelName model file stem
     * @param initialAuthor default author value
     * @param initialRecipient default recipient value
     * @param initialNote default note value
     * @param initialTemplate default watermark payload template
     * @param watermarkSecret creator-owned watermark secret salt
     * @param locale UI locale for the prompt
     * @param watermarkEnabled whether invisible watermarking is enabled
     * @param visibleWatermarkEnabled whether visible watermarking is enabled
     * @param initialVisibleWatermarkText default visible watermark text template
     */
    public record WatermarkPromptRequest(
            Instant exportedAt,
            String seed,
            String modelName,
            String initialAuthor,
            String initialRecipient,
            String initialNote,
            String initialTemplate,
            String watermarkSecret,
            Locale locale,
            boolean watermarkEnabled,
            boolean visibleWatermarkEnabled,
            String initialVisibleWatermarkText) {}

    /**
     * Confirmed session-scoped watermark metadata returned by {@link WatermarkPrompter}.
     *
     * @param author confirmed author string
     * @param recipient confirmed recipient string
     * @param note confirmed note string
     * @param payloadTemplate confirmed payload template
     * @param visibleWatermarkText confirmed visible watermark text template
     */
    public record WatermarkPromptResult(
            String author, String recipient, String note, String payloadTemplate, String visibleWatermarkText) {}

    /** Optional per-export prompt callback collecting session-scoped watermark metadata. */
    @FunctionalInterface
    public interface WatermarkPrompter {
        /**
         * Prompts the creator for session-scoped watermark metadata.
         *
         * @param request prompt request context
         * @return confirmed watermark metadata, or empty when cancelled
         */
        Optional<WatermarkPromptResult> prompt(WatermarkPromptRequest request);
    }

    /**
     * Stages an extracted in-memory export to the session staging pick path.
     *
     * @param <T> preloaded texture page type
     */
    @FunctionalInterface
    public interface InMemoryStager<T> {
        /**
         * Materializes {@code extracted} into {@code stagedPick}.
         *
         * @param extracted in-memory MOC export bundle
         * @param stagedPick target staged pick file
         * @return staged paths and preloaded texture pages
         * @throws IOException if staging fails
         */
        StagedBundle<T> stage(CubismMocExport extracted, File stagedPick) throws IOException;
    }

    /** Revocation barrier marshalled onto the EDT. */
    @FunctionalInterface
    public interface AdmissionBarrier {
        /**
         * Verifies session admission on the EDT before continuing.
         *
         * @param session active export session
         * @param copyExpectedOpen whether the disposable copy document must still be open
         * @throws Exception if EDT marshalling fails
         */
        void requireAdmittedOnEdt(ProtectedExportSession<?, ?, ?, ?, ?, ?> session, boolean copyExpectedOpen)
                throws Exception;
    }

    private final ProtectedExportHostPort host;
    private final OrchestrationEdtDispatcher edt;
    private final AtomicBoolean exportWindow;
    private final AtomicBoolean closed;
    private final Supplier<ProtectedExportSession<?, ?, ?, ?, ?, ?>> armedSupplier;
    private final LongSupplier hostGeneration;
    private final BooleanSupplier optionBindingLive;
    private final long exportCallbackTimeoutMillis;
    private final WatermarkPrompter watermarkPrompter;
    private final Consumer<Object> watermarkLedgerRecorder;
    private final Locale locale;
    private final Consumer<ProtectedExportSession<?, ?, ?, ?, ?, ?>> requireExportLive;
    private final AdmissionBarrier admissionBarrier;
    private final Function<File, String> mocFileStemResolver;
    private final Function<String, String> modelNameStemResolver;
    private final InMemoryStager<T> inMemoryStager;

    /**
     * Creates an export-driver and watermark prompt coordinator.
     *
     * @param host host model operations port
     * @param edt EDT marshalling dispatcher
     * @param exportWindow flag active while programmatic export is running
     * @param closed orchestrator closed flag
     * @param armedSupplier supplier returning the currently armed session
     * @param hostGeneration current host generation supplier
     * @param optionBindingLive supplier reporting whether the option binding is live
     * @param exportCallbackTimeoutMillis timeout waiting for native export completion
     * @param watermarkPrompter per-export watermark metadata prompter
     * @param watermarkLedgerRecorder callback persisting watermark ledger entries
     * @param locale UI locale for prompts
     * @param requireExportLive callback asserting the session has not been cancelled or revoked
     * @param admissionBarrier EDT admission verification barrier
     * @param mocFileStemResolver resolves the MOC3 file stem from a staged pick file
     * @param modelNameStemResolver resolves the model stem from a source file name
     * @param inMemoryStager stages extracted in-memory exports to disk
     */
    public ProtectedExportDriverCoordinator(
            final ProtectedExportHostPort host,
            final OrchestrationEdtDispatcher edt,
            final AtomicBoolean exportWindow,
            final AtomicBoolean closed,
            final Supplier<ProtectedExportSession<?, ?, ?, ?, ?, ?>> armedSupplier,
            final LongSupplier hostGeneration,
            final BooleanSupplier optionBindingLive,
            final long exportCallbackTimeoutMillis,
            final WatermarkPrompter watermarkPrompter,
            final Consumer<Object> watermarkLedgerRecorder,
            final Locale locale,
            final Consumer<ProtectedExportSession<?, ?, ?, ?, ?, ?>> requireExportLive,
            final AdmissionBarrier admissionBarrier,
            final Function<File, String> mocFileStemResolver,
            final Function<String, String> modelNameStemResolver,
            final InMemoryStager<T> inMemoryStager) {
        this.host = Objects.requireNonNull(host, "host");
        this.edt = Objects.requireNonNull(edt, "edt");
        this.exportWindow = Objects.requireNonNull(exportWindow, "exportWindow");
        this.closed = Objects.requireNonNull(closed, "closed");
        this.armedSupplier = Objects.requireNonNull(armedSupplier, "armedSupplier");
        this.hostGeneration = Objects.requireNonNull(hostGeneration, "hostGeneration");
        this.optionBindingLive = Objects.requireNonNull(optionBindingLive, "optionBindingLive");
        this.exportCallbackTimeoutMillis = exportCallbackTimeoutMillis;
        this.watermarkPrompter = Objects.requireNonNull(watermarkPrompter, "watermarkPrompter");
        this.watermarkLedgerRecorder = Objects.requireNonNull(watermarkLedgerRecorder, "watermarkLedgerRecorder");
        this.locale = Objects.requireNonNull(locale, "locale");
        this.requireExportLive = Objects.requireNonNull(requireExportLive, "requireExportLive");
        this.admissionBarrier = Objects.requireNonNull(admissionBarrier, "admissionBarrier");
        this.mocFileStemResolver = Objects.requireNonNull(mocFileStemResolver, "mocFileStemResolver");
        this.modelNameStemResolver = Objects.requireNonNull(modelNameStemResolver, "modelNameStemResolver");
        this.inMemoryStager = Objects.requireNonNull(inMemoryStager, "inMemoryStager");
    }

    /**
     * Prompts the creator for session-scoped watermark metadata when enabled by policy.
     *
     * @param session active export session
     * @throws Exception if EDT admission verification fails
     */
    public void promptWatermarkIfEnabled(final ProtectedExportSession<?, ?, ?, ?, ?, ?> session) throws Exception {
        final OrchestrationHardeningPolicy policy = session.hardeningPolicy;
        if ((!policy.watermarkEnabled() && !policy.visibleWatermarkEnabled()) || !policy.watermarkPromptOnExport()) {
            return;
        }
        final String seed =
                (session.modelGuid != null && !session.modelGuid.isBlank()) ? session.modelGuid : session.sourceSha256;
        final String modelName = modelNameStemResolver.apply(session.sourceFile.getName());
        final WatermarkPromptRequest request = new WatermarkPromptRequest(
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
        final Optional<WatermarkPromptResult> response = watermarkPrompter.prompt(request);
        if (response == null || response.isEmpty()) {
            throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_CANCELLED_KEY);
        }
        admissionBarrier.requireAdmittedOnEdt(session, false);
        final WatermarkPromptResult input = response.orElseThrow();
        final String effectiveVisibleText =
                input.visibleWatermarkText().isBlank() ? policy.visibleWatermarkText() : input.visibleWatermarkText();
        session.hardeningPolicy = policy.withWatermarkOverride(
                input.author(), input.recipient(), input.note(), input.payloadTemplate(), effectiveVisibleText);
    }

    /**
     * Drives the programmatic native export on the EDT into session-owned staging.
     *
     * @param session active export session
     * @throws Exception if destination resolution fails
     */
    public void driveExport(final ProtectedExportSession<?, T, ?, ?, ?, ?> session) throws Exception {
        final File destination = host.resolveExportDestination(session.sourceFile);
        if (destination == null) {
            session.chooserCancelled.set(true);
            session.exportDone.complete(null);
            session.phase = OrchestrationPhase.EXPORT_DRIVEN;
            return;
        }
        session.realPick = destination;
        final File stagedPick = session.stagingPick(destination);
        exportWindow.set(true);
        try {
            edt.submit(() -> {
                try {
                    requireExportLive.accept(session);
                    final String modelStem = mocFileStemResolver.apply(stagedPick);
                    final CubismMocExport inMemory = host.exportMocInMemoryProgrammatically(
                            session.copyModelSource, session.copyModelInstance, modelStem, stagedPick.getName());
                    if (inMemory != null) {
                        requireExportLive.accept(session);
                        if (armedSupplier.get() == session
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
                        requireExportLive.accept(session);
                        if (written != null
                                && armedSupplier.get() == session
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
        session.phase = OrchestrationPhase.EXPORT_DRIVEN;
    }

    /**
     * Waits for native export completion and materializes any in-memory bundle to staging.
     *
     * @param session active export session
     * @throws Exception if export waiting, admission checks, or staging fails
     */
    public void awaitCompletion(final ProtectedExportSession<?, T, ?, ?, ?, ?> session) throws Exception {
        try {
            if (session.aborted.get() || session.chooserCancelled.get()) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_CANCELLED_KEY);
            }
            final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(exportCallbackTimeoutMillis);
            try {
                session.exportDone.get(exportCallbackTimeoutMillis, TimeUnit.MILLISECONDS);
            } catch (TimeoutException timeout) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_TIMEOUT_KEY);
            } catch (ExecutionException wrapped) {
                final Throwable cause = wrapped.getCause();
                if (cause instanceof OrchestrationRejection rejection) {
                    throw rejection;
                }
                throw new OrchestrationRejection(
                        ProtectedExportFailureKeys.EXPORT_FAILED_KEY, SourceFileMetadata.describe(cause));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_FAILED_KEY);
            }
            if (session.aborted.get() || session.chooserCancelled.get()) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_CANCELLED_KEY);
            }
            admissionBarrier.requireAdmittedOnEdt(session, true);
            final long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0 || !session.completion.await(remaining, TimeUnit.MILLISECONDS)) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_TIMEOUT_KEY);
            }
            requireExportLive.accept(session);
            admissionBarrier.requireAdmittedOnEdt(session, true);
            final CubismMocExport extracted = session.inMemoryExport;
            if (extracted != null) {
                session.inMemoryExport = null;
                try {
                    final StagedBundle<T> bundle = inMemoryStager.stage(extracted, session.stagedPick);
                    session.stagedPaths = bundle.stagedPaths();
                    session.stagedTexturePages = bundle.texturePages();
                } catch (IOException | RuntimeException failure) {
                    throw new OrchestrationRejection(
                            ProtectedExportFailureKeys.EXPORT_FAILED_KEY, SourceFileMetadata.describe(failure));
                }
            }
            if (session.stagedPick == null || session.stagedPaths.isEmpty()) {
                throw new OrchestrationRejection(ProtectedExportFailureKeys.EXPORT_FAILED_KEY);
            }
            session.phase = OrchestrationPhase.STAGED;
        } finally {
            exportWindow.set(false);
        }
    }

    /**
     * Records watermark ledger metadata safely without disturbing an already-published export.
     *
     * @param entry pending watermark ledger entry, or {@code null} when none was produced
     */
    public void recordWatermarkLedgerSafely(final Object entry) {
        if (entry == null) {
            return;
        }
        try {
            watermarkLedgerRecorder.accept(entry);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }
}
