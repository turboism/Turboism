package dev.turboism.adapter.cubism.editor.bridge;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.modeling.ModelExtensionLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Session-scoped publisher for {@link ModelExtensionLifecycleEvent} states emitted by
 * {@code AutoYure}, {@code Rotate3D}, and {@code AutoFace} write operations.
 *
 * <p>Reuses {@link RuntimeLifecycleEventPublisher} for broker attachment, session-close detachment,
 * synchronous {@code BeforeVeto} consultation, and contained {@code Before}/{@code On}/{@code After}
 * publication, and guards against nested reentrant publication on the same thread.</p>
 */
public final class ModelExtensionLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Model extension lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned modeling extension observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /** Disconnects the currently attached session broker on session close or detach. */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Reports whether the current thread is already inside an active model-extension lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested model-extension
     * write calls on the same thread do not double-publish {@link ModelExtensionLifecycleEvent} phases.
     *
     * @param <T> return type of {@code action}
     * @param action work to execute inside the active scope
     * @return value returned by {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
        }
    }

    /**
     * Consults the synchronous {@link ModelExtensionLifecycleEvent.BeforeVeto} state.
     *
     * @param operation modeling extension write operation
     * @param modelIdentity target model identity
     * @param extensionKind modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ModelExtensionLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ModelExtensionLifecycleEvent.ExtensionKind extensionKind,
            final Optional<String> targetId,
            final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(extensionKind, "extensionKind");
        Objects.requireNonNull(targetId, "targetId");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(ModelExtensionLifecycleEvent.BeforeVeto.class, () -> {
            final ModelExtensionLifecycleEvent.BeforeVeto.Callback callback =
                    ModelExtensionLifecycleEvent.BeforeVeto.openCallback(
                            operation, modelIdentity, extensionKind, targetId, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ModelExtensionLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /**
     * Announces synchronously that an admitted modeling extension write is starting.
     *
     * @param operation modeling extension write operation
     * @param modelIdentity target model identity
     * @param extensionKind modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     */
    public void before(
            final ModelExtensionLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ModelExtensionLifecycleEvent.ExtensionKind extensionKind,
            final Optional<String> targetId,
            final Optional<String> detail) {
        publisher.publishSync(new ModelExtensionLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(extensionKind, "extensionKind"),
                Objects.requireNonNull(targetId, "targetId"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling extension write succeeded on the host.
     *
     * @param operation modeling extension write operation
     * @param modelIdentity target model identity
     * @param extensionKind modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     */
    public void on(
            final ModelExtensionLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ModelExtensionLifecycleEvent.ExtensionKind extensionKind,
            final Optional<String> targetId,
            final Optional<String> detail) {
        publisher.publish(new ModelExtensionLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(extensionKind, "extensionKind"),
                Objects.requireNonNull(targetId, "targetId"),
                Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a modeling extension write settled.
     *
     * @param operation modeling extension write operation
     * @param modelIdentity target model identity
     * @param extensionKind modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     * @param succeeded whether the write completed successfully
     */
    public void after(
            final ModelExtensionLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ModelExtensionLifecycleEvent.ExtensionKind extensionKind,
            final Optional<String> targetId,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new ModelExtensionLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(extensionKind, "extensionKind"),
                Objects.requireNonNull(targetId, "targetId"),
                Objects.requireNonNull(detail, "detail"),
                succeeded));
    }

    /**
     * Executes a void modeling extension write under the full {@code BeforeVeto -> Before -> On ->
     * After} lifecycle and enters any active {@link DeferredSemanticLifecycleScope} only after
     * synchronous veto admission.
     *
     * @param operation modeling extension write operation
     * @param modelIdentity target model identity
     * @param extensionKind modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     * @param action mutation action to execute once admitted
     */
    public void runVetoedVoidLifecycle(
            final ModelExtensionLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ModelExtensionLifecycleEvent.ExtensionKind extensionKind,
            final Optional<String> targetId,
            final Optional<String> detail,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        runVetoedLifecycle(
                operation,
                modelIdentity,
                extensionKind,
                targetId,
                detail,
                () -> {
                    action.run();
                    return null;
                },
                ignored -> true);
    }

    /**
     * Executes a value-returning modeling extension write under the full {@code BeforeVeto ->
     * Before -> On -> After} lifecycle and enters any active {@link DeferredSemanticLifecycleScope}
     * only after synchronous veto admission.
     *
     * @param <T> result type of {@code action}
     * @param operation modeling extension write operation
     * @param modelIdentity target model identity
     * @param extensionKind modeling extension family
     * @param targetId optional target object or binding identifier
     * @param detail optional operation detail
     * @param action mutation action to execute once admitted
     * @param confirmedPredicate predicate deciding whether the result confirms the mutation
     * @return value returned by {@code action}
     */
    public <T> T runVetoedLifecycle(
            final ModelExtensionLifecycleEvent.Operation operation,
            final String modelIdentity,
            final ModelExtensionLifecycleEvent.ExtensionKind extensionKind,
            final Optional<String> targetId,
            final Optional<String> detail,
            final Supplier<T> action,
            final Predicate<T> confirmedPredicate) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        if (isActiveOnCurrentThread()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, confirmedPredicate);
        }
        final Optional<String> vetoReason = veto(operation, modelIdentity, extensionKind, targetId, detail);
        if (vetoReason.isPresent()) {
            throw new LifecycleOperationVetoedException("model-extension", vetoReason.get());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    before(operation, modelIdentity, extensionKind, targetId, detail);
                    boolean succeeded = false;
                    try {
                        final T result = runWithinActiveScope(action);
                        if (confirmedPredicate.test(result)) {
                            on(operation, modelIdentity, extensionKind, targetId, detail);
                            succeeded = true;
                        }
                        return result;
                    } finally {
                        after(operation, modelIdentity, extensionKind, targetId, detail, succeeded);
                    }
                },
                confirmedPredicate);
    }

    /**
     * Returns a detached publisher instance for standalone services and tests without a session broker.
     *
     * @return a detached publisher
     */
    public static ModelExtensionLifecycleEvents disabled() {
        return new ModelExtensionLifecycleEvents();
    }
}
