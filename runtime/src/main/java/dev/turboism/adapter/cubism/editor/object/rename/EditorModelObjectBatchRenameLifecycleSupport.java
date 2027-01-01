package dev.turboism.adapter.cubism.editor.object.rename;

import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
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
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Coordinates pre-transaction atomic veto checks and post-admission lifecycle publication for
 * heterogeneous multi-object rename batches across Parts, Deformers, ArtMeshes, and Parameters.
 */
public final class EditorModelObjectBatchRenameLifecycleSupport {

    private EditorModelObjectBatchRenameLifecycleSupport() {}

    /**
     * Port bridging {@link ModelObjectLifecycleEvent} rename lifecycle publication without coupling
     * {@code editor.object.rename} directly to {@code adapter.cubism.model}.
     */
    public interface ModelObjectRenamePort {
        /**
         * Returns whether a model-object lifecycle scope is already active on the current thread.
         *
         * @return {@code true} if already active on the current thread
         */
        boolean isActiveOnCurrentThread();

        /**
         * Runs synchronous {@link ModelObjectLifecycleEvent.BeforeVeto} for a rename target.
         *
         * @param kind model object kind
         * @param target target object reference
         * @param effectiveName effective replacement name
         * @return optional cancellation reason
         */
        Optional<String> vetoRename(ModelObjectKind kind, ModelObjectReference target, Optional<String> effectiveName);

        /**
         * Publishes {@link ModelObjectLifecycleEvent.Before} for a rename target.
         *
         * @param kind model object kind
         * @param target target object reference
         * @param effectiveName effective replacement name
         */
        void beforeRename(ModelObjectKind kind, ModelObjectReference target, Optional<String> effectiveName);

        /**
         * Publishes {@link ModelObjectLifecycleEvent.On} for a rename target.
         *
         * @param kind model object kind
         * @param target target object reference
         * @param effectiveName effective replacement name
         */
        void onRename(ModelObjectKind kind, ModelObjectReference target, Optional<String> effectiveName);

        /**
         * Publishes {@link ModelObjectLifecycleEvent.After} for a rename target.
         *
         * @param kind model object kind
         * @param target target object reference
         * @param succeeded whether the host batch write succeeded
         * @param detail effective name on success or failure summary on failure
         */
        void afterRename(ModelObjectKind kind, ModelObjectReference target, boolean succeeded, Optional<String> detail);

        /**
         * Runs the host batch action inside the active model-object lifecycle scope.
         *
         * @param action host batch write action
         */
        void runWithinActiveScope(Runnable action);
    }

    /**
     * Port bridging {@link ParameterStructureLifecycleEvent} parameter-rename publication without
     * coupling {@code editor.object.rename} directly to {@code editor.parameter}.
     */
    public interface ParameterRenamePort {
        /**
         * Runs synchronous {@link ParameterStructureLifecycleEvent.BeforeVeto} for a parameter
         * rename and throws the domain veto exception if cancelled.
         *
         * @param modelIdentity logical model identity
         * @param parameterId target parameter ID
         */
        void vetoOrThrow(String modelIdentity, ParameterId parameterId);

        /**
         * Publishes {@link ParameterStructureLifecycleEvent.Before} for a parameter rename.
         *
         * @param modelIdentity logical model identity
         * @param parameterId target parameter ID
         */
        void beforeRename(String modelIdentity, ParameterId parameterId);

        /**
         * Publishes {@link ParameterStructureLifecycleEvent.On} for a parameter rename.
         *
         * @param modelIdentity logical model identity
         * @param parameterId target parameter ID
         */
        void onRename(String modelIdentity, ParameterId parameterId);

