package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.object.rename.EditorObjectBatchRenameAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureVetoedException;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Coordinates pre-transaction atomic veto checks and post-admission lifecycle publication for
 * heterogeneous multi-object rename batches across Parts, Deformers, ArtMeshes, and Parameters.
 */
public final class EditorModelObjectBatchRenameLifecycleSupport {

    private EditorModelObjectBatchRenameLifecycleSupport() {}

    /**
     * One resolved rename item in a heterogeneous batch along with its concrete model-object kind
     * when applicable.
     *
     * @param target batch rename target descriptor
     * @param modelObjectKind concrete {@link ModelObjectKind} for non-parameter targets, or
     *     {@code null} for {@link ObjectRename.Kind#PARAMETER}
     */
    public record BatchRenameItem(
            EditorObjectBatchRenameAccess.ObjectRenameTarget target, ModelObjectKind modelObjectKind) {
        /**
         * Validates required components of a batch rename item.
         *
         * @param target batch rename target descriptor
         * @param modelObjectKind concrete model object kind (required for non-parameter targets)
         */
        public BatchRenameItem {
            Objects.requireNonNull(target, "target");
            if (target.kind() != ObjectRename.Kind.PARAMETER) {
                Objects.requireNonNull(modelObjectKind, "modelObjectKind");
            }
        }
    }

    /**
     * Executes a heterogeneous multi-object rename batch with synchronous pre-transaction veto
     * checks across {@link PartNameEvent.Before}, {@link ModelObjectLifecycleEvent.BeforeVeto},
     * and {@link ParameterStructureLifecycleEvent.BeforeVeto}.
     *
     * <p>If any target is cancelled, the entire batch aborts immediately with zero host mutations,
     * zero Undo entries, and zero {@code Before}/{@code On}/{@code After} or semantic lifecycle
     * events. For {@link ObjectRename.Kind#PART}, candidate name rewrites made via
     * {@link PartNameEvent.Before#setName(String)} propagate into
     * {@link ModelObjectLifecycleEvent.BeforeVeto}, the host write batch, and all subsequent
     * {@code Before}/{@code On}/{@code After} observations.</p>
     *
     * @param modelEvents model-object lifecycle event publisher, or {@code null}
     * @param parameterEvents parameter-structure lifecycle event publisher, or {@code null}
     * @param eventBroker active runtime event broker for {@link PartNameEvent}, or {@code null}
     * @param modelIdentity logical model identity for parameter lifecycle events
     * @param items resolved rename items in batch order
     * @param action host batch write consumer receiving the final effective rename targets
     */
    public static void runHeterogeneousRenameBatch(
            final ModelObjectLifecycleEvents modelEvents,
            final ParameterStructureLifecycleEvents parameterEvents,
            final RuntimeEventBroker eventBroker,
            final String modelIdentity,
            final List<BatchRenameItem> items,
            final Consumer<List<EditorObjectBatchRenameAccess.ObjectRenameTarget>> action) {
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(action, "action");
        if (items.isEmpty()) {
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> action.accept(List.of()));
            return;
        }
        final boolean emitModelLifecycle = modelEvents != null && !modelEvents.isActiveOnCurrentThread();
        final boolean partBeforeObserved =
                eventBroker != null && eventBroker.hasObserversFor(PartNameEvent.Before.class);

        final List<EffectiveItem> effectiveItems = new ArrayList<>(items.size());
        final List<EditorObjectBatchRenameAccess.ObjectRenameTarget> effectiveTargets = new ArrayList<>(items.size());

