package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Package-private semantic and programmatic-export lifecycle helpers shared by facade adapters. */
final class CubismFacadeLifecycleSupport {

    private static final String EXPORT_UNAVAILABLE_FAILURE = "UNAVAILABLE";
    private static final String EXPORT_CANCELLED_FALLBACK = "cancelled";

    private CubismFacadeLifecycleSupport() {}

    static <T> void runSemantic(
            final CubismFacadeImpl facade,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> state,
            final Runnable invocation) {
        facade.editorObjectLifecycle
                .semantic()
                .runComparing(operation, CubismOperationOrigin.TURBOISM_API, Optional.of(subjectId), state, invocation);
    }

    static <T> void runSemanticComparingTo(
            final CubismFacadeImpl facade,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> state,
            final T finalState,
            final Runnable invocation) {
        facade.editorObjectLifecycle
                .semantic()
                .runComparingTo(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        Optional.of(subjectId),
                        state,
                        finalState,
                        invocation);
    }

    static void runSemanticConfirmed(
            final CubismFacadeImpl facade,
            final CubismOperation operation,
            final String subjectId,
            final Runnable invocation) {
        runSemanticWithOutcome(
                facade,
                operation,
                subjectId,
                () -> {
                    Objects.requireNonNull(invocation, "invocation").run();
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    static <T> T runSemanticWithOutcome(
            final CubismFacadeImpl facade,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> invocation) {
        return runSemanticWithOutcome(facade, operation, subjectId, invocation, result -> true);
    }

    static <T> T runSemanticWithOutcome(
            final CubismFacadeImpl facade,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> invocation,
            final Predicate<T> confirmedPredicate) {
        return facade.editorObjectLifecycle
                .semantic()
                .runWithOutcome(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        confirmedPredicate);
    }

    static <T> CompletionStage<T> runSemanticAsyncWithOutcome(
            final CubismFacadeImpl facade,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<? extends CompletionStage<T>> invocation) {
        return facade.editorObjectLifecycle
                .semantic()
                .runAsyncWithOutcome(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        result -> true);
    }

    static <T> T runVetoGuardedSemantic(
            final CubismFacadeImpl facade,
            final Object delegate,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> invocation,
            final Predicate<T> confirmedPredicate) {
        if (DeferredSemanticLifecycleScope.isVetoGuarded(delegate)) {
            return DeferredSemanticLifecycleScope.withDeferredSemantic(
                    action -> facade.editorObjectLifecycle
                            .semantic()
                            .runWithOutcome(
                                    operation,
                                    CubismOperationOrigin.TURBOISM_API,
                                    optionalSubjectId(subjectId),
                                    action::getAsBoolean,
                                    Boolean::booleanValue),
                    invocation);
        }
        return runSemanticWithOutcome(facade, operation, subjectId, invocation, confirmedPredicate);
    }

    static <T> void runVetoGuardedSemantic(
            final CubismFacadeImpl facade,
            final Object delegate,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<T> state,
            final Runnable invocation) {
        if (DeferredSemanticLifecycleScope.isVetoGuarded(delegate)) {
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    action -> facade.editorObjectLifecycle
                            .semantic()
                            .runComparing(
                                    operation,
                                    CubismOperationOrigin.TURBOISM_API,
                                    optionalSubjectId(subjectId),
                                    state,
                                    () -> {
                                        final boolean ignored = action.getAsBoolean();
                                    }),
                    () -> {
                        invocation.run();
                        return Boolean.TRUE;
                    });
            return;
        }
        runSemantic(facade, operation, subjectId, state, invocation);
    }

    static void runVetoGuardedSemanticConfirmed(
            final CubismFacadeImpl facade,
            final Object delegate,
            final CubismOperation operation,
            final String subjectId,
            final Runnable invocation) {
        if (DeferredSemanticLifecycleScope.isVetoGuarded(delegate)) {
            DeferredSemanticLifecycleScope.withDeferredSemantic(
                    action -> facade.editorObjectLifecycle
                            .semantic()
                            .runWithOutcome(
                                    operation,
                                    CubismOperationOrigin.TURBOISM_API,
                                    optionalSubjectId(subjectId),
                                    action::getAsBoolean,
                                    Boolean::booleanValue),
                    () -> {
                        invocation.run();
                        return Boolean.TRUE;
                    });
            return;
        }
        runSemanticConfirmed(facade, operation, subjectId, invocation);
    }

    static <T> CompletionStage<T> runVetoGuardedSemanticAsync(
            final CubismFacadeImpl facade,
            final Object delegate,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<? extends CompletionStage<T>> invocation) {
        return runVetoGuardedSemanticAsync(facade, delegate, operation, subjectId, invocation, result -> true);
    }

    static <T> CompletionStage<T> runVetoGuardedSemanticAsync(
            final CubismFacadeImpl facade,
            final Object delegate,
            final CubismOperation operation,
            final String subjectId,
            final Supplier<? extends CompletionStage<T>> invocation,
            final Predicate<T> confirmedPredicate) {
        if (DeferredSemanticLifecycleScope.isVetoGuarded(delegate)) {
            return DeferredSemanticLifecycleScope.withDeferredSemanticAsync(
                    new DeferredSemanticLifecycleScope.AsyncConfirmedRunner() {
                        @Override
                        public <R> CompletionStage<R> run(
                                final Supplier<? extends CompletionStage<R>> admittedInvocation,
                                final Predicate<R> admittedConfirmed) {
                            return facade.editorObjectLifecycle
                                    .semantic()
                                    .runAsyncWithOutcome(
                                            operation,
                                            CubismOperationOrigin.TURBOISM_API,
                                            optionalSubjectId(subjectId),
                                            admittedInvocation,
                                            admittedConfirmed);
                        }
                    },
                    invocation);
        }
        return facade.editorObjectLifecycle
                .semantic()
                .runAsyncWithOutcome(
                        operation,
                        CubismOperationOrigin.TURBOISM_API,
                        optionalSubjectId(subjectId),
                        invocation,
                        confirmedPredicate);
    }

    record DeferredProgrammaticExport(
            ExportLifecycleCoordinator coordinator, ExportLifecycleCoordinator.Invocation invocation) {}

    static DeferredProgrammaticExport beginDeferredProgrammaticExport(
            final CubismFacadeImpl facade,
            final ExportLifecycleEvent.Kind kind,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId) {
        final ExportLifecycleCoordinator exportLifecycle =
                facade.editorObjectLifecycle == null ? null : facade.editorObjectLifecycle.exportLifecycle();
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return null;
        }
        final ExportLifecycleEvent.Descriptor descriptor = buildProgrammaticExportDescriptor(
                facade,
                kind,
                ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT,
                explicitModelId,
                targetName,
                commandId);
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.beginDeferred(descriptor);
        if (invocation.isCancelled()) {
            final String reason = invocation.cancellationReason().orElse(EXPORT_CANCELLED_FALLBACK);
            throw new IllegalStateException("Export was vetoed (" + commandId + "): " + reason);
        }
        return new DeferredProgrammaticExport(exportLifecycle, invocation);
    }

    static <T> T runActivatedProgrammaticExport(
            final DeferredProgrammaticExport deferred, final Supplier<T> action, final Predicate<T> successPredicate) {
        if (deferred == null) {
            return action.get();
        }
        deferred.coordinator().activateBefore(deferred.invocation());
        return executeProgrammaticExport(deferred.coordinator(), deferred.invocation(), action, successPredicate);
    }

    static <T> T runProgrammaticExport(
            final CubismFacadeImpl facade,
            final ExportLifecycleEvent.Kind kind,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId,
            final Supplier<T> action,
            final Predicate<T> successPredicate) {
        final ExportLifecycleCoordinator exportLifecycle =
                facade.editorObjectLifecycle == null ? null : facade.editorObjectLifecycle.exportLifecycle();
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return action.get();
        }
        final ExportLifecycleEvent.Descriptor descriptor = buildProgrammaticExportDescriptor(
                facade,
                kind,
                ExportLifecycleEvent.Origin.SDK_PROGRAMMATIC_EXPORT,
                explicitModelId,
                targetName,
                commandId);
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            final String reason = invocation.cancellationReason().orElse(EXPORT_CANCELLED_FALLBACK);
            throw new IllegalStateException("Export was vetoed (" + commandId + "): " + reason);
        }
        return executeProgrammaticExport(exportLifecycle, invocation, action, successPredicate);
    }

    private static <T> T executeProgrammaticExport(
            final ExportLifecycleCoordinator exportLifecycle,
            final ExportLifecycleCoordinator.Invocation invocation,
            final Supplier<T> action,
            final Predicate<T> successPredicate) {
        final T result;
        try {
            result = exportLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        final boolean succeeded;
        try {
            succeeded = successPredicate.test(result);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        exportLifecycle.complete(
                invocation, succeeded, succeeded ? Optional.empty() : Optional.of(EXPORT_UNAVAILABLE_FAILURE));
        return result;
    }

    static <T> CompletionStage<T> runProgrammaticExportAsync(
            final CubismFacadeImpl facade,
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId,
            final Supplier<? extends CompletionStage<T>> action,
            final Predicate<T> successPredicate) {
        final ExportLifecycleCoordinator exportLifecycle =
                facade.editorObjectLifecycle == null ? null : facade.editorObjectLifecycle.exportLifecycle();
        if (exportLifecycle == null || exportLifecycle.isActiveOnCurrentThread()) {
            return action.get();
        }
        final ExportLifecycleEvent.Descriptor descriptor =
                buildProgrammaticExportDescriptor(facade, kind, origin, explicitModelId, targetName, commandId);
        final ExportLifecycleCoordinator.Invocation invocation = exportLifecycle.begin(descriptor);
        if (invocation.isCancelled()) {
            final String reason = invocation.cancellationReason().orElse(EXPORT_CANCELLED_FALLBACK);
            throw new IllegalStateException("Export was vetoed (" + commandId + "): " + reason);
        }
        final CompletionStage<T> stage;
        try {
            stage = exportLifecycle.runWithinActiveScope(action);
        } catch (RuntimeException | Error failure) {
            exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(failure)));
            throw failure;
        }
        if (stage == null) {
            exportLifecycle.complete(invocation, false, Optional.of(EXPORT_UNAVAILABLE_FAILURE));
            return null;
        }
        stage.whenComplete((result, failure) -> {
            if (failure != null) {
                final Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                        ? failure.getCause()
                        : failure;
                exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(cause)));
                return;
            }
            final boolean succeeded;
            try {
                succeeded = successPredicate.test(result);
            } catch (RuntimeException | Error predicateFailure) {
                exportLifecycle.complete(invocation, false, Optional.of(exportFailureSummary(predicateFailure)));
                throw predicateFailure;
            }
            exportLifecycle.complete(
                    invocation, succeeded, succeeded ? Optional.empty() : Optional.of(EXPORT_UNAVAILABLE_FAILURE));
        });
        return stage;
    }

    static Optional<String> optionalSubjectId(final String subjectId) {
        return subjectId == null || subjectId.isBlank() ? Optional.empty() : Optional.of(subjectId);
    }

    private static ExportLifecycleEvent.Descriptor buildProgrammaticExportDescriptor(
            final CubismFacadeImpl facade,
            final ExportLifecycleEvent.Kind kind,
            final ExportLifecycleEvent.Origin origin,
            final String explicitModelId,
            final Optional<String> targetName,
            final String commandId) {
        Optional<String> documentId = Optional.empty();
        Optional<String> modelId = ExportLifecycleCoordinator.optionalText(explicitModelId);
        if (facade.source != null && facade.source.isHostPresent()) {
            try {
                final Optional<HostSnapshotSource.HostDocument> activeDoc = facade.source.activeDocument();
                if (activeDoc.isPresent()) {
                    documentId = ExportLifecycleCoordinator.optionalText(
                            activeDoc.get().documentId());
                    if (modelId.isEmpty() && activeDoc.get().model().isPresent()) {
                        modelId = ExportLifecycleCoordinator.optionalText(
                                activeDoc.get().model().get().modelId());
                    }
                }
                if (modelId.isEmpty()) {
                    modelId = facade.source
                            .activeModel()
                            .map(HostSnapshotSource.HostModel::modelId)
                            .flatMap(ExportLifecycleCoordinator::optionalText);
                }
            } catch (RuntimeException ignored) {
                // Best-effort identity enrichment; never abort export when snapshot read fails.
            }
        }
        final Optional<String> sanitizedTarget = targetName == null
                ? Optional.empty()
                : targetName.flatMap(ExportLifecycleCoordinator::sanitizeTargetName);
        return new ExportLifecycleEvent.Descriptor(
                kind, origin, documentId, modelId, sanitizedTarget, ExportLifecycleCoordinator.optionalText(commandId));
    }

    private static String exportFailureSummary(final Throwable failure) {
        final String simpleName = failure == null ? "" : failure.getClass().getSimpleName();
        return simpleName.isBlank() ? "FAILED" : simpleName;
    }
}
