package dev.turboism.adapter.cubism.editor.deformer;

import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Narrow lifecycle port decoupling deformer bridges ({@link NativeSkinningBridge},
 * {@link NativeDeformPathBridge}) from {@code adapter.cubism.model.ModelObjectLifecycleEvents}.
 *
 * <p>Higher composition layers (such as {@code EditorBackedCubismModelAccess}) bind the session's
 * {@code ModelObjectLifecycleEvents} publisher through this port.
 */
public interface ModelObjectLifecyclePort {

    /**
     * Returns whether a model-object lifecycle operation is already active on the current thread.
     *
     * @return {@code true} if already inside an active model-object lifecycle scope
     */
    boolean isActiveOnCurrentThread();

    /**
     * Consults synchronous {@link ModelObjectLifecycleEvent.BeforeVeto} subscribers.
     *
     * @param operation structural operation kind
     * @param kind model object kind
     * @param target optional target reference
     * @param parent optional parent reference
     * @param deletePolicy optional delete policy
     * @param detail optional summary detail
     * @return veto reason if cancelled, or empty if admitted
     */
    Optional<String> veto(
            ModelObjectLifecycleEvent.Operation operation,
            ModelObjectKind kind,
            Optional<ModelObjectReference> target,
            Optional<ModelObjectReference> parent,
            Optional<ModelObjectDeletePolicy> deletePolicy,
            Optional<String> detail);

    /**
     * Publishes synchronous {@link ModelObjectLifecycleEvent.Before}.
     *
     * @param operation structural operation kind
     * @param kind model object kind
     * @param target optional target reference
     * @param parent optional parent reference
     * @param deletePolicy optional delete policy
     * @param detail optional summary detail
     */
    void before(
            ModelObjectLifecycleEvent.Operation operation,
            ModelObjectKind kind,
            Optional<ModelObjectReference> target,
            Optional<ModelObjectReference> parent,
            Optional<ModelObjectDeletePolicy> deletePolicy,
            Optional<String> detail);

    /**
     * Publishes asynchronous {@link ModelObjectLifecycleEvent.On}.
     *
     * @param operation structural operation kind
     * @param kind model object kind
     * @param target optional target reference
     * @param parent optional parent reference
     * @param deletePolicy optional delete policy
     * @param detail optional summary detail
     */
    void on(
            ModelObjectLifecycleEvent.Operation operation,
            ModelObjectKind kind,
            Optional<ModelObjectReference> target,
            Optional<ModelObjectReference> parent,
            Optional<ModelObjectDeletePolicy> deletePolicy,
            Optional<String> detail);

    /**
     * Publishes asynchronous {@link ModelObjectLifecycleEvent.After}.
     *
     * @param operation structural operation kind
     * @param kind model object kind
     * @param target optional target reference
     * @param parent optional parent reference
     * @param deletePolicy optional delete policy
     * @param succeeded whether the operation succeeded
     * @param detail optional summary detail
     */
    void after(
            ModelObjectLifecycleEvent.Operation operation,
            ModelObjectKind kind,
            Optional<ModelObjectReference> target,
            Optional<ModelObjectReference> parent,
            Optional<ModelObjectDeletePolicy> deletePolicy,
            boolean succeeded,
            Optional<String> detail);

    /**
     * Executes {@code action} inside the active model-object lifecycle scope to prevent duplicate
     * nested publication.
     *
     * @param <T> result type
     * @param action action to run within the active scope
     * @return result returned by {@code action}
     */
    <T> T runWithinActiveScope(Supplier<T> action);

    /**
     * Returns a no-op port used when no session lifecycle publisher is bound.
     *
     * @return no-op lifecycle port
     */
    static ModelObjectLifecyclePort noOp() {
        return NoOp.INSTANCE;
    }

    /** No-op singleton implementation of {@link ModelObjectLifecyclePort}. */
    enum NoOp implements ModelObjectLifecyclePort {
        /** Singleton no-op instance. */
        INSTANCE;

        @Override
        public boolean isActiveOnCurrentThread() {
            return false;
        }

        @Override
        public Optional<String> veto(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> detail) {
            return Optional.empty();
        }

        @Override
        public void before(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> detail) {}

        @Override
        public void on(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final Optional<String> detail) {}

        @Override
        public void after(
                final ModelObjectLifecycleEvent.Operation operation,
                final ModelObjectKind kind,
                final Optional<ModelObjectReference> target,
                final Optional<ModelObjectReference> parent,
                final Optional<ModelObjectDeletePolicy> deletePolicy,
                final boolean succeeded,
                final Optional<String> detail) {}

        @Override
        public <T> T runWithinActiveScope(final Supplier<T> action) {
            return action.get();
        }
    }
}
