package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.deformer.ModelObjectLifecyclePort;
import dev.turboism.adapter.cubism.editor.object.EditorModelObjectLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.rename.EditorObjectBatchRenameAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.lifecycle.DetachedPart;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.clipmask.ClipMaskReplacement;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.DrawOrderShift;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.rename.ObjectRename;
import dev.turboism.sdk.event.EventBus;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Adapts {@link ModelObjectLifecycleEvents} to {@link ModelObjectLifecyclePort} for deformer bridges
 * and coordinates pre-transaction batch lifecycle checks for Editor-backed batch writes.
 */
final class ModelObjectLifecyclePortAdapter {

    private ModelObjectLifecyclePortAdapter() {}

    record RenameRequest(ModelObjectKind kind, ModelObjectReference target, String requestedName) {
        RenameRequest {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(requestedName, "requestedName");
        }
    }

    record HeterogeneousRenameRequest(
            ObjectRename.Kind kind,
            ModelObjectKind modelObjectKind,
            String id,
            String expectedName,
            String replacementName) {
        HeterogeneousRenameRequest {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(expectedName, "expectedName");
            Objects.requireNonNull(replacementName, "replacementName");
            if (kind != ObjectRename.Kind.PARAMETER) {
                Objects.requireNonNull(modelObjectKind, "modelObjectKind");
            }
        }
    }

    static ModelObjectLifecyclePort adapt(final ModelObjectLifecycleEvents events) {
        final ModelObjectLifecycleEvents checked = Objects.requireNonNull(events, "events");
        return new ModelObjectLifecyclePort() {
            @Override
            public boolean isActiveOnCurrentThread() {
                return checked.isActiveOnCurrentThread();
            }

            @Override
            public Optional<String> veto(
                    final ModelObjectLifecycleEvent.Operation operation,
                    final ModelObjectKind kind,
                    final Optional<ModelObjectReference> target,
                    final Optional<ModelObjectReference> parent,
                    final Optional<ModelObjectDeletePolicy> deletePolicy,
                    final Optional<String> detail) {
                return checked.veto(operation, kind, target, parent, deletePolicy, detail);
            }

            @Override
            public void before(
                    final ModelObjectLifecycleEvent.Operation operation,
                    final ModelObjectKind kind,
                    final Optional<ModelObjectReference> target,
                    final Optional<ModelObjectReference> parent,
                    final Optional<ModelObjectDeletePolicy> deletePolicy,
                    final Optional<String> detail) {
                checked.before(operation, kind, target, parent, deletePolicy, detail);
            }

            @Override
            public void on(
                    final ModelObjectLifecycleEvent.Operation operation,
                    final ModelObjectKind kind,
                    final Optional<ModelObjectReference> target,
                    final Optional<ModelObjectReference> parent,
                    final Optional<ModelObjectDeletePolicy> deletePolicy,
                    final Optional<String> detail) {
                checked.on(operation, kind, target, parent, deletePolicy, detail);
            }

            @Override
            public void after(
                    final ModelObjectLifecycleEvent.Operation operation,
                    final ModelObjectKind kind,
                    final Optional<ModelObjectReference> target,
                    final Optional<ModelObjectReference> parent,
                    final Optional<ModelObjectDeletePolicy> deletePolicy,
                    final boolean succeeded,
                    final Optional<String> detail) {
                checked.after(operation, kind, target, parent, deletePolicy, succeeded, detail);
            }

            @Override
            public <T> T runWithinActiveScope(final Supplier<T> action) {
                return checked.runWithinActiveScope(action);
            }
        };
    }

