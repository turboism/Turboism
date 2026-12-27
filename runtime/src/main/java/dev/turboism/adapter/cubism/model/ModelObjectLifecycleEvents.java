package dev.turboism.adapter.cubism.model;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link ModelObjectLifecycleEvent} states for {@link RuntimeModelObjectService}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level model-object services stay
 * usable without a session event bus. Publication failures are contained so model mutations never
 * depend on an observer.</p>
 */
public final class ModelObjectLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned model-object observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Model-object lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link ModelObjectLifecycleEvent.BeforeVeto} state for one pending
     * model-object structural mutation.
     *
     * @param operation model-object operation kind
     * @param kind model object kind
     * @param target optional target model object reference
     * @param parent optional parent model object reference
     * @param deletePolicy optional delete policy
     * @param requestedName optional requested object name
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ModelObjectLifecycleEvent.Operation operation,
            final ModelObjectKind kind,
            final Optional<ModelObjectReference> target,
            final Optional<ModelObjectReference> parent,
            final Optional<ModelObjectDeletePolicy> deletePolicy,
            final Optional<String> requestedName) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(deletePolicy, "deletePolicy");
        Objects.requireNonNull(requestedName, "requestedName");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(ModelObjectLifecycleEvent.BeforeVeto.class, () -> {
                final ModelObjectLifecycleEvent.BeforeVeto.Callback callback =
                        ModelObjectLifecycleEvent.BeforeVeto.openCallback(
                                operation, kind, target, parent, deletePolicy, requestedName);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public ModelObjectLifecycleEvent.BeforeVeto event() {
                        return callback.event();
                    }

                    @Override
                    public void close() {
                        callback.close();
                    }
                };
            });
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /**
     * Announces synchronously that an admitted model-object operation is starting.
     *
     * @param operation model-object operation kind
     * @param kind model object kind
     * @param target optional target model object reference
     * @param parent optional parent model object reference
     * @param deletePolicy optional delete policy
     * @param requestedName optional requested object name
     */
    public void before(
            final ModelObjectLifecycleEvent.Operation operation,
            final ModelObjectKind kind,
            final Optional<ModelObjectReference> target,
            final Optional<ModelObjectReference> parent,
            final Optional<ModelObjectDeletePolicy> deletePolicy,
            final Optional<String> requestedName) {
        publishSync(new ModelObjectLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(parent, "parent"),
                Objects.requireNonNull(deletePolicy, "deletePolicy"),
                Objects.requireNonNull(requestedName, "requestedName")));
    }

    /**
     * Announces asynchronously that a model-object operation took effect.
     *
     * @param operation model-object operation kind
     * @param kind model object kind
     * @param target optional target model object reference
     * @param parent optional parent model object reference
     * @param deletePolicy optional delete policy
     * @param resultSummary optional summary of the operation result
     */
    public void on(
            final ModelObjectLifecycleEvent.Operation operation,
            final ModelObjectKind kind,
            final Optional<ModelObjectReference> target,
            final Optional<ModelObjectReference> parent,
            final Optional<ModelObjectDeletePolicy> deletePolicy,
            final Optional<String> resultSummary) {
        publish(new ModelObjectLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(parent, "parent"),
                Objects.requireNonNull(deletePolicy, "deletePolicy"),
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    /**
     * Announces asynchronously that a model-object operation settled.
     *
     * @param operation model-object operation kind
     * @param kind model object kind
     * @param target optional target model object reference
     * @param parent optional parent model object reference
     * @param deletePolicy optional delete policy
     * @param succeeded whether the operation succeeded
     * @param resultSummary optional summary of the operation result
     */
    public void after(
            final ModelObjectLifecycleEvent.Operation operation,
            final ModelObjectKind kind,
            final Optional<ModelObjectReference> target,
            final Optional<ModelObjectReference> parent,
            final Optional<ModelObjectDeletePolicy> deletePolicy,
            final boolean succeeded,
            final Optional<String> resultSummary) {
        publish(new ModelObjectLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(parent, "parent"),
                Objects.requireNonNull(deletePolicy, "deletePolicy"),
                succeeded,
                Objects.requireNonNull(resultSummary, "resultSummary")));
    }

    private void publish(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishSync(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeSync(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
