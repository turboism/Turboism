package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.ProtectedExportHardeningPolicy;
import dev.turboism.exportsettings.ProtectedExportHostOperations;
import dev.turboism.exportsettings.ProtectedExportOrchestrator;
import dev.turboism.exportsettings.ProtectedExportOrchestrator.EdtDispatcher;
import dev.turboism.exportsettings.ProtectedExportOrchestrator.Phase;
import dev.turboism.exportsettings.ProtectedExportOrchestrator.WatermarkLedgerSink;
import dev.turboism.exportsettings.ProtectedExportOrchestrator.WatermarkPrompt;
import dev.turboism.exportsettings.ProtectedExportWatermarkLedger;
import dev.turboism.exportsettings.ProtectedExportWatermarkPromptDialog;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import java.io.File;
import java.io.IOException;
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

    /** Result of staging an in-memory MOC export bundle to disk. */
    public record StagedBundle<T>(List<String> stagedPaths, List<T> texturePages) {}

    /** Stages an extracted in-memory export to the session staging pick path. */
    @FunctionalInterface
    public interface InMemoryStager<T> {
        StagedBundle<T> stage(CubismMocExport extracted, File stagedPick) throws IOException;
    }

    /** Revocation barrier marshalled onto the EDT. */
    @FunctionalInterface
    public interface AdmissionBarrier {
        void requireAdmittedOnEdt(ProtectedExportSession<?, ?, ?> session, boolean copyExpectedOpen) throws Exception;
    }

    private final ProtectedExportHostOperations host;
    private final EdtDispatcher edt;
    private final AtomicBoolean exportWindow;
    private final AtomicBoolean closed;
    private final Supplier<ProtectedExportSession<?, ?, ?>> armedSupplier;
    private final LongSupplier hostGeneration;
    private final BooleanSupplier optionBindingLive;
    private final long exportCallbackTimeoutMillis;
    private final WatermarkPrompt watermarkPrompt;
    private final WatermarkLedgerSink watermarkLedgerSink;
    private final Locale locale;
    private final Consumer<ProtectedExportSession<?, ?, ?>> requireExportLive;
    private final AdmissionBarrier admissionBarrier;
    private final Function<File, String> mocFileStemResolver;
    private final Function<String, String> modelNameStemResolver;
    private final InMemoryStager<T> inMemoryStager;

    /** Creates an export-driver and watermark prompt coordinator. */
    public ProtectedExportDriverCoordinator(
            final ProtectedExportHostOperations host,
            final EdtDispatcher edt,
            final AtomicBoolean exportWindow,
            final AtomicBoolean closed,
            final Supplier<ProtectedExportSession<?, ?, ?>> armedSupplier,
            final LongSupplier hostGeneration,
            final BooleanSupplier optionBindingLive,
            final long exportCallbackTimeoutMillis,
            final WatermarkPrompt watermarkPrompt,
            final WatermarkLedgerSink watermarkLedgerSink,
            final Locale locale,
            final Consumer<ProtectedExportSession<?, ?, ?>> requireExportLive,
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
        this.watermarkPrompt = Objects.requireNonNull(watermarkPrompt, "watermarkPrompt");
        this.watermarkLedgerSink = Objects.requireNonNull(watermarkLedgerSink, "watermarkLedgerSink");
        this.locale = Objects.requireNonNull(locale, "locale");
        this.requireExportLive = Objects.requireNonNull(requireExportLive, "requireExportLive");
        this.admissionBarrier = Objects.requireNonNull(admissionBarrier, "admissionBarrier");
        this.mocFileStemResolver = Objects.requireNonNull(mocFileStemResolver, "mocFileStemResolver");
        this.modelNameStemResolver = Objects.requireNonNull(modelNameStemResolver, "modelNameStemResolver");
        this.inMemoryStager = Objects.requireNonNull(inMemoryStager, "inMemoryStager");
    }

    /** Prompts the creator for session-scoped watermark metadata when enabled by policy. */
    public void promptWatermarkIfEnabled(final ProtectedExportSession<?, ?, ?> session) throws Exception {
        final ProtectedExportHardeningPolicy policy = session.hardeningPolicy;
        if ((!policy.watermarkEnabled() && !policy.visibleWatermarkEnabled()) || !policy.watermarkPromptOnExport()) {
            return;
        }
        final String seed =
                (session.modelGuid != null && !session.modelGuid.isBlank()) ? session.modelGuid : session.sourceSha256;
        final String modelName = modelNameStemResolver.apply(session.sourceFile.getName());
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
            throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_CANCELLED_KEY);
        }
        admissionBarrier.requireAdmittedOnEdt(session, false);
        final ProtectedExportWatermarkPromptDialog.WatermarkInput input = response.orElseThrow();
        final String effectiveVisibleText =
                input.visibleWatermarkText().isBlank() ? policy.visibleWatermarkText() : input.visibleWatermarkText();
        session.hardeningPolicy = policy.withWatermarkOverride(
                input.author(), input.recipient(), input.note(), input.payloadTemplate(), effectiveVisibleText);
    }

    /** Drives the programmatic native export on the EDT into session-owned staging. */
    public void driveExport(final ProtectedExportSession<?, T, ?> session) throws Exception {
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
        session.phase = Phase.EXPORT_DRIVEN;
    }

    /** Waits for native export completion and materializes any in-memory bundle to staging. */
    public void awaitCompletion(final ProtectedExportSession<?, T, ?> session) throws Exception {
        try {
            if (session.aborted.get() || session.chooserCancelled.get()) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_CANCELLED_KEY);
            }
            final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(exportCallbackTimeoutMillis);
            try {
                session.exportDone.get(exportCallbackTimeoutMillis, TimeUnit.MILLISECONDS);
            } catch (TimeoutException timeout) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_TIMEOUT_KEY);
            } catch (ExecutionException wrapped) {
                final Throwable cause = wrapped.getCause();
                if (cause instanceof OrchestrationRejection rejection) {
                    throw rejection;
                }
                throw new OrchestrationRejection(
                        ProtectedExportOrchestrator.EXPORT_FAILED_KEY, SourceFileMetadata.describe(cause));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_FAILED_KEY);
            }
            if (session.aborted.get() || session.chooserCancelled.get()) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_CANCELLED_KEY);
            }
            admissionBarrier.requireAdmittedOnEdt(session, true);
            final long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0 || !session.completion.await(remaining, TimeUnit.MILLISECONDS)) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_TIMEOUT_KEY);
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
                            ProtectedExportOrchestrator.EXPORT_FAILED_KEY, SourceFileMetadata.describe(failure));
                }
            }
            if (session.stagedPick == null || session.stagedPaths.isEmpty()) {
                throw new OrchestrationRejection(ProtectedExportOrchestrator.EXPORT_FAILED_KEY);
            }
            session.phase = Phase.STAGED;
        } finally {
            exportWindow.set(false);
        }
    }

    /** Records watermark ledger metadata safely without disturbing an already-published export. */
    public void recordWatermarkLedgerSafely(final ProtectedExportWatermarkLedger.Entry entry) {
        if (entry == null) {
            return;
        }
        try {
            watermarkLedgerSink.record(entry);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }
}
