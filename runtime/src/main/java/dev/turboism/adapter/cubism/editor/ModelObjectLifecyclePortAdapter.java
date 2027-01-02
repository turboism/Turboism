package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.deformer.ModelObjectLifecyclePort;
import dev.turboism.adapter.cubism.editor.object.rename.EditorModelObjectBatchRenameLifecycleSupport;
import dev.turboism.adapter.cubism.editor.object.rename.EditorObjectBatchRenameAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureVetoedException;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Adapts {@link ModelObjectLifecycleEvents} to sub-package lifecycle ports. */
final class ModelObjectLifecyclePortAdapter {

    private ModelObjectLifecyclePortAdapter() {}

    static void runHeterogeneousRenameBatch(
            final ModelObjectLifecycleEvents modelEvents,
            final ParameterStructureLifecycleEvents parameterEvents,
            final RuntimeEventBroker eventBroker,
            final String modelIdentity,
            final List<EditorModelObjectBatchRenameLifecycleSupport.BatchRenameItem> items,
            final Consumer<List<EditorObjectBatchRenameAccess.ObjectRenameTarget>> action) {
        EditorModelObjectBatchRenameLifecycleSupport.runHeterogeneousRenameBatch(
                modelEvents == null ? null : adaptRenameModelEvents(modelEvents),
                parameterEvents == null ? null : adaptRenameParameterEvents(parameterEvents),
                eventBroker,
                modelIdentity,
                items,
                action);
    }

    private static EditorModelObjectBatchRenameLifecycleSupport.ModelObjectRenamePort adaptRenameModelEvents(
            final ModelObjectLifecycleEvents events) {
        return new EditorModelObjectBatchRenameLifecycleSupport.ModelObjectRenamePort() {
            @Override
            public boolean isActiveOnCurrentThread() {
                return events.isActiveOnCurrentThread();
            }

            @Override
            public Optional<String> vetoRename(
                    final ModelObjectKind kind,
                    final ModelObjectReference target,
                    final Optional<String> effectiveName) {
                return events.veto(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.of(target),
                        Optional.empty(),
                        Optional.empty(),
                        effectiveName);
            }

            @Override
            public void beforeRename(
                    final ModelObjectKind kind,
                    final ModelObjectReference target,
                    final Optional<String> effectiveName) {
                events.before(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.of(target),
                        Optional.empty(),
                        Optional.empty(),
                        effectiveName);
            }

            @Override
            public void onRename(
                    final ModelObjectKind kind,
                    final ModelObjectReference target,
                    final Optional<String> effectiveName) {
                events.on(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.of(target),
                        Optional.empty(),
                        Optional.empty(),
                        effectiveName);
            }

            @Override
            public void afterRename(
                    final ModelObjectKind kind,
                    final ModelObjectReference target,
                    final boolean succeeded,
                    final Optional<String> detail) {
                events.after(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        Optional.of(target),
                        Optional.empty(),
                        Optional.empty(),
                        succeeded,
                        detail);
            }

            @Override
            public void runWithinActiveScope(final Runnable action) {
                events.runWithinActiveScope(action);
            }
        };
    }

    private static EditorModelObjectBatchRenameLifecycleSupport.ParameterRenamePort adaptRenameParameterEvents(
            final ParameterStructureLifecycleEvents events) {
        return new EditorModelObjectBatchRenameLifecycleSupport.ParameterRenamePort() {
            @Override
            public void vetoOrThrow(final String modelIdentity, final ParameterId parameterId) {
                final Optional<String> reason = events.veto(
                        ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                        modelIdentity,
                        List.of(parameterId),
                        Optional.empty(),
                        Optional.empty());
                if (reason.isPresent()) {
                    throw new ParameterStructureVetoedException("Rename parameter", reason.orElseThrow());
                }
            }

            @Override
            public void beforeRename(final String modelIdentity, final ParameterId parameterId) {
                events.before(
                        ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                        modelIdentity,
                        List.of(parameterId),
                        Optional.empty(),
                        Optional.empty());
            }

            @Override
            public void onRename(final String modelIdentity, final ParameterId parameterId) {
                events.on(
                        ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                        modelIdentity,
                        List.of(parameterId),
                        Optional.empty(),
                        Optional.empty());
            }

            @Override
            public void afterRename(
                    final String modelIdentity, final ParameterId parameterId, final boolean succeeded) {
                events.after(
                        ParameterStructureLifecycleEvent.Operation.RENAME_PARAMETER,
                        modelIdentity,
                        List.of(parameterId),
                        Optional.empty(),
                        Optional.empty(),
                        succeeded);
            }
        };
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
}