    static void runRenameBatch(
            final ModelObjectLifecycleEvents events, final List<RenameRequest> requests, final Runnable action) {
        Objects.requireNonNull(requests, "requests");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread() || requests.isEmpty()) {
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(action);
            return;
        }
        for (final RenameRequest request : requests) {
            final Optional<String> vetoReason = events.veto(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    request.kind(),
                    Optional.of(request.target()),
                    Optional.empty(),
                    Optional.empty(),
                    EditorModelObjectLifecycleSupport.nonBlankName(request.requestedName()));
            if (vetoReason.isPresent()) {
                throw vetoed("Rename model object", vetoReason.orElseThrow());
            }
        }
        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            for (final RenameRequest request : requests) {
                events.before(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        request.kind(),
                        Optional.of(request.target()),
                        Optional.empty(),
                        Optional.empty(),
                        EditorModelObjectLifecycleSupport.nonBlankName(request.requestedName()));
            }
            boolean succeeded = false;
            String failureSummary = null;
            try {
                events.runWithinActiveScope(action);
                succeeded = true;
                for (final RenameRequest request : requests) {
                    events.on(
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            request.kind(),
                            Optional.of(request.target()),
                            Optional.empty(),
                            Optional.empty(),
                            EditorModelObjectLifecycleSupport.nonBlankName(request.requestedName()));
                }
            } catch (RuntimeException failure) {
                failureSummary = failure.getMessage();
                throw failure;
            } finally {
                for (final RenameRequest request : requests) {
                    events.after(
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            request.kind(),
                            Optional.of(request.target()),
                            Optional.empty(),
                            Optional.empty(),
                            succeeded,
                            succeeded
                                    ? EditorModelObjectLifecycleSupport.nonBlankName(request.requestedName())
                                    : EditorModelObjectLifecycleSupport.nonBlankName(failureSummary));
                }
            }
        });
    }

    static List<EditorObjectBatchRenameAccess.ObjectRenameTarget> toObjectRenameTargets(
            final List<ObjectRename> batch, final List<Object> targetSources, final List<String> effectiveNames) {
        final ArrayList<EditorObjectBatchRenameAccess.ObjectRenameTarget> targets = new ArrayList<>(batch.size());
        for (int i = 0; i < batch.size(); i++) {
            final ObjectRename rename = batch.get(i);
            targets.add(new EditorObjectBatchRenameAccess.ObjectRenameTarget(
                    rename.kind(),
                    rename.objectId(),
                    targetSources.get(i),
                    rename.expectedName(),
                    effectiveNames.get(i)));
        }
        return targets;
    }

    static void runHeterogeneousRenameBatch(
            final ModelObjectLifecycleEvents modelObjectEvents,
            final ParameterStructureLifecycleEvents parameterStructureEvents,
            final RuntimeEventBroker broker,
            final String modelIdentity,
            final List<HeterogeneousRenameRequest> requests,
            final Consumer<List<String>> actionWithEffectiveNames) {
        Objects.requireNonNull(requests, "requests");
        Objects.requireNonNull(actionWithEffectiveNames, "actionWithEffectiveNames");
        if (requests.isEmpty()) {
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> actionWithEffectiveNames.accept(List.of()));
            return;
        }
        final boolean publishModelObject = modelObjectEvents != null && !modelObjectEvents.isActiveOnCurrentThread();
        final boolean publishParameter =
                parameterStructureEvents != null && modelIdentity != null && !modelIdentity.isBlank();
        final boolean observePartBefore = broker != null && broker.hasObserversFor(PartNameEvent.Before.class);

        final ArrayList<String> effectiveNames = new ArrayList<>(requests.size());
        for (final HeterogeneousRenameRequest request : requests) {
            String effectiveName = request.replacementName();
            switch (request.kind()) {
                case PART -> {
                    if (observePartBefore) {
                        final Part detached =
                                DetachedPart.observed(new PartId(request.id()), request.expectedName(), 1.0F);
                        final RuntimeEventBroker.TransformResult<String> result =
                                broker.publishRuntimeCancellableTransform(
                                        PartNameEvent.Before.class,
                                        effectiveName,
                                        candidate -> {
                                            final PartNameEvent.Before.Callback callback =
                                                    PartNameEvent.Before.openCallback(
                                                            detached, request.replacementName(), candidate);
                                            return new RuntimeEventBroker.TransformCallback() {
                                                @Override
                                                public EventBus.TurboismEvent event() {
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
                            throw vetoed(
                                    "Rename model object",
                                    result.cancellationReason().orElse("Cancelled"));
                        }
                        effectiveName = result.value();
                    }
                    if (publishModelObject) {
                        final Optional<String> vetoReason = modelObjectEvents.veto(
                                ModelObjectLifecycleEvent.Operation.RENAME,
                                ModelObjectKind.PART,
                                Optional.of(new ModelObjectReference(ModelObjectKind.PART, request.id())),
                                Optional.empty(),
                                Optional.empty(),
                                EditorModelObjectLifecycleSupport.nonBlankName(effectiveName));
                        if (vetoReason.isPresent()) {
                            throw vetoed("Rename model object", vetoReason.orElseThrow());
                        }
                    }
                }
                case DEFORMER, ART_MESH -> {
                    if (publishModelObject) {
                        final ModelObjectKind kind = request.modelObjectKind();
                        final Optional<String> vetoReason = modelObjectEvents.veto(
                                ModelObjectLifecycleEvent.Operation.RENAME,
                                kind,
                                Optional.of(new ModelObjectReference(kind, request.id())),
                                Optional.empty(),
                                Optional.empty(),
                                EditorModelObjectLifecycleSupport.nonBlankName(effectiveName));
                        if (vetoReason.isPresent()) {
                            throw vetoed("Rename model object", vetoReason.orElseThrow());
                        }
                    }
                }
                case PARAMETER -> {
                    if (publishParameter) {
                        parameterStructureEvents.vetoOrThrow(
                                ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                modelIdentity,
                                List.of(new ParameterId(request.id())),
                                Optional.empty(),
                                Optional.empty(),
                                "Rename parameter");
                    }
                }
            }
            effectiveNames.add(effectiveName);
        }

        final List<String> resolvedNames = List.copyOf(effectiveNames);
        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            for (int i = 0; i < requests.size(); i++) {
                final HeterogeneousRenameRequest request = requests.get(i);
                final String effectiveName = resolvedNames.get(i);
                if (request.kind() == ObjectRename.Kind.PARAMETER) {
                    if (publishParameter) {
                        parameterStructureEvents.before(
                                ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                modelIdentity,
                                List.of(new ParameterId(request.id())),
                                Optional.empty(),
                                Optional.empty());
                    }
                } else if (publishModelObject) {
                    final ModelObjectKind kind = request.modelObjectKind();
                    modelObjectEvents.before(
                            ModelObjectLifecycleEvent.Operation.RENAME,
                            kind,
                            Optional.of(new ModelObjectReference(kind, request.id())),
                            Optional.empty(),
                            Optional.empty(),
                            EditorModelObjectLifecycleSupport.nonBlankName(effectiveName));
                }
            }
            boolean succeeded = false;
            String failureSummary = null;
            try {
                if (modelObjectEvents != null) {
                    modelObjectEvents.runWithinActiveScope(() -> actionWithEffectiveNames.accept(resolvedNames));
                } else {
                    actionWithEffectiveNames.accept(resolvedNames);
                }
                succeeded = true;
                final boolean observePartOn = broker != null && broker.hasObserversFor(PartNameEvent.On.class);
                final boolean observePartAfter = broker != null && broker.hasObserversFor(PartNameEvent.After.class);
                for (int i = 0; i < requests.size(); i++) {
                    final HeterogeneousRenameRequest request = requests.get(i);
                    final String effectiveName = resolvedNames.get(i);
                    if (request.kind() == ObjectRename.Kind.PARAMETER) {
                        if (publishParameter) {
                            parameterStructureEvents.on(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    List.of(new ParameterId(request.id())),
                                    Optional.empty(),
                                    Optional.empty());
                        }
                    } else {
                        if (request.kind() == ObjectRename.Kind.PART && (observePartOn || observePartAfter)) {
                            final boolean changed = !request.expectedName().equals(effectiveName);
                            final boolean emitOn = observePartOn && changed;
                            if (emitOn || observePartAfter) {
                                final Part detachedAfter =
                                        DetachedPart.observed(new PartId(request.id()), effectiveName, 1.0F);
                                if (emitOn) {
                                    broker.publishRuntime(
                                            new PartNameEvent.On(detachedAfter, request.expectedName(), effectiveName));
                                }
                                if (observePartAfter) {
                                    broker.publishRuntime(new PartNameEvent.After(detachedAfter, effectiveName));
                                }
                            }
                        }
                        if (publishModelObject) {
                            final ModelObjectKind kind = request.modelObjectKind();
                            modelObjectEvents.on(
                                    ModelObjectLifecycleEvent.Operation.RENAME,
                                    kind,
                                    Optional.of(new ModelObjectReference(kind, request.id())),
                                    Optional.empty(),
                                    Optional.empty(),
                                    EditorModelObjectLifecycleSupport.nonBlankName(effectiveName));
                        }
                    }
                }
            } catch (RuntimeException failure) {
                failureSummary = failure.getMessage();
                throw failure;
            } finally {
                for (int i = 0; i < requests.size(); i++) {
                    final HeterogeneousRenameRequest request = requests.get(i);
                    final String effectiveName = resolvedNames.get(i);
                    if (request.kind() == ObjectRename.Kind.PARAMETER) {
                        if (publishParameter) {
                            parameterStructureEvents.after(
                                    ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                                    modelIdentity,
                                    List.of(new ParameterId(request.id())),
                                    Optional.empty(),
                                    Optional.empty(),
                                    succeeded);
                        }
                    } else if (publishModelObject) {
                        final ModelObjectKind kind = request.modelObjectKind();
                        modelObjectEvents.after(
                                ModelObjectLifecycleEvent.Operation.RENAME,
                                kind,
                                Optional.of(new ModelObjectReference(kind, request.id())),
                                Optional.empty(),
                                Optional.empty(),
                                succeeded,
                                succeeded
                                        ? EditorModelObjectLifecycleSupport.nonBlankName(effectiveName)
                                        : EditorModelObjectLifecycleSupport.nonBlankName(failureSummary));
                    }
                }
            }
        });
    }

    static void runArtMeshBatchOperation(
            final ModelObjectLifecycleEvents events,
            final ModelObjectLifecycleEvent.Operation operation,
            final List<ModelObjectReference> targets,
            final String vetoLabel,
            final Runnable action) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(vetoLabel, "vetoLabel");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread() || targets.isEmpty()) {
            DeferredSemanticLifecycleScope.enterConfirmedIfPresent(action);
            return;
        }
        for (final ModelObjectReference target : targets) {
            final Optional<String> vetoReason = events.veto(
                    operation,
                    ModelObjectKind.ART_MESH,
                    Optional.of(target),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());
            if (vetoReason.isPresent()) {
                throw vetoed(vetoLabel, vetoReason.orElseThrow());
            }
        }
        DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            for (final ModelObjectReference target : targets) {
                events.before(
                        operation,
                        ModelObjectKind.ART_MESH,
                        Optional.of(target),
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty());
            }
            boolean succeeded = false;
            String failureSummary = null;
            try {
                events.runWithinActiveScope(action);
                succeeded = true;
                for (final ModelObjectReference target : targets) {
                    events.on(
                            operation,
                            ModelObjectKind.ART_MESH,
                            Optional.of(target),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty());
                }
            } catch (RuntimeException failure) {
                failureSummary = failure.getMessage();
                throw failure;
            } finally {
                for (final ModelObjectReference target : targets) {
                    events.after(
                            operation,
                            ModelObjectKind.ART_MESH,
                            Optional.of(target),
                            Optional.empty(),
                            Optional.empty(),
                            succeeded,
                            EditorModelObjectLifecycleSupport.nonBlankName(failureSummary));
                }
            }
        });
    }

    static void runReplaceClipMasks(
            final ModelObjectLifecycleEvents events, final List<ClipMaskReplacement> batch, final Runnable action) {
        final ArrayList<ModelObjectReference> targetRefs = new ArrayList<>(batch.size());
        for (final ClipMaskReplacement replacement : batch) {
            targetRefs.add(new ModelObjectReference(
                    ModelObjectKind.ART_MESH, replacement.targetArtMeshId().value()));
        }
        runArtMeshBatchOperation(
                events,
                ModelObjectLifecycleEvent.Operation.REPLACE_CLIP_MASKS,
                targetRefs,
                "Replace ArtMesh clip masks",
                action);
    }

    static void runShiftDrawOrders(
            final ModelObjectLifecycleEvents events, final List<DrawOrderShift> batch, final Runnable action) {
        final ArrayList<ModelObjectReference> targetRefs = new ArrayList<>(batch.size());
        for (final DrawOrderShift shift : batch) {
            targetRefs.add(new ModelObjectReference(
                    ModelObjectKind.ART_MESH, shift.artMeshId().value()));
        }
        runArtMeshBatchOperation(
                events, ModelObjectLifecycleEvent.Operation.SHIFT_DRAW_ORDERS, targetRefs, "Shift draw orders", action);
    }

    private static ModelObjectOperationException vetoed(final String operation, final String reason) {
        return new ModelObjectOperationException(
                ModelObjectOperationException.Code.CONFLICT, operation + " was vetoed: " + reason);
    }
}
