package dev.turboism.adapter.cubism.permission;

import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Semantic operation lifecycle and veto-guard orchestration contract for Cubism domain wrappers.
 *
 * <p>Separated from {@link CubismDomainPermissionSupport} so permission checks and semantic/veto
 * lifecycle concerns remain distinct responsibilities. Not part of the public SDK contract.</p>
 */
public interface CubismSemanticLifecycleSupport {

    /**
     * Runs a state-comparing semantic operation.
     *
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param state before/after state reader
     * @param invocation mutating invocation
     * @param <T> state snapshot type
     */
    <T> void runSemantic(CubismOperation operation, String subjectId, Supplier<T> state, Runnable invocation);

    /**
     * Runs a semantic operation comparing before-state to a known target state.
     *
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param state before-state reader
     * @param finalState expected post-state
     * @param invocation mutating invocation
     * @param <T> state snapshot type
     */
    <T> void runSemanticComparingTo(
            CubismOperation operation, String subjectId, Supplier<T> state, T finalState, Runnable invocation);

    /**
     * Runs a semantic operation confirmed upon normal completion.
     *
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation mutating invocation
     */
    void runSemanticConfirmed(CubismOperation operation, String subjectId, Runnable invocation);

    /**
     * Runs a semantic operation returning a value confirmed on completion.
     *
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation mutating invocation
     * @param <T> return value type
     * @return invocation result
     */
    <T> T runSemanticWithOutcome(CubismOperation operation, String subjectId, Supplier<T> invocation);

    /**
     * Runs a semantic operation returning a value confirmed by {@code confirmedPredicate}.
     *
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation mutating invocation
     * @param confirmedPredicate predicate determining whether the mutation succeeded
     * @param <T> return value type
     * @return invocation result
     */
    <T> T runSemanticWithOutcome(
            CubismOperation operation, String subjectId, Supplier<T> invocation, Predicate<T> confirmedPredicate);

    /**
     * Runs an asynchronous semantic operation returning a {@link CompletionStage}.
     *
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation async mutating invocation
     * @param <T> completion value type
     * @return completion stage from the invocation
     */
    <T> CompletionStage<T> runSemanticAsyncWithOutcome(
            CubismOperation operation, String subjectId, Supplier<? extends CompletionStage<T>> invocation);

    /**
     * Runs a value-returning semantic operation deferring lifecycle emission until a
     * {@code VetoGuarded} delegate admits past {@code BeforeVeto}, falling back to eager semantic
     * wrapping for non-veto-guarded delegates.
     *
     * @param delegate target delegate checked via {@code DeferredSemanticLifecycleScope.isVetoGuarded}
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation mutating invocation
     * @param <T> return value type
     * @return invocation result
     */
    <T> T runVetoGuardedSemantic(Object delegate, CubismOperation operation, String subjectId, Supplier<T> invocation);

    /**
     * Runs a value-returning semantic operation with an explicit confirmation predicate, deferring
     * lifecycle emission until a {@code VetoGuarded} delegate admits past {@code BeforeVeto}.
     *
     * @param delegate target delegate checked via {@code DeferredSemanticLifecycleScope.isVetoGuarded}
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation mutating invocation
     * @param confirmedPredicate predicate deciding whether the result confirms the operation
     * @param <T> return value type
     * @return invocation result
     */
    <T> T runVetoGuardedSemantic(
            Object delegate,
            CubismOperation operation,
            String subjectId,
            Supplier<T> invocation,
            Predicate<T> confirmedPredicate);

    /**
     * Runs a state-comparing void semantic operation deferring lifecycle emission until a
     * {@code VetoGuarded} delegate admits past {@code BeforeVeto}, falling back to
     * {@link #runSemantic(CubismOperation, String, Supplier, Runnable)} for non-veto-guarded
     * delegates.
     *
     * @param delegate target delegate checked via {@code DeferredSemanticLifecycleScope.isVetoGuarded}
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param state before/after state reader used when {@code delegate} is not {@code VetoGuarded}
     * @param invocation mutating invocation
     * @param <T> state snapshot type
     */
    <T> void runVetoGuardedSemantic(
            Object delegate, CubismOperation operation, String subjectId, Supplier<T> state, Runnable invocation);

    /**
     * Runs a void semantic operation deferring lifecycle emission until a {@code VetoGuarded}
     * delegate admits past {@code BeforeVeto}, falling back to eager semantic wrapping for
     * non-veto-guarded delegates.
     *
     * @param delegate target delegate checked via {@code DeferredSemanticLifecycleScope.isVetoGuarded}
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation mutating invocation
     */
    void runVetoGuardedSemanticConfirmed(
            Object delegate, CubismOperation operation, String subjectId, Runnable invocation);

    /**
     * Runs an asynchronous semantic operation deferring lifecycle emission until a
     * {@code VetoGuarded} delegate admits past {@code BeforeVeto}, falling back to eager async
     * semantic wrapping for non-veto-guarded delegates.
     *
     * @param delegate target delegate checked via {@code DeferredSemanticLifecycleScope.isVetoGuarded}
     * @param operation semantic operation kind
     * @param subjectId subject identifier
     * @param invocation async mutating invocation
     * @param <T> completion value type
     * @return completion stage from the invocation
     */
    <T> CompletionStage<T> runVetoGuardedSemanticAsync(
            Object delegate,
            CubismOperation operation,
            String subjectId,
            Supplier<? extends CompletionStage<T>> invocation);

    /**
     * Runs a synchronous programmatic export wrapped in export lifecycle notifications and veto checks.
     *
     * @param kind export kind
     * @param explicitModelId explicit model identifier if known, or {@code null}
     * @param targetName optional sanitized target name
     * @param commandId diagnostic command identifier
     * @param action export action
     * @param successPredicate predicate determining whether the export succeeded
     * @param <T> export result type
     * @return export result
     */
    <T> T runProgrammaticExport(
            ExportLifecycleEvent.Kind kind,
            String explicitModelId,
            Optional<String> targetName,
            String commandId,
            Supplier<T> action,
            Predicate<T> successPredicate);

    /**
     * Runs an asynchronous programmatic export wrapped in export lifecycle notifications and veto checks.
     *
     * @param kind export kind
     * @param origin export origin
     * @param explicitModelId explicit model identifier if known, or {@code null}
     * @param targetName optional sanitized target name
     * @param commandId diagnostic command identifier
     * @param action async export action
     * @param successPredicate predicate determining whether the export succeeded
     * @param <T> export completion result type
     * @return completion stage for the export result
     */
    <T> CompletionStage<T> runProgrammaticExportAsync(
            ExportLifecycleEvent.Kind kind,
            ExportLifecycleEvent.Origin origin,
            String explicitModelId,
            Optional<String> targetName,
            String commandId,
            Supplier<? extends CompletionStage<T>> action,
            Predicate<T> successPredicate);
}
