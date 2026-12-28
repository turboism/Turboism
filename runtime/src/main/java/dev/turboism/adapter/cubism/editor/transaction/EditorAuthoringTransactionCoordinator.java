package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.ui.host.HostReadEpoch;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Runtime-owned ambient scope for synchronous Editor authoring transactions.
 *
 * <p>The coordinator is deliberately independent of reflective Cubism members. A verified host
 * adapter supplies native edit, refresh, history, and diagnostic operations through {@link Host};
 * individual writer providers contribute Undo admission, mutation, readback, and compensation.
 * The ambient scope is instance-owned and thread-confined.</p>
 */
public final class EditorAuthoringTransactionCoordinator {

    private static final int MAX_SEMANTIC_ITEMS = 64;
    private final Host host;
    private final ThreadLocal<EditorAuthoringScope> ambient = new ThreadLocal<>();
    private final AtomicLong transactionSequence = new AtomicLong();
    private final AtomicBoolean editScopeGate;
    private volatile AuthoringTransactionLifecycleEvents lifecycleEvents;

    /**
     * Creates a coordinator over one verified host adapter.
     *
     * @param host native edit, history, refresh, and diagnostic boundary
     */
    public EditorAuthoringTransactionCoordinator(final Host host) {
        this(host, new AtomicBoolean(), new AuthoringTransactionLifecycleEvents());
    }

    /**
     * Creates a coordinator over one verified host adapter, mutually exclusive with external
     * edit sessions.
     *
     * @param host native edit, history, refresh, and diagnostic boundary
     * @param editScopeGate the editing-scope gate shared with the edit session manager: the
     *     coordinator holds it for the duration of one root transaction, the session manager
     *     holds it for a session's whole lifetime, so sessions and transactions can never
     *     interleave in either direction
     */
    public EditorAuthoringTransactionCoordinator(final Host host, final AtomicBoolean editScopeGate) {
        this(host, editScopeGate, new AuthoringTransactionLifecycleEvents());
    }

    /**
     * Creates a coordinator over one verified host adapter with lifecycle event publication.
     *
     * @param host native edit, history, refresh, and diagnostic boundary
     * @param editScopeGate the editing-scope gate shared with the edit session manager
     * @param lifecycleEvents publisher for {@link AuthoringTransactionLifecycleEvent}
     */
    public EditorAuthoringTransactionCoordinator(
            final Host host,
            final AtomicBoolean editScopeGate,
            final AuthoringTransactionLifecycleEvents lifecycleEvents) {
        this.host = Objects.requireNonNull(host, "host");
        this.editScopeGate = Objects.requireNonNull(editScopeGate, "editScopeGate");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
    }

    /**
     * Binds the session-owned lifecycle event publisher for authoring transactions.
     *
     * @param events publisher owned by the host session
     */
    public void bindLifecycleEvents(final AuthoringTransactionLifecycleEvents events) {
        this.lifecycleEvents = Objects.requireNonNull(events, "events");
    }

    /**
     * Executes a deliberately source-only batch inside the current root. The final barrier
     * runs before returning or propagating a callback failure, so subsequent conversions and
     * compensation see current native instances. Ordinary callers retain immediate evaluation.
     *
     * @param binding the binding
     * @param work the work
     */
    public void batchStoredSourceWrites(final Binding binding, final Runnable work) {
        Objects.requireNonNull(work, "work");
        final var scope = ambient.get();
        if (scope == null || !scope.binding().equals(binding) || !binding.isCurrentThread() || !current(binding)) {
            throw new IllegalStateException("Source batch requires the current authoring transaction");
        }
        scope.beginSourceBatch();
        try {
            work.run();
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: endSourceBatch runs cleanup and rethrows merged failure with fatal prioritized
            Throwable toThrow = failure;
            try {
                scope.endSourceBatch();
            } catch (RuntimeException | Error evaluationFailure) {
                // @containment-exempt: causal merge prioritizes fatal/Error over ordinary callback exception
                toThrow = append(failure, evaluationFailure);
            }
            if (toThrow instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw (Error) toThrow;
        }
        scope.endSourceBatch();
    }

    /**
     * Requests evaluation for source-only mutations; all other native operations stay immediate.
     *
     * @param binding the binding
     * @param source the source
     * @param evaluation the evaluation
     */
    public void evaluateStoredSource(final Binding binding, final Object source, final Runnable evaluation) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(evaluation, "evaluation");
        final var scope = ambient.get();
        if (scope != null && scope.sourceBatch()) {
            // Writers participate as runtime.editor-model, while the public batch belongs
            // to the invoking plugin. Use the same document/model/thread rule as apply().
            if (!scope.binding().sameScope(binding) || !binding.isCurrentThread() || !current(binding)) {
                throw new IllegalStateException("Source evaluation binding changed");
            }
            scope.deferSourceEvaluation(source, evaluation);
        } else {
            evaluation.run();
        }
    }

    /**
     * Executes one root authoring callback synchronously.
     *
     * @param binding plugin, document, model, generation, and thread binding
     * @param options immutable authoring options
     * @param work synchronous callback
     * @param <T> callback value type
     * @return typed transaction result
     */
    public <T> AuthoringTransactionResult<T> execute(
            final Binding binding, final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
        return runRoot(binding, options, work, false);
    }

