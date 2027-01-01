package dev.turboism.adapter.cubism.edit;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.edit.CancelSource;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionListener;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Publishes {@link EditSessionLifecycleEvent} states and bridges session-scoped
 * {@link EditSessionListener#onUndoCancelled} notifications for one edit-session manager.
 *
 * <p>A manager that receives no broker publishes nothing for lifecycle events and falls back to
 * diagnosed synchronous delivery for undo-cancel listeners, so unit-level edit-session hosts stay
 * usable without a session event bus. Publication failures are contained: an edit session's
 * admission, commit, or rollback never depends on an observer.</p>
 */
public final class EditSessionLifecycleEvents {

    static final String UNDO_CANCEL_OPERATION_ID = "cubism.edit.session.undo-cancel.observe";

    private record EditSessionUndoCancelledEvent(long sessionId, EditSession session, CancelSource source)
            implements EventBus.TurboismEvent {}

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Edit-session lifecycle events");
    private final Object undoCancelLock = new Object();
    private final List<UndoCancelSubscription> undoCancelSubscriptions = new ArrayList<>();
    private final AtomicLong nextUndoCancelSessionId = new AtomicLong();
    private volatile RuntimeEventBroker broker;

    /**
     * Attaches the session broker used for runtime-owned edit-session observations and vetoes,
     * migrating any open undo-cancel listener subscriptions onto the new broker.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker target = Objects.requireNonNull(broker, "broker");
        publisher.attachEventBroker(target);
        final List<Registration> previousRegistrations = new ArrayList<>();
        synchronized (undoCancelLock) {
            if (this.broker == target) {
                return;
            }
            this.broker = target;
            for (final UndoCancelSubscription subscription : undoCancelSubscriptions) {
                subscription.migrateLocked(target, previousRegistrations);
            }
        }
        closeRegistrations(previousRegistrations);
    }

    /**
     * Disconnects the currently attached session broker on session close or detach.
     */
    public void detachEventBroker() {
        publisher.detachEventBroker();
        final List<Registration> staleRegistrations = new ArrayList<>();
        synchronized (undoCancelLock) {
            this.broker = null;
            for (final UndoCancelSubscription subscription : undoCancelSubscriptions) {
                subscription.detachBrokerLocked(staleRegistrations);
            }
        }
        closeRegistrations(staleRegistrations);
    }

    UndoCancelSubscription registerUndoCancelListener(
            final PluginEventOwnerKey owner, final String pluginId, final EditSessionListener listener) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(listener, "listener");
        final long sessionId = nextUndoCancelSessionId.incrementAndGet();
        final UndoCancelSubscription subscription = new UndoCancelSubscription(sessionId, owner, pluginId, listener);
        synchronized (undoCancelLock) {
            undoCancelSubscriptions.add(subscription);
            final RuntimeEventBroker current = this.broker;
            if (current != null && !current.isSynchronousOnly()) {
                subscription.bindAsyncBrokerLocked(current);
            }
        }
        return subscription;
    }

    void notifyUndoCancelled(
            final UndoCancelSubscription subscription,
            final EditSession session,
            final CancelSource source,
            final EditSessionListener fallbackListener) {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(source, "source");
        if (subscription != null && subscription.tryDispatchAsync(session, source)) {
            return;
        }
        if (subscription != null) {
            subscription.close();
        }
        if (fallbackListener != null) {
            invokeSynchronouslyWithDiagnostics(fallbackListener, session, source);
        }
    }

    private static void invokeSynchronouslyWithDiagnostics(
            final EditSessionListener listener, final EditSession session, final CancelSource source) {
        try {
            listener.onUndoCancelled(session, source);
        } catch (RuntimeException failure) {
            RuntimeDiagnostics.error("cubism.edit", "Edit session undo-cancel listener failed safely", failure);
        }
    }

    private static void closeRegistrations(final List<Registration> registrations) {
        for (final Registration registration : registrations) {
            if (registration == null) {
                continue;
            }
            try {
                registration.close();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    final class UndoCancelSubscription implements Registration {
        private final long sessionId;
        private final PluginEventOwnerKey owner;
        private final String pluginId;
        private final EditSessionListener listener;
        private RuntimeEventBroker boundBroker;
        private Registration brokerRegistration;
        private boolean silenced;
        private boolean closed;

        private UndoCancelSubscription(
                final long sessionId,
                final PluginEventOwnerKey owner,
                final String pluginId,
                final EditSessionListener listener) {
            this.sessionId = sessionId;
            this.owner = owner;
            this.pluginId = pluginId;
            this.listener = listener;
        }

        private void bindAsyncBrokerLocked(final RuntimeEventBroker target) {
            if (closed || silenced) {
                return;
            }
            final PluginEventOwnerKey effectiveOwner = owner != null ? owner : target.pluginOwner(pluginId);
            try {
                brokerRegistration = target.subscribeInternal(
                        effectiveOwner,
                        EditSessionUndoCancelledEvent.class,
                        EventPriority.NORMAL,
                        UNDO_CANCEL_OPERATION_ID,
                        event -> {
                            if (event.sessionId() != sessionId) {
                                return;
                            }
                            try {
                                listener.onUndoCancelled(event.session(), event.source());
                            } finally {
                                close();
                            }
                        });
                boundBroker = target;
            } catch (IllegalStateException ownerRetired) {
                // Retired or closing plugin generation must stay silenced instead of falling back synchronously.
                silenced = true;
                boundBroker = null;
                brokerRegistration = null;
            }
        }

        private void migrateLocked(final RuntimeEventBroker target, final List<Registration> previousRegistrations) {
            if (closed) {
                return;
            }
            if (brokerRegistration != null) {
                previousRegistrations.add(brokerRegistration);
                brokerRegistration = null;
                boundBroker = null;
            }
            if (!target.isSynchronousOnly()) {
                bindAsyncBrokerLocked(target);
            }
        }

        private void detachBrokerLocked(final List<Registration> staleRegistrations) {
            if (brokerRegistration != null) {
                staleRegistrations.add(brokerRegistration);
                brokerRegistration = null;
            }
            boundBroker = null;
        }

        private boolean tryDispatchAsync(final EditSession session, final CancelSource source) {
            final RuntimeEventBroker target;
            synchronized (undoCancelLock) {
                if (closed || silenced) {
                    return true;
                }
                if (boundBroker == null || brokerRegistration == null || boundBroker.isSynchronousOnly()) {
                    return false;
                }
                target = boundBroker;
            }
            try {
                target.publishRuntime(new EditSessionUndoCancelledEvent(sessionId, session, source));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                close();
                RuntimeDiagnostics.error(
                        "cubism.edit", "Edit session undo-cancel event publication failed safely", failure);
            }
            return true;
        }

        @Override
        public void close() {
            final Registration toClose;
            synchronized (undoCancelLock) {
                if (closed) {
                    return;
                }
                closed = true;
                toClose = brokerRegistration;
                brokerRegistration = null;
                boundBroker = null;
                undoCancelSubscriptions.remove(this);
            }
            if (toClose != null) {
                try {
                    toClose.close();
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                }
            }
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
        return publisher.veto(EditSessionLifecycleEvent.BeforeVeto.class, () -> {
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
        publisher.publishSync(new EditSessionLifecycleEvent.Before(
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
        publisher.publish(new EditSessionLifecycleEvent.On(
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
        publisher.publish(new EditSessionLifecycleEvent.After(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(document, "document"),
                Objects.requireNonNull(pluginId, "pluginId"),
                succeeded,
                Objects.requireNonNull(cancelSource, "cancelSource")));
    }
}