        // Phase 1: Synchronous atomic pre-transaction veto & PartNameEvent candidate rewrite.
        for (final BatchRenameItem item : items) {
            final EditorObjectBatchRenameAccess.ObjectRenameTarget raw = item.target();
            String effectiveName = raw.replacementName();
            if (raw.kind() == ObjectRename.Kind.PART && partBeforeObserved) {
                final Part detachedBefore = new DetachedBatchPart(new PartId(raw.id()), raw.expectedName());
                final String requestedName = raw.replacementName();
                final RuntimeEventBroker.TransformResult<String> result =
                        eventBroker.publishRuntimeCancellableTransform(
                                PartNameEvent.Before.class,
                                effectiveName,
                                candidate -> {
                                    final PartNameEvent.Before.Callback callback =
                                            PartNameEvent.Before.openCallback(detachedBefore, requestedName, candidate);
                                    return new RuntimeEventBroker.TransformCallback() {
                                        @Override
                                        public PartNameEvent.Before event() {
                                            return callback.event();
                                        }

                                        @Override
                                        public void close() {
                                            callback.close();
                                        }
                                    };
                                },
                                event -> ((PartNameEvent.Before) event).name(),
                                value -> value != null && !value.isBlank());
                if (result.isCancelled()) {
                    throw EditorModelObjectLifecycleSupport.vetoed(
                            "Rename model object",
                            result.cancellationReason().orElse("Cancelled by PartNameEvent.Before subscriber"));
                }
                effectiveName = result.value();
            }

            if (raw.kind() == ObjectRename.Kind.PARAMETER) {
                if (parameterEvents != null) {
                    final Optional<String> vetoReason = parameterEvents.veto(
                            ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                            modelIdentity,
                            List.of(new ParameterId(raw.id())),
                            Optional.empty(),
                            Optional.empty());
                    if (vetoReason.isPresent()) {
                        throw new ParameterStructureVetoedException("Rename parameter", vetoReason.orElseThrow());
                    }
                }
            } else if (emitModelLifecycle) {
                final ModelObjectReference targetRef = new ModelObjectReference(item.modelObjectKind(), raw.id());
                final Optional<String> vetoReason = modelEvents.veto(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        item.modelObjectKind(),
                        Optional.of(targetRef),
                        Optional.empty(),
                        Optional.empty(),
                        EditorModelObjectLifecycleSupport.nonBlankName(effectiveName));
                if (vetoReason.isPresent()) {
                    throw EditorModelObjectLifecycleSupport.vetoed("Rename model object", vetoReason.orElseThrow());
                }
            }

            final EditorObjectBatchRenameAccess.ObjectRenameTarget effectiveTarget =
                    effectiveName.equals(raw.replacementName())
                            ? raw
                            : new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                                    raw.kind(), raw.id(), raw.source(), raw.expectedName(), effectiveName);
            effectiveItems.add(new EffectiveItem(effectiveTarget, item.modelObjectKind()));
            effectiveTargets.add(effectiveTarget);
        }

        // Phase 2: All targets admitted; enter deferred semantic scope and execute single host batch.
        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            for (final EffectiveItem item : effectiveItems) {
                final EditorObjectBatchRenameAccess.ObjectRenameTarget target = item.target();
                if (target.kind() == ObjectRename.Kind.PARAMETER) {
                    if (parameterEvents != null) {
                        parameterEvents.before(
                                ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                modelIdentity,
                                List.of(new ParameterId(target.id())),
                                Optional.empty(),
                                Optional.empty());
                    }
                } else if (emitModelLifecycle) {
                    modelEvents.before(
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            item.modelObjectKind(),
                            Optional.of(new ModelObjectReference(item.modelObjectKind(), target.id())),
                            Optional.empty(),
                            Optional.empty(),
                            EditorModelObjectLifecycleSupport.nonBlankName(target.replacementName()));
                }
            }

            boolean succeeded = false;
            String failureSummary = null;
            try {
                if (emitModelLifecycle) {
                    modelEvents.runWithinActiveScope(() -> action.accept(effectiveTargets));
                } else {
                    action.accept(effectiveTargets);
                }
                succeeded = true;

                final boolean partOnObserved =
                        eventBroker != null && eventBroker.hasObserversFor(PartNameEvent.On.class);
                final boolean partAfterObserved =
                        eventBroker != null && eventBroker.hasObserversFor(PartNameEvent.After.class);

                for (final EffectiveItem item : effectiveItems) {
                    final EditorObjectBatchRenameAccess.ObjectRenameTarget target = item.target();
                    if (target.kind() == ObjectRename.Kind.PARAMETER) {
                        if (parameterEvents != null) {
                            parameterEvents.on(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    List.of(new ParameterId(target.id())),
                                    Optional.empty(),
                                    Optional.empty());
                        }
                    } else {
                        if (emitModelLifecycle) {
                            modelEvents.on(
                                    ModelObjectLifecycleEvent.Operation.RENAME,
                                    item.modelObjectKind(),
                                    Optional.of(new ModelObjectReference(item.modelObjectKind(), target.id())),
                                    Optional.empty(),
                                    Optional.empty(),
                                    EditorModelObjectLifecycleSupport.nonBlankName(target.replacementName()));
                        }
                        if (target.kind() == ObjectRename.Kind.PART && (partOnObserved || partAfterObserved)) {
                            final Part detachedAfter =
                                    new DetachedBatchPart(new PartId(target.id()), target.replacementName());
                            if (partOnObserved && !target.expectedName().equals(target.replacementName())) {
                                eventBroker.publishRuntime(new PartNameEvent.On(
                                        detachedAfter, target.expectedName(), target.replacementName()));
                            }
                            if (partAfterObserved) {
                                eventBroker.publishRuntime(
                                        new PartNameEvent.After(detachedAfter, target.replacementName()));
                            }
                        }
                    }
                }
            } catch (RuntimeException failure) {
                failureSummary = failure.getMessage();
                throw failure;
            } finally {
                final Optional<String> failureOpt = EditorModelObjectLifecycleSupport.nonBlankName(failureSummary);
                for (final EffectiveItem item : effectiveItems) {
                    final EditorObjectBatchRenameAccess.ObjectRenameTarget target = item.target();
                    if (target.kind() == ObjectRename.Kind.PARAMETER) {
                        if (parameterEvents != null) {
                            parameterEvents.after(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    List.of(new ParameterId(target.id())),
                                    Optional.empty(),
                                    Optional.empty(),
                                    succeeded);
                        }
                    } else if (emitModelLifecycle) {
                        modelEvents.after(
                                ModelObjectLifecycleEvent.Operation.RENAME,
                                item.modelObjectKind(),
                                Optional.of(new ModelObjectReference(item.modelObjectKind(), target.id())),
                                Optional.empty(),
                                Optional.empty(),
                                succeeded,
                                succeeded
                                        ? EditorModelObjectLifecycleSupport.nonBlankName(target.replacementName())
                                        : failureOpt);
                    }
                }
            }
        });
    }

    private record EffectiveItem(
            EditorObjectBatchRenameAccess.ObjectRenameTarget target, ModelObjectKind modelObjectKind) {}

    private static final class DetachedBatchPart implements Part {
        private final PartId id;
        private final String name;

        private DetachedBatchPart(final PartId id, final String name) {
            this.id = Objects.requireNonNull(id, "id");
            this.name = Objects.requireNonNull(name, "name");
        }

        @Override
        public PartId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public float getOpacity() {
            return 1.0F;
        }

        @Override
        public int parentIndex() {
            return -1;
        }

        @Override
        public void setName(final String name) {
            throw new UnsupportedOperationException("Event Part snapshots are read-only and host-detached.");
        }

        @Override
        public void setOpacity(final float opacity) {
            throw new UnsupportedOperationException("Event Part snapshots are read-only and host-detached.");
        }
    }
}