    /**
     * Executes one root authoring callback synchronously and unconditionally rolls back all
     * mutations before returning, asserting that native Undo history matches the pre-call
     * {@link HistorySnapshot}.
     *
     * @param binding plugin, document, model, generation, and thread binding
     * @param options immutable authoring options
     * @param work synchronous callback
     * @param <T> callback value type
     * @return {@code NO_CHANGE} carrying the callback value when rollback and history equality are
     *     proven, {@code ROLLED_BACK} when the callback failed and rolled back cleanly, or
     *     {@code RECOVERY_FAILED} / {@code REJECTED_SCOPE} / {@code UNAVAILABLE}
     */
    public <T> AuthoringTransactionResult<T> executeDryRun(
            final Binding binding, final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
        return runRoot(binding, options, work, true);
    }

    private <T> AuthoringTransactionResult<T> runRoot(
            final Binding binding,
            final AuthoringTransactionOptions options,
            final AuthoringTransactionWork<T> work,
            final boolean forceRollback) {
        final Binding checkedBinding = Objects.requireNonNull(binding, "binding");
        final AuthoringTransactionOptions checkedOptions = Objects.requireNonNull(options, "options");
        final AuthoringTransactionWork<T> checkedWork = Objects.requireNonNull(work, "work");

        if (ambient.get() != null) {
            return AuthoringTransactionResult.rejectedScope(
                    Optional.empty(), diagnostic("authoring.scope-rejected", null));
        }
        final AuthoringTransactionLifecycleEvent.Kind kind = forceRollback
                ? AuthoringTransactionLifecycleEvent.Kind.DRY_RUN
                : AuthoringTransactionLifecycleEvent.Kind.EXECUTE;
        final Optional<String> vetoReason =
                lifecycleEvents.veto(kind, checkedBinding.pluginId(), checkedOptions.label());
        if (vetoReason.isPresent()) {
            return AuthoringTransactionResult.rejectedScope(Optional.empty(), diagnostic("authoring.vetoed", null));
        }
        // The shared editing-scope gate makes the session/transaction exclusion atomic across
        // threads: an admitted edit session holds the gate for its lifetime, so a concurrent
        // session open always wins or loses the CAS cleanly.
        if (!editScopeGate.compareAndSet(false, true)) {
            return AuthoringTransactionResult.rejectedScope(
                    Optional.empty(), diagnostic("authoring.edit-scope-conflict", null));
        }
        // Once the CAS succeeds every path — including an Error raised before the scope is
        // established — must release the gate; a missed release wedges every session and
        // transaction across threads.
        String admittedTransactionId = null;
        boolean beforePublished = false;
        AuthoringTransactionOutcome settledOutcome = AuthoringTransactionOutcome.RECOVERY_FAILED;
        boolean succeeded = false;
        try {
            if (!checkedBinding.isCurrentThread() || !current(checkedBinding)) {
                return AuthoringTransactionResult.rejectedScope(
                        Optional.empty(), diagnostic("authoring.scope-rejected", null));
            }

            final HistorySnapshot before;
            try {
                before = Objects.requireNonNull(host.history(checkedBinding), "history");
            } catch (RuntimeException failure) {
                return AuthoringTransactionResult.unavailable(diagnostic("authoring.history-unavailable", failure));
            }
            if (before.availability() != HistorySnapshot.Availability.AVAILABLE) {
                return AuthoringTransactionResult.unavailable(diagnostic("authoring.history-unavailable", null));
            }

            final EditorAuthoringScope scope =
                    new EditorAuthoringScope(checkedBinding, checkedOptions, nextTransactionId(), before);
            admittedTransactionId = scope.transactionId();
            lifecycleEvents.before(kind, checkedBinding.pluginId(), checkedOptions.label(), admittedTransactionId);
            beforePublished = true;
            ambient.set(scope);
            try {
                final AuthoringTransactionResult<T> result;
                T value = null;
                AuthoringTransactionResult<T> recovered = null;
                try {
                    value = checkedWork.run();
                    if (!current(checkedBinding)) {
                        throw new ScopeRejectedException("authoring binding changed before commit");
                    }
                } catch (ScopeRejectedException failure) {
                    recovered = recover(scope, failure, true);
                } catch (Exception | Error failure) {
                    // @containment-exempt: delegates to recover() which runs Undo cleanup and rethrows primary
                    // fatal/Error
                    recovered = recover(scope, failure, false);
                }
                if (recovered != null) {
                    result = recovered;
                } else if (!scope.changed()) {
                    result = noChange(scope, value);
                } else if (forceRollback) {
                    result = recoverDryRun(scope, value);
                } else {
                    result = commit(scope, value);
                }
                settledOutcome = result.outcome();
                succeeded = result.successful();
                lifecycleEvents.on(
                        kind, checkedBinding.pluginId(), checkedOptions.label(), admittedTransactionId, settledOutcome);
                return result;
            } finally {
                ambient.remove();
            }
        } finally {
            editScopeGate.set(false);
            if (beforePublished) {
                lifecycleEvents.after(
                        kind,
                        checkedBinding.pluginId(),
                        checkedOptions.label(),
                        admittedTransactionId,
                        settledOutcome,
                        succeeded);
            }
        }
    }

