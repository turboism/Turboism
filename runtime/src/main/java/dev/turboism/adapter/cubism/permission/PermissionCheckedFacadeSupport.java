package dev.turboism.adapter.cubism.permission;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.psd.RuntimePsdExportService;
import dev.turboism.psd.RuntimePsdReplaceService;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.model.PartPackageService;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Internal runtime bridge providing facade-scoped permission, semantic-lifecycle, and service
 * support for the {@code PermissionChecked*} wrapper family across {@code adapter.cubism} and
 * {@code adapter.cubism.permission}. Not part of the public SDK contract.
 */
public interface PermissionCheckedFacadeSupport {

    /**
     * Verifies that the owning plugin scope is active and holds model-read permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireModelRead(String operation);

    /**
     * Verifies that the owning plugin scope is active and holds model-write permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireModelWrite(String operation);

    /**
     * Verifies that the owning plugin scope is active and holds file-read permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireFileRead(String operation);

    /**
     * Verifies that the owning plugin scope is active and holds file-write permission.
     *
     * @param operation diagnostic operation name for denial messages
     */
    void requireFileWrite(String operation);

    /**
     * Returns the owning plugin identifier for grant-bridge attribution.
     *
     * @return plugin identifier
     */
    String pluginId();

    /**
     * Returns the ownership token shared by animation wrapper instances under this facade.
     *
     * @return animation graph ownership token
     */
    Object animationGraphOwner();

    /**
     * Returns whether the facade's snapshot source is currently executing inside a batch scope.
     *
     * @return {@code true} if inside a source batch
     */
    boolean inSourceBatch();

    /**
     * Returns the editor object lifecycle coordinator.
     *
     * @return editor object lifecycle coordinator
     */
    EditorObjectLifecycleCoordinator editorObjectLifecycle();

    /**
     * Returns the part lifecycle coordinator.
     *
     * @return part lifecycle coordinator
     */
    PartLifecycleCoordinator partLifecycle();

    /**
     * Returns the parameter lifecycle coordinator.
     *
     * @return parameter lifecycle coordinator
     */
    ParameterLifecycleCoordinator parameterLifecycle();

    /**
     * Returns the permission-checked part package service for the facade.
     *
     * @return part package service
     */
    PartPackageService partPackages();

    /**
     * Returns the runtime PSD export service backing {@code model.psd()}.
     *
     * @return runtime PSD export service
     */
    RuntimePsdExportService psdExportService();

    /**
     * Returns the runtime PSD replace service backing {@code model.psd()}.
     *
     * @return runtime PSD replace service
     */
    RuntimePsdReplaceService psdReplaceService();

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
