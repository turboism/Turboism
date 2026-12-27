package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link TemporaryDeformLifecycleEvent} states for one temporary-deform coordinator.
 *
 * <p>A coordinator that receives no broker publishes nothing, so unit-level coordinators stay
 * usable without a session event bus. Publication failures are contained: tool registration,
 * activation, and teardown never depend on an observer.</p>
 */
public final class TemporaryDeformLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned temporary-deform observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Temporary-deform lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link TemporaryDeformLifecycleEvent.BeforeVeto} state for one
     * pending temporary-deform activation.
     *
     * <p>The consult runs on the calling thread before the native handler is bound. A retained
     * reason means a subscriber blocked activation, so the caller returns without publishing
     * {@code Before}, {@code On}, or {@code After}. An unbound broker or a subscriber failure
     * always allows activation to proceed.</p>
     *
     * @param kind the transition that is about to run
     * @param pluginId the owning plugin identifier
     * @param toolId the plugin-local tool identifier
     * @param qualifiedId the generation-qualified tool identifier
     * @return the retained cancellation reason, or empty when activation may proceed
     */
    public Optional<String> veto(
            final TemporaryDeformLifecycleEvent.Kind kind,
            final String pluginId,
            final String toolId,
            final String qualifiedId) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(toolId, "toolId");
        Objects.requireNonNull(qualifiedId, "qualifiedId");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(TemporaryDeformLifecycleEvent.BeforeVeto.class, () -> {
                final TemporaryDeformLifecycleEvent.BeforeVeto.Callback callback =
                        TemporaryDeformLifecycleEvent.BeforeVeto.openCallback(kind, pluginId, toolId, qualifiedId);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public TemporaryDeformLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that one admitted temporary-deform transition is starting.
     *
     * @param kind the transition that is starting
     * @param pluginId the owning plugin identifier
     * @param toolId the plugin-local tool identifier
     * @param qualifiedId the generation-qualified tool identifier
     */
    public void before(
            final TemporaryDeformLifecycleEvent.Kind kind,
            final String pluginId,
            final String toolId,
            final String qualifiedId) {
        publishSync(new TemporaryDeformLifecycleEvent.Before(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(toolId, "toolId"),
                Objects.requireNonNull(qualifiedId, "qualifiedId")));
    }

    /**
     * Announces that one temporary-deform transition took effect.
     *
     * @param kind the transition that took effect
     * @param pluginId the owning plugin identifier
     * @param toolId the plugin-local tool identifier
     * @param qualifiedId the generation-qualified tool identifier
     */
    public void on(
            final TemporaryDeformLifecycleEvent.Kind kind,
            final String pluginId,
            final String toolId,
            final String qualifiedId) {
        publish(new TemporaryDeformLifecycleEvent.On(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(toolId, "toolId"),
                Objects.requireNonNull(qualifiedId, "qualifiedId")));
    }

    /**
     * Announces that one temporary-deform transition settled.
     *
     * @param kind the transition that settled
     * @param pluginId the owning plugin identifier
     * @param toolId the plugin-local tool identifier
     * @param qualifiedId the generation-qualified tool identifier
     * @param succeeded whether the transition succeeded
     */
    public void after(
            final TemporaryDeformLifecycleEvent.Kind kind,
            final String pluginId,
            final String toolId,
            final String qualifiedId,
            final boolean succeeded) {
        publish(new TemporaryDeformLifecycleEvent.After(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(toolId, "toolId"),
                Objects.requireNonNull(qualifiedId, "qualifiedId"),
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