    /**
     * Whether an ambient authoring transaction is open on the calling thread. Write paths that
     * cannot join the ambient scope (hand-written native Undo envelopes) consult this to fail
     * closed instead of creating a detached Undo group the root transaction cannot roll back.
     *
     * @return true when the current thread carries an active ambient authoring scope
     */
    public boolean ambientScopeActive() {
        return ambient.get() != null;
    }

    /**
     * Only explicit source batches can postpone scalar opacity evaluation.
     *
     * @return {@code true} if source batch active succeeds
     */
    public boolean sourceBatchActive() {
        final var scope = ambient.get();
        return scope != null && scope.sourceBatch();
    }

    /**
     * A stored-source batch preserves mesh membership until the next instance evaluation.
     *
     * @param <T> the element or value type
     * @param source the source
     * @param type the type
     * @param factory the factory
     * @return the source batch mesh index
     */
    public <T> T sourceBatchMeshIndex(Object source, Class<T> type, java.util.function.Supplier<T> factory) {
        final var scope = ambient.get();
        return scope != null && scope.sourceBatch() ? scope.meshIndex(source, type, factory) : factory.get();
    }

    /**
     * Rejects one hand-written native Undo envelope while an ambient authoring transaction is
     * open on this thread: the envelope's detached {@code edit-mode} group can neither join the
     * root nor be rolled back by it. The typed rejection carries the write label for
     * diagnostics; the failure is raised before any native edit begins.
     *
     * @param writeLabel human-readable name of the rejected write, for diagnostics
     * @throws EditorAmbientTransactionRejection when an ambient root is open on this thread
     */
    public void requireNoAmbientTransaction(final String writeLabel) {
        if (ambientScopeActive()) {
            throw new EditorAmbientTransactionRejection(writeLabel);
        }
    }

    /**
     * Admits one hand-written native-Undo-envelope contribution into the ambient root
     * transaction. The contribution's Undo object is attached to the shared root edit instead
     * of opening a nested edit-mode bracket, so commit produces one Undo group and rollback is
     * handled by the scope-wide native group-undo step. Only usable on the ambient thread while
     * a root transaction is open; standalone envelopes keep their own begin/end path.
     *
     * @param contribution changed authoring primitive admitted from a hand-written envelope
     * @throws IllegalStateException when no ambient transaction is active on this thread
     */
    public void mutateEnvelope(final EditorUndoContribution contribution) {
        final EditorAuthoringScope scope = ambient.get();
        if (scope == null || !scope.binding().isCurrentThread()) {
            throw new IllegalStateException("No ambient Editor authoring transaction is active on the host thread.");
        }
        scope.noteEnvelopeContribution();
        apply(scope, scope.binding(), Objects.requireNonNull(contribution, "contribution"), List.of());
    }

    /**
     * Admits one changed authoring primitive into the ambient root when one is open on this
     * thread, and otherwise opens a standalone root with the same admission, rollback and
     * verification semantics. Envelope families whose write owns a native Undo object use this
     * instead of {@link #mutate} so a recovering root rewinds the admitted Undo objects through the
     * native group-undo step before the bracket is aborted; {@code endEdit(abort)} alone discards
     * the group without restoring model state.
     *
     * @param binding current authoring binding
     * @param contribution changed authoring primitive
     * @throws IllegalStateException when the ambient submission is rejected or the standalone
     *     transaction cannot commit safely
     */
    public void mutateEnvelopeOrStandalone(final Binding binding, final EditorUndoContribution contribution) {
        final Binding checkedBinding = Objects.requireNonNull(binding, "binding");
        final EditorUndoContribution checkedContribution = Objects.requireNonNull(contribution, "contribution");
        if (ambient.get() != null) {
            mutateEnvelope(checkedContribution);
            return;
        }
        final AuthoringTransactionResult<Void> result =
                execute(checkedBinding, AuthoringTransactionOptions.of(checkedContribution.standaloneLabel()), () -> {
                    final EditorAuthoringScope scope = Objects.requireNonNull(ambient.get(), "ambient scope");
                    scope.noteEnvelopeContribution();
                    apply(scope, checkedBinding, checkedContribution, List.of());
                    return null;
                });
        requireStandaloneSuccess(result);
    }

    /**
     * Whether the ambient root transaction's native group-undo step has completed during the
     * active recovery. Hand-written-envelope contributions without an explicit readback use this
     * as their restored probe: it asserts that the native mechanism responsible for rewinding
     * their admitted Undo objects actually ran.
     *
     * @return true when the ambient scope's root group undo was applied this recovery
     */
    public boolean ambientGroupUndoApplied() {
        final EditorAuthoringScope scope = ambient.get();
        return scope != null && scope.groupUndoApplied();
    }

    /**
     * Applies one changed writer contribution. With no ambient root this method opens a standalone
     * transaction using the contribution's label; with a matching ambient root it joins that root.
     *
     * @param binding current provider binding
     * @param contribution changed authoring primitive
     * @throws IllegalStateException when a standalone transaction cannot commit safely
     */
    public void mutate(final Binding binding, final EditorUndoContribution contribution) {
        mutate(binding, contribution, List.of());
    }

