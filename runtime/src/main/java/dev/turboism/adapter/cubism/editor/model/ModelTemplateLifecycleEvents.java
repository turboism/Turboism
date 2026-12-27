package dev.turboism.adapter.cubism.editor.model;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link ModelTemplateLifecycleEvent} states for {@link NativeModelTemplateBridge}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class ModelTemplateLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned model-template observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Model-template lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link ModelTemplateLifecycleEvent.BeforeVeto} state.
     *
     * @param operation model-template operation kind
     * @param templateId target template identifier
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(templateId, "templateId");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(ModelTemplateLifecycleEvent.BeforeVeto.class, () -> {
                final ModelTemplateLifecycleEvent.BeforeVeto.Callback callback =
                        ModelTemplateLifecycleEvent.BeforeVeto.openCallback(operation, templateId);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public ModelTemplateLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted model-template operation is starting.
     *
     * @param operation model-template operation kind
     * @param templateId target template identifier
     */
    public void before(final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        publishSync(new ModelTemplateLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(templateId, "templateId")));
    }

    /**
     * Announces asynchronously that a model-template operation took effect.
     *
     * @param operation model-template operation kind
     * @param templateId target template identifier
     */
    public void on(final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        publish(new ModelTemplateLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(templateId, "templateId")));
    }

    /**
     * Announces asynchronously that a model-template operation settled.
     *
     * @param operation model-template operation kind
     * @param templateId target template identifier
     * @param succeeded whether the operation succeeded
     */
    public void after(
            final ModelTemplateLifecycleEvent.Operation operation, final String templateId, final boolean succeeded) {
        publish(new ModelTemplateLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(templateId, "templateId"),
                succeeded));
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
