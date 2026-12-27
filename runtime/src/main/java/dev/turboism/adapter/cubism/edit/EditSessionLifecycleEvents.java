package dev.turboism.adapter.cubism.edit;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.edit.CancelSource;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.id.DocumentId;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link EditSessionLifecycleEvent} states for one edit-session manager.
 *
 * <p>A manager that receives no broker publishes nothing, so unit-level edit-session hosts stay
 * usable without a session event bus. Publication failures are contained: an edit session's
 * admission, commit, or rollback never depends on an observer.</p>
 */
public final class EditSessionLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned edit-session observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Edit-session lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link EditSessionLifecycleEvent.BeforeVeto} state for one pending
     * edit-session transition.
     *
     * <p>The consult runs on the calling thread before the manager acquires the edit scope gate or
     * internal session lock. A retained reason means a subscriber refused the transition, so the
     * caller returns without publishing {@code Before}, {@code On}, or {@code After}. An unbound
     * broker or a subscriber failure always allows the transition to proceed.</p>
     *
     * @param kind the transition that is about to run
     * @param document the target modeling document
     * @param pluginId the owning plugin identifier
     * @param cancelSource the cancellation source, empty for {@code OPEN} and {@code COMMIT}
     * @return the retained cancellation reason, or empty when the transition may proceed
     */
    public Optional<String> veto(
            final EditSessionLifecycleEvent.Kind kind,
            final DocumentId document,
            final String pluginId,
            final Optional<CancelSource> cancelSource) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(cancelSource, "cancelSource");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(EditSessionLifecycleEvent.BeforeVeto.class, () -> {
                final EditSessionLifecycleEvent.BeforeVeto.Callback callback =
                        EditSessionLifecycleEvent.BeforeVeto.openCallback(kind, document, pluginId, cancelSource);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public EditSessionLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that one admitted edit-session transition is starting.
     *
     * @param kind the transition that is starting
     * @param document the target modeling document
     * @param pluginId the owning plugin identifier
     * @param cancelSource the cancellation source, empty for {@code OPEN} and {@code COMMIT}
     */
    public void before(
            final EditSessionLifecycleEvent.Kind kind,
            final DocumentId document,
            final String pluginId,
            final Optional<CancelSource> cancelSource) {
        publishSync(new EditSessionLifecycleEvent.Before(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(document, "document"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(cancelSource, "cancelSource")));
    }

    /**
     * Announces that one edit-session transition took effect.
     *
     * @param kind the transition that took effect
     * @param document the target modeling document
     * @param pluginId the owning plugin identifier
     * @param cancelSource the cancellation source, empty for {@code OPEN} and {@code COMMIT}
     */
    public void on(
            final EditSessionLifecycleEvent.Kind kind,
            final DocumentId document,
            final String pluginId,
            final Optional<CancelSource> cancelSource) {
        publish(new EditSessionLifecycleEvent.On(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(document, "document"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(cancelSource, "cancelSource")));
    }

    /**
     * Announces that one edit-session transition settled.
     *
     * @param kind the transition that settled
     * @param document the target modeling document
     * @param pluginId the owning plugin identifier
     * @param succeeded whether the transition succeeded
     * @param cancelSource the cancellation source, empty for {@code OPEN} and {@code COMMIT}
     */
    public void after(
            final EditSessionLifecycleEvent.Kind kind,
            final DocumentId document,
            final String pluginId,
            final boolean succeeded,
            final Optional<CancelSource> cancelSource) {
        publish(new EditSessionLifecycleEvent.After(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(document, "document"),
                Objects.requireNonNull(pluginId, "pluginId"),
                succeeded,
                Objects.requireNonNull(cancelSource, "cancelSource")));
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