    /**
     * Admits creation and records its native object identity for dependent writers' recovery.
     * Only a creation primitive may call this, with its complete removal postcondition.
     *
     * @param binding current authoring binding
     * @param target newly allocated native object, never a pre-existing target
     * @param contribution creation primitive and native removal verifier
     */
    public void mutateCreated(final Binding binding, final Object target, final EditorUndoContribution contribution) {
        mutate(binding, contribution, List.of(Objects.requireNonNull(target, "target")));
    }

    /**
     * Records every newly allocated identity owned by one atomic creation contribution.
     *
     * @param binding the binding
     * @param targets the targets
     * @param contribution the contribution
     */
    public void mutateCreatedMany(
            final Binding binding, final List<?> targets, final EditorUndoContribution contribution) {
        final List<?> checked = List.copyOf(targets);
        if (checked.isEmpty()) throw new IllegalArgumentException("Empty creation batch");
        mutate(binding, contribution, checked);
    }

    /**
     * Claims a listener key once for the current native root during Undo admission.
     * Writers still admit and verify every child Undo; this only deduplicates a
     * root notification, which native GroupUndo emits after all child operations.
     *
     * @param binding the binding
     * @param edit the edit
     * @param key the key
     * @return {@code true} if claim root undo listener succeeds
     */
    public boolean claimRootUndoListener(final Binding binding, final Object edit, final String key) {
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(edit, "edit");
        if (Objects.requireNonNull(key, "key").isBlank()) throw new IllegalArgumentException("empty listener key");
        final EditorAuthoringScope scope = ambient.get();
        if (scope == null
                || !binding.isCurrentThread()
                || !scope.binding().sameScope(binding)
                || scope.edit() != edit
                || !current(binding)) {
            throw new IllegalStateException("Root Undo listener must belong to the current native edit.");
        }
        return scope.claimRootUndoListener(key);
    }

    /**
     * Checks during recovery whether this root's creation has already been fully removed.
     * Uses object identity and the creation writer's complete restoration predicate; an absent
     * pre-existing object, a foreign scope, and observations outside recovery never qualify.
     *
     * @param binding dependent writer's original binding
     * @param target dependent writer's native object
     * @return whether the root's creation was fully reverted
     */
    public boolean isCreatedTargetRestored(final Binding binding, final Object target) {
        final EditorAuthoringScope scope = ambient.get();
        return scope != null
                && binding.isCurrentThread()
                && scope.binding().sameScope(binding)
                && current(binding)
                && scope.createdTargetRestored(target);
    }

    /**
     * Whether this recovering root admitted a native ArtMesh parent conversion on this target.
     * That native factory snapshots all stored positions, including the default and morph forms.
     * Dependent keyform compensation may rebuild a complete before image only in this domain.
     *
     * @param binding original writer binding
     * @param targetIdentity same target identity carried by the parent contribution
     * @return true only in the current root's recovery
     */
    public boolean ownsArtMeshParentRecovery(final Binding binding, final String targetIdentity) {
        final EditorAuthoringScope scope = ambient.get();
        return scope != null
                && binding.isCurrentThread()
                && scope.binding().sameScope(binding)
                && current(binding)
                && scope.ownsArtMeshParentRecovery(targetIdentity);
    }

    private void mutate(
            final Binding binding, final EditorUndoContribution contribution, final List<?> createdTargets) {
        final Binding checkedBinding = Objects.requireNonNull(binding, "binding");
        final EditorUndoContribution checkedContribution = Objects.requireNonNull(contribution, "contribution");
        final EditorAuthoringScope scope = ambient.get();
        if (scope != null) {
            apply(scope, checkedBinding, checkedContribution, createdTargets);
            return;
        }

        final AuthoringTransactionResult<Void> result =
                execute(checkedBinding, AuthoringTransactionOptions.of(checkedContribution.standaloneLabel()), () -> {
                    apply(
                            Objects.requireNonNull(ambient.get(), "ambient scope"),
                            checkedBinding,
                            checkedContribution,
                            createdTargets);
                    return null;
                });
        requireStandaloneSuccess(result);
    }

    private static void requireStandaloneSuccess(final AuthoringTransactionResult<Void> result) {
        if (!result.successful()) {
            throw new IllegalStateException("Standalone Editor authoring transaction failed: " + result.outcome()
                    + result.diagnosticId().map(id -> " [" + id + "]").orElse(""));
        }
    }

    private <T> AuthoringTransactionResult<T> noChange(final EditorAuthoringScope scope, final T value) {
        final HistorySnapshot after;
        try {
            after = Objects.requireNonNull(host.history(scope.binding()), "history");
        } catch (RuntimeException failure) {
            final AuthoringTransactionReceipt receipt = receipt(scope, HistorySnapshot.unavailable(), Optional.empty());
            return AuthoringTransactionResult.recoveryFailed(
                    receipt, diagnostic("authoring.no-change-history-unavailable", failure));
        }
        final AuthoringTransactionReceipt receipt = receipt(scope, after, Optional.empty());
        if (!scope.historyBefore().equals(after)) {
            return AuthoringTransactionResult.recoveryFailed(
                    receipt, diagnostic("authoring.no-change-history-mutated", null));
        }
        return AuthoringTransactionResult.noChange(value, receipt);
    }

