package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.deformer.ModelObjectLifecyclePort;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Adapts {@link ModelObjectLifecycleEvents} to {@link ModelObjectLifecyclePort} for deformer bridges. */
final class ModelObjectLifecyclePortAdapter {

    private ModelObjectLifecyclePortAdapter() {}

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
