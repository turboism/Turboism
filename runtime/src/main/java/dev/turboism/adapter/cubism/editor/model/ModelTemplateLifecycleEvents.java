package dev.turboism.adapter.cubism.editor.model;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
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

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Model-template lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned model-template observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /**
     * Disconnects the currently attached session broker on session close or detach.
     */
    public void detachEventBroker() {
        publisher.detachEventBroker();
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
        return publisher.veto(ModelTemplateLifecycleEvent.BeforeVeto.class, () -> {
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
    }

    /**
     * Announces synchronously that an admitted model-template operation is starting.
     *
     * @param operation model-template operation kind
     * @param templateId target template identifier
     */
    public void before(final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        publisher.publishSync(new ModelTemplateLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(templateId, "templateId")));
    }

    /**
     * Announces asynchronously that a model-template operation took effect.
     *
     * @param operation model-template operation kind
     * @param templateId target template identifier
     */
    public void on(final ModelTemplateLifecycleEvent.Operation operation, final String templateId) {
        publisher.publish(new ModelTemplateLifecycleEvent.On(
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
        publisher.publish(new ModelTemplateLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(templateId, "templateId"),
                succeeded));
    }
}