    private <T> AuthoringTransactionResult<T> commit(final EditorAuthoringScope scope, final T value) {
        final AggregatedSemantic semantic;
        Optional<String> preparedEntryId = Optional.empty();
        try {
            if (!current(scope.binding())) {
                throw new ScopeRejectedException("authoring binding changed before refresh");
            }
            final Set<EditorRefreshRequirement> requirements = scope.refreshRequirements();
            if (!requirements.isEmpty()) {
                host.refresh(scope.binding(), requirements);
            }
            if (!current(scope.binding())) {
                throw new ScopeRejectedException("authoring binding changed before native commit");
            }
            semantic = aggregateSemantic(scope);
            preparedEntryId = host.prepareHistoryMetadata(
                    scope.binding(), scope.edit(), scope.transactionId(), semantic.detail(), semantic.action());
            scope.markEditEndAttempted();
            host.endEdit(scope.binding(), scope.edit(), false);
            scope.markEditClosed();
        } catch (ScopeRejectedException failure) {
            return recover(scope, failure, true);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: delegates to recover() which runs Undo cleanup and rethrows primary fatal/Error
            return recover(scope, failure, false);
        }

        final HistorySnapshot after;
        try {
            after = Objects.requireNonNull(host.history(scope.binding()), "history");
        } catch (RuntimeException failure) {
            return AuthoringTransactionResult.recoveryFailed(
                    receipt(scope, HistorySnapshot.unavailable(), Optional.empty()),
                    diagnostic("authoring.history-unverified", failure));
        }
        if (preparedEntryId.isPresent()
                && (after.entries().isEmpty()
                        || after.position() != after.entries().size()
                        || !after.entries()
                                .get(after.entries().size() - 1)
                                .entryId()
                                .map(id -> id.value())
                                .equals(preparedEntryId))) {
            return AuthoringTransactionResult.recoveryFailed(
                    receipt(scope, after, Optional.empty()), diagnostic("authoring.history-unverified", null));
        }
        final Optional<String> entryId;
        try {
            entryId = Objects.requireNonNull(
                    host.committedHistoryEntryId(
                            scope.binding(),
                            scope.historyBefore(),
                            after,
                            scope.transactionId(),
                            scope.options().label(),
                            semantic.detail(),
                            semantic.action()),
                    "committedHistoryEntryId");
        } catch (RuntimeException failure) {
            return AuthoringTransactionResult.recoveryFailed(
                    receipt(scope, after, Optional.empty()), diagnostic("authoring.history-unverified", failure));
        }
        final AuthoringTransactionReceipt receipt = receipt(scope, after, entryId);
        if (entryId.isEmpty() || (preparedEntryId.isPresent() && !preparedEntryId.equals(entryId))) {
            return AuthoringTransactionResult.recoveryFailed(receipt, diagnostic("authoring.history-unverified", null));
        }
        scope.runAfterCommit();
        return AuthoringTransactionResult.committed(value, receipt);
    }

    private void apply(
            final EditorAuthoringScope scope,
            final Binding binding,
            final EditorUndoContribution contribution,
            final List<?> createdTargets) {
        if (!scope.binding().sameScope(binding) || !binding.isCurrentThread()) {
            throw new ScopeRejectedException("authoring contribution does not match the ambient scope");
        }
        if (!current(binding)) {
            throw new ScopeRejectedException("authoring contribution binding is stale");
        }
        if (scope.edit() == null) {
            scope.edit(Objects.requireNonNull(
                    host.beginEdit(binding, scope.options().label()), "native edit"));
        }
        // The contribution is owned by the scope before admission runs: native
        // Undo factories may already mutate the host (eager attach/register), so
        // a rejected admission must still be visible to recovery.
        scope.add(contribution);
        for (Object target : createdTargets) scope.createdTarget(target, contribution);
        HostReadEpoch.noteHostWrite();
        contribution.undoAdmission().admit(scope.edit(), scope.options().label());
        contribution.mutation().run();
        HostReadEpoch.noteHostWrite();
        if (!contribution.applied().getAsBoolean()) {
            throw new IllegalStateException("Authoring postcondition failed: " + contribution.operationId());
        }
        scope.captureActual(contribution);
    }

    private <T> AuthoringTransactionResult<T> recoverDryRun(final EditorAuthoringScope scope, final T value) {
        final RecoveryOutcome outcome = rollbackAndVerify(scope);
        if (outcome.recoveryFailure() instanceof Error fatal) {
            throw fatal;
        }
        final AuthoringTransactionReceipt receipt = receipt(scope, outcome.historyAfter(), Optional.empty());
        if (outcome.recoveryFailure() != null) {
            return AuthoringTransactionResult.recoveryFailed(
                    receipt, diagnostic("authoring.recovery-failed", outcome.recoveryFailure()));
        }
        return AuthoringTransactionResult.noChange(value, receipt);
    }

