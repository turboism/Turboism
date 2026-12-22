package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Mutable state owned by one coordinator while a root callback is running. */
final class EditorAuthoringScope {

    private final EditorAuthoringTransactionCoordinator.Binding binding;
    private final AuthoringTransactionOptions options;
    private final String transactionId;
    private final HistorySnapshot historyBefore;
    private final List<EditorUndoContribution> contributions = new ArrayList<>();
    private final EnumSet<EditorRefreshRequirement> refreshRequirements =
            EnumSet.noneOf(EditorRefreshRequirement.class);
    private final IdentityHashMap<Object, EditorUndoContribution> createdTargets = new IdentityHashMap<>();
    private final Set<String> rootUndoListenerKeys = new HashSet<>();
    private boolean sourceBatch;
    private final IdentityHashMap<Object, Object> meshIndexes = new IdentityHashMap<>();
    private final IdentityHashMap<Object, Runnable> sourceEvaluations = new IdentityHashMap<>();
    private boolean recovering;
    private Object edit;
    private boolean editEndAttempted;
    private boolean editClosed;
    private boolean envelopeContributionJoined;
    private boolean groupUndoApplied;

    EditorAuthoringScope(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final AuthoringTransactionOptions options,
            final String transactionId,
            final HistorySnapshot historyBefore) {
        this.binding = Objects.requireNonNull(binding, "binding");
        this.options = Objects.requireNonNull(options, "options");
        this.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        this.historyBefore = Objects.requireNonNull(historyBefore, "historyBefore");
    }

    EditorAuthoringTransactionCoordinator.Binding binding() {
        return binding;
    }

    AuthoringTransactionOptions options() {
        return options;
    }

    String transactionId() {
        return transactionId;
    }

    HistorySnapshot historyBefore() {
        return historyBefore;
    }

    Object edit() {
        return edit;
    }

    void edit(final Object value) {
        if (edit != null) throw new IllegalStateException("native edit is already open");
        edit = Objects.requireNonNull(value, "edit");
    }

    boolean changed() {
        return !contributions.isEmpty();
    }

    void add(final EditorUndoContribution contribution) {
        contributions.add(Objects.requireNonNull(contribution, "contribution"));
        refreshRequirements.addAll(contribution.refreshRequirements());
    }

    void createdTarget(final Object target, final EditorUndoContribution contribution) {
        if (createdTargets.containsKey(target)) throw new IllegalStateException("target already created in this root");
        createdTargets.put(Objects.requireNonNull(target), contribution);
    }

    boolean sourceBatch() {
        return sourceBatch && !recovering;
    }

    void beginSourceBatch() {
        if (sourceBatch || recovering) throw new IllegalStateException("Source batch cannot be nested or recovering");
        sourceBatch = true;
    }

    void deferSourceEvaluation(final Object source, final Runnable evaluation) {
        sourceEvaluations.putIfAbsent(source, evaluation);
    }

    <T> T meshIndex(Object source, Class<T> type, java.util.function.Supplier<T> factory) {
        return type.cast(meshIndexes.computeIfAbsent(source, ignored -> factory.get()));
    }

    void endSourceBatch() {
        sourceBatch = false;
        meshIndexes.clear();
        final var evaluations = List.copyOf(sourceEvaluations.values());
        sourceEvaluations.clear();
        for (var evaluation : evaluations) evaluation.run();
    }

    void beginRecovery() {
        recovering = true;
    }

    boolean claimRootUndoListener(final String key) {
        return rootUndoListenerKeys.add(key);
    }

    boolean ownsArtMeshParentRecovery(final String targetIdentity) {
        return recovering
                && contributions.stream()
                        .anyMatch(c -> c.operationId().equals("cubism.art-mesh.set-target-deformer")
                                && c.targetIdentity().equals(targetIdentity));
    }

    boolean createdTargetRestored(final Object target) {
        final var creation = createdTargets.get(target);
        return recovering && creation != null && creation.restored().getAsBoolean();
    }

    // Registration entries are matched by identity: the slot to replace is the exact instance.
    @SuppressWarnings("ReferenceEquality")
    void captureActual(final EditorUndoContribution contribution) {
        for (int index = 0; index < contributions.size(); index++) {
            if (contributions.get(index) == contribution) {
                contributions.set(index, contribution.captureActual());
                return;
            }
        }
        throw new IllegalStateException("capture contribution is not owned by this scope");
    }

    List<EditorUndoContribution> contributions() {
        return List.copyOf(contributions);
    }

    void noteEnvelopeContribution() {
        envelopeContributionJoined = true;
    }

    boolean envelopeContributionJoined() {
        return envelopeContributionJoined;
    }

    void markGroupUndoApplied() {
        groupUndoApplied = true;
    }

    boolean groupUndoApplied() {
        return groupUndoApplied;
    }

    Set<EditorRefreshRequirement> refreshRequirements() {
        return refreshRequirements.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(refreshRequirements));
    }

    boolean editEndAttempted() {
        return editEndAttempted;
    }

    void markEditEndAttempted() {
        if (edit == null) throw new IllegalStateException("no native edit is open");
        if (editEndAttempted) {
            throw new IllegalStateException("native edit end was already attempted");
        }
        editEndAttempted = true;
    }

    boolean editClosed() {
        return editClosed;
    }

    void markEditClosed() {
        if (!editEndAttempted) {
            throw new IllegalStateException("native edit end was not attempted");
        }
        if (editClosed) throw new IllegalStateException("native edit is already closed");
        editClosed = true;
    }

    void runAfterCommit() {
        for (final EditorUndoContribution contribution : List.copyOf(contributions)) {
            try {
                contribution.afterCommit().run();
            } catch (RuntimeException failure) {
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "authoring-transaction",
                        "Post-commit callback failed safely for " + contribution.operationId(),
                        failure);
            }
        }
    }
}