        /**
         * Publishes {@link ParameterStructureLifecycleEvent.After} for a parameter rename.
         *
         * @param modelIdentity logical model identity
         * @param parameterId target parameter ID
         * @param succeeded whether the host batch write succeeded
         */
        void afterRename(String modelIdentity, ParameterId parameterId, boolean succeeded);
    }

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
     * Resolves SDK {@link ObjectRename} entries against live model object maps into
     * {@link BatchRenameItem} descriptors with concrete {@link ModelObjectKind} metadata.
     *
     * @param batch validated rename batch
     * @param partsById part sources keyed by part ID
     * @param deformersById deformer references keyed by deformer ID
     * @param artMeshesById art-mesh references keyed by art-mesh ID
     * @param parameterSourcesById parameter sources keyed by parameter ID
     * @param unavailableFactory exception factory for missing targets
     * @return resolved batch rename items in batch order
     */
    public static List<BatchRenameItem> resolveBatchItems(
            final List<ObjectRename> batch,
            final Map<String, Object> partsById,
            final Map<String, EditorObjectReadCore.DeformerRef> deformersById,
            final Map<String, EditorObjectReadCore.ObjectRef> artMeshesById,
            final Map<String, Object> parameterSourcesById,
            final Function<String, RuntimeException> unavailableFactory) {
        final ArrayList<BatchRenameItem> items = new ArrayList<>(batch.size());
        for (final ObjectRename rename : batch) {
            final Object targetSource;
            final ModelObjectKind modelObjectKind;
            switch (rename.kind()) {
                case PART -> {
                    final Object partSource = partsById.get(rename.objectId());
                    if (partSource == null) {
                        throw unavailableFactory.apply("Rename target Part is outside the active model.");
                    }
                    targetSource = partSource;
                    modelObjectKind = ModelObjectKind.PART;
                }
                case DEFORMER -> {
                    final EditorObjectReadCore.DeformerRef ref = deformersById.get(rename.objectId());
                    if (ref == null) {
                        throw unavailableFactory.apply("Rename target Deformer is outside the active model.");
                    }
                    targetSource = ref.source();
                    modelObjectKind = ref.kind() == EditorObjectReadCore.Kind.ROTATION
                            ? ModelObjectKind.ROTATION_DEFORMER
                            : ModelObjectKind.WARP_DEFORMER;
                }
                case ART_MESH -> {
                    final EditorObjectReadCore.ObjectRef ref = artMeshesById.get(rename.objectId());
                    if (ref == null) {
                        throw unavailableFactory.apply("Rename target ArtMesh is outside the active model.");
                    }
                    targetSource = ref.source();
                    modelObjectKind = ModelObjectKind.ART_MESH;
                }
                case PARAMETER -> {
                    final Object paramSource = parameterSourcesById.get(rename.objectId());
                    if (paramSource == null) {
                        throw unavailableFactory.apply("Rename target Parameter is outside the active model.");
                    }
                    targetSource = paramSource;
                    modelObjectKind = null;
                }
                default -> throw unavailableFactory.apply("Unsupported rename target kind: " + rename.kind());
            }
            final EditorObjectBatchRenameAccess.ObjectRenameTarget target =
                    new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                            rename.kind(),
                            rename.objectId(),
                            targetSource,
                            rename.expectedName(),
                            rename.replacementName());
            items.add(new BatchRenameItem(target, modelObjectKind));
        }
        return items;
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
     * @param modelEvents model-object lifecycle rename port, or {@code null}
     * @param parameterEvents parameter-structure lifecycle rename port, or {@code null}
     * @param eventBroker active runtime event broker for {@link PartNameEvent}, or {@code null}
     * @param modelIdentity logical model identity for parameter lifecycle events
     * @param items resolved rename items in batch order
     * @param action host batch write consumer receiving the final effective rename targets
     */
    public static void runHeterogeneousRenameBatch(
            final ModelObjectRenamePort modelEvents,
            final ParameterRenamePort parameterEvents,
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
                    parameterEvents.vetoOrThrow(modelIdentity, new ParameterId(raw.id()));
                }
            } else if (emitModelLifecycle) {
                final ModelObjectReference targetRef = new ModelObjectReference(item.modelObjectKind(), raw.id());
                final Optional<String> vetoReason = modelEvents.vetoRename(
                        item.modelObjectKind(),
                        targetRef,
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
                        parameterEvents.beforeRename(modelIdentity, new ParameterId(target.id()));
                    }
                } else if (emitModelLifecycle) {
                    modelEvents.beforeRename(
                            item.modelObjectKind(),
                            new ModelObjectReference(item.modelObjectKind(), target.id()),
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
                            parameterEvents.onRename(modelIdentity, new ParameterId(target.id()));
                        }
                    } else {
                        if (emitModelLifecycle) {
                            modelEvents.onRename(
                                    item.modelObjectKind(),
                                    new ModelObjectReference(item.modelObjectKind(), target.id()),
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
                            parameterEvents.afterRename(modelIdentity, new ParameterId(target.id()), succeeded);
                        }
                    } else if (emitModelLifecycle) {
                        modelEvents.afterRename(
                                item.modelObjectKind(),
                                new ModelObjectReference(item.modelObjectKind(), target.id()),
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