    private <T> AuthoringTransactionResult<T> recover(
            final EditorAuthoringScope scope, final Throwable failure, final boolean scopeRejected) {
        final RecoveryOutcome outcome = rollbackAndVerify(scope);
        final Throwable recoveryFailure = outcome.recoveryFailure();

        // Cleanup is best-effort across all contributions, but a fatal failure is never converted
        // to a successful rollback or replaced by a later cleanup failure.
        final boolean recoveryFatal = dev.turboism.core.runtime.work.FatalErrors.isFatal(recoveryFailure);
        final boolean originalFatal = dev.turboism.core.runtime.work.FatalErrors.isFatal(failure);
        if (recoveryFatal && !originalFatal) {
            final Error fatal = (Error) recoveryFailure;
            if (fatal != failure) fatal.addSuppressed(failure);
            throw fatal;
        }
        if (failure instanceof Error original) {
            if (recoveryFailure != null && recoveryFailure != original) {
                original.addSuppressed(recoveryFailure);
            }
            throw original;
        }
        if (recoveryFailure instanceof Error fatal) {
            if (fatal != failure) fatal.addSuppressed(failure);
            throw fatal;
        }

        final AuthoringTransactionReceipt receipt = receipt(scope, outcome.historyAfter(), Optional.empty());
        if (recoveryFailure != null) {
            return AuthoringTransactionResult.recoveryFailed(
                    receipt, diagnostic("authoring.recovery-failed", recoveryFailure));
        }
        final String diagnostic =
                diagnostic(scopeRejected ? "authoring.scope-rejected" : "authoring.callback-failed", failure);
        if (scopeRejected && !scope.changed()) {
            return AuthoringTransactionResult.rejectedScope(Optional.of(receipt), diagnostic);
        }
        return AuthoringTransactionResult.rolledBack(receipt, diagnostic);
    }

    private RecoveryOutcome rollbackAndVerify(final EditorAuthoringScope scope) {
        scope.beginRecovery();
        HostReadEpoch.noteHostWrite();
        Throwable recoveryFailure = null;
        if (scope.edit() != null && !scope.editEndAttempted()) {
            // Hand-written-envelope contributions admit arbitrary native Undo objects whose
            // model effect is only rewound by the native group undo; edit-mode.end(abort)
            // discards the bracket without restoring. Run it while the bracket is still open,
            // exactly like the edit-session compensating recovery. Pure coordinator
            // contributions keep the byte-identical compensation-only path.
            if (scope.envelopeContributionJoined()) {
                try {
                    host.undoEditGroup(scope.binding(), scope.edit());
                    scope.markGroupUndoApplied();
                } catch (RuntimeException | Error undoFailure) {
                    // @containment-exempt: best-effort undo accumulates failure, prioritized and rethrown below if
                    // fatal/Error
                    recoveryFailure = append(recoveryFailure, undoFailure);
                }
            }
            try {
                scope.markEditEndAttempted();
                host.endEdit(scope.binding(), scope.edit(), true);
                scope.markEditClosed();
            } catch (RuntimeException | Error abortFailure) {
                // @containment-exempt: best-effort abort accumulates failure, prioritized and rethrown below if
                // fatal/Error
                recoveryFailure = append(recoveryFailure, abortFailure);
            }
        } else if (scope.edit() != null && !scope.editClosed()) {
            recoveryFailure = append(
                    recoveryFailure,
                    new IllegalStateException(
                            "native edit end outcome is uncertain; a second close was not attempted"));
        }

        final List<EditorUndoContribution> contributions = scope.contributions();
        for (int index = contributions.size() - 1; index >= 0; index--) {
            final EditorUndoContribution contribution = contributions.get(index);
            try {
                contribution.verifyRestoredOrCompensate();
            } catch (RuntimeException | Error compensationFailure) {
                // @containment-exempt: best-effort compensation accumulates failure, prioritized and rethrown below if
                // fatal/Error
                recoveryFailure = append(recoveryFailure, compensationFailure);
            }
        }

        HistorySnapshot after = HistorySnapshot.unavailable();
        try {
            after = Objects.requireNonNull(host.history(scope.binding()), "history");
            if (!scope.historyBefore().equals(after)) {
                recoveryFailure =
                        append(recoveryFailure, new IllegalStateException("authoring history was not restored"));
            }
        } catch (RuntimeException | Error historyFailure) {
            // @containment-exempt: best-effort history check accumulates failure, prioritized and rethrown below if
            // fatal/Error
            recoveryFailure = append(recoveryFailure, historyFailure);
        }
        return new RecoveryOutcome(after, recoveryFailure);
    }

    private record RecoveryOutcome(HistorySnapshot historyAfter, Throwable recoveryFailure) {}

    private AuthoringTransactionReceipt receipt(
            final EditorAuthoringScope scope, final HistorySnapshot after, final Optional<String> historyEntryId) {
        return new AuthoringTransactionReceipt(
                scope.transactionId(), scope.options().label(), scope.historyBefore(), after, historyEntryId);
    }

    private boolean current(final Binding binding) {
        try {
            return host.isCurrent(binding);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private String nextTransactionId() {
        return "authoring-" + Long.toUnsignedString(transactionSequence.incrementAndGet(), 36);
    }

    private static AggregatedSemantic aggregateSemantic(final EditorAuthoringScope scope) {
        final List<EditorUndoContribution> contributions = scope.contributions();
        if (contributions.isEmpty()) {
            throw new IllegalStateException("changed transaction has no semantic contributions");
        }
        if (contributions.size() == 1) {
            final HistoryEntryDetail detail = contributions.get(0).semanticDetail();
            return new AggregatedSemantic(detail, compatibilityAction(detail));
        }

        final ArrayList<HistoryEntryDetail> children = new ArrayList<>();
        final ArrayList<HistoryTarget> targets = new ArrayList<>();
        final ArrayList<HistoryChange> changes = new ArrayList<>();
        final Map<HistoryTarget, Integer> targetIndexes = new LinkedHashMap<>();
        boolean truncated = false;
        for (final EditorUndoContribution contribution : contributions) {
            if (children.size() >= MAX_SEMANTIC_ITEMS) {
                truncated = true;
                break;
            }
            final HistoryEntryDetail child = contribution.semanticDetail();
            children.add(child);
            final int[] remapped = new int[child.targets().size()];
            for (int index = 0; index < child.targets().size(); index++) {
                final HistoryTarget target = child.targets().get(index);
                final Integer existing = targetIndexes.get(target);
                if (existing != null) {
                    remapped[index] = existing;
                } else if (targets.size() < MAX_SEMANTIC_ITEMS) {
                    remapped[index] = targets.size();
                    targetIndexes.put(target, remapped[index]);
                    targets.add(target);
                } else {
                    remapped[index] = -1;
                    truncated = true;
                }
            }
            for (final HistoryChange change : child.changes()) {
                if (changes.size() >= MAX_SEMANTIC_ITEMS) {
                    truncated = true;
                    break;
                }
                final Optional<Integer> targetIndex =
                        change.targetIndex().map(index -> remapped[index]).filter(index -> index >= 0);
                if (change.targetIndex().isPresent() && targetIndex.isEmpty()) {
                    truncated = true;
                    continue;
                }
                changes.add(new HistoryChange(
                        change.operation(),
                        targetIndex,
                        change.property(),
                        change.before(),
                        change.after(),
                        change.context(),
                        change.relation()));
            }
        }
        final boolean complete = !truncated
                && children.size() == contributions.size()
                && children.stream().allMatch(child -> child.detailLevel() == HistoryAction.DetailLevel.FULL);
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                scope.options().label(),
                complete ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.turboism(scope.binding().pluginId(), "authoring.transaction"),
                targets,
                changes,
                Optional.of(new HistoryGroup(
                        Optional.of(scope.transactionId()), contributions.size(), children, truncated)),
                complete
                        ? Optional.empty()
                        : Optional.of(
                                truncated ? "history.detail.transaction-limit" : "history.detail.transaction-partial"));
        return new AggregatedSemantic(detail, Optional.empty());
    }

    private static Optional<HistoryAction> compatibilityAction(final HistoryEntryDetail detail) {
        if (detail.targets().size() != 1 || detail.changes().size() != 1) {
            return Optional.empty();
        }
        final HistoryTarget target = detail.targets().get(0);
        final HistoryChange change = detail.changes().get(0);
        if (!"PARAMETER".equals(target.type())
                || target.id().isEmpty()
                || change.operation() != HistoryChange.Operation.SET
                || change.targetIndex().filter(index -> index == 0).isEmpty()
                || change.property().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new HistoryAction(
                HistoryAction.Kind.SET_PARAMETER_VALUE,
                target.type(),
                target.id().orElseThrow(),
                change.property().orElseThrow(),
                change.before(),
                change.after(),
                detail.detailLevel()));
    }

    private record AggregatedSemantic(HistoryEntryDetail detail, Optional<HistoryAction> action) {}

    private String diagnostic(final String code, final Throwable failure) {
        try {
            final String value = host.diagnosticId(code, failure);
            if (value != null && !value.isBlank()) return value.strip();
        } catch (RuntimeException ignored) {
            // A diagnostic sink must never hide the primary authoring outcome.
        }
        return code;
    }

    private static Throwable append(final Throwable current, final Throwable next) {
        if (current == null) return next;
        if (current == next) return current;
        final boolean nextFatal = dev.turboism.core.runtime.work.FatalErrors.isFatal(next);
        final boolean currentFatal = dev.turboism.core.runtime.work.FatalErrors.isFatal(current);
        if (nextFatal && !currentFatal) {
            next.addSuppressed(current);
            return next;
        }
        if (currentFatal && !nextFatal) {
            current.addSuppressed(next);
            return current;
        }
        if (next instanceof Error && !(current instanceof Error)) {
            next.addSuppressed(current);
            return next;
        }
        current.addSuppressed(next);
        return current;
    }

    private static final class ScopeRejectedException extends RuntimeException {
        ScopeRejectedException(final String message) {
            super(message);
        }
    }

    /**
     * Immutable identity required for root admission and ambient participation.
     *
     * @param pluginId owning plugin identity
     * @param documentIdentity opaque active document identity
     * @param documentGeneration active document generation
     * @param modelIdentity opaque active model identity
     * @param modelGeneration active model generation
     * @param hostThread exact host thread on which the callback must remain
     */
    public record Binding(
            String pluginId,
            String documentIdentity,
            long documentGeneration,
            String modelIdentity,
            long modelGeneration,
            Thread hostThread) {

        /**
         * Validates one generation-bound authoring identity.
         *
         * @param pluginId the plugin id
         * @param documentIdentity the document identity
         * @param documentGeneration the document generation
         * @param modelIdentity the model identity
         * @param modelGeneration the model generation
         * @param hostThread the host thread
         */
        public Binding {
            pluginId = requireText(pluginId, "pluginId");
            documentIdentity = requireText(documentIdentity, "documentIdentity");
            if (documentGeneration <= 0) {
                throw new IllegalArgumentException("documentGeneration must be positive");
            }
            modelIdentity = requireText(modelIdentity, "modelIdentity");
            if (modelGeneration <= 0) {
                throw new IllegalArgumentException("modelGeneration must be positive");
            }
            hostThread = Objects.requireNonNull(hostThread, "hostThread");
        }

        boolean sameScope(final Binding other) {
            final Binding checked = Objects.requireNonNull(other, "other");
            return documentGeneration == checked.documentGeneration
                    && modelGeneration == checked.modelGeneration
                    && documentIdentity.equals(checked.documentIdentity)
                    && modelIdentity.equals(checked.modelIdentity)
                    && hostThread == checked.hostThread;
        }

        boolean isCurrentThread() {
            return Thread.currentThread() == hostThread;
        }

        private static String requireText(final String value, final String name) {
            final String checked = Objects.requireNonNull(value, name).strip();
            if (checked.isEmpty()) {
                throw new IllegalArgumentException(name + " must not be blank");
            }
            return checked;
        }
    }

    /** Verified host operations used by the transaction coordinator. */
    public interface Host {

        /**
         * Returns whether the supplied document/model/generation/thread binding is still active.
         * The plugin id is a root authorization identity and is not part of native host identity.
         *
         * @param binding the binding
         * @return {@code true} if is current
         */
        boolean isCurrent(Binding binding);

        /**
         * Captures the active native Undo history for the binding.
         *
         * @param binding the binding
         * @return the history
         */
        HistorySnapshot history(Binding binding);

        /**
         * Lazily opens the root native edit object.
         *
         * @param binding the binding
         * @param label the label
         * @return the begin edit
         */
        Object beginEdit(Binding binding, String label);

        /**
         * Closes the native edit; {@code abort=true} requests the verified abort path.
         *
         * @param binding the binding
         * @param edit the edit
         * @param abort whether abort is enabled
         */
        void endEdit(Binding binding, Object edit, boolean abort);

        /**
         * Undoes every mutation admitted to the still-open root edit in place, without closing
         * or committing the bracket. Invoked on the rollback path only when hand-written
         * envelope contributions joined the ambient transaction: their admitted Undo objects
         * are the only artifacts that know how to restore the model, and {@code endEdit(abort)}
         * discards the group without applying it. Equivalent to the verified edit-session
         * compensating recovery's {@code cubism.editor-model.undo.group-undo} step.
         *
         * @param binding the binding
         * @param edit the edit
         */
        void undoEditGroup(Binding binding, Object edit);

        /**
         * Performs coalesced model update, refresh, repaint, and dirty-state work.
         *
         * @param binding the binding
         * @param requirements the requirements
         */
        void refresh(Binding binding, Set<EditorRefreshRequirement> requirements);

        /**
         * Prepares finalized detail on a root; presence is identity, not proof of admission.
         *
         * @param binding the binding
         * @param edit the edit
         * @param transactionId the transaction id
         * @param detail the detail
         * @param action the action
         * @return the prepare history metadata
         */
        default Optional<String> prepareHistoryMetadata(
                final Binding binding,
                final Object edit,
                final String transactionId,
                final HistoryEntryDetail detail,
                final Optional<HistoryAction> action) {
            return Optional.empty();
        }

        /**
         * Returns the opaque identity of exactly one history entry attributable to this commit.
         * Empty means attribution could not be proven.
         *
         * @param binding the binding
         * @param before the before
         * @param after the after
         * @param transactionId the transaction id
         * @param label the label
         * @return the committed history entry id
         */
        Optional<String> committedHistoryEntryId(
                Binding binding, HistorySnapshot before, HistorySnapshot after, String transactionId, String label);

        /**
         * Registers semantic metadata for the exact committed entry.
         *
         * @param binding the binding
         * @param before the before
         * @param after the after
         * @param transactionId the transaction id
         * @param label the label
         * @param detail the detail
         * @param action the action
         * @return the committed history entry id
         */
        default Optional<String> committedHistoryEntryId(
                final Binding binding,
                final HistorySnapshot before,
                final HistorySnapshot after,
                final String transactionId,
                final String label,
                final HistoryEntryDetail detail,
                final Optional<HistoryAction> action) {
            Objects.requireNonNull(detail, "detail");
            Objects.requireNonNull(action, "action");
            return committedHistoryEntryId(binding, before, after, transactionId, label);
        }

        /**
         * Records or derives an opaque diagnostic identity for a terminal outcome.
         *
         * @param code the code
         * @param failure the failure
         * @return the diagnostic id
         */
        String diagnosticId(String code, Throwable failure);
    }
}
